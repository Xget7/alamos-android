#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
alamos="$here/../../os/vendor/alamos"
exec bash "$here/mac-apk.sh" catalog AlamosUiCatalog "$alamos/apps/AlamosUiCatalog" \
  "$alamos/libs/alamosscreen" "$alamos/libs/systembar" "$alamos/libs/keyboard"
