/* A page in full screen fits it (Jim, 2026-11-30: a Google Doc in full screen "has horizontal scrolling like zoomed
 * in to not all fit oddly, weird zoom level somehow").
 *
 * Two fingers on a touchpad enlarge a page a little, and Firefox keeps that "pinch" beside the zoom its menu shows.
 * The page's own full screen puts it back to one; F11 (and the menu's Full Screen) carried it along, so the page was
 * wider than the screen with nothing saying why. Now every way into full screen starts with the whole width in view.
 * Ctrl+0 undoes a pinch too (Firefox's own), and pinching works as before, in full screen as well.
 */
const ACTOR = "EubrowserFit";
const done = new WeakSet();

function fit(win) {
  // a pinch is of the whole page, never of a frame; a page with no actor (about:…) is left as it is
  try { win.gBrowser.selectedBrowser.browsingContext.currentWindowGlobal.getActor(ACTOR).sendAsyncMessage("fit"); } catch (e) {}
}

function watch(win) {
  if (done.has(win) || win.document.documentElement.getAttribute("windowtype") !== "navigator:browser") return;
  done.add(win);
  // (said once the window is in full screen; a moment later it has its new size)
  win.addEventListener("fullscreen", () => win.setTimeout(() => { if (win.fullScreen) fit(win); }, 300));
}

let started = false;
export function init() {
  if (started) return;
  started = true;
  ChromeUtils.registerWindowActor(ACTOR, {
    child: { esModuleURI: "resource://eubrowser-tabs/EubrowserFitChild.sys.mjs" },
    // web pages may hold it: it takes one word, reads nothing and answers nothing
    safeForUntrustedWebProcess: true,
  });
  for (const win of Services.wm.getEnumerator("navigator:browser")) watch(win);
  Services.obs.addObserver(watch, "browser-delayed-startup-finished");
}
