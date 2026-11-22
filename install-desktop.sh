#!/usr/bin/env bash
# Builds and installs the desktop apps — the desktop twin of
# install-phone.sh. Prompts once for sudo.
#
#   ./install-desktop.sh                  every desktop app of the family
#   ./install-desktop.sh eufiles          just that one
#   ./install-desktop.sh eumeter eusafe   just those
#
# Apps: eumeter eusync eufiles euview eumessages eusafe eutime euweather eubrowser eumail euoffice. Naming apps is
# how a new or risky one goes on by itself (2026-11-16): only the named apps
# are built, stopped and replaced; everything else keeps running untouched.
#
# eusafe was eulock and eutime was euclock until 2026-11-22. The old words
# are still taken as arguments and mean the renamed apps. Installing a
# renamed app stops and REMOVES the package under its old name (dpkg -r,
# never --purge), so the menu doesn't show both; nothing the person keeps
# is in a package, and the renamed app takes its old folders over by itself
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

ALL_APPS=(eumeter eusync eufiles euview eumessages eusafe eutime euweather eubrowser eumail euoffice)
APPS=()
for arg in "$@"; do
  case "$arg" in
    eulock)  echo "eulock is now called eusafe: installing eusafe."; APPS+=(eusafe) ;;
    euclock) echo "euclock is now called eutime: installing eutime."; APPS+=(eutime) ;;
    eumeter|eusync|eufiles|euview|eumessages|eusafe|eutime|euweather|eubrowser|eumail|euoffice) APPS+=("$arg") ;;
    *) echo "Unknown: $arg (apps: ${ALL_APPS[*]})" >&2; exit 2 ;;
  esac
done
[ "${#APPS[@]}" -eq 0 ] && APPS=("${ALL_APPS[@]}")
echo "Apps: ${APPS[*]}"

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
WANT_EUOFFICE=0
for app in "${APPS[@]}"; do
  if [ "$app" = eubrowser ]; then WANT_EUBROWSER=1
  elif [ "$app" = eumail ]; then WANT_EUMAIL=1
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
  trap 'kill "$SUDO_KEEPALIVE" 2>/dev/null || true' EXIT
fi

if [ "${#DEB_APPS[@]}" -gt 0 ]; then
  TASKS=()
  for app in "${DEB_APPS[@]}"; do TASKS+=(":$(module_of "$app"):packageDeb"); done
  java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
    -Dorg.gradle.java.home="$JBR" "${TASKS[@]}"

  DEBS=()
  for app in "${DEB_APPS[@]}"; do
    DEBS+=("$(ls "$(module_of "$app")"/build/compose/binaries/main/deb/*.deb)")
  done

  # STOP THE RUNNING COPIES FIRST. Installing over a running JVM swaps the
  # jars underneath it; its next class load throws, and the tray sits there
  # "carrying" nothing for hours (2026-09-13 and again 2026-09-14). Leaving
  # "quit and relaunch" to the person was the bug. Only the apps being
  # installed are stopped.
  # A renamed app is also stopped under its OLD name (/opt/eulock/bin/eulock):
  # that copy is about to be removed, and the new one must not start beside it.
  PROGS=()      # the program names to stop: each app, and its old name if it had one
  for app in "${DEB_APPS[@]}"; do
    PROGS+=("$app")
    old=$(old_name_of "$app"); [ -n "$old" ] && PROGS+=("$old")
  done
  STOPPED=()
  for prog in "${PROGS[@]}"; do
    if pgrep -f "^/opt/$prog/bin/$prog" >/dev/null; then
      STOPPED+=("$prog")
      pkill -f "^/opt/$prog/bin/$prog" 2>/dev/null || true
    fi
  done
  for _ in $(seq 1 20); do
    still=0
    for prog in "${STOPPED[@]}"; do
      pgrep -f "^/opt/$prog/bin/$prog" >/dev/null && still=1
    done
    [ "$still" = 0 ] && break
    sleep 0.5
  done
  for prog in "${STOPPED[@]}"; do
    pkill -9 -f "^/opt/$prog/bin/$prog" 2>/dev/null || true
  done

  sudo dpkg -i "${DEBS[@]}"

  # THE PACKAGE UNDER THE OLD NAME GOES, once the renamed one is on: two
  # copies in the menu, one of them opening onto nothing, is the confusion
  # the rename was for. dpkg -r, never --purge: a package holds the program
  # only, and nothing of the person's is touched (their folders are taken
  # over by the renamed app at its first start).
  for app in "${DEB_APPS[@]}"; do
    old=$(old_name_of "$app"); [ -n "$old" ] || continue
    if dpkg -s "$old" >/dev/null 2>&1; then
      if sudo dpkg -r "$old"; then
        echo "$old is now called $app: the old package $old was removed (the program only; what you keep in it is untouched and opens in $app)."
      else
        echo "$old is now called $app, but the old package could NOT be removed. Remove it by hand: sudo dpkg -r $old" >&2
      fi
    fi
  done

  echo "installed:"
  for deb in "${DEBS[@]}"; do echo "  $(basename "$deb")"; done

  # NOTHING IS RELAUNCHED. eusync never was (Jim, 2026-09-15: a carrier
  # that starts itself on install is one surprise too many). eumeter used to
  # be, and that was wrong too: started from here it inherits this shell —
  # from an editor's sandboxed terminal that skews things like which app a
  # notification is attributed to ("Unknown app"). Start them from the menu
  # or the tray, the way they are always started.
  if [ "${#STOPPED[@]}" -gt 0 ]; then
    echo "stopped for the install — start from the menu when ready (a renamed app under its new name): ${STOPPED[*]}"
  fi
fi

# eubrowser: its own installer lays the layer, launcher and icon under
# ~/.local, no sudo. It downloads the engine only if there is none; a
# running eubrowser is left running and picks the layer up at its next
# start. Its failure must not undo the installs above.
if [ "$WANT_EUBROWSER" = 1 ]; then
  eubrowser/desktop/install.sh || echo "eubrowser NOT installed — see the message above" >&2
fi

# eumail: Thunderbird and our layer, installed the same way as eubrowser
# (eumail/desktop/install.sh, under ~/.local, no sudo; the engine fetched
# once, pinned and checksum-checked). A running eumail is left running and
# picks the layer up at its next start.
if [ "$WANT_EUMAIL" = 1 ]; then
  eumail/desktop/install.sh || echo "eumail NOT installed — see the message above" >&2
fi

# euoffice: not a Gradle module either (euoffice/CLAUDE.md). Its .deb is made by
# euoffice/desktop/build.sh, whose first run takes hours, so it is never built
# here: this installs the last build, if there is one, and says how old it is.
# A running euoffice is NOT stopped unless EUOFFICE_STOP=1 (it holds unsaved documents).
if [ "$WANT_EUOFFICE" = 1 ]; then
  EUOFFICE_DEB=$(ls -t euoffice/desktop/out/euoffice_*.deb 2>/dev/null | head -1 || true)
  if [ -z "$EUOFFICE_DEB" ]; then
    echo "euoffice: NOT installed — no build yet. Run euoffice/desktop/build.sh, then this again."
  else
    echo "euoffice: installing the build of $(date -r "$EUOFFICE_DEB" '+%Y-%m-%d %H:%M') (rebuild: euoffice/desktop/build.sh)"
    # A RUNNING euoffice IS NOT KILLED (2026-11-22). The family's own apps
    # save as you type, so stopping them loses nothing; an office document
    # does not, and pkill -9 here threw away whatever was open and unsaved
    # without a word. So: say it is running and leave it, unless the person
    # says the documents are saved (EUOFFICE_STOP=1).
    if pgrep -f "^/opt/euoffice/bin/coda-qt" >/dev/null && [ "${EUOFFICE_STOP:-0}" != 1 ]; then
      echo "euoffice: NOT installed — it is running, and stopping it would lose unsaved documents." >&2
      echo "          Save and close euoffice, then run this again (or: EUOFFICE_STOP=1 $0 euoffice)." >&2
    else
      if pgrep -f "^/opt/euoffice/bin/coda-qt" >/dev/null; then
        pkill -f "^/opt/euoffice/bin/coda-qt" 2>/dev/null || true
        for _ in $(seq 1 20); do pgrep -f "^/opt/euoffice/bin/coda-qt" >/dev/null || break; sleep 0.5; done
        pkill -9 -f "^/opt/euoffice/bin/coda-qt" 2>/dev/null || true
        echo "euoffice was stopped for the install — start it from the menu when ready"
      fi
      if sudo dpkg -i "$EUOFFICE_DEB"; then
        : # installed and configured
      else
        # dpkg -i installs the deb it is given but resolves nothing: on a
        # machine that isn't the build box the package is left unconfigured
        # for want of its Depends (Qt6 WebEngine). apt finishes the job.
        echo "euoffice: fetching what it depends on…"
        sudo apt-get install -f -y || echo "euoffice NOT fully installed — see the message above" >&2
      fi
      # Its Recommends (spelling dictionaries, the fonts for Japanese and for
      # Microsoft documents) are what make "check my French" and a .docx from
      # someone else look right; dpkg -i never installs those. Asked for by
      # name, one at a time, so one missing package doesn't stop the rest.
      for pkg in $(dpkg-deb -f "$EUOFFICE_DEB" Recommends 2>/dev/null | tr ',' '\n' | sed 's/|.*//; s/(.*//; s/[[:space:]]//g' | grep -v '^$' || true); do
        dpkg -s "$pkg" >/dev/null 2>&1 || sudo apt-get install -y "$pkg" \
          || echo "euoffice: couldn't install $pkg (spelling or fonts may be missing for some languages)" >&2
      done
    fi
  fi
fi
