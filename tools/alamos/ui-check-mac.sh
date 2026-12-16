#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
ui="$root/os/vendor/alamos/libs/ui"
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env kotlin test-libs framework sdk-platform
out="$mac_build/ui-check"
sdk="$sdk_platform_jar"
framework="$framework_jar"

kotlin="$KOTLIN_HOME/lib"
compile() { "$KOTLIN_HOME/bin/kotlinc" -no-reflect -jvm-target 17 "$@" 2> >(grep -v '^warning: unable to find kotlin-' >&2); }
rm -rf "$out"

tests="$(test_classpath):$kotlin/kotlin-test.jar:$kotlin/kotlin-test-junit.jar"
task="$root/os/vendor/alamos/libs/alamosscreen"
bar="$root/os/vendor/alamos/libs/systembar"
link="$root/os/vendor/alamos/libs/barlink"
keys="$root/os/vendor/alamos/libs/keyboard"
if grep -rnE '^import (android|app\.alamos\.keyboard\.ui)' "$keys/src/app/alamos/keyboard/domain"; then
  echo "The keyboard domain must not depend on Android or on the keyboard views" >&2
  exit 1
fi
compile -classpath "$tests" -d "$out/rules" "$ui/src/app/alamos/ui/tokens" "$ui/src/app/alamos/ui/voice/VoiceLevels.kt" "$ui/src/app/alamos/ui/voice/VoiceClock.kt" "$ui/src/app/alamos/ui/ColumnMotion.kt" "$ui/tests" \
  "$task/src/app/alamos/task/TaskState.kt" "$task/src/app/alamos/task/ThreadItems.kt" "$task/src/app/alamos/task/AnswerBlocks.kt" "$task/src/app/alamos/task/AlamosVoice.kt" "$task/src/app/alamos/task/HearRowMotion.kt" "$task/src/app/alamos/task/Greeting.kt" "$task/src/app/alamos/task/LevelTrail.kt" "$task/src/app/alamos/task/EndFollow.kt" "$task/tests" "$bar/src/app/alamos/bar/BarState.kt" "$bar/src/app/alamos/bar/BarTheme.kt" "$bar/src/app/alamos/bar/BarMotion.kt" "$bar/src/app/alamos/bar/RecordClock.kt" "$bar/tests" \
  "$link/src/app/alamos/bar/link/BarWire.kt" "$link/tests" "$keys/src/app/alamos/keyboard/domain" "$keys/tests"
names=$(for dir in "$ui/tests" "$task/tests" "$bar/tests" "$link/tests" "$keys/tests"; do
  (cd "$dir" && find . -name '*Test.kt' | sed -e 's|^\./||' -e 's|\.kt$||' -e 's|/|.|g')
done)
java -cp "$out/rules:$tests:$kotlin/kotlin-stdlib.jar" org.junit.runner.JUnitCore $names

compile -Werror -classpath "$sdk" -d "$out/ui" "$ui/src"
echo "alamos_ui compiles against the public API"
compile -Werror -classpath "$framework:$sdk:$out/ui" -d "$out/platform" "$ui/platform"
echo "alamos_ui_platform compiles against the framework of the image"
