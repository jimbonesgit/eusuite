#!/usr/bin/env bash
# Fetches Thunderbird for Android's source (Apache-2.0) BESIDE this repo —
# never into it — for eumail's layer to be laid over (eumail/CLAUDE.md).
#
#   fetch.sh                  the newest release tag (THUNDERBIRD_<n>_<m>)
#   fetch.sh THUNDERBIRD_x_y  that release
#
# Where: ../eumail-thunderbird/src (override with EUMAIL_THUNDERBIRD=<dir>).
# Rerun to move to another release: it fetches tags and checks the new one
# out (apply.py then resets and re-lays the layer).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
TB="${EUMAIL_THUNDERBIRD:-$(cd "$REPO/.." && pwd)/eumail-thunderbird}"
SRC="$TB/src"
URL="https://github.com/thunderbird/thunderbird-android.git"
mkdir -p "$TB"
if [ ! -d "$SRC/.git" ]; then
  git clone --filter=blob:none --no-checkout "$URL" "$SRC"
fi
git -C "$SRC" fetch --tags --force origin
TAG="${1:-$(git -C "$SRC" tag -l 'THUNDERBIRD_*' | grep -v -i -E 'beta|b[0-9]|rc' | sort -V | tail -1)}"
[ -n "$TAG" ] || { echo "no THUNDERBIRD_* release tag found" >&2; exit 1; }
git -C "$SRC" checkout --force "$TAG"
echo "Thunderbird for Android $TAG at $SRC"
echo "next: eumail/android/build.sh"
