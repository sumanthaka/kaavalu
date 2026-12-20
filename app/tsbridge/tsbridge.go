// Package tsbridge runs a Tailscale node (tsnet) inside the Android app and exposes
// tailnet services on 127.0.0.1, so the video player can connect with a plain
// rtsp://127.0.0.1:<port>/... URL. No Tailscale app or VPN permission is needed.
//
// Built into an Android library with: gomobile bind -target=android -androidapi 26
package tsbridge

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

// InterfaceGetter is implemented in Kotlin. Android blocks apps from listing network
// interfaces through netlink, so the app passes them in from Java's NetworkInterface.
// Format, one interface per line: name|index|mtu|flags|addr/prefix,addr/prefix
// flags bits: 1 up, 2 broadcast, 4 loopback, 8 point-to-point, 16 multicast.
type InterfaceGetter interface {
	GetInterfaces() string
}

var (
	mu       sync.Mutex
	server *tsnet.Server
	open   []net.Listener
)

// Start joins the tailnet (using authKey on first run; afterwards the saved state in
// dir is enough) and forwards local ports to tailnet addresses. forwards is
// "18080=<server>:8080,18554=<server>:8554".
// It blocks until the node is connected or 90 seconds pass.
func Start(dir, authKey, hostname, forwards string, ifaces InterfaceGetter) error {
	mu.Lock()
	defer mu.Unlock()
	if server != nil {
		return nil
	}
	// Android apps have no HOME or cache dir that Tailscale's logging recognises.
	os.Setenv("HOME", dir)
	os.Setenv("TS_LOGS_DIR", dir)
	os.Setenv("TS_NO_LOGS_NO_SUPPORT", "true")
	if ifaces != nil {
		netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
			return parseInterfaces(ifaces.GetInterfaces()), nil
		})
	}
	s := &tsnet.Server{
		Dir:      dir,
		Hostname: hostname,
		AuthKey:  authKey,
		Logf:     func(format string, args ...any) {}, // tsnet is very chatty
		UserLogf: log.Printf,
	}
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	if _, err := s.Up(ctx); err != nil {
		s.Close()
		return fmt.Errorf("could not connect to Tailscale: %w", err)
	}
	var listeners []net.Listener
	for _, pair := range strings.Split(forwards, ",") {
		port, target, ok := strings.Cut(strings.TrimSpace(pair), "=")
		if !ok {
			continue
		}
		ln, err := net.Listen("tcp", "127.0.0.1:"+port)
		if err != nil {
			for _, l := range listeners {
				l.Close()
			}
			s.Close()
			return err
		}
		listeners = append(listeners, ln)
		go forward(s, ln, target)
	}
	server, open = s, listeners
	return nil
}

// LoginRequired reports whether this device has never joined (an auth key is needed).
func LoginRequired(dir string) bool {
	_, err := os.Stat(dir + "/tailscaled.state")
	return err != nil
}

func forward(s *tsnet.Server, ln net.Listener, target string) {
	for {
		local, err := ln.Accept()
		if err != nil {
			if !errors.Is(err, net.ErrClosed) {
				log.Printf("tsbridge: accept: %v", err)
			}
			return
		}
		go func() {
			defer local.Close()
			ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
			remote, err := s.Dial(ctx, "tcp", target)
			cancel()
			if err != nil {
				log.Printf("tsbridge: dial %s: %v", target, err)
				return
			}
			defer remote.Close()
			done := make(chan struct{}, 2)
			go func() { io.Copy(remote, local); done <- struct{}{} }()
			go func() { io.Copy(local, remote); done <- struct{}{} }()
			<-done
		}()
	}
}

// Status returns a short human-readable connection state.
func Status() string {
	mu.Lock()
	s := server
	mu.Unlock()
	if s == nil {
		return "Not started"
	}
	lc, err := s.LocalClient()
	if err != nil {
		return "Error: " + err.Error()
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil {
		return "Error: " + err.Error()
	}
	ips := make([]string, 0, len(st.TailscaleIPs))
	for _, ip := range st.TailscaleIPs {
		ips = append(ips, ip.String())
	}
	return st.BackendState + " " + strings.Join(ips, ", ")
}

// Stop disconnects from the tailnet; the saved login is kept.
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	for _, l := range open {
		l.Close()
	}
	if server != nil {
		server.Close()
	}
	server, open = nil, nil
}

func parseInterfaces(raw string) []netmon.Interface {
	var out []netmon.Interface
	for _, line := range strings.Split(strings.TrimSpace(raw), "\n") {
		f := strings.Split(line, "|")
		if len(f) != 5 {
			continue
		}
		index, _ := strconv.Atoi(f[1])
		mtu, _ := strconv.Atoi(f[2])
		bits, _ := strconv.Atoi(f[3])
		var flags net.Flags
		for bit, flag := range map[int]net.Flags{1: net.FlagUp, 2: net.FlagBroadcast, 4: net.FlagLoopback, 8: net.FlagPointToPoint, 16: net.FlagMulticast} {
			if bits&bit != 0 {
				flags |= flag
			}
		}
		iface := netmon.Interface{Interface: &net.Interface{Name: f[0], Index: index, MTU: mtu, Flags: flags}}
		for _, cidr := range strings.Split(f[4], ",") {
			if prefix, err := netip.ParsePrefix(strings.TrimSpace(cidr)); err == nil {
				iface.AltAddrs = append(iface.AltAddrs, &net.IPNet{
					IP:   prefix.Addr().AsSlice(),
					Mask: net.CIDRMask(prefix.Bits(), prefix.Addr().BitLen()),
				})
			}
		}
		out = append(out, iface)
	}
	return out
}
