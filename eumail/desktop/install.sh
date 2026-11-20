#!/usr/bin/env bash
# Installs eumail for the desktop, for this user — no sudo, everything under
# ~/.local (the way eubrowser is installed: eubrowser/desktop/install.sh).
#
#   ~/.local/share/eumail/thunderbird       Mozilla's Thunderbird build, as shipped
#   ~/.local/share/eumail/layer             eumail's layer (copied from ./layer)
#   ~/.local/share/eumail/eumail-family     the family door (native-messaging host)
#   ~/.local/share/eumail/eumail-family.xpi the door's MailExtension
#   ~/.local/share/eumail/profile           eumail's own profile (never touched here)
#   ~/.local/bin/eumail                     the launcher
#
# The engine is downloaded ONCE, here, by scripts/mozilla-engine.sh (shared
# with eubrowser): the release pinned below, checked against Mozilla's
# published SHA-256 before anything is unpacked. After that Thunderbird's
# own updater keeps it current (Mozilla-signed, in the background). Rerun
# this to lay a changed layer, launcher or icon — an engine already there is
# left alone.
#
#   install.sh                 lay the layer; fetch the engine only if there is none
#   install.sh --engine        fetch the pinned engine afresh
#   install.sh --engine latest fetch Mozilla's newest release instead
#
# Never touches ~/.thunderbird or any Thunderbird already installed.
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUMAIL_HOME:-$HOME/.local/share/eumail}"
TB_LANG="${EUMAIL_LANG:-en-US}"
# The release the layer was last checked against (eumail/CLAUDE.md, State).
PINNED=160.0
FORCE=0; WANT="$PINNED"
if [ "${1:-}" = "--engine" ]; then FORCE=1; WANT="${2:-$PINNED}"; fi

if [ "$FORCE" = 1 ] || [ ! -x "$APP/thunderbird/thunderbird" ]; then
  if pgrep -f "^$APP/thunderbird/thunderbird" >/dev/null; then
    echo "eumail is running — close it before replacing its engine." >&2; exit 1
  fi
  ver=$(../../scripts/mozilla-engine.sh thunderbird "$APP/thunderbird" "$WANT" "$TB_LANG" | tail -1)
  echo "engine: Thunderbird $ver"
fi

# The layer: a mirror of ./layer (a file removed from the repo goes from the install too).
rm -rf "$APP/layer"; cp -r layer "$APP/layer"
install -Dm755 eumail-family.py "$APP/eumail-family"

# The family door's MailExtension, zipped from layer/extension. Thunderbird
# re-reads it at every start (policies.json) and takes it when its version
# changed — bump "version" in manifest.json with every change.
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
(cd layer/extension && python3 -c 'import sys,zipfile; z=zipfile.ZipFile(sys.argv[1],"w",zipfile.ZIP_DEFLATED); [z.write(f) for f in sys.argv[2:]]' "$tmp/door.xpi" manifest.json background.js)
cmp -s "$tmp/door.xpi" "$APP/eumail-family.xpi" 2>/dev/null || install -m644 "$tmp/door.xpi" "$APP/eumail-family.xpi"

install -Dm755 eumail "$HOME/.local/bin/eumail"

# Icons, from the one mark (eumail/art/mark-M12.xml), drawn by eubrowser's icon builder.
python3 ../../eubrowser/art/build_icon.py ../art/mark-M12.xml --out "$tmp/icons" --name eumail >/dev/null
for s in 16 32 48 64 128 256 512; do
  install -Dm644 "$tmp/icons/eumail-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eumail.png"
done
mkdir -p "$HOME/.local/share/applications"
sed "s#@BIN@#$HOME/.local/bin/eumail#g" eumail.desktop > "$HOME/.local/share/applications/eumail.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true

echo "installed: eumail ($("$APP/thunderbird/thunderbird" --version 2>/dev/null || echo engine))"
