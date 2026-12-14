#!/usr/bin/env bash
set -euo pipefail
root="$HOME/.local/share/alamo-mi9-build"
base=/build/alamo-mi9-source
reader="${1:-squashfuse_ll}"
test "$(findmnt -n -o SOURCE /build)" = /dev/nvme0n1p1
test -s "$root/source.sqfs"
mkdir -p "$base"/{work,upper} "$root/lower" "$root/view"
mountpoint -q "$root/lower" || LD_LIBRARY_PATH="$root/fuse/usr/lib/x86_64-linux-gnu" "$root/fuse/usr/bin/$reader" "$root/source.sqfs" "$root/lower"
test -f "$root/lower/lineage/build/envsetup.sh"
mountpoint -q "$root/view" || fuse-overlayfs -o "lowerdir=$root/lower/lineage,upperdir=$base/upper,workdir=$base/work" "$root/view"
test -f "$root/view/build/envsetup.sh"
