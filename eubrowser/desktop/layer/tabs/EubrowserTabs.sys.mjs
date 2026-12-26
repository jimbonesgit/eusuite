/* eumail AS A TAB OF eubrowser (Jim, 2026-11-29: "would like to be able to pin it to my eubrowser
   so i can keep workflow that came from gmail but then its locally available and has all the
   great thunderbird/eumail features"; and: "can be pinned or not pinned like normal firefox tabs,
   just can be a tab in eubrowser"; docs/SHARED_TABS.md §12).

   It is the real eumail: Thunderbird with eumail's layer, its own program, profile and window.
   Its tab here is an ordinary tab showing about:eumail, a page of eubrowser's own (privileged,
   never reachable by a web page: about:eumail has no "safe for web content" flag): pinned or not,
   moved, dragged to another window, as any tab. While it is the tab open, eumail's main window is
   laid over the page area of the window the tab is in by eushell (the family's GNOME extension)
   and takes the keyboard; another tab, a menu or the address bar's list, and it steps aside.
   The tab closed, or eubrowser gone: eumail's window is its own again, where it was. eubrowser
   never sees eumail's mails and eumail never sees a page.

   ONE ROW OF TABS (Jim, 2026-12-01: "shouldnt have its own tab row in addition"): each of eumail's own
   (Thunderbird's) tabs is a tab here, all of them about:eumail showing the one eumail window (`mirror`;
   eumail hides its strip while lent here). Choosing one has eumail switch to that tab, closing one closes
   it there, "New eumail tab" (a tab's menu) opens one there; eumail says every change of its tabs.
   CLOSED HERE, CLOSED (Jim: "if i close eumail tab and none others open it means i wanted eumail fully
   closed"): closing eumail's last tab here closes eumail; so does closing the window it is in, or quitting
   eubrowser (CLOSING A WINDOW CLOSES WHAT IS IN IT, §25, Jim 2026-12-02); eubrowser crashing gives eumail
   its own window back, as before.
   THE ORB: something new in eumail while it is lent here (a new mail) puts the family's orb on its tab until
   the person chooses one of its tabs (eubrowser-chrome.css, `eu-badge`).

   Words (one JSON line each way, on connections kept open while the tab is there):
     eumail   $XDG_RUNTIME_DIR/eu/eumail-tabs.sock   {op:"tab", act:"lend"|"back"|"pick"|"shut"|"new"}  (EumailTabs.sys.mjs)
     eushell  $XDG_RUNTIME_DIR/eu/eushell.sock       {op:"host", key, title, left, top, right, bottom, shown, focus}
   Firefox's own session keeps the tab, pinned or not; eumail is started when the tab is opened
   while it is not running. Inert until the person opens it (Tools / a tab's menu: "Open eumail in a tab"). */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { FileUtils } from "resource://gre/modules/FileUtils.sys.mjs";

const PAGE = "about:eumail";
const RUN = Services.env.get("XDG_RUNTIME_DIR");
let started = false;
let mail = null;      // the line to eumail, while a tab of it is open here: { line, key }
let shellLine = null;
let host = null;      // the window and tab that hold eumail now
let starting = false;

function title(s) { return String(s || "").replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, 60); }
function report(what, e) { console.error("eubrowser tabs: " + what, e); }

function file(name) {
  if (!RUN) return null;
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  f.initWithPath(RUN); f.append("eu"); f.append(name);
  return f;
}

function ascii(o) { return JSON.stringify(o).replace(/[\u007f-￿]/g, c => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0")) + "\n"; }

export class Line {
  constructor(f, onEnd) {
    this.t = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService).createUnixDomainTransport(f);
    this.out = this.t.openOutputStream(0, 0, 0);
    this.in = this.t.openInputStream(0, 0, 0).QueryInterface(Ci.nsIAsyncInputStream);
    this.bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream);
    this.bin.setInputStream(this.in);
    this.buf = []; this.waiting = []; this.onEnd = onEnd; this.ended = false; this.onPush = null;
    this.wait();
  }
  wait() {
    this.in.asyncWait({
      onInputStreamReady: () => {
        try {
          const n = this.in.available();
          if (n === 0) throw new Error("closed");
          for (const b of this.bin.readByteArray(n)) {
            if (b !== 10) { if (this.buf.length < 65536) this.buf.push(b); continue; }
            let o = null; try { o = JSON.parse(new TextDecoder().decode(new Uint8Array(this.buf))); } catch (e) {}
            this.buf = [];
            if (o && o.act && !("ok" in o)) { try { this.onPush?.(o); } catch (e) { report("push", e); } }
            else this.waiting.shift()?.(o);
          }
          this.wait();
        } catch (e) { this.end(); }
      },
    }, 0, 0, Services.tm.mainThread);
  }
  ask(o) {
    return new Promise(done => {
      if (this.ended) { done(null); return; }
      this.waiting.push(done);
      try { const s = ascii(o); this.out.write(s, s.length); } catch (e) { this.end(); }
    });
  }
  end() {
    if (this.ended) return;
    this.ended = true;
    try { this.t.close(Cr.NS_OK); } catch (e) {}
    while (this.waiting.length) this.waiting.shift()(null);
    try { this.onEnd?.(); } catch (e) { report("end", e); }
  }
}

// ── CLOSING A WINDOW CLOSES WHAT IS IN IT (§25): what is still on its way when eubrowser quits is waited for ──────
const closingNow = new Set();
/** [p] is a closing said to an app or to eushell; eubrowser quitting waits for it a moment (EubrowserClose). */
export function track(p) { const q = Promise.resolve(p).catch(() => {}).finally(() => closingNow.delete(q)); closingNow.add(q); return q; }
export function stillClosing() { return closingNow.size > 0; }

/**
 * eubrowser windows [wins] (all when null) are about to close on purpose: eushell is told now, while they are still on
 * screen, that eumail's page is ending when it would be left without a tab here, so eumail's window is never seen at its
 * own place for a moment between eubrowser's window going and eumail closing (§25). The line's write is at once.
 */
export function endingIn(wins = null) {
  const m = mail;
  if (!m || !onlyIn(wins)) return;
  shell({ op: "ending", key: m.key });
}

/** eumail's tabs here are all in [wins] (all windows when null): closing those leaves eumail without a tab here. */
function onlyIn(wins) {
  const all = [];
  for (const w of Services.wm.getEnumerator("navigator:browser")) for (const t of w.gBrowser?.tabs || []) if (!t.closing && (isOurs(t) || (away(t) && t.hasAttribute("eu-sub")))) all.push(w);
  return all.length > 0 && !all.some(w => wins && !wins.includes(w) && !w.closed);
}

/** [wins] close on purpose, still on screen: eumail closes with them when they hold all its tabs here (§25). */
export function closeEumailIn(wins) { return mail && onlyIn(wins) ? track(released(true, null, true)) : Promise.resolve(); }

/** eubrowser quits: eumail, lent here, closes with it (as closing its last tab here would). */
export function closeEumail() { return track(released(true, null, true)); }

export function shell(ask) {
  if (!shellLine || shellLine.ended) {
    const f = file("eushell.sock");
    if (!f?.exists()) return Promise.resolve(null);
    shellLine = new Line(f, () => { shellLine = null; });
    // what eushell says unasked (a window moved over a strip, let go there, pulled out of its tab: EubrowserWindows)
    shellLine.onPush = o => { for (const f of shellHeard) try { f(o); } catch (e) { report("eushell said", e); } };
    shellLine.ask({ op: "hello" }).then(a => { shellVersion = a?.version | 0; }, () => {});
  }
  return shellLine.ask(ask);
}
// eushell's version: 7 and later draw eubrowser's own menus above a page laid in a tab (MENUS OVER THE PAGE)
let shellVersion = 0;
const shellHeard = new Set();
/** [f] hears every line eushell says unasked on eubrowser's line to it. */
export function onShell(f) { shellHeard.add(f); }

const isOurs = tab => !away(tab) && (tab?.linkedBrowser?.currentURI?.spec === PAGE || tab?.getAttribute?.("eubrowser-eumail") === "true" || formerGuest(tab, tab?.linkedBrowser?.currentURI?.spec) || restoredOurs(tab));

/**
 * AN APP TAB IS A PAGE LIKE ANY OTHER (Jim, 2026-12-01: "your programs are websites like any other and smooth navigation
 * all around"). The address bar stays, saying the app's name; an address typed there loads in that same tab, leaving
 * eumail as a site is left, and Back comes back to it. While the tab shows that other page it is AWAY: eumail is not laid
 * over it, but the tab keeps the eumail tab it stands for (`eu-sub`), so no second one is made for it and Back finds it.
 */
export function away(tab) {
  if (!tab?.linkedBrowser || tab.hasAttribute?.("pending")) return false;
  const u = tab.linkedBrowser.currentURI?.spec || "";
  return !(u === PAGE || u === "about:blank" || u.startsWith("about:eutab") || u.startsWith("about:euwindow"));
}

/**
 * ONE WAY IN AFTER A RESTART (Jim, 2026-12-01: "a pinned eumail tab shows only 'eumail is shown here from eumail'").
 * eumail dragged in (or moved in with "Move to") is the family's guest page, about:eutab?owner=eumail, under a lease
 * that lives only as long as this run. Firefox 161 keeps no tab attributes in its session (persistTabAttribute is
 * gone), so after a restart that tab is known by its address alone, and its lease is gone. Such a tab (an about:eutab
 * of eumail's that is no live guest: a live guest wears `eu-guest-owner`, which no restored tab has) is eumail's tab
 * here: it is turned into about:eumail when its page loads (eutab.js), and eumail is asked for as for any about:eumail
 * tab, started when it isn't running, taken from its own window when it is.
 */
export function formerGuest(tab, url) {
  return !!tab && !tab.hasAttribute?.("eu-guest-owner") && /^about:eutab\?(?:[^#]*&)?owner=eumail(?:[&#]|$)/.test(String(url || ""));
}

/** A tab Firefox's session brought back and has not loaded yet: its page is known only to the session. */
function restoredOurs(tab) {
  if (!tab?.hasAttribute?.("pending")) return false;
  try {
    const st = JSON.parse(tab.ownerDocument.defaultView.SessionStore.getTabState(tab));
    const e = st.entries?.[(st.index || st.entries.length) - 1];
    if (e?.url !== PAGE && !formerGuest(tab, e?.url)) return false;
    tab.setAttribute("eubrowser-eumail", "true");
    return true;
  } catch (e) { return false; }
}
function ourTabs() {
  const all = [];
  for (const w of Services.wm.getEnumerator("navigator:browser")) if (!w.closed) for (const t of w.gBrowser?.tabs || []) if (isOurs(t) && !t.closing) all.push([w, t]);
  return all;
}
/** ourTabs, and those AWAY on another page that still stand for one of eumail's tabs (in strip order). */
function memberTabs() {
  const all = [];
  for (const w of Services.wm.getEnumerator("navigator:browser")) if (!w.closed) for (const t of w.gBrowser?.tabs || []) if (!t.closing && (isOurs(t) || (away(t) && t.hasAttribute("eu-sub") && t.getAttribute("eubrowser-eumail") === "true"))) all.push(t);
  return all;
}

/** What the page says: the line it shows and whether eumail is shown. */
const state = { says: "", shown: false };
function tell(says) { state.says = says; for (const [, t] of ourTabs()) try { t.linkedBrowser.contentWindow?.eubrowserEumail?.(state); } catch (e) {} }

function launcher() {
  const home = Services.env.get("HOME");
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  f.initWithPath(home + "/.local/bin/eumail");
  return f.exists() ? f : null;
}

/** The line to eumail, started when it is not running; null when it can't be had. One at a time. */
let connecting = null;
function connect() {
  if (mail && !mail.line.ended) return Promise.resolve(mail);
  connecting ??= reach().finally(() => { connecting = null; });
  return connecting;
}

async function reach() {
  const f = file("eumail-tabs.sock");
  if (!f?.exists() || !(await probe(f))) {
    const bin = launcher();
    if (!bin) { tell("eumail isn't installed here."); return null; }
    if (!starting) {
      starting = true;
      tell("Opening eumail…");
      try { const p = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess); p.init(bin); p.run(false, ["--eu-tab=eubrowser"], 1); } catch (e) { report("start", e); }
    }
    for (let i = 0; i < 60 && !(f.exists() && await probe(f)); i++) await sleep(500);
    starting = false;
    if (!f.exists()) { tell("eumail didn't open."); return null; }
  }
  const line = new Line(f, () => { if (mail?.line === line) { mail = null; tell("eumail is closed. Open it again with the button, or by choosing this tab again."); place(); } });
  line.onPush = o => {
    if (o.act === "closed") line.end();
    // (eumail says its tabs right after its yes, before this side has taken the yes in: the line is enough)
    if (o.act === "tabs" && !line.ended && Array.isArray(o.tabs)) mirrorHere(o.tabs);
    // the orb: on for something new, off once eumail says it is all read (§28; `on` false — an older eumail only said on)
    if (o.act === "badge" && !line.ended) { if (o.on === false) unwearOrb(ourTabs().map(([, t]) => t)); else wearOrb(ourTabs().map(([, t]) => t), state.shown); }
    // A LENT APP'S NOTIFICATION (docs/SHARED_TABS.md §19): eumail lives only as a tab here, so its new mail is told by
    // eubrowser, "eumail: …"; clicked, this window comes forward with eumail's tab chosen and eumail opens that mail
    if (o.act === "notify" && !line.ended) hostAlert("eumail", o.id, o.title, o.body, () => {
      const subs = memberTabs();
      const t = subs.find(x => x.getAttribute("eu-sub") === o.sub) || subs.find(x => x.hasAttribute("eu-sub-fixed")) || subs[0];
      if (t) { const w = t.ownerDocument.defaultView; w.gBrowser.selectedTab = t; raiseWindow(w); }
      if (mail?.line === line && !line.ended) line.ask({ op: "tab", act: "clicked", id: String(o.id || "") });
    });
    if (o.act === "unnotify") unAlert("eumail", o.id);
    // A LINK CLICKED IN A MAIL (§23): a tab of this window, right after eumail's; eumail is told whether it was taken
    if (o.act === "open" && !line.ended) {
      const said = took => { if (!line.ended) line.ask({ op: "tab", act: "opened", id: String(o.id || ""), ok: !!took }); };
      // a PDF handed over as a file (eumail's attachment): this browser's download and reader (openSaved)
      if (o.saved) openSaved(memberTabs(), o.saved, o.name).then(said, () => said(false));
      else said(openFor(memberTabs(), o.url, o.bg));
    }
    // eumail went into another family app's strip (dragged there, or its "Move to"): its tab here goes,
    // not asked back (choosing it again would take eumail away from where the person just put it)
    if (o.act === "moved") { if (mail?.line === line) mail = null; line.end(); for (const [w, t] of ourTabs()) try { w.gBrowser.removeTab(t); } catch (e) {} }
  };
  const a = await line.ask({ op: "tab", act: "lend", host: "eubrowser", mirror: true });
  if (!a?.ok) {
    line.end();
    tell(a?.error === "no eushell" || String(a?.error).startsWith("eushell")
      ? "eumail can be shown here only with eushell, the family's GNOME extension, turned on. Meanwhile it is in its own window."
      : a?.error === "elsewhere" ? "eumail is shown in another app's tab now." : "eumail didn't come.");
    return null;
  }
  mail = { line, key: a.key };
  tell("");
  return mail;
}

async function probe(f) {
  const l = new Line(f);
  const a = await Promise.race([l.ask({ op: "hello" }), sleep(1500).then(() => null)]);
  l.end();
  return !!a?.ok;
}

// (Timer.sys.mjs keeps its timers alive; a bare nsITimer nobody holds can be collected before it fires)
export function sleep(ms) { return new Promise(r => setTimeout(r, ms)); }

/** A menu or panel of eubrowser's is open over the page (asked of the window itself, so no count can go wrong). */
// Firefox's hover previews (a tab, a tab group, a tab note) are panels too, but only a glance: the page stays
// (2026-12-01: hovering eumail's tab hid eumail and showed the bare tab page behind it)
const GLANCES = new Set(["tab-preview-panel", "tabgroup-preview-panel", "tab-note-preview-panel"]);
// With eushell 7 a menu or panel (each its own window, drawn above the page by eushell) covers nothing: the page stays
// shown under it (2026-12-02: a right-click on the address bar blanked eumail's tab). An older eushell would draw the
// page over the menu, so there it is still put out of sight while one is open.
export function covered(win) {
  if (shellVersion >= 7) return false;
  for (const p of win.document.querySelectorAll("menupopup, panel")) if ((p.state === "open" || p.state === "showing") && !GLANCES.has(p.id)) return true;
  return false;
}

// ── where eumail stands ───────────────────────────────────────────────────────
// Our tab open in the window in front, nothing of eubrowser's over the page (a menu, a panel, the
// address bar's list): eumail over the page area, and it takes the keyboard when the person just
// chose its tab. Otherwise out of sight. Asked again on every change; eushell keeps it in place
// as the window moves.
let busy = 0;
async function place(focus = false) {
  const m = mail;
  if (!m || m.line.ended) { state.shown = false; return; }
  // the window in front whose open tab is ours (another window in front with another tab hides nothing of it)
  const front = Services.wm.getMostRecentWindow("navigator:browser");
  let win = front;
  if (!isOurs(front?.gBrowser?.selectedTab)) for (const w of Services.wm.getEnumerator("navigator:browser")) if (isOurs(w.gBrowser?.selectedTab) && w.windowState !== w.STATE_MINIMIZED) win = w;
  const tab = win?.gBrowser?.selectedTab;
  const shown = !!(tab && isOurs(tab) && !covered(win) && !win.gURLBar?.view?.isOpen && win.windowState !== win.STATE_MINIMIZED);
  if (shown) host = { win, tab };
  const w = (shown ? win : host?.win) || win;
  if (!w) return;
  const r = w.gBrowser.tabpanels.getBoundingClientRect();
  const z = w.devicePixelRatio / (w.windowUtils?.screenPixelsPerCSSPixel || w.devicePixelRatio) || 1;
  const at = v => Math.max(0, Math.round(v * z));
  const ask = {
    op: "host", key: m.key, window: 0, title: w.document.title,
    left: at(r.left), top: at(r.top), right: at(w.innerWidth - r.right), bottom: at(w.innerHeight - r.bottom),
    shown, focus: shown && focus,
  };
  state.shown = shown;
  const n = ++busy;
  const a = await shell(ask);
  if (!a?.ok && shown) tell("eushell, the family's GNOME extension, isn't answering: eumail stays in its own window.");
  // a window's title follows its tab a moment later: asked once more, so eushell finds the window by it
  if (n === busy) sleep(400).then(() => { if (n === busy && mail === m) shell(Object.assign({}, ask, { title: w.document.title, focus: false })); });
}

// ── opening and closing ───────────────────────────────────────────────────────
/** "Open eumail in a tab": an ordinary tab where a new tab goes; eumail has one window, so one tab: one already open comes forward. */
export async function openHere(win) {
  let [w, tab] = ourTabs()[0] || [win, null];
  if (!tab) {
    tab = win.gBrowser.addTrustedTab(PAGE, { inBackground: true });
    tab.setAttribute("eubrowser-eumail", "true");   // ours before its page has loaded
  }
  w.gBrowser.selectedTab = tab;
  w.focus();
  if (await connect()) place(true);
}

/** A tab of eumail's closed here (not moved to another window). Others still here: that one of eumail's tabs closes
 *  there. The last: [closed] by the person, eumail closes (CLOSED HERE, CLOSED); its window gone (closed, or
 *  eubrowser quitting), eumail's own window again, where it was. */
async function released(closed = false, tab = null, all = false) {
  if (!all && memberTabs().length) {
    const sub = tab?.getAttribute("eu-sub");
    if (closed && sub && tab.getAttribute("eu-sub-gone") !== "true" && mail && !mail.line.ended) mail.line.ask({ op: "tab", act: "shut", sub });
    return;
  }
  const m = mail;
  mail = null;
  // closed on purpose: eushell is told first, so eumail's window is never seen on its way out (§25)
  if (m && closed) await shell({ op: "ending", key: m.key });
  if (m && !m.line.ended) { await m.line.ask({ op: "tab", act: "back", close: closed }); m.line.end(); }
  // and what this side asked of eushell under that key, whatever was still on its way
  if (m) shell({ op: "drop", key: m.key });
}

// ── one row of tabs: eumail's tabs as tabs here (ONE ROW OF TABS, at the top) ─────────────
let picked = 0;   // when the person last chose one of them here (eumail's own word about which is open waits a moment)

/**
 * THE FAMILY'S MIRROR, for any owner that tells its own tabs ({id, title, on, fixed}): [members] are this owner's
 * tabs here (in strip order), each standing for one of the owner's tabs by its `eu-sub`. Each of the owner's tabs
 * gets one (a member without one takes the next; the one in view takes the owner's open tab); one more is made by
 * [make](ref, "after"|"before") beside its neighbour's; a member left over goes ([remove]); titles by [title].
 * The first of the owner's tabs that never closes is `eu-sub-fixed` (no ✕) while others are open.
 * Returns the member standing for the owner's open tab.
 *
 * THE OWNER CLOSED THE TAB THAT WAS OPEN HERE (2026-12-14; eumail's composer written in a tab, and Send, which closes
 * that tab there): the member left over is the tab in view, and Firefox, asked to remove the tab in view, chooses its
 * neighbour itself, the one to the right first: whatever site stood there, so the person was put out of the app by
 * the app's own doing and its page went out of sight. The owner's open tab is chosen here first (another of its tabs
 * in that window when that one is in another); only then is the left-over member removed. A tab the PERSON closes
 * here is Firefox's own to follow, as ever (it is closing already and no member).
 */
export function mirror(members, subs, { make, title, remove }) {
  if (!subs.length) return null;
  const ids = new Set(subs.map(s => s.id));
  const by = new Map(), free = [];
  for (const t of members) { const id = t.getAttribute("eu-sub"); if (id && ids.has(id) && !by.has(id)) by.set(id, t); else free.push(t); }
  const left = subs.filter(s => !by.has(s.id));
  const on = left.find(s => s.on);
  if (on && free.some(t => t.selected)) { left.splice(left.indexOf(on), 1); left.unshift(on); free.sort((a, b) => (b.selected ? 1 : 0) - (a.selected ? 1 : 0)); }
  const over = [];
  for (const t of free) {
    const s = left.shift();
    if (s) { t.setAttribute("eu-sub", s.id); by.set(s.id, t); }
    else over.push(t);
  }
  subs.forEach((s, i) => {
    if (by.has(s.id)) return;
    let ref = null, where = "after";
    for (let j = i - 1; j >= 0 && !ref; j--) ref = by.get(subs[j].id) || null;
    if (!ref) { where = "before"; for (let j = i + 1; j < subs.length && !ref; j++) ref = by.get(subs[j].id) || null; }
    if (!ref) return;
    try { const t = make(ref, where); if (t) { t.setAttribute("eu-sub", s.id); by.set(s.id, t); } } catch (e) { report("mirror make", e); }
  });
  for (const s of subs) {
    const t = by.get(s.id); if (!t) continue;
    if (s.fixed && subs.length > 1) t.setAttribute("eu-sub-fixed", "true"); else t.removeAttribute("eu-sub-fixed");
    if (t.getAttribute("eu-sub-title") !== s.title) { t.setAttribute("eu-sub-title", s.title); try { title(t, s.title); } catch (e) {} }
  }
  const open = by.get(subs.find(s => s.on)?.id) || null;
  for (const t of over) {
    t.setAttribute("eu-sub-gone", "true");
    // (a tab AWAY on another page is not removed, only let go: the person stays on that page)
    try {
      if (t.selected && !away(t)) {
        const next = [open, ...by.values()].find(x => x && x !== t && !x.closing && x.ownerDocument === t.ownerDocument);
        if (next) next.ownerDocument.defaultView.gBrowser.selectedTab = next;
      }
    } catch (e) { report("mirror choose", e); }
    try { remove(t); } catch (e) { report("mirror remove", e); }
  }
  return open;
}

/** The owner switched to another of its tabs itself (a mail opened in a tab of its own): while one of its tabs is the
 *  one open here, that one comes forward, so what is here is what it shows. Not while the person just chose here. */
export function follow(open, members) {
  if (!open || Date.now() - picked < 900) return;
  const w = open.ownerDocument.defaultView;
  if (w?.gBrowser && members.includes(w.gBrowser.selectedTab) && w.gBrowser.selectedTab !== open) w.gBrowser.selectedTab = open;
}
export function chosen() { picked = Date.now(); }

/** The family's orb on an owner's tab: on the first of its tabs here (the one that stays), unless it is in view now. */
export function wearOrb(members, shownNow) {
  if (shownNow || !members.length) return;
  (members.find(t => t.hasAttribute("eu-sub-fixed")) || members[0]).setAttribute("eu-badge", "true");
}
export function unwearOrb(members) { for (const t of members) t.removeAttribute("eu-badge"); }

function mirrorHere(subs) {
  const members = memberTabs();
  appNav = subs.find(s => s.on)?.nav || null;
  for (const w of Services.wm.getEnumerator("navigator:browser")) if (isOurs(w.gBrowser?.selectedTab)) navButtons(w);
  const open = mirror(members, subs, {
    make(ref, where) {
      const g = ref.ownerDocument.defaultView.gBrowser;
      const t = g.addTrustedTab(PAGE, { inBackground: true, index: g.tabs.indexOf(ref) + (where === "after" ? 1 : 0) });
      t.setAttribute("eubrowser-eumail", "true");
      return t;
    },
    title(t, s) { try { t.linkedBrowser.contentWindow?.eubrowserEumailTitle?.(s); } catch (e) {} },
    // (a tab AWAY on another page is that page's now: it only stops standing for eumail's tab)
    remove(t) { if (away(t)) { for (const a of ["eu-sub", "eu-sub-gone", "eu-sub-title", "eu-sub-fixed", "eubrowser-eumail"]) t.removeAttribute(a); } else t.ownerDocument.defaultView.gBrowser.removeTab(t); },
  });
  if (!away(open)) follow(open, ourTabs().map(([, t]) => t));
}

// ── each window ────────────────────────────────────────────────────────────
function onWindow(win) {
  if (!win.gBrowser) return;
  const doc = win.document;
  const g = win.gBrowser;
  const later = () => win.setTimeout(() => place(), 0);
  // (No mark of ours travels in Firefox's session: SessionStore.persistTabAttribute went with Firefox 161, and asking
  // for it here only wrote an error at every window. A tab brought back is known by its address: restoredOurs,
  // formerGuest, and EubrowserFamily's restoredGuest.)
  g.tabContainer.addEventListener("TabSelect", e => {
    const t = e.target;
    if (isOurs(t)) {
      unwearOrb(ourTabs().map(([, x]) => x));
      connect().then(m => { if (!m) return; place(true); const sub = t.getAttribute("eu-sub"); if (sub) { picked = Date.now(); m.line.ask({ op: "tab", act: "pick", sub }); } });
    } else place();
  });
  // closed, not moved: a tab dragged to another window closes here adopted by its new one
  g.tabContainer.addEventListener("TabClose", e => { const t = e.target; if ((isOurs(t) || (away(t) && t.hasAttribute("eu-sub"))) && !e.detail?.adoptedBy) win.setTimeout(() => released(true, t).catch(er => report("release", er)), 0); });
  // a tab of eumail's that goes to another page (an address typed in the bar) or comes back to it (Back)
  g.addTabsProgressListener({ onLocationChange(b) { if (b === g.selectedBrowser) { later(); win.setTimeout(() => bar(win), 0); } } });
  try { dressBar(win); } catch (e) { report("address bar", e); }
  // moved here from another window, or reordered, pinned, unpinned: only where it stands changes
  for (const ev of ["TabMove", "TabPinned", "TabUnpinned"]) g.tabContainer.addEventListener(ev, later);
  for (const ev of ["resize", "sizemodechange", "activate", "fullscreen"]) win.addEventListener(ev, later);
  new win.ResizeObserver(later).observe(g.tabpanels);
  // eubrowser's own things that open over the page: eumail stands aside while one is open
  const popup = e => { if (e.target.localName !== "tooltip") later(); };
  doc.addEventListener("popupshown", popup, true);
  doc.addEventListener("popuphidden", popup, true);
  const urlbar = doc.getElementById("urlbar");
  if (urlbar) new win.MutationObserver(later).observe(urlbar, { attributes: true, attributeFilter: ["open"] });
  // the menus: Tools, and a tab's own menu
  const add = (popupId, id) => {
    const p = doc.getElementById(popupId);
    if (!p || doc.getElementById(id)) return;
    const m = doc.createXULElement("menuitem");
    m.id = id; m.setAttribute("label", "Open eumail in a tab");
    m.addEventListener("command", () => openHere(win).catch(e => report("open", e)));
    p.appendChild(m);
  };
  add("menu_ToolsPopup", "eubrowser-pin-eumail-tools");
  add("tabContextMenu", "eubrowser-pin-eumail-tab");
  // on eumail's own tabs here: a new tab of eumail's (Thunderbird's "Open in New Tab" of the folder shown), not "Open eumail"
  const tm = doc.getElementById("tabContextMenu");
  if (tm && !doc.getElementById("eubrowser-eumail-newtab")) {
    const n = doc.createXULElement("menuitem");
    n.id = "eubrowser-eumail-newtab"; n.setAttribute("label", "New eumail tab");
    n.addEventListener("command", () => connect().then(m => m && m.line.ask({ op: "tab", act: "new" })));
    tm.appendChild(n);
    tm.addEventListener("popupshowing", e => {
      if (e.target !== tm) return;
      const ours = isOurs(win.TabContextMenu?.contextTab);
      n.hidden = !ours || !mail;
      const open = doc.getElementById("eubrowser-pin-eumail-tab"); if (open) open.hidden = ours;
    });
  }
  // restored by Firefox's own session (the mark is kept with the tab, so a tab not yet loaded is known too)
  for (const t of g.tabs) if (isOurs(t)) t.setAttribute("eubrowser-eumail", "true");
  // chosen, or pinned (a pinned tab loads at the start, as a pinned site does): eumail is asked for now
  if (isOurs(g.selectedTab) || [...g.tabs].some(t => t.pinned && isOurs(t))) connect().then(m => m && place(isOurs(g.selectedTab)));
  // a window closed with eumail's tab in it: eumail closes with it, as closing its last tab would (CLOSING A WINDOW CLOSES
  // WHAT IS IN IT, §25); eubrowser quitting: closeEumail, from EubrowserClose
  win.addEventListener("unload", () => {
    if (host?.win === win) host = null;
    Services.tm.dispatchToMainThread(() => { if (!Services.startup.shuttingDown) track(released(true).catch(e => report("release", e))); place(); });
  }, { once: true });
}

// ── the address bar over an app's tab (AN APP TAB IS A PAGE LIKE ANY OTHER, above) ─────────────────────────
let appNav = null;   // eumail's own Back / Forward for the tab it shows: { back, fwd } (from its `tabs`)

/** The app a tab shows (eumail, or the owner of a family guest page), or null. */
export function appOf(tab) {
  if (!tab || away(tab)) return null;
  if (isOurs(tab)) return "eumail";
  const u = tab.linkedBrowser?.currentURI?.spec || "";
  // a program's window held in this tab (EubrowserWindows.sys.mjs, docs/SHARED_TABS.md §21): the bar says that program
  if (u.startsWith("about:euwindow")) return title(tab.getAttribute("eu-window-program")) || "window";
  if (u.startsWith("about:eutab")) { const o = new URLSearchParams(u.slice(u.indexOf("?") + 1).split("#")[0]).get("owner"); return /^[a-z]{2,20}$/.test(o || "") ? o : null; }
  return null;
}

/** The bar says the app's name, not the page's address (about:eumail means nothing to a person); its menu of the
 *  site's identity says nothing of Firefox there. Typing replaces it as in any tab. */
function bar(win) {
  const u = win.gURLBar, app = appOf(win.gBrowser?.selectedTab);
  const box = win.document.getElementById("urlbar");
  if (app) box?.setAttribute("eu-app", app); else box?.removeAttribute("eu-app");
  if (!u || !app || u.focused || win.gBrowser.selectedBrowser.userTypedValue) return;
  try { u.value = app; u.setPageProxyState?.("invalid"); } catch (e) { report("bar", e); }
}

/** Back / Forward on an app's tab: the app's own first (eumail: the mails it showed, Thunderbird's Go Back / Go Forward),
 *  then this tab's own history as for any page (a site the person went to from it, and back). */
function navButtons(win) {
  if (!appOf(win.gBrowser?.selectedTab) || appOf(win.gBrowser.selectedTab) !== "eumail") return;
  const nav = win.gBrowser.webNavigation;
  for (const [id, mine, theirs] of [["Browser:Back", appNav?.back, nav?.canGoBack], ["Browser:Forward", appNav?.fwd, nav?.canGoForward]]) {
    const c = win.document.getElementById(id);
    if (!c) continue;
    if (mine || theirs) c.removeAttribute("disabled"); else c.setAttribute("disabled", "true");
  }
}

function dressBar(win) {
  const u = win.gURLBar;
  if (u && !u.__euSetURI) {
    const set = u.setURI.bind(u);
    u.__euSetURI = true;
    u.setURI = function (...a) { const r = set(...a); try { bar(win); } catch (e) {} return r; };
    u.addEventListener("blur", () => win.setTimeout(() => bar(win), 0));
  }
  if (typeof win.UpdateBackForwardCommands === "function" && !win.UpdateBackForwardCommands.__eu) {
    const upd = win.UpdateBackForwardCommands;
    win.UpdateBackForwardCommands = Object.assign(function (n) { upd(n); try { navButtons(win); } catch (e) {} }, { __eu: true });
  }
  const B = win.BrowserCommands;
  if (B && !B.__eu) {
    B.__eu = true;
    for (const dir of ["back", "forward"]) {
      const own = B[dir].bind(B);
      B[dir] = function (ev) {
        const t = win.gBrowser.selectedTab;
        const sub = t?.getAttribute("eu-sub");
        if (appOf(t) === "eumail" && sub && mail && !mail.line.ended && (dir === "back" ? appNav?.back : appNav?.fwd)) {
          mail.line.ask({ op: "tab", act: "go", sub, dir }).then(a => { if (!a?.ok) own(ev); });
          return;
        }
        return own(ev);
      };
    }
  }
}

/** Reload on eumail's tab (the button, F5, Ctrl+R): eumail looks for new mail in the folder shown and draws what it
 *  shows again (eumail.js, when its page is loaded by a reload). */
export function reloadApp(page) {
  for (const [, t] of ourTabs()) {
    if (t.linkedBrowser.contentWindow !== page) continue;
    const sub = t.getAttribute("eu-sub");
    connect().then(m => m && m.line.ask({ op: "tab", act: "reload", sub: sub || "" }));
  }
}

// ── about:eumail ───────────────────────────────────────────────────────────
class About {
  QueryInterface = ChromeUtils.generateQI(["nsIAboutModule"]);
  newChannel(uri, info) {
    const c = Services.io.newChannelFromURIWithLoadInfo(Services.io.newURI("resource://eubrowser-tabs/eumail.html"), info);
    c.originalURI = uri;
    // eubrowser's own page (it asks this module how eumail is); in the parent process, as about:preferences
    c.owner = Services.scriptSecurityManager.getSystemPrincipal();
    return c;
  }
  // no URI_SAFE_FOR_UNTRUSTED_CONTENT: a web page can neither open, frame nor fetch it
  getURIFlags() { return Ci.nsIAboutModule.ALLOW_SCRIPT | Ci.nsIAboutModule.IS_SECURE_CHROME_UI | Ci.nsIAboutModule.HIDE_FROM_ABOUTABOUT; }
  getChromeURI() { return Services.io.newURI("resource://eubrowser-tabs/eumail.html"); }
}

/** eumail's icon as its install laid it (its tab shows it). */
export function iconUrl() {
  for (const s of [64, 48, 128, 32]) {
    const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    try { f.initWithPath(`${Services.env.get("XDG_DATA_HOME") || Services.env.get("HOME") + "/.local/share"}/icons/hicolor/${s}x${s}/apps/eumail.png`); } catch (e) { continue; }
    if (f.exists()) return Services.io.newFileURI(f).spec;
  }
  return null;
}

// ── a lent app's notifications, told by eubrowser (docs/SHARED_TABS.md §19) ─────────────────────────
const AlertNotification = Components.Constructor("@mozilla.org/alert-notification;1", "nsIAlertNotification", "initWithObject");
const alerted = new Map();   // name → its click (the newest of each owner's things)

/**
 * A family app that lives only as a tab here has its notification shown by eubrowser: titled "<app>: <what>", named
 * and marked as eubrowser (its menu entry), the app's own icon on it as its tab wears. [click]: the person clicked it.
 * The same [id] again replaces the one shown. Posted by eubrowser's own line to the desktop's notifications
 * (eu-notify.py, one session-bus connection kept for the run: Firefox's own notifications go to the portal or to
 * libnotify depending on its settings and the session, and in a session with neither they became nothing, run
 * 2026-12-02); Firefox's own when that line can't be had.
 */
let notifier = null;   // { proc, ready }
function noteLine() {
  if (notifier) return notifier.ready;
  const ready = (async () => {
    const { Subprocess } = ChromeUtils.importESModule("resource://gre/modules/Subprocess.sys.mjs");
    const res = Services.io.getProtocolHandler("resource").QueryInterface(Ci.nsIResProtocolHandler);
    const script = Services.io.newURI(res.resolveURI(Services.io.newURI("resource://eubrowser-tabs/eu-notify.py"))).QueryInterface(Ci.nsIFileURL).file.path;
    const proc = await Subprocess.call({ command: "/usr/bin/python3", arguments: ["-I", script], stderr: "pipe", environmentAppend: true, environment: {} });
    (async () => {
      let buf = "";
      for (;;) {
        const chunk = await proc.stdout.readString();
        if (!chunk) break;
        buf += chunk;
        let i;
        while ((i = buf.indexOf("\n")) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 1);
          let o = null; try { o = JSON.parse(line); } catch (e) {}
          if (o?.clicked) { const f = alerted.get(o.clicked); alerted.delete(o.clicked); try { f?.(); } catch (e) { report("alert click", e); } }
        }
      }
      notifier = null;
    })().catch(() => { notifier = null; });
    return proc;
  })();
  notifier = { ready };
  ready.catch(e => { report("notifications line", e); notifier = null; });
  return ready;
}
function iconPath(owner) {
  try {
    const u = owner === "eumail" ? iconUrl() : ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs").iconOf(owner);
    return u ? Services.io.newURI(u).QueryInterface(Ci.nsIFileURL).file.path : "";
  } catch (e) { return ""; }
}
/** [w] forward: Firefox's own focus, and eushell's hand (a Wayland program can't raise itself without the desktop's token). */
export function raiseWindow(w) {
  try { w.focus(); } catch (e) {}
  shell({ op: "windows" }).then(a => {
    const mine = (a?.windows || []).filter(x => x.app === "eubrowser");
    const it = mine.find(x => x.title === w.document.title) || (mine.length === 1 ? mine[0] : null);
    if (it) shell({ op: "raise", id: it.id });
  }).catch(() => {});
}
export function hostAlert(owner, id, title, body, click) {
  const t = String(title || "").replace(/[\u0000-\u001f\u007f]/g, " ").slice(0, 200), b = String(body || "").replace(/[\u0000-\u0009\u000b-\u001f\u007f]/g, " ").slice(0, 2000);
  if (!/^[a-z]{2,20}$/.test(owner) || !t) return false;
  const name = `eu-${owner}-${String(id || "").replace(/[^A-Za-z0-9._:-]/g, "").slice(0, 100)}`;
  alerted.set(name, click);
  if (alerted.size > 200) alerted.delete(alerted.keys().next().value);
  const icon = iconPath(owner);
  noteLine().then(p => p.stdin.write(JSON.stringify({ op: "post", key: name, app: "eubrowser", title: `${owner}: ${t}`, body: b, icon }) + "\n"))
    .catch(e => {
      report("notifications line, Firefox's own instead", e);
      try {
        const svc = Cc["@mozilla.org/alerts-service;1"].getService(Ci.nsIAlertsService);
        const a = new AlertNotification({ name, imageURL: icon ? Services.io.newFileURI(new FileUtils.File(icon)).spec : "", title: `${owner}: ${t}`, text: b, textClickable: true });
        svc.showAlert(a, { observe(_s, topic) { if (topic === "alertclickcallback") { const f = alerted.get(name); alerted.delete(name); try { f?.(); } catch (er) {} } } });
      } catch (er) { report("alert", er); }
    });
  return true;
}
export function unAlert(owner, id) {
  const name = `eu-${owner}-${String(id || "").replace(/[^A-Za-z0-9._:-]/g, "").slice(0, 100)}`;
  alerted.delete(name);
  notifier?.ready.then(p => p.stdin.write(JSON.stringify({ op: "close", key: name }) + "\n")).catch(() => {});
  try { Cc["@mozilla.org/alerts-service;1"].getService(Ci.nsIAlertsService).closeAlert(name); } catch (e) {}
}

/**
 * A LINK OPENED IN A LENT APP (Jim, 2026-12-02: "clicking links in eumail also doesnt open in new tab, even when eumail
 * is in the browser itself anyway"; docs/SHARED_TABS.md §23). The owner (eumail) says `open {url, bg}` for a link the
 * person clicked in it: a tab of the window it is shown in, placed as Firefox places a page's link (right after the
 * owner's tab, after the ones opened from it before), chosen and this window forward for a plain click, left in the
 * background for a middle or Ctrl click (eumail keeps the keyboard). Only http(s), loaded with no rights of its own (a
 * null principal), as any page's link. [members]: the owner's tabs here. False when it can't be placed.
 */
export function openFor(members, url, bg) {
  let uri = null;
  try { uri = Services.io.newURI(String(url || "")); } catch (e) { return false; }
  if (!["http", "https"].includes(uri.scheme) || uri.spec.length > 65536) return false;
  const front = Services.wm.getMostRecentWindow("navigator:browser");
  const from = members.find(t => t.selected && t.ownerDocument.defaultView === front) || members.find(t => t.selected) || members[0];
  if (!from) return false;
  const w = from.ownerDocument.defaultView, g = w.gBrowser;
  try {
    const opts = { triggeringPrincipal: Services.scriptSecurityManager.createNullPrincipal({}), inBackground: !!bg, ownerTab: bg ? null : from };
    // a link of the tab in view: Firefox's own placing of related tabs; otherwise right after it
    if (g.selectedTab === from) opts.relatedToCurrent = true; else opts.index = g.tabs.indexOf(from) + 1;
    const t = g.addTab(uri.spec, opts);
    if (!bg) { g.selectedTab = t; raiseWindow(w); }
    return true;
  } catch (e) { report("open link", e); return false; }
}

/**
 * A PDF A LENT APP HANDS OVER AS A FILE (eumail's attachment; Jim, 2026-12-08: "a download opens new tab in eumails
 * reader not browsers, and doesnt show up as download in the browser download box"): saved as a download of THIS
 * browser (its downloads folder, its list, so the downloads button shows it) and opened in its own reader, as a tab
 * after the owner's. What is taken is narrow on purpose: one ordinary file, not a link to one, at most 256 MB, that
 * starts as a PDF does ("%PDF-"); it is copied, never opened where it lies, and gets a .pdf name here. Anything else:
 * false, and the lent app opens it its own way.
 */
export async function openSaved(members, path, name) {
  const front = Services.wm.getMostRecentWindow("navigator:browser");
  const from = members.find(t => t.selected && t.ownerDocument.defaultView === front) || members.find(t => t.selected) || members[0];
  if (!from) return false;
  try {
    const src = await pdfAt(path);
    if (!src) return false;
    const { Downloads } = ChromeUtils.importESModule("resource://gre/modules/Downloads.sys.mjs");
    const { DownloadPaths } = ChromeUtils.importESModule("resource://gre/modules/DownloadPaths.sys.mjs");
    let leaf = DownloadPaths.sanitize(String(name || src.leafName || "")) || "document.pdf";
    if (!/\.pdf$/i.test(leaf)) leaf += ".pdf";
    const dir = await Downloads.getPreferredDownloadsDirectory();
    await IOUtils.makeDirectory(dir, { ignoreExisting: true });
    const spot = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    spot.initWithPath(PathUtils.join(dir, leaf));
    const target = DownloadPaths.createNiceUniqueFile(spot);
    const download = await Downloads.createDownload({ source: { url: Services.io.newFileURI(src).spec }, target: target.path, startTime: new Date() });
    await download.start();
    if (!download.succeeded) return false;
    await (await Downloads.getList(Downloads.PUBLIC)).add(download);
    const w = from.ownerDocument.defaultView, g = w.gBrowser;
    const opts = { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal(), ownerTab: from };
    if (g.selectedTab === from) opts.relatedToCurrent = true; else opts.index = g.tabs.indexOf(from) + 1;
    g.selectedTab = g.addTab(Services.io.newFileURI(target).spec, opts);
    try { linksOutAsTabs(g, g.selectedTab); } catch (e) { report("saved links", e); }
    raiseWindow(w);
    return true;
  } catch (e) { report("open saved", e); return false; }
}

/** The file at [path] when it is what a family app may hand over as a PDF: one ordinary file, not a link to one, at
 *  most 256 MB, that starts as a PDF does ("%PDF-"). Otherwise null. */
async function pdfAt(path) {
  const src = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  src.initWithPath(String(path || ""));
  if (!src.exists() || src.isSymlink() || !src.isFile() || src.fileSize < 5 || src.fileSize > 256 * 1024 * 1024) return null;
  const head = await IOUtils.read(src.path, { maxBytes: 5 });
  return String.fromCharCode(...head) === "%PDF-" ? src : null;
}

/**
 * A PDF OF THE PERSON'S OWN, OPENED IN THIS BROWSER'S READER WHERE IT LIES (euview's "Open in eubrowser's reader"; Jim,
 * 2026-12-24: docs/EUVIEW.md "PDFs: one reader for the family", step 2). euview asks for it over the family's door
 * (`pdf {path}`, EubrowserFamily) only when the person presses that button on a PDF they have open there. The same
 * narrow taking as [openSaved] ([pdfAt]), with one difference on purpose: the file is not copied into Downloads, for
 * it is no attachment without a home but a file the person already keeps where they put it; a copy at every press
 * would be litter. It is only read: the reader's Save asks where to, as it does for any PDF. A tab of the newest
 * ordinary window (never a window lent to another app's page), chosen, the window forward; the same file already
 * open there is chosen and not opened twice. False: no window to put it in, or not such a file; euview then starts
 * eubrowser with the file, as the desktop itself would.
 */
export async function openOwn(path) {
  try {
    const src = await pdfAt(path);
    if (!src) return false;
    const plain = w => w && !w.closed && w.gBrowser && !w.document.documentElement.hasAttribute("eu-lent");
    let w = Services.wm.getMostRecentWindow("navigator:browser");
    if (!plain(w)) w = [...Services.wm.getEnumerator("navigator:browser")].find(plain);
    if (!w) return false;
    const g = w.gBrowser, url = Services.io.newFileURI(src).spec;
    // (a tab just made for it still says about:blank until the file has begun to load: known by what it was made for)
    const shows = t => { const at = t.linkedBrowser.currentURI?.spec; return at === url || (t._euOwnPdf === url && (!at || at === "about:blank")); };
    const had = [...g.tabs].find(t => !t.closing && shows(t));
    if (had) g.selectedTab = had;
    else {
      g.selectedTab = g.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
      g.selectedTab._euOwnPdf = url;
      try { linksOutAsTabs(g, g.selectedTab); } catch (e) { report("own pdf links", e); }
    }
    raiseWindow(w);
    return true;
  } catch (e) { report("open own pdf", e); return false; }
}

/**
 * A LINK CLICKED IN SUCH A PDF OPENS AS A TAB OF ITS OWN (Jim, 2026-12-14: "clicking a link in a eumail attachment
 * open in eubrowser … should" open as a normal tab). Firefox's reader loads a link over the PDF, in its tab: the
 * attachment is gone and Back has to find it again. For the tabs [openSaved] makes: once the document has sent its
 * tab to a web address (known by who asked for the load: the reader, not the person; kept in the tab's history), the
 * page that loaded is MOVED into a new tab right after, chosen, and the PDF is opened again in its own tab. The page is
 * not fetched a second time (a link that works once still works). An address the person types in that tab,
 * Back/Forward and Reload are theirs and stay there. The load cannot be stopped before it starts from here: the
 * browser's side is told of a page's loads only by a stand-in that cannot be cancelled (seen on Firefox 161).
 * Should the move fail (Firefox's own tab hand-over, `gBrowser.swapBrowsers`, changed), the address is opened as a new
 * tab and the PDF's tab goes Back: the page is then fetched twice.
 */
export function linksOutAsTabs(g, tab) {
  const browser = tab.linkedBrowser, W = Ci.nsIWebProgressListener;
  const system = () => Services.scriptSecurityManager.getSystemPrincipal();
  const byThePage = () => {
    try { const sh = browser.browsingContext.sessionHistory, e = sh.getEntryAtIndex(sh.index); return !e.triggeringPrincipal.isSystemPrincipal; } catch (e) { return false; }
  };
  let pdf = "", busy = false;
  const listener = {
    onLocationChange(b, progress, request, location, flags) {
      if (b !== browser || busy || !progress.isTopLevel || (flags & W.LOCATION_CHANGE_SAME_DOCUMENT)) return;
      if (location.schemeIs("file")) { pdf = location.spec; return; }
      if (!/^https?$/.test(location.scheme) || !pdf || !byThePage()) { if (!location.schemeIs("about")) pdf = ""; return; }
      const url = location.spec, back = pdf, at = g.tabs.indexOf(tab) + 1;
      busy = true;
      try {
        const fresh = g.addTab("about:blank", { triggeringPrincipal: system(), ownerTab: tab, index: at, skipAnimation: true });
        try {
          const fb = fresh.linkedBrowser;
          if (fb.isRemoteBrowser != browser.isRemoteBrowser || fb.remoteType != browser.remoteType) g.updateBrowserRemoteness(fb, { remoteType: browser.remoteType });
          g.swapBrowsers(fresh, tab);
          g.selectedTab = fresh;
          browser.fixupAndLoadURIString(back, { triggeringPrincipal: system() });
        } catch (e) {
          report("saved links: moved by loading again", e);
          fresh.linkedBrowser.fixupAndLoadURIString(url, { triggeringPrincipal: Services.scriptSecurityManager.createNullPrincipal({}) });
          g.selectedTab = fresh;
          try { browser.goBack(); } catch (x) { browser.fixupAndLoadURIString(back, { triggeringPrincipal: system() }); }
        }
      } catch (e) { report("saved links", e); }
      busy = false;
    },
  };
  g.addTabsProgressListener(listener);
  tab.addEventListener("TabClose", () => { try { g.removeTabsProgressListener(listener); } catch (e) {} }, { once: true });
}

/** For the page: what to say, and its button. */
export function pageState() { return state; }
/** For the page: the title of the one of eumail's tabs it stands for. */
export function pageTitle(page) {
  for (const [, t] of ourTabs()) if (t.linkedBrowser.contentWindow === page) return t.getAttribute("eu-sub-title") || "";
  return "";
}
/** The page has loaded: when its tab is the one open (a session brought it back already chosen), eumail is asked for now. */
export function pageLoaded(page) {
  for (const [w, t] of ourTabs()) {
    if (t.linkedBrowser.contentWindow !== page) continue;
    t.setAttribute("eubrowser-eumail", "true");
    // the one open (a session brought it back chosen), or pinned (pinned tabs load at the start): eumail now
    if (w.gBrowser.selectedTab === t || t.pinned) connect().then(m => m && place(w.gBrowser.selectedTab === t));
  }
}
export function openAgain(win) { connect().then(m => m && place(true)); }

/** Called once by eubrowser.cfg, which has already mapped resource://eubrowser-tabs/ to this folder. */
export function init() {
  if (started) return;
  started = true;
  if (!Services.env.get("EUBROWSER_LAUNCHER")) return; // eumessages' own instance: none of this
  // the grounds of eubrowser's own pages follow the day and the seasons (scripts/mozilla/EuTones.sys.mjs, laid by install.sh)
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EuTones.sys.mjs").start("eubrowser"); } catch (e) { report("tones", e); }
  // the PDF reader's saved signatures, one set with eumail (scripts/mozilla/EuPdfSignatures.sys.mjs, laid by install.sh)
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EuPdfSignatures.sys.mjs").init(); } catch (e) { report("pdf signatures", e); }
  // a window kept for another screen opens scaled to this one (EubrowserScreens.sys.mjs)
  let screens = null;
  try { screens = ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserScreens.sys.mjs"); screens.init(); } catch (e) { report("screens", e); }
  try {
    Components.manager.QueryInterface(Ci.nsIComponentRegistrar).registerFactory(
      Components.ID("{3b0a5d64-7e2f-4c51-9a0e-6f1b2d8c4e19}"), "about:eumail", "@mozilla.org/network/protocol/about;1?what=eumail",
      { createInstance: iid => new About().QueryInterface(iid) });
  } catch (e) { report("about:eumail", e); }
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { report("window", e); } try { screens?.watch(win); } catch (e) { report("screens", e); } }, "browser-delayed-startup-finished");
  // every family app's tabs here, and eubrowser's own lent to them (EubrowserFamily.sys.mjs; docs/SHARED_TABS.md §13)
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs").init(); } catch (e) { report("family tabs", e); }
  // the address bar: a family app's name opens it in this tab, a program's name starts it (EubrowserAppBar.sys.mjs, §20);
  // a window of any program brought into a tab (EubrowserWindows.sys.mjs, §21)
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserAppBar.sys.mjs").init(); } catch (e) { report("address bar apps", e); }
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs").init(); } catch (e) { report("windows in tabs", e); }
  // closing a window, or quitting, closes what is in it (EubrowserClose.sys.mjs, §25)
  try { ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserClose.sys.mjs").init(); } catch (e) { report("closing", e); }
}

/** eumail's tab here, dragged out over [host]'s window (EubrowserFamily): eumail is asked to go there itself. */
export async function eumailTo(host) {
  const f = file("eumail-tabs.sock");
  if (!f?.exists()) return false;
  const l = new Line(f);
  const a = await Promise.race([l.ask({ op: "tab", v: 1, act: "give", host }), sleep(8000).then(() => null)]);
  l.end();
  return !!a?.ok;
}
