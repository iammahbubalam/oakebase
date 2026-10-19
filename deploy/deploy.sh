#!/usr/bin/env bash
# A release BY HAND, the same stages the release workflow shows as separate steps:
#   verify + pull the images of a commit  ->  prove them in a throw-away stack  ->  release (back up, start, smoke test, roll back on failure)
#
#   cd ~/oakebase && git pull && deploy/deploy.sh <full commit sha>        (or: make release COMMIT=<sha>)
#
# The commit's images must exist in the registry (the pipeline pushed them when that commit passed its gates). A past commit works
# too: that is how you go back to an older release. SKIP_PROVE=1 skips the boot check (emergencies only).
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
# shellcheck source=lib.sh
. ./lib.sh
commit="${1:-${COMMIT:-}}"
[ -n "$commit" ] || { echo "usage: deploy/deploy.sh <full commit sha>" >&2; exit 2; }
./pull.sh "$commit"
if [ "${SKIP_PROVE:-}" != 1 ]; then
  BOOT_NO_BUILD=1 CORE_IMAGE="$(release_value candidate CORE_IMAGE)" WEB_IMAGE="$(release_value candidate WEB_IMAGE)" ./ci-boot-check.sh
fi
./release.sh
