#!/usr/bin/env bash
# "A nudge from the family" on an emulator in airplane mode (docs/EUINSTALLER.md): euinstaller put on and never opened,
# then eumusic opened; two more apps, each seen to start with the nudge in it and to reach euinstaller; Force stop;
# "Update by itself" off; a stranger; euinstaller not on the phone; and whether a start costs more.
# Debug builds (signed alike, so the family's door opens). Nothing is pressed: apps are
# started with "am start" and looked at with dumpsys. Nothing is fetched: there is no network, and the one check that
# is made to run is pointed at an address on the emulator itself where nothing listens.
#
#   scripts/gb :euinstaller:assembleDebug :eumusic:assembleDebug :eucalendar:assembleDebug :eureferences:assembleDebug
#   scripts/eu-run --alone --mem 9G --hours 1 euinstaller-nudge -- euinstaller/tests/nudge.sh [<folder for pictures>]
#
# EU_WITHOUT=<an eumusic debug apk built with the line "EuNudge.atStart" taken out of eu-seam's EuFamilyProvider>:
# the starts of the two are then timed against each other (which is why it runs --alone); without it that part is left out.
set -uo pipefail
cd "$(dirname "$0")/../.."
SDK=~/Android/Sdk; ADB=$SDK/platform-tools/adb; export ANDROID_SERIAL=emulator-5596
I=com.eumeter.euinstaller; M=com.eumeter.eumusic
APP=${EU_APP:-euinstaller/build/outputs/apk/debug/euinstaller-debug.apk}; WITH=${EU_WITH:-eumusic/build/outputs/apk/debug/eumusic-debug.apk}; WITHOUT=${EU_WITHOUT:-}
# two more apps that ask nothing at their first start: "<package>=<apk>", by spaces
MORE=${EU_MORE:-com.eumeter.eucalendar=eucalendar/build/outputs/apk/debug/eucalendar-debug.apk com.eumeter.eureferences=eureferences/build/outputs/apk/debug/eureferences-debug.apk}
OWN=""; S=${1:-}; [ -n "$S" ] || { S=$(mktemp -d "${TMPDIR:-/tmp}/euinstaller-nudge.XXXXXX"); OWN=1; }; mkdir -p "$S/walk"
for f in "$APP" "$WITH" ${WITHOUT:+"$WITHOUT"} $(for m in $MORE; do echo "${m#*=}"; done); do [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }; done
EMU=""; cleanup() { if [ -n "$EMU" ]; then "$ADB" emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi; [ -z "$OWN" ] || rm -rf "$S"; }
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
check() { local what="$1"; shift; if "$@"; then ok "$what"; else bad "$what"; fi; }
sh() { "$ADB" shell "$@" 2>&1 | tr -d '\r'; }

"$SDK/emulator/emulator" -avd Pixel_8 -memory 4096 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only -port 5596 >"$S/walk/emu.log" 2>&1 & EMU=$!
"$ADB" wait-for-device
for i in $(seq 1 200); do [ "$(sh getprop sys.boot_completed)" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh "$ANDROID_SERIAL" || exit 1
sh settings put global package_verifier_enable 0 >/dev/null; sh settings put global verifier_verify_adb_installs 0 >/dev/null
sh settings put global hide_error_dialogs 1 >/dev/null
echo "Android $(sh getprop ro.build.version.release), level $(sh getprop ro.build.version.sdk)"
for p in $M $I $(for m in $MORE; do echo "${m%%=*}"; done); do "$ADB" uninstall $p >/dev/null 2>&1; done

stopped() { sh dumpsys package "$1" | grep -m1 -o 'stopped=[a-z]*'; }
jobs_of() { sh dumpsys jobscheduler | grep "JOB #" | grep " $I/" | tee -a "$S/walk/jobs.txt" | sed -E 's/.*JOB [^:]*\/([0-9]+):.*/\1/' | sort -u | tr '\n' ' '; }
prefs() { sh run-as $I cat shared_prefs/euinstaller.xml; }
pref() { prefs | sed -n "s/.*name=\"$1\" value=\"\([^\"]*\)\".*/\1/p" | head -1; }
mark() { sh run-as ${1:-$M} ls no_backup/eu-nudge 2>/dev/null | grep -c '^no_backup/eu-nudge$'; }
unmark() { sh run-as ${1:-$M} rm -f no_backup/eu-nudge >/dev/null; }
# an app's first page, by its name (2026-12-27, Android 17: "am start -p <package>" with no name was answered -91,
# not resolved, every time, and the first walk saw no app start at all). What Android answered is kept in starts.txt.
page() { local c; c=$(sh dumpsys package "$1" | grep -A1 'android.intent.action.MAIN:' | sed -n 2p | awk '{print $2}'); case "$c" in "$1"/*) echo "$c" ;; *) echo "$1/.MainActivity" ;; esac; }
start_app() { sh am start -W -n "$(page "$1")" -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tee -a "$S/walk/starts.txt"; }
open_app() { sh am force-stop $1 >/dev/null; sleep 1; start_app $1 >/dev/null; }
open_music() { open_app $M; }
focus() { sh dumpsys window | grep -m1 mCurrentFocus; }
# Android's own "Pixel Launcher isn't responding" (a slow emulator just booted) stands in front of everything and is
# never pressed here: the launcher is ended instead, which takes the box away, and Android starts it again behind.
calm() { case "$(focus)" in *"Not Responding: com.google.android.apps.nexuslauncher"*) echo "  (the launcher was not answering: ended, Android starts it again)"; sh am force-stop com.google.android.apps.nexuslauncher >/dev/null; sleep 5 ;; esac; }
infront() { local i; for i in 1 2 3; do scripts/emu-front.sh "$ANDROID_SERIAL" "$1" 40 >/dev/null 2>&1 && return 0; calm; done; echo "  in front: $(focus)"; return 1; }
# nothing of [package] fell over or stopped answering since the log was last emptied
quiet() { sh logcat -d > "$S/walk/log-$1.txt"; ! grep -E "FATAL EXCEPTION|ANR in $1|Process: $1|Force finishing activity $1" "$S/walk/log-$1.txt" | grep -q .; }
# euinstaller's time of the last nudge taken, set far back (it is stopped for it: its settings are read anew when it starts)
# (the whole line is one word for adb: the phone's shell reads the quotes itself. 2026-12-27: sent as separate words the
# sed lost its quotes, changed nothing, and nine lines of the walk judged a time that had never been set back)
set_back() { sh "run-as $I sed -i 's/name=\"nudged\" value=\"[0-9]*\"/name=\"nudged\" value=\"1000\"/' shared_prefs/euinstaller.xml" >/dev/null; [ "$(pref nudged)" = 1000 ] || echo "  (THE TIME OF THE LAST NUDGE COULD NOT BE SET BACK: $(pref nudged))"; }
forget_nudge() { sh am force-stop $I >/dev/null; sleep 1; set_back; }
snap() { "$ADB" exec-out screencap -p > "$S/walk/$1.png" 2>/dev/null; }

# the home screen stands and answers, three looks in a row, before anything is put on (at most five minutes)
n=0; for i in $(seq 60); do calm; case "$(focus)" in *nexuslauncher/*) n=$((n+1)) ;; *) n=0 ;; esac; [ $n = 3 ] && break; sleep 5; done
[ $n = 3 ] || { echo "NOT RUN: the emulator's home screen never stood still ($(focus))"; exit 1; }

echo "== euinstaller put on and never opened; eumusic is opened"
"$ADB" install "$APP" >/dev/null && "$ADB" install "$WITH" >/dev/null || { echo "NOT RUN: could not install"; exit 1; }
sleep 20; calm
check "euinstaller is stopped, as Android leaves an app never started ($(stopped $I))" [ "$(stopped $I)" = "stopped=true" ]
check "  and has no job ($(jobs_of))" [ -z "$(jobs_of)" ]
# (what Android lets eumusic see: kept for reading, whatever comes of it)
sh dumpsys package queries > "$S/walk/queries.txt"
sh logcat -c >/dev/null
t0=$(date +%s); open_music; at=""
check "eumusic is in front" infront $M
for i in $(seq 90); do [ "$(stopped $I)" = "stopped=false" ] && { at=$(( $(date +%s) - t0 )); break; }; sleep 1; done
for i in $(seq 30); do [ -n "$(pref nudged)" ] && break; sleep 1; done   # (started is seen a moment before it has written the time)
snap 1-eumusic
if [ -n "$at" ]; then ok "euinstaller, never opened, was started by eumusic's nudge, $at seconds after eumusic was asked to open"
else
  bad "euinstaller was NOT started within 90 seconds of eumusic opening ($(stopped $I)). What Android did is in $S/walk/not-started.txt"
  { echo "eumusic's own time of a nudge (1: it saw euinstaller and asked): $(mark)"; sh logcat -d | grep -iE "euinstaller|eu-seam|eu-nudge|ContentProvider|Permission Denial|BLOCKED|visib" | tail -80; } > "$S/walk/not-started.txt"
fi
check "  not before the ten seconds were over (the start does not carry it)" [ "${at:-0}" -ge 9 ]
check "  nothing of eumusic fell over" quiet $M
j=$(jobs_of)
check "  its daily job is set (1) and the nudged check waits for a network (2): jobs $j" [ "$j" = "1 2 " ]
n1=$(pref nudged)
check "  euinstaller kept the time of the nudge ($n1)" [ -n "$n1" ]
check "  no daily check is counted as done (none ran: there is no network)" [ -z "$(pref daily)" ]
check "  eumusic kept its own time, so it SAW euinstaller, with no <queries> line naming it" [ "$(mark)" = 1 ]
check "  what is in front is eumusic, nothing came forward ($(sh dumpsys window | grep -m1 mCurrentFocus | grep -o 'com[^ }]*'))" bash -c "$ADB shell dumpsys window | grep -m1 mCurrentFocus | grep -q $M/"
check "  no notification from euinstaller" bash -c "! $ADB shell dumpsys notification --noredact | grep -q 'pkg=$I'"

echo "== opened again, and again"
open_music; sleep 16
check "eumusic within its six hours: euinstaller is not asked again (the time is still $n1)" [ "$(pref nudged)" = "$n1" ]
unmark; open_music; sleep 16
check "eumusic's time forgotten: it asks, and euinstaller takes one an hour (still $n1)" eval '[ "$(pref nudged)" = "$n1" ] && [ "$(mark)" = 1 ]'

echo "== two more apps, each started with the nudge in it"
for m in $MORE; do
  P=${m%%=*}; "$ADB" install "${m#*=}" >/dev/null || { bad "$P could not be installed"; continue; }
  forget_nudge; sh logcat -c >/dev/null
  open_app $P
  check "$P is in front" infront $P
  for i in $(seq 60); do [ "$(pref nudged)" != 1000 ] && [ -n "$(pref nudged)" ] && break; sleep 1; done
  snap "more-${P##*.}"
  check "  it runs ($(sh pidof $P)), and nothing of it fell over" eval '[ -n "$(sh pidof $P)" ] && quiet $P'
  check "  it saw euinstaller and kept its own time" [ "$(mark $P)" = 1 ]
  check "  its nudge reached euinstaller, stopped a moment before, and was taken ($(stopped $I); nudged $(pref nudged))" eval '[ "$(stopped $I)" = "stopped=false" ] && [ "$(pref nudged)" != 1000 ] && [ -n "$(pref nudged)" ]'
  check "  in front is still $P" infront $P
  sh am force-stop $P >/dev/null
done
n1=$(pref nudged)

echo "== the nudged check runs and fails (no network)"
# (a debug build is pointed at an address on the emulator itself where nothing listens, so that even with a network it could ask nobody)
sh am broadcast -n $I/.TestList --es url "http://127.0.0.1:1/eu-index.json" >/dev/null; sleep 1
sh cmd jobscheduler run -f $I 2 >/dev/null; sleep 25
r=$(prefs | sed -n 's/.*name="result">\(.*\)<\/string>.*/\1/p')
check "it could not read the list ($r)" grep -q "could not be read" <<<"$r"
check "  and is not counted as a good one" [ -z "$(pref daily)" ]

echo "== Force stop (what Android or a battery manager does), then eumusic is opened"
sh am force-stop $I >/dev/null; sleep 2
check "euinstaller is stopped and its jobs are gone ($(stopped $I); jobs: $(jobs_of))" eval '[ "$(stopped $I)" = "stopped=true" ] && [ -z "$(jobs_of)" ]'
unmark; open_music; sleep 16
check "a nudge within the hour starts it again and its daily job is set again ($(stopped $I); jobs: $(jobs_of))" eval '[ "$(stopped $I)" = "stopped=false" ] && grep -q "1 " <<<"$(jobs_of)"'

echo "== Update by itself switched off"
sh am broadcast -n $I/.TestList --es url "http://127.0.0.1:1/eu-index.json" --ez auto false >/dev/null; sleep 2
forget_nudge
unmark; open_music; sleep 16
check "a nudge sets no job and takes nothing (jobs: $(jobs_of); nudged $(pref nudged))" eval '[ -z "$(jobs_of)" ] && [ "$(pref nudged)" = 1000 ]'

echo "== a stranger"
out=$(sh content call --uri content://$I.family --method nudge)
check "the shell, which is not the family, is refused at the door ($(head -c 90 <<<"$out"))" grep -qi "Permission Denial\|SecurityException" <<<"$out"

echo "== euinstaller not on the phone"
"$ADB" uninstall $I >/dev/null; unmark; sh logcat -c >/dev/null
open_music; sleep 16; snap 2-alone
check "eumusic is in front" infront $M
check "eumusic runs as ever ($(sh pidof $M))" [ -n "$(sh pidof $M)" ]
check "  keeps no time of a nudge it did not make" [ "$(mark)" = 0 ]
check "  and nothing of it fell over" bash -c "! $ADB logcat -d | grep -q 'FATAL EXCEPTION'"
check "  in front is eumusic" bash -c "$ADB shell dumpsys window | grep -m1 mCurrentFocus | grep -q $M/"

[ -n "$WITHOUT" ] || { echo; echo "(no EU_WITHOUT: the starts were not timed)"; echo "$pass passed, $fail failed"; [ "$fail" = 0 ]; exit; }
echo "== does a start cost more? (cold starts of eumusic, Android's own TotalTime, ms; this job runs alone)"
"$ADB" install "$APP" >/dev/null
times() { # times <apk> <n>
  "$ADB" install -r "$1" >/dev/null; local i t
  for i in 1 2 3; do open_app $M; sleep 1; done
  for i in $(seq "$2"); do
    sh am force-stop $M >/dev/null; sleep 1
    t=$(start_app $M | sed -n 's/^TotalTime: //p'); echo -n "$t "
  done
}
median() { tr ' ' '\n' | grep . | sort -n | awk '{a[NR]=$1} END {print (NR%2)?a[(NR+1)/2]:int((a[NR/2]+a[NR/2+1])/2)}'; }
a1=$(times "$WITHOUT" 12); b1=$(times "$WITH" 12); a2=$(times "$WITHOUT" 12); b2=$(times "$WITH" 12)
echo "  without the nudge: $a1| $a2"; echo "  with the nudge:    $b1| $b2"
ma=$(echo "$a1 $a2" | median); mb=$(echo "$b1 $b2" | median)
check "every one of the 48 starts was timed" [ "$(echo "$a1 $a2 $b1 $b2" | wc -w)" = 48 ]
echo "  median without: $ma ms; with: $mb ms"
check "the start is not slower by more than a twentieth (without $ma, with $mb)" eval '[ "${ma:-0}" -gt 0 ] && [ "$mb" -le $((ma + ma / 20 + 5)) ]'

echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
