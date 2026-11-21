// euview's book host: foliate-js's <foliate-view> (EPUB, MOBI/AZW3, FB2/FBZ, CBZ), driven by
// euview (BookEngine.kt).
//  in:  window.euHost.{prev, next, goTo, goToFraction, search, result, searchClose, styles}
//  out: post('ready'|'loaded'|'toc'|'relocate'|'results'|'link'|'error', …)
import { post, params, setColours } from './bridge.mjs'
import '../engines/foliate/view.js'

setColours(params.get('ground'), params.get('ink'), params.get('accent'))
let style = { ground: params.get('ground') || '#14110E', ink: params.get('ink') || '#E4DACD',
  accent: params.get('accent') || '#D4860A', scale: parseFloat(params.get('scale') || '1') }

// the book in the family's colours and euview's text size; its own layout otherwise kept
const css = s => `
  html { color-scheme: ${isDark(s.ground) ? 'dark' : 'light'}; }
  html, body { color: ${s.ink} !important; background: ${s.ground} !important; }
  body { font-size: ${Math.round(100 * s.scale)}% !important; }
  a:link, a:visited { color: ${s.accent}; }
  p, li, blockquote, dd { line-height: 1.45; -webkit-hyphens: auto; hyphens: auto; }
  pre { white-space: pre-wrap !important; }
  img, svg, video { max-width: 100%; }
`
function isDark(hex) {
  const n = parseInt((hex || '#000').slice(1), 16)
  return ((n >> 16 & 255) + (n >> 8 & 255) + (n & 255)) / 3 < 128
}

const view = document.createElement('foliate-view')
document.body.append(view)
let results = []      // the cfis of the last search, in reading order
let searching = 0     // bumps to stop a search when a new one starts

view.addEventListener('relocate', ({ detail }) => {
  post('relocate', { cfi: detail.cfi || '', fraction: detail.fraction ?? 0,
    label: detail.tocItem?.label || '', page: detail.pageItem?.label || '',
    loc: detail.location?.current ?? null, locs: detail.location?.total ?? null })
})
view.addEventListener('external-link', e => { e.preventDefault(); post('link', { url: e.detail.href_ ?? e.detail.href ?? '' }) })

window.euHost = {
  prev() { view.goLeft() },
  next() { view.goRight() },
  goTo(target) { view.goTo(target).catch(() => {}) },
  goToFraction(f) { view.goToFraction(f).catch(() => {}) },
  styles(ground, ink, accent, scale) {
    style = { ground, ink, accent, scale }
    setColours(ground, ink, accent)
    view.renderer?.setStyles?.(css(style))
  },
  async search(query) {
    const mine = ++searching
    results = []
    view.clearSearch()
    if (!query) { post('results', { total: 0, done: true }); return }
    for await (const r of view.search({ query, matchCase: false, matchDiacritics: false, matchWholeWords: false, drawOptions: { color: style.accent } })) {
      if (mine !== searching) return
      if (r === 'done') break
      if (r.subitems) for (const s of r.subitems) results.push(s.cfi)
      else if (r.cfi) results.push(r.cfi)
      if (r.subitems || r.cfi) post('results', { total: results.length, done: false })
    }
    if (mine === searching) post('results', { total: results.length, done: true })
  },
  result(i) { const cfi = results[i]; if (cfi) view.goTo(cfi).catch(() => {}) },
  searchClose() { ++searching; results = []; view.clearSearch() },
}
post('ready')

try {
  const res = await fetch(params.get('doc'))
  // euview answers 404 when it can no longer read the file (its grant taken back, or moved): say that, not "unsupported"
  if (!res.ok) throw Object.assign(new Error('unreadable'), { name: 'Unreadable' })
  const blob = await res.blob()
  if (blob.size === 0) throw Object.assign(new Error('empty'), { name: 'Empty' })
  // the name matters: foliate-js tells a CBZ or FBZ from an EPUB by it
  const file = new File([blob], params.get('name') || 'book', { type: params.get('type') || '' })
  await view.open(file)
  const r = view.renderer
  r.setAttribute('flow', params.get('flow') || 'paginated')
  r.setAttribute('margin', '40px')
  r.setAttribute('gap', '6%')
  r.setAttribute('max-inline-size', '720px')
  r.setStyles?.(css(style))
  const flat = []
  const walk = (items, depth) => { for (const it of items ?? []) { flat.push({ label: (it.label || '').trim(), href: it.href || '', depth }); walk(it.subitems, depth + 1) } }
  walk(view.book.toc, 0)
  const meta = view.book.metadata || {}
  const title = typeof meta.title === 'string' ? meta.title : Object.values(meta.title || {})[0] || ''
  post('loaded', { title, dir: view.book.dir || 'ltr', sections: view.book.sections?.length ?? 0 })
  post('toc', { items: flat })
  await view.init({ lastLocation: params.get('cfi') || null, showTextStart: !params.get('cfi') })
} catch (e) {
  post('error', { message: String(e?.message || e), kind: e?.name || '' })
}
