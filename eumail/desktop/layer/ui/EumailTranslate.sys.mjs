/* eumail: a mail in another language is read in the person's own (Jim, 2026-12-07: "please bake in
 * auto-translate into eumail. would be handy").
 *
 * Thunderbird ships the same translator Firefox uses for pages (toolkit's Translations: the Bergamot
 * engine, its language list, the language detector), only switched off and with no way in. This module
 * is the way in, for an opened mail:
 *
 *   - when a mail has loaded, its language is told from its words (on this computer);
 *   - if that is none of the person's languages (the same list Firefox goes by: the languages asked of
 *     web pages, the program's, the system's) and the translator knows it, the mail's text is translated
 *     in place into the first of the person's languages the translator can write;
 *   - a quiet line under the mail's header says so and gives the way back: "Show original", and
 *     "Never translate <language>".
 *
 * The mail's text never leaves the computer: the translating is done here by the engine's own process.
 * What IS fetched, once per language, is that language's files (about 20–60 MB), from Mozilla, as Firefox
 * fetches them; the line says so while it happens.
 *
 * WHERE THE FILES COME FROM. Firefox learns of them from Mozilla's settings server, list and signature.
 * Thunderbird asks its own settings server instead, which has none of them, so by itself the translator
 * here finds no language at all ("Unable to retrieve the translation models"). `source()` below stands in:
 *   - the two lists (which languages, and for each file its size and SHA-256) are read from Mozilla's
 *     settings server over HTTPS (eumail.translate.lists), kept in <profile>/eumail-translate/ and read
 *     again at most once a day; with no network the kept list serves;
 *   - a file is fetched from Mozilla's file server (eumail.translate.files), used only if its size and
 *     SHA-256 are the list's, and kept in the same folder.
 * What Firefox checks and this does not: Mozilla's signature on the lists. Here the lists are trusted as
 * far as HTTPS to Mozilla's server goes. The files are data for the translator, which runs in the engine's
 * own closed process.
 * The source is handed to the translator through the one door it has for another source
 * (`TranslationsParent.applyTestingMocks`, with the real engine kept).
 * A release without that door: the line says the mail could not be translated, and why.
 *
 * eumail.translate = "auto" (default) | "ask" (the line offers, nothing is done until asked) | "off".
 * eumail.translate.never = languages never translated, comma-separated ("de,fr").
 * eumail's settings: "Mails in another language".
 *
 * It works wherever a mail is shown by Thunderbird's own page (about:message): the mail pane, a mail in
 * its own tab or window, and each mail of eumail's conversation view.
 */
export const P = { mode: "eumail.translate", never: "eumail.translate.never", files: "eumail.translate.files", lists: "eumail.translate.lists" };
const LISTS = "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/";   // Mozilla's settings server
const DAY = 24 * 3600 * 1000;
const FILES = "https://firefox-settings-attachments.cdn.mozilla.net/";   // Mozilla's file server for these lists
const ENGINE = "browser.translations.enable";   // Thunderbird's default is false; without it the engine's process is refused
const SAMPLE = 6000;                            // letters of the mail the language is told from
const FEW = 40;                                 // fewer letters than this: too little to tell a language

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  TranslationsParent: "resource://gre/actors/TranslationsParent.sys.mjs",
  Translator: "chrome://global/content/translations/Translator.mjs",
  TranslationsUtils: "chrome://global/content/translations/TranslationsUtils.mjs",
});

/* The language detector moved in Thunderbird 162 (resource://gre/modules/translations/ → moz-src:///toolkit/…); a
 * module that fails to load threw on every mail and nothing at all was shown (Jim, 2026-12-18: "not auto translated
 * and no translate mail option button visible anywhere"). Each place is tried, the newest first. */
const DETECTOR = ["moz-src:///toolkit/components/translations/LanguageDetector.sys.mjs",
                  "resource://gre/modules/translations/LanguageDetector.sys.mjs"];
let detector = null;
function languageDetector() {
  if (detector) return detector;
  const why = [];
  for (const url of DETECTOR) {
    try { detector = ChromeUtils.importESModule(url).LanguageDetector; if (detector) return detector; } catch (e) { why.push(url + ": " + (e && e.message || e)); }
  }
  throw new Error("the mail engine's language detector was not found (" + why.join("; ") + ")");
}

/** For the tests: stand-ins for the parts that would need Mozilla's language files. null = the real ones. */
export const hooks = { translator: null, detect: null, own: null, target: null };

export function mode() {
  let m = "auto";
  try { m = Services.prefs.getCharPref(P.mode, "auto"); } catch (e) {}
  return m == "ask" || m == "off" ? m : "auto";
}
export function setMode(m) {
  Services.prefs.setCharPref(P.mode, m);
  engineOn();
}
function never() {
  try { return Services.prefs.getCharPref(P.never, "").split(",").map(s => s.trim()).filter(Boolean); } catch (e) { return []; }
}
function setNever(list) { Services.prefs.setCharPref(P.never, [...new Set(list)].join(",")); }

/** The engine's switch follows ours (on the default branch: the person's own choice in about:config still wins). */
function engineOn() {
  try { if (mode() != "off") Services.prefs.getDefaultBranch("").setBoolPref(ENGINE, true); } catch (e) { console.error("eumail translate: engine switch", e); }
}
export function init() { engineOn(); }

// ── the language files ───────────────────────────────────────────────────────────────────────────────
const hex = buf => Array.from(new Uint8Array(buf), b => b.toString(16).padStart(2, "0")).join("");
function folder() { return PathUtils.join(PathUtils.profileDir, "eumail-translate"); }
function kept(record) { return PathUtils.join(folder(), String(record.id).replace(/[^\w.-]/g, "_") + "-" + String(record.attachment.hash).slice(0, 16)); }
async function good(bytes, record) {
  if (bytes.byteLength != record.attachment.size) return false;
  return hex(await crypto.subtle.digest("SHA-256", bytes)) == record.attachment.hash;
}

/**
 * A source of one of the translator's two lists ("translations-models-v2", "translations-wasm-v2"), shaped as the
 * translator expects a settings client: the records, and each record's file.
 */
export function source(name) {
  let records = null, readAt = 0;
  const listsBase = () => { let b = LISTS; try { b = Services.prefs.getCharPref(P.lists, LISTS) || LISTS; } catch (e) {} return b.endsWith("/") ? b : b + "/"; };
  const listFile = () => PathUtils.join(folder(), name + ".json");
  const read = async () => {
    if (records && Date.now() - readAt < DAY) return records;
    let keptList = null;
    try { keptList = JSON.parse(await IOUtils.readUTF8(listFile())); } catch (e) {}
    if (keptList && Array.isArray(keptList.data) && Date.now() - keptList.at < DAY) { records = keptList.data; readAt = keptList.at; return records; }
    try {
      const answer = await fetch(listsBase() + name + "/records", { credentials: "omit", cache: "no-store" });
      if (!answer.ok) throw new Error("the list of languages could not be read (" + answer.status + ")");
      const data = (await answer.json()).data;
      if (!Array.isArray(data)) throw new Error("the list of languages was not a list");
      records = data; readAt = Date.now();
      await IOUtils.makeDirectory(folder(), { ignoreExisting: true });
      await IOUtils.writeUTF8(listFile(), JSON.stringify({ at: readAt, data }), { tmpPath: listFile() + ".part" });
    } catch (e) {
      if (!keptList || !Array.isArray(keptList.data)) throw e;
      records = keptList.data; readAt = Date.now() - DAY + 3600 * 1000;   // the kept list serves; asked again in an hour
    }
    return records;
  };
  const base = () => { let b = FILES; try { b = Services.prefs.getCharPref(P.files, FILES) || FILES; } catch (e) {} return b.endsWith("/") ? b : b + "/"; };
  const attachments = {
    async isDownloaded(record) { try { return await IOUtils.exists(kept(record)); } catch (e) { return false; } },
    async deleteDownloaded(record) { try { await IOUtils.remove(kept(record), { ignoreAbsent: true }); } catch (e) {} },
    async download(record) {
      const path = kept(record);
      if (await IOUtils.exists(path)) {
        const have = (await IOUtils.read(path)).buffer;
        if (await good(have, record)) return { buffer: have, record, _source: "cache_match" };
        await IOUtils.remove(path, { ignoreAbsent: true });   // damaged on disk: fetched again
      }
      const url = base() + record.attachment.location;
      const answer = await fetch(url, { credentials: "omit", cache: "no-store" });
      if (!answer.ok) throw new Error("the file for this language could not be fetched (" + answer.status + ")");
      const bytes = await answer.arrayBuffer();
      if (!(await good(bytes, record))) throw new Error("a fetched language file was not the one Mozilla lists; it was not used");
      await IOUtils.makeDirectory(folder(), { ignoreExisting: true });
      await IOUtils.write(path, new Uint8Array(bytes), { tmpPath: path + ".part" });
      return { buffer: bytes, record, _source: "remote_match" };
    },
  };
  return {
    collectionName: name,
    on() {}, off() {},
    async get(options = {}) {
      const filters = options.filters || {};
      return (await read()).filter(r => Object.keys(filters).every(k => r[k] === filters[k]));
    },
    attachments,
  };
}

let sourced = false;
/** Hand the translator our file source (once). False when this release has no door for one. */
function useSource() {
  if (sourced) return true;
  if (typeof lazy.TranslationsParent.applyTestingMocks != "function") return false;
  lazy.TranslationsParent.applyTestingMocks({ useMockedTranslator: false, translationModelsRemoteClient: source(lazy.TranslationsUtils.translationsModelsCollectionName || "translations-models-v2"),
    translationsWasmRemoteClient: source(lazy.TranslationsUtils.translationsWasmCollectionName || "translations-wasm-v2") });
  sourced = true;
  return true;
}

const same = (a, b) => !!a && !!b && a.split("-")[0].toLowerCase() == b.split("-")[0].toLowerCase();

export function nameOf(tag) {
  try { return new Intl.DisplayNames([Services.locale.appLocaleAsBCP47], { type: "language" }).of(tag) || tag; } catch (e) { return tag; }
}

/** The person's languages, most wanted first. */
function ownLanguages() {
  if (hooks.own) return hooks.own();
  return lazy.TranslationsParent.getPreferredLanguages();
}

/**
 * What to do with a mail whose words are `text`: null (leave it), or { from, to }.
 * Pure but for the engine's lists, so the tests can ask it directly.
 */
export async function plan(text, asked = false) {
  const words = (text || "").replace(/\s+/g, " ").trim();
  if (words.length < FEW) return null;
  const found = hooks.detect ? await hooks.detect(words) : await languageDetector().detectLanguage(words.slice(0, SAMPLE));
  if (!found || !found.language || found.language == "un" || (!found.confident && !asked)) return null;
  const lang = found.language;
  // asked by the person (the mail's menu): even a language of their own, or one they said never to
  if (!asked && ownLanguages().some(o => same(o, lang))) return null;
  if (!asked && never().some(n => same(n, lang))) return null;
  let from = lang, to = null;
  if (hooks.target) to = await hooks.target(lang);
  else {
    if (!useSource()) return null;
    from = await lazy.TranslationsParent.findCompatibleSourceLangTag(lang);
    if (from) to = await lazy.TranslationsParent.getTopPreferredSupportedToLang({ excludeLangTags: [from] });
  }
  if (!from || !to || same(from, to)) return asked ? { from: lang, to: null } : null;
  return { from, to };
}

async function translatorFor(from, to) {
  if (hooks.translator) return hooks.translator(from, to);
  if (!useSource()) throw new Error("this release of the mail engine has no way to give the translator its languages");
  if (!lazy.TranslationsParent.getIsTranslationsEngineSupported()) throw new Error("this computer's processor cannot run the translator");
  return lazy.Translator.create({
    languagePair: { sourceLanguage: from, targetLanguage: to },
    allowSameLanguage: false,
    requestTranslationsPort: pair => lazy.TranslationsParent.requestTranslationsPort(pair),
  });
}

const SKIP = new Set(["SCRIPT", "STYLE", "CODE", "TEXTAREA", "NOSCRIPT", "TITLE", "HEAD"]);

/**
 * The pieces of a mail to translate: every element that holds words of its own (and with it, what is inside
 * it), outermost first, none inside another. A plain-text mail is one <pre>; its paragraphs go one by one,
 * so its blank lines stay where they are.
 */
export function pieces(body) {
  const out = [];
  const walk = node => {
    for (const child of node.children) {
      if (SKIP.has(child.nodeName.toUpperCase())) continue;
      // Thunderbird's own header block inside the mail (kept for printing) is not the mail's text; nor is what the mail does not show
      if (/(^|\s)(moz-header-part\d|moz-main-header)(\s|$)/.test(child.getAttribute("class") || "")) continue;
      try { if (child.ownerGlobal.getComputedStyle(child).display == "none") continue; } catch (e) {}
      const own = Array.from(child.childNodes).some(n => n.nodeType == 3 && n.nodeValue.trim().length > 1);
      if (own) out.push(child); else walk(child);
    }
  };
  if (Array.from(body.childNodes).some(n => n.nodeType == 3 && n.nodeValue.trim().length > 1)) out.push(body); else walk(body);
  return out;
}

async function translatePiece(translator, piece) {
  const pre = piece.nodeName.toUpperCase() == "PRE";
  if (!pre) {
    const html = await translator.translate(piece.innerHTML, true);
    return html == null ? null : html;
  }
  // a plain-text mail: paragraph by paragraph, the blank lines between them kept as they were
  const parts = piece.innerHTML.split(/(\n[ \t]*\n\s*)/);
  for (let i = 0; i < parts.length; i += 2) {
    if (parts[i].trim().length < 2) continue;
    const t = await translator.translate(parts[i].replace(/\s*\n\s*/g, " "), true);
    if (t == null) return null;
    parts[i] = t;
  }
  return parts.join("");
}

// ── asked by the family (eumessages' messages, through the door: layer/extension/translate) ────────────
const WAIT = 5000;             // the door answers within its few seconds; "busy" = ask again, the work goes on
const KEEP = 32;
const answers = new Map();     // text → { end, value }: a caller who was told "busy" finds it here

const escape = s => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
const unescape = s => s.replace(/<[^>]*>/g, "").replace(/&lt;/gi, "<").replace(/&gt;/gi, ">").replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&nbsp;/g, " ").replace(/&amp;/gi, "&");

async function translateLines(text, from, to) {
  const translator = await translatorFor(from, to);
  const out = [];
  for (const line of text.split("\n")) {
    const got = line.trim() ? await translator.translate(escape(line.trim()), true) : "";
    if (got == null) throw new Error("the translator stopped");
    out.push(unescape(got));
  }
  return out.join("\n");
}

/**
 * `text`, a message in another family app, by the rules a mail here goes by: the same choice (translate, ask, off),
 * the same languages, the same files. Its language is told from `sample` (it and its sender's others: one message is
 * often too short). `asked`: the person pressed Translate. Nothing of it is kept on disk here.
 */
export async function ask(text, sample, asked) {
  if (mode() == "off" || !text.trim()) return { state: "none" };
  let found = null;
  try { found = await plan(sample || text); }
  catch (e) { console.error("eumail translate: telling a message's language", e); return asked ? { state: "failed", why: String(e && e.message || e).slice(0, 200) } : { state: "none" }; }
  if (!found) return { state: "none" };
  const said = { from: found.from, to: found.to, fromName: nameOf(found.from), toName: nameOf(found.to) };
  if (mode() == "ask" && !asked) return { state: "offer", ...said };
  let work = answers.get(text);
  if (!work) {
    work = { end: null };
    work.value = translateLines(text, found.from, found.to)
      .then(t => { work.end = { state: "done", text: t }; }, e => { console.error("eumail translate: a message", e); work.end = { state: "failed", why: String(e && e.message || e).slice(0, 200) }; });
    answers.set(text, work);
    if (answers.size > KEEP) answers.delete(answers.keys().next().value);
  }
  const { setTimeout } = ChromeUtils.importESModule("resource://gre/modules/Timer.sys.mjs");
  await Promise.race([work.value, new Promise(r => setTimeout(r, WAIT))]);
  if (!work.end) return { state: "busy", ...said };
  if (work.end.state != "done") answers.delete(text);   // asked again, it is tried again
  return { ...work.end, ...said };
}

/** "Never translate German", said in another family app: the one list, eumail's. */
export function neverFrom(language) { if (language) setNever(never().concat(language.split("-")[0])); }

/** One mail page (about:message). */
export function attach(win) {
  const doc = win.document;
  if (doc.getElementById("eumailTranslate")) return;
  const header = doc.getElementById("messageHeader");
  if (!header || typeof win.getMessagePaneBrowser != "function") return;
  const H = "http://www.w3.org/1999/xhtml";
  const make = (tag, cls, text) => { const e = doc.createElementNS(H, tag); if (cls) e.setAttribute("class", cls); if (text) e.textContent = text; return e; };
  const line = make("div", "eumail-translate"); line.id = "eumailTranslate"; line.hidden = true;
  const words = make("span", "eumail-translate-text");
  const act = make("button", "button button-flat eumail-translate-act"); act.type = "button";
  const stop = make("button", "button button-flat eumail-translate-never"); stop.type = "button";
  line.append(words, act, stop);
  header.appendChild(line);

  // the state of the mail now shown; a newer mail (or a newer ask) makes every older step stop
  let turn = 0, state = null;
  const say = (text, button, neverFor) => {
    words.textContent = text;
    act.textContent = button || ""; act.hidden = !button;
    stop.textContent = neverFor ? "Never translate " + nameOf(neverFor) : ""; stop.hidden = !neverFor;
    line.hidden = false;
  };
  const body = () => { try { return win.getMessagePaneBrowser().contentDocument?.body || null; } catch (e) { return null; } };

  const translate = async () => {
    const s = state, mine = turn;
    if (!s) return;
    s.shown = "busy";
    let fetching = false;
    try { if (!hooks.translator) fetching = !(await lazy.TranslationsParent.hasAllFilesForLanguage(s.from)); } catch (e) {}
    if (mine != turn) return;
    say("Translating from " + nameOf(s.from) + "…" + (fetching ? " This language's files are fetched from Mozilla once; the mail stays on this computer." : ""), null, null);
    try {
      const translator = await translatorFor(s.from, s.to);
      if (mine != turn) return;
      const list = pieces(s.body);
      for (const piece of list) {
        const html = await translatePiece(translator, piece);
        if (mine != turn) return;
        if (html == null) continue;
        if (!s.original.has(piece)) s.original.set(piece, piece.innerHTML);
        s.translated.set(piece, html);
        piece.innerHTML = html;
      }
      s.shown = "translated";
      say("Translated from " + nameOf(s.from) + " on this computer.", "Show original", s.from);
    } catch (e) {
      if (mine != turn) return;
      console.error("eumail translate", e);
      for (const [piece, html] of s.original) piece.innerHTML = html;
      s.translated.clear(); s.shown = "failed";
      say("This mail is in " + nameOf(s.from) + ". It could not be translated (" + String(e && e.message || e).slice(0, 140) + ").", "Try again", s.from);
    }
  };

  act.addEventListener("click", () => {
    const s = state;
    if (!s) return;
    if (s.shown == "translated") {
      for (const [piece, html] of s.original) piece.innerHTML = html;
      s.shown = "original";
      say("This mail is in " + nameOf(s.from) + ".", "Show translation", s.from);
    } else if (s.shown == "original" && s.translated.size) {
      for (const [piece, html] of s.translated) piece.innerHTML = html;
      s.shown = "translated";
      say("Translated from " + nameOf(s.from) + " on this computer.", "Show original", s.from);
    } else if (s.shown != "busy") translate();
  });
  stop.addEventListener("click", () => {
    const s = state;
    if (!s) return;
    turn++;
    for (const [piece, html] of s.original) piece.innerHTML = html;
    setNever(never().concat(s.from.split("-")[0]));
    state = null; line.hidden = true;
  });

  const consider = async () => {
    const mine = ++turn;
    state = null; line.hidden = true;
    if (mode() == "off") return;
    const b = body();
    if (!b) return;
    let found = null;
    try { found = await plan(b.innerText || b.textContent || ""); } catch (e) { console.error("eumail translate: telling the language", e); }
    if (mine != turn || !found || body() != b) return;
    state = { from: found.from, to: found.to, body: b, original: new Map(), translated: new Map(), shown: "original" };
    if (mode() == "auto") translate();
    else say("This mail is in " + nameOf(found.from) + ".", "Translate to " + nameOf(found.to), found.from);
  };
  // "Translate this mail" on the mail's own menu: always there while a mail is shown, whatever its language, so the
  // translator is never out of reach; when it cannot be done, the line says why instead of nothing happening.
  const ask = async () => {
    const mine = ++turn;
    const b = body();
    if (!b) return;
    say("Telling this mail's language…", null, null);
    let found = null;
    try { found = await plan(b.innerText || b.textContent || "", true); }
    catch (e) { if (mine == turn) say("This mail could not be translated (" + String(e && e.message || e).slice(0, 160) + ").", null, null); return; }
    if (mine != turn || body() != b) return;
    if (!found) { say("There are too few words in this mail to tell its language.", null, null); return; }
    if (!found.to) { say("This mail is in " + nameOf(found.from) + ", which the translator here cannot translate into your languages.", null, null); return; }
    state = { from: found.from, to: found.to, body: b, original: new Map(), translated: new Map(), shown: "original" };
    translate();
  };
  const ctx = doc.getElementById("mailContext");
  if (ctx && !doc.getElementById("eumailTranslateItem")) {
    const item = doc.createXULElement("menuitem");
    item.id = "eumailTranslateItem";
    ctx.appendChild(item);
    ctx.addEventListener("popupshowing", e => {
      if (e.target != ctx) return;
      const s = state;
      item.hidden = !body() || !win.gMessage;
      item.setAttribute("label", s && s.shown == "translated" ? "Show the original" : s && s.shown == "busy" ? "Translating…" : "Translate this mail");
      item.disabled = !!(s && s.shown == "busy");
    });
    item.addEventListener("command", () => {
      const s = state;
      if (s && (s.shown == "translated" || (s.shown == "original" && s.translated.size))) act.click();
      else ask();
    });
  }
  win.addEventListener("MsgLoaded", () => { consider(); });
  win.eumailTranslate = { consider, ask, line, state: () => state };   // for the tests
  if (win.gMessage && body()) consider();
}
