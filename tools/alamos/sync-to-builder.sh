#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
ssh_config=$("$root/tools/alamos/ssh-config.sh")
rsync -a --delete --exclude '*.orig-*' -e "ssh -F $ssh_config" \
  "$root/tools/alamos/builder/" blue-builder:/data/blue-build/blue/
if [[ "${1:-}" != --scripts ]]; then
  ssh -F "$ssh_config" blue-builder bash /data/blue-build/blue/run-bounded.sh --idle
  "$root/tools/alamos/prepare-receipt-ocr.sh"
  "$root/tools/alamos/prepare-recognizer.py"
  "$root/tools/alamos/prepare-moonshine.py"
  "$root/tools/alamos/prepare-host-runtime.py"
  rsync -rlpD --checksum --delete \
    --exclude '/apps/ReceiptOcr/.gradle/' --exclude '/apps/ReceiptOcr/build/' \
    --exclude '/apps/ReceiptOcr/local.properties' -e "ssh -F $ssh_config" \
    "$root/os/vendor/alamos/" blue-builder:/data/blue-build/mi9-preview/vendor-blue/
fi
