#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
ssh_config=$("$root/tools/alamos/ssh-config.sh")
if [[ "${1:-}" != status && " $* " != *" --plan "* ]]; then
  "$root/tools/alamos/sync-to-builder.sh"
else
  "$root/tools/alamos/sync-to-builder.sh" --scripts
fi
remote=(python3 /data/blue-build/blue/mi9/update.py "$@")
for name in ANDROID_SERIAL ALAMOS_RELEASE_DATE; do
  if [[ -n "${!name:-}" ]]; then
    remote=(env "$name=${!name}" "${remote[@]}")
  fi
done
printf -v command '%q ' "${remote[@]}"
exec ssh -F "$ssh_config" -t blue-builder "$command"
