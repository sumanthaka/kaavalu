# Settings

`tools/setup.py` writes the settings you need to `.env`. Everything else has a
default; [.env.example](../.env.example) lists it all. After a change, run
`docker compose up -d`.

## Cameras

Cameras are one setting, `id:channel:name`, shared by the detector and the server:

```
CAMERAS=gate:1:Front Gate|garden:2:Garden
```

## Telegram

Set `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_ID`. `ALERT_WATCH_LINK` adds the
**Watch recording** button. It points to a small page on GitHub Pages that hands
the camera and time to the app; they stay on the phone and never reach the page's
server. The setup script uses `https://sumanthaka.github.io/kaavalu/open/`. To
host the page yourself, fork the repo, turn on Pages (branch `main`, folder
`/docs`) and use your own address. Without this setting, alerts have no button.

## Warnings when something stops

`tools/telegram_watchdog.py` sends one warning per problem and one message when
it clears: the detector stopped, the server not answering, the NVR unreachable, a
camera not recording for `RECORDING_STALE_MINUTES` (15), or less than
`DISK_MIN_FREE_GB` (5) free on the server's disk. Run it every minute with
`crontab -e`:

```
* * * * * cd /path/to/kaavalu && python3 tools/telegram_watchdog.py
```

## Everything else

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
