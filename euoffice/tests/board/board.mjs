// The area round the slide (docs/EUOFFICE_MOUSE.md §L): what lies off it is drawn, scrolled to, chosen, dragged and saved.
//   euoffice/tests/zotero/run.sh euoffice/tests/board/board.mjs <deck.py's deck>     pictures go to $BOARD_OUT
import { ev, shot, sleep, send, click, key, done } from '../live/cdp.mjs';
import { execFileSync } from 'child_process';
const out = process.env.BOARD_OUT || '/tmp', doc = process.env.EUZ_DOC;
let bad = 0; const say = (ok, t) => { console.log((ok ? 'ok   ' : 'WRONG ') + t); if (!ok) bad++; };
const where = (xIn, yIn) => ev(`(()=>{const l=app.activeDocument.activeLayout,v=l.viewedRectangle,c=document.getElementById('document-canvas').getBoundingClientRect(),a=l.documentAnchorPosition,d=app.dpiScale,k=app.twipsToPixels;
  return [c.left+(a[0]+${xIn}*1440*k-v.pX1)/d, c.top+(a[1]+${yIn}*1440*k-v.pY1)/d]})()`);
const colour = async (xIn, yIn) => { const [x, y] = await where(xIn, yIn);
  return ev(`(()=>{const e=document.getElementById('document-canvas'),c=e.getBoundingClientRect(),d=app.dpiScale;const p=e.getContext('2d').getImageData(Math.round((${x}-c.left)*d),Math.round((${y}-c.top)*d),1,1).data;return [p[0],p[1],p[2]].map(n=>n.toString(16).padStart(2,'0')).join('').toUpperCase()})()`); };
const near = (a, b) => [0, 2, 4].every(i => Math.abs(parseInt(a.slice(i, i + 2), 16) - parseInt(b.slice(i, i + 2), 16)) < 12);
const look = async (name, rgb, x, y) => { const c = await colour(x + 1, y + 0.75); say(near(c, rgb), `${name} is drawn: ${c}, wanted ${rgb}`); };
const drag = async (a, b) => { const [x, y] = await where(...a), [X, Y] = await where(...b);
  await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 });
  for (let i = 1; i <= 12; i++) { await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x + (X - x) * i / 12, y: y + (Y - y) * i / 12, button: 'left', buttons: 1 }); await sleep(30); }
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: X, y: Y, button: 'left', clickCount: 1 }); await sleep(1800); };
const middle = async (x, y) => { await ev(`app.activeDocument.activeLayout.showAtTheMiddle(Object.assign(app.activeDocument.fileSize.clone(),{x:${x}*1440,y:${y}*1440}))`); await sleep(2500); };

await key('Escape', 'Escape', 27); await sleep(600); await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(800);
console.log('layout', await ev('app.activeDocument.activeLayout.type'), 'zoom', await ev('app.map.getZoom()'));
await shot(out + '/1-opened.png');
await look('inside (the control)', '20B0B0', 8, 3);
await look('half off the slide', 'E0A020', -1.6, 0.5);
// the wheel still turns the slides (2026-12-01), from the slide's own edges
const wheel = async (d) => { await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: 800, y: 400, deltaX: 0, deltaY: d }); await sleep(1500); };
const part = () => ev('app.map._docLayer._selectedPart'), top = () => ev('Math.round(app.activeDocument.activeLayout.viewedRectangle.y1)');
const t0 = await top(); await wheel(120); say(await part() === 1 && await top() === t0, 'the wheel turns to the second slide, the view where it was'); await wheel(-120); say(await part() === 0, 'and back');
// smaller, so that the whole area shows
const ctrlWheel = async (n, d) => { for (let i = 0; i < n; i++) { await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: 800, y: 400, deltaX: 0, deltaY: d, modifiers: 2 }); await sleep(900); } };
await ctrlWheel(4, 120);
await middle(6.67, 3.75); await shot(out + '/2-small.png');
const all = [['left', 'E03030', -4, 3], ['above', '30B030', 5, -2.5], ['right', '3050E0', 15, 3], ['below', 'C030C0', 5, 8.5]];
for (const a of all) await look(...a);
// each one at a size to work at
await ctrlWheel(4, -120);
for (const [n, rgb, x, y] of all) { await middle(x + 1, y + 0.75); await look(n + ', scrolled to', rgb, x, y); }
await middle(-3, 3.75); await click(...await where(-3, 3.75)); await sleep(1500);
say(await ev('GraphicSelection.hasActiveSelection()'), 'a click chooses the one on the left'); await shot(out + '/3-chosen.png');
await drag([-3, 3.75], [-4, 1.75]);
await look('left, dragged further out and up', 'E03030', -5, 1);
say(!near(await colour(-2.2, 4.3), 'E03030'), 'and nothing of it stays where it was'); await shot(out + '/4-dragged.png');
// deleted: gone from the screen
await key('Delete', 'Delete', 46); await sleep(1500);
say(!near(await colour(-4, 1.75), 'E03030'), 'deleted, it is gone from the screen');
await key('z', 'KeyZ', 90, 2); await sleep(1500);
await look('undo: back', 'E03030', -5, 1);
await key('Escape', 'Escape', 27); await sleep(500);
// a box made off the slide by a double click, and typed in there
await middle(-3, 5.5); const [bx, by] = await where(-3, 6); await click(bx, by); await sleep(900); await click(bx, by, 1); await click(bx, by, 2); await sleep(2500);
for (const c of 'out here') await key(c, 'Key' + c.toUpperCase(), c.toUpperCase().charCodeAt(0), 0, c); await sleep(1500);
const caret = await ev('app.file.textCursor.visible ? app.file.textCursor.rectangle.x1/1440 : 99'); say(caret < 0, 'the caret stands off the slide, where the box is: ' + caret + ' in'); await shot(out + '/5-text.png');
await key('Escape', 'Escape', 27); await sleep(500); await key('Escape', 'Escape', 27); await sleep(500);
await key('s', 'KeyS', 83, 2); await sleep(5000);
const at = execFileSync(process.env.PY || 'python3', ['-c', `from pptx import Presentation as P;print(*[f"{s.left/914400:.1f},{s.top/914400:.1f}" for s in P("${doc}").slides[0].shapes if s.name=="left"])`]).toString().trim();
say(/^-5\.[0-9],1\.[0-9]$|^-4\.9,(0\.9|1\.0)$/.test(at), 'saved where it was put: ' + at);
console.log(bad ? bad + ' WRONG' : 'all ok'); done(); process.exit(bad ? 1 : 0);
