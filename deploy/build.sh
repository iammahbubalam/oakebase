#!/usr/bin/env bash
# Build the backend and web images from THIS checkout, tagged with the checked-out commit (oakebase-core:<sha>, oakebase-web:<sha>).
# The release workflow runs it as its "Build" step; by hand: `deploy/build.sh`. The tests are not run here: the gates already
# ran them on this commit, and the images are proved next (deploy/ci-boot-check.sh).
set -euo pipefail
# shellcheck source=lib.sh
. "$(dirname "${BASH_SOURCE[0]}")/lib.sh"
export TAG="${TAG:-$(git -C "$REPO_DIR" rev-parse HEAD)}"
LOG_TAG=build log "building oakebase-core:$TAG and oakebase-web:$TAG"
# --pull: take the current security patches of the base images; the layer cache still makes an unchanged part instant.
dc build --pull backend web
LOG_TAG=build log "built $TAG"
