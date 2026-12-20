#!/usr/bin/env bash
# Builds and installs the desktop apps — the desktop twin of
# install-phone.sh. Prompts once for sudo.
#
#   ./install-desktop.sh                  every desktop app of the family
#   ./install-desktop.sh eufiles          just that one
#   ./install-desktop.sh eumeter eusafe   just those
#
# Apps: eumeter euhome eusync eufiles euview eumessages eusafe eutime euweather eubooks eucalendar eustudio eureferences euinstaller eubrowser eumail eutube euoffice. Naming apps is
# how a new or risky one goes on by itself (2026-11-16): only the named apps
# are built and replaced; everything else is untouched.
#
# A RUNNING APP IS NEVER STOPPED (Jim, 2026-12-01: "install new version
# when it next closes … same as other apps"). An app that is not running is
# installed at once; one that is running is left completely alone and gets
# its new version the moment its process ends (window, tray Quit, logout,
# reboot), with no password and no question then. The .debs go through
# scripts/desktop-updates/ (eu-apply-updates + eu-updates.path/.service, set
# up by this script, root-owned); eubrowser and eumail stage their layer for
# their launcher to take at the next start with nothing of theirs running.
# The last lines say, per app: installed now / will update when it next
# closes. Design and failure handling: docs/DESKTOP_UPDATES.md.
#
# eusafe was eulock and eutime was euclock until 2026-11-22. The old words
# are still taken as arguments and mean the renamed apps. Installing a
# renamed app REMOVES the package under its old name (dpkg -r, never
# --purge; once neither copy is running), so the menu doesn't show both;
# nothing the person keeps is in a package, and the renamed app takes its old folders over by itself
# at its first start (eu-desk OldHome: ~/.config and ~/.local/share).
#
# dpkg -i, NOT apt install: apt SKIPS a package whose version equals the
# installed one, and a dev rebuild usually carries the same version — every
# "reinstall" was silently a no-op, and fixes people thought were live were
# never on the machine (the Sept-5 tray-icon "still broken" mystery). dpkg
# installs the deb it is given, always.
set -e
cd "$(dirname "$0")"
JBR=/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr

ALL_APPS=(eumeter euhome eusync eufiles euview eumessages eusafe eutime euweather eubooks eucalendar eustudio eureferences euinstaller eubrowser eumail eutube euoffice)
APPS=()
for arg in "$@"; do
  case "$arg" in
    eulock)  echo "eulock is now called eusafe: installing eusafe."; APPS+=(eusafe) ;;
    euclock) echo "euclock is now called eutime: installing eutime."; APPS+=(eutime) ;;
    eumeter|euhome|eusync|eufiles|euview|eumessages|eusafe|eutime|euweather|eubooks|eucalendar|eustudio|eureferences|euinstaller|eubrowser|eumail|eutube|euoffice) APPS+=("$arg") ;;
    *) echo "Unknown: $arg (apps: ${ALL_APPS[*]})" >&2; exit 2 ;;
  esac
done
[ "${#APPS[@]}" -eq 0 ] && APPS=("${ALL_APPS[@]}")
echo "Apps: ${APPS[*]}"
# From here on, however this script ends, its LAST lines say what happened to each app (scripts/eu-build-report.sh).
. scripts/eu-build-report.sh
eu_report_begin "Computer" "${APPS[@]}"
# res <app> <what happened>: a text starting with NOT counts as not installed, "will update when…" as waiting.
res() {
  case "$2" in
    NOT\ updated:\ *)   eu_result "$1" no "${2#NOT updated: }" ;;
    NOT\ installed:\ *) eu_result "$1" no "${2#NOT installed: }" ;;
    NOT*|staged*)       eu_result "$1" no "$2" ;;
    will\ update*)      eu_result "$1" wait "$2" ;;
    *)                  eu_result "$1" ok "$2" ;;
  esac
}

# The Gradle module each packaged app is built from. eubrowser is not a
# Gradle module (see eubrowser/CLAUDE.md) and is handled at the end.
module_of() {
  case "$1" in
    eumeter) echo desktop ;;
    *)       echo "$1-desktop" ;;
  esac
}

# The package name an app had before it was renamed (empty: never renamed).
old_name_of() {
  case "$1" in
    eusafe) echo eulock ;;
    eutime) echo euclock ;;
  esac
}

DEB_APPS=()
WANT_EUBROWSER=0
WANT_EUMAIL=0
WANT_EUTUBE=0
WANT_EUOFFICE=0
for app in "${APPS[@]}"; do
  if [ "$app" = eubrowser ]; then WANT_EUBROWSER=1
  elif [ "$app" = eumail ]; then WANT_EUMAIL=1
  elif [ "$app" = eutube ]; then WANT_EUTUBE=1
  elif [ "$app" = euoffice ]; then WANT_EUOFFICE=1
  else DEB_APPS+=("$app"); fi
done

# THE PASSWORD IS ASKED FOR FIRST (Jim, 2026-11-22), not minutes in, after
# the build: enter it once at the start and walk away. sudo forgets after a
# while, so it is kept awake quietly until this script ends. eubrowser and
# eumail need no password; a run of only those asks for none.
if [ "${#DEB_APPS[@]}" -gt 0 ] || [ "$WANT_EUOFFICE" = 1 ]; then
  echo "The installs need your password; asking now so the rest can run unattended."
  sudo -v
  ( while kill -0 $$ 2>/dev/null; do sudo -n true 2>/dev/null || exit; sleep 50; done ) &
  SUDO_KEEPALIVE=$!
  # (ended by the report as the script ends: scripts/eu-build-report.sh)
  # "Update when it next closes": the root-owned helper and its systemd units,
  # put in place the first time and refreshed when they change (nothing to do
  # by hand). docs/DESKTOP_UPDATES.md.
  sudo scripts/desktop-updates/setup.sh
fi
EU_UPDATE=/usr/local/sbin/eu-apply-updates
# The source these builds come from, told to the helper with each app (stage --from): euinstaller then never fetches
# a public build made from the same source over this computer's own (docs/EUINSTALLER.md). Only for a clean tree:
# with changes not yet committed, a build is not any commit's.
FROM=(); git diff --quiet HEAD 2>/dev/null && FROM=(--from "$(git rev-parse HEAD)")
STAGED=()      # the .deb apps handed to eu-apply-updates in this run
RESULTS=()     # "<app>|<what happened>" for the last lines

if [ "${#DEB_APPS[@]}" -gt 0 ]; then
  TASKS=()
  for app in "${DEB_APPS[@]}"; do TASKS+=(":$(module_of "$app"):packageDeb"); done
  TASKS+=(":eu-runtime:sharedRuntime")   # the Java they share (docs/SHARED_RUNTIME.md)
  # packaging works on the real disk: /tmp is in memory and ten apps at once filled it (2026-12-01: truncated .debs)
  EU_TMP="$HOME/.cache/eu-build-tmp"; mkdir -p "$EU_TMP"; export TMPDIR="$EU_TMP"
  # jpackage is its own Java process and ignores TMPDIR: without this it copied every runtime into /tmp and hit the quota (2026-12-02: four packageDeb FAILED)
  export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djava.io.tmpdir=$EU_TMP"
  # ONE build for all of them, but one app failing no longer stops the rest, a hung build is ended, and no
  # failure ends this script: each app's fate is read from the build's output. Nothing is left in memory after
  # (no daemon, the compiler inside the build: 2026-12-01, idle daemons held 3.5 GB).
  eu_gradle "${TASKS[@]}" || echo "The build did not finish for every app; installing the ones it did finish."
  BUILT=()
  for app in "${DEB_APPS[@]}"; do
    if [ "$(eu_task_state ":$(module_of "$app"):packageDeb")" = ok ] && ls "$(module_of "$app")"/build/compose/binaries/main/deb/*.deb >/dev/null 2>&1; then BUILT+=("$app")
    else res "$app" "NOT updated: $(eu_build_why ":$(module_of "$app")")"; fi
  done
  DEB_APPS=("${BUILT[@]}")

  DEBS=()
  for app in "${DEB_APPS[@]}"; do
    DEBS+=("$(ls "$(module_of "$app")"/build/compose/binaries/main/deb/*.deb)")
  done

  # ONE JAVA FOR ALL OF THEM (Jim, 2026-11-27; docs/SHARED_RUNTIME.md): each package goes on without its own copy of
  # the runtime and the common libraries, which stand once in /opt/euruntime. Whatever does not match, or any failure
  # here: that app goes on whole, with its own copy, as before.
  SLIM="$HOME/.cache/eu-build-tmp/shared"; rm -rf "$SLIM"
  if [ "$(eu_task_state ":eu-runtime:sharedRuntime")" = ok ] && SHARE=$(python3 -I scripts/desktop-runtime/share.py --shared eu-runtime/build/shared --out "$SLIM" "${DEBS[@]}"); then
    RUNTIME_DEB=$(awk '$1=="runtime"{print $2}' <<<"$SHARE")
    if dpkg -s "$(basename "$RUNTIME_DEB" .deb)" >/dev/null 2>&1 || sudo "$EU_UPDATE" stage "$RUNTIME_DEB" >/dev/null; then
      for i in "${!DEB_APPS[@]}"; do
        slim=$(awk -v a="${DEB_APPS[$i]}" '$1=="shared" && $2==a {print $3}' <<<"$SHARE")
        [ -n "$slim" ] && DEBS[$i]=$slim
      done
    fi
    grep '^whole' <<<"$SHARE" | while read -r _ app _ why; do echo "$app keeps its own copy of Java: $why"; done
  else
    echo "The shared Java could not be made; each app goes on with its own copy."
  fi

  # NO APP IS STOPPED. Installing over a running JVM swaps the jars under
  # it and its next class load throws (2026-09-13/14); that used to be met by
  # killing the app first, which was the wrong cure. Now each .deb is STAGED
  # (root-owned /var/lib/eu-updates/pending) and eu-updates.service installs
  # it as soon as that app has no process left: at once if it is not
  # running, else when it next closes. A renamed app's old package goes with
  # it (--also-remove), once neither copy is running; the program only, never
  # --purge: its folders are taken over by the renamed app at its first start.
  for i in "${!DEB_APPS[@]}"; do
    app=${DEB_APPS[$i]}; extra=()
    old=$(old_name_of "$app")
    if [ -n "$old" ] && dpkg -s "$old" >/dev/null 2>&1; then
      extra=(--also-remove "$old")
      echo "$old is now called $app: the package $old goes when $app is installed (what you keep in it opens in $app)."
    fi
    sudo "$EU_UPDATE" stage "${DEBS[$i]}" "${extra[@]}" "${FROM[@]}" >/dev/null && STAGED+=("$app") \
      || res "$app" "NOT updated: its .deb could not be staged (see above)"
  done
  rm -rf "$SLIM"
  sudo systemctl start --no-block eu-updates.service

  # NOTHING IS RELAUNCHED. eusync never was (Jim, 2026-09-15: a carrier
  # that starts itself on install is one surprise too many). eumeter used to
  # be, and that was wrong too: started from here it inherits this shell —
  # from an editor's sandboxed terminal that skews things like which app a
  # notification is attributed to ("Unknown app"). Start them from the menu
  # or the tray, the way they are always started.
fi

# eubrowser: its own installer lays the layer, launcher and icon under
# ~/.local, no sudo. It downloads the engine only if there is none. Its
# failure must not undo the installs above.
# What its launcher has not taken yet waits in ~/.local/share/eubrowser/next:
# a running eubrowser (or eumessages' unseen one, the same engine) is left
# alone and the launcher puts the new layer in place at the next start with
# nothing of eubrowser's running.
layer_result() { # layer_result <app> <its folder>
  if [ -d "$2/next" ]; then res "$1" "will update when it next closes"
  else res "$1" "installed now"; fi
}
if [ "$WANT_EUBROWSER" = 1 ]; then
  if eubrowser/desktop/install.sh; then layer_result eubrowser "${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}"
  else echo "eubrowser NOT installed — see the message above" >&2; res "eubrowser" "NOT updated (see above)"; fi
fi

# eumail: Thunderbird and our layer, installed the same way as eubrowser
# (eumail/desktop/install.sh, under ~/.local, no sudo; the engine fetched
# once, pinned and checksum-checked). A running eumail is left alone; what
# it has not taken yet waits in ~/.local/share/eumail/next for its next start.
if [ "$WANT_EUMAIL" = 1 ]; then
  if eumail/desktop/install.sh; then layer_result eumail "${EUMAIL_HOME:-$HOME/.local/share/eumail}"
  else echo "eumail NOT installed — see the message above" >&2; res "eumail" "NOT updated (see above)"; fi
fi

# eutube: a window on YouTube, and a screen for the phone's remote (eutube/docs/desktop.md).
# It runs in eubrowser's engine, so eubrowser's layer goes on with it, also when only eutube was named.
if [ "$WANT_EUTUBE" = 1 ]; then
  if { [ "$WANT_EUBROWSER" = 1 ] || eubrowser/desktop/install.sh; } && eutube/desktop/install.sh; then
    if [ -d "${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}/next" ]; then res eutube "will update when eubrowser next closes"
    else res eutube "installed now"; fi
  else echo "eutube NOT installed — see the message above" >&2; res "eutube" "NOT updated (see above)"; fi
fi

# What a .deb Recommends, put on by name, one at a time (dpkg -i never does): one missing package doesn't stop the rest.
recommended() { # recommended <app> <its .deb> <what is missing without them>
  for pkg in $(dpkg-deb -f "$2" Recommends 2>/dev/null | tr ',' '\n' | sed 's/|.*//; s/(.*//; s/[[:space:]]//g' | grep -v '^$' || true); do
    dpkg -s "$pkg" >/dev/null 2>&1 || sudo apt-get install -y -o DPkg::Lock::Timeout=600 "$pkg" \
      || echo "$1: couldn't install $pkg ($3)" >&2
  done
}

# euview draws a PDF with poppler-utils and plays sound and video with VLC's engine.
case " ${STAGED[*]:-} " in *" euview "*)
  EUVIEW_DEB=$(ls -t euview-desktop/build/compose/binaries/main/deb/*.deb 2>/dev/null | head -1 || true)
  [ -z "$EUVIEW_DEB" ] || recommended euview "$EUVIEW_DEB" "PDFs, sound or video may not open in it" ;;
esac

# euoffice: not a Gradle module either (euoffice/CLAUDE.md). Its .deb is made by
# euoffice/desktop/build.sh, whose first run takes hours, so it is never built
# here: this installs the last build, if there is one, and says how old it is.
# A RUNNING euoffice IS NOT STOPPED (it holds unsaved documents: 2026-11-22):
# its .deb is staged like the others and goes on when it next closes.
if [ "$WANT_EUOFFICE" = 1 ]; then
  EUOFFICE_DEB=$(ls -t euoffice/desktop/out/euoffice_*.deb 2>/dev/null | head -1 || true)
  if [ -z "$EUOFFICE_DEB" ]; then
    echo "euoffice: NOT installed — no build yet. Run euoffice/desktop/build.sh, then this again."
    res "euoffice" "NOT installed: no build yet (euoffice/desktop/build.sh)"
  else
    echo "euoffice: the build of $(date -r "$EUOFFICE_DEB" '+%Y-%m-%d %H:%M') (rebuild: euoffice/desktop/build.sh)"
    # dpkg -i resolves nothing: what the package Depends on (Qt6 WebEngine)
    # is put on first by eu-apply-updates (apt-get satisfy, never removing).
    sudo "$EU_UPDATE" stage "$EUOFFICE_DEB" >/dev/null && STAGED+=(euoffice) \
      || res "euoffice" "NOT updated: its .deb could not be staged (see above)"
    sudo systemctl start --no-block eu-updates.service
    # Its Recommends (spelling dictionaries, the fonts for Japanese and for
    # Microsoft documents) are what make "check my French" and a .docx from
    # someone else look right; dpkg -i never installs those. Asked for by
    # name, one at a time, so one missing package doesn't stop the rest.
    # Separate packages: put on now, even while euoffice runs.
    recommended euoffice "$EUOFFICE_DEB" "spelling or fonts may be missing for some languages"
  fi
fi

# THE LAST LINES: per app, what happened. A .deb app not running is
# installed within seconds; this waits for those (up to 20 min, euoffice's
# .deb is large) and does not wait for the running ones.
if [ "${#STAGED[@]}" -gt 0 ]; then
  echo "installing what is not running…"
  deadline=$(( $(date +%s) + 1200 ))
  while :; do
    pending=0
    for app in "${STAGED[@]}"; do
      case "$("$EU_UPDATE" status "$app" | cut -d' ' -f2)" in installed|waiting|failed) ;; *) pending=1 ;; esac
    done
    [ "$pending" = 0 ] || [ "$(date +%s)" -gt "$deadline" ] && break
    sleep 1
  done
  for app in "${STAGED[@]}"; do
    read -r _ state ver _ detail <<<"$("$EU_UPDATE" status "$app")"
    case "$state" in
      installed) res "$app" "installed now ($ver)" ;;
      waiting)   res "$app" "will update when it next closes ($ver)" ;;
      failed)    res "$app" "NOT updated: the install failed, the version you had still works. Log: $detail" ;;
      *)         res "$app" "staged ($ver), not installed yet: sudo systemctl status eu-updates.service" ;;
    esac
  done
fi
# The report (scripts/eu-build-report.sh) is printed as the script ends: one line per app, and in capitals if
# any app was NOT installed.
