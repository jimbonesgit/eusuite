#!/usr/bin/env bash
# eubrowser, eumail, eutube (and eushell, GNOME's part) for the computer, as packages anyone can install (docs/EUINSTALLER.md): so that a person
# with no source and no terminal habits gets them as they get the other apps (Jim, 2026-12-19: "we should have
# everything we can just thru there simply").
#
#   scripts/desktop-updates/make-layer-debs.sh <folder>   writes <folder>/<app>_<version>_all.deb for each, prints their paths
#
# Each of the three is a Mozilla program, fetched from Mozilla, with our layer; it lives in the person's own folder
# (<app>/desktop/install.sh, no sudo). The package therefore holds only our layer and that installer. Opened from the
# menu the first time, it sets the app up for that person (a minute, the engine's download) and starts it; after a
# newer package has come, the package itself, the next start or the next login lays the newer layer the same way. What was
# installed from the source gives way to a package made later than it, and only to that. Built from what is committed on main; the same commit gives the same file, byte for byte.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; repo="$(cd "$here/../.." && pwd)"
out=$(realpath "${1:?make-layer-debs.sh <folder>}")
REF="${EU_LAYER_REF:-main}"
# what every one of the installers reads outside its own folder
COMMON=(scripts/mozilla-engine.sh scripts/family_icons.py scripts/mozilla eu-look/web eubrowser/art eumaps/art)
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT

for app in eubrowser eumail eutube; do
  paths=("${COMMON[@]}" "$app/desktop" "$app/art")
  at=$(git -C "$repo" log -1 --format=%ct "$REF" -- "${paths[@]}" scripts/desktop-updates/make-layer-debs.sh)
  ver=$(date -u -d "@$at" +%Y.%m.%d.%H%M)
  d="$work/$app"; tree="$d/usr/share/eusuite/$app/tree"
  mkdir -p "$tree" "$d/DEBIAN" "$d/usr/share/applications" "$d/etc/xdg/autostart"
  git -C "$repo" archive "$REF" "${paths[@]}" | tar -x -C "$tree"
  # (tests and the sheets marks were chosen from are the source's, not the program's)
  rm -rf "$tree"/*/desktop/tests "$tree"/*/art/*candidates* "$tree"/*/art/*.png
  echo "$ver" > "$d/usr/share/eusuite/$app/version"
  case "$app" in
    eubrowser) what="web browser: Firefox and a thin layer"; needs="" ;;
    eumail)    what="mail: Thunderbird and a thin layer"; needs="" ;;
    eutube)    what="YouTube in a window of its own, and a screen for the phone's remote"; needs=", eubrowser" ;;
  esac
  cat > "$d/usr/share/eusuite/$app/start" <<'SH'
#!/usr/bin/env bash
# Starts the app; sets it up for this person first when it is not, or when a newer package has come.
#   start [words for the app…]     start --refresh: at login, only lays a newer layer, starts nothing
set -uo pipefail
app=@APP@
all="${EU_SUITE_DIR:-/usr/share/eusuite}"; here="$(cd "$(dirname "$0")" && pwd)"; [ -d "$all/$app" ] || all="$(dirname "$here")"
data="${XDG_DATA_HOME:-$HOME/.local/share}"
# what stands in this person's folder: the version a package laid, or "source <when>" (install-desktop.sh). The newer wins,
# whichever way it came. (Jim, 2026-12-20: the windowed eutube was on the computer for hours while the menu still started
# the old whole-screen one, because a copy from the source was left alone until the next login and nothing said so.)
mark() { echo "$HOME/.local/share/$1/.eusuite-package"; }
laid()    { cat "$(mark "$1")" 2>/dev/null; }
present() { [ -x "$HOME/.local/bin/$1" ]; }
stands()  { local l; l=$(laid "$1"); l=${l#source }; case "$l" in [0-9]*) echo "$l" ;; *) date -u -r "$HOME/.local/bin/$1" +%Y.%m.%d.%H%M ;; esac; }
due()     { present "$1" || return 0; [[ "$(cat "$all/$1/version")" > "$(stands "$1")" ]]; }
lay() { # lay <app>: its own installer, from a copy (it draws its icons beside itself)
  local t rc; t=$(mktemp -d) || return 1
  cp -r "$all/$1/tree/." "$t/" && chmod -R u+w "$t" && ( "$t/$1/desktop/install.sh" ); rc=$?
  rm -rf "$t"
  [ "$rc" = 0 ] && mkdir -p "$(dirname "$(mark "$1")")" && cp "$all/$1/version" "$(mark "$1")"
  return "$rc"
}
parts() { if [ "$app" = eutube ]; then echo eubrowser eutube; else echo "$app"; fi; }
log="${XDG_CACHE_HOME:-$HOME/.cache}/$app-setup.log"; mkdir -p "$(dirname "$log")"

if [ "${1:-}" = --refresh ]; then
  exec 9>"$log.lock"; flock 9
  for a in $(parts); do present "$a" && due "$a" && lay "$a" >"$log" 2>&1; done
  exit 0
fi
exec 9>"$log.lock"; flock 9      # (two starts at once: the second waits for the first's set-up)
for a in $(parts); do
  due "$a" || continue
  if present "$a"; then lay "$a" >"$log" 2>&1 || true; continue; fi   # an older layer still works: never in the way of a start
  if [ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ] && command -v zenity >/dev/null; then
    ( while :; do echo; sleep 1; done ) | zenity --progress --pulsate --no-cancel --title="$a" --width=420 \
      --text="Setting up $a for the first time.\nIt fetches its engine from Mozilla; this takes a minute or two." 2>/dev/null 9>&- &
    bar=$!
    lay "$a" >"$log" 2>&1; rc=$?
    kill "$bar" 2>/dev/null
    [ "$rc" = 0 ] || { zenity --error --title="$a" --width=420 --text="$a could not be set up. Is the internet on?\nTry again from the menu.\n\nWhat happened is in $log" 2>/dev/null 9>&-; exit 1; }
  else
    echo "Setting up $a for the first time; it fetches its engine from Mozilla." >&2
    lay "$a" 2>&1 | tee "$log" >&2; rc=${PIPESTATUS[0]}
    [ "$rc" = 0 ] || { echo "$a could not be set up; see $log" >&2; exit 1; }
  fi
done
exec 9>&-
exec "$HOME/.local/bin/$app" "$@"
SH
  sed -i "s/^app=@APP@$/app=$app/" "$d/usr/share/eusuite/$app/start"; chmod 0755 "$d/usr/share/eusuite/$app/start"
  # the menu entry is the app's own, going through start; once set up, the person's own entry stands in front of it
  sed "s#@BIN@#/usr/share/eusuite/$app/start#g" "$tree/$app/desktop/$app.desktop" > "$d/usr/share/applications/$app.desktop"
  printf '[Desktop Entry]\nType=Application\nName=%s (its newest layer)\nExec=/usr/share/eusuite/%s/start --refresh\nNoDisplay=true\nTerminal=false\n' "$app" "$app" \
    > "$d/etc/xdg/autostart/eusuite-$app.desktop"
  case "$app" in eubrowser) mk=mark.xml ;; eumail) mk=mark-M12.xml ;; eutube) mk=mark-T7.xml ;; esac
  python3 "$tree/eubrowser/art/build_icon.py" "$tree/$app/art/$mk" --out "$work/icons-$app" --name "$app" >/dev/null
  rm -rf "$tree"/eubrowser/art/__pycache__ "$tree"/eumaps/art/__pycache__ "$tree"/scripts/__pycache__
  for s in 48 128 256; do install -Dm644 "$work/icons-$app/$app-$s.png" "$d/usr/share/icons/hicolor/${s}x${s}/apps/$app.png"; done
  echo "/etc/xdg/autostart/eusuite-$app.desktop" > "$d/DEBIAN/conffiles"
  # a newer package takes effect at once for whoever is at the computer, not at their next login
  cat > "$d/DEBIAN/postinst" <<SH
#!/bin/sh
[ "\$1" = configure ] || exit 0
command -v loginctl >/dev/null && loginctl list-users --no-legend 2>/dev/null | while read -r uid name _; do
  [ "\$uid" -ge 1000 ] 2>/dev/null || continue
  home=\$(getent passwd "\$name" | cut -d: -f6); [ -x "\$home/.local/bin/$app" ] || continue
  runuser -u "\$name" -- env HOME="\$home" XDG_RUNTIME_DIR="/run/user/\$uid" timeout 300 /usr/share/eusuite/$app/start --refresh </dev/null >/dev/null 2>&1 || true
done
exit 0
SH
  chmod 0755 "$d/DEBIAN/postinst"
  cat > "$d/DEBIAN/control" <<CTL
Package: $app
Version: $ver
Architecture: all
Maintainer: Jim Bones <https://github.com/jimbonesgit/eusuite/issues>
Depends: python3, python3-cairo, curl, tar, xz-utils, libgtk-3-0t64 | libgtk-3-0, libasound2t64 | libasound2, libdbus-1-3$needs
Recommends: zenity
Section: net
Priority: optional
Homepage: https://github.com/jimbonesgit/eusuite
Description: $what
 The first start sets it up in your own folder and fetches its engine from Mozilla.
CTL
  find "$d" -type d -exec chmod 0755 {} +; chmod -R go-w "$d"; chmod -R a+rX "$d"
  find "$d" -exec touch -h -d "@$at" {} +
  deb="$out/${app}_${ver}_all.deb"
  # what goes out is our files as they are, comments and all: cleaned as the public source is (no given name, no
  # private account, no home folder), and refused if a name is still there
  python3 -I "$repo/scripts/release/clean-tree.py" "$d" || { echo "$app: a name is left in its files" >&2; exit 1; }
  SOURCE_DATE_EPOCH="$at" dpkg-deb --root-owner-group -Zxz --build "$d" "$deb" >/dev/null
  touch -d "@$at" "$deb"
  echo "$deb"
done

# eushell (GNOME only): other programs' windows as tabs in the family's. A GNOME extension for every user of the computer;
# it does nothing until the person turns it on.
at=$(git -C "$repo" log -1 --format=%ct "$REF" -- eushell/eushell@eumeter.com scripts/desktop-updates/make-layer-debs.sh)
ver=$(date -u -d "@$at" +%Y.%m.%d.%H%M); d="$work/eushell"; ext="$d/usr/share/gnome-shell/extensions/eushell@eumeter.com"
mkdir -p "$ext" "$d/DEBIAN"
for f in metadata.json extension.js tray.js corners.js; do git -C "$repo" show "$REF:eushell/eushell@eumeter.com/$f" > "$ext/$f"; done
cat > "$d/DEBIAN/control" <<CTL
Package: eushell
Version: $ver
Architecture: all
Maintainer: Jim Bones <https://github.com/jimbonesgit/eusuite/issues>
Depends: gnome-shell
Section: gnome
Priority: optional
Homepage: https://github.com/jimbonesgit/eusuite
Description: GNOME only: any program's window as a tab in the family's windows
 Off until you turn it on: log out and in, then
 gnome-extensions enable eushell@eumeter.com
CTL
find "$d" -type d -exec chmod 0755 {} +; chmod -R go-w "$d"; chmod -R a+rX "$d"; find "$d" -exec touch -h -d "@$at" {} +
python3 -I "$repo/scripts/release/clean-tree.py" "$d" || { echo "eushell: a name is left in its files" >&2; exit 1; }
deb="$out/eushell_${ver}_all.deb"
SOURCE_DATE_EPOCH="$at" dpkg-deb --root-owner-group -Zxz --build "$d" "$deb" >/dev/null; touch -d "@$at" "$deb"; echo "$deb"
