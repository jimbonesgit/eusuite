/* Looks at eureferences' catch (layer/eureferences/EureferencesCatch.sys.mjs) from inside a headless eubrowser, for
 * eureferences_catch_test.py. Never part of an install. Every page, record and PDF is a made-up stand-in on this
 * computer; eureferences is its own helper from the core's jar, on a made-up library. */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import * as Catch from "resource://eubrowser-eureferences/EureferencesCatch.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath) {
  const base = Services.env.get("EUREF_BASE"), said = Catch.where.environment.JAVA_TOOL_OPTIONS;
  Object.assign(Catch.where, { program: Services.env.get("EUREF_HELPER"), arguments: [], hosts: { Crossref: base + "/works", PubMed: base + "/eutils/", "Open Library": base + "/ol/api/books?" }, environment: {} });

  Services.env.set("EUBROWSER_LAUNCHER", "/bin/true");
  Catch.init();
  Services.obs.addObserver(function once(win) {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(win, base).then(r => ({ ...r, javaOptions: said })).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}
async function finish(path, result) { Catch.stop(); await IOUtils.writeJSON(path, result); Services.startup.quit(Ci.nsIAppStartup.eForceQuit); }

async function run(win, base) {
  const out = {}, g = win.gBrowser, doc = win.document;
  const panel = () => doc.getElementById("eubrowser-refs-panel"), S = () => panel()?.state_?.();
  const button = () => doc.getElementById("eubrowser-refs-button");
  const until = async (what, ok, ms = 30000) => { for (const t = Date.now(); Date.now() - t < ms; ) { if (ok()) return true; await sleep(50); } throw new Error("never: " + what + "\n" + JSON.stringify(S(), (k, v) => (k === "browser" ? undefined : v instanceof Set ? [...v] : v))?.slice(0, 3000)); };
  const go = async u => { g.selectedBrowser.fixupAndLoadURIString(u, { triggeringPrincipal: Services.scriptSecurityManager.getSystemPrincipal() }); await until(u, () => g.selectedBrowser.currentURI.spec === u && !g.selectedBrowser.webProgress.isLoadingDocument); await sleep(300); };
  const asked = async () => (await (await fetch(base + "/asked")).json());
  const crossref = l => l.filter(a => !a.path.startsWith("/eutils"));
  const press = async words => { const b = [...panel().querySelectorAll("button")].find(x => x.textContent === words); if (!b) throw new Error("no button " + words + " in: " + panel().textContent.slice(0, 600)); b.click(); };
  const openPanel = async phase => { if (panel()?.state === "open") { panel().hidePopup(); await until("closed", () => panel().state === "closed"); } Catch.open(win); await until("the panel: " + phase, () => S()?.phase === phase); };
  const shut = async () => { panel().hidePopup(); await until("closed", () => panel().state === "closed"); };
  const rows = () => Object.fromEntries(S().view.map(r => [r.key, [S().texts[r.key], S().from[r.key]]]));

  await until("the button", () => button());
  out.there = Catch.there();

  // an ordinary page: the mark is there, plain
  await go(base + "/plain");
  await sleep(600);
  out.plain = { hidden: button().hidden, lit: button().hasAttribute("lit"), have: button().hasAttribute("have") };

  // a page that names a work: lit, and nobody on the network was asked
  await go(base + "/article");
  await until("lit", () => button().hasAttribute("lit"));
  await sleep(800);
  out.article = { lit: true, have: button().hasAttribute("have") };
  out.askedBefore = await asked();

  // the press: the record is asked, the work shown with where each field came from
  await openPanel("work");
  out.first = { rows: rows(), type: S().type, asked: S().asked, news: S().news, pdf: S().work.pdf, folders: S().places.folders, suggested: S().suggested, text: panel().textContent, others: S().view.filter(r => r.others?.length).map(r => [r.key, r.others]) };
  out.askedAtPress = await asked();
  out.told = Services.prefs.getBoolPref("eubrowser.eureferences.told", false);
  // a folder, a tag of the person's and a keyword of the page; then Save
  S().folder = S().places.folders.find(f => f.name === "Methods").id;
  S().tags.add("to read"); if (S().suggested[0]) S().tags.add(S().suggested[0]);
  await press("Save");
  await until("saved", () => S()?.phase === "done");
  out.saved = { ...S().done, text: panel().textContent, have: button().hasAttribute("have"), folderKept: Services.prefs.getStringPref("eubrowser.eureferences.folder", "") };
  out.libraryAfterSave = await IOUtils.readUTF8(PathUtils.join(Services.env.get("EUREF_DATA"), "library.json"));
  out.arrangementAfterSave = await IOUtils.readUTF8(PathUtils.join(Services.env.get("EUREF_DATA"), "arrangement.json"));
  out.pdfsAfterSave = await IOUtils.getChildren(PathUtils.join(Services.env.get("EUREF_DATA"), "pdfs")).catch(() => []);
  out.tempLeft = (await IOUtils.getChildren(PathUtils.tempDir)).filter(p => p.includes("eubrowser-reference-"));

  // Undo: the library as it was, the PDF gone with it
  await press("Undo");
  await until("taken back", () => S()?.done?.undone);
  out.undone = { said: S().done.undone, library: await IOUtils.readUTF8(PathUtils.join(Services.env.get("EUREF_DATA"), "library.json")), pdfs: await IOUtils.getChildren(PathUtils.join(Services.env.get("EUREF_DATA"), "pdfs")).catch(() => []) };
  await until("the dot gone", () => !button().hasAttribute("have"));
  await shut();

  // saved again, with a field the person typed; then the page loaded anew says "yours" before any press
  await openPanel("work");
  const title = [...panel().querySelectorAll(".rf-field")].find(f => f.getAttribute("aria-label") === "Title");
  title.value = "A title typed by hand"; title.dispatchEvent(new win.Event("input", { bubbles: true }));
  out.typedFrom = S().from.title;
  S().keepFile = false;
  await press("Save");
  await until("saved again", () => S()?.phase === "done");
  out.second = { ...S().done };
  await shut();
  const before = (await asked()).length;
  await go(base + "/plain"); await go(base + "/article");
  await until("yours, while browsing", () => button().hasAttribute("have"));
  out.haveWhileBrowsing = { tip: button().getAttribute("tooltiptext"), askedMore: (await asked()).length - before };
  await openPanel("work");
  out.already = { text: panel().textContent, have: S().have, save: [...panel().querySelectorAll("button")].map(b => b.textContent) };
  // the PDF it does not have yet is attached to the one in the library
  await press("Attach this PDF to it");
  await until("attached", () => S()?.phase === "done");
  out.attached = { ...S().done, pdfs: await IOUtils.getChildren(PathUtils.join(Services.env.get("EUREF_DATA"), "pdfs")).catch(() => []) };
  await shut();

  // a page whose "PDF" is a sign-in page: the work is saved, the file is not, and it says so
  await go(base + "/walled");
  await until("lit", () => button().hasAttribute("lit"));
  await openPanel("work");
  S().keepFile = true;
  await press("Save");
  await until("saved without", () => S()?.phase === "done");
  out.walled = { ...S().done, text: panel().textContent };
  await shut();

  // a page with no identifier: nothing is asked at the press; the search is its own button
  await go(base + "/noid");
  await until("lit", () => button().hasAttribute("lit"));
  const n0 = (await asked()).length;
  await openPanel("work");
  out.noid = { asked: S().asked, askedMore: (await asked()).length - n0, canSearch: !!S().work.canSearch, text: panel().textContent };
  await press("Find it in the public record");
  await until("a candidate", () => S()?.phase === "work" && (S().candidate || S().said?.length));
  out.noid.candidate = S().candidate; out.noid.said = S().said; out.noid.searchAsked = (await asked()).slice(n0);
  if (S().candidate) { await press("It is this work"); await until("taken", () => S()?.phase === "work" && !S().candidate); out.noid.taken = rows(); }
  await shut();

  // an address that is not the record's own is not fetched, whatever eureferences says
  Catch.where.hosts.Crossref = base + "/elsewhere";
  await go(base + "/third");
  await until("lit", () => button().hasAttribute("lit"));
  const n1 = (await asked()).length;
  await openPanel("work");
  out.stray = { said: S().said, askedMore: crossref((await asked()).slice(n1)).length, pubmed: (await asked()).slice(n1).map(a => a.path), rows: rows() };
  await shut();
  Catch.where.hosts.Crossref = base + "/works";

  // the switches: Crossref never asked, then nobody
  Services.prefs.setBoolPref("eubrowser.eureferences.ask.crossref", false);
  const n2 = (await asked()).length;
  await openPanel("work");
  out.oneOff = { asked: S().asked.map(a => a.source), paths: (await asked()).slice(n2).map(a => a.path), text: panel().textContent };
  await shut();
  Services.prefs.setBoolPref("eubrowser.eureferences.ask.pubmed", false);
  const n3 = (await asked()).length;
  await openPanel("work");
  out.switchedOff = { asked: S().asked, askedMore: (await asked()).length - n3, text: panel().textContent };
  await shut();
  Services.prefs.clearUserPref("eubrowser.eureferences.ask.crossref"); Services.prefs.clearUserPref("eubrowser.eureferences.ask.pubmed");

  // a page that names a book by its ISBN and no DOI: Open Library is asked by the ISBN, at the press only
  await go(base + "/book");
  await until("lit", () => button().hasAttribute("lit"));
  await sleep(600);
  const n4 = (await asked()).length;
  await openPanel("work");
  out.book = { before: n4, asked: S().asked, requests: (await asked()).slice(n4), rows: rows(), type: S().type, text: panel().textContent };
  await shut();
  Services.prefs.setBoolPref("eubrowser.eureferences.ask.openlibrary", false);
  const n5 = (await asked()).length;
  await openPanel("work");
  out.bookOff = { asked: S().asked, askedMore: (await asked()).length - n5, rows: rows() };
  await shut();
  Services.prefs.clearUserPref("eubrowser.eureferences.ask.openlibrary");

  // a selection that is a reference written out, as the page's menu hands it
  Catch.open(win, { typed: "Marlow, T. & Okafor, N. (2019). Made-up tides in a made-up bay. Journal of Invented Results, 12(3), 45-67." });
  await until("typed", () => S()?.phase === "work" || S()?.phase === "nothing");
  out.typed = { phase: S().phase, rows: S().view ? rows() : null };
  await shut();

  // the key, the menu, and the switch that takes it all away
  out.menu = !!doc.getElementById("eubrowser-refs-selection") && !!doc.getElementById("eubrowser-refs-link");
  Services.prefs.setBoolPref("eubrowser.eureferences.catch", false);
  await sleep(300);
  out.off = { hidden: button().hidden };
  Catch.open(win); await sleep(300);
  out.off.panel = panel().state;
  return out;
}
