#!/usr/bin/env bash
# Fetches the two metric-compatible fonts euoffice adds to the engine's own
# (Jim, 2026-11-20: "all microsoft compatibility to start"), pinned and
# checked, BESIDE the repo (never into it):
#
#   Gelasio  — Georgia's widths; SIL OFL 1.1; github.com/SorkinType/Gelasio @ 7ab20e7e (static TTFs)
#   Selawik  — Segoe UI's widths (Microsoft's own fallback); SIL OFL 1.1; github.com/microsoft/Selawik 1.01
#   TeX Gyre Adventor / Pagella / Bonum / Schola / Chorus (2026-11-23, docs/EUOFFICE.md §17) — the
#            widths of Century Gothic (= ITC Avant Garde's), Book Antiqua and Palatino Linotype
#            (= Palatino's), Bookman Old Style, Century Schoolbook, Monotype Corsiva; GUST Font
#            License (= LPPL 1.3c: free to carry unchanged); CTAN fonts/tex-gyre/opentype, version 2.501
#
# Into ../euoffice-collabora/fonts/ (EUOFFICE_COLLABORA overrides the root), with their licences.
# The build scripts lay them into the engine's font folder; euoffice/engine/euoffice.xcd maps
# Georgia → Gelasio and Segoe UI → Selawik. Carlito, Caladea and Liberation come with the
# engine itself (its --with-fonts). Run by both build.sh; safe to rerun (skips what is there).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
OUT="$ROOT/fonts"
mkdir -p "$OUT"
G=https://raw.githubusercontent.com/SorkinType/Gelasio/7ab20e7e5c42791e603b9ee3201a0b49849cfdb2
get() {  # url file sha256
  if [ -f "$OUT/$2" ] && echo "$3  $OUT/$2" | sha256sum -c --status; then return; fi
  curl -sfL "$1" -o "$OUT/$2.part"
  echo "$3  $OUT/$2.part" | sha256sum -c --status || { echo "checksum mismatch: $2" >&2; rm -f "$OUT/$2.part"; exit 1; }
  mv "$OUT/$2.part" "$OUT/$2"
}
get "$G/fonts/ttf/Gelasio-Regular.ttf"    Gelasio-Regular.ttf    48c797fbe0e07c48a18cb962e7bdfa23f19618327dddf54093265328dc9eb39d
get "$G/fonts/ttf/Gelasio-Bold.ttf"       Gelasio-Bold.ttf       e0ef3addf1acf35f5c6aef2be00d0a2c01363bf70a5950e16650976051a0c462
get "$G/fonts/ttf/Gelasio-Italic.ttf"     Gelasio-Italic.ttf     1d8bda4ff258bb8251eae4f7d7500c8d97d084136192bb264bc2305168765d1b
get "$G/fonts/ttf/Gelasio-BoldItalic.ttf" Gelasio-BoldItalic.ttf aa87e21b46aef3dcb50a68dc6e1946f0c0a9819d067e4be6a98a6daa8f5b3c16
get "$G/OFL.txt"                          Gelasio-OFL.txt        b393cb01867c919b44381512120dc3e4c954c7b47e2035c405f3a324799a4d29
get https://github.com/microsoft/Selawik/releases/download/1.01/Selawik_Release.zip Selawik_Release.zip 3f62c51e05e3b5a1e6241cf92a371f0be2ea1183aa87b30718bbd40832a8d423
get https://raw.githubusercontent.com/microsoft/Selawik/1.01/LICENSE.txt Selawik-LICENSE.txt 77b7c2506d4efb22e09c8ccf10159f4956eab3ef7c007fef95de136bcf45300c
( cd "$OUT" && unzip -q -o -j Selawik_Release.zip 'selawk*.ttf' )
T=https://mirrors.ctan.org/fonts/tex-gyre
get "$T/opentype/texgyreadventor-regular.otf"    texgyreadventor-regular.otf    ee265c1c9728be9491c7f0d7fcdcb2f97bc35040a6dc1f9815265cee333e155b
get "$T/opentype/texgyreadventor-bold.otf"       texgyreadventor-bold.otf       e373ae29c808c6d9149e3add46564f9acdb6ebfcd0ee311f6a55560226994720
get "$T/opentype/texgyreadventor-italic.otf"     texgyreadventor-italic.otf     1f21a5a07c207f70785dd6cbe4fcb2e0a3f60823b219efb01790a72d8a61b3cb
get "$T/opentype/texgyreadventor-bolditalic.otf" texgyreadventor-bolditalic.otf d524c5596812aeee8fed5c81739056ada7a305b84591ea30e30c025b860b311d
get "$T/opentype/texgyrepagella-regular.otf"     texgyrepagella-regular.otf     44e64260716d8f2bbe412baa1ee99b7c995190ac4573177c24def0b9200438c7
get "$T/opentype/texgyrepagella-bold.otf"        texgyrepagella-bold.otf        dd4f9b69f0b24f1fb9be8634abf1fce2009e5c68a30842a3e9f5d6e535900abd
get "$T/opentype/texgyrepagella-italic.otf"      texgyrepagella-italic.otf      069bb27f48eb98a741715227fc6e4b7baf3639c29fc13925f70d1ed8884ac29a
get "$T/opentype/texgyrepagella-bolditalic.otf"  texgyrepagella-bolditalic.otf  556fd64655a92bd9f5485ae2c03f7b9cdaf745a27a91d7edb3c3abde997206d2
get "$T/opentype/texgyrebonum-regular.otf"       texgyrebonum-regular.otf       8ad5a53ae61d710fe1773f4ecc7fdf6dde7df1df59faa4492a24def95077d6b3
get "$T/opentype/texgyrebonum-bold.otf"          texgyrebonum-bold.otf          173710158270252ec1ddd5e69a07fc71853680c7188d67a84d794a465a4dff81
get "$T/opentype/texgyrebonum-italic.otf"        texgyrebonum-italic.otf        518836a0e5bd71f644ae131185be53b04fadb30ef7dbdc483deb5f69bd1fe47d
get "$T/opentype/texgyrebonum-bolditalic.otf"    texgyrebonum-bolditalic.otf    bd037941d21149ea0d650286537a3266fadfb03f91b4a5a78848ea5781befac9
get "$T/opentype/texgyreschola-regular.otf"      texgyreschola-regular.otf      935b82e25f56b1d1276ca82793205e8ce254fbb37ebd38bedf7388cef21fbf44
get "$T/opentype/texgyreschola-bold.otf"         texgyreschola-bold.otf         988c7b2a0ff0eae77d1df3338751b3c47a5e759117734a375b8e7f9de80e698b
get "$T/opentype/texgyreschola-italic.otf"       texgyreschola-italic.otf       2f45b8c394037951aaec73d947f0b0c3af715950f8f207c9f4290ba37a53a4d2
get "$T/opentype/texgyreschola-bolditalic.otf"   texgyreschola-bolditalic.otf   95f085da44c04817771f2a3a754b6eeb442b9a79e79f51dc3b0612e3cc0d75cc
get "$T/opentype/texgyrechorus-mediumitalic.otf" texgyrechorus-mediumitalic.otf b26e0f8edc4c56d881be73c871fb3fbeed045873f9a3202ccad967256d192e65
get "$T/doc/GUST-FONT-LICENSE.txt"               TeXGyre-GUST-FONT-LICENSE.txt  2bd69affc3da00715116f713f57eab9707e96daf3562ad0215987b15b9c16f73
echo "fonts: $OUT"
