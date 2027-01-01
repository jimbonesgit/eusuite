#!/usr/bin/env bash
# publish-release.sh --early from end to end, publishing nothing: on a throwaway copy of this checkout, with keys made
# for the test, a home of its own, and a stand-in for "gh" that keeps "releases" in a folder. No network, no real key.
#
#   scripts/release/test-early-publish.sh [<folder with euinstaller-release.apk and eumusic-release.apk>]
#
# With euinstaller-newer.apk and eumusic-newer.apk in that folder (with a higher number than both) the small release is tried too.
# The two apps' release builds are read from this checkout (or that folder); their own signature is replaced.
set -uo pipefail
cd "$(dirname "$0")/../.."
SRC=$PWD; APKS=${1:-}
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-early-publish.XXXXXX"); trap '[ "${KEEP:-0}" = 1 ] && echo "kept: $T" || rm -rf "$T"' EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
is() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1 (got '$2', wanted '$3')"; fi; }
said() { if grep -q -- "$2" "$T/out"; then ok "$1"; else bad "$1"; tail -5 "$T/out" | sed 's/^/       /'; fi; }

mkdir -p "$T/home/Android" "$T/bin" "$T/gh" "$T/tmp"; ln -s ~/Android/Sdk "$T/home/Android/Sdk"
KT=$(command -v keytool || ls ~/Downloads/android-studio-*/android-studio/jbr/bin/keytool ~/.gradle/jdks/*/bin/keytool 2>/dev/null | head -1)
[ -n "$KT" ] || { echo "NOT RUN: no keytool"; exit 1; }
ln -s "$KT" "$T/bin/keytool"
export EU_PUBLISH_WAIT=0 HOME="$T/home" PATH="$T/bin:$PATH" TMPDIR="$T/tmp" FAKE_GH="$T/gh"; unset GH_TOKEN
git clone -q --shared "$SRC" "$T/repo" && cd "$T/repo" && git checkout -q -B main || exit 1
# what is not committed yet of these scripts counts too
(cd "$SRC" && git diff HEAD --name-only -- scripts store; cd "$SRC" && git ls-files -o --exclude-standard -- scripts) | while read -r f; do [ -f "$SRC/$f" ] && install -D "$SRC/$f" "$f"; done
# (what an APK may list is test-apk-permissions.sh's to test, on builds of the day: in this throwaway copy that check only
# says yes, or no when told to, so that it can be seen to stop an early release as it stops a public one)
printf 'import os, sys\nif os.environ.get("FAKE_GATE"): sys.exit("NOT ALLOWED: on purpose")\nprint("(a stand-in)")\n' > "$T/gate"
{ echo 'if __name__ == "__main__":'; sed 's/^/    /' "$T/gate"; echo '    sys.exit(0)'; cat scripts/release/check-apk-permissions.py; } > "$T/gate2" && mv "$T/gate2" scripts/release/check-apk-permissions.py   # (permissions-doc.py reads the rest of it)
"$KT" -genkeypair -keystore "$T/t.jks" -storepass throwaway -keypass throwaway -alias t -keyalg RSA -dname CN=test -validity 9999 >/dev/null 2>&1
printf 'storeFile=%s\nstorePassword=throwaway\nkeyAlias=t\nkeyPassword=throwaway\n' "$T/t.jks" > keystore.properties
openssl ecparam -name prime256v1 -genkey -noout -out eu-index-key.pem 2>/dev/null; openssl ec -in eu-index-key.pem -pubout -out scripts/release/eu-index-public.pem 2>/dev/null
SIGN=$(ls -d "$HOME"/Android/Sdk/build-tools/*/apksigner | sort -V | tail -1)
# (the family's own way of signing needs the family's keys: here a signature with the test's key stands for it)
printf '#!/bin/sh\n"%s" sign --ks "%s" --ks-pass pass:throwaway --out "$2" "$1" && touch -r "$1" "$2"; rm -f "$2.idsig"\n' "$SIGN" "$T/t.jks" > scripts/release/family-sign.sh
for a in euinstaller eumusic; do
  f=${APKS:-$SRC/$a/build/outputs/apk/release}/$a-release.apk; [ -f "$f" ] || { echo "NOT RUN: no $f"; exit 1; }
  mkdir -p "$a/build/outputs/apk/release"; scripts/release/family-sign.sh "$f" "$a/build/outputs/apk/release/$a-release.apk" 2>/dev/null; touch "$a/build/outputs/apk/release/$a-release.apk"
done
cat > "$T/bin/gh" <<'PY'
#!/usr/bin/env python3
# "gh" for the test: releases are folders. FAKE_GH_FAIL=<word>: a call holding that word fails ("=<words>": a call that is
# exactly those). FAKE_GH_DROP=<n>: the first n uploads of an .apk fail, as on a line that drops.
import json, os, shutil, sys
R = os.environ["FAKE_GH"]; a = sys.argv[1:]
open(os.path.join(R, "log"), "a").write(" ".join(x for x in a if not x.startswith("/")) + "\n")
W = os.environ.get("FAKE_GH_FAIL"); C = " ".join(a[:3])
if W and (C == W[1:] if W[0] == "=" else W in C): sys.exit("gh: failed on purpose")
if a[:2] == ["auth", "token"]: print("t"); sys.exit()
if a[:2] == ["api", "user"]: print("jimbonesgit"); sys.exit()
if a[:2] == ["repo", "view"]: sys.exit()
assert a[0] == "release", a
opts, pos, i = {}, [], 2
while i < len(a):
    if a[i] in ("--repo", "--target", "--title", "--notes", "--notes-file", "--pattern", "--dir", "--json", "-q"): opts[a[i]] = a[i + 1]; i += 2
    elif a[i].startswith("--"): opts[a[i].split("=")[0]] = a[i].partition("=")[2] or "true"; i += 1
    else: pos.append(a[i]); i += 1
def meta(t): return json.load(open(os.path.join(R, t, ".meta")))
def latest():
    rs = [t for t in os.listdir(R) if os.path.isdir(os.path.join(R, t)) and meta(t)["latest"]]
    return max(rs, key=lambda t: meta(t)["n"]) if rs else None
tag = pos[0] if pos and a[1] != "create" else (latest() if a[1] in ("view", "download") else pos[0])
d = os.path.join(R, tag) if tag else None
if a[1] == "create":
    assert not os.path.exists(d), "there already"
    pre = "--prerelease" in opts; assert not (pre and opts.get("--latest") != "false"), "a pre-release that asks to be latest"
    os.makedirs(d); [shutil.copy(f, d) for f in pos[1:]]
    json.dump(dict(pre=pre, draft="--draft" in opts, latest=not pre, n=len(os.listdir(R))), open(os.path.join(d, ".meta"), "w"))
elif d is None or not os.path.isdir(d): sys.exit("release not found")
elif a[1] == "view":
    j = opts.get("--json")
    if j == "assets": print(json.dumps(dict(assets=[dict(name=f, size=os.path.getsize(os.path.join(d, f)), state="uploaded") for f in os.listdir(d) if f != ".meta"])))
    elif j: print(str(meta(tag)["draft" if j == "isDraft" else "pre"]).lower())
elif a[1] == "edit":
    assert opts.get("--draft") == "false" and opts.get("--latest") == "false"; m = meta(tag); m["draft"] = False
    json.dump(m, open(os.path.join(d, ".meta"), "w"))
elif a[1] == "download":
    f = os.path.join(d, opts["--pattern"]); os.path.exists(f) or sys.exit("no assets match"); shutil.copy(f, opts["--dir"])
elif a[1] == "upload":
    k = os.path.join(R, ".dropped"); n = int(open(k).read()) if os.path.exists(k) else 0
    if pos[1].endswith(".apk") and n < int(os.environ.get("FAKE_GH_DROP", "0")): open(k, "w").write(str(n + 1)); sys.exit("HTTP 408: Upload body timed out")
    for f in pos[1:]:
        assert "--clobber" in opts or not os.path.exists(os.path.join(d, os.path.basename(f))); shutil.copy(f, d)
PY
chmod +x "$T/bin/gh"
DAY=$(date +%F); O=$HOME/eusuite-release
num() { python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); print(max(e["versionCode"] for e in d["phone"]))' "$1"; }
pub() { scripts/publish-release.sh "$@" > "$T/out" 2>&1; rc=$?; }
releases() { ls "$T/gh" | grep -v '^log$' | paste -sd' '; }

echo "== gathering publishes nothing"
pub --early; is "--early gathers" "$rc" 0; said "  and says nothing was published" "Nothing was published"
is "  no release was made" "$(releases)" ""; [ -s "$T/gh/log" ] && bad "  gh was called" || ok "  gh was not even called"
is "  the list is the early one, alone" "$(cd "$O/early-$DAY" && ls eu-early.json eu-index.json 2>/dev/null)" eu-early.json
is "  no newcomer's file" "$(ls "$O/early-$DAY" | grep -c '^euinstaller\.\(apk\|deb\)$')" 0
grep -q '^EARLY builds' "$O/early-$DAY/NOTES.md" && ok "  its notes say what it is" || bad "  its notes say what it is"

echo "== the public path is as it was"
pub; is "a plain run gathers" "$rc" 0; is "  the public list, alone" "$(cd "$O/$DAY" && ls eu-early.json eu-index.json 2>/dev/null)" eu-index.json
is "  of format 1, with no channel" "$(python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); print(d["format"], "channel" in d)' "$O/$DAY/eu-index.json")" "1 False"
pub --go; is "--go publishes" "$rc" 0; is "  as the latest" "$(gh release view >/dev/null && releases)" "$DAY"

echo "== early builds no newer than the public release"
pub --early --go; is "are not published" "$rc" 1; said "  and it says why, with the numbers" "nobody would be offered them"; is "  nothing was made" "$(releases)" "$DAY"

echo "== newer ones"
older() { python3 -I - "$1" "$2" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); [e.update(versionCode=int(sys.argv[2])) for e in d["phone"]]; json.dump(d, open(sys.argv[1], "w"))
PY
}
older "$T/gh/$DAY/eu-index.json" 2026120101    # (as if the public release had been made before)
FAKE_GH_FAIL="release create early" pub --early --go; is "stopped before the early release" "$rc" 1; is "  only the public one is there" "$(releases)" "$DAY"
FAKE_GH_DROP=99 pub --early --go; is "a line that keeps dropping: not published" "$rc" 1; said "  and how to go on" "Go on with: scripts/release/publish-early.sh"
is "  what is up is a draft nobody sees, and there is no pointer" "$(gh release view "early-$DAY" --json isDraft) $(releases)" "true $DAY early-$DAY"
rm -f "$T/gh/.dropped"; n=$(grep -c "^release upload" "$T/gh/log")
FAKE_GH_DROP=2 GH_OWNER_REPO=jimbonesgit/eusuite scripts/release/publish-early.sh "$O/early-$DAY" "early-$DAY" > "$T/out" 2>&1; is "gone on with, over two more drops: published" "$?" 0; said "  in words" "PUBLISHED as early builds"
is "  a draft no more" "$(gh release view "early-$DAY" --json isDraft)" false
is "  every file is there" "$(ls "$T/gh/early-$DAY" | paste -sd' ')" "$(ls "$O/early-$DAY" | paste -sd' ')"
[ "$(($(grep -c "^release upload" "$T/gh/log") - n))" -le 8 ] && ok "  and what was up already was not sent again" || bad "  files were sent twice"
is "  a dated pre-release and the pointer" "$(releases)" "$DAY early early-$DAY"
is "  both pre-releases" "$(gh release view early --json isPrerelease)$(gh release view "early-$DAY" --json isPrerelease)" truetrue
gh release download --pattern eu-index.json --dir "$T/tmp"; is "  the latest is still the public one" "$(num "$T/tmp/eu-index.json")" 2026120101
gh release download --pattern eu-early.json --dir "$T/tmp" 2>/dev/null && bad "  the public address shows an early list" || ok "  and has no early list at all"
is "  the pointer names the dated one" "$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["base"])' "$T/gh/early/eu-early.json")" "https://github.com/jimbonesgit/eusuite/releases/download/early-$DAY/"
cmp -s "$T/gh/early/eu-early.json.sig" "$T/gh/early-$DAY/eu-early.json.sig" && ok "  with its signature" || bad "  with its signature"

echo "== what stops a public release stops an early one"
FAKE_GATE=1 pub --early --go; is "a permission nobody asked for" "$rc" 1; is "  nothing more was made" "$(releases)" "$DAY early early-$DAY"

echo "== a second one the same day, cut off at the pointer"
sleep 1; FAKE_GH_FAIL="=release upload early" pub --early --go; is "says it is not finished" "$rc" 1; said "  and how to finish" "Run: scripts/release/publish-early.sh"
is "  .2 is there, the pointer still the first's" "$(releases) $(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["release"])' "$T/gh/early/eu-early.json")" "$DAY early early-$DAY early-$DAY.2 early-$DAY"
GH_OWNER_REPO=jimbonesgit/eusuite scripts/release/publish-early.sh "$O/early-$DAY.2" "early-$DAY.2" > "$T/out" 2>&1; is "finished by that command" "$?" 0
is "  the pointer is the second's" "$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["release"])' "$T/gh/early/eu-early.json")" "early-$DAY.2"
scripts/release/publish-early.sh "$O/early-$DAY" "early-$DAY" > "$T/out" 2>&1; is "the first is not put back over it" "$?" 1

echo "== a public list is not published as early, nor the other way round"
scripts/release/publish-early.sh "$O/$DAY" "early-$DAY.9" > "$T/out" 2>&1; is "a public folder is refused" "$?" 1
cp -r "$O/early-$DAY.2" "$T/x"; mv "$T/x/eu-early.json" "$T/x/eu-index.json"; mv "$T/x/eu-early.json.sig" "$T/x/eu-index.json.sig"
scripts/release/make-index.py --verify "$T/x" > "$T/out" 2>&1; is "an early list renamed is not good" "$?" 1; said "  and why" "not what belongs under that name"
scripts/release/make-index.py "$O/early-$DAY" "$DAY" > "$T/out" 2>&1; is "no public list is made beside an early one" "$?" 1
is "a public tag takes no early list" "$(mkdir "$T/y"; cp "$O/$DAY"/euinstaller-*.apk "$T/y"; scripts/release/make-index.py "$T/y" "$DAY" --early >/dev/null 2>&1; echo $?)" 1
echo "== a small release: only euinstaller new, the rest the last release's own files"
NEW=${APKS:-/nonexistent}/euinstaller-newer.apk
if [ ! -f "$NEW" ]; then echo "  NOT RUN: no euinstaller-newer.apk in the folder given"; else
  E=euinstaller/build/outputs/apk/release/euinstaller-release.apk; L=$T/last; cp -a "$O/$DAY" "$L"; before=$(releases); cp -p "$E" "$T/old.apk"
  sums() { (cd "$1" && sha256sum eumusic-*.apk *.deb | grep -v ' euinstaller'); }
  # (this copy builds no computer package: the last release has none of euinstaller's either)
  pub --only euinstaller --rest "$L"; is "an euinstaller that is not newer is refused" "$rc" 1; said "  in words" "not newer than the last release"
  scripts/release/family-sign.sh "$NEW" "$E" 2>/dev/null; touch "$E"
  pub --only euinstaller --rest "$L"; is "a newer one gathers" "$rc" 0; said "  nothing was published" "Nothing was published"; said "  and the command it names is the small one" "To publish: scripts/publish-release.sh --only euinstaller --rest "
  is "  every other file is the last release's" "$(sums "$O/$DAY")" "$(sums "$L")"
  is "  the newcomer's file is the new one" "$(sha256sum < "$O/$DAY/euinstaller.apk")" "$(sha256sum < "$O/$DAY/euinstaller-$DAY.apk")"
  python3 -I scripts/release/make-index.py --verify "$O/$DAY" >/dev/null 2>&1; is "  its list is good" "$?" 0
  is "  and no release was made" "$(releases)" "$before"
  pub --only euinstaller --rest "$L" --go; is "with --go it is published" "$rc" 0; is "  as the latest" "$(gh release view >/dev/null && ls "$T/gh/$DAY.2/euinstaller.apk" | wc -l)" 1
  rm -rf "$O"; cp -a "$L" "$T/keepl"; mkdir -p "$O"; mv "$T/keepl" "$O/$DAY"; h=$(cd "$O/$DAY" && sha256sum -- * | sha256sum)
  pub --only euinstaller --rest "$O/$DAY"; is "the same day as the last release: gathered" "$rc" 0
  is "  the last release's own folder is untouched" "$(cd "$O/$DAY" && sha256sum -- * | sha256sum)" "$h"; is "  and this one is .2" "$(ls "$O" | paste -sd' ')" "$DAY $DAY.2"
  F=$(ls "$L"/eumusic-*.apk); cp -p "$F" "$T/keepf"; printf x >> "$F"; pub --only euinstaller --rest "$L"; is "a last release with one byte changed is refused" "$rc" 1; said "  before anything is gathered" "not a whole release"
  cp -p "$T/keepf" "$F"; mv "$F" "$T/gone"; pub --only euinstaller --rest "$L"; is "and one with a file missing" "$rc" 1; mv "$T/gone" "$F"
  cp store/apps/eumusic.json "$T/page"; sed -i '0,/"line": "/s//"line": "New: /' store/apps/eumusic.json
  pub --only euinstaller --rest "$L"; is "another app's page that changed is refused" "$rc" 1; said "  by its name" "eumusic's store page"; cp "$T/page" store/apps/eumusic.json
  EM=eumusic/build/outputs/apk/release/eumusic-release.apk; cp -p "$EM" "$T/oldm.apk"
  pub --only euinstaller,eumusic --rest "$L"; is "two named and one of them not newer: refused" "$rc" 1; said "  by its name" "eumusic (phone) is not newer"
  if [ -f "$APKS/eumusic-newer.apk" ]; then scripts/release/family-sign.sh "$APKS/eumusic-newer.apk" "$EM" 2>/dev/null; touch "$EM"
    pub --only euinstaller,eumusic --rest "$L"; is "two named, both newer: gathered" "$rc" 0; said "  and it says both" "only euinstaller and eumusic are new"
    is "  the computer's packages are the last release's" "$(cd "$O/$DAY" && sha256sum *.deb)" "$(cd "$L" && sha256sum *.deb)"
    cp -p "$T/oldm.apk" "$EM"; touch "$EM"; else bad "NOT RUN: no eumusic-newer.apk in the folder given"; fi
  pub --only euinstaller,eutube --rest "$L"; is "an app whose computer package alone was there: refused" "$rc" 1; said "  in words" "no eutube that a small release could renew"
  pub --only euinstaller, --rest "$L"; is "a comma with nothing after it: refused" "$rc" 1
  rm "$E"; pub --only euinstaller --rest "$L"; is "the app not built: refused" "$rc" 1; said "  by its name" "euinstaller (phone) is missing"
  pub --only euoffice --rest "$L"; is "an app the last release has not: refused" "$rc" 1
  pub --only euinstaller; is "without the last release's folder: refused" "$rc" 1
  pub --early --only euinstaller --rest "$L"; is "not together with --early" "$rc" 1
fi
echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
