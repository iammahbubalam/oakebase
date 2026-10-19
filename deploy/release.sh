#!/usr/bin/env bash
# Put the build of the checked-out commit into production on THIS machine, and put the previous build back if it does not
# prove itself. This is the "Release" step of .github/workflows/release.yml; by hand: `deploy/release.sh` (after
# `deploy/build.sh`), or all three stages in a row with `deploy/deploy.sh` / `make release`.
#
#   TAG=<commit>  defaults to the checked-out commit; the images oakebase-core:$TAG and oakebase-web:$TAG must exist here.
#
# Steps, in this order:
#   1. back up the database (first deploy: there is none yet)   - a failed backup stops the release before anything changes
#   2. start the new images and wait until every container reports healthy
#   3. smoke-test the PUBLIC address, from outside, through the Cloudflare Tunnel - skipped only with SKIP_PUBLIC_SMOKE=1
#   4. any failure after step 1: start the previous build again (CODE only - see "Rollback" below), exit 1
#   5. success: remember the build in deploy/.deployed and delete all but the newest KEEP_IMAGES builds
#
# Rollback restores the previous CODE. Migrations are forward-only and additive (docs/core/MIGRATIONS.md), so the previous code
# runs on the newer schema. If a migration itself is the problem, restore the dump from step 1 (README, "Restore").
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
cd "$DEPLOY_DIR"
LOG_TAG=release

TAG="${TAG:-$(git -C "$REPO_DIR" rev-parse HEAD)}"
DEPLOYED_FILE="${DEPLOYED_FILE:-$DEPLOY_DIR/.deployed}"
KEEP_IMAGES="${KEEP_IMAGES:-5}"
export TAG ENV_DIR

for image in oakebase-core oakebase-web; do
  docker image inspect "$image:$TAG" >/dev/null 2>&1 || { echo "image $image:$TAG does not exist on this machine - build it first (deploy/build.sh)" >&2; exit 1; }
done

# What a release cannot do without: refuse early, with the name of the missing setting, instead of a backend that never starts.
for key in POSTGRES_USER POSTGRES_PASSWORD POSTGRES_DB JWT_PRIVATE_KEY BOOTSTRAP_ADMIN_USERNAME BOOTSTRAP_ADMIN_PASSWORD; do
  [ -n "$(envval backend "$key")" ] || { echo "$key is empty or missing in $ENV_DIR/backend.prod.env" >&2; exit 1; }
done
[ -n "$(envval postgres POSTGRES_ROOT_PASSWORD)" ] || { echo "POSTGRES_ROOT_PASSWORD is empty or missing in $ENV_DIR/postgres.prod.env" >&2; exit 1; }
[ -n "$(envval tunnel SITE_ADDRESS)" ] || { echo "SITE_ADDRESS is empty or missing in $ENV_DIR/tunnel.prod.env" >&2; exit 1; }
# The tunnel is the only way in. NO_TUNNEL=1 starts just db, backend and web (rehearsals only: there is no Cloudflare to talk to).
services=""
if [ -n "${NO_TUNNEL:-}" ]; then
  services="db backend web"
else
  [ -n "$(envval tunnel TUNNEL_TOKEN)" ] || { echo "TUNNEL_TOKEN is empty or missing in $ENV_DIR/tunnel.prod.env: the tunnel is the only way in (deploy/README.md)" >&2; exit 1; }
fi

previous="$(cat "$DEPLOYED_FILE" 2>/dev/null || true)"
log "releasing $TAG (previous: ${previous:-none})"

# 1. back up what is running now. Nothing running = first deploy = nothing to lose.
if dc ps --status running --services 2>/dev/null | grep -qx db; then
  ./backup.sh
else
  log "no database running yet - first deploy, no backup"
fi

# shellcheck disable=SC2086  # $services is deliberately split into words
up() { TAG="$1" dc up -d --no-build --remove-orphans --wait --wait-timeout 300 $services; }

# 2 + 3. start it, then look at it from the outside.
proven() {
  up "$TAG" || return 1
  if [ "${SKIP_PUBLIC_SMOKE:-}" = 1 ]; then
    log "public smoke test skipped (SKIP_PUBLIC_SMOKE=1)"
    return 0
  fi
  url="https://$(envval tunnel SITE_ADDRESS)"
  # The tunnel can need a moment after a restart to reconnect: look for up to 90 seconds.
  for _ in $(seq 1 18); do
    if ./smoke.sh "$url" >/dev/null 2>&1; then log "smoke test passed at $url"; return 0; fi
    sleep 5
  done
  ./smoke.sh "$url" || true   # once more, out loud, so the log shows what failed
  return 1
}

if proven; then
  echo "$TAG" > "$DEPLOYED_FILE"
  # 5. keep the newest builds (and the two that matter), delete the rest.
  for image in oakebase-core oakebase-web; do
    old_tags="$(docker images "$image" --format '{{.Tag}}' | grep -vx "$TAG" | grep -vx "${previous:-__none__}" | grep -vx local \
      | tail -n +"$KEEP_IMAGES" || true)"
    for old in $old_tags; do docker rmi "$image:$old" >/dev/null 2>&1 || true; done
  done
  log "released $TAG"
  exit 0
fi

# 4. it did not prove itself.
log "FAILED: $TAG did not become healthy and reachable"
dc logs --tail 60 backend web 2>&1 | tail -90 || true
if [ -n "$previous" ] && [ "$previous" != "$TAG" ] && docker image inspect "oakebase-core:$previous" >/dev/null 2>&1; then
  log "rolling back to $previous (code only)"
  if up "$previous"; then log "rolled back: $previous is serving again"; else log "ROLLBACK FAILED too - the site is down; see the logs above"; fi
else
  log "nothing to roll back to (first deploy, or the previous build was removed)"
fi
exit 1
