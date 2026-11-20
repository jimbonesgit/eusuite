#!/usr/bin/env bash
# Fetches one of Mozilla's own Linux builds — Firefox (eubrowser) or
# Thunderbird (eumail) — exactly as Mozilla ships it, checks it against
# Mozilla's published SHA-256 for that exact file, and unpacks it.
#
#   scripts/mozilla-engine.sh <firefox|thunderbird> <dest> [<version>|latest] [<lang>]
#
#   <dest>     the folder that becomes the program (e.g.
#              ~/.local/share/eumail/thunderbird). Replaced only after the
#              download has been checked and unpacked; nothing is touched
#              on any failure.
#   <version>  "latest" (default: what Mozilla's download link gives today —
#              the release channel) or an exact release, e.g. 160.0 or
#              153.7.0esr.
#   <lang>     default en-US.
#
# Prints the version it installed on its last line. Shared by
# eubrowser/desktop/install.sh and eumail/desktop/install.sh, so the two
# engines are always fetched and checked the same way.
set -euo pipefail
product="${1:?firefox or thunderbird}"
dest="${2:?destination folder}"
ver="${3:-latest}"
lang="${4:-en-US}"
case "$product" in firefox|thunderbird) ;; *) echo "unknown product: $product" >&2; exit 2 ;; esac

if [ "$ver" = latest ]; then
  url=$(curl -fsSI "https://download.mozilla.org/?product=$product-latest-ssl&os=linux64&lang=$lang" \
        | tr -d '\r' | awk 'tolower($1)=="location:"{print $2}')
  ver=$(sed -E 's#.*/releases/([^/]+)/.*#\1#' <<<"$url")
  [ -n "$ver" ] && [ "$ver" != "$url" ] || { echo "could not read the $product release from: $url" >&2; exit 1; }
fi

sums=$(curl -fsS "https://archive.mozilla.org/pub/$product/releases/$ver/SHA256SUMS") \
  || { echo "no SHA256SUMS for $product $ver — is that a release?" >&2; exit 1; }
# The archive's name: .tar.xz since 2024, .tar.bz2 before — take whichever Mozilla lists.
line=$(awk -v x="linux-x86_64/$lang/$product-$ver.tar.xz" -v b="linux-x86_64/$lang/$product-$ver.tar.bz2" \
       '$2==x{print; f=1; exit} $2==b{keep=$0} END{if(!f && keep) print keep}' <<<"$sums")
[ -n "$line" ] || { echo "$product $ver has no linux-x86_64/$lang archive listed" >&2; exit 1; }
want=${line%% *}; path=${line##* }; file=$(basename "$path")

tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
echo "fetching ${product^} $ver ($lang)…" >&2
curl -fL --progress-bar -o "$tmp/$file" "https://archive.mozilla.org/pub/$product/releases/$ver/$path"
got=$(sha256sum "$tmp/$file" | awk '{print $1}')
[ "$want" = "$got" ] || { echo "checksum mismatch for $file (want '$want', got '$got') — nothing installed." >&2; exit 1; }
mkdir "$tmp/x"; tar -xf "$tmp/$file" -C "$tmp/x"
[ -x "$tmp/x/$product/$product" ] || { echo "unexpected archive layout — nothing installed." >&2; exit 1; }
mkdir -p "$(dirname "$dest")"; rm -rf "$dest"; mv "$tmp/x/$product" "$dest"
echo "$ver"
