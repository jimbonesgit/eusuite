#!/usr/bin/env bash
# Tests "eu-apply-updates fetch" (euinstaller on the computer, docs/EUINSTALLER.md) on a throwaway tree, as an ordinary
# user: a list made and signed here with a key of its own, read through file:// addresses, made-up packages "eut…".
# Nothing on the internet is asked; nothing of the real computer is touched. A few seconds.
#
#   scripts/desktop-updates/test_fetch.sh        (keeps nothing; KEEP=1 keeps the tree)
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
H="$here/eu-apply-updates"; MI="$here/../release/make-index.py"
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-fetch-test.XXXXXX")
cleanup() { [ "${KEEP:-0}" = 1 ] && echo "kept: $T" || rm -rf "$T"; }
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
check() { local what="$1"; shift; if "$@"; then ok "$what"; else bad "$what"; fi; }

mkdir -p "$T/rel" "$T/state" "$T/run"
openssl ecparam -name prime256v1 -genkey -noout -out "$T/key.pem" 2>/dev/null
openssl ec -in "$T/key.pem" -pubout -out "$T/pub.pem" 2>/dev/null
export EU_UPDATES_STATE="$T/state" EU_UPDATES_RUN="$T/run" EU_UPDATES_KEY="$T/pub.pem" EU_UPDATES_PROTO="=file"
export EU_UPDATES_INDEX="file://$T/rel/eu-index.json" EU_UPDATES_INSTALLED="$T/installed" EU_UPDATES_DPKG=false
mkdeb() { # mkdeb <package> <version>
  local d="$T/build/$1"; rm -rf "$d"; mkdir -p "$d/DEBIAN" "$d/opt/$1"
  printf 'Package: %s\nVersion: %s\nArchitecture: all\nMaintainer: test <t@example.invalid>\nDescription: test\n' "$1" "$2" > "$d/DEBIAN/control"
  echo "$1 $2" > "$d/opt/$1/version"
  dpkg-deb --root-owner-group --build "$d" "$T/rel/${1}_$2_all.deb" >/dev/null
  touch -d '2026-06-01 12:00 UTC' "$T/rel/${1}_$2_all.deb"
}
list() { "$MI" "$T/rel" test --key "$T/key.pem" --base "file://$T/rel/" --commit "${1:-abc1234}" >/dev/null || bad "the list was made"; }
built=$(date -d '2026-06-01 12:00 UTC' +%s)
for p in eutalpha eutbeta eutgamma eutdelta; do mkdeb $p 1.0; done
cat > "$T/installed" <<IN
eutalpha $((built - 86400))
eutgamma $((built + 86400))
eutdelta $((built - 86400))
IN
mkdir -p "$T/state/from"; echo abc1234 > "$T/state/from/eutdelta"
list

echo "== a good list"
out=$("$H" fetch 2>&1); echo "$out" | sed 's/^/     /'
check "an installed app with a newer build is staged" test -f "$T/state/pending/eutalpha.deb"
check "  the staged file is the list's" cmp -s "$T/state/pending/eutalpha.deb" "$T/rel/eutalpha_1.0_all.deb"
check "  and its source is remembered" grep -qx abc1234 "$T/state/from/eutalpha"
check "an app not installed here is not fetched" test ! -e "$T/state/pending/eutbeta.deb"
check "an app installed after the build was made is not fetched" test ! -e "$T/state/pending/eutgamma.deb"
check "an app built here from the same source is not fetched" test ! -e "$T/state/pending/eutdelta.deb"

echo "== the same list again"
out=$("$H" fetch 2>&1); check "nothing more to do: up to date ($out)" grep -q "up to date" <<<"$out"

echo "== a list whose signature is not good"
# (the lists from here are of a newer source, so the one source rule does not hold them back)
rm -f "$T/state/pending/eutalpha.deb"
list bbbbbbb; sed -i 's/"test"/"tEst"/' "$T/rel/eu-index.json"
out=$("$H" fetch 2>&1); rc=$?
check "is refused, and says so ($out)" [ "$rc" != 0 ]
check "  and stages nothing" test ! -e "$T/state/pending/eutalpha.deb"

echo "== a file that is not the one the list names"
list bbbbbbb; cp "$T/rel/eutalpha_1.0_all.deb" "$T/keep.deb"; mkdeb eutalpha 1.0; echo x >> "$T/rel/eutalpha_1.0_all.deb"
touch -d '2026-06-01 12:00 UTC' "$T/rel/eutalpha_1.0_all.deb"
out=$("$H" fetch 2>&1)
check "is not staged ($(grep -m1 eutalpha <<<"$out"))" test ! -e "$T/state/pending/eutalpha.deb"
cp -p "$T/keep.deb" "$T/rel/eutalpha_1.0_all.deb"

echo "== an older list than the last believed"
list bbbbbbb; old_pub=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["published"])' "$T/rel/eu-index.json")
echo "2099-01-01T00:00:00Z" > "$T/state/fetch/published"
out=$("$H" fetch 2>&1); rc=$?
check "is refused ($out)" [ "$rc" != 0 ]
check "  and stages nothing" test ! -e "$T/state/pending/eutalpha.deb"
echo "$old_pub" > "$T/state/fetch/published"

echo "== switched off"
"$H" fetch off >/dev/null
out=$(EU_FROM_TIMER=1 "$H" fetch 2>&1)
check "the timer's run does nothing ($out)" test ! -e "$T/state/pending/eutalpha.deb"
"$H" fetch on >/dev/null; "$H" fetch >/dev/null 2>&1
check "on again, it fetches" test -f "$T/state/pending/eutalpha.deb"

echo "== what came from the list itself follows the list"
# (installed after the next build was made, and published later: still an update)
mkdir -p "$T/state/public" "$T/state/current"; rm -f "$T/state/pending/"*.deb
echo 1111 > "$T/state/public/eutgamma"; list ccccccc; "$H" fetch >/dev/null 2>&1
check "an app from an earlier list gets the newer list's build, whenever it was installed" test -f "$T/state/pending/eutgamma.deb"
mv "$T/state/pending/eutgamma.deb" "$T/state/current/"; list ddddddd; "$H" fetch >/dev/null 2>&1
check "  and not the same one twice" test ! -e "$T/state/pending/eutgamma.deb"

echo "== get: an app this computer has not"
out=$("$H" get 2>&1); check "without a name it says which there are" grep -q "eutbeta" <<<"$out"
check "  and fetches none" test ! -e "$T/state/pending/eutbeta.deb"
out=$("$H" get eutnothing 2>&1); rc=$?; check "a name not in the list is said ($(grep -m1 eutnothing <<<"$out"))" [ "$rc" != 0 ]
printf '#!/bin/sh\nexit 0\n' > "$T/dpkg-ok"; chmod +x "$T/dpkg-ok"
out=$(EU_UPDATES_DPKG="$T/dpkg-ok" EU_UPDATES_OPT="$T/opt" EU_UPDATES_POLL=1 timeout 60 "$H" get eutbeta 2>&1); rc=$?
check "a named one is fetched and installed ($(tail -1 <<<"$out"))" bash -c "[ $rc = 0 ] && cmp -s '$T/state/current/eutbeta.deb' '$T/rel/eutbeta_1.0_all.deb'"
echo "== get while the daily check is downloading"
rm -f "$T/state/current/eutbeta.deb" "$T/state/pending/eutbeta.deb"
flock "$T/state/fetch/.lock" sleep 3 & held=$!; sleep 0.5
out=$("$H" fetch 2>&1); check "another daily check steps aside" grep -q "already under way" <<<"$out"
out=$(EU_UPDATES_DPKG="$T/dpkg-ok" EU_UPDATES_OPT="$T/opt" EU_UPDATES_POLL=1 timeout 60 "$H" get eutbeta 2>&1); rc=$?; wait $held
check "an app asked for waits and then comes on" bash -c "[ $rc = 0 ] && grep -q Waiting <<<'$(head -1 <<<"$out")' && cmp -s '$T/state/current/eutbeta.deb' '$T/rel/eutbeta_1.0_all.deb'"
"$H" get 'rm -rf' >/dev/null 2>&1; check "a name that is no app's is refused" [ "$?" = 2 ]

echo "== get by name an app this computer built itself"
echo cccccc1 > "$T/state/from/eutdelta"; rm -f "$T/state/public/eutdelta" "$T/state/current/eutdelta.deb"
out=$(EU_UPDATES_DPKG="$T/dpkg-ok" EU_UPDATES_OPT="$T/opt" EU_UPDATES_POLL=1 timeout 60 "$H" get eutdelta 2>&1); rc=$?
check "takes the list's build in its place ($(tail -1 <<<"$out"))" bash -c "[ $rc = 0 ] && cmp -s '$T/state/current/eutdelta.deb' '$T/rel/eutdelta_1.0_all.deb'"

echo "== remove"
printf '#!/bin/sh\necho "$@" >> "%s/asked"\nexit 0\n' "$T" > "$T/dpkg-says"; chmod +x "$T/dpkg-says"
rem() { EU_UPDATES_DPKG="$T/dpkg-says" EU_UPDATES_OPT="$T/opt" timeout 60 "$H" remove "$@" 2>&1; }
out=$(rem eutbeta); rc=$?
check "an app named is taken off with dpkg -r ($(tail -1 <<<"$out"))" bash -c "[ $rc = 0 ] && grep -qx -- '-r eutbeta' '$T/asked'"
check "  never purged" bash -c "! grep -q -- '-P\|purge' '$T/asked'"
check "  and its kept package goes with it" test ! -e "$T/state/current/eutbeta.deb"
: > "$T/asked"; rem euinstaller >/dev/null; r1=$?; rem 'eut beta' >/dev/null; r2=$?; rem firefox >/dev/null; r3=$?; rem euruntime12 >/dev/null; r4=$?
check "euinstaller itself, the shared Java and what is not the family's are refused" bash -c "[ '$r1$r2$r3$r4' = 2222 ] && [ ! -s '$T/asked' ]"

echo "== what the window may ask for as root (do)"
sed "s|^exec /usr/local/sbin/eu-apply-updates|exec echo RUN|" "$here/do" > "$T/do"; chmod +x "$T/do"
may() { [ "$("$T/do" "$@" 2>/dev/null)" = "RUN $*" ]; }; no() { ! "$T/do" "$@" >/dev/null 2>&1; }
check "get and remove with names, fetch on and off" bash -c "$(declare -f may); T='$T'; may get eumeter eutime && may remove eubooks && may fetch on && may fetch off"
check "nothing else: no file, no option, no other word, no empty ask" bash -c "$(declare -f no); T='$T'; no stage /tmp/a.deb && no get && no get /tmp/a.deb && no get --from && no remove 'eu a' && no fetch && no run && no"

echo "== a nudge from a family app (docs/EUINSTALLER.md, \"A nudge from the family\")"
# (eutalpha follows the list and is not on yet: whenever a look is made, it is staged; that is how a look is seen)
N="$T/state/fetch"
# (staged; the run a "get" left going may be putting it on)
looked() { [ -n "$(ls "$T"/state/{pending,work,current}/eutalpha.deb 2>/dev/null)" ]; }
unlooked() { ! looked; }
again() { rm -f "$T"/state/{pending,work,current}/eutalpha.deb; echo 1111 > "$T/state/public/eutalpha"; }
again; rm -f "$N/good" "$N/nudged"; list eeeeeee
out=$("$H" nudge 2>&1)
check "no look has ever gone well: it looks ($(tail -1 <<<"$out"))" looked
check "  and the look that went well is remembered" test -f "$N/good"
again; touch -d '5 hours ago' "$N/nudged"; out=$("$H" nudge 2>&1)   # (the nudge before it is hours old: it is the look that holds this one off)
check "a look less than a day old is fresh: nothing is done ($out)" unlooked
touch -d '23 hours ago' "$N/good"; touch -d '5 hours ago' "$N/nudged"; "$H" nudge >/dev/null 2>&1
check "  23 hours is still fresh" unlooked
touch -d '25 hours ago' "$N/good"; "$H" nudge >/dev/null 2>&1
check "a look a day old: it looks again" looked
again; rm -f "$N/good"; "$H" fetch >/dev/null 2>&1
check "the timer's own look counts as one that went well" test -f "$N/good"
again; rm -f "$N/good"; EU_UPDATES_DPKG="$T/dpkg-ok" EU_UPDATES_OPT="$T/opt" EU_UPDATES_POLL=1 timeout 60 "$H" get eutbeta >/dev/null 2>&1
check "  an app got by name does not: the daily look was not made" test ! -e "$N/good"
echo "-- a look that failed is not a fresh one"
again; touch -d '3 days ago' "$N/good"; rm -f "$N/nudged"; was=$(stat -c %Y "$N/good")
cp "$T/rel/eu-index.json" "$T/index.keep"; sed -i 's/"test"/"tEst"/' "$T/rel/eu-index.json"
out=$("$H" nudge 2>&1); rc=$?
check "the list is not believed: the nudge says so ($(tail -1 <<<"$out"))" [ "$rc" != 0 ]
check "  the time of the last good look has not moved" [ "$(stat -c %Y "$N/good")" = "$was" ]
cp "$T/index.keep" "$T/rel/eu-index.json"
out=$("$H" nudge 2>&1)
check "the next nudge within the hour is not taken ($out)" unlooked
touch -d '61 minutes ago' "$N/nudged"; out=$("$H" nudge 2>&1)
check "  after the hour it is, and looks: the failed look held nothing back ($(tail -1 <<<"$out"))" looked
# (the list is good and a file it names is not the one that comes: the look did not go well either)
again; touch -d '3 days ago' "$N/good"; rm -f "$N/nudged"; was=$(stat -c %Y "$N/good")
cp -p "$T/rel/eutalpha_1.0_all.deb" "$T/keep.deb"; echo x >> "$T/rel/eutalpha_1.0_all.deb"
out=$("$H" nudge 2>&1); rc=$?
check "a download that is not the list's file: no good look either ($(grep -m1 eutalpha <<<"$out"))" eval '[ "$rc" != 0 ] && unlooked && [ "$(stat -c %Y "$N/good")" = "$was" ]'
cp -p "$T/keep.deb" "$T/rel/eutalpha_1.0_all.deb"
echo "-- what a nudge can never do"
again; touch -d '3 days ago' "$N/good"; rm -f "$N/nudged"; "$H" fetch off >/dev/null
out=$("$H" nudge 2>&1)
check "fetching switched off stays off ($out)" eval 'unlooked && test -e "$T/state/fetch.off"'
"$H" fetch on >/dev/null 2>&1; again
touch -d 'tomorrow' "$N/good"; rm -f "$N/nudged"; "$H" nudge >/dev/null 2>&1
check "a time ahead of the clock holds nothing back" looked
again; touch -d '3 days ago' "$N/good"; rm -f "$N/nudged"; "$H" nudge eutbeta --from abc /tmp/x.deb >/dev/null 2>&1
check "it takes no word from anyone: an app or a file named changes nothing" eval 'looked && ! test -e "$T/state/pending/eutbeta.deb"'
out=$(env -u EU_UPDATES_STATE "$H" nudge 2>&1); rc=$?
check "a person's own program cannot run it by hand ($out)" eval '[ "$rc" = 1 ] && grep -q "the system runs this" <<<"$out"'
if command -v systemd-socket-activate >/dev/null; then
  echo "-- through a socket, as systemd hands it over (Accept=yes)"
  again; touch -d '3 days ago' "$N/good"; rm -f "$N/nudged"
  systemd-socket-activate -l "$T/nudge.sock" --accept $(env | sed -n 's/^\(EU_UPDATES_[A-Z]*\)=.*/-E \1/p') "$H" nudge >"$T/sock.out" 2>&1 & sa=$!
  for _ in $(seq 50); do [ -S "$T/nudge.sock" ] && break; sleep 0.1; done
  knock() { python3 -I -c 'import socket,sys; s=socket.socket(socket.AF_UNIX); s.connect(sys.argv[1]); s.send(b"get eutbeta\n"); s.close()' "$T/nudge.sock"; }
  knock; for _ in $(seq 100); do looked && break; sleep 0.1; done
  check "a connection brings the look about ($(tail -1 "$T/sock.out"))" looked
  check "  and what the connection said is read by nobody" test ! -e "$T/state/pending/eutbeta.deb"
  for _ in $(seq 50); do [ -f "$N/good" ] && [ "$(stat -c %Y "$N/good")" -gt "$(date -d '1 hour ago' +%s)" ] && break; sleep 0.1; done
  again; for _ in 1 2 3 4 5; do knock; done; sleep 1.5
  check "five more connections, the look being fresh: nothing" unlooked
  kill $sa 2>/dev/null; wait $sa 2>/dev/null
else echo "  (systemd-socket-activate is not here: the socket was not tried)"; fi
"$H" fetch >/dev/null 2>&1

echo "== nothing left in the download folder"
check "no part files" bash -c "! ls '$T/state/fetch/'*.part '$T/state/fetch/'*.deb >/dev/null 2>&1"

echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
