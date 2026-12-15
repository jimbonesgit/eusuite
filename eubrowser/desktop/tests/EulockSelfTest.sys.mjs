/* Drives the real eusafe menu inside a headless eubrowser, for
 * eulock_fill_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { openMenu, refreshStatus, bringAddresses } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 15000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(100); }
  throw new Error("timed out: " + what);
}

export function start(resultPath, url) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win, url).then(
      r => finish(resultPath, r),
      e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function run(win, url) {
  const out = {};
  const doc = win.document;
  out.on = Services.prefs.getBoolPref("eubrowser.eulock.fill", false);
  out.widget = !!doc.getElementById("eubrowser-eulock-button");
  out.key = !!doc.getElementById("eubrowser-eulock-key");
  win.focus();
  const tab = win.gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  win.gBrowser.selectedTab = tab;
  const browser = tab.linkedBrowser;
  browser.focus();
  await waitFor("page", () => browser.contentTitle.startsWith("ready"));
  // A browser eusafe has not paired with: nothing of Firefox's own is touched. (Nothing else to drive.)
  if (Services.env.get("EULOCK_SELFTEST_MODE") === "unpaired") {
    await sleep(3000);
    await refreshStatus();
    out.own = own();
    return out;
  }
  // A fresh profile may open a first-run dialog over the window, holding the
  // focus; close it as a person would, then give the page the focus.
  for (let i = 0; i < 20 && win.gDialogBox?.isOpen; i++) { win.gDialogBox.dialog?.close(); await sleep(250); }
  out.dialogClosed = !win.gDialogBox?.isOpen;
  browser.focus();
  const panel = () => doc.getElementById("eubrowser-eulock-panel");

  // The page focuses its username box: the list should come up under it.
  out.inline = await waitFor("inline", () => panel()?.state === "open", 6000).then(() => true, () => false);
  out.pageTitleAfterFocus = browser.contentTitle;
  out.widgetLater = !!doc.getElementById("eubrowser-eulock-button");
  out.keyLater = !!doc.getElementById("eubrowser-eulock-key");
  if (!out.on) return out;
  out.inlineRows = [...(panel()?.querySelectorAll(".eulock-row") || [])].map(b => b.textContent);
  panel()?.hidePopup();

  // The toolbar button / Ctrl+\ path, then picking the login.
  await openMenu(win, {});
  await waitFor("menu", () => panel()?.state === "open");
  const rows = [...panel().querySelectorAll(".eulock-row")];
  out.rows = rows.map(b => b.textContent);
  rows[0].click();
  await waitFor("filled", () => browser.contentTitle.startsWith("filled"));
  out.filledTitle = browser.contentTitle;

  // The page then changes the password and signs in → the save bar.
  const box = win.gBrowser.getNotificationBox(browser);
  const bar = await waitFor("save bar", () => box.getNotificationWithValue("eubrowser-eulock-save"), 10000);
  out.saveLabel = bar.messageText?.textContent || bar.label || String(bar.getAttribute("label") || "");
  const buttons = [...(bar.buttonContainer?.querySelectorAll("button") || []), ...bar.querySelectorAll("button"),
    ...(bar.shadowRoot?.querySelectorAll("button") || [])];
  out.saveButtons = buttons.map(b => b.label || b.textContent);
  const save = buttons.find(b => /save|update/i.test(b.label || b.textContent));
  // The bar's buttons wait out a short click-jacking delay before they work.
  await sleep(1500);
  save?.click();
  await sleep(1500);
  try { await frames(win, url.replace(/login$/, "outer"), out); } catch (e) { out.framesError = String(e) + "\n" + (e.stack || ""); }
  try { await suggested(win, url.replace(/login$/, "signup"), out); } catch (e) { out.suggestError = String(e) + "\n" + (e.stack || ""); }
  if (Services.env.get("EULOCK_SELFTEST_FORMS")) {
    try { await forms(win, JSON.parse(Services.env.get("EULOCK_SELFTEST_FORMS")), out); } catch (e) { out.formsError = String(e) + "\n" + (e.stack || ""); }
  }
  try { await standing(out); } catch (e) { out.standError = String(e) + "\n" + (e.stack || ""); }
  return out;
}

/** Firefox's own login settings as they stand: value, and whether it is a value set in the profile (not the default). */
function own() {
  const p = Services.prefs;
  const one = (name, get) => ({ value: get(name), set: p.prefHasUserValue(name) });
  return {
    remember: one("signon.rememberSignons", n => p.getBoolPref(n)), autofill: one("signon.autofillForms", n => p.getBoolPref(n)),
    generation: one("signon.generation.enabled", n => p.getBoolPref(n)), relay: one("signon.firefoxRelay.feature", n => p.getStringPref(n, "")),
    addresses: one("extensions.formautofill.addresses.enabled", n => p.getBoolPref(n)), cards: one("extensions.formautofill.creditCards.enabled", n => p.getBoolPref(n)),
    stood: p.prefHasUserValue("eubrowser.eulock.stoodDown"),
  };
}

/**
 * Firefox's own password manager stands down while eusafe's filling is in use, and comes back as it was.
 * (The test's profile starts with Firefox's own password suggestion already switched off by the person.)
 */
async function standing(out) {
  const p = Services.prefs;
  const token = p.getStringPref("eubrowser.eulock.token", "");
  out.ownInUse = own();
  // "No cards or identities from eusafe": Firefox's own address and card filling comes back, its password manager stays down
  p.setBoolPref("eubrowser.eulock.forms", false);
  out.ownNoForms = own();
  p.clearUserPref("eubrowser.eulock.forms");
  out.ownFormsAgain = own();
  // the person switches Firefox's own card filling back on themselves while eusafe is in use: theirs from then on
  p.setBoolPref("extensions.formautofill.creditCards.enabled", true);
  // the person switches one back on themselves while eusafe is in use: it is theirs, and is not set again
  p.setBoolPref("signon.autofillForms", true);
  await refreshStatus();
  out.ownTheirs = own();
  // no longer paired (eusafe forgot this browser): everything is as it was, but for what the person changed
  p.setStringPref("eubrowser.eulock.token", "not-the-token");
  await waitFor("back after unpairing", () => !p.prefHasUserValue("eubrowser.eulock.stoodDown"));
  out.ownUnpaired = own();
  // paired again: stands down again
  p.setStringPref("eubrowser.eulock.token", token);
  await waitFor("down again", () => p.prefHasUserValue("eubrowser.eulock.stoodDown"));
  out.ownAgain = own();
  // "Keep eubrowser's own password saving too"
  p.setBoolPref("eubrowser.eulock.keepOwn", true);
  out.ownKept = own();
  p.clearUserPref("eubrowser.eulock.keepOwn");
  out.ownAgain2 = own();
  // the filling switched off
  p.setBoolPref("eubrowser.eulock.fill", false);
  await waitFor("back after switching off", () => !p.prefHasUserValue("eubrowser.eulock.stoodDown"));
  out.ownOff = own();
}

/**
 * THE FRAME THAT GETS A LOGIN (docs/EUSAFE.md §14.12, finding 4). A page with no login box gets its list, made
 * for the page's own address. Then the page puts a login form into a frame: one of another site must get nothing
 * and the list must say so; one of the page's own site is filled as before.
 */
async function frames(win, url, out) {
  const doc = win.document;
  const panel = () => doc.getElementById("eubrowser-eulock-panel");
  const sys = Services.scriptSecurityManager.getSystemPrincipal();
  for (const [key, hash] of [["frameOther", "#other"], ["frameSame", "#same"]]) {
    panel()?.hidePopup();
    const tab = win.gBrowser.addTab(url, { triggeringPrincipal: sys });
    win.gBrowser.selectedTab = tab;
    const browser = tab.linkedBrowser;
    await waitFor("outer page", () => browser.contentTitle === "ready");
    await openMenu(win, {});
    await waitFor("menu for the page", () => panel()?.state === "open" && panel().querySelector(".eulock-row"));
    const rows = [...panel().querySelectorAll(".eulock-row")];
    const o = (out[key] = { rows: rows.map(b => b.textContent) });
    // the page changes under the open list: a login form comes into a frame
    browser.fixupAndLoadURIString(url + hash, { triggeringPrincipal: sys });
    o.framed = await waitFor("the frame", () => browser.contentTitle === "framed" && browser.browsingContext.children.length === 1, 8000).then(() => true, () => false);
    await sleep(500);
    rows[0].click();
    await waitFor("the fill or its refusal", () => browser.contentTitle.startsWith("framefilled") || /Nothing was filled/.test(panel()?.textContent || ""), 5000).catch(() => {});
    await sleep(500);
    o.title = browser.contentTitle;
    o.said = panel()?.querySelector(".eulock-note")?.textContent || "";
    win.gBrowser.removeTab(tab);
  }
}

function barText(bar) { return bar.messageText?.textContent || bar.label || String(bar.getAttribute("label") || ""); }
function barButtons(bar) {
  return [...new Set([...(bar.buttonContainer?.querySelectorAll("button") || []), ...bar.querySelectorAll("button"),
    ...(bar.shadowRoot?.querySelectorAll("button") || [])])];
}

/** A sign-up page: the suggestion under its new-password box, held when filled, adjusted, held again. */
async function suggested(win, url, out) {
  const doc = win.document;
  const panel = () => doc.getElementById("eubrowser-eulock-panel");
  const q = sel => panel()?.querySelector(sel);
  const pw = () => q(".eulock-pw")?.textContent || "";
  panel()?.hidePopup();
  const tab = win.gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  win.gBrowser.selectedTab = tab;
  const browser = tab.linkedBrowser;
  browser.focus();
  await waitFor("sign-up page", () => browser.contentTitle.startsWith("ready"));
  browser.focus();
  const box = win.gBrowser.getNotificationBox(browser);

  // The page focuses its new-password box: the suggestion comes up under it.
  out.suggestInline = await waitFor("suggestion", () => panel()?.state === "open" && q(".eulock-made [data-act='fill']"), 8000).then(() => true, () => false);
  if (!out.suggestInline) return;
  out.suggested = pw();
  out.controls = { fill: !!q("[data-act='fill']"), copy: !!q("[data-act='copy']"), another: !!q("[data-act='another']"), range: !!q(".eulock-range"),
    shorter: !!q("[data-act='shorter']"), longer: !!q("[data-act='longer']"), symbols: !!q("[data-set='symbols']"), more: !!q("[data-act='more']") };
  q("[data-act='more']")?.click();
  await sleep(200);
  out.moreSets = [...(panel()?.querySelectorAll("[data-set]") || [])].map(b => b.getAttribute("data-set")).filter(k => k !== "symbols");

  // Fill: held in eusafe, then in the box and its "again" box; the offer to save right then.
  q("[data-act='fill']").click();
  await waitFor("first fill", () => browser.contentTitle.startsWith("made1:"));
  out.made1 = browser.contentTitle;
  const bar1 = await waitFor("offer to save", () => box.getNotificationWithValue("eubrowser-eulock-made"), 10000);
  out.keepLabel1 = barText(bar1);

  // The page gives the box the focus again: the list shows what is held, not a new suggestion.
  out.heldInline = await waitFor("held shown", () => panel()?.state === "open" && q("[data-act='again']"), 10000).then(() => true, () => false);
  if (!out.heldInline) return;
  out.heldHidden = pw();
  q("[data-act='show']").click();
  out.heldShown = await waitFor("held revealed", () => q("[data-act='show']")?.textContent === "Hide" && pw());

  // Make another; two steps shorter and no symbols, each regenerating; Fill.
  q("[data-act='another']").click();
  await waitFor("another", () => q("[data-act='fill']"));
  out.another = pw();
  for (const want of [15, 14]) {
    q("[data-act='shorter']").click();
    await waitFor("shorter " + want, () => pw().length === want && q(".eulock-len-label")?.textContent.startsWith(String(want)));
  }
  const before = pw();
  q("[data-set='symbols']").click();
  await waitFor("no symbols", () => pw() !== before && q("[data-set='symbols']") && !q("[data-set='symbols']").checked);
  out.adjusted = pw();
  out.adjustedLabel = q(".eulock-len-label")?.textContent;
  q("[data-act='fill']").click();
  await waitFor("second fill", () => browser.contentTitle.startsWith("made2:"));
  out.made2 = browser.contentTitle;
  const bar2 = await waitFor("offer to save again", () => {
    const b = box.getNotificationWithValue("eubrowser-eulock-made");
    return b && b !== bar1 ? b : null;
  }, 10000);
  out.keepLabel2 = barText(bar2);
  const buttons = barButtons(bar2);
  out.keepButtons2 = buttons.map(b => b.label || b.textContent);
  await sleep(1500);
  buttons.find(b => /save as a login/i.test(b.label || b.textContent))?.click();
  await sleep(1500);
}

// ── Identities and cards (docs/EUSAFE.md §14.7) ─────────────────────────────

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

async function forms(win, urls, out) {
  const doc = win.document;
  const panel = () => doc.getElementById("eubrowser-eulock-panel");
  const q = sel => panel()?.querySelector(sel);
  const all = sel => [...(panel()?.querySelectorAll(sel) || [])];
  const isOpen = () => panel()?.state === "open";
  const shut = async () => { panel()?.hidePopup(); await waitFor("list closed", () => panel()?.state === "closed", 3000).catch(() => {}); };

  // the test's own certificate authority, trusted in this temporary profile only
  const pem = await IOUtils.readUTF8(urls.ca);
  Cc["@mozilla.org/security/x509certdb;1"].getService(Ci.nsIX509CertDB).addCertFromBase64(pem.replace(/-----[^-]+-----/g, "").replace(/\s+/g, ""), "CT,,");

  const open = async url => {
    await shut();
    const tab = win.gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    win.gBrowser.selectedTab = tab;
    const browser = tab.linkedBrowser;
    browser.focus();
    await waitFor("page " + url, () => browser.contentTitle === "ready" && browser.browsingContext.currentWindowGlobal?.documentURI?.spec.startsWith(url));
    browser.focus();
    return browser;
  };
  const listFor = async (bc, sel, kind, ms = 8000) => {
    await shut();
    const how = await hand(bc, "click", { sel });
    const shown = await waitFor("list for " + sel, () => isOpen() && q("[data-form='" + kind + "']"), ms).then(() => true, () => false);
    return { how, shown };
  };
  const describe = () => ({
    rows: all("[data-form]").map(b => [...b.children].map(c => c.textContent)),
    into: q("[data-into]")?.textContent || "", fills: (q("[data-fills]")?.getAttribute("data-fills") || "").split(" ").filter(Boolean),
    fillsWords: q("[data-fills]")?.textContent || "", scopes: all("[data-scope]").map(b => b.textContent), undo: !!q("[data-act='undo']"),
  });
  const pick = async () => { await sleep(700); q("[data-form]").click(); await waitFor("list closed after the pick", () => !isOpen(), 8000); await sleep(300); };
  const savePrefScope = () => Services.prefs.clearUserPref("eubrowser.autofill.scope");
  savePrefScope();

  // ── an address form on https ──
  let browser = await open(urls.shop + "/address");
  let bc = browser.browsingContext;
  // the page moves the focus into the field by itself: no list
  out.scriptFocus = await hand(bc, "focus", { sel: "#first" });
  out.listOnScriptFocus = await waitFor("no list", () => isOpen(), 2500).then(() => true, () => false);
  // the person clicks into it: the list, with the identity by name and city
  out.addrClick = await listFor(bc, "#first", "identity");
  if (!out.addrClick.shown) return;
  out.addrList = describe();
  // a click before the list has stood half a second does nothing
  q("[data-form]").click();
  await sleep(250);
  out.earlyClick = { open: isOpen(), values: await hand(bc, "values") };
  await pick();
  out.addrFilled = await hand(bc, "values");
  // back in the field: Undo last fill
  out.addrAgain = await listFor(bc, "#last", "identity");
  out.addrAgainList = describe();
  await sleep(700);
  q("[data-act='undo']")?.click();
  await sleep(800);
  out.addrUndone = await hand(bc, "values");
  // "Only this field"
  await listFor(bc, "#city", "identity");
  q("[data-scope='2']").click();
  await sleep(200);
  out.onlyList = describe();
  await pick();
  out.addrOnly = await hand(bc, "values");
  savePrefScope();
  // the person types a postcode themselves, then fills everything empty: what they typed stays
  await hand(bc, "type", { sel: "#zip", text: "TYPED 1" });
  await listFor(bc, "#first", "identity");
  await pick();
  out.addrTyped = await hand(bc, "values");

  // ── the offer to save an address ──
  const typeAll = async (b, pairs) => { for (const [sel, text] of pairs) await hand(b, "type", { sel, text }); };
  const bars = b => win.gBrowser.getNotificationBox(b);
  const barOf = (b, kind, ms = 10000) => waitFor("bar " + kind, () => bars(b).getNotificationWithValue("eubrowser-eulock-form-" + kind), ms);
  const press = async (bar, re) => { await sleep(1500); barButtons(bar).find(x => re.test(x.label || x.textContent))?.click(); await sleep(1200); };
  browser = await open(urls.shop + "/address");
  bc = browser.browsingContext;
  await typeAll(bc, [["#first", "Brian"], ["#last", "Boru"], ["#street", "1 Castle Street"], ["#city", "Killaloe"], ["#zip", "V94"], ["#email", "brian@example.org"]]);
  await hand(bc, "submit", { sel: "#f" });
  try {
    const bar = await barOf(browser, "identity");
    out.saveAddress = { label: barText(bar), buttons: barButtons(bar).map(b => b.label || b.textContent) };
    await press(bar, /^save$/i);
  } catch (e) { out.saveAddress = { error: String(e) }; }
  // an address eusafe already has (the stand-in knows the identity by its email; the real one by all of it): no bar
  browser = await open(urls.shop + "/address");
  bc = browser.browsingContext;
  await typeAll(bc, [["#first", "Anna"], ["#last", "Dyke"], ["#street", "12 Long Lane"], ["#city", "Exampleton"], ["#zip", "EX1 2MP"], ["#email", "anna@example.org"]]);
  await hand(bc, "submit", { sel: "#f" });
  out.knownAddressBar = await barOf(browser, "identity", 3000).then(() => true, () => false);

  // ── a card form on https: selects for the expiry ──
  browser = await open(urls.shop + "/card");
  bc = browser.browsingContext;
  out.cardClick = await listFor(bc, "#ccnum", "card");
  out.cardList = describe();
  await pick();
  out.cardFilled = await hand(bc, "values");
  // one box for the expiry, "MM/YYYY"
  browser = await open(urls.shop + "/cardtext");
  bc = browser.browsingContext;
  await listFor(bc, "#ccexp", "card");
  await pick();
  out.cardText = await hand(bc, "values");

  // ── the offers to save a card: new (the code's box left unticked), new with the box ticked, and an update ──
  const typeCard = async (number, year, code) => {
    browser = await open(urls.shop + "/card");
    bc = browser.browsingContext;
    await typeAll(bc, [["#ccname", "Brian Boru"], ["#ccnum", number], ["#ccmonth", "09"], ["#ccyear", year], ["#cccsc", code]]);
    await hand(bc, "submit", { sel: "#f" });
    return barOf(browser, "card");
  };
  const tickOf = bar => bar.querySelector(".eulock-bar-tick input");
  try {
    let bar = await typeCard("5555 5555 5555 4444", "2030", "246");
    out.saveCard = { label: barText(bar), buttons: barButtons(bar).map(b => b.label || b.textContent), tick: !!tickOf(bar), ticked: tickOf(bar)?.checked,
      tickWords: bar.querySelector(".eulock-bar-tick")?.textContent };
    await press(bar, /^save$/i);
    bar = await typeCard("378282246310005", "2031", "1357");
    tickOf(bar).click();
    out.saveCardTicked = { ticked: tickOf(bar).checked };
    await press(bar, /^save$/i);
    bar = await typeCard("4111 1111 1111 1111", "2034", "737");
    out.updateCard = { label: barText(bar), buttons: barButtons(bar).map(b => b.label || b.textContent) };
    await press(bar, /^update$/i);
  } catch (e) { out.saveCardError = String(e) + "\n" + (e.stack || ""); }

  // ── a shop whose card fields are in a frame from another site ──
  browser = await open(urls.shop + "/checkout");
  bc = browser.browsingContext;
  const frame = await waitFor("the frame", () => bc.children[0]?.currentWindowGlobal?.documentURI?.spec.startsWith(urls.pay) && bc.children[0]);
  await sleep(500);
  out.frameClick = await listFor(frame, "#ccnum", "card");
  out.frameList = describe();
  if (out.frameClick.shown) await pick();
  out.frameFilled = await hand(frame, "values");
  out.frameTop = await hand(bc, "values");

  // ── a card on http: no list; asked for by hand, the reason; eusafe is never asked for the card ──
  browser = await open(urls.plain + "/card");
  bc = browser.browsingContext;
  out.httpCard = await listFor(bc, "#ccnum", "card", 2500);
  await shut();
  await openMenu(win, {});
  await waitFor("the menu by hand", () => isOpen(), 5000).catch(() => {});
  out.httpByHand = panel()?.textContent || "";
  // an https frame inside an http page: the same
  browser = await open(urls.plain + "/checkout");
  bc = browser.browsingContext;
  const inHttp = await waitFor("the frame in the http page", () => bc.children[0]?.currentWindowGlobal?.documentURI?.spec.startsWith(urls.pay) && bc.children[0]);
  await sleep(500);
  out.mixedCard = await listFor(inHttp, "#ccnum", "card", 2500);
  out.mixedFilled = await hand(inHttp, "values");
  // an identity is offered on http (as a browser fills an address there)
  browser = await open(urls.plain + "/address");
  bc = browser.browsingContext;
  out.httpIdentity = await listFor(bc, "#first", "identity");
  await shut();

  // ── eubrowser's own saved addresses, brought into eusafe ──
  try {
    const { formAutofillStorage } = ChromeUtils.importESModule("resource://autofill/FormAutofillStorage.sys.mjs");
    await formAutofillStorage.initialize();
    await formAutofillStorage.addresses.add({ "given-name": "Carla", "family-name": "Own", "street-address": "5 Browser Row", "address-level2": "Tabtown", "postal-code": "TB1", country: "IE",
      tel: "+353 1 555 0199", email: "carla@example.org" });
    await formAutofillStorage.addresses.add({ "given-name": "Dee", email: "dee@example.org" });
    browser = await open(urls.plain + "/address");
    await shut();
    await openMenu(win, {});
    await waitFor("the menu by hand", () => isOpen() && q(".eulock-search"), 8000);
    out.bringRow = q("[data-act='bring']")?.textContent || "";
    await shut();
    let asked = "", said = "";
    // (the question is a window of the system's; the test answers it as the person would)
    await bringAddresses(win, urls.plain + "/address", text => { said = text; }, (title, text) => { asked = title + " | " + text; return true; });
    out.bring = { asked, said, left: (await formAutofillStorage.addresses.getAll()).length };
  } catch (e) { out.bringError = String(e) + "\n" + (e.stack || ""); }
}
