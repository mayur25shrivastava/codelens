#!/usr/bin/env bash
# Usage: infra/scripts/package-phase.sh <phase-number> <short-name>
# Produces ../codelens-phase-<N>-<short-name>.zip next to the repo folder.
set -euo pipefail
[ $# -eq 2 ] || { echo "usage: $0 <phase-number> <short-name>"; exit 1; }
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$(dirname "$ROOT")/codelens-phase-$1-$2.zip"
rm -f "$OUT"
cd "$(dirname "$ROOT")"
zip -r -q "$OUT" "$(basename "$ROOT")" \
  -x '*/node_modules/*' '*/target/*' '*/build/*' '*/dist/*' '*/.git/*' \
     '*/.env' '*/.idea/*' '*/.vscode/*' '*.iml' '*/.clone-cache/*' '*.zip'
echo "$OUT"
