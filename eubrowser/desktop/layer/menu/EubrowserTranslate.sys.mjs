/* "TRANSLATE TO" IS ALWAYS FILLED WITH THE PERSON'S OWN LANGUAGE (Jim, 2026-12-07: "translate page in
   eubrowser or anywhere default to the 'to' slot being autofilled to the users preferred standard language
   because 99% of time thats what they want translated to even if browser hasnt detected what the website
   language is").

   Firefox's translate panel fills "to" with the person's language only when it believes the page is in
   another one. When it takes the page to be in the person's own language (a page that declares the wrong
   language, or one it could not tell), "to" is left at "Choose a language" and BOTH lists have to be set by
   hand. Here: whenever the panel opens with "to" empty, "to" becomes the person's first language that can
   be translated into (Firefox's own choice: Settings › Language, then the system's), and where "from" would
   then be the same language, it is "from" that is left to choose, since that is the one Firefox got wrong.
   A "to" the person or Firefox has set is never touched. Nothing of Firefox's is changed: this sets the
   panel's own two lists after it has filled them and calls its own onChangeLanguages. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  TranslationsParent: "resource://gre/actors/TranslationsParent.sys.mjs",
});

const PANEL = "full-page-translations-panel";
let started = false;

/** What the two lists should hold: [from, to], given what they hold and the person's language. Pure; tested. */
export function filled(from, to, own) {
  if (to || !own) return [from, to];
  const lang = v => String(v || "").split(",")[0].split("-")[0].toLowerCase();
  return [lang(from) === lang(own) ? "" : from, own];
}

async function fill(win) {
  const doc = win.document;
  const to = doc.getElementById(PANEL + "-to"), from = doc.getElementById(PANEL + "-from");
  if (!to || !from || to.value) return;
  const own = await lazy.TranslationsParent.getTopPreferredSupportedToLang();
  if (to.value) return; // set meanwhile, by the panel or the person
  const [f, t] = filled(from.value, to.value, own);
  to.value = t;
  if (!to.value) return; // not a language the list offers
  if (f !== from.value) from.value = f;
  win.FullPageTranslationsPanel?.onChangeLanguages?.();
}

function onWindow(win) {
  win.document.addEventListener("popupshown", e => {
    if (e.target?.id !== PANEL) return;
    // the panel fills its lists after it has asked what the page's language is: looked at now and shortly after
    for (const ms of [0, 200, 600, 1500]) {
      setTimeout(() => {
        if (e.target.state === "open") fill(win).catch(err => console.error("eubrowser translate: could not fill 'to'", err));
      }, ms);
    }
  }, true);
}

export function init() {
  if (started) return;
  started = true;
  Services.obs.addObserver(win => {
    try { onWindow(win); } catch (e) { console.error("eubrowser translate: window setup failed", e); }
  }, "browser-delayed-startup-finished");
}
