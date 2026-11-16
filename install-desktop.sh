#!/usr/bin/env bash
# Builds and installs the desktop apps (eumeter + eusync + eufiles + eumessages) — the desktop
# twin of install-phone.sh. Prompts once for sudo.
#
# dpkg -i, NOT apt install: apt SKIPS a package whose version equals the
# installed one, and a dev rebuild usually carries the same version — every
# "reinstall" was silently a no-op, and fixes people thought were live were
# never on the machine (the Sept-5 tray-icon "still broken" mystery). dpkg
# installs the deb it is given, always.
set -e
cd "$(dirname "$0")"
JBR=/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr

java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home="$JBR" :desktop:packageDeb :eusync-desktop:packageDeb :eufiles-desktop:packageDeb :eumessages-desktop:packageDeb

EUMETER_DEB=$(ls desktop/build/compose/binaries/main/deb/*.deb)
EUSYNC_DEB=$(ls eusync-desktop/build/compose/binaries/main/deb/*.deb)
EUFILES_DEB=$(ls eufiles-desktop/build/compose/binaries/main/deb/*.deb)
EUMESSAGES_DEB=$(ls eumessages-desktop/build/compose/binaries/main/deb/*.deb)

# STOP THE RUNNING COPIES FIRST. Installing over a running JVM swaps the
# jars underneath it; its next class load throws, and the tray sits there
# "carrying" nothing for hours (2026-09-13 and again 2026-09-14). Leaving
# "quit and relaunch" to the person was the bug. Both apps are stopped
# here; eumeter is relaunched only if it was running, and eusync is left
# for the person to start (see below).
EUMETER_WAS_RUNNING=0
pgrep -f '^/opt/eumeter/bin/eumeter' >/dev/null && EUMETER_WAS_RUNNING=1
pkill -f '^/opt/eumeter/bin/eumeter' 2>/dev/null || true
pkill -f '^/opt/eusync/bin/eusync' 2>/dev/null || true
pkill -f '^/opt/eufiles/bin/eufiles' 2>/dev/null || true
pkill -f '^/opt/eumessages/bin/eumessages' 2>/dev/null || true
for _ in $(seq 1 20); do
  pgrep -f '^/opt/(eumeter|eusync|eufiles|eumessages)/bin/' >/dev/null || break
  sleep 0.5
done
pkill -9 -f '^/opt/(eumeter|eusync|eufiles|eumessages)/bin/' 2>/dev/null || true

sudo dpkg -i "$EUMETER_DEB" "$EUSYNC_DEB" "$EUFILES_DEB" "$EUMESSAGES_DEB"

echo "installed: $(basename "$EUMETER_DEB") + $(basename "$EUSYNC_DEB") + $(basename "$EUFILES_DEB") + $(basename "$EUMESSAGES_DEB")"

# eubrowser is not a Gradle module (see eubrowser/CLAUDE.md): its own
# installer lays the layer, launcher and icon under ~/.local, no sudo. It
# downloads the engine only if there is none; a running eubrowser is left
# running and picks the layer up at its next start. Its failure must not
# undo the installs above.
eubrowser/desktop/install.sh || echo "eubrowser NOT installed — see the message above" >&2
# eusync is NOT relaunched by the installer (Jim, 2026-09-15): a carrier
# that starts itself on install is one surprise too many. Start it from
# the menu when you are ready; it was stopped above only so the jars
# could be swapped safely.
echo "eusync was stopped for the install — start it from the menu when ready"
if [ "$EUMETER_WAS_RUNNING" = 1 ]; then
  nohup /opt/eumeter/bin/eumeter >/dev/null 2>&1 &
  echo "eumeter relaunched"
fi
