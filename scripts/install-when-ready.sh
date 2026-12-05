#!/usr/bin/env bash
# scripts/install-when-ready.sh — asks for the password now, then waits until
# each running job says its build is done (a file in /tmp/eu-ready/ per app,
# "ok" to install, "skip" not to), and installs those apps in one run.
# Gives up after 4 hours. Ctrl+C stops it; nothing is installed until then.
set -u
cd "$(dirname "$0")/.."
READY=/tmp/eu-ready
WANT=(euoffice eumail)   # eumail's job also changes eubrowser

sudo -v || exit 1
# keep the password fresh while waiting (same terminal, so install-desktop.sh's sudo asks nothing)
( while sleep 50; do sudo -n -v 2>/dev/null || exit; done ) &
KEEP=$!
trap 'kill $KEEP 2>/dev/null' EXIT

echo "Waiting for the builds ($(date +%H:%M)). Leave this window open."
deadline=$(( $(date +%s) + 4*3600 ))
while :; do
  n=0; for a in "${WANT[@]}"; do [ -f "$READY/$a" ] && n=$((n+1)); done
  [ "$n" -eq "${#WANT[@]}" ] && break
  [ "$(date +%s)" -gt "$deadline" ] && { echo "Gave up after 4 hours; nothing installed."; exit 1; }
  sleep 30
done

APPS=()
for a in "${WANT[@]}"; do
  if [ "$(cat "$READY/$a")" = ok ]; then
    if [ "$a" = eumail ]; then APPS+=(eumail eubrowser); else APPS+=("$a"); fi
  else echo "$a: its job said not to install ($(cat "$READY/$a"))."; fi
done
[ "${#APPS[@]}" -eq 0 ] && { echo "Nothing to install."; exit 0; }

# wait out the system's own updater and any build still holding the lock
while sudo -n fuser /var/lib/dpkg/lock-frontend >/dev/null 2>&1; do sleep 20; done
flock /tmp/eu-build.lock true

if pgrep -f coda-qt >/dev/null; then echo "euoffice is open: it is left alone and updates when it next closes."; fi
echo "Installing: ${APPS[*]} ($(date +%H:%M))"
./install-desktop.sh "${APPS[@]}"
echo "Finished $(date +%H:%M)."
