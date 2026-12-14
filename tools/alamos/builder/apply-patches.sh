#!/usr/bin/env bash
set -euo pipefail
source_root=$1
shift
patch_roots=("$@")
shopt -s nullglob

applied_prefix() {
  local tree=$1
  shift
  local series=("$@") k scratch path patch i
  for ((k = ${#series[@]}; k > 0; k--)); do
    scratch=$(mktemp -d)
    for patch in "${series[@]:0:k}"; do
      while IFS=$'\t' read -r _ _ path; do
        if [[ -f "$tree/$path" ]]; then
          mkdir -p "$scratch/$(dirname "$path")"
          cp "$tree/$path" "$scratch/$path"
        fi
      done < <(git -C "$tree" apply --numstat "$patch")
    done
    for ((i = k - 1; i >= 0; i--)); do
      if ! (cd "$scratch" && git apply --reverse "${series[i]}" 2>/dev/null); then
        break
      fi
    done
    rm -rf "$scratch"
    if ((i < 0)); then
      echo "$k"
      return
    fi
  done
  echo 0
}

projects=()
for root in "${patch_roots[@]}"; do
  for dir in "$root"/*/; do
    name=$(basename "$dir")
    [[ " ${projects[*]} " == *" $name "* ]] || projects+=("$name")
  done
done

for name in "${projects[@]}"; do
  project=${name//__//}
  tree="$source_root/$project"
  series=()
  for root in "${patch_roots[@]}"; do
    series+=("$root/$name/"*.patch)
  done
  ((${#series[@]})) || continue
  done_count=$(applied_prefix "$tree" "${series[@]}")
  for patch in "${series[@]:0:done_count}"; do
    echo "Patch already applied: $project/$(basename "$patch")"
  done
  for patch in "${series[@]:done_count}"; do
    if ! git -C "$tree" apply --check "$patch"; then
      echo "Patch does not apply: $project/$(basename "$patch")" >&2
      echo "The tree holds an older version of a patch in this series; restore the files that series changed, then build again." >&2
      exit 1
    fi
    git -C "$tree" apply "$patch"
    echo "Patch applied: $project/$(basename "$patch")"
  done
done
