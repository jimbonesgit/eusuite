#!/usr/bin/env python3
"""Lays euoffice's layer over Collabora Office's Linux desktop app (qt/, Qt6 WebEngine).

    python3 apply.py <Collabora monorepo tree>      (default: ../euoffice-collabora/src)

Same model as android/apply.py (euoffice/CLAUDE.md): the name, vendor and
colours go through upstream's configure switches and the branding folder
(build.sh); this script makes only the named edits those cannot.

What it lays:
  PATCHES TO UPSTREAM FILES (small, named, re-laid each release)
  - its own session-bus name and desktop identity (com.eumeter.euoffice /
    euoffice): with Collabora's name, a second launch would hand its files
    to an installed Collabora Office instead, and the window would take
    Collabora's menu entry and icon. Also the command line's two texts that
    name Collabora Office.
  NOT CHANGED, ON PURPOSE
  - settings, recent documents and the browser profile live under
    ~/.config/euoffice and ~/.local/share/euoffice already: Qt derives them
    from the app name, which configure sets
  - "the Collabora Online server" texts (connecting to a remote server)
    stay: there they are true
  - no telemetry or update check exists in the desktop app; the AI and
    Zotero features reach the network only when the person sets them up
"""
import os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import layer  # noqa: E402

BUS = "com.eumeter.euoffice"


def main(src):
    t = layer.Tree(src)
    if not os.path.isdir(os.path.join(t.src, "qt")):
        sys.exit(f"no Collabora qt app at {t.src}/qt (see euoffice/CLAUDE.md)")
    t.patch("qt/DBusService.cpp", [
        ("own bus name", 'constexpr const char* SERVICE_NAME = "com.collaboraoffice.Office";',
         f'constexpr const char* SERVICE_NAME = "{BUS}"; // euoffice'),
        ("own bus path", 'constexpr const char* OBJECT_PATH = "/com/collaboraoffice/Office";',
         'constexpr const char* OBJECT_PATH = "/com/eumeter/euoffice"; // euoffice'),
    ])
    t.patch("qt/DBusService.hpp", [
        ("own bus interface", 'Q_CLASSINFO("D-Bus Interface", "com.collaboraoffice.Office")',
         f'Q_CLASSINFO("D-Bus Interface", "{BUS}") // euoffice'),
    ])
    t.patch("qt/coda-qt.cpp", [
        ("own desktop file", 'QGuiApplication::setDesktopFileName("com.collaboraoffice.Office");',
         'QGuiApplication::setDesktopFileName("euoffice"); // euoffice'),
        ("own icon", 'QApplication::setWindowIcon(QIcon::fromTheme("com.collaboraoffice.Office.startcenter"));',
         'QApplication::setWindowIcon(QIcon::fromTheme("euoffice")); // euoffice'),
        ("command line: what it is", 'argParser.setApplicationDescription("Collabora Office - Desktop Office Suite");',
         'argParser.setApplicationDescription("euoffice - the eu family\'s office (built on Collabora Office)");'),
        ("command line: read-only", '"Open Collabora Office in read-only mode, only for document viewing."',
         '"Open euoffice in read-only mode, only for document viewing."'),
    ])
    print(f"euoffice desktop layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "src")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_DESKTOP_TREE", default)))
