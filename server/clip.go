package main

import (
	"bytes"
	"context"
	"fmt"
	"log"
	"net/http"
	"os"
	"os/exec"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Clips are recorded from this server's own RTSP proxy, so they count against
// MAX_PLAYBACKS like any other recording and the NVR login never appears on
// ffmpeg's command line. Playback runs at normal speed: a 30 s clip takes about 30 s.
const minClipSeconds = 5

type clipMaker struct {
	rtsp       string // this server's RTSP proxy, host:port
	maxSeconds int    // CLIP_MAX_SECONDS
	busy       sync.Mutex
}

// GET /api/clip?camera=gate&start=<unix seconds>&seconds=30 returns an MP4.
func (c *clipMaker) handle(cams []Camera) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		q := r.URL.Query()
		var cam *Camera
		for i := range cams {
			if cams[i].ID == q.Get("camera") {
				cam = &cams[i]
			}
		}
		start, errStart := strconv.ParseInt(q.Get("start"), 10, 64)
		seconds, errSeconds := strconv.Atoi(q.Get("seconds"))
		switch {
		case cam == nil:
			writeJSON(w, 400, map[string]string{"error": "unknown camera"})
			return
		case errStart != nil || errSeconds != nil || seconds < minClipSeconds || seconds > c.maxSeconds:
			writeJSON(w, 400, map[string]string{"error": fmt.Sprintf("start and seconds (%d to %d) are required", minClipSeconds, c.maxSeconds)})
			return
		case time.Unix(start, 0).Add(time.Duration(seconds) * time.Second).After(time.Now()):
			writeJSON(w, 400, map[string]string{"error": "that part has not been recorded yet"})
			return
		}
		// One clip at a time: the NVR is easily overloaded.
		if !c.busy.TryLock() {
			writeJSON(w, 429, map[string]string{"error": "another clip is being saved; try again when it is done"})
			return
		}
		defer c.busy.Unlock()

		file, err := os.CreateTemp("", "clip-*.mp4")
		if err != nil {
			writeJSON(w, 500, map[string]string{"error": "no space for the clip"})
			return
		}
		file.Close()
		defer os.Remove(file.Name())

		ctx, cancel := context.WithTimeout(r.Context(), time.Duration(seconds+60)*time.Second)
		defer cancel()
		var stderr bytes.Buffer
		cmd := exec.CommandContext(ctx, "ffmpeg", "-nostdin", "-loglevel", "error",
			"-rtsp_transport", "tcp", "-timeout", "15000000",
			"-i", fmt.Sprintf("rtsp://%s/playback/%s?start=%d", c.rtsp, cam.ID, start),
			"-t", strconv.Itoa(seconds),
			"-map", "0:v:0", "-map", "0:a:0?",
			"-c:v", "copy", "-c:a", "aac", "-b:a", "64k",
			"-movflags", "+faststart", "-y", file.Name())
		cmd.Stderr = &stderr
		began := time.Now()
		if err := cmd.Run(); err != nil {
			msg := strings.TrimSpace(stderr.String())
			log.Printf("clip %s at %d (%d s): %v: %s", cam.ID, start, seconds, err, firstLine(msg))
			if strings.Contains(msg, "453") {
				writeJSON(w, 503, map[string]string{"error": "all recordings are in use on other devices"})
			} else {
				writeJSON(w, 502, map[string]string{"error": "the NVR could not play that part"})
			}
			return
		}
		log.Printf("clip %s at %d (%d s) saved in %s", cam.ID, start, seconds, time.Since(began).Round(time.Second))
		name := fmt.Sprintf("kaavalu-%s-%s.mp4", cam.ID, time.Unix(start, 0).In(nvrZone).Format("2006-01-02-1504"))
		w.Header().Set("Content-Type", "video/mp4")
		w.Header().Set("Content-Disposition", `attachment; filename="`+name+`"`)
		http.ServeFile(w, r, file.Name())
	}
}

func firstLine(s string) string {
	line, _, _ := strings.Cut(s, "\n")
	return line
}
