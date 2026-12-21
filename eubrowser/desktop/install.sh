#!/usr/bin/env bash
# Installs eubrowser for this user — no sudo, everything under ~/.local.
#
#   ~/.local/share/eubrowser/firefox   Mozilla's Firefox build, as shipped
#   ~/.local/share/eubrowser/layer     eubrowser's layer (copied from ./layer)
#   ~/.local/share/eubrowser/profile   eubrowser's own profile (never touched here)
#   ~/.local/bin/eubrowser             the launcher
#
# The engine is downloaded ONCE, here. After that Firefox's own updater
# keeps it current (signed by Mozilla, in the background); this script is
# rerun only to lay a changed layer, launcher or icon — it leaves an
# engine that is already there alone. --engine fetches it afresh.
#
# A RUNNING eubrowser IS LEFT ALONE (docs/DESKTOP_UPDATES.md): the new layer,
# helpers and any engine fetched with --engine are made in $APP/next, and
# the launcher puts them in place at the next start with nothing of
# eubrowser's running (eumessages' unseen instance included). With nothing
# running that happens before this script ends. Only what changed is staged.
# The launcher, icons and menu entry are replaced at once (renamed over:
# nothing running reads them again).
#
# The download is checked against Mozilla's published SHA-256 for that
# exact file before anything is unpacked (scripts/mozilla-engine.sh).
set -euo pipefail
cd "$(dirname "$0")"
APP="${EUBROWSER_HOME:-$HOME/.local/share/eubrowser}"
FX_LANG="${EUBROWSER_LANG:-en-US}"
FORCE=0; [ "${1:-}" = "--engine" ] && FORCE=1

# What this run puts on is made here first; then only what differs from what
# is installed is kept, and moved into $APP/next (a newer run's copy of a
# thing replaces an older one still waiting there: newest wins).
NEW="$APP/next.new"; rm -rf "$NEW"; mkdir -p "$NEW"

if [ "$FORCE" = 1 ] || [ ! -x "$APP/firefox/firefox" ]; then
  # scripts/mozilla-engine.sh: Mozilla's newest release, checked against
  # Mozilla's SHA256SUMS before it is unpacked (shared with eumail). The
  # first engine goes straight in (nothing can be running without one).
  to="$APP/firefox"; [ -x "$APP/firefox/firefox" ] && to="$NEW/firefox"
  ver=$(../../scripts/mozilla-engine.sh firefox "$to" latest "$FX_LANG" | tail -1)
  echo "engine: Firefox $ver"
fi

# The layer: a mirror of ./layer (a file removed from the repo goes from the install too).
cp -r layer "$NEW/layer"
# the reader's saved signatures, one set with eumail (the same file in both layers)
install -Dm644 ../../scripts/mozilla/EuPdfSignatures.sys.mjs "$NEW/layer/tabs/EuPdfSignatures.sys.mjs"
# the tones that follow the day and seasons (the recipe is every app's: eu-look/web)
install -Dm644 ../../scripts/mozilla/EuTones.sys.mjs "$NEW/layer/tabs/EuTones.sys.mjs"
install -Dm644 ../../eu-look/web/eu-tide.js "$NEW/layer/tabs/eu-tide.mjs"
# eureferences' own mark, as it is, for its button in the address bar (layer/eureferences)
install -Dm644 ../../eureferences-desktop/src/main/resources/eureferences-icon.png "$NEW/layer/eureferences/mark.png"
install -Dm644 carry_over.py "$NEW/carry_over.py"
install -Dm644 eumeter_outbox.py "$NEW/eumeter_outbox.py"
install -Dm644 eubrowser_options.py "$NEW/eubrowser_options.py"
# the launcher: renamed over the old one (a launcher still running keeps reading its own copy)
mkdir -p "$HOME/.local/bin"
install -m755 eubrowser "$HOME/.local/bin/.eubrowser.new" && mv -f "$HOME/.local/bin/.eubrowser.new" "$HOME/.local/bin/eubrowser"

# Icons, from the one mark (eubrowser/art/mark.xml).
python3 ../art/build_icon.py --out ../art/out >/dev/null
for s in 16 32 48 64 128 256 512; do
  install -Dm644 "../art/out/eubrowser-$s.png" "$HOME/.local/share/icons/hicolor/${s}x${s}/apps/eubrowser.png"
done
# The same mark for eubrowser's own new tab (layer/newtab: the tab's icon, and the mark tile a person can add).
install -Dm644 ../art/out/eubrowser-128.png "$NEW/layer/newtab/mark.png"
mkdir -p "$HOME/.local/share/applications"
sed "s#@BIN@#$HOME/.local/bin/eubrowser#g" eubrowser.desktop > "$HOME/.local/share/applications/eubrowser.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -f -q -t "$HOME/.local/share/icons/hicolor" 2>/dev/null || true

# Keep what changed, hand it to the launcher, and let it put it in place now if nothing runs.
mkdir -p "$APP/next"
for item in "$NEW"/*; do
  name=${item##*/}
  if [ "$name" != firefox ] && diff -rq --no-dereference "$item" "$APP/$name" >/dev/null 2>&1; then
    rm -rf "$item" "$APP/next/$name"     # the same as installed: nothing to wait for
  else
    rm -rf "$APP/next/$name"; mv "$item" "$APP/next/$name"
  fi
done
rmdir "$NEW"; rmdir "$APP/next" 2>/dev/null || true
mkdir -p "$HOME/.local/share/eubrowser"; echo "source $(date -u +%Y.%m.%d.%H%M)" > "$HOME/.local/share/eubrowser/.eusuite-package"   # (a package laying this writes its own version after)
if "$HOME/.local/bin/eubrowser" --apply-pending; then
  echo "installed: eubrowser ($("$APP/firefox/firefox" --version 2>/dev/null || echo engine))"
else
  echo "eubrowser is open: it will update when it next closes (the new version is put in place at its next start)."
fi
