// SIGNATURES IN euview's PDF PAGE (docs/EUVIEW.md "PDFs: one reader for the family", step 1; Jim, 2026-12-24).
//
// pdf.js's own signature editor does the placing, moving, sizing, removing, Undo and the writing into the PDF; it asks a
// "signature manager" for the signature itself. This is euview's: a dialog in the family's tones (the colours come from
// Compose as --ground / --ink / --accent, as for the rest of the page) where the person draws one with a finger, types
// one, or picks a picture of one, and the signatures they chose to keep.
//
// A signature here is a drawn mark placed on the page. It is not a cryptographic signature.
//
// THE KEPT SIGNATURES are one plain file of the person's own, written by euview outside this page (PdfSignatures.kt),
// in the shape the family's readers on the computer already share (scripts/mozilla/EuPdfSignatures.sys.mjs):
//     { v: 1, signatures: { <uuid>: { uuid, description, signatureData, timestamp } }, gone: { <uuid>: <when> } }
// `signatureData` is pdf.js's own packing (SignatureExtractor.compressSignature), so a signature kept by Firefox's
// reader reads here and the other way round. The page holds no storage of its own (the WebView has none): it asks
// euview for the file's text ('sigLoad', answered by euHost.signatures(text)) and hands back the whole new text
// ('sigStore'). Nothing leaves the phone.
//
//   in:  the object returned by signatures(): { manager, stored(text), cancel(), open }
//   out: post('sigLoad') · post('sigStore', { text }) · post('signing', { on }) · post('sigSaid', { text })

const MAX_TEXT = 8 * 1024 * 1024            // the file's ceiling, as on the computer
const HEIGHT_IN_PAGE = 40                   // points: the size a signature lands at, as in Firefox's reader
const UUID = /^[0-9a-f-]{8,64}$/i

const empty = () => ({ v: 1, signatures: {}, gone: {} })
const valid = s => !!s && typeof s.uuid === 'string' && UUID.test(s.uuid) && typeof s.description === 'string' && s.description.length <= 2000 &&
  typeof s.signatureData === 'string' && s.signatureData.length > 0 && s.signatureData.length <= 2 * 1024 * 1024 && Number.isFinite(s.timestamp)

/** The file's text read with care: anything that is not ours is left out, never trusted. */
export function parseStore(text) {
  const out = empty()
  if (typeof text !== 'string' || !text || text.length > MAX_TEXT) return out
  let o = null
  try { o = JSON.parse(text) } catch (e) { return out }
  if (!o || typeof o !== 'object') return out
  for (const [k, s] of Object.entries(o.signatures || {})) if (valid(s) && s.uuid === k) out.signatures[k] = { uuid: s.uuid, description: s.description, signatureData: s.signatureData, timestamp: s.timestamp }
  for (const [k, t] of Object.entries(o.gone || {})) if (UUID.test(k) && Number.isFinite(t)) out.gone[k] = t
  return out
}

/** 2026/12/26: the family's way of writing a day. */
export const day = t => { const d = new Date(t); const p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}/${p(d.getMonth() + 1)}/${p(d.getDate())}` }

const SVG = 'http://www.w3.org/2000/svg'
function el(tag, attrs = {}, ...kids) {
  const e = tag === 'svg' || tag === 'path' ? document.createElementNS(SVG, tag) : document.createElement(tag)
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'text') e.textContent = v
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v)
    else if (v !== false && v != null) e.setAttribute(k, v === true ? '' : v)
  }
  e.append(...kids.filter(Boolean))
  return e
}

export function signatures({ pdfjsLib, post, putDown, wanted }) {
  const X = pdfjsLib.SignatureExtractor
  // (an older WebView has no Response.bytes, which pdf.js's packing uses)
  if (typeof Response !== 'undefined' && !Response.prototype.bytes) Response.prototype.bytes = async function () { return new Uint8Array(await this.arrayBuffer()) }

  let store = empty()
  let loaded = false
  let waiting = []            // who waits for euview's answer to 'sigLoad'
  let now = null              // { ui, editor } while the dialog is open
  let tab = 'draw'
  let strokes = []            // the drawing: one array of x, y, x, y… a stroke, in the pad's own pixels
  let extracted = { type: null, picture: null }   // what pdf.js made of the typed words / the picture
  let lastGone = null         // the kept signature removed last, for its Undo
  let typeTimer = 0
  let dom = null

  // ── the file ──
  function stored(text) {
    store = parseStore(text)
    loaded = true
    const w = waiting; waiting = []
    for (const ok of w) ok()
    if (now) drawKept()
  }
  function load() {
    return new Promise(ok => {
      const t = setTimeout(ok, 1500)   // euview not answering: what is known stands
      waiting.push(() => { clearTimeout(t); ok() })
      post('sigLoad', {})
    })
  }
  function write() {
    const text = JSON.stringify(store)
    if (text.length > MAX_TEXT) return false
    post('sigStore', { text })
    return true
  }
  const kept = () => Object.values(store.signatures).sort((a, b) => b.timestamp - a.timestamp)

  // ── what pdf.js makes of a signature, for a small picture of it ──
  function shape(data) {
    const max = Math.max(data.width, data.height)
    return X.processDrawnLines({
      lines: { curves: data.newCurves.map(points => ({ points })), thickness: data.thickness, width: data.width, height: data.height },
      pageWidth: max, pageHeight: max, rotation: 0, innerMargin: 0, mustSmooth: false, areContours: data.areContours,
    })
  }
  function picture(svg, data) {
    svg.replaceChildren()
    const o = data && shape(data)
    if (!o) { svg.removeAttribute('viewBox'); return }
    svg.setAttribute('viewBox', o.outline.viewBox)
    svg.append(el('path', { d: o.outline.toSVGPath(), class: data.areContours ? 'contour' : 'line' }))
  }
  async function unpack(s) {
    const d = await X.decompressSignature(s.signatureData)
    if (!d || !d.outlines?.length) return null
    return { newCurves: d.outlines, areContours: d.areContours, thickness: d.thickness, width: d.width, height: d.height }
  }
  /** A signature for the page the editor waits on (pdf.js's own shaping, as its editor does for a kept one). */
  function forPage(data) {
    const { rawDims: { pageWidth, pageHeight }, rotation } = now.editor.parent.viewport
    return X.processDrawnLines({
      lines: { curves: data.newCurves.map(points => ({ points })), thickness: data.thickness, width: data.width, height: data.height },
      pageWidth, pageHeight, rotation, innerMargin: now.editor.constructor._INNER_MARGIN, mustSmooth: false, areContours: data.areContours,
    })
  }

  // ── the dialog ──
  function build() {
    const d = {}
    d.keptList = el('div', { class: 'sign-kept' })
    d.keptHead = el('h3', { text: 'Your kept signatures' })
    d.undo = el('div', { class: 'sign-undo', hidden: true },
      el('span', { text: 'Removed.' }), el('button', { type: 'button', class: 'plain', text: 'Undo', onclick: undoRemove }))
    d.tabs = el('div', { class: 'sign-tabs', role: 'tablist' })
    for (const [name, label] of [['draw', 'Draw'], ['type', 'Type'], ['picture', 'Picture']]) {
      d.tabs.append(el('button', { type: 'button', role: 'tab', 'data-tab': name, text: label, onclick: () => show(name) }))
    }
    // draw
    d.pad = el('svg', { class: 'sign-pad', role: 'img', 'aria-label': 'Draw your signature here' })
    d.padHint = el('span', { class: 'sign-hint', text: 'Draw with a finger' })
    d.clear = el('button', { type: 'button', class: 'plain', text: 'Clear', onclick: () => { strokes = []; drawPad(); ready() } })
    d.draw = el('div', { class: 'sign-pane', 'data-pane': 'draw' }, el('div', { class: 'sign-padbox' }, d.pad, d.padHint), el('div', { class: 'sign-row end' }, d.clear))
    pad(d.pad)
    // type
    d.words = el('input', { type: 'text', class: 'sign-words', placeholder: 'Type your name', maxlength: '80', autocomplete: 'off', autocapitalize: 'words', spellcheck: 'false',
      oninput: () => { clearTimeout(typeTimer); typeTimer = setTimeout(typed, 150) } })
    d.typeView = el('svg', { class: 'sign-view' })
    d.type = el('div', { class: 'sign-pane', 'data-pane': 'type' }, d.words, d.typeView)
    // picture
    d.file = el('input', { type: 'file', accept: 'image/*', hidden: true, onchange: () => pictured(d.file.files?.[0]) })
    d.choose = el('button', { type: 'button', class: 'tonal', text: 'Choose a picture…', onclick: () => d.file.click() })
    d.pictureView = el('svg', { class: 'sign-view' })
    d.pictureNote = el('p', { class: 'sign-note', text: 'A photo of your signature in dark ink on plain paper works best. Only its lines are kept.' })
    d.picture = el('div', { class: 'sign-pane', 'data-pane': 'picture' }, d.choose, d.file, d.pictureView, d.pictureNote)

    d.keep = el('input', { type: 'checkbox', id: 'sign-keep', checked: true })
    d.keepRow = el('label', { class: 'sign-keeprow', for: 'sign-keep' }, d.keep, el('span', { text: 'Keep it on this phone for next time' }))
    d.said = el('p', { class: 'sign-said', role: 'status', hidden: true })
    d.cancel = el('button', { type: 'button', class: 'plain', text: 'Cancel', onclick: () => close(false) })
    d.add = el('button', { type: 'button', class: 'tonal', text: 'Add to the page', onclick: add })
    d.card = el('div', { class: 'sign-card' },
      el('h2', { text: 'Signature' }),
      d.keptHead, d.keptList, d.undo,
      d.tabs, d.draw, d.type, d.picture,
      d.keepRow, d.said,
      el('div', { class: 'sign-row end' }, d.cancel, d.add),
      el('p', { class: 'sign-note', text: 'A signature here is a mark placed on the page. It is not a digital (cryptographic) signature.' }),
    )
    d.root = el('div', { id: 'sign', class: 'sign', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Add a signature', hidden: true }, d.card)
    // a press beside the card is a Cancel, as for the family's dialogs
    d.root.addEventListener('pointerdown', e => { if (e.target === d.root) close(false) })
    document.body.append(d.root)
    return d
  }

  function say(text) { dom.said.textContent = text || ''; dom.said.hidden = !text }

  function show(name) {
    tab = name
    for (const b of dom.tabs.children) { const on = b.dataset.tab === name; b.setAttribute('aria-selected', on ? 'true' : 'false'); b.classList.toggle('on', on) }
    for (const p of [dom.draw, dom.type, dom.picture]) p.hidden = p.dataset.pane !== name
    say('')
    ready()
    if (name === 'draw') drawPad()
  }

  function current() {
    if (tab === 'draw') {
      if (!strokes.length) return null
      const r = dom.pad.getBoundingClientRect()
      return now.editor.getDrawnSignature({ curves: strokes.map(points => ({ points })), thickness: 1, width: Math.max(1, Math.round(r.width)), height: Math.max(1, Math.round(r.height)) })
    }
    return extracted[tab]
  }
  function ready() { dom.add.disabled = tab === 'draw' ? strokes.length === 0 : !extracted[tab] }

  // the pad: strokes taken as the finger (pen, mouse) moves; the page under the dialog never scrolls from it
  function pad(svg) {
    let live = null, id = null
    const at = e => { const r = svg.getBoundingClientRect(); return [Math.max(0, Math.min(r.width, e.clientX - r.left)), Math.max(0, Math.min(r.height, e.clientY - r.top))] }
    svg.addEventListener('pointerdown', e => {
      if (e.button > 0 || live) return
      e.preventDefault()
      id = e.pointerId
      try { svg.setPointerCapture(id) } catch (x) { /* a made-up pointer (the tests) */ }
      live = at(e)
      strokes.push(live)
      drawPad(); ready()
    })
    svg.addEventListener('pointermove', e => {
      if (!live || e.pointerId !== id) return
      e.preventDefault()
      const [x, y] = at(e), n = live.length
      if (Math.hypot(x - live[n - 2], y - live[n - 1]) < 1.5) return
      live.push(x, y)
      drawPad()
    })
    const end = e => {
      if (!live || e.pointerId !== id) return
      // (where the finger left is the stroke's end: a quick stroke gives few places on the way, and its last may be far short)
      if (e.type === 'pointerup') { const [x, y] = at(e), n = live.length; if (Math.hypot(x - live[n - 2], y - live[n - 1]) >= 1.5) live.push(x, y) }
      // (a flick that gave only its two ends: pdf.js draws a line from three points up, so its middle is added)
      if (live.length === 4) live.splice(2, 0, (live[0] + live[2]) / 2, (live[1] + live[3]) / 2)
      live = null; id = null
      drawPad()
    }
    svg.addEventListener('pointerup', end)
    svg.addEventListener('pointercancel', end)
  }
  function drawPad() {
    const svg = dom.pad, r = svg.getBoundingClientRect()
    if (r.width > 0) svg.setAttribute('viewBox', `0 0 ${Math.round(r.width)} ${Math.round(r.height)}`)
    const d = strokes.map(p => {
      if (p.length === 2) return `M${p[0]} ${p[1]}l0.01 0`
      let s = `M${p[0]} ${p[1]}`
      for (let i = 2; i < p.length; i += 2) s += `L${p[i]} ${p[i + 1]}`
      return s
    }).join('')
    svg.replaceChildren(el('path', { d, class: 'line' }))
    dom.padHint.hidden = strokes.length > 0
    dom.clear.disabled = strokes.length === 0
  }

  function typed() {
    const text = dom.words.value.trim()
    extracted.type = null
    if (text && now) {
      try { extracted.type = now.editor.getFromText(text, { fontFamily: 'cursive', fontStyle: 'italic', fontWeight: '400' }) } catch (e) { extracted.type = null }
    }
    picture(dom.typeView, extracted.type)
    ready()
  }

  async function pictured(file) {
    dom.file.value = ''
    if (!file || !now) return
    extracted.picture = null
    say('')
    try {
      const bitmap = await createImageBitmap(file)
      try { extracted.picture = now?.editor.getFromImage(bitmap) ?? null } finally { bitmap.close?.() }
    } catch (e) { extracted.picture = null }
    if (!now) return
    picture(dom.pictureView, extracted.picture)
    if (!extracted.picture) say('No lines were found in that picture. Try one with dark ink on plain paper.')
    ready()
  }

  // ── the kept ones ──
  function drawKept() {
    const list = kept()
    dom.keptHead.hidden = dom.keptList.hidden = list.length === 0
    dom.keptList.replaceChildren()
    for (const s of list) {
      const view = el('svg', { class: 'sign-thumb' })
      const name = s.description.trim() || 'Signature'
      const use = el('button', { type: 'button', class: 'sign-use', 'aria-label': `Use ${name}, kept ${day(s.timestamp)}`, onclick: () => useKept(s) },
        view, el('span', { class: 'sign-name' }, el('b', { text: name }), el('small', { text: 'Kept ' + day(s.timestamp) })))
      const gone = el('button', { type: 'button', class: 'plain', text: 'Remove', 'aria-label': `Remove ${name}, kept ${day(s.timestamp)}`, onclick: () => removeKept(s) })
      dom.keptList.append(el('div', { class: 'sign-keptrow', 'data-uuid': s.uuid }, use, gone))
      unpack(s).then(d => picture(view, d), () => {})
    }
  }
  async function useKept(s) {
    if (!now) return
    let data = null
    try { const d = await unpack(s); data = d && forPage(d) } catch (e) { data = null }
    if (!now) return
    if (!data) { say('That kept signature can’t be read any more. Remove it and make it again.'); return }
    place(data, s.description, s.uuid)
  }
  function removeKept(s) {
    delete store.signatures[s.uuid]
    store.gone[s.uuid] = Date.now()     // (so a set joined with another reader's one day does not bring it back)
    lastGone = s
    write()
    dom.undo.hidden = false
    drawKept()
  }
  function undoRemove() {
    const s = lastGone; lastGone = null
    dom.undo.hidden = true
    if (!s) return
    store.signatures[s.uuid] = s
    delete store.gone[s.uuid]
    write()
    drawKept()
  }
  async function keep(data, description) {
    const signatureData = await X.compressSignature({ outlines: data.newCurves, areContours: data.areContours, thickness: data.thickness, width: data.width, height: data.height })
    const uuid = (globalThis.crypto?.randomUUID?.() ?? pdfjsLib.getUuid()).toLowerCase()
    if (!UUID.test(uuid)) return null
    store.signatures[uuid] = { uuid, description, signatureData, timestamp: Date.now() }
    if (!write()) { delete store.signatures[uuid]; return null }
    return uuid
  }

  /** Onto the page, in the middle of the one in view, and selected: a finger can move and size it at once. */
  function place(data, description, uuid) {
    const { ui, editor } = now
    // where it lands is worked out now, from the part of the page in view (as pdf.js does when it makes the box: but
    // the first box of a document is made before its layer has a size, and stood in the page's top corner)
    try {
      const r = editor.parent.div.getBoundingClientRect()
      if (r.width > 0 && r.height > 0) {
        const cx = (Math.max(0, r.x) + Math.min(innerWidth, r.x + r.width)) / 2 - r.x, cy = (Math.max(0, r.y) + Math.min(innerHeight, r.y + r.height)) / 2 - r.y
        const turned = editor.parent.viewport.rotation % 180 !== 0
        editor.x = turned ? cy / r.height : cx / r.width
        editor.y = turned ? cx / r.width : cy / r.height
      }
    } catch (e) { /* where pdf.js put the box, then */ }
    editor.addSignature(data, HEIGHT_IN_PAGE, description, uuid)
    close(true)
    try { ui.setSelected(editor) } catch (e) { /* pdf.js selects on the first touch then */ }
  }

  let adding = false
  async function add() {
    if (!now || adding) return
    adding = true
    try {
      let data = null
      try { data = current() } catch (e) { data = null }
      if (!data) { say(tab === 'draw' ? 'Draw your signature first.' : tab === 'type' ? 'Type your name first.' : 'Choose a picture first.'); return }
      const description = tab === 'type' ? dom.words.value.trim().slice(0, 200) : ''
      let uuid = null
      if (dom.keep.checked) {
        try { uuid = await keep(data, description) } catch (e) { uuid = null }
        // never silent: it goes on the page all the same, and the person is told it was not kept
        if (!uuid) post('sigSaid', { text: 'The signature is on the page, but it couldn’t be kept for next time.' })
      }
      if (!now) return
      place(data, description, uuid)
    } finally { adding = false }
  }

  async function open(ui, editor) {
    // (asked for late, on a slow phone, after Sign was already put down again: no dialog comes up over a page that
    // is being read, and the empty box made for it goes)
    if (wanted && !wanted()) { try { if (editor._drawId === null) editor.remove() } catch (e) { /* already gone */ } return }
    dom ||= build()
    if (now) close(false)
    now = { ui, editor }
    try { ui.removeEditListeners() } catch (e) { /* pdf.js's keys while the dialog is up */ }
    strokes = []; extracted = { type: null, picture: null }; lastGone = null
    dom.words.value = ''; dom.keep.checked = true; dom.undo.hidden = true
    picture(dom.typeView, null); picture(dom.pictureView, null)
    dom.root.hidden = false
    post('signing', { on: true })
    drawKept()
    show('draw')
    await load()
    if (now?.editor === editor) { drawKept(); drawPad() }
  }

  /** The dialog put away. Not placed: the empty box pdf.js made for it goes too, and the tool is put down. */
  function close(placed) {
    const was = now; now = null
    if (!was) return
    clearTimeout(typeTimer)
    dom.root.hidden = true
    if (document.activeElement && dom.root.contains(document.activeElement)) document.activeElement.blur?.()
    try { was.ui.addEditListeners() } catch (e) { /* the document went away */ }
    if (!placed) {
      try { if (was.editor._drawId === null) was.editor.remove() } catch (e) { /* already gone */ }
      putDown?.()
    }
    post('signing', { on: false, placed: !!placed })
  }

  return {
    /** What pdf.js's editor asks of a signature manager. */
    manager: {
      async loadSignatures() { if (!loaded) await load() },
      getSignature({ uiManager, editor }) { open(uiManager, editor) },
      // (a kept signature's words are not edited from the page: nothing is added to pdf.js's own little toolbar)
      async renderEditButton() { return null },
      destroy() { close(false) },
    },
    stored,
    cancel() { close(false) },
    get open() { return !!now },
  }
}
