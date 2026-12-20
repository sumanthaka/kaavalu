package main

import (
	"bufio"
	"encoding/base64"
	"fmt"
	"io"
	"log"
	"net"
	"net/url"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"
)

func stdBase64(s string) string { return base64.StdEncoding.EncodeToString([]byte(s)) }

// RTSPProxy lets the app open friendly URLs without NVR credentials:
//
//	rtsp://server:8554/live/gate            (sub-stream, 720p)
//	rtsp://server:8554/live/gate?quality=main
//	rtsp://server:8554/playback/gate?start=2026-12-20T08:05:00Z[&end=...]
//
// Requests are rewritten to the NVR's URLs and signed with the NVR login here, so
// the password never leaves the server. Media flows over the same TCP connection
// (RTP interleaved), and is copied through untouched.
type RTSPProxy struct {
	NVR     *NVR
	Cameras map[string]Camera
	// MaxPlaybacks caps how many recordings the NVR is asked to play at once, across
	// all devices (MAX_PLAYBACKS, default 4). A small NVR can restart when asked for
	// too many, and it stops recording while it does.
	MaxPlaybacks int

	mu        sync.Mutex
	playbacks []net.Conn // open playback sessions, oldest first
}

func hostOf(a net.Addr) string {
	if h, _, err := net.SplitHostPort(a.String()); err == nil {
		return h
	}
	return a.String()
}

// claimPlayback takes a playback slot for c. When all slots are in use, the oldest
// playback from the same device is closed: the app opens the new recordings a
// moment before it closes the old ones when you jump in time. Another device's
// playback is never closed; the new one is refused instead, so two phones can't
// keep closing each other's videos (that loop is what restarted the NVR).
func (p *RTSPProxy) claimPlayback(c net.Conn) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	device := hostOf(c.RemoteAddr())
	for len(p.playbacks) >= p.MaxPlaybacks {
		i := slices.IndexFunc(p.playbacks, func(x net.Conn) bool { return hostOf(x.RemoteAddr()) == device })
		if i < 0 {
			return false
		}
		old := p.playbacks[i]
		p.playbacks = slices.Delete(p.playbacks, i, i+1)
		old.Close()
	}
	p.playbacks = append(p.playbacks, c)
	return true
}

func (p *RTSPProxy) releasePlayback(c net.Conn) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if i := slices.Index(p.playbacks, c); i >= 0 {
		p.playbacks = slices.Delete(p.playbacks, i, i+1)
	}
}

// idleConn drops devices that vanished without hanging up (a phone that lost its
// signal), so they can't hold a playback slot for long. Players send a keep-alive
// at least every minute, even when paused.
type idleConn struct{ net.Conn }

func (c idleConn) Read(b []byte) (int, error) {
	c.Conn.SetReadDeadline(time.Now().Add(3 * time.Minute))
	return c.Conn.Read(b)
}

func (c idleConn) Write(b []byte) (int, error) {
	c.Conn.SetWriteDeadline(time.Now().Add(2 * time.Minute))
	return c.Conn.Write(b)
}

func (p *RTSPProxy) Serve(ln net.Listener) {
	for {
		c, err := ln.Accept()
		if err != nil {
			log.Printf("rtsp: accept: %v", err)
			return
		}
		go p.handle(c)
	}
}

func (p *RTSPProxy) nvrBase() string { return "rtsp://" + p.NVR.Host + ":554" }

// mapURI turns a proxy URI into the NVR URI. NVR URIs (e.g. SETUP .../trackID=0
// built from the NVR's Content-Base) pass through unchanged.
func (p *RTSPProxy) mapURI(raw string) (string, error) {
	if raw == "*" || strings.HasPrefix(raw, p.nvrBase()) {
		return raw, nil
	}
	u, err := url.Parse(raw)
	if err != nil {
		return "", err
	}
	parts := strings.SplitN(strings.TrimPrefix(u.Path, "/"), "/", 3)
	if len(parts) < 2 {
		return "", fmt.Errorf("unknown path %q", u.Path)
	}
	cam, ok := p.Cameras[parts[1]]
	if !ok {
		return "", fmt.Errorf("unknown camera %q", parts[1])
	}
	suffix := ""
	if len(parts) == 3 {
		suffix = "/" + parts[2]
	}
	q := u.Query()
	switch parts[0] {
	case "live":
		subtype := 1
		if q.Get("quality") == "main" {
			subtype = 0
		}
		return fmt.Sprintf("%s/cam/realmonitor?channel=%d&subtype=%d%s", p.nvrBase(), cam.Channel, subtype, suffix), nil
	case "playback":
		start, err := parseTime(q.Get("start"))
		if err != nil {
			return "", fmt.Errorf("bad start: %v", err)
		}
		end := start.Add(6 * time.Hour)
		if q.Get("end") != "" {
			if end, err = parseTime(q.Get("end")); err != nil {
				return "", fmt.Errorf("bad end: %v", err)
			}
		}
		f := "2006_01_02_15_04_05"
		return fmt.Sprintf("%s/cam/playback?channel=%d&starttime=%s&endtime=%s%s", p.nvrBase(), cam.Channel,
			start.In(nvrZone).Format(f), end.In(nvrZone).Format(f), suffix), nil
	}
	return "", fmt.Errorf("unknown path %q", u.Path)
}

func parseTime(s string) (time.Time, error) {
	if n, err := strconv.ParseInt(s, 10, 64); err == nil {
		return time.Unix(n, 0), nil
	}
	return time.Parse(time.RFC3339, s)
}

type rtspMessage struct {
	firstLine string
	headers   []string // "Name: value"
	body      []byte
}

func readMessage(r *bufio.Reader) (*rtspMessage, error) {
	m := &rtspMessage{}
	length := 0
	for {
		line, err := r.ReadString('\n')
		if err != nil {
			return nil, err
		}
		line = strings.TrimRight(line, "\r\n")
		if m.firstLine == "" {
			if line == "" {
				continue
			}
			m.firstLine = line
			continue
		}
		if line == "" {
			break
		}
		if k, v, ok := strings.Cut(line, ":"); ok && strings.EqualFold(strings.TrimSpace(k), "Content-Length") {
			length, _ = strconv.Atoi(strings.TrimSpace(v))
		}
		m.headers = append(m.headers, line)
	}
	if length > 0 {
		m.body = make([]byte, length)
		if _, err := io.ReadFull(r, m.body); err != nil {
			return nil, err
		}
	}
	return m, nil
}

func (m *rtspMessage) bytes() []byte {
	var b strings.Builder
	b.WriteString(m.firstLine + "\r\n")
	for _, h := range m.headers {
		b.WriteString(h + "\r\n")
	}
	b.WriteString("\r\n")
	return append([]byte(b.String()), m.body...)
}

func (m *rtspMessage) header(name string) string {
	for _, h := range m.headers {
		if k, v, ok := strings.Cut(h, ":"); ok && strings.EqualFold(strings.TrimSpace(k), name) {
			return strings.TrimSpace(v)
		}
	}
	return ""
}

func (m *rtspMessage) dropHeader(name string) {
	kept := m.headers[:0]
	for _, h := range m.headers {
		if k, _, _ := strings.Cut(h, ":"); !strings.EqualFold(strings.TrimSpace(k), name) {
			kept = append(kept, h)
		}
	}
	m.headers = kept
}

func (p *RTSPProxy) handle(raw net.Conn) {
	defer raw.Close()
	client := idleConn{raw}
	cr := bufio.NewReader(client)

	// Look at the first request before contacting the NVR, so a refused playback
	// never reaches it.
	first, err := readMessage(cr)
	if err != nil {
		return
	}
	if f := strings.Fields(first.firstLine); len(f) == 3 && strings.Contains(f[1], "/playback/") {
		if !p.claimPlayback(raw) {
			log.Printf("rtsp: refused playback from %s: %d recordings already playing on other devices", hostOf(raw.RemoteAddr()), p.MaxPlaybacks)
			client.Write([]byte(fmt.Sprintf("RTSP/1.0 453 Not Enough Bandwidth\r\nCSeq: %s\r\n\r\n", first.header("CSeq"))))
			return
		}
		defer p.releasePlayback(raw)
	}

	nvr, err := net.DialTimeout("tcp", p.NVR.Host+":554", 10*time.Second)
	if err != nil {
		log.Printf("rtsp: dial NVR: %v", err)
		return
	}
	defer nvr.Close()
	nvrReader := bufio.NewReader(nvr)

	// Get the NVR's auth challenge up front, so every client request can be signed
	// and NVR replies can then be copied straight through to the client.
	probe := fmt.Sprintf("OPTIONS %s/ RTSP/1.0\r\nCSeq: 0\r\nUser-Agent: homecctv-server\r\n\r\n", p.nvrBase())
	if _, err := nvr.Write([]byte(probe)); err != nil {
		return
	}
	resp, err := readMessage(nvrReader)
	if err != nil {
		log.Printf("rtsp: NVR probe: %v", err)
		return
	}
	var ch *challenge
	if www := resp.header("WWW-Authenticate"); www != "" {
		c := parseChallenge(www)
		ch = &c
	}
	go func() { io.Copy(client, nvrReader); raw.Close() }()

	nc := 0
	for m := first; ; {
		fields := strings.Fields(m.firstLine)
		if len(fields) != 3 {
			return
		}
		uri, err := p.mapURI(fields[1])
		if err != nil {
			log.Printf("rtsp: %s %s: %v", fields[0], fields[1], err)
			client.Write([]byte(fmt.Sprintf("RTSP/1.0 404 Not Found\r\nCSeq: %s\r\n\r\n", m.header("CSeq"))))
			return
		}
		if fields[0] == "DESCRIBE" || fields[0] == "PLAY" {
			log.Printf("rtsp: %s %s from %s", fields[0], fields[1], raw.RemoteAddr())
		}
		m.firstLine = fields[0] + " " + uri + " " + fields[2]
		m.dropHeader("Authorization")
		if ch != nil {
			nc++
			m.headers = append(m.headers, "Authorization: "+ch.authorization(p.NVR.User, p.NVR.Pass, fields[0], uri, nc))
		}
		if _, err := nvr.Write(m.bytes()); err != nil {
			return
		}
		if m, err = nextRequest(cr, nvr); err != nil {
			return
		}
	}
}

// nextRequest reads the client's next RTSP request, passing any interleaved RTCP
// frames it sends in between straight to the NVR.
func nextRequest(cr *bufio.Reader, nvr net.Conn) (*rtspMessage, error) {
	for {
		b, err := cr.Peek(1)
		if err != nil {
			return nil, err
		}
		if b[0] != '$' {
			return readMessage(cr)
		}
		hdr := make([]byte, 4)
		if _, err := io.ReadFull(cr, hdr); err != nil {
			return nil, err
		}
		frame := make([]byte, 4+(int(hdr[2])<<8|int(hdr[3])))
		copy(frame, hdr)
		if _, err := io.ReadFull(cr, frame[4:]); err != nil {
			return nil, err
		}
		if _, err := nvr.Write(frame); err != nil {
			return nil, err
		}
	}
}
