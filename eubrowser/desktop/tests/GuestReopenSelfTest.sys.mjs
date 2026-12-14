/* Ctrl+Shift+T on a family app's tab (docs/SHARED_TABS.md §30) from inside a headless eubrowser, for
 * guest_reopen_test.py: a guest closed here and brought back by Firefox's own "reopen closed tab" is asked of its
 * owner again and works at its old place. The owner is the test's stand-in (a socket in the test's own runtime
 * folder). Never part of an install: the test lays it onto a COPY of the engine, with a temporary profile; nothing is
 * fetched from anywhere. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function until(fn, ms = 30000) {
  const end = Date.now() + ms;
  while (Date.now() < end) { try { const v = fn(); if (v) return v; } catch (e) {} await sleep(150); }
  return null;
}

async function run(win) {
  const out = {};
  const g = win.gBrowser;
  const guests = () => [...g.tabs].filter(t => t.getAttribute("eu-guest-owner") === "eufiles" && !t.closing);
  const live = id => guests().find(t => t.getAttribute("eu-guest-tab") === id && t.getAttribute("eu-guest-lease"));
  const says = t => { try { return t.linkedBrowser.contentDocument.getElementById("says").textContent; } catch (e) { return null; } };
  const openShown = t => { try { return !t.linkedBrowser.contentDocument.getElementById("open").hidden; } catch (e) { return null; } };

  // the stand-in eufiles hands two of its tabs over (the test offers them at the door once it is there)
  const docs = await until(() => live("t-docs"), 60000), gone = await until(() => live("t-gone"), 30000);
  if (!docs || !gone) return { error: "the guests never came: " + guests().map(t => t.getAttribute("eu-guest-tab")) };
  // each between two ordinary tabs: [first, docs, a, gone, b]
  const a = g.addTrustedTab("about:blank", { inBackground: true }), b = g.addTrustedTab("about:blank", { inBackground: true });
  g.moveTabTo(a, { tabIndex: g.tabs.indexOf(docs) + 1 });
  g.moveTabTo(b, { tabIndex: g.tabs.length - 1 });
  await sleep(300);
  const order = () => [...g.tabs].map(t => t === docs ? "docs" : t === gone ? "gone" : t === a ? "a" : t === b ? "b" : t.getAttribute("eu-guest-tab") || "-");
  out.before = order();
  const at = g.tabs.indexOf(docs), tabsBefore = g.tabs.length;

  // closed here, as its ✕ does; then Firefox's own reopen-closed-tab
  g.selectedTab = docs; await sleep(300);
  g.removeTab(docs); await sleep(800);
  out.closed = { tabs: g.tabs.length - tabsBefore, guest: !!guests().find(t => t.getAttribute("eu-guest-tab") === "t-docs") };
  win.SessionStore.undoCloseTab(win, 0);
  const back = await until(() => live("t-docs-again"), 30000);
  out.back = { came: !!back, at: back ? g.tabs.indexOf(back) === at : null, tabs: g.tabs.length - tabsBefore, chosen: !!back && g.selectedTab === back,
    guestsOfIt: guests().filter(t => /^t-docs/.test(t.getAttribute("eu-guest-tab"))).length };
  await sleep(600);
  out.back.says = back ? says(back) : null;
  out.back.openOffered = back ? openShown(back) : null;

  // one its owner cannot give again: the tab is back at its place, says so, and nothing else was opened
  const atGone = g.tabs.indexOf(gone), n = g.tabs.length;
  g.selectedTab = gone; await sleep(300);
  g.removeTab(gone); await sleep(800);
  win.SessionStore.undoCloseTab(win, 0);
  const dead = await until(() => guests().find(t => t.getAttribute("eu-guest-tab") === "t-gone"), 30000);
  await until(() => dead && openShown(dead) === true, 20000);
  out.cannot = { there: !!dead, at: dead ? g.tabs.indexOf(dead) === atGone : null, lease: dead ? !!dead.getAttribute("eu-guest-lease") : null, tabs: g.tabs.length - n,
    says: dead ? says(dead) : null, openOffered: dead ? openShown(dead) : null };
  out.after = [...g.tabs].map(t => t.getAttribute("eu-guest-tab") || "-");
  return out;
}
