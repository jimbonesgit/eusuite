/* SAVE THIS PAGE'S REFERENCE, eureferences' own way (Jim, 2026-12-21: "zotero connector browser replacement- we can
   do better … build on the public stuff available"; docs/EUREFERENCES_CONNECTOR.md, every decision of its §6 as he
   agreed it the same day).

   A small mark of eureferences stands in the address bar. It is plain on a page that names no work, lit on one that
   does, and carries the family's amber dot when that work is already in the person's library. Pressing it (or
   Ctrl+Shift+S) opens a panel that STAYS until Save or Close: the work as it will be saved, every field with where it
   came from, where it goes (folder, tags), the PDF where the page offers one, and a line saying what was asked of whom.

   WHO DOES WHAT. This module reads the page (its actor pair and EureferencesPage.mjs, which only collect), draws the
   button and the panel, and FETCHES. Everything else is eureferences' (`eureferences --catch`, eureferences-core
   Catch.kt / CatchMerge.kt / CatchDesk.kt): which work the page is about, which address a public record is asked at,
   how its answer reads, the merge, "already yours", the save. eureferences opens no connection, here or anywhere.

   WHAT MUST HOLD.
   - Nothing is asked of anyone on the network before the person presses. While browsing, only eureferences on this
     computer is asked (whether the library has the work), and only on a page that says it is a work; the switch "Do not
     look in my library while browsing" stops that too.
   - At the press, each switched-on record is asked at ONE host that is a constant of this file ([where].hosts), with
     the address eureferences names and nothing beside it: no cookie, no referrer, no page address, no account; the
     program says it is "eureferences". An address that does not begin with its record's own is not fetched, whatever
     the helper says. No redirect is followed. 2 MB and 20 s bounds. Nothing is kept.
   - A book the page names by its ISBN, with no DOI, is asked about at Open Library by that ISBN, at the press like the
     others and under the same rules.
   - A work with no identifier is searched for (its title's words, the first author's family name, the year) only by
     its own button, never by the press.
   - The PDF is fetched only at Save with its tick on, from the address the PAGE gives, as the page itself would ask
     for it (the tab's own principal, so the person's own session). No sign-in is tried and no wall worked round:
     what is not a PDF is not kept, and the panel says to open the PDF in a tab.
   - What the page's side says is the page's word: the address is always the browser's own, every text is shown as
     text, and a PDF is only ever fetched over http(s).
   - No test may contact a real record or site: tests/eureferences_catch_test.py changes [where] to stand-ins on
     127.0.0.1.

   Loaded like the other modules (eubrowser.cfg); absent where eureferences is not installed or is one that cannot
   answer; off with the switch "No reference button" (eubrowser.eureferences.catch false); inert in eumessages'
   instance (no EUBROWSER_LAUNCHER). The engine is not touched. */

import { setTimeout, clearTimeout } from "resource://gre/modules/Timer.sys.mjs";

const HTML = "http://www.w3.org/1999/xhtml", ACTOR = "EureferencesCatch";
const PANEL = "eubrowser-refs-panel", BUTTON = "eubrowser-refs-button";
const P_ON = "eubrowser.eureferences.catch", P_HAVE = "eubrowser.eureferences.have", P_KEY = "eubrowser.eureferences.key";
const P_ASK = "eubrowser.eureferences.ask.", P_FOLDER = "eubrowser.eureferences.folder", P_TOLD = "eubrowser.eureferences.told", P_FILE = "eubrowser.eureferences.file";
const AMBER = "#D4860A";
const MAX_ANSWER = 2 * 1024 * 1024, MAX_PDF = 150 * 1024 * 1024, WAIT = 20000;

/** Where things are; only the test changes it. [hosts]: the one place each record may be asked, by its name. */
export const where = {
  program: null, arguments: ["--catch"],
  // Open Library (a book by its ISBN) is a record eureferences leaves out until eubrowser says it may be asked: said here
  // (empty = the real address), since this file is where its host is allowed. An eureferences older than that ignores it.
  environment: { JAVA_TOOL_OPTIONS: ((Services.env.get("JAVA_TOOL_OPTIONS") || "") + " -Deureferences.catch.openlibrary=").trim() },
  hosts: { Crossref: "https://api.crossref.org/works", PubMed: "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/", "Open Library": "https://openlibrary.org/api/books?" },
  mark: "resource://eubrowser-eureferences/mark.png",
};

const on = () => Services.prefs.getBoolPref(P_ON, true);
const off = () => Object.keys(where.hosts).filter(n => !Services.prefs.getBoolPref(P_ASK + n.toLowerCase().replace(/\s+/g, ""), true));
const report = (what, e) => console.error("eubrowser references: " + what, e);

// ── eureferences on this computer ───────────────────────────────────────────

function file(path) { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(path); return f; }

/** The installed eureferences, when it is one that knows the catch (an older one given `--catch` would open its window). */
let found;
function program() {
  if (where.program) return where.program;
  if (found !== undefined) return found;
  found = null;
  for (const p of ["/opt/eureferences/bin/eureferences", PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".local/bin/eureferences")]) {
    try {
      const f = file(p);
      if (!f.exists() || !f.isExecutable()) continue;
      const app = f.parent.parent; app.append("lib"); app.append("app");
      for (const jar of app.directoryEntries) {
        if (!/^eureferences-core.*\.jar$/.test(jar.leafName)) continue;
        const zip = Cc["@mozilla.org/libjar/zip-reader;1"].createInstance(Ci.nsIZipReader);
        zip.open(jar);
        try { if (zip.hasEntry("com/eumeter/eureferences/CatchHelper.class")) { found = p; return found; } } finally { zip.close(); }
      }
    } catch (e) {}
  }
  return found;
}
export const there = () => !!program();

let pipe = null, starting = null, count = 0;
async function helper() {
  if (pipe) return pipe;
  if (starting) return starting;
  starting = (async () => {
    const { Subprocess } = ChromeUtils.importESModule("resource://gre/modules/Subprocess.sys.mjs");
    const proc = await Subprocess.call({ command: program(), arguments: where.arguments, environmentAppend: true, environment: where.environment });
    const p = { proc, waiting: new Map() };
    (async () => {
      const words = new TextDecoder();
      let buf = "";
      for (;;) {
        const chunk = await proc.stdout.read();
        if (!chunk || !chunk.byteLength) break;
        buf += words.decode(chunk, { stream: true });
        let i;
        while ((i = buf.indexOf("\n")) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 1);
          let o = null; try { o = JSON.parse(line); } catch (e) {}
          const w = o && p.waiting.get(o.n);
          if (w) { p.waiting.delete(o.n); w(o); }
        }
      }
    })().catch(() => {}).finally(() => {
      if (pipe === p) pipe = null;
      for (const w of p.waiting.values()) w({ ok: false, error: "eureferences did not answer." });
      p.waiting.clear();
    });
    pipe = p;
    return p;
  })();
  try { return await starting; } finally { starting = null; }
}

/** One question to eureferences, one answer. It is started for the first, and leaves by itself after some idle minutes. */
export async function ask(op, more = {}, ms = WAIT) {
  let p;
  try { p = await helper(); } catch (e) { report("start", e); return { ok: false, error: "eureferences could not be started." }; }
  const n = ++count;
  return new Promise(resolve => {
    const t = setTimeout(() => { p.waiting.delete(n); try { p.proc.kill(); } catch (e) {} resolve({ ok: false, error: "eureferences did not answer." }); }, ms);
    p.waiting.set(n, o => { clearTimeout(t); resolve(o); });
    p.proc.stdin.write(JSON.stringify({ op, n, ...more }) + "\n").catch(() => {});
  });
}
export function stop() { try { pipe?.proc.kill(); } catch (e) {} pipe = null; }

// ── The records ─────────────────────────────────────────────────────────────

const allowed = a => { const base = where.hosts[a?.source]; return !!base && typeof a.address === "string" && a.address.startsWith(base) && !/[\s<>"]/.test(a.address); };

async function fetchRecord(a) {
  const halt = new AbortController(), t = setTimeout(() => halt.abort(), WAIT);
  try {
    const r = await fetch(a.address, { credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer", redirect: "error", headers: { Accept: "application/json", "User-Agent": "eureferences" }, signal: halt.signal });
    return { status: r.status, text: r.status === 200 ? (await r.text()).slice(0, MAX_ANSWER) : "", wait: r.headers.get("retry-after") || "" };
  } catch (e) { return { status: 0, text: "" }; } finally { clearTimeout(t); }
}

/** The work as the records and the page give it together. Each address is fetched once; a record that answers in two steps is asked its second with the first's answer. */
async function records(work, { search = false, take = "" } = {}) {
  const none = off(), answers = {}, notes = [];
  let asks = (await ask("catch.asks", { work, search, off: none })).asks || [];
  for (let round = 0; round < 4; round++) {
    const todo = asks.filter(a => !(a.address in answers));
    for (const a of todo) if (!allowed(a) && !none.includes(a.source)) { none.push(a.source); notes.push(a.source + " was not asked: the address it named is not its own."); }
    await Promise.all(todo.filter(allowed).map(async a => { answers[a.address] = await fetchRecord(a); }));
    const r = await ask("catch.read", { work, search, take, off: none, answers });
    if (!r.ok || !r.more?.length) return { ...r, said: [...(r.said || []), ...notes] };
    asks = r.more;
  }
  return { ok: false, error: "A record kept asking for more and was left." };
}

// ── The PDF ─────────────────────────────────────────────────────────────────

/** The PDF at [address] as the page itself would ask for it, into a file of this run's; its path. Throws in words. */
function fetchPdf(browser, address) {
  return new Promise((resolve, reject) => {
    let uri;
    try { uri = Services.io.newURI(address); } catch (e) { reject(new Error("The PDF's address cannot be read.")); return; }
    if (!uri.schemeIs("https") && !uri.schemeIs("http")) { reject(new Error("The PDF is not on the web.")); return; }
    const { NetUtil } = ChromeUtils.importESModule("resource://gre/modules/NetUtil.sys.mjs");
    const principal = browser.contentPrincipal;
    const ch = NetUtil.newChannel({ uri, loadingPrincipal: principal, triggeringPrincipal: principal, securityFlags: Ci.nsILoadInfo.SEC_ALLOW_CROSS_ORIGIN_SEC_CONTEXT_IS_NULL, contentPolicyType: Ci.nsIContentPolicy.TYPE_SAVEAS_DOWNLOAD });
    try {
      const Referrer = Components.Constructor("@mozilla.org/referrer-info;1", "nsIReferrerInfo", "init");
      ch.QueryInterface(Ci.nsIHttpChannel).referrerInfo = new Referrer(Ci.nsIReferrerInfo.EMPTY, true, browser.currentURI);
    } catch (e) {}
    const parts = []; let size = 0, status = 0;
    const t = setTimeout(() => ch.cancel(Cr.NS_BINDING_ABORTED), 120000);
    ch.asyncOpen({
      onStartRequest(req) { try { status = req.QueryInterface(Ci.nsIHttpChannel).responseStatus; } catch (e) {} },
      onDataAvailable(req, stream, at, n) {
        size += n;
        if (size > MAX_PDF) { req.cancel(Cr.NS_BINDING_ABORTED); return; }
        parts.push(new Uint8Array(NetUtil.readInputStream(stream, n)));
      },
      async onStopRequest(req, code) {
        clearTimeout(t);
        if (size > MAX_PDF) { reject(new Error("The PDF is too large to keep from here.")); return; }
        if (!Components.isSuccessCode(code) || status >= 400) { reject(new Error(status >= 400 ? "The site answered " + status + " for the PDF." : "The PDF could not be fetched.")); return; }
        const all = new Uint8Array(size); let o = 0;
        for (const p of parts) { all.set(p, o); o += p.length; }
        if (!new TextDecoder("latin1").decode(all.subarray(0, 1024)).includes("%PDF-")) { reject(new Error("What the site sent is not a PDF (a sign-in page, perhaps). Open the PDF in a tab and press the button there.")); return; }
        try {
          const path = PathUtils.join(PathUtils.tempDir, "eubrowser-reference-" + Services.uuid.generateUUID().toString().slice(1, -1) + ".pdf");
          await IOUtils.write(path, all);
          resolve(path);
        } catch (e) { reject(new Error("The PDF could not be written.")); }
      },
    });
  });
}

// ── What each tab's page is ─────────────────────────────────────────────────

/** browser → { url, hint, pdf, facts, names, have }: what is known of the page in a tab without asking anyone on the network. */
const pages = new WeakMap();
const watchers = new Set();
const changed = browser => { for (const w of [...watchers]) try { w(browser); } catch (e) { report("button", e); } };
const web = browser => /^https?:/.test(browser?.currentURI?.spec || "");

/** The page's side says what it holds (EureferencesCatchParent). The address is the browser's, never the page's word. */
export function onPage(browser, data) {
  if (!browser || !on() || !there()) return;
  const url = browser.currentURI?.spec || "";
  const st = { url, hint: !!data?.hint, pdf: !!data?.pdf, facts: data?.facts ? { ...data.facts, url } : null, names: !!data?.hint, have: null };
  pages.set(browser, st);
  changed(browser);
  if (st.hint && st.facts && Services.prefs.getBoolPref(P_HAVE, true)) look(browser, st);
}
/** Asks eureferences on this computer, and nobody else, whether the library has the work this page names. */
async function look(browser, st) {
  const r = await ask("catch.see", { facts: st.facts, off: off() });
  const w = r?.ok && r.works?.[0];
  if (!w || pages.get(browser) !== st) return;
  st.names = !!w.names; st.have = w.have || null;
  changed(browser);
}
async function fromPage(browser, what) {
  try { return await browser.browsingContext.currentWindowGlobal.getActor(ACTOR).sendQuery("EureferencesCatch:" + what); } catch (e) { return null; }
}

// ── The panel ───────────────────────────────────────────────────────────────

function el(doc, tag, cls, text) { const e = doc.createElementNS(HTML, tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
function button(doc, label, go, kind) { const b = el(doc, "button", "rf-act" + (kind ? " " + kind : ""), label); b.type = "button"; b.onclick = go; return b; }

/** One panel a window. [S] is all it shows; [draw] makes it anew from S, and what is typed is written into S as it is typed. */
function panelOf(win) {
  const doc = win.document;
  let p = doc.getElementById(PANEL);
  if (p) return p;
  p = doc.createXULElement("panel");
  p.id = PANEL; p.setAttribute("type", "arrow"); p.setAttribute("noautohide", "true"); p.setAttribute("role", "dialog"); p.setAttribute("aria-label", "Save to eureferences");
  const box = el(doc, "div", "rf-box");
  p.append(box);
  let S = null, run = 0, timer = 0;

  const close = () => { p.hidePopup(); };
  const busy = words => { S.phase = "busy"; S.busy = words; draw(); };
  const trouble = words => { S.phase = "trouble"; S.error = words; draw(); };

  /** From the page (or a selection, a link, a DOI typed) to the work shown. */
  async function begin(what) {
    const mine = ++run, browser = win.gBrowser.selectedBrowser;
    win.clearTimeout(timer);
    S = { browser, phase: "busy", busy: "Reading the page…", what, texts: {}, from: {}, tags: new Set(), suggested: [], open: new Set(), keepFile: Services.prefs.getBoolPref(P_FILE, true), folder: Services.prefs.getStringPref(P_FOLDER, "") };
    draw();
    let q;
    if (what?.typed != null) q = { typed: what.typed };
    else if (what?.link) q = { link: what.link };
    else {
      const facts = await fromPage(browser, "Collect");
      if (mine !== run) return;
      if (!facts) { trouble("This page cannot be read."); return; }
      q = { facts: { ...facts, url: browser.currentURI.spec } };
    }
    const seen = await ask("catch.see", { ...q, off: off() });
    if (mine !== run) return;
    if (!seen.ok) { trouble(seen.error || "eureferences did not answer."); return; }
    const w = seen.works?.[0];
    S.places = await ask("catch.places");
    if (mine !== run) return;
    if (S.places?.ok && S.folder && !S.places.folders.some(f => f.id === S.folder)) S.folder = "";
    if (!w) { S.phase = "nothing"; S.none = what?.typed != null ? "Nothing in that could be read as a reference." : "Nothing here names a work."; draw(); return; }
    S.work = w; S.left = seen.left || 0;
    if (!w.names && what?.typed == null && !what?.link) { take(w); S.phase = "nothing"; S.none = "This page does not name a work."; draw(); return; }
    take(w);
    if (w.canAsk?.length) await consult({});
    else { S.phase = "work"; draw(); }
  }

  /** What eureferences gave is what is shown: rows, sources, the news. */
  function take(r) {
    S.item = r.item; S.type = r.item?.type || "document"; S.view = r.view || []; S.have = r.have || null; S.news = r.news || []; S.asked = r.asked || S.asked || []; S.said = r.said || [];
    S.candidate = r.candidate || null;
    S.texts = {}; S.from = {};
    for (const row of S.view) { S.texts[row.key] = row.text; S.from[row.key] = row.from; }
    S.suggested = (r.keywords || S.work?.keywords || []).filter(k => !S.places?.tags?.some(t => t.name.toLowerCase() === k.toLowerCase()));
  }

  /** The public records, asked now: the person pressed. */
  async function consult(how) {
    const mine = run;
    const names = (S.work.canAsk || []).map(a => a.source).filter(n => !off().includes(n));
    busy(how.search ? "Searching " + (names.join(" and ") || "the public record") + "…" : "Asking " + (names.join(" and ") || "the public record") + "…");
    if (how.search) S.searched = true;
    const r = await records({ ids: S.work.ids, idFrom: S.work.idFrom, item: S.work.item, keywords: S.work.keywords, scholarly: S.work.scholarly }, how);
    if (mine !== run || !p.state.startsWith("open") && p.state !== "showing") return;
    if (!r.ok) { S.said = [r.error || "eureferences did not answer."]; S.phase = "work"; draw(); return; }
    take(r);
    S.phase = "work"; draw();
  }

  async function save(into) {
    const mine = run, browser = S.browser;
    let filePath = null, fileSaid = "";
    if (S.work?.pdf && S.keepFile && !(into && S.have?.pdf)) {
      busy("Fetching the PDF…");
      try { filePath = await fetchPdf(browser, S.work.pdf.address); } catch (e) { fileSaid = "The PDF was not kept. " + e.message; }
      if (mine !== run) { if (filePath) IOUtils.remove(filePath).catch(() => {}); return; }
    }
    busy("Saving…");
    const q = { folder: S.folder, tags: [...S.tags] };
    if (filePath) q.file = { path: filePath };
    if (into) q.into = into; else Object.assign(q, { item: S.item, type: S.type, texts: S.texts, from: S.from });
    const r = await ask("catch.save", q);
    if (filePath) IOUtils.remove(filePath).catch(() => {});    // eureferences moved it into the library, or refused it
    if (mine !== run) return;
    if (r.already) { S.have = r.already; S.phase = "work"; draw(); return; }
    if (!r.ok) { S.said = [r.error || "It could not be saved."]; S.phase = "work"; draw(); return; }
    Services.prefs.setStringPref(P_FOLDER, S.folder || "");
    Services.prefs.setBoolPref(P_FILE, S.keepFile);
    const st = pages.get(browser);
    if (st) { st.have = { id: r.id, label: r.label, folders: r.where ? [r.where] : [], pdf: !!r.file }; changed(browser); }
    S.done = { ...r, into: !!into, fileSaid: r.fileSaid || fileSaid, undo: true };
    S.phase = "done"; draw();
    // the family's chip: about ten seconds to take it back, then the panel has nothing more to say
    timer = win.setTimeout(() => { if (mine !== run || S.phase !== "done") return; S.done.undo = false; draw(); timer = win.setTimeout(() => { if (mine === run && S.phase === "done") close(); }, 4000); }, 10000);
  }
  async function undo() {
    const mine = run, d = S.done;
    win.clearTimeout(timer);
    const r = await ask("catch.undo", { token: d.token });
    if (mine !== run) return;
    if (r.ok) { const st = pages.get(S.browser); if (st) { st.have = d.into ? st.have : null; changed(S.browser); if (st.facts && Services.prefs.getBoolPref(P_HAVE, true)) look(S.browser, st); } }
    S.done = { ...d, undo: false, undone: r.ok ? "Taken back. The library is as it was." : (r.error || "It could not be taken back.") };
    draw();
  }

  // ── drawing ──
  function news() {
    const out = [];
    if (S.have) {
      const n = el(doc, "div", "rf-news"), at = S.have.folders?.length ? ", in " + S.have.folders.join(" and ") : "";
      n.append(el(doc, "span", "rf-dot"), el(doc, "span", "rf-wide", "Already in your library" + at + "."), button(doc, "Open eureferences", openApp, "quiet"));
      out.push(n);
    }
    for (const x of S.news || []) {
      const loud = x.kind === "retracted" || x.kind === "published" || x.kind === "concern" || x.kind === "clash";
      const n = el(doc, "div", loud ? "rf-news" : "rf-note");
      if (loud) n.append(el(doc, "span", "rf-dot"));
      n.append(el(doc, "span", "rf-wide", x.text));
      if (x.kind === "published" && x.doi) n.append(button(doc, "Take that one", () => begin({ typed: x.doi }), "quiet"));
      out.push(n);
    }
    return out;
  }

  function rows() {
    const out = [];
    if (S.places?.kinds?.length) {
      const row = el(doc, "label", "rf-row"), s = el(doc, "select", "rf-field");
      for (const k of S.places.kinds) { const o = el(doc, "option", "", k.label); o.value = k.type; s.append(o); }
      if (![...s.options].some(o => o.value === S.type)) { const o = el(doc, "option", "", S.type); o.value = S.type; s.append(o); }
      s.value = S.type; s.onchange = () => { S.type = s.value; };
      row.append(el(doc, "span", "rf-label", "Kind"), s, el(doc, "span", "rf-from", ""));
      out.push(row);
    }
    for (const r of S.view) {
      const row = el(doc, "div", "rf-row"), tall = r.long || r.names;
      const f = el(doc, tall ? "textarea" : "input", "rf-field");
      if (tall) f.rows = r.long ? 3 : Math.min(6, Math.max(1, (S.texts[r.key] || "").split("\n").length)); else f.type = "text";
      f.value = S.texts[r.key] ?? ""; f.setAttribute("aria-label", r.label); f.spellcheck = false;
      const from = el(doc, "span", "rf-from", S.from[r.key] || "");
      // what the person types is theirs from then on, and says so
      f.oninput = () => { S.texts[r.key] = f.value; S.from[r.key] = f.value === r.text ? r.from : "you"; from.textContent = S.from[r.key]; };
      row.append(el(doc, "span", "rf-label", r.label), f, from);
      if (r.others?.length) {
        const mark = button(doc, "≠", () => { if (S.open.has(r.key)) S.open.delete(r.key); else S.open.add(r.key); draw(); }, "mark");
        mark.title = "Another source says something else"; mark.setAttribute("aria-label", r.label + ": another source says something else");
        row.append(mark);
      }
      out.push(row);
      if (r.others?.length && S.open.has(r.key)) for (const o of r.others) {
        const alt = el(doc, "div", "rf-other");
        alt.append(el(doc, "span", "rf-wide", o.text), el(doc, "span", "rf-from", o.from), button(doc, "Take", () => { S.texts[r.key] = o.text; S.from[r.key] = o.from; S.open.delete(r.key); draw(); }, "quiet"));
        out.push(alt);
      }
    }
    return out;
  }

  function places() {
    const out = [];
    if (!S.places?.ok) return out;
    const row = el(doc, "label", "rf-row"), s = el(doc, "select", "rf-field");
    const none = el(doc, "option", "", "No folder"); none.value = ""; s.append(none);
    for (const f of S.places.folders) { const o = el(doc, "option", "", "\u00A0\u00A0".repeat(f.depth) + f.name); o.value = f.id; o.title = f.path; s.append(o); }
    s.value = S.folder || ""; s.onchange = () => { S.folder = s.value; };
    row.append(el(doc, "span", "rf-label", "Folder"), s, el(doc, "span", "rf-from", ""));
    out.push(row);
    const tags = el(doc, "div", "rf-row"), chips = el(doc, "div", "rf-chips");
    const chip = (name, loose) => {
      const c = button(doc, name, () => { if (S.tags.has(name)) S.tags.delete(name); else S.tags.add(name); draw(); }, "chip" + (loose ? " loose" : ""));
      c.setAttribute("aria-pressed", S.tags.has(name) ? "true" : "false");
      if (loose) c.title = "A keyword of the page: pressed, it becomes a tag";
      return c;
    };
    const known = (S.places.tags || []).map(t => t.name);
    for (const t of [...S.tags].filter(t => !known.includes(t) && !S.suggested.includes(t))) chips.append(chip(t));
    for (const t of known.slice(0, 24)) chips.append(chip(t));
    for (const t of S.suggested.slice(0, 12)) chips.append(chip(t, true));
    const add = el(doc, "input", "rf-tag"); add.type = "text"; add.placeholder = "A new tag"; add.setAttribute("aria-label", "A new tag");
    add.onkeydown = e => { if (e.key === "Enter" && add.value.trim()) { e.preventDefault(); S.tags.add(add.value.trim()); draw(); box.querySelector(".rf-tag")?.focus(); } };
    chips.append(add);
    tags.append(el(doc, "span", "rf-label", "Tags"), chips);
    out.push(tags);
    return out;
  }

  function fileLine() {
    const pdf = S.work?.pdf;
    if (!pdf) return [el(doc, "div", "rf-quiet", "The file: this page offers no PDF of its own. The work is saved without one.")];
    if (S.have?.pdf) return [el(doc, "div", "rf-quiet", "The file: the work in your library already has a PDF.")];
    const row = el(doc, "label", "rf-row rf-file"), tick = el(doc, "input"); tick.type = "checkbox"; tick.checked = !!S.keepFile; tick.onchange = () => { S.keepFile = tick.checked; };
    let host = ""; try { host = new URL(pdf.address).host; } catch (e) {}
    row.append(tick, el(doc, "span", "rf-wide", pdf.says + ", from " + host + ". It is fetched as this page would fetch it, when you save."));
    return [row];
  }

  function askedLine() {
    const out = [], asked = S.asked || [];
    const what = S.work?.ids?.doi ? "about " + S.work.ids.doi : asked.some(a => a.carries === "the ISBN") ? "about the book with ISBN " + S.work.ids.isbn : "for this work by its title, first author and year";
    const names = [...new Set(asked.map(a => a.source))];
    const line = el(doc, "div", "rf-quiet rf-asked", names.length ? names.join(" and ") + (names.length > 1 ? " were" : " was") + " asked " + what + ". Nothing else was sent." : "Nothing was asked of anyone.");
    if (names.length) {
      line.append(" ", button(doc, S.open.has("asked") ? "Hide the addresses" : "The addresses", () => { if (S.open.has("asked")) S.open.delete("asked"); else S.open.add("asked"); draw(); }, "link"));
      out.push(line);
      if (S.open.has("asked")) for (const a of asked) out.push(el(doc, "div", "rf-address", a.address + "  (" + a.source + ": " + a.carries + ")"));
    } else out.push(line);
    for (const s of S.said || []) out.push(el(doc, "div", "rf-quiet", s));
    return out;
  }

  function nothing() {
    const out = [el(doc, "div", "rf-title", S.none)];
    if (S.work && S.what?.typed == null) {
      const row = el(doc, "div", "rf-row");
      row.append(button(doc, "Save this page as a web page", () => { S.phase = "work"; draw(); }));
      out.push(row);
    }
    if (S.work?.onPage?.length) {
      out.push(el(doc, "div", "rf-quiet", "DOIs that stand on this page (other works', as far as the page says):"));
      const list = el(doc, "div", "rf-chips");
      for (const d of S.work.onPage) list.append(button(doc, d, () => begin({ typed: d }), "chip"));
      out.push(list);
    }
    const form = el(doc, "form", "rf-row"), i = el(doc, "input", "rf-field rf-find"); i.type = "text"; i.placeholder = "A DOI, or a reference written out"; i.setAttribute("aria-label", "A DOI, or a reference written out");
    form.append(i, button(doc, "Find", () => {}, ""));
    form.lastChild.type = "submit";
    form.onsubmit = e => { e.preventDefault(); if (i.value.trim()) begin({ typed: i.value }); };
    out.push(el(doc, "div", "rf-quiet", "Find a reference:"), form);
    const end = el(doc, "div", "rf-row rf-end"); end.append(button(doc, "Close", close, "quiet")); out.push(end);
    return out;
  }

  function work() {
    const out = [...news()];
    if ((S.toldNow || !Services.prefs.getBoolPref(P_TOLD, false)) && S.asked?.length) {
      S.toldNow = true;
      const told = el(doc, "div", "rf-note");
      told.append(el(doc, "span", "rf-wide", "Pressing the button asks the public records named below about the work on the page. Only its identifier is sent: no account, no cookie, not the page you are on. Each record has a switch in eubrowser's options."));
      out.push(told);
      Services.prefs.setBoolPref(P_TOLD, true);
    }
    const fields = el(doc, "div", "rf-fields"); fields.append(...rows()); out.push(fields);
    if (S.candidate) {
      const c = el(doc, "div", "rf-candidate");
      c.append(el(doc, "div", "rf-wide", S.candidate.source + " has a work that looks like this one: " + S.candidate.label));
      for (const d of S.candidate.differences || []) c.append(el(doc, "div", "rf-quiet", d.label + ": " + (d.old || "(nothing)") + "  →  " + d.new));
      const row = el(doc, "div", "rf-row"); row.append(button(doc, "It is this work", () => consult({ search: true, take: S.candidate.source })), el(doc, "span", "rf-quiet rf-wide", "Nothing is changed unless you say so."));
      c.append(row); out.push(c);
    } else if (S.work?.canSearch && !S.searched && !S.have) {
      const row = el(doc, "div", "rf-row");
      row.append(button(doc, "Find it in the public record", () => consult({ search: true })), el(doc, "span", "rf-quiet rf-wide", "The page gives no DOI. This sends the title's words, the first author's family name and the year."));
      out.push(row);
    }
    out.push(...places(), ...fileLine(), ...askedLine());
    if (S.left) out.push(el(doc, "div", "rf-quiet", S.left + " more in what was selected " + (S.left === 1 ? "was" : "were") + " left: one work at a time for now."));
    const end = el(doc, "div", "rf-row rf-end");
    if (S.have) {
      const add = button(doc, S.folder && !(S.have.folderIds || []).includes(S.folder) ? "Add to this folder" : S.tags.size ? "Add these tags" : "Add to a folder", () => save(S.have.id));
      add.disabled = !(S.folder && !(S.have.folderIds || []).includes(S.folder)) && !S.tags.size;
      end.append(add);
      if (S.work?.pdf && !S.have.pdf) end.append(button(doc, "Attach this PDF to it", () => { S.keepFile = true; save(S.have.id); }));
    } else end.append(button(doc, "Save", () => save(null), "main"));
    end.append(button(doc, "Close", close, "quiet"));
    out.push(end);
    return out;
  }

  function done() {
    const d = S.done, out = [];
    out.push(el(doc, "div", "rf-title", d.undone || (d.into ? "Added" : "Saved") + (d.where ? " to " + d.where : d.into ? "" : " to your library") + "."));
    if (!d.undone) out.push(el(doc, "div", "rf-quiet rf-name", d.label || ""));
    if (d.file && !d.undone) out.push(el(doc, "div", "rf-quiet", "With its PDF: " + d.file));
    if (d.fileSaid && !d.undone) out.push(el(doc, "div", "rf-note", d.fileSaid));
    const end = el(doc, "div", "rf-row rf-end");
    if (d.undo) end.append(button(doc, "Undo", undo));
    if (!d.undone) end.append(button(doc, "Open in eureferences", openApp, "quiet"));
    end.append(button(doc, "Close", close, "quiet"));
    out.push(end);
    return out;
  }

  function draw() {
    if (!S) return;
    const at = doc.activeElement, key = at && box.contains(at) ? at.getAttribute("aria-label") : null, caret = key && at.selectionStart;
    const top = box.scrollTop;
    box.replaceChildren(...(S.phase === "busy" ? [el(doc, "div", "rf-title", S.busy)] : S.phase === "trouble" ? [el(doc, "div", "rf-title", S.error), button(doc, "Close", close, "quiet")] : S.phase === "nothing" ? nothing() : S.phase === "done" ? done() : work()));
    box.scrollTop = top;
    if (key) { const again = [...box.querySelectorAll("[aria-label]")].find(e => e.getAttribute("aria-label") === key); if (again) { again.focus(); try { again.setSelectionRange(caret, caret); } catch (e) {} } }
  }

  p.begin = begin;
  p.state_ = () => S;
  p.addEventListener("popuphidden", e => { if (e.target !== p) return; run++; win.clearTimeout(timer); S = null; box.replaceChildren(); });
  p.addEventListener("keydown", e => { if (e.key === "Escape" && e.target.localName !== "select") close(); });
  (doc.getElementById("mainPopupSet") || doc.documentElement).append(p);
  return p;
}

/** Brings eureferences' own window forward (a second start hands over to the one that is open). */
function openApp() {
  try {
    const pr = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
    pr.init(file("/usr/bin/env"));
    pr.run(false, ["-u", "MOZ_APP_REMOTINGNAME", "-u", "EUBROWSER_LAUNCHER", "-u", "MOZ_HEADLESS", program()], 7);
  } catch (e) { report("open", e); }
}

/** The panel for the page in front; [what]: { typed } a selection or a DOI, { link } an address, nothing for the page itself. */
export function open(win, what = null) {
  if (!on() || !there()) return;
  const b = win.document.getElementById(BUTTON), p = panelOf(win);
  if (p.state === "open" && !what) { p.hidePopup(); return; }
  const go = () => p.begin(what);
  if (p.state === "open" || p.state === "showing") { go(); return; }
  p.addEventListener("popupshown", go, { once: true });
  if (b && !b.hidden) p.openPopup(b, "bottomright topright");
  else p.openPopup(win.gURLBar?.textbox || win.document.documentElement, "bottomright topright");
}

// ── In each window ──────────────────────────────────────────────────────────

const STYLE = `
#${PANEL} .rf-box { display: flex; flex-direction: column; gap: 8px; width: 460px; max-height: 76vh; overflow-y: auto; padding: 12px 14px; font: menu; }
#${PANEL} .rf-box * { user-select: text; -moz-user-select: text; }
#${PANEL} .rf-title { font-weight: 600; overflow-wrap: anywhere; } #${PANEL} .rf-name { overflow-wrap: anywhere; }
#${PANEL} .rf-quiet, #${PANEL} .rf-from, #${PANEL} .rf-address { opacity: .75; font-size: .92em; overflow-wrap: anywhere; }
#${PANEL} .rf-address { font-family: monospace; padding-inline-start: 10px; }
#${PANEL} .rf-row { display: flex; align-items: center; gap: 8px; margin: 0; } #${PANEL} .rf-end { justify-content: flex-end; margin-top: 4px; }
#${PANEL} .rf-fields { display: flex; flex-direction: column; gap: 5px; }
#${PANEL} .rf-label { flex: 0 0 96px; opacity: .75; font-size: .92em; } #${PANEL} .rf-from { flex: 0 0 74px; }
#${PANEL} .rf-field { flex: 1; min-width: 0; padding: 5px 7px; font: inherit; color: inherit; background: color-mix(in srgb, currentColor 7%, transparent); border: 1px solid color-mix(in srgb, currentColor 18%, transparent); border-radius: 6px; resize: vertical; }
#${PANEL} select.rf-field { appearance: auto; }
#${PANEL} .rf-wide { flex: 1; min-width: 0; overflow-wrap: anywhere; }
#${PANEL} .rf-other { display: flex; align-items: center; gap: 8px; margin-inline-start: 104px; padding: 4px 8px; border-inline-start: 2px solid color-mix(in srgb, currentColor 25%, transparent); }
#${PANEL} .rf-news, #${PANEL} .rf-note, #${PANEL} .rf-candidate { display: flex; align-items: center; gap: 8px; padding: 7px 9px; border-radius: 8px; background: color-mix(in srgb, currentColor 7%, transparent); }
#${PANEL} .rf-candidate { flex-direction: column; align-items: stretch; }
#${PANEL} .rf-dot, #${BUTTON} .rf-dot { flex: none; width: 8px; height: 8px; border-radius: 4px; background: ${AMBER}; }
#${PANEL} .rf-act { border: 0; border-radius: 8px; padding: 6px 12px; font: inherit; color: inherit; background: color-mix(in srgb, currentColor 10%, transparent); user-select: none; -moz-user-select: none; }
#${PANEL} .rf-act:is(:hover, :focus-visible) { background: color-mix(in srgb, currentColor 18%, transparent); }
#${PANEL} .rf-act[disabled] { opacity: .45; }
#${PANEL} .rf-act.main { background: ${AMBER}; color: #14110E; font-weight: 600; } #${PANEL} .rf-act.main:is(:hover, :focus-visible) { background: #E29A24; }
#${PANEL} .rf-act.quiet { background: transparent; opacity: .85; } #${PANEL} .rf-act.link { background: transparent; padding: 0; text-decoration: underline; }
#${PANEL} .rf-act.mark { flex: none; padding: 2px 8px; }
#${PANEL} .rf-chips { flex: 1; display: flex; flex-wrap: wrap; gap: 5px; max-height: 96px; overflow-y: auto; }
#${PANEL} .rf-act.chip { padding: 3px 9px; border-radius: 12px; font-size: .92em; } #${PANEL} .rf-act.chip.loose { background: transparent; border: 1px dashed color-mix(in srgb, currentColor 35%, transparent); }
#${PANEL} .rf-act.chip[aria-pressed="true"] { background: color-mix(in srgb, currentColor 30%, transparent); border-style: solid; }
#${PANEL} .rf-tag { flex: 1; min-width: 90px; padding: 3px 7px; font: inherit; color: inherit; background: transparent; border: 0; border-bottom: 1px solid color-mix(in srgb, currentColor 25%, transparent); }
#${BUTTON} { position: relative; } #${BUTTON} .urlbar-icon { opacity: .5; filter: grayscale(1); } #${BUTTON}[lit] .urlbar-icon { opacity: 1; filter: none; }
#${BUTTON} .rf-dot { position: absolute; top: 3px; inset-inline-end: 2px; display: none; pointer-events: none; } #${BUTTON}[have] .rf-dot { display: block; }
`;

const LINK = /^https?:\/\/(?:(?:dx\.)?doi\.org\/10\.|pubmed\.ncbi\.nlm\.nih\.gov\/\d|(?:www\.)?arxiv\.org\/(?:abs|pdf)\/)/i;

function onWindow(win) {
  const doc = win.document;
  if (!win.gBrowser || doc.getElementById(BUTTON) || !there()) return;
  const style = doc.createProcessingInstruction("xml-stylesheet", 'href="data:text/css,' + encodeURIComponent(STYLE) + '" type="text/css"');
  doc.insertBefore(style, doc.documentElement);
  const spot = doc.getElementById("page-action-buttons");
  let show = () => {};
  if (spot) {
    const b = doc.createXULElement("hbox"), i = doc.createXULElement("image"), dot = el(doc, "span", "rf-dot");
    b.id = BUTTON; b.className = "urlbar-page-action"; b.setAttribute("role", "button"); b.hidden = true;
    i.className = "urlbar-icon"; i.setAttribute("src", where.mark);
    b.append(i, dot); spot.prepend(b);
    b.addEventListener("click", e => { if (e.button === 0) open(win); });
    b.addEventListener("keypress", e => { if (e.key === "Enter" || e.key === " ") open(win); });
    show = browser => {
      if (browser && browser !== win.gBrowser.selectedBrowser) return;
      const br = win.gBrowser.selectedBrowser, st = pages.get(br);
      b.hidden = !on() || !web(br);
      b.toggleAttribute("lit", !!st?.names); b.toggleAttribute("have", !!st?.have);
      const words = st?.have ? "Already in your eureferences library" : st?.names ? "Save this work to eureferences" : "Save to eureferences";
      b.setAttribute("tooltiptext", words + (Services.prefs.getBoolPref(P_KEY, true) ? " (Ctrl+Shift+S)" : "")); b.setAttribute("aria-label", words);
    };
    const progress = {
      onLocationChange(wp, req, uri, flags) {
        if (!wp.isTopLevel) return;
        const br = win.gBrowser.selectedBrowser;
        // the same page under a new address (a site that changes its pages in place): looked at again
        if (flags & Ci.nsIWebProgressListener.LOCATION_CHANGE_SAME_DOCUMENT) fromPage(br, "Look").then(d => { if (d) onPage(br, d); });
        else if (pages.get(br)?.url !== br.currentURI?.spec) pages.delete(br);
        show();
        const p = doc.getElementById(PANEL);
        if (p && (p.state === "open" || p.state === "showing") && p.state_()?.browser === br && !(flags & Ci.nsIWebProgressListener.LOCATION_CHANGE_SAME_DOCUMENT)) p.hidePopup();
      },
    };
    win.gBrowser.addProgressListener(progress);
    const tabs = () => { const p = doc.getElementById(PANEL); if (p && (p.state === "open" || p.state === "showing")) p.hidePopup(); show(); };
    win.gBrowser.tabContainer.addEventListener("TabSelect", tabs);
    watchers.add(show); show();
    win.addEventListener("unload", () => { watchers.delete(show); }, { once: true });
  }
  // Ctrl+Shift+S (Jim's choice, 2026-12-21; Zotero's own key). It is Firefox's screenshot key: the switch "Ctrl+Shift+S takes a screenshot" gives it back.
  win.addEventListener("keydown", e => {
    if (!(e.ctrlKey && e.shiftKey && !e.altKey && !e.metaKey && e.code === "KeyS")) return;
    if (!on() || !Services.prefs.getBoolPref(P_KEY, true) || !web(win.gBrowser.selectedBrowser)) return;
    e.preventDefault(); e.stopPropagation();
    open(win);
  }, true);
  // a selection, or a link to a work
  const menu = doc.getElementById("contentAreaContextMenu");
  if (menu) {
    const sel = doc.createXULElement("menuitem"); sel.id = "eubrowser-refs-selection"; sel.setAttribute("label", "Find this reference"); sel.hidden = true;
    const link = doc.createXULElement("menuitem"); link.id = "eubrowser-refs-link"; link.setAttribute("label", "Save this reference"); link.hidden = true;
    const after = (id, item) => { const at = doc.getElementById(id); if (at) at.after(item); else menu.append(item); };
    after("context-searchselect", sel); after("context-copylink", link);
    let text = "", url = "";
    menu.addEventListener("popupshowing", e => {
      if (e.target !== menu) return;
      const c = win.gContextMenu;
      text = on() && c?.isTextSelected ? String(c.selectionInfo?.fullText || c.selectionInfo?.text || "") : "";
      url = on() && c?.onLink && LINK.test(c.linkURL || "") ? c.linkURL : "";
      sel.hidden = !text.trim(); link.hidden = !url;
    });
    sel.addEventListener("command", () => { if (text.trim()) open(win, { typed: text }); });
    link.addEventListener("command", () => { if (url) open(win, { link: url }); });
  }
}

let started = false;
export function init() {
  if (started || !Services.env.get("EUBROWSER_LAUNCHER")) return;
  started = true;
  ChromeUtils.registerWindowActor(ACTOR, {
    parent: { esModuleURI: "resource://eubrowser-eureferences/EureferencesCatchParent.sys.mjs" },
    child: { esModuleURI: "resource://eubrowser-eureferences/EureferencesCatchChild.sys.mjs", events: { DOMContentLoaded: {}, pageshow: { createActor: false } } },
    matches: ["http://*/*", "https://*/*"],
    messageManagerGroups: ["browsers"],
    // web pages may hold it: what it says is the page's own word about itself, read as that and shown as text
    safeForUntrustedWebProcess: true,
  });
  for (const win of Services.wm.getEnumerator("navigator:browser")) try { onWindow(win); } catch (e) { report("window", e); }
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { report("window", e); } }, "browser-delayed-startup-finished");
  Services.obs.addObserver(stop, "quit-application");
  Services.prefs.addObserver(P_ON, () => { if (!on()) stop(); changed(null); });
}
