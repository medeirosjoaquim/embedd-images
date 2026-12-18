#!/usr/bin/env bash
# Install the latest ImgSim build on your iPhone over USB, signed with your free Apple ID.
#
#   1. Plug in the iPhone, unlock it, tap "Trust This Computer".
#   2. ./ios/install.sh   -> downloads the latest build, then opens iloader
#      ./ios/install.sh --kmp   -> the Kotlin Multiplatform build instead (same app id and
#                                  data: it replaces the Swift app and keeps your embeddings)
#   3. In iloader: sign in with your Apple ID, then "Import IPA" and pick the file it prints.
#   4. On the iPhone, first time only:
#        Settings > Privacy & Security > Developer Mode > On (restarts the phone)
#        Settings > General > VPN & Device Management > your Apple ID > Trust
#
# Free Apple IDs: the app stops opening after 7 days; run this again to refresh it
# (your embeddings are kept). iloader's files stay in .cache/iloader inside this project.
set -euo pipefail

DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$DIR"

ILOADER_VERSION="v2.4.5"
TOOLS="$DIR/.cache/tools"
ILOADER="$TOOLS/iloader/AppRun"
ILOADER_HOME="$DIR/.cache/iloader"
mkdir -p "$TOOLS" "$ILOADER_HOME"/{config,data,cache} "$DIR/.cache/tmp"

# 1. iloader (official GitHub release, unpacked so it needs no FUSE and nothing in /tmp)
if [ ! -x "$ILOADER" ]; then
  echo "Downloading iloader $ILOADER_VERSION ..."
  (cd "$TOOLS" && gh release download "$ILOADER_VERSION" -R nab138/iloader -p iloader-linux-amd64.AppImage --clobber \
    && chmod +x iloader-linux-amd64.AppImage && rm -rf iloader squashfs-root \
    && ./iloader-linux-amd64.AppImage --appimage-extract >/dev/null && mv squashfs-root iloader \
    && rm iloader-linux-amd64.AppImage)
fi

# 2. Latest successful build from GitHub Actions
WORKFLOW=ios.yml
ARTIFACT=ImgSim-ipa
if [ "${1:-}" = "--kmp" ]; then
  WORKFLOW=mobile.yml
  ARTIFACT=ImgSim-KMP-ipa
  shift
fi
IPA="$DIR/ios/build/ImgSim.ipa"
if [ "${1:-}" = "--ipa" ] && [ -n "${2:-}" ]; then
  IPA="$(realpath "$2")"
else
  RUN=$(gh run list --workflow "$WORKFLOW" --branch main --status success --limit 1 --json databaseId -q '.[0].databaseId')
  if [ -z "$RUN" ]; then
    echo "No successful iOS build yet. Check: gh run list --workflow $WORKFLOW"
    exit 1
  fi
  echo "Downloading build from run $RUN ..."
  REPO=$(gh repo view --json nameWithOwner -q .nameWithOwner)
  ART=$(gh api "repos/$REPO/actions/runs/$RUN/artifacts" -q ".artifacts[] | select(.name==\"$ARTIFACT\") | .id")
  mkdir -p ios/build
  gh api "repos/$REPO/actions/artifacts/$ART/zip" > ios/build/artifact.zip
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

cat <<EOF

iPhone found. Opening iloader...
  1. Sign in with your Apple ID (password and 2FA go to Apple).
     If sign-in fails, open Settings in iloader and try another anisette server.
  2. Choose "Import IPA" and select:
       $IPA
  3. First time, on the iPhone: enable Developer Mode, and trust your Apple ID under
     Settings > General > VPN & Device Management.

Live logs from the app afterwards: idevicesyslog -p ImgSim
EOF

XDG_CONFIG_HOME="$ILOADER_HOME/config" XDG_DATA_HOME="$ILOADER_HOME/data" \
XDG_CACHE_HOME="$ILOADER_HOME/cache" TMPDIR="$DIR/.cache/tmp" \
  nohup "$ILOADER" >"$ILOADER_HOME/iloader.log" 2>&1 &
