/* TEST ONLY (eulock_passkey_test.py): drives eusafe's passkeys inside a headless
 * eubrowser, on local https pages. Never part of an install: the test lays it
 * onto a COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { Agent, refreshStatus } from "resource://eubrowser-eulock/EulockFill.sys.mjs";
import { onAsk, mayUse } from "resource://eubrowser-eulock/EulockPasskey.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 15000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

const out = { steps: [] };

export function start(config) {
  const c = JSON.parse(config);
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win, c).then(() => finish(c.result), e => { out.error = String(e) + "\n" + (e.stack || ""); finish(c.result); });
  }, "browser-delayed-startup-finished");
}

async function finish(path) {
  await IOUtils.writeJSON(path, out);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

let handReady = false;
function hand(bc, name, data) {
  if (!handReady) {
    handReady = true;
    ChromeUtils.registerWindowActor("EulockTestHand", {
      child: { esModuleURI: "resource://eubrowser-eulock/EulockTestHandChild.sys.mjs" },
      matches: ["http://*/*", "https://*/*"], allFrames: true, safeForUntrustedWebProcess: true,
    });
  }
  return bc.currentWindowGlobal.getActor("EulockTestHand").sendQuery(name, data);
}

async function run(win, c) {
  const doc = win.document;
  const real = c.mode === "real";
  const panel = () => doc.getElementById("eubrowser-eulock-panel");
  const all = sel => [...(panel()?.querySelectorAll(sel) || [])];
  const isOpen = () => panel()?.state === "open";
  const shut = async () => { panel()?.hidePopup(); await waitFor("list closed", () => !panel() || panel().state === "closed", 3000).catch(() => {}); };
  const rows = () => all(".eulock-row").map(b => [...b.children].map(x => x.textContent).filter(Boolean).join(" / "));
  const words = () => all(".eulock-title, .eulock-note").map(x => x.textContent);
  const row = text => all(".eulock-row").find(b => b.textContent.includes(text));
  const mark = name => (real ? null : Agent.ask({ op: "test-mark", name }));
  const control = what => Agent.ask(Object.assign({ op: "test-control" }, what));
  const step = (name, value) => { out[name] = value; out.steps.push(name); };

  // the test's own certificate authority, trusted in this temporary profile only
  const pem = await IOUtils.readUTF8(c.ca);
  Cc["@mozilla.org/security/x509certdb;1"].getService(Ci.nsIX509CertDB).addCertFromBase64(pem.replace(/-----[^-]+-----/g, "").replace(/\s+/g, ""), "CT,,");
  win.focus();
  for (let i = 0; i < 20 && win.gDialogBox?.isOpen; i++) { win.gDialogBox.dialog?.close(); await sleep(250); }
  await refreshStatus();
  await waitFor("eusafe allowed this browser", () => Services.prefs.getBoolPref("eubrowser.eulock.paired", false), 8000).catch(() => {});
  out.paired = Services.prefs.getBoolPref("eubrowser.eulock.paired", false);

  const open = async (url, select = true) => {
    await shut();
    const tab = win.gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    if (select) win.gBrowser.selectedTab = tab;
    const browser = tab.linkedBrowser;
    await waitFor("page " + url, () => browser.contentTitle.startsWith("ready"), 20000);
    if (select) browser.focus();
    return browser;
  };
  /** A real pointer press on the page's button [id] (in [bc]); the page then calls navigator.credentials itself. */
  const press = async (browser, id, bc = browser.browsingContext) => { await mark(id); return hand(bc, "click", { sel: "#" + id }); };
  const done = (browser, id, ms = 25000) => waitFor("the page's answer for " + id, () => browser.contentTitle.startsWith("done:" + id + ":") && browser.contentTitle, ms);
  const listed = (ms = 8000) => waitFor("the list", () => isOpen() && all(".eulock-row").length, ms).then(() => true, () => false);
  const armed = () => sleep(650);

  // ── 1. A passkey is made, then signs in ───────────────────────────────────
  const shop = await open(c.shop + "/");
  step("ready", shop.contentTitle);
  step("press", await press(shop, "register"));
  step("createList", await listed());
  out.createWords = words(); out.createRows = rows();
  // a click that comes at once (a click meant for the page) does nothing
  row("Keep it in eusafe")?.click();
  await sleep(250);
  out.earlyClickIgnored = isOpen() && !shop.contentTitle.startsWith("done:");
  await armed();
  row("Keep it in eusafe").click();
  step("registered", await done(shop, "register"));

  await press(shop, "signin");
  step("getList", await listed());
  out.getWords = words(); out.getRows = rows();
  await armed();
  row("anna").click();
  step("signedIn", await done(shop, "signin"));

  // the same passkey on a host under the site's id
  const login = await open(c.login + "/");
  await press(login, "signin");
  out.subdomainList = await listed();
  await armed();
  row("anna")?.click();
  step("signedInBelow", await done(login, "signin"));

  // the site asks that the person is checked
  win.gBrowser.selectedTab = win.gBrowser.getTabForBrowser(shop); shop.focus();
  await press(shop, "signin-required");
  await listed(); await armed();
  row("anna")?.click();
  step("signedInRequired", await done(shop, "signin-required", 60000));
  if (real) return;

  // ── 2. The person's other choices ─────────────────────────────────────────
  // "a security key or another device": the engine's own, eusafe not asked. With no key plugged in the engine waits; the page then gives up.
  await press(shop, "signin-abortable");
  await listed(); await armed();
  row("security key").click();
  await sleep(1500);
  out.engineNotifications = [...doc.querySelectorAll("#notification-popup popupnotification")].map(n => n.id);
  step("engineTook", await done(shop, "signin-abortable", 30000));
  await sleep(300);
  // closing the list is "no"
  await press(shop, "signin");
  await listed(); await armed();
  await shut();
  step("closed", await done(shop, "signin"));
  // the page gives up while the list is up: the list goes
  await press(shop, "signin-abortable");
  await listed();
  step("aborted", await done(shop, "signin-abortable", 15000));
  await sleep(300);
  out.abortedListGone = !isOpen();
  // the person turns to another tab: the list goes, the answer is "no"
  await press(shop, "signin");
  await listed();
  win.gBrowser.selectedTab = win.gBrowser.getTabForBrowser(login);
  step("leftTab", await done(shop, "signin"));
  out.leftTabListGone = !isOpen();
  win.gBrowser.selectedTab = win.gBrowser.getTabForBrowser(shop); shop.focus();
  // an account that already has this passkey (the site's exclude list)
  await press(shop, "register-again");
  await listed(); await armed();
  row("Keep it in eusafe").click();
  step("excluded", await done(shop, "register-again"));
  // the person says no in eusafe's window
  await control({ decline: true });
  await press(shop, "register");
  await listed(); await armed();
  row("Keep it in eusafe").click();
  step("declined", await done(shop, "register"));
  await control({ decline: false });
  // eusafe is locked: the list says so; Unlock brings eusafe forward, and the passkeys are listed when it is open
  await control({ locked: true });
  await press(shop, "signin");
  await listed();
  out.lockedWords = words(); out.lockedRows = rows();
  await armed();
  row("Unlock eusafe").click();
  await waitFor("the passkeys after unlocking", () => isOpen() && row("anna"), 15000).catch(() => {});
  out.unlockedRows = rows();
  await armed();
  row("anna")?.click();
  step("afterUnlock", await done(shop, "signin"));

  // ── 3. What eusafe is never asked for ─────────────────────────────────────
  // (each: no list of ours; the engine answers in its own words; the stand-in eusafe sees nothing, which the test checks by its marks)
  const quiet = async (browser, id, bc) => {
    await press(browser, id, bc);
    const shown = await listed(2500);
    if (shown) await shut();
    return { shown, title: await done(browser, id, 30000).catch(e => String(e)) };
  };
  step("suffixId", await quiet(shop, "register-suffix"));              // rp.id "localhost": nobody's to use
  step("conditional", await quiet(shop, "signin-conditional"));         // an autofill request
  step("crossPlatform", await quiet(shop, "register-key"));             // a security key asked for by name
  step("noEs256", await quiet(shop, "register-rsa"));                   // only an algorithm eusafe does not make
  const other = await open(c.other + "/");
  step("otherSite", await quiet(other, "signin-shop"));                 // another site asking for the shop's id
  // the shop's page inside another site's page
  const framed = await open(c.other + "/outer");
  const inner = await waitFor("the frame", () => framed.browsingContext.children[0]?.currentWindowGlobal?.documentURI?.spec.startsWith(c.shop) && framed.browsingContext.children[0]);
  await mark("framed");
  await hand(inner, "click", { sel: "#signin" });
  out.framedList = await listed(2500);
  if (out.framedList) await shut();
  await sleep(1500);
  step("framed", true);
  // a tab that is not in front
  const back = await open(c.shop + "/");
  await mark("background");
  await hand(back.browsingContext, "click", { sel: "#signin-later" });
  win.gBrowser.selectedTab = win.gBrowser.getTabForBrowser(other);
  await sleep(4500);
  out.backgroundList = isOpen();
  step("background", true);
  win.gBrowser.selectedTab = win.gBrowser.getTabForBrowser(back); back.focus();
  // a page asking again and again with no gesture: one list at most
  await mark("eager");
  const eager = await open(c.shop + "/eager");
  const first = await listed(6000);
  await shut();
  await sleep(1500);
  out.eager = { first, again: isOpen() };
  await shut();
  // a page process that lies: what it says about itself is not what is used
  await mark("lying");
  const actor = shop.browsingContext.currentWindowGlobal.getActor("EulockPasskey");
  const lie = async said => JSON.stringify(await onAsk(actor, { id: "x", kind: said.kind, said }));
  out.lies = {
    othersId: await lie({ kind: "get", challenge: "A".repeat(43), rpId: "other.localhost", allow: [] }),
    suffix: await lie({ kind: "get", challenge: "A".repeat(43), rpId: "localhost", allow: [] }),
    notBase64: await lie({ kind: "get", challenge: "!!!", rpId: "shop.localhost" }),
    noAlg: await lie({ kind: "create", challenge: "A".repeat(43), userId: "AQ", algs: [-257] }),
    nothing: JSON.stringify(await onAsk(actor, null)),
    aKind: JSON.stringify(await onAsk(actor, { kind: "sign-everything", said: {} })),
  };
  out.rule = [["shop.localhost", "shop.localhost"], ["login.shop.localhost", "shop.localhost"], ["shop.localhost", "login.shop.localhost"], ["shop.localhost", "localhost"],
    ["a.example.co.uk", "co.uk"], ["a.example.co.uk", "example.co.uk"], ["evilexample.com", "example.com"], ["example.com.evil.net", "example.com"], ["a.github.io", "github.io"],
    ["shop.localhost", "SHOP.localhost"], ["shop.localhost", ""], ["shop.localhost", "shop.localhost."]].map(([h, r]) => mayUse(h, r));
  await mark("end-of-quiet");

  // ── 4. "No passkeys from eusafe": the page has the engine's own functions again ─────────────
  Services.prefs.setBoolPref("eubrowser.eulock.passkeys", false);
  const plain = await open(c.shop + "/");
  step("offReady", plain.contentTitle);
  await mark("off");
  await hand(plain.browsingContext, "click", { sel: "#signin-abortable" });
  out.offList = await listed(2500);
  step("off", await done(plain, "signin-abortable", 30000).catch(e => String(e)));
  Services.prefs.clearUserPref("eubrowser.eulock.passkeys");
  await mark("end");
}
