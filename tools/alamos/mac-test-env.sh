#!/usr/bin/env bash
mac_test_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
mac_build="$mac_test_root/.build/alamos-mac"
test_libs="$mac_build/test-libs"
framework_jar="$mac_build/framework/framework.jar"
android_sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
android_api=37
sdk_platform_jar="$android_sdk/platforms/android-$android_api.0/android.jar"
setup_command="tools/alamos/setup.sh tests"
maven_repository=https://repo1.maven.org/maven2
test_jars=(
  "junit/junit/4.13.2/junit-4.13.2.jar 8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3"
  "org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar 66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9"
)

test_jar_file() {
  printf '%s/%s\n' "$test_libs" "${1##*/}"
}

test_jar_valid() {
  echo "$2  $(test_jar_file "$1")" | shasum -a 256 -c - >/dev/null 2>&1
}

missing_test_jars() {
  local entry
  for entry in "${test_jars[@]}"; do
    test_jar_valid "${entry%% *}" "${entry##* }" || test_jar_file "${entry%% *}"
  done
}

test_classpath() {
  local entry files=()
  for entry in "${test_jars[@]}"; do
    files+=("$(test_jar_file "${entry%% *}")")
  done
  (IFS=:; printf '%s\n' "${files[*]}")
}

fetch_test_jars() {
  local entry path sha jar
  mkdir -p "$test_libs"
  for entry in "${test_jars[@]}"; do
    path=${entry%% *}
    sha=${entry##* }
    test_jar_valid "$path" "$sha" && continue
    jar=$(test_jar_file "$path")
    curl -fsSL "$maven_repository/$path" -o "$jar.partial" || { rm -f "$jar.partial"; return 1; }
    mv "$jar.partial" "$jar"
    test_jar_valid "$path" "$sha" || { rm -f "$jar"; return 1; }
  done
}

kotlin_home_valid() {
  [[ -n ${KOTLIN_HOME:-} && -x $KOTLIN_HOME/bin/kotlinc && -f $KOTLIN_HOME/lib/kotlin-stdlib.jar ]]
}

require_mac_test_env() {
  local need jar absent=()
  for need in "$@"; do
    case $need in
      kotlin) kotlin_home_valid || absent+=("KOTLIN_HOME, the directory of a Kotlin compiler") ;;
      test-libs) while read -r jar; do absent+=("the test library $jar"); done < <(missing_test_jars) ;;
      framework) [[ -f $framework_jar ]] || absent+=("the framework header jar $framework_jar") ;;
      sdk-platform) [[ -f $sdk_platform_jar ]] || absent+=("the Android SDK platform $sdk_platform_jar") ;;
    esac
  done
  if (( ${#absent[@]} )); then
    {
      echo "These items are missing:"
      printf '  %s\n' "${absent[@]}"
      echo "Run $setup_command. It prepares what it can and gives the fix for each other item."
    } >&2
    exit 1
  fi
}
