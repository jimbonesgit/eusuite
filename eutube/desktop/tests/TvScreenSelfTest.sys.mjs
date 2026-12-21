/* Runs inside a headless copy of the engine for tv_screen_test.py and notes what the window, the page and the bar do.
 * Never part of an install. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 20000) { const until = Date.now() + ms; while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(80); } throw new Error("timed out: " + what); }
/** With EUTUBE_TV_PICTURES set (the test's --pictures FOLDER), the window as it is drawn, kept there as name.png. */
async function picture(win, name) {
  const to = Services.env.get("EUTUBE_TV_PICTURES"); if (!to) return;
  await sleep(400);
  const map = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black"), c = new win.OffscreenCanvas(map.width, map.height);
  c.getContext("2d").drawImage(map, 0, 0);
  await IOUtils.write(PathUtils.join(to, name + ".png"), new Uint8Array(await (await c.convertToBlob()).arrayBuffer()));
}
export function start(path) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const r = {};
    run(win, r).catch(e => { r.error = String(e) + "\n" + (e.stack || ""); r.strip = win.document.getElementById("eutube-films")?.textContent.slice(0, 600); }).then(async () => { await IOUtils.writeJSON(path, r); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); });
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
  r.bar = [bar.hasAttribute("open"), [...bar.querySelectorAll("button:not([hidden])")].map(x => x.textContent), bar.querySelector(".words").textContent];
  const rect = bar.getBoundingClientRect(); r.fits = rect.left >= 0 && rect.right <= win.innerWidth;
  await sleep(3600); r.away = bar.hasAttribute("open");

  // films and series
  const f = r.films = {}, d = win.document, strip = d.getElementById("eutube-films"), $ = s => strip.querySelector(s), $$ = s => [...strip.querySelectorAll(s)];
  const press = label => { const x = [...strip.querySelectorAll("button"), ...bar.querySelectorAll("button:not([hidden])")].find(x => x.textContent === label); if (!x) throw new Error("no button " + label); x.click(); };
  const at = h => b.fixupAndLoadURIString(b.currentURI.spec.split("#")[0] + h, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  const second = () => $$(".card button").find(x => /river too/.test(x.textContent)), shown = () => win.gBrowser.selectedBrowser;
  Services.prefs.setStringPref("eutube.films.country", "fr");
  press("Films and series"); await sleep(100); f.first = !strip.hidden && !!$("input[type=password]");
  $("input[type=password]").value = " bad "; press("Keep key"); f.refused = await waitFor("a refused key", () => $$("p").map(p => p.textContent).find(t => /accept/.test(t)));
  $("input[type=password]").value = "good-key"; press("Keep key"); await waitFor("the services", () => $$("label input").length === 2);
  f.services = $$("label").filter(l => l.querySelector("input")).map(l => l.textContent); for (const x of $$("label input")) x.click();
  await picture(win, "settings");
  const names = () => $$(".card .name").map(x => x.textContent);
  press("Done"); await waitFor("what is popular", () => names().length); f.open = names();
  $("input[type=search]").value = "animated films from the 90s"; press("Search"); await waitFor("a kind", () => names()[0]?.startsWith("animation")); f.kinds = names();
  f.chips = $$(".chips button[aria-pressed=true]").map(x => x.textContent); f.years = $$(".chips select")[0].value; await picture(win, "browse");
  $(".cards").scrollLeft = 99999; await waitFor("the next page", () => names().length > 8); f.more = names().length;
  press("Comedy"); await waitFor("two kinds", () => /comedy/.test(names()[0])); f.chip = names()[0];
  $("input[type=search]").value = "a lamp"; press("Search"); await waitFor("cards", () => names()[0] === "a lamp");
  f.cards = $$(".card").map(c => [c.querySelector(".name").textContent, c.querySelector(".line").textContent]);
  f.picture = await waitFor("a picture", () => $("img").naturalWidth > 0);
  $(".card button").click(); f.where = $$(".where:not([hidden]) button").map(x => x.textContent);
  await picture(win, "films"); press("Close"); b.focus();
  at("#/find/river"); await waitFor("the strip by itself", () => !strip.hidden, 8000); f.auto = true; f.stole = strip.contains(d.activeElement);
  const tip = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor); tip.beginInputTransactionForTests(win);
  const tab = new win.KeyboardEvent("", { key: "Tab", code: "Tab", keyCode: 9 }); tip.keydown(tab); tip.keyup(tab); await sleep(300);
  f.tab = d.activeElement.querySelector?.(".name")?.textContent ?? d.activeElement.localName;
  at("#/home"); await waitFor("the strip gone", () => strip.hidden, 8000); f.gone = true;
  at("#/find/river"); await waitFor("the strip again", () => !strip.hidden, 8000);
  const before = b.currentURI.spec; second().click();
  f.service = await waitFor("the service's page", () => /^service \[/.test(shown().contentTitle) && shown().contentTitle);
  move(50, 300); move(90, 330); await sleep(200); f.bar2 = [...bar.querySelectorAll("button:not([hidden])")].map(x => x.textContent);
  await picture(win, "service"); press("Back to YouTube"); f.back = [win.gBrowser.tabs.length, shown() === b && b.currentURI.spec === before];
  at("#/home"); at("#/find/river"); await waitFor("the strip once more", () => !strip.hidden, 8000);
  second().click(); await waitFor("the service again", () => /^service \[/.test(shown().contentTitle));
  at("#/play"); f.forward = await waitFor("the video in front", () => shown() === b && win.gBrowser.tabs.length, 12000);
}
