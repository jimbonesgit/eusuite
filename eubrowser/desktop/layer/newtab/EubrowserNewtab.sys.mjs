/* eubrowser's new tab, arranged as a grid (Jim, 2026-11-22: the new tab
 * "can start by looking almost same as Firefox default but long hold and then
 * you get grid customisation").
 *
 * Part of eubrowser's LAYER: loaded by eubrowser.cfg, laid beside the engine
 * by the launcher, never a change to Firefox itself. It does NOTHING unless
 * the person switched on "Arrange the new tab" (eubrowser options), which
 * sets eubrowser.newtab.grid — with it off the new tab is Firefox's own.
 *
 * When it is on:
 *   - a new tab and the home page open resource://eubrowser-newtab/newtab.html
 *     (newtab.html/.css/.js + grid.mjs in this folder) through Firefox's own
 *     door for that, AboutNewTab.newTabURL — the one an extension's new tab
 *     uses, so the address bar stays empty and focused exactly as before, and
 *     an extension that sets its own new tab still wins;
 *   - a private window keeps Firefox's private-browsing page;
 *   - the home page changes only as a DEFAULT: a home page the person chose
 *     in Settings is theirs and stays.
 *
 * The page is an ordinary web-content page (its own site, so its own
 * process); it can do nothing a web page cannot. This module hands it, on
 * request, only what the arrangement shows — the shortcuts Firefox's own new
 * tab would show (same list: pins and dismissals made there hold here), the
 * recent bookmarks, the recent visits — and keeps the arrangement in the
 * profile (eubrowser.newtab.layout). No network, nothing reported anywhere.
 */

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  AboutNewTab: "resource:///modules/AboutNewTab.sys.mjs",
  PlacesUtils: "resource://gre/modules/PlacesUtils.sys.mjs",
  PrivateBrowsingUtils: "resource://gre/modules/PrivateBrowsingUtils.sys.mjs",
});

export const PAGE = "resource://eubrowser-newtab/newtab.html";
const PREF_ON = "eubrowser.newtab.grid";
const PREF_LAYOUT = "eubrowser.newtab.layout";
// Firefox's own settings this stays in step with.
const PREF_HOME = "browser.startup.homepage";
const PREF_EXT = "browser.newtab.extensionControlled";
const PREF_ROWS = "browser.newtabpage.activity-stream.topSitesRows";

const KINDS = ["shortcuts", "bookmarks", "visited"];
const LIST_MAX = 24;

let started = false;
let stockHome = null; // Firefox's own default home page, to put back
const live = new Set(); // the page actors now open

export const isOn = () => Services.prefs.getBoolPref(PREF_ON, false);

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
    // as untrusted: it can ask for the three lists, hand over an arrangement
    // (checked in cleanLayout) and ask for the address bar. Nothing else.
    safeForUntrustedWebProcess: true,
  });

  Services.prefs.addObserver(PREF_ON, () => apply());
  Services.obs.addObserver(() => { pushShortcuts(); }, "newtab-top-sites-changed");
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
  const want = Array.isArray(data?.kinds) ? KINDS.filter(k => data.kinds.includes(k)) : [];
  const out = { layout: storedLayout() };
  for (const k of want) {
    try {
      out[k] = await LISTS[k]();
    } catch (e) {
      console.error("eubrowser new tab:", k, e);
      out[k] = [];
    }
  }
  return out;
}

export function onSave(actor, data) {
  if (!mine(actor)) return false;
  const layout = cleanLayout(data?.layout);
  if (layout) Services.prefs.setStringPref(PREF_LAYOUT, JSON.stringify(layout));
  else Services.prefs.clearUserPref(PREF_LAYOUT);
  // The shortcuts tile's height IS Firefox's "rows of shortcuts" setting, so
  // Firefox gathers as many as the tile shows (and its own page agrees).
  const s = layout?.tiles.find(t => t.id === "shortcuts");
  const rows = s ? Math.min(4, Math.max(1, Math.floor(s.h / 2))) : 1;
  if (!layout) Services.prefs.clearUserPref(PREF_ROWS);
  else if (Services.prefs.getIntPref(PREF_ROWS, 1) !== rows) Services.prefs.setIntPref(PREF_ROWS, rows);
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
  if (!raw || typeof raw !== "object" || !Array.isArray(raw.tiles) || raw.tiles.length > 16) return null;
  const tiles = [];
  for (const t of raw.tiles) {
    if (!t || typeof t.id !== "string" || !/^[a-z]{1,16}$/.test(t.id)) return null;
    const n = { id: t.id };
    for (const k of ["x", "y", "w", "h"]) {
      if (!Number.isInteger(t[k]) || t[k] < 0 || t[k] > 200) return null;
      n[k] = t[k];
    }
    tiles.push(n);
  }
  return { v: 1, tiles };
}

// ── the lists ─────────────────────────────────────────────────────────────

const web = url => typeof url === "string" && /^https?:\/\//i.test(url);

async function icon(url) {
  try {
    const f = await lazy.PlacesUtils.favicons.getFaviconForPage(Services.io.newURI(url), 64);
    const d = f?.dataURI?.spec || "";
    return d.length < 200000 ? d : "";
  } catch (e) {
    return "";
  }
}

function host(url) {
  try { return Services.io.newURI(url).host.replace(/^www\./, ""); } catch (e) { return url; }
}

const LISTS = {
  /* Firefox's own shortcuts, as its new tab has them (pinned, dismissed,
   * ordered there). Paid ones are never shown. */
  async shortcuts() {
    let rows = [];
    try { rows = lazy.AboutNewTab.getTopSites() || []; } catch (e) {}
    const out = [];
    for (const s of rows) {
      if (!s || !web(s.url) || s.sponsored_position || s.show_sponsored_label) continue;
      out.push({ url: s.url, title: s.label || s.title || s.hostname || host(s.url), icon: await icon(s.url) });
      if (out.length >= 32) break;
    }
    return out;
  },

  async bookmarks() {
    const got = await lazy.PlacesUtils.bookmarks.getRecent(LIST_MAX);
    const out = [];
    for (const b of got) {
      const url = b.url?.href;
      if (web(url)) out.push({ url, title: b.title || host(url), icon: await icon(url) });
    }
    return out;
  },

  async visited() {
    const db = await lazy.PlacesUtils.promiseDBConnection();
    const rows = await db.executeCached(
      `SELECT url, title FROM moz_places
       WHERE last_visit_date NOT NULL AND hidden = 0 AND url LIKE 'http%'
       ORDER BY last_visit_date DESC LIMIT :n`, { n: LIST_MAX });
    const out = [];
    for (const r of rows) {
      const url = r.getResultByName("url");
      if (web(url)) out.push({ url, title: r.getResultByName("title") || host(url), icon: await icon(url) });
    }
    return out;
  },
};

async function pushShortcuts() {
  if (!live.size || !isOn()) return;
  try {
    const list = await LISTS.shortcuts();
    for (const actor of live) {
      try { actor.sendAsyncMessage("EubrowserNewtab:Shortcuts", list); } catch (e) {}
    }
  } catch (e) {
    console.error("eubrowser new tab:", e);
  }
}

// ── search: the page's field hands over to the address bar ────────────────

/* Exactly what Firefox's own pages do (AboutPrivateBrowsingParent,
 * ContentSearchParent): the address bar takes the typing caret without
 * showing it, and from the first character typed it is plainly the address
 * bar that is being typed in. */
export function onSearch(actor) {
  if (!mine(actor)) return;
  const browser = actor.browsingContext.top.embedderElement;
  const win = browser?.documentGlobal || browser?.ownerGlobal; // the name changed in Firefox 160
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
