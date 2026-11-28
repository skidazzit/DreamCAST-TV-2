#!/usr/bin/env bash
set -euo pipefail

# Apply DreamCAST artwork to a local Telly checkout only after the Telly
# copyright owner has granted permission to create and distribute a derivative.
# Keep original authorship and required license notices.
if [[ $# -ne 3 ]]; then
  echo "Usage: bash apply-branding.sh <telly-source-dir> <dreamcast-icon.png> <dreamcast-tv-banner.png>" >&2
  exit 2
fi

SOURCE="$(cd "$1" && pwd)"
ICON="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"
BANNER="$(cd "$(dirname "$3")" && pwd)/$(basename "$3")"

if [[ ! -f "$SOURCE/app/build.gradle.kts" || ! -f "$SOURCE/app/src/main/AndroidManifest.xml" ]]; then
  echo "Invalid Telly Android source folder." >&2
  exit 1
fi
if [[ ! -f "$ICON" || ! -f "$BANNER" ]]; then
  echo "Missing supplied DreamCAST artwork." >&2
  exit 1
fi
if ! command -v sips >/dev/null 2>&1; then
  echo "This script uses macOS sips. Run on macOS." >&2
  exit 1
fi

# Only generated working trees may be patched, not upstream checkout.
if [[ -d "$SOURCE/.git" || -f "$SOURCE/.git" ]]; then
  echo "Use a disposable copy of Telly, not the original Git checkout." >&2
  exit 1
fi

python3 - "$SOURCE" <<'PY'
from pathlib import Path
import sys
root=Path(sys.argv[1])
settings=root/'settings.gradle.kts'
gradle=root/'app/build.gradle.kts'
values=root/'app/src/main/res/values/strings.xml'
if not (settings.exists() and gradle.exists() and values.exists()):
    raise SystemExit("Expected Telly build files not found.")
s=settings.read_text()
if 'rootProject.name = "telly"' not in s and 'rootProject.name = "DreamCAST TV"' not in s:
    raise SystemExit("Unexpected Telly Gradle settings.")
settings.write_text(s.replace('rootProject.name = "telly"', 'rootProject.name = "DreamCAST TV"'))

g=gradle.read_text()
if 'applicationId = "com.johncorser.telly"' not in g and 'applicationId = "tv.dreamcast.android"' not in g:
    raise SystemExit("Unexpected Telly applicationId.")
gradle.write_text(g.replace('applicationId = "com.johncorser.telly"', 'applicationId = "tv.dreamcast.android"'))

v=values.read_text()
if '<string name="app_name">telly</string>' not in v and '<string name="app_name">DreamCAST TV</string>' not in v:
    raise SystemExit("Unexpected Telly app name.")
v=v.replace('<string name="app_name">telly</string>', '<string name="app_name">DreamCAST TV</string>')
v=v.replace("telly doesn\\'t provide any sources of TV channels", "DreamCAST TV doesn\\'t provide TV channels")
values.write_text(v)
PY

res="$SOURCE/app/src/main/res"
mkdir -p "$res/drawable-nodpi" "$res/drawable"
cp "$ICON" "$res/drawable-nodpi/dreamcast_logo.png"
sips -s format png -z 180 320 "$BANNER" --out "$res/drawable/banner.png" >/dev/null
for density in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
  case "$density" in
    mdpi) pixels=48 ;;
    hdpi) pixels=72 ;;
    xhdpi) pixels=96 ;;
    xxhdpi) pixels=144 ;;
    xxxhdpi) pixels=192 ;;
  esac
  mkdir -p "$res/mipmap-$density"
  sips -s format png -z "$pixels" "$pixels" "$ICON" --out "$res/mipmap-$density/ic_launcher.png" >/dev/null
done

echo "DreamCAST TV launcher name, unique app ID, icon and banner added."
echo "Original Kotlin namespace stays unchanged to avoid breaking imports."
echo "Audit any remaining Telly labels and About credits before distributing."
