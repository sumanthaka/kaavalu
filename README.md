<p align="center"><img src="docs/icon.png" width="128" alt="Kaavalu app icon"></p>

# Kaavalu

[Website](https://sumanthaka.github.io/kaavalu/)

*Kaavalu* means "guard". I built it for my own home, to add alerts and a simple
family app on top of the NVR (the box that records the cameras) we already had. The
NVR keeps recording as before; nothing here replaces it.

It runs on a small Linux computer next to the NVR:

- **Telegram alerts** with a photo when a person or vehicle appears. Parked vehicles
  are left out. A button on each alert opens the recording at that moment.
- **Android app** with live view, synced playback of all cameras, a list of
  detections, and clips you can save.
- **Warnings** when something stops working, such as a camera that isn't recording.

<p align="center"><a href="https://sumanthaka.github.io/kaavalu/#video"><img src="docs/video-cover.jpg" width="640" alt="A Kaavalu alert on a phone: a photo of a person, with a Watch recording button"><br>▶ Watch the 48-second demo</a></p>

<p align="center"><sub>Demo camera footage: <a href="https://github.com/intel-iot-devkit/sample-videos">Intel sample-videos</a>, <a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>, resized and looped.</sub></p>

The app reaches the server over Tailscale, which is built in, so there is no camera
company's cloud. Alert photos go through Telegram, if you turn alerts on.

## What you need

- **A Dahua-style NVR**, with HTTPS turned on. Many brands sell these under their own
  name. The setup script checks yours before it changes anything. For
  another kind, [open an issue or a pull request](docs/developing.md#other-nvr-brands).
- **An always-on Linux computer** on the same network. An old laptop is fine, and no
  graphics card is needed.
- **Android phones** (Android 8 or newer, 64-bit). There is no iPhone app.
- **A [Tailscale](https://tailscale.com) account.**

If you don't have an NVR, or want software that does the recording too,
[Frigate](https://frigate.video) is a better fit.

## Setup

**1. On the Linux computer,** run this in a terminal. Have your NVR's address and
login ready.

```bash
curl -fsSL https://sumanthaka.github.io/kaavalu/install.sh | bash
```

[The script](docs/install.sh) installs Docker and Tailscale if they're missing (it
asks first), checks the NVR login, finds your cameras, helps you connect Telegram,
and starts everything. The first start downloads a lot, so give it time.

Already have Docker and Tailscale? Clone this repo and run `python3 tools/setup.py`.

**2. On each phone,** install
[kaavalu.apk](https://github.com/sumanthaka/kaavalu/releases/latest/download/kaavalu.apk).
It asks for two things, once:

- **Server address:** the setup script shows it at the end.
- **Setup key:** a Tailscale
  [auth key](https://login.tailscale.com/admin/settings/keys). Make one for each phone.

The app offers new versions by itself. To update the server, run this in the
`kaavalu` folder: `git pull && docker compose pull && docker compose up -d`

**Something not working?** Run `docker compose logs --tail 50`, and
[open an issue](https://github.com/sumanthaka/kaavalu/issues) with what you see. Remove
passwords and addresses first.

## Security

**The server has no login of its own.** Tailscale is its only protection.
Do this before giving the app to anyone else:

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

## More

- [Settings](docs/settings.md): choose what to detect, get fewer alerts, use the graphics chip
- [Developing](docs/developing.md): how it works, building the app, running the tests

Issues, forks and pull requests are welcome.

## License

[GNU AGPL v3](LICENSE). You may use, change and share it. If you distribute a
modified version, or run one as a service for others, you must publish your
source under the same license.
