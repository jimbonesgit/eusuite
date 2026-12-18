#!/usr/bin/env python3
"""Patches from Jim using the installed desktop app for a real talk (2026-11-24), kept apart from
layer.py. `lay(t)` is the editor's own (both apps); `lay_engine(t)` the engine's. Keys ride with the
other edits of their file: KEY_EDITS in layer.lay_office_keys."""

import layer_desk7

KEY_EDITS = [
    ("slides: Shift+F5 from the current slide (PowerPoint), and Alt+F5 the presenter view; Ctrl+F5 too, F5 being a volume key on some laptops",
     "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'F5', dispatchAction: 'presentation' }),\n",
     "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'F5', dispatchAction: 'presentation' }),\n"
     "    // euoffice: PowerPoint's Shift+F5 and Alt+F5; Ctrl+F5 where F5 itself is a volume key\n"
     "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', modifier: Mod.SHIFT, key: 'F5', dispatchAction: 'presentation-currentslide' }),\n"
     "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', modifier: Mod.CTRL, key: 'F5', dispatchAction: 'presentation-currentslide' }),\n"
     "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', modifier: Mod.ALT, key: 'F5', dispatchAction: 'presenterconsole' }),\n"),
    ("slides: with nothing selected the arrow keys scroll, or move to the next or previous slide",
     "    // Draw.\n    new ShortcutDescriptor({ docType: 'drawing', eventType: 'keydown', key: 'F5' }),\n",
     "    // euoffice: the arrow keys with nothing selected on the slide\n"
         "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'ArrowDown', dispatchAction: 'euarrow', dispatchData: 'down', viewType: ViewType.Edit, condition: euArrowFree }),\n"
         "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'ArrowRight', dispatchAction: 'euarrow', dispatchData: 'right', viewType: ViewType.Edit, condition: euArrowFree }),\n"
         "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'ArrowUp', dispatchAction: 'euarrow', dispatchData: 'up', viewType: ViewType.Edit, condition: euArrowFree }),\n"
         "    new ShortcutDescriptor({ docType: 'presentation', eventType: 'keydown', key: 'ArrowLeft', dispatchAction: 'euarrow', dispatchData: 'left', viewType: ViewType.Edit, condition: euArrowFree }),\n"
     "\n    // Draw.\n    new ShortcutDescriptor({ docType: 'drawing', eventType: 'keydown', key: 'F5' }),\n"),
    ("… when nothing has them", "keyboardShortcuts.definitions.set('default', new Array<ShortcutDescriptor>(\n",
     "// euoffice: no text cursor, no selected object, the panel or a field not focused\n"
     "const euArrowFree = (): boolean => {\n"
     "    const map = app.map as any;\n"
     "    if (!map || app.file.textCursor.visible || GraphicSelection.hasActiveSelection())\n        return false;\n"
     "    if (map.keyboard._slideSorterFocused() || JSDialog.IsAnyInputFocused())\n        return false;\n"
     "    if (map.jsdialog && (map.jsdialog.hasDialogOpened() || map.jsdialog.hasDropdownOpened()))\n        return false;\n"
     "    return map.hasFocus() || document.activeElement === document.body;\n};\n\n"
     "keyboardShortcuts.definitions.set('default', new Array<ShortcutDescriptor>(\n"),
    # Pass 10 (Jim 2026-11-28: "ctrl shift v gave weird popup instead of just pasting raw text as it should")
    ("the desktop app: Ctrl+Shift+V pastes the text alone, at once (Office and every GNOME app); Paste Special is Ctrl+Alt+Shift+V and stays in the menus",
     "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'V', dispatchAction: '.uno:PasteSpecial', platform: Platform.CODAQT | Platform.CODAWINDOWS | Platform.CODAMAC }),\n",
     "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'V', dispatchAction: '.uno:PasteSpecial', platform: Platform.CODAWINDOWS | Platform.CODAMAC }),\n"
     "    // euoffice: the engine reads the system clipboard itself in the Qt app (as for Ctrl+V), no dialog\n"
     "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT, key: 'V', unoAction: '.uno:PasteUnformatted', platform: Platform.CODAQT }),\n"
     "    new ShortcutDescriptor({ eventType: 'keydown', modifier: Mod.CTRL | Mod.SHIFT | Mod.ALT, key: 'V', dispatchAction: '.uno:PasteSpecial', platform: Platform.CODAQT }),\n"),
]


PRESENTER_EDITS = [
    ("the watch on a show's window is that window's alone (an earlier one, still running, ended every later show)",
     "\t\tthis._windowCloseInterval = app.timerRegistry.setInterval(\n\t\t\t'slideshowwindowclose',\n\t\t\tfunction () {\n"
     "\t\t\t\tconst closed = isSeparateWindow\n\t\t\t\t\t? (slideShowWindow as Window).closed\n\t\t\t\t\t: !(slideShowWindow as HTMLIFrameElement).isConnected;\n"
     "\t\t\t\tif (closed) this.slideshowWindowCleanUp();\n\t\t\t}.bind(this),\n\t\t\t500,\n\t\t);\n",
     "\t\tif (this._windowCloseInterval)\n\t\t\tapp.timerRegistry.clearInterval(this._windowCloseInterval); // euoffice\n"
     "\t\tconst euWatch = app.timerRegistry.setInterval(\n\t\t\t'slideshowwindowclose',\n\t\t\tfunction () {\n"
     "\t\t\t\tconst closed = isSeparateWindow\n\t\t\t\t\t? (slideShowWindow as Window).closed\n\t\t\t\t\t: !(slideShowWindow as HTMLIFrameElement).isConnected;\n"
     "\t\t\t\tif (closed) {\n\t\t\t\t\tapp.timerRegistry.clearInterval(euWatch);\n"
     "\t\t\t\t\tif (this._slideShowWindowProxy === slideShowWindow)\n\t\t\t\t\t\tthis.slideshowWindowCleanUp();\n\t\t\t\t}\n\t\t\t}.bind(this),\n\t\t\t500,\n\t\t);\n"
     "\t\tthis._windowCloseInterval = euWatch;\n"),
    ("… and so is the end of it",
     "\t\tthis._slideShowWindowProxy.addEventListener(\n\t\t\t'unload',\n\t\t\twindow.L.bind(this._closeSlideShowWindow, this),\n\t\t);\n\t\tconst slideShowWindow = this._slideShowWindowProxy;\n",
     "\t\tconst slideShowWindow = this._slideShowWindowProxy;\n"
     "\t\tslideShowWindow.addEventListener('unload', () => {\n\t\t\tif (this._slideShowWindowProxy === slideShowWindow)\n\t\t\t\tthis._closeSlideShowWindow(); // euoffice\n\t\t});\n"),
    ("the editor goes to the slide the show ended on, once the show is gone (a change of slide while it runs asks for its info anew)",
     "\t\tif (force || !settings.isEndless) {\n\t\t\tthis._stopFullScreen();\n\t\t\tthis._closeSlideShowWindow();\n",
     "\t\tif (force || !settings.isEndless) {\n"
     "\t\t\tconst euLast = this._slideShowNavigator?.currentSlideIndex; // euoffice\n"
     "\t\t\tthis._stopFullScreen();\n\t\t\tthis._closeSlideShowWindow();\n"
     "\t\t\tthis._presentationInfoChanged = false;\n"
     "\t\t\t// the show is over now, not when its window is seen to be closed half a second on\n"
     "\t\t\tif (!this._euEnding && this._slideShowNavigator?.currentSlideIndex !== undefined) {\n"
     "\t\t\t\tthis._euEnding = true;\n\t\t\t\ttry {\n\t\t\t\t\tthis.slideshowWindowCleanUp();\n\t\t\t\t} finally {\n\t\t\t\t\tthis._euEnding = false;\n\t\t\t\t}\n\t\t\t}\n"
     "\t\t\tif (!this._isWelcomePresentation && euLast !== undefined && euLast >= 0)\n"
     "\t\t\t\tsetTimeout(() => {\n"
     "\t\t\t\t\tconst to = Math.min(euLast, this._getSlidesCount() - 1);\n"
     "\t\t\t\t\tif (\n\t\t\t\t\t\tto >= 0 &&\n\t\t\t\t\t\t!this._checkAlreadyPresenting() &&\n\t\t\t\t\t\tapp.map.getCurrentPartNumber() !== to\n\t\t\t\t\t)\n\t\t\t\t\t\tapp.map.setPart(to);\n\t\t\t\t}, 0);\n"),
    ("a refresh before the first slide is up keeps the slide asked for (upstream: the first)",
     "\t\t\t\tthis._startSlide = slideInfo ? slideInfo.indexInSlideShow : 0;\n\t\t\t\tskipTransition = true;\n",
     "\t\t\t\tif (slideInfo) this._startSlide = slideInfo.indexInSlideShow; // euoffice\n\t\t\t\tskipTransition = true;\n"),
    ("… a flag", "\tprivate _presentationInfoChanged: boolean = false;\n", "\tprivate _presentationInfoChanged: boolean = false;\n\tprivate _euEnding: boolean = false; // euoffice\n"),
    ("a show that starts is not the last one shown again",
     "\t\t\tif (this._presentationInfoChanged || currentSlideHash) {\n",
     "\t\t\tif (\n\t\t\t\t!this._startingPresentation &&\n\t\t\t\t(this._presentationInfoChanged || currentSlideHash) // euoffice\n\t\t\t) {\n"),
    ("a show starts with nothing owed from the last one",
     "\t_onStart(that: any) {\n\t\tthis._startSlide = that?.startSlideNumber ?? 0;\n",
     "\t_onStart(that: any) {\n\t\tthis._presentationInfoChanged = false; // euoffice\n\t\tthis._startSlide = that?.startSlideNumber ?? 0;\n"),
    ("the bars beside the slide are black (the window's own ground showed white)",
     "\t\tthis._getProxyDocumentNode().body.style.margin = '0';\n",
     "\t\tthis._getProxyDocumentNode().body.style.backgroundColor = '#000'; // euoffice\n"
     "\t\tthis._getProxyDocumentNode().body.style.margin = '0';\n"),
    # Pass 8 (Jim 2026-11-25: "while slideshow was going on also the editing window switched to light mode")
    ("the editor keeps its theme while a show runs (upstream turned it light for the length of the show; the show's own window is drawn apart)",
     "\tprivate checkDarkMode(starting: boolean) {\n\t\tif (starting) {\n",
     "\tprivate checkDarkMode(starting: boolean) {\n"
     "\t\t// euoffice: never (window.euShowLight brings upstream's way back)\n"
     "\t\tif (starting && (window as any).euShowLight === true) {\n"),
    # Pass 8 (Jim: "crops and animations and stuff seem to get lost if you enter presentation mode without first saving")
    ("a value still in a panel's or a dialog's field is given to the document before the show asks for its slides",
     "\t_onStart(that: any) {\n\t\tthis._presentationInfoChanged = false; // euoffice\n",
     "\t_onStart(that: any) {\n\t\tthis.euCommitPending(); // euoffice\n\t\tthis._presentationInfoChanged = false; // euoffice\n"),
    ("… in a window or with the console too",
     "\t_onStartInWindow(that: any) {\n",
     "\t// euoffice: leaving the field sends what it holds (its change), ahead of getpresentationinfo on\n"
     "\t// the same socket, so the show is drawn from the document with it\n"
     "\tprivate euCommitPending() {\n"
     "\t\tconst field = document.activeElement as HTMLElement;\n"
     "\t\tif (field && field !== document.body && /^(INPUT|TEXTAREA|SELECT)$/.test(field.tagName))\n"
     "\t\t\tfield.blur();\n\t}\n\n"
     "\t_onStartInWindow(that: any) {\n\t\tthis.euCommitPending(); // euoffice\n"),
]

# a slide's layers are decoded side by side (upstream: one after another)
LAYERDRAWING_EDITS = [
    ("layers waiting their turn are decoded meanwhile; a slide shown early takes its later layers during its transition",
     "\t\tif (this.isTransitionActive) {\n\t\t\tthis.queuedLayers.push(e);\n\t\t\treturn;\n\t\t}\n"
     "\t\tif (this.isDecompressing) {\n\t\t\tthis.decompressionQueue.push(e);\n\t\t\treturn;\n\t\t}\n",
     "\t\tif (\n\t\t\tthis.isTransitionActive &&\n\t\t\t(!this.euEarlyHash || e.message?.slideHash !== this.euEarlyHash)\n\t\t) {\n"
     "\t\t\tthis.queuedLayers.push(e);\n\t\t\treturn;\n\t\t}\n"
     "\t\tif (this.isDecompressing) {\n"
     "\t\t\t// euoffice: started now, taken in order later\n"
     "\t\t\tif (e.imgBytes && e.message && !e.euBitmap) {\n"
     "\t\t\t\te.euBitmap = SlideBitmapManager.decompressSlideLayer(e.message, e.imgBytes);\n"
     "\t\t\t\te.euBitmap?.catch((): void => undefined);\n\t\t\t}\n"
     "\t\t\tthis.decompressionQueue.push(e);\n\t\t\treturn;\n\t\t}\n"),
    ("… and used", "\t\t\tconst promise = SlideBitmapManager.decompressSlideLayer(info, e.imgBytes);\n",
     "\t\t\tconst promise =\n\t\t\t\te.euBitmap ||\n\t\t\t\tSlideBitmapManager.decompressSlideLayer(info, e.imgBytes);\n"),
    ("state of a slide shown early", "\tprivate completionQueue: any[] = [];\n",
     "\tprivate completionQueue: any[] = [];\n"
     "\t// euoffice: the slide on screen whose layers that only appear later are still coming\n"
     "\tprivate euEarlyHash: string = null;\n"
     "\t// the slides whose layers are all here\n\tprivate euComplete: Set<string> = new Set();\n"),
    ("a new rendering starts its list afresh (layers come visible first, each with its place)",
     "\t\tapp.socket.sendMessage(\n\t\t\t`getslide hash=${slideInfo.hash}",
     "\t\tthis.cachedDrawPages.delete(slideHash); // euoffice\n\t\tthis.euComplete.delete(slideHash);\n"
     "\t\tapp.socket.sendMessage(\n\t\t\t`getslide hash=${slideInfo.hash}"),
    ("… not at the layer that stands lowest",
     "\t\tif (info.index === 0 || !this.cachedDrawPages.get(info.slideHash)) {\n\t\t\tthis.cachedDrawPages.set(info.slideHash, new Array<LayerEntry>());\n\t\t}\n"
     "\t\tconst layers = this.cachedDrawPages.get(info.slideHash);\n\t\tif (layers.length !== info.index) {\n"
     "\t\t\twindow.app.console.log(\n\t\t\t\t'LayerDrawing.handleDrawPageLayerMsg: missed any layers ?',\n\t\t\t);\n\t\t}\n"
     "\t\tconst layerEntry: LayerEntry = {\n\t\t\ttype: info.type,\n\t\t\tcontent: info.content,\n\t\t};\n",
     "\t\tif (!this.cachedDrawPages.get(info.slideHash)) {\n\t\t\tthis.cachedDrawPages.set(info.slideHash, new Array<LayerEntry>());\n\t\t}\n"
     "\t\tconst layers = this.cachedDrawPages.get(info.slideHash);\n"
     "\t\tconst layerEntry: LayerEntry = {\n\t\t\ttype: info.type,\n\t\t\tcontent: info.content,\n\t\t};\n"
     "\t\t(layerEntry as any).euIndex = info.index; // euoffice\n"
     "\t\t// euoffice: the first layer that is not on the slide at first: all that is has come\n"
     "\t\tif (\n\t\t\tinfo.type === 'animated' &&\n\t\t\t(info.content as AnimatedShapeInfo).initVisible === false\n\t\t)\n"
     "\t\t\tthis.euShowEarly(info.slideHash);\n"),
    ("a layer that comes while the slide is on screen joins it undrawn",
     "\t\t\t\tif (animatedElement) {\n\t\t\t\t\tanimatedElement.updateAnimationInfo(content);\n\t\t\t\t}\n",
     "\t\t\t\tif (animatedElement) {\n\t\t\t\t\tanimatedElement.updateAnimationInfo(content);\n"
     "\t\t\t\t\tif (this.euEarlyHash === info.slideHash) animatedElement.euLate();\n\t\t\t\t}\n"),
    ("… in its place", "\t\tlayers.push(layerEntry);\n\n\t\tthis.drawDrawPageLayer(info.slideHash, layerEntry);\n",
     "\t\tconst at = layers.findIndex((l: any) => l.euIndex === info.index); // euoffice\n"
     "\t\tif (at >= 0) layers[at] = layerEntry;\n\t\telse layers.push(layerEntry);\n"
     "\t\tlayers.sort((a: any, b: any) => a.euIndex - b.euIndex); // euoffice\n"
     "\t\tif (this.euEarlyHash === info.slideHash) return;\n\n"
     "\t\tthis.drawDrawPageLayer(info.slideHash, layerEntry);\n"),
    ("showing a slide whose visible layers are all there",
     "\tprivate clearCanvas() {\n",
     "\t// euoffice: show the slide now; the layers that only appear on a click follow (clicks wait\n"
     "\t// for them). Not for a slide whose animations start by themselves.\n"
     "\tprivate euShowEarly(slideHash: string) {\n"
     "\t\tif (\n\t\t\tthis.euEarlyHash ||\n\t\t\tthis.requestedSlideHash !== slideHash ||\n\t\t\t!this.onSlideRenderingCompleteCallback ||\n"
     "\t\t\t!this.offscreenCanvas ||\n\t\t\tthis.isTransitionActive\n\t\t)\n\t\t\treturn;\n"
     "\t\tconst first = (node: any): string => {\n\t\t\tif (!node || typeof node !== 'object') return '';\n"
     "\t\t\tif (\n\t\t\t\tnode.nodeType &&\n\t\t\t\t/^(OnClick|WithPrevious|AfterPrevious)$/i.test(node.nodeType)\n\t\t\t)\n\t\t\t\treturn node.nodeType;\n"
     "\t\t\tfor (const key of Object.keys(node)) {\n\t\t\t\tconst found = first(node[key]);\n\t\t\t\tif (found) return found;\n\t\t\t}\n\t\t\treturn '';\n\t\t};\n"
     "\t\tconst kind = first(this.getSlideInfo(slideHash)?.animations);\n"
     "\t\tif (!/^OnClick$/i.test(kind)) return;\n\n"
     "\t\tthis.map.fire('handleslideshowprogressbar', { isVisible: false });\n"
     "\t\tthis.euEarlyHash = slideHash;\n"
     "\t\tif (!this.slideCache.has(slideHash))\n"
     "\t\t\tthis.slideCache.set(\n\t\t\t\tslideHash,\n\t\t\t\tthis.offscreenCanvas.transferToImageBitmap(),\n\t\t\t);\n"
     "\t\tapp.map.slideShowPresenter?.getNavigator()?.euHoldClicks(true);\n"
     "\t\tconst callback = this.onSlideRenderingCompleteCallback;\n"
     "\t\tthis.onSlideRenderingCompleteCallback = null;\n"
     "\t\tcallback.call(this.helper);\n\t}\n\n"
     "\tprivate clearCanvas() {\n"),
    ("the rest of a slide shown early has come, or failed",
     "\t\tconst slideHash = this.requestedSlideHash || this.prefetchedSlideHash;\n\t\tconst slideInfo = this.getSlideInfo(slideHash);\n",
     "\t\tconst slideHash = this.requestedSlideHash || this.prefetchedSlideHash;\n\t\tconst slideInfo = this.getSlideInfo(slideHash);\n"
     "\t\t// euoffice: the end of another rendering (asked for before the show was left, or before\n"
     "\t\t// another slide was) is not the end of this one\n"
     "\t\tconst euHash: string = e.euHash || e.message?.slidehash;\n"
     "\t\tif (euHash && e.success) this.euComplete.add(euHash);\n"
     "\t\tif (euHash && euHash !== slideHash) return;\n"
     "\t\tif (!euHash && e.success && slideHash) this.euComplete.add(slideHash);\n"
     "\t\tif (this.euEarlyHash) {\n"
     "\t\t\tthis.euEarlyHash = null;\n\t\t\tthis.requestedSlideHash = null;\n"
     "\t\t\tapp.map.slideShowPresenter?.getNavigator()?.euHoldClicks(false);\n"
     "\t\t\tif (e.success) this.euPrefetch(slideInfo?.next, 2);\n\t\t\treturn;\n\t\t}\n"),
    ("… named by its slide", "\t\t\t\t\t\tcompressedLayers: e.message.compressedLayers,\n",
     "\t\t\t\t\t\tcompressedLayers: e.message.compressedLayers,\n\t\t\t\t\t\teuHash: e.message.slidehash, // euoffice\n"),
    ("only a slide that came whole is drawn from here",
     "\t\t\tif (this.drawDrawPage(slideHash)) {\n\t\t\t\tthis.onSlideRenderingComplete({ success: true });\n",
     "\t\t\tif (this.euComplete.has(slideHash) && this.drawDrawPage(slideHash)) {\n\t\t\t\tthis.onSlideRenderingComplete({ success: true });\n"),
    ("nothing owed is left when a show ends", "\tpublic deleteResources() {\n\t\tthis.requestedSlideHash = null;\n",
     "\tpublic deleteResources() {\n\t\tthis.euEarlyHash = null; // euoffice\n\t\tthis.isTransitionActive = false;\n\t\tthis.queuedLayers = [];\n\t\tthis.euComplete.clear();\n"
     "\t\tthis.decompressionQueue = [];\n\t\tthis.completionQueue = [];\n"
     "\t\tapp.map.slideShowPresenter?.getNavigator()?.euForget();\n"
     "\t\tthis.euFreeAll(); // pass 9: the show's pictures go with it\n\t\tthis.requestedSlideHash = null;\n"),
    # Pass 9 (Jim 2026-11-27: "euoffice is using a lot of memory and had to be stopped"): every slide a show passed
    # stayed in the page as whole-screen pictures (the slide, each layer), for the life of the document: by slide 10
    # of the Paris deck the page held 1.2 GB. Now a show keeps the slides around the one shown (one back, the ones it
    # fetches ahead) and closes the pictures of the others at once; the end of a show frees all of them.
    ("a show keeps only the slides near the one shown",
     "\tpublic requestSlide(slideNumber: number, callback: VoidFunction) {\n\t\tthis.onSlideRenderingCompleteCallback = callback;\n",
     "\t// euoffice (pass 9): close the pictures held in a cache, whatever their nesting\n"
     "\tprivate euClose(value: any, depth: number = 0, seen: Set<any> = new Set()) {\n"
     "\t\tif (!value || depth > 5 || typeof value !== 'object' || seen.has(value)) return;\n"
     "\t\tif (typeof ImageBitmap !== 'undefined' && value instanceof ImageBitmap) {\n\t\t\tvalue.close();\n\t\t\treturn;\n\t\t}\n"
     "\t\tif (typeof HTMLElement !== 'undefined' && value instanceof HTMLElement) return;\n"
     "\t\tseen.add(value);\n"
     "\t\tconst values = value instanceof Map ? Array.from(value.values()) : Array.isArray(value) ? value : Object.values(value);\n"
     "\t\tfor (const v of values) this.euClose(v, depth + 1, seen);\n\t}\n\n"
     "\tprivate euFreeAll() {\n"
     "\t\tconst slides = (this.slideCache as any).renderedSlides;\n"
     "\t\tfor (const m of [this.cachedDrawPages, this.cachedMasterPages, this.cachedBackgrounds, slides]) {\n"
     "\t\t\tthis.euClose(m);\n\t\t\tm?.clear();\n\t\t}\n"
     "\t\tthis.slideTextFieldsMap.clear();\n\t\tthis.cachedTextFields.clear();\n\t\tthis.slideCache.invalidateAll();\n"
     "\t\t// and the engine hands back to the system what drawing the show's layers took (Bridge EUTRIM)\n"
     "\t\tif ((window as any).ThisIsTheQtApp) setTimeout(() => window.postMobileMessage('EUTRIM'), 1500);\n\t}\n\n"
     "\tprivate euKeepNear(slideNumber: number) {\n"
     "\t\tconst keep = new Set<string>();\n"
     "\t\tfor (let k = -1; k <= 1; ++k) {\n\t\t\tconst hash = this.helper.getSlideHash(slideNumber + k);\n\t\t\tif (hash) keep.add(hash);\n\t\t}\n"
     "\t\tlet hash = this.helper.getSlideHash(slideNumber);\n"
     "\t\tfor (let k = 0; hash && k < 4; ++k) {\n\t\t\tkeep.add(hash);\n\t\t\thash = this.getSlideInfo(hash)?.next;\n\t\t}\n"
     "\t\tconst slides = (this.slideCache as any).renderedSlides as Map<string, any>;\n"
     "\t\tfor (const [key, players] of Array.from(this.videoRenderers.entries()))\n"
     "\t\t\tif (!keep.has(key)) {\n\t\t\t\tfor (const player of players) player.deleteResources();\n\t\t\t\tthis.videoRenderers.delete(key);\n\t\t\t}\n"
     "\t\tfor (const m of [this.cachedDrawPages, slides, this.compressedSlideCache] as Map<string, any>[]) {\n"
     "\t\t\tif (!m) continue;\n"
     "\t\t\tfor (const key of Array.from(m.keys()))\n"
     "\t\t\t\tif (!keep.has(key)) {\n\t\t\t\t\tthis.euClose(m.get(key));\n\t\t\t\t\tm.delete(key);\n\t\t\t\t\tthis.euComplete.delete(key);\n\t\t\t\t}\n"
     "\t\t}\n\t}\n\n"
     "\tpublic requestSlide(slideNumber: number, callback: VoidFunction) {\n\t\tthis.onSlideRenderingCompleteCallback = callback;\n"
     "\t\tthis.euKeepNear(slideNumber); // euoffice (pass 9)\n"),
    ("… its videos too: a slide entered again had new players made beside the old ones, which were never let go",
     "\t\tif (!videosInfo || videosInfo.length === 0) return;\n\t\tthis.videoRenderers.set(slideHash, []);\n",
     "\t\tif (!videosInfo || videosInfo.length === 0) return;\n"
     "\t\tfor (const old of this.videoRenderers.get(slideHash) || []) old.deleteResources(); // euoffice (pass 9)\n"
     "\t\tthis.videoRenderers.set(slideHash, []);\n"),
    ("… or the slides change", "\t\tthis.slideCache.invalidateAll();\n\t\tthis.slideTextFieldsMap.clear();\n",
     "\t\tthis.slideCache.invalidateAll();\n\t\tthis.euComplete.clear(); // euoffice\n\t\tthis.slideTextFieldsMap.clear();\n"),
    ("slides ahead: the next, then the one after",
     "\t\t\tvar currSlideHash = this.prefetchedSlideHash;\n\t\t\tthis.prefetchedSlideHash = null;\n",
     "\t\t\tvar currSlideHash = this.prefetchedSlideHash;\n\t\t\tthis.prefetchedSlideHash = null;\n"
     "\t\t\tif (this.euAhead > 0)\n\t\t\t\tthis.euPrefetch(this.getSlideInfo(currSlideHash)?.next, this.euAhead); // euoffice\n"),
    ("… asked for", "\t\tif (reqSlideInfo?.next && !this.slideCache.has(reqSlideInfo.next)) {\n\t\t\tthis.requestSlideImpl(reqSlideInfo.next, true);\n\t\t}\n\t}\n",
     "\t\tthis.euPrefetch(reqSlideInfo?.next, 2); // euoffice\n\t}\n\n"
     "\tprivate euAhead: number = 0;\n"
     "\t// euoffice: fetch a slide ahead of time unless its layers are here, and then those after it\n"
     "\tprivate euPrefetch(hash: string | undefined, ahead: number) {\n"
     "\t\twhile (\n\t\t\thash &&\n\t\t\tahead > 0 &&\n\t\t\tthis.euComplete.has(hash)\n\t\t) {\n"
     "\t\t\thash = this.getSlideInfo(hash)?.next;\n\t\t\t--ahead;\n\t\t}\n"
     "\t\tthis.euAhead = ahead - 1;\n"
     "\t\tif (hash && ahead > 0) this.requestSlideImpl(hash, true);\n\t}\n"),
    ("a cropped layer drawn on its own is put back in its place",
     "\t\t\t\tthis.drawBitmap(content.content as ImageInfo);\n\t\t\t}\n\t\t}\n\t}\n",
     "\t\t\t\tthis.drawBitmap(this.euWhole(content.content as any)); // euoffice\n\t\t\t}\n\t\t}\n\t}\n\n"
     "\t// euoffice: an animated layer is sent cropped (kit/ChildSession.cpp); the whole canvas of it\n"
     "\tprivate euWhole(info: any): ImageInfo {\n"
     "\t\tif (!info?.euCrop || !info.data) return info;\n"
     "\t\tconst canvas = new OffscreenCanvas(info.euCrop.fullWidth, info.euCrop.fullHeight);\n"
     "\t\tcanvas.getContext('2d').drawImage(info.data, info.euCrop.x, info.euCrop.y);\n"
     "\t\treturn { type: info.type, checksum: info.checksum + '-whole', data: canvas.transferToImageBitmap() };\n\t}\n"),
]

# The Open tab (desktop): EUFOLDERS = the places (folders of the recent documents, the home folders, the
# file manager's bookmarks); "EULIST <percent-encoded path>" = one folder's folders and office files.
BRIDGE_RECOVERY = r'''    else if (tokens.equals(0, "EURECOVERPATH") || tokens.equals(0, "EURECOVERCLEAR"))
    {
        const QString id = euRecoveryId(_document._appDocId);
        const QDir dir(euRecoveryDir());
        if (tokens.equals(0, "EURECOVERCLEAR"))
        {
            euRecoveryRemove(id);
            return {};
        }
        const QFileInfo original(QString::fromStdString(_document._fileURL.getPath()));
        dir.mkpath(".");
        QFile::setPermissions(dir.path(), QFileDevice::ReadOwner | QFileDevice::WriteOwner | QFileDevice::ExeOwner);
        const QString copy = dir.filePath(id + "." + original.suffix());
        QJsonObject meta;
        meta["pid"] = QString::number(QCoreApplication::applicationPid());
        meta["original"] = original.absoluteFilePath();
        meta["copy"] = copy;
        QFile note(dir.filePath(id + ".json"));
        if (note.open(QIODevice::WriteOnly | QIODevice::Truncate))
            note.write(QJsonDocument(meta).toJson(QJsonDocument::Compact));
        QJsonObject out;
        out["url"] = QString::fromUtf8(QUrl::fromLocalFile(copy).toEncoded());
        out["format"] = original.suffix().toLower();
        out["size"] = double(original.size());
        return QString::fromUtf8(QJsonDocument(out).toJson(QJsonDocument::Compact));
    }
    else if (tokens.equals(0, "EURECOVERLIST"))
    {
        static bool offered = false; // once for each run of the app, in the first page that asks
        QJsonArray found;
        const bool first = !offered;
        offered = true;
        for (const QFileInfo& info : QDir(euRecoveryDir()).entryInfoList({ "*.json" }, QDir::Files))
        {
            QFile note(info.absoluteFilePath());
            if (!note.open(QIODevice::ReadOnly))
                continue;
            const QJsonObject meta = QJsonDocument::fromJson(note.readAll()).object();
            // pass 9: a tab closed because its page did not answer is offered at once, in this run too
            const bool dropped = meta["dropped"].toBool();
            if (!dropped && !first)
                continue;
            if (!dropped && meta["pid"].toString() == QString::number(QCoreApplication::applicationPid()))
                continue;
            QFile program("/proc/" + meta["pid"].toString() + "/cmdline");
            if (!dropped && program.open(QIODevice::ReadOnly) && program.readAll().contains("coda-qt"))
                continue; // still running
            const QFileInfo copy(meta["copy"].toString());
            if (!copy.exists())
            {
                note.remove();
                continue;
            }
            // 2026-12-18 (Jim: "the untitled version isnt an unsaved thing to ask about"): a copy whose
            // content a file saved since holds (the document itself, or the one a Save As made of it: the
            // recent list) has nothing unsaved in it. Left by a Save As before loaddocument let it go.
            if (euRecoverySaved(copy, QFileInfo(meta["original"].toString())))
            {
                note.close();
                euRecoveryRemove(info.completeBaseName());
                continue;
            }
            QJsonObject o;
            o["id"] = info.completeBaseName();
            o["name"] = QFileInfo(meta["original"].toString()).fileName();
            o["time"] = copy.lastModified().toString("yyyy/MM/dd HH:mm");
            found.append(o);
        }
        return QString::fromUtf8(QJsonDocument(found).toJson(QJsonDocument::Compact));
    }
    else if ((tokens.equals(0, "EURECOVEROPEN") || tokens.equals(0, "EURECOVERDROP")) && tokens.size() > 1)
    {
        const QString id = QFileInfo(QString::fromStdString(std::string(tokens[1]))).fileName();
        QFile note(QDir(euRecoveryDir()).filePath(id + ".json"));
        if (!note.open(QIODevice::ReadOnly))
            return {};
        const QJsonObject meta = QJsonDocument::fromJson(note.readAll()).object();
        note.close();
        if (tokens.equals(0, "EURECOVERDROP"))
        {
            euRecoveryRemove(id);
            return {};
        }
        // beside the original, under its own name: the original stays as it was last saved
        const QFileInfo original(meta["original"].toString()), copy(meta["copy"].toString());
        // pass 11: a new document never saved had only a temporary working copy: it comes back as a new
        // document again ("Untitled"), its first save a Save As
        if (original.absolutePath().startsWith(QDir::tempPath() + "/"))
        {
            const QString stage = QDir(QDir::tempPath()).filePath("euoffice-recovered-" + id);
            QDir().mkpath(stage);
            const QString untitled = QDir(stage).filePath(original.fileName());
            QFile::remove(untitled);
            if (!QFile::copy(copy.absoluteFilePath(), untitled))
                return {};
            if (WebView::openTemplateAsNewDocument(Application::getProfile(), Poco::URI(Poco::Path(untitled.toStdString()))))
                euRecoveryRemove(id);
            QDir(stage).removeRecursively();
            closeStarterScreen(_owner);
            return {};
        }
        const QString name = original.completeBaseName() + " (recovered "
                             + copy.lastModified().toString("yyyy-MM-dd HH.mm") + ")." + original.suffix();
        QString to = original.absoluteDir().filePath(name);
        if (QFile::exists(to) || !QFile::copy(copy.absoluteFilePath(), to))
        {
            to = QDir(QStandardPaths::writableLocation(QStandardPaths::DocumentsLocation)).filePath(name);
            if (!QFile::exists(to) && !QFile::copy(copy.absoluteFilePath(), to))
                return {};
        }
        euRecoveryRemove(id);
        coda::openFiles(QStringList() << to, {});
        closeStarterScreen(_owner);
        return {};
    }
'''

# Pass 9 (Jim 2026-11-27): Bridge messages. EURESCUE (TabManager, a close the page does not answer): what the
# document has not saved is written to a recovery copy straight through the document's socket (no page needed),
# marked "dropped" so it is offered at once, then the tab closes. EUCARET: GNOME's caret blink and pointer size,
# read (never written) through the desktop portal. EUVIEWSTATE: where a tab's view was (zoom, place, slide),
# kept by the document's id so a view that was dropped and rebuilt opens where it was.
BRIDGE_PASS9 = r'''    else if (message == "EURESCUE") // euoffice
    {
        QPointer<Bridge> self(this);
        auto finish = [self]()
        {
            if (!self)
                return;
            self->_readyToClose = true;
            if (WebView* owner = self->_owner.data())
                QMetaObject::invokeMethod(owner, [owner]() { owner->requestClose(); }, Qt::QueuedConnection);
        };
        if (!_modified || _document._fakeClientFd < 0 || _document._fileURL.getPath().empty())
        {
            finish();
            return {};
        }
        const QString id = euRecoveryId(_document._appDocId);
        const QDir dir(euRecoveryDir());
        dir.mkpath(".");
        const QFileInfo original(QString::fromStdString(_document._fileURL.getPath()));
        const QString copy = dir.filePath(id + "." + original.suffix());
        const QDateTime before = QFileInfo(copy).lastModified();
        QJsonObject meta;
        meta["pid"] = QString::number(QCoreApplication::applicationPid());
        meta["original"] = original.absoluteFilePath();
        meta["copy"] = copy;
        meta["dropped"] = true;
        QFile note(dir.filePath(id + ".json"));
        if (note.open(QIODevice::WriteOnly | QIODevice::Truncate))
            note.write(QJsonDocument(meta).toJson(QJsonDocument::Compact));
        const std::string ask = "saveas url=" + QUrl::fromLocalFile(copy).toEncoded().toStdString() + " format="
                                + original.suffix().toLower().toStdString() + " options=EuRecovery";
        LOG_WRN("euoffice: the page of appDocId " << _document._appDocId << " does not answer; its unsaved state goes to "
                << copy.toStdString());
        fakeSocketWriteQueue(_document._fakeClientFd, ask.c_str(), ask.size());
        auto* poll = new QTimer(this);
        auto size = std::make_shared<qint64>(-1);
        auto since = std::make_shared<QElapsedTimer>();
        since->start();
        QObject::connect(poll, &QTimer::timeout, this, [poll, copy, before, size, since, finish]()
        {
            const QFileInfo f(copy);
            const bool fresh = f.exists() && f.size() > 0 && f.lastModified() != before;
            if ((fresh && f.size() == *size) || since->elapsed() > 180000)
            {
                poll->stop();
                poll->deleteLater();
                finish();
                return;
            }
            *size = fresh ? f.size() : -1;
        });
        poll->start(500);
        return {};
    }
    else if (message == "EUCARET") // euoffice: read only
    {
        QDBusInterface portal("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop",
                              "org.freedesktop.portal.Settings", QDBusConnection::sessionBus());
        portal.setTimeout(400);
        QJsonObject out;
        if (portal.isValid())
            for (const char* key : { "cursor-blink", "cursor-blink-time", "cursor-blink-timeout", "cursor-size" })
            {
                const QDBusMessage reply = portal.call("Read", QStringLiteral("org.gnome.desktop.interface"), QString::fromLatin1(key));
                if (reply.type() != QDBusMessage::ReplyMessage || reply.arguments().isEmpty())
                    continue;
                QVariant value = reply.arguments().first();
                for (int i = 0; i < 3 && value.userType() == qMetaTypeId<QDBusVariant>(); ++i)
                    value = value.value<QDBusVariant>().variant();
                out[QString::fromLatin1(key)] = QJsonValue::fromVariant(value);
            }
        return QString::fromUtf8(QJsonDocument(out).toJson(QJsonDocument::Compact));
    }
    else if (message == "EUTRIM") // euoffice: after a show, or a tab long in the background
    {
        std::thread([]() { malloc_trim(0); }).detach();
        return {};
    }
    else if (tokens.equals(0, "EUVIEWSTATE")) // euoffice
    {
        static QHash<unsigned, QString> states;
        const std::string head = "EUVIEWSTATE ";
        if (message.size() > head.size())
            states[_document._appDocId] = QString::fromStdString(message.substr(head.size()));
        return states.value(_document._appDocId);
    }
'''

# Pass 10 (Jim 2026-11-28). EUZOOM: the zoom a document was last left at, kept by its path in the app's
# settings (zoom.json beside RecentDocuments.conf; the 500 used last), so every tab and every start reads it
# (branding.js). EURECENT: the recent list's own entries: remove one, how many it hides (gone, scratch, an
# empty Untitled never saved: common/RecentFiles.cpp, desktop/apply.py), and clear those for good.
BRIDGE_PASS10 = r'''    else if (tokens.equals(0, "EUZOOM")) // euoffice
    {
        static QJsonObject zooms;
        static bool read = false;
        const QString file = QString::fromStdString(Poco::Path(Desktop::getConfigPath()).append("zoom.json").toString());
        if (!read)
        {
            QFile in(file);
            if (in.open(QIODevice::ReadOnly))
                zooms = QJsonDocument::fromJson(in.readAll()).object();
            read = true;
        }
        const QString path = QString::fromStdString(_document._fileURL.getPath());
        if (path.isEmpty())
            return {};
        if (tokens.size() < 2)
        {
            const QJsonObject one = zooms.value(path).toObject();
            return one.contains("z") ? QString::number(one.value("z").toDouble(), 'g', 10) : QString();
        }
        const double z = QString::fromStdString(std::string(tokens[1])).toDouble();
        if (!(z > 0 && z < 40))
            return {};
        QJsonObject one;
        one["z"] = z;
        one["t"] = static_cast<double>(QDateTime::currentSecsSinceEpoch());
        zooms[path] = one;
        while (zooms.size() > 500)
        {
            QString oldest;
            double at = 1e300;
            for (auto it = zooms.begin(); it != zooms.end(); ++it)
                if (it.value().toObject().value("t").toDouble() < at)
                    at = it.value().toObject().value("t").toDouble(), oldest = it.key();
            zooms.remove(oldest);
        }
        QSaveFile out(file);
        if (out.open(QIODevice::WriteOnly))
        {
            out.write(QJsonDocument(zooms).toJson(QJsonDocument::Compact));
            out.commit();
        }
        return {};
    }
    else if (tokens.equals(0, "EURECENT")) // euoffice
    {
        RecentFiles& recent = Application::getRecentFiles();
        if (tokens.size() >= 3 && tokens.equals(1, "remove"))
            recent.remove(std::string(tokens[2]));
        else if (tokens.size() >= 2 && tokens.equals(1, "clear"))
            return QString::number(recent.euClearHidden());
        else if (tokens.size() >= 2 && tokens.equals(1, "hidden"))
            return QString::number(recent.euHiddenCount());
        return {};
    }
'''

# Pass 10: the recent list (every place that shows it reads RecentFiles::serialise: the start screen, the File
# menu, the Open tab's places) leaves out what is no use to open: a file gone or unreachable, one in a
# temporary folder or a cache, an Office or LibreOffice lock file, and a new document never saved (the name
# the app gave it, not written since the app made it: birth and modification within 3 s).
RECENT_FILES_CPP = [
    ("the entries the list does not show", "RecentFiles::RecentFiles()\n",
     r'''// euoffice: whether an entry is no use to open (Jim 2026-11-28: "recent files mostly just shows dead
// stuff like untitled1 untitled 2 like temp test files that are empty")
static bool euHiddenPath(const std::string& path)
{
    struct statx sx;
    if (path.empty() || statx(AT_FDCWD, path.c_str(), 0, STATX_BASIC_STATS | STATX_BTIME, &sx) != 0
        || !S_ISREG(sx.stx_mode) || access(path.c_str(), R_OK) != 0)
        return true;
    std::vector<std::string> scratch = { "/tmp/", "/var/tmp/", "/dev/shm/" };
    const char* tmp = std::getenv("TMPDIR");
    if (tmp && *tmp)
        scratch.push_back(std::string(tmp) + (std::string(tmp).ends_with('/') ? "" : "/"));
    const char* cache = std::getenv("XDG_CACHE_HOME");
    const char* home = std::getenv("HOME");
    if (cache && *cache)
        scratch.push_back(std::string(cache) + "/");
    else if (home && *home)
        scratch.push_back(std::string(home) + "/.cache/");
    for (const std::string& s : scratch)
        if (path.starts_with(s))
            return true;
    const std::string name = path.substr(path.rfind('/') + 1);
    if (name.starts_with(".~lock.") || name.starts_with("~$"))
        return true;
    static const std::regex fresh(
        R"((Untitled|Text Document|Presentation|Spreadsheet|Drawing|Sans titre|Unbenannt|\xE7\x84\xA1\xE9\xA1\x8C)( \([0-9]+\))?\.[A-Za-z]+)");
    if ((sx.stx_mask & STATX_BTIME) && std::regex_match(name, fresh))
    {
        const long long born = sx.stx_btime.tv_sec * 1000LL + sx.stx_btime.tv_nsec / 1000000;
        const long long written = sx.stx_mtime.tv_sec * 1000LL + sx.stx_mtime.tv_nsec / 1000000;
        if (written - born < 3000)
            return true;
    }
    return false;
}

int RecentFiles::euHiddenCount()
{
    int n = 0;
    for (const auto& e : _mostRecentlyUsed)
        n += euHiddenPath(Poco::URI(e.uri).getPath()) ? 1 : 0;
    return n;
}

int RecentFiles::euClearHidden()
{
    const std::size_t before = _mostRecentlyUsed.size();
    std::erase_if(_mostRecentlyUsed, [](const Entry& e) { return euHiddenPath(Poco::URI(e.uri).getPath()); });
    const int gone = static_cast<int>(before - _mostRecentlyUsed.size());
    if (gone > 0)
        save();
    return gone;
}

RecentFiles::RecentFiles()
'''),
    ("… left out of what the list shows", "        if (!stream.is_open())\n            continue;\n",
     "        if (!stream.is_open())\n            continue;\n        if (euHiddenPath(path)) // euoffice\n            continue;\n"),
    ("… their headers", "#include <Poco/Path.h>\n",
     "#include <Poco/Path.h>\n#include <algorithm>\n#include <cstdlib>\n#include <fcntl.h>\n#include <regex>\n#include <sys/stat.h>\n#include <unistd.h>\n"),
]
RECENT_FILES_HPP = [
    ("the entries the list does not show (RecentFiles.cpp)",
     "    std::string serialiseFiltered(std::set<std::string> dropTheseURIs);\n",
     "    std::string serialiseFiltered(std::set<std::string> dropTheseURIs);\n\n"
     "    // euoffice: how many entries the list leaves out, and those dropped for good (saved)\n"
     "    int euHiddenCount();\n    int euClearHidden();\n"),
]

# 2026-12-18: whether two saved documents hold the same content (Bridge.cpp, EURECOVERLIST). An Office or
# OpenDocument file is a zip whose central directory lists each part's CRC-32 and size: the same parts with
# the same CRCs and sizes, the parts that change at every save (its dates, its picture, the view's place)
# left out, are the same document; nothing is unpacked. Any other file is compared byte for byte. Anything
# unreadable or unusual (zip64) is "not the same", so a copy is only ever let go when it is sure.
# Plain QtCore: tests/recovery/ compiles it alone.
RECOVERY_SAME = r'''    // euoffice: a zip's parts by name, each "crc size"; false when it is not a plain zip
    bool euZipParts(const QString& path, QMap<QString, QPair<quint32, quint32>>& parts)
    {
        QFile f(path);
        if (!f.open(QIODevice::ReadOnly) || f.size() < 22)
            return false;
        const auto u16 = [](const QByteArray& b, qsizetype at) { return quint32(quint8(b[at])) | quint32(quint8(b[at + 1])) << 8; };
        const auto u32 = [&u16](const QByteArray& b, qsizetype at) { return u16(b, at) | u16(b, at + 2) << 16; };
        const qint64 from = qMax<qint64>(0, f.size() - 65557);
        f.seek(from);
        const QByteArray tail = f.readAll();
        const qsizetype end = tail.lastIndexOf(QByteArray("PK\x05\x06", 4));
        if (end < 0 || end + 22 > tail.size())
            return false;
        const quint32 count = u16(tail, end + 10), size = u32(tail, end + 12), offset = u32(tail, end + 16);
        if (count == 0xFFFF || offset == 0xFFFFFFFF || qint64(offset) + size > f.size())
            return false;
        f.seek(offset);
        const QByteArray dir = f.read(size);
        qsizetype at = 0;
        for (quint32 i = 0; i < count; ++i)
        {
            if (at + 46 > dir.size() || u32(dir, at) != 0x02014b50)
                return false;
            const quint32 crc = u32(dir, at + 16), length = u32(dir, at + 24);
            const quint32 name = u16(dir, at + 28), extra = u16(dir, at + 30), comment = u16(dir, at + 32);
            if (at + 46 + name > dir.size() || length == 0xFFFFFFFF)
                return false;
            parts.insert(QString::fromUtf8(dir.mid(at + 46, name)), qMakePair(crc, length));
            at += 46 + name + extra + comment;
        }
        return true;
    }
    bool euSameContent(const QString& a, const QString& b)
    {
        QMap<QString, QPair<quint32, quint32>> pa, pb;
        const bool za = euZipParts(a, pa), zb = euZipParts(b, pb);
        if (za != zb)
            return false;
        if (!za)
        {
            QFile fa(a), fb(b);
            if (!fa.open(QIODevice::ReadOnly) || !fb.open(QIODevice::ReadOnly) || fa.size() != fb.size()
                || fa.size() > 64 * 1024 * 1024)
                return false;
            return fa.readAll() == fb.readAll();
        }
        // what every save writes anew: dates and editing time, the picture of the first page, the view
        static const QRegularExpression each(QStringLiteral(
            "^(docProps/(core|app)\\.xml|docProps/thumbnail\\.[a-z]+|meta\\.xml|settings\\.xml|Thumbnails/.*)$"));
        for (auto* parts : { &pa, &pb })
            for (auto it = parts->begin(); it != parts->end();)
                it = each.match(it.key()).hasMatch() ? parts->erase(it) : std::next(it);
        return !pa.isEmpty() && pa == pb;
    }
'''

BRIDGE_RECOVERY_HELPERS = r'''    // euoffice: crash-recovery copies (branding.js decides when, kit/ChildSession.cpp writes them)
    QString euRecoveryDir()
    {
        return QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + "/euoffice/recovery";
    }
    QString euRecoveryId(unsigned appDocId)
    {
        return QString::number(QCoreApplication::applicationPid()) + "-" + QString::number(appDocId);
    }
    void euRecoveryRemove(const QString& id)
    {
        for (const QFileInfo& f : QDir(euRecoveryDir()).entryInfoList({ id + ".*" }, QDir::Files))
            QFile::remove(f.absoluteFilePath());
    }
''' + RECOVERY_SAME + r'''
    // whether a file saved at or after the copy was taken holds what the copy holds: the document's own
    // file, or a recent one of the same kind (a Save As of it under another name)
    bool euRecoverySaved(const QFileInfo& copy, const QFileInfo& original)
    {
        QStringList saved;
        if (!original.absolutePath().startsWith(QDir::tempPath() + "/"))
            saved << original.absoluteFilePath();
        const QJsonArray recent = QJsonDocument::fromJson(
            QByteArray::fromStdString(Application::getRecentFiles().serialise())).array();
        for (const auto& doc : recent)
        {
            const QUrl url(doc.toObject().value("uri").toString());
            if (url.isLocalFile())
                saved << QFileInfo(url.toLocalFile()).absoluteFilePath();
        }
        for (const QString& path : saved)
        {
            const QFileInfo file(path);
            if (file.suffix().compare(copy.suffix(), Qt::CaseInsensitive) == 0 && file.isFile()
                && file.lastModified() >= copy.lastModified() && euSameContent(copy.absoluteFilePath(), path))
                return true;
        }
        return false;
    }

'''

BRIDGE_FOLDERS = r'''    else if (tokens.equals(0, "EUFOLDERS"))
    {
        QJsonArray places;
        QSet<QString> seen;
        const auto add = [&places, &seen](const QString& path, const QString& label, const char* kind)
        {
            const QString clean = QDir::cleanPath(path);
            if (clean.isEmpty() || seen.contains(clean) || !QFileInfo(clean).isDir())
                return;
            seen.insert(clean);
            QJsonObject o;
            o["path"] = clean;
            o["name"] = label.isEmpty() ? QFileInfo(clean).fileName() : label;
            o["kind"] = kind;
            places.append(o);
        };
        const QJsonArray recent = QJsonDocument::fromJson(
            QByteArray::fromStdString(Application::getRecentFiles().serialise())).array();
        int count = 0;
        for (const auto& doc : recent)
        {
            const QUrl url(doc.toObject().value("uri").toString());
            if (!url.isLocalFile())
                continue;
            const int before = places.size();
            add(QFileInfo(url.toLocalFile()).absolutePath(), QString(), "recent");
            if (places.size() > before && ++count >= 5)
                break;
        }
        add(QDir::homePath(), QObject::tr("Home"), "place");
        for (const auto where : { QStandardPaths::DocumentsLocation, QStandardPaths::DownloadLocation,
                                  QStandardPaths::DesktopLocation })
            add(QStandardPaths::writableLocation(where), QString(), "place");
        add(QDir::homePath() + "/Dropbox", QString(), "place");
        QFile marks(QDir::homePath() + "/.config/gtk-3.0/bookmarks");
        if (marks.open(QIODevice::ReadOnly | QIODevice::Text))
        {
            for (const QByteArray& raw : marks.readAll().split('\n'))
            {
                const QString line = QString::fromUtf8(raw).trimmed();
                const QUrl url(line.section(' ', 0, 0));
                if (url.isLocalFile())
                    add(url.toLocalFile(), line.section(' ', 1), "bookmark");
            }
        }
        return QString::fromUtf8(QJsonDocument(places).toJson(QJsonDocument::Compact));
    }
    else if (tokens.equals(0, "EULIST") && tokens.size() > 1)
    {
        const QString path = QUrl::fromPercentEncoding(QByteArray::fromStdString(std::string(tokens[1])));
        static const QStringList kinds{ "*.pptx", "*.ppt", "*.pptm", "*.ppsx", "*.potx", "*.odp", "*.docx", "*.doc",
            "*.docm", "*.dotx", "*.odt", "*.rtf", "*.txt", "*.md", "*.xlsx", "*.xls", "*.xlsm", "*.ods", "*.csv", "*.odg", "*.pdf" };
        QDir dir(path);
        QJsonObject out;
        QJsonArray dirs, files;
        for (const QString& name : dir.entryList(QDir::Dirs | QDir::NoDotAndDotDot | QDir::Readable, QDir::Name | QDir::IgnoreCase))
            dirs.append(name);
        for (const QFileInfo& info : dir.entryInfoList(kinds, QDir::Files, QDir::Time))
        {
            QJsonObject f;
            f["uri"] = QString::fromUtf8(QUrl::fromLocalFile(info.absoluteFilePath()).toEncoded());
            f["timestamp"] = info.lastModified().toString(Qt::ISODate);
            files.append(f);
            if (files.size() >= 300)
                break;
        }
        out["path"] = QDir::cleanPath(path);
        out["parent"] = dir.isRoot() ? QString() : QFileInfo(QDir::cleanPath(path)).absolutePath();
        out["dirs"] = dirs;
        out["files"] = files;
        return QString::fromUtf8(QJsonDocument(out).toJson(QJsonDocument::Compact));
    }
'''

BACKSTAGE_FOLDERS = r'''	// euoffice (Jim 2026-11-24): the common folders and their files, in the tab itself
	private async euAppendFolders(): Promise<void> {
		if (!(window as any).ThisIsTheQtApp) return;
		const root = document.createElement('div');
		root.className = 'eu-folders';
		this.contentArea.appendChild(root);
		let places: any[] = [];
		try {
			places = JSON.parse((await window.postMobileCall('EUFOLDERS')) as any);
		} catch (e) {
			console.error('euoffice: no folders', e);
			return;
		}
		const chips = document.createElement('div');
		chips.className = 'eu-folder-chips';
		const list = document.createElement('div');
		root.append(chips, list);
		const chip = (
			parent: HTMLElement,
			label: string,
			path: string,
			name?: string,
		) => {
			const b = document.createElement('button');
			b.className = 'eu-folder-chip';
			b.textContent = label;
			b.title = path;
			if (name) b.setAttribute('aria-label', name);
			b.dataset.path = path;
			b.onclick = () => show(path);
			parent.appendChild(b);
		};
		const show = async (path: string) => {
			let data: any;
			try {
				data = JSON.parse(
					(await window.postMobileCall(
						'EULIST ' + encodeURIComponent(path),
					)) as any,
				);
			} catch (e) {
				console.error('euoffice: folder not read', e);
				return;
			}
			chips
				.querySelectorAll<HTMLElement>('.eu-folder-chip')
				.forEach((b) =>
					b.classList.toggle('chosen', b.dataset.path === data.path),
				);
			list.replaceChildren();
			const here = document.createElement('div');
			here.className = 'eu-folder-here';
			if (data.parent) chip(here, '↑', data.parent, _('Parent folder'));
			const at = document.createElement('span');
			at.textContent = data.path;
			here.appendChild(at);
			const subs = document.createElement('div');
			subs.className = 'eu-folder-chips eu-folder-subs';
			data.dirs.forEach((d: string) =>
				chip(subs, d, (data.path === '/' ? '' : data.path) + '/' + d),
			);
			list.append(here, subs);
			const rows: BackstageTemplates.RecentDocRowData[] = data.files.map(
				(doc: any, i: number) => {
					const parsed = this.parseDocumentData(doc);
					return {
						index: i,
						fileName: parsed.fileName,
						filePath: parsed.filePath,
						formattedTime: this.formatTimestamp(parsed.timestamp || ''),
						uri: parsed.uri,
						iconClass: this.getDocumentIconClass(doc.doctype || 'writer'),
					};
				},
			);
			if (rows.length)
				list.appendChild(
					BackstageTemplates.recentDocsTable(rows, (uri) =>
						this.openRecentDocument(uri),
					),
				);
		};
		places.forEach((p) => chip(chips, p.name, p.path));
		if (places.length) show(places[0].path);
	}

'''


ICONS_OLD = '''										\'id\': \'bezier_unfilled\',
										\'type\': \'toolitem\',
										\'text\': _UNO(\'.uno:Bezier_Unfilled\', \'presentation\'),
										\'command\': \'.uno:Bezier_Unfilled\',
										\'accessibility\': { focusBack: true, combination: \'CR\', de: null }
									}
								]
							}
'''
ICONS_NEW = '''										\'id\': \'bezier_unfilled\',
										\'type\': \'toolitem\',
										\'text\': _UNO(\'.uno:Bezier_Unfilled\', \'presentation\'),
										\'command\': \'.uno:Bezier_Unfilled\',
										\'accessibility\': { focusBack: true, combination: \'CR\', de: null }
									}
								]
							},
							{ // euoffice: the carried icons (branding.js)
								\'type\': \'toolbox\',
								\'children\': [
									{
										\'id\': \'insert-euicons\',
										\'type\': \'customtoolitem\',
										\'text\': _(\'Icons\'),
										\'icon\': \'lc_basicshapes.svg\',
										\'command\': \'euicons\',
										\'accessibility\': { focusBack: false, combination: \'IK\', de: null }
									}
								]
							}
'''


def lay(t):
    layer_desk7.lay(t)
    t.patch("browser/src/control/Control.StatusBar.js", [
        ("the status bar's button that starts the show from this slide (bottom right, as in PowerPoint)",
         "\t\t\t{type: 'separator', id: 'notespanelbreak', orientation: 'vertical', dataPriority: 9, visible: false},\n",
         "\t\t\t{type: 'separator', id: 'notespanelbreak', orientation: 'vertical', dataPriority: 9, visible: false},\n"
         "\t\t\t// euoffice: start the show from this slide\n"
         "\t\t\t{type: 'customtoolitem',  id: 'eupresent', command: 'presentation-currentslide', text: _('From Current Slide'), icon: 'lc_presentation-currentslide.svg', dataPriority: 11, visible: false,\n"
         "\t\t\t\tconfigLabel: _('From Current Slide')},\n"),
        ("… shown for presentations",
         "\t\t\t\tthis.showItem('notespanel', true);\n",
         "\t\t\t\tthis.showItem('notespanel', true);\n\t\t\t\tthis.showItem('eupresent', true); // euoffice\n"),
    ])
    t.patch("browser/src/control/Control.NotebookbarImpress.js", [
        ("Insert › Icons, under Curve", ICONS_OLD, ICONS_NEW),
        ("Slide Show › Swap Screens: which screen shows the slides (pass 8)",
         "\t\t\t\t\t\t'command': 'presenterconsole',\n\t\t\t\t\t\t'accessibility': { focusBack: true, combination: 'PC', de: null }\n\t\t\t\t\t} : {},\n",
         "\t\t\t\t\t\t'command': 'presenterconsole',\n\t\t\t\t\t\t'accessibility': { focusBack: true, combination: 'PC', de: null }\n\t\t\t\t\t} : {},\n"
         "\t\t\t\t\twindow.mode.isCODesktop() && window.canvasSlideshowEnabled ?\n\t\t\t\t\t{ // euoffice\n"
         "\t\t\t\t\t\t'id': 'slide-eu-swap-screens',\n\t\t\t\t\t\t'type': 'bigcustomtoolitem',\n"
         "\t\t\t\t\t\t'text': _('Swap Screens'),\n"
         "\t\t\t\t\t\t'tooltip': _('With two screens: which one shows the slides and which one your view (kept for next time)'),\n"
         "\t\t\t\t\t\t'icon': 'slideshow-switchMonitor.svg',\n"
         "\t\t\t\t\t\t'command': 'euswapscreens',\n"
         "\t\t\t\t\t\t'accessibility': { focusBack: true, combination: 'SW', de: null }\n\t\t\t\t\t} : {},\n"),
        ("the Video tab, when a video or a sound is chosen",
         "\t\t\t{\n\t\t\t\t'id': 'Chart-tab-label',\n",
         "\t\t\t{ // euoffice\n\t\t\t\t'id': 'EuVideo-tab-label',\n\t\t\t\t'text': _('Video'),\n\t\t\t\t'name': 'EuVideo',\n\t\t\t\t'context': 'Media',\n"
         "\t\t\t\t'accessibility': { focusBack: true, combination: 'VD', de: null }\n\t\t\t},\n"
         "\t\t\t{\n\t\t\t\t'id': 'Chart-tab-label',\n"),
        ("… made", "\t\t\tthis.getPictureTab(),\n", "\t\t\tthis.getPictureTab(),\n\t\t\tthis.getEuVideoTab(), // euoffice\n"),
        ("… of", "\tgetPictureTab: function() {\n",
         "\t// euoffice: what a video or sound can do here; place, size and order as a picture's\n"
         "\tgetEuVideoTab: function() {\n"
         "\t\tvar item = function(id, text, icon, key) {\n"
         "\t\t\treturn { 'id': id, 'type': 'bigcustomtoolitem', 'text': text, 'icon': icon, 'command': id, 'accessibility': { focusBack: true, combination: key, de: null } };\n\t\t};\n"
         "\t\tvar content = [\n\t\t\titem('eumediaplay', _('Play / pause'), 'lc_presentation.svg', 'PP'),\n"
         "\t\t\titem('eumediamute', _('Sound on / off'), 'lc_insertmultimedia.svg', 'SO'),\n"
         "\t\t\t{ type: 'separator', id: 'euvideo-media-break', orientation: 'vertical' }\n\t\t];\n"
         "\t\tvar wanted = ['picture-transform-dialog', 'picture-align', 'picture-distribute', 'picture-arrange', 'picture-group'];\n"
         "\t\tvar walk = function(entry) {\n"
         "\t\t\tif (!entry) return;\n"
         "\t\t\tif (wanted.indexOf(entry.id) >= 0)\n"
         "\t\t\t\tcontent.push(JSON.parse(JSON.stringify(entry).replace(/\"picture-/g, '\"euvideo-')));\n"
         "\t\t\telse (entry.children || []).forEach(walk);\n\t\t};\n"
         "\t\twalk(this.getPictureTab());\n"
         "\t\treturn this.getTabPage('EuVideo', content);\n\t},\n\n"
         "\tgetPictureTab: function() {\n"),
    ])
    t.patch("browser/src/docdispatcher.ts", [
        ("the Icons command",
         "\t\tthis.actionsMap['presentation-currentslide'] = () => {\n",
         "\t\tthis.actionsMap['euicons'] = () => (window as any).euOpenIcons?.(); // euoffice\n"
         "\t\tthis.actionsMap['eumediaplay'] = () => (window as any).euMedia?.('play');\n"
         "\t\tthis.actionsMap['eumediamute'] = () => (window as any).euMedia?.('mute');\n\n"
         "\t\t// euoffice: an arrow key with nothing selected scrolls a slide larger than the view,\n"
         "\t\t// else goes to the next or previous slide\n"
         "\t\tthis.actionsMap['euarrow'] = (way: string) => {\n"
         "\t\t\tconst on = way === 'down' || way === 'right';\n"
         "\t\t\tconst step = (on ? 60 : -60) * app.dpiScale;\n"
         "\t\t\tconst flat = way === 'left' || way === 'right';\n"
         "\t\t\tif (\n\t\t\t\tapp.activeDocument.activeLayout.scroll(\n\t\t\t\t\tflat ? step : 0,\n\t\t\t\t\tflat ? 0 : step,\n\t\t\t\t\ttrue,\n\t\t\t\t)\n\t\t\t)\n\t\t\t\treturn;\n"
         "\t\t\tconst part = app.map.getCurrentPartNumber();\n"
         "\t\t\tif (on && part < app.map._docLayer._parts - 1) app.map.setPart('next');\n"
         "\t\t\telse if (!on && part > 0) app.map.setPart('prev');\n"
         "\t\t};\n\n"
         "\t\tthis.actionsMap['presentation-currentslide'] = () => {\n"),
        ("the show starts from the slide asked for last",
         "\t\t\tconst startSlideNumber = app.map.getCurrentPartNumber();\n\t\t\tif (window.canvasSlideshowEnabled) {\n\t\t\t\tif (app.map.uiManager.shouldShowPresenterConsole())\n\t\t\t\t\tapp.map.fire('newpresentinconsole', { startSlideNumber });\n",
         "\t\t\tconst euLayer: any = app.map._docLayer;\n"
         "\t\t\tconst startSlideNumber =\n\t\t\t\teuLayer._euAskedPart !== undefined &&\n\t\t\t\tDate.now() - euLayer._euAskedAt < 8000 &&\n\t\t\t\teuLayer._euAskedPart < euLayer._parts\n\t\t\t\t\t? euLayer._euAskedPart\n\t\t\t\t\t: app.map.getCurrentPartNumber(); // euoffice\n"
         "\t\t\tif (window.canvasSlideshowEnabled) {\n\t\t\t\tif (app.map.uiManager.shouldShowPresenterConsole())\n\t\t\t\t\tapp.map.fire('newpresentinconsole', { startSlideNumber });\n"),
        # Pass 8 (Jim 2026-11-25: "when another screen connected should have presented view on one screen
        # even when with one screen wanted it off, and easily switchable which screen as which")
        ("with a second screen the show goes on one and the presenter's view on the other, whatever the one-screen choice",
         "\t\t\t\tif (app.map.uiManager.shouldShowPresenterConsole())\n\t\t\t\t\tapp.map.fire('newpresentinconsole', { startSlideNumber });\n",
         "\t\t\t\tif (\n\t\t\t\t\tapp.map.uiManager.shouldShowPresenterConsole() ||\n\t\t\t\t\t(window as any).euScreens > 1 // euoffice (branding.js)\n\t\t\t\t)\n"
         "\t\t\t\t\tapp.map.fire('newpresentinconsole', { startSlideNumber });\n"),
        ("… from the first slide too",
         "\t\t\t\t\t!isWelcomePresentation &&\n\t\t\t\t\tapp.map.uiManager.shouldShowPresenterConsole()\n\t\t\t\t)\n",
         "\t\t\t\t\t!isWelcomePresentation &&\n\t\t\t\t\t(app.map.uiManager.shouldShowPresenterConsole() ||\n\t\t\t\t\t\t(window as any).euScreens > 1) // euoffice\n\t\t\t\t)\n"),
        ("which screen shows the slides: swapped, and remembered (qt/WebView.cpp)",
         "\t\tthis.actionsMap['euicons'] = () => (window as any).euOpenIcons?.(); // euoffice\n",
         "\t\tthis.actionsMap['euicons'] = () => (window as any).euOpenIcons?.(); // euoffice\n"
         "\t\tthis.actionsMap['euswapscreens'] = () => window.postMobileMessage('EXCHANGEMONITORS');\n"),
    ])
    t.patch("browser/src/control/Toolbar.js", [
        ("a save that runs is known, so a close waits for it",
         "\t\tif (window.bridge) {\n\t\t\twindow.postMobileMessage('SAVESTARTED');\n\t\t}\n",
         "\t\tthis._euSaving = Date.now(); // euoffice: since when (pass 9)\n\t\tif (window.bridge) {\n\t\t\twindow.postMobileMessage('SAVESTARTED');\n\t\t}\n"),
        ("a font drawn by its exact stand-in is not called missing",
         "\t\tconst isMissing = !!fontName && typeof fonts === 'object' &&\n"
         "\t\t\t!Object.prototype.hasOwnProperty.call(fonts, fontName);\n",
         "\t\t// euoffice: Office's fonts whose free twin has the very same widths are not \"missing\"\n"
         "\t\tconst twin = { 'calibri': 'Carlito', 'calibri light': 'Carlito', 'cambria': 'Caladea',\n"
         "\t\t\t'arial': 'Liberation Sans', 'helvetica': 'Liberation Sans', 'arial narrow': 'Liberation Sans Narrow',\n"
         "\t\t\t'times new roman': 'Liberation Serif', 'courier new': 'Liberation Mono', 'georgia': 'Gelasio',\n"
         "\t\t\t'segoe ui': 'Selawik' }[(fontName || '').toLowerCase()];\n"
         "\t\tconst has = (f) => Object.prototype.hasOwnProperty.call(fonts, f);\n"
         "\t\tconst isMissing = !!fontName && typeof fonts === 'object' && !has(fontName) && !(twin && has(twin));\n"),
    ])
    t.patch("browser/src/control/Permission.js", [
        ("closing unsaved work asks (Jim 2026-11-24); upstream saves by itself",
         "\t\tif (this._saveForNativeHost('CLOSE_WINDOW'))\n"
         "\t\t\tthis._pendingNativeSave = 'close';\n"
         "\t},\n",
         "\t\t// euoffice: a save is running: close when it is done (and ask again if there is more to save)\n"
         "\t\t// pass 9: a save that never answered (wsd drops one asked during its own) no longer holds every later close\n"
         "\t\tif (this._euSaving && Date.now() - this._euSaving < 60000) {\n\t\t\tthis._euCloseAfterSave = true;\n\t\t\treturn;\n\t\t}\n\t\tthis._euSaving = false;\n"
         "\t\t// euoffice: ask first; upstream saved over the file without a word\n"
         "\t\tif (this._permission === 'edit' && this._everModified && !this._fatal && app.socket.connected() &&\n"
         "\t\t\tthis['stateChangeHandler'].getItemValue('.uno:ModifiedStatus') !== 'false') {\n"
         "\t\t\tthis._euAskBeforeClose();\n"
         "\t\t\treturn;\n"
         "\t\t}\n"
         "\t\twindow.postMobileMessage('CLOSE_WINDOW');\n"
         "\t},\n\n"
         "\t// euoffice: Save, Don't save or Cancel\n"
         "\t_euAskBeforeClose: function () {\n"
         "\t\t// pass 9: asked already only while the question is still there to answer\n"
         "\t\tif (this._euAskingClose && document.querySelector('[id*=\"euaskclose\"]'))\n"
         "\t\t\treturn;\n"
         "\t\tthis._euAskingClose = true;\n"
         "\t\tvar that = this;\n"
         "\t\tvar cancel = function () {\n"
         "\t\t\tif (!that._euAskingClose)\n"
         "\t\t\t\treturn;\n"
         "\t\t\tthat._euAskingClose = false;\n"
         "\t\t\twindow.postMobileMessage('CLOSE_CANCELLED');\n"
         "\t\t};\n"
         "\t\tvar discard = function () {\n"
         "\t\t\tthat._euAskingClose = false;\n"
         "\t\t\twindow.postMobileMessage('CLOSE_WINDOW');\n"
         "\t\t};\n"
         "\t\tvar save = function () {\n"
         "\t\t\tthat._euAskingClose = false;\n"
         "\t\t\tif (that._saveForNativeHost('CLOSE_WINDOW'))\n"
         "\t\t\t\tthat._pendingNativeSave = 'close';\n"
         "\t\t};\n"
         "\t\tvar name = decodeURIComponent((this.options.doc || '').split(/[?#]/)[0].split('/').pop());\n"
         "\t\tthis.uiManager.showModalWithCustomButtons('euaskclose', _('Save changes?'),\n"
         "\t\t\t_('\"%FILENAME\" has changes that are not saved.').replace('%FILENAME', name), false,\n"
         "\t\t\t[{ id: 'euaskclose-cancel', text: _('Cancel') },\n"
         "\t\t\t\t{ id: 'euaskclose-discard', text: _('Don\\'t save') },\n"
         "\t\t\t\t{ id: 'euaskclose-save', text: _('Save'), 'has_default': true }],\n"
         "\t\t\t[{ id: 'euaskclose-cancel', func_: cancel },\n"
         "\t\t\t\t{ id: '__POPOVER__', func: cancel },\n"
         "\t\t\t\t{ id: '__DIALOG__', func: cancel },\n"
         "\t\t\t\t{ id: 'euaskclose-discard', func_: discard },\n"
         "\t\t\t\t{ id: 'euaskclose-save', func_: save }],\n"
         "\t\t\tundefined, 'euaskclose-save');\n"
         "\t},\n"),
        ("the save a close waited for is done",
         "\t_nativeSaveSucceeded: function (autosave) {\n\t\tif (this._takeAutosaveResult(autosave))\n\t\t\treturn;\n",
         "\t_nativeSaveSucceeded: function (autosave) {\n\t\tif (this._takeAutosaveResult(autosave))\n\t\t\treturn;\n"
         "\t\tthis._euSaving = false; // euoffice\n"
         "\t\tif (this._euCloseAfterSave) {\n\t\t\tthis._euCloseAfterSave = false;\n\t\t\tthis._pendingNativeSave = null;\n"
         "\t\t\twindow.postMobileMessage('SAVECOMPLETED');\n\t\t\tsetTimeout(this._saveAndClose.bind(this), 300);\n\t\t\treturn;\n\t\t}\n"),
        ("… or failed: the document stays open, and its prompt says so",
         "\t_nativeSaveFailed: function (autosave, errorDetail) {\n\t\tif (this._takeAutosaveResult(autosave))\n\t\t\treturn;\n",
         "\t_nativeSaveFailed: function (autosave, errorDetail) {\n\t\tif (this._takeAutosaveResult(autosave))\n\t\t\treturn;\n"
         "\t\tthis._euSaving = false; // euoffice\n\t\tif (this._euCloseAfterSave) {\n\t\t\tthis._euCloseAfterSave = false;\n\t\t\tthis._pendingNativeSave = 'close';\n\t\t}\n"),
    ])
    t.patch("browser/src/control/Control.BackstageView.ts", [
        ("the Open tab's folders", "\tprivate mountDialog(build: (close: () => void) => HTMLElement): void {\n",
         BACKSTAGE_FOLDERS + "\tprivate mountDialog(build: (close: () => void) => HTMLElement): void {\n"),
        ("… shown", "\t\t\t\tonAddCloudClick: () => this.showAddCloudDialog(),\n\t\t\t}),\n\t\t);\n",
         "\t\t\t\tonAddCloudClick: () => this.showAddCloudDialog(),\n\t\t\t}),\n\t\t);\n\t\tthis.euAppendFolders(); // euoffice\n"),
    ])
    t.patch("browser/src/slideshow/engine/AnimatedElement.ts", [
        ("an animated layer is cropped once, and only when it is drawn (upstream: twice, all of them, before the show)",
         "\tprivate aBaseElement: AnimatedObjectType;\n",
         "\t// euoffice: cropped when first drawn, kept until the layer or its place changes\n"
         "\tprivate euBase: AnimatedObjectType = null;\n\tprivate euBaseLayer: ImageBitmap = null;\n\tprivate euBaseBox: string = '';\n"
         "\tprivate get aBaseElement(): AnimatedObjectType {\n"
         "\t\tconst b = this.aBBoxInCanvas;\n"
         "\t\tconst box = b ? [b.x, b.y, b.width, b.height].join() : '';\n"
         "\t\tif (!this.euBase || this.euBaseLayer !== this.aLayer || this.euBaseBox !== box) {\n"
         "\t\t\tthis.euBase = this.createBaseElement(this.aLayer, b);\n"
         "\t\t\tthis.euBaseLayer = this.aLayer;\n\t\t\tthis.euBaseBox = box;\n\t\t}\n"
         "\t\treturn this.euBase;\n\t}\n"),
        ("… not before the show",
         "\t\tthis.aBaseElement = this.createBaseElement(this.aLayer, this.aBBoxInCanvas);\n", ""),
        ("… from a layer sent cropped",
         "\t\tcontext.drawImage(\n\t\t\tlayer,\n\t\t\tbounds.x,\n\t\t\tbounds.y,\n\t\t\tbounds.width,\n\t\t\tbounds.height,\n\t\t\t0,\n\t\t\t0,\n\t\t\tbounds.width,\n\t\t\tbounds.height,\n\t\t);\n\t\treturn canvas.transferToImageBitmap();\n",
         "\t\tconst crop = (this.animatedLayerInfo?.content as any)?.euCrop; // euoffice\n"
         "\t\tif (crop) {\n\t\t\tcontext.drawImage(layer, crop.x - bounds.x, crop.y - bounds.y);\n\t\t\treturn canvas.transferToImageBitmap();\n\t\t}\n"
         "\t\tcontext.drawImage(\n\t\t\tlayer,\n\t\t\tbounds.x,\n\t\t\tbounds.y,\n\t\t\tbounds.width,\n\t\t\tbounds.height,\n\t\t\t0,\n\t\t\t0,\n\t\t\tbounds.width,\n\t\t\tbounds.height,\n\t\t);\n\t\treturn canvas.transferToImageBitmap();\n"),
        ("a layer that came after its slide was shown", "\tprivate resetProperties() {\n",
         "\t// euoffice: the slide is on screen and no effect has run yet (clicks wait)\n"
         "\tpublic euLate() {\n\t\tthis.resetProperties();\n\t}\n\n\tprivate resetProperties() {\n"),
        ("… and not for a message", "\t\t\t\telement width: ${this.aBaseElement.width}\n\t\t\t\telement height: ${this.aBaseElement.height}\n", "", 1),
    ])
    t.patch("browser/src/slideshow/engine/SlideShowNavigator.ts", [
        ("clicks wait for the layers still coming",
         "\tdispatchEffect(userInitiated: boolean = true) {\n",
         "\t// euoffice: the slide is shown, layers that appear on a click are still coming\n"
         "\tprivate euHeld: boolean = false;\n\tprivate euHeldClick: boolean = false;\n"
         "\tpublic euForget() {\n\t\tthis.euHeld = false;\n\t\tthis.euHeldClick = false;\n\t}\n"
         "\tpublic euHoldClicks(hold: boolean) {\n\t\tthis.euHeld = hold;\n"
         "\t\tif (hold) {\n\t\t\tthis.euHeldClick = false;\n\t\t} else if (this.euHeldClick) {\n\t\t\tthis.euHeldClick = false;\n\t\t\tthis.dispatchEffect();\n\t\t}\n\t}\n\n"
         "\tdispatchEffect(userInitiated: boolean = true) {\n"
         "\t\tif (this.euHeld && userInitiated && !this.isSlideLoading) {\n\t\t\tthis.euHeldClick = true;\n\t\t\treturn;\n\t\t}\n"),
        ("… on this slide only", "\t\tthis.isSlideLoading = true;\n\t\tthis.isEffectPending = false;\n",
         "\t\tthis.isSlideLoading = true;\n\t\tthis.isEffectPending = false;\n\t\tthis.euForget(); // euoffice\n"),
    ])
    t.patch("kit/SlideCompressor.hpp", [
        ("what was sent is not sent again (layers go out as they are ready)",
         "                sendFunc(it->_output);\n        }\n    }\n",
         "                sendFunc(it->_output);\n        }\n        _items.clear(); // euoffice\n    }\n"),
    ])
    t.patch("kit/ChildSession.cpp", [
        ("slide layers go out as they are ready, not all at the end",
         "    SlideCompressor scomp(_docManager->getSyncPool());\n    while (!done)\n    {\n        success = renderNextSlideLayer(scomp, bufferWidth, bufferHeight, devicePixelRatio, done,\n                                       tokens.substrFromToken(1), compressedLayers);\n        if (!success)\n            break;\n    }\n\n"
         "    scomp.compress([this](const std::vector<char>& output) {\n",
         "    SlideCompressor scomp(_docManager->getSyncPool());\n"
         "    // euoffice: the first layers at once, then four at a time\n"
         "    const auto sendLayer = [this](const std::vector<char>& output) { sendBinaryFrame(output.data(), output.size()); };\n"
         "    int euLayers = 0;\n"
         "    while (!done)\n    {\n        success = renderNextSlideLayer(scomp, bufferWidth, bufferHeight, devicePixelRatio, done,\n                                       tokens.substrFromToken(1), compressedLayers);\n        if (!success)\n            break;\n"
         "        if (++euLayers <= 2 || euLayers % 4 == 0)\n            scomp.compress(sendLayer);\n    }\n\n"
         "    scomp.compress([this](const std::vector<char>& output) {\n"),
        ("the end of a rendering always names its slide",
         "    if (EnableExperimental)\n    {\n        msg << R\"(\", \"slidehash\": \")\" << hash << R\"(\", \"compressedLayers\": )\"\n",
         "    msg << R\"(\", \"slidehash\": \")\" << hash; // euoffice\n    if (EnableExperimental)\n    {\n        msg << R\"(\", \"compressedLayers\": )\"\n"),
        ("an animated layer is sent cropped to what it draws",
         "            root->set(\"width\", width);\n            root->set(\"height\", height);\n            json = JsonUtil::jsonToString(root);\n",
         "            root->set(\"width\", width);\n            root->set(\"height\", height);\n"
         "            // euoffice: most of an animated layer is empty; only its drawn part is sent\n"
         "            if (root->has(\"type\") && root->get(\"type\").toString() == \"animated\")\n            {\n"
         "                unsigned x0 = width, x1 = 0, y0 = height, y1 = 0;\n"
         "                const unsigned char* px = pixmap->data();\n"
         "                for (unsigned y = 0; y < height; ++y)\n                {\n"
         "                    const uint32_t* row = reinterpret_cast<const uint32_t*>(px + size_t(4) * width * y);\n"
         "                    unsigned a = 0;\n                    while (a < width && !row[a])\n                        ++a;\n"
         "                    if (a == width)\n                        continue;\n"
         "                    unsigned b = width - 1;\n                    while (b > a && !row[b])\n                        --b;\n"
         "                    x0 = std::min(x0, a);\n                    x1 = std::max(x1, b);\n"
         "                    y0 = std::min(y0, y);\n                    y1 = y;\n                }\n"
         "                if (x0 > x1)\n                    x0 = x1 = y0 = y1 = 0;\n"
         "                const unsigned w = x1 - x0 + 1, h = y1 - y0 + 1;\n"
         "                for (unsigned y = 0; y < h; ++y)\n"
         "                    std::memmove(pixmap->data() + size_t(4) * w * y,\n"
         "                                 px + size_t(4) * (size_t(width) * (y0 + y) + x0), size_t(4) * w);\n"
         "                pixmap->resize(size_t(4) * w * h);\n"
         "                // the page draws animated layers through a 2D canvas, which takes straight alpha;\n"
         "                // BGRA is turned straight below, RGBA is not (grey frames round animated pictures)\n"
         "                if (tileMode != COKitTileMode::BGRA)\n                {\n"
         "                    png_row_info euRow;\n                    euRow.rowbytes = pixmap->size();\n"
         "                    Png::unpremultiply_rgba_data(nullptr, &euRow, pixmap->data());\n                }\n"
         "                root->set(\"width\", w);\n                root->set(\"height\", h);\n"
         "                Poco::JSON::Object::Ptr crop = new Poco::JSON::Object;\n"
         "                crop->set(\"x\", x0);\n                crop->set(\"y\", y0);\n"
         "                crop->set(\"fullWidth\", width);\n                crop->set(\"fullHeight\", height);\n"
         "                if (Poco::JSON::Object::Ptr content = root->getObject(\"content\"))\n"
         "                    if (Poco::JSON::Object::Ptr image = content->getObject(\"content\"))\n"
         "                        image->set(\"euCrop\", crop);\n            }\n"
         "            json = JsonUtil::jsonToString(root);\n"),
        ("a recovery copy: the document as it stands, beside its file, the document itself untouched",
         "    std::string wopiFilename, url, format, filterOptions;\n\n    if (tokens.size() <= 1 ||\n        !getTokenString(tokens[1], \"url\", url))\n    {\n        sendTextFrameAndLogError(\"error: cmd=saveas kind=syntax\");\n        return false;\n    }\n",
         "    std::string wopiFilename, url, format, filterOptions;\n\n    if (tokens.size() <= 1 ||\n        !getTokenString(tokens[1], \"url\", url))\n    {\n        sendTextFrameAndLogError(\"error: cmd=saveas kind=syntax\");\n        return false;\n    }\n\n"
         "    // euoffice: the desktop app's crash-recovery copy (branding.js, Bridge.cpp)\n"
         "    if (tokens.size() > 3 && tokens.equals(3, \"options=EuRecovery\") && Util::isMobileApp())\n    {\n"
         "        getTokenString(tokens[2], \"format\", format);\n"
         "        const std::string part = url + \".part\";\n"
         "        if (!getLOKitDocument()->saveAs(part.c_str(), format.c_str(), nullptr))\n        {\n"
         "            LOG_ERR(\"euoffice: no recovery copy\");\n            return false;\n        }\n"
         "        const std::string to = Poco::URI(url).getPath();\n"
         "        return std::rename(Poco::URI(part).getPath().c_str(), to.c_str()) == 0;\n    }\n"),
    ])
    t.patch("browser/src/control/Control.UIManager.ts", [
        ("a slide's page is not dark because the app is: only where the person chose it (upstream: new text and outlines came out white on white slides)",
         "\t\tvar backgroundDark = window.prefs.getBoolean(darkBackgroundPrefName, inDarkTheme);\n\t\treturn backgroundDark;\n",
         "\t\tvar euSlides = app.map && app.map._docLayer && app.map.isPresentationOrDrawing(); // euoffice\n"
         "\t\tvar backgroundDark = window.prefs.getBoolean(\n\t\t\tdarkBackgroundPrefName + (euSlides ? '.slides' : ''),\n\t\t\teuSlides ? false : inDarkTheme,\n\t\t);\n\t\treturn backgroundDark;\n"),
        ("… nor its switch", "\t\tvar backgroundDark = window.prefs.getBoolean(darkBackgroundPrefName, inDarkTheme);\n\n\t\t// swap them",
         "\t\tif (app.map._docLayer && app.map.isPresentationOrDrawing())\n\t\t\tdarkBackgroundPrefName += '.slides'; // euoffice\n\t\tvar backgroundDark = this.isBackgroundDark();\n\n\t\t// swap them"),
    ])
    t.patch("browser/src/control/Parts.js", [
        ("the slide asked for last, until the engine (busy with another) says so too",
         "\t\tvar notifyServer = function () {\n",
         "\t\tif (!external) { // euoffice\n\t\t\tdocLayer._euAskedPart = docLayer._selectedPart;\n\t\t\tdocLayer._euAskedAt = Date.now();\n\t\t}\n\n\t\tvar notifyServer = function () {\n"),
    ])
    t.patch("browser/src/control/Control.PresentationBar.js", [
        ("the panel's button starts from the slide shown, as PowerPoint's does",
         "\t\t\t\t\t\tcommand: 'presentation'\n", "\t\t\t\t\t\tcommand: 'presentation-currentslide' // euoffice\n"),
    ])
    t.patch("browser/src/canvas/sections/ShapeHandlesSection.ts", [
        ("the selection's frame is seen on any slide: dark dashes on a light line",
         "\t\tthis.context.beginPath();\n\t\tthis.context.strokeStyle = app.map.uiManager.isBackgroundDark() ? 'white' : 'black';\n\t\tthis.context.setLineDash([3, 3]);\n\n\t\tconst draggedFromHere =\n",
         "\t\tfor (const euPass of [0, 1]) { // euoffice\n"
         "\t\tthis.context.beginPath();\n\t\tthis.context.lineWidth = app.dpiScale;\n\t\tthis.context.strokeStyle = euPass ? '#3a3a3a' : '#ffffff';\n"
         "\t\tthis.context.setLineDash(euPass ? [4 * app.dpiScale, 3 * app.dpiScale] : []);\n\n\t\tconst draggedFromHere =\n"),
        ("… ends", "\t\t\tthis.drawViewRectangle(this.boundingRectangle);\n\n\t\tthis.context.setLineDash([]);\n\t\tthis.context.closePath();\n",
         "\t\t\tthis.drawViewRectangle(this.boundingRectangle);\n\n\t\tthis.context.setLineDash([]);\n\t\tthis.context.closePath();\n\t\t}\n"),
        ("the outline while dragging", "\t\tthis.context.strokeStyle = app.map.uiManager.isBackgroundDark() ? 'white' : 'black';\n\t\tthis.context.lineWidth = app.dpiScale;\n",
         "\t\tthis.context.strokeStyle = '#D4860A'; // euoffice: seen on light and dark\n\t\tthis.context.lineWidth = 1.5 * app.dpiScale;\n"),
        # Pass 8 (Jim 2026-11-25: "horizontal stretch of textbox preview shows stretched text instead of changed wrapping")
        ("a box with text being resized shows its new frame, never its text stretched (the text is wrapped anew when the drag ends)",
         "\t\tsvg.children[0].style.transform = 'translate('",
         "\t\t// euoffice: the picture of a text is not stretched; the frame the drag leads to is drawn instead\n"
         "\t\tif (!GraphicSelection.inPlaceActive && !GraphicSelection.hasDarkOverlay()) {\n"
         "\t\t\tconst euText =\n\t\t\t\tsvg.querySelector('text') !== null && svg.querySelector('.Graphic') === null;\n"
         "\t\t\tsvg.classList.toggle('eu-scaling-text', euText);\n"
         "\t\t\tconst w = Math.abs(shapeRecProps.width), h = Math.abs(shapeRecProps.height);\n"
         "\t\t\tthis.sectionProperties.inPlaceResizeRectangle =\n"
         "\t\t\t\teuText && Math.abs(shapeRecProps.angleRadian) < 0.001\n"
         "\t\t\t\t\t? cool.SimpleRectangle.fromCorePixels([\n\t\t\t\t\t\t\tshapeRecProps.center.pX - w * 0.5,\n\t\t\t\t\t\t\tshapeRecProps.center.pY - h * 0.5,\n\t\t\t\t\t\t\tw,\n\t\t\t\t\t\t\th,\n\t\t\t\t\t\t])\n"
         "\t\t\t\t\t: null;\n\t\t}\n"
         "\t\tsvg.children[0].style.transform = 'translate('"),
        ("… until the drag is over",
         "\thideSVG() {\n\t\tif (this.sectionProperties.svg && !this.sectionProperties.hasVideo)\n",
         "\thideSVG() {\n"
         "\t\tif (this.sectionProperties.svg?.classList.contains('eu-scaling-text')) {\n"
         "\t\t\tthis.sectionProperties.svg.classList.remove('eu-scaling-text'); // euoffice\n"
         "\t\t\tthis.sectionProperties.inPlaceResizeRectangle = null;\n\t\t}\n"
         "\t\tif (this.sectionProperties.svg && !this.sectionProperties.hasVideo)\n"),
        ("Ctrl+click adds to what is chosen (layer_desk7.py)",
         "\t\tvar modifier = MouseControl.readModifier(e);\n\n\t\t// Capture position for the timer callback.\n",
         "\t\tvar modifier = MouseControl.euChoosing(MouseControl.readModifier(e)); // euoffice\n\n\t\t// Capture position for the timer callback.\n"),
        ("a video muted here is muted in the deck",
         "\t\tShapeHandlesSection.addVideoSupportHandlers(videos);\n\t}\n",
         "\t\tShapeHandlesSection.addVideoSupportHandlers(videos);\n\n"
         "\t\t// euoffice: the player's mute is the video's own, kept with the deck\n"
         "\t\tconst video = videos[0] as HTMLVideoElement;\n"
         "\t\tif (video) {\n\t\t\tvideo.muted = svgString.includes('data-eu-muted=\"true\"');\n"
         "\t\t\tlet was = video.muted;\n"
         "\t\t\tvideo.addEventListener('volumechange', () => {\n"
         "\t\t\t\tconst now = video.muted || video.volume === 0;\n"
         "\t\t\t\tif (now === was || !app.map.isEditMode()) return;\n\t\t\t\twas = now;\n"
         "\t\t\t\tapp.map.sendUnoCommand('.uno:EuMedia', {\n\t\t\t\t\tMute: { type: 'string', value: now ? 'true' : 'false' },\n\t\t\t\t});\n"
         "\t\t\t});\n\t\t}\n\t}\n"),
    ])
    t.patch("browser/src/canvas/sections/SelectionSection.ts", [
        ("Ctrl+click adds to what is chosen (layer_desk7.py)",
         "\t\tconst modifier = MouseControl.readModifier(e);\n\n\t\tthis.forgetThePendingClick();\n",
         "\t\tconst modifier = MouseControl.euChoosing(MouseControl.readModifier(e)); // euoffice\n\n\t\tthis.forgetThePendingClick();\n"),
        ("the frame of several objects", "\t\tthis.context.strokeStyle = app.map.uiManager.isBackgroundDark()\n\t\t\t? 'white'\n\t\t\t: 'black';\n\t\tthis.context.setLineDash([3, 3]);\n\t\tthis.context.beginPath();\n",
         "\t\tthis.context.lineWidth = app.dpiScale;\n\t\tthis.context.beginPath(); // euoffice: see ShapeHandlesSection\n"),
        ("… stroked twice", "\t\tthis.context.closePath();\n\t\tthis.context.stroke();\n\t\tthis.context.setLineDash([]);\n\t\tthis.context.restore();\n",
         "\t\tthis.context.closePath();\n\t\tthis.context.strokeStyle = '#ffffff';\n\t\tthis.context.setLineDash([]);\n\t\tthis.context.stroke();\n"
         "\t\tthis.context.strokeStyle = '#3a3a3a';\n\t\tthis.context.setLineDash([4 * app.dpiScale, 3 * app.dpiScale]);\n\t\tthis.context.stroke();\n\t\tthis.context.setLineDash([]);\n\t\tthis.context.restore();\n"),
    ])
    t.patch("browser/src/canvas/sections/ImpressSelectionRectangle.ts", [
        ("dragging a box around objects: seen on any slide (upstream's colour name does not exist, so it took the last one used)",
         "\t\t\tthis.context.strokeStyle = 'dark grey';\n\t\t\tthis.context.setLineDash([3, 3]);\n\t\t\tthis.context.strokeRect(\n\t\t\t\tthis.sectionProperties.positionOnMouseDown.pX,\n\t\t\t\tthis.sectionProperties.positionOnMouseDown.pY,\n\t\t\t\tthis.sectionProperties.selectionSize[0],\n\t\t\t\tthis.sectionProperties.selectionSize[1],\n\t\t\t);\n\t\t\tthis.context.setLineDash([]);\n\t\t\tthis.context.closePath();\n",
         "\t\t\t// euoffice\n\t\t\tconst rect: [number, number, number, number] = [\n\t\t\t\tthis.sectionProperties.positionOnMouseDown.pX,\n\t\t\t\tthis.sectionProperties.positionOnMouseDown.pY,\n\t\t\t\tthis.sectionProperties.selectionSize[0],\n\t\t\t\tthis.sectionProperties.selectionSize[1],\n\t\t\t];\n"
         "\t\t\tthis.context.fillStyle = 'rgba(212, 134, 10, 0.14)';\n\t\t\tthis.context.fillRect(...rect);\n"
         "\t\t\tthis.context.lineWidth = app.dpiScale;\n\t\t\tthis.context.strokeStyle = '#D4860A';\n\t\t\tthis.context.strokeRect(...rect);\n\t\t\tthis.context.closePath();\n"),
    ])
    t.patch("browser/src/app/GraphicSelectionMiddleware.ts", [
        ("the video's mute is known to its player", "\t\t\t\t<video controls=\"controls\" width=\"' +\n\t\t\tvideoDesc.width +\n",
         "\t\t\t\t<video controls=\"controls\" data-eu-muted=\"' +\n\t\t\t(videoDesc.muted ? 'true' : 'false') +\n\t\t\t'\" width=\"' +\n\t\t\tvideoDesc.width +\n"),
    ])
    t.patch("browser/src/slideshow/VideoRenderer.ts", [
        ("a muted video plays muted", "\t\tvideo.setup(this.sId, this._slideRenderer, videoInfo.url);\n",
         "\t\tvideo.setup(this.sId, this._slideRenderer, videoInfo.url);\n\t\tvideo.videoElement.muted = !!(videoInfo as any).muted; // euoffice\n", 2),
    ])
    t.patch("browser/src/control/backstage/Sidebar.tsx", [
        ("the start screen's header names euoffice",
         '<span class="backstage-header-title">Collabora Office</span>',
         '<span class="backstage-header-title">{(window as any).brandProductName || \'Office\'}</span>'),
    ])
    t.patch("wsd/DocumentBroker.cpp", [
        ("no save the person did not ask for (the desktop app sets COOL_NO_AUTOSAVE; closing asks in the page)",
         "    ASSERT_CORRECT_THREAD();\n\n    // If we aren't saving already.\n    if (_docState.activity() == DocumentState::Activity::Save)\n",
         "    ASSERT_CORRECT_THREAD();\n\n"
         "    // euoffice: upstream's variable turns the timers off; the saves on closing follow it too\n"
         "    if (std::getenv(\"COOL_NO_AUTOSAVE\") != nullptr)\n        return false;\n\n"
         "    // If we aren't saving already.\n    if (_docState.activity() == DocumentState::Activity::Save)\n"),
    ])


def lay_engine(t):
    t.patch("engine/sd/source/ui/animations/CustomAnimationList.cxx", [
        ("the animation list's rows are words, not pictures of words (drawn white, blurred and cut off in the apps)",
         "    mxTreeView->set_column_custom_renderer(1, true);\n",
         "    // euoffice: the rows are text (see euRowText); no custom renderer\n"),
        ("a row's text: how it starts, what moves, the effect",
         "void CustomAnimationList::append( CustomAnimationEffectPtr pEffect )\n{\n",
         "// euoffice: one line per effect: a mark for how it starts, what it moves, the effect's name\n"
         "static OUString euRowText(const CustomAnimationEffectPtr& pEffect, const OUString& rDescription)\n{\n"
         "    OUString sStart;\n"
         "    switch (pEffect->getNodeType())\n    {\n"
         "        case EffectNodeType::ON_CLICK: sStart = u\"\\u25B8 \"_ustr; break;\n"
         "        case EffectNodeType::AFTER_PREVIOUS: sStart = u\"\\u23F1 \"_ustr; break;\n"
         "        default: sStart = u\"+ \"_ustr; break;\n    }\n"
         "    OUString sEffect = CustomAnimationPresets::getCustomAnimationPresets().getUINameForPresetId(pEffect->getPresetId());\n"
         "    if (pEffect->getPresetClass() == EffectPresetClass::EXIT)\n"
         "        sEffect = SdResId(STR_CUSTOMANIMATION_EXIT).replaceFirst(\"%1\", sEffect);\n"
         "    if (sEffect.isEmpty())\n        return sStart + rDescription;\n"
         "    return sStart + sEffect + u\" \\u00B7 \"_ustr + rDescription;\n}\n\n"
         "void CustomAnimationList::append( CustomAnimationEffectPtr pEffect )\n{\n"),
        ("a drop is refused only onto a row that is itself moving (upstream: onto the row with the cursor, which need not be)",
         "    const bool bMoveNotSelf  = !xDndEffectInsertBefore || (mxDndEffectDragging && mxTreeView->iter_compare(*xDndEffectInsertBefore, *mxDndEffectDragging) != 0);\n",
         "    bool bMoveNotSelf = true; // euoffice\n"
         "    if (xDndEffectInsertBefore)\n        for (const auto& pEntry : mDndEffectsSelected)\n"
         "            if (mxTreeView->iter_compare(*xDndEffectInsertBefore, *pEntry) == 0)\n                bMoveNotSelf = false;\n"),
        ("after a drop the moved rows are chosen again by their effect (the list was rebuilt: the old row is gone)",
         "        mpController->onDragNDropComplete(\n            std::move(aEffects),\n            pTarget ? pTarget->getEffect() : nullptr );\n\n"
         "        // Reset selection\n        mxTreeView->select(*mxDndEffectDragging);\n        Select();\n",
         "        const std::vector< CustomAnimationEffectPtr > aMoved(aEffects); // euoffice\n"
         "        mxDndEffectDragging.reset();\n        mDndEffectsSelected.clear();\n"
         "        mpController->onDragNDropComplete(\n            std::move(aEffects),\n            pTarget ? pTarget->getEffect() : nullptr );\n\n"
         "        // Reset selection\n        mxTreeView->unselect_all();\n"
         "        for (const auto& pMoved : aMoved)\n            select(pMoved);\n        Select();\n"),
        ("the rows take it",
         "        mxEntries.emplace_back(std::make_unique<CustomAnimationListEntryItem>(aDescription, pEffect));\n",
         "        mxEntries.emplace_back(std::make_unique<CustomAnimationListEntryItem>(aDescription, pEffect));\n"
         "        aDescription = euRowText(pEffect, aDescription); // euoffice\n"),
        # Pass 8 (Jim 2026-11-25: "when animations are bullet by bullet ... like powerpoint they start condensed
        # as a unit back to back but can then move other stuff in between them")
        ("a text box's paragraphs one after another are one row, opened to see each; something moved in between splits them",
         "            xParentEntry = mxTreeView->make_iterator(mxLastParentEntry.get());\n\n        // create an entry for the effect\n",
         "            xParentEntry = mxTreeView->make_iterator(mxLastParentEntry.get());\n"
         "        else if (mxLastParentEntry && xTargetShape.is() && mxLastTargetShape == xTargetShape // euoffice\n"
         "                 && aTarget.getValueType() == ::cppu::UnoType<ParagraphTarget>::get())\n        {\n"
         "            CustomAnimationListEntryItem* pLast = weld::fromId<CustomAnimationListEntryItem*>(mxTreeView->get_id(*mxLastParentEntry));\n"
         "            if (pLast && pLast->getEffect()\n"
         "                && pLast->getEffect()->getTarget().getValueType() == ::cppu::UnoType<ParagraphTarget>::get())\n"
         "                xParentEntry = mxTreeView->make_iterator(mxLastParentEntry.get());\n        }\n\n"
         "        // create an entry for the effect\n"),
    ])
    t.patch("engine/vcl/source/graphic/Manager.cxx", [
        ("pictures stay in memory as the machine allows (upstream: 300 MB, then dropped after 10 s and decoded again)",
         "        bSwapEnabled = Cache::GraphicManager::GraphicSwappingEnabled::get();\n",
         "        bSwapEnabled = Cache::GraphicManager::GraphicSwappingEnabled::get();\n"
         "#if defined LINUX && !defined ANDROID\n"
         "        // euoffice: a thirty-second of the memory, at most 600 MB, never less than set (pass 9: the 2 GB of\n"
         "        // pass 1 stayed held, idle or not, and with a show's layers took the machine's memory)\n"
         "        const sal_Int64 nMemory = sal_Int64(sysconf(_SC_PHYS_PAGES)) * sysconf(_SC_PAGE_SIZE);\n"
         "        rMemoryLimit = std::max(rMemoryLimit, std::min<sal_Int64>(nMemory / 32, 600000000));\n"
         "#endif\n"),
        ("its header", "#include <unotools/configmgr.hxx>\n",
         "#include <unotools/configmgr.hxx>\n#if defined LINUX && !defined ANDROID\n#include <algorithm>\n#include <unistd.h>\n#endif\n"),
    ])
    t.patch("engine/sd/source/ui/animations/CustomAnimationPane.cxx", [
        ("a text box of a PowerPoint deck is animated by its paragraphs too when it shows nothing but text",
         "            sShapeType == \"com.sun.star.presentation.SubtitleShape\" || sShapeType == \"com.sun.star.drawing.TextShape\" )\n",
         "            sShapeType == \"com.sun.star.presentation.SubtitleShape\" || sShapeType == \"com.sun.star.drawing.TextShape\"\n"
         "            || sShapeType == \"com.sun.star.drawing.CustomShape\" ) // euoffice\n"),
        ("… one click for each bullet, also from the Add menu",
         "                if( xShape.is() && !hasVisibleShape( xShape ) )\n                {\n                    mpMainSequence->createTextGroup( pCreated, 1, -1.0, false, false );\n",
         "                // euoffice: with more than one paragraph (a lone line stays one effect)\n"
         "                sal_Int32 nEuParagraphs = 0;\n"
         "                if (Reference<css::container::XEnumerationAccess> xParas(xShape, UNO_QUERY); xParas.is())\n"
         "                    for (Reference<css::container::XEnumeration> xEnum(xParas->createEnumeration()); xEnum.is() && xEnum->hasMoreElements(); xEnum->nextElement())\n"
         "                        ++nEuParagraphs;\n"
         "                if( xShape.is() && nEuParagraphs > 1 && !hasVisibleShape( xShape ) )\n                {\n                    mpMainSequence->createTextGroup( pCreated, 1, -1.0, false, false );\n"),
        ("Add works for a chosen row too", "    mxPBAddEffect->set_sensitive( maViewSelection.hasValue() );\n",
         "    // euoffice: for the item of a chosen row as well\n"
         "    mxPBAddEffect->set_sensitive( maViewSelection.hasValue() || nSelectionCount != 0 );\n"),
        ("… and takes its item (one paragraph's row: that paragraph)",
         "    else\n    {\n        OSL_FAIL(\"sd::CustomAnimationPane::onAdd(), unknown view selection!\" );\n        return;\n    }\n",
         "    else if (maListSelection.empty())\n    {\n        OSL_FAIL(\"sd::CustomAnimationPane::onAdd(), unknown view selection!\" );\n        return;\n    }\n\n"
         "    // euoffice: the items of the chosen rows, when nothing is selected on the slide or when one\n"
         "    // paragraph's row is chosen\n"
         "    {\n        ParagraphTarget aParagraph;\n"
         "        const bool bParagraph = maListSelection.size() == 1 && (maListSelection.front()->getTarget() >>= aParagraph);\n"
         "        if (bParagraph || aTargets.empty())\n        {\n"
         "            aTargets.clear();\n            bHasText = false;\n"
         "            for (const CustomAnimationEffectPtr& pEffect : maListSelection)\n            {\n"
         "                const Any aTarget(pEffect->getTarget());\n"
         "                if (std::find(aTargets.begin(), aTargets.end(), aTarget) == aTargets.end())\n"
         "                    aTargets.push_back(aTarget);\n            }\n        }\n"
         "        if (aTargets.empty())\n            return;\n    }\n"),
        ("the effect the Add menu asked for",
         "    if( pDescriptor )\n    {\n        const double fDuration = pDescriptor->getDuration();\n        mxCBXDuration->set_value(fDuration*100.0, FieldUnit::NONE);\n        bool bHasSpeed = pDescriptor->getDuration() > 0.001;\n        mxCBXDuration->set_sensitive( bHasSpeed );\n        mxFTDuration->set_sensitive( bHasSpeed );\n\n        mxCustomAnimationList->unselect_all();\n",
         "    // euoffice: the button carries the effect chosen in its menu (executor.cxx, \"eupreset\")\n"
         "    const OUString sAsked = mxPBAddEffect->get_accessible_description();\n"
         "    if (sAsked.startsWith(\"ooo-\"))\n"
         "        if (CustomAnimationPresetPtr pAsked = CustomAnimationPresets::getCustomAnimationPresets().getEffectDescriptor(sAsked))\n"
         "            pDescriptor = pAsked;\n\n"
         "    if( pDescriptor )\n    {\n        const double fDuration = pDescriptor->getDuration();\n        mxCBXDuration->set_value(fDuration*100.0, FieldUnit::NONE);\n        bool bHasSpeed = pDescriptor->getDuration() > 0.001;\n        mxCBXDuration->set_sensitive( bHasSpeed );\n        mxFTDuration->set_sensitive( bHasSpeed );\n\n        mxCustomAnimationList->unselect_all();\n"),
    ])
    t.patch("engine/vcl/jsdialog/executor.cxx", [
        ("a button asked with a choice (the Add effect menu)",
         "                if (sAction == \"click\")\n                {\n                    pButton->clicked();\n                    return true;\n                }\n                else if (sAction == \"toggle\")\n",
         "                if (sAction == \"click\")\n                {\n                    pButton->clicked();\n                    return true;\n                }\n"
         "                else if (sAction == \"eupreset\") // euoffice\n                {\n"
         "                    const OUString sWas = pButton->get_accessible_description();\n"
         "                    pButton->set_accessible_description(rData.at(u\"data\"_ustr));\n"
         "                    pButton->clicked();\n"
         "                    pButton->set_accessible_description(sWas);\n"
         "                    return true;\n                }\n"
         "                else if (sAction == \"toggle\")\n"),
        ("several rows chosen together",
         "                else if (sAction == \"activate\")\n                {\n                    sal_Int32 nRow = o3tl::toInt32(rData.at(u\"data\"_ustr));\n\n                    pTreeView->unselect_all();\n",
         "                else if (sAction == \"euselect\") // euoffice: \"3,4,7\"\n                {\n"
         "                    const OUString sRows = rData.at(u\"data\"_ustr);\n                    pTreeView->unselect_all();\n"
         "                    sal_Int32 nIndex = sRows.isEmpty() ? -1 : 0;\n"
         "                    while (nIndex >= 0)\n                    {\n"
         "                        std::unique_ptr<weld::TreeIter> itRow(pTreeView->make_iterator());\n"
         "                        if (pTreeView->get_iter_abs_pos(*itRow, o3tl::toInt32(o3tl::getToken(sRows, 0, ',', nIndex))))\n"
         "                            pTreeView->select(*itRow);\n                    }\n"
         "                    KitTrigger::trigger_changed(*pTreeView);\n                    return true;\n                }\n"
         "                else if (sAction == \"activate\")\n                {\n                    sal_Int32 nRow = o3tl::toInt32(rData.at(u\"data\"_ustr));\n\n                    pTreeView->unselect_all();\n"),
        ("a row moved by dragging, to a named place",
         "                else if (sAction == \"dragstart\")\n",
         "                else if (sAction == \"eumove\") // euoffice: \"from;before\", -1 for the end\n                {\n"
         "                    const OUString sMove = rData.at(u\"data\"_ustr);\n"
         "                    const sal_Int32 nSep = sMove.indexOf(';');\n"
         "                    if (nSep > 0)\n"
         "                        pTreeView->eu_move(o3tl::toInt32(sMove.subView(0, nSep)),\n"
         "                                           o3tl::toInt32(sMove.subView(nSep + 1)));\n"
         "                    return true;\n                }\n"
         "                else if (sAction == \"dragstart\")\n"),
    ])
    t.patch("engine/vcl/inc/jsdialog/jsdialogbuilder.hxx", [
        ("moving rows by dragging", "    void drag_start();\n    void drag_end();\n",
         "    void drag_start();\n    void drag_end();\n\n"
         "    // euoffice: move the row (or the chosen rows with it) before another, -1 = to the end\n"
         "    void eu_move(sal_Int32 nFrom, sal_Int32 nBefore);\n"
         "    virtual bool get_dest_row_at_pos(const Point& rPos, weld::TreeIter* pResult, bool bDnDMode,\n"
         "                                     bool bAutoScroll = true) override;\n"
         "    bool m_bEuMoving = false;\n    sal_Int32 m_nEuBefore = -1;\n"),
    ])
    t.patch("engine/vcl/jsdialog/jsdialogbuilder.cxx", [
        ("moving rows by dragging", "void JSTreeView::drag_start() { g_DragSource = this; }\n",
         "void JSTreeView::drag_start() { g_DragSource = this; }\n\n"
         "bool JSTreeView::get_dest_row_at_pos(const Point& rPos, weld::TreeIter* pResult, bool bDnDMode,\n"
         "                                     bool bAutoScroll)\n{\n"
         "    if (!m_bEuMoving)\n        return SalInstanceTreeView::get_dest_row_at_pos(rPos, pResult, bDnDMode, bAutoScroll);\n"
         "    if (m_nEuBefore < 0 || !pResult)\n        return false;\n"
         "    return get_iter_abs_pos(*pResult, m_nEuBefore);\n}\n\n"
         "void JSTreeView::eu_move(sal_Int32 nFrom, sal_Int32 nBefore)\n{\n"
         "    std::unique_ptr<weld::TreeIter> xFrom(make_iterator());\n"
         "    if (!m_xDropTarget.is() || !get_iter_abs_pos(*xFrom, nFrom))\n        return;\n\n"
         "    // a row outside the choice moves alone\n"
         "    std::vector<std::unique_ptr<weld::TreeIter>> aRows;\n"
         "    if (is_selected(*xFrom))\n"
         "        selected_foreach([&](weld::TreeIter& rRow) {\n"
         "            aRows.emplace_back(make_iterator(&rRow));\n            return false;\n        });\n"
         "    set_cursor_without_notify(*xFrom);\n"
         "    unselect_all();\n"
         "    if (aRows.empty())\n        aRows.emplace_back(make_iterator(xFrom.get()));\n"
         "    for (const auto& rRow : aRows)\n        select(*rRow);\n\n"
         "    bool bUnsetIcon = false;\n"
         "    if (m_aDragBeginHdl.Call(bUnsetIcon))\n        return;\n"
         "    g_DragSource = this;\n    m_bEuMoving = true;\n    m_nEuBefore = nBefore;\n"
         "    css::datatransfer::dnd::DropTargetDropEvent aEvent;\n"
         "    aEvent.Source = static_cast<css::datatransfer::dnd::XDropTarget*>(m_xDropTarget.get());\n"
         "    aEvent.Context = new JSDropTargetDropContext();\n"
         "    aEvent.LocationX = 50;\n    aEvent.LocationY = 50;\n"
         "    aEvent.DropAction = css::datatransfer::dnd::DNDConstants::ACTION_MOVE;\n"
         "    aEvent.SourceActions = css::datatransfer::dnd::DNDConstants::ACTION_MOVE;\n"
         "    m_xDropTarget->fire_drop(aEvent);\n"
         "    m_bEuMoving = false;\n    g_DragSource = nullptr;\n    sendUpdate();\n}\n"),
    ])
    t.patch("engine/sd/source/ui/inc/SlideshowLayerRenderer.hxx", [
        ("a layer's place among the slide's layers", "    Color maFontColor = COL_AUTO;\n\n    bool isEmpty()",
         "    Color maFontColor = COL_AUTO;\n    sal_Int32 mnEuIndex = -1; // euoffice\n\n    bool isEmpty()"),
    ])
    t.patch("engine/sd/source/ui/tools/SlideshowLayerRenderer.cxx", [
        ("what the slide shows at first is drawn and sent first; what appears later follows, each with its place",
         "        // Merge text field render passes into the main render pass list.\n",
         "        // euoffice\n        {\n            sal_Int32 nIndex = 0;\n"
         "            for (RenderPass& rPass : mrRenderState.maRenderPasses)\n"
         "                if (rPass.meStage == RenderStage::Slide)\n                    rPass.mnEuIndex = nIndex++;\n"
         "            std::stable_partition(\n                mrRenderState.maRenderPasses.begin(), mrRenderState.maRenderPasses.end(),\n"
         "                [this](const RenderPass& rPass) {\n"
         "                    if (rPass.meStage != RenderStage::Slide || !rPass.mbAnimation || !rPass.mpObject)\n                        return true;\n"
         "                    auto it = mrRenderState.maAnimationRenderInfoList.find(rPass.mpObject);\n"
         "                    if (it == mrRenderState.maAnimationRenderInfoList.end())\n                        return true;\n"
         "                    if (rPass.mnParagraph >= 0)\n                    {\n"
         "                        auto itPara = it->second.maParagraphInfos.find(rPass.mnParagraph);\n"
         "                        return itPara == it->second.maParagraphInfos.end()\n                               || itPara->second.moInitiallyVisible.value_or(true);\n                    }\n"
         "                    return !it->second.moObjectInfo\n                           || it->second.moObjectInfo->moInitiallyVisible.value_or(true);\n                });\n        }\n\n"
         "        // Merge text field render passes into the main render pass list.\n"),
        ("… written",
         "    aJsonWriter.put(\"index\", maRenderState.currentIndex());\n    aJsonWriter.put(\"slideHash\", msSlideHash);\n\n    SdrObject* pObject = rRenderPass.mpObject;\n",
         "    aJsonWriter.put(\"index\", rRenderPass.mnEuIndex >= 0 ? rRenderPass.mnEuIndex : maRenderState.currentIndex()); // euoffice\n    aJsonWriter.put(\"slideHash\", msSlideHash);\n\n    SdrObject* pObject = rRenderPass.mpObject;\n"),
        ("its header", "#include <SlideshowLayerRenderer.hxx>\n", "#include <SlideshowLayerRenderer.hxx>\n#include <algorithm>\n"),
    ])
    t.patch("engine/svx/source/svdraw/svdotext.cxx", [
        ("text keeps the fit it is drawn with while it is only being looked at in an edit; a change fits it afresh",
         "    if (fFontScale > 0.0 && fSpacingScale > 0.0 && !mbInEditMode)\n",
         "    // euoffice\n    const bool bUntouched = !mbInEditMode || (mpEditingOutliner && !mpEditingOutliner->IsModified());\n"
         "    if (fFontScale > 0.0 && fSpacingScale > 0.0 && bUntouched)\n"),
    ])
    t.patch("engine/svx/source/svdraw/svdotxed.cxx", [
        ("… from the start of the edit", "    else if (IsAutoFit())\n    {\n        setupAutoFitText(rOutl);\n    }\n",
         "    else if (IsAutoFit())\n    {\n        rOutl.ClearModifyFlag(); // euoffice: what was set above is not an edit\n        setupAutoFitText(rOutl);\n    }\n"),
        ("… and after one that changed nothing",
         "        if (IsAutoFit())\n        {\n            SdrTextFitToSizeTypeItem aItem(GetObjectItem(SDRATTR_TEXT_FITTOSIZE));\n",
         "        if (IsAutoFit() && rOutl.IsModified()) // euoffice\n        {\n            SdrTextFitToSizeTypeItem aItem(GetObjectItem(SDRATTR_TEXT_FITTOSIZE));\n"),
    ])
    t.patch("engine/avmedia/source/framework/mediaitem.cxx", [
        ("a media item from a plain yes or no: its mute (the editor's player)",
         "    if( ( rVal >>= aSeq ) && ( aSeq.getLength() == 10 ) )\n",
         "    bool bMuteOnly = false; // euoffice\n    if (rVal >>= bMuteOnly)\n    {\n        m_pImpl->m_bMute = bMuteOnly;\n        m_pImpl->m_nMaskSet = AVMediaSetMask::MUTE;\n        return true;\n    }\n\n"
         "    if( ( rVal >>= aSeq ) && ( aSeq.getLength() == 10 ) )\n"),
    ])
    t.patch("engine/svx/source/svdraw/MediaShellHelpers.cxx", [
        ("… reaches the object itself", "        .executeMediaItem(*pMediaItem);\n\n    return pMediaItem;\n",
         "        .executeMediaItem(*pMediaItem);\n"
         "    if (pMediaItem->getMaskSet() == AVMediaSetMask::MUTE) // euoffice\n"
         "        static_cast<SdrMediaObj*>(pObj)->setMediaProperties(*pMediaItem);\n\n    return pMediaItem;\n"),
    ])
    t.patch("engine/svx/source/svdraw/svdmrkv.cxx", [
        ("the player is told the mute", "                        aExtraInfo.append(\", \\\"url\\\": \\\"\" + mediaObj->getTempURL().toUtf8() + \"\\\"\");\n",
         "                        aExtraInfo.append(\", \\\"url\\\": \\\"\" + mediaObj->getTempURL().toUtf8() + \"\\\"\"\n"
         "                            + (mediaObj->getMediaProperties().isMute() ? \", \\\"muted\\\": true\" : \", \\\"muted\\\": false\")); // euoffice\n"),
    ])
    t.patch("engine/sd/source/filter/eppt/pptx-animations.cxx", [
        ("a video of any usual kind keeps its place in the timing (upstream: only .mp4)", layer_desk7.VIDEO_OLD, layer_desk7.VIDEO_KINDS),
        ("a muted video is saved muted (PowerPoint's attribute)",
         "        mpFS->startElementNS(XML_p, XML_video);\n        mpFS->startElementNS(XML_p, XML_cMediaNode);\n",
         "        bool bEuMute = false; // euoffice\n"
         "        if (uno::Reference<beans::XPropertySet> xProps(xShape, uno::UNO_QUERY); xProps.is()\n"
         "            && xProps->getPropertySetInfo()->hasPropertyByName(u\"Mute\"_ustr))\n"
         "            xProps->getPropertyValue(u\"Mute\"_ustr) >>= bEuMute;\n"
         "        mpFS->startElementNS(XML_p, XML_video);\n"
         "        if (bEuMute)\n            mpFS->startElementNS(XML_p, XML_cMediaNode, XML_mute, \"1\");\n"
         "        else\n            mpFS->startElementNS(XML_p, XML_cMediaNode);\n"),
    ])
    t.patch("engine/include/oox/ppt/animationspersist.hxx", [
        ("a muted video read", "        NP_ISNARRATION,\n        NP_SIZE_\n", "        NP_ISNARRATION,\n        NP_EUMUTE, // euoffice: after NP_TARGET\n        NP_SIZE_\n"),
    ])
    t.patch("engine/oox/source/ppt/timenodelistcontext.cxx", [
        ("a muted video read", "                    mbHideDuringShow = !rAttribs.getBool(XML_showWhenStopped, true);\n",
         "                    mbHideDuringShow = !rAttribs.getBool(XML_showWhenStopped, true);\n"
         "                    if (rAttribs.getBool(XML_mute, false)) // euoffice\n                        mpNode->getNodeProperties()[NP_EUMUTE] <<= true;\n"),
    ])
    t.patch("engine/oox/source/ppt/timenode.cxx", [
        ("a muted video read: its shape is muted",
         "                maNodeProperties[ NP_TARGET ] = mpTarget->convert( pSlide, nSubItem );\n",
         "                maNodeProperties[ NP_TARGET ] = mpTarget->convert( pSlide, nSubItem );\n"
         "                if (maNodeProperties[NP_EUMUTE].hasValue()) // euoffice\n                {\n"
         "                    Reference<css::beans::XPropertySet> xProps(maNodeProperties[NP_TARGET], UNO_QUERY);\n"
         "                    if (xProps.is() && xProps->getPropertySetInfo()->hasPropertyByName(u\"Mute\"_ustr))\n"
         "                        xProps->setPropertyValue(u\"Mute\"_ustr, cpo::uno::Any(true));\n                }\n"),
    ])
    lay_engine_pass8(t)


# Pass 8 (Jim 2026-11-25), the engine's part. Files no other list patches.
FUSEL_GROUP = (
    "    bMBDown = true;\n    bSelectionChanged = false;\n\n    if ( mpView->IsAction() )\n    {\n"
    "        if ( rMEvt.IsRight() )\n            mpView->BckAction();\n        return true;\n    }\n",
    "    bMBDown = true;\n    bSelectionChanged = false;\n\n    if ( mpView->IsAction() )\n    {\n"
    "        if ( rMEvt.IsRight() )\n            mpView->BckAction();\n        return true;\n    }\n\n"
    "    // euoffice (PowerPoint): a click on the one group chosen chooses the part of it clicked, which then\n"
    "    // moves and resizes alone; a click on nothing of the group one stands in leaves the group\n"
    "    if (comphelper::COKit::isActive() && rMEvt.IsLeft() && rMEvt.GetClicks() == 1 && !rMEvt.IsShift()\n"
    "        && !rMEvt.IsMod1() && !rMEvt.IsMod2() && !bReadOnly && !mpView->IsTextEdit()\n"
    "        && dynamic_cast<const DrawViewShell*>(&mrViewShell) != nullptr && !mpView->PickHandle(aMDPos))\n"
    "    {\n"
    "        SdrPageView* pEuView = mpView->GetSdrPageView();\n"
    "        const SdrMarkList& rEuMarks = mpView->GetMarkedObjectList();\n"
    "        SdrObject* pEuGroup = rEuMarks.GetMarkCount() == 1 ? rEuMarks.GetMark(0)->GetMarkedSdrObj() : nullptr;\n"
    "        if (pEuView && pEuGroup && pEuGroup->IsGroupObject() && !pEuGroup->isDiagram()\n"
    "            && pEuGroup->getSdrPageFromSdrObject() == pEuView->GetPage())\n"
    "        {\n"
    "            SdrPageView* pHitView = nullptr;\n"
    "            SdrObject* pPart = mpView->PickObj(aMDPos, mpView->getHitTolLog(), pHitView, SdrSearchOptions::DEEP);\n"
    "            while (pPart && pPart->getParentSdrObjectFromSdrObject() != pEuGroup)\n"
    "                pPart = pPart->getParentSdrObjectFromSdrObject();\n"
    "            if (pPart && pEuView->EnterGroup(pEuGroup))\n"
    "            {\n"
    "                mpView->UnmarkAllObj();\n"
    "                mpView->MarkObj(pPart, pEuView);\n"
    "                return true;\n"
    "            }\n"
    "        }\n"
    "        else if (pEuView && mpView->IsGroupEntered())\n"
    "        {\n"
    "            SdrPageView* pHitView = nullptr;\n"
    "            if (!mpView->PickObj(aMDPos, mpView->getHitTolLog(), pHitView, SdrSearchOptions::NONE))\n"
    "                mpView->LeaveAllGroup(); // the click goes on, on the page\n"
    "        }\n"
    "    }\n",
)


def lay_engine_pass8(t):
    t.patch("engine/sd/source/ui/func/fusel.cxx", [
        ("a part of a group chosen by a second click; a click outside the group leaves it (Jim: \"within grouped object selected not easily able to move subcomponent\")",
         FUSEL_GROUP[0], FUSEL_GROUP[1]),
    ])
    t.patch("engine/sd/source/ui/func/fudraw.cxx", [
        ("Esc leaves the group one stands in (the group is chosen; Esc again chooses nothing)",
         "    else if ( rMarkList.GetMarkCount() != 0 )\n    {\n",
         "    else if (mpView->IsGroupEntered()) // euoffice\n    {\n        mpView->LeaveAllGroup();\n        bReturn = true;\n    }\n"
         "    else if ( rMarkList.GetMarkCount() != 0 )\n    {\n"),
    ])
    t.patch("engine/svx/source/svdraw/svdotextdecomposition.cxx", [
        ("an empty placeholder's prompt at its own size, not at the fit the slide's text was given (Jim: \"'click to add text' is different size\"); the fit kept is the item's, so nothing saved changes",
         "    // do auto text scaling\n    setupAutoFitText(rOutliner, aAnchorTextSize);\n",
         "    // do auto text scaling\n    setupAutoFitText(rOutliner, aAnchorTextSize);\n"
         "    if (IsEmptyPresObj()) // euoffice: fitted afresh, as its own text\n    {\n"
         "        rOutliner.resetScalingParameters();\n        rOutliner.QuickFormatDoc();\n    }\n"),
    ])
