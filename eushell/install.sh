#!/usr/bin/env bash
# Copies eushell to this person's GNOME extensions and stops there: it turns
# nothing on and restarts nothing. After it:
#   1. log out and in (GNOME on Wayland finds a new extension only then);
#   2. the first time only: gnome-extensions enable eushell@eumeter.com (or the
#      Extensions app); GNOME keeps it on after that, and this says which applies
# Off again: gnome-extensions disable eushell@eumeter.com, and ./uninstall.sh
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
to="${XDG_DATA_HOME:-$HOME/.local/share}/gnome-shell/extensions/eushell@eumeter.com"
mkdir -p "$to"
install -m 644 "$here/eushell@eumeter.com/metadata.json" "$here/eushell@eumeter.com/extension.js" "$here/eushell@eumeter.com/tray.js" "$here/eushell@eumeter.com/corners.js" "$to/"
echo "Copied to $to"
ver="$(sed -n 's/.*"version-name": *"\([^"]*\)".*/\1/p' "$to/metadata.json")"
# turned on once is on for good (GNOME keeps it in its settings): the enable line only when it is not on yet
if gsettings get org.gnome.shell enabled-extensions 2>/dev/null | grep -q "eushell@eumeter.com"; then
  echo "eushell $ver is ready: log out and in to start using it (it stays turned on)."
else
  echo "eushell $ver is ready. Log out and in, then turn it on once: gnome-extensions enable eushell@eumeter.com"
fi
