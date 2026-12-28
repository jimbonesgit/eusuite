// Two things Jim met in a PowerPoint file on 28 December (docs/TESTING_2026-12-28.md T29, T30), in the built program:
//   the arrow keys and the wheel go by the slide's own edges (scroll while the slide runs on, else the next slide),
//   the page keys turn the slides, and a group made in PowerPoint is ungrouped from a ribbon too narrow for its buttons.
//   ./run.sh [folder for pictures]
import { ev, shot, sleep, send, click, key, done } from '../live/cdp.mjs';
import { execFileSync } from 'child_process';
const out = process.env.OUT || '', doc = process.env.EUZ_DOC;
let bad = 0; const say = (ok, t) => { console.log((ok ? 'ok   ' : 'WRONG ') + t); if (!ok) bad++; };
const pic = async (n) => { if (out) await shot(out + '/' + n + '.png'); };
const view = async () => JSON.parse(await ev(`(()=>{const v=app.activeDocument.activeLayout.viewedRectangle;return JSON.stringify({cur:app.file.textCursor.visible,part:app.map._docLayer._selectedPart,top:Math.round(v.pY1),high:Math.round(v.pHeight),tall:Math.round(app.activeDocument.fileSize.pY)})})()`));
const see = process.env.EUZ_SEE ? (t, v) => (console.log('     ' + t, JSON.stringify(v)), v) : (t, v) => v;
const whole = (v) => v.top <= 0 && v.top + v.high >= v.tall;
const c = JSON.parse(await ev(`JSON.stringify(document.getElementById('document-canvas').getBoundingClientRect())`));
const K = { down: ['ArrowDown', 'ArrowDown', 40], up: ['ArrowUp', 'ArrowUp', 38], pagedown: ['PageDown', 'PageDown', 34], pageup: ['PageUp', 'PageUp', 33] };
const press = async (k) => { await key(...K[k]); await sleep(800); return see(k, await view()); };
const wheel = async (d, mod = 0) => { await send('Input.dispatchMouseEvent', { type: 'mouseWheel', x: c.left + c.width / 2, y: c.top + c.height / 2, deltaX: 0, deltaY: d, modifiers: mod }); await sleep(1100); return see('wheel ' + d, await view()); };
// the view put so that the slide's top is cut by that much
const cut = async (px) => { await ev(`app.activeDocument.activeLayout.scroll(0, ${px} * app.dpiScale - app.activeDocument.activeLayout.viewedRectangle.pY1, true)`); await sleep(900); return see('cut', await view()); };
const bar = async (px) => { const x = c.right - 6, y = c.top + c.height / 2; // the scroll bar, dragged
  await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(300);
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 });
  for (let i = 1; i <= 10; i++) { await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y: y + px * i / 10, button: 'left', buttons: 1 }); await sleep(40); }
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y: y + px, button: 'left', clickCount: 1 }); await sleep(1200); return view(); };

await key('Escape', 'Escape', 27); await sleep(600); await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(800);
await click(c.left + c.width / 2 - 250, c.top + 60); await sleep(1000); // an empty place: the document has the keys
let v = await view(); const top0 = v.top;
say(v.part === 0 && whole(v), 'opened: the first slide, whole in view');

// ---- the slide whole in view: every one of them turns the slide, the view where it was
v = await press('down'); say(v.part === 1 && v.top === top0, 'Arrow Down: the second slide, the view where it was');
v = await press('up'); say(v.part === 0 && v.top === top0, 'Arrow Up: the first again');
v = await press('pagedown'); say(v.part === 1, 'Page Down: the second slide'); v = await press('pageup'); say(v.part === 0, 'Page Up: the first');
v = await wheel(120); say(v.part === 1 && v.top === top0, 'the wheel: the second slide'); v = await wheel(-120); say(v.part === 0, 'and back');

// ---- the scroll bar touched: the view left a little off the slide, then far off it
v = await bar(40); say(v.part === 0 && v.top > top0, 'the scroll bar dragged a little: the view moves down by ' + (v.top - top0) + ' px');
v = await cut(30); say(v.top > 0 && v.top <= 48, 'the view a little off the slide: its top is cut by ' + v.top + ' px');
v = await press('up'); say(v.part === 0 && whole(v), 'Arrow Up on the first slide: the view goes back to the slide\'s edge');
await cut(30); v = await wheel(-120); say(v.part === 0 && whole(v), 'and so with the wheel');
await cut(30); v = await press('down'); say(v.part === 1 && whole(v), 'a little off again, Arrow Down: the second slide, whole in view');
await cut(30); v = await wheel(120); say(v.part === 2 && whole(v), 'a little off again, the wheel: the third slide, whole in view'); await pic('1-after-the-bar');
v = await cut(150); const far = v.top; say(far > 48, 'the view far off the slide: its top is cut by ' + far + ' px');
v = await wheel(-120); say(v.part === 2 && v.top < far, 'the wheel scrolls back towards the slide');
await cut(150); v = await press('up'); say(v.part === 2 && v.top < far, 'and so does Arrow Up');
for (let i = 0; i < 6 && v.part === 2; i++) v = await press('up');
say(v.part === 1 && whole(v), 'Arrow Up at the slide\'s edge: the slide before, whole in view');
v = await press('pageup'); say(v.part === 0, 'Page Up: the first slide');

// ---- zoomed in: the view scrolls to the slide's edge, then the next slide comes from its top
for (let i = 0; i < 4; i++) await wheel(-120, 2);
await ev(`app.activeDocument.activeLayout.scroll(0, -app.activeDocument.activeLayout.viewedRectangle.pY1, true)`); await sleep(1200);
v = await view(); say(v.tall > v.high + 200 && Math.abs(v.top) < 3, 'zoomed in: the slide is ' + v.tall + ' px tall in a view of ' + v.high + ', seen from its top'); await pic('2-zoomed');
let a = await wheel(120); say(a.part === 0 && a.top > v.top, 'the wheel scrolls within the slide');
a = await wheel(-120); let b = await press('down'); say(b.part === 0 && b.top > a.top, 'Arrow Down scrolls within the slide');
let n = 0; for (v = b; v.part === 0 && n < 40; n++) { a = v; v = await press('down'); }
say(a.top + a.high >= a.tall - 48 && a.top + a.high <= a.tall + 1, 'Arrow Down goes on to the slide\'s lower edge and not past it');
say(v.part === 1 && Math.abs(v.top) < 3, 'then the second slide, from its top');
for (n = 0, a = v; a.part === 1 && n < 40; n++) { v = a; a = await wheel(120); }
say(a.part === 2 && Math.abs(a.top) < 3 && v.top + v.high >= v.tall - 48, 'the wheel: down the second slide to its edge, then the third from its top');
v = await press('up'); say(v.part === 1 && Math.abs(v.top + v.high - v.tall) < 3, 'Arrow Up at the top: the slide before, from its bottom');
v = await press('pageup'); say(v.part === 0, 'Page Up: the first slide'); await pic('3-zoomed-turned');
for (let i = 0; i < 4; i++) await wheel(120, 2);

// ---- the group PowerPoint made: chosen, and ungrouped from the ribbon
const state = (cmd) => ev(`app.map.stateChangeHandler.getItemValue('.uno:${cmd}')`);
const where = (xIn, yIn) => ev(`(()=>{const l=app.activeDocument.activeLayout,v=l.viewedRectangle,c=document.getElementById('document-canvas').getBoundingClientRect(),a=l.documentAnchorPosition,d=app.dpiScale,k=app.twipsToPixels;
  return [c.left+(a[0]+${xIn}*1440*k-v.pX1)/d, c.top+(a[1]+${yIn}*1440*k-v.pY1)/d]})()`);
const box = (sel) => ev(`(()=>{const e=[...document.querySelectorAll('${sel}')].find(e=>e.offsetWidth>0);if(!e)return null;const r=e.getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2,barred:e.hasAttribute('disabled')}})()`);
await ev(`app.activeDocument.activeLayout.showAtTheMiddle(Object.assign(app.activeDocument.fileSize.clone(),{x:6.67*1440,y:3.75*1440}))`); await sleep(1500);
await click(...await where(3, 2.75)); await sleep(2000);
say(await state('FormatUngroup') === 'enabled', 'a click on the group chooses it whole: the engine has Ungroup ready');
await ev(`document.getElementById('Shape-tab-label').click()`); await sleep(1200);
const folded = await box('[id^="overflow-button-shape-group"]');
say(!!folded, 'the Shape tab\'s Group buttons are folded into one at this width (the case Jim met)');
if (folded) {
  say(!folded.barred, 'the folded Group button is not barred'); await pic('4-group-chosen');
  await click(folded.x, folded.y); await sleep(1500); await pic('5-group-menu');
}
const un = await box('[id^="shape-format-ungroup"]');
say(!!un && !un.barred, 'Ungroup is offered');
if (un) { await click(un.x, un.y); await sleep(2000); }
say(await state('FormatUngroup') === 'disabled' && await state('FormatGroup') === 'enabled', 'pressed: the three boxes are chosen, no longer a group'); await pic('6-ungrouped');
await key('Escape', 'Escape', 27); await sleep(500); await key('s', 'KeyS', 83, 2); await sleep(5000);
const saved = execFileSync(process.env.PY || 'python3', ['-c', `from pptx import Presentation as P
print(*sorted(f"{s.name}:{s.shape_type==6}" for s in P("${doc}").slides[0].shapes))`]).toString().trim();
say(saved === 'alone:False one:False three:False two:False', 'saved: four boxes and no group: ' + saved);
console.log(bad ? bad + ' WRONG' : 'all ok'); done(); process.exit(bad ? 1 : 0);
