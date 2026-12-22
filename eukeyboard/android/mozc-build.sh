#!/usr/bin/env bash
# Builds Mozc's engine for Android, the Japanese converter of eukeyboard (docs/EUKEYBOARD.md §10): libmozc.so for the
# four processor kinds HeliBoard builds for, and Mozc's data file (its open dictionary), from the clone
# ../eukeyboard-mozc at the pinned commit, with Mozc's own build (Bazel). BSD-3-Clause; nothing of it is in this repo.
#
#   mozc-build.sh          build → ../eukeyboard-mozc-out/{libs/<kind>/libmozc.so, mozc.data, PIN, licences/}
#   mozc-build.sh --host   ALSO build Mozc's session tool for this computer, which tests/mozc_desk.sh then asks
#
# Needs what `eukeyboard/fetch.sh --mozc` fetched (Jim, 2026-12-22: "All recommendations good"): the clone, bazelisk
# and Android NDK r30. The first build also lets Bazel fetch Bazel 9.0.2 and the libraries Mozc names in its
# MODULE.bazel (abseil, protobuf, a usage dictionary, Japan Post's postcode lists), each from its maker's address.
# That is on the computer, at build time; the keyboard itself has no internet permission and fetches nothing, ever.
#
# HEAVY (all of Mozc four times over, about an hour the first time): it takes the family's one build turn through
# scripts/eu-run, which ends Bazel's server with it. Never run bazelisk in the Mozc tree by hand.
set -euo pipefail
HOST=0
for a in "$@"; do case "$a" in --host) HOST=1 ;; *) echo "what is $a? (mozc-build.sh [--host])" >&2; exit 2 ;; esac; done
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
BESIDE="$(cd "$REPO/.." && pwd)"
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-12G}" --hours 6 eukeyboard_mozc -- "$HERE/mozc-build.sh" "$@"
MOZC="${EUKEYBOARD_MOZC:-$BESIDE/eukeyboard-mozc}"
TOOLS="${EUKEYBOARD_MOZC_TOOLS:-$BESIDE/eukeyboard-mozc-tools}"
OUT="${EUKEYBOARD_MOZC_OUT:-$BESIDE/eukeyboard-mozc-out}"
PIN="$(sed -n 's/^MOZC_PIN = "\(.*\)"/\1/p' "$HERE/apply.py")"
[ -n "$PIN" ] || { echo "no MOZC_PIN in apply.py" >&2; exit 1; }
[ -d "$MOZC/.git" ] && [ -x "$TOOLS/bazelisk" ] && [ -d "$MOZC/src/third_party/ndk" ] || { echo "Mozc's source, bazelisk or the NDK is missing: run eukeyboard/fetch.sh --mozc" >&2; exit 1; }
[ "$(git -C "$MOZC" rev-parse HEAD)" = "$PIN" ] || git -C "$MOZC" checkout -q --detach "$PIN"
[ -z "$(git -C "$MOZC" status --porcelain --untracked-files=no)" ] || { echo "the Mozc tree has changes of its own; it is built as its makers wrote it" >&2; exit 1; }
head -3 "$MOZC/LICENSE" | grep -q "Copyright 2010-20.., Google Inc" || { echo "Mozc's LICENSE no longer begins as the BSD text did: read it before going on" >&2; exit 1; }

export BAZELISK_HOME="$TOOLS/bazelisk-home"
BZ=("$TOOLS/bazelisk" "--output_user_root=$TOOLS/bazel")
JOBS="${EUKEYBOARD_MOZC_JOBS:-4}"
cd "$MOZC/src"
"${BZ[@]}" build package //data_manager/oss:mozc_dataset_for_oss --config oss_android --config release_build \
  --jobs="$JOBS" --local_resources=memory=7000 --color=no --curses=no --show_progress_rate_limit=60
ZIP="$("${BZ[@]}" cquery package --config oss_android --config release_build --output=files 2>/dev/null | grep 'native_libs.zip$' | head -1)"
DATA="$("${BZ[@]}" cquery //data_manager/oss:mozc_dataset_for_oss --config oss_android --config release_build --output=files 2>/dev/null | grep 'mozc.data$' | head -1)"
[ -f "$ZIP" ] && [ -f "$DATA" ] || { echo "the build ended without native_libs.zip or mozc.data" >&2; exit 1; }
rm -rf "$OUT.part"; mkdir -p "$OUT.part/licences"
python3 -I -c 'import sys, zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$ZIP" "$OUT.part"
cp "$DATA" "$OUT.part/mozc.data"
for k in arm64-v8a armeabi-v7a x86 x86_64; do [ -f "$OUT.part/libs/$k/libmozc.so" ] || { echo "no libmozc.so for $k" >&2; exit 1; }; done
# the notices that must travel with any copy: Mozc's own, and its open dictionary's (IPAdic's, the Okinawa
# dictionary's and the others it names)
cp "$MOZC/LICENSE" "$OUT.part/licences/LICENSE-mozc.txt"
cp "$MOZC/src/data/dictionary_oss/README.txt" "$OUT.part/licences/LICENSE-mozc-dictionary.txt"
# and those of the libraries built into libmozc.so (abseil, protobuf and the rest), as Mozc lists them
cp "$MOZC/src/data/installer/credits_en.html" "$OUT.part/licences/mozc-credits.html"
echo "$PIN" > "$OUT.part/PIN"
if [ "$HOST" = 1 ]; then
  # Mozc's own session tool for this computer, with the same dictionary inside: tests/mozc_desk.sh asks it what a
  # phone would ask. A second whole build of Mozc.
  "${BZ[@]}" build //session:session_handler_main --config oss_linux --config release_build \
    --jobs="$JOBS" --local_resources=memory=7000 --color=no --curses=no --show_progress_rate_limit=60
  TOOL="$("${BZ[@]}" cquery //session:session_handler_main --config oss_linux --config release_build --output=files 2>/dev/null | grep 'session_handler_main$' | head -1)"
  [ -f "$TOOL" ] || { echo "the build ended without session_handler_main" >&2; exit 1; }
  mkdir -p "$OUT.part/host"; cp "$TOOL" "$OUT.part/host/session_handler_main"; chmod u+w,+x "$OUT.part/host/session_handler_main"
fi
"${BZ[@]}" shutdown >/dev/null 2>&1 || true
rm -rf "$OUT"; mv "$OUT.part" "$OUT"
echo "Mozc built at ${PIN:0:10}:"; ls -la "$OUT" "$OUT"/libs/*; sha256sum "$OUT/mozc.data" "$OUT"/libs/*/libmozc.so
