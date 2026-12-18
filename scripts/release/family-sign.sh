#!/usr/bin/env bash
# Signs a phone app the family's one way, for this phone and everyone's alike (docs/EUINSTALLER.md, "One key"):
# with the release key, carrying the rotation from the debug key (scripts/release/eu-signing.lineage). So
#   - a phone holding an app built with the debug key (install-phone.sh before 2026-12-18) takes it as an ordinary
#     update: nothing reinstalled, nothing lost (Android 9 and later);
#   - a phone holding the release key's app takes it as one of its own;
#   - the old key can sign no update any more (its rollback capability is off in the lineage).
# Android 8.x sees the debug key's signature (rotation begins at Android 9).
#
#   scripts/release/family-sign.sh <in.apk> <out.apk>      (out may be in; then it is replaced)
#
# Needs keystore.properties and the release key it names, and ~/.android/debug.keystore. Says why when it cannot.
set -euo pipefail
cd "$(dirname "$0")/../.."
in=$(realpath "$1"); out=$(realpath -m "$2")
prop() { sed -n "s/^$1=//p" keystore.properties | head -1; }
[ -f keystore.properties ] || { echo "family-sign: no keystore.properties (the release key's passwords)" >&2; exit 1; }
[ -f ~/.android/debug.keystore ] || { echo "family-sign: no ~/.android/debug.keystore (the old key the lineage starts from)" >&2; exit 1; }
LINEAGE=scripts/release/eu-signing.lineage
APKSIGNER=$(ls -d ~/Android/Sdk/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
[ -n "$APKSIGNER" ] || { echo "family-sign: no apksigner in ~/Android/Sdk/build-tools" >&2; exit 1; }
tmp=$(mktemp --suffix=.apk -p "$(dirname "$out")")
trap 'rm -f "$tmp" "$tmp.idsig"' EXIT
# the passwords go through the environment, never the command line (which any process can read)
EU_KS_PASS=$(prop storePassword) EU_KEY_PASS=$(prop keyPassword) "$APKSIGNER" sign \
  --ks ~/.android/debug.keystore --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android \
  --next-signer --ks "$(prop storeFile)" --ks-pass env:EU_KS_PASS --ks-key-alias "$(prop keyAlias)" \
  --key-pass env:EU_KEY_PASS \
  --lineage "$LINEAGE" --rotation-min-sdk-version 28 \
  --out "$tmp" "$in" 2>&1 | { grep -v -E '^WARNING' >&2 || true; }
[ -s "$tmp" ] || { echo "family-sign: apksigner made nothing for $in" >&2; exit 1; }
touch -r "$in" "$tmp"   # keeps the time it was BUILT: euinstaller compares that with when an app was installed
mv -f "$tmp" "$out"
