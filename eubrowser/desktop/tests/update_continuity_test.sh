#!/usr/bin/env bash
# Does eubrowser stay eubrowser across a Firefox update? (Jim, 2026-11-26:
# "the utilities that make eubrowser eubrowser cannot be lost on firefox
# updates".) On a COPY: an old Firefox release, Mozilla's own signed update to
# the next one, applied the way Firefox applies it — staged in the background
# by Mozilla's updater, swapped in at the next start, Firefox restarting
# itself — with a temporary HOME and profile. Never your install or profile.
#
#   eubrowser/desktop/tests/update_continuity_test.sh [--keep]
#
# Downloads once into ~/.cache/eubrowser-tests (Firefox 160.0.1 and the
# 160.0.1 -> 161.0 partial update, both checked against Mozilla's published
# sums; the updater checks the update's Mozilla signature as well).
#
# Each case runs twice: with the launcher as it is, and with a CONTROL
# launcher that lacks the fix being checked — the control must show the
# fault, or the test proves nothing.
#   1. Firefox's restart after swapping in the update: the restarted browser
#      must still be eubrowser (MOZ_APP_REMOTINGNAME), though --name and
#      --class are gone from its command line.
#   2. A layer changed after the update was staged must be what the swapped
#      engine runs (laid into firefox/updated).
#   3. Firefox's own Restart: still eubrowser.
#   4. A layer file the update took is put back and said; a file new in the
#      layer is not.
set -uo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); DESK=$(dirname "$HERE"); REPO=$(cd "$DESK/../.." && pwd)
OLD=160.0.1; NEW=161.0
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/eubrowser-tests"
KEEP=0; [ "${1:-}" = "--keep" ] && KEEP=1
fails=0
check() { if eval "$2"; then echo "  ok   $1"; else echo "  FAIL $1"; fails=$((fails+1)); fi; }

# ---- the engine and the update (once) ------------------------------------
# The two files are Mozilla's, from Mozilla: fetched only when asked for by name. With them in the cache the test
# asks nobody: its browsers' profiles are closed (own_home.close_profile below; tests/check_closed.py looks for it).
mkdir -p "$CACHE"
if [ ! -x "$CACHE/firefox-$OLD/firefox" ] || [ ! -f "$CACHE/firefox-$OLD-$NEW.partial.mar" ]; then
  [ "${EUBROWSER_TEST_FETCH:-}" = 1 ] || { echo "Firefox $OLD and its update to $NEW are not in $CACHE. Fetching them asks archive.mozilla.org: run once with EUBROWSER_TEST_FETCH=1 if that is wanted."; exit 2; }
fi
if [ ! -x "$CACHE/firefox-$OLD/firefox" ]; then
  "$REPO/scripts/mozilla-engine.sh" firefox "$CACHE/firefox-$OLD" "$OLD" en-US >/dev/null || exit 2
fi
MAR="$CACHE/firefox-$OLD-$NEW.partial.mar"
if [ ! -f "$MAR" ]; then
  want=$(curl -fsS "https://archive.mozilla.org/pub/firefox/releases/$NEW/SHA512SUMS" \
         | awk -v p="update/linux-x86_64/en-US/firefox-$OLD-$NEW.partial.mar" '$2==p{print $1}')
  curl -fsSL -o "$MAR.part" "https://archive.mozilla.org/pub/firefox/releases/$NEW/update/linux-x86_64/en-US/firefox-$OLD-$NEW.partial.mar" || exit 2
  [ -n "$want" ] && [ "$(sha512sum "$MAR.part" | cut -d' ' -f1)" = "$want" ] || { echo "update checksum mismatch"; rm -f "$MAR.part"; exit 2; }
  mv "$MAR.part" "$MAR"
fi

# (the browsers Firefox's own restarts leave open are ended with the test: they are known by the folder they run from)
WORK=$(mktemp -d); ended() { pkill -KILL -f "^$WORK/" 2>/dev/null; true; }
if [ "$KEEP" = 1 ]; then echo "work: $WORK"; trap ended EXIT; else trap 'ended; rm -rf "$WORK"' EXIT; fi

# The probe: a few lines added to the TEST copy's eubrowser.cfg. Each start
# appends what Firefox itself says its name is, and its version; with
# EUBROWSER_TEST_RESTART it asks Firefox for one ordinary Restart.
PROBE='
// TEST ONLY (update_continuity_test.sh)
(function () {
  try {
    var Cc = Components.classes, Ci = Components.interfaces;
    var env = Cc["@mozilla.org/process/environment;1"].getService(Ci.nsIEnvironment);
    var out = env.get("EUBROWSER_TEST_PROBE"); if (!out) return;
    var ai = Cc["@mozilla.org/xre/app-info;1"].getService(Ci.nsIXULAppInfo);
    var f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(out);
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream);
    s.init(f, 0x02 | 0x08 | 0x10, 0o644, 0);
    var line = ai.remotingName + " " + ai.version + "\n";
    s.write(line, line.length); s.close();
    var flag = env.get("EUBROWSER_TEST_RESTART");
    if (flag) {
      var ff = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); ff.initWithPath(flag);
      if (!ff.exists()) {
        ff.create(0, 0o644);
        Cc["@mozilla.org/observer-service;1"].getService(Ci.nsIObserverService).addObserver({ observe: function () {
          Cc["@mozilla.org/toolkit/app-startup;1"].getService(Ci.nsIAppStartup)
            .quit(Ci.nsIAppStartup.eRestart | Ci.nsIAppStartup.eForceQuit);
        } }, "final-ui-startup");
      }
    }
  } catch (e) { Components.utils.reportError(e); }
})();
// eubrowser-test-layer: '

# setup <dir> <launcher>: an install like ~/.local/share/eubrowser, on the old engine.
setup() {
  local W=$1
  mkdir -p "$W/home" "$W/app"
  cp -a "$CACHE/firefox-$OLD" "$W/app/firefox"
  cp -r "$DESK/layer" "$W/app/layer"
  for f in carry_over.py eumeter_outbox.py eubrowser_options.py; do cp "$DESK/$f" "$W/app/$f"; done
  echo answered > "$W/app/carry-over"; echo answered > "$W/app/default-browser"
  printf '%s%s\n' "$PROBE" first >> "$W/app/layer/eubrowser.cfg"
  mkdir -p "$W/app/profile"
  cat > "$W/app/profile/user.js" <<'EOF'
user_pref("browser.shell.checkDefaultBrowser", false);
user_pref("browser.aboutwelcome.enabled", false);
user_pref("browser.startup.homepage_override.mstone", "ignore");
user_pref("app.update.auto", false);
user_pref("app.update.background.enabled", false);
user_pref("datareporting.policy.dataSubmissionEnabled", false);
user_pref("toolkit.telemetry.reportingpolicy.firstRun", false);
EOF
  # nothing leaves this computer (the update is put in place from the file, by Mozilla's updater, not fetched)
  python3 -c 'import sys; sys.path.insert(0, sys.argv[1]); import own_home; own_home.close_profile(sys.argv[2])' "$HERE" "$W/app/profile"
}
# start <dir> <launcher> [env…]: one eubrowser start, as from the menu; waits for every process.
start() {
  local W=$1 L=$2; shift 2
  env -i HOME="$W/home" PATH=/usr/bin:/bin EUBROWSER_HOME="$W/app" MOZ_HEADLESS=1 \
    DBUS_SESSION_BUS_ADDRESS=disabled: XDG_RUNTIME_DIR="$W/home" EUBROWSER_TEST_PROBE="$W/probe" "$@" \
    "$L" --headless --screenshot "$W/shot.png" about:blank >>"$W/run.log" 2>&1
  for _ in $(seq 1 300); do pgrep -f "^$W/app/firefox/firefox" >/dev/null || break; sleep 0.1; done
}
# stage <dir>: what Firefox does in the background — Mozilla's updater stages the update in firefox/updated.
stage() {
  local FX=$1/app/firefox
  mkdir -p "$FX/updates/0"; cp "$MAR" "$FX/updates/0/update.mar"
  echo pending > "$FX/updates/0/update.status"; echo "$NEW" > "$FX/updates/0/update.version"
  env -i HOME="$1/home" PATH=/usr/bin:/bin "$FX/updater" 3 "$FX/updates/0" "$FX" "$FX/updated" first -1 >/dev/null 2>&1
  grep -q '^applied' "$FX/updates/0/update.status"
}

# The control launcher: the same launcher without the two continuity fixes.
CONTROL="$WORK/eubrowser-control"
sed -e 's/^export MOZ_APP_REMOTINGNAME=eubrowser$/true # control: no remoting name/' \
    -e 's|^  lay_layer "\$FX/updated"$|  true # control: not laid into updated|' "$DESK/eubrowser" > "$CONTROL"
chmod +x "$CONTROL"
bash -n "$CONTROL" && [ "$(grep -c '# control: ' "$CONTROL")" = 2 ] || { echo "control launcher not made (launcher text moved?)"; exit 2; }

for who in launcher control; do
  L="$DESK/eubrowser"; [ "$who" = control ] && L="$CONTROL"
  W="$WORK/$who"; setup "$W"
  echo "== $who"
  start "$W" "$L"                                    # first start on Firefox $OLD: the layer is laid
  stage "$W" || { echo "  could not stage the update"; exit 2; }
  # The layer changes after the update was staged (an install.sh run, say).
  sed -i "s#// eubrowser-test-layer: first#// eubrowser-test-layer: second#" "$W/app/layer/eubrowser.cfg"
  : > "$W/probe"
  start "$W" "$L"                                    # Firefox swaps in $NEW and restarts itself
  r=$(grep " $NEW" "$W/probe" | tail -1)
  ver=$(sed -n 's/^Version=//p' "$W/app/firefox/application.ini")
  echo "     engine now $ver; the restarted browser called itself: ${r%% *}"
  check "the update was swapped in ($OLD -> $NEW)" '[ "$ver" = "$NEW" ]'
  if [ "$who" = launcher ]; then
    check "after the update's restart it is still eubrowser" '[ "${r%% *}" = eubrowser ]'
    check "the swapped engine carries the layer laid after staging" 'grep -q "eubrowser-test-layer: second" "$W/app/firefox/eubrowser.cfg"'
  else
    check "CONTROL: without the fix the restart comes back as firefox" '[ "${r%% *}" = firefox ]'
    check "CONTROL: without the fix the swapped engine has the staged (old) layer" 'grep -q "eubrowser-test-layer: first" "$W/app/firefox/eubrowser.cfg"'
  fi
  for d in eubrowser.cfg defaults/pref/autoconfig.js eubrowser-eulock eubrowser-menu eubrowser-newtab eubrowser-autofill eubrowser-eumessages; do
    check "after the update the engine still has $d" '[ -e "$W/app/firefox/$d" ]'
  done

  # 3. Firefox's own Restart.
  : > "$W/probe"; rm -f "$W/restarted"
  start "$W" "$L" EUBROWSER_TEST_RESTART="$W/restarted"
  n=$(grep -c . "$W/probe"); last=$(tail -1 "$W/probe")
  if [ "$who" = launcher ]; then
    check "Firefox's own Restart: two starts, both eubrowser ($(tr '\n' ' ' < "$W/probe"))" '[ "$n" = 2 ] && ! grep -qv "^eubrowser " "$W/probe"'
  else
    check "CONTROL: Firefox's own Restart comes back as firefox" '[ "$n" = 2 ] && [ "${last%% *}" = firefox ]'
  fi
  # The launcher runs before Firefox swaps the update in, so the start after it notes it.
  [ "$who" = launcher ] && check "engine-history notes the update" 'grep -q "$OLD -> $NEW  layer whole" "$W/app/engine-history"'
done

# 4. Put back, and said — only for what was laid before.
W="$WORK/launcher"; : > "$W/run.log"
rm -f "$W/app/firefox/eubrowser-menu/EubrowserMenu.sys.mjs"
start "$W" "$DESK/eubrowser"
check "a layer file taken from the engine is put back" '[ -f "$W/app/firefox/eubrowser-menu/EubrowserMenu.sys.mjs" ]'
check "and the person is told" 'grep -q "taken away part of eubrowser" "$W/run.log"'
: > "$W/run.log"
echo "// new" > "$W/app/layer/newtab/zz-new-file.js"
start "$W" "$DESK/eubrowser"
check "a file new in the layer is laid" '[ -f "$W/app/firefox/eubrowser-newtab/zz-new-file.js" ]'
check "and says nothing" '! grep -q "taken away" "$W/run.log"'

echo; [ "$fails" = 0 ] && echo "all passed" || echo "$fails FAILED"
[ "$fails" = 0 ]
