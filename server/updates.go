package main

import (
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"time"

	_ "golang.org/x/crypto/x509roots/fallback" // the image is FROM scratch: no CA certificates on disk
)

// apiVersion is this server's API version. Raise it when the app needs something
// new from the server; keep changes backwards compatible for older apps (add
// fields, don't rename or remove them).
const apiVersion = 1

// appRelease is version.json, published next to kaavalu.apk.
type appRelease struct {
	VersionCode  int64  `json:"versionCode"`
	VersionName  string `json:"versionName"`
	MinServerAPI int    `json:"minServerApi"` // oldest server API the app works with
}

// compatible reports whether this server can serve the app release.
func (v appRelease) compatible() bool { return v.MinServerAPI <= apiVersion }

func readRelease(dir string) (appRelease, error) {
	var v appRelease
	b, err := os.ReadFile(filepath.Join(dir, "version.json"))
	if err == nil {
		err = json.Unmarshal(b, &v)
	}
	if err == nil && v.VersionCode == 0 {
		err = fmt.Errorf("version.json has no versionCode")
	}
	return v, err
}

// followReleases keeps dir up to date with the latest GitHub release of repo
// (e.g. "sumanthaka/kaavalu"), checking every 2 hours. A release replaces the local
// APK only if it is newer, so builds uploaded with tools/publish_app.sh are kept.
// Android itself refuses an update signed with a different key.
func followReleases(repo, dir string) {
	client := &http.Client{Timeout: 10 * time.Minute}
	for {
		if err := fetchRelease(client, repo, dir); err != nil {
			log.Printf("app updates: %v", err)
		}
		time.Sleep(2 * time.Hour)
	}
}

func fetchRelease(client *http.Client, repo, dir string) error {
	resp, err := client.Get("https://api.github.com/repos/" + repo + "/releases/latest")
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusNotFound {
		return nil // no release yet
	}
	if resp.StatusCode != 200 {
		return fmt.Errorf("GitHub: %s", resp.Status)
	}
	var rel struct {
		Assets []struct {
			Name string `json:"name"`
			URL  string `json:"browser_download_url"`
		} `json:"assets"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&rel); err != nil {
		return err
	}
	urls := map[string]string{}
	for _, a := range rel.Assets {
		urls[a.Name] = a.URL
	}
	if urls["version.json"] == "" || urls["kaavalu.apk"] == "" {
		return fmt.Errorf("latest release has no kaavalu.apk and version.json")
	}

	tmp, err := os.MkdirTemp(dir, ".download-")
	if err != nil {
		return err
	}
	defer os.RemoveAll(tmp)
	if err := download(client, urls["version.json"], filepath.Join(tmp, "version.json")); err != nil {
		return err
	}
	latest, err := readRelease(tmp)
	if err != nil {
		return err
	}
	if have, err := readRelease(dir); err == nil && have.VersionCode >= latest.VersionCode {
		return nil
	}
	if !latest.compatible() {
		// Checked again every 2 hours, and at start after the server is updated.
		log.Printf("app updates: %s is waiting for a server update (needs API %d, this server has %d)",
			latest.VersionName, latest.MinServerAPI, apiVersion)
		return nil
	}
	if err := download(client, urls["kaavalu.apk"], filepath.Join(tmp, "kaavalu.apk")); err != nil {
		return err
	}
	// APK first, then the version, so the app never sees a version without its file.
	if err := os.Rename(filepath.Join(tmp, "kaavalu.apk"), filepath.Join(dir, "kaavalu.apk")); err != nil {
		return err
	}
	if err := os.Rename(filepath.Join(tmp, "version.json"), filepath.Join(dir, "version.json")); err != nil {
		return err
	}
	log.Printf("app updates: now offering %s from GitHub", latest.VersionName)
	return nil
}

func download(client *http.Client, url, path string) error {
	resp, err := client.Get(url)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return fmt.Errorf("download %s: %s", filepath.Base(path), resp.Status)
	}
	f, err := os.Create(path)
	if err != nil {
		return err
	}
	if _, err := io.Copy(f, io.LimitReader(resp.Body, 200<<20)); err != nil {
		f.Close()
		return err
	}
	return f.Close()
}
