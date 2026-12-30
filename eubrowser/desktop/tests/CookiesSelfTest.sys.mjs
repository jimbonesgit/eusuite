/* Opens the stand-in consent boxes of cookies_test.py in a headless eubrowser and says what happened.
 * Never part of an install: the test lays it onto a COPY of the engine. Every page is the test's own, on 127.0.0.1
 * under made-up *.localhost names; no real site is opened. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { refusedIn } from "resource://eubrowser-menu/EubrowserCookies.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 20000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(150); }
  throw new Error("timed out: " + what);
}

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

/** Whether a consent box is on the page to be seen: any of the stand-ins' boxes with a height. */
async function onScreen(tab) {
  return new Promise(done => {
    const mm = tab.linkedBrowser.messageManager;
    mm.addMessageListener("eu-test:box", function got(m) { mm.removeMessageListener("eu-test:box", got); done(m.data); });
    mm.loadFrameScript("data:,sendAsyncMessage('eu-test:box', !!(content.document.querySelector('[id*=banner],[id*=cookie_box],[id*=gdpr_area]') || {}).offsetHeight)", false);
  });
}
/** Whether the page moves when the wheel is turned over it. */
async function scrolls(tab) {
  return new Promise(done => {
    const mm = tab.linkedBrowser.messageManager;
    mm.addMessageListener("eu-test:scroll", function got(m) { mm.removeMessageListener("eu-test:scroll", got); done(m.data); });
    mm.loadFrameScript("data:,(" + encodeURIComponent(`function () {
      const w = content, u = w.windowUtils;
      u.sendWheelEvent(200, 200, 0, 5, 0, w.WheelEvent.DOM_DELTA_LINE, 0, 0, 5, 0);
      w.setTimeout(() => sendAsyncMessage("eu-test:scroll", w.scrollY > 0), 1200);
    }`) + ")()", false);
  });
}
/** A picture of the window, for looking at by hand: only where EUBROWSER_COOKIES_SHOTS names a folder. */
async function shot(win, name) {
  const to = Services.env.get("EUBROWSER_COOKIES_SHOTS"); if (!to) return;
  const bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black"), c = new win.OffscreenCanvas(bmp.width, bmp.height);
  c.getContext("2d").drawImage(bmp, 0, 0);
  await IOUtils.write(PathUtils.join(to, name + ".png"), new Uint8Array(await (await c.convertToBlob({ type: "image/png" })).arrayBuffer()));
}

const sys = () => Services.scriptSecurityManager.getSystemPrincipal();

async function run(win) {
  const port = Services.env.get("EUBROWSER_COOKIES_PORT");
  const pages = JSON.parse(Services.env.get("EUBROWSER_COOKIES_PAGES"));   // [name, ...]: each at http://<name>.localhost:<port>/<name>
  const waitMs = Number(Services.env.get("EUBROWSER_COOKIES_WAIT") || 17000);
  const r = { names: [], hid: [], looked: [], on: Services.prefs.getBoolPref("eubrowser.cookies.refuse", false),
              isDefault: !Services.prefs.prefHasUserValue("eubrowser.cookies.refuse") };
  Services.obs.addObserver((s, t, name) => r.names.push(name), "eubrowser-cookies-refused");
  Services.obs.addObserver((s, t, name) => r.hid.push(name), "eubrowser-cookies-hidden");
  Services.obs.addObserver((s, t, json) => { try { r.looked.push(JSON.parse(json)); } catch (e) {} }, "eubrowser-cookies-looked");
  const g = win.gBrowser, tabs = {};
  const url = n => "http://" + n + ".localhost:" + port + "/" + n;
  for (const n of pages) tabs[n] = g.addTab(url(n), { triggeringPrincipal: sys() });
  // a private window with one of them
  let priv = null;
  if (pages.includes("onetrust")) {
    priv = win.OpenBrowserWindow({ private: true });
    await waitFor("the private window", () => priv.gBrowser && priv.document.readyState === "complete");
    await sleep(1500);
    priv.gBrowser.selectedTab = priv.gBrowser.addTab("http://private.localhost:" + port + "/onetrust", { triggeringPrincipal: sys() });
  }
  // each page is in front once, early, as a page a person opens is (a tab never shown may not be laid out)
  for (const n of pages) { g.selectedTab = tabs[n]; await sleep(350); }
  await sleep(waitMs);
  // the site panel's line, for a page where a box was refused and for one where none was
  r.panel = {};
  for (const n of ["onetrust", "onetrust-acceptonly", "plain"]) {
    if (!tabs[n]) continue;
    g.selectedTab = tabs[n];
    await sleep(500);
    const one = r.panel[n] = { said: refusedIn(tabs[n].linkedBrowser)?.name ?? null, shown: await onScreen(tabs[n]) };
    await shot(win, (r.on ? "on-" : "off-") + n);
    try {
      win.document.getElementById("trust-icon-container").click();
      const popup = await waitFor("the site panel", () => { const p = win.document.getElementById("trustpanel-popup"); return p && p.state === "open" && p; }, 8000);
      const line = win.document.getElementById("eubrowser-cookies-line");
      one.line = line ? { hidden: line.hidden, text: line.textContent, drawn: line.getBoundingClientRect().height > 0 } : null;
      popup.hidePopup();
      await sleep(400);
    } catch (e) { one.error = String(e); }
  }
  for (const n of ["hide-only"]) if (tabs[n]) {
    g.selectedTab = tabs[n]; await sleep(500);
    r.panel[n] = { said: refusedIn(tabs[n].linkedBrowser)?.name ?? null, shown: await onScreen(tabs[n]) };
    await shot(win, (r.on ? "on-" : "off-") + n);
  }
  r.scrolls = {};
  for (const n of pages.filter(n => n.startsWith("long-"))) {
    g.selectedTab = tabs[n]; await sleep(500);
    r.scrolls[n] = await scrolls(tabs[n]);
    r.panel[n] = { shown: await onScreen(tabs[n]) };
    await shot(win, (r.on ? "on-" : "off-") + n);
  }
  if (priv) { priv.close(); await sleep(500); }
  return r;
}
