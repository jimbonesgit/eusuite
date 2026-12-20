/* eubrowser's new tab: a grid of the person's own sites (Jim, 2026-11-22:
 * "home made eusuite style grid with familiar bookmarks … what shows when
 * that is off which is either frequent sites or pinned sites if pinned").
 *
 * Part of eubrowser's LAYER: loaded by eubrowser.cfg, laid beside the engine
 * by the launcher, never a change to Firefox itself. It is the new tab unless
 * the person switched on "Firefox's own new tab" (eubrowser options), which
 * turns eubrowser.newtab.grid off; "Blank new tab" still gives a blank one.
 *
 * When it is on:
 *   - a new tab and the home page open resource://eubrowser-newtab/newtab.html
 *     (newtab.html/.css/.js + grid.mjs in this folder) through Firefox's own
 *     door for that, AboutNewTab.newTabURL — the one an extension's new tab
 *     uses, so the address bar stays empty and focused exactly as before, and
 *     an extension that sets its own new tab still wins;
 *   - a new tab is kept loaded and ready in each window before it is asked
 *     for, as Firefox keeps its own (see preload() below);
 *   - a private window keeps Firefox's private-browsing page;
 *   - the home page changes only as a DEFAULT: a home page the person chose
 *     in Settings is theirs and stays.
 *
 * The page is an ordinary web-content page (its own site, so its own
 * process); it can do nothing a web page cannot. This module hands it, on
 * request, only what it shows — the person's sites (pinned ones at their
 * place, the most visited in the places left), their bookmarks (the toolbar
 * first, folders opened one at a time), their recent visits — keeps the
 * arrangement in the profile (eubrowser.newtab.layout), and does for it the
 * few things a page cannot: pin, unpin, edit and dismiss a site, open one in
 * a new or a private window, hand typing to the address bar. Everything the
 * page says is checked here before it is acted on.
 *
 * Pinned and dismissed sites are kept where Firefox keeps them
 * (NewTabUtils.pinnedLinks / blockedLinks), so Firefox's own new tab, should
 * the person go back to it, shows the same sites.
 *
 * Nothing here asks the network for anything: no stories, no weather, nothing
 * paid, nothing of Mozilla's content services. Nothing is reported anywhere.
 */

import { pinAt, unpinned, merged, isSite } from "./grid.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  AboutNewTab: "resource:///modules/AboutNewTab.sys.mjs",
  NewTabPagePreloading: "moz-src:///browser/components/tabbrowser/NewTabPagePreloading.sys.mjs",
  NewTabUtils: "resource://gre/modules/NewTabUtils.sys.mjs",
  PlacesUtils: "resource://gre/modules/PlacesUtils.sys.mjs",
  PrivateBrowsingUtils: "resource://gre/modules/PrivateBrowsingUtils.sys.mjs",
  SearchService: "moz-src:///toolkit/components/search/SearchService.sys.mjs",
});

export const PAGE = "resource://eubrowser-newtab/newtab.html";
const PREF_ON = "eubrowser.newtab.grid";
const PREF_LAYOUT = "eubrowser.newtab.layout";
// Firefox's own settings this stays in step with.
const PREF_HOME = "browser.startup.homepage";
const PREF_EXT = "browser.newtab.extensionControlled";
const PREF_NEWTAB = "browser.newtabpage.enabled"; // false = the person wants a blank new tab
const PREF_PINNED = "browser.newtabpage.pinned";
const PREF_BLOCKED = "browser.newtabpage.blocked";

const KINDS = ["sites", "bookmarks", "visited"];
const LIST_MAX = 24;
const SITES_MAX = 60; // twelve grid rows of ten: the most the sites tile can show
const FOLDER_MAX = 150;
const URL_MAX = 2000;
const TITLE_MAX = 200;
// The bookmark folders the page may open by name, and what the page calls them.
const ROOTS = { toolbar_____: "Bookmarks", menu________: "Bookmarks menu", unfiled_____: "Other bookmarks", mobile______: "Mobile bookmarks" };

let started = false;
let stockHome = null; // Firefox's own default home page, to put back
const live = new Set(); // the page actors now open

export const isOn = () => Services.prefs.getBoolPref(PREF_ON, false) && Services.prefs.getBoolPref(PREF_NEWTAB, true);

/** Called once by eubrowser.cfg, which has already mapped resource://eubrowser-newtab/ to this folder. */
export function init() {
  if (started) return;
  started = true;

  ChromeUtils.registerWindowActor("EubrowserNewtab", {
    parent: { esModuleURI: "resource://eubrowser-newtab/EubrowserNewtabParent.sys.mjs" },
    child: {
      esModuleURI: "resource://eubrowser-newtab/EubrowserNewtabChild.sys.mjs",
      events: { "EubrowserNewtab:send": { wantUntrusted: true } },
    },
    matches: ["resource://eubrowser-newtab/*"],
    // The page lives in a web page process, so everything it says is treated
    // as untrusted: see "what the page may ask" below. Nothing else.
    safeForUntrustedWebProcess: true,
  });

  Services.prefs.addObserver(PREF_ON, () => apply());
  Services.prefs.addObserver(PREF_NEWTAB, () => apply());
  // Pinned or dismissed anywhere (here, Firefox's own page, another window): every open page follows.
  Services.prefs.addObserver(PREF_PINNED, () => pushSites());
  Services.prefs.addObserver(PREF_BLOCKED, () => pushSites());
  Services.obs.addObserver(preloadFirst, "browser-delayed-startup-finished");
  try {
    apply();
  } catch (e) {
    // This runs as the settings are first read; should Firefox's new-tab
    // module not load that early, do it just before the first window instead.
    const later = () => {
      Services.obs.removeObserver(later, "final-ui-startup");
      try { apply(); } catch (err) { console.error("eubrowser new tab:", err); }
    };
    Services.obs.addObserver(later, "final-ui-startup");
  }
}

/** Point the new tab and the default home page at our page, or back at Firefox's. */
function apply() {
  const defaults = Services.prefs.getDefaultBranch("");
  const A = lazy.AboutNewTab;
  if (isOn()) {
    if (!A.newTabURLOverridden) A.newTabURL = PAGE;
    if (stockHome === null) stockHome = defaults.getStringPref(PREF_HOME, "about:home");
    defaults.setStringPref(PREF_HOME, PAGE);
    // Firefox's own rule for a new tab that is not its own: private windows
    // keep about:privatebrowsing (utilityOverlay.js, BROWSER_NEW_TAB_URL).
    defaults.setBoolPref(PREF_EXT, true);
  } else {
    if (A.newTabURL === PAGE) A.resetNewTabURL();
    if (stockHome !== null) {
      defaults.setStringPref(PREF_HOME, stockHome);
      defaults.setBoolPref(PREF_EXT, false);
      stockHome = null;
    }
  }
  preload();
}

// ── a new tab ready before it is asked for ────────────────────────────────
/* Firefox keeps one new tab loaded, unseen, in each window, and a new tab
 * just shows it (NewTabPagePreloading). It does that only for its own page:
 * its `enabled` says no as soon as another page is the new tab (as for an
 * extension's). So each of our new tabs was loaded from nothing when it was
 * opened. Here the same rule also says yes for our page, so Firefox keeps
 * ours ready exactly as it keeps its own; "browser.newtab.preload" false
 * still stops it, and an extension's new tab is still never kept ready. */
let preloadDone = false;
function preload() {
  const P = lazy.NewTabPagePreloading;
  if (!preloadDone) {
    preloadDone = true;
    const stock = Object.getOwnPropertyDescriptor(P, "enabled");
    if (stock?.get && stock.configurable) {
      Object.defineProperty(P, "enabled", {
        configurable: true,
        enumerable: stock.enumerable,
        get() {
          return stock.get.call(this) ||
            (this.prefEnabled && this.newTabEnabled && isOn() && lazy.AboutNewTab.newTabURL === PAGE);
        },
      });
    }
  }
  // When the new tab changes while windows are open, a tab kept ready with the old page is let go.
  for (const win of Services.wm.getEnumerator("navigator:browser")) {
    const b = win.gBrowser?.preloadedBrowser;
    if (b && b.currentURI?.spec !== win.BROWSER_NEW_TAB_URL) P.removePreloadedBrowser(win);
  }
}

/* Firefox makes its first ready tab only after a tab has been opened, so the
 * first new tab in each window was still loaded from nothing; this readies
 * one as each window finishes starting, once the window is idle. */
function preloadFirst(win) {
  if (!isOn() || !win?.requestIdleCallback) return;
  win.requestIdleCallback(() => {
    try {
      if (!win.closed && win.gBrowser) lazy.NewTabPagePreloading.maybeCreatePreloadedBrowser(win);
    } catch (e) {
      console.error("eubrowser new tab:", e);
    }
  }, { timeout: 3000 });
}

// ── what the page may ask ─────────────────────────────────────────────────

export function opened(actor) { live.add(actor); }
export function closed(actor) { live.delete(actor); }
export const liveCount = () => live.size; // for tests/newtab_browser_test.py

function mine(actor) {
  if (!isOn()) return false;
  try {
    return actor.manager.documentURI.spec.split(/[?#]/)[0] === PAGE && !actor.browsingContext.parent;
  } catch (e) {
    return false;
  }
}

export async function onLoad(actor, data) {
  if (!mine(actor)) return null;
  const out = { layout: storedLayout(), privateWindows: !!lazy.PrivateBrowsingUtils.enabled };
  // What the page asked for, and what the person's own arrangement shows: the
  // page asks before it knows that arrangement, and a second round would hold
  // its first drawing back.
  const shows = new Set((out.layout?.tiles || []).map(t => t.id));
  const asked = Array.isArray(data?.kinds) ? data.kinds : [];
  const want = KINDS.filter(k => asked.includes(k) || shows.has(k));
  // The icons of the sites placed as tiles of their own (the arrangement keeps only address and name).
  out.icons = {};
  const placedIcons = (out.layout?.tiles || []).filter(t => t.url).map(async t => { out.icons[t.url] = await icon(t.url); });
  // All at once, not one after another: the page draws when the slowest is in.
  await Promise.all([...placedIcons, ...want.map(async k => {
    try {
      out[k] = await LISTS[k]();
    } catch (e) {
      console.error("eubrowser new tab:", k, e);
      out[k] = k === "bookmarks" ? null : [];
    }
  })]);
  return out;
}

export function onSave(actor, data) {
  if (!mine(actor)) return false;
  const layout = cleanLayout(data?.layout);
  if (layout) Services.prefs.setStringPref(PREF_LAYOUT, JSON.stringify(layout));
  else Services.prefs.clearUserPref(PREF_LAYOUT);
  pushSites(); // a site placed as its own tile leaves the sites tile; one taken off the page returns to it
  return true;
}

function storedLayout() {
  try {
    return cleanLayout(JSON.parse(Services.prefs.getStringPref(PREF_LAYOUT, "") || "null"));
  } catch (e) {
    return null;
  }
}

/* An arrangement from the page or from the profile → only its plain shape:
 * known field names, small whole numbers, a handful of tiles. The page's own
 * grid.mjs decides what is a sensible arrangement; this only refuses to keep
 * anything that is not one. */
export function cleanLayout(raw) {
  if (!raw || typeof raw !== "object" || !Array.isArray(raw.tiles) || raw.tiles.length > 40) return null;
  const tiles = [];
  for (const t of raw.tiles) {
    if (!t || typeof t.id !== "string" || !/^[a-z]{1,16}[0-9]{0,2}$/.test(t.id)) return null;
    const n = { id: t.id };
    for (const k of ["x", "y", "w", "h"]) {
      if (!Number.isInteger(t[k]) || t[k] < 0 || t[k] > 200) return null;
      n[k] = t[k];
    }
    // A site the person placed as a tile of its own carries its address and name; nothing else does.
    if (isSite(t.id)) {
      const site = cleanSite(t);
      if (!site) return null;
      n.url = site.url;
      n.title = site.title;
    }
    tiles.push(n);
  }
  return { v: 1, tiles };
}

/* A site from the page → only an ordinary web address of sane length and a
 * plain one-line name, or null. Nothing else the page says about a site is
 * kept. */
export function cleanSite(raw) {
  if (!raw || typeof raw.url !== "string" || raw.url.length > URL_MAX || !web(raw.url) || /\s/.test(raw.url)) return null;
  let url;
  try { url = new URL(raw.url); } catch (e) { return null; }
  if ((url.protocol !== "http:" && url.protocol !== "https:") || !url.hostname) return null;
  const title = typeof raw.title === "string" ? raw.title.replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, TITLE_MAX) : "";
  return { url: raw.url, title };
}

/** A place among the sites, from the page: a small whole number, or null. */
export const cleanPlace = v => (Number.isInteger(v) && v >= 0 && v < SITES_MAX ? v : null);

const SEARCH_NAME = /^@[\w.-]{1,40}$/;

const guid = v => (typeof v === "string" && /^[A-Za-z0-9_-]{12}$/.test(v) ? v : null);

// ── the sites ─────────────────────────────────────────────────────────────

const web = url => typeof url === "string" && /^https?:\/\//i.test(url);

async function icon(url, size = 64) {
  try {
    const f = await lazy.PlacesUtils.favicons.getFaviconForPage(Services.io.newURI(url), size);
    const d = f?.dataURI?.spec || "";
    return d.length < 200000 ? d : "";
  } catch (e) {
    return "";
  }
}

function host(url) {
  try { return Services.io.newURI(url).host.replace(/^www\./, ""); } catch (e) { return url; }
}

/** Firefox's own short name for a site ("wikipedia" for https://www.wikipedia.org/). */
function shortName(url) {
  try { return lazy.NewTabUtils.shortURL({ url }) || host(url); } catch (e) { return host(url); }
}

/* The pinned sites as Firefox keeps them: a list with holes, each entry
 * { url, label? } (+ fields of Firefox's own we carry along untouched). */
function pins() {
  return Array.from(lazy.NewTabUtils.pinnedLinks.links, p => (p && typeof p.url === "string" ? p : null));
}

function keepPins(next) {
  const P = lazy.NewTabUtils.pinnedLinks;
  // PinnedLinks has no "set the whole list"; Firefox's own TopSitesFeed
  // (_saveGroupedPins) lays a list down the same way.
  P._links = next;
  P.save();
  // Firefox's own new tab and the address bar's list of top sites follow at once.
  try {
    lazy.AboutNewTab.activityStream?.store?.feeds?.get("feeds.system.topsites")?.refresh({ broadcast: true });
  } catch (e) {}
}

/* The entry Firefox keeps for a pinned site. A name equal to Firefox's own
 * short name is not kept as a custom one. */
function pinEntry(site, was) {
  const e = { ...(was || {}), url: site.url };
  if (site.title && site.title !== shortName(site.url)) e.label = site.title;
  else delete e.label;
  return e;
}

const LISTS = {
  /* Pinned sites at their places; the most visited (never a dismissed one,
   * never a second from a site already pinned) in the places left. A search
   * shortcut Firefox pinned ("@google") is shown as Firefox shows it (Jim,
   * 2026-11-22: "search shortcuts are good"). Nothing paid exists in this
   * list at all. */
  async sites() {
    const N = lazy.NewTabUtils;
    const all = pins();
    // A site placed on the page as a tile of its own is not shown here as well.
    const placed = new Set((storedLayout()?.tiles || []).filter(t => t.url).map(t => t.url));
    const shown = all.map(p => (p && web(p.url) && !placed.has(p.url) ? p : null));
    const taken = new Set(shown.filter(p => p && !p.searchTopSite).map(p => host(p.url)));
    let frequent = [];
    try {
      // Firefox's own measure for its shortcuts (TopSitesFeed: 30 days, 5 visits).
      frequent = await N.activityStreamLinks.getTopSites({
        numItems: SITES_MAX,
        includeFavicon: false,
        topsiteFrecency: lazy.PlacesUtils.history.pageFrecencyThreshold(30, 5, false),
      });
    } catch (e) {
      console.error("eubrowser new tab: most visited", e);
    }
    frequent = frequent.filter(l => l && web(l.url) && !taken.has(host(l.url)) && !placed.has(l.url));
    const list = merged(shown, frequent, SITES_MAX);
    return Promise.all(list.map(async s => {
      if (!s) return null;
      const pinned = shown.includes(s);
      const out = { url: s.url, title: (pinned && s.label) || shortName(s.url), icon: await icon(s.url), pinned };
      // A search shortcut Firefox pinned ("@google"): a press starts a search with that engine in the address bar.
      if (pinned && s.searchTopSite && SEARCH_NAME.test(s.label || "")) out.search = s.label;
      return out;
    }));
  },

  bookmarks: () => folder(null),

  async visited() {
    const db = await lazy.PlacesUtils.promiseDBConnection();
    // (the LIKE pattern is bound: Firefox refuses a query with one written in, and the tile stood empty until 2026-12-20)
    const rows = await db.executeCached(
      `SELECT url, title FROM moz_places
       WHERE last_visit_date NOT NULL AND hidden = 0 AND url LIKE :web
       ORDER BY last_visit_date DESC LIMIT :n`, { n: LIST_MAX, web: "http%" });
    const out = rows
      .map(r => ({ url: r.getResultByName("url"), title: r.getResultByName("title") }))
      .filter(r => web(r.url))
      .map(async ({ url, title }) => ({ url, title: title || host(url), icon: await icon(url, 32) }));
    return Promise.all(out);
  },
};

let pushing = null;
/** Every open page gets the list again (once, however many changes arrive together). */
function pushSites() {
  if (!live.size || !isOn() || pushing) return;
  pushing = Promise.resolve().then(async () => {
    pushing = null;
    try {
      const list = await LISTS.sites();
      for (const actor of live) {
        try { actor.sendAsyncMessage("EubrowserNewtab:Sites", list); } catch (e) {}
      }
    } catch (e) {
      console.error("eubrowser new tab:", e);
    }
  });
}

/** Pin a site at a place (it stays there; what stood there moves along). Also how a pinned site is moved. */
export function onPin(actor, data) {
  if (!mine(actor)) return false;
  const site = cleanSite(data);
  const at = cleanPlace(data?.index);
  if (!site || at === null) return false;
  const now = pins();
  // A site the person once dismissed and now asks for is wanted again.
  lazy.NewTabUtils.blockedLinks.unblock({ url: site.url });
  keepPins(pinAt(now, pinEntry(site, now.find(p => p?.url === site.url)), at));
  pushSites();
  return true;
}

export function onUnpin(actor, data) {
  if (!mine(actor)) return false;
  const site = cleanSite(data);
  if (!site) return false;
  keepPins(unpinned(pins(), site.url));
  pushSites();
  return true;
}

/** A site's name and/or address changed: a pinned one keeps its place, another is pinned where it is shown. */
export function onEdit(actor, data) {
  if (!mine(actor)) return false;
  const was = cleanSite({ url: data?.was });
  const site = cleanSite(data);
  const at = cleanPlace(data?.index);
  if (!was || !site) return false;
  let now = pins();
  const old = now.findIndex(p => p?.url === was.url);
  if (old < 0 && at === null) return false;
  const entry = pinEntry(site, old >= 0 ? now[old] : null);
  if (site.url !== was.url) {
    lazy.NewTabUtils.blockedLinks.unblock({ url: site.url });
    now = unpinned(now, was.url);
  }
  keepPins(pinAt(now, entry, old >= 0 ? old : at));
  pushSites();
  return true;
}

/** "Do not show this site again": Firefox's own list of dismissed sites, which also unpins it. */
export function onDismiss(actor, data) {
  if (!mine(actor)) return false;
  const site = cleanSite(data);
  if (!site) return false;
  lazy.NewTabUtils.blockedLinks.block({ url: site.url }); // Firefox's own page hears of it by itself
  pushSites();
  return true;
}

/** Undo of a dismissal: shown again, and pinned back where it was if it was pinned. */
export function onUndismiss(actor, data) {
  if (!mine(actor)) return false;
  const site = cleanSite(data);
  const at = cleanPlace(data?.index);
  if (!site) return false;
  lazy.NewTabUtils.blockedLinks.unblock({ url: site.url });
  if (data?.pinned === true && at !== null) keepPins(pinAt(pins(), pinEntry(site), at));
  pushSites();
  return true;
}

function windowOf(actor) {
  const browser = actor.browsingContext.top.embedderElement;
  return browser?.documentGlobal || browser?.ownerGlobal || null; // the name changed in Firefox 160
}

/** Open a site in a new window or a new private window — the two a page cannot do by itself. */
export function onOpen(actor, data) {
  if (!mine(actor)) return false;
  const site = cleanSite(data);
  const win = windowOf(actor);
  if (!site || !win || (data?.where !== "window" && data?.where !== "private")) return false;
  const priv = data.where === "private";
  if (priv && !lazy.PrivateBrowsingUtils.enabled) return false;
  // As Firefox's own new tab opens them (PlacesFeed.openLink).
  win.openTrustedLinkIn(site.url, "window", { private: priv });
  return true;
}

/** "Bring in a window" (docs/SHARED_TABS.md §22): eubrowser's list of the other programs' windows, opened over the button
 *  ([data]: its place in the page); the one picked becomes this tab (EubrowserWindows). */
export function onWindows(actor, data) {
  if (!mine(actor)) return false;
  const win = windowOf(actor), browser = actor.browsingContext.top.embedderElement;
  const n = v => (Number.isFinite(v) ? Math.max(0, Math.min(10000, v)) : 0);
  if (!win || !browser) return false;
  try { return ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs").menuAt(win, browser, n(data?.x), n(data?.y)); }
  catch (e) { console.error("eubrowser new tab: windows", e); return false; }
}

/** A search shortcut was pressed: the address bar starts a search with that engine, as from Firefox's own page (PlacesFeed.fillSearchTopSiteTerm). */
export async function onFill(actor, data) {
  if (!mine(actor)) return false;
  const label = typeof data?.label === "string" && SEARCH_NAME.test(data.label) ? data.label : null;
  const win = windowOf(actor);
  if (!label || !win?.gURLBar) return false;
  // Only a shortcut that is really pinned, and only an engine that exists.
  if (!pins().some(p => p?.searchTopSite && p.label === label)) return false;
  const searchEngine = await lazy.SearchService.getEngineByAlias(label);
  if (!searchEngine) return false;
  win.gURLBar.search(label, { searchEngine, searchModeEntry: "topsites_newtab" });
  return true;
}

// ── bookmarks: one folder at a time ───────────────────────────────────────

/* What a bookmarks folder holds, in the person's own order: sub-folders and
 * web bookmarks. guid null = where the tile starts: the bookmarks toolbar's
 * contents, then the other places bookmarks live, each as a folder (only
 * those that hold something). */
async function folder(g) {
  const db = await lazy.PlacesUtils.promiseDBConnection();
  const kids = async parent => {
    const rows = await db.executeCached(
      `SELECT b.guid, b.type, b.title, h.url FROM moz_bookmarks b
       LEFT JOIN moz_places h ON h.id = b.fk
       WHERE b.parent = (SELECT id FROM moz_bookmarks WHERE guid = :g)
       ORDER BY b.position LIMIT :n`, { g: parent, n: FOLDER_MAX });
    const out = [];
    for (const r of rows) {
      const type = r.getResultByName("type");
      const id = r.getResultByName("guid");
      const title = r.getResultByName("title") || "";
      if (type === 2) out.push({ folder: id, title: title || "Folder" });
      else if (type === 1 && web(r.getResultByName("url"))) out.push({ url: r.getResultByName("url"), title });
    }
    return Promise.all(out.map(async i => (i.url ? { ...i, title: i.title || host(i.url), icon: await icon(i.url, 32) } : i)));
  };
  const holds = async parent => {
    const rows = await db.executeCached(
      `SELECT 1 FROM moz_bookmarks WHERE parent = (SELECT id FROM moz_bookmarks WHERE guid = :g) LIMIT 1`, { g: parent });
    return rows.length > 0;
  };

  if (!g) {
    const items = await kids("toolbar_____");
    for (const root of ["menu________", "unfiled_____", "mobile______"]) {
      if (await holds(root)) items.push({ folder: root, title: ROOTS[root] });
    }
    return { folder: null, title: ROOTS.toolbar_____, up: null, top: true, items };
  }
  if (Object.hasOwn(ROOTS, g)) return { folder: g, title: ROOTS[g], up: null, top: false, items: await kids(g) };
  const rows = await db.executeCached(
    `SELECT b.title, p.guid AS parent FROM moz_bookmarks b JOIN moz_bookmarks p ON p.id = b.parent
     WHERE b.guid = :g AND b.type = 2`, { g });
  if (!rows.length) return null;
  const parent = rows[0].getResultByName("parent");
  // "Up" from a folder on the toolbar is where the tile starts.
  return { folder: g, title: rows[0].getResultByName("title") || "Folder", up: parent === "toolbar_____" || !guid(parent) || parent === "root________" ? null : parent, top: false, items: await kids(g) };
}

export async function onFolder(actor, data) {
  if (!mine(actor)) return null;
  const g = data?.folder == null ? null : guid(data.folder);
  if (data?.folder != null && !g) return null;
  try {
    return await folder(g);
  } catch (e) {
    console.error("eubrowser new tab: bookmarks", e);
    return null;
  }
}

// ── search: the page's field hands over to the address bar ────────────────

/* Exactly what Firefox's own pages do (AboutPrivateBrowsingParent,
 * ContentSearchParent): the address bar takes the typing caret without
 * showing it, and from the first character typed it is plainly the address
 * bar that is being typed in. */
export function onSearch(actor) {
  if (!mine(actor)) return;
  const win = windowOf(actor);
  const urlBar = win?.gURLBar;
  if (!urlBar || lazy.PrivateBrowsingUtils.isWindowPrivate(win)) return;
  const tell = state => { try { actor.sendAsyncMessage("EubrowserNewtab:SearchState", state); } catch (e) {} };
  let first = true;
  urlBar.setHiddenFocus();
  tell("focused");

  const typed = () => {
    if (!first) return;
    first = false;
    urlBar.removeHiddenFocus(true);
    urlBar.handoff("");
    tell("typed");
  };
  const onKeydown = ev => {
    if (ev.key.length === 1 && !ev.altKey && !ev.ctrlKey && !ev.metaKey) typed();
    if (ev.key === "Escape") done();
  };
  const done = ev => {
    tell("done");
    urlBar.removeHiddenFocus(ev?.type === "mousedown");
    const f = urlBar.inputField;
    f.removeEventListener("keydown", onKeydown);
    f.removeEventListener("mousedown", done);
    f.removeEventListener("blur", done);
    f.removeEventListener("compositionstart", typed);
    f.removeEventListener("paste", typed);
  };
  const f = urlBar.inputField;
  f.addEventListener("keydown", onKeydown);
  f.addEventListener("mousedown", done);
  f.addEventListener("blur", done);
  f.addEventListener("compositionstart", typed);
  f.addEventListener("paste", typed);
}
