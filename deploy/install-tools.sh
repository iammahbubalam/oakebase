#!/usr/bin/env bash
# Install the one tool the production machine needs beyond Docker, for THIS user, without sudo: cosign, which verifies that an image was
# signed by this repository's release workflow (deploy/pull.sh). The version and the SHA-256 of each download are pinned here (taken
# from the release's published checksums), so a changed or tampered download is refused. Idempotent: it does nothing when the pinned
# version is already installed.
#
#   deploy/install-tools.sh            installs into ~/.local/bin   (BIN_DIR to change)
set -euo pipefail

COSIGN_VERSION="3.1.3"
COSIGN_SHA256_AMD64="4629c757b7618056f8ddd7e2625ae9fdd94c0372a65049520bc7d9df9efc7f71"
COSIGN_SHA256_ARM64="c5d324e091826b0d7a78eb16fef316450b4eb9aaec045611c08ba06f5e73220a"
BIN_DIR="${BIN_DIR:-$HOME/.local/bin}"

case "$(uname -m)" in
  x86_64)        arch=amd64; sha="$COSIGN_SHA256_AMD64" ;;
  aarch64|arm64) arch=arm64; sha="$COSIGN_SHA256_ARM64" ;;
  *) echo "unsupported architecture $(uname -m)" >&2; exit 1 ;;
esac

if [ -x "$BIN_DIR/cosign" ] && [ "$("$BIN_DIR/cosign" version 2>/dev/null | awk '/GitVersion/{print $2}')" = "v$COSIGN_VERSION" ]; then
  echo "cosign v$COSIGN_VERSION already installed in $BIN_DIR"
  exit 0
fi

work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
curl -fsSL --retry 5 --retry-delay 4 --retry-all-errors -o "$work/cosign" "https://github.com/sigstore/cosign/releases/download/v${COSIGN_VERSION}/cosign-linux-${arch}"
echo "$sha  $work/cosign" | sha256sum -c - >/dev/null || { echo "checksum mismatch for cosign-linux-$arch - refusing to install" >&2; exit 1; }
mkdir -p "$BIN_DIR"
install -m 0755 "$work/cosign" "$BIN_DIR/cosign"
echo "installed cosign v$COSIGN_VERSION in $BIN_DIR (make sure $BIN_DIR is on PATH)"
