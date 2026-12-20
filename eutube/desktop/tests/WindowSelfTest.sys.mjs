/* Runs inside a headless copy of the engine for window_test.py: eutube's window, used as a person uses it. Never part of an install. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
/* Pictures for the store's page, only when a folder is named (EUTUBE_SHOTS=<folder>; the tests run without). */
async function shot(win, name) {
  const to = env("EUTUBE_SHOTS"); if (!to) return;
  await sleep(1200); const bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black"), c = new win.OffscreenCanvas(bmp.width, bmp.height); c.getContext("2d").drawImage(bmp, 0, 0);
  await IOUtils.write(PathUtils.join(to, name + ".png"), new Uint8Array(await (await c.convertToBlob({ type: "image/png" })).arrayBuffer()));
}
const sleep = ms => new Promise(r => setTimeout(r, ms)), env = k => Services.env.get(k);
async function waitFor(what, cond, ms = 15000) { const until = Date.now() + ms; while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(60); } throw new Error("timed out: " + what); }
export function start(path) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const r = {};
    run(win, r).catch(e => { r.error = String(e) + "\n" + (e.stack || ""); }).then(async () => { await IOUtils.writeJSON(path, r); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); });
  }, "browser-delayed-startup-finished");
}
async function run(win, r) {
  const { ordinary, placeOf } = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeTv.sys.mjs");
  const { resume, clock } = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeWatched.sys.mjs");
  const B = "https://www.youtube.com", d = win.document, root = d.documentElement, $ = s => d.querySelector(s), view = () => root.getAttribute("eutube-view");
  r.ordinary = ["/feed/history", "youtu.be/abcdefghijk?t=9", "https://m.youtube.com/@maker", "https://www.youtube.com/playlist?list=WL", "https://music.youtube.com/x", "https://example.org/watch?v=abcdefghijk", "https://youtube.com.example.org/", "a lamp"].map(a => ordinary(B, a));
  r.places = ["https://www.youtube.com/redirect?event=x&q=https%3A%2F%2Fexample.org%2Fa", "https://www.youtube.com/redirect?q=javascript:alert(1)", "https://accounts.google.com/x", "https://example.org/", "https://youtu.be/abcdefghijk", "file:///etc/passwd", "https://notyoutube.com/"].map(a => placeOf(B, a));
  const { countryOfZone } = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeFilms.sys.mjs"), zones = "#x\nDE\t+5230+01322\tEurope/Berlin\tmost\nUS\t+404251-0740023\tAmerica/New_York\tEastern\n";
  r.zones = ["Europe/Berlin", "America/New_York", "UTC", "Etc/GMT+5"].map(z => countryOfZone(z, zones));
  r.resume = [resume({ at: 40, length: 100 }), resume({ at: 95, length: 100 }), resume({ at: 40, length: 0 }), clock(3725), clock(61)];

  await waitFor("the start page", () => view() === "start");
  r.first = [win.fullScreen, win.windowState === win.STATE_FULLSCREEN, win.getComputedStyle($("#eutube-start")).display, win.getComputedStyle($("#navigator-toolbox")).display, d.title, $("#eutube-top .mark img").src];
  r.icon = await waitFor("the mark drawn", () => $("#eutube-start img").naturalWidth);
  r.sized = [win.outerWidth, win.outerHeight];
  const tube = win.gBrowser.selectedTab, at = () => win.gBrowser.selectedBrowser.currentURI.pathQueryRef;
  const press = label => { const b = [...d.querySelectorAll("#eutube-top button, #eutube-start button, #eutube-menu button")].find(x => (x.getAttribute("aria-label") ?? x.textContent).startsWith(label)); if (!b) throw new Error("no button " + label); b.click(); };
  const key = (k, o = {}) => { const t = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor); t.beginInputTransactionForTests(win); const m = Object.keys(o).map(x => new win.KeyboardEvent("", { key: x })); for (const x of m) t.keydown(x); const e = new win.KeyboardEvent("", { key: k }); t.keydown(e); t.keyup(e); for (const x of m) t.keyup(x); };
  await waitFor("the field has the keys", () => d.activeElement === $("#eutube-start input"));
  // search, a video, and the ways back
  $("#eutube-start input").value = "a lamp"; $("#eutube-start form").requestSubmit();
  await waitFor("the results", () => at() === "/results?search_query=a%20lamp" && d.title === "a lamp · eutube"); r.results = view();
  const tubeGo = h => tube.linkedBrowser.fixupAndLoadURIString(env("EUTUBE_TV_SITE") + h, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  tubeGo("/watch?v=standinaaaB"); await waitFor("the video", () => d.title === "Bread at home · eutube");
  r.field = await waitFor("the page's own field stands in for ours", () => $("#eutube-top form").hidden);
  await sleep(6500);                                        // watched for a moment
  press("Full screen"); r.full = await waitFor("the video fills the screen", () => d.fullscreenElement && win.fullScreen && root.hasAttribute("inDOMFullscreen"));
  r.fullBar = win.getComputedStyle($("#eutube-top")).display;
  win.document.exitFullscreen(); await waitFor("and leaves it", () => !win.fullScreen);
  key("ArrowLeft", { Alt: 1 }); await waitFor("back to the results", () => /^\/results/.test(at()));
  win.BrowserCommands.back(); await waitFor("back to the start page", () => view() === "start"); r.title = d.title;
  await waitFor("what was watched is there", () => $("#eutube-start .one .name"));
  r.kept = [...d.querySelectorAll("#eutube-start .one")].map(x => [x.querySelector(".name").textContent, x.querySelector(".by").textContent]);
  if (env("EUTUBE_SHOTS")) { // a fuller page, made up, and not this computer's name
    const W = ChromeUtils.importESModule("resource://eubrowser-eutube/EutubeWatched.sys.mjs"), was = await W.watched(), redraw = async () => { press("Clear"); await sleep(400); press("Undo"); await sleep(400); };
    W.putBack([["Bread at home, the slow way", "Rye and Salt", 412, 1260], ["How a harbour works at night", "Small Places", 95, 2140], ["Mending a lamp", "The Bench", 301, 655], ["Forty minutes of rain on a tin roof", "Quiet Hours", 1500, 2400], ["Learning the accordion, week 3", "Edda Plays", 40, 930], ["The oldest tram line", "Small Places", 700, 1120], ["Winter stars, month by month", "Look Up", 0, 1800], ["A garden in twelve pots", "Balcony", 222, 840]].map(([title, by, at, length], i) => ({ v: "standinaaa" + "AFKPUZej"[i], title, by, at, length, when: Date.now() - i * 1000 })));
    await redraw(); $("#eutube-start input").value = ""; d.activeElement?.blur?.(); for (const n of d.querySelectorAll("#eutube-start .foot")) n.textContent = "Your phone can play here too: in its eutube, Play on TV › “eutube · living room”.";
    await shot(win, "eutube-start"); W.putBack(was); await redraw();
  }
  press("Forward"); await waitFor("forward again", () => view() === "tube" && /^\/results/.test(at())); key("Home", { Alt: 1 }); await waitFor("the start page by key", () => view() === "start");
  // a doorway after that: back leads to the start page, not into what was before
  press("History"); await waitFor("a doorway", () => at() === "/feed/history"); key("ArrowLeft", { Alt: 1 }); await waitFor("straight back", () => view() === "start"); r.straight = true;
  press("Clear"); await waitFor("cleared", () => !$("#eutube-start .one")); press("Undo"); await waitFor("and undone", () => $("#eutube-start .one")); r.undone = true;
  // full screen only when asked, left by Escape
  key("F11"); await waitFor("F11", () => win.fullScreen); key("Escape"); await waitFor("Escape", () => !win.fullScreen); r.f11 = true;
  // the gear
  press("Settings"); r.menu = [...d.querySelectorAll("#eutube-menu button")].map(b => b.textContent); key("Escape"); r.shut = $("#eutube-menu").hidden;
  // a phone
  await fetch(env("EUTUBE_TV_SITE") + "/go"); await waitFor("the television page, in the window", () => view() === "tv" && /pairingCode=phone-1/.test(at()));
  r.phone = [win.fullScreen, await waitFor("as a television", () => win.gBrowser.selectedBrowser.contentTitle === "tv true"), win.gBrowser.tabs.length];
  press("Back"); await waitFor("back from the phone's page", () => view() === "start");
  // eutube asked for again: to the front, nothing else; with an address: that video
  const tab = a => win.gBrowser.addTab(a, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  tab("about:blank#here"); await sleep(500); r.again = [view(), win.gBrowser.tabs.length];
  tab(env("EUTUBE_TV_SITE") + "/watch?v=standinaaaC"); await waitFor("the video handed over", () => view() === "tube" && /standinaaaC/.test(at())); r.handed = win.gBrowser.tabs.length;
  tubeGo("/?nofield"); await waitFor("a page with no field: ours", () => !$("#eutube-top form").hidden, 12000); r.own = true;
  tubeGo("/watch?v=standinaaaD"); await waitFor("a video", () => /standinaaaD/.test(at())); await sleep(300);
  await IOUtils.writeJSON(env("EUTUBE_TV_SELFTEST"), r);
  press("Settings"); press("Use as a TV screen"); await sleep(5000);                                // closes, for the launcher to open it the other way
}
