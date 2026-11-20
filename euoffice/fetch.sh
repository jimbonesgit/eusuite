#!/usr/bin/env bash
# Fetches Collabora Office's source (MPL-2.0) BESIDE this repo — never into it —
# for euoffice's layer to be laid over (euoffice/CLAUDE.md).
#
#   fetch.sh                 the pinned release (PIN below)
#   fetch.sh latest          the newest Collabora Office app release (coda-* tag)
#   fetch.sh coda-x.y.z.w-n  that release
#
# Where (override the root with EUOFFICE_COLLABORA=<dir>):
#   ../euoffice-collabora/src      the desktop tree (Linux Qt app), a git clone
#   ../euoffice-collabora/android  the phone tree: a worktree of the same clone at
#                                  the same release. Two trees because each builds
#                                  its own engine (engine/) in place — a Linux one
#                                  and an Android cross-build cannot share a tree.
#
# Where the source lives (checked 2026-11-20): ONE monorepo, Gerrit
# gerrit.collaboraoffice.com/online — the app (browser/, android/, qt/) and the
# engine (engine/, Collabora's LibreOffice core) together. GitHub's
# CollaboraOnline/online is an issue tracker only; CollaboraOnline/online.mirror
# is the read-only mirror of the same monorepo. Release tags (coda-*, the
# Collabora Office app releases) are on Gerrit only, so: the tag is resolved on
# Gerrit, the commit is fetched from the mirror (faster, shallow), and its hash
# is checked against Gerrit's before anything is checked out. Rerun to move to
# another release; apply.py then re-lays the layer.
#
# Size (measured 2026-11-20 at coda-26.04.5.3-1): about 470 MB downloaded once
# (one commit, no history); on disk 2.3 GB (src, with .git) + 1.9 GB (android)
# before building. The builds add tens of GB (docs/FOR_JIM.md).
set -euo pipefail
PIN="coda-26.04.5.3-1"     # Collabora Office 26.04.5.3, 2026-11-04; the layer was laid against it
GERRIT="https://gerrit.collaboraoffice.com/online"
MIRROR="https://github.com/CollaboraOnline/online.mirror.git"
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
SRC="$ROOT/src"
DROID="$ROOT/android"

want="${1:-$PIN}"
if [ "$want" = latest ]; then
  want="$(git ls-remote --tags "$GERRIT" 'refs/tags/coda-*' | awk '{print $2}' | grep -v '\^{}' \
          | sed 's#refs/tags/##' | grep -E '^coda-[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+-[0-9]+$' | sort -V | tail -1)"
fi
[ -n "$want" ] || { echo "no coda-* release tag found on $GERRIT" >&2; exit 1; }

# The commit the tag names, as Gerrit says (an annotated tag: take the peeled ^{} line).
sha="$(git ls-remote "$GERRIT" "refs/tags/$want^{}" | awk '{print $1}')"
[ -n "$sha" ] || sha="$(git ls-remote "$GERRIT" "refs/tags/$want" | awk '{print $1}')"
[ -n "$sha" ] || { echo "tag $want not found on $GERRIT" >&2; exit 1; }
echo "Collabora Office $want = $sha"

mkdir -p "$ROOT"
if [ ! -d "$SRC/.git" ]; then
  git init -q "$SRC"
  git -C "$SRC" remote add mirror "$MIRROR"
  git -C "$SRC" remote add gerrit "$GERRIT"
fi
if ! git -C "$SRC" cat-file -e "$sha^{commit}" 2>/dev/null; then
  echo "fetching $sha (one commit, no history; the big part is engine/) …"
  git -C "$SRC" fetch --depth 1 mirror "$sha" || git -C "$SRC" fetch --depth 1 gerrit "refs/tags/$want"
fi
[ "$(git -C "$SRC" rev-parse "$sha^{commit}")" = "$sha" ] || { echo "fetched commit does not match Gerrit's $want" >&2; exit 1; }
git -C "$SRC" tag -f "$want" "$sha" >/dev/null
git -C "$SRC" checkout -q --force --detach "$sha"

if [ -e "$DROID/.git" ]; then
  git -C "$DROID" checkout -q --force --detach "$sha"
else
  git -C "$SRC" worktree add -q --force --detach "$DROID" "$sha"
fi

echo "desktop tree: $SRC"
echo "phone tree:   $DROID"
echo "both at $want. next: euoffice/desktop/build.sh and/or euoffice/android/build.sh (hours; see docs/FOR_JIM.md)"
