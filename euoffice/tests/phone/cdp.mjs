// minimal CDP client for a headless Chrome started by run.sh
import fs from 'fs';
const PORT = process.env.CDP_PORT || 9377;
export async function connect() {
  let list;
  for (let i = 0; i < 50; i++) { try { list = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json(); if (list.find(p => p.type === 'page')) break; } catch (e) {} await sleep(200); }
  const t = list.find(p => p.type === 'page');
  const ws = new WebSocket(t.webSocketDebuggerUrl); await new Promise(r => ws.onopen = r);
  let id = 0; const w = new Map(); const events = [];
  ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id) { w.get(d.id)(d); w.delete(d.id); } else events.push(d); };
  const send = (method, params = {}) => new Promise(r => { w.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true }); return r.result?.exceptionDetails ? ('EXC ' + (r.result.exceptionDetails.exception?.description || JSON.stringify(r.result.exceptionDetails))) : r.result?.result?.value; };
  const shot = async f => { const r = await send('Page.captureScreenshot', { format: 'png' }); fs.writeFileSync(f, Buffer.from(r.result.data, 'base64')); };
  return { send, ev, shot, events, close: () => ws.close() };
}
export const sleep = ms => new Promise(r => setTimeout(r, ms));
