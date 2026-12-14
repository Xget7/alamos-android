#!/usr/bin/env bash
set -euo pipefail
if [ $# -ne 2 ]; then
  echo "usage: $(basename "$0") <phrase id> <export directory>" >&2
  exit 2
fi
exec "$(dirname "$0")/install-wake-model.sh" "$1" "$2" _verifier
