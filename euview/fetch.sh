#!/usr/bin/env bash
# euview's upstream ENGINES, fetched at pinned releases BESIDE the repo
# (docs/EUVIEW.md "Engines", the eumail way: upstream code is never committed).
#
#   ./euview/fetch.sh          fetch (if missing), verify, and stage the engines
#
# Where they go: ~/Documents/GitHub/euview-engines (override with EUVIEW_ENGINES=…)
#   src/   the release archives as published, unpacked; disposable, never hand-edited
#   out/assets/engines/   the trimmed files euview ships; euview/build.gradle.kts adds
#                         out/assets as an assets folder WHEN IT EXISTS. Without it the
#                         build still succeeds and PDFs/books fall back to the shared viewers.
#
# Only PREBUILT artifacts: nothing here needs Node, npm or a build step.
#  - pdf.js (Mozilla, Apache-2.0): the npm package pdfjs-dist, fetched as the tarball
#    the npm registry publishes (plain HTTPS, no npm), its "legacy" build (works on the
#    older WebViews minSdk 26 phones may have).
#  - foliate-js (John Factotum, MIT): plain ES modules, no build ("There's no build step,
#    and you can import them directly" — its README). Fetched as GitHub's archive of a
#    pinned commit (the project makes no releases).
#
# Each download is checked against the SHA-256 pinned below; a mismatch stops everything.
# Taking a new release = change the version/commit and its hash here, run again.
set -euo pipefail

PDFJS_VERSION="6.5.438"
PDFJS_SHA256="7461aefcd27c4ef0dd76f9ca5760f09466eb6b3f934432670c12132e7b3d6faa"
FOLIATE_COMMIT="78914aef4466eb960965702401634c2cb348e9b1"   # main, 2026-05-01
FOLIATE_SHA256="4878cd5f04073af5046ea543da73a963a7f9e1a4b30ddc63ac86cea5adf02f38"

HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="${EUVIEW_ENGINES:-$(cd "$HERE/../.." && pwd)/euview-engines}"
SRC="$DEST/src"
OUT="$DEST/out/assets/engines"
mkdir -p "$SRC"

fetch() { # url file sha256
    local url="$1" file="$2" sum="$3"
    if [ ! -f "$file" ]; then
        echo "fetching $url"
        curl -fsSL --retry 2 -o "$file.part" "$url"
        mv "$file.part" "$file"
    fi
    echo "$sum  $file" | sha256sum -c --quiet - || { echo "SHA-256 mismatch: $file (delete it to fetch again)" >&2; exit 1; }
}

PDFJS_TGZ="$SRC/pdfjs-dist-$PDFJS_VERSION.tgz"
FOLIATE_TGZ="$SRC/foliate-js-$FOLIATE_COMMIT.tar.gz"
fetch "https://registry.npmjs.org/pdfjs-dist/-/pdfjs-dist-$PDFJS_VERSION.tgz" "$PDFJS_TGZ" "$PDFJS_SHA256"
fetch "https://codeload.github.com/johnfactotum/foliate-js/tar.gz/$FOLIATE_COMMIT" "$FOLIATE_TGZ" "$FOLIATE_SHA256"

# unpack fresh (the trees are disposable)
rm -rf "$SRC/pdfjs-dist" "$SRC/foliate-js"
mkdir -p "$SRC/pdfjs-dist" "$SRC/foliate-js"
tar xzf "$PDFJS_TGZ" -C "$SRC/pdfjs-dist" --strip-components=1
tar xzf "$FOLIATE_TGZ" -C "$SRC/foliate-js" --strip-components=1

# ── stage what euview ships ────────────────────────────────────────────────
rm -rf "$DEST/out"
P="$SRC/pdfjs-dist"
mkdir -p "$OUT/pdfjs/build" "$OUT/pdfjs/web"
cp "$P/legacy/build/pdf.min.mjs" "$P/legacy/build/pdf.worker.min.mjs" "$OUT/pdfjs/build/"
cp "$P/legacy/web/pdf_viewer.mjs" "$P/legacy/web/pdf_viewer.css" "$OUT/pdfjs/web/"
cp -r "$P/legacy/web/images" "$OUT/pdfjs/web/"
cp -r "$P/cmaps" "$P/standard_fonts" "$P/iccs" "$P/wasm" "$OUT/pdfjs/"
cp "$P/LICENSE" "$OUT/pdfjs/LICENSE"
echo "pdfjs-dist $PDFJS_VERSION (legacy build) from https://registry.npmjs.org/pdfjs-dist" > "$OUT/pdfjs/VERSION"

F="$SRC/foliate-js"
mkdir -p "$OUT/foliate/vendor"
# the library's modules only: not its demo reader (reader.html/js, ui/), tests or build config,
# and not its vendored copy of pdf.js — PDFs open in euview's own pdf.js above
for f in "$F"/*.js; do
    case "$(basename "$f")" in
        reader.js|rollup.config.js|eslint.config.js) ;;
        *) cp "$f" "$OUT/foliate/" ;;
    esac
done
cp "$F/vendor/zip.js" "$F/vendor/fflate.js" "$OUT/foliate/vendor/"
cp "$F/LICENSE" "$OUT/foliate/LICENSE"
echo "foliate-js $FOLIATE_COMMIT from https://github.com/johnfactotum/foliate-js" > "$OUT/foliate/VERSION"

du -sh "$OUT/pdfjs" "$OUT/foliate"
echo "staged into $DEST/out/assets — build euview to ship them"
