#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP="$ROOT/DreamCAST-AndroidTV/app/src/main/res"
if [[ $# -ne 2 ]]; then
  echo "Usage: bash AndroidTV/install-dreamcast-art.sh /path/to/dreamcast-icon.png /path/to/dreamcast-tv-banner.png" >&2
  exit 2
fi
ICON="$1"
BANNER="$2"
for f in "$ICON" "$BANNER"; do
  if [[ ! -f "$f" ]]; then echo "Missing image: $f" >&2; exit 1; fi
done
command -v sips >/dev/null || { echo "Run this script on a Mac with sips." >&2; exit 1; }
mkdir -p "$APP/drawable-nodpi"
cp "$ICON" "$APP/drawable-nodpi/dreamcast_logo.png"
sips -s format png -z 180 320 "$BANNER" --out "$APP/drawable-nodpi/tv_banner.png" >/dev/null
for density in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
  case "$density" in
    mdpi) px=48;;
    hdpi) px=72;;
    xhdpi) px=96;;
    xxhdpi) px=144;;
    xxxhdpi) px=192;;
  esac
  mkdir -p "$APP/mipmap-$density"
  sips -s format png -z "$px" "$px" "$ICON" --out "$APP/mipmap-$density/ic_launcher.png" >/dev/null
done
python3 - "$ROOT/DreamCAST-AndroidTV/app/src/main/AndroidManifest.xml" <<'PY'
from pathlib import Path
import sys
f=Path(sys.argv[1])
s=f.read_text()
s=s.replace('@drawable/tv_banner', '@drawable/tv_banner')
f.write_text(s)
PY
echo "Installed exact DreamCAST TV icon and banner in Android app resources."
echo "Open DreamCAST-AndroidTV in Android Studio and assembleDebug."
