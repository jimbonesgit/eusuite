/* store_shots.py: opens a few screens inside a headless copy of eubrowser and draws them. Never part of an install. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { PlacesUtils } from "resource://gre/modules/PlacesUtils.sys.mjs";
import { PAGE } from "resource://eubrowser-newtab/EubrowserNewtab.sys.mjs";
const sleep = ms => new Promise(r => setTimeout(r, ms));
export function start(to) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const r = {}; run(win, to, r).catch(e => { r.error = String(e) + "\n" + (e.stack || ""); }).then(async () => { await IOUtils.writeJSON(PathUtils.join(to, "done.json"), r); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); });
  }, "browser-delayed-startup-finished");
}
async function run(win, to, r) {
  const sites = JSON.parse(Services.env.get("EUBROWSER_SITES")), gB = win.gBrowser, sys = { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() };
  const shot = async name => {
    await sleep(1200); gB.selectedBrowser.renderLayers = true;
    const bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black"), c = new win.OffscreenCanvas(bmp.width, bmp.height); c.getContext("2d").drawImage(bmp, 0, 0);
    await IOUtils.write(PathUtils.join(to, name + ".png"), new Uint8Array(await (await c.convertToBlob({ type: "image/png" })).arrayBuffer())); r[name] = [bmp.width, bmp.height];
  };
  const go = async (b, u) => { b.fixupAndLoadURIString(u, sys); await sleep(1500); };
  win.resizeTo(1680, 1050);
  const visits = n => Array.from({ length: n }, (_, i) => ({ transition: PlacesUtils.history.TRANSITIONS.TYPED, date: new Date(Date.now() - (i + 1) * 3600e3) }));
  await PlacesUtils.history.insertMany(sites.map(([url, title], i) => ({ url, title, visits: visits(40 - i * 3) })));
  await Cc["@mozilla.org/places/frecency-recalculator;1"].getService(Ci.nsIObserver).wrappedJSObject.recalculateAnyOutdatedFrecencies();
  const B = PlacesUtils.bookmarks, mark = (p, i, title) => B.insert({ parentGuid: p, url: sites[i][0] + "p/" + encodeURIComponent(title), title }), fold = async (title, l) => { const f = await B.insert({ parentGuid: B.toolbarGuid, type: B.TYPE_FOLDER, title }); for (const [i, t] of l) await mark(f.guid, i, t); };
  await mark(B.toolbarGuid, 5, "Rye, slowly"); await fold("Trips", [[4, "The island in winter"], [1, "Night trams"]]); await fold("Garden", [[2, "What to sow in January"]]); await mark(B.toolbarGuid, 9, "A lamp from a jar"); await fold("Music", [[3, "Winter songs"], [6, "Night Radio"]]);
  const pages = [[0, "Who keeps the harbour lit at night"], [4, "The island in winter"], [5, "Rye, slowly"], [8, "High water, Thursday"], [3, "Winter songs"], [1, "The last tram"], [9, "A lamp from a jar"]];
  // every site once, for its picture
  for (const [u] of sites) await go(gB.selectedBrowser, u).then(() => {});
  await PlacesUtils.history.insertMany(pages.map(([i, title], k) => ({ url: sites[i][0] + "p/" + encodeURIComponent(title), title, visits: [{ date: new Date(Date.now() - k * 1000) }] })));
  for (const [i, title] of pages) { const { promise, resolve } = Promise.withResolvers(); PlacesUtils.favicons.setFaviconForPage(Services.io.newURI(sites[i][0] + "p/" + encodeURIComponent(title)), Services.io.newURI(sites[i][0] + "icon.svg"), Services.io.newURI("data:image/svg+xml," + encodeURIComponent(await (await fetch(sites[i][0] + "icon.svg")).text())))?.then?.(resolve, resolve) ?? resolve(); await promise; }
  Services.prefs.setStringPref("eubrowser.newtab.layout", JSON.stringify({ v: 1, tiles: [{ id: "search", x: 2, y: 0, w: 8, h: 1 }, { id: "site1", x: 1, y: 2, w: 2, h: 4, url: sites[0][0], title: sites[0][1] }, { id: "sites", x: 3, y: 2, w: 8, h: 4 }, { id: "bookmarks", x: 1, y: 6, w: 5, h: 5 }, { id: "visited", x: 6, y: 6, w: 5, h: 5 }] }));
  await go(gB.selectedBrowser, PAGE); await shot("eubrowser-newtab");
  gB.selectedBrowser.messageManager.loadFrameScript("data:,content.document.querySelector('%23arrange').click()", false); await shot("eubrowser-arrange");
  Services.prefs.setBoolPref("sidebar.verticalTabs", true); Services.prefs.setBoolPref("browser.urlbar.trimURLs", false); Services.prefs.setIntPref("browser.uidensity", 1);
  for (const i of [1, 2, 4, 5, 6]) { const t = gB.addTab(sites[i][0], sys); await sleep(400); if (i < 3) gB.pinTab(t); }
  const t = gB.addTab(sites[0][0], sys); gB.selectedTab = t; await sleep(2500);
  try { const s = win.SidebarController; if (s?.sidebarMain) s.sidebarMain.expanded = true; await s?.setUIState?.({ ...s.getUIState(), launcherExpanded: true }); } catch (e) { r.side = String(e); }
  await shot("eubrowser-sidetabs");
}
