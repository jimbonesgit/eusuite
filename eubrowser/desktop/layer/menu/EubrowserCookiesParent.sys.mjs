/* The browser's side of "cookie boxes refused": hears the one word a page's actor says and notes it for the site
 * panel (EubrowserCookies.sys.mjs). What the page process says is taken as that and no more: a short name, shown as
 * text; the address it is noted under is the browser's own. */
import { noted } from "resource://eubrowser-menu/EubrowserCookies.sys.mjs";

export class EubrowserCookiesParent extends JSWindowActorParent {
  receiveMessage(msg) {
    if (msg.name === "EubrowserCookies:Looked") {   // only ever said with the test's pref on
      if (Services.prefs.getBoolPref("eubrowser.cookies.test.timing", false)) Services.obs.notifyObservers(null, "eubrowser-cookies-looked", JSON.stringify(msg.data).slice(0, 2000));
      return;
    }
    if (msg.name !== "EubrowserCookies:Refused") return;
    const browser = this.browsingContext?.top?.embedderElement;
    if (!browser) return;
    noted(browser, String(msg.data?.name || "").slice(0, 80), msg.data?.hidden === true);
  }
}
