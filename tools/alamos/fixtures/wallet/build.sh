#!/usr/bin/env bash
# Build the synthetic wallet fixture, and install it when an adb serial is given.
#   tools/alamos/fixtures/wallet/build.sh <adb serial | --build-only>
# The apps are development fixtures. They hold no account and no real money.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(git -C "$here" rev-parse --show-toplevel)
serial=${1:?Supply an adb serial or --build-only}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
api=37
tools="$sdk/build-tools/$api.0.0"
platform="$sdk/platforms/android-$api.0/android.jar"
key=${FIXTURE_KEY:?Set FIXTURE_KEY and FIXTURE_CERT to a signing key pair}
cert=${FIXTURE_CERT:?Set FIXTURE_KEY and FIXTURE_CERT to a signing key pair}
out="$root/.build/alamos-mac/wallet-fixture"
rm -rf "$out"
mkdir -p "$out/classes" "$out/dex"

javac --release 17 -classpath "$platform" -d "$out/classes" "$here/Wallet.java"
find "$out/classes" -name '*.class' -print0 | xargs -0 "$tools/d8" --lib "$platform" --min-api "$api" --output "$out/dex"
"$tools/aapt2" compile --dir "$here/res" -o "$out/res.zip"

build() { # <package> <label>
  local apk="$out/${1##*.}.apk"
  cat > "$out/manifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$1">
  <application android:label="$2" android:allowBackup="false" android:theme="@android:style/Theme.Material.Light.NoActionBar">
    <activity android:name="app.alamos.fixture.wallet.Wallet" android:exported="true">
      <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
      </intent-filter>
    </activity>
  </application>
</manifest>
XML
  "$tools/aapt2" link -I "$platform" --manifest "$out/manifest.xml" "$out/res.zip" \
    --min-sdk-version "$api" --target-sdk-version "$api" --version-code 1 --version-name 1 -o "$apk"
  (cd "$out/dex" && zip -q "$apk" classes.dex)
  "$tools/zipalign" -f -P 16 4 "$apk" "$apk.aligned"
  "$tools/apksigner" sign --key "$key" --cert "$cert" --out "$apk" "$apk.aligned"
  rm -f "$apk.aligned"
  if [[ $serial == --build-only ]]; then
    echo "$apk"
  else
    adb -s "$serial" install --no-incremental -r "$apk" >/dev/null
    echo "installed $1"
  fi
}

build app.alamos.fixture.wallet Wallet
build app.alamos.fixture.pocket Pocket
