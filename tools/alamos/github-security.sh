#!/usr/bin/env bash
set -euo pipefail
repo=${1:-Xget7/alamos-android}
ruleset_name="main is protected"
failed=0

apply() {
  local name=$1
  shift
  if "$@" >/dev/null 2>&1; then
    printf 'on: %s\n' "$name"
  else
    printf 'not available: %s\n' "$name"
    failed=1
  fi
}

analysis() {
  local key=$1
  gh api -X PATCH "repos/$repo" --input - <<<"{\"security_and_analysis\":{\"$key\":{\"status\":\"enabled\"}}}" >/dev/null
  [[ $(gh api "repos/$repo" --jq ".security_and_analysis.$key.status // empty") == enabled ]]
}

ruleset() {
  local id
  id=$(gh api "repos/$repo/rulesets" --jq ".[] | select(.name == \"$ruleset_name\") | .id")
  local body
  body=$(printf '{"name":"%s","target":"branch","enforcement":"active","conditions":{"ref_name":{"include":["~DEFAULT_BRANCH"],"exclude":[]}},"rules":[{"type":"deletion"},{"type":"non_fast_forward"}]}' "$ruleset_name")
  if [[ -n "$id" ]]; then
    gh api -X PUT "repos/$repo/rulesets/$id" --input - <<<"$body"
  else
    gh api -X POST "repos/$repo/rulesets" --input - <<<"$body"
  fi
}

apply "Dependabot alerts" gh api -X PUT "repos/$repo/vulnerability-alerts"
apply "Dependabot security fixes" gh api -X PUT "repos/$repo/automated-security-fixes"
apply "secret scanning" analysis secret_scanning
apply "push protection" analysis secret_scanning_push_protection
apply "private vulnerability reporting" gh api -X PUT "repos/$repo/private-vulnerability-reporting"
apply "ruleset on main" ruleset
exit "$failed"
