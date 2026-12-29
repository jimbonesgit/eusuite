/* Presses "Find an archived version" from inside a headless eubrowser, for archive_test.py.
 * Never part of an install: the test lays it onto a COPY of the engine. The page and the "archive" are both the
 * test's own stand-in on 127.0.0.1; web.archive.org is never asked. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { address, testOrigin } from "resource://eubrowser-menu/EubrowserArchive.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 20000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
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

const sys = () => Services.scriptSecurityManager.getSystemPrincipal();
async function show(win, url) {
  const g = win.gBrowser;
  const tab = g.selectedTab = g.addTab(url, { triggeringPrincipal: sys() });
  await waitFor("the page " + url, () => tab.linkedBrowser.currentURI.spec === url && !tab.linkedBrowser.webProgress.isLoadingDocument);
  return tab;
}
async function seen(standIn) { return (await (await fetch(standIn + "/seen")).json()); }

/** A picture of the menu's rows, for looking at by hand (a window's picture holds no popup, so a copy of the open
 *  menu is laid over the window for it): only where EUBROWSER_ARCHIVE_SHOTS names a folder. */
async function shot(win, b) {
  const to = Services.env.get("EUBROWSER_ARCHIVE_SHOTS"); if (!to) return;
  const over = win.document.createElement("div"), h = b.closest("panelview").getBoundingClientRect();
  over.setAttribute("style", `position:fixed;z-index:9999;top:0;right:0;width:${h.width}px;background:Menu;color:MenuText`);
  for (const row of b.parentNode.children) over.append(row.cloneNode(true));
  win.document.body.append(over);
  await sleep(500);
  const bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black"), c = new win.OffscreenCanvas(bmp.width, bmp.height);
  c.getContext("2d").drawImage(bmp, 0, 0);
  await IOUtils.write(PathUtils.join(to, "archive-menu.png"), new Uint8Array(await (await c.convertToBlob({ type: "image/png" })).arrayBuffer()));
  over.remove();
}

/** The app menu opened as a press on ≡ opens it, what the button says, and the menu closed again. */
async function inMenu(win, then) {
  const doc = win.document;
  win.PanelUI.show();
  const popup = await waitFor("the app menu", () => { const p = doc.getElementById("appMenu-popup"); return p && p.state === "open" && p; });
  const b = doc.getElementById("eubrowser-appmenu-archive");
  const r = b ? { there: true, label: b.getAttribute("label"), off: b.getAttribute("disabled") === "true", tip: b.getAttribute("tooltiptext"),
                  under: b.previousElementSibling?.id || null, shown: b.getBoundingClientRect().height > 0 } : { there: false };
  if (b && !then) await shot(win, b);
  if (b && then) await then(b);
  win.PanelMultiView.hidePopup(popup);
  await sleep(300);
  return r;
}

async function run(win) {
  const standIn = Services.env.get("EUBROWSER_ARCHIVE_STANDIN");
  const r = {};
  // the rule alone, with the real host: only looked at as text
  r.rule = {
    https: address("https://example.org/a/b?c=d&e=f#g"),
    http: address("http://example.org/"),
    secret: address("https://jim:made-up-word@example.org/x"),
    about: address("about:config"), file: address("file:///home/made/up.html"), data: address("data:text/html,hello"),
    js: address("javascript:alert(1)"), empty: address(""), none: address(null), ext: address("moz-extension://abc/page.html"),
    viewSource: address("view-source:https://example.org/"),
  };
  let refused = false; try { testOrigin("https://web.archive.org"); } catch (e) { refused = true; }
  let refused2 = false; try { testOrigin("http://127.0.0.1:80/x"); } catch (e) { refused2 = true; }
  r.standInOnly = refused && refused2;
  testOrigin(standIn);

  // a web page in front
  const page = standIn + "/page.html?word=made-up&n=1";
  const tab = await show(win, page);
  const g = win.gBrowser;
  r.tabsBefore = g.tabs.length;
  r.web = await inMenu(win, null);
  await sleep(1500);
  r.askedBeforePress = (await seen(standIn)).filter(p => p.startsWith("/web/"));
  // the press
  await inMenu(win, async b => { b.doCommand(); });
  const made = await waitFor("the new tab", () => g.tabs.length === r.tabsBefore + 1 && g.selectedTab !== tab && g.selectedTab);
  await waitFor("the archive's page", () => !made.linkedBrowser.webProgress.isLoadingDocument && made.linkedBrowser.currentURI.spec.startsWith(standIn + "/web/"));
  r.opened = made.linkedBrowser.currentURI.spec;
  r.wanted = standIn + "/web/2/" + page;
  r.beside = g.tabs.indexOf(made) === g.tabs.indexOf(tab) + 1;
  r.title = made.linkedBrowser.contentTitle;
  r.askedAfterPress = (await seen(standIn)).filter(p => p.startsWith("/web/"));

  // a page that is not a web page: greyed, and a press does nothing
  await show(win, "about:robots");
  const n = g.tabs.length;
  r.notWeb = await inMenu(win, async b => { b.doCommand(); });
  await sleep(800);
  r.notWebOpened = g.tabs.length - n;

  // the Tools menu's own item follows the same rule
  const tools = win.document.getElementById("menu_ToolsPopup"), item = win.document.getElementById("eubrowser-tools-archive");
  const ask = () => tools.dispatchEvent(new win.Event("popupshowing", { bubbles: true }));
  ask();
  r.tools = { there: !!item, label: item?.getAttribute("label"), offOnAbout: item?.getAttribute("disabled") === "true" };
  g.selectedTab = tab; ask();
  r.tools.offOnWeb = item?.getAttribute("disabled") === "true";
  r.askedAtEnd = (await seen(standIn)).filter(p => p.startsWith("/web/"));
  return r;
}
