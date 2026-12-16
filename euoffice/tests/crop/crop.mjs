// Cropping a picture and taking the crop back (docs/EUOFFICE_MOUSE.md G2, M2).
//   euoffice/tests/zotero/run.sh euoffice/tests/crop/crop.mjs <deck.py's deck>     pictures go to $BOARD_OUT
import { ev, shot, sleep, send, click, key, done } from '../live/cdp.mjs';
import { execFileSync } from 'child_process';
const out = process.env.BOARD_OUT || '/tmp', doc = process.env.EUZ_DOC;
let bad = 0; const say = (ok, t) => { console.log((ok ? 'ok   ' : 'WRONG ') + t); if (!ok) bad++; };
const where = (xIn, yIn) => ev(`(()=>{const l=app.activeDocument.activeLayout,v=l.viewedRectangle,c=document.getElementById('document-canvas').getBoundingClientRect(),a=l.documentAnchorPosition,d=app.dpiScale,k=app.twipsToPixels;
  return [c.left+(a[0]+${xIn}*1440*k-v.pX1)/d, c.top+(a[1]+${yIn}*1440*k-v.pY1)/d]})()`);
const colour = async (xIn, yIn) => { const [x, y] = await where(xIn, yIn);
  return ev(`(()=>{const e=document.getElementById('document-canvas'),c=e.getBoundingClientRect(),d=app.dpiScale;const p=e.getContext('2d').getImageData(Math.round((${x}-c.left)*d),Math.round((${y}-c.top)*d),1,1).data;return [p[0],p[1],p[2]].map(n=>n.toString(16).padStart(2,'0')).join('').toUpperCase()})()`); };
const near = (a, b) => [0, 2, 4].every(i => Math.abs(parseInt(a.slice(i, i + 2), 16) - parseInt(b.slice(i, i + 2), 16)) < 14);
const look = async (t, rgb, x, y) => { const c = await colour(x, y); say(near(c, rgb), `${t}: ${c}, wanted ${rgb}`); };
const drag = async (a, b) => { const [x, y] = await where(...a), [X, Y] = await where(...b);
  await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 });
  for (let i = 1; i <= 12; i++) { await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x + (X - x) * i / 12, y: y + (Y - y) * i / 12, button: 'left', buttons: 1 }); await sleep(30); }
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: X, y: Y, button: 'left', clickCount: 1 }); await sleep(1800); };
const page = async (n) => { await ev(`app.map.setPart(${n})`); await sleep(2500); };
const crop = async () => { await ev(`app.map.sendUnoCommand('.uno:Crop')`); await sleep(1500); };
const choose = async () => { await click(...await where(6, 4)); await sleep(1200); };
const free = async () => { for (let i = 0; i < 3; i++) { await key('Escape', 'Escape', 27); await sleep(400); } };
const S = ['E03030', '30B030', '3050E0', 'C030C0', '20B0B0', 'E0A020', '804020', '101060'];
const stripe = (i) => 4.5 + (i - 2); // the middle of stripe i, an inch wide each, the third one starting at 4 in

await free(); await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(800);
for (const [n, name] of [[0, 'plain'], [1, 'round']]) {
  await page(n);
  for (const i of [2, 3, 4, 5]) await look(`${name}: stripe ${i} as opened`, S[i], stripe(i), 4);
  await choose(); await crop(); await shot(`${out}/${name}-1-crop.png`);
  await drag([8, 4], [10, 4]); await shot(`${out}/${name}-2-out.png`);
  await look(`${name}: taken out to the right, the cut part is back`, S[6], stripe(6), 4); await look(`${name}: and the last`, S[7], stripe(7), 4);
  await look(`${name}: what was there has not moved`, S[2], stripe(2), 4);
  await drag([4, 4], [2, 4]); await look(`${name}: to the left`, S[0], stripe(0), 4);
  await drag([10, 4], [7, 4]); await look(`${name}: cut again`, S[4], stripe(4), 4); await look(`${name}: gone past the cut`, 'FFFFFF', stripe(6), 4);
  await free(); await choose(); await crop();
  await drag([7, 4], [10, 4]); await look(`${name}: cropping left, entered again, all of it back`, S[7], stripe(7), 4);
  // past the picture's own end there is nothing to bring back
  await drag([10, 4], [11.5, 4]); await shot(`${out}/${name}-3-past.png`); console.log('past the end', await colour(11, 4));
  await key('z', 'KeyZ', 90, 2); await sleep(1500); await look(`${name}: undone`, S[7], stripe(7), 4);
  await free();
}
// past the picture's own end a shape is not taken: there is nothing there to show
// mirrored: what is cut off on the left as it lies in the file comes back on the right as it is seen
await page(3); await look('mirrored, as opened', S[5], stripe(2), 4);
await choose(); await crop(); await drag([8, 4], [10, 4]); await look('mirrored: taken out to the right', S[0], stripe(7), 4); await free();
// turned by 30 degrees about (6, 4): along its own axis
const along = (d) => [6 + d * Math.cos(Math.PI / 6), 4 + d * Math.sin(Math.PI / 6)];
await page(2); await shot(`${out}/turned-1.png`);
for (const i of [2, 3, 4, 5]) await look(`turned: stripe ${i} as opened`, S[i], ...along(stripe(i) - 6));
await choose(); await crop(); await drag(along(2), along(4)); await shot(`${out}/turned-2.png`);
for (const i of [2, 5, 6, 7]) await look(`turned: taken out, stripe ${i}`, S[i], ...along(stripe(i) - 6));
await free();
// a copy keeps its whole picture too
await page(1); await choose(); await key('c', 'KeyC', 67, 2); await sleep(1500); await free(); await key('v', 'KeyV', 86, 2); await sleep(3000); await free(); await shot(`${out}/copied.png`);
await key('s', 'KeyS', 83, 2); await sleep(5000);
console.log(execFileSync(process.env.PY || 'python3', [new URL('saved.py', import.meta.url).pathname, doc]).toString().trim());
console.log(bad ? bad + ' WRONG' : 'all ok'); done(); process.exit(bad ? 1 : 0);
