#!/usr/bin/env bash
# Fetches what eukeyboard is built from, BESIDE this repo, never into it (eukeyboard/CLAUDE.md):
#
#   HeliBoard (GPL-3.0, github.com/HeliBorg/HeliBoard)          → ../eukeyboard-heliboard
#       the keyboard itself; our layer is laid over it by android/apply.py.
#   The open swipe engine (MIT, github.com/LeanBitLab/LeanType-Swipe-Plugin: OpenSwipe by Destin Moss,
#   github.com/itsdestin/openswipe, with LeanBitLab's changes)   → ../eukeyboard-swipe
#       about 1,100 lines of C++ that android/apply.py lays into the app's own native build. Never a closed library.
#
#   fetch.sh           clone what is missing, fetch new tags, say what is pinned
#   fetch.sh --model   ALSO download the swipe engine's model (2.1 MB, MIT, trained on FUTO's MIT swipe data), one
#                      file from huggingface.co at a pinned revision, checked against a pinned SHA-256, into
#                      ../eukeyboard-swipe-model. Without it the
#                      build still swipes, by the shape of the path alone (android/apply.py says which it laid).
#
#   fetch.sh --mozc    ALSO fetch what Japanese is built from (docs/EUKEYBOARD.md §10): Mozc's source (BSD-3-Clause,
#                      github.com/google/mozc) → ../eukeyboard-mozc at MOZC_PIN; bazelisk, one program, checked against
#                      a pinned SHA-256 → ../eukeyboard-mozc-tools; and Android NDK r30 (about 700 MB from
#                      dl.google.com), by Mozc's own script, which checks it against the SHA-256 Mozc pins. The build
#                      itself (android/mozc-build.sh) then lets Bazel fetch Bazel 9.0.2 and the libraries Mozc names.
#
# This and android/mozc-build.sh are the only places eukeyboard touches the network, and only when a person runs them. The keyboard itself has no
# internet permission and nothing is ever fetched on the phone. It does not move the pins: those are PIN / SWIPE_PIN
# in android/apply.py, which checks the commits out itself.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
BESIDE="$(cd "$REPO/.." && pwd)"
SRC="${EUKEYBOARD_HELIBOARD:-$BESIDE/eukeyboard-heliboard}"
SWIPE="${EUKEYBOARD_SWIPE:-$BESIDE/eukeyboard-swipe}"
MODEL_DIR="${EUKEYBOARD_SWIPE_MODEL:-$BESIDE/eukeyboard-swipe-model}"
MODEL_URL="https://huggingface.co/youcoded/swipe-typing/resolve/c12f9e049ff9fba47c8f489ee807b92c2563a75d/swipe-model.bin"
MODEL_SHA256="941272a7017229a73e07d1c0bd766757e739174db3a42fb622c26256b8c46110"
MOZC="${EUKEYBOARD_MOZC:-$BESIDE/eukeyboard-mozc}"
MOZC_TOOLS="${EUKEYBOARD_MOZC_TOOLS:-$BESIDE/eukeyboard-mozc-tools}"
BAZELISK_URL="https://github.com/bazelbuild/bazelisk/releases/download/v1.31.0/bazelisk-linux-amd64"
BAZELISK_SHA256="37c6c243a5a0d2cb6a16a74012c108c47ae9eb5c0455251881e66e7f393a4ce1"
WANT_MODEL=0; WANT_MOZC=0
for a in "$@"; do case "$a" in --model) WANT_MODEL=1 ;; --mozc) WANT_MOZC=1 ;; *) echo "what is $a? (fetch.sh [--model] [--mozc])" >&2; exit 2 ;; esac; done

[ -d "$SRC/.git" ] || git clone "https://github.com/HeliBorg/HeliBoard.git" "$SRC"
git -C "$SRC" fetch --tags --force origin
[ -d "$SWIPE/.git" ] || git clone "https://github.com/LeanBitLab/LeanType-Swipe-Plugin.git" "$SWIPE"
git -C "$SWIPE" fetch --tags --force origin

# The licences this build stands on, read from the trees themselves; apply.py checks them again at every build.
head -2 "$SRC/LICENSE" | grep -q "GNU GENERAL PUBLIC LICENSE" || { echo "HeliBoard's LICENSE is no longer the GPL: read it before going on" >&2; exit 1; }
head -1 "$SWIPE/LICENSE" | grep -q "^MIT License" || { echo "the swipe engine's LICENSE is no longer MIT: read it before going on" >&2; exit 1; }

if [ "$WANT_MODEL" = 1 ]; then
  mkdir -p "$MODEL_DIR"; out="$MODEL_DIR/swipe-model.bin"
  if [ -f "$out" ] && echo "$MODEL_SHA256  $out" | sha256sum -c --quiet - 2>/dev/null; then echo "swipe model already in place"
  else
    curl -sSL --fail -o "$out.part" "$MODEL_URL"
    echo "$MODEL_SHA256  $out.part" | sha256sum -c --quiet - || { rm -f "$out.part"; echo "the swipe model's checksum is wrong: nothing kept" >&2; exit 1; }
    mv -f "$out.part" "$out"; echo "swipe model fetched and checked: $out"
  fi
fi

if [ "$WANT_MOZC" = 1 ]; then
  MOZC_PIN="$(sed -n 's/^MOZC_PIN = "\(.*\)"/\1/p' "$HERE/android/apply.py")"
  [ -d "$MOZC/.git" ] || git clone "https://github.com/google/mozc.git" "$MOZC"
  git -C "$MOZC" cat-file -e "$MOZC_PIN^{commit}" 2>/dev/null || git -C "$MOZC" fetch origin
  git -C "$MOZC" checkout -q --detach "$MOZC_PIN"
  mkdir -p "$MOZC_TOOLS"; bz="$MOZC_TOOLS/bazelisk"
  if [ -x "$bz" ] && echo "$BAZELISK_SHA256  $bz" | sha256sum -c --quiet - 2>/dev/null; then echo "bazelisk already in place"
  else
    curl -sSL --fail -o "$bz.part" "$BAZELISK_URL"
    echo "$BAZELISK_SHA256  $bz.part" | sha256sum -c --quiet - || { rm -f "$bz.part"; echo "bazelisk's checksum is wrong: nothing kept" >&2; exit 1; }
    chmod +x "$bz.part"; mv -f "$bz.part" "$bz"; echo "bazelisk fetched and checked: $bz"
  fi
  # Android NDK r30, by Mozc's own script, which checks the archive against the SHA-256 Mozc pins
  [ -d "$MOZC/src/third_party/ndk" ] || (cd "$MOZC/src" && python3 build_tools/update_deps.py)
  echo "Mozc at $MOZC (BSD-3-Clause), pinned: ${MOZC_PIN:0:10}; build it with eukeyboard/android/mozc-build.sh"
fi

echo "HeliBoard at $SRC (GPL-3.0). Newest tags:"; git -C "$SRC" tag --sort=-creatordate | head -5
echo "pinned in android/apply.py: $(sed -n 's/^PIN_TAG = "\(.*\)"/\1/p' "$HERE/android/apply.py")"
echo "swipe engine at $SWIPE (MIT), pinned: $(sed -n 's/^SWIPE_PIN = "\(.*\)"/\1/p' "$HERE/android/apply.py" | cut -c1-10)"
[ -f "$MODEL_DIR/swipe-model.bin" ] && echo "swipe model: in place" || echo "swipe model: NOT fetched (fetch.sh --model); the build swipes by shape alone"
