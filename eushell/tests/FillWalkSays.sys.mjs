/* TEST ONLY (fillwalk.py): says, a few times a second, what is on eubrowser's screen and where, into /tmp/out/eb-state.json.
 * It presses nothing and changes nothing: every press of the walk is a mouse's or a key's. Laid only into the walk's own copy
 * of the layer (run.sh). */
import { setInterval } from "resource://gre/modules/Timer.sys.mjs";
const rect = e => { const r = e.getBoundingClientRect(); return [r.x, r.y, r.width, r.height]; };
export function start(to) {
  setInterval(async () => {
    const win = Services.wm.getMostRecentWindow("navigator:browser");
    if (!win?.gBrowser) return;
    const doc = win.document, panel = doc.getElementById("eubrowser-eulock-panel"), b = win.gBrowser.selectedBrowser;
    const open = panel?.state === "open", inner = open ? panel.firstChild : null;
    const bars = [win.gNotificationBox, win.gBrowser.getNotificationBox(b)].flatMap(x => (x?.allNotifications || []).map(n => n.getAttribute("value") + ": " + (n.messageText?.textContent || n.getAttribute("message") || n.textContent)));
    const says = { at: Date.now(), title: b.contentTitle, url: b.currentURI.spec, active: Services.focus.activeWindow === win, inner: [win.innerWidth, win.innerHeight], page: rect(b), open, panel: open ? rect(panel) : null,
      text: open ? inner.textContent : "", rows: open ? [...inner.querySelectorAll("button")].map(r => ({ text: r.textContent, at: rect(r) })) : [], bars };
    try { await IOUtils.writeUTF8(to, JSON.stringify(says), { tmpPath: to + ".part" }); } catch (e) { console.error("fillwalk", e); }
  }, 200);
}
