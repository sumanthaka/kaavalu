package main

import (
	"log"
	"net/http"
	"sync"
	"time"
)

// recordingStatus answers GET /api/status: how far each camera's recording
// reaches. tools/telegram_watchdog.py polls it every minute; the NVR is asked
// at most every 5 minutes, one camera at a time.
type recordingStatus struct {
	mu   sync.Mutex
	at   time.Time
	last map[string]cameraStatus
}

type cameraStatus struct {
	Name          string     `json:"name"`
	LastRecording *time.Time `json:"lastRecording"` // null if nothing in the last 6 hours
	Error         string     `json:"error,omitempty"`
}

func (st *recordingStatus) get(nvr *NVR, cams []Camera) map[string]cameraStatus {
	st.mu.Lock()
	defer st.mu.Unlock()
	if st.last != nil && time.Since(st.at) < 5*time.Minute {
		return st.last
	}
	out := map[string]cameraStatus{}
	for _, c := range cams {
		cs := cameraStatus{Name: c.Name}
		t, err := nvr.LatestRecording(c.Channel)
		if err != nil {
			log.Printf("recording status for %s: %v", c.ID, err)
			cs.Error = "could not ask the NVR"
		} else if !t.IsZero() {
			u := t.UTC()
			cs.LastRecording = &u
		}
		out[c.ID] = cs
	}
	st.last, st.at = out, time.Now()
	return out
}

func (st *recordingStatus) handle(nvr *NVR, cams []Camera) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, map[string]any{"time": time.Now().UTC(), "cameras": st.get(nvr, cams)})
	}
}
