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
 * 3. ACCOUNT COLOURS CLEAR OF AMBER (`eumail.home.colours`). An account whose colour was never chosen takes one of
 *    EumailHomeRules' eight (the bar on each mail of the one Inbox, the account's icon). Which one is kept with the
 *    account's own key in `eumail.home.colourOf`, so taking an account away leaves the others their colours.
 *    Thunderbird's account settings are not written: a colour chosen there is kept by Thunderbird and wins.
 */
import { asideKind, news, accountColour, assign, FLAGS } from "resource://eumail-ui/EumailHomeRules.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  MailServices: "resource:///modules/MailServices.sys.mjs",
  SmartMailboxUtils: "resource:///modules/SmartMailboxUtils.sys.mjs",
});

export const P = { news: "eumail.home.news", once: "eumail.home.once", more: "eumail.home.more", colours: "eumail.home.colours" };
const DEFAULTS = { [P.news]: true, [P.once]: true, [P.more]: false, [P.colours]: true };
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
        if (pref(P.news) && this.uri && this.classList.contains("collapsed")) {
          const f = lazy.MailServices.folderLookup.getFolderForURL(this.uri);
          if (f && !(f.flags & F.Virtual)) n = figure(f);
        }
      } catch (e) { H.report("home", e); }
      count.set.call(this, n);
    },
  });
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
    } catch (e) { H.report("home", e); }
  }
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
const KEPT = "eumail.home.colourOf";
/** Which colour each of the accounts [keys] has (EumailHomeRules `assign`), kept whenever it changed. */
function given(keys) {
  let kept = {}, text = "";
  try { text = Services.prefs.getStringPref(KEPT, ""); kept = JSON.parse(text || "{}") || {}; } catch (e) { kept = {}; }
  const now = assign(kept, keys), said = JSON.stringify(now);
  if (said != text) try { Services.prefs.setStringPref(KEPT, said); } catch (e) { H.report("home", e); }
  return now;
}
/** The style that gives each account its colour in [about]. Rules, not inline values: the colour a person chose is
 *  set by Thunderbird on the document itself and so comes first. */
export function colours(about) {
  const doc = about.document;
  let style = doc.getElementById("eumailAccountColours");
  if (!style) { style = doc.createElementNS("http://www.w3.org/1999/xhtml", "style"); style.id = "eumailAccountColours"; doc.documentElement.appendChild(style); }
  const esc = about.CSS.escape;
  // an account's icon is never the amber of news: the account's colour, or the folders' quiet tone
  let css = "#folderTree li[data-server-type] > .container > .icon { --icon-color: light-dark(#5E544A, #CBBFB1) !important; }\n";
  if (pref(P.colours)) {
    const which = given(servers().map(s => s.key));
    servers().forEach(s => {
      const [light, dark] = accountColour(which[s.key]), name = `--server-${esc(s.key)}-color`;
      css += `:root { ${name}: light-dark(${light}, ${dark}); }\n`
        + `#folderTree li[data-server-type][data-server-key="${esc(s.key)}"] > .container > .icon { --icon-color: var(${name}) !important; }\n`;
    });
  }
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
  Services.prefs.addObserver(P.news, () => each(refresh));
  Services.prefs.addObserver(P.once, () => each(arrange));
  Services.prefs.addObserver(P.more, () => each(arrange));
  Services.prefs.addObserver(P.colours, () => each(colours));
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
    try { if (wrapRows(about)) refresh(about); } catch (e) { H.report("home", e); }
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
