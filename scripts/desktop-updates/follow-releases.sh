#!/usr/bin/env bash
# This computer takes the whole family from the public releases from now on, by itself (Jim, 2026-12-20: "make sure
# the computer is set to auto-update the eusuite too").
#
#   scripts/desktop-updates/follow-releases.sh       asks for your password once; nothing is closed or restarted
#
# The packaged apps already followed the releases (eu-updates-fetch.timer). eubrowser, eumail, eutube and eushell,
# put on from this source by install-desktop.sh, did not: nothing fetched newer ones. This puts their packages on
# (scripts/desktop-updates/make-layer-debs.sh) and says that the copy in your own folder is theirs to renew: each
# newer layer is laid at the next login or start, beside your profile, which is never touched.
# ./install-desktop.sh still works: what you build here stays until a newer release comes.
set -euo pipefail
cd "$(dirname "$0")/../.."
[ "$(id -u)" != 0 ] || { echo "Run it as yourself, without sudo: it asks when it needs to."; exit 1; }
LAYERS=(eubrowser eumail eutube)
sudo bash scripts/desktop-updates/setup.sh
sudo /usr/local/sbin/eu-apply-updates get "${LAYERS[@]}" eushell euinstaller || { echo "NOT DONE: see above. Run it again."; exit 1; }
for a in "${LAYERS[@]}"; do
  [ -f "/usr/share/eusuite/$a/version" ] || { echo "NOT DONE: $a's package is not on."; exit 1; }
  m="$HOME/.local/share/$a/.eusuite-package"
  [ -e "$m" ] || [ ! -x "$HOME/.local/bin/$a" ] || { mkdir -p "$(dirname "$m")"; echo source > "$m"; }
  "/usr/share/eusuite/$a/start" --refresh || true      # now, not at the next login
done
# GNOME prefers a person's own copy of an extension over the computer's: the own one is put aside, or it would stay old
own="$HOME/.local/share/gnome-shell/extensions/eushell@eumeter.com"
if [ -d "$own" ] && [ -f /usr/share/gnome-shell/extensions/eushell@eumeter.com/metadata.json ]; then
  aside="$HOME/.local/share/eushell-from-source"; rm -rf "$aside"; mv "$own" "$aside"
fi
echo "Now the packaged apps, whatever is newer:"
sudo /usr/local/sbin/eu-apply-updates fetch on
echo
echo "DONE. Every app of the family on this computer now follows the releases, checked once a day."
echo "euinstaller is in your apps now: every app's page, what is new, and updates by hand when you want them."
echo "Each takes its newest version when it is next opened; eushell at your next login."
