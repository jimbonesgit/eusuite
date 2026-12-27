#!/usr/bin/env bash
# "A nudge from the family" on an emulator in airplane mode (docs/EUINSTALLER.md): euinstaller put on and never opened,
# then eumusic opened; Force stop; "Update by itself" off; a stranger; euinstaller not on the phone; and whether a
# start costs more. Debug builds of both (signed alike, so the family's door opens). Nothing is pressed: apps are
# started with "am start" and looked at with dumpsys. Nothing is fetched: there is no network, and the one check that
# is made to run is pointed at an address on the emulator itself where nothing listens.
#
#   scripts/gb :euinstaller:assembleDebug :eumusic:assembleDebug
#   scripts/eu-run --alone --mem 9G --hours 1 euinstaller-nudge -- euinstaller/tests/nudge.sh [<folder for pictures>]
#
# EU_WITHOUT=<an eumusic debug apk built with the line "EuNudge.atStart" taken out of eu-seam's EuFamilyProvider>:
# the starts of the two are then timed against each other (which is why it runs --alone); without it that part is left out.
set -uo pipefail
cd "$(dirname "$0")/../.."
SDK=~/Android/Sdk; ADB=$SDK/platform-tools/adb; export ANDROID_SERIAL=emulator-5596
I=com.eumeter.euinstaller; M=com.eumeter.eumusic
APP=${EU_APP:-euinstaller/build/outputs/apk/debug/euinstaller-debug.apk}; WITH=${EU_WITH:-eumusic/build/outputs/apk/debug/eumusic-debug.apk}; WITHOUT=${EU_WITHOUT:-}
OWN=""; S=${1:-}; [ -n "$S" ] || { S=$(mktemp -d "${TMPDIR:-/tmp}/euinstaller-nudge.XXXXXX"); OWN=1; }; mkdir -p "$S/walk"
for f in "$APP" "$WITH" ${WITHOUT:+"$WITHOUT"}; do [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }; done
EMU=""; cleanup() { if [ -n "$EMU" ]; then "$ADB" emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi; [ -z "$OWN" ] || rm -rf "$S"; }
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
check() { local what="$1"; shift; if "$@"; then ok "$what"; else bad "$what"; fi; }
sh() { "$ADB" shell "$@" 2>&1 | tr -d '\r'; }

"$SDK/emulator/emulator" -avd Pixel_8 -memory 6144 -no-window -no-audio -no-boot-anim -no-snapshot-save -read-only -port 5596 >"$S/walk/emu.log" 2>&1 & EMU=$!
"$ADB" wait-for-device
for i in $(seq 1 200); do [ "$(sh getprop sys.boot_completed)" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh "$ANDROID_SERIAL" || exit 1
sh settings put global package_verifier_enable 0 >/dev/null; sh settings put global verifier_verify_adb_installs 0 >/dev/null
sh settings put global hide_error_dialogs 1 >/dev/null
echo "Android $(sh getprop ro.build.version.release), level $(sh getprop ro.build.version.sdk)"
for p in $M $I; do "$ADB" uninstall $p >/dev/null 2>&1; done

stopped() { sh dumpsys package "$1" | grep -m1 -o 'stopped=[a-z]*'; }
jobs_of() { sh dumpsys jobscheduler | grep -oE "JOB #u0a[0-9]+/[0-9]+: [0-9a-f]+ $I" | sed -E 's/.*\/([0-9]+):.*/\1/' | sort -u | tr '\n' ' '; }
prefs() { sh run-as $I cat shared_prefs/euinstaller.xml; }
pref() { prefs | sed -n "s/.*name=\"$1\" value=\"\([^\"]*\)\".*/\1/p" | head -1; }
mark() { sh run-as $M ls no_backup/eu-nudge 2>/dev/null | grep -c '^no_backup/eu-nudge$'; }
unmark() { sh run-as $M rm -f no_backup/eu-nudge >/dev/null; }
open_music() { sh am force-stop $M >/dev/null; sh am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $M >/dev/null; }
snap() { "$ADB" exec-out screencap -p > "$S/walk/$1.png" 2>/dev/null; }

echo "== euinstaller put on and never opened; eumusic is opened"
"$ADB" install "$APP" >/dev/null && "$ADB" install "$WITH" >/dev/null || { echo "NOT RUN: could not install"; exit 1; }
check "euinstaller is stopped, as Android leaves an app never started ($(stopped $I))" [ "$(stopped $I)" = "stopped=true" ]
check "  and has no job ($(jobs_of))" [ -z "$(jobs_of)" ]
sh logcat -c >/dev/null
open_music; sleep 5
check "five seconds after eumusic opened nothing has been asked yet ($(stopped $I))" [ "$(stopped $I)" = "stopped=true" ]
sleep 20; snap 1-eumusic
check "25 seconds after: euinstaller was started by the nudge ($(stopped $I))" [ "$(stopped $I)" = "stopped=false" ]
j=$(jobs_of)
check "  its daily job is set (1) and the nudged check waits for a network (2): jobs $j" [ "$j" = "1 2 " ]
n1=$(pref nudged)
check "  euinstaller kept the time of the nudge ($n1)" [ -n "$n1" ]
check "  no daily check is counted as done (none ran: there is no network)" [ -z "$(pref daily)" ]
check "  eumusic kept its own time" [ "$(mark)" = 1 ]
check "  what is in front is eumusic, nothing came forward ($(sh dumpsys window | grep -m1 mCurrentFocus | grep -o 'com[^ }]*'))" bash -c "$ADB shell dumpsys window | grep -m1 mCurrentFocus | grep -q $M/"
check "  no notification from euinstaller" bash -c "! $ADB shell dumpsys notification --noredact | grep -q 'pkg=$I'"

echo "== opened again, and again"
open_music; sleep 16
check "eumusic within its six hours: euinstaller is not asked again (the time is still $n1)" [ "$(pref nudged)" = "$n1" ]
unmark; open_music; sleep 16
check "eumusic's time forgotten: it asks, and euinstaller takes one an hour (still $n1)" eval '[ "$(pref nudged)" = "$n1" ] && [ "$(mark)" = 1 ]'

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
sh am force-stop $I >/dev/null; sh run-as $I sed -i 's/name="nudged" value="[0-9]*"/name="nudged" value="1000"/' shared_prefs/euinstaller.xml >/dev/null
unmark; open_music; sleep 16
check "a nudge sets no job and takes nothing (jobs: $(jobs_of); nudged $(pref nudged))" eval '[ -z "$(jobs_of)" ] && [ "$(pref nudged)" = 1000 ]'

echo "== a stranger"
out=$(sh content call --uri content://$I.family --method nudge)
check "the shell, which is not the family, is refused at the door ($(head -c 90 <<<"$out"))" grep -qi "Permission Denial\|SecurityException" <<<"$out"

echo "== euinstaller not on the phone"
"$ADB" uninstall $I >/dev/null; unmark; sh logcat -c >/dev/null
open_music; sleep 16; snap 2-alone
check "eumusic runs as ever ($(sh pidof $M))" [ -n "$(sh pidof $M)" ]
check "  keeps no time of a nudge it did not make" [ "$(mark)" = 0 ]
check "  and nothing of it fell over" bash -c "! $ADB logcat -d | grep -q 'FATAL EXCEPTION'"
check "  in front is eumusic" bash -c "$ADB shell dumpsys window | grep -m1 mCurrentFocus | grep -q $M/"

[ -n "$WITHOUT" ] || { echo; echo "(no EU_WITHOUT: the starts were not timed)"; echo "$pass passed, $fail failed"; [ "$fail" = 0 ]; exit; }
echo "== does a start cost more? (cold starts of eumusic, Android's own TotalTime, ms; this job runs alone)"
"$ADB" install "$APP" >/dev/null
times() { # times <apk> <n>
  "$ADB" install -r "$1" >/dev/null; local i t
  for i in 1 2 3; do sh am force-stop $M >/dev/null; sh am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $M >/dev/null; sleep 1; done
  for i in $(seq "$2"); do
    sh am force-stop $M >/dev/null; sleep 1
    t=$(sh am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p $M | sed -n 's/^TotalTime: //p'); echo -n "$t "
  done
}
median() { tr ' ' '\n' | grep . | sort -n | awk '{a[NR]=$1} END {print (NR%2)?a[(NR+1)/2]:int((a[NR/2]+a[NR/2+1])/2)}'; }
a1=$(times "$WITHOUT" 12); b1=$(times "$WITH" 12); a2=$(times "$WITHOUT" 12); b2=$(times "$WITH" 12)
echo "  without the nudge: $a1| $a2"; echo "  with the nudge:    $b1| $b2"
ma=$(echo "$a1 $a2" | median); mb=$(echo "$b1 $b2" | median)
echo "  median without: $ma ms; with: $mb ms"
check "the start is not slower by more than a twentieth (without $ma, with $mb)" [ "$mb" -le $((ma + ma / 20 + 5)) ]

echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
