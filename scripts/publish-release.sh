#!/usr/bin/env bash
# Builds for other people: the phone apps signed with the release key and the computer's packages whole, gathered in
# one folder, and (with --go) put on github.com/jimbonesgit/eusuite as a release anyone can download. Never the private account.
#
#   scripts/publish-release.sh build    builds them (long: about an hour; one heavy job, waits for others)
#   scripts/publish-release.sh          gathers what is built into ~/eusuite-release/<date>/ and says what is in it
#   scripts/publish-release.sh --go     gathers, then publishes that folder as the release "<date>"
#                                       (a second one the same day is "<date>.2", and so on)
#   scripts/publish-release.sh --early        the same gathering into ~/eusuite-release/early-<date>/, for people who
#                                             switched "Try early builds" on (docs/EUINSTALLER.md, "Early builds")
#   scripts/publish-release.sh --early --go   gathers, then publishes it as the PRE-release "early-<date>": never
#                                             "latest", so nobody else meets it (scripts/release/publish-early.sh)
#
#   scripts/publish-release.sh --only <app>[,<app>] --rest <the last release's folder> [--go]
#       A SMALL RELEASE (2026-12-26): only what is named is new, every other file is the last release's own, not built and not
#       signed again, so nobody is offered an update that changes nothing (scripts/release/rest-of-release.py checks both ends).
#
# Only a phone app signed with the release key goes in (the family's apps talk to each other only when all carry the
# same key, so the set must be one key's). The layer apps' phone builds are made by their own scripts with --release.
# The computer's packages are the whole ones (each with its own Java), never the slimmed ones the installer makes.
# Publish the source first (scripts/publish-source.sh --go): a release is tagged on the public main.
set -u
cd "$(dirname "$0")/.."
OWNER=jimbonesgit; REPO=eusuite
PHONE=(app eusync euhome eumaps euweather euview eufiles eumessages eusafe eutime eubooks eucalendar eustudio eureferences eumusic euinstaller)
DESK=(desktop euhome-desktop eusync-desktop eufiles-desktop euview-desktop eumessages-desktop eusafe-desktop eutime-desktop
      euweather-desktop eubooks-desktop eucalendar-desktop eustudio-desktop eureferences-desktop euinstaller-desktop)
LAYER_APKS=(eubrowser/android/out/eubrowser.apk eumail/android/out/eumail.apk euoffice/android/out/euoffice.apk
            eutube/android/out/eutube-universal.apk    # (eutube's one file is for phones and TVs alike)
            eukeyboard/android/out/eukeyboard.apk)
name_of() { case "$1" in app|desktop) echo eumeter ;; *) echo "${1%-desktop}" ;; esac; }

if [ "${1:-}" = build ]; then
  # ONE NUMBER FOR THE WHOLE RELEASE (gradle/eu-version.properties, docs/EUINSTALLER.md "One number"): moved on first,
  # so every phone app built from here carries a versionCode above every release before it, and Android itself
  # refuses an older build over this one. The layer apps' builds below read the same file: build them after this.
  V=$(scripts/release/eu-version.py next) || { echo "NOT BUILT: the family's version number could not be moved on (above)."; exit 1; }
  echo "This release is number ${V% *}, named ${V#* } (gradle/eu-version.properties: commit it with the release)."
  T=(); for m in "${PHONE[@]}"; do T+=(":$m:assembleRelease"); done; for m in "${DESK[@]}"; do T+=(":$m:packageDeb"); done
  echo "Building ${#PHONE[@]} phone apps (release key) and ${#DESK[@]} computer packages. The layer apps' phone builds:"
  echo "  eubrowser/android/build.sh --release, eumail/android/build.sh --release, euoffice/android/build.sh --release,"
  echo "  eutube/android/build.sh --release, eukeyboard/android/build.sh --release (each long; one at a time)"
  # Memory and the packing folder as the install scripts learned them (scripts/eu-build-report.sh: the whole family in
  # one build ran out of class space; /tmp is in memory and filled up, leaving cut-off packages). If it still fails,
  # what is missing is built once more, one thing at a time.
  EU_TMP="$HOME/.cache/eu-build-tmp"; mkdir -p "$EU_TMP"; export TMPDIR="$EU_TMP"
  family_build() { # family_build <workers> <heap>
    EU_GB_MEM=11G EU_GB_WORKERS="$1" scripts/gb -Djava.io.tmpdir="$EU_TMP" --no-build-cache --console=plain --continue \
      "-Dorg.gradle.jvmargs=-Xmx$2 -XX:MaxMetaspaceSize=2g -Dfile.encoding=UTF-8" "${T[@]}"
  }
  family_build 3 4608m || { echo "Not everything was built. Building what is missing once more, one at a time."; family_build 1 5g; } \
    || { echo "NOT ALL BUILT (above). scripts/publish-release.sh lists what is there and what is left out."; exit 1; }
  # Gradle leaves a file as it is when nothing in it changed, with its old date; the build that just succeeded proves
  # it current, so it says so (the gathering below goes by the date).
  for m in "${PHONE[@]}"; do d="$m"; [ "$m" = eumaps ] && d=eumaps/android
    touch -c "$d"/build/outputs/apk/release/*-release.apk; done
  for m in "${DESK[@]}"; do d=$(ls -t "$m"/build/compose/binaries/main/deb/*.deb | head -1); touch -c "$d"; done
  echo "ALL BUILT."; exit 0
fi
EARLY=0; [ "${1:-}" = "--early" ] && { EARLY=1; shift; }
ONLY=""; REST=""
only() { [[ ",$ONLY," == *",$1,"* ]]; }
if [ "${1:-}" = "--only" ]; then
  [ "${3:-}" = "--rest" ] && [[ "${2:-}" =~ ^eu[a-z0-9]+(,eu[a-z0-9]+)*$ ]] && [ -d "${4:-}" ] && [ "$EARLY" = 0 ] \
    || { echo "NOTHING GATHERED: --only <app>[,<app>] --rest <the last release's folder>"; exit 1; }
  ONLY=$2; REST=$(realpath "$4"); shift 4
  python3 -I scripts/release/rest-of-release.py check "$REST" "$ONLY" || { echo "NOTHING GATHERED: that folder is not a whole release (above)"; exit 1; }
  keep() { local m; for m in "$@"; do only "$(name_of "${m%%/*}")" && echo "$m"; done; }
  mapfile -t PHONE < <(keep "${PHONE[@]}"); mapfile -t DESK < <(keep "${DESK[@]}"); mapfile -t LAYER_APKS < <(keep "${LAYER_APKS[@]}")
fi
GO=0; [ "${1:-}" = "--go" ] && GO=1

# the release key's certificate, to tell which APKs carry it
prop() { sed -n "s/^$1=//p" keystore.properties | head -1; }
KEYTOOL=$(command -v keytool || ls ~/Downloads/android-studio-*/android-studio/jbr/bin/keytool 2>/dev/null | head -1)
APKSIGNER=$(ls -d ~/Android/Sdk/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
[ -f keystore.properties ] && [ -n "$KEYTOOL" ] && [ -n "$APKSIGNER" ] || { echo "NOTHING GATHERED: needs keystore.properties, keytool and apksigner"; exit 1; }
WANT=$("$KEYTOOL" -list -v -keystore "$(prop storeFile)" -alias "$(prop keyAlias)" -storepass "$(prop storePassword)" 2>/dev/null \
       | sed -n 's/^[[:space:]]*SHA256: //p' | tr -d ':' | tr 'A-F' 'a-f')
[ -n "$WANT" ] || { echo "NOTHING GATHERED: the release key could not be read"; exit 1; }
signer() { "$APKSIGNER" verify --print-certs "$1" 2>/dev/null | sed -n -E 's/^(Signer #1|V[0-9.]+ Signer):? certificate SHA-256 digest: //p' | head -1; }
dir_of() { case "$1" in eumaps) echo eumaps/android ;; *) echo "$1" ;; esac; }
# a build older than the last change to its app or to what the apps share is not taken (it would publish old code)
SHARED=(ui-core eu-look eu-common eu-desk eu-seam eu-widget-kit core-sync eusync-core eusafe-core eusafe-ui eubooks-core
        eustudio-core eureferences-core eu-runtime)
# (euinstaller's computer package is made of more: the phone's store screens, the update helper, the list's public key)
more_of() { case "$1" in euinstaller-desktop) echo euinstaller/src/main/kotlin/com/eumeter/euinstaller/core euinstaller/src/main/kotlin/com/eumeter/euinstaller/shared scripts/desktop-updates scripts/release/eu-index-public.pem ;; esac; }
# shellcheck disable=SC2046
# (a written list, <app>/permissions.allow or exported.allow, is read against the built app and is never part of it)
stale() { local last; last=$(git log -1 --format=%ct main -- "$2" $(more_of "$2") "${SHARED[@]}" ':(exclude)*.allow'); [ "$(date -r "$1" +%s)" -lt "${last:-0}" ]; }

# Always as $OWNER by name, whichever account gh has active: other folders may use another account.
if [ "$GO" = 1 ]; then
  GH_TOKEN=$(gh auth token -u "$OWNER" 2>/dev/null || true); export GH_TOKEN
  who=$( [ -n "$GH_TOKEN" ] && gh api user -q .login 2>/dev/null || true)
  [ "$who" = "$OWNER" ] || { echo "NOT PUBLISHED: gh has no sign-in for $OWNER (gh auth login as $OWNER; your other accounts stay signed in)"; exit 1; }
  gh repo view "$OWNER/$REPO" >/dev/null 2>&1 || { echo "NOT PUBLISHED: publish the source first (scripts/publish-source.sh --go)"; exit 1; }
fi
# The release is named by the day. The files carry the day; a second release of the same day has its own name (the
# tag), which the list euinstaller reads points at.
DAY=$(date +%F); TAG=$DAY; [ "$EARLY" = 1 ] && TAG=early-$DAY; first=$TAG; n=2
while [ "$GO" = 1 ] && gh release view "$TAG" --repo "$OWNER/$REPO" >/dev/null 2>&1; do TAG="$first.$n"; n=$((n + 1)); done
# THE LAST RELEASE IS NEVER WRITTEN OVER (2026-12-26): made the same day, this one would have the last one's own folder, which is
# emptied first and then copied from. It takes the next name; published, it must not be that folder at all.
while [ -n "$ONLY" ] && [ "$GO" = 0 ] && [ "$(realpath -m "$HOME/eusuite-release/$TAG")" = "$REST" ]; do TAG="$first.$n"; n=$((n + 1)); done
OUT="$HOME/eusuite-release/$TAG"
[ -z "$ONLY" ] || [ "$(realpath -m "$OUT")" != "$REST" ] || { echo "NOTHING GATHERED: $OUT is the last release's own folder"; exit 1; }
rm -rf "$OUT"; mkdir -p "$OUT"
IN=(); LEFT=()
take() { cp -p "$1" "$OUT/$2" && IN+=("$2 ($(date -r "$1" '+built %F %H:%M'))"); }
# A PHONE APP is signed the family's one way before it goes in (scripts/release/family-sign.sh): the release key,
# carrying the move from the debug key, so a phone whose apps came from install-phone.sh takes these as updates.
take_phone() {
  if scripts/release/family-sign.sh "$1" "$OUT/$2" 2>"$OUT/.sign.log" && [ "$(signer "$OUT/$2")" = "$WANT" ]; then
    IN+=("$2 ($(date -r "$1" '+built %F %H:%M'))")
  else rm -f "$OUT/$2"; LEFT+=("${2%-$DAY.apk} phone: could not be signed the family's way ($(tail -1 "$OUT/.sign.log"))"); fi
  rm -f "$OUT/.sign.log"
}
for m in "${PHONE[@]}"; do
  a=$(ls "$(dir_of "$m")"/build/outputs/apk/release/*-release.apk 2>/dev/null | head -1)
  if [ -z "$a" ]; then LEFT+=("$(name_of "$m") phone: not built (scripts/publish-release.sh build)")
  elif stale "$a" "$(dir_of "$m")"; then LEFT+=("$(name_of "$m") phone: built $(date -r "$a" +%F), before its last change (build again)")
  elif [ "$(signer "$a")" != "$WANT" ]; then LEFT+=("$(name_of "$m") phone: not signed with the release key")
  else take_phone "$a" "$(name_of "$m")-$DAY.apk"; fi
done
# A sign-in client with a cap (Google: at most 100 accounts through an unverified client) reaches only the people it
# is given to, never a release anyone can download: an eumail whose code holds one of eusuite's own clients is left out.
carries_own_client() {
  local f=eumail/android/oauth-clients.local.properties id
  [ -f "$f" ] || return 1
  for id in $(sed -n 's/^[a-z]*\.client_id=//p' "$f"); do
    [ -n "$id" ] && unzip -p "$1" 'classes*.dex' 2>/dev/null | grep -a -q -F "$id" && return 0
  done
  return 1
}
for a in "${LAYER_APKS[@]}"; do
  n=$(basename "${a%%/*}")
  if [ ! -f "$a" ]; then LEFT+=("$n phone: not built")
  elif [ "$(date -r "$a" +%s)" -lt "$(git log -1 --format=%ct main -- "$n" ":(exclude)$n/desktop" ":(exclude)$n/docs" ':(exclude)*.md' ':(exclude)*/tests/*' ':(exclude)*.allow')" ]; then LEFT+=("$n phone: built $(date -r "$a" +%F), before its last change (${a%%/*}/android/build.sh --release)")
  elif [ "$(signer "$a")" != "$WANT" ]; then LEFT+=("$n phone: built with the debug key; rebuild with ${a%%/*}/android/build.sh --release")
  elif [ "$n" = eumail ] && carries_own_client "$a"; then LEFT+=("eumail phone: carries eusuite's own sign-in client (capped, given only by permission); build it again: eumail/android/build.sh --release")
  else take_phone "$a" "$n-$DAY.apk"; fi
done
for m in "${DESK[@]}"; do
  d=$(ls -t "$m"/build/compose/binaries/main/deb/*.deb 2>/dev/null | head -1)
  if [ -z "$d" ]; then LEFT+=("$(name_of "$m") computer: not built")
  elif stale "$d" "$m"; then LEFT+=("$(name_of "$m") computer: built $(date -r "$d" +%F), before its last change (build again)")
  else take "$d" "$(basename "$d")"; fi
done
# What the computer's build never reads does not make its package old: the phone's side, the notes, the tests, and
# layer_comments.py (only euoffice/android/apply.py takes it; euoffice/desktop/apply.py names what it takes).
EUOFFICE_PHONE_ONLY=(':(exclude)euoffice/android' ':(exclude)euoffice/branding/android' ':(exclude)euoffice/docs'
                     ':(exclude)euoffice/layer_comments.py' ':(exclude)*.md' ':(exclude)*/tests/*' ':(exclude)*.allow')
if [ -n "$ONLY" ]; then   # everything but what is named: the last release's files, as they are
  r=$(python3 -I scripts/release/rest-of-release.py copy "$REST" "$ONLY" "$OUT") && IN+=("$r") || { echo "NOT GATHERED WHOLE: the rest could not be copied: $r"; exit 1; }
fi
d=$(ls -t euoffice/desktop/out/*.deb 2>/dev/null | head -1)
if [ -n "$ONLY" ] && ! only euoffice; then :
elif [ -z "$d" ]; then LEFT+=("euoffice computer: not built (euoffice/desktop/build.sh)")
elif [ "$(date -r "$d" +%s)" -lt "$(git log -1 --format=%ct main -- euoffice "${EUOFFICE_PHONE_ONLY[@]}")" ]; then LEFT+=("euoffice computer: built $(date -r "$d" +%F), before its last change (euoffice/desktop/build.sh)")
else take "$d" "$(basename "$d")"; fi

# eubrowser, eumail, eutube and eushell for the computer: our layer and its installer, made from main as it stands
# (in a small release these four packages are the last release's, also where the app's phone build is new: rest-of-release.py)
if [ -n "$ONLY" ]; then :
elif d=$(scripts/desktop-updates/make-layer-debs.sh "$OUT" 2>&1); then while read -r x; do IN+=("$(basename "$x")"); done <<<"$d"
else LEFT+=("eubrowser, eumail, eutube, eushell computer: $(tail -1 <<<"$d")"); fi
# THE STORE: every app's page, its pictures and what is new (store/README.md). No release goes out with a page missing or wrong.
if st=$(store/build.py "$OUT" 2>&1); then IN+=("$st")
else echo "NOT GATHERED WHOLE: $st"; exit 1; fi
# THE FAMILY'S LOOK: the same corners and tones in every app (docs/FAMILY_UI.md §21). scripts/check-family-look.py reads
# the source, about three seconds, and says one line. It refuses a release since 2026-12-22, the day the whole tree
# first passed ("family look good"); LOOK_MUST_PASS=0 would make it a warning again, and should not be needed.
LOOK_MUST_PASS=1
if lk=$(scripts/check-family-look.py --release 2>&1); then IN+=("$lk")
elif [ "$LOOK_MUST_PASS" = 1 ]; then echo "NOT GATHERED WHOLE: $lk"; exit 1
else echo "WARNING (not yet a refusal): $lk"; fi
# THE LIST euinstaller reads on the phone and on the computer, signed (scripts/release/make-index.py)
# (an early release's is eu-early.json and says inside that it is early: neither can pass for the other)
if [ "${#IN[@]}" -gt 0 ]; then
  LIST=(eu-index.json); [ "$EARLY" = 1 ] && LIST=(eu-early.json --early)
  if ix=$(scripts/release/make-index.py "$OUT" "$TAG" "${LIST[@]:1}" 2>&1); then IN+=("${LIST[0]} and its signature: $ix")
  else echo "NOT GATHERED WHOLE: the list euinstaller reads could not be made: $ix"; exit 1; fi
fi
if [ -n "$ONLY" ]; then
  if r=$(python3 -I scripts/release/rest-of-release.py same "$REST" "$ONLY" "$OUT" 2>&1); then IN+=("$r"); else echo "NOT GATHERED WHOLE: $r"; exit 1; fi
fi
# the two files a newcomer starts with, under names that never change, so a guide (or a TV's remote) can name one address:
# …/releases/latest/download/euinstaller.apk and …/euinstaller.deb. After the list: they are copies, not more apps.
# (not in an early release: a newcomer never starts with one)
if [ "$EARLY" = 0 ]; then
cp -p "$(ls "$OUT"/euinstaller-20*.apk 2>/dev/null | tail -1)" "$OUT/euinstaller.apk" 2>/dev/null || LEFT+=("euinstaller.apk: the phone's way in is missing, do not publish this")
d=$(ls "$OUT"/euinstaller_*_amd64.deb 2>/dev/null | head -1); [ -n "$d" ] && cp -p "$d" "$OUT/euinstaller.deb"
fi
[ "${#IN[@]}" -gt 0 ] && ( cd "$OUT" && sha256sum -- * > SHA256SUMS )
if [ "$EARLY" = 1 ]; then cat > "$OUT/NOTES.md" <<EOF
EARLY builds of eusuite, for people who help try them out: newer than the public release, less tested, and they may
have faults. Made $DAY from $(git log -1 --format='%h' main) ($(git log -1 --format='%s' main | cut -c1-90)).

To take them: euinstaller, Settings, "Try early builds". Switched off again, an app already on an early build stays on
it until a newer public release comes. Not here to help try things out? Take the latest release instead:
https://github.com/$OWNER/$REPO/releases/latest

SHA256SUMS lists every file's checksum: \`sha256sum -c SHA256SUMS\`.
EOF
else cat > "$OUT/NOTES.md" <<EOF
eusuite, built $DAY from $(git log -1 --format='%h' main) ($(git log -1 --format='%s' main | cut -c1-90)).

**Phone (Android 8 or newer):** the easy way is euinstaller (euinstaller.apk): install it, and it gets the other
apps for you and keeps them up to date. It does the same on a TV, for eutube. Or download the .apk files of the apps you want and open them; Android asks
once to allow installing from your browser or files app. All phone apps here carry one signing key, so they can work together; an
app of the family installed earlier with another key must be uninstalled first.

**Computer (Ubuntu or Debian, 64-bit):** download euinstaller.deb and open it, or in a terminal
\`sudo apt install ./Downloads/euinstaller.deb\`. Then open euinstaller from your apps: every app has a page with what it
does, pictures and what is new, and a Get button. From then on they update themselves, each when it is next closed.
(In a terminal the same is \`sudo eu-apply-updates get all\`, or name the apps you want.)

New here? docs/TRANSITION.md in the source takes you over from your old apps one at a time.

SHA256SUMS lists every file's checksum: \`sha256sum -c SHA256SUMS\`.
EOF
fi

echo "Gathered in $OUT:"; for x in "${IN[@]}"; do echo "  $x"; done
# A phone app built before the family had one number (2026-12-21) still carries its own: said, not left out. Android
# guards it against an older build only once it has been built again (its android/build.sh reads the number).
old=$(python3 -I -c 'import json,sys
d = json.load(open(sys.argv[1])); a, c = "app", "versionCode"
print(", ".join("%s (%s)" % (e[a], e[c]) for e in d.get("phone", []) if e.get(c, 0) < 2026122100))' "$OUT/${LIST[0]:-eu-index.json}" 2>/dev/null)
[ -n "$old" ] && echo "Still carrying a version number of their own, until each is built again: $old."
[ "${#LEFT[@]}" -gt 0 ] && { echo "Left out:"; for x in "${LEFT[@]}"; do echo "  $x"; done; }
echo "In all $(du -sh "$OUT" | cut -f1)."
[ "${#IN[@]}" -gt 0 ] || { echo "NOTHING GATHERED: nothing is built yet."; exit 1; }
# NO NAME GOES OUT: the owner is Jim in everything public. Every file gathered is opened and read for the other name
# (scripts/release/check-artifacts.py); one hit and nothing is published.
if nm=$(python3 -I scripts/release/check-artifacts.py "$OUT" 2>&1); then echo "No name in any file gathered."
else echo "$nm" | tail -40; echo "NOT PUBLISHED: a name is in the files above. Take it out of the source, build again."; exit 1; fi
# NO PERMISSION NOBODY ASKED FOR (2026-12-24): an app with a written list (<app>/permissions.allow; eusafe first, every phone app since 2026-12-26) goes
# out only if its APK lists nothing outside it (scripts/release/check-apk-permissions.py). A library had put four
# into eusafe unseen.
# Every phone app has such a list since 2026-12-26, and docs/PERMISSIONS.md is made from them: a list with a line that
# gives no reason, an app that never has internet naming it, or a page that says other than the lists, stops here too.
if ! pd=$(python3 -I scripts/release/permissions-doc.py --check 2>&1); then echo "$pd"; echo "NOT PUBLISHED (above): the written lists of permissions and docs/PERMISSIONS.md are not in order. Mend the list, run scripts/release/permissions-doc.py, commit."; exit 1; fi
if pm=$(python3 -I scripts/release/check-apk-permissions.py --release "$OUT" 2>&1); then echo "$pm" | grep -v '^(' || true
else echo "$pm"; echo "NOT PUBLISHED (above): an APK lists a permission its list does not allow (take it out at the app's manifest or ask Jim), eusafe is not in this release, an .apk here is no app's with a list, or one is a debug build. Build again."; exit 1; fi
if [ "$EARLY" = 1 ]; then
  [ "$GO" = 0 ] && { echo "Nothing was published (this gathered only). To publish these as early builds: scripts/publish-release.sh --early --go"; exit 0; }
  GH_OWNER_REPO="$OWNER/$REPO" exec scripts/release/publish-early.sh "$OUT" "$TAG"
fi
if [ "$GO" = 0 ]; then echo "Nothing was published (this gathered only). To publish: scripts/publish-release.sh ${ONLY:+--only $ONLY --rest $REST }--go"; exit 0; fi

if gh release create "$TAG" "$OUT"/* --repo "$OWNER/$REPO" --target main --latest --title "eusuite $TAG" --notes-file "$OUT/NOTES.md"; then
  echo "PUBLISHED: https://github.com/$OWNER/$REPO/releases/tag/$TAG"
else echo "NOT PUBLISHED: the release could not be made (above). Run it again."; exit 1; fi
