/* ANY PROGRAM'S WINDOW AS A TAB (Jim, 2026-12-02: "not much reason we couldnt have windows of other apps be visible in
   eubrowser, if its just a viewing storage thing like if you prefer tab hopping to window hopping or want everything in
   tabs"; then: "should be able to ideally drag windows in … or otherwise on new tab screen a button to bring in a window …
   tabs are interchangeable free to move around very loosely usable"; docs/SHARED_TABS.md §21, §22).

   A window of any program on this desktop that is not of the family (the family's come in by their own tab words) becomes
   a tab here, `about:euwindow`, with that program's icon and the window's title. It is the program's own window, untouched:
   eushell (the family's GNOME extension, which alone can place another program's window) lays it over this window's page
   area while its tab is the one open, out of Alt-Tab and the dock's list meanwhile, and keeps it out of sight while another
   tab is, exactly as eumail is laid (§12). Nothing of it comes into eubrowser's process, nothing of a page reaches it.

   Ways in: the window DRAGGED by its own title bar onto the strip (eushell follows the move and says where it is over the
   strip, `winhover`: Firefox's own drop marker shows where it would go; let go there, `windrop`: it is a tab at that spot);
   the new tab's "Bring in a window" button, Tools › / a tab's menu "Bring a window in" (eushell `others`, `adopt`); a
   program named in the address bar (EubrowserAppBar: eushell `launch` with a key, its first window held for this tab,
   never seen on its own, `winborn`); another family app's strip (a tab of this kind dragged there: `offer` of owner
   "window", the window passed on by a ticket, eushell `pass` / `claim`).

   CLOSING ITS TAB CLOSES THE WINDOW (Jim, 2026-12-02: "users are smart enough to understand this, more organic and
   natural"), asked exactly as its own ✕ asks (eushell `close`, Meta.Window.delete): the program's own "save changes?" shows
   over the tab, and the tab stays until the window has really gone (cancelled: it stays). The window is GIVEN BACK (its own
   window again) by dragging its tab out of the strip and letting go over nothing of the family (it stands where it was let
   go), or the tab's menu "Give the window back" (where it stood before). CLOSING A WINDOW CLOSES WHAT IS IN IT (§25,
   Jim 2026-12-02): eubrowser's window closed, or eubrowser quit, asks each window held in it to close the same way, one
   at a time, and waits (EubrowserClose.sys.mjs); one that stays (its question cancelled) keeps eubrowser's window open with
   its tab chosen. eubrowser crashing, or eushell going: every window is given back. The program pulling its window out by its own title bar: out of
   the tab (`winout`). Its icon in the dock clicked while another tab is open: its tab is chosen (`winwant`).

   After a restart a tab of this kind takes its window again when it is clearly the same one (the same program, the same
   title, the only such window, in no other tab); otherwise it says what it held.

   Needs eushell 2 (others/adopt/adopted), eushell 3 for the rest (hello version 5). */

import { setInterval, setTimeout, clearTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { shell, covered, onShell, raiseWindow } from "resource://eubrowser-tabs/EubrowserTabs.sys.mjs";

const PAGE = "about:euwindow";
function report(what, e) { console.error("eubrowser windows in tabs: " + what, e); }
function key() { return ChromeUtils.base64URLEncode(new Uint8Array(Cc["@mozilla.org/security/random-generator;1"].getService(Ci.nsIRandomGenerator).generateRandomBytes(18)), { pad: false }); }
function title(s) { return String(s || "").replace(/[\u0000-\u001f\u007f‪-‮⁦-⁩]/g, " ").trim().slice(0, 200); }
function enc(s) { return encodeURIComponent(s); }
function browsers() { return [...Services.wm.getEnumerator("navigator:browser")].filter(w => !w.closed && w.gBrowser); }
const sleep = ms => new Promise(r => setTimeout(r, ms));

/** Every tab here holding a window now: [win, tab]. */
function held() { const all = []; for (const w of browsers()) for (const t of w.gBrowser.tabs) if (t.getAttribute("eu-window-key") && !t.closing) all.push([w, t]); return all; }
function tabOfKey(k) { return held().find(([, t]) => t.getAttribute("eu-window-key") === k) || null; }
/** The tab holds another program's window (EubrowserFamily leaves these to this module). */
export function holding(tab) { return !!tab?.getAttribute?.("eu-window-key"); }

/** A desktop icon name or file as a picture a tab can wear. */
function iconUrl(icon) {
  if (!icon) return null;
  if (icon.startsWith("/")) { try { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(icon); return f.exists() ? Services.io.newFileURI(f).spec : null; } catch (e) { return null; } }
  // a themed icon's string form may list several names: the first
  const name = icon.split(/\s+/)[0].replace(/^\. GThemedIcon\s*/, "");
  return /^[A-Za-z0-9._-]+$/.test(name) ? `moz-icon://stock/${name}?size=32` : null;
}

/** Its tab shows its own page (an address typed in its bar takes the tab elsewhere: the window then steps aside). */
function onPage(t) { const u = t.linkedBrowser?.currentURI?.spec || ""; return u.startsWith(PAGE) || u === "about:blank"; }

function pageUrl(d) { return `${PAGE}?title=${enc(title(d.title))}&program=${enc(title(d.program))}&entry=${enc(title(d.entry))}`; }

/** Screen pixels per CSS pixel of [w]'s chrome (eushell counts in the desktop's own pixels), as EubrowserTabs lays eumail. */
function zoom(w) { return w.devicePixelRatio / (w.windowUtils?.screenPixelsPerCSSPixel || w.devicePixelRatio) || 1; }

/**
 * Window [d] (as eushell describes one) held under [k] becomes a tab of [win]: [into] (a tab that becomes it: the new tab
 * the button was pressed on, the tab a program was named in), else a new one at strip place [index] (or beside the open one).
 */
function holdInTab(win, k, d, { into = null, index = null, select = true } = {}) {
  const g = win.gBrowser;
  let t = into && !into.closing && into.ownerDocument === win.document ? into : null;
  if (t) t.linkedBrowser.fixupAndLoadURIString(pageUrl(d), { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  else t = g.addTrustedTab(pageUrl(d), { inBackground: !select, index: index ?? g.selectedTab._tPos + 1 });
  t.setAttribute("eu-window-key", k);
  t.setAttribute("eu-window-title", title(d.title));
  t.setAttribute("eu-window-program", title(d.program));
  if (d.entry) t.setAttribute("eu-window-entry", title(d.entry));
  const icon = iconUrl(d.icon);
  if (icon) t.setAttribute("eu-window-icon", icon); else t.removeAttribute("eu-window-icon");
  dressTab(t);
  if (index != null && !into) { try { const els = g.tabContainer.dragAndDropElements || g.visibleTabs; const before = els[index]; if (before && before !== t) g.moveTabBefore(t, before); } catch (e) {} }
  if (select) { g.selectedTab = t; raiseWindow(win); }
  place(true);
  return t;
}

/** The person picked window [d] (from `others`): it becomes a tab of [win] ([into]: that tab becomes it). */
export async function bringIn(win, d, into = null) {
  const k = key();
  const a = await shell({ op: "adopt", key: k, id: d.id });
  if (!a?.ok) { say(win, a?.error === "in a tab already" ? "That window is in a tab already." : "That window couldn't be brought in."); return null; }
  return holdInTab(win, k, a, { into });
}

function dressTab(t) {
  try {
    const icon = t.getAttribute("eu-window-icon");
    if (icon) t.ownerDocument.defaultView.gBrowser.setIcon(t, icon);
    const doc = t.linkedBrowser.contentDocument;
    // (the page names the icon, as about:eutab does: a tab takes a file's picture from its page, not from setIcon)
    if (doc && icon && String(doc.location?.href).startsWith(PAGE)) { const l = doc.getElementById("icon"); if (l && l.getAttribute("href") !== icon) l.setAttribute("href", icon); }
    if (doc && String(doc.location?.href).startsWith(PAGE)) {
      doc.title = t.getAttribute("eu-window-title") || t.getAttribute("eu-window-program") || "window";
      doc.defaultView.eubrowserWindow?.({ held: holding(t), waiting: t.hasAttribute("eu-window-waiting"), closing: t.hasAttribute("eu-window-closing"), program: t.getAttribute("eu-window-program") });
    }
  } catch (e) {}
}

function say(win, text) {
  try {
    const box = win.gNotificationBox || win.gBrowser.getNotificationBox();
    box.appendNotification("eu-window", { label: text, priority: box.PRIORITY_INFO_MEDIUM }, []);
  } catch (e) { report("say", e); }
}

// ── where each window stands ────────────────────────────────────────────────────────────────────────
let placing = 0;
async function place(focus = false) {
  const n = ++placing;
  for (const [w, t] of held()) {
    const r = w.gBrowser.tabpanels.getBoundingClientRect();
    const z = zoom(w), at = v => Math.max(0, Math.round(v * z));
    const shown = w.gBrowser.selectedTab === t && onPage(t) && !covered(w) && !w.gURLBar?.view?.isOpen && w.windowState !== w.STATE_MINIMIZED && !dragged.has(t);
    const a = { op: "host", key: t.getAttribute("eu-window-key"), window: 0, title: w.document.title, left: at(r.left), top: at(r.top), right: at(w.innerWidth - r.right), bottom: at(w.innerHeight - r.bottom), shown, focus: shown && focus };
    shell(a);
    // a window's title follows its tab a moment later: told once more, so eushell finds the window by it
    w.setTimeout(() => { if (n === placing) shell(Object.assign({}, a, { title: w.document.title, focus: false })); }, 400);
  }
  strips();
}

// ── the strip, for a window dragged over it (§22) ───────────────────────────────────────────────────
/** Each window tells eushell where its strip is (its whole tab bar, the + included), by its title. */
let stripsBusy = 0;
function strips() {
  const n = ++stripsBusy;
  const tell = () => {
    for (const w of browsers()) {
      const bar = w.document.getElementById("TabsToolbar");
      if (!bar) continue;
      w.__euStrip ||= key().slice(0, 20);
      const r = bar.getBoundingClientRect(), z = zoom(w);
      if (r.width < 10 || r.height < 4) { shell({ op: "strip", sid: w.__euStrip, gone: true }); continue; }
      shell({ op: "strip", sid: w.__euStrip, window: 0, title: w.document.title, x: Math.max(0, Math.round(r.left * z)), y: Math.max(0, Math.round(r.top * z)), w: Math.round(r.width * z), h: Math.round(r.height * z) });
    }
  };
  tell();
  setTimeout(() => { if (n === stripsBusy) tell(); }, 450);
}
function windowOfStrip(sid) { return browsers().find(w => w.__euStrip === sid) || null; }

/** Firefox's own drop marker in [win]'s strip, before the [n]-th tab (as for a tab dragged in from another program, §15). */
function marker(win) { return win.gBrowser.tabContainer.querySelector(".tab-drop-indicator"); }
function items(win) { const g = win.gBrowser; try { return g.tabContainer.dragAndDropElements || g.visibleTabs; } catch (e) { return g.visibleTabs; } }
/** Where a drop at [x] (CSS pixels from the window's left) goes: the first tab whose middle is past it. */
function indexAt(win, x) {
  const els = items(win);
  for (let i = 0; i < els.length; i++) { const r = els[i].getBoundingClientRect(); if (x < r.left + r.width / 2) return i; }
  return els.length;
}
function showMark(win, x) {
  const m = marker(win); if (!m) return;
  const tabs = win.gBrowser.tabContainer, els = items(win), n = indexAt(win, x), box = tabs.arrowScrollbox.getBoundingClientRect();
  let at = 0;
  if (els.length) { const last = n >= els.length, r = (last ? els.at(-1) : els[n]).getBoundingClientRect(); at = (last ? r.right : r.left) - box.left; }
  m.hidden = false;
  at += m.clientWidth / 2;
  m.style.transform = `translateX(${Math.round(at)}px)`;
  win.document.documentElement.setAttribute("eu-window-over", "true");
}
function hideMark(win) { const m = marker(win); if (m) m.hidden = true; win.document.documentElement.removeAttribute("eu-window-over"); }

async function heard(o) {
  switch (o.act) {
    case "winhover": {
      const w = windowOfStrip(o.sid); if (!w) return;
      if (o.out) hideMark(w); else showMark(w, (o.x || 0) / zoom(w));
      return;
    }
    case "windrop": {
      const w = windowOfStrip(o.sid); if (!w) return;
      hideMark(w);
      const n = indexAt(w, (o.x || 0) / zoom(w));
      const a = await shell({ op: "claim", key: String(o.key || "") });
      if (a?.ok) holdInTab(w, a.key, a, { index: n });
      return;
    }
    case "winout": {
      // pulled out of its tab by its own title bar: the tab goes, the window is its own
      const it = tabOfKey(String(o.key || "")); if (!it) return;
      letGo(it[1]);
      return;
    }
    case "winwant": {
      const it = tabOfKey(String(o.key || "")); if (!it) return;
      const [w, t] = it;
      // (eushell has brought this window forward already; asked again here, it would take the keyboard from the page)
      w.gBrowser.selectedTab = t;
      place(true);
      return;
    }
    case "winborn": {
      const it = tabOfKey(String(o.key || "")); if (!it) return;
      const t = it[1];
      t.removeAttribute("eu-window-waiting");
      t.setAttribute("eu-window-title", title(o.title));
      t.setAttribute("eu-window-program", title(o.program));
      if (o.entry) t.setAttribute("eu-window-entry", title(o.entry));
      const icon = iconUrl(o.icon); if (icon) t.setAttribute("eu-window-icon", icon);
      try { t.linkedBrowser.contentWindow?.history.replaceState(null, "", pageUrl(o)); } catch (e) {}
      dressTab(t);
      place(t.selected);
      return;
    }
    case "winnone": {
      const it = tabOfKey(String(o.key || "")); if (!it) return;
      const t = it[1];
      t.removeAttribute("eu-window-key"); t.removeAttribute("eu-window-waiting");
      dressTab(t);
      return;
    }
  }
}

/** Every 2 s: the windows' titles (and whether they are still there); the strips said again. */
async function look() {
  for (const [w, t] of held()) {
    if (t.hasAttribute("eu-window-waiting")) continue;
    const a = await shell({ op: "adopted", key: t.getAttribute("eu-window-key") });
    // (no page: eushell let it go, or holds it under another key now, passed on to another app)
    if (a && !a.ok && a.error === "no page") { letGo(t); continue; }
    if (!a?.ok) continue;
    if (!a.alive) { letGo(t); continue; }
    const tt = title(a.title);
    if (tt && tt !== t.getAttribute("eu-window-title")) {
      t.setAttribute("eu-window-title", tt);
      // the page's address follows the title, so a restart finds the same window again by it
      try { t.linkedBrowser.contentWindow?.history.replaceState(null, "", pageUrl({ title: tt, program: t.getAttribute("eu-window-program"), entry: t.getAttribute("eu-window-entry") })); } catch (e) {}
      dressTab(t);
    }
  }
  strips();
}

/** The tab goes without a word to eushell (the window has gone, or is held elsewhere now). */
function letGo(t) {
  t.removeAttribute("eu-window-key");
  t.setAttribute("eu-window-letgo", "true");
  try { t.ownerDocument.defaultView.gBrowser.removeTab(t, { animate: false }); } catch (e) {}
}

/** Its own window again: where it stood before ([pointer]: where the pointer is now). The tab goes. */
function giveBack(t, pointer = false) {
  const k = t.getAttribute("eu-window-key");
  if (!k) return;
  shell({ op: "drop", key: k, pointer });
  letGo(t);
}

/**
 * The tab's ✕ (or Ctrl+W, a middle click, "Close tab"): the window is asked to close as its own ✕ asks. The tab stays
 * chosen meanwhile, so whatever the program asks first is seen over it; it goes when the window has gone.
 */
async function closeWindowOf(t) { await closeAndWait(t); }

/**
 * [t]'s window asked to close as its own ✕ asks, its tab chosen and its eubrowser window in front, and waited for: true
 * once it has gone (the tab with it), false when it stays (the tab stays). WAITING FOR ITS QUESTION (§25): a question in a
 * window of its own (eushell 5 says `asking`) is waited for as long as it is open, and the window counts as staying 1.5 s
 * after it went (Cancel); a question drawn inside the program's window (libadwaita's) is seen by no one but the person, so
 * then it is waited for while its tab stays the one chosen, up to a minute; the person choosing another tab means it stays.
 * Asked again meanwhile (the tab's ✕, eubrowser's ✕ again): the window is asked again. Also the way a closing eubrowser
 * window closes what is in it (EubrowserClose.sys.mjs).
 */
export async function closeAndWait(t) {
  const k = t.getAttribute("eu-window-key");
  if (!k) return true;
  if (t.hasAttribute("eu-window-closing")) {
    // asked again while it closes: asked again, as a second press of its own ✕ would
    shell({ op: "close", key: k });
    while (holding(t) && t.hasAttribute("eu-window-closing")) await sleep(150);
    return !holding(t);
  }
  const w = t.ownerDocument.defaultView;
  w.gBrowser.selectedTab = t;
  try { w.focus(); } catch (e) {}
  place(true);
  const a = await shell({ op: "close", key: k });
  if (!a?.ok) {
    // an eushell before closing was asked for (2): the window is given back, never lost
    if (a?.error === "unknown" || !a) giveBack(t); else letGo(t);
    return true;
  }
  if (a.gone) { letGo(t); return true; }
  t.setAttribute("eu-window-closing", "true");
  dressTab(t);
  // gone at once (most programs) or after its own question; a question cancelled: the tab stays
  let asked = false, quiet = Date.now();
  while (holding(t)) {
    await sleep(150);
    const s = await shell({ op: "adopted", key: k });
    if (s?.ok && !s.alive || s && !s.ok && s.error === "no page") { letGo(t); return true; }
    if (s?.asking) { asked = true; quiet = Date.now(); continue; }
    if (asked ? Date.now() - quiet > 1500 : !t.selected || Date.now() - quiet > 60000) break;
  }
  if (!holding(t)) return true;
  t.removeAttribute("eu-window-closing");
  dressTab(t);
  return false;
}

/** The tabs holding a window in eubrowser windows [wins] (all when null), in strip order: [win, tab]. */
export function heldIn(wins = null) {
  // (a window being closed is already `closed`, so it is looked in by name, not found among the open ones)
  const all = [];
  for (const w of wins || browsers()) for (const t of w.gBrowser?.tabs || []) if (t.getAttribute("eu-window-key") && !t.closing) all.push([w, t]);
  return all;
}

/**
 * A closing that could not wait (a window closed by a way that never asked, eubrowser quitting by any other way than its
 * Quit): each window held in [wins] (all when null) is said `ending` and asked to close; once eubrowser's window or line
 * has gone, eushell keeps it out of sight while it closes, shows it at once with its question if it asks one (§25).
 */
export function endAll(wins = null) {
  const all = heldIn(wins);
  return Promise.all(all.map(async ([, t]) => {
    const k = t.getAttribute("eu-window-key");
    t.removeAttribute("eu-window-key");
    await shell({ op: "ending", key: k });
    await shell({ op: "close", key: k });
  }));
}

// ── a held tab dragged out of the strip ─────────────────────────────────────────────────────────────
// Let go over another family app's window (eushell `under`): the window goes there, as a tab of its strip (`pass`, then
// that app's `offer` with owner "window"). Let go over nothing of the family: the window is its own again where it was
// let go. Over eubrowser (its strip, another window's): Firefox's own move, the tab carries its key.
const dragged = new Set();
const handling = new WeakSet();
async function droppedOutside(t, u) {
  if (handling.has(t)) return;
  handling.add(t);
  const there = u?.app;
  if (there && there !== "eubrowser") {
    const k = t.getAttribute("eu-window-key");
    const p = await shell({ op: "pass", key: k });
    if (p?.ok) {
      const F = ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs");
      if (await F.offerWindow(there, { owner: "window", tab: "w-" + k.slice(0, 16), ticket: p.ticket })) { letGo(t); return; }
    }
    place();
    return;
  }
  if (!there) giveBack(t, true);
}

function watchDrag(win) {
  const g = win.gBrowser;
  let mine = null;
  g.tabContainer.addEventListener("dragstart", e => {
    const t = e.target?.closest?.("tab");
    if (!holding(t)) return;
    const m = mine = { t, done: false };
    dragged.add(t); place();
    // a Wayland drag let go over an X11 window may never end (EubrowserFamily): the pointer decides once the button is up
    (async () => {
      await sleep(300);
      for (let i = 0; i < 600 && mine === m && !m.done; i++) {
        const u = await shell({ op: "under" });
        if (!u || u.button !== false) { await sleep(120); continue; }
        await sleep(400);
        if (m.done || mine !== m) return;
        if (u.app === "eubrowser") return;
        m.done = true; dragged.delete(t);
        try { Cc["@mozilla.org/widget/dragservice;1"].getService(Ci.nsIDragService).getCurrentSession?.(win)?.endDragSession?.(true); } catch (er) {}
        droppedOutside(t, u).catch(er => report("drag out", er));
        return;
      }
    })().catch(er => report("drag watch", er));
  }, true);
  g.tabContainer.addEventListener("dragend", e => {
    const m = mine; mine = null;
    if (!m) return;
    dragged.delete(m.t);
    if (m.done) { e.stopImmediatePropagation(); return; }
    m.done = true;
    const dt = e.dataTransfer;
    // taken by a strip of eubrowser's (moved, or reordered): Firefox's own; Escape: nothing
    if (!dt || dt.dropEffect !== "none" || dt.mozUserCancelled) { place(); return; }
    // never Firefox's tear-off into a window of eubrowser's own: the window goes where the pointer says
    e.stopImmediatePropagation();
    shell({ op: "under" }).then(u => { if (u?.app === "eubrowser") { place(); return; } droppedOutside(m.t, u); });
  }, true);
}

// ── another family app hands one over (a tab of this kind dragged from its strip to this one) ────────
/** [d]: {owner: "window", ticket}: the window, passed on by its holder, is claimed and becomes a tab of the window in front. */
export async function takeOffered(d) {
  if (typeof d?.ticket !== "string") return false;
  const a = await shell({ op: "claim", ticket: d.ticket });
  if (!a?.ok) return false;
  const w = Services.wm.getMostRecentWindow("navigator:browser");
  if (!w) { shell({ op: "drop", key: a.key }); return false; }
  holdInTab(w, a.key, a);
  return true;
}

// ── a program named in the address bar (§20, §22) ───────────────────────────────────────────────────
/**
 * Program [p] (a menu entry: {id, name}) started for [tab]: its first window is held for that tab before it is ever shown.
 * True when it is coming into the tab; false: eushell can't (the caller starts it in its own window).
 */
export async function launchInto(tab, p) {
  const k = key();
  const a = await shell({ op: "launch", id: p.id, key: k });
  // an eushell that started it but knows nothing of tabs (version 4) answers without `running`: its own window, then
  if (!a?.ok || !("running" in a)) return !!a?.ok ? "started" : false;
  const win = tab.ownerDocument.defaultView;
  const d = { title: p.name, program: p.name, entry: p.id, icon: p.icon || "" };
  const t = holdInTab(win, k, d, { into: tab });
  t.setAttribute("eu-window-waiting", "true");
  dressTab(t);
  return true;
}

// ── after a restart: the same window, if it is clearly the same ─────────────────────────────────────
const asked = new WeakSet();
async function takeAgain(t) {
  if (holding(t) || asked.has(t)) return;
  const u = t.linkedBrowser?.currentURI?.spec || "";
  if (!u.startsWith(PAGE + "?")) return;
  asked.add(t);
  const q = new URLSearchParams(u.slice(PAGE.length + 1));
  const want = { title: q.get("title") || "", program: q.get("program") || "", entry: q.get("entry") || "" };
  if (!want.title) return;
  const a = await shell({ op: "others" });
  if (!a?.ok) return;
  const same = (a.windows || []).filter(d => !d.guest && title(d.title) === want.title && (want.entry ? d.entry === want.entry : title(d.program) === want.program));
  if (same.length !== 1) return;
  const k = key();
  const b = await shell({ op: "adopt", key: k, id: same[0].id });
  if (b?.ok) holdInTab(t.ownerDocument.defaultView, k, b, { into: t, select: t.selected });
}

// ── the menus: "Bring a window in…" ────────────────────────────────────────────────────────────────
async function fill(win, popup, into = null) {
  const doc = win.document;
  while (popup.firstChild) popup.firstChild.remove();
  const a = await shell({ op: "others" });
  const item = (label, f, icon) => {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", label);
    if (icon) { m.setAttribute("image", icon); m.classList.add("menuitem-iconic"); }
    if (f) m.addEventListener("command", f); else m.setAttribute("disabled", "true");
    popup.appendChild(m);
  };
  if (!a?.ok) { item(a?.error === "unknown" ? "Needs eushell 2 (log out and in after installing it)" : "Needs eushell, the family's GNOME extension", null); return; }
  const list = (a.windows || []).filter(d => !d.guest);
  if (!list.length) { item("No other program's window is open", null); return; }
  for (const d of list) item(`${title(d.title) || d.program}${d.program && d.program !== d.title ? " (" + title(d.program) + ")" : ""}`, () => bringIn(win, d, into).catch(e => report("bring in", e)), iconUrl(d.icon));
}

/** The new tab's "Bring in a window" button (newtab/EubrowserNewtab `Windows`): the list under it; the one picked becomes that tab. */
export function menuAt(win, browser, x, y) {
  const doc = win.document;
  let popup = doc.getElementById("eubrowser-window-in-page");
  if (!popup) {
    popup = doc.createXULElement("menupopup");
    popup.id = "eubrowser-window-in-page";
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(popup);
  }
  // (the button is on the tab in view: that one, should the page's browser not be found among the tabs)
  const tab = win.gBrowser.getTabForBrowser(browser) || win.gBrowser.selectedTab;
  fill(win, popup, tab).catch(e => report("menu", e));
  popup.openPopup(browser, "overlap", Math.round(x), Math.round(y), false, false);
  return true;
}

function onWindow(win) {
  const doc = win.document, g = win.gBrowser;
  if (!g) return;
  const later = () => win.setTimeout(() => place(), 0);
  const addMenu = (parentId, id) => {
    const parent = doc.getElementById(parentId);
    if (!parent || doc.getElementById(id)) return;
    const menu = doc.createXULElement("menu");
    menu.id = id; menu.setAttribute("label", "Bring a window in");
    const popup = doc.createXULElement("menupopup");
    popup.addEventListener("popupshowing", e => { if (e.target === popup) fill(win, popup).catch(er => report("menu", er)); });
    menu.appendChild(popup);
    parent.appendChild(menu);
  };
  addMenu("menu_ToolsPopup", "eubrowser-window-in-tools");
  addMenu("tabContextMenu", "eubrowser-window-in-tab");
  // "Give the window back" on a tab holding one: its own window again, where it stood
  const menu = doc.getElementById("tabContextMenu");
  if (menu && !doc.getElementById("eubrowser-window-back")) {
    const back = doc.createXULElement("menuitem");
    back.id = "eubrowser-window-back"; back.setAttribute("label", "Give the window back");
    back.addEventListener("command", () => { const t = win.TabContextMenu?.contextTab; if (holding(t)) giveBack(t); });
    menu.appendChild(back);
    menu.addEventListener("popupshowing", e => { if (e.target === menu) back.hidden = !holding(win.TabContextMenu?.contextTab); });
  }
  // never Firefox's tear-off into a window of eubrowser's own (its dragend may come before ours): the window goes where the
  // pointer says, as for any let go outside the strip
  for (const name of ["replaceTabsWithWindow", "replaceTabWithWindow"]) {
    const f = typeof g[name] === "function" ? g[name].bind(g) : null;
    if (!f) continue;
    g[name] = function (t, ...rest) {
      if (holding(t) && !t.hasAttribute("eu-window-letgo")) {
        dragged.delete(t);
        shell({ op: "under" }).then(u => { if (u?.app === "eubrowser") { place(); return; } droppedOutside(t, u); }).catch(e => report("tear-off", e));
        return null;
      }
      return f(t, ...rest);
    };
  }
  // CLOSING ITS TAB CLOSES THE WINDOW, asked as its own ✕ asks; the tab stays until the window has gone
  const remove = g.removeTab.bind(g);
  g.removeTab = function (t, opts) {
    if (holding(t) && !t.hasAttribute("eu-window-letgo") && !opts?.adoptedByTab && !t.closing) { closeWindowOf(t).catch(e => report("close", e)); return; }
    return remove(t, opts);
  };
  g.tabContainer.addEventListener("TabSelect", e => place(holding(e.target)));
  // closed by a way that never asked removeTab (several tabs at once): the window is asked to close, and given back so it is
  // never left out of sight with no tab
  g.tabContainer.addEventListener("TabClose", e => {
    const t = e.target, k = t.getAttribute("eu-window-key");
    if (!k || e.detail?.adoptedBy || t.hasAttribute("eu-window-letgo")) return;
    t.removeAttribute("eu-window-key");
    shell({ op: "close", key: k }).then(() => shell({ op: "drop", key: k }));
  });
  for (const ev of ["TabMove", "TabPinned", "TabUnpinned", "TabOpen"]) g.tabContainer.addEventListener(ev, later);
  for (const ev of ["resize", "sizemodechange", "activate", "fullscreen"]) win.addEventListener(ev, later);
  new win.ResizeObserver(later).observe(g.tabpanels);
  const bar = doc.getElementById("TabsToolbar");
  if (bar) new win.ResizeObserver(() => strips()).observe(bar);
  const popup = e => { if (e.target.localName !== "tooltip") later(); };
  doc.addEventListener("popupshown", popup, true);
  doc.addEventListener("popuphidden", popup, true);
  const urlbar = doc.getElementById("urlbar");
  if (urlbar) new win.MutationObserver(later).observe(urlbar, { attributes: true, attributeFilter: ["open"] });
  g.addTabsProgressListener({ onLocationChange(b) { if (b === g.selectedBrowser) later(); } });
  // a held tab dragged to another window: its new tab carries the key on (Firefox moves the tab's attributes with it)
  g.tabContainer.addEventListener("TabOpen", e => { const t = e.target; if (holding(t)) win.setTimeout(() => { dressTab(t); place(); }, 0); });
  watchDrag(win);
  win.addEventListener("unload", () => { if (win.__euStrip) shell({ op: "strip", sid: win.__euStrip, gone: true }); });
  // (what this window still holds when it goes: EubrowserClose.sys.mjs closes it)
  strips();
}

// ── about:euwindow ─────────────────────────────────────────────────────────────────────────────────
class About {
  QueryInterface = ChromeUtils.generateQI(["nsIAboutModule"]);
  newChannel(uri, info) {
    const c = Services.io.newChannelFromURIWithLoadInfo(Services.io.newURI("resource://eubrowser-tabs/euwindow.html"), info);
    c.originalURI = uri;
    c.owner = Services.scriptSecurityManager.getSystemPrincipal();
    return c;
  }
  // no URI_SAFE_FOR_UNTRUSTED_CONTENT: a web page can neither open, frame nor fetch it
  getURIFlags() { return Ci.nsIAboutModule.ALLOW_SCRIPT | Ci.nsIAboutModule.IS_SECURE_CHROME_UI | Ci.nsIAboutModule.HIDE_FROM_ABOUTABOUT; }
  getChromeURI() { return Services.io.newURI("resource://eubrowser-tabs/euwindow.html"); }
}

/** For the page: whether its tab holds a window now (a tab the session brought back may take its window again). */
export function pageLoaded(page) {
  for (const w of browsers()) for (const t of w.gBrowser.tabs) {
    if (t.linkedBrowser.contentWindow !== page) continue;
    if (holding(t)) { dressTab(t); if (t.selected) place(true); return true; }
    takeAgain(t).catch(e => report("take again", e));
  }
  return false;
}

let started = false;
export function init() {
  if (started) return;
  started = true;
  try {
    Components.manager.QueryInterface(Ci.nsIComponentRegistrar).registerFactory(
      Components.ID("{c6a1f3e2-5b7d-4e90-8a2c-91d4e7f0b3a6}"), "about:euwindow", "@mozilla.org/network/protocol/about;1?what=euwindow",
      { createInstance: iid => new About().QueryInterface(iid) });
  } catch (e) { report("about:euwindow", e); }
  onShell(o => { heard(o).catch(e => report("heard", e)); });
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { report("window", e); } }, "browser-delayed-startup-finished");
  setInterval(() => { look().catch(e => report("look", e)); }, 2000);
  // eubrowser quitting, or one of its windows closing: what is in it closes (EubrowserClose.sys.mjs, §25)
}
