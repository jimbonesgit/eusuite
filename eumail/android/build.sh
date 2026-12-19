#!/usr/bin/env bash
# Builds eumail for Android: Thunderbird for Android's source + eumail's
# layer (apply.py), signed with the SAME key as the family's other phone
# builds (the debug key by default — what install-phone.sh installs; the
# release key from keystore.properties with --release), so the family seam
# (a signature permission) reaches it.
#
#   build.sh            lay the layer, build, sign → eumail/android/out/eumail.apk
#   build.sh --release  sign with the release key
#   build.sh --public   (→ out/eumail-public.apk) leave out eusuite's own sign-in clients (oauth-clients.local.properties): the public
#                       release's build, since a client with a cap must reach no one not given it
#
# Needs the source beside this repo (eumail/fetch.sh) and the JDK the
# release asks for (Thunderbird's own build says which; 21 at the time of
# writing): set JAVA_HOME to it. Slow on a first build.
set -euo pipefail
RELEASE=0
for a in "$@"; do case "$a" in --release) RELEASE=1 ;; --public) export EUMAIL_PUBLIC=1 ;; esac; done
# the public build has a file of its own, so it never takes the place of the one install-phone.sh puts on your phone
APK=eumail.apk; [ "${EUMAIL_PUBLIC:-}" = 1 ] && APK=eumail-public.apk
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
# one heavy job at a time, and nothing of it left running however it ends (scripts/eu-run; Jim, 2026-12-15)
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-12G}" --hours 10 eumail -- "$HERE/build.sh" "$@"
TB="${EUMAIL_THUNDERBIRD:-$(cd "$REPO/.." && pwd)/eumail-thunderbird}"
SRC="$TB/src"
[ -x "$SRC/gradlew" ] || { echo "no Thunderbird source at $SRC — run eumail/fetch.sh (see eumail/CLAUDE.md)" >&2; exit 1; }

python3 -I "$HERE/apply.py" "$SRC"

# Upstream's own Gradle settings stand (its isolated projects need the configuration cache, so
# --no-configuration-cache is refused). Of its two flavours the family takes "foss": no Google
# Play billing or services inside; "full" differs only by those (first built 2026-11-22).
# Gradle finds the SDK by ANDROID_HOME (a local.properties in upstream's tree does not survive a re-lay).
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
# EUMAIL_GRADLE_ARGS: extra words for Gradle, e.g. "--offline --max-workers=2". Offline is how it builds once
# upstream's snapshot libraries have aged off their server (2026-12-08: net.thunderbird.components.core:outcome
# 0.1.0-SNAPSHOT was gone from Sonatype's snapshots; the copy in Gradle's cache still builds).
# EUMAIL_KEPT_SNAPSHOTS: a folder of such libraries kept as a Maven folder, offered to the build as one more
# repository (kept-snapshots.init.gradle says how and why). Unset: ~/.gradle/eumail-kept-snapshots when it is there.
KEPT=()
KEPT_AT="${GRADLE_USER_HOME:-$HOME/.gradle}/eumail-kept-snapshots"
[ -z "${EUMAIL_KEPT_SNAPSHOTS+x}" ] && [ -d "$KEPT_AT" ] && export EUMAIL_KEPT_SNAPSHOTS="$KEPT_AT"
[ -n "${EUMAIL_KEPT_SNAPSHOTS:-}" ] && KEPT=(--init-script "$HERE/kept-snapshots.init.gradle")
# shellcheck disable=SC2086
# Nothing stays in memory afterwards (2026-12-15: the daemon this left held 9 GB for hours beside an install).
( cd "$SRC" && ./gradlew --no-daemon "${KEPT[@]}" ${EUMAIL_GRADLE_ARGS:-} :app-thunderbird:assembleFossRelease )
APK_DIR="$SRC/app-thunderbird/build/outputs/apk/foss/release"
UNSIGNED=$(ls "$APK_DIR"/*.apk 2>/dev/null | head -1 || true)
[ -n "$UNSIGNED" ] || { echo "no foss release apk under $APK_DIR" >&2; exit 1; }

prop() { sed -n "s/^$1=//p" "$REPO/keystore.properties" | tail -1; }
if [ "$RELEASE" = 1 ]; then
  STORE="$(prop storeFile)"; case "$STORE" in /*) ;; *) STORE="$REPO/$STORE" ;; esac
  ALIAS="$(prop keyAlias)"; export KS_PASS="$(prop storePassword)" KEY_PASS="$(prop keyPassword)"
else
  STORE="${ANDROID_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
  ALIAS=androiddebugkey; export KS_PASS=android KEY_PASS=android
fi
[ -f "$STORE" ] || { echo "keystore not found: $STORE" >&2; exit 1; }
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
mkdir -p "$HERE/out"
"$BT/zipalign" -f -p 4 "$UNSIGNED" "$HERE/out/eumail-aligned.apk"
"$BT/apksigner" sign --ks "$STORE" --ks-key-alias "$ALIAS" --ks-pass env:KS_PASS --key-pass env:KEY_PASS \
  --out "$HERE/out/$APK" "$HERE/out/eumail-aligned.apk"
rm -f "$HERE/out/eumail-aligned.apk"
"$BT/apksigner" verify "$HERE/out/$APK"
echo "built: $HERE/out/$APK"
