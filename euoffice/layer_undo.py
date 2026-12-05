"""euoffice (Jim 2026-12-02): "when ctrl z undo everything back to last saved place, so its same as saved
version, should take away the orb since not actually unsaved changes."

The orb is the tab's unsaved-changes dot (branding.css, pass 12), drawn from the engine's
.uno:ModifiedStatus; closing asks "Save changes?" from the same state (layer_use.py). So the fix is the
engine's: undo or redo back to the state the document had when it was last saved (or opened) makes the
document unmodified again.

Collabora first: the engine already has the means. The undo stack (svl's SfxUndoManager) carries marks
(MarkTopUndoAction / HasTopUndoActionMark / RemoveMark), and Writer uses one for exactly this (sw's
UndoManager::m_UndoSaveMark: set where the document is reset to unmodified, checked after each undo and
redo). Calc, Impress and Draw never had it. They take it here, in ONE place, sfx2's
SfxObjectShell::SetModified, which every save and load passes through (SetModified(false); autosave's and
recovery's copies are "store to" and never call it):

- SetModified(false) in Calc, Impress or Draw marks the top of the document's undo stack (the old mark
  moved) and listens to that stack (an SfxUndoListener, the interface the engine's own UNO undo manager
  uses).
- After an undo or redo (Ctrl+Z, Ctrl+Y, the toolbar, the undo list jumping several steps: all run
  through the stack), once the request is over (a posted event: Calc defers its own "modified" while
  paint is locked for several steps), the document is unmodified again if the stack's top is the mark.
- A change that comes with no new undo step leaves the top on the mark: merged into the marked step
  (typing on, nudges, Calc's merges) or not undoable at all (some settings). Its check, posted the same
  way, takes the mark away: the saved state can no longer be reached by undo, so it stays modified until
  saved. A new step after undoing below the mark drops the redo steps and the mark with them; steps
  trimmed off the bottom past the undo limit take the mark with them (svl moves the empty-stack mark
  too, fdo#66071).

Writer keeps its own (it would be the same thing twice). Desktop tree; the phone's engine is built
apart (it has no tab orb).
"""

EDITS = {}


def edit(rel, *items):
    EDITS.setdefault(rel, []).extend(items)


OBJMISC = "engine/sfx2/source/doc/objmisc.cxx"
OBJXTOR = "engine/sfx2/source/doc/objxtor.cxx"

SAVEPOINT = r'''// euoffice (Jim 2026-12-02): undo or redo back to the state the document had when it was last saved or
// opened counts as no change (the unsaved-changes orb goes, closing asks nothing). Writer has this of its
// own (sw's UndoManager::m_UndoSaveMark); Calc, Impress and Draw take it here: the undo stack is marked
// wherever the document becomes unmodified (a save, a load) and an undo or redo that lands on the mark
// makes it unmodified again. A change that brings no new undo step while the top is the mark (merged into
// the marked step, or not undoable) takes the mark away: the saved state can no longer be reached.
namespace
{
struct EuSavePoint;

class EuSavePointListener final : public SfxUndoListener
{
    SfxObjectShell& m_rShell;
    SfxUndoManager& m_rMgr;
    void moved();
    void added();
    void forget();

public:
    EuSavePointListener(SfxObjectShell& rShell, SfxUndoManager& rMgr)
        : m_rShell(rShell)
        , m_rMgr(rMgr)
    {
    }
    SfxUndoManager& manager() const { return m_rMgr; }
    void actionUndone(const OUString&) override { moved(); }
    void actionRedone(const OUString&) override { moved(); }
    void undoActionAdded(const OUString&) override { added(); }
    void cleared() override { forget(); }
    void clearedRedo() override {}
    void resetAll() override { forget(); }
    void listActionEntered(const OUString&) override {}
    void listActionLeft(const OUString&) override {}
    void listActionCancelled() override {}
};

struct EuSavePoint
{
    SfxUndoManager* pMgr = nullptr; // compared with the shell's own, never used once it is not
    UndoStackMark nMark = MARK_INVALID;
    bool bMoved = false; // an undo or redo ran: its check is posted
    bool bChanged = false; // a change while the top was the mark: its check is posted
    bool bAdded = false; // a step added while the document was unmodified: its check is posted
    // text being edited in a box (svx's text edit, its own undo history): its changes come as ONE step
    // when the edit ends, so a change meanwhile does not take the mark away
    std::unordered_set<const void*> aEditing;
    bool bEditFromSaved = false; // the edit began at the save point
    bool bClearing = false;
    // one per manager met; they are never removed from one: the managers die with the shell
    std::vector<std::unique_ptr<EuSavePointListener>> aListeners;
};

std::unordered_map<const SfxObjectShell*, EuSavePoint>& euSavePoints()
{
    static std::unordered_map<const SfxObjectShell*, EuSavePoint> aPoints;
    return aPoints;
}

EuSavePoint* euSavePointOf(const SfxObjectShell* pShell)
{
    auto it = euSavePoints().find(pShell);
    return it == euSavePoints().end() ? nullptr : &it->second;
}

// the shell's undo manager, if the mark is in it
SfxUndoManager* euSavePointManager(SfxObjectShell& rShell, const EuSavePoint& r)
{
    if (r.nMark == MARK_INVALID || !r.pMgr)
        return nullptr;
    SfxUndoManager* pMgr = rShell.GetUndoManager();
    return pMgr == r.pMgr ? pMgr : nullptr;
}

void euSavePointMovedCheck(void* pInstance, void*)
{
    SfxObjectShell* pShell = static_cast<SfxObjectShell*>(pInstance);
    EuSavePoint* r = euSavePointOf(pShell);
    if (!r || !r->bMoved)
        return;
    r->bMoved = false;
    SfxUndoManager* pMgr = euSavePointManager(*pShell, *r);
    if (!pMgr || pMgr->IsInListAction() || !pMgr->HasTopUndoActionMark(r->nMark)
        || !pShell->IsModified() || !pShell->IsEnableSetModified())
        return;
    r->bClearing = true;
    pShell->SetModified(false);
    r->bClearing = false;
}

void euSavePointChangedCheck(void* pInstance, void*)
{
    SfxObjectShell* pShell = static_cast<SfxObjectShell*>(pInstance);
    EuSavePoint* r = euSavePointOf(pShell);
    if (!r || !r->bChanged)
        return;
    r->bChanged = false;
    if (r->bMoved)
        return; // an undo or redo since: its own check decides
    if (!r->aEditing.empty())
        return; // text being edited: its step comes when the edit ends
    SfxUndoManager* pMgr = euSavePointManager(*pShell, *r);
    if (pMgr && pMgr->HasTopUndoActionMark(r->nMark))
    {
        pMgr->RemoveMark(r->nMark);
        r->nMark = MARK_INVALID;
    }
}

void EuSavePointListener::moved()
{
    EuSavePoint* r = euSavePointOf(&m_rShell);
    if (!r || r->bClearing || r->pMgr != &m_rMgr || r->bMoved)
        return;
    r->bMoved = true;
    Application::PostUserEvent(LINK_NONMEMBER(static_cast<void*>(&m_rShell), euSavePointMovedCheck));
}

// a step the document took without becoming modified (Calc adds "Edit Drawing Style" as an .xlsx finishes
// loading): still the saved state, so the mark follows it; a real change is modified by the time this runs
void euSavePointAddedCheck(void* pInstance, void*)
{
    SfxObjectShell* pShell = static_cast<SfxObjectShell*>(pInstance);
    EuSavePoint* r = euSavePointOf(pShell);
    if (!r || !r->bAdded)
        return;
    r->bAdded = false;
    SfxUndoManager* pMgr = euSavePointManager(*pShell, *r);
    if (!pMgr || r->bMoved || pShell->IsModified() || pMgr->IsInListAction()
        || pMgr->HasTopUndoActionMark(r->nMark))
        return;
    pMgr->RemoveMark(r->nMark);
    r->nMark = pMgr->MarkTopUndoAction();
}

void EuSavePointListener::added()
{
    EuSavePoint* r = euSavePointOf(&m_rShell);
    if (!r || r->bClearing || r->pMgr != &m_rMgr || r->nMark == MARK_INVALID || r->bAdded
        || m_rShell.IsModified())
        return;
    r->bAdded = true;
    Application::PostUserEvent(LINK_NONMEMBER(static_cast<void*>(&m_rShell), euSavePointAddedCheck));
}

// a text edit that began at the save point ended without a step: the text is as it was (typed and undone in
// the box, or never changed), so the document is as saved again
void euSavePointEditCheck(void* pInstance, void*)
{
    SfxObjectShell* pShell = static_cast<SfxObjectShell*>(pInstance);
    EuSavePoint* r = euSavePointOf(pShell);
    if (!r || !r->bEditFromSaved || !r->aEditing.empty())
        return;
    r->bEditFromSaved = false;
    SfxUndoManager* pMgr = euSavePointManager(*pShell, *r);
    if (!pMgr || r->bMoved || pMgr->IsInListAction() || !pMgr->HasTopUndoActionMark(r->nMark)
        || !pShell->IsModified() || !pShell->IsEnableSetModified())
        return;
    r->bClearing = true;
    pShell->SetModified(false);
    r->bClearing = false;
}

void EuSavePointListener::forget()
{
    // the stack was emptied: its marks are gone and their numbers start again
    EuSavePoint* r = euSavePointOf(&m_rShell);
    if (!r || r->pMgr != &m_rMgr)
        return;
    r->nMark = MARK_INVALID;
    // emptied while unmodified (Calc empties it as a load ends): the empty stack is the saved state
    if (!m_rShell.IsModified() && !m_rMgr.IsInListAction())
        r->nMark = m_rMgr.MarkTopUndoAction();
}

bool euSavePointKept(const SfxObjectShell& rShell)
{
    const OUString& rService = rShell.GetFactory().GetDocumentServiceName();
    return rService == "com.sun.star.sheet.SpreadsheetDocument"
           || rService == "com.sun.star.presentation.PresentationDocument"
           || rService == "com.sun.star.drawing.DrawingDocument";
}

void euSavePointSetModified(SfxObjectShell& rShell, bool bModified)
{
    EuSavePoint* r = euSavePointOf(&rShell);
    if (bModified)
    {
        if (!r || r->bClearing || r->bMoved || r->bChanged)
            return;
        SfxUndoManager* pMgr = euSavePointManager(rShell, *r);
        if (!pMgr || pMgr->IsDoing() || !pMgr->HasTopUndoActionMark(r->nMark))
            return;
        // the change's own undo step may come just after this call: decided once the request is over
        r->bChanged = true;
        Application::PostUserEvent(LINK_NONMEMBER(static_cast<void*>(&rShell), euSavePointChangedCheck));
        return;
    }
    if ((r && r->bClearing) || !euSavePointKept(rShell))
        return;
    SfxUndoManager* pMgr = rShell.GetUndoManager();
    if (!r)
        r = &euSavePoints()[&rShell];
    if (r->pMgr != pMgr)
    {
        r->pMgr = nullptr; // an earlier manager is never touched again
        r->nMark = MARK_INVALID;
    }
    if (!pMgr)
        return;
    r->bChanged = false;
    if (r->nMark != MARK_INVALID)
    {
        if (pMgr->HasTopUndoActionMark(r->nMark))
            return; // already here
        pMgr->RemoveMark(r->nMark);
        r->nMark = MARK_INVALID;
    }
    if (!r->pMgr)
    {
        bool bListening = false;
        for (const auto& pListener : r->aListeners)
            bListening = bListening || &pListener->manager() == pMgr;
        if (!bListening)
        {
            r->aListeners.push_back(std::make_unique<EuSavePointListener>(rShell, *pMgr));
            pMgr->AddUndoListener(*r->aListeners.back());
        }
        r->pMgr = pMgr;
    }
    if (!pMgr->IsInListAction()) // no saved state inside a step still open
        r->nMark = pMgr->MarkTopUndoAction();
}
}

void euSavePointForget(const SfxObjectShell* pShell) { euSavePoints().erase(pShell); }

// svx's SdrObjEditView, as a text edit in a box begins and ends (svdedxv.cxx)
void euSavePointTextEdit(SfxObjectShell* pShell, const void* pView, bool bBegin)
{
    EuSavePoint* r = pShell ? euSavePointOf(pShell) : nullptr;
    if (!r)
        return;
    if (bBegin)
    {
        if (r->aEditing.empty())
        {
            SfxUndoManager* pMgr = euSavePointManager(*pShell, *r);
            r->bEditFromSaved = pMgr && pMgr->IsUndoEnabled() && !pShell->IsModified()
                                && pMgr->HasTopUndoActionMark(r->nMark);
        }
        r->aEditing.insert(pView);
        return;
    }
    if (!r->aEditing.erase(pView) || !r->aEditing.empty() || !r->bEditFromSaved)
        return;
    Application::PostUserEvent(LINK_NONMEMBER(static_cast<void*>(pShell), euSavePointEditCheck));
}

'''

edit(OBJMISC,
     ("save point: the undo stack and the maps",
      "#include <sfx2/viewsh.hxx>\n",
      "#include <sfx2/viewsh.hxx>\n#include <svl/undo.hxx> // euoffice: the save point\n#include <memory>\n"
      "#include <unordered_map>\n#include <unordered_set>\n#include <vector>\n", 1),
     ("save point: marked and checked (Calc, Impress, Draw)",
      "\n\nvoid SfxObjectShell::SetModified( bool bModifiedP )\n{\n",
      "\n\n" + SAVEPOINT + "void SfxObjectShell::SetModified( bool bModifiedP )\n{\n"),
     ("save point: every change of the modified state passes it",
      "    if( !IsEnableSetModified() )\n        return;\n\n    if( pImpl->m_bIsModified != bModifiedP )\n",
      "    if( !IsEnableSetModified() )\n        return;\n\n"
      "    if (!pImpl->bClosing)\n        euSavePointSetModified(*this, bModifiedP); // euoffice\n\n"
      "    if( pImpl->m_bIsModified != bModifiedP )\n"))

edit(OBJXTOR,
     ("save point: forgotten with its shell",
      "SfxObjectShell::~SfxObjectShell()\n{\n",
      "void euSavePointForget(const SfxObjectShell* pShell); // euoffice: objmisc.cxx\n\n"
      "SfxObjectShell::~SfxObjectShell()\n{\n    euSavePointForget(this); // euoffice\n"))


# Writer's own save point (upstream) had a hole, seen live: text typed right after a save JOINED the saved undo
# step (typing groups into the last step), so the mark stayed on top: undo took away the saved text and the new
# together, and redo then called the document unchanged though it held the new text: closing asked nothing and
# the new text was lost. While the document is unmodified (it is at the save point), an edit starts a step of its
# own (typing, overwriting, deleting, deleting with changes tracked); grouping goes on from the next keystroke.
SWDCO = "engine/sw/source/core/doc/DocumentContentOperationsManager.cxx"
EU_SAVED = "m_rDoc.getIDocumentState().IsModified() /* euoffice: never into the saved step */"
edit(SWDCO,
     ("save point (Writer): overwriting starts its own step at the save point",
      "                if (pUndoOW)\n                {\n                    // if CanGrouping() returns true it's already merged\n",
      "                if (pUndoOW && (nCnt > 0 || " + EU_SAVED + "))\n                {\n"
      "                    // if CanGrouping() returns true it's already merged\n"),
     ("save point (Writer): typing starts its own step at the save point",
      "            if (pUndoInsert && pUndoInsert->CanGrouping(rPos))\n",
      "            if (pUndoInsert && " + EU_SAVED + " && pUndoInsert->CanGrouping(rPos))\n"),
     ("save point (Writer): a tracked deletion starts its own step at the save point",
      "            bool const bMerged = pUndoRedlineDel\n                && pUndoRedlineDel->CanGrouping(*undos.front());\n",
      "            bool const bMerged = pUndoRedlineDel && " + EU_SAVED + "\n"
      "                && pUndoRedlineDel->CanGrouping(*undos.front());\n"),
     ("save point (Writer): deleting starts its own step at the save point",
      "            if (pUndoDelete)\n            {\n                bMerged = pUndoDelete->CanGrouping(m_rDoc, rPam);\n",
      "            if (pUndoDelete && " + EU_SAVED + ")\n            {\n"
      "                bMerged = pUndoDelete->CanGrouping(m_rDoc, rPam);\n"))


SVDEDXV = "engine/svx/source/svdraw/svdedxv.cxx"
EU_TEXTEDIT = ("void euSavePointTextEdit(SfxObjectShell* pShell, const void* pView, bool bBegin); "
               "// euoffice: sfx2's objmisc.cxx, the save point\n")
edit(SVDEDXV,
     ("save point: declared",
      "bool SdrObjEditView::SdrBeginTextEdit(SdrObject* pObj_, SdrPageView* pPV, vcl::Window* pWin,\n",
      EU_TEXTEDIT + "\nbool SdrObjEditView::SdrBeginTextEdit(SdrObject* pObj_, SdrPageView* pPV, vcl::Window* pWin,\n"),
     ("save point: a text edit begins (its changes come as one step when it ends)",
      "            SdrHint aHint(SdrHintKind::BeginEdit, *pTextObj);\n            GetModel().Broadcast(aHint);\n",
      "            SdrHint aHint(SdrHintKind::BeginEdit, *pTextObj);\n            GetModel().Broadcast(aHint);\n"
      "            if (SfxViewShell* pEuViewShell = GetSfxViewShell()) // euoffice: the save point\n"
      "                euSavePointTextEdit(pEuViewShell->GetObjectShell(), this, true);\n"),
     ("save point: … and ends",
      "SdrEndTextEditKind SdrObjEditView::SdrEndTextEdit(bool bDontDeleteReally)\n{\n",
      "SdrEndTextEditKind SdrObjEditView::SdrEndTextEdit(bool bDontDeleteReally)\n{\n"
      "    // euoffice: the save point told the edit is over, once the edit's step is in\n"
      "    struct EuEditEnd\n    {\n        SdrObjEditView& rView;\n        bool bWas;\n"
      "        ~EuEditEnd()\n        {\n            if (bWas)\n                if (SfxViewShell* pEuViewShell = rView.GetSfxViewShell())\n"
      "                    euSavePointTextEdit(pEuViewShell->GetObjectShell(), &rView, false);\n        }\n"
      "    } aEuEditEnd{ *this, IsTextEdit() };\n"))


def lay(t):
    """Patches the files no other list touched; desktop/apply.py puts EDITS in `t.extra` first, so a file
    another list also patches takes these at the end of its one list."""
    for rel, edits in EDITS.items():
        if rel not in t.patched:
            t.patch(rel, [] if any(e is edits[0] for e in t.extra.get(rel, [])) else edits)
