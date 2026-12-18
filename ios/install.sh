#!/usr/bin/env bash
# Install the latest ImgSim build on your iPhone over USB, signed with your (free) Apple ID.
#
#   1. Plug in the iPhone, unlock it, tap "Trust This Computer".
#   2. ./ios/install.sh            (first time: asks for your Apple ID, password and 2FA code)
#   3. On the iPhone, first time only:
#        Settings > Privacy & Security > Developer Mode > On (restarts the phone)
#        Settings > General > VPN & Device Management > your Apple ID > Trust
#
# Free Apple IDs: the app stops opening after 7 days. Run this again to refresh it (your
# embeddings are kept). Everything (tool, login, downloads) stays inside this project folder.
set -euo pipefail

DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$DIR"

PLUME_VERSION="v2.7.3"
TOOLS="$DIR/.cache/tools"
PLUME="$TOOLS/plumesign-linux-x86_64"
PLUME_HOME="$DIR/.cache/plume"
mkdir -p "$TOOLS" "$PLUME_HOME/config" "$PLUME_HOME/data" "$PLUME_HOME/cache" "$DIR/.cache/tmp"

# Run plumesign with its config/login stored inside the project (not in ~/.config).
# Only for plumesign: gh must keep using your normal config, where your GitHub login is.
plume() {
  XDG_CONFIG_HOME="$PLUME_HOME/config" XDG_DATA_HOME="$PLUME_HOME/data" \
  XDG_CACHE_HOME="$PLUME_HOME/cache" TMPDIR="$DIR/.cache/tmp" "$PLUME" "$@"
}

# 1. Signing/installing tool (Impactor CLI)
if [ ! -x "$PLUME" ]; then
  echo "Downloading plumesign $PLUME_VERSION ..."
  gh release download "$PLUME_VERSION" -R claration/impactor -p plumesign-linux-x86_64 -D "$TOOLS" --clobber
  chmod +x "$PLUME"
fi

# 2. Latest successful build from GitHub Actions
if [ "${1:-}" = "--ipa" ] && [ -n "${2:-}" ]; then
  IPA="$2"
else
  RUN=$(gh run list --workflow ios.yml --branch main --status success --limit 1 --json databaseId -q '.[0].databaseId')
  if [ -z "$RUN" ]; then
    echo "No successful iOS build yet. Check: gh run list --workflow ios.yml"
    exit 1
  fi
  echo "Downloading build from run $RUN ..."
  REPO=$(gh repo view --json nameWithOwner -q .nameWithOwner)
  ART=$(gh api "repos/$REPO/actions/runs/$RUN/artifacts" -q '.artifacts[] | select(.name=="ImgSim-ipa") | .id')
  mkdir -p ios/build
  # Download the artifact archive ourselves (gh run download chokes when re-run over old files)
  gh api "repos/$REPO/actions/artifacts/$ART/zip" > ios/build/artifact.zip
  IPA="ios/build/ImgSim.ipa"
  rm -f "$IPA"
  unzip -p ios/build/artifact.zip ImgSim.ipa > "$IPA"
  rm -f ios/build/artifact.zip
fi

# 3. iPhone connected?
if ! idevice_id -l 2>/dev/null | grep -q .; then
  echo "No iPhone found. Plug it in with a cable, unlock it and tap 'Trust This Computer'."
  echo "(If it still isn't found: sudo systemctl restart usbmuxd, then replug.)"
  exit 1
fi

# 4. Apple ID login (once; stored in .cache/plume)
if plume account list 2>&1 | grep -q "No accounts found"; then
  read -rp "Apple ID email: " APPLE_ID
  plume account login -u "$APPLE_ID"
fi

# 5. Sign with your Apple ID, register this iPhone, install
plume sign -p "$IPA" --apple-id --register-and-install

echo
echo "Installed. First time: enable Developer Mode and trust your Apple ID on the iPhone (see top of this script)."
echo "Live logs from the app: idevicesyslog -p ImgSim"
