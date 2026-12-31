// 内置 Tailscale 节点：学 kilolonion/agent-vscreen 的 tsbridge 路子。
// 用官方 tsnet 在应用进程外以子进程方式加入 tailnet，不装 Tailscale App、
// 不占系统 VPN；把 tailnet 进来的连接转发到本机 127.0.0.1 的 HTTP 服务。
// 状态通过 stdout 行协议报给 Kotlin：AUTH_URL= / TS_IP= / TS_ERROR=
package main

import (
	"context"
	"fmt"
	"io"
	"net"
	"os"
	"time"

	"tailscale.com/tsnet"
)

func main() {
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
			msg := fmt.Sprintf(format, args...)
			// tsnet 把登录链接打在日志里，挑出来报给上层
			if contains(msg, "https://login.tailscale.com/") {
				fmt.Printf("AUTH_URL=%s\n", extractURL(msg))
			}
		},
	}
	defer srv.Close()

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Minute)
	defer cancel()
	status, err := srv.Up(ctx)
	if err != nil {
		fmt.Printf("TS_ERROR=%v\n", err)
		os.Exit(1)
	}
	if len(status.TailscaleIPs) > 0 {
		fmt.Printf("TS_IP=%s\n", status.TailscaleIPs[0].String())
	}
	ln, err := srv.Listen("tcp", ":"+forwardPort)
	if err != nil {
		fmt.Printf("TS_ERROR=%v\n", err)
		os.Exit(1)
	}
	defer ln.Close()
	for {
		conn, err := ln.Accept()
		if err != nil {
			fmt.Printf("TS_ERROR=%v\n", err)
			return
		}
		go forward(conn, "127.0.0.1:"+forwardPort)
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

func contains(s, sub string) bool {
	for i := 0; i+len(sub) <= len(s); i++ {
		if s[i:i+len(sub)] == sub {
			return true
		}
	}
	return false
}

func extractURL(s string) string {
	start := -1
	for i := 0; i+8 <= len(s); i++ {
		if s[i:i+8] == "https://" {
			start = i
			break
		}
	}
	if start < 0 {
		return s
	}
	end := start
	for end < len(s) && s[end] != ' ' && s[end] != '\n' && s[end] != '\t' {
		end++
	}
	return s[start:end]
}
