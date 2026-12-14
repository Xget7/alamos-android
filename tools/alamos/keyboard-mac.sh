#!/usr/bin/env bash
set -euo pipefail
serial=${1:?Supply an adb serial or --build-only}
here=$(cd "$(dirname "$0")" && pwd)
alamos="$here/../../os/vendor/alamos"
apk=$(bash "$here/mac-apk.sh" keyboard AlamosKeyboard "$alamos/apps/AlamosKeyboard" "$alamos/libs/keyboard" | tail -n 1)
echo "$apk"
if [[ "$serial" != --build-only ]]; then
  "$here/install-verified-apk.sh" "$serial" "$apk"
fi
