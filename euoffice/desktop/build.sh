#!/usr/bin/env bash
# Builds euoffice for the Linux desktop: Collabora Office's Qt6 app (qt/) from
# the same monorepo as the phone app, with euoffice's layer, packaged as a
# .deb that installs under /opt/euoffice (what ../../install-desktop.sh installs).
#
#   build.sh     lay, build engine + app, package → euoffice/desktop/out/euoffice_<version>_amd64.deb
#
# THE COST (docs/DEVELOPER_STEPS.md): the first run builds Collabora's LibreOffice
# engine for Linux — hours (roughly 2–3 h on this 8-core machine; not
# measured) and roughly 20–30 GB (symbols off; on, it is about twice that).
# Later runs rebuild only what changed.
#
# Needs: the source (euoffice/fetch.sh) and, once, the build packages the
# release's qt/README.md lists for Ubuntu 24.04 (Qt6 WebEngine among them):
#   sudo apt install -y autoconf automake build-essential cmake fontconfig git \
#     libcap-dev libcppunit-dev libpam0g-dev libpng-dev libssl-dev libtool \
#     libzstd-dev npm pkg-config python3-lxml python3-polib qt6-base-dev \
#     qt6-tools-dev qt6-tools-dev-tools qt6-webengine-dev qt6-websockets-dev \
#     libnss3-dev bison flex gperf nasm zip unzip
#   and the engine's own (https://wiki.documentfoundation.org/Development/BuildingOnLinux:
#   `sudo apt build-dep libreoffice` covers them, with deb-src enabled).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
EU="$(cd "$HERE/.." && pwd)"
REPO="$(cd "$EU/.." && pwd)"
# one heavy job at a time, and nothing of it left running however it ends (scripts/eu-run; Jim, 2026-12-15)
[ -n "${EU_JOB:-}" ] || exec nice -n 10 "$REPO/scripts/eu-run" --heavy --mem "${EU_JOB_MEM:-12G}" --hours 10 euoffice -- "$HERE/build.sh" "$@"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
TREE="${EUOFFICE_DESKTOP_TREE:-$ROOT/src}"
[ -d "$TREE/qt" ] || { echo "no Collabora source at $TREE — run euoffice/fetch.sh (see euoffice/CLAUDE.md)" >&2; exit 1; }
val() { python3 -I -c "import sys; sys.path.insert(0, '$EU'); import layer; print(layer.$1)"; }
NAME="$(val NAME)"; VENDOR="$(val VENDOR)"; INFO_URL="$(val INFO_URL)"; BRANDING="$(val BRANDING)"
JOBS="${EUOFFICE_JOBS:-$(nproc)}"
# NODE (2026-11-23): the release wants Node 20 or newer. Where the system has none (Ubuntu 26.04
# as installed here) the official Node 22 the build root downloaded is used, unpacked beside the
# source by the lead (../euoffice-collabora/hostnode; checked against its SHASUMS256).
if ! command -v node >/dev/null && [ -x "$ROOT/hostnode/bin/node" ]; then export PATH="$ROOT/hostnode/bin:$PATH"; fi
words() { python3 -I -c "import sys; sys.path.insert(0, '$EU'); import layer; print(' '.join(layer.$1))"; }
LANGS="$(words LANGS)"

# euoffice's engine layer (docs/EUOFFICE.md §5): the Microsoft-compatibility defaults
# (engine/euoffice.xcd, read beside the engine's own configuration) and the two fonts
# (Gelasio, Selawik; fetched and checked by fonts/fetch_fonts.sh), laid into the
# engine's runnable tree after every engine build.
lay_engine() {
  local inst="$1"
  "$EU/fonts/fetch_fonts.sh" >/dev/null
  install -Dm644 "$(val ENGINE_XCD)" "$inst/share/registry/euoffice.xcd"
  for f in $(words FONT_FILES); do
    install -Dm644 "$ROOT/fonts/$f" "$inst/share/fonts/truetype/$f"
  done
}
PREFIX=/opt/euoffice
ENGINE_AT="$PREFIX/lib/engine"          # the engine's runnable tree (its instdir) inside the package

# 1 · the layer
python3 -I "$HERE/apply.py" "$TREE"

# 2 · the engine, as upstream's qt/README.md builds it for the desktop app (CPLinux-LOKit),
#     with euoffice's vendor line, euoffice as the engine's product name (its dialogs say
#     %PRODUCTNAME: "Collabora Office" otherwise; decided before the first build, since changing
#     it later rebuilds the whole engine) and without debug symbols (they double the size).
cd "$TREE/engine"
ENGINE_ARGS=(--with-distro=CPLinux-LOKit --without-package-format --with-system-nss
             --disable-symbols "--with-lang=$LANGS" "--with-vendor=$VENDOR" "--with-product-name=$NAME"
             "--with-parallelism=$JOBS")
if [ ! -f config_host.mk ] || [ "$(cat .euoffice-configured 2>/dev/null)" != "${ENGINE_ARGS[*]}" ]; then
  ./autogen.sh "${ENGINE_ARGS[@]}"
  printf '%s' "${ENGINE_ARGS[*]}" > .euoffice-configured
fi
# THE LINKER (2026-11-23): configure picked gold when it was installed, and wrote it into
# config_host.mk. binutils 2.46 (the system upgrade of 2026-11-23) no longer ships gold, so the
# final link failed ("cannot find 'ld'"). Where gold is gone, the plain GNU linker is named on
# make's command line: it overrides config_host.mk without reconfiguring (a reconfigure would
# rebuild the whole engine).
LINKER=()
if grep -q -- '-fuse-ld=gold' config_host.mk && ! command -v ld.gold >/dev/null; then
  LINKER=(USE_LD=-fuse-ld=bfd)
fi
make "${LINKER[@]}"
lay_engine "$TREE/engine/instdir"

# 3 · the Qt app and the editor (browser/), with upstream's branding switches; no server built.
#     WHICH Qt (2026-11-22): the app needs Qt 6.6 or newer (configure.ac, and for real:
#     QWebEngineUrlScheme::FetchApiAllowed). Where the system's Qt is new enough it is used and
#     the package depends on it. Where it is not (Ubuntu 24.04: 6.4.2), the Qt that fetch_qt.sh
#     pins is built against and CARRIED in the package under $PREFIX/lib/qt (carry_qt below),
#     as Collabora's own Flatpak brings its Qt with it.
QT_CARRIED=""
if ! pkg-config --exists 'Qt6Core >= 6.6' Qt6WebEngineWidgets 2>/dev/null; then
  "$HERE/fetch_qt.sh"
  QT_CARRIED="$("$HERE/fetch_qt.sh" --where)"
  export PKG_CONFIG_PATH="$QT_CARRIED/lib/pkgconfig${PKG_CONFIG_PATH:+:$PKG_CONFIG_PATH}"
  export PATH="$QT_CARRIED/bin:$PATH"
  export LDFLAGS="${LDFLAGS:-} -Wl,-rpath,$PREFIX/lib/qt/lib"
  echo "euoffice: the system's Qt is older than 6.6; building with and carrying $QT_CARRIED"
  # The Qt Company's binaries are built WITHOUT H.264/AAC (their build summary: "Proprietary
  # Codecs ... no"): a slideshow then cannot play the MP4 videos PowerPoint embeds (WebM plays).
  # Ubuntu's own qt6-webengine (26.04: 6.10) is built with them: install the Qt packages listed
  # above and the system's Qt is used instead (docs/EUOFFICE.md §17.8).
  echo "euoffice: WARNING: the carried Qt plays no H.264/AAC video (PowerPoint's MP4s stay still in a slideshow)" >&2
fi
cd "$TREE"
[ -x configure ] || ./autogen.sh
# AUTOTOOLS AFTER A SYSTEM UPGRADE (2026-11-23, Ubuntu 26.04): autogen.sh links helper scripts
# (missing, install-sh, …) from the automake of the day; a newer automake removes the old
# folder and leaves the links dangling ("missing: No such file or directory"). Then regenerate
# and configure again (the app only: minutes; the engine is not touched).
if [ -L missing ] && [ ! -e missing ]; then
  ./autogen.sh
  rm -f .euoffice-configured
fi
STAMP="$NAME|$VENDOR|$INFO_URL|$BRANDING|$PREFIX|$QT_CARRIED"
if [ ! -f config.status ] || [ "$(cat .euoffice-configured 2>/dev/null)" != "$STAMP" ]; then
  ./configure --prefix="$PREFIX" --enable-qtapp --disable-server \
              --with-lo-builddir="$TREE/engine" --with-lokit-path="$TREE/engine/include" \
              --with-lo-path="$ENGINE_AT" \
              --with-app-name="$NAME" --with-vendor="$VENDOR" --with-info-url="$INFO_URL" \
              --with-app-branding="$BRANDING"
  printf '%s' "$STAMP" > .euoffice-configured
fi
make -j "$JOBS"

# 4 · the package: upstream's install into a staging root, the engine beside it, our launcher,
#     family door, menu entry and icons; Collabora's own menu entry, metainfo and icons left out
#     (they carry Collabora's name and marks).
OUT="$HERE/out"; STAGE="$OUT/stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
make install DESTDIR="$STAGE"
rm -f "$STAGE$PREFIX"/share/applications/com.collaboraoffice.* "$STAGE$PREFIX"/share/metainfo/com.collaboraoffice.*
find "$STAGE$PREFIX/share/icons" -name 'com.collaboraoffice.*' -delete 2>/dev/null || true
mkdir -p "$STAGE$ENGINE_AT"
cp -a "$TREE/engine/instdir/." "$STAGE$ENGINE_AT/"
# The engine's start picture and logos are Collabora Office's (never shown by the app, but carried):
# euoffice's mark in their place (art/lay_mark.py writes them; Jim 2026-11-23, OFF-1).
for f in intro.png intro-highres.png; do
  install -m644 "$BRANDING/engine/$f" "$STAGE$ENGINE_AT/program/$f"
done
for f in about.svg logo.svg logo_inverted.svg logo-sc.svg logo-sc_inverted.svg; do
  install -m644 "$BRANDING/engine/$f" "$STAGE$ENGINE_AT/program/shell/$f"
done

# 4b · the template gallery in Office formats too (docs/EUOFFICE.md §6.3; Jim: "all microsoft
#      compatibility to start"). Needs the engine just built, so it runs here, after the engine:
#      each gallery template (.odt/.odp) is converted once into a twin beside it (.docx/.pptx) by
#      the engine's own headless converter, and the ODF paths that got a twin are appended to the
#      INSTALLED branding.js (window.euofficeOfficeTemplates), which points the gallery at them
#      (branding/branding.js). A conversion that fails leaves that template as upstream's ODF one
#      and says so; it never stops the build. The intro documents ("Welcome to Spreadsheet …")
#      stay OpenDocument on purpose: their translations ride in an ODF stream the editor applies
#      when the copy opens, which a converted file would lose (docs/EUOFFICE.md §6.3).
office_templates() {
  local manifest dist soffice prof listed=() src twin
  manifest="$(find "$STAGE$PREFIX" -path '*/templates/templates.js' -print -quit)"
  dist="$(dirname "$(dirname "${manifest:-/nonexistent/templates/templates.js}")")"
  soffice="$TREE/engine/instdir/program/soffice"
  if [ ! -f "$dist/branding.js" ] || [ ! -x "$soffice" ]; then
    echo "euoffice: gallery templates left as OpenDocument (no installed branding.js or no engine soffice)" >&2
    return 0
  fi
  prof="$(mktemp -d)"
  for kind in "text odt docx:MS Word 2007 XML" "presentation odp pptx:Impress MS PowerPoint 2007 XML"; do
    set -- $kind; local dir="$dist/templates/files/$1" from="$2"; shift 2; local to="$*"
    ls "$dir"/*."$from" >/dev/null 2>&1 || continue
    timeout 900 "$soffice" --headless --norestore --nologo "-env:UserInstallation=file://$prof" \
      --convert-to "$to" --outdir "$dir" "$dir"/*."$from" >/dev/null 2>&1 || true
  done
  rm -rf "$prof"
  for src in "$dist"/templates/files/text/*.odt "$dist"/templates/files/presentation/*.odp; do
    [ -f "$src" ] || continue
    case "$src" in *.odt) twin="${src%.odt}.docx" ;; *.odp) twin="${src%.odp}.pptx" ;; esac
    if [ -s "$twin" ]; then listed+=("${src#"$dist"/}")
    else echo "euoffice: no Office twin for ${src#"$dist"/}; it stays OpenDocument" >&2; fi
  done
  python3 -I -c 'import json, sys; print("\n/* euoffice build: the gallery templates with an Office twin (desktop/build.sh 4b) */\nwindow.euofficeOfficeTemplates = " + json.dumps(sys.argv[1:]) + ";")' \
    "${listed[@]}" >> "$dist/branding.js"
  echo "euoffice: ${#listed[@]} gallery template(s) as Office files"
}
office_templates

# 4c · the carried Qt (only when the system's is too old, see step 3): what the app needs to run
#      and no more. The libraries are the ones the program, WebEngine's helper and the plugins
#      actually load from the fetched Qt (ldd); qt.conf beside coda-qt points Qt at them. The
#      system packages those binaries need besides become the package's Depends (dpkg -S).
QT_DEPENDS="libqt6webenginewidgets6, libqt6webenginecore6, libqt6webchannel6, libqt6websockets6, libqt6dbus6"
carry_qt() {
  local q="$STAGE$PREFIX/lib/qt" d f lib pkgs needed
  mkdir -p "$q/lib" "$q/libexec" "$q/plugins" "$q/translations"
  install -m755 "$QT_CARRIED/libexec/QtWebEngineProcess" "$q/libexec/QtWebEngineProcess"
  cp -a "$QT_CARRIED/resources" "$q/resources"
  cp -a "$QT_CARRIED/translations/qtwebengine_locales" "$q/translations/"
  cp -a "$QT_CARRIED"/translations/qtbase_*.qm "$QT_CARRIED"/translations/qtwebengine_*.qm "$q/translations/" 2>/dev/null || true
  for d in platforms platforminputcontexts platformthemes xcbglintegrations imageformats iconengines \
           tls networkinformation printsupport \
           wayland-decoration-client wayland-graphics-integration-client wayland-shell-integration; do
    if [ -d "$QT_CARRIED/plugins/$d" ]; then cp -a "$QT_CARRIED/plugins/$d" "$q/plugins/"; fi
  done
  find "$q/plugins" -name '*.debug' -delete
  printf '[Paths]\nPrefix = ../lib/qt\n' > "$STAGE$PREFIX/bin/qt.conf"
  if LD_LIBRARY_PATH="$QT_CARRIED/lib" ldd "$STAGE$PREFIX/bin/coda-qt" | grep 'not found' >&2; then
    echo "euoffice: coda-qt needs libraries nothing here provides (above)" >&2; exit 1
  fi
  # every library those load, in one list: Qt's own are copied, the system's are named
  needed="$(mktemp)"
  { echo "$STAGE$PREFIX/bin/coda-qt"; echo "$q/libexec/QtWebEngineProcess"; find "$q/plugins" -name '*.so'; } \
    | while read -r f; do
        LD_LIBRARY_PATH="$QT_CARRIED/lib" ldd "$f" 2>/dev/null | awk '$2 == "=>" && $3 ~ /^\// { print $3 }'
      done | sort -u > "$needed"
  pkgs=""
  while read -r lib; do
    case "$lib" in
      "$QT_CARRIED"/lib/*) cp -L "$lib" "$q/lib/$(basename "$lib")" ;;
      "$TREE"/*|"$STAGE"/*) ;;
      *) pkgs="$pkgs $( { dpkg -S "$lib" 2>/dev/null || dpkg -S "/usr$lib" 2>/dev/null || true; } | head -1 | cut -d: -f1)" ;;
    esac
  done < "$needed"
  rm -f "$needed"
  QT_DEPENDS="$(printf '%s\n' $pkgs | sort -u | paste -sd, | sed 's/,/, /g')"
  [ -n "$QT_DEPENDS" ] || { echo "euoffice: could not name the system packages the carried Qt needs" >&2; exit 1; }
  # Ubuntu lets a program make the user namespace WebEngine's sandbox needs only if it has a
  # named profile; Ubuntu's own names the system Qt's path, so ours is named here.
  install -Dm644 "$HERE/layer/euoffice.apparmor" "$STAGE/etc/apparmor.d/euoffice"
  echo "euoffice: carrying Qt from $QT_CARRIED ($(du -sh "$q" | cut -f1))"
}
[ -z "$QT_CARRIED" ] || carry_qt
install -Dm755 "$HERE/layer/euoffice" "$STAGE$PREFIX/bin/euoffice"
install -Dm644 "$HERE/layer/euoffice-family.py" "$STAGE$PREFIX/lib/euoffice/euoffice-family.py"
install -Dm644 "$HERE/layer/euoffice.desktop" "$STAGE/usr/share/applications/euoffice.desktop"
# pass 13b: the show and the presenter's view, each its own entry in the window switcher (never in the menu)
for f in euoffice-show euoffice-presenter; do
  install -Dm644 "$HERE/layer/$f.desktop" "$STAGE/usr/share/applications/$f.desktop"
done
( cd "$BRANDING/desktop" && find hicolor -type f ) | while read -r f; do
  install -Dm644 "$BRANDING/desktop/$f" "$STAGE/usr/share/icons/$f"
done
mkdir -p "$STAGE/usr/bin"; ln -sf "$PREFIX/bin/euoffice" "$STAGE/usr/bin/euoffice"
install -Dm644 "$ROOT/fonts/Gelasio-OFL.txt" "$STAGE/usr/share/doc/euoffice/fonts/Gelasio-OFL.txt"
install -Dm644 "$ROOT/fonts/Selawik-LICENSE.txt" "$STAGE/usr/share/doc/euoffice/fonts/Selawik-LICENSE.txt"
install -Dm644 "$ROOT/fonts/TeXGyre-GUST-FONT-LICENSE.txt" "$STAGE/usr/share/doc/euoffice/fonts/TeXGyre-GUST-FONT-LICENSE.txt"

TAG="$(git -C "$TREE" describe --tags --exact-match 2>/dev/null || git -C "$TREE" rev-parse --short HEAD)"
VER="$(printf '%s' "$TAG" | sed 's/^coda-//; s/[^0-9A-Za-z.+~-]/./g')+eu1"
mkdir -p "$STAGE/DEBIAN"
cat > "$STAGE/DEBIAN/control" <<EOF
Package: euoffice
Version: $VER
Architecture: amd64
Maintainer: the eu family <noreply@localhost>
Section: editors
Priority: optional
Depends: python3, libglib2.0-bin, $QT_DEPENDS, libnss3, fontconfig
Recommends: fonts-noto-cjk, hunspell-en-us, hunspell-fr, hunspell-de-de, hyphen-en-us, hyphen-fr, hyphen-de, mythes-en-us, mythes-fr, mythes-de
Description: euoffice - the eu family's office
 Documents, spreadsheets and presentations: Collabora Office (MPL-2.0,
 built on LibreOffice technology) with the eu family's layer. Not made or
 endorsed by Collabora Productivity or The Document Foundation.
EOF
cat > "$STAGE/DEBIAN/postinst" <<'EOF'
#!/bin/sh
command -v update-desktop-database >/dev/null && update-desktop-database -q /usr/share/applications || true
command -v gtk-update-icon-cache >/dev/null && gtk-update-icon-cache -q -t /usr/share/icons/hicolor || true
if [ -f /etc/apparmor.d/euoffice ] && command -v apparmor_parser >/dev/null; then
  apparmor_parser -r /etc/apparmor.d/euoffice 2>/dev/null || true
fi
EOF
[ ! -f "$STAGE/etc/apparmor.d/euoffice" ] || echo /etc/apparmor.d/euoffice > "$STAGE/DEBIAN/conffiles"
chmod 755 "$STAGE/DEBIAN/postinst"
rm -f "$OUT"/euoffice_*.deb
# no path of this machine goes out inside the package (scripts/release/neutral-tree.py; Jim, 2026-12-21)
python3 -I "$REPO/scripts/release/neutral-tree.py" "$STAGE"
dpkg-deb --root-owner-group --build "$STAGE" "$OUT/euoffice_${VER}_amd64.deb"
echo "built: $OUT/euoffice_${VER}_amd64.deb"
