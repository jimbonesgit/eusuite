/* Looks at the translate panel's two lists from inside a headless eubrowser, for translate_browser_test.py.
 * Never part of an install: the test lays it onto a COPY of the engine. The pages are files of the
 * test's own; nothing is translated and nothing is fetched. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { TranslationsParent } from "resource://gre/actors/TranslationsParent.sys.mjs";
import { standInModels } from "resource://eubrowser-menu/TranslateModelsStandIn.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 20000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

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

let pages = 0;
async function panelOn(win, html) {
  const { gBrowser, document } = win;
  // a file of the test's own (the translator does not look at data: pages)
  const path = PathUtils.join(Services.env.get("EUBROWSER_TRANSLATE_PAGES"), "page" + ++pages + ".html");
  await IOUtils.writeUTF8(path, html);
  const url = PathUtils.toFileURI(path);
  const tab = gBrowser.selectedTab = gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  await waitFor("the page", () => tab.linkedBrowser.currentURI.spec === url && !tab.linkedBrowser.webProgress.isLoadingDocument);
  await sleep(1500); // the page's language is looked at after it has loaded
  await win.FullPageTranslationsPanel.open(new win.Event("command")); // as from the app menu's "Translate page…"
  const panel = await waitFor("the panel", () => { const p = document.getElementById("full-page-translations-panel"); return p && p.state === "open" && p; }).catch(async e => {
    // said with what can be told about why
    const p = document.getElementById("full-page-translations-panel");
    const langs = await Promise.race([TranslationsParent.getSupportedLanguages().then(l => "languages: " + (l?.sourceLanguages?.length ?? "?")), sleep(5000).then(() => "languages: no answer in 5 s")]).catch(x => "languages threw: " + x);
    throw new Error(e.message + "; panel " + (p ? p.state : "not there") + "; " + langs + "; enabled " + Services.prefs.getBoolPref("browser.translations.enable", false));
  });
  await sleep(2500);
  const to = document.getElementById("full-page-translations-panel-to"), from = document.getElementById("full-page-translations-panel-from");
  const go = document.getElementById("full-page-translations-panel-translate");
  // Whether Translate cannot be pressed, read from the button a person presses: in Firefox 162 it is a moz-button
  // with the real button inside (160 had a plain button), and the panel leaves its `disabled` at undefined (not false) where nothing stands
  // in the way, which this test once took for "no button".
  const off = () => go ? !!(go.shadowRoot?.querySelector("button") ?? go).disabled : null;
  const seen = { from: from.value, to: to.value, translateOff: off(), choices: to.itemCount };
  // the person chooses "from": the panel must then be ready to translate into the language already there
  if (!from.value) {
    const other = [...from.querySelectorAll("menuitem")].map(m => m.value).find(v => v && v.split(",")[0] !== to.value.split(",")[0]);
    seen.picked = other || null;
    if (other) {
      from.value = other;
      // the panel hears a choice from the chosen item inside the list (its id is found from the item's nearest
      // parent with one, the list's popup), so the event starts at the item, as a person's click does
      const item = [...from.querySelectorAll("menuitem")].find(m => m.value === other);
      item.dispatchEvent(new win.Event("command", { bubbles: true }));
      await sleep(600);
      seen.afterPick = { from: from.value, to: to.value, translateOff: off() };
    }
  }
  win.PanelMultiView.hidePopup(panel);
  await sleep(300);
  return seen;
}

async function run(win) {
  const languages = await standInModels(); // Firefox would ask Mozilla for them
  const r = { languages, own: await TranslationsParent.getTopPreferredSupportedToLang(), locale: Services.locale.appLocaleAsBCP47 };
  const words = "The quick brown fox jumps over the lazy dog. This page is written in plain English, in whole sentences, so that its language can be told. ".repeat(6);
  // a page the browser takes to be in the person's own language
  r.own_language = await panelOn(win, `<!doctype html><html lang="en"><meta charset="utf-8"><title>one</title><p>${words}</p></html>`);
  // a page whose language cannot be told: no declared language and no words
  r.untold = await panelOn(win, `<!doctype html><html><meta charset="utf-8"><title>two</title><p>123 456 789</p></html>`);
  return r;
}
