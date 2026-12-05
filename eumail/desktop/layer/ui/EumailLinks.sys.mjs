/* LINKS IN A MAIL (Jim, 2026-12-02: "clicking links in eumail also doesnt open in new tab, even when eumail is in the
   browser itself anyway"; docs/SHARED_TABS.md §23).

   Thunderbird opens a link in a mail by handing it to the system (nsIExternalProtocolService → the person's default
   browser, through GIO), whatever eumail is in. Now:
   - eumail lent as eubrowser's tab: the link becomes a tab of THAT eubrowser window, right after eumail's tab, chosen
     (a plain click) or left in the background (middle click, Ctrl+click), as a browser opens a page's link. It goes to
     the holder over the tab line (`open {url, bg}`: eubrowser's own line, or the family's tab words when eubrowser took
     eumail as a family guest), never through xdg-open. A holder that is not a browser (the Java apps), or one that does
     not answer within 1.5 s (an older eubrowser): the default browser, as below.
   - eumail in its own window: the person's default browser, as Thunderbird does (never a family app forced:
     docs/INTEGRATION.md). eubrowser, when it is that default and running, takes it as Firefox takes a link from another
     program: a tab of its most recent window, chosen, the window forward (seen 2026-12-02, §23).
   Thunderbird's phishing question ("This link is going to …") is asked first, exactly as Thunderbird asks it, and what
   the person answers there (go to the shown address, the real one, or nowhere) is what opens.

   How: Thunderbird's link actor (LinkClickHandlerParent, every mail page and the conversation view's) is wrapped at run
   time, only for its "openLinkExternally" word; the answer of PhishingDetector decides as in their code. Our own small actor
   (EumailLinksChild.sys.mjs) says how the link was clicked (Ctrl) and takes the middle click Thunderbird ignores. The
   message menu's "Open Link in Browser" (mailContext.js, each mail page's own `openLinkExternally`) goes the same way.
   A Thunderbird release whose actor no longer reads as expected is left as it is (logged): links then open as
   Thunderbird opens them. Pref `eumail.links.inHolder` false: always the default browser, lent or not. */

import * as Tabs from "resource://eumail-ui/EumailTabs.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  PhishingDetector: "resource:///modules/PhishingDetector.sys.mjs",
  PlacesUtils: "resource://gre/modules/PlacesUtils.sys.mjs",
  openLinkExternally: "resource:///modules/LinkHelper.sys.mjs",
});

const PREF = "eumail.links.inHolder";
let started = false;
/** How the last left click on a link was made (EumailLinksChild says it just before Thunderbird's own word). */
let how = null;   // { href, bg, at }

function report(what, e) { console.error("eumail links: " + what, e); }
function web(url) { try { return ["http", "https"].includes(Services.io.newURI(url).scheme); } catch (e) { return false; } }

/** Thunderbird's phishing question, as its actor asks it: null = the person said no; else the address to open. */
function checked(win, group, href, linkText) {
  if (group !== "mail-message") return href;
  const r = lazy.PhishingDetector.warnOnSuspiciousLinkClick(win, href, linkText);
  if (r === 1) return null;
  if (r === 0) return linkText;
  return href;
}

/** As Thunderbird's openLinkExternally keeps it: the link in its history (visited links look visited). */
function remember(url) { try { lazy.PlacesUtils.history.insert({ url, visits: [{ date: new Date() }] }).catch(() => {}); } catch (e) {} }

/**
 * Open [url] as the person clicked it: lent to eubrowser, a tab there ([bg]: not chosen); else Thunderbird's own
 * openLinkExternally (the system's default browser).
 */
export async function open(url, bg = false, options = undefined) {
  if (web(url) && Services.prefs.getBoolPref(PREF, true) && Tabs.lentTo() === "eubrowser") {
    let took = false;
    try { took = await Tabs.openInHolder(Services.io.newURI(url).spec, bg); } catch (e) { report("holder", e); }
    if (took) { if (options?.addToHistory !== false) remember(url); return; }
  }
  lazy.openLinkExternally(url, options);
}

function takeHow(href) {
  const h = how; how = null;
  return !!(h && h.href === href && Date.now() - h.at < 3000 && h.bg);
}

/** Our actor's parent: how a link was clicked; a middle click to open in the background. */
export class EumailLinksParent extends JSWindowActorParent {
  receiveMessage({ name, data }) {
    if (name === "how") { how = { href: String(data?.href || ""), bg: !!data?.bg, at: Date.now() }; return; }
    if (name !== "middle") return;
    const browser = this.browsingContext?.top.embedderElement;
    if (!browser) return;
    const href = String(data?.href || "");
    if (!web(href)) return;
    const url = checked(this.browsingContext.associatedWindow, browser.getAttribute("messagemanagergroup"), href, String(data?.linkText || ""));
    if (url) open(url, true).catch(e => report("middle", e));
  }
}

/** Thunderbird's link actor, wrapped for its one word "openLinkExternally". */
function wrapActor() {
  let P = null;
  try { P = ChromeUtils.importESModule("resource:///actors/LinkClickHandlerParent.sys.mjs").LinkClickHandlerParent?.prototype; } catch (e) { report("actor", e); }
  const orig = P?.receiveMessage;
  if (typeof orig !== "function" || orig.__eu) return;
  // their code as read on Thunderbird 161: the phishing question, then openLinkExternally(href or linkText)
  const src = String(orig);
  if (!src.includes("warnOnSuspiciousLinkClick") || !src.includes("openLinkExternally(data.linkText)") || !src.includes("openLinkExternally(data.href)")) {
    report("actor", new Error("Thunderbird's link actor moved: links open as Thunderbird opens them"));
    return;
  }
  P.receiveMessage = Object.assign(function (msg) {
    if (msg?.name !== "openLinkExternally") return orig.call(this, msg);
    const browser = this.browsingContext?.top.embedderElement;
    if (!browser) return undefined;
    const href = String(msg.data?.href || ""), linkText = msg.data?.linkText;
    const url = checked(this.browsingContext.associatedWindow, browser.getAttribute("messagemanagergroup"), href, linkText);
    if (url === null) return undefined;
    open(url, takeHow(href)).catch(e => report("open", e));
    return undefined;
  }, { __eu: true });
}

/** A mail page (about:message, about:3pane): its menu's "Open Link in Browser" goes the same way. */
export function attach(win) {
  const o = win.openLinkExternally;
  if (typeof o !== "function" || o.__eu) return;
  win.openLinkExternally = Object.assign(function (url, options) {
    open(String(url?.spec ?? url), false, options).catch(e => { report("menu", e); o(url, options); });
  }, { __eu: true });
}

/** Called once from EumailUi.init. */
export function init() {
  if (started) return;
  started = true;
  try { wrapActor(); } catch (e) { report("wrap", e); }
  try {
    ChromeUtils.registerWindowActor("EumailLinks", {
      parent: { esModuleURI: "resource://eumail-ui/EumailLinks.sys.mjs" },
      child: { esModuleURI: "resource://eumail-ui/EumailLinksChild.sys.mjs", events: { click: { capture: true }, auxclick: { capture: true } } },
      messageManagerGroups: ["mail-message"],
      allFrames: true,
    });
  } catch (e) { report("actor", e); }
}
