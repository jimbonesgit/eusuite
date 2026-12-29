/* COOKIE BOXES REFUSED (Jim, 2026-12-27: "eubrowser should ideally turn down all the cookies it realistically can
 * for you automatically"). Firefox took its own cookie-banner handling out of the engine (bug 2058143), so this is
 * the layer's: a page actor that looks for a consent box it has a rule for and presses what refuses everything that
 * can be refused; a box that offers no refusal is hidden (Jim, 2026-12-28). The plan and what it cannot do: eubrowser/docs/improvements.md.
 *
 *   EubrowserCookies.sys.mjs           this file: the actor's registration, the switch, the site panel's line
 *   EubrowserCookiesChild.sys.mjs      in the page: when to look, which rule
 *   EubrowserCookiesRun.sys.mjs        the reader of the rules (WHAT MUST HOLD is at its head)
 *   EubrowserCookiesRules.sys.mjs      the rules: DuckDuckGo's autoconsent, MPL-2.0, packed by cookies_rules.py
 *   EubrowserCookiesPlatforms.sys.mjs  the large platforms, written after the same source (MPL-2.0)
 *
 * On to begin with (`eubrowser.cookies.refuse`, a default in eubrowser.cfg); "Leave cookie boxes to me" in
 * eubrowser's options switches it off, for normal and private windows alike. Quiet: no notice. The site panel, left
 * of the address, says so for the page where one was refused or hidden. Nothing is fetched, ever: the rules are files of
 * the layer. Loaded by EubrowserMenu.init, so only in windows eubrowser's launcher started.
 */
const ACTOR = "EubrowserCookies";
const PREF = "eubrowser.cookies.refuse";
const LINE = "eubrowser-cookies-line";
const refused = new WeakMap();   // browser → { site, name }
let started = false;

const site = browser => { try { return browser.currentURI.prePath; } catch (e) { return ""; } };

/** Said by the parent actor: a box was refused in this tab's page. */
export function noted(browser, name, hidden = false) {
  // the name comes from a page's process: kept to plain letters, and never shown in the browser's own panel
  name = String(name || "").replace(/[^A-Za-z0-9 ._-]/g, "").slice(0, 60);
  refused.set(browser, { site: site(browser), name, hidden });
  Services.obs.notifyObservers(null, hidden ? "eubrowser-cookies-hidden" : "eubrowser-cookies-refused", name);
}

/** What was done to this tab's box: { name, hidden }, or null. */
export function refusedIn(browser) {
  const r = refused.get(browser);
  return r && r.site && r.site === site(browser) ? r : null;
}

export function init() {
  if (started) return;
  started = true;
  ChromeUtils.registerWindowActor(ACTOR, {
    parent: { esModuleURI: "resource://eubrowser-menu/EubrowserCookiesParent.sys.mjs" },
    child: { esModuleURI: "resource://eubrowser-menu/EubrowserCookiesChild.sys.mjs", events: { DOMContentLoaded: {} } },
    matches: ["http://*/*", "https://*/*"],
    allFrames: true,
    messageManagerGroups: ["browsers"],
    // web pages hold it; what it says to the browser is one short name, taken as text
    safeForUntrustedWebProcess: true,
  });
  Services.obs.addObserver(win => {
    try { onWindow(win); } catch (e) { console.error("eubrowser cookies: window setup failed", e); }
  }, "browser-delayed-startup-finished");
}

function onWindow(win) {
  if (!win.gBrowser) return;
  // the site panel is made when first opened: the line is put in then, and shown or not at every opening
  win.addEventListener("popupshowing", e => {
    if (e.target?.id !== "trustpanel-popup" && e.target?.id !== "identity-popup") return;
    try { line(win); } catch (err) { console.error("eubrowser cookies:", err); }
  }, true);
}

function line(win) {
  const doc = win.document;
  let d = doc.getElementById(LINE);
  if (!d) {
    const after = doc.getElementById("trustpanel-header-row") || doc.getElementById("identity-popup-mainView")?.lastElementChild;
    if (!after) return;
    d = doc.createXULElement("description");
    d.id = LINE;
    d.setAttribute("style", "padding: 4px 16px 10px; margin: 0; opacity: 0.8; user-select: text; -moz-user-select: text;");
    after.after(d);
  }
  const on = Services.prefs.getBoolPref(PREF, true);
  const r = on ? refusedIn(win.gBrowser.selectedBrowser) : null;
  d.hidden = !r;
  d.textContent = !r ? "" : r.hidden ? "Cookie box hidden: it offered no refusal" : "Cookie box refused";
}
