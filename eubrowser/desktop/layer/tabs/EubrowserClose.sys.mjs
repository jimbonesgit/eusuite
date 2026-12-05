/* CLOSING A WINDOW CLOSES WHAT IS IN IT (Jim, 2026-12-02: "change the default that a closed window of many tabs, if one
   of them is from another program, should close that program or at least the instance in the tab, not bring up separate
   window for that tab. so just closes everything that's in the window you hit x on"; docs/SHARED_TABS.md §25).

   eubrowser's window closed on purpose (its ✕, Ctrl+Shift+W, the last tab's close, the menu), or eubrowser quit (Ctrl+Q,
   the menus' Quit): everything in it closes exactly as each tab's ✕ would.

   - Firefox's own questions come first, untouched ("Close N tabs?", a page's "Leave page?"): its own `onclose`
     (WindowIsClosing) and its own `canQuitApplication`. Said no to, nothing of ours happens.
   - Another program's window in a tab (EubrowserWindows): asked to close as its own ✕ asks, one at a time, its tab chosen,
     and waited for; one asking something first ("save changes?") is waited for as long as it asks. All gone: the window
     closes (or eubrowser quits). One that stays (its question cancelled): nothing more closes, the window stays with that
     tab chosen. These are the only reason a close waits.
   - A family app's tab (EubrowserFamily: `back` with `close`; eumail on its own line, EubrowserTabs): closed in its app,
     which closes when that was all it had (eumail quits; a Java app as its last tab's ✕). eushell is told each is `ending`
     first, so nothing is seen on its way out.
   - Firefox's own session keeps the tabs as tabs (pinned come back as pinned tabs and wake their app there); nothing comes
     back as a window of its own.

   eubrowser crashing or killed says none of this: eushell gives every window back when eubrowser's window or line goes,
   and each owner's lease runs out (its own window again), as before. Drag a tab out, "Give the window back" or "Back to
   <app>" to keep something.

   Firefox's code is not changed: the window's `onclose` and `goQuitApplication` are wrapped at run time, each calling
   Firefox's own first. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { track, stillClosing, closeEumail, closeEumailIn, endingIn } from "resource://eubrowser-tabs/EubrowserTabs.sys.mjs";

function report(what, e) { console.error("eubrowser closing: " + what, e); }
const windowsMod = () => ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs");
const familyMod = () => ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs");
let quitting = false;

/** The other programs' windows held in [wins] (all when null) closed one by one; false as soon as one stays. */
async function closeFirst(wins) {
  for (const [, t] of windowsMod().heldIn(wins)) if (!(await windowsMod().closeAndWait(t))) return false;
  return true;
}

/**
 * [wins] (all when null) close now, on purpose: eushell hears at once, while they are still on screen, that the pages they
 * hold are ending, so nothing in them is seen at its own place on the way out (the closing words to the apps follow).
 */
function ending(wins) {
  try { endingIn(wins); } catch (e) { report("ending eumail", e); }
  try { familyMod().endingIn(wins); } catch (e) { report("ending guests", e); }
}

/**
 * What [wins] (all when null) hold is closed in its apps NOW, while the windows are still on screen and eubrowser still
 * runs: eushell told each page is ending, each owner told `back` with `close`, the answers waited for (2.5 s at most).
 * Said before the window goes or the quit starts: once Firefox is closing its windows, what it writes reaches the other
 * end only after they have gone (seen: eushell heard `ending` 7 ms after the window was gone, and eumail was shown).
 */
async function closeContents(wins) {
  ending(wins);
  const words = [];
  try { words.push(wins ? closeEumailIn(wins) : closeEumail()); } catch (e) { report("eumail", e); }
  try { words.push(familyMod().closeGuests(wins)); } catch (e) { report("guests", e); }
  try { words.push(windowsMod().endAll(wins)); } catch (e) { report("windows", e); }
  await Promise.race([Promise.all(words), new Promise(r => setTimeout(r, 2500))]);
}

/** Something of the family, or another program's window, is in [wins]: closing them has something to say. */
function holdsAny(wins) {
  try {
    if (windowsMod().heldIn(wins).length) return true;
    for (const w of wins) for (const t of w.gBrowser?.tabs || []) if (t.hasAttribute("eu-guest-lease") || t.getAttribute("eubrowser-eumail") === "true" || t.hasAttribute("eu-sub")) return true;
  } catch (e) { report("holds", e); }
  return false;
}

/** Asked again while waiting: the window waited for is asked to close again. */
function againIn(wins) {
  for (const [, t] of windowsMod().heldIn(wins)) if (t.hasAttribute("eu-window-closing")) windowsMod().closeAndWait(t).catch(e => report("again", e));
}

/** Where a Quit came from, as Firefox's own goQuitApplication tells it (its quit-source count). */
function sourceOf(event) {
  if (event?.ctrlKey) return "shortcut";
  const id = event?.sourceEvent?.target?.id || "";
  return id.startsWith("menu_") ? "menuitem" : id.startsWith("appMenu") ? "appmenu" : "OS";
}

function onWindow(win) {
  if (win.__euCloseWrapped) return;
  win.__euCloseWrapped = true;
  const firefoxClose = win.onclose;
  win.onclose = function (ev) {
    // already closing what it holds: the window it waits for is asked again (a second press of its own ✕)
    if (win.__euClosing) { againIn([win]); return false; }
    const go = typeof firefoxClose === "function" ? firefoxClose.call(win, ev) : true;
    if (go === false) return false;
    if (!holdsAny([win])) return go;
    win.__euClosing = true;
    // (window.close() from script never asks onclose again: Firefox's own questions are not asked twice)
    (async () => (await closeFirst([win])) && (await closeContents([win]), true))()
      .then(ok => { win.__euClosing = false; if (ok) win.close(); }, e => { win.__euClosing = false; report("close", e); win.close(); });
    return false;
  };
  const firefoxQuit = win.goQuitApplication;
  if (typeof firefoxQuit === "function") {
    win.goQuitApplication = function (event) {
      if (quitting) { againIn(null); return false; }
      const wins = [...Services.wm.getEnumerator("navigator:browser")].filter(w => !w.closed && w.gBrowser);
      if (!holdsAny(wins)) return firefoxQuit.call(win, event);
      // Firefox's own questions first, exactly as its own Quit asks them; then the windows held, what is in the windows,
      // then the quit itself
      if (!win.canQuitApplication(undefined, sourceOf(event))) return false;
      quitting = true;
      (async () => (await closeFirst(null)) && (await closeContents(null), true))()
        .then(ok => { quitting = false; if (ok) Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit); }, e => { quitting = false; report("quit", e); });
      return true;
    };
  }
  // the window has gone (by any way, also one that never asked onclose): the family's tabs in it close in their apps, and a
  // window still held is said `ending` and asked to close (eushell keeps it out of sight while it closes, shows its question)
  win.addEventListener("unload", () => {
    if (Services.startup.shuttingDown) return;
    try { track(familyMod().closeGuests([win])); } catch (e) { report("guests", e); }
    try { track(windowsMod().endAll([win])); } catch (e) { report("windows", e); }
  }, { once: true });
}

let started = false;
export function init() {
  if (started) return;
  started = true;
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { report("window", e); } }, "browser-delayed-startup-finished");
  // eubrowser quitting (every way): the same, and what is on its way waited for a moment, so it is said before eubrowser ends
  Services.obs.addObserver(() => {
    ending(null);
    try { closeEumail(); } catch (e) { report("eumail", e); }
    try { track(familyMod().closeGuests(null)); } catch (e) { report("guests", e); }
    try { track(windowsMod().endAll(null)); } catch (e) { report("windows", e); }
    const until = Date.now() + 2500;
    setTimeout(() => {}, 2600);   // something to wake the loop if nothing else does
    try { Services.tm.spinEventLoopUntil("eubrowser: closing what its windows held", () => !stillClosing() || Date.now() > until); } catch (e) { report("waiting", e); }
  }, "quit-application-granted");
}
