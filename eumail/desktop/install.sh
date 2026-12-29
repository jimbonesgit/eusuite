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
#
# A RUNNING eumail IS LEFT ALONE (docs/DESKTOP_UPDATES.md): the new layer,
# family door and any engine fetched with --engine are made in $APP/next, and
# the launcher puts them in place at the next start with nothing of eumail's
# running. With nothing running that happens before this script ends. Only
# what changed is staged. The launcher, icons and menu entry are replaced at
# once (renamed over: nothing running reads them again).
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUMAIL_HOME:-$HOME/.local/share/eumail}"
TB_LANG="${EUMAIL_LANG:-en-US}"
# The release the layer was last checked against (eumail/CLAUDE.md, State).
PINNED=160.0
# THE CHANNEL: Mozilla's monthly "release" channel, decided 2026-11-23 (docs/EUMAIL.md
# §10.16): the engine is fetched at a release of that channel, and Thunderbird's own updater
# then follows that channel (the build says so in defaults/pref/channel-prefs.js). An ESR
# (e.g. 153.x esr) is refused here: a profile once opened by a newer Thunderbird cannot be
# opened by an older one, and the monthly releases carry the fixes eumail relies on. To move
# to the long-term channel later, take the ESR whose version has caught up with the profile's.
CHANNEL=release
FORCE=0; WANT="$PINNED"
if [ "${1:-}" = "--engine" ]; then FORCE=1; WANT="${2:-$PINNED}"; fi
case "$WANT" in *esr*) echo "eumail follows Thunderbird's monthly channel (docs/EUMAIL.md §10.16); $WANT is a long-term (ESR) release." >&2; exit 1 ;; esac

# What this run puts on is made here first; then only what differs from what
# is installed is kept, and moved into $APP/next (newest wins).
NEW="$APP/next.new"; rm -rf "$NEW"; mkdir -p "$NEW"

if [ "$FORCE" = 1 ] || [ ! -x "$APP/thunderbird/thunderbird" ]; then
  # Never older than the profile (Thunderbird refuses a profile a newer version has used).
  last=$(sed -n 's/^LastVersion=\([0-9][0-9.]*\).*/\1/p' "$APP/profile/compatibility.ini" 2>/dev/null | head -1)
  if [ -n "$last" ] && [ "$WANT" != latest ] && [ "$(printf '%s\n%s\n' "$WANT" "$last" | sort -V | head -1)" != "$last" ]; then
    echo "the eumail profile was last opened by Thunderbird $last; $WANT is older — take $last or newer (install.sh --engine latest)." >&2; exit 1
  fi
  # The first engine goes straight in (nothing can be running without one).
  to="$APP/thunderbird"; [ -x "$APP/thunderbird/thunderbird" ] && to="$NEW/thunderbird"
  ver=$(../../scripts/mozilla-engine.sh thunderbird "$to" "$WANT" "$TB_LANG" | tail -1)
  echo "engine: Thunderbird $ver"
fi
# The updater follows the build's own channel: check it is the one decided.
eng="$APP/thunderbird"; [ -d "$NEW/thunderbird" ] && eng="$NEW/thunderbird"
chan=$(sed -n 's/^pref("app.update.channel", "\([^"]*\)");/\1/p' "$eng/defaults/pref/channel-prefs.js" 2>/dev/null)
[ "$chan" = "$CHANNEL" ] || echo "note: the engine's update channel is '${chan:-unknown}', eumail follows '$CHANNEL' (docs/EUMAIL.md §10.16)." >&2

# The layer: a mirror of ./layer (a file removed from the repo goes from the install too).
cp -r layer "$NEW/layer"
# the PDF reader's saved signatures, one set with eubrowser (the same file in both layers)
install -Dm644 ../../scripts/mozilla/EuPdfSignatures.sys.mjs "$NEW/layer/ui/EuPdfSignatures.sys.mjs"
# the tones that follow the day and seasons (the recipe is every app's: eu-look/web)
install -Dm644 ../../scripts/mozilla/EuTones.sys.mjs "$NEW/layer/ui/EuTones.sys.mjs"
install -Dm644 ../../eu-look/web/eu-tide.js "$NEW/layer/ui/eu-tide.mjs"
install -Dm755 eumail-family.py "$NEW/eumail-family"

# The family door's MailExtension, zipped from layer/extension. The launcher
# lays it in the profile's extensions folder at every start; Thunderbird takes
# a changed copy as an update (bump "version" in manifest.json with every change).
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
(cd layer/extension && python3 -c 'import sys,zipfile; z=zipfile.ZipFile(sys.argv[1],"w",zipfile.ZIP_DEFLATED); [z.write(f) for f in sys.argv[2:]]' "$tmp/door.xpi" manifest.json background.js translate/schema.json translate/parent.js)
install -m644 "$tmp/door.xpi" "$NEW/eumail-family.xpi"

# the launcher: renamed over the old one (a launcher still running keeps reading its own copy)
mkdir -p "$HOME/.local/bin"
install -m755 eumail "$HOME/.local/bin/.eumail.new" && mv -f "$HOME/.local/bin/.eumail.new" "$HOME/.local/bin/eumail"

# Icons, from the one mark (eumail/art/mark-M12.xml), drawn by eubrowser's icon builder.
python3 ../../eubrowser/art/build_icon.py ../art/mark-M12.xml --out "$tmp/icons" --name eumail >/dev/null
for s in 16 32 48 64 128 256 512; do
  install -Dm644 "$tmp/icons/eumail-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eumail.png"
done
# The same mark for the places Thunderbird shows its own logo inside its windows (About,
# account setup, the start page): layer/ui/brand, read by EumailUi.sys.mjs. Drawn here, so
# the repo holds no copies; the SVG names carry the PNG inside (a picture file may not
# reach outside itself).
B="$NEW/layer/ui/brand"; mkdir -p "$B"
for s in 16 32 48 64 128 256; do install -m644 "$tmp/icons/eumail-$s.png" "$B/icon$s.png"; done
install -m644 "$tmp/icons/eumail-128.png" "$B/about.png"
install -m644 "$tmp/icons/eumail-256.png" "$B/about-logo.png"
install -m644 "$tmp/icons/eumail-512.png" "$B/about-logo@2x.png"
python3 - "$tmp/icons/eumail-256.png" "$B" <<'PY'
import base64, sys
png = base64.b64encode(open(sys.argv[1], "rb").read()).decode()
logo = ('<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 256 256">'
        '<image width="256" height="256" href="data:image/png;base64,%s"/></svg>\n' % png)
for name in ("about-logo.svg", "logo-gradient.svg"):
    open(sys.argv[2] + "/" + name, "w").write(logo)
open(sys.argv[2] + "/about-wordmark.svg", "w").write(
    '<svg xmlns="http://www.w3.org/2000/svg" width="270" height="48" viewBox="0 0 270 48">'
    '<text x="0" y="36" font-family="system-ui, sans-serif" font-size="36" font-weight="600" fill="#D4860A">eumail</text></svg>\n')
PY
mkdir -p "$HOME/.local/share/applications"
sed "s#@BIN@#$HOME/.local/bin/eumail#g" eumail.desktop > "$HOME/.local/share/applications/eumail.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -f -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true

# Keep what changed, hand it to the launcher, and let it put it in place now if nothing runs.
mkdir -p "$APP/next"
for item in "$NEW"/*; do
  name=${item##*/}
  if [ "$name" != thunderbird ] && diff -rq --no-dereference "$item" "$APP/$name" >/dev/null 2>&1; then
    rm -rf "$item" "$APP/next/$name"     # the same as installed: nothing to wait for
  else
    rm -rf "$APP/next/$name"; mv "$item" "$APP/next/$name"
  fi
done
rmdir "$NEW"; rmdir "$APP/next" 2>/dev/null || true
mkdir -p "$HOME/.local/share/eumail"; echo "source $(date -u +%Y.%m.%d.%H%M)" > "$HOME/.local/share/eumail/.eusuite-package"   # (a package laying this writes its own version after)
if "$HOME/.local/bin/eumail" --apply-pending; then
  echo "installed: eumail ($("$APP/thunderbird/thunderbird" --version 2>/dev/null || echo engine))"
else
  echo "eumail is open: it will update when it next closes (the new version is put in place at its next start)."
fi
