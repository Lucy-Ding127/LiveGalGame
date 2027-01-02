// 内置 Tailscale 节点：学 kilolonion/agent-vscreen 的 tsbridge 路子（MIT），
// v1.10.6 把它的收尾功夫搬齐：孤儿清理、健康区分（控制面/中继/connecting）、
// secret 头 + WhoIs 身份、登录健壮性（有保存登录断网不扔、链接过期刷新）、
// 手机 DNS 喂入（见 dns.go）。看门狗退避重启在 Kotlin 侧（RemoteServer 监督
// 线程 + RemoteService 定时 tick），本进程死了会被拉起、长时间不通会被重启。
//
// 用官方 tsnet 在应用进程外以子进程方式加入 tailnet，不装 Tailscale App、
// 不占系统 VPN；tailnet 进来的 HTTP 经反向代理转发到本机 127.0.0.1 服务，
// 转发时剥掉调用方自带的 X-LiveGalGame-* 头，再塞 X-LiveGalGame-Tailnet:
// <随机 secret>（Kotlin 启动时经 TS_SECRET 给，本地服务校验，防手机上其他
// 应用伪造 tailnet 请求）和 X-LiveGalGame-Peer: <WhoIs 身份>。
//
// 状态通过 stdout 行协议报给 Kotlin：AUTH_URL= / TS_IP= / TS_STATE= /
// TS_HEALTH=control_ok=..;relay_ok=..;relay=..;connecting=..;down_s=..;
// flaps=..;problem=..;peer=.. / TS_LOG= / TS_ERROR=。
// TS_HEALTH 变化时立刻发、无变化时每 30 秒心跳一次（Kotlin 靠它判假死）。
// 登录链接不只靠一次性日志：轮询 LocalClient 状态里的 AuthURL。
package main

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/ipn"
	"tailscale.com/net/dnscache"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

var (
	mu       sync.Mutex
	lastAuth string
	lastIP   string
	lastSt   string
	lastPeer string
)

func reportAuth(url string) {
	mu.Lock()
	defer mu.Unlock()
	if url != "" && url != lastAuth {
		lastAuth = url
		fmt.Printf("AUTH_URL=%s\n", url)
	}
}

// 日志去重：tsnet 会每几秒重复同一行（登录提示等），10 分钟内只报一次，
// 登录链接从日志里抹掉（链接走 AUTH_URL= 专用行）。
var (
	logMu   sync.Mutex
	logSeen = map[string]time.Time{}
	loginRe = regexp.MustCompile(`https?://\S*/(a|register)/\S+`)
)

func scanLog(msg string) {
	if idx := strings.Index(msg, "https://login.tailscale.com/"); idx >= 0 {
		rest := msg[idx:]
		if end := strings.IndexAny(rest, " \t\n\"'"); end > 0 {
			rest = rest[:end]
		}
		reportAuth(rest)
		return
	}
	lower := strings.ToLower(msg)
	for _, key := range []string{"controlplane", "login", "auth", "error", "failed", "dns", "derp", "health", "register", "linkchange", "home is now", "netmon", "rebind"} {
		if strings.Contains(lower, key) {
			line := loginRe.ReplaceAllString(strings.TrimSpace(msg), "<login link>")
			if len(line) > 160 {
				line = line[:160]
			}
			logMu.Lock()
			if t, ok := logSeen[line]; ok && time.Since(t) < 10*time.Minute {
				logMu.Unlock()
				return
			}
			if len(logSeen) > 500 {
				logSeen = map[string]time.Time{}
			}
			logSeen[line] = time.Now()
			logMu.Unlock()
			fmt.Printf("TS_LOG=%s\n", line)
			return
		}
	}
}

// ---- 孤儿清理（学 agent-vscreen stopStale）----
// 只清自己状态目录的孤儿：二进制同名（更新后旧进程路径带 " (deleted)"
// 也认）、工作目录就是本节点状态目录、且父进程已死（PPid=1）。
// 手机上可能同时装着 agent-vscreen，它的桥也叫 libtsbridge.so，
// 靠工作目录区分，绝不误杀。活着的监督者拥有的子进程不碰，
// 竞争启动者等下面的文件锁。
func exeName(p string) string { return filepath.Base(strings.TrimSuffix(p, " (deleted)")) }

func orphanBridge(procDir string, exe string, stateDir os.FileInfo) bool {
	binary, err := os.Readlink(filepath.Join(procDir, "exe"))
	if err != nil || exeName(binary) != exeName(exe) {
		return false
	}
	cwd, err := os.Stat(filepath.Join(procDir, "cwd"))
	if err != nil || !os.SameFile(cwd, stateDir) {
		return false
	}
	status, err := os.ReadFile(filepath.Join(procDir, "status"))
	if err != nil {
		return false
	}
	for _, line := range strings.Split(string(status), "\n") {
		if fields := strings.Fields(line); len(fields) == 2 && fields[0] == "PPid:" {
			return fields[1] == "1"
		}
	}
	return false
}

func stopStale(dir string) {
	exe, err := os.Readlink("/proc/self/exe")
	if err != nil {
		return
	}
	stateDir, err := os.Stat(dir)
	if err != nil {
		return
	}
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return
	}
	for _, entry := range entries {
		pid, err := strconv.Atoi(entry.Name())
		if err != nil || pid <= 1 || pid == os.Getpid() {
			continue
		}
		procDir := filepath.Join("/proc", entry.Name())
		if !orphanBridge(procDir, exe, stateDir) {
			continue
		}
		proc, err := os.FindProcess(pid)
		if err != nil {
			continue
		}
		fmt.Printf("TS_LOG=清理孤儿 tsbridge pid=%d\n", pid)
		if orphanBridge(procDir, exe, stateDir) && proc.Signal(syscall.SIGTERM) == nil {
			for i := 0; i < 30 && orphanBridge(procDir, exe, stateDir); i++ {
				time.Sleep(100 * time.Millisecond)
			}
			if orphanBridge(procDir, exe, stateDir) {
				_ = proc.Kill()
			}
		}
		_ = proc.Release()
	}
}

// ---- 登录健壮性（学 agent-vscreen）----

// hasSavedLogin：这个节点以前登录过（存了 profile），不管后端现在怎么说。
func hasSavedLogin(lc interface {
	ProfileStatus(context.Context) (ipn.LoginProfile, []ipn.LoginProfile, error)
}) bool {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	cur, _, err := lc.ProfileStatus(ctx)
	return err == nil && cur.ID != "" && cur.UserProfile.LoginName != ""
}

// controlUnreachable：健康信息说的是连不上控制服务器（不是被拒绝登录）。
func controlUnreachable(health []string) bool {
	for _, h := range health {
		l := strings.ToLower(h)
		for _, w := range []string{"deadline exceeded", "fetch control key", "unable to connect", "coordination server", "timeout", "timed out", "connection refused", "no route", "network is unreachable", "dial tcp", "eof", "tls handshake"} {
			if strings.Contains(l, w) {
				return true
			}
		}
	}
	return false
}

func loginError(health []string) string {
	for _, h := range health {
		if i := strings.Index(h, "last login error was: "); i >= 0 {
			return strings.TrimSpace(h[i+len("last login error was: "):])
		}
	}
	return ""
}

// ---- DNS（解析器本体在 dns.go）----
// 安卓没有 /etc/resolv.conf，Go 子进程默认解析不了任何域名，
// controlplane.tailscale.com 解析失败 -> 登录链接永远不生成。
// 手机各网络的 DNS 由 Kotlin 经 TS_DNS 喂进来，公共 DNS 延迟兜底。
func setupDNS(servers []string) {
	r := newResolver(servers, publicDNS)
	net.DefaultResolver = r
	// controlclient 在 tsnet 启动时拷贝这个字段，它的默认是另一个
	// net.Resolver，不会跟随新的 net.DefaultResolver。
	dnscache.Get().Forward = r
	fmt.Printf("TS_LOG=dns servers=%s (+public fallback)\n", strings.Join(servers, ","))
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

// 安卓 11+ 禁止应用经 netlink 列接口/查路由，tsnet 默认的 netmon
// 接口枚举会被 SELinux 拒（route ip+net: netlinkrib: permission denied），
// Up() 直接失败、登录链接永远不生成。学 agent-vscreen tsbridge 的
// setupInterfaces：注册自定义接口获取器，net.Interfaces() 失败时用
// UDP connect 8.8.8.8:53 拿本机 IP，合成一个 wlan0 接口返回。
func setupInterfaces() {
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		ifs, err := net.Interfaces()
		if err == nil && len(ifs) > 0 {
			out := make([]netmon.Interface, 0, len(ifs))
			for i := range ifs {
				out = append(out, netmon.Interface{Interface: &ifs[i]})
			}
			return out, nil
		}
		c, derr := net.Dial("udp4", "8.8.8.8:53")
		if derr != nil {
			return nil, errors.Join(err, derr)
		}
		ip := c.LocalAddr().(*net.UDPAddr).IP
		c.Close()
		iface := &net.Interface{Index: 1, MTU: 1500, Name: "wlan0",
			Flags: net.FlagUp | net.FlagRunning | net.FlagMulticast}
		return []netmon.Interface{{Interface: iface,
			AltAddrs: []net.Addr{&net.IPNet{IP: ip, Mask: net.CIDRMask(24, 32)}}}}, nil
	})
	fmt.Printf("TS_LOG=interfaces getter registered (netlink 绕过)\n")
}

// ---- 转发：HTTP 反向代理 + secret 头 + WhoIs（学 agent-vscreen proxy.go）----
// 用 Rewrite 不用 Director：Director 返回后 ReverseProxy 会删掉调用方在
// Connection 头里点名的头，我们塞的 secret 头也在其中，会被伪造绕过。
const maxBody = 1 << 20

func bounded(h http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.ContentLength > maxBody {
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			w.Header().Set("Connection", "close")
			w.WriteHeader(http.StatusRequestEntityTooLarge)
			fmt.Fprintf(w, `{"ok":false,"error":"request body over %d bytes"}`, maxBody)
			return
		}
		if r.Body != nil && r.Body != http.NoBody && r.ContentLength != 0 {
			r.Body = http.MaxBytesReader(w, r.Body, maxBody)
		}
		h.ServeHTTP(w, r)
	})
}

func tailnetProxy(target, secret string, who func(*http.Request) string) *httputil.ReverseProxy {
	to := &url.URL{Scheme: "http", Host: target}
	return &httputil.ReverseProxy{
		FlushInterval: -1, // /pending 长轮询要即时刷出去
		Rewrite: func(pr *httputil.ProxyRequest) {
			pr.SetURL(to)
			pr.Out.Host = pr.In.Host
			h := pr.Out.Header
			// 剥掉调用方自带的一切内部头，防伪造 secret/peer 身份
			for k := range h {
				lk := strings.ToLower(k)
				if strings.HasPrefix(lk, "x-livegalgame-") ||
					strings.HasPrefix(lk, "x-avs-") ||
					strings.HasPrefix(lk, "x-vscreen-") {
					delete(h, k)
				}
			}
			h.Set("X-LiveGalGame-Tailnet", secret)
			h.Set("X-LiveGalGame-Peer", who(pr.In))
		},
		ErrorHandler: func(w http.ResponseWriter, r *http.Request, err error) {
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			w.WriteHeader(http.StatusBadGateway)
			fmt.Fprintf(w, `{"ok":false,"error":"本地服务没回应: %s"}`,
				strings.ReplaceAll(err.Error(), `"`, `'`))
		},
	}
}

func envOr(k, def string) string {
	if v := strings.TrimSpace(os.Getenv(k)); v != "" {
		return v
	}
	return def
}

var errLockHeld = errors.New("另一个内置 Tailscale 节点还在运行（文件锁被占）")

func main() {
	// 父进程（应用）没了就跟着退，别留孤儿节点占着同一把 node key：
	// 内核在父进程死时发 SIGTERM，再加 ppid 轮询兜底信号丢失。
	ppid := os.Getppid()
	_, _, _ = syscall.RawSyscall(syscall.SYS_PRCTL,
		syscall.PR_SET_PDEATHSIG, uintptr(syscall.SIGTERM), 0)
	if os.Getppid() != ppid || ppid == 1 {
		fmt.Printf("TS_ERROR=应用进程已不在，tsbridge 退出\n")
		os.Exit(4)
	}
	go func() {
		for range time.Tick(2 * time.Second) {
			if os.Getppid() != ppid {
				fmt.Printf("TS_ERROR=应用进程已不在，tsbridge 退出\n")
				os.Exit(4)
			}
		}
	}()
	if os.Getenv("TS_SECRET") == "" {
		fmt.Printf("TS_ERROR=TS_SECRET 缺失，tsbridge 退出\n")
		os.Exit(2)
	}
	setupInterfaces()
	os.Setenv("TS_NO_LOGS_NO_SUPPORT", "true")
	// 进程内退避重试：瞬时错误（listen 失败等）不用等 Kotlin 拉起；
	// 跑满 60 秒才挂的重置退避。文件锁被活节点占着则直接退出，
	// 交给 Kotlin 监督线程退避（避免两个节点同 key 互相踢）。
	restarts := 0
	for {
		t0 := time.Now()
		err := run()
		if errors.Is(err, errLockHeld) {
			fmt.Printf("TS_ERROR=%v\n", err)
			os.Exit(3)
		}
		if time.Since(t0) > 60*time.Second {
			restarts = 0
		}
		wait := time.Duration(1<<min(restarts, 5)) * time.Second
		if wait > 30*time.Second {
			wait = 30 * time.Second
		}
		restarts++
		fmt.Printf("TS_ERROR=%v，%d 秒后重试\n", err, int(wait/time.Second))
		mu.Lock()
		lastAuth, lastIP, lastSt = "", "", ""
		mu.Unlock()
		time.Sleep(wait)
	}
}

func run() error {
	stateDir := envOr("TS_STATE_DIR", "tsnet-state")
	hostname := envOr("TS_HOSTNAME", "livegalgame")
	forwardPort := envOr("TS_FORWARD_PORT", "18766")
	secret := os.Getenv("TS_SECRET")
	setupDNS(dnsServerList(os.Getenv("TS_DNS")))
	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		return err
	}
	// 启动前清同状态目录的孤儿（父进程已死的那种），再拿文件锁：
	// 一个身份只许一个节点，两个桥同 key 会在控制面/中继上轮流被踢。
	stopStale(stateDir)
	lockFile, err := os.OpenFile(filepath.Join(stateDir, ".bridge.lock"),
		os.O_CREATE|os.O_RDWR, 0o600)
	if err != nil {
		return err
	}
	deadline := time.Now().Add(20 * time.Second)
	for {
		if err := syscall.Flock(int(lockFile.Fd()),
			syscall.LOCK_EX|syscall.LOCK_NB); err == nil {
			break
		}
		if time.Now().After(deadline) {
			lockFile.Close()
			return errLockHeld
		}
		time.Sleep(500 * time.Millisecond)
	}
	defer syscall.Flock(int(lockFile.Fd()), syscall.LOCK_UN)
	defer lockFile.Close()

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
	if err := srv.Start(); err != nil {
		return err
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return err
	}
	// 状态轮询：可靠拿到 AuthURL / BackendState / IP / 健康区分，
	// 不依赖日志里那一次性的登录链接。
	go pollStatus(srv, lc)

	ln, err := srv.Listen("tcp", ":"+forwardPort)
	if err != nil {
		return err
	}
	defer ln.Close()
	rp := tailnetProxy("127.0.0.1:"+forwardPort, secret,
		func(r *http.Request) string {
			who := r.RemoteAddr
			ctx, cancel := context.WithTimeout(r.Context(), 3*time.Second)
			defer cancel()
			if wi, err := lc.WhoIs(ctx, r.RemoteAddr); err == nil && wi != nil {
				name := ""
				if wi.UserProfile != nil {
					name = wi.UserProfile.LoginName
				}
				if wi.Node != nil {
					name += " @ " + strings.TrimSuffix(wi.Node.ComputedName, ".")
				}
				if name = strings.TrimSpace(name); name != "" {
					who = name
				}
			}
			mu.Lock()
			lastPeer = who
			mu.Unlock()
			return who
		})
	return (&http.Server{
		Handler:           bounded(rp),
		ReadHeaderTimeout: 30 * time.Second,
	}).Serve(ln)
}

func sanitizeField(s string) string {
	s = strings.ReplaceAll(s, ";", " ")
	s = strings.ReplaceAll(s, "\n", " ")
	return strings.TrimSpace(s)
}

func pollStatus(srv *tsnet.Server, lc *local.Client) {
	// 登录链接请求限频：NeedsLogin 无链接时主动 StartLoginInteractive，
	// 最多每 20 秒一次（tsnet 自己只在恰好 NeedsLogin 的瞬间要一次，
	// 错过就永远没链接；登出/链接过期后同理）。
	var loginMu sync.Mutex
	var lastKick time.Time
	kick := func(force bool) {
		loginMu.Lock()
		if !force && time.Since(lastKick) < 20*time.Second {
			loginMu.Unlock()
			return
		}
		lastKick = time.Now()
		loginMu.Unlock()
		go func() {
			ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
			defer cancel()
			if err := lc.StartLoginInteractive(ctx); err != nil {
				fmt.Printf("TS_LOG=StartLoginInteractive 失败: %v\n", err)
			}
		}()
	}

	var needSince time.Time
	var link string
	var linkSince time.Time
	var keptLogin bool
	// 健康区分：Running 只说登录了，能不能连上看控制面和 home 中继。
	var wasUp, everUp bool
	var runningSince, downSince time.Time
	var flaps []time.Time
	var lastHealthLine string
	var lastHealthAt time.Time

	for {
		time.Sleep(2 * time.Second)
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		st, err := lc.Status(ctx)
		cancel()
		if err != nil {
			continue
		}
		state := st.BackendState
		controlOK, relayOK, connecting := true, true, false
		relay, problem := "", ""
		downS := 0

		if state == "NeedsLogin" && st.AuthURL == "" {
			if needSince.IsZero() {
				needSince = time.Now()
			}
			// 有保存登录又连不上控制服务器（断网/代理/刚启动头几秒）时
			// 后端也报 NeedsLogin 无链接。这时主动要新登录会把保存的
			// 登录扔掉、逼用户重登。保住它：报 Reconnecting 等服务器
			// 回来；服务器有回应且一分钟后仍要登录，才要新链接。
			saved := hasSavedLogin(lc)
			if saved && (controlUnreachable(st.Health) ||
				time.Since(needSince) < time.Minute) {
				state = "Reconnecting"
				problem = strings.Join(st.Health, "; ")
				if !keptLogin {
					keptLogin = true
					fmt.Printf("TS_LOG=有保存登录但连不上服务器，保住登录等重连: %s\n",
						sanitizeField(problem))
				}
			} else if srv.AuthKey == "" {
				if saved {
					fmt.Printf("TS_LOG=保存登录被服务器拒绝，重新要登录链接\n")
				}
				kick(false)
			}
		} else {
			needSince = time.Time{}
			keptLogin = false
		}
		// 登录链接放久了会过期（用户走开、标签页丢了）：10 分钟换新链接，
		// 设置页按钮永远别打开死页面。
		if st.BackendState == "NeedsLogin" && st.AuthURL != "" {
			if st.AuthURL != link {
				link, linkSince = st.AuthURL, time.Now()
			}
			if time.Since(linkSince) > 10*time.Minute && srv.AuthKey == "" {
				kick(true)
				linkSince = time.Now()
			}
		} else {
			link = ""
		}
		if st.AuthURL != "" {
			reportAuth(st.AuthURL)
		}
		if state != "Running" {
			runningSince, wasUp, everUp = time.Time{}, false, false
			if problem == "" {
				problem = strings.Join(st.Health, "; ")
			}
			if le := loginError(st.Health); le != "" && state == "NeedsLogin" {
				problem = "last login error: " + le
			}
			controlOK = !controlUnreachable(st.Health)
			relayOK = false
		} else {
			if runningSince.IsZero() {
				runningSince = time.Now()
			}
			var probs []string
			for _, h := range st.Health {
				l := strings.ToLower(h)
				switch {
				case strings.Contains(l, "coordination server"):
					controlOK = false
					probs = append(probs, h)
				case strings.Contains(l, "relay server"):
					relayOK = false
					probs = append(probs, h)
				}
			}
			if st.Self != nil {
				relay = st.Self.Relay
				if relay == "" {
					relayOK = false
				}
			}
			// 后端对中继缺失的警告有 10 秒宽限，Running 头几秒没警告
			// 不等于连上了；连上过一次之前都算 connecting，不算掉线。
			if time.Since(runningSince) < 12*time.Second {
				relayOK = false
			}
			problem = strings.Join(probs, "; ")
			up := controlOK && relayOK
			if up != wasUp {
				if !up && everUp {
					downSince = time.Now()
					flaps = append(flaps, time.Now())
					fmt.Printf("TS_LOG=link down control_ok=%v relay=%q relay_ok=%v %s\n",
						controlOK, relay, relayOK, sanitizeField(problem))
				} else if up && !everUp {
					fmt.Printf("TS_LOG=link up %ds after Running relay=%q\n",
						int(time.Since(runningSince)/time.Second), relay)
				} else if up {
					fmt.Printf("TS_LOG=link up again after %ds relay=%q\n",
						int(time.Since(downSince)/time.Second), relay)
				}
				if up {
					everUp = true
				}
				wasUp = up
			}
			connecting = !everUp
			if !up && everUp {
				downS = int(time.Since(downSince) / time.Second)
			}
			cut := time.Now().Add(-10 * time.Minute)
			for len(flaps) > 0 && flaps[0].Before(cut) {
				flaps = flaps[1:]
			}
		}

		mu.Lock()
		if state != lastSt {
			lastSt = state
			fmt.Printf("TS_STATE=%s\n", state)
		}
		if len(st.TailscaleIPs) > 0 {
			ip := ""
			for _, a := range st.TailscaleIPs {
				if a.Is4() {
					ip = a.String()
				}
			}
			if ip == "" {
				ip = st.TailscaleIPs[0].String()
			}
			if ip != lastIP {
				lastIP = ip
				fmt.Printf("TS_IP=%s\n", ip)
			}
		}
		peer := lastPeer
		mu.Unlock()

		b2i := func(b bool) int {
			if b {
				return 1
			}
			return 0
		}
		healthLine := fmt.Sprintf(
			"TS_HEALTH=state=%s;control_ok=%d;relay_ok=%d;relay=%s;connecting=%d;down_s=%d;flaps=%d;problem=%s;peer=%s",
			state, b2i(controlOK), b2i(relayOK), sanitizeField(relay),
			b2i(connecting), downS, len(flaps),
			sanitizeField(problem), sanitizeField(peer))
		// down_s 每 2 秒变会刷屏：只在其它字段变、或 30 秒心跳时发。
		// Kotlin 靠心跳判进程假死，靠 down_s 判长时间不通触发重启。
		stable := healthLine
		if i := strings.Index(stable, ";down_s="); i >= 0 {
			if j := strings.Index(stable[i+1:], ";"); j >= 0 {
				stable = stable[:i] + stable[i+1+j:]
			}
		}
		if stable != lastHealthLine || time.Since(lastHealthAt) >= 30*time.Second {
			lastHealthLine = stable
			lastHealthAt = time.Now()
			fmt.Println(healthLine)
		}
	}
}
