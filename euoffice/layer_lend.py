"""euoffice: a document's tab in another family app's window, and back (docs/SHARED_TABS.md §33). Desktop only.

The document's view moves into a window of its own without a frame, as Collabora moves a tab dragged out, with its
undo, caret and unsaved typing; eushell lays that window over the place the other app gives it. eushell listens only to
the family's own programs, so it is this program that asks it. Which app may have which tab, and for how long, is the
door's to say (desktop/layer/euoffice-family.py, TabLender's rules); the two speak over the session bus and the door's
socket."""

EDITS = {}

EDITS["qt/DBusService.hpp"] = [
    ("a tab lent to another family app (layer_lend.py)",
     "    void activate();\n};\n",
     "    void activate();\n\n"
     "    // euoffice: for the family door. A tab's name is the same wherever its view stands.\n"
     "    QString euTabs();\n"
     "    QString euLend(const QString& tab, const QString& lease); // \"glued\", or empty: not laid\n"
     "    bool euHome(const QString& tab);\n"
     "    bool euClose(const QString& tab);\n"
     "    bool euShow(const QString& tab);\n\n"
     "public:\n"
     "    static void euChanged();\n"
     "    static QString euNameOf(class WebView* view);\n"
     "    static QStringList euHosts();\n"
     "    static void euMove(const QString& tab, const QString& host);\n"
     "    // let go outside every strip: [stay] runs when no other family app took it\n"
     "    static void euLetGo(const QString& tab, QObject* context, std::function<void()> stay);\n};\n"),
    ("… its headers", "#include <string>\n", "#include <functional> // euoffice\n#include <string>\n"),
]

EDITS["qt/DBusService.cpp"] = [
    ("… its headers", "#include <QMessageBox>\n",
     "#include <QMessageBox>\n#include <QJsonArray> // euoffice\n#include <QJsonDocument>\n#include <QJsonObject>\n"
     "#include <QPointer>\n#include <QTimer>\n#include <sys/socket.h>\n#include <sys/time.h>\n#include <sys/un.h>\n#include <unistd.h>\n#include <thread>\n"),
    ("a tab lent to another family app (layer_lend.py)",
     "bool DBusService::tryForwardToExistingInstance(",
     r'''// euoffice: a document's tab in another family app's window (docs/SHARED_TABS.md)
namespace
{
QJsonObject euAskShell(const QJsonObject& say)
{
    QDBusMessage m = QDBusMessage::createMethodCall("com.eumeter.eushell", "/com/eumeter/eushell", "com.eumeter.eushell", "Say");
    m.setArguments({ QString::fromUtf8(QJsonDocument(say).toJson(QJsonDocument::Compact)) });
    const QDBusReply<QString> r = QDBusConnection::sessionBus().call(m, QDBus::Block, 1500);
    return r.isValid() ? QJsonDocument::fromJson(r.value().toUtf8()).object() : QJsonObject();
}

// one line to the family door and its answer; never waited for on the window's own thread but by a menu
QJsonObject euAskDoor(const QJsonObject& say, int milliseconds)
{
    const QByteArray dir = qgetenv("XDG_RUNTIME_DIR");
    const QByteArray path = (dir.isEmpty() ? "/run/user/" + QByteArray::number(getuid()) : dir) + "/eu/euoffice.sock";
    sockaddr_un at{};
    at.sun_family = AF_UNIX;
    if (path.size() >= int(sizeof(at.sun_path)))
        return {};
    memcpy(at.sun_path, path.constData(), path.size());
    const int s = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (s < 0)
        return {};
    const timeval wait{ milliseconds / 1000, (milliseconds % 1000) * 1000 };
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &wait, sizeof(wait));
    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, &wait, sizeof(wait));
    QByteArray answer;
    const QByteArray line = QJsonDocument(say).toJson(QJsonDocument::Compact) + "\n";
    if (connect(s, reinterpret_cast<sockaddr*>(&at), sizeof(at)) == 0
        && send(s, line.constData(), line.size(), MSG_NOSIGNAL) == line.size())
    {
        char buf[4096];
        ssize_t n = 0;
        while (!answer.contains('\n') && answer.size() < 65536 && (n = recv(s, buf, sizeof(buf), 0)) > 0)
            answer.append(buf, n);
    }
    ::close(s);
    return QJsonDocument::fromJson(answer.trimmed()).object();
}

struct EuTab
{
    TabbedWindow* window = nullptr;
    WebView* view = nullptr;
    explicit operator bool() const { return view != nullptr; }
    int id() const { return window->manager()->tabIdForWebView(view); }
};

// every tab once; a lent window has one, the document (its start screen gives way to what is opened from it)
QList<EuTab> euAllTabs()
{
    QList<EuTab> all;
    for (TabbedWindow* w : TabbedWindow::allWindows())
    {
        if (!w->manager())
            continue;
        QList<WebView*> views = w->manager()->euViews();
        if (w->euLent() && views.size() > 1)
            views = { views.last() };
        for (WebView* v : views)
            all.append({ w, v });
    }
    return all;
}

EuTab euFind(const QString& name)
{
    for (const EuTab& t : euAllTabs())
        if (DBusService::euNameOf(t.view) == name)
            return t;
    return {};
}

bool euBringHome(const EuTab& t)
{
    if (!t.window->euLent())
        return true;
    TabbedWindow* to = nullptr;
    for (TabbedWindow* w : TabbedWindow::allWindows())
        if (w != t.window && w->isVisible() && !w->euLent())
            to = w; // the last used is the last
    if (!to)
    {
        to = new TabbedWindow(Application::getProfile());
        to->show();
    }
    t.window->hide();
    if (auto view = t.window->manager()->releaseTab(t.id()))
        to->manager()->adoptTab(view.release(), -1);
    surfaceWindow(to);
    return true;
}
} // namespace

QString DBusService::euNameOf(WebView* view)
{
    // what stands in a lent window is the lent tab, also when a document took the start screen's place there
    if (auto* w = qobject_cast<TabbedWindow*>(view->mainWindow()))
        if (w->euLent())
            view->setProperty("euName", w->euLentAs());
    QString name = view->property("euName").toString();
    if (name.isEmpty())
    {
        static int last = 0;
        name = QStringLiteral("doc-%1-%2").arg(QCoreApplication::applicationPid()).arg(++last);
        view->setProperty("euName", name);
    }
    return name;
}

QString DBusService::euTabs()
{
    QJsonArray a;
    for (const EuTab& t : euAllTabs())
        a.append(QJsonObject{ { "tab", euNameOf(t.view) },
                              { "title", t.view->isStarterScreen() ? QString() : t.view->documentTitle() },
                              { "path", t.view->isStarterScreen() ? QString() : t.view->documentPath() },
                              { "lent", t.window->euLent() } });
    return QString::fromUtf8(QJsonDocument(a).toJson(QJsonDocument::Compact));
}

QString DBusService::euLend(const QString& tab, const QString& lease)
{
    const EuTab t = euFind(tab);
    if (!t || t.window->euLent() || !euAskShell({ { "op", "hello" } }).value("ok").toBool())
        return {};
    // eushell finds a Wayland window by its whole title: one no other window has, and that stays
    const QString title = (t.view->isStarterScreen() ? QStringLiteral("euoffice") : t.view->documentTitle()) + " · " + tab;
    TabbedWindow* lent = new TabbedWindow(Application::getProfile());
    lent->euLendAs(tab, title);
    if (!euAskShell({ { "op", "lend" }, { "key", lease }, { "title", title }, { "unseen", true } }).value("ok").toBool())
    {
        lent->deleteLater();
        return {};
    }
    lent->show();
    if (auto view = t.window->manager()->releaseTab(t.id()))
        lent->manager()->adoptTab(view.release(), -1);
    return QStringLiteral("glued");
}

bool DBusService::euHome(const QString& tab)
{
    const EuTab t = euFind(tab);
    return t && euBringHome(t);
}

bool DBusService::euClose(const QString& tab)
{
    EuTab t = euFind(tab);
    if (!t)
        return false;
    // unsaved: it asks in a window of euoffice's own, where the question can be seen
    if (t.view->isDocumentModified())
    {
        euBringHome(t);
        if ((t = euFind(tab)))
            t.window->manager()->closeTab(t.id());
        return true;
    }
    if (t.window->euLent())
        t.window->hide();
    t.window->manager()->closeTab(t.id());
    // still there after a while: it has something to say after all
    QTimer::singleShot(4000, this, [tab]() {
        if (const EuTab left = euFind(tab); left && left.window->euLent() && !left.window->isVisible())
            euBringHome(left);
    });
    return true;
}

bool DBusService::euShow(const QString& tab)
{
    const EuTab t = euFind(tab);
    if (t)
        t.view->activateWindow();
    return bool(t);
}

void DBusService::euChanged()
{
    // the door is told only while a tab is lent, and once after
    static bool told = false;
    static QTimer* soon = nullptr;
    if (!soon)
    {
        soon = new QTimer(qApp);
        soon->setSingleShot(true);
        soon->setInterval(150);
        QObject::connect(soon, &QTimer::timeout, qApp, []() {
            bool lent = false;
            for (TabbedWindow* w : TabbedWindow::allWindows())
                lent = lent || w->euLent();
            if (!lent && !told)
                return;
            told = lent;
            std::thread([]() { euAskDoor({ { "op", "eu-changed" } }, 3000); }).detach();
        });
    }
    soon->start();
}

QStringList DBusService::euHosts()
{
    QStringList out;
    for (const QJsonValue& v : euAskDoor({ { "op", "eu-hosts" } }, 700).value("hosts").toArray())
        out << v.toString();
    return out;
}

void DBusService::euMove(const QString& tab, const QString& host)
{
    std::thread([tab, host]() { euAskDoor({ { "op", "eu-move" }, { "tab", tab }, { "host", host } }, 12000); }).detach();
}

void DBusService::euLetGo(const QString& tab, QObject* context, std::function<void()> stay)
{
    const QString app = euAskShell({ { "op", "under" } }).value("app").toString();
    if (app.isEmpty() || app == QLatin1String("euoffice"))
    {
        stay();
        return;
    }
    QPointer<QObject> there(context);
    std::thread([tab, app, there, stay]() {
        const bool taken = euAskDoor({ { "op", "eu-move" }, { "tab", tab }, { "host", app } }, 12000).value("ok").toBool();
        if (!taken)
            QMetaObject::invokeMethod(qApp, [there, stay]() { if (there) stay(); }, Qt::QueuedConnection);
    }).detach();
}

bool DBusService::tryForwardToExistingInstance('''),
]

EDITS["qt/TabbedWindow.hpp"] = [
    ("a window that is a lent tab (layer_lend.py)", "    void euEdges();\n",
     "    void euEdges();\n"
     "    // its one document is shown in another family app's window: no frame, no strip, a title that stays\n"
     "    void euLendAs(const QString& tab, const QString& title);\n"
     "    bool euLent() const { return !_euLentAs.isEmpty(); }\n"
     "    QString euLentAs() const { return _euLentAs; }\n"),
    ("…", "    static QList<TabbedWindow*> s_windows;\n", "    static QList<TabbedWindow*> s_windows;\n    QString _euLentAs; // euoffice\n"),
]
EDITS["qt/TabbedWindow.cpp"] = [
    ("a window that is a lent tab (layer_lend.py)", "void TabbedWindow::euEdges()\n{\n",
     "void TabbedWindow::euLendAs(const QString& tab, const QString& title)\n{\n"
     "    _euLentAs = tab;\n"
     "    setWindowFlag(Qt::FramelessWindowHint);\n"
     "    setWindowState(Qt::WindowNoState);\n"
     "    setMinimumSize(1, 1);\n"
     "    euEdges();\n"
     "    setWindowTitle(title);\n"
     "    connect(this, &QWidget::windowTitleChanged, this, [this, title](const QString& now) {\n"
     "        if (now != title)\n            setWindowTitle(title);\n    });\n}\n\n"
     "void TabbedWindow::euEdges()\n{\n"
     "    if (euLent())\n    {\n        _manager->shellWidget()->hide();\n"
     "        if (centralWidget() && centralWidget()->layout())\n            centralWidget()->layout()->setContentsMargins(0, 0, 0, 0);\n        return;\n    }\n"),
    ("… its place and size are not euoffice's", "    if (isVisible()) // euoffice\n", "    if (isVisible() && !euLent()) // euoffice\n"),
    ("… and nothing else opens in it, but what its start screen opens",
     "        if (s_windows[i]->isVisible())\n            return s_windows[i];\n",
     "        if (s_windows[i]->isVisible() && (!s_windows[i]->euLent() || (s_windows[i]->isActiveWindow() && s_windows[i]->manager()->euStartOnly()))) // euoffice\n"
     "            return s_windows[i];\n"),
    ("… its edges are the host's", "    if (obj == centralWidget() && (e->type() == QEvent::MouseMove",
     "    if (obj == centralWidget() && !euLent() && (e->type() == QEvent::MouseMove"),
]
EDITS["qt/TabManager.hpp"] = [
    ("a lent tab (layer_lend.py)", "    void euCycleTab(int by); // euoffice\n",
     "    void euCycleTab(int by); // euoffice\n"
     "    QList<WebView*> euViews() const;\n"
     "    bool euStartOnly() const;\n"
     "    void euTearOff(int tabId); // a window of its own, asking no other app\n"),
    ("… its headers", "#include <QElapsedTimer>\n", "#include <QElapsedTimer>\n#include <QList> // euoffice\n"),
    ("…", "    bool _euFree = false;", "    bool _euTearOff = false;\n    bool _euFree = false;"),
]
EDITS["qt/TabManager.cpp"] = [
    ("a lent tab (layer_lend.py)", "void TabManager::euCycleTab(int by) // euoffice\n",
     "QList<WebView*> TabManager::euViews() const // euoffice\n{\n    QList<WebView*> all;\n"
     "    for (const Entry& e : _tabs)\n        all.append(e.webView.get());\n    return all;\n}\n\n"
     "bool TabManager::euStartOnly() const\n{\n    return _tabs.size() == 1 && _tabs.front().webView->isStarterScreen();\n}\n\n"
     "void TabManager::euTearOff(int tabId)\n{\n    _euTearOff = true;\n    onSourceDragEnded(tabId, false);\n    _euTearOff = false;\n}\n\n"
     "void TabManager::euCycleTab(int by) // euoffice\n"),
    ("… without a strip of its own", "    _shellView->setVisible(!_window->isFullScreen()); // euoffice",
     "    DBusService::euChanged(); // euoffice\n    _shellView->setVisible(!_window->isFullScreen() && !_window->euLent()); // euoffice"),
    ("… its headers", "#include \"TabManager.hpp\"\n", "#include \"TabManager.hpp\"\n#include \"DBusService.hpp\" // euoffice\n"),
    ("a tab let go over another family app goes there",
     "    // Released away from every strip: detach into a new window at the cursor.\n",
     "    // euoffice: over another family app's window it goes there, if that app takes it\n"
     "    if (!_euTearOff)\n    {\n"
     "        DBusService::euLetGo(DBusService::euNameOf(webViewForTab(tabId)), this, [this, tabId]() { euTearOff(tabId); });\n"
     "        return;\n    }\n"
     "    // Released away from every strip: detach into a new window at the cursor.\n"),
    ("… and the menu's new window is one", "        onSourceDragEnded(tabId, false);\n    });\n\n    QPoint globalPos",
     "        euTearOff(tabId); // euoffice\n    });\n\n"
     "    // euoffice: the family apps open now that take a tab\n"
     "    const QString euName = DBusService::euNameOf(it->webView.get());\n"
     "    for (const QString& host : DBusService::euHosts())\n"
     "        connect(menu.addAction(tr(\"Move to %1\").arg(host)), &QAction::triggered, this, [euName, host]() { DBusService::euMove(euName, host); });\n\n"
     "    QPoint globalPos"),
]
