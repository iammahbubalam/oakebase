#!/usr/bin/env bash
# Put one build into production on THIS machine, and put the previous one back if it does not prove itself.
#
#   TAG=<commit sha> deploy/release.sh          # the images oakebase-core:$TAG and oakebase-web:$TAG must already exist here
#
# Run by the release pipeline (.github/workflows/release.yml) after it has built and tested those images; can also be run by
# hand over ssh. Steps, in this order:
#   1. back up the database (first deploy: there is none yet)   - a failed backup stops the release before anything changes
#   2. start the new images and wait until every container reports healthy
#   3. smoke-test the PUBLIC address, from outside, through the door (tunnel or Caddy) - skipped only with SKIP_PUBLIC_SMOKE=1
#   4. any failure after step 1: start the previous tag again (CODE only - see "Rollback" below), exit 1
#   5. success: remember the tag in deploy/.deployed and delete all but the newest KEEP_IMAGES builds
#
# Rollback restores the previous CODE. Migrations are forward-only and additive (docs/core/MIGRATIONS.md), so the previous code runs
# on the newer schema. If a migration itself is the problem, restore the dump from step 1 (README, "Restore").
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

: "${TAG:?set TAG to the commit the images were built from}"
ENV_FILE="${ENV_FILE:-.env}"
DEPLOYED_FILE="${DEPLOYED_FILE:-.deployed}"
KEEP_IMAGES="${KEEP_IMAGES:-5}"
[ -f "$ENV_FILE" ] || { echo "no $ENV_FILE: copy .env.example and fill it in (README)" >&2; exit 1; }
export ENV_FILE TAG

dc() { docker compose -f docker-compose.yml --env-file "$ENV_FILE" "$@"; }
# A setting that is not there is an empty value, not a failure (set -e + pipefail would otherwise end the script silently).
envval() { { grep -E "^$1=" "$ENV_FILE" || true; } | tail -1 | cut -d= -f2-; }
log() { printf '%s release %s\n' "$(date -u +%H:%M:%S)" "$*"; }

for image in oakebase-core oakebase-web; do
  docker image inspect "$image:$TAG" >/dev/null 2>&1 || { echo "image $image:$TAG does not exist on this machine - build it first" >&2; exit 1; }
done

profiles="$(envval COMPOSE_PROFILES)"
case ",$profiles," in
  *,tunnel,*) [ -n "$(envval TUNNEL_TOKEN)" ] || { echo "COMPOSE_PROFILES has 'tunnel' but TUNNEL_TOKEN is empty in $ENV_FILE" >&2; exit 1; } ;;
  *,caddy,*) ;;
  *) [ -n "${ALLOW_NO_DOOR:-}" ] || { echo "COMPOSE_PROFILES in $ENV_FILE must name the door: 'tunnel' or 'caddy'" >&2; exit 1; } ;;   # ALLOW_NO_DOOR=1: rehearsals only
esac

previous="$(cat "$DEPLOYED_FILE" 2>/dev/null || true)"
log "deploying $TAG (previous: ${previous:-none})"

# 1. back up what is running now. Nothing running = first deploy = nothing to lose.
if dc ps --status running --services 2>/dev/null | grep -qx db; then
  ./backup.sh
else
  log "no database running yet - first deploy, no backup"
fi

up() { TAG="$1" dc up -d --no-build --remove-orphans --wait --wait-timeout 300; }

# 2 + 3. start it, then look at it from the outside.
proven() {
  up "$TAG" || return 1
  if [ "${SKIP_PUBLIC_SMOKE:-}" = 1 ]; then
    log "public smoke test skipped (SKIP_PUBLIC_SMOKE=1)"
    return 0
  fi
  url="https://$(envval SITE_ADDRESS)"
  # The door (a tunnel reconnecting, a certificate) can need a moment after a restart: look for up to 90 seconds.
  for attempt in $(seq 1 18); do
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
