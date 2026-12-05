/* A FAMILY APP OR A PROGRAM BY NAME IN THE ADDRESS BAR (Jim, 2026-12-02: "to open apps in tabs, should be able to
   just type app name in address bar (if its eusuite) or opens separately (if not)"; docs/SHARED_TABS.md §20).

   - A family app's name (eumail, eumeter, eufiles, … and a former name: eulock, euclock), typed whole, and Enter: that
     app comes into THIS tab, as its tab (eumail: about:eumail; a Java app: the family's guest page, EubrowserFamily
     `openApp`), the page that was there kept in the tab's history (Back returns). An app that lends no tab (eumeter,
     euhome, eusync, eusafe, euoffice for now) comes forward in its own window. While typing, the family apps whose
     names begin with what is typed are offered under the search, each with its icon.
   - A program of this computer (its menu entry's Name, or the program file's name), typed whole: offered as the first
     row under the search, "Open <Name> · program on this computer"; it starts in its own window (as the dock starts it,
     through eushell; without eushell, `gio launch` of its menu entry with eubrowser's own settings left out of its
     environment). Enter starts it at once only when the word is CLEARLY A PROGRAM: one word, and not a word of the
     system's word list (/usr/share/dict/words): "inkscape" starts Inkscape, "calculator", "files", "gimp" or "code"
     stay searches with the program one row down (Down, Enter). Nothing that looks like an address (a dot, a colon, a
     slash) or has a space is ever taken from search. No word list on the machine: never by Enter, always the row.
   - Nothing typed is sent anywhere by this: the names are read on this computer (private windows alike).

   Firefox's own address bar machinery: two providers registered with its providers manager for the address bar
   (`urlbar`), and the window's `pickResult` asked first for our rows (no page is loaded for them). Firefox's code is
   not changed; a release that moves these names leaves the bar as Firefox's, logged. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const lazy = {};
ChromeUtils.defineLazyGetter(lazy, "U", () => ChromeUtils.importESModule("moz-src:///browser/components/urlbar/UrlbarUtils.sys.mjs"));
ChromeUtils.defineLazyGetter(lazy, "M", () => ChromeUtils.importESModule("moz-src:///browser/components/urlbar/UrlbarProvidersManager.sys.mjs"));
ChromeUtils.defineLazyGetter(lazy, "R", () => ChromeUtils.importESModule("chrome://browser/content/urlbar/UrlbarResult.mjs"));
ChromeUtils.defineLazyGetter(lazy, "S", () => ChromeUtils.importESModule("chrome://browser/content/urlbar/UrlbarShared.mjs").UrlbarShared);
ChromeUtils.defineLazyGetter(lazy, "F", () => ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserFamily.sys.mjs"));
ChromeUtils.defineLazyGetter(lazy, "T", () => ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserTabs.sys.mjs"));

function report(what, e) { console.error("eubrowser address bar apps: " + what, e); }

// The family (eu-common EuApps.ALL, desktop programs) and its former names (EuApps.FORMER_NAMES).
const FAMILY = ["eumeter", "eumail", "eufiles", "euview", "euweather", "eumessages", "eutime", "eubooks", "euhome", "eusync", "eusafe", "euoffice"];
const FORMER = { eulock: "eusafe", euclock: "eutime" };
const OWN_WINDOW = new Set(["eumeter", "euhome", "eusync", "eusafe", "euoffice"]);

/** The family app a whole typed word names, or null. */
export function familyApp(text) {
  const w = String(text || "").trim().toLowerCase();
  const a = FORMER[w] || w;
  return FAMILY.includes(a) ? a : null;
}

/** Looks like an address, not a name: never taken from the web. */
function addressLike(text) { return /[.:/\\]/.test(text); }

// ── the programs of this computer (their menu entries) ────────────────────────────────────────────
let programs = null, readAt = 0;
async function programList() {
  if (programs && Date.now() - readAt < 60000) return programs;
  const home = Services.env.get("HOME") || "";
  const data = Services.env.get("XDG_DATA_HOME") || home + "/.local/share";
  const dirs = [data, ...(Services.env.get("XDG_DATA_DIRS") || "/usr/local/share:/usr/share").split(":"), "/var/lib/snapd/desktop", "/var/lib/flatpak/exports/share", home + "/.local/share/flatpak/exports/share"]
    .filter(Boolean).map(d => d.replace(/\/$/, "") + "/applications");
  const byId = new Map();
  for (const dir of dirs) {
    let names = [];
    try { names = await IOUtils.getChildren(dir); } catch (e) { continue; }
    for (const path of names) {
      if (!path.endsWith(".desktop")) continue;
      const id = PathUtils.filename(path);
      if (byId.has(id)) continue;   // the first in XDG order wins, as the desktop reads them
      let text = "";
      try { text = await IOUtils.readUTF8(path); } catch (e) { continue; }
      const e = entry(text);
      byId.set(id, e ? Object.assign(e, { id, path }) : null);
    }
  }
  const desktop = (Services.env.get("XDG_CURRENT_DESKTOP") || "").split(":").filter(Boolean);
  programs = [...byId.values()].filter(e => e && !e.hidden && !e.noDisplay && e.type === "Application" && e.name &&
    (!e.onlyShowIn.length || e.onlyShowIn.some(d => desktop.includes(d))) && !e.notShowIn.some(d => desktop.includes(d)) &&
    // a family program is asked for by its family name, never started as a stranger
    !familyApp(e.exe) && !/^eu[a-z]+$/.test(e.exe));
  readAt = Date.now();
  return programs;
}

/** A menu entry's [Desktop Entry] group: what the rules need. */
export function entry(text) {
  const out = { name: "", exe: "", type: "", hidden: false, noDisplay: false, onlyShowIn: [], notShowIn: [], icon: "" };
  let inMain = false;
  for (const raw of String(text).split("\n")) {
    const line = raw.trim();
    if (line.startsWith("[")) { inMain = line === "[Desktop Entry]"; continue; }
    if (!inMain || !line || line.startsWith("#")) continue;
    const i = line.indexOf("=");
    if (i < 0) continue;
    const k = line.slice(0, i).trim(), v = line.slice(i + 1).trim();
    if (k === "Name") out.name = v;
    else if (k === "Type") out.type = v;
    else if (k === "Hidden") out.hidden = v === "true";
    else if (k === "NoDisplay") out.noDisplay = v === "true";
    else if (k === "OnlyShowIn") out.onlyShowIn = v.split(";").filter(Boolean);
    else if (k === "NotShowIn") out.notShowIn = v.split(";").filter(Boolean);
    else if (k === "Icon") out.icon = v;
    else if (k === "Exec") { const first = v.replace(/^env\s+(\S+=\S+\s+)*/, "").split(/\s+/)[0].replace(/^"|"$/g, ""); out.exe = first.split("/").pop().toLowerCase(); }
  }
  return out.type ? out : null;
}

/** The programs a whole typed text names: by menu name or program file, case not minded. */
async function programsNamed(text) {
  const t = String(text || "").trim().toLowerCase();
  if (!t || t.length > 60 || addressLike(t)) return [];
  return (await programList()).filter(p => p.name.toLowerCase() === t || p.exe === t).slice(0, 3);
}

// ── "clearly a program": one word, not a word of the language ─────────────────────────────────────
let words = null;
async function ordinaryWord(w) {
  if (!words) {
    words = new Set();
    try { for (const x of (await IOUtils.readUTF8("/usr/share/dict/words")).split("\n")) words.add(x.trim().toLowerCase()); } catch (e) { words = null; return true; }
  }
  return words.has(w);
}
/** Enter starts the program only when the typed text is clearly its name (see the top). */
export async function clearlyAProgram(text) {
  const t = String(text || "").trim().toLowerCase();
  if (!t || /\s/.test(t) || addressLike(t)) return false;
  return !(await ordinaryWord(t));
}

// ── what a row does when chosen ────────────────────────────────────────────────────────────────────
async function launchProgram(p, tab = null) {
  // INTO THIS TAB (Jim, 2026-12-02: "with this system the address bar for all apps not only eusuite should open in the
  // browser area"; docs/SHARED_TABS.md §22): its first window held for the tab it was named in, never seen on its own
  if (tab) {
    const into = await ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs").launchInto(tab, p).catch(e => { report("into tab", e); return false; });
    if (into) return true;
  }
  const shell = await lazy.T.shell({ op: "launch", id: p.id }).catch(() => null);
  if (shell?.ok) return true;
  // without eushell: the menu entry started by GLib's own launcher, eubrowser's settings left out of its environment
  try {
    const gio = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    gio.initWithPath("/usr/bin/env");
    const unset = [];
    try {
      for (const kv of new TextDecoder().decode(await IOUtils.read("/proc/self/environ")).split("\0")) {
        const k = kv.split("=")[0];
        if (/^(MOZ_|EUBROWSER_|GRE_|XPCOM|MOZILLA_)/.test(k)) unset.push("-u", k);
      }
    } catch (e) { unset.push("-u", "MOZ_APP_REMOTINGNAME", "-u", "EUBROWSER_LAUNCHER"); }
    const pr = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
    pr.init(gio);
    pr.run(false, [...unset, "gio", "launch", p.path], unset.length + 3);
    return true;
  } catch (e) { report("launch", e); return false; }
}

async function chosen(win, payload) {
  if (payload.euApp) {
    const app = payload.euApp, tab = win.gBrowser.selectedTab;
    if (app === "eumail") {
      // one eumail, one tab: an eumail tab already here comes forward; otherwise this tab becomes eumail's
      const T = lazy.T;
      // (eumail started by its tab's own page, as for any about:eumail tab, never in a window of its own first)
      const there = [...Services.wm.getEnumerator("navigator:browser")].flatMap(w => [...w.gBrowser.tabs].map(t => [w, t]))
        .find(([, t]) => t.linkedBrowser?.currentURI?.spec === "about:eumail" && !t.closing);
      if (there) { there[0].gBrowser.selectedTab = there[1]; there[0].focus(); return; }
      tab.setAttribute("eubrowser-eumail", "true");
      tab.linkedBrowser.fixupAndLoadURIString("about:eumail", { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
      T.openAgain(win);
      return;
    }
    await lazy.F.openApp(app, tab);
    return;
  }
  if (payload.euProgram) {
    const p = (await programList()).find(x => x.id === payload.euProgram);
    if (p) await launchProgram(Object.assign({}, p, { icon: programIconPath(p) }), win.gBrowser.selectedTab);
  }
}

// ── the rows ─────────────────────────────────────────────────────────────────────────────────────
function iconOf(app) { try { return app === "eumail" ? lazy.T.iconUrl() : lazy.F.iconOf(app); } catch (e) { return null; } }
/** The program's icon as a file or theme name, for its tab (EubrowserWindows turns either into a picture). */
function programIconPath(p) { return p.icon || ""; }
function programIcon(p) {
  if (!p.icon) return "";
  if (p.icon.startsWith("/")) { try { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(p.icon); return Services.io.newFileURI(f).spec; } catch (e) { return ""; } }
  return `moz-icon://stock/${encodeURIComponent(p.icon)}?size=16`;
}

function appResult(app, heuristic) {
  const S = lazy.S;
  const where = OWN_WINDOW.has(app) ? "in its own window" : "in this tab";
  return new lazy.R.UrlbarResult({
    type: S.RESULT_TYPE.URL, source: S.RESULT_SOURCE.OTHER_LOCAL, heuristic,
    payload: { title: `${app} · open ${where}`, url: `eu://${app}`, icon: iconOf(app) || "" },
  });
}
function programResult(p, heuristic) {
  const S = lazy.S;
  return new lazy.R.UrlbarResult({
    type: S.RESULT_TYPE.URL, source: S.RESULT_SOURCE.OTHER_LOCAL, heuristic,
    payload: { title: `Open ${p.name} here · program on this computer`, url: `eu://program/${encodeURIComponent(p.id)}`, icon: programIcon(p) },
  });
}

let providers = [];
function makeProviders() {
  const { UrlbarProvider } = lazy.U;
  const S = lazy.S;

  /** Enter: a family app's whole name, or a name that is clearly a program's. Only then active, and then the only
   *  heuristic (a higher priority): nothing else is searched for that one word. */
  class EuAppsHeuristic extends UrlbarProvider {
    get name() { return "EuAppsHeuristic"; }
    get type() { return S.PROVIDER_TYPE.HEURISTIC; }
    async isActive(q) {
      this.hit = null;
      if (q.restrictSource || q.searchMode) return false;
      const t = q.trimmedSearchString || "";
      const app = familyApp(t);
      if (app) { this.hit = { app }; return true; }
      if (await clearlyAProgram(t)) { const p = (await programsNamed(t))[0]; if (p) { this.hit = { p }; return true; } }
      return false;
    }
    getPriority() { return this.hit ? 1 : 0; }
    async startQuery(q, add) {
      if (this.hit?.app) add(this, appResult(this.hit.app, true));
      else if (this.hit?.p) add(this, programResult(this.hit.p, true));
    }
  }

  /** While typing: family apps whose name begins with the text (from two letters), and programs named exactly by it. */
  class EuAppsOffered extends UrlbarProvider {
    get name() { return "EuAppsOffered"; }
    get type() { return S.PROVIDER_TYPE.PROFILE; }
    async isActive(q) { return !q.restrictSource && !q.searchMode && (q.trimmedSearchString || "").length >= 2; }
    async startQuery(q, add) {
      const t = (q.trimmedSearchString || "").toLowerCase();
      if (!addressLike(t) && !/\s/.test(t)) for (const a of FAMILY) if (a.startsWith(t) || Object.entries(FORMER).some(([o, n]) => n === a && o.startsWith(t))) add(this, appResult(a, false));
      for (const p of await programsNamed(t)) add(this, programResult(p, false));
    }
  }
  return [new EuAppsHeuristic(), new EuAppsOffered()];
}

/** One of our rows (by the provider that made it and its eu:// address; Firefox's results take no fields of ours): what it opens. */
function ours(result) {
  if (!result || !["EuAppsHeuristic", "EuAppsOffered"].includes(result.providerName)) return null;
  const u = String(result.payload?.url || "");
  if (u.startsWith("eu://program/")) return { euProgram: decodeURIComponent(u.slice("eu://program/".length)) };
  const app = familyApp(u.slice("eu://".length));
  return u.startsWith("eu://") && app ? { euApp: app } : null;
}

function dress(win) {
  const u = win.gURLBar;
  if (!u || u.__euApps || typeof u.pickResult !== "function") return;
  u.__euApps = true;
  const pick = u.pickResult.bind(u);
  u.pickResult = function (args) {
    const p = ours(args?.result);
    if (p) {
      try { u.view?.close(); } catch (e) {}
      try { u.handleRevert(); } catch (e) {}
      try { win.gBrowser.selectedBrowser.focus(); } catch (e) {}
      chosen(win, p).catch(e => report("open", e));
      return;
    }
    return pick(args);
  };
}

let started = false;
export function init() {
  if (started) return;
  started = true;
  try {
    const m = lazy.M.ProvidersManager.getInstanceForSap("urlbar");
    providers = makeProviders();
    for (const p of providers) m.registerProvider(p);
  } catch (e) { report("providers", e); return; }
  Services.obs.addObserver(win => { try { dress(win); } catch (e) { report("window", e); } }, "browser-delayed-startup-finished");
  for (const w of Services.wm.getEnumerator("navigator:browser")) try { dress(w); } catch (e) {}
  // read once early, off the typing path
  setTimeout(() => programList().catch(() => {}), 5000);
}
