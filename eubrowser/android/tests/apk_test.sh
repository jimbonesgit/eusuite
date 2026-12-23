#!/usr/bin/env bash
# eubrowser: what the BUILT phone app says of itself to Android, read from the APK on this computer (no phone).
# The family's filler of passwords is eusafe and nobody else (Jim, 2026-12-23: "eubrowser lsited as an option for
# autofill on android - why? thats a eusafe job"): the APK must declare no autofill service and no credential
# (passkey) provider, or Android lists it under "Autofill service" / "Passwords, passkeys & accounts".
#
#   apk_test.sh [an.apk …]     default: eubrowser/android/out/eubrowser.apk
#
# Any other family app's APK can be given too: none but eusafe (com.eumeter.keys) may declare either.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
[ $# -gt 0 ] || set -- "$HERE/../out/eubrowser.apk"
AAPT="$(ls "$HOME"/Android/Sdk/build-tools/*/aapt2 "$HERE"/../../../../eubrowser-firefox/mozbuild/android-sdk-linux/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)"
[ -x "$AAPT" ] || { echo "no aapt2 (Android build tools) on this computer" >&2; exit 1; }
bad=0
for apk in "$@"; do
  mine=0
  [ -f "$apk" ] || { echo "no such APK: $apk" >&2; exit 1; }
  xml="$("$AAPT" dump xmltree --file AndroidManifest.xml "$apk")"
  id="$(sed -n 's/.*A: package="\([^"]*\)".*/\1/p' <<<"$xml" | sed -n 1p)"
  [ -n "$id" ] || { echo "FAILED: no app id read from $apk" >&2; exit 1; }
  for word in android.service.autofill.AutofillService android.permission.BIND_AUTOFILL_SERVICE \
              android.service.credentials.CredentialProviderService android.permission.BIND_CREDENTIAL_PROVIDER_SERVICE; do
    if grep -q -F "\"$word\"" <<<"$xml"; then   # (not a pipe: grep -q ends it early, and pipefail would then call that a miss)
      if [ "$id" = "com.eumeter.keys" ]; then continue; fi
      echo "FAILED: $id declares $word: only eusafe fills passwords and passkeys ($apk)" >&2; bad=1; mine=1
    fi
  done
  [ $mine = 0 ] || continue
  echo "$id: $(basename "$apk") declares no autofill service and no credential provider$([ "$id" = com.eumeter.keys ] && echo ' but its own (eusafe)')"
done
exit $bad
