#!/usr/bin/env bash
set -euo pipefail
muster='^[0-9]+\.[0-9]+\.[0-9]+$'
BASIS=$(tr -d '[:space:]' <<< "$BASIS")
[[ $BASIS =~ $muster ]] || { echo "::error::\"$BASIS\" ist keine Version wie 1.2.3"; exit 1; }
tags=$(gh api --paginate "repos/$GITHUB_REPOSITORY/git/matching-refs/tags/$VORSATZ" --jq '.[].ref')
hoch=$(echo "${tags//refs\/tags\/$VORSATZ/}" | grep -E "$muster" | sort -V | tail -1 || true)
if [ -z "$hoch" ] || { [ "$hoch" != "$BASIS" ] && [ "$(printf '%s\n' "$hoch" "$BASIS" | sort -V | tail -1)" = "$BASIS" ]; }; then
  version=$BASIS
else
  IFS=. read -r a b c <<< "$hoch"
  c=$((c + 1)); if [ "$c" -gt 99 ]; then b=$((b + 1)); c=0; fi   # sonst kaeme der versionCode durcheinander
  version=$a.$b.$c
fi
IFS=. read -r a b c <<< "$version"
echo "Letztes Release: ${hoch:-keins}, naechste Version: $version"
{ echo "version=$version"; echo "code=$((a * 10000 + b * 100 + c))"; } >> "$GITHUB_OUTPUT"
