/* Looks at "a PDF of the person's own, opened where it lies" (EubrowserTabs openOwn, asked at the family's door as
 * `pdf {path}`: euview's "Open in eubrowser's reader") from inside a headless eubrowser, for own_pdf_test.py. The asks
 * come from the test over the door, as euview's would; this only says what the browser then shows. Never part of an
 * install: the test lays it onto a COPY of the engine, with a temporary profile, home and downloads folder; nothing is
 * fetched from anywhere. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { Downloads } from "resource://gre/modules/Downloads.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath) {
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function run(win) {
  const dir = Services.env.get("EUBROWSER_OWN_PDF_DIR");
  const g = win.gBrowser, first = g.selectedTab, before = g.tabs.length;
  const said = name => IOUtils.exists(PathUtils.join(dir, name));
  const wait = async name => { for (let i = 0; i < 600 && !(await said(name)); i++) await sleep(150); return said(name); };
  const out = {};
  // the test asks the door for the PDF, twice, then says "asked"
  if (!(await wait("asked"))) return { error: "the test never asked" };
  await sleep(2500);
  const pdfTabs = [...g.tabs].filter(t => t.linkedBrowser.currentURI.schemeIs("file"));
  out.tabs = g.tabs.length - before;
  out.urls = pdfTabs.map(t => t.linkedBrowser.currentURI.spec);
  out.chosen = pdfTabs.length == 1 && g.selectedTab === pdfTabs[0];
  out.contentType = g.selectedBrowser.documentContentType;
  out.downloads = (await (await Downloads.getList(Downloads.PUBLIC)).getAll()).length;
  // the person goes back to their first tab; asked again, the PDF's tab is chosen again (the test says "again")
  g.selectedTab = first;
  await IOUtils.writeUTF8(PathUtils.join(dir, "looked"), "1");
  if (!(await wait("again"))) return Object.assign(out, { error: "the test never asked again" });
  await sleep(800);
  out.tabsAgain = g.tabs.length - before;
  out.chosenAgain = pdfTabs.length == 1 && g.selectedTab === pdfTabs[0];
  // what must not be opened was asked for too (the test says "refused")
  await IOUtils.writeUTF8(PathUtils.join(dir, "looked-again"), "1");
  if (!(await wait("refused"))) return Object.assign(out, { error: "the test never asked for what is refused" });
  await sleep(800);
  out.tabsAfterRefused = g.tabs.length - before;
  out.urlsAfterRefused = [...g.tabs].map(t => t.linkedBrowser.currentURI.spec).filter(u => !u.startsWith("about:"));
  return out;
}
