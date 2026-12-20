// Comments on a phone, with the REAL engine: the phone's built page in the desktop program, told it is a small touch screen
// (layer_comments.py). The place to touch is asked of the page.   tests/phone/comments.sh (all three kinds)
import { ev, sleep, send, key, shot, events } from '../live/cdp.mjs';
const out = process.env.OUT;
let bad = 0; const say = (ok, t) => { console.log((ok ? 'ok    ' : 'WRONG ') + t); if (!ok) bad++; };
await key('Escape', 'Escape', 27); await sleep(500); await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`);
await send('Runtime.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 412, height: 915, deviceScaleFactor: 2, mobile: true, screenWidth: 412, screenHeight: 915 });
await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 }); await sleep(5000);
const L = `app.sectionContainer.getSectionWithName(app.CSections.CommentList.name).sectionProperties.commentList`;
const kind = await ev('app.map._docLayer._docType');
say(await ev('window.mode.isSmallScreenDevice()'), kind + ': the page takes itself for a phone');
say(await ev(L + '.length') > 0, 'the comments came: ' + await ev(L + '.length'));
// where the first comment's place stands on the screen
const place = async () => JSON.parse(await ev(`(() => { const c = ${L}[0], r = document.getElementById('document-canvas').getBoundingClientRect(), d = app.dpiScale;
  let s = c; if (app.map._docLayer._docType === 'presentation') s = app.sectionContainer.getSectionWithName('comment-marker-' + c.sectionProperties.data.id) || c;
  const t = c.sectionProperties.commentMarkerSubSection || s; const m = app.map._docLayer._docType === 'presentation'; const w = m ? 28 * d : t.size[0], h = m ? 28 * d : t.size[1]; // a marker is 28 px
  return JSON.stringify([r.left + (t.myTopLeft[0] + w / 2) / d, r.top + (t.myTopLeft[1] + h / 2) / d]); })()`));
const tap = async (dx = 0, dy = 0) => { let [x, y] = await place(); x += dx; y += dy; await ev(`window.__clicks = 0; (() => { const l = app.map._docLayer; if (!l.__spied) { l.__spied = 1; const o = l._postMouseEvent; l._postMouseEvent = function (t) { if (t === 'buttondown') window.__clicks++; return o.apply(this, arguments); }; } })()`);
  await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y }] }); await sleep(60); await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); await sleep(1800); return [Math.round(x), Math.round(y)]; };
const list = () => ev(`(() => { const w = document.querySelector('#mobile-wizard'); return w && getComputedStyle(w).display !== 'none' && window.commentWizard ? document.querySelector('#mobile-wizard-content').innerText.replace(/\\n+/g, ' | ') : ''; })()`);
const shut = async () => { await ev(`window.commentWizard && app.dispatcher.dispatch('comment_wizard')`); await sleep(900); };
let at = await tap(), seen = await list();
if (out) await shot(`${out}/${kind}-looking.png`);
say(/Made-up comment 1/.test(seen), `looking: a touch on its place (${at}) opens it: ${seen || 'nothing'}`);
say(!/Made-up comment 2/.test(seen), '… and it alone, not the whole list');
if (await ev(L + '.length') > 1 && kind !== 'presentation') {
  await ev(`document.querySelector('.eu-all-comments')?.click()`); await sleep(1500);
  say(/Made-up comment 1[^]*Made-up comment 2/.test(await list()), '… the others are one touch away: ' + await list());
  // the second one, touched in the list, is gone to: its place is in what is shown, above the sheet
  const r = JSON.parse(await ev(`(() => { const b = [...document.querySelectorAll('#mobile-wizard .cool-annotation')].find(n => /Made-up comment 2/.test(n.innerText)).getBoundingClientRect(); return JSON.stringify([b.left + 60, b.top + b.height / 2]); })()`));
  const before = await ev('app.activeDocument.activeLayout.viewedRectangle.pY1');
  await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: r[0], y: r[1] }] }); await sleep(60); await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); await sleep(2500);
  const gone = JSON.parse(await ev(`(() => { const c = ${L}[1], v = app.activeDocument.activeLayout.viewedRectangle, y = c.sectionProperties.data.anchorPos[1] * app.twipsToPixels; return JSON.stringify([v.pY1, y, v.pY2, !!c.sectionProperties.isHighlighted]); })()`));
  say(gone[1] >= gone[0] && gone[1] <= gone[2] && gone[3], `the list: a touch on the second goes to its place (from ${before} to ${gone})`);
  if (out) await shot(`${out}/${kind}-list.png`);
  // the sheet is pulled up by its bar
  const high = () => ev(`document.querySelector('#mobile-wizard').getBoundingClientRect().height`), h0 = await high();
  const bar = JSON.parse(await ev(`(() => { const b = document.querySelector('#mobile-wizard-titlebar').getBoundingClientRect(); return JSON.stringify([b.left + b.width / 2, b.top + 12]); })()`));
  const pull = async dy => { await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: bar[0], y: bar[1] }] });
    for (let i = 1; i <= 10; i++) { await send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: bar[0], y: bar[1] + dy * i / 10 }] }); await sleep(30); }
    await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); await sleep(900); };
  await pull(-200); const h1 = await high(); say(h1 > h0 + 120, `the sheet is pulled up: ${h0} → ${h1}`);
  if (out) await shot(`${out}/${kind}-pulled.png`);
  bar[1] -= h1 - h0; await pull(h1 - 20); say(!(await list()), '… and pulled to the foot it closes');
  await ev('window.euSheetHeight = 0');
  if (kind === 'text') { await ev(`app.sectionContainer.getSectionWithName(app.CSections.CommentList.name).highlightComment(${L}[0])`); await sleep(1200); }
}
say(await ev('window.__clicks') <= 1, `… and is one click to the engine, not two: ${await ev('window.__clicks')}`);
await shut();
if (kind === 'presentation') for (const [dx, dy] of [[-9, -9], [9, -9], [-9, 7], [9, 7]]) { // its corners too
  await tap(dx, dy); say(/Made-up comment 1/.test(await list()), `looking: … also ${dx}, ${dy} from its middle`); await shut();
}
await ev(`app.dispatcher.dispatch('comment_wizard')`); await sleep(1200);
say(/Made-up comment 1/.test(await list()), 'looking: the button in the bar opens the list');
await shut();
await ev(`document.querySelector('#mobile-edit-button')?.click()`); await sleep(3000);
at = await tap(); seen = await list();
if (kind === 'presentation') {
  say(/Made-up comment 1/.test(seen), `editing: a touch on the marker (${at}) opens it: ${seen || 'nothing'}`);
  const part = await ev('app.map.getCurrentPartNumber()');
  say(!(await ev(`${L}.some(c => c.sectionProperties.partIndex !== ${part} && (c.sectionProperties.commentMarkerSubSection || c).showSection !== false && c.isContainerVisible())`)), 'editing one slide: no marker of another slide stands there');
} else {
  say(!seen, 'editing: the touch is the text\'s, no comment covers it');
  say(await ev('window.__clicks') <= 1, `… and is one click to the engine, not two: ${await ev('window.__clicks')}`);
  await ev(`app.dispatcher.dispatch('comment_wizard')`); await sleep(1500);
  say(/Made-up comment 1/.test(await list()), 'editing: the button in the bar then opens the comment there: ' + await list());
}
if (out) await shot(`${out}/${kind}-editing.png`);
for (const e of events) if (e.method === 'Runtime.exceptionThrown') say(false, 'script error: ' + String(e.params.exceptionDetails.exception?.description || e.params.exceptionDetails.text).slice(0, 300));
console.log(bad ? `${bad} WRONG` : 'all ok'); process.exit(bad ? 1 : 0);
