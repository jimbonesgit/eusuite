#!/usr/bin/env bash
# Fetches the two metric-compatible fonts euoffice adds to the engine's own
# (Jim, 2026-11-20: "all microsoft compatibility to start"), pinned and
# checked, BESIDE the repo (never into it):
#
#   Gelasio  — Georgia's widths; SIL OFL 1.1; github.com/SorkinType/Gelasio @ 7ab20e7e (static TTFs)
#   Selawik  — Segoe UI's widths (Microsoft's own fallback); SIL OFL 1.1; github.com/microsoft/Selawik 1.01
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
echo "fonts: $OUT"
