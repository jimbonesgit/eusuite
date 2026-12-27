#!/usr/bin/env bash
# The update helper's part of euinstaller's package for the computer (docs/EUINSTALLER.md): the helper, its units, the
# list's key and the password question, set up by the same setup.sh install-desktop.sh runs. The window's part is built by
# Gradle (euinstaller-desktop), whose packageDeb calls this on the unpacked package before packing it again:
#
#   scripts/desktop-updates/make-deb.sh --into <unpacked .deb>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ "${1:-}" = --into ] && [ -d "${2:-}/DEBIAN" ] || { echo "make-deb.sh --into <unpacked .deb>" >&2; exit 2; }
work=$(realpath "$2")
# by the clock, as it has been since the first release: always newer than the package a computer already has
ver=$(date -u +%Y.%m.%d.%H%M)
lib="$work/usr/lib/euinstaller"
install -d "$lib" "$work/usr/share/polkit-1/actions"
install -m 0755 "$here/eu-apply-updates" "$here/setup.sh" "$here/do" "$lib/"
install -m 0644 "$here/eu-updates.service" "$here/eu-updates.path" "$here/eu-updates-fetch.service" \
  "$here/eu-updates-fetch.timer" "$here/eu-updates-nudge.socket" "$here/eu-updates-nudge@.service" \
  "$here/../release/eu-index-public.pem" "$lib/"
install -m 0644 "$here/com.eumeter.euinstaller.policy" "$work/usr/share/polkit-1/actions/"
python3 -I - "$work/DEBIAN" "$ver" <<'PY'
import os, re, sys
d, ver = sys.argv[1:]
p = os.path.join(d, "control"); s = open(p).read()
s = re.sub(r"(?m)^Version: .*$", "Version: " + ver, s, count=1)
needs = "curl, openssl, python3, systemd, pkexec | policykit-1"
assert re.search(r"(?m)^Depends: ", s), "the window's package names no Depends"
s = re.sub(r"(?m)^Depends: (.*)$", lambda m: "Depends: " + needs + ", " + m.group(1), s, count=1)
s = re.sub(r"(?m)^Maintainer: .*$", "Maintainer: Jim Bones <https://github.com/jimbonesgit/eusuite/issues>", s)
s = re.sub(r"(?ms)^Description: .*?(?=^\S|\Z)", """Description: gets the eu family's apps and keeps them up to date
 A window with every app of the family: what it does, pictures, what is new;
 put one on, update it, open it, take it off. Once a day it reads the family's
 list of builds from the public releases, believes it only with a good
 signature, and fetches a newer build of each eu app installed here. Each goes
 on when that app is next closed. "sudo eu-apply-updates fetch off" stops it.
""", s)
open(p, "w").write(s)
def insert(name, text):   # before the script's last "exit 0" (or at its end): jpackage's own menu work comes first
    p = os.path.join(d, name); s = open(p).read()
    at = s.rfind("\nexit 0")
    s = s + "\n" + text if at < 0 else s[:at] + "\n" + text + s[at:]
    open(p, "w").write(s); os.chmod(p, 0o755)
insert("postinst", '[ "$1" != configure ] || /usr/lib/euinstaller/setup.sh\n')
insert("prerm", '[ "$1" != remove ] || systemctl disable --now eu-updates-fetch.timer eu-updates-nudge.socket 2>/dev/null || true\n')
PY
# every folder 0755 and nothing group-writable, whatever the umask: the package's ./ and ./usr are the computer's own
find "$work" -type d -exec chmod 0755 {} +; chmod -R go-w "$work"
echo "euinstaller $ver"
