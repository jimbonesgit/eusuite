// The phone's editor page (a tree's built dist) in headless Chrome, as a phone: small screen, touch,
// Android's web view named in the user agent, and a MADE-UP kit in place of the engine: just enough
// of the protocol for the interface to come up on a six-page text document with comments. No engine,
// no tiles (pages stay blank), nothing fetched. What the page sends (to the kit: window.__sent, to
// the app's Java: window.__native) is kept for the checks.
import { connect, sleep } from './cdp.mjs';

export const COMMENTS = [
  { id: '1', parentId: '0', author: 'Ada Example', html: '', text: 'First made-up comment', dateTime: '2026-12-01T10:00:00', anchorPos: '1700, 2000, 0, 271', textRange: '1700, 2000, 3000, 271', layoutStatus: 1, resolved: 'false' },
  { id: '2', parentId: '1', author: 'Ben Example', html: '', text: 'A reply to it', dateTime: '2026-12-01T11:00:00', anchorPos: '1700, 2000, 0, 271', textRange: '1700, 2000, 3000, 271', layoutStatus: 1, resolved: 'false' },
  { id: '3', parentId: '0', author: 'Ada Example', html: '', text: 'Second thread', dateTime: '2026-12-02T10:00:00', anchorPos: '1700, 5000, 0, 271', textRange: '1700, 5000, 3000, 271', layoutStatus: 1, resolved: 'false' }];

export async function open(dist, opts = {}) {
  const c = await connect();
  await c.send('Page.enable'); await c.send('Runtime.enable');
  const W = opts.width || 412, H = opts.height || 915;
  c.size = (w, h) => c.send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 2, mobile: true, screenWidth: W, screenHeight: H });
  await c.size(W, H);
  await c.send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await c.send('Emulation.setUserAgentOverride', { userAgent: 'Mozilla/5.0 (Linux; Android 16; Phone Build/X; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36' });
  await c.send('Page.addScriptToEvaluateOnNewDocument', { source: `
    window.__sent = []; window.__native = [];
    window.COOLMessageHandler = { postMobileMessage: m => { window.__native.push(m); }, postMobileError: m => window.__native.push('ERR ' + m),
      postMobileDebug: m => {}, isChromeOS: () => false, hasHardwareKeyboard: () => false };` });
  // as LOActivity.loadDocument builds it (a phone: no userinterfacemode)
  await c.send('Page.navigate', { url: 'file://' + dist + '/cool.html?file_path=file:///made-up/test.docx&closebutton=1&lang=en-US&permission=edit&darkTheme=true' });
  await sleep(2500);
  // the page's socket: what it sends is kept, the comments are answered; the kit's words go to its onmessage
  await c.ev(`(() => {
    const s = window.socket, comments = ${JSON.stringify(opts.comments || [])};
    window.__say = m => s.onmessage({ data: m });
    s.send = function (m) { if (typeof m !== 'string') return; window.__sent.push(m);
      if (m.indexOf('commandvalues command=.uno:ViewAnnotations') === 0)
        setTimeout(() => window.__say('commandvalues: ' + JSON.stringify({ commandName: '.uno:ViewAnnotations', comments })), 10); };
    s.doSend = function () {}; s.readyState = 1; // open: the page sends only then
  })()`);
  c.say = m => c.ev(`window.__say(${JSON.stringify(m)})`);
  await c.say('coolserver ' + JSON.stringify({ Version: '26.04', Hash: 'x', Protocol: '0.1', Id: 'mock', Options: '' }));
  await c.say('lokitversion ' + JSON.stringify({ ProductName: 'euoffice', ProductVersion: '26.04', ProductExtension: '', BuildId: 'x', BuildConfig: '' }));
  await c.say('perm: edit');
  const pages = []; for (let i = 0; i < 6; i++) pages.push([284, 284 + i * 16124, 12240, 15840]);
  await c.say('status: ' + JSON.stringify({ type: 'text', parts: 1, partscount: 6, selectedpart: 0, width: 12808, height: 6 * 16124 + 284, viewid: 0, mode: 0,
    readonly: false, pagerectangles: pages, partHasComments: false, userid: '1', username: 'Tester' }));
  await sleep(300);
  await c.say('statusindicatorfinish:');
  await sleep(2500);

  // where an element is, and whether a finger at its middle would reach it (nothing of the page over it)
  c.box = sel => c.ev(`(() => { const e = document.querySelector(${JSON.stringify(sel)}); if (!e) return null; const r = e.getBoundingClientRect();
    const x = r.x + r.width / 2, y = r.y + r.height / 2, top = document.elementFromPoint(x, y);
    return { x, y, left: r.left, top: r.top, right: r.right, bottom: r.bottom, w: r.width, h: r.height,
      shown: getComputedStyle(e).display !== 'none' && getComputedStyle(e).visibility !== 'hidden' && r.width > 0 && r.height > 0,
      reachable: !!top && (top === e || e.contains(top) || top.contains(e)), vw: innerWidth, vh: innerHeight }; })()`);
  c.tapAt = async (x, y) => { await c.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y }] });
    await c.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); await sleep(900); };
  c.tap = async sel => { const b = await c.box(sel); if (!b || !b.shown) return false; await c.tapAt(b.x, b.y); return true; };
  c.tapText = async (within, text) => { const p = await c.ev(`(() => { const e = [...document.querySelectorAll(${JSON.stringify(within)})].find(e => e.innerText.trim() === ${JSON.stringify(text)} && e.getBoundingClientRect().width > 0);
    if (!e) return null; const r = e.getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2]; })()`); if (!p) return false; await c.tapAt(p[0], p[1]); return true; };
  c.errors = () => c.events.filter(e => e.method === 'Runtime.exceptionThrown').map(e => (e.params.exceptionDetails.exception?.description || e.params.exceptionDetails.text).split('\n')[0]);
  return c;
}
export { sleep };
