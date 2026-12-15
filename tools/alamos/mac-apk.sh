#!/usr/bin/env bash
set -euo pipefail
out_name=${1:?Supply the output directory name}
apk=${2:?Supply the APK name}
app=${3:?Supply the app directory}
shift 3
root=$(cd "$(dirname "$0")/../.." && pwd)
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env kotlin
ui="$root/os/vendor/alamos/libs/ui"
out="$root/.build/alamos-mac/$out_name"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
api=37
min=31
tools="$sdk/build-tools/$api.0.0"
platform="$sdk/platforms/android-$api.0/android.jar"
rm -rf "$out"
mkdir -p "$out/gen" "$out/classes" "$out/dex"

resources=()
packages=()
sources=("$ui/src")
for dir in "$app" "$@"; do
  sources+=("$dir/src")
  test -d "$dir/res" || continue
  compiled="$out/res-${#resources[@]}.zip"
  "$tools/aapt2" compile --dir "$dir/res" -o "$compiled"
  resources+=("$compiled")
  test "$dir" = "$app" || packages+=("$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$dir/AndroidManifest.xml")")
done
extra=()
test ${#packages[@]} -eq 0 || extra=(--extra-packages "$(IFS=:; echo "${packages[*]}")")
"$tools/aapt2" link -I "$platform" --manifest "$app/AndroidManifest.xml" -A "$ui/assets" \
  --java "$out/gen" "${extra[@]}" \
  --min-sdk-version "$min" --target-sdk-version "$api" --version-code "${ALAMOS_VERSION_CODE:-1}" --version-name 1 \
  -o "$out/unaligned.apk" "${resources[@]}"

find "$out/gen" -name '*.java' -print0 | xargs -0 javac -nowarn --release 17 -d "$out/classes" -classpath "$platform"
"$KOTLIN_HOME/bin/kotlinc" -no-reflect -jvm-target 17 -Werror -classpath "$platform:$out/classes" -d "$out/classes" \
  "${sources[@]}" 2> >(grep -v '^warning: unable to find kotlin-' >&2)
(cd "$out/classes" && jar cf "$out/classes.jar" .)
"$tools/d8" --lib "$platform" --min-api "$min" --output "$out/dex" "$out/classes.jar" "$KOTLIN_HOME/lib/kotlin-stdlib.jar"

(cd "$out/dex" && zip -q "$out/unaligned.apk" classes.dex)
"$tools/zipalign" -f -P 16 4 "$out/unaligned.apk" "$out/$apk.apk"
if [[ -n "${ALAMOS_SIGN_KEY:-}" ]]; then
  "$tools/apksigner" sign --key "$ALAMOS_SIGN_KEY" --cert "${ALAMOS_SIGN_CERT:?Supply ALAMOS_SIGN_CERT with ALAMOS_SIGN_KEY}" "$out/$apk.apk"
else
  "$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android "$out/$apk.apk"
fi
"$tools/apksigner" verify "$out/$apk.apk"
echo "$out/$apk.apk"
