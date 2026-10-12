#!/usr/bin/env bash
# Every web gate in order: check, build, JS budget, dependency audit, end-to-end. Stops at the first failure.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$HOME/.local/bin:$PATH"
cd "$ROOT/web"
echo "== check";  pnpm check
echo "== budget"; pnpm build > /dev/null && pnpm budget
echo "== audit";  pnpm audit:check
echo "== e2e";    "$ROOT/scripts/e2e.sh"
echo "all web gates passed"
