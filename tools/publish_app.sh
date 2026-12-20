#!/usr/bin/env bash
# Build a signed release of the app and upload it to the CCTV server, which then
# offers it as an update inside the app ("Update available" on the home screen).
#
#   tools/publish_app.sh <ssh host> [project folder on the server, default: kaavalu]
#
# Needs signing.store and signing.password in app/android/local.properties.
set -euo pipefail

host=${1:?usage: tools/publish_app.sh <ssh host> [project folder]}
dir=${2:-kaavalu}
cd "$(dirname "$0")/../app/android"

grep -q '^signing.store=' local.properties 2>/dev/null ||
  { echo "Set signing.store and signing.password in app/android/local.properties" >&2; exit 1; }

./gradlew -q assembleRelease
out=app/build/outputs/apk/release
python3 - "$out/output-metadata.json" gradle.properties > "$out/version.json" <<'PY'
import json, sys
e = json.load(open(sys.argv[1]))["elements"][0]
api = next(l.split("=", 1)[1].strip() for l in open(sys.argv[2]) if l.startswith("kaavalu.minServerApi="))
print(json.dumps({"versionCode": e["versionCode"], "versionName": e["versionName"], "minServerApi": int(api)}))
PY

ssh "$host" "mkdir -p '$dir/app-release'"
scp -q "$out/app-release.apk" "$host:$dir/app-release/kaavalu.apk.new"
scp -q "$out/version.json" "$host:$dir/app-release/version.json.new"
# APK first, then the version, so the app never sees a version without its file.
ssh "$host" "cd '$dir/app-release' && mv kaavalu.apk.new kaavalu.apk && mv version.json.new version.json"
echo "Published $(cat "$out/version.json")"
