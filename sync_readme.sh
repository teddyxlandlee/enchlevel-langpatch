#!/usr/bin/env bash
# Syncs docs/README.md to Modrinth

PROJECT_ID="${PROJECT_ID:-Lf4kDKU9}"
DESC_FILE="$(dirname -- "$(readlink -f -- "$0")")/docs/README.md"

if [ -z "$MR_TOKEN" ] ; then
  echo 'MR_TOKEN not set'
  exit 1
fi

if [ ! -f "$DESC_FILE" ] ; then
  echo "Not regular file: $DESC_FILE"
  exit 1
fi

jq -Rs '{description: .}' "$DESC_FILE" | curl -sS --fail-with-body -o /dev/null -w 'HTTP %{http_code}\n' \
  -X PATCH \
  -H "Authorization: $MR_TOKEN" \
  -A "teddyxlandlee/enchlevel-langpatch#sync_readme/1" \
  --json @- \
  "https://api.modrinth.com/v3/project/$PROJECT_ID"

