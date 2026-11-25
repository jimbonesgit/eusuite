#!/usr/bin/env bash
# Copies eushell to this person's GNOME extensions and stops there: it turns
# nothing on and restarts nothing. After it:
#   1. log out and in (GNOME on Wayland finds a new extension only then);
#   2. gnome-extensions enable eushell@eumeter.com   (or the Extensions app)
# Off again: gnome-extensions disable eushell@eumeter.com, and ./uninstall.sh
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
to="${XDG_DATA_HOME:-$HOME/.local/share}/gnome-shell/extensions/eushell@eumeter.com"
mkdir -p "$to"
install -m 644 "$here/eushell@eumeter.com/metadata.json" "$here/eushell@eumeter.com/extension.js" "$to/"
echo "Copied to $to"
echo "Now: log out and in, then: gnome-extensions enable eushell@eumeter.com"
