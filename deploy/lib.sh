# shellcheck shell=bash
# Shared by the deploy scripts: source it, never run it.
#
# One place says where the environment lives and how docker compose is called, so every script (release, backup, restore
# check, the boot check) reads the same files the same way:
#
#   ENV_DIR   the folder with backend.prod.env, web.prod.env, postgres.prod.env and tunnel.prod.env
#             (default: <repo>/env, which is gitignored)
#   BACKUP_DIR  where database dumps go                                           (default: <repo>/backups, gitignored)
#
# postgres.prod.env is the database's ROOT (superuser); backend.prod.env names the application's own role. The env files belong to the machine they are on (they hold its secrets). On the server they are copied from the
# developer's machine with `make sync-env`; the compose file sets everything that depends on the Docker topology
# (database address, backend address, allowed origin, trusted proxy), so a file written for running the stack directly on
# the dev machine (addresses on localhost) works unchanged.

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$DEPLOY_DIR/.." && pwd)"
# Where the images live (<prefix>-core, <prefix>-web) and who must have signed them. The repository is derived from the prefix
# (ghcr.io/<owner>/<repo>); both can be overridden (a rehearsal against a local registry does).
REGISTRY_PREFIX="${REGISTRY_PREFIX:-ghcr.io/agnoslimited/oakebase}"
ATTEST_REPO="${ATTEST_REPO:-${REGISTRY_PREFIX#*/}}"
# What is running (current.env), what ran before (previous.env), and what has been pulled and verified but not started yet
# (candidate.env): COMMIT=, CORE_IMAGE=, WEB_IMAGE= - the images by DIGEST. Local state, gitignored.
RELEASE_DIR="${RELEASE_DIR:-$DEPLOY_DIR/.release}"

export ENV_DIR="${ENV_DIR:-$REPO_DIR/env}"
BACKUP_DIR="${BACKUP_DIR:-$REPO_DIR/backups}"

for _name in backend web postgres tunnel; do
  if [ ! -f "$ENV_DIR/$_name.prod.env" ]; then
    echo "missing $ENV_DIR/$_name.prod.env - copy the production env files from your dev machine with 'make sync-env' (deploy/README.md)" >&2
    return 1
  fi
done
unset _name

# The database container reads the first-start script as its own (non-root) user. A checkout made under a strict umask would leave
# it unreadable to that user, and the container would then start WITHOUT the application's role: make it readable, every time.
chmod a+rx "$DEPLOY_DIR/postgres/init-app-role.sh" 2>/dev/null || true

# docker compose for this stack; the three files are both the interpolation source and (backend, web) the containers' env.
dc() {
  docker compose -f "$DEPLOY_DIR/docker-compose.yml" \
    --env-file "$ENV_DIR/backend.prod.env" --env-file "$ENV_DIR/web.prod.env" \
    --env-file "$ENV_DIR/postgres.prod.env" --env-file "$ENV_DIR/tunnel.prod.env" "$@"
}

# release_value <current|previous|candidate> <KEY>  - from RELEASE_DIR/<name>.env, empty when the file or key is absent.
release_value() { [ -f "$RELEASE_DIR/$1.env" ] && { grep -E "^$2=" "$RELEASE_DIR/$1.env" || true; } | tail -1 | cut -d= -f2- || true; }

# envval <backend|web|postgres|tunnel> <KEY>  - the value, or empty when absent (an absent optional setting is not an error).
envval() { { grep -E "^$2=" "$ENV_DIR/$1.prod.env" || true; } | tail -1 | cut -d= -f2-; }

log() { printf '%s %s %s\n' "$(date -u +%H:%M:%S)" "${LOG_TAG:-deploy}" "$*"; }

# retry <attempts> <command...>  - run a command until it succeeds, waiting a little longer after each failure (RETRY_BASE_SECONDS, default 4:
# 4 s, 8 s, 12 s ...). Used for every call that leaves this machine for GitHub: from the production machine's network, new connections to
# ghcr.io / api.github.com are refused in bursts (measured 2026-10-19: 20-70 % of rapid connections refused, none when spaced 3 s apart), and
# one refused token request used to fail a whole release. The messages go to stderr (a command substitution must only capture the answer)
# and never include the command's arguments (they can carry a credential).
retry() {
  local attempts="$1" try=1
  shift
  until "$@"; do
    if [ "$try" -ge "$attempts" ]; then return 1; fi
    printf '%s %s attempt %s/%s failed, trying again in %ss\n' "$(date -u +%H:%M:%S)" "${LOG_TAG:-deploy}" "$try" "$attempts" "$((try * ${RETRY_BASE_SECONDS:-4}))" >&2
    sleep "$((try * ${RETRY_BASE_SECONDS:-4}))"
    try=$((try + 1))
  done
}
