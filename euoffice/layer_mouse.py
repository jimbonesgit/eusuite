"""euoffice pass 13 (Jim 2026-11-30): the mouse and selection in the slide editor, made to behave as
PowerPoint's (docs/EUOFFICE_MOUSE.md: the families, their causes in Collabora's code, the fixes).

Collabora's model is kept: the engine draws the slide into tiles and owns the selection; the client's
canvas sections (MouseControl, ShapeHandlesSection and its handle sub-sections, SelectionRectangle …)
sit over the tiles and decide which mouse event goes where. Most of what Jim met is in that routing.

How it is laid: a file another layer file already patches gets these edits appended to its one list
(`Tree.extra`, set by desktop/apply.py), so each upstream file still has ONE list of edits, applied in
order from upstream's text; `lay(t)` patches the files no other list touches. Desktop and phone (but for the Qt window's files)."""

EDITS = {}


def edit(rel, *items):
    EDITS.setdefault(rel, []).extend(items)


# Engine edits are laid only once they have compiled here (a single file, its build's own command line):
# the other passes' builds lay this layer too. ENGINE_ON lists those that have.
import os
ENGINE_ON = set(os.environ.get('EUMOUSE_ENGINE_ON', '').split()) | {'engine/svx/source/svdraw/svdmrkv.cxx', 'engine/sd/source/ui/func/fupoor.cxx', 'engine/svx/source/svdraw/svdview.cxx', 'engine/sd/source/ui/view/sdview2.cxx', 'engine/svx/source/svdraw/svdedxv.cxx'}


def edit_engine(rel, *items):
    if rel in ENGINE_ON:
        edit(rel, *items)
    else:
        PENDING.setdefault(rel, []).extend(items)


PENDING = {}


def lay(t):
    for rel, edits in EDITS.items():
        if rel not in t.patched:
            t.patch(rel, [])


# ---- 6. Shift keeps the ratio; a picture's corners keep it by themselves (PowerPoint) -----------------
# Upstream (tile view): Ctrl AND Shift were needed for a shape, and for a picture the same keys turned the
# kept ratio off. PowerPoint: a picture's (and a video's) corner handles keep its ratio; Shift keeps it for
# any object; a side handle stretches one way unless Shift is held.
edit("browser/src/app/HandleScaling.ts",
     ("PowerPoint's ratio rule",
      "\tpublic static keepsRatio(\n\t\tevent: MouseEvent | undefined,\n\t\tcropMode: boolean,\n\t): boolean {\n\t\tif (cropMode) return false;\n",
      "\tpublic static keepsRatio(\n\t\tevent: MouseEvent | undefined,\n\t\tcropMode: boolean,\n\t\teuKind?: string,\n\t): boolean {\n\t\tif (cropMode) return false;\n"
      "\t\t// euoffice: PowerPoint's rule (kind: the handle, '1' to '8'; none = a corner)\n"
      "\t\tif (!RenderManager.isVectorRendering()) {\n"
      "\t\t\tconst corner = euKind === undefined || ['1', '3', '6', '8'].includes(euKind);\n"
      "\t\t\tconst shift = !!event?.shiftKey;\n"
      "\t\t\tconst context = app.map.context?.context;\n"
      "\t\t\tconst type = GraphicSelection.extraInfo?.typeString;\n"
      "\t\t\tconst picture = context === 'Graphic' || context === 'Media' || type === 'graphic' || type === 'media';\n"
      "\t\t\treturn shift || (picture && corner);\n\t\t}\n"),
     ("… the corner nearest the pointer's way, not only its x",
      "\t\tconst isVerticalHandler = ['2', '7'].includes(kind);\n\n\t\tconst primaryDelta = isVerticalHandler\n\t\t\t? point.pY - shape.center.pY\n\t\t\t: point.pX - shape.center.pX;\n",
      "\t\t// euoffice: a corner follows whichever way the pointer went further (upstream: always its x,\n"
      "\t\t// so a corner dragged downwards did nothing)\n"
      "\t\tconst euCorner = ['1', '3', '6', '8'].includes(kind);\n"
      "\t\tconst euByY = euCorner && Math.abs(point.pY - shape.center.pY) * shape.width > Math.abs(point.pX - shape.center.pX) * shape.height;\n"
      "\t\tconst isVerticalHandler = ['2', '7'].includes(kind) || euByY;\n\n\t\tconst primaryDelta = isVerticalHandler\n\t\t\t? point.pY - shape.center.pY\n\t\t\t: point.pX - shape.center.pX;\n"),
     ("… the direction of the other axis for a corner followed by its y",
      "\t\tconst direction = ['3', '4', '6', '2'].includes(kind) ? -1 : 1;\n",
      "\t\tconst direction = ['3', '4', '6', '2'].includes(kind) ? -1 : 1; // euoffice: 3 and 6 the same both ways\n"),
     )
edit("browser/src/canvas/sections/ShapeHandleScalingSubSection.ts",
     ("the handle says which rule applies (HandleScaling)",
      "\t\t\tconst keepRatio = HandleScaling.keepsRatio(e, this.sectionProperties.cropModeEnabled);\n",
      "\t\t\tconst keepRatio = HandleScaling.keepsRatio(e, this.sectionProperties.cropModeEnabled, ownInfo.kind); // euoffice\n"),
     ("… and while dragging",
      "\t\t\tHandleScaling.keepsRatio(e, this.sectionProperties.cropModeEnabled));\n",
      "\t\t\tHandleScaling.keepsRatio(e, this.sectionProperties.cropModeEnabled, this.sectionProperties.ownInfo.kind)); // euoffice\n"),
     )

# ---- 7. Hit areas: a handle is drawn at its native size and caught over a usable one --------------------
# Upstream: a handle was hit only over the 8 CSS px it is drawn in (pass 10 made it 8): 6 device px at
# Jim's 133 %. Windows/PowerPoint catch a handle about 2-3 px around what they draw.
edit("browser/src/canvas/sections/ShapeHandleSubSection.ts",
     ("a handle is caught over 18 CSS px around its middle, drawn as it was",
      "\tonTextCursorVisibility(event: any): void {\n",
      "\t// euoffice: caught over a usable area, drawn at its own size (Jim 2026-11-30: \"tiny hit boxes\")\n"
      "\tisHit(point: number[]): boolean {\n"
      "\t\tif (super.isHit(point)) return true;\n"
      "\t\tconst reach = Math.max(0, (18 * app.dpiScale - Math.min(this.size[0], this.size[1])) / 2);\n"
      "\t\tconst x = this.myTopLeft[0] + (this.documentObject && app.map._docLayer.isCalcRTL() ? -this.size[0] : 0);\n"
      "\t\tconst y = this.myTopLeft[1];\n"
      "\t\treturn point[0] >= x - reach && point[0] <= x + this.size[0] + reach &&\n"
      "\t\t\tpoint[1] >= y - reach && point[1] <= y + this.size[1] + reach;\n\t}\n\n"
      "\tonTextCursorVisibility(event: any): void {\n"),
     )

# ---- 14. Alignment lines only while something is being dragged ------------------------------------------
# Upstream: what the last drag snapped to stayed found after the button came up (forget() only on Esc),
# and was drawn on every redraw of the selection's section.
edit("browser/src/canvas/sections/ShapeHandlesSection.ts",
     ("the alignment lines only while a drag runs",
      "\t\telse this.sectionProperties.snap.draw(this);\n",
      "\t\telse if (this.containerObject.isDraggingSomething()) this.sectionProperties.snap.draw(this); // euoffice\n"),
     )

# ---- 16. A right click's menu opens beside the pointer, not under it ------------------------------------
# The menu's first entry sat under the pointer: a left click that did not move (to close the menu) ran it
# (Paste). GTK and Windows open a menu a few pixels off the pointer for the same reason.
edit("browser/src/control/jsdialog/Control.ContextMenu.ts",
     ("the menu opens 3 px off the pointer",
      "\t\tmenuPosEl.style.left = position.x + 'px';\n\t\tmenuPosEl.style.top = position.y + 'px';\n",
      "\t\t// euoffice: off the pointer, so a click that did not move runs nothing\n"
      "\t\tconst euOff = keyboardInvoked || this._editEngine ? 0 : 3;\n"
      "\t\tmenuPosEl.style.left = position.x + euOff + 'px';\n\t\tmenuPosEl.style.top = position.y + euOff + 'px';\n"),
     )

# ---- 19. Contextual tabs appear, the tab one is on stays (PowerPoint, Word) ------------------------------
# Upstream switched to the tab of every new context (Table Design on each click in the same table, Shape
# on a click into a text box) and back to Home whenever the context ended. Now a tab changes only when the
# one shown has gone (its object is no longer chosen): then Home.
edit("browser/src/control/Control.Notebookbar.js",
     ("a contextual tab is offered, not switched to",
      "\t\tif (contextTab) {\n",
      "\t\t// euoffice: the tab shown stays while it is still there\n"
      "\t\tconst euStays = !!currentlySelectedTab &&\n"
      "\t\t\t!$('#' + currentlySelectedTab.name + '-tab-label').hasClass('hidden');\n"
      "\t\tif (euStays && (contextTab || defaultTab)) {\n"
      "\t\t\tthis.updateButtonVisibilityForContext(requestedContext, currentlySelectedTab.id || (contextTab || defaultTab).attr('id'));\n"
      "\t\t\treturn;\n\t\t}\n"
      "\t\tif (contextTab && defaultTab && !inPlaceEditTransition) {\n"
      "\t\t\tdefaultTab.click();\n"
      "\t\t\tthis.updateButtonVisibilityForContext(requestedContext, defaultTab.attr('id'));\n"
      "\t\t\treturn;\n\t\t}\n\n"
      "\t\tif (contextTab) {\n"),
     )

# ---- 10. The rubber band only when the engine is marking objects -----------------------------------------
# Upstream drew it on every drag that began on the document and on no handle, also while text was being
# selected (Jim: "i see select like square forming (shouldnt be there, im over text anyway)").
edit("browser/src/canvas/sections/ImpressSelectionRectangle.ts",
     ("no rubber band over text being selected, and none in its first moment",
      "\t\t\tthis.sectionProperties.selectionSize = [\n",
      "\t\t\t// euoffice: the engine answers the press first: text (a caret, a selection) means no band\n"
      "\t\t\tif (app.file.textCursor.visible || TextSelections.isActive() ||\n"
      "\t\t\t\tDate.now() - (this.sectionProperties.euDownAt || 0) < 120) {\n"
      "\t\t\t\tthis.sectionProperties.selectionSize = null;\n\t\t\t\treturn;\n\t\t\t}\n"
      "\t\t\tthis.sectionProperties.selectionSize = [\n"),
     ("… when the press was",
      "\t\tthis.sectionProperties.positionOnMouseDown = point;\n",
      "\t\tthis.sectionProperties.positionOnMouseDown = point;\n\t\tthis.sectionProperties.euDownAt = Date.now(); // euoffice\n"),
     )

# ---- 3, 4, 10. One way to click a box: its text is text, its edge is the box (PowerPoint) ------------------
# Upstream: a chosen object's section covered all of it, so a press on the text of a chosen text box
# moved the box (drag) or was held 250 ms and re-sent (click), while the same press on the box not chosen
# went straight to the engine (caret, text selection); and while its text was edited, the section and all
# handles were switched off, so the box could then be neither moved nor resized. Now the section takes
# only the edge band (5 CSS px each side of the frame) and the area of the object that holds no text;
# a press on the text (the engine's text bounds, `innerTextRect`, overflow included) goes to the document
# as on any unchosen box. The same holds while the text is edited, so the edge moves the box then too.
EDGE = 5
edit("browser/src/canvas/sections/ShapeHandlesSection.ts",
     ("the selection's section is hit on its edge and where the object has no text",
      "\tonMouseEnter() {\n",
      "\t// euoffice: where the selection takes the mouse (a canvas point, core pixels): the band along\n"
      "\t// its frame, and inside it only where the object has no text (PowerPoint's text box)\n"
      "\tisHit(point: number[]): boolean {\n"
      f"\t\tconst band = {EDGE} * app.dpiScale;\n"
      "\t\tconst x1 = this.myTopLeft[0], y1 = this.myTopLeft[1];\n"
      "\t\tconst x2 = x1 + this.size[0], y2 = y1 + this.size[1];\n"
      "\t\tif (app.map._docLayer.isCalcRTL() || app.map.getDocType() === 'spreadsheet' || GraphicSelection.inPlaceActive)\n"
      "\t\t\treturn super.isHit(point);\n"
      "\t\tconst [x, y] = point;\n"
      "\t\tif (x < x1 - band || x > x2 + band || y < y1 - band || y > y2 + band) return false;\n"
      "\t\tconst onEdge = x < x1 + band || x > x2 - band || y < y1 + band || y > y2 - band;\n"
      "\t\tif (onEdge) return true;\n"
      "\t\treturn !this.euOnText(point);\n\t}\n\n"
      "\t// euoffice: whether a canvas point lies on the text of the selection (its text bounds, or, while\n"
      "\t// the text is edited or the object is a text frame, all of its inside)\n"
      "\tpublic euOnText(point: number[]): boolean {\n"
      "\t\tconst info = GraphicSelection.extraInfo;\n"
      "\t\tif (!info || info.isDraggable === false && !app.file.textCursor.visible) return false;\n"
      "\t\tconst textFrame = ['text', 'titleText', 'outlineText'].includes(info.typeString);\n"
      "\t\tif (app.file.textCursor.visible || textFrame) return true;\n"
      "\t\tconst r = info.innerTextRect;\n"
      "\t\tif (!Array.isArray(r) || r.length < 4 || (info.uniqueIds && info.uniqueIds.length > 1)) return false;\n"
      "\t\tconst text = new cool.SimpleRectangle(r[0], r[1], r[2], r[3]);\n"
      "\t\tconst dx = this.myTopLeft[0] - this.position[0], dy = this.myTopLeft[1] - this.position[1];\n"
      "\t\treturn point[0] >= text.pX1 + dx && point[0] <= text.pX2 + dx && point[1] >= text.pY1 + dy && point[1] <= text.pY2 + dy;\n\t}\n\n"
      "\tonMouseEnter() {\n"),
     ("… its edge drags the box also while its text is edited",
      "\t\tlet canDrag = (GraphicSelection.inPlaceActive || !app.file.textCursor.visible) && GraphicSelection.extraInfo?.isDraggable !== false;\n",
      "\t\t// euoffice: the section is only reached on the frame's edge (isHit), so a drag here moves the box\n"
      "\t\tlet canDrag = GraphicSelection.extraInfo?.isDraggable !== false;\n"),
     )
edit("browser/src/app/GraphicSelectionMiddleware.ts",
     ("the selection's edge stays in reach while its text is edited",
      "\t\t\tthis.handlesSection.interactable =\n\t\t\t\t!event.detail.visible || this.inPlaceActive;\n",
      "\t\t\t// euoffice: only its edge is hit (ShapeHandlesSection.isHit), the text goes to the document\n"
      "\t\t\tthis.handlesSection.interactable = true;\n"),
     ("… also when the selection arrives with the text already edited",
      "\t\t\tif (!app.file.textCursor.visible) this.handlesSection.interactable = true;\n",
      "\t\t\tthis.handlesSection.interactable = true; // euoffice: see onTextCursorVisibility\n"),
     )

# ---- 15. Arrow-key nudges of the same objects are one undo step (PowerPoint) -------------------------------
# Upstream: every press was its own "Move" on the undo stack, so Ctrl+Z took them back one by one. Now a
# nudge whose undo would sit right on top of the previous nudge of the same objects is merged into it
# (SfxUndoManager::LeaveAndMergeListAction, the merge Writer's autocorrect uses); anything done in between
# (another action, an undo) starts a new step.
edit_engine("engine/sd/source/ui/func/fupoor.cxx",
     ("consecutive nudges are one undo step",
      "                            if(0 != nX || 0 != nY)\n                            {\n                                mpView->MoveAllMarked(Size(nX, nY));\n",
      "                            if(0 != nX || 0 != nY)\n                            {\n"
      "                                // euoffice: the nudges of the same objects in a row are one undo step\n"
      "                                SfxUndoManager* pEuUndo = mpDocSh ? mpDocSh->GetUndoManager() : nullptr;\n"
      "                                if (pEuUndo && pEuUndo->IsInListAction())\n                                    pEuUndo = nullptr;\n"
      "                                OUString aEuIds;\n"
      "                                const SdrMarkList& rEuMarks = mpView->GetMarkedObjectList();\n"
      "                                for (size_t i = 0; i < rEuMarks.GetMarkCount(); ++i)\n"
      "                                    aEuIds += OUString::number(rEuMarks.GetMark(i)->GetMarkedSdrObj()->GetUniqueID()) + \",\";\n"
      "                                static SfxUndoManager* s_pEuUndo = nullptr;\n"
      "                                static OUString s_aEuIds;\n"
      "                                static UndoStackMark s_nEuMark = MARK_INVALID;\n"
      "                                const bool bEuMerge = pEuUndo && s_pEuUndo == pEuUndo && s_aEuIds == aEuIds\n"
      "                                    && s_nEuMark != MARK_INVALID && pEuUndo->HasTopUndoActionMark(s_nEuMark)\n"
      "                                    && pEuUndo->GetRedoActionCount() == 0 && pEuUndo->GetUndoActionCount() > 0;\n"
      "                                if (pEuUndo)\n"
      "                                    pEuUndo->EnterListAction(SvxResId(STR_EditMove), OUString(), 0,\n"
      "                                                             mrViewShell.GetViewShellBase().GetViewShellId());\n"
      "                                mpView->MoveAllMarked(Size(nX, nY));\n"
      "                                if (pEuUndo)\n                                {\n"
      "                                    const size_t nEuDone = bEuMerge ? pEuUndo->LeaveAndMergeListAction() : pEuUndo->LeaveListAction();\n"
      "                                    if (s_pEuUndo == pEuUndo && s_nEuMark != MARK_INVALID)\n"
      "                                        pEuUndo->RemoveMark(s_nEuMark);\n"
      "                                    s_pEuUndo = pEuUndo;\n                                    s_aEuIds = aEuIds;\n"
      "                                    s_nEuMark = nEuDone ? pEuUndo->MarkTopUndoAction() : MARK_INVALID;\n"
      "                                }\n"),
     ("… its names", "#include <svx/svditer.hxx>\n",
      "#include <svx/svditer.hxx>\n#include <ViewShellBase.hxx>\n#include <svx/dialmgr.hxx>\n#include <svx/strings.hrc>\n#include <svl/undo.hxx>\n"),
     )

# ---- 5, 8. Several chosen objects each show their own frame ------------------------------------------------
# Upstream: the engine names the chosen objects by id only, so the client drew one frame and one set of
# handles round all of them and nothing on each: "multiselecting with ctrl click but absolutely not signs of
# it". The engine now also sends each chosen object's frame (Impress, when more than one is chosen).
edit_engine("engine/svx/source/svdraw/svdmrkv.cxx",
     ("each chosen object's frame",
      "            aExtraInfo.append(\"], \\\"isMathObject\\\": \" + OString::boolean(lcl_isStarMath(pO)));\n",
      "            aExtraInfo.append(\"]\");\n"
      "            // euoffice: the frame of each chosen object, in twips, when there are several\n"
      "            if (rMarkList.GetMarkCount() > 1 && getSdrModelFromSdrView().IsImpress())\n            {\n"
      "                aExtraInfo.append(\", \\\"euFrames\\\":[\");\n"
      "                for (size_t nMark = 0; nMark < rMarkList.GetMarkCount(); ++nMark)\n                {\n"
      "                    const SdrObject* pMarked = rMarkList.GetMark(nMark)->GetMarkedSdrObj();\n"
      "                    if (!pMarked)\n                        continue;\n"
      "                    const tools::Rectangle aFrame = o3tl::convert(pMarked->GetSnapRect(), o3tl::Length::mm100, o3tl::Length::twip);\n"
      "                    aExtraInfo.append(OString::Concat(nMark ? \",\" : \"\") + \"[\" + OString::number(aFrame.Left()) + \",\"\n"
      "                        + OString::number(aFrame.Top()) + \",\" + OString::number(aFrame.GetWidth()) + \",\"\n"
      "                        + OString::number(aFrame.GetHeight()) + \"]\");\n"
      "                }\n                aExtraInfo.append(\"]\");\n            }\n"
      "            aExtraInfo.append(\", \\\"isMathObject\\\": \" + OString::boolean(lcl_isStarMath(pO)));\n"),
     )
edit("browser/src/canvas/sections/ShapeHandlesSection.ts",
     ("… and the client draws them",
      "\t\tthis.context.setLineDash([]);\n\t\tthis.context.closePath();\n\t\t}\n\n\t\tthis.context.restore();\n\t}\n",
      "\t\tthis.context.setLineDash([]);\n\t\tthis.context.closePath();\n\t\t}\n\n"
      "\t\t// euoffice: several chosen objects: each one's own frame, in the same two tones\n"
      "\t\tconst euFrames = GraphicSelection.extraInfo?.euFrames;\n"
      "\t\tif (Array.isArray(euFrames) && euFrames.length > 1 && !this.containerObject.isDraggingSomething()) {\n"
      "\t\t\tfor (const euPass of [0, 1]) {\n"
      "\t\t\t\tthis.context.beginPath();\n\t\t\t\tthis.context.lineWidth = app.dpiScale;\n"
      "\t\t\t\tthis.context.strokeStyle = euPass ? '#D4860A' : '#ffffff';\n"
      "\t\t\t\tthis.context.setLineDash(euPass ? [4 * app.dpiScale, 3 * app.dpiScale] : []);\n"
      "\t\t\t\tfor (const f of euFrames)\n"
      "\t\t\t\t\tthis.drawViewRectangle(new cool.SimpleRectangle(f[0], f[1], f[2], f[3]));\n"
      "\t\t\t\tthis.context.setLineDash([]);\n\t\t\t\tthis.context.closePath();\n\t\t\t}\n\t\t}\n\n"
      "\t\tthis.context.restore();\n\t}\n"),
     )

# ---- 1, 2. The pointer: the engine's answer never overwrites a handle's or a frame's ------------------------
# Upstream: the engine names a pointer for the last position MouseControl sent it (100 ms after a move),
# and that answer was put straight on the canvas, whichever section was under the mouse by then: moving
# onto a handle, a frame or the rotation knob, the engine's late "text" or "arrow" replaced the resize or
# move pointer the section had just set. "the mouse icon not changing when it should", and the "depends on
# where coming from" half of point 2. Now the engine's pointer is kept, and shown only while the mouse is
# over the document itself (MouseControl's sections), where MouseControl puts it on every move anyway.
edit("browser/src/layer/tile/CanvasTileLayer.js",
     ("the engine's pointer is shown only over the document itself",
      "\t\tconst canvas = document.getElementById('document-canvas');\n\t\tif (canvas && canvas.style.cursor !== textMsg) {\n",
      "\t\t// euoffice: not over a handle or a selection's frame, whose sections set their own\n"
      "\t\tconst euUnder = (app.sectionContainer && app.sectionContainer.sectionUnderMouse) || '';\n"
      "\t\tif (euUnder.startsWith('shape-handle') || euUnder === app.CSections.ShapeHandlesSection.name) return;\n"
      "\t\tconst canvas = document.getElementById('document-canvas');\n\t\tif (canvas && canvas.style.cursor !== textMsg) {\n"),
     )

# ---- 1. The rotation knob shows a turning pointer (PowerPoint's circular arrow), not the link hand --------
ROTATE_SVG = ("<svg xmlns='http://www.w3.org/2000/svg' width='20' height='20' viewBox='0 0 20 20'>"
              "<g fill='none' stroke-linecap='round' stroke-linejoin='round'>"
              "<path d='M15.5 10a5.5 5.5 0 1 1-1.8-4.1' stroke='white' stroke-width='4'/>"
              "<path d='M15.5 3.5v3.6h-3.6' stroke='white' stroke-width='4'/>"
              "<path d='M15.5 10a5.5 5.5 0 1 1-1.8-4.1' stroke='black' stroke-width='1.6'/>"
              "<path d='M15.5 3.5v3.6h-3.6' stroke='black' stroke-width='1.6'/></g></svg>")
edit("browser/src/canvas/sections/ShapeHandleRotationSubSection.ts",
     ("a turning pointer over the rotation knob",
      "\t\tthis.sectionProperties.cursorStyle = 'pointer';\n",
      "\t\t// euoffice: PowerPoint's circular arrow (upstream: the link hand)\n"
      "\t\tthis.sectionProperties.cursorStyle = 'url(\"data:image/svg+xml;utf8," + ROTATE_SVG.replace("<", "%3C").replace(">", "%3E").replace("#", "%23").replace("'", "%27") + "\") 10 10, alias';\n"),
     )

# ---- 9, 14. A handle goes where it is shown: the snap is applied to the drag, not after it -----------------
# Upstream: while a handle was dragged the preview followed the raw pointer, the snap was looked for half a
# handle up and left of the pointer, and at the end the handle was committed to the snapped line instead:
# the object (or a crop) landed up to 10 px + half a handle from where it was shown ("crops and things just
# dont do what they say, they move and adjust ... post hoc"). A crop also snapped to other objects' edges.
# Now the snap is looked for at the pointer, the preview follows the snapped point, and a crop does not snap.
edit("browser/src/canvas/sections/ShapeHandleScalingSubSection.ts",
     ("the snap is applied to the preview, at the pointer; a crop does not snap",
      "\t\t\tconst snapPosition = [\n\t\t\t\tthis.mouseToDocX(point) - parentProperties.handleWidth * 0.5,\n"
      "\t\t\t\tpoint.pY + this.position[1] - parentProperties.handleHeight * 0.5\n\t\t\t];\n\n"
      "\t\t\tthis.moveHandlesOnDrag(point, e);\n\n"
      "\t\t\t// Here we are checking a point, so the size 0. dragDistance is also 0 because we already set the new position (moveHandlesOnDrag).\n"
      "\t\t\tthis.sectionProperties.parentHandlerSection.checkHelperLinesAndSnapPoints([0, 0], snapPosition, [0, 0]);\n",
      "\t\t\t// euoffice: the snap at the pointer itself, shown as it will be committed\n"
      "\t\t\tvoid parentProperties;\n"
      "\t\t\tconst parent = this.sectionProperties.parentHandlerSection;\n"
      "\t\t\tconst kept = HandleScaling.keepsRatio(e, this.sectionProperties.cropModeEnabled, this.sectionProperties.ownInfo.kind);\n"
      "\t\t\tif (this.sectionProperties.cropModeEnabled || kept || app.map._docLayer.isCalcRTL()) parent.forgetTheSnap();\n"
      "\t\t\telse parent.checkHelperLinesAndSnapPoints([0, 0], [this.mouseToDocX(point), point.pY + this.position[1]], [0, 0]);\n"
      "\t\t\tconst snapped = parent.snappedAt();\n"
      "\t\t\tconst shown = point.clone();\n"
      "\t\t\tif (snapped[0] !== null) shown.pX = snapped[0] - this.position[0];\n"
      "\t\t\tif (snapped[1] !== null) shown.pY = snapped[1] - this.position[1];\n"
      "\t\t\tthis.moveHandlesOnDrag(shown, e);\n"),
     ("… and the end commits what was shown",
      "\t\t\tif (!keepRatio) {\n\t\t\t\tconst snapped = parentHandlerSection.snappedAt();\n",
      "\t\t\tif (!keepRatio) {\n\t\t\t\t// euoffice: a crop never snapped (onMouseMove), so this is the pointer there\n"
      "\t\t\t\tconst snapped = this.sectionProperties.cropModeEnabled ? [null, null] : parentHandlerSection.snappedAt();\n"),
     )

# ---- 3, 8. The handles stay while the text is edited, and work (PowerPoint) --------------------------------
# Upstream hid every handle once a caret was in the box (a resize sent during the engine's text edit is not
# applied: #11035), so a box being typed in could not be resized and its selection looked different. Now the
# handles stay; a drag of one first ends the text edit (Esc: the box stays chosen), then commits.
ESC = "\t\t\tif (app.file.textCursor.visible && !GraphicSelection.inPlaceActive) { // euoffice: out of the text first\n" \
      "\t\t\t\tapp.map._docLayer.postKeyboardEvent('input', 0, 1281);\n\t\t\t\tapp.map._docLayer.postKeyboardEvent('up', 0, 1281);\n\t\t\t}\n"
edit("browser/src/canvas/sections/ShapeHandleSubSection.ts",
     ("handles stay while the text is edited",
      "\t\tif (event.detail.visible) {\n\t\t\tthis.setShowSection(false);\n\t\t\tthis.interactable = false;\n\t\t} else {\n",
      "\t\tif (event.detail.visible && GraphicSelection.inPlaceActive) { // euoffice: only inside an open object\n"
      "\t\t\tthis.setShowSection(false);\n\t\t\tthis.interactable = false;\n\t\t} else {\n"),
     )
edit("browser/src/canvas/sections/ShapeHandleScalingSubSection.ts",
     ("a resize ends the text edit before it is committed",
      "\t\tif (this.containerObject.isDraggingSomething()) {\n\t\t\tUtil.ensureValue(app.activeDocument);\n\t\t\tthis.stopPropagating();\n\t\t\te.stopPropagation();\n\n\t\t\tconst ownInfo = this.sectionProperties.ownInfo;\n",
      "\t\tif (this.containerObject.isDraggingSomething()) {\n\t\t\tUtil.ensureValue(app.activeDocument);\n\t\t\tthis.stopPropagating();\n\t\t\te.stopPropagation();\n" + ESC +
      "\n\t\t\tconst ownInfo = this.sectionProperties.ownInfo;\n"),
     )
edit("browser/src/canvas/sections/ShapeHandleRotationSubSection.ts",
     ("… a turn too",
      "\t\tif (this.containerObject.isDraggingSomething()) {\n\t\t\tif (this.sectionProperties.lastDraggingDistance) {\n",
      "\t\tif (this.containerObject.isDraggingSomething()) {\n\t\t\tif (this.sectionProperties.lastDraggingDistance) {\n" + ESC.replace("\t\t\t", "\t\t\t\t")),
     )

# ---- 1. A line's ends and a shape's points show the crosshair (PowerPoint), not the move cross ---------------
edit("browser/src/canvas/sections/ShapeHandlePolySubSection.ts",
     ("the crosshair over a point",
      "\t\tthis.sectionProperties.mousePointerType = 'move';\n",
      "\t\tthis.sectionProperties.mousePointerType = 'crosshair'; // euoffice: a point, not the object\n"),
     )

# ---- 5. Several chosen objects: one frame of handles round them all, in the tile view too ------------------
# Seen live: Picture A then Ctrl+click Picture B: the engine sent each object's own 8 handles (16), the
# client drew only the first of each kind (B's), and a drag of one was sent by its number in the object's
# own list to the engine's list of all: both pictures stretched in height only. Upstream already gives a
# selection of several one frame when the client draws from objects (svdmrkv ImpIsFrameHandles); now also
# here, so the 8 handles are the whole selection's and a corner scales every object in it.
edit_engine("engine/svx/source/svdraw/svdmrkv.cxx",
     ("several chosen objects have one frame of handles in the kit",
      "        if (pViewShell && pViewShell->drawsFromObjects())\n            bFrmHdl = true;\n",
      "        if (pViewShell && (pViewShell->drawsFromObjects() || comphelper::COKit::isActive())) // euoffice\n            bFrmHdl = true;\n"),
     )

# ---- 10. Text that runs out of its frame is text for the mouse too -------------------------------------------
# Seen live (slide "Overflow"): a press on a line below the frame of a box whose text overflows hit the
# object but not its text (the text edit area is the frame), so the drag moved the box. PowerPoint treats
# the overflowing text as text. In the kit the area a press enters the text in is the frame and everything
# the object draws.
edit_engine("engine/svx/source/svdraw/svdview.cxx",
     ("overflowing text enters the text edit",
      "            pTextObj->TakeTextEditArea(nullptr, nullptr, &aBoundRect, nullptr);\n        }\n",
      "            pTextObj->TakeTextEditArea(nullptr, nullptr, &aBoundRect, nullptr);\n"
      "            if (comphelper::COKit::isActive()) // euoffice: text overflowing the frame\n"
      "                aBoundRect.Union(pHitObj->GetCurrentBoundRect());\n        }\n"),
     )

# ---- 21 (pass 13d). A click in the text being edited is the text's, whatever lies over it -----------------
# Jim: "text box behind picture, but text box selected cursor in, try to click elsewhere in box to edit there
# … click, caret doesnt move … depending where on that line i click either goes to line above or to rightmost
# place on the line". Found live (behind.pptx: a picture over the right half of a five-line box): a click on
# characters under the picture works; a click in the box where no character is near (right of a short line,
# below the text) and the picture lies over it chose the PICTURE (text edit ended, the next keys went to it),
# while a click within 2 cm of a line's end (the engine's tolerance, IsTextPos) put the caret at that line's
# end. Cause: while text is edited the engine counts a press as the text's only when it lands on characters
# (SdrObjEditView::IsTextEditHit: the outliner's area AND IsTextPos with a 2 cm border); anywhere else the hit
# test looks for the topmost object, the picture. PowerPoint: while a box is edited, a click anywhere in its
# text area places the caret at the nearest place there. Now in the kit the whole text area of the object
# being edited is the text's (the outliner then places the caret at the click: the line at that height, the
# nearest place on it); the frame band outside it still moves the box (pass 13, client).
edit_engine("engine/svx/source/svdraw/svdedxv.cxx",
     ("the text area of the object being edited is the text's",
      "        if (aEditArea.Contains(rHit))\n        { // check if any characters were actually hit\n",
      "        // euoffice (pass 13d): in the kit the whole text area being edited is the text's, also where another\n"
      "        // object lies over it or no character is near (PowerPoint)\n"
      "        if (comphelper::COKit::isActive())\n        {\n"
      "            tools::Rectangle aEuArea(aEditArea); // and the box's own text area, below its last line too\n"
      "            aEuArea.Union(m_aMinTextEditArea);\n"
      "            if (aEuArea.Contains(rHit))\n                return true;\n        }\n"
      "        if (aEditArea.Contains(rHit))\n        { // check if any characters were actually hit\n"),
     )

# ---- 17. A paste lands where the copy was taken from (PowerPoint) -----------------------------------------
# Seen live: a rectangle copied at (20, 5) cm and pasted landed at (0, 0). In the desktop app the copy goes
# to the system clipboard and comes back as a new transferable, not the engine's own one, so InsertData's
# "own data keeps its place" branch is never taken, and the pasted drawing sits at its model's origin.
# Now the engine remembers where the last copy (or cut) it made came from; a paste whose objects have that
# size is put there, and where an object of the page already sits exactly there (the original, still in
# place) a quarter centimetre further down and right, as PowerPoint cascades. One undo step for both.
edit_engine("engine/sd/source/ui/view/sdview2.cxx",
     ("the copy's place is remembered",
      "    const ::tools::Rectangle aMarkBoundRect(GetAllMarkedRect());\n",
      "    const ::tools::Rectangle aMarkBoundRect(GetAllMarkedRect());\n"
      "    lcl_euCopiedFrom() = aMarkBoundRect; // euoffice\n"),
     ("… and a paste is put there",
      "            sal_Int8    nDnDAction = DND_ACTION_COPY;\n            if( !InsertData( aDataHelper, aPos, nDnDAction, false ) )\n            {\n",
      "            sal_Int8    nDnDAction = DND_ACTION_COPY;\n"
      "            // euoffice: where the copy came from, as one undo step with the paste\n"
      "            SfxUndoManager* pEuUndo = mpDocSh ? mpDocSh->GetUndoManager() : nullptr;\n"
      "            if (pEuUndo)\n"
      "                pEuUndo->EnterListAction(OUString(), OUString(), 0,\n"
      "                                         mpViewSh ? mpViewSh->GetViewShellBase().GetViewShellId() : ViewShellId(-1));\n"
      "            const bool bEuPasted = InsertData( aDataHelper, aPos, nDnDAction, false );\n"
      "            if (bEuPasted)\n                lcl_euPlacePasted(*this);\n"
      "            if (pEuUndo)\n                pEuUndo->LeaveListAction();\n"
      "            if( !bEuPasted )\n            {\n"),
     ("… how",
      "void View::DoPaste (::sd::Window* pWindow,bool /*bMergeMasterPagesOnly*/)\n",
      "// euoffice: the objects just pasted (marked) go where the copy came from, PowerPoint's way\n"
      "static void lcl_euPlacePasted(View& rView)\n{\n"
      "    const ::tools::Rectangle& rFrom = lcl_euCopiedFrom();\n"
      "    const SdrMarkList& rMarks = rView.GetMarkedObjectList();\n"
      "    SdrPageView* pPV = rView.GetSdrPageView();\n"
      "    if (rFrom.IsEmpty() || !rMarks.GetMarkCount() || !pPV || !pPV->GetPage())\n        return;\n"
      "    const ::tools::Rectangle aNow(rView.GetAllMarkedRect());\n"
      "    if (std::abs(aNow.GetWidth() - rFrom.GetWidth()) > 5 || std::abs(aNow.GetHeight() - rFrom.GetHeight()) > 5)\n"
      "        return; // not what was copied here\n"
      "    Point aTo(rFrom.TopLeft());\n"
      "    const SdrPage* pPage = pPV->GetPage();\n"
      "    for (int nTry = 0; nTry < 20; ++nTry)\n    {\n"
      "        bool bTaken = false;\n"
      "        for (const rtl::Reference<SdrObject>& pObj : *pPage)\n"
      "            if (!rView.IsObjMarked(pObj.get()) && pObj->GetSnapRect().TopLeft() == aTo\n"
      "                && std::abs(pObj->GetSnapRect().GetWidth() - rFrom.GetWidth()) <= 5)\n"
      "                bTaken = true;\n"
      "        if (!bTaken)\n            break;\n"
      "        aTo.Move(250, 250);\n    }\n"
      "    const Size aBy(aTo.X() - aNow.Left(), aTo.Y() - aNow.Top());\n"
      "    if (aBy.Width() || aBy.Height())\n        rView.MoveMarkedObj(aBy);\n}\n\n"
      "void View::DoPaste (::sd::Window* pWindow,bool /*bMergeMasterPagesOnly*/)\n"),
     ("… its header", "#include <DrawDocShell.hxx>\n", "#include <DrawDocShell.hxx>\n#include <ViewShellBase.hxx>\n#include <svl/undo.hxx>\n\n"
      "// euoffice: where the last copy or cut of objects was taken from on its page (empty: none yet)\n"
      "static ::tools::Rectangle& lcl_euCopiedFrom()\n{\n    static ::tools::Rectangle s_aRect;\n    return s_aRect;\n}\n"),
     )

# ---- 2. A click is never dropped because the button came up over another section ---------------------------
# Upstream: a click (press and release less than 5 px apart) reached nobody when the release was over another
# section than the press: the edge of a frame and its inside, a handle's catch area and the frame, the slide
# and a handle that appeared under the pointer meanwhile. Nothing happened, and the person tried again, often
# after moving away ("have to move away and back to click what i wanted"). Now such a click goes to the
# section that took the press, where it was pressed.
edit("browser/src/canvas/CanvasSectionContainer.ts",
     ("a click goes to the section pressed, even if released over another",
      "\t\t\t\tif (s1 && s2 && s1 == s2) { // Allow click event if only mouse was above same section while clicking.\n"
      "\t\t\t\t\tvar section: CanvasSectionObject = this.findSectionContainingPoint(this.positionOnClick);\n",
      "\t\t\t\t// euoffice: the section pressed takes the click, at the press (it is no drag)\n"
      "\t\t\t\tif (s1 && s2 && s1 != s2) this.positionOnClick = this.positionOnMouseDown.slice();\n"
      "\t\t\t\tif (s1 && s2) { // Allow click event if only mouse was above same section while clicking.\n"
      "\t\t\t\t\tvar section: CanvasSectionObject = s1 == s2 ? this.findSectionContainingPoint(this.positionOnClick) : s1;\n"),
     )

# ---- 20. The wheel turns the slides (Jim 2026-12-01: "scrolling while nothing selected should be able to
# change slide in view in editor") ---------------------------------------------------------------------------
# Upstream: the slide editor's wheel only scrolls the view (ScrollSection, client side; the engine never sees a
# wheel), so with the slide in view whole it did nothing at all. Collabora has no slide-change path for the
# wheel in the editor (its slide panel and the slideshow have their own); this adds one in ScrollSection, by
# the slide panel's own way to make a slide current and the only one chosen (_selectOnlyPart). PowerPoint's way: with nothing chosen and no
# text being edited, the wheel at the slide's edge (the slide in view whole: always) turns the slide; zoomed
# in, the view scrolls first, and the next slide shows from its top, the one before from its bottom. One slide per stroke: a stroke is wheel events less than 120 ms apart, one way
# (a notch turned on its own, a touchpad swipe, a fast spin of several notches); it turns once past 40 px
# (QtWebEngine at 133 %: a notch is 60 px, 45 at 100 %, and a touchpad gives the same sizes, so the two cannot be told apart and
# are not), and a stroke that scrolled the view turns none, so a flick never skips slides and never runs on
# past the edge; the rest of a stroke that turned is dropped (it would scroll the new slide). Ctrl (zoom), Shift (sideways), a sideways stroke, an object chosen, text being edited, the
# slide panel (its own element): upstream's scrolling, untouched.
# 2026-12-28 (Jim, T30: "arrow keys ONLY scroll and never get to a new slide, the wheel ONLY jumps between slides"):
# the arrow keys (layer_use.py, 'euarrow') scrolled the whole area round the slide before they turned one, and the
# wheel went by the slide's edges. Both go by the slide's edges now, through euRoom and euTurn here: the view scrolls
# while the slide runs on past it that way, else the slide turns; and a slide that turns is in view (from its top
# or bottom when taller than the view, whole when it fits), so a view left off the slide comes back with it; at the
# first and the last slide the view goes to the slide's edge.
edit("browser/src/canvas/sections/ScrollSection.ts",
     ("the wheel may turn the slide",
      "\t\tthis.map.fire('closepopups'); // close all popups when scrolling\n",
      "\t\tthis.map.fire('closepopups'); // close all popups when scrolling\n\n"
      "\t\tif (this.euWheelTurnsSlide(delta, e)) return; // euoffice\n"),
     ("… how",
      "\tpublic onMouseWheel (point: cool.SimplePoint, delta: Array<number>, e: WheelEvent): void {\n",
      "\t// euoffice: in the slide editor with nothing chosen, the wheel at the slide's edge turns the slide\n"
      "\t// (PowerPoint). True when the event was taken here.\n"
      "\tprivate euWheelTurnsSlide(delta: Array<number>, e: WheelEvent): boolean {\n"
      "\t\tconst docLayer = this.map._docLayer;\n"
      "\t\tif (docLayer._docType !== 'presentation' && docLayer._docType !== 'drawing') return false;\n"
      "\t\tif (app.file.fileBasedView || !(<any>window).mode.isDesktop()) return false;\n"
      "\t\tif (e.shiftKey || e.altKey || e.metaKey || Math.abs(delta[1]) <= Math.abs(delta[0])) return false;\n"
      "\t\tconst w = this.sectionProperties.euWheel || (this.sectionProperties.euWheel =\n"
      "\t\t\t{ sum: 0, at: -1e9, way: 0, scrolled: false, turned: false });\n"
      "\t\tconst now = performance.now();\n"
      "\t\tconst way = delta[1] > 0 ? 1 : -1;\n"
      "\t\tif (now - w.at > 120 || way !== w.way) { w.sum = 0; w.scrolled = false; w.turned = false; }\n"
      "\t\tw.at = now; w.way = way;\n"
      "\t\tif (GraphicSelection.hasActiveSelection() || app.file.textCursor.visible || TextSelections.isActive()) {\n"
      "\t\t\tw.scrolled = true; // what this stroke does is upstream's\n"
      "\t\t\treturn false;\n\t\t}\n"
      "\t\tif (this.euRoom(way, false) > 48 * app.dpiScale) {\n"
      "\t\t\tif (w.turned) { e.preventDefault(); return true; } // the rest of a stroke that turned: nothing\n"
      "\t\t\tw.scrolled = true; return false; // room to scroll first\n"
      "\t\t}\n"
      "\t\te.preventDefault();\n"
      "\t\t// one slide per stroke, past half a notch's worth (a notch: 60 px here; touchpad strokes as notches)\n"
      "\t\tif (w.scrolled || w.turned) return true;\n"
      "\t\tw.sum += Math.abs(delta[1]);\n"
      "\t\tif (w.sum < 40) return true;\n"
      "\t\tw.turned = this.euTurn(way);\n"
      "\t\treturn true;\n"
      "\t}\n\n"
      "\t// euoffice: how far the slide runs on past the view that way (down or right: 1, up or left: -1), in\n"
      "\t// core pixels; nothing or less when its edge is in view. The slide's own edges, not those of the\n"
      "\t// area round it (layer_board.py).\n"
      "\tpublic euRoom(way: number, flat: boolean): number {\n"
      "\t\tconst layout = app.activeDocument.activeLayout;\n"
      "\t\tconst anchor = app.sectionContainer.getSectionWithName(app.CSections.Tiles.name);\n"
      "\t\tif (!(flat ? layout.canScrollHorizontal(anchor) : layout.canScrollVertical(anchor))) return 0;\n"
      "\t\tif (layout.laysRoomBeforeTheDocument()) {\n"
      "\t\t\tconst seen = layout.viewedRectangle, file = app.activeDocument.fileSize;\n"
      "\t\t\tif (flat) return way > 0 ? file.pX - seen.pX1 - seen.pWidth : seen.pX1;\n"
      "\t\t\treturn way > 0 ? file.pY - seen.pY1 - seen.pHeight : seen.pY1;\n"
      "\t\t}\n"
      "\t\tconst at = flat ? layout.scrollProperties.viewX : layout.scrollProperties.viewY;\n"
      "\t\tconst max = Math.max(0, flat ? layout.viewSize.pX - anchor.size[0] : layout.viewSize.pY - anchor.size[1]);\n"
      "\t\treturn way > 0 ? max - at : at;\n"
      "\t}\n\n"
      "\t// euoffice: the next slide (way 1) or the one before (-1) becomes the current one. False at the\n"
      "\t// first and the last, where the view goes to the slide's edge instead.\n"
      "\tpublic euTurn(way: number, flat: boolean = false): boolean {\n"
      "\t\tconst docLayer = this.map._docLayer;\n"
      "\t\tconst part = docLayer._selectedPart + way;\n"
      "\t\tif (part < 0 || part >= docLayer._parts) {\n"
      "\t\t\tconst rest = way * Math.max(0, this.euRoom(way, flat));\n"
      "\t\t\tif (rest) app.activeDocument.activeLayout.scroll(flat ? rest : 0, flat ? 0 : rest, true);\n"
      "\t\t\treturn false;\n"
      "\t\t}\n"
      "\t\t// as a click on that slide in the slide panel: the current slide and the only one chosen there\n"
      "\t\t// (setPart alone left the panel's choice on the slide before: a Delete there took that one)\n"
      "\t\tif (docLayer._preview && docLayer._preview._selectOnlyPart) docLayer._preview._selectOnlyPart(part);\n"
      "\t\telse this.map.setPart(part);\n"
      "\t\t// the slide is in view: taller than the view, the next from its top and the one before from its\n"
      "\t\t// bottom (PowerPoint); one that fits, whole\n"
      "\t\tconst layout = app.activeDocument.activeLayout;\n"
      "\t\tconst anchor = app.sectionContainer.getSectionWithName(app.CSections.Tiles.name);\n"
      "\t\tif (layout.laysRoomBeforeTheDocument()) {\n"
      "\t\t\tconst seen = layout.viewedRectangle, tall = app.activeDocument.fileSize.pY;\n"
      "\t\t\tif (tall > seen.pHeight) layout.scroll(0, way > 0 ? -seen.pY1 : tall - seen.pHeight - seen.pY1, true);\n"
      "\t\t\telse if (seen.pY1 > 0 || seen.pY1 + seen.pHeight < tall) layout.scroll(0, (tall - seen.pHeight) / 2 - seen.pY1, true);\n"
      "\t\t} else if (layout.canScrollVertical(anchor)) {\n"
      "\t\t\tconst y = layout.scrollProperties.viewY;\n"
      "\t\t\tlayout.scroll(0, way > 0 ? -y : Math.max(0, layout.viewSize.pY - anchor.size[1]) - y, true);\n"
      "\t\t}\n"
      "\t\treturn true;\n"
      "\t}\n\n"
      "\t// euoffice: an arrow key with nothing chosen (layer_use.py), by the same edges as the wheel\n"
      "\tpublic euArrow(way: number, flat: boolean): void {\n"
      "\t\tconst room = this.euRoom(way, flat);\n"
      "\t\tif (room <= 48 * app.dpiScale) { this.euTurn(way, flat); return; }\n"
      "\t\tconst by = way * Math.min(60 * app.dpiScale, room); // to the slide's edge, never past it\n"
      "\t\tapp.activeDocument.activeLayout.scroll(flat ? by : 0, flat ? 0 : by, true);\n"
      "\t}\n\n"
      "\tpublic onMouseWheel (point: cool.SimplePoint, delta: Array<number>, e: WheelEvent): void {\n"),
     )

# ---- 22. A folded group of buttons always opens (Jim 2026-12-28, T29: a group made in PowerPoint "cant ungroup
# at all", the Group button barred) -------------------------------------------------------------------------
# Upstream: where the window is too narrow for a ribbon group, the group folds into one button with a menu, and
# that button took its first item's command, so it was barred whenever that one command was. With a group chosen
# Group is barred and Ungroup is the item wanted: it lay in a menu that could not be opened. (The engine had
# Ungroup ready all along; wide enough for the group to lie open, the button was there.) The folded button has no
# command of its own now: it opens whatever its first item's state, and the items inside show their own.
edit("browser/src/control/jsdialog/Widget.OverflowGroup.ts",
     ("a folded group's button is not barred with its first item",
      "\t\t\t\tcommand: firstItem ? (firstItem as any).command : '',\n\t\t\t\tnoLabel: !data.name,\n",
      "\t\t\t\tnoLabel: !data.name, // euoffice: no command, so never barred for its first item's sake\n"),
     )
