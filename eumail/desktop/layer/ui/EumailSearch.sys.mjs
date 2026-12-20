/* eumail's search (Jim, 2026-12-02: "eumail in browser tab opens new tabs so much, like every search, every click on
 * a search, new tab new tab new tab. shouldnt be. only if requested. do it in same tab. and search was surprisingly bad
 * in quality … i searched a (common) name from a recent email to find it and was a total mess in results … search
 * preview would be cool or suggestions and people etc like gmail does"). docs/EUMAIL.md §12.
 *
 * WHY THUNDERBIRD'S SEARCH FOUND THE WRONG MAILS (measured on a made-up mailbox, §12.1). Its search box asks its index
 * (Gloda) and its results tab orders by "relevance": points for where the words were found (subject 20, sender 16,
 * recipients 12, text 4, +1 per extra mention in the text), the date only breaking exact ties. A short mail from the
 * person last week (sender + one mention: ~20) sank under every old long thread quoting their name (24-30) and every
 * newsletter with the name in its subject. Worse, the index never holds the names of the people in Cc (it writes the
 * To names only, and the word "undefined" for every address with no address-book card), and words under three
 * letters ("Al", "Li", "Bo") are dropped from the question.
 *
 * WHAT EUMAIL DOES. The same index, asked with our own questions on its own connection (nothing rebuilt, nothing
 * written): the people first (the index's contacts and addresses: To, Cc and From alike, through its "involves"
 * records), then the words; each mail scored: the person as sender 60, as recipient 56, the words as a whole in the
 * subject +25, in the text +8 (+2 once the person is found), the exact phrase +12, and recency (40 points halving every
 * 90 days); mails grouped into
 * conversations. Results are Thunderbird's own mail list in the tab the person is in (a "synthetic view", as its own
 * "open as list"), so selecting, deleting, archiving, keys and the conversation view are Thunderbird's and eumail's as
 * for any folder; newest first, or best match. Each row shows who is in the conversation, the words found marked, and
 * the line they were found in.
 *
 * AS YOU TYPE: under the search box, the people who match (address, how many mails), the best mails (sender, subject,
 * the line, date), and "Search all mail for …". Arrow keys, Enter, Escape; a click; a middle click or Ctrl+click for a
 * new tab.
 *
 * IN PLACE, A TAB ONLY WHEN ASKED (eumail.inPlace, default true; the settings page): a search, a person, a mail picked from the
 * suggestions, "Open message in conversation", Thunderbird's search from the address book or the quick filter, a
 * double click or Enter on a mail — all in the tab the person is in. A mail opened by double click or Enter fills the
 * tab's mail area (the list steps aside) until Back, Esc or ✕. Back / Forward (Thunderbird's own commands, which the
 * holder's buttons drive when eumail is lent: docs/SHARED_TABS.md §18) go through these steps first, then through
 * Thunderbird's own (the mails shown before). A new tab only for a
 * middle click, Ctrl (or ⌘) with a click or Enter, Alt+Enter in the search box, and Thunderbird's own "Open in New Tab"
 * menu entries. The same lent or in its own window.
 *
 * Turned off (eumail.search false): Thunderbird's own suggestions and results tab, as before.
 */
const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  MailServices: "resource:///modules/MailServices.sys.mjs",
  Gloda: "resource:///modules/gloda/GlodaPublic.sys.mjs",
  GlodaDatastore: "resource:///modules/gloda/GlodaDatastore.sys.mjs",
});

export const P = {
  on: "eumail.search",               // false: Thunderbird's own search box (its suggestions, its results tab)
  inPlace: "eumail.inPlace",         // false: Thunderbird's tabs for searches and opened mails, as before
  order: "eumail.search.order",      // "newest" | "best"
};
let H = null;   // { el, pref, report, threadsMode }
export function setup(helpers) {
  H = helpers;
  const d = Services.prefs.getDefaultBranch("");
  d.setBoolPref(P.on, true);
  d.setBoolPref(P.inPlace, true);
  d.setCharPref(P.order, "best");   // best match by default (2026-12-02): it already weighs recency, and Newest put newsletters naming a common first name above the person
}
const on = () => H.pref(P.on, true);
const inPlace = () => H.pref(P.inPlace, true);
const order = () => (Services.prefs.getCharPref(P.order, "best") == "newest" ? "newest" : "best");
const F = Ci.nsMsgFolderFlags;

// ── the index: Gloda's database, asked on its own connection ─────────────────────────────────────────────────────
function conn() {
  try { const c = lazy.GlodaDatastore.asyncConnection; return c && c.connectionReady ? c : null; } catch (e) { return null; }
}
/** Rows of [text] as plain objects of [cols]; [binds] by position. Read only. */
function sql(text, binds, cols) {
  const c = conn();
  if (!c) return Promise.resolve([]);
  return new Promise((resolve, reject) => {
    let st;
    try { st = c.createAsyncStatement(text); } catch (e) { reject(new Error(e + " — " + c.lastErrorString)); return; }
    (binds || []).forEach((v, i) => st.bindByIndex(i, v));
    const rows = [];
    st.executeAsync({
      handleResult(rs) { for (let r = rs.getNextRow(); r; r = rs.getNextRow()) { const o = {}; for (const k of cols) o[k] = r.getResultByName(k); rows.push(o); } },
      handleError(e) { reject(new Error(e.message)); },
      handleCompletion() { try { st.finalize(); } catch (e) {} resolve(rows); },
    });
  });
}
let attrIds = null;
async function attrs() {
  if (attrIds) return attrIds;
  const rows = await sql("SELECT id, name FROM attributeDefinitions WHERE extensionName = 'built-in' AND name IN ('involves', 'from', 'to', 'cc')", [], ["id", "name"]);
  const o = {};
  for (const r of rows) o[r.name] = r.id;
  if (o.involves) attrIds = o;
  return o;
}
const ints = list => [...new Set(list)].filter(Number.isInteger).join(",");
function myIdentityIds() { try { return new Set(Object.keys(lazy.Gloda.myIdentities).map(Number)); } catch (e) { return new Set(); } }
function myAddresses() {
  const s = new Set();
  try { for (const i of lazy.MailServices.accounts.allIdentities) if (i.email) s.add(i.email.toLowerCase()); } catch (e) {}
  return s;
}

// ── the words ─────────────────────────────────────────────────────────────────────────────────────────────────────
/** The words of a question: "quoted phrases" kept whole, the rest one word each, lower case. */
export function words(text) {
  const out = [];
  const re = /"([^"]*)"?|(\S+)/g;
  let m;
  while ((m = re.exec(String(text || "")))) {
    const w = (m[1] !== undefined ? m[1] : m[2]).toLowerCase().replace(/[*():^]/g, " ").replace(/\s+/g, " ").trim();
    if (w) out.push(w);
  }
  return out;
}
const cjk = s => s.length <= 2 && [...s].every(c => c.charCodeAt(0) >= 0x2000);
/** Words the index does not hold: it keeps none of one or two letters or figures ("Le", "Bo", "42"), so asking it for one
 *  finds nothing. They are left out of its question and looked for in the mails it gives (ftsRows). Never all of the words. */
const tiny = w => /^[\p{Script=Latin}\p{N}]{1,2}$/u.test(w);
function shortWords(ws, prefixLast) {
  const out = ws.filter((w, i) => tiny(w) && !(prefixLast && i == ws.length - 1));
  return out.length < ws.length ? out : [];
}
/** The index's question for [ws]: each word or phrase quoted (the index's own tokenizer splits it as it split the
 *  mails), the last one a prefix while typing. Every word must be there (AND). */
export function ftsQuery(ws, prefixLast) {
  const parts = [], short = shortWords(ws, prefixLast);
  ws.forEach((w, i) => {
    const clean = w.replace(/"/g, " ").trim();
    if (!clean || short.includes(w)) return;
    if (cjk(clean) && clean.length == 1) parts.push(clean + "*");
    else if (prefixLast && i == ws.length - 1 && /^[\p{L}\p{N}]+$/u.test(clean)) parts.push(clean + "*");
    else parts.push('"' + clean + '"');
  });
  return parts.join(" ");
}
/** Lower case without accents: "zoe" finds Zoë, "muller" Müller. */
const fold = s => String(s || "").toLowerCase().normalize("NFD").replace(/\p{M}+/gu, "")
  .replace(/[øłđßæœ]/g, c => ({ "ø": "o", "ł": "l", "đ": "d", "ß": "ss", "æ": "ae", "œ": "oe" })[c]);
const parts = s => fold(s).split(/[^\p{L}\p{N}]+/u).filter(Boolean);
/** Does a person (every name they go by, address) answer every word? 2 = each word whole, 1 = some only as the start of a word. */
function personMatch(names, addr, ws, prefix) {
  const hay = names.concat(addr).flatMap(parts);
  const whole = names.concat(addr).map(fold).join("\n");
  let exact = true;
  for (const w of ws) {
    if (w.includes(" ")) { if (!whole.includes(fold(w))) return 0; continue; }
    for (const p of parts(w)) {
      if (hay.includes(p)) continue;
      if (hay.some(h => h.startsWith(p)) && (prefix || p.length >= 3)) { exact = false; continue; }
      return 0;
    }
  }
  return exact ? 2 : 1;
}

/** An address no one reads: "noreply@", "messages-noreply@", "notifications@"… Such a sender writes under a new name each
 *  time (a booking site: every property), so it is no person: suggested after everyone else however many its mails, and a
 *  search for one of its names does not bring the mails of all the others (Jim, 2026-12-17). */
export function noReply(addr) {
  const ws = parts(String(addr).split("@")[0]), run = ws.join("");
  return /noreply|donotreply|dontreply|notreply|nichtantworten|nepasrepondre/.test(run) ||
    ws.some(w => /^(mailer|daemon|postmaster|bounces?|notifications?|notify|automated|automailer)$/.test(w));
}

// ── who ───────────────────────────────────────────────────────────────────────────────────────────────────────────
// EVERY NAME AN ADDRESS GOES BY (Jim, 2026-12-17: "the search of the first name just ignored it entirely", the fourth
// time he asked for this). The index names an address ONCE, from the first mail it ever saw with it, and never again:
// an address first seen as "jdoe", or with no name, was not found by "Jane" however many mails since say "Doe, Jane".
// So the names are read from the mails themselves (the index keeps every From and To line), and from the address books.
const seen = new Map();   // address -> Map(name -> newest date, µs)
function sawName(addr, name, date) {
  addr = String(addr).trim().toLowerCase();
  name = String(name || "").replace(/["\\]/g, "").replace(/^[\s,;']+|[\s,;']+$/g, "").replace(/\s+/g, " ");
  if (!addr.includes("@") || !name || name.toLowerCase() == addr) return;
  if (!seen.has(addr)) seen.set(addr, new Map());
  const m = seen.get(addr);
  if (!(m.get(name) >= date)) m.set(name, date);
}
/** The names and addresses of a From or To line as the index keeps it (decoded, so `Doe, Jane <j@x>` may have lost its
 *  quotes): what stands before each <address>, less any bare address in front of it. */
export function namesIn(line) {
  const out = [];
  for (const m of String(line || "").matchAll(/((?:"(?:[^"\\]|\\.)*"|[^<>"])*)<([^<>\s]+@[^<>\s]+)>/g)) {
    const quoted = /"((?:[^"\\]|\\.)*)"\s*$/.exec(m[1]);
    out.push({ addr: m[2], name: quoted ? quoted[1] : m[1].split(/[,;]/).filter(x => x.trim() && !x.includes("@")).map(x => x.trim()).join(", ") });
  }
  return out;
}
const asked = new Map();   // the words asked of the mails -> when (ms): the same letters are not read twice in a row
async function learnNames(ws, prefix) {
  const ps = ws.flatMap(parts);
  if (!ps.some(p => p.length >= 2)) return;   // one letter: half the mailbox
  const key = ps.join(" ") + (prefix ? "*" : "");
  if (Date.now() - (asked.get(key) || 0) < 120000) return;
  // the accents as typed and without: the index keeps some and folds others
  const all = ws.flatMap(w => w.toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(Boolean)), gone = shortWords(all, prefix);
  const raw = all.filter((w, i) => !gone.includes(w) || (prefix && i == all.length - 1));
  const q = col => raw.map((p, i) => `${col}:${p}${prefix && i == raw.length - 1 ? "*" : ""}`).join(" ");
  const read = async (col, limit) => {
    const rows = await sql(`SELECT t.${col} AS line, max(x.date) AS date FROM (SELECT m.id AS id, m.date AS date FROM messages m
      WHERE m.id IN (SELECT docid FROM messagesText WHERE messagesText MATCH ?1) AND ${LIVE} ORDER BY m.date DESC LIMIT ${limit}) x
      JOIN messagesText t ON t.docid = x.id GROUP BY t.${col}`, [q(col)], ["line", "date"]);
    for (const r of rows) for (const n of namesIn(r.line)) sawName(n.addr, n.name, r.date);
  };
  await Promise.all([read("author", 10000), read("recipients", 3000)]);
  if (asked.size > 300) asked.clear();
  asked.set(key, Date.now());
}
let book = { at: 0, names: new Map() };
function bookNames() {
  if (Date.now() - book.at < 60000) return book.names;
  const names = new Map();
  try {
    for (const dir of lazy.MailServices.ab.directories) {
      if (dir.isRemote) continue;
      for (const card of dir.childCards) if (!card.isMailList && card.displayName) for (const e of card.emailAddresses || [card.primaryEmail]) if (e) names.set(e.toLowerCase(), card.displayName);
    }
  } catch (e) { H.report("address book names", e); }
  book = { at: Date.now(), names };
  return names;
}
// The index's addresses, all of them, kept while eumail runs and read again when there are new ones. Asking the database
// per letter needed a limit, and what the limit left out was chance.
let dir = { mark: "", at: 0, rows: [] };
async function directory() {
  const [m] = await sql("SELECT count(*) || '-' || max(id) AS mark FROM identities", [], ["mark"]);
  if (m && (m.mark != dir.mark || Date.now() - dir.at > 600000))
    dir = { mark: m.mark, at: Date.now(), rows: await sql("SELECT i.id AS id, i.value AS addr, c.name AS name FROM identities i JOIN contacts c ON c.id = i.contactID WHERE i.kind = 'email'", [], ["id", "addr", "name"]) };
  return dir.rows;
}
/** The people of the index (an address each) who answer [ws]: [{id, addr, name, exact}], under the name the person's own
 *  card gives them, else the one their newest mail does. The person's own addresses are left out. */
async function findPeople(ws, prefix) {
  if (!ws.length) return [];
  const [rows] = await Promise.all([directory(), learnNames(ws, prefix).catch(e => H.report("names in the mails", e))]);
  const mine = myIdentityIds(), myAddr = myAddresses(), cards = bookNames(), out = [];
  for (const r of rows) {
    const addr = String(r.addr).toLowerCase();
    if (mine.has(r.id) || myAddr.has(addr)) continue;
    const own = r.name && r.name.toLowerCase() != addr ? r.name : "";
    const said = [...(seen.get(addr) || [])].sort((a, b) => b[1] - a[1]).map(x => x[0]);
    const names = [cards.get(addr), ...said, own].filter(Boolean);
    const m = personMatch(names, r.addr, ws, prefix);
    if (!m) continue;
    // (of the many names of a noreply address, the one that was asked for)
    const auto = noReply(addr), name = auto && names.find(n => personMatch([n], "", ws, prefix)) || names[0] || "";
    out.push({ id: r.id, addr: r.addr, name, exact: m == 2, auto });
  }
  return out;
}
/** How many of the people found are counted and looked for (whole names first). */
const COUNTED = 3000;
/** For each person: how many mails, the newest one's date (µs). */
async function peopleCounts(ids) {
  const A = await attrs();
  if (!ids.length || !A.involves) return new Map();
  const rows = await sql(`SELECT a.value AS id, count(*) AS n, max(m.date) AS last FROM messageAttributes a JOIN messages m ON m.id = a.messageID
    WHERE a.attributeID = ${A.involves} AND a.value IN (${ints(ids)}) AND m.deleted = 0 AND m.folderID IS NOT NULL GROUP BY a.value`, [], ["id", "n", "last"]);
  return new Map(rows.map(r => [r.id, r]));
}

// ── which mails ───────────────────────────────────────────────────────────────────────────────────────────────────
const COLS = ["id", "date", "conv", "mid", "fid", "mkey"];
const MSG = "m.id AS id, m.date AS date, m.conversationID AS conv, m.headerMessageID AS mid, m.folderID AS fid, m.messageKey AS mkey";
const LIVE = "m.deleted = 0 AND m.folderID IS NOT NULL AND m.messageKey IS NOT NULL";
/** matchinfo's default blob (FTS3 "pcx"): [phrases, columns, then per phrase per column: hits here, hits all, docs]. */
function matchInfo(blob) {
  if (!blob) return null;
  const b = blob instanceof Uint8Array ? blob : Uint8Array.from(blob);
  const u = new Uint32Array(b.buffer, b.byteOffset, Math.floor(b.byteLength / 4));
  const np = u[0], nc = u[1], hit = [];
  for (let p = 0; p < np; p++) { const row = []; for (let c = 0; c < nc; c++) row.push(u[2 + (p * nc + c) * 3]); hit.push(row); }
  return hit;   // hit[phrase][column]: how often in this mail
}
const COL = { body: 0, subject: 1, attachments: 2, author: 3, recipients: 4 };
/** The mails that answer [ws]: the people's (as sender, recipient, Cc) and the words' (anywhere), each once. */
async function candidates(ws, { prefix = false, limit = 5000, people = null } = {}) {
  const A = await attrs();
  const q = ftsQuery(ws, prefix);
  const who = people || await findPeople(ws, prefix);
  const pids = who.filter(p => !p.auto).slice(0, COUNTED).map(p => p.id);   // (a noreply's mails: by their words alone)
  const [fts, ppl, phrase] = await Promise.all([
    q ? ftsRows(q, limit, shortWords(ws, prefix)) : [],
    pids.length && A.involves ? sql(`SELECT ${MSG}, m.jsonAttributes AS j FROM messageAttributes a JOIN messages m ON m.id = a.messageID
      WHERE a.attributeID = ${A.involves} AND a.value IN (${ints(pids)}) AND ${LIVE} ORDER BY m.date DESC LIMIT ${limit}`, [], COLS.concat("j")) : [],
    ws.length > 1 && !prefix ? sql(`SELECT docid AS id FROM messagesText WHERE messagesText MATCH ?1`, ['"' + ws.join(" ").replace(/"/g, " ") + '"'], ["id"]) : [],
  ]);
  const byId = new Map();
  for (const r of fts) { r.hits = matchInfo(r.mi); delete r.mi; byId.set(r.id, r); }
  const pset = new Set(pids);
  for (const r of ppl) {
    let j = {};
    try { j = JSON.parse(r.j || "{}"); } catch (e) {}
    const o = byId.get(r.id) || r;
    if (A.from && pset.has(j[A.from])) o.fromPerson = true;
    else o.toPerson = true;
    delete o.j;
    byId.set(r.id, o);
  }
  const ph = new Set(phrase.map(r => r.id));
  for (const [id, r] of byId) if (ph.has(id)) r.phrase = true;
  return { rows: [...byId.values()], people: who };
}

/** The mails whose words answer [q], newest first, each with where the words were found. (Two questions: asked as one
 *  JOIN, SQLite walks the full-text table once per mail — 0.5 s for a common word, against 10 ms this way.) */
async function ftsRows(q, limit, short = []) {
  let rows = await sql(`SELECT ${MSG} FROM messages m WHERE m.id IN (SELECT docid FROM messagesText WHERE messagesText MATCH ?1)
    AND ${LIVE} ORDER BY m.date DESC LIMIT ${limit}`, [q], COLS);
  if (rows.length && short.length) {
    // the short words: whole words of the sender, the recipients, the subject or the text
    const has = new Set();
    for (const r of await sql(`SELECT docid AS id, author || ' ' || coalesce(recipients, '') || ' ' || coalesce(subject, '') || ' ' || coalesce(body, '') AS t FROM messagesText
      WHERE docid IN (${ints(rows.map(r => r.id))}) AND ${short.map((w, i) => `t LIKE ?${i + 1}`).join(" AND ")}`, short.map(w => "%" + w + "%"), ["id", "t"])) {
      const ws = new Set(parts(r.t));
      if (short.every(w => ws.has(fold(w)))) has.add(r.id);
    }
    rows = rows.filter(r => has.has(r.id));
  }
  if (!rows.length) return rows;
  const mi = await sql(`SELECT docid AS id, matchinfo(messagesText) AS mi FROM messagesText WHERE messagesText MATCH ?1 AND docid IN (${ints(rows.map(r => r.id))})`, [q], ["id", "mi"]);
  const by = new Map(mi.map(r => [r.id, r.mi]));
  for (const r of rows) r.mi = by.get(r.id) || null;
  return rows;
}

/** How well a mail answers (higher is better). [now] in ms. */
export function score(r, now = Date.now()) {
  let s = 0;
  if (r.fromPerson) s = 60;
  else if (r.toPerson) s = 56;
  const person = s > 0, h = r.hits;
  if (h && h.length) {
    const all = c => h.every(p => p[c] > 0), any = c => h.some(p => p[c] > 0);
    if (all(COL.author)) s = Math.max(s, 55);
    if (all(COL.recipients)) s = Math.max(s, 45);
    if (all(COL.subject)) s += 25; else if (any(COL.subject)) s += 8;
    if (all(COL.attachments)) s += 12;
    // the text counts little once the person is found: their name in quoted headers and signatures says nothing more
    if (person) s += all(COL.body) ? 2 : 0;
    else if (all(COL.body)) s += 8 + Math.min(4, Math.floor(h.reduce((n, p) => n + p[COL.body], 0) / 4));
    else if (any(COL.body)) s += 2;
  }
  if (r.phrase && !person) s += 12;
  const days = Math.max(0, (now - r.date / 1000) / 86400000);
  return s + 40 * Math.pow(0.5, days / 90);
}

/** Mails grouped into conversations: [{conv, best, newest, score, date, rows}] (Gloda's conversation id). */
function conversations(rows, now) {
  const by = new Map();
  for (const r of rows) {
    r.score = score(r, now);
    let c = by.get(r.conv);
    if (!c) by.set(r.conv, c = { conv: r.conv, rows: [], score: -1, date: 0 });
    c.rows.push(r);
    if (r.score > c.score) { c.score = r.score; c.best = r; }
    if (r.date > c.date) { c.date = r.date; c.newest = r; }
  }
  return [...by.values()];
}

// ── from the index to Thunderbird's mails ─────────────────────────────────────────────────────────────────────────
const folderCache = new Map();
function folderOf(fid) {
  if (folderCache.has(fid)) return folderCache.get(fid);
  let f = null;
  try {
    const gf = lazy.GlodaDatastore._mapFolderID(fid);
    f = gf && lazy.MailServices.folderLookup.getFolderForURL(gf.uri);
  } catch (e) {}
  folderCache.set(fid, f);
  return f;
}
/** Thunderbird's header for an index row (checked by its Message-ID), or null: gone, in the bin or junk. */
function hdrOf(r) {
  const f = folderOf(r.fid);
  if (!f || (f.flags & (F.Trash | F.Junk | F.Virtual))) return null;
  try {
    const db = f.msgDatabase;
    let h = db.getMsgHdrForKey(r.mkey);
    if (!h || h.messageId != r.mid) h = db.getMsgHdrForMessageID(r.mid);
    return h || null;
  } catch (e) { return null; }
}

/** The line each mail was found in (the index's own snippet, the words between \u0001 and \u0002), else its first words. */
async function snippets(ids, q) {
  const out = new Map();
  if (!ids.length) return out;
  if (q) {
    const rows = await sql(`SELECT docid AS id, snippet(messagesText, char(1), char(2), '…', 0, 18) AS s FROM messagesText
      WHERE messagesText MATCH ?1 AND docid IN (${ints(ids)})`, [q], ["id", "s"]);
    for (const r of rows) if (r.s && r.s.includes("\u0001")) out.set(r.id, r.s);
  }
  const rest = ids.filter(id => !out.has(id));
  if (rest.length) {
    const rows = await sql(`SELECT docid AS id, substr(body, 1, 400) AS s FROM messagesText WHERE docid IN (${ints(rest)})`, [], ["id", "s"]);
    for (const r of rows) out.set(r.id, r.s || "");
  }
  for (const [id, s] of out) out.set(id, tidyLine(s));
  return out;
}
/** One line: greetings, quote marks and runs of space out. */
function tidyLine(s) {
  return String(s || "")
    .replace(/^\s*(hi|hello|hey|dear)\b[^\n,\u0001]{0,40},?\s*\n/i, "")
    .replace(/^\s*>+/gm, "")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 300);
}

/** Who is in each conversation, latest first, and how many mails: "Ann, Bob, me (4)". */
async function participants(convIds) {
  const A = await attrs(), out = new Map();
  if (!convIds.length || !A.from) return out;
  const rows = await sql(`SELECT m.conversationID AS conv, m.date AS date, m.headerMessageID AS mid, m.jsonAttributes AS j FROM messages m
    WHERE m.conversationID IN (${ints(convIds)}) AND m.deleted = 0 AND m.folderID IS NOT NULL`, [], ["conv", "date", "mid", "j"]);
  const authors = new Set(), per = new Map();
  for (const r of rows) {
    let j = {};
    try { j = JSON.parse(r.j || "{}"); } catch (e) {}
    const a = j[A.from];
    authors.add(a);
    let c = per.get(r.conv);
    if (!c) per.set(r.conv, c = { seen: new Set(), list: [] });
    if (c.seen.has(r.mid)) continue;
    c.seen.add(r.mid);
    c.list.push({ date: r.date, a });
  }
  const names = new Map();
  if (authors.size) {
    const rows2 = await sql(`SELECT i.id AS id, i.value AS addr, c.name AS name FROM identities i JOIN contacts c ON c.id = i.contactID WHERE i.id IN (${ints([...authors])})`, [], ["id", "addr", "name"]);
    for (const r of rows2) names.set(r.id, r);
  }
  const mine = myIdentityIds(), myAddr = myAddresses();
  for (const [conv, c] of per) {
    c.list.sort((x, y) => y.date - x.date);
    const seen = new Set(), shown = [], whole = [], inWhole = new Set();
    for (const m of c.list) {
      const p = names.get(m.a);
      const me = mine.has(m.a) || (p && myAddr.has(String(p.addr).toLowerCase()));
      const key = me ? "me" : (p ? p.addr : "?" + m.a);
      // the hover: everyone in full, a line each, name and address (two Alexes are two lines there)
      const wk = p ? String(p.addr).toLowerCase() : key;
      if (!inWhole.has(wk)) {
        inWhole.add(wk);
        const n = p ? String(p.name || "").trim() : "";
        whole.push(p ? (n && n != "undefined" && n.toLowerCase() != String(p.addr).toLowerCase() ? `${n} <${p.addr}>` : String(p.addr)) : "?");
      }
      const name = me ? "me" : firstName(p);
      if (seen.has(key) || seen.has("name:" + name)) continue;   // (two Alexes read as one "Alex")
      seen.add(key); seen.add("name:" + name);
      shown.push(name);
    }
    const list = shown.length > 4 ? shown.slice(0, 3).concat("…") : shown;
    out.set(conv, { text: list.join(", ") + (c.list.length > 1 ? ` (${c.list.length})` : ""), title: whole.join("\n"), count: c.list.length });
  }
  return out;
}
function firstName(p) {
  if (!p) return "?";
  const n = String(p.name || "").trim();
  if (n && !n.includes("@")) return n.split(/\s+/)[0].replace(/,$/, "");
  return String(p.addr || "?").split("@")[0];
}

// ── the questions eumail asks ─────────────────────────────────────────────────────────────────────────────────────
/** A search: conversations (or mails, when the person keeps them separate) best first and newest first.
 *  { words, people, results: [{hdr, conv, score, date, line, who}], ms } */
export async function search(text, { people: onlyPeople = null, label = null, separate = false } = {}) {
  const t0 = ChromeUtils.now(), now = Date.now();
  const ws = onlyPeople ? [] : words(text);
  let got;
  if (onlyPeople) got = await personRows(onlyPeople);
  else got = await candidates(ws);
  const groups = separate ? got.rows.map(r => ({ conv: r.conv, rows: [r], best: r, newest: r, score: score(r, now), date: r.date })) : conversations(got.rows, now);
  // each group's mail to show: its newest one Thunderbird still has
  const results = [];
  for (const g of groups) {
    const rows = g.rows.slice().sort((a, b) => b.date - a.date);
    for (const r of rows) {
      const hdr = hdrOf(r);
      if (hdr) { results.push({ hdr, id: r.id, conv: g.conv, score: g.score, date: g.date, shown: r }); break; }
    }
  }
  results.sort((a, b) => b.score - a.score || b.date - a.date);
  results.forEach((r, i) => { r.rank = i; });
  const [lines, who] = await Promise.all([
    snippets(results.slice(0, 600).map(r => r.id), onlyPeople ? "" : ftsQuery(ws, false)),
    separate ? new Map() : participants(results.slice(0, 600).map(r => r.conv)),
  ]);
  for (const r of results) { r.line = lines.get(r.id) ?? null; r.who = who.get(r.conv) || null; }
  return { text, label, words: ws, people: got.people || onlyPeople, results, ms: Math.round(ChromeUtils.now() - t0) };
}
/** Every mail a person is in (From, To, Cc), for "people" picked from the suggestions. */
async function personRows(people) {
  const A = await attrs(), ids = people.map(p => p.id);
  if (!A.involves || !ids.length) return { rows: [], people };
  const rows = await sql(`SELECT ${MSG}, m.jsonAttributes AS j FROM messageAttributes a JOIN messages m ON m.id = a.messageID
    WHERE a.attributeID = ${A.involves} AND a.value IN (${ints(ids)}) AND ${LIVE} ORDER BY m.date DESC LIMIT 5000`, [], COLS.concat("j"));
  const set = new Set(ids);
  for (const r of rows) {
    let j = {};
    try { j = JSON.parse(r.j || "{}"); } catch (e) {}
    if (A.from && set.has(j[A.from])) r.fromPerson = true; else r.toPerson = true;
    delete r.j;
  }
  return { rows, people };
}

/** [who] with their counts, ranked by how much and how recently (exact name +10, 12·log2(1+mails), up to 40 for the
 *  newest mail halving every 45 days); people with no mail left out. Shared by the search box and the composer. */
function rankPeople(who, counts, now = Date.now()) {
  const people = who.map(p => Object.assign(p, counts.get(p.id) || { n: 0, last: 0 })).filter(p => p.n > 0);
  for (const p of people) {
    const days = Math.max(0, (now - p.last / 1000) / 86400000);
    // AN ADDRESS LONG UNUSED DOES NOT LEAD ON ITS PAST (Jim, 2026-12-08: "someone with multiple emails prioritized
    // super duper old one"): how much was written counts for less the longer ago the newest of it is (halving each
    // year, never under a fifth), so years of mail at an address someone left no longer outrank the one in use.
    p.rank = (p.exact ? 10 : 0) + 12 * Math.log2(1 + p.n) * Math.max(0.2, Math.pow(0.5, days / 365)) + 40 * Math.pow(0.5, days / 45);
  }
  people.sort((a, b) => (a.auto ? 1 : 0) - (b.auto ? 1 : 0) || b.rank - a.rank);
  // ONE PERSON'S ADDRESSES, THE ONE LAST USED FIRST: of the places the addresses sharing a name have earned, the best goes
  // to the one with the newest mail. Each keeps to those places: an old address does not ride up beside the one in use,
  // past other people written to every week. "Doe, Jane" and "Jane Doe" are one name.
  const key = p => { const k = parts(p.name); return k.length > 1 ? k.sort().join(" ") : ""; };
  const places = new Map();
  people.forEach((p, i) => { const k = key(p); if (k && !p.auto) places.set(k, (places.get(k) || []).concat(i)); });
  const out = people.slice();
  for (const at of places.values()) at.map(i => people[i]).sort((a, b) => b.last - a.last).forEach((p, n) => { out[at[n]] = p; });
  return out;
}

/** The people the person has corresponded with who answer [text] (the start of a name or an address), best first:
 *  [{addr, name, n, last (µs), rank}]. The composer's To/Cc/Bcc suggestions (EumailCompose.sys.mjs). [] while the
 *  index is not ready. */
export async function people(text, max = 8) {
  const ws = words(text);
  if (!ws.length || !conn()) return [];
  const who = await findPeople(ws, true);
  // the whole names first: the index lists matches in no useful order, and a count is cheap
  who.sort((a, b) => (b.exact ? 1 : 0) - (a.exact ? 1 : 0));
  const counts = await peopleCounts(who.slice(0, COUNTED).map(p => p.id));
  return rankPeople(who.slice(0, COUNTED), counts).slice(0, max);
}

/** As the person types: { people: [{id, addr, name, n, last}], mails: [{hdr, who, subject, line, date}], ms }. */
export async function suggest(text) {
  const t0 = ChromeUtils.now(), now = Date.now();
  const ws = words(text);
  if (!ws.length || !conn()) return null;
  const who = await findPeople(ws, true);
  who.sort((a, b) => (b.exact ? 1 : 0) - (a.exact ? 1 : 0));
  // everyone found is counted, as for the composer: counting the first 60 as the index listed them left the rest out
  const [counts, got] = await Promise.all([peopleCounts(who.slice(0, COUNTED).map(p => p.id)), candidates(ws, { prefix: true, limit: 400, people: who })]);
  const people = rankPeople(who, counts, now);
  const groups = conversations(got.rows, now).sort((a, b) => b.score - a.score || b.date - a.date);
  const mails = [];
  for (const g of groups) {
    if (mails.length >= 5) break;
    const r = g.best, hdr = hdrOf(r);
    if (!hdr) continue;
    mails.push({ hdr, id: r.id, conv: g.conv, date: r.date });
  }
  const lines = await snippets(mails.map(m => m.id), ftsQuery(ws, true));
  for (const m of mails) m.line = lines.get(m.id) || "";
  return { words: ws, people: people.slice(0, 4), mails, ms: Math.round(ChromeUtils.now() - t0) };
}

/** The words of [ws] found in [text], for marking: [[start, end], …] at the start of words, longest first. */
export function marks(text, ws) {
  const out = [];
  const s = String(text || ""), low = s.toLowerCase();
  const pieces = [...new Set(ws.flatMap(w => [w, ...parts(w)]))].filter(p => p.length).sort((a, b) => b.length - a.length);
  for (const p of pieces) {
    let i = 0;
    while ((i = low.indexOf(p, i)) >= 0) {
      const before = i == 0 ? "" : low[i - 1];
      if ((!before || !/[\p{L}\p{N}]/u.test(before)) && !out.some(([a, b]) => i < b && i + p.length > a)) out.push([i, i + p.length]);
      i += p.length;
    }
  }
  return out.sort((a, b) => a[0] - b[0]);
}

// ══ IN THE WINDOWS ═══════════════════════════════════════════════════════════════════════════════════════════════
const XHTML = "http://www.w3.org/1999/xhtml";
const wait = (win, ms) => new Promise(r => win.setTimeout(r, ms));
const MAX_ROWS = 600;   // conversations shown (snippets and names for all of them)

/** Did the person ask for a tab just now (a middle click, Ctrl or ⌘ with a click or Enter, Alt+Enter)? */
function wantsTab(top) { return !!top.eumailWantTab && Date.now() - top.eumailWantTab < 1200; }
function trackAsks(win, top) {
  const note = e => { if (e.button == 1 || e.ctrlKey || e.metaKey) top.eumailWantTab = Date.now(); };
  for (const t of ["mousedown", "auxclick", "click", "dblclick"]) win.addEventListener(t, note, true);
  win.addEventListener("keydown", e => { if (e.key == "Enter" && (e.ctrlKey || e.metaKey || e.altKey)) top.eumailWantTab = Date.now(); }, true);
}

// ── the results: Thunderbird's own list, fed by us (a "synthetic view", as Gloda's "open as list") ────────────────
const DEFAULT_COLUMNS = { threadCol: { visible: false }, flaggedCol: { visible: true }, subjectCol: { visible: true },
  correspondentCol: { visible: true }, dateCol: { visible: true }, locationCol: { visible: true } };
class ResultsView {
  constructor(state) {
    this.state = state;
    this.viewType = "eumail";
    // newest: Thunderbird sorts by date. Best match: by a column of ours that only sorts (its number is the place in
    // our order), put on after the list is made (sortBest): Thunderbird's views keep no "as given" order.
    this.defaultSort = [[Ci.nsMsgViewSortType.byDate, Ci.nsMsgViewSortOrder.descending]];
    const rank = new Map(state.result.results.map(r => [keyOf(r.hdr), r.rank]));
    this.customColumns = [{
      id: RANK_COL,
      QueryInterface: ChromeUtils.generateQI(["nsIMsgCustomColumnHandler"]),
      bindToView() {},
      getCellText: () => "",
      getSortStringForRow: () => "",
      getSortLongForRow: h => { const n = rank.get(keyOf(h)); return n == null ? 0xffffff : n; },
      isString: () => false,
    }];
  }
  search(listener, done) {
    listener.onNewSearch();
    const list = this.state.result.results.slice(0, MAX_ROWS);
    if (this.state.order != "best") list.sort((a, b) => b.date - a.date);
    for (const r of list) { try { listener.onSearchHit(r.hdr, r.hdr.folder); } catch (e) {} }
    listener.onSearchDone(Cr.NS_OK);
    done?.();
  }
  abortSearch() {}
  getPersistedSetting(k) {
    if (k != "columns") return undefined;
    try { return JSON.parse(Services.prefs.getCharPref("eumail.search.columns")); } catch (e) { return DEFAULT_COLUMNS; }
  }
  setPersistedSetting(k, v) { if (k == "columns") Services.prefs.setCharPref("eumail.search.columns", JSON.stringify(v)); }
}
const keyOf = h => h.folder.URI + "#" + h.messageKey;
const RANK_COL = "eumailBestMatch";
/** Best match: the list sorted by our order (see ResultsView). */
function sortBest(about) {
  const w = about.gViewWrapper, v = w?.dbView;
  if (!v) return;
  v.curCustomColumn = RANK_COL;
  v.sort(Ci.nsMsgViewSortType.byCustom, Ci.nsMsgViewSortOrder.ascending);
  w._sort = [[Ci.nsMsgViewSortType.byCustom, Ci.nsMsgViewSortOrder.ascending, RANK_COL]];
  try { about.threadTree.invalidate(); about.threadPane.restoreSortIndicator(); } catch (e) {}
}

// ── one tab's history: Back / Forward through searches, results and a mail read whole ───────────────────────────
function nav(about) { return (about.eumailNav ??= { back: [], fwd: [] }); }
function reading(about) { return about.document.body.hasAttribute("eumail-reading"); }
function selected(about) { try { return about.gDBView?.numSelected == 1 ? about.gDBView.hdrForFirstSelectedMessage : null; } catch (e) { return null; } }
function snapshot(about) {
  const s = { msg: selected(about), reading: reading(about) };
  if (about.eumailSearch) s.state = about.eumailSearch;
  else s.folder = about.gFolder?.URI || null;
  return s;
}
function commands(about) { try { about.top.goUpdateCommand("cmd_goBack"); about.top.goUpdateCommand("cmd_goForward"); } catch (e) {} }
function push(about) { const n = nav(about); n.back.push(snapshot(about)); if (n.back.length > 50) n.back.shift(); n.fwd = []; commands(about); }
async function go(about, dir) {
  const n = nav(about), from = dir < 0 ? n.back : n.fwd, to = dir < 0 ? n.fwd : n.back;
  const s = from.pop();
  if (!s) return;
  to.push(snapshot(about));
  await restore(about, s);
  commands(about);
}
async function restore(about, s) {
  exitReading(about);
  if (s.state) { if (about.eumailSearch !== s.state || about.gViewWrapper?._syntheticView !== s.state.view) showState(about, s.state); }
  else if (s.folder) showFolder(about, s.folder);
  if (s.msg) await selectHdr(about, s.msg);
  if (s.reading && s.msg) enterReading(about, false);
}
async function selectHdr(about, hdr) {
  for (let i = 0; i < 40; i++) {
    const v = about.gDBView;
    if (v && !about.gViewWrapper?.isFolderLoading?.()) {
      let idx = -1;
      try { idx = v.findIndexOfMsgHdr(hdr, true); } catch (e) {}
      if (idx >= 0 && idx != 0xffffffff) { about.threadTree.selectedIndex = idx; about.threadTree.scrollToIndex?.(idx, true); return true; }
      if (!about.eumailSearch && about.gFolder?.URI != hdr.folder.URI) { try { about.selectMessage(hdr); } catch (e) {} return true; }
    }
    await wait(about, 50);
  }
  return false;
}

// ── a mail read whole: the list steps aside, the mail fills the tab's mail area ───────────────────────────────────
function enterReading(about, record = true) {
  let rows = 0;
  try { rows = about.threadTree.selectedIndices.length; } catch (e) {}
  if (reading(about) || !rows) return;
  if (record) push(about);
  const sp = about.paneLayout?.messagePaneSplitter;
  about.eumailWasCollapsed = !!sp?.isCollapsed;
  if (sp?.isCollapsed) sp.isCollapsed = false;
  about.document.body.setAttribute("eumail-reading", "");
  // shown at once (Thunderbird shows a mail on selection, which a collapsed pane skipped)
  try { if (about.eumailWasCollapsed) about.threadTree.dispatchEvent(new about.CustomEvent("select")); } catch (e) {}
  commands(about);
}
function exitReading(about) {
  if (!reading(about)) return;
  about.document.body.removeAttribute("eumail-reading");
  if (about.eumailWasCollapsed) { try { about.paneLayout.messagePaneSplitter.isCollapsed = true; } catch (e) {} }
  about.eumailWasCollapsed = false;
  try { about.threadTree.scrollToIndex?.(about.threadTree.currentIndex, true); about.threadTree.focus(); } catch (e) {}
  commands(about);
}
/** Esc, ✕: a mail read whole goes back to the list (through the history when that is the step before). */
function closeReading(about) {
  const n = nav(about), last = n.back.at(-1);
  if (last && !last.reading && (last.state ? last.state === about.eumailSearch : last.folder == about.gFolder?.URI && !about.eumailSearch)) { n.back.pop(); }
  exitReading(about);
}

// ── showing ──────────────────────────────────────────────────────────────────────────────────────────────────────
function leaveSynthetic(about) {
  if (about.gViewWrapper?.isSynthetic) { try { about.gViewWrapper.close(); } catch (e) {} about.gViewWrapper = null; }
  try { about.paneLayout.folderPaneSplitter.isDisabled = false; } catch (e) {}
  about.eumailSearch = null;
  searchUi(about);
}
function showFolder(about, uri) {
  about.eumailBusy = true;
  try {
    const same = about.folderTree?.selectedRow?.uri == uri;
    leaveSynthetic(about);
    if (same) about.folderPane._onSelect();
    else about.displayFolder(uri);
  } finally { about.eumailBusy = false; }
}
/** Shows [state] (eumail's results, or one of Gloda's own views) in [about]'s list, in place. */
function showState(about, state) {
  about.eumailBusy = true;
  try {
    exitReading(about);
    if (state.result) state.view = new ResultsView(state);
    about.eumailSearch = state;
    const pl = about.paneLayout;
    about.gFolder = null;   // as in Thunderbird's own result tabs: the list is no folder (its header says the search)
    about.restoreState({ syntheticView: state.view, title: state.title, folderPaneVisible: !pl.folderPaneSplitter.isCollapsed, messagePaneVisible: !pl.messagePaneSplitter.isCollapsed });
    pl.folderPaneSplitter.isDisabled = false;   // (Thunderbird's own synthetic tabs have no folder pane)
    const w = about.gViewWrapper;
    if (state.result && w?.showThreaded) w.showUnthreaded = true;
    if (state.result && state.order == "best") sortBest(about);
    searchUi(about);
  } finally { about.eumailBusy = false; }
}
function threadsMode() { try { return Services.prefs.getCharPref("eumail.threads", "conversation"); } catch (e) { return "conversation"; } }

/** The 3-pane to show something in: the tab the person is in, else the first mail tab (chosen); or a new tab. */
async function aboutFor(win, newTab) {
  const tabmail = win.document.getElementById("tabmail");
  if (newTab) {
    // (a tab showing results has no folder: the folder chosen in its folder pane, else the first tab's)
    const folderIn = a => a?.gFolder?.URI || a?.folderTree?.selectedRow?.uri || null;
    const first = tabmail.tabInfo.find(t => t.mode.name == "mail3PaneTab");
    const uri = folderIn(tabmail.currentAbout3Pane) || folderIn(first?.chromeBrowser?.contentWindow);
    const tab = tabmail.eumailOpenTab("mail3PaneTab", Object.assign({ background: false }, uri ? { folderURI: uri } : {}));
    for (let i = 0; i < 100; i++) {
      const a = tab?.chromeBrowser?.contentWindow;
      if (a?.eumailSearchAttached && a.document.readyState == "complete" && !a.gViewWrapper?.isFolderLoading?.()) { await wait(win, 50); return { about: a, fresh: true }; }
      await wait(win, 50);
    }
    return { about: null };
  }
  let about = tabmail.currentAbout3Pane;
  if (!about) {
    const first = tabmail.tabInfo.find(t => t.mode.name == "mail3PaneTab");
    if (first) { tabmail.switchToTab(first); about = tabmail.currentAbout3Pane; }
  }
  return { about };
}

/** A search from the box (or from Thunderbird's other ways in: the address book, the quick filter). */
export async function runSearch(win, text, { newTab = false, any = false } = {}) {
  closePanel(win);
  text = String(text || "").trim();
  if (!text) return;
  let result;
  const separate = threadsMode() != "conversation";
  if (any) {
    // the address book's "search for this contact's mails": any of the addresses
    const people = [];
    for (const w of words(text)) people.push(...await findPeople([w], false));
    result = people.length ? await search("", { people, separate }) : await search(words(text)[0] || text, { separate });
  } else result = await search(text, { separate });
  const { about, fresh } = await aboutFor(win, newTab);
  if (!about) return;
  if (!fresh) push(about);
  showState(about, { kind: "search", text, title: `“${text}”`, result, order: order() });
  win.eumailLastSearch = result;   // (for the tests)
}
/** A person picked from the suggestions: every conversation they are in. */
export async function showPerson(win, p, { newTab = false } = {}) {
  closePanel(win);
  const result = await search("", { people: [p], separate: threadsMode() != "conversation" });
  const { about, fresh } = await aboutFor(win, newTab);
  if (!about) return;
  if (!fresh) push(about);
  showState(about, { kind: "person", text: p.name && p.addr && p.name.toLowerCase() != p.addr.toLowerCase() ? `${p.name} <${p.addr}>` : p.name || p.addr, person: p, title: p.name ? `${p.name} · ${p.addr}` : p.addr, result, order: "newest" });
  syncBox(about, true);   // the box says who (it said what was typed)
  win.eumailLastSearch = result;
}
/** A mail picked from the suggestions: shown in its folder, in this tab (whole, when the list has no reading pane). */
export async function openMail(win, hdr, { newTab = false } = {}) {
  closePanel(win);
  const tabmail = win.document.getElementById("tabmail");
  if (newTab) { tabmail.eumailOpenTab("mailMessageTab", { messageURI: hdr.folder.getUriForMsg(hdr), background: false }); return; }
  const { about } = await aboutFor(win, false);
  if (!about) return;
  push(about);
  if (about.eumailSearch || about.gFolder?.URI != hdr.folder.URI) showFolder(about, hdr.folder.URI);
  await selectHdr(about, hdr);
  if (about.paneLayout?.messagePaneSplitter?.isCollapsed) enterReading(about, false);
}
/** A saved search (Gmail's words, EumailUi) shown in this tab, with Back. */
export function showFolderInPlace(win, folder) {
  const tabmail = win.document.getElementById("tabmail");
  let about = tabmail?.currentAbout3Pane;
  if (!about) { const first = tabmail?.tabInfo.find(t => t.mode.name == "mail3PaneTab"); if (first) { tabmail.switchToTab(first); about = tabmail.currentAbout3Pane; } }
  if (!about) return false;
  if (about.gFolder?.URI == folder.URI && !about.eumailSearch) { about.folderTree.dispatchEvent(new about.CustomEvent("select")); return true; }
  push(about);
  showFolder(about, folder.URI);
  return true;
}

// ── the bar over the results (Newest · Best match, how many, ✕) and the rows ────────────────────────────────────
function searchUi(about) {
  const doc = about.document, st = about.eumailSearch, ours = !!st?.result;
  doc.body.toggleAttribute("eumail-searching", !!st);
  syncBox(about);
  // a line more in each card for the line the words were found in (and back to the person's own size after)
  if (!!about.eumailTall != ours) { about.eumailTall = ours; try { about.threadPane.updateThreadItemSize(); } catch (e) {} }
  let bar = doc.getElementById("eumailSearchBar");
  if (!bar && st) {
    const end = doc.querySelector("#threadPaneHeaderBar .list-header-bar-container-end");
    if (!end) return;
    bar = H.el(doc, "div", { id: "eumailSearchBar", role: "group", "aria-label": "Search results" });
    const count = H.el(doc, "span", { class: "esr-count" });
    const seg = H.el(doc, "div", { class: "esr-order", role: "radiogroup", "aria-label": "Order" });
    for (const [o, label] of [["newest", "Newest"], ["best", "Best match"]]) {
      const b = H.el(doc, "button", { type: "button", class: "esr-seg", "data-order": o, role: "radio" });
      b.textContent = label;
      b.addEventListener("click", () => setOrder(about, o));
      seg.appendChild(b);
    }
    const x = H.el(doc, "button", { type: "button", class: "esr-close", title: "Close the search (Back)", "aria-label": "Close the search" });
    x.addEventListener("click", () => { if (nav(about).back.length) go(about, -1); else leaveToFirstFolder(about); });
    bar.append(count, seg, x);
    end.prepend(bar);
  }
  if (!bar) return;
  bar.hidden = !st;
  if (!st) return;
  bar.querySelector(".esr-order").hidden = !ours;
  for (const b of bar.querySelectorAll(".esr-seg")) b.setAttribute("aria-checked", String(b.dataset.order == st.order));
  const n = ours ? Math.min(st.result.results.length, MAX_ROWS) : 0;
  bar.querySelector(".esr-count").textContent = ours ? (n == 1 ? "1 conversation" : `${n}${st.result.results.length > MAX_ROWS ? "+" : ""} ${threadsMode() == "conversation" ? "conversations" : "mails"}`) : "";
  st.byKey = ours ? new Map(st.result.results.map(r => [keyOf(r.hdr), r])) : null;
  try { about.threadTree.invalidate(); } catch (e) {}
}
/** The search box says the search shown in the tab the person is in, and nothing over a folder. */
function syncBox(about, force = false) {
  const top = about.top, tabmail = top?.document?.getElementById("tabmail");
  if (!tabmail || tabmail.currentAbout3Pane !== about) return;
  const input = top.document.querySelector("global-search-bar")?.shadowRoot?.querySelector("input");
  const st = about.eumailSearch, text = st && (st.kind == "search" || st.kind == "person") ? st.text : "";
  if (input && input.value != text && (force || top.document.activeElement?.localName != "global-search-bar")) input.value = text;
}
function leaveToFirstFolder(about) {
  const f = about.folderTree?.selectedRow?.uri;
  if (f) showFolder(about, f); else leaveSynthetic(about);
  commands(about);
}
function setOrder(about, o) {
  const st = about.eumailSearch;
  if (!st?.result || st.order == o) return;
  if (st.kind == "search") Services.prefs.setCharPref(P.order, o);
  const sel = selected(about);
  st.order = o;
  showState(about, st);
  if (sel) selectHdr(about, sel);
}

/** A row of the results: who is in the conversation, the words marked in it, the line they were found in. */
function dress(about, row) {
  const st = about.eumailSearch;
  let line = row.querySelector(".eumail-line");
  if (!st?.byKey) { if (line) line.remove(); return; }
  let hdr = null;
  try { hdr = row.view.getMsgHdrAt(row._index); } catch (e) {}
  const r = hdr && st.byKey.get(keyOf(hdr));
  if (!r) { if (line) line.textContent = ""; return; }
  const ws = st.result.words, doc = row.ownerDocument;
  const sender = row.senderLine || row.querySelector(".correspondentcol-column, .sendercol-column");
  if (sender) {
    const text = r.who && r.who.count > 1 ? r.who.text : sender.textContent;
    markInto(doc, sender, text, ws.length ? ws : words(st.text));
    if (r.who) sender.title = r.who.title;
  }
  const subject = row.subjectLine || row.querySelector(".subjectcol-column .subject-line span, .subjectcol-column");
  if (subject && ws.length) markInto(doc, subject, subject.textContent, ws);
  if (!row.senderLine) return;   // the table's rows: one line each, no room for more
  if (!line) {
    line = H.el(doc, "div", { class: "eumail-line" });
    (row.querySelector(".thread-card-column:last-child") || row.cardCell).appendChild(line);
  }
  snippetInto(doc, line, r.line || "", ws);
}
function markInto(doc, node, text, ws) {
  node.textContent = "";
  let at = 0;
  for (const [a, b] of marks(text, ws)) {
    if (a > at) node.append(text.slice(at, a));
    const m = H.el(doc, "span", { class: "eumail-hit" });
    m.textContent = text.slice(a, b);
    node.append(m);
    at = b;
  }
  if (at < text.length) node.append(text.slice(at));
}
/** The index's snippet (\u0001 … \u0002 round each word found), as text with the words marked; never as markup. */
function snippetInto(doc, node, s, ws) {
  node.textContent = "";
  if (!s.includes("\u0001")) { markInto(doc, node, s, ws); return; }
  for (const [i, piece] of s.split(/[\u0001\u0002]/).entries()) {
    if (!piece) continue;
    if (i % 2) { const m = H.el(doc, "span", { class: "eumail-hit" }); m.textContent = piece; node.append(m); } else node.append(piece);
  }
}

// ── each about:3pane ─────────────────────────────────────────────────────────────────────────────────────────────
export function attach3Pane(about) {
  if (about.eumailSearchAttached) return;
  about.eumailSearchAttached = true;
  try { about.windowUtils.loadSheetUsingURIString("resource://eumail-ui/search.css", about.windowUtils.AUTHOR_SHEET); } catch (e) { H.report("search sheet", e); }
  trackAsks(about, about.top);
  // rows
  for (const tag of ["thread-card", "thread-row"]) {
    const C = about.customElements.get(tag);
    if (!C || C.prototype.__eumailSearch) continue;
    const fill = C.prototype.fillRow;
    C.prototype.fillRow = function () { fill.call(this); try { dress(about, this); } catch (e) { H.report("search row", e); } };
    C.prototype.__eumailSearch = true;
  }
  // a card one line taller while results are shown
  const tp = about.threadPane;
  if (tp?.densityChange && !tp.__eumailSearch) {
    tp.__eumailSearch = true;
    const dc = tp.densityChange;
    tp.densityChange = async function (...a) {
      await dc.apply(this, a);
      if (about.eumailTall) {
        const C = about.customElements.get("thread-card"), fs = parseFloat(about.getComputedStyle(about.document.body).fontSize) || 13;
        C.ROW_HEIGHT += Math.round(fs * 1.45);
      }
    };
  }
  // Back / Forward: our steps first, then Thunderbird's own
  const cc = about.commandController;
  if (cc && !cc.__eumailSearch) {
    cc.__eumailSearch = true;
    const isE = cc.isCommandEnabled, doC = cc.doCommand;
    cc.isCommandEnabled = function (cmd) {
      if (inPlace()) {
        if (cmd == "cmd_goBack" && nav(about).back.length) return true;
        if (cmd == "cmd_goForward" && nav(about).fwd.length) return true;
      }
      return isE.call(this, cmd);
    };
    cc.doCommand = function (cmd, ...a) {
      if (inPlace() && (cmd == "cmd_goBack" || cmd == "cmd_goForward")) {
        // the steps between views (a search, a folder left for results, a mail read whole) come first; Thunderbird's
        // own steps between the mails shown only when there are none of ours (a tab that never searched)
        const n = nav(about), back = cmd == "cmd_goBack";
        if (back && n.back.length) { go(about, -1); return undefined; }
        if (!back && n.fwd.length) { go(about, 1); return undefined; }
      }
      return doC.call(this, cmd, ...a);
    };
    // double click / Enter on a mail: read it whole here; a tab only when asked
    const cb = cc._callbackCommands;
    if (cb?.cmd_openMessage) {
      const open = cb.cmd_openMessage;
      cb.cmd_openMessage = function (event) {
        const asked = event?.button == 1 || event?.ctrlKey || event?.metaKey || wantsTab(about.top);
        if (!inPlace() || asked) return open.call(this, asked && event?.button != 1 ? { button: 1, shiftKey: event?.shiftKey } : event);
        // one row (a mail, or a folded conversation: Thunderbird would open a tab for each of its mails) or several:
        // read here, as the reading pane shows them
        enterReading(about);
        return undefined;
      };
    }
  }
  // Esc and ✕ over a mail read whole: back to the list
  about.addEventListener("keydown", e => {
    if (e.key != "Escape" || e.defaultPrevented || e.ctrlKey || e.altKey || e.metaKey || e.shiftKey || !reading(about)) return;
    const t = e.target, tag = t?.localName || "";
    if (tag == "input" || tag == "textarea" || t?.isContentEditable) return;
    closeReading(about); e.preventDefault(); e.stopImmediatePropagation();
  }, true);
  about.addEventListener("click", e => {
    if (!reading(about) || !e.target?.closest?.("#eumailCloseMail")) return;
    closeReading(about); e.preventDefault(); e.stopImmediatePropagation();
  }, true);
  const closeMail = about.eumailCloseMail;
  if (closeMail) about.eumailCloseMail = (...a) => (reading(about) ? closeReading(about) : closeMail(...a));
  // a folder chosen while results are shown: the results become a step Back returns to
  const ft = about.folderTree;
  if (ft) {
    ft.addEventListener("select", () => {
      if (about.eumailBusy || !about.eumailSearch) return;
      about.eumailLeaving = snapshot(about);
      if (about.gViewWrapper?.isSynthetic) { try { about.gViewWrapper.close(); } catch (e) {} about.gViewWrapper = null; }
    }, true);
    // the folder that was shown before the search, chosen again: Thunderbird sees no change of selection
    ft.addEventListener("click", e => {
      if (about.eumailBusy || !about.eumailSearch || e.button != 0) return;
      const row = e.target.closest?.("li");
      if (!row || row != ft.selectedRow || e.target.closest?.(".twisty")) return;
      about.setTimeout(() => {
        if (!about.eumailSearch || ft.selectedRow != row) return;
        const n = nav(about); n.back.push(snapshot(about)); n.fwd = [];
        showFolder(about, row.uri); commands(about);
      }, 0);
    }, true);
  }
  about.addEventListener("folderURIChanged", () => {
    exitReading(about);
    if (about.eumailBusy) return;
    const st = about.eumailSearch, n = nav(about);
    if (st && about.gViewWrapper?._syntheticView !== st.view) {
      n.back.push(about.eumailLeaving || { state: st, msg: null, reading: false });
      about.eumailSearch = null;
      searchUi(about);
    }
    about.eumailLeaving = null;
    n.fwd = [];
    commands(about);
  });
}

// ── the main window: the box, its suggestions, Thunderbird's own ways to a search tab ────────────────────────────
function barOf(t) { return t?.localName == "global-search-bar" ? t : t?.closest?.("global-search-bar") || null; }
function closePanel(win) { const p = win.document.getElementById("eumailSuggest"); if (p && p.state != "closed") p.hidePopup(); }

export function attachWindow(win) {
  const doc = win.document, tabmail = doc.getElementById("tabmail");
  if (!tabmail || tabmail.eumailOpenTab) return;
  try { win.windowUtils.loadSheetUsingURIString("resource://eumail-ui/search.css", win.windowUtils.AUTHOR_SHEET); } catch (e) { H.report("search sheet", e); }
  trackAsks(win, win);
  // Thunderbird's ways to its results tab (the address book's "search messages", the quick filter's "search
  // everywhere", "Open message in conversation"): in this tab, unless a tab was asked for
  const open = tabmail.openTab;
  tabmail.eumailOpenTab = (...a) => open.apply(tabmail, a);
  tabmail.openTab = function (mode, args = {}) {
    try {
      if (inPlace() && !wantsTab(win) && !args?.background) {
        if ((mode == "glodaFacet" || mode == "glodaTableList") && on() && args?.searcher?.searchString) {
          runSearch(win, args.searcher.searchString, { any: args.searcher.andTerms === false }).catch(e => H.report("search", e));
          return tabmail.currentTabInfo;
        }
        if (mode == "mail3PaneTab" && args?.syntheticView && !args.folderURI) {
          const about = tabmail.currentAbout3Pane || null;
          if (about) {
            // the mail to choose is chosen once the view has it (Gloda fills it later; choosing at once picks a row
            // that is not there yet)
            const view = args.syntheticView, sel = view.selectedMessage;
            delete view.selectedMessage;
            push(about);
            showState(about, { kind: "synthetic", view, title: args.title || "" });
            if (sel) selectHdr(about, sel);
            return tabmail.currentTabInfo;
          }
        }
      }
    } catch (e) { H.report("in place", e); }
    return open.call(this, mode, args);
  };

  // the panel of suggestions
  const panel = H.el(doc, "panel", { id: "eumailSuggest", noautofocus: "true", consumeoutsideclicks: "false", level: "parent", role: "listbox", "aria-label": "Suggestions" }, true);
  const box = H.el(doc, "div", { class: "es-box" });
  panel.appendChild(box);
  (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(panel);
  let items = [], sel = -1, seq = 0, timer = 0, lastBar = null;
  const setSel = i => {
    sel = i;
    items.forEach((it, k) => { it.el.toggleAttribute("selected", k == sel); it.el.setAttribute("aria-selected", String(k == sel)); });
    if (sel >= 0) items[sel].el.scrollIntoView({ block: "nearest" });
  };
  const render = (text, s) => {
    box.textContent = "";
    items = []; sel = -1;
    const ws = words(text);
    const head = label => { const h = H.el(doc, "div", { class: "es-head" }); h.textContent = label; box.appendChild(h); };
    const row = (cls, act) => {
      const r = H.el(doc, "div", { class: "es-row " + cls, role: "option" });
      r.addEventListener("mousedown", e => e.preventDefault());
      r.addEventListener("click", e => { if (e.button == 0) act(e.ctrlKey || e.metaKey); });
      r.addEventListener("auxclick", e => { if (e.button == 1) act(true); });
      r.addEventListener("mousemove", () => { const k = items.findIndex(it => it.el == r); if (k != sel) setSel(k); });
      box.appendChild(r);
      items.push({ el: r, act });
      return r;
    };
    if (s?.people?.length) {
      head("People");
      for (const p of s.people) {
        const r = row("es-person", nt => showPerson(win, p, { newTab: nt }).catch(e => H.report("person", e)));
        const av = H.el(doc, "span", { class: "es-avatar", "aria-hidden": "true" });
        av.textContent = (p.name || p.addr || "?").trim()[0]?.toUpperCase() || "?";
        const name = H.el(doc, "span", { class: "es-name" }); markInto(doc, name, p.name || p.addr, ws);
        const addr = H.el(doc, "span", { class: "es-addr" }); markInto(doc, addr, p.name ? p.addr : "", ws);
        const n = H.el(doc, "span", { class: "es-count" }); n.textContent = p.n == 1 ? "1 mail" : `${p.n} mails`;
        r.append(av, name, addr, n);
      }
    }
    if (s?.mails?.length) {
      head("Mails");
      for (const m of s.mails) {
        const r = row("es-mail", nt => openMail(win, m.hdr, { newTab: nt }).catch(e => H.report("open", e)));
        const l1 = H.el(doc, "div", { class: "es-l1" });
        const from = H.el(doc, "span", { class: "es-from" }); markInto(doc, from, nameOf(m.hdr.mime2DecodedAuthor), ws);
        const subj = H.el(doc, "span", { class: "es-subj" }); markInto(doc, subj, m.hdr.mime2DecodedSubject || "(no subject)", ws);
        const date = H.el(doc, "span", { class: "es-date" }); date.textContent = when(m.hdr.date / 1000);
        l1.append(from, subj, date);
        const l2 = H.el(doc, "div", { class: "es-line" }); snippetInto(doc, l2, m.line || "", ws);
        r.append(l1, l2);
      }
    }
    const all = row("es-all", nt => runSearch(win, text, { newTab: nt }).catch(e => H.report("search", e)));
    all.textContent = `Search all mail for “${text}”`;
  };
  const ask = bar => {
    const text = bar.value ?? bar.shadowRoot?.querySelector("input")?.value ?? "";
    const mine = ++seq;
    if (!text.trim()) { closePanel(win); return; }
    suggest(text).then(s => {
      if (mine != seq || !text.trim()) return;
      render(text, s);
      win.eumailLastSuggest = { text, ms: s?.ms, people: s?.people?.length || 0, mails: s?.mails?.length || 0 };   // (for the tests)
      const r = bar.getBoundingClientRect();
      box.style.width = Math.max(460, Math.round(r.width)) + "px";
      if (panel.state == "closed") panel.openPopup(bar, "after_start", 0, 4, false, false);
    }).catch(e => H.report("suggest", e));
  };
  doc.addEventListener("autocomplete", e => { if (on() && barOf(e.target)) { e.stopImmediatePropagation(); } }, true);
  doc.addEventListener("input", e => {
    const bar = barOf(e.target);
    if (!on() || !bar) return;
    lastBar = bar;
    win.clearTimeout(timer);
    timer = win.setTimeout(() => ask(bar), 40);
  }, true);
  doc.addEventListener("focusout", e => {
    if (!barOf(e.target)) return;
    win.setTimeout(() => { if (!barOf(doc.activeElement) && !panel.matches(":hover")) closePanel(win); }, 150);
  }, true);
  doc.addEventListener("search", e => {
    const bar = barOf(e.target);
    if (!on() || !bar || e.defaultPrevented) return;
    e.stopImmediatePropagation();
    e.preventDefault();   // the words stay in the box (Thunderbird clears it)
    const text = String(e.detail || "");
    if (sel >= 0 && panel.state == "open") { const it = items[sel]; closePanel(win); it.act(false); return; }
    runSearch(win, text).catch(x => H.report("search", x));
  }, true);
  win.addEventListener("keydown", e => {
    const bar = barOf(e.target);
    if (!on() || !bar) return;
    const open = panel.state == "open" || panel.state == "showing";
    const stop = () => { e.preventDefault(); e.stopImmediatePropagation(); };
    if (e.key == "ArrowDown" || e.key == "ArrowUp") {
      if (!open) { if (e.key == "ArrowDown") { ask(bar); stop(); } return; }
      const n = items.length;
      setSel(e.key == "ArrowDown" ? (sel + 1 >= n ? -1 : sel + 1) : (sel <= -1 ? n - 1 : sel - 1));
      stop();
    } else if (e.key == "Escape" && open) { closePanel(win); stop(); }
    else if (e.key == "Tab" && open) closePanel(win);
    else if (e.key == "Enter" && (e.altKey || e.ctrlKey || e.metaKey)) {
      const text = bar.value ?? "";
      if (open && sel >= 0) { const it = items[sel]; closePanel(win); it.act(true); }
      else if (text.trim()) runSearch(win, text, { newTab: true }).catch(x => H.report("search", x));
      stop();
    }
  }, true);
  try { tabmail.registerTabMonitor({ monitorName: "eumailSearchBox", onTabSwitched(tab) { const a = tab?.chromeBrowser?.contentWindow; if (a?.eumailSearchAttached) syncBox(a); }, onTabTitleChanged() {}, onTabOpened() {}, onTabClosing() {}, onTabPersist() { return null; }, onTabRestored() {} }); } catch (e) {}
  win.eumailSearchAttached = true;
}
function nameOf(author) {
  const s = String(author || "").trim();
  const m = /^\s*"?([^"<]*?)"?\s*<([^>]+)>\s*$/.exec(s);
  return (m && m[1].trim()) || (m ? m[2] : s);
}
// A date as the whole family shows it (eu-common EuDate; Jim, 2026-11-23): 2026/12/16.
const ymd = d => d.getFullYear() + "/" + String(d.getMonth() + 1).padStart(2, "0") + "/" + String(d.getDate()).padStart(2, "0");
function when(ms) {
  const d = new Date(ms), now = new Date();
  if (d.toDateString() == now.toDateString()) return d.toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" });
  return ymd(d);
}
