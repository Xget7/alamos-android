#!/usr/bin/env bash
set -eo pipefail
test "$#" -gt 0
here=$(cd "$(dirname "$0")" && pwd)
builder=$(dirname "$here")
state=/data/blue-build/mi9-preview
source_root="$HOME/.local/share/alamo-mi9-build/view"
test "$(findmnt -n -o SOURCE /build)" = /dev/nvme0n1p1
if ! mountpoint -q "$source_root" || ! test -f "$source_root/build/envsetup.sh"; then
  echo "The Mi 9 source view is not mounted; run mi9/mount-source.sh outside the build unit." >&2
  exit 1
fi
cd "$source_root"
export OUT_DIR="$ALAMOS_OUT_DIR"
mkdir -p "$ALAMOS_OUT_TARGET"
test -L "$OUT_DIR" || ln -s "$ALAMOS_OUT_TARGET" "$OUT_DIR"
test "$(readlink "$OUT_DIR")" = "$ALAMOS_OUT_TARGET"
mkdir -p vendor/alamos
rsync -rlpD --checksum --delete "$state/vendor-blue/" vendor/alamos/
bash "$builder/apply-patches.sh" "$source_root" "$here/patches"
export TMPDIR=/build/tmp
mkdir -p "$TMPDIR"
export PATH="$HOME/.local/bin:$HOME/.local/opt/blue-build/usr/bin:$PATH"
bash "$here/lineage-vendor.sh" "$source_root"
export SOONG_NINJA=ninja
export GOMEMLIMIT="${GOMEMLIMIT:-18GiB}"
props="$OUT_DIR/target/product/cepheus/system/build.prop"
if [[ " $* " != *" bacon "* && -f "$props" ]]; then
  BUILD_DATETIME=$(sed -n 's/^ro\.build\.date\.utc=//p' "$props")
  test -n "$BUILD_DATETIME"
  export BUILD_DATETIME
  echo "Build date pinned to the current images: $BUILD_DATETIME"
fi
release_config="$OUT_DIR/soong/release-config"
kept=$(mktemp -d)
find "$release_config" -maxdepth 1 -type f ! -name '*.tmp' -exec cp -p {} "$kept/" \; 2>/dev/null || true
source build/envsetup.sh
lunch "$ALAMOS_LUNCH"
for copy in "$kept"/*; do
  current="$release_config/$(basename "$copy")"
  if cmp -s "$copy" "$current"; then
    touch -r "$copy" "$current"
  fi
done
rm -rf "$kept"
test "$(basename "$ANDROID_PRODUCT_OUT")" = cepheus
bash "$builder/check-flags.sh"
m -j"${ALAMOS_BUILD_JOBS:-8}" "$@"
