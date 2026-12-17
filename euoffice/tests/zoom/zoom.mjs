// The page stays on the screen while it zooms, scrolls and comes back (layer_zoom.py), in the real program with its engine.
//   python3 euoffice/tests/zoom/text.py /tmp/t.docx; euoffice/tests/zotero/run.sh euoffice/tests/zoom/zoom.mjs /tmp/t.docx
//   (a deck too: euoffice/tests/board/deck.py's). ZOOM_OUT=folder: pictures. ZOOM_REPORT=1: only says, for a build without the layer.
// Every frame drawn is looked at: how much of the view has something on it, grey bars, and where the place under the pointer stands.
import { ev, shot, sleep, send, key } from '../live/cdp.mjs';
const out = process.env.ZOOM_OUT, report = !!process.env.ZOOM_REPORT;
let bad = 0; const say = (ok, t) => { console.log((ok ? 'ok    ' : 'WRONG ') + t); if (!ok) bad++; };
await key('Escape', 'Escape', 27); await sleep(500); await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(800);
const kind = await ev('app.activeDocument.activeLayout.type');
console.log(kind, 'zoom', await ev('app.map.getZoom()'));
await ev(`(() => {
  const c = app.sectionContainer, draw = c.drawSections, small = document.createElement('canvas'); small.width = 200; small.height = 125;
  const g = small.getContext('2d', { willReadFrequently: true });
  window.__f = []; window.__at = null;
  c.drawSections = function () {
    const r = draw.apply(this, arguments);
    if (!window.__at) return r;
    const s = c.getDocumentAnchorSection(), canvas = document.getElementById('document-canvas');
    g.drawImage(canvas, s.myTopLeft[0], s.myTopLeft[1], s.size[0], s.size[1], 0, 0, 200, 125);
    const p = g.getImageData(0, 0, 200, 125).data; let bars = 0, lo = 255, ink = 0, page = 0;
    for (let i = 0; i < p.length; i += 4) { const m = Math.min(p[i], p[i+1], p[i+2]);
      if (p[i] > 190 && p[i+2] - p[i] > 9 && p[i+2] - p[i] < 24 && p[i+1] >= p[i] && p[i+2] >= p[i+1]) bars++; if (m > 60) page++; if (m > 60 && m < 235) ink++; }
    const l = app.activeDocument.activeLayout, v = l._viewedRectangle, o = l._documentAnchorPosition, k = app.twipsToPixels;
    const [x, y] = window.__at;
    window.__f.push({ t: performance.now(), bars, ink: ink / Math.max(1, page), scale: k, x: (x - o[0]) / k + v.x1, y: (y - o[1]) / k + v.y1 });
    return r;
  };
})()`);
const box = await ev(`(() => { const r = document.getElementById('document-canvas').getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; })()`);
const X = Math.round(box[0] + box[2] * 0.55), Y = Math.round(box[1] + box[3] * 0.6);
const watch = async (what, go, { still = true, settle = 2500 } = {}) => {
  await ev(`window.__f = []; window.__at = [(${X} - ${box[0]}) * app.dpiScale, (${Y} - ${box[1]}) * app.dpiScale]; app.sectionContainer.requestReDraw()`);
  await sleep(200); await go(); await sleep(settle);
  const f = await ev('JSON.stringify(window.__f)').then(JSON.parse); await ev('window.__at = null');
  const a = f[0], z = f[f.length - 1], least = Math.min(a.ink, z.ink), low = f.filter(v => v.ink < least * 0.5).length, bars = f.filter(v => v.bars > a.bars + 60 && v.bars > z.bars + 60).length;
  const off = k => Math.max(...f.map(v => Math.abs(v[k] - a[k]) * v.scale)), across = off('x'), drift = off('y'), jump = Math.max(0, ...f.slice(1).map((v, i) => Math.abs(Math.log(v.scale / f[i].scale))));
  const t = `${what}: ${f.length} frames, emptied in ${low}, grey bars in ${bars}, the place under the pointer moved ${drift.toFixed(0)} px down and ${across.toFixed(0)} across at most, largest step ×${Math.exp(jump).toFixed(2)}, ×${(z.scale / a.scale).toFixed(2)} in all`;
  if (process.env.ZOOM_FRAMES) console.log(f.map(v => `${(v.t - a.t).toFixed(0)}ms ×${(v.scale / a.scale).toFixed(3)} ${((v.x - a.x) * v.scale).toFixed(0)},${((v.y - a.y) * v.scale).toFixed(0)} ink ${v.ink.toFixed(3)}`).join('\n'));
  if (report) return console.log('seen  ' + t);
  say(!low && !bars && (!still || drift < 6) && jump < Math.log(1.16), t);
};
const wheel = async (n, d, mods = 2, gap = 60) => { for (let i = 0; i < n; i++) { await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: X, y: Y, deltaX: 0, deltaY: d, modifiers: mods }); await sleep(gap); } };
const deck = kind === 'ViewLayoutVector';
if (!deck) { await wheel(6, 400, 0); await sleep(2500); }
if (out) await shot(out + '/1.png');
await watch('one notch in', () => wheel(1, -120));
await watch('one notch out', () => wheel(1, 120));
await watch('four quick notches in', () => wheel(4, -120, 2, 110));
if (out) await shot(out + '/2.png');
await watch('four quick notches out', () => wheel(4, 120, 2, 110), { still: deck ? false : true });
await watch('from the status bar, in', () => ev(`app.dispatcher.dispatch('zoomin')`), { still: false });
await watch('from the status bar, out', () => ev(`app.dispatcher.dispatch('zoomout')`), { still: false });
await watch('looking away and back', async () => { await ev(`document.dispatchEvent(new Event('blur'))`); await sleep(900); await ev('app.sectionContainer.onResize()'); await ev('app.sectionContainer.requestReDraw()'); await sleep(200); await ev(`document.dispatchEvent(new Event('focus'))`); });
if (out) await shot(out + '/3.png');
console.log(bad ? `${bad} WRONG` : report ? 'seen' : 'all ok');
process.exit(bad ? 1 : 0);
