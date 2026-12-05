#!/usr/bin/env bash
# One-time (and self-refreshing) setup of "update when the app next closes"
# for the eu family's desktop apps (docs/DESKTOP_UPDATES.md). Run as root;
# ./install-desktop.sh runs it with sudo at every install and it changes
# nothing when everything is already in place.
#
#   /usr/local/sbin/eu-apply-updates          the helper (root-owned)
#   /etc/systemd/system/eu-updates.path       starts it when a .deb is staged
#   /etc/systemd/system/eu-updates.service    and at boot if one still waits
#   /var/lib/eu-updates/                      staging (root-owned, 0755)
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "setup.sh: run as root (sudo)" >&2; exit 1; }
here="$(cd "$(dirname "$0")" && pwd)"
changed=0
put() { # put <from> <to> <mode>: replaced by rename (a running copy keeps its own)
  if ! cmp -s "$1" "$2"; then
    install -o root -g root -m "$3" "$1" "$2.eu-new" && mv -f "$2.eu-new" "$2"
    changed=1
  fi
}
put "$here/eu-apply-updates"   /usr/local/sbin/eu-apply-updates      0755
put "$here/eu-updates.service" /etc/systemd/system/eu-updates.service 0644
put "$here/eu-updates.path"    /etc/systemd/system/eu-updates.path    0644
for d in "" pending work current failed keep log status; do
  install -d -o root -g root -m 0755 "/var/lib/eu-updates/$d"
done
if [ "$changed" = 1 ]; then
  systemctl daemon-reload
  echo "eu-updates: set up (apps that are running get their new version when they next close)"
fi
systemctl is-enabled --quiet eu-updates.path 2>/dev/null || systemctl enable --quiet eu-updates.path
systemctl is-active --quiet eu-updates.path || systemctl start eu-updates.path
