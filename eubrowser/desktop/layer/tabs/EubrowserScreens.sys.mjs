/* A WINDOW KEPT FOR ANOTHER SCREEN (Jim, 2026-12-01: a window saved on an external monitor that is no longer
   connected, or the reverse, "lands fully on the current screen, scaled to correspond; same screen setup → exact same
   size/place").

   What Firefox already does: its session keeps each window's size and place and, restoring, pulls a window onto the
   screen it lands on by cutting what lies off it (SessionStore #restoreDimensions): a window from a larger screen comes
   back nearly as large as the smaller one, one from a smaller screen as small as it was. It keeps no word of which
   screen that was. Added here, nothing else: the usable area of the screen eubrowser's windows stood on is noted
   (`eubrowser.window.screen`) as they are moved, resized and closed; at the next start a window kept for that screen
   that opens on another (that one gone, or a different one) is scaled from that area to this one's, place and size,
   before Firefox restores it (its session's numbers, and the first window's own, xulstore), so the cut never comes into
   it. The same screen: nothing is touched. Maximised windows stay maximised. */

const PREF = "eubrowser.window.screen";
const XUL = "chrome://browser/content/browser.xhtml";

function report(what, e) { console.error("eubrowser screens: " + what, e); }
const sm = () => Cc["@mozilla.org/gfx/screenmanager;1"].getService(Ci.nsIScreenManager);
function availOf(s) { const x = {}, y = {}, w = {}, h = {}; s.GetAvailRectDisplayPix(x, y, w, h); return [x.value, y.value, w.value, h.value]; }

/** The screen [x,y,w,h] of a kept window was on, scaled to where it opens now; null when nothing is to change. */
export function fit(rect, was, now) {
  let [x, y, w, h] = rect;
  if (!(w > 0 && h > 0) || !Number.isFinite(x) || !Number.isFinite(y)) return null;
  if (!was || now.join(",") == was.join(",")) return null;
  // only a window that stood on that screen (its middle inside it)
  const cx = x + w / 2, cy = y + h / 2;
  if (cx < was[0] || cy < was[1] || cx > was[0] + was[2] || cy > was[1] + was[3]) return null;
  const fx = now[2] / was[2], fy = now[3] / was[3];
  w = Math.min(now[2], Math.round(w * fx)); h = Math.min(now[3], Math.round(h * fy));
  x = Math.round(now[0] + (x - was[0]) * fx); y = Math.round(now[1] + (y - was[1]) * fy);
  x = Math.max(now[0], Math.min(x, now[0] + now[2] - w)); y = Math.max(now[1], Math.min(y, now[1] + now[3] - h));
  return [x, y, w, h];
}

function kept() {
  const was = Services.prefs.getCharPref(PREF, "").split(",").map(Number);
  return was.length == 4 && was[2] > 0 && was[3] > 0 ? was : null;
}
function nowFor(r) { const s = sm().screenForRect(r[0], r[1], r[2], r[3]) || sm().primaryScreen; return s ? availOf(s) : null; }

/** Before the first window: its own numbers (xulstore), and the session's windows once the session file is read. */
export function init() {
  const was = kept();
  if (!was) return;
  try {
    const xs = Services.xulStore, get = k => Number(xs.getValue(XUL, "main-window", k));
    const r = ["screenX", "screenY", "width", "height"].map(get);
    const now = nowFor(r), f = now && fit(r, was, now);
    if (f) ["screenX", "screenY", "width", "height"].forEach((k, i) => xs.setValue(XUL, "main-window", k, String(f[i])));
  } catch (e) { report("first window", e); }
  try {
    const { SessionStartup } = ChromeUtils.importESModule("moz-src:///browser/components/sessionstore/SessionStartup.sys.mjs");
    // (asked before SessionStore asks: it waits for this and for the first window's start as well)
    SessionStartup.onceInitialized.then(() => {
      for (const st of SessionStartup.state?.windows || []) {
        const r = [st.screenX, st.screenY, st.width, st.height].map(Number);
        const now = nowFor(r), f = now && fit(r, was, now);
        if (f) [st.screenX, st.screenY, st.width, st.height] = f;
      }
    }).catch(e => report("session", e));
  } catch (e) { report("session", e); }
}

/** Each browser window: the screen it stands on, noted as it moves, resizes and closes. */
export function watch(win) {
  let t = 0;
  const note = () => {
    try {
      if (win.windowState != win.STATE_NORMAL && win.windowState != win.STATE_MAXIMIZED) return;
      const s = sm().screenForRect(win.screenX, win.screenY, win.outerWidth, win.outerHeight);
      if (!s) return;
      const a = availOf(s).join(",");
      if (Services.prefs.getCharPref(PREF, "") != a) Services.prefs.setCharPref(PREF, a);
    } catch (e) {}
  };
  const soon = () => { if (t) win.clearTimeout(t); t = win.setTimeout(() => { t = 0; note(); }, 2000); };
  win.addEventListener("resize", soon);
  win.addEventListener("deactivate", soon);
  win.addEventListener("unload", note, { once: true });
  note();
}
