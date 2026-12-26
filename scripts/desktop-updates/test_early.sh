#!/usr/bin/env bash
# Tests "Try early builds" on the computer (docs/EUINSTALLER.md, "Early builds"): the switch, which build is taken, what
# stays when it is switched off, and attacks on both lists. As an ordinary user on a throwaway tree; the lists are made
# up and signed here with a key of its own and served from this computer (127.0.0.1); made-up packages "eut…".
#
#   scripts/desktop-updates/test_early.sh        (KEEP=1 keeps the tree)
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; H="$here/eu-apply-updates"
T=$(mktemp -d "${TMPDIR:-/tmp}/eu-early-test.XXXXXX"); WEB=""
cleanup() { [ -n "$WEB" ] && kill "$WEB" 2>/dev/null; [ "${KEEP:-0}" = 1 ] && echo "kept: $T" || rm -rf "$T"; }
trap cleanup EXIT
pass=0; fail=0
ok()  { echo "  ok   $*"; pass=$((pass+1)); }
bad() { echo "  FAIL $*"; fail=$((fail+1)); }
check() { local what="$1"; shift; if "$@"; then ok "$what"; else bad "$what"; fi; }
has() { grep -q -- "$1" <<<"$out"; }

W=$T/www; S=$T/state; mkdir -p "$W/pub" "$W/early" "$W/files" "$S" "$T/run"
for k in key other; do openssl ecparam -name prime256v1 -genkey -noout -out "$T/$k.pem" 2>/dev/null; done
openssl ec -in "$T/key.pem" -pubout -out "$T/pub.pem" 2>/dev/null
cat > "$T/web.py" <<'PY'
import functools, http.server, sys
h = functools.partial(http.server.SimpleHTTPRequestHandler, directory=sys.argv[1])
s = http.server.ThreadingHTTPServer(("127.0.0.1", 0), h); open(sys.argv[2], "w").write(str(s.server_port)); s.serve_forever()
PY
python3 -I "$T/web.py" "$W" "$T/port" 2>"$T/web.log" & WEB=$!
for i in $(seq 600); do [ -s "$T/port" ] && break; sleep 0.1; done
U="http://127.0.0.1:$(cat "$T/port")"
printf '#!/bin/sh\necho "$@" >> "%s/dpkg.log"\nexit 0\n' "$T" > "$T/dpkg"; chmod +x "$T/dpkg"
export EU_UPDATES_STATE="$S" EU_UPDATES_RUN="$T/run" EU_UPDATES_OPT="$T/opt" EU_UPDATES_KEY="$T/pub.pem" EU_UPDATES_PROTO="=http" \
  EU_UPDATES_INDEX="$U/pub/eu-index.json" EU_UPDATES_EARLY="$U/early/eu-early.json" EU_UPDATES_INSTALLED="$T/installed" EU_UPDATES_DPKG="$T/dpkg" EU_UPDATES_POLL=0.2
deb() { # deb <package> <version>: files/<package>_<version>_all.deb
  local d="$T/build/$1-$2"; mkdir -p "$d/DEBIAN" "$d/opt/$1"; echo "$2" > "$d/opt/$1/version"
  printf 'Package: %s\nVersion: %s\nArchitecture: all\nMaintainer: test <t@example.invalid>\nDescription: test\n' "$1" "$2" > "$d/DEBIAN/control"
  dpkg-deb --root-owner-group --build "$d" "$W/files/$1_$2_all.deb" >/dev/null
}
# list <public|early> <number> <published> <package_version>…   writes and signs it at its address. Every build is of 1 June.
sign() { openssl dgst -sha256 -sign "$T/${2:-key}.pem" -out "$1.sig" "$1"; }
at() { [ "$1" = early ] && echo "$W/early/eu-early.json" || echo "$W/pub/eu-index.json"; }
list() {
  local ch="$1" n="$2" t="$3"; shift 3
  python3 -I - "$ch" "$n" "$t" "$U/files/" "$W/files" "$@" > "$(at "$ch")" <<'PY'
import hashlib, json, os, sys
ch, n, t, base, folder, *debs = sys.argv[1:]
def e(d):
    f = d + "_all.deb"; b = open(os.path.join(folder, f), "rb").read(); p, v = d.split("_")
    return dict(app=p, package=p, file=f, size=len(b), sha256=hashlib.sha256(b).hexdigest(), built="2026-06-01T12:00:00Z", version=v, arch="all")
head = {"format": 2, "channel": "early"} if ch == "early" else {"format": 1}
print(json.dumps({**head, "published": t, "release": ch, "commit": hashlib.sha1((ch + n).encode()).hexdigest(), "base": base,
    "phone": [dict(app="eutx", package="com.eumeter.eutx", file="x.apk", versionCode=int(n))], "computer": [e(d) for d in debs]}))
PY
  sign "$(at "$ch")"
}
pending() { [ -f "$S/pending/$1.deb" ] && dpkg-deb -f "$S/pending/$1.deb" Version; }
current() { [ -f "$S/current/$1.deb" ] && dpkg-deb -f "$S/current/$1.deb" Version; }
is() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1 (got '$2', wanted '$3')"; fi; }
fetch() { out=$("$H" fetch 2>&1); rc=$?; }
# (a run that "get" started may be ending just now and hold the lock: on the computer the .path unit starts it again)
apply() { local i; for i in $(seq 50); do "$H" run >/dev/null 2>&1; ls "$S/pending/"*.deb >/dev/null 2>&1 || return 0; sleep 0.2; done; }

june=$(date -d '2026-06-01 12:00 UTC' +%s)
for v in 1 2 3 4; do deb euta $v; deb eutb $v; done; deb eutnew 2
printf 'euta %s\neutb %s\n' $((june - 86400)) $((june - 86400)) > "$T/installed"

echo "== off, as everyone has it"
list public 2026122501 2026-12-25T10:00:00Z euta_1 eutb_1; list early 2026122601 2026-12-26T10:00:00Z euta_2 eutb_2 eutnew_2
fetch; is "the public build is taken" "$(pending euta)" 1
check "the early address is not even asked" bash -c "! grep -q early '$T/web.log'"
apply; is "  and goes on" "$(current euta)" 1
out=$("$H" get 2>&1); if has eutnew; then bad "an app there is only an early build of is not named"; else ok "an app there is only an early build of is not named"; fi

echo "== on"
"$H" early on >/dev/null; fetch
is "the early build is taken, being newer" "$(pending euta)" 2; check "  and called early" has "newer early build staged"
out=$("$H" get 2>&1); check "an app new in the early builds is named, as early" has "eutnew (1 MB, early build)"

echo "== off again before it went on"
"$H" early off >/dev/null
is "the early build that waited is put aside" "$(pending euta)" ""
fetch; is "  and the public one stands" "$(pending euta)$(current euta)" 1
apply

echo "== off again after it went on"
"$H" early on >/dev/null; fetch; apply; is "the early build is on" "$(current euta)" 2
"$H" early off >/dev/null; : > "$T/dpkg.log"
fetch; apply; is "it stays: the older public build is not fetched" "$(pending euta)$(current euta)" 2
timeout 60 "$H" get all > "$T/o" 2>&1; out=$(cat "$T/o"); is "  nor by get all" "$(current euta)" 2
timeout 60 "$H" get euta > "$T/o" 2>&1; out=$(cat "$T/o"); is "  nor asked for by name" "$(current euta)" 2; check "  which says why" has "is an early build, newer than this one"
check "  and nothing was installed or taken off" bash -c "! grep -q -E -- '^-(i|r|P)' '$T/dpkg.log'"
list public 2026122701 2026-12-27T10:00:00Z euta_3 eutb_3; fetch; apply
is "the next public release passes it" "$(current euta)" 3

echo "== on, and the public one is the newer"
"$H" early on >/dev/null; fetch; is "the older early build is not taken" "$(pending euta)$(current euta)" 3
list early 2026122701 2026-12-27T11:00:00Z euta_4 eutb_4; fetch; is "of the same number the public one stands" "$(pending euta)$(current euta)" 3
list early 2026122801 2026-12-28T10:00:00Z euta_4 eutb_4; fetch; apply; is "a newer early one goes on" "$(current euta)" 4

echo "== on, and the early list cannot be read"
mv "$W/early" "$W/gone"; fetch; is "none there: said, no fault" "$rc" 0; check "  in words" has "no early builds are out"
is "  and the app on an early build is not taken back" "$(pending euta)$(current euta)" 4
mv "$W/gone" "$W/early"

echo "== attacks"
E=$(at early); P=$(at public); cp "$E" "$T/E"; cp "$E.sig" "$T/E.sig"; cp "$P" "$T/P"; cp "$P.sig" "$T/P.sig"
back() { cp "$T/E" "$E"; cp "$T/E.sig" "$E.sig"; cp "$T/P" "$P"; cp "$T/P.sig" "$P.sig"; }
printf 'euta %s\neutb %s\n' $((june - 86400)) $((june - 86400)) > "$T/installed"; rm -f "$S/pending/"eut*.deb "$S/current/eutb.deb" "$S/public/eutb" "$S/from/eutb"
cp "$T/E" "$P"; cp "$T/E.sig" "$P.sig"
fetch; check "an early list served as the public one is refused, switch on" bash -c "[ $rc != 0 ] && grep -q 'is the early one, not the public one' <<<\"\$1\"" _ "$out"; is "  nothing staged" "$(pending eutb)" ""
"$H" early off >/dev/null; fetch; check "  and with the switch off" bash -c "[ $rc != 0 ]"; is "  nothing staged" "$(pending eutb)" ""
git -C "$here" show 771c3ab9:scripts/desktop-updates/eu-apply-updates > "$T/before" 2>/dev/null && {
  out=$(bash "$T/before" fetch 2>&1); check "  and by the helper from before there were early builds ($(cut -c1-90 <<<"$out"))" bash -c "[ ! -f '$S/pending/eutb.deb' ] && grep -q 'NOT FETCHED: a list of a format' <<<\"\$1\"" _ "$out"; }
"$H" early on >/dev/null; back; cp "$T/P" "$E"; cp "$T/P.sig" "$E.sig"
fetch; check "a public list served as the early one is refused" has "is the public one, not the early one"; is "  and the public one still works" "$(pending eutb)" 3; rm -f "$S/pending/eutb.deb"
back; sed -i 's/"channel": "early"/"channel": "earlY"/' "$E"; fetch; check "a changed early list is refused" has "signature is not good"
back; sign "$E" other; fetch; check "an early list signed by another key is refused" has "signature is not good"
back; rm -f "$E.sig"; fetch; check "an early list with no signature is refused" has "early builds were not read"
back; cp "$T/P.sig" "$E.sig"; fetch; check "an early list with the public one's signature is refused" has "signature is not good"
for c in '2 public' '1 early' '3 early'; do set -- $c; python3 -I - "$T/E" "$E" $c <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["format"] = int(sys.argv[3]); d["channel"] = sys.argv[4]; json.dump(d, open(sys.argv[2], "w"))
PY
  sign "$E"; fetch; check "well signed, but format $1 and channel $2: refused as an early list" has "early builds were not read"
  cp "$E" "$P"; cp "$E.sig" "$P.sig"; [ "$c" = "1 early" ] && { fetch; check "  and as a public one" [ "$rc" != 0 ]; }; back
done
rm -f "$S/pending/"eut*.deb
list early 2026122802 2026-12-28T12:00:00Z euta_4 eutb_4; fetch; cp "$T/E" "$E"; cp "$T/E.sig" "$E.sig"
fetch; check "an early list older than the last early one believed is refused" has "older than the last one believed"
back; list public 2026122702 2026-12-27T12:00:00Z euta_3 eutb_3; fetch; "$H" early off >/dev/null; fetch
is "the newer early list did not lock the public one out" "$rc" 0
cp "$T/P" "$P"; cp "$T/P.sig" "$P.sig"; fetch; check "a public list older than the last public one believed is refused" [ "$rc" != 0 ]
"$H" early on >/dev/null; list public 2026122901 2026-12-29T12:00:00Z euta_3 eutb_3; list early 2026122902 2026-12-28T13:00:00Z euta_4 eutb_4; fetch
is "nor does a newer public one lock the early one out" "$rc" 0

echo "== a build of one's own under an early one that waited"
rm -f "$S/pending/"eut*.deb "$S/public/eutb" "$S/current/eutb.deb"; echo abcdef1 > "$S/from/eutb"
fetch; is "the early build waits" "$(pending eutb)" 4; "$H" early off >/dev/null
check "switched off, it is again a build of one's own" bash -c "[ \"\$(cat '$S/from/eutb')\" = abcdef1 ] && [ ! -e '$S/public/eutb' ] && [ ! -e '$S/pending/eutb.deb' ]"

echo "== the switch"
sed "s|^exec /usr/local/sbin/eu-apply-updates|exec echo RUN|" "$here/do" > "$T/do"; chmod +x "$T/do"
is "the window may switch it" "$("$T/do" early on)$("$T/do" early off)" "RUN early onRUN early off"
check "and nothing else with it" bash -c "! '$T/do' early >/dev/null 2>&1 && ! '$T/do' early yes >/dev/null 2>&1 && ! '$T/do' early on x >/dev/null 2>&1"
if out=$("$H" early sideways 2>&1); then bad "another word is refused"; else ok "another word is refused"; fi
is "it stands off now" "$("$H" early)" "eu-updates: early builds are off"
echo; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
