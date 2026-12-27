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
    echo "${TOP:-}<application android:label=\"made up\" android:debuggable=\"$dbg\" ${APP-$SAFE}>${PARTS:-}$GRANTS</application></manifest>"; } > "$T/m.xml"
  "$AAPT2" link -o "$out" --manifest "$T/m.xml" -I "$JAR" "$T/res.zip" >"$T/link.log" 2>&1 || { echo "NOT RUN: aapt2 could not make $out"; cat "$T/link.log"; exit 2; }
}
# (what eusafe's own manifest says of itself as a whole, and its one provider that grants: eusafe/exported.allow's "=" and "^" lines)
mkdir -p "$T/res/xml"
echo '<data-extraction-rules><cloud-backup><exclude domain="root" path="."/></cloud-backup><device-transfer><exclude domain="file" path="."/></device-transfer></data-extraction-rules>' > "$T/res/xml/rules.xml"
echo '<data-extraction-rules><cloud-backup><include domain="file" path="."/></cloud-backup></data-extraction-rules>' > "$T/res/xml/carries.xml"
echo '<paths><cache-path name="scan" path="scan/"/></paths>' > "$T/res/xml/paths.xml"
"$AAPT2" compile --dir "$T/res" -o "$T/res.zip" >/dev/null 2>&1 || { echo "NOT RUN: aapt2 could not compile the made-up rules"; exit 2; }
SAFE='android:allowBackup="false" android:fullBackupContent="false" android:dataExtractionRules="@xml/rules"'
GRANTS='<provider android:name="androidx.core.content.FileProvider" android:authorities="made.up.scan" android:exported="false" android:grantUriPermissions="true"/>'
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
cp "$T/good.apk" "$T/right/eusafe-2026-12-24.apk"   # (the other apps may be left out of a release; what is in it is judged: below)
o=$("${C[@]}" --release "$T/right"); is "eusafe there and within its list passes" "$?" "0"; has "  and says it judged it" "$o" "eusafe-2026-12-24.apk: .* every one in its list"
cp "$T/over.apk" "$T/wrong/eusafe-2026-12-24.apk"
"${C[@]}" --release "$T/wrong" >/dev/null; is "eusafe there with INTERNET fails" "$?" "1"
cp "$T/debug.apk" "$T/dbg/eusafe-2026-12-24.apk"
o=$("${C[@]}" --release "$T/dbg"); is "a debuggable eusafe in a release fails" "$?" "1"; has "  and is said" "$o" "DEBUGGABLE"

# WHAT OTHER APPS CAN REACH, on the built file (eusafe/exported.allow; docs/EUSAFE.md §14.46)
part() { echo "<$1 android:name=\"$2\" android:exported=\"true\" ${3:+android:permission=\"$3\"}/>"; }
OWN=$(awk '!/^#/ && $1 != "+" && $1 != "=" && $1 != "^" && NF >= 2 { kind = ($1 ~ /Activity$/) ? "activity" : ($1 ~ /Provider$/) ? "provider android:authorities=\"made.up\"" : "service"
  printf "<%s android:name=\"%s\" android:exported=\"true\"%s/>", kind, $1, ($2 == "open") ? "" : " android:permission=\"" $2 "\"" }' eusafe/exported.allow)
SEAM='<permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="signature"/>'
export TOP="$SEAM"
PARTS="$OWN<activity android:name=\"com.madeup.Closed\" android:exported=\"false\"/>" apk "$T/parts.apk" false
PARTS="$OWN$(part receiver androidx.madeup.LibraryReceiver android.permission.DUMP)" apk "$T/more.apk" false
PARTS="$(echo "$OWN" | sed 's/ android:permission="android.permission.BIND_AUTOFILL_SERVICE"//')" apk "$T/bare.apk" false
PARTS="$OWN<receiver android:name=\"com.madeup.Silent\"><intent-filter><action android:name=\"made.up.GO\"/></intent-filter></receiver>" apk "$T/silent.apk" false
o=$("${C[@]}" --exported "$T/parts.apk" eusafe/exported.allow); is "eusafe's own open parts pass" "$?" "0"; has "  and are counted" "$o" "7 parts other apps can reach"
o=$("${C[@]}" --exported "$T/more.apk" eusafe/exported.allow); is "a library's open listener beside them fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*androidx.madeup.LibraryReceiver"
o=$("${C[@]}" --exported "$T/bare.apk" eusafe/exported.allow); is "the fill service with its guard gone fails" "$?" "1"; has "  and is said" "$o" "guards com.eumeter.keys.fill.FillService with open"
o=$("${C[@]}" --exported "$T/silent.apk" eusafe/exported.allow); is "a part with a filter that does not say is counted as open" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*com.madeup.Silent"
# what a guard is worth, what cannot be read, a provider's other permissions, what an open part answers (§14.47)
TOP='<permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="normal"/>' PARTS="$OWN" apk "$T/normal.apk" false
o=$("${C[@]}" --exported "$T/normal.apk" eusafe/exported.allow); is "the family's guard at a level any app may hold fails" "$?" "1"; has "  and is said" "$o" "FAMILY_SEAM.*not a signature permission"
TOP="" PARTS="$OWN" apk "$T/undeclared.apk" false
o=$("${C[@]}" --exported "$T/undeclared.apk" eusafe/exported.allow); is "a guard the app does not declare fails" "$?" "1"; has "  and is said" "$o" "does not declare"
TOP="$SEAM<permission android:name=\"com.madeup.OTHER\" android:protectionLevel=\"dangerous\"/>" PARTS="$OWN" apk "$T/weak.apk" false
o=$("${C[@]}" --exported "$T/weak.apk" eusafe/exported.allow); is "any permission the app declares below signature fails" "$?" "1"; has "  and is named" "$o" "declares com.madeup.OTHER"
# (a value written as a reference: aapt2 will not link one into a made-up APK without resources, so the reader is given the tree it would print)
o=$(python3 -I - "$T/parts.apk" <<'PY'
import importlib.util, subprocess, sys
spec = importlib.util.spec_from_file_location("gate", "scripts/release/check-apk-permissions.py"); gate = importlib.util.module_from_spec(spec); spec.loader.exec_module(gate)
real = subprocess.run
def run(cmd, **kw):
    r = real(cmd, **kw)
    if "xmltree" in cmd:
        r.stdout = r.stdout.replace('E: application', 'E: application', 1) + (
            "    E: application (line=9)\n      E: receiver (line=10)\n"
            '        A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.madeup.ByReference" (Raw: "com.madeup.ByReference")\n'
            "        A: http://schemas.android.com/apk/res/android:exported(0x01010010)=@0x7f020003\n")
    return r
gate.subprocess.run = run
sys.exit(0 if gate.check_exported(sys.argv[1], "eusafe/exported.allow") else 1)
PY
); is "an exported value that cannot be read counts as open" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*com.madeup.ByReference"
PARTS="$(echo "$OWN" | sed 's|<provider |<provider android:readPermission="com.madeup.READ" |')" apk "$T/read.apk" false
o=$("${C[@]}" --exported "$T/read.apk" eusafe/exported.allow); is "a provider with a read permission of its own fails" "$?" "1"; has "  and is said" "$o" "read or write permission of its own"
PARTS="$(echo "$OWN" | sed 's|<activity android:name="com.eumeter.keys.MainActivity" android:exported="true"/>|<activity android:name="com.eumeter.keys.MainActivity" android:exported="true"><intent-filter><action android:name="android.intent.action.SEND"/><data android:mimeType="text/plain"/></intent-filter><intent-filter><action android:name="android.intent.action.VIEW"/><data android:scheme="https"/></intent-filter></activity>|; s|<activity android:name="com.eumeter.keys.CodeActivity" android:exported="true"/>|<activity android:name="com.eumeter.keys.CodeActivity" android:exported="true"><intent-filter><action android:name="android.intent.action.VIEW"/><data android:scheme="otpauth"/></intent-filter></activity>|')" apk "$T/door.apk" false
o=$("${C[@]}" --exported "$T/door.apk" eusafe/exported.allow); is "a new door on the open screen fails" "$?" "1"; has "  the share target is named" "$o" "MainActivity answers \"android.intent.action.SEND -\""; has "  the new link is named" "$o" "MainActivity answers \"android.intent.action.VIEW https\""
if echo "$o" | grep -q "VIEW otpauth"; then fail=$((fail+1)); echo "  FAIL the written code link was refused"; else pass=$((pass+1)); fi
mkdir "$T/open"; cp "$T/more.apk" "$T/open/eusafe-2026-12-24.apk"
o=$("${C[@]}" --release "$T/open"); is "a release whose eusafe leaves more open fails" "$?" "1"; has "  and is named" "$o" "androidx.madeup.LibraryReceiver"

# THE SIXTH READ'S MANIFESTS (2026-12-25, docs/EUSAFE.md §14.48): each passed the gate with exit 0
E=eusafe/exported.allow
ex() { "${C[@]}" --exported "$1" $E; }
# a. an attribute written without android: is not Android's (Android reads android:exported="true"; the gate read the later plain "false")
PARTS="$OWN<receiver android:name=\"com.madeup.Typo\" android:exported=\"true\" exported=\"false\"><intent-filter><action android:name=\"made.up.GO\"/></intent-filter></receiver>" apk "$T/typo.apk" false
o=$(ex "$T/typo.apk"); is "a receiver open to Android and closed in plain words fails" "$?" "1"; has "  as open" "$o" "leaves com.madeup.Typo open"; has "  and the plain twin is said" "$o" "exported=\"false\" written without Android's namespace"
PARTS="$OWN<provider android:name=\"com.madeup.TypoProvider\" android:authorities=\"made.up.typo\" android:exported=\"true\" exported=\"false\" permission=\"com.eumeter.permission.FAMILY_SEAM\"/>" apk "$T/typop.apk" false
o=$(ex "$T/typop.apk"); is "a provider the same way fails" "$?" "1"; has "  as open" "$o" "leaves com.madeup.TypoProvider open"; has "  and its plain guard is said" "$o" "permission=\"com.eumeter.permission.FAMILY_SEAM\" written without"
TOP='<permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="normal" protectionLevel="signature"/>' PARTS="$OWN" apk "$T/typol.apk" false
o=$(ex "$T/typol.apk"); is "a guard that is signature only in plain words fails" "$?" "1"; has "  by the level Android reads" "$o" "FAMILY_SEAM.*not a signature permission"
PARTS="$OWN<activity android:name=\"com.madeup.Closed\" android:exported=\"false\" exported=\"false\"/>" apk "$T/typoc.apk" false
o=$(ex "$T/typoc.apk"); is "a plain twin fails even where it says what Android reads" "$?" "1"; has "  and is named" "$o" "com.madeup.Closed"
# b. a part named twice: the unguarded one first, the real one after it
TWICE='<service android:name="com.eumeter.keys.LockTileService" android:exported="true"/>'
PARTS="$TWICE$OWN" apk "$T/twice1.apk" false
o=$(ex "$T/twice1.apk"); is "a part named twice, the open one first, fails" "$?" "1"; has "  as named twice" "$o" "names com.eumeter.keys.LockTileService on more than one part"; has "  and the open one is judged too" "$o" "guards com.eumeter.keys.LockTileService with open"
PARTS="$OWN$TWICE" apk "$T/twice2.apk" false
o=$(ex "$T/twice2.apk"); is "and the open one last" "$?" "1"; has "  as named twice" "$o" "on more than one part"
PARTS="$OWN<activity android:name=\"com.madeup.Closed\" android:exported=\"false\"/><activity android:name=\"com.madeup.Closed\" android:exported=\"false\"/>" apk "$T/twice3.apk" false
o=$(ex "$T/twice3.apk"); is "two closed parts of one name fail too" "$?" "1"
# c. never judged at all: backups, a shared user id, a provider that grants without being exported
APP='android:allowBackup="true" android:fullBackupContent="false" android:dataExtractionRules="@xml/rules"' PARTS="$OWN" apk "$T/backup.apk" false
o=$(ex "$T/backup.apk"); is "allowBackup=true fails" "$?" "1"; has "  and is said" "$o" "says allowBackup=true on <application>; $E says false"
APP='' PARTS="$OWN" apk "$T/nobackup.apk" false
o=$(ex "$T/nobackup.apk"); is "allowBackup not said (Android's default is yes) fails" "$?" "1"; has "  and is said" "$o" "says allowBackup=- on <application>"
APP='android:allowBackup="false" android:fullBackupContent="false" android:dataExtractionRules="@xml/carries"' PARTS="$OWN" apk "$T/carries.apk" false
o=$(ex "$T/carries.apk"); is "backup rules that include something fail" "$?" "1"; has "  and are said" "$o" "backup rules (dataExtractionRules) that include something"
APP="$SAFE android:testOnly=\"true\"" PARTS="$OWN" apk "$T/testonly.apk" false
o=$(ex "$T/testonly.apk"); is "testOnly fails" "$?" "1"; has "  and is said" "$o" "says testOnly=true"
APP="$SAFE android:usesCleartextTraffic=\"true\"" PARTS="$OWN" apk "$T/clear.apk" false
o=$(ex "$T/clear.apk"); is "cleartext traffic fails" "$?" "1"; has "  and is said" "$o" "says usesCleartextTraffic=true"
APP="$SAFE android:backupAgent=\"com.madeup.Agent\"" PARTS="$OWN" apk "$T/agent.apk" false
o=$(ex "$T/agent.apk"); is "a backup agent fails" "$?" "1"; has "  and is said" "$o" "says backupAgent=com.madeup.Agent"
PARTS="$OWN" apk "$T/dbgparts.apk" true
o=$(ex "$T/dbgparts.apk"); is "debuggable fails here too" "$?" "1"; has "  and is said" "$o" "says debuggable=true"
sed 's|package="com.madeup.keys"|package="com.madeup.keys" android:sharedUserId="com.madeup.shared"|' "$T/m.xml" > "$T/m2.xml"
sed -i 's|android:debuggable="true"|android:debuggable="false"|' "$T/m2.xml"
"$AAPT2" link -o "$T/shared.apk" --manifest "$T/m2.xml" -I "$JAR" "$T/res.zip" >/dev/null 2>&1 || { echo "NOT RUN: aapt2 could not make shared.apk"; exit 2; }
o=$(ex "$T/shared.apk"); is "a shared user id fails" "$?" "1"; has "  and is said" "$o" "says sharedUserId=com.madeup.shared on <manifest>"
PARTS="$OWN<provider android:name=\"com.madeup.Lends\" android:authorities=\"made.up.lends\" android:exported=\"false\" android:grantUriPermissions=\"true\"/>" apk "$T/lends.apk" false
o=$(ex "$T/lends.apk"); is "a provider that is not exported and grants fails" "$?" "1"; has "  and is named" "$o" "the provider com.madeup.Lends grants its files one by one"
PARTS="$OWN<provider android:name=\"com.madeup.LendsSome\" android:authorities=\"made.up.some\" android:exported=\"false\"><grant-uri-permission android:pathPrefix=\"/x\"/></provider>" apk "$T/lends2.apk" false
o=$(ex "$T/lends2.apk"); is "and one that grants by path" "$?" "1"; has "  and is named" "$o" "com.madeup.LendsSome grants"
TOP="$SEAM<instrumentation android:name=\"com.madeup.Inside\" android:targetPackage=\"com.madeup.keys\"/>" PARTS="$OWN" apk "$T/instr.apk" false
o=$(ex "$T/instr.apk"); is "an instrumentation fails" "$?" "1"; has "  and is said" "$o" "carries an <instrumentation>"
# with no list: only what is safe by itself passes, and what an APK says is printed
"${C[@]}" --attributes "$T/parts.apk" >/dev/null; is "with no list, eusafe's own attributes do not pass (they must be written)" "$?" "1"
APP='android:allowBackup="false"' GRANTS="" PARTS="" apk "$T/plain.apk" false
o=$("${C[@]}" --attributes "$T/plain.apk"); is "with no list, an app that says only allowBackup=false passes" "$?" "0"; has "  and it is printed" "$o" "plain.apk: allowBackup=false"
mkdir "$T/whole"; cp "$T/backup.apk" "$T/whole/eusafe-2026-12-25.apk"
o=$("${C[@]}" --release "$T/whole"); is "a release whose eusafe allows backups fails" "$?" "1"; has "  and is said" "$o" "allowBackup=true"

# EVERY PHONE APP HAS A LIST (2026-12-26, docs/PERMISSIONS.md): each judged against its own, and every .apk that goes out judged
"${C[@]}" --lists >/dev/null; is "every phone app has a list, each line with its reason" "$?" "0"
python3 -I scripts/release/permissions-doc.py --check >/dev/null; is "docs/PERMISSIONS.md says what the lists say" "$?" "0"
# (the lists as a whole, in a copy: one of the never-internet apps' made to name it, one gone, one line with no reason)
lists() { # lists <what to do in the copy>: what --lists then says, and its exit
  rm -rf "$T/copy"; mkdir -p "$T/copy/scripts/release"; cp scripts/release/check-apk-permissions.py "$T/copy/scripts/release/"
  for l in */permissions.allow; do mkdir -p "$T/copy/$(dirname "$l")"; cp "$l" "$T/copy/$l"; done
  ( cd "$T/copy" && eval "$1" && python3 -I scripts/release/check-apk-permissions.py --lists )
}
lists true >/dev/null; is "the lists pass in a copy as they stand" "$?" "0"
o=$(lists 'echo "android.permission.INTERNET  made up" >> eubooks/permissions.allow'); is "a never-internet app's list that names INTERNET fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED: eubooks/permissions.allow names android.permission.INTERNET"
o=$(lists 'rm eumusic/permissions.allow'); is "a phone app with no list fails" "$?" "1"; has "  and is named" "$o" "NO LIST: eumusic"
o=$(lists 'echo "android.permission.CAMERA" >> euview/permissions.allow'); is "a line with no reason fails" "$?" "1"; has "  and is named" "$o" "NO REASON: euview/permissions.allow names android.permission.CAMERA"
o=$(lists 'mkdir eunothing && echo "android.permission.CAMERA  made up" > eunothing/permissions.allow'); is "a list of no phone app fails" "$?" "1"; has "  and is named" "$o" "NOT KNOWN: eunothing/permissions.allow"
# made <file> <list> <extra permission…>: a made-up app that lists exactly what <list> names, and what is named beside it
made() {
  local out="$1" list="$2"; shift 2
  { echo '<?xml version="1.0" encoding="utf-8"?>'
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.madeup.app" android:versionCode="1">'
    echo '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>'
    for p in $(sed -n 's/^\([A-Za-z][A-Za-z0-9_.]*\).*/\1/p' "$list") "$@"; do echo "<uses-permission android:name=\"$p\"/>"; done
    echo '<application android:label="made up" android:allowBackup="false"/></manifest>'; } > "$T/m.xml"
  "$AAPT2" link -o "$out" --manifest "$T/m.xml" -I "$JAR" >"$T/link.log" 2>&1 || { echo "NOT RUN: aapt2 could not make $out"; cat "$T/link.log"; exit 2; }
}
NEVER="eumeter eusafe eubooks eukeyboard eumusic eutime eucalendar euhome euview eufiles eustudio eureferences"
n=0
for list in */permissions.allow; do
  app=$(dirname "$list"); [ "$app" = app ] && app=eumeter; n=$((n+1))
  made "$T/own.apk" "$list"; "${C[@]}" "$T/own.apk" "$list" >/dev/null; is "$app: what its list names passes" "$?" "0"
  made "$T/more.apk" "$list" com.madeup.permission.NOBODY_ASKED
  o=$("${C[@]}" "$T/more.apk" "$list"); is "$app: one permission more fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*com.madeup.permission.NOBODY_ASKED"
  case " $NEVER " in *" $app "*)
    made "$T/net.apk" "$list" android.permission.INTERNET
    o=$("${C[@]}" "$T/net.apk" "$list"); is "$app: INTERNET fails" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*android.permission.INTERNET"
    # ... and a list that was made to name it does not let it through, nor pass as a list
    mkdir -p "$T/lists/$(dirname "$list")"; { cat "$list"; echo "android.permission.INTERNET  made up: somebody wrote it in"; } > "$T/lists/$list"
    o=$("${C[@]}" "$T/net.apk" "$T/lists/$list"); is "$app: INTERNET fails though the list names it" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED.*android.permission.INTERNET" ;;
  esac
done
is "the lists found are the family's twenty-one" "$n" "21"
# a gathered release: eusafe must be there; another app may be left out; what IS there is judged, and nothing else is there
mkdir "$T/r1" "$T/r2" "$T/r3" "$T/r4" "$T/r5" "$T/r6"
made "$T/meter.apk" app/permissions.allow; made "$T/metermore.apk" app/permissions.allow android.permission.CAMERA
cp "$T/good.apk" "$T/r1/eusafe-2026-12-26.apk"; cp "$T/meter.apk" "$T/r1/eumeter-2026-12-26.apk"
o=$("${C[@]}" --release "$T/r1"); is "eusafe and eumeter, each within its list, pass" "$?" "0"; has "  eumeter was judged by app/permissions.allow" "$o" "eumeter-2026-12-26.apk: .* every one in its list"; has "  an app left out is said" "$o" "(eumessages is not in this release)"
cp "$T/good.apk" "$T/r2/eusafe-2026-12-26.apk"; cp "$T/metermore.apk" "$T/r2/eumeter-2026-12-26.apk"
o=$("${C[@]}" --release "$T/r2"); is "eumeter with the camera beside its list fails the release" "$?" "1"; has "  and is named" "$o" "NOT ALLOWED: eumeter-2026-12-26.apk lists android.permission.CAMERA, which app/permissions.allow"
cp "$T/good.apk" "$T/r3/eusafe-2026-12-26.apk"; cp "$T/meter.apk" "$T/r3/eunothing-2026-12-26.apk"
o=$("${C[@]}" --release "$T/r3"); is "an .apk of no app with a list fails the release" "$?" "1"; has "  and is named" "$o" "NOT JUDGED: eunothing-2026-12-26.apk"
cp "$T/good.apk" "$T/r4/eusafe-2026-12-26.apk"; cp "$T/meter.apk" "$T/r4/eumeter-2026-12-26.apk"; cp "$T/metermore.apk" "$T/r4/eumeter-release.apk"
o=$("${C[@]}" --release "$T/r4"); is "an app's .apk under another name beside the judged one fails" "$?" "1"; has "  and is named" "$o" "NOT JUDGED: eumeter-release.apk"
cp "$T/good.apk" "$T/r5/eusafe-2026-12-26.apk"; cp "$T/meter.apk" "$T/r5/eumeter-2026-12-26.apk"; cp "$T/meter.apk" "$T/r5/eumeter.apk"
"${C[@]}" --release "$T/r5" >/dev/null; is "the same file again under the app's plain name (euinstaller.apk) passes" "$?" "0"
cp "$T/good.apk" "$T/r6/eusafe-2026-12-26.apk"; cp "$T/meter.apk" "$T/r6/eumeter-2026-12-26.apk"; cp "$T/metermore.apk" "$T/r6/eumeter.apk"
o=$("${C[@]}" --release "$T/r6"); is "another file under the app's plain name fails" "$?" "1"; has "  and is named" "$o" "NOT JUDGED: eumeter.apk"

echo "check-apk-permissions: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
