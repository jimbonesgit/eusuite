#!/usr/bin/env bash
# Installs eutube for this user, no sudo, under ~/.local. It has no engine of its own: it runs in eubrowser's, so
# eubrowser's installer runs first (install-desktop.sh sees to it). A running eutube keeps what it has; the next start
# takes the new one.
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUTUBE_HOME:-$HOME/.local/share/eutube}"
mkdir -p "$APP" "$HOME/.local/bin" "$HOME/.local/share/applications"
rm -rf "$APP/layer.new"; cp -r layer "$APP/layer.new"; rm -rf "$APP/layer"; mv "$APP/layer.new" "$APP/layer"
install -m755 eutube "$HOME/.local/bin/.eutube.new" && mv -f "$HOME/.local/bin/.eutube.new" "$HOME/.local/bin/eutube"
art=$(mktemp -d); trap 'rm -rf "$art"' EXIT
python3 ../../eubrowser/art/build_icon.py ../art/mark-T7.xml --out "$art" --name eutube >/dev/null
for s in 16 32 48 64 128 256 512; do install -Dm644 "$art/eutube-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eutube.png"; done
sed "s#@BIN@#$HOME/.local/bin/eutube#g" eutube.desktop > "$HOME/.local/share/applications/eutube.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true
[ -x "${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}/firefox/firefox" ] || { echo "eutube needs eubrowser's engine: ./install-desktop.sh eubrowser eutube" >&2; exit 1; }
echo "installed: eutube"
