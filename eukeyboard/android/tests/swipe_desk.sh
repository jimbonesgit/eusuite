#!/usr/bin/env bash
# eukeyboard: the swipe engine WITH its model, tried on this computer (no phone, no network, seconds).
#
#   swipe_desk.sh            compiles the engine from ../eukeyboard-swipe at its pin with the computer's own g++, reads
#                            the model fetch.sh --model fetched, and swipes made-up paths of common English words
#
# What it shows: that the pinned model is a file THIS engine reads (it is checked by SHA-256 too), and the figures
# with it and by shape alone side by side. What it cannot show: a real thumb. The paths are straight lines between
# key centres with a seeded wobble, and the model was trained on real swipes, which do not look like that.
# The word list is the computer's own spelling list where there is one (/usr/share/dict/words, every word at one
# frequency) under the few hundred common words below; it is read, never copied anywhere.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
BESIDE="$(cd "$HERE/../../../.." && pwd)"
SWIPE="${EUKEYBOARD_SWIPE:-$BESIDE/eukeyboard-swipe}"
MODEL="${EUKEYBOARD_SWIPE_MODEL:-$BESIDE/eukeyboard-swipe-model}/swipe-model.bin"
PIN="$(sed -n 's/^SWIPE_PIN = "\(.*\)"/\1/p' "$HERE/../apply.py")"
SHA="$(sed -n 's/^MODEL_SHA256 = "\(.*\)"/\1/p' "$HERE/../apply.py")"
[ -f "$MODEL" ] || { echo "no swipe model at $MODEL: run eukeyboard/fetch.sh --model" >&2; exit 1; }
echo "$SHA  $MODEL" | sha256sum -c --quiet - || { echo "the model is not the pinned file" >&2; exit 1; }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
git -C "$SWIPE" archive "$PIN" plugin/app/src/main/cpp/engine | tar -x -C "$T"
E="$T/plugin/app/src/main/cpp/engine"
g++ -O2 -std=c++20 -I"$E/include" "$HERE/swipe_desk.cpp" "$E"/src/swipe_{engine,geo,layout,beam,net}.cpp -o "$T/swipe_desk"
COMMON="the of and to in is you that it he was for on are as with his they at be this have from or one had by word but not what all were we when your can said there use an each which she do how their if will up other about out many then them these so some her would make like him into time has look two more write go see number no way could people my than first water been call who oil its now find long down day did get come made may part over new sound take only little work know place year live me back give most very after thing our just name good sentence man think say great where help through much before line right too mean old any same tell boy follow came want show also around form three small set put end does another well large must big even such because turn here why ask went men read need land different home us move try kind hand picture again change off play spell air away animal house point page letter mother answer found study still learn should world high every near add food between own below country plant last school father keep tree never start city earth eye light thought head under story saw left few while along might close something seem next hard open example begin life always those both paper together got group often run important until children side feet car mile night walk white sea began grow took river four carry state once book hear stop without second later miss idea enough eat face watch far real almost let above girl sometimes mountain cut young talk soon list song being leave family"
{
  n=0; for w in $COMMON; do echo "$w	$((230 - n / 4))"; n=$((n + 1)); done
  if [ -f /usr/share/dict/words ]; then grep -E '^[a-z]{2,}$' /usr/share/dict/words | grep -v -x -F -f <(printf '%s\n' $COMMON) | sed 's/$/\t90/'; fi
} > "$T/words.tsv"
"$T/swipe_desk" "$MODEL" "$T/words.tsv" "$(echo $COMMON | wc -w)"
