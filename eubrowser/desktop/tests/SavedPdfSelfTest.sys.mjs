/* Looks at "a PDF a lent app hands over as a file" (EubrowserTabs openSaved) from inside a headless eubrowser, for
 * saved_pdf_test.py. Never part of an install: the test lays it onto a COPY of the engine. The profile and the
 * downloads folder are temporary ones of the test's own; nothing is fetched from anywhere. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { openSaved, openFor } from "resource://eubrowser-tabs/EubrowserTabs.sys.mjs";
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
  const out = {};
  const dir = Services.env.get("EUBROWSER_SAVED_PDF_DIR");
  const g = win.gBrowser, members = [g.selectedTab];
  const list = await Downloads.getList(Downloads.PUBLIC);
  const names = async () => (await list.getAll()).map(d => PathUtils.filename(d.target.path));
  const tabsBefore = g.tabs.length;

  // a real PDF, under a name that is not .pdf: taken, saved under the name given
  out.took = await openSaved(members, PathUtils.join(dir, "in", "letter.bin"), "Letter from Anna.pdf");
  await sleep(1500);
  out.downloads = await names();
  out.saved = await IOUtils.exists(PathUtils.join(dir, "downloads", "Letter from Anna.pdf"));
  out.same = out.saved && (await IOUtils.read(PathUtils.join(dir, "downloads", "Letter from Anna.pdf"))).length == (await IOUtils.read(PathUtils.join(dir, "in", "letter.bin"))).length;
  out.tabs = g.tabs.length - tabsBefore;
  out.chosen = g.selectedTab !== members[0];
  out.tabUrl = g.selectedBrowser.currentURI.spec;
  out.after = g.tabs.indexOf(g.selectedTab) == g.tabs.indexOf(members[0]) + 1;
  await sleep(2500);
  out.reader = await win.SpecialPowers?.spawn?.(g.selectedBrowser, [], () => null).catch(() => null);
  out.contentType = g.selectedBrowser.documentContentType;
  out.principal = g.selectedBrowser.contentPrincipal?.origin || "";

  // the same again: a second file beside the first, never over it
  // a link in the PDF: a web address the document sends its tab to opens as a tab of its own, the PDF stays
  {
    const port = Services.env.get("EUBROWSER_SAVED_PDF_PORT");
    const pdfTab = g.selectedTab, pdfUrl = pdfTab.linkedBrowser.currentURI.spec, n = g.tabs.length;
    const had = new Set(g.tabs);
    await sleep(1500);
    pdfTab.linkedBrowser.fixupAndLoadURIString("http://127.0.0.1:" + port + "/linked", { triggeringPrincipal: pdfTab.linkedBrowser.contentPrincipal });
    await sleep(2500);
    out.link = { tabs: g.tabs.length - n, pdfStays: pdfTab.linkedBrowser.currentURI.spec == pdfUrl, newUrl: g.selectedBrowser.currentURI.spec,
      chosen: g.selectedTab !== pdfTab, after: g.tabs.indexOf(g.selectedTab) == g.tabs.indexOf(pdfTab) + 1 };
    // an address the person types in that tab is theirs: it loads there
    const m = g.tabs.length;
    pdfTab.linkedBrowser.fixupAndLoadURIString("http://127.0.0.1:" + port + "/typed", { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() });
    await sleep(2500);
    out.typed = { tabs: g.tabs.length - m, url: pdfTab.linkedBrowser.currentURI.spec };
    for (const t of [...g.tabs]) if (!had.has(t)) g.removeTab(t);
    g.selectedTab = pdfTab;
    out.linkTabs = g.tabs.length - n;
  }
  out.tookAgain = await openSaved(members, PathUtils.join(dir, "in", "letter.bin"), "Letter from Anna.pdf");
  out.downloadsAgain = (await names()).sort();

  // refused: not a PDF inside, a link to a PDF, a folder, nothing there, an empty path
  out.refused = [];
  for (const p of ["in/not-a-pdf.pdf", "in/link.pdf", "in", "in/missing.pdf", ""]) out.refused.push(await openSaved(members, p ? dir + "/" + p : "", "x.pdf"));
  out.downloadsAfterRefused = (await names()).length;
  // the link word still takes only web addresses
  out.fileLinkRefused = openFor(members, "file://" + PathUtils.join(dir, "in", "letter.bin"), false) === false;
  out.noMembers = await openSaved([], PathUtils.join(dir, "in", "letter.bin"), "x.pdf");

  // THE READER'S SAVED SIGNATURES, shared through one file (EuPdfSignatures.sys.mjs)
  const S = ChromeUtils.importESModule("resource://eubrowser-tabs/EuPdfSignatures.sys.mjs");
  const { IndexedDB } = ChromeUtils.importESModule("resource://gre/modules/IndexedDB.sys.mjs");
  const mine = async f => { const db = await IndexedDB.open("pdfjs", 1, d => d.createObjectStore("signatures", { keyPath: "uuid" })); try { return await f(db.objectStore("signatures", "readwrite")); } finally { await db.close(); } };
  const file = async () => IOUtils.readJSON(S.sharedPath());
  const sg = out.sign = {};
  sg.path = S.sharedPath();
  // one the other program saved is already in the file (the test wrote it); one is saved here
  await mine(st => st.put({ uuid: "aaaaaaaa-0000-4000-8000-000000000001", description: "Mine", signatureData: "data-mine", timestamp: 5 }));
  await S.sync();
  sg.hereAfterFirst = (await mine(st => st.getAll())).map(x => x.description).sort();
  sg.fileAfterFirst = Object.values((await file()).signatures).map(x => x.description).sort();
  sg.mode = (await IOUtils.stat(S.sharedPath())).permissions & 0o777;
  // removed here: gone in the file
  await mine(st => st.delete("aaaaaaaa-0000-4000-8000-000000000001"));
  await S.sync();
  const f2 = await file();
  sg.fileAfterDelete = Object.values(f2.signatures).map(x => x.description).sort();
  sg.goneListed = Object.keys(f2.gone);
  // removed in the other program (the file says so): removed here; and a new one of the other's arrives
  f2.gone["bbbbbbbb-0000-4000-8000-000000000002"] = Date.now(); delete f2.signatures["bbbbbbbb-0000-4000-8000-000000000002"];
  f2.signatures["cccccccc-0000-4000-8000-000000000003"] = { uuid: "cccccccc-0000-4000-8000-000000000003", description: "Third", signatureData: "data-3", timestamp: 9 };
  f2.signatures["bad"] = { uuid: "bad", description: 7 };
  await IOUtils.writeJSON(S.sharedPath(), f2);
  await S.sync();
  sg.hereAfterOther = (await mine(st => st.getAll())).map(x => x.description).sort();
  // a second pass with nothing new changes nothing
  const r = await S.sync();
  sg.quiet = r && r.changedHere === false && r.wrote === false;
  // switched off: this program keeps its own
  Services.prefs.setBoolPref("eu.pdf.shareSignatures", false);
  await mine(st => st.put({ uuid: "dddddddd-0000-4000-8000-000000000004", description: "Private", signatureData: "p", timestamp: 11 }));
  sg.off = (await S.sync()) === null && !Object.values((await file()).signatures).some(x => x.description == "Private");
  return out;
}
