/* eubrowser AND THE FAMILY'S TABS (Jim, 2026-11-29: "can we drag and drop tabs from one program into
   another? … imagine a browser tab in eumeter or eumail or all vice versa, browser and file navigator";
   docs/SHARED_TABS.md §4, §13). The protocol is the one every family app speaks (eu-desk TabWire,
   TabLender, TabGuests); here it is spoken by eubrowser's layer:

   eubrowser AS A HOST: another app's tab is an ordinary tab here, `about:eutab` (eubrowser's own page,
   never reachable by a web page). While it is the tab open, eushell lays that app's page window over this
   window's page area; another tab, a menu, the address bar's list, and it steps aside. Pinned here, it
   comes back after a restart and wakes its app when chosen. Closed here, it closes there.

   eubrowser AS AN OWNER: a web page's tab dragged out of the strip and let go over another family app's
   window (eushell says whose), or "Move to …" on a tab's menu, goes there: the tab moves into a window of
   its own, without eubrowser's bars, which eushell lays over that app's page. The page goes on as it was
   (it is the same tab: its history, its scroll, its login). Given back, it is a tab in eubrowser again.

   The door: $XDG_RUNTIME_DIR/eu/eubrowser.sock, the family socket's own shape (one JSON line in, one out).
   What a family app may ask here is only these words; nothing of a page is said but its address and title,
   which go where the person dragged the tab. A web page reaches none of it.

   ONE ROW OF TABS (2026-12-01, docs/SHARED_TABS.md §16): an owner that has tabs of its own inside its page (eumail:
   Thunderbird's) is asked to `mirror` them: it says them (`tabs`), each is a tab here standing for one (`eu-sub`,
   all under the one lease), choosing one is `pick`, closing one `shut`; the last one closed is `back` with
   `close`, which closes the owner when that was all it had. A `badge` from the owner puts the family's orb on its
   tab until the person chooses it. Its tabs show the owner's own icon, as a site's tab shows the site's. */

import { setTimeout, setInterval } from "resource://gre/modules/Timer.sys.mjs";
import { Line, shell, sleep, covered, eumailTo, openHere, mirror, follow, chosen, wearOrb, unwearOrb, away, hostAlert, unAlert, raiseWindow, openFor, openSaved, openOwn } from "resource://eubrowser-tabs/EubrowserTabs.sys.mjs";

const ME = "eubrowser";
const PAGE = "about:eutab";
const V = 1;
const LEASE_MS = 15000, HERE_MS = 5000, TICKET_MS = 60000;
const APPS = new Set(["eumeter", "eusync", "euhome", "euview", "eufiles", "euweather", "eumessages", "eubrowser", "eusafe", "eutime", "eumail", "euoffice", "eubooks", "eucalendar", "eustudio", "eureferences"]);
/** The ones that have no tab to give: opened in their own window (the address bar's rows say so from this same list). */
export const OWN_WINDOW = new Set(["euhome", "eusafe"]);
const KEY = /^[A-Za-z0-9_-]{16,64}$/, TAB = /^[A-Za-z0-9._:-]{1,100}$/;
const HOWS = ["glued", "follows", "drawn", "link"];
const RUN = Services.env.get("XDG_RUNTIME_DIR");

function report(what, e) { console.error("eubrowser family tabs: " + what, e); }
function key() { return ChromeUtils.base64URLEncode(new Uint8Array(Cc["@mozilla.org/security/random-generator;1"].getService(Ci.nsIRandomGenerator).generateRandomBytes(18)), { pad: false }); }
function title(s) { return String(s || "").replace(/[\u0000-\u001f\u007f‪-‮⁦-⁩]/g, " ").trim().slice(0, 200); }
function sock(app) { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(RUN); f.append("eu"); f.append(app === "eumail" ? "eumail-tabs.sock" : app + ".sock"); return f; }
function ok(extra) { return Object.assign({ ok: true, app: ME }, extra || {}); }
function err(why) { return { ok: false, error: why }; }
function best(theirs) { const t = new Set(theirs || []); t.add("link"); return HOWS.find(h => h !== "follows" && h !== "drawn" && t.has(h) && (h !== "glued" || shellSeen)) || "link"; }
function browsers() { return [...Services.wm.getEnumerator("navigator:browser")].filter(w => !w.closed && w.gBrowser); }
function enc(s) { return encodeURIComponent(s).replace(/[!'()*]/g, c => "%" + c.charCodeAt(0).toString(16).toUpperCase()); }

/** Asks [app] over its family socket: one line, one answer (null: not there, or too slow). */
function ask(app, o, ms = 5000) {
  const f = sock(app);
  if (!f.exists()) return Promise.resolve(null);
  return new Promise(done => {
    const l = new Line(f);
    Promise.race([l.ask(o), sleep(ms).then(() => null)]).then(a => { l.end(); done(a); });
  });
}

let shellSeen = false;
async function seeShell() { shellSeen = !!(await shell({ op: "hello" }))?.ok; }

// ── the owner: eubrowser's own tabs lent ─────────────────────────────────────
const tickets = new Map();   // ticket → { tab, until }
const lent = new Map();      // tab id → { host, lease, how, until, tab (the <tab>), from (the window it left), timer }
const pins = new Map();      // key → { id, host }   (this run only: a web page is not woken from a pin)

function idOf(tab) {
  let id = tab.getAttribute("eu-tab-id");
  if (!id) { id = "w-" + key().slice(0, 16); tab.setAttribute("eu-tab-id", id); }
  return id;
}
function tabById(id) { for (const w of browsers()) for (const t of w.gBrowser.tabs) if (t.getAttribute("eu-tab-id") === id) return t; return null; }
function linkOf(tab) { const u = tab.linkedBrowser.currentURI?.spec || ""; return `eu://eubrowser/page/${enc(u)}?label=${enc(title(tab.label))}`; }
function isEumail(tab) { return tab?.getAttribute?.("eubrowser-eumail") === "true"; }
function isGuest(tab) { return tab?.hasAttribute?.("eu-guest-owner"); }
function lendable(tab) { return tab && !isGuest(tab) && !tab.getAttribute("eu-window-key") && tab.getAttribute("eubrowser-eumail") !== "true" && /^(https?|file|about|moz-extension):/.test(tab.linkedBrowser.currentURI?.spec || "") && tab.linkedBrowser.currentURI.spec !== "about:eumail"; }

function ticket(tab) {
  const id = idOf(tab), t = Date.now();
  for (const [k, v] of tickets) if (v.until < t || v.id === id) tickets.delete(k);
  const k = key(); tickets.set(k, { id, until: t + TICKET_MS });
  return { owner: ME, tab: id, ticket: k };
}

async function give(id, host, theirs) {
  if (host === ME) return err("own tab");
  const tab = tabById(id);
  if (!tab) return err("closed");
  const was = lent.get(id);
  if (was && was.until >= Date.now()) return { ok: false, error: "elsewhere", host: was.host };
  const how = best(theirs);
  const l = { host, lease: key(), how, until: Date.now() + LEASE_MS, from: tab.ownerDocument.defaultView };
  lent.set(id, l);
  const link = linkOf(tab), name = title(tab.label);
  if (how === "glued") {
    // the newest of eubrowser's windows now: the page's window will be the first one after it (eushell names it so)
    const mine = (await shell({ op: "windows" }))?.windows?.filter(w => w.app === ME) || [];
    l.after = Math.max(0, ...mine.map(w => w.seq || 0));
    // asked before the window is made (eushell UNSEEN): it is never seen at the place a new window opens, nor with
    // eubrowser's bars, nor on its way over the host's page; it shows once it stands there
    await shell({ op: "lend", key: l.lease, window: 0, title: "", newest: true, after: l.after, unseen: true });
    // the tab moves into a window of its own, without eubrowser's bars; eushell lays that over the host's page
    const pageWin = tab.ownerDocument.defaultView.gBrowser.replaceTabWithWindow(tab);
    if (!pageWin) { lent.delete(id); shell({ op: "drop", key: l.lease }); return err("not now"); }
    l.pageWin = pageWin;
    pageWin.addEventListener("load", () => {
      pageWin.document.documentElement.setAttribute("eu-lent", "true");
      lendPage(id, l);
    }, { once: true });
  }
  return ok({ tab: id, lease: l.lease, link, title: name, how, window: 0 });
}

/**
 * The page window tells eushell it may be laid under the lease. A Wayland window has no id to name it by, and
 * its title may be another window's too (the same page open twice): it is named as eubrowser's newest window,
 * which it is the moment it is made; eushell keeps it from then on.
 */
function lendPage(id, l) {
  shell({ op: "lend", key: l.lease, window: 0, title: "", newest: true, after: l.after || 0, unseen: true });
}

/** Home: the page window's tab into an ordinary eubrowser window (the one it left, else any). */
function home(id, why) {
  const l = lent.get(id);
  lent.delete(id);
  if (!l) return;
  if (!l.pageWin || l.pageWin.closed) return;
  const tab = l.pageWin.gBrowser?.tabs?.[0];
  if (!tab) return;
  if (why === "closed") { l.pageWin.close(); return; }
  l.pageWin.document.documentElement.removeAttribute("eu-lent");
  const to = (l.from && !l.from.closed && l.from !== l.pageWin) ? l.from : browsers().find(w => w !== l.pageWin);
  if (to) { const t = to.gBrowser.adoptTab(tab, { selectTab: true }); if (t) to.focus(); }
}

function held(id, lease) { const l = lent.get(id); return l && l.lease === lease ? l : null; }

async function ownerAnswer(o) {
  const tab = String(o.tab || ""), lease = String(o.lease || "");
  switch (o.act) {
    case "take": {
      const t = tickets.get(String(o.ticket || ""));
      if (t) { tickets.delete(o.ticket); if (t.until < Date.now()) return err("no ticket"); return give(t.id, String(o.host || ""), o.how); }
      // dragged on from the host it is in: its lease is the ticket
      for (const [id, l] of lent) if (l.lease === o.ticket && l.host !== o.host) {
        ask(l.host, { op: "tab", v: V, act: "recall", tab: id, lease: l.lease });
        home(id, "moved on");
        return give(id, String(o.host || ""), o.how);
      }
      return err("no ticket");
    }
    case "wake": {
      const p = pins.get(String(o.pin || ""));
      if (!p || p.host !== o.host) return err("no pin");
      return give(p.id, p.host, o.how);
    }
    case "here": { const l = held(tab, lease); if (!l) return err("no lease"); l.until = Date.now() + LEASE_MS; return ok(); }
    case "pinned": {
      const l = held(tab, lease); if (!l) return err("no lease");
      for (const [k, p] of pins) if (p.id === tab && p.host === l.host) pins.delete(k);
      if (!o.on) return ok();
      const k = key(); pins.set(k, { id: tab, host: l.host }); return ok({ pin: k });
    }
    case "back": { if (!held(tab, lease)) return err("no lease"); home(tab, o.close ? "closed" : "back"); return ok(); }
    case "place": { if (!held(tab, lease)) return err("no lease"); return ok(); }
  }
  return null;
}

// ── the host: other apps' tabs here ──────────────────────────────────────────
function guestTabs() { const all = []; for (const w of browsers()) for (const t of w.gBrowser.tabs) if (isGuest(t)) all.push([w, t]); return all; }
function guestOf(owner, tab) { return guestTabs().find(([, t]) => t.getAttribute("eu-guest-owner") === owner && t.getAttribute("eu-guest-tab") === tab); }
/** Every tab here standing for the owner's [tab] (one, or one for each of its own tabs: ONE ROW OF TABS), in strip order. */
function membersOf(owner, tab) { return guestTabs().filter(([, t]) => t.getAttribute("eu-guest-owner") === owner && t.getAttribute("eu-guest-tab") === tab && !t.closing).map(([, t]) => t); }
function gone(t) { t.setAttribute("eu-guest-gone", "true"); t.ownerDocument.defaultView.gBrowser.removeTab(t); }
function setLease(t, lease, how) { if (lease) t.setAttribute("eu-guest-lease", lease); else t.removeAttribute("eu-guest-lease"); t.setAttribute("eu-guest-how", how || "link"); }
const missed = new Map();
const early = new Map();   // lease → an owner's `tabs` that came before its tab was shown here

function leaseOf(o, owner) {
  if (!o?.ok) return null;
  const tab = String(o.tab || ""), lease = String(o.lease || ""), how = String(o.how || "");
  if (!TAB.test(tab) || !KEY.test(lease) || !HOWS.includes(how)) return null;
  return { owner, tab, lease, how, title: title(o.title), link: String(o.link || "").slice(0, 4000) };
}

/** A family app's tab offered here: taken from its owner, shown as a tab of this window. */
async function take(dragText, win) {
  let d; try { d = JSON.parse(dragText); } catch (e) { return false; }
  if (!d || d.v !== V || !APPS.has(d.owner) || !TAB.test(d.tab || "") || !KEY.test(d.ticket || "")) return false;
  if (d.owner === ME) { const id = d.tab; const l = lent.get(id); if (l && l.lease === d.ticket) { home(id, "back"); ask(l.host, { op: "tab", v: V, act: "recall", tab: id, lease: l.lease }); } return true; }
  await seeShell();
  const l = leaseOf(await ask(d.owner, { op: "tab", v: V, act: "take", ticket: d.ticket, host: ME, how: shellSeen ? ["glued", "link"] : ["link"], mirror: true }), d.owner);
  if (!l || l.tab !== d.tab) return false;
  return show(l, win);
}

function show(l, win) {
  let w = win || Services.wm.getMostRecentWindow("navigator:browser");
  let t = guestOf(l.owner, l.tab)?.[1];
  // asked for by name in the address bar (openApp): the tab it was typed in becomes the app's
  const into = waiting.get(l.owner);
  if (!t && into && into.until >= Date.now() && !into.tab.closing && into.tab.linkedBrowser) {
    waiting.delete(l.owner);
    t = into.tab;
    w = t.ownerDocument.defaultView;
    t.setAttribute("eu-guest-owner", l.owner);
    t.setAttribute("eu-guest-tab", l.tab);
    t.linkedBrowser.fixupAndLoadURIString(guestUrl(l.owner, l.tab, l.title), { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  }
  if (!t) {
    t = w.gBrowser.addTrustedTab(guestUrl(l.owner, l.tab, l.title), { inBackground: false });
    t.setAttribute("eu-guest-owner", l.owner);
    t.setAttribute("eu-guest-tab", l.tab);
  }
  setLease(t, l.lease, l.how);
  t.removeAttribute("eu-guest-elsewhere");
  t.setAttribute("eu-guest-title", l.title);
  links.set(l.owner + " " + l.tab, l.link);
  tellPage(t);
  const said = early.get(l.lease);
  if (said) { early.delete(l.lease); Services.tm.dispatchToMainThread(() => hostAnswer(said)); }
  t.ownerDocument.defaultView.gBrowser.selectedTab = t;
  t.ownerDocument.defaultView.focus();
  placeAll(true);
  return t;
}

/** Asleep: its owner is gone; pinned, the tab stays and wakes the owner when chosen, else it goes. */
function sleepOrGo(t) {
  if (t.pinned && t.hasAttribute("eu-guest-pin")) { setLease(t, null); t.removeAttribute("eu-guest-shown"); }
  else { t.setAttribute("eu-guest-gone", "true"); t.ownerDocument.defaultView.gBrowser.removeTab(t); }
}

/**
 * A sleeping guest woken: its owner started when it is not running, then asked for the tab again. Pinned, with the
 * owner's pin (its `wake` word): at once when the tab is chosen. Otherwise only when the person [asked] (the page's
 * "Open <app> here"): the owner is asked to give that tab here again (`give`, as euhome's "Bring here"); a tab the
 * owner no longer has: the owner comes forward in its own window, and the page says so.
 */
async function wake(t, asked = false) {
  const owner = t.getAttribute("eu-guest-owner"), pin = t.getAttribute("eu-guest-pin"), id = t.getAttribute("eu-guest-tab");
  if (!pin && !asked) return false;
  if (!(await ask(owner, { op: "hello" }, 800))) await start(owner);
  for (let i = 0; i < 12; i++) {
    await seeShell();
    if (pin) {
      const l = leaseOf(await ask(owner, { op: "tab", v: V, act: "wake", pin, host: ME, how: shellSeen ? ["glued", "link"] : ["link"], mirror: true }), owner);
      if (l && l.tab === id) { for (const m of membersOf(owner, l.tab)) { setLease(m, l.lease, l.how); tellPage(m); } placeAll(true); return true; }
      if (!asked) { await sleep(500); continue; }
    }
    if (!asked) return false;
    // (the owner offers it here; `take` then finds this tab by owner and id and gives it the new lease)
    const a = await ask(owner, { op: "tab", v: V, act: "give", tab: id, host: ME });
    if (a?.ok && t.getAttribute("eu-guest-lease")) return true;
    if (a && !a.ok) break;
    await sleep(500);
  }
  if (asked) { await ask(owner, { op: "show" }, 2000); t.setAttribute("eu-guest-elsewhere", "true"); }
  return false;
}

/**
 * A CLOSED GUEST BROUGHT BACK BY CTRL+SHIFT+T (Firefox's own "Reopen closed tab"; docs/SHARED_TABS.md §30). Firefox puts
 * the tab back at its old place, but its page is only the family's guest page: the app's tab closed with it in its owner.
 * A guest the person closed here in this run ([closedHere], by its ✕) is therefore asked of its owner again at once when
 * its tab comes back (`again`, the word the Java hosts use; the owner started first when it had closed with its last
 * tab), and what the owner hands over is taken into that same tab. An owner that cannot give it: the page says so and
 * offers "Open <app> here", as after a restart; nothing else is opened. (eumail's tab comes back as about:eumail and is
 * asked for as always: EubrowserTabs.)
 */
const links = new Map();        // "owner tab" → the guest's family link (what its owner opens it again from), this run
const closedHere = new Map();   // "owner tab" → that link, for the guests the person closed here in this run
async function again(t, link) {
  const owner = t.getAttribute("eu-guest-owner"), id = t.getAttribute("eu-guest-tab"), name = t.getAttribute("eu-guest-title") || "";
  if (!(await ask(owner, { op: "hello" }, 800))) await start(owner);
  for (let i = 0; i < 12; i++) {
    const a = await ask(owner, { op: "tab", v: V, act: "again", tab: id, link, title: name, host: ME });
    let d = null; try { d = JSON.parse(String(a?.drag || "")); } catch (e) {}
    if (a?.ok && d && d.owner === owner && TAB.test(d.tab || "") && !t.closing && t.isConnected) {
      // (the owner's tab for it now: a new one when it had closed the old; `take` then finds this tab by it)
      t.setAttribute("eu-guest-tab", d.tab);
      if (await take(String(a.drag), t.ownerDocument.defaultView)) return true;
      break;
    }
    // a program just started answers before it has its window; any other no is its answer
    if (a && !["starting", "not now"].includes(String(a.error || ""))) break;
    await sleep(500);
  }
  tellPage(t, "asleep");
  return false;
}
/** A restored guest's turn: one the person closed here in this run is asked for again; else as after a restart. */
function restored(t) {
  const fresh = restoredGuest(t);
  if (!isGuest(t) || t.getAttribute("eu-guest-lease")) return;
  const k = t.getAttribute("eu-guest-owner") + " " + t.getAttribute("eu-guest-tab");
  const link = closedHere.get(k);
  if (link != null) { closedHere.delete(k); again(t, link).catch(e => report("again", e)); return; }
  if (fresh && t.selected) wake(t).then(w => { if (!w) tellPage(t, "asleep"); });
}

/**
 * A guest that Firefox's session brought back (ONE WAY IN AFTER A RESTART, EubrowserTabs.sys.mjs): Firefox 161 keeps
 * no tab attributes, so the tab is known again by its address, which says the owner, its tab and title, and for a
 * pinned guest the owner's pin (its key for waking that tab here; the Java hosts keep the same in guests.json). No
 * lease is ever in it: a lease lives one run. eumail's are not guests any more: they become about:eumail.
 */
function restoredGuest(t) {
  if (!t || isGuest(t)) return false;
  let url = t.linkedBrowser?.currentURI?.spec || "";
  if (!url.startsWith(PAGE + "?") && t.hasAttribute("pending")) {
    try { const st = JSON.parse(t.ownerDocument.defaultView.SessionStore.getTabState(t)); url = st.entries?.[(st.index || st.entries.length) - 1]?.url || ""; } catch (e) { return false; }
  }
  if (!url.startsWith(PAGE + "?")) return false;
  const [query, hash] = url.slice(PAGE.length + 1).split("#");
  const q = new URLSearchParams(query), h = new URLSearchParams(hash || "");
  const owner = q.get("owner") || "", id = q.get("tab") || "", pin = h.get("pin") || "";
  if (!APPS.has(owner) || owner === ME || owner === "eumail" || !TAB.test(id)) return false;
  t.setAttribute("eu-guest-owner", owner);
  t.setAttribute("eu-guest-tab", id);
  t.setAttribute("eu-guest-title", title(q.get("title")) || owner);
  if (t.pinned && KEY.test(pin)) t.setAttribute("eu-guest-pin", pin);
  setLease(t, null);
  return true;
}

/** What a guest's address carries (so a restart knows it again): owner, its tab, the title; when pinned, the pin after
 *  the #, the one part of an about: page's address the page may change in place (history.replaceState). */
function guestUrl(owner, tab, name) { return `${PAGE}?owner=${enc(owner)}&tab=${enc(tab)}&title=${enc(name)}`; }
function rewriteUrl(t) {
  try {
    const w = t.linkedBrowser.contentWindow;
    if (!w || !String(w.location.href).startsWith(PAGE)) return;
    const pin = t.pinned ? t.getAttribute("eu-guest-pin") : "";
    w.history.replaceState(null, "", String(w.location.href).split("#")[0] + (pin ? "#pin=" + enc(pin) : ""));
  } catch (e) { report("guest address", e); }
}

/** A family program not running is started (installed under /opt, or ~/.local/bin), as euhome and the other apps do. */
async function start(app) {
  for (const p of [`/opt/${app}/bin/${app}`, `${Services.env.get("HOME")}/.local/bin/${app}`]) {
    const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    try { f.initWithPath(p); } catch (e) { continue; }
    if (!f.exists()) continue;
    try { const pr = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess); pr.init(f); pr.run(false, ["--wait"], 1); } catch (e) { report("start", e); }
    for (let i = 0; i < 40; i++) { if (await ask(app, { op: "hello" }, 400)) return true; await sleep(250); }
    return false;
  }
  return false;
}

async function hostAnswer(o) {
  const all = guestTabs().filter(([, t]) => t.getAttribute("eu-guest-tab") === o.tab && t.getAttribute("eu-guest-lease") === o.lease && !t.closing).map(([, t]) => t);
  const found = all[0];
  switch (o.act) {
    case "recall": if (!found) return err("no lease"); all.forEach(gone); return ok();
    case "said": if (!found) return err("no lease"); if (!found.hasAttribute("eu-sub")) { found.setAttribute("eu-guest-title", title(o.title)); tellPage(found); } return ok();
    case "closed": if (!found) return err("no lease"); if (o.asleep) all.forEach(sleepOrGo); else all.forEach(gone); return ok();
    case "tabs": {
      // (said before this side has shown the tab it was taking: kept for that moment)
      if (!found && KEY.test(o.lease || "") && Array.isArray(o.tabs)) { early.set(o.lease, o); setTimeout(() => early.delete(o.lease), 5000); return ok(); }
      if (!found || !Array.isArray(o.tabs)) return err("no lease");
      const subs = o.tabs.slice(0, 100).map(x => ({ id: String(x?.id || ""), title: title(x?.title) || found.getAttribute("eu-guest-owner"), on: !!x?.on, fixed: !!x?.fixed })).filter(x => TAB.test(x.id));
      const owner = found.getAttribute("eu-guest-owner");
      const open = mirror(all, subs, {
        make(ref, where) {
          const g = ref.ownerDocument.defaultView.gBrowser;
          const t = g.addTrustedTab(guestUrl(owner, o.tab, owner), { inBackground: true, index: g.tabs.indexOf(ref) + (where === "after" ? 1 : 0) });
          t.setAttribute("eu-guest-owner", owner); t.setAttribute("eu-guest-tab", o.tab);
          setLease(t, o.lease, ref.getAttribute("eu-guest-how"));
          return t;
        },
        title(t, s) { t.setAttribute("eu-guest-title", s); tellPage(t); },
        remove: gone,
      });
      follow(open, membersOf(owner, o.tab));
      return ok();
    }
    // A LENT APP'S NOTIFICATION (docs/SHARED_TABS.md §19): an owner living only as a tab here has eubrowser tell it, as
    // eubrowser's own; clicked, this window comes forward with that tab chosen and the owner opens what it was about
    case "notify": {
      if (!found || !TAB.test(String(o.id || ""))) return err("no lease");
      const owner = found.getAttribute("eu-guest-owner");
      const shown = hostAlert(owner, o.id, o.title, o.body, () => {
        const now = membersOf(owner, o.tab);
        const t = now.find(x => x.getAttribute("eu-sub") === o.sub) || now.find(x => x.selected) || now[0];
        if (!t) return;
        const w = t.ownerDocument.defaultView;
        w.gBrowser.selectedTab = t;
        raiseWindow(w);
        const lease = t.getAttribute("eu-guest-lease");
        if (lease) ask(owner, { op: "tab", v: V, act: "clicked", tab: o.tab, lease, id: String(o.id) });
      });
      return shown ? ok() : err("not shown");
    }
    // A LINK CLICKED IN A LENT APP (§23): a tab of the window it is shown in, right after its tab
    case "open": {
      if (!found) return err("no lease");
      // a PDF handed over as a file: this browser's download and reader (EubrowserTabs openSaved)
      if (o.saved) return (await openSaved(all, o.saved, o.name)) ? ok() : err("not opened");
      return openFor(all, o.url, o.bg) ? ok() : err("not opened");
    }
    case "unnotify": {
      if (!found) return err("no lease");
      unAlert(found.getAttribute("eu-guest-owner"), o.id);
      return ok();
    }
    case "badge": {
      if (!found) return err("no lease");
      if (o.on) { const shown = all.some(t => t.selected && t.ownerDocument.defaultView === Services.wm.getMostRecentWindow("navigator:browser")); wearOrb(all, shown); }
      else unwearOrb(all);
      return ok();
    }
  }
  return null;
}

/** Where every guest's page stands: the one open in a window (and not covered) is shown there, every other one is not.
 *  One word per lending: an owner's several tabs here (ONE ROW OF TABS) are one page, shown when any of them is open. */
let placing = 0;
async function placeAll(focus = false) {
  const n = ++placing;
  const leases = new Map();
  for (const [w, t] of guestTabs()) {
    const lease = t.getAttribute("eu-guest-lease");
    if (!lease || t.getAttribute("eu-guest-how") !== "glued") continue;
    // (a guest's tab gone to another page, an address typed in its bar: the owner's page is not laid over it; Back returns)
    const open = w.gBrowser.selectedTab === t && !away(t) && !covered(w) && !w.gURLBar?.view?.isOpen && w.windowState !== w.STATE_MINIMIZED;
    const was = leases.get(lease);
    if (!was || (open && !was.open)) leases.set(lease, { w, t, open });
  }
  for (const [lease, { w, t, open: shown }] of leases) {
    const r = w.gBrowser.tabpanels.getBoundingClientRect();
    const at = v => Math.max(0, Math.round(v));
    const a = { op: "host", key: lease, window: 0, title: w.document.title, left: at(r.left), top: at(r.top), right: at(w.innerWidth - r.right), bottom: at(w.innerHeight - r.bottom), shown, focus: shown && focus };
    shell(a);
    ask(t.getAttribute("eu-guest-owner"), { op: "tab", v: V, act: "place", tab: t.getAttribute("eu-guest-tab"), lease, window: 0, left: a.left, top: a.top, right: a.right, bottom: a.bottom, shown });
    // a window's title follows its tab a moment later: told once more, so eushell finds the window by it
    sleep(400).then(() => { if (n === placing) shell(Object.assign({}, a, { title: w.document.title, focus: false })); });
  }
}

async function tick() {
  await seeShell();
  // the owner: a host that went without a word gives its tab back
  for (const [id, l] of lent) if (l.until < Date.now()) home(id, "host gone");
  // the host: still showing; an owner gone sleeps (pinned) or goes
  const asked = new Set();
  for (const [, t] of guestTabs()) {
    const lease = t.getAttribute("eu-guest-lease");
    if (!lease || asked.has(lease)) continue;
    asked.add(lease);
    const owner = t.getAttribute("eu-guest-owner"), id = t.getAttribute("eu-guest-tab");
    const a = await ask(owner, { op: "tab", v: V, act: "here", tab: id, lease }, 2000);
    if (a?.ok) { missed.delete(lease); continue; }
    if (a === null && (missed.get(lease) || 0) < 1) { missed.set(lease, 1); continue; }
    missed.delete(lease);
    for (const m of membersOf(owner, id)) if (m.getAttribute("eu-guest-lease") === lease) sleepOrGo(m);
  }
}

// ── the door ────────────────────────────────────────────────────────────────
async function answer(o) {
  if (o.op === "hello") return ok({ version: 1, offers: ["tab", "show", "tones", "pdf"] });
  // a PDF of the person's own, in this browser's reader where it lies (euview's "Open in eubrowser's reader"; openOwn)
  if (o.op === "pdf") return (await openOwn(o.path)) ? ok() : err("not opened");
  if (o.op === "tones") return ChromeUtils.importESModule("resource://eubrowser-tabs/EuTones.sys.mjs").answer(o);
  if (o.op === "show") { const w = Services.wm.getMostRecentWindow("navigator:browser"); w?.focus(); return ok(); }
  if (o.op !== "tab" || o.v !== V) return err("unknown");
  if (o.act === "offer") {
    // another program's window, passed on from another family app's strip (docs/SHARED_TABS.md §22): eushell's ticket
    let d = null; try { d = JSON.parse(String(o.drag || "")); } catch (e) {}
    if (d?.owner === "window") return (await ChromeUtils.importESModule("resource://eubrowser-tabs/EubrowserWindows.sys.mjs").takeOffered(d)) ? ok() : err("not taken");
    return (await take(String(o.drag || ""))) ? ok() : err("not taken");
  }
  if (o.act === "list") return ok({ tabs: browsers().flatMap(w => [...w.gBrowser.tabs].filter(lendable).map(t => ({ tab: idOf(t), title: title(t.label), link: linkOf(t), host: lent.get(idOf(t))?.host || null }))) });
  if (o.act === "give") {
    const t = tabById(String(o.tab || "")), host = String(o.host || "");
    if (!t || !lendable(t) || !APPS.has(host) || host === ME) return err("not taken");
    const d = ticket(t);
    const a = await ask(host, { op: "tab", v: V, act: "offer", drag: JSON.stringify(Object.assign({ v: V }, d)) });
    return a?.ok ? ok() : err("not taken");
  }
  // A WEB TAB OF eubrowser'S THAT WAS SHOWN IN [host] AND CLOSED THERE IS WANTED BACK (its Ctrl+Shift+T; docs/SHARED_TABS.md
  // §30): the tab still open goes as it is; one that closed with its page is opened again from its address (http(s)
  // only, loaded as a link is: the page afresh, not its scroll or what was typed in it), in the background, and what
  // the host takes it by is the answer. Nothing else is ever handed over in its place.
  if (o.act === "again") {
    const host = String(o.host || "");
    if (!APPS.has(host) || host === ME) return err("bad host");
    let t = tabById(String(o.tab || ""));
    if (t && !lendable(t)) t = null;
    if (t && lent.get(idOf(t))?.until >= Date.now()) return { ok: false, error: "elsewhere", host: lent.get(idOf(t)).host };
    if (!t) {
      const m = /^eu:\/\/eubrowser\/page\/([^?#]+)/.exec(String(o.link || "").slice(0, 4000));
      let uri = null; try { uri = Services.io.newURI(decodeURIComponent(m[1])); } catch (e) {}
      if (!uri || !["http", "https"].includes(uri.scheme)) return err("closed");
      const w = Services.wm.getMostRecentWindow("navigator:browser");
      if (!w?.gBrowser) return err("not now");
      t = w.gBrowser.addTab(uri.spec, { triggeringPrincipal: Services.scriptSecurityManager.createNullPrincipal({}), inBackground: true });
    }
    return ok({ drag: JSON.stringify(Object.assign({ v: V }, ticket(t))) });
  }
  return (await ownerAnswer(o)) || (await hostAnswer(o)) || err("unknown");
}

function serve() {
  const f = sock(ME);
  try { if (f.exists()) { /* a live eubrowser answers there already (the eumessages instance never serves) */ f.remove(false); } } catch (e) {}
  const server = Cc["@mozilla.org/network/server-socket;1"].createInstance(Ci.nsIServerSocket);
  server.initWithFilename(f, 0o600, 8);
  server.asyncListen({
    onSocketAccepted: (_, t) => {
      const out = t.openOutputStream(Ci.nsITransport.OPEN_BLOCKING, 0, 0);
      const input = t.openInputStream(0, 0, 0).QueryInterface(Ci.nsIAsyncInputStream);
      const bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream);
      bin.setInputStream(input);
      const buf = [];
      // the answer is let go before the line is (closing the transport at once can drop what waits to be sent)
      const close = () => { try { out.flush(); } catch (e) {} try { out.close(); } catch (e) {} try { input.close(); } catch (e) {} };
      const wait = () => input.asyncWait({
        onInputStreamReady: () => {
          try {
            const n = input.available();
            if (!n) { wait(); return; }   // (a closed connection throws instead)
            for (const b of bin.readByteArray(n)) {
              if (b !== 10) { if (buf.length > 65536) { close(); return; } buf.push(b); continue; }
              let o = null; try { o = JSON.parse(new TextDecoder().decode(new Uint8Array(buf))); } catch (e) {}
              Promise.resolve(o ? answer(o) : err("bad request")).catch(e => { report("answer", e); return err("failed"); }).then(a => {
                const s = JSON.stringify(a).replace(/[\u007f-￿]/g, c => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0")) + "\n";
                try { out.write(s, s.length); } catch (e) {}
                close();
              });
              return;
            }
            wait();
          } catch (e) { close(); }
        },
      }, 0, 0, Services.tm.mainThread);
      wait();
    },
    onStopListening: () => {},
  });
  Services.obs.addObserver(() => {
    for (const [id, l] of lent) ask(l.host, { op: "tab", v: V, act: "closed", tab: id, lease: l.lease, asleep: true }, 500);
    // (the guests here close with eubrowser: EubrowserClose.sys.mjs, closeGuests, §25)
    try { server.close(); f.remove(false); } catch (e) {}
  }, "quit-application-granted");
}

// ── each window ──────────────────────────────────────────────────────────────
let hosts = [];
async function seeHosts() {
  const found = [];
  for (const app of APPS) if (app !== ME && sock(app).exists()) { const a = await ask(app, { op: "hello" }, 500); if (a?.offers?.includes?.("tab")) found.push(app); }
  hosts = found;
}

function onWindow(win) {
  const doc = win.document, g = win.gBrowser;
  if (!g) return;
  const later = () => win.setTimeout(() => placeAll(), 0);
  // a guest brought back by the session (ONE WAY IN AFTER A RESTART): known again by its address
  // (or by Ctrl+Shift+T: a guest closed here in this run is asked of its owner again, `restored`)
  g.tabContainer.addEventListener("SSTabRestoring", e => restored(e.target));
  g.tabContainer.addEventListener("TabSelect", e => {
    const t = e.target;
    restoredGuest(t);
    if (isGuest(t) && !t.getAttribute("eu-guest-lease")) wake(t).then(w => { if (!w) tellPage(t, "asleep"); });
    placeAll(isGuest(t));
    if (isGuest(t)) {
      const owner = t.getAttribute("eu-guest-owner"), id = t.getAttribute("eu-guest-tab"), lease = t.getAttribute("eu-guest-lease");
      unwearOrb(membersOf(owner, id));
      // one of the owner's own tabs: the owner shows that one
      const sub = t.getAttribute("eu-sub");
      if (sub && lease) { chosen(); ask(owner, { op: "tab", v: V, act: "pick", tab: id, lease, sub }); }
    }
  });
  for (const ev of ["TabMove", "TabPinned", "TabUnpinned"]) g.tabContainer.addEventListener(ev, later);
  g.tabContainer.addEventListener("TabPinned", e => pinGuest(e.target, true));
  g.tabContainer.addEventListener("TabUnpinned", e => pinGuest(e.target, false));
  g.tabContainer.addEventListener("TabClose", e => {
    const t = e.target;
    if (!isGuest(t) || e.detail?.adoptedBy || t.getAttribute("eu-guest-gone") === "true") return;
    const lease = t.getAttribute("eu-guest-lease");
    const owner = t.getAttribute("eu-guest-owner"), id = t.getAttribute("eu-guest-tab");
    // one of the owner's own tabs, others still here: that one closes there
    if (lease && membersOf(owner, id).some(m => m !== t)) {
      const sub = t.getAttribute("eu-sub");
      if (sub && t.getAttribute("eu-sub-gone") !== "true") ask(owner, { op: "tab", v: V, act: "shut", tab: id, lease, sub });
      return;
    }
    // closed here: it closes there (the owner asks first when it has something unsaved; its last tab: the owner closes)
    if (lease) {
      // remembered for Ctrl+Shift+T (`again`); the list stays short: Firefox keeps 25 closed tabs a window
      if (owner !== "eumail") { closedHere.set(owner + " " + id, links.get(owner + " " + id) || ""); if (closedHere.size > 50) closedHere.delete(closedHere.keys().next().value); }
      ask(owner, { op: "tab", v: V, act: "back", tab: id, lease, close: true });
    }
  });
  for (const ev of ["resize", "sizemodechange", "activate"]) win.addEventListener(ev, later);
  g.addTabsProgressListener({ onLocationChange(b) { if (b === g.selectedBrowser) later(); } });
  new win.ResizeObserver(later).observe(g.tabpanels);
  doc.addEventListener("popupshown", e => { if (e.target.localName !== "tooltip") later(); }, true);
  doc.addEventListener("popuphidden", e => { if (e.target.localName !== "tooltip") later(); }, true);
  const urlbar = doc.getElementById("urlbar");
  if (urlbar) new win.MutationObserver(later).observe(urlbar, { attributes: true, attributeFilter: ["open"] });

  // A TAB LET GO OUTSIDE eubrowser'S WINDOWS: over a family app's window (eushell says whose) it goes there;
  // anywhere else Firefox's own tear-off, a window of its own, as always.
  // A Wayland drag let go over an X11 window that never answers the drop (a Java app's first drop since it
  // started) never ends: Firefox hears no dragend until the next click. So while a tab is dragged, eushell is
  // asked whether the button is still down; up, the tab is placed by where the pointer is, dragend or not.
  let dragging = null;   // { tab, done }
  const letGo = (tab, cancelled, u) => {
    const there = u?.app;
    (async () => {
      // eumail's own tab here: eumail goes there itself, as from its gear's "Move to"
      if (isEumail(tab)) { if (there && there !== ME && there !== "eumail" && APPS.has(there)) await eumailTo(there); return; }
      if (there && there !== ME && APPS.has(there)) {
        const d = isGuest(tab) ? { owner: tab.getAttribute("eu-guest-owner"), tab: tab.getAttribute("eu-guest-tab"), ticket: tab.getAttribute("eu-guest-lease") } : ticket(tab);
        const a = await ask(there, { op: "tab", v: V, act: "offer", drag: JSON.stringify(Object.assign({ v: V }, d)) });
        if (a?.ok) return;
      }
      // not a family window, or it didn't take it: Firefox's own tear-off (never after Escape)
      if (!cancelled && !tab.closing && tab.ownerDocument.defaultView.gBrowser.tabs.length > 1) tab.ownerDocument.defaultView.gBrowser.replaceTabWithWindow(tab);
    })().catch(e => report("let go", e));
  };
  g.tabContainer.addEventListener("dragstart", e => {
    if (!shellSeen) return;
    const tab = e.target?.closest?.("tab");
    if (!tab || !(lendable(tab) || isGuest(tab) || isEumail(tab))) return;
    const mine = dragging = { tab, done: false };
    (async () => {
      await sleep(300);
      for (let i = 0; i < 600 && dragging === mine && !mine.done; i++) {
        const u = await shell({ op: "under" });
        if (!u || u.button !== false) { await sleep(120); continue; }
        // the button is up: give dragend a moment, then go by the pointer
        await sleep(400);
        // over eubrowser itself or nothing of the family: Firefox's own ending stands
        if (mine.done || dragging !== mine || !u.app || u.app === ME) return;
        mine.done = true;
        // the session Firefox still holds open is ended, so the next click is an ordinary click
        try { const ds = Cc["@mozilla.org/widget/dragservice;1"].getService(Ci.nsIDragService); const sess = ds.getCurrentSession?.(win); sess?.endDragSession?.(true); } catch (er) {}
        letGo(tab, false, u);
        return;
      }
    })().catch(er => report("drag watch", er));
  }, true);
  g.tabContainer.addEventListener("dragend", e => {
    const dt = e.dataTransfer;
    const mine = dragging; dragging = null;
    if (mine?.done) { e.stopImmediatePropagation(); return; }
    if (mine) mine.done = true;
    // a drop on an X11 (XWayland) window is reported by Wayland as cancelled: the pointer's place decides, below
    if (!shellSeen || !dt || dt.dropEffect !== "none") return;
    const cancelled = dt.mozUserCancelled;
    // the dragged tab, as Firefox carries it (the event's own target is not always the tab)
    let tab = null;
    try { tab = dt.mozGetDataAt("application/x-moz-tabbrowser-tab", 0); } catch (er) {}
    tab = tab?.localName === "tab" ? tab : e.target?.closest?.("tab");
    if (!tab || !(lendable(tab) || isGuest(tab) || isEumail(tab))) return;
    e.stopImmediatePropagation();
    shell({ op: "under" }).then(u => letGo(tab, cancelled, u));
  }, true);

  dropsHere(win);

  // "Move to …" on a tab's menu
  const menu = doc.getElementById("tabContextMenu");
  if (menu && !doc.getElementById("eubrowser-move-to")) {
    const m = doc.createXULElement("menu"); m.id = "eubrowser-move-to"; m.setAttribute("label", "Move to");
    const pop = doc.createXULElement("menupopup"); m.appendChild(pop); menu.appendChild(m);
    menu.addEventListener("popupshowing", e => {
      if (e.target !== menu) return;
      const tab = win.TabContextMenu?.contextTab;
      const ok = tab && (lendable(tab) || isGuest(tab)) && hosts.length;
      m.hidden = !ok;
      pop.replaceChildren();
      for (const h of hosts) {
        if (isGuest(tab) && h === tab.getAttribute("eu-guest-owner")) continue;
        const it = doc.createXULElement("menuitem"); it.setAttribute("label", h);
        it.addEventListener("command", () => moveTabTo(tab, h));
        pop.appendChild(it);
      }
      if (isGuest(tab)) {
        const back = doc.createXULElement("menuitem"); back.setAttribute("label", "Back to " + tab.getAttribute("eu-guest-owner"));
        back.addEventListener("command", () => { const lease = tab.getAttribute("eu-guest-lease"), owner = tab.getAttribute("eu-guest-owner"), id = tab.getAttribute("eu-guest-tab"); if (lease) ask(owner, { op: "tab", v: V, act: "back", tab: id, lease }); membersOf(owner, id).forEach(gone); });
        pop.appendChild(back);
        m.hidden = false;
      }
    });
  }
  // "New <owner> tab" on an owner's own tabs here (ONE ROW OF TABS): a new tab there, which then comes here
  if (menu && !doc.getElementById("eubrowser-guest-newtab")) {
    const n = doc.createXULElement("menuitem"); n.id = "eubrowser-guest-newtab";
    n.addEventListener("command", () => { const t = win.TabContextMenu?.contextTab; const lease = t?.getAttribute("eu-guest-lease"); if (lease) ask(t.getAttribute("eu-guest-owner"), { op: "tab", v: V, act: "new", tab: t.getAttribute("eu-guest-tab"), lease }); });
    menu.appendChild(n);
    menu.addEventListener("popupshowing", e => {
      if (e.target !== menu) return;
      const t = win.TabContextMenu?.contextTab;
      n.hidden = !(isGuest(t) && t.hasAttribute("eu-sub") && t.getAttribute("eu-guest-lease"));
      if (!n.hidden) n.setAttribute("label", `New ${t.getAttribute("eu-guest-owner")} tab`);
    });
  }
  // a restored guest: asleep until chosen (a pinned one wakes its owner then, by its pin)
  for (const t of g.tabs) { restoredGuest(t); if (isGuest(t)) setLease(t, null); }
  if (isGuest(g.selectedTab)) wake(g.selectedTab);
}

// ── a family tab dragged here from another program (docs/SHARED_TABS.md §15) ──────────────────
// A family app that is a Mozilla program (eumail) puts its drag words under DRAG_TYPE in the drag itself,
// so this window sees a family tab coming and shows that it takes it as it does its own tabs (the drop
// cursor, Firefox's own insertion marker in the strip), and takes it on the drop, eushell or not (a Wayland
// drop between two Wayland programs). The words are only a ticket for the owner's door, as `offer` carries
// them; nothing of a page is in them. A drag from a page, or from eubrowser itself, has a source node here
// and is never taken for one.
const DRAG_TYPE = "application/x-eu-tab";
function familyDrag(dt) { try { return !!dt && !dt.mozSourceNode && dt.types.includes(DRAG_TYPE); } catch (e) { return false; } }

function dropsHere(win) {
  const g = win.gBrowser, tabs = g.tabContainer;
  const marker = () => tabs.querySelector(".tab-drop-indicator");
  const items = () => { try { return tabs.dragAndDropElements || g.visibleTabs; } catch (e) { return g.visibleTabs; } };
  // where it would go: Firefox's own reckoning for a drop, by the middle of the tab under the pointer
  const index = e => { try { return tabs.tabDragAndDrop._getDropIndex(e); } catch (er) { return items().length; } };
  const mark = e => {
    const m = marker(); if (!m) return;
    const els = items(), n = index(e), box = tabs.arrowScrollbox.getBoundingClientRect();
    const v = !!tabs.verticalMode, rtl = !v && win.getComputedStyle(tabs).direction == "rtl";
    let at = 0;
    if (els.length) {
      const last = n >= els.length, r = (last ? els.at(-1) : els[n]).getBoundingClientRect();
      at = v ? (last ? r.bottom : r.top) - box.top : rtl ? box.right - (last ? r.left : r.right) : (last ? r.right : r.left) - box.left;
    }
    m.hidden = false;
    at += v ? m.clientHeight : m.clientWidth / 2;
    m.style.transform = v ? `translateY(${Math.round(at)}px)` : `translateX(${Math.round(rtl ? -at : at)}px)`;
  };
  const hide = () => { const m = marker(); if (m) m.hidden = true; };
  const over = e => {
    if (!familyDrag(e.dataTransfer)) return;
    e.preventDefault(); e.stopImmediatePropagation();
    e.dataTransfer.dropEffect = "move";
    if (e.type === "dragover") mark(e);
  };
  tabs.addEventListener("dragenter", over, true);
  tabs.addEventListener("dragover", over, true);
  tabs.addEventListener("dragleave", e => { if (familyDrag(e.dataTransfer) && !(e.relatedTarget && tabs.contains(e.relatedTarget))) hide(); }, true);
  tabs.addEventListener("drop", e => {
    const dt = e.dataTransfer;
    if (!familyDrag(dt)) return;
    e.preventDefault(); e.stopImmediatePropagation();
    hide();
    let text = ""; try { text = dt.getData(DRAG_TYPE); } catch (er) {}
    const n = index(e);
    droppedHere(text, win, n).catch(er => report("drop", er));
  }, true);
}

async function droppedHere(text, win, n) {
  let d = null; try { d = JSON.parse(text); } catch (e) {}
  if (!d || !APPS.has(d.owner) || d.owner === ME) return;
  const t = await take(text, win);
  if (t?.localName === "tab") { placeAt(win, t, n); return; }
  if (d.owner !== "eumail") return;
  // eumail here already: its tab comes forward
  const there = guestOf("eumail", String(d.tab || ""))?.[1] || browsers().flatMap(w => [...w.gBrowser.tabs]).find(isEumail);
  if (there) { there.ownerDocument.defaultView.gBrowser.selectedTab = there; return; }
  // eumail without eushell: its own tab here all the same (EubrowserTabs: it says that eumail shows here only
  // with eushell, and stays in its own window meanwhile)
  if (shellSeen) return;
  openHere(win).catch(e => report("eumail here", e));
  const mine = [...win.gBrowser.tabs].find(x => x.getAttribute("eubrowser-eumail") === "true");
  if (mine) placeAt(win, mine, n);
}

/** [t] put where the drop marker stood (the n-th of the strip's items before it came). */
function placeAt(win, t, n) {
  try {
    const g = win.gBrowser;
    if (t.ownerDocument.defaultView !== win) return;
    const before = (g.tabContainer.dragAndDropElements || g.visibleTabs)[n];
    if (before && before !== t) g.moveTabBefore(t, before);
  } catch (e) { report("place", e); }
}

async function pinGuest(t, on) {
  if (!isGuest(t)) return;
  const lease = t.getAttribute("eu-guest-lease");
  if (!lease) { if (!on) { t.removeAttribute("eu-guest-pin"); rewriteUrl(t); } return; }
  const a = await ask(t.getAttribute("eu-guest-owner"), { op: "tab", v: V, act: "pinned", tab: t.getAttribute("eu-guest-tab"), lease, on });
  if (on && KEY.test(a?.pin || "")) t.setAttribute("eu-guest-pin", a.pin); else if (!on) t.removeAttribute("eu-guest-pin");
  rewriteUrl(t);
}

// ── about:eutab ─────────────────────────────────────────────────────────────
function tellPage(t, how) {
  try { t.linkedBrowser.contentWindow?.eubrowserGuest?.({ owner: t.getAttribute("eu-guest-owner"), title: t.getAttribute("eu-guest-title"), asleep: how === "asleep" || !t.getAttribute("eu-guest-lease"), elsewhere: t.hasAttribute("eu-guest-elsewhere") }); } catch (e) {}
}
/** Another program's window held in a tab here, passed on to [host] (EubrowserWindows): [d] = {owner: "window", tab, ticket}. */
export async function offerWindow(host, d) {
  if (!APPS.has(host) || host === ME) return false;
  return !!(await ask(host, { op: "tab", v: V, act: "offer", drag: JSON.stringify(Object.assign({ v: V }, d)) }))?.ok;
}
/** "Move to [host]" for [tab] (a web tab of eubrowser's, or a guest on to a third app). */
export async function moveTabTo(tab, host) {
  const d = isGuest(tab) ? { owner: tab.getAttribute("eu-guest-owner"), tab: tab.getAttribute("eu-guest-tab"), ticket: tab.getAttribute("eu-guest-lease") } : ticket(tab);
  return !!(await ask(host, { op: "tab", v: V, act: "offer", drag: JSON.stringify(Object.assign({ v: V }, d)) }))?.ok;
}
/**
 * A FAMILY APP BY NAME IN THE ADDRESS BAR (Jim, 2026-12-02: "to open apps in tabs, should be able to just type app name in
 * address bar"; docs/SHARED_TABS.md §20): [app] comes into [tab], the tab it was typed in, as "Move to eubrowser" would
 * bring it (the owner is started without a window of its own when it isn't running, then gives its tab here; the tab's
 * page before stays in its history, so Back returns to it). An app that lends no tab
 * ([OWN_WINDOW]), or has none to give: its own window comes forward instead. True when it came into the tab.
 */
const waiting = new Map();   // owner → { tab, until }: the tab an app asked for by name is to come into
export async function openApp(app, tab) {
  if (!APPS.has(app) || app === ME) return false;
  const lends = !OWN_WINDOW.has(app);
  let fresh = false;
  if (!(await ask(app, { op: "hello" }, 800))) {
    if (!lends) return launchOwn(app);
    if (!(await start(app))) return false;
    fresh = true;
  }
  if (lends) {
    // already a tab here: that one comes forward (one owner, one place)
    for (let i = 0; i < 8; i++) {
      const a = await ask(app, { op: "tab", v: V, act: "list" }, 2000);
      const tabs = (a?.tabs || []).filter(x => TAB.test(x?.tab || ""));
      const here = tabs.map(x => guestOf(app, x.tab)).find(Boolean);
      if (here) { const [w, t] = here; w.gBrowser.selectedTab = t; w.focus(); return true; }
      const free = tabs.find(x => !x.host) || tabs[0];
      if (free) {
        // a Java program just started (or its first tab just opened) learns that eushell is there only some seconds in
        // (eu-desk OwnerTabs asks every 5 s); asked before, it lends its page as a bare link, not laid over this tab (run
        // 2026-12-02)
        await seeShell();
        if (fresh && shellSeen) await sleep(5500);
        waiting.set(app, { tab, until: Date.now() + 20000 });
        const g = await ask(app, { op: "tab", v: V, act: "give", tab: free.tab, host: ME }, 8000);
        if (g?.ok) return true;
        waiting.delete(app);
        break;
      }
      // eufiles started without a window has no folder open yet: its home folder (as its own window would open)
      // (`quiet`: eufiles opens no window of its own for it, so none is left behind once the folder is here, §22)
      if (app === "eufiles" && i === 1) { await ask(app, { op: "open", path: Services.env.get("HOME"), quiet: true }, 3000); fresh = true; }
      // (a program just started has not opened its tab yet)
      await sleep(500);
    }
  }
  return launchOwn(app);
}
/** [app] in its own window: brought forward, or started. */
async function launchOwn(app) {
  if (await ask(app, { op: "show" }, 2000)) return false;
  for (const p of [`/opt/${app}/bin/${app}`, `${Services.env.get("HOME")}/.local/bin/${app}`]) {
    const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    try { f.initWithPath(p); } catch (e) { continue; }
    if (!f.exists()) continue;
    try { const pr = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess); pr.init(f); pr.run(false, [], 0); } catch (e) { report("start", e); }
    return false;
  }
  return false;
}

/** A family app's own icon, as its install laid it (a Java app's under /opt/<app>/lib, a Mozilla one's in the icon
 *  theme): what its tabs here show, as a site's tab shows the site's. Never changed, only shown. */
export function iconOf(app) {
  if (!APPS.has(app)) return null;
  const data = Services.env.get("XDG_DATA_HOME") || Services.env.get("HOME") + "/.local/share";
  const ways = [`/opt/${app}/lib/${app}.png`];
  for (const s of [64, 48, 128, 32]) ways.push(`${data}/icons/hicolor/${s}x${s}/apps/${app}.png`, `/usr/share/icons/hicolor/${s}x${s}/apps/${app}.png`);
  for (const p of ways) {
    const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
    try { f.initWithPath(p); if (f.exists()) return Services.io.newFileURI(f).spec; } catch (e) {}
  }
  return null;
}
/** What is lent now, for a look from outside (tests, euhome): tab id → host, how, seconds left. */
/**
 * CLOSING A WINDOW CLOSES WHAT IS IN IT (§25, Jim 2026-12-02): every family guest in eubrowser windows [wins] (all when
 * null) is closed in its owner exactly as its tab's ✕ would (`back` with `close`: the owner closes when that was all it
 * had), after eushell is told the page is ending, so its window is never seen on its way out. A guest with tabs still in
 * another eubrowser window that stays open: only the ones here close there (`shut`). Resolves once the owners answered.
 */
export function closeGuests(wins = null) {
  const ws = wins || browsers();
  const here = [];
  for (const w of ws) for (const t of w.gBrowser?.tabs || []) if (isGuest(t) && t.getAttribute("eu-guest-lease") && t.getAttribute("eu-guest-gone") !== "true") here.push(t);
  const asks = [], done = new Set();
  for (const t of here) {
    const owner = t.getAttribute("eu-guest-owner"), id = t.getAttribute("eu-guest-tab"), lease = t.getAttribute("eu-guest-lease");
    const elsewhere = guestTabs().some(([w, o]) => !ws.includes(w) && o.getAttribute("eu-guest-lease") === lease);
    const sub = t.getAttribute("eu-sub");
    t.setAttribute("eu-guest-gone", "true");
    if (elsewhere) { if (sub) asks.push(ask(owner, { op: "tab", v: V, act: "shut", tab: id, lease, sub }, 1500)); continue; }
    if (done.has(lease)) continue;
    done.add(lease);
    asks.push(shell({ op: "ending", key: lease }).then(() => ask(owner, { op: "tab", v: V, act: "back", tab: id, lease, close: true }, 1500)));
  }
  return Promise.all(asks);
}

/** The same said to eushell at once, while [wins] are still on screen (before they go): each guest page here is ending. */
export function endingIn(wins = null) {
  const ws = wins || browsers();
  for (const w of ws) for (const t of w.gBrowser?.tabs || []) {
    const lease = t.getAttribute("eu-guest-lease");
    if (!isGuest(t) || !lease || t.getAttribute("eu-guest-gone") === "true") continue;
    if (guestTabs().some(([o, x]) => !ws.includes(o) && x.getAttribute("eu-guest-lease") === lease)) continue;
    shell({ op: "ending", key: lease });
  }
}

export function lentNow() { return [...lent].map(([id, l]) => ({ id, host: l.host, how: l.how, left: Math.round((l.until - Date.now()) / 1000) })); }
export function pageLoaded(page) {
  for (const w of browsers()) for (const t of w.gBrowser.tabs) if (t.linkedBrowser.contentWindow === page) restored(t);
  for (const [, t] of guestTabs()) if (t.linkedBrowser.contentWindow === page) { tellPage(t); if (t.selected) placeAll(true); }
}
export function wakeFrom(page) { for (const [, t] of guestTabs()) if (t.linkedBrowser.contentWindow === page) { t.removeAttribute("eu-guest-elsewhere"); wake(t, true).then(w => { if (!w) tellPage(t, "asleep"); }); } }
/** The page is a guest of this run (it wears the guest's marks), not one a restart brought back. */
export function liveGuest(page) { return guestTabs().some(([, t]) => t.linkedBrowser.contentWindow === page); }

class About {
  QueryInterface = ChromeUtils.generateQI(["nsIAboutModule"]);
  newChannel(uri, info) {
    const c = Services.io.newChannelFromURIWithLoadInfo(Services.io.newURI("resource://eubrowser-tabs/eutab.html"), info);
    c.originalURI = uri;
    c.owner = Services.scriptSecurityManager.getSystemPrincipal();
    return c;
  }
  // no URI_SAFE_FOR_UNTRUSTED_CONTENT: a web page can neither open, frame nor fetch it
  getURIFlags() { return Ci.nsIAboutModule.ALLOW_SCRIPT | Ci.nsIAboutModule.IS_SECURE_CHROME_UI | Ci.nsIAboutModule.HIDE_FROM_ABOUTABOUT; }
  getChromeURI() { return Services.io.newURI("resource://eubrowser-tabs/eutab.html"); }
}

let started = false;
export function init() {
  if (started || !RUN) return;
  started = true;
  try {
    Components.manager.QueryInterface(Ci.nsIComponentRegistrar).registerFactory(
      Components.ID("{8e2f6b0a-41c3-4d7e-b5a9-0c3d7f1e2a55}"), "about:eutab", "@mozilla.org/network/protocol/about;1?what=eutab",
      { createInstance: iid => new About().QueryInterface(iid) });
  } catch (e) { report("about:eutab", e); }
  try { serve(); } catch (e) { report("door", e); }
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { report("window", e); } }, "browser-delayed-startup-finished");
  setInterval(() => { tick().catch(e => report("tick", e)); }, HERE_MS);
  setInterval(() => { seeHosts().catch(() => {}); }, 10000);
  seeShell(); seeHosts();
}
