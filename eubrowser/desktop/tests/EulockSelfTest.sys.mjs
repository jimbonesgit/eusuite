/* Drives the real eusafe menu inside a headless eubrowser, for
 * eulock_fill_test.py. Never part of an install: the test lays it onto a
 * COPY of the engine and loads it from that copy's eubrowser.cfg. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { openMenu } from "resource://eubrowser-eulock/EulockFill.sys.mjs";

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
  return out;
}
