// 内置 Tailscale 节点：学 kilolonion/agent-vscreen 的 tsbridge 路子。
// 用官方 tsnet 在应用进程外以子进程方式加入 tailnet，不装 Tailscale App、
// 不占系统 VPN；把 tailnet 进来的连接转发到本机 127.0.0.1 的 HTTP 服务。
// 状态通过 stdout 行协议报给 Kotlin：AUTH_URL= / TS_IP= / TS_STATE= /
// TS_LOG= / TS_ERROR=。登录链接不只靠一次性日志：轮询 LocalClient 状态
// 里的 AuthURL，NeedsLogin 且迟迟没有链接时每 20 秒重新请求一次。
package main

import (
	"context"
	"fmt"
	"io"
	"net"
	"os"
	"strings"
	"sync"
	"time"

	"tailscale.com/net/dnscache"
	"tailscale.com/tsnet"
)

var (
	mu       sync.Mutex
	lastAuth string
	lastIP   string
	lastSt   string
)

func reportAuth(url string) {
	mu.Lock()
	defer mu.Unlock()
	if url != "" && url != lastAuth {
		lastAuth = url
		fmt.Printf("AUTH_URL=%s\n", url)
	}
}

func scanLog(msg string) {
	if idx := strings.Index(msg, "https://login.tailscale.com/"); idx >= 0 {
		rest := msg[idx:]
		end := strings.IndexAny(rest, " \t\n\"'")
		if end > 0 {
			rest = rest[:end]
		}
		reportAuth(rest)
		return
	}
	lower := strings.ToLower(msg)
	for _, key := range []string{"controlplane", "login", "auth", "error", "failed", "dns", "derp", "health", "register"} {
		if strings.Contains(lower, key) {
			line := strings.TrimSpace(msg)
			if len(line) > 160 {
				line = line[:160]
			}
			fmt.Printf("TS_LOG=%s\n", line)
			return
		}
	}
}


// 安卓没有 /etc/resolv.conf，Go 子进程默认解析不了任何域名，
// controlplane.tailscale.com 解析失败 -> 登录链接永远不生成。
// 学 agent-vscreen tsbridge：自带解析器，手机 DNS（TS_DNS 传入）优先，
// 公共 DNS 兜底，查询并发发给所有服务器、谁先回用谁。
var publicDNS = []string{"223.5.5.5:53", "1.1.1.1:53", "8.8.8.8:53"}

type fanoutConn struct {
	pc       net.PacketConn
	targets  []*net.UDPAddr
	deadline time.Time
}

func (c *fanoutConn) Write(b []byte) (int, error) {
	for _, t := range c.targets {
		_, _ = c.pc.WriteTo(b, t)
	}
	return len(b), nil
}
func (c *fanoutConn) Read(b []byte) (int, error) {
	n, _, err := c.pc.ReadFrom(b)
	return n, err
}
func (c *fanoutConn) Close() error                       { return c.pc.Close() }
func (c *fanoutConn) LocalAddr() net.Addr                { return c.pc.LocalAddr() }
func (c *fanoutConn) RemoteAddr() net.Addr               { return c.targets[0] }
func (c *fanoutConn) SetDeadline(t time.Time) error      { return c.pc.SetDeadline(t) }
func (c *fanoutConn) SetReadDeadline(t time.Time) error  { return c.pc.SetReadDeadline(t) }
func (c *fanoutConn) SetWriteDeadline(t time.Time) error { return c.pc.SetWriteDeadline(t) }

func setupResolver() {
	servers := []string{}
	for _, s := range strings.Split(os.Getenv("TS_DNS"), ",") {
		s = strings.TrimSpace(strings.Trim(strings.TrimSpace(s), "[]"))
		if s != "" && net.ParseIP(s) != nil {
			servers = append(servers, net.JoinHostPort(s, "53"))
		}
	}
	servers = append(servers, publicDNS...)
	fmt.Printf("TS_LOG=dns servers=%s\n", strings.Join(servers, ","))
	r := &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			if strings.HasPrefix(network, "tcp") {
				d := net.Dialer{Timeout: 3 * time.Second}
				var lastErr error
				for _, srv := range servers {
					if c, err := d.DialContext(ctx, network, srv); err == nil {
						return c, nil
					} else {
						lastErr = err
					}
				}
				return nil, lastErr
			}
			var targets []*net.UDPAddr
			for _, srv := range servers {
				if a, err := net.ResolveUDPAddr("udp", srv); err == nil {
					targets = append(targets, a)
				}
			}
			pc, err := net.ListenPacket("udp", ":0")
			if err != nil {
				return nil, err
			}
			return &fanoutConn{pc: pc, targets: targets}, nil
		},
	}
	net.DefaultResolver = r
	dnscache.Get().Forward = r
	// 启动自测：解析 controlplane，结果进远程日志，一眼看出卡没卡在 DNS
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		addrs, err := r.LookupHost(ctx, "controlplane.tailscale.com")
		if err != nil {
			fmt.Printf("TS_LOG=dns-test controlplane 解析失败: %v\n", err)
		} else {
			fmt.Printf("TS_LOG=dns-test controlplane 解析成功: %s\n",
				strings.Join(addrs, ","))
		}
	}()
}

func main() {
	for {
		err := run()
		fmt.Printf("TS_ERROR=%v，10 秒后重试\n", err)
		mu.Lock()
		lastAuth, lastIP, lastSt = "", "", ""
		mu.Unlock()
		time.Sleep(10 * time.Second)
	}
}

func run() error {
	stateDir := os.Getenv("TS_STATE_DIR")
	if stateDir == "" {
		stateDir = "tsnet-state"
	}
	hostname := os.Getenv("TS_HOSTNAME")
	if hostname == "" {
		hostname = "livegalgame"
	}
	forwardPort := os.Getenv("TS_FORWARD_PORT")
	if forwardPort == "" {
		forwardPort = "18766"
	}
	setupResolver()
	srv := &tsnet.Server{
		Dir:      stateDir,
		Hostname: hostname,
		AuthKey:  os.Getenv("TS_AUTH_KEY"),
		UserLogf: func(format string, args ...any) {
			scanLog(fmt.Sprintf(format, args...))
		},
		Logf: func(format string, args ...any) {
			scanLog(fmt.Sprintf(format, args...))
		},
	}
	defer srv.Close()

	// 状态轮询：可靠拿到 AuthURL / BackendState / Tailscale IP，
	// 不依赖日志里那一次性的登录链接。
	go pollStatus(srv)

	status, err := srv.Up(context.Background())
	if err != nil {
		return err
	}
	if len(status.TailscaleIPs) > 0 {
		ip := status.TailscaleIPs[0].String()
		mu.Lock()
		if ip != lastIP {
			lastIP = ip
			fmt.Printf("TS_IP=%s\n", ip)
		}
		mu.Unlock()
	}
	ln, err := srv.Listen("tcp", ":"+forwardPort)
	if err != nil {
		return err
	}
	defer ln.Close()
	for {
		conn, err := ln.Accept()
		if err != nil {
			return err
		}
		go forward(conn, "127.0.0.1:"+forwardPort)
	}
}

func pollStatus(srv *tsnet.Server) {
	var needsLoginSince time.Time
	for {
		time.Sleep(2 * time.Second)
		lc, err := srv.LocalClient()
		if err != nil {
			continue
		}
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		st, err := lc.Status(ctx)
		cancel()
		if err != nil {
			continue
		}
		mu.Lock()
		if st.BackendState != lastSt {
			lastSt = st.BackendState
			fmt.Printf("TS_STATE=%s\n", st.BackendState)
		}
		if len(st.TailscaleIPs) > 0 {
			ip := st.TailscaleIPs[0].String()
			if ip != lastIP {
				lastIP = ip
				fmt.Printf("TS_IP=%s\n", ip)
			}
		}
		mu.Unlock()
		if st.AuthURL != "" {
			reportAuth(st.AuthURL)
		}
		if st.BackendState == "NeedsLogin" {
			if needsLoginSince.IsZero() {
				needsLoginSince = time.Now()
			}
			// 链接迟迟不出现（多半连不上 controlplane）：
			// 每 20 秒重新向 Tailscale 要一次登录链接
			if st.AuthURL == "" && time.Since(needsLoginSince) > 20*time.Second {
				ctx, cancel := context.WithTimeout(
					context.Background(), 10*time.Second)
				_ = lc.StartLoginInteractive(ctx)
				cancel()
				needsLoginSince = time.Now()
			}
		} else {
			needsLoginSince = time.Time{}
		}
	}
}

func forward(client net.Conn, target string) {
	defer client.Close()
	upstream, err := net.DialTimeout("tcp", target, 5*time.Second)
	if err != nil {
		return
	}
	defer upstream.Close()
	done := make(chan struct{}, 2)
	go func() { io.Copy(upstream, client); done <- struct{}{} }()
	go func() { io.Copy(client, upstream); done <- struct{}{} }()
	<-done
}
