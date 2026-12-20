/* eumail's own touches inside Thunderbird's windows (Jim, 2026-11-23). Loaded by eumail.cfg
 * from beside the engine (resource://eumail-ui/), the way eubrowser loads its menu module;
 * Thunderbird's own files are untouched. What it does, each under its name below:
 *
 *   brand      the name shown is eumail and the logo is the mark, wherever Thunderbird asks its
 *              own brand files (title bar, Settings, About, account setup, questions it asks)
 *   firstRun   once per profile: a window that is not the whole screen; the side bar of
 *              calendar / contacts / tasks / chat hidden (its button stays in the top bar)
 *   keepSize   the window's size and place are written down a moment after they change, not
 *              only at a clean quit
 *   gear       a gear at the top right: eumail's few choices, how often mail is checked,
 *              and "Open settings" last (the family's gear)
 *   closeMail  a ✕ over the open mail, and Esc: nothing shown, a plain area
 *   grid       that plain area is a grid of tiles the person arranges, plain until they do (EumailGrid.sys.mjs)
 *   conversation  a thread is one scrolling page (EumailConversation.sys.mjs, docs/EUMAIL.md §11)
 *   folders    folders with no mail in them are left out of the list (the gear shows them all)
 *   compose    a new mail opens at the bottom right corner of the main window
 *
 * …and, for people coming from Gmail (docs/research/THUNDERBIRD_VS_GMAIL.md, 2026-11-23):
 *
 *   dark       the dark look by default, once per profile; the gear: Dark · Light · As the device
 *   keys       Gmail's single keys (j k e # r a f c s / u …); Thunderbird's j (junk) and
 *              a (archive) no longer act under a Gmail hand
 *   undoSend   a mail waits a few seconds before it leaves: Undo brings the window back
 *   layout     two-line rows in the mail list (the gear goes back to Thunderbird's three)
 *   gmail      a Gmail account, once: no second copy of All Mail / Important downloaded or
 *              indexed, Gmail's spam filter trusted, a "Coming from Gmail" page
 *   search     Gmail's words in the search box (from: subject: is:unread has:attachment
 *              label: before: after: older_than: newer_than:) give a saved search "Search"
 *   snooze     a mail leaves the list until the time chosen, then comes back unread
 *   labels     a Gmail mail shows its labels under its header; "Labels…" adds and removes them
 *
 * …and the rest of the 2026-11-23 round (docs/EUMAIL.md §10.6, §10.14, §10.17):
 *
 *   compose    writing happens in the main window: EumailCompose.sys.mjs (panes at the bottom
 *              right, a tab for a long mail, Send later); Thunderbird's window only when asked
 *   family     on a mail's menu: copy its eu:// link, "Remind me in eumeter", "Put on eumeter's
 *              home" (eumeter's family socket, when eumeter runs)
 *   openWith   an attachment's menu: "Open with" lists the programs this computer has for its
 *              kind (eufiles / euview among them when they take it), the default first
 *
 * Every visible thing has a setting named eumail.* (about:config) to turn it off.
 */
import * as Compose from "resource://eumail-ui/EumailCompose.sys.mjs";
import * as Conversation from "resource://eumail-ui/EumailConversation.sys.mjs";
import * as Tabs from "resource://eumail-ui/EumailTabs.sys.mjs";
import * as Links from "resource://eumail-ui/EumailLinks.sys.mjs";
import * as Pdf from "resource://eumail-ui/EumailPdf.sys.mjs";
import * as Threads from "resource://eumail-ui/EumailThreads.sys.mjs";
import * as Search from "resource://eumail-ui/EumailSearch.sys.mjs";
import * as Panes from "resource://eumail-ui/EumailPanes.sys.mjs";
import * as Translate from "resource://eumail-ui/EumailTranslate.sys.mjs";
import * as Addresses from "resource://eumail-ui/EumailAddresses.sys.mjs";
import * as Grid from "resource://eumail-ui/EumailGrid.sys.mjs";

const MESSENGER = "chrome://messenger/content/messenger.xhtml";
const P = {
  mailOnly: "eumail.mailOnly",           // false: Thunderbird's calendar, tasks, chat and address book come back (eumail-chrome.css)
  brand: "eumail.brand",                 // false: Thunderbird's own name and logo
  showEmpty: "eumail.folders.show_empty",
  corner: "eumail.compose.corner",
  firstRunDone: "eumail.first_run_done",
  darkDone: "eumail.look.dark_done",     // the once-per-profile switch to the dark look happened
  keys: "eumail.keys.gmail",             // false: Thunderbird's own single keys
  undo: "eumail.send.undo_seconds",      // 0: a mail leaves at once
  layout: "eumail.layout.gmail",         // false: Thunderbird's own list rows
  intro: "eumail.gmail.intro_shown",
  labels: "eumail.labels.show",
  labelsEdit: "eumail.labels.edit",
  pane: "eumail.compose.pane",
  paneReplies: "eumail.compose.pane_replies",
  later: "eumail.compose.send_later",
  family: "eumail.family.menu",
  openWith: "eumail.attachments.open_with",
  trueKinds: "eumail.attachments.kind_by_file",
  cleanPaste: "eumail.compose.cleanPaste",
  sentRead: "eumail.sent.read",
  conversation: "eumail.conversation",   // false: Thunderbird's plain view of mails
  familyTabs: "eumail.familyTabs",      // false: the flat tab strip of before (eumail-chrome.css)
};
const DARK_THEME = "thunderbird-compact-dark@mozilla.org";
const LIGHT_THEME = "thunderbird-compact-light@mozilla.org";
const SYSTEM_THEME = "default-theme@mozilla.org";

function intPref(name, fallback) {
  try { return Services.prefs.getIntPref(name, fallback); } catch (e) { return fallback; }
}

let started = false;
let chromeHandle = null; // kept: the overrides live as long as this does

function pref(name, fallback) {
  try { return Services.prefs.getBoolPref(name, fallback); } catch (e) { return fallback; }
}

function report(what, e) { console.error("eumail ui: " + what, e); }

/** Called once by eumail.cfg, which has already mapped resource://eumail-ui/ to this folder. */
/**
 * A mail SENT says what Thunderbird's mails say (Jim 2026-12-07: "sent mail from eumail wont be identified
 * as weird by receivers in any way"). Thunderbird writes its User-Agent line from the brand's full name, which
 * the windows' brand above answers with "eumail": a program name no receiving server has seen. The windows keep
 * eumail; the mail carries Thunderbird's own words, which is also the truth of what wrote it. Only that line,
 * only when Thunderbird wrote the brand into it: the person's own settings (no such line, the long form) stand.
 * A release whose send code no longer reads as on 160 is left alone and said; tests/ui_test.py then fails.
 */
function sentAsThunderbird() {
  const { MimeMessage } = ChromeUtils.importESModule("resource:///modules/MimeMessage.sys.mjs");
  const theirs = MimeMessage?.prototype?._gatherMimeHeaders;
  if (typeof theirs != "function") { report("sent mail's program name", new Error("Thunderbird's send code has changed")); return; }
  if (theirs.eumail) return;
  const ours = function (...args) {
    const headers = theirs.apply(this, args);
    try {
      if (headers && typeof headers.get == "function" && headers.has("user-agent")
          && !/thunderbird/i.test(String(headers.get("user-agent")))
          && Services.prefs.getBoolPref("mailnews.headers.useMinimalUserAgent", true)) {
        headers.set("user-agent", "Mozilla Thunderbird");
      }
    } catch (e) { report("sent mail's program name", e); }
    return headers;
  };
  ours.eumail = true;
  MimeMessage.prototype._gatherMimeHeaders = ours;
}

export function init(dir) {
  if (started) return;
  started = true;
  try { Translate.init(); } catch (e) { report("translate", e); }
  try { Services.prefs.addObserver(P.mailOnly, () => mailOnlyAll()); } catch (e) { report("mail only", e); }
  if (pref(P.brand, true)) {
    try { brand(dir); } catch (e) { report("brand", e); }
    try { sentAsThunderbird(); } catch (e) { report("sent mail's program name", e); }
  }
  try { layout(); Services.prefs.addObserver(P.layout, { observe: layout }); } catch (e) { report("layout", e); }
  try { Compose.setup({ el, pref, intPref, report, strip }); } catch (e) { report("compose", e); }
  try { Conversation.setup({ el, pref, report, strip }); } catch (e) { report("conversation", e); }
  try { Threads.setup({ report }); } catch (e) { report("threads", e); }
  // search: people, suggestions, results in this tab; mails and searches in place, a tab only when asked (EumailSearch.sys.mjs)
  try { Search.setup({ el, pref, report }); } catch (e) { report("search", e); }
  // the folders, the mail list and the mail always fit the window or tab, whatever widths were kept (EumailPanes.sys.mjs)
  try { Panes.setup({ report }); } catch (e) { report("panes", e); }
  // the empty mail area: tiles the person arranges, plain until they do (EumailGrid.sys.mjs; docs/EUMAIL.md §10.4)
  try { Grid.setup({ el, pref, report, typing }); } catch (e) { report("grid", e); }
  // eumail as a tab of another family app (EumailTabs.sys.mjs; docs/SHARED_TABS.md §12)
  try { Tabs.init(); } catch (e) { report("tabs", e); }
  // links in a mail: a tab of the eubrowser window eumail is lent to, else the default browser (EumailLinks.sys.mjs)
  try { Links.init(); } catch (e) { report("links", e); }
  // a PDF attachment while lent to eubrowser: the browser's reader and its downloads (EumailPdf.sys.mjs)
  try { truthfulKinds(); } catch (e) { report("attachment kinds", e); }
  try { Pdf.init(); } catch (e) { report("pdf", e); }
  // the grounds follow the day and the seasons (scripts/mozilla/EuTones.sys.mjs, laid by install.sh); a mail's own page
  // has the ground around it, and no mail that leaves carries any of it
  try { ChromeUtils.importESModule("resource://eumail-ui/EuTones.sys.mjs").start("eumail", ["chrome:", "about:", "resource:", "moz-extension:", "mailbox:", "imap:", "ews:", "jsaccount:", "data:application/x-moz-", "mailbox-message:", Services.io.newFileURI(dir).spec /* the start page */]); } catch (e) { report("tones", e); }
  // the PDF reader's saved signatures, one set with eubrowser (scripts/mozilla/EuPdfSignatures.sys.mjs, laid by install.sh)
  try { ChromeUtils.importESModule("resource://eumail-ui/EuPdfSignatures.sys.mjs").init(); } catch (e) { report("pdf signatures", e); }
  const once = () => {
    Services.obs.removeObserver(once, "final-ui-startup");
    try { firstRun(); } catch (e) { report("first run", e); }
    try { fitScreens(); } catch (e) { report("screens", e); }
    darkOnce().catch(e => report("dark", e));
  };
  Services.obs.addObserver(once, "final-ui-startup");
  const mailReady = () => {
    Services.obs.removeObserver(mailReady, "mail-startup-done");
    try { watchGmail(); } catch (e) { report("gmail", e); }
    try { snoozeClock(); } catch (e) { report("snooze", e); }
  };
  Services.obs.addObserver(mailReady, "mail-startup-done");
  Services.obs.addObserver(doc => {
    try { onDocument(doc); } catch (e) { report("window setup", e); }
  }, "chrome-document-loaded");
  // before a main window reads its kept size and maximised (EumailTabs, ITS OWN WINDOW STATE IS ITS OWN)
  Services.obs.addObserver(doc => {
    try { if ((doc.documentURI || "").startsWith(MESSENGER)) Tabs.beforeLayout(doc); } catch (e) { report("window state", e); }
  }, "document-element-inserted");
}

// ── brand ────────────────────────────────────────────────────────────────────────────────
// Thunderbird takes its name and logo from a handful of brand files. Ours are put in front
// of them; nothing of Thunderbird's is rewritten. Texts that name Thunderbird outright (its
// licence, its help pages, its donation pages) are not brand files and stay as they are.
function brand(dir) {
  const has = name => { const f = dir.clone(); for (const p of name.split("/")) f.append(p); return f.exists(); };
  const over = [];
  for (const f of ["brand.dtd", "brand.properties"]) {
    if (has("brand/" + f)) over.push(["override", "chrome://branding/locale/" + f, "resource://eumail-ui/brand/" + f]);
  }
  // The pictures are drawn at install from the mark (install.sh); without them the name alone changes.
  for (const f of ["icon16.png", "icon32.png", "icon48.png", "icon64.png", "icon128.png", "icon256.png",
    "about-logo.png", "about-logo@2x.png", "about.png", "about-logo.svg", "logo-gradient.svg", "about-wordmark.svg"]) {
    if (has("brand/" + f)) over.push(["override", "chrome://branding/content/" + f, "resource://eumail-ui/brand/" + f]);
  }
  if (over.length) {
    chromeHandle = Cc["@mozilla.org/addons/addon-manager-startup;1"].getService(Ci.amIAddonManagerStartup)
      .registerChrome(Services.io.newFileURI(dir), over);
  }
  // The newer texts (Fluent): one more source holding only branding/brand.ftl, asked first.
  if (has("l10n/branding/brand.ftl")) {
    const locales = Array.from(new Set(["en-US", ...Services.locale.availableLocales, ...Services.locale.packagedLocales]));
    L10nRegistry.getInstance().registerSources([
      new L10nFileSource("eumail-brand", "app", locales, "resource://eumail-ui/l10n/"),
    ]);
  }
}

// ── firstRun ─────────────────────────────────────────────────────────────────────────────
// Thunderbird's own first window is the full height of the screen and 90% of its width (on a
// smaller screen: maximised), and it remembers that. Here, once per profile, the remembered
// size becomes an ordinary window; after that whatever the person makes it is what is kept
// (Thunderbird's own memory of size, place and maximised, untouched).
function firstRun() {
  if (pref(P.firstRunDone, false)) return;
  const xs = Services.xulStore;
  let w = 1180, h = 780, left = 0, top = 0;
  try {
    const x = {}, y = {}, sw = {}, sh = {};
    Cc["@mozilla.org/gfx/screenmanager;1"].getService(Ci.nsIScreenManager).primaryScreen.GetAvailRectDisplayPix(x, y, sw, sh);
    if (sw.value > 0 && sh.value > 0) {
      // under four fifths each way: a desktop that maximises nearly-full windows leaves it alone
      w = Math.min(w, Math.round(sw.value * 0.78)); h = Math.min(h, Math.round(sh.value * 0.78));
      left = x.value + Math.round((sw.value - w) / 2); top = y.value + Math.round((sh.value - h) / 2);
    }
  } catch (e) {}
  const set = (k, v) => xs.setValue(MESSENGER, "messengerWindow", k, String(v));
  set("width", w); set("height", h); set("screenX", left); set("screenY", top); set("sizemode", "normal");
  // The side bar (mail, contacts, calendar, tasks, chat): off unless the person already chose.
  if (!xs.hasValue(MESSENGER, "spacesToolbar", "hidden")) xs.setValue(MESSENGER, "spacesToolbar", "hidden", "true");
  Services.prefs.setBoolPref(P.firstRunDone, true);
}

// ── keepSize ─────────────────────────────────────────────────────────────────────────────
// Thunderbird notes the window's size and place as they change, but writes them to the
// profile only 30 seconds later or at a clean quit; a session ended by logging out, a crash
// or a kill loses them, and the window opens at the old (first, full) size again. Here the
// note is written about two seconds after the window stops changing, when it loses focus,
// and as it closes. Writing is Thunderbird's own (its timer's path, called sooner).
function keepSize(win) {
  const flush = () => {
    try { Services.xulStore.QueryInterface(Ci.nsIObserver).observe(null, "eumail-keep-size", null); } catch (e) {}
    try { if (!lent()) noteScreen(win); } catch (e) {}
  };
  let timer = 0;
  // shown as a tab of another app (EumailTabs.sys.mjs): that place and size are the other app's, not eumail's own
  const lent = () => win.document.documentElement.hasAttribute("eu-lent");
  const soon = () => { if (lent()) return; if (timer) win.clearTimeout(timer); timer = win.setTimeout(() => { timer = 0; flush(); }, 2000); };
  win.addEventListener("resize", soon);
  win.addEventListener("sizemodechange", soon);
  win.addEventListener("deactivate", soon);
  win.addEventListener("unload", flush, { once: true });
}

// ── fitScreens ───────────────────────────────────────────────────────────────────────────
// (Jim, 2026-12-01: a window kept on a screen that is no longer there, or the other way round, "lands fully on the
// current screen, scaled to correspond; same screen setup → exact same size/place".) Thunderbird keeps the main
// window's size and place (xulstore) but not which screen they were on; with that screen gone it opens the window
// at those numbers on the screen there is (cut to it at best). keepSize now also notes the screen the window stood
// on (`eumail.window.screen`, its usable area); at the next start, before the first window opens, a window kept
// for another screen than the one it will open on is scaled from that screen's area to this one's, place and size,
// and kept wholly on it. The same screen: nothing is touched. Maximised stays maximised.
const SCREEN = "eumail.window.screen";
function availOf(screen) {
  const x = {}, y = {}, w = {}, h = {};
  screen.GetAvailRectDisplayPix(x, y, w, h);
  return [x.value, y.value, w.value, h.value];
}
function noteScreen(win) {
  const sm = Cc["@mozilla.org/gfx/screenmanager;1"].getService(Ci.nsIScreenManager);
  const s = sm.screenForRect(win.screenX, win.screenY, win.outerWidth, win.outerHeight);
  if (!s) return;
  const a = availOf(s).join(",");
  if (Services.prefs.getCharPref(SCREEN, "") != a) Services.prefs.setCharPref(SCREEN, a);
}
export function fitScreens() {
  const was = Services.prefs.getCharPref(SCREEN, "").split(",").map(Number);
  if (was.length != 4 || !(was[2] > 0 && was[3] > 0)) return;
  const xs = Services.xulStore, get = k => Number(xs.getValue(MESSENGER, "messengerWindow", k));
  let [x, y, w, h] = ["screenX", "screenY", "width", "height"].map(get);
  if (!(w > 0 && h > 0) || !Number.isFinite(x) || !Number.isFinite(y)) return;
  const sm = Cc["@mozilla.org/gfx/screenmanager;1"].getService(Ci.nsIScreenManager);
  const s = sm.screenForRect(x, y, w, h) || sm.primaryScreen;
  if (!s) return;
  const now = availOf(s);
  if (now.join(",") == was.join(",")) return;   // the same screen: exactly as kept
  const fx = now[2] / was[2], fy = now[3] / was[3];
  w = Math.min(now[2], Math.round(w * fx)); h = Math.min(now[3], Math.round(h * fy));
  x = Math.round(now[0] + (x - was[0]) * fx); y = Math.round(now[1] + (y - was[1]) * fy);
  x = Math.max(now[0], Math.min(x, now[0] + now[2] - w)); y = Math.max(now[1], Math.min(y, now[1] + now[3] - h));
  const set = (k, v) => xs.setValue(MESSENGER, "messengerWindow", k, String(v));
  set("width", w); set("height", h); set("screenX", x); set("screenY", y);
  Services.prefs.setCharPref(SCREEN, now.join(","));
}

// ── every window ─────────────────────────────────────────────────────────────────────────
function onDocument(doc) {
  const url = doc.documentURI || "";
  const win = doc.defaultView;
  if (!win) return;
  const each = (what, fn) => { try { fn(); } catch (e) { report(what, e); } };
  if (url.startsWith(MESSENGER)) {
    each("born lent", () => Tabs.early(win));
    whenReady(win, () => { gear(win); keepSize(win); each("mail only", () => mailOnly(win)); each("tab strip", () => Tabs.attach(win)); each("keys", () => keys(win)); each("search", () => searchBox(win)); each("search box", () => Search.attachWindow(win)); each("compose", () => Compose.attach(win)); });
  } else if (url.startsWith("chrome://messenger/content/messageWindow.xhtml")) {
    whenReady(win, () => { each("keys", () => keys(win)); each("compose", () => Compose.attachMessageWindow(win)); });
  } else if (url.startsWith("chrome://messenger/content/about3Pane.xhtml") || url == "about:3pane") {
    whenReady(win, () => { each("panes", () => Panes.attach(win)); closeMail(win); each("grid", () => Grid.attach(win)); each("conversation", () => Conversation.attach(win)); folders(win); each("newest first", () => newestFirst(win)); each("threads", () => Threads.attach(win)); each("links", () => Links.attach(win)); each("snooze menu", () => snoozeMenu(win)); each("labels menu", () => labelsMenu(win)); each("family menu", () => familyMenu(win)); each("search", () => Search.attach3Pane(win)); });
  } else if (url.startsWith("chrome://messenger/content/aboutMessage.xhtml") || url == "about:message") {
    whenReady(win, () => { each("labels", () => labels(win)); each("translate", () => Translate.attach(win)); each("links", () => Links.attach(win)); each("snooze menu", () => snoozeMenu(win)); each("labels menu", () => labelsMenu(win)); each("family menu", () => familyMenu(win)); each("open with", () => openWithMenu(win)); });
  } else if (url.startsWith("chrome://messenger/content/messengercompose/messengercompose.xhtml")) {
    each("undo send", () => undoSend(win));
    win.addEventListener("load", () => { try { corner(win); } catch (e) { report("compose", e); } }, { once: true });
  } else if (url.startsWith("about:preferences") || url.startsWith("chrome://messenger/content/preferences/preferences.xhtml")) {
    whenReady(win, () => each("export for mobile", () => exportNote(win)));
  }
}

// ── EXPORT FOR MOBILE SAYS WHAT THE PHONE WILL ASK (Jim, 2026-12-20; docs/EUMAIL.md §17.4) ─────────────
// Thunderbird hides its own note exactly when every chosen account signs in on a web page (a Gmail account, usually),
// so such a code looked complete and the phone then had nothing to sign in with. Said here above Export, always. The
// page's link went to Thunderbird on Google Play; eumail comes from euinstaller. The pane is made when first opened.
function exportNote(win) {
  const doc = win.document;
  const lay = () => {
    const form = doc.getElementById("qrExportIntroForm");
    if (!form) return false;
    if (doc.getElementById("eumail-export-note")) return true;
    const note = doc.createElementNS("http://www.w3.org/1999/xhtml", "div");
    note.id = "eumail-export-note";
    note.className = "inset";
    note.style.userSelect = "text";
    for (const text of [
      "What the phone will ask for:",
      "An account that uses a password here: nothing, if you include the passwords.",
      "An account that signs in on a web page here, as Gmail usually does: its sign-in can't travel in the code. The phone asks for an app password, which you make at myaccount.google.com/apppasswords.",
      "Have a sign-in code for Google? Don't scan: type the address on the phone instead.",
      "Outlook.com and Hotmail can't sign in on the phone yet.",
    ]) {
      const p = doc.createElementNS("http://www.w3.org/1999/xhtml", "p");
      p.textContent = text;
      note.append(p);
    }
    form.insertBefore(note, form.querySelector(".qr-nav"));
    const store = doc.querySelector('#qrExportIntro [data-l10n-id="qr-export-get-app-google-play"]');
    if (store) { store.removeAttribute("data-l10n-id"); store.textContent = "Get eumail on the phone with euinstaller."; }
    return true;
  };
  if (lay()) return;
  const seen = new win.MutationObserver(() => { try { if (lay()) seen.disconnect(); } catch (e) { seen.disconnect(); report("export for mobile", e); } });
  seen.observe(doc.documentElement, { childList: true, subtree: true });
}

// ── NEWEST AT THE TOP IN EVERY FOLDER (Jim, 2026-11-30: "weird that spam seems to default newest bottom
// other mail newest top? newest top is intuitive and more consistent") ──────────────────────────────────
// Thunderbird's own default is newest first, but a folder keeps the order it had when first shown (a Gmail
// spam folder came over oldest first). Once per folder, the first time eumail shows it: an oldest-first
// order by date (or by arrival) is turned round to newest first, and the folder is marked; from then on
// whatever order the person picks there is theirs and stays.
function newestFirst(win) {
  const T = Ci.nsMsgViewSortType, O = Ci.nsMsgViewSortOrder;
  const check = (tries = 0) => {
    try {
      const f = win.gFolder, w = win.gViewWrapper;
      if (!f) return;
      // (the folder's own view, once it is loaded: right after a change the wrapper may still be the last folder's)
      if (!w?.dbView || w.displayedFolder != f || w.isFolderLoading?.()) { if (tries < 30) win.setTimeout(() => check(tries + 1), 100); return; }
      if (f.getStringProperty("eumail.newestFirst") == "1") return;
      f.setStringProperty("eumail.newestFirst", "1");
      const type = w.primarySortType, order = w.primarySortOrder;
      if (order == O.ascending && [T.byDate, T.byReceived, T.byId, T.byNone].includes(type)) w.sort("dateCol", O.descending);   // (sort() takes the column's id)
    } catch (e) { report("newest first", e); }
  };
  win.addEventListener("folderURIChanged", () => win.setTimeout(check, 0));
  check();
}

function whenReady(win, fn) {
  const go = () => { try { fn(); } catch (e) { report("setup", e); } };
  if (win.document.readyState == "complete") go();
  else win.addEventListener("load", go, { once: true });
}

function el(doc, tag, attrs, xul) {
  const e = xul ? doc.createXULElement(tag) : doc.createElementNS("http://www.w3.org/1999/xhtml", tag);
  for (const k in attrs || {}) e.setAttribute(k, attrs[k]);
  return e;
}

// ── gear ─────────────────────────────────────────────────────────────────────────────────
// Top right, where the family's apps keep theirs. Its menu is made afresh each time it opens,
// so what it says (how often mail is checked) is what is true then.
function gear(win) {
  const doc = win.document;
  const appmenu = doc.getElementById("button-appmenu");
  if (!appmenu || doc.getElementById("eumail-gear")) return;
  const b = el(doc, "button", { id: "eumail-gear", class: "button button-flat eumail-gear", title: "Settings", "aria-label": "Settings", type: "button" });
  const popup = el(doc, "menupopup", { id: "eumail-gear-menu" }, true);
  (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(popup);
  appmenu.before(b);
  b.addEventListener("click", () => { fillGear(win, popup); popup.openPopup(b, "after_end", 0, 0, false, false); });
}

function fillGear(win, popup) {
  const doc = win.document;
  popup.replaceChildren();
  const item = (label, fn, extra) => {
    const m = el(doc, "menuitem", Object.assign({ label }, extra || {}), true);
    m.addEventListener("command", () => { try { fn(m); } catch (e) { report("gear", e); } });
    popup.appendChild(m);
    return m;
  };
  const sep = () => popup.appendChild(el(doc, "menuseparator", {}, true));
  // The family's gear (docs/FAMILY_UI.md §6): quick choices first, "Open settings" last.
  const show = pref(P.showEmpty, false);
  item("Show empty folders", () => Services.prefs.setBoolPref(P.showEmpty, !show),
    show ? { type: "checkbox", checked: "true" } : { type: "checkbox" });
  const conv = pref(P.conversation, true);
  item("Conversation view", () => {
    Services.prefs.setBoolPref(P.conversation, !conv);
    const about = win.document.getElementById("tabmail")?.currentAbout3Pane;
    if (about) Conversation.reshow(about);
  }, conv ? { type: "checkbox", checked: "true" } : { type: "checkbox" });
  // eumail is for mail (Jim, 2026-12-18): Thunderbird's calendar, tasks, chat and address book are out of sight; this brings them back
  const only = pref(P.mailOnly, true);
  item("Thunderbird's calendar, tasks, chat and address book", () => Services.prefs.setBoolPref(P.mailOnly, only),
    only ? { type: "checkbox" } : { type: "checkbox", checked: "true" });
  const bar = win.gSpacesToolbar;
  if (bar && !only) {
    item("Side bar: contacts, calendar, tasks, chat", () => bar.toggleToolbar(!bar.isHidden),
      bar.isHidden ? { type: "checkbox" } : { type: "checkbox", checked: "true" });
  }
  // The look and the habits brought from Gmail: each a switch, on by default.
  const check = (label, on, fn) => item(label, fn, on ? { type: "checkbox", checked: "true" } : { type: "checkbox" });
  sep();
  // the family's three: Dark · Light · As the device (Thunderbird's dark, light and system themes)
  const theme = Services.prefs.getCharPref("extensions.activeThemeID", "");
  for (const [label, id] of [["Dark", DARK_THEME], ["Light", LIGHT_THEME], ["As the device", SYSTEM_THEME]]) {
    item(label, () => setTheme(id).catch(e => report("theme", e)),
      theme == id ? { type: "radio", name: "eumail-look", checked: "true" } : { type: "radio", name: "eumail-look" });
  }
  check("Tones follow the day and seasons", pref("eu.tones", true), () => Services.prefs.setBoolPref("eu.tones", !pref("eu.tones", true)));
  check("The family's tabs", pref(P.familyTabs, true), () => Services.prefs.setBoolPref(P.familyTabs, !pref(P.familyTabs, true)));
  check("Tiles where no mail is open (Arrange)", pref(Grid.P.on, true), () => Services.prefs.setBoolPref(Grid.P.on, !pref(Grid.P.on, true)));
  check("Two-line mail list", pref(P.layout, true), () => Services.prefs.setBoolPref(P.layout, !pref(P.layout, true)));
  check("Gmail's keys (j k e # r a f c s /)", pref(P.keys, true), () => Services.prefs.setBoolPref(P.keys, !pref(P.keys, true)));
  const undo = intPref(P.undo, 10);
  check(undo > 0 ? `Undo send (${undo} seconds)` : "Undo send", undo > 0, () => Services.prefs.setIntPref(P.undo, undo > 0 ? 0 : 10));
  check("Gmail labels under a mail", pref(P.labels, true), () => Services.prefs.setBoolPref(P.labels, !pref(P.labels, true)));
  item("Coming from Gmail", () => openPage(win, "gmail.html"));
  // shown as a tab of another family app (eubrowser's "Open eumail in a tab"): its own window again
  const host = Tabs.lentTo();
  if (host) item(`Back to its own window (now in ${host})`, () => Tabs.takeBack());
  // eumail into another family app's strip, as any family app's tab (docs/SHARED_TABS.md §14)
  for (const h of Tabs.hosts()) item(`Move to ${h}`, () => Tabs.moveTo(h).catch(e => report("move to", e)));
  // writing (§10.6): in the main window, Send later, the mails waiting to be sent
  sep();
  check("Write in the main window", pref(P.pane, true), () => Services.prefs.setBoolPref(P.pane, !pref(P.pane, true)));
  check("Replies and forwards there too", pref(P.paneReplies, true), () => Services.prefs.setBoolPref(P.paneReplies, !pref(P.paneReplies, true)));
  check("Send later (beside Send)", pref(P.later, true), () => Services.prefs.setBoolPref(P.later, !pref(P.later, true)));
  const scheduled = el(doc, "menu", { id: "eumail-gear-scheduled", label: "Scheduled mails" }, true);
  const schedPopup = el(doc, "menupopup", {}, true);
  scheduled.appendChild(schedPopup);
  schedPopup.addEventListener("popupshowing", ev => { if (ev.target == schedPopup) Compose.scheduleMenu(win, schedPopup).catch(e => report("scheduled", e)); });
  popup.appendChild(scheduled);
  Compose.readSchedule().then(l => { scheduled.setAttribute("label", l.length ? `Scheduled mails (${l.length})` : "Scheduled mails"); }).catch(() => {});
  check("Edit Gmail labels from a mail", pref(P.labelsEdit, true), () => Services.prefs.setBoolPref(P.labelsEdit, !pref(P.labelsEdit, true)));
  check("eumeter on a mail's menu (link, reminder, home)", pref(P.family, true), () => Services.prefs.setBoolPref(P.family, !pref(P.family, true)));
  check("\"Open with\" on attachments", pref(P.openWith, true), () => Services.prefs.setBoolPref(P.openWith, !pref(P.openWith, true)));
  check("Attachments open by what the file is, not the sender's label", pref(P.trueKinds, true), () => Services.prefs.setBoolPref(P.trueKinds, !pref(P.trueKinds, true)));
  check("Pasted text drops the page's colours and typefaces", pref(P.cleanPaste, true), () => Services.prefs.setBoolPref(P.cleanPaste, !pref(P.cleanPaste, true)));
  check("Sent mail is always read", pref(P.sentRead, true), () => Services.prefs.setBoolPref(P.sentRead, !pref(P.sentRead, true)));
  // A mail in another language (Jim 2026-12-07; EumailTranslate.sys.mjs): translated on this computer, offered, or left
  sep();
  popup.appendChild(el(doc, "menuitem", { label: "Mails in another language", disabled: "true" }, true));
  const trm = Translate.mode();
  for (const [label, m] of [["Translate them, on this computer", "auto"], ["Offer to translate", "ask"], ["Leave them as they are", "off"]])
    item(label, () => Translate.setMode(m), trm == m ? { type: "radio", name: "eumail-translate", checked: "true" } : { type: "radio", name: "eumail-translate" });
  sep();
  // search and opening (Jim 2026-12-02; EumailSearch.sys.mjs): eumail's suggestions and results, and everything in the
  // tab the person is in (a tab only when asked: middle click, Ctrl+click, Alt+Enter, "Open in New Tab")
  check("Search: people, suggestions, best results", pref(Search.P.on, true), () => Services.prefs.setBoolPref(Search.P.on, !pref(Search.P.on, true)));
  check("Searches and opened mails in the same tab", pref(Search.P.inPlace, true), () => Services.prefs.setBoolPref(Search.P.inPlace, !pref(Search.P.inPlace, true)));
  // Conversations in the mail list (Jim 2026-12-01; EumailThreads.sys.mjs): one entry each (Gmail's way, the default),
  // opened out, or every mail on its own row
  sep();
  popup.appendChild(el(doc, "menuitem", { label: "Conversations in the mail list", disabled: "true" }, true));
  const tm = Threads.mode();
  for (const [label, m] of [["One entry per conversation, everyone in it named", "conversation"], ["Conversations opened out, a row per mail", "open"], ["Each mail separately, no conversations", "separate"]])
    item(label, () => Threads.setMode(m), tm == m ? { type: "radio", name: "eumail-threads", checked: "true" } : { type: "radio", name: "eumail-threads" });
  // How new mail arrives: said per account in plain words, and changed right here (Jim 2026-12-01: "transparent
  // and editable, easy to find"). The same settings as the account's own server page, which stays one click away.
  const servers = checked();
  if (servers.length) {
    sep();
    const head = el(doc, "menuitem", { label: "How new mail arrives", disabled: "true" }, true);
    popup.appendChild(head);
    for (const s of servers) {
      const menu = el(doc, "menu", { label: s.name + ": " + s.says }, true);
      const sub = el(doc, "menupopup", {}, true);
      menu.appendChild(sub);
      arrivalChoices(doc, sub, s.server, () => win.MsgAccountManager("am-server.xhtml", s.server));
      popup.appendChild(menu);
    }
    sep();
    for (const s of servers) addressMenu(win, popup, s, servers.length > 1);
  }
  sep();
  item("Account settings", () => win.MsgAccountManager(null));
  item("Open settings", () => win.openTab("preferencesTab", {}));
}

/** One account's other addresses: those found in its sent mail, a click each, and Thunderbird's own page for any other. */
function addressMenu(win, popup, s, named) {
  const doc = win.document;
  const menu = el(doc, "menu", { label: "Your other addresses (send as)" + (named ? ": " + s.name : ""), class: "eumail-addresses" }, true);
  const sub = el(doc, "menupopup", {}, true);
  const other = el(doc, "menuitem", { label: "Another address…" }, true);
  other.addEventListener("command", () => { try { win.MsgAccountManager("am-main.xhtml", s.server); } catch (e) { report("addresses", e); } });
  sub.appendChild(other);
  menu.appendChild(sub);
  popup.appendChild(menu);
  let asked = false;
  sub.addEventListener("popupshowing", ev => {
    if (ev.target != sub || asked) return;
    asked = true;
    const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
    const account = MailServices.accounts.findAccountForServer(s.server);
    Addresses.offer(doc, sub, other, account, (ids, who) => {
      if (ids.length) win.eumailCompose?.say?.(`Added: ${who.map(w => w.email).join(", ")}${who.some(w => w.signature) ? ", with the signature found in your sent mail" : ""}. Choose it under From when you write.`);
    }).catch(e => report("addresses", e));
    // the addresses already set up: a signature found in their sent mail is offered, never put on unasked
    Addresses.offerSignatures(doc, sub, other, account, id => {
      win.eumailCompose?.say?.(`Signature taken for ${id.email}. Change it in Account settings.`);
    }).catch(e => report("signatures", e));
  });
}

/** One account's choices: push (IMAP only), the timed check (off or every N minutes), and its full server page. */
function arrivalChoices(doc, sub, server, more) {
  const add = (label, on, fn, extra) => {
    const m = el(doc, "menuitem", Object.assign({ label }, extra || {}, on ? { checked: "true" } : {}), true);
    m.addEventListener("command", () => { try { fn(); } catch (e) { report("arrival", e); } });
    sub.appendChild(m);
  };
  let imap = null;
  if (server.type == "imap") try { imap = server.QueryInterface(Ci.nsIImapIncomingServer); } catch (e) {}
  if (imap) {
    add("At once, pushed by the server (open folder)", imap.useIdle, () => { imap.useIdle = !imap.useIdle; }, { type: "checkbox" });
    sub.appendChild(el(doc, "menuseparator", {}, true));
  }
  const name = "eumail-biff-" + server.key;
  add("Only when I ask (Get Messages)", !server.doBiff, () => { server.doBiff = false; }, { type: "radio", name });
  const mins = [1, 5, 10, 15, 30, 60];
  if (server.doBiff && !mins.includes(server.biffMinutes)) mins.push(server.biffMinutes), mins.sort((a, b) => a - b);
  for (const n of mins) {
    add("Check every " + n + (n == 1 ? " minute" : " minutes"), server.doBiff && server.biffMinutes == n,
      () => { server.biffMinutes = n; server.doBiff = true; }, { type: "radio", name });
  }
  sub.appendChild(el(doc, "menuseparator", {}, true));
  add("All of this account's server settings…", false, more);
}

/** Each mail account with, in plain words, how its new mail arrives. */
export function checked() {
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  const out = [];
  for (const a of MailServices.accounts.accounts) {
    const s = a.incomingServer;
    if (!s || s.type == "none" || s.type == "im" || s.type == "rss") continue;
    let push = false;
    if (s.type == "imap") {
      try { push = s.QueryInterface(Ci.nsIImapIncomingServer).useIdle; } catch (e) {}
    }
    const every = s.doBiff ? "every " + s.biffMinutes + (s.biffMinutes == 1 ? " minute" : " minutes") : "";
    let says;
    if (push && every) says = "at once in the folder that is open (push), the rest " + every;
    else if (push) says = "at once in the folder that is open (push); no timed check";
    else if (every) says = every;
    else says = "only when you ask (Get Messages)";
    out.push({ server: s, name: s.prettyName, says });
  }
  return out;
}

// ── closeMail ────────────────────────────────────────────────────────────────────────────
function closeMail(win) {
  const doc = win.document;
  const pane = doc.getElementById("messagePane");
  if (!pane || doc.getElementById("eumailCloseBar")) return;
  const bar = el(doc, "div", { id: "eumailCloseBar" });
  const x = el(doc, "button", { id: "eumailCloseMail", class: "button button-flat", type: "button", title: "Close this mail (Esc)", "aria-label": "Close this mail" });
  x.textContent = "✕";
  bar.appendChild(x);
  pane.prepend(bar);
  const shown = () => ["messageBrowser", "multiMessageBrowser"].some(id => { const b = doc.getElementById(id); return b && !b.hidden; })
    || !!doc.querySelector("conversation-view:not([hidden]), #eumailConversation:not([hidden])");
  const close = () => {
    if (win.threadTree) win.threadTree.selectedIndex = -1;
    win.messagePane?.clearAll({ alwaysClearWebBrowser: true });
  };
  win.eumailCloseMail = close; // for the tests and for the keys
  x.addEventListener("click", close);
  win.addEventListener("keydown", e => {
    if (e.key != "Escape" || e.defaultPrevented || e.ctrlKey || e.altKey || e.metaKey || e.shiftKey) return;
    if (typing(e.target)) return; // one answer to "is the person typing" (the search box at the top was missed here)
    if (!shown()) return;
    close();
    e.preventDefault();
  });
}

// ── folders ──────────────────────────────────────────────────────────────────────────────
// A folder is left out when it holds no mail at all (itself and everything under it) and is
// not one of the places mail always has (Inbox, Sent, Drafts, Templates, Bin, Junk, Archives,
// Outbox, a saved search), nor a favourite, nor the folder being shown. A folder whose count
// is not known yet is shown. The gear's "Show empty folders" shows everything.
function folders(win) {
  const doc = win.document;
  const tree = doc.getElementById("folderTree");
  if (!tree || tree.eumailWatched) return;
  tree.eumailWatched = true;
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  const F = Ci.nsMsgFolderFlags;
  const KEEP = F.Inbox | F.SentMail | F.Drafts | F.Templates | F.Trash | F.Junk | F.Archive | F.Queue | F.Virtual | F.Favorite;
  const empty = uri => {
    const f = MailServices.folderLookup.getFolderForURL(uri);
    if (!f || f.isServer || (f.flags & KEEP)) return false;
    if (win.gFolder && win.gFolder.URI == uri) return false;
    return f.getTotalMessages(true) === 0;
  };
  let timer = 0;
  const sweep = () => {
    timer = 0;
    const all = pref(P.showEmpty, false);
    for (const row of tree.querySelectorAll("li[is='folder-tree-row']")) {
      let hide = false;
      if (!all && row.uri) { try { hide = empty(row.uri); } catch (e) {} }
      if (row.classList.contains("eumail-empty") != hide) row.classList.toggle("eumail-empty", hide);
    }
  };
  const soon = () => { if (!timer) timer = win.setTimeout(sweep, 250); };
  win.eumailSweepFolders = sweep; // for the tests
  new win.MutationObserver(soon).observe(tree, { childList: true, subtree: true });
  // counts change as mail comes and goes
  const listener = {
    QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
    onFolderIntPropertyChanged(folder, prop) { if (prop == "TotalMessages") soon(); },
    onFolderAdded: soon, onFolderRemoved: soon, onMessageAdded() {}, onMessageRemoved() {},
    onFolderPropertyChanged() {}, onFolderBoolPropertyChanged() {}, onFolderPropertyFlagChanged() {},
    onFolderEvent() {}, onFolderUnicharPropertyChanged() {},
  };
  MailServices.mailSession.AddFolderListener(listener, Ci.nsIFolderListener.intPropertyChanged | Ci.nsIFolderListener.added | Ci.nsIFolderListener.removed);
  const prefWatch = { observe: soon };
  Services.prefs.addObserver(P.showEmpty, prefWatch);
  win.addEventListener("unload", () => {
    MailServices.mailSession.RemoveFolderListener(listener);
    Services.prefs.removeObserver(P.showEmpty, prefWatch);
  }, { once: true });
  soon();
}

// ── compose ──────────────────────────────────────────────────────────────────────────────
// Thunderbird writes a mail in a window of its own. Until writing can sit inside the main
// window (docs/EUMAIL.md §10.6), that window is put at the bottom right corner of the main
// one, at the size the person last gave it. Where the desktop does not let a program place
// its own windows (Wayland), nothing moves and nothing breaks.
function corner(win) {
  if (!pref(P.corner, true)) return;
  const main = Services.wm.getMostRecentWindow("mail:3pane");
  if (!main || main.windowState == main.STATE_MINIMIZED) return;
  const w = Math.min(win.outerWidth || 640, Math.max(480, main.outerWidth - 80));
  const h = Math.min(win.outerHeight || 560, Math.max(360, main.outerHeight - 120));
  win.resizeTo(w, h);
  win.moveTo(main.screenX + main.outerWidth - w - 16, main.screenY + main.outerHeight - h - 16);
}

// ── dark ─────────────────────────────────────────────────────────────────────────────────
// The family's look is dark (Jim, 2026-11-23: "always dark… light only as a choice").
// eumail.cfg makes Thunderbird's own dark theme the default for a new profile; here, once per
// profile, a profile still on Thunderbird's "follow the system" theme is moved to dark too. A
// theme the person picked (light, or one of their own) is left alone. The gear offers the
// family's three: Dark · Light · As the device. Mails keep their own colours. (eubrowser does
// the same for Firefox's dark theme, eubrowser/desktop/layer/eubrowser.cfg.)
async function darkOnce() {
  if (pref(P.darkDone, false)) return;
  Services.prefs.setBoolPref(P.darkDone, true);
  const now = Services.prefs.getCharPref("extensions.activeThemeID", SYSTEM_THEME);
  if (now == SYSTEM_THEME || now == DARK_THEME) await setTheme(DARK_THEME);
}

/** Dark · Light · As the device: Thunderbird's own dark, light and system themes. */
export async function setTheme(id) {
  const { AddonManager } = ChromeUtils.importESModule("resource://gre/modules/AddonManager.sys.mjs");
  let theme = await AddonManager.getAddonByID(id);
  if (!theme) {
    // Thunderbird lays its built-in themes a little after start; ask for them now
    const { BuiltInThemes } = ChromeUtils.importESModule("resource:///modules/BuiltInThemes.sys.mjs");
    await BuiltInThemes.ensureBuiltInThemes();
    theme = await AddonManager.getAddonByID(id);
  }
  if (theme && !theme.isActive) await theme.enable();
}

// ── layout ───────────────────────────────────────────────────────────────────────────────
// Thunderbird's first window is already Gmail's "reading pane on the right": the list of
// cards, threads, newest first. What differs is the row: Thunderbird gives each mail three
// lines, Gmail one or two. Two lines here; the gear's "Two-line mail list" goes back to three.
// Set as the DEFAULT, so a number the person picks in Thunderbird's own menu still wins.
function layout() {
  Services.prefs.getDefaultBranch("").setIntPref("mail.threadpane.cardsview.rowcount", pref(P.layout, true) ? 2 : 3);
}

// ── keys ─────────────────────────────────────────────────────────────────────────────────
// Thunderbird's single keys mean other things than Gmail's, some of them harmful under a
// Gmail hand: j marks junk, a archives, r marks a whole thread read, c asks to mark by date.
// Here Gmail's keys win in the mail windows (never while typing). The gear turns them off.
const GMAIL_KEYS = {
  j: "cmd_nextMsg", k: "cmd_previousMsg",            // older / newer mail
  e: "cmd_archive", "#": "cmd_delete", "!": "cmd_markAsJunk",
  r: "cmd_reply", a: "cmd_replyall", f: "cmd_forward", c: "cmd_newMessage",
  s: "cmd_markAsFlagged", m: "cmd_killThread", z: "cmd_undo",
  o: "cmd_openMessage", I: "cmd_markAsRead", U: "cmd_markAsUnread",
  "/": "search", u: "close",
};
export function gmailKeyFor(key, shift) {
  if (!Object.hasOwn(GMAIL_KEYS, key)) return null;
  if (/^[a-z]$/.test(key) && shift) return null;   // Shift+letter stays Thunderbird's
  return GMAIL_KEYS[key];
}

function typing(t) {
  for (let n = t; n; n = n.parentNode || n.host) {
    if (n.nodeType != 1) continue;
    const tag = n.localName;
    if (tag == "input" || tag == "textarea" || tag == "select" || tag == "search-bar" || tag == "global-search-bar" || tag == "menulist") return true;
    if (n.isContentEditable) return true;
  }
  const d = t && t.ownerDocument;
  return !!(d && d.designMode == "on");
}

function keys(win) {
  const root = win.windowRoot;
  if (!root || win.eumailKeys) return;
  win.eumailKeys = true;
  const inMail = () => {
    const tabmail = win.document.getElementById("tabmail");
    if (!tabmail) return true; // a message window
    const mode = tabmail.currentTabInfo && tabmail.currentTabInfo.mode && tabmail.currentTabInfo.mode.name;
    return mode == "mail3PaneTab" || mode == "mailMessageTab";
  };
  // A KEY NOT MEANT FOR EUMAIL MUST DO NOTHING (Jim, 2026-12-07: eumail, opened in eubrowser, "randomly popped
  // up the compose editor when i never hit the new button"). The one way a pane opens unasked is the single key c
  // reaching this window: as a tab of another program the keyboard can be here while the person is typing for
  // that program (the tab just chosen, the window just laid). So, while eumail is LENT, single keys act only
  // once the person has touched eumail itself since the keyboard came to it: a click in it, or a key that moves
  // in it (arrows, Tab, Page keys, Home/End, Enter). In its own window nothing changes. A held key never repeats
  // a command, anywhere.
  let touched = false;
  const lent = () => win.document.documentElement.hasAttribute("eu-lent");
  win.addEventListener("deactivate", () => { touched = false; });
  win.addEventListener("activate", () => { touched = false; });
  root.addEventListener("mousedown", () => { touched = true; }, true);
  const MOVES = new Set(["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "Tab", "PageUp", "PageDown", "Home", "End", "Enter"]);
  const handler = e => {
    if (e.type == "keydown" && MOVES.has(e.key)) touched = true;
    if (!pref(P.keys, true) || e.defaultPrevented || e.ctrlKey || e.altKey || e.metaKey || e.isComposing) return;
    const cmd = gmailKeyFor(e.key, e.shiftKey);
    if (!cmd || !inMail()) return;
    const t = e.composedTarget || e.originalTarget || e.target;
    if (typing(t)) return;
    // not eumail's to act on, and not Thunderbird's either (its own single keys mark mails read, junk…): swallowed
    if (e.repeat || (lent() && !touched)) { e.preventDefault(); e.stopPropagation(); return; }
    e.preventDefault();
    e.stopPropagation();
    if (e.type == "keydown") runKey(win, cmd);
  };
  // the window root sees every key of the window and of the mail areas inside it, first
  root.addEventListener("keydown", handler, true);
  root.addEventListener("keypress", handler, true);
}

function runKey(win, cmd) {
  if (cmd == "search") return win.QuickSearchFocus ? win.QuickSearchFocus() : undefined;
  if (cmd == "close") {
    const tabmail = win.document.getElementById("tabmail");
    if (!tabmail) return win.close();
    if (tabmail.currentTabInfo.mode.name == "mailMessageTab") return tabmail.closeTab(tabmail.currentTabInfo);
    const about = tabmail.currentAbout3Pane;
    return about && about.eumailCloseMail ? about.eumailCloseMail() : undefined;
  }
  win.goDoCommand(cmd);
}

// ── undo send ────────────────────────────────────────────────────────────────────────────
// A mail sent now waits eumail.send.undo_seconds (10) before it leaves: its window steps out
// of sight and the main window says "Sending … · Undo · Send now". Undo brings the window back
// as it was; nothing has left. Sending uses Thunderbird's own hook for this ("beforesend",
// the one its extensions' onBeforeSend use). The window is shown again just before the mail
// goes, so Thunderbird's own questions (no subject, a forgotten attachment) and a failed send
// are never hidden. "Send Later" (the Outbox) and working offline are not held.
function undoSend(win) {
  let kind = null;
  win.addEventListener("compose-prepare-message-start", e => { kind = e.detail && e.detail.msgType; });
  win.addEventListener("beforesend", e => {
    const secs = intPref(P.undo, 10);
    const now = kind == Ci.nsIMsgCompDeliverMode.Now || kind == Ci.nsIMsgCompDeliverMode.Background;
    if (secs <= 0 || !now || e.defaultPrevented || Services.io.offline) return;
    const main = Services.wm.getMostRecentWindow("mail:3pane");
    const place = main && main.document.getElementById("messenger-notification-bottom");
    if (!place) return;
    e.preventDefault();
    hold(win, main, place, secs, e.detail.resolve, e.detail.reject);
  });
}

function seen(win, visible) {
  try { win.docShell.treeOwner.QueryInterface(Ci.nsIBaseWindow).visibility = visible; } catch (e) {}
  if (visible) win.focus();
}

function hold(win, main, place, secs, go, stop) {
  const subject = (win.document.getElementById("msgSubject") || {}).value || "";
  const h = strip(main, {
    seconds: secs,
    text: left => `Sending${subject ? " “" + subject + "”" : ""} in ${left} s`,
    undo: () => { seen(win, true); stop(); },
    go: () => { seen(win, true); go(); },
  });
  win.addEventListener("unload", () => h && h.cancel(), { once: true });
  seen(win, false);
  win.eumailHeld = h;   // for the tests
}

/**
 * One strip at the bottom of the main window, shared by everything that says something there
 * (undo send, "Sent", "Scheduled for…", a reminder added): o.text(secondsLeft), o.seconds (0 =
 * until dismissed), o.undo + o.go (Undo · Send now; at the end of the count o.go runs),
 * o.buttons [[label, fn]]. Returns {finish(send), cancel(), bar}.
 */
export function strip(main, o) {
  const doc = main.document;
  const place = doc.getElementById("messenger-notification-bottom");
  if (!place) { if (o.go) o.go(); return null; }
  // a passing note replaces the one before it; a waiting send never does
  if (o.quiet) for (const old of place.querySelectorAll(".eumail-undo-send.quiet")) old.remove();
  const bar = el(doc, "div", { class: "eumail-undo-send" + (o.quiet ? " quiet" : ""), role: "status" });
  const text = el(doc, "span", { class: "eumail-undo-text" });
  bar.appendChild(text);
  const button = (label, cls, fn) => {
    const b = el(doc, "button", { class: "button " + cls, type: "button" });
    b.textContent = label;
    b.addEventListener("click", fn);
    bar.appendChild(b);
  };
  let left = o.seconds || 0, done = false, tick = 0;
  const say = () => { text.textContent = o.text(left); };
  const cancel = () => { done = true; if (tick) main.clearInterval(tick); bar.remove(); };
  const finish = send => {
    if (done) return;
    cancel();
    try { if (send) { if (o.go) o.go(); } else if (o.undo) o.undo(); } catch (e) { report("strip", e); }
  };
  if (o.undo) button("Undo", "eumail-undo", () => finish(false));
  if (o.undo && o.go) button("Send now", "button-flat eumail-undo-now", () => finish(true));
  for (const [label, fn] of o.buttons || []) button(label, "button-flat", () => { cancel(); try { fn(); } catch (e) { report("strip", e); } });
  if (!o.undo) button("✕", "button-flat eumail-undo-dismiss", () => cancel());
  say();
  place.appendChild(bar);
  if (left > 0) tick = main.setInterval(() => { left -= 1; if (left <= 0) finish(true); else say(); }, 1000);
  return { finish, cancel, bar };
}

// ── pages of our own ─────────────────────────────────────────────────────────────────────
function openPage(win, name) {
  const main = win && win.document.getElementById("tabmail") ? win : Services.wm.getMostRecentWindow("mail:3pane");
  if (!main) return;
  const f = Services.dirsvc.get("GreD", Ci.nsIFile);
  f.append("eumail-ui"); f.append(name);
  if (!f.exists()) return;
  main.document.getElementById("tabmail").openTab("contentTab", { url: Services.io.newFileURI(f).spec, background: false });
}

// ── gmail ────────────────────────────────────────────────────────────────────────────────
// A Gmail account holds each mail once per label: in the Inbox, in every label's folder and in
// All Mail (and Important). Downloaded and indexed as they are, every mail is there two or
// three times: twice the disk, double results in search and in the conversation view. Once per
// Gmail account, as soon as its folders are known:
//  - All Mail and Important are not downloaded for offline use and not indexed by Thunderbird's
//    search (they stay in the folder list: All Mail is where archived mail lives, as in Gmail;
//    the saved search below asks the server there, so archived mail is still found);
//  - Thunderbird's own junk filter is off for it (Gmail's has already acted; two disagree);
//  - only the Inbox is asked for new mail on each check (Gmail files by label itself; every
//    label's count arrives as Thunderbird keeps the folders offline);
//  - the "Coming from Gmail" page opens once.
// Each is an ordinary setting of that account or folder, changeable afterwards.
function isGmail(server) {
  try { return server.type == "imap" && server.isGMailServer; } catch (e) { return false; }
}

export function gmailSetup(server) {
  if (!isGmail(server) || server.getBoolValue("eumail_gmail_done")) return false;
  const F = Ci.nsMsgFolderFlags;
  const root = server.rootFolder;
  const all = root.getFolderWithFlags(F.Archive);
  if (!all) return false; // folders not listed yet; asked again when they are
  const copies = [all];
  for (const f of root.descendants) {
    if (f != all && f.name == "Important" && f.parent && f.parent != root && /^\[.*\]$/.test(f.parent.name)) copies.push(f);
  }
  let Gloda = null;
  try { ({ Gloda } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaPublic.sys.mjs")); } catch (e) {}
  for (const f of copies) {
    f.clearFlag(F.Offline);
    try { if (Gloda) Gloda.setFolderIndexingPriority(f, Gloda.getFolderForFolder(f).kIndexingNeverPriority); } catch (e) { report("gmail index", e); }
  }
  server.setBoolValue("check_all_folders_for_new", false);
  try { server.setIntValue("spamLevel", 0); server.spamSettings.level = 0; } catch (e) {}
  server.setBoolValue("eumail_gmail_done", true);
  if (!pref(P.intro, false)) {
    Services.prefs.setBoolPref(P.intro, true);
    openPage(null, "gmail.html");
  }
  return true;
}

function watchGmail() {
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  let timer = null;
  const sweep = () => {
    timer = null;
    for (const s of MailServices.accounts.allServers) { try { gmailSetup(s); } catch (e) { report("gmail setup", e); } }
  };
  const soon = () => {
    if (timer) return;
    timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    timer.initWithCallback(sweep, 2000, Ci.nsITimer.TYPE_ONE_SHOT);
  };
  MailServices.mailSession.AddFolderListener({
    QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
    onFolderAdded: soon, onFolderRemoved() {}, onMessageAdded() {}, onMessageRemoved() {},
    onFolderPropertyChanged() {}, onFolderIntPropertyChanged() {}, onFolderBoolPropertyChanged() {},
    onFolderPropertyFlagChanged() {}, onFolderEvent() {}, onFolderUnicharPropertyChanged() {},
  }, Ci.nsIFolderListener.added);
  soon();
}

// ── search ───────────────────────────────────────────────────────────────────────────────
// Gmail's words in the search box at the top. Text with none of them is Thunderbird's own
// search, as before. Text with them becomes the saved search "Search" in Local Folders (the
// same one each time), shown at once:
//   from: to: cc: subject:   label: / in: (a folder's name; in:inbox, in:sent, in:drafts)
//   is:unread is:read is:starred   has:attachment   before: after: (2026/11/23)
//   older_than: newer_than: (3d, 2w, 6m, 1y)   other words: in the subject, the sender or the text
// A Gmail account is searched in All Mail on the server (all its mail, archived too, once);
// other accounts in all their folders but the bin and junk.
const OPS = /(^|\s)-?(from|to|cc|subject|label|in|is|has|before|after|older_than|newer_than):\S/i;
export function hasGmailWords(text) { return OPS.test(text || ""); }

export function parseGmail(text) {
  const out = { terms: [], words: [] };
  const re = /(-?)(?:(\w+):)?("([^"]*)"|\S+)/g;
  let m;
  while ((m = re.exec(text || ""))) {
    const key = (m[2] || "").toLowerCase();
    const value = m[4] !== undefined ? m[4] : (m[2] ? m[3] : m[3]);
    if (!key) { if (value) out.words.push(value); continue; }
    out.terms.push({ key, value, not: m[1] == "-" });
  }
  return out;
}

function gmailDate(v) {
  const m = /^(\d{4})[/-](\d{1,2})[/-](\d{1,2})$/.exec(v) || /^(\d{1,2})[/-](\d{1,2})[/-](\d{4})$/.exec(v);
  if (!m) return null;
  const [y, mo, d] = m[1].length == 4 ? [+m[1], +m[2], +m[3]] : [+m[3], +m[1], +m[2]];
  return new Date(y, mo - 1, d).getTime();
}

function ageDays(v) {
  const m = /^(\d+)([dwmy])$/i.exec(v);
  if (!m) return null;
  return +m[1] * { d: 1, w: 7, m: 30, y: 365 }[m[2].toLowerCase()];
}

export function gmailSearch(win, text) {
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  const { VirtualFolderHelper } = ChromeUtils.importESModule("resource:///modules/VirtualFolderWrapper.sys.mjs");
  const A = Ci.nsMsgSearchAttrib, O = Ci.nsMsgSearchOp, F = Ci.nsMsgFolderFlags, M = Ci.nsMsgMessageFlags;
  const local = MailServices.accounts.localFoldersServer.rootFolder;
  const filter = MailServices.filters.getTempFilterList(local).createFilter("eumail");
  const terms = [];
  const add = (attrib, op, set) => {
    const t = filter.createTerm();
    t.attrib = attrib; t.op = op;
    const v = t.value; v.attrib = attrib; set(v); t.value = v;
    t.booleanAnd = true;
    terms.push(t);
  };
  const q = parseGmail(text);
  let inFolders = null;
  for (const { key, value, not } of q.terms) {
    const contains = not ? O.DoesntContain : O.Contains;
    if (key == "from") add(A.Sender, contains, v => { v.str = value; });
    else if (key == "to") add(A.To, contains, v => { v.str = value; });
    else if (key == "cc") add(A.CC, contains, v => { v.str = value; });
    else if (key == "subject") add(A.Subject, contains, v => { v.str = value; });
    else if (key == "is" && /^(unread|read)$/i.test(value)) add(A.MsgStatus, (value.toLowerCase() == "read") != not ? O.Is : O.Isnt, v => { v.status = M.Read; });
    else if (key == "is" && /^starred$/i.test(value)) add(A.MsgStatus, not ? O.Isnt : O.Is, v => { v.status = M.Marked; });
    else if (key == "has" && /^attachment$/i.test(value)) add(A.HasAttachmentStatus, not ? O.Isnt : O.Is, v => { v.status = M.Attachment; });
    else if (key == "before" || key == "after") {
      const d = gmailDate(value);
      if (d !== null) add(A.Date, key == "before" ? O.IsBefore : O.IsAfter, v => { v.date = d * 1000; });
    } else if (key == "older_than" || key == "newer_than") {
      const n = ageDays(value);
      if (n !== null) add(A.AgeInDays, key == "older_than" ? O.IsGreaterThan : O.IsLessThan, v => { v.age = n; });
    } else if (key == "label" || key == "in") {
      inFolders = inFolders || [];
      inFolders.push(value.toLowerCase().replace(/-/g, " "));
    } else {
      q.words.push(key + ":" + value);   // not one of Gmail's: plain words
    }
  }
  // other words: each in the subject, the sender or the text (one group per word)
  for (const w of q.words) {
    const first = terms.length;
    for (const attrib of [A.Subject, A.Sender, A.Body]) add(attrib, O.Contains, v => { v.str = w; });
    terms[first].beginsGrouping = true;
    terms[first + 1].booleanAnd = false;
    terms[first + 2].booleanAnd = false;
    terms[first + 2].endsGrouping = true;
  }
  if (!terms.length) add(A.Date, O.IsAfter, v => { v.date = 0; });   // only "in:…": everything there

  // where to look
  const folders = [];
  const special = { inbox: F.Inbox, sent: F.SentMail, drafts: F.Drafts, trash: F.Trash, bin: F.Trash, spam: F.Junk, junk: F.Junk, starred: 0 };
  for (const server of MailServices.accounts.allServers) {
    if (server.type == "none" && server != MailServices.accounts.localFoldersServer) continue;
    if (server.type == "rss" || server.type == "im" || server.type == "nntp") continue;
    const all = server.rootFolder.descendants.filter(f => !(f.flags & (F.Virtual | F.Queue)));
    if (inFolders) {
      for (const f of all) {
        const name = (f.localizedName || f.name || "").toLowerCase();
        if (inFolders.some(w => name == w || (special[w] && (f.flags & special[w])))) folders.push(f);
      }
      continue;
    }
    const allMail = isGmail(server) ? server.rootFolder.getFolderWithFlags(F.Archive) : null;
    if (allMail) { folders.push(allMail); continue; }
    for (const f of all) if (!(f.flags & (F.Trash | F.Junk))) folders.push(f);
  }
  const online = !Services.io.offline && folders.some(f => f.server.type == "imap");

  // the one saved search, made or brought up to date
  let vf = null;
  try { vf = local.getChildNamed("Search"); } catch (e) {}
  if (vf && !(vf.flags & F.Virtual)) vf = null;
  let wrapped;
  if (vf) {
    wrapped = VirtualFolderHelper.wrapVirtualFolder(vf);
    wrapped.searchTerms = terms;
    wrapped.searchFolders = folders;
    wrapped.onlineSearch = online;
    wrapped.cleanUpMessageDatabase();
    MailServices.accounts.saveVirtualFolders();
  } else {
    wrapped = VirtualFolderHelper.createNewVirtualFolder("Search", local, folders, terms, online);
    vf = wrapped.virtualFolder;
  }
  // and shown, in the tab the person is in (Back returns to what was there: EumailSearch.sys.mjs)
  let shown = false;
  try { shown = !!win && Services.prefs.getBoolPref(Search.P.inPlace, true) && Search.showFolderInPlace(win, vf); } catch (e) { report("search in place", e); }
  const tabmail = !shown && win && win.document.getElementById("tabmail");
  if (tabmail) {
    const first = tabmail.tabInfo.find(t => t.mode.name == "mail3PaneTab");
    if (first && tabmail.currentTabInfo != first) tabmail.switchToTab(first);
    const about = tabmail.currentAbout3Pane;
    if (about) {
      // already shown: re-read the way Thunderbird does after a saved search is edited
      if (about.gFolder && about.gFolder.URI == vf.URI) about.folderTree.dispatchEvent(new about.CustomEvent("select"));
      else about.displayFolder(vf.URI);
    }
  }
  return vf;
}

function searchBox(win) {
  win.document.addEventListener("search", e => {
    const t = e.target;
    if (!t || t.localName != "global-search-bar") return;
    const text = String(e.detail || "");
    if (!hasGmailWords(text)) return;
    e.stopImmediatePropagation();
    e.preventDefault();
    try { gmailSearch(win, text); } catch (x) { report("search", x); }
  }, true);
}

// ── snooze ───────────────────────────────────────────────────────────────────────────────
// "Snooze" on a mail's menu: it moves to the account's folder "Snoozed" and comes back to the
// folder it came from, unread, at the time chosen. The times are kept in the profile
// (eumail-snoozed.json); a mail whose time passed while eumail was closed comes back at the
// next start. Plainly: it comes back only while eumail runs, it returns at its own date in the
// list (not at the top), and on Gmail the folder "Snoozed" is a label of that name.
const SNOOZE_FILE = "eumail-snoozed.json";
function snoozeFile() { const f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append(SNOOZE_FILE); return f; }
async function readSnoozed() {
  try { return await IOUtils.readJSON(snoozeFile().path); } catch (e) { return []; }
}
async function writeSnoozed(list) {
  await IOUtils.writeJSON(snoozeFile().path, list, { tmpPath: snoozeFile().path + ".tmp" });
}

function moveMessages(from, hdrs, to, copy = false) {
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  return new Promise((resolve, reject) => {
    MailServices.copy.copyMessages(from, hdrs, to, !copy, {
      QueryInterface: ChromeUtils.generateQI(["nsIMsgCopyServiceListener"]),
      onStartCopy() {}, onProgress() {}, setMessageKey() {}, getMessageId() { return null; },
      onStopCopy(status) { if (Components.isSuccessCode(status)) resolve(); else reject(new Error("move failed " + status)); },
    }, null, true);
  });
}

async function snoozedFolder(server) {
  const root = server.rootFolder;
  if (root.containsChildNamed("Snoozed")) return root.getChildNamed("Snoozed");
  root.createSubfolder("Snoozed", null);
  // a server folder is made by the server: wait until it is listed
  for (let i = 0; i < 80 && !root.containsChildNamed("Snoozed"); i++) await new Promise(r => Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer).initWithCallback(r, 250, Ci.nsITimer.TYPE_ONE_SHOT));
  if (!root.containsChildNamed("Snoozed")) throw new Error("could not make the folder Snoozed");
  return root.getChildNamed("Snoozed");
}

/** Snooze these mails until [until] (ms since 1970). */
export async function snoozeMessages(hdrs, until) {
  const list = (await readSnoozed()).filter(e => !hdrs.some(h => h.messageId == e.id));
  const byFolder = new Map();
  for (const h of hdrs) {
    if (!h.messageId) continue;
    const from = h.folder;
    if (from.name == "Snoozed" && from.parent == from.server.rootFolder) {
      const old = (await readSnoozed()).find(e => e.id == h.messageId);
      list.push({ id: h.messageId, server: from.server.key, back: old ? old.back : from.server.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox)?.URI, until });
      continue;
    }
    if (!byFolder.has(from)) byFolder.set(from, []);
    byFolder.get(from).push(h);
    list.push({ id: h.messageId, server: from.server.key, back: from.URI, until });
  }
  await writeSnoozed(list);
  for (const [from, group] of byFolder) await moveMessages(from, group, await snoozedFolder(from.server));
}

/** Every mail whose time has come goes back, unread. */
export async function wakeSnoozed() {
  const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  const list = await readSnoozed();
  if (!list.length) return 0;
  const keep = [];
  let woke = 0;
  for (const e of list) {
    if (e.until > Date.now()) { keep.push(e); continue; }
    let server = null;
    try { server = MailServices.accounts.getIncomingServer(e.server); } catch (x) {}
    const root = server && server.rootFolder;
    const box = root && root.containsChildNamed("Snoozed") ? root.getChildNamed("Snoozed") : null;
    const hdr = box ? box.msgDatabase.getMsgHdrForMessageID(e.id) : null;
    if (!hdr) {
      // not (yet) seen in Snoozed: a server folder may not be read yet; given up after a day
      if (box) { try { box.updateFolder(null); } catch (x) {} }
      if (Date.now() - e.until < 86400000) keep.push(e);
      continue;
    }
    let back = null;
    try { back = MailServices.folderLookup.getFolderForURL(e.back); } catch (x) {}
    back = back || root.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox);
    try {
      box.markMessagesRead([hdr], false);
      await moveMessages(box, [hdr], back);
      woke++;
    } catch (x) { report("snooze back", x); keep.push(e); }
  }
  await writeSnoozed(keep);
  return woke;
}

let snoozeTimer = null;
function snoozeClock() {
  const run = () => wakeSnoozed().catch(e => report("snooze", e));
  run();
  snoozeTimer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  snoozeTimer.initWithCallback(run, 60000, Ci.nsITimer.TYPE_REPEATING_SLACK);
}

/** The choices, as Gmail offers them: [label, time]. */
export function snoozeTimes(now = new Date()) {
  const at = (days, h) => { const d = new Date(now); d.setDate(d.getDate() + days); d.setHours(h, 0, 0, 0); return d; };
  const out = [];
  if (now.getHours() < 17) out.push(["Later today (18:00)", at(0, 18)]);
  out.push(["Tomorrow (08:00)", at(1, 8)]);
  const toSat = (6 - now.getDay() + 7) % 7 || 7;
  if (now.getDay() != 6 && now.getDay() != 0) out.push(["This weekend (Saturday 08:00)", at(toSat, 8)]);
  const toMon = (1 - now.getDay() + 7) % 7 || 7;
  out.push(["Next week (Monday 08:00)", at(toMon, 8)]);
  return out;
}

function snoozeMenu(win) {
  const doc = win.document;
  const ctx = doc.getElementById("mailContext");
  if (!ctx || doc.getElementById("eumailSnooze")) return;
  const menu = el(doc, "menu", { id: "eumailSnooze", label: "Snooze" }, true);
  const popup = el(doc, "menupopup", {}, true);
  menu.appendChild(popup);
  const anchor = doc.getElementById("mailContext-moveMenu");
  if (anchor) anchor.before(menu); else ctx.appendChild(menu);
  const selected = () => {
    if (win.gDBView) { try { return win.gDBView.getSelectedMsgHdrs(); } catch (e) {} }
    return win.gMessage ? [win.gMessage] : [];
  };
  ctx.addEventListener("popupshowing", e => {
    if (e.target != ctx) return;
    menu.hidden = !selected().some(h => h.folder && !(h.folder.flags & Ci.nsMsgFolderFlags.Virtual) && h.folder.server.type != "rss");
  });
  popup.addEventListener("popupshowing", () => {
    popup.replaceChildren();
    for (const [label, when] of snoozeTimes()) {
      const m = el(doc, "menuitem", { label }, true);
      m.addEventListener("command", () => snoozeMessages(selected(), when.getTime()).catch(x => report("snooze", x)));
      popup.appendChild(m);
    }
  });
}

// ── labels ───────────────────────────────────────────────────────────────────────────────
// Thunderbird asks Gmail for each mail's labels (X-GM-LABELS) and keeps them with the mail, but
// shows none. Here a line under the header names them: "Labels: Inbox · Work". Read-only:
// copying a mail to a folder adds a label, as before.
export function labelNames(raw) {
  const out = [];
  const re = /"((?:[^"\\]|\\.)*)"|(\S+)/g;
  let m;
  while ((m = re.exec(raw || ""))) {
    let n = (m[1] !== undefined ? m[1].replace(/\\(.)/g, "$1") : m[2]);
    n = n.replace(/^\\+/, "");
    const word = { Inbox: "Inbox", Important: "Important", Sent: "Sent", Starred: "Starred", Draft: "Drafts" }[n] || n;
    if (word && !out.includes(word)) out.push(word);
  }
  return out;
}

function labels(win) {
  const doc = win.document;
  if (!win.gMessageListeners || doc.getElementById("eumailLabels")) return;
  const header = doc.getElementById("messageHeader");
  if (!header) return;
  const line = el(doc, "div", { id: "eumailLabels", class: "eumail-labels", hidden: "hidden" });
  const words = el(doc, "span", { class: "eumail-labels-text" });
  const edit = el(doc, "button", { type: "button", class: "button button-flat eumail-labels-edit", title: "Add or remove labels", "aria-label": "Add or remove labels" });
  edit.textContent = "Labels…";
  line.append(words, edit);
  header.appendChild(line);
  edit.addEventListener("click", () => {
    const hdr = win.gMessage;
    if (!hdr) return;
    const popup = labelsPopup(doc, () => [hdr], update);
    popup.openPopup(edit, "after_start", 0, 0, false, false);
  });
  const update = () => {
    let names = [];
    const hdr = win.gMessage;
    const gmail = !!hdr && !!hdr.folder && isGmail(hdr.folder.server);
    try { if (pref(P.labels, true) && hdr) names = labelNames(hdr.getStringProperty("X-GM-LABELS")); } catch (e) {}
    const editable = gmail && pref(P.labelsEdit, true);
    words.textContent = names.length ? "Labels: " + names.join(" · ") : (editable ? "No labels" : "");
    edit.hidden = !editable;
    line.hidden = !(names.length || editable);
  };
  win.gMessageListeners.push({ onStartHeaders() { line.hidden = true; }, onEndHeaders: update, onEndAttachments() {} });
  win.eumailLabelsUpdate = update; // for the tests
}

// ── labels: adding and removing (Gmail) ──────────────────────────────────────────────────────
// Over IMAP a Gmail label is a folder. Adding a label copies the mail into that folder (Gmail
// adds the label, no second copy is kept by Gmail); removing it deletes the mail from that folder
// only, for good, not to the Bin (Gmail then removes just that label; a mail moved to the Bin
// would lose every label). Taking "Inbox" away is archiving. Starred is the star. Gmail's own
// folders ([Gmail]/…) are not offered. Not yet tried on a real Gmail account.
function gmailSystem(f) {
  const root = f.server.rootFolder;
  for (let p = f; p && p != root; p = p.parent) if (p.parent == root && /^\[.*\]$/.test(p.name)) return true;
  return false;
}

function labelOf(f) {
  try { const n = f.QueryInterface(Ci.nsIMsgImapMailFolder).onlineName; if (n) return n; } catch (e) {}
  const parts = [];
  for (let p = f; p && !p.isServer; p = p.parent) parts.unshift(p.name);
  return parts.join("/");
}

/** The labels a mail of [server] can have, in the folder list's order: Inbox, then the person's own. */
export function labelChoices(server, all = false) {
  const F = Ci.nsMsgFolderFlags;
  const root = server.rootFolder;
  const out = [];
  const inbox = root.getFolderWithFlags(F.Inbox);
  if (inbox) out.push({ name: "Inbox", folder: inbox });
  for (const f of root.descendants) {
    if (f.flags & (F.Inbox | F.Virtual | F.Trash | F.Junk | F.SentMail | F.Drafts | F.Templates | F.Queue | F.Archive)) continue;
    if (!all && gmailSystem(f)) continue;
    if (!f.canFileMessages) continue;
    out.push({ name: labelOf(f), folder: f });
  }
  return out;
}

function quoteLabel(name) { return name == "Inbox" ? '"\\\\Inbox"' : '"' + name.replace(/(["\\])/g, "\\$1") + '"'; }

/** Thunderbird's copy of a mail's labels, changed at once (Gmail's own answer arrives at the next sync). */
export function withLabel(raw, name, on) {
  const re = /"((?:[^"\\]|\\.)*)"|(\S+)/g;
  const tokens = [];
  let m;
  while ((m = re.exec(raw || ""))) tokens.push(m[0]);
  const nameOf = t => labelNames(t)[0];
  const kept = tokens.filter(t => nameOf(t) != name);
  if (on) kept.push(quoteLabel(name));
  return kept.join(" ");
}

function hasLabel(hdr, choice) {
  if (hdr.folder == choice.folder) return true;
  try { return labelNames(hdr.getStringProperty("X-GM-LABELS")).includes(choice.name); } catch (e) { return false; }
}

function wait(ms) { return new Promise(r => Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer).initWithCallback(r, ms, Ci.nsITimer.TYPE_ONE_SHOT)); }

/** Adds ([on]) or removes the label that is [folder] on [hdr]. */
export async function setLabel(hdr, folder, on, name) {
  name = name || labelOf(folder);
  if (on) {
    if (hdr.folder != folder) await moveMessages(hdr.folder, [hdr], folder, true);
  } else {
    let copy = hdr.folder == folder ? hdr : folder.msgDatabase.getMsgHdrForMessageID(hdr.messageId);
    for (let i = 0; !copy && i < 20; i++) {
      if (i == 0) { try { folder.updateFolder(null); } catch (e) {} }
      await wait(500);
      copy = folder.msgDatabase.getMsgHdrForMessageID(hdr.messageId);
    }
    if (!copy) throw new Error("the mail was not found in " + folder.prettyName);
    folder.deleteMessages([copy], null, true, false, null, false);
  }
  try { hdr.setStringProperty("X-GM-LABELS", withLabel(hdr.getStringProperty("X-GM-LABELS"), name, on)); } catch (e) {}
}

/** The labels as checkboxes, for the mails [selected()] gives (one mail: its labels ticked). */
function labelsPopup(doc, selected, after) {
  let popup = doc.getElementById("eumail-labels-popup");
  if (!popup) {
    popup = el(doc, "menupopup", { id: "eumail-labels-popup" }, true);
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(popup);
  }
  fillLabels(doc, popup, selected, after);
  return popup;
}

function fillLabels(doc, popup, selected, after) {
  popup.replaceChildren();
  const hdrs = selected().filter(h => h.folder && isGmail(h.folder.server));
  if (!hdrs.length) return;
  const item = (label, attrs, fn) => {
    const m = el(doc, "menuitem", Object.assign({ label }, attrs), true);
    m.addEventListener("command", () => Promise.resolve().then(fn).then(() => after && after()).catch(e => {
      report("labels", e);
      const main = Services.wm.getMostRecentWindow("mail:3pane");
      if (main) strip(main, { text: () => "The label could not be changed: " + e.message, seconds: 8 });
    }));
    popup.appendChild(m);
  };
  const starred = hdrs.every(h => h.isFlagged);
  item("Starred", starred ? { type: "checkbox", checked: "true" } : { type: "checkbox" },
    () => hdrs[0].folder.markMessagesFlagged(hdrs, !starred));
  popup.appendChild(el(doc, "menuseparator", {}, true));
  for (const choice of labelChoices(hdrs[0].folder.server)) {
    const on = hdrs.every(h => hasLabel(h, choice));
    item(choice.name, on ? { type: "checkbox", checked: "true" } : { type: "checkbox" }, async () => {
      for (const h of hdrs) if (hasLabel(h, choice) == on) await setLabel(h, choice.folder, !on, choice.name);
    });
  }
  popup.appendChild(el(doc, "menuseparator", {}, true));
  item("New label…", {}, async () => {
    const name = { value: "" };
    if (!Services.prompt.prompt(doc.defaultView, "New label", "Name of the label:", name, null, {}) || !name.value.trim()) return;
    const root = hdrs[0].folder.server.rootFolder;
    const words = name.value.trim();
    if (!root.containsChildNamed(words)) root.createSubfolder(words, null);
    let f = null;
    for (let i = 0; i < 40 && !f; i++) { if (root.containsChildNamed(words)) f = root.getChildNamed(words); else await wait(250); }
    if (!f) throw new Error("the label could not be made");
    for (const h of hdrs) await setLabel(h, f, true, words);
  });
}

/** "Labels" on a mail's menu (Gmail accounts). */
function labelsMenu(win) {
  const doc = win.document;
  const ctx = doc.getElementById("mailContext");
  if (!ctx || doc.getElementById("eumailLabelsMenu")) return;
  const menu = el(doc, "menu", { id: "eumailLabelsMenu", label: "Labels" }, true);
  const popup = el(doc, "menupopup", {}, true);
  menu.appendChild(popup);
  const anchor = doc.getElementById("eumailSnooze") || doc.getElementById("mailContext-moveMenu");
  if (anchor) anchor.after(menu); else ctx.appendChild(menu);
  const selected = () => {
    if (win.gDBView) { try { return win.gDBView.getSelectedMsgHdrs(); } catch (e) {} }
    return win.gMessage ? [win.gMessage] : [];
  };
  ctx.addEventListener("popupshowing", e => {
    if (e.target != ctx) return;
    menu.hidden = !pref(P.labelsEdit, true) || !selected().some(h => h.folder && isGmail(h.folder.server));
  });
  popup.addEventListener("popupshowing", e => {
    if (e.target == popup) fillLabels(doc, popup, selected, () => { try { win.eumailLabelsUpdate && win.eumailLabelsUpdate(); } catch (x) {} });
  });
}

// ── family: eumeter from a mail (MAIL-14) ────────────────────────────────────────────────────
// eumeter's family socket ($XDG_RUNTIME_DIR/eu/eumeter.sock, eu-desk's FamilySocket: one JSON
// line in, one out) offers `capture` (a reminder, asked in eumeter's window the first time) and
// `pin` (a tile on eumeter's home, asked first). There is no op that puts a link into a note, so
// "Copy link to this mail" gives the eu:// link that eumeter's notes turn into a tappable link.
function familySocket(app) {
  const dir = Services.env.get("XDG_RUNTIME_DIR");
  if (!dir) return null;
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  try { f.initWithPath(PathUtils.join(dir, "eu", app + ".sock")); } catch (e) { return null; }
  return f.exists() ? f : null;
}

/** One question to a family app on this computer; null when it does not answer. */
export function askFamily(app, req, timeoutMs = 4000) {
  return new Promise(resolve => {
    const file = familySocket(app);
    if (!file) { resolve(null); return; }
    let done = false, transport = null;
    const timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    const finish = v => {
      if (done) return;
      done = true;
      timer.cancel();
      try { transport && transport.close(0); } catch (e) {}
      resolve(v);
    };
    timer.initWithCallback(() => finish(null), timeoutMs, Ci.nsITimer.TYPE_ONE_SHOT);
    try {
      const sts = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService);
      transport = sts.createUnixDomainTransport(file);
      const out = transport.openOutputStream(Ci.nsITransport.OPEN_BLOCKING, 0, 0);
      const bytes = new TextEncoder().encode(JSON.stringify(req).replace(/\n/g, " ") + "\n");
      let str = "";
      for (const b of bytes) str += String.fromCharCode(b);
      out.write(str, str.length);
      const input = transport.openInputStream(0, 0, 0);
      const pump = Cc["@mozilla.org/network/input-stream-pump;1"].createInstance(Ci.nsIInputStreamPump);
      pump.init(input, 0, 0, false);
      const got = [];
      const answer = () => {
        const text = new TextDecoder().decode(new Uint8Array(got));
        const line = text.split("\n")[0];
        try { const r = JSON.parse(line); return r && !(r.ok === false && r.error == "unknown") ? r : null; } catch (e) { return null; }
      };
      pump.asyncRead({
        QueryInterface: ChromeUtils.generateQI(["nsIStreamListener"]),
        onStartRequest() {},
        onDataAvailable(request, stream, offset, count) {
          const bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream);
          bin.setInputStream(stream);
          for (const b of bin.readByteArray(count)) got.push(b);
          if (got.includes(10)) finish(answer());
        },
        onStopRequest() { finish(got.length ? answer() : null); },
      });
    } catch (e) { report("family ask", e); finish(null); }
  });
}

/** eu://eumail/thread/<Message-ID>: what eumeter, eumessages and eufiles open eumail with. */
export function mailLink(hdr) {
  return "eu://eumail/thread/" + encodeURIComponent(hdr.messageId);
}

/*
 * Mail only (Jim, 2026-12-18: "eumail doesnt need thunderbirds calendar/tasks/chat/address book sidebar stuff or any of
 * that really, its a mail service moreso, we have eu alternatives for those anyway that itnegrate better").
 * eumail-chrome.css hides their side bar, buttons, menus and the today pane under the pref; here the tabs of theirs a
 * session brought back are closed and their keys made to do nothing. Nothing is deleted: contacts stay and still
 * suggest addresses, calendars and chat accounts stay as they were, and the gear's switch brings it all back.
 */
const NOT_MAIL_TABS = new Set(["calendar", "tasks", "chat", "addressBookTab"]);
const NOT_MAIL_KEYS = ["key_addressbook", "todaypanekey", "calendar-new-event-key", "calendar-new-todo-key", "calendar-go-to-today-key",
                       "calendar-delete-item-key", "calendar-delete-todo-key"];
const NOT_MAIL_ITEMS = ["menu_goChat", "goChatSeparator", "tasksMenu", "menu_Event_Task", "appmenu_spacesToolbar",
                        "appmenu_newIMAccountMenuItem", "appmenu_newIMContactMenuItem", "newIMAccountMenuItem", "newIMContactMenuItem",
                        "joinChatMenuItem", "appmenu-new-calendar", "appmenu-open-calendar", "appmenu_newAB", "appmenu_newAccountHubAB",
                        "spacesPopupButtonChat", "button-chat"];
function mailOnly(win) {
  const doc = win.document, on = pref(P.mailOnly, true);
  for (const id of NOT_MAIL_KEYS) {
    const k = doc.getElementById(id);
    if (k) k.toggleAttribute("disabled", on);
  }
  // the keys that go to a space (Ctrl+Shift+B / C / D, F11 …) through Thunderbird's own commands
  for (const id of ["cmd_addressBook", "cmd_chat", "calendar_toggle_todaypane_command"]) {
    const c = doc.getElementById(id);
    if (c) c.toggleAttribute("disabled", on);
  }
  // menu entries inside closed menus: hidden here too (CSS alone does not reach every one; Thunderbird's chat code
  // sets some itself); only what eumail hid is shown again
  for (const id of NOT_MAIL_ITEMS) {
    const e = doc.getElementById(id);
    if (!e) continue;
    if (on && !e.hidden) { e.hidden = true; e.setAttribute("eumail-mail-only", "true"); }
    else if (!on && e.hasAttribute("eumail-mail-only")) { e.hidden = false; e.removeAttribute("eumail-mail-only"); }
  }
  if (!on) return;
  const tabmail = doc.getElementById("tabmail");
  if (tabmail) for (const t of [...(tabmail.tabInfo || [])]) {
    if (NOT_MAIL_TABS.has(t.mode && t.mode.name)) try { tabmail.closeTab(t); } catch (e) {}
  }
  try { const pane = doc.getElementById("today-pane-panel"); if (pane && pane.isVisible && pane.isVisible()) pane.setVisible(false, true, true); } catch (e) {}
}
function mailOnlyAll() {
  for (const w of Services.wm.getEnumerator("mail:3pane")) try { mailOnly(w); } catch (e) { report("mail only", e); }
}

function familyMenu(win) {
  const doc = win.document;
  const ctx = doc.getElementById("mailContext");
  if (!ctx || doc.getElementById("eumailFamilySep")) return;
  const sepEl = el(doc, "menuseparator", { id: "eumailFamilySep" }, true);
  const copy = el(doc, "menuitem", { id: "eumailCopyLink", label: "Copy link to this mail" }, true);
  const remind = el(doc, "menu", { id: "eumailRemind", label: "Remind me in eumeter" }, true);
  const remindPopup = el(doc, "menupopup", {}, true);
  remind.appendChild(remindPopup);
  const pin = el(doc, "menuitem", { id: "eumailPin", label: "Put on eumeter's home" }, true);
  ctx.append(sepEl, copy, remind, pin);
  const selected = () => {
    if (win.gDBView) { try { return win.gDBView.getSelectedMsgHdrs(); } catch (e) {} }
    return win.gMessage ? [win.gMessage] : [];
  };
  const one = () => { const s = selected(); return s.length == 1 && s[0].messageId && s[0].folder && s[0].folder.server.type != "rss" ? s[0] : null; };
  ctx.addEventListener("popupshowing", e => {
    if (e.target != ctx) return;
    const on = pref(P.family, true) && !!one();
    const eumeter = on && !!familySocket("eumeter");
    sepEl.hidden = copy.hidden = !on;
    remind.hidden = pin.hidden = !eumeter;
  });
  const main = () => Services.wm.getMostRecentWindow("mail:3pane");
  const tell = text => { const m = main(); if (m) strip(m, { text: () => text, seconds: 6 }); };
  copy.addEventListener("command", () => {
    const h = one();
    if (!h) return;
    Cc["@mozilla.org/widget/clipboardhelper;1"].getService(Ci.nsIClipboardHelper).copyString(mailLink(h));
    tell("Link copied: paste it into an eumeter note to come back to this mail.");
  });
  remindPopup.addEventListener("popupshowing", e => {
    if (e.target != remindPopup) return;
    remindPopup.replaceChildren();
    const choices = [...snoozeTimes().map(([label, at]) => [label, at.getTime()]), ["Without a time", null]];
    for (const [label, at] of choices) {
      const m = el(doc, "menuitem", { label }, true);
      m.addEventListener("command", () => {
        const h = one();
        if (h) remindInEumeter(h, at).then(tell).catch(x => report("remind", x));
      });
      remindPopup.appendChild(m);
    }
  });
  pin.addEventListener("command", () => {
    const h = one();
    if (!h) return;
    askFamily("eumeter", { op: "pin", link: mailLink(h), label: h.mime2DecodedSubject || "Mail" }, 8000).then(r => {
      tell(!r ? "eumeter did not answer: is it open?" : r.ok ? "eumeter asks where to put it." : "eumeter could not take it now (" + (r.error || "?") + ").");
    }).catch(x => report("pin", x));
  });
}

/** A reminder in eumeter for this mail (the capture op; eumeter asks the person the first time). */
export async function remindInEumeter(hdr, at) {
  const who = hdr.mime2DecodedAuthor ? " — " + hdr.mime2DecodedAuthor.replace(/\s*<[^>]*>\s*$/, "") : "";
  const req = { op: "capture", app: "eumail", kind: "reminder", text: (hdr.mime2DecodedSubject || "A mail") + who, link: mailLink(hdr) };
  if (at) req.at = at;
  const r = await askFamily("eumeter", req, 10 * 60 * 1000);
  if (!r) return "eumeter did not answer: is it open?";
  if (r.ok) return "eumeter has the reminder" + (at ? " for " + new Date(at).toLocaleString([], { weekday: "short", hour: "2-digit", minute: "2-digit" }) : "") + ".";
  if (r.error == "busy") return "eumeter has no record open yet.";
  if (r.error == "declined" || r.error == "no") return "Not added (eumeter was told no).";
  return "eumeter did not add it (" + (r.error || "?") + ").";
}

// ── open with: the programs this computer has for an attachment ─────────────────────────────
// Read from the system's own list of programs (the .desktop files under XDG_DATA_HOME and
// XDG_DATA_DIRS, as the file manager reads them): every program that says it opens this kind of
// file, the system's default for it first. eufiles and euview appear when they take that kind;
// nothing is put first because it is ours. Started with `gio launch`.
let appCache = null, appCacheAt = 0;
export async function desktopApps() {
  if (appCache && Date.now() - appCacheAt < 60000) return appCache;
  const home = Services.env.get("XDG_DATA_HOME") || PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".local", "share");
  const dirs = [home, ...(Services.env.get("XDG_DATA_DIRS") || "/usr/local/share:/usr/share").split(":")].filter(Boolean).map(d => PathUtils.join(d, "applications"));
  const seen = new Set(), apps = [];
  const walk = async (dir, prefix, depth) => {
    let kids = [];
    try { kids = await IOUtils.getChildren(dir); } catch (e) { return; }
    for (const path of kids) {
      const leaf = PathUtils.filename(path);
      if (leaf.endsWith(".desktop")) {
        const id = prefix + leaf;
        if (seen.has(id)) continue;
        seen.add(id);
        try {
          const a = parseDesktop(await IOUtils.readUTF8(path));
          if (a) { a.id = id; a.path = path; apps.push(a); }
        } catch (e) {}
      } else if (depth < 2) {
        try { if ((await IOUtils.stat(path)).type == "directory") await walk(path, prefix + leaf + "-", depth + 1); } catch (e) {}
      }
    }
  };
  for (const d of dirs) await walk(d, "", 0);
  appCache = apps; appCacheAt = Date.now();
  return apps;
}

/** The [Desktop Entry] of a .desktop file: {name, mimes, exec}, or null when it is not a program to offer. */
export function parseDesktop(text) {
  let inEntry = false;
  const v = {};
  for (const line of String(text).split("\n")) {
    const t = line.trim();
    if (t.startsWith("[")) { inEntry = t == "[Desktop Entry]"; continue; }
    if (!inEntry || !t || t.startsWith("#")) continue;
    const i = t.indexOf("=");
    if (i < 0) continue;
    const k = t.slice(0, i).trim();
    if (!(k in v)) v[k] = t.slice(i + 1).trim();
  }
  if ((v.Type || "Application") != "Application" || v.Hidden == "true" || v.NoDisplay == "true" || !v.Exec || !v.MimeType) return null;
  return { name: v.Name || "?", mimes: v.MimeType.split(";").map(x => x.trim().toLowerCase()).filter(Boolean), exec: v.Exec };
}

// ── what kind of file an attachment IS ───────────────────────────────────────────────────────
// Jim, 2026-12-13: "eumail opening an attachment was wrong about what the default for a filetype supposed
// to be". CAUSE: the kind was the one the SENDER's mail program wrote into the mail (Content-Type), which is
// often wrong or vague (a .csv sent as "application/vnd.ms-excel", a .md as "text/plain", a .heic as
// "application/octet-stream", Windows' "application/x-zip-compressed"). Thunderbird picks the default program
// by that label, remembers "always open with" under it, and our Open with list was read by it too; the file
// manager, asked about the very same file once saved, goes by the file. Now there is ONE answer, used by
// Thunderbird's own Open, its "how to open" question, what it remembers, and Open with: the system's kind
// for the file's NAME, and the sender's label only when the system knows nothing for that name.
const KEEP_KINDS = new Set(["message/rfc822", "text/x-moz-deleted"]);
const VAGUE_KINDS = new Set(["", "application/octet-stream", "application/unknown", "application/x-unknown", "binary/octet-stream", "application/x-download", "application/force-download"]);

/** [byExtension]: extension → the system's kind for it ("" when it knows none). Pure but for that. */
export function kindOf(name, declared, byExtension) {
  const said = String(declared || "").split(";")[0].trim().toLowerCase();
  if (KEEP_KINDS.has(said)) return said;
  const dot = String(name || "").lastIndexOf(".");
  const ext = dot > 0 ? String(name).slice(dot + 1).toLowerCase() : "";
  let known = "";
  if (ext && /^[a-z0-9_+-]{1,16}$/.test(ext)) { try { known = String(byExtension(ext) || "").toLowerCase(); } catch (e) {} }
  if (known && !VAGUE_KINDS.has(known)) return known;
  return said || "application/octet-stream";
}

function systemKindFor(ext) {
  try { return Cc["@mozilla.org/gio-service;1"].getService(Ci.nsIGIOService).getMimeTypeFromExtension(ext); } catch (e) {}
  try { return Cc["@mozilla.org/mime;1"].getService(Ci.nsIMIMEService).getTypeFromExtension(ext); } catch (e) {}
  return "";
}

/** The kind eumail opens [att] as (Thunderbird's AttachmentInfo, or anything with name + contentType). */
export function attachmentKind(att) { return kindOf(att && att.name, att && att.contentType, systemKindFor); }

/** Thunderbird's own Open, asked with the file's kind in place of the sender's label (put back after). */
function truthfulKinds() {
  const { AttachmentInfo } = ChromeUtils.importESModule("resource:///modules/AttachmentInfo.sys.mjs");
  const own = AttachmentInfo.prototype.open;
  if (typeof own != "function" || AttachmentInfo.prototype.eumailKinds) return;
  AttachmentInfo.prototype.eumailKinds = true;
  AttachmentInfo.prototype.open = async function (browsingContext) {
    if (!pref(P.trueKinds, true)) return own.call(this, browsingContext);
    const said = this.contentType;
    let real = said;
    try { real = attachmentKind(this); } catch (e) { report("attachment kind", e); }
    if (real == said) return own.call(this, browsingContext);
    this.contentType = real;
    try { return await own.call(this, browsingContext); } finally { this.contentType = said; }
  };
}

/** The programs for [mime], the system's default first: also when that default takes the kind only through a
 *  wider kind it names (a text editor that lists text/plain is the default for a .md), where it used to be
 *  left out and another program stood first as though it were the default. */
export async function appsFor(mime) {
  mime = (mime || "").toLowerCase();
  const group = mime.split("/")[0] + "/*";
  const all = await desktopApps();
  const apps = all.filter(a => a.mimes.includes(mime) || a.mimes.includes(group));
  let def = null;
  try { def = Cc["@mozilla.org/gio-service;1"].getService(Ci.nsIGIOService).getAppForMimeType(mime); } catch (e) {}
  const defId = def && def.id;
  if (defId) {
    if (!apps.some(a => a.id == defId)) { const d = all.find(a => a.id == defId); if (d) apps.push(d); }
    apps.sort((a, b) => (b.id == defId) - (a.id == defId));
  }
  return apps;
}

/** Saves [att] (Thunderbird's AttachmentInfo) to a private temporary file and opens it with [app]. */
export async function openWith(att, app) {
  const file = await att.setupTempFile(att.name || "attachment");
  await att.saveToFile(file.path, true);
  const gio = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  gio.initWithPath("/usr/bin/gio");
  const p = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
  if (gio.exists()) { p.init(gio); p.runAsync(["launch", app.path, file.path], 3); }
  else {
    const gl = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    gl.initWithPath("/usr/bin/gtk-launch");
    p.init(gl); p.runAsync([app.id.replace(/\.desktop$/, ""), file.path], 2);
  }
  return file;
}

function openWithMenu(win) {
  const doc = win.document;
  const ctx = doc.getElementById("attachmentItemContext");
  if (!ctx || doc.getElementById("eumailOpenWith")) return;
  const menu = el(doc, "menu", { id: "eumailOpenWith", label: "Open with" }, true);
  const popup = el(doc, "menupopup", {}, true);
  menu.appendChild(popup);
  const anchor = doc.getElementById("context-openAttachment");
  if (anchor) anchor.after(menu); else ctx.prepend(menu);
  const chosen = () => { const a = ctx.attachments || []; return a.length == 1 && a[0].hasFile ? a[0] : null; };
  ctx.addEventListener("popupshowing", e => {
    if (e.target != ctx) return;
    menu.hidden = !pref(P.openWith, true) || !chosen();
    if (!menu.hidden) desktopApps().catch(() => {});
  });
  popup.addEventListener("popupshowing", async e => {
    if (e.target != popup) return;
    const att = chosen();
    popup.replaceChildren();
    if (!att) return;
    const wait = el(doc, "menuitem", { label: "Looking…", disabled: "true" }, true);
    popup.appendChild(wait);
    let apps = [];
    try { apps = await appsFor(attachmentKind(att)); } catch (x) { report("open with", x); }
    popup.replaceChildren();
    for (const app of apps) {
      const m = el(doc, "menuitem", { label: app.name }, true);
      m.addEventListener("command", () => openWith(att, app).catch(x => report("open with", x)));
      popup.appendChild(m);
    }
    if (!apps.length) popup.appendChild(el(doc, "menuitem", { label: "No program here says it opens this kind of file", disabled: "true" }, true));
  });
  win.eumailOpenWith = { appsFor, openWith }; // for the tests
}
