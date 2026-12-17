/* EUTUBE ON THE COMPUTER (Jim, 2026-12-17: "make sure eutube tv can go on desktop … to use as external monitor
   controlled by phone eutube remote"). Opened only by eutube/desktop/eutube, on a profile of its own, in the engine
   eubrowser already has: YouTube's own page for televisions, the whole screen, without advertising, and found by the
   phone's eutube with nothing to set up. eubrowser itself never runs any of this (eubrowser.cfg looks for EUTUBE_TV).

   YouTube's page is the television here: it has the search, the home, the signing in (by a code on the phone) and the
   remote's half of the lounge. Ours is what stands around it: the window, the bar that a mouse brings, being found
   (EutubeDial.sys.mjs) and the page's helper (EutubeTvChild.sys.mjs). */

import { listen as beFound } from "./EutubeDial.sys.mjs";
const report = (what, e) => console.error("eutube: " + what, e);
const env = k => Services.env.get(k);
const HTML = "http://www.w3.org/1999/xhtml";

const PREF_FIND = "eutube.tv.found", PREF_SKIP = "eutube.tv.skipMarked", PREF_ID = "eutube.tv.id", PREF_UA = "eutube.tv.userAgent";
// SponsorBlock's kinds SmartTube skips when nothing was changed in it
const KINDS = ["sponsor", "selfpromo", "interaction", "intro", "outro", "music_offtopic", "preview"];
const WORDS = { sponsor: "a sponsor's message", selfpromo: "self-promotion", interaction: "a call to subscribe", intro: "the intro", outro: "the end cards", music_offtopic: "talk in a music video", preview: "a recap" };
// YouTube gives its television page only to what names itself a television; the next is tried when one is turned away
const NAMES = [
  "Mozilla/5.0 (SMART-TV; Linux; Tizen 5.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/5.0 TV Safari/538.1",
  "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko)",
  "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.128 Safari/537.36 WebAppManager",
];
const home = () => env("EUTUBE_TV_HOME") || "https://www.youtube.com/tv";      // a test's own page
const marks = () => env("EUTUBE_TV_MARKS") || "https://sponsor.ajay.app";

let win = null, heard = null, tried = 0, said = null, bar = null;

/** The TV page for what was asked: a video's address, a phone's launch, or nothing. Pure. */
export function pageFor(base, { v, t, pairingCode } = {}) {
  const q = pairingCode ? "?" + new URLSearchParams({ pairingCode, theme: "cl", launch: "dial" }) : "";
  return base + q + (v ? "#/watch?" + new URLSearchParams(t ? { v, t: String(Math.floor(Number(t))) } : { v }) : "");
}
/** The video an ordinary YouTube address names, or null. Pure. */
export function videoOf(address) {
  try {
    const u = new URL(address), h = u.hostname.replace(/^(www|m|music)\./, "");
    const v = h === "youtu.be" ? u.pathname.slice(1) : h === "youtube.com" ? u.searchParams.get("v") ?? u.pathname.match(/^\/(?:shorts|live|embed)\/([\w-]{11})/)?.[1] ?? new URLSearchParams(u.hash.split("?")[1] ?? "").get("v") : null;
    return v && /^[\w-]{11}$/.test(v) ? { v, t: u.searchParams.get("t")?.match(/^\d+/)?.[0] } : null;
  } catch (e) { return null; }
}

const principal = () => Services.scriptSecurityManager.getSystemPrincipal();
function go(address) { win?.gBrowser.selectedBrowser.fixupAndLoadURIString(address, { triggeringPrincipal: principal() }); }

// ── being found ──
function listen() {
  heard?.stop(); heard = null;
  if (!Services.prefs.getBoolPref(PREF_FIND, true)) return;
  let id = Services.prefs.getStringPref(PREF_ID, "");
  if (!id) { id = Services.uuid.generateUUID().toString().slice(1, -1); Services.prefs.setStringPref(PREF_ID, id); }
  const test = Number(env("EUTUBE_TV_UDP")) || 0;
  try {
    heard = beFound({ name: name(), id, report, ...(test ? { udpPort: test, local: true } : {}), onLaunch(launch) {
      // what is on stays on: the page is opened anew with the code, at the place it was
      const now = videoOf(win.gBrowser.currentURI.spec);
      go(pageFor(home(), { ...(now ?? {}), ...launch }));
      say("A phone is linking");
    } });
  } catch (e) { report("cannot be found on this network", e); }
}
const name = () => env("EUTUBE_TV_NAME") || "eutube on this computer";

// ── the window ──
const STYLE = `
#navigator-toolbox, #sidebar-main, #sidebar-box, #sidebar-splitter, #statuspanel, #vertical-tabs, #fullscr-toggler, #fullscreen-warning { display: none !important; }
:root, body, #browser, #appcontent, .browserStack, browser { background: #000 !important; margin: 0 !important; border: 0 !important; border-radius: 0 !important; box-shadow: none !important; }
#eutube-bar { position: fixed; inset: 18px auto auto 50%; transform: translateX(-50%); z-index: 2147483647; display: flex; align-items: center; gap: 4px; padding: 8px 10px 8px 18px;
  font: 14px system-ui; color: #EFE6D8; background: #1C1815; border: 1px solid #3A332A; border-radius: 22px; opacity: 0; pointer-events: none; transition: opacity .18s; max-width: 92vw; white-space: nowrap; }
#eutube-bar[open], #eutube-bar[said] { opacity: 1; } #eutube-bar[open] { pointer-events: auto; }
#eutube-bar .words { color: #B5A994; padding-inline-end: 10px; overflow: hidden; text-overflow: ellipsis; user-select: text; }
#eutube-bar:not([open]) button { display: none; }
#eutube-bar button { font: inherit; color: inherit; background: transparent; border: 0; border-radius: 16px; padding: 7px 13px; }
#eutube-bar button:hover { background: #2E2820; } #eutube-bar button[on] { color: #F2A93B; }
#eutube-bar button:focus-visible { outline: 2px solid #F2A93B; }`;

const idle = () => heard ? `On your phone: eutube › Play on TV › “${name()}”` : "Phones cannot find this screen";
function say(words, ms = 5000) {
  if (!bar) return;
  bar.words.textContent = words; bar.box.setAttribute("said", "");
  win.clearTimeout(said); said = win.setTimeout(() => { bar.box.removeAttribute("said"); bar.words.textContent = idle(); }, ms);
}
/** Closed and opened again by the launcher, as it was told to be. */
function again(screen) {
  try { IOUtils.writeUTF8(PathUtils.join(env("EUTUBE_TV_HOME_DIR"), "screen"), screen).then(() => IOUtils.writeUTF8(PathUtils.join(env("EUTUBE_TV_HOME_DIR"), "again"), "")).then(() => Services.startup.quit(Ci.nsIAppStartup.eForceQuit)); }
  catch (e) { report("the other screen", e); }
}
function makeBar(w) {
  const d = w.document, el = (tag, o = {}) => Object.assign(d.createElementNS(HTML, tag), o);
  const box = el("div", { id: "eutube-bar" }), words = el("span", { className: "words", textContent: "" });
  box.append(words);
  const button = (label, act, title) => { const b = el("button", { textContent: label, title: title ?? "" }); b.addEventListener("click", () => act(b)); box.append(b); return b; };
  let screens = []; try { screens = JSON.parse(env("EUTUBE_TV_SCREENS") || "[]"); } catch (e) {}
  const here = env("EUTUBE_TV_SCREEN");
  for (const [id, label] of screens) if (id !== here) button("To " + label, () => again(id));
  if (here !== "window") button("In a window", () => again("window"));
  const toggle = (label, pref, then) => { const b = button(label, () => { Services.prefs.setBoolPref(pref, !Services.prefs.getBoolPref(pref, true)); show(); then?.(); }); const show = () => b.toggleAttribute("on", Services.prefs.getBoolPref(pref, true)); show(); };
  toggle("Skip marked parts", PREF_SKIP);
  toggle("Phones can find it", PREF_FIND, () => { listen(); words.textContent = idle(); });
  button("Close", () => Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit));
  d.body.append(box);
  let timer = 0, last = null;
  const open = () => {
    if (!box.hasAttribute("open")) { box.removeAttribute("said"); words.textContent = idle(); box.setAttribute("open", ""); }
    w.clearTimeout(timer);
    timer = w.setTimeout(function away() { if (box.matches(":hover")) timer = w.setTimeout(away, 1500); else box.removeAttribute("open"); }, 3000);
  };
  // the mouse itself moved (a page sliding under a still one says so too)
  w.addEventListener("mousemove", e => { const at = e.screenX + "," + e.screenY; if (last && last !== at) open(); last = at; }, true);
  return { box, words };
}

function onWindow(w) {
  if (win && !win.closed) {        // eutube was opened again, with an address or without: one screen, one window
    const asked = videoOf(w.gBrowser.currentURI?.spec) ?? videoOf(w.arguments?.[0]?.toString?.() ?? "");
    w.close(); if (asked) go(pageFor(home(), asked)); win.focus(); return;
  }
  win = w;
  const d = w.document, style = d.createElementNS(HTML, "style"); style.textContent = STYLE; d.documentElement.append(style);
  w.gBrowser.tabContainer.addEventListener("TabOpen", e => {
    const tab = e.target, b = tab.linkedBrowser;
    const done = { onLocationChange: (p, r, uri) => {
      if (uri.spec === "about:blank") return;
      const asked = videoOf(uri.spec); b.removeProgressListener(done); w.gBrowser.removeTab(tab); if (asked) go(pageFor(home(), asked));
    }, QueryInterface: ChromeUtils.generateQI(["nsIWebProgressListener", "nsISupportsWeakReference"]) };
    b.addProgressListener(done, Ci.nsIWebProgress.NOTIFY_LOCATION);
  });
  w.gBrowser.addTabsProgressListener({ onLocationChange: (b, p, r, uri) => {
    if (b !== w.gBrowser.selectedBrowser || !p.isTopLevel) return;
    // turned away to the ordinary page: named as another television, then said plainly
    if (uri.schemeIs("https") && /(^|\.)youtube\.com$/.test(uri.host) && !/^\/(tv|signin|o\/oauth2)/.test(uri.filePath)) {
      const asked = videoOf(uri.spec);
      if (tried < NAMES.length - 1) { tried++; Services.prefs.getDefaultBranch("").setStringPref("general.useragent.override", NAMES[tried]); go(pageFor(home(), asked ?? {})); }
      else say("YouTube did not give its television page", 20000);
    }
  } });
  bar = makeBar(w); listen();
  bar.words.textContent = idle(); say(idle(), 9000);
  w.addEventListener("unload", () => { heard?.stop(); heard = null; }, { once: true });
}

// ── what the page's helper asks ──
export class EutubeTvParent extends JSWindowActorParent {
  async receiveMessage({ name: what, data }) {
    if (what === "skipped") { say("Skipped " + (WORDS[data] ?? "a marked part"), 3000); return null; }
    if (what !== "marked" || !Services.prefs.getBoolPref(PREF_SKIP, true) || !/^[\w-]{11}$/.test(data)) return [];
    try {
      // SponsorBlock is told the first four letters of a hash, which many videos share, not the video
      const hash = [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(data)))].map(b => b.toString(16).padStart(2, "0")).join("");
      const r = await fetch(`${marks()}/api/skipSegments/${hash.slice(0, 4)}?categories=${encodeURIComponent(JSON.stringify(KINDS))}`, { credentials: "omit", referrerPolicy: "no-referrer" });
      if (!r.ok) return [];
      const all = (await r.json()).find(x => x.videoID === data)?.segments ?? [];
      return all.filter(s => (s.actionType ?? "skip") === "skip" && KINDS.includes(s.category)).map(s => ({ from: Number(s.segment[0]), to: Number(s.segment[1]), kind: s.category })).filter(s => s.to - s.from > 0.5);
    } catch (e) { return []; }                    // without it, the video plays whole
  }
}

export function init() {
  const set = (k, v) => { const b = Services.prefs.getDefaultBranch(""); if (typeof v === "boolean") b.setBoolPref(k, v); else if (typeof v === "number") b.setIntPref(k, v); else b.setStringPref(k, v); };
  set("general.useragent.override", Services.prefs.getStringPref(PREF_UA, "") || NAMES[0]);
  set(PREF_FIND, true); set(PREF_SKIP, true);
  set("media.autoplay.default", 0); set("media.autoplay.blocking_policy", 0);       // a phone starts it, not a click here
  set("browser.startup.page", 0); set("browser.sessionstore.resume_from_crash", false); set("browser.sessionstore.max_tabs_undo", 0);
  set("browser.tabs.warnOnClose", false); set("browser.warnOnQuit", false); set("browser.warnOnQuitShortcut", false);
  set("full-screen-api.warning.timeout", 0); set("permissions.default.desktop-notification", 2); set("dom.disable_open_during_load", true);
  set("eubrowser.translate.wholeSite", false); set("browser.translations.enable", false); set("signon.rememberSignons", false);
  ChromeUtils.registerWindowActor("EutubeTv", {
    parent: { esModuleURI: "resource://eubrowser-eutube/EutubeTv.sys.mjs" },
    child: { esModuleURI: "resource://eubrowser-eutube/EutubeTvChild.sys.mjs", events: { DOMWindowCreated: {}, DOMDocElementInserted: {} } },
    matches: ["https://www.youtube.com/*", ...(env("EUTUBE_TV_HOME") ? ["http://127.0.0.1/*"] : [])], safeForUntrustedWebProcess: true,
  });
  Services.obs.addObserver(w => { try { onWindow(w); } catch (e) { report("the window", e); } }, "browser-delayed-startup-finished");
}
