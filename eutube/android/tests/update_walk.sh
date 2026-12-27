#!/usr/bin/env bash
# AN UPDATE OF eutube KEEPS WHAT IT LEARNT: the proof on an emulator, offline (docs/EUTUBE.md, "What an update must
# keep"; Jim, 2026-12-27). Nothing is asked of YouTube or of anyone: airplane mode is proved before anything is
# installed (scripts/emu-offline.sh), and no press is made unless eutube is in front (scripts/emu-front.sh).
#
#   scripts/eu-run --alone --mem 9G --hours 1 eutube-update -- eutube/android/tests/update_walk.sh <folder for pictures and copies>
#
# Needs, by name in the environment:
#   EU_OLD   the last release's eutube (default: the newest ~/eusuite-release/*/eutube-*.apk), as people have it
#   EU_D1    this checkout's eutube as android/build.sh makes it (a debug build: readable with run-as)
#   EU_D2    the same with a higher number (gradle/eu-version.properties raised, built again): the next update
#   EU_N1, EU_N2   the same two as android/build.sh --release makes them (optional: part 2 is left out without EU_N1,
#            the daily check's part of it without EU_N2)
#   EU_INSTALLER   a debug build of euinstaller (optional: part 2 then installs as install-phone.sh does)
# PART 1, the stores themselves. The release goes on and is used by its own screens; the build goes on over it as
# install-phone.sh puts it (family-signed, adb install -r); its folder is copied before it has started once (what the
# update itself left), the values a screen would need YouTube to write are written by hand (stores.py seed says which),
# it is started, looked at, and copied again; then the next build goes on WHILE IT IS IN FRONT, and the folder is
# compared byte for byte across that update, and by meaning after the next start.
# PART 2, the released kind of file (not debuggable, so its folder cannot be read: judged by its screens). The
# release, then the release build over it through euinstaller's own Update button, then the next one by euinstaller's
# daily check, first with eutube in front (left alone from Android 14), then with it left.
# Every line "ok"/"FAIL" was read from a dump or a copy taken after the step; pictures and logcat are in the folder.
set -uo pipefail
cd "$(dirname "$0")/../../.."
REPO=$PWD; SDK=${ANDROID_HOME:-$HOME/Android/Sdk}; PORT=${EU_EMU_PORT:-5612}; WEB=8771
O=$(realpath -m "${1:?a folder for the pictures and the copies}"); mkdir -p "$O"
A="$SDK/platform-tools/adb -s emulator-$PORT"; PKG=com.eumeter.eutube; INST=com.eumeter.euinstaller
HOME_ACT=$PKG/com.eumeter.eutube.phone.ui.PhoneHomeActivity; TV_ACT=$PKG/com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity
OLD=${EU_OLD:-$(ls -d "$HOME"/eusuite-release/*/eutube-*.apk 2>/dev/null | sort -V | tail -1)}
for f in "$OLD" "${EU_D1:-}" "${EU_D2:-}"; do [ -f "$f" ] || { echo "NOT RUN: no file '$f' (EU_OLD, EU_D1, EU_D2)"; exit 2; }; done
S=python3; ST="$S -I eutube/android/tests/stores.py"
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
is()  { if eval "$2"; then ok "$1"; else bad "$1"; fi; }
AAPT=$(ls -d "$SDK"/build-tools/*/aapt2 | sort -V | tail -1)
code_of() { "$AAPT" dump badging "$1" 2>/dev/null | sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" | head -1; }

# the files as they go on: signed the family's way, as install-phone.sh and a release sign them
W=$(mktemp -d "${TMPDIR:-/tmp}/eutube-walk.XXXXXX"); EMU=""; WEBPID=""
cleanup() {
  [ -n "$WEBPID" ] && kill "$WEBPID" 2>/dev/null
  if [ -n "$EMU" ]; then $A logcat -d > "$O/logcat.txt" 2>&1; $A emu kill >/dev/null 2>&1; sleep 3; kill "$EMU" 2>/dev/null; fi
  rm -rf "$W"
}
trap cleanup EXIT
sign() { scripts/release/family-sign.sh "$1" "$2" || { echo "NOT RUN: $1 could not be signed the family's way"; exit 2; }; }
sign "$EU_D1" "$W/d1.apk"; sign "$EU_D2" "$W/d2.apk"
[ -n "${EU_N1:-}" ] && sign "$EU_N1" "$W/n1.apk"; [ -n "${EU_N1:-}" ] && [ -n "${EU_N2:-}" ] && sign "$EU_N2" "$W/n2.apk"
echo "the last release: $(basename "$OLD"), number $(code_of "$OLD"); this build: number $(code_of "$W/d1.apk"); the next: number $(code_of "$W/d2.apk")"
[ "$(code_of "$OLD")" -le "$(code_of "$W/d1.apk")" ] && [ "$(code_of "$W/d1.apk")" -lt "$(code_of "$W/d2.apk")" ] || { echo "NOT RUN: the numbers do not rise"; exit 2; }
for f in "$W"/*.apk; do $S -I eutube/android/tests/update_keeps.py "$f" --last "$OLD" | sed 's/^/  /'; done

"$SDK/emulator/emulator" -avd "${EU_AVD:-Pixel_8}" -memory 6144 -no-window -no-audio -no-boot-anim -no-snapshot -read-only -gpu swiftshader_indirect -port "$PORT" >"$O/emu.log" 2>&1 & EMU=$!
timeout 240 $A wait-for-device || { echo "NOT RUN: the emulator did not start"; exit 2; }
for i in $(seq 1 200); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
scripts/emu-offline.sh "emulator-$PORT" || exit 1
$A shell "settings put global package_verifier_enable 0; settings put global verifier_verify_adb_installs 0; settings put global hide_error_dialogs 1; settings put system screen_off_timeout 1800000; settings put system accelerometer_rotation 0; for s in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global \$s 0; done; pm disable-user --user 0 com.android.vending" >/dev/null 2>&1
echo "Android $($A shell getprop ro.build.version.release | tr -d '\r') (level $($A shell getprop ro.build.version.sdk | tr -d '\r')), $($A shell getprop ro.product.cpu.abilist | tr -d '\r'); Play Protect off for the run"

shot() { $A exec-out screencap -p > "$O/$1.png"; }
dump() { $A shell "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml" 2>/dev/null; }
stop() { echo "STOPPED: $*"; shot stopped; exit 1; }
# in front, by the family's script; a menu of the app's own is a window without the app's name, and then the screen's own package counts
front() { local pk=${1:-$PKG}
  box   # Android's own box about this emulator's memory pages comes with every screen of the app until it is told not to
  scripts/emu-front.sh "emulator-$PORT" "$pk" 8 2>"$W/front.err" && return 0
  dump | grep -o 'package="[^"]*"' | head -1 | grep -q "\"$pk\"" && return 0
  scripts/emu-front.sh "emulator-$PORT" "$pk" 90 || return 1; }
at() { dump | $S -I -c '
import sys, re
for m in re.finditer(r"<node[^>]*>", sys.stdin.read()):
    n = m.group(0)
    if sys.argv[1] in n:
        b = list(map(int, re.findall(r"\d+", re.search(r"bounds=\"([^\"]*)\"", n).group(1)))); print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); break' "$1"; }
press() { local p; front "${2:-$PKG}" || stop "${2:-$PKG} is not in front for: $1"; p=$(at "$1"); [ -n "$p" ] || { echo "       (not on the screen: $1)"; return 1; }; $A shell input tap $p; sleep 2; }
# what the screen says, in its order, one thing a line: each text, and [on] or [off] for a switch
texts() { box; dump | $S -I -c '
import sys, re, html
for m in re.finditer(r"<node[^>]*>", sys.stdin.read()):
    n = m.group(0); g = lambda a: (re.search(a + "=\"([^\"]*)\"", n) or [None, ""])[1]
    if g("class").endswith("Switch"): print("[on]" if g("checked") == "true" else "[off]")
    elif g("text"): print(html.unescape(g("text")))'; }
# the three rows the walk presses, each with its switch as the page shows it
rows() { local r; for r in "${ROWS[@]}"; do echo "$r: $(grep -F -x -A2 -- "$r" "$1" | grep -m1 -x -E '\[(on|off)\]' || echo '?')"; done; }
sees() { local n=0; until dump | grep -q -F -- "$1"; do n=$((n+1)); [ $n -gt "${2:-30}" ] && return 1; sleep 1; done; }
facts() { $A shell dumpsys package $PKG | tr -d '\r' | grep -E '^\s+(versionCode|firstInstallTime|lastUpdateTime|installerPackageName|dataDir)=' | sed 's/^ */       /'; }
first_install() { $A shell dumpsys package $PKG | tr -d '\r' | sed -n 's/.*firstInstallTime=//p' | head -1; }
number() { $A shell dumpsys package $PKG | tr -d '\r' | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
running() { [ -n "$($A shell pidof $PKG | tr -d '\r')" ]; }
in_front() { $A shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | grep -q " $PKG/"; }
# (this emulator's memory pages are 16 KB and SmartTube's libraries are built for 4: Android says so in a box of its own, once a start)
# (and Android says "Viewing full screen" in a window of its own the first time the TV face hides the bars: Got it)
box() { local x p; x=$(dump); grep -q -E '16 ?KB|page size|Viewing full screen' <<<"$x" || return 0
  echo "       Android's own box: $(grep -o 'text="[^"]\+"' <<<"$x" | tr '\n' ' ' | cut -c1-200)"; p=$( { grep -o 'text="Don[^"]*t Show Again"[^>]*bounds="[^"]*"' <<<"$x"; grep -o 'text="\(OK\|Got it\|Close\)"[^>]*bounds="[^"]*"' <<<"$x"; } | head -1 | sed -E 's/.*\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\].*/\1 \2 \3 \4/')
  [ -n "$p" ] && { set -- $p; $A shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2; }; }
home() { $A shell am start --activity-clear-top -n $HOME_ACT >/dev/null 2>&1; sleep 3; box; front || stop "eutube's home did not come to the front"; sleep 3; }
settings() { home; press 'content-desc="Settings"' || stop "no gear on home"; press 'text="Open settings"' || stop "no Open settings in the gear's menu"; sleep 2; }
ROWS=("Keep the speed from one video to the next" "Play the next video by itself" "Keep playing in the background")
# the settings page as it reads: its top, and after one slow push up (the same push every time)
page() { settings; box; texts > "$O/$1.top.txt"; shot "$1-settings"; front || stop "not in front"; $A shell input swipe 540 1700 540 700 1500; sleep 2; texts > "$O/$1.down.txt"; shot "$1-settings-down"
  cat "$O/$1.top.txt" "$O/$1.down.txt" > "$O/$1.all.txt"; rows "$O/$1.all.txt" > "$O/$1.txt"; sed 's/^/       /' "$O/$1.txt"; }
# the copy of the app's own folder (a debug build only): its preferences, its files, its databases if it has any
copy() { rm -rf "$O/$1"; mkdir -p "$O/$1"
  $A exec-out "run-as $PKG sh -c 'tar -c \$(ls -d shared_prefs files databases 2>/dev/null)'" 2>/dev/null | tar -x -C "$O/$1" 2>/dev/null
  [ -n "$(ls -A "$O/$1" 2>/dev/null)" ] || { bad "the app's folder could not be copied ($1)"; return 1; }; }
tv_face() { $A shell am start -n $TV_ACT >/dev/null 2>&1; sleep 3; box; front || bad "the TV face did not come to the front ($1)"; sleep 15; texts > "$O/$1.tv.txt"; shot "$1-tv"; }
# two screens that should read the same: said, not judged, where what airplane mode leaves on them may differ by the moment
same() { if cmp -s "$2" "$3"; then echo "       $1: the same words"; else echo "       $1: NOT the same words:"; diff "$2" "$3" | head -12 | sed 's/^/         /'; fi; }

echo "== PART 1. THE STORES, FROM THE LAST RELEASE TO THIS BUILD TO THE NEXT"
$A uninstall $PKG >/dev/null 2>&1
$A install "$OLD" 2>&1 | tail -1
is "the last release is on, number $(code_of "$OLD")" '[ "$(number)" = "$(code_of "$OLD")" ]'
born=$(first_install)
home; shot 1-release-home; texts > "$O/1-release-home.txt"
page 1-default
settings; for r in "${ROWS[@]}"; do press "text=\"$r\"" || { front; $A shell input swipe 540 1700 540 1100 1500; sleep 2; press "text=\"$r\"" || bad "the row '$r' was not found"; }; done
page 1-set
is "all three rows were read, and each reads the other way after it was pressed" '! grep -q "?" "$O/1-set.txt" && [ "$(diff "$O/1-default.txt" "$O/1-set.txt" | grep -c "^>")" = 3 ]'
tv_face 1-release; front && $A shell input keyevent KEYCODE_HOME
sleep 15   # (SmartTube writes what changed ten seconds later)

echo "-- this build over it, as install-phone.sh puts it on (adb install -r of the family-signed file)"
out=$($A install -r "$W/d1.apk" 2>&1 | tail -1); is "Android took it as an update ($out)" '[ "$out" = Success ]'
is "  the same install: first put on $born, now number $(number)" '[ "$(first_install)" = "$born" ] && [ "$(number)" = "$(code_of "$W/d1.apk")" ]'
facts
copy A && { ( cd "$O/A" && find . -type f | sort | sed 's/^/       /' ); ok "what the update itself left, before this build has started once: $(find "$O/A" -type f | wc -l) files"; }
is "  the phone interface's own store came through with a row pressed in the release" 'grep -q "set\." "$O/A/shared_prefs/eutube_phone.xml"'
is "  SmartTube's settings came through" '[ -n "$(ls "$O/A/files/app_prefs" 2>/dev/null)" ]'
echo "-- written by hand, what a screen would need YouTube for (the app is not running)"
running && bad "the app is running before it was started" || ok "the update did not start the app"
$ST seed "$O/A" "$O/seed"
( cd "$O/seed" && find . -type f ) | while read -r f; do f=${f#./}
  $A shell "run-as $PKG sh -c 'mkdir -p $(dirname "$f") && cat > $f'" < "$O/seed/$f"; done
copy A2; $ST bytes "$O/seed" "$O/A2" | grep -E 'GONE|CHANGED' && bad "the hand-written values are not what the app's folder holds" || ok "the hand-written values are in the app's folder as written"
echo "-- this build's first start"
page 2-build
is "the settings read as the release left them" 'cmp -s "$O/1-set.txt" "$O/2-build.txt"'; cmp -s "$O/1-set.txt" "$O/2-build.txt" || diff "$O/1-set.txt" "$O/2-build.txt" | head -20
home; shot 2-build-home; texts > "$O/2-build-home.txt"
if ! grep -q "Made-up feed" "$O/2-build-home.txt"; then press 'content-desc="Settings"' && press 'text="Your sources"' && { sleep 2; texts >> "$O/2-build-home.txt"; shot 2-build-sources; }; fi
is "the source written by hand is shown (home, or Your sources)" 'grep -q "Made-up feed" "$O/2-build-home.txt"'
tv_face 2-build
same "the TV face before the update and after (a first-run screen would show here)" "$O/1-release.tv.txt" "$O/2-build.tv.txt"
home; sleep 15
copy B && { $ST meaning "$O/A2" "$O/B" && ok "after its first start everything kept says the same" || bad "after its first start something kept is gone or says something else"; }
sleep 6; copy B2 && { $ST bytes "$O/B" "$O/B2" >"$O/idle.txt" || { echo "       (the app itself wrote while it stood idle:"; grep -E 'GONE|CHANGED' "$O/idle.txt"; echo "       )"; }; }

echo "-- the next build, put on WHILE eutube IS IN FRONT (nothing playing)"
is "eutube is in front" 'in_front'
out=$($A install -r "$W/d2.apk" 2>&1 | tail -1); is "Android took the next one ($out), number $(number)" '[ "$out" = Success ] && [ "$(number)" = "$(code_of "$W/d2.apk")" ]'
sleep 3; shot 3-after-next
running && echo "       eutube is running again by itself" || echo "       eutube is not running: the update ended it and nothing started it again"
in_front && echo "       eutube is in front" || echo "       in front now: $($A shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | sed 's/^ *//')"
copy C && { $ST bytes "$O/B2" "$O/C" && ok "across the update itself: every file the same, byte for byte" || bad "across the update itself a file is gone or changed"; }
page 3-next
is "the settings read the same after the next update" 'cmp -s "$O/1-set.txt" "$O/3-next.txt"'
home; shot 3-next-home; texts > "$O/3-next-home.txt"
is "home still shows the source" 'grep -q "Made-up feed" "$O/3-next-home.txt" || { press "content-desc=\"Settings\"" && press "text=\"Your sources\"" && sleep 2 && texts | grep -q "Made-up feed"; }'
sleep 15
copy D && { $ST meaning "$O/C" "$O/D" && ok "after the next start everything kept says the same" || bad "after the next start something kept is gone or says something else"; }
is "the same install throughout (first put on $born)" '[ "$(first_install)" = "$born" ]'
echo "-- what SmartTube's own daily backup wrote outside the app by itself (the TV face was opened; nobody asked for a backup)"
$A shell 'ls -R /sdcard/Android/media/com.eumeter.eutube /sdcard/Documents/SmartTubeBackup 2>&1 | head -40' | tr -d '\r' | sed 's/^/       /'

if [ -f "$W/n1.apk" ]; then
echo "== PART 2. THE RELEASED KIND OF FILE, THROUGH euinstaller"
$A shell input keyevent KEYCODE_HOME; $A uninstall $PKG >/dev/null 2>&1; $A uninstall $INST >/dev/null 2>&1
LISTED=0
if [ -f "${EU_INSTALLER:-}" ] && [ -f "${EU_LIST_KEY:-eu-index-key.pem}" ]; then
  $A install "$EU_INSTALLER" >/dev/null 2>&1 && $A shell appops set $INST REQUEST_INSTALL_PACKAGES allow && LISTED=1
fi
by=(); [ "$LISTED" = 1 ] && by=(-i $INST)   # (as install-phone.sh does once euinstaller is on the phone: euinstaller is its installer of record)
$A install "${by[@]}" "$OLD" 2>&1 | tail -1
born=$(first_install)
page 4-default
settings; for r in "${ROWS[@]}"; do press "text=\"$r\"" || { front; $A shell input swipe 540 1700 540 1100 1500; sleep 2; press "text=\"$r\"" || bad "the row '$r' was not found"; }; done
page 4-set; home; texts > "$O/4-home.txt"; tv_face 4-release; front && $A shell input keyevent KEYCODE_HOME; sleep 15
DAY=$(date +%F); mkdir -p "$W/rel"
list() { # list <apk> <minutes after>: the signed list that names it, served to the emulator over adb alone
  rm -f "$W/rel"/eutube-*.apk; cp "$1" "$W/rel/eutube-$DAY.apk"; touch -d "+$2 minutes" "$W/rel/eutube-$DAY.apk"
  $S -I scripts/release/make-index.py "$W/rel" test --base "http://127.0.0.1:$WEB/" --key "${EU_LIST_KEY:-eu-index-key.pem}" >/dev/null; }
went=0
if [ "$LISTED" = 1 ] && list "$W/n1.apk" 30; then
  $S -I -m http.server "$WEB" --bind 127.0.0.1 --directory "$W/rel" >"$O/web.log" 2>&1 & WEBPID=$!
  $A reverse "tcp:$WEB" "tcp:$WEB" >/dev/null
  $A shell am broadcast -n $INST/.TestList --es url "http://127.0.0.1:$WEB/eu-index.json" --ez auto false >/dev/null
  echo "-- euinstaller's page: Update pressed by hand"
  $A shell am start -n $INST/.MainActivity >/dev/null
  if front $INST && sees 'text="Update"' 60; then
    shot 5-euinstaller-offers; echo "       euinstaller says: $(texts | tr '\n' '|' | cut -c1-400)"
    press 'text="Update"' $INST; asked=0
    for i in $(seq 1 120); do [ "$(number)" = "$(code_of "$W/n1.apk")" ] && break
      x=$(dump); if grep -q -E 'text="(Update this app\?|Do you want to install this app\?|Install this app\?)"' <<<"$x"; then asked=$((asked+1)); echo "       ANDROID ASKED: $(grep -o 'text="[^"]\+"' <<<"$x" | tr '\n' ' ' | cut -c1-200)"; shot 5-android-asks; p=$(at 'text="Update"'); [ -n "$p" ] && $A shell input tap $p; fi
      sleep 2; done
    is "euinstaller put the release build on (number $(number)), Android's questions: $asked" '[ "$(number)" = "$(code_of "$W/n1.apk")" ]'
    [ "$(number)" = "$(code_of "$W/n1.apk")" ] && went=1
    sleep 3; shot 5-euinstaller-after; echo "       euinstaller says after: $(texts | tr '\n' '|' | cut -c1-400)"
    running && echo "       eutube is running by itself after the update" || echo "       eutube is not running after the update (nothing started it)"
    if press 'text="Open"' $INST; then sleep 4; in_front && ok "Open on euinstaller's page brings eutube to the front" || bad "Open did not bring eutube to the front"; shot 5-opened; fi
  else echo "       (euinstaller's page did not offer the update: $(texts | tr '\n' '|' | cut -c1-300))"; shot 5-euinstaller-none; fi
fi
if [ "$went" = 0 ]; then
  echo "-- (not through euinstaller's page: put on as install-phone.sh does, naming euinstaller when it is there)"
  out=$($A install -r "${by[@]}" "$W/n1.apk" 2>&1 | tail -1); is "Android took the release build as an update ($out)" '[ "$out" = Success ]'
fi
facts
is "  the same install (first put on $born), not debuggable" '[ "$(first_install)" = "$born" ] && ! $A shell dumpsys package $PKG | grep -q "pkgFlags=\[.*DEBUGGABLE"'
page 5-build
is "the settings read as the release left them" 'cmp -s "$O/4-set.txt" "$O/5-build.txt"'; cmp -s "$O/4-set.txt" "$O/5-build.txt" || diff "$O/4-set.txt" "$O/5-build.txt" | head -20
home; texts > "$O/5-home.txt"; shot 5-home
same "home before the update and after (a first-run screen, or something asked again, would show here)" "$O/4-home.txt" "$O/5-home.txt"
tv_face 5-build
same "the TV face before the update and after" "$O/4-release.tv.txt" "$O/5-build.tv.txt"
home
if [ ! -f "$W/n2.apk" ]; then echo "NOT WALKED: the next release by the daily check (no EU_N2 given)"
elif [ "$went" = 1 ] && list "$W/n2.apk" 60; then
  echo "-- the next release, by euinstaller's daily check, with eutube IN FRONT"
  $A shell am broadcast -n $INST/.TestList --es url "http://127.0.0.1:$WEB/eu-index.json" --ez auto true >/dev/null
  $A shell cmd jobscheduler run -f $INST 1 >/dev/null; sleep 45
  if [ "$(number)" = "$(code_of "$W/n1.apk")" ]; then ok "with eutube in front the daily check left it alone (Android $($A shell getprop ro.build.version.release | tr -d '\r'))"; in_front && ok "  and eutube is still in front" || bad "  eutube is no longer in front"
  else echo "       the daily check updated eutube while it was in front (number $(number)); in front now: $($A shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | sed 's/^ *//')"; fi
  echo "-- eutube left (Home), the daily check again"
  $A shell input keyevent KEYCODE_HOME; sleep 20
  $A shell cmd jobscheduler run -f $INST 1 >/dev/null
  for i in $(seq 1 90); do [ "$(number)" = "$(code_of "$W/n2.apk")" ] && break; sleep 2; done
  is "the next release went on by itself, with no press and no question (number $(number))" '[ "$(number)" = "$(code_of "$W/n2.apk")" ]'
  shot 6-after-daily; echo "       on the screen after: $($A shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | sed 's/^ *//')"
  $A shell am broadcast -n $INST/.TestList --es url "http://127.0.0.1:$WEB/eu-index.json" --ez auto false >/dev/null
else
  echo "-- the next release, put on while eutube is in front (adb, naming euinstaller when it is there)"
  out=$($A install -r "${by[@]}" "$W/n2.apk" 2>&1 | tail -1); is "Android took the next release build ($out)" '[ "$out" = Success ]'
fi
page 6-next
is "the settings read the same after the next release" 'cmp -s "$O/4-set.txt" "$O/6-next.txt"'
home; texts > "$O/6-home.txt"; shot 6-home
same "home before the first update and after the second" "$O/4-home.txt" "$O/6-home.txt"
is "the same install throughout (first put on $born)" '[ "$(first_install)" = "$born" ]'
fi

$A logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $PKG" | head -10
echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
