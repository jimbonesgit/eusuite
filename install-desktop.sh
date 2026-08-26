#!/usr/bin/env bash
# Builds and installs BOTH desktop apps (eumeter + eusync) — the desktop
# twin of install-phone.sh. Prompts once for sudo; apt skips anything whose
# version is already installed, so re-running is always safe.
set -e
cd "$(dirname "$0")"
JBR=/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr

java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home="$JBR" :desktop:packageDeb :eusync-desktop:packageDeb

EUMETER_DEB=$(ls desktop/build/compose/binaries/main/deb/*.deb)
EUSYNC_DEB=$(ls eusync-desktop/build/compose/binaries/main/deb/*.deb)

# apt's sandbox user can't read home directories — stage in /tmp.
cp "$EUMETER_DEB" "$EUSYNC_DEB" /tmp/
sudo apt install -y "/tmp/$(basename "$EUMETER_DEB")" "/tmp/$(basename "$EUSYNC_DEB")"

echo "installed: $(basename "$EUMETER_DEB") + $(basename "$EUSYNC_DEB")"
echo "(if an app was already running, quit and relaunch it to get the new build)"
