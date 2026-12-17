#!/usr/bin/env bash
# One command to reproduce the evaluation report.
#
#   eval/run.sh                         retrieval-only run of the full matrix on the pinned target
#   eval/run.sh --answers --yes         also generate and score answers (uses the chat model; --yes confirms the cost)
#   eval/run.sh --smoke                 tiny end-to-end check on the bundled fixture (not a benchmark)
#   eval/run.sh --render results.json   re-render report.md from an earlier results.json (no database, no network)
#   Any other --eval.<name>=<value> argument is passed through (e.g. --eval.repeat=5 --eval.configs=eval/configs/x.yaml).
#
# Needs: git, Java 21, a running Postgres (docker compose up -d postgres) and the embedding/chat provider configured
# in .env exactly as for the app. Nothing here changes the app's data except repos named eval/<repo>-<index profile>.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
PASS=()
SMOKE=0
ANSWERS=0
RENDER=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --smoke) SMOKE=1 ;;
    --answers) ANSWERS=1 ;;
    --yes) PASS+=("--eval.yes=true") ;;
    --render) RENDER="${2:?--render needs a results.json}"; shift ;;
    *) PASS+=("$1") ;;
  esac
  shift
done
# shellcheck source=/dev/null
if [[ -f .env ]]; then set -a; . ./.env; set +a; fi
mkdir -p "$ROOT/.eval-cache"

if [[ -z "$RENDER" ]]; then
  if [[ "$SMOKE" == 1 ]]; then
    DIR="$ROOT/.eval-cache/smoke-repo"
    rm -rf "$DIR"; mkdir -p "$DIR"
    cp -R backend/src/test/resources/fixtures/sample-repo/. "$DIR/"
    git -C "$DIR" init -q
    git -C "$DIR" -c user.name=eval -c user.email=eval@example.invalid add -A
    git -C "$DIR" -c user.name=eval -c user.email=eval@example.invalid commit -q -m smoke
    PASS+=("--eval.repo-dir=$DIR" "--eval.questions=eval/questions/smoke.yaml" "--eval.include-unverified=true" "--eval.label=smoke")
  else
    # shellcheck disable=SC1091
    . eval/TARGET
    [[ -n "${COMMIT_SHA:-}" ]] || { echo "eval/TARGET has no COMMIT_SHA. Pick and record the pinned commit first." >&2; exit 2; }
    DIR="$ROOT/.eval-cache/target"
    if [[ ! -d "$DIR/.git" ]]; then git clone --quiet "$REPO_URL" "$DIR"; fi
    git -C "$DIR" fetch --quiet origin
    git -C "$DIR" checkout --quiet --detach "$COMMIT_SHA"
    git -C "$DIR" clean -fdq
    PASS+=("--eval.repo-dir=$DIR")
  fi
  [[ "$ANSWERS" == 1 ]] && PASS+=("--eval.answers=true")
fi

find_jar() {
  local f
  for f in backend/target/codelens-backend-*.jar; do
    [[ -e "$f" && "$f" != *.original ]] && { echo "$f"; return 0; }
  done
  return 0
}
JAR="$(find_jar)"
if [[ -z "$JAR" ]]; then
  (cd backend && mvn -q -DskipTests package)
  JAR="$(find_jar)"
fi
if [[ -n "$RENDER" ]]; then
  # Pure rendering: no Spring context, no database, no network.
  OUT="$(dirname "$RENDER")/report.md"
  java -Dloader.main=com.codelens.eval.RenderMain -cp "$JAR" org.springframework.boot.loader.launch.PropertiesLauncher "$RENDER" "$OUT"
  exit 0
fi
exec java -jar "$JAR" --spring.profiles.active=eval "${PASS[@]}"
