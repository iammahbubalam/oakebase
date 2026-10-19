#!/usr/bin/env bash
# Back up the production database to deploy/backups/ (gzip'd SQL dump), keep the last KEEP_DAYS days, and prove the file is readable.
#
#   deploy/backup.sh                 # run by hand, or from cron (see README: nightly at 02:30)
#   KEEP_DAYS=30 deploy/backup.sh
#
# A backup nobody has restored is a hope, not a backup: run deploy/restore-check.sh regularly (the README says when).
set -euo pipefail
# A dump holds every customer, supplier and ledger row: readable by its owner only (files 600, directory 700).
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")"

ENV_FILE="${ENV_FILE:-.env}"
BACKUP_DIR="${BACKUP_DIR:-backups}"   # where dumps go (relative to deploy/, or absolute: keep it outside a throw-away checkout)
KEEP_DAYS="${KEEP_DAYS:-14}"
dc() { docker compose -f docker-compose.yml --env-file "$ENV_FILE" "$@"; }

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
stamp="$(date -u +%Y%m%d-%H%M%S)"
file="$BACKUP_DIR/oakebase-$stamp.sql.gz"

# pg_dump runs inside the database container, so the version always matches the server.
dc exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --no-privileges' | gzip -9 > "$file.partial"

# Refuse an empty or broken dump: it must decompress and contain the ledger table.
gzip -t "$file.partial"
# (grep -c reads to the end: `grep -q` would close the pipe early and, with pipefail, look like a failure.)
if ! gzip -dc "$file.partial" | grep -c "journal_entry" >/dev/null; then
  rm -f "$file.partial"
  echo "backup failed: the dump has no journal_entry table — nothing was kept" >&2
  exit 1
fi
mv "$file.partial" "$file"
echo "backup written: $file ($(du -h "$file" | cut -f1))"

# Keep KEEP_DAYS days of dumps (never touches the one just written).
find "$BACKUP_DIR" -name 'oakebase-*.sql.gz' -mtime +"$KEEP_DAYS" -print -delete | sed 's/^/removed old backup: /'
