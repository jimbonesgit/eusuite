/* Drives the real eusafe menu inside a headless eubrowser, for
 * eulock_fill_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { openMenu, refreshStatus, bringAddresses, standDown, clearCopied, Agent, listener, connectedWords } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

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
  if (["offer", "bar", "after"].includes(Services.env.get("EULOCK_SELFTEST_MODE"))) return offered(win, browser, url, out);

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
  // A click in the list's first half second picks nothing, a login row too (docs/EUSAFE.md §14.13)
  rows[0].click();
  await sleep(300);
  out.earlyLogin = { title: browser.contentTitle, open: panel()?.state === "open" };
  await sleep(500);
  rows[0].click();
  await waitFor("filled", () => browser.contentTitle.startsWith("filled"));
  out.filledTitle = browser.contentTitle;

  // The page then changes the password and signs in → the save bar.
  const box = win.gBrowser.getNotificationBox(browser);
  const bar = await waitFor("save bar", () => box.getNotificationWithValue("eubrowser-eulock-save"), 10000);
  out.saveLabel = bar.messageText?.textContent || bar.label || String(bar.getAttribute("label") || "");
  const buttons = barButtons(bar);
  out.saveButtons = buttons.map(b => b.label || b.textContent);
  const save = buttons.find(b => /save|update/i.test(b.label || b.textContent));
  save?.click();      // at once: nothing happens yet, and the bar stays
  await sleep(200);
  out.earlyBar = !!box.getNotificationWithValue("eubrowser-eulock-save");
  // The bar's buttons wait out a short click-jacking delay before they work.
  await sleep(1500);
  save?.click();
  await sleep(1500);
  try { await ownFill(win, url, out); } catch (e) { out.ownFillError = String(e) + "\n" + (e.stack || ""); }
  try { await frames(win, url.replace(/login$/, "outer"), out); } catch (e) { out.framesError = String(e) + "\n" + (e.stack || ""); }
  try { await suggested(win, url.replace(/login$/, "signup"), out); } catch (e) { out.suggestError = String(e) + "\n" + (e.stack || ""); }
  if (Services.env.get("EULOCK_SELFTEST_FORMS")) {
    try { await forms(win, JSON.parse(Services.env.get("EULOCK_SELFTEST_FORMS")), out); } catch (e) { out.formsError = String(e) + "\n" + (e.stack || ""); }
  }
  try { await standing(out); } catch (e) { out.standError = String(e) + "\n" + (e.stack || ""); }
  try { await stranger(out); } catch (e) { out.strangerError = String(e) + "\n" + (e.stack || ""); }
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
/**
 * WHO LISTENS (2026-12-25, docs/EUSAFE.md §14.49): the program at eusafe's place is looked at before anything is
 * sent. With the stand-in named as eusafe (this run), it is asked; named as another program, nothing reaches it.
 */
async function stranger(out) {
  const who = listener(Agent.socketPath());
  const was = Agent.trusted;
  out.stranger = { who: who && who.exe, named: who && who.named && (Agent.trusted() || []).includes(who.exe), asked: (await Agent.ask({ op: "status", mark: "eusafe listens" })).ok };
  Agent.trusted = () => ["/opt/eusafe/bin/eusafe"];
  try { out.stranger.other = await Agent.ask({ op: "status", mark: "a stranger listens" }); } finally { Agent.trusted = was; }
  // A LISTENER UNDER THE RIGHT NAME (eusafe's seventh read): a Python bound over another program's file in mounts of its
  // own. The kernel's link says that program's name; it is not asked, by either of the two looks.
  const arranged = Services.env.get("EULOCK_SELFTEST_ARRANGED");
  if (arranged) {
    const [name, at] = arranged.split("|");
    const place = Agent.socketPath;
    Agent.trusted = () => [name]; Agent.socketPath = () => at;
    try { out.stranger.arranged = Object.assign({ name }, listener(at), { answer: await Agent.ask({ op: "status", mark: "arranged" }) }); }
    finally { Agent.trusted = was; Agent.socketPath = place; }
  }
}

async function standing(out) {
  const p = Services.prefs;
  const token = p.getStringPref("eubrowser.eulock.token", "");
  out.ownInUse = own();
  // eusafe gone: Firefox's own comes back by itself, and stands down again the day eusafe answers
  const ago = days => p.setStringPref("eubrowser.eulock.lastSeen", String(Math.floor(Date.now() / 1000) - days * 86400));
  const was = Agent.installed;
  Agent.installed = () => true;
  ago(8); standDown(); out.goneWeekThere = own();
  Agent.installed = () => false;
  standDown(); out.goneWeek = own();
  Agent.installed = () => true;
  standDown(); out.goneBack = own();
  ago(31); standDown(); out.goneMonth = own();
  Agent.installed = was;
  await refreshStatus();
  out.goneAnswered = own();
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
    await sleep(700);
    rows[0].click();
    await waitFor("the fill or its refusal", () => browser.contentTitle.startsWith("framefilled") || /Nothing was filled/.test(panel()?.textContent || ""), 5000).catch(() => {});
    await sleep(500);
    o.title = browser.contentTitle;
    o.said = panel()?.querySelector(".eulock-note")?.textContent || "";
    win.gBrowser.removeTab(tab);
  }
}

/** A login eusafe gave, sent as it was given: never offered for saving (2026-12-26). And eusafe is started once however often it is asked for. */
async function ownFill(win, url, out) {
  const doc = win.document, panel = () => doc.getElementById("eubrowser-eulock-panel");
  out.ownFill = {};
  for (const key of ["step2", "shout"]) {
    panel()?.hidePopup();
    const tab = win.gBrowser.addTab(url.replace(/login$/, key), { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    win.gBrowser.selectedTab = tab;
    const browser = tab.linkedBrowser;
    await waitFor(key, () => browser.contentTitle === "ready");
    await openMenu(win, {});
    await waitFor("the list", () => panel()?.state === "open" && [...panel().querySelectorAll(".eulock-row")].some(b => /Test site/.test(b.textContent)));
    await sleep(700);
    [...panel().querySelectorAll(".eulock-row")].find(b => /Test site/.test(b.textContent)).click();
    const title = await waitFor("filled", () => browser.contentTitle.startsWith("filled") && browser.contentTitle);
    await waitFor("sent", () => browser.contentTitle === "done");
    await sleep(2500);
    out.ownFill[key] = { title, bar: !!win.gBrowser.getNotificationBox(browser).getNotificationWithValue("eubrowser-eulock-save") };
    win.gBrowser.removeTab(tab);
  }
  const { mismatch } = ChromeUtils.importESModule("resource://eubrowser-eulock/EulockFill.sys.mjs");
  out.ownFill.apart = [{ ok: true, door: 1, needs: 0 }, { ok: true }, { ok: true, door: 9, needs: 2 }, { ok: false }].map(mismatch);
  const places = Agent.places, before = Agent.launchedAt, socketPath = Agent.socketPath;
  Agent.places = () => ["/bin/true"];
  Agent.socketPath = () => "/nowhere/agent.sock";   // (started and not answering yet: the button's own look finds nobody, and one on its way has come back)
  await sleep(400);
  try { Agent.launchedAt = 0; Agent.launch(); const at = Agent.launchedAt; await sleep(50); Agent.launch(); out.ownFill.startedOnce = at > 0 && Agent.launchedAt === at; }
  finally { Agent.places = places; Agent.socketPath = socketPath; Agent.launchedAt = before; }
}

/** What the clipboard holds as text; "" when nothing. */
function navigatorClip() {
  try {
    const c = Services.clipboard, t = Cc["@mozilla.org/widget/transferable;1"].createInstance(Ci.nsITransferable);
    t.init(null);
    t.addDataFlavor("text/plain");
    c.getData(t, c.kGlobalClipboard);
    const d = {};
    t.getTransferData("text/plain", d);
    return d.value.QueryInterface(Ci.nsISupportsString).data;
  } catch (e) { return ""; }
}

function barText(bar) { return bar.messageText?.textContent || bar.label || String(bar.getAttribute("label") || ""); }
/** A bar's buttons: Firefox's own <moz-button> since 162, a <button> before. */
function barButtons(bar) {
  const all = root => [...(root?.querySelectorAll("button, moz-button") || [])];
  return [...new Set([...all(bar.buttonContainer), ...all(bar)])];
}

/** The button as the window draws it: how many of its pixels stand out from its corner; with EULOCK_SHOTS=<folder> a picture of the toolbar too. */
async function drawn(win, node, name) {
  await sleep(300);
  const r = node.getBoundingClientRect(), dir = Services.env.get("EULOCK_SHOTS");
  const draw = async (rect, scale) => { const bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(rect, scale, "black"), c = new win.OffscreenCanvas(bmp.width, bmp.height), g = c.getContext("2d"); g.drawImage(bmp, 0, 0); return [c, g]; };
  if (dir) { const [c] = await draw(new win.DOMRect(Math.max(0, r.x - 200), 0, 400, r.bottom + 10), 3); await IOUtils.write(PathUtils.join(dir, name + ".png"), new Uint8Array(await (await c.convertToBlob({ type: "image/png" })).arrayBuffer())); }
  const [c, g] = await draw(new win.DOMRect(r.x, r.y, r.width, r.height), 1), d = g.getImageData(0, 0, c.width, c.height).data;
  const at = 4 * (Math.floor(c.width / 2) + 3 * c.width);
  let n = 0; for (let i = 0; i < d.length; i += 4) if (Math.abs(d[i] - d[at]) + Math.abs(d[i + 1] - d[at + 1]) + Math.abs(d[i + 2] - d[at + 2]) > 120) n++;
  return n;
}

/** Nothing connected yet, eusafe on this computer: the offer, the bar, and the list that goes on by itself (docs/EUSAFE.md §14.15). */
async function offered(win, browser, url, out) {
  const doc = win.document, stub = Services.env.get("EULOCK_SELFTEST_STUB");
  const panel = () => doc.getElementById("eubrowser-eulock-panel");
  const open = () => panel()?.state === "open";
  const rows = () => [...(panel()?.querySelectorAll(".eulock-row") || [])];
  const texts = () => rows().map(b => b.textContent);
  const world = set => Agent.ask({ op: "world", set });
  const press = key => browser.dispatchEvent(new win.KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));
  const here = () => (panel().contains(doc.activeElement) ? rows().indexOf(doc.activeElement) : -1);
  Agent.places = () => [stub];            // never the eusafe of the computer this runs on
  const fresh = async () => {
    panel()?.hidePopup();
    browser.loadURI(Services.io.newURI(url + "?" + Math.random()), { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    await waitFor("loading", () => !browser.contentTitle.startsWith("ready") || browser.currentURI.spec.includes("?"));
    await waitFor("page", () => browser.contentTitle.startsWith("ready"));
    await sleep(1200);
    panel()?.hidePopup();
  };
  const click = async () => { await hand(browser.browsingContext, "click", { sel: "#pass" }); };
  if (Services.env.get("EULOCK_SELFTEST_MODE") === "bar") {
    win.dispatchEvent(new win.Event("activate"));
    const bar = await waitFor("bar", () => win.gNotificationBox.getNotificationWithValue("eubrowser-eulock-offer"), 12000);
    out.bar = barButtons(bar).map(b => b.label || b.textContent).filter(t => t && t !== "Close");
    await sleep(1500);
    barButtons(bar).find(b => /again/.test(b.label || b.textContent)).click();
    await sleep(500);
    out.never = !Services.prefs.getBoolPref("eubrowser.eulock.offer", true) && !win.gNotificationBox.getNotificationWithValue("eubrowser-eulock-offer");
    await click(); await sleep(1000);
    out.offerAfterNever = open();
    return out;
  }
  if (Services.env.get("EULOCK_SELFTEST_MODE") === "after") {
    // connected before; eusafe was updated and does not know its own old file: it switched the filling off itself
    const bar = () => win.gNotificationBox.getNotificationWithValue("eubrowser-eulock-offer");
    await world({ on: false, asks: true }); await refreshStatus();
    win.dispatchEvent(new win.Event("activate"));
    const b = await waitFor("bar", bar, 12000);
    out.barText = b.messageText?.textContent || b.label || String(b.getAttribute("label") || "");
    out.bar = barButtons(b).map(x => x.label || x.textContent).filter(t => t && t !== "Close");
    win.gNotificationBox.removeNotification(b);
    await fresh(); await click();
    await waitFor("offer", open);
    out.offerRows = texts();
    await sleep(700);
    rows()[0].click();
    await waitFor("the list, connected", () => open() && texts()[0]?.startsWith("Test site"));
    out.after = texts();
    // and switched off by the person, in eusafe: nothing comes by itself
    await world({ on: false, asks: false }); await refreshStatus();
    await sleep(4200);
    win.dispatchEvent(new win.Event("activate"));
    await fresh(); await click(); await sleep(1500);
    out.byPerson = open(); out.barByPerson = !!bar();
    out.words = { all: connectedWords({ inline: true, offerSave: true }), noList: connectedWords({ inline: false, offerSave: true }), noSave: connectedWords({ inline: true, offerSave: false }) };
    return out;
  }
  await world({ on: false });
  out.quietAtStart = !open() && !doc.getElementById("eubrowser-eulock-button") && !win.gNotificationBox.getNotificationWithValue("eubrowser-eulock-offer");
  await sleep(1000);
  out.offerByScript = open();
  await click();
  await waitFor("offer", open);
  out.offerRows = texts();
  rows()[0].click(); await sleep(200);
  out.early = !open() || texts().length !== 3;
  await sleep(600);
  rows()[0].click();
  await waitFor("the list, connected", () => open() && texts()[0]?.startsWith("Test site"));
  out.after = texts();
  out.onNow = Services.prefs.getBoolPref("eubrowser.eulock.fill", false) && !!doc.getElementById("eubrowser-eulock-button");
  await sleep(700);
  rows()[0].click();
  out.filled = await waitFor("filled", () => browser.contentTitle.startsWith("filled") && browser.contentTitle);
  await sleep(600);
  out.noSecondList = !open();
  await sleep(1500);
  // locked: the list that was open goes as eusafe's window takes the keyboard
  await world({ locked: true });
  await fresh(); await click();
  await waitFor("locked list", open);
  out.lockedRow = texts();
  await sleep(700);
  rows()[0].click(); await sleep(800);
  panel().hidePopup(); await sleep(1500);
  await world({ locked: false });
  await waitFor("the list after the unlock", () => open() && texts()[0]?.startsWith("Test site"));
  out.afterUnlock = texts();
  // the keys
  press("ArrowDown"); const a = here(); press("ArrowDown"); const b = doc.activeElement.localName;
  out.down = a === 0 && b === "input";
  press("ArrowUp"); out.up = here() === 0;
  await fresh(); await click(); await waitFor("list", open);
  press("Escape"); await sleep(300);
  out.escaped = !open();
  // not running
  await world({ down: true });
  await fresh(); await click();
  await waitFor("not running", open);
  out.downRow = texts();
  await sleep(700);
  rows()[0].click(); await sleep(1500);
  out.started = (await IOUtils.readUTF8(stub + ".started")).trim();
  await world({ down: false });
  await waitFor("the list after the start", () => open() && texts()[0]?.startsWith("Test site"));
  out.afterStart = texts();
  // THE BUTTON (Jim, 2026-12-30): its picture, and what a press brings while eusafe is locked or not running
  const button = doc.getElementById("eubrowser-eulock-button"), btn = (out.button = {});
  const says = () => panel()?.textContent || "";
  const lamp = () => button.getAttribute("eusafe") + "|" + button.getAttribute("tooltiptext");
  const comes = async () => { panel()?.hidePopup(); await sleep(200); win.dispatchEvent(new win.Event("activate")); };   // the person comes to the window
  btn.image = win.getComputedStyle(button).listStyleImage; btn.unlocked = lamp();
  btn.drawn = {}; btn.drawn.unlocked = await drawn(win, button, "unlocked");
  await world({ locked: true }); await comes();
  await waitFor("the picture, locked", () => lamp().startsWith("locked|eusafe: locked")); btn.locked = lamp(); btn.drawn.locked = await drawn(win, button, "locked");
  await fresh();
  const web = win.gBrowser.selectedTab, blank = win.gBrowser.addTab("about:blank", { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  button.click();
  await waitFor("the unlock asked for", () => open() && /unlock it/.test(says())); btn.askedOnPage = says();
  panel().hidePopup(); await world({ locked: false });
  await waitFor("the list after the button's unlock", () => open() && texts()[0]?.startsWith("Test site")); btn.after = texts();
  await waitFor("the picture, unlocked", () => lamp().startsWith("unlocked|")); 
  await world({ locked: true }); win.gBrowser.selectedTab = blank; await comes();
  button.click();
  await waitFor("asked for with no page in front", () => open() && /unlock it/.test(says())); btn.askedOnBlank = says();
  panel().hidePopup(); await world({ locked: false });
  await waitFor("unlocked, on the blank page", () => lamp().startsWith("unlocked|")); await sleep(500); btn.blankAfter = open();
  await world({ down: true }); await IOUtils.remove(stub + ".started"); Agent.launchedAt = 0; await comes();
  button.click();
  await waitFor("started by the press", () => IOUtils.exists(stub + ".started")); await sleep(300); btn.started = (await IOUtils.readUTF8(stub + ".started")).trim(); btn.opening = says(); btn.down = lamp();
  await world({ down: false });
  win.gBrowser.selectedTab = web;
  return out;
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
  await sleep(700);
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
  await sleep(700);
  // copied, and cleared again while it is still what the clipboard holds; what was copied since is left alone
  const clip = () => navigatorClip();
  q("[data-act='copy']").click();
  await waitFor("copied", () => /Copied/.test(panel()?.textContent || ""));
  out.clip = { held: clip() };
  clearCopied();
  out.clip.cleared = clip();
  q("[data-act='copy']").click();
  await waitFor("copied again", () => clip() === out.clip.held);
  Cc["@mozilla.org/widget/clipboardhelper;1"].getService(Ci.nsIClipboardHelper).copyString("copied by the person since");
  clearCopied();
  out.clip.other = clip();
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
    fillsWords: q("[data-fills]")?.textContent || "", asks: (q("[data-asks]")?.getAttribute("data-asks") || "").split(" ").filter(Boolean), asksWords: q("[data-asks]")?.textContent || "",
    also: q("[data-act='also']")?.textContent || "", only: q("[data-act='only']")?.textContent || "", undo: !!q("[data-act='undo']"),
  });
  const pick = async () => { await sleep(700); q("[data-form]").click(); await waitFor("list closed after the pick", () => !isOpen(), 8000); await sleep(300); };
  /** "Also fill: ..." ticked in the open list. */
  const tickAlso = async () => { await sleep(700); q("[data-act='also']").click(); await sleep(150); };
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
  // one pick: the group the person is in, the name, and nothing the list only named as asked for
  await pick();
  out.addrGroup = await hand(bc, "values");
  // "Also fill: ..." ticked: the rest too
  await listFor(bc, "#first", "identity");
  await tickAlso();
  out.alsoList = describe();
  await pick();
  out.addrFilled = await hand(bc, "values");
  // back in the field: Undo last fill takes back what that fill put there
  out.addrAgain = await listFor(bc, "#last", "identity");
  out.addrAgainList = describe();
  await sleep(700);
  q("[data-act='undo']")?.click();
  await sleep(800);
  out.addrUndone = await hand(bc, "values");
  // "Only this field"
  await listFor(bc, "#city", "identity");
  await sleep(700);
  q("[data-act='only']").click();
  await sleep(200);
  out.onlyList = describe();
  await pick();
  out.addrOnly = await hand(bc, "values");
  savePrefScope();
  // the person types a postcode themselves, then fills everything empty: what they typed stays
  await hand(bc, "type", { sel: "#zip", text: "TYPED 1" });
  await listFor(bc, "#first", "identity");
  await tickAlso();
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

  if (Services.env.get("EULOCK_SELFTEST_TRAPS")) {
    const t = (out.traps = {});
    await Agent.ask({ op: "status", mark: "traps" });      // (the stand-in's list of requests: what follows is the traps')
    try { await traps(win, urls, t, { open, shut, listFor, describe, pick, tickAlso, typeAll, bars, barOf, press, isOpen, panel, q, all }); }
    catch (e) { t.error = String(e) + "\n" + (e.stack || ""); }
    await Agent.ask({ op: "status", mark: "traps over" });
  }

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

/**
 * What the fresh reader of 2026-12-15 found (docs/EUSAFE.md §14.13), each as a page that tries it. With the stand-in
 * eusafe only: it answers what a shared, a locked and a refusing one would.
 */
async function traps(win, urls, out, h) {
  const { open, shut, listFor, describe, pick, tickAlso, typeAll, bars, barOf, press, isOpen, panel, q, all } = h;
  const note = msg => { out.at = msg; };
  let browser, bc;
  const go = async path => { browser = await open(urls.shop + path); bc = browser.browsingContext; note(path); };

  // the same nine fields in ordinary shapes: all of them filled (a floating label, a scrolling box, far down the page…)
  await go("/shapes");
  out.shapesClick = await listFor(bc, "#first", "identity");
  if (out.shapesClick.shown) {
    if (q("[data-act='also']")) await tickAlso();
    out.shapesList = describe();
    await pick();
    out.shapes = await hand(bc, "values");
  }
  // …and in shapes nobody can see: none of them filled, named or asked for
  await go("/traps");
  out.trapsClick = await listFor(bc, "#first", "identity");
  if (out.trapsClick.shown) {
    out.trapsList = describe();
    if (q("[data-act='also']")) await tickAlso();
    await pick();
    out.traps = await hand(bc, "values");
  }

  // the list open for a name, the page moves the focus to a card box: the list goes and none comes
  await go("/mixed");
  out.mixClick = await listFor(bc, "#first", "identity");
  await hand(bc, "focus", { sel: "#ccnum" });
  await sleep(2500);
  out.mixMoved = { open: isOpen(), card: isOpen() && !!q("[data-form='card']") };
  await hand(bc, "focus", { sel: "#first" });
  await sleep(1500);
  out.mixMovedBack = { open: isOpen() };
  out.mixAgain = await listFor(bc, "#ccnum", "card");       // the person's own press: the card's list

  // a card's code in a box that hides what is typed: a card's, never a login's
  await go("/cardpw");
  out.pwClick = await listFor(bc, "#code", "card");
  out.pwList = { forms: all("[data-form]").length, logins: all(".eulock-row").filter(b => /Test site/.test(b.textContent)).length, made: !!q(".eulock-made") };
  if (out.pwClick.shown) { await pick(); out.pwFilled = await hand(bc, "values"); }
  await go("/cardpw");
  await typeAll(bc, [["#num", "6011 1111 1111 1117"], ["#exp", "09/30"], ["#code", "246"]]);
  await hand(bc, "submit", { sel: "#f" });
  await barOf(browser, "card").catch(() => {});
  await sleep(1000);
  out.pwSent = { card: !!bars(browser).getNotificationWithValue("eubrowser-eulock-form-card"), login: !!bars(browser).getNotificationWithValue("eubrowser-eulock-save") };

  // months whose values count from 0, a state and a country that are the shop's own numbers, a year in two figures
  await go("/numbers");
  await listFor(bc, "#num", "card");
  await pick();
  await listFor(bc, "#first", "identity");
  await tickAlso();
  await pick();
  out.numbers = await hand(bc, "values");
  await go("/numbers");
  await typeAll(bc, [["#first", "Nora"], ["#last", "Barnacle"], ["#street", "8 Bowling Green"], ["#city", "Galway"], ["#zip", "H91"], ["#state", "57"], ["#country", "21"],
    ["#num", "6011 0000 0000 0004"], ["#month", "8"], ["#year", "30"]]);
  await hand(bc, "submit", { sel: "#f" });
  try {
    const bar = await barOf(browser, "identity");
    out.numbersBar = barText(bar);
    await press(await barOf(browser, "card"), /^save$/i);
    await press(bar, /^save$/i);
  } catch (e) { out.numbersBar = String(e); }

  // shipping and billing: the one typed, never a mixture
  await go("/two");
  await typeAll(bc, [["#s_name", "Sean Ship"], ["#s_street", "1 Ship Street"], ["#s_city", "Shiptown"], ["#s_zip", "S1"], ["#b_zip", "B9"]]);
  await hand(bc, "submit", { sel: "#f" });
  try { await press(await barOf(browser, "identity"), /^save$/i); } catch (e) { out.twoError = String(e); }

  // the bars, by what eusafe answers
  const one = async (first, email) => {
    await go("/address");
    await typeAll(bc, [["#first", first], ["#last", "Bar"], ["#street", "9 Bar Road"], ["#zip", "BAR"], ["#email", email]]);
    await hand(bc, "submit", { sel: "#f" });
    const bar = await barOf(browser, "identity");
    return { bar, label: barText(bar), buttons: barButtons(bar).map(b => b.label || b.textContent) };
  };
  const plain = x => ({ label: x.label, buttons: x.buttons });
  try {
    let b = await one("Shay", "shared@example.org");
    out.sharedBar = plain(b);
    await press(b.bar, /^save as my own$/i);
    b = await one("Mona", "moved@example.org");
    out.movedBar = plain(b);
    b.bar && bars(browser).removeNotification(b.bar);
    b = await one("Fay", "fail@example.org");
    await press(b.bar, /^save$/i);
    out.failed = await waitFor("not saved", () => bars(browser).getNotificationWithValue("eubrowser-eulock-not-saved"), 5000).then(barText, () => "");
    b = await one("Lorcan", "locked@example.org");
    out.lockedBar = plain(b);
    await press(b.bar, /^unlock and save$/i);
    await sleep(1500);
  } catch (e) { out.barsError = String(e) + "\n" + (e.stack || ""); }

  // what eusafe filled stays out of Firefox's form history; what the person typed beside it is kept as always
  await go("/pay");
  await listFor(bc, "#exp", "card");
  await pick();
  out.pay = await hand(bc, "values");
  await hand(bc, "type", { sel: "#voucher", text: "typed by hand" });
  await hand(bc, "submit", { sel: "#f" });
  const { FormHistory } = ChromeUtils.importESModule("resource://gre/modules/FormHistory.sys.mjs");
  const kept = async () => (await FormHistory.search(["fieldname", "value"], {})).map(x => x.fieldname + "=" + x.value);
  await waitFor("form history", async () => (await kept()).some(x => x.startsWith("voucher=")), 6000).catch(() => {});
  out.history = await kept();

  // a frame that is sandboxed shows this site's address and is not of this site: nothing
  await go("/boxed");
  const frame = await waitFor("the sandboxed frame", () => bc.children[0]?.currentWindowGlobal?.documentURI?.spec.endsWith("/card") && bc.children[0]);
  await sleep(500);
  out.boxed = await listFor(frame, "#ccnum", "card", 2500);
  await shut();
}
