#!/usr/bin/env bash
# How well slips are put right, at the desk (docs/EUKEYBOARD.md §27.2): made-up everyday sentences in English and French
# (tests/correct_bench/*.txt) typed with slips on HeliBoard's geometry, answered by HeliBoard's own engine compiled for
# this computer and then decided by the app's own rule (typing/EuCorrect.kt). Counted before and after that rule: a
# letter hit for the space, one slip, two slips; and how many words and names typed right are changed.
#   tests/correct_bench.sh [-Dseed=1] [-Dhalf=0|1] [-Dshow="two slips"]     half: every other sentence only
# It is habits_bench.sh with another program at its end; nothing is fetched.
EU_BENCH=correct exec "$(cd "$(dirname "$0")" && pwd)/habits_bench.sh" "$@"
