#!/usr/bin/env bash
# Build and run the alamos_wake host tests on this Mac: tools/alamos/host-test-mac.sh [gtest args]
# Use it when the builder is unreachable; tools/alamos/host-test.sh runs the Soong build.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
build="$root/.build/alamos-mac/host"
"$root/tools/alamos/prepare-host-runtime.py"
"$root/tools/alamos/wake-test-audio.sh"
cmake -S "$root/tools/alamos/mac" -B "$build" >/dev/null
cmake --build "$build" --parallel >/dev/null
"$build/alamos_wake_tests" "$@"
