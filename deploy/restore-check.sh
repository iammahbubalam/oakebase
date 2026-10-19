#!/usr/bin/env bash
# Prove a backup restores: load a dump into a throwaway database next to the real one, check the books, drop it.
# Never touches the live database.
#
#   deploy/restore-check.sh                       # the newest dump in deploy/backups/
#   deploy/restore-check.sh ~/oakebase/backups/oakebase-20261017-023000.sql.gz
#
# To restore for real (disaster): stop the app, create an empty database, load the dump into it, point DB at it — README, "Restore".
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"   # ENV_DIR, BACKUP_DIR (<repo>/backups), dc()

file="${1:-$(ls -1t "$BACKUP_DIR"/oakebase-*.sql.gz 2>/dev/null | head -1)}"
[ -n "$file" ] && [ -f "$file" ] || { echo "no dump to check (run deploy/backup.sh first)" >&2; exit 1; }
scratch="restore_check_$(date -u +%s)"

root_user="$(envval postgres POSTGRES_ROOT_USER)"; root_user="${root_user:-postgres}"
app_user="$(envval backend POSTGRES_USER)"
# The root creates the scratch database; the dump is loaded AS THE APPLICATION'S ROLE - exactly as a real restore must be, so that
# what is restored is owned by the role the application and its migrations run as (and so this proves that role can restore it).
root_psql() { dc exec -T db psql -v ON_ERROR_STOP=1 -U "$root_user" "$@"; }
app_psql() { dc exec -T db psql -v ON_ERROR_STOP=1 -U "$app_user" "$@"; }
cleanup() { root_psql -d postgres -c "DROP DATABASE IF EXISTS $scratch WITH (FORCE)" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "checking $file"
gzip -t "$file"
root_psql -d postgres -c "CREATE DATABASE $scratch OWNER \"$app_user\"" >/dev/null
gzip -dc "$file" | app_psql -q -d "$scratch" >/dev/null

# The books must balance (debits = credits over the whole ledger) and the ledgers must be there.
read -r debits credits < <(app_psql -d "$scratch" -At -F ' ' -c 'SELECT coalesce(sum(debit),0), coalesce(sum(credit),0) FROM accounting.journal_line' | tr -d '\r')
entries="$(app_psql -d "$scratch" -At -c 'SELECT count(*) FROM accounting.journal_entry' | tr -d '\r')"
movements="$(app_psql -d "$scratch" -At -c 'SELECT count(*) FROM inventory.stock_movement' | tr -d '\r')"
accounts="$(app_psql -d "$scratch" -At -c 'SELECT count(*) FROM identity.account' | tr -d '\r')"
echo "restored: $entries journal entries, $movements stock movements, $accounts accounts; debits $debits, credits $credits"

if [ "$debits" != "$credits" ]; then
  echo "RESTORE CHECK FAILED: the restored books do not balance" >&2
  exit 1
fi
echo "restore check passed"
