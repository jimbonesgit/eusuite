/* The page's side of "cookie boxes refused" (EubrowserCookies.sys.mjs): in every web page and frame, looks for a
 * consent box it has a rule for and, once that box is showing, runs the rule's "refuse". One box a document, once.
 * What must hold is in EubrowserCookiesRun.sys.mjs (it can only refuse; a press has the page's rights and no more).
 * Nothing leaves the page but one word to the browser, "refused" or "hidden", with the rule's name. */
import { Run } from "resource://eubrowser-menu/EubrowserCookiesRun.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  RULES: "resource://eubrowser-menu/EubrowserCookiesRules.sys.mjs",
  SNIPPETS: "resource://eubrowser-menu/EubrowserCookiesRules.sys.mjs",
  PLATFORMS: "resource://eubrowser-menu/EubrowserCookiesPlatforms.sys.mjs",
});

// when the page is looked at, in ms after it is read: a box is often drawn late
const LOOKS = [0, 500, 1000, 1500, 2500, 4000, 6000, 9000];
const SHOWING_TRIES = 10, SHOWING_EVERY = 500;

// the platforms first, then the rules written for one site, then the rest, and last those that can only hide their box
let ordered = null;
const inOrder = () => ordered || (ordered = lazy.PLATFORMS.concat(lazy.RULES.filter(r => r.url && !r.hides), lazy.RULES.filter(r => !r.url && !r.hides), lazy.RULES.filter(r => r.hides)));

export class EubrowserCookiesChild extends JSWindowActorChild {
  handleEvent(e) {
    if (e.type === "DOMContentLoaded" && e.target === this.document && !this.run) this.begin().catch(err => console.error("eubrowser cookies:", err));
  }
  didDestroy() { if (this.run) this.run.stop(); }

  async begin() {
    if (!Services.prefs.getBoolPref("eubrowser.cookies.refuse", true)) return;
    const win = this.contentWindow, url = this.document.documentURI || "";
    if (!win || !/^https?:\/\//i.test(url)) return;
    const top = this.browsingContext.top === this.browsingContext;
    const fit = inOrder().filter(r => Run.fits(r, top, url));
    if (!fit.length) return;
    const run = this.run = new Run(win, lazy.SNIPPETS);
    const began = Date.now(), waited = new Set(), took = [];
    try {
      for (const at of LOOKS) {
        await run.sleep(at - (Date.now() - began));
        if (!run.alive()) return;
        const here = [], t0 = ChromeUtils.now();
        let n = 0;
        for (const r of fit) {
          if (waited.has(r)) continue;
          if (await run.here(r)) here.push(r);
          if (++n % 150 === 0) { await run.sleep(0); if (!run.alive()) return; }   // the page goes first
        }
        took.push(Math.round((ChromeUtils.now() - t0) * 10) / 10);
        if (!here.length) continue;
        let box = null;
        for (let i = 0; i < SHOWING_TRIES && !box && run.alive(); i++) {
          for (const r of here) if (await run.showing(r)) { box = r; break; }
          if (!box) await run.sleep(SHOWING_EVERY);
        }
        here.forEach(r => waited.add(r));
        if (!box) continue;
        run.ran = 0;
        const done = await run.refuse(box);
        const hidden = !run.pressed && (!!box.hides || !run.ran);   // nothing was answered: the box is only out of sight
        if (done && run.alive()) this.sendAsyncMessage("EubrowserCookies:Refused", { name: String(box.name).slice(0, 80), hidden });
        // a page may hold its scrolling a moment after its box is drawn
        if (done && hidden && top) for (let i = 0; i < 4 && run.alive() && !run.unlock(); i++) await run.sleep(500);
        return;
      }
    } finally {
      // for the test alone: how long each look took (ms, the page's turns in between included) and over how many rules
      if (Services.prefs.getBoolPref("eubrowser.cookies.test.timing", false)) try { this.sendAsyncMessage("EubrowserCookies:Looked", { url, rules: fit.length, took }); } catch (e) {}
      run.stop();
      try { if (run.box) Cu.nukeSandbox(run.box); } catch (e) {}
    }
  }
}
