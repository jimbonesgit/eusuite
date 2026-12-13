# scripts/eu-build-report.sh — sourced by install-phone.sh and install-desktop.sh.
#
# WHY (Jim, 2026-12-07: "obviously theres a deeper issue if it silently says it ran and didnt"): both install
# scripts ran ONE Gradle build for every app under `set -e`. When that build failed, or never finished (that day:
# eumeter's compile ran out of heap and crawled for good), the script simply ended or was closed, AFTER a wall of
# build output and with no last word: nothing had been installed, for days, and nothing said so. The rule now:
#
#   1. One app's build failing does not stop the others (`--continue`); a build that hangs is ended
#      (no output for EU_BUILD_STALL minutes, default 15; or EU_BUILD_LIMIT minutes in all, default 60).
#   2. Every app asked for gets ONE line in a report that is ALWAYS the last thing printed, however the
#      script ends (finished, failed, Ctrl-C, closed terminal aside): installed, or NOT, and why.
#   3. If any app is not on, the very last line says so in capitals and the script exits 1.
#
# Use:  eu_report_begin "Phone" app…      once, as soon as the apps are known
#       eu_result <app> ok|wait|no <text>  as each app's fate is known (the last call for an app wins)
#       eu_gradle <tasks…>                 the build; then  eu_task_state <task>  →  ok | failed | notrun
#       eu_build_why                       a short reason for a build that did not finish

EU_REPORT_TITLE=""; EU_REPORT_APPS=(); declare -A EU_REPORT_STATE=() EU_REPORT_TEXT=()
EU_BUILD_LOG=""; EU_BUILD_END=""

eu_report_begin() { EU_REPORT_TITLE="$1"; shift; EU_REPORT_APPS=("$@"); trap eu_report_print EXIT; trap 'exit 130' INT TERM HUP; }
eu_result() { EU_REPORT_STATE[$1]="$2"; EU_REPORT_TEXT[$1]="$3"; }

eu_report_print() {
  local code=$? app bad=0 waiting=0 state
  trap - EXIT
  [ -n "${SUDO_KEEPALIVE:-}" ] && kill "$SUDO_KEEPALIVE" 2>/dev/null
  echo; echo "════════ $EU_REPORT_TITLE: what happened to each app ════════"
  for app in "${EU_REPORT_APPS[@]}"; do
    state="${EU_REPORT_STATE[$app]:-}"
    case "$state" in
      ok)   printf '  %-11s %s\n' "$app" "${EU_REPORT_TEXT[$app]}" ;;
      wait) printf '  %-11s NOT YET: %s\n' "$app" "${EU_REPORT_TEXT[$app]}"; waiting=$((waiting + 1)) ;;
      no)   printf '  %-11s NOT INSTALLED: %s\n' "$app" "${EU_REPORT_TEXT[$app]}"; bad=$((bad + 1)) ;;
      *)    printf '  %-11s NOT INSTALLED: the script stopped before it got to this app (exit %s)\n' "$app" "$code"; bad=$((bad + 1)) ;;
    esac
  done
  if [ "$bad" -gt 0 ]; then
    [ -n "$EU_BUILD_LOG" ] && [ -f "$EU_BUILD_LOG" ] && echo "  the build's full output: $EU_BUILD_LOG"
    echo "════════ $bad OF ${#EU_REPORT_APPS[@]} APPS WERE NOT INSTALLED. They still run the build they had. ════════"
    exit 1
  fi
  if [ "$waiting" -gt 0 ]; then echo "════════ none failed; $waiting still run the old build until you close them ════════"
  else echo "════════ all ${#EU_REPORT_APPS[@]} installed ════════"; fi
  exit 0
}

# eu_gradle <tasks…>: the build, shown as it runs and kept in a log; never ends the script; ends a hung build.
eu_gradle() {
  local stall=${EU_BUILD_STALL_S:-$(( ${EU_BUILD_STALL:-15} * 60 ))} limit=$(( ${EU_BUILD_LIMIT:-60} * 60 )) start now last pid
  EU_BUILD_LOG="${EU_TMP:-/tmp}/eu-install-$(date +%Y%m%d-%H%M%S)-$$.log"; EU_BUILD_END=""
  : > "$EU_BUILD_LOG"
  setsid java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
    -Dorg.gradle.java.home="$JBR" -Djava.io.tmpdir="${EU_TMP:-/tmp}" -Dorg.gradle.daemon=false \
    -Pkotlin.compiler.execution.strategy=in-process --continue --console=plain "$@" >"$EU_BUILD_LOG" 2>&1 &
  pid=$!
  tail -n +1 -f --pid="$pid" "$EU_BUILD_LOG" &
  local shown=$!
  start=$(date +%s)
  while kill -0 "$pid" 2>/dev/null; do
    sleep 5
    now=$(date +%s); last=$(stat -c %Y "$EU_BUILD_LOG")
    if grep -q "running out of JVM heap space" "$EU_BUILD_LOG"; then EU_BUILD_END="the build ran out of memory of its own (org.gradle.jvmargs in gradle.properties) and was ended"
    elif [ $((now - last)) -gt "$stall" ]; then EU_BUILD_END="the build wrote nothing for $((stall / 60)) minutes and was ended as hung"
    elif [ $((now - start)) -gt "$limit" ]; then EU_BUILD_END="the build ran over $((limit / 60)) minutes and was ended"
    fi
    if [ -n "$EU_BUILD_END" ]; then kill -TERM -- "-$pid" 2>/dev/null; sleep 3; kill -KILL -- "-$pid" 2>/dev/null; fi
  done
  wait "$pid" 2>/dev/null; local code=$?
  # Only the two started here are waited for. A bare `wait` also waits for the caller's own background jobs, and
  # install-desktop.sh keeps one running for as long as it lives (the sudo keep-alive): on 2026-12-07 that made
  # the script sit for good after "BUILD SUCCESSFUL".
  wait "$shown" 2>/dev/null
  [ -n "$EU_BUILD_END" ] && echo "BUILD ENDED: $EU_BUILD_END" | tee -a "$EU_BUILD_LOG"
  return "$code"
}

# eu_task_state <:module:task>: did that task of the last build finish?  ok | failed | notrun
eu_task_state() {
  if grep -q "^> Task $1 FAILED" "$EU_BUILD_LOG"; then echo failed
  elif grep -q "^> Task $1\( \|$\)" "$EU_BUILD_LOG"; then echo ok
  else echo notrun; fi
}

# eu_build_why <:module>: one line on why a module's task did not finish (for the report).
eu_build_why() {
  local failed
  failed=$(grep -m1 "^> Task $1:[A-Za-z0-9]* FAILED" "$EU_BUILD_LOG" | sed 's/^> Task //; s/ FAILED//')
  if [ -n "$failed" ]; then echo "its build failed at $failed (first error: $(grep -m1 -E '^e: |error: ' "$EU_BUILD_LOG" | cut -c1-160))"
  elif [ -n "$EU_BUILD_END" ]; then echo "$EU_BUILD_END before this app was built"
  else echo "its build did not finish (something it needs failed to build; see the log)"; fi
}
