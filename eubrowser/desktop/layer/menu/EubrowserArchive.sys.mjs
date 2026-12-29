/* "Find an archived version" (Jim, 2026-12-27: "add button in the settings, like next to translate page, for
 * 'find archived version' that quickly jumps to a wayback machine search, by default loading the most recent one
 * with the option to go back further").
 *
 * Where: the app menu (≡), right under Firefox's own "Translate page…"; and the menu bar's Tools menu (Alt), after
 * eubrowser's other actions. A press opens, in a new tab beside the page, the Internet Archive's Wayback Machine at
 * the newest copy it keeps of the page in front: https://web.archive.org/web/2/<the page's address> (a date that
 * begins "2" is completed by the Wayback Machine to the latest one it has). Its own bar at the top of that copy has
 * the calendar for older ones; when it keeps none, its own page says so.
 *
 * WHAT MUST HOLD: nothing is asked of that service before the person presses. No look whether a copy exists, no
 * connection opened ahead, nothing while the menu is open; the button is greyed by the page's address alone. Only
 * http and https pages have one; a name and password written in an address are never sent along. The host is a
 * constant of this file (no pref, no mirror); testOrigin() is for the test alone and takes only
 * http://127.0.0.1:<port>. No test may contact web.archive.org (tests/archive_test.py: a stand-in on 127.0.0.1).
 *
 * Loaded by EubrowserMenu.init, so only in windows eubrowser's launcher started. Firefox's own files are untouched.
 */

const WAYBACK = "https://web.archive.org";
const LABEL = "Find an archived version";
const TIP = "Opens the newest copy of this page kept by the Internet Archive's Wayback Machine, in a new tab. Its own bar there goes further back. Nothing is asked of it before you press.";
const TIP_OFF = "Only web pages have archived copies.";
const IDS = ["eubrowser-appmenu-archive", "eubrowser-tools-archive"];

let origin = WAYBACK;
let started = false;

/** For tests/archive_test.py alone: a stand-in on this computer in the Wayback Machine's place. */
export function testOrigin(o) {
  if (!/^http:\/\/127\.0\.0\.1:\d{1,5}$/.test(String(o))) throw new Error("only a stand-in on 127.0.0.1");
  origin = String(o);
}

/** The archive's address for a page's address; null for anything that is not an http(s) page. */
export function address(url, at = WAYBACK) {
  let u;
  try { u = new URL(String(url || "")); } catch (e) { return null; }
  if (u.protocol !== "http:" && u.protocol !== "https:") return null;
  if (!u.hostname || u.href.length > 8192) return null;
  u.username = ""; u.password = "";
  return at + "/web/2/" + u.href;
}

export function init() {
  if (started) return;
  started = true;
  Services.obs.addObserver(win => {
    try { onWindow(win); } catch (e) { console.error("eubrowser archive: window setup failed", e); }
  }, "browser-delayed-startup-finished");
}

function pageOf(win) { return win.gBrowser?.selectedBrowser?.currentURI?.spec || ""; }

function refresh(win) {
  const off = !address(pageOf(win));
  for (const id of IDS) {
    const b = win.PanelMultiView?.getViewNode(win.document, id) || win.document.getElementById(id);
    if (!b) continue;
    if (off) b.setAttribute("disabled", "true"); else b.removeAttribute("disabled");
    b.setAttribute("tooltiptext", off ? TIP_OFF : TIP);
  }
}

function onWindow(win) {
  if (!win.gBrowser) return;
  const doc = win.document;

  // The app menu: under "Translate page…" (under Settings if Firefox ever moves or drops that one).
  const before = win.PanelMultiView?.getViewNode(doc, "appMenu-translate-button") || win.PanelMultiView?.getViewNode(doc, "appMenu-settings-button");
  if (before && !before.parentNode.querySelector("#" + IDS[0])) {
    const b = doc.createXULElement("toolbarbutton");
    b.id = IDS[0];
    b.className = "subviewbutton";
    b.setAttribute("label", LABEL);
    before.after(b);
  }

  // The menu bar's Tools menu.
  const tools = doc.getElementById("menu_ToolsPopup");
  if (tools && !doc.getElementById(IDS[1])) {
    const m = doc.createXULElement("menuitem");
    m.id = IDS[1];
    m.setAttribute("label", LABEL);
    tools.appendChild(m);
  }
  refresh(win);

  // Greyed or not by the address of the page in front, looked at when a menu opens. Nothing else is looked at.
  win.addEventListener("popupshowing", e => {
    const id = e.target?.id || "";
    if (id === "appMenu-popup" || id === "menu_ToolsPopup") { try { refresh(win); } catch (err) { console.error("eubrowser archive:", err); } }
  }, true);

  win.addEventListener("command", e => {
    if (!IDS.includes(e.target?.id || "")) return;
    try { open(win); } catch (err) { console.error("eubrowser archive:", err); }
  });
}

/** The person pressed: the newest archived copy of the page in front, in a new tab beside it. */
export function open(win) {
  const to = address(pageOf(win), origin);
  if (!to) return false;
  const g = win.gBrowser;
  g.selectedTab = g.addTab(to, {
    triggeringPrincipal: Services.scriptSecurityManager.createNullPrincipal({}),
    relatedToCurrent: true,
    ownerTab: g.selectedTab,
  });
  return true;
}
