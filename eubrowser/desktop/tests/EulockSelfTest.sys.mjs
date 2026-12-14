/* Drives the real eusafe menu inside a headless eubrowser, for
 * eulock_fill_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { openMenu, refreshStatus } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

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
  try { await suggested(win, url.replace(/login$/, "signup"), out); } catch (e) { out.suggestError = String(e) + "\n" + (e.stack || ""); }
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
