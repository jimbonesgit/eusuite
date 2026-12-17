/* Runs inside a headless copy of the engine for tv_screen_test.py and notes what the window, the page and the bar do.
 * Never part of an install. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 20000) { const until = Date.now() + ms; while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(80); } throw new Error("timed out: " + what); }
export function start(path) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const r = {};
    run(win, r).catch(e => { r.error = String(e) + "\n" + (e.stack || ""); }).then(async () => { await IOUtils.writeJSON(path, r); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); });
  }, "browser-delayed-startup-finished");
}
async function run(win, r) {
  const { pageFor, videoOf } = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeTv.sys.mjs");
  const { nearest, answer } = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeDial.sys.mjs");
  r.pages = [pageFor("H"), pageFor("H", { v: "abcdefghijk", t: "42.9" }), pageFor("H", { pairingCode: "12-ab", v: "abcdefghijk" })];
  r.videos = ["https://www.youtube.com/watch?v=abcdefghijk&t=90s", "https://youtu.be/abcdefghijk", "https://www.youtube.com/shorts/abcdefghijk", "https://www.youtube.com/tv#/watch?v=abcdefghijk", "https://example.org/watch?v=abcdefghijk", "x"].map(a => videoOf(a)?.v ?? null);
  r.nearest = [nearest(["192.168.1.20", "10.0.0.5"], "10.0.3.9"), nearest(["192.168.1.20", "192.168.2.5"], "192.168.2.77"), nearest([], "10.0.0.1")];
  const ask = (h, m = "POST", p = "/apps/YouTube") => answer(m, p, k => h[k] ?? null, "pairingCode=abc", { base: "B", name: "N", id: "I" }).code.slice(0, 3);
  r.refused = [ask({ host: "10.0.0.5:80" }), ask({ host: "10.0.0.5:80", origin: "https://evil.example" }), ask({ host: "evil.example" }), ask({ host: "10.0.0.5" }, "GET", "/x")];

  const b = win.gBrowser.selectedBrowser, title = () => b.contentTitle;
  await waitFor("the TV page", () => title().startsWith("tv "));
  r.ua = title(); r.chrome = win.getComputedStyle(win.document.getElementById("navigator-toolbox")).display;
  r.ads = await waitFor("what the page read", () => title().startsWith("tv read ") && title().slice(8));
  await fetch(Services.env.get("EUTUBE_TV_TESTS") + "/go");          // the test's phone looks for a TV and links
  await waitFor("the phone's code", () => /pairingCode=phone-1/.test(b.currentURI.spec));
  r.linked = b.currentURI.spec;
  await waitFor("it stands again", () => title().startsWith("tv read "));
  // a link handed to the open eutube
  win.gBrowser.addTab("http://127.0.0.1/never", { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  await sleep(500); r.tabs = win.gBrowser.tabs.length;
  // a video with a marked part
  b.fixupAndLoadURIString(pageFor(Services.env.get("EUTUBE_TV_HOME"), { v: "abcdefghijk" }), { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  r.skipped = await waitFor("the marked part skipped", () => title().startsWith("at ") && title(), 25000);
  const bar = win.document.getElementById("eutube-bar");
  r.said = await waitFor("it is said", () => bar.hasAttribute("said") && /^Skipped/.test(bar.textContent) && bar.querySelector(".words").textContent);
  const move = (x, y) => win.synthesizeMouseEvent("mousemove", x, y, {}, {});
  move(50, 300); move(80, 320); await sleep(300);
  r.bar = [bar.hasAttribute("open"), [...bar.querySelectorAll("button")].map(x => x.textContent), bar.querySelector(".words").textContent];
  const rect = bar.getBoundingClientRect(); r.fits = rect.left >= 0 && rect.right <= win.innerWidth;
  await sleep(3600); r.away = bar.hasAttribute("open");
}
