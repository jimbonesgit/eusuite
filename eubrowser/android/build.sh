#!/usr/bin/env bash
# Builds eubrowser for Android: Firefox's Android app layer + eubrowser's
# layer (apply.py), against Mozilla's PREBUILT engine. Signed with the
# family key (keystore.properties at the repo root), so it updates in
# place on the phone like the rest of the family.
#
#   build.sh            lay the layer, build, sign → eubrowser/android/out/eubrowser.apk
#   build.sh --engine   also refresh the prebuilt engine first (after moving
#                       the source tree to a new Firefox release tag)
#
# Needs the Firefox tree and Mozilla's toolchain beside this repo, in
# ../eubrowser-firefox (see eubrowser/CLAUDE.md). Slow: several minutes
# even when little changed.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
FX="${EUBROWSER_FIREFOX:-$(cd "$REPO/.." && pwd)/eubrowser-firefox}"
SRC="$FX/src"
[ -x "$SRC/mach" ] || { echo "no Firefox source at $SRC — see eubrowser/CLAUDE.md" >&2; exit 1; }
export MOZBUILD_STATE_PATH="$FX/mozbuild" MOZCONFIG="$FX/mozconfig"

python3 "$HERE/apply.py" "$SRC"

cd "$SRC"
if [ "${1:-}" = "--engine" ] || [ ! -f "$FX/obj/config.status.json" ]; then
  ./mach build
fi
# Unsigned from Gradle (its default is the debug key); signed below.
./mach gradle fenix:assembleRelease -PdisableDebugSigning

APK_DIR="$FX/obj/gradle/build/mobile/android/fenix/app/outputs/apk/release"
UNSIGNED=$(ls "$APK_DIR"/*arm64-v8a*unsigned*.apk 2>/dev/null | head -1 || true)
[ -n "$UNSIGNED" ] || { echo "no arm64 release apk under $APK_DIR:" >&2; ls "$APK_DIR" >&2 || true; exit 1; }

prop() { sed -n "s/^$1=//p" "$REPO/keystore.properties" | tail -1; }
STORE="$(prop storeFile)"; case "$STORE" in /*) ;; *) STORE="$REPO/$STORE" ;; esac
[ -f "$STORE" ] || { echo "keystore not found: $STORE" >&2; exit 1; }
BT="$(ls -d "$MOZBUILD_STATE_PATH"/android-sdk-linux/build-tools/* | sort -V | tail -1)"
mkdir -p "$HERE/out"
"$BT/zipalign" -f -p 4 "$UNSIGNED" "$HERE/out/eubrowser-aligned.apk"
KS_PASS="$(prop storePassword)" KEY_PASS="$(prop keyPassword)" \
  "$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$(prop keyAlias)" \
  --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --out "$HERE/out/eubrowser.apk" "$HERE/out/eubrowser-aligned.apk"
rm -f "$HERE/out/eubrowser-aligned.apk"
"$BT/apksigner" verify "$HERE/out/eubrowser.apk"
echo "built: $HERE/out/eubrowser.apk"
