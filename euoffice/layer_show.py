"""euoffice pass 13b (Jim 2026-11-30): the show and the presenter's view, tables between decks, PowerPoint's
defaults, animations, the picture's transparent colour (docs/ROUND_2026-11-23.md, pass 13b).

How it is laid (as layer_mouse.py): a file another layer file already patches gets these edits appended to
its one list (`Tree.extra`, merged by desktop/apply.py), so each upstream file still has ONE list of edits,
applied in order from upstream's text; `lay(t)` patches the files no other list touches. Desktop and phone (but for the Qt window's files)."""

EDITS = {}


def edit(rel, *items):
    EDITS.setdefault(rel, []).extend(items)


def lay(t):
    for rel in EDITS:
        if rel not in t.patched:
            t.patch(rel, [])


# ---- A. The show and the presenter's view --------------------------------------------------------------------
# Upstream moved a full-screen window to another screen on Wayland by destroying its platform window and
# showing it again. QtWayland asks the compositor for full screen on an output only when the full-screen state
# changes from the one the compositor last confirmed, so a window already full screen stayed where it was:
# Exchange put the show and the console on one screen, and the second Exchange changed nothing (checked with
# two virtual screens as Jim's, and with a small Qt program: p13/qtswap). Now a full-screen window first
# leaves full screen; once the compositor has answered, it goes full screen on the screen wanted. Nothing is
# destroyed.
edit("qt/WebView.cpp",
     ("pass 13b: a window full screen on the screen wanted (Wayland), its page kept",
      "void showWindowFullScreenOnScreen(QWidget* pWindow, QScreen* pScreen)\n",
      "// euoffice (pass 13b): full screen on the screen wanted, under Wayland (where a program cannot place a\n"
      "// window, only ask for full screen on an output). QtWayland sends set_fullscreen(output) only when the\n"
      "// full-screen state differs from the one the compositor last confirmed: a window already full screen\n"
      "// leaves it first, then, once the compositor has answered, goes full screen on the other screen.\n"
      "void euFullScreenOn(QWidget* pWindow, QScreen* pScreen, bool bAgain = false)\n{\n"
      "    QPointer<QWidget> w(pWindow);\n    QPointer<QScreen> s(pScreen);\n"
      "    auto go = [w, s]()\n    {\n        if (!w || !s)\n            return;\n"
      "        if (QWindow* h = w->windowHandle())\n            h->setScreen(s);\n        else\n            w->setScreen(s);\n"
      "        w->setWindowState(Qt::WindowFullScreen);\n        w->show();\n    };\n"
      "    if (!pWindow->isVisible() || !(pWindow->windowState() & Qt::WindowFullScreen))\n    {\n        go();\n"
      "        // a window made full screen as it is first shown is put where the compositor likes (seen: the\n"
      "        // laptop's screen three times in four, Qt believing it on the one asked for); once it is shown it\n"
      "        // is asked again the way that is followed (below)\n"
      "        if (!bAgain)\n"
      "            QTimer::singleShot(500, pWindow, [w, s]()\n            {\n"
      "                if (w && s)\n                    euFullScreenOn(w, s, true);\n            });\n"
      "        return;\n    }\n"
      "    if (pWindow->screen() == pScreen && !bAgain)\n        return;\n"
      "    pWindow->setWindowState(Qt::WindowNoState);\n"
      "    QTimer::singleShot(350, pWindow, go);\n}\n\n"
      "// euoffice (pass 13b): the show's and the presenter's windows are named by their page\n"
      "void euTitled(WebView* child)\n{\n"
      "    QMainWindow* w = child ? child->mainWindow() : nullptr;\n"
      "    QWebEnginePage* page = w ? child->webEngineView()->page() : nullptr;\n"
      "    if (!page || w->property(\"euTitled\").toBool())\n        return;\n"
      "    w->setProperty(\"euTitled\", true);\n"
      "    auto name = [w](const QString& title)\n    {\n"
      "        if (!title.isEmpty() && !title.startsWith(QLatin1String(\"about:\")))\n            w->setWindowTitle(title);\n    };\n"
      "    name(page->title());\n"
      "    QObject::connect(page, &QWebEnginePage::titleChanged, w, name);\n}\n\n"
      "void showWindowFullScreenOnScreen(QWidget* pWindow, QScreen* pScreen)\n"),
     ("… used where upstream destroyed the window",
      "    if (bWayland && pWindow->screen() != pScreen)\n    {\n        if (QWindow* pHandle = pWindow->windowHandle())\n            pHandle->destroy();\n    }\n",
      "    if (bWayland) // euoffice (pass 13b): never destroyed (the page lost its input and its place)\n    {\n"
      "        euFullScreenOn(pWindow, pScreen);\n        return;\n    }\n"),
     ("… its header", "#include <QWindow>\n", "#include <QWindow>\n#include <QPointer> // euoffice\n"),
     # "Present in Window" (Jim: "why cant we have the presentation in a window to alt tab to like powerpoint")
     ("pass 13b: a show in a window of its own is placed once, beside the editor, and never made full screen",
      "    QMainWindow* presenterFSWindow = _presentationView ? _presentationView->mainWindow() : nullptr;\n"
      "    if (!presenterFSWindow)\n        return;\n\n    QScreen* laptopScreen",
      "    QMainWindow* presenterFSWindow = _presentationView ? _presentationView->mainWindow() : nullptr;\n"
      "    if (!presenterFSWindow)\n        return;\n\n"
      "    if (presenterFSWindow->property(\"euWindowed\").toBool()) // euoffice (pass 13b): Present in Window\n    {\n"
      "        if (!presenterFSWindow->isVisible())\n        {\n"
      "            QWidget* editor = window();\n"
      "            QScreen* screen = editor && editor->screen() ? editor->screen() : QGuiApplication::primaryScreen();\n"
      "            const QRect area = screen->availableGeometry();\n"
      "            QSize size(area.width() * 7 / 10, area.width() * 7 / 10 * 9 / 16);\n"
      "            if (size.height() > area.height() * 8 / 10)\n"
      "                size = QSize(area.height() * 8 / 10 * 16 / 9, area.height() * 8 / 10);\n"
      "            presenterFSWindow->setScreen(screen);\n"
      "            presenterFSWindow->resize(size);\n"
      "            presenterFSWindow->move(area.center() - QPoint(size.width() / 2, size.height() / 2));\n"
      "            presenterFSWindow->show();\n        }\n        return;\n    }\n\n"
      "    QScreen* laptopScreen"),
     ("… and has no screen to swap with",
      "void CODAWebEngineView::exchangeMonitors()\n{\n    QMainWindow* presenterFSWindow = _presentationView ? _presentationView->mainWindow() : nullptr;\n",
      "void CODAWebEngineView::exchangeMonitors()\n{\n    QMainWindow* presenterFSWindow = _presentationView ? _presentationView->mainWindow() : nullptr;\n"
      "    if (presenterFSWindow && presenterFSWindow->property(\"euWindowed\").toBool()) // euoffice\n        return;\n"),
     # The window switcher (Jim: "cant alt tab to it or to zoom or whatever"): a window is made with the app id
     # of the moment; so a window opened by the page is shown once its role is known, and the show and the
     # presenter's view are made as programs of their own (euoffice-show.desktop, euoffice-presenter.desktop):
     # each its own entry in GNOME's Alt+Tab, named for what it is, instead of three "euoffice" windows behind one
     # icon. Anything else the page opens is shown as before (dialogs show themselves; others after 2 s at most).
     ("pass 13b: a window the page opens is shown once its role is known",
      "    StandaloneWindow* childWindow = StandaloneWindow::wrap(child);\n",
      "    // euoffice (pass 13b): shown once its role is known (claimChildWindow)\n"
      "    StandaloneWindow* childWindow = StandaloneWindow::euWrapHidden(child);\n"
      "    QTimer::singleShot(2000, childWindow, [childWindow]()\n    {\n"
      "        if (!childWindow->isVisible() && !childWindow->property(\"codaDialogClaimed\").toBool()\n"
      "            && !childWindow->property(\"euRole\").toBool())\n"
      "            childWindow->show();\n    });\n"),
     ("… the show, in a window or full screen",
      "    if (role == \"coda-presentation\")\n    {\n        if (_presentationView == child)\n            return;\n        _presentationView = child;\n        connectScreenChanges();\n    }\n",
      "    if (role == \"coda-presentation\" || role == \"coda-presentation-window\") // euoffice: a window too\n    {\n"
      "        if (_presentationView == child)\n            return;\n        _presentationView = child;\n"
      "        child->mainWindow()->setProperty(\"euRole\", true); // euoffice\n"
      "        child->mainWindow()->setProperty(\"euWindowed\", role == \"coda-presentation-window\");\n"
      "        euTitled(child);\n"
      "        connectScreenChanges();\n    }\n"),
     ("… the presenter's view",
      "        if (_presenterConsole == child)\n            return;\n        _presenterConsole = child;\n    }\n",
      "        if (_presenterConsole == child)\n            return;\n        _presenterConsole = child;\n"
      "        child->mainWindow()->setProperty(\"euRole\", true); // euoffice\n        euTitled(child);\n    }\n"),
     ("… each made as a program of its own",
      "    arrangePresentationWindows();\n}\n\nvoid CODAWebEngineView::exchangeMonitors()",
      "    // euoffice (pass 13b): the app id they are made with (the window switcher's entry)\n"
      "    const QString euKeep = QGuiApplication::desktopFileName();\n"
      "    QGuiApplication::setDesktopFileName(role == \"coda-console\" ? \"euoffice-presenter\" : \"euoffice-show\");\n"
      "    arrangePresentationWindows();\n"
      "    QGuiApplication::setDesktopFileName(euKeep);\n}\n\nvoid CODAWebEngineView::exchangeMonitors()"),
     )

edit("qt/StandaloneWindow.hpp",
     ("pass 13b: a window made without being shown (WebView.cpp shows it once the page says what it is)",
      "    static StandaloneWindow* wrap(WebView* webView, QWidget* parent = nullptr);\n",
      "    static StandaloneWindow* wrap(WebView* webView, QWidget* parent = nullptr);\n"
      "    // euoffice (pass 13b): not shown yet\n"
      "    static StandaloneWindow* euWrapHidden(WebView* webView) { return new StandaloneWindow(webView, nullptr); }\n"),
     )

edit("browser/src/slideshow/SlideShowPresenter.ts",
     ("pass 13b: Present in Window is a window of its own in the desktop app (it was a frame inside the editor)",
      "\t\tconst consoleDriven = !!this._map.presenterConsole?._active;\n"
      "\t\tconst separateWindowOpen =\n\t\t\t(showSwitchMonitors || consoleDriven) &&\n",
      "\t\tconst consoleDriven = !!this._map.presenterConsole?._active;\n"
      "\t\t// euoffice (pass 13b): a show in a window of its own, beside the others (Alt+Tab), as PowerPoint's\n"
      "\t\tconst euWindowed =\n\t\t\t!showSwitchMonitors &&\n\t\t\t!consoleDriven &&\n\t\t\t!!window.ThisIsTheQtApp &&\n"
      "\t\t\t!this._isWelcomePresentation &&\n\t\t\t!this.isFollowing();\n"
      "\t\tconst separateWindowOpen =\n\t\t\t(showSwitchMonitors || consoleDriven || euWindowed) &&\n"),
     ("… its role, for the shell", "\t\t\t\t'about:blank#coda-presentation',\n",
      "\t\t\t\teuWindowed\n\t\t\t\t\t? 'about:blank#coda-presentation-window'\n\t\t\t\t\t: 'about:blank#coda-presentation', // euoffice\n"),
     ("… and its name (the window's title, in Alt+Tab)",
      "\t\tconst popupTitle =\n\t\t\t_('Windowed Presentation: ') + this._map['wopi'].BaseFileName;\n",
      "\t\tconst popupTitle = this._map['wopi'].BaseFileName + ' – ' + _('Slide Show'); // euoffice\n"),
     )

edit("browser/src/control/Control.NotebookbarImpress.js",
     ("pass 13b: Present in Window says what it now does",
      "\t\t\t\t\t\t'tooltip': _('Plays inside the document window. Starts at slide 1'),\n",
      "\t\t\t\t\t\t'tooltip': window.ThisIsTheQtApp ? _('Plays in a window of its own, beside your other windows (Alt+Tab)') : _('Plays inside the document window. Starts at slide 1'), // euoffice\n"),
     )

# The presenter's view drew a broken picture for every button in the dark theme: upstream asks for
# images/dark/presenterscreen-*.svg, which do not exist (the light ones are a mid grey, meant for both).
edit("browser/src/app/LOUtil.ts",
     ("pass 13b: the presenter's view's and the slideshow's icons have no dark twin: the one picture serves both",
      "\t\t// Check if the image name is in the commonItems list and return the normal image path\n",
      "\t\t// euoffice (pass 13b): no dark twin exists for these (the presenter's view showed broken pictures)\n"
      "\t\tif (imgName.startsWith('presenterscreen-') || imgName.startsWith('slideshow-'))\n"
      "\t\t\treturn defaultImageURL;\n\n"
      "\t\t// Check if the image name is in the commonItems list and return the normal image path\n"),
     )


# ---- B. Tables: move rows and columns, rows pasted as rows, a pasted cell keeps its look --------------------
# PowerPoint moves a row or a column by cut and paste of whole rows; Impress has neither (Jim: "cant rearrange a
# table in any way? like moving a row or column up down left right", "cant even copy paste a row in?"). Four
# commands of sd's table bar (.uno:EuTableMoveRowUp/Down, .uno:EuTableMoveColumnLeft/Right) move the chosen rows
# (or columns: those of the cell the caret is in, else the chosen cells) one place, as one undo step; and cells
# copied whole rows wide go in as new rows above the cell chosen (whole columns: new columns to its left), as
# PowerPoint pastes them, instead of writing over the cells below.
EU_TABLE_IDS = (
    "#define SID_EU_TABLE_MOVE_ROW_UP            (SID_SD_START+468) // euoffice (pass 13b)\n"
    "#define SID_EU_TABLE_MOVE_ROW_DOWN          (SID_SD_START+469)\n"
    "#define SID_EU_TABLE_MOVE_COL_LEFT          (SID_SD_START+470)\n"
    "#define SID_EU_TABLE_MOVE_COL_RIGHT         (SID_SD_START+471)\n"
    "#define SID_EU_TRANSPARENT_COLOR            (SID_SD_START+472)\n")
edit("engine/sd/inc/app.hrc",
     ("pass 13b: the table moves and the picture's transparent colour",
      "#define SID_DELETE_CANVAS_SLIDE             (SID_SD_START+467)\n",
      "#define SID_DELETE_CANVAS_SLIDE             (SID_SD_START+467)\n" + EU_TABLE_IDS),
     )


def _sdi_slot(name, sid, args="()"):
    return (f"SfxVoidItem {name} {sid}\n{args}\n[\n    AutoUpdate = FALSE,\n    FastCall = FALSE,\n    ReadOnlyDoc = FALSE,\n"
            "    Toggle = FALSE,\n    Container = FALSE,\n\n    AccelConfig = TRUE,\n    MenuConfig = TRUE,\n"
            "    ToolBoxConfig = TRUE,\n    GroupId = SfxGroupId::Edit;\n]\n\n")


edit("engine/sd/sdi/sdraw.sdi",
     ("pass 13b: the table moves and the picture's transparent colour (euoffice)",
      "SfxVoidItem DeleteCanvasSlide SID_DELETE_CANVAS_SLIDE\n",
      _sdi_slot("EuTableMoveRowUp", "SID_EU_TABLE_MOVE_ROW_UP") + _sdi_slot("EuTableMoveRowDown", "SID_EU_TABLE_MOVE_ROW_DOWN")
      + _sdi_slot("EuTableMoveColumnLeft", "SID_EU_TABLE_MOVE_COL_LEFT") + _sdi_slot("EuTableMoveColumnRight", "SID_EU_TABLE_MOVE_COL_RIGHT")
      + _sdi_slot("EuTransparentColor", "SID_EU_TRANSPARENT_COLOR",
                  "(SfxUInt32Item Red ID_VAL_RED,SfxUInt32Item Green ID_VAL_GREEN,SfxUInt32Item Blue ID_VAL_BLUE)")
      + "SfxVoidItem DeleteCanvasSlide SID_DELETE_CANVAS_SLIDE\n"),
     )
edit("engine/sd/sdi/tables.sdi",
     ("pass 13b: the table moves are the table bar's",
      "    SID_TABLE_DELETE_TABLE\n    [\n        ExecMethod = Execute;\n        StateMethod = GetState;\n    ]\n",
      "    SID_TABLE_DELETE_TABLE\n    [\n        ExecMethod = Execute;\n        StateMethod = GetState;\n    ]\n"
      + "".join(f"    {s} // euoffice (pass 13b)\n    [\n        ExecMethod = Execute;\n        StateMethod = GetState;\n    ]\n"
                for s in ("SID_EU_TABLE_MOVE_ROW_UP", "SID_EU_TABLE_MOVE_ROW_DOWN", "SID_EU_TABLE_MOVE_COL_LEFT", "SID_EU_TABLE_MOVE_COL_RIGHT"))),
     )
edit("engine/sd/source/ui/table/tableobjectbar.cxx",
     ("pass 13b: the table moves, done by the table's controller",
      "        case SID_TABLE_INSERT_ROW_BEFORE:\n        case SID_TABLE_INSERT_ROW_AFTER:\n        case SID_TABLE_INSERT_COL_BEFORE:\n        case SID_TABLE_INSERT_COL_AFTER:\n        {\n",
      "        case SID_EU_TABLE_MOVE_ROW_UP: // euoffice (pass 13b)\n        case SID_EU_TABLE_MOVE_ROW_DOWN:\n"
      "        case SID_EU_TABLE_MOVE_COL_LEFT:\n        case SID_EU_TABLE_MOVE_COL_RIGHT:\n        {\n"
      "            if (auto* pTable = dynamic_cast<sdr::table::SvxTableController*>(xController.get()))\n"
      "                pTable->EuMove(nSlotId == SID_EU_TABLE_MOVE_ROW_UP || nSlotId == SID_EU_TABLE_MOVE_ROW_DOWN,\n"
      "                               (nSlotId == SID_EU_TABLE_MOVE_ROW_UP || nSlotId == SID_EU_TABLE_MOVE_COL_LEFT) ? -1 : 1);\n"
      "            pView->AdjustMarkHdl();\n"
      "            pBindings->Invalidate( SID_UNDO );\n            pBindings->Invalidate( SID_REDO );\n"
      "            return;\n        }\n"
      "        case SID_TABLE_INSERT_ROW_BEFORE:\n        case SID_TABLE_INSERT_ROW_AFTER:\n        case SID_TABLE_INSERT_COL_BEFORE:\n        case SID_TABLE_INSERT_COL_AFTER:\n        {\n"),
     ("… its headers", "#include <svx/svxids.hrc>\n",
      "#include <svx/svxids.hrc>\n#include <svx/sdr/table/tablecontroller.hxx> // euoffice (pass 13b)\n#include <app.hrc>\n"),
     )
edit("engine/include/svx/sdr/table/tablecontroller.hxx",
     ("pass 13b: rows and columns moved one place",
      "    SVX_DLLPRIVATE void changeTableEdge(const SfxRequest& rReq);\n",
      "    SVX_DLLPRIVATE void changeTableEdge(const SfxRequest& rReq);\n"
      "    // euoffice (pass 13b): the chosen rows (bRows) or columns, one place back (nDir -1) or on (1)\n"
      "    void EuMove(bool bRows, sal_Int32 nDir);\n"),
     )
EU_MOVE = r'''
// euoffice (pass 13b): the chosen rows or columns change place with the row (column) beside them, as one undo
// step: the one beside is inserted anew on the other side of them (its size, its cells as they were) and taken
// away where it was. Merged cells in the way: nothing moves.
void SvxTableController::EuMove(bool bRows, sal_Int32 nDir)
{
    if (!checkTableObject() || !mxTable.is())
        return;
    SdrTableObj& rTableObj(*mxTableObj.get());
    SdrModel& rModel(rTableObj.getSdrModelFromSdrObject());
    CellPos aStart, aEnd;
    getSelectedCells(aStart, aEnd);
    const sal_Int32 nCount = bRows ? mxTable->getRowCount() : mxTable->getColumnCount();
    const sal_Int32 nOtherCount = bRows ? mxTable->getColumnCount() : mxTable->getRowCount();
    const sal_Int32 nFirst = bRows ? aStart.mnRow : aStart.mnCol;
    const sal_Int32 nLast = bRows ? aEnd.mnRow : aEnd.mnCol;
    const sal_Int32 nOther = nDir < 0 ? nFirst - 1 : nLast + 1;
    if (nOther < 0 || nOther >= nCount || nLast - nFirst + 1 >= nCount)
        return;
    auto cellAt = [this, bRows](sal_Int32 nLine, sal_Int32 k) {
        return bRows ? mxTable->getCell(k, nLine) : mxTable->getCell(nLine, k);
    };
    for (sal_Int32 nLine = std::min(nFirst, nOther); nLine <= std::max(nLast, nOther); ++nLine)
        for (sal_Int32 k = 0; k < nOtherCount; ++k)
        {
            CellRef xCell(cellAt(nLine, k));
            if (!xCell.is() || xCell->isMerged() || xCell->getRowSpan() > 1 || xCell->getColumnSpan() > 1)
                return;
        }

    const bool bWasEditing = rTableObj.IsTextEditActive();
    if (bWasEditing)
        mrView.SdrEndTextEdit(true);
    RemoveSelection();

    const bool bUndo(rModel.IsUndoEnabled());
    if (bUndo)
    {
        rModel.BegUndo(SvxResId(bRows ? STR_TABLE_INSROW : STR_TABLE_INSCOL));
        rModel.AddUndo(rModel.GetSdrUndoFactory().CreateUndoGeoObject(rTableObj));
    }
    try
    {
        TableModelNotifyGuard aGuard(mxTable.get());
        static constexpr OUString sSize(u"Size"_ustr);
        Reference<XIndexAccess> xLines(bRows ? Reference<XIndexAccess>(mxTable->getRows(), UNO_QUERY_THROW)
                                             : Reference<XIndexAccess>(mxTable->getColumns(), UNO_QUERY_THROW));
        sal_Int32 nSize = 0;
        Reference<XPropertySet>(xLines->getByIndex(nOther), UNO_QUERY_THROW)->getPropertyValue(sSize) >>= nSize;
        // the line beside goes to the other side of the chosen ones
        const sal_Int32 nAt = nDir < 0 ? nLast + 1 : nFirst;
        if (bRows)
            mxTable->getRows()->insertByIndex(nAt, 1);
        else
            mxTable->getColumns()->insertByIndex(nAt, 1);
        const sal_Int32 nFrom = nOther >= nAt ? nOther + 1 : nOther;
        Reference<XPropertySet>(xLines->getByIndex(nAt), UNO_QUERY_THROW)->setPropertyValue(sSize, Any(nSize));
        for (sal_Int32 k = 0; k < nOtherCount; ++k)
        {
            CellRef xTarget(cellAt(nAt, k));
            CellRef xSource(cellAt(nFrom, k));
            if (xTarget.is() && xSource.is())
            {
                xTarget->AddUndo();
                xTarget->cloneFrom(xSource);
            }
        }
        if (bRows)
            mxTable->getRows()->removeByIndex(nFrom, 1);
        else
            mxTable->getColumns()->removeByIndex(nFrom, 1);
    }
    catch (const Exception&)
    {
        TOOLS_WARN_EXCEPTION("svx.table", "SvxTableController::EuMove");
    }
    if (bUndo)
        rModel.EndUndo();

    // the chosen cells go with them
    CellPos aNewStart(aStart), aNewEnd(aEnd);
    if (bRows)
    {
        aNewStart.mnRow += nDir;
        aNewEnd.mnRow += nDir;
    }
    else
    {
        aNewStart.mnCol += nDir;
        aNewEnd.mnCol += nDir;
    }
    UpdateTableShape();
    setSelectedCells(aNewStart, aNewEnd);
}

'''
edit("engine/svx/source/table/tablecontroller.cxx",
     ("pass 13b: rows and columns moved one place",
      "bool SvxTableController::PasteObjModel( const SdrModel& rModel )\n",
      EU_MOVE + "bool SvxTableController::PasteObjModel( const SdrModel& rModel )\n"),
     ("pass 13b: cells copied a whole row wide go in as new rows (a whole column high: new columns), as PowerPoint",
      "    sal_Int32 nColumns = mxTable->getColumnCount();\n    sal_Int32 nRows = mxTable->getRowCount();\n\n"
      "    const sal_Int32 nMissing = nPasteRows - ( nRows - aStart.mnRow );\n",
      "    sal_Int32 nColumns = mxTable->getColumnCount();\n    sal_Int32 nRows = mxTable->getRowCount();\n\n"
      "    // euoffice (pass 13b): whole rows (as wide as this table) are inserted above the row chosen, whole columns\n"
      "    // left of the column chosen, as PowerPoint pastes them; anything else is written over the cells as before\n"
      "    if (nPasteColumns == nColumns)\n    {\n"
      "        mxTable->getRows()->insertByIndex(aStart.mnRow, nPasteRows);\n"
      "        aStart.mnCol = 0;\n        nRows = mxTable->getRowCount();\n    }\n"
      "    else if (nPasteRows == nRows)\n    {\n"
      "        mxTable->getColumns()->insertByIndex(aStart.mnCol, nPasteColumns);\n"
      "        aStart.mnRow = 0;\n        nColumns = mxTable->getColumnCount();\n    }\n\n"
      "    const sal_Int32 nMissing = nPasteRows - ( nRows - aStart.mnRow );\n"),
     ("… the rows' and columns' sizes come with them",
      "    // copy cell contents\n    for( sal_Int32 nRow = 0; nRow < nPasteRows; ++nRow )\n",
      "    // euoffice (pass 13b): inserted rows and columns take the sizes they were copied with\n"
      "    if (nPasteColumns == nColumns || nPasteRows == nRows)\n    {\n"
      "        try\n        {\n"
      "            static constexpr OUString sEuSize(u\"Size\"_ustr);\n"
      "            const bool bEuRows = nPasteColumns == nColumns;\n"
      "            Reference<XIndexAccess> xFrom(bEuRows ? Reference<XIndexAccess>(xPasteTable->getRows(), UNO_QUERY_THROW)\n"
      "                                                  : Reference<XIndexAccess>(xPasteTable->getColumns(), UNO_QUERY_THROW));\n"
      "            Reference<XIndexAccess> xTo(bEuRows ? Reference<XIndexAccess>(mxTable->getRows(), UNO_QUERY_THROW)\n"
      "                                                : Reference<XIndexAccess>(mxTable->getColumns(), UNO_QUERY_THROW));\n"
      "            const sal_Int32 nAt = bEuRows ? aStart.mnRow : aStart.mnCol;\n"
      "            for (sal_Int32 i = 0; i < xFrom->getCount(); ++i)\n"
      "                Reference<XPropertySet>(xTo->getByIndex(nAt + i), UNO_QUERY_THROW)->setPropertyValue(\n"
      "                    sEuSize, Reference<XPropertySet>(xFrom->getByIndex(i), UNO_QUERY_THROW)->getPropertyValue(sEuSize));\n"
      "        }\n        catch (const Exception&)\n        {\n            TOOLS_WARN_EXCEPTION(\"svx.table\", \"euoffice: pasted sizes\");\n        }\n    }\n\n"
      "    // copy cell contents\n    for( sal_Int32 nRow = 0; nRow < nPasteRows; ++nRow )\n"),
     )
# A cell pasted from another deck (or from the clipboard's copy of one) lost its cell style: upstream set none
# ("should not happen"), so its text fell back to the engine's defaults, bigger than the deck's (Jim: "copied a
# row from one table to another with IDENTICAL font and size and formatting, and the pasted text blew up several
# font sizes bigger"). Now the cell keeps the style of the table it is pasted into, and the font, size and colour
# its old style gave it are kept as its own where they differ.
EU_CELL_KEEP = (
    "        { // euoffice (pass 13b): the style of the table it is in now; the look its old style gave its text, kept\n"
    "            const SfxItemSet& rEuSource = xSourceCell->GetObjectItemSet();\n"
    "            for (sal_uInt16 nWhich : { sal_uInt16(EE_CHAR_FONTHEIGHT), sal_uInt16(EE_CHAR_FONTHEIGHT_CJK), sal_uInt16(EE_CHAR_FONTHEIGHT_CTL),\n"
    "                                       sal_uInt16(EE_CHAR_FONTINFO), sal_uInt16(EE_CHAR_FONTINFO_CJK), sal_uInt16(EE_CHAR_FONTINFO_CTL),\n"
    "                                       sal_uInt16(EE_CHAR_COLOR), sal_uInt16(EE_CHAR_WEIGHT), sal_uInt16(EE_CHAR_ITALIC) })\n"
    "            {\n"
    "                if (rEuSource.GetItemState(nWhich, false) == SfxItemState::SET)\n                    continue; // its own: copied already\n"
    "                const SfxPoolItem& rItem = rEuSource.Get(nWhich);\n"
    "                if (!(GetObjectItemSet().Get(nWhich) == rItem))\n                    SetObjectItem(rItem);\n"
    "            }\n        }\n")
edit("engine/svx/source/table/cell.cxx",
     ("pass 13b: a cell from another document keeps its look, when its content is pasted",
      "        // TTTT should not happen - if, then a clone may be needed\n        // Maybe add an assertion here later\n"
      "        SetStyleSheet( nullptr, true );\n    }\n}\n\n\nvoid Cell::setMerged()",
      EU_CELL_KEEP + "    }\n}\n\n\nvoid Cell::setMerged()"),
     ("… when its format is copied",
      "        // TTTT should not happen - if, then a clone may be needed\n        // Maybe add an assertion here later\n"
      "        SetStyleSheet( nullptr, true );\n    }\n\n    notifyModified();\n}\n",
      EU_CELL_KEEP + "    }\n\n    notifyModified();\n}\n"),
     ("… its header", "#include <editeng/outlobj.hxx>\n", "#include <editeng/outlobj.hxx>\n#include <editeng/eeitem.hxx> // euoffice\n"),
     )


# ---- E. The picture's transparent colour (PowerPoint: Picture Format › Color › Set Transparent Color) -----------
# .uno:EuTransparentColor Red/Green/Blue: the chosen picture's pixels of that colour (within a small tolerance, as
# the Color Replacer's) become transparent; one undo step, the picture's own transparency kept. The editor picks
# the colour where the picture is clicked (branding.js).
EU_TRANSPARENT = r'''        case SID_EU_TRANSPARENT_COLOR: // euoffice (pass 13b)
        {
            const SfxUInt32Item* pRed = rReq.GetArg<SfxUInt32Item>(ID_VAL_RED);
            const SfxUInt32Item* pGreen = rReq.GetArg<SfxUInt32Item>(ID_VAL_GREEN);
            const SfxUInt32Item* pBlue = rReq.GetArg<SfxUInt32Item>(ID_VAL_BLUE);
            if (!mpDrawView || !pRed || !pGreen || !pBlue || mpDrawView->IsTextEdit())
                return;
            const SdrMarkList& rMarkList = mpDrawView->GetMarkedObjectList();
            SdrGrafObj* pObj = rMarkList.GetMarkCount() == 1
                ? dynamic_cast<SdrGrafObj*>(rMarkList.GetMark(0)->GetMarkedSdrObj()) : nullptr;
            if (!pObj || pObj->GetGraphicType() != GraphicType::Bitmap || pObj->GetGraphic().IsAnimated())
                return;
            const Color aColour(sal_uInt8(pRed->GetValue()), sal_uInt8(pGreen->GetValue()), sal_uInt8(pBlue->GetValue()));
            Bitmap aColourPart;
            AlphaMask aMask;
            const Bitmap aOld(pObj->GetGraphic().GetBitmap());
            if (aOld.HasAlpha())
            {
                AlphaMask aAlpha;
                std::tie(aColourPart, aAlpha) = aOld.SplitIntoColorAndAlpha();
                aMask = aColourPart.CreateAlphaMask(aColour, 26); // about 10 %
                aMask.AlphaCombineOr(aAlpha);
            }
            else
            {
                aColourPart = aOld;
                aMask = aColourPart.CreateAlphaMask(aColour, 26);
            }
            rtl::Reference<SdrGrafObj> xNewObj(SdrObject::Clone(*pObj, pObj->getSdrModelFromSdrObject()));
            if (xNewObj->IsLinkedGraphic())
                xNewObj->ReleaseGraphicLink();
            xNewObj->SetEmptyPresObj(false);
            xNewObj->SetGraphic(Graphic(Bitmap(aColourPart, aMask)));
            mpDrawView->BegUndo(rMarkList.GetMarkDescription() + " " + SdResId(STR_EYEDROPPER));
            mpDrawView->ReplaceObjectAtView(pObj, *mpDrawView->GetSdrPageView(), xNewObj.get());
            mpDrawView->EndUndo();
        }
        break;

'''
edit("engine/sd/source/ui/view/drviews6.cxx",
     ("pass 13b: Set Transparent Color", "        case SID_BMPMASK_EXEC :\n", EU_TRANSPARENT + "        case SID_BMPMASK_EXEC :\n"),
     ("… its state as the Color Replacer's", "    rSet.Put( SfxBoolItem( SID_BMPMASK_EXEC, bEnable ) );\n",
      "    rSet.Put( SfxBoolItem( SID_BMPMASK_EXEC, bEnable ) );\n"
      "    if (!bEnable) // euoffice (pass 13b)\n        rSet.DisableItem(SID_EU_TRANSPARENT_COLOR);\n"),
     ("… its headers", "#include <svl/intitem.hxx>\n",
      "#include <svl/intitem.hxx>\n#include <vcl/alpha.hxx> // euoffice (pass 13b)\n#include <vcl/bitmap.hxx>\n#include <tuple>\n"),
     )
edit("engine/sd/sdi/_drvwsh.sdi",
     ("pass 13b: Set Transparent Color is the draw view's",
      "    SID_BMPMASK_EXEC // ole : no, status : ?\n    [\n        ExecMethod = ExecBmpMask ;\n        StateMethod = GetBmpMaskState ;\n    ]\n",
      "    SID_BMPMASK_EXEC // ole : no, status : ?\n    [\n        ExecMethod = ExecBmpMask ;\n        StateMethod = GetBmpMaskState ;\n    ]\n"
      "    SID_EU_TRANSPARENT_COLOR // euoffice (pass 13b)\n    [\n        ExecMethod = ExecBmpMask ;\n        StateMethod = GetBmpMaskState ;\n    ]\n"),
     )


# ---- C. A new slide after a slide on a layout the import gave no AutoLayout ------------------------------------
# PowerPoint: a new slide takes the layout of the slide it follows (a title slide: Title and Content). A PPTX
# slide whose layout the engine could not name carried AUTOLAYOUT_NONE, and its new slide came with no
# placeholder at all ("new slide button is defaulting to no content"). The master the import made of that layout
# says which it is (its SlideLayout): the new slide takes that.
edit("engine/sd/source/ui/view/viewshe3.cxx",
     ("pass 13b: a slide with no AutoLayout gives the new slide its layout's",
      "            bEuofficeAfterTitle = eStandardLayout == AUTOLAYOUT_TITLE; // euoffice: item 4\n",
      "            if (eStandardLayout == AUTOLAYOUT_NONE && pTemplatePage->TRG_HasMasterPage()) // euoffice (pass 13b)\n"
      "            {\n                try\n                {\n"
      "                    sal_Int32 nEuLayout = -1; // a long\n"
      "                    SdPage& rEuMaster = static_cast<SdPage&>(pTemplatePage->TRG_GetMasterPage());\n"
      "                    cpo::uno::Reference<css::beans::XPropertySet> xEuMaster(\n"
      "                        cppu::getXWeak(rEuMaster.getUnoPage().get()), cpo::uno::UNO_QUERY);\n"
      "                    if (xEuMaster.is())\n                        xEuMaster->getPropertyValue(u\"SlideLayout\"_ustr) >>= nEuLayout;\n"
      "                    if (nEuLayout >= 0 && nEuLayout != AUTOLAYOUT_NONE)\n"
      "                        eStandardLayout = static_cast<AutoLayout>(nEuLayout);\n"
      "                    else // what the master holds: its title and its text boxes (Section Header, custom layouts)\n"
      "                    {\n"
      "                        // (a blank slide, with no title of its own, stays blank: its master may still hold a title)\n"
      "                        const bool bEuTitle = pTemplatePage->GetPresObj(PresObjKind::Title) != nullptr\n"
      "                                              && rEuMaster.GetPresObj(PresObjKind::Title) != nullptr;\n"
      "                        const int nEuText = (rEuMaster.GetPresObj(PresObjKind::Outline, 1) ? 1 : 0)\n"
      "                                            + (rEuMaster.GetPresObj(PresObjKind::Outline, 2) ? 1 : 0);\n"
      "                        if (bEuTitle && nEuText == 2)\n                            eStandardLayout = AUTOLAYOUT_TITLE_2CONTENT;\n"
      "                        else if (bEuTitle && nEuText == 1)\n                            eStandardLayout = AUTOLAYOUT_TITLE_CONTENT;\n"
      "                        else if (bEuTitle)\n                            eStandardLayout = AUTOLAYOUT_TITLE_ONLY;\n"
      "                    }\n"
      "                }\n                catch (const cpo::uno::Exception&)\n                {\n                }\n            }\n"
      "            bEuofficeAfterTitle = eStandardLayout == AUTOLAYOUT_TITLE; // euoffice: item 4\n"),
     )


# ---- D. The animation list: a box, then each of its paragraphs; a new paragraph joins its box ---------------------
# Upstream's list makes the first paragraph's effect the row of the whole box (named by that paragraph's text:
# "shouldnt say the first bullet but more generic like textbox 1") with the others under it, so the first
# paragraph had no row of its own ("the animations dont have each bullet???"), and a change to that row (its
# children chosen with it while it is closed) changed every paragraph ("making first thing 'with previous'
# fully messed up the whole animation set"). Now a box animated by paragraph has a row of its own, named as the
# box is (its name: "TextBox 1", "Content Placeholder 2"), with every paragraph's effect under it; choosing the
# box's row chooses them all, choosing a paragraph's row only that paragraph.
edit("engine/sd/source/ui/animations/CustomAnimationList.cxx",
     ("pass 13b: a box's paragraphs under a row of the box's own",
      "        // create an entry for the effect\n        std::unique_ptr<weld::TreeIter> xEntry = mxTreeView->make_iterator();\n",
      "        // euoffice (pass 13b): the first paragraph of a box starts the box's own row, named as the box is\n"
      "        if (!xParentEntry && xTargetShape.is() && aTarget.getValueType() == ::cppu::UnoType<ParagraphTarget>::get())\n"
      "        {\n"
      "            OUString aBoxName; // its own name, as PowerPoint shows it (\"TextBox 1\", \"Content Placeholder 2\")\n"
      "            if (Reference<XPropertySet> xBoxSet{ xTargetShape, UNO_QUERY })\n"
      "                try { xBoxSet->getPropertyValue(u\"Name\"_ustr) >>= aBoxName; } catch (const cpo::uno::Exception&) {}\n"
      "            if (aBoxName.isEmpty())\n                aBoxName = getShapeDescription(xTargetShape, false);\n"
      "            OUString aBox = euRowText(pEffect, aBoxName);\n"
      "            mxEntries.emplace_back(std::make_unique<CustomAnimationListEntryItem>(aBox, nullptr));\n"
      "            OUString sBoxId(weld::toId(mxEntries.back().get()));\n"
      "            std::unique_ptr<weld::TreeIter> xBox = mxTreeView->make_iterator();\n"
      "            mxTreeView->insert(nullptr, -1, &aBox, &sBoxId, nullptr, nullptr, false, xBox.get());\n"
      "            mxLastTargetShape = xTargetShape;\n            mnLastGroupId = nGroupId;\n"
      "            mxLastParentEntry = mxTreeView->make_iterator(xBox.get());\n"
      "            xParentEntry = std::move(xBox);\n"
      "        }\n\n"
      "        // create an entry for the effect\n        std::unique_ptr<weld::TreeIter> xEntry = mxTreeView->make_iterator();\n"),
     ("… whose further paragraphs join it",
      "            if (pLast && pLast->getEffect()\n                && pLast->getEffect()->getTarget().getValueType() == ::cppu::UnoType<ParagraphTarget>::get())\n",
      "            if (pLast && (!pLast->getEffect() // euoffice (pass 13b): the box's own row\n"
      "                || pLast->getEffect()->getTarget().getValueType() == ::cppu::UnoType<ParagraphTarget>::get()))\n"),
     ("… choosing the box's row chooses all its paragraphs, open or closed",
      "        if (!mxTreeView->get_row_expanded(rEntry) && mxTreeView->iter_has_child(rEntry))\n        {\n"
      "            std::unique_ptr<weld::TreeIter> xChild = mxTreeView->make_iterator(&rEntry);\n",
      "        if ((!mxTreeView->get_row_expanded(rEntry) || !pEntry->getEffect()) && mxTreeView->iter_has_child(rEntry)) // euoffice\n        {\n"
      "            std::unique_ptr<weld::TreeIter> xChild = mxTreeView->make_iterator(&rEntry);\n"),
     ("… dragging the box's row moves its paragraphs",
      "            CustomAnimationListEntryItem* pCustomAnimationEffect = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*pEntry));\n"
      "            aEffects.push_back(pCustomAnimationEffect->getEffect());\n",
      "            CustomAnimationListEntryItem* pCustomAnimationEffect = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*pEntry));\n"
      "            if (!pCustomAnimationEffect->getEffect()) // euoffice (pass 13b): a box's row stands for its paragraphs\n            {\n"
      "                std::unique_ptr<weld::TreeIter> xChild = mxTreeView->make_iterator(pEntry.get());\n"
      "                if (mxTreeView->iter_children(*xChild))\n                    do\n                    {\n"
      "                        if (auto p = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xChild))->getEffect())\n"
      "                            if (std::find(aEffects.begin(), aEffects.end(), p) == aEffects.end())\n"
      "                                aEffects.push_back(p);\n"
      "                    } while (mxTreeView->iter_next_sibling(*xChild));\n                continue;\n            }\n"
      "            if (std::find(aEffects.begin(), aEffects.end(), pCustomAnimationEffect->getEffect()) == aEffects.end())\n"
      "                aEffects.push_back(pCustomAnimationEffect->getEffect());\n"),
     ("… and a row dropped before a box's row goes before its first paragraph",
      "        mpController->onDragNDropComplete(\n            std::move(aEffects),\n            pTarget ? pTarget->getEffect() : nullptr );\n",
      "        CustomAnimationEffectPtr pEuBefore = pTarget ? pTarget->getEffect() : nullptr; // euoffice (pass 13b)\n"
      "        if (pTarget && !pEuBefore && xDndEffectInsertBefore)\n        {\n"
      "            std::unique_ptr<weld::TreeIter> xChild = mxTreeView->make_iterator(xDndEffectInsertBefore.get());\n"
      "            if (mxTreeView->iter_children(*xChild))\n"
      "                pEuBefore = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xChild))->getEffect();\n"
      "        }\n"
      "        if (std::find(aEffects.begin(), aEffects.end(), pEuBefore) != aEffects.end())\n            return DND_ACTION_NONE;\n"
      "        mpController->onDragNDropComplete(\n            std::move(aEffects),\n            pEuBefore );\n"),
     )

# A paragraph typed into a box animated by paragraph (Jim: "adding new bullet point doesnt add animation it just
# is there from start!"): upstream told the effects nothing of it, so every effect after it stayed on the
# paragraph number it had (one paragraph off from then on) and the last paragraph had none. Now the effects
# after it move on with their paragraphs, and the new paragraph gets the effect of the one before it (else the
# one after), placed just after that one, as PowerPoint adds it to the box's build. Its start is that of the
# box's later paragraphs (a first paragraph made to start with the slide stays the only one).
EU_INSERT_TEXT = r'''    // euoffice (pass 13b): the effects after the new paragraph move on with their paragraphs, and the new
    // paragraph joins the box's build by paragraph
    {
        CustomAnimationEffectPtr pBefore, pAfter, pLater;
        sal_Int16 nAfter = SAL_MAX_INT16;
        bool bMoved = false;
        for (const CustomAnimationEffectPtr& pEffect : maEffects)
        {
            ParagraphTarget aIt;
            if (!(pEffect->getTarget() >>= aIt) || aIt.Shape != aParaTarget.Shape)
                continue;
            if (aIt.Paragraph >= aParaTarget.Paragraph)
            {
                if (aIt.Paragraph < nAfter)
                {
                    nAfter = aIt.Paragraph;
                    pAfter = pEffect;
                }
                ++aIt.Paragraph;
                pEffect->setTarget(Any(aIt));
                bMoved = true;
            }
            else if (aIt.Paragraph == aParaTarget.Paragraph - 1 && !pBefore)
                pBefore = pEffect;
            if (aIt.Paragraph > 0)
                pLater = pEffect;
        }
        const CustomAnimationEffectPtr& pModel = pBefore ? pBefore : pAfter;
        if (pModel)
        {
            CustomAnimationEffectPtr pNew = pModel->clone();
            pNew->setTarget(Any(aParaTarget));
            if (aParaTarget.Paragraph > 0 && pLater && pLater != pModel)
                pNew->setNodeType(pLater->getNodeType());
            else if (aParaTarget.Paragraph > 0 && pModel->getNodeType() == EffectNodeType::WITH_PREVIOUS)
                pNew->setNodeType(EffectNodeType::ON_CLICK);
            pNew->setEffectSequence(this);
            EffectSequence::iterator aAt = std::find(maEffects.begin(), maEffects.end(), pModel);
            if (pBefore && aAt != maEffects.end())
                ++aAt;
            maEffects.insert(aAt, pNew);
            bMoved = true;
        }
        if (bMoved)
        {
            rebuild();
            return;
        }
    }

    // get map [paragraph index] -> [NumberingLevel]
'''
edit("engine/sd/source/core/CustomAnimationEffect.cxx",
     ("pass 13b: a new paragraph joins its box's build",
      "void EffectSequenceHelper::insertTextRange( const cpo::uno::Any& aTarget )\n{\n    ParagraphTarget aParaTarget;\n"
      "    if( !(aTarget >>= aParaTarget ) )\n        return;\n\n    // get map [paragraph index] -> [NumberingLevel]\n",
      "void EffectSequenceHelper::insertTextRange( const cpo::uno::Any& aTarget )\n{\n    ParagraphTarget aParaTarget;\n"
      "    if( !(aTarget >>= aParaTarget ) )\n        return;\n\n" + EU_INSERT_TEXT),
     )


# ---- B and E in the ribbon: the Table tab's Move group; the Picture tab's Set Transparent Color --------------------
def _move(ident, text, command, icon, keys):
    return ("\t\t\t\t\t\t\t\t\t{\n"
            f"\t\t\t\t\t\t\t\t\t\t'id': '{ident}',\n\t\t\t\t\t\t\t\t\t\t'type': 'toolitem',\n"
            f"\t\t\t\t\t\t\t\t\t\t'text': _('{text}'),\n\t\t\t\t\t\t\t\t\t\t'command': '{command}',\n"
            f"\t\t\t\t\t\t\t\t\t\t'icon': '{icon}',\n"
            f"\t\t\t\t\t\t\t\t\t\t'accessibility': {{ focusBack: true, combination: '{keys}', de: null }}\n\t\t\t\t\t\t\t\t\t}},\n")


EU_TABLE_MOVE_GROUP = (
    "\t\t\t{ type: 'separator', id: 'table-deleterows-break', orientation: 'vertical' },\n"
    "\t\t\t// euoffice (pass 13b): rows and columns moved, as PowerPoint's cut and paste of whole rows does\n"
    "\t\t\t{\n\t\t\t\t'type': 'overflowgroup',\n\t\t\t\t'id': 'table-eu-move',\n\t\t\t\t'name': _('Move'),\n"
    "\t\t\t\t'accessibility': { focusBack: true, combination: 'MV', de: null },\n\t\t\t\t'children' : [\n"
    "\t\t\t\t\t{\n\t\t\t\t\t\t'type': 'container',\n\t\t\t\t\t\t'children': [\n"
    "\t\t\t\t\t\t\t{\n\t\t\t\t\t\t\t\t'type': 'toolbox',\n\t\t\t\t\t\t\t\t'children': [\n"
    + _move("table-eu-row-up", "Move row up", ".uno:EuTableMoveRowUp", "lc_moveup.svg", "MU")
    + _move("table-eu-row-down", "Move row down", ".uno:EuTableMoveRowDown", "lc_movedown.svg", "MD")
    + "\t\t\t\t\t\t\t\t]\n\t\t\t\t\t\t\t},\n"
    "\t\t\t\t\t\t\t{\n\t\t\t\t\t\t\t\t'type': 'toolbox',\n\t\t\t\t\t\t\t\t'children': [\n"
    + _move("table-eu-column-left", "Move column left", ".uno:EuTableMoveColumnLeft", "lc_movesheetleft.svg", "ML")
    + _move("table-eu-column-right", "Move column right", ".uno:EuTableMoveColumnRight", "lc_movesheetright.svg", "MR")
    + "\t\t\t\t\t\t\t\t]\n\t\t\t\t\t\t\t}\n"
    "\t\t\t\t\t\t],\n\t\t\t\t\t\t'vertical': 'true'\n\t\t\t\t\t},\n\t\t\t\t]\n\t\t\t},\n"
    "\t\t\t{ type: 'separator', id: 'table-eu-move-break', orientation: 'vertical' },\n")
edit("browser/src/control/Control.NotebookbarImpress.js",
     ("pass 13b: the Table tab's Move group",
      "\t\t\t{ type: 'separator', id: 'table-deleterows-break', orientation: 'vertical' },\n", EU_TABLE_MOVE_GROUP),
     ("pass 13b: Set Transparent Color in the Picture tab's Image Controls (PowerPoint: Color › Set Transparent Color)",
      "\t\t\t{ type: 'separator', id: 'picture-transparency-break', orientation: 'vertical' },\n",
      "\t\t\t{\n\t\t\t\t'id': 'picture-eu-transparent-color',\n\t\t\t\t'type': 'bigtoolitem',\n"
      "\t\t\t\t'text': _('Set Transparent Color'),\n\t\t\t\t'command': 'eutransparentcolor',\n"
      "\t\t\t\t'icon': 'lc_setgraphtransparency.svg',\n"
      "\t\t\t\t'accessibility': { focusBack: true, combination: 'ST', de: null }\n\t\t\t}, // euoffice (pass 13b)\n"
      "\t\t\t{ type: 'separator', id: 'picture-transparency-break', orientation: 'vertical' },\n"),
     )
edit("browser/src/docdispatcher.ts",
     ("pass 13b: Set Transparent Color picks the colour on the slide (branding.js)",
      "\t\tthis.actionsMap['euswapscreens'] = () => window.postMobileMessage('EXCHANGEMONITORS');\n",
      "\t\tthis.actionsMap['euswapscreens'] = () => window.postMobileMessage('EXCHANGEMONITORS');\n"
      "\t\tthis.actionsMap['eutransparentcolor'] = () => (window as any).euPickTransparent?.(); // euoffice\n"),
     )


# ---- B. A row's border dragged gives the height to its neighbour (Jim: "expand a table then reallocating heights
# doesnt reallocate it just adds more and more height and i cant reach the bottom to take it out") ---------------
# Upstream: dragging the border between two rows made the row above taller (or shorter) and the whole table with
# it, so every try ran the table further off the slide, its bottom out of reach. A column's inner border already
# moves width between its two columns (the table keeps its width); a row's now does the same with height: the row
# below gives (or takes) what the row above takes (or gives), never below the height its text needs (where it
# cannot give enough, the table grows by the rest, as before). The outer borders still size the table.
edit("engine/svx/source/table/svdotable.cxx",
     ("pass 13b: an inner row border goes no further than the text of the rows either side of it allows",
      "            if (nEdge <= getRowCount())\n            {\n                sal_Int32 nHeight = mpLayouter->getRowHeight( (!nEdge)?nEdge:(nEdge-1) );\n",
      "            if (nEdge <= getRowCount())\n            {\n"
      "                if (nEdge > 0 && nEdge < getRowCount()) // euoffice (pass 13b)\n                {\n"
      "                    auto euMin = [this](sal_Int32 nRow) {\n"
      "                        sal_Int32 nMin = 0;\n"
      "                        for (sal_Int32 nCol = 0; nCol < getColumnCount(); ++nCol)\n"
      "                        {\n"
      "                            CellRef xCell(getCell(CellPos(nCol, nRow)));\n"
      "                            if (xCell.is() && !xCell->isMerged() && xCell->getRowSpan() == 1)\n"
      "                                nMin = std::max(nMin, xCell->getMinimumHeight());\n"
      "                        }\n                        return nMin;\n                    };\n"
      "                    nOffset = std::min(nOffset, mpLayouter->getRowHeight(nEdge) - euMin(nEdge));\n"
      "                    nOffset = std::max(nOffset, euMin(nEdge - 1) - mpLayouter->getRowHeight(nEdge - 1));\n"
      "                }\n"
      "                sal_Int32 nHeight = mpLayouter->getRowHeight( (!nEdge)?nEdge:(nEdge-1) );\n"),
     ("pass 13b: an inner row border moves height between its two rows",
      "                xRowSet->setPropertyValue( sSize, Any( nHeight ) );\n                rowSizeChanged = true;\n",
      "                xRowSet->setPropertyValue( sSize, Any( nHeight ) );\n"
      "                // euoffice (pass 13b): the row below gives or takes the difference (the table keeps its height)\n"
      "                if (nEdge > 0 && nEdge < getRowCount())\n                {\n"
      "                    const sal_Int32 nBelow = std::max<sal_Int32>(mpLayouter->getRowHeight(nEdge) - nOffset, 0);\n"
      "                    Reference< XPropertySet > xBelow( xRows->getByIndex( nEdge ), UNO_QUERY_THROW );\n"
      "                    xBelow->setPropertyValue( sSize, Any( nBelow ) );\n                }\n"
      "                rowSizeChanged = true;\n"),
     )


# A row (or any cells) copied and pasted while the caret is in a cell of another table: upstream pasted the
# copy's text into that one cell (its formatting with it: "the pasted text blew up several font sizes bigger").
# PowerPoint pastes cells as cells. With the caret in a table and the slide's own cells on the clipboard, the
# paste goes to the table (rows as new rows above the caret's row: SvxTableController::PasteObject above).
edit("engine/sd/source/ui/view/sdview2.cxx",
     ("pass 13b: cells pasted into a table being edited go in as cells",
      "    if( pOLV && EditEngine::HasValidData( aDataHelper.GetTransferable() ) )\n",
      "    // euoffice (pass 13b): cells on the clipboard and the caret in a table: the table takes them as cells\n"
      "    const bool bEuCells = pOLV && dynamic_cast<sdr::table::SdrTableObj*>(GetTextEditObject())\n"
      "                          && aDataHelper.HasFormat(SotClipboardFormatId::DRAWING);\n"
      "    if( pOLV && !bEuCells && EditEngine::HasValidData( aDataHelper.GetTransferable() ) )\n"),
     ("… its header", "#include <sot/formats.hxx>\n", "#include <sot/formats.hxx>\n#include <svx/svdotable.hxx> // euoffice (pass 13b)\n"),
     )
# … and once the text is left, the animation list names each paragraph's row by its text as it now is
edit("engine/sd/source/core/CustomAnimationEffect.cxx",
     ("pass 13b: the list's paragraph rows follow the text typed",
      "    if( bChanges )\n        rebuild();\n}\n\nvoid MainSequence::rebuild()",
      "    // euoffice (pass 13b): a box animated by paragraph: its rows are named by the text as it is now\n"
      "    const bool bEuParagraphs = std::any_of(maEffects.begin(), maEffects.end(), [&xShape](const CustomAnimationEffectPtr& p) {\n"
      "        ParagraphTarget aT;\n        return (p->getTarget() >>= aT) && aT.Shape == xShape; });\n"
      "    if( bChanges || bEuParagraphs )\n        rebuild();\n}\n\nvoid MainSequence::rebuild()"),
     )


# Item 4 (layer.py) moved the new slide to the "Title and Content" master but kept the placeholders it had
# made from the title slide's: a centred 60 pt title (their styles and the title layout's own alignment) on a
# body slide. Those empty placeholders go, the slide takes the new layout's names and styles, and its
# placeholders are made anew from the master it now has.
edit("engine/sd/source/ui/view/viewshe3.cxx",
     ("pass 13b: item 4's slide gets its placeholders from its new master",
      "            pNewPage->ChangeMasterPage(*pFound);\n            pNewPage->SetLayoutName(pFound->GetLayoutName());\n",
      "            // euoffice (pass 13b): the title slide's empty placeholders go; the new master's are made\n"
      "            for (size_t nEu = pNewPage->GetObjCount(); nEu > 0; --nEu)\n            {\n"
      "                SdrObject* pEuObj = pNewPage->GetObj(nEu - 1);\n"
      "                if (pNewPage->IsPresObj(pEuObj))\n                {\n"
      "                    pNewPage->RemovePresObj(pEuObj);\n"
      "                    pNewPage->RemoveObject(nEu - 1);\n                }\n            }\n"
      "            OUString aEuLayout = pFound->GetLayoutName();\n"
      "            if (sal_Int32 nEuSep = aEuLayout.indexOf(u\"~LT~\"); nEuSep > 0)\n"
      "                aEuLayout = aEuLayout.copy(0, nEuSep);\n"
      "            pNewPage->SetPresentationLayout(aEuLayout, true, false);\n"
      "            pNewPage->ChangeMasterPage(*pFound);\n            pNewPage->SetLayoutName(pFound->GetLayoutName());\n"),
     )


# ==== Pass 13d (2026-12-01): the animation list's short builds open, the build shown on the slide ============
# Engine edits are laid only once they have compiled here (EU13D_ENGINE=1 while trying them; then on).
import os as _os
EU13D_ON = _os.environ.get('EU13D_ENGINE', '1') == '1'


def edit13d(rel, *items):
    if EU13D_ON:
        edit(rel, *items)


# ---- 1. A box's paragraphs shown open when they are few --------------------------------------------------------
# Jim: "animations for a textbox when not long in order should be uncollapsed automatically because need to see
# whats where". Pass 13b gave a box animated by paragraph a row of its own with each paragraph's row under it,
# closed (upstream's default). Now a box with up to 8 paragraph rows (a trigger's row too) is opened when the list
# is built; a longer build stays closed under its expander; a box the person closes by hand stays closed (until
# the program ends), and the opening is not taken as the person's (no selection of the children).
EU_OPEN_SHORT = r'''        // euoffice (pass 13d): a box's paragraphs shown open when they are few ("need to see whats where");
        // a long build stays closed under its expander, a box closed by hand stays closed
        if (mxTreeView->get_iter_first(*xEntry))
        {
            do
            {
                CustomAnimationListEntryItem* pEuBox = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xEntry));
                if (pEuBox->getEffect() || !mxTreeView->iter_has_child(*xEntry) || mxTreeView->get_row_expanded(*xEntry))
                    continue;
                std::unique_ptr<weld::TreeIter> xEuChild = mxTreeView->make_iterator(xEntry.get());
                sal_Int32 nEuChildren = 0;
                const void* pEuShape = nullptr;
                if (mxTreeView->iter_children(*xEuChild))
                {
                    do
                    {
                        ++nEuChildren;
                        CustomAnimationListEntryItem* pEuItem = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xEuChild));
                        if (!pEuShape && pEuItem->getEffect())
                            pEuShape = pEuItem->getEffect()->getTargetShape().get();
                    } while (mxTreeView->iter_next_sibling(*xEuChild));
                }
                if (nEuChildren <= EU_OPEN_UP_TO && !lcl_euClosedByHand().count(pEuShape))
                {
                    g_bEuOpening = true;
                    mxTreeView->expand_row(*xEntry);
                    g_bEuOpening = false;
                }
            } while (mxTreeView->iter_next_sibling(*xEntry));
        }

        // restore selection state, expand state, and current-entry (under cursor)
'''
edit13d("engine/sd/source/ui/animations/CustomAnimationList.cxx",
     ("pass 13d: what remembers the boxes closed by hand",
      "void CustomAnimationList::update()\n{\n",
      "// euoffice (pass 13d): a box's paragraph rows are opened when there are at most this many\n"
      "constexpr sal_Int32 EU_OPEN_UP_TO = 8;\n"
      "static bool g_bEuOpening = false; // the list opening a row itself, not the person\n"
      "static std::set<const void*>& lcl_euClosedByHand() // the boxes (their shapes) the person closed\n"
      "{\n    static std::set<const void*> aClosed;\n    return aClosed;\n}\n\n"
      "void CustomAnimationList::update()\n{\n"),
     ("… short builds opened when the list is made",
      "        // restore selection state, expand state, and current-entry (under cursor)\n", EU_OPEN_SHORT),
     ("… the list's own opening chooses no children",
      "    // If expanded entry is selected, then select its children too afterwards.\n    if (mxTreeView->is_selected(rParent) && !mnPostExpandEvent) {\n",
      "    // euoffice (pass 13d): a row opened by hand is no longer remembered as closed\n"
      "    if (!g_bEuOpening && mxTreeView->iter_has_child(rParent))\n    {\n"
      "        std::unique_ptr<weld::TreeIter> xEuChild = mxTreeView->make_iterator(&rParent);\n"
      "        if (mxTreeView->iter_children(*xEuChild))\n"
      "            if (auto pEuEffect = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xEuChild))->getEffect())\n"
      "                lcl_euClosedByHand().erase(pEuEffect->getTargetShape().get());\n    }\n"
      "    // If expanded entry is selected, then select its children too afterwards.\n    if (!g_bEuOpening && mxTreeView->is_selected(rParent) && !mnPostExpandEvent) {\n"),
     ("… and a row closed by hand is remembered",
      "IMPL_LINK_NOARG(CustomAnimationList, CollapseHdl, const weld::TreeIter&, bool)\n{\n",
      "IMPL_LINK(CustomAnimationList, CollapseHdl, const weld::TreeIter&, rEuRow, bool)\n{\n"
      "    // euoffice (pass 13d): the person closed this box: it stays closed\n"
      "    if (mxTreeView->iter_has_child(rEuRow))\n    {\n"
      "        std::unique_ptr<weld::TreeIter> xEuChild = mxTreeView->make_iterator(&rEuRow);\n"
      "        if (mxTreeView->iter_children(*xEuChild))\n"
      "            if (auto pEuEffect = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*xEuChild))->getEffect())\n"
      "                lcl_euClosedByHand().insert(pEuEffect->getTargetShape().get());\n    }\n"),
     ("… its header", "#include <algorithm>\n#include <memory>\n", "#include <algorithm>\n#include <memory>\n#include <set> // euoffice (pass 13d)\n"),
     )

# ---- 2. The build shown on the slide ------------------------------------------------------------------------------
# Jim: "clicking the text box placeholder itself should lightly highlight each of its bullet points or components
# so you can easily see the progression and whats there". PowerPoint numbers each animated paragraph on the slide
# while its pane is open. Here: choosing rows in the list (a box's row = all its paragraphs, a paragraph's row =
# that one) sends the engine's measure of each chosen paragraph (its lines and bullet, as drawn, autofit
# included) and the click it comes on (0: with the slide) to the client as a state (`.uno:EuAnimBuild`), which
# lightly marks them on the slide with that number (EuAnimBuildSection). A selection made on the slide, another
# slide, or the caret entering text clears it.
EU_BUILD_TAGS = r'''// euoffice (pass 13d): where a paragraph of a text object is drawn (its lines and its bullet), in the page's units
static bool lcl_euParagraphBounds(const SdrTextObj& rText, sal_Int32 nPara, ::tools::Rectangle& rOut)
{
    std::unique_ptr<SdrOutliner> pOutl = rText.getSdrModelFromSdrObject().createOutliner(OutlinerMode::TextObject);
    ::tools::Rectangle aPaint;
    rText.UpdateOutlinerFormatting(*pOutl, aPaint);
    if (nPara < 0 || nPara >= pOutl->GetParagraphCount())
        return false;
    EditEngine& rEE = pOutl->GetEditEngine();
    ::tools::Long nLeft = LONG_MAX, nRight = LONG_MIN, nTop = LONG_MAX, nBottom = LONG_MIN;
    auto take = [&](const ::tools::Rectangle& r)
    {
        if (r.IsEmpty())
            return;
        nLeft = std::min(nLeft, r.Left());
        nRight = std::max(nRight, r.Right());
        nTop = std::min(nTop, r.Top());
        nBottom = std::max(nBottom, r.Bottom());
    };
    for (sal_Int32 nLine = 0; nLine < rEE.GetLineCount(nPara); ++nLine)
    {
        sal_Int32 nStart = 0, nEnd = 0;
        rEE.GetLineBoundaries(nStart, nEnd, nPara, nLine);
        take(rEE.GetCharacterBounds(EPaM(nPara, nStart)));
        take(rEE.GetCharacterBounds(EPaM(nPara, std::max(nStart, nEnd - 1))));
    }
    EBulletInfo aBullet = pOutl->GetBulletInfo(nPara);
    if (aBullet.bVisible)
        take(aBullet.aBounds);
    if (nLeft > nRight) // an empty paragraph: its place, a little wide
    {
        const Point aAt = rEE.GetDocPosTopLeft(nPara);
        nLeft = aAt.X();
        nRight = nLeft + 600;
        nTop = aAt.Y();
        nBottom = nTop + std::max<::tools::Long>(rEE.GetTextHeight(nPara), 300);
    }
    rOut = ::tools::Rectangle(aPaint.Left() + nLeft, aPaint.Top() + nTop, aPaint.Left() + nRight, aPaint.Top() + nBottom);
    return true;
}

// euoffice (pass 13d): the shapes of some effects, and those of the rows last marked
static std::set<const void*> lcl_euShapesOf(const EffectSequence* pEffects)
{
    std::set<const void*> aShapes;
    if (pEffects)
        for (const CustomAnimationEffectPtr& pEffect : *pEffects)
            if (pEffect)
                aShapes.insert(pEffect->getTargetShape().get());
    return aShapes;
}

static std::set<const void*>& lcl_euTaggedShapes()
{
    static std::set<const void*> aTagged;
    return aTagged;
}

// euoffice (pass 13d): the build of the rows chosen in the list, for the client to mark on the slide: each chosen
// paragraph with the click it comes on (PowerPoint's numbered tags). None chosen (or nullptr): the marks go.
static void lcl_euBuildTags(ViewShellBase& rBase, const MainSequencePtr& pSequence,
                            const Reference<XDrawPage>& xPage, const EffectSequence* pChosen)
{
    if (!comphelper::COKit::isActive())
        return;
    SdPage* pPage = xPage.is() ? SdPage::getImplementation(xPage) : nullptr;
    lcl_euTaggedShapes() = lcl_euShapesOf(pChosen);
    OStringBuffer aTags;
    if (pChosen && pSequence && pPage)
    {
        std::map<CustomAnimationEffectPtr, sal_Int32> aClick;
        sal_Int32 nClick = 0;
        for (auto aIt = pSequence->getBegin(); aIt != pSequence->getEnd(); ++aIt)
        {
            if ((*aIt)->getNodeType() == EffectNodeType::ON_CLICK)
                ++nClick;
            aClick[*aIt] = nClick;
        }
        for (const CustomAnimationEffectPtr& pEffect : *pChosen)
        {
            ParagraphTarget aPara;
            if (!pEffect || !(pEffect->getTarget() >>= aPara))
                continue;
            SdrTextObj* pText = DynCastSdrTextObj(SdrObject::getSdrObjectFromXShape(aPara.Shape));
            ::tools::Rectangle aBox;
            if (!pText || pText->getSdrPageFromSdrObject() != pPage || !lcl_euParagraphBounds(*pText, aPara.Paragraph, aBox))
                continue;
            auto aFound = aClick.find(pEffect);
            if (!aTags.isEmpty())
                aTags.append(",");
            aTags.append("[" + OString::number(aFound == aClick.end() ? -1 : aFound->second)
                         + "," + OString::number(o3tl::toTwips(aBox.Left(), o3tl::Length::mm100))
                         + "," + OString::number(o3tl::toTwips(aBox.Top(), o3tl::Length::mm100))
                         + "," + OString::number(o3tl::toTwips(aBox.GetWidth(), o3tl::Length::mm100))
                         + "," + OString::number(o3tl::toTwips(aBox.GetHeight(), o3tl::Length::mm100)) + "]");
        }
    }
    const sal_Int32 nPart = pPage ? (pPage->GetPageNum() - 1) / 2 : -1;
    const OString aJson = "{\"commandName\":\".uno:EuAnimBuild\",\"state\":{\"part\":" + OString::number(nPart)
                          + ",\"tags\":[" + aTags + "]}}";
    rBase.viewCallback(COKitCallbackType::STATE_CHANGED, aJson);
}

// ICustomAnimationListController
void CustomAnimationPane::onSelect()
{
    maListSelection = mxCustomAnimationList->getSelection();
    updateControls();
    // euoffice (pass 13d): rows chosen in the list are marked on the slide; a selection made on the slide clears
    // (marking the shapes of rows chosen in the list comes back here as a selection on the slide: those keep the marks)
    if (!maSelectionLock.isLocked())
        lcl_euBuildTags(mrBase, mpMainSequence, mxCurrentPage, &maListSelection);
    else if (lcl_euShapesOf(&maListSelection) != lcl_euTaggedShapes())
        lcl_euBuildTags(mrBase, mpMainSequence, mxCurrentPage, nullptr);
'''
edit13d("engine/sd/source/ui/animations/CustomAnimationPane.cxx",
     ("pass 13d: the chosen rows' build marked on the slide",
      "// ICustomAnimationListController\nvoid CustomAnimationPane::onSelect()\n{\n    maListSelection = mxCustomAnimationList->getSelection();\n    updateControls();\n",
      EU_BUILD_TAGS),
     ("… declared before its first use",
      "void CustomAnimationPane::onChangeCurrentPage()\n",
      "static void lcl_euBuildTags(ViewShellBase& rBase, const MainSequencePtr& pSequence, // euoffice (pass 13d)\n"
      "                            const Reference<XDrawPage>& xPage, const EffectSequence* pChosen);\n\n"
      "void CustomAnimationPane::onChangeCurrentPage()\n"),
     ("… cleared on another slide",
      "            mxCurrentPage = std::move(xNewPage);\n",
      "            mxCurrentPage = std::move(xNewPage);\n"
      "            lcl_euBuildTags(mrBase, nullptr, mxCurrentPage, nullptr); // euoffice (pass 13d)\n"),
     ("… its headers", "#include <algorithm>\n#include <memory>\n",
      "#include <algorithm>\n#include <memory>\n#include <map>\n#include <set>\n"
      "#include <editeng/editeng.hxx> // euoffice (pass 13d)\n#include <editeng/EPaM.hxx>\n#include <editeng/outliner.hxx>\n"
      "#include <o3tl/unit_conversion.hxx>\n#include <rtl/strbuf.hxx>\n#include <svx/svdoutl.hxx>\n#include <svx/svdotext.hxx>\n"),
     )

# … and the client marks them: each paragraph a light amber band, its click number in an amber tag at its left
# (the family accent; dark figures on amber read the same on a light and a dark slide), on the slide it was
# measured on, until the caret enters text.
edit("browser/src/layer/tile/CanvasTileLayer.js",
     ("pass 13d: the animation list's chosen build, marked on the slide",
      "\t\tif (json) {\n\t\t\t// json.state as empty string is fine",
      "\t\tif (json && json.commandName === '.uno:EuAnimBuild') { // euoffice (pass 13d)\n"
      "\t\t\tif (!app.sectionContainer.doesSectionExist('eu anim build'))\n"
      "\t\t\t\tapp.sectionContainer.addSection(new cool.EuAnimBuildSection());\n"
      "\t\t\tapp.sectionContainer.getSectionWithName('eu anim build').update(json.state);\n"
      "\t\t\treturn;\n\t\t}\n"
      "\t\tif (json) {\n\t\t\t// json.state as empty string is fine"),
     )
EU_BUILD_SECTION = r'''
// euoffice (pass 13d): the paragraphs chosen in the animation list, lightly marked on the slide with the click
// each comes on (the engine's `.uno:EuAnimBuild` state: part, tags [click, x, y, w, h] in twips)
namespace cool {
	export class EuAnimBuildSection extends CanvasSectionObject {
		processingOrder: number = app.CSections.HeaderFooterBoundary.processingOrder;
		drawingOrder: number = app.CSections.HeaderFooterBoundary.drawingOrder;
		zIndex: number = app.CSections.HeaderFooterBoundary.zIndex;
		interactable: boolean = false;
		documentObject: boolean = true;

		constructor() {
			super('eu anim build');
			this.sectionProperties.tags = [];
			this.sectionProperties.part = -1;
		}

		public onInitialize(): void {
			app.map.on('zoomend', () => {
				this.place();
				app.sectionContainer.requestReDraw();
			});
		}

		public update(state: any): void {
			this.sectionProperties.tags = state && Array.isArray(state.tags) ? state.tags : [];
			this.sectionProperties.part = state && typeof state.part === 'number' ? state.part : -1;
			this.place();
			app.sectionContainer.requestReDraw();
		}

		private margin(): number {
			return Math.round(30 * app.dpiScale);
		}

		private place(): void {
			const tags: Array<Array<number>> = this.sectionProperties.tags;
			if (!tags.length) {
				this.size = [0, 0];
				this.setPosition(0, 0);
				return;
			}
			let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
			for (const t of tags) {
				x1 = Math.min(x1, t[1]);
				y1 = Math.min(y1, t[2]);
				x2 = Math.max(x2, t[1] + t[3]);
				y2 = Math.max(y2, t[2] + t[4]);
			}
			const m = this.margin();
			this.setPosition(Math.round(x1 * app.twipsToPixels) - m, Math.round(y1 * app.twipsToPixels) - m);
			this.size = [Math.round((x2 - x1) * app.twipsToPixels) + 2 * m, Math.round((y2 - y1) * app.twipsToPixels) + 2 * m];
		}

		public onResize(): void {
			this.place();
		}

		public onDraw(): void {
			const tags: Array<Array<number>> = this.sectionProperties.tags;
			if (!tags.length) return;
			if (app.file.textCursor.visible) {
				// the caret is in text: the marks have done their work
				this.sectionProperties.tags = [];
				this.place();
				return;
			}
			if (app.map._docLayer && app.map._docLayer._selectedPart !== this.sectionProperties.part) return;
			const list = document.getElementById('custom_animation_list');
			if (!list || !list.offsetParent) {
				// the animation pane is gone: so are its marks
				this.sectionProperties.tags = [];
				this.place();
				return;
			}
			const c = this.context;
			const s = app.dpiScale;
			c.save();
			for (const t of tags) {
				const x = Math.round(t[1] * app.twipsToPixels) - this.position[0];
				const y = Math.round(t[2] * app.twipsToPixels) - this.position[1];
				const w = Math.round(t[3] * app.twipsToPixels);
				const h = Math.round(t[4] * app.twipsToPixels);
				const p = Math.round(2 * s);
				c.fillStyle = 'rgba(212, 134, 10, 0.16)';
				c.fillRect(x - p, y, w + 2 * p, h);
				c.lineWidth = Math.max(1, Math.round(s));
				c.strokeStyle = 'rgba(212, 134, 10, 0.75)';
				c.strokeRect(x - p + 0.5, y + 0.5, w + 2 * p - 1, h - 1);
				if (t[0] < 0) continue;
				const label = String(t[0]);
				// as tall as the line allows (tight lines: smaller tags, never overlapping)
				const th = Math.max(Math.round(9 * s), Math.min(Math.round(16 * s), h - 2));
				c.font = 'bold ' + Math.max(7, Math.round(th * 0.7)) + 'px sans-serif';
				const tw = Math.max(th, Math.round(c.measureText(label).width + th / 2));
				const tx = x - p - tw - Math.round(3 * s);
				const ty = y + Math.round(Math.min(h, 30 * s) / 2 - th / 2);
				c.fillStyle = '#ffffff';
				c.fillRect(tx - 1, ty - 1, tw + 2, th + 2);
				c.fillStyle = '#D4860A';
				c.fillRect(tx, ty, tw, th);
				c.fillStyle = '#0D0A08';
				c.textAlign = 'center';
				c.textBaseline = 'middle';
				c.fillText(label, tx + tw / 2, ty + th / 2 + 0.5);
			}
			c.restore();
		}
	}
}

app.definitions.EuAnimBuildSection = cool.EuAnimBuildSection;
'''
edit("browser/src/canvas/sections/HeaderFooterBoundarySection.ts",
     ("pass 13d: the section that marks the build",
      "app.definitions.HeaderFooterBoundarySection = cool.HeaderFooterBoundarySection;\n",
      "app.definitions.HeaderFooterBoundarySection = cool.HeaderFooterBoundarySection;\n" + EU_BUILD_SECTION),
     )


# ==== Pass 13e (2026-12-01): the slide at a step of its animations, in the editor (view only) =================
# Jim: "editing directly on like animation timepoint layers, so not showing whats not visible at that point in
# the sequence … ux should be in animation pane if opened, maybe towards bottom, a frame by frame stepper, first is
# 'all elements visible' which is default normal stuff, then a frame click forward/previous button". The 99 % case
# (docs/EUOFFICE_ANIM_STEPS.md): at a step the editor draws the slide as the show has it after that click
# (objects and paragraphs not yet entered, or already gone, are not drawn); every edit is an ordinary edit of the
# object. How (Collabora's model): the slide editor's tiles are painted through sd's ViewRedirector, per view;
# the step is a state of that view (never of the document, never saved), read by the redirector. Hidden objects are
# not drawn; a box with hidden paragraphs is drawn from a copy of it whose hidden paragraphs (text and bullet) are
# fully transparent, so the others keep their places. Engine edits laid once they have compiled (EU13E_ENGINE=1).
EU13E_ON = _os.environ.get('EU13E_ENGINE', '1') == '1'


def edit13e(rel, *items):
    if EU13E_ON:
        edit(rel, *items)


EU_STEP_PAINT = r'''// euoffice (pass 13e): the slide at a step of its animations, per view and view only (never in the document):
// objects not drawn, and boxes whose paragraphs are drawn from a copy with those paragraphs transparent
namespace
{
struct EuAnimStep
{
    struct Copy
    {
        rtl::Reference<SdrObject> xCopy;
        std::optional<OutlinerParaObject> oText;
        ::tools::Rectangle aLogic;
        Degree100 nRotate;
    };
    const SdrPage* pPage = nullptr;
    std::set<const SdrObject*> aHidden;
    std::map<const SdrObject*, std::set<sal_Int32>> aParas;
    std::map<const SdrObject*, Copy> aCopies;
    std::vector<rtl::Reference<SdrObject>> aRetired; // copies of the last state, kept until the next one
};

std::map<const SdrView*, EuAnimStep>& lcl_euAnimSteps()
{
    static std::map<const SdrView*, EuAnimStep> aSteps;
    return aSteps;
}

// true when the step decides how rObj is drawn (not at all, or as its copy)
bool lcl_euAnimStepPaint(const SdrView& rView, const SdrObject& rObj, const SdrPage& rPage,
                         drawinglayer::primitive2d::Primitive2DDecompositionVisitor& rVisitor)
{
    auto& rAll = lcl_euAnimSteps();
    auto aIt = rAll.find(&rView);
    if (aIt == rAll.end() || aIt->second.pPage != &rPage)
        return false;
    EuAnimStep& rStep = aIt->second;
    if (rStep.aHidden.count(&rObj))
        return true;
    auto aParas = rStep.aParas.find(&rObj);
    if (aParas == rStep.aParas.end())
        return false;
    const SdrTextObj* pText = DynCastSdrTextObj(&rObj);
    const OutlinerParaObject* pOPO = pText ? pText->GetOutlinerParaObject() : nullptr;
    if (!pOPO)
        return false;
    EuAnimStep::Copy& rCopy = rStep.aCopies[&rObj];
    if (!rCopy.xCopy || !rCopy.oText || !(*rCopy.oText == *pOPO) || rCopy.aLogic != pText->GetLogicRect()
        || rCopy.nRotate != pText->GetRotateAngle())
    {
        if (rCopy.xCopy)
            rStep.aRetired.push_back(rCopy.xCopy);
        SdrModel& rModel = rObj.getSdrModelFromSdrObject();
        rtl::Reference<SdrObject> xCopy = rObj.CloneSdrObject(rModel);
        SdrTextObj* pCopyText = DynCastSdrTextObj(xCopy.get());
        if (!pCopyText)
            return false;
        std::unique_ptr<SdrOutliner> pOutl = rModel.createOutliner(OutlinerMode::TextObject);
        pOutl->SetText(*pOPO);
        const Color aNone(ColorTransparency, 0xFF, 0, 0, 0);
        for (sal_Int32 nPara : aParas->second)
        {
            if (nPara < 0 || nPara >= pOutl->GetParagraphCount())
                continue;
            SfxItemSet aChars(pOutl->GetEmptyItemSet());
            aChars.Put(SvxColorItem(aNone, EE_CHAR_COLOR));
            pOutl->QuickSetAttribs(aChars, ESelection(nPara, 0, nPara, pOutl->GetEditEngine().GetTextLen(nPara)));
            SvxNumRule aRule(pOutl->GetEditEngine().GetParaAttrib(nPara, EE_PARA_NUMBULLET).GetNumRule());
            for (sal_uInt16 nLevel = 0; nLevel < aRule.GetLevelCount(); ++nLevel)
            {
                SvxNumberFormat aFormat(aRule.GetLevel(nLevel));
                aFormat.SetBulletColor(aNone);
                aRule.SetLevel(nLevel, aFormat);
            }
            SfxItemSet aParaSet(pOutl->GetParaAttribs(nPara));
            aParaSet.Put(SvxNumBulletItem(std::move(aRule), EE_PARA_NUMBULLET));
            pOutl->SetParaAttribs(nPara, aParaSet);
        }
        pCopyText->SetOutlinerParaObject(pOutl->CreateParaObject());
        rCopy.xCopy = std::move(xCopy);
        rCopy.oText = *pOPO;
        rCopy.aLogic = pText->GetLogicRect();
        rCopy.nRotate = pText->GetRotateAngle();
    }
    rCopy.xCopy->GetViewContact().getViewIndependentPrimitive2DContainer(rVisitor);
    return true;
}
}

// pPage nullptr: every object drawn again
void euSetAnimStep(View& rView, const SdrPage* pPage, std::set<const SdrObject*>&& rHidden,
                   std::map<const SdrObject*, std::set<sal_Int32>>&& rParas)
{
    auto& rAll = lcl_euAnimSteps();
    const SdrView* pKey = &rView;
    auto aIt = rAll.find(pKey);
    if (!pPage)
    {
        if (aIt == rAll.end())
            return;
        rAll.erase(aIt);
    }
    else
    {
        if (aIt != rAll.end() && aIt->second.pPage == pPage && aIt->second.aHidden == rHidden && aIt->second.aParas == rParas)
            return;
        EuAnimStep& rStep = rAll[pKey];
        rStep.pPage = pPage;
        rStep.aHidden = std::move(rHidden);
        rStep.aParas = std::move(rParas);
        rStep.aRetired.clear();
        for (auto& rCopy : rStep.aCopies)
            rStep.aRetired.push_back(rCopy.second.xCopy);
        rStep.aCopies.clear();
    }
    rView.InvalidateAllWin();
}

namespace {

class ViewRedirector : public sdr::contact::ViewObjectContactRedirector
'''
edit13e("engine/sd/source/ui/view/sdview.cxx",
     ("pass 13e: the step's state and how it is drawn",
      "namespace {\n\nclass ViewRedirector : public sdr::contact::ViewObjectContactRedirector\n", EU_STEP_PAINT),
     ("… read where the slide editor's objects are drawn",
      "    if(bDoCreateGeometry)\n    {\n        sdr::contact::ViewObjectContactRedirector::createRedirectedPrimitive2DSequence(\n",
      "    // euoffice (pass 13e): the slide as it shows at a step of its animations\n"
      "    if (bDoCreateGeometry && pPageView && !bIsInsidePageObj && !bIsPrinting\n"
      "        && lcl_euAnimStepPaint(pPageView->GetView(), *pObject, *pSdrPage, rVisitor))\n        return;\n\n"
      "    if(bDoCreateGeometry)\n    {\n        sdr::contact::ViewObjectContactRedirector::createRedirectedPrimitive2DSequence(\n"),
     ("… its headers", "#include <memory>\n#include <numeric>\n",
      "#include <memory>\n#include <numeric>\n#include <map>\n#include <optional>\n#include <set>\n"
      "#include <editeng/colritem.hxx> // euoffice (pass 13e)\n#include <editeng/eeitem.hxx>\n#include <editeng/numitem.hxx>\n"
      "#include <editeng/editeng.hxx>\n#include <editeng/outliner.hxx>\n#include <editeng/outlobj.hxx>\n#include <svx/svdotext.hxx>\n"),
     )

EU_STEP_UI = '''                <child>
                  <object class="GtkLabel" id="eu_step_title">
                    <property name="visible">True</property>
                    <property name="can-focus">False</property>
                    <property name="label" translatable="yes" context="customanimationspanel|eu_step_title">Steps</property>
                    <property name="xalign">0</property>
                    <attributes>
                      <attribute name="weight" value="bold"/>
                    </attributes>
                  </object>
                  <packing>
                    <property name="left-attach">0</property>
                    <property name="top-attach">10</property>
                    <property name="width">3</property>
                  </packing>
                </child>
                <child>
                  <object class="GtkBox" id="eu_steps">
                    <property name="visible">True</property>
                    <property name="can-focus">False</property>
                    <property name="spacing">6</property>
                    <child>
                      <object class="GtkButton" id="eu_step_all">
                        <property name="label" translatable="yes" context="customanimationspanel|eu_step_all">All visible</property>
                        <property name="visible">True</property>
                        <property name="can-focus">True</property>
                        <property name="receives-default">True</property>
                        <property name="tooltip-text" translatable="yes" context="customanimationspanel|eu_step_all|tooltip_text">Show every object, as editing usually does</property>
                      </object>
                      <packing>
                        <property name="expand">False</property>
                        <property name="fill">True</property>
                        <property name="position">0</property>
                      </packing>
                    </child>
                    <child>
                      <object class="GtkButton" id="eu_step_prev">
                        <property name="label">‹</property>
                        <property name="visible">True</property>
                        <property name="can-focus">True</property>
                        <property name="receives-default">True</property>
                        <property name="tooltip-text" translatable="yes" context="customanimationspanel|eu_step_prev|tooltip_text">Previous step</property>
                      </object>
                      <packing>
                        <property name="expand">False</property>
                        <property name="fill">True</property>
                        <property name="position">1</property>
                      </packing>
                    </child>
                    <child>
                      <object class="GtkLabel" id="eu_step_label">
                        <property name="visible">True</property>
                        <property name="can-focus">False</property>
                        <property name="hexpand">True</property>
                        <property name="label" translatable="yes" context="customanimationspanel|eu_step_label">All visible</property>
                      </object>
                      <packing>
                        <property name="expand">True</property>
                        <property name="fill">True</property>
                        <property name="position">2</property>
                      </packing>
                    </child>
                    <child>
                      <object class="GtkButton" id="eu_step_next">
                        <property name="label">›</property>
                        <property name="visible">True</property>
                        <property name="can-focus">True</property>
                        <property name="receives-default">True</property>
                        <property name="tooltip-text" translatable="yes" context="customanimationspanel|eu_step_next|tooltip_text">Next step</property>
                      </object>
                      <packing>
                        <property name="expand">False</property>
                        <property name="fill">True</property>
                        <property name="position">3</property>
                      </packing>
                    </child>
                  </object>
                  <packing>
                    <property name="left-attach">0</property>
                    <property name="top-attach">11</property>
                    <property name="width">3</property>
                  </packing>
                </child>
                <child>
                  <object class="GtkLabel" id="eu_step_what">
                    <property name="visible">True</property>
                    <property name="can-focus">False</property>
                    <property name="label"></property>
                    <property name="wrap">True</property>
                    <property name="max-width-chars">30</property>
                    <property name="xalign">0</property>
                  </object>
                  <packing>
                    <property name="left-attach">0</property>
                    <property name="top-attach">12</property>
                    <property name="width">3</property>
                  </packing>
                </child>
                <child>
                  <object class="GtkBox" id="dirspan">
'''
edit13e("engine/sd/uiconfig/simpress/ui/customanimationspanel.ui",
     ("pass 13e: the step viewer at the bottom of the animation pane",
      "                <child>\n                  <object class=\"GtkBox\" id=\"dirspan\">\n", EU_STEP_UI),
     )

edit13e("engine/sd/source/ui/inc/CustomAnimationPane.hxx",
     ("pass 13e: the step viewer's controls",
      "    std::unique_ptr<weld::Button> mxPBPlay;\n",
      "    std::unique_ptr<weld::Button> mxPBPlay;\n"
      "    // euoffice (pass 13e): the slide at a step of its animations (-1: all visible)\n"
      "    std::unique_ptr<weld::Button> mxEuStepAll;\n    std::unique_ptr<weld::Button> mxEuStepPrev;\n"
      "    std::unique_ptr<weld::Button> mxEuStepNext;\n    std::unique_ptr<weld::Label> mxEuStepLabel;\n"
      "    std::unique_ptr<weld::Label> mxEuStepWhat;\n    sal_Int32 mnEuStep = -1;\n"
      "    void euShowStep();\n"),
     ("… and its handler",
      "    DECL_LINK( SelectionHandler, Timer*, void );\n",
      "    DECL_LINK( SelectionHandler, Timer*, void );\n    DECL_LINK( EuStepHdl, weld::Button&, void ); // euoffice (pass 13e)\n"),
     )

EU_STEP_PANE = r'''
void euSetAnimStep(View& rView, const SdrPage* pPage, std::set<const SdrObject*>&& rHidden,
                   std::map<const SdrObject*, std::set<sal_Int32>>&& rParas); // euoffice (pass 13e): sdview.cxx

// euoffice (pass 13e): the step viewer
IMPL_LINK(CustomAnimationPane, EuStepHdl, weld::Button&, rButton, void)
{
    if (&rButton == mxEuStepAll.get())
        mnEuStep = -1;
    else if (&rButton == mxEuStepPrev.get())
        mnEuStep = std::max<sal_Int32>(-1, mnEuStep - 1);
    else if (&rButton == mxEuStepNext.get())
        ++mnEuStep;
    euShowStep();
}

// what an effect brings, for the step's line: "Box B › “B first” appears"
static OUString lcl_euStepWhat(const CustomAnimationEffectPtr& pEffect)
{
    Reference<XShape> xShape = pEffect->getTargetShape();
    OUString aName;
    if (Reference<XPropertySet> xSet{ xShape, UNO_QUERY })
        try { xSet->getPropertyValue(u"Name"_ustr) >>= aName; } catch (const cpo::uno::Exception&) {}
    if (aName.isEmpty() && xShape.is())
        aName = getShapeDescription(xShape, false);
    ParagraphTarget aPara;
    if (pEffect->getTarget() >>= aPara)
        if (const SdrTextObj* pText = DynCastSdrTextObj(SdrObject::getSdrObjectFromXShape(aPara.Shape)))
            if (const OutlinerParaObject* pOPO = pText->GetOutlinerParaObject())
                if (aPara.Paragraph >= 0 && aPara.Paragraph < pOPO->Count())
                {
                    OUString aText = pOPO->GetTextObject().GetText(aPara.Paragraph);
                    if (aText.getLength() > 40)
                        aText = OUString::Concat(aText.subView(0, 39)) + u"…";
                    aName += u" › “" + aText + u"”";
                }
    switch (pEffect->getPresetClass())
    {
        case EffectPresetClass::ENTRANCE: return aName + u" appears";
        case EffectPresetClass::EXIT: return aName + u" leaves";
        case EffectPresetClass::MOTIONPATH: return aName + u" moves";
        default: return aName + u" (emphasis)";
    }
}

void CustomAnimationPane::euShowStep()
{
    if (!mxEuStepLabel)
        return;
    DrawViewShell* pViewShell = mxView.is() ? dynamic_cast<DrawViewShell*>(
        FrameworkHelper::Instance(mrBase)->GetViewShell(FrameworkHelper::msCenterPaneURL).get()) : nullptr;
    ::sd::View* pView = pViewShell ? pViewShell->GetView() : nullptr;
    SdPage* pPage = mxCurrentPage.is() ? SdPage::getImplementation(mxCurrentPage) : nullptr;

    // each effect with the click it comes on (0: as the slide starts)
    std::vector<std::pair<CustomAnimationEffectPtr, sal_Int32>> aEffects;
    sal_Int32 nClicks = 0;
    if (mpMainSequence)
        for (auto aIt = mpMainSequence->getBegin(); aIt != mpMainSequence->getEnd(); ++aIt)
        {
            if ((*aIt)->getNodeType() == EffectNodeType::ON_CLICK)
                ++nClicks;
            aEffects.emplace_back(*aIt, nClicks);
        }
    if (!pPage || !pView || aEffects.empty())
        mnEuStep = -1;
    mnEuStep = std::min(mnEuStep, nClicks);

    std::set<const SdrObject*> aHidden;
    std::map<const SdrObject*, std::set<sal_Int32>> aParas;
    OUString aWhat;
    if (mnEuStep >= 0)
    {
        // shown or not after the step: entrances show, exits hide; what enters first starts hidden
        std::map<std::pair<const SdrObject*, sal_Int32>, bool> aShown;
        for (const auto& [pEffect, nClick] : aEffects)
        {
            const sal_Int16 nClass = pEffect->getPresetClass();
            if (nClass != EffectPresetClass::ENTRANCE && nClass != EffectPresetClass::EXIT)
                continue;
            ParagraphTarget aPara;
            Reference<XShape> xShape;
            sal_Int32 nPara = -1;
            if (pEffect->getTarget() >>= aPara)
            {
                xShape = aPara.Shape;
                nPara = aPara.Paragraph;
            }
            else
                xShape = pEffect->getTargetShape();
            const SdrObject* pObj = SdrObject::getSdrObjectFromXShape(xShape);
            if (!pObj)
                continue;
            const auto aKey = std::make_pair(pObj, nPara);
            if (!aShown.count(aKey))
                aShown[aKey] = nClass == EffectPresetClass::EXIT;
            if (nClick <= mnEuStep)
                aShown[aKey] = nClass == EffectPresetClass::ENTRANCE;
        }
        for (const auto& [aKey, bShown] : aShown)
            if (!bShown)
            {
                if (aKey.second < 0)
                    aHidden.insert(aKey.first);
                else
                    aParas[aKey.first].insert(aKey.second);
            }
        sal_Int32 nWith = 0;
        for (const auto& [pEffect, nClick] : aEffects)
            if (nClick == mnEuStep)
            {
                if (aWhat.isEmpty())
                    aWhat = lcl_euStepWhat(pEffect);
                else
                    ++nWith;
            }
        if (mnEuStep == 0)
            aWhat = aWhat.isEmpty() ? u"As the slide starts, before the first click"_ustr
                                    : OUString(u"As the slide starts: "_ustr + aWhat);
        else
            aWhat = u"Click "_ustr + OUString::number(mnEuStep) + u": "_ustr + aWhat;
        if (nWith)
            aWhat += u" (and "_ustr + OUString::number(nWith) + (nWith == 1 ? u" more with it)"_ustr : u" more with it)"_ustr);
    }
    if (pView)
        euSetAnimStep(*pView, mnEuStep >= 0 ? pPage : nullptr, std::move(aHidden), std::move(aParas));

    if (mnEuStep < 0)
        mxEuStepLabel->set_label(u"All visible"_ustr);
    else if (mnEuStep == 0)
        mxEuStepLabel->set_label(u"Start (0 of "_ustr + OUString::number(nClicks) + u")"_ustr);
    else
        mxEuStepLabel->set_label(u"Step "_ustr + OUString::number(mnEuStep) + u" of "_ustr + OUString::number(nClicks));
    mxEuStepWhat->set_label(mnEuStep < 0 ? (aEffects.empty() ? OUString() : u"Step through the clicks to see the slide as the show has it; edits apply as usual."_ustr) : aWhat);
    mxEuStepAll->set_sensitive(mnEuStep >= 0);
    mxEuStepPrev->set_sensitive(mnEuStep >= 0);
    mxEuStepNext->set_sensitive(!aEffects.empty() && mnEuStep < nClicks);
}

void CustomAnimationPane::updateControls()
{
    euShowStep(); // euoffice (pass 13e): the step follows the list (effects added, moved, removed)
'''
edit13e("engine/sd/source/ui/animations/CustomAnimationPane.cxx",
     ("pass 13e: the step viewer's controls",
      "    , mxPBPlay(m_xBuilder->weld_button(u\"play\"_ustr))\n",
      "    , mxPBPlay(m_xBuilder->weld_button(u\"play\"_ustr))\n"
      "    , mxEuStepAll(m_xBuilder->weld_button(u\"eu_step_all\"_ustr)) // euoffice (pass 13e)\n"
      "    , mxEuStepPrev(m_xBuilder->weld_button(u\"eu_step_prev\"_ustr))\n"
      "    , mxEuStepNext(m_xBuilder->weld_button(u\"eu_step_next\"_ustr))\n"
      "    , mxEuStepLabel(m_xBuilder->weld_label(u\"eu_step_label\"_ustr))\n"
      "    , mxEuStepWhat(m_xBuilder->weld_label(u\"eu_step_what\"_ustr))\n"),
     ("… connected",
      "    mxPBPlay->connect_clicked( LINK( this, CustomAnimationPane, implClickHdl ) );\n",
      "    mxPBPlay->connect_clicked( LINK( this, CustomAnimationPane, implClickHdl ) );\n"
      "    mxEuStepAll->connect_clicked(LINK(this, CustomAnimationPane, EuStepHdl)); // euoffice (pass 13e)\n"
      "    mxEuStepPrev->connect_clicked(LINK(this, CustomAnimationPane, EuStepHdl));\n"
      "    mxEuStepNext->connect_clicked(LINK(this, CustomAnimationPane, EuStepHdl));\n"),
     ("… leaving the pane shows every object again",
      "    removeListener();\n\n    MotionPathTagVector aTags;\n    aTags.swap( maMotionPathTags );\n",
      "    removeListener();\n\n"
      "    // euoffice (pass 13e): leaving the pane shows every object again\n"
      "    mnEuStep = -1;\n    euShowStep();\n    mxEuStepLabel.reset();\n"
      "    mxEuStepAll.reset();\n    mxEuStepPrev.reset();\n    mxEuStepNext.reset();\n    mxEuStepWhat.reset();\n\n"
      "    MotionPathTagVector aTags;\n    aTags.swap( maMotionPathTags );\n"),
     ("… the steps follow the list", "\nvoid CustomAnimationPane::updateControls()\n{\n", EU_STEP_PANE),
     ("… another slide starts with every object",
      "            lcl_euBuildTags(mrBase, nullptr, mxCurrentPage, nullptr); // euoffice (pass 13d)\n",
      "            lcl_euBuildTags(mrBase, nullptr, mxCurrentPage, nullptr); // euoffice (pass 13d)\n"
      "            mnEuStep = -1; // euoffice (pass 13e)\n"),
     ("… its headers", "#include <map>\n", "#include <map>\n#include <set>\n#include <editeng/outlobj.hxx> // euoffice (pass 13e)\n#include <editeng/editobj.hxx>\n"),
     )


# ==== Pass 13f (2026-12-01): the step as the show really has it; hidden objects not hit; edits kept to a step ====
# Jim: "at a step, show the slide as it really looks then": motion paths applied (the object where the paths up to
# that click leave it), emphasis end states that persist (colour, size, spin, transparency, bold/italic/underline;
# effects that revert are not shown), exits hidden, "with/after previous" with their click. The end states are read
# from the slide's effects (sd's CustomAnimationEffect nodes, the data the show itself is given) with the show
# engine's own rules (browser/src/slideshow/engine: BaseNode.ts resolves SMIL fill, autoreverse ends where it began,
# FromToByActivity.ts: a To value replaces, a By value adds to what earlier effects left; AnimationFactory.ts
# PathAnimation: the centre moves by the path's point times the slide's size; scale and spin about the centre).
# Drawn per view only (sd's ViewRedirector, as in 13e): an object at its step is drawn through a transform /
# transparency, and from a copy (never in the document) where its colours or text change.
# Then: an object not shown at the step is not hit (svx's hit test asks the step; clicks go to what is beneath), one
# drawn moved is hit where it is drawn; the slide panel's picture is the slide as it is (the kit's preview paint).
# And the "Apply only to this step" checkbox (docs/EUOFFICE_ANIM_STEPS.md): a move becomes a motion path at the
# step's click, a fill/line/font colour an emphasis colour effect, an object put on the slide an Appear entrance,
# each one undo step; any other edit stays an ordinary edit and the pane line says so.
# Engine edits compiled first under EU13F_ENGINE=1, now on by default; EU13F_ENGINE=0 lays the 13e step viewer unchanged.
EU13F_ON = _os.environ.get('EU13F_ENGINE', '1') == '1'


def edit13f(rel, *items):
    if EU13F_ON and EU13E_ON:
        edit(rel, *items)


EU_STEP_HEADER = r'''/* -*- Mode: C++; tab-width: 4; indent-tabs-mode: nil; c-basic-offset: 4 -*- */
/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
// euoffice (pass 13e, 13f): the slide at a step of its animations, in the editor. A state of one editor view, read
// where it paints and hit-tests; never in the document (docs/EUOFFICE_ANIM_STEPS.md in the euoffice layer).
#pragma once

#include <sal/types.h>
#include <tools/color.hxx>
#include <tools/gen.hxx>
#include <svx/svxdllapi.h>

#include <functional>
#include <map>
#include <optional>
#include <set>

class SdrObject;
class SdrPage;
class SdrMarkView;
class SdrEditView;
class SfxItemSet;

// svx's hooks (defined in svx, set while a step is shown): hit test, a move of the chosen objects, an object put on
// the slide; and the kit's preview paint (the slide panel's pictures are the slide as it is)
extern SVXCORE_DLLPUBLIC bool (*g_pEuStepHit)(const SdrMarkView&, const SdrObject&, Point&);
extern SVXCORE_DLLPUBLIC bool (*g_pEuStepMove)(SdrEditView&, const Size&);
extern SVXCORE_DLLPUBLIC void (*g_pEuStepInserted)(SdrEditView&, SdrObject&);
extern SVXCORE_DLLPUBLIC int g_nEuPreviewPaint;

namespace sd
{
class View;

// how an object (or a paragraph of it) looks after the step's clicks: what the show has left by then
struct EuStepLook
{
    bool bHidden = false; // not yet entered, or gone
    std::set<sal_Int32> aHiddenParas; // paragraphs not yet entered, or gone
    double fMoveX = 0.0; // motion paths: the centre's offset, logic units
    double fMoveY = 0.0;
    double fScaleX = 1.0; // Grow/Shrink, about the centre
    double fScaleY = 1.0;
    double fRotate = 0.0; // Spin, degrees clockwise, about the centre
    double fOpacity = 1.0; // Transparency
    std::optional<Color> oFill; // Fill Color, Line Color, Font Color (the whole box)
    std::optional<Color> oLine;
    std::optional<Color> oChar;
    std::map<sal_Int32, Color> aParaChar; // Font Color of one paragraph
    std::optional<bool> oBold;
    std::optional<bool> oItalic;
    std::optional<bool> oUnderline;

    bool hasTransform() const
    {
        return fMoveX != 0.0 || fMoveY != 0.0 || fScaleX != 1.0 || fScaleY != 1.0 || fRotate != 0.0;
    }
    bool needsCopy() const
    {
        return !aHiddenParas.empty() || oFill || oLine || oChar || !aParaChar.empty() || oBold || oItalic
               || oUnderline;
    }
    bool operator==(const EuStepLook&) const = default;
};

// the edits "Apply only to this step" keeps to the step; each answers whether it took the edit
struct EuStepEdits
{
    std::function<bool(const Size&)> aMove;
    std::function<bool(const SfxItemSet&)> aAttributes;
    std::function<void(SdrObject&)> aInserted;
};

// pPage nullptr: the slide as it is again
void euSetAnimStep(View& rView, const SdrPage* pPage, std::map<const SdrObject*, EuStepLook>&& rLooks);
void euSetAnimStepEdits(View& rView, EuStepEdits&& rEdits);
}

/* vim:set shiftwidth=4 softtabstop=4 expandtab: */
'''

_lay13e = lay


def lay(t):  # noqa: F811 (pass 13f: its header, laid beside sd's)
    if EU13F_ON and EU13E_ON:
        t.lay("engine/sd/source/ui/inc/euanimstep.hxx", EU_STEP_HEADER)
    else:
        t.remove("engine/sd/source/ui/inc/euanimstep.hxx")
    _lay13e(t)


# ---- sdview.cxx: the looks drawn, the hit test asked, the edits handed to the pane ------------------------------
EU_STEP_PAINT_13F = r'''// euoffice (pass 13e, 13f): the slide at a step of its animations, per view and view only (never in the document):
// objects not drawn, moved/scaled/turned/transparent through a transform, and drawn from a copy where their colours
// or text change (euanimstep.hxx)
namespace
{
struct EuAnimStep
{
    struct Copy
    {
        rtl::Reference<SdrObject> xCopy;
        std::optional<OutlinerParaObject> oText;
        std::optional<SfxItemSet> oItems;
        ::tools::Rectangle aLogic;
        Degree100 nRotate;
        EuStepLook aLook;
    };
    const SdrPage* pPage = nullptr;
    std::map<const SdrObject*, EuStepLook> aLooks;
    std::map<const SdrObject*, Copy> aCopies;
    std::vector<rtl::Reference<SdrObject>> aRetired; // copies of the last state, kept until the next one
    EuStepEdits aEdits;
};

std::map<const SdrMarkView*, EuAnimStep>& lcl_euAnimSteps()
{
    static std::map<const SdrMarkView*, EuAnimStep> aSteps;
    return aSteps;
}

EuAnimStep* lcl_euAnimStepOf(const SdrMarkView& rView)
{
    auto& rAll = lcl_euAnimSteps();
    auto aIt = rAll.find(&rView);
    return aIt == rAll.end() ? nullptr : &aIt->second;
}

// the look of rObj at the step, or of the group it is in (an effect on a group moves, colours, hides its members)
const EuStepLook* lcl_euAnimStepLook(const SdrView& rView, const SdrObject& rObj, const SdrPage& rPage,
                                     const SdrObject*& rpAnimated)
{
    if (g_nEuPreviewPaint) // the slide panel's picture: the slide as it is
        return nullptr;
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    if (!pStep || pStep->pPage != &rPage)
        return nullptr;
    for (const SdrObject* pObj = &rObj; pObj; pObj = pObj->getParentSdrObjectFromSdrObject())
    {
        auto aIt = pStep->aLooks.find(pObj);
        if (aIt != pStep->aLooks.end())
        {
            rpAnimated = pObj;
            return &aIt->second;
        }
    }
    return nullptr;
}

basegfx::B2DHomMatrix lcl_euAnimStepMatrix(const SdrObject& rAnimated, const EuStepLook& rLook)
{
    const ::tools::Rectangle aSnap(rAnimated.GetSnapRect());
    const double fCx = (aSnap.Left() + aSnap.Right()) / 2.0;
    const double fCy = (aSnap.Top() + aSnap.Bottom()) / 2.0;
    basegfx::B2DHomMatrix aMatrix(basegfx::utils::createTranslateB2DHomMatrix(-fCx, -fCy));
    aMatrix.scale(rLook.fScaleX, rLook.fScaleY);
    aMatrix.rotate(basegfx::deg2rad(rLook.fRotate));
    aMatrix.translate(fCx + rLook.fMoveX, fCy + rLook.fMoveY);
    return aMatrix;
}

// rObj drawn from a copy with the look's colours and text (false: drawn as it is)
bool lcl_euAnimStepCopy(const SdrView& rView, const SdrObject& rObj, const EuStepLook& rLook,
                        drawinglayer::primitive2d::Primitive2DContainer& rSeq)
{
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    if (!pStep || !rLook.needsCopy())
        return false;
    const SdrTextObj* pText = DynCastSdrTextObj(&rObj);
    const OutlinerParaObject* pOPO = pText ? pText->GetOutlinerParaObject() : nullptr;
    EuAnimStep::Copy& rCopy = pStep->aCopies[&rObj];
    const SfxItemSet& rItems = rObj.GetMergedItemSet();
    const bool bTextSame = pOPO ? (rCopy.oText && *rCopy.oText == *pOPO) : !rCopy.oText;
    if (!rCopy.xCopy || !bTextSame || !rCopy.oItems || !(*rCopy.oItems == rItems) || rCopy.aLogic != rObj.GetLogicRect()
        || rCopy.nRotate != rObj.GetRotateAngle() || !(rCopy.aLook == rLook))
    {
        if (rCopy.xCopy)
            pStep->aRetired.push_back(rCopy.xCopy);
        SdrModel& rModel = rObj.getSdrModelFromSdrObject();
        rtl::Reference<SdrObject> xCopy = rObj.CloneSdrObject(rModel);
        if (!xCopy)
            return false;
        if (rLook.oFill)
        {
            xCopy->SetMergedItem(XFillStyleItem(drawing::FillStyle_SOLID));
            xCopy->SetMergedItem(XFillColorItem(OUString(), *rLook.oFill));
        }
        if (rLook.oLine)
        {
            xCopy->SetMergedItem(XLineStyleItem(drawing::LineStyle_SOLID));
            xCopy->SetMergedItem(XLineColorItem(OUString(), *rLook.oLine));
        }
        SdrTextObj* pCopyText = DynCastSdrTextObj(xCopy.get());
        if (pOPO && pCopyText)
        {
            std::unique_ptr<SdrOutliner> pOutl = rModel.createOutliner(OutlinerMode::TextObject);
            pOutl->SetText(*pOPO);
            auto aWhole = [&pOutl](sal_Int32 nPara) {
                return ESelection(nPara, 0, nPara, pOutl->GetEditEngine().GetTextLen(nPara));
            };
            for (sal_Int32 nPara = 0; nPara < pOutl->GetParagraphCount(); ++nPara)
            {
                SfxItemSet aChars(pOutl->GetEmptyItemSet());
                std::optional<Color> oChar = rLook.oChar;
                auto aPara = rLook.aParaChar.find(nPara);
                if (aPara != rLook.aParaChar.end())
                    oChar = aPara->second;
                if (oChar)
                    aChars.Put(SvxColorItem(*oChar, EE_CHAR_COLOR));
                if (rLook.oBold)
                    for (sal_uInt16 nWhich : { EE_CHAR_WEIGHT, EE_CHAR_WEIGHT_CJK, EE_CHAR_WEIGHT_CTL })
                        aChars.Put(SvxWeightItem(*rLook.oBold ? WEIGHT_BOLD : WEIGHT_NORMAL, nWhich));
                if (rLook.oItalic)
                    for (sal_uInt16 nWhich : { EE_CHAR_ITALIC, EE_CHAR_ITALIC_CJK, EE_CHAR_ITALIC_CTL })
                        aChars.Put(SvxPostureItem(*rLook.oItalic ? ITALIC_NORMAL : ITALIC_NONE, nWhich));
                if (rLook.oUnderline)
                    aChars.Put(SvxUnderlineItem(*rLook.oUnderline ? LINESTYLE_SINGLE : LINESTYLE_NONE, EE_CHAR_UNDERLINE));
                if (aChars.Count())
                    pOutl->QuickSetAttribs(aChars, aWhole(nPara));
            }
            const Color aNone(ColorTransparency, 0xFF, 0, 0, 0);
            for (sal_Int32 nPara : rLook.aHiddenParas)
            {
                if (nPara < 0 || nPara >= pOutl->GetParagraphCount())
                    continue;
                SfxItemSet aChars(pOutl->GetEmptyItemSet());
                aChars.Put(SvxColorItem(aNone, EE_CHAR_COLOR));
                pOutl->QuickSetAttribs(aChars, aWhole(nPara));
                SvxNumRule aRule(pOutl->GetEditEngine().GetParaAttrib(nPara, EE_PARA_NUMBULLET).GetNumRule());
                for (sal_uInt16 nLevel = 0; nLevel < aRule.GetLevelCount(); ++nLevel)
                {
                    SvxNumberFormat aFormat(aRule.GetLevel(nLevel));
                    aFormat.SetBulletColor(aNone);
                    aRule.SetLevel(nLevel, aFormat);
                }
                SfxItemSet aParaSet(pOutl->GetParaAttribs(nPara));
                aParaSet.Put(SvxNumBulletItem(std::move(aRule), EE_PARA_NUMBULLET));
                pOutl->SetParaAttribs(nPara, aParaSet);
            }
            pCopyText->SetOutlinerParaObject(pOutl->CreateParaObject());
        }
        rCopy.xCopy = std::move(xCopy);
        if (pOPO)
            rCopy.oText = *pOPO;
        else
            rCopy.oText.reset();
        rCopy.oItems.emplace(rItems);
        rCopy.aLogic = rObj.GetLogicRect();
        rCopy.nRotate = rObj.GetRotateAngle();
        rCopy.aLook = rLook;
    }
    rCopy.xCopy->GetViewContact().getViewIndependentPrimitive2DContainer(rSeq);
    return true;
}

// the hit test (svx): an object not shown at the step is not hit; one drawn moved, scaled or turned is hit where
// it is drawn (the point taken back to the object's own place). Only the object's own effects: a group's are
// taken where the group is tested, before its members.
bool lcl_euStepHit(const SdrMarkView& rView, const SdrObject& rObj, Point& rPnt)
{
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    if (!pStep || rObj.getSdrPageFromSdrObject() != pStep->pPage)
        return true;
    auto aIt = pStep->aLooks.find(&rObj);
    if (aIt == pStep->aLooks.end())
        return true;
    const EuStepLook& rLook = aIt->second;
    if (rLook.bHidden)
        return false;
    if (rLook.hasTransform())
    {
        basegfx::B2DHomMatrix aBack(lcl_euAnimStepMatrix(rObj, rLook));
        if (!aBack.invert())
            return false;
        const basegfx::B2DPoint aAt(aBack * basegfx::B2DPoint(rPnt.X(), rPnt.Y()));
        rPnt = Point(basegfx::fround<tools::Long>(aAt.getX()), basegfx::fround<tools::Long>(aAt.getY()));
    }
    return true;
}

bool lcl_euStepMove(SdrEditView& rView, const Size& rSize)
{
    // a copy: the pane hands the step its edits again while it takes this one
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    const std::function<bool(const Size&)> aMove(pStep ? pStep->aEdits.aMove : nullptr);
    return aMove && aMove(rSize);
}

void lcl_euStepInserted(SdrEditView& rView, SdrObject& rObj)
{
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    const std::function<void(SdrObject&)> aInserted(pStep ? pStep->aEdits.aInserted : nullptr);
    if (aInserted && rObj.getSdrPageFromSdrObject() == pStep->pPage)
        aInserted(rObj);
}

bool lcl_euStepAttributes(const SdrMarkView& rView, const SfxItemSet& rSet)
{
    EuAnimStep* pStep = lcl_euAnimStepOf(rView);
    const std::function<bool(const SfxItemSet&)> aAttributes(pStep ? pStep->aEdits.aAttributes : nullptr);
    return aAttributes && aAttributes(rSet);
}

// svx asks only while some view shows a step, and hands over edits only while some view keeps them to a step
void lcl_euStepHooks()
{
    bool bEdits = false;
    for (const auto& rStep : lcl_euAnimSteps())
        bEdits = bEdits || rStep.second.aEdits.aMove || rStep.second.aEdits.aInserted;
    g_pEuStepHit = lcl_euAnimSteps().empty() ? nullptr : &lcl_euStepHit;
    g_pEuStepMove = bEdits ? &lcl_euStepMove : nullptr;
    g_pEuStepInserted = bEdits ? &lcl_euStepInserted : nullptr;
}
}

void euSetAnimStep(View& rView, const SdrPage* pPage, std::map<const SdrObject*, EuStepLook>&& rLooks)
{
    auto& rAll = lcl_euAnimSteps();
    const SdrMarkView* pKey = &rView;
    auto aIt = rAll.find(pKey);
    if (!pPage)
    {
        if (aIt == rAll.end())
            return;
        rAll.erase(aIt);
    }
    else
    {
        if (aIt != rAll.end() && aIt->second.pPage == pPage && aIt->second.aLooks == rLooks)
            return;
        EuAnimStep& rStep = rAll[pKey];
        rStep.pPage = pPage;
        rStep.aLooks = std::move(rLooks);
        rStep.aRetired.clear();
        for (auto& rCopy : rStep.aCopies)
            rStep.aRetired.push_back(rCopy.second.xCopy);
        rStep.aCopies.clear();
    }
    lcl_euStepHooks();
    rView.InvalidateAllWin();
}

void euSetAnimStepEdits(View& rView, EuStepEdits&& rEdits)
{
    if (EuAnimStep* pStep = lcl_euAnimStepOf(rView))
        pStep->aEdits = std::move(rEdits);
    lcl_euStepHooks();
}

namespace {

class ViewRedirector : public sdr::contact::ViewObjectContactRedirector
'''

EU_STEP_DRAW_13E = ("    // euoffice (pass 13e): the slide as it shows at a step of its animations\n"
                    "    if (bDoCreateGeometry && pPageView && !bIsInsidePageObj && !bIsPrinting\n"
                    "        && lcl_euAnimStepPaint(pPageView->GetView(), *pObject, *pSdrPage, rVisitor))\n        return;\n")
EU_STEP_DRAW_13F = r'''    // euoffice (pass 13e, 13f): the slide as it shows at a step of its animations
    const SdrObject* pEuAnimated = nullptr;
    if (const EuStepLook* pEuLook = (bDoCreateGeometry && pPageView && !bIsInsidePageObj && !bIsPrinting)
            ? lcl_euAnimStepLook(pPageView->GetView(), *pObject, *pSdrPage, pEuAnimated) : nullptr)
    {
        if (pEuLook->bHidden)
            return;
        drawinglayer::primitive2d::Primitive2DContainer aSeq;
        if (!lcl_euAnimStepCopy(pPageView->GetView(), *pObject, *pEuLook, aSeq))
            sdr::contact::ViewObjectContactRedirector::createRedirectedPrimitive2DSequence(rOriginal, rDisplayInfo, aSeq);
        if (pEuLook->hasTransform())
            aSeq = drawinglayer::primitive2d::Primitive2DContainer{ new drawinglayer::primitive2d::TransformPrimitive2D(
                lcl_euAnimStepMatrix(*pEuAnimated, *pEuLook), std::move(aSeq)) };
        if (pEuLook->fOpacity < 1.0)
            aSeq = drawinglayer::primitive2d::Primitive2DContainer{ new drawinglayer::primitive2d::UnifiedTransparencePrimitive2D(
                std::move(aSeq), 1.0 - std::max(0.0, pEuLook->fOpacity)) };
        rVisitor.visit(std::move(aSeq));
        return;
    }
'''

edit13f("engine/sd/source/ui/view/sdview.cxx",
     ("pass 13f: the step's looks drawn, the hit test and the edits", EU_STEP_PAINT, EU_STEP_PAINT_13F),
     ("… drawn where the slide editor's objects are drawn", EU_STEP_DRAW_13E, EU_STEP_DRAW_13F),
     ("… a colour given at a step kept to it (Apply only to this step)",
      "bool View::SetAttributes(const SfxItemSet& rSet, bool bReplaceAll, bool /*bSlide*/, bool /*bMaster*/)\n{\n",
      "bool View::SetAttributes(const SfxItemSet& rSet, bool bReplaceAll, bool /*bSlide*/, bool /*bMaster*/)\n{\n"
      "    // euoffice (pass 13f): a fill, line or font colour given to the chosen objects at a step kept to that step\n"
      "    // becomes an emphasis colour effect there (CustomAnimationPane::euStepAttributes)\n"
      "    if (!IsTextEdit() && lcl_euStepAttributes(*this, rSet))\n        return true;\n"),
     ("… its headers", "#include <svx/svdotext.hxx>\n",
      "#include <svx/svdotext.hxx>\n#include <euanimstep.hxx> // euoffice (pass 13f)\n#include <editeng/postitem.hxx>\n"
      "#include <editeng/udlnitem.hxx>\n#include <editeng/wghtitem.hxx>\n#include <svx/xflclit.hxx>\n#include <svx/xlineit0.hxx>\n"
      "#include <svx/xlnclit.hxx>\n#include <drawinglayer/primitive2d/transformprimitive2d.hxx>\n"
      "#include <drawinglayer/primitive2d/unifiedtransparenceprimitive2d.hxx>\n#include <basegfx/numeric/ftools.hxx>\n"
      "#include <algorithm>\n"),
     )

# ---- svx: the hooks ---------------------------------------------------------------------------------------------
edit13f("engine/svx/source/svdraw/svdmrkv.cxx",
     ("pass 13f: the step viewer's hooks (sd sets them while a step is shown)",
      "void SdrMarkView::MarkObj(const tools::Rectangle& rRect, bool bUnmark)\n{\n",
      "// euoffice (pass 13f): sd's step viewer (sd/source/ui/inc/euanimstep.hxx): while a slide is shown at a step of its\n"
      "// animations, the hit test asks it (false: not shown there; the point taken to where the object is drawn), and the\n"
      "// kit's preview paint is counted (the slide panel's pictures are the slide as it is)\n"
      "SVXCORE_DLLPUBLIC bool (*g_pEuStepHit)(const SdrMarkView&, const SdrObject&, Point&) = nullptr;\n"
      "SVXCORE_DLLPUBLIC int g_nEuPreviewPaint = 0;\n\n"
      "void SdrMarkView::MarkObj(const tools::Rectangle& rRect, bool bUnmark)\n{\n"),
     ("… a frame drawn round objects leaves out those not shown at the step",
      "                    if (IsObjMarkable(pObj.get(),pPV))\n                    {\n                        GetMarkedObjectListWriteAccess().InsertEntry(SdrMark(pObj.get(),pPV));\n",
      "                    Point aEuAt; // euoffice (pass 13f)\n"
      "                    if (IsObjMarkable(pObj.get(),pPV) && (!g_pEuStepHit || g_pEuStepHit(*this, *pObj, aEuAt)))\n"
      "                    {\n                        GetMarkedObjectListWriteAccess().InsertEntry(SdrMark(pObj.get(),pPV));\n"),
     ("… a click goes to what is shown at the step",
      "SdrObject* SdrMarkView::CheckSingleSdrObjectHit(const Point& rPnt, sal_uInt16 nTol, SdrObject* pObj, SdrPageView* pPV, SdrSearchOptions nOptions, const SdrLayerIDSet* pMVisLay) const\n{\n    assert(pObj);\n",
      "SdrObject* SdrMarkView::CheckSingleSdrObjectHit(const Point& rPntIn, sal_uInt16 nTol, SdrObject* pObj, SdrPageView* pPV, SdrSearchOptions nOptions, const SdrLayerIDSet* pMVisLay) const\n{\n    assert(pObj);\n"
      "    // euoffice (pass 13f): at a step of the slide's animations an object not shown is not hit (what is beneath is),\n"
      "    // one drawn moved/scaled/turned is hit where it is drawn\n"
      "    Point rPnt(rPntIn);\n"
      "    if (g_pEuStepHit && !g_pEuStepHit(*this, *pObj, rPnt))\n        return nullptr;\n"),
     )

edit13f("engine/svx/source/svdraw/svdedtv1.cxx",
     ("pass 13f: a move at a step kept to that step becomes a motion path there (sd's step viewer)",
      "void SdrEditView::MoveMarkedObj(const Size& rSiz, bool bCopy)\n{\n    const bool bUndo = IsUndoEnabled();\n",
      "// euoffice (pass 13f): set by sd while "
      "\"Apply only to this step\" is on (sd/source/ui/inc/euanimstep.hxx)\n"
      "SVXCORE_DLLPUBLIC bool (*g_pEuStepMove)(SdrEditView&, const Size&) = nullptr;\n\n"
      "void SdrEditView::MoveMarkedObj(const Size& rSiz, bool bCopy)\n{\n"
      "    // euoffice (pass 13f): the move becomes a motion path at the step's click; the objects stay where they are\n"
      "    if (!bCopy && g_pEuStepMove && g_pEuStepMove(*this, rSiz))\n        return;\n"
      "    const bool bUndo = IsUndoEnabled();\n"),
     )

edit13f("engine/svx/source/svdraw/svdedtv.cxx",
     ("pass 13f: an object put on the slide at a step kept to that step appears there (sd's step viewer), one undo step",
      "        EndTextEditCurrentView(bDontDeleteReally);\n        AddUndo(SdrUndoFactory::CreateUndoNewObject(*pObj));\n",
      "        EndTextEditCurrentView(bDontDeleteReally);\n"
      "        if (g_pEuStepInserted) // euoffice (pass 13f)\n        {\n"
      "            std::unique_ptr<SdrUndoAction> pEuNew = SdrUndoFactory::CreateUndoNewObject(*pObj);\n"
      "            BegUndo(pEuNew->GetComment());\n            AddUndo(std::move(pEuNew));\n"
      "            g_pEuStepInserted(*this, *pObj);\n            EndUndo();\n        }\n        else\n"
      "        AddUndo(SdrUndoFactory::CreateUndoNewObject(*pObj));\n"),
     ("… the hook",
      "bool SdrEditView::InsertObjectAtView(SdrObject* pObj, SdrPageView& rPV, SdrInsertFlags nOptions)\n{\n",
      "// euoffice (pass 13f): set by sd while \"Apply only to this step\" is on (sd/source/ui/inc/euanimstep.hxx)\n"
      "SVXCORE_DLLPUBLIC void (*g_pEuStepInserted)(SdrEditView&, SdrObject&) = nullptr;\n\n"
      "bool SdrEditView::InsertObjectAtView(SdrObject* pObj, SdrPageView& rPV, SdrInsertFlags nOptions)\n{\n"),
     )

edit13f("engine/desktop/source/lib/init.cxx",
     ("pass 13f: the slide panel's pictures are the slide as it is, also while the editor shows a step",
      "        doc_paintTile(pThis, aBuffer, nCanvasWidth, nCanvasHeight, nTilePosX, nTilePosY,\n                      nTileWidth, nTileHeight);\n",
      "        {\n            // euoffice (pass 13f): a preview is the slide as it is (sd's step viewer draws the editor only)\n"
      "            struct EuPreview\n            {\n                bool b;\n"
      "                explicit EuPreview(bool bIs) : b(bIs) { if (b) ++g_nEuPreviewPaint; }\n"
      "                ~EuPreview() { if (b) --g_nEuPreviewPaint; }\n            } aEuPreview(bIsPreview);\n"
      "            doc_paintTile(pThis, aBuffer, nCanvasWidth, nCanvasHeight, nTilePosX, nTilePosY,\n"
      "                          nTileWidth, nTileHeight);\n        }\n"),
     ("… the counter (svx's svdmrkv.cxx)",
      "                              bool bIsPreview = false);\n",
      "                              bool bIsPreview = false);\n"
      "extern SVXCORE_DLLPUBLIC int g_nEuPreviewPaint; // euoffice (pass 13f): svx's svdmrkv.cxx\n"),
     )

# ---- the pane: the looks read from the effects, the checkbox, the edits kept to a step --------------------------
EU_STEP_ONLY_UI = '''                <child>
                  <object class="GtkCheckButton" id="eu_step_only">
                    <property name="label" translatable="yes" context="customanimationspanel|eu_step_only">Apply changes only to this step</property>
                    <property name="visible">True</property>
                    <property name="can-focus">True</property>
                    <property name="receives-default">False</property>
                    <property name="draw-indicator">True</property>
                    <property name="tooltip-text" translatable="yes" context="customanimationspanel|eu_step_only|tooltip_text">On: a move, a fill, line or font colour, or a new object at this step becomes an animation at its click. Off: edits apply on every step.</property>
                  </object>
                  <packing>
                    <property name="left-attach">0</property>
                    <property name="top-attach">12</property>
                    <property name="width">3</property>
                  </packing>
                </child>
                <child>
                  <object class="GtkLabel" id="eu_step_what">
'''
edit13f("engine/sd/uiconfig/simpress/ui/customanimationspanel.ui",
     ("pass 13f: Apply changes only to this step, under the stepper",
      "                <child>\n                  <object class=\"GtkLabel\" id=\"eu_step_what\">\n", EU_STEP_ONLY_UI),
     ("… the step's line below it", "                    <property name=\"top-attach\">12</property>\n                    <property name=\"width\">3</property>\n                  </packing>\n                </child>\n                <child>\n                  <object class=\"GtkBox\" id=\"dirspan\">\n",
      "                    <property name=\"top-attach\">13</property>\n                    <property name=\"width\">3</property>\n                  </packing>\n                </child>\n                <child>\n                  <object class=\"GtkBox\" id=\"dirspan\">\n"),
     )

edit13f("engine/sd/source/ui/inc/CustomAnimationPane.hxx",
     ("pass 13f: Apply changes only to this step",
      "    std::unique_ptr<weld::Label> mxEuStepWhat;\n",
      "    std::unique_ptr<weld::Label> mxEuStepWhat;\n"
      "    // euoffice (pass 13f): Apply changes only to this step: edits at a step become animations at its click\n"
      "    std::unique_ptr<weld::CheckButton> mxEuStepOnly;\n    OUString maEuStepNote;\n"
      "    bool euStepEditing() const;\n    ::sd::View* euStepView() const;\n"
      "    CustomAnimationEffectPtr euStepNextClick() const;\n"
      "    void euStepPlace(const CustomAnimationEffectPtr& pEffect, bool bFirst, const CustomAnimationEffectPtr& pNext);\n"
      "    bool euStepMove(const Size& rDelta);\n    bool euStepAttributes(const SfxItemSet& rSet);\n"
      "    void euStepInserted(SdrObject& rObj);\n    void euStepNote(const OUString& rNote);\n"),
     ("… its handler",
      "    DECL_LINK( EuStepHdl, weld::Button&, void ); // euoffice (pass 13e)\n",
      "    DECL_LINK( EuStepHdl, weld::Button&, void ); // euoffice (pass 13e)\n"
      "    DECL_LINK( EuStepOnlyHdl, weld::Toggleable&, void ); // euoffice (pass 13f)\n"),
     ("… the classes it names", "class DrawController;\n", "class DrawController;\nclass View; // euoffice (pass 13f)\n"),
     ("… and these", "namespace sdtools { class EventMultiplexerEvent; }\n",
      "namespace sdtools { class EventMultiplexerEvent; }\nclass SfxItemSet; // euoffice (pass 13f)\nclass SdrObject;\n"),
     )

EU_STEP_LOOKS = r'''
// euoffice (pass 13f): what the show has left of each object after the step's clicks (euanimstep.hxx), read from the
// slide's effects with the show engine's own rules (browser/src/slideshow/engine)
namespace
{
double lcl_euNumber(const Any& rAny, double fDefault)
{
    double f = 0.0;
    if (rAny >>= f)
        return f;
    OUString aText;
    if ((rAny >>= aText) && !aText.trim().isEmpty())
        return aText.trim().toDouble();
    return fDefault;
}

// SMIL's fill as the show resolves it (BaseNode.ts): a node's own, else its parent's; "auto" freezes only a node
// with no duration, end or repeat
bool lcl_euFreezes(const Reference<XAnimationNode>& xNode)
{
    sal_Int16 nFill = xNode->getFill();
    if (nFill == AnimationFill::DEFAULT)
    {
        Reference<XAnimationNode> xParent(xNode->getParent(), UNO_QUERY);
        if (xParent.is())
            return lcl_euFreezes(xParent);
        nFill = AnimationFill::AUTO;
    }
    if (nFill == AnimationFill::AUTO)
    {
        double fNumber = 0.0;
        const bool bTimed = xNode->getDuration() >>= fNumber;
        const Any aRepeat(xNode->getRepeatCount());
        const bool bRepeats = aRepeat.hasValue() && (!(aRepeat >>= fNumber) || fNumber != 1.0);
        return !(bTimed || bRepeats || xNode->getEnd().hasValue());
    }
    return nFill != AnimationFill::REMOVE;
}

// an animation that plays back to where it began (autoreverse on it or on its effect) leaves nothing
bool lcl_euReverses(Reference<XAnimationNode> xNode, const Reference<XAnimationNode>& xEffect)
{
    for (int n = 0; xNode.is() && n < 8; ++n)
    {
        if (xNode->getAutoReverse())
            return true;
        if (xNode == xEffect)
            break;
        xNode.set(xNode->getParent(), UNO_QUERY);
    }
    return false;
}

// the value an animation ends on: its last key value, else To, else By (rBy: a By value, added to what was there)
Any lcl_euEnd(const Reference<XAnimate>& xAnimate, bool& rBy)
{
    rBy = false;
    const Sequence<Any> aValues(xAnimate->getValues());
    if (aValues.hasElements())
        return aValues[aValues.getLength() - 1];
    if (xAnimate->getTo().hasValue())
        return xAnimate->getTo();
    rBy = true;
    return xAnimate->getBy();
}

typedef std::vector<std::pair<CustomAnimationEffectPtr, sal_Int32>> EuStepEffects;

// each main-sequence effect with the click it comes on (0: as the slide starts; "with previous" and "after
// previous" belong to the click before them)
EuStepEffects lcl_euStepEffects(const MainSequencePtr& pSequence, sal_Int32& rClicks)
{
    EuStepEffects aEffects;
    rClicks = 0;
    if (pSequence)
        for (auto aIt = pSequence->getBegin(); aIt != pSequence->getEnd(); ++aIt)
        {
            if ((*aIt)->getNodeType() == EffectNodeType::ON_CLICK)
                ++rClicks;
            aEffects.emplace_back(*aIt, rClicks);
        }
    return aEffects;
}

const SdrObject* lcl_euTargetOf(const CustomAnimationEffectPtr& pEffect, sal_Int32& rPara)
{
    rPara = -1;
    ParagraphTarget aPara;
    Reference<XShape> xShape;
    if (pEffect->getTarget() >>= aPara)
    {
        xShape = aPara.Shape;
        rPara = aPara.Paragraph;
    }
    else
        xShape = pEffect->getTargetShape();
    return SdrObject::getSdrObjectFromXShape(xShape);
}

void lcl_euStepLooks(const EuStepEffects& rEffects, sal_Int32 nStep, const Size& rPage,
                     std::map<const SdrObject*, EuStepLook>& rLooks)
{
    // shown or not after the step: entrances show, exits hide, what first enters starts hidden; "after animation:
    // hide" hides (on the next click for "hide on next animation")
    std::map<std::pair<const SdrObject*, sal_Int32>, bool> aShown;
    for (const auto& [pEffect, nClick] : rEffects)
    {
        sal_Int32 nPara = -1;
        const SdrObject* pObj = lcl_euTargetOf(pEffect, nPara);
        if (!pObj)
            continue;
        const auto aKey = std::make_pair(pObj, nPara);
        const sal_Int16 nClass = pEffect->getPresetClass();
        if (nClass == EffectPresetClass::ENTRANCE || nClass == EffectPresetClass::EXIT)
        {
            if (!aShown.count(aKey))
                aShown[aKey] = nClass == EffectPresetClass::EXIT;
            if (nClick <= nStep)
                aShown[aKey] = nClass == EffectPresetClass::ENTRANCE;
        }
        if (nClick <= nStep && pEffect->hasAfterEffect() && !pEffect->getDimColor().hasValue()
            && (!pEffect->IsAfterEffectOnNext() || nClick < nStep))
            aShown[aKey] = false;
        if (nClick > nStep || nClass == EffectPresetClass::ENTRANCE || nClass == EffectPresetClass::EXIT)
            continue;

        // what an emphasis or a motion path leaves (only what it holds once done)
        EuStepLook& rLook = rLooks[pObj];
        Reference<XEnumerationAccess> xChildren(pEffect->getNode(), UNO_QUERY);
        Reference<XEnumeration> xEnum(xChildren.is() ? xChildren->createEnumeration() : Reference<XEnumeration>());
        while (xEnum.is() && xEnum->hasMoreElements())
        {
            Reference<XAnimate> xAnimate(xEnum->nextElement(), UNO_QUERY);
            if (!xAnimate.is() || !lcl_euFreezes(xAnimate) || lcl_euReverses(xAnimate, pEffect->getNode()))
                continue;
            bool bBy = false;
            const Any aEnd(lcl_euEnd(xAnimate, bBy));
            if (Reference<XAnimateMotion> xMotion{ xAnimate, UNO_QUERY })
            {
                // the centre moves by the path's point times the slide's size (AnimationFactory.ts, PathAnimation)
                OUString aPath;
                basegfx::B2DPolyPolygon aPoly;
                if (nPara < 0 && (xMotion->getPath() >>= aPath)
                    && basegfx::utils::importFromSvgD(aPoly, aPath, true, nullptr) && aPoly.count())
                {
                    const basegfx::B2DPolygon aLast(aPoly.getB2DPolygon(aPoly.count() - 1));
                    if (aLast.count())
                    {
                        const basegfx::B2DPoint aAt(aLast.getB2DPoint(aLast.isClosed() ? 0 : aLast.count() - 1));
                        rLook.fMoveX = aAt.getX() * rPage.Width();
                        rLook.fMoveY = aAt.getY() * rPage.Height();
                    }
                }
                continue;
            }
            const OUString aName(xAnimate->getAttributeName());
            if (Reference<XAnimateTransform> xTransform{ xAnimate, UNO_QUERY })
            {
                if (nPara >= 0)
                    continue;
                if (xTransform->getTransformType() == AnimationTransformType::SCALE)
                {
                    ValuePair aPair;
                    if (aEnd >>= aPair)
                    {
                        const double fX = lcl_euNumber(aPair.First, bBy ? 0.0 : 1.0);
                        const double fY = lcl_euNumber(aPair.Second, bBy ? 0.0 : 1.0);
                        rLook.fScaleX = bBy ? rLook.fScaleX + fX : fX;
                        rLook.fScaleY = bBy ? rLook.fScaleY + fY : fY;
                    }
                }
                else if (xTransform->getTransformType() == AnimationTransformType::ROTATE)
                {
                    const double f = lcl_euNumber(aEnd, 0.0);
                    rLook.fRotate = bBy ? rLook.fRotate + f : f;
                }
                continue;
            }
            if (aName == "Rotate")
            {
                if (nPara < 0)
                {
                    const double f = lcl_euNumber(aEnd, 0.0);
                    rLook.fRotate = bBy ? rLook.fRotate + f : f;
                }
            }
            else if (aName == "Opacity")
            {
                if (nPara < 0 && !bBy)
                    rLook.fOpacity = lcl_euNumber(aEnd, 1.0);
            }
            else if (aName == "FillColor" || aName == "LineColor" || aName == "CharColor")
            {
                sal_Int32 nColor = 0;
                if (bBy || !(aEnd >>= nColor)) // a colour By (Darken, Complementary…) is not drawn
                    continue;
                const Color aColor(ColorTransparency, nColor);
                if (aName == "FillColor")
                {
                    if (nPara < 0)
                        rLook.oFill = aColor;
                }
                else if (aName == "LineColor")
                {
                    if (nPara < 0)
                        rLook.oLine = aColor;
                }
                else if (nPara >= 0)
                    rLook.aParaChar[nPara] = aColor;
                else
                {
                    rLook.oChar = aColor;
                    rLook.aParaChar.clear();
                }
            }
            else if (nPara < 0 && aName == "CharWeight")
            {
                OUString aText;
                rLook.oBold = (aEnd >>= aText) ? aText.equalsIgnoreAsciiCase("bold") : lcl_euNumber(aEnd, 100.0) >= 150.0;
            }
            else if (nPara < 0 && aName == "CharPosture")
            {
                css::awt::FontSlant eSlant = css::awt::FontSlant_NONE;
                OUString aText;
                if (aEnd >>= eSlant)
                    rLook.oItalic = eSlant != css::awt::FontSlant_NONE;
                else if (aEnd >>= aText)
                    rLook.oItalic = aText.equalsIgnoreAsciiCase("italic");
            }
            else if (nPara < 0 && aName == "CharUnderline")
            {
                sal_Int16 nLine = 0;
                if (aEnd >>= nLine)
                    rLook.oUnderline = nLine != 0;
            }
        }
    }
    for (const auto& [aKey, bShown] : aShown)
        if (!bShown)
        {
            if (aKey.second < 0)
                rLooks[aKey.first].bHidden = true;
            else
                rLooks[aKey.first].aHiddenParas.insert(aKey.second);
        }
    std::erase_if(rLooks, [](const auto& rLook) { return rLook.second == EuStepLook(); });
}
}

void CustomAnimationPane::euShowStep()
{
    if (!mxEuStepLabel)
        return;
    ::sd::View* pView = euStepView();
    SdPage* pPage = mxCurrentPage.is() ? SdPage::getImplementation(mxCurrentPage) : nullptr;

    sal_Int32 nClicks = 0;
    const EuStepEffects aEffects(lcl_euStepEffects(mpMainSequence, nClicks));
    if (!pPage || !pView || aEffects.empty())
        mnEuStep = -1;
    mnEuStep = std::min(mnEuStep, nClicks);

    std::map<const SdrObject*, EuStepLook> aLooks;
    OUString aWhat;
    if (mnEuStep >= 0)
    {
        lcl_euStepLooks(aEffects, mnEuStep, pPage->GetSize(), aLooks);
        sal_Int32 nWith = 0;
        for (const auto& [pEffect, nClick] : aEffects)
            if (nClick == mnEuStep)
            {
                if (aWhat.isEmpty())
                    aWhat = lcl_euStepWhat(pEffect);
                else
                    ++nWith;
            }
        if (mnEuStep == 0)
            aWhat = aWhat.isEmpty() ? u"As the slide starts, before the first click"_ustr
                                    : OUString(u"As the slide starts: "_ustr + aWhat);
        else
            aWhat = u"Click "_ustr + OUString::number(mnEuStep) + u": "_ustr + aWhat;
        if (nWith)
            aWhat += u" (and "_ustr + OUString::number(nWith) + (nWith == 1 ? u" more with it)"_ustr : u" more with it)"_ustr);
    }
    if (pView)
    {
        euSetAnimStep(*pView, mnEuStep >= 0 ? pPage : nullptr, std::move(aLooks));
        EuStepEdits aEdits;
        if (euStepEditing())
        {
            aEdits.aMove = [this](const Size& rDelta) { return euStepMove(rDelta); };
            aEdits.aAttributes = [this](const SfxItemSet& rSet) { return euStepAttributes(rSet); };
            aEdits.aInserted = [this](SdrObject& rObj) { euStepInserted(rObj); };
        }
        euSetAnimStepEdits(*pView, std::move(aEdits));
    }

    if (mnEuStep < 0)
        mxEuStepLabel->set_label(u"All visible"_ustr);
    else if (mnEuStep == 0)
        mxEuStepLabel->set_label(u"Start (0 of "_ustr + OUString::number(nClicks) + u")"_ustr);
    else
        mxEuStepLabel->set_label(u"Step "_ustr + OUString::number(mnEuStep) + u" of "_ustr + OUString::number(nClicks));
    const bool bOnly = mxEuStepOnly && mxEuStepOnly->get_active();
    if (mnEuStep < 0)
        aWhat = aEffects.empty() ? OUString()
              : bOnly ? u"Step to a click to keep changes to it; here edits apply on every step."_ustr
                      : u"Step through the clicks to see the slide as the show has it; edits apply as usual."_ustr;
    // the pane's labels show one line of wrapped text: sentences, not lines
    auto aAdd = [&aWhat](const OUString& rMore) {
        aWhat += (aWhat.isEmpty() ? u""_ustr : aWhat.endsWith(u".") ? u" "_ustr : u". "_ustr) + rMore;
    };
    if (mnEuStep >= 0 && bOnly && mnEuStep == 0)
        aAdd(u"At Start, edits apply on every step."_ustr);
    else if (mnEuStep >= 0 && bOnly)
        aAdd(u"Moves, fill/line/font colours and new objects become animations at this click; other edits apply on every step."_ustr);
    if (!maEuStepNote.isEmpty())
        aAdd(maEuStepNote);
    mxEuStepWhat->set_label(aWhat);
    mxEuStepAll->set_sensitive(mnEuStep >= 0);
    mxEuStepPrev->set_sensitive(mnEuStep >= 0);
    mxEuStepNext->set_sensitive(!aEffects.empty() && mnEuStep < nClicks);
    if (mxEuStepOnly)
        mxEuStepOnly->set_sensitive(!aEffects.empty());
}

// ---- euoffice (pass 13f): Apply changes only to this step -------------------------------------------------------
IMPL_LINK_NOARG(CustomAnimationPane, EuStepOnlyHdl, weld::Toggleable&, void)
{
    maEuStepNote.clear();
    euShowStep();
}

::sd::View* CustomAnimationPane::euStepView() const
{
    DrawViewShell* pViewShell = mxView.is() ? dynamic_cast<DrawViewShell*>(
        FrameworkHelper::Instance(mrBase)->GetViewShell(FrameworkHelper::msCenterPaneURL).get()) : nullptr;
    return pViewShell ? pViewShell->GetView() : nullptr;
}

bool CustomAnimationPane::euStepEditing() const
{
    return mxEuStepOnly && mxEuStepOnly->get_active() && mnEuStep >= 1 && mpMainSequence && mxCurrentPage.is();
}

void CustomAnimationPane::euStepNote(const OUString& rNote)
{
    maEuStepNote = rNote;
    euShowStep();
}

// the effect that starts the click after the step (none: the step is the last click)
CustomAnimationEffectPtr CustomAnimationPane::euStepNextClick() const
{
    sal_Int32 nClick = 0;
    for (auto aIt = mpMainSequence->getBegin(); aIt != mpMainSequence->getEnd(); ++aIt)
        if ((*aIt)->getNodeType() == EffectNodeType::ON_CLICK && ++nClick > mnEuStep)
            return *aIt;
    return CustomAnimationEffectPtr();
}

// a new effect at the end of the step's click: after the click's own effects ("after previous"), several together
void CustomAnimationPane::euStepPlace(const CustomAnimationEffectPtr& pEffect, bool bFirst,
                                      const CustomAnimationEffectPtr& pNext)
{
    pEffect->setNodeType(bFirst ? EffectNodeType::AFTER_PREVIOUS : EffectNodeType::WITH_PREVIOUS);
    mpMainSequence->moveToBeforeEffect(pEffect, pNext);
}

static std::vector<SdrObject*> lcl_euChosenOn(::sd::View& rView, const SdPage* pPage)
{
    std::vector<SdrObject*> aObjects;
    const SdrMarkList& rMarks = rView.GetMarkedObjectList();
    for (size_t i = 0; i < rMarks.GetMarkCount(); ++i)
        if (SdrObject* pObj = rMarks.GetMark(i)->GetMarkedSdrObj(); pObj && pObj->getSdrPageFromSdrObject() == pPage)
            aObjects.push_back(pObj);
    return aObjects;
}

// a move at the step: a straight motion path from where the object is at the step to where it was put, at the
// step's click (PowerPoint's own way: paths are relative to the object's place on the slide, which stays)
bool CustomAnimationPane::euStepMove(const Size& rDelta)
{
    ::sd::View* pView = euStepView();
    SdPage* pPage = mxCurrentPage.is() ? SdPage::getImplementation(mxCurrentPage) : nullptr;
    if (!euStepEditing() || !pView || !pPage || (rDelta.Width() == 0 && rDelta.Height() == 0))
        return false;
    const std::vector<SdrObject*> aObjects(lcl_euChosenOn(*pView, pPage));
    const Size aPage(pPage->GetSize());
    if (aObjects.empty() || aPage.Width() <= 0 || aPage.Height() <= 0)
        return false;
    sal_Int32 nClicks = 0;
    std::map<const SdrObject*, EuStepLook> aLooks;
    lcl_euStepLooks(lcl_euStepEffects(mpMainSequence, nClicks), mnEuStep, aPage, aLooks);
    const CustomAnimationEffectPtr pNext(euStepNextClick());

    addUndo();
    {
        MainSequenceRebuildGuard aGuard(mpMainSequence);
        bool bFirst = true;
        for (SdrObject* pObj : aObjects)
        {
            Reference<XShape> xShape(pObj->getUnoShape(), UNO_QUERY);
            if (!xShape.is())
                continue;
            const auto aLook = aLooks.find(pObj);
            const double fX0 = aLook == aLooks.end() ? 0.0 : aLook->second.fMoveX;
            const double fY0 = aLook == aLooks.end() ? 0.0 : aLook->second.fMoveY;
            basegfx::B2DPolygon aLine;
            aLine.append(basegfx::B2DPoint(fX0 / aPage.Width(), fY0 / aPage.Height()));
            aLine.append(basegfx::B2DPoint((fX0 + rDelta.Width()) / aPage.Width(), (fY0 + rDelta.Height()) / aPage.Height()));
            Reference<XTimeContainer> xContainer(ParallelTimeContainer::create(::comphelper::getProcessComponentContext()), UNO_QUERY_THROW);
            Reference<XAnimationNode> xMotion(AnimateMotion::create(::comphelper::getProcessComponentContext()));
            xMotion->setDuration(Any(0.5));
            xMotion->setFill(AnimationFill::HOLD);
            xContainer->appendChild(xMotion);
            auto pEffect = std::make_shared<CustomAnimationEffect>(xContainer);
            pEffect->setTarget(Any(xShape));
            pEffect->setTargetSubItem(ShapeAnimationSubType::AS_WHOLE);
            pEffect->setPresetClassAndId(EffectPresetClass::MOTIONPATH, u"libo-motionpath-polygon"_ustr);
            pEffect->setAcceleration(0.5);
            pEffect->setDecelerate(0.5);
            pEffect->setFill(AnimationFill::HOLD);
            pEffect->setBegin(0.0);
            pEffect->setPath(basegfx::utils::exportToSvgD(basegfx::B2DPolyPolygon(aLine), true, true, true));
            pEffect->setDuration(0.5);
            mpMainSequence->append(pEffect);
            euStepPlace(pEffect, bFirst, pNext);
            bFirst = false;
        }
        mpMainSequence->rebuild();
    }
    mrBase.GetDocShell()->SetModified();
    maEuStepNote = u"Moved at click "_ustr + OUString::number(mnEuStep) + u": kept to this step as a motion path."_ustr;
    updateControls();
    updateMotionPathTags();
    return true;
}

// a fill, line or font colour at the step: PowerPoint's Fill Color / Line Color / Font Color emphasis at its click
bool CustomAnimationPane::euStepAttributes(const SfxItemSet& rSet)
{
    ::sd::View* pView = euStepView();
    SdPage* pPage = mxCurrentPage.is() ? SdPage::getImplementation(mxCurrentPage) : nullptr;
    if (!euStepEditing() || !pView || !pPage)
        return false;
    std::optional<Color> oFill, oLine, oChar;
    bool bOther = false;
    for (SfxItemIter aIter(rSet); !aIter.IsAtEnd(); aIter.Next())
    {
        const sal_uInt16 nWhich = aIter.GetCurWhich();
        const SfxPoolItem* pItem = nullptr;
        if (rSet.GetItemState(nWhich, false, &pItem) != SfxItemState::SET || !pItem)
            continue;
        switch (nWhich)
        {
            case XATTR_FILLCOLOR: oFill = static_cast<const XFillColorItem*>(pItem)->GetColorValue(); break;
            case XATTR_LINECOLOR: oLine = static_cast<const XLineColorItem*>(pItem)->GetColorValue(); break;
            case EE_CHAR_COLOR: oChar = static_cast<const SvxColorItem*>(pItem)->GetValue(); break;
            case XATTR_FILLSTYLE:
                bOther = bOther || static_cast<const XFillStyleItem*>(pItem)->GetValue() != drawing::FillStyle_SOLID;
                break;
            case XATTR_LINESTYLE:
                bOther = bOther || static_cast<const XLineStyleItem*>(pItem)->GetValue() != drawing::LineStyle_SOLID;
                break;
            default: bOther = true; break;
        }
    }
    if (oChar && *oChar == COL_AUTO)
        bOther = true;
    const std::vector<SdrObject*> aObjects(lcl_euChosenOn(*pView, pPage));
    if (aObjects.empty())
        return false;
    if (bOther || (!oFill && !oLine && !oChar))
    {
        euStepNote(u"That change applies on every step: only moves, fill/line/font colours and new objects are kept to a step."_ustr);
        return false;
    }
    const CustomAnimationPresets& rPresets = CustomAnimationPresets::getCustomAnimationPresets();
    const CustomAnimationEffectPtr pNext(euStepNextClick());
    addUndo();
    {
        MainSequenceRebuildGuard aGuard(mpMainSequence);
        bool bFirst = true;
        auto aAdd = [&](const OUString& rPreset, const Color& rColor, const Reference<XShape>& xShape) {
            CustomAnimationPresetPtr pPreset = rPresets.getEffectDescriptor(rPreset);
            CustomAnimationEffectPtr pEffect = pPreset ? mpMainSequence->append(pPreset, Any(xShape), 0.5) : nullptr;
            if (!pEffect)
                return;
            pEffect->setColor(1, Any(sal_Int32(sal_uInt32(rColor.GetRGBColor()))));
            euStepPlace(pEffect, bFirst, pNext);
            bFirst = false;
        };
        for (SdrObject* pObj : aObjects)
        {
            Reference<XShape> xShape(pObj->getUnoShape(), UNO_QUERY);
            if (!xShape.is())
                continue;
            if (oFill)
                aAdd(u"ooo-emphasis-fill-color"_ustr, *oFill, xShape);
            if (oLine)
                aAdd(u"ooo-emphasis-line-color"_ustr, *oLine, xShape);
            const SdrTextObj* pText = DynCastSdrTextObj(pObj);
            if (oChar && pText && pText->HasText())
                aAdd(u"ooo-emphasis-font-color"_ustr, *oChar, xShape);
        }
        mpMainSequence->rebuild();
    }
    mrBase.GetDocShell()->SetModified();
    maEuStepNote = u"Colour at click "_ustr + OUString::number(mnEuStep) + u": kept to this step as a colour change."_ustr;
    updateControls();
    return true;
}

// an object put on the slide at the step appears at its click (PowerPoint's Appear)
void CustomAnimationPane::euStepInserted(SdrObject& rObj)
{
    SdPage* pPage = mxCurrentPage.is() ? SdPage::getImplementation(mxCurrentPage) : nullptr;
    if (!euStepEditing() || !pPage || rObj.getSdrPageFromSdrObject() != pPage)
        return;
    Reference<XShape> xShape(rObj.getUnoShape(), UNO_QUERY);
    CustomAnimationPresetPtr pPreset = CustomAnimationPresets::getCustomAnimationPresets().getEffectDescriptor(u"ooo-entrance-appear"_ustr);
    if (!xShape.is() || !pPreset)
        return;
    const CustomAnimationEffectPtr pNext(euStepNextClick());
    addUndo();
    {
        MainSequenceRebuildGuard aGuard(mpMainSequence);
        if (CustomAnimationEffectPtr pEffect = mpMainSequence->append(pPreset, Any(xShape), -1.0))
            euStepPlace(pEffect, true, pNext);
        mpMainSequence->rebuild();
    }
    mrBase.GetDocShell()->SetModified();
    maEuStepNote = u"Put on the slide at click "_ustr + OUString::number(mnEuStep) + u": it appears there."_ustr;
    updateControls();
}

void CustomAnimationPane::updateControls()
{
'''

_pane13e = EU_STEP_PANE
_i0 = _pane13e.index("void CustomAnimationPane::euShowStep()")
_i1 = _pane13e.index("void CustomAnimationPane::updateControls()\n{\n")
EU_STEP_PANE_13F = (_pane13e[:_i0].replace(
    "\nvoid euSetAnimStep(View& rView, const SdrPage* pPage, std::set<const SdrObject*>&& rHidden,\n"
    "                   std::map<const SdrObject*, std::set<sal_Int32>>&& rParas); // euoffice (pass 13e): sdview.cxx\n", "\n")
    .replace("        ++mnEuStep;\n    euShowStep();\n", "        ++mnEuStep;\n    maEuStepNote.clear(); // euoffice (pass 13f)\n    euShowStep();\n")
    + EU_STEP_LOOKS.lstrip("\n") + _pane13e[_i1 + len("void CustomAnimationPane::updateControls()\n{\n"):])
assert EU_STEP_PANE_13F != _pane13e and "maEuStepNote.clear(); // euoffice (pass 13f)" in EU_STEP_PANE_13F
assert "std::set<const SdrObject*>&& rHidden" not in EU_STEP_PANE_13F

edit13f("engine/sd/source/ui/animations/CustomAnimationPane.cxx",
     ("pass 13f: the looks, the checkbox, the edits kept to a step", EU_STEP_PANE, EU_STEP_PANE_13F),
     ("… the checkbox", "    , mxEuStepWhat(m_xBuilder->weld_label(u\"eu_step_what\"_ustr))\n",
      "    , mxEuStepWhat(m_xBuilder->weld_label(u\"eu_step_what\"_ustr))\n"
      "    , mxEuStepOnly(m_xBuilder->weld_check_button(u\"eu_step_only\"_ustr)) // euoffice (pass 13f)\n"),
     ("… connected", "    mxEuStepNext->connect_clicked(LINK(this, CustomAnimationPane, EuStepHdl));\n",
      "    mxEuStepNext->connect_clicked(LINK(this, CustomAnimationPane, EuStepHdl));\n"
      "    mxEuStepOnly->connect_toggled(LINK(this, CustomAnimationPane, EuStepOnlyHdl)); // euoffice (pass 13f)\n"),
     ("… let go with the pane", "    mxEuStepWhat.reset();\n\n", "    mxEuStepWhat.reset();\n    mxEuStepOnly.reset(); // euoffice (pass 13f)\n\n"),
     ("… its headers", "#include <editeng/outlobj.hxx> // euoffice (pass 13e)\n",
      "#include <editeng/outlobj.hxx> // euoffice (pass 13e)\n#include <euanimstep.hxx> // euoffice (pass 13f)\n"
      "#include <com/sun/star/animations/AnimateMotion.hpp>\n#include <com/sun/star/animations/AnimationFill.hpp>\n"
      "#include <com/sun/star/animations/ValuePair.hpp>\n#include <com/sun/star/animations/XAnimate.hpp>\n"
      "#include <com/sun/star/animations/XAnimateMotion.hpp>\n#include <com/sun/star/animations/XAnimateTransform.hpp>\n"
      "#include <com/sun/star/animations/XTimeContainer.hpp>\n#include <com/sun/star/awt/FontSlant.hpp>\n"
      "#include <com/sun/star/presentation/ShapeAnimationSubType.hpp>\n#include <basegfx/polygon/b2dpolygon.hxx>\n"
      "#include <basegfx/polygon/b2dpolypolygon.hxx>\n#include <basegfx/polygon/b2dpolypolygontools.hxx>\n"
      "#include <editeng/colritem.hxx>\n#include <editeng/eeitem.hxx>\n#include <svl/itemiter.hxx>\n#include <svx/svdmark.hxx>\n"
      "#include <svx/xfillit0.hxx>\n#include <svx/xflclit.hxx>\n#include <svx/xlineit0.hxx>\n#include <svx/xlnclit.hxx>\n"
      "#include <optional>\n"),
     )
