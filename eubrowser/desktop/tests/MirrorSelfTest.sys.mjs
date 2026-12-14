/* Looks at the family's mirror (EubrowserTabs `mirror`: an owner's own tabs as tabs here) from inside a headless
 * eubrowser, for mirror_test.py. Never part of an install: the test lays it onto a COPY of the engine. The profile is
 * a temporary one of the test's own; nothing is fetched from anywhere. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { mirror, away } from "resource://eubrowser-tabs/EubrowserTabs.sys.mjs";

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

async function run(win) {
  const out = {};
  const g = win.gBrowser;
  const tab = (url = "about:blank") => g.addTrustedTab(url, { inBackground: true });
  const sub = (t, id) => { t.setAttribute("eu-sub", id); return t; };
  // as EubrowserTabs' own mirror of eumail removes: a tab AWAY on another page only stops standing for the owner's tab
  const how = { make: () => null, title() {}, remove(t) { if (away(t)) t.removeAttribute("eu-sub"); else g.removeTab(t); } };
  const first = g.selectedTab;

  // what Firefox does by itself (the premise): the tab in view removed, the one to its RIGHT is chosen
  {
    const a = tab(), b = tab(), site = tab();
    g.selectedTab = b; await sleep(200);
    g.removeTab(b); await sleep(200);
    out.firefoxAlone = g.selectedTab === site ? "right" : g.selectedTab === a ? "left" : "other";
    g.removeTab(a); g.removeTab(site);
  }

  // the owner had two tabs (a, b), b in view here with a site to its right; the owner closed b: its tab a is in view
  {
    const a = sub(tab(), "a"), b = sub(tab(), "b"), site = tab();
    g.selectedTab = b; await sleep(200);
    const open = mirror([a, b], [{ id: "a", title: "A", on: true, fixed: true }], how);
    await sleep(300);
    out.ownerClosedOpen = { chosen: g.selectedTab === a ? "owner's" : g.selectedTab === site ? "the site" : "other", returned: open === a, bGone: !b.isConnected || b.closing, siteKept: site.isConnected };
    g.removeTab(a); g.removeTab(site);
  }

  // the tab in view is not the one that goes: the tab in view stays
  {
    const a = sub(tab(), "a"), b = sub(tab(), "b"), site = tab();
    g.selectedTab = site; await sleep(200);
    mirror([a, b], [{ id: "a", title: "A", on: true, fixed: true }], how);
    await sleep(300);
    out.otherInView = g.selectedTab === site && (!b.isConnected || b.closing);
    g.removeTab(a); g.removeTab(site);
  }

  // the left-over member is AWAY on another page and in view: it stays, in view, only let go
  {
    const a = sub(tab(), "a"), b = sub(tab("data:text/html,elsewhere"), "b");
    for (let i = 0; i < 100 && !away(b); i++) await sleep(100);
    g.selectedTab = b; await sleep(200);
    mirror([a, b], [{ id: "a", title: "A", on: true, fixed: true }], how);
    await sleep(300);
    out.awayStays = { away: away(b), inView: g.selectedTab === b, there: b.isConnected && !b.closing, letGo: !b.hasAttribute("eu-sub") };
    g.removeTab(a); g.removeTab(b);
  }
  g.selectedTab = first;
  return out;
}
