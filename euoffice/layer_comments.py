"""euoffice on a phone's screen: a comment opens where it is (Jim, 2026-12-17: "comments dont load").

They did load (the list behind the bar's button had them), but touching a commented passage or cell did not open one:
upstream opens a comment at its place only on slides, whose marker is a button of its own.

  looking    a touch on a commented passage or cell opens its comment.
  editing    the touch is the text's (the caret goes there, as everywhere in the text), and the bar's button then opens
             the comment the caret stands in, or the whole list where it stands in none.
  early      the list opened before the comments have come fills when they come (it stayed at "No Comments").
  alone      a touched comment opens by itself, with its answers; "Comments (5)" in its bar is the whole list (Jim,
             2026-12-20: "any comment tap brings up list of all comments"). Upstream meant to choose it in the list, but
             clicked the row's outer box, which listens to nothing.
  the list   a touch on one of it goes to its place in the text and marks it; the list stays to go on to the next.
  a sheet    the comments' bar is pulled up and down by the finger, as eumaps' list is; pulled to the foot, it closes.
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
    "browser/src/layer/tile/CanvasTileLayer.js": [
        # a document with comments opened with its page a third of a phone's width (seen 2026-12-20)
        ("no room is kept beside the page for a column of comments a small screen never draws",
         "\t\t\t\tif (app.activeDocument.partHasComments) {\n\t\t\t\t\tif ((recalcFirstFit",
         "\t\t\t\tif (app.activeDocument.partHasComments && !window.mode.isSmallScreenDevice()) { // euoffice (layer_comments.py)\n\t\t\t\t\tif ((recalcFirstFit"),
        # 2026-12-22: the same on the way in. A document opened with comments takes its first zoom in
        # setInitialZoom, which also left the column's width out: the page was 40 % of a phone's width.
        # Mended where both ways meet, so neither can keep the room on a small screen.
        ("... nor when the page is first fitted as the document opens",
         "\t\tif (bringCommentsIntoView && commentSection)\n\t\t\tcontainerWidth -= commentSection.sectionProperties.commentWidth;\n",
         "\t\tif (bringCommentsIntoView && commentSection && !window.mode.isSmallScreenDevice()) // euoffice (layer_comments.py)\n"
         "\t\t\tcontainerWidth -= commentSection.sectionProperties.commentWidth;\n"),
        # 2026-12-22: slides while only looking. A phone shows them one under the other ("file based view"),
        # and the first fit took the height of all of them together: it asked for less than the smallest zoom
        # and got the smallest, slides at 60 % of the width upright and a quarter of it on its side. One slide
        # is what has to fit; the rest is scrolled to.
        ("slides one under the other are fitted by one slide, not by all of them together",
         "\t\t\tconst documentHeight = app.activeDocument.fileSize.pY;\n",
         "\t\t\tconst documentHeight = app.file.fileBasedView && this._partWidthTwips // euoffice (layer_comments.py)\n"
         "\t\t\t\t? Math.min(app.activeDocument.fileSize.pY, documentWidth * this._partHeightTwips / this._partWidthTwips)\n"
         "\t\t\t\t: app.activeDocument.fileSize.pY;\n"),
        ("a touched comment opens alone, and its bar is a handle",
         "\t\tvar menuData = this._map._docLayer.getCommentWizardStructure();\n\t\tthis._map.fire('mobilewizard', {data: menuData});\n\n"
         "\t\t// if annotation is provided we can select particular comment\n\t\tif (annotation) {\n"
         "\t\t\t$('#comment' + annotation.sectionProperties.data.id).click();\n\t\t}\n\t},\n",
         "\t\tvar menuData = this._map._docLayer.getCommentWizardStructure();\n"
         "\t\t// euoffice (layer_comments.py): the touched comment alone, with its answers; the others one touch away\n"
         "\t\tvar data = annotation && annotation.sectionProperties && annotation.sectionProperties.data;\n"
         "\t\tvar mine = data ? menuData.children.filter(function (c) {\n"
         "\t\t\treturn c.annotation && (c.data.id === data.id || c.data.id === data.parent);\n\t\t}).slice(0, 1) : [];\n"
         "\t\tif (mine.length && menuData.children.length > 1) {\n"
         "\t\t\tvar bar = menuData.customTitle;\n"
         "\t\t\tif (!bar) {\n"
         "\t\t\t\tbar = menuData.customTitle = window.L.DomUtil.create('div', 'mobile-wizard-titlebar-btn-container');\n"
         "\t\t\t\twindow.L.DomUtil.create('span', '', bar).innerText = _('Comment');\n\t\t\t}\n"
         "\t\t\tvar all = document.createElement('button');\n"
         "\t\t\tall.className = 'eu-all-comments';\n"
         "\t\t\tall.innerText = _('Comments') + ' (' + menuData.children.length + ')';\n"
         "\t\t\tall.onclick = this._openCommentWizard.bind(this, undefined);\n"
         "\t\t\tbar.insertBefore(all, bar.querySelector('#insert_comment'));\n"
         "\t\t\tmenuData.children = mine;\n\t\t}\n"
         "\t\tthis._map.fire('mobilewizard', {data: menuData});\n"
         "\t\tthis._euSheet();\n"
         "\t\tvar row = mine.length && document.getElementById(mine[0].id);\n"
         "\t\trow = row && row.querySelector('.cool-annotation');\n"
         "\t\tif (row) row.click();\n\t},\n\n"
         "\t// euoffice: the sheet is as high as the person pulled it, until euoffice is closed\n"
         "\t_euSheet: function() {\n"
         "\t\tvar sheet = document.getElementById('mobile-wizard'), bar = document.getElementById('mobile-wizard-titlebar');\n"
         "\t\tif (!sheet || !bar || !window.mode.isSmallScreenDevice()) return;\n"
         "\t\tsheet.classList.add('eu-sheet');\n"
         "\t\tif (window.euSheetHeight) sheet.style.height = window.euSheetHeight + 'px';\n"
         "\t\tif (bar.euPulled) return;\n"
         "\t\tbar.euPulled = true;\n"
         "\t\tvar from = null, high = 0, drawn = 0;\n"
         "\t\tbar.addEventListener('pointerdown', function (e) {\n"
         "\t\t\tif (sheet.classList.contains('eu-sheet')) { from = e.clientY; high = 0; }\n\t\t});\n"
         "\t\tbar.addEventListener('pointermove', function (e) {\n"
         "\t\t\tif (from === null || (!high && Math.abs(e.clientY - from) < 8)) return; // a touch on a button stays a touch\n"
         "\t\t\tif (!high) bar.setPointerCapture(e.pointerId);\n"
         "\t\t\tvar foot = sheet.getBoundingClientRect().bottom;\n"
         "\t\t\thigh = Math.max(40, Math.min(foot - e.clientY + 12, window.innerHeight * 0.85));\n"
         "\t\t\tif (!drawn) drawn = requestAnimationFrame(function () { drawn = 0; if (high) sheet.style.height = high + 'px'; });\n\t\t});\n"
         "\t\tvar let_go = function () {\n"
         "\t\t\tif (high && high < 110) app.dispatcher.dispatch('comment_wizard');\n"
         "\t\t\telse if (high) window.euSheetHeight = high;\n"
         "\t\t\tfrom = null; high = 0;\n\t\t};\n"
         "\t\tbar.addEventListener('pointerup', let_go);\n"
         "\t\tbar.addEventListener('pointercancel', let_go);\n\t},\n"),
    ],
    "browser/src/control/Control.MobileWizardWindow.js": [
        ("the comments' handle is the comments' alone",
         "\t\tthis.mobileWizard.removeClass('busypopup');\n\t},\n",
         "\t\tthis.mobileWizard.removeClass('busypopup');\n\t\tthis.mobileWizard.removeClass('eu-sheet'); // euoffice (layer_comments.py)\n\t},\n"),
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
