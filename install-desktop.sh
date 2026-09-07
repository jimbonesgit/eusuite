#!/usr/bin/env bash
# Builds and installs BOTH desktop apps (eumeter + eusync) — the desktop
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
  -Dorg.gradle.java.home="$JBR" :desktop:packageDeb :eusync-desktop:packageDeb

EUMETER_DEB=$(ls desktop/build/compose/binaries/main/deb/*.deb)
EUSYNC_DEB=$(ls eusync-desktop/build/compose/binaries/main/deb/*.deb)

sudo dpkg -i "$EUMETER_DEB" "$EUSYNC_DEB"

echo "installed: $(basename "$EUMETER_DEB") + $(basename "$EUSYNC_DEB")"
echo "(if an app was already running, quit and relaunch it to get the new build)"
