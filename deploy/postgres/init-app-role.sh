#!/bin/bash
# Runs ONCE, when the database container starts on an empty data volume (the official image's /docker-entrypoint-initdb.d), as
# the root user, over the local socket. It creates what the application connects as - never the superuser:
#
#   a plain LOGIN role (no superuser, no createdb, no createrole) that owns its own database
#
# The same arrangement `make db-create` makes on the dev machine. Migrations (Flyway) and the application run as this role;
# the two extensions they need (pg_trgm, btree_gist) are "trusted", so a database owner may create them without being a superuser.
set -euo pipefail
: "${APP_DB:?APP_DB is not set}" "${APP_DB_USER:?APP_DB_USER is not set}" "${APP_DB_PASSWORD:?APP_DB_PASSWORD is not set}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v app_db="$APP_DB" -v app_user="$APP_DB_USER" -v app_pw="$APP_DB_PASSWORD" <<'SQL'
CREATE ROLE :"app_user" LOGIN PASSWORD :'app_pw' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE :"app_db" OWNER :"app_user";
-- Nobody else gets in by default: not even a role that is created later.
REVOKE ALL ON DATABASE :"app_db" FROM PUBLIC;
\connect :"app_db"
-- Flyway keeps its history table in public; since Postgres 15 only the owner may create there.
ALTER SCHEMA public OWNER TO :"app_user";
SQL
echo "created role '$APP_DB_USER' and database '$APP_DB' owned by it"
