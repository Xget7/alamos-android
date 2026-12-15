#!/usr/bin/env bash
set -euo pipefail
script_dir=$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)
root=$(cd "$script_dir/../.." && pwd)
if [[ -f $script_dir/mac-test-env.sh ]]; then
  source "$script_dir/mac-test-env.sh"
fi
install_guide=docs/install.md
paths=(tests emulator phone source)
min_jdk=17
min_emulator_free_gib=8
min_build_free_gib=35
min_builder_ram_gib=28
mac_os=Darwin
mac_arch=arm64
builder_os=Linux
builder_arch=x86_64
builder_host=blue-builder
builder_tools="$HOME/.local/bin:$HOME/.local/opt/blue-build/usr/bin"
repo_launcher="$HOME/.local/bin/repo"
data_mount=/data
build_mount=/build
mi9_source="$HOME/.local/share/alamo-mi9-build/source.sqfs"
emulator_version=37.2.13
emulator_binary="$root/.build/graphene-mac/emulator-$emulator_version/emulator/emulator"
images="$root/.build/graphene-mac/images"
flagship_set=neutral-studio-icons
flagship_images="$images/$flagship_set/arm64-v8a"
frame_skin="$HOME/Library/Android/sdk/skins/pixel_8"
framework_source=/build/alamo-mi9-out/soong/.intermediates/frameworks/base/framework/android_common/turbine-combined/framework.jar
ssh_config_tool="$root/tools/alamos/ssh-config.sh"

usage() {
  echo "Usage: tools/alamos/setup.sh [$(IFS='|'; echo "${paths[*]}")]..." >&2
  echo "Without a path, the script checks all of them. $install_guide gives each path." >&2
  exit 2
}

missing=0
miss() {
  printf '  missing: %s. Fix: %s\n' "$1" "$2"
  missing=$((missing + 1))
}
done_item() {
  printf '  done: %s\n' "$1"
}
next() {
  if (( missing )); then
    printf '  Next: fix the missing items, then run tools/alamos/setup.sh %s\n' "$1"
  else
    printf '  Next: %s\n' "$2"
  fi
}

have() {
  command -v "$1" >/dev/null 2>&1
}

free_gib() {
  df -Pk "$1" | awk 'NR == 2 { print int($4 / 1048576) }'
}

jdk_major() {
  java -version 2>&1 | sed -n 's/.* version "\([0-9]*\)[.\"].*/\1/p' | head -n 1
}

need_os() {
  local os=$1 arch=$2 actual_os actual_arch
  actual_os=$(uname -s)
  actual_arch=$(uname -m)
  if [[ $actual_os != "$os" || $actual_arch != "$arch" ]]; then
    miss "a $os $arch host (this host is $actual_os $actual_arch)" "use a $os $arch host for this path"
    return 1
  fi
}

need_checkout() {
  [[ -n ${mac_build:-} ]] && return
  miss "the AlamOS checkout" "run tools/alamos/setup.sh from a checkout of the repository"
  return 1
}

need_command() {
  have "$1" || miss "the command $1" "$2"
}

need_python() {
  need_command python3 "install Python 3"
}

need_jdk() {
  local major
  major=$(jdk_major)
  if [[ -z $major ]] || (( major < min_jdk )) || ! have javac; then
    miss "a JDK $min_jdk or newer (found ${major:-none})" "install a JDK $min_jdk or newer and put its java and javac on the PATH"
  fi
}

need_free() {
  local dir=$1 gib=$2 free
  free=$(free_gib "$dir")
  (( free >= gib )) || miss "$gib GiB free on $dir (found $free GiB)" "make space on $dir"
}

need_ssh_config() {
  local config
  config=$("$ssh_config_tool" 2>/dev/null) || config=
  if [[ -z $config || ! -f $config ]] || ! grep -Eq "^[[:space:]]*Host[[:space:]]+(.*[[:space:]])?$builder_host([[:space:]]|$)" "$config"; then
    miss "the SSH config of the builder${config:+ at $config}" "write an SSH config with the host $builder_host for your builder at that path"
  fi
}

check_kotlin() {
  find_kotlin_home && return
  if have curl && have unzip && fetch_kotlin && find_kotlin_home; then
    done_item "the Kotlin compiler $kotlin_version is in ${kotlin_local#"$root"/}"
  else
    miss "the Kotlin compiler $kotlin_version" "make sure curl can reach github.com and unzip is installed, then run this script again, or export KOTLIN_HOME=<the directory of a Kotlin compiler>"
  fi
}

main_checkout() {
  local common
  common=$(git -C "$root" rev-parse --path-format=absolute --git-common-dir 2>/dev/null) || return 1
  dirname "$common"
}

prepare_framework_jar() {
  local main
  [[ -f $framework_jar ]] && return
  main=$(main_checkout) || main=
  if [[ -n $main && $main != "$root" && -f $main/${framework_jar#"$root"/} ]]; then
    mkdir -p "$(dirname "$framework_jar")"
    cp -c "$main/${framework_jar#"$root"/}" "$framework_jar" 2>/dev/null || cp "$main/${framework_jar#"$root"/}" "$framework_jar"
    done_item "copied the framework header jar from the main checkout $main"
    return
  fi
  miss "the framework header jar $framework_jar" \
    "after a Mi 9 build, run: mkdir -p ${framework_jar%/*} && scp -F \"\$(tools/alamos/ssh-config.sh)\" $builder_host:$framework_source ${framework_jar#"$root"/}"
}

check_tests() {
  echo "Path tests: the Mac tests of docs/build.md"
  if need_os "$mac_os" "$mac_arch" && need_checkout; then
    need_python
    need_jdk
    check_kotlin
    need_command cmake "install CMake; tools/alamos/host-test-mac.sh needs it"
    [[ -f $sdk_platform_jar ]] || miss "the Android SDK platform $sdk_platform_jar" "install the SDK platform android-$android_api.0 with the Android SDK Manager, or set ANDROID_HOME"
    if have curl && fetch_test_jars; then
      done_item "the test libraries are in ${test_libs#"$root"/}"
    else
      miss "the test libraries in ${test_libs#"$root"/}" "make sure curl can reach $maven_repository, then run this script again"
    fi
    prepare_framework_jar
  fi
  next tests "tools/alamos/kotlin-test-mac.sh && tools/alamos/ui-check-mac.sh"
}

check_emulator() {
  echo "Path emulator: the ARM64 emulator image on this Mac"
  if need_os "$mac_os" "$mac_arch" && need_checkout; then
    need_python
    need_free "$root" "$min_emulator_free_gib"
    need_command adb "install the Android SDK Platform-Tools"
    [[ -x $emulator_binary ]] || miss "emulator $emulator_version at ${emulator_binary#"$root"/}" "install emulator $emulator_version (build 16740729) from the Google SDK index in ${emulator_binary%/emulator/emulator}"
    [[ -d $frame_skin ]] || miss "the SDK skin $frame_skin for the device frame" "install the Pixel 8 skin with the Android SDK, or launch with --no-frame"
    python3 -c 'import numpy, png' 2>/dev/null || miss "the Python packages numpy and pypng for the device frame" "install them for python3, or launch with --no-frame"
    [[ -d $flagship_images ]] || miss "the image set ${flagship_images#"$root"/}" "copy an existing set to that folder; no tool in this repository builds an emulator image set"
  fi
  next emulator "python3 tools/graphene/launch-mac.py --profile flagship"
}

check_phone() {
  echo "Path phone: AlamOS on a Xiaomi Mi 9"
  if need_os "$mac_os" "$mac_arch" && need_checkout; then
    need_python
    need_jdk
    need_command curl "install curl"
    need_command rsync "install rsync"
    need_command adb "install the Android SDK Platform-Tools"
    [[ -d $android_sdk ]] || miss "the Android SDK at $android_sdk" "install the Android SDK, or set ANDROID_HOME"
    need_ssh_config
  fi
  next phone "tools/alamos/mi9.sh ota"
}

check_builder() {
  local ram
  PATH="$builder_tools:$PATH"
  need_python
  need_command git "install git"
  git lfs version >/dev/null 2>&1 || miss "git-lfs" "install git-lfs"
  have repo || miss "the repo launcher" "install it at $repo_launcher; the sync scripts pin Repo v2.71"
  need_command systemctl "use a host with systemd user units"
  ram=$(awk '/^MemTotal:/ { print int($2 / 1048576) }' /proc/meminfo 2>/dev/null) || ram=0
  (( ram >= min_builder_ram_gib )) || miss "$min_builder_ram_gib GiB RAM (found $ram GiB)" "use a builder with more RAM; the build unit has MemoryMax=28G"
  for mount in "$data_mount" "$build_mount"; do
    mountpoint -q "$mount" || miss "the file system at $mount" "mount it as $install_guide describes"
  done
  if mountpoint -q "$build_mount"; then
    need_free "$build_mount" "$min_build_free_gib"
  fi
  [[ -s $mi9_source ]] || miss "the Mi 9 source archive $mi9_source" "sync the LineageOS source as $install_guide describes"
  next source "on the Mac: tools/alamos/build.sh AlamosAgent"
}

check_source() {
  echo "Path source: build AlamOS from source"
  case $(uname -s) in
    "$builder_os")
      need_os "$builder_os" "$builder_arch" && check_builder
      ;;
    "$mac_os")
      if ! need_checkout; then
        next source "tools/alamos/setup.sh source"
        return
      fi
      need_python
      need_jdk
      need_command curl "install curl"
      need_command rsync "install rsync"
      [[ -d $android_sdk ]] || miss "the Android SDK at $android_sdk" "install the Android SDK, or set ANDROID_HOME"
      need_ssh_config
      next source "check the builder: ssh -F \"\$(tools/alamos/ssh-config.sh)\" $builder_host bash -s -- source < tools/alamos/setup.sh"
      ;;
    *)
      miss "a $mac_os or $builder_os host" "use the Mac or the builder"
      next source "tools/alamos/setup.sh source"
      ;;
  esac
}

selected=("$@")
(( ${#selected[@]} )) || selected=("${paths[@]}")
for path in "${selected[@]}"; do
  [[ " ${paths[*]} " == *" $path "* ]] || usage
done
total=0
for path in "${selected[@]}"; do
  missing=0
  "check_$path"
  total=$((total + missing))
done
(( total == 0 ))
