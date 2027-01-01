#!/usr/bin/env bash
# What a hand's own key mistakes are worth (words/Habits.kt, words/Lean.kt; docs/EUKEYBOARD.md §25), measured at the desk:
# made-up people, each with their own slips (tests/habits_bench/Bench.kt), type made-up text on a keyboard of
# HeliBoard's geometry, and HeliBoard's own typing engine, compiled for this computer from its tree, answers with its
# own English and French dictionaries. Both arms see the same touches: HeliBoard alone, and with what was learnt after
# 50 to 5,000 words typed. The words of the test are never among the words learnt from; one in three is a name no
# dictionary has, typed to see how often it is changed. Hands of five sorts: none, light, heavy, two habits, and one
# that changes after 1,000 words.
#
#   tests/habits_bench.sh                 the figures of the doc (about half an hour; seeds that tuned nothing)
#   tests/habits_bench.sh -Dhabits.seeds=1 -Dhabits.words=1000 -Dshow=1      smaller, every person shown
#   -Dhabits.rules="stricter=0;stricter=0.2"    several rules side by side     -Dhabits.who="lands low"    one person
#   -Dhabits.nolean=1                     without the touches moved      -Dhabits.keep=<folder>      keep the engine's answers
#
# What it stands on, and what it leaves out: the engine, its dictionaries, the scores and the limit for correcting are
# HeliBoard's, the rest of Suggest.kt is said again in Bench.kt (decide). The person's own typing history and the pairs
# they corrected (MistakeStore) are not in it, in any arm. Nothing is fetched: the Kotlin compiler is the one Gradle
# already has. It needs HeliBoard's tree with the layer laid (build.sh, once) for the French dictionary.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../../.." && pwd)"
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --mem 4G --hours 2 habits_bench -- "$HERE/habits_bench.sh" "$@"
SRC="${EUKEYBOARD_HELIBOARD:-$(cd "$REPO/.." && pwd)/eukeyboard-heliboard}"
JDK="${EUKEYBOARD_JDK:-$HOME/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2}"
if [ -n "${EU_BENCH_DIR:-}" ]; then W="$EU_BENCH_DIR"; mkdir -p "$W"   # the compiled engine is kept there between runs
else W="$(mktemp -d "${TMPDIR:-/tmp}/habits_bench.XXXXXX")"; trap 'rm -rf "$W"' EXIT; fi
jar() { find "$HOME/.gradle/caches/modules-2/files-2.1/$1" -name '*.jar' ! -name '*sources*' 2>/dev/null | sort | tail -1 | grep . || { echo "not in Gradle's cache: $1 (run build.sh once)" >&2; exit 1; }; }
K=org.jetbrains.kotlin
LIB="$(jar $K/kotlin-stdlib/2.4.0)"
KC="$(jar $K/kotlin-compiler-embeddable/2.4.0):$LIB:$(jar $K/kotlin-script-runtime/2.4.0):$(jar $K/kotlin-reflect/1.6.10):$(jar $K/kotlin-daemon-embeddable/2.4.0):$(jar org.jetbrains.intellij.deps/trove4j/1.0.20200330):$(jar org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.0):$(jar org.jetbrains/annotations/13.0)"

echo "HeliBoard's engine for this computer"
cat > "$W/native.mk" <<MK
S := $SRC/app/src/main/jni
include \$(S)/NativeFileList.mk
SRC := \$(LATIN_IME_JNI_SRC_FILES) \$(addprefix src/,\$(LATIN_IME_CORE_SRC_FILES))
OBJ := \$(SRC:%.cpp=$W/obj/%.o)
$W/libjni_latinime.so: \$(OBJ)
	@g++ -shared -o \$@ \$(OBJ)
$W/obj/%.o: \$(S)/%.cpp
	@mkdir -p \$(@D)
	@g++ -O2 -fPIC -std=c++17 -w -DHOST_TOOL -fvisibility=hidden -I\$(S) -I\$(S)/src -I$JDK/include -I$JDK/include/linux -c \$< -o \$@
MK
make -s -f "$W/native.mk" -j3

echo "its Java side (what the bench needs of it), our rules, the bench"
J="$SRC/app/src/main/java"; mkdir -p "$W/out"
kc() { "$JDK/bin/java" -Xmx900m -XX:+UseSerialGC -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -jvm-target 17 -cp "$LIB:$W/out" -d "$W/out" "$@"; }
kc "$J/helium314/keyboard/latin/define/DecoderSpecificConstants.kt"
"$JDK/bin/javac" -nowarn -Xlint:none -cp "$W/out" -d "$W/out" $(find "$HERE/habits_bench/standin" -name '*.java') "$J/com/android/inputmethod/keyboard/ProximityInfo.java" \
  "$J/com/android/inputmethod/latin/DicTraverseSession.java" "$J/helium314/keyboard/latin/common/NativeSuggestOptions.java" "$J/helium314/keyboard/keyboard/internal/TouchPositionCorrection.java" 2>&1 | grep -v '^Note' || true
R="$HERE/../layer/app/src/main/java/com/eumeter/eukeyboard/words"
kc "$R/Habits.kt" "$R/Lean.kt" "$HERE"/habits_bench/*.kt

if [ "${EU_BENCH:-}" = correct ]; then   # tests/correct_bench.sh
  kc "$R/../typing/EuCorrect.kt" "$HERE"/correct_bench/*.kt
  "$JDK/bin/java" -Xmx1200m -Dhabits.native="$W/libjni_latinime.so" "$@" -cp "$W/out:$LIB" correct.MainKt "$SRC/app/src/main/assets/dicts/main_en-US.dict" "$SRC/app/src/main/assets/dicts/main_fr.dict" "$HERE/correct_bench"
  exit
fi

D="$SRC/app/src/main/assets/dicts"
"$JDK/bin/java" -Xmx1200m -Dhabits.native="$W/libjni_latinime.so" -Dhabits.words=3000 -Dhabits.from=41 -Dhabits.seeds=2 "$@" -cp "$W/out:$LIB" habits.MainKt "$D/main_en-US.dict" "$D/main_fr.dict"
