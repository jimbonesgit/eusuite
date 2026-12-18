/* eubrowser × eumessages — the page side (runs in the messenger page's
 * process). Asked by EumessagesWeb.sys.mjs, it does what the person would
 * do by hand to send ONE message they wrote in eumessages: open the named
 * conversation, put the text in the page's message box, press Send.
 *
 * It would rather not send than send wrongly: every step is checked, and a
 * step that cannot be confirmed stops with a short reason (the text then
 * returns to the box in eumessages). In particular the text is written
 * only when the open conversation's heading IS the name asked for, and a
 * name the page lists twice is refused.
 *
 * READING ONE CHAT (2026-12-18; Jim asked for the desktop to see what the
 * phone sees: the person's own messages written in WhatsApp itself,
 * reactions, whether a message was read): asked "Read", it reads the named
 * chat's last messages as the page draws them (side, sender and time as the
 * page writes them, words, pictures, ticks, reactions) and its unread count
 * in the list, and hands them to eumessages over the same socket, nowhere
 * else. A chat still unread in WhatsApp is NOT opened unless eumessages says
 * it may be (opening it shows the other side it was read); one opened only
 * to be read is closed again. The phone does the same (eumessages'
 * assets/waweb.js); keep the two in step.
 *
 * Silent unless "Send from eumessages" is switched on (only in eumessages'
 * own unseen instance).
 *
 * The page's parts are found by what they are (the side list, the open
 * conversation, its heading and footer), in one place below — when the
 * page changes shape, that is the place to mend.
 */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const PREF_ON = "eubrowser.eumessages.send";
const sleep = ms => new Promise(r => setTimeout(r, ms));

// ── the page's parts ───────────────────────────────────────────────────────
const P = {
  signedIn: doc => !!doc.querySelector("#side"),
  /** The open conversation's name, as its heading shows it. */
  heading(doc) {
    for (const e of doc.querySelectorAll("#main header span[title], #main header span[dir='auto']")) {
      const t = (e.getAttribute("title") || e.textContent || "").trim();
      if (t) return t;
    }
    return "";
  },
  /** Rows of the side list that carry exactly this name. */
  rows(doc, name) {
    const rows = new Set();
    for (const e of doc.querySelectorAll("#pane-side span[title]")) {
      if (same(e.getAttribute("title"), name)) rows.add(e.closest("[role='listitem'], [role='row']") || e);
    }
    return [...rows];
  },
  search: doc => doc.querySelector("#side [contenteditable='true'], #side input[type='text'], #side input[type='search']"),
  box: doc => doc.querySelector("#main footer [contenteditable='true']"),
  sendButton(doc) {
    for (const b of doc.querySelectorAll("#main footer button, #main footer [role='button']")) {
      if (b.querySelector("[data-icon*='send']") || /^send$/i.test(b.getAttribute("aria-label") || "")) return b;
    }
    return null;
  },
  // reading a chat (the same parts as the phone's waweb.js)
  /** A list row's unread count: its badge's number; a chat marked unread by hand (a badge with no number) is 1. */
  unread(row) {
    for (const e of row.querySelectorAll("[aria-label] span, span[aria-label]")) {
      const t = (e.textContent || "").trim();
      if (/^\d{1,4}$/.test(t) && /\d/.test(e.closest("[aria-label]")?.getAttribute("aria-label") || "")) return +t;
    }
    return row.querySelector("[data-icon='unread-count'], [aria-label*='unread' i]") ? 1 : 0;
  },
  /** The open chat's messages as drawn, oldest first (the page draws only the last screenfuls). */
  messages: doc => [...doc.querySelectorAll("#main [data-id]")].filter(e => /^(true|false)_/.test(e.getAttribute("data-id")) && !e.parentElement.closest("[data-id]")),
  msgId: el => el.getAttribute("data-id"),
  mine: el => el.getAttribute("data-id").startsWith("true_") || !!el.closest(".message-out"),
  /** "[10:32, 17/12/2026] Ann: ": the time (as the page writes it) and the sender, handed over as written. */
  pre: el => el.querySelector("[data-pre-plain-text]")?.getAttribute("data-pre-plain-text") || "",
  words(el) {
    const t = el.querySelector(".copyable-text .selectable-text, span.selectable-text");
    return t ? (t.innerText ?? t.textContent ?? "").trim() : "";
  },
  /** The pictures in a message: the page holds them as its own blob: addresses, readable only inside it. */
  pictures: el => [...el.querySelectorAll("img[src^='blob:'], img[src^='data:image']")].filter(i => (i.naturalWidth || i.width) >= 60),
  /** sent / delivered / read / pending, from the ticks under one of the person's own messages; "" = none drawn. */
  ticks(win, el) {
    const i = el.querySelector("[data-icon^='msg-'], [data-icon*='check'], [data-icon='msg-time']");
    if (!i) return "";
    const icon = i.getAttribute("data-icon") || "", label = (i.getAttribute("aria-label") || "").trim();
    if (icon === "msg-time") return "pending";
    if (/ack|read|played/.test(icon) || /^(read|gelesen|lu|leído|lido|letto|gelezen|прочитано)$/i.test(label)) return "read";
    if (icon.includes("dblcheck")) {
      // read and delivered draw the same two ticks; read draws them blue
      const m = /rgba?\((\d+),\s*(\d+),\s*(\d+)/.exec(win.getComputedStyle(i).color || "");
      return m && +m[3] > +m[1] + 60 && +m[3] > +m[2] ? "read" : "delivered";
    }
    return "sent";
  },
  /** The reactions drawn under a message: each emoji once, with how many gave it. */
  reactions(el) {
    const out = [];
    const box = el.querySelector("[aria-label*='eaction'], [data-testid*='reaction']");
    if (!box) return out;
    for (const b of box.querySelectorAll("img[alt], span[data-emoji]")) {
      const e = b.getAttribute("alt") || b.getAttribute("data-emoji") || "";
      if (e && !out.some(r => r.e === e)) out.push({ e, n: 1 });
    }
    const n = /(\d+)\s*$/.exec((box.textContent || "").trim());
    if (out.length === 1 && n) out[0].n = +n[1];
    return out;
  },
  /** Out of the open chat, as Escape does on the page. */
  close(win) { win.document.dispatchEvent(new win.KeyboardEvent("keydown", { bubbles: true, cancelable: true, key: "Escape", code: "Escape", keyCode: 27, which: 27 })); },
};

// ── small things ───────────────────────────────────────────────────────────
function norm(s) { return String(s || "").normalize("NFC").replace(/[‎‏‪-‮⁦-⁩]/g, "").replace(/\s+/g, " ").trim(); }
function digits(s) { return String(s || "").replace(/\D/g, ""); }
/** The same name; or, for two phone numbers, the same number however it is spaced. */
function same(a, b) {
  const x = norm(a), y = norm(b);
  if (!x || !y) return false;
  if (x === y) return true;
  const dx = digits(x), dy = digits(y);
  return dx.length >= 7 && dx === dy && !/[^\d\s+()\-.]/.test(x + y);
}
async function until(cond, ms) {
  const end = Date.now() + ms;
  for (;;) {
    const v = cond();
    if (v) return v;
    if (Date.now() >= end) return null;
    await sleep(120);
  }
}
function press(win, el) {
  for (const type of ["mousedown", "mouseup", "click"]) {
    el.dispatchEvent(new win.MouseEvent(type, { bubbles: true, cancelable: true, view: win, button: 0 }));
  }
}
function textOf(el) { return el.localName === "input" ? el.value : (el.innerText ?? el.textContent ?? ""); }

/** Puts [text] into an editable thing as typing or pasting would. True when it shows there. */
async function write(win, el, text) {
  const doc = el.ownerDocument;
  const shows = () => norm(textOf(el)) === norm(text);
  el.focus();
  caret(win, el);
  if (el.localName === "input") {
    el.value = text;
    el.dispatchEvent(new win.InputEvent("input", { bubbles: true, inputType: "insertText", data: text }));
    return shows();
  }
  // As typing, a line at a time with the box's own line break between: the
  // path real keystrokes take, so a rich editor handles it as its own.
  // (A made-up paste cannot work here: the browser blanks its data.)
  try {
    const lines = String(text).split("\n");
    for (let i = 0; i < lines.length; i++) {
      if (i > 0) doc.execCommand("insertLineBreak", false, null);
      if (lines[i]) doc.execCommand("insertText", false, lines[i]);
    }
  } catch (e) { console.error("eumessages: typing", e); }
  return !!(await until(shows, 1200));
}
/** The caret at the end of [el]: a box in a background tab does not get one from focus alone. */
function caret(win, el) {
  if (el.localName === "input") return;
  try { const sel = win.getSelection(); sel.selectAllChildren(el); sel.collapseToEnd(); } catch (e) {}
}
function clear(el) {
  const doc = el.ownerDocument;
  el.focus();
  if (el.localName === "input") {
    el.value = "";
    el.dispatchEvent(new doc.defaultView.InputEvent("input", { bubbles: true, inputType: "deleteContentBackward" }));
    return;
  }
  try { doc.execCommand("selectAll", false, null); doc.execCommand("delete", false, null); } catch (e) {}
}

// ── sending one message ────────────────────────────────────────────────────
async function open(win, doc, name, phone) {
  if (same(P.heading(doc), name)) return "";
  // in the list as it stands
  let rows = P.rows(doc, name);
  if (rows.length > 1) return "two-chats";
  let searched = null;
  if (!rows.length) {
    // not in sight: look it up in the page's own search, by number when there is one
    searched = P.search(doc);
    if (!searched) return "no-chat";
    clear(searched);
    if (!(await write(win, searched, digits(phone).length >= 7 ? phone : name))) return "no-chat";
    rows = (await until(() => { const r = P.rows(doc, name); return r.length ? r : null; }, 5000)) || [];
    if (!rows.length) { clear(searched); return "no-chat"; }
    // Search lists a conversation first and then its messages under the same
    // name; the first row is the conversation.
    rows = [rows[0]];
  }
  press(win, rows[0]);
  const opened = await until(() => same(P.heading(doc), name), 5000);
  if (searched) clear(searched);
  return opened ? "" : "wrong-chat";
}

async function send(win, { title, phone, text }) {
  const doc = win.document;
  if (!P.signedIn(doc)) return { ok: false, why: "signed-out" };
  if (!norm(title) || !String(text || "").trim()) return { ok: false, why: "nothing" };
  const failed = await open(win, doc, title, phone);
  if (failed) return { ok: false, why: failed };
  const box = await until(() => P.box(doc), 3000);
  if (!box) return { ok: false, why: "no-box" };
  // What the person had half-written on the page itself is theirs: leave it and say so.
  if (norm(textOf(box))) return { ok: false, why: "not-written:the page already holds unsent text for this conversation" };
  if (!(await write(win, box, text))) { clear(box); return { ok: false, why: "not-written" }; }
  // the last look before it goes
  if (!same(P.heading(doc), title)) { clear(box); return { ok: false, why: "wrong-chat" }; }
  const button = await until(() => P.sendButton(doc), 1500);
  if (button) press(win, button);
  else box.dispatchEvent(new win.KeyboardEvent("keydown", { bubbles: true, cancelable: true, key: "Enter", code: "Enter", keyCode: 13, which: 13 }));
  const gone = await until(() => !norm(textOf(P.box(doc) || box)), 6000);
  return gone ? { ok: true } : { ok: false, why: "not-confirmed" };
}

// ── reading one chat ───────────────────────────────────────────────────────
/** A picture the page shows, as data eumessages can keep: drawn again no larger than 1280 px. */
function pictureData(doc, img) {
  try {
    const w0 = img.naturalWidth || img.width, h0 = img.naturalHeight || img.height;
    const k = Math.min(1, 1280 / Math.max(w0, h0));
    const c = doc.createElement("canvas"); c.width = Math.round(w0 * k); c.height = Math.round(h0 * k);
    c.getContext("2d").drawImage(img, 0, 0, c.width, c.height);
    return c.toDataURL("image/jpeg", 0.85);
  } catch (e) { return null; }
}
function readOpen(win, max) {
  const doc = win.document;
  const all = P.messages(doc).slice(-max);
  let pics = 0;
  const msgs = [];
  // newest first, so the eight pictures kept are the latest
  for (let i = all.length - 1; i >= 0; i--) {
    const el = all[i], mine = P.mine(el);
    const pictures = P.pictures(el).map(img => pics < 8 ? (pics++, pictureData(doc, img)) : null);
    msgs.unshift({ id: P.msgId(el), out: mine, pre: P.pre(el), text: P.words(el), pictures: pictures.length, data: pictures.filter(Boolean),
      ticks: mine ? P.ticks(win, el) : "", reacts: P.reactions(el) });
  }
  return msgs;
}
/** { reading } or { why }. */
async function read(win, { title, phone, open: mayOpen }) {
  const doc = win.document;
  if (!P.signedIn(doc)) return { why: "signed-out" };
  if (!norm(title)) return { why: "nothing" };
  // already open on the page: it is read there already
  if (same(P.heading(doc), title)) {
    await until(() => P.messages(doc).length, 2500);
    return { reading: { opened: true, unread: 0, msgs: readOpen(win, 40) } };
  }
  let rows = P.rows(doc, title), searched = null;
  if (rows.length > 1) return { why: "two-chats" };
  if (!rows.length) {
    searched = P.search(doc);
    if (searched) {
      clear(searched);
      if (await write(win, searched, digits(phone).length >= 7 ? phone : title)) rows = ((await until(() => { const r = P.rows(doc, title); return r.length ? r : null; }, 5000)) || []).slice(0, 1);
    }
  }
  const done = o => { if (searched) clear(searched); return o; };
  if (!rows.length) return done({ why: "no-chat" });
  const unread = P.unread(rows[0]);
  // still unread in WhatsApp: opening it would tell the other side it was read; only the list's word is given
  if (unread > 0 && !mayOpen) return done({ reading: { opened: false, unread, msgs: [] } });
  press(win, rows[0]);
  if (!(await until(() => same(P.heading(doc), title), 5000))) return done({ why: "wrong-chat" });
  await until(() => P.messages(doc).length, 4000); await sleep(400);
  const msgs = readOpen(win, 40);
  // opened only to be read: closed again, so what arrives next is not shown as read there
  P.close(win); await until(() => !doc.querySelector("#main"), 1500);
  return done({ reading: { opened: true, unread, msgs } });
}

let busy = Promise.resolve();

export class EumessagesWebChild extends JSWindowActorChild {
  receiveMessage(msg) {
    if (!Services.prefs.getBoolPref(PREF_ON, false)) return { ok: false, ready: false, why: "off" };
    const win = this.contentWindow;
    if (!win || win.top !== win) return { ok: false, ready: false, why: "gone" };
    switch (msg.name) {
      case "EumessagesWeb:State":
        return { ready: P.signedIn(win.document) };
      case "EumessagesWeb:Send": {
        // one at a time: two messages never share the box
        const run = busy.then(() => send(win, msg.data)).catch(e => ({ ok: false, why: "error:" + String(e).slice(0, 80) }));
        busy = run;
        return run;
      }
      case "EumessagesWeb:Read": {
        // in turn with sending: the page has one list and one open chat
        const run = busy.then(() => read(win, msg.data)).catch(e => ({ why: "error:" + String(e).slice(0, 80) }));
        busy = run;
        return run;
      }
    }
    return null;
  }
}
