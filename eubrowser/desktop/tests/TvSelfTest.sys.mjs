/* Looks at the TV remote (EubrowserTv.sys.mjs) from inside a headless eubrowser, for tv_test.py. Never part of an
 * install. Every address is a stand-in on this computer. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import * as W from "resource://eubrowser-tabs/eu-tv-wire.mjs";
import * as Tv from "resource://eubrowser-tabs/EubrowserTv.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath) {
  const base = Services.env.get("EUBROWSER_TV_BASE");
  Object.assign(Tv.where, {
    lounge: base + "/lounge/", group: "127.0.0.1", port: +Services.env.get("EUBROWSER_TV_UDP"), title: base + "/title?url=", pages: ["http://localhost/*"],
    // the stand-in TV is on loopback, which the real rules refuse: its address is put through them as a private one
    answer: t => { const a = W.answer(t.replace("127.0.0.1", "10.0.0.1")); return a && { ...a, location: a.location.replace("10.0.0.1", "127.0.0.1") }; },
    device: (x, u) => { const d = W.device(x, u?.replace("127.0.0.1", "10.0.0.1")); return d && { ...d, app: d.app.replace("10.0.0.1", "127.0.0.1") }; },
    video: u => (u?.startsWith("http://localhost:") ? W.video(u.replace(/^http:\/\/localhost:\d+/, "https://www.youtube.com")) : null),
  });
  Services.env.set("EUBROWSER_LAUNCHER", "/bin/true");
  Tv.init();
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}
async function finish(path, result) { await IOUtils.writeJSON(path, result); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); }

async function run(win) {
  const out = {}, g = win.gBrowser, doc = win.document, page = Services.env.get("EUBROWSER_TV_PAGE");
  const until = async (what, ok, ms = 12000) => { for (const t = Date.now(); Date.now() - t < ms; ) { if (ok()) return true; await sleep(50); } throw new Error("never: " + what + "\n" + JSON.stringify(Tv.now()) + "\n" + doc.getElementById("eubrowser-tv-panel")?.textContent); };
  const go = async u => { g.selectedBrowser.fixupAndLoadURIString(u, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() }); await until(u, () => g.selectedBrowser.currentURI.spec === u && !g.selectedBrowser.webProgress.isLoadingDocument); };
  await sleep(500);
  const button = doc.getElementById("eubrowser-tv-button");
  out.hiddenAtFirst = button.hidden;
  await go(page + "/plain");
  out.hiddenOnAPage = button.hidden;
  await go(page + "/watch?v=dQw4w9WgXcQ");
  out.shownOnAVideo = !button.hidden;
  out.askedBefore = await (await fetch(Services.env.get("EUBROWSER_TV_BASE") + "/asked")).json();

  Tv.open(win);
  const p = doc.getElementById("eubrowser-tv-panel"), text = () => p.textContent, press = w => [...p.querySelectorAll("button")].find(b => b.textContent.includes(w) || b.title === w).click();
  await until("the TV is found", () => text().includes("Sitting room"));
  await until("the look is over", () => !text().includes("Looking on this network"));
  out.rows = [...p.querySelectorAll("button.tv-wide")].map(b => b.textContent).filter(t => t.includes("on this network"));
  out.look = [p.innerHTML];
  press("Sitting room");
  await until("linked", () => Tv.now()?.link === "on");
  out.known = Services.prefs.getStringPref("eubrowser.tv.known");
  await until("offered", () => text().includes("Play this video"));
  press("Play this video");
  await until("the TV plays it", () => Tv.now()?.phase === "playing" && Tv.now().title === "A title");
  out.look.push(p.innerHTML);
  out.playing = { video: Tv.now().video, text: text() };
  out.offeredAgain = text().includes("Play this video");
  press("Pause"); out.pausedAtOnce = Tv.now().phase;
  await until("the TV says paused", () => p.querySelector('[title="Play"]') && Tv.now().at === 50);
  press("On ten seconds"); await sleep(300);
  const v = p.querySelector(".tv-volume"); v.value = 35; v.dispatchEvent(new win.Event("change")); await sleep(600);
  out.volume = Tv.now().volume;
  press("Next"); press("Stop");
  await until("nothing plays", () => Tv.now()?.phase === "idle");
  press("Unlink");
  out.unlinked = Tv.now();
  await until("the list again", () => p.querySelector(".tv-code"));
  const c = p.querySelector(".tv-code");
  c.value = "12"; p.querySelector("form").requestSubmit(); await sleep(200); out.shortCode = text().includes("twelve digits");
  p.querySelector(".tv-code").value = "123 456 789 012"; p.querySelector("form").requestSubmit();
  await until("linked by code", () => Tv.now()?.link === "on");
  // the TV goes: said, and linked again by one press
  await fetch(Services.env.get("EUBROWSER_TV_BASE") + "/leave");
  await until("said", () => text().includes("The TV left."));
  press("Link again");
  await until("linked again", () => Tv.now()?.link === "on");
  p.hidePopup();
  Tv.unlink();
  await go(page + "/plain");
  out.hiddenAtTheEnd = button.hidden;
  out.menu = !!doc.getElementById("eubrowser-tv-link");
  return out;
}
