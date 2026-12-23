/* ONE INBOX FOR EVERY ACCOUNT (Jim, 2026-12-21: "desktop eumail should have shared inbox view like mobile does, all
 * the accounts in sorted list"). docs/EUMAIL.md §21.
 *
 * Thunderbird's own mechanism, nothing of ours in the mail store: its folder pane's "Unified Folders" mode (the
 * "smart mailboxes" account, one saved search per kind over every account's folder of that kind). With two or more mail
 * accounts eumail lays that mode above "All Folders" ONCE per profile (noted beside Thunderbird's own note of the modes,
 * in its xulstore: folderTree's `eumail-unified`), so the one Inbox, sorted
 * by date as every folder is, stands at the head of the list and each account's own folders stay under it. From then on
 * the folder pane's own menu (⋯ › Folder Modes) is the person's: what they take away there stays away.
 *
 * FIRST THING SHOWN: at a start, where the first tab would open on an account's own Inbox (Thunderbird's start folder)
 * or on no folder at all, it opens on the one Inbox. A tab restored on any other folder is left there.
 *
 * `eumail.unified` (default true; eumail's settings, "One inbox for every account") false: the mode is taken away and
 * nothing is laid. The list's conversations (EumailThreads), newest first, the amber count (the inbox's alone:
 * eumail-chrome.css), search, the tiles and the composer's From (a reply is written from the account the mail came
 * to: Thunderbird's own getIdentityForHeader reads the mail's real folder) all go by the mail's own folder.
 */
import { arrange } from "resource://eumail-ui/EumailHome.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  MailServices: "resource:///modules/MailServices.sys.mjs",
  SmartMailboxUtils: "resource:///modules/SmartMailboxUtils.sys.mjs",
});

const PREF = "eumail.unified";
const MESSENGER = "chrome://messenger/content/messenger.xhtml";
let H = null;   // { report }

const wanted = () => Services.prefs.getBoolPref(PREF, true);
/** The mail accounts (not Local Folders, feeds or chat). */
export const accounts = () => lazy.MailServices.accounts.accounts.filter(a => { const s = a.incomingServer; return s && !["none", "im", "rss"].includes(s.type) && !s.hidden; }).length;
const laid = () => { try { return Services.xulStore.getValue(MESSENGER, "folderTree", "eumail-unified") == "laid"; } catch (e) { return false; } };
const noteLaid = () => Services.xulStore.setValue(MESSENGER, "folderTree", "eumail-unified", "laid");
const kept = () => { try { return Services.xulStore.getValue(MESSENGER, "folderTree", "mode").split(",").filter(Boolean); } catch (e) { return []; } };
/** Is the one inbox in the folder list now (for the settings page's switch)? Before it was ever laid: the setting. */
export const on = () => wanted() && (!laid() || kept().includes("smart"));

/** The one Inbox (Thunderbird's unified Inbox folder), or null. */
export function inbox() {
  try { return lazy.SmartMailboxUtils.getSmartMailbox().getSmartFolder("Inbox"); } catch (e) { return null; }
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

/** Unified Folders above the rest in [about]'s folder list ([show] true), or out of it. */
function mode(about, show) {
  const fp = about.folderPane, now = fp.activeModes;
  if (show == now.includes("smart")) return false;
  fp.activeModes = show ? ["smart", ...now] : now.filter(m => m != "smart");
  return true;
}

/** Once per profile, when there are two accounts or more: the mode is laid. true when it was laid just now. */
function layOnce(about) {
  if (!wanted() || laid() || accounts() < 2) return false;
  mode(about, true);
  for (const a of about3Panes()) if (a != about) try { mode(a, true); arrange(a); } catch (e) { H.report("unified", e); }
  noteLaid();
  return true;
}

/** The settings page's switch: on, the one inbox is in every folder list now and shown; off, it is taken out.
 *  With one account there is nothing to lay: the setting alone is kept, for when a second comes. */
export function set(v) {
  Services.prefs.setBoolPref(PREF, !!v);
  if (accounts() < 2) return;
  noteLaid();
  for (const a of about3Panes()) try { mode(a, !!v); arrange(a); } catch (e) { H.report("unified", e); }
  if (v) { const a = about3Panes()[0], f = inbox(); if (a && f) try { a.displayFolder(f.URI); } catch (e) { H.report("unified", e); } }
}

// Thunderbird's own start (its start folder, the tabs of the last run) is over: only then is the first tab looked at,
// or its start folder would be laid over what was shown here.
let startDone = null;
const afterStart = new Promise(r => { startDone = r; });

export function setup(helpers) {
  H = helpers;
  const done = () => { Services.obs.removeObserver(done, "mail-startup-done"); startDone(); };
  Services.obs.addObserver(done, "mail-startup-done");
  Services.prefs.getDefaultBranch("").setBoolPref(PREF, true);
  // an account added while eumail runs: the second one brings the one inbox into the list (what is shown stays)
  let timer = null;
  Services.prefs.addObserver("mail.accountmanager.accounts", () => {
    if (timer) return;
    timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    timer.initWithCallback(() => { timer = null; const a = about3Panes()[0]; if (a) try { if (layOnce(a)) arrange(a); } catch (e) { H.report("unified", e); } }, 3000, Ci.nsITimer.TYPE_ONE_SHOT);
  });
}

let greeted = false;   // the first tab of this run was looked at

/** Each about:3pane, once its folder list is there. */
export function attach(about) {
  if (about.eumailUnified) return;
  about.eumailUnified = true;
  const first = () => {
    // only the first tab of the first window, once a run: a tab the person opens later is theirs
    if (greeted) return false;
    const main = about.browsingContext?.topChromeWindow, tab = main?.document.getElementById("tabmail")?.tabInfo[0];
    if (tab?.chromeBrowser?.contentWindow != about) return false;
    greeted = true;
    return true;
  };
  let tries = 0;
  const go = () => {
    const fp = about.folderPane;
    if (!fp || !fp._initialized) { if (++tries < 80) about.setTimeout(go, 100); return; }
    try {
      layOnce(about);
      arrange(about);   // each inbox once (EumailHome): before the one Inbox is shown, so that its row is the one in sight
      if (!first() || !wanted() || !fp.activeModes.includes("smart") || accounts() < 2) return;
      const show = () => {
        const f = about.gFolder;
        const F = Ci.nsMsgFolderFlags;
        if (f && !f.isServer && !(f.getFlag(F.Inbox) && !f.getFlag(F.Virtual))) return;   // restored on a folder of the person's choosing
        if (about.gViewWrapper?.isSynthetic) return;                                        // a search's results
        const one = inbox();
        if (one && (!f || f.URI != one.URI)) about.displayFolder(one.URI);
      };
      afterStart.then(() => about.setTimeout(() => { try { show(); } catch (e) { H.report("unified", e); } }, 300));
    } catch (e) { H.report("unified", e); }
  };
  go();
}
