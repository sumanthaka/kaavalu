// cctv-server is the backend for the Home CCTV app. It runs on the CCTV server machine,
// listens only on the Tailscale address, and offers:
//
//	:8080  JSON API: cameras, NVR recording range, detections
//	:8554  RTSP proxy to the NVR for live view and playback (NVR login stays here)
package main

import (
	"database/sql"
	"encoding/json"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
	_ "time/tzdata" // the image has no zone files

	_ "modernc.org/sqlite"
)

type Camera struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Channel int    `json:"channel"`
}

func env(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

// parseCameraList reads CAMERAS, the camera list shared with the detector:
// "id:channel:name|..." e.g. "gate:4:Outside Gate|sitout:3:Sitout".
func parseCameraList(raw string) []Camera {
	var cams []Camera
	for _, item := range strings.Split(raw, "|") {
		parts := strings.SplitN(strings.TrimSpace(item), ":", 3)
		if len(parts) < 2 {
			continue
		}
		ch, err := strconv.Atoi(strings.TrimSpace(parts[1]))
		if err != nil {
			log.Printf("CAMERAS: skipping %q (channel must be a number)", item)
			continue
		}
		id := strings.TrimSpace(parts[0])
		name := id
		if len(parts) == 3 && strings.TrimSpace(parts[2]) != "" {
			name = strings.TrimSpace(parts[2])
		}
		cams = append(cams, Camera{ID: id, Name: name, Channel: ch})
	}
	return cams
}

// parseCameras reads the older CAMERA_CHANNELS (gate=4|backroad=1) and CAMERA_NAMES (gate=Outside Gate|...).
func parseCameras(channels, names string) []Camera {
	nameOf := map[string]string{}
	for _, item := range strings.Split(names, "|") {
		if k, v, ok := strings.Cut(item, "="); ok {
			nameOf[strings.TrimSpace(k)] = strings.TrimSpace(v)
		}
	}
	var cams []Camera
	for _, item := range strings.Split(channels, "|") {
		k, v, ok := strings.Cut(item, "=")
		ch, err := strconv.Atoi(strings.TrimSpace(v))
		if !ok || err != nil {
			continue
		}
		id := strings.TrimSpace(k)
		name := nameOf[id]
		if name == "" {
			name = id
		}
		cams = append(cams, Camera{ID: id, Name: name, Channel: ch})
	}
	return cams
}

// listen retries until the address exists (Tailscale may start after us at boot).
func listen(addr string) net.Listener {
	for {
		ln, err := net.Listen("tcp", addr)
		if err == nil {
			return ln
		}
		log.Printf("listen %s: %v; retrying", addr, err)
		time.Sleep(5 * time.Second)
	}
}

type server struct {
	cams         []Camera
	nvr          *NVR
	db           *sql.DB
	mu           sync.Mutex
	since        map[string]time.Time // earliest recording per camera
	maxPlaybacks int
	appDir       string
	at           time.Time
	clips        *clipMaker
	status       recordingStatus
}

// recordingStart returns the earliest recording per camera, cached for 10 minutes.
func (s *server) recordingStart() map[string]time.Time {
	s.mu.Lock()
	defer s.mu.Unlock()
	if time.Since(s.at) < 10*time.Minute && s.since != nil {
		return s.since
	}
	since := map[string]time.Time{}
	for _, c := range s.cams {
		t, err := s.nvr.EarliestRecording(c.Channel)
		if err != nil {
			log.Printf("recording range for %s: %v", c.ID, err)
			if old, ok := s.since[c.ID]; ok {
				since[c.ID] = old
			}
			continue
		}
		since[c.ID] = t
	}
	s.since, s.at = since, time.Now()
	return since
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(v)
}

func (s *server) routes() http.Handler {
	mux := http.NewServeMux()
	// App updates: tools/publish_app.sh uploads kaavalu.apk and version.json here.
	mux.HandleFunc("GET /api/app", func(w http.ResponseWriter, r *http.Request) {
		v, err := readRelease(s.appDir)
		if err == nil && !v.compatible() {
			log.Printf("app updates: not offering %s: needs server API %d, this server has %d", v.VersionName, v.MinServerAPI, apiVersion)
			err = fmt.Errorf("needs a newer server")
		}
		if err != nil {
			writeJSON(w, 404, map[string]any{"error": "no app published"})
			return
		}
		writeJSON(w, 200, v)
	})
	mux.HandleFunc("GET /app.apk", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/vnd.android.package-archive")
		http.ServeFile(w, r, filepath.Join(s.appDir, "kaavalu.apk"))
	})
	mux.HandleFunc("GET /api/clip", s.clips.handle(s.cams))
	mux.HandleFunc("GET /api/status", s.status.handle(s.nvr, s.cams))
	mux.HandleFunc("GET /api/health", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, map[string]any{"ok": true, "api": apiVersion, "time": time.Now().UTC()})
	})
	mux.HandleFunc("GET /api/cameras", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, map[string]any{"cameras": s.cams, "maxPlaybacks": s.maxPlaybacks})
	})
	mux.HandleFunc("GET /api/recordings", func(w http.ResponseWriter, r *http.Request) {
		out := map[string]string{}
		for id, t := range s.recordingStart() {
			out[id] = t.UTC().Format(time.RFC3339)
		}
		writeJSON(w, 200, map[string]any{"earliest": out})
	})
	// GET /api/detections?camera=gate&from=RFC3339&to=RFC3339&limit=200
	// Newest first, and only events the NVR still has video for.
	mux.HandleFunc("GET /api/detections", func(w http.ResponseWriter, r *http.Request) {
		q := r.URL.Query()
		limit, _ := strconv.Atoi(q.Get("limit"))
		if limit <= 0 || limit > 5000 {
			limit = 200
		}
		to := time.Now()
		if v := q.Get("to"); v != "" {
			if t, err := time.Parse(time.RFC3339, v); err == nil {
				to = t
			}
		}
		var from time.Time
		if v := q.Get("from"); v != "" {
			if t, err := time.Parse(time.RFC3339, v); err == nil {
				from = t
			}
		}
		since := s.recordingStart()
		type event struct {
			Time       string  `json:"time"`
			Camera     string  `json:"camera"`
			Object     string  `json:"object"`
			Confidence float64 `json:"confidence"`
		}
		events := []event{}
		for _, c := range s.cams {
			if cam := q.Get("camera"); cam != "" && cam != c.ID {
				continue
			}
			start, ok := since[c.ID]
			if !ok {
				continue // without the recording range we cannot promise video
			}
			if from.After(start) {
				start = from
			}
			rows, err := s.db.Query(`SELECT timestamp, object_class, confidence FROM detections
				WHERE camera_id = ? AND timestamp >= ? AND timestamp <= ? ORDER BY timestamp DESC LIMIT ?`,
				c.ID, start.UTC().Format("2006-01-02T15:04:05+00:00"), to.UTC().Format("2006-01-02T15:04:05+00:00"), limit)
			if err != nil {
				writeJSON(w, 503, map[string]string{"error": "history unavailable"})
				log.Printf("detections query: %v", err)
				return
			}
			for rows.Next() {
				var e event
				if rows.Scan(&e.Time, &e.Object, &e.Confidence) == nil {
					e.Camera = c.ID
					events = append(events, e)
				}
			}
			rows.Close()
		}
		// Merge cameras newest first and trim to the limit (timestamps sort as text).
		sortEvents(events, func(a, b event) bool { return a.Time > b.Time })
		if len(events) > limit {
			events = events[:limit]
		}
		writeJSON(w, 200, map[string]any{"events": events})
	})
	return mux
}

func sortEvents[T any](items []T, less func(a, b T) bool) {
	for i := 1; i < len(items); i++ {
		for j := i; j > 0 && less(items[j], items[j-1]); j-- {
			items[j], items[j-1] = items[j-1], items[j]
		}
	}
}

func main() {
	zoneName := env("NVR_TIMEZONE", "UTC")
	zone, err := time.LoadLocation(zoneName)
	if err != nil {
		log.Fatalf("NVR_TIMEZONE %q: %v", zoneName, err)
	}
	nvrZone = zone

	cams := parseCameraList(os.Getenv("CAMERAS"))
	if len(cams) == 0 { // older two-list format
		cams = parseCameras(os.Getenv("CAMERA_CHANNELS"), os.Getenv("CAMERA_NAMES"))
	}
	if len(cams) == 0 {
		log.Fatal("CAMERAS must be set, e.g. CAMERAS=gate:4:Outside Gate|sitout:3:Sitout")
	}
	nvr := NewNVR(os.Getenv("NVR_HOST"), os.Getenv("NVR_ONVIF_USERNAME"), os.Getenv("NVR_ONVIF_PASSWORD"))
	if nvr.Host == "" || nvr.User == "" || nvr.Pass == "" {
		log.Fatal("NVR_HOST, NVR_ONVIF_USERNAME and NVR_ONVIF_PASSWORD must be set")
	}
	db, err := sql.Open("sqlite", "file:"+env("DETECTION_DB_PATH", "/data/detections.sqlite3")+"?mode=ro&_pragma=busy_timeout(5000)")
	if err != nil {
		log.Fatal(err)
	}
	// Listen on this machine's Tailscale address only: the server has no login of its own.
	host := os.Getenv("LISTEN_HOST")
	if host == "" {
		log.Fatal("LISTEN_HOST must be set to this machine's Tailscale address")
	}
	byID := map[string]Camera{}
	for _, c := range cams {
		byID[c.ID] = c
	}
	maxPlaybacks, err := strconv.Atoi(env("MAX_PLAYBACKS", "4"))
	if err != nil || maxPlaybacks < 1 {
		log.Fatalf("MAX_PLAYBACKS must be a whole number of at least 1")
	}
	rtspAddr := net.JoinHostPort(host, env("RTSP_PORT", "8554"))
	clipMax, err := strconv.Atoi(env("CLIP_MAX_SECONDS", "120"))
	if err != nil || clipMax < 5 {
		log.Fatalf("CLIP_MAX_SECONDS must be a whole number of at least 5")
	}
	s := &server{cams: cams, nvr: nvr, db: db, maxPlaybacks: maxPlaybacks, appDir: env("APP_DIR", "/app-release"),
		clips: &clipMaker{rtsp: rtspAddr, maxSeconds: clipMax}}

	if repo := env("APP_UPDATES_REPO", ""); repo != "" {
		go followReleases(repo, s.appDir)
	}

	go func() {
		ln := listen(rtspAddr)
		log.Printf("RTSP proxy on %s", ln.Addr())
		(&RTSPProxy{NVR: nvr, Cameras: byID, MaxPlaybacks: maxPlaybacks}).Serve(ln)
	}()
	ln := listen(net.JoinHostPort(host, env("API_PORT", "8080")))
	log.Printf("API on %s, %d cameras", ln.Addr(), len(cams))
	log.Fatal(http.Serve(ln, s.routes()))
}
