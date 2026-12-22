package main

import "testing"

func TestParseRecordings(t *testing.T) {
	body := "found=2\r\nitems[0].EndTime=2026-12-22 22:00:01\r\nitems[0].StartTime=2026-12-22 21:00:01\r\n" +
		"items[0].Type=cpv\r\nitems[1].EndTime=2026-12-22 22:24:30\r\nitems[1].StartTime=2026-12-22 22:00:01\r\n"
	got := parseRecordings(body)
	if len(got) != 2 || got[1].End.Format("15:04:05") != "22:24:30" || got[0].Start.Format("15:04:05") != "21:00:01" {
		t.Fatalf("parseRecordings = %+v", got)
	}
}
