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
        # Jim 2026-11-24: "documents/slideshows still open in a new window from the start window …
        # prefer tabs": the start screen is a tab of the window its documents open in.
        ("the start screen is a tab",
         '        WebView* starterView = new WebView(Application::getProfile());\n        StandaloneWindow::wrap(starterView);\n        starterView->load(Poco::URI(), false, true);\n',
         '        // euoffice: a tab, which a document opened from it takes the place of\n        TabbedWindow::getOrCreate(Application::getProfile())->manager()->addStarterTab();\n'),
        ("… its headers", '#include <qt/StandaloneWindow.hpp>\n',
         '#include <qt/StandaloneWindow.hpp>\n#include <qt/TabManager.hpp>\n#include <qt/TabbedWindow.hpp>\n'),
        # X11 (Jim 2026-11-23: "still like collabora", "can't open both"): a window's WM_CLASS is
        # (instance, class) = (the program file's name, the app name) = ("coda-qt", "euoffice"), and
        # an installed Collabora Office says StartupWMClass=coda-qt. The desktop matches the instance
        # FIRST, so euoffice's window was filed under Collabora's menu entry: its icon and name in
        # the dock, and Collabora's dock icon raised euoffice instead of starting Collabora. Qt takes
        # the instance name from RESOURCE_NAME; it is set for this program only, and taken away
        # again once the first window exists (Qt keeps the answer), so programs euoffice starts
        # (a browser for a link) never inherit it. Wayland uses the desktop file name below.
        ("own X11 instance name", '    QApplication app(argc, argv);\n',
         '    qputenv("RESOURCE_NAME", "euoffice"); // euoffice: WM_CLASS instance, not Collabora\'s "coda-qt"\n'
         '    QApplication app(argc, argv);\n'),
        ("own X11 instance name: not handed to other programs", '    auto const ret = app.exec();\n',
         '    qunsetenv("RESOURCE_NAME"); // euoffice: the first window is up, Qt has read it\n'
         '    auto const ret = app.exec();\n'),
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
    # document from the start screen is a .docx / .xlsx / .pptx.
    # The blanks themselves are euoffice's (2026-11-23): Word's and Excel's page from upstream's own
    # blank Office files, and a plain deck of ours whose new slides have a title and a large
    # bulleted box (euoffice/templates/blank_office.py), laid beside the ODF ones the desktop uses.
    layer.lay_blank_office(t, {"docx": "browser/templates/TextDocument.docx", "xlsx": "browser/templates/Spreadsheet.xlsx",
                               "pptx": "browser/templates/Presentation.pptx",
                               "docx-letter": "browser/templates/TextDocument-Letter.docx",
                               "xlsx-letter": "browser/templates/Spreadsheet-Letter.xlsx"})
    # The editor's build copies browser/templates into its dist only when templates.js changes, so a
    # changed blank never reached a rebuilt package (found 2026-11-23: dist still held the old ones).
    # The copy now also follows the blanks themselves.
    t.patch("browser/Makefile.am", [
        ("the blanks: copied again when one changes",
         "$(TEMPLATE_MANIFEST): $(srcdir)/templates/templates.js\n",
         "$(TEMPLATE_MANIFEST): $(srcdir)/templates/templates.js \\\n"
         "\t$(srcdir)/templates/TextDocument.docx $(srcdir)/templates/Spreadsheet.xlsx $(srcdir)/templates/Presentation.pptx \\\n"
         "\t$(srcdir)/templates/TextDocument-Letter.docx $(srcdir)/templates/Spreadsheet-Letter.xlsx # euoffice\n"),
    ])
    # Dark by default (Jim 2026-11-23: "always always dark is prioritized … users get freedom for
    # light but defaults for everything always is in the dark mode style"). Upstream: the person's
    # saved choice (View › Dark Mode, kept in preferences.json), else the system's light/dark. Now:
    # the saved choice, else dark; light stays one click away and is remembered.
    t.patch("qt/TabManager.cpp", [
        ("dark by default: the tab strip",
         "Desktop::getDarkMode().value_or(portalPrefersDark().value_or(false))",
         "Desktop::getDarkMode().value_or(true) /* euoffice: dark unless light was chosen */"),
        # Jim 2026-11-24: "tabs and the top bar … could be combined"
        ("one bar: the strip is always there, as the title bar", "    _shellView->setVisible(_tabs.size() > 1);\n",
         "    _shellView->setVisible(TabbedWindow::euOneBar() ? !_window->isFullScreen() : _tabs.size() > 1); // euoffice\n"),
        ("one bar: told to the strip's page", '                               currentTheme() == QStringLiteral("dark") ? "true" : "false");\n    // The tabs run',
         '                               currentTheme() == QStringLiteral("dark") ? "true" : "false");\n'
         '    if (TabbedWindow::euOneBar()) // euoffice\n        stripUrl.addQueryParameter("titleBar", "true");\n    // The tabs run'),
        ("one bar: its free part moves the window, twice fills the screen",
         "    else if (obj == _stripProxy && ev->type() == QEvent::FocusIn)\n",
         "    else if (obj == _stripProxy && TabbedWindow::euOneBar() && _euFree // euoffice\n"
         "             && (ev->type() == QEvent::MouseButtonPress || ev->type() == QEvent::MouseButtonDblClick\n"
         "                 || ev->type() == QEvent::MouseButtonRelease))\n    {\n"
         "        const auto* mouse = static_cast<QMouseEvent*>(ev);\n"
         "        if (ev->type() == QEvent::MouseButtonDblClick && mouse->button() == Qt::LeftButton)\n            euWindow(QStringLiteral(\"max\"));\n"
         "        else if (ev->type() == QEvent::MouseButtonPress && mouse->button() == Qt::LeftButton && _window->windowHandle())\n"
         "            _window->windowHandle()->startSystemMove();\n"
         "        else if (ev->type() == QEvent::MouseButtonPress && mouse->button() == Qt::RightButton)\n        {\n"
         "            QMenu menu(_shellView);\n            menu.setStyleSheet(euMenuStyle());\n"
         "            menu.addAction(tr(\"Minimise\"), this, [this]() { euWindow(QStringLiteral(\"min\")); });\n"
         "            menu.addAction(_window->isMaximized() ? tr(\"Restore\") : tr(\"Maximise\"), this, [this]() { euWindow(QStringLiteral(\"max\")); });\n"
         "            menu.addAction(tr(\"New tab\"), this, [this]() { addStarterTab(); });\n"
         "            menu.addSeparator();\n"
         "            menu.addAction(tr(\"Close window\"), this, [this]() { euWindow(QStringLiteral(\"close\")); });\n"
         "            menu.exec(mouse->globalPosition().toPoint());\n        }\n        return true;\n    }\n"
         "    else if (obj == _stripProxy && ev->type() == QEvent::FocusIn)\n"),
        ("the strip's menus in the app's own colours", "    hideHoverCard();\n    QMenu menu(_shellView);\n",
         "    hideHoverCard();\n    QMenu menu(_shellView);\n    menu.setStyleSheet(euMenuStyle()); // euoffice\n"),
        ("… them", "// A release can outrun the strip's acceptance",
         "QString euMenuStyle() // euoffice\n{\n    return currentTheme() == QStringLiteral(\"dark\")\n"
         "        ? QStringLiteral(\"QMenu{background:#241f18;color:#f2ebe0;border:1px solid #4a4032;padding:4px;}\"\n"
         "                         \"QMenu::item{padding:6px 22px;border-radius:6px;}QMenu::item:selected{background:#3a3125;color:#e5a23a;}\"\n"
         "                         \"QMenu::separator{height:1px;background:#4a4032;margin:4px 8px;}\")\n        : QString();\n}\n\n"
         "// A release can outrun the strip's acceptance"),
        ("one bar: the window's buttons", "void TabManager::emitInitialState()\n",
         "void TabManager::euWindow(const QString& what) // euoffice\n{\n"
         "    if (what == QLatin1String(\"free\") || what == QLatin1String(\"taken\"))\n        _euFree = what == QLatin1String(\"free\");\n"
         "    else if (what == QLatin1String(\"min\"))\n        _window->showMinimized();\n"
         "    else if (what == QLatin1String(\"max\"))\n        _window->isMaximized() ? _window->showNormal() : _window->showMaximized();\n"
         "    else if (what == QLatin1String(\"close\"))\n        QTimer::singleShot(0, _window, &QWidget::close);\n}\n\n"
         "void TabManager::emitInitialState()\n"),
        ("one bar: its headers", "#include <QMenu>\n", "#include <QMenu>\n#include <QMouseEvent>\n#include <QWindow>\n"),
        # Jim 2026-11-24: "opens document from start screen but doesnt close start screen"
        ("the start screen goes at once: it holds nothing to ask its page about",
         "    if (!wv->isReadyToClose() && !wv->isViewDiscarded())\n    {\n        // The tab was closed",
         "    if (!wv->isStarterScreen() && !wv->isReadyToClose() && !wv->isViewDiscarded()) // euoffice\n    {\n        // The tab was closed"),
        # Jim 2026-11-24: "make sure can navigate between tabs"
        ("Ctrl+Tab goes round the tabs", "void TabManager::requestCloseAll()\n{\n",
         "void TabManager::euCycleTab(int by) // euoffice\n{\n    const int count = tabCount();\n    if (count < 2)\n        return;\n"
         "    int at = 0;\n    for (int i = 0; i < count; ++i)\n        if (_tabs[i].id == _activeTabId)\n            at = i;\n"
         "    activateTab(_tabs[((at + by) % count + count) % count].id);\n}\n\nvoid TabManager::requestCloseAll()\n{\n"),
    ])
    t.patch("qt/TabManager.hpp", [
        ("Ctrl+Tab goes round the tabs", "    void activateTab(int tabId);\n", "    void activateTab(int tabId);\n    void euCycleTab(int by); // euoffice\n"),
        ("one bar (TabManager.cpp)", "    void showTabContextMenu(int tabId, int x, int y);\n",
         "    void euWindow(const QString& what); // euoffice\n    void showTabContextMenu(int tabId, int x, int y);\n"),
        ("one bar (TabManager.cpp)", "    int _hoverCardTabId = -1;\n", "    int _hoverCardTabId = -1;\n    bool _euFree = false; // euoffice: the pointer is on the strip's free part\n"),
    ])
    t.patch("qt/WebView.cpp", [
        ("dark by default: documents and the start screen",
         "Desktop::getDarkMode().value_or(portalPrefersDark().value_or(false))",
         "Desktop::getDarkMode().value_or(true) /* euoffice: dark unless light was chosen */"),
        ("dark by default: a document from a server",
         "    if (portalPrefersDark())\n        q.addQueryItem(\"darkTheme\", \"true\");\n",
         "    if (Desktop::getDarkMode().value_or(true)) // euoffice: dark unless light was chosen\n"
         "        q.addQueryItem(\"darkTheme\", \"true\");\n"),
        # The paper of a new document (2026-11-23): what the engine itself would take, the locale's
        # LC_PAPER (glibc gives its width in mm, as i18nutil's PaperInfo reads it): Letter where it is
        # 216 mm wide, else A4. The blanks are A4; their Letter twins lie beside them.
        ("paper by locale: the header", "#include <algorithm>\n#include <cctype>\n",
         "#include <algorithm>\n#include <cctype>\n#include <langinfo.h> // euoffice: the paper of new documents\n#include <locale.h>\n"),
        ("paper by locale: the test",
         "/// Resolve the template to copy.",
         "/// euoffice: whether the person's locale prints on US Letter (LC_PAPER), as the engine decides\n"
         "bool euofficeLetterPaper()\n"
         "{\n"
         "    locale_t loc = newlocale(LC_PAPER_MASK, \"\", static_cast<locale_t>(0));\n"
         "    if (loc == static_cast<locale_t>(0))\n"
         "        return false;\n"
         "    union { char* string; int word; } width;\n"
         "    width.string = nl_langinfo_l(_NL_PAPER_WIDTH, loc);\n"
         "    freelocale(loc);\n"
         "    return width.word == 216;\n"
         "}\n\n"
         "/// Resolve the template to copy."),
        ("paper by locale: the Letter twin",
         "        Poco::Path defaultPath(getBrowserDistDir());\n        defaultPath.append(\"templates\");\n",
         "        // euoffice: Letter paper where the locale uses it (the blanks are A4)\n"
         "        if (euofficeLetterPaper() && (templateType == \"writer\" || templateType == \"calc\"))\n"
         "            templateFileName = templateType == \"calc\" ? \"Spreadsheet-Letter.xlsx\" : \"TextDocument-Letter.docx\";\n"
         "        Poco::Path defaultPath(getBrowserDistDir());\n        defaultPath.append(\"templates\");\n"),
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

    # Microsoft formats first, when saving too (Jim 2026-11-23: "still preferring like odf"). The
    # desktop's Save As window proposed "<name>.odt" with the ODF type chosen, whatever the document
    # was: upstream's list starts with ODF and its first entry is the proposal. Here the lists start
    # with Word / Excel / PowerPoint (lines moved, none dropped), and the document's OWN format is
    # proposed first when it is in the list: an .odt is still offered as .odt, a .docx as .docx.
    q = '            {QStringLiteral("saveas-%s"), QStringLiteral("%s"), QObject::tr("%s")}'
    t.patch("qt/DocumentOperations.cpp", [
        layer._reordered("save as window: Word first",
                         [q % ("odt", "odt", "ODF text document (.odt)"), q % ("rtf", "rtf", "Rich Text (.rtf)"),
                          q % ("docx", "docx", "Word Document (.docx)"), q % ("doc", "doc", "Word 2003 Document (.doc)")],
                         (2, 3, 0, 1), ",\n"),
        layer._reordered("save as window: Excel first",
                         [q % ("ods", "ods", "ODF spreadsheet (.ods)"), q % ("xlsx", "xlsx", "Excel Spreadsheet (.xlsx)"),
                          q % ("xls", "xls", "Excel 2003 Spreadsheet (.xls)")], (1, 2, 0), ",\n"),
        layer._reordered("save as window: PowerPoint first",
                         [q % ("odp", "odp", "ODF presentation (.odp)"), q % ("pptx", "pptx", "PowerPoint Presentation (.pptx)"),
                          q % ("ppt", "ppt", "PowerPoint 2003 Presentation (.ppt)")], (1, 2, 0), ",\n"),
    ])
    # Jim 2026-11-24: "make sure it always opens how it last was". The first window takes the size,
    # place and state (maximised, full screen) the last one closed with. Under Wayland the
    # compositor places windows itself: there the place cannot be set by any program.
    t.patch("qt/TabbedWindow.cpp", [
        ("the window as it last was", '    resize(defaultWindowSize());\n    centerOnWorkArea(this);\n',
         '    resize(defaultWindowSize());\n    centerOnWorkArea(this);\n'
         '    if (s_windows.isEmpty()) // euoffice\n    {\n        QSettings last(euWindowFile(), QSettings::IniFormat);\n'
         '        const QRect was = last.value("geometry").toRect();\n'
         '        bool seen = false;\n        for (QScreen* screen : QGuiApplication::screens())\n'
         '            seen = seen || screen->availableGeometry().intersects(was.adjusted(40, 40, -40, -40));\n'
         '        if (was.width() >= 400 && was.height() >= 300)\n        {\n            resize(was.size());\n            if (seen)\n                move(was.topLeft());\n        }\n'
         '        if (last.value("fullscreen").toBool())\n            setWindowState(windowState() | Qt::WindowFullScreen);\n'
         '        else if (last.value("maximized").toBool())\n            setWindowState(windowState() | Qt::WindowMaximized);\n    }\n'),
        ("Ctrl+Tab and Ctrl+Shift+Tab go round the tabs", '    installQuitShortcut(this);\n\n    s_windows.append(this);\n',
         '    installQuitShortcut(this);\n    for (const auto& [keys, by] : std::initializer_list<std::pair<QKeySequence, int>>{\n'
         '             { QKeySequence(Qt::CTRL | Qt::Key_Tab), 1 }, { QKeySequence(Qt::CTRL | Qt::SHIFT | Qt::Key_Backtab), -1 },\n'
         '             { QKeySequence(Qt::CTRL | Qt::SHIFT | Qt::Key_Tab), -1 } }) // euoffice\n    {\n'
         '        auto* shortcut = new QShortcut(keys, this);\n        const int step = by;\n'
         '        connect(shortcut, &QShortcut::activated, this, [this, step]() { if (_manager) _manager->euCycleTab(step); });\n    }\n\n    s_windows.append(this);\n'),
        ("… remembered", 'void TabbedWindow::closeEvent(QCloseEvent* event)\n{\n',
         'void TabbedWindow::closeEvent(QCloseEvent* event)\n{\n    if (isVisible()) // euoffice\n    {\n        QSettings last(euWindowFile(), QSettings::IniFormat);\n'
         '        const bool plain = !isMaximized() && !isFullScreen();\n'
         '        const QRect now = plain ? QRect(pos(), size()) : normalGeometry();\n'
         '        if (now.width() >= 400)\n            last.setValue("geometry", now);\n'
         '        last.setValue("maximized", isMaximized());\n        last.setValue("fullscreen", isFullScreen());\n    }\n'),
        ("… where", 'QList<TabbedWindow*> TabbedWindow::s_windows;\n',
         'QList<TabbedWindow*> TabbedWindow::s_windows;\n\nstatic QString euWindowFile() // euoffice\n{\n'
         '    return QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation) + "/euoffice/window.ini";\n}\n'),
        ("one bar: the tabs stand in the title bar, the window's edges resize it", '    setCentralWidget(central);\n',
         '    setCentralWidget(central);\n'
         '    if (euOneBar()) // euoffice\n    {\n        setWindowFlag(Qt::FramelessWindowHint);\n'
         '        central->setMouseTracking(true);\n        central->installEventFilter(this);\n'
         '        central->setAutoFillBackground(true);\n        QPalette ground = central->palette();\n'
         '        ground.setColor(QPalette::Window, QColor(0x2a, 0x24, 0x1c));\n        central->setPalette(ground);\n        euEdges();\n    }\n'),
        ("… how", 'TabbedWindow::~TabbedWindow()\n',
         '// euoffice: the thin edge that resizes a window without a frame; none when it fills the screen\n'
         'constexpr int kEuEdge = 4;\n'
         'bool TabbedWindow::euOneBar()\n{\n    static const bool one = !qEnvironmentVariableIsSet("EUOFFICE_SYSTEM_TITLEBAR")\n'
         '        && !QSettings(euWindowFile(), QSettings::IniFormat).value("systemTitleBar").toBool();\n    return one;\n}\n\n'
         'void TabbedWindow::euEdges()\n{\n    if (!euOneBar() || !centralWidget() || !centralWidget()->layout())\n        return;\n'
         '    const int edge = isMaximized() || isFullScreen() ? 0 : kEuEdge;\n'
         '    centralWidget()->layout()->setContentsMargins(edge, edge, edge, edge);\n'
         '    if (_manager)\n        _manager->shellWidget()->setVisible(!isFullScreen());\n}\n\n'
         'bool TabbedWindow::eventFilter(QObject* obj, QEvent* e)\n{\n'
         '    if (obj == centralWidget() && (e->type() == QEvent::MouseMove || e->type() == QEvent::MouseButtonPress))\n    {\n'
         '        const auto* mouse = static_cast<QMouseEvent*>(e);\n        const QPoint at = mouse->position().toPoint();\n'
         '        const QRect all = centralWidget()->rect();\n        const int corner = 16;\n        Qt::Edges edges;\n'
         '        const bool side = at.x() < kEuEdge || at.x() >= all.width() - kEuEdge;\n'
         '        const bool flat = at.y() < kEuEdge || at.y() >= all.height() - kEuEdge;\n'
         '        if (side || flat)\n        {\n'
         '            if (at.x() < (flat ? corner : kEuEdge))\n                edges |= Qt::LeftEdge;\n'
         '            if (at.x() >= all.width() - (flat ? corner : kEuEdge))\n                edges |= Qt::RightEdge;\n'
         '            if (at.y() < (side ? corner : kEuEdge))\n                edges |= Qt::TopEdge;\n'
         '            if (at.y() >= all.height() - (side ? corner : kEuEdge))\n                edges |= Qt::BottomEdge;\n        }\n'
         '        if (e->type() == QEvent::MouseMove)\n        {\n'
         '            const bool l = edges & Qt::LeftEdge, r = edges & Qt::RightEdge, o = edges & Qt::TopEdge, u = edges & Qt::BottomEdge;\n'
         '            centralWidget()->setCursor((l && o) || (r && u)   ? Qt::SizeFDiagCursor\n'
         '                                       : (r && o) || (l && u) ? Qt::SizeBDiagCursor\n'
         '                                       : l || r               ? Qt::SizeHorCursor\n'
         '                                       : o || u               ? Qt::SizeVerCursor\n'
         '                                                              : Qt::ArrowCursor);\n        }\n'
         '        else if (edges && mouse->button() == Qt::LeftButton && windowHandle())\n            return windowHandle()->startSystemResize(edges);\n    }\n'
         '    return QMainWindow::eventFilter(obj, e);\n}\n\n'
         'TabbedWindow::~TabbedWindow()\n'),
        ("… as the window's state changes", '    if (e->type() == QEvent::ActivationChange && _manager)\n',
         '    if (e->type() == QEvent::WindowStateChange) // euoffice\n        euEdges();\n    if (e->type() == QEvent::ActivationChange && _manager)\n'),
        ("… its headers", '#include <QEvent>\n', '#include <QEvent>\n#include <QMouseEvent>\n#include <QPalette>\n#include <QWindow>\n#include <QGuiApplication>\n#include <QKeySequence>\n#include <QScreen>\n#include <QSettings>\n#include <QShortcut>\n#include <QStandardPaths>\n'),
    ])
    t.patch("qt/TabbedWindow.hpp", [
        ("one bar (TabbedWindow.cpp)", '    bool event(QEvent* e) override;\n',
         '    bool event(QEvent* e) override;\n    bool eventFilter(QObject* obj, QEvent* e) override; // euoffice\n\n'
         'public:\n    static bool euOneBar();\n    void euEdges();\n'),
    ])
    t.patch("qt/TabShellBridge.hpp", [
        ("the window's buttons in the strip", '    void debug(const QString& message);\n',
         '    void debug(const QString& message);\n    void euWindow(const QString& what); // euoffice\n'),
    ])
    t.patch("qt/TabShellBridge.cpp", [
        ("the window's buttons in the strip", 'void TabShellBridge::debug(const QString& message)\n',
         'void TabShellBridge::euWindow(const QString& what) { _manager->euWindow(what); } // euoffice\n\n'
         'void TabShellBridge::debug(const QString& message)\n'),
    ])
    t.patch("browser/src/qtapp/tabstrip.js", [
        ("the window's buttons", "\t\tstrip.appendChild(add);\n",
         "\t\tstrip.appendChild(add);\n\n\t\t// euoffice: one bar, the window's own buttons at its end\n"
         "\t\tif (!document.documentElement.hasAttribute('data-title-bar')) return;\n"
         "\t\tconst win = el('div');\n\t\twin.className = 'eu-win';\n"
         "\t\t[\n\t\t\t['min', 'Minimise', 'M4 11h8'],\n\t\t\t['max', 'Maximise', 'M4.5 4.5h7v7h-7z'],\n\t\t\t['close', 'Close', 'M4.5 4.5l7 7M11.5 4.5l-7 7'],\n\t\t].forEach(([what, title, path]) => {\n"
         "\t\t\tconst b = el('div');\n\t\t\tb.className = 'eu-win-' + what;\n\t\t\tb.title = title;\n\t\t\tb.setAttribute('role', 'button');\n"
         "\t\t\tconst svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');\n"
         "\t\t\tsvg.setAttribute('viewBox', '0 0 16 16');\n\t\t\tconst p = document.createElementNS('http://www.w3.org/2000/svg', 'path');\n"
         "\t\t\tp.setAttribute('d', path);\n\t\t\tsvg.appendChild(p);\n\t\t\tb.appendChild(svg);\n"
         "\t\t\tb.addEventListener('click', () => {\n\t\t\t\tif (bridge) bridge.euWindow(what);\n\t\t\t});\n\t\t\twin.appendChild(b);\n\t\t});\n"
         "\t\tstrip.appendChild(win);\n"),
        ("the free part of the bar moves the window (Qt is told when the pointer is there)",
         "\tinstallStripDropTarget(document.getElementById('strip'));\n",
         "\tinstallStripDropTarget(document.getElementById('strip'));\n\n\t// euoffice\n\tlet euFree = null;\n"
         "\tfunction euTell(ev) {\n\t\tconst free = !(\n\t\t\tev.target.closest && ev.target.closest('.tab, #new-tab, .eu-win > *')\n\t\t);\n"
         "\t\tif (free === euFree || !bridge) return;\n\t\teuFree = free;\n\t\tbridge.euWindow(free ? 'free' : 'taken');\n\t}\n"
         "\tdocument.addEventListener('mousemove', euTell);\n\tdocument.addEventListener('mouseover', euTell);\n"),
        ("… a call of ours", "\t\t'debug',\n", "\t\t'debug',\n\t\t'euWindow',\n"),
    ])
    t.patch("qt/Bridge.cpp", [
        # Jim 2026-11-24: "the open tab also should have quick access to common folders"
        ("the Open tab's folders: the places and a folder's files",
         '    else if (message == "uno .uno:Open")\n',
         layer.layer_use.BRIDGE_FOLDERS + layer.layer_use.BRIDGE_RECOVERY + '    else if (message == "uno .uno:Open")\n'),
        ("crash-recovery copies: where they are", "    void closeStarterScreen(QPointer<WebView> starter)\n",
         layer.layer_use.BRIDGE_RECOVERY_HELPERS + "    void closeStarterScreen(QPointer<WebView> starter)\n"),
        ("… gone when the document is closed (saved, or not saved by choice)",
         '        // looping back here.\n        _readyToClose = true;\n',
         '        // looping back here.\n        euRecoveryRemove(euRecoveryId(_document._appDocId)); // euoffice\n        _readyToClose = true;\n'),
        ("a document opened from the start screen's lists takes its place",
         '        coda::openFiles(QStringList() << absolutePath, displayUri);\n\n        LOG_INF("opendoc: opened file: "',
         '        coda::openFiles(QStringList() << absolutePath, displayUri);\n        closeStarterScreen(_owner); // euoffice\n\n        LOG_INF("opendoc: opened file: "'),
        ("… their headers", '#include <QFileDialog>\n',
         '#include <QCoreApplication>\n#include <QDateTime>\n#include <QDir>\n#include <QFile>\n#include <QFileDialog>\n#include <QFileInfo>\n#include <QJsonArray>\n'
         '#include <QJsonDocument>\n#include <QJsonObject>\n#include <QSet>\n#include <QStandardPaths>\n#include <QUrl>\n'),
        ("save as window: the document's own format is proposed first",
         '    const auto formats = getSaveAsFormats(docType);\n',
         '    auto formats = getSaveAsFormats(docType);\n'
         '    // euoffice: the document\'s own format first (an .odt stays an .odt); else the list\'s first\n'
         '    {\n'
         '        const QString own = QFileInfo(QString::fromStdString(_document._fileURL.getPath())).suffix();\n'
         '        for (size_t i = 1; i < formats.size(); ++i)\n'
         '            if (formats[i].extension.compare(own, Qt::CaseInsensitive) == 0)\n'
         '            {\n'
         '                const SaveAsFormat first = formats[i];\n'
         '                formats.erase(formats.begin() + i);\n'
         '                formats.insert(formats.begin(), first);\n'
         '                break;\n'
         '            }\n'
         '    }\n'),
    ])
    layer.lay_office_first(t)
    # Excel's Enter keys in a sheet: Alt+Enter a new line in the cell, Ctrl+Enter fills the selection
    layer.lay_excel_enter(t)
    # the slide panel: cut/copy/paste of slides, dragging many with smooth scrolling (docs/EUOFFICE.md §18)
    layer.lay_slide_panel(t)
    # Office's keys the editor decides: F12 Save As; Ctrl+Shift+N the Normal style in text documents
    layer.lay_office_keys(t)
    # the loading spinner in the family's accent (Jim 2026-11-23: "eu theme not collabora")
    layer.lay_eu_colours(t)
    # Jim's first real talk with the app (2026-11-24): layer_use.py
    layer.layer_use.lay(t)
    layer.layer_use.lay_engine(t)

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
    # PATCH "tab strip colours" (Jim 2026-11-23: "eu theme not collabora"): the window's tab strip
    # is a page of its own that loads upstream's palette but not branding.css, so its grounds and
    # its drop marker stayed Collabora's. It loads branding.css after its own sheets (the same
    # file the editor reads, in the same folder).
    t.patch("browser/html/qtapp-tabstrip.html.m4", [
        ("tab strip: the family's colours (branding.css)",
         '    <link rel="stylesheet" href="qtapp-tabstrip.css" />\n',
         '    <link rel="stylesheet" href="qtapp-tabstrip.css" />\n'
         '    <!-- euoffice: the family\'s colours -->\n'
         '    <link rel="stylesheet" href="branding.css" />\n'),
    ])
    # PATCH "font aliases" (Jim 2026-11-21: the preferred font first, else the closest): Aptos,
    # Segoe UI, Georgia → their closest free twins, only when the named font is not installed.
    layer.lay_font_aliases(t)
    # PATCH "Simple Markup" (Jim 2026-11-21, an engine change): View Changes › Hidden keeps its
    # change bars in the margin, as Word's Simple Markup (docs/EUOFFICE.md §14.1).
    layer.lay_simple_markup(t)
    layer.lay_pptx_fidelity(t)
    print(f"euoffice desktop layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "src")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_DESKTOP_TREE", default)))
