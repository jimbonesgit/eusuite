"""What euoffice's two apply scripts share (euoffice/CLAUDE.md: the one rule).

Not run by itself: android/apply.py and desktop/apply.py import it.

  - IDENTITY: the name, app id and vendor line handed to Collabora's own
    configure switches (--with-app-name, --with-app-package-name,
    --with-vendor, --with-info-url, --with-app-branding). Those switches are
    upstream's supported way to brand a build, so most of euoffice's layer is
    configure arguments and the branding folder, not edits.
  - Tree: a named edit of an upstream file always starts from upstream's own
    text (git HEAD of the tree at its release tag), never from whatever is on
    disk, so laying the layer twice is the same as laying it once, and a file
    is only rewritten when its content changes (no needless rebuild).
  - Every edit names the exact text it expects and stops the whole run when a
    release moved it: mend that one edit, nothing else.
"""
import os, shutil, subprocess, sys

import layer_use
import layer_mouse
import layer_show

HERE = os.path.dirname(os.path.abspath(__file__))
BRANDING = os.path.join(HERE, "branding")

NAME = "euoffice"
APP_ID = "com.eumeter.euoffice"
# What About says ("This release was supplied by …"): true, and naming what it is built on
# is the descriptive use both trademark policies allow (docs/EUOFFICE.md §Trademarks).
VENDOR = "the eu family (built on Collabora Office, LibreOffice technology)"
INFO_URL = "https://www.collaboraoffice.com/"

# The interface languages built (Jim, 2026-11-20: "English, French, Japanese, German").
# To add one: put its code here (LibreOffice's codes: "es", "pt-BR", "zh-CN" …), rerun fetch.sh
# (it adds the language's translations), rebuild. Spelling, hyphenation and thesaurus follow
# docs/EUOFFICE.md §9.
LANGS = ["en-US", "fr", "ja", "de"]
# Collabora's translations (a separate repository), the branch matching the pinned release.
TRANSLATIONS = "https://gerrit.collaboraoffice.com/translations"
TRANSLATIONS_BRANCH = "distro/collabora/co-26.04"
# The engine's layer files and the fonts euoffice adds (docs/EUOFFICE.md §5).
ENGINE_XCD = os.path.join(HERE, "engine", "euoffice.xcd")
FONT_FILES = ["Gelasio-Regular.ttf", "Gelasio-Bold.ttf", "Gelasio-Italic.ttf", "Gelasio-BoldItalic.ttf",
              "selawk.ttf", "selawkb.ttf", "selawkl.ttf", "selawksb.ttf", "selawksl.ttf"]
# The widths of Century Gothic, Book Antiqua/Palatino, Bookman, Century Schoolbook, Monotype Corsiva
# (TeX Gyre, GUST licence; docs/EUOFFICE.md §17.3). About 2.9 MB.
FONT_FILES += [f"texgyre{f}-{s}.otf" for f in ("adventor", "pagella", "bonum", "schola")
               for s in ("regular", "bold", "italic", "bolditalic")] + ["texgyrechorus-mediumitalic.otf"]

# "The preferred font first; when it isn't installed, the closest" (Jim 2026-11-21): fontconfig
# aliases appended to the engine's own fc_local.snippet (docs/EUOFFICE.md §5.3). The engine's
# replacement table cannot do it in the apps: it is read only by the full office's start-up (not
# by the apps' engine kit), and only its "Always" rows are ever applied.
FONT_ALIASES = os.path.join(HERE, "engine", "fc_euoffice.snippet")
ENGINE_FC_SNIPPET = "engine/postprocess/fontconfig/fc_local.snippet"


def lay_font_aliases(t):
    """PATCH (both trees): euoffice's font aliases after upstream's fontconfig snippet."""
    t.write(ENGINE_FC_SNIPPET, t.upstream(ENGINE_FC_SNIPPET).rstrip("\n") + "\n\n"
            + open(FONT_ALIASES, encoding="utf-8").read())


# "Simple Markup" (Jim 2026-11-21: yes to trying it; docs/EUOFFICE.md §14.1): the engine's hidden
# view of tracked changes ("View Changes › Hidden": the final text, editable, recording on) keeps
# its change bars in the margin, the way Word's Simple Markup does. Upstream switches the bars off
# whenever the changes are hidden — that one condition in SwTextFrame::PaintExtraData. Dropping it
# alone would draw nothing: in the hidden view the line layout never records a change
# (SwRedlineItr::CheckLine answers only when changes are shown), so the bar asks the change table
# itself which lines a change touches. A deletion is not laid out in that view; it is a point
# between two characters, and its bar lands on the line whose text it followed (a deletion between
# two lines: the upper one; at a paragraph's start: its first line; at its end: its last).
# Printing and PDF export of the hidden view stay clean, as upstream's.
ENGINE_FRMPAINT = "engine/sw/source/core/text/frmpaint.cxx"
SIMPLE_MARKUP_HELPER = '''// euoffice (Simple Markup, docs/EUOFFICE.md §14.1): in the hidden view the line layout records no
// change (SwRedlineItr::CheckLine answers only when changes are shown), so the change bar asks the
// change table: does a change touch this line's text? A deletion is not laid out there; it counts
// on the line whose text it followed, on the first line at a paragraph's start, the last at its end.
static bool lcl_EuofficeLineHasChange(const SwTextFrame& rFrame, const IDocumentRedlineAccess& rIDRA,
                                      TextFrameIndex const nLineStart, TextFrameIndex const nLineEnd)
{
    SwPosition const aStart(rFrame.MapViewToModelPos(nLineStart));
    SwPosition const aEnd(rFrame.MapViewToModelPos(nLineEnd));
    SwRedlineTable::size_type n = rIDRA.GetRedlinePos(aStart.GetNode(), RedlineType::Any);
    if (n == SwRedlineTable::npos)
        n = rIDRA.GetRedlinePos(aEnd.GetNode(), RedlineType::Any);
    if (n == SwRedlineTable::npos)
        return false;
    bool const bFirst = !rFrame.IsFollow() && nLineStart == TextFrameIndex(0);
    bool const bLast = !rFrame.HasFollow() && sal_Int32(nLineEnd) >= rFrame.GetText().getLength();
    const SwRedlineTable& rTable = rIDRA.GetRedlineTable();
    for (; n < rTable.size(); ++n)
    {
        auto const [pStart, pEnd] = rTable[n]->StartEnd();
        if (bLast ? aEnd < *pStart : aEnd <= *pStart)
            break; // sorted by start: no later change touches this line
        if (bFirst ? aStart <= *pEnd : aStart < *pEnd)
            return true;
    }
    return false;
}

'''


# ── Citations that Zotero in Word can find again (2026-12-15; docs/EUOFFICE.md §4.3) ──
ENGINE_DOCX_ATTRIBUTES = "engine/sw/source/filter/ww8/docxattributeoutput.cxx"
JS_ZOTERO = "browser/src/control/Control.Zotero.js"


def lay_citation_fields(t, also=()):
    """PATCH (both trees, one engine file and one script): citations stay live for people with Zotero in Word.

    Zotero's Word plugins (Windows and Mac) look for a field whose code holds " ADDIN ZOTERO_", with the
    space in front; the engine takes a field's outer spaces away when it reads a .docx. And Zotero ties a
    citation to a work only by an address of the form http://zotero.org/users/<number>/items/<key>; the
    plugin wrote the web API's and the website's. [also]: a tree's further edits of the same script."""
    t.patch(ENGINE_DOCX_ATTRIBUTES, [
        ("citations: the field's code as Zotero's Word plugins look for it",
         '    m_pSerializer->startElementNS(XML_w, nTextToken, FSNS(XML_xml, XML_space), "preserve");\n'
         "    m_pSerializer->writeEscaped( rCmd );\n"
         "    m_pSerializer->endElementNS( XML_w, nTextToken );\n",
         '    m_pSerializer->startElementNS(XML_w, nTextToken, FSNS(XML_xml, XML_space), "preserve");\n'
         "    // euoffice: the import trims the code; Zotero in Word searches for \" ADDIN ZOTERO_\" and \" CSL_\"\n"
         "    if (o3tl::starts_with(sCmd, u\"ADDIN ZOTERO_\") || o3tl::starts_with(sCmd, u\"ADDIN CSL_CITATION\"))\n"
         '        m_pSerializer->writeEscaped( Concat2View(OUString::Concat(u" ") + sCmd + u" ") );\n'
         "    else\n"
         "        m_pSerializer->writeEscaped( rCmd );\n"
         "    m_pSerializer->endElementNS( XML_w, nTextToken );\n"),
    ])
    t.patch(JS_ZOTERO, [
        ("citations: a work's address as Zotero itself writes it",
         "\tgetCitationJSONString: function(items) {\n",
         "\t// euoffice: the one form by which Zotero finds the work again; null when it cannot be told\n"
         "\tzoteroAddress: function(item) {\n"
         "\t\tvar id = item.csljson ? String(item.csljson.id) : '';\n"
         "\t\tvar said = id.match(/^https?:\\/\\/(?:www\\.)?zotero\\.org\\/((?:users|groups)\\/(?:local\\/)?\\w+)\\/items\\/(\\w+)$/);\n"
         "\t\tif (said)\n"
         "\t\t\treturn 'http://zotero.org/' + said[1] + '/items/' + said[2];\n"
         "\t\tif (item.library && item.library.id && item.key)\n"
         "\t\t\treturn 'http://zotero.org/' + (item.library.type === 'group' ? 'groups/' : 'users/') + item.library.id + '/items/' + item.key;\n"
         "\t\treturn null;\n"
         "\t},\n"
         "\n"
         "\tgetCitationJSONString: function(items) {\n"
         "\t\tvar that = this;\n"),
        ("citations: the address is written",
         "\t\t\t\turis: Object.keys(item['links']).map(function(link) {return item['links'][link]['href'];}),\n",
         "\t\t\t\turis: that.zoteroAddress(item) ? [that.zoteroAddress(item)]\n"
         "\t\t\t\t\t: Object.keys(item['links']).map(function(link) {return item['links'][link]['href'];}),\n"),
        ("citations: a body citation's note number is the number 0",
         "\t\t\tnoteIndex: '0'\n",
         "\t\t\tnoteIndex: 0\n"),
    ] + list(also))


def lay_simple_markup(t):
    """PATCH (both trees, an engine change): the hidden view of tracked changes keeps its change bars."""
    t.patch(ENGINE_FRMPAINT, [
        ("simple markup: the line test",
         "void SwTextFrame::PaintExtraData( const SwRect &rRect ) const\n{\n",
         SIMPLE_MARKUP_HELPER + "void SwTextFrame::PaintExtraData( const SwRect &rRect ) const\n{\n"),
        ("simple markup: bars stay on in the hidden view (on screen)",
         "    if (eHor != text::HoriOrientation::NONE\n"
         "        && !bWordSpacingIndicator\n"
         "        && (!IDocumentRedlineAccess::IsShowChanges(rIDRA.GetRedlineFlags())\n"
         "            || getRootFrame()->IsHideRedlines()))\n",
         "    // euoffice (Simple Markup): the hidden view keeps its change bars on screen; printed or\n"
         "    // exported as PDF it stays clean, as upstream's\n"
         "    bool const bEuofficeBars = getRootFrame()->IsHideRedlines()\n"
         "        && !pSh->GetViewOptions()->IsPDFExport() && !pSh->GetViewOptions()->IsPrinting();\n"
         "    if (eHor != text::HoriOrientation::NONE\n"
         "        && !bWordSpacingIndicator\n"
         "        && (!IDocumentRedlineAccess::IsShowChanges(rIDRA.GetRedlineFlags())\n"
         "            || (getRootFrame()->IsHideRedlines() && !bEuofficeBars)))\n"),
        ("simple markup: which lines carry a bar in the hidden view",
         "                bool bRed = bRedLine && aLine.GetCurr()->HasRedline();\n",
         "                bool bRed = bRedLine && (aLine.GetCurr()->HasRedline() // euoffice: Simple Markup\n"
         "                    || (bEuofficeBars && lcl_EuofficeLineHasChange(*this, rIDRA,\n"
         "                                                                  aLine.GetStart(), aLine.GetEnd())));\n"),
    ])


def _reordered(name, lines, order, joint=""):
    """One edit that only MOVES upstream's own lines: `lines` as upstream has them, one after the
    other (joined by `joint`), and the order they are put in."""
    return (name, joint.join(lines), joint.join(lines[i] for i in order))


def lay_office_first(t):
    """PATCH (both trees): Word / Excel / PowerPoint come first wherever the editor lists the formats
    to save or export in (Jim 2026-11-23: "I said prefer ms formats standard office but still
    preferring like odf"). Upstream lists ODF first everywhere. Lines are moved, none is changed or
    dropped: ODF stays in every list, and a document still saves in its own format."""
    m = "\t\t\t\t\t{name: _('%s'), id: 'saveas-%s', type: 'action'},\n"
    t.patch("browser/src/control/Control.Menubar.ts", [
        _reordered("save as (menu bar): Word first",
                   [m % ("ODF text document (.odt)", "odt"), m % ("Word 2003 Document (.doc)", "doc"),
                    m % ("Word Document (.docx)", "docx")], (2, 1, 0)),
        _reordered("save as (menu bar): Excel first",
                   [m % ("ODF spreadsheet (.ods)", "ods"), m % ("Excel 2003 Spreadsheet (.xls)", "xls"),
                    m % ("Excel Spreadsheet (.xlsx)", "xlsx")], (2, 1, 0)),
        _reordered("save as (menu bar): PowerPoint first",
                   [m % ("ODF presentation (.odp)", "odp"), m % ("PowerPoint 2003 Presentation (.ppt)", "ppt"),
                    m % ("PowerPoint Presentation (.pptx)", "pptx")], (2, 1, 0)),
    ])
    e = "\t\t\tmakeExportFormat('%s', _('%s')),\n"
    t.patch("browser/src/app/ExportFormats.ts", [
        _reordered("export as: Word first",
                   [e % ("odt", "ODF text document (.odt)"), e % ("doc", "Word 2003 Document (.doc)"),
                    e % ("docx", "Word Document (.docx)")], (2, 1, 0)),
        _reordered("export as: Excel first",
                   [e % ("ods", "ODF spreadsheet (.ods)"), e % ("xls", "Excel 2003 Spreadsheet (.xls)"),
                    e % ("xlsx", "Excel Spreadsheet (.xlsx)")], (2, 1, 0)),
        _reordered("export as: PowerPoint first",
                   [e % ("odp", "ODF presentation (.odp)"), e % ("ppt", "PowerPoint 2003 Presentation (.ppt)"),
                    e % ("pptx", "PowerPoint Presentation (.pptx)")], (2, 1, 0)),
    ])
    n = "\t\t\t\t\t'action': 'saveas-%s',\n\t\t\t\t\t'text': _('%s')\n"
    between = "\t\t\t\t},\n\t\t\t\t{\n"
    t.patch("browser/src/control/Control.NotebookbarBuilder.js", [
        _reordered("save as (toolbar): Word first",
                   [n % ("odt", "ODF text document (.odt)"), n % ("rtf", "Rich Text (.rtf)"),
                    n % ("docx", "Word Document (.docx)"), n % ("doc", "Word 2003 Document (.doc)")], (2, 3, 0, 1), between),
        _reordered("save as (toolbar): Excel first",
                   [n % ("ods", "ODF spreadsheet (.ods)"), n % ("xlsx", "Excel Spreadsheet (.xlsx)"),
                    n % ("xls", "Excel 2003 Spreadsheet (.xls)")], (1, 2, 0), between),
        _reordered("save as (toolbar): PowerPoint first",
                   [n % ("odp", "ODF presentation (.odp)"), n % ("pptx", "PowerPoint Presentation (.pptx)"),
                    n % ("ppt", "PowerPoint 2003 Presentation (.ppt)")], (1, 2, 0), between),
    ])


def lay_excel_enter(t):
    """PATCH (both trees, the editor's JavaScript; research item 12, 2026-11-23): Excel's two Enter
    keys in a sheet. Alt+Enter starts a new line in the cell, Ctrl+Enter fills the selected cells
    with what was typed. The engine has them the other way round (sc ScInputHandler::KeyInput,
    fixed in its code, not in the key table), so the editor swaps the two modifiers before the key
    goes to the engine. Text documents and slides are untouched."""
    t.patch("browser/src/map/handler/Map.Keyboard.js", [
        ("sheets: Alt+Enter is a new line in the cell, Ctrl+Enter fills the selection (Excel)",
         "\t\tvar DEFAULT =0;\n\t\t//var MAC=1; use this when you encounter a MAC value\n",
         "\t\t// euoffice: Excel's Enter keys in a sheet. The engine reads Ctrl+Enter as a new line in\n"
         "\t\t// the cell and Alt+Enter as \"fill the selection\"; Excel has them the other way round.\n"
         "\t\tif (keyCode === this.keyCodes.enter && docLayer && docLayer._docType === 'spreadsheet') {\n"
         "\t\t\tif (this.modifier === app.UNOModifier.ALT)\n"
         "\t\t\t\tthis.modifier = app.UNOModifier.CTRL;\n"
         "\t\t\telse if (this.modifier === app.UNOModifier.CTRL)\n"
         "\t\t\t\tthis.modifier = app.UNOModifier.ALT;\n"
         "\t\t}\n\n"
         "\t\tvar DEFAULT =0;\n\t\t//var MAC=1; use this when you encounter a MAC value\n"),
    ] + SLIDE_PANEL_KEY_EDITS)  # and the slide panel's keys (lay_slide_panel)


def lay_eu_colours(t):
    """PATCH (both trees, the editor's TypeScript; Jim 2026-11-23: "loading bars and stuff are eu
    theme not collabora"): the spinner shown while a document loads is drawn on a canvas, in a grey
    named in code, so branding.css cannot reach it. It takes the accent branding.css sets
    (--color-primary: amber), upstream's grey only where none is set."""
    t.patch("browser/src/app/LOUtil.ts", [
        ("the loading spinner in the family's accent",
         "\t\tcontext.strokeStyle = 'grey';\n",
         "\t\t// euoffice: the family's accent (branding.css), else upstream's grey\n"
         "\t\tcontext.strokeStyle =\n"
         "\t\t\tgetComputedStyle(spinnerCanvas)\n"
         "\t\t\t\t.getPropertyValue('--color-primary')\n"
         "\t\t\t\t.trim() || 'grey';\n"),
    ])


def lay_office_keys(t):
    """PATCH (both trees, the editor's JavaScript; research item 13, 2026-11-23): Office's keys the
    editor's own key table decides (the engine never sees them).
    - F12 is Save As, as in Word, Excel and PowerPoint (upstream gives it only to German, whose
      office uses it so). The engine's own F12 (numbering on in Writer: still on Ctrl+Shift+7 and
      the toolbar; Group in Calc: still in the Data menu) gives way to Office's.
    - Ctrl+Shift+N in a text document applies the Normal style (Word's key; Normal is the engine's
      "Standard", which a .docx's Normal is read as). Upstream swallows Ctrl+Shift+N everywhere so
      a browser opens no window; it still does in sheets and slides. Two rows matching one key
      would make the table throw, so the swallowing row now steps aside for text documents."""
    t.patch("browser/src/map/handler/Map.KeyboardShortcuts.ts", [
        ("F12 is Save As in every language (Office)",
         "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL, key: 's', dispatchAction: 'save', dispatchData: 'keyboard' }),\n",
         "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL, key: 's', dispatchAction: 'save', dispatchData: 'keyboard' }),\n"
         "    new ShortcutDescriptor({ eventType: 'keydown', key: 'F12', dispatchAction: 'saveas' }), // euoffice: Office's Save As key\n"),
        ("Ctrl+Shift+N is the Normal style in text documents (Word)",
         "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'N' }),\n",
         "    // euoffice: Word's Ctrl+Shift+N = Normal style in text documents; elsewhere still swallowed\n"
         "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'N',\n"
         "        condition: () => !(app.map && app.map._docLayer && app.map._docLayer._docType === 'text') }),\n"
         "    new ShortcutDescriptor({ docType: 'text', eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'N',\n"
         "        unoAction: '.uno:StyleApply?Style:string=Standard&FamilyName:string=ParagraphStyles' }),\n"),
    ] + layer_use.KEY_EDITS)


def lay_blank_office(t, where):
    """The blank documents a new document is a copy of (Jim 2026-11-23: "presentation defaults are
    wack, like body slides dont have large textbox and bullet points by default"; Microsoft formats
    first). where: {"docx": path, "xlsx": path, "pptx": path} inside the tree. The presentation is
    ours, whole; the document and the sheet are upstream's blanks with named edits
    (euoffice/templates/blank_office.py says what and why). A path that is upstream's own file (the
    phone's android/templates/untitled.*) is replaced whole, which is a patch: named here."""
    sys.path.insert(0, os.path.join(HERE, "templates"))
    import blank_office
    made = {"docx": blank_office.document(blank_office.upstream_blank(t.src, "docx")),
            "xlsx": blank_office.spreadsheet(blank_office.upstream_blank(t.src, "xlsx")),
            "pptx": blank_office.presentation(),
            # the paper of a new document follows the locale (2026-11-23): the blanks are A4, and
            # their Letter twins sit beside them for the places that use Letter (docs/EUOFFICE.md §16)
            "docx-letter": blank_office.document(blank_office.upstream_blank(t.src, "docx"), letter=True),
            "xlsx-letter": blank_office.spreadsheet(blank_office.upstream_blank(t.src, "xlsx"), letter=True)}
    for kind, rel in where.items():
        t.write_bytes(rel, made[kind])


ENGINE_BUILD_TOOLS = "engine/solenv/gbuild/extensions/pre_BuildTools.mk"


# PPTX fidelity (docs/EUOFFICE.md §17; Jim 2026-11-23: engine patches for fidelity approved;
# "decided by the lead, for fidelity" for the open questions). One t.patch per engine file, every edit
# named after the §17.5 item it lays. None of them is compiled until the next engine build.
ENGINE_VIEWSHE3 = "engine/sd/source/ui/view/viewshe3.cxx"
ENGINE_FONTCACHE = "engine/vcl/source/font/fontcache.cxx"
ENGINE_SLIDEPERSIST = "engine/oox/source/ppt/slidepersist.cxx"
ENGINE_PPTSHAPE = "engine/oox/source/ppt/pptshape.cxx"
ENGINE_TEXTLISTSTYLE_HXX = "engine/oox/inc/drawingml/textliststyle.hxx"
ENGINE_TEXTLISTSTYLE = "engine/oox/source/drawingml/textliststyle.cxx"
ENGINE_DRAWINGML = "engine/oox/source/export/drawingml.cxx"
ENGINE_DRAWINGML_HXX = "engine/include/oox/export/drawingml.hxx"
ENGINE_PPTX_EXPORT = "engine/sd/source/filter/eppt/pptx-epptooxml.cxx"

# §17.5 item 4: after a PowerPoint title slide, the new slide takes the deck's "Title and Content"
# layout. The import makes each layout a master, in the deck's order, and marks each with its
# layout type (the master's "SlideLayout", which the PPTX export reads back too).
VIEWSHE3_AFTER_TITLE = """    // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 4): after the title slide of a PowerPoint
    // deck the new slide takes the deck's "Title and Content" layout, as in PowerPoint. The import
    // makes each layout a master, in the deck's order, marked with its layout type: the first
    // "Title and Content" master after the title slide's, before the next title layout.
    if (pNewPage && bEuofficeAfterTitle && pPage != nullptr && ePageKind == PageKind::Standard
        && (nSId == SID_INSERTPAGE || nSId == SID_INSERTPAGE_QUICK) && pPage->TRG_HasMasterPage())
    {
        auto lcl_SlideLayout = [](SdPage* pMaster) {
            sal_Int32 nLayout = -1; // pass 13b: the property is a long; a short took nothing (item 4 never acted)
            cpo::uno::Reference<css::beans::XPropertySet> xMaster(
                cppu::getXWeak(pMaster->getUnoPage().get()), cpo::uno::UNO_QUERY);
            if (xMaster.is())
                xMaster->getPropertyValue(u"SlideLayout"_ustr) >>= nLayout;
            return nLayout;
        };
        SdPage* pTitleMaster = static_cast<SdPage*>(&pPage->TRG_GetMasterPage());
        SdPage* pFound = nullptr;
        if (lcl_SlideLayout(pTitleMaster) == AUTOLAYOUT_TITLE)
        {
            sal_uInt16 const nMasters = pDocument->GetMasterSdPageCount(PageKind::Standard);
            bool bAfter = false;
            for (sal_uInt16 i = 0; i < nMasters && !pFound; ++i)
            {
                SdPage* pMaster = pDocument->GetMasterSdPage(i, PageKind::Standard);
                if (pMaster == pTitleMaster)
                    bAfter = true;
                else if (bAfter)
                {
                    sal_Int16 const nLayout = lcl_SlideLayout(pMaster);
                    if (nLayout == AUTOLAYOUT_TITLE)
                        break;
                    if (nLayout == AUTOLAYOUT_OBJ || nLayout == AUTOLAYOUT_TITLE_CONTENT)
                        pFound = pMaster;
                }
            }
        }
        if (pFound)
        {
            pNewPage->ChangeMasterPage(*pFound);
            pNewPage->SetLayoutName(pFound->GetLayoutName());
            SdPage* pNewNotes = pDocument->GetSdPage(nNewPageIndex, PageKind::Notes);
            SdPage* pNotesMaster = static_cast<SdPage*>(pDocument->GetMasterPage(pFound->GetPageNum() + 1));
            if (pNewNotes && pNotesMaster)
            {
                pNewNotes->TRG_ClearMasterPage();
                pNewNotes->TRG_SetMasterPage(*pNotesMaster);
                pNewNotes->SetLayoutName(pFound->GetLayoutName());
            }
            pNewPage->SetAutoLayout(AUTOLAYOUT_TITLE_CONTENT, true);
        }
    }

"""

# §17.5 item 3: the bullets of the master's levels reach the outline numbering rules.
TEXTLISTSTYLE_BULLETS = """        if (pBulletFilter && rLevel.getBulletList().is())
        {
            // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 3): the level's bullet too, its
            // character, font, colour and size (100 % when the file names none, as in PowerPoint)
            PropertyMap aBulletMap;
            rLevel.getBulletList().pushToPropMap(pBulletFilter, aBulletMap);
            if (!aBulletMap.hasProperty(PROP_BulletRelSize))
                aBulletMap.setProperty<sal_Int16>(PROP_BulletRelSize, 100);
            const uno::Sequence<beans::PropertyValue> aBullet = aBulletMap.makePropertyValueSequence();
            for (const beans::PropertyValue& rValue : aBullet)
                aMap[rValue.Name] = rValue.Value;
            bChanged = true;
        }

"""

SLIDEPERSIST_BULLETS = """                                    // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 3): the bullets
                                    // of the master's levels reach the numbering rules, which outline1
                                    // holds for all nine levels, so a new slide shows the deck's bullets
                                    Reference< beans::XPropertySet > xOutline1( xFamilies->getByName( aStyle ), UNO_QUERY );
                                    Reference< container::XIndexReplace > xNumRules;
                                    if ( xOutline1.is()
                                        && ( xOutline1->getPropertyValue( u"NumberingRules"_ustr ) >>= xNumRules )
                                        && xNumRules.is() )
                                    {
                                        oox::drawingml::TextListStyle aBodyStyle;
                                        aBodyStyle.apply( *maDefaultTextStylePtr );
                                        aBodyStyle.apply( *pTextListStylePtr );
                                        aBodyStyle.pushToNumberingRules( xNumRules, std::nullopt, &rFilterBase );
                                        xOutline1->setPropertyValue( u"NumberingRules"_ustr, Any( xNumRules ) );
                                    }
"""

# Lead's decision (c), 2026-11-23: on save a font keeps the name the deck had (Helvetica, Times,
# Courier stay); only the free metric twins are written as the Office font they stand in for.
DRAWINGML_FREE_TWIN = """// euoffice (PPTX fidelity, docs/EUOFFICE.md §17.6 question 3, decided by the lead): on save a font
// keeps the name the deck had (Helvetica, Times, Courier stay as they are, where upstream wrote Arial,
// Times New Roman, Courier New); only the free metric twins the engine carries are written as the
// Office font they stand in for (Liberation Sans as Arial, Carlito as Calibri ...).
static bool lcl_EuofficeIsFreeTwin(std::u16string_view rName)
{
    OUString const aName = GetEnglishSearchFontName(rName);
    return aName.startsWith("liberation") || aName == "carlito" || aName == "caladea"
        || aName == "arimo" || aName == "cousine" || aName == "tinos";
}

"""

# §17.5 item 7: the master's text styles with their spacing and bullets.
PPTX_TEXT_STYLE_LEVEL = """        // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 7): the level's line spacing, the space
        // before and after it and its bullet too, so that a slide added in PowerPoint to a deck saved
        // here looks like the deck's own slides
        float fCharHeight = 18.0;
        xStyle->getPropertyValue(u"CharHeight"_ustr) >>= fCharHeight;
        css::style::LineSpacing aLineSpacing;
        if (xStyle->getPropertyValue(u"ParaLineSpacing"_ustr) >>= aLineSpacing)
        {
            pFS->startElementNS(XML_a, XML_lnSpc);
            aDML.WriteLinespacing(aLineSpacing, fCharHeight);
            pFS->endElementNS(XML_a, XML_lnSpc);
        }
        auto writeSpace = [&pFS, &xStyle](const OUString& rName, sal_Int32 nToken) {
            sal_Int32 nSpace = 0;
            xStyle->getPropertyValue(rName) >>= nSpace;
            pFS->startElementNS(XML_a, nToken);
            pFS->singleElementNS(XML_a, XML_spcPts, XML_val,
                                 OString::number(std::lround(o3tl::convert(
                                     double(nSpace), o3tl::Length::mm100, o3tl::Length::pt) * 100)));
            pFS->endElementNS(XML_a, nToken);
        };
        writeSpace(u"ParaTopMargin"_ustr, XML_spcBef);
        writeSpace(u"ParaBottomMargin"_ustr, XML_spcAft);
        if (nOutlineLevel >= 0)
            aDML.WriteParagraphNumbering(xStyle, fCharHeight, nOutlineLevel);
        else
            pFS->singleElementNS(XML_a, XML_buNone);
"""


def lay_pptx_fidelity(t):
    """PATCH (both trees): the engine edits for PPTX fidelity, each from upstream's text."""
    # item 4 (new slide after a title slide) and the PPTX `obj` layout (laid 2026-11-23, 1 line)
    t.patch(ENGINE_VIEWSHE3, [
        ("item 4: includes",
         "#include <xmloff/autolayout.hxx>\n",
         "#include <xmloff/autolayout.hxx>\n"
         "#include <com/sun/star/beans/XPropertySet.hpp> // euoffice: PPTX fidelity (item 4)\n"
         "#include <cppuhelper/weak.hxx>\n"
         "#include <svx/unopage.hxx>\n"),
        ("item 4: remember that the new slide follows a title slide",
         "    AutoLayout eNotesLayout (AUTOLAYOUT_NOTES);\n",
         "    AutoLayout eNotesLayout (AUTOLAYOUT_NOTES);\n"
         "    bool bEuofficeAfterTitle = false; // euoffice: PPTX fidelity (item 4)\n"),
        ("new slide after 'Title and Content' of a PowerPoint deck: title and text, not an object frame",
         "            if( eStandardLayout == AUTOLAYOUT_TITLE )\n"
         "                eStandardLayout = AUTOLAYOUT_TITLE_CONTENT;\n",
         "            bEuofficeAfterTitle = eStandardLayout == AUTOLAYOUT_TITLE; // euoffice: item 4\n"
         "            if( eStandardLayout == AUTOLAYOUT_TITLE || eStandardLayout == AUTOLAYOUT_OBJ ) // euoffice: PPTX `obj`\n"
         "                eStandardLayout = AUTOLAYOUT_TITLE_CONTENT;\n"),
        ("item 4: after a PowerPoint title slide, the deck's 'Title and Content' layout",
         "        pNewPage = pDocument->GetSdPage(nNewPageIndex, PageKind::Standard);\n\n",
         "        pNewPage = pDocument->GetSdPage(nNewPageIndex, PageKind::Standard);\n\n" + VIEWSHE3_AFTER_TITLE),
    ])
    # item 1: the symbol font cache
    t.patch(ENGINE_FONTCACHE, [
        ("item 1: two requests that both end on OpenSymbol keep their own recoding",
         "    // Symbol fonts may recode from one type to another So they are only\n"
         "    // safely equivalent for equal targets\n"
         "    if (rA.IsMicrosoftSymbolEncoded() || rB.IsMicrosoftSymbolEncoded())\n",
         "    // Symbol fonts may recode from one type to another So they are only\n"
         "    // safely equivalent for equal targets\n"
         "    // euoffice (docs/EUOFFICE.md §17.5 item 1): so are two requests that both end on OpenSymbol\n"
         "    // (Wingdings and Symbol, recoded to it): each has its own recoding table\n"
         "    if (rA.IsMicrosoftSymbolEncoded() || rB.IsMicrosoftSymbolEncoded() || IsOpenSymbol(rA.maSearchName))\n"),
    ])
    # item 2: master body levels (off by one; spacing) and item 3: their bullets
    t.patch(ENGINE_SLIDEPERSIST, [
        ("item 2: a master level's space before and after reach its style",
         "    aPropSet.setProperties( rTextParagraphPropertyMap );\n",
         "    aPropSet.setProperties( rTextParagraphPropertyMap );\n"
         "    // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 2): the level's space before and after\n"
         "    float const fEuofficeSize = pTextParagraphPropertiesPtr->getCharHeightPoints( 18.0 );\n"
         "    if ( pTextParagraphPropertiesPtr->getParaTopMargin().bHasValue )\n"
         "        aPropSet.setProperty( PROP_ParaTopMargin, pTextParagraphPropertiesPtr->getParaTopMargin().toMargin( fEuofficeSize ) );\n"
         "    if ( pTextParagraphPropertiesPtr->getParaBottomMargin().bHasValue )\n"
         "        aPropSet.setProperty( PROP_ParaBottomMargin, pTextParagraphPropertiesPtr->getParaBottomMargin().toMargin( fEuofficeSize ) );\n"),
        ("item 2: all nine body levels",
         "                                    for ( int nLevel = 1; nLevel < 5; nLevel++ )\n",
         "                                    for ( int nLevel = 1; nLevel < 9; nLevel++ ) // euoffice: item 2, all nine\n"),
        ("item 2: level N goes to outline style N+1, not N",
         "                                            pOutline[ 7 ] = static_cast< char >( '0' + nLevel );\n",
         "                                            pOutline[ 7 ] = static_cast< char >( '0' + nLevel + 1 ); // euoffice: item 2\n"),
        ("item 3: the master's bullets reach the outline numbering rules",
         "                                        setTextStyle( xPropSet, rFilterBase, pTextListStylePtr, nLevel );\n"
         "                                    }\n",
         "                                        setTextStyle( xPropSet, rFilterBase, pTextListStylePtr, nLevel );\n"
         "                                    }\n" + SLIDEPERSIST_BULLETS),
    ])
    t.patch(ENGINE_TEXTLISTSTYLE_HXX, [
        ("item 3: numbering rules may take the bullets too",
         "                              std::optional<size_t> nIgnoreLevel);\n",
         "                              std::optional<size_t> nIgnoreLevel,\n"
         "                              // euoffice (item 3): given, each level's bullet goes there too\n"
         "                              const ::oox::core::XmlFilterBase* pBulletFilter = nullptr);\n"),
    ])
    t.patch(ENGINE_TEXTLISTSTYLE, [
        ("item 3: includes",
         "#include <comphelper/sequenceashashmap.hxx>\n",
         "#include <comphelper/sequenceashashmap.hxx>\n"
         "#include <oox/helper/propertymap.hxx> // euoffice: item 3\n"
         "#include <oox/token/properties.hxx>\n"),
        ("item 3: the parameter",
         "                                         std::optional<size_t> oIgnoreLevel)\n{\n",
         "                                         std::optional<size_t> oIgnoreLevel,\n"
         "                                         const ::oox::core::XmlFilterBase* pBulletFilter)\n{\n"),
        ("item 3: the level's bullet",
         "        if (bChanged)\n"
         "        {\n"
         "            xNumRules->replaceByIndex(nLevel, aMap.getAsConstAny(true));\n",
         TEXTLISTSTYLE_BULLETS +
         "        if (bChanged)\n"
         "        {\n"
         "            xNumRules->replaceByIndex(nLevel, aMap.getAsConstAny(true));\n"),
    ])
    t.patch(ENGINE_PPTSHAPE, [
        ("item 3: a PowerPoint master's layouts give their bullets to the numbering rules",
         "                        aCombinedTextListStyle.pushToNumberingRules(xNumRules, 0);\n",
         "                        aCombinedTextListStyle.pushToNumberingRules(xNumRules, 0, &rFilterBase); // euoffice: item 3\n"),
    ])
    # item 6 (export keeps bullet size and zero spacing) and decision (c) (font names kept)
    t.patch(ENGINE_DRAWINGML, [
        ("decision (c): which fonts are written as their Office twin",
         "static OUString lcl_GetTarget(const cpo::uno::Reference<css::frame::XModel>& xModel, std::u16string_view rURL)\n",
         DRAWINGML_FREE_TWIN +
         "static OUString lcl_GetTarget(const cpo::uno::Reference<css::frame::XModel>& xModel, std::u16string_view rURL)\n"),
        ("decision (c): a font keeps the deck's name (latin, east Asian, complex)",
         "        if (!mbEmbedFonts || EmbeddedFontsManager::isCommonFont(usTypeface))\n",
         "        if ((!mbEmbedFonts || EmbeddedFontsManager::isCommonFont(usTypeface))\n"
         "            && lcl_EuofficeIsFreeTwin(usTypeface)) // euoffice: decision (c)\n", 2),
        ("item 6: a bullet's size is written at 100 % too",
         "        if( nBulletRelSize && nBulletRelSize != 100 )\n",
         "        if( nBulletRelSize ) // euoffice (§17.5 item 6): 100 % too, the saved master may say otherwise\n"),
        ("item 6: a spacing of 0 set on the paragraph is known",
         "    if (GetProperty(rXPropSet, u\"ParaTopMargin\"_ustr))\n"
         "        mAny >>= nParaTopMargin;\n"
         "    if (GetProperty(rXPropSet, u\"ParaBottomMargin\"_ustr))\n"
         "        mAny >>= nParaBottomMargin;\n",
         "    // euoffice (PPTX fidelity, docs/EUOFFICE.md §17.5 item 6): a spacing of 0 set on the paragraph is\n"
         "    // written too, else the master's spacing takes its place when the file is opened again\n"
         "    bool bEuofficeTopSet = false;\n"
         "    bool bEuofficeBottomSet = false;\n"
         "    if (GetPropertyAndState(rXPropSet, rXPropState, u\"ParaTopMargin\"_ustr, eState))\n"
         "    {\n"
         "        mAny >>= nParaTopMargin;\n"
         "        bEuofficeTopSet = eState == beans::PropertyState_DIRECT_VALUE;\n"
         "    }\n"
         "    if (GetPropertyAndState(rXPropSet, rXPropState, u\"ParaBottomMargin\"_ustr, eState))\n"
         "    {\n"
         "        mAny >>= nParaBottomMargin;\n"
         "        bEuofficeBottomSet = eState == beans::PropertyState_DIRECT_VALUE;\n"
         "    }\n"),
        ("item 6: space before 0 written",
         "    if( nParaTopMargin != 0 )\n",
         "    if( nParaTopMargin != 0 || bEuofficeTopSet ) // euoffice: item 6\n"),
        ("item 6: space after 0 written",
         "    if( nParaBottomMargin != 0 )\n",
         "    if( nParaBottomMargin != 0 || bEuofficeBottomSet ) // euoffice: item 6\n"),
    ])
    # item 7: the master's text styles (the two writers it uses are reached from the sd library)
    t.patch(ENGINE_DRAWINGML_HXX, [
        ("item 7: line spacing writer reachable from the PPTX export",
         "    void WriteLinespacing(const css::style::LineSpacing& rLineSpacing, float fFirstCharHeight);\n",
         "    OOX_DLLPUBLIC void WriteLinespacing(const css::style::LineSpacing& rLineSpacing, float fFirstCharHeight); // euoffice: item 7\n"),
        ("item 7: bullet writer reachable from the PPTX export",
         "    void WriteParagraphNumbering(const cpo::uno::Reference< css::beans::XPropertySet >& rXPropSet, float fFirstCharHeight,\n",
         "    OOX_DLLPUBLIC void WriteParagraphNumbering(const cpo::uno::Reference< css::beans::XPropertySet >& rXPropSet, float fFirstCharHeight, // euoffice: item 7\n"),
    ])
    t.patch(ENGINE_PPTX_EXPORT, [
        ("item 7: includes",
         "#include <o3tl/safeint.hxx>\n",
         "#include <o3tl/safeint.hxx>\n"
         "#include <o3tl/unit_conversion.hxx> // euoffice: item 7\n"
         "#include <com/sun/star/style/LineSpacing.hpp>\n"),
        ("item 7: bullets drawn black or white by the master's background, as on the slides",
         "    PowerPointShapeExport aDML(pFS, &maShapeMap, this);\n\n"
         "    // nOutlineLevel is the outline level a body style formats, or -1 for the title\n",
         "    PowerPointShapeExport aDML(pFS, &maShapeMap, this);\n"
         "    aDML.SetBackgroundDark(mbIsBackgroundDark); // euoffice: item 7\n\n"
         "    // nOutlineLevel is the outline level a body style formats, or -1 for the title\n"),
        ("item 7: a level's spacing and bullet in the master's text styles",
         "                nFirstLineOffset != 0));\n"
         "        oox::drawingml::WriteRunInput aInput;\n"
         "        aDML.WriteRunProperties(xStyle, XML_defRPr, aInput);\n",
         "                nFirstLineOffset != 0));\n" + PPTX_TEXT_STYLE_LEVEL +
         "        oox::drawingml::WriteRunInput aInput;\n"
         "        aDML.WriteRunProperties(xStyle, XML_defRPr, aInput);\n"),
    ])
    lay_slideshow_media(t)
    lay_save_losses(t)


# Slideshow fidelity (docs/EUOFFICE.md §17.8; Jim 2026-11-23: "videos didnt work when i went
# slideshow and some images werent shown in animations and on screen"). Measured on his deck and
# the corpus's deck 32 (tests/fidelity/slideshow.py draws the slideshow's own layers headless).
ENGINE_UNOGRAPHIC = "engine/vcl/source/graphic/UnoGraphic.cxx"
ENGINE_GRAPHICSHAPECONTEXT = "engine/oox/source/drawingml/graphicshapecontext.cxx"
ENGINE_UNOMODEL = "engine/sd/source/ui/unoidl/unomodel.cxx"

# item 10: PowerPoint's "Set Transparent Color" (a:clrChange) on a picture that has an alpha channel.
# Upstream compared each pixel's ALPHA with the chosen colour's blue byte: with white chosen, every
# opaque pixel matched and the whole picture went transparent (gone on screen, in PDF and in the
# slideshow); with black chosen nothing matched. Now the pixels of the chosen colour (within the
# tolerance the import picked) take the new alpha, as PowerPoint does, and the rest keep theirs.
UNOGRAPHIC_KEY_COLOUR = (
    "        if (aBitmap.HasAlpha())\n"
    "        {\n"
    "            // euoffice (docs/EUOFFICE.md §17.8 item 10): the pixels OF THE COLOUR take the new alpha\n"
    "            {\n"
    "                BitmapScopedWriteAccess pAccess(aBitmap);\n"
    "                for (tools::Long nY = 0, nHeight = pAccess ? pAccess->Height() : 0; nY < nHeight; nY++)\n"
    "                {\n"
    "                    Scanline pScanline = pAccess->GetScanline(nY);\n"
    "                    for (tools::Long nX = 0, nWidth = pAccess->Width(); nX < nWidth; nX++)\n"
    "                    {\n"
    "                        BitmapColor aCol = pAccess->GetPixelFromData(pScanline, nX);\n"
    "                        if (std::abs(aCol.GetRed() - aColorFrom.GetRed()) <= nTolerance\n"
    "                            && std::abs(aCol.GetGreen() - aColorFrom.GetGreen()) <= nTolerance\n"
    "                            && std::abs(aCol.GetBlue() - aColorFrom.GetBlue()) <= nTolerance)\n"
    "                        {\n"
    "                            aCol.SetAlpha(static_cast<sal_uInt8>(nAlphaTo));\n"
    "                            pAccess->SetPixelOnData(pScanline, nX, aCol);\n"
    "                        }\n"
    "                    }\n"
    "                }\n"
    "            }\n"
    "            aBitmap.Replace(aColorFrom, aColorTo, nTolerance);\n")

# item 11: a video or sound PowerPoint embedded, where a:videoFile/a:audioFile links to an external
# "NULL" and p14:media holds the file itself (what PowerPoint writes after re-inserting or compressing
# media). Upstream read only the a:videoFile link: the video became a link to a file named NULL,
# never played, and a save dropped it. Now p14:media's embedded file is used when a:videoFile gave
# none (and its link when the a:videoFile link is that "NULL").
GRAPHICSHAPECONTEXT_P14_MEDIA = (
    "    case XML_media: // euoffice (docs/EUOFFICE.md §17.8 item 11): p14:media, PowerPoint 2010's own reference\n"
    "        if (aElementToken == P14_TOKEN(media) && !mpShapePtr->getGraphicProperties().m_xMediaStream.is())\n"
    "        {\n"
    "            auto& rProps = mpShapePtr->getGraphicProperties();\n"
    "            try\n"
    "            {\n"
    "                OUString aPath = getRelations().getFragmentPathFromRelId(\n"
    "                    rAttribs.getStringDefaulted(R_TOKEN(embed)));\n"
    "                Reference<XInputStream> xStream = lcl_GetMediaStream(aPath, getFilter());\n"
    "                if (xStream.is())\n"
    "                {\n"
    "                    rProps.m_xMediaStream = std::move(xStream);\n"
    "                    rProps.m_sMediaPackageURL = lcl_GetMediaReference(aPath);\n"
    "                }\n"
    "                else if (rProps.m_sMediaPackageURL.isEmpty() || rProps.m_sMediaPackageURL.endsWith(\"/NULL\"))\n"
    "                {\n"
    "                    aPath = getRelations().getExternalTargetFromRelId(\n"
    "                        rAttribs.getStringDefaulted(R_TOKEN(link)));\n"
    "                    if (!aPath.isEmpty())\n"
    "                        rProps.m_sMediaPackageURL = getFilter().getAbsoluteUrl(aPath);\n"
    "                }\n"
    "            }\n"
    "            catch (const uno::Exception&)\n"
    "            {\n"
    "            }\n"
    "        }\n"
    "        break;\n")


# item 13: the slideshow follows the deck's media timing. The engine exported media commands and
# sounds as bare nodes and the JS presenter dropped them ("not implemented"), so a video's
# "play on click" step vanished and the desktop app started every video on slide entry. Now the
# engine exports each command (play / playFrom / togglePause / stop) and each sound whose source is
# a media shape with that shape's hash, every video carries the same hash, and the presenter runs
# them on the slide's video; only videos no animation starts still start on entry.
JS_VIDEOINFO = "browser/src/slideshow/SlideShowPresenter.ts"
JS_SLIDEANIMATIONS = "browser/src/slideshow/engine/SlideAnimations.ts"
JS_ANIMATIONSETNODE = "browser/src/slideshow/engine/animationnodes/AnimationSetNode.ts"
JS_LAYERDRAWING = "browser/src/slideshow/LayerDrawing.ts"
UNOMODEL_MEDIA_NODES = (
    "            case AnimationNodeType::AUDIO:\n"
    "            case AnimationNodeType::COMMAND:\n"
    "            {\n"
    "                // euoffice (docs/EUOFFICE.md §17.8 item 13): the media shape and what to do with it\n"
    "                Reference<XCommand> xCommand(xNode, UNO_QUERY);\n"
    "                Reference<XAudio> xAudio(xNode, UNO_QUERY);\n"
    "                Any aMediaTarget = xCommand.is() ? xCommand->getTarget()\n"
    "                                                 : xAudio.is() ? xAudio->getSource() : Any();\n"
    "                Reference<drawing::XShape> xMediaShape;\n"
    "                if (aMediaTarget >>= xMediaShape)\n"
    "                {\n"
    "                    OStringBuffer aMediaHash;\n"
    "                    anim::convertTarget(aMediaHash, aMediaTarget);\n"
    "                    mrWriter.put(\"targetElement\", aMediaHash.makeStringAndClear());\n"
    "                }\n"
    "                else\n"
    "                    SAL_WARN(\"sd\", \"AnimationsExporter: a sound from a file is not exported\");\n"
    "                const char* pCommand = \"play\";\n"
    "                if (xCommand.is())\n"
    "                {\n"
    "                    switch (xCommand->getCommand())\n"
    "                    {\n"
    "                        case presentation::EffectCommands::TOGGLEPAUSE: pCommand = \"togglePause\"; break;\n"
    "                        case presentation::EffectCommands::STOP: pCommand = \"stop\"; break;\n"
    "                        case presentation::EffectCommands::STOPAUDIO: pCommand = \"stopAudio\"; break;\n"
    "                        case presentation::EffectCommands::PLAY: break;\n"
    "                        default: pCommand = \"custom\"; break;\n"
    "                    }\n"
    "                    Sequence<NamedValue> aCommandParams;\n"
    "                    if (xCommand->getParameter() >>= aCommandParams)\n"
    "                        for (const auto& rParam : aCommandParams)\n"
    "                        {\n"
    "                            double fMediaTime = 0;\n"
    "                            if (rParam.Name == \"MediaTime\" && (rParam.Value >>= fMediaTime))\n"
    "                                mrWriter.put(\"mediaTime\", fMediaTime);\n"
    "                        }\n"
    "                }\n"
    "                mrWriter.put(\"command\", pCommand);\n"
    "            }\n"
    "            break;\n")
JS_MEDIA_COMMAND_NODE = r"""
// euoffice (docs/EUOFFICE.md §17.8 item 13): a media command (play / playFrom / togglePause /
// stop) or a sound of the slide, run on the slide's video when its step comes, as authored.
interface MediaCommandNodeInfo extends BaseNodeInfo {
	targetElement?: string;
	command?: string;
	mediaTime?: number;
}

class MediaCommandNode extends BaseNode {
	constructor(
		aNodeInfo: AnimationNodeInfo,
		aParentNode: BaseContainerNode,
		aNodeContext: NodeContext,
	) {
		super(aNodeInfo, aParentNode, aNodeContext);
		this.sClassName = 'MediaCommandNode';
	}

	private runOnVideo(nTries: number) {
		const aInfo = this.aNodeInfo as MediaCommandNodeInfo;
		const aSlide = this.aNodeContext.metaSlide
			? this.aNodeContext.metaSlide.info
			: null;
		const aVideo =
			aSlide && aSlide.videos
				? aSlide.videos.find((v) => v.hash === aInfo.targetElement)
				: null;
		if (!aVideo) return;
		const aRenderer = app.map.slideShowPresenter.getVideoRenderer(
			aSlide.hash,
			aVideo,
		);
		// a step at the very start of the slide can come before its videos are set up
		if (!aRenderer) {
			if (nTries > 0) setTimeout(() => this.runOnVideo(nTries - 1), 100);
			return;
		}
		const sCommand = aInfo.command || 'play';
		if (sCommand === 'togglePause') aRenderer.handleClick();
		else if (sCommand === 'stop' || sCommand === 'stopAudio') aRenderer.pause();
		else if (sCommand === 'play') aRenderer.play();
	}

	protected activate_st() {
		this.runOnVideo(30);
		super.activate_st();
	}

	public hasPendingAnimation(): boolean {
		return false;
	}

	public removeEffect(): void {
		// the video plays on after its step: ending or rewinding the step does not stop it
	}

	public saveStateOfAnimatedElement(): void {
		// nothing to save: a video keeps its own place
	}
}
"""
JS_PLAY_WITHOUT_COMMAND = r"""	// euoffice (docs/EUOFFICE.md §17.8 item 13): a video the slide's animations start (on click,
	// with or after another effect) waits for them; the others start on slide entry as before.
	public playVideosWithoutCommand(slideHash: string) {
		const videoRenderers = this.videoRenderers.get(slideHash);
		const slideInfo = this.getSlideInfo(slideHash);
		if (!videoRenderers || !slideInfo) return;
		const started = new Set<string>();
		const walk = (node: any) => {
			if (!node) return;
			if (
				(node.nodeName === 'Command' || node.nodeName === 'Audio') &&
				node.targetElement
			)
				started.add(node.targetElement);
			(node.children || []).forEach(walk);
		};
		walk(slideInfo.animations ? slideInfo.animations.root : null);
		for (const videoInfo of slideInfo.videos || []) {
			if (videoInfo.hash && started.has(videoInfo.hash)) continue;
			const videoRenderer = videoRenderers.find(
				(r) => r.infoId === videoInfo.id,
			);
			if (videoRenderer) videoRenderer.play();
		}
	}

"""


ENGINE_TEXTBODY = "engine/oox/source/drawingml/textbody.cxx"
ENGINE_XMLFILTERBASE = "engine/oox/source/core/xmlfilterbase.cxx"


def lay_save_losses(t):
    """PATCH (both trees): what opening and saving a real PowerPoint deck lost, and slow saves
    (docs/EUOFFICE.md §17.9): items 15 and 16."""
    t.patch(ENGINE_TEXTBODY, [
        ("item 15: include",
         "#include <drawingml/textparagraph.hxx>\n",
         "#include <drawingml/textparagraph.hxx>\n"
         "#include <drawingml/textfield.hxx> // euoffice: item 15\n"),
        ("item 15: a field with no cached text (WPS writes slide numbers so) is not an empty text",
         "    return rRuns[0]->getText().isEmpty();\n",
         "    // euoffice item 15: a field shows its own value; the text in the file is only its cache\n"
         "    if (const TextField* pField = dynamic_cast<const TextField*>(rRuns[0].get()))\n"
         "        if (!pField->getType().isEmpty())\n"
         "            return false;\n"
         "    return rRuns[0]->getText().isEmpty();\n"),
    ])
    t.patch(ENGINE_XMLFILTERBASE, [
        ("item 16: pictures and videos that are packed already are stored, not deflated again",
         "    aPropSet.setProperty( PROP_MediaType, rMediaType );\n"
         "    return xOutputStream;\n",
         "    aPropSet.setProperty( PROP_MediaType, rMediaType );\n"
         "    // euoffice item 16 (the zip's own \"stored\" method, which every reader takes)\n"
         "    if (rMediaType.startsWith(\"video/\") || rMediaType == \"image/jpeg\"\n"
         "        || rMediaType == \"image/png\" || rMediaType == \"image/gif\"\n"
         "        || rMediaType == \"image/webp\" || rMediaType == \"audio/mpeg\"\n"
         "        || rMediaType == \"audio/mp4\")\n"
         "    {\n"
         "        Reference<XPropertySet> xStreamProps(xOutputStream, UNO_QUERY);\n"
         "        if (xStreamProps.is()) try\n"
         "        {\n"
         "            xStreamProps->setPropertyValue(u\"Compressed\"_ustr, Any(false));\n"
         "        }\n"
         "        catch (const Exception&)\n"
         "        {\n"
         "        }\n"
         "    }\n"
         "    return xOutputStream;\n"),
    ])


def lay_slideshow_media(t):
    """PATCH (both trees): what the slideshow and the screen lost in a real PowerPoint deck
    (docs/EUOFFICE.md §17.8): items 10, 11, 12, 13."""
    t.patch(ENGINE_UNOGRAPHIC, [
        ("item 10: includes",
         "#include <vcl/BitmapTools.hxx>\n",
         "#include <vcl/BitmapTools.hxx>\n"
         "#include <vcl/BitmapWriteAccess.hxx> // euoffice: item 10\n"
         "#include <cstdlib>\n"),
        ("item 10: 'Set Transparent Color' on a picture with alpha keys the colour, not every opaque pixel",
         "        if (aBitmap.HasAlpha())\n"
         "        {\n"
         "            aBitmap.ChangeColorAlpha( cIndexFrom, nAlphaTo );\n"
         "            aBitmap.Replace(aColorFrom, aColorTo, nTolerance);\n",
         UNOGRAPHIC_KEY_COLOUR),
        ("item 10: the index is no longer used",
         "    const sal_uInt8 cIndexFrom = aBmpColorFrom.GetIndex();\n\n",
         ""),
    ])
    t.patch(ENGINE_GRAPHICSHAPECONTEXT, [
        ("item 11: p14:media's embedded file when a:videoFile/a:audioFile gave none",
         "            if (getBaseToken(aElementToken) == XML_audioFile)\n"
         "                mpShapePtr->getGraphicProperties().m_sMediaMimeType = u\"audio/unknown\"_ustr;\n"
         "            else\n"
         "                mpShapePtr->getGraphicProperties().m_sMediaMimeType = u\"video/unknown\"_ustr;\n"
         "        }\n"
         "        break;\n",
         "            if (getBaseToken(aElementToken) == XML_audioFile)\n"
         "                mpShapePtr->getGraphicProperties().m_sMediaMimeType = u\"audio/unknown\"_ustr;\n"
         "            else\n"
         "                mpShapePtr->getGraphicProperties().m_sMediaMimeType = u\"video/unknown\"_ustr;\n"
         "        }\n"
         "        break;\n" + GRAPHICSHAPECONTEXT_P14_MEDIA),
    ])
    # item 12: a LINKED video has no temporary copy, so the slideshow was handed an empty address
    # and never played it even when the file was there. It is handed the linked file instead (the
    # app's media handler serves any file:// address the engine names; a plain path, so spaces work).
    t.patch(ENGINE_UNOMODEL, [
        ("item 12: includes",
         "#include <svx/svdomedia.hxx>\n",
         "#include <svx/svdomedia.hxx>\n"
         "#include <osl/file.hxx> // euoffice: item 12\n"),
        ("item 12: the slideshow plays a linked video from the linked file",
         "                            aJsonWriter.put(\"url\", pMediaObject->getTempURL());\n",
         "                            OUString aMediaUrl = pMediaObject->getTempURL();\n"
         "                            // euoffice (docs/EUOFFICE.md §17.8 item 12): a linked video plays from its file\n"
         "                            OUString aLinkedPath;\n"
         "                            if (aMediaUrl.isEmpty()\n"
         "                                && pMediaObject->getURL().startsWithIgnoreAsciiCase(\"file:\")\n"
         "                                && osl::FileBase::getSystemPathFromFileURL(pMediaObject->getURL(), aLinkedPath)\n"
         "                                       == osl::FileBase::E_None)\n"
         "                                aMediaUrl = \"file://\" + aLinkedPath;\n"
         "                            aJsonWriter.put(\"url\", aMediaUrl);\n"),
        ("item 13: includes",
         "#include <com/sun/star/animations/XTransitionFilter.hpp>\n",
         "#include <com/sun/star/animations/XTransitionFilter.hpp>\n"
         "#include <com/sun/star/animations/XCommand.hpp> // euoffice: item 13\n"
         "#include <com/sun/star/animations/XAudio.hpp>\n"
         "#include <com/sun/star/presentation/EffectCommands.hpp>\n"),
        ("item 13: each video names the shape the slide's animations target",
         "                            aJsonWriter.put(\"id\", pMediaObject->GetUniqueID());\n",
         "                            aJsonWriter.put(\"id\", pMediaObject->GetUniqueID());\n"
         "                            { // euoffice (docs/EUOFFICE.md §17.8 item 13): the hash animations use\n"
         "                                OStringBuffer aShapeHash;\n"
         "                                anim::convertTarget(aShapeHash, cpo::uno::Any(pMediaObject->getUnoShape()));\n"
         "                                aJsonWriter.put(\"hash\", aShapeHash.makeStringAndClear());\n"
         "                            }\n"
         "                            aJsonWriter.put(\"muted\", pMediaObject->getMediaProperties().isMute());\n"),
        ("item 13: media commands and sounds exported with their target",
         "            case AnimationNodeType::AUDIO:\n"
         "            {\n"
         "                SAL_WARN(\"sd\", \"AnimationsExporter::exportNode(): Audio Node not supported.\");\n"
         "            }\n"
         "            break;\n"
         "            case AnimationNodeType::COMMAND:\n"
         "            {\n"
         "                SAL_WARN(\"sd\", \"AnimationsExporter::exportNode(): Command Node not supported.\");\n"
         "            }\n"
         "            break;\n",
         UNOMODEL_MEDIA_NODES),
    ])
    # item 13, the slideshow's side (browser/src/slideshow, upstream's TypeScript)
    t.patch(JS_VIDEOINFO, [
        ("item 13: a video's shape hash",
         "interface VideoInfo {\n\tid: number;\n\turl: string;\n",
         "interface VideoInfo {\n\tid: number;\n\turl: string;\n"
         "\thash?: string; // euoffice (docs/EUOFFICE.md §17.8 item 13): the shape the animations target\n"),
    ] + layer_use.PRESENTER_EDITS)
    t.patch(JS_SLIDEANIMATIONS, [
        ("item 13: media commands and sounds become nodes",
         "\t\tcase AnimationNodeType.Audio:\n"
         "\t\t\twindow.app.console.log('createAnimationNode: Audio not implemented');\n"
         "\t\t\treturn null;\n"
         "\t\tcase AnimationNodeType.Command:\n"
         "\t\t\twindow.app.console.log('createAnimationNode: Command not implemented');\n"
         "\t\t\treturn null;\n",
         "\t\tcase AnimationNodeType.Audio:\n"
         "\t\tcase AnimationNodeType.Command:\n"
         "\t\t\t// euoffice (docs/EUOFFICE.md §17.8 item 13): a video or sound of the slide, as authored\n"
         "\t\t\tif (!(aNodeInfo as MediaCommandNodeInfo).targetElement) {\n"
         "\t\t\t\twindow.app.console.log(\n"
         "\t\t\t\t\t'createAnimationNode: media node without a shape',\n"
         "\t\t\t\t);\n"
         "\t\t\t\treturn null;\n"
         "\t\t\t}\n"
         "\t\t\taCreatedNode = new MediaCommandNode(aNodeInfo, aParentNode, aNodeContext);\n"
         "\t\t\tbreak;\n"),
    ])
    t.patch(JS_ANIMATIONSETNODE, [
        ("item 13: the media command node (after AnimationSetNode: BaseNode is defined by then)",
         "\t\treturn new SetActivity(aActivityParamSet, this, aAnimation);\n\t}\n}\n",
         "\t\treturn new SetActivity(aActivityParamSet, this, aAnimation);\n\t}\n}\n" + JS_MEDIA_COMMAND_NODE),
    ])
    t.patch(JS_LAYERDRAWING, [
        ("item 13: on slide entry only the videos no animation starts",
         "\t\t\t\tthis.playVideos(slideHash);\n",
         "\t\t\t\tthis.playVideosWithoutCommand(slideHash); // euoffice: item 13\n"),
        ("item 13: which videos those are",
         "\tpublic playVideos(slideHash: string) {\n",
         JS_PLAY_WITHOUT_COMMAND + "\tpublic playVideos(slideHash: string) {\n"),
    ] + layer_use.LAYERDRAWING_EDITS)


def _tabs(text):
    """The editor's JavaScript is indented with tabs; the layer writes it with four spaces a level."""
    out = []
    for line in text.split("\n"):
        stripped = line.lstrip(" ")
        out.append("\t" * ((len(line) - len(stripped)) // 4) + stripped)
    return "\n".join(out)


# The slide panel (docs/EUOFFICE.md §18; Jim 2026-11-24: "cut/paste slides doesnt work, and
# dragging slides around when many are selected doesnt like scroll continually while mouse is low
# just jumpy janky").
JS_PARTSPREVIEW = "browser/src/control/Control.PartsPreview.js"
JS_CLIPBOARD = "browser/src/map/Clipboard.js"

# The drag scroll's arithmetic, at the top of the file so euoffice/tests/slidepanel can run it alone.
SLIDE_PANEL_SCROLL_MATH = _tabs("""// euoffice (docs/EUOFFICE.md §18) autoscroll math begin
// How fast the slide panel scrolls while slides are dragged near one of its
// ends, in pixels per second (negative: back towards the start); zero away
// from the ends. In the zone at an end the speed rises with the square of the
// closeness; past the end it keeps rising, up to twice the top speed one zone
// further out.
function slideDragAutoScrollSpeed(pointer, start, end, zone, maxSpeed) {
    zone = Math.max(1, Math.min(zone, (end - start) / 3));
    let depth = 0;
    let sign = 0;
    if (pointer < start + zone) {
        depth = start + zone - pointer;
        sign = -1;
    } else if (pointer > end - zone) {
        depth = pointer - (end - zone);
        sign = 1;
    }
    if (!sign || depth <= 0)
        return 0;
    const closeness = depth / zone;
    if (closeness <= 1) {
        const minSpeed = maxSpeed / 20;
        return sign * (minSpeed + (maxSpeed - minSpeed) * closeness * closeness);
    }
    return sign * maxSpeed * Math.min(2, closeness);
}

// One step of that scroll: the distance for the time since the last step, in
// whole pixels (a scroll position keeps no fractions), the rest carried to the
// next step. A longer wait counts as 50 ms, so a stall never ends in a jump.
function slideDragAutoScrollStep(speed, elapsedMs, carry) {
    const exact = (speed * Math.min(Math.max(elapsedMs, 0), 50)) / 1000 + carry;
    const pixels = exact < 0 ? Math.ceil(exact) : Math.floor(exact);
    return { pixels: pixels, carry: exact - pixels };
}
// euoffice autoscroll math end

""")

# Upstream's drag scroll: a frame loop moving a fixed 14 px a frame (faster on a faster screen),
# fed only by the pointer over the panel, so it stopped as soon as the pointer left the panel past
# its end, and wherever the engine holds frames back during a native drag it moved only when the
# mouse did.
SLIDE_PANEL_AUTOSCROLL_OLD = _tabs("""    // Scroll the sorter when the pointer is near one of its edges during a
    // drag, so slides outside the visible area can be reached. Runs as an
    // animation frame loop; the speed grows the closer the pointer is to
    // the edge, and the loop ends when the pointer moves away from it.
    _autoScrollStep: function () {
        const state = this._dragState;
        if (!state)
            return;
        state.autoScrollId = null;
        if (!state.pointer)
            return;

        const horizontal = this._direction === 'x';
        const rect = this._partsPreviewCont.getBoundingClientRect();
        const zone = 48;
        const maxSpeed = 14;
        const pointerPosition = horizontal ? state.pointer.x : state.pointer.y;
        const start = horizontal ? rect.left : rect.top;
        const end = horizontal ? rect.right : rect.bottom;

        let speed = 0;
        if (pointerPosition < start + zone)
            speed = -maxSpeed * Math.min(1, (start + zone - pointerPosition) / zone);
        else if (pointerPosition > end - zone)
            speed = maxSpeed * Math.min(1, (pointerPosition - (end - zone)) / zone);
        if (!speed)
            return;

        if (horizontal)
            this._partsPreviewCont.scrollLeft += speed;
        else
            this._partsPreviewCont.scrollTop += speed;

        // Scrolling moved the frames under the pointer.
        this._updateDropGap();

        state.autoScrollId = requestAnimationFrame(this._autoScrollStep.bind(this));
    },

    _ensureAutoScroll: function () {
        const state = this._dragState;
        if (state && state.autoScrollId === null)
            state.autoScrollId = requestAnimationFrame(this._autoScrollStep.bind(this));
    },
""")

SLIDE_PANEL_AUTOSCROLL_NEW = _tabs("""    // euoffice (docs/EUOFFICE.md §18): scroll the panel while slides are
    // dragged near one of its ends, or past it. The speed is per second, not
    // per frame, and rises with the closeness to the end (and further past
    // it); holding still keeps it scrolling. Each tick runs on the next
    // animation frame or, when the engine holds frames back during a native
    // drag, on a timer, whichever comes first.
    _autoScrollStep: function () {
        const state = this._dragState;
        if (!state)
            return;
        if (state.autoScrollId !== null)
            cancelAnimationFrame(state.autoScrollId);
        clearTimeout(state.autoScrollTimer);
        state.autoScrollId = null;
        state.autoScrollTimer = null;
        const speed = state.pointer ? this._euAutoScrollSpeed(state.pointer) : 0;
        if (!speed) {
            state.autoScrollLast = null;
            state.autoScrollCarry = 0;
            return;
        }

        const now = performance.now();
        const elapsed = state.autoScrollLast === null ? 16 : now - state.autoScrollLast;
        state.autoScrollLast = now;
        const step = slideDragAutoScrollStep(speed, elapsed, state.autoScrollCarry);
        state.autoScrollCarry = step.carry;
        if (step.pixels) {
            const container = this._partsPreviewCont;
            const horizontal = this._direction === 'x';
            const before = horizontal ? container.scrollLeft : container.scrollTop;
            if (horizontal)
                container.scrollLeft = before + step.pixels;
            else
                container.scrollTop = before + step.pixels;
            const after = horizontal ? container.scrollLeft : container.scrollTop;
            if (after !== before)
                // Scrolling moved the frames under the pointer.
                this._updateDropGap();
            else
                state.autoScrollCarry = 0; // at the end already
        }
        this._scheduleAutoScroll();
    },

    _scheduleAutoScroll: function () {
        const state = this._dragState;
        if (!this._autoScrollTick)
            this._autoScrollTick = this._autoScrollStep.bind(this);
        state.autoScrollId = requestAnimationFrame(this._autoScrollTick);
        state.autoScrollTimer = setTimeout(this._autoScrollTick, 24);
    },

    _ensureAutoScroll: function () {
        const state = this._dragState;
        if (state && state.autoScrollId === null && !state.autoScrollTimer)
            this._scheduleAutoScroll();
    },

    // The panel's scrolling ends as seen on the screen (the panel may reach
    // below the window).
    _euScrollEnds: function () {
        const rect = this._partsPreviewCont.getBoundingClientRect();
        if (this._direction === 'x')
            return { start: Math.max(rect.left, 0), end: Math.min(rect.right, window.innerWidth), rect: rect };
        return { start: Math.max(rect.top, 0), end: Math.min(rect.bottom, window.innerHeight), rect: rect };
    },

    _euAutoScrollSpeed: function (pointer) {
        const ends = this._euScrollEnds();
        return slideDragAutoScrollSpeed(this._direction === 'x' ? pointer.x : pointer.y,
            ends.start, ends.end, 64, 1200);
    },

    // Whether the pointer is off to the side of the panel (beside it, not
    // before or after it along the way it scrolls).
    _euSideways: function (pointer) {
        const rect = this._partsPreviewCont.getBoundingClientRect();
        const slack = 24;
        if (this._direction === 'x')
            return pointer.y < rect.top - slack || pointer.y > rect.bottom + slack;
        return pointer.x < rect.left - slack || pointer.x > rect.right + slack;
    },

    // Whether the pointer is past one of the scrolling ends, in line with the
    // panel.
    _euPastScrollEnd: function (pointer) {
        const ends = this._euScrollEnds();
        const position = this._direction === 'x' ? pointer.x : pointer.y;
        return !this._euSideways(pointer) && (position < ends.start || position >= ends.end);
    },

    // The pointer moved to just past the end it is nearest to.
    _euJustPast: function (pointer) {
        const ends = this._euScrollEnds();
        const horizontal = this._direction === 'x';
        const position = horizontal ? pointer.x : pointer.y;
        const past = position - ends.start < ends.end - position ? ends.start - 1 : ends.end + 1;
        return horizontal ? { x: past, y: pointer.y } : { x: pointer.x, y: past };
    },

    // Past the panel's end the drag keeps scrolling it, the gap stays, and a
    // drop there drops at the gap. Off to the side the gap closes, as when the
    // pointer leaves the panel any other way.
    _euDocumentDragOver: function (e) {
        const state = this._dragState;
        if (!state || !state.euOutside || state.external || this._partsPreviewCont.contains(e.target))
            return;
        const pointer = { x: e.clientX, y: e.clientY };
        if (!this._euPastScrollEnd(pointer)) {
            state.euOutside = false;
            this._closeDropGap(state);
            state.insertIndex = null;
            state.pointer = null;
            return;
        }
        e.preventDefault();
        if (e.dataTransfer)
            e.dataTransfer.dropEffect = 'move';
        state.pointer = pointer;
        this._ensureAutoScroll();
    },

    _euDocumentDrop: function (e) {
        const state = this._dragState;
        if (!state || !state.euOutside || state.external || this._partsPreviewCont.contains(e.target))
            return;
        this._handleContainerDrop(e);
    },

    // The frames carrying a drop-gap margin (the open gap, and gaps still
    // closing by their transition), with the size each has at this moment.
    _euGapMargins: function (state) {
        const gaps = state.euGaps || [];
        const margins = [];
        for (let i = 0; i < gaps.length; i++) {
            const size = (parseFloat(getComputedStyle(gaps[i].frame)[gaps[i].property]) || 0) - gaps[i].base;
            if (size > 0)
                margins.push({ frame: gaps[i].frame, before: gaps[i].side === 'before', size: size });
        }
        return margins;
    },

    // How far the drop gap pushes a frame along the panel. The insertion
    // point is judged where the frames are without the gap: judged against
    // frames the gap itself pushes, the gap hopped back and forth while the
    // panel scrolled.
    _euGapShift: function (margins, frame) {
        let shift = 0;
        for (let i = 0; i < margins.length; i++) {
            const gap = margins[i];
            if (gap.frame === frame ? gap.before :
                (gap.frame.compareDocumentPosition(frame) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0)
                shift += gap.size;
        }
        return shift;
    },

    _euTrackGap: function (state, frame, side) {
        const property = this._gapMarginProperty(side);
        const gaps = state.euGaps || [];
        const known = gaps.find((gap) => gap.frame === frame && gap.property === property);
        state.euGaps = gaps.filter((gap) => gap.frame !== frame &&
            (parseFloat(getComputedStyle(gap.frame)[gap.property]) || 0) > gap.base);
        state.euGaps.push({
            frame: frame,
            side: side,
            property: property,
            // the frame's own margin, before any gap
            base: known ? known.base : (parseFloat(getComputedStyle(frame)[property]) || 0),
        });
    },

    // The engine counts the current slide as selected whatever happens here
    // (it moves, copies and cuts it with the others), while here it can be
    // left out (Ctrl+click). Before acting on the selection, a selected slide
    // becomes the current one, so both agree; the engine's selection is then
    // that slide alone, and the others are selected again.
    _euMatchServerSelection: function (preferred) {
        const current = this._map._docLayer._selectedPart;
        if (app.impress.isSlideSelected(current))
            return;
        const selected = [];
        for (let i = 0; i < app.impress.partList.length; i++) {
            if (app.impress.isSlideSelected(i))
                selected.push(i);
        }
        if (!selected.length)
            return;
        const first = selected.indexOf(preferred) !== -1 ? preferred : selected[0];
        this._map.setPart(first);
        for (let i = 0; i < selected.length; i++) {
            if (selected[i] !== first)
                app.socket.sendMessage('selectclientpart part=' +
                    this._map._docLayer.getPartFromIndex(selected[i]) + ' how=1');
        }
    },

    // Copy the selected slides (the panel's Copy, Ctrl+C).
    _euCopySlides: function () {
        this._euMatchServerSelection();
        const clip = this._map._clip;
        clip.clearSelection();
        clip.setTextSelectionType('slide');
        clip._execCopyCutPaste('copy', '.uno:CopySlide');
    },

    // Cut = copy, then delete the selected slides. The engine has no cut of
    // slides for the editor (.uno:Cut acts on the objects of the slide, so
    // upstream copied instead); its copy of slides is a copy of their own, so
    // they paste after the delete, here or in another document. Commands
    // reach the engine in the order sent: the copy is made before the delete.
    // A presentation keeps one slide: with every slide selected, Cut copies.
    _euCutSlides: function () {
        if (this._map.isReadOnlyMode() || !this._map.isEditMode())
            return;
        if (app.impress.hasOverviewPage && this._map._docLayer._selectedPart === 0)
            return;
        this._euCopySlides();
        if (app.impress.getSelectedSlidesCount() < this._map._docLayer._parts)
            this._map.deletePage();
    },

    // Ctrl+V in the panel: the slides land after the current slide (the
    // engine pastes after the last selected one, so the others are let go).
    // In the desktop apps the engine reads the clipboard itself; the page's
    // paste event sees none of a slide copy's formats and pasted nothing, so
    // the engine is asked directly. The phone's engine also pastes by itself.
    _euPasteSlidesKey: function (ev) {
        if (this._map.isReadOnlyMode() || !this._map.isEditMode())
            return;
        this._selectOnlyPart(this._map._docLayer._selectedPart);
        if (window.mode.hasEngineClipboardProvider() || window.ThisIsTheAndroidApp) {
            ev.preventDefault();
            app.socket.sendMessage('uno .uno:Paste');
        }
    },
""")

# Upstream's long-press drag (phone): one slide only (the press made it the only one selected in
# the engine), no scrolling, a highlight on the frame under the finger.
SLIDE_PANEL_TOUCH_OLD = """    _addDnDTouchHandlers: function (e) {
        $(e.target).bind('touchmove', this._handleTouchMove.bind(this));
        $(e.target).bind('touchcancel', this._handleTouchCancel.bind(this));
        $(e.target).bind('touchend', this._handleTouchEnd.bind(this));

        // To avoid having to add a new message to move an arbitrary part, let's select the
        // slide that is being dragged.
        var part = this._findClickedPart(e.target.parentNode);
        if (part !== null) {
            var partId = parseInt(part) - 1; // The first part is just a drop-site for reordering.
            this._map.setPart(partId);
            this._map.selectPart(partId, 1, false); // And select.
        }
        this.draggedSlide = window.L.DomUtil.create('img', '', document.body);
        this.draggedSlide.setAttribute('src', e.target.currentSrc);
        $(this.draggedSlide).css('position', 'absolute');
        $(this.draggedSlide).css('height', e.target.height);
        $(this.draggedSlide).css('width', e.target.width);
        $(this.draggedSlide).css('left', e.center.x - (e.target.width/2));
        $(this.draggedSlide).css('top', e.center.y - e.target.height);
        $(this.draggedSlide).css('z-index', '10');
        $(this.draggedSlide).css('opacity', '75%');
        $(this.draggedSlide).css('pointer-events', 'none');
        $('.preview-img').css('pointer-events', 'none');

        this.currentNode = null;
        this.previousNode = null;
    },

    _removeDnDTouchHandlers: function (e) {
        $(e.target).unbind('touchmove');
        $(e.target).unbind('touchcancel');
        $(e.target).unbind('touchend');
        $('.preview-img').css('pointer-events', '');
    },

    _handleTouchMove: function (e) {
        if (e.preventDefault) {
            e.preventDefault();
        }

        this.currentNode = document.elementFromPoint(e.originalEvent.touches[0].clientX, e.originalEvent.touches[0].clientY);

        if (this.currentNode !== this.previousNode && this.previousNode !== null) {
            $('.preview-frame').removeClass('preview-img-dropsite');
        }

        if (this.currentNode.draggable || this.currentNode.id === 'first-drop-site') {
            this.currentNode.classList.add('preview-img-dropsite');
        }

        this.previousNode = this.currentNode;

        $(this.draggedSlide).css('left', e.originalEvent.touches[0].clientX - (e.target.width/2));
        $(this.draggedSlide).css('top', e.originalEvent.touches[0].clientY - e.target.height);
        return false;
    },

    _handleTouchCancel: function(e) {
        $('.preview-frame').removeClass('preview-img-dropsite');
        $(this.draggedSlide).remove();
        this._removeDnDTouchHandlers(e);
    },

    _handleTouchEnd: function (e) {
        if (e.stopPropagation) {
            e.stopPropagation();
        }
        if (this.currentNode) {
            var part = this._findClickedPart(this.currentNode);
            if (part !== null) {
                var partId = parseInt(part) - 1; // First frame is a drop-site for reordering.
                if (partId < 0)
                    partId = -1; // First item is -1.
                app.socket.sendMessage('moveselectedclientparts position=' + partId);
            }
        }
        $('.preview-frame').removeClass('preview-img-dropsite');
        $(this.draggedSlide).remove();
        this._removeDnDTouchHandlers(e);
        return false;
    },

"""

SLIDE_PANEL_TOUCH_NEW = _tabs("""    // euoffice (docs/EUOFFICE.md §18): a long press drags slides the way the
    // mouse does: every selected slide when the pressed one is selected, the
    // same gap under the finger, the same scrolling near the panel's ends, and
    // on release one move of all of them, in their order.
    _addDnDTouchHandlers: function (e) {
        if (this._dragState || app.file.fileBasedView)
            return;
        var part = this._findClickedPart(e.target.parentNode);
        var partId = parseInt(part) - 1; // The first part is just a drop-site for reordering.
        if (part === null || part === -1 || partId < 0)
            return;
        var alreadySelected = app.impress.isSlideSelected(partId);
        if (alreadySelected)
            this._euMatchServerSelection(partId);
        else
            this._selectOnlyPart(partId);

        $(e.target).bind('touchmove', this._handleTouchMove.bind(this));
        $(e.target).bind('touchcancel', this._handleTouchCancel.bind(this));
        $(e.target).bind('touchend', this._handleTouchEnd.bind(this));

        this.draggedSlide = window.L.DomUtil.create('img', '', document.body);
        this.draggedSlide.setAttribute('src', e.target.currentSrc);
        $(this.draggedSlide).css('position', 'absolute');
        $(this.draggedSlide).css('height', e.target.height);
        $(this.draggedSlide).css('width', e.target.width);
        $(this.draggedSlide).css('left', e.center.x - (e.target.width/2));
        $(this.draggedSlide).css('top', e.center.y - e.target.height);
        $(this.draggedSlide).css('z-index', '10');
        $(this.draggedSlide).css('opacity', '75%');
        $(this.draggedSlide).css('pointer-events', 'none');
        $('.preview-img').css('pointer-events', 'none');

        this._beginDrag(partId, alreadySelected);
        this._dragState.touch = true;
        this._dragState.pointer = { x: e.center.x, y: e.center.y };
        this._updateDropGap();
    },

    _removeDnDTouchHandlers: function (e) {
        $(e.target).unbind('touchmove');
        $(e.target).unbind('touchcancel');
        $(e.target).unbind('touchend');
        $('.preview-img').css('pointer-events', '');
    },

    _handleTouchMove: function (e) {
        if (e.preventDefault) {
            e.preventDefault();
        }
        var touch = e.originalEvent.touches[0];
        var state = this._dragState;
        if (state && state.touch) {
            var pointer = { x: touch.clientX, y: touch.clientY };
            var rect = this._partsPreviewCont.getBoundingClientRect();
            var inside = pointer.x >= rect.left && pointer.x < rect.right &&
                pointer.y >= rect.top && pointer.y < rect.bottom;
            if (inside || this._euPastScrollEnd(pointer)) {
                state.pointer = pointer;
                this._updateDropGap();
                this._ensureAutoScroll();
            } else {
                // Off to the side: no gap, and a release there moves nothing.
                this._closeDropGap(state);
                state.insertIndex = null;
                state.pointer = null;
            }
        }

        $(this.draggedSlide).css('left', touch.clientX - (e.target.width/2));
        $(this.draggedSlide).css('top', touch.clientY - e.target.height);
        return false;
    },

    _handleTouchCancel: function(e) {
        $(this.draggedSlide).remove();
        this._removeDnDTouchHandlers(e);
        if (this._dragState && this._dragState.touch)
            this._finishDrag(true);
    },

    _handleTouchEnd: function (e) {
        if (e.stopPropagation) {
            e.stopPropagation();
        }
        $(this.draggedSlide).remove();
        this._removeDnDTouchHandlers(e);
        if (this._dragState && this._dragState.touch) {
            if (this._dragState.insertIndex === null)
                this._finishDrag(true);
            else // the same drop as the mouse's
                this._handleContainerDrop({ preventDefault: function () {}, stopPropagation: function () {} });
        }
        return false;
    },

""")


ENGINE_SLS_CLIPBOARD = "engine/sd/source/ui/slidesorter/controller/SlsClipboard.cxx"

SLS_CLIPBOARD_RESTORE = """
    // euoffice (docs/EUOFFICE.md §18, item 14): a copy for the clipboard has taken its pages
    // into its own document by now, so the originals get their names back (they were renamed
    // only to be found by name, and the renamed name was saved with the deck), and so do their
    // copies: a paste elsewhere keeps the name; a paste beside the original leaves the copy
    // unnamed, as any slide whose name is taken. A drag still needs the unique names.
    if (!bDrag && !aRenamedPages.empty())
    {
        SdDrawDocument* pWorkDocument = const_cast<SdDrawDocument*>(pTransferable->GetWorkDocument());
        for (const auto& [pPage, sOrigName] : aRenamedPages)
        {
            const OUString sUniqueName = pPage->GetName();
            if (pWorkDocument)
            {
                for (sal_uInt16 n = 0; n < pWorkDocument->GetSdPageCount(PageKind::Standard); ++n)
                {
                    SdPage* pCopy = pWorkDocument->GetSdPage(n, PageKind::Standard);
                    if (pCopy && pCopy->GetName() == sUniqueName)
                        pCopy->SetName(sOrigName);
                }
            }
            pPage->SetName(sOrigName);
        }
    }
"""


def lay_slide_panel(t):
    """PATCH (both trees, the editor's JavaScript; docs/EUOFFICE.md §18): the slide panel's cut,
    copy and paste, and its drag of many slides (the scrolling near its ends, a steady gap, the
    long-press drag on the phone); and item 14 in the engine (copying slides never renames the
    originals: SLS_CLIPBOARD_RESTORE). The keys are in SLIDE_PANEL_KEY_EDITS, laid with the other
    edits of Map.Keyboard.js (lay_excel_enter)."""
    old_touch = _tabs(SLIDE_PANEL_TOUCH_OLD)
    t.patch(JS_PARTSPREVIEW, [
        ("the drag scroll's arithmetic",
         "\nwindow.L.Control.PartsPreview = window.L.Control.extend({\n",
         "\n" + SLIDE_PANEL_SCROLL_MATH + "window.L.Control.PartsPreview = window.L.Control.extend({\n"),
        ("the frame menu offers Paste where the engine reads the clipboard (the desktop apps)",
         "\t\t\tif (window.L.Browser.clipboardApiAvailable || window.ThisIsTheMacOSApp) {\n",
         "\t\t\t// euoffice: and wherever the engine reads the clipboard itself (the desktop apps)\n"
         "\t\t\tif (window.L.Browser.clipboardApiAvailable || window.ThisIsTheMacOSApp ||\n"
         "\t\t\t\twindow.mode.hasEngineClipboardProvider()) {\n"),
        ("the slide menu has Cut",
         "\t\t\tif (!(app.impress.hasOverviewPage && that._map._docLayer._selectedPart === 0)) {\n"
         "\t\t\t\tentries.push({\n\t\t\t\t\tid: 'copy',\n",
         "\t\t\tif (!(app.impress.hasOverviewPage && that._map._docLayer._selectedPart === 0)) {\n"
         "\t\t\t\t// euoffice (docs/EUOFFICE.md §18): Cut, as in PowerPoint (read-only keeps Copy alone)\n"
         "\t\t\t\tif (app.impress.getSelectedSlidesCount() < that._map._docLayer._parts) {\n"
         "\t\t\t\t\tentries.push({\n\t\t\t\t\t\tid: 'cut',\n\t\t\t\t\t\ttype: 'comboboxentry',\n"
         "\t\t\t\t\t\ttext: _('Cut'),\n\t\t\t\t\t\timg: 'Cut',\n\t\t\t\t\t\tclass: 'unoCut',\n"
         "\t\t\t\t\t\tpos: 0,\n\t\t\t\t\t});\n\t\t\t\t}\n"
         "\t\t\t\tentries.push({\n\t\t\t\t\tid: 'copy',\n"),
        ("the slide menu's Cut and Copy",
         "\t\t\t\tcase 'copy':\n\t\t\t\t\tthat._map._clip.clearSelection();\n"
         "\t\t\t\t\tthat._map._clip.setTextSelectionType('slide');\n"
         "\t\t\t\t\tthat._map._clip._execCopyCutPaste('copy', '.uno:CopySlide');\n\t\t\t\t\tbreak;\n",
         "\t\t\t\tcase 'cut': // euoffice (docs/EUOFFICE.md §18)\n\t\t\t\t\tthat._euCutSlides();\n\t\t\t\t\tbreak;\n"
         "\t\t\t\tcase 'copy':\n\t\t\t\t\tthat._euCopySlides();\n\t\t\t\t\tbreak;\n"),
        ("Paste lands after the one slide pasted at",
         "\t\t\tif (nPos !== undefined)\n\t\t\t\tthis._map.setPart(Math.max(0, nPos - 1));\n",
         "\t\t\t// euoffice (docs/EUOFFICE.md §18): after this one slide; the engine pastes after\n"
         "\t\t\t// the last selected slide, so the others are let go\n"
         "\t\t\tthis._selectOnlyPart(nPos !== undefined ? Math.max(0, nPos - 1) :\n"
         "\t\t\t\tthis._map._docLayer._selectedPart);\n"),
        ("previews looked for at most every 120 ms while a drag scrolls the panel",
         "\t_onScroll: function () {\n\t\tthis._ensureVisiblePreviews();\n\t},\n",
         "\t_onScroll: function () {\n"
         "\t\t// euoffice: a drag scrolls the panel every frame; the previews in view are\n"
         "\t\t// looked for at most every 120 ms then\n"
         "\t\tif (this._dragState) {\n\t\t\tif (!this._euScrollPreviewTimer)\n"
         "\t\t\t\tthis._euScrollPreviewTimer = setTimeout(() => {\n"
         "\t\t\t\t\tthis._euScrollPreviewTimer = null;\n\t\t\t\t\tthis._ensureVisiblePreviews();\n"
         "\t\t\t\t}, 120);\n\t\t\treturn;\n\t\t}\n"
         "\t\tthis._ensureVisiblePreviews();\n\t},\n"),
        ("past the panel's ends the drag goes on",
         "\t\tthis._partsPreviewCont.addEventListener('drop', this._handleContainerDrop.bind(this), false);\n"
         "\t\tthis._containerDnDHandlersAdded = true;\n",
         "\t\tthis._partsPreviewCont.addEventListener('drop', this._handleContainerDrop.bind(this), false);\n"
         "\t\t// euoffice (docs/EUOFFICE.md §18): past the panel's ends the drag goes on\n"
         "\t\tdocument.addEventListener('dragover', this._euDocumentDragOver.bind(this), true);\n"
         "\t\tdocument.addEventListener('drop', this._euDocumentDrop.bind(this), true);\n"
         "\t\tthis._containerDnDHandlersAdded = true;\n"),
        ("the long-press drag (phone) is the mouse's drag",
         old_touch, SLIDE_PANEL_TOUCH_NEW),
        ("dragging several selected slides: the engine's selection made the same first",
         "\t\tif (partsPreview._map._docLayer && !alreadySelected)\n\t\t{\n",
         "\t\t// euoffice (docs/EUOFFICE.md §18): the engine moves the current slide too\n"
         "\t\tif (alreadySelected)\n\t\t\tpartsPreview._euMatchServerSelection(partId);\n"
         "\t\tif (partsPreview._map._docLayer && !alreadySelected)\n\t\t{\n"),
        ("the drag state's scroll fields",
         "\t\t\tpointer: null,\n\t\t\tautoScrollId: null\n\t\t};",
         "\t\t\tpointer: null,\n\t\t\tautoScrollId: null,\n"
         "\t\t\tautoScrollTimer: null, // euoffice (docs/EUOFFICE.md §18)\n"
         "\t\t\tautoScrollLast: null,\n\t\t\tautoScrollCarry: 0,\n"
         "\t\t\teuOutside: false,\n\t\t\teuGaps: []\n\t\t};", 2),
        ("the space of the dragged slides stays inside the panel",
         "\t\t\tthis._partsPreviewCont.style[state.stackSpaceProperty] = stackSpace + 'px';\n",
         "\t\t\t// euoffice (docs/EUOFFICE.md §18): inside the panel's own height. The panel is\n"
         "\t\t\t// at most 95 % of its column, and that limit left the padding out, so with several\n"
         "\t\t\t// slides dragged the panel grew past the column's bottom, its bottom edge (where\n"
         "\t\t\t// the drag scrolls) out of sight: dragging low did not scroll.\n"
         "\t\t\tthis._partsPreviewCont.style.boxSizing = 'border-box';\n"
         "\t\t\tthis._partsPreviewCont.style[state.stackSpaceProperty] = stackSpace + 'px';\n"),
        ("back over the panel",
         "\t\t\te.dataTransfer.dropEffect = importDrag ? 'copy' : 'move';\n",
         "\t\t\te.dataTransfer.dropEffect = importDrag ? 'copy' : 'move';\n"
         "\t\tstate.euOutside = false; // euoffice: back over the panel\n"),
        ("leaving past an end keeps the drag scrolling",
         "\t\tthis._closeDropGap(state);\n\t\tstate.insertIndex = null;\n\t\tstate.pointer = null;\n\t},\n",
         "\t\t// euoffice (docs/EUOFFICE.md §18): leaving past the end it was scrolling to\n"
         "\t\t// (the pointer in that end's zone), the drag keeps the gap and keeps scrolling\n"
         "\t\tconst lastSpeed = state.pointer ? this._euAutoScrollSpeed(state.pointer) : 0;\n"
         "\t\tconst leave = { x: e.clientX, y: e.clientY };\n"
         "\t\tif (lastSpeed && !this._euSideways(leave)) {\n"
         "\t\t\tstate.euOutside = true;\n"
         "\t\t\tstate.pointer = this._euPastScrollEnd(leave) &&\n"
         "\t\t\t\tMath.sign(this._euAutoScrollSpeed(leave)) === Math.sign(lastSpeed) ?\n"
         "\t\t\t\tleave : this._euJustPast(state.pointer);\n"
         "\t\t\tthis._ensureAutoScroll();\n\t\t\treturn;\n\t\t}\n"
         "\t\tthis._closeDropGap(state);\n\t\tstate.insertIndex = null;\n\t\tstate.pointer = null;\n\t},\n"),
        ("the insertion point judged without the gap: the margins now",
         "\t\tconst pointerPosition = horizontal ? state.pointer.x : state.pointer.y;\n\n\t\tlet insertIndex",
         "\t\tconst pointerPosition = horizontal ? state.pointer.x : state.pointer.y;\n"
         "\t\tconst gapMargins = state.grid ? [] : this._euGapMargins(state); // euoffice\n\n\t\tlet insertIndex"),
        ("the insertion point judged without the gap: the frames",
         "\t\t\t\tconst middle = horizontal ?\n\t\t\t\t\trect.left + rect.width / 2 : rect.top + rect.height / 2;\n"
         "\t\t\t\tpointerBefore = pointerPosition < middle;\n",
         "\t\t\t\t// euoffice: where the frame is without the drop gap\n"
         "\t\t\t\tconst middle = (horizontal ?\n\t\t\t\t\trect.left + rect.width / 2 : rect.top + rect.height / 2) -\n"
         "\t\t\t\t\tthis._euGapShift(gapMargins, frame);\n"
         "\t\t\t\tpointerBefore = pointerPosition < middle;\n"),
        ("the insertion point judged without the gap: a section's header",
         "\t\t\tconst middle = useX ?\n\t\t\t\trect.left + rect.width / 2 : rect.top + rect.height / 2;\n",
         "\t\t\tconst middle = (useX ?\n\t\t\t\trect.left + rect.width / 2 : rect.top + rect.height / 2) -\n"
         "\t\t\t\tthis._euGapShift(gapMargins, boundaryHeader); // euoffice\n"),
        ("the gap's frames remembered",
         "\t\t\t\tgapFrame.style[this._gapMarginProperty(gapSide)] = state.gapSize + 'px';\n",
         "\t\t\t\tthis._euTrackGap(state, gapFrame, gapSide); // euoffice\n"
         "\t\t\t\tgapFrame.style[this._gapMarginProperty(gapSide)] = state.gapSize + 'px';\n"),
        # before the drag scroll is replaced: its new text has these two lines too
        ("the drag scroll's timer ends with the drag",
         "\t\tif (state.autoScrollId !== null)\n\t\t\tcancelAnimationFrame(state.autoScrollId);\n",
         "\t\tif (state.autoScrollId !== null)\n\t\t\tcancelAnimationFrame(state.autoScrollId);\n"
         "\t\tclearTimeout(state.autoScrollTimer); // euoffice\n"),
        ("the drag scroll",
         SLIDE_PANEL_AUTOSCROLL_OLD, SLIDE_PANEL_AUTOSCROLL_NEW),
    ])
    # item 14: copying slides never renames the originals (engine, sd)
    t.patch(ENGINE_SLS_CLIPBOARD, [
        ("item 14: remember the pages renamed for the copy",
         "    sal_Int32 nUniqueID = 0;\n    while (aSelectedPages.HasMoreElements())\n",
         "    sal_Int32 nUniqueID = 0;\n"
         "    std::vector<std::pair<SdPage*, OUString>> aRenamedPages; // euoffice: item 14\n"
         "    while (aSelectedPages.HasMoreElements())\n"),
        ("item 14: each renamed page and its name",
         "                if ( bUnique )\n                    pDescriptor->GetPage()->SetName(sUniqueName);\n",
         "                if ( bUnique )\n                {\n"
         "                    aRenamedPages.emplace_back(pDescriptor->GetPage(), sOrigName); // euoffice: item 14\n"
         "                    pDescriptor->GetPage()->SetName(sUniqueName);\n                }\n"),
        ("item 14: the names given back once the copy holds its pages",
         "        pTransferable->SetPageBookmarks (std::move(aBookmarkList), !bDrag, bMergeMasterPagesOnly);\n    }\n",
         "        pTransferable->SetPageBookmarks (std::move(aBookmarkList), !bDrag, bMergeMasterPagesOnly);\n    }\n"
         + SLS_CLIPBOARD_RESTORE),
    ])
    t.patch(JS_CLIPBOARD, [
        ("a paste the page cannot read goes to the engine (the desktop apps)",
         "\t\tif (content == null) {\n\t\t\twindow.app.console.log('Nothing we can paste on the clipboard');\n"
         "\t\t\treturn;\n\t\t}\n",
         "\t\tif (content == null) {\n"
         "\t\t\t// euoffice (docs/EUOFFICE.md §18): in the desktop apps the engine reads the\n"
         "\t\t\t// clipboard itself, and a copy of slides or shapes offers the page nothing it\n"
         "\t\t\t// can read (no HTML, no text, no picture file): the engine pastes it.\n"
         "\t\t\tif (window.mode.hasEngineClipboardProvider()) {\n"
         "\t\t\t\tthis._doInternalPaste(this._map, usePasteKeyEvent);\n\t\t\t\treturn;\n\t\t\t}\n"
         "\t\t\twindow.app.console.log('Nothing we can paste on the clipboard');\n"
         "\t\t\treturn;\n\t\t}\n"),
    ])


# The slide panel's keys, laid with the other edits of Map.Keyboard.js (one patch per file).
SLIDE_PANEL_KEY_EDITS = [
    ("the slide panel: Ctrl+X cuts the selected slides, Ctrl+V pastes after the current one",
     "\t\telse if (ev.ctrlKey && !ev.altKey && this.keyCodes.C.includes(ev.keyCode)) {\n"
     "\t\t\tapp.map._clip.clearSelection();\n\t\t\tapp.map._clip.setTextSelectionType('slide');\n\t\t}\n",
     "\t\t// euoffice (docs/EUOFFICE.md §18): cut and paste slides in the panel\n"
     "\t\telse if (this._isCtrlKey(ev) && !ev.altKey && !ev.shiftKey && ev.type === 'keydown'\n"
     "\t\t\t&& this.keyCodes.X.includes(ev.keyCode)) {\n"
     "\t\t\tev.preventDefault();\n\t\t\tapp.map._docLayer._preview._euCutSlides();\n\t\t}\n"
     "\t\telse if (this._isCtrlKey(ev) && !ev.altKey && !ev.shiftKey && ev.type === 'keydown'\n"
     "\t\t\t&& this.keyCodes.V.includes(ev.keyCode)) {\n"
     "\t\t\tapp.map._docLayer._preview._euPasteSlidesKey(ev);\n\t\t}\n"
     "\t\telse if (ev.ctrlKey && !ev.altKey && this.keyCodes.C.includes(ev.keyCode)) {\n"
     "\t\t\tif (ev.type === 'keydown') // euoffice: the engine copies what is selected here\n"
     "\t\t\t\tapp.map._docLayer._preview._euMatchServerSelection();\n"
     "\t\t\tapp.map._clip.clearSelection();\n\t\t\tapp.map._clip.setTextSelectionType('slide');\n\t\t}\n"),
]


def lay_cross_pocheck(t):
    """PATCH (the phone tree, a build-system line): a cross build with translations runs the engine's
    `pocheck` over the .po files, but upstream's list of tools built for the build machine leaves it
    out, so the first phone build stopped at "pocheck: not found" (2026-11-22, coda-26.04.5.3-1)."""
    t.patch(ENGINE_BUILD_TOOLS, [
        ("pocheck is a build-side tool too",
         "\t\tmakedepend \\\n",
         "\t\tmakedepend \\\n\t\tpocheck \\\n"),
    ])


# The family's apps, for the phone's <queries> (eu-seam's list; euoffice may call them).
FAMILY = ["com.eumeter.app", "com.eumeter.eufiles", "com.eumeter.euview", "com.eumeter.eumessages",
          "com.eumeter.keys", "com.eumeter.eulock", "com.eumeter.eumail"]


class Tree:
    def __init__(self, src):
        self.src = os.path.abspath(src)
        if not os.path.isdir(os.path.join(self.src, ".git")) and not os.path.isfile(os.path.join(self.src, ".git")):
            sys.exit(f"no git tree at {self.src} (run euoffice/fetch.sh)")
        self.changed = 0
        # Further edits of a file kept in another layer file, appended to that file's one list
        # (layer_mouse.EDITS: {path: [edits]}); set by the apply script that lays them.
        self.extra = {}
        self.patched = set()

    def upstream(self, rel):
        r = subprocess.run(["git", "-C", self.src, "show", f"HEAD:{rel}"], capture_output=True)
        if r.returncode != 0:
            sys.exit(f"upstream has no {rel} at this release: mend the layer (euoffice/CLAUDE.md)")
        return r.stdout.decode("utf-8")

    def write(self, rel, text):
        path = os.path.join(self.src, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if os.path.exists(path) and open(path, encoding="utf-8").read() == text:
            return
        open(path, "w", encoding="utf-8").write(text)
        self.changed += 1

    def write_bytes(self, rel, data):
        """A binary file the layer makes (a blank document): laid, or put in place of upstream's own."""
        path = os.path.join(self.src, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if os.path.exists(path) and open(path, "rb").read() == data:
            return
        open(path, "wb").write(data)
        self.changed += 1

    def patch(self, rel, edits):
        """edits: [(name, old, new[, count])] applied in order to upstream's text of rel."""
        text = self.upstream(rel)
        self.patched.add(rel)
        for e in list(edits) + list(self.extra.get(rel, [])):
            name, old, new = e[:3]
            count = e[3] if len(e) > 3 else 1
            n = text.count(old)
            if n != count:
                sys.exit(f"edit '{name}': expected {count} of the text in {rel}, found {n}. Upstream moved it; mend this edit.")
            text = text.replace(old, new)
        self.write(rel, text)

    def overlay(self, rel, source):
        """A layer-only file of ours, laid beside upstream's (never over one of theirs)."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"overlay '{rel}' would replace an upstream file: that is a patch, not an overlay")
        self.write(rel, open(source, encoding="utf-8").read())

    def lay(self, rel, text):
        """A layer-only file whose content the layer makes (from layer.py's lists), laid beside upstream's."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"'{rel}' would replace an upstream file: that is a patch, not an overlay")
        self.write(rel, text)

    def copy_upstream(self, src_rel, rel):
        """A layer-only file whose content is another upstream file (binary-safe), laid beside theirs."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"copy '{rel}' would replace an upstream file: that is a patch, not an overlay")
        data = subprocess.run(["git", "-C", self.src, "show", f"HEAD:{src_rel}"], capture_output=True)
        if data.returncode != 0:
            sys.exit(f"upstream has no {src_rel} at this release: mend the layer (euoffice/CLAUDE.md)")
        path = os.path.join(self.src, rel)
        if os.path.exists(path) and open(path, "rb").read() == data.stdout:
            return
        open(path, "wb").write(data.stdout)
        self.changed += 1

    def remove(self, rel):
        """Takes away a layer-only file an older layer laid and this one no longer does."""
        path = os.path.join(self.src, rel)
        if os.path.exists(path):
            os.remove(path); self.changed += 1
