package main

import (
	"crypto/md5"
	"crypto/rand"
	"crypto/tls"
	"encoding/hex"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// nvrZone is the time zone the NVR's clock is set to (NVR_TIMEZONE, default
// UTC). Recording times and playback URLs use NVR local time.
var nvrZone = time.UTC

// challenge is a parsed WWW-Authenticate header (Digest or Basic).
type challenge struct {
	scheme, realm, nonce, qop, opaque string
}

func parseChallenge(header string) challenge {
	c := challenge{}
	scheme, rest, _ := strings.Cut(strings.TrimSpace(header), " ")
	c.scheme = scheme
	for _, part := range splitParams(rest) {
		k, v, _ := strings.Cut(part, "=")
		v = strings.Trim(strings.TrimSpace(v), `"`)
		switch strings.ToLower(strings.TrimSpace(k)) {
		case "realm":
			c.realm = v
		case "nonce":
			c.nonce = v
		case "qop":
			c.qop = v
		case "opaque":
			c.opaque = v
		}
	}
	return c
}

// splitParams splits on commas outside quotes.
func splitParams(s string) []string {
	var out []string
	var b strings.Builder
	quoted := false
	for _, r := range s {
		switch {
		case r == '"':
			quoted = !quoted
			b.WriteRune(r)
		case r == ',' && !quoted:
			out = append(out, b.String())
			b.Reset()
		default:
			b.WriteRune(r)
		}
	}
	return append(out, b.String())
}

func md5hex(s string) string {
	sum := md5.Sum([]byte(s))
	return hex.EncodeToString(sum[:])
}

// authorization builds the Authorization header value for one request.
func (c challenge) authorization(user, pass, method, uri string, nc int) string {
	if strings.EqualFold(c.scheme, "Basic") {
		return "Basic " + basicAuth(user, pass)
	}
	ha1 := md5hex(user + ":" + c.realm + ":" + pass)
	ha2 := md5hex(method + ":" + uri)
	if strings.Contains(c.qop, "auth") {
		cnonceBytes := make([]byte, 8)
		rand.Read(cnonceBytes)
		cnonce := hex.EncodeToString(cnonceBytes)
		ncs := fmt.Sprintf("%08x", nc)
		resp := md5hex(ha1 + ":" + c.nonce + ":" + ncs + ":" + cnonce + ":auth:" + ha2)
		h := fmt.Sprintf(`Digest username="%s", realm="%s", nonce="%s", uri="%s", qop=auth, nc=%s, cnonce="%s", response="%s"`,
			user, c.realm, c.nonce, uri, ncs, cnonce, resp)
		if c.opaque != "" {
			h += fmt.Sprintf(`, opaque="%s"`, c.opaque)
		}
		return h
	}
	resp := md5hex(ha1 + ":" + c.nonce + ":" + ha2)
	return fmt.Sprintf(`Digest username="%s", realm="%s", nonce="%s", uri="%s", response="%s"`, user, c.realm, c.nonce, uri, resp)
}

func basicAuth(user, pass string) string {
	return strings.TrimRight(stdBase64(user+":"+pass), "\n")
}

// NVR talks to a Dahua-style NVR's HTTP API.
type NVR struct {
	Host, User, Pass string
	client           *http.Client
}

func NewNVR(host, user, pass string) *NVR {
	return &NVR{Host: host, User: user, Pass: pass, client: &http.Client{
		Timeout: 15 * time.Second,
		// The NVR has a self-signed certificate and is only reached on the home LAN.
		Transport: &http.Transport{TLSClientConfig: &tls.Config{InsecureSkipVerify: true}},
	}}
}

// get performs a digest-authenticated GET of a /cgi-bin path and returns the body.
func (n *NVR) get(pathAndQuery string) (string, error) {
	u := "https://" + n.Host + pathAndQuery
	resp, err := n.client.Get(u)
	if err != nil {
		return "", err
	}
	io.Copy(io.Discard, resp.Body)
	resp.Body.Close()
	if resp.StatusCode == http.StatusUnauthorized {
		ch := parseChallenge(resp.Header.Get("WWW-Authenticate"))
		req, _ := http.NewRequest("GET", u, nil)
		req.Header.Set("Authorization", ch.authorization(n.User, n.Pass, "GET", pathAndQuery, 1))
		resp, err = n.client.Do(req)
		if err != nil {
			return "", err
		}
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("NVR %s: HTTP %d", strings.SplitN(pathAndQuery, "?", 2)[0], resp.StatusCode)
	}
	return string(body), err
}

// EarliestRecording returns the start of the oldest recording on a channel (1-based).
func (n *NVR) EarliestRecording(channel int) (time.Time, error) {
	body, err := n.get("/cgi-bin/mediaFileFind.cgi?action=factory.create")
	if err != nil {
		return time.Time{}, err
	}
	object := strings.TrimSpace(strings.TrimPrefix(strings.TrimSpace(body), "result="))
	defer func() {
		n.get("/cgi-bin/mediaFileFind.cgi?action=close&object=" + object)
		n.get("/cgi-bin/mediaFileFind.cgi?action=destroy&object=" + object)
	}()
	now := time.Now().In(nvrZone)
	q := url.Values{}
	q.Set("action", "findFile")
	q.Set("object", object)
	q.Set("condition.Channel", fmt.Sprint(channel))
	q.Set("condition.StartTime", now.AddDate(0, 0, -120).Format("2006-01-02 15:04:05"))
	q.Set("condition.EndTime", now.Format("2006-01-02 15:04:05"))
	if _, err := n.get("/cgi-bin/mediaFileFind.cgi?" + strings.ReplaceAll(q.Encode(), "+", "%20")); err != nil {
		return time.Time{}, err
	}
	body, err = n.get("/cgi-bin/mediaFileFind.cgi?action=findNextFile&object=" + object + "&count=1")
	if err != nil {
		return time.Time{}, err
	}
	for _, line := range strings.Split(body, "\n") {
		if v, ok := strings.CutPrefix(strings.TrimSpace(line), "items[0].StartTime="); ok {
			return time.ParseInLocation("2006-01-02 15:04:05", v, nvrZone)
		}
	}
	return time.Time{}, fmt.Errorf("no recordings found on channel %d", channel)
}
