/* eumail's conversation view (Jim, 2026-11-24: "still doesnt have convo views proper";
 * docs/EUMAIL.md §11). Opening a thread shows all its mails, the person's own sent ones among
 * them, as one scrolling page: oldest at the top folded to one line, the newest and the unread
 * open, quoted text folded, Reply at the end.
 *
 * Everything that shows a mail is Thunderbird's own: each open mail is one of Thunderbird's
 * about:message pages (its rendering, sanitising, sandbox, remote-content blocking, attachments,
 * OpenPGP, junk and phishing notices, its own marking as read). This file only decides which
 * mails, in what order, and how tall each page is. No text of a mail is ever put into a page of
 * ours as anything but plain text (textContent).
 *
 * Which mails: the thread in the folder's own summary; the same mails' relatives in that
 * account's Inbox and Sent; and Thunderbird's search index (Gloda) for every other folder. The
 * first is shown at once, the others join as they are found, so it works with the index off.
 *
 * A mail that has no relatives is shown exactly as Thunderbird shows it. The gear's
 * "Conversation view" (eumail.conversation) turns all of it off.
 */
const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  MailServices: "resource:///modules/MailServices.sys.mjs",
  MessageArchiver: "resource:///modules/MessageArchiver.sys.mjs",
  MailUtils: "resource:///modules/MailUtils.sys.mjs",
  MsgHdrToMimeMessage: "resource:///modules/gloda/MimeMessage.sys.mjs",
  mimeMsgToContentSnippetAndMeta: "resource:///modules/gloda/GlodaContent.sys.mjs",
  Gloda: "resource:///modules/gloda/GlodaPublic.sys.mjs",
});
const PREF = "eumail.conversation";
const MAX_OPEN_AT_START = 4;   // the newest, the chosen one and unread ones; the rest open on a click
const MAX_SLOTS_KEPT = 3;      // message pages kept for the next conversation
const FOLD_OLDER = 8;          // more mails than this: the middle ones behind one line
const F = Ci.nsMsgFolderFlags;
let H = null;                  // helpers from EumailUi (el, pref, report, strip)
export function setup(helpers) { H = helpers; }
const enabled = () => H.pref(PREF, true);

// ── which mails ──────────────────────────────────────────────────────────────────────────
function threadOf(hdr) {
  const out = [];
  try {
    const t = hdr.folder.msgDatabase.getThreadContainingMsgHdr(hdr);
    for (let i = 0; i < t.numChildren; i++) out.push(t.getChildHdrAt(i));
  } catch (e) {}
  return out.length ? out : [hdr];
}

function refsOf(hdr) {
  const out = [];
  for (let i = 0; i < hdr.numReferences; i++) out.push(hdr.getStringReference(i));
  return out;
}

/** Could this mail have relatives we do not see in its folder? Cheap; decides whether to look. */
function mayHaveMore(hdr) {
  return hdr.numReferences > 0 || !!(hdr.flags & (Ci.nsMsgMessageFlags.Replied | Ci.nsMsgMessageFlags.HasRe)) || !!(hdr.folder.flags & F.SentMail);
}

/** The relatives in the account's Inbox and Sent, from their own summaries (no index needed). */
function relatives(headers) {
  const known = new Map(headers.map(h => [h.messageId, h]));
  const ids = new Set(known.keys());
  for (const h of headers) for (const r of refsOf(h)) ids.add(r);
  const folders = new Set();
  try {
    const root = headers[0].folder.server.rootFolder;
    for (const flag of [F.Inbox, F.SentMail]) for (const f of root.getFoldersWithFlags(flag)) folders.add(f);
    for (const id of lazy.MailServices.accounts.allIdentities) {
      const f = id.fccFolderURI && lazy.MailServices.folderLookup.getFolderForURL(id.fccFolderURI);
      if (f && f.server == headers[0].folder.server) folders.add(f);
    }
  } catch (e) {}
  const found = [];
  for (const folder of folders) {
    if (folder.flags & F.Virtual) continue;
    let db; try { db = folder.msgDatabase; } catch (e) { continue; }
    if (!db) continue;
    const add = h => { if (h && !known.has(h.messageId)) { known.set(h.messageId, h); ids.add(h.messageId); found.push(h); } };
    for (const id of [...ids]) {
      const h = db.getMsgHdrForMessageID(id);
      if (h) for (const t of threadOf(h)) add(t);
    }
    // a reply just written names a mail that is not in Sent itself: the newest ones are looked through
    if (folder.flags & F.SentMail || [...folders].indexOf(folder) > 0) {
      let n = 0;
      try { for (const h of db.reverseEnumerateMessages()) { if (++n > 300) break; if (!known.has(h.messageId) && refsOf(h).some(r => ids.has(r))) add(h); } } catch (e) {}
    }
  }
  return found;
}

function openAlready(hdr) {
  try {
    const root = hdr.folder.server.rootFolder;
    return [F.Inbox, F.SentMail].every(flag => [...root.getFoldersWithFlags(flag)].every(f => f.databaseOpen));
  } catch (e) { return false; }
}

function fromIndex(hdr) {
  return new Promise(resolve => {
    const none = { onItemsAdded() {}, onItemsModified() {}, onItemsRemoved() {} };
    try {
      lazy.Gloda.getMessageCollectionForHeader(hdr, { ...none, onQueryCompleted(c) {
        const conv = c.items.at(0)?.conversation;
        if (!conv) return resolve([]);
        conv.getMessagesCollection({ ...none, onQueryCompleted(m) { resolve(m.items.map(i => i.folderMessage).filter(Boolean)); } });
      } });
    } catch (e) { resolve([]); }
  });
}

/** One copy of each mail, oldest first; the copy in the folder shown wins, the Bin's and Junk's do not count. */
function tidy(headers, folder) {
  const best = new Map();
  const rank = h => (h.folder == folder ? 0 : h.folder.flags & F.Inbox ? 1 : h.folder.flags & F.SentMail ? 2 : h.folder.flags & F.Archive ? 4 : 3);
  for (const h of headers) {
    let f; try { f = h.folder; } catch (e) { continue; }
    if (!f || (f != folder && f.flags & (F.Trash | F.Junk | F.Queue | F.Templates))) continue;
    const old = best.get(h.messageId);
    if (!old || rank(h) < rank(old)) best.set(h.messageId, h);
  }
  return [...best.values()].sort((a, b) => a.date - b.date);
}

const uriOf = h => h.folder.getUriForMsg(h);
const isDraft = h => !!(h.folder.flags & F.Drafts);
function mine(hdr) {
  const a = lazy.MailServices.headerParser.extractHeaderAddressMailboxes(hdr.author).toLowerCase();
  return lazy.MailServices.accounts.allIdentities.some(i => (i.email || "").toLowerCase() == a);
}
function nameFrom(mailbox) {
  const [m] = lazy.MailServices.headerParser.parseDecodedHeader(mailbox || "");
  return m ? m.name || m.email : "";
}
function people(list) {
  const own = new Set(lazy.MailServices.accounts.allIdentities.map(i => (i.email || "").toLowerCase()));
  const all = lazy.MailServices.headerParser.parseDecodedHeader(list || "");
  const names = all.map(m => (own.has((m.email || "").toLowerCase()) ? "me" : (m.name || m.email).split(" ")[0]));
  return names.length > 4 ? names.slice(0, 3).join(", ") + ` and ${names.length - 3} more` : names.join(", ");
}
// A date as the whole family shows it (eu-common EuDate; Jim, 2026-11-23): 2026/12/16.
const ymd = d => d.getFullYear() + "/" + String(d.getMonth() + 1).padStart(2, "0") + "/" + String(d.getDate()).padStart(2, "0");
function when(hdr, long) {
  const d = new Date(hdr.date / 1000), now = new Date();
  if (long) return ymd(d) + " " + d.toLocaleTimeString(undefined, { timeStyle: "short" });
  if (d.toDateString() == now.toDateString()) return d.toLocaleTimeString(undefined, { timeStyle: "short" });
  return ymd(d);
}

function snippet(hdr, put) {
  const p = hdr.getStringProperty("preview");
  if (p) return put(p);
  // only what is on this computer is read for it: folding a conversation never downloads a mail
  if (hdr.folder.server.type == "imap" && !(hdr.flags & Ci.nsMsgMessageFlags.Offline)) return undefined;
  try {
    lazy.MsgHdrToMimeMessage(hdr, null, (h, mime) => {
      if (!mime) return;
      try { put((lazy.mimeMsgToContentSnippetAndMeta(mime, hdr.folder, 140)[0] || "").replace(/\s+/g, " ").trim()); } catch (e) {}
    }, false, { saneBodySize: true });
  } catch (e) {}
  return undefined;
}

// ── what one mail can be asked to do: always that mail, whatever the list has selected ─────
const COMPOSE = {
  cmd_reply: "ReplyToSender", cmd_replySender: "ReplyToSender", cmd_replyall: "ReplyAll", cmd_replylist: "ReplyToList",
  cmd_forward: "ForwardInline", cmd_forwardInline: "ForwardInline", cmd_forwardAttachment: "ForwardAsAttachment",
  cmd_redirect: "Redirect", cmd_editAsNew: "EditAsNew", cmd_editDraftMsg: "Draft",
};
export function compose(top, hdr, cmd) {
  if (cmd == "cmd_forward" && Services.prefs.getIntPref("mail.forward_message_mode", 0) == 0) cmd = "cmd_forwardAttachment";
  if (isDraft(hdr) && cmd != "cmd_editAsNew" && !cmd.startsWith("cmd_forward")) cmd = "cmd_editDraftMsg";
  return top.ComposeMessage(Ci.nsIMsgCompType[COMPOSE[cmd]], Ci.nsIMsgCompFormat.Default, hdr.folder, [uriOf(hdr)]);
}
function byFolder(headers) {
  const m = new Map();
  for (const h of headers) { if (!m.has(h.folder)) m.set(h.folder, []); m.get(h.folder).push(h); }
  return m;
}
export function remove(top, headers, forever) {
  for (const [f, l] of byFolder(headers)) f.deleteMessages(l, top.msgWindow, !!forever, false, null, true);
}
export function archive(top, headers) {
  const ok = headers.filter(h => lazy.MessageArchiver.canArchive([h], true));
  if (!ok.length) return false;
  const a = new lazy.MessageArchiver();
  a.msgWindow = top.msgWindow;
  a.archiveMessages(ok);
  return true;
}
const markRead = (headers, yes) => { for (const [f, l] of byFolder(headers)) f.markMessagesRead(l, yes); };
const star = (headers, yes) => { for (const [f, l] of byFolder(headers)) f.markMessagesFlagged(l, yes); };

// ── inside one open mail: Thunderbird's page, told where it stands ─────────────────────────
const PAGE_CSS = `
  :root[eumail-conv] #singleMessage { display: none; }
  :root[eumail-conv][eumail-details] #singleMessage { display: flex; border-bottom: none; }
  :root[eumail-conv], :root[eumail-conv] body, :root[eumail-conv] #messagepanebox, :root[eumail-conv] #messagepane { background-color: transparent !important; }
  :root[eumail-conv] #messagepanebox > splitter { display: none; }
`;
const MAIL_CSS = `
  html, body { height: auto !important; min-height: 0 !important; overflow-y: hidden !important; }
  @media screen { [eumail-quoted]:not([eumail-open]) { display: none !important; } }
  @media print { .eumail-quote-toggle { display: none !important; } }
  .eumail-quote-toggle { all: unset !important; display: inline-block !important; margin: 6px 0 !important; padding: 0 10px !important;
    border-radius: 999px !important; font: 600 12px/20px sans-serif !important; letter-spacing: 1px !important; cursor: pointer !important;
    background: rgba(212, 134, 10, 0.18) !important; color: inherit !important; }
  .eumail-quote-toggle:hover { background: rgba(212, 134, 10, 0.32) !important; }
  .eumail-quote-toggle:focus-visible { outline: 2px solid #D4860A !important; }
`;
const sheet = css => "data:text/css;charset=utf-8," + encodeURIComponent(css);

const QUOTES = 'blockquote[type="cite"], .gmail_quote_container, .gmail_quote, .yahoo_quoted, #divRplyFwdMsg, #appendonsend';
const textIn = n => (n.nodeType == 3 ? n.data : n.nodeType == 1 && !/^(style|script|title|head)$/i.test(n.localName) ? n.textContent : "").replace(/[\s ​]+/g, "");
/** "On Thursday, Anna wrote:" at the end of the text before a quote, made a piece that folds too. */
function introLine(doc, q) {
  let n = q.previousSibling;
  while (n && !textIn(n)) n = n.previousSibling;
  while (n && n.nodeType == 1) { n = n.lastChild; while (n && !textIn(n)) n = n.previousSibling; }
  if (!n || n.nodeType != 3) return null;
  const m = /(?:^|\n)([^\n]{3,200}[:：])\s*$/.exec(n.data);
  if (!m || m.index + (n.data[m.index] == "\n" ? 1 : 0) == 0 && !textIn(n.parentNode.previousSibling || n)) return null;
  const at = n.data.length - m[0].length;
  if (!n.data.slice(0, at).trim()) return null;
  const rest = n.splitText(at), span = doc.createElement("span");
  rest.replaceWith(span); span.append(rest);
  return span;
}
/** Folds the quoted mail at the end of a mail behind "•••"; a quote answered in between stays. */
export function foldQuote(doc) {
  const body = doc.body;
  if (!body || body.querySelector(".eumail-quote-toggle")) return false;
  const all = [...body.querySelectorAll(QUOTES)].filter(q => !q.parentElement.closest(QUOTES));
  for (const q of all) {
    const tail = q.id == "divRplyFwdMsg" || q.id == "appendonsend";   // Outlook: what follows is the quote
    // everything after it, up to the body, says nothing of its own
    let ok = true;
    if (!tail) {
      for (let n = q; n != body && ok; n = n.parentElement) {
        for (let s = n.nextSibling; s && ok; s = s.nextSibling) {
          if (textIn(s) && !(s.nodeType == 1 && (s.matches(QUOTES) || s.matches(".moz-signature") || s.querySelector(QUOTES)))) ok = false;
        }
      }
    }
    if (!ok) continue;
    let first = q, prev = q.previousSibling;
    while (prev && !textIn(prev) && prev.nodeType != 1) prev = prev.previousSibling;
    if (prev && prev.nodeType == 1 && prev.matches(".moz-cite-prefix, .gmail_attr")) first = prev;
    // and something of the mail's own stands before it
    const range = doc.createRange();
    range.setStart(body, 0); range.setEndBefore(first);
    // (Thunderbird keeps the mail's header in the page for printing; it is not the mail's words)
    const printed = [...body.querySelectorAll(".moz-main-header, .moz-header-part1, .moz-header-part2, .moz-header-part3")].at(-1);
    if (printed && first.compareDocumentPosition(printed) & 2) range.setStartAfter(printed.closest("table") || printed);
    if (!range.toString().replace(/\s+/g, "") && !body.querySelector("img")) return false;
    const hide = [];
    if (first == q) { const line = introLine(doc, q); if (line) hide.push(line); }
    for (let s = first; s; s = s.nextSibling) {
      if (s.nodeType == 1) { if (!s.matches(".moz-signature")) hide.push(s); }
      else if (s.nodeType == 3 && tail && textIn(s)) { const w = doc.createElement("span"); s.replaceWith(w); w.append(s); hide.push(w); s = w; }
    }
    const b = doc.createElement("button");
    b.className = "eumail-quote-toggle"; b.type = "button"; b.textContent = "•••";
    b.title = "Show quoted text"; b.setAttribute("aria-expanded", "false");
    first.before(b);
    for (const n of hide) n.setAttribute("eumail-quoted", "");
    return true;
  }
  return false;
}
function toggleQuote(e) {
  const b = e.target?.closest?.(".eumail-quote-toggle");
  if (!b) return false;
  const open = b.getAttribute("aria-expanded") != "true";
  b.setAttribute("aria-expanded", String(open));
  b.title = open ? "Hide quoted text" : "Show quoted text";
  for (const n of b.ownerDocument.querySelectorAll("[eumail-quoted]")) n.toggleAttribute("eumail-open", open);
  return true;
}

class Slot { // one about:message page, kept and reused (moving it in the page would reload it: CSS order places it)
  constructor(view) {
    this.view = view;
    const doc = view.doc;
    this.box = H.el(doc, "div", { class: "ec-body", hidden: "hidden" });
    this.browser = doc.createXULElement("browser");
    this.browser.setAttribute("src", "about:message");
    this.browser.setAttribute("class", "ec-browser");
    this.box.appendChild(this.browser);
    view.list.appendChild(this.box);
    this.hdr = null;
    this.ready = view.until(() => this.win?.location.href == "about:message" && this.win.document.readyState == "complete" && typeof this.win.displayMessage == "function")
      .then(() => this.prepare());
  }
  get win() { return this.browser.contentWindow; }
  get pane() { return this.win?.document.getElementById("messagepane"); }

  prepare() {
    const win = this.win, doc = win.document;
    doc.documentElement.setAttribute("eumail-conv", "");
    win.windowUtils.loadSheetUsingURIString(sheet(PAGE_CSS), win.windowUtils.AUTHOR_SHEET);
    win.addEventListener("MsgLoaded", () => this.loaded());
    for (const t of ["smimeprocessed", "openpgpprocessed"]) doc.addEventListener(t, () => this.secured(), true);
    this.pane.addEventListener("click", e => { if (e.button == 0 && toggleQuote(e)) { e.preventDefault(); this.measureSoon(); } }, true);
    this.pane.addEventListener("focus", () => this.view.aim(this.hdr), true);
    this.pane.addEventListener("mousedown", () => this.view.aim(this.hdr), true);
    const ro = new win.ResizeObserver(() => this.measureSoon());
    for (const n of doc.getElementById("messagepanebox").children) if (n != this.pane) ro.observe(n);
    ro.observe(this.box);
    this.commands(win.commandController);
  }
  /** The page's own commands act on ITS mail (Thunderbird's would act on the list's selection). */
  commands(cc) {
    const top = this.view.top, me = () => this.hdr;
    const ours = {
      cmd_archive: () => archive(top, [me()]),
      cmd_delete: () => remove(top, [me()]), cmd_deleteMessage: () => remove(top, [me()]),
      cmd_shiftDelete: () => this.view.forever([me()]), cmd_shiftDeleteMessage: () => this.view.forever([me()]),
      cmd_markAsFlagged: () => star([me()], !me().isFlagged),
      cmd_markAsRead: () => markRead([me()], true), cmd_markAsUnread: () => markRead([me()], false), cmd_toggleRead: () => markRead([me()], !me().isRead),
      cmd_moveMessage: folder => this.view.move([me()], folder), cmd_copyMessage: folder => this.view.copy([me()], folder),
      cmd_openMessage: () => this.view.openInTab(me()),
    };
    for (const c in COMPOSE) ours[c] = () => compose(top, me(), c);
    const can = c => {
      const h = me();
      if (!h) return false;
      if (c == "cmd_archive") return lazy.MessageArchiver.canArchive([h], true);
      if (c == "cmd_editDraftMsg") return isDraft(h);
      if (c == "cmd_replylist") return !!this.win.currentHeaderData?.["list-post"];
      if (/elete|moveMessage/.test(c)) return h.folder.canDeleteMessages;
      if (c == "cmd_markAsRead") return !h.isRead;
      if (c == "cmd_markAsUnread") return h.isRead;
      if (c in COMPOSE) return lazy.MailServices.accounts.allIdentities.length > 0;
      return true;
    };
    const isEnabled = cc.isCommandEnabled, doIt = cc.doCommand;
    cc.isCommandEnabled = function (c) { return Object.hasOwn(ours, c) ? can(c) : isEnabled.call(this, c); };
    cc.doCommand = function (c, ...a) {
      if (!Object.hasOwn(ours, c)) return doIt.call(this, c, ...a);
      if (can(c)) return ours[c](...a);
      return undefined;
    };
  }
  async show(hdr) {
    this.hdr = hdr;
    this.box.hidden = false;
    this.shownAt = ChromeUtils.now();
    await this.ready;
    if (this.hdr != hdr) return;
    this.win.document.documentElement.removeAttribute("eumail-details");
    // the folder's own view where the mail is in it; a mail of another folder opens that folder's
    const about = this.view.about;
    const here = about.gViewWrapper && hdr.folder == about.gFolder;
    this.win.displayMessage(uriOf(hdr), here ? about.gViewWrapper : this.view.wrapperFor(this.win, hdr));
  }
  hide() {
    this.hdr = null;
    this.box.hidden = true;
    this.box.style.removeProperty("height");
    try { if (this.win?.gMessageURI) this.win.displayMessage(); } catch (e) {}
  }
  loaded() {
    if (!this.hdr) return;
    const doc = this.pane.contentDocument;
    try {
      doc.defaultView.windowUtils.loadSheetUsingURIString(sheet(MAIL_CSS), doc.defaultView.windowUtils.AGENT_SHEET);
      foldQuote(doc);
    } catch (e) { H.report("conversation quote", e); }
    this.mailRO?.disconnect();
    this.mailRO = new this.win.ResizeObserver(() => this.measureSoon());
    if (doc.body) this.mailRO.observe(doc.body);
    this.measureSoon();
    doc.defaultView.addEventListener("load", () => this.measureSoon(), { capture: true, once: true });
    this.view.mailShown(this);
  }
  /** A signed or encrypted mail shows Thunderbird's header, which says so. */
  secured() {
    const b = this.win.document.getElementById("encryptionTechBtn");
    if (b && !b.hidden && b.getBoundingClientRect) this.win.document.documentElement.setAttribute("eumail-details", "");
    this.measureSoon();
  }
  measureSoon() {
    if (this.pending) return;
    this.pending = this.view.about.requestAnimationFrame(() => { this.pending = 0; this.measure(); });
  }
  measure() {
    if (!this.hdr || this.box.hidden) return;
    const doc = this.pane?.contentDocument, body = doc?.body;
    if (!body) return;
    const win = doc.defaultView, cs = win.getComputedStyle(body), top = body.getBoundingClientRect().top;
    const range = doc.createRange(); range.selectNodeContents(body);
    let h = Math.max(body.getBoundingClientRect().height, range.getBoundingClientRect().bottom - top) + parseFloat(cs.marginTop) + parseFloat(cs.marginBottom);
    if (doc.documentElement.scrollWidth > doc.documentElement.clientWidth) h += 14;   // a wide mail scrolls sideways
    let around = 0;
    for (const n of this.win.document.getElementById("messagepanebox").children) if (n != this.pane && n.localName != "splitter") around += n.getBoundingClientRect().height;
    const px = Math.min(60000, Math.ceil(h + around) + 2);
    if (Math.abs(px - (this.height || 0)) < 1 && this.box.style.height) return;
    this.height = px;
    this.box.style.height = px + "px";
    this.view.toCard();
  }
}

// ── the page ─────────────────────────────────────────────────────────────────────────────
export class ConversationView {
  constructor(about) {
    this.about = about; this.doc = about.document; this.top = about.browsingContext.topChromeWindow;
    this.headers = []; this.cards = new Map(); this.slots = []; this.gen = 0; this.target = null; this.allShown = false;
    const doc = this.doc, el = (t, a) => H.el(doc, t, a);
    // loaded as the program's own sheet: a plain <link> to resource:// may not show Thunderbird's icons
    about.windowUtils.loadSheetUsingURIString("resource://eumail-ui/conversation.css", about.windowUtils.AUTHOR_SHEET);
    this.root = el("div", { id: "eumailConversation", hidden: "hidden", role: "region", "aria-label": "Conversation" });
    const head = el("header", { class: "ec-head" });
    this.title = el("h1", { class: "ec-subject" });
    this.count = el("span", { class: "ec-count" });
    const acts = el("div", { class: "ec-acts" });
    const button = (cls, label, fn) => {
      const b = el("button", { type: "button", class: "ec-icon " + cls, title: label, "aria-label": label });
      b.addEventListener("click", e => { e.stopPropagation(); try { fn(e, b); } catch (x) { H.report("conversation", x); } });
      return b;
    };
    this.button = button;
    this.bArchive = button("ec-i-archive", "Archive the conversation", () => this.whole("cmd_archive"));
    this.bDelete = button("ec-i-delete", "Delete the conversation", () => this.whole("cmd_delete"));
    acts.append(
      button("ec-i-unread", "Mark unread", () => this.whole("unread")),
      this.bArchive, this.bDelete,
      button("ec-i-all", "Open or fold all mails", () => this.toggleAll()),
      button("ec-i-more", "More", (e, b) => this.menu(b, null)),
      button("ec-i-close", "Close (Esc)", () => about.eumailCloseMail?.()));
    const words = el("div", { class: "ec-words" });
    words.append(this.title, this.count);
    head.append(words, acts);
    this.scroller = el("div", { class: "ec-scroll", tabindex: "0" });
    this.list = el("div", { class: "ec-list", role: "list" });
    this.older = el("button", { type: "button", class: "ec-older", hidden: "hidden" });
    this.older.addEventListener("click", () => { this.allShown = true; this.lay(); });
    this.list.appendChild(this.older);
    this.foot = el("div", { class: "ec-foot" });
    for (const [label, cmd, cls] of [["Reply", "cmd_reply", "ec-i-reply"], ["Reply all", "cmd_replyall", "ec-i-replyall"], ["Forward", "cmd_forward", "ec-i-forward"]]) {
      const b = el("button", { type: "button", class: "ec-tonal " + cls, "data-cmd": cmd });
      b.textContent = label;
      b.addEventListener("click", () => { const h = this.newest(); if (h) compose(this.top, h, cmd); });
      this.foot.appendChild(b);
    }
    this.list.appendChild(this.foot);
    this.scroller.appendChild(this.list);
    this.root.append(head, this.scroller);
    about.messagePane.appendChild(this.root);
    this.hook();
  }
  until(fn) {
    const win = this.about;
    return new Promise(resolve => {
      const go = () => { let v = false; try { v = fn(); } catch (e) {} if (v || win.closed) resolve(v); else win.setTimeout(go, 15); };
      go();
    });
  }
  get visible() { return !this.root.hidden; }

  hook() {
    const about = this.about, pane = about.messagePane;
    const stock = {};
    for (const n of ["displayMessage", "displayMessages", "clearAll", "displayWebPage", "visibleMessagePaneBrowser", "browserPaneVisible", "onFindCommand"]) {
      if (typeof pane[n] != "function") throw new Error("message pane: no " + n);
      stock[n] = pane[n].bind(pane);
    }
    this.stock = stock;
    pane.displayMessage = uri => {
      try { if (uri && this.one(uri)) return undefined; } catch (e) { H.report("conversation", e); }
      this.hide();
      return stock.displayMessage(uri);
    };
    pane.displayMessages = (messages = []) => {
      try { if (messages.length && this.many(messages)) return undefined; } catch (e) { H.report("conversation", e); }
      this.hide();
      return stock.displayMessages(messages);
    };
    pane.clearAll = o => { this.hide(); return stock.clearAll(o); };
    pane.displayWebPage = (...a) => { this.hide(); return stock.displayWebPage(...a); };
    pane.visibleMessagePaneBrowser = () => (this.visible ? this.slotOf(this.aimed())?.pane ?? null : stock.visibleMessagePaneBrowser());
    pane.browserPaneVisible = () => this.visible || stock.browserPaneVisible();
    pane.onFindCommand = () => {
      const s = this.visible && this.slotOf(this.aimed());
      return s ? s.win.document.getElementById("findToolbar").onFindCommand() : stock.onFindCommand();
    };
    // Reply, Forward… of the window (toolbar, menus, Ctrl+R, Gmail's r a f) while a conversation shows
    const cc = about.commandController, isEnabled = cc.isCommandEnabled, doIt = cc.doCommand, me = this;
    cc.isCommandEnabled = function (c) {
      if (me.visible && Object.hasOwn(COMPOSE, c) && c != "cmd_editDraftMsg") return c == "cmd_replylist" ? !!me.slotOf(me.aimed())?.win?.currentHeaderData?.["list-post"] : !!me.aimed();
      return isEnabled.call(this, c);
    };
    cc.doCommand = function (c, ...a) {
      if (me.visible && Object.hasOwn(COMPOSE, c) && c != "cmd_editDraftMsg") return compose(me.top, me.aimed(), c);
      if (me.visible && c == "cmd_space") return me.space(a[0]);
      return doIt.call(this, c, ...a);
    };
    const refresh = () => { if (this.visible) { about.clearTimeout(this.rt); this.rt = about.setTimeout(() => this.refresh(), 150); } };
    this.mfn = {
      QueryInterface: ChromeUtils.generateQI(["nsIMsgFolderListener"]),
      msgAdded: h => { if (this.visible && refsOf(h).some(r => this.cards.has(r))) refresh(); },
      msgsClassified() {}, msgsJunkStatusChanged() {}, msgUnincorporatedMoved() {}, folderAdded() {}, folderDeleted() {}, folderMoveCopyCompleted() {}, folderRenamed() {}, folderCompactStart() {}, folderCompactFinish() {}, folderReindexTriggered() {}, msgKeyChanged() {},
      msgsDeleted: refresh, msgsMoveCopyCompleted: refresh,
    };
    const N = Ci.nsIMsgFolderNotificationService;
    lazy.MailServices.mfn.addListener(this.mfn, N.msgAdded | N.msgsDeleted | N.msgsMoveCopyCompleted);
    this.fl = {
      QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
      onFolderPropertyFlagChanged: h => { const c = this.visible && this.cards.get(h.messageId); if (c) this.state(c); },
      onFolderAdded() {}, onFolderRemoved() {}, onMessageAdded() {}, onMessageRemoved() {}, onFolderPropertyChanged() {}, onFolderIntPropertyChanged() {}, onFolderBoolPropertyChanged() {}, onFolderEvent() {}, onFolderUnicharPropertyChanged() {},
    };
    lazy.MailServices.mailSession.AddFolderListener(this.fl, Ci.nsIFolderListener.propertyFlagChanged);
    about.addEventListener("unload", () => {
      try { lazy.MailServices.mfn.removeListener(this.mfn); lazy.MailServices.mailSession.RemoveFolderListener(this.fl); } catch (e) {}
    }, { once: true });
    // the first message page is made while nothing is asked of the program, so the first mail opens fast
    about.requestIdleCallback(() => { if (enabled() && !this.slots.length) this.slots.push(new Slot(this)); }, { timeout: 4000 });
  }

  collapsed() { return this.about.messagePane.classList.contains("collapsed-by-splitter"); }

  /** One row chosen. True = the conversation shows it (or will in a moment). */
  one(uri) {
    if (!enabled() || this.collapsed() || /^(file|news)/.test(uri)) return false;
    const hdr = lazy.MailServices.messageServiceFromURI(uri).messageURIToMsgHdr(uri);
    if (!hdr?.folder || hdr.folder.server.type == "rss" || hdr.folder.flags & (F.Drafts | F.Templates | F.Queue)) return false;
    if (this.visible && this.cards.has(hdr.messageId) && this.folder == this.about.gFolder) {
      this.stockCount(); this.target = hdr; this.focus(hdr); return true;
    }
    ++this.gen;
    const list = tidy(threadOf(hdr), hdr.folder);
    if (list.length > 1) { this.open(list, hdr); return true; }
    if (!mayHaveMore(hdr)) return false;
    // one mail here, but its relatives may be elsewhere (my own reply in Sent). Those in the account's Inbox and
    // Sent are read from their summaries now, so such a mail opens as its conversation at once (2026-12-01: it
    // opened as the plain mail first and turned into the conversation a moment later, "loads one way then
    // corrects"); only the index's further finds come later, and turn it into a conversation then
    const near = tidy([hdr, ...relatives([hdr])], hdr.folder);
    if (near.length > 1) { this.open(near, hdr); return true; }
    this.about.setTimeout(async () => {
      const gen = this.gen;   // (the plain view taking over counted up once more)
      const still = () => { const v = this.about.gDBView; return v?.numSelected == 1 && v.URIForFirstSelectedMessage == uri; };
      if (!still()) return;
      const more = await fromIndex(hdr);
      const all = tidy([hdr, ...more], hdr.folder);
      if (gen == this.gen && all.length > 1 && still()) this.open(all, hdr);
    }, 0);
    return false;
  }
  /** Several mails: a folded thread is a conversation; a hand-made selection is Thunderbird's summary. */
  many(messages) {
    if (!enabled() || this.collapsed() || this.about.gDBView?.selection.count != 1 || this.about.gViewWrapper?.showGroupedBySort) return false;
    const list = tidy([...messages, ...threadOf(messages[0])], messages[0].folder);
    if (list.length < 2) return false;
    ++this.gen;
    this.open(list, null);
    return true;
  }
  stockCount() { this.about.messagePane.dispatchEvent(new this.about.CustomEvent("request-count-update", { bubbles: true })); }

  open(list, chosen) {
    const about = this.about, pane = about.messagePane, gen = this.gen;
    this.t0 = ChromeUtils.now();
    const again = this.visible && list.some(h => this.cards.has(h.messageId));
    if (!pane.messageBrowser.hidden || !pane.multiMessageBrowser.hidden || !pane.webBrowser.hidden) {
      const start = this.root.hidden;
      this.stock.displayMessage();               // Thunderbird's own panes away
      pane.clearWebPage();
      if (!start) this.root.hidden = false;
    } else this.stockCount();
    if (!again) { this.reset(); this.scroller.scrollTop = 0; }
    // relatives in Inbox and Sent join at once where those summaries are already open (they are,
    // after the first conversation): the newest mail, often one's own, is then open from the start
    const quick = openAlready(list[0]);
    if (quick) list = tidy([...list, ...relatives(list)], list[0].folder == about.gFolder ? about.gFolder : list[0].folder);
    this.folder = about.gFolder; this.seed = list.at(-1); this.target = chosen;
    this.root.hidden = false;
    this.set(list, chosen);
    if (!again) {
      const unread = list.filter(h => !h.isRead);
      const open = new Set([list.at(-1), chosen, ...unread].filter(Boolean));
      for (const h of [...open].slice(0, MAX_OPEN_AT_START)) this.expand(h, true);
      this.focus(chosen || unread[0] || list.at(-1), true);
    } else if (chosen) this.focus(chosen);
    about.setTimeout(async () => {
      const more = quick ? [] : relatives(list);
      if (gen != this.gen) return;
      if (more.length) this.joined(tidy([...this.headers, ...more], this.seed.folder));
      const found = await fromIndex(this.seed);
      if (gen != this.gen || !this.visible) return;
      const have = this.headers.length, all = tidy([...this.headers, ...found], this.seed.folder);
      if (all.length != have) this.joined(all);
    }, 30);
  }
  /** Mails found a moment later: if one of them is the newest, it is open like any newest. */
  joined(list) {
    const was = this.newest();
    this.set(list);
    if (this.newest() != was) this.expand(this.newest());
  }
  reset() {
    this.list.style.removeProperty("min-height");
    for (const s of this.slots) s.hide();
    for (const c of this.cards.values()) c.el.remove();
    this.cards.clear(); this.headers = []; this.allShown = false;
    while (this.slots.length > MAX_SLOTS_KEPT) this.slots.pop().box.remove();
  }
  hide() {
    ++this.gen;
    if (this.root.hidden) return;
    this.root.hidden = true;
    this.target = null;
    this.reset();
  }
  /** Mails came, went or moved: what is open stays open. */
  refresh() {
    const all = new Map();
    const add = h => { try { if (h && h.folder && h.folder.msgDatabase.containsKey(h.messageKey)) all.set(h.folder.URI + h.messageKey, h); } catch (e) {} };
    for (const h of this.headers) add(h);
    const alive = [...all.values()];
    if (!alive.length) { this.about.eumailCloseMail?.(); return; }
    for (const h of alive.slice()) for (const t of threadOf(h)) add(t);
    for (const h of relatives(alive)) add(h);
    this.set(tidy([...all.values()], this.about.gFolder || this.seed.folder));
  }

  set(list) {
    const ids = new Set(list.map(h => h.messageId));
    for (const [id, c] of [...this.cards]) if (!ids.has(id)) { this.fold(c); c.el.remove(); this.cards.delete(id); }
    this.headers = list;
    list.forEach(h => {
      const c = this.cards.get(h.messageId);
      if (!c) this.cards.set(h.messageId, this.card(h));
      else if (c.hdr.folder != h.folder || c.hdr.messageKey != h.messageKey) { c.hdr = h; if (c.slot) c.slot.show(h); this.state(c); }
    });
    const subject = this.seed?.mime2DecodedSubject || list.at(-1).mime2DecodedSubject;
    this.title.textContent = subject || "(no subject)";
    this.count.textContent = list.length == 1 ? "1 mail" : list.length + " mails";
    this.lay();
  }
  /** Order (by date) and, in a long conversation, the fold of the middle. */
  lay() {
    const n = this.headers.length, fold = !this.allShown && n > FOLD_OLDER;
    let hidden = 0;
    this.headers.forEach((h, i) => {
      const c = this.cards.get(h.messageId);
      c.el.style.order = i * 2 + 2;
      if (c.slot) c.slot.box.style.order = i * 2 + 3;
      const hide = fold && i > 0 && i < n - 3 && !c.slot;
      c.el.hidden = hide;
      if (hide) hidden++;
    });
    this.older.hidden = !hidden;
    this.older.textContent = hidden == 1 ? "1 older mail" : `${hidden} older mails`;
    this.older.style.order = 3;
    this.foot.style.order = n * 2 + 10;
    const newest = this.newest();
    // Reply and Reply all stand side by side on every mail (Jim, 2026-12-08: "both are equally important,
    // shouldn't prioritise one"). Reply all used to be hidden when the mail had one recipient.
    this.foot.querySelector('[data-cmd="cmd_replyall"]').hidden = !newest;
    for (const b of this.foot.children) if (b.dataset.cmd == "cmd_reply") b.textContent = newest && !mine(newest) ? "Reply to " + nameFrom(newest.mime2DecodedAuthor) : "Reply";
  }
  card(hdr) {
    const doc = this.doc, el = (t, a) => H.el(doc, t, a);
    const c = { hdr, slot: null };
    c.el = el("div", { class: "ec-card", role: "listitem" });
    const own = mine(hdr), name = own ? "Me" : nameFrom(hdr.mime2DecodedAuthor) || "(unknown)";
    const av = el("span", { class: "ec-avatar" + (own ? " own" : ""), "aria-hidden": "true" });
    av.textContent = (nameFrom(hdr.mime2DecodedAuthor) || "?").trim().charAt(0).toUpperCase();
    const main = el("button", { type: "button", class: "ec-main", "aria-expanded": "false" });
    const line1 = el("span", { class: "ec-line" });
    const who = el("span", { class: "ec-name" }); who.textContent = name;
    // the hover on a mail's line says who it is from and to in full, name and address (a folded mail shows the name alone)
    const people = [["From", hdr.mime2DecodedAuthor], ["To", hdr.mime2DecodedRecipients], ["Cc", hdr.ccList]].filter(x => x[1]).map(x => x[0] + ": " + x[1]).join("\n");
    who.title = people; line1.title = people;
    c.draft = el("span", { class: "ec-draft" }); c.draft.textContent = isDraft(hdr) ? "Draft" : ""; c.draft.hidden = !isDraft(hdr);
    c.place = el("span", { class: "ec-place" });
    const addr = el("span", { class: "ec-addr" });
    addr.textContent = own ? "" : lazy.MailServices.headerParser.extractHeaderAddressMailboxes(hdr.author);
    line1.append(who, addr, c.draft, c.place);
    c.sub = el("span", { class: "ec-sub" });
    main.append(line1, c.sub);
    const clip = el("span", { class: "ec-clip ec-i-clip", title: "Has attachments" });
    clip.hidden = !(hdr.flags & Ci.nsMsgMessageFlags.Attachment);
    c.date = el("time", { class: "ec-date", title: when(hdr, true) }); c.date.textContent = when(hdr);
    c.star = this.button("ec-i-star", "Star", () => star([c.hdr], !c.hdr.isFlagged));
    c.reply = this.button("ec-i-reply", "Reply", () => compose(this.top, c.hdr, "cmd_reply"));
    c.replyAll = this.button("ec-i-replyall", "Reply all", () => compose(this.top, c.hdr, "cmd_replyall"));
    c.more = this.button("ec-i-more", "More", (e, b) => this.menu(b, c.hdr));
    c.el.append(av, main, clip, c.date, c.star, c.reply, c.replyAll, c.more);
    c.main = main;
    const flip = () => {
      if (isDraft(c.hdr)) return compose(this.top, c.hdr, "cmd_editDraftMsg");
      this.aim(c.hdr);
      return c.slot ? this.fold(c) : this.expand(c.hdr);
    };
    main.addEventListener("click", flip);
    c.el.addEventListener("click", e => { if (e.target == c.el || e.target == av || e.target == c.date) flip(); });
    c.text = "";
    snippet(hdr, t => { c.text = t; if (!c.slot) c.sub.textContent = t; });
    this.list.appendChild(c.el);
    this.state(c);
    return c;
  }
  state(c) {
    const h = c.hdr;
    c.el.classList.toggle("unread", !h.isRead);
    c.el.classList.toggle("starred", h.isFlagged);
    c.star.title = h.isFlagged ? "Remove the star" : "Star";
    c.star.setAttribute("aria-pressed", String(h.isFlagged));
    const other = this.folder && h.folder != this.folder && !(h.folder.flags & F.SentMail && mine(h)) && !isDraft(h);
    c.place.textContent = other ? h.folder.localizedName || h.folder.prettyName || h.folder.name : "";
    c.place.hidden = !other;
  }
  expand(hdr, quiet) {
    const c = this.cards.get(hdr.messageId);
    if (!c || c.slot || isDraft(hdr)) return;
    let s = this.slots.find(x => !x.hdr);
    if (!s) { s = new Slot(this); this.slots.push(s); }
    c.slot = s;
    c.el.classList.add("open");
    c.main.setAttribute("aria-expanded", "true");
    const to = people(c.hdr.mime2DecodedRecipients), cc = people(c.hdr.ccList);
    c.sub.textContent = (to ? "to " + to : "") + (cc ? ", cc " + cc : "");
    c.date.textContent = when(c.hdr, true);
    s.box.style.order = (Number(c.el.style.order) || 0) + 1;
    s.show(c.hdr).catch(e => H.report("conversation mail", e));
    if (!quiet) this.lay();
  }
  fold(c) {
    if (!c.slot) return;
    const s = c.slot; c.slot = null;
    c.el.classList.remove("open");
    c.main.setAttribute("aria-expanded", "false");
    c.sub.textContent = c.text;
    c.date.textContent = when(c.hdr);
    s.hide();
  }
  toggleAll() {
    const shut = this.headers.map(h => this.cards.get(h.messageId)).filter(c => !c.slot && !isDraft(c.hdr));
    if (shut.length) { this.allShown = true; for (const c of shut) this.expand(c.hdr, true); this.lay(); }
    else for (const h of this.headers.slice(0, -1)) this.fold(this.cards.get(h.messageId));
  }
  /** Scrolls the mail's line to the top and opens it. */
  focus(hdr, first) {
    this.target = hdr;
    this.expand(hdr, first);
    this.lay();
    const c = this.cards.get(hdr.messageId);
    if (!c) return;
    this.scrollTo = c;
    this.stay = ChromeUtils.now() + 1500;
    this.toCard();
    // and again once the cards just made are laid out, before they are first drawn
    this.about.requestAnimationFrame(() => this.toCard());
  }
  toCard() {
    const c = this.scrollTo;
    if (!c || ChromeUtils.now() > this.stay) { this.scrollTo = null; return; }
    const i = this.headers.indexOf(c.hdr);
    // room below the mail looked at from the first frame (2026-12-01, "not quite buggy but not pleasant"): it went to the
    // top only once its mail had loaded and was tall enough to scroll there, then moved again with each height that came
    // in; with a page's height of room under it, it is at the top at once and stays there while its mail draws
    const at = i <= 0 ? 0 : c.el.offsetTop - this.list.offsetTop - 6;
    if (at > 0) this.list.style.minHeight = Math.ceil(at + this.scroller.clientHeight) + "px";
    this.scroller.scrollTop = at;
  }
  /** A mail above the one being looked at got its height: the one being looked at stays put. */
  mailShown(slot) {
    this.toCard();
    this.root.dispatchEvent(new this.about.CustomEvent("eumailMailShown", { bubbles: true, detail: { id: slot.hdr.messageId, ms: ChromeUtils.now() - slot.shownAt, all: ChromeUtils.now() - this.t0 } }));
  }
  aim(hdr) { if (hdr) this.target = hdr; }
  aimed() { return (this.target && this.cards.has(this.target.messageId) && this.target) || this.newest(); }
  newest() { return this.headers.filter(h => !isDraft(h)).at(-1) || this.headers.at(-1); }
  slotOf(hdr) { return hdr ? this.cards.get(hdr.messageId)?.slot : null; }
  space(event) {
    const s = this.scroller, page = s.clientHeight * 0.9;
    this.scrollTo = null;
    if (event?.shiftKey) { s.scrollBy({ top: -page }); return; }
    if (Math.ceil(s.scrollTop + s.clientHeight) < s.scrollHeight - 2) s.scrollBy({ top: page });
    else if (Services.prefs.getBoolPref("mail.advance_on_spacebar")) this.top.goDoCommand("cmd_nextUnreadMsg");
  }
  /** Archive / delete / unread for the conversation as the list shows it: its mails in this folder. */
  whole(what) {
    const about = this.about, here = this.headers.filter(h => h.folder == about.gFolder);
    const list = here.length ? here : this.headers;
    if (what == "unread") { const h = this.newest(); markRead([h], false); about.eumailCloseMail?.(); return; }
    const v = about.gDBView, folded = v && v.selection.count == 1 && v.numSelected >= here.length;
    if (folded && about.commandController.isCommandEnabled(what == "cmd_delete" ? "cmd_deleteMessage" : what)) about.commandController.doCommand(what == "cmd_delete" ? "cmd_deleteMessage" : what);
    else if (what == "cmd_archive") archive(this.top, list);
    else remove(this.top, list);
  }
  forever(headers) {
    if (Services.prompt.confirm(this.top, "eumail", "Delete this mail for good? It does not go to the Bin.")) remove(this.top, headers, true);
  }
  move(headers, folder) { for (const [f, l] of byFolder(headers)) if (f != folder) lazy.MailServices.copy.copyMessages(f, l, folder, true, null, this.top.msgWindow, true); }
  copy(headers, folder) { for (const [f, l] of byFolder(headers)) lazy.MailServices.copy.copyMessages(f, l, folder, false, null, this.top.msgWindow, true); }
  openInTab(hdr) { lazy.MailUtils.displayMessages([hdr], null, this.top.document.getElementById("tabmail"), true); }
  /** A view of one mail alone, for a mail of another folder (Thunderbird's page wants a view). */
  wrapperFor(win, hdr) {
    win.eumailListener ??= win.dbViewWrapperListener;
    const w = new win.DBViewWrapper(win.eumailListener);
    w._viewFlags = Ci.nsMsgViewFlagsType.kThreadedDisplay;
    w.openSearchView();
    try { w.dbView.QueryInterface(Ci.nsIMsgSearchNotify).onSearchHit(hdr, hdr.folder); } catch (e) { H.report("conversation view of one", e); }
    return w;
  }

  menu(anchor, hdr) {
    const doc = this.doc;
    this.popup?.remove();
    const p = this.popup = H.el(doc, "menupopup", { id: "eumailConversationMenu" }, true);
    const item = (label, fn, extra) => {
      const m = H.el(doc, "menuitem", { label, ...extra }, true);
      m.addEventListener("command", () => { try { fn(); } catch (e) { H.report("conversation menu", e); } });
      p.appendChild(m);
    };
    const sep = () => p.appendChild(H.el(doc, "menuseparator", {}, true));
    if (hdr) {
      const c = this.cards.get(hdr.messageId);
      item("Reply", () => compose(this.top, hdr, "cmd_reply"));
      item("Reply all", () => compose(this.top, hdr, "cmd_replyall"));
      item("Forward", () => compose(this.top, hdr, "cmd_forward"));
      sep();
      item(hdr.isRead ? "Mark unread" : "Mark read", () => markRead([hdr], !hdr.isRead));
      item("Archive this mail", () => archive(this.top, [hdr]), lazy.MessageArchiver.canArchive([hdr], true) ? {} : { disabled: "true" });
      if (c?.slot) {
        const de = c.slot.win.document.documentElement, on = de.hasAttribute("eumail-details");
        item(on ? "Hide the header" : "Show the header (addresses, tags, security)", () => { de.toggleAttribute("eumail-details"); c.slot.measureSoon(); });
      }
      item("Open in its own tab", () => this.openInTab(hdr));
      if (c?.slot) item("Print…", () => this.top.PrintUtils.startPrintWindow(c.slot.pane.browsingContext, {}));
      sep();
      item("Delete this mail", () => remove(this.top, [hdr]));
    } else {
      item("Mark all read", () => markRead(this.headers.filter(h => !h.isRead), true));
      item("Plain view (the gear turns this back on)", () => { Services.prefs.setBoolPref(PREF, false); reshow(this.about); });
    }
    doc.querySelector("popupset")?.appendChild(p) ?? doc.documentElement.appendChild(p);
    p.openPopup(anchor, "after_end", 0, 0, false, false);
  }
}

/** After the switch is turned: the selection is shown again the other way. */
export function reshow(about) {
  try { about.threadTree?.dispatchEvent(new about.CustomEvent("select")); } catch (e) { H.report("conversation switch", e); }
}

export function attach(about) {
  if (!about.messagePane || about.eumailConversation) return;
  about.eumailConversation = new ConversationView(about);
}
