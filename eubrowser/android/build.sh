#!/usr/bin/env bash
# Builds eubrowser for Android: Firefox's Android app layer + eubrowser's
# layer (apply.py), against Mozilla's PREBUILT engine. Signed with the
# SAME key as the rest of the family's builds, so it updates in place on the
# phone and the family's signature seams can reach it: by default the debug
# key every Gradle module's debug build uses (what install-phone.sh puts on
# the phone); with --release, the release key in keystore.properties (what
# the release builds use). Until 2026-11-18 it always took the release key
# while the family on the phone was debug-signed, so no seam could work.
#
#   build.sh            lay the layer, build, sign → eubrowser/android/out/eubrowser.apk
#   build.sh --engine   also refresh the prebuilt engine first (after moving
#                       the source tree to a new Firefox release tag)
#   build.sh --release  sign with the release key (keystore.properties)
#
# Needs the Firefox tree and Mozilla's toolchain beside this repo, in
# ../eubrowser-firefox (see eubrowser/CLAUDE.md). Slow: several minutes
# even when little changed.
set -euo pipefail
ENGINE=0; RELEASE=0
for a in "$@"; do case "$a" in --engine) ENGINE=1 ;; --release) RELEASE=1 ;; esac; done
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
FX="${EUBROWSER_FIREFOX:-$(cd "$REPO/.." && pwd)/eubrowser-firefox}"
SRC="$FX/src"
[ -x "$SRC/mach" ] || { echo "no Firefox source at $SRC — see eubrowser/CLAUDE.md" >&2; exit 1; }
export MOZBUILD_STATE_PATH="$FX/mozbuild" MOZCONFIG="$FX/mozconfig"

python3 "$HERE/apply.py" "$SRC"

cd "$SRC"
if [ "$ENGINE" = 1 ] || [ ! -f "$FX/obj/config.status.json" ]; then
  ./mach build
fi
# Unsigned from Gradle (its default is the debug key); signed below.
./mach gradle fenix:assembleRelease -PdisableDebugSigning

APK_DIR="$FX/obj/gradle/build/mobile/android/fenix/app/outputs/apk/release"
UNSIGNED=$(ls "$APK_DIR"/*arm64-v8a*unsigned*.apk 2>/dev/null | head -1 || true)
[ -n "$UNSIGNED" ] || { echo "no arm64 release apk under $APK_DIR:" >&2; ls "$APK_DIR" >&2 || true; exit 1; }

prop() { sed -n "s/^$1=//p" "$REPO/keystore.properties" | tail -1; }
if [ "$RELEASE" = 1 ]; then
  STORE="$(prop storeFile)"; case "$STORE" in /*) ;; *) STORE="$REPO/$STORE" ;; esac
  ALIAS="$(prop keyAlias)"; export KS_PASS="$(prop storePassword)" KEY_PASS="$(prop keyPassword)"
else
  # Android's standard debug key — the one every Gradle debug build is signed with.
  STORE="${ANDROID_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
  ALIAS=androiddebugkey; export KS_PASS=android KEY_PASS=android
fi
[ -f "$STORE" ] || { echo "keystore not found: $STORE" >&2; exit 1; }
BT="$(ls -d "$MOZBUILD_STATE_PATH"/android-sdk-linux/build-tools/* | sort -V | tail -1)"
mkdir -p "$HERE/out"
"$BT/zipalign" -f -p 4 "$UNSIGNED" "$HERE/out/eubrowser-aligned.apk"
"$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$ALIAS" \
  --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --out "$HERE/out/eubrowser.apk" "$HERE/out/eubrowser-aligned.apk"
rm -f "$HERE/out/eubrowser-aligned.apk"
"$BT/apksigner" verify "$HERE/out/eubrowser.apk"
echo "built: $HERE/out/eubrowser.apk"
