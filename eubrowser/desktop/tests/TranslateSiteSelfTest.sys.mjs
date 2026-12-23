/* Walks a few made-up sites inside a headless eubrowser and notes which pages are asked to be translated, for
 * translate_site_test.py. Never part of an install. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { TranslationsParent } from "resource://gre/actors/TranslationsParent.sys.mjs";
import { standInModels } from "resource://eubrowser-menu/TranslateModelsStandIn.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
const PORT = Services.env.get("EUBROWSER_TEST_PORT");
const at = (host, path) => `http://${host}:${PORT}${path}`;
const SITE = "www.gasthof.example";
const triggeringPrincipal = Services.scriptSecurityManager.getSystemPrincipal();
let offers = [];

async function waitFor(what, cond, ms = 20000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const r = {};
    run(win, r).catch(e => { r.error = String(e) + "\n" + (e.stack || ""); }).then(async () => {
      await IOUtils.writeJSON(resultPath, r);
      Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
    });
  }, "browser-delayed-startup-finished");
}

const actorOf = b => b.browsingContext.currentWindowGlobal.getActor("Translations");
/** The pair the page in `b` is being translated with, once it has had the time to be. */
async function pairOn(b, url, ms = 2500) {
  await waitFor("the page " + url, () => (url instanceof RegExp ? url.test(b.currentURI.spec) : b.currentURI.spec === url) && !b.webProgress?.isLoadingDocument && actorOf(b).languageState?.detectedLanguages);
  await sleep(ms);
  const p = actorOf(b).languageState.requestedLanguagePair;
  return p ? [p.sourceLanguage, p.targetLanguage] : null;
}
const click = (b, id) => b.browsingContext.currentWindowGlobal.getActor("EuTestHand").sendAsyncMessage("click", id);

async function run(win, r) {
  ChromeUtils.registerWindowActor("EuTestHand", { child: { esModuleURI: "resource://eubrowser-menu/TranslateSiteHandChild.sys.mjs" }, safeForUntrustedWebProcess: true, matches: ["http://*/*"] });
  r.languages = await standInModels(); // Firefox would ask Mozilla for them
  TranslationsParent.requestTranslationsPort = async () => new win.MessageChannel().port1; // no engine here
  TranslationsParent.testAutomaticPopup = true;
  const { gBrowser } = win;
  win.addEventListener("TranslationsParent:OfferTranslation", e => offers.push(e.target.currentURI?.spec || "?")); // what gets through
  const tabTo = (url, w = win) => { const t = w.gBrowser.addTab(url, { triggeringPrincipal }); w.gBrowser.selectedTab = t; return t.linkedBrowser; };
  const person = (b, from, to) => actorOf(b).translate({ sourceLanguage: from, targetLanguage: to }, false); // as the panel's button

  const b = tabTo(at(SITE, "/de"));
  await pairOn(b, at(SITE, "/de"), 1000);
  await person(b, "de", "en");
  r.person = await pairOn(b, at(SITE, "/de"), 500);
  offers = [];
  click(b, "l0");
  r.next = await pairOn(b, at(SITE, "/de2"));

  // as the page's menu does it: a tab behind this one, never looked at
  const back = gBrowser.addTab(at(SITE, "/de3"), { triggeringPrincipal, inBackground: true, relatedToCurrent: true });
  r.background = await pairOn(back.linkedBrowser, at(SITE, "/de3"));
  if (gBrowser.selectedTab === back) throw new Error("the background tab came forward");

  r.subdomain = await pairOn(tabTo(at("zimmer.gasthof.example", "/de")), at("zimmer.gasthof.example", "/de"));
  r.untold = await pairOn(tabTo(at(SITE, "/leer")), at(SITE, "/leer"));
  r.french = await pairOn(tabTo(at(SITE, "/fr")), at(SITE, "/fr"));
  r.english = await pairOn(tabTo(at(SITE, "/en")), at(SITE, "/en"));

  gBrowser.selectedTab = gBrowser.getTabForBrowser(b);
  click(b, "l1");
  r.neighbour = await pairOn(b, at("nachbar.example", "/de"));
  b.goBack(); await pairOn(b, at(SITE, "/de2"), 500);
  const tabs = gBrowser.tabs.length;
  click(b, "l3");
  await waitFor("the new tab", () => gBrowser.tabs.length > tabs);
  r.neighbour_hidden = await pairOn(gBrowser.selectedBrowser, at("nachbar.example", "/de-hidden"));
  r.neighbour_typed = await pairOn(tabTo(at("nachbar.example", "/de")), at("nachbar.example", "/de"));
  gBrowser.selectedTab = gBrowser.getTabForBrowser(b);
  click(b, "l2");
  r.foreign = await pairOn(b, at("voisin.example", "/fr"));
  b.goBack(); await pairOn(b, at(SITE, "/de2"));
  r.offered = offers.filter(u => u.includes("gasthof")); // (another site, in a foreign language, may be offered)

  actorOf(b).restorePage();
  await sleep(1000);
  r.restored = await pairOn(b, at(SITE, "/de2"));
  r.after_restore = await pairOn(tabTo(at(SITE, "/de4")), at(SITE, "/de4"));

  const w = tabTo(at("wrong.example", "/wrong"));
  r.misnamed_before = await pairOn(w, at("wrong.example", "/wrong"), 1000);
  await person(w, "de", "en");
  r.misnamed_after = await pairOn(tabTo(at("wrong.example", "/wrong2")), at("wrong.example", "/wrong2"));

  const pw = win.OpenBrowserWindow({ private: true });
  await waitFor("a private window", () => pw.gBrowserInit?.delayedStartupFinished);
  const p1 = tabTo(at("nachbar.example", "/de"), pw);
  await pairOn(p1, at("nachbar.example", "/de"), 1000);
  await person(p1, "de", "en");
  r.private = await pairOn(tabTo(at("nachbar.example", "/de5"), pw), at("nachbar.example", "/de5"));
  r.list = Services.prefs.getStringPref("eubrowser.translate.sites", "{}");
  r.private_kept = r.list.includes("nachbar");
  Services.obs.notifyObservers(null, "browser:purge-session-history");
  r.after_clear = Services.prefs.getStringPref("eubrowser.translate.sites", "{}");
}
