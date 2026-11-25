#!/usr/bin/env bash
# Fetches the Qt that euoffice's desktop app is built with and CARRIES in its
# package, beside the repo: ../euoffice-collabora/qt/<version>/gcc_64.
#
# WHY (2026-11-22): Collabora's Qt app needs Qt 6.6 or newer (it uses
# QWebEngineUrlScheme::FetchApiAllowed) and Ubuntu 24.04 has 6.4.2. Collabora's
# own package for this machine is a Flatpak that brings Qt 6.11 with it; we
# bring the same line inside the .deb, so euoffice installs like the rest of
# the family. build.sh uses the system's Qt instead as soon as it is new
# enough (a later Ubuntu), and then this is not needed at all.
#
# The Qt Company's own open-source binaries (LGPL), from download.qt.io, by
# aqtinstall, which checks each archive against the server's checksums.
# A newer patch release = change QT_VERSION here and rebuild (minutes: the
# engine is not rebuilt). These binaries have NO H.264/AAC (config_qtwebengine.summary:
# "Proprietary Codecs ... no"; checked headless 2026-11-23: an MP4 fails, WebM plays), so a
# slideshow's MP4 videos never play with them: docs/EUOFFICE.md §17.8. Keep it on the line upstream's Flatpak names
# (qt/flatpak/com.collaboraoffice.Office.json: runtime-version).
set -euo pipefail
QT_VERSION="${EUOFFICE_QT_VERSION:-6.11.3}"
AQT_VERSION=3.3.0
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
ROOT="${EUOFFICE_COLLABORA:-$(cd "$REPO/.." && pwd)/euoffice-collabora}"
DEST="$ROOT/qt"
if [ "${1:-}" = --where ]; then echo "$DEST/$QT_VERSION/gcc_64"; exit 0; fi
if [ -x "$DEST/$QT_VERSION/gcc_64/libexec/QtWebEngineProcess" ]; then
  echo "Qt $QT_VERSION is already at $DEST/$QT_VERSION/gcc_64"; exit 0
fi
mkdir -p "$DEST"
[ -x "$DEST/.aqt/bin/aqt" ] || { python3 -m venv "$DEST/.aqt"; "$DEST/.aqt/bin/pip" -q install "aqtinstall==$AQT_VERSION"; }
"$DEST/.aqt/bin/aqt" install-qt linux desktop "$QT_VERSION" linux_gcc_64 \
  -m qtwebengine qtwebchannel qtwebsockets qtpositioning -O "$DEST"
[ -x "$DEST/$QT_VERSION/gcc_64/libexec/QtWebEngineProcess" ] || { echo "Qt $QT_VERSION fetched, but without WebEngine" >&2; exit 1; }
echo "Qt $QT_VERSION is at $DEST/$QT_VERSION/gcc_64"
