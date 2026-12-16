/* A full-screen page fits the screen, for fullscreen_test.py: measured inside a private eubrowser with many tabs open.
 * Never part of an install. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(path, url) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win, url).catch(e => ({ error: String(e) + "\n" + (e.stack || "") })).then(async r => { await IOUtils.writeJSON(path, r); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); });
  }, "browser-delayed-startup-finished");
}

async function run(win, url) {
  const g = win.gBrowser, out = {};
  for (let i = 0; i < 30; i++) g.addTrustedTab("about:blank", { inBackground: true });
  const tab = g.addTrustedTab(url); g.selectedTab = tab;
  await sleep(2500);
  const seen = async name => {
    await sleep(1800);
    const b = tab.linkedBrowser, r = b.getBoundingClientRect();
    const page = await win.SpecialPowersLike(b);
    out[name] = { window: [win.innerWidth, win.innerHeight], screen: win.screen.width, left: r.left, width: r.width, zoom: b.fullZoom, ...page };
  };
  win.SpecialPowersLike = b => b.browsingContext.currentWindowGlobal.getActor("EuFullscreenTest").sendQuery("look");
  await seen("ordinary");
  const say = what => tab.linkedBrowser.browsingContext.currentWindowGlobal.getActor("EuFullscreenTest").sendQuery(what);
  // a slight pinch on the touchpad before each: it is what made the page wider than its window
  out.pinched = await say("pinch");
  win.document.getElementById("cmd_fullZoomReset").doCommand(); await seen("after Ctrl+0");
  await say("pinch");
  win.fullScreen = true; await seen("F11"); win.fullScreen = false; await sleep(1500);
  await say("pinch");
  await say("full"); await seen("the page's own");
  return out;
}
