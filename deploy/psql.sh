#!/usr/bin/env bash
# A psql shell in the PRODUCTION database, over the container (the database publishes no port).
#
#   deploy/psql.sh            as the application's role   (what the application sees; the usual choice)
#   deploy/psql.sh root       as the database root         (create/drop databases, inspect roles; sparingly)
#   deploy/psql.sh app -c 'select count(*) from accounting.journal_entry'     (extra arguments go to psql)
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
who="${1:-app}"; [ $# -gt 0 ] && shift
case "$who" in
  app)  user="$(envval backend POSTGRES_USER)"; db="$(envval backend POSTGRES_DB)" ;;
  root) user="$(envval postgres POSTGRES_ROOT_USER)"; user="${user:-postgres}"; db="postgres" ;;
  *) echo "usage: deploy/psql.sh [app|root] [psql arguments]" >&2; exit 2 ;;
esac
exec docker compose -f "$DEPLOY_DIR/docker-compose.yml" \
  --env-file "$ENV_DIR/backend.prod.env" --env-file "$ENV_DIR/web.prod.env" \
  --env-file "$ENV_DIR/postgres.prod.env" --env-file "$ENV_DIR/tunnel.prod.env" \
  exec db psql -U "$user" -d "$db" "$@"
