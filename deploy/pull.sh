#!/usr/bin/env bash
# Fetch a release from the registry, VERIFY it, pull it, and leave it ready for release.sh. FAILS CLOSED: an image that was not built
# by this repository's release workflow, from the commit it claims, on main, is never pulled and never started.
#
#   deploy/pull.sh <commit>          by hand: finds the digests of the images tagged sha-<commit>
#   CORE_IMAGE=<repo>-core@sha256:... WEB_IMAGE=<repo>-web@sha256:... COMMIT=<commit> deploy/pull.sh      (the pipeline passes exact digests)
#
# What "verified" means: `gh attestation verify` checks the Sigstore-signed build attestation stored beside the image in the
# registry: the signer is .github/workflows/release.yml of ATTEST_REPO, the source ref is main, the source commit is <commit>, and
# the attestation is about exactly this digest. Nothing is trusted because of its tag.
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
LOG_TAG=pull

export PATH="$HOME/.local/bin:$PATH"
command -v gh >/dev/null || { echo "gh is missing: run deploy/install-tools.sh" >&2; exit 1; }
command -v docker >/dev/null || { echo "docker is missing" >&2; exit 1; }

commit="${COMMIT:-${1:-}}"
[[ "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "usage: deploy/pull.sh <full 40-character commit sha>" >&2; exit 2; }
core_repo="$REGISTRY_PREFIX-core"; web_repo="$REGISTRY_PREFIX-web"
registry="${REGISTRY_PREFIX%%/*}"

# A private Docker config for this run: the shared machine's own ~/.docker is never read or written, and the credential is gone
# when the script ends.
DOCKER_CONFIG="$(mktemp -d)"; export DOCKER_CONFIG
trap 'rm -rf "$DOCKER_CONFIG"' EXIT
if [ "${REGISTRY_LOGIN:-1}" = 1 ]; then
  token="${GH_TOKEN:-${GITHUB_TOKEN:-$(gh auth token 2>/dev/null || true)}}"
  [ -n "$token" ] || { echo "no GitHub token: set GH_TOKEN, or run 'gh auth login'" >&2; exit 1; }
  printf '%s' "$token" | docker login "$registry" -u "${GITHUB_ACTOR:-token}" --password-stdin >/dev/null
  export GH_TOKEN="$token"
fi

digest_of() { docker buildx imagetools inspect "$1:sha-$commit" --format '{{.Manifest.Digest}}'; }
CORE_IMAGE="${CORE_IMAGE:-$core_repo@$(digest_of "$core_repo")}"
WEB_IMAGE="${WEB_IMAGE:-$web_repo@$(digest_of "$web_repo")}"

# Only digests of OUR repositories, in the exact form <repo>@sha256:<64 hex>.
case "$CORE_IMAGE" in "$core_repo"@sha256:*) ;; *) echo "CORE_IMAGE is not an image of $core_repo by digest: $CORE_IMAGE" >&2; exit 1 ;; esac
case "$WEB_IMAGE" in "$web_repo"@sha256:*) ;; *) echo "WEB_IMAGE is not an image of $web_repo by digest: $WEB_IMAGE" >&2; exit 1 ;; esac
[[ "${CORE_IMAGE#*@sha256:}" =~ ^[0-9a-f]{64}$ && "${WEB_IMAGE#*@sha256:}" =~ ^[0-9a-f]{64}$ ]] || { echo "an image reference has a malformed digest" >&2; exit 1; }

for ref in "$CORE_IMAGE" "$WEB_IMAGE"; do
  log "verifying $ref"
  gh attestation verify "oci://$ref" --repo "$ATTEST_REPO" \
    --signer-workflow "$ATTEST_REPO/.github/workflows/release.yml" \
    --source-ref refs/heads/main --source-digest "$commit" --bundle-from-oci >/dev/null \
    || { echo "VERIFICATION FAILED for $ref: not built by $ATTEST_REPO's release workflow from $commit on main - refusing" >&2; exit 1; }
done

for ref in "$CORE_IMAGE" "$WEB_IMAGE"; do
  log "pulling $ref"
  docker pull --quiet "$ref" >/dev/null
done

mkdir -p "$RELEASE_DIR"
umask 077
printf 'COMMIT=%s\nCORE_IMAGE=%s\nWEB_IMAGE=%s\n' "$commit" "$CORE_IMAGE" "$WEB_IMAGE" > "$RELEASE_DIR/candidate.env"
log "verified and pulled $commit; next: deploy/release.sh"
