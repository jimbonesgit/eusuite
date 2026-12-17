// The pinch on a phone (android/apply.py 5i), in the page itself (mock.mjs), two fingers through
// Chrome's own touch input.   node pinch.mjs DIST [--upstream]
// Per gesture: did the page follow the fingers while they moved (the scale it was drawn at), did the
// zoom settle the right way, and how far the place that was between the fingers ended from them
// (twips; 1440 = an inch of paper). --upstream only reports (the page of a build without 5i: nothing
// follows, a 3 % wobble jumps a level, the place lands inches away). Exit 1 when a check fails.
import { open, sleep } from './mock.mjs';
const dist = process.argv[2], upstream = process.argv.includes('--upstream');
const c = await open(dist, {});
// the document's place (twips) under a point of the screen, with the zoom and the frame's state
const under = (x, y) => c.ev(`(() => { const r = document.getElementById('document-canvas').getBoundingClientRect(), d = window.devicePixelRatio,
  l = app.activeDocument.activeLayout, v = l._viewedRectangle, o = l._documentAnchorPosition, k = app.twipsToPixels;
  return { x: Math.round(((${x} - r.left) * d - o[0]) / k + v.x1), y: Math.round(((${y} - r.top) * d - o[1]) / k + v.y1), zoom: app.map.getZoom(),
    left: v.x1 <= 2 || v.x2 >= app.activeDocument.fileSize.x - 2, top: v.y1 <= 2, // at an edge of the page
     frame: app.sectionContainer.isInZoomAnimation(), scale: app.twipsToPixels, layout: l.type }; })()`);
const fingers = (cx, cy, d) => [{ x: cx - d / 2, y: cy, id: 0 }, { x: cx + d / 2, y: cy, id: 1 }];
const pinch = async (cx, cy, from, to, end = 'touchEnd') => {
  await c.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [fingers(cx, cy, from)[0]] });
  await c.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: fingers(cx, cy, from) });
  const seen = [];
  for (let i = 0; i <= 12; i++) {
    await c.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: fingers(cx, cy, from + (to - from) * i / 12) });
    await sleep(40);
    if (i === 6 || i === 12) seen.push(await under(cx, cy));
  }
  await c.send('Input.dispatchTouchEvent', { type: end, touchPoints: [] });
  await sleep(700);
  return seen;
};
let bad = 0;
const check = async (name, cx, cy, from, to, dir, opts = {}) => {
  const a = await under(cx, cy), seen = await pinch(cx, cy, from, to), b = await under(cx, cy);
  const followed = seen.every(s => s.frame && Math.abs(s.scale / a.scale - 1) > 0.005);
  // at the document's own edge (or narrower than the screen: centred) a place cannot stay: not judged in that direction
  const whileMoving = Math.max(0, ...seen.map(s => Math.max(s.left ? 0 : Math.abs(s.x - a.x), s.top ? 0 : Math.abs(s.y - a.y))));
  const after = [Math.abs(b.x - a.x), Math.abs(b.y - a.y)];
  // zoomed out, the page is centred across the screen again: only down the page is judged then
  const kept = (dir < 0 || opts.acrossFree ? 0 : after[0]) < 60 && (b.top ? 0 : after[1]) < 60;
  const ok = upstream || (Math.sign(b.zoom - a.zoom) === dir && !b.frame && followed && whileMoving < 150 && kept);
  if (!ok) bad++;
  console.log((upstream ? 'seen ' : ok ? 'ok   ' : 'FAIL ') + name + `  zoom ${a.zoom} → ${b.zoom}, fingers ×${(to / from).toFixed(2)}, page followed: ${followed}` +
    ` (drawn ×${seen.map(s => (s.scale / a.scale).toFixed(2)).join(', ×')}), place off by ${whileMoving} twips while moving, ${after.join(' across / ')} down after`);
};
await check('looking: fingers apart, lower half', 206, 600, 100, 190, 1);
await check('looking: fingers together, upper left', 120, 300, 220, 120, -1);
await check('looking: a small pinch (15 %)', 250, 500, 160, 184, 1);
await check('looking: a wobble (3 %) changes nothing', 250, 500, 160, 165, 0);
await c.tap('#mobile-edit-button');
await check('editing: fingers apart', 200, 450, 120, 200, 1);
await check('editing: fingers together', 200, 450, 200, 110, -1);
if (!upstream) {
  // a pinch the system takes away (a call, a gesture of its own): the next one starts clean
  await pinch(200, 450, 120, 200, 'touchCancel');
  const cut = await under(200, 450);
  if (cut.frame) { bad++; console.log('FAIL a pinch that was cut short leaves the page in its zoom frame'); }
  else console.log('ok   a pinch that was cut short is settled  zoom ' + cut.zoom);
  await check('after a pinch that was cut short: fingers apart', 200, 450, 120, 170, 1);
}
const errs = c.errors();
if (errs.length) { bad++; console.log('FAIL script errors: ' + errs.slice(0, 2).join(' | ')); }
c.close();
process.exit(bad ? 1 : 0);
