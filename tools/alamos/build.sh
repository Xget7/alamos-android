#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
ssh_config=$("$root/tools/alamos/ssh-config.sh")
"$root/tools/alamos/sync-to-builder.sh"
printf -v targets '%q ' "$@"
ssh -F "$ssh_config" blue-builder \
  "bash /data/blue-build/blue/mi9/mount-source.sh && bash /data/blue-build/blue/run-bounded.sh $targets"
