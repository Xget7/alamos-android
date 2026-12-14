#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
ssh_config=$("$root/tools/alamos/ssh-config.sh")
module=$1
"$root/tools/alamos/wake-test-audio.sh"
"$root/tools/alamos/build.sh" "$module" | tail -n 4
ssh -F "$ssh_config" blue-builder \
  "/build/alamo-mi9-out/host/linux-x86/nativetest64/$module/$module"
