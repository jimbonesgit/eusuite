/* CONVERSATIONS IN THE MAIL LIST (Jim, 2026-12-01: "settings should enable whether threads appear in inbox
 * separately, combined … the default should be like gmail style one entry per thread with all its emails in, but
 * [the sender] then in the entries list should say all members not just latest, maybe latest first").
 *
 * Thunderbird's own model, nothing faked: a folder's view is threaded or not (its view flags, kThreadedDisplay), and a
 * threaded view shows each thread folded to one row or opened out (kExpandAll). The choice in eumail's settings, `eumail.threads`:
 *
 *   "conversation"  one entry per conversation: threaded, folded (the default, new and existing profiles)
 *   "open"          conversations opened out: threaded, every mail of a thread its own row under the first
 *   "separate"      each mail on its own row, newest first, no threads
 *
 * Each folder takes the choice the first time eumail shows it after the choice was made (folder property
 * `eumail.threadsMode`); what the person then picks for that folder in Thunderbird's own View › Threads stays.
 *
 * WHO IS IN IT: a folded conversation's row names everyone in it, latest first ("Ann, Bob, me (4)"), where Thunderbird
 * names one sender. The mails are the thread's in that folder (nsIMsgThread) and the person's own replies to it from
 * the Sent folders (a Gmail inbox holds none of them); the count is all of them.
 *
 * ITS DATE is its newest mail's in that folder (2026-12-20). Thunderbird sorts a thread by its newest mail
 * (mailnews.sort_threads_by_root is false) but writes the oldest one's date on the row, so the list read as out of order.
 *
 * Only the row's text changes; the
 * row, its selection, sort and everything else are Thunderbird's.
 */

const PREF = "eumail.threads";
const MODES = ["conversation", "open", "separate"];

let H = null;   // { report }

export function setup(helpers) {
  H = helpers;
  Services.prefs.getDefaultBranch("").setCharPref(PREF, "conversation");
  Services.prefs.addObserver(PREF, () => { sent = null; for (const a of about3Panes()) try { apply(a, true); } catch (e) { H.report("threads", e); } });
}

export function mode() {
  const m = Services.prefs.getCharPref(PREF, "conversation");
  return MODES.includes(m) ? m : "conversation";
}
export function setMode(m) { if (MODES.includes(m)) Services.prefs.setCharPref(PREF, m); }

function about3Panes() {
  const out = [];
  for (const w of Services.wm.getEnumerator("mail:3pane")) {
    for (const t of w.document.getElementById("tabmail")?.tabInfo || []) {
      const a = t.chromeBrowser?.contentWindow;
      if (a?.gViewWrapper) out.push(a);
    }
  }
  return out;
}

/** The folder shown in [about] takes the choice, once per folder per choice ([now]: the choice was just changed).
 *  Done with Thunderbird's own commands (View › Sort by › Threaded / Unthreaded, View › Threads › Expand / Collapse
 *  All), which keep it with the folder as the person's own choice there would be. */
function apply(about, now = false) {
  const f = about.gFolder, w = about.gViewWrapper;
  // (the one inbox, a folder over several accounts' folders, shows its mails at once and may stay "loading" until
  // every account has answered, an account that is offline never: its view is there, so it is not waited for)
  if (!f || !w?.dbView || w.displayedFolder != f || (w.isFolderLoading?.() && !w.isMultiFolder)) return;
  const m = mode();
  if (!now && f.getStringProperty("eumail.threadsMode") == m) return;
  f.setStringProperty("eumail.threadsMode", m);
  const sc = about.sortController, cc = about.commandController;
  if (m == "separate") { if (!w.showUnthreaded) sc.sortUnthreaded(); return; }
  if (!w.showThreaded) sc.sortThreaded();
  cc.doCommand(m == "open" ? "cmd_expandAllThreads" : "cmd_collapseAllThreads");
}

// ── who is in a conversation ────────────────────────────────────────────────────────────────────────
let me = null;      // the person's own addresses, lower case
let sent = null;    // id (a mail's own or one it refers to) → [ { date, author } ] of the person's sent mails

function myAddresses() {
  if (me) return me;
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  me = new Set();
  for (const i of MailServices.accounts.allIdentities) if (i.email) me.add(i.email.toLowerCase());
  return me;
}

function sentIndex() {
  if (sent) return sent;
  sent = new Map();
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  // the Sent folders: those Thunderbird marks so, and each address's own "place a copy in" folder (a POP account's Sent
  // carries no mark until it is first written to)
  const folders = new Set(MailServices.accounts.allFolders.filter(f => f.getFlag(Ci.nsMsgFolderFlags.SentMail)));
  for (const i of MailServices.accounts.allIdentities) {
    try { const f = i.fccFolderURI && MailServices.folderLookup.getFolderForURL(i.fccFolderURI); if (f) folders.add(f); } catch (e) {}
  }
  for (const f of folders) {
    let db = null;
    // (a Sent folder whose summary is out of date is read again by Thunderbird, once; the index is made again after)
    try { db = f.msgDatabase; } catch (e) { if (!reparsed.has(f.URI)) { reparsed.add(f.URI); try { f.updateFolder(null); } catch (er) {} } continue; }
    if (!db) continue;
    try {
      for (const h of db.enumerateMessages()) {
        const one = { date: h.date, author: h.mime2DecodedAuthor, id: h.messageId };
        const ids = [h.messageId];
        for (let i = 0; i < h.numReferences; i++) ids.push(h.getStringReference(i));
        for (const id of ids) { if (!id) continue; const l = sent.get(id); if (l) l.push(one); else sent.set(id, [one]); }
      }
    } catch (e) { H.report("sent index", e); }
  }
  return sent;
}

function sentish(f) {
  if (!f) return false;
  if (f.getFlag(Ci.nsMsgFolderFlags.SentMail)) return true;
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  return MailServices.accounts.allIdentities.some(i => i.fccFolderURI == f.URI);
}

const reparsed = new Set();
let listening = false;
function listen() {
  if (listening) return;
  listening = true;
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  // a mail added to or gone from a Sent folder: the index is made again when next asked
  MailServices.mfn.addListener({
    msgAdded(h) { if (sentish(h.folder)) sent = null; },
    msgsDeleted(l) { if (sentish(l?.[0]?.folder)) sent = null; },
  }, MailServices.mfn.msgAdded | MailServices.mfn.msgsDeleted);
  MailServices.mailSession.AddFolderListener({
    QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
    onFolderEvent(f, ev) {
      if (ev != "FolderLoaded" || !sentish(f)) return;
      sent = null;
      for (const a of about3Panes()) try { a.threadTree?.invalidate(); } catch (e) {}
    },
    onFolderAdded() {}, onMessageAdded() {}, onFolderRemoved() {}, onMessageRemoved() {}, onFolderPropertyChanged() {}, onFolderIntPropertyChanged() {}, onFolderBoolPropertyChanged() {}, onFolderUnicharPropertyChanged() {}, onFolderPropertyFlagChanged() {},
  }, Ci.nsIFolderListener.event);
}

/** A name as a list of people shows it: the first word of the name, else the address before the @. */
function short(author) {
  const s = String(author || "").trim();
  const m = /^\s*"?([^"<]*?)"?\s*<([^>]+)>\s*$/.exec(s);
  const name = (m ? m[1] : (s.includes("@") ? "" : s)).trim();
  const addr = (m ? m[2] : s).trim().toLowerCase();
  if (myAddresses().has(addr)) return { key: "me", text: "me" };
  return { key: addr || name, text: name ? name.split(/\s+/)[0].replace(/,$/, "") : addr.split("@")[0] };
}

/** A sender in full, as a hover shows it: "Ann Smith <ann@example.org>", or the address alone. */
export function full(author) {
  const s = String(author || "").trim();
  const m = /^\s*"?([^"<]*?)"?\s*<([^>]+)>\s*$/.exec(s);
  if (!m) return s;
  const name = m[1].trim(), addr = m[2].trim();
  return name && name.toLowerCase() != addr.toLowerCase() ? `${name} <${addr}>` : addr;
}

/** "Ann, Bob, me (4)": everyone in the conversation of [hdr]'s thread in its folder, latest first, and how many mails. */
export function participants(thread) {
  const all = [];
  const ids = new Set();
  for (let i = 0; i < thread.numChildren; i++) {
    const h = thread.getChildHdrAt(i);
    if (!h) continue;
    all.push({ date: h.date, author: h.mime2DecodedAuthor, id: h.messageId });
    ids.add(h.messageId);
  }
  const idx = sentIndex(), mine = new Map();
  for (const id of ids) for (const s of idx.get(id) || []) if (!ids.has(s.id)) mine.set(s.id, s);
  all.push(...mine.values());
  all.sort((a, b) => b.date - a.date);
  const seen = new Set(), names = [], whole = [];
  for (const m of all) { const p = short(m.author); if (seen.has(p.key)) continue; seen.add(p.key); names.push(p.text); whole.push(full(m.author)); }
  const shown = names.length > 4 ? names.slice(0, 3).concat("…") : names;
  // the hover says who they are in full, a line each, name and address (Jim, 2026-12-14: "hard to see the actual
  // emails only see the names shorthanded")
  return { text: shown.join(", ") + (all.length > 1 ? ` (${all.length})` : ""), title: whole.join("\n"), count: all.length };
}

// Thunderbird's own ways to write a date in the list (mail.ui.display.dateformat.*, the person's to set), followed here
// because it writes one only for a mail that has a row. 0 the time alone · 1 long · 2 short · 3 year and month · 4 weekday
const WAYS = { 1: { dateStyle: "long" }, 2: { dateStyle: "short" }, 3: { year: "numeric", month: "2-digit" }, 4: { weekday: "short" } };
export function dateSaid(us, now = new Date()) {
  const d = new Date(us / 1000), midnight = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const days = Math.ceil((midnight - d) / 86400000);      // 0: today (or later), 1: yesterday
  const which = d.toDateString() == now.toDateString() ? "today" : d < now && days < 7 ? "thisweek" : "default";
  const way = WAYS[Services.prefs.getIntPref("mail.ui.display.dateformat." + which, which == "today" ? 0 : 2)];
  const write = o => new Services.intl.DateTimeFormat(undefined, o).format(d);
  if (!way) return write({ timeStyle: "short" });
  if (way.dateStyle) return write({ ...way, timeStyle: "short" });
  return write(way) + " " + write({ timeStyle: "short" });
}

/** A folded conversation's row carries the date of its newest mail here. */
function date(row) {
  const v = row.view, i = row._index;
  if (!v || i == null || i < 0) return;
  let thread = null, root = null;
  try { if (!v.isContainer(i) || v.isContainerOpen(i)) return; thread = v.getThreadContainingIndex(i); root = v.getMsgHdrAt(i); } catch (e) { return; }
  let newest = 0;
  for (let n = 0; n < (thread?.numChildren || 0); n++) { const h = thread.getChildHdrAt(n); if (h && h.date > newest) newest = h.date; }
  if (!newest || newest == root.date) return;
  const cell = row.dateLine || row.querySelector(".datecol-column");
  if (cell) cell.textContent = dateSaid(newest);
}

/** A row of the list that is a folded conversation: its sender text names everyone in it. */
function dress(row) {
  date(row);
  if (mode() != "conversation") return;
  const v = row.view, i = row._index;
  if (!v || i == null || i < 0) return;
  // a folded conversation, or a mail alone in this folder (its conversation may be the person's own replies in Sent)
  let entry = false;
  try { entry = v.isContainer(i) ? !v.isContainerOpen(i) : v.getLevel(i) == 0; } catch (e) { return; }
  if (!entry) return;
  let thread = null;
  try { thread = v.getThreadContainingIndex(i); } catch (e) { return; }
  if (!thread) return;
  const p = participants(thread);
  const cell = row.senderLine || row.querySelector(".correspondentcol-column, .sendercol-column");
  if (!cell) return;
  if (p.count < 2) {
    // a mail alone: the row's own text stays, its hover says the name and the address
    try { const h = v.getMsgHdrAt(i); if (h && h.mime2DecodedAuthor) cell.title = full(h.mime2DecodedAuthor); } catch (e) {}
    return;
  }
  cell.textContent = p.text;
  cell.title = p.title;
}

/** Each about:3pane: the folder's choice when a folder is shown, and the rows dressed. */
export function attach(about) {
  if (about.eumailThreads) return;
  about.eumailThreads = true;
  listen();
  for (const tag of ["thread-card", "thread-row"]) {
    const C = about.customElements.get(tag);
    if (!C || C.prototype.__eumailThreads) continue;
    const fill = C.prototype.fillRow;
    C.prototype.fillRow = function () { fill.call(this); try { dress(this); } catch (e) { H.report("conversation row", e); } };
    C.prototype.__eumailThreads = true;
  }
  // (a folder over several accounts, the one inbox, is loaded only when every inbox under it is: a minute is waited)
  const check = (tries = 0, of = about.gFolder) => {
    const w = about.gViewWrapper;
    if (!about.gFolder || about.gFolder != of) return;
    if (!w?.dbView || w.displayedFolder != about.gFolder || (w.isFolderLoading?.() && !w.isMultiFolder)) { if (tries < 90) about.setTimeout(() => check(tries + 1, of), tries < 30 ? 100 : 1000); return; }
    try { apply(about); } catch (e) { H.report("threads", e); }
  };
  about.addEventListener("folderURIChanged", () => about.setTimeout(() => check(), 0));
  check();
}
