// euview's PDF host: pdf.js's PDFViewer component, driven by euview (PdfEngine.kt).
//  in:  window.euHost.{find, findClose, goTo, night, zoom, password, thumb}  (zoom('page-width'): back to the fit)
//         annotating: euHost.{tool, undo, redo, colour, thickness, picked, save, saved}
//         signing: euHost.{addSignature, signatures, signCancel, remove}  (sign.mjs: the dialog and the kept signatures)
//  out: post('loaded'|'page'|'find'|'outline'|'thumb'|'password'|'error'|'link', …)
//         annotating: post('tools'|'modified'|'pickImage'|'pickFailed'|'saveStart'|'saveChunk'|'saveEnd'|'saveFailed', …)
//         signing: post('sigLoad'|'sigStore'|'signing'|'sigSaid', …)
import { post, params, setColours } from './bridge.mjs'
import { signatures } from './sign.mjs'
import * as pdfjsLib from '../engines/pdfjs/build/pdf.min.mjs'

globalThis.pdfjsLib = pdfjsLib
const { EventBus, PDFViewer, PDFLinkService, PDFFindController } = await import('../engines/pdfjs/web/pdf_viewer.mjs')
const ENGINE = '../engines/pdfjs/'
pdfjsLib.GlobalWorkerOptions.workerSrc = ENGINE + 'build/pdf.worker.min.mjs'

setColours(params.get('ground'), params.get('ink'), params.get('accent'))
document.body.classList.toggle('night', params.get('night') === '1')

const container = document.getElementById('viewerContainer')
const eventBus = new EventBus()
// links: inside the file they move the view; out of it they go to euview, which asks the system
const linkService = new PDFLinkService({ eventBus, externalLinkEnabled: false })
linkService.addLinkAttributes = (link, url) => {
  link.href = '#'
  link.title = url
  link.onclick = e => { e.preventDefault(); post('link', { url }); return false }
}
const findController = new PDFFindController({ eventBus, linkService })
// SIGNING (sign.mjs): pdf.js's signature editor asks this for the signature; a Cancel there puts the tool down
const signing = signatures({ pdfjsLib, post, putDown: () => setTool('none'), wanted: () => mode === T.SIGNATURE })
const viewer = new PDFViewer({
  container, eventBus, linkService, findController,
  textLayerMode: 1,                                  // the words are there: select and copy
  annotationMode: pdfjsLib.AnnotationMode.ENABLE_FORMS,
  // ANNOTATING (docs/EUVIEW.md "PDF"): pdf.js's own editor (AnnotationEditorUIManager), present from the start in
  // its resting mode (NONE: reading as before); euview's bar picks a tool. Highlight colours are pdf.js's own five.
  annotationEditorMode: pdfjsLib.AnnotationEditorType.NONE,
  annotationEditorHighlightColors: 'yellow=#FFFF98,green=#53FFBC,blue=#80EBFF,pink=#FFCBE6,red=#FF4F5F',
  signatureManager: signing.manager,
  removePageBorders: true,
  imageResourcesPath: ENGINE + 'web/images/',        // the icons of notes already in the file (a sticky note's speech bubble)
  // no maxCanvasPixels of ours: pdf.js sets its own for Android (5 MP a page canvas, sharp detail drawn on top
  // when zoomed); the 16 MP that stood here cost 64 MB a page and let a big scan run the phone out of memory
})
linkService.setViewer(viewer)

let doc = null
let pending = null     // the password callback while euview asks
const startPage = parseInt(params.get('page') || '1', 10)
const startScale = params.get('scale') || 'page-width'

eventBus.on('pagesinit', () => {
  viewer.currentScaleValue = startScale
  if (startPage > 1) viewer.currentPageNumber = Math.min(startPage, doc.numPages)
})
// TURNING THE PHONE: the page keeps its fit (as Firefox's viewer does on resize); a zoom the person pinched stays
let resizeTimer = 0
window.addEventListener('resize', () => {
  clearTimeout(resizeTimer)
  resizeTimer = setTimeout(() => {
    if (!doc) return
    const v = viewer.currentScaleValue
    if (!v || ['auto', 'page-fit', 'page-width'].includes(v)) viewer.currentScaleValue = v || startScale
    viewer.update()
  }, 120)
})
eventBus.on('pagechanging', ({ pageNumber }) => post('page', { page: pageNumber, pages: doc?.numPages ?? 0 }))
eventBus.on('scalechanging', ({ scale, presetValue }) => post('scale', { scale, preset: presetValue ?? null }))
const findCount = m => post('find', { current: m?.current ?? 0, total: m?.total ?? 0 })
eventBus.on('updatefindmatchescount', ({ matchesCount }) => findCount(matchesCount))
eventBus.on('updatefindcontrolstate', ({ state, matchesCount }) => {
  findCount(matchesCount)
  if (state === 1) post('find', { current: 0, total: 0, none: true })   // FindState.NOT_FOUND
})

// pinch to zoom, as Firefox's viewer does it (TouchManager is pdf.js's own)
const touchAC = new AbortController()
new pdfjsLib.TouchManager({
  container: window,
  isPinchingDisabled: () => false,
  isPinchingStopped: () => false,
  onPinching: (origin, prevDistance, distance) => {
    if (prevDistance > 0) viewer.updateScale({ drawingDelay: 400, scaleFactor: distance / prevDistance, origin })
  },
  signal: touchAC.signal,
})

// DOUBLE-TAP, as every phone viewer does it: at the page's fit, twice as close on the point tapped;
// zoomed (by a pinch or a double-tap), back to the fit. One finger, two quick taps in one place;
// a pinch, a drag, a link or a form field is never read as one.
let tapAt = null, gesture = null
const FIT_PRESETS = ['auto', 'page-fit', 'page-width']
window.addEventListener('touchstart', e => {
  if (e.touches.length > 1) { gesture = null; tapAt = null; return }
  const t = e.touches[0]
  gesture = { x: t.clientX, y: t.clientY, at: e.timeStamp, still: true }
}, { passive: true, capture: true })
window.addEventListener('touchmove', e => {
  const t = e.touches[0]
  if (gesture && t && Math.hypot(t.clientX - gesture.x, t.clientY - gesture.y) > 12) gesture.still = false
}, { passive: true, capture: true })
window.addEventListener('touchend', e => {
  const g = gesture; gesture = null
  if (!g || !g.still || e.touches.length > 0 || e.timeStamp - g.at > 300 || !doc) { tapAt = null; return }
  if (e.target?.closest?.('a, input, textarea, select, button, .annotationLayer section')) { tapAt = null; return }
  // while a tool is on, taps belong to the tool (two quick taps in Text mode are not a zoom)
  if (annotating()) { tapAt = null; return }
  const prev = tapAt
  if (prev && e.timeStamp - prev.at < 320 && Math.hypot(g.x - prev.x, g.y - prev.y) < 40) {
    tapAt = null
    e.preventDefault()   // no click, no word picked from the second tap
    window.getSelection?.()?.removeAllRanges()
    if (FIT_PRESETS.includes(viewer.currentScaleValue)) viewer.updateScale({ drawingDelay: 200, scaleFactor: 2, origin: [g.x, g.y] })
    else viewer.currentScaleValue = 'page-width'
  } else tapAt = { x: g.x, y: g.y, at: e.timeStamp }
}, { passive: false, capture: true })

async function outline() {
  const items = await doc.getOutline().catch(() => null)
  const flat = []
  const walk = async (list, depth) => {
    for (const it of list ?? []) {
      let page = null
      try {
        const dest = typeof it.dest === 'string' ? await doc.getDestination(it.dest) : it.dest
        if (Array.isArray(dest)) page = typeof dest[0] === 'number' ? dest[0] + 1 : (await doc.getPageIndex(dest[0])) + 1
      } catch (e) { /* an outline entry pointing nowhere */ }
      flat.push({ title: it.title || '', page, depth })
      await walk(it.items, depth + 1)
    }
  }
  await walk(items, 0)
  post('outline', { items: flat })
}

const thumbs = new Map()
async function thumb(n, width) {
  if (!doc || n < 1 || n > doc.numPages || thumbs.has(n)) return
  thumbs.set(n, true)
  try {
    const page = await doc.getPage(n)
    const vp0 = page.getViewport({ scale: 1 })
    const vp = page.getViewport({ scale: width / vp0.width })
    const canvas = document.createElement('canvas')
    canvas.width = Math.ceil(vp.width); canvas.height = Math.ceil(vp.height)
    await page.render({ canvas, viewport: vp }).promise
    post('thumb', { page: n, data: canvas.toDataURL('image/jpeg', 0.8) })
    canvas.width = canvas.height = 0
  } catch (e) { thumbs.delete(n) }
}

// ── ANNOTATING: pdf.js's own editor, driven from euview's bar ─────────────────────────────────────────────
const T = pdfjsLib.AnnotationEditorType, P = pdfjsLib.AnnotationEditorParamsType
const TOOLS = { none: T.NONE, highlight: T.HIGHLIGHT, text: T.FREETEXT, draw: T.INK, picture: T.STAMP, sign: T.SIGNATURE }
const toolName = mode => Object.keys(TOOLS).find(k => TOOLS[k] === mode) ?? 'none'
let ui = null                       // pdf.js's AnnotationEditorUIManager, once the document has one
let mode = T.NONE
const annotating = () => mode !== T.NONE
eventBus.on('annotationeditoruimanager', ({ uiManager }) => {
  ui = uiManager
  // every step the editor takes (a stroke, a box, a move, an undo) counts as a change at once: a drawing is only
  // put into the document's storage when its tool is put down, and a stroke must never be lost to a Back before that
  for (const name of ['addCommands', 'undo', 'redo']) {
    const own = ui[name]
    ui[name] = function (...a) { const r = own.apply(this, a); markDirty(); return r }
  }
})
const states = { undo: false, redo: false, selected: false }
const sendTools = () => post('tools', { tool: toolName(mode), ...states })
eventBus.on('editingstateschanged', ({ details }) => {
  states.undo = !!details.hasSomethingToUndo; states.redo = !!details.hasSomethingToRedo; states.selected = !!details.hasSelectedEditor
  sendTools()
})
eventBus.on('annotationeditormodechanged', ({ mode: m }) => { mode = m; sendTools() })
// pdf.js itself asks for another tool now and then (a pasted picture switches to the picture tool): followed
// (only while a tool is on: an annotation being committed as the person puts the tools down must not pick one up again)
eventBus.on('switchannotationeditormode', evt => {
  if (mode === T.NONE || evt.mode === mode) return
  mode = evt.mode
  try { viewer.annotationEditorMode = evt } catch (e) { /* no editor */ }
})
// HIGHLIGHTING WITH A FINGER. pdf.js makes the highlight when a press that selected words ends; Android takes a
// held finger for its own selection and that end never comes, so the words were only selected (2026-12-20). Here:
// with Highlight in hand and a finger (not a mouse or a pen), the highlight is made once the selection has stood
// still a moment, so its handles can still be pulled first.
let byTouch = false, settle = 0
addEventListener('pointerdown', e => { byTouch = e.pointerType === 'touch' }, true)
document.addEventListener('selectionchange', () => {
  clearTimeout(settle)
  if (!byTouch || mode !== T.HIGHLIGHT) return
  settle = setTimeout(() => {
    const sel = document.getSelection()
    if (mode !== T.HIGHLIGHT || !ui || !sel || sel.isCollapsed || !sel.toString().trim()) return
    if (!sel.anchorNode?.parentElement?.closest('.textLayer')) return
    try { ui.highlightSelection('main_toolbar') } catch (e) { /* the selection left the page */ }
  }, 900)
})
function setTool(name) {
  const m = TOOLS[name]
  if (m === undefined || !ui || !doc) return
  // (another tool, or none, while the signature dialog is up: the dialog goes first, with the empty box made for it)
  if (m !== T.SIGNATURE && signing.open) signing.cancel()
  // what is being typed or drawn is finished first, as a click on pdf.js's own toolbar would do
  if (document.activeElement && document.activeElement !== document.body) document.activeElement.blur?.()
  mode = m
  viewer.annotationEditorMode = { mode: m }
  sendTools()
}
// A picture: pdf.js asks for one through a file <input> (its own flow, unchanged). In euview's shut WebView
// there is no file chooser, so the ask comes to euview, which opens the system's picker and hands the
// picture back at an address of its own (/pick/…), read here and given to that same <input>.
let pendingInput = null
const inputClick = HTMLInputElement.prototype.click
HTMLInputElement.prototype.click = function () {
  if (this.type !== 'file') return inputClick.call(this)
  if (pendingInput && pendingInput !== this) pendingInput.dispatchEvent(new Event('cancel'))
  pendingInput = this
  post('pickImage', {})
}
async function picked(url) {
  const input = pendingInput; pendingInput = null
  if (!input) return
  if (!url) { input.dispatchEvent(new Event('cancel')); return }
  try {
    const r = await fetch(url)
    if (!r.ok) throw new Error('not readable')
    const blob = await r.blob()
    const type = (r.headers.get('Content-Type') || blob.type || '').split(';')[0]
    if (!pdfjsLib.SupportedImageMimeTypes?.has?.(type) && !/^image\/(png|jpeg|gif|webp|bmp|avif|svg\+xml|apng|x-icon)$/.test(type)) throw new Error('kind ' + type)
    const dt = new DataTransfer()
    dt.items.add(new File([blob], 'picture', { type, lastModified: Date.now() }))
    input.files = dt.files
    input.dispatchEvent(new Event('change'))
  } catch (e) {
    input.dispatchEvent(new Event('cancel'))
    post('pickFailed', { message: String(e?.message || e) })
  }
}
// unsaved annotations (and form fields filled in): pdf.js's own "modified" flag, followed
let watched = null, dirty = false
function markDirty() { if (!dirty) { dirty = true; post('modified', { on: true }) } }
function watchModified() {
  const st = doc?.annotationStorage
  if (!st || watched === st) return
  watched = st
  st.onSetModified = markDirty
  st.onResetModified = () => { if (dirty) { dirty = false; post('modified', { on: false }) } }
}
const modeIs = m => new Promise(ok => {
  if (viewer.annotationEditorMode === m || viewer.annotationEditorMode === T.DISABLE) return ok()
  const t = setTimeout(ok, 1500)
  const on = e => { if (e.mode === m) { clearTimeout(t); eventBus.off('annotationeditormodechanged', on); ok() } }
  eventBus.on('annotationeditormodechanged', on)
})
// SAVE: the annotations written INTO the PDF by pdf.js (saveDocument: the file as it was, with the changes
// appended), handed to euview in pieces (a long PDF is many megabytes; one bridge message each piece).
const CHUNK = 768 * 1024
const b64 = bytes => new Promise((ok, no) => {
  const r = new FileReader()
  r.onload = () => ok(String(r.result).slice(String(r.result).indexOf(',') + 1))
  r.onerror = () => no(r.error)
  r.readAsDataURL(new Blob([bytes]))
})
let savingNow = false
async function save(tag) {
  if (!doc || savingNow) return
  savingNow = true
  try {
    // the tools are put down first: a drawing still open and a text box still being typed in are committed
    if (mode !== T.NONE) { setTool('none'); await modeIs(T.NONE) }
    const data = await doc.saveDocument()
    post('saveStart', { tag, size: data.length })
    for (let at = 0; at < data.length; at += CHUNK) post('saveChunk', { tag, data: await b64(data.subarray(at, Math.min(at + CHUNK, data.length))) })
    post('saveEnd', { tag, size: data.length })
  } catch (e) {
    post('saveFailed', { tag, message: String(e?.message || e) })
  } finally { savingNow = false }
}

window.euHost = {
  find(query, again, previous) {
    eventBus.dispatch('find', { source: null, type: again ? 'again' : '', query, caseSensitive: false,
      entireWord: false, highlightAll: true, findPrevious: !!previous, matchDiacritics: false })
  },
  findClose() { eventBus.dispatch('findbarclose', { source: null }) },
  goTo(n) { if (doc) viewer.currentPageNumber = Math.max(1, Math.min(n, doc.numPages)) },
  night(on) { document.body.classList.toggle('night', !!on) },
  colours(ground, ink, accent) { setColours(ground, ink, accent) },
  zoom(v) {
    if (v === 'in') viewer.increaseScale()
    else if (v === 'out') viewer.decreaseScale()
    else viewer.currentScaleValue = v
  },
  password(pw) { const p = pending; pending = null; p?.(pw) },
  thumb(n, width) { thumb(n, width || 160) },
  tool(name) { setTool(name) },
  undo() { ui?.undo() },
  redo() { ui?.redo() },
  // the colour (and the drawing's thickness) for what is selected, or for what comes next with this tool
  colour(c) {
    const type = { [T.HIGHLIGHT]: P.HIGHLIGHT_COLOR, [T.FREETEXT]: P.FREETEXT_COLOR, [T.INK]: P.INK_COLOR }[mode]
    if (type) ui?.updateParams(type, c)
  },
  thickness(w) { if (mode === T.INK) ui?.updateParams(P.INK_THICKNESS, w); else if (mode === T.HIGHLIGHT) ui?.updateParams(P.HIGHLIGHT_THICKNESS, w) },
  // a picture in the middle of the page in view (pdf.js then asks for it: see pickImage); once the tool is really in hand
  async addPicture() { if (mode !== T.STAMP) return; await modeIs(T.STAMP); if (mode === T.STAMP) ui?.updateParams(P.CREATE, null) },
  picked(url) { picked(url) },
  // a signature for the middle of the page in view: pdf.js makes its box and asks sign.mjs for the signature
  async addSignature() { if (mode !== T.SIGNATURE) return; await modeIs(T.SIGNATURE); if (mode === T.SIGNATURE && !signing.open) ui?.updateParams(P.CREATE, {}) },
  /** The kept signatures' file, as text (null: there is none), in answer to 'sigLoad'. */
  signatures(text) { signing.stored(text) },
  signCancel() { signing.cancel() },
  /** What is selected on the page (a signature, a picture, a text box, a drawing) taken off; Undo brings it back. */
  remove() { ui?.delete() },
  save(tag) { save(tag) },
  /** euview couldn't keep what was saved (a refused write, a cancelled copy): the changes count as unsaved again. */
  modifiedAgain() { dirty = false; markDirty() },
}
post('ready')

const task = pdfjsLib.getDocument({
  url: params.get('doc'),
  cMapUrl: ENGINE + 'cmaps/', cMapPacked: true,
  standardFontDataUrl: ENGINE + 'standard_fonts/',
  wasmUrl: ENGINE + 'wasm/',
  iccUrl: ENGINE + 'iccs/',
  isEvalSupported: false,
  enableXfa: false,
  disableRange: true,
})
task.onPassword = (update, reason) => { pending = update; post('password', { again: reason === pdfjsLib.PasswordResponses.INCORRECT_PASSWORD }) }
try {
  doc = await task.promise
  viewer.setDocument(doc)
  linkService.setDocument(doc, null)
  findController.setDocument?.(doc)
  watchModified()
  const meta = await doc.getMetadata().catch(() => null)
  post('loaded', { pages: doc.numPages, title: meta?.info?.Title || '' })
  outline()
} catch (e) {
  post('error', { message: String(e?.message || e), kind: e?.name || '' })
}

