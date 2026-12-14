#!/usr/bin/env bash
# Stage both files so GrapheneOS enables fs-verity and checks the v4 signature.
set -euo pipefail

serial=${1:?Supply an adb serial}
apk=${2:?Supply a signed APK}
signature=${3:-"$apk.idsig"}
test -s "$apk" && test -s "$signature" || {
    echo "The APK and its matching .idsig file are required." >&2
    exit 1
}

device=(adb -s "$serial" shell -T)
created=$("${device[@]}" pm install-create -r)
if [[ ! "$created" =~ \[([0-9]+)\] ]]; then
    echo "$created" >&2
    exit 1
fi
session=${BASH_REMATCH[1]}
trap '"${device[@]}" pm install-abandon "$session" >/dev/null 2>&1 || true' EXIT
write_file() {
    local path=$1 name=$2 size
    size=$(wc -c <"$path" | tr -d '[:space:]')
    "${device[@]}" pm install-write -S "$size" "$session" "$name" - <"$path"
}
write_file "$apk" base.apk
write_file "$signature" base.apk.idsig
"${device[@]}" pm install-commit "$session"
trap - EXIT
