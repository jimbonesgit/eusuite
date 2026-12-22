/* ANY PROGRAM'S WINDOW AS A TAB OF EUMAIL (Jim, 2026-12-02: "we can then generalize - no reason only browser. its
   basically an ecosystem where windows are basically for their own purpose but tabs are interchangeable free to move
   around very loosely usable"; docs/SHARED_TABS.md §22). The same as eubrowser's (EubrowserWindows.sys.mjs), in
   Thunderbird's own strip:

   - A window of a program that is not the family's becomes a tab of eumail's strip: dragged onto the strip by its own
     title bar (eushell `winhover`: the place it would go is marked; let go, `windrop`), picked from "Bring a window in"
     (the tab's menu, the +'s right click; eushell `others` / `adopt`), or handed over from another family app's strip
     (`offer` of owner "window" on eumail's door: eushell's ticket, `claim`).
   - The tab is Thunderbird's own kind of tab for a page ("contentTab", about:blank) wearing the program's icon and the
     window's title; eushell lays the program's own window over the tab's page area while it is the tab open, out of
     sight while another is, and while a menu of eumail's is over it.
   - Closing its tab CLOSES THE WINDOW as its own ✕ would (eushell `close`; its "save changes?" shows over the tab; the tab
     goes once the window has gone, stays if the question is cancelled). Dragged out of the strip over nothing of the
     family: its own window again, where it was let go; over another family app's window: a tab there. The tab's menu:
     "Give the window back". CLOSING A WINDOW CLOSES WHAT IS IN IT (§25, Jim 2026-12-02): eumail's window closed on
     purpose (its ✕), or eumail quit (Ctrl+Q, File › Quit): each window held in it is asked to close the same way, one at a
     time, and waited for; one that stays (its question cancelled) keeps eumail's window open with its tab chosen. eumail
     crashing, or eushell going: every window given back.

   Nothing of the program comes into eumail's process. Thunderbird's code is not changed: its tab kinds, its tab monitor,
   and three of tabmail's methods wrapped at run time (closeTab, replaceTabWithWindow, setTabTitle); a release that
   renames them leaves the tabs as plain pages (logged). Needs eushell 3 for dragging in and closing; 2 for the list. */

import { setTimeout, setInterval } from "resource://gre/modules/Timer.sys.mjs";
import { shellAsk, onShell } from "resource://eumail-ui/EumailTabs.sys.mjs";

function report(what, e) { console.error("eumail windows in tabs: " + what, e); }
function key() { return ChromeUtils.base64URLEncode(new Uint8Array(Cc["@mozilla.org/security/random-generator;1"].getService(Ci.nsIRandomGenerator).generateRandomBytes(18)), { pad: false }); }
function title(s) { return String(s || "").replace(/[\u0000-\u001f\u007f‪-‮⁦-⁩]/g, " ").trim().slice(0, 200); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
function windows() { return [...Services.wm.getEnumerator("mail:3pane")].filter(w => !w.closed && w.document.getElementById("tabmail")); }
function tabmailOf(win) { return win.document.getElementById("tabmail"); }
/** Every tab holding a window: [win, info]. */
function held() { const all = []; for (const w of windows()) for (const i of tabmailOf(w).tabInfo) if (i.euWindowKey) all.push([w, i]); return all; }
function byKey(k) { return held().find(([, i]) => i.euWindowKey === k) || null; }
function infoOfNode(win, node) { return tabmailOf(win)?.tabInfo.find(i => i.tabNode === node) || null; }
/** The tab node holds another program's window (EumailTabs leaves its drags to this module). */
export function holdingNode(node) { const w = node?.ownerDocument?.defaultView; return !!(w && infoOfNode(w, node)?.euWindowKey); }

function iconUrl(icon) {
  if (!icon) return null;
  if (icon.startsWith("/")) { try { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(icon); return f.exists() ? Services.io.newFileURI(f).spec : null; } catch (e) { return null; } }
  const name = icon.split(/\s+/)[0];
  return /^[A-Za-z0-9._-]+$/.test(name) ? `moz-icon://stock/${name}?size=32` : null;
}
function zoom(w) { return w.devicePixelRatio / (w.windowUtils?.screenPixelsPerCSSPixel || w.devicePixelRatio) || 1; }
function covered(win) { for (const p of win.document.querySelectorAll("menupopup, panel")) if (p.state === "open" || p.state === "showing") return true; return false; }

function dress(info) {
  try {
    info.tabNode.setAttribute("label", info.euTitle || info.euProgram || "window");
    if (info.euIcon) { info.tabNode.setAttribute("image", info.euIcon); try { info.tabNode.ownerDocument.getElementById("tabmail").setTabFavIcon?.(info, info.euIcon); } catch (e) {} }
  } catch (e) {}
}

/** Window [d] held under [k] becomes a tab of [win] (at strip place [index], else at the end). */
function holdInTab(win, k, d, { index = null, select = true } = {}) {
  const tabmail = tabmailOf(win);
  const before = tabmail.tabInfo.length;
  // a page of its own for each (Thunderbird switches to an open content tab of the same address instead of opening one: a
  // second window brought in took the first one's tab, which was left held with no tab; seen 2026-12-02)
  const r = tabmail.openTab("contentTab", { url: "about:blank?eu-window=" + k.slice(0, 12), background: !select });
  const info = (r && r.tabNode ? r : null) || (tabmail.tabInfo.length > before ? tabmail.tabInfo.at(-1) : null);
  if (!info) { shellAsk({ op: "drop", key: k }); return null; }
  info.euWindowKey = k;
  info.euTitle = title(d.title) || title(d.program);
  info.euProgram = title(d.program);
  info.euIcon = iconUrl(d.icon);
  dress(info);
  if (index != null) try { tabmail.moveTabTo(info, Math.max(1, Math.min(index, tabmail.tabInfo.length - 1))); } catch (e) {}
  if (select) tabmail.switchToTab(info);
  place(true);
  return info;
}

export async function bringIn(win, d) {
  const k = key();
  const a = await shellAsk({ op: "adopt", key: k, id: d.id });
  if (!a?.ok) return null;
  return holdInTab(win, k, a);
}

// ── where each window stands ───────────────────────────────────────────────────────────────────────
let placing = 0;
function place(focus = false) {
  const n = ++placing;
  for (const [w, info] of held()) {
    const box = w.document.getElementById("tabpanelcontainer");
    if (!box) continue;
    const r = box.getBoundingClientRect(), z = zoom(w), at = v => Math.max(0, Math.round(v * z));
    const shown = tabmailOf(w).currentTabInfo === info && !covered(w) && w.windowState !== w.STATE_MINIMIZED && !dragged.has(info);
    const a = { op: "host", key: info.euWindowKey, window: 0, title: w.document.title, left: at(r.left), top: at(r.top), right: at(w.innerWidth - r.right), bottom: at(w.innerHeight - r.bottom), shown, focus: shown && focus };
    shellAsk(a);
    setTimeout(() => { if (n === placing) shellAsk(Object.assign({}, a, { title: w.document.title, focus: false })); }, 400);
  }
  strips();
}

// ── the strip, for a window dragged over it ─────────────────────────────────────────────────────────
let stripsBusy = 0;
function strips() {
  const n = ++stripsBusy;
  const tell = () => {
    for (const w of windows()) {
      const strip = w.document.getElementById("tabs-toolbar") || w.document.getElementById("tabmail-tabs");
      if (!strip) continue;
      w.__euStrip ||= key().slice(0, 20);
      const r = strip.getBoundingClientRect(), z = zoom(w);
      if (r.width < 10 || r.height < 4) { shellAsk({ op: "strip", sid: w.__euStrip, gone: true }); continue; }
      shellAsk({ op: "strip", sid: w.__euStrip, window: 0, title: w.document.title, x: Math.max(0, Math.round(r.left * z)), y: Math.max(0, Math.round(r.top * z)), w: Math.round(r.width * z), h: Math.round(r.height * z) });
    }
  };
  tell();
  setTimeout(() => { if (n === stripsBusy) tell(); }, 450);
}
function windowOfStrip(sid) { return windows().find(w => w.__euStrip === sid) || null; }
function tabNodes(win) { return tabmailOf(win)?.tabInfo.map(i => i.tabNode).filter(Boolean) || []; }
function indexAt(win, x) {
  const els = tabNodes(win);
  for (let i = 0; i < els.length; i++) { const r = els[i].getBoundingClientRect(); if (x < r.left + r.width / 2) return i; }
  return els.length;
}
/** Where it would go: an amber line at that edge of a tab (the family's accent). */
function showMark(win, x) {
  hideMark(win);
  const els = tabNodes(win), n = indexAt(win, x);
  const t = n < els.length ? els[n] : els.at(-1);
  if (!t) return;
  t.style.boxShadow = n < els.length ? "inset 3px 0 0 #FBB82E" : "inset -3px 0 0 #FBB82E";
  win.__euMarked = t;
}
function hideMark(win) { if (win.__euMarked) { win.__euMarked.style.boxShadow = ""; win.__euMarked = null; } }

async function heard(o) {
  switch (o.act) {
    case "winhover": { const w = windowOfStrip(o.sid); if (!w) return; if (o.out) hideMark(w); else showMark(w, (o.x || 0) / zoom(w)); return; }
    case "windrop": {
      const w = windowOfStrip(o.sid); if (!w) return;
      hideMark(w);
      const n = indexAt(w, (o.x || 0) / zoom(w));
      const a = await shellAsk({ op: "claim", key: String(o.key || "") });
      if (a?.ok) holdInTab(w, a.key, a, { index: n });
      return;
    }
    case "winout": { const it = byKey(String(o.key || "")); if (it) letGo(it[0], it[1]); return; }
    case "winwant": { const it = byKey(String(o.key || "")); if (!it) return; tabmailOf(it[0]).switchToTab(it[1]); place(true); return; }
  }
}

function letGo(win, info) {
  info.euWindowLetGo = true;
  info.euWindowKey = null;
  // (not kept for Ctrl+Shift+T, Thunderbird's "reopen closed tab": the window has gone or is its own again, and what would
  // come back is this tab's empty page, a wrong thing in the window's name; docs/SHARED_TABS.md §30)
  try { realClose.get(win)?.(info, true); } catch (e) { report("close tab", e); }
}
/** TEST ONLY (ui_selftest.js): a window's tab let go, as when its window has closed. */
export const _letGo = letGo;
function giveBack(win, info, pointer = false) {
  const k = info.euWindowKey;
  if (!k) return;
  shellAsk({ op: "drop", key: k, pointer });
  letGo(win, info);
}

async function look() {
  for (const [w, info] of held()) {
    if (info.euWindowClosing) continue;
    const a = await shellAsk({ op: "adopted", key: info.euWindowKey });
    if (a && !a.ok && a.error === "no page") { letGo(w, info); continue; }
    if (!a?.ok) continue;
    if (!a.alive) { letGo(w, info); continue; }
    const t = title(a.title);
    if (t && t !== info.euTitle) { info.euTitle = t; dress(info); }
  }
  strips();
}

/** Its tab closed: the window is asked to close as its own ✕ asks; the tab goes once it has gone. */
async function closeWindowOf(win, info) { await closeAndWait(win, info); }

/**
 * [info]'s window asked to close as its own ✕ asks (its tab chosen, eumail's window in front) and waited for: true once it
 * has gone, false when it stays. Its question, as eubrowser waits for it (EubrowserWindows closeAndWait, §25): one in a
 * window of its own (eushell 5 `asking`) as long as it is open, then 1.5 s; one drawn inside the program's window while its
 * tab stays the one chosen, up to a minute. Asked again meanwhile: asked again. Also how eumail's window closing closes
 * what it holds.
 */
async function closeAndWait(win, info) {
  const k = info.euWindowKey;
  if (!k) return true;
  if (info.euWindowClosing) { shellAsk({ op: "close", key: k }); while (info.euWindowKey && info.euWindowClosing) await sleep(150); return !info.euWindowKey; }
  tabmailOf(win).switchToTab(info);
  try { win.focus(); } catch (e) {}
  place(true);
  const a = await shellAsk({ op: "close", key: k });
  if (!a?.ok) { if (a?.error === "unknown" || !a) giveBack(win, info); else letGo(win, info); return true; }
  if (a.gone) { letGo(win, info); return true; }
  info.euWindowClosing = true;
  let asked = false, quiet = Date.now();
  while (info.euWindowKey) {
    await sleep(150);
    const s = await shellAsk({ op: "adopted", key: k });
    if (s?.ok && !s.alive || s && !s.ok && s.error === "no page") { letGo(win, info); return true; }
    if (s?.asking) { asked = true; quiet = Date.now(); continue; }
    if (asked ? Date.now() - quiet > 1500 : tabmailOf(win).currentTabInfo !== info || Date.now() - quiet > 60000) break;
  }
  info.euWindowClosing = false;
  return !info.euWindowKey;
}

/** The tabs holding a window in [wins] (all main windows when null): [win, info]. A closing window is looked in by name. */
function heldIn(wins = null) {
  const all = [];
  for (const w of wins || windows()) for (const i of tabmailOf(w)?.tabInfo || []) if (i.euWindowKey) all.push([w, i]);
  return all;
}

/** Each in turn, until one stays: false then. */
async function closeFirst(wins) {
  for (const [w, i] of heldIn(wins)) if (!(await closeAndWait(w, i))) return false;
  return true;
}

/** A closing that could not wait (eumail ending by another way): each said `ending` and asked to close; eushell keeps it
 *  out of sight while it closes once eumail's window or line has gone, and shows it with its question if it asks one. */
function endAll(wins = null) {
  return Promise.all(heldIn(wins).map(async ([, i]) => {
    const k = i.euWindowKey;
    i.euWindowKey = null;
    await shellAsk({ op: "ending", key: k });
    await shellAsk({ op: "close", key: k });
  }));
}

let quitting = false;
/**
 * CLOSING A WINDOW CLOSES WHAT IS IN IT (§25): [win]'s ✕ (the desktop's, or eumail's own button: both say `close`), and
 * Thunderbird's Quit (its own questions first: canQuitApplication), close the windows held first, waiting for them.
 */
function closingWatch(win) {
  win.addEventListener("close", e => {
    // already closing what it holds: the window waited for is asked again
    if (win.__euClosing) { e.preventDefault(); for (const [w, i] of heldIn([win])) if (i.euWindowClosing) closeAndWait(w, i); return; }
    if (e.defaultPrevented || !heldIn([win]).length) return;
    e.preventDefault();
    win.__euClosing = true;
    closeFirst([win]).then(ok => { win.__euClosing = false; if (ok) win.close(); }, er => { win.__euClosing = false; report("close", er); });
  });
  const tbQuit = win.goQuitApplication;
  if (typeof tbQuit === "function") {
    win.goQuitApplication = function (...args) {
      if (quitting) return false;
      if (!heldIn().length) return tbQuit.apply(win, args);
      if (typeof win.canQuitApplication === "function" && !win.canQuitApplication()) return false;
      quitting = true;
      closeFirst(null).then(ok => { quitting = false; if (ok) Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit); }, er => { quitting = false; report("quit", er); });
      return true;
    };
  }
}

// ── its tab dragged out of the strip ─────────────────────────────────────────────────────────────────
const dragged = new Set();
const handling = new WeakSet();
async function droppedOutside(win, info, u) {
  if (handling.has(info)) return;
  handling.add(info);
  dragged.delete(info);
  const there = u?.app;
  if (there && there !== "eumail") {
    const k = info.euWindowKey;
    const p = await shellAsk({ op: "pass", key: k });
    const sock = Services.env.get("XDG_RUNTIME_DIR") + "/eu/" + (there === "eumail" ? "eumail-tabs.sock" : there + ".sock");
    if (p?.ok && await offer(sock, { op: "tab", v: 1, act: "offer", drag: JSON.stringify({ v: 1, owner: "window", tab: "w-" + k.slice(0, 16), ticket: p.ticket }) })) { letGo(win, info); return; }
    handling.delete(info);
    place();
    return;
  }
  if (!there) giveBack(win, info, true); else { handling.delete(info); place(); }
}
/** One question to a family app's door; true when it answered yes. */
function offer(path, o) {
  return new Promise(done => {
    try {
      const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(path);
      if (!f.exists()) { done(false); return; }
      const t = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService).createUnixDomainTransport(f);
      const out = t.openOutputStream(0, 0, 0), input = t.openInputStream(0, 0, 0).QueryInterface(Ci.nsIAsyncInputStream);
      const bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream); bin.setInputStream(input);
      const s = JSON.stringify(o).replace(/[\u007f-￿]/g, c => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0")) + "\n";
      out.write(s, s.length);
      const buf = [];
      const end = v => { try { t.close(Cr.NS_OK); } catch (e) {} done(v); };
      setTimeout(() => end(false), 5000);
      const wait = () => input.asyncWait({ onInputStreamReady: () => {
        try {
          const n = input.available(); if (!n) { end(false); return; }
          for (const b of bin.readByteArray(n)) { if (b === 10) { let a = null; try { a = JSON.parse(new TextDecoder().decode(new Uint8Array(buf))); } catch (e) {} end(!!a?.ok); return; } buf.push(b); }
          wait();
        } catch (e) { end(false); }
      } }, 0, 0, Services.tm.mainThread);
      wait();
    } catch (e) { done(false); }
  });
}

// ── the menus ────────────────────────────────────────────────────────────────────────────────────
async function fill(win, popup) {
  const doc = win.document;
  while (popup.firstChild) popup.firstChild.remove();
  const a = await shellAsk({ op: "others" });
  const item = (label, f, icon) => {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", label);
    if (icon) { m.setAttribute("image", icon); m.classList.add("menuitem-iconic"); }
    if (f) m.addEventListener("command", f); else m.setAttribute("disabled", "true");
    popup.appendChild(m);
  };
  if (!a?.ok) { item("Needs eushell, the family's GNOME extension", null); return; }
  const list = (a.windows || []).filter(d => !d.guest);
  if (!list.length) { item("No other program's window is open", null); return; }
  for (const d of list) item(`${title(d.title) || d.program}${d.program && d.program !== d.title ? " (" + title(d.program) + ")" : ""}`, () => bringIn(win, d).catch(e => report("bring in", e)), iconUrl(d.icon));
}

const realClose = new WeakMap();
const ready = new WeakSet();
/** Each main window (EumailTabs.attach calls this for every one). */
export function attach(win) {
  if (win.closed || ready.has(win)) return;
  const doc = win.document, tabmail = tabmailOf(win);
  if (!tabmail) return;
  ready.add(win);
  // its tab closed: the window asked to close; Thunderbird's own tear-off never takes it into a window of eumail's
  const close = tabmail.closeTab.bind(tabmail);
  realClose.set(win, close);
  tabmail.closeTab = function (x, ...rest) {
    let info = null;
    try { info = this._getTabContextForTabbyThing(x ?? this.currentTabInfo, false)[1]; } catch (e) {}
    if (info?.euWindowKey && !info.euWindowLetGo) { closeWindowOf(win, info).catch(e => report("close", e)); return; }
    return close(x, ...rest);
  };
  const tear = typeof tabmail.replaceTabWithWindow === "function" ? tabmail.replaceTabWithWindow.bind(tabmail) : null;
  if (tear) tabmail.replaceTabWithWindow = function (x, ...rest) {
    let info = null;
    try { info = this._getTabContextForTabbyThing(x, false)[1]; } catch (e) {}
    if (info?.euWindowKey) { shellAsk({ op: "under" }).then(u => u?.app === "eumail" ? place() : droppedOutside(win, info, u)); return null; }
    return tear(x, ...rest);
  };
  const setTitle = typeof tabmail.setTabTitle === "function" ? tabmail.setTabTitle.bind(tabmail) : null;
  if (setTitle) tabmail.setTabTitle = function (x, ...rest) { const r = setTitle(x, ...rest); try { const info = this._getTabContextForTabbyThing(x ?? this.currentTabInfo, false)[1]; if (info?.euWindowKey) dress(info); } catch (e) {} return r; };
  try { tabmail.registerTabMonitor({ monitorName: "euWindows", onTabSwitched: () => place(!!tabmail.currentTabInfo?.euWindowKey), onTabTitleChanged: info => { if (info?.euWindowKey) dress(info); }, onTabOpened() {}, onTabClosing() {}, onTabPersist() {}, onTabRestored() {} }); } catch (e) { report("tab monitor", e); }
  const later = () => setTimeout(() => place(), 0);
  for (const ev of ["resize", "sizemodechange", "activate"]) win.addEventListener(ev, later);
  doc.addEventListener("popupshown", e => { if (e.target.localName !== "tooltip") later(); }, true);
  doc.addEventListener("popuphidden", e => { if (e.target.localName !== "tooltip") later(); }, true);
  // the tab's menu: "Give the window back", "Bring a window in"
  const menu = doc.getElementById("tabContextMenu");
  if (menu) {
    const back = doc.createXULElement("menuitem");
    back.setAttribute("label", "Give the window back");
    const sub = doc.createXULElement("menu"); sub.setAttribute("label", "Bring a window in");
    const pop = doc.createXULElement("menupopup"); sub.appendChild(pop);
    pop.addEventListener("popupshowing", e => { if (e.target === pop) fill(win, pop).catch(er => report("menu", er)); });
    menu.appendChild(back); menu.appendChild(sub);
    let ctx = null;
    menu.addEventListener("popupshowing", e => {
      if (e.target !== menu) return;
      const node = menu.triggerNode?.closest?.("tab");
      ctx = node ? infoOfNode(win, node) : null;
      back.hidden = !ctx?.euWindowKey;
    });
    back.addEventListener("command", () => { if (ctx?.euWindowKey) giveBack(win, ctx); });
  }
  // the +'s right click: the windows to bring in
  const plus = doc.getElementById("eumail-newtab-button");
  if (plus) {
    const pop = doc.createXULElement("menupopup"); pop.id = "eumail-window-in";
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(pop);
    plus.addEventListener("contextmenu", e => { e.preventDefault(); fill(win, pop).catch(er => report("menu", er)); pop.openPopup(plus, "after_start"); });
  }
  // its tab dragged out: let go over nothing of the family, its own window again; over another family app, a tab there
  const strip = doc.getElementById("tabmail-tabs");
  if (strip) {
    let mine = null;
    strip.addEventListener("dragstart", e => {
      const node = (e.target?.nodeType === 1 ? e.target : e.target?.parentElement)?.closest?.("tab");
      const info = node && infoOfNode(win, node);
      if (!info?.euWindowKey) return;
      const m = mine = { info, done: false };
      dragged.add(info); place();
      (async () => {
        await sleep(300);
        for (let i = 0; i < 600 && mine === m && !m.done; i++) {
          const u = await shellAsk({ op: "under" });
          if (!u || u.button !== false) { await sleep(120); continue; }
          await sleep(400);
          if (m.done || mine !== m || u.app === "eumail") { dragged.delete(info); place(); return; }
          m.done = true;
          try { Cc["@mozilla.org/widget/dragservice;1"].getService(Ci.nsIDragService).getCurrentSession?.(win)?.endDragSession?.(true); } catch (er) {}
          droppedOutside(win, info, u).catch(er => report("drag out", er));
          return;
        }
      })().catch(er => report("drag watch", er));
    }, true);
    strip.addEventListener("dragend", e => {
      const m = mine; mine = null;
      if (!m) return;
      if (m.done) { e.stopImmediatePropagation(); return; }
      m.done = true;
      const dt = e.dataTransfer;
      if (!dt || dt.dropEffect !== "none" || dt.mozUserCancelled) { dragged.delete(m.info); place(); return; }
      e.stopImmediatePropagation();
      shellAsk({ op: "under" }).then(u => { if (u?.app === "eumail") { dragged.delete(m.info); place(); return; } droppedOutside(win, m.info, u); });
    }, true);
  }
  closingWatch(win);
  // gone by a way that never waited: what it still holds is said `ending` and asked to close (§25)
  win.addEventListener("unload", () => { endAll([win]); if (win.__euStrip) shellAsk({ op: "strip", sid: win.__euStrip, gone: true }); });
  strips();
}

/** Another family app hands one over ({owner: "window", ticket}): claimed, a tab of the main window. */
export async function takeOffered(d) {
  if (typeof d?.ticket !== "string") return false;
  const a = await shellAsk({ op: "claim", ticket: d.ticket });
  if (!a?.ok) return false;
  const w = Services.wm.getMostRecentWindow("mail:3pane");
  if (!w) { shellAsk({ op: "drop", key: a.key }); return false; }
  holdInTab(w, a.key, a);
  return true;
}

let started = false;
export function init() {
  if (started) return;
  started = true;
  onShell(o => { heard(o).catch(e => report("heard", e)); });
  setInterval(() => { look().catch(e => report("look", e)); }, 2000);
  // eumail quitting by any way: what is still held closes too, said before eumail ends (§25)
  Services.obs.addObserver(() => {
    let done = false;
    endAll(null).finally(() => { done = true; });
    const until = Date.now() + 1500;
    setTimeout(() => {}, 1600);
    try { Services.tm.spinEventLoopUntil("eumail: closing the windows it held", () => done || Date.now() > until); } catch (e) { report("waiting", e); }
  }, "quit-application-granted");
}
