#!/usr/bin/env bash
# Installs eutube for this user, no sudo, under ~/.local. It has no engine of its own: it runs in eubrowser's, so
# eubrowser's installer runs first (install-desktop.sh sees to it). A running eutube keeps what it has; the next start
# takes the new one.
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUTUBE_HOME:-$HOME/.local/share/eutube}"
mkdir -p "$APP" "$HOME/.local/bin" "$HOME/.local/share/applications"
art=$(mktemp -d); trap 'rm -rf "$art"' EXIT
python3 ../../eubrowser/art/build_icon.py ../art/mark-T7.xml --out "$art" --name eutube >/dev/null
rm -rf "$APP/layer.new"; cp -r layer "$APP/layer.new"; cp "$art/eutube-256.png" "$APP/layer.new/eutube.png"   # (the mark inside the window)
rm -rf "$APP/layer"; mv "$APP/layer.new" "$APP/layer"
install -m755 eutube "$HOME/.local/bin/.eutube.new" && mv -f "$HOME/.local/bin/.eutube.new" "$HOME/.local/bin/eutube"
for s in 16 32 48 64 128 256 512; do install -Dm644 "$art/eutube-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eutube.png"; done
sed "s#@BIN@#$HOME/.local/bin/eutube#g" eutube.desktop > "$HOME/.local/share/applications/eutube.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
# -f: the cache says it is up to date when it was written in the same second as a picture, and install-desktop.sh lays three apps'
# pictures within one. eutube's was the last of them, was never in the cache, and the menu and the dock showed no picture at all.
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -f -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true
[ -x "${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}/firefox/firefox" ] || { echo "eutube needs eubrowser's engine: ./install-desktop.sh eubrowser eutube" >&2; exit 1; }
mkdir -p "$HOME/.local/share/eutube"; echo "source $(date -u +%Y.%m.%d.%H%M)" > "$HOME/.local/share/eutube/.eusuite-package"   # (a package laying this writes its own version after)
echo "installed: eutube"
