#!/usr/bin/env bash
# Family apps as built, with eushell, on an invisible desktop of their own: do tabs really go from one program's window
# into another's? (docs/SHARED_TABS.md)
#   scripts/gb :desktop:packageDeb :euhome-desktop:packageDeb :eustudio-desktop:packageDeb :eusync-desktop:packageDeb
#   eushell/tests/run.sh [pictures' folder]        (EUT_PLAY=corners: only the windows' corners, corners.py; EUT_PLAY=tray: eusync in the bar, tray.py;
#   EUT_PLAY=closes: closing a window closes the app, closes.py, after scripts/gb :eumessages-desktop:packageDeb, :eusafe-desktop:packageDeb and, for its made-up vault, :eusafe-desktop:test --tests "*SafeTrayTest*")
#   EUT_PLAY=fillwalk: eusafe and eubrowser together as a person uses them, fillwalk.py;
#   EUT_PLAY=buttonwalk: eubrowser's eusafe button and where eusafe's panel drops down, two screens, buttonwalk.py;
#   EUT_PLAY=boxspeed: how long until the passphrase box takes keys, boxspeed.py;
#   EUT_PLAY=safeheap: what a locked eusafe still holds in memory, safeheap.py;
#   EUT_PLAY=closesall: EVERY program closed in EVERY way, closesall.py (all fourteen packaged; EUT_DEBS=folder of packages,
#   EUT_ONE="eutime eusync" and EUT_WAYS="xerror corpse": only those; the whole of it takes over an hour)
# The home folder in there is EMPTY and in memory (nothing of the person's is seen, eumeter's record least of all), there
# is no network, and it all ends with the command.
# NOT IN /opt (2026-12-25): the computer's updater takes every program under /opt/<app>/ for the installed app, running,
# and sees the ones in here too; they stand in /tmp/opt (tabs.py OPT), and eushell in here is told so. The computer's own
# /opt and what its updater keeps are out of sight.
# Its programs are its own too (--unshare-pid, 2026-12-22): tabs.py ends "euhome" by name, and without this the name
# was looked for among the computer's own programs, where the person's running euhome has the same one.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
if [ -z "${EU_JOB:-}" ]; then exec "$REPO/scripts/eu-run" --heavy --mem 7G --hours 1 eushell-tabs -- "$0" "$@"; fi
if [ -z "${EUT_IN:-}" ]; then
  OUT="$(realpath -m "${1:-$(mktemp -d)}")"; mkdir -p "$OUT"
  # (the packages themselves, unpacked: what is installed is what is tested)
  IN="$(mktemp -d)"; trap 'rm -rf "$IN"' EXIT
  # (EUT_PLAY=closes, closes.py: closing a window closes the app, docs/FAMILY_UI.md §22; its own two programs)
  which="eumeter:desktop euhome:euhome-desktop eustudio:eustudio-desktop eusync:eusync-desktop"
  [ "${EUT_PLAY:-}" = closes ] && which="eumessages:eumessages-desktop eusafe:eusafe-desktop"
  # (EUT_PLAY=safesearch, safesearch.py: eusafe's list, search and pages in the real window, docs/EUSAFE.md §14.40)
  [ "${EUT_PLAY:-}" = safesearch ] && which="eusafe:eusafe-desktop"
  # (EUT_PLAY=fillwalk, fillwalk.py: eusafe and eubrowser together, docs/EUSAFE.md §14.55. The real engine, a copy, with
  # eubrowser's layer from here or from EUT_FAMILY, an older checkout; only what the walk reads the screen by is added)
  if [ "${EUT_PLAY:-}" = fillwalk ] || [ "${EUT_PLAY:-}" = boxspeed ] || [ "${EUT_PLAY:-}" = buttonwalk ]; then
    which="eusafe:eusafe-desktop"; F="${EUT_FAMILY:-$REPO}"; E="$OUT/eb"; rm -rf "$E"; mkdir -p "$E"
    python3 -c 'import sys; sys.path.insert(0, sys.argv[1]); from own_home import copy_engine; copy_engine(sys.argv[2], sys.argv[3])' "$REPO/eubrowser/desktop/tests" "${EUT_ENGINE:-$HOME/.local/share/eubrowser/firefox}" "$E/firefox"
    rm -rf "$E"/firefox/eubrowser*   # (the installed layer: the launcher lays the one asked for)
    cp -r "$F/eubrowser/desktop/layer" "$E/layer"; cp "$F/eubrowser/desktop/eubrowser" "$E/eubrowser"
    cp "$F"/scripts/mozilla/*.sys.mjs "$E/layer/tabs/"; cp "$F/eu-look/web/eu-tide.js" "$E/layer/tabs/eu-tide.mjs"
    cp "$HERE/FillWalkSays.sys.mjs" "$E/layer/eulock/"
    printf '\n// TEST ONLY (eushell/tests/fillwalk.py)\ntry { ChromeUtils.importESModule("resource://eubrowser-eulock/FillWalkSays.sys.mjs").start(getenv("EUT_SAYS")); } catch (e) { Components.utils.reportError(e); }\n' >> "$E/layer/eubrowser.cfg"
  fi
  [ "${EUT_PLAY:-}" = boxprobe ] || [ "${EUT_PLAY:-}" = safeheap ] && which="eusafe:eusafe-desktop"
  # (EUT_PLAY=safetray, safetray.py: eusafe's panel at its tray icon, and euweather's, one code)
  [ "${EUT_PLAY:-}" = safetray ] && which="eusafe:eusafe-desktop euweather:euweather-desktop"
  [ -n "${EUT_APPS:-}" ] && which="$EUT_APPS"
  [ "${EUT_PLAY:-}" = closesall ] && which="eumeter:desktop eusync:eusync-desktop euhome:euhome-desktop euview:euview-desktop eufiles:eufiles-desktop euweather:euweather-desktop eumessages:eumessages-desktop eutime:eutime-desktop eusafe:eusafe-desktop eubooks:eubooks-desktop eustudio:eustudio-desktop euinstaller:euinstaller-desktop eureferences:eureferences-desktop eucalendar:eucalendar-desktop"
  apps=(); for a in $which; do
    # (EUT_DEBS: a folder of packages kept from before a change, to see the same play over what was there before it)
    n="${a%%:*}"; deb="$(ls -t "${EUT_DEBS:-$REPO/${a#*:}/build/compose/binaries/main/deb}/${n}"_*.deb 2>/dev/null | head -1)"
    [ -n "$deb" ] || { echo "$n is not built: see the top of this file" >&2; exit 1; }
    dpkg-deb -x "$deb" "$IN"
    # (safeheap.py looks into its memory with Java's own tools, which the packaged eusafe keeps out: this unpacked copy lets them in)
    [ "${EUT_PLAY:-}" = safeheap ] && sed -i '/DisableAttachMechanism/d' "$IN/opt/eusafe/lib/app/eusafe.cfg"
    apps+=(--ro-bind "$IN/opt/$n" "/tmp/opt/$n"); done
  # (the shared Java, where an app's package names it: only read, and no app of its own)
  [ -d /opt/euruntime ] && apps+=(--ro-bind /opt/euruntime /opt/euruntime)
  o="$REPO/euoffice/desktop/out/stage/opt/euoffice"; [ -d "$o" ] && apps+=(--ro-bind "$o" /tmp/opt/euoffice)
  # (/var/lib/dpkg is emptied in there: an app's launcher asks dpkg where its Java is, and dpkg knows only what is installed)
  env -i PATH=/usr/bin:/bin LANG=C.UTF-8 EU_JOB=1 EUT_IN=1 ${EUT_ONE:+EUT_ONE="$EUT_ONE"} ${EUT_PLAY:+EUT_PLAY="$EUT_PLAY"} ${EUT_WAYS:+EUT_WAYS="$EUT_WAYS"} ${EUT_RUNS:+EUT_RUNS="$EUT_RUNS"} ${EUT_FAMILY:+EUT_FAMILY_OLDER=1} USER="$USER" HOME="$HOME" \
    unshare --user --map-current-user --keep-caps --net \
    sh -c 'ip link set lo up; exec setpriv --ambient-caps=-all --inh-caps=-all bwrap "$@"' _ --unshare-pid --die-with-parent --bind / / --dev-bind /dev /dev --proc /proc --tmpfs "$HOME" --tmpfs /tmp --tmpfs "/run/user/$(id -u)" --tmpfs /run/dbus --tmpfs /run/systemd --tmpfs /var/lib/dpkg --tmpfs /opt $([ -d /var/lib/eu-updates ] && echo --tmpfs /var/lib/eu-updates) \
      --ro-bind "$REPO" "$REPO" --bind "$OUT" /tmp/out "${apps[@]}" \
      --setenv XDG_RUNTIME_DIR "/run/user/$(id -u)" --chdir / dbus-run-session -- "$HERE/run.sh"; exit
fi
chmod 700 "$XDG_RUNTIME_DIR"
# a system bus of its own, with nobody on it: the computer itself is out of reach from in here
dbus-daemon --session --fork --nopidfile --address=unix:path=/run/dbus/system_bus_socket >/dev/null 2>&1
ext="$HOME/.local/share/gnome-shell/extensions/eushell@eumeter.com"; mkdir -p "$ext" "$HOME/.config/glib-2.0/settings"
cp "$REPO/eushell/eushell@eumeter.com/"* "$ext/"
sed -i -e 's|`/opt/|`/tmp/opt/|g' -e "s|'/opt/|'/tmp/opt/|g" -e 's|\^\\/opt|^\\/tmp\\/opt|g' "$ext/extension.js"
grep -q '/tmp/opt/' "$ext/extension.js"
# (eubrowser's engine in here is the walk's copy)
[ "${EUT_PLAY:-}" = buttonwalk ] && sed -i -e 's|${HOME}/.local/share/eubrowser/firefox/|/tmp/out/eb/firefox/|g' -e "s|'/eubrowser/firefox/'|'/out/eb/firefox/'|" "$ext/extension.js"
printf "[org/gnome/shell]\nenabled-extensions=['eushell@eumeter.com']\ndisable-user-extensions=false\nwelcome-dialog-last-shown-version='99'\n" > "$HOME/.config/glib-2.0/settings/keyfile"
export GSETTINGS_BACKEND=keyfile XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=GNOME
gnome-shell --headless --wayland --unsafe-mode --virtual-monitor 1600x1000 $([ "${EUT_PLAY:-}" = buttonwalk ] && echo --virtual-monitor 1280x800) --wayland-display eu-t > /tmp/out/shell.log 2>&1 &
sleep 7
export WAYLAND_DISPLAY=eu-t DISPLAY="$(sed -n 's/.*public X11 display \(:[0-9]*\).*/\1/p' /tmp/out/shell.log | head -1)"
export XAUTHORITY="$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* | head -1)"
python3 -I "$HERE/${EUT_PLAY:-tabs}.py"
