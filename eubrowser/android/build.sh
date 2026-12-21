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
# one heavy job at a time, and nothing of it left running however it ends (scripts/eu-run; Jim, 2026-12-15)
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-14G}" --hours 10 eubrowser -- "$HERE/build.sh" "$@"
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
# Nothing stays in memory afterwards (2026-12-15: the daemon this left held 9 GB for hours beside an install).
./mach gradle --no-daemon fenix:assembleRelease -PdisableDebugSigning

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
# no path of this machine goes out inside the APK (scripts/release/neutral-apk.py; Jim, 2026-12-21)
python3 -I "$REPO/scripts/release/neutral-apk.py" "$UNSIGNED" "$HERE/out/eubrowser-neutral.apk"
"$BT/zipalign" -f -p 4 "$HERE/out/eubrowser-neutral.apk" "$HERE/out/eubrowser-aligned.apk"
rm -f "$HERE/out/eubrowser-neutral.apk"
# THE KEY CHANGE CARRIES ITS PROOF (2026-11-22). Until 2026-11-18 this script signed with the
# release key; a phone that got eubrowser then refuses a build signed only with the family's
# debug key ("signatures do not match"), and the only way round that was to uninstall, which
# throws away the person's tabs, logins and history. Android has a proper answer (APK signature
# v3 key rotation): the build is signed with the family key AND carries a proof, made with the
# old key, that the old key hands over to it. Such a build installs over either kind of copy,
# keeps everything, and from then on the app's key is the family's, so the seam reaches it.
# Needs the release key (keystore.properties); without it the build is signed plainly.
RSTORE="$(prop storeFile 2>/dev/null || true)"; case "$RSTORE" in ""|/*) ;; *) RSTORE="$REPO/$RSTORE" ;; esac
if [ "$RELEASE" != 1 ] && [ -n "$RSTORE" ] && [ -f "$RSTORE" ]; then
  RALIAS="$(prop keyAlias)"; export RKS_PASS="$(prop storePassword)" RKEY_PASS="$(prop keyPassword)"
  LINEAGE="$HERE/out/release-to-debug.lineage"
  [ -f "$LINEAGE" ] || "$BT/apksigner" rotate --out "$LINEAGE" \
    --old-signer --ks "$RSTORE" --ks-key-alias "$RALIAS" --ks-pass env:RKS_PASS --key-pass env:RKEY_PASS \
    --new-signer --ks "$STORE" --ks-key-alias "$ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS
  "$BT/apksigner" sign \
    --ks "$RSTORE" --ks-key-alias "$RALIAS" --ks-pass env:RKS_PASS --key-pass env:RKEY_PASS \
    --next-signer --ks "$STORE" --ks-key-alias "$ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
    --lineage "$LINEAGE" --rotation-min-sdk-version 28 \
    --out "$HERE/out/eubrowser.apk" "$HERE/out/eubrowser-aligned.apk"
else
  "$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$ALIAS" \
    --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
    --out "$HERE/out/eubrowser.apk" "$HERE/out/eubrowser-aligned.apk"
fi
rm -f "$HERE/out/eubrowser-aligned.apk"
"$BT/apksigner" verify "$HERE/out/eubrowser.apk"
echo "built: $HERE/out/eubrowser.apk"
