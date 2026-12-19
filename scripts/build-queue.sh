#!/usr/bin/env bash
# scripts/build-queue.sh: the long builds of developer steps 9, 10 and 11, one after another, so nobody has to sit by
# them (Jim, 2026-12-19: "prep me something to queue that makes it all go at once so i can leave for a bit").
#
#   scripts/build-queue.sh             builds and installs everything, gathers the release, publishes nothing
#   scripts/build-queue.sh --publish   the same, and at the end publishes the source and the release on
#                                      github.com/jimbonesgit/eusuite, but only if every build succeeded
#   … --again                          also does again what an earlier run of the same source finished
#
# It asks for the password at the start (euoffice's install on the computer needs it) and keeps it awake until that
# install is done; without it, that one install is left for you. The computer is kept from going to sleep meanwhile.
# One thing at a time, each under its own memory ceiling (scripts/eu-run). A step that fails does not stop the others.
# Stopped or failed? Run it again: finished steps are skipped as long as nothing new was committed.
# The LAST lines say what happened to each step and what is left to do. Logs: ~/.cache/eu-queue/
set -u
cd "$(dirname "$0")/.."
PUBLISH=0; AGAIN=0
for a in "$@"; do case "$a" in
  --publish) PUBLISH=1 ;; --again) AGAIN=1 ;; *) sed -n '2,15p' "$0" >&2; exit 2 ;;
esac; done

# awake for as long as this runs (the screen may lock; a laptop's lid stays open); ends by itself with this script
systemd-inhibit --what=sleep:idle --who="eusuite builds" --why="developer steps 9 to 11" \
  tail --pid=$$ -f /dev/null >/dev/null 2>&1 </dev/null &

JBR=~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr
JDK17=~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2
ADB=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
LOGS=~/.cache/eu-queue; DONE="$LOGS/done-$(git rev-parse --short HEAD)"
mkdir -p "$LOGS"; [ "$AGAIN" = 1 ] && rm -f "$DONE"; touch "$DONE"
LINES=(); TODO=(); BAD=0; KEEP=""

report() {
  trap - EXIT
  [ -n "$KEEP" ] && kill "$KEEP" 2>/dev/null
  echo; echo "════════ The queue, $(date '+%H:%M') ════════"
  for l in "${LINES[@]}"; do echo "  $l"; done
  [ "${#TODO[@]}" -gt 0 ] && { echo "Left for you:"; for t in "${TODO[@]}"; do echo "  - $t"; done; }
  if [ "$STARTED" = 0 ]; then echo "════════ NOTHING WAS STARTED ════════"; exit 1
  elif [ "$FINISHED" = 0 ]; then echo "════════ STOPPED BEFORE THE END. Run it again: it goes on where it was. ════════"; exit 1
  elif [ "$BAD" -gt 0 ]; then echo "════════ $BAD STEP(S) FAILED. Send me the last 40 lines of the log named above. ════════"; exit 1
  else echo "════════ everything in the queue went through ════════"; exit 0; fi
}
STARTED=0; FINISHED=0
trap report EXIT; trap 'exit 130' INT TERM HUP

is_done() { grep -qx "$1" "$DONE"; }
# step <name> <what it is> <command…>
step() {
  local name="$1" what="$2" log="$LOGS/$1.log" t0=$SECONDS; shift 2
  if is_done "$name"; then LINES+=("done    $what (in an earlier run)"); return 0; fi
  echo; echo "════════ $(date '+%H:%M')  $what ════════"
  if ( set -o pipefail; "$@" 2>&1 </dev/null | tee "$log" ); then
    echo "$name" >> "$DONE"; LINES+=("done    $what ($(( (SECONDS - t0) / 60 )) min)"); return 0
  fi
  BAD=$((BAD + 1)); LINES+=("FAILED  $what. Log: $log"); return 1
}
# phone <name> <app>: puts an app's last build on the phone, if the phone is there
phone() {
  if is_done "$1"; then LINES+=("done    $2 on the phone (in an earlier run)"); return 0; fi
  if "$ADB" devices 2>/dev/null | grep -q '[[:space:]]device$'; then step "$1" "$2 on the phone" ./install-phone.sh "$2"
  else LINES+=("waits   $2 on the phone: no phone connected"); TODO+=("connect the phone, then: ./install-phone.sh $2"); fi
}

# ── before leaving: what would otherwise stop it hours from now
for d in "$JBR" "$JDK17" ../eumail-thunderbird/src ../eubrowser-firefox/src ../euoffice-collabora/src ../euoffice-collabora/android keystore.properties eu-index-key.pem; do
  [ -e "$d" ] || { echo "Missing: $d"; LINES+=("$d is missing"); exit 1; }
done
free=$(df -BG --output=avail . | tail -1 | tr -dc 0-9)
[ "$free" -ge 80 ] || { LINES+=("only $free GB free, 80 wanted"); exit 1; }
if [ "$PUBLISH" = 1 ] && ! gh auth token -u jimbonesgit >/dev/null 2>&1; then
  LINES+=("gh has no sign-in for jimbonesgit (gh auth login)"); exit 1
fi
if ! is_done euoffice-install; then
  echo "Your password, for installing euoffice on this computer later (Ctrl+D or three wrong tries: that install is left for you)."
  if sudo -v; then ( while kill -0 $$ 2>/dev/null; do sudo -n true 2>/dev/null || exit; sleep 50; done ) >/dev/null 2>&1 & KEEP=$!; fi
fi
STARTED=1
echo; echo "Started $(date '+%H:%M'). Leave this window open, the lid open and the charger in. Nothing more is asked."

# ── step 9: your own eumail, with your Google sign-in
if step eumail "eumail for your phone" env JAVA_HOME="$JBR" eumail/android/build.sh --release; then
  if [ -f "$LOGS/eumail.log" ] && ! grep -q "own clients: .*google" "$LOGS/eumail.log"; then
    TODO+=("eumail was built without the Google sign-in (step 3, point 6); tell me"); fi
  phone eumail-phone eumail
fi
# ── step 10: what a release is made of
RELEASE_OK=1
step apps      "the family's apps, phone and computer, for the release" scripts/publish-release.sh build || RELEASE_OK=0
step eubrowser "eubrowser for the release" eubrowser/android/build.sh --release || RELEASE_OK=0
step eumail-public "eumail for the release (without your Google client)" env JAVA_HOME="$JBR" eumail/android/build.sh --release --public || RELEASE_OK=0
# ── step 11: euoffice
if step euoffice "euoffice for the computer" nice euoffice/desktop/build.sh; then
  if is_done euoffice-install || sudo -n true 2>/dev/null; then
    step euoffice-install "euoffice and eureferences on the computer" ./install-desktop.sh euoffice eureferences
  else LINES+=("waits   euoffice on the computer: needs your password"); TODO+=("./install-desktop.sh euoffice eureferences"); fi
else RELEASE_OK=0; fi
[ -n "$KEEP" ] && { kill "$KEEP" 2>/dev/null; KEEP=""; sudo -k 2>/dev/null; }   # the password is not needed any more
# one build for your phone and for the release: both are signed the family's way as they go out
if step euoffice-phone-build "euoffice for the phone" env JAVA_HOME="$JDK17" nice euoffice/android/build.sh --release; then
  phone euoffice-phone euoffice
else RELEASE_OK=0; fi

# ── the release
if [ "$PUBLISH" = 1 ] && [ "$RELEASE_OK" = 1 ]; then
  if step source "the source, published" scripts/publish-source.sh --go && step release "the release, published" scripts/publish-release.sh --go; then
    rm -rf ~/eusuite-release      # (step 10, point 5: it is on GitHub now)
  fi
else
  step gather "the release gathered, nothing published" scripts/publish-release.sh
  sed -i '/^gather$/d' "$DONE"    # (gathered afresh every time)
  [ "$RELEASE_OK" = 1 ] || TODO+=("the release misses what failed above; its log says what was left out: $LOGS/gather.log")
  TODO+=("look at the list in $LOGS/gather.log, then: scripts/publish-source.sh --go && scripts/publish-release.sh --go")
fi
TODO+=("eumail on the phone: add your Gmail account with Sign in with Google (step 9, point 3)"
       "euoffice: the short look in step 11")
FINISHED=1
