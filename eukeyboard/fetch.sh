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
#   fetch.sh --emoji   ALSO download the names emoji are searched by, in English and French: two dictionary files
#                      (281,398 and 332,844 bytes) from HeliBoard's own dictionaries source
#                      (codeberg.org/Helium314/aosp-dictionaries, folder emoji_cldr_signal_dictionaries), each checked
#                      against a pinned SHA-256, into ../eukeyboard-emoji-dict. The names are Unicode CLDR's (Unicode
#                      License V3) and Signal's (AGPL-3.0); their notice is android/emoji/LICENSE-emoji-names.txt and
#                      travels in the APK. Run once on Jim's word (2026-12-24); run again only on his word. With the
#                      files in place a build never needs the network for them: android/apply.py lays them, checked
#                      against the same sums. Without them the build has no emoji search (a release build stops).
#
#   fetch.sh --french  ALSO download the French dictionary with next-word data: one file (5,011,226 bytes),
#                      main_fr__experimental.dict, from the same source (folder dictionaries; 2023-09-09, 670,922
#                      words, "experimental", source lists under CC BY 4.0), checked against a pinned SHA-256, into
#                      ../eukeyboard-fr-dict. Its notice is android/french/NOTICE-french-dictionary.txt and travels
#                      in the APK. Run once on Jim's word (2026-12-25); run again only on his word. With the file in
#                      place a build never needs the network for it: android/apply.py lays it in place of HeliBoard's
#                      French dictionary of 2014, checked against the same sum. Without it French offers a next word
#                      only from the person's own typing (a release build stops).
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
EMOJI_DIR="${EUKEYBOARD_EMOJI_DICT:-$BESIDE/eukeyboard-emoji-dict}"
EMOJI_URL="https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/emoji_cldr_signal_dictionaries"
# the address is the branch's, so the sums are what pins the files: as fetched 2026-12-24 (the source dates them 2026-09-22)
EMOJI_FILES="emoji_en.dict:4102dd0cbed74fd1f81f69ce99ec07e6c474f257501f8273338cfb2725fd85c4 emoji_fr.dict:5a815de12d1751968b52e9f6f102944ecd171da6bc2974db40479a2cb3c6bece"
MOZC="${EUKEYBOARD_MOZC:-$BESIDE/eukeyboard-mozc}"
MOZC_TOOLS="${EUKEYBOARD_MOZC_TOOLS:-$BESIDE/eukeyboard-mozc-tools}"
BAZELISK_URL="https://github.com/bazelbuild/bazelisk/releases/download/v1.31.0/bazelisk-linux-amd64"
BAZELISK_SHA256="37c6c243a5a0d2cb6a16a74012c108c47ae9eb5c0455251881e66e7f393a4ce1"
FRENCH_DIR="${EUKEYBOARD_FRENCH_DICT:-$BESIDE/eukeyboard-fr-dict}"
FRENCH_URL="https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/dictionaries/main_fr__experimental.dict"
FRENCH_SHA256="17965a492f20ab1ba06f95704f9754a1f82e54be6581c50bb1d11b37e12a85a0"
WANT_MODEL=0; WANT_MOZC=0; WANT_EMOJI=0; WANT_FRENCH=0
for a in "$@"; do case "$a" in --model) WANT_MODEL=1 ;; --mozc) WANT_MOZC=1 ;; --emoji) WANT_EMOJI=1 ;; --french) WANT_FRENCH=1 ;; *) echo "what is $a? (fetch.sh [--model] [--mozc] [--emoji] [--french])" >&2; exit 2 ;; esac; done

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

if [ "$WANT_EMOJI" = 1 ]; then
  mkdir -p "$EMOJI_DIR"
  for pair in $EMOJI_FILES; do
    f="${pair%%:*}"; sum="${pair##*:}"; out="$EMOJI_DIR/$f"
    if [ -f "$out" ] && echo "$sum  $out" | sha256sum -c --quiet - 2>/dev/null; then echo "$f already in place"
    else
      # a plain client name and nothing else: no account, no cookie, nothing of the person's
      curl -sSL --fail -A "curl" -o "$out.part" "$EMOJI_URL/$f"
      echo "$sum  $out.part" | sha256sum -c --quiet - || { rm -f "$out.part"; echo "$f: the checksum is wrong (the source changed the file): nothing kept. Read docs/EUKEYBOARD.md §22 before moving the pin." >&2; exit 1; }
      mv -f "$out.part" "$out"; echo "$f fetched and checked: $out"
    fi
  done
fi

if [ "$WANT_FRENCH" = 1 ]; then
  mkdir -p "$FRENCH_DIR"; out="$FRENCH_DIR/main_fr__experimental.dict"
  if [ -f "$out" ] && echo "$FRENCH_SHA256  $out" | sha256sum -c --quiet - 2>/dev/null; then echo "the French dictionary is already in place"
  else
    # a plain client name and nothing else; one request, and an answer that is not the file is not tried again
    curl -sSL --fail -A "curl" -o "$out.part" "$FRENCH_URL"
    echo "$FRENCH_SHA256  $out.part" | sha256sum -c --quiet - || { rm -f "$out.part"; echo "the French dictionary's checksum is wrong (the source changed the file, or answered with a page): nothing kept. Read docs/EUKEYBOARD.md §23 before moving the pin." >&2; exit 1; }
    mv -f "$out.part" "$out"; echo "the French dictionary fetched and checked: $out"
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
[ -f "$EMOJI_DIR/emoji_en.dict" ] && [ -f "$EMOJI_DIR/emoji_fr.dict" ] && echo "emoji names: in place" || echo "emoji names: NOT fetched (fetch.sh --emoji); the build has no emoji search"
[ -f "$FRENCH_DIR/main_fr__experimental.dict" ] && echo "French dictionary with next-word data: in place" || echo "French dictionary with next-word data: NOT fetched (fetch.sh --french); French offers a next word only from the person's typing"
[ -f "$MODEL_DIR/swipe-model.bin" ] && echo "swipe model: in place" || echo "swipe model: NOT fetched (fetch.sh --model); the build swipes by shape alone"
