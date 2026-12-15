#!/usr/bin/env bash
# Build AlamosAgent on this Mac without Soong and install it on a running guest:
#   tools/alamos/sideload-mac.sh <adb serial>
# A development check for when the builder is unreachable. The sideloaded copy is an ordinary
# debug-signed app: it is not privileged, so it holds no CAPTURE_AUDIO_HOTWORD, and it must be
# given the assistant role by hand (see os/vendor/alamos/apps/AlamosAgent/README.md).
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env kotlin
serial=${1:?Supply an adb serial or --build-only}
app="$root/os/vendor/alamos/apps/AlamosAgent"
ui="$root/os/vendor/alamos/libs/ui"
bar="$root/os/vendor/alamos/libs/systembar"
link="$root/os/vendor/alamos/libs/barlink"
task="$root/os/vendor/alamos/libs/alamosscreen"
framework="$root/.build/alamos-mac/framework/framework.jar"
if [[ ! -f "$framework" ]]; then
  echo "Missing $framework: see os/vendor/alamos/libs/ui/README.md" >&2
  exit 1
fi
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
api=37
tools="$sdk/build-tools/$api.0.0"
platform="$sdk/platforms/android-$api.0/android.jar"
ndk=$(ls -d "$sdk"/ndk/* | sort -V | tail -n 1)
out="$root/.build/alamos-mac/apk"
"$root/tools/alamos/prepare-recognizer.py"
"$root/tools/alamos/prepare-moonshine.py"
rm -rf "$out"
mkdir -p "$out/res" "$out/classes" "$out/dex" "$out/package/lib/arm64-v8a"

unzip -q "$app/prebuilts/recognizer.aar" 'assets/*' 'jni/*' classes.jar -d "$out/asr"
unzip -q "$app/prebuilts/moonshine.aar" 'jni/*' classes.jar -d "$out/moonshine"
cp "$out/moonshine/jni/arm64-v8a/"*.so "$out/package/lib/arm64-v8a/"
cp "$out/asr/jni/arm64-v8a/"*.so "$out/package/lib/arm64-v8a/"

cmake -S "$root/tools/alamos/mac" -B "$out/native" \
  -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=latest -DANDROID_STL=c++_static >/dev/null
cmake --build "$out/native" --parallel >/dev/null
cp "$out/native/libalamos_wake_jni.so" "$out/package/lib/arm64-v8a/"

"$tools/aapt2" compile --dir "$app/res" -o "$out/res/app.zip"
"$tools/aapt2" compile --dir "$bar/res" -o "$out/res/bar.zip"
"$tools/aapt2" compile --dir "$task/res" -o "$out/res/task.zip"
sed -e 's|<manifest |<manifest xmlns:androidprv="http://schemas.android.com/apk/prv/res/android" |' \
  -e 's|<application |<application androidprv:usesNonSdkApi="true" |' "$app/AndroidManifest.xml" > "$out/AndroidManifest.xml"
grep -q 'androidprv:usesNonSdkApi' "$out/AndroidManifest.xml"
"$tools/aapt2" link -o "$out/unsigned.apk" -I "$platform" --manifest "$out/AndroidManifest.xml" \
  -A "$app/assets" -A "$out/asr/assets" -A "$ui/assets" --extra-packages app.alamos.bar:app.alamos.task \
  --min-sdk-version "$api" --target-sdk-version "$api" \
  ${ALAMOS_VERSION_CODE:+--replace-version --version-code "$ALAMOS_VERSION_CODE"} \
  ${ALAMOS_DEBUGGABLE:+--debug-mode} \
  -0 .onnx --java "$out/gen" "$out/res/app.zip" "$out/res/bar.zip" "$out/res/task.zip"
javac --release 17 -d "$out/classes" $(find "$out/gen" -name '*.java')
"$tools/aidl" --lang=java -p "$sdk/platforms/android-$api.0/framework.aidl" -I "$link/aidl" -o "$out/aidl" \
  $(find "$link/aidl" -name '*.aidl')

"$KOTLIN_HOME/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 \
  -classpath "$platform:$KOTLIN_HOME/lib/kotlin-stdlib.jar" -module-name alamos_ui -d "$out/classes" "$ui/src"
"$KOTLIN_HOME/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 \
  -classpath "$framework:$out/classes:$platform:$KOTLIN_HOME/lib/kotlin-stdlib.jar" -module-name alamos_ui_platform \
  -d "$out/classes" "$ui/platform"
"$KOTLIN_HOME/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 \
  -classpath "$out/classes:$out/asr/classes.jar:$out/moonshine/classes.jar:$platform:$KOTLIN_HOME/lib/kotlin-stdlib.jar" -d "$out/classes" \
  "$bar/src" "$task/src" "$link/src" "$out/aidl" "$app/src" "$root/tools/alamos/mac/system-stubs"
javac --release 17 -classpath "$out/classes:$platform" -d "$out/classes" $(find "$out/aidl" -name '*.java')
"$tools/d8" --min-api "$api" --lib "$platform" --output "$out/dex" \
  "$out/asr/classes.jar" "$out/moonshine/classes.jar" $(find "$out/classes" -name '*.class') "$KOTLIN_HOME/lib/kotlin-stdlib.jar"

cp "$out/dex/classes.dex" "$out/package/"
(cd "$out/package" && zip -q -r -0 "$out/unsigned.apk" classes.dex lib)
"$tools/zipalign" -f -P 16 4 "$out/unsigned.apk" "$out/AlamosAgent.apk"
if [[ -n "${ALAMOS_SIGN_KEY:-}" ]]; then
  "$tools/apksigner" sign --key "$ALAMOS_SIGN_KEY" --cert "${ALAMOS_SIGN_CERT:?Supply ALAMOS_SIGN_CERT with ALAMOS_SIGN_KEY}" \
    "$out/AlamosAgent.apk"
else
  "$tools/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android \
    "$out/AlamosAgent.apk"
fi
if [[ "$serial" != --build-only ]]; then
  "$root/tools/alamos/install-verified-apk.sh" "$serial" "$out/AlamosAgent.apk"
fi
