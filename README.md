<p align="center"><img src="docs/icon.png" width="128" alt="Kaavalu app icon"></p>

# Kaavalu

*Kaavalu* means "guard". It adds smart alerts and a simple family app on top of
the NVR you already have. The NVR keeps recording as before; nothing here
replaces it.

- **Person and vehicle detection** (YOLO11n, runs on a CPU), or any other
  objects YOLO knows.
- **Telegram alerts** with a photo when someone or something new shows up, plus
  warnings when a camera or the detector stops. Parked vehicles are left out. Each alert's **Watch recording** button opens the app at
  that camera, just before the detection.
- **Android app**: live view, synced playback of all cameras, a list of
  detections, and **Save clip** to keep or share a stretch of recording (up to
  `CLIP_MAX_SECONDS`, saved to Movies/Kaavalu). Tailscale is built into the app, so there is no VPN app to switch on.

It is written for NVRs with Dahua-style RTSP and HTTP addresses, which many
brands use. Other NVRs need their own addresses in `server/rtsp.go` and
`server/nvr.go`.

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

## Setting up the server

Any always-on Linux machine on the same network as the NVR. You need Docker,
Go and Tailscale.

```bash
cp .env.example .env      # cameras, NVR login, Tailscale address, Telegram
(cd server && CGO_ENABLED=0 go build -ldflags="-s -w" -o cctv-server .)
docker compose up -d --build
```

Cameras are one setting, `id:channel:name`, shared by the detector and the server:

```
CAMERAS=gate:1:Front Gate|garden:2:Garden
```

**Telegram:** create a bot with @BotFather, add it to a group, and put the token
and the group's chat ID in `.env`. The **Watch recording** button goes through
`docs/open/` on GitHub Pages, which only hands the camera and time to the app
(they never reach the server). To use it, turn on Pages for your repo (Settings →
Pages → branch `main`, folder `/docs`) and set `ALERT_WATCH_LINK` to
`https://<github user>.github.io/<repo>/open/`. Without it, alerts have no button.

To be warned when something stops working, run the watchdog every minute from
cron. It sends one warning per problem and one message when it clears: the
detector stopped, the server not answering, the NVR unreachable, a camera not
recording for `RECORDING_STALE_MINUTES` (15), or less than `DISK_MIN_FREE_GB`
(5) free on the server's disk:

```
* * * * * cd /path/to/kaavalu && python3 tools/telegram_watchdog.py
```

## Building the app

You need the Android SDK and NDK, JDK 17+, Go and `gomobile`.

```bash
# 1. The Tailscale bridge
(cd app/tsbridge && mkdir -p ../android/app/libs && \
  gomobile bind -target=android/arm64 -androidapi 26 -o ../android/app/libs/tsbridge.aar .)

# 2. The APK
(cd app/android && ./gradlew assembleDebug)
```

On first launch the app asks for the server's Tailscale address and a Tailscale
auth key. After that it stays signed in.

### Updates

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

## Security

**The server has no login of its own.** Tailscale is its only protection:

- Set `SERVER_LISTEN_HOST` to the server's Tailscale address. Never expose ports
  8080 or 8554 to your LAN or the internet.
- Give phones a tag and let that tag reach only those two ports. In your
  Tailscale access controls:

```json
"tagOwners": { "tag:cctv-app": ["autogroup:admin"] },
"grants": [
  { "src": ["autogroup:member"], "dst": ["*"], "ip": ["*"] },
  { "src": ["tag:cctv-app"], "dst": ["100.x.y.z"], "ip": ["tcp:8080", "tcp:8554"] }
]
```

  Replace any default "allow all" rule, or tagged phones can still reach
  everything.
- Make setup keys with that tag. A lost phone can be removed from the Tailscale
  admin page.
- Secrets live only in `.env`. The detector keeps no images or video: it stores
  time, camera, object type and confidence.

## Settings worth knowing

- `MAX_PLAYBACKS` (default 4): how many recordings may play at once, across all
  devices. Small NVRs can restart when asked for too many. With more cameras
  than this, the app plays that many and the rest show "Tap to play".
- `NVR_TIMEZONE` and `ALERT_TIMEZONE` (default UTC): the NVR clock's zone and
  the zone used in alert messages.
- `VIDEO_DECODER` (default `auto`): camera video is decoded on an Intel or AMD
  graphics chip when the machine has one (Linux), which saves a lot of CPU, and
  on the CPU otherwise. Kaavalu decides this once, when it starts. Set `cpu` if
  cameras stay offline because an older chip can't decode their video format. If
  the log says the chip can't be used, try another chip with `VAAPI_DEVICE` (default
  `/dev/dri/renderD128`) or another driver with `LIBVA_DRIVER_NAME` (`iHD` or
  `i965` for Intel).
- `DETECT_CLASSES` (default `person,bicycle,car,motorcycle,bus,truck`): what to
  look for, from the [80 COCO classes](https://docs.ultralytics.com/datasets/detect/coco/).
  Put the most important first: when several are in view, that one is recorded.
- `DETECTION_RUNTIME` (default `openvino`): what runs YOLO. OpenVINO needs far
  less CPU than `pytorch` and finds the same objects. It converts the model once,
  at the first start; after replacing the `.pt` file, delete the
  `_openvino_model` folder next to it.

## Tests

```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt pytest
pytest -q
```

## Contributing

Issues, forks and pull requests are welcome.

## License

[GNU AGPL v3](LICENSE). You may use, change and share it. If you distribute a
modified version, or run one as a service for others, you must publish your
source under the same license.
