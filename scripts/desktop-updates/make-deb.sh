#!/usr/bin/env bash
# euinstaller for the computer, as a package anyone can install (docs/EUINSTALLER.md): the update helper and its
# units, set up by the same setup.sh install-desktop.sh runs. With it, every app of the family installed from the
# releases updates itself, each when it is next closed.
#
#   scripts/desktop-updates/make-deb.sh <folder>     writes <folder>/euinstaller_<version>_all.deb, prints its path
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out=$(realpath "${1:?make-deb.sh <folder>}")
ver=$(date -u +%Y.%m.%d.%H%M)
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
lib="$work/usr/lib/euinstaller"
install -d "$lib" "$work/DEBIAN"
install -m 0755 "$here/eu-apply-updates" "$here/setup.sh" "$lib/"
install -m 0644 "$here/eu-updates.service" "$here/eu-updates.path" "$here/eu-updates-fetch.service" \
  "$here/eu-updates-fetch.timer" "$here/../release/eu-index-public.pem" "$lib/"
cat > "$work/DEBIAN/control" <<CTL
Package: euinstaller
Version: $ver
Architecture: all
Maintainer: Jim Bones <https://github.com/jimbonesgit/eusuite/issues>
Depends: curl, openssl, python3, systemd
Section: admin
Priority: optional
Homepage: https://github.com/jimbonesgit/eusuite
Description: keeps the eu family's apps on this computer up to date
 Once a day it reads the family's list of builds from the public releases,
 believes it only with a good signature, and fetches a newer build of each
 eu app installed here. Each goes on when that app is next closed.
 "sudo eu-apply-updates fetch off" stops it.
CTL
cat > "$work/DEBIAN/postinst" <<'SH'
#!/bin/sh
set -e
[ "$1" = configure ] && /usr/lib/euinstaller/setup.sh
exit 0
SH
cat > "$work/DEBIAN/prerm" <<'SH'
#!/bin/sh
set -e
if [ "$1" = remove ]; then
  systemctl disable --now eu-updates-fetch.timer 2>/dev/null || true
fi
exit 0
SH
chmod 0755 "$work/DEBIAN/postinst" "$work/DEBIAN/prerm"
# every folder 0755 and nothing group-writable, whatever the umask: the package's ./ and ./usr are the computer's own
find "$work" -type d -exec chmod 0755 {} +; chmod -R go-w "$work"
deb="$out/euinstaller_${ver}_all.deb"
dpkg-deb --root-owner-group -Zxz --build "$work" "$deb" >/dev/null
echo "$deb"
