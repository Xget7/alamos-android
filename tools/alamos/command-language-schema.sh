#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
source "$root/tools/alamos/mac-test-env.sh"
require_mac_test_env kotlin
domain="$root/os/vendor/alamos/apps/AlamosAgent/src/app/alamos/agent/domain"
out="$root/.build/alamos-mac/command-language"
target="$root/docs/api/command-language.json"
kotlin="$KOTLIN_HOME/lib"
rm -rf "$out"
mkdir -p "$out"
"$KOTLIN_HOME/bin/kotlinc" -no-reflect -jvm-target 17 -d "$out/classes" "$domain" "$root/tools/alamos/contract/CommandLanguageExport.kt" 2> >(grep -v '^warning:' >&2)
java -cp "$out/classes:$kotlin/kotlin-stdlib.jar" app.alamos.tools.contract.CommandLanguageExportKt \
  | python3 -c 'import json, sys; json.dump(json.load(sys.stdin), sys.stdout, indent=2, ensure_ascii=False); print()' > "$out/command-language.json"
if [[ "${1:-}" == "--check" ]]; then
  diff -u "$target" "$out/command-language.json"
else
  mkdir -p "$(dirname "$target")"
  cp "$out/command-language.json" "$target"
fi
