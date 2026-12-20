#!/usr/bin/env bash
# Takes eushell's two files away again. Turn it off first:
#   gnome-extensions disable eushell@eumeter.com
set -euo pipefail
to="${XDG_DATA_HOME:-$HOME/.local/share}/gnome-shell/extensions/eushell@eumeter.com"
rm -f "$to/metadata.json" "$to/extension.js" "$to/tray.js" "$to/corners.js"
rmdir "$to" 2>/dev/null || true
echo "Removed $to"
