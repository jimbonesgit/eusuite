/* EUTUBE ON THE COMPUTER. Opened only by eutube/desktop/eutube, on a profile of its own, in the engine eubrowser already
   has; eubrowser itself never runs any of this (eubrowser.cfg looks for EUTUBE_TV). Two ways to be (docs/desktop.md):

   THE WINDOW (Jim, 2026-12-20: "shouldnt force jump to full screen … its unusuable"): an ordinary program. A start page
   of ours, YouTube's ordinary page for a mouse and a keyboard, a bar with the way back; full screen only when asked for.
   THE TV SCREEN (Jim, 2026-12-17: "to use as external monitor controlled by phone eutube remote"): YouTube's own page
   for televisions on the whole of one screen. Asked for from the window's gear or with `eutube --tv`.

   In both: advertising taken out of what the page is told and marked parts skipped (EutubeTvChild), found by the phone's
   eutube (EutubeDial; a phone that plays something here gets the television page, in the window or on the whole screen),
   films and series from the person's other services (EutubeFilms, EutubeFilmStrip), which open on the service's page. */

import { listen as beFound } from "./EutubeDial.sys.mjs";
import { makeStrip, STYLE as STRIP } from "./EutubeFilmStrip.sys.mjs";
import { makeStart, makeTop, STYLE as TOP } from "./EutubeBar.sys.mjs";
import { note } from "./EutubeWatched.sys.mjs";
import { Subprocess } from "resource://gre/modules/Subprocess.sys.mjs";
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
const site = () => env("EUTUBE_TV_SITE") || "https://www.youtube.com";          // YouTube's ordinary page; a test's own
const whole = () => env("EUTUBE_TV_MODE") === "tv";                             // the TV screen, not the window
const marks = () => env("EUTUBE_TV_MARKS") || "https://sponsor.ajay.app";

let win = null, heard = null, tried = 0, said = null, bar = null, top = null, start = null;
// the tab of YouTube's ordinary page (the window only) and of its television page; the strip of films; the service whose page stands in front, or null
let tube = null, tv = null, strip = null, service = null, opening = false, asking = 0, stripAt = "";
// the window: what is in front (start, tube, tv, service), what was before a phone's TV page, where in the page's history the start page was left, and whether the page has a search field of its own
let view = "start", before = "start", floor = 0, ownField = true;

/** The TV page for what was asked: a video's address, a phone's launch, or nothing. Pure. */
export function pageFor(base, { v, t, pairingCode } = {}) {
  const q = pairingCode ? "?" + new URLSearchParams({ pairingCode, theme: "cl", launch: "dial" }) : "";
  return base + q + (v ? "#/watch?" + new URLSearchParams(t ? { v, t: String(Math.floor(Number(t))) } : { v }) : "");
}
/** The video an ordinary YouTube address names, or null. Pure. */
export function videoOf(address) {
  try {
    const u = new URL(address), h = u.hostname.replace(/^(www|m|music)\./, "");
    const v = h === "youtu.be" ? u.pathname.slice(1) : h === "youtube.com" || u.origin === site() ? u.searchParams.get("v") ?? u.pathname.match(/^\/(?:shorts|live|embed)\/([\w-]{11})/)?.[1] ?? new URLSearchParams(u.hash.split("?")[1] ?? "").get("v") : null;
    return v && /^[\w-]{11}$/.test(v) ? { v, t: u.searchParams.get("t")?.match(/^\d+/)?.[0] } : null;
  } catch (e) { return null; }
}

/** The ordinary page for an address of YouTube's: a path of ours, or what was typed, pasted or handed over. Null when it is not YouTube's. Pure. */
export function ordinary(base, address) {
  if (address.startsWith("/")) return base + address;
  const video = videoOf(/^https?:/i.test(address) ? address : "https://" + address);
  if (video) return base + "/watch?v=" + video.v + (video.t ? "&t=" + video.t + "s" : "");
  try {
    const u = new URL(/^https?:/i.test(address) ? address : "https://" + address);
    if (u.origin === base) return u.href;
    return /^((www|m)\.)?youtube\.com$/.test(u.hostname) && !u.port && !u.username ? base + u.pathname + u.search : /^(music|studio)\.youtube\.com$/.test(u.hostname) ? "https://" + u.hostname + u.pathname + u.search : null;
  } catch (e) { return null; }
}
/** Where a link that wants a window of its own goes: {go} in eutube, {browse} in the person's browser. Pure. */
export function placeOf(base, address) {
  let u; try { u = new URL(address); } catch (e) { return {}; }
  if (u.origin === new URL(base).origin || /(^|\.)youtube\.com$/.test(u.hostname) || u.hostname === "youtu.be") {
    if (u.pathname !== "/redirect") return { go: ordinary(base, address) ?? address };
    const out = u.searchParams.get("q"); return out && /^https?:/i.test(out) ? { browse: out } : {};   // YouTube's way out, followed here
  }
  if (/^(accounts|myaccount)\.google\.[a-z.]+$/.test(u.hostname)) return { go: address };          // signing in
  return /^https?:$/.test(u.protocol) ? { browse: address } : {};
}

const principal = () => Services.scriptSecurityManager.getSystemPrincipal();
const load = (tab, address) => tab.linkedBrowser.fixupAndLoadURIString(address, { triggeringPrincipal: principal() });
/** A tab of ours; every other one is a link's, and is sent where it belongs (onWindow). */
function ourTab(agent) {
  opening = true; let tab; try { tab = win.gBrowser.addTab("about:blank", { triggeringPrincipal: principal(), skipAnimation: true }); } finally { opening = false; }
  if (agent) tab.linkedBrowser.browsingContext.customUserAgent = agent;
  return tab;
}
/** The television page, at this address. */
function go(address) {
  leaveService();
  if (!whole()) { tv ??= ourTab(Services.prefs.getStringPref(PREF_UA, "") || NAMES[tried]); if (view !== "tv") { before = view === "service" ? "tube" : view; toPage("pause"); show("tv"); } }
  if (tv) load(tv, address);
}

// ── the window: what is in front ──
const front = () => view === "service" ? service.tab : view === "tv" ? tv : tube;
const story = tab => tab.linkedBrowser.browsingContext?.sessionHistory;
const blank = tab => tab.linkedBrowser.currentURI.spec === "about:blank";
const name_ = t => (t ?? "").replace(/^\(\d+\) /, "").replace(/ [-–] YouTube$/, "").replace(/^YouTube$/, "").trim();
function show(what) {
  view = what; if (whole()) return;
  win.document.documentElement.setAttribute("eutube-view", what);
  win.gBrowser.selectedTab = front(); fresh();
  if (what === "start") { start.draw(); start.focus(); win.setTimeout(() => { if (view === "start" && !win.document.activeElement?.closest?.("#eutube-start, #eutube-top, #eutube-menu, #eutube-films")) start.focus(); }, 250); } else front().linkedBrowser.focus();
}
/** The bar and the window's title, as things are now. */
function fresh() {
  if (whole() || !top) return;
  const at = front(), h = story(at), words = view === "start" ? "" : view === "service" ? service.name : view === "tv" ? "As a TV, for your phone" : name_(at.linkedBrowser.contentTitle);
  top.say({ canBack: view !== "start", canForward: view === "start" ? !blank(tube) : !!h && h.index < h.count - 1, canReload: view !== "start", words, own: view === "tube" && !ownField });
  win.document.title = words ? words + " · eutube" : "eutube";
}
function goStart() { if (whole()) return; strip.hide(false); toPage("pause"); leaveService(); show("start"); }
/** One step back: in the page, then to what was in front before it, at last to the start page. */
function stepBack() {
  if (whole()) { if (service) leaveService(); return; }
  if (strip.open) return strip.hide();
  const h = view === "start" ? null : story(front());
  if (view === "service") return h && h.index > 1 ? front().linkedBrowser.goBack() : leaveService();
  if (view === "tv") { toPage("pause"); return show(before); }
  if (view === "tube") return h && h.index > floor ? front().linkedBrowser.goBack() : goStart();
}
function stepForward() {
  if (whole()) return;
  if (view === "start") return blank(tube) ? null : show("tube");
  const h = story(front()); if (h && h.index < h.count - 1) front().linkedBrowser.goForward();
}
/** YouTube's ordinary page, at this address. */
function goTube(address) {
  strip.hide(false); leaveService();
  if (view === "start") { const h = story(tube); floor = h && h.count ? h.index + 1 : 0; }
  ownField = true; load(tube, address); show("tube");
}
/** What was typed: YouTube's own address opens there, anything else is searched. */
function seek(words) { goTube((/^(https?:\/\/|www\.|m\.|youtu\.be\/|youtube\.com\/)\S+$/i.test(words) ? ordinary(site(), words) : null) ?? site() + "/results?search_query=" + encodeURIComponent(words)); }
/** To whichever search field is there. */
function toField() {
  if (whole()) return;
  if (view === "start") return start.focus();
  if (view === "tube" && ownField) { tube.linkedBrowser.focus(); return toPage("field"); }
  top.field.focus(); top.field.select();
}
/** The video, where one is open; else the window. */
async function fullScreen() {
  if (win.fullScreen) { win.fullScreen = false; return; }
  front()?.linkedBrowser.focus();                  // a page may fill the screen, and hears its keys, only while it has them
  if (view === "tube" && /^\/(watch|shorts|live)/.test(tube.linkedBrowser.currentURI.filePath)) {
    try { if (await tube.linkedBrowser.browsingContext.currentWindowGlobal.getActor("EutubeTv").sendQuery("full")) return; } catch (e) {}
  }
  win.fullScreen = true;
}
const address = () => { const u = front().linkedBrowser.currentURI; return /^https?$/.test(u.scheme) ? u.spec : site() + "/"; };
/** The gear: what can be set, then what can be done. */
const items = () => {
  const flip = (label, pref, then) => [label, () => { Services.prefs.setBoolPref(pref, !Services.prefs.getBoolPref(pref, true)); then?.(); }, Services.prefs.getBoolPref(pref, true)];
  return [flip("Skip marked parts", PREF_SKIP), flip("Phones can find this computer", PREF_FIND, () => { listen(); start.draw(); }), null,
    ["Films and series", () => strip.show()],
    ["Use as a TV screen", () => again("tv")], "The whole screen, with your phone as the remote. Escape twice comes back here.",
    ...(view === "start" ? [] : [null, ["Open in my browser", () => { const at = view === "tv" ? ordinary(site(), address()) : address(); toPage("pause"); browse(at ?? site()); }]])];
};

// ── films and series ──
/** This engine's own name: a service gives a television or an unknown player nothing. */
const plain = () => { const v = Services.appinfo.version.split(".")[0]; return `Mozilla/5.0 (X11; Linux x86_64; rv:${v}.0) Gecko/20100101 Firefox/${v}.0`; };
const toPage = what => { try { (whole() ? tv : view === "tv" ? tv : tube).linkedBrowser.browsingContext.currentWindowGlobal?.getActor("EutubeTv").sendAsyncMessage(what); } catch (e) {} };
/** The service's own page, on this screen, in front of YouTube's. */
function openFilm(place) {
  strip.hide(false); leaveService(); toPage("pause");
  Services.prefs.getDefaultBranch("").setBoolPref("media.eme.enabled", true);      // what the services protect their films with; the engine fetches it when one first asks
  const tab = ourTab(plain());
  service = { ...place, tab, from: view };
  win.gBrowser.selectedTab = tab; load(tab, place.link); tab.linkedBrowser.focus();
  if (!whole()) { if (view === "start") service.from = "start"; return show("service"); }
  bar.inFront(place.name); say(`${place.name} · move the mouse for the way back`, 6000);
}
/** What was there before again, and the service's page gone. */
function leaveService() {
  if (!service) return;
  const from = service.from; service = null; win.gBrowser.selectedTab = whole() || from === "tv" ? tv : tube;
  for (const t of [...win.gBrowser.tabs]) if (t !== tv && t !== tube) win.gBrowser.removeTab(t, { animate: false });
  if (whole()) { tv.linkedBrowser.focus(); bar.inFront(null); } else show(from);
}
/** In the person's own browser, which must not take itself for this one. */
function browse(address) {
  const ours = ["EUTUBE_TV", "EUTUBE_TV_MODE", "EUTUBE_TV_HOME_DIR", "EUTUBE_TV_NAME", "EUTUBE_TV_SCREEN", "EUTUBE_TV_SCREENS", "MOZ_APP_REMOTINGNAME"];
  Subprocess.call({ command: "/usr/bin/xdg-open", arguments: [address], environmentAppend: true, environment: Object.fromEntries(ours.map(k => [k, null])) })
    .then(() => say("Opened in your browser"), e => { report("your browser", e); say("Your browser could not be opened: " + address, 15000); });
}
/** YouTube's page searched: looked up once the words have come to rest, since it may search at every letter. */
function searched(words) {
  win.clearTimeout(asking);
  asking = win.setTimeout(() => { if (service || /^(#)?\/watch/.test(path())) return; stripAt = path(); strip.look(words, true); }, 1500);
}
/** Where YouTube's page is: the television page says it after a #, the ordinary one in its path. */
const path = () => { const u = (whole() || view === "tv" ? tv : tube).linkedBrowser.currentURI; return u === (tv?.linkedBrowser.currentURI) ? (u.ref ? "#" + u.ref : "").split("?")[0] : u.filePath; };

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
      const now = tv && (whole() || view === "tv") ? videoOf(tv.linkedBrowser.currentURI.spec) : null;
      go(pageFor(home(), { ...(now ?? {}), ...launch }));
      say("A phone is linking");
    } });
  } catch (e) { report("cannot be found on this network", e); }
}
const name = () => env("EUTUBE_TV_NAME") || "eutube on this computer";

// ── the window ──
const STYLE = TOP + `
#navigator-toolbox, #sidebar-main, #sidebar-box, #sidebar-splitter, #statuspanel, #vertical-tabs, #fullscr-toggler, #fullscreen-warning { display: none !important; }
:root, body, #browser, #appcontent, .browserStack, browser { background: #000 !important; margin: 0 !important; border: 0 !important; border-radius: 0 !important; box-shadow: none !important; }
#eutube-bar { position: fixed; inset: 18px auto auto 50%; transform: translateX(-50%); z-index: 2147483647; display: flex; align-items: center; gap: 4px; padding: 8px 10px 8px 18px;
  font: 14px system-ui; color: #E4DACD; background: #1C1815; border: 1px solid #332C26; border-radius: 22px; opacity: 0; pointer-events: none; transition: opacity .18s; max-width: 92vw; white-space: nowrap; flex-wrap: wrap; justify-content: center; width: max-content; box-sizing: border-box; }
#eutube-bar[open], #eutube-bar[said] { opacity: 1; } #eutube-bar[open] { pointer-events: auto; }
#eutube-bar .words { color: #9A8878; padding-inline-end: 10px; overflow: hidden; text-overflow: ellipsis; user-select: text; }
:root[eutube-mode=window] #eutube-bar { top: 60px; }
#eutube-bar:not([open]) button, #eutube-bar button[hidden] { display: none; }
#eutube-bar button { font: inherit; color: inherit; background: transparent; border: 0; border-radius: 16px; padding: 7px 13px; }
#eutube-bar button:hover { background: #2E2820; } #eutube-bar button[on] { color: #D4860A; }
#eutube-bar button:focus-visible { outline: 2px solid #D4860A; }` + STRIP;

/** The line on the start page: what a phone has to do with it. */
const aboutPhones = () => heard ? `Your phone can play here too: in its eutube, Play on TV › “${name()}”.` : "Phones cannot find this computer now. The gear turns it on.";
const idle = () => service ? service.name : heard ? `On your phone: eutube › Play on TV › “${name()}”` : "Phones cannot find this screen";
function say(words, ms = 5000) {
  if (!bar) return;
  bar.words.textContent = words; bar.box.setAttribute("said", "");
  win.clearTimeout(said); said = win.setTimeout(() => { bar.box.removeAttribute("said"); bar.words.textContent = idle(); }, ms);
}
const front0 = () => whole() || view === "tv" ? tv : view === "start" ? null : tube;
/** Closed and opened again by the launcher: "window", "tv" (on the screen used last), or the name of a screen. */
function again(way) {
  const on = front0()?.linkedBrowser.currentURI.spec, v = on && videoOf(on);           // the video goes along
  try { IOUtils.writeUTF8(PathUtils.join(env("EUTUBE_TV_HOME_DIR"), "again"), way + "\n" + (v ? `https://www.youtube.com/watch?v=${v.v}${v.t ? "&t=" + v.t + "s" : ""}` : "") + "\n").then(() => Services.startup.quit(Ci.nsIAppStartup.eForceQuit)); }
  catch (e) { report("the other screen", e); }
}
function makeBar(w) {
  const d = w.document, el = (tag, o = {}) => Object.assign(d.createElementNS(HTML, tag), o);
  const box = el("div", { id: "eutube-bar" }), words = el("span", { className: "words", textContent: "" });
  box.append(words);
  const button = (label, act, title) => { const b = el("button", { textContent: label, title: title ?? "" }); b.addEventListener("click", () => act(b)); box.append(b); return b; };
  const films = button("Films and series", () => { box.removeAttribute("open"); strip.show(); });
  const toTv = button("Back to YouTube", () => leaveService()), out = button("Open in my browser", () => { browse(service.tab.linkedBrowser.currentURI.spec); leaveService(); });
  toTv.hidden = out.hidden = true; const youtubes = [films];      // what is about YouTube's page only
  let screens = []; try { screens = JSON.parse(env("EUTUBE_TV_SCREENS") || "[]"); } catch (e) {}
  const here = env("EUTUBE_TV_SCREEN");
  for (const [id, label] of screens) if (id !== here) button("To " + label, () => again(id));
  button("Leave the TV screen", () => again("window"), "Back to the window (Escape twice)");
  const toggle = (label, pref, then) => { const b = button(label, () => { Services.prefs.setBoolPref(pref, !Services.prefs.getBoolPref(pref, true)); show(); then?.(); }); youtubes.push(b); const show = () => b.toggleAttribute("on", Services.prefs.getBoolPref(pref, true)); show(); };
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
  if (whole()) w.addEventListener("mousemove", e => { const at = e.screenX + "," + e.screenY; if (last && last !== at) open(); last = at; }, true);
  return { box, words, inFront(name) { for (const b of youtubes) b.hidden = !!name; toTv.hidden = out.hidden = !name; box.removeAttribute("open"); } };
}

// Of the engine's shortcuts, those that mean something where there are no tabs, bookmarks or address bar
const KEYS = new Set(["key_undo", "key_redo", "key_cut", "key_copy", "key_paste", "key_delete", "key_selectAll", "goBackKb", "goForwardKb", "goBackKb2", "goForwardKb2", "key_reload", "key_reload2", "key_reload_skip_cache", "key_reload_skip_cache2",
  "key_enterFullScreen", "key_exitFullScreen", "key_togglePictureInPicture", "key_toggleMute", "key_find", "key_findAgain", "key_findPrevious", "key_findAgain2", "key_findPrevious2", "key_stop", "key_fullZoomReduce", "key_fullZoomEnlarge", "key_fullZoomReset", "key_quitApplication"]);

/** The window opened again, a link handed over, a link that wants a window of its own: one window, and each thing where it belongs. */
function arrived(spec) {
  if (spec === "about:blank#tv") { if (!whole()) again("tv"); return; }
  if (whole()) { const asked = videoOf(spec); if (asked) go(pageFor(home(), asked)); return; }
  const to = placeOf(site(), spec);
  if (to.go) goTube(to.go); else if (to.browse) browse(to.browse);
}

function onWindow(w) {
  if (win && !win.closed) {        // eutube was opened again, with an address or without: one screen, one window
    const spec = [w.gBrowser.currentURI?.spec, w.arguments?.[0]?.toString?.()].find(x => /^https?:|^about:blank#/.test(x ?? ""));
    w.close(); if (spec) arrived(spec); win.focus(); return;
  }
  win = w; const first = w.gBrowser.selectedTab; if (whole()) tv = first; else tube = first;
  const d = w.document, style = d.createElementNS(HTML, "style"); style.textContent = STYLE; d.documentElement.append(style);
  d.documentElement.setAttribute("eutube-mode", whole() ? "tv" : "window");
  w.gBrowser.tabContainer.addEventListener("TabOpen", e => {
    if (opening) return;
    const tab = e.target, b = tab.linkedBrowser;
    const done = { onLocationChange: (p, r, uri) => {
      if (uri.spec === "about:blank" || !p.isTopLevel) return;
      b.removeProgressListener(done);
      // a service's own second window (a sign-in) stays; a link handed to the open eutube is YouTube's
      if (service && !/^about:blank#/.test(uri.spec) && !(uri.schemeIs("https") && /(^|\.)youtube\.com$|^youtu\.be$/.test(uri.host))) { b.browsingContext.customUserAgent = plain(); w.gBrowser.selectedTab = tab; return; }
      const spec = uri.spec; w.gBrowser.selectedTab = whole() ? service?.tab ?? tv : front(); w.gBrowser.removeTab(tab, { animate: false }); arrived(spec);
    }, QueryInterface: ChromeUtils.generateQI(["nsIWebProgressListener", "nsISupportsWeakReference"]) };
    tab.eutubeWaits = done;                                                        // (the progress holds it weakly)
    b.addProgressListener(done, Ci.nsIWebProgress.NOTIFY_LOCATION);
  });
  w.gBrowser.addTabsProgressListener({ onLocationChange: (b, p, r, uri) => {
    if (!p.isTopLevel) return;
    if (b === front()?.linkedBrowser) w.setTimeout(fresh, 0);
    if (b === tube?.linkedBrowser) {
      const asked = uri.schemeIs("about") ? null : new URLSearchParams(uri.query).get("search_query"), at = uri.filePath;
      if (asked && at === "/results") searched(asked);
      else if (/^\/watch/.test(at)) { w.clearTimeout(asking); if (view === "tube") strip.hide(false); }
      else if (stripAt && at !== stripAt && view === "tube") { stripAt = ""; strip.hide(false); }
      return;
    }
    if (b !== tv?.linkedBrowser) return;
    const typed = /^\/search\?(.*)/.exec(uri.ref)?.[1], words = typed && (new URLSearchParams(typed).get("q") ?? new URLSearchParams(typed).get("query"));
    if (words) searched(words);
    else if (/^\/watch/.test(uri.ref)) { w.clearTimeout(asking); strip.hide(false); }
    else if (stripAt && path() !== stripAt) { stripAt = ""; strip.hide(false); }       // away from the search
    // turned away to the ordinary page: named as another television, then said plainly
    if (uri.schemeIs("https") && /(^|\.)youtube\.com$/.test(uri.host) && !/^\/(tv|signin|o\/oauth2)/.test(uri.filePath)) {
      const asked = videoOf(uri.spec);
      if (tried < NAMES.length - 1) {
        tried++; if (whole()) Services.prefs.getDefaultBranch("").setStringPref("general.useragent.override", NAMES[tried]); else b.browsingContext.customUserAgent = NAMES[tried];
        go(pageFor(home(), asked ?? {}));
      } else say("YouTube did not give its television page", 20000);
    }
  } });
  w.gBrowser.tabContainer.addEventListener("TabAttrModified", e => { if (e.target === front()) fresh(); });
  strip = makeStrip(w, { open: openFilm, browse, back: () => view === "start" && !whole() && !service ? start.focus() : (service?.tab ?? (whole() ? tv : front())).linkedBrowser.focus() });
  bar = makeBar(w);
  if (whole()) { ownTitle(w, () => { d.title = "eutube"; }); onTvKeys(w); listen(); bar.words.textContent = idle(); say(idle() + " · Escape twice leaves", 9000); const asked = videoOf(env("EUTUBE_TV_ASKED")); if (asked || env("EUTUBE_TV_ASKED")) go(pageFor(home(), asked ?? {})); }
  else asWindow(w);
  w.addEventListener("unload", () => { heard?.stop(); heard = null; }, { once: true });
}

function onTvKeys(w) {
  let escaped = 0;
  w.addEventListener("keydown", e => {
    const k = e.key, plainKey = !e.ctrlKey && !e.altKey && !e.metaKey;
    // Escape is the television page's own "back"; a second one at once leaves the whole screen
    if (k === "Escape" && plainKey && !strip.open && !e.repeat) {
      if (Date.now() - escaped < 1500) { e.preventDefault(); e.stopImmediatePropagation(); again("window"); return; }
      escaped = Date.now(); say("Escape once more leaves the TV screen", 1500); return;
    }
    const act = k === "Home" && e.altKey && service ? leaveService : service ? null
      : k.toLowerCase() === "f" && e.ctrlKey ? () => strip.show() : k === "Tab" && plainKey && strip.open && !e.target.closest?.("#eutube-films") ? () => strip.enter() : null;
    if (act) { e.preventDefault(); e.stopImmediatePropagation(); act(); }
  }, true);
}

/** The engine writes the window's title itself, with its own name in it: ours is put back each time. */
function ownTitle(w, put) {
  const d = w.document, mine = () => { if (!/(^|· )eutube$/.test(d.title)) put(); };
  new w.MutationObserver(mine).observe(d.querySelector("title") ?? d.documentElement, { childList: true, subtree: true, characterData: true }); mine();
}

/** An ordinary program's window. */
function asWindow(w) {
  const d = w.document, root = d.documentElement;
  for (const k of [...d.querySelectorAll("#mainKeyset key")]) if (!KEYS.has(k.id) && k.id !== "key_toggleReaderMode") k.setAttribute("disabled", "true");   // (that one is the engine's to switch, page by page)
  // every way back the engine has (keys, a mouse's side button, its menus) is ours
  w.BrowserCommands.back = stepBack; w.BrowserCommands.forward = stepForward;
  top = makeTop(w, { start: goStart, back: stepBack, forward: stepForward, reload: () => { front().linkedBrowser.reload(); front().linkedBrowser.focus(); }, search: seek, films: () => strip.open ? strip.hide() : strip.show(), full: fullScreen }, items);
  start = makeStart(w, { go: at => goTube(ordinary(site(), at)), search: seek, films: () => strip.show(), foot: aboutPhones });
  ownTitle(w, fresh);
  w.addEventListener("keydown", e => {
    const k = e.key.toLowerCase(), ctrl = e.ctrlKey && !e.altKey && !e.metaKey, alone = !e.ctrlKey && !e.altKey && !e.metaKey, typing = /^(input|select|textarea)$/i.test(e.target.localName ?? "");
    const inPage = d.fullscreenElement;       // the page's own full screen keeps its own Escape
    const act = k === "escape" && !inPage ? (top.shut() ? () => {} : strip.open ? () => strip.hide() : w.fullScreen ? () => { w.fullScreen = false; } : null)
      : ctrl && (k === "l" || k === "k") || e.altKey && k === "d" ? toField
      : ctrl && (k === "w" || k === "q") ? () => w.close()
      : e.altKey && k === "home" ? goStart
      : e.altKey && k === "arrowleft" ? stepBack : e.altKey && k === "arrowright" ? stepForward
      : view === "start" && (k === "f5" || ctrl && k === "r") ? () => {}
      : view === "start" && ctrl && k === "f" ? toField
      : view === "tv" && alone && k === "f" && !typing && /^#\/watch/.test(path()) ? fullScreen
      : view === "tv" && ctrl && k === "f" ? () => strip.show()
      : k === "tab" && alone && strip.open && view !== "start" && !e.target.closest?.("#eutube-films, #eutube-top, #eutube-menu") ? () => strip.enter() : null;
    if (act) { e.preventDefault(); e.stopImmediatePropagation(); act(); }
  }, true);
  // the television page knows no double click; YouTube's ordinary page does it itself
  w.addEventListener("dblclick", e => { if (view === "tv" && e.target === tv.linkedBrowser) fullScreen(); }, true);
  // the whole screen: the bar comes when the mouse goes to the top
  w.addEventListener("mousemove", e => { if (w.fullScreen) root.toggleAttribute("eutube-near", e.clientY < (root.hasAttribute("eutube-near") ? 60 : 4) || !d.getElementById("eutube-menu").hidden); }, true);
  w.addEventListener("fullscreen", () => root.removeAttribute("eutube-near"));
  listen(); show("start");
  const asked = env("EUTUBE_TV_ASKED"); if (asked) { Services.env.set("EUTUBE_TV_ASKED", ""); arrived(asked); }
}

// ── what the page's helper asks ──
export class EutubeTvParent extends JSWindowActorParent {
  async receiveMessage({ name: what, data }) {
    if (what === "searched") { if (typeof data === "string" && data.length < 300) searched(data); return null; }
    const mine = this.browsingContext.top.embedderElement;
    if (what === "watching") { if (mine === tv?.linkedBrowser) { leaveService(); if (!whole() && view !== "tv") { before = view; show("tv"); } } return null; }   // a phone started a video: it comes forward
    if (what === "field") { if (mine === tube?.linkedBrowser) { ownField = !!data; fresh(); } return null; }
    if (what === "at") { if (data && typeof data.v === "string") note(data); return null; }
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
  if (whole()) set("general.useragent.override", Services.prefs.getStringPref(PREF_UA, "") || NAMES[0]);       // (in the window, only its television tab)
  else {
    set("browser.tabs.inTitlebar", 0);                                            // the system's own title bar: ours has none to give
    set("layout.css.prefers-color-scheme.content-override", 0);                   // dark, where a page leaves it to the computer
    set("browser.link.open_newwindow.restriction", 0); set("browser.link.open_newwindow", 3);                // a page's new windows come as tabs, which go where they belong
  }
  set(PREF_FIND, true); set(PREF_SKIP, true);
  set("media.autoplay.default", 0); set("media.autoplay.blocking_policy", 0);       // a phone starts it, not a click here
  set("browser.startup.page", 0); set("browser.sessionstore.resume_from_crash", false); set("browser.sessionstore.max_tabs_undo", 0);
  set("browser.tabs.warnOnClose", false); set("browser.warnOnQuit", false); set("browser.warnOnQuitShortcut", false);
  set("full-screen-api.warning.timeout", 0); set("permissions.default.desktop-notification", 2); set("dom.disable_open_during_load", true);
  set("eubrowser.translate.wholeSite", false); set("browser.translations.enable", false); set("signon.rememberSignons", false);
  ChromeUtils.registerWindowActor("EutubeTv", {
    parent: { esModuleURI: "resource://eubrowser-eutube/EutubeTv.sys.mjs" },
    child: { esModuleURI: "resource://eubrowser-eutube/EutubeTvChild.sys.mjs", events: { DOMWindowCreated: {}, DOMDocElementInserted: {}, DOMContentLoaded: {} } },
    matches: ["https://www.youtube.com/*", ...(env("EUTUBE_TV_HOME") ? ["http://127.0.0.1/*", "http://localhost/*"] : [])], safeForUntrustedWebProcess: true,
  });
  Services.obs.addObserver(w => { try { onWindow(w); } catch (e) { report("the window", e); } }, "browser-delayed-startup-finished");
}
