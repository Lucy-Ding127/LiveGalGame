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
	for _, key := range []string{"controlplane", "login", "auth", "error", "failed"} {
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
