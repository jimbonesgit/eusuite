/* eubrowser — gentler form filling (Jim, 2026-11-24: "browser autofill is annoying in not
 * giving choice of how much or overriding past entries").
 *
 * Part of eubrowser's LAYER: loaded by eubrowser.cfg from beside the engine, never a change to
 * Firefox. Firefox does the finding, the saving, the asking and the filling; this only narrows
 * WHICH fields one fill may touch and adds rows to Firefox's own list. Read on the page side
 * (EubrowserAutofillChild), where Firefox's filling code runs; this file registers the actor.
 *
 * Why stock Firefox overwrites (FormAutofillHandler.fillFields, 160): besides empty fields it
 * fills a field whose value EQUALS its value="" attribute, which it takes for "the site's
 * prefill". Sites made with React and the like write what is typed back into that attribute,
 * so there every typed field passes for a prefill. It also refills anything an earlier fill
 * put in, and every drop-down, even one the person set.
 *
 * Off: eubrowser options › "Firefox's own form filling" (eubrowser.autofill.gentle = false).
 * A Firefox update that moves a hook: stock filling, one line in the browser console.
 */
export const PREF_ON = "eubrowser.autofill.gentle";
export const PREF_SCOPE = "eubrowser.autofill.scope"; // 0 everything empty · 1 this group · 2 this field

let started = false;
export function init() {
  if (started) return;
  started = true;
  ChromeUtils.registerWindowActor("EubrowserAutofill", {
    parent: { esModuleURI: "resource://eubrowser-autofill/EubrowserAutofillParent.sys.mjs" },
    child: {
      esModuleURI: "resource://eubrowser-autofill/EubrowserAutofillChild.sys.mjs",
      events: {
        focusin: { capture: true },
        input: { capture: true, createActor: false },
        change: { capture: true, createActor: false },
      },
    },
    matches: ["http://*/*", "https://*/*"],
    allFrames: true,
    safeForUntrustedWebProcess: true, // nothing the page side says is trusted: see the parent
  });
  Services.obs.addObserver(function once() {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    try { hookParent(); } catch (e) { console.warn("eubrowser: form filling's own rows are off", e); }
  }, "browser-delayed-startup-finished");
}

/** Our two kinds of row arrive at Firefox's FormAutofill actor (its list knows only fixed names). */
function hookParent() {
  const { FormAutofillParent } = ChromeUtils.importESModule("resource://autofill/FormAutofillParent.sys.mjs");
  const P = FormAutofillParent?.prototype, stock = P?.onAutoCompleteEntrySelected;
  if (typeof stock != "function") throw new Error("FormAutofillParent.onAutoCompleteEntrySelected is gone");
  P.onAutoCompleteEntrySelected = async function (message, data, ...rest) {
    if (typeof message == "string" && message.startsWith("FormAutofill:Eubrowser")) {
      try { this.manager.getActor("EubrowserAutofill").picked(message, data); } catch (e) { console.error("eubrowser autofill:", e); }
      return undefined;
    }
    return stock.call(this, message, data, ...rest);
  };
}
