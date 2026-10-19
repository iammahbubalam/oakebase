#!/usr/bin/env bash
# Prove a backup restores: load a dump into a throwaway database next to the real one, check the books, drop it.
# Never touches the live database.
#
#   deploy/restore-check.sh                       # the newest dump in deploy/backups/
#   deploy/restore-check.sh backups/oakebase-20261017-023000.sql.gz
#
# To restore for real (disaster): stop the app, create an empty database, load the dump into it, point DB at it — README, "Restore".
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

ENV_FILE="${ENV_FILE:-.env}"
BACKUP_DIR="${BACKUP_DIR:-backups}"
dc() { docker compose -f docker-compose.yml --env-file "$ENV_FILE" "$@"; }

file="${1:-$(ls -1t "$BACKUP_DIR"/oakebase-*.sql.gz 2>/dev/null | head -1)}"
[ -n "$file" ] && [ -f "$file" ] || { echo "no dump to check (run deploy/backup.sh first)" >&2; exit 1; }
scratch="restore_check_$(date -u +%s)"

psql_in_db() { dc exec -T db sh -c "psql -v ON_ERROR_STOP=1 -U \"\$POSTGRES_USER\" $*"; }
cleanup() { psql_in_db "-d postgres -c 'DROP DATABASE IF EXISTS $scratch WITH (FORCE)'" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "checking $file"
gzip -t "$file"
psql_in_db "-d postgres -c 'CREATE DATABASE $scratch'" >/dev/null
gzip -dc "$file" | dc exec -T db sh -c "psql -q -v ON_ERROR_STOP=1 -U \"\$POSTGRES_USER\" -d $scratch" >/dev/null

# The books must balance (debits = credits over the whole ledger) and the ledgers must be there.
read -r debits credits < <(psql_in_db "-d $scratch -At -F ' ' -c 'SELECT coalesce(sum(debit),0), coalesce(sum(credit),0) FROM accounting.journal_line'" | tr -d '\r')
entries="$(psql_in_db "-d $scratch -At -c 'SELECT count(*) FROM accounting.journal_entry'" | tr -d '\r')"
movements="$(psql_in_db "-d $scratch -At -c 'SELECT count(*) FROM inventory.stock_movement'" | tr -d '\r')"
accounts="$(psql_in_db "-d $scratch -At -c 'SELECT count(*) FROM identity.account'" | tr -d '\r')"
echo "restored: $entries journal entries, $movements stock movements, $accounts accounts; debits $debits, credits $credits"

if [ "$debits" != "$credits" ]; then
  echo "RESTORE CHECK FAILED: the restored books do not balance" >&2
  exit 1
fi
echo "restore check passed"
