#!/usr/bin/env bash
# Does eureferences AS PACKAGED take what eubrowser says when it starts the helper? (docs/EUREFERENCES_CONNECTOR.md)
#   eureferences-desktop/catch-launch-test.sh <eureferences.deb> [<the shared runtime's .deb>]
#
# eubrowser starts `/opt/eureferences/bin/eureferences --catch` with `-Deureferences.catch.openlibrary=` in
# JAVA_TOOL_OPTIONS (EureferencesCatch.sys.mjs): that is the one switch that lets a book be asked about at Open Library.
# The core's own tests start the helper from a jar; this starts the packaged launcher, which is what a person has, and
# asks it who it would name (`hello`). With the shared runtime's package given too, the app's package is the slimmed
# one that stands on it (scripts/desktop-runtime/share.py).
#
# Nothing of the person's is seen and nothing is asked of anyone: the packages are unpacked into a temporary folder that
# stands in for /opt, the home is empty and in memory, and there is no network.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --mem 2G --hours 1 euref-catch-launch -- "$0" "$@"; fi
[ $# -ge 1 ] || { sed -n 2,3p "$0" >&2; exit 2; }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
for d in "$@"; do dpkg-deb -x "$d" "$T/root"; done
[ -x "$T/root/opt/eureferences/bin/eureferences" ] || { echo "no /opt/eureferences/bin/eureferences in $1" >&2; exit 1; }
echo '{"op":"hello","n":1}' > "$T/ask"
ask() { # ask <JAVA_TOOL_OPTIONS>: the helper's whole answer on its output, what it said beside it in $T/err
  bwrap --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --ro-bind "$T/root/opt" /opt --ro-bind "$T/ask" /tmp/ask \
    --unshare-net --unshare-pid --die-with-parent --clearenv --setenv PATH /usr/bin:/bin --setenv HOME "$HOME" --setenv USER "$USER" --setenv LANG C.UTF-8 \
    --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --setenv JAVA_TOOL_OPTIONS "$1" --chdir / \
    bash -c 'exec timeout 60 /opt/eureferences/bin/eureferences --catch < /tmp/ask' 2>"$T/err"
}
names() { python3 -I -c '
import json, sys
lines = [l for l in sys.stdin.read().split("\n") if l.strip()]
if len(lines) != 1: sys.exit("the helper wrote %d lines where one answer was asked for: %r" % (len(lines), lines[:3]))
print(", ".join(s["name"] for s in json.loads(lines[0])["sources"]))'; }
bad=0
plain="$(ask "" | names)" || { echo "NOT STARTED: $(tail -n 3 "$T/err")" >&2; exit 1; }
said="$(ask "-Deureferences.catch.openlibrary=" | names)" || { echo "NOT STARTED with the switch: $(tail -n 3 "$T/err")" >&2; exit 1; }
beside="$(ask "-Dsomething.else=1 -Deureferences.catch.openlibrary=" | names)"
echo "started plainly it names:        $plain"
echo "started as eubrowser starts it:  $said"
[ "$plain" = "Crossref, PubMed" ] || { echo "WRONG: Open Library must stay out until eubrowser says it may be named." >&2; bad=1; }
[ "$said" = "Crossref, PubMed, Open Library" ] || { echo "WRONG: the packaged launcher did not pass the switch on: a book's ISBN is never asked about." >&2; bad=1; }
[ "$beside" = "$said" ] || { echo "WRONG: the switch is lost when JAVA_TOOL_OPTIONS already holds something." >&2; bad=1; }
[ $bad = 0 ] && echo "good: the packaged eureferences takes the switch from JAVA_TOOL_OPTIONS, and its answer is one clean line."
exit $bad
