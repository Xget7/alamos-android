#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../../.." && pwd)
lib="$root/os/vendor/alamos/libs/appfunctions"
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env test-libs
out="$mac_build/functions-test"

if grep -rnE '^import (android|org\.json)\.' "$lib/src/app/alamos/functions"/*.java; then
  echo "The pure part of the library must not depend on Android" >&2
  exit 1
fi
classpath=$(test_classpath)
rm -rf "$out"
mkdir -p "$out"
javac --release 17 -Xlint:all -Werror -classpath "$classpath" -d "$out" \
  "$lib/src/app/alamos/functions"/*.java "$lib/tests/app/alamos/functions"/*.java
java -cp "$out:$classpath" org.junit.runner.JUnitCore app.alamos.functions.FunctionsTest app.alamos.functions.NameMatchTest
python3 "$root/tools/alamos/functions/functions_test.py"

platform="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platforms/android-37.0/android.jar"
rm -rf "$out-service"
mkdir -p "$out-service"
find "$lib/src" -name '*.java' -print0 \
  | xargs -0 javac --release 17 -Xlint:all -Werror -classpath "$platform" -d "$out-service"
