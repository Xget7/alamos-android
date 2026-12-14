#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(git -C "$here" rev-parse --show-toplevel)
serial=${1:?Supply an adb serial or --build-only}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
api=37
tools="$sdk/build-tools/$api.0.0"
platform="$sdk/platforms/android-$api.0/android.jar"
out="$root/.build/alamos-mac/appfunction-fixture"
apk="$out/note.apk"
rm -rf "$out"
mkdir -p "$out/classes" "$out/dex"

python3 "$root/tools/alamos/functions/functions.py" check "$here/assets" --manifest "$here/AndroidManifest.xml"
find "$root/os/vendor/alamos/libs/appfunctions/src" -name '*.java' -print0 \
  | xargs -0 javac --release 17 -classpath "$platform" -d "$out/classes" "$here"/*.java
find "$out/classes" -name '*.class' -print0 | xargs -0 "$tools/d8" --lib "$platform" --min-api "$api" --output "$out/dex"
"$tools/aapt2" link -I "$platform" --manifest "$here/AndroidManifest.xml" -A "$here/assets" \
  --min-sdk-version "$api" --target-sdk-version "$api" --version-code 1 --version-name 1 -o "$out/unaligned.apk"
(cd "$out/dex" && zip -q "$out/unaligned.apk" classes.dex)
"$tools/zipalign" -f -P 16 4 "$out/unaligned.apk" "$apk"
"$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android "$apk"
echo "$apk"
test "$serial" = --build-only || adb -s "$serial" install --no-incremental -r "$apk"
