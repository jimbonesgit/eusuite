/* eumail's settings page (Jim, 2026-12-20: the gear had grown into a settings page in a menu). Every choice of eumail's
 * own is a line here, in groups, with a search; the gear keeps the few reached for often, and those are here too.
 *
 * The settings are the eumail.* ones the modules read (and, for how new mail arrives and the other addresses, the
 * accounts' own, as Thunderbird keeps them): nothing is stored by this page. It follows a change made anywhere else at
 * once, and what is changed here holds at once. The page is eumail's own file at a chrome:// address, opened by the gear;
 * no web page or mail can reach it.
 *
 * A new setting: a line in GROUPS below, in the group it belongs to. */
const { classes: Cc, interfaces: Ci } = Components;
const UI = ChromeUtils.importESModule("resource://eumail-ui/EumailUi.sys.mjs");
const Addresses = ChromeUtils.importESModule("resource://eumail-ui/EumailAddresses.sys.mjs");
const Threads = ChromeUtils.importESModule("resource://eumail-ui/EumailThreads.sys.mjs");
const Translate = ChromeUtils.importESModule("resource://eumail-ui/EumailTranslate.sys.mjs");
const Unified = ChromeUtils.importESModule("resource://eumail-ui/EumailUnified.sys.mjs");
const Home = ChromeUtils.importESModule("resource://eumail-ui/EumailHome.sys.mjs");
const Names = ChromeUtils.importESModule("resource://eumail-ui/EumailNames.sys.mjs");
const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");

const prefs = Services.prefs;
const main = () => window.browsingContext.topChromeWindow;
const bool = (name, fallback = true) => { try { return prefs.getBoolPref(name, fallback); } catch (e) { return fallback; } };

// ── the kinds of line ─────────────────────────────────────────────────────
/** A switch on a yes/no setting. [of] another one it needs, [but] its own way to turn it. */
const flip = (label, pref, note, more = {}) => ({ kind: "switch", label, note, get: () => bool(pref, more.fallback ?? true), set: v => prefs.setBoolPref(pref, v), ...more });
/** One of several, each a line of its own under the words that ask. */
const pick = (label, options, get, set) => ({ kind: "radio", label, options, get, set });
/** One of several in a short list. */
const list = (label, note, options, get, set) => ({ kind: "select", label, note, options, get, set });
/** An act: a button. */
const act = (label, note, button, run) => ({ kind: "act", label, note, button, run });

const UNDO = "eumail.send.undo_seconds";
const undoNow = () => { try { return Math.max(0, prefs.getIntPref(UNDO, 10)); } catch (e) { return 10; } };

const GROUPS = [
  ["Look", () => [
    pick("Colours", UI.THEMES.map(([label, id]) => [label, id]), UI.currentTheme, id => UI.setTheme(id).catch(e => console.error("eumail settings: theme", e))),
    flip("Tones follow the day and seasons", "eu.tones", "The grounds shift a little with the hour and the time of year."),
    flip("The family's tabs", "eumail.familyTabs", "Off: the plain, flat tab strip."),
    flip("Accounts take colours that are not amber", Home.P.colours, "An account whose colour you never chose gets one of eight. A colour chosen in Thunderbird's account settings stays."),
    flip("Two-line mail list", "eumail.layout.gmail", "Off: Thunderbird's three lines a mail."),
    flip("Tiles where no mail is open", "eumail.grid", "The empty mail area can hold tiles: unread mail, people, a folder, a search. Arrange tiles is in the gear."),
  ]],
  ["Reading", () => [
    { kind: "switch", label: "One inbox for every account", note: "With two or more accounts: every inbox's mails in one list by date, at the head of the folders. Each account's own folders stay below.", get: Unified.on, set: Unified.set },
    flip("Each inbox once in the folder list", Home.P.once, "One list: the one Inbox, then each account, opening to its own folders. Off: Thunderbird's two sections, Unified Folders above All Folders.", { needs: Unified.on }),
    flip("Drafts, sent, spam and bin of every account together", Home.P.more, "Under the one Inbox. Also in the folder list's ⋯ menu.", { fallback: false, needs: () => Unified.on() && bool(Home.P.once) }),
    flip("Unread figures leave out spam, bin, drafts and sent", Home.P.news, "A folded account counts its inbox and your own folders. A folder only named Spam or Junk is treated as spam. Off: Thunderbird's sums."),
    flip("Conversation view", "eumail.conversation", "A conversation is one page that scrolls, your own answers in it.", { set: v => UI.setConversation(v) }),
    flip("Quoted text starts closed", "eumail.quotes.fold", "The earlier mail quoted at a mail's end waits behind “Show quoted text”. Off: every mail is shown whole."),
    flip("Show empty folders", "eumail.folders.show_empty", "Off: folders with no mail in them are left out of the list.", { fallback: false }),
    flip("eumeter on a mail's menu", "eumail.family.menu", "Right click a mail: copy its link, remind me of it, put it on eumeter's home."),
    flip("“Open with” on attachments", "eumail.attachments.open_with", "Lists the programs this computer has for the kind of file."),
    flip("Attachments open by what the file is", "eumail.attachments.kind_by_file", "Not by what the sender's label says."),
  ]],
  ["Writing and sending", () => [
    flip("Write in the main window", "eumail.compose.pane", "Off: a window of its own for each mail."),
    flip("Replies and forwards there too", "eumail.compose.pane_replies", "", { needs: () => bool("eumail.compose.pane") }),
    list("Undo send", "A mail waits this long after Send, and can be taken back.",
      () => [...new Set([0, 5, 10, 20, 30, undoNow()])].sort((a, b) => a - b).map(n => [n ? `${n} seconds` : "Off", String(n)]), () => String(undoNow()), v => prefs.setIntPref(UNDO, Number(v))),
    flip("Send later", "eumail.compose.send_later", "Beside Send. The mails waiting are in the gear, Scheduled mails."),
    flip("Pasted text drops the page's colours and typefaces", "eumail.compose.cleanPaste", "Bold, links and lists stay."),
    flip("Attach with eufiles", "eumail.attach.eufiles", "When eufiles stands in for GNOME Files. Off: the system's file chooser."),
    flip("Sent mail is always read", "eumail.sent.read", "What is in a Sent folder never shows as unread."),
  ]],
  ["Search", () => [
    flip("People, suggestions, best results", "eumail.search", "Off: Thunderbird's own search."),
    flip("Searches and opened mails in the same tab", "eumail.inPlace", "A middle click or Ctrl+click still opens a new tab."),
  ]],
  ["Conversations in the list", () => [
    pick("In the mail list", [["One entry per conversation, everyone in it named", "conversation"], ["Conversations opened out, a row per mail", "open"], ["Each mail separately, no conversations", "separate"]], Threads.mode, Threads.setMode),
  ]],
  ["Other languages", () => [
    pick("Mails in another language", [["Translate them, on this computer", "auto"], ["Offer to translate", "ask"], ["Leave them as they are", "off"]], Translate.mode, Translate.setMode),
  ]],
  ["New mail and accounts", () => [
    flip("Your name on mail is the one your sent mail carries", "eumail.names.fromSent", "Off: the name typed when the account was set up, whatever your earlier mails said. Each address's line below says which name people see."),
    flip("Read a new account's sent mail list for it", "eumail.names.readSent", "Right after an account is added, the list of its sent mail is read (no mail's text), so no mail leaves under the typed name first. Off: when Thunderbird reads it by itself.", { under: true, needs: () => bool("eumail.names.fromSent") }),
    ...UI.checked().flatMap(accountLines),
    act("Account settings", "Servers, addresses, signatures, folders: Thunderbird's page for every account.", "Open", () => UI.accountSettings(main())),
  ]],
  ["From Gmail", () => [
    act("Coming from Gmail", "What is the same, what is different, and what stays in Gmail on the web.", "Read", () => UI.comingFromGmail(main())),
    flip("Gmail's keys", "eumail.keys.gmail", "j k e # r a f c s / and the rest. Off: Thunderbird's own."),
    flip("Gmail labels under a mail", "eumail.labels.show", ""),
    flip("Edit Gmail labels from a mail", "eumail.labels.edit", ""),
  ]],
  ["Thunderbird's own parts", () => [
    flip("Thunderbird's calendar, tasks, chat and address book", "eumail.mailOnly", "Off, they are out of sight; nothing in them is deleted.", { get: () => !bool("eumail.mailOnly"), set: v => prefs.setBoolPref("eumail.mailOnly", !v) }),
    { kind: "switch", label: "Side bar: contacts, calendar, tasks, chat", note: "With the line above on.", needs: () => !bool("eumail.mailOnly"),
      get: () => { const b = main().gSpacesToolbar; return !!b && !b.isHidden; }, set: v => { const b = main().gSpacesToolbar; if (b && b.isHidden == v) b.toggleToolbar(!v); } },
    act("Thunderbird's settings", "Everything Thunderbird itself lets you change.", "Open", () => UI.thunderbirdSettings(main())),
  ]],
];

/** One account: how its new mail arrives, and its other addresses. */
function accountLines(s) {
  const server = s.server, out = [];
  out.push(list(s.name, "New mail arrives " + s.says + ".", () => [["Only when I ask", "0"], ...UI.minutesFor(server).map(n => [n == 1 ? "Check every minute" : `Check every ${n} minutes`, String(n)])],
    () => (server.doBiff ? String(server.biffMinutes) : "0"),
    v => { if (v == "0") server.doBiff = false; else { server.biffMinutes = Number(v); server.doBiff = true; } }));
  if (server.type == "imap") {
    const imap = server.QueryInterface(Ci.nsIImapIncomingServer);
    out.push({ kind: "switch", under: true, label: "At once, pushed by the server", note: "For the folder that is open.", get: () => imap.useIdle, set: v => { imap.useIdle = v; } });
  }
  const account = MailServices.accounts.findAccountForServer(server);
  for (const id of account ? account.identities : []) if (id.email) out.push({ kind: "name", under: true, label: "People see you as", note: id.email, says: () => Names.says(id) });
  out.push({ ...act("Your other addresses (send as)", "Those your sent mail shows, with the signatures on them.", "Look", (line, button) => addresses(line, button, s)), under: true, id: "addresses-" + server.key });
  out.push({ ...act("All of this account's server settings", "", "Open", () => UI.serverSettings(main(), server)), under: true });
  return out.map(l => ({ ...l, words: s.name }));
}

// ── drawing ───────────────────────────────────────────────────────────────
const $ = id => document.getElementById(id);
function el(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) if (k == "class") e.className = v; else if (k in e) e[k] = v; else e.setAttribute(k, v);
  e.append(...kids.filter(k => k != null));
  return e;
}
const words = (label, note) => el("div", { class: "words" }, el("div", { textContent: label }), note ? el("div", { class: "note", textContent: note }) : null);
const report = e => console.error("eumail settings", e);
const doing = fn => { try { fn(); } catch (e) { report(e); } };

let lines = [];        // { el, text, read } of every line now drawn
let groupNo = 0;
function put(card, line, group, text) { card.append(line.el); lines.push({ ...line, group, text: text.toLowerCase() }); }

function draw(card, l, group) {
  const text = [group, l.words || "", l.label, l.note || ""].join(" ");
  if (l.kind == "switch") {
    const box = el("input", { type: "checkbox", class: "switch", role: "switch" });
    const row = el("label", { class: "row" + (l.under ? " under" : "") }, words(l.label, l.note), box);
    box.addEventListener("change", () => { doing(() => l.set(box.checked)); soon(); });
    put(card, { el: row, read: () => { box.checked = l.get(); const off = !!l.needs && !l.needs(); box.disabled = off; row.classList.toggle("off", off); } }, group, text);
  } else if (l.kind == "select") {
    const box = el("select", { "aria-label": l.label });
    const row = el("div", { class: "row" + (l.under ? " under" : "") }, words(l.label, l.note), box);
    box.addEventListener("change", () => { doing(() => l.set(box.value)); soon(); });
    const read = () => {
      const want = l.options(), now = l.get();
      if ([...box.options].map(o => o.value).join() != want.map(o => o[1]).join()) box.replaceChildren(...want.map(([t, v]) => el("option", { value: v, textContent: t })));
      box.value = now;
    };
    put(card, { el: row, read }, group, text + " " + l.options().map(o => o[0]).join(" "));
  } else if (l.kind == "radio") {
    const name = "choice" + groupNo++, all = text + " " + l.options.map(o => o[0]).join(" ");
    put(card, { el: el("div", { class: "kind", textContent: l.label }), read() {} }, group, all);
    for (const [label, value] of l.options) {
      const box = el("input", { type: "radio", name, value });
      box.addEventListener("change", () => { if (box.checked) doing(() => l.set(value)); soon(); });
      put(card, { el: el("label", { class: "row" }, words(label), box), read: () => { box.checked = l.get() == value; } }, group, all);
    }
  } else if (l.kind == "name") {
    // the name receivers see for one address: what is so is read each time, the button only when there is a choice
    const label = el("div"), note = el("div", { class: "note" }), b = el("button", { type: "button" });
    const row = el("div", { class: "row under name" }, el("div", { class: "words" }, label, note), b);
    let run = null;
    b.addEventListener("click", () => { doing(() => run && run()); soon(); });
    put(card, { el: row, read: () => { const s = l.says(); label.textContent = s.label; note.textContent = s.note; b.hidden = !s.button; b.textContent = s.button || ""; b.ariaLabel = s.button ? `${s.button}: ${s.label}` : ""; run = s.run; } }, group, text);
  } else {
    const b = el("button", { type: "button", textContent: l.button, ariaLabel: `${l.button}: ${l.label}` });
    const row = el("div", { class: "row" + (l.under ? " under" : "") }, words(l.label, l.note), b);
    if (l.id) row.id = l.id;
    b.addEventListener("click", () => doing(() => l.run(row, b)));
    put(card, { el: row, read() {} }, group, text);
  }
}

let shape = "";        // the accounts as drawn: only a change of these draws the page afresh
const shapeNow = () => JSON.stringify(UI.checked().map(s => [s.server.key, s.name, s.says, (MailServices.accounts.findAccountForServer(s.server)?.identities || []).map(i => i.key + i.email)]));
function build() {
  const at = document.scrollingElement.scrollTop, had = document.activeElement?.closest?.(".row"), place = had ? lines.findIndex(l => l.el == had) : -1;
  shape = shapeNow(); lines = []; groupNo = 0;
  const sections = [];
  for (const [title, make] of GROUPS) {
    const card = el("div", { class: "card" });
    try { for (const l of make()) draw(card, l, title); } catch (e) { report(e); }
    sections.push(el("section", {}, el("h2", { textContent: title }), card));
  }
  $("groups").replaceChildren(...sections);
  read(); find();
  document.scrollingElement.scrollTop = at;
  if (place >= 0) lines[place]?.el.querySelector("input, select, button")?.focus({ preventScroll: true });
}
function read() { for (const l of lines) doing(l.read); }

// ── following what changes elsewhere ──────────────────────────────────────
let timer = 0;
function soon() { if (!timer) timer = setTimeout(() => { timer = 0; if (shapeNow() != shape) build(); else read(); }, 60); }
const watched = ["eumail.", "eu.tones", "extensions.activeThemeID", "mail.server.", "mail.accountmanager.", "mail.account.", "mail.identity."];
const observer = { observe: soon };
for (const p of watched) prefs.addObserver(p, observer);
const bar = main().document.getElementById("spacesToolbar");
const barSeen = bar && new MutationObserver(soon);
barSeen?.observe(bar, { attributes: true, attributeFilter: ["hidden"] });
window.addEventListener("unload", () => { for (const p of watched) prefs.removeObserver(p, observer); barSeen?.disconnect(); }, { once: true });

// ── the search ────────────────────────────────────────────────────────────
function find() {
  const asked = $("find").value.trim().toLowerCase().split(/\s+/).filter(Boolean);
  let any = false;
  for (const l of lines) l.el.hidden = !asked.every(w => l.text.includes(w));
  for (const s of $("groups").children) { s.hidden = ![...s.querySelectorAll(".row, .kind")].some(r => !r.hidden); any ||= !s.hidden; }
  $("none").hidden = any;
  $("none").textContent = any ? "" : `No setting says “${$("find").value.trim()}”. Thunderbird's own settings have a search too.`;
}
$("find").addEventListener("input", find);
window.addEventListener("keydown", e => {
  if (e.key == "Escape" && $("find").value) { $("find").value = ""; find(); e.preventDefault(); }
  else if (e.key == "f" && (e.ctrlKey || e.metaKey)) { $("find").focus(); $("find").select(); e.preventDefault(); }
});

// ── the other addresses ───────────────────────────────────────────────────
/** What the account's sent mail shows, put under the line once asked for: addresses to add, signatures to take. */
async function addresses(row, button, s) {
  for (const old of document.querySelectorAll(`[data-of="${row.id}"]`)) old.remove();
  lines = lines.filter(l => l.el.isConnected);
  button.disabled = true;
  const account = MailServices.accounts.findAccountForServer(s.server);
  let after = row;
  const add = (label, note, act, run, cls) => {
    const b = act ? el("button", { type: "button", textContent: act, ariaLabel: `${act}: ${label}` }) : null;
    const r = el("div", { class: "row under " + (cls || "") }, words(label, note), b);
    r.dataset.of = row.id;
    b?.addEventListener("click", async () => { b.disabled = true; try { await run(); } catch (e) { report(e); } b.disabled = false; });
    after.after(r); after = r;
    lines.push({ el: r, read() {}, group: "", text: [s.name, "your other addresses send as signature", label, note || ""].join(" ").toLowerCase() });
  };
  const again = async said => { await addresses(row, button, s); if (said) { const n = el("div", { class: "row under note", role: "status", textContent: said }); n.dataset.of = row.id; row.after(n); } };
  try {
    const list = (await Addresses.found(account)).slice(0, 12);
    const offers = await Addresses.signatureOffers(account);
    if (!row.isConnected) return;
    const take = async some => {
      const ids = await Addresses.take(account, some);
      await again(ids.length ? `Added: ${some.map(w => w.email).join(", ")}${some.some(w => w.signature) ? ", with the signature found in your sent mail" : ""}. Choose it under From when you write.` : "");
    };
    for (const e of list) add(Addresses.words(e), "", "Add", () => take([e]), "address");
    if (list.length > 1) add(`All ${list.length} of them`, "", "Add", () => take(list), "all");
    for (const o of offers) add(o.label, o.sig.preview, o.act, async () => { Addresses.takeSignature(o.id, o.sig); await again(`Signature taken for ${o.id.email}. Change it in Account settings.`); }, "signature");
    if (!list.length && !offers.length) add("Nothing in your sent mail that is not set up already.", "");
    add("Another address", "Written by hand, in Thunderbird's page for the account.", "Open", () => UI.addressSettings(main(), s.server));
  } catch (e) { report(e); } finally { button.disabled = false; find(); }
}

build();
// what each account's sent mail says of its names, looked at once the page is open (changes nothing; the lines follow)
(async () => { for (const s of UI.checked()) { try { await Names.look(MailServices.accounts.findAccountForServer(s.server), true); } catch (e) { report(e); } } soon(); })();
