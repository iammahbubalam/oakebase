#!/usr/bin/env bash
# A release BY HAND, the same three stages the release workflow shows as separate steps:
#   build the images -> prove them in a throw-away stack -> release (back up, start, smoke test, roll back on failure)
#
#   cd ~/oakebase && git pull && deploy/deploy.sh        (or: make release)
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
export TAG="${TAG:-$(git rev-parse HEAD)}"
./build.sh
BOOT_NO_BUILD=1 ./ci-boot-check.sh
./release.sh
