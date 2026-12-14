#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
app="$root/os/vendor/alamos/apps/AlamosAgent"
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env kotlin test-libs
out="$mac_build/kotlin-test"

layers="$app/src/app/alamos/agent"
if grep -rnE '^import android\.' "$layers/domain"; then
  echo "The domain layer must not depend on Android" >&2
  exit 1
fi
if grep -rnE 'app\.alamos\.agent\.(platform|ui|probe)' "$layers/domain"; then
  echo "The domain layer must not depend on the platform, ui or probe layers" >&2
  exit 1
fi
if grep -rnE 'app\.alamos\.agent\.(platform|probe)' "$layers/ui"; then
  echo "The ui layer must not depend on the platform or probe layers" >&2
  exit 1
fi
if grep -rnE 'app\.alamos\.agent\.(ui|probe)' "$layers/platform"; then
  echo "The platform layer must not depend on the ui or probe layers" >&2
  exit 1
fi
kotlin="$KOTLIN_HOME/lib"
classpath="$(test_classpath):$kotlin/kotlin-test.jar:$kotlin/kotlin-test-junit.jar"
rm -rf "$out"
"$KOTLIN_HOME/bin/kotlinc" -no-reflect -jvm-target 17 -classpath "$classpath" -d "$out" \
  "$layers/domain" "$layers/ui/session/TurnScene.kt" "$layers/ui/session/SessionScene.kt" "$layers/ui/bar/BarScene.kt" "$layers/ui/bar/BarActions.kt" "$layers/ui/task" \
  "$layers/platform/device/screen/RgbaRows.kt" "$layers/platform/device/screen/ElementHandles.kt" \
  "$layers/platform/link/HttpsCloudLink.kt" "$layers/platform/link/CloudServiceHttp.kt" "$layers/platform/link/SessionTransport.kt" "$layers/platform/link/SessionEnvelope.kt" "$layers/platform/link/HttpsSender.kt" "$layers/platform/link/CloudEndpoint.kt" "$layers/platform/link/EventStreamParser.kt" \
  "$root/os/vendor/alamos/libs/systembar/src/app/alamos/bar/BarState.kt" \
  "$root/os/vendor/alamos/libs/barlink/src/app/alamos/bar/link/BarAction.kt" \
  "$root/os/vendor/alamos/libs/alamosscreen/src/app/alamos/task/TaskState.kt" \
  "$root/os/vendor/alamos/libs/alamosscreen/src/app/alamos/task/ThreadItems.kt" \
  "$root/os/vendor/alamos/libs/alamosscreen/src/app/alamos/task/AnswerBlocks.kt" \
  "$root/os/vendor/alamos/libs/alamosscreen/src/app/alamos/task/AlamosVoice.kt" \
  "$root/os/vendor/alamos/libs/ui/src/app/alamos/ui/tokens" "$app/tests" 2> >(grep -v '^warning:' >&2)

tests=$(cd "$app/tests" && find . -name '*Test.kt' | sed -e 's|^\./||' -e 's|\.kt$||' -e 's|/|.|g')
java -Dalamos.test.strings="$app/res/values/strings.xml" -Dalamos.test.manifest="$app/AndroidManifest.xml" -Dalamos.test.fixtures="$root/tools/alamos/fixtures/expense" -Dalamos.test.service="$root/service/test/fixtures" -cp "$out:$classpath:$kotlin/kotlin-stdlib.jar" org.junit.runner.JUnitCore $tests
