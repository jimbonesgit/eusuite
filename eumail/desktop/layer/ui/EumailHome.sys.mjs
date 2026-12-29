/* THE FOLDER LIST AT A START (Jim, 2026-12-23: "eumail unified inbox is treating 475 spam messages like 475 unread
 * again … the home page with unified inbox each subinbox then whole other section with each separate inbox is riddled
 * with redundancy … the colour for first inbox being like identical to notif new message colour"). docs/EUMAIL.md §24.
 *
 * Three things, each with its own setting on eumail's settings page, each undone by switching it off:
 *
 * 1. FIGURES THAT ARE NEWS (`eumail.home.news`). A folded row's figure is Thunderbird's sum of every folder under
 *    it: an account with 1 unread mail and 475 in Spam said 476, in the amber of news. It now sums the folders that
 *    are not put aside (EumailHomeRules `news`): no spam, bin, drafts, sent, outbox, templates or archive, nor a Gmail
 *    account's copies (Important, Starred). A folder that is only NAMED Spam (the server flagged nothing) is spam
 *    here: its row takes the junk folder's plain figures and icon, it is left out of the sums, the Unread tile and
 *    the new-mail alert. Thunderbird's folder flags and the mail store are not touched.
 *
 * 2. EACH INBOX ONCE (`eumail.home.once`). Thunderbird's "Unified Folders" above "All Folders" listed every account
 *    twice (and each inbox three times once opened). Now one list: the one Inbox for every account at its head, then
 *    each account once, opening to its own folders (its Inbox first). Thunderbird's Unified Folders stay switched on
 *    underneath, below All Folders and out of sight: they are what keeps the one Inbox searching every account's
 *    inbox. The row at the head is a row of Thunderbird's own making for that same folder. `eumail.home.more` (the
 *    folder list's ⋯ menu, and the settings page) adds the other folders that go over every account under it:
 *    Drafts, Templates, Sent, Archives, Spam, Bin. Only the two sections eumail laid are arranged so; any other
 *    choice of Folder Modes is the person's and is left as Thunderbird shows it.
 *
 * 3. AN ACCOUNT IS NEVER AMBER, AND ITS COLOUR STAYS. An account is drawn (its icon, the bar on its mails in the one
 *    Inbox) in the colour the person gave it in Thunderbird's account settings, else in the one its address gives,
 *    by the rule the phone has too (EumailHomeRules `colourOf`). Once, at the first start of this eumail, every
 *    account was brought to its address's colour (`intoLine`, Jim 2026-12-28); nothing is moved after that.
 */
import { asideKind, news, colourOf, FLAGS } from "resource://eumail-ui/EumailHomeRules.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  MailServices: "resource:///modules/MailServices.sys.mjs",
  SmartMailboxUtils: "resource:///modules/SmartMailboxUtils.sys.mjs",
});

export const P = { news: "eumail.home.news", once: "eumail.home.once", more: "eumail.home.more" };
const DEFAULTS = { [P.news]: true, [P.once]: true, [P.more]: false };
const MESSENGER = "chrome://messenger/content/messenger.xhtml";
const MORE = "Drafts, sent, spam and bin of every account together";
let H = { report() {} };

const pref = name => Services.prefs.getBoolPref(name, DEFAULTS[name]);
const F = Ci.nsMsgFolderFlags;

/** The mail accounts' servers (not Local Folders, feeds or chat), in the accounts' order. */
const servers = () => lazy.MailServices.accounts.accounts.map(a => a.incomingServer).filter(s => s && !["none", "im", "rss"].includes(s.type) && !s.hidden);

/** A Gmail account's folders that hold copies of mail counted elsewhere: All Mail, Important and Starred. They are
 *  the folders right under Gmail's own "[Gmail]" (or "[Google Mail]") that are no special folder of the account. */
function gmailCopy(folder) {
  try {
    const p = folder.parent;
    return !!p && !p.isServer && /^\[(Gmail|Google Mail)\]$/i.test(p.name) && !(folder.flags & (F.SpecialUse & ~F.Archive));
  } catch (e) { return false; }
}

/** Why [folder] is put aside ("junk", "trash", "drafts", "sent", "outbox", "templates", "archive", "search",
 *  "copies"), or "" when what is unread in it is news. With the setting off: what Thunderbird's own flags say. */
export function aside(folder) {
  if (!folder || folder.isServer) return "";
  const kind = asideKind(folder.flags, pref(P.news) ? folder.name : "");
  return kind || (pref(P.news) && gmailCopy(folder) ? "copies" : "");
}

function node(folder) {
  let unread = 0, children = [];
  try { unread = folder.isServer ? 0 : folder.getNumUnread(false); } catch (e) {}
  try { children = folder.subFolders.map(node); } catch (e) {}
  // a folder put aside for a reason the rules cannot see from flags and name (a Gmail copy) is given the flag of one
  const flags = folder.isServer ? 0 : (aside(folder) == "copies" ? FLAGS.Archive : folder.flags);
  return { flags, name: folder.isServer ? "" : folder.name, unread, children };
}

/** What a FOLDED row of [folder] says: its own unread mail and that of the folders under it that are not put aside. */
export function figure(folder) { return news(node(folder)); }

const underAside = f => { try { for (let p = f.parent; p && !p.isServer; p = p.parent) if (aside(p)) return true; } catch (e) {} return false; };

/** Does the row of [folder] say "new mail"? As its figure: a folder put aside never does, and a FOLDED row does for
 *  its own new mail and that of the folders under it that are not put aside, never for a bin's or the spam's. */
export function fresh(folder, folded) {
  const own = f => { try { return !f.isServer && f.hasNewMessages; } catch (e) { return false; } };
  if (!folder.isServer && (aside(folder) || underAside(folder))) return false;
  if (own(folder)) return true;
  if (!folded) return false;
  const under = f => { let subs = []; try { subs = f.subFolders; } catch (e) {} return subs.some(c => !aside(c) && (own(c) || under(c))); };
  return under(folder);
}

/** The unread mail of every inbox there is. */
function inboxes() {
  let n = 0;
  for (const s of lazy.MailServices.accounts.allServers) {
    try { for (const f of s.rootFolder.getFoldersWithFlags(F.Inbox)) n += Math.max(0, f.getNumUnread(false)); } catch (e) {}
  }
  return n;
}
/** The rows at the head of the list say their figures again. */
function heads2(about) {
  for (const r of about.document.querySelectorAll("#folderTree li.eumail-head")) {
    try {
      const f = lazy.MailServices.folderLookup.getFolderForURL(r.uri);
      // only when it would change: the list is watched for changes, and saying the same again would never end
      if (f && (f.flags & F.Virtual) && (f.flags & F.Inbox) && r.unreadCount != inboxes()) r.updateUnreadMessageCount();
    } catch (e) { H.report("home", e); }
  }
}

// ── 1 · the rows' figures ─────────────────────────────────────────────────────────────────────────────────────────
function wrapRows(about) {
  const proto = about.customElements.get("folder-tree-row")?.prototype;
  const count = proto && Object.getOwnPropertyDescriptor(proto, "unreadCount");
  if (!count?.set || !count.get || typeof proto.setFolderTypeFromFolder != "function") { H.report("home", new Error("Thunderbird's folder rows have changed: figures are its own")); return false; }
  if (proto.eumailHome) return true;
  proto.eumailHome = true;
  Object.defineProperty(proto, "unreadCount", {
    configurable: true, enumerable: count.enumerable, get: count.get,
    set(value) {
      let n = value;
      try {
        // the one Inbox at the head of the list: every inbox's unread mail, counted here. Thunderbird keeps a figure
        // of its own for that saved search and it can stay behind (seen 2026-12-23: 10 with 9 unread, after an
        // account was taken away)
        if (this.eumailHead && this.uri) {
          const f = lazy.MailServices.folderLookup.getFolderForURL(this.uri);
          if (f && (f.flags & F.Virtual) && (f.flags & F.Inbox)) n = inboxes();
        } else
        if (pref(P.news) && this.uri && this.classList.contains("collapsed")) {
          const f = lazy.MailServices.folderLookup.getFolderForURL(this.uri);
          if (f && !(f.flags & F.Virtual)) n = figure(f);
        }
      } catch (e) { H.report("home", e); }
      count.set.call(this, n);
    },
  });
  // new mail: Thunderbird writes a row's name in the news colour when new mail came to the folder, or, folded, to
  // any folder under it. The same rule as the figure: not for what is put aside (seen 2026-12-23: an account's name
  // in amber for mail that had gone to its bin).
  const news = proto.updateNewMessages, set = proto.setFolder;
  if (typeof news == "function" && typeof set == "function") {
    proto.updateNewMessages = function (notified = false) {
      news.call(this, notified);
      try {
        if (!pref(P.news) || !this.uri) return;
        const f = lazy.MailServices.folderLookup.getFolderForURL(this.uri);
        if (!f || (f.flags & F.Virtual)) return;
        // [notified]: new mail is on the server and not here yet; changeNewMessages (below) says it only for news
        this.classList.toggle("new-messages", (!!notified && !(!f.isServer && aside(f))) || fresh(f, this.classList.contains("collapsed")));
      } catch (e) { H.report("home", e); }
    };
    proto.setFolder = function (...args) {
      const r = set.apply(this, args);
      try { this.updateNewMessages(); } catch (e) { H.report("home", e); }
      return r;
    };
  } else H.report("home", new Error("Thunderbird's folder rows have changed: the new-mail colour is its own"));
  const type = proto.setFolderTypeFromFolder;
  proto.setFolderTypeFromFolder = function (folder) {
    type.call(this, folder);
    // a folder only named Spam: the junk folder's icon and plain figures (eumail-chrome.css goes by this word)
    try {
      const kind = aside(folder);
      if (!this.dataset.folderType && kind == "junk") this.dataset.folderType = "junk";
      // every folder put aside says so: its name is never written in the colour of news (eumail-chrome.css)
      if (kind && kind != "search") this.dataset.eumailAside = kind; else delete this.dataset.eumailAside;
    } catch (e) { H.report("home", e); }
  };
  return true;
}

/** Every row said again (after the wrap, and when the setting changes). */
function refresh(about) {
  for (const row of about.document.querySelectorAll("#folderTree li[is='folder-tree-row']")) {
    try {
      if (!row.uri) continue;
      const f = lazy.MailServices.folderLookup.getFolderForURL(row.uri);
      if (!f) continue;
      if (!f.isServer) row.setFolderTypeFromFolder(f);
      row.unreadCount = f.getNumUnread(row.classList.contains("collapsed"));
      row.updateNewMessages();
    } catch (e) { H.report("home", e); }
  }
}

/** The folder list is told of new mail folder by folder, and passes it to the folded row above: not for what is put
 *  aside. Wrapped once per about:3pane. */
function wrapNews(about) {
  const fp = about.folderPane, theirs = fp?.changeNewMessages;
  if (typeof theirs != "function" || theirs.eumailHome) return;
  fp.changeNewMessages = function (folder, has) {
    let say = has;
    try { if (has && pref(P.news) && folder && !folder.isServer && (aside(folder) || underAside(folder))) say = false; } catch (e) { H.report("home", e); }
    return theirs.call(this, folder, say);
  };
  fp.changeNewMessages.eumailHome = true;
  const count = fp.changeUnreadCount;
  if (typeof count == "function") fp.changeUnreadCount = function (folder, ...rest) {
    const r = count.call(this, folder, ...rest);
    try { if (folder && (folder.flags & F.Inbox) && !(folder.flags & F.Virtual)) heads2(about); } catch (e) { H.report("home", e); }
    return r;
  };
}

/** The folder shown is one put aside (spam, a bin, drafts, sent, an archive, a Gmail copy; each account's or every
 *  account's together): its mails do not wear the spark of new mail in the mail list (eumail-chrome.css). */
function shown(about) {
  let on = false;
  try { const k = pref(P.news) && about.gFolder ? aside(about.gFolder) || (underAside(about.gFolder) ? "under" : "") : ""; on = !!k && k != "search"; } catch (e) { H.report("home", e); }
  about.document.documentElement.classList.toggle("eumail-shown-aside", on);
}

// ── 2 · each inbox once ───────────────────────────────────────────────────────────────────────────────────────────
const arranged = () => { try { return Services.xulStore.getValue(MESSENGER, "folderTree", "eumail-once") == "laid"; } catch (e) { return false; } };
const noteArranged = v => { try { if (v) Services.xulStore.setValue(MESSENGER, "folderTree", "eumail-once", "laid"); else Services.xulStore.removeValue(MESSENGER, "folderTree", "eumail-once"); } catch (e) {} };

/** The folders over every account that stand at the head of the list: the one Inbox, and with More the rest. */
function heads() {
  const out = [];
  try {
    const box = lazy.SmartMailboxUtils.getSmartMailbox();
    for (const t of lazy.SmartMailboxUtils.getFolderTypes()) {
      if (t.name != "Inbox" && !pref(P.more)) continue;
      const f = box.getSmartFolder(t.name);
      if (f) out.push(f);
    }
  } catch (e) { H.report("home", e); }
  return out;
}

/** "Spam of every account together" is Thunderbird's and holds the folders a mail service or Thunderbird MARKS as
 *  spam. A folder that is spam only by its name is not in it: the row says so when pointed at, naming each one. */
export function leftOut() {
  const out = [];
  for (const s of servers()) {
    try { for (const f of s.rootFolder.descendants) if (!(f.flags & F.Junk) && aside(f) == "junk") out.push(`${f.name} of ${s.prettyName}`); } catch (e) {}
  }
  return out;
}
function honest(about) {
  for (const r of about.document.querySelectorAll("#folderTree li.eumail-head")) {
    try {
      const f = lazy.MailServices.folderLookup.getFolderForURL(r.uri), c = r.querySelector(":scope > .container");
      if (!f || !c || !(f.flags & F.Junk)) continue;
      const out = leftOut();
      const say = out.length ? `Not in here: ${out.join(", ")}. The mail service does not mark ${out.length == 1 ? "it" : "them"} as spam, so ${out.length == 1 ? "it stays" : "they stay"} under ${out.length == 1 ? "its" : "their"} account.` : "";
      if ((c.getAttribute("title") || "") != say) { if (say) c.setAttribute("title", say); else c.removeAttribute("title"); }
    } catch (e) { H.report("home", e); }
  }
}

/** [row] chosen as a click would choose it (the tree's `selectedRow` alone only notes it). */
function choose(about, row) { const i = about.folderTree.rows.indexOf(row); if (i >= 0) about.folderTree.selectedIndex = i; }

/** Is the list arranged as one (for the settings page and the tests)? */
export const once = about => !!about?.document.documentElement.classList.contains("eumail-once");

/** The folder list of [about] put as the settings say. Safe to call at any time, as often as wanted. */
export function arrange(about) {
  const fp = about.folderPane;
  if (!fp || !fp._initialized) return;
  let modes = fp.activeModes;
  const two = () => modes.length == 2 && modes.includes("smart") && modes.includes("all");
  if (pref(P.once) && two() && modes[0] != "all") { fp.activeModes = ["all", "smart"]; noteArranged(true); modes = fp.activeModes; }
  // switched off: the two sections go back as eumail first laid them, if it was eumail that turned them round
  if (!pref(P.once) && two() && modes[0] == "all" && arranged()) { fp.activeModes = ["smart", "all"]; noteArranged(false); modes = fp.activeModes; }
  const on = pref(P.once) && two() && modes[0] == "all";
  about.document.documentElement.classList.toggle("eumail-once", on);
  const smart = fp._modes.smart?.container, list = fp._modes.all?.containerList;
  // the Unified Folders underneath: out of sight (eumail-chrome.css) and out of the keyboard's way
  if (smart) for (const row of smart.querySelectorAll("li")) if (row.classList.contains("unselectable") != on) row.classList.toggle("unselectable", on);
  if (!list) return;
  const want = on ? heads() : [], have = Array.from(list.children).filter(r => r.eumailHead);
  const same = have.length == want.length && want.every((f, i) => have[i].uri == f.URI && list.children[i] == have[i]);
  if (!same) {
    // rows that stay are kept as they are (the chosen one stays chosen); only what changed is made or taken away
    const chosen = about.folderTree.selectedRow;
    for (const r of have) if (!want.some(f => f.URI == r.uri)) r.remove();
    let before = list.firstElementChild;
    for (const f of want) {
      let row = have.find(r => r.uri == f.URI && r.isConnected);
      if (!row) {
        row = fp._createFolderRow("all", f);
        row.eumailHead = true;
        row.classList.add("eumail-head");
        delete row.dataset.serverKey;     // no account's: Thunderbird's ordering of the accounts' rows leaves it first
      }
      if (row == before) before = row.nextElementSibling; else list.insertBefore(row, before);
    }
    // the row that was chosen went (More switched off while Sent of every account was shown): the one Inbox
    if (chosen?.eumailHead && !chosen.isConnected) { const first = list.querySelector("li.eumail-head"); if (first) choose(about, first); }
  }
  heads2(about);
  honest(about);
  // what is shown is one of the rows now out of sight (the one Inbox of the section underneath): its row in the list
  const sel = about.folderTree.selectedRow;
  if (on && sel && smart?.contains(sel)) { const row = fp.getRowForFolder(sel.uri); if (row && row != sel) choose(about, row); }
}

function about3Panes() {
  const out = [];
  for (const w of Services.wm.getEnumerator("mail:3pane")) {
    for (const t of w.document.getElementById("tabmail")?.tabInfo || []) {
      const a = t.chromeBrowser?.contentWindow;
      if (a?.folderPane) out.push(a);
    }
  }
  return out;
}

/** The ⋯ menu at the head of the folder list: the one more thing. */
function menu(about) {
  const doc = about.document, pop = doc.getElementById("folderPaneMoreContext");
  if (!pop || doc.getElementById("eumailHomeMore")) return;
  const sep = doc.createXULElement("menuseparator"); sep.id = "eumailHomeMoreSep";
  const item = doc.createXULElement("menuitem");
  item.id = "eumailHomeMore"; item.setAttribute("type", "checkbox"); item.setAttribute("label", MORE);
  item.addEventListener("command", () => Services.prefs.setBoolPref(P.more, !pref(P.more)));
  pop.append(sep, item);
  pop.addEventListener("popupshowing", ev => {
    if (ev.target != pop) return;
    sep.hidden = item.hidden = !once(about);
    if (pref(P.more)) item.setAttribute("checked", "true"); else item.removeAttribute("checked");
  });
}

// ── 3 · the accounts' colours ─────────────────────────────────────────────────────────────────────────────────────
const KEPT = "eumail.home.colourOf", SWITCH = "eumail.home.colours", DONE = "eumail.home.coloursSet", QUIET = "light-dark(#5E544A, #CBBFB1)";
const treeProperties = () => ChromeUtils.importESModule("resource:///modules/FolderTreeProperties.sys.mjs").FolderTreeProperties;
/** The colour the person chose for [server] in Thunderbird's account settings ("#rrggbb"), or null. */
function chosen(server) {
  try {
    const c = treeProperties().getColor(server.rootFolder.URI);
    return /^#[0-9a-f]{6}$/i.test(String(c ?? "")) ? c : null;
  } catch (e) { H.report("home", e); return null; }
}
/** ONCE, at the first start of this eumail (Jim, 2026-12-28: "have existing accounts brought into line, then can
 *  customize from there… set once now"): every account's kept colour is let go, so each is drawn in the colour its
 *  address gives, the same as on the phone. DONE is the mark that it was done; with it set nothing here ever touches
 *  a colour again, and one the person chooses afterwards stands. The older eumail's note and switch go with it. */
function intoLine() {
  if (Services.prefs.getBoolPref(DONE, false)) return;
  try {
    const kept = treeProperties();
    for (const s of servers()) if (kept.getColor(s.rootFolder.URI)) kept.setColor(s.rootFolder.URI, undefined); // throws while Thunderbird's store is not read yet: tried again
    Services.prefs.clearUserPref(KEPT); Services.prefs.clearUserPref(SWITCH);
    Services.prefs.setBoolPref(DONE, true);
  } catch (e) { H.report("home", e); }
}
/** The style that draws each account in its own colour in [about], and never in amber. Rules, not inline values. */
/** The account's address, as the phone knows it: its default identity's. */
function address(server) {
  try { return lazy.MailServices.accounts.findAccountForServer(server)?.defaultIdentity?.email || ""; } catch (e) { return ""; }
}
export function colours(about) {
  const doc = about.document;
  let style = doc.getElementById("eumailAccountColours");
  if (!style) { style = doc.createElementNS("http://www.w3.org/1999/xhtml", "style"); style.id = "eumailAccountColours"; doc.documentElement.appendChild(style); }
  const esc = about.CSS.escape;
  intoLine();
  // an account's icon is never the amber of news: the account's own colour, else the one its address gives (as on the phone)
  let css = `#folderTree li[data-server-type] > .container > .icon { --icon-color: ${QUIET} !important; }\n`;
  servers().forEach(s => {
    const name = `--server-${esc(s.key)}-color`, own = chosen(s) || colourOf(address(s));
    css += `:root { ${name}: ${own || QUIET}${own ? " !important" : ""}; }\n`
      + `#folderTree li[data-server-type][data-server-key="${esc(s.key)}"] > .container > .icon { --icon-color: var(${name}) !important; }\n`;
  });
  if (style.textContent != css) style.textContent = css;
}

// ── the new-mail alert ────────────────────────────────────────────────────────────────────────────────────────────
/** Thunderbird alerts for new mail in any folder but the ones it knows by flag. A folder only named Spam is one too. */
function quietAlerts() {
  let M = null;
  try { ({ MailNotificationManager: M } = ChromeUtils.importESModule("resource:///modules/MailNotificationManager.sys.mjs")); } catch (e) { H.report("home", e); }
  const theirs = M?._getNewMsgKeysNotNotified;
  if (typeof theirs != "function") { H.report("home", new Error("Thunderbird's new-mail alert has changed: a folder named Spam may alert")); return; }
  if (theirs.eumailHome) return;
  const ours = function (folder) {
    try { if (pref(P.news) && aside(folder)) return []; } catch (e) { H.report("home", e); }
    return theirs.call(this, folder);
  };
  ours.eumailHome = true;
  M._getNewMsgKeysNotNotified = ours;
}

export function setup(helpers) {
  H = helpers;
  const d = Services.prefs.getDefaultBranch("");
  for (const [k, v] of Object.entries(DEFAULTS)) d.setBoolPref(k, v);
  quietAlerts();
  const each = fn => { for (const a of about3Panes()) try { fn(a); } catch (e) { H.report("home", e); } };
  Services.prefs.addObserver(P.news, () => { each(refresh); each(shown); });
  Services.prefs.addObserver(P.once, () => each(arrange));
  Services.prefs.addObserver(P.more, () => each(arrange));
  Services.obs.addObserver({ observe: () => each(colours) }, "server-color-changed");
  let timer = null;
  Services.prefs.addObserver("mail.accountmanager.accounts", () => {
    if (timer) return;
    timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    timer.initWithCallback(() => { timer = null; each(colours); each(arrange); }, 3500, Ci.nsITimer.TYPE_ONE_SHOT);
  });
}

/** Each about:3pane, once its folder list is there. */
export function attach(about) {
  if (about.eumailHome) return;
  about.eumailHome = true;
  let tries = 0;
  const go = () => {
    const fp = about.folderPane;
    if (!fp || !fp._initialized) { if (++tries < 80) about.setTimeout(go, 100); return; }
    try { wrapNews(about); if (wrapRows(about)) refresh(about); } catch (e) { H.report("home", e); }
    try { shown(about); about.addEventListener("folderURIChanged", () => { try { shown(about); } catch (e) { H.report("home", e); } }); } catch (e) { H.report("home", e); }
    try { colours(about); } catch (e) { H.report("home", e); }
    try { menu(about); } catch (e) { H.report("home", e); }
    try { arrange(about); } catch (e) { H.report("home", e); }
    // the sections change (Folder Modes, an account added, the list remade): arranged again, once things are still
    let soon = 0;
    const tree = about.document.getElementById("folderTree");
    if (tree) new about.MutationObserver(() => { if (!soon) soon = about.setTimeout(() => { soon = 0; try { arrange(about); } catch (e) { H.report("home", e); } }, 0); }).observe(tree, { childList: true, subtree: true });
  };
  go();
}
