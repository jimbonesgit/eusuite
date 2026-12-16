// What the tiles are doing: asked for, come, drawn (a look inside, no check).
import { ev, events, send, sleep, done } from '../live/cdp.mjs';
await send('Runtime.enable'); await send('Log.enable');
await ev(`(()=>{window.__s=[];const s=app.socket,o=s.sendMessage.bind(s);s.sendMessage=m=>{if(typeof m==='string'&&/tile|visiblearea/.test(m))window.__s.push(m.slice(0,600));return o(m)};
 const h=app.map._docLayer,q=h._onMessage.bind(h);h._onMessage=(t,i)=>{if(/^(tile|delta|error|invalidatetiles)/.test(t))window.__s.push('<- '+t.slice(0,300));return q(t,i)};RenderManager.redraw()})()`);
await sleep(3000);
console.log('--- said'); for (const m of (await ev('window.__s')).slice(0, 24)) console.log(m);
console.log('--- state', await ev(`JSON.stringify({view:app.activeDocument.activeLayout.viewedRectangle.toArray(),lawn:[...'minX minY maxX maxY'.split(' ')].map(k=>app.activeDocument.activeLayout.lawn()[k]),tile:app.tile,file:app.activeDocument.fileSize.toArray(),modes:app.activeDocument.activeModes,k:app.pixelsToTwips})`));
console.log('--- tiles', await ev(`JSON.stringify([...(RenderManager.ensureInstance().tiles||new Map()).entries()].slice(0,8).map(([k,t])=>[k,!!t.image,t.wireId,t.missingContent&&t.missingContent()]))`));
for (const e of events.filter(e => /exception|entryAdded|consoleAPI/.test(e.method)).slice(-12)) console.log('!!', JSON.stringify(e.params).slice(0, 400));
done();
