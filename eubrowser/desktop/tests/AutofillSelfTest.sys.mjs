/* Drives Firefox's own address filling, with eubrowser's layer on and off, inside a headless
 * eubrowser, for autofill_test.py. Never part of an install: laid onto a COPY of the engine. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function waitFor(what, cond, ms = 12000) {
  const until = Date.now() + ms;
  while (Date.now() < until) { try { const v = await cond(); if (v) return v; } catch (e) {} await sleep(80); }
  throw new Error("timed out: " + what);
}

export class AutofillTestChild extends JSWindowActorChild {
  receiveMessage({ name, data }) {
    const doc = this.document, e = data && data.id && doc.getElementById(data.id);
    switch (name) {
      case "AutofillTest:focus": doc.activeElement?.blur(); e.focus(); return true;
      case "AutofillTest:type": e.focus(); e.setUserInput(data.value); return true; // trusted, as a key press
      case "AutofillTest:choose": {  // a drop-down, as a click does: trusted events
        const w = this.contentWindow; e.focus(); e.value = data.value;
        // only the browser can make a trusted one for a select: the actor is told directly
        const a = this.manager.getActor("EubrowserAutofill");
        a.handleEvent({ type: "change", isTrusted: true, composedTarget: e, target: e });
        return true;
      }
      case "AutofillTest:hasFocus": return doc.hasFocus();
      case "AutofillTest:popup": {
        const c = Cc["@mozilla.org/satchel/form-fill-controller;1"].getService(Ci.nsIFormFillController);
        c.showPopup(); let h = null; try { h = this.manager.getActor("FormAutofill")._fieldDetailsManager.getFormHandler(doc.activeElement); } catch (x) { h = { err: String(x) }; }
        return [!!c.controlledElement, doc.hasFocus(), doc.activeElement?.id, h && (h.err || (h.hasIdentifiedFields?.() ? h.fieldDetails.map(d => d.fieldName).join() : "unidentified"))].join(" | ");
      }
      case "AutofillTest:values": {
        const out = {};
        for (const f of doc.querySelectorAll("input,select")) out[f.id] = f.value;
        return out;
      }
      case "AutofillTest:preview": {
        const out = {};
        for (const f of doc.querySelectorAll("input")) if (f.previewValue) out[f.id] = f.previewValue;
        return out;
      }
    }
    return null;
  }
}
export class AutofillTestParent extends JSWindowActorParent {}

export function start(resultPath, url) {
  ChromeUtils.registerWindowActor("AutofillTest", {
    parent: { esModuleURI: "resource://eubrowser-autofill/AutofillSelfTest.sys.mjs" },
    child: { esModuleURI: "resource://eubrowser-autofill/AutofillSelfTest.sys.mjs" },
    matches: ["http://*/*"], allFrames: true, safeForUntrustedWebProcess: true,
  });
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    const out = {};
    run(win, url, out).then(() => finish(resultPath, out), e => finish(resultPath, { ...out, last: String(globalThis.LASTP) + " " + globalThis.LASTA, error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}
async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function run(win, url, out) {
  const { formAutofillStorage } = ChromeUtils.importESModule("resource://autofill/FormAutofillStorage.sys.mjs");
  await formAutofillStorage.initialize();
  await formAutofillStorage.addresses.add({ "given-name": "Jane", "family-name": "Doe", "street-address": "12 Rue Alpha", "address-level2": "Paris", "postal-code": "75001", country: "FR", tel: "+33123456789", email: "jane@example.org" });
  await formAutofillStorage.addresses.add({ "given-name": "John", "family-name": "Roe", "street-address": "9 Beta Street", "address-level2": "Lyon", "postal-code": "69001", country: "FR", tel: "+33987654321", email: "john@example.org" });
  win.focus();
  let browser;
  const actor = () => browser.browsingContext.currentWindowGlobal.getActor("AutofillTest");
  const ask = (n, data) => actor().sendQuery("AutofillTest:" + n, data || {});
  const open = async path => {
    const tab = win.gBrowser.addTab(url + path, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    win.gBrowser.selectedTab = tab; browser = tab.linkedBrowser; browser.focus();
    await waitFor("page", () => browser.contentTitle == "ready");
    for (let i = 0; i < 20 && win.gDialogBox?.isOpen; i++) { win.gDialogBox.dialog?.close(); await sleep(250); }
    browser.focus();
    await sleep(300);
  };
  const popup = () => win.document.getElementById("PopupAutoComplete");
  const texts = () => [...popup().richlistbox.children].filter(i => !i.collapsed).map(i => (i.querySelector("autocomplete-row-item")?.label || i.getAttribute("ac-label") || "").trim());
  const list = async id => {
    if (popup()?.popupOpen) popup().closePopup();
    for (let i = 0; i < 30; i++) {
      const tab = win.gBrowser.getTabForBrowser(browser); // a new profile opens pages of its own
      if (win.gBrowser.selectedTab != tab) win.gBrowser.selectedTab = tab;
      if (win.gDialogBox?.isOpen) win.gDialogBox.dialog?.close();
      if (win.document.activeElement != browser || i == 0) { win.gURLBar?.blur?.(); browser.focus(); Services.focus.setFocus(browser, Services.focus.FLAG_BYMOUSE); }
      await sleep(100);
      if (i && (await ask("hasFocus"))) break;
    }
    globalThis.LASTA = [win.document.activeElement?.localName, win.document.activeElement == browser, win.gDialogBox?.isOpen, Services.focus.focusedElement?.localName, Services.focus.activeWindow == win, browser.contentTitle, win.gBrowser.selectedBrowser == browser].join();
    await ask("focus", { id });
    await sleep(900); // Firefox finds the fields on focus
    await waitFor("popup on " + id, async () => { if (!popup()?.popupOpen) { globalThis.LASTP = await ask("popup"); await sleep(250); } return popup()?.popupOpen && texts().length; });
    await sleep(150);
    return texts();
  };
  const pick = async match => {
    const i = texts().findIndex(t => t.includes(match));
    if (i < 0) throw new Error("no row " + match + " in " + JSON.stringify(texts()));
    popup().selectedIndex = i;
    await sleep(350);
    const preview = await ask("preview");
    popup().onPopupClick(new win.MouseEvent("click", { button: 0 }));
    await sleep(900);
    return preview;
  };

  // 1. an ordinary page: a name typed, then the address picked on the address line
  await open("/plain");
  await ask("type", { id: "name", value: "Someone Else" });
  await ask("choose", { id: "country", value: "DE" });
  out.rows = await list("street");
  out.previewPlain = await pick("9 Beta Street");
  out.plain = await ask("values");
  // 2. undo
  await list("street");
  out.rowsFilled = texts();
  if (texts().some(t => t.includes("Undo"))) { await pick("Undo"); out.undone = await ask("values"); }
  // 3. the same on a page that writes what is typed back into value="" (React and the like)
  await open("/mirror");
  await ask("type", { id: "name", value: "Someone Else" });
  await list("street"); await pick("9 Beta Street");
  out.mirror = await ask("values");
  // 4. filled once, then another address picked in another group: the first group's stay
  await open("/plain");
  await list("name"); await pick("Jane");
  out.first = await ask("values");
  await ask("type", { id: "street", value: "" });
  await list("street"); await pick("9 Beta Street");
  out.second = await ask("values");
  // 5. how much: the group, then the field
  for (const [key, word] of [["group", "Only the address"], ["field", "Only this field"]]) {
    await open("/plain");
    const rows = await list("street");
    if (!rows.some(t => t.includes(word))) continue;
    await pick(word);
    out["reopened_" + key] = await waitFor("list again", () => popup()?.popupOpen && texts().some(t => t.startsWith("● " + word)), 5000).then(() => true, () => false);
    if (!popup()?.popupOpen) await list("street");
    out["preview_" + key] = await pick("9 Beta Street");
    out[key] = await ask("values");
  }
  Services.prefs.clearUserPref("eubrowser.autofill.scope");
  return out;
}
