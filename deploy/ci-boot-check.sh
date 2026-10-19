#!/usr/bin/env bash
# Start the PRODUCTION containers (database, backend, web) from this checkout, exactly as deploy/docker-compose.yml
# defines them, and prove they work together. Throwaway secrets, its own project name, no host ports, torn down at the end.
# It never touches a running Oakebase: nothing here shares a name, a network or a volume with one.
#
#   deploy/ci-boot-check.sh                 # build the images, then check
#   BOOT_NO_BUILD=1 deploy/ci-boot-check.sh # check images that are already built (the release pipeline does this)
#
# Exists because the configuration and the images were each "valid" while the whole did not start: the backend's health
# probe called a command its image does not have (the web waited for ever), and the web image could not be built at all
# (core plan 35). Nothing else in CI starts the production images.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

project="oakebase-ci-$$"
work="$(mktemp -d)"
net="${project}_private"
curl_image="curlimages/curl:8.10.1"
failed=0

# Images are named oakebase-core:$TAG / oakebase-web:$TAG (see docker-compose.yml). Building here uses a throw-away tag that
# is removed afterwards; BOOT_NO_BUILD=1 checks the images the release pipeline already built, whose tag it passes in TAG.
if [ -n "${BOOT_NO_BUILD:-}" ]; then
  : "${TAG:?BOOT_NO_BUILD=1 needs TAG=<the tag of the images already built>}"
else
  TAG="ci-$$"
fi
export TAG

umask 077
{
  echo "SITE_ADDRESS=ci.example.test"
  echo "POSTGRES_USER=oakebase"
  echo "POSTGRES_PASSWORD=$(openssl rand -hex 16)"
  echo "POSTGRES_DB=oakebase"
  echo "JWT_PRIVATE_KEY=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | awk '{ printf "%s\\n", $0 }')"
  echo "BOOTSTRAP_ADMIN_USERNAME=admin"
  echo "BOOTSTRAP_ADMIN_PASSWORD=Boot-$(openssl rand -hex 8)"
} > "$work/ci.env"
admin_password="$(grep '^BOOTSTRAP_ADMIN_PASSWORD=' "$work/ci.env" | cut -d= -f2)"

# The same scripts that run in production, pointed at this project and this scratch directory.
export COMPOSE_PROJECT_NAME="$project" ENV_FILE="$work/ci.env" BACKUP_DIR="$work/backups"
dc() { docker compose -f docker-compose.yml --env-file "$work/ci.env" "$@"; }
c() { docker run --rm --network "$net" "$curl_image" -s "$@"; }

ok()    { printf '  ok    %s\n' "$1"; }
bad()   { printf '  FAIL  %s\n' "$1"; failed=1; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

cleanup() {
  code=$?
  if [ "$failed" != 0 ] || [ "$code" != 0 ]; then
    echo "---- container status and the last log lines (for the failed run) ----"
    dc ps -a 2>&1 | tail -8
    dc logs --tail 40 backend web 2>&1 | tail -80
  fi
  dc down -v --remove-orphans >/dev/null 2>&1 || true
  [ -n "${BOOT_NO_BUILD:-}" ] || docker rmi "oakebase-core:$TAG" "oakebase-web:$TAG" >/dev/null 2>&1 || true
  rm -rf "$work"
  exit $(( failed != 0 ? 1 : code ))
}
trap cleanup EXIT

echo "== starting db, backend and web (project $project)"
build_flag="--build"; [ -n "${BOOT_NO_BUILD:-}" ] && build_flag="--no-build"
# --wait fails when a container never turns healthy: the backend's own health probe and the web's are part of the test.
if ! dc up -d $build_flag --wait --wait-timeout 300 db backend web; then
  bad "db, backend and web all became healthy"
  exit 1
fi
ok "db, backend and web all became healthy"

echo "== the web app"
headers="$(c -sSI http://web:3000/login | tr -d '\r')"
check "the sign-in page answers 200" 'printf "%s" "$headers" | head -1 | grep -q " 200"'
check "Content-Security-Policy is set" 'printf "%s" "$headers" | grep -qi "^content-security-policy:"'
check "framing is refused" 'printf "%s" "$headers" | grep -qi "^x-frame-options: DENY"'
check "location is allowed for this site only" 'printf "%s" "$headers" | grep -qi "^permissions-policy:.*geolocation=(self)"'
check "no X-Powered-By" '! printf "%s" "$headers" | grep -qi "^x-powered-by:"'

echo "== the backend (prod profile)"
code() { c -o /dev/null -w '%{http_code}' "$@"; }
login() { # login <forwarded-for> <password> [username]   (guessing uses a name that does not exist: guessing at the real
          # administrator would, rightly, lock that account after 5 tries - a different protection from the one tested here)
  code -X POST http://backend:8080/api/v1/auth/login -H 'Content-Type: application/json' -H "X-Device-Id: ci-$RANDOM$RANDOM" \
    -H "X-Forwarded-For: $1" -d "{\"username\":\"${3:-admin}\",\"password\":\"$2\"}"
}
check "API documentation is not served" '[ "$(code http://backend:8080/v3/api-docs)" != 200 ]'
check "only health and info are exposed (actuator/env is not served)" '[ "$(code http://backend:8080/actuator/env)" != 200 ]'
check "the bootstrap administrator signs in" '[ "$(login 203.0.113.5 "$admin_password")" = 200 ]'
check "a wrong password is refused with 401" '[ "$(login 203.0.113.6 wrong-password-123 nobody)" = 401 ]'

echo "== sign-in is limited per client address, not for the whole business"
for _ in $(seq 1 22); do login 203.0.113.10 wrong-password-123 nobody >/dev/null; done
check "an address that keeps guessing is cut off (429)" '[ "$(login 203.0.113.10 wrong-password-123 nobody)" = 429 ]'
check "another address is unaffected" '[ "$(login 203.0.113.99 "$admin_password")" = 200 ]'
check "inventing an extra hop does not dodge the limit" '[ "$(login "198.51.100.7, 203.0.113.10" wrong-password-123 nobody)" = 429 ]'

echo "== backup and restore of this database"
check "backup.sh writes a readable dump" 'ENV_FILE="$work/ci.env" ./backup.sh >/dev/null'
check "restore-check.sh restores it and the books balance" 'ENV_FILE="$work/ci.env" ./restore-check.sh >/dev/null'

[ "$failed" = 0 ] && echo "production boot check passed" || { echo "PRODUCTION BOOT CHECK FAILED"; exit 1; }
