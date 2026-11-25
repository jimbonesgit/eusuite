/* Looks at eubrowser's own new tab from inside a headless eubrowser, for
 * newtab_browser_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg.
 *
 * The profile is a temporary one of the test's own. The sites it is given are
 * made-up names under ".invalid" that are only written into its history and
 * bookmarks, never opened; the one address that IS opened (in a new window)
 * is this computer itself, on a port nothing listens on. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { PAGE, liveCount } from "resource://eubrowser-newtab/EubrowserNewtab.sys.mjs";
import { AboutNewTab } from "resource:///modules/AboutNewTab.sys.mjs";
import { NewTabUtils } from "resource://gre/modules/NewTabUtils.sys.mjs";
import { PlacesUtils } from "resource://gre/modules/PlacesUtils.sys.mjs";
import { PrivateBrowsingUtils } from "resource://gre/modules/PrivateBrowsingUtils.sys.mjs";
import { SearchService } from "moz-src:///toolkit/components/search/SearchService.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 15000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(
      r => finish(resultPath, r),
      e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

/** Run a piece of script inside the page's process, with the page as `content`; its result comes back. */
let calls = 0;
function inPage(browser, code) {
  return new Promise(resolve => {
    const topic = "eubrowser-newtab-test-" + ++calls;
    const mm = browser.messageManager;
    const got = m => { mm.removeMessageListener(topic, got); resolve(m.data); };
    mm.addMessageListener(topic, got);
    mm.loadFrameScript("data:," + encodeURIComponent(
      `(async () => { const d = content.document; ${code} })().then(` +
      `r => sendAsyncMessage(${JSON.stringify(topic)}, r === undefined ? null : r), ` +
      `e => sendAsyncMessage(${JSON.stringify(topic)}, { threw: String(e) }));`), false);
    setTimeout(() => resolve({ threw: "no answer from the page" }), 8000);
  });
}

/** What the page shows. */
const look = browser => inPage(browser, `
  const text = e => e ? e.textContent : null;
  return {
    tiles: [...d.querySelectorAll(".tile")].map(t => t.dataset.id),
    sites: [...d.querySelectorAll(".sites > .site:not(.hole):not(.add)")].map(e => text(e.querySelector(".name")) + (e.classList.contains("pinned") ? "*" : "")),
    places: d.querySelectorAll(".sites > *").length,
    add: !!d.querySelector(".sites > .site.add"),
    bookmarks: [...d.querySelectorAll(".tile[data-id=bookmarks] .link")].map(l => text(l.querySelector("span:not(.pic):not(.dot)")) + (l.classList.contains("folder") ? "/" : "")),
    icons: d.querySelectorAll(".sites img").length,
    title: d.title, bar: !!d.querySelector("#bar:not([hidden])"),
    outside: content.performance.getEntriesByType("resource").map(r => r.name).filter(n => !n.startsWith("resource://eubrowser-newtab/") && !n.startsWith("data:")),
  };`);

/** Say to the browser side exactly what the page would, through the page's own door; its answer comes back. */
const tell = (browser, name, data) => inPage(browser, `
  return await new Promise(res => {
    const id = "test" + Math.random();
    const h = e => { let m; try { m = JSON.parse(e.detail); } catch (x) { return; } if (m.id === id) { content.removeEventListener("EubrowserNewtab:recv", h); res({ answer: m.answer }); } };
    content.addEventListener("EubrowserNewtab:recv", h, false, true);
    content.dispatchEvent(new content.CustomEvent("EubrowserNewtab:send", { bubbles: true, detail: JSON.stringify({ id, name: ${JSON.stringify(name)}, data: ${JSON.stringify(data)} }) }));
  });`).then(r => (r && "answer" in r ? r.answer : r));

const SITES = ["one", "two", "three"].map(n => `https://${n}.eubrowser-test.invalid/`);
const pinned = () => Array.from(NewTabUtils.pinnedLinks.links, p => (p ? p.url + (p.label ? " as " + p.label : "") : null));

/** A history and some bookmarks for the temporary profile (a new one has neither). */
async function seed() {
  const visits = n => Array.from({ length: n }, (_, i) => ({ transition: PlacesUtils.history.TRANSITIONS.TYPED, date: new Date(Date.now() - (i + 1) * 3600e3) }));
  await PlacesUtils.history.insertMany(SITES.map((url, i) => ({ url, title: "Site " + (i + 1), visits: visits(30 - i * 8) })));
  await Cc["@mozilla.org/places/frecency-recalculator;1"].getService(Ci.nsIObserver).wrappedJSObject.recalculateAnyOutdatedFrecencies();
  const B = PlacesUtils.bookmarks;
  await B.insert({ parentGuid: B.toolbarGuid, url: "https://marked.eubrowser-test.invalid/", title: "Marked" });
  const folder = await B.insert({ parentGuid: B.toolbarGuid, type: B.TYPE_FOLDER, title: "Trips" });
  await B.insert({ parentGuid: folder.guid, url: "https://inside.eubrowser-test.invalid/", title: "Inside" });
  await B.insert({ parentGuid: folder.guid, url: "javascript:void(0)", title: "A bookmarklet" });
  await B.insert({ parentGuid: B.menuGuid, url: "https://menu.eubrowser-test.invalid/", title: "In the menu" });
  return folder.guid;
}

async function run(win) {
  const out = {};
  const pref = (name, kind = "Bool") => { try { return Services.prefs["get" + kind + "Pref"](name); } catch (e) { return null; } };
  out.on = pref("eubrowser.newtab.grid");
  out.onIsDefault = !Services.prefs.prefHasUserValue("eubrowser.newtab.grid");
  out.page = PAGE;
  out.newTabURL = AboutNewTab.newTabURL;
  out.windowNewTabURL = win.BROWSER_NEW_TAB_URL;
  out.homeDefault = Services.prefs.getDefaultBranch("").getStringPref("browser.startup.homepage", "");
  // Mozilla's content on the new tab, whichever new tab it is: what a person gets unless they turn it on.
  const AS = "browser.newtabpage.activity-stream.";
  out.mozilla = Object.fromEntries(["feeds.section.topstories", "showWeather", "showSponsored", "showSponsoredTopSites", "showSponsoredCheckboxes",
    "discoverystream.promoCard.visible", "widgets.pictureOfTheDay.enabled"].map(n => [n, pref(AS + n)]));

  // Let the window finish starting first. A fresh profile opens a first-run
  // dialog over the window a moment AFTER it reports ready; a tab opened
  // before it is closed either loses the address bar's focus to the page
  // (Firefox's own about:newtab did too) or is not brought to the front at
  // all. A real profile has no such dialog.
  await sleep(3000);
  out.dialogOpen = !!win.gDialogBox?.isOpen;
  for (let i = 0; i < 20 && win.gDialogBox?.isOpen; i++) { win.gDialogBox.dialog?.close(); await sleep(250); }
  const tripsGuid = out.on ? await seed() : null;
  // The new tab Firefox keeps ready in the window (ours readies one as the window starts).
  const ready = win.gBrowser.preloadedBrowser;
  out.preloaded = ready ? ready.currentURI.spec : null;
  // A new tab, opened as Ctrl+T opens it.
  win.BrowserCommands.openTab();
  out.preloadUsed = !!ready && win.gBrowser.selectedBrowser === ready;
  let browser;
  try {
    await waitFor("the new tab", () => {
      browser = win.gBrowser.selectedBrowser;
      return browser.currentURI.spec === win.BROWSER_NEW_TAB_URL && !browser.webProgress?.isLoadingDocument;
    });
  } catch (e) {
    throw new Error(e.message + ": tabs " + JSON.stringify(win.gBrowser.tabs.map(t => [t.linkedBrowser.currentURI.spec, t.selected, !!t.linkedBrowser.webProgress?.isLoadingDocument])));
  }
  await sleep(1500);
  out.loaded = browser.currentURI.spec;
  out.remoteType = browser.remoteType;
  out.principal = browser.contentPrincipal.origin;
  out.urlbarValue = win.gURLBar.value;
  // Where the typing goes, whether or not the window itself is the active one
  // (a headless window may never be): the element that holds focus in it.
  out.urlbarHoldsFocus = win.document.activeElement === win.gURLBar.inputField;
  out.focusedTag = win.document.activeElement?.localName + "#" + (win.document.activeElement?.id || "");
  out.tabTitle = win.gBrowser.selectedTab.label;
  out.live = liveCount();

  if (out.on && out.loaded === PAGE) {
    const steps = (out.steps = {});
    const seen = async () => { await sleep(700); return look(browser); };
    out.seen = await waitFor("the sites on the page", async () => { const s = await look(browser); return s?.sites?.length >= 3 && s; }, 12000).catch(() => look(browser));

    // Firefox keeps its own new-tab machinery running behind any new tab (it feeds the address bar's
    // list of top sites too), but starts it only once its terms-of-use step has settled, which a
    // temporary profile's does not within the test: start it as a settled profile has it.
    steps.firefoxStarted = AboutNewTab.activityStream ? "already" : await Promise.race([AboutNewTab.onBrowserReady().then(() => "started", e => String(e)), sleep(8000).then(() => "did not start")]);
    await sleep(1500);

    // Pin the second site in the first place, under a name of the person's own.
    steps.pin = { answer: await tell(browser, "Pin", { url: SITES[1], title: "Second", index: 0 }), pins: pinned(), seen: (await seen()).sites };
    // What is not a web address is refused, and changes nothing.
    steps.refused = {
      answers: [
        await tell(browser, "Pin", { url: "javascript:alert(1)", title: "x", index: 0 }),
        await tell(browser, "Pin", { url: "file:///etc/passwd", title: "x", index: 0 }),
        await tell(browser, "Pin", { url: SITES[2], title: "x", index: -1 }),
        await tell(browser, "Pin", { url: SITES[2], title: "x", index: "0" }),
        await tell(browser, "Edit", { was: "about:config", url: SITES[2], title: "x", index: 0 }),
        await tell(browser, "Dismiss", { url: "chrome://browser/content/browser.xhtml" }),
        await tell(browser, "Open", { url: "about:config", where: "window" }),
        await tell(browser, "Open", { url: SITES[0], where: "tabshifted" }),
        await tell(browser, "Folder", { folder: "../../../etc" }),
        await tell(browser, "Nonsense", {}),
      ],
      pins: pinned(),
    };
    // Edit it: a new name and address, the same place.
    steps.edit = { answer: await tell(browser, "Edit", { was: SITES[1], url: SITES[1] + "timetable", title: "Renamed", index: 0 }), pins: pinned(), seen: (await seen()).sites };
    // Pin another where the first stands: the first moves along.
    steps.pinBefore = { answer: await tell(browser, "Pin", { url: SITES[2], title: "", index: 0 }), pins: pinned(), seen: (await seen()).sites };
    // Dismiss one that is pinned, and one that is not.
    steps.dismiss = {
      answers: [await tell(browser, "Dismiss", { url: SITES[2] }), await tell(browser, "Dismiss", { url: SITES[0] })],
      blocked: [SITES[2], SITES[0]].map(url => NewTabUtils.blockedLinks.isBlocked({ url })),
      pins: pinned(), seen: (await seen()).sites,
    };
    // Undo both: the pinned one back where it was.
    steps.undismiss = {
      answers: [await tell(browser, "Undismiss", { url: SITES[2], title: "", pinned: true, index: 0 }), await tell(browser, "Undismiss", { url: SITES[0], title: "", pinned: false, index: 2 })],
      blocked: [SITES[2], SITES[0]].map(url => NewTabUtils.blockedLinks.isBlocked({ url })),
      pins: pinned(), seen: (await seen()).sites,
    };
    steps.unpin = { answer: await tell(browser, "Unpin", { url: SITES[2] }), pins: pinned(), seen: (await seen()).sites };
    // Firefox's own list of top sites (its new tab, the address bar's empty list) heard of the pin.
    steps.firefoxKnows = AboutNewTab.getTopSites().filter(s => s?.isPinned).map(s => s.url);
    // A site placed on the page as a tile of its own: kept in OUR arrangement, not in Firefox's pinned list,
    // and not shown among the sites as well; taken off the page it is one of the sites again.
    const base = [{ id: "search", x: 2, y: 0, w: 8, h: 1 }, { id: "sites", x: 1, y: 2, w: 10, h: 4 }, { id: "bookmarks", x: 1, y: 6, w: 10, h: 3 }];
    const pinsBefore = pinned();
    const placed = (steps.placed = {});
    placed.answer = await tell(browser, "Save", { layout: { v: 1, tiles: [...base, { id: "site1", url: SITES[0], title: "Mine", x: 0, y: 0, w: 2, h: 3, extra: "x" }] } });
    placed.kept = Services.prefs.getStringPref("eubrowser.newtab.layout", "");
    placed.pinsSame = JSON.stringify(pinned()) === JSON.stringify(pinsBefore);
    placed.sites = (await seen()).sites;
    placed.refused = await tell(browser, "Save", { layout: { v: 1, tiles: [...base, { id: "site1", url: "javascript:alert(1)", title: "x", x: 0, y: 0, w: 1, h: 2 }] } });
    placed.afterRefused = Services.prefs.getStringPref("eubrowser.newtab.layout", "");
    const again = await tell(browser, "Load", { kinds: ["sites"] });
    placed.loaded = { tile: again?.layout?.tiles?.find(t => t.id === "site1") || null, icons: Object.keys(again?.icons || {}), sites: (again?.sites || []).filter(Boolean).map(x => x.url) };
    placed.back = await tell(browser, "Save", { layout: null });
    placed.sitesBack = (await seen()).sites;
    placed.blocked = NewTabUtils.blockedLinks.isBlocked({ url: SITES[0] });

    // A search shortcut as Firefox pins them ("@…"): shown among the sites, a press starts a search with that engine.
    const search = (steps.search = {});
    const engine = (await SearchService.getAppProvidedEngines().catch(() => []))?.find(e => (e.aliases || []).some(a => a.startsWith("@")));
    search.alias = engine ? engine.aliases.find(a => a.startsWith("@")) : null;
    if (search.alias) {
      NewTabUtils.pinnedLinks.pin({ url: "https://search.eubrowser-test.invalid/", label: search.alias, searchTopSite: true }, 5);
      search.shown = ((await tell(browser, "Load", { kinds: ["sites"] }))?.sites || []).filter(x => x && x.search).map(x => [x.title, x.search, x.pinned]);
      search.answer = await tell(browser, "Fill", { label: search.alias });
      await sleep(500);
      search.mode = win.gURLBar.searchMode?.engineName || null;
      search.engine = engine.name;
      search.refused = [await tell(browser, "Fill", { label: "@nonesuch" }), await tell(browser, "Fill", { label: "javascript:alert(1)" })];
      win.gURLBar.searchMode = null;
      win.gURLBar.handleRevert?.();
      NewTabUtils.pinnedLinks.unpin({ url: "https://search.eubrowser-test.invalid/" });
    }

    // Bookmarks: where the tile starts, a folder, and nothing that is not a folder.
    const names = v => v && v.items && v.items.map(i => (i.folder ? i.title + "/" : i.title));
    const top = await tell(browser, "Folder", { folder: null });
    const trips = await tell(browser, "Folder", { folder: tripsGuid });
    const menu = await tell(browser, "Folder", { folder: "menu________" });
    steps.bookmarks = { top: names(top), trips: names(trips), tripsUp: trips?.up ?? null, menu: names(menu), gone: await tell(browser, "Folder", { folder: "AAAAAAAAAAAA" }) };

    // A site's own menu on the real page.
    steps.menu = await inPage(browser, `
      const go = d.querySelector(".sites .site .go");
      const r = go.getBoundingClientRect();
      const ev = new content.MouseEvent("contextmenu", { bubbles: true, cancelable: true, clientX: r.left + 10, clientY: r.top + 10 });
      go.dispatchEvent(ev);
      const m = d.querySelector("#menu");
      const words = [...m.children].map(b => b.localName === "hr" ? "|" : b.textContent);
      const open = !m.hidden;
      m.dispatchEvent(new content.KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      return { prevented: ev.defaultPrevented, open, words, closed: m.hidden };`);

    // A new window and a new private window, as the menu asks for them (this computer itself; nothing listens there).
    const count = () => Array.from(Services.wm.getEnumerator("navigator:browser")).length;
    const before = count();
    const opens = (steps.open = { answers: [] });
    for (const where of ["window", "private"]) {
      const had = new Set(Services.wm.getEnumerator("navigator:browser"));
      opens.answers.push(await tell(browser, "Open", { url: "http://127.0.0.1:9/eubrowser-newtab-test", where }));
      const w = await waitFor("the " + where + " window", () => Array.from(Services.wm.getEnumerator("navigator:browser")).find(x => !had.has(x) && x.gBrowser)).catch(() => null);
      opens[where] = w ? { private: PrivateBrowsingUtils.isWindowPrivate(w) } : null;
      w?.close();
    }
    await waitFor("the windows to close", () => count() === before).catch(() => {});
  }

  // A private window keeps Firefox's own page.
  const priv = win.OpenBrowserWindow({ private: true });
  await waitFor("the private window", () => priv.gBrowser && priv.BROWSER_NEW_TAB_URL);
  out.privateNewTabURL = priv.BROWSER_NEW_TAB_URL;
  priv.close();
  return out;
}
