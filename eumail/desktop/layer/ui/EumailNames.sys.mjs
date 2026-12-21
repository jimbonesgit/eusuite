/* THE NAME RECEIVERS SEE (Jim, 2026-12-21: "for name the receivers see from sent email should just trust what gmail
 * had it not force its own, it asked name and im scared its using that in a weird way, dont want people im in contact
 * with to see changes suddenly"). docs/EUMAIL.md §21.
 *
 * Thunderbird asks "Your full name" when an account is added and writes it into From on every mail (the identity's
 * fullName). Whatever is typed there is what people see from then on, whatever name the address went by before.
 *
 * Here: the name an address's mails ALREADY went out under is read from the person's own Sent, as kept on this computer
 * (the folders' lists; nothing is fetched for this), from the newest mail Thunderbird did not write (a mail written by
 * this program or another Thunderbird carries the typed name, so it says nothing; EumailAddresses `byThunderbird`). When
 * that name and the typed one differ, the name from the sent mail is used: ONCE per address, and SAID: a line at the
 * foot of the main window with one click to keep the typed name, a line on eumail's settings page, a line under the
 * name in Thunderbird's account settings. After that once, nothing is changed again by itself: the choice made (either
 * way, here or by hand in Thunderbird's settings) stays. Sent not read yet (a new account): it is said so, and looked at
 * again whenever a Sent folder is read or gains a mail. So that no mail leaves under the typed name meanwhile, an account
 * just added has the LIST of its Sent read at once (Jim, 2026-12-21: yes): Thunderbird's own reading of a folder, as when
 * it is clicked: the mails' headers, no mail's text or files (`readSent`, pref `eumail.names.readSent`).
 *
 * Kept with the identity, as Thunderbird keeps its own (mail.identity.<key>.…): eumail_name_sent (the name found),
 * eumail_name_typed (what was typed, when another was put in its place), eumail_name_choice ("sent" | "typed": decided),
 * eumail_name_read (the Sent folders held mails when last looked at). Nothing of this is in any mail.
 */
import { scan } from "resource://eumail-ui/EumailAddresses.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, { MailServices: "resource:///modules/MailServices.sys.mjs" });

const PREF = "eumail.names.fromSent";    // false: the typed name stands, nothing is looked for
const READ = "eumail.names.readSent";    // false: a new account's Sent is not read for this; it waits until Thunderbird reads it
let H = null;                            // { report, strip, openSettings }

const on = () => Services.prefs.getBoolPref(PREF, true);
const uni = (id, k) => { try { return id.getUnicharAttribute(k) || ""; } catch (e) { return ""; } };
const chr = (id, k) => { try { return id.getCharAttribute(k) || ""; } catch (e) { return ""; } };
const mailAccount = a => { const s = a && a.incomingServer; return !!s && s.type != "none" && s.type != "im" && s.type != "rss"; };
const accountOf = id => lazy.MailServices.accounts.accounts.find(a => a.identities.includes(id)) || null;
const gmail = account => { try { return account.incomingServer.type == "imap" && account.incomingServer.QueryInterface(Ci.nsIImapIncomingServer).isGMailServer; } catch (e) { return false; } };
const same = (a, b) => String(a || "").trim() == String(b || "").trim();

/** What is so for [id] now: { email, now, sent, typed, choice, read, gmail }. */
export function state(id) {
  const account = accountOf(id);
  return { email: id.email || "", now: (id.fullName || "").trim(), sent: uni(id, "eumail_name_sent").trim(), typed: uni(id, "eumail_name_typed").trim(),
    choice: chr(id, "eumail_name_choice"), read: chr(id, "eumail_name_read") == "1", gmail: !!account && gmail(account) };
}

/**
 * The words for [id], the same on the settings page, under the name in Thunderbird's account settings and at the foot
 * of the window: { label, note, button, run }. button is null when there is nothing to choose.
 */
export function says(id) {
  const s = state(id);
  const who = s.now ? `${s.now} <${s.email}>` : s.email;
  const from = s.gmail ? "your mails from Gmail" : "your sent mail";
  const label = `People see you as: ${who}`;
  if (s.sent && same(s.sent, s.now)) {
    if (s.typed && !same(s.typed, s.sent)) return { label, note: `As ${from} did. At setup you typed “${s.typed}”.`, button: "Use the typed name", run: () => keepTyped(id) };
    return { label, note: `As ${from} did.`, button: null, run: null };
  }
  if (s.sent) return { label, note: `${from[0].toUpperCase() + from.slice(1)} said “${s.sent}”.`, button: `Use “${s.sent}”`, run: () => useSent(id) };
  if (!on()) return { label, note: "The name typed in the account's settings.", button: null, run: null };
  if (!s.read) return { label, note: "The name typed at setup, for now. No sent mail of this address is on this computer yet; once there is, the name it carries is used, and said here.", button: null, run: null };
  return { label, note: "The name typed at setup. No mail in your sent mail says another.", button: null, run: null };
}

/** The typed name back, and kept: nothing changes it again. */
export function keepTyped(id) {
  const typed = uni(id, "eumail_name_typed");
  if (typed) id.fullName = typed;
  id.setCharAttribute("eumail_name_choice", "typed");
  Services.prefs.savePrefFile(null);
}

/** The name the sent mail carries, the one in its place remembered. */
export function useSent(id) {
  const sent = uni(id, "eumail_name_sent");
  if (!sent) return;
  if (!same(id.fullName, sent)) id.setUnicharAttribute("eumail_name_typed", id.fullName || "");
  id.fullName = sent;
  id.setCharAttribute("eumail_name_choice", "sent");
  Services.prefs.savePrefFile(null);
}

/**
 * Looks at [account]'s Sent as kept here and, for each of its addresses not decided yet, takes the name its mails
 * went out under when that differs from the typed one. Returns the identities whose name was changed just now.
 * [quiet]: only notes what was found (the settings page asking), changes nothing.
 */
export async function look(account, quiet = false) {
  if (!mailAccount(account)) return [];
  const by = await scan(account, true), changed = [];
  for (const id of account.identities) {
    if (!id.email) continue;
    const e = by.get(id.email.trim().toLowerCase());
    const read = by.total > 0 ? "1" : "";
    if (chr(id, "eumail_name_read") != read) id.setCharAttribute("eumail_name_read", read);
    if (!e || !e.own) continue;
    if (uni(id, "eumail_name_sent") != e.own) id.setUnicharAttribute("eumail_name_sent", e.own);
    if (quiet || !on() || chr(id, "eumail_name_choice")) continue;
    if (!same(id.fullName, e.own)) {
      id.setUnicharAttribute("eumail_name_typed", id.fullName || "");
      id.fullName = e.own;
      changed.push(id);
    }
    id.setCharAttribute("eumail_name_choice", "sent");
  }
  if (changed.length) Services.prefs.savePrefFile(null);
  return changed;
}

/** Said at the foot of the main window, until dismissed: what people now see, and one click to keep the typed name. */
function tell(id) {
  const main = Services.wm.getMostRecentWindow("mail:3pane");
  if (!main || !H || !H.strip) return;
  const s = says(id), typed = uni(id, "eumail_name_typed");
  H.strip(main, {
    text: () => `${s.label} (${s.note.split(".")[0].replace(/^As /, "as ")}).`, seconds: 0,
    buttons: [...(typed ? [[`Keep “${typed}”`, () => keepTyped(id)]] : []), ["Settings", () => H.openSettings(main)]],
  })?.bar.classList.add("eumail-name-told");
}

/** Every account with an address not decided yet is looked at; those changed are said. */
export async function sweep() {
  if (!on()) return [];
  const out = [];
  for (const a of lazy.MailServices.accounts.accounts) {
    try {
      if (!mailAccount(a) || !a.identities.some(i => i.email && !chr(i, "eumail_name_choice"))) continue;
      for (const id of await look(a)) { out.push(id); try { tell(id); } catch (e) { H?.report("name told", e); } }
    } catch (e) { H?.report("names", e); }
  }
  return out;
}

/**
 * Asks Thunderbird to read the list of [account]'s Sent folders on its server (headers; what a click on the folder does),
 * where an address of it is not decided and no sent mail of it is here yet. true when a Sent folder was there to ask.
 * What it brings is seen by the watch below (FolderLoaded), which then takes the name.
 */
export function readSent(account) {
  if (!on() || !Services.prefs.getBoolPref(READ, true) || !mailAccount(account)) return false;
  const server = account.incomingServer;
  if (server.type != "imap") return false;          // any other kind keeps its Sent on this computer already
  if (!account.identities.some(i => i.email && !chr(i, "eumail_name_choice") && chr(i, "eumail_name_read") != "1")) return false;
  let folders = [];
  try { folders = server.rootFolder.getFoldersWithFlags(Ci.nsMsgFolderFlags.SentMail); } catch (e) {}
  const main = Services.wm.getMostRecentWindow("mail:3pane");
  let asked = false;
  for (const f of folders) {
    try { if (f.server.type == "imap" && !f.getFlag(Ci.nsMsgFolderFlags.Virtual)) { f.updateFolder(main ? main.msgWindow : null); asked = true; } } catch (e) { H?.report("sent list", e); }
  }
  return asked;
}

// an account just added: its folders are listed some seconds after it, so it is asked a few times until a Sent is there
const waits = [1500, 8000, 30000, 90000];
const askedFor = new Set();   // accounts whose Sent was asked for in this run
let known = null;             // the accounts there were when last looked
/** The accounts changed (or [all]: every account is looked at, for the tests): those new since last time are asked. */
export function added(all = false) {
  const now = lazy.MailServices.accounts.accounts.filter(mailAccount);
  const fresh = now.filter(a => all || (known && !known.has(a.key)));
  known = new Set(now.map(a => a.key));
  for (const a of fresh) {
    if (all) askedFor.delete(a.key);
    let n = 0;
    const go = () => {
      if (askedFor.has(a.key)) return;
      let ok = false;
      try { ok = readSent(a); } catch (e) { H?.report("sent list", e); }
      if (ok) { askedFor.add(a.key); return; }
      if (n < waits.length) later(go, waits[n++]);
    };
    go();
  }
}
const timers = new Set();     // (a timer nobody holds may be dropped before it fires)
function later(fn, ms) {
  const t = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  timers.add(t);
  t.initWithCallback(() => { timers.delete(t); fn(); }, ms, Ci.nsITimer.TYPE_ONE_SHOT);
}

/** From the start of mail on: at once, then whenever a Sent folder was read or gained a mail (a new account's Sent
 *  arrives some minutes after the account), and when an account or address is added. */
export function watch(helpers) {
  H = helpers;
  Services.prefs.getDefaultBranch("").setBoolPref(PREF, true);
  Services.prefs.getDefaultBranch("").setBoolPref(READ, true);
  known = new Set(lazy.MailServices.accounts.accounts.filter(mailAccount).map(a => a.key));
  let timer = null;
  const soon = (ms = 2500) => {
    if (timer) return;
    timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    timer.initWithCallback(() => { timer = null; sweep().catch(e => H.report("names", e)); }, ms, Ci.nsITimer.TYPE_ONE_SHOT);
  };
  const sentish = f => { try { return !!f && f.getFlag(Ci.nsMsgFolderFlags.SentMail); } catch (e) { return false; } };
  const { MailServices } = lazy;
  MailServices.mfn.addListener({ msgAdded(h) { if (sentish(h.folder)) soon(); } }, MailServices.mfn.msgAdded);
  MailServices.mailSession.AddFolderListener({
    QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
    onFolderEvent(f, ev) { if (ev == "FolderLoaded" && sentish(f)) soon(); },
    onFolderAdded() {}, onMessageAdded() {}, onFolderRemoved() {}, onMessageRemoved() {}, onFolderPropertyChanged() {}, onFolderIntPropertyChanged() {}, onFolderBoolPropertyChanged() {}, onFolderUnicharPropertyChanged() {}, onFolderPropertyFlagChanged() {},
  }, Ci.nsIFolderListener.event);
  Services.prefs.addObserver("mail.accountmanager.accounts", () => { soon(5000); try { added(); } catch (e) { H.report("sent list", e); } });
  Services.prefs.addObserver(PREF, () => soon(200));
  soon(3000);
}

/** Under "Your Name" in Thunderbird's own account settings (am-main): the same words, the same one click. */
export function attachAccountPage(win) {
  const doc = win.document;
  const lay = () => {
    const input = doc.getElementById("identity.fullName"), id = win.gAccount && win.gAccount.defaultIdentity;
    if (!input) return;
    let note = doc.getElementById("eumail-name-note");
    if (!id || !mailAccount(win.gAccount)) { note?.remove(); return; }
    if (!note) {
      note = doc.createElementNS("http://www.w3.org/1999/xhtml", "div");
      note.id = "eumail-name-note";
      note.style.cssText = "user-select: text; -moz-user-select: text; margin: 4px 0 2px; opacity: .85; max-width: 46em;";
      input.after(note);
    }
    const s = says(id);
    note.replaceChildren();
    const text = doc.createElementNS("http://www.w3.org/1999/xhtml", "span");
    text.textContent = `${s.label}. ${s.note} `;
    note.append(text);
    if (s.button) {
      const b = doc.createElementNS("http://www.w3.org/1999/xhtml", "button");
      b.type = "button"; b.textContent = s.button; b.id = "eumail-name-act";
      b.addEventListener("click", () => { try { s.run(); input.value = id.fullName; } catch (e) { H?.report("name", e); } lay(); });
      note.append(b);
    }
  };
  // the page is filled by the account manager after it loads, and again for each account chosen
  const theirs = win.onInit;
  if (typeof theirs == "function" && !theirs.eumail) {
    win.onInit = function (...args) { const r = theirs.apply(this, args); try { lay(); } catch (e) { H?.report("name note", e); } return r; };
    win.onInit.eumail = true;
  }
  let tries = 0;
  const wait = () => { if (win.gAccount || ++tries > 40) { try { lay(); } catch (e) { H?.report("name note", e); } } else win.setTimeout(wait, 150); };
  wait();
  doc.getElementById("identity.fullName")?.addEventListener("change", () => win.setTimeout(lay, 0));
}
