/* eubrowser's own three actions inside the browser (Jim, 2026-11-21: "findable inside the
 * browser's own menu"). Until now they were only on the launcher icon's right-click
 * (eubrowser.desktop), where they stay:
 *
 *   eubrowser options…          the window of switches (launcher --options)
 *   Bring over from Firefox…    the carry-over (launcher --carry-over). It can only copy while
 *                               eubrowser is closed, so from inside it asks, closes eubrowser,
 *                               and the launcher asks the carry-over's own question and opens
 *                               eubrowser again.
 *   Add an ad blocker…          the add-on's page, in a new tab
 *   TV remote…                  the TV's remote (layer/tabs/EubrowserTv.sys.mjs)
 *   Find an archived version    the Wayback Machine's newest copy of the page (EubrowserArchive.sys.mjs, under
 *                               "Translate page…")
 *
 * Where: the app menu (≡), right under Settings; and the menu bar's Tools menu (Alt), at its end.
 * Laid like the eusafe module: loaded by eubrowser.cfg from beside the engine; Firefox's own
 * files are untouched. Only in eubrowser's own windows: the launcher names itself in
 * EUBROWSER_LAUNCHER, which eumessages' unseen instance never sets, so it gets no menu.
 */

const ADDON_PAGE = "https://addons.mozilla.org/firefox/addon/ublock-origin/";

// [id, label, what it does] — the ids are ours, prefixed so they never meet Firefox's.
const ITEMS = [
  ["options", "eubrowser options…", "Every eubrowser switch, in one window"],
  ["carry-over", "Bring over from Firefox…", "Copy your Firefox bookmarks, logins, extensions and settings into eubrowser"],
  ["ad-blocker", "Add an ad blocker…", "Opens the add-on's page in a new tab"],
  ["tv", "TV remote…", "Find your TV, play a YouTube video on it, and control it from here"],
  ["open-on-phone", "Open on phone", "Opens this page on your phone, through eusync's Nearby (docs/DEVICE_LINK.md)"],
];

let started = false;

function launcher() {
  const path = Services.env.get("EUBROWSER_LAUNCHER");
  if (!path) return null;
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  try { f.initWithPath(path); } catch (e) { return null; }
  return f.exists() ? f : null;
}

function run(file, args) {
  const p = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
  p.init(file);
  p.run(false, args, args.length);
}

/** Called once by eubrowser.cfg, which has already mapped resource://eubrowser-menu/ to this folder. */
export function init() {
  if (started) return;
  started = true;
  if (!launcher()) return; // not started by eubrowser's launcher (eumessages' instance): no menu
  // "Translate to" filled with the person's own language (its own file beside this one)
  try { ChromeUtils.importESModule("resource://eubrowser-menu/EubrowserTranslate.sys.mjs").init(); } catch (e) { console.error("eubrowser translate: not started", e); }
  // a site translated once stays translated, in every tab (its own file beside this one)
  try { ChromeUtils.importESModule("resource://eubrowser-menu/EubrowserTranslateSites.sys.mjs").init(); } catch (e) { console.error("eubrowser translate: whole sites not started", e); }
  // "Find an archived version", under "Translate page…" (its own file beside this one)
  try { ChromeUtils.importESModule("resource://eubrowser-menu/EubrowserArchive.sys.mjs").init(); } catch (e) { console.error("eubrowser archive: not started", e); }
  // cookie boxes refused (its own files beside this one; on unless "Leave cookie boxes to me")
  try { ChromeUtils.importESModule("resource://eubrowser-menu/EubrowserCookies.sys.mjs").init(); } catch (e) { console.error("eubrowser cookies: not started", e); }
  Services.obs.addObserver(win => {
    try { onWindow(win); } catch (e) { console.error("eubrowser menu: window setup failed", e); }
  }, "browser-delayed-startup-finished");
}

function onWindow(win) {
  if (!win.gBrowser) return;
  const doc = win.document;

  // The app menu. Its view lives in a template until first opened; PanelMultiView finds the node
  // either way, and our buttons travel with the view wherever Firefox moves it.
  const settings = win.PanelMultiView?.getViewNode(doc, "appMenu-settings-button");
  if (settings && !settings.parentNode.querySelector("#eubrowser-appmenu-options")) {
    let after = settings;
    for (const [id, label, tip] of ITEMS) {
      const b = doc.createXULElement("toolbarbutton");
      b.id = "eubrowser-appmenu-" + id;
      b.className = "subviewbutton";
      b.setAttribute("label", label);
      b.setAttribute("tooltiptext", tip);
      after.after(b);
      after = b;
    }
  }

  // The menu bar's Tools menu.
  const tools = doc.getElementById("menu_ToolsPopup");
  if (tools && !doc.getElementById("eubrowser-tools-options")) {
    tools.appendChild(doc.createXULElement("menuseparator"));
    for (const [id, label, tip] of ITEMS) {
      const m = doc.createXULElement("menuitem");
      m.id = "eubrowser-tools-" + id;
      m.setAttribute("label", label);
      m.setAttribute("tooltiptext", tip);
      tools.appendChild(m);
    }
  }

  // One listener for both menus, by id: survives the app menu's view being moved or re-made.
  win.addEventListener("command", e => {
    const id = e.target?.id || "";
    const m = /^eubrowser-(?:appmenu|tools)-(.+)$/.exec(id);
    if (!m) return;
    try { act(win, m[1]); } catch (err) { console.error("eubrowser menu:", err); }
  });
}

function act(win, what) {
  const file = launcher();
  if (what === "ad-blocker") {
    win.openTrustedLinkIn(ADDON_PAGE, "tab");
  } else if (what === "options" && file) {
    run(file, ["--options"]);
  } else if (what === "carry-over" && file) {
    carryOver(win, file);
  } else if (what === "tv") {
    ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserTv.sys.mjs").open(win);
  } else if (what === "open-on-phone") {
    openOnPhone(win);
  }
}

/* "Open on phone": the page in front, handed to eusync's Nearby on this computer (its family socket,
 * `linkSend` on the `open` channel); the phone shows it as a notification that opens it in the person's
 * own browser there. eusync says why when it can't (Nearby off, the phone not linked, the switch off). */
async function openOnPhone(win) {
  const url = win.gBrowser.currentURI?.spec || "";
  const title = win.gBrowser.selectedBrowser?.contentTitle || "";
  let why = "";
  if (!/^https?:\/\//i.test(url)) why = "Only web pages can be opened on the phone.";
  else {
    try {
      const { Nearby } = ChromeUtils.importESModule("resource://eubrowser-eulock/EulockFill.sys.mjs");
      const r = await Nearby.ask({ op: "linkSend", ch: "open", frame: { ch: "open", url, title } });
      if (!r.ok) why = r.why || (r.error === "unreachable" || r.error === "timeout"
        ? "eusync isn't running on this computer. Nearby lives in eusync › Settings › Nearby."
        : "It could not be sent.");
    } catch (e) {
      console.error("eubrowser: open on phone", e);
      why = "It could not be sent.";
    }
  }
  if (why) Services.prompt.alert(win, "Open on phone", why);
}

function carryOver(win, file) {
  const ps = Services.prompt;
  const flags = ps.BUTTON_POS_0 * ps.BUTTON_TITLE_IS_STRING + ps.BUTTON_POS_1 * ps.BUTTON_TITLE_CANCEL
    + ps.BUTTON_POS_1_DEFAULT;
  const choice = ps.confirmEx(win, "Bring over from Firefox",
    "Firefox's bookmarks, history, logins, extensions and settings can only be copied while eubrowser is closed.\n\n"
    + "eubrowser will close, ask you what to bring over, then open again.",
    flags, "Close and continue", null, null, null, {});
  if (choice !== 0) return;
  // A small waiter outlives this process: once eubrowser has really gone (its process ended), it
  // runs the launcher's carry-over, which asks, copies and starts eubrowser again. If closing is
  // called off (a "close tabs?" question answered Cancel), it gives up after a minute, silently.
  const sh = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  sh.initWithPath("/bin/sh");
  run(sh, ["-c",
    'i=0; while [ -d "/proc/$1" ] && [ "$i" -lt 120 ]; do sleep 0.5; i=$((i+1)); done; '
    + '[ -d "/proc/$1" ] || exec "$2" --carry-over',
    "eubrowser-carry-over", String(Services.appinfo.processID), file.path]);
  Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit);
}
