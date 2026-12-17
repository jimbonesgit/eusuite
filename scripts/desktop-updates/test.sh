#!/usr/bin/env bash
# Tests eu-apply-updates on a throwaway tree, as an ordinary user, with no
# root and nothing of the real computer touched: its own dpkg database
# (dpkg --root), its own /opt, its own staging and /run folders, made-up
# packages "eut…" whose program is a small script. ~1 min.
#
#   scripts/desktop-updates/test.sh        (keeps nothing; KEEP=1 keeps the tree)
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
H="$here/eu-apply-updates"
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-updates-test.XXXXXX")
R="$T/root"; OPT="$R/opt"
mkdir -p "$R/var/lib/dpkg/"{info,updates,triggers} "$T/debs" "$T/home" "$T/xdg"
touch "$R/var/lib/dpkg/status"
# Everything started here: private HOME and runtime dir, no session bus, no display.
export HOME="$T/home" XDG_RUNTIME_DIR="$T/xdg"
unset DBUS_SESSION_BUS_ADDRESS DISPLAY WAYLAND_DISPLAY
export EU_UPDATES_STATE="$T/state" EU_UPDATES_OPT="$OPT" EU_UPDATES_RUN="$T/run" EU_UPDATES_POLL=0.3
DPKG_REAL="dpkg --force-not-root --root=$R --force-script-chrootless --log=$T/dpkg.log"
export EU_UPDATES_DPKG="$DPKG_REAL"
# a slow dpkg (the long unpack of a big .deb), to look in while it runs
cat > "$T/slowdpkg" <<EOF
#!/bin/sh
case " \$* " in *" -i "*) sleep \${SLOW:-3} ;; esac
exec $DPKG_REAL "\$@"
EOF
chmod +x "$T/slowdpkg"

PIDS=()
cleanup() {
  local p; for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null; done
  pkill -f "^/bin/sh $OPT/" 2>/dev/null   # only this tree's made-up programs
  [ "${KEEP:-0}" = 1 ] && echo "kept: $T" || rm -rf "$T"
}
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
check() { local what="$1"; shift; if "$@"; then ok "$what"; else bad "$what"; fi; }
wait_for() { local n=0; until eval "$1"; do n=$((n+1)); [ $n -gt $((${2:-20}*10)) ] && return 1; sleep 0.1; done; }

mkdeb() { # mkdeb <pkg> <ver> [postinst-fails] [extra path]
  local p="$1" v="$2" d="$T/build/$1-$2"
  rm -rf "$d"; mkdir -p "$d/DEBIAN" "$d/opt/$p/bin"
  printf 'Package: %s\nVersion: %s\nArchitecture: all\nMaintainer: test <t@example.invalid>\nDescription: throwaway\n' "$p" "$v" > "$d/DEBIAN/control"
  cat > "$d/opt/$p/bin/$p" <<EOF
#!/bin/sh
[ "\$1" = --run ] && while :; do sleep 0.2; done
echo "$p $v"
EOF
  chmod 755 "$d/opt/$p/bin/$p"
  [ "${3:-}" = fail ] && { printf '#!/bin/sh\necho "postinst fails on purpose"; exit 1\n' > "$d/DEBIAN/postinst"; chmod 755 "$d/DEBIAN/postinst"; }
  [ -n "${4:-}" ] && { mkdir -p "$d/$(dirname "$4")"; echo x > "$d/$4"; }
  dpkg-deb --root-owner-group -b "$d" "$T/debs/$p-$v.deb" >/dev/null
  echo "$T/debs/$p-$v.deb"
}
ver_of() { $DPKG_REAL -s "$1" 2>/dev/null | sed -n 's/^Version: //p'; }
st() { cut -d' ' -f1 "$T/state/status/$1" 2>/dev/null; }
run_bg() { "$H" run >>"$T/helper.out" 2>&1 & HP=$!; PIDS+=("$HP"); }
start_app() { "$OPT/$1/bin/$1" --run & AP=$!; PIDS+=("$AP"); }

echo "1. not running: installed at once"
"$H" stage "$(mkdeb eut 1)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1
check "installed v1" [ "$(ver_of eut)" = 1 ]
check "status installed" [ "$(st eut)" = installed ]
check "program is v1" [ "$("$OPT/eut/bin/eut")" = "eut 1" ]
check "pending empty" [ -z "$(ls "$T/state/pending")" ]

echo "2. running: left alone, newest of two stagings applied at close"
start_app eut; sleep 0.3
"$H" stage "$(mkdeb eut 2)" >/dev/null
run_bg
check "waits while running" wait_for '[ "$(st eut)" = waiting ]' 5
sleep 1
check "running app's files untouched" [ "$(ver_of eut)" = 1 ]
check "no shim while it runs" bash -c "! grep -q EU-UPDATE-SHIM '$OPT/eut/bin/eut'"
"$H" stage "$(mkdeb eut 3)" >/dev/null
sleep 1
check "still untouched after a 2nd staging" [ "$(ver_of eut)" = 1 ]
kill "$AP"; wait "$AP" 2>/dev/null
check "applied once it closed" wait_for '[ "$(ver_of eut)" = 3 ]' 10
wait "$HP"
check "newest wins (2 never installed)" bash -c "! grep -Eq 'status installed eut(:all)? 2$' '$T/dpkg.log'"
check "helper exited when nothing waits" bash -c "! kill -0 $HP 2>/dev/null"

echo "3. started during the update: waits, then the NEW version starts"
export EU_UPDATES_DPKG="$T/slowdpkg"; export SLOW=3
"$H" stage "$(mkdeb eut 4)" >/dev/null
run_bg
check "shim in place while dpkg runs" wait_for "grep -q EU-UPDATE-SHIM '$OPT/eut/bin/eut'" 5
out=$("$OPT/eut/bin/eut")
check "a start during the update got the new version ($out)" [ "$out" = "eut 4" ]
wait "$HP"
check "no shim left" bash -c "! grep -q EU-UPDATE-SHIM '$OPT/eut/bin/eut'"
export EU_UPDATES_DPKG="$DPKG_REAL"

echo "4. a failed update: the old version is put back, the deb and its log kept"
"$H" stage "$(mkdeb eut 5 fail)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1
check "status failed" [ "$(st eut)" = failed ]
check "old version installed and configured" bash -c "[ '$(ver_of eut)' = 4 ] && $DPKG_REAL -s eut | grep -q 'install ok installed'"
check "old program starts" [ "$("$OPT/eut/bin/eut")" = "eut 4" ]
check "failed deb kept" [ -f "$T/state/failed/eut.deb" ]
check "readable log says why" grep -q "postinst fails on purpose" "$T/state/failed/eut.log"
check "not retried by itself" [ -z "$(ls "$T/state/pending")" ]

echo "5. failure while unpacking, with no earlier copy kept"
mkdeb euother 1 "" opt/common/f >/dev/null; $DPKG_REAL -i "$T/debs/euother-1.deb" >/dev/null
"$H" stage "$(mkdeb euthree 1 "" opt/common/f)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1
check "status failed" [ "$(st euthree)" = failed ]
check "other package untouched" [ "$(ver_of euother)" = 1 ]
check "log names the conflict" grep -q "trying to overwrite" "$T/state/failed/euthree.log"

echo "6. dpkg busy (the system's own updates): waits for it, then installs"
python3 - "$R/var/lib/dpkg/lock-frontend" <<'PY' &
import fcntl, sys, time
f = open(sys.argv[1], "a"); fcntl.lockf(f, fcntl.LOCK_EX); time.sleep(7)
PY
LP=$!; PIDS+=("$LP"); sleep 0.5
"$H" stage "$(mkdeb eut 6)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1
check "installed after the lock was let go" [ "$(ver_of eut)" = 6 ]
wait "$LP" 2>/dev/null

echo "7. power cut in the middle of an update, then a boot"
export EU_UPDATES_DPKG="$T/slowdpkg"; export SLOW=4
"$H" stage "$(mkdeb eut 7)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1 & HP=$!
wait_for "grep -q EU-UPDATE-SHIM '$OPT/eut/bin/eut'" 5
pkill -9 -P "$HP"; kill -9 "$HP"; wait "$HP" 2>/dev/null; pkill -9 -f "^/bin/sh $T/slowdpkg" 2>/dev/null
rm -rf "$T/run"              # /run is empty after a reboot
out=$("$OPT/eut/bin/eut" 2>&1); rc=$?
check "a start before the boot's update finishes refuses, never loops (rc $rc)" [ "$rc" = 75 ]
export EU_UPDATES_DPKG="$DPKG_REAL"
"$H" run >>"$T/helper.out" 2>&1
check "the boot's run finished it: v7" [ "$(ver_of eut)" = 7 ]
check "program is v7" [ "$("$OPT/eut/bin/eut")" = "eut 7" ]

echo "8. shut down while updating: the update is finished first"
export EU_UPDATES_DPKG="$T/slowdpkg"; export SLOW=3
"$H" stage "$(mkdeb eut 8)" >/dev/null
run_bg
wait_for '[ "$(st eut)" = applying ]' 5
kill -TERM "$HP"
wait "$HP"
check "finished the update before stopping" [ "$(ver_of eut)" = 8 ]
check "status installed" [ "$(st eut)" = installed ]
export EU_UPDATES_DPKG="$DPKG_REAL"

echo "9. a program seen by its file only (renamed process, like an office kit)"
d=$(mkdeb euexe 1); $DPKG_REAL -i "$d" >/dev/null
cp /bin/bash "$OPT/euexe/bin/kit"
(exec -a kitprocess "$OPT/euexe/bin/kit" -c 'while :; do sleep 0.2; done') & KP=$!; PIDS+=("$KP"); sleep 0.3
"$H" stage "$(mkdeb euexe 2)" >/dev/null
run_bg
check "waits" wait_for '[ "$(st euexe)" = waiting ]' 5
kill "$KP"; wait "$KP" 2>/dev/null
wait "$HP"
check "applied after it ended" [ "$(ver_of euexe)" = 2 ]

echo "10. renamed app: the old package goes once neither is running"
mkdeb euold 1 >/dev/null; $DPKG_REAL -i "$T/debs/euold-1.deb" >/dev/null
start_app euold; sleep 0.3
"$H" stage "$(mkdeb eunew 1)" --also-remove euold >/dev/null
run_bg
check "waits while the OLD one runs" wait_for '[ "$(st eunew)" = waiting ]' 5
kill "$AP"; wait "$AP" 2>/dev/null; wait "$HP"
check "new installed" [ "$(ver_of eunew)" = 1 ]
check "old removed" [ -z "$(ver_of euold)" ]

echo "11. refuses what it is not for"
mkdir -p "$T/build/x/DEBIAN"; printf 'Package: notours\nVersion: 1\nArchitecture: all\nMaintainer: t <t@e.invalid>\nDescription: x\n' > "$T/build/x/DEBIAN/control"
dpkg-deb --root-owner-group -b "$T/build/x" "$T/debs/notours.deb" >/dev/null
check "stage refuses a non-eu package" bash -c "! '$H' stage '$T/debs/notours.deb' 2>/dev/null"
head -c $(( $(stat -c %s "$T/debs/eut-8.deb") - 60 )) "$T/debs/eut-8.deb" > "$T/debs/broken.deb"
check "stage refuses a damaged deb" bash -c "! '$H' stage '$T/debs/broken.deb' 2>/dev/null"
cp "$T/debs/notours.deb" "$T/state/pending/eufake.deb"
"$H" run >>"$T/helper.out" 2>&1
check "run refuses a deb whose name is not its package" [ -f "$T/state/failed/eufake.deb" ]
check "status lists apps" bash -c "'$H' status eut | grep -q '^eut installed 8 '"

echo "12. the Java the apps share (docs/SHARED_RUNTIME.md)"
mkrt() { mkdeb "euruntime$1" 1 "" "opt/euruntime/$1/java" >/dev/null; rm -rf "$T/build/euruntime$1-1/opt/euruntime$1"
  echo "java $1" > "$T/build/euruntime$1-1/opt/euruntime/$1/java"; dpkg-deb --root-owner-group -b "$T/build/euruntime$1-1" "$T/debs/euruntime$1-1.deb" >/dev/null; echo "$T/debs/euruntime$1-1.deb"; }
needs() { # needs <pkg> <ver> <runtime>: a .deb that needs that runtime
  mkdeb "$1" "$2" >/dev/null; echo "Depends: euruntime$3" >> "$T/build/$1-$2/DEBIAN/control"
  dpkg-deb --root-owner-group -b "$T/build/$1-$2" "$T/debs/$1-$2.deb" >/dev/null; echo "$T/debs/$1-$2.deb"; }
"$H" stage "$(needs euaa 1 11aa)" >/dev/null; "$H" run >>"$T/helper.out" 2>&1
check "an app whose runtime is not there is not touched" [ -z "$(ver_of euaa)" ]
check "and it is said" [ "$(st euaa)" = failed ]
"$H" stage "$(needs euaa 1 11aa)" >/dev/null; "$H" stage "$(needs eubb 1 11aa)" >/dev/null; "$H" stage "$(mkrt 11aa)" >/dev/null
"$H" run >>"$T/helper.out" 2>&1
check "the runtime goes on before the apps" [ "$(ver_of euaa)$(ver_of eubb)$(ver_of euruntime11aa)" = 111 ]
was=$(stat -c %i "$OPT/euruntime/11aa/java")
"$H" stage "$T/debs/euruntime11aa-1.deb" >/dev/null; "$H" run >>"$T/helper.out" 2>&1
check "one that is there is never written again" [ "$(stat -c %i "$OPT/euruntime/11aa/java")" = "$was" ]
start_app eubb; sleep 0.3
"$H" stage "$(mkrt 22bb)" >/dev/null; "$H" stage "$(needs euaa 2 22bb)" >/dev/null; "$H" stage "$(needs eubb 2 22bb)" >/dev/null
run_bg
check "the app at rest moves to the new runtime" wait_for '[ "$(ver_of euaa)" = 2 ]' 8
check "the running one keeps the old" [ -f "$OPT/euruntime/11aa/java" ]
kill "$AP"; wait "$AP" 2>/dev/null; wait "$HP"
check "once it has moved too, the old one is taken off" [ "$(ver_of eubb)" = 2 ] && check "(gone)" [ ! -e "$OPT/euruntime/11aa/java" ]
check "the one in use stays" [ -f "$OPT/euruntime/22bb/java" ]
"$H" stage "$(mkdeb euaa 3)" >/dev/null; "$H" stage "$(mkdeb eubb 3)" >/dev/null; "$H" run >>"$T/helper.out" 2>&1
check "with no app left that needs one, none stays" [ -z "$(ver_of euruntime22bb)" ]

echo; echo "passed $pass, failed $fail"
[ "$fail" = 0 ]
