#!/usr/bin/env bash
set -euo pipefail
if [ $# -lt 2 ]; then
  echo "usage: $(basename "$0") <phrase id> <export directory>" >&2
  exit 2
fi
root=$(cd "$(dirname "$0")/../.." && pwd)
manifest="$1${3:-}.json"
source=$2
assets="$root/os/vendor/alamos/apps/AlamosAgent/assets/wake"
named() { python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["model"])' "$1"; }
model=$(named "$source/$manifest")
test "$model" = "$(basename "$model")"
test -f "$source/$model"
old=$(named "$assets/$manifest" 2>/dev/null || true)
rm -f "$assets/$manifest" ${old:+"$assets/$old"}
cp "$source/$manifest" "$source/$model" "$assets/"
shasum -a 256 "$assets/$manifest" "$assets/$model"
