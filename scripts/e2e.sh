#!/usr/bin/env bash
# Runs the web end-to-end suite against the real backend, on the DEV database (env/backend.dev.env).
#
#   scripts/e2e.sh [playwright args, e.g. e2e/sales-flow.spec.ts]
#
# The backend is the dev stack's (started here if it is not running, left running if it was). The web app is a
# production build served on :3101 — what is tested is what ships — and is stopped when the run ends.
# Every spec creates its own company, so the dev database collects `E2E…` companies: that is expected.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$HOME/.local/bin:$PATH"
STACK="$ROOT/scripts/stack.sh"
PORT=3101
LOG="$ROOT/.run/e2e-web.log"
mkdir -p "$ROOT/.run"

set -a; . "$ROOT/env/backend.dev.env"; set +a
API="http://localhost:${SERVER_PORT:-8080}"

started_backend=0
if ! curl -fs "$API/actuator/health" 2>/dev/null | grep -q UP; then
  "$STACK" db-create dev
  "$STACK" start dev be
  started_backend=1
fi

cleanup() {
  pid="$(ss -ltnp 2>/dev/null | grep ":$PORT " | grep -o 'pid=[0-9]*' | head -1 | cut -d= -f2 || true)"
  [ -n "$pid" ] && kill "$pid" 2>/dev/null || true
  [ "$started_backend" = 1 ] && "$STACK" stop dev be >/dev/null || true
}
trap cleanup EXIT

cd "$ROOT/web"
OAKEBASE_API_URL="$API" pnpm build > "$ROOT/.run/e2e-build.log" 2>&1 || { tail -30 "$ROOT/.run/e2e-build.log"; exit 1; }
OAKEBASE_API_URL="$API" nohup pnpm exec next start -p "$PORT" > "$LOG" 2>&1 &
timeout 90 bash -c "until curl -s -o /dev/null localhost:$PORT/login; do sleep 2; done"

OAKEBASE_E2E_BASE_URL="http://localhost:$PORT" OAKEBASE_E2E_PASSWORD="$BOOTSTRAP_ADMIN_PASSWORD" pnpm e2e "$@"
