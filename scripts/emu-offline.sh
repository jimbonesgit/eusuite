#!/bin/bash
# scripts/emu-offline.sh <adb serial, e.g. emulator-5590>
# The one way an emulator walk proves the network is gone BEFORE anything is installed or pressed (CLAUDE.md, the
# emulator rule; 2026-12-26: a walk's own check saw the ping answered and went on all the same, four minutes with the
# network up). It switches airplane mode on and looks twice, some seconds apart: the setting says on, and neither the
# host's side (10.0.2.2) nor an outside address answers. If it cannot prove that, it ENDS THE EMULATOR and exits 1,
# so a script that forgets to look at the answer has nothing left to press.
#   scripts/emu-offline.sh emulator-5590 || exit 1
set -u
S=${1:?the adb serial of the emulator}; A="${ADB:-$HOME/Android/Sdk/platform-tools/adb} -s $S"
command -v "${A%% *}" >/dev/null 2>&1 || A="adb -s $S"
case "$S" in emulator-*) ;; *) echo "emu-offline: $S is not an emulator; this is never run on a real phone." >&2; exit 2 ;; esac
answers() { $A shell ping -c1 -W3 "$1" >/dev/null 2>&1; }
ok=0
for i in $(seq 20); do
  $A shell cmd connectivity airplane-mode enable >/dev/null 2>&1; sleep 4
  if [ "$($A shell settings get global airplane_mode_on 2>/dev/null | tr -d '\r')" = 1 ] && ! answers 10.0.2.2 && ! answers 8.8.8.8; then
    ok=$((ok+1)); [ $ok = 2 ] && { echo "emu-offline: airplane mode on, nothing answers, seen twice ($S)"; exit 0; }
  else ok=0; fi
done
echo "emu-offline: NETWORK REACHABLE on $S: the emulator is ended, nothing was installed or pressed." >&2
$A emu kill >/dev/null 2>&1
exit 1
