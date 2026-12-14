#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
data="$root/os/vendor/alamos/native/alamos_wake/tests/data"
file_format=WAVE
data_format=LEI16@16000
clips=(
  "hey_alamos_samantha|Samantha|Hey Alamos"
  "hey_alamos_karen|Karen|Hey Alamos"
  "hey_lou_samantha|Samantha|Hey Lou"
  "unrelated_samantha|Samantha|Please remind me to buy milk on the way home."
)

if ! command -v say >/dev/null 2>&1; then
  echo "The wake test recordings need the say command of macOS. Run this script on a Mac." >&2
  exit 1
fi

installed=$(say -v '?')
mkdir -p "$data"
for clip in "${clips[@]}"; do
  IFS='|' read -r name voice text <<<"$clip"
  if ! grep -q "^$voice " <<<"$installed"; then
    echo "The voice $voice is not installed. Add it in System Settings, Accessibility, Spoken Content." >&2
    exit 1
  fi
  say -v "$voice" -o "$data/$name.wav" --file-format="$file_format" --data-format="$data_format" "$text"
done
