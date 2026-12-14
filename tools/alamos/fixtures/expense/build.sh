#!/usr/bin/env bash
# Build and install the synthetic expense fixture: a bank-like app and a gallery-like app.
#   tools/alamos/fixtures/expense/build.sh [adb serial]
# The apps are development fixtures. They hold no account and no real money.
# Sign them with the key of the image, or with the plain Android debug key for a guest without them.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(git -C "$here" rev-parse --show-toplevel)
serial=${1:?Supply an adb serial}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
api=37
tools="$sdk/build-tools/$api.0.0"
platform="$sdk/platforms/android-$api.0/android.jar"
key=${FIXTURE_KEY:?Set FIXTURE_KEY and FIXTURE_CERT to a signing key pair}
cert=${FIXTURE_CERT:?Set FIXTURE_KEY and FIXTURE_CERT to a signing key pair}
out="$root/.build/alamos-mac/expense-fixture"
rm -rf "$out"
mkdir -p "$out/classes" "$out/dex"

javac --release 17 -classpath "$platform" -d "$out/classes" \
  "$here/Receipts.java" "$here/Mercury.java" "$here/Photos.java"
find "$out/classes" -name '*.class' -print0 | xargs -0 "$tools/d8" --lib "$platform" --min-api "$api" --output "$out/dex"

build() { # <package> <activity> <label>
  local apk="$out/${1##*.}.apk"
  cat > "$out/manifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$1">
  <application android:label="$3" android:allowBackup="false" android:theme="@android:style/Theme.Material.Light.NoActionBar">
    <activity android:name="$2" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
  "$tools/aapt2" link -I "$platform" --manifest "$out/manifest.xml" \
    --min-sdk-version "$api" --target-sdk-version "$api" --version-code 1 --version-name 1 -o "$apk"
  (cd "$out/dex" && zip -q "$apk" classes.dex)
  "$tools/zipalign" -f -P 16 4 "$apk" "$apk.aligned"
  "$tools/apksigner" sign --key "$key" --cert "$cert" --out "$apk" "$apk.aligned"
  rm -f "$apk.aligned"
  adb -s "$serial" install --no-incremental -r "$apk" >/dev/null
  echo "installed ${1}"
}

build app.alamos.expense.mercury .Mercury Mercury
build app.alamos.expense.photos .Photos Photos
