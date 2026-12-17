/* A SITE TRANSLATED ONCE STAYS TRANSLATED (Jim, 2026-12-17: "a site i translated to english sometimes
   opening new tabs or navigating it didnt stay in english and manually pressed translate page each time …
   even if the language wasnt autodetected on new page it often is, if manually did it once do throughout
   the site").

   Firefox translates one page at a time: the next page of the same site stands in its own language until the
   person asks again (or has said "always" for that whole language, and Firefox recognises it). Here:

   1. The person translates a page: its SITE (the registrable domain, so www. and shop. are one) is kept with
      the two languages. Every later page of it, in this tab, another tab or one opened in the background, is
      translated by itself. A page whose language Firefox cannot tell is taken to be in the one the person gave.
   2. A link from a translated page to ANOTHER site goes on in translation only when that page is in the same
      language as the one left. That other site is not kept.
   3. A page already in the language wanted is left alone, unless the person translated this site from just such
      a page (the site names its language wrongly).
   4. "Show original" ends it for the site. So do Firefox's own "never" for a site or a language.

   Kept on this computer (eubrowser.translate.sites), and cleared with the history, as it says where one has
   been. A private window's are kept apart, in memory, and go when the last one closes.

   THE PHONE HAS THE SAME RULES: android/layer/translate/EubrowserTranslateCore.kt. Change one, change the
   other. Nothing of Firefox's is changed: this listens to what its translator says about each page and asks it
   to translate, as its own button does. */

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  TranslationsParent: "resource://gre/actors/TranslationsParent.sys.mjs",
  PrivateBrowsingUtils: "resource://gre/modules/PrivateBrowsingUtils.sys.mjs",
});

const PREF_ON = "eubrowser.translate.wholeSite", PREF_SITES = "eubrowser.translate.sites";

const base = v => String(v || "").split("-")[0].toLowerCase();
export const sameLanguage = (a, b) => !!base(a) && base(a) === base(b);

/** What to translate a page from and to, or null to leave it. Pure; tested here and, the same table, on the phone.
 *  kept: {from, to, misnamed} of its site, or null; came: {from, to} of the translated page whose link led here, or null;
 *  page: {lang, known}: the language it is in (null = Firefox cannot tell), and whether it can translate from that. */
export function decide(kept, came, page) {
  const lang = page.known ? page.lang : null;
  if (kept) {
    if (lang && !sameLanguage(lang, kept.to)) return { from: lang, to: kept.to };
    if (lang && !kept.misnamed) return null;                       // already in the language wanted
    if (!lang && page.lang && sameLanguage(page.lang, kept.to) && !kept.misnamed) return null;
    return sameLanguage(kept.from, kept.to) ? null : { from: kept.from, to: kept.to };
  }
  if (came && lang && sameLanguage(lang, came.from) && !sameLanguage(lang, came.to)) return { from: lang, to: came.to };
  return null;
}

let started = false, saved = null;
const priv = new Map();               // site -> kept, or null where the private window ended it
const open = new Map();               // "p|site" or "n|site" -> {from, to}: sites with a translated page in this run
const asked = new WeakSet();          // the pages (actors) already asked for, by the person or by us
const ending = new WeakSet();         // pages going back to their original
let ours = false;

const on = () => Services.prefs.getBoolPref(PREF_ON, true);
function sites() {
  if (!saved) { try { saved = new Map(Object.entries(JSON.parse(Services.prefs.getStringPref(PREF_SITES, "{}")))); } catch (e) { saved = new Map(); } }
  return saved;
}
function write() {
  if (sites().size) Services.prefs.setStringPref(PREF_SITES, JSON.stringify(Object.fromEntries(sites())));
  else Services.prefs.clearUserPref(PREF_SITES);
}

export function siteOf(uri) {
  try {
    if (!uri || !/^https?$/.test(uri.scheme)) return null;
    try { return Services.eTLD.getBaseDomain(uri); } catch (e) { return uri.host; } // an address or a name with no domain
  } catch (e) { return null; }
}
const browserOf = actor => actor.browsingContext?.top?.embedderElement;
const isPrivate = b => lazy.PrivateBrowsingUtils.isBrowserPrivate(b);
const openKey = (b, site) => (isPrivate(b) ? "p|" : "n|") + site;
const keptFor = (b, site) => isPrivate(b) && priv.has(site) ? priv.get(site) : sites().get(site) ?? null;

function keep(b, site, kept) {
  if (isPrivate(b)) priv.set(site, kept);
  else { sites().set(site, kept); write(); }
}
function end(b, site) {
  open.delete(openKey(b, site));
  if (isPrivate(b)) priv.set(site, null);
  else if (sites().delete(site)) write();
}

/** The languages of the translated page whose link led here, if one did: by the page's referrer, else (a link that
 *  hides it) by the tab it was opened from. */
function cameFrom(b) {
  let from = siteOf(b.referrerInfo?.originalReferrer);
  if (!from && !b.canGoBack) {
    const opener = (b.documentGlobal ?? b.ownerGlobal)?.gBrowser?.getTabForBrowser(b)?.openerTab?.linkedBrowser;
    if (opener) from = siteOf(opener.currentURI);
  }
  return from ? open.get(openKey(b, from)) ?? null : null;
}

/** What Firefox knows of a page's language. With little to read it guesses, and says so: a guess the page itself does
 *  not bear out counts as not knowing. */
export function told(seen) {
  const sure = seen.identified?.confident || (seen.htmlLangAttribute && sameLanguage(seen.htmlLangAttribute, seen.docLangTag));
  return sure ? { lang: seen.docLangTag, known: !!seen.isDocLangTagSupported } : { lang: null, known: false };
}

function look(actor) {
  const state = actor.languageState, b = browserOf(actor);
  if (!state || !b || !on()) return;
  const site = siteOf(b.currentURI);
  if (!site) return;
  const pair = state.requestedLanguagePair;
  if (pair) {
    if (!ending.has(actor)) open.set(openKey(b, site), { from: pair.sourceLanguage, to: pair.targetLanguage });
    return;
  }
  const seen = state.detectedLanguages;
  if (!seen || asked.has(actor)) return;
  const go = decide(keptFor(b, site), cameFrom(b), told(seen));
  if (!go || actor.shouldNeverTranslateSite() || lazy.TranslationsParent.shouldNeverTranslateLanguage(go.from)) return;
  asked.add(actor);
  ours = true;
  try {
    actor.translate({ sourceLanguage: go.from, targetLanguage: go.to }, true)
      .catch(e => console.error("eubrowser translate: the page could not be translated", e));
  } finally { ours = false; }
}

function listen() {
  const proto = lazy.TranslationsParent.prototype;
  const { translate, restorePage } = proto;
  if (typeof translate !== "function" || typeof restorePage !== "function") throw new Error("Firefox's translator changed here");
  const changing = new WeakSet();     // Firefox goes by way of the original to change languages: not an ending
  proto.translate = function (pair, auto) {
    try {
      if (!ours && !auto && on()) {   // the person's own asking
        const b = browserOf(this), site = b && siteOf(b.currentURI);
        if (site && pair?.sourceLanguage && pair?.targetLanguage) {
          const was = this.languageState?.detectedLanguages;
          const before = keptFor(b, site);
          keep(b, site, {
            from: pair.sourceLanguage, to: pair.targetLanguage,
            misnamed: was?.docLangTag ? sameLanguage(was.docLangTag, pair.targetLanguage) : !!before?.misnamed,
          });
        }
      }
      if (!auto) asked.add(this);
    } catch (e) { console.error("eubrowser translate: the site was not kept", e); }
    changing.add(this);
    try { return translate.call(this, pair, auto); } // Firefox calls restorePage before its first wait
    finally { changing.delete(this); }
  };
  proto.restorePage = function () {
    try {
      if (!changing.has(this)) {
        const b = browserOf(this), site = b && siteOf(b.currentURI);
        if (site) end(b, site);
      }
      ending.add(this); asked.add(this);
    } catch (e) { console.error("eubrowser translate: the site was not let go", e); }
    return restorePage.call(this);
  };
}

function onWindow(win) {
  win.addEventListener("TranslationsParent:LanguageState", e => {
    try { look(e.detail.actor); } catch (err) { console.error("eubrowser translate: could not look at the page", err); }
  }, true);
  // a page being translated by itself is not offered as well
  win.addEventListener("TranslationsParent:OfferTranslation", e => {
    let actor = null;
    try { actor = e.target.browsingContext.currentWindowGlobal.getActor("Translations"); } catch (err) {}
    if (actor && asked.has(actor)) e.stopImmediatePropagation();
  }, true);
}

export function init() {
  if (started) return;
  started = true;
  listen();
  Services.obs.addObserver(win => {
    try { onWindow(win); } catch (e) { console.error("eubrowser translate: window setup failed", e); }
  }, "browser-delayed-startup-finished");
  Services.obs.addObserver(() => { open.clear(); priv.clear(); sites().clear(); write(); }, "browser:purge-session-history");
  Services.obs.addObserver((s, t, domain) => {
    for (const site of [...sites().keys()]) if (site === domain || domain?.endsWith("." + site)) sites().delete(site);
    write();
  }, "browser:purge-session-history-for-domain");
  Services.obs.addObserver(() => { priv.clear(); for (const k of [...open.keys()]) if (k.startsWith("p|")) open.delete(k); }, "last-pb-context-exited");
}
