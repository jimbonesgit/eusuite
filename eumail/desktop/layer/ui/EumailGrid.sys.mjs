/* eumail's empty mail area as a grid of tiles the person arranges (Jim, 2026-11-23: "want way to close email so
 * no particular email shown … also clear that so it's a plain area. Maybe let that be a custom grid that starts out
 * plain"; docs/EUMAIL.md §10.4). One per about:3pane, laid over the message pane while no mail is shown there (the ✕
 * and Esc of closeMail, nothing picked yet, our start page).
 *
 * It starts PLAIN: nothing on it but a quiet "Arrange tiles" at its corner. Arranging, as in every family grid
 * (docs/GRID_PRINCIPLE.md; the rules are eubrowser's new tab's, EumailGridRules.sys.mjs): the Arrange button, a hold
 * on any part of the area that has no use of its own for a press, or a right click › "Arrange tiles". Drag a
 * tile to move it (what it covers goes down), its corner to resize it, × to take it off; the bar adds one (Unread,
 * Recent from people, Search, a folder), goes back to the suggested arrangement (plain), Done. Each change brings the
 * family's chip, which takes it back (about ten seconds, also after Done; docs/FAMILY_UI.md §14). Arrows move
 * the focused tile, Shift+arrows resize it, Delete takes it off, Ctrl+Z undoes, Esc is Done.
 *
 * Kept per profile in the pref `eumail.grid.tiles` (nothing kept while plain); every 3-pane tab shows the same.
 * `eumail.grid` false: no grid and no Arrange button (eumail's settings, "Tiles where no mail is open").
 *
 * What the tiles show is read from Thunderbird's own folders (counts, the newest mails' headers), never fetched;
 * opening goes through eumail's search module (Back returns), a middle click or Ctrl+click opens a tab.
 */
import * as R from "resource://eumail-ui/EumailGridRules.sys.mjs";
import * as Search from "resource://eumail-ui/EumailSearch.sys.mjs";
import { aside } from "resource://eumail-ui/EumailHome.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, { MailServices: "resource:///modules/MailServices.sys.mjs" });

export const P = {
  on: "eumail.grid",            // false: no grid, no Arrange button
  tiles: "eumail.grid.tiles",   // the arrangement (JSON); unset: plain
};
const SHEET = "resource://eumail-ui/grid.css";
const ROW = 40, GAP = 10;
const HOLD_MS = 500, HOLD_SLOP = 8;
const CHIP_MS = 10000;   // as ui-core's GridUndo
const F = Ci.nsMsgFolderFlags;
const QUIET = F.Junk | F.Trash | F.SentMail | F.Drafts | F.Templates | F.Queue | F.Virtual | F.Archive;
let H = null;   // { el, pref, report, typing }

export function setup(helpers) {
  H = helpers;
  Services.prefs.getDefaultBranch("").setBoolPref(P.on, true);
}

const XHTML = "http://www.w3.org/1999/xhtml";
function el(doc, tag, attrs, text) {
  const e = doc.createElementNS(XHTML, tag);
  for (const k in attrs || {}) e.setAttribute(k, attrs[k]);
  if (text != null) e.textContent = text;
  return e;
}
function xul(doc, tag, attrs) {
  const e = doc.createXULElement(tag);
  for (const k in attrs || {}) e.setAttribute(k, attrs[k]);
  return e;
}
const report = (what, e) => (H ? H.report("grid: " + what, e) : console.error("eumail grid: " + what, e));

/** The arrangement kept for this profile. */
export function stored() {
  try { return R.normalise(Services.prefs.getStringPref(P.tiles, "")); } catch (e) { return R.suggested(); }
}
function keep(layout) {
  const s = R.stored(layout);
  if (s) Services.prefs.setStringPref(P.tiles, s);
  else Services.prefs.clearUserPref(P.tiles);
}

// ── what the tiles read ──────────────────────────────────────────────────────────────────────────────────────────
function myAddresses() {
  const s = new Set();
  try { for (const i of lazy.MailServices.accounts.allIdentities) if (i.email) s.add(i.email.toLowerCase()); } catch (e) {}
  return s;
}
/** A folder and those under it, in the folder list's own order (Thunderbird's sort keys: the special folders first). */
function walk(folder, depth, out) {
  out.push({ folder, depth });
  let subs = [];
  try { subs = [...folder.subFolders]; } catch (e) {}
  try { subs.sort((a, b) => a.compareSortKeys(b)); } catch (e) {}
  for (const f of subs) walk(f, depth + 1, out);
  return out;
}
function accounts() {
  const out = [];
  try {
    for (const a of lazy.MailServices.accounts.accounts) {
      const s = a.incomingServer;
      if (s && s.rootFolder) out.push(s);
    }
  } catch (e) { report("accounts", e); }
  return out;
}
/** The newest [n] mails of [folder] (by arrival, then by date), from its own database. */
function newest(folder, n) {
  const out = [];
  let db = null;
  try { db = folder.msgDatabase; } catch (e) { return out; }
  if (!db) return out;
  try {
    for (const h of db.reverseEnumerateMessages()) {
      if (h.flags & (Ci.nsMsgMessageFlags.Expunged | Ci.nsMsgMessageFlags.IMAPDeleted)) continue;
      out.push(h);
      if (out.length >= n) break;
    }
  } catch (e) { report("newest", e); }
  return out.sort((a, b) => b.date - a.date);
}
function author(h) {
  try {
    const [p] = lazy.MailServices.headerParser.parseDecodedHeader(h.mime2DecodedAuthor || h.author || "");
    if (p) return { name: p.name || p.email, email: (p.email || "").toLowerCase() };
  } catch (e) {}
  return { name: h.mime2DecodedAuthor || "", email: "" };
}
function when(us) {
  const d = new Date(us / 1000), now = new Date();
  if (d.toDateString() == now.toDateString()) return d.toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" });
  return d.getFullYear() + "/" + String(d.getMonth() + 1).padStart(2, "0") + "/" + String(d.getDate()).padStart(2, "0");   // the family's date (eu-common EuDate)
}
/** Is [f] inside a folder that is put aside (a folder in the Bin, under Spam)? */
const underAside = f => { try { for (let p = f.parent; p && !p.isServer; p = p.parent) if (aside(p)) return true; } catch (e) {} return false; };
const unread = f => { try { return Math.max(0, f.getNumUnread(false)); } catch (e) { return 0; } };
/** A folder's name as the folder list shows it (Thunderbird renamed prettyName to localizedName for folders). */
const nameOf = f => f.localizedName || f.prettyName || f.name;
const folderFor = uri => { try { return lazy.MailServices.folderLookup.getFolderForURL(uri); } catch (e) { return null; } };

// ── one grid per about:3pane ────────────────────────────────────────────────────────────────────────────────────
export function attach(about) {
  const pane = about.document.getElementById("messagePane");
  if (!pane || about.eumailGrid) return;
  try { about.windowUtils.loadSheetUsingURIString(SHEET, about.windowUtils.AUTHOR_SHEET); } catch (e) { report("sheet", e); }
  about.eumailGrid = new Grid(about, pane);
}

/** The gear's "Arrange tiles": the mail area of [win]'s folder tab (the one in front, else the first) emptied and arranged. */
export function arrange(win) {
  const tabmail = win.document.getElementById("tabmail");
  if (!tabmail.currentAbout3Pane) { const t = tabmail.tabInfo.find(x => x.mode.name == "mail3PaneTab"); if (t) tabmail.switchToTab(t); }
  const about = tabmail.currentAbout3Pane, grid = about?.eumailGrid;
  if (!grid) return;
  try { if (about.paneLayout?.messagePaneSplitter?.isCollapsed) about.paneLayout.messagePaneSplitter.isCollapsed = false; } catch (e) { report("mail area", e); }
  if (!grid.plain()) about.eumailCloseMail?.();
  let tries = 0;
  const go = () => {   // (the mail leaves a moment after it is closed)
    grid.check();
    if (!grid.root.hidden) grid.setArranging(true);
    else if (tries++ < 20) about.setTimeout(go, 50);
  };
  go();
}

class Grid {
  constructor(about, pane) {
    this.about = about;
    this.pane = pane;
    this.doc = about.document;
    this.layout = stored();
    this.arranging = false;
    this.undo = [];                  // what the chip and Ctrl+Z go back to, the last change last
    this.tiles = new Map();          // id → { el, body }
    this.rowsOf = new WeakMap();     // a mail row → its header; a folder row → its folder
    this.dirty = true;
    this.drag = null;
    this.hold = null;
    this.heldAt = 0;
    const doc = this.doc;
    this.root = el(doc, "div", { id: "eumailGrid", hidden: "hidden", role: "region", "aria-label": "Tiles" });
    this.scroller = el(doc, "div", { class: "eg-scroll" });
    this.grid = el(doc, "div", { class: "eg-grid" });
    this.scroller.appendChild(this.grid);
    this.bar = el(doc, "div", { class: "eg-bar", role: "toolbar", "aria-label": "Arranging", hidden: "hidden" });
    this.arrange = el(doc, "button", { class: "eg-arrange", type: "button", title: "Put tiles here: unread mail, people, a folder, a search (or hold on an empty part)" }, "Arrange tiles");
    this.chip = el(doc, "button", { class: "eg-chip", type: "button", title: "Take the last change back", hidden: "hidden" }, "Undo");
    this.foot = el(doc, "div", { class: "eg-foot" });   // the chip stands over the bar, whatever its height
    this.foot.append(this.chip, this.bar);
    this.root.append(this.scroller, this.foot, this.arrange);
    pane.appendChild(this.root);
    this.menu = xul(doc, "menupopup", { id: "eumailGridMenu" });
    (doc.querySelector("popupset") || doc.body || doc.documentElement).appendChild(this.menu);
    this.wire();
    this.check();
  }

  // ── when it shows ──
  startPage(spec) {
    if (!spec || spec == "about:blank") return true;
    try { if (spec == Services.prefs.getCharPref("mailnews.start_page.url", "")) return true; } catch (e) {}
    return /\/eumail-ui\/start\.html$/.test(spec);
  }
  plain() {
    const d = this.doc, shown = id => { const b = d.getElementById(id); return b && !b.hidden; };
    if (shown("messageBrowser") || shown("multiMessageBrowser")) return false;
    if (this.pane.querySelector("conversation-view:not([hidden]), #eumailConversation:not([hidden])")) return false;
    const web = d.getElementById("webBrowser");
    if (web && !web.hidden) { let spec = ""; try { spec = web.currentURI?.spec || ""; } catch (e) {} if (!this.startPage(spec)) return false; }
    return true;
  }
  check() {
    const on = H.pref(P.on, true) && this.plain();
    if (on == !this.root.hidden) return;
    this.root.hidden = !on;
    if (on) { this.render(); if (this.dirty) this.refresh(); }
    else if (this.arranging) this.setArranging(false);
  }
  soon() { if (!this.checkTimer) this.checkTimer = this.about.setTimeout(() => { this.checkTimer = 0; this.check(); }, 30); }

  wire() {
    const about = this.about;
    new about.MutationObserver(() => this.soon()).observe(this.pane, { attributes: true, attributeFilter: ["hidden"], subtree: true, childList: true });
    // the web page browser shows our start page, or something else (a page opened there): asked when its address changes
    const web = this.doc.getElementById("webBrowser");
    if (web) {
      this.web = {
        QueryInterface: ChromeUtils.generateQI(["nsIWebProgressListener", "nsISupportsWeakReference"]),
        onLocationChange: () => this.soon(), onStateChange() {}, onProgressChange() {}, onStatusChange() {}, onSecurityChange() {}, onContentBlockingEvent() {},
      };
      try { web.addProgressListener(this.web, Ci.nsIWebProgress.NOTIFY_LOCATION); } catch (e) { /* checked on every hidden change anyway */ }
    }
    this.prefs = { observe: (s, t, name) => {
      if (name == P.tiles && !this.saving) { this.layout = stored(); this.hush(true); this.render(); }
      if (name == P.on) this.check();
    } };
    Services.prefs.addObserver(P.tiles, this.prefs);
    Services.prefs.addObserver(P.on, this.prefs);
    // counts and mails change: the tiles follow, a moment later, only while they are seen
    this.folders = {
      QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
      onFolderIntPropertyChanged: (f, prop) => { if (prop == "TotalUnreadMessages" || prop == "TotalMessages") this.later(); },
      onFolderAdded: () => this.later(), onFolderRemoved: () => this.later(), onMessageAdded: () => this.later(), onMessageRemoved: () => this.later(),
      onFolderPropertyChanged() {}, onFolderBoolPropertyChanged() {}, onFolderPropertyFlagChanged: () => this.later(), onFolderEvent() {}, onFolderUnicharPropertyChanged() {},
    };
    try { lazy.MailServices.mailSession.AddFolderListener(this.folders, Ci.nsIFolderListener.intPropertyChanged | Ci.nsIFolderListener.added | Ci.nsIFolderListener.removed | Ci.nsIFolderListener.propertyFlagChanged); } catch (e) { report("listener", e); }
    about.addEventListener("unload", () => {
      Services.prefs.removeObserver(P.tiles, this.prefs);
      Services.prefs.removeObserver(P.on, this.prefs);
      try { lazy.MailServices.mailSession.RemoveFolderListener(this.folders); } catch (e) {}
    }, { once: true });

    this.arrange.addEventListener("click", () => this.setArranging(true));
    this.chip.addEventListener("click", () => this.back());
    this.root.addEventListener("contextmenu", e => this.context(e));
    this.root.addEventListener("pointerdown", e => this.down(e), true);
    this.root.addEventListener("pointermove", e => this.moved(e));
    this.root.addEventListener("pointerup", e => { this.endHold(); this.drop(e, true); });
    this.root.addEventListener("pointercancel", e => { this.endHold(); this.drop(e, false); });
    this.scroller.addEventListener("scroll", () => this.endHold());
    this.root.addEventListener("click", e => this.clicked(e), true);
    this.root.addEventListener("auxclick", e => { if (e.button == 1 && !this.arranging) { const r = e.target.closest?.(".eg-row"); if (r) { e.preventDefault(); this.open(r, true); } } });
    this.root.addEventListener("keydown", e => this.key(e));
    about.addEventListener("keydown", e => {
      if (!this.arranging || this.root.hidden || e.defaultPrevented) return;
      if (e.key == "Escape" && !this.menuOpen()) { this.setArranging(false); e.preventDefault(); e.stopPropagation(); }
      else if (e.key == "z" && (e.ctrlKey || e.metaKey) && !H.typing(e.target)) { this.back(); e.preventDefault(); }
    }, true);
  }
  menuOpen() { return this.menu.state == "open" || this.menu.state == "showing"; }

  // ── drawing ──
  render() {
    const doc = this.doc, L = this.layout;
    this.root.classList.toggle("eg-filled", L.tiles.length > 0 || this.arranging);
    this.root.classList.toggle("eg-arranging", this.arranging);
    this.arrange.hidden = this.arranging;
    const ids = new Set(L.tiles.map(t => t.id));
    for (const [id, t] of this.tiles) if (!ids.has(id) || (R.isFolder(id) && t.uri != R.tile(L, id).uri)) { t.el.remove(); this.tiles.delete(id); }
    for (const t of L.tiles) {
      let one = this.tiles.get(t.id);
      if (!one) {
        const tileEl = el(doc, "section", { class: "eg-tile eg-" + (R.isFolder(t.id) ? "folder" : t.id), "data-id": t.id, tabindex: "-1" });
        const body = el(doc, "div", { class: "eg-body" });
        const away = el(doc, "button", { class: "eg-away", type: "button", title: "Take this tile off", "aria-label": "Take this tile off" }, "×");
        const size = el(doc, "div", { class: "eg-size", title: "Drag to resize" });
        tileEl.append(body, away, size);
        one = { el: tileEl, body, uri: t.uri };
        this.tiles.set(t.id, one);
        this.grid.appendChild(tileEl);
        this.fill(t);
      }
      one.el.style.gridColumn = `${t.x + 1} / span ${t.w}`;
      one.el.style.gridRow = `${t.y + 1} / span ${t.h}`;
      one.el.setAttribute("tabindex", this.arranging ? "0" : "-1");
      one.el.setAttribute("aria-label", this.titleOf(t));
    }
    let n = R.rows(L);
    if (this.arranging) n = Math.max(n + 3, Math.floor((this.scroller.clientHeight - 32 + GAP) / (ROW + GAP)));
    this.grid.style.gridTemplateRows = n ? `repeat(${n}, ${ROW}px)` : "";
    if (this.arranging) this.drawBar();
  }
  titleOf(t) {
    if (!R.isFolder(t.id)) return R.TILES[t.id].title;
    const f = folderFor(t.uri);
    return f ? nameOf(f) : R.FOLDER.title;
  }
  later() {
    if (this.root.hidden || !this.layout.tiles.length) { this.dirty = true; return; }
    if (!this.refreshTimer) this.refreshTimer = this.about.setTimeout(() => { this.refreshTimer = 0; this.refresh(); }, 400);
  }
  refresh() {
    this.dirty = false;
    for (const t of this.layout.tiles) if (t.id != "search") { try { this.fill(t); } catch (e) { report("fill " + t.id, e); } }
  }
  fill(t) {
    const one = this.tiles.get(t.id);
    if (!one) return;
    const doc = this.doc, body = one.body;
    if (t.id == "search") {
      if (body.firstChild) return;   // the box keeps what is typed in it
      const box = el(doc, "input", { type: "search", class: "eg-search", placeholder: "Search all mail", "aria-label": "Search all mail", spellcheck: "false" });
      box.addEventListener("keydown", e => {
        if (e.key != "Enter" || !box.value.trim()) return;
        e.preventDefault();
        Search.runSearch(this.about.browsingContext.topChromeWindow, box.value, { newTab: e.altKey || e.ctrlKey || e.metaKey }).catch(err => report("search", err));
      });
      body.appendChild(box);
      return;
    }
    const head = el(doc, "header", { class: "eg-head" });
    const list = el(doc, "div", { class: "eg-list" });
    if (t.id == "unread") {
      head.appendChild(el(doc, "h2", {}, "Unread"));
      for (const s of accounts()) {
        const all = walk(s.rootFolder, 0, []);
        const inbox = all.find(x => x.folder.flags & F.Inbox);
        const rest = all.filter(x => x.depth > 0 && x !== inbox && !(x.folder.flags & QUIET) && !aside(x.folder) && !underAside(x.folder) && unread(x.folder) > 0);
        if (!inbox && !rest.length) continue;
        if (inbox) list.appendChild(this.folderRow(inbox.folder, s.prettyName, 0, true));
        else list.appendChild(el(doc, "div", { class: "eg-account" }, s.prettyName));
        for (const x of rest) list.appendChild(this.folderRow(x.folder, nameOf(x.folder), 1, false));
      }
    } else if (t.id == "people") {
      head.appendChild(el(doc, "h2", {}, "Recent from people"));
      const me = myAddresses(), mails = [];
      for (const s of accounts()) {
        let inbox = null;
        try { inbox = s.rootFolder.getFolderWithFlags(F.Inbox); } catch (e) {}
        if (!inbox) continue;
        for (const h of newest(inbox, 60)) {
          const a = author(h);
          if (!a.email || me.has(a.email) || Search.noReply(a.email)) continue;
          mails.push({ h, a });
        }
      }
      mails.sort((x, y) => y.h.date - x.h.date);
      for (const m of mails.slice(0, 40)) list.appendChild(this.mailRow(m.h, m.a.name));
    } else {
      const f = folderFor(t.uri);
      const name = el(doc, "h2", { class: "eg-open", title: "Open this folder" }, f ? nameOf(f) : t.uri);
      head.appendChild(name);
      if (f) {
        this.rowsOf.set(name, f);
        const n = unread(f);
        if (n) head.appendChild(el(doc, "span", { class: "eg-count" }, String(n)));
        try { head.appendChild(el(doc, "span", { class: "eg-where" }, f.server.prettyName)); } catch (e) {}
        const sent = !!(f.flags & (F.SentMail | F.Drafts | F.Queue));
        for (const h of newest(f, 40)) {
          let who = author(h).name;
          if (sent) { try { const [p] = lazy.MailServices.headerParser.parseDecodedHeader(h.mime2DecodedRecipients || h.recipients || ""); if (p) who = "To " + (p.name || p.email); } catch (e) {} }
          list.appendChild(this.mailRow(h, who));
        }
      }
    }
    body.replaceChildren(head, list);
  }
  folderRow(folder, label, depth, inbox) {
    const doc = this.doc;
    const r = el(doc, "div", { class: "eg-row eg-frow" + (inbox ? " eg-inbox" : ""), role: "link", tabindex: "0" });
    r.style.paddingInlineStart = 8 + depth * 14 + "px";
    r.appendChild(el(doc, "span", { class: "eg-name" }, label));
    const n = unread(folder);
    if (n) r.appendChild(el(doc, "span", { class: "eg-count" }, String(n)));
    this.rowsOf.set(r, folder);
    return r;
  }
  mailRow(h, who) {
    const doc = this.doc;
    const r = el(doc, "div", { class: "eg-row eg-mrow" + (h.isRead ? "" : " eg-unread"), role: "link", tabindex: "0" });
    r.append(el(doc, "span", { class: "eg-from" }, who), el(doc, "span", { class: "eg-subj" }, h.mime2DecodedSubject || ""), el(doc, "span", { class: "eg-date" }, when(h.date)));
    this.rowsOf.set(r, h);
    return r;
  }
  open(r, newTab) {
    const what = this.rowsOf.get(r);
    if (!what) return;
    const win = this.about.browsingContext.topChromeWindow;
    if (what instanceof Ci.nsIMsgFolder) {
      if (newTab) { try { win.document.getElementById("tabmail").openTab("mail3PaneTab", { folderURI: what.URI, background: false }); } catch (e) { report("folder tab", e); } }
      else Search.showFolderInPlace(win, what);
    } else Search.openMail(win, what, { newTab }).catch(e => report("open", e));
  }

  // ── arranging ──
  setArranging(on) {
    if (this.arranging == on) return;
    this.arranging = on;
    if (!on && this.chip.hidden) this.undo = [];
    this.bar.hidden = !on;
    this.endHold();
    this.render();
    if (on) this.bar.querySelector("button:last-child")?.focus({ preventScroll: true });
    else if (!this.root.hidden) this.arrange.focus({ preventScroll: true });
  }
  commit(next, before = this.layout) {
    if (R.same(next, before)) { this.layout = next; this.render(); return; }
    this.undo.push(before);
    this.layout = next;
    this.save();
    this.render();
    this.say();
    for (const t of next.tiles) if (!R.tile(before, t.id)) this.fill(t);
  }
  save() { this.saving = true; try { keep(this.layout); } catch (e) { report("keep", e); } finally { this.saving = false; } }
  back() {
    if (!this.undo.length) return;
    this.layout = this.undo.pop();
    this.save();
    this.render();
    this.say();
  }
  /** The chip, while there is a change to take back. It goes by itself; while arranging, Ctrl+Z still goes back after that. */
  say() {
    this.about.clearTimeout(this.chipTimer);
    this.chip.hidden = !this.undo.length;
    if (this.undo.length) this.chipTimer = this.about.setTimeout(() => this.hush(), CHIP_MS);
  }
  hush(all = false) {
    this.about.clearTimeout(this.chipTimer);
    if (!this.arranging || all) this.undo = [];
    this.chip.hidden = true;
  }
  drawBar() {
    const doc = this.doc;
    const button = (text, act, title) => {
      const b = el(doc, "button", { type: "button" }, text);
      if (title) b.title = title;
      b.addEventListener("click", ev => act(ev, b));
      return b;
    };
    const parts = R.removed(this.layout).map(id => button("+ " + R.TILES[id].title, () => this.commit(R.add(this.layout, id)), "Put it on the area"));
    parts.push(button("+ A folder", (ev, b) => { this.folderMenu(this.menu); this.menu.openPopup(b, "before_start", 0, -4, false, false); }, "A folder's newest mails and its unread count"));
    parts.push(el(doc, "span", { class: "eg-gap" }));
    if (!R.isSuggested(this.layout)) parts.push(button("Suggested arrangement", () => this.commit(R.suggested()), "Back to how the area started: plain (Undo brings yours back)"));
    parts.push(button("Done", () => this.setArranging(false)));
    const had = doc.activeElement?.parentNode === this.bar ? doc.activeElement.textContent : null;
    this.bar.replaceChildren(...parts);
    if (had) ([...this.bar.querySelectorAll("button")].find(b => b.textContent === had) || this.bar.lastChild).focus({ preventScroll: true });
  }
  /** [popup] filled with every account's folders, in the folder list's order; one already on the area is greyed. */
  folderMenu(popup) {
    const doc = this.doc;
    popup.replaceChildren();
    for (const s of accounts()) {
      const m = xul(doc, "menu", { label: s.prettyName });
      const sub = xul(doc, "menupopup", {});
      for (const x of walk(s.rootFolder, 0, []).slice(1)) {
        const f = x.folder;
        const it = xul(doc, "menuitem", { label: " ".repeat(x.depth - 1) + nameOf(f) });
        if (R.hasFolder(this.layout, f.URI)) it.setAttribute("disabled", "true");
        it.addEventListener("command", () => { if (!this.arranging) this.setArranging(true); this.commit(R.addFolder(this.layout, f.URI)); });
        sub.appendChild(it);
      }
      if (!sub.childElementCount) continue;
      m.appendChild(sub);
      popup.appendChild(m);
    }
  }
  context(e) {
    if (e.shiftKey || e.target.closest?.("input")) return;   // the box's own menu; Shift: the engine's
    e.preventDefault();
    this.endHold();
    const doc = this.doc, popup = this.menu;
    popup.replaceChildren();
    const item = (label, fn) => { const m = xul(doc, "menuitem", { label }); m.addEventListener("command", () => { try { fn(); } catch (err) { report("menu", err); } }); popup.appendChild(m); return m; };
    const sel = this.about.getSelection();
    const text = sel && !sel.isCollapsed ? sel.toString() : "";
    if (text) item("Copy", () => Cc["@mozilla.org/widget/clipboardhelper;1"].getService(Ci.nsIClipboardHelper).copyString(text));
    const row = !this.arranging && e.target.closest?.(".eg-row, .eg-open");
    if (row) { item("Open", () => this.open(row, false)); item("Open in a new tab", () => this.open(row, true)); }
    if (popup.childElementCount) popup.appendChild(xul(doc, "menuseparator", {}));
    if (!this.arranging) item("Arrange tiles", () => this.setArranging(true));
    const add = xul(doc, "menu", { label: "Add a tile" });
    const sub = xul(doc, "menupopup", {});
    for (const id of R.removed(this.layout)) {
      const m = xul(doc, "menuitem", { label: R.TILES[id].title });
      m.addEventListener("command", () => { if (!this.arranging) this.setArranging(true); this.commit(R.add(this.layout, id)); });
      sub.appendChild(m);
    }
    const fm = xul(doc, "menu", { label: "A folder" });
    const fp = xul(doc, "menupopup", {});
    this.folderMenu(fp);
    fm.appendChild(fp);
    sub.appendChild(fm);
    add.appendChild(sub);
    popup.appendChild(add);
    const tileEl = e.target.closest?.(".eg-tile");
    if (tileEl) {
      const id = tileEl.dataset.id;
      item("Take this tile off", () => { if (!this.arranging) this.setArranging(true); this.commit(R.remove(this.layout, id)); });
    }
    popup.openPopupAtScreen(e.screenX, e.screenY, true, e);
  }

  metrics() {
    const r = this.grid.getBoundingClientRect();
    return { box: { left: r.left, top: r.top, width: r.width }, rtl: this.about.getComputedStyle(this.grid).direction == "rtl" };
  }
  cell(e) {
    const m = this.metrics();
    const c = R.cellAt(e.clientX, e.clientY, m.box, ROW, GAP);
    if (m.rtl) c.x = R.COLS - 1 - c.x;
    return c;
  }
  startDrag(tileEl, at, sizing) {
    const id = tileEl.dataset.id, t = R.tile(this.layout, id);
    if (!t) return;
    const c = this.cell(at);
    this.drag = { id, sizing, before: this.layout, dx: c.x - t.x, dy: c.y - t.y, pointer: at.pointerId };
    tileEl.classList.add("eg-held");
    try { tileEl.setPointerCapture(at.pointerId); } catch (e) {}
  }
  down(e) {
    this.endHold();
    if (e.button != 0) return;
    if (this.arranging) {
      const tileEl = e.target.closest?.(".eg-tile");
      if (!tileEl || e.target.closest(".eg-away")) return;
      this.startDrag(tileEl, e, !!e.target.closest(".eg-size"));
      e.preventDefault();
      return;
    }
    // a hold arranges wherever nothing under the pointer has a use of its own for it (GRID_PRINCIPLE.md, the hold rule)
    if (e.target.closest?.(".eg-row, .eg-open, input, button, .eg-bar")) return;
    const at = { clientX: e.clientX, clientY: e.clientY, pointerId: e.pointerId };
    const tileEl = e.target.closest?.(".eg-tile");
    this.hold = { x: e.clientX, y: e.clientY, timer: this.about.setTimeout(() => {
      this.hold = null;
      this.heldAt = Date.now();   // the click that ends this press must not also open what is under it
      this.setArranging(true);
      if (tileEl?.isConnected) this.startDrag(tileEl, at, false);
    }, HOLD_MS) };
  }
  endHold() { if (this.hold) { this.about.clearTimeout(this.hold.timer); this.hold = null; } }
  moved(e) {
    if (this.hold && Math.hypot(e.clientX - this.hold.x, e.clientY - this.hold.y) > HOLD_SLOP) this.endHold();
    const d = this.drag;
    if (!d || e.pointerId != d.pointer) return;
    const c = this.cell(e), t = R.tile(d.before, d.id);
    const next = d.sizing ? R.resize(d.before, d.id, c.x - t.x + 1, c.y - t.y + 1) : R.move(d.before, d.id, c.x - d.dx, c.y - d.dy);
    if (JSON.stringify(next) == JSON.stringify(this.layout)) return;
    this.layout = next;
    this.render();
  }
  drop(e, keepIt) {
    const d = this.drag;
    if (!d || e.pointerId != d.pointer) return;
    this.tiles.get(d.id)?.el.classList.remove("eg-held");
    const next = keepIt ? this.layout : d.before;
    this.drag = null;
    this.layout = d.before;
    this.commit(next, d.before);
  }
  clicked(e) {
    if (Date.now() - this.heldAt < 800) { this.heldAt = 0; e.preventDefault(); e.stopPropagation(); return; }
    if (this.arranging) {
      const away = e.target.closest?.(".eg-away");
      if (away) { this.commit(R.remove(this.layout, away.closest(".eg-tile").dataset.id)); e.preventDefault(); }
      return;
    }
    if (e.button != 0) return;
    const r = e.target.closest?.(".eg-row, .eg-open");
    if (!r) return;
    const sel = this.about.getSelection();
    if (sel && !sel.isCollapsed && r.contains(sel.anchorNode)) return;   // words picked out to copy, not a click to open
    this.open(r, e.ctrlKey || e.metaKey);
  }
  key(e) {
    if (!this.arranging) {
      const r = e.target.closest?.(".eg-row");
      if (r && e.key == "Enter") { this.open(r, e.ctrlKey || e.metaKey || e.altKey); e.preventDefault(); }
      return;
    }
    if (!e.target.classList?.contains("eg-tile")) return;
    const id = e.target.dataset.id, t = R.tile(this.layout, id);
    const step = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key];
    if (step) this.commit(e.shiftKey ? R.resize(this.layout, id, t.w + step[0], t.h + step[1]) : R.move(this.layout, id, t.x + step[0], t.y + step[1]));
    else if (e.key == "Delete" || e.key == "Backspace") this.commit(R.remove(this.layout, id));
    else return;
    e.preventDefault();
    e.stopPropagation();
    this.tiles.get(id)?.el.focus({ preventScroll: true });
  }
}
