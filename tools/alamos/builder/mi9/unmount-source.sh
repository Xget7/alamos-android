#!/usr/bin/env bash
set -euo pipefail
root="$HOME/.local/share/alamo-mi9-build"
if pgrep -x soong_ui >/dev/null || pgrep -x ninja >/dev/null; then
  echo "A build is running" >&2
  exit 1
fi
for point in "$root/view" "$root/lower"; do
  if mountpoint -q "$point"; then
    fusermount3 -u "$point"
  fi
done
