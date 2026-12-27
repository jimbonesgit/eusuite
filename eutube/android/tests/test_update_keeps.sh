#!/usr/bin/env bash
# The check that an update of eutube keeps what the last one learnt judges what it is for, or fails
# (eutube/android/tests/update_keeps.py; docs/EUTUBE.md, "What an update must keep").
# Made-up apps: a manifest, and a code file that holds only the listed names; made-up keys in a folder of its own.
# Nothing is compiled or installed, and no key of the family's is read.
#   eutube/android/tests/test_update_keeps.sh
set -u
cd "$(dirname "$0")/../../.."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AAPT2=$(ls -d "$SDK"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
SIGNER=$(ls -d "$SDK"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
JAR=$(ls -d "$SDK"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
KEYTOOL=$(command -v keytool || ls -d "$HOME"/.gradle/jdks/*/bin/keytool 2>/dev/null | head -1)
[ -n "$AAPT2" ] && [ -n "$SIGNER" ] && [ -n "$JAR" ] && [ -n "$KEYTOOL" ] || { echo "NOT RUN: no Android build-tools, platform or keytool"; exit 2; }
T=$(mktemp -d "${TMPDIR:-/tmp}/eutube-keeps.XXXXXX"); trap 'rm -rf "$T"' EXIT
export HOME="$T/home" XDG_CONFIG_HOME="$T/home/.config" XDG_DATA_HOME="$T/home/.local/share" XDG_CACHE_HOME="$T/home/.cache" ANDROID_HOME="$SDK"
mkdir -p "$HOME"
C=(python3 -I eutube/android/tests/update_keeps.py)
LIST=eutube/android/keeps.list
pass=0; fail=0
is() { if [ "$2" = "$3" ]; then pass=$((pass+1)); else fail=$((fail+1)); echo "  FAIL $1: got '$2', wanted '$3'"; fi; }
has() { if echo "$2" | grep -q -- "$3"; then pass=$((pass+1)); else fail=$((fail+1)); echo "  FAIL $1: no '$3' in: $2"; fi; }

key() { "$KEYTOOL" -genkeypair -keystore "$T/$1.jks" -storepass madeup -keypass madeup -alias k -keyalg RSA -keysize 2048 -validity 30 -dname "CN=made up $1" >/dev/null 2>&1; }
key old; key new; key other
"$SIGNER" rotate --out "$T/lineage" --old-signer --ks "$T/old.jks" --ks-pass pass:madeup --ks-key-alias k \
  --new-signer --ks "$T/new.jks" --ks-pass pass:madeup --ks-key-alias k >/dev/null 2>&1 || { echo "NOT RUN: apksigner could not make a made-up lineage"; exit 2; }

# code <file> [name left out]: a code file whose strings are the listed names (as a dex file holds them: length, bytes, zero)
code() { python3 -I - "$LIST" "$1" "${2:-}" <<'PY'
import sys
out = b"dex\n035\0"
for line in open(sys.argv[1], encoding="utf-8"):
    line = line.split("#", 1)[0].split()
    if len(line) < 2 or line[0] == "id" or line[1] == sys.argv[3]: continue
    raw = (("L" + line[1] + ";") if line[0] == "type" else line[1]).encode()
    out += bytes([len(raw)]) + raw + b"\0"
open(sys.argv[2], "wb").write(out)
PY
}
# apk <file> <id> <number> <signed: old|new|other|family> [name left out] [manifest extra]
apk() {
  local out="$1"
  { echo '<?xml version="1.0" encoding="utf-8"?>'
    echo "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"$2\" android:versionCode=\"$3\" ${6:-}>"
    echo '<uses-sdk android:minSdkVersion="28" android:targetSdkVersion="34"/><application android:label="made up"/></manifest>'; } > "$T/m.xml"
  "$AAPT2" link -o "$T/raw.apk" --manifest "$T/m.xml" -I "$JAR" >"$T/link.log" 2>&1 || { echo "NOT RUN: aapt2 could not make $out"; cat "$T/link.log"; exit 2; }
  mkdir -p "$T/in"; code "$T/in/classes.dex" "${5:-}"; (cd "$T/in" && zip -q -0 "$T/raw.apk" classes.dex)
  case "$4" in
    family) "$SIGNER" sign --ks "$T/old.jks" --ks-pass pass:madeup --ks-key-alias k --next-signer --ks "$T/new.jks" --ks-pass pass:madeup --ks-key-alias k \
              --lineage "$T/lineage" --out "$out" "$T/raw.apk" >/dev/null 2>&1 ;;
    *)      "$SIGNER" sign --ks "$T/$4.jks" --ks-pass pass:madeup --ks-key-alias k --out "$out" "$T/raw.apk" >/dev/null 2>&1 ;;
  esac
  [ -s "$out" ] || { echo "NOT RUN: apksigner could not sign $out"; exit 2; }
  rm -f "$out.idsig"
}
ID=com.eumeter.eutube
apk "$T/last.apk" $ID 100 family

apk "$T/next.apk" $ID 101 family
o=$("${C[@]}" "$T/next.apk" --last "$T/last.apk"); is "the next build over the last release holds" "$?" "0"; has "  and says what it compared" "$o" "the same id, signed with a key the last release's leads to, number 101"
apk "$T/same.apk" $ID 100 family
"${C[@]}" "$T/same.apk" --last "$T/last.apk" >/dev/null; is "the same number holds (Android takes it)" "$?" "0"
apk "$T/lower.apk" $ID 99 family
o=$("${C[@]}" "$T/lower.apk" --last "$T/last.apk"); is "a lower number fails" "$?" "1"; has "  and is said" "$o" "LOWER than the last release's 100"
apk "$T/beside.apk" com.eumeter.eutube2 101 family
o=$("${C[@]}" "$T/beside.apk" --last "$T/last.apk"); is "another id fails" "$?" "1"; has "  and is said" "$o" "BESIDE the one that holds everything"
apk "$T/stranger.apk" $ID 101 other
o=$("${C[@]}" "$T/stranger.apk" --last "$T/last.apk"); is "a key the family's does not lead from fails" "$?" "1"; has "  and is said" "$o" "Android refuses it over the installed app"
apk "$T/newonly.apk" $ID 101 new
o=$("${C[@]}" "$T/newonly.apk" --last "$T/last.apk"); is "the release key alone (as android/build.sh --release leaves it) holds" "$?" "0"; has "  and says it is the same key" "$o" "signed with a key the last release's leads to"
apk "$T/oldonly.apk" $ID 101 old
o=$("${C[@]}" "$T/oldonly.apk" --last "$T/last.apk"); is "the earlier key alone (a debug build) holds, through family-sign.sh" "$?" "0"; has "  and says who carries it" "$o" "family-sign.sh"
# the phone still holds a build signed with the earlier key alone; the release carries the move
apk "$T/lastold.apk" $ID 100 old
"${C[@]}" "$T/next.apk" --last "$T/lastold.apk" >/dev/null; is "a family-signed build over one signed with the earlier key holds" "$?" "0"
o=$("${C[@]}" "$T/newonly.apk" --last "$T/lastold.apk"); is "the release key WITHOUT the move over the earlier key fails" "$?" "1"; has "  and is said" "$o" "neither is nor came from"

apk "$T/renamed.apk" $ID 101 family eutube_phone
o=$("${C[@]}" "$T/renamed.apk" --last "$T/last.apk"); is "a store of ours no longer opened by its name fails (eutube_phone_asked is not eutube_phone)" "$?" "1"; has "  and is named" "$o" "NOT KEPT: 'eutube_phone' (prefs)"
apk "$T/visitor.apk" $ID 101 family media_service_data
o=$("${C[@]}" "$T/visitor.apk" --last "$T/last.apk"); is "the file of the visitor identity under another name fails" "$?" "1"; has "  and is named" "$o" "'media_service_data'"
apk "$T/type.apk" $ID 101 family com/liskovsoft/sharedutils/prefs/GlobalPreferences
"${C[@]}" "$T/type.apk" --last "$T/last.apk" >/dev/null; is "a class that names a store, moved, fails" "$?" "1"
apk "$T/user.apk" $ID 101 family "" 'android:sharedUserId="com.madeup.shared"'
o=$("${C[@]}" "$T/user.apk" --last "$T/last.apk"); is "a changed user id fails" "$?" "1"; has "  and is said" "$o" "user or process names changed"

o=$("${C[@]}" "$T/next.apk" --no-last); is "with no earlier release the names and the layer are still judged" "$?" "0"; has "  and it says what was not compared" "$o" "no earlier release on this computer"
o=$("${C[@]}" "$T/renamed.apk" --no-last); is "  and a lost name still fails" "$?" "1"
o=$("${C[@]}" "$T/next.apk"); has "an empty home has no last release" "$o" "no earlier release on this computer"

# THE LAYER: a store that is not listed, a store emptied, something done because the version changed
lay() { rm -rf "$T/layer"; mkdir -p "$T/layer/a/src/main/java" "$T/layer/a/src/test/java"; printf '%s\n' "$1" > "$T/layer/a/src/main/java/A.kt"; }
judge() { EU_KEEPS_LAYER="$T/layer" "${C[@]}" "$T/next.apk" --last "$T/last.apk"; }
lay 'val p = context.getSharedPreferences("eutube_phone", 0)'
judge >/dev/null; is "a layer that opens a listed store holds" "$?" "0"
lay 'val p = context.getSharedPreferences("eutube_new_thing", 0)'
o=$(judge); is "a layer that opens a store nobody listed fails" "$?" "1"; has "  and is named" "$o" "opens the store 'eutube_new_thing'"
lay 'private const val PREFS = "eutube_other"
val p = context.getSharedPreferences(PREFS, 0)'
o=$(judge); is "  through a constant too" "$?" "1"; has "  and is named" "$o" "opens the store 'eutube_other'"
lay 'val p = context.getSharedPreferences(nameOf(x), 0)'
o=$(judge); is "a store whose name cannot be read fails" "$?" "1"; has "  and is said" "$o" "cannot be read here"
lay 'fun wipe() { prefs.edit().clear().apply() }'
o=$(judge); is "a layer that empties a store fails" "$?" "1"; has "  and is said, with its line" "$o" "A.kt:1: empties a whole store"
lay 'if (BuildConfig.VERSION_CODE != seen) reset()'
o=$(judge); is "a layer that acts on the version number fails" "$?" "1"; has "  and is said" "$o" "asks the version number"
lay 'context.deleteSharedPreferences("eutube_phone")'
judge >/dev/null; is "a layer that deletes a store fails" "$?" "1"
lay '<action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>'
mv "$T/layer/a/src/main/java/A.kt" "$T/layer/a/src/main/AndroidManifest.xml"
o=$(judge); is "a layer that listens for its own update fails" "$?" "1"; has "  and is said" "$o" "acts when the app is updated"
lay 'val ok = 1'; echo 'prefs.edit().clear().apply()' > "$T/layer/a/src/test/java/T.kt"
judge >/dev/null; is "a test of the layer may empty its own made-up store" "$?" "0"

# THE LIST ITSELF
sed 's/^prefs  eutube_films/store  eutube_films/' "$LIST" > "$T/bad.list"
EU_KEEPS_LIST="$T/bad.list" "${C[@]}" "$T/next.apk" --no-last >/dev/null 2>&1; is "a line of the list that is not understood stops the check" "$?" "1"
grep -v '^prefs  eutube_carrier' "$LIST" > "$T/short.list"
o=$(EU_KEEPS_LIST="$T/short.list" "${C[@]}" "$T/next.apk" --no-last); is "a store taken OUT of the list while the layer still opens it fails" "$?" "1"; has "  and is named" "$o" "opens the store 'eutube_carrier'"

echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
