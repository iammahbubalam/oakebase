#!/usr/bin/env bash
# Runs the Oakebase stack (database, backend, web) in one of two environments, from env/*.env.
#
#   scripts/stack.sh init                     create env/*.env from the examples, with generated secrets
#   scripts/stack.sh db-create <dev|prod>     create that environment's database (and role) in the local postgres
#   scripts/stack.sh start  <dev|prod> [be|fe|all]
#   scripts/stack.sh stop   <dev|prod> [be|fe|all]
#   scripts/stack.sh status
#   scripts/stack.sh psql | db-backup | db-drop <env>,  db-restore <env> <file>
#   scripts/stack.sh logs   <dev|prod> <be|fe>
#
# Normally used through `make` (see `make help`). State lives in .run/ (pids, logs, the jar copy).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_DIR="$ROOT/env"
RUN_DIR="$ROOT/.run"
JAR_SRC="$ROOT/core/target/oakebase-0.0.1-SNAPSHOT.jar"
export PATH="$HOME/.local/bin:$PATH"

die() { echo "error: $*" >&2; exit 1; }
need_env() { case "${1:-}" in dev|prod) ;; *) die "environment must be 'dev' or 'prod'";; esac; }
load() { set -a; # shellcheck disable=SC1090
  . "$1"; set +a; }
file_of() { local f="$ENV_DIR/$1.$2.env"; [ -f "$f" ] || die "$f is missing — run 'make env-init'"; echo "$f"; }
# docker compose reads POSTGRES_* from the environment to define the container; the stack's env files
# (which we source) must not leak into it, or every start would "recreate" postgres with another config.
dc() { ( unset POSTGRES_USER POSTGRES_PASSWORD POSTGRES_DB POSTGRES_PORT DB_HOST PGADMIN_EMAIL PGADMIN_PASSWORD PGADMIN_PORT; cd "$ROOT" && docker compose "$@" ); }
pid_alive() { [ -f "$1" ] && kill -0 "$(cat "$1")" 2>/dev/null; }

gen_key() { openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | awk '{ printf "%s\\n", $0 }'; }
rand() { openssl rand -hex 16; }

write_if_missing() { # write_if_missing <file> — content on stdin
  local target="$1"
  if [ -f "$target" ]; then cat >/dev/null; echo "kept     ${target#$ROOT/}"; return; fi
  cat > "$target"; chmod 600 "$target"; echo "created  ${target#$ROOT/}"
}

init() {
  mkdir -p "$ENV_DIR" "$RUN_DIR"
  local root_env="$ROOT/.env"
  local dev_key dev_admin_pw pg_user pg_pass
  dev_key="$(grep -E '^JWT_PRIVATE_KEY=' "$root_env" 2>/dev/null | cut -d= -f2- || true)"
  [ -n "$dev_key" ] || dev_key="$(gen_key)"
  dev_admin_pw="$(cat "$ROOT/web/e2e/.auth/throwaway-admin.pw" 2>/dev/null || true)"
  [ -n "$dev_admin_pw" ] || dev_admin_pw="$(rand)"
  pg_user="$(grep -E '^POSTGRES_USER=' "$root_env" 2>/dev/null | cut -d= -f2 || true)"; pg_user="${pg_user:-oakebase}"
  pg_pass="$(grep -E '^POSTGRES_PASSWORD=' "$root_env" 2>/dev/null | cut -d= -f2 || true)"; pg_pass="${pg_pass:-oakebase}"
  local prod_key prod_admin_pw prod_db_pw
  prod_key="$(gen_key)"; prod_admin_pw="$(rand)"; prod_db_pw="$(rand)"

  write_if_missing "$ENV_DIR/backend.dev.env" <<EOF
# Backend — DEVELOPMENT. Loaded by scripts/stack.sh (make dev / make be-dev).
SPRING_PROFILES_ACTIVE=dev
SERVER_PORT=8080
# Database: its own database, separate from production's.
DB_HOST=localhost
POSTGRES_PORT=5432
POSTGRES_DB=oakebase_web_fe2
POSTGRES_USER=$pg_user
POSTGRES_PASSWORD=$pg_pass
# Security
JWT_PRIVATE_KEY='$dev_key'
JWT_ACCESS_TTL=PT15M
JWT_REFRESH_TTL=P30D
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_PASSWORD=$dev_admin_pw
# Browser origins allowed to call the API (the dev web app).
CORS_ORIGINS=http://localhost:3001
EOF
  write_if_missing "$ENV_DIR/backend.prod.env" <<EOF
# Backend — PRODUCTION profile. Loaded by scripts/stack.sh (make prod / make be-prod).
# The prod profile has no defaults: a missing value stops the boot.
SPRING_PROFILES_ACTIVE=prod
SERVER_PORT=8081
# Database: a separate database and role from development's. POSTGRES_* feed 'make db-create ENV=prod';
# DB_* are what the prod profile reads. Point DB_URL at another server and nothing else changes.
POSTGRES_HOST=localhost
POSTGRES_PORT=5432
POSTGRES_DB=oakebase_prod
POSTGRES_USER=oakebase_prod
POSTGRES_PASSWORD=$prod_db_pw
DB_URL=jdbc:postgresql://localhost:5432/oakebase_prod
DB_USERNAME=oakebase_prod
DB_PASSWORD=$prod_db_pw
DB_POOL_SIZE=20
# Security
JWT_PRIVATE_KEY='$prod_key'
JWT_ACCESS_TTL=PT15M
JWT_REFRESH_TTL=P30D
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_PASSWORD=$prod_admin_pw
CORS_ORIGINS=http://localhost:3002
EOF
  write_if_missing "$ENV_DIR/web.dev.env" <<EOF
# Web — DEVELOPMENT (next dev). Loaded by scripts/stack.sh.
# Where the dev backend runs (server-side only; the browser goes through the web app's proxy).
OAKEBASE_API_URL=http://localhost:8080
# 3000 is left free for other projects.
WEB_PORT=3001
EOF
  write_if_missing "$ENV_DIR/web.prod.env" <<EOF
# Web — PRODUCTION (next build + next start). Loaded by scripts/stack.sh.
OAKEBASE_API_URL=http://localhost:8081
WEB_PORT=3002
# enforce (default) or report-only for the Content-Security-Policy.
CSP_MODE=enforce
# 1 (default): pass the proxy's X-Forwarded-For on as the caller's address. 0: this app is exposed with no proxy in front.
TRUST_PROXY=0
EOF
  echo
  echo "These are the real files — edit them freely. Next: make dev   or   make db-create ENV=prod && make prod"
}

compose_psql() { # superuser of the local docker postgres, from the root .env
  local u p; u="$(grep -E '^POSTGRES_USER=' "$ROOT/.env" | cut -d= -f2)"; u="${u:-oakebase}"
  (dc exec -T postgres psql -v ON_ERROR_STOP=1 -U "$u" -d postgres "$@")
}

db_create() {
  need_env "${1:-}"; local f; f="$(file_of backend "$1")"; load "$f"
  local db="$POSTGRES_DB" user="${DB_USERNAME:-$POSTGRES_USER}" pass="${DB_PASSWORD:-$POSTGRES_PASSWORD}"
  (dc up -d --wait postgres >/dev/null)
  until compose_psql -c "select 1" >/dev/null 2>&1; do sleep 1; done
  echo "creating database '$db' (owner '$user') in the local postgres …"
  compose_psql <<SQL
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$user') THEN CREATE ROLE "$user" LOGIN PASSWORD '$pass'; END IF;
END \$\$;
SELECT 'CREATE DATABASE "$db" OWNER "$user"' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '$db')\gexec
ALTER DATABASE "$db" OWNER TO "$user";
\connect "$db"
-- Postgres 15+ no longer lets a plain role create objects in public (Flyway keeps its history table there).
ALTER SCHEMA public OWNER TO "$user";
SQL
  echo "done"
}

start_be() {
  local e="$1" f; f="$(file_of backend "$e")"
  local pidf="$RUN_DIR/be-$e.pid"
  pid_alive "$pidf" && { echo "backend ($e) already running, pid $(cat "$pidf")"; return; }
  # (re)build when there is no jar, or any backend source is newer than it
  if [ ! -f "$JAR_SRC" ] || [ -n "$(find "$ROOT/core/src" "$ROOT/core/pom.xml" -newer "$JAR_SRC" -type f -print -quit)" ]; then
    echo "building the backend jar …"; (cd "$ROOT" && ./core/mvnw -q -f core/pom.xml package -DskipTests)
  fi
  mkdir -p "$RUN_DIR"; cp "$JAR_SRC" "$RUN_DIR/oakebase-$e.jar"   # a copy, so a rebuild never changes a running backend
  load "$f"
  (cd "$ROOT" && nohup java -jar "$RUN_DIR/oakebase-$e.jar" > "$RUN_DIR/be-$e.log" 2>&1 & echo $! > "$pidf")
  echo "backend ($e) starting on :$SERVER_PORT (log: .run/be-$e.log)"
  local i; for i in $(seq 1 90); do
    curl -fs "http://localhost:$SERVER_PORT/actuator/health" 2>/dev/null | grep -q UP && { echo "backend ($e) is UP"; return; }
    pid_alive "$pidf" || { tail -20 "$RUN_DIR/be-$e.log"; die "backend ($e) stopped during start"; }
    sleep 2
  done
  echo "backend ($e) is still starting — check .run/be-$e.log"
}

start_fe() {
  local e="$1" f; f="$(file_of web "$e")"
  local pidf="$RUN_DIR/fe-$e.pid"
  pid_alive "$pidf" && { echo "web ($e) already running, pid $(cat "$pidf")"; return; }
  mkdir -p "$RUN_DIR"; load "$f"
  cd "$ROOT/web"
  if [ "$e" = prod ]; then
    echo "building the web app (production) …"
    NODE_ENV=production pnpm build > "$RUN_DIR/fe-build.log" 2>&1 || { tail -30 "$RUN_DIR/fe-build.log"; die "web build failed"; }
    nohup pnpm exec next start -p "$WEB_PORT" > "$RUN_DIR/fe-$e.log" 2>&1 & echo $! > "$pidf"
  else
    nohup pnpm exec next dev -p "$WEB_PORT" > "$RUN_DIR/fe-$e.log" 2>&1 & echo $! > "$pidf"
  fi
  echo "web ($e) starting on http://localhost:$WEB_PORT (log: .run/fe-$e.log)"
  local i; for i in $(seq 1 60); do
    curl -s -o /dev/null "http://localhost:$WEB_PORT/login" && { echo "web ($e) is UP"; return; }
    pid_alive "$pidf" || { tail -20 "$RUN_DIR/fe-$e.log"; die "web ($e) stopped during start"; }
    sleep 2
  done
}

stop_one() { # stop_one <pidfile> <label> <port>
  local pidf="$1" label="$2" port="$3"
  if pid_alive "$pidf"; then kill "$(cat "$pidf")" 2>/dev/null || true; fi
  rm -f "$pidf"
  # next/pnpm leave a child that owns the port; stop whatever listens there that we started
  local pid; pid="$(ss -ltnp 2>/dev/null | grep ":$port " | grep -o 'pid=[0-9]*' | head -1 | cut -d= -f2 || true)"
  [ -n "$pid" ] && kill "$pid" 2>/dev/null || true
  echo "stopped $label"
}

stop() {
  local e="$1" part="${2:-all}"
  if [ "$part" != fe ]; then load "$(file_of backend "$e")"; stop_one "$RUN_DIR/be-$e.pid" "backend ($e)" "$SERVER_PORT"; fi
  if [ "$part" != be ]; then load "$(file_of web "$e")"; stop_one "$RUN_DIR/fe-$e.pid" "web ($e)" "$WEB_PORT"; fi
}

status() {
  local e f
  for e in dev prod; do
    [ -f "$ENV_DIR/backend.$e.env" ] || { echo "$e: not set up (make env-init)"; continue; }
    ( load "$ENV_DIR/backend.$e.env"; be="stopped"; curl -fs "http://localhost:$SERVER_PORT/actuator/health" 2>/dev/null | grep -q UP && be="UP"
      echo "$e backend  :$SERVER_PORT  $be   db=$POSTGRES_DB" )
    ( load "$ENV_DIR/web.$e.env"; fe="stopped"; curl -s -o /dev/null "http://localhost:$WEB_PORT/login" && fe="UP"
      echo "$e web      :$WEB_PORT  $fe   -> $OAKEBASE_API_URL" )
  done
}

psql_env() { need_env "${1:-}"; load "$(file_of backend "$1")"; shift
  (export PGPASSWORD="${DB_PASSWORD:-$POSTGRES_PASSWORD}"; dc exec $([ -t 0 ] || echo -T) -e PGPASSWORD postgres psql -U "${DB_USERNAME:-$POSTGRES_USER}" -d "$POSTGRES_DB" "$@"); }

db_backup() { need_env "${1:-}"; load "$(file_of backend "$1")"; mkdir -p "$ROOT/backups"
  local out="$ROOT/backups/$1-$POSTGRES_DB-$(date +%Y%m%d-%H%M%S).sql.gz"
  (export PGPASSWORD="${DB_PASSWORD:-$POSTGRES_PASSWORD}"; dc exec -T -e PGPASSWORD postgres pg_dump -U "${DB_USERNAME:-$POSTGRES_USER}" "$POSTGRES_DB") | gzip > "$out"
  echo "backup written: ${out#$ROOT/}"; }

db_restore() { need_env "${1:-}"; local file="${2:-}"; [ -f "$file" ] || die "usage: scripts/stack.sh db-restore <env> <file.sql.gz>"
  load "$(file_of backend "$1")"
  echo "this REPLACES the contents of '$POSTGRES_DB' ($1)."; printf "type 'yes' to continue: "; read -r a; [ "$a" = yes ] || die "cancelled"
  gunzip -c "$file" | (export PGPASSWORD="${DB_PASSWORD:-$POSTGRES_PASSWORD}"; dc exec -T -e PGPASSWORD postgres psql -v ON_ERROR_STOP=1 -U "${DB_USERNAME:-$POSTGRES_USER}" -d "$POSTGRES_DB"); echo restored; }

db_drop() { need_env "${1:-}"; load "$(file_of backend "$1")"
  echo "this DELETES database '$POSTGRES_DB' ($1) and everything in it."; printf "type the database name to continue: "; read -r a; [ "$a" = "$POSTGRES_DB" ] || die "cancelled"
  compose_psql -c "DROP DATABASE IF EXISTS \"$POSTGRES_DB\" WITH (FORCE)"; echo dropped; }

cmd="${1:-}"; shift || true
case "$cmd" in
  init)      init ;;
  db-create) db_create "${1:-}" ;;
  start)     need_env "${1:-}"; part="${2:-all}"
             [ "$part" = fe ] || start_be "$1"; [ "$part" = be ] || start_fe "$1" ;;
  stop)      need_env "${1:-}"; stop "$1" "${2:-all}" ;;
  status)    status ;;
  psql)      psql_env "$@" ;;
  db-backup) db_backup "${1:-}" ;;
  db-restore) db_restore "${1:-}" "${2:-}" ;;
  db-drop)   db_drop "${1:-}" ;;
  logs)      need_env "${1:-}"; exec tail -n 100 -f "$RUN_DIR/${2:-be}-$1.log" ;;
  *)         sed -n '2,16p' "${BASH_SOURCE[0]}"; exit 1 ;;
esac
