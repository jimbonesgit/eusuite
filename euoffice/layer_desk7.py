"""euoffice, Jim's list of 2026-11-24 (night): right-click, choosing several, text boxes by double click,
the video tools, mute that stays, the notes' size. Files no other part of the layer patches (Tree.patch starts
from upstream's text, so a file has one list of edits)."""

VIDEO_KINDS = 'bool IsVideoURL(std::u16string_view rURL) // euoffice: not only .mp4\n{\n    for (const auto aKind : { ".mp4", ".m4v", ".mov", ".webm", ".mkv", ".avi", ".wmv", ".ogv" })\n        if (rURL.size() > 4 && o3tl::endsWithIgnoreAsciiCase(rURL, std::string_view(aKind)))\n            return true;\n    return false;\n}\n'
VIDEO_OLD = 'bool IsVideoURL(std::u16string_view rURL) { return o3tl::endsWithIgnoreAsciiCase(rURL, ".mp4"); }\n'


def lay(t):
    t.patch("browser/src/canvas/sections/MouseControl.ts", [
        ("Ctrl+click adds to what is chosen, as Shift+click does (slides and drawings; not in text, where it opens links)",
         "\t\tlet modifier = MouseControl.readModifier(e);\n\t\tconst sendingPosition = this.currentPosition.clone();\n",
         "\t\tlet modifier = MouseControl.euChoosing(MouseControl.readModifier(e)); // euoffice\n\t\tconst sendingPosition = this.currentPosition.clone();\n"),
        ("… the rule", "\tstatic readModifier(e: MouseEvent) {\n",
         "\t// euoffice: Ctrl+click chooses several objects, as Shift+click does; with text being edited\n"
         "\t// or nothing chosen it stays what it was (a link opens, Alt and Shift are untouched)\n"
         "\tstatic euChoosing(modifier: number): number {\n"
         "\t\tconst type = app.map.getDocType();\n"
         "\t\tif (type !== 'presentation' && type !== 'drawing') return modifier;\n"
         "\t\tif (modifier !== app.UNOModifier.CTRL || app.file.textCursor.visible) return modifier;\n"
         "\t\treturn GraphicSelection.hasActiveSelection() ? app.UNOModifier.SHIFT : modifier;\n\t}\n\n"
         "\tstatic readModifier(e: MouseEvent) {\n"),
        # pass 12 (Jim 2026-11-29: "highlight text doesnt show appropriate selection tool")
        ("the engine's pointer is the one shown over the document (upstream: kept only in a variable once the canvas "
         "was cleared on entering this section from a handle or a frame, so the arrow showed over the text being edited "
         "and while selecting it, until the engine happened to name another pointer)",
         "\t\tif (corePointer && corePointer !== 'default') return;\n",
         "\t\tif (corePointer && corePointer !== 'default') {\n"
         "\t\t\t// euoffice: what the engine said last stands, also after onMouseEnter cleared the canvas\n"
         "\t\t\tif (this.context.canvas.style.cursor !== corePointer)\n"
         "\t\t\t\tthis.context.canvas.style.cursor = corePointer;\n"
         "\t\t\treturn;\n\t\t}\n"),
        ("a double click on nothing makes a text box there (left empty, the engine drops it)",
         "\t\t\t} else if (this.clickCount > 1) {\n\t\t\t\tthis.sendClick(clickInfo, this.clickCount);\n\t\t\t}\n",
         "\t\t\t} else if (this.clickCount > 1) {\n\t\t\t\tthis.sendClick(clickInfo, this.clickCount);\n"
         "\t\t\t\tif (this.clickCount === 2) this.euTextBoxAt(clickInfo); // euoffice\n\t\t\t}\n"),
        ("… how", "\t// Send the deferred multi-click immediately and cancel the pending timer.\n",
         "\t// euoffice\n\tprivate euTextBoxAt(clickInfo: any): void {\n"
         "\t\tconst nothing = () =>\n\t\t\t!app.file.textCursor.visible && !GraphicSelection.hasActiveSelection();\n"
         "\t\tif (app.map.getDocType() !== 'presentation' || clickInfo.modifier !== 0 || !app.map.isEditMode()) return;\n"
         "\t\tif (app.map.slideShowPresenter?._checkAlreadyPresenting?.() || app.impress.notesMode) return;\n"
         "\t\tif (!nothing()) return;\n"
         "\t\tconst part = app.map._docLayer._selectedPart;\n"
         "\t\t// what was double clicked has had its time to answer\n"
         "\t\tsetTimeout(() => {\n"
         "\t\t\tif (!nothing() || app.map._docLayer._selectedPart !== part) return;\n"
         "\t\t\tapp.map.sendUnoCommand('.uno:Text');\n"
         "\t\t\tsetTimeout(() => this.sendClick({ ...clickInfo, buttons: app.LOButtons.left }, 1), 60);\n"
         "\t\t}, 300);\n\t}\n\n"
         "\t// Send the deferred multi-click immediately and cancel the pending timer.\n"),
    ])
    t.patch("browser/src/control/jsdialog/Control.ContextMenu.ts", [
        ("Paste is in every menu of the desktop app (upstream: only when the engine itself copied), with its ways; and what one does on an empty spot",
         "\t\t// Add a 'delete' entry  for graphic selection on desktop and mobile device (in browser or app).\n",
         "\t\tif (!this._editEngine) this.euPasteEntries(obj); // euoffice\n\n"
         "\t\t// Add a 'delete' entry  for graphic selection on desktop and mobile device (in browser or app).\n"),
        ("… them", "\tprivate _amendContextMenuData(obj: any): void {\n",
         "\t// euoffice: the clipboard is read when pasted, so the engine cannot know beforehand that\n"
         "\t// there is something to paste\n"
         "\tprivate euPasteEntries(obj: any): void {\n"
         "\t\tif (!window.ThisIsTheQtApp || !this._map) return;\n"
         "\t\tconst menu: MenuEntry[] = obj.menu;\n"
         "\t\tconst type = this._map.getDocType();\n"
         "\t\tconst add = (text: string, command: string): MenuEntry => ({\n\t\t\ttext: text,\n\t\t\ttype: 'command',\n\t\t\tcommand: command,\n\t\t\tenabled: 'true',\n\t\t});\n"
         "\t\tconst has = (command: string) => menu.some((m) => m.command === command);\n"
         "\t\tlet at = menu.findIndex((m) => m.command === '.uno:Paste');\n"
         "\t\tif (at >= 0) menu[at].enabled = 'true';\n"
         "\t\telse {\n"
         "\t\t\tat = menu.findIndex((m) => m.command === '.uno:Copy');\n"
         "\t\t\tif (at < 0) at = menu.findIndex((m) => m.command === '.uno:Cut');\n"
         "\t\t\tif (at < 0) return;\n"
         "\t\t\tmenu.splice(++at, 0, add('Paste', '.uno:Paste'));\n\t\t}\n"
         "\t\t// the engine's own Paste Special entries go: they are greyed for the same reason\n"
         "\t\tfor (let i = menu.length - 1; i >= 0; --i)\n"
         "\t\t\tif (menu[i].command === '.uno:PasteSpecialMenu' || menu[i].command === '.uno:PasteSpecial') menu.splice(i, 1);\n"
         "\t\tat = menu.findIndex((m) => m.command === '.uno:Paste');\n"
         "\t\tconst ways = [add(_('Paste text only'), '.uno:PasteUnformatted')];\n"
         "\t\tways.push(add(_('Paste as a picture'), 'eupastepicture'));\n"
         "\t\tways.push(add(_('Paste special…'), '.uno:PasteSpecial'));\n"
         "\t\tmenu.splice(at + 1, 0, ...ways);\n"
         "\t\tif (type !== 'presentation' || GraphicSelection.hasActiveSelection() || app.file.textCursor.visible) return;\n"
         "\t\tif (!has('.uno:SelectAll')) menu.splice(at + 1 + ways.length, 0, add(_('Select all'), 'euselectall'));\n"
         "\t\tmenu.push(\n"
         "\t\t\t{ type: 'separator', command: '', enabled: 'true' },\n"
         "\t\t\tadd(_('New slide'), 'eunewslide'),\n"
         "\t\t\tadd(_('Duplicate slide'), 'euduplicateslide'),\n"
         "\t\t\tadd(_('Text box here'), 'eutextbox'),\n"
         "\t\t\tadd(_('Slide layout…'), 'eulayout'),\n"
         "\t\t\tadd(_('Background and size…'), '.uno:PageSetup'),\n\t\t);\n\t}\n\n"
         "\tprivate _amendContextMenuData(obj: any): void {\n"),
        ("… done", "\t\t\tif (key.startsWith('ext:')) {\n",
         "\t\t\tif (key.startsWith('eu')) {\n"
         "\t\t\t\t// euoffice\n"
         "\t\t\t\tconst at = (app.activeDocument as any)?.mouseControl;\n"
         "\t\t\t\tif (key === 'eunewslide') app.map.insertPage();\n"
         "\t\t\t\telse if (key === 'euduplicateslide') app.map.duplicatePage();\n"
         "\t\t\t\telse if (key === 'euselectall') app.map.sendUnoCommand('.uno:SelectAll');\n"
         "\t\t\t\telse if (key === 'eulayout') app.map.sendUnoCommand('.uno:ModifyPage');\n"
         "\t\t\t\telse if (key === 'eutextbox') at?.euTextBoxAt({ sendingPosition: at.currentPosition.clone(), modifier: 0 });\n"
         "\t\t\t\telse if (key === 'eupastepicture') app.map.sendUnoCommand('.uno:ClipboardFormatItems?SelectedFormat:short=' + 2);\n"
         "\t\t\t\treturn false;\n\t\t\t}\n\n"
         "\t\t\tif (key.startsWith('ext:')) {\n"),
    ])
    t.patch("browser/src/control/jsdialog/Definitions.MenuCommands.ts", [
        ("the ways to paste may be in a menu", "general: ['Cut', 'Copy', 'Paste', 'PasteSpecial', 'Delete',",
         "general: ['Cut', 'Copy', 'Paste', 'PasteSpecial', 'PasteUnformatted', 'SelectAll', 'PageSetup', 'Delete',"),
    ])
    t.patch("browser/src/control/Control.NotesPanel.ts", [
        ("the notes start small", "const NOTES_PANEL_DEFAULT_HEIGHT = 180;", "const NOTES_PANEL_DEFAULT_HEIGHT = 84; // euoffice"),
    ])
    t.patch("engine/desktop/source/lib/init.cxx", [
        ("a video's mute and loop, set on the chosen object itself",
         "    const int nView = KitHelper::getViewId(mnDocumentId);\n    SfxViewShell* pViewShell = KitHelper::getViewOfId(nView);\n    if (!pViewShell)\n    {\n        if (aCommand == \".uno:Save\")\n",
         "    if (aCommand == \".uno:EuMedia\") // euoffice: Mute, Loop of the chosen videos and sounds\n    {\n"
         "        SfxViewShell* pView = KitHelper::getViewOfId(KitHelper::getViewId(mnDocumentId));\n"
         "        if (!pView)\n            return;\n"
         "        uno::Reference<view::XSelectionSupplier> xSupplier(pView->GetController(), uno::UNO_QUERY);\n"
         "        uno::Reference<container::XIndexAccess> xChosen;\n"
         "        if (xSupplier.is())\n            xSupplier->getSelection() >>= xChosen;\n"
         "        bool bChanged = false;\n"
         "        for (sal_Int32 i = 0; xChosen.is() && i < xChosen->getCount(); ++i)\n        {\n"
         "            uno::Reference<beans::XPropertySet> xProps(xChosen->getByIndex(i), uno::UNO_QUERY);\n"
         "            if (!xProps.is())\n                continue;\n"
         "            uno::Reference<beans::XPropertySetInfo> xInfo = xProps->getPropertySetInfo();\n"
         "            for (const beans::PropertyValue& rValue : aPropertyValuesVector)\n"
         "                if ((rValue.Name == \"Mute\" || rValue.Name == \"Loop\") && xInfo->hasPropertyByName(u\"Mute\"_ustr)\n"
         "                    && xInfo->hasPropertyByName(rValue.Name))\n"
         "                {\n                    const bool bOn = rValue.Value == uno::Any(u\"true\"_ustr);\n"
         "                    xProps->setPropertyValue(rValue.Name, uno::Any(bOn));\n                    bChanged = true;\n"
         "                    // PowerPoint keeps the mute in the slide's timing: a video without a place there gets one\n"
                  "                    uno::Reference<drawing::XDrawView> xDrawView(pView->GetController(), uno::UNO_QUERY);\n"
         "                    if (rValue.Name == \"Mute\" && bOn && xDrawView.is())\n"
         "                        lcl_euMediaNode(xDrawView->getCurrentPage(), xChosen->getByIndex(i));\n"
         "                }\n        }\n"
         "        if (bChanged && pView->GetObjectShell())\n            pView->GetObjectShell()->SetModified(true);\n"
         "        return;\n    }\n\n"
         "    const int nView = KitHelper::getViewId(mnDocumentId);\n    SfxViewShell* pViewShell = KitHelper::getViewOfId(nView);\n    if (!pViewShell)\n    {\n        if (aCommand == \".uno:Save\")\n"),
        ("… its place in the timing", "static bool isCommandAllowed(std::u16string_view command)\n",
         "// euoffice: the slide's timing knows this video (as PowerPoint writes it: started by its own effect)\n"
         "static void lcl_euMediaNode(const uno::Reference<drawing::XDrawPage>& xPage, const uno::Any& rShape)\n{\n"
         "    uno::Reference<drawing::XShape> xShape(rShape, uno::UNO_QUERY);\n"
         "    uno::Reference<animations::XAnimationNodeSupplier> xSupplier(xPage, uno::UNO_QUERY);\n"
         "    if (!xShape.is() || !xSupplier.is())\n        return;\n"
         "    uno::Reference<animations::XTimeContainer> xRoot(xSupplier->getAnimationNode(), uno::UNO_QUERY);\n"
         "    uno::Reference<container::XEnumerationAccess> xAccess(xRoot, uno::UNO_QUERY);\n"
         "    if (!xAccess.is())\n        return;\n"
         "    uno::Reference<container::XEnumeration> xNodes = xAccess->createEnumeration();\n"
         "    while (xNodes.is() && xNodes->hasMoreElements())\n    {\n"
         "        uno::Reference<animations::XAudio> xAudio(xNodes->nextElement(), uno::UNO_QUERY);\n"
         "        uno::Reference<drawing::XShape> xSource;\n"
         "        if (xAudio.is() && (xAudio->getSource() >>= xSource) && xSource == xShape)\n            return;\n    }\n"
         "    uno::Reference<animations::XAudio> xNew = animations::Audio::create(comphelper::getProcessComponentContext());\n"
         "    xNew->setSource(uno::Any(xShape));\n    xNew->setBegin(uno::Any(animations::Timing_INDEFINITE));\n"
         "    xRoot->appendChild(xNew);\n}\n\n"
         "static bool isCommandAllowed(std::u16string_view command)\n"),
        ("… its header", "#include <com/sun/star/frame/Desktop.hpp>\n", "#include <com/sun/star/frame/Desktop.hpp>\n#include <com/sun/star/view/XSelectionSupplier.hpp>\n#include <com/sun/star/animations/Audio.hpp>\n#include <com/sun/star/animations/Timing.hpp>\n#include <com/sun/star/animations/XAnimationNodeSupplier.hpp>\n#include <com/sun/star/animations/XTimeContainer.hpp>\n#include <com/sun/star/drawing/XDrawView.hpp>\n#include <com/sun/star/container/XEnumerationAccess.hpp>\n"),
    ])
    t.patch("engine/avmedia/source/viewer/mediawindow_impl.cxx", [
        ("no player here, no word on the sound (upstream: 'not muted', written back over the video's own mute)",
         "    rItem.setMute( mxPlayer.is() && mxPlayer->isMute() );\n",
         "    if (mxPlayer.is()) // euoffice\n        rItem.setMute(mxPlayer->isMute());\n"),
    ])
    t.patch("engine/sd/source/filter/eppt/pptx-animations-nodectx.cxx", [
        ("a video of any usual kind keeps its place in the timing (upstream: only .mp4)", 'bool IsVideoURL(std::u16string_view rURL) { return o3tl::endsWithIgnoreAsciiCase(rURL, ".mp4"); }\n', VIDEO_KINDS),
    ])
