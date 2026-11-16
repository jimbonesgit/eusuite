/* Opens the stand-in messenger page inside a headless eubrowser for
 * eumessages_send_test.py and waits while the layer does its work. Never
 * part of an install: the test lays it onto a COPY of the engine. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath, url, waitMs) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win, resultPath, url, waitMs).then(
      r => finish(resultPath, r),
      e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function run(win, resultPath, url, waitMs) {
  // The messenger tab is NOT the selected one: sending must work in the background.
  const tab = win.gBrowser.addTab(url, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
  const browser = tab.linkedBrowser;
  const end = Date.now() + waitMs;
  while (Date.now() < end && !(await IOUtils.exists(resultPath + ".stop"))) await sleep(200);
  await sleep(300);
  return { title: browser.contentTitle, selected: win.gBrowser.selectedTab === tab };
}
