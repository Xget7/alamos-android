#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
app="$root/os/vendor/alamos/apps/ReceiptOcr"
if [[ -z "${ANDROID_HOME:-}" && -d "$HOME/Library/Android/sdk" ]]; then
  export ANDROID_HOME="$HOME/Library/Android/sdk"
fi
"$app/gradlew" -p "$app" assembleRelease
mkdir -p "$app/prebuilts"
cp "$app/build/outputs/apk/release/ReceiptOcr-release-unsigned.apk" "$app/prebuilts/ReceiptOcr.apk.tmp"
mv "$app/prebuilts/ReceiptOcr.apk.tmp" "$app/prebuilts/ReceiptOcr.apk"
