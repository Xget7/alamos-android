#!/usr/bin/env bash
set -euo pipefail
common=$(git -C "$(dirname "$0")" rev-parse --path-format=absolute --git-common-dir)
printf '%s/.build/graphene-linux/ssh_config\n' "$(dirname "$common")"
