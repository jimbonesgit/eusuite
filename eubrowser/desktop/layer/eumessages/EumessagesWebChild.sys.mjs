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
 * Reads nothing of the page beyond that. Silent unless "Send from
 * eumessages" is switched on.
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
    }
    return null;
  }
}
