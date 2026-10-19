#!/usr/bin/env bash
# Put the release that deploy/pull.sh has verified and pulled into production on THIS machine, and put the previous one back if it
# does not prove itself. This is the "Release" step of .github/workflows/release.yml; by hand: `deploy/deploy.sh <commit>`.
#
# What runs is decided by DIGEST, never by tag: .release/candidate.env (written by pull.sh) names the images, .release/current.env
# is what is running now, .release/previous.env what ran before. Steps, in this order:
#   1. back up the database (first deploy: there is none yet)   - a failed backup stops the release before anything changes
#   2. start the candidate images and wait until every container reports healthy
#   3. smoke-test the PUBLIC address, from outside, through the Cloudflare Tunnel - skipped only with SKIP_PUBLIC_SMOKE=1
#   4. any failure after step 1: start the previous images again (CODE only - see "Rollback" below), exit 1
#   5. success: the candidate becomes current, current becomes previous; images no release refers to any more are deleted
#
# Rollback restores the previous CODE. Migrations are forward-only and additive (docs/core/MIGRATIONS.md), so the previous code
# runs on the newer schema. If a migration itself is the problem, restore the dump from step 1 (README, "Restore").
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
cd "$DEPLOY_DIR"
LOG_TAG=release

[ -f "$RELEASE_DIR/candidate.env" ] || { echo "nothing to release: run deploy/pull.sh <commit> first" >&2; exit 1; }
commit="$(release_value candidate COMMIT)"
core_image="$(release_value candidate CORE_IMAGE)"
web_image="$(release_value candidate WEB_IMAGE)"
[ -n "$commit" ] && [ -n "$core_image" ] && [ -n "$web_image" ] || { echo "$RELEASE_DIR/candidate.env is incomplete" >&2; exit 1; }
KEEP_OTHER_IMAGES="${KEEP_OTHER_IMAGES:-0}"
export ENV_DIR

for ref in "$core_image" "$web_image"; do
  docker image inspect "$ref" >/dev/null 2>&1 || { echo "image $ref is not on this machine - run deploy/pull.sh first" >&2; exit 1; }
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

prev_commit="$(release_value current COMMIT)"
prev_core="$(release_value current CORE_IMAGE)"
prev_web="$(release_value current WEB_IMAGE)"
log "releasing $commit (running now: ${prev_commit:-nothing})"

# 1. back up what is running now. Nothing running = first deploy = nothing to lose.
if dc ps --status running --services 2>/dev/null | grep -qx db; then
  ./backup.sh
else
  log "no database running yet - first deploy, no backup"
fi

# shellcheck disable=SC2086  # $services is deliberately split into words
up() { CORE_IMAGE="$1" WEB_IMAGE="$2" dc up -d --no-build --remove-orphans --wait --wait-timeout 300 $services; }

# 2 + 3. start it, then look at it from the outside.
proven() {
  up "$core_image" "$web_image" || return 1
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
  # 5. the candidate is now what runs; what ran before is the rollback target.
  umask 077
  [ -f "$RELEASE_DIR/current.env" ] && cp "$RELEASE_DIR/current.env" "$RELEASE_DIR/previous.env"
  { cat "$RELEASE_DIR/candidate.env"; echo "RELEASED_AT=$(date -u +%Y-%m-%dT%H:%M:%SZ)"; } > "$RELEASE_DIR/current.env.new"
  mv "$RELEASE_DIR/current.env.new" "$RELEASE_DIR/current.env"
  rm -f "$RELEASE_DIR/candidate.env"
  # Delete the images of every OTHER release of ours (older ones are pulled again if ever wanted: the registry keeps them).
  keep=" $core_image $web_image $(release_value previous CORE_IMAGE) $(release_value previous WEB_IMAGE) "
  for repo in "$REGISTRY_PREFIX-core" "$REGISTRY_PREFIX-web"; do
    for ref in $(docker images "$repo" --digests --format '{{.Repository}}@{{.Digest}}' | grep -v '<none>' || true); do
      case "$keep" in *" $ref "*) ;; *) [ "$KEEP_OTHER_IMAGES" = 1 ] || docker rmi "$ref" >/dev/null 2>&1 || true ;; esac
    done
  done
  log "released $commit"
  exit 0
fi

# 4. it did not prove itself.
log "FAILED: $commit did not become healthy and reachable"
dc logs --tail 60 backend web 2>&1 | tail -90 || true
if [ -n "$prev_core" ] && [ -n "$prev_web" ] && [ "$prev_commit" != "$commit" ] \
   && docker image inspect "$prev_core" >/dev/null 2>&1 && docker image inspect "$prev_web" >/dev/null 2>&1; then
  log "rolling back to $prev_commit (code only)"
  if up "$prev_core" "$prev_web"; then log "rolled back: $prev_commit is serving again"; else log "ROLLBACK FAILED too - the site is down; see the logs above"; fi
else
  log "nothing to roll back to (first deploy, or the previous images were removed)"
fi
exit 1
