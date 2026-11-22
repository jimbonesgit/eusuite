#!/usr/bin/env bash
# Builds euoffice for Android: Collabora Office's source + euoffice's layer
# (apply.py, and the branding folder through upstream's configure), signed
# with the SAME key as the family's other phone builds (the debug key by
# default — what install-phone.sh installs; the release key from
# keystore.properties with --release), so the family seam reaches it.
#
#   build.sh            lay, build engine + app, sign → euoffice/android/out/euoffice.apk
#   build.sh --release  sign with the release key
#
# THE COST (docs/FOR_JIM.md): the first run builds Collabora's LibreOffice
# engine cross-compiled for the phone — hours (roughly 2–4 h on this 8-core
# machine; not measured), tens of GB (roughly 25–40 GB), much RAM while
# linking. Later runs rebuild only what changed. Nothing of the eumeter repo
# is built here; other agents' Gradle builds may run at the same time but
# will be slow while this one is.
#
# Needs: the source (euoffice/fetch.sh), Android SDK + the NDK the app's
# build.gradle names (ndkVersion; 29.0.14206865 at coda-26.04.5.3-1:
# `sdkmanager "ndk;29.0.14206865"`), JAVA_HOME = a JDK 17 or 21, and the
# engine's build tools (the Debian/Ubuntu list in the engine's
# README / qt/README.md: autoconf automake bison flex gperf libtool nasm
# zip unzip pkg-config python3 …).
#
# Phone ABI: arm64-v8a (EUOFFICE_ABI=x86_64 for an emulator).
set -euo pipefail
RELEASE=0
for a in "$@"; do case "$a" in --release) RELEASE=1 ;; *) echo "unknown: $a" >&2; exit 2 ;; esac; done
HERE="$(cd "$(dirname "$0")" && pwd)"
EU="$(cd "$HERE/.." && pwd)"
REPO="$(cd "$EU/.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
TREE="${EUOFFICE_ANDROID_TREE:-$ROOT/android}"
[ -d "$TREE/android/app" ] || { echo "no Collabora source at $TREE — run euoffice/fetch.sh (see euoffice/CLAUDE.md)" >&2; exit 1; }
[ -n "${JAVA_HOME:-}" ] || { echo "set JAVA_HOME to a JDK 17 or 21" >&2; exit 1; }
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
NDKV="$(sed -n 's/^ *ndkVersion *"\(.*\)".*/\1/p' "$TREE/android/app/build.gradle" | head -1)"
NDK="${ANDROID_NDK:-$SDK/ndk/$NDKV}"
[ -d "$NDK" ] || { echo "the NDK this release names ($NDKV) is not installed: $SDK/cmdline-tools/latest/bin/sdkmanager \"ndk;$NDKV\"" >&2; exit 1; }
ABI="${EUOFFICE_ABI:-arm64-v8a}"
case "$ABI" in
  arm64-v8a) DISTRO=CPAndroidAarch64 ;;
  x86_64)    DISTRO=CPAndroidX86_64 ;;
  *) echo "EUOFFICE_ABI: arm64-v8a or x86_64" >&2; exit 2 ;;
esac
val() { python3 -I -c "import sys; sys.path.insert(0, '$EU'); import layer; print(layer.$1)"; }
NAME="$(val NAME)"; APP_ID="$(val APP_ID)"; VENDOR="$(val VENDOR)"; INFO_URL="$(val INFO_URL)"; BRANDING="$(val BRANDING)"
JOBS="${EUOFFICE_JOBS:-$(nproc)}"
words() { python3 -I -c "import sys; sys.path.insert(0, '$EU'); import layer; print(' '.join(layer.$1))"; }
LANGS="$(words LANGS)"

# euoffice's engine layer (docs/EUOFFICE.md §5): the Microsoft-compatibility defaults
# (engine/euoffice.xcd, read beside the engine's own configuration) and the two fonts
# (Gelasio, Selawik; fetched and checked by fonts/fetch_fonts.sh), laid into the
# engine's runnable tree after every engine build.
lay_engine() {
  local inst="$1"
  "$EU/fonts/fetch_fonts.sh" >/dev/null
  install -Dm644 "$(val ENGINE_XCD)" "$inst/share/registry/euoffice.xcd"
  for f in $(words FONT_FILES); do
    install -Dm644 "$ROOT/fonts/$f" "$inst/share/fonts/truetype/$f"
  done
}

# 1 · the layer
python3 -I "$HERE/apply.py" "$TREE"

# 2 · the engine (Collabora's LibreOffice core), cross-built for the phone, in engine/, with
#     euoffice as its product name (its dialogs say %PRODUCTNAME; desktop/build.sh says why now).
#     autogen.input is rewritten only when it changes, so a rerun does not reconfigure.
cd "$TREE/engine"
want="$(cat <<EOF
--build=x86_64-unknown-linux-gnu
--with-android-ndk=$NDK
--with-android-sdk=$SDK
--with-distro=$DISTRO
--with-lang=$LANGS
--with-vendor=$VENDOR
--with-product-name=$NAME
--with-parallelism=$JOBS
EOF
)"
if [ ! -f autogen.input ] || [ "$(cat autogen.input)" != "$want" ] || [ ! -f config_host.mk ]; then
  printf '%s\n' "$want" > autogen.input
  ./autogen.sh
fi
make
lay_engine "$TREE/engine/instdir"

# 3 · the app's native part and the editor (browser/), configured with upstream's branding switches.
cd "$TREE"
[ -x configure ] || ./autogen.sh
STAMP="$NAME|$APP_ID|$VENDOR|$INFO_URL|$BRANDING|$ABI"
if [ ! -f config.status ] || [ "$(cat .euoffice-configured 2>/dev/null)" != "$STAMP" ]; then
  ./configure --enable-androidapp \
              --with-lo-builddir="$TREE/engine" \
              --with-android-abi="$ABI" \
              --with-app-name="$NAME" \
              --with-app-package-name="$APP_ID" \
              --with-vendor="$VENDOR" \
              --with-info-url="$INFO_URL" \
              --with-app-branding="$BRANDING"
  printf '%s' "$STAMP" > .euoffice-configured
fi
make -j "$JOBS"

# 4 · the APK (upstream's Gradle project in android/), release, unsigned → signed with the family key
cd "$TREE/android"
# Gradle finds the SDK by ANDROID_HOME (or a local.properties we do not write into upstream's tree).
export ANDROID_HOME="$SDK"
./gradlew --no-configuration-cache :app:assembleRelease
APK_DIR="$(cd "$TREE/android" && pwd)/build/app/outputs/apk/release"
UNSIGNED=$(ls "$APK_DIR"/*"$ABI"*release*.apk "$APK_DIR"/*release*.apk 2>/dev/null | head -1 || true)
[ -n "$UNSIGNED" ] || { echo "no release apk under $APK_DIR" >&2; exit 1; }

prop() { sed -n "s/^$1=//p" "$REPO/keystore.properties" | tail -1; }
if [ "$RELEASE" = 1 ]; then
  STORE="$(prop storeFile)"; case "$STORE" in /*) ;; *) STORE="$REPO/$STORE" ;; esac
  ALIAS="$(prop keyAlias)"; export KS_PASS="$(prop storePassword)" KEY_PASS="$(prop keyPassword)"
else
  STORE="${ANDROID_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
  ALIAS=androiddebugkey; export KS_PASS=android KEY_PASS=android
fi
[ -f "$STORE" ] || { echo "keystore not found: $STORE" >&2; exit 1; }
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
mkdir -p "$HERE/out"
"$BT/zipalign" -f -p 4 "$UNSIGNED" "$HERE/out/euoffice-aligned.apk"
"$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --out "$HERE/out/euoffice.apk" "$HERE/out/euoffice-aligned.apk"
rm -f "$HERE/out/euoffice-aligned.apk"
"$BT/apksigner" verify "$HERE/out/euoffice.apk"
echo "built: $HERE/out/euoffice.apk"
