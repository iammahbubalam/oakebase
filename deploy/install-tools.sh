#!/usr/bin/env bash
# Install the one tool the production machine needs beyond Docker, for THIS user, without sudo: the GitHub CLI, which verifies that
# an image was built by this repository's release workflow (deploy/pull.sh). The version and the SHA-256 of each download are pinned
# here, so a changed or tampered download is refused. Idempotent: it does nothing when the pinned version is already installed.
#
#   deploy/install-tools.sh            installs into ~/.local/bin   (BIN_DIR to change)
set -euo pipefail

GH_VERSION="2.102.0"
GH_SHA256_AMD64="bb766f710eef8ede859c18578c72c327597cd4c8a85b06001b1f3843c6019386"
GH_SHA256_ARM64="7862c86c72f43df3a2d93ddde6f473285b4e2af61b494849846827e513ef6484"
BIN_DIR="${BIN_DIR:-$HOME/.local/bin}"

case "$(uname -m)" in
  x86_64)        arch=amd64; sha="$GH_SHA256_AMD64" ;;
  aarch64|arm64) arch=arm64; sha="$GH_SHA256_ARM64" ;;
  *) echo "unsupported architecture $(uname -m)" >&2; exit 1 ;;
esac

if [ -x "$BIN_DIR/gh" ] && [ "$("$BIN_DIR/gh" --version | awk 'NR==1{print $3}')" = "$GH_VERSION" ]; then
  echo "gh $GH_VERSION already installed in $BIN_DIR"
  exit 0
fi

work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
file="gh_${GH_VERSION}_linux_${arch}.tar.gz"
curl -fsSL -o "$work/$file" "https://github.com/cli/cli/releases/download/v${GH_VERSION}/$file"
echo "$sha  $work/$file" | sha256sum -c - >/dev/null || { echo "checksum mismatch for $file - refusing to install" >&2; exit 1; }
tar -xzf "$work/$file" -C "$work"
mkdir -p "$BIN_DIR"
install -m 0755 "$work/gh_${GH_VERSION}_linux_${arch}/bin/gh" "$BIN_DIR/gh"
echo "installed gh $GH_VERSION in $BIN_DIR (make sure $BIN_DIR is on PATH)"
