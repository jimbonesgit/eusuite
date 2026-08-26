#!/usr/bin/env bash
# Installs BOTH phone apps in one go — never depends on which run
# configuration Android Studio happens to have selected. Builds first, then
# installs over ADB (USB or wireless debugging).
set -e
cd "$(dirname "$0")"
JBR=/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr
ADB=/home/jim/Android/Sdk/platform-tools/adb

java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home="$JBR" :app:assembleDebug :eusync:assembleDebug

"$ADB" install -r app/build/outputs/apk/debug/app-debug.apk
"$ADB" install -r eusync/build/outputs/apk/debug/eusync-debug.apk
echo "installed: eumeter + eusync"
