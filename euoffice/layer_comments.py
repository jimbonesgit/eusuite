"""euoffice on a phone's screen: a comment opens where it is (Jim, 2026-12-17: "comments dont load").

They did load (the list behind the bar's button had them), but touching a commented passage or cell did not open one:
upstream opens a comment at its place only on slides, whose marker is a button of its own.

  looking    a touch on a commented passage or cell opens its comment.
  editing    the touch is the text's (the caret goes there, as everywhere in the text), and the bar's button then opens
             the comment the caret stands in, or the whole list where it stands in none.
  early      the list opened before the comments have come fills when they come (it stayed at "No Comments").
  slides     one slide is shown while editing: the markers of the other slides go (they stood on the empty board).

Phone only (android/apply.py). Checked by tests/phone/comments.mjs, which runs the phone's page with the real engine."""

LIST = "app.sectionContainer.getSectionWithName(app.CSections.CommentList.name)"

EDITS = {
    "browser/src/canvas/sections/CommentSection.ts": [
        ("one touch is one click (upstream: the same touch came twice, as a double click: a word was chosen)",
         "\t\t\tthis.onMouseEnter();\n\t\t\tthis.onClick(point, e);\n",
         "\t\t\tthis.onMouseEnter();\n"
         "\t\t\t// euoffice (layer_comments.py): in text and sheets the container sends the click itself, right after this\n"
         "\t\t\tif (!['text', 'spreadsheet'].includes(app.map._docLayer._docType)) this.onClick(point, e);\n"),
        ("a touch on a commented passage or cell opens the comment, while only looking",
         "\tpublic onClick (point: cool.SimplePoint, e: MouseEvent): void {\n\t\tconst docType = app.map._docLayer._docType;\n",
         "\tpublic onClick (point: cool.SimplePoint, e: MouseEvent): void {\n\t\tthis.euClick(point, e);\n"
         "\t\t// euoffice (layer_comments.py); after the click, which closes what is open\n"
         "\t\tif (['text', 'spreadsheet'].includes(app.map._docLayer._docType) && window.mode.isSmallScreenDevice()\n"
         "\t\t\t&& !(app.map as any).isEditMode())\n"
         "\t\t\tapp.map._docLayer._openCommentWizard(this);\n\t}\n\n"
         "\tprivate euClick (point: cool.SimplePoint, e: MouseEvent): void {\n\t\tconst docType = app.map._docLayer._docType;\n"),
    ],
    "browser/src/canvas/sections/CommentMarkerSubSection.ts": [
        ("a slide's marker opens its comment wherever on it the touch lands (only its middle did)",
         "\tonClick(point: cool.SimplePoint, e: MouseEvent): void {\n\t\te.stopPropagation();\n\t\tthis.stopPropagating();\n",
         "\tonClick(point: cool.SimplePoint, e: MouseEvent): void {\n\t\te.stopPropagation();\n\t\tthis.stopPropagating();\n"
         "\t\tif (window.mode.isSmallScreenDevice()) {\n\t\t\t// euoffice (layer_comments.py)\n"
         "\t\t\tif (!(window as any).commentWizard) app.map._docLayer._openCommentWizard(this.sectionProperties.parentSection);\n"
         "\t\t\treturn;\n\t\t}\n"),
    ],
    "browser/src/canvas/sections/CommentListSection.ts": [
        ("the list open before its comments came is filled",
         "\t\tif (preserveSelectedId !== null)\n\t\t\tthis.selectById(preserveSelectedId);\n\t}\n\n\t// Accepts redlines",
         "\t\tif (preserveSelectedId !== null)\n\t\t\tthis.selectById(preserveSelectedId);\n"
         "\t\t// euoffice (layer_comments.py)\n"
         "\t\tif ((<any>window).commentWizard && this.sectionProperties.commentList.length > 0\n"
         "\t\t\t&& (<any>window).mode.isSmallScreenDevice() && document.getElementById('emptyWizard'))\n"
         "\t\t\tapp.map._docLayer._openCommentWizard();\n"
         "\t}\n\n"
         "\t// euoffice: the comment the caret stands in, or the chosen cell's\n"
         "\tpublic euAtCaret (): any {\n"
         "\t\tif (app.map._docLayer._docType === 'spreadsheet')\n"
         "\t\t\treturn this.sectionProperties.calcCurrentComment || undefined;\n"
         "\t\tconst caret = app.file.textCursor.rectangle;\n"
         "\t\tif (app.map._docLayer._docType !== 'text' || !caret || !(app.map as any).isEditMode()) return undefined;\n"
         "\t\tconst [x, y] = caret.center;\n"
         "\t\treturn this.sectionProperties.commentList.find((c: any) => c.isRootComment() && (c.sectionProperties.data.rectangles || []).some(\n"
         "\t\t\t(r: any) => x >= r.x1 - 30 && x <= r.x2 + 30 && y >= r.y1 && y <= r.y2));\n"
         "\t}\n\n\t// Accepts redlines"),
        ("… and only the shown slide's markers stand there once one slide is shown",
         "\t\tthis.map.on('AnnotationScrollUp', this.onAnnotationScrollUp, this);\n",
         "\t\tapp.events.on('updatepermission', () => setTimeout(() => { // euoffice (layer_comments.py)\n"
         "\t\t\tif (!app.map._docLayer.isWriter() && !app.map._docLayer.isCalc()) this.showHideComments();\n\t\t}, 0));\n"
         "\t\tthis.map.on('AnnotationScrollUp', this.onAnnotationScrollUp, this);\n"),
    ],
    "browser/src/docdispatcher.ts": [
        ("the bar's comments button opens the comment the caret stands in",
         "\t\t\t\tvar menuData = app.map._docLayer.getCommentWizardStructure();\n\t\t\t\tapp.map.fire('mobilewizard', { data: menuData });\n"
         "\t\t\t\tapp.map.mobileTopBar.selectItem('comment_wizard', true);\n",
         "\t\t\t\t(app.map._docLayer as any)._openCommentWizard( // euoffice (layer_comments.py)\n"
         "\t\t\t\t\t(" + LIST + " as any).euAtCaret(),\n\t\t\t\t);\n"
         "\t\t\t\tapp.map.mobileTopBar.selectItem('comment_wizard', true);\n"),
    ],
}
