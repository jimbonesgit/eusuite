/* Looks at eubrowser's own new tab from inside a headless eubrowser, for
 * newtab_browser_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { PAGE, liveCount } from "resource://eubrowser-newtab/EubrowserNewtab.sys.mjs";
import { AboutNewTab } from "resource:///modules/AboutNewTab.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 15000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(
      r => finish(resultPath, r),
      e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

/** What the page shows, read from inside it (a frame script: the test's only look at the page). */
function look(browser) {
  return new Promise(resolve => {
    const mm = browser.messageManager;
    const got = m => { mm.removeMessageListener("eubrowser-newtab-test", got); resolve(m.data); };
    mm.addMessageListener("eubrowser-newtab-test", got);
    mm.loadFrameScript("data:," + encodeURIComponent(
      'const d = content.document; sendAsyncMessage("eubrowser-newtab-test", {' +
      ' tiles: [...d.querySelectorAll(".tile")].map(t => t.dataset.id), shortcuts: d.querySelectorAll(".shortcut").length,' +
      ' title: d.title, bar: !!d.querySelector("#bar:not([hidden])") });'), false);
    setTimeout(() => resolve(null), 5000);
  });
}

async function run(win) {
  const out = {};
  out.on = Services.prefs.getBoolPref("eubrowser.newtab.grid", false);
  out.page = PAGE;
  out.newTabURL = AboutNewTab.newTabURL;
  out.windowNewTabURL = win.BROWSER_NEW_TAB_URL;
  out.homeDefault = Services.prefs.getDefaultBranch("").getStringPref("browser.startup.homepage", "");

  // Let the window finish starting first. A fresh profile opens a first-run
  // dialog over the window a moment AFTER it reports ready; a tab opened
  // before it is closed either loses the address bar's focus to the page
  // (Firefox's own about:newtab did too) or is not brought to the front at
  // all. A real profile has no such dialog.
  await sleep(3000);
  out.dialogOpen = !!win.gDialogBox?.isOpen;
  for (let i = 0; i < 20 && win.gDialogBox?.isOpen; i++) { win.gDialogBox.dialog?.close(); await sleep(250); }
  out.windowState = [win.windowState, win.document.visibilityState, Services.focus.activeWindow === win, win.document.documentElement.getAttribute("sizemode")];
  out.focusBefore = win.document.activeElement?.localName + "#" + (win.document.activeElement?.id || "");
  // A new tab, opened as Ctrl+T opens it.
  win.BrowserCommands.openTab();
  let browser;
  try {
    await waitFor("the new tab", () => {
      browser = win.gBrowser.selectedBrowser;
      return browser.currentURI.spec === win.BROWSER_NEW_TAB_URL && !browser.webProgress?.isLoadingDocument;
    });
  } catch (e) {
    throw new Error(e.message + ": tabs " + JSON.stringify(win.gBrowser.tabs.map(t => [t.linkedBrowser.currentURI.spec, t.selected, !!t.linkedBrowser.webProgress?.isLoadingDocument])));
  }
  await sleep(1500);
  out.loaded = browser.currentURI.spec;
  out.remoteType = browser.remoteType;
  out.principal = browser.contentPrincipal.origin;
  out.urlbarValue = win.gURLBar.value;
  out.urlbarFocused = win.gURLBar.focused;
  // Where the typing goes, whether or not the window itself is the active one
  // (a headless window may never be): the element that holds focus in it.
  out.urlbarHoldsFocus = win.document.activeElement === win.gURLBar.inputField;
  out.windowActive = Services.focus.activeWindow === win;
  out.focusedTag = win.document.activeElement?.localName + "#" + (win.document.activeElement?.id || "");
  out.tabTitle = win.gBrowser.selectedTab.label;
  out.live = liveCount();
  if (out.on) {
    out.seen = await look(browser);
    // Shortcuts come when Firefox has gathered them, which on a start can be after the page drew.
    for (let i = 0; i < 16 && out.seen && !out.seen.shortcuts; i++) { await sleep(500); out.seen = await look(browser); }
  }
  out.firefoxShortcuts = AboutNewTab.getTopSites().filter(s => s && s.url).length;

  // A private window keeps Firefox's own page.
  const priv = win.OpenBrowserWindow({ private: true });
  await waitFor("the private window", () => priv.gBrowser && priv.BROWSER_NEW_TAB_URL);
  out.privateNewTabURL = priv.BROWSER_NEW_TAB_URL;
  priv.close();
  return out;
}
