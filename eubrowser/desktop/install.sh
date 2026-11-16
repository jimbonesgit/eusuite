#!/usr/bin/env bash
# Installs eubrowser for this user — no sudo, everything under ~/.local.
#
#   ~/.local/share/eubrowser/firefox   Mozilla's Firefox build, as shipped
#   ~/.local/share/eubrowser/layer     eubrowser's layer (copied from ./layer)
#   ~/.local/share/eubrowser/profile   eubrowser's own profile (never touched here)
#   ~/.local/bin/eubrowser             the launcher
#
# The engine is downloaded ONCE, here. After that Firefox's own updater
# keeps it current (signed by Mozilla, in the background); this script is
# rerun only to lay a changed layer, launcher or icon — it leaves an
# engine that is already there alone. --engine fetches it afresh.
#
# The download is checked against Mozilla's published SHA-256 for that
# exact file before anything is unpacked.
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}"
FX_LANG="${EUBROWSER_LANG:-en-US}"
FORCE=0; [ "${1:-}" = "--engine" ] && FORCE=1

if [ "$FORCE" = 1 ] || [ ! -x "$APP/firefox/firefox" ]; then
  if pgrep -f "^$APP/firefox/firefox" >/dev/null; then
    echo "eubrowser is running — close it before replacing its engine." >&2; exit 1
  fi
  url=$(curl -fsSI "https://download.mozilla.org/?product=firefox-latest-ssl&os=linux64&lang=$FX_LANG" \
        | tr -d '\r' | awk 'tolower($1)=="location:"{print $2}')
  ver=$(sed -E 's#.*/releases/([^/]+)/.*#\1#' <<<"$url")
  file=$(basename "$url")
  [ -n "$ver" ] && [ "$ver" != "$url" ] || { echo "could not read the Firefox release from: $url" >&2; exit 1; }
  tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
  echo "fetching Firefox $ver ($FX_LANG)…"
  curl -fL --progress-bar -o "$tmp/$file" "$url"
  want=$(curl -fsS "https://archive.mozilla.org/pub/firefox/releases/$ver/SHA256SUMS" \
         | awk -v f="linux-x86_64/$FX_LANG/$file" '$2==f{print $1}')
  got=$(sha256sum "$tmp/$file" | awk '{print $1}')
  [ -n "$want" ] && [ "$want" = "$got" ] || { echo "checksum mismatch for $file (want '$want', got '$got') — nothing installed." >&2; exit 1; }
  mkdir "$tmp/x"; tar -xf "$tmp/$file" -C "$tmp/x"
  [ -x "$tmp/x/firefox/firefox" ] || { echo "unexpected archive layout — nothing installed." >&2; exit 1; }
  mkdir -p "$APP"; rm -rf "$APP/firefox"; mv "$tmp/x/firefox" "$APP/firefox"
  echo "engine: Firefox $ver"
fi

# The layer: a mirror of ./layer (a file removed from the repo goes from the install too).
rm -rf "$APP/layer"; cp -r layer "$APP/layer"

install -Dm755 eubrowser "$HOME/.local/bin/eubrowser"
install -Dm644 carry_over.py "$APP/carry_over.py"
install -Dm644 eumeter_outbox.py "$APP/eumeter_outbox.py"
install -Dm644 eubrowser_options.py "$APP/eubrowser_options.py"

# Icons, from the one mark (eubrowser/art/mark.xml).
python3 ../art/build_icon.py --out ../art/out >/dev/null
for s in 16 32 48 64 128 256 512; do
  install -Dm644 "../art/out/eubrowser-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eubrowser.png"
done
mkdir -p "$HOME/.local/share/applications"
sed "s#@BIN@#$HOME/.local/bin/eubrowser#g" eubrowser.desktop > "$HOME/.local/share/applications/eubrowser.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true

echo "installed: eubrowser ($("$APP/firefox/firefox" --version 2>/dev/null || echo engine))"
