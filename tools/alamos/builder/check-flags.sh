#!/usr/bin/env bash
# Prove the flag states in expected-flags.txt from the caches Soong itself builds.
# Run inside the lunched build environment, from the source root.
#   check-flags.sh            bring each cache up to date with m, then compare
#   check-flags.sh --no-build compare the caches already on disk (they may be stale)
# A flag value file in the tree proves nothing: the release config must select its value set
# and Soong must fold it into the cache that the generated flag code is built from.
set -eo pipefail
here=$(cd "$(dirname "$0")" && pwd)
expected="$here/expected-flags.txt"
intermediates="${OUT_DIR:-out}/soong/.intermediates"
caches=()
while read -r module flag state permission; do
  [[ -z "$module" || "$module" == \#* || "$module" == release ]] && continue
  caches+=("$intermediates/$module/aconfig-cache.pb")
done < "$expected"
if [[ "${1:-}" != --no-build ]]; then
  build/soong/bin/m -j"${ALAMOS_BUILD_JOBS:-8}" "${caches[@]}"
fi
failed=0
while read -r module flag state permission; do
  [[ -z "$module" || "$module" == \#* ]] && continue
  if [[ "$module" == release ]]; then
    actual=$(build/soong/soong_ui.bash --dumpvar-mode "$flag")
    if [[ "$actual" == "$state" ]]; then
      echo "Build flag verified: $flag $actual"
    else
      echo "Build flag mismatch: wanted '$flag $state', product config has '${actual:-nothing}'" >&2
      failed=1
    fi
    continue
  fi
  cache="$intermediates/$module/aconfig-cache.pb"
  actual=$("${OUT_DIR:-out}"/host/linux-x86/bin/aconfig dump-cache --cache "$cache" \
    --format '{fully_qualified_name} {state} {permission}' | grep -F "$flag " || true)
  if [[ "$actual" == "$flag $state $permission" ]]; then
    echo "Flag verified: $actual"
  else
    echo "Flag mismatch: wanted '$flag $state $permission', cache has '${actual:-nothing}'" >&2
    failed=1
  fi
done < "$expected"
exit "$failed"
