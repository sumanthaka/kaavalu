# Developing Kaavalu

You only need this to change Kaavalu. To use it, follow the [README](../README.md).
[AGENTS.md](../AGENTS.md) explains the design rules, above all how to avoid
overloading the NVR.

## How it fits together

```
cameras ─ NVR (records) ─┬─ detector (Python) ─→ Telegram
                         │        └─ detections.sqlite3
                         └─ server (Go) ←── Tailscale ──→ Android app
```

| Path | What it is |
|---|---|
| `main.py`, `person_detection/` | Detector and Telegram alerts |
| `server/` | API and RTSP proxy to the NVR. The NVR password stays here |
| `app/tsbridge/` | Go library that embeds Tailscale (tsnet) in the Android app |
| `app/android/` | The app (Jetpack Compose, Media3) |
| `tools/telegram_watchdog.py` | Cron job that warns when the detector, server, NVR, recording or disk has a problem |

## Other NVR brands

Kaavalu uses Dahua-style addresses. Another brand needs its own in these places:

| What | Where |
|---|---|
| Live stream for detection | `nvr_stream_url` in `main.py` |
| Live and playback streams for the app | `server/rtsp.go` |
| Finding recordings | `server/nvr.go` |
| Checking the login and reading camera names | `ask_nvr` and `parse_channels` in `tools/setup.py` |

Live view is mostly a different address. Recordings take more work, because each
brand has its own way to search them.

Pull requests are welcome, even for live view only. If you'd rather ask for a brand,
[open an issue](https://github.com/sumanthaka/kaavalu/issues/new) with:

- the brand and model
- its RTSP addresses for live view and playback, if you know them
- a link to its API documentation, if there is any
- whether you can test changes on it, since I only have my own NVR

Leave out passwords, serial numbers and public IP addresses.

## Docker images

`.github/workflows/images.yml` builds both images for Intel/AMD and ARM, and publishes
them when `main` changes. To run your own changes, use
`docker compose up -d --build`.

## The app

You need the Android SDK and NDK, JDK 17+, Go and `gomobile`.

```bash
# 1. The Tailscale bridge
(cd app/tsbridge && mkdir -p ../android/app/libs && \
  gomobile bind -target=android/arm64 -androidapi 26 -o ../android/app/libs/tsbridge.aar .)

# 2. The APK
(cd app/android && ./gradlew assembleDebug)
```

## App updates

The server offers new versions inside the app ("Update available" on the home
screen, checked each time the app opens). It gets them from:

- **GitHub releases** (`APP_UPDATES_REPO`, default `sumanthaka/kaavalu`), checked
  every 2 hours. Pushing a tag like `v2026.12.21` builds, signs and publishes a
  release (`.github/workflows/release.yml`).
- **Your own builds**, uploaded with `tools/publish_app.sh <server ssh host>`.

The newest version wins. Android installs an update only if it is signed with
the same key as the installed app, so keep a backup of the key. To sign your
own builds (e.g. in a fork), create a key once:

```bash
keytool -genkeypair -keystore kaavalu-release.jks -storetype PKCS12 \
  -alias kaavalu -keyalg RSA -keysize 4096 -validity 36500 -dname CN=Kaavalu
```

Then either set `signing.store` and `signing.password` in
`app/android/local.properties` (not in git), or add the repository secrets
`KAAVALU_KEYSTORE` (the file, base64) and `KAAVALU_KEYSTORE_PASSWORD`, and point
`APP_UPDATES_REPO` at your fork.

## Tests

```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt pytest
pytest -q
```

Server: `cd server && go test ./...`
