#!/usr/bin/env bash
set -euo pipefail
source_root=$1
blob_commit=e982703eb8217900edaf327d49fa22ab4ee8d180
device=device/xiaomi/sm8150-common
vendor=vendor/xiaomi/sm8150-common
stamp="$source_root/$vendor/.blue-extract"
cd "$source_root"

inputs=$({
  echo "$blob_commit"
  git -C tools/extract-utils rev-parse HEAD
  cat "$device"/extract-files.py "$device"/setup-makefiles.py "$device"/proprietary-files*.txt
} | sha256sum | cut -d' ' -f1)

outputs() {
  (cd "$vendor" && find . -path ./.git -prune -o -type f ! -name .blue-extract -print0 |
    sort -z | xargs -0 sha256sum) | sha256sum | cut -d' ' -f1
}

if [[ -f $stamp && "$(cat "$stamp")" == "$inputs $(outputs)" ]]; then
  echo "Vendor tree up to date: $vendor"
  exit 0
fi
blobs=$(mktemp -d "${TMPDIR:-/build/tmp}/sm8150-blobs.XXXXXX")
trap 'rm -rf "$blobs"' EXIT
git -C "$vendor" archive "$blob_commit" proprietary | tar -x -C "$blobs"
(cd "$device" && ./extract-files.py "$blobs/proprietary")
printf '%s %s\n' "$inputs" "$(outputs)" > "$stamp"
echo "Vendor tree regenerated: $vendor"
