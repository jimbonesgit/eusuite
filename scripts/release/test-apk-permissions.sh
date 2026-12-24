#!/usr/bin/env bash
# The permissions gate judges what it is for, or fails (scripts/release/check-apk-permissions.py; docs/EUSAFE.md §14.45).
# Made-up APKs of a manifest alone (aapt2 link; nothing is compiled, signed or installed), in a folder of its own.
set -u
cd "$(dirname "$0")/../.."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AAPT2=$(ls -d "$SDK"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
JAR=$(ls -d "$SDK"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
[ -n "$AAPT2" ] && [ -n "$JAR" ] || { echo "NOT RUN: no Android build-tools and platform in $SDK"; exit 2; }
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-apk-perms.XXXXXX"); trap 'rm -rf "$T"' EXIT
export HOME="$T/home" XDG_CONFIG_HOME="$T/home/.config" XDG_DATA_HOME="$T/home/.local/share" XDG_CACHE_HOME="$T/home/.cache" ANDROID_HOME="$SDK"
mkdir -p "$HOME"
C=(python3 -I scripts/release/check-apk-permissions.py)
pass=0; fail=0
is() { if [ "$2" = "$3" ]; then pass=$((pass+1)); else fail=$((fail+1)); echo "  FAIL $1: got '$2', wanted '$3'"; fi; }
has() { if echo "$2" | grep -q -- "$3"; then pass=$((pass+1)); else fail=$((fail+1)); echo "  FAIL $1: no '$3' in: $2"; fi; }
# apk <file> <debuggable true|false> <extra permission…>: eusafe's own list, and what is named beside it
apk() {
  local out="$1" dbg="$2"; shift 2
  { echo '<?xml version="1.0" encoding="utf-8"?>'
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.madeup.keys" android:versionCode="1">'
    echo '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>'
    for p in $(sed -n 's/^\([A-Za-z][A-Za-z0-9_.]*\).*/\1/p' eusafe/permissions.allow) "$@"; do echo "<uses-permission android:name=\"$p\"/>"; done
    echo "<application android:label=\"made up\" android:debuggable=\"$dbg\">${PARTS:-}</application></manifest>"; } > "$T/m.xml"
  "$AAPT2" link -o "$out" --manifest "$T/m.xml" -I "$JAR" >/dev/null 2>&1 || { echo "NOT RUN: aapt2 could not make $out"; exit 2; }
}
apk "$T/good.apk" false; apk "$T/over.apk" false android.permission.INTERNET; apk "$T/debug.apk" true

"${C[@]}" "$T/good.apk" eusafe/permissions.allow >/dev/null; is "eusafe's own list passes" "$?" "0"
o=$("${C[@]}" "$T/over.apk" eusafe/permissions.allow); is "INTERNET beside it fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*android.permission.INTERNET"
"${C[@]}" --not-debuggable "$T/good.apk" >/dev/null; is "a build that is not debuggable passes" "$?" "0"
o=$("${C[@]}" --not-debuggable "$T/debug.apk"); is "a debuggable build fails" "$?" "1"; has "  and is said" "$o" "DEBUGGABLE"

# a gathered release: the app with a list MUST be in it, under its dated name
mkdir "$T/empty" "$T/other" "$T/misnamed" "$T/right" "$T/wrong" "$T/dbg"
o=$("${C[@]}" --release "$T/empty"); is "a release with no APK at all fails" "$?" "1"; has "  and says who was not judged" "$o" "NOT JUDGED: eusafe"
cp "$T/good.apk" "$T/other/eumeter-2026-12-24.apk"
o=$("${C[@]}" --release "$T/other"); is "a release without eusafe fails" "$?" "1"; has "  and says so" "$o" "NOT JUDGED: eusafe"
cp "$T/over.apk" "$T/misnamed/eusafe.apk"; cp "$T/over.apk" "$T/misnamed/eusafe-release.apk"
o=$("${C[@]}" --release "$T/misnamed"); is "eusafe under another name is not eusafe judged" "$?" "1"; has "  and says so" "$o" "NOT JUDGED: eusafe"
cp "$T/good.apk" "$T/right/eusafe-2026-12-24.apk"; cp "$T/over.apk" "$T/right/eumeter-2026-12-24.apk"   # (eumeter has no list: not judged, by design)
o=$("${C[@]}" --release "$T/right"); is "eusafe there and within its list passes" "$?" "0"; has "  and says it judged it" "$o" "eusafe-2026-12-24.apk: .* every one in its list"
cp "$T/over.apk" "$T/wrong/eusafe-2026-12-24.apk"
"${C[@]}" --release "$T/wrong" >/dev/null; is "eusafe there with INTERNET fails" "$?" "1"
cp "$T/debug.apk" "$T/dbg/eusafe-2026-12-24.apk"
o=$("${C[@]}" --release "$T/dbg"); is "a debuggable eusafe in a release fails" "$?" "1"; has "  and is said" "$o" "DEBUGGABLE"

# WHAT OTHER APPS CAN REACH, on the built file (eusafe/exported.allow; docs/EUSAFE.md §14.46)
part() { echo "<$1 android:name=\"$2\" android:exported=\"true\" ${3:+android:permission=\"$3\"}/>"; }
OWN=$(awk '!/^#/ && NF >= 2 { kind = ($1 ~ /Activity$/) ? "activity" : ($1 ~ /Provider$/) ? "provider android:authorities=\"made.up\"" : "service"
  printf "<%s android:name=\"%s\" android:exported=\"true\"%s/>", kind, $1, ($2 == "open") ? "" : " android:permission=\"" $2 "\"" }' eusafe/exported.allow)
PARTS="$OWN<activity android:name=\"com.madeup.Closed\" android:exported=\"false\"/>" apk "$T/parts.apk" false
PARTS="$OWN$(part receiver androidx.madeup.LibraryReceiver android.permission.DUMP)" apk "$T/more.apk" false
PARTS="$(echo "$OWN" | sed 's/ android:permission="android.permission.BIND_AUTOFILL_SERVICE"//')" apk "$T/bare.apk" false
PARTS="$OWN<receiver android:name=\"com.madeup.Silent\"><intent-filter><action android:name=\"made.up.GO\"/></intent-filter></receiver>" apk "$T/silent.apk" false
o=$("${C[@]}" --exported "$T/parts.apk" eusafe/exported.allow); is "eusafe's own open parts pass" "$?" "0"; has "  and are counted" "$o" "6 parts other apps can reach"
o=$("${C[@]}" --exported "$T/more.apk" eusafe/exported.allow); is "a library's open listener beside them fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*androidx.madeup.LibraryReceiver"
o=$("${C[@]}" --exported "$T/bare.apk" eusafe/exported.allow); is "the fill service with its guard gone fails" "$?" "1"; has "  and is said" "$o" "guards com.eumeter.keys.fill.FillService with open"
o=$("${C[@]}" --exported "$T/silent.apk" eusafe/exported.allow); is "a part with a filter that does not say is counted as open" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*com.madeup.Silent"
mkdir "$T/open"; cp "$T/more.apk" "$T/open/eusafe-2026-12-24.apk"
o=$("${C[@]}" --release "$T/open"); is "a release whose eusafe leaves more open fails" "$?" "1"; has "  and is named" "$o" "androidx.madeup.LibraryReceiver"

echo "check-apk-permissions: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
