#!/bin/bash
# scripts/emu-front.sh <adb serial> <package> [seconds, default 120]
# Before EVERY press or typed word of an emulator walk: is this app's window the one in front? It waits for it and
# answers 0; if after the wait another window is in front (the launcher, "isn't responding", another app) it prints
# what is there and answers 1, and the walk stops instead of pressing blindly (2026-12-26: two walks under load
# pressed and typed at fixed places while Android's own boxes and the home screen were in front).
#   scripts/emu-front.sh emulator-5590 com.eumeter.eubooks || { $A exec-out screencap -p > stopped.png; exit 1; }
set -u
S=${1:?the adb serial of the emulator}; P=${2:?the package that must be in front}; N=${3:-120}
case "$S" in emulator-*) ;; *) echo "emu-front: $S is not an emulator." >&2; exit 2 ;; esac
A="adb -s $S"; [ -x "$HOME/Android/Sdk/platform-tools/adb" ] && A="$HOME/Android/Sdk/platform-tools/adb -s $S"
front() { $A shell dumpsys window 2>/dev/null | tr -d '\r' | grep -m1 -E 'mCurrentFocus=' ; }
app() { $A shell dumpsys window 2>/dev/null | tr -d '\r' | grep -m1 -E 'mFocusedApp=' ; }
end=$(( $(date +%s) + N ))
while :; do
  f=$(front)
  case "$f" in *" $P/"*) case "$f" in *"Application Not Responding"*|*"Application Error"*) ;; *) exit 0 ;; esac ;; esac
  # an app's own drop-down or popup is a window that names no app ("Pop-Up Window", "PopupWindow:1a2b"): then the
  # app whose page has the focus decides (2026-12-27: eusafe's Quick settings popup stopped a walk that was right)
  case "$f" in *"Pop-Up Window"*|*"PopupWindow:"*) case "$(app)" in *" $P/"*) exit 0 ;; esac ;; esac
  [ "$(date +%s)" -ge "$end" ] && { echo "emu-front: $P is not in front after ${N}s; in front: ${f:-nothing read}" >&2; exit 1; }
  sleep 2
done
