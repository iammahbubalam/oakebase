#!/usr/bin/env bash
# Start the PRODUCTION containers (database, backend, web) from this checkout, exactly as deploy/docker-compose.yml
# defines them, and prove they work together. Throwaway secrets, its own project name, no host ports, torn down at the end.
# It never touches a running Oakebase: nothing here shares a name, a network or a volume with one.
#
#   deploy/ci-boot-check.sh                 # build the images from this checkout, then check (a developer, the deploy-kit gate)
#   BOOT_NO_BUILD=1 CORE_IMAGE=<ref> WEB_IMAGE=<ref> deploy/ci-boot-check.sh
#                                           # check images that already exist - by digest from the registry: what the release pipeline
#                                           # does on the exact images it will deploy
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

# The images come from CORE_IMAGE / WEB_IMAGE (see docker-compose.yml). Building here tags them with a throw-away name that is
# removed afterwards; BOOT_NO_BUILD=1 checks the images it is given, and removes nothing it did not make.
if [ -n "${BOOT_NO_BUILD:-}" ]; then
  : "${CORE_IMAGE:?BOOT_NO_BUILD=1 needs CORE_IMAGE=<image reference>}" "${WEB_IMAGE:?BOOT_NO_BUILD=1 needs WEB_IMAGE=<image reference>}"
else
  CORE_IMAGE="oakebase-core:ci-$$"; WEB_IMAGE="oakebase-web:ci-$$"
fi
export CORE_IMAGE WEB_IMAGE

# The environment the way it sits on a DEV machine, where the stack runs directly and every address is "localhost": the compose file
# must override those (database at db:5432, backend at backend:8080, one trusted proxy hop ...), and this proves it does.
# The database ROOT (postgres.prod.env) is a separate superuser; the application's own role is created at the database's first start.
umask 077
mkdir -p "$work/env"
app_user="oakebase_prod"; root_user="postgres"
root_password="$(openssl rand -hex 16)"; app_password="$(openssl rand -hex 16)"
admin_password="Boot-$(openssl rand -hex 8)"
cat > "$work/env/backend.prod.env" <<ENV
SPRING_PROFILES_ACTIVE=prod
SERVER_PORT=8081
POSTGRES_HOST=localhost
POSTGRES_PORT=5432
POSTGRES_DB=oakebase_prod
POSTGRES_USER=$app_user
POSTGRES_PASSWORD=$app_password
DB_URL=jdbc:postgresql://localhost:5432/oakebase_prod
DB_USERNAME=$app_user
DB_PASSWORD=$app_password
DB_POOL_SIZE=20
JWT_PRIVATE_KEY=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | awk '{ printf "%s\\n", $0 }')
JWT_ACCESS_TTL=PT15M
JWT_REFRESH_TTL=P30D
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_PASSWORD=$admin_password
CORS_ORIGINS=http://localhost:3002
ENV
printf 'OAKEBASE_API_URL=http://localhost:8081\nWEB_PORT=3002\nCSP_MODE=enforce\nTRUST_PROXY=0\n' > "$work/env/web.prod.env"
printf 'POSTGRES_ROOT_USER=%s\nPOSTGRES_ROOT_PASSWORD=%s\n' "$root_user" "$root_password" > "$work/env/postgres.prod.env"
printf 'SITE_ADDRESS=ci.example.test\nTUNNEL_TOKEN=ci-not-a-real-token\n' > "$work/env/tunnel.prod.env"

# The same scripts that run in production, pointed at this project and this scratch directory.
export COMPOSE_PROJECT_NAME="$project" ENV_DIR="$work/env" BACKUP_DIR="$work/backups"
# shellcheck source=lib.sh
. ./lib.sh   # dc() and the rest
c() { docker run --rm --network "$net" "$curl_image" -s "$@"; }

ok()    { printf '  ok    %s\n' "$1"; }
bad()   { printf '  FAIL  %s\n' "$1"; failed=1; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

cleanup() {
  code=$?
  if [ "$failed" != 0 ] || [ "$code" != 0 ]; then
    echo "---- container status and the last log lines (for the failed run) ----"
    dc ps -a 2>&1 | tail -8
    # The cause first (a stack trace's tail says nothing), then the last lines of each service.
    dc logs backend 2>&1 | grep -E "APPLICATION FAILED|Description:|Action:|Caused by:|Reason:" | sort -u | head -8
    dc logs --tail 25 backend web 2>&1 | tail -50
  fi
  dc down -v --remove-orphans >/dev/null 2>&1 || true
  [ -n "${BOOT_NO_BUILD:-}" ] || docker rmi "$CORE_IMAGE" "$WEB_IMAGE" >/dev/null 2>&1 || true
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

echo "== the environment files, written for a dev machine, are wired for Docker"
cat > "$work/wiring.py" <<'PY'
import json, sys
cfg = json.load(sys.stdin)["services"]
app_user, root_password, jwt_marker, site = sys.argv[1:5]
env = lambda svc: {k: str(v) for k, v in (cfg[svc].get("environment") or {}).items()}
problems = []
def need(cond, text):
    if not cond: problems.append(text)
need(env("web").get("TRUST_PROXY") == "1", "web TRUST_PROXY is not 1 (the file says 0)")
need(env("web").get("OAKEBASE_API_URL") == "http://backend:8080", "web does not call the backend at backend:8080")
need(env("backend").get("DB_URL", "").startswith("jdbc:postgresql://db:5432/"), "backend DB_URL is not db:5432")
need(env("backend").get("SERVER_PORT") == "8080", "backend SERVER_PORT is not 8080")
need(env("backend").get("CORS_ORIGINS") == "https://" + site, "backend CORS origin is not the public hostname")
need(env("backend").get("DB_USERNAME") == app_user, "backend does not connect as the application role")
for svc in cfg:
    need(not cfg[svc].get("ports"), svc + " publishes a host port")
    if svc != "backend": need(jwt_marker not in json.dumps(env(svc)), "the JWT key reached " + svc)
    if svc != "db": need(root_password not in json.dumps(env(svc)), "the database root password reached " + svc)
print("\n".join(problems))
PY
wiring_problems="$(dc config --format json | python3 "$work/wiring.py" "$app_user" "$root_password" "BEGIN PRIVATE KEY" "ci.example.test" 2>&1)"
check "topology settings override the localhost values; the JWT key and the root password reach only their own container; nothing is published" '[ -z "$wiring_problems" ]'
[ -z "$wiring_problems" ] || printf '        %s\n' "$wiring_problems"

echo "== the database: root and application role are separate"
root_psql() { local db="$1"; shift; dc exec -T db psql -U "$root_user" -d "$db" -At "$@" | tr -d '\r'; }
q_super="select rolsuper or rolcreaterole or rolcreatedb from pg_roles where rolname = '$app_user'"
q_owner="select pg_get_userbyid(datdba) from pg_database where datname = 'oakebase_prod'"
q_schema="select count(*) from pg_namespace where nspname = 'accounting'"
check "the application role is not a superuser (nor may it create roles or databases)" '[ "$(root_psql postgres -c "$q_super")" = f ]'
check "the application role owns its database" '[ "$(root_psql postgres -c "$q_owner")" = "$app_user" ]'
check "the schema was migrated by that role (the accounting schema exists)" '[ "$(root_psql oakebase_prod -c "$q_schema")" = 1 ]'

echo "== the web app"
# Requests reach the web app through the Cloudflare Tunnel, which says they arrived over HTTPS; the checks send the same header.
headers="$(c -sSI -H 'X-Forwarded-Proto: https' http://web:3000/login | tr -d '\r')"
check "the sign-in page answers 200" 'printf "%s" "$headers" | head -1 | grep -q " 200"'
check "Content-Security-Policy is set" 'printf "%s" "$headers" | grep -qi "^content-security-policy:"'
check "framing is refused" 'printf "%s" "$headers" | grep -qi "^x-frame-options: DENY"'
check "location is allowed for this site only" 'printf "%s" "$headers" | grep -qi "^permissions-policy:.*geolocation=(self)"'
check "no X-Powered-By" '! printf "%s" "$headers" | grep -qi "^x-powered-by:"'
check "HSTS is sent on a request that came over HTTPS" 'printf "%s" "$headers" | grep -qi "^strict-transport-security:"'
plain="$(c -sSI -H 'CF-Visitor: {"scheme":"http"}' http://web:3000/login | tr -d '\r')"
check "a visitor who reached Cloudflare over plain http is redirected to https" 'printf "%s" "$plain" | head -1 | grep -qE " (301|302|307|308)" && printf "%s" "$plain" | grep -qi "^location: https://"'
bare="$(c -sSI http://web:3000/login | tr -d '\r')"
check "a request with no proxy header at all (the health probe, curl) is served, not redirected" 'printf "%s" "$bare" | head -1 | grep -q " 200"'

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
check "backup.sh writes a readable dump" './backup.sh >/dev/null'
check "restore-check.sh restores it (as the application role) and the books balance" './restore-check.sh >/dev/null'

[ "$failed" = 0 ] && echo "production boot check passed" || { echo "PRODUCTION BOOT CHECK FAILED"; exit 1; }
