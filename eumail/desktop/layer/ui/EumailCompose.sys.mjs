/* eumail's composer inside the main window (MAIL-6, Jim 2026-11-23: "new mail on eumail should
 * open collapsible tab bottom right above the main email area, so can navigate behind across
 * emails… Don't like anything ever opening a new window"). docs/EUMAIL.md §10.6.
 *
 * A new mail, a reply or a forward opens as a pane at the bottom right of the main window, over
 * the mail area. Several at once stand side by side (the newest to the left); each folds to a bar
 * ("New mail — to Anna") so the mail behind can be read, and can move into a tab of its own for a
 * long mail (never a window). The mail is made and sent by Thunderbird's own send code, the same
 * one its compose window and its extensions' messages.sendMessage use (nsIMsgCompose without a
 * window): identities, the Sent copy, Drafts, the Outbox all behave as Thunderbird's. Drafts are
 * saved as the person writes. "Send later" (Gmail's choices) keeps the mail in Drafts and sends it
 * at the time. Thunderbird's full compose window stays one click away (⋯ › Open in the full
 * composer, or Shift with Write/Reply), for what this pane does not do (encryption, receipts…).
 *
 * The pane is the default; the settings page's "Write in the main window" (eumail.compose.pane) turns it
 * off, and "Replies and forwards too" (eumail.compose.pane_replies) keeps replies in it.
 *
 * Loaded by EumailUi.sys.mjs, which hands over its small helpers (setup()).
 */

import * as Search from "resource://eumail-ui/EumailSearch.sys.mjs";
import * as Addresses from "resource://eumail-ui/EumailAddresses.sys.mjs";

const P = {
  pane: "eumail.compose.pane",
  replies: "eumail.compose.pane_replies",
  later: "eumail.compose.send_later",
  autosave: "eumail.compose.autosave_seconds",
};
const MESSENGER = "chrome://messenger/content/messenger.xhtml";
const SCHEDULE_FILE = "eumail-scheduled.json";
const XHTML = "http://www.w3.org/1999/xhtml";

let H = null;               // helpers from EumailUi: el, pref, intPref, report, strip
const panes = new Set();    // every open pane, in every main window
let scheduleTimer = null;
const startNotes = [];      // scheduled mails sent at start because their time passed while eumail was closed

function lazy() {
  return {
    MailServices: ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs").MailServices,
    MailUtils: ChromeUtils.importESModule("resource:///modules/MailUtils.sys.mjs").MailUtils,
  };
}

/** Called once by EumailUi.init. */
export function setup(helpers) {
  H = helpers;
  try { commandLine(); } catch (e) { H.report("compose command line", e); }
  try { mailtoLinks(); } catch (e) { H.report("compose mailto", e); }
  const ready = () => {
    Services.obs.removeObserver(ready, "mail-startup-done");
    try { scheduleClock(); } catch (e) { H.report("schedule", e); }
    try { sentIsRead(); } catch (e) { H.report("sent is read", e); }
  };
  Services.obs.addObserver(ready, "mail-startup-done");
  Services.obs.addObserver(quitGuard, "quit-application-requested");
}

export function enabled() { return H.pref(P.pane, true); }

// ── the main window ─────────────────────────────────────────────────────────────────────────
/** The main window: our stylesheet, the dock, Thunderbird's ComposeMessage routed here, the tab kind. */
export function attach(win) {
  if (win.eumailCompose) return;
  const doc = win.document;
  try { win.windowUtils.loadSheetUsingURIString("resource://eumail-ui/compose.css", win.windowUtils.AUTHOR_SHEET); } catch (e) { H.report("compose css", e); }
  const dock = H.el(doc, "div", { id: "eumail-compose-dock" });
  doc.body ? doc.body.appendChild(dock) : doc.documentElement.appendChild(dock);
  const place = () => {
    const box = doc.getElementById("tabpanelcontainer");
    const r = box && box.getBoundingClientRect();
    dock.style.bottom = (r ? Math.max(0, win.innerHeight - r.bottom) : 24) + 8 + "px";
    dock.style.maxWidth = Math.max(300, win.innerWidth - 32) + "px";
    // a pane is never taller than the mail area it sits over
    if (r && r.height) dock.style.setProperty("--ec-room", Math.max(200, r.height - 16) + "px");
    fit(win);
  };
  win.addEventListener("resize", place);
  win.setTimeout(place, 0);
  win.eumailCompose = { dock, place, open: what => openPane(win, what), panes: () => [...panes].filter(p => p.win == win), say: text => say(win, text, 7) };
  route(win);
  tabKind(win);
  // closing the main window with a mail being written: save it first
  win.addEventListener("close", e => {
    const dirty = [...panes].filter(p => p.win == win && p.dirty);
    if (!dirty.length || win.eumailClosing) return;
    e.preventDefault();
    win.eumailClosing = true;
    Promise.allSettled(dirty.map(p => p.save())).then(() => win.close());
  });
  for (const note of startNotes.splice(0)) say(win, note);
}

/** Thunderbird's own ComposeMessage (Write, Reply, Forward, c r a f, a draft opened) comes here. */
function route(win) {
  const theirs = win.ComposeMessage;
  if (typeof theirs != "function" || theirs.eumail) return;
  const ours = function (type, format, folder, uris, selection, ...rest) {
    let handled = false;
    try { handled = enabled() && takes(type, format, folder, uris) && !!openFromCommand(win, type, folder, uris, selection); } catch (e) { H.report("compose route", e); }
    if (!handled) return theirs.call(this, type, format, folder, uris, selection, ...rest);
    return undefined;
  };
  ours.eumail = true;
  ours.theirs = theirs;
  win.ComposeMessage = ours;
}

/** A message window (a mail opened in its own window): writing goes to the main window's pane. */
export function attachMessageWindow(win) {
  const theirs = win.ComposeMessage;
  if (typeof theirs != "function" || theirs.eumail) return;
  const ours = function (type, format, folder, uris, selection, ...rest) {
    const main = Services.wm.getMostRecentWindow("mail:3pane");
    if (main && main.eumailCompose && enabled() && takes(type, format, folder, uris)) {
      try { if (openFromCommand(main, type, folder, uris, selection)) { main.focus(); return undefined; } } catch (e) { H.report("compose route", e); }
    }
    return theirs.call(this, type, format, folder, uris, selection, ...rest);
  };
  ours.eumail = true;
  win.ComposeMessage = ours;
}

/** Which of Thunderbird's compose kinds the pane takes; the rest go to Thunderbird's window. */
export function takes(type, format, folder, uris) {
  const T = Ci.nsIMsgCompType;
  if (format == Ci.nsIMsgCompFormat.OppositeOfDefault) return false; // Shift: Thunderbird's own composer
  try { if (folder && folder.server && (folder.server.type == "nntp" || folder.server.type == "rss")) return false; } catch (e) {}
  if (type == T.New) return true;
  const one = Array.isArray(uris) && uris.length == 1;
  if (type == T.Draft || type == T.EditAsNew) return one;
  if (!H.pref(P.replies, true)) return false;
  if (type == T.Reply || type == T.ReplyAll || type == T.ReplyToSender || type == T.ForwardInline) return one;
  if (type == T.ForwardAsAttachment) return Array.isArray(uris) && uris.length >= 1;
  return false;
}

function hdrFor(uri) {
  const { MailServices } = lazy();
  return MailServices.messageServiceFromURI(uri).messageURIToMsgHdr(uri);
}

function openFromCommand(win, type, folder, uris, selection) {
  const T = Ci.nsIMsgCompType;
  if (type == T.New) return openPane(win, { kind: "new", folder });
  const hdrs = uris.map(hdrFor);
  if (hdrs.some(h => !h)) return null;
  if (type == T.Draft || type == T.EditAsNew) return openPane(win, { kind: type == T.Draft ? "draft" : "again", hdr: hdrs[0] });
  if (type == T.ForwardAsAttachment) return openPane(win, { kind: "forward-attached", hdrs, folder });
  const kind = { [T.Reply]: "reply", [T.ReplyToSender]: "reply", [T.ReplyAll]: "reply-all", [T.ForwardInline]: "forward" }[type];
  return openPane(win, { kind, hdr: hdrs[0], selection: typeof selection == "string" ? selection : null });
}

/** Opens a pane in [win] for [what]: {kind: new|reply|reply-all|forward|forward-attached|draft|again|mailto, …}. */
export function openPane(win, what) {
  if (!win.eumailCompose) return null;
  const pane = new Pane(win);
  pane.fill(what || { kind: "new" }).catch(e => { H.report("compose fill", e); pane.note("Some of this mail could not be read: " + e.message, "error"); });
  return pane;
}

// ── the tab a pane can move into ────────────────────────────────────────────────────────────
function tabKind(win) {
  const tabmail = win.document.getElementById("tabmail");
  if (!tabmail || tabmail.tabModes.eumailCompose) return;
  tabmail.registerTabType({
    name: "eumailCompose",
    perTabPanel: "vbox",
    modes: { eumailCompose: { type: "eumailCompose" } },
    openTab(tab, args) {
      tab.panel.id = "eumailComposeTab" + tab.tabId;
      tab.panel.classList.add("eumail-compose-tab");
      tab.pane = args.pane;
      tab.title = args.pane.title();
      tab.panel.appendChild(args.pane.root);
    },
    closeTab(tab) { if (tab.pane) tab.pane.tabClosed(); },
    saveTabState() {}, showTab() {},
    onTitleChanged(tab) { if (tab.pane) tab.title = tab.pane.title(); },
    supportsCommand() { return false; }, isCommandEnabled() { return false; }, doCommand() {}, onEvent() {},
    getBrowser() { return null; },
  });
}

/** When the dock is too narrow for every open pane, the older ones fold to their bars. */
function fit(win) {
  const c = win.eumailCompose;
  if (!c) return;
  const inDock = [...c.dock.children].map(n => n.eumailPane).filter(Boolean);
  let room = c.dock.getBoundingClientRect().width || win.innerWidth - 32;
  room = Math.max(room, parseFloat(c.dock.style.maxWidth) || 0);
  let used = 0;
  // newest first (it is the last child, shown leftmost); keep it open
  for (const p of inDock.slice().reverse()) {
    const w = p.minimised ? 280 : 540;
    if (used + w > room && !p.minimised && p != inDock[inDock.length - 1]) p.minimise(true);
    used += p.minimised ? 292 : 552;
  }
}

// ── one pane ────────────────────────────────────────────────────────────────────────────────
class Pane {
  constructor(win) {
    this.win = win;
    this.doc = win.document;
    this.attachments = [];   // {name, url, type, size, file (nsIFile, when we made a copy)}
    this.quote = null;       // the quoted mail, folded under the text until shown (HTML)
    this.draft = null;       // {id, folder}: the last copy saved in Drafts
    this.dirty = false;
    this.minimised = false;
    this.tab = null;
    this.origin = null;      // {kind, hdrs}: what this answers or forwards
    this.plain = false;
    this.saving = null;
    this.sending = false;    // on its way (after the wait for Undo): nothing is saved to Drafts any more
    this.timer = 0;
    this.build();
    panes.add(this);
    win.eumailCompose.dock.appendChild(this.root);
    win.eumailCompose.place();
  }

  // the pane's parts
  build() {
    const { doc } = this;
    const e = (tag, attrs, text) => { const n = H.el(doc, tag, attrs); if (text) n.textContent = text; return n; };
    const b = (cls, text, title) => e("button", { type: "button", class: "ec-btn " + cls, title: title || text, "aria-label": title || text }, text);
    const root = this.root = e("div", { class: "eumail-compose", role: "dialog", "aria-label": "New mail" });
    root.eumailPane = this;
    // header: the title, fold, tab, close
    const head = e("div", { class: "ec-head" });
    this.titleEl = e("span", { class: "ec-title" }, "New mail");
    this.minBtn = b("ec-min", "–", "Fold to a bar");
    this.tabBtn = b("ec-tab", "⤢", "Open in a tab");
    this.closeBtn = b("ec-close", "✕", "Save to Drafts and close");
    head.append(this.titleEl, this.minBtn, this.tabBtn, this.closeBtn);
    head.addEventListener("click", ev => { if (ev.target == head || ev.target == this.titleEl) { if (this.tab) return; this.minimise(!this.minimised); } });
    this.minBtn.addEventListener("click", () => this.minimise(!this.minimised));
    this.tabBtn.addEventListener("click", () => (this.tab ? this.popIn() : this.popOut()));
    this.closeBtn.addEventListener("click", () => this.close());
    // body
    const body = this.bodyEl = e("div", { class: "ec-body" });
    const row = (label, input, extra) => {
      const r = e("label", { class: "ec-row" });
      r.append(e("span", { class: "ec-label" }, label), input);
      if (extra) r.append(extra);
      return r;
    };
    this.fromSel = e("select", { class: "ec-from" });
    this.fromRow = row("From", this.fromSel);
    this.toIn = e("input", { type: "text", class: "ec-to", spellcheck: "false", autocomplete: "off" });
    this.ccBtn = b("ec-ccbcc", "Cc Bcc", "Add Cc and Bcc");
    this.ccIn = e("input", { type: "text", class: "ec-cc", spellcheck: "false", autocomplete: "off" });
    this.bccIn = e("input", { type: "text", class: "ec-bcc", spellcheck: "false", autocomplete: "off" });
    this.ccRow = row("Cc", this.ccIn); this.bccRow = row("Bcc", this.bccIn);
    this.ccRow.hidden = this.bccRow.hidden = true;
    this.subjectIn = e("input", { type: "text", class: "ec-subject", placeholder: "Subject" });
    this.noteEl = e("div", { class: "ec-note", hidden: "hidden", role: "status" });
    this.editor = e("div", { class: "ec-editor", contenteditable: "true", role: "textbox", "aria-multiline": "true", "aria-label": "Message text", spellcheck: "true" });
    this.quoteBtn = b("ec-quote", "···", "Show the quoted mail");
    this.quoteBtn.hidden = true;
    this.filesEl = e("div", { class: "ec-files" });
    this.formatBar = e("div", { class: "ec-format", hidden: "hidden" });
    for (const [cmd, text, title] of [["bold", "B", "Bold (Ctrl+B)"], ["italic", "I", "Italic (Ctrl+I)"], ["underline", "U", "Underline (Ctrl+U)"],
      ["insertUnorderedList", "•", "Bulleted list (Ctrl+Shift+8)"], ["insertOrderedList", "1.", "Numbered list (Ctrl+Shift+7)"], ["formatBlock:blockquote", "❝", "Quote (Ctrl+Shift+9)"],
      ["createLink", "Link", "Link (Ctrl+K)"], ["removeFormat", "Tx", "Remove formatting (Ctrl+\\)"]]) {
      const btn = b("ec-fmt-" + cmd.replace(/\W.*/, ""), text, title);
      btn.addEventListener("mousedown", ev => ev.preventDefault()); // keep the selection in the text
      btn.addEventListener("click", () => this.format(cmd));
      this.formatBar.appendChild(btn);
    }
    const foot = e("div", { class: "ec-foot" });
    this.sendBtn = b("ec-send", "Send", "Send (Ctrl+Enter)");
    this.laterBtn = b("ec-later", "▾", "Send later");
    this.fmtBtn = b("ec-fmt", "Aa", "Formatting");
    this.attachBtn = b("ec-attach", "Attach", "Attach files");
    this.savedEl = e("span", { class: "ec-saved" });
    this.moreBtn = b("ec-more", "⋯", "More");
    this.discardBtn = b("ec-discard", "Discard", "Discard this mail");
    foot.append(this.sendBtn, this.laterBtn, this.fmtBtn, this.attachBtn, this.savedEl, this.moreBtn, this.discardBtn);
    this.toRow = row("To", this.toIn, this.ccBtn);
    body.append(this.fromRow, this.toRow, this.ccRow, this.bccRow, this.subjectIn, this.noteEl, this.editor, this.quoteBtn, this.filesEl, this.formatBar, foot);
    root.append(head, body);

    // behaviour
    this.ccBtn.addEventListener("click", ev => { ev.preventDefault(); this.ccRow.hidden = this.bccRow.hidden = false; this.ccBtn.hidden = true; this.ccIn.focus(); });
    for (const n of [this.toIn, this.ccIn, this.bccIn, this.subjectIn, this.editor]) n.addEventListener("input", () => this.changed());
    this.subjectIn.addEventListener("input", () => this.retitle());
    this.toIn.addEventListener("input", () => this.retitle());
    this.fromSel.addEventListener("change", () => { this.signature(); this.changed(); });
    root.addEventListener("focusin", ev => { if (ev.target != this.fromSel) { try { this.freshIdentities(); } catch (e) {} } });
    this.quoteBtn.addEventListener("click", () => this.showQuote());
    this.sendBtn.addEventListener("click", () => this.send());
    this.laterBtn.addEventListener("click", () => this.laterMenu());
    this.fmtBtn.addEventListener("click", () => { this.formatBar.hidden = !this.formatBar.hidden; });
    this.attachBtn.addEventListener("click", () => this.pickFiles());
    this.moreBtn.addEventListener("click", () => this.moreMenu());
    this.discardBtn.addEventListener("click", () => this.discard());
    root.addEventListener("keydown", ev => {
      if (ev.key == "Enter" && (ev.ctrlKey || ev.metaKey) && !ev.altKey) { ev.preventDefault(); ev.stopPropagation(); this.send(); return; }
      // The keys the format buttons name (Jim 2026-12-13: "ctrl i ctrl b … dont even work"). The text is an editable
      // <div> in Thunderbird's main window: a web page's editor would take these itself, a chrome document's does not,
      // and the window's own keys (Ctrl+U = the mail's source, Ctrl+K = the search box…) took them instead.
      if (!(ev.ctrlKey || ev.metaKey) || ev.altKey || ev.isComposing || !this.editor.contains(ev.target)) return;
      const cmd = formatKey(ev);
      if (!cmd) return;
      ev.preventDefault(); ev.stopPropagation();
      if (ev.repeat) return;
      this.format(cmd);
    });
    this.takesDrops();
    for (const input of [this.toIn, this.ccIn, this.bccIn]) suggest(this, input);
    caretKeys(this.editor);
    cleanPaste(this);
    for (const n of [this.editor, this.subjectIn]) n.addEventListener("contextmenu", ev => { try { textMenu(this, n, ev); } catch (e) { H.report("text menu", e); } });
    this.laterBtn.hidden = !H.pref(P.later, true);
  }

  identities() {
    const { MailServices } = lazy();
    return MailServices.accounts.allIdentities.filter(i => i.valid && i.email);
  }

  get identity() {
    const key = this.fromSel.value;
    return this.identities().find(i => i.key == key) || this.identities()[0] || null;
  }

  /** Thunderbird's own identities of the account written from ("Manage Identities…" in its account settings): an
   *  address added there is in From at once (each pane looks again when it is next used). */
  addAddress() {
    const { MailServices } = lazy();
    const i = this.identity;
    const account = (i && MailServices.accounts.accounts.find(a => a.identities.includes(i))) || MailServices.accounts.defaultAccount;
    if (!account) { this.note("No account yet: add one in Account settings.", "error"); return; }
    const top = this.win;
    try { top.MsgAccountManager("am-main.xhtml", account.incomingServer); } catch (e) { H.report("account settings", e); return; }
    // the account's page has Thunderbird's "Manage Identities…"; open it for the person when the page is there
    let tries = 0;
    const look = () => {
      if (++tries > 40) return;
      try {
        const tabmail = top.document.getElementById("tabmail");
        const tab = tabmail.tabInfo.find(t => t.browser && t.browser.currentURI && t.browser.currentURI.spec == "about:accountsettings");
        const frame = tab && tab.browser.contentDocument.getElementById("contentFrame");
        const page = frame && frame.contentWindow;
        if (page && page.document.readyState == "complete" && /am-main\.xhtml/.test(page.location.href) && typeof page.manageIdentities == "function"
          && page.gAccount && page.gAccount.key == account.key) {
          page.manageIdentities();
          return;
        }
      } catch (e) {}
      top.setTimeout(look, 250);
    };
    top.setTimeout(look, 250);
  }

  /** From again, if the addresses changed since (one added in Thunderbird's identities). */
  freshIdentities() {
    const keys = this.identities().map(i => i.key).join(" ");
    if (keys == [...this.fromSel.options].map(o => o.value).join(" ")) return;
    const plain = this.plain;
    this.setIdentities(this.identity);
    this.plain = plain; this.fmtBtn.hidden = plain;   // the person's choice of plain or rich stays
  }

  setIdentities(chosen) {
    const all = this.identities();
    this.fromSel.replaceChildren();
    for (const i of all) {
      const o = H.el(this.doc, "option", { value: i.key });
      o.textContent = i.fullName ? `${i.fullName} <${i.email}>` : i.email;
      this.fromSel.appendChild(o);
    }
    if (chosen && all.includes(chosen)) this.fromSel.value = chosen.key;
    this.fromRow.hidden = all.length < 2;
    this.plain = !!this.identity && !this.identity.composeHtml;
    this.fmtBtn.hidden = this.plain;
  }

  /** What to start with: a new mail, a reply, a forward, a draft, a mailto: link. */
  async fill(what) {
    const { MailUtils } = lazy();
    const T = Ci.nsIMsgCompType;
    const kind = what.kind || "new";
    let identity = null;
    if (kind == "new" || kind == "mailto") {
      const folder = what.folder;
      try { if (folder) identity = folder.customIdentity || MailUtils.getIdentityForServer(folder.server)[0]; } catch (e) {}
      if (!identity) { try { identity = lazy().MailServices.accounts.defaultAccount?.defaultIdentity; } catch (e) {} }
      this.setIdentities(identity);
      if (what.to) this.toIn.value = what.to;
      if (what.cc) { this.ccIn.value = what.cc; this.ccRow.hidden = this.bccRow.hidden = false; this.ccBtn.hidden = true; }
      if (what.bcc) { this.bccIn.value = what.bcc; this.ccRow.hidden = this.bccRow.hidden = false; this.ccBtn.hidden = true; }
      if (what.subject) this.subjectIn.value = what.subject;
      this.setText(what.body || "", what.html);
      this.signature();
      this.retitle();
      this.focus(what.to ? (what.subject ? this.editor : this.subjectIn) : this.toIn);
      this.dirty = !!(what.to || what.subject || what.body);
      return;
    }
    if (kind == "draft" || kind == "again") {
      const hdr = what.hdr;
      identity = MailUtils.getIdentityForHeader(hdr, T.Draft)[0];
      this.setIdentities(identity);
      const c = await compositionFrom(hdr);
      if (c.identityKey) { const i = this.identities().find(x => x.key == c.identityKey); if (i) this.fromSel.value = i.key; }
      this.toIn.value = c.to; this.ccIn.value = c.cc; this.bccIn.value = c.bcc;
      if (c.cc || c.bcc) { this.ccRow.hidden = this.bccRow.hidden = false; this.ccBtn.hidden = true; }
      this.subjectIn.value = c.subject;
      this.references = c.references;
      if (c.html) this.setHtml(c.html); else this.setText(c.text);
      for (const a of c.attachments) this.attachments.push(a);
      this.drawFiles();
      this.lacks(c.missing);
      if (kind == "draft") {
        // (a draft some of whose files could not be read is kept: what is written goes into a new one)
        if (!c.missing.length) this.draft = { id: hdr.messageId, folder: hdr.folder.URI, key: hdr.messageKey };
        const s = (await readSchedule()).find(x => x.id == hdr.messageId);
        if (s) {
          await cancelSchedule(s.id);
          this.note(`This mail was to be sent ${when(s.at)}. Editing it took it off the schedule: Send ▾ schedules it again.`);
        }
      }
      this.retitle();
      this.focus(this.editor);
      return;
    }
    // replies and forwards
    const hdrs = what.hdrs || [what.hdr];
    const hdr = hdrs[0];
    this.origin = { kind, hdrs };
    identity = MailUtils.getIdentityForHeader(hdr, kind.startsWith("forward") ? T.ForwardInline : T.Reply)[0];
    this.setIdentities(identity);
    const me = new Set(this.identities().map(i => i.email.toLowerCase()));
    if (kind == "reply" || kind == "reply-all") {
      const r = replyAddresses(hdr, kind == "reply-all", me);
      this.toIn.value = r.to; this.ccIn.value = r.cc;
      if (r.cc) { this.ccRow.hidden = this.bccRow.hidden = false; this.ccBtn.hidden = true; }
      this.subjectIn.value = replySubject(hdr);
      this.references = references(hdr);
      const quoted = what.selection ? sanitize(what.selection) : await quoteOf(hdr);
      this.quote = quoteHeader(hdr) + "<blockquote type=\"cite\">" + quoted + "</blockquote>";
      this.setText("");
      this.signature(identity && identity.sigOnReply === false);
      this.quoteBtn.hidden = false;
      this.focus(this.editor);
    } else if (kind == "forward") {
      this.subjectIn.value = forwardSubject(hdr);
      const body = await quoteOf(hdr);
      this.setText("");
      this.signature(identity && identity.sigOnForward === false);
      this.appendHtml(forwardHeader(hdr) + body);
      const got = await attachmentsOf(hdr);
      this.attachments.push(...got.files);
      this.drawFiles();
      this.lacks(got.missing);
      this.focus(this.toIn);
    } else if (kind == "forward-attached") {
      this.subjectIn.value = forwardSubject(hdr);
      this.setText("");
      this.signature(identity && identity.sigOnForward === false);
      for (const h of hdrs) this.attachments.push(await wholeMessage(h));
      this.drawFiles();
      this.focus(this.toIn);
    }
    this.retitle();
  }

  setText(text, html) {
    this.editor.replaceChildren();
    if (html) return this.setHtml(html);
    for (const line of String(text || "").split("\n")) {
      const d = H.el(this.doc, "div");
      if (line) d.textContent = line; else d.appendChild(H.el(this.doc, "br"));
      this.editor.appendChild(d);
    }
    if (!this.editor.firstChild) { const d = H.el(this.doc, "div"); d.appendChild(H.el(this.doc, "br")); this.editor.appendChild(d); }
  }

  setHtml(html) { this.editor.replaceChildren(); this.appendHtml(html); }

  appendHtml(html) {
    const parsed = new this.win.DOMParser().parseFromString(sanitize(html), "text/html");
    for (const n of [...parsed.body.childNodes]) this.editor.appendChild(this.doc.importNode(n, true));
  }

  /** The identity's signature, under the text and above any quote (Thunderbird's sig_bottom false). */
  signature(none) {
    for (const old of this.editor.querySelectorAll(".moz-signature")) old.remove();
    if (none) return;
    const i = this.identity;
    if (!i) return;
    let text = "", html = false;
    try {
      if (i.attachSignature && i.signature && i.signature.exists()) {
        const s = Cc["@mozilla.org/network/file-input-stream;1"].createInstance(Ci.nsIFileInputStream);
        s.init(i.signature, -1, 0, 0);
        const cs = Cc["@mozilla.org/intl/converter-input-stream;1"].createInstance(Ci.nsIConverterInputStream);
        cs.init(s, "UTF-8", 0, 0xfffd);
        const out = {}; let chunk = "";
        while (cs.readString(65536, out)) chunk += out.value;
        cs.close();
        text = chunk; html = /\.html?$/i.test(i.signature.leafName);
      } else {
        text = i.htmlSigText || ""; html = !!i.htmlSigFormat;
      }
    } catch (e) { H.report("signature", e); }
    if (!text.trim()) return;
    const box = H.el(this.doc, "div", { class: "moz-signature" });
    const sep = i.suppressSigSep ? "" : "-- <br>";
    // the person's own signature: cleaned as one brought from the sent mail is (EumailAddresses), which keeps its colours
    // and a picture carried inside it (data:), where the mail sanitizer would drop them; still no script, nothing remote
    const parsed = new this.win.DOMParser().parseFromString(Addresses.cleanSignature(sep + (html ? text : escape(text).replace(/\n/g, "<br>"))) || "", "text/html");
    for (const n of [...parsed.body.childNodes]) box.appendChild(this.doc.importNode(n, true));
    const blank = H.el(this.doc, "div"); blank.appendChild(H.el(this.doc, "br"));
    this.editor.append(blank, box);
  }

  showQuote() {
    if (!this.quote) return;
    this.appendHtml(this.quote);
    this.quote = null;
    this.quoteBtn.hidden = true;
    this.changed();
  }

  format(cmd) {
    this.editor.focus();
    if (cmd == "createLink") {
      const url = { value: "https://" };
      if (!Services.prompt.prompt(this.win, "Link", "Address of the link:", url, null, {}) || !url.value) return;
      this.doc.execCommand("createLink", false, url.value);
    } else if (cmd.includes(":")) {
      const [c, v] = cmd.split(":");
      this.doc.execCommand(c, false, v);
    } else {
      this.doc.execCommand(cmd, false, null);
    }
    this.changed();
  }

  focus(node) { this.win.setTimeout(() => { try { node.focus(); } catch (e) {} }, 0); }

  /** "New mail — to Anna": what the bar and the tab say. */
  title() {
    const subject = this.subjectIn.value.trim();
    const to = this.toIn.value.trim();
    let name = "";
    if (to) {
      try {
        const a = lazy().MailServices.headerParser.makeFromDisplayAddress(to);
        name = a.length ? (a[0].name || a[0].email) + (a.length > 1 ? ` +${a.length - 1}` : "") : "";
      } catch (e) { name = to; }
    }
    return (subject || "New mail") + (name ? ", to " + name : "");
  }

  retitle() {
    const t = this.title();
    this.titleEl.textContent = t;
    this.root.setAttribute("aria-label", t);
    if (this.tab) {
      this.tab.title = t;
      try { this.doc.getElementById("tabmail").setTabTitle(this.tab); } catch (e) {}
    }
  }

  changed() {
    this.dirty = true;
    this.savedEl.textContent = "";
    const secs = H.intPref(P.autosave, 15);
    if (secs <= 0) return;
    if (this.timer) this.win.clearTimeout(this.timer);
    this.timer = this.win.setTimeout(() => { this.timer = 0; if (this.dirty && !this.gone && !this.held && !this.sending) this.save().catch(e => H.report("autosave", e)); }, secs * 1000);
  }

  note(text, kind) {
    this.noteEl.replaceChildren();
    if (!text) { this.noteEl.hidden = true; return; }
    this.noteEl.textContent = text;
    this.noteEl.className = "ec-note" + (kind ? " ec-" + kind : "");
    this.noteEl.hidden = false;
  }

  /** A question inside the pane: [buttons] are [label, fn]; the first is the main one. */
  ask(text, buttons) {
    this.note(text, "ask");
    for (const [label, fn] of buttons) {
      const btn = H.el(this.doc, "button", { type: "button", class: "ec-btn" });
      btn.textContent = label;
      btn.addEventListener("click", () => { this.note(""); fn(); });
      this.noteEl.appendChild(btn);
    }
  }

  // ── files ──
  pickFiles() {
    // eufiles' own chooser when the person put eufiles in GNOME Files' place (Jim, 2026-12-21: "the attach button
    // still uses nautilus not eufiles despite other things being eufiles by now"); otherwise, or when it cannot start,
    // the system's. Never forced: it follows that switch of theirs and eumail.attach.eufiles.
    if (eufilesPicks()) {
      pickWithEufiles().then(paths => {
        if (paths === null) return this.systemPick();
        for (const p of paths) {
          const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
          try { f.initWithPath(p); if (f.exists()) this.addFile(f); } catch (e) { console.error("eumail: a chosen file", e); }
        }
      });
      return;
    }
    this.systemPick();
  }

  systemPick() {
    const fp = Cc["@mozilla.org/filepicker;1"].createInstance(Ci.nsIFilePicker);
    fp.init(this.win.browsingContext, "Attach files", Ci.nsIFilePicker.modeOpenMultiple);
    fp.open(rv => {
      if (rv != Ci.nsIFilePicker.returnOK) return;
      for (const f of fp.files) this.addFile(f.QueryInterface(Ci.nsIFile));
    });
  }

  // ── dropped onto the pane ──
  /** Files from any program, attachments of another mail, whole mails from the list: attached, wherever on the pane
   *  they are let go (asked many times; Jim, 2026-12-17: "nothing receives attachment drop"). Until then nothing
   *  ever was: [types] calls a file "Files" and never "application/x-moz-file", which only [mozTypesAt] names.
   *  Text and links keep to the field they are dropped on. Real drags: tests/drop_test.sh. */
  takesDrops() {
    const root = this.root;
    const hint = on => root.classList.toggle("ec-dropping", on);
    // a drag that reaches eumail's window but not the composer is said too, once a drag: where it landed
    const win = root.ownerGlobal;
    if (win && !win.eumailDropsHeard) {
      win.eumailDropsHeard = true;
      win.addEventListener("drop", ev => {
        if (!ev.target?.closest?.(".eumail-compose")) noteDrag("dropped outside a composer, on " + (ev.target?.id || ev.target?.localName || "?"), ev.dataTransfer);
      }, true);
    }
    root.addEventListener("dragover", ev => {
      if (!attachable(ev.dataTransfer)) { noteDrag("over, not taken", ev.dataTransfer); return; }
      ev.preventDefault(); ev.stopPropagation();
      ev.dataTransfer.dropEffect = "copy";   // never "move": the file stays where it was
      hint(true);
    }, true);
    root.addEventListener("dragleave", ev => { if (!ev.relatedTarget || !root.contains(ev.relatedTarget)) hint(false); }, true);
    root.addEventListener("drop", ev => {
      hint(false);
      const dt = ev.dataTransfer;
      if (!attachable(dt)) { noteDrag("dropped, not taken", dt); return; }
      ev.preventDefault(); ev.stopPropagation();
      if (this.minimised) this.minimise(false);
      const things = carried(dt);
      noteDrag(things.length ? "dropped, " + things.length + " taken" : "dropped, nothing readable", dt);
      this.takeDrop(things).catch(e => H.report("drop", e));
    }, true);
    // Gecko takes no paste at all while the clipboard holds only files (no "paste" event comes): the key itself is heard
    root.addEventListener("keydown", ev => {
      if ((ev.key || "").toLowerCase() != "v" || !ev.ctrlKey || ev.shiftKey || ev.altKey) return;
      if (this.pasteFiles()) { ev.preventDefault(); ev.stopPropagation(); }
    }, true);
  }

  /** Files copied in a file manager, or with "Copy the PDF" in eureferences: attached, as when they are dropped.
   *  @returns whether the clipboard held any. */
  pasteFiles() {
    const files = copiedFiles();
    if (files.length) this.takeDrop(files.map(file => ({ file }))).catch(e => H.report("paste", e));
    return files.length > 0;
  }

  /** Says which files of the mail this one started from are not here. */
  lacks(names) {
    if (names.length) this.note("Could not read, so not attached: " + names.join(", ") + ".", "error");
  }

  async takeDrop(things) {
    const refused = [];
    if (this.dropNote) this.note("");   // what was said of the last drop
    this.dropNote = false;
    for (const t of things) {
      try {
        if (t.file) { if (!this.addFile(t.file)) refused.push(t.file.leafName); continue; }
        if (t.mail) {
          const { MailServices } = lazy();
          this.attachments.push(await wholeMessage(MailServices.messageServiceFromURI(t.mail).messageURIToMsgHdr(t.mail)));
        } else this.attachments.push(await asFile(t.url, t.name, t.type));
        this.drawFiles(); this.changed();
      } catch (e) { H.report("drop", e); refused.push(t.name || "a mail"); }
    }
    this.dropNote = !things.length || refused.length > 0;
    if (!things.length) this.note("What was dropped could not be read as a file. Save it first, then drop it or use Attach.", "error");
    else if (refused.length) this.note("Not attached: " + refused.join(", ") + ". To send a folder, make a zip of it first.", "error");
  }

  /** @returns whether it was attached (a folder, or a file that has gone, is not). */
  addFile(file) {
    if (!file.exists() || file.isDirectory()) return false;
    let type = "";
    try { type = Cc["@mozilla.org/mime;1"].getService(Ci.nsIMIMEService).getTypeFromFile(file); } catch (e) {}
    this.attachments.push({ name: file.leafName, url: Services.io.newFileURI(file).spec, type, size: file.fileSize, file });
    this.drawFiles();
    this.changed();
    return true;
  }

  drawFiles() {
    this.filesEl.replaceChildren();
    this.attachments.forEach((a, n) => {
      const chip = H.el(this.doc, "span", { class: "ec-file" });
      const name = H.el(this.doc, "span", { class: "ec-file-name" });
      name.textContent = a.name + (a.size > 0 ? " (" + size(a.size) + ")" : "");
      const x = H.el(this.doc, "button", { type: "button", class: "ec-btn ec-file-x", title: "Remove " + a.name, "aria-label": "Remove " + a.name });
      x.textContent = "✕";
      x.addEventListener("click", () => { this.attachments.splice(n, 1); this.drawFiles(); this.changed(); });
      chip.append(name, x);
      this.filesEl.appendChild(chip);
    });
  }

  // ── what is written, as Thunderbird's send code wants it ──
  collect() {
    const { MailServices } = lazy();
    const parse = text => {
      const list = MailServices.headerParser.makeFromDisplayAddress(text || "");
      return { list, header: MailServices.headerParser.makeMimeHeader(list) };
    };
    const to = parse(this.toIn.value), cc = parse(this.ccIn.value), bcc = parse(this.bccIn.value);
    const bad = [...to.list, ...cc.list, ...bcc.list].filter(a => !/^[^@\s]+@[^@\s]+$/.test(a.email || ""));
    const hd = this.doc.implementation.createHTMLDocument("");
    for (const n of this.editor.childNodes) hd.body.appendChild(hd.importNode(n, true));
    let inner = hd.body.innerHTML;
    let text = plainOf(inner);
    if (this.quote) {
      inner += this.quote;
      const qd = new this.win.DOMParser().parseFromString(this.quote, "text/html");
      text += "\n" + quoteText(qd.body);
    }
    return {
      identity: this.identity,
      to: to.header, cc: cc.header, bcc: bcc.header,
      count: to.list.length + cc.list.length + bcc.list.length,
      bad: bad.map(a => a.email || a.name || "?"),
      subject: this.subjectIn.value,
      html: "<!DOCTYPE html><html><head><meta http-equiv=\"content-type\" content=\"text/html; charset=UTF-8\"></head><body>" + inner + "</body></html>",
      text,
      plain: this.plain,
      attachments: this.attachments.slice(),
      references: this.references || "",
    };
  }

  // ── Drafts ──
  /** Saves the mail in Drafts (Thunderbird's own save), and takes the previous copy away. */
  save(headers) {
    if (this.saving) return this.saving.then(() => (this.dirty || headers ? this.save(headers) : this.draft));
    this.dirty = false;
    const c = this.collect();
    if (headers) c.headers = headers;
    this.savedEl.textContent = "Saving…";
    this.saving = deliver(c, Ci.nsIMsgCompDeliverMode.SaveAsDraft).then(async got => {
      const old = this.draft;
      if (got.id) this.draft = { id: got.id, folder: got.folder, key: got.key };
      if (old && got.id && old.id != got.id) await dropMessage(old).catch(e => H.report("old draft", e));
      if (!this.gone) this.savedEl.textContent = "Saved in Drafts " + new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
      return this.draft;
    }, e => {
      this.dirty = true;
      if (!this.gone) { this.savedEl.textContent = ""; this.note("Could not save to Drafts: " + reason(e), "error"); }
      throw e;
    }).finally(() => { this.saving = null; });
    return this.saving;
  }

  // ── sending ──
  /** Send: the checks Thunderbird makes, then the wait for Undo, then Thunderbird's send. */
  send(skip = {}) {
    const c = this.collect();
    if (!c.count) { this.note("Add someone to send this to.", "error"); this.focus(this.toIn); return; }
    if (c.bad.length) { this.note("Not an address: " + c.bad.join(", "), "error"); this.focus(this.toIn); return; }
    if (!c.identity) { this.note("No account to send from: add one in Account settings.", "error"); return; }
    if (!skip.subject && !c.subject.trim()) {
      this.ask("Send without a subject?", [["Send anyway", () => this.send(Object.assign({}, skip, { subject: true }))], ["Add a subject", () => this.focus(this.subjectIn)]]);
      return;
    }
    if (!skip.files && !c.attachments.length && mentionsAttachment(this.editor.innerText)) {
      this.ask("The text mentions an attachment, but nothing is attached.", [["Send anyway", () => this.send(Object.assign({}, skip, { files: true }))], ["Attach…", () => this.pickFiles()]]);
      return;
    }
    if (this.timer) { this.win.clearTimeout(this.timer); this.timer = 0; }
    const secs = H.intPref("eumail.send.undo_seconds", 10);
    if (secs > 0 && !Services.io.offline) {
      this.root.hidden = true;
      // Written in a tab: the tab goes while the mail waits, and the pane goes back to the corner (hidden) first. It
      // was left in the closed tab's panel, which Thunderbird takes out of the window: Undo then brought back a pane
      // that was nowhere (2026-12-14: nothing to see, the mail only in memory). Undo puts it in a tab again.
      const inTab = !!this.tab;
      if (inTab) this.popIn();
      this.held = H.strip(this.win, {
        seconds: secs,
        text: left => `Sending${c.subject ? " “" + c.subject + "”" : ""} in ${left} s`,
        undo: () => { this.root.hidden = false; this.held = null; this.dirty = true; if (inTab) this.popOut(); else this.focus(this.editor); },
        go: () => this.sendNow(c),
      });
      return;
    }
    this.sendNow(c);
  }

  async sendNow(c) {
    c = c || this.collect();
    this.held = null;
    this.root.hidden = true;
    this.sending = true;
    // A save still on its way (Send pressed as the autosave began, a slow server) ends first: its copy is the one to
    // take out of Drafts below. Not waited for, it arrived after the mail had gone and stayed in Drafts for good.
    if (this.saving) { try { await this.saving; } catch (e) {} }
    const offline = Services.io.offline;
    try {
      await deliver(c, offline ? Ci.nsIMsgCompDeliverMode.Later : Ci.nsIMsgCompDeliverMode.Now);
    } catch (e) {
      this.sending = false;
      this.root.hidden = false;
      if (this.minimised) this.minimise(false);
      this.note("Not sent: " + reason(e) + ". The mail is still here.", "error");
      this.save().catch(() => {});
      return false;
    }
    this.sent = true;
    if (this.origin) {
      const S = Ci.nsIMsgFolder;
      for (const h of this.origin.hdrs) {
        try { h.folder.addMessageDispositionState(h, this.origin.kind.startsWith("forward") ? S.nsMsgDispositionState_Forwarded : S.nsMsgDispositionState_Replied); } catch (e) {}
      }
    }
    if (this.draft) await dropMessage(this.draft).catch(e => H.report("sent draft", e));
    this.draft = null;
    say(this.win, offline ? `“${c.subject || "No subject"}” waits in the Outbox until you are online.` : `Sent “${c.subject || "No subject"}”.`, 5);
    this.remove();
    return true;
  }

  laterMenu() {
    const popup = menu(this.doc, [
      ...scheduleTimes().map(([label, at]) => [`${label} (${when(at.getTime())})`, () => this.schedule(at.getTime())]),
      ["Pick a time…", () => this.pickTime()],
    ]);
    popup.openPopup(this.laterBtn, "before_start", 0, 0, false, false);
  }

  pickTime() {
    const input = H.el(this.doc, "input", { type: "datetime-local", class: "ec-when" });
    const t = new Date(Date.now() + 3600000); t.setMinutes(0, 0, 0);
    const pad = n => String(n).padStart(2, "0");
    input.value = `${t.getFullYear()}-${pad(t.getMonth() + 1)}-${pad(t.getDate())}T${pad(t.getHours())}:00`;
    this.ask("Send at:", [["Schedule", () => {
      const at = new Date(input.value).getTime();
      if (!(at > Date.now())) { this.note("Pick a time in the future.", "error"); return; }
      this.schedule(at);
    }], ["Cancel", () => {}]]);
    this.noteEl.insertBefore(input, this.noteEl.children[0] || null);
    this.focus(input);
  }

  /** Send later: saved in Drafts, sent by eumail at [at] (docs/EUMAIL.md §10.17). */
  async schedule(at, skip = {}) {
    const c = this.collect();
    if (!c.count) { this.note("Add someone to send this to.", "error"); return; }
    if (c.bad.length) { this.note("Not an address: " + c.bad.join(", "), "error"); return; }
    if (!skip.subject && !c.subject.trim()) {
      this.ask("Schedule without a subject?", [["Schedule anyway", () => this.schedule(at, { subject: true })], ["Add a subject", () => this.focus(this.subjectIn)]]);
      return;
    }
    let d;
    try { d = await this.save({ "X-Eumail-Send-At": new Date(at).toISOString() }); } catch (e) { return; }
    if (!d) { this.note("Could not save the mail to schedule it.", "error"); return; }
    await addSchedule({ id: d.id, folder: d.folder, at, subject: c.subject, to: this.toIn.value.trim(), identity: c.identity && c.identity.key });
    const id = d.id;
    say(this.win, `Scheduled for ${when(at)}: “${c.subject || "No subject"}”.`, 8, [["Cancel", async () => {
      await cancelSchedule(id);
      const h = findDraft(d);
      if (h) openPane(this.win, { kind: "draft", hdr: h });
    }]]);
    this.dirty = false;
    this.remove();
  }

  moreMenu() {
    const items = [
      [this.plain ? "Rich text (bold, lists, links)" : "Plain text only", () => this.setPlain(!this.plain)],
      ["Open in the full composer", () => this.openFull()],
    ];
    if (this.quote) items.unshift(["Show the quoted mail", () => this.showQuote()]);
    // templates (Gmail's canned replies): Thunderbird's Templates folder of this identity
    const tf = templatesFolder(this.identity);
    if (tf) {
      for (const h of [...tf.messages].slice(-12).reverse()) items.push(["Insert template: " + (h.mime2DecodedSubject || "No subject"), () => this.insertTemplate(h).catch(e => this.note("The template could not be read: " + reason(e), "error"))]);
    }
    items.push(["Save as a template", () => this.saveTemplate().catch(() => {})]);
    // Gmail's "Send mail as": another address is added in Thunderbird's own identities of the account
    items.push([this.identities().length < 2 ? "Send from another address…" : "Add an address to send from…", () => this.addAddress()]);
    const popup = menu(this.doc, items);
    popup.openPopup(this.moreBtn, "before_end", 0, 0, false, false);
    // …and those the person's own sent mail shows (EumailAddresses.sys.mjs), one click each, chosen for this mail
    const account = this.identity && lazy().MailServices.accounts.accounts.find(a => a.identities.includes(this.identity));
    if (account) Addresses.offer(this.doc, popup, popup.lastElementChild, account, ids => {
      this.freshIdentities();
      if (ids.length != 1) return;
      this.fromSel.value = ids[0].key;
      this.fromSel.dispatchEvent(new this.win.Event("change"));
    }).catch(e => H.report("addresses", e));
  }

  /** A saved template's text (and files) put in at the end of the text, above the signature; its subject when there is none. */
  async insertTemplate(hdr) {
    const c = await compositionFrom(hdr);
    if (!this.subjectIn.value.trim() && c.subject) { this.subjectIn.value = c.subject; this.retitle(); }
    const html = c.html != null ? c.html : escape(c.text).replace(/\r?\n/g, "<br>");
    const parsed = new this.win.DOMParser().parseFromString(sanitize(html), "text/html");
    const sig = this.editor.querySelector(".moz-signature");
    const at = sig && sig.previousSibling ? sig.previousSibling : sig;
    for (const n of [...parsed.body.childNodes]) {
      const node = this.doc.importNode(n, true);
      if (at) this.editor.insertBefore(node, at); else this.editor.appendChild(node);
    }
    for (const a of c.attachments) this.attachments.push(a);
    this.drawFiles();
    this.lacks(c.missing);
    this.changed();
  }

  /** Saves what is written as a template (Thunderbird's Templates folder). */
  async saveTemplate() {
    try {
      await deliver(this.collect(), Ci.nsIMsgCompDeliverMode.SaveAsTemplate);
      say(this.win, `Saved as a template: “${this.subjectIn.value || "No subject"}”.`, 4);
    } catch (e) {
      this.note("Could not save the template: " + reason(e), "error");
      throw e;
    }
  }

  setPlain(on) {
    this.plain = on;
    this.fmtBtn.hidden = on;
    if (on) {
      this.formatBar.hidden = true;
      this.setText(plainOf(this.editor.innerHTML));
    }
    this.changed();
  }

  /** Thunderbird's own compose window, with what is written so far (the person asked for it). */
  openFull() {
    const { MailServices } = lazy();
    const c = this.collect();
    const fields = Cc["@mozilla.org/messengercompose/composefields;1"].createInstance(Ci.nsIMsgCompFields);
    fields.to = c.to; fields.cc = c.cc; fields.bcc = c.bcc; fields.subject = c.subject;
    fields.body = c.plain ? c.text : c.html;
    if (c.references) fields.references = c.references;
    for (const a of c.attachments) fields.addAttachment(attachment(a));
    const params = Cc["@mozilla.org/messengercompose/composeparams;1"].createInstance(Ci.nsIMsgComposeParams);
    params.type = Ci.nsIMsgCompType.New;
    params.format = c.plain ? Ci.nsIMsgCompFormat.PlainText : Ci.nsIMsgCompFormat.HTML;
    params.identity = c.identity;
    params.composeFields = fields;
    if (this.origin && this.origin.hdrs.length == 1 && this.origin.kind.startsWith("reply")) {
      try { params.originalMsgURI = this.origin.hdrs[0].folder.getUriForMsg(this.origin.hdrs[0]); } catch (e) {}
    }
    MailServices.compose.OpenComposeWindowWithParams(null, params);
    const draft = this.draft;
    this.dirty = false;
    this.remove();
    if (draft) dropMessage(draft).catch(() => {});
  }

  // ── fold, tab, close ──
  minimise(on) {
    this.minimised = !!on;
    this.root.classList.toggle("min", this.minimised);
    this.minBtn.textContent = this.minimised ? "▴" : "–";
    this.minBtn.title = this.minimised ? "Open" : "Fold to a bar";
    if (!this.minimised) { fit(this.win); this.focus(this.editor); }
  }

  popOut() {
    const tabmail = this.doc.getElementById("tabmail");
    if (!tabmail) return;
    this.minimise(false);
    this.root.classList.add("in-tab");
    this.tabBtn.textContent = "⤡";
    this.tabBtn.title = "Back to the corner";
    this.tab = tabmail.openTab("eumailCompose", { pane: this });
    this.win.eumailCompose.place();
    this.focus(this.editor);
  }

  popIn() {
    const tab = this.tab;
    this.tab = null;
    this.root.classList.remove("in-tab");
    this.tabBtn.textContent = "⤢";
    this.tabBtn.title = "Open in a tab";
    this.win.eumailCompose.dock.appendChild(this.root);
    if (tab) { tab.pane = null; try { this.doc.getElementById("tabmail").closeTab(tab); } catch (e) {} }
    this.win.eumailCompose.place();
  }

  /** Its tab was closed (✕ on the tab): kept in Drafts, as the pane's own ✕. */
  tabClosed() {
    this.tab = null;
    if (!this.gone && !this.root.hidden) this.close();
  }

  /** ✕: kept in Drafts (if anything was written) and closed. */
  async close() {
    if (this.timer) { this.win.clearTimeout(this.timer); this.timer = 0; }
    if (this.dirty && this.hasContent()) {
      try { await this.save(); } catch (e) { return; } // the note says why; the pane stays
      say(this.win, `Saved in Drafts: “${this.subjectIn.value || "No subject"}”.`, 4);
    }
    this.remove();
  }

  hasContent() {
    return !!(this.toIn.value.trim() || this.ccIn.value.trim() || this.bccIn.value.trim() || this.subjectIn.value.trim()
      || this.attachments.length || this.editor.innerText.replace(/^--\s[\s\S]*$/m, "").trim());
  }

  /** Discard: gone, its Drafts copy too. */
  async discard() {
    if (this.timer) { this.win.clearTimeout(this.timer); this.timer = 0; }
    const draft = this.draft;
    this.dirty = false;
    if (this.saving) { try { await this.saving; } catch (e) {} }
    const d = this.draft || draft;
    this.remove();
    if (d) await dropMessage(d).catch(e => H.report("discard", e));
    say(this.win, "Discarded.", 3);
  }

  remove() {
    this.gone = true;
    if (this.timer) { this.win.clearTimeout(this.timer); this.timer = 0; }
    panes.delete(this);
    if (this.tab) { const t = this.tab; this.tab = null; t.pane = null; try { this.doc.getElementById("tabmail").closeTab(t); } catch (e) {} }
    this.root.remove();
    try { this.win.eumailCompose.place(); } catch (e) {}
  }
}

// ── Thunderbird's send code, without a window ───────────────────────────────────────────────
// As Thunderbird's own messages.sendMessage (ext-messages.js, 160): nsIMsgCompose initialised
// with no window, the fields set, sendMsg. The promise ends after the send and the Sent copy.
function attachment(a) {
  const att = Cc["@mozilla.org/messengercompose/attachment;1"].createInstance(Ci.nsIMsgAttachment);
  att.url = a.url; att.name = a.name;
  if (a.type) att.contentType = a.type;
  if (a.size > 0) att.size = a.size;
  return att;
}

export async function deliver(c, mode) {
  const { MailServices } = lazy();
  const identity = c.identity;
  if (!identity) throw new Error("no identity");
  const account = MailServices.accounts.accounts.find(a => a.identities.includes(identity));
  const msgCompose = Cc["@mozilla.org/messengercompose/compose;1"].createInstance(Ci.nsIMsgCompose);
  const params = Cc["@mozilla.org/messengercompose/composeparams;1"].createInstance(Ci.nsIMsgComposeParams);
  params.type = Ci.nsIMsgCompType.New;
  params.identity = identity;
  params.composeFields = Cc["@mozilla.org/messengercompose/composefields;1"].createInstance(Ci.nsIMsgCompFields);
  // The pane always hands over HTML (its text is a document of lines), whatever the identity's own compose window
  // would use: said outright, so the body below is never read as the other kind.
  params.format = Ci.nsIMsgCompFormat.HTML;
  msgCompose.initialize(params);
  const f = msgCompose.compFields;
  f.from = MailServices.headerParser.makeMimeAddress(identity.fullName || "", identity.email);
  f.to = c.to || ""; f.cc = c.cc || ""; f.bcc = c.bcc || "";
  f.subject = (c.subject || "").replace(/\s{74,}/g, "    ").trimEnd();
  if (c.references) f.references = c.references;
  if (identity.replyTo) f.replyTo = identity.replyTo;
  const isSend = mode == Ci.nsIMsgCompDeliverMode.Now || mode == Ci.nsIMsgCompDeliverMode.Later;
  if (c.plain) {
    // "Plain text only": the same HTML of lines, sent as plain text by Thunderbird's own conversion (the plain
    // text handed over here was read as HTML and lost its line breaks, as below)
    f.body = c.html;
    f.deliveryFormat = Ci.nsIMsgCompSendFormat.PlainText;
    f.forcePlainText = true;
    f.useMultipartAlternative = false;
  } else {
    f.body = c.html;
    f.deliveryFormat = Ci.nsIMsgCompSendFormat.Auto;
    if (isSend) {
      // Thunderbird's "Auto": plain text when nothing in it needs HTML, both parts otherwise
      let plain = false;
      try {
        const doc = new DOMParser().parseFromString(c.html, "text/html");
        plain = msgCompose.nodeTreeConvertible(doc.documentElement) == Ci.nsIMsgCompConvertible.Plain;
      } catch (e) {}
      f.forcePlainText = plain;
      f.useMultipartAlternative = !plain;
      // THE BODY STAYS THE HTML. It was swapped for the plain text here, and Thunderbird, composing in HTML, then
      // read that text AS HTML to make the plain mail: every line break in it was white space, and the mail went
      // out as one run-on line (Jim, 2026-12-08: "sent was entirely f***ed with no linebreaks … some emails it
      // worked some didn't": the ones with any formatting took the other branch and were right). Thunderbird
      // makes the plain text from the HTML itself, as it does for the plain half of a formatted mail.
    }
  }
  for (const a of c.attachments || []) f.addAttachment(attachment(a));
  for (const [k, v] of Object.entries(c.headers || {})) f.setHeader(k, v);
  const got = { id: null, folder: null, sent: null };
  const listener = {
    QueryInterface: ChromeUtils.generateQI(["nsIMsgSendListener"]),
    onStartSending() {}, onProgress() {}, onStatus() {}, onSendNotPerformed() {}, onTransportSecurityError() {},
    onStopSending(id, status) { if (Components.isSuccessCode(status) && id) got.sent = id.replace(/^<|>$/g, ""); },
    onGetDraftFolderURI(id, uri) { got.id = (id || "").replace(/^<|>$/g, ""); got.folder = uri; },
  };
  msgCompose.addMsgSendListener(listener);
  try {
    await msgCompose.sendMsg(mode, identity, account ? account.key : "", null);
    // the saved copy's number in its folder, as Thunderbird's send knows it (a mail server's answer to the save, before
    // the folder lists the copy): what takes exactly that copy away later ([dropMessage])
    if (!isSend) { try { const k = msgCompose.messageSend?.messageKey; if (Number.isInteger(k) && k != NO_KEY) got.key = k; } catch (e) {} }
    if (!isSend) keptAsRead(got);
    if (isSend) lookAtSentSoon();
  } finally {
    msgCompose.removeMsgSendListener(listener);
  }
  return got;
}

const NO_KEY = 0xffffffff;        // nsMsgKey_None
const IMAP_SEEN = 0x0001;         // kImapMsgSeenFlag
const IMAP_DELETED = 0x0008;      // kImapMsgDeletedFlag

/**
 * A copy the person saved (a draft, a template) is READ: they wrote it (Jim, 2026-12-14: "i open gmail drafts
 * category and anything i made on eumail is 'unread' - what? i wrote them they arent unread at all"). CAUSE:
 * Thunderbird uploads a draft to a mail server marked \\Draft only (seen with the stand-in server, ui_test.py), so
 * every other program reading that account shows it as new. The server is told it is seen, by the number the save was
 * given; a copy the list already holds is marked there too (a local folder's).
 */
function keptAsRead(got) {
  try {
    if (!got.folder || !got.id) return;
    const folder = lazy().MailUtils.getExistingFolder(got.folder);
    if (!folder) return;
    const h = folder.msgDatabase.getMsgHdrForMessageID(got.id);
    if (folder instanceof Ci.nsIMsgImapMailFolder) {
      const key = Number.isInteger(got.key) && got.key != NO_KEY ? got.key : h ? h.messageKey : NO_KEY;
      if (key != NO_KEY) folder.storeImapFlags(IMAP_SEEN, true, [key], null);
    }
    if (h && !h.isRead) h.markRead(true);
  } catch (e) { H.report("draft kept as read", e); }
}

/**
 * Takes a saved copy ({id, folder, key}) away for good (a draft replaced, sent or discarded).
 *
 * ON A MAIL SERVER THE SERVER IS TOLD FIRST (Jim, 2026-12-14: on Send the mail "appeared in drafts and deleted and
 * again then finally in sent"). CAUSE: Thunderbird's `deleteMessages` on a server folder takes the copy off its own
 * list at once and tells the server after; the folder being read again in between (which the save of the newer copy,
 * the copy to Sent, or the delete itself opening the folder all cause) finds the copy still on the server and lists it
 * again, until the server's answer takes it off a second time: gone, back, gone, for the copy replaced at every save and
 * for the last one at Send. Seen with a stand-in server (ui_test.py), three changes of the list for one copy. Now the
 * server is asked to delete that one copy (by its number there, as Thunderbird's own composer does for a draft its list
 * does not hold: MsgComposeCommands.js RemoveDraft) and the list follows the server's answer: there, then gone, once. A
 * copy the list does not hold yet is taken by the number its save was given, with no reading of the folder (that
 * reading was what first SHOWED such a copy in Drafts, three seconds before taking it out).
 */
async function dropMessage(d, tries = 0) {
  const { MailUtils } = lazy();
  const folder = MailUtils.getExistingFolder(d.folder);
  if (!folder) return false;
  const h = folder.msgDatabase.getMsgHdrForMessageID(d.id);
  if (folder instanceof Ci.nsIMsgImapMailFolder) {
    const key = h ? h.messageKey : d.key;
    if (Number.isInteger(key) && key != NO_KEY) { folder.storeImapFlags(IMAP_DELETED, true, [key], null); return true; }
  }
  if (!h) {
    // a server folder may not list the new copy yet: look again a few times
    if (tries >= 4) return false;
    try { folder.updateFolder(null); } catch (e) {}
    await new Promise(r => Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer).initWithCallback(r, 3000, Ci.nsITimer.TYPE_ONE_SHOT));
    return dropMessage(d, tries + 1);
  }
  folder.deleteMessages([h], null, true, false, null, false);
  return true;
}

/**
 * What is in a Sent folder is READ: the person sent it (Jim, 2026-12-14: "sent mails also show on eumail as unread?
 * but its not d*** unread if i am the one who sent it"). The copy Thunderbird itself keeps is read (checked with the
 * stand-in server); one that shows unread was put in Sent by something else (the provider's own copy of what it
 * sent, a phone, another program), so it is put right where it shows, whoever made it: every Sent folder is looked
 * at once at start and what is unread there is marked read, and so is each mail that arrives in one after. Told to
 * the server, so the other programs agree. `eumail.sent.read` false: left as it comes.
 */
function sentIsRead() {
  const { MailServices } = lazy();
  const on = () => Services.prefs.getBoolPref("eumail.sent.read", true);
  const SENT = Ci.nsMsgFolderFlags.SentMail;
  const waiting = new Map();
  let timer = null;
  const flush = () => {
    timer = null;
    for (const [folder, list] of waiting) {
      try { const l = list.filter(h => !h.isRead); if (l.length) folder.markMessagesRead(l, true); } catch (e) { H.report("sent is read", e); }
    }
    waiting.clear();
  };
  MailServices.mfn.addListener({
    msgAdded(hdr) {
      try {
        if (!on() || hdr.isRead || !(hdr.folder.flags & SENT)) return;
        if (!waiting.has(hdr.folder)) waiting.set(hdr.folder, []);
        waiting.get(hdr.folder).push(hdr);
        if (!timer) { timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer); timer.initWithCallback(flush, 800, Ci.nsITimer.TYPE_ONE_SHOT); }
      } catch (e) {}
    },
  }, MailServices.mfn.msgAdded);
  lookAtSent = () => {
    if (!on()) return;
    for (const server of MailServices.accounts.allServers) {
      let folders = [];
      try { folders = server.rootFolder.getFoldersWithFlags(SENT); } catch (e) {}
      for (const folder of folders) {
        try {
          if (folder.getNumUnread(false) > 0) folder.markAllMessagesRead(null);
          folder.updateFolder(null);      // what the server has put there since: each arrives through msgAdded above
        } catch (e) {}
      }
    }
  };
  lookAtSent();
}
/** Every Sent folder looked at again (at start, and a moment after each send: the provider's own copy lands then). */
let lookAtSent = () => {};
function lookAtSentSoon() {
  const t = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  t.initWithCallback(() => { try { lookAtSent(); } catch (e) {} lookAtSentSoon.timers.delete(t); }, 4000, Ci.nsITimer.TYPE_ONE_SHOT);
  lookAtSentSoon.timers.add(t);
}
lookAtSentSoon.timers = new Set();

function templatesFolder(identity) {
  try { return identity && identity.stationeryFolder ? lazy().MailUtils.getExistingFolder(identity.stationeryFolder) : null; } catch (e) { return null; }
}

function findDraft(d) {
  try {
    const folder = lazy().MailUtils.getExistingFolder(d.folder);
    return folder && folder.msgDatabase.getMsgHdrForMessageID(d.id);
  } catch (e) { return null; }
}

function reason(e) {
  const s = String((e && (e.message || e.name)) || e || "");
  if (/NS_ERROR_(UNKNOWN_HOST|CONNECTION_REFUSED|NET_)/.test(s) || /0x804b00(0d|1e|14)/.test(s)) return "the mail server could not be reached";
  return s.replace(/^\[Exception\.\.\. "?/, "").slice(0, 160) || "an error";
}

// ── reading the mail a pane starts from ─────────────────────────────────────────────────────
function mimeOf(hdr) {
  const { MsgHdrToMimeMessage } = ChromeUtils.importESModule("resource:///modules/gloda/MimeMessage.sys.mjs");
  return new Promise((resolve, reject) => {
    try {
      MsgHdrToMimeMessage(hdr, null, (h, m) => (m ? resolve(m) : reject(new Error("could not read the mail"))), true, {});
    } catch (e) { reject(e); }
  });
}

function bodies(part, out = { html: null, text: null }) {
  if (!part) return out;
  const type = (part.contentType || "").toLowerCase();
  const isFile = typeof part.name == "string" && part.url;   // an attachment proper
  if (!isFile && type == "text/html" && out.html == null && typeof part.body == "string") out.html = part.body;
  if (!isFile && type == "text/plain" && out.text == null && typeof part.body == "string") out.text = part.body;
  for (const p of part.parts || []) bodies(p, out);
  return out;
}

async function quoteOf(hdr) {
  let m;
  try { m = await mimeOf(hdr); } catch (e) { return ""; }
  const b = bodies(m);
  if (b.html != null) return sanitize(b.html);
  if (b.text != null) return escape(b.text).replace(/\r?\n/g, "<br>");
  return "";
}

/** Gecko's own sanitizer: no scripts, no handlers, no forms, no remote pictures, no <style>. */
export function sanitize(html) {
  const U = Ci.nsIParserUtils;
  // style attributes stay (a mail's colours and sizes); <style> sheets go, they would restyle the window
  const out = Cc["@mozilla.org/parserutils;1"].getService(U).sanitize(String(html || ""), U.SanitizerCidEmbedsOnly | U.SanitizerDropForms | U.SanitizerAllowStyle);
  const d = new DOMParser().parseFromString(out, "text/html");
  for (const s of d.querySelectorAll("style, link, meta, title, base")) s.remove();
  return d.body.innerHTML;
}

function escape(s) {
  return String(s).replace(/[&<>"]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
}

function quoteText(node) {
  return (node.textContent || "").split("\n").map(l => "> " + l).join("\n");
}

function decodedAddresses(raw) {
  const { MailServices } = lazy();
  try { return MailServices.headerParser.parseEncodedHeader(raw || "", null); } catch (e) { return []; }
}

function addressText(list) {
  return list.map(a => a.toString()).join(", ");
}

/** Who a reply goes to: the sender (or their Reply-To); for Reply all, everyone else on Cc. A
 *  reply to one's own sent mail goes to its recipients, as in Gmail. */
export function replyAddresses(hdr, all, me) {
  const replyTo = hdr.getStringProperty("replyTo");
  const from = decodedAddresses(replyTo || hdr.author);
  const mine = a => me.has((a.email || "").toLowerCase());
  let to = from.filter(a => !mine(a));
  const others = [...decodedAddresses(hdr.recipients), ...decodedAddresses(hdr.ccList)];
  if (!to.length) { to = decodedAddresses(hdr.recipients).filter(a => !mine(a)); }
  let cc = [];
  if (all) {
    const seen = new Set(to.map(a => (a.email || "").toLowerCase()));
    for (const a of others) {
      const k = (a.email || "").toLowerCase();
      if (!k || seen.has(k) || mine(a)) continue;
      seen.add(k); cc.push(a);
    }
  }
  return { to: addressText(to), cc: addressText(cc) };
}

function bareSubject(hdr) { return hdr.mime2DecodedSubject || ""; }
export function replySubject(hdr) { return "Re: " + bareSubject(hdr); }
export function forwardSubject(hdr) {
  const re = hdr.flags & Ci.nsMsgMessageFlags.HasRe ? "Re: " : "";
  return "Fwd: " + re + bareSubject(hdr);
}

function references(hdr) {
  const refs = [];
  for (let i = 0; i < hdr.numReferences; i++) refs.push("<" + hdr.getStringReference(i).replace(/^<|>$/g, "") + ">");
  if (hdr.messageId) refs.push("<" + hdr.messageId + ">");
  return refs.join(" ");
}

function dateText(hdr) {
  try { return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(new Date(hdr.date / 1000)); } catch (e) { return ""; }
}

function quoteHeader(hdr) {
  return "<div class=\"moz-cite-prefix\">On " + escape(dateText(hdr)) + ", " + escape(hdr.mime2DecodedAuthor || hdr.author) + " wrote:<br></div>";
}

function forwardHeader(hdr) {
  const row = (k, v) => v ? `<tr><th valign="baseline" align="right" nowrap="nowrap">${k}: </th><td>${escape(v)}</td></tr>` : "";
  return "<div class=\"moz-forward-container\"><br>-------- Forwarded Message --------<br><table class=\"moz-email-headers-table\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tbody>"
    + row("Subject", hdr.mime2DecodedSubject) + row("Date", dateText(hdr)) + row("From", hdr.mime2DecodedAuthor)
    + row("To", hdr.mime2DecodedRecipients) + "</tbody></table><br></div>";
}

// Attachments of the mail a pane starts from are copied to private temporary files first: the
// pane then holds only files, which stay valid when a draft they came from is replaced.
async function tempFile(name) {
  const dir = PathUtils.join(PathUtils.tempDir, "eumail-compose-" + Services.appinfo.processID);
  await IOUtils.makeDirectory(dir, { permissions: 0o700 });
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  f.initWithPath(dir);
  f.append((name || "attachment").replace(/[\/\\\0]/g, "_").slice(0, 120) || "attachment");
  f.createUnique(Ci.nsIFile.NORMAL_FILE_TYPE, 0o600);
  try {
    Cc["@mozilla.org/uriloader/external-helper-app-service;1"].getService(Ci.nsPIExternalAppLauncher).deleteTemporaryFileOnExit(f);
  } catch (e) {}
  return f;
}

/** Everything a stream brings, as it comes. Read to its end and not "while there is more to read": a stream that has
 *  ended answers that question with an error, so every file of a forwarded mail or reopened draft was lost (2026-12-17). */
function allOf(start, what) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    start({
      QueryInterface: ChromeUtils.generateQI(["nsIStreamListener", "nsIRequestObserver"]),
      onStartRequest() {},
      onDataAvailable(request, stream, offset, count) {
        const bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream);
        bin.setInputStream(stream);
        chunks.push(new Uint8Array(bin.readByteArray(count)));
      },
      onStopRequest(request, status) {
        if (!Components.isSuccessCode(status)) { reject(new Error("could not read " + what + " (" + status.toString(16) + ")")); return; }
        const all = new Uint8Array(chunks.reduce((s, c) => s + c.length, 0));
        let o = 0; for (const c of chunks) { all.set(c, o); o += c.length; }
        resolve(all);
      },
    });
  });
}

function fetchBytes(url) {
  const { NetUtil } = ChromeUtils.importESModule("resource://gre/modules/NetUtil.sys.mjs");
  return allOf(listener => NetUtil.newChannel({ uri: url, loadUsingSystemPrincipal: true }).asyncOpen(listener), url);
}

async function asFile(url, name, type) {
  const bytes = await fetchBytes(url);
  const f = await tempFile(name);
  await IOUtils.write(f.path, bytes);
  return { name, url: Services.io.newFileURI(f).spec, type: type || "", size: bytes.length, file: f };
}

const FILE = "application/x-moz-file", MAIL = "text/x-moz-message", PROMISE = "application/x-moz-file-promise";

const URIS = "text/uri-list";

// ── eufiles as the chooser (eufiles-desktop PickMode) ──
// (EUMAIL_EUFILES: compose_test.py's stand-in; nobody else sets it)
const EUFILES = Services.env.get("EUMAIL_EUFILES") || "/opt/eufiles/bin/eufiles";
/** True when eufiles is on this computer, stands in GNOME Files' place (its Settings › This computer's file manager)
 *  and eumail.attach.eufiles is on. */
function eufilesPicks() {
  if (!Services.prefs.getBoolPref("eumail.attach.eufiles", true)) return false;
  try {
    const bin = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    bin.initWithPath(EUFILES);
    if (!bin.exists() || !bin.isExecutable()) return false;
    const role = Services.dirsvc.get("Home", Ci.nsIFile);
    for (const part of [".config", "eufiles", "system-role.json"]) role.append(part);
    if (!role.exists()) return false;
    const { NetUtil } = ChromeUtils.importESModule("resource://gre/modules/NetUtil.sys.mjs");
    const stream = Cc["@mozilla.org/network/file-input-stream;1"].createInstance(Ci.nsIFileInputStream);
    stream.init(role, -1, 0, 0);
    const text = NetUtil.readInputStreamToString(stream, stream.available(), { charset: "UTF-8" });
    stream.close();
    return JSON.parse(text).on === true;
  } catch (e) { return false; }
}
/** The paths chosen in eufiles' window ([] for none), or null when it could not be started. */
async function pickWithEufiles() {
  const out = Services.dirsvc.get("TmpD", Ci.nsIFile);
  out.append("eumail-pick.txt");
  try {
    out.createUnique(Ci.nsIFile.NORMAL_FILE_TYPE, 0o600);
    const { Subprocess } = ChromeUtils.importESModule("resource://gre/modules/Subprocess.sys.mjs");
    const proc = await Subprocess.call({ command: EUFILES, arguments: ["--pick", "--multiple", "--title=Attach files", "--wants=files to attach", "--out=" + out.path] });
    const { exitCode } = await proc.wait();
    if (exitCode === 4) return [];   // closed without a choice (PickMode.CANCELLED)
    if (exitCode !== 0) return null;
    const text = new TextDecoder().decode(await IOUtils.read(out.path));
    return text.split("\0").filter(p => p.startsWith("/"));
  } catch (e) { console.error("eumail: eufiles' chooser", e); return null; }
  finally { try { out.remove(false); } catch (e) {} }
}

/** The files on the system's clipboard (`text/uri-list`, which every file manager offers); [] when it holds none. */
function copiedFiles() {
  try {
    if (!Services.clipboard.hasDataMatchingFlavors([FILE], Services.clipboard.kGlobalClipboard)) return [];
    const t = Cc["@mozilla.org/widget/transferable;1"].createInstance(Ci.nsITransferable);
    t.init(null);
    t.addDataFlavor(URIS);
    Services.clipboard.getData(t, Services.clipboard.kGlobalClipboard);
    const got = {};
    t.getTransferData(URIS, got);
    // Gecko hands a kind it does not know over as text of two bytes to a letter
    let list = "";
    for (const c of got.value.QueryInterface(Ci.nsISupportsString).data) list += String.fromCharCode(c.charCodeAt(0) & 255, c.charCodeAt(0) >> 8);
    return filesOf(list.replaceAll("\0", ""));
  } catch (e) { H.report("clipboard", e); return []; }
}

/** The files a list of addresses names (file:// only; one to a line, # lines are comments). */
function filesOf(list) {
  const out = [];
  for (const l of String(list || "").split(/\r?\n/)) {
    const u = l.trim();
    if (!u.startsWith("file://")) continue;
    try { out.push(Services.io.newURI(u).QueryInterface(Ci.nsIFileURL).file); } catch (e) {}
  }
  return out;
}

/**
 * Whether a drag carries something to attach: files, whole mails, another mail's attachments. Every form a file can
 * come in (2026-12-21, Jim: "a simple drag an attachment into an email compose STILL doesnt work"; the real-pointer
 * test passed, his desktop did not): Mozilla's own file type at ANY item, the system's list of file addresses, or the
 * page's "Files". Checked at drop by what can really be read.
 */
function attachable(dt) {
  if (!dt) return false;
  const all = [...(dt.types || [])];
  for (let i = 0; i < (dt.mozItemCount || 0); i++) all.push(...dt.mozTypesAt(i));
  return all.includes(FILE) || all.includes(MAIL) || all.includes("Files") || all.includes("application/x-moz-file-promise-url") ||
    (all.includes(PROMISE) && all.includes("text/x-moz-url")) ||
    (all.includes(URIS) && (dt.mozItemCount > 0) && (() => { try { return filesOf(dt.getData(URIS)).length > 0 || dt.getData(URIS) === ""; } catch (e) { return true; } })());
}

/** What the last drags onto a composer carried: their types only, never a name or a byte of them (`last-drops.txt`). */
function noteDrag(what, dt) {
  try {
    const items = [];
    for (let i = 0; i < (dt?.mozItemCount || 0); i++) items.push([...dt.mozTypesAt(i)].join(","));
    const line = new Date().toISOString().slice(0, 19) + "  " + what + "  types: " + [...(dt?.types || [])].join(",") + "  items: " + items.join(" | ") + "\n";
    if (what.startsWith("over") && line.slice(20) == noteDrag.last) return;   // a drag passing over says it once
    noteDrag.last = line.slice(20);
    const f = PathUtils.join(PathUtils.parent(PathUtils.profileDir), "last-drops.txt");
    // ("append" alone fails while the file is not there yet); kept small: past 64 KB it starts over
    IOUtils.stat(f).then(st => st.size > 65536, () => false)
      .then(big => IOUtils.writeUTF8(f, line, { mode: big ? "overwrite" : "appendOrCreate" })).catch(() => {});
  } catch (e) {}
}

/** What a drop carries, one entry a thing: {file} | {mail: its address} | {url, name, type} (an attachment). */
function carried(dt) {
  const out = [];
  for (let i = 0; i < dt.mozItemCount; i++) {
    const types = [...dt.mozTypesAt(i)];
    const get = t => { try { return types.includes(t) ? dt.mozGetDataAt(t, i) : null; } catch (e) { return null; } };
    const f = get(FILE);
    if (f instanceof Ci.nsIFile) { out.push({ file: f }); continue; }
    const mail = get(MAIL);
    if (mail) { out.push({ mail: String(mail) }); continue; }
    // Thunderbird's attachment list: address, name, size, type, one to a line
    const [url, name, , type] = String(get("text/x-moz-url") || "").split("\n");
    if (url && types.includes(PROMISE)) { out.push({ url, name: name || "attachment", type }); continue; }
    // the system's list of file addresses (what a file manager offers when Mozilla's own type is not made from it)
    for (const file of filesOf(get(URIS))) out.push({ file });
  }
  if (!out.length) {
    // last: the page's own Files (each knows its path inside Mozilla)
    for (const f of dt.files || []) { try { if (f.mozFullPath) { const n = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); n.initWithPath(f.mozFullPath); out.push({ file: n }); } } catch (e) {} }
  }
  // one file named twice (its own type and the address list) is attached once
  const seen = new Set();
  return out.filter(t => { const k = t.file ? "f:" + t.file.path : t.mail ? "m:" + t.mail : "u:" + t.url; if (seen.has(k)) return false; seen.add(k); return true; });
}

/** @returns {{files, missing}}: the mail's files, and the names of those that could not be read. */
async function attachmentsOf(hdr, m) {
  const files = [], missing = [];
  try { m = m || await mimeOf(hdr); } catch (e) { H.report("attachments", e); return { files, missing: hdr.flags & Ci.nsMsgMessageFlags.Attachment ? ["its files"] : [] }; }
  for (const a of m.allUserAttachments || []) {
    if (!a.url || a.isExternal) { missing.push(a.name || "a file kept elsewhere"); continue; }
    try { files.push(await asFile(a.url, a.name, a.contentType)); } catch (e) { H.report("attachment", e); missing.push(a.name || "a file"); }
  }
  return { files, missing };
}

/** A mail as it arrived, as an .eml file. Asked of the message service, as Thunderbird does itself. */
async function wholeMessage(hdr) {
  const { MailServices } = lazy();
  const uri = hdr.folder.getUriForMsg(hdr);
  const bytes = await allOf(listener => MailServices.messageServiceFromURI(uri).streamMessage(uri, listener, null, false, ""), uri);
  if (!bytes.length) throw new Error("nothing came of " + uri);
  const name = (hdr.mime2DecodedSubject || "Forwarded message").replace(/[\/\\:*?"<>|]/g, "_").slice(0, 100) + ".eml";
  const f = await tempFile(name);
  const mail = asItArrived(bytes);
  await IOUtils.write(f.path, mail);
  return { name, url: Services.io.newFileURI(f).spec, type: "message/rfc822", size: mail.length, file: f };
}

/** Without the lines this computer's own mail folder added above the mail (read or not, tags, which account). */
export function asItArrived(bytes) {
  let text = "", at = 0;
  for (let i = 0; i < bytes.length; i += 32768) text += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
  const gap = text.search(/\r?\n\r?\n/), end = gap < 0 ? text.length : gap + 1;
  const head = text.slice(0, end).replace(/^From [^\n]*\n/, "").replace(/^(X-Mozilla-(Status2?|Keys)|X-Account-Key|X-UIDL):[^\n]*\n(?:[ \t][^\n]*\n)*/gim, "");
  const out = new Uint8Array(head.length + text.length - end);
  for (; at < head.length; at++) out[at] = head.charCodeAt(at);
  out.set(bytes.subarray(end), at);
  return out;
}

/** A saved mail (a draft, a scheduled mail) as a pane or a send wants it. */
export async function compositionFrom(hdr) {
  const m = await mimeOf(hdr);
  const h = name => { const v = m.headers && m.headers[name]; return Array.isArray(v) ? v.join(", ") : (v || ""); };
  const b = bodies(m);
  const got = await attachmentsOf(hdr, m);
  return {
    to: h("to"), cc: h("cc"), bcc: h("bcc"),
    subject: hdr.mime2DecodedSubject ? (hdr.flags & Ci.nsMsgMessageFlags.HasRe ? "Re: " : "") + hdr.mime2DecodedSubject : h("subject"),
    references: h("references"),
    identityKey: h("x-identity-key"),
    html: b.html != null ? b.html : null,
    text: b.text != null ? b.text : "",
    attachments: got.files, missing: got.missing,
  };
}

function size(n) {
  if (n < 1024) return n + " B";
  if (n < 1048576) return Math.round(n / 1024) + " KB";
  return (n / 1048576).toFixed(1) + " MB";
}

/** The words Thunderbird's own attachment reminder looks for (its setting), in the text written (not the quote). */
export function mentionsAttachment(text) {
  let words = "attachment,attached,attaching";
  try {
    const p = Services.prefs.getComplexValue("mail.compose.attachment_reminder_keywords", Ci.nsIPrefLocalizedString).data;
    if (p) words = p;
  } catch (e) {
    try { words = Services.prefs.getCharPref("mail.compose.attachment_reminder_keywords", words) || words; } catch (x) {}
  }
  if (!Services.prefs.getBoolPref("mail.compose.attachment_reminder", true)) return false;
  const mine = String(text || "").split(/\n-- \n/)[0];
  return words.split(",").map(w => w.trim()).filter(Boolean).some(w => new RegExp("(^|[^\\p{L}])" + w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "($|[^\\p{L}])", "iu").test(mine));
}

// ── the caret keys in the text ───────────────────────────────────────────────────────────────
// WHY (Jim 2026-12-03: "arrow keys in navigating compose in eumail … do not work at all"; measured on 161 with
// compose_test.py). The text is an editable <div> in Thunderbird's main window, a chrome document. There Gecko does
// not take the focused editable for an editor when a caret key comes: it runs the window's own caret-browsing
// commands, which move the caret and then "move the focus to the caret" (MOVEFOCUS_CARET), and the focus lands on the
// first button of the window (the side bar's pinned button). So the first ←, →, ↑, ↓, Home, End, Page Up/Down,
// Ctrl+← … moved the caret once and threw the keyboard out of the mail; every key after it went elsewhere. Any
// editable <div> in that window does the same (tried with a bare one); <input>s and Shift+keys (selecting) are not
// touched. Here the keys that would collapse the caret are done by the selection itself (Selection.modify, the same
// moves Gecko's own editor makes), before the window can see them; Shift, typing, Backspace/Delete stay Gecko's.
/** Where the caret is on screen ({top, bottom}), or null when nothing near it has a box to measure. */
function caretBox(sel, doc) {
  const real = r => r && (r.height > 0 || r.width > 0 || r.top != 0 || r.left != 0) ? r : null;
  const range = sel.getRangeAt(0);
  let r = real(range.getClientRects()[0]) || real(range.getBoundingClientRect());
  if (r) return r;
  const node = sel.focusNode, at = sel.focusOffset;
  if (node.nodeType == 3) {
    // the character after the caret, or the one before it
    const probe = doc.createRange();
    if (at < node.length) { probe.setStart(node, at); probe.setEnd(node, at + 1); r = real(probe.getClientRects()[0]); }
    if (!r && at > 0) { probe.setStart(node, at - 1); probe.setEnd(node, at); const rs = probe.getClientRects(); r = real(rs[rs.length - 1]); }
    return r || real(node.parentNode.getBoundingClientRect());
  }
  // an element: the child the caret stands before (a <br> on an empty line), else the one before, else itself if it is a line
  const kids = node.childNodes;
  for (const k of [kids[at], kids[at - 1]]) {
    if (!k) continue;
    if (k.nodeType == 1) { r = real(k.getClientRects()[0]) || real(k.getBoundingClientRect()); }
    else if (k.nodeType == 3 && k.length) { const probe = doc.createRange(); probe.selectNodeContents(k); const rs = probe.getClientRects(); r = real(k === kids[at] ? rs[0] : rs[rs.length - 1]); }
    if (r) return r;
  }
  return null;
}

/**
 * Text pasted from a web page keeps its form (bold, links, lists) and drops the page's dress: its colours, grounds,
 * typefaces and sizes. The composer has no tool for those, so they could only arrive by a paste: black text pasted
 * into the dark composer was unreadable while writing, and went out as black-on-nothing to a reader in the dark.
 * Ctrl+Shift+V (the words alone) and pasted files are Gecko's own. `eumail.compose.cleanPaste` false: as pasted.
 */
export function undress(html, win) {
  const d = new win.DOMParser().parseFromString(sanitize(html), "text/html");
  for (const n of d.body.querySelectorAll("*")) {
    for (const a of ["color", "bgcolor", "face", "size", "class", "id"]) n.removeAttribute(a);
    if (n.style && n.getAttribute("style") != null) {
      for (const k of ["color", "background", "background-color", "background-image", "font-family", "font-size", "font", "line-height", "-webkit-text-fill-color"]) n.style.removeProperty(k);
      if (!n.getAttribute("style")?.trim()) n.removeAttribute("style");
    }
  }
  return d.body.innerHTML;
}
function cleanPaste(pane) {
  const ed = pane.editor;
  let plain = false; // Ctrl+Shift+V: the same paste event, without the form
  ed.addEventListener("keydown", ev => { if ((ev.key || "").toLowerCase() == "v") plain = ev.shiftKey; }, true);
  ed.addEventListener("paste", ev => {
    const words = plain; plain = false;
    if (words || ev.defaultPrevented || !Services.prefs.getBoolPref("eumail.compose.cleanPaste", true)) return;
    let html = "";
    try { html = ev.clipboardData?.getData("text/html") || ""; } catch (e) { return; }
    if (!html) return;
    let clean;
    try { clean = undress(html, pane.win); } catch (e) { return; } // Gecko's own paste then
    if (!clean) return;
    ev.preventDefault();
    pane.doc.execCommand("insertHTML", false, clean);
    pane.changed();
  });
}

/** The format a key asks for in the text (Ctrl or ⌘ held), by the letter typed, Caps Lock or not; Gmail's keys for the rest. */
function formatKey(ev) {
  const k = (ev.key || "").toLowerCase();
  if (!ev.shiftKey) return { b: "bold", i: "italic", u: "underline", k: "createLink", "\\": "removeFormat", z: "undo", y: "redo" }[k] || null;
  if (k == "z") return "redo";
  if (ev.code == "Digit7") return "insertOrderedList";
  if (ev.code == "Digit8") return "insertUnorderedList";
  if (ev.code == "Digit9") return "formatBlock:blockquote";
  return null;
}

function caretKeys(editor) {
  const doc = editor.ownerDocument, win = doc.defaultView;
  const lines = () => {
    const lh = parseFloat(win.getComputedStyle(editor).lineHeight) || 20;
    return Math.max(1, Math.floor((editor.clientHeight || 200) / lh) - 1);
  };
  editor.addEventListener("keydown", ev => {
    if (ev.defaultPrevented || ev.shiftKey || ev.altKey || ev.metaKey || ev.isComposing) return;
    const sel = win.getSelection();
    if (!sel || !sel.rangeCount || !editor.contains(sel.focusNode)) return;
    const ctrl = ev.ctrlKey;
    // the first or last place for the caret: inside the first or last line, not before it
    const edge = start => {
      const w = doc.createTreeWalker(editor, 5 /* elements and text */, { acceptNode: n => (n.nodeType == 3 || n.localName == "br" ? 1 : 3) });
      let n = null;
      if (start) n = w.nextNode(); else { for (let x = w.nextNode(); x; x = w.nextNode()) n = x; }
      if (!n) { sel.collapse(editor, start ? 0 : editor.childNodes.length); return; }
      if (n.nodeType == 3) sel.collapse(n, start ? 0 : n.length);
      else sel.collapse(n.parentNode, [...n.parentNode.childNodes].indexOf(n));
    };
    const move = (dir, unit, times = 1) => { for (let i = 0; i < times; i++) sel.modify("move", dir, unit); };
    switch (ev.key) {
      case "ArrowLeft": move("left", ctrl ? "word" : "character"); break;
      case "ArrowRight": move("right", ctrl ? "word" : "character"); break;
      case "ArrowUp": move("backward", "line"); break;
      case "ArrowDown": move("forward", "line"); break;
      case "Home": if (ctrl) edge(true); else move("backward", "lineboundary"); break;
      case "End": if (ctrl) edge(false); else move("forward", "lineboundary"); break;
      case "PageUp": move("backward", "line", lines()); break;
      case "PageDown": move("forward", "line", lines()); break;
      default: return;
    }
    ev.preventDefault();
    // The caret kept in sight when the text scrolls, and ONLY then (Jim 2026-12-04: "even if cursor in view any
    // time tap an arrow key itll jump you around … only scroll force like that from arrow keys when not already in
    // view"). The jump: a collapsed range on an empty line, or at the start of one, has no box at all, and
    // getBoundingClientRect answers 0,0,0,0, which read as "far above the text" and scrolled by the editor's own
    // distance from the top of the window. So the caret's place is measured from something that has a box (caretBox),
    // and when nothing has one the scroll is left alone.
    try {
      const r = caretBox(sel, doc), box = editor.getBoundingClientRect();
      if (r) {
        if (r.top < box.top) editor.scrollTop -= box.top - r.top;
        else if (r.bottom > box.bottom) editor.scrollTop += r.bottom - box.bottom;
      }
    } catch (e) {}
  });
}

// ── addresses as you type: the people written with, and the address books ─────────────────────
// As Gmail (Jim 2026-12-03: "'to' and cc/bcc should provide suggestions, of course"): the people the person has
// corresponded with (Thunderbird's index, ranked by how much and how recently: EumailSearch.people, the search box's
// own ranking) first, then address-book entries not among them; name and address on each line; after every comma;
// ↑ ↓ choose, Enter or Tab take, Esc closes; a click takes. Addresses already in the field are not offered again.
function suggest(pane, input) {
  let list = null, items = [], index = -1, book = null, asked = 0;
  const close = () => { if (list) { list.remove(); list = null; } items = []; index = -1; };
  const pick = item => {
    const parts = input.value.split(",");
    parts[parts.length - 1] = " " + (item.name ? `${item.name} <${item.email}>` : item.email);
    input.value = parts.join(",").replace(/^\s+/, "") + ", ";
    close();
    pane.changed(); pane.retitle();
    input.focus();
    input.setSelectionRange(input.value.length, input.value.length);
  };
  const load = () => {
    if (book) return book;
    book = [];
    try {
      for (const dir of lazy().MailServices.ab.directories) {
        if (dir.isRemote) continue;
        for (const card of dir.childCards) {
          if (card.isMailList) continue;
          for (const email of card.emailAddresses || [card.primaryEmail]) if (email) book.push({ name: card.displayName || "", email });
          if (book.length > 5000) break;
        }
      }
    } catch (e) { H.report("address book", e); }
    return book;
  };
  // the address books change rarely; read them again the next time the field is used
  input.addEventListener("focus", () => { book = null; });
  const draw = () => {
    if (!items.length) return close();
    if (!list) {
      list = H.el(pane.doc, "div", { class: "ec-suggest", role: "listbox" });
      input.closest(".ec-row").appendChild(list);
    }
    list.replaceChildren();
    items.forEach((it, n) => {
      const row = H.el(pane.doc, "div", { class: "ec-suggestion" + (n == index ? " on" : ""), role: "option", title: it.email });
      if (it.name && it.name.toLowerCase() != it.email.toLowerCase()) {
        const name = H.el(pane.doc, "span", { class: "ec-s-name" }); name.textContent = it.name;
        const addr = H.el(pane.doc, "span", { class: "ec-s-addr" }); addr.textContent = it.email;
        row.append(name, addr);
      } else {
        row.textContent = it.email;
      }
      row.addEventListener("mousedown", ev => { ev.preventDefault(); pick(it); });
      list.appendChild(row);
    });
    const on = list.children[index];
    if (on) on.scrollIntoView({ block: "nearest" });
  };
  const has = (word, it) => {
    const w = word.toLowerCase();
    return it.email.toLowerCase().includes(w) || it.name.toLowerCase().split(/\s+/).some(p => p.startsWith(w)) || it.name.toLowerCase().startsWith(w);
  };
  const refresh = async () => {
    const word = input.value.split(",").pop().trim();
    const me = ++asked;
    if (!word) return close();
    const taken = new Set();
    try { for (const a of lazy().MailServices.headerParser.makeFromDisplayAddress(input.value.split(",").slice(0, -1).join(","))) if (a.email) taken.add(a.email.toLowerCase()); } catch (e) {}
    let written = [];
    try { written = await Search.people(word, 8); } catch (e) { H.report("compose people", e); }
    if (me != asked) return;   // the person typed on meanwhile
    const out = [], seen = new Set(taken);
    const cards = new Map(load().map(c => [c.email.toLowerCase(), c]));
    for (const p of written) {
      const k = String(p.addr).toLowerCase();
      if (seen.has(k)) continue;
      seen.add(k);
      // the person's own card names them as the person chose
      out.push({ name: (cards.get(k) && cards.get(k).name) || p.name || "", email: p.addr });
    }
    for (const c of load()) {
      if (out.length >= 8) break;
      const k = c.email.toLowerCase();
      if (seen.has(k) || !has(word, c)) continue;
      seen.add(k);
      out.push(c);
    }
    items = out.slice(0, 8);
    index = items.length ? 0 : -1;
    draw();
  };
  input.addEventListener("input", () => { refresh().catch(e => H.report("compose suggest", e)); });
  input.addEventListener("keydown", ev => {
    if (!list || ev.isComposing) return;
    if (ev.key == "ArrowDown" || ev.key == "ArrowUp") { ev.preventDefault(); index = (index + (ev.key == "ArrowDown" ? 1 : items.length - 1)) % items.length; draw(); }
    else if ((ev.key == "Enter" || ev.key == "Tab") && index >= 0 && !ev.ctrlKey && !ev.metaKey && !ev.altKey && !ev.shiftKey) { ev.preventDefault(); pick(items[index]); }
    else if (ev.key == "Escape") { ev.preventDefault(); ev.stopPropagation(); close(); }
  });
  input.addEventListener("blur", () => pane.win.setTimeout(close, 150));
}

// ── the right-click menu of the text (spelling, cut/copy/paste) ───────────────────────────────
// The pane's text lives in the main window's own document, where a right click brings NO menu unless we give
// one: so a word underlined as misspelt offered nothing (Jim, 2026-12-08: "right click for spell check in
// eumail not working"). This is Gecko's own spelling service (the one a web page's text box gets): its
// suggestions, Add to dictionary, Ignore; then the plain editing commands.
function textMenu(pane, node, ev) {
  const doc = pane.doc, win = pane.win;
  ev.preventDefault();
  let editor = null;
  try { editor = node.editor || win.docShell.editor || win.docShell.editingSession.getEditorForWindow(win); } catch (e) { /* no editor: the plain commands only */ }
  let popup = doc.getElementById("eumail-compose-text-menu");
  if (!popup) {
    popup = doc.createXULElement("menupopup");
    popup.id = "eumail-compose-text-menu";
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(popup);
  }
  popup.replaceChildren();
  const item = (label, fn, off) => {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", label);
    if (off) m.setAttribute("disabled", "true");
    m.addEventListener("command", () => { try { fn(); } catch (e) { H.report("text menu", e); } });
    popup.appendChild(m);
    return m;
  };
  const line = () => popup.appendChild(doc.createXULElement("menuseparator"));
  let isc = null;
  if (editor) {
    try {
      const { InlineSpellChecker } = ChromeUtils.importESModule("resource://gre/modules/InlineSpellChecker.sys.mjs");
      isc = new InlineSpellChecker(editor);
      // where the click fell; a menu opened from the keyboard has no such place, so the caret's
      const fromSel = !ev.rangeParent && node.localName != "input" ? win.getSelection() : null;
      isc.initFromEvent(ev.rangeParent || fromSel?.focusNode || null, ev.rangeParent ? ev.rangeOffset : fromSel?.focusOffset || 0);
    } catch (e) { isc = null; }
  }
  if (isc && isc.canSpellCheck && isc.enabled && isc.overMisspelling) {
    // Gecko's helper writes the suggestions as menu items that replace the word when chosen
    const n = isc.addSuggestionsToMenuOnParent(popup, null, 5);
    if (!n) item("No suggestions", () => {}, true);
    line();
    item("Add to dictionary", () => isc.addToDictionary());
    item("Ignore this word", () => isc.ignoreWord());
    line();
  }
  popup.addEventListener("popuphidden", () => { try { isc?.uninit(); } catch (e) { /* gone already */ } }, { once: true });
  const sel = node.localName == "input" ? node.selectionStart != node.selectionEnd : !win.getSelection().isCollapsed;
  const run = c => { node.focus(); if (!doc.execCommand(c)) win.goDoCommand("cmd_" + c); };
  item("Cut", () => run("cut"), !sel);
  item("Copy", () => run("copy"), !sel);
  item("Paste", () => { node.focus(); if (!pane.pasteFiles()) win.goDoCommand("cmd_paste"); });
  line();
  item("Select all", () => { node.focus(); if (node.localName == "input") node.select(); else win.getSelection().selectAllChildren(node); });
  if (isc && isc.canSpellCheck) {
    line();
    const m = item("Check spelling", () => isc.toggleEnabled());
    m.setAttribute("type", "checkbox");
    if (isc.enabled) m.setAttribute("checked", "true");
  }
  popup.openPopupAtScreen(ev.screenX, ev.screenY, true);
}

/** The text of the pane's lines as plain text, one "\n" a line, by Gecko's own HTML-to-text (an element's innerText
 *  gave an empty line two breaks here, so a blank line became two each time the text was taken). */
function plainOf(html) {
  try {
    const E = Ci.nsIDocumentEncoder;
    return Cc["@mozilla.org/parserutils;1"].getService(Ci.nsIParserUtils).convertToPlainText(String(html || ""), E.OutputLFLineBreak | E.OutputPersistNBSP, 0).replace(/\n+$/, "");
  } catch (e) { H.report("plain text", e); return ""; }
}

// ── small shared pieces ─────────────────────────────────────────────────────────────────────
function menu(doc, items) {
  let popup = doc.getElementById("eumail-compose-menu");
  if (!popup) {
    popup = doc.createXULElement("menupopup");
    popup.id = "eumail-compose-menu";
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(popup);
  }
  popup.replaceChildren();
  for (const [label, fn] of items) {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", label);
    m.addEventListener("command", () => { try { fn(); } catch (e) { H.report("compose menu", e); } });
    popup.appendChild(m);
  }
  return popup;
}

/** A line at the bottom of the main window for a few seconds: "Sent “…”". */
function say(win, text, seconds = 5, buttons = []) {
  try { H.strip(win, { text: () => text, seconds, buttons, quiet: true }); } catch (e) { H.report("say", e); }
}

/** "tomorrow 08:00", "Mon 24 Nov 13:00". */
export function when(ms, now = new Date()) {
  const d = new Date(ms);
  const time = d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  const day0 = new Date(now); day0.setHours(0, 0, 0, 0);
  const days = Math.floor((new Date(d).setHours(0, 0, 0, 0) - day0.getTime()) / 86400000);
  if (days == 0) return "today " + time;
  if (days == 1) return "tomorrow " + time;
  return d.toLocaleDateString([], { weekday: "short" }) + " " + d.getFullYear() + "/" + String(d.getMonth() + 1).padStart(2, "0") + "/" + String(d.getDate()).padStart(2, "0") + " " + time;
}

/** Gmail's "Schedule send" choices: [label, Date]. */
export function scheduleTimes(now = new Date()) {
  const at = (days, h) => { const d = new Date(now); d.setDate(d.getDate() + days); d.setHours(h, 0, 0, 0); return d; };
  const out = [["Tomorrow morning", at(1, 8)], ["Tomorrow afternoon", at(1, 13)]];
  const toMon = (1 - now.getDay() + 7) % 7 || 7;
  if (toMon != 1) out.push(["Monday morning", at(toMon, 8)]);
  return out;
}

// ── Send later: the list, the clock ─────────────────────────────────────────────────────────
// Each scheduled mail is a draft (in the identity's Drafts, with an X-Eumail-Send-At header)
// plus a line in the profile's eumail-scheduled.json. eumail sends it at the time while it runs;
// one whose time passed while eumail was closed is sent soon after the next start, and the main
// window says so. Editing or cancelling takes it off the list; the draft stays in Drafts.
function scheduleFile() { const f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append(SCHEDULE_FILE); return f; }
export async function readSchedule() {
  try { const l = await IOUtils.readJSON(scheduleFile().path); return Array.isArray(l) ? l : []; } catch (e) { return []; }
}
async function writeSchedule(list) {
  await IOUtils.writeJSON(scheduleFile().path, list, { tmpPath: scheduleFile().path + ".tmp" });
  Services.obs.notifyObservers(null, "eumail-schedule-changed");
}
export async function addSchedule(entry) {
  const list = (await readSchedule()).filter(e => e.id != entry.id);
  list.push(entry);
  list.sort((a, b) => a.at - b.at);
  await writeSchedule(list);
}
export async function cancelSchedule(id) {
  await writeSchedule((await readSchedule()).filter(e => e.id != id));
}

/** Sends every scheduled mail whose time has come; returns how many went. */
export async function sendDue(atStart = false) {
  if (Services.io.offline) return 0;
  const list = await readSchedule();
  const due = list.filter(e => e.at <= Date.now());
  if (!due.length) return 0;
  let sent = 0;
  for (const e of due) {
    const hdr = findDraft(e);
    if (!hdr) {
      // a server folder may not be read yet; given up after a day, and said
      try { lazy().MailUtils.getExistingFolder(e.folder)?.updateFolder(null); } catch (x) {}
      if (Date.now() - e.at > 86400000) {
        await cancelSchedule(e.id);
        note(`A scheduled mail (“${e.subject || "No subject"}”) was not found in Drafts and was not sent.`);
      }
      continue;
    }
    try {
      const c = await compositionFrom(hdr);
      if (c.missing.length) throw new Error("could not read its " + (c.missing.length == 1 ? "file " : "files ") + c.missing.join(", "));   // never sent without them
      const { MailServices } = lazy();
      c.identity = MailServices.accounts.allIdentities.find(i => i.key == (c.identityKey || e.identity)) || MailServices.accounts.defaultAccount?.defaultIdentity;
      c.plain = c.html == null;
      if (c.html == null) c.html = "";
      await deliver(c, Ci.nsIMsgCompDeliverMode.Now);
      await cancelSchedule(e.id);
      await dropMessage({ id: hdr.messageId, folder: hdr.folder.URI, key: hdr.messageKey }).catch(x => H.report("scheduled draft", x));
      sent++;
      if (atStart) note(`Sent “${e.subject || "No subject"}”: it was to go ${when(e.at)}, while eumail was closed.`);
    } catch (x) {
      H.report("scheduled send", x);
      e.tries = (e.tries || 0) + 1;
      if (e.tries >= 5) {
        await cancelSchedule(e.id);
        note(`A scheduled mail (“${e.subject || "No subject"}”) could not be sent (${reason(x)}). It is in Drafts.`);
      } else {
        await addSchedule(e);
      }
    }
  }
  return sent;
}

function note(text) {
  const main = Services.wm.getMostRecentWindow("mail:3pane");
  if (main && main.eumailCompose) say(main, text, 0);
  else startNotes.push(text);
}

function scheduleClock() {
  // at start: a little after the accounts are up, then every 30 s
  const first = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  first.initWithCallback(() => sendDue(true).catch(e => H.report("schedule", e)), 15000, Ci.nsITimer.TYPE_ONE_SHOT);
  scheduleTimer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  scheduleTimer.initWithCallback(() => sendDue(false).catch(e => H.report("schedule", e)), 30000, Ci.nsITimer.TYPE_REPEATING_SLACK);
  firstTimer = first; // kept alive until it fires
}
let firstTimer = null;

/** The gear's "Scheduled mails": each with Send now · Edit · Don't send. */
export async function scheduleMenu(win, popup) {
  const doc = win.document;
  const list = await readSchedule();
  popup.replaceChildren();
  if (!list.length) {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", "Nothing scheduled"); m.setAttribute("disabled", "true");
    popup.appendChild(m);
    return list;
  }
  for (const e of list) {
    const sub = doc.createXULElement("menu");
    sub.setAttribute("label", `${when(e.at)} · ${e.to || "?"} · ${e.subject || "No subject"}`);
    const p = doc.createXULElement("menupopup");
    const item = (label, fn) => {
      const m = doc.createXULElement("menuitem");
      m.setAttribute("label", label);
      m.addEventListener("command", () => Promise.resolve().then(fn).catch(x => H.report("schedule menu", x)));
      p.appendChild(m);
    };
    item("Send now", async () => { const l = await readSchedule(); const x = l.find(y => y.id == e.id); if (x) { x.at = 0; await addSchedule(x); await sendDue(false); } });
    item("Edit", () => { const h = findDraft(e); if (h) openPane(win, { kind: "draft", hdr: h }); });
    item("Don't send (keep in Drafts)", () => cancelSchedule(e.id));
    sub.appendChild(p);
    popup.appendChild(sub);
  }
  return list;
}

// ── links and the command line ──────────────────────────────────────────────────────────────
/** mailto:a@b?subject=…&cc=…&body=… → the pane's starting fields. */
export function parseMailto(href) {
  const u = new URL(href);
  const q = name => u.searchParams.getAll(name).concat(u.searchParams.getAll(name.toUpperCase())).join(", ");
  const to = [decodeURIComponent(u.pathname || ""), q("to")].filter(Boolean).join(", ");
  return { kind: "mailto", to, cc: q("cc"), bcc: q("bcc"), subject: u.searchParams.get("subject") || "", body: u.searchParams.get("body") || "" };
}

/** Thunderbird's -compose "to=a@b,subject='x',body='y'" → the pane's starting fields. */
export function parseComposeArg(arg) {
  const out = { kind: "mailto" };
  const re = /(\w+)=('([^']*)'|"([^"]*)"|([^,]*))/g;
  let m;
  while ((m = re.exec(arg || ""))) {
    const v = m[3] ?? m[4] ?? m[5] ?? "";
    const k = m[1].toLowerCase();
    if (["to", "cc", "bcc", "subject", "body"].includes(k)) out[k] = v;
  }
  return out;
}

async function mainWindow() {
  let win = Services.wm.getMostRecentWindow("mail:3pane");
  if (!win) {
    const arg = Cc["@mozilla.org/supports-string;1"].createInstance(Ci.nsISupportsString);
    win = Services.ww.openWindow(null, MESSENGER, "_blank", "chrome,dialog=no,all", arg);
  }
  for (let i = 0; i < 240 && !win.eumailCompose; i++) await new Promise(r => Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer).initWithCallback(r, 250, Ci.nsITimer.TYPE_ONE_SHOT));
  return win.eumailCompose ? win : null;
}

function openFromOutside(what) {
  mainWindow().then(win => {
    if (!win) return;
    openPane(win, what);
    win.focus();
  }).catch(e => H.report("compose from outside", e));
}

/** eumail mailto:…, eumail -compose "to=…" (eu://eumail/compose links): the pane, not a window. */
function commandLine() {
  const CID = Components.ID("{3b0d6a52-8a2e-4c55-9d0e-5e1f0a7b6c21}");
  const CONTRACT = "@eumeter.com/eumail/compose-command-line;1";
  const handler = {
    QueryInterface: ChromeUtils.generateQI(["nsICommandLineHandler"]),
    helpInfo: "",
    handle(cmdLine) {
      if (!enabled()) return;
      try {
        if (cmdLine.findFlag("compose", false) != -1) {
          let param = "";
          try { param = cmdLine.handleFlagWithParam("compose", false) || ""; } catch (e) { cmdLine.handleFlag("compose", false); }
          if (param.startsWith("mailto:")) openFromOutside(parseMailto(param));
          else openFromOutside(parseComposeArg(param));
          cmdLine.preventDefault = true;
          return;
        }
        for (let i = 0; i < cmdLine.length; i++) {
          const a = cmdLine.getArgument(i);
          if (!a.toLowerCase().startsWith("mailto:")) continue;
          let href = a, j = i + 1;
          while (j < cmdLine.length && !cmdLine.getArgument(j).startsWith("-")) href += " " + cmdLine.getArgument(j++);
          cmdLine.removeArguments(i, j - 1);
          openFromOutside(parseMailto(href));
          cmdLine.preventDefault = true;
          return;
        }
      } catch (e) { H.report("compose command line", e); }
    },
  };
  const factory = { QueryInterface: ChromeUtils.generateQI(["nsIFactory"]), createInstance(iid) { return handler.QueryInterface(iid); } };
  const reg = Components.manager.QueryInterface(Ci.nsIComponentRegistrar);
  if (!reg.isCIDRegistered(CID)) reg.registerFactory(CID, "eumail compose command line", CONTRACT, factory);
  Services.catMan.addCategoryEntry("command-line-handler", "a-eumail-compose", CONTRACT, false, true);
}

/** A mailto: link clicked in a mail. */
function mailtoLinks() {
  const { MailLinkParent } = ChromeUtils.importESModule("resource:///actors/MailLinkParent.sys.mjs");
  const theirs = MailLinkParent.prototype._handleMailToLink;
  if (!theirs || theirs.eumail) return;
  const ours = function (msg) {
    try {
      const main = Services.wm.getMostRecentWindow("mail:3pane");
      if (enabled() && main && main.eumailCompose && msg && msg.data && msg.data.href && !msg.data.shiftPressed) {
        openPane(main, parseMailto(msg.data.href));
        return undefined;
      }
    } catch (e) { H.report("mailto link", e); }
    return theirs.call(this, msg);
  };
  ours.eumail = true;
  MailLinkParent.prototype._handleMailToLink = ours;
}

// ── quitting with a mail being written: saved first ─────────────────────────────────────────
let quitting = false;
function quitGuard(subject) {
  const dirty = [...panes].filter(p => p.dirty && p.hasContent());
  if (!dirty.length || quitting) return;
  try { if (subject.QueryInterface(Ci.nsISupportsPRBool).data) return; subject.data = true; } catch (e) { return; }
  quitting = true;
  Promise.allSettled(dirty.map(p => p.save())).then(() => Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit));
}

/** For the tests. */
export function _panes() { return [...panes]; }
