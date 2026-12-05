#!/usr/bin/env bash
# Fetches SmartTube's source (MIT, github.com/yuliskov/SmartTube) and its two
# submodules BESIDE this repo, never into it, for eutube's layer to be laid
# over (eutube/CLAUDE.md).
#
#   fetch.sh        clone if missing, fetch new tags, list the newest
#
# Where: ../eutube-smarttube (override with EUTUBE_SMARTTUBE=<dir>).
# It does not move the pin: the commit eutube is built from is PIN in
# android/apply.py, and apply.py checks that commit out itself. To follow a
# new SmartTube release: run this, set PIN/PIN_TAG/PIN_SUBMODULES in
# apply.py to the new tag, run android/build.sh, mend what apply.py names.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
SRC="${EUTUBE_SMARTTUBE:-$(cd "$REPO/.." && pwd)/eutube-smarttube}"
URL="https://github.com/yuliskov/SmartTube.git"
if [ ! -d "$SRC/.git" ]; then
  git clone --recurse-submodules "$URL" "$SRC"
fi
git -C "$SRC" fetch --tags --force --recurse-submodules origin
echo "SmartTube at $SRC. Newest tags (a trailing s = SmartTube's stable line, the rest beta):"
git -C "$SRC" tag --sort=-creatordate | head -6
echo "pinned in android/apply.py: $(sed -n 's/^PIN_TAG = "\(.*\)"/\1/p' "$HERE/android/apply.py")"
