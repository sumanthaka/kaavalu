# Working on Kaavalu (notes for developers and coding agents)

## The NVR is fragile: protect the recording

Small NVRs restart when asked for too many sessions too fast, and they stop
recording while they restart. Opening about 60 playbacks in two minutes was
enough to do it.

- Never load-test against a real NVR. Count open sessions before adding streams.
- Every playback goes through the server's `MAX_PLAYBACKS` cap. A new playback
  may replace the same device's oldest one, but never another device's: closing
  someone else's makes their app reconnect and close yours, in a loop.
- Refuse before contacting the NVR: the server reads the client's first request
  first, so a refused playback never reaches it.
- In the app, retries are bounded (2, 4 and 8 s, then a Retry button). Failures
  reset only after a minute of smooth playing, so a stream that keeps
  connecting and dropping still runs out. A refusal (RTSP 453) shows "playing on
  another device" and never retries on its own.
- Jumps in time are debounced (0.7 s), and streams stop when the app goes to the
  background.

## Videos must never reconnect by accident

Each reconnect is a new NVR session, so the app keeps every video at the same
place in the Compose tree:

- Rotating, enlarging a camera or scrolling only re-measures. The recordings
  screen places all tiles in one custom `Layout` and scrolls them by offset,
  because a scroll container or a lazy list would re-parent or drop them.
- No `movableContentOf` (it crashed on rotation), no lazy lists for videos,
  `configChanges` in the manifest so the activity isn't recreated.
- With more cameras than `MAX_PLAYBACKS`, only that many play. Swapping one in
  closes the old one first and starts the new one 0.6 s later.

## Secrets and personal details stay out of git

- NVR login, Telegram token and chat ID live only in `.env`.
- The app asks for the server's address at setup; nothing about a network is
  built into the APK. Examples use `100.x.y.z` and `192.168.1.50`.
- The repo is public. Never copy anything from a real setup into code, comments,
  tests, docs, commit messages or pull requests: camera names and channels, network
  addresses, host names, chat names, logs or camera pictures. Example cameras are
  always `gate:1:Front Gate|garden:2:Garden`.
- The release signing key and its password stay outside git (`signing.*` in
  `app/android/local.properties`). Losing the key means every device must
  uninstall and set up again. CI signs releases from the `KAAVALU_KEYSTORE`
  secrets; only tag pushes run that workflow.
- Server API: `apiVersion` in `server/updates.go`; the app's minimum is
  `kaavalu.minServerApi` in `app/android/gradle.properties`. When the app starts
  needing something new from the server, raise both and deploy the server
  first: servers hold back app releases they can't serve. Server changes stay
  backwards compatible with older apps (add fields; don't rename or remove).
- Releases: push a tag `vYYYY.MM.DD` on `main`. Servers fetch the newest
  release every 2 hours; versionCode is build time in minutes, so newer always
  wins.
- Never print RTSP URLs with credentials in logs or output, or put them on a
  command line: the detector gives ffmpeg its stream URL on stdin.

## Building

- Server: `docker compose build server` compiles it; no Go needed on the host.
- `docs/install.sh` (served by GitHub Pages) installs what is missing, then runs
  `tools/setup.py`, which writes `.env`. A wrong NVR password must cost one login attempt,
  not several: NVRs lock the account after a few.
- Tailscale bridge: `gomobile bind -target=android/arm64 -androidapi 26` in
  `app/tsbridge`, output to `app/android/app/libs/tsbridge.aar`.
- App: `cd app/android && ./gradlew assembleDebug`.
- Detector image: installs CPU-only PyTorch first; the default one pulls
  several GB of unused NVIDIA libraries.
- Tests: `pytest -q` and `cd server && go test ./...`. Keep tests light; check
  changes on the real system instead.
- CI: `.github/workflows/ci.yml` (Python and Go tests, every PR) and `app.yml`
  (debug APK, only when `app/` changes). Neither uses the signing key.
