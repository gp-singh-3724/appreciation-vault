#!/usr/bin/env bash
#
# Records the contributor flow end to end and builds the mp4.
#
# Brings up everything it needs, drives the real app against a real Supabase,
# and fails loudly if any step did not actually happen. Nothing is mocked: the
# messages in the finished video were written through the form and read back out
# of Postgres.
#
#   bash tools/demo/run-web-demo.sh [output.mp4] [speed]
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="${1:-$ROOT/contributor-flow.mp4}"
SPEED="${2:-2.3}"
WORK="${DEMO_WORK:-/tmp/av-web-demo}"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
LINK_HOST="http://127.0.0.1:5173"

cd "$ROOT"

echo "==> supabase"
supabase start >/dev/null 2>&1 || true
# A reset every time. The tour asserts on what it finds — three messages waiting,
# none of them approved — and a database carrying a previous run's approvals
# makes it record something other than what the captions say.
supabase db reset >/dev/null

echo "==> web"
if ! curl -fsS -o /dev/null "$LINK_HOST/o/signin" 2>/dev/null; then
  ( cd web && npm run dev >"$WORK-web.log" 2>&1 & )
  for _ in $(seq 1 40); do
    curl -fsS -o /dev/null "$LINK_HOST/o/signin" 2>/dev/null && break
    sleep 1
  done
fi
curl -fsS -o /dev/null "$LINK_HOST/o/signin" || { echo "web dev server never came up"; exit 1; }

echo "==> mail catcher"
curl -fsS -X DELETE "http://127.0.0.1:54324/api/v1/messages" >/dev/null

echo "==> chrome"
pkill -f "remote-debugging-port=9222" 2>/dev/null || true
sleep 1
rm -rf "$WORK-profile"
"$CHROME" --remote-debugging-port=9222 --user-data-dir="$WORK-profile" \
  --no-first-run --no-default-browser-check --window-size=1300,900 \
  --hide-crash-restore-bubble "about:blank" >"$WORK-chrome.log" 2>&1 &
sleep 4

echo "==> recording"
DEMO_OUT="$WORK" node tools/demo/web-demo.mjs

echo "==> building"
python3 tools/demo/build-video.py "$WORK" "$OUT" "$SPEED"
