/*
 * eumail's family door, the Thunderbird side (docs/EUMAIL.md §7, desktop).
 *
 * Thunderbird's own MailExtension API, nothing patched: this background
 * page connects to eumail-family (native messaging, host "eumail_family"),
 * which serves $XDG_RUNTIME_DIR/eu/eumail.sock for the family's desktop
 * apps. The helper hands each question over as {n, req} and waits for
 * {n, reply}. The same shapes as the phone's EumailFamilyProvider:
 *
 *   accounts → {ok, json: [{"id","name","address","folders":[{"id","name","inbox"}]}]}
 *   inbox    → {ok, unread, json: threads newest first}   req: max (60), only (["<account>/<folder>"]; absent = every Inbox)
 *   search   → {ok, json: threads}                          req: words, max (60)
 *   show     → eumail's main window comes forward
 *   open     → req.link: eu://eumail/thread/<id> | reply/<id> | compose?to=<address>
 *   read     → {ok, changed: [Message-ID…]}   req.ids: thread ids as inbox/search gave them;
 *              every unread message of each thread (its subject, in its folder) is marked read
 *   unread   → {ok, changed}                   req.ids: Message-IDs (what read answered), unread again
 *   translate → {ok, state, from, to, fromName, toName, text, toFetch, why}   req.text, req.sample, req.asked:
 *              a message of the asking app, translated here by eumail's own translator and rules
 *              (EumailTranslate.sys.mjs `ask`, reached through this extension's own small door, translate/)
 *   never    → {ok}                            req.language: never translate it, here as in eumail
 *
 * A thread: {"id","account","folder","subject","from","address","preview",
 * "time","unread","count"}. On the desktop "id" is the newest message's
 * Message-ID header (stable across restarts — Thunderbird's own message ids
 * are not), "preview" is empty (the API gives no preview text without
 * reading every body), and a thread is the messages of one subject
 * (Re:/Fwd: set aside) within the folder.
 *
 * The one change a caller may make is read / unread (Jim, 2026-11-21:
 * "why cant eumessage communicate with eumail"); nothing is moved, deleted
 * or sent; open/reply/compose only put a window in front of the person.
 * Nothing is kept.
 */
"use strict";

const HOST = "eumail_family";
let port = null;
let retry = 1000;

function connect() {
  try {
    port = messenger.runtime.connectNative(HOST);
  } catch (e) {
    console.warn("eumail: family door not reachable", e);
    return later();
  }
  port.onMessage.addListener(async (msg) => {
    if (!msg || typeof msg.n !== "number") return;
    let reply;
    try {
      reply = await answer(msg.req || {});
    } catch (e) {
      reply = { ok: false, error: String((e && e.message) || e) };
    }
    try { port.postMessage({ n: msg.n, reply }); } catch (e) { /* the helper went away */ }
  });
  port.onDisconnect.addListener(() => {
    port = null;
    later();
  });
  retry = 1000;
}

// The helper is gone (it can't start, or it stopped): try again, less and less often.
function later() {
  setTimeout(connect, retry);
  retry = Math.min(retry * 2, 5 * 60 * 1000);
}

async function answer(req) {
  switch (req.op) {
    case "accounts": return { ok: true, json: JSON.stringify(await accounts()) };
    case "inbox": return inbox(clamp(req.max, 60), Array.isArray(req.only) ? req.only.map(String) : null);
    case "search": return { ok: true, json: JSON.stringify(await search(String(req.words || ""), clamp(req.max, 60))) };
    case "show": return { ok: await show() };
    case "open": return open(String(req.link || ""));
    case "read": return { ok: true, changed: await markThreadsRead(strings(req.ids)) };
    case "unread": return { ok: true, changed: await markUnread(strings(req.ids)) };
    case "translate": return { ok: true, ...(await messenger.eumailTranslate.ask(String(req.text || ""), String(req.sample || ""), req.asked === true)) };
    case "never": await messenger.eumailTranslate.never(String(req.language || "")); return { ok: true };
    default: return { ok: false, error: "unknown" };
  }
}

function clamp(n, dflt) {
  return Number.isInteger(n) ? Math.max(1, Math.min(200, n)) : dflt;
}

// ── reading ────────────────────────────────────────────────────────────────

async function mailAccounts() {
  // Feeds, chat and the like are not mail; "none" is Local Folders.
  return (await messenger.accounts.list(false)).filter((a) => a.type === "imap" || a.type === "pop3" || a.type === "ews" || a.type === "none");
}

async function specialFolders(accountId, use) {
  try {
    return await messenger.folders.query({ accountId, specialUse: [use] });
  } catch (e) {
    return [];
  }
}

async function accounts() {
  const out = [];
  for (const a of await mailAccounts()) {
    const identity = (a.identities && a.identities[0]) || null;
    const folders = [];
    for (const f of await specialFolders(a.id, "inbox")) folders.push({ id: a.id + "/" + f.id, name: f.name || "Inbox", inbox: true });
    for (const f of await specialFolders(a.id, "archives")) folders.push({ id: a.id + "/" + f.id, name: f.name || "Archive", inbox: false });
    if (a.type === "none" && folders.length === 0) continue; // Local Folders with nothing to show
    out.push({ id: a.id, name: a.name || (identity && identity.email) || a.id, address: (identity && identity.email) || "", folders });
  }
  return out;
}

/** The folders to read: the chosen "<account>/<folder>" ids, or every account's Inbox. */
async function chosenFolders(only) {
  if (only) {
    return only.map((id) => {
      const cut = id.indexOf("/");
      return cut > 0 ? { account: id.slice(0, cut), folder: id.slice(cut + 1) } : null;
    }).filter(Boolean);
  }
  const out = [];
  for (const a of await mailAccounts()) for (const f of await specialFolders(a.id, "inbox")) out.push({ account: a.id, folder: f.id });
  return out;
}

function sender(author) {
  const m = /^\s*"?(.*?)"?\s*<([^>]+)>\s*$/.exec(author || "");
  return m ? { from: m[1] || m[2], address: m[2] } : { from: author || "", address: author || "" };
}

function threadKey(subject) {
  return (subject || "").replace(/^\s*((re|fwd?|aw|wg|sv|vs|tr|rv)\s*(\[\d+\])?\s*:\s*)+/i, "").trim().toLowerCase();
}

/** Messages (newest first) → threads: one per subject, newest message's face, counts over the whole group. */
function threads(messages, account, folder, max) {
  const groups = new Map();
  for (const m of messages) {
    const key = (account || (m.folder && m.folder.accountId) || "") + "\u0000" + (folder || (m.folder && m.folder.id) || "") + "\u0000" + threadKey(m.subject);
    let g = groups.get(key);
    if (!g) {
      const s = sender(m.author);
      g = {
        id: m.headerMessageId || "",
        account: account || (m.folder && m.folder.accountId) || "",
        folder: folder || (m.folder && m.folder.id) || "",
        subject: m.subject || "",
        from: s.from, address: s.address,
        preview: "",
        time: m.date ? new Date(m.date).getTime() : 0,
        unread: 0, count: 0,
      };
      groups.set(key, g);
    }
    g.count += 1;
    if (!m.read) g.unread += 1;
  }
  return [...groups.values()].filter((t) => t.id).sort((a, b) => b.time - a.time).slice(0, max);
}

async function isInbox(folderId) {
  try {
    const f = await messenger.folders.get(folderId, false);
    return !!f && (f.specialUse || []).includes("inbox");
  } catch (e) {
    return false;
  }
}

async function inbox(max, only) {
  let rows = [];
  let unread = 0;
  for (const { account, folder } of await chosenFolders(only)) {
    try {
      // The first page, newest first: enough for the threads asked for.
      const page = await messenger.messages.list(folder, { sortType: "date", sortOrder: "descending" });
      rows = rows.concat(threads(page.messages || [], account, folder, max));
      // the unread figure is news alone: an inbox's. A chosen Archive (or any folder put aside) is listed, never counted
      // (2026-12-23: no unread figure counts spam, the bin, drafts, sent or archives; docs/EUMAIL.md §24).
      if (await isInbox(folder)) {
        const info = await messenger.folders.getFolderInfo(folder);
        unread += info.unreadMessageCount || 0;
      }
    } catch (e) {
      // a folder that went away since it was chosen: skipped, as on the phone
    }
  }
  rows.sort((a, b) => b.time - a.time);
  return { ok: true, unread, json: JSON.stringify(rows.slice(0, max)) };
}

async function search(words, max) {
  // EVERY word must be in the subject or the sender, in any order ("anna invoice" finds "Invoice from Anna"),
  // as on the phone. Thunderbird's query matches one field with one text: it is asked for the longest word,
  // and what comes back is kept only when all the words are there.
  const parts = words.trim().toLowerCase().split(/\s+/).filter(Boolean).slice(0, 8);
  if (!parts.length) return [];
  const key = parts.reduce((a, b) => (b.length > a.length ? b : a));
  const every = (m) => { const hay = ((m.subject || "") + " " + (m.author || "")).toLowerCase(); return parts.every((p) => hay.includes(p)); };
  const seen = new Map();
  for (const q of [{ subject: key }, { author: key }]) {
    try {
      const page = await messenger.messages.query(Object.assign({ messagesPerPage: parts.length > 1 ? Math.max(max * 4, 200) : max }, q));
      for (const m of page.messages || []) if (m.headerMessageId && !seen.has(m.headerMessageId) && every(m)) seen.set(m.headerMessageId, m);
      if (page.id && messenger.messages.abandonList) messenger.messages.abandonList(page.id).catch(() => {});
    } catch (e) { /* one half failing still gives the other */ }
  }
  const newest = [...seen.values()].sort((a, b) => new Date(b.date) - new Date(a.date));
  return threads(newest, null, null, max);
}

// ── read / unread ──────────────────────────────────────────────────────────

function strings(a) {
  return Array.isArray(a) ? a.map(String).filter(Boolean).slice(0, 500) : [];
}

/** Every unread message of each thread — the same subject in the same folder, as threads() groups them — read. */
async function markThreadsRead(ids) {
  const changed = [];
  for (const id of ids) {
    const m = await byHeaderId(id);
    if (!m || !m.folder) continue;
    const key = threadKey(m.subject);
    const page = await messenger.messages.list(m.folder.id || m.folder, { sortType: "date", sortOrder: "descending" });
    for (const x of page.messages || []) {
      if (x.read || threadKey(x.subject) !== key) continue;
      await messenger.messages.update(x.id, { read: true });
      if (x.headerMessageId) changed.push(x.headerMessageId);
    }
  }
  return changed;
}

async function markUnread(ids) {
  const changed = [];
  for (const id of ids) {
    const m = await byHeaderId(id);
    if (!m) continue;
    await messenger.messages.update(m.id, { read: false });
    changed.push(id);
  }
  return changed;
}

// ── opening (into eumail's own windows) ────────────────────────────────────

async function show() {
  const wins = await messenger.windows.getAll({ windowTypes: ["normal"] });
  if (!wins.length) return false;
  await messenger.windows.update(wins[0].id, { focused: true });
  return true;
}

async function byHeaderId(id) {
  const page = await messenger.messages.query({ headerMessageId: id });
  return (page.messages || [])[0] || null;
}

/** eu://eumail/<kind>/<id>?… — the family link, as eu-common's EuLink writes it. */
function parseLink(text) {
  const m = /^eu:\/\/eumail\/([^/?#]+)(?:\/([^?#]*))?(?:\?([^#]*))?/i.exec(text);
  if (!m) return null;
  const dec = (s) => { try { return decodeURIComponent(s); } catch (e) { return s; } };
  const params = {};
  for (const pair of (m[3] || "").split("&")) {
    if (!pair) continue;
    const eq = pair.indexOf("=");
    params[dec(eq < 0 ? pair : pair.slice(0, eq))] = eq < 0 ? "" : dec(pair.slice(eq + 1));
  }
  return { kind: dec(m[1]), id: (m[2] || "").split("/").map(dec).join("/"), params };
}

async function open(text) {
  const link = parseLink(text);
  if (!link) return { ok: false, error: "not-a-link" };
  if (link.kind === "compose") {
    const to = (link.params.to || "").split(",").map((s) => s.trim()).filter(Boolean);
    await messenger.compose.beginNew(to.length ? { to } : {});
    return { ok: true };
  }
  if (link.kind === "thread" || link.kind === "reply") {
    const m = link.id ? await byHeaderId(link.id) : null;
    if (!m) { await show(); return { ok: false, error: "not-found" }; }
    if (link.kind === "thread") { await messenger.messageDisplay.open({ messageId: m.id, location: "tab", active: true }); await show(); }
    else await messenger.compose.beginReply(m.id, "replyToSender");
    return { ok: true };
  }
  await show();
  return { ok: false, error: "unknown-kind" };
}

connect();
