#!/usr/bin/env bash
# Tests "update when it next closes" for eubrowser and eumail (their
# install.sh + launcher), on COPIES of their folders, in a private HOME, with
# a fake engine (a small script standing in for firefox / thunderbird): no
# download, no real profile, nothing of the person's touched. ~30 s.
#
#   scripts/desktop-updates/test_layers.sh      (KEEP=1 keeps the tree)
set -uo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-layers-test.XXXXXX")
mkdir -p "$T/repo/scripts" "$T/home" "$T/xdg"
cp -r "$repo/eubrowser" "$T/repo/eubrowser"; rm -rf "$T/repo/eubrowser/android" "$T/repo/eubrowser/art/out"
cp -r "$repo/eumail" "$T/repo/eumail"; rm -rf "$T/repo/eumail/android"
cp "$repo/scripts/mozilla-engine.sh" "$repo/scripts/family_icons.py" "$T/repo/scripts/"
# what the two installers take from outside their own folders (grep '\.\./\.\./' in their install.sh): a file missing
# here ends the installer at its first step and fails every check below
cp -r "$repo/scripts/mozilla" "$T/repo/scripts/mozilla"
mkdir -p "$T/repo/eu-look/web" "$T/repo/eureferences-desktop/src/main/resources"
cp "$repo/eu-look/web/eu-tide.js" "$T/repo/eu-look/web/"
cp "$repo/eureferences-desktop/src/main/resources/eureferences-icon.png" "$T/repo/eureferences-desktop/src/main/resources/"
mkdir -p "$T/repo/eumaps"; cp -r "$repo/eumaps/art" "$T/repo/eumaps/art"   # the icon builder's drawing helpers
export HOME="$T/home" XDG_RUNTIME_DIR="$T/xdg"
unset DBUS_SESSION_BUS_ADDRESS DISPLAY WAYLAND_DISPLAY EUBROWSER_HOME EUMAIL_HOME

PIDS=()
cleanup() {
  local p; for p in "${PIDS[@]}"; do kill "$p" 2>/dev/null; done
  pkill -f "^/bin/sh $T/home/" 2>/dev/null   # only this test's fake engines
  [ "${KEEP:-0}" = 1 ] && echo "kept: $T" || rm -rf "$T"
}
trap cleanup EXIT
pass=0; fail=0
check() { local what="$1"; shift; if "$@"; then echo "  ok   $what"; pass=$((pass+1)); else echo "  FAIL $what"; fail=$((fail+1)); fi; }
has() { [[ "$(<"$1")" == *"$2"* ]]; } 2>/dev/null   # no process started: a poll must never look like the app running
wait_for() { local n=0; until eval "$1"; do n=$((n+1)); [ $n -gt $((${2:-10}*10)) ] && return 1; sleep 0.1; done; }

fake_engine() { # fake_engine <dir> <program> <label>
  mkdir -p "$1/defaults/pref"
  cat > "$1/$2" <<EOF
#!/bin/sh
[ "\$1" = --version ] && { echo "$3"; exit 0; }
while :; do sleep 0.2; done
EOF
  chmod 755 "$1/$2"
  echo 'pref("app.update.channel", "release");' > "$1/defaults/pref/channel-prefs.js"
}

run_case() { # run_case <app> <engine program> <a layer file to change, relative> <where the launcher lays it, relative to the engine>
  local app="$1" prog="$2" lf="$3" laid="$4"
  local APP="$HOME/.local/share/$app" src="$T/repo/$app/desktop" eng
  eng="$APP/$([ "$app" = eubrowser ] && echo firefox || echo thunderbird)"
  echo "== $app"
  fake_engine "$eng" "$prog" "engine 1"
  mkdir -p "$APP"; : > "$APP/carry-over"; : > "$APP/default-browser"   # eubrowser's first-open questions: answered
  out=$("$src/install.sh" 2>&1); rc=$?
  check "first install, nothing running: installed now (rc $rc)" bash -c "[ $rc = 0 ] && grep -q '^installed: $app' <<<\"\$0\"" "$out"
  check "no next left" [ ! -e "$APP/next" ]

  "$HOME/.local/bin/$app" >/dev/null 2>&1 & PIDS+=($!)
  check "running (fake engine started by the launcher)" wait_for "pgrep -f '^/bin/sh $eng/$prog' >/dev/null"
  check "launcher laid the layer into the engine" cmp -s "$src/layer/$lf" "$eng/$laid"
  before=$(md5sum < "$APP/layer/$lf")

  echo "/* change 1 */" >> "$src/layer/$lf"
  out=$("$src/install.sh" 2>&1); rc=$?
  check "install while running: says it updates when it next closes" grep -q "will update when it next closes" <<<"$out"
  check "running copy's layer untouched" [ "$(md5sum < "$APP/layer/$lf")" = "$before" ]
  check "engine's laid file untouched" bash -c "! grep -q 'change 1' '$eng/$laid'"
  check "staged in next/" grep -q "change 1" "$APP/next/layer/$lf"
  check "only what changed is staged" bash -c "[ ! -e '$APP/next/$( [ $app = eubrowser ] && echo carry_over.py || echo eumail-family)' ]"

  echo "/* change 2 */" >> "$src/layer/$lf"
  "$src/install.sh" >/dev/null 2>&1
  check "second install while running: newest wins in next/" grep -q "change 2" "$APP/next/layer/$lf"

  "$HOME/.local/bin/$app" >/dev/null 2>&1 & PIDS+=($!)
  wait_for "[ \$(pgrep -cf '^/bin/sh $eng/$prog') -ge 2 ]"   # the second start has reached the engine
  check "a second start while it runs does not swap anything" [ -d "$APP/next" ]
  check "…nor lay the staged file under it" bash -c "! grep -q 'change [12]' '$eng/$laid'"

  pkill -f "^/bin/sh $eng/$prog"; wait_for "! pgrep -f '^/bin/sh $eng/$prog' >/dev/null"
  "$HOME/.local/bin/$app" >/dev/null 2>&1 & PIDS+=($!)
  check "next start after it closed: new layer in place" wait_for "has '$APP/layer/$lf' 'change 2'"
  check "next/ gone" wait_for "[ ! -e '$APP/next' ]"
  check "new layer laid into the engine before it ran" wait_for "has '$eng/$laid' 'change 2'"
  wait_for "pgrep -f '^/bin/sh $eng/$prog' >/dev/null"
  pkill -f "^/bin/sh $eng/$prog"; wait_for "! pgrep -f '^/bin/sh $eng/$prog' >/dev/null"

  # an engine staged by install.sh --engine while running (made here by hand: no download in tests)
  mkdir -p "$APP/next"; fake_engine "$APP/next/$(basename "$eng")" "$prog" "engine 2"
  "$HOME/.local/bin/$app" --apply-pending; rc=$?
  check "staged engine swapped in when nothing runs (rc $rc)" [ "$("$eng/$prog" --version)" = "engine 2" ]

  out=$("$src/install.sh" 2>&1)
  check "re-install with nothing changed: installed now, nothing staged" bash -c "grep -q '^installed: $app' <<<\"\$0\" && [ ! -e '$APP/next' ]" "$out"
}

run_case eubrowser firefox eubrowser.cfg eubrowser.cfg
run_case eumail thunderbird eumail.cfg eumail.cfg

echo; echo "passed $pass, failed $fail"
[ "$fail" = 0 ]
