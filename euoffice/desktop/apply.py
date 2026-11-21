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
  - Microsoft formats first: a new document is .docx / .xlsx / .pptx
    (upstream's own blank Office files, laid as desktop templates)
  - "Simple Markup" (layer.lay_simple_markup, the one engine C++ edit):
    View Changes › Hidden keeps its change bars in the margin, on screen
  - "local Zotero": the Zotero plugin starts without a web key when the
    person's own Zotero 7 answers on localhost:23119 (the routing is ours,
    in branding/branding.js), and the page's security policy admits it.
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
    # Microsoft formats first (Jim 2026-11-20: "all microsoft compatibility to start"): a new
    # document from the start screen is a .docx / .xlsx / .pptx. The blank Office files are
    # upstream's own (the phone app's android/templates), laid beside the ODF ones the desktop uses.
    for kind, name in (("docx", "TextDocument"), ("xlsx", "Spreadsheet"), ("pptx", "Presentation")):
        t.copy_upstream(f"android/templates/untitled.{kind}", f"browser/templates/{name}.{kind}")
    t.patch("qt/WebView.cpp", [
        ("new documents: Word template", '"TextDocument.odt"', '"TextDocument.docx"', 2),
        ("new documents: PowerPoint template", 'templateFileName = "Presentation.odp";', 'templateFileName = "Presentation.pptx";'),
        ("new documents: Excel template", 'templateFileName = "Spreadsheet.ods";', 'templateFileName = "Spreadsheet.xlsx";'),
        ("new documents: Word name", 'extension = "odt";', 'extension = "docx";', 2),
        ("new documents: PowerPoint name", 'extension = "odp";', 'extension = "pptx";'),
        ("new documents: Excel name", 'extension = "ods";', 'extension = "xlsx";'),
        # Only the BLANK documents become Office files. A gallery template (Business Letter, CV …,
        # .odt/.odp) or an intro document (.ods/.odp) is copied byte for byte, so its name keeps its
        # own format: an .odt copied as "CV.docx" would be OpenDocument inside a Word name, saved
        # back the same way, and Word could not open it.
        ("new documents: a template keeps its own format",
         '    auto [docNamePrefix, extension] = getDocumentNameInfo(templateType, basename);\n',
         '    auto [docNamePrefix, extension] = getDocumentNameInfo(templateType, basename);\n'
         '    // euoffice: only the blank documents are Office files; a template keeps its own format\n'
         '    if (bUsedRequestedTemplate && !isTemplate(templatePathObj.toString()))\n'
         '        extension = QString::fromStdString(templatePathObj.getExtension());\n'),
    ])

    # Collabora's marks in two texts the desktop shows (euoffice/CLAUDE.md, Trademarks): the first
    # step of the tour that opens by itself the first time a document is edited ("Welcome to
    # Collabora Online"), and Zotero's unlink warning. The name is swapped at run time for the
    # branded one (branding.js), so the text's translations (fr "Bienvenue sur Collabora Online",
    # de "Willkommen bei Collabora Online" …) keep working: the translated text still names it.
    t.patch("browser/src/control/onboarding/OnboardingSteps.ts", [
        ("the tour's welcome names euoffice",
         "\t\t\ttitle: _('Welcome to Collabora Online'),\n",
         "\t\t\t// euoffice: the branded name, translations kept\n"
         "\t\t\ttitle: _('Welcome to Collabora Online').replace(\n"
         "\t\t\t\t'Collabora Online',\n"
         "\t\t\t\t(window as any).brandProductName || 'Collabora Online',\n"
         "\t\t\t),\n"),
    ])
    t.patch("browser/src/control/Control.Zotero.js", [
        ("the unlink warning names euoffice",
         "\t\t\t_('Unlinking citations will prevent Collabora Online from updating citations and bibliography in this document.'),\n",
         "\t\t\t_('Unlinking citations will prevent Collabora Online from updating citations and bibliography in this document.') // euoffice\n"
         "\t\t\t\t.replace('Collabora Online', window.brandProductName || 'Collabora Online'),\n"),
    ])

    # PATCH "local Zotero" (Jim 2026-11-20: "local zotero would be awesome"). The routing itself is
    # layer-only (branding/branding.js); upstream needs only (a) the plugin started when local Zotero
    # answered though no web key is set, and (b) the page allowed to reach Zotero on localhost.
    t.patch("browser/src/app/ServerConnectionService.ts", [
        ("local Zotero: start the plugin without a web key when local Zotero answers",
         "\t\tconst zoteroAPIKey = viewSetting.zoteroAPIKey;\n",
         "\t\t// euoffice: the person's own Zotero (localhost) when it answers; euoffice/branding/branding.js\n"
         "\t\tconst zoteroAPIKey = viewSetting.zoteroAPIKey || (window as any).euofficeZoteroLocalKey?.() || '';\n"),
    ])
    t.patch("browser/html/cool.html.m4", [
        ("local Zotero: the page may reach Zotero 7's local API",
         "connect-src 'self' file: cool: https: wss:;",
         "connect-src 'self' file: cool: https: wss: http://localhost:23119;"),
    ])
    # PATCH "font aliases" (Jim 2026-11-21: the preferred font first, else the closest): Aptos,
    # Segoe UI, Georgia → their closest free twins, only when the named font is not installed.
    layer.lay_font_aliases(t)
    # PATCH "Simple Markup" (Jim 2026-11-21, an engine change): View Changes › Hidden keeps its
    # change bars in the margin, as Word's Simple Markup (docs/EUOFFICE.md §14.1).
    layer.lay_simple_markup(t)
    print(f"euoffice desktop layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "src")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_DESKTOP_TREE", default)))
