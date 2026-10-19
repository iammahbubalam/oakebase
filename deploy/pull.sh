#!/usr/bin/env bash
# Fetch a release from the registry, VERIFY it, pull it, and leave it ready for release.sh. FAILS CLOSED: an image that was not signed
# by this repository's release workflow, for the commit it claims, on main, is never pulled and never started.
#
#   deploy/pull.sh <commit>          by hand: finds the digests of the images tagged sha-<commit>
#   CORE_IMAGE=<repo>-core@sha256:... WEB_IMAGE=<repo>-web@sha256:... COMMIT=<commit> deploy/pull.sh      (the pipeline passes exact digests)
#
# What "verified" means: `cosign verify` checks the keyless Sigstore signature stored beside the image in the registry. Its certificate
# (issued to the workflow run by GitHub's OIDC token, recorded in the public Rekor log) must name .github/workflows/release.yml of
# ATTEST_REPO on refs/heads/main, for exactly <commit>, and the signature must be over exactly this digest. Nothing is trusted
# because of its tag, and there is no signing key to steal: an image anyone else pushed cannot carry such a certificate.
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
LOG_TAG=pull

export PATH="$HOME/.local/bin:$PATH"
command -v cosign >/dev/null || { echo "cosign is missing: run deploy/install-tools.sh" >&2; exit 1; }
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
  token="${GH_TOKEN:-${GITHUB_TOKEN:-}}"
  [ -n "$token" ] || { echo "no registry token: set GH_TOKEN to a GitHub token that can read packages (the pipeline passes its own)" >&2; exit 1; }
  registry_login() { printf '%s' "$token" | docker login "$registry" -u "${GITHUB_ACTOR:-token}" --password-stdin >/dev/null 2>&1; }
  retry 5 registry_login || { echo "could not log in to $registry" >&2; exit 1; }
fi

# The digest of what a tag points at = the sha256 of the manifest bytes the registry serves (works for a single image and for an image
# index alike; `--format` templates do not). Only used when the pipeline did not pass the digests.
digest_of() {
  local raw; raw="$(retry 5 docker buildx imagetools inspect --raw "$1:sha-$commit")" || return 1
  [ -n "$raw" ] || { echo "the registry returned nothing for $1:sha-$commit" >&2; return 1; }
  printf '%s' "$raw" | sha256sum | awk '{print "sha256:" $1}'
}
CORE_IMAGE="${CORE_IMAGE:-$core_repo@$(digest_of "$core_repo")}"
WEB_IMAGE="${WEB_IMAGE:-$web_repo@$(digest_of "$web_repo")}"

# Only digests of OUR repositories, in the exact form <repo>@sha256:<64 hex>.
case "$CORE_IMAGE" in "$core_repo"@sha256:*) ;; *) echo "CORE_IMAGE is not an image of $core_repo by digest: $CORE_IMAGE" >&2; exit 1 ;; esac
case "$WEB_IMAGE" in "$web_repo"@sha256:*) ;; *) echo "WEB_IMAGE is not an image of $web_repo by digest: $WEB_IMAGE" >&2; exit 1 ;; esac
[[ "${CORE_IMAGE#*@sha256:}" =~ ^[0-9a-f]{64}$ && "${WEB_IMAGE#*@sha256:}" =~ ^[0-9a-f]{64}$ ]] || { echo "an image reference has a malformed digest" >&2; exit 1; }

for ref in "$CORE_IMAGE" "$WEB_IMAGE"; do
  log "verifying $ref"
  # (a genuine refusal is retried too - three tries, about 25 seconds - because from here a refused connection and a missing signature
  # look the same to cosign; either way the outcome is the same: nothing is pulled unless a try succeeds)
  retry 3 cosign verify "$ref" \
    --certificate-oidc-issuer https://token.actions.githubusercontent.com \
    --certificate-identity "https://github.com/$ATTEST_REPO/.github/workflows/release.yml@refs/heads/main" \
    --certificate-github-workflow-repository "$ATTEST_REPO" \
    --certificate-github-workflow-ref refs/heads/main \
    --certificate-github-workflow-sha "$commit" >/dev/null \
    || { echo "VERIFICATION FAILED for $ref: not signed by $ATTEST_REPO's release workflow for $commit on main - refusing" >&2; exit 1; }
done

for ref in "$CORE_IMAGE" "$WEB_IMAGE"; do
  log "pulling $ref"
  retry 5 docker pull --quiet "$ref" >/dev/null || { echo "could not pull $ref" >&2; exit 1; }
done

mkdir -p "$RELEASE_DIR"
umask 077
printf 'COMMIT=%s\nCORE_IMAGE=%s\nWEB_IMAGE=%s\n' "$commit" "$CORE_IMAGE" "$WEB_IMAGE" > "$RELEASE_DIR/candidate.env"
log "verified and pulled $commit; next: deploy/release.sh"
