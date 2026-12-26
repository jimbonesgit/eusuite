// What a person does with a signature in euview's PDF page, done by script (pdf_sign_test.py serves this beside the page).
// Every step is pressed or drawn on the page's own elements, or asked through window.euHost as euview's bar asks.
import * as pdfjsLib from '/assets/engines/pdfjs/build/pdf.min.mjs'

const q = new URLSearchParams(location.search)
const stop = q.get('stop')
const lines = []
let failed = false
const ok = (cond, what) => { lines.push((cond ? 'ok   ' : 'FAIL ') + what); if (!cond) failed = true }
const sleep = ms => new Promise(r => setTimeout(r, ms))
async function until(what, test, ms = 15000) {
  const end = Date.now() + ms
  for (;;) {
    let v = null
    try { v = await test() } catch (e) { v = null }
    if (v) return v
    if (Date.now() > end) throw new Error('waited in vain for: ' + what)
    await sleep(40)
  }
}
const msgs = type => window.__msgs.filter(m => m[0] === type).map(m => m[1])
const last = type => msgs(type).at(-1)
const $ = s => document.querySelector(s)
const $$ = s => [...document.querySelectorAll(s)]
const dialog = () => { const d = $('#sign'); return d && !d.hidden ? d : null }
const editors = () => $$('.signatureEditor').filter(e => !e.hidden)
const store = () => JSON.parse(window.__store || '{"signatures":{},"gone":{}}')
const kept = () => Object.keys(store().signatures || {}).length

function pointer(target, type, x, y, id = 7) {
  target.dispatchEvent(new PointerEvent(type, { bubbles: true, cancelable: true, composed: true, clientX: x, clientY: y, screenX: x, screenY: y, pointerId: id,
    pointerType: 'touch', isPrimary: true, button: 0, buttons: type === 'pointerup' ? 0 : 1 }))
}
/** A stroke on the pad, through points given as parts of its width and height. */
function stroke(points) {
  const pad = $('.sign-pad'), r = pad.getBoundingClientRect()
  const at = ([fx, fy]) => [r.left + fx * r.width, r.top + fy * r.height]
  pointer(pad, 'pointerdown', ...at(points[0]))
  for (const p of points.slice(1)) pointer(pad, 'pointermove', ...at(p))
  pointer(pad, 'pointerup', ...at(points.at(-1)))
}
const wave = (y, n = 24) => Array.from({ length: n }, (_, i) => [0.1 + 0.8 * i / (n - 1), y + 0.18 * Math.sin(i / 2)])

/** euview's bar: Sign picked (PdfEngine.kt pickTool("sign")). */
async function pickSign() {
  if (last('tools')?.tool === 'sign') { window.euHost.tool('none'); await until('the tool put down', () => last('tools')?.tool === 'none') }
  window.euHost.tool('sign')
  await until('the Sign tool in hand', () => last('tools')?.tool === 'sign')
  window.euHost.addSignature()
  await until('the dialog', dialog)
  await until('the kept signatures asked for and answered', () => msgs('sigLoad').length > 0)
  await sleep(80)
}
async function press(sel, what) {
  const b = typeof sel === 'string' ? $(sel) : sel
  if (!b || b.disabled) throw new Error('cannot press: ' + what)
  b.click()
  await sleep(30)
}
/** Android's Back while the dialog is up (PdfEngine.kt: euHost.signCancel()). */
async function back() {
  window.euHost.signCancel()
  await until('the dialog away and the tool put down', () => !dialog() && last('tools').tool === 'none')
}
const addButton = () => $$('.sign-card button').find(b => b.textContent === 'Add to the page')

async function saved(tag) {
  const before = msgs('saveEnd').length
  window.euHost.save(tag)
  await until('the PDF handed over', () => msgs('saveEnd').length > before || msgs('saveFailed').length > 0, 30000)
  if (msgs('saveFailed').length) throw new Error('save failed: ' + last('saveFailed').message)
  const start = window.__msgs.map(m => m[0]).lastIndexOf('saveStart')
  const parts = window.__msgs.slice(start).filter(m => m[0] === 'saveChunk').map(m => Uint8Array.from(atob(m[1].data), c => c.charCodeAt(0)))
  const bytes = new Uint8Array(parts.reduce((n, p) => n + p.length, 0))
  let at = 0
  for (const p of parts) { bytes.set(p, at); at += p.length }
  return bytes
}
async function annotationsOf(bytes) {
  const doc = await pdfjsLib.getDocument({ data: bytes.slice(), isEvalSupported: false }).promise
  const out = []
  for (let n = 1; n <= doc.numPages; n++) for (const a of await (await doc.getPage(n)).getAnnotations()) out.push({ page: n, subtype: a.subtype, rect: a.rect })
  await doc.loadingTask.destroy()
  return out
}

async function run() {
  await until('the PDF loaded', () => last('loaded'))
  ok(last('loaded').pages === 2, 'the made-up PDF opened: 2 pages')
  await until('the first page drawn', () => $('.page[data-page-number="1"] canvas'))
  const original = new Uint8Array(await (await fetch(q.get('doc'))).arrayBuffer())

  // ── 1. Sign: the dialog, a drawing, added and kept ──
  await pickSign()
  ok(msgs('signing').at(-1)?.on === true, 'euview is told the dialog is up (so Back can put it away)')
  ok($('.sign-kept').hidden && $('.sign-card h3').hidden, 'no kept signatures yet: no empty list is shown')
  ok(addButton().disabled, 'nothing drawn: Add is inert')
  ok(getComputedStyle($('.sign-card')).backgroundColor === 'rgb(20, 17, 14)', 'the dialog stands on the family\'s dark ground')
  if (stop === 'dialog') { stroke(wave(0.5)); return 'stopped: dialog' }
  stroke(wave(0.45)); stroke([[0.3, 0.75], [0.5, 0.7], [0.7, 0.78]]); stroke([[0.85, 0.3]])
  ok(!addButton().disabled && $('.sign-pad path').getAttribute('d').length > 100, 'three strokes drawn on the pad (the last a dot)')
  await press($$('.sign-card button').find(b => b.textContent === 'Clear'), 'Clear')
  ok(addButton().disabled, 'Clear empties the pad')
  stroke(wave(0.5)); stroke([[0.2, 0.8], [0.8, 0.8]])
  ok($('#sign-keep').checked, 'keeping is ticked to begin with, in sight, and can be unticked')
  await press(addButton(), 'Add')
  await until('the signature on the page', () => !dialog() && editors().length === 1)
  ok(true, 'drawn and added: the dialog is away and the signature stands on page 1')
  ok(editors()[0].closest('.page')?.dataset.pageNumber === '1', 'it stands on the page in view')
  {
    const e = editors()[0].getBoundingClientRect(), p = editors()[0].closest('.page').getBoundingClientRect()
    const seen = [(Math.max(0, p.left) + Math.min(innerWidth, p.right)) / 2, (Math.max(0, p.top) + Math.min(innerHeight, p.bottom)) / 2]
    ok(Math.abs(e.left + e.width / 2 - seen[0]) < 6 && Math.abs(e.top + e.height / 2 - seen[1]) < 6, 'in the middle of what is in view of it, the first one too (it stood in the top corner)')
  }
  ok(kept() === 1 && window.__writes === 1, 'kept: the file was written once and holds one signature')
  const first = Object.values(store().signatures)[0]
  ok(/^[0-9a-f-]{36}$/.test(first.uuid) && first.description === '' && first.signatureData.length > 20 && Math.abs(first.timestamp - Date.now()) < 60000,
    'the kept one has the shape the computer\'s readers share (uuid, description, signatureData, timestamp)')
  ok(store().v === 1 && typeof store().gone === 'object', 'the file is { v: 1, signatures, gone }')
  await until('the change said', () => last('modified')?.on === true)
  ok(true, 'euview is told there is something to save')
  ok(msgs('signing').at(-1)?.on === false && msgs('signing').at(-1)?.placed === true, 'euview is told the dialog went, with a signature placed')

  // ── 2. moved and sized, on the page ──
  await until('the placed signature selected', () => last('tools').selected === true)
  ok(true, 'placed, it is selected: a finger moves and sizes it at once')
  const ed = editors()[0]
  const r0 = ed.getBoundingClientRect()
  pointer(ed, 'pointerdown', r0.left + r0.width / 2, r0.top + r0.height / 2, 11)
  for (let i = 1; i <= 6; i++) pointer(window, 'pointermove', r0.left + r0.width / 2 + i * 8, r0.top + r0.height / 2 + i * 10, 11)
  pointer(window, 'pointerup', r0.left + r0.width / 2 + 48, r0.top + r0.height / 2 + 60, 11)
  await sleep(150)
  const r1 = ed.getBoundingClientRect()
  ok(Math.abs((r1.left - r0.left) - 48) < 12 && Math.abs((r1.top - r0.top) - 60) < 12, `dragged: it moved with the finger (by ${Math.round(r1.left - r0.left)}, ${Math.round(r1.top - r0.top)} px)`)
  const handle = ed.querySelector('.resizer.bottomRight')
  ok(!!handle, 'it shows its handles to size it by')
  if (handle) {
    const h = handle.getBoundingClientRect(), hx = h.left + h.width / 2, hy = h.top + h.height / 2
    pointer(handle, 'pointerdown', hx, hy, 12)
    for (let i = 1; i <= 5; i++) pointer(window, 'pointermove', hx + i * 8, hy + i * 4, 12)
    pointer(window, 'pointerup', hx + 40, hy + 20, 12)
    await sleep(150)
    const r2 = ed.getBoundingClientRect()
    ok(r2.width > r1.width + 15 && Math.abs(r2.width / r2.height - r1.width / r1.height) < 0.15, `pulled by a corner: larger, in proportion (${Math.round(r1.width)} → ${Math.round(r2.width)} px wide)`)
  }
  if (stop === 'placed') return 'stopped: placed'

  // ── 3. removed, and Undo ──
  window.euHost.remove()
  await until('the signature off the page', () => editors().length === 0)
  ok(true, 'Remove takes the selected signature off the page')
  await until('Undo offered', () => last('tools').undo === true)
  window.euHost.undo()
  await until('the signature back', () => editors().length === 1)
  ok(true, 'Undo brings it back')

  // ── 4. saved into the PDF: as a copy of the file with the signature appended ──
  let bytes = await saved('copy')
  ok(bytes.length > original.length && original.every((b, i) => bytes[i] === b), 'the saved PDF is the file as it was, byte for byte, with the signature appended after it')
  let ann = await annotationsOf(bytes)
  ok(ann.length === 1 && ann[0].page === 1, `the saved PDF holds the signature on page 1 as an annotation any reader draws (${ann.map(a => a.subtype).join(', ')})`)
  ok(last('tools').tool === 'none', 'saving puts the tool down')

  // ── 5. a kept one, used again ──
  await pickSign()
  ok(!$('.sign-kept').hidden && $$('.sign-keptrow').length === 1, 'the kept signature is offered first')
  await until('its little picture', () => $('.sign-thumb path')?.getAttribute('d')?.length > 20)
  ok(/^Kept \d{4}\/\d{2}\/\d{2}$/.test($('.sign-name small').textContent), 'with the day it was kept, written the family\'s way: ' + $('.sign-name small').textContent)
  if (stop === 'kept') return 'stopped: kept'
  await press('.sign-use', 'the kept signature')
  await until('the kept signature on the page', () => !dialog() && editors().length === 2)
  ok(window.__writes === 1 && kept() === 1, 'using a kept one writes nothing to the file')

  // ── 6. typed, not kept ──
  await pickSign()
  await press('.sign-tabs [data-tab="type"]', 'Type')
  ok(addButton().disabled, 'nothing typed: Add is inert')
  const words = $('.sign-words')
  words.value = 'Anna Example'; words.dispatchEvent(new Event('input', { bubbles: true }))
  await until('the typed name drawn', () => !addButton().disabled && $('.sign-pane[data-pane="type"] .sign-view path'))
  if (stop === 'type') return 'stopped: type'
  $('#sign-keep').click()
  ok(!$('#sign-keep').checked, 'keeping unticked')
  await press(addButton(), 'Add')
  await until('the typed signature on the page', () => !dialog() && editors().length === 3)
  ok(window.__writes === 1 && kept() === 1, 'typed and added without keeping: the file is not written')

  // ── 7. from a picture, through the system's picker (euview's /pick/ way) ──
  const c = document.createElement('canvas'); c.width = 400; c.height = 160
  const g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, 400, 160); g.strokeStyle = '#111'; g.lineWidth = 6; g.lineCap = 'round'
  g.beginPath(); g.moveTo(30, 100); g.bezierCurveTo(90, 10, 150, 150, 210, 70); g.bezierCurveTo(260, 20, 300, 140, 370, 60); g.stroke()
  const png = await new Promise(r => c.toBlob(r, 'image/png'))
  await pickSign()
  await press('.sign-tabs [data-tab="picture"]', 'Picture')
  window.__pick = null
  let asks = msgs('pickImage').length
  await press($$('.sign-card button').find(b => b.textContent === 'Choose a picture…'), 'Choose a picture')
  await until('the picker asked for', () => msgs('pickImage').length === asks + 1)
  await sleep(100)
  ok(addButton().disabled && dialog(), 'the picker cancelled: nothing changes')
  window.__pick = URL.createObjectURL(png)
  await press($$('.sign-card button').find(b => b.textContent === 'Choose a picture…'), 'Choose a picture')
  await until('the picture\'s lines found', () => !addButton().disabled && $('.sign-pane[data-pane="picture"] .sign-view path'), 20000)
  ok(true, 'a picked picture is turned into its lines and shown')
  await press(addButton(), 'Add')
  await until('the picture signature on the page', () => !dialog() && editors().length === 4)
  ok(kept() === 2 && window.__writes === 2, 'kept too: the file holds two')

  // a picture with nothing in it is said, not added
  const blank = document.createElement('canvas'); blank.width = 200; blank.height = 80
  blank.getContext('2d').fillStyle = '#fff'; blank.getContext('2d').fillRect(0, 0, 200, 80)
  window.__pick = URL.createObjectURL(await new Promise(r => blank.toBlob(r, 'image/png')))
  await pickSign()
  await press('.sign-tabs [data-tab="picture"]', 'Picture')
  await press($$('.sign-card button').find(b => b.textContent === 'Choose a picture…'), 'Choose a picture')
  await until('the empty picture said', () => !$('.sign-said').hidden)
  ok(addButton().disabled && /No lines were found/.test($('.sign-said').textContent), 'an empty picture: said in words, Add stays inert')

  // ── 8. a kept one removed, with its Undo; then Cancel ──
  ok($$('.sign-keptrow').length === 2, 'both kept signatures are listed')
  const goneId = $('.sign-keptrow').dataset.uuid
  await press($('.sign-keptrow button.plain'), 'Remove')
  ok(kept() === 1 && !store().signatures[goneId] && Number.isFinite(store().gone[goneId]) && $$('.sign-keptrow').length === 1, 'Remove takes it out of the file at once (and notes it as gone)')
  ok(!$('.sign-undo').hidden, 'and offers Undo')
  await press('.sign-undo button', 'Undo')
  ok(kept() === 2 && store().gone[goneId] === undefined && $$('.sign-keptrow').length === 2 && $('.sign-undo').hidden, 'Undo puts it back in the file')
  await press($('.sign-keptrow button.plain'), 'Remove')
  ok(kept() === 1, 'removed again')
  const toolsBefore = msgs('tools').length
  await press($$('.sign-card button').find(b => b.textContent === 'Cancel'), 'Cancel')
  await until('the dialog away', () => !dialog())
  await until('the tool put down', () => msgs('tools').length > toolsBefore && last('tools').tool === 'none')
  ok(editors().length === 4 && $$('.signatureEditor').length === 4, 'Cancel: no empty box is left on the page, and the tool is put down')

  // ── 9. Back (euview's signCancel), and a file that is not ours ──
  await pickSign()
  await back()
  ok(editors().length === 4, 'Back puts the dialog away the same way')
  // Sign pressed and put down again before the dialog came (a slow phone, seen on an emulator): no dialog comes late
  window.euHost.tool('sign'); window.euHost.addSignature(); window.euHost.tool('none')
  await sleep(2200)
  ok(!dialog() && $$('.signatureEditor').length === 4 && last('tools').tool === 'none', 'Sign put down before its dialog came: no dialog comes late, no empty box is left')
  window.euHost.tool('sign'); await until('the Sign tool in hand', () => last('tools')?.tool === 'sign')
  window.euHost.addSignature(); await sleep(0); window.euHost.tool('none')
  await sleep(1800)
  ok(!dialog() && $$('.signatureEditor').length === 4 && last('tools').tool === 'none', 'and put down just as its dialog was asked for: the same')
  // another tool picked while the dialog is up: the dialog goes, that tool is in hand
  await pickSign()
  window.euHost.tool('highlight')
  await until('the dialog away for the other tool', () => !dialog() && last('tools').tool === 'highlight')
  ok($$('.signatureEditor').length === 4 && last('signing').on === false, 'another tool picked with the dialog up: the dialog goes, nothing is left of it')
  window.euHost.tool('none'); await until('the tool put down', () => last('tools').tool === 'none')
  // a quick stroke: few places on the way, the last far short of where the finger left
  await pickSign()
  { const pad = $('.sign-pad'), r = pad.getBoundingClientRect(), at = (fx, fy) => [r.left + fx * r.width, r.top + fy * r.height]
    pointer(pad, 'pointerdown', ...at(0.1, 0.5)); pointer(pad, 'pointermove', ...at(0.3, 0.4)); pointer(pad, 'pointermove', ...at(0.4, 0.5)); pointer(pad, 'pointerup', ...at(0.9, 0.5))
    await sleep(50)
    const d = $('.sign-pad path')?.getAttribute('d') || '', xs = [...d.matchAll(/(-?[\d.]+)[ ,](-?[\d.]+)/g)].map(m => +m[1])
    ok(xs.length > 0 && Math.max(...xs) >= 0.85 * r.width, 'a quick stroke ends where the finger left the pad (' + Math.round(Math.max(0, ...xs)) + ' of ' + Math.round(r.width) + ')') }
  await back()
  const keepStore = window.__store
  window.__store = '{"v":1,"signatures":{"x":{"uuid":"x"},"<img src=x onerror=alert(1)>":{"uuid":"<img src=x onerror=alert(1)>","description":"d","signatureData":"AAAA","timestamp":1}},'
  await pickSign()
  ok($$('.sign-keptrow').length === 0 && $('.sign-kept').hidden, 'a damaged file: read as empty, nothing shown, nothing run')
  await back()
  window.__store = JSON.stringify({ v: 1, signatures: { 'aaaaaaaa-0000-4000-8000-000000000001': { uuid: 'aaaaaaaa-0000-4000-8000-000000000001', description: '<b>Bold</b> & co', signatureData: 'not packed', timestamp: 1798000000000 } }, gone: {} })
  await pickSign()
  ok($$('.sign-keptrow').length === 1 && $('.sign-name b').textContent === '<b>Bold</b> & co' && !$('.sign-name b b'), 'a kept one\'s words are shown as words, never as a page\'s code')
  await press('.sign-use', 'the unreadable kept signature')
  await until('said', () => !$('.sign-said').hidden)
  ok(dialog() && /can’t be read/.test($('.sign-said').textContent), 'one whose drawing can\'t be read: said, the dialog stays')
  await back()
  window.__store = keepStore

  // ── 10. all of it saved ──
  bytes = await saved('file')
  ann = await annotationsOf(bytes)
  ok(ann.length === 4 && ann.every(a => a.page === 1), `saved with four signatures: four annotations on page 1 (${ann.map(a => a.subtype).join(', ')})`)
  ok(original.every((b, i) => bytes[i] === b), 'again the file as it was, with the signatures after it')

  ok(msgs('error').length === 0, 'the page reported no error' + (msgs('error').length ? ': ' + JSON.stringify(msgs('error')) : ''))
  ok(msgs('sigSaid').length === 0, 'nothing failed to be kept')
  return failed ? 'FAILED' : 'PASS'
}

let end
try { end = await run() } catch (e) { lines.push('FAIL ' + (e?.message || e)); end = 'FAILED' }
if (failed && end === 'PASS') end = 'FAILED'
lines.push(end)
await fetch('/tests/result', { method: 'POST', body: lines.join('\n') })
