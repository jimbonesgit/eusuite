// euview's PDF host: pdf.js's PDFViewer component, driven by euview (PdfEngine.kt).
//  in:  window.euHost.{find, findClose, goTo, night, zoom, password, thumb}  (zoom('page-width'): back to the fit)
//  out: post('loaded'|'page'|'find'|'outline'|'thumb'|'password'|'error'|'link', …)
import { post, params, setColours } from './bridge.mjs'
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
const viewer = new PDFViewer({
  container, eventBus, linkService, findController,
  textLayerMode: 1,                                  // the words are there: select and copy
  annotationMode: pdfjsLib.AnnotationMode.ENABLE_FORMS,
  annotationEditorMode: pdfjsLib.AnnotationEditorType.DISABLE,
  removePageBorders: true,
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
  const meta = await doc.getMetadata().catch(() => null)
  post('loaded', { pages: doc.numPages, title: meta?.info?.Title || '' })
  outline()
} catch (e) {
  post('error', { message: String(e?.message || e), kind: e?.name || '' })
}

