#!/bin/sh
set -eu
out=$1
shift
sum=$(cat "$@" | sha256sum | cut -c1-16)
printf 'package app.alamos.home\n\ninternal const val ICON_SOURCES = "%s"\n' "$sum" > "$out"
