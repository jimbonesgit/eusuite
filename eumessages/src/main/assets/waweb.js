/* eumessages × WhatsApp's own web page (web/WaWeb.kt puts this into the page
 * once it has loaded, and only on https://web.whatsapp.com). The phone's twin
 * of eubrowser/desktop/layer/eumessages/EumessagesWebChild.sys.mjs, same rules:
 * it does what the person would do by hand to send ONE message they wrote, and
 * would rather not send than send wrongly. The text is written only when the
 * open conversation's heading IS the name asked for; a name listed twice is
 * refused; words half-written on the page itself are left alone.
 *
 * It also fits the page, made for a wide screen, to a phone: the list OR the
 * chat, full width, never both squeezed together. Nothing read here leaves the
 * phone; what is told back is "signed in or not", "a chat is open or not" and
 * "went or not".
 *
 * The page's parts are found in ONE place (P). When the page changes shape,
 * that is the place to mend, here and in the desktop's twin.
 */
(() => {
  if (window.__eu) return;
  const sleep = ms => new Promise(r => setTimeout(r, ms));

  // ── the page's parts ─────────────────────────────────────────────────────
  const P = {
    signedIn: () => !!document.querySelector("#side"),
    heading() {
      for (const e of document.querySelectorAll("#main header span[title], #main header span[dir='auto']")) {
        const t = (e.getAttribute("title") || e.textContent || "").trim();
        if (t) return t;
      }
      return "";
    },
    rows(name) {
      const rows = new Set();
      for (const e of document.querySelectorAll("#pane-side span[title]")) {
        if (same(e.getAttribute("title"), name)) rows.add(e.closest("[role='listitem'], [role='row']") || e);
      }
      return [...rows];
    },
    search: () => document.querySelector("#side [contenteditable='true'], #side input[type='text'], #side input[type='search']"),
    box: () => document.querySelector("#main footer [contenteditable='true']"),
    sendButton() {
      for (const b of document.querySelectorAll("#main footer button, #main footer [role='button']")) {
        if (b.querySelector("[data-icon*='send']") || /^send$/i.test(b.getAttribute("aria-label") || "")) return b;
      }
      return null;
    },
  };

  // ── small things ─────────────────────────────────────────────────────────
  const norm = s => String(s || "").normalize("NFC").replace(/[‎‏‪-‮⁦-⁩]/g, "").replace(/\s+/g, " ").trim();
  const digits = s => String(s || "").replace(/\D/g, "");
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
  function press(el) {
    for (const type of ["mousedown", "mouseup", "click"]) el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window, button: 0 }));
  }
  const textOf = el => el.localName === "input" ? el.value : (el.innerText ?? el.textContent ?? "");
  /** An input's value as its framework sees typing: through the browser's own setter, not one laid over it. */
  function setInput(el, value, inputType) {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(el, value);
    el.dispatchEvent(new InputEvent("input", { bubbles: true, inputType, data: value || null }));
  }
  function caret(el) {
    if (el.localName === "input") return;
    const sel = getSelection(); sel.selectAllChildren(el); sel.collapseToEnd();
  }
  async function write(el, text) {
    const shows = () => norm(textOf(el)) === norm(text);
    el.focus();
    caret(el);
    if (el.localName === "input") { setInput(el, text, "insertText"); return shows(); }
    const lines = String(text).split("\n");
    // Several lines: handed over as a paste, which a rich editor takes with its line breaks. This engine's own
    // "insert a line break" is not announced to the page beforehand, so an editor may put the lines together.
    if (lines.length > 1) {
      const data = new DataTransfer(); data.setData("text/plain", text);
      el.dispatchEvent(new ClipboardEvent("paste", { bubbles: true, cancelable: true, clipboardData: data }));
      if (await until(shows, 800)) return true;
      if (norm(textOf(el))) { clear(el); caret(el); }
    }
    for (let i = 0; i < lines.length; i++) {
      if (i > 0) document.execCommand("insertLineBreak", false, null);
      if (lines[i]) document.execCommand("insertText", false, lines[i]);
    }
    return !!(await until(shows, 1200));
  }
  function clear(el) {
    el.focus();
    if (el.localName === "input") return setInput(el, "", "deleteContentBackward");
    document.execCommand("selectAll", false, null); document.execCommand("delete", false, null);
  }

  // ── a chat, and one message ──────────────────────────────────────────────
  async function open(name, phone) {
    if (same(P.heading(), name)) return "";
    // the list draws only the rows it has room for: put away, it would draw none
    const was = pane; pane = "list"; fit(); await sleep(60);
    const why = await openFromList(name, phone);
    pane = why ? was : "chat"; fit();
    return why;
  }
  async function openFromList(name, phone) {
    let rows = P.rows(name);
    if (rows.length > 1) return "two-chats";
    let searched = null;
    if (!rows.length) {
      searched = P.search();
      if (!searched) return "no-chat";
      clear(searched);
      if (!(await write(searched, digits(phone).length >= 7 ? phone : name))) return "no-chat";
      rows = (await until(() => { const r = P.rows(name); return r.length ? r : null; }, 5000)) || [];
      if (!rows.length) { clear(searched); return "no-chat"; }
      // search lists a conversation first, then its messages under the same name
      rows = [rows[0]];
    }
    press(rows[0]);
    const opened = await until(() => same(P.heading(), name), 5000);
    if (searched) clear(searched);
    return opened ? "" : "wrong-chat";
  }
  async function send({ title, phone, text }) {
    if (!(await until(P.signedIn, 25000))) return "signed-out";
    if (!norm(title) || !String(text || "").trim()) return "nothing";
    const failed = await open(title, phone);
    if (failed) return failed;
    const box = await until(P.box, 3000);
    if (!box) return "no-box";
    if (norm(textOf(box))) return "half-written";
    if (!(await write(box, text))) { clear(box); return "not-written"; }
    // the last look before it goes
    if (!same(P.heading(), title)) { clear(box); return "wrong-chat"; }
    const button = await until(P.sendButton, 1500);
    if (button) press(button);
    else box.dispatchEvent(new KeyboardEvent("keydown", { bubbles: true, cancelable: true, key: "Enter", code: "Enter", keyCode: 13, which: 13 }));
    return (await until(() => !norm(textOf(P.box() || box)), 6000)) ? "ok" : "not-confirmed";
  }

  // ── one pane at a time ───────────────────────────────────────────────────
  // The list (#side) and the chat (#main) sit in two branches of one parent, with the page's own rail of
  // buttons beside them. Whatever those boxes are called this week, the two branches are found from the
  // two ends, and the one not wanted is put away.
  let pane = "list";
  const css = (el, o) => { for (const k in o) if (el.style.getPropertyValue(k) !== o[k]) el.style.setProperty(k, o[k], "important"); };
  function branches() {
    const side = document.querySelector("#side"), main = document.querySelector("#main");
    if (!side) return null;
    if (!main) return { side, main: null };
    let a = side; while (a.parentElement && !a.parentElement.contains(main)) a = a.parentElement;
    let b = main; while (b.parentElement && b.parentElement !== a.parentElement) b = b.parentElement;
    return { side: a, main: b };
  }
  /** Shown again in whatever way the page shows it itself. */
  const back = el => { if (el.style.display === "none") el.style.removeProperty("display"); };
  let mainWas = null;
  function fit() {
    let v = document.querySelector("meta[name=viewport]");
    if (!v) { v = document.createElement("meta"); v.name = "viewport"; document.head.append(v); }
    // not signed in: the page for linking, made for a wide screen, shown whole (it can be zoomed)
    const want = P.signedIn() ? "width=device-width, initial-scale=1" : "width=820";
    if (v.content !== want) v.content = want;
    const b = branches();
    if (!b) return;
    const main = document.querySelector("#main");
    // a chat just opened from the list: the chat is what is wanted; a chat closed: the list
    if (main && main !== mainWas) pane = "chat";
    if (!main) pane = "list";
    mainWas = main;
    const full = { "flex": "1 1 100%", "width": "auto", "min-width": "0", "max-width": "100%" };
    if (b.main) {
      const [show, hide] = pane === "chat" ? [b.main, b.side] : [b.side, b.main];
      css(hide, { display: "none" });
      back(show); css(show, full);
    } else {
      // with no chat open the list stands alone; the box that hid it may be one further out than #side itself
      for (let p = b.side; p && p !== document.documentElement; p = p.parentElement) back(p);
    }
    for (let p = b.side.parentElement; p && p !== document.documentElement; p = p.parentElement) css(p, { "min-width": "0" });
  }
  let due = 0;
  new MutationObserver(() => { if (!due) due = setTimeout(() => { due = 0; try { fit(); } catch (e) {} }, 80); })
    .observe(document.documentElement, { childList: true, subtree: true });
  fit();

  // ── what eumessages asks ─────────────────────────────────────────────────
  const told = {};
  let busy = Promise.resolve();
  /** One at a time: two messages never share the box. */
  function run(id, job) {
    if (id in told) return;
    told[id] = "";
    busy = busy.then(job).catch(e => "error:" + String(e).slice(0, 80)).then(r => { told[id] = r; });
  }
  window.__eu = {
    state: () => (P.signedIn() ? "in" : "out") + (P.signedIn() && document.querySelector("#main") && pane === "chat" ? " chat" : ""),
    send: (id, job) => run(id, () => send(job)),
    open: (id, job) => run(id, async () => {
      if (!(await until(P.signedIn, 25000))) return "signed-out";
      const why = await open(job.title, job.phone);
      if (!why) { pane = "chat"; fit(); }   // it may have been open already, behind the list
      return why || "ok";
    }),
    /** "" while it is still at it. */
    told: id => told[id] || "",
    /** Back, as a phone means it: from the chat to the list. False = already at the list. */
    back() { if (pane !== "chat" || !document.querySelector("#main")) return false; pane = "list"; fit(); return true; },
  };
  // the same chat tapped again in the list does not make a new #main: the tap itself says "the chat"
  document.addEventListener("click", e => {
    if (pane === "list" && e.target.closest?.("#pane-side [role='listitem'], #pane-side [role='row']")) setTimeout(() => { if (document.querySelector("#main")) { pane = "chat"; fit(); } }, 150);
  }, true);
})();
