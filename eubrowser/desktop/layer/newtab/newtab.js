/* eubrowser's new tab — the page.
 *
 * It starts as the suggested arrangement (grid.mjs: the mark, search, one row
 * of shortcuts — what Firefox's own new tab shows). Holding anywhere on the
 * page, or the Arrange button, starts arranging: drag a tile to move it, drag
 * its corner to resize it, × takes it off, the bar adds one back, undoes, or
 * returns to the suggested arrangement.
 *
 * The page itself may do nothing a web page may not. What it shows (the
 * shortcuts, recent bookmarks, recent visits) and where the arrangement is
 * kept come from the browser through EubrowserNewtabChild, which hears the
 * "EubrowserNewtab:send" events below and answers with "EubrowserNewtab:recv".
 */
import * as G from "./grid.mjs";

const HOLD_MS = 500;
const HOLD_SLOP = 8;

const grid = document.getElementById("grid");
const bar = document.getElementById("bar");
const arrangeButton = document.getElementById("arrange");

let layout = G.suggested();
let data = { shortcuts: [], bookmarks: [], visited: [] };
let arranging = false;
let undo = []; // arrangements to go back to, while arranging
const tiles = new Map(); // id → element
let shownRows = 0; // rows of shortcuts now drawn

// ── talking to the browser ────────────────────────────────────────────────
let seq = 0;
const waiting = new Map();
function ask(name, payload) {
  return new Promise(resolve => {
    const id = ++seq;
    waiting.set(id, resolve);
    window.dispatchEvent(new CustomEvent("EubrowserNewtab:send", { bubbles: true, detail: JSON.stringify({ id, name, data: payload }) }));
  });
}
window.addEventListener("EubrowserNewtab:recv", e => {
  let m;
  try { m = JSON.parse(e.detail); } catch (err) { return; }
  if (m.id && waiting.has(m.id)) {
    waiting.get(m.id)(m.answer);
    waiting.delete(m.id);
  } else if (m.name === "Shortcuts") {
    data.shortcuts = m.data || [];
    fill("shortcuts");
  } else if (m.name === "SearchState") {
    searchState(m.data);
  }
});

/** The kinds of content the arrangement shows — only those are asked for. */
const kinds = () => ["shortcuts", "bookmarks", "visited"].filter(k => G.tile(layout, k));

async function load() {
  const got = await ask("Load", { kinds: kinds() });
  if (!got) return;
  if (!arranging) layout = G.normalise(got.layout); // while arranging, the page's own is the newest
  // The stored arrangement may show more than the suggested one this was asked for.
  const more = kinds().filter(k => !(k in got));
  const rest = more.length ? await ask("Load", { kinds: more }) : null;
  data = { ...data, ...pick(got), ...pick(rest) };
  render();
  for (const k of ["shortcuts", "bookmarks", "visited"]) fill(k);
}
const pick = o => (o ? Object.fromEntries(["shortcuts", "bookmarks", "visited"].filter(k => Array.isArray(o[k])).map(k => [k, o[k]])) : {});

function save() {
  ask("Save", { layout: G.isSuggested(layout) ? null : layout });
}

// ── drawing ───────────────────────────────────────────────────────────────
function el(tag, props = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (k === "class") e.className = v;
    else if (k in e) e[k] = v;
    else e.setAttribute(k, v);
  }
  e.append(...children);
  return e;
}

function render() {
  for (const [id, e] of tiles) {
    if (!G.tile(layout, id)) { e.remove(); tiles.delete(id); }
  }
  for (const t of layout.tiles) {
    let e = tiles.get(t.id);
    if (!e) {
      e = el("section", { class: "tile" },
        el("div", { class: "content" }),
        el("button", { class: "away", type: "button", title: "Take off the page", ariaLabel: "Take " + G.TILES[t.id].title + " off the page", textContent: "×" }),
        el("div", { class: "size", title: "Drag to resize" }));
      e.dataset.id = t.id;
      e.setAttribute("aria-label", G.TILES[t.id].title);
      tiles.set(t.id, e);
      grid.append(e);
      fill(t.id);
    }
    e.style.gridColumn = `${t.x + 1} / span ${t.w}`;
    e.style.gridRow = `${t.y + 1} / span ${t.h}`;
    e.tabIndex = arranging ? 0 : -1;
  }
  // While arranging there is always room to drop a tile lower down.
  grid.style.minHeight = arranging ? `calc(${G.rows(layout) + 3} * (var(--row) + var(--gap)))` : "";
  if (shownRows !== G.shortcutRows(layout)) fill("shortcuts"); // a resize changes how many it shows
  if (arranging) drawBar();
}

function linkFace(item, size) {
  if (item.icon) {
    const img = el("img", { alt: "", width: size, height: size, src: item.icon });
    img.addEventListener("error", () => img.replaceWith(letter(item)));
    return img;
  }
  return letter(item);
}
function letter(item) {
  let c = "";
  try { c = new URL(item.url).hostname.replace(/^www\./, "")[0] || ""; } catch (e) {}
  return document.createTextNode((item.title?.replace(/^@/, "")[0] || c).toUpperCase());
}
function links(items) {
  return el("div", { class: "links" }, ...items.map(i => {
    const face = i.icon ? linkFace(i, 16) : el("span", { class: "dot" });
    return el("a", { class: "link", href: i.url, title: i.url }, face, el("span", { textContent: i.title || i.url }));
  }));
}

function fill(id) {
  const box = tiles.get(id)?.querySelector(".content");
  if (!box) return;
  if (id === "mark") {
    const img = el("img", { alt: "", src: "mark.png" });
    img.addEventListener("error", () => img.remove());
    box.replaceChildren(el("div", { class: "mark" }, img, el("span", { textContent: "eubrowser" })));
  } else if (id === "search") {
    if (box.firstChild) return;
    const b = el("button", { class: "search", type: "button" }, el("i", { class: "caret" }), el("span", { textContent: "Search or enter address" }));
    b.addEventListener("click", () => { if (!arranging) ask("Search", {}); });
    box.replaceChildren(b);
  } else if (id === "shortcuts") {
    shownRows = G.shortcutRows(layout);
    const show = data.shortcuts.slice(0, G.shortcutRows(layout) * 8);
    box.replaceChildren(el("div", { class: "shortcuts" }, ...show.map(s =>
      el("a", { class: "shortcut", href: s.url, title: s.url }, el("span", { class: "face" }, linkFace(s, 32)), el("span", { textContent: s.title })))));
  } else {
    box.replaceChildren(el("div", { class: "list" }, el("h2", { textContent: G.TILES[id].title }), links(data[id] || [])));
  }
}

/* The search field is a stand-in, as Firefox's own is: a press puts the
 * typing caret in the address bar (the browser does that), and this only
 * shows which state it is in. */
function searchState(state) {
  const b = grid.querySelector(".search");
  if (!b) return;
  b.classList.toggle("focused", state === "focused");
  b.classList.toggle("typed", state === "typed");
}

// ── arranging ─────────────────────────────────────────────────────────────
function setArranging(on) {
  if (arranging === on) return;
  arranging = on;
  undo = [];
  document.body.classList.toggle("arranging", on);
  bar.hidden = !on;
  render();
  if (on) bar.querySelector("button:last-child")?.focus({ preventScroll: true });
  else arrangeButton.focus({ preventScroll: true });
}

/** Every change to the arrangement goes through here: remembered for Undo, kept, drawn. */
function commit(next, before = layout) {
  if (G.same(next, before)) { layout = next; render(); return; }
  undo.push(before);
  layout = next;
  save();
  show();
}
/** Draw the arrangement, and fetch what a tile that has just come onto the page shows. */
function show() {
  render();
  if (kinds().some(k => !data[k]?.length)) load();
}

function back() {
  if (!undo.length) return;
  layout = undo.pop();
  save();
  show();
}

function drawBar() {
  const button = (text, act, title) => {
    const b = el("button", { type: "button", textContent: text });
    if (title) b.title = title;
    b.addEventListener("click", act);
    return b;
  };
  const parts = G.removed(layout).map(id => button("+ " + G.TILES[id].title, () => commit(G.add(layout, id)), "Put back on the page"));
  if (parts.length) parts.push(el("span", { class: "gap" }));
  if (!G.isSuggested(layout)) parts.push(button("Suggested arrangement", () => commit(G.suggested()), "Back to how the page started (Undo brings yours back)"));
  if (undo.length) parts.push(button("Undo", back));
  parts.push(button("Done", () => setArranging(false)));
  const had = document.activeElement?.parentNode === bar ? document.activeElement.textContent : null;
  bar.replaceChildren(...parts);
  if (had) ([...bar.querySelectorAll("button")].find(b => b.textContent === had) || bar.lastChild).focus({ preventScroll: true });
}

function metrics() {
  const cs = getComputedStyle(document.documentElement);
  const r = grid.getBoundingClientRect();
  return { box: { left: r.left, top: r.top, width: r.width }, rowH: parseFloat(cs.getPropertyValue("--row")), gap: parseFloat(cs.getPropertyValue("--gap")), rtl: getComputedStyle(grid).direction === "rtl" };
}
function cell(e) {
  const m = metrics();
  const c = G.cellAt(e.clientX, e.clientY, m.box, m.rowH, m.gap);
  if (m.rtl) c.x = G.COLS - 1 - c.x;
  return c;
}

// Moving and resizing: the arrangement follows the pointer cell by cell, and
// is kept when the pointer lets go.
let drag = null;
function startDrag(tileEl, at, sizing) {
  const id = tileEl.dataset.id;
  const t = G.tile(layout, id);
  const c = cell(at);
  drag = { id, sizing, before: layout, dx: c.x - t.x, dy: c.y - t.y, pointer: at.pointerId };
  tileEl.classList.add("held");
  try { tileEl.setPointerCapture(at.pointerId); } catch (e) {}
}
grid.addEventListener("pointerdown", e => {
  if (!arranging || e.button !== 0) return;
  const tileEl = e.target.closest(".tile");
  if (!tileEl || e.target.closest(".away")) return;
  startDrag(tileEl, e, !!e.target.closest(".size"));
  e.preventDefault();
});
grid.addEventListener("dragstart", e => { if (arranging) e.preventDefault(); });
grid.addEventListener("pointermove", e => {
  if (!drag || e.pointerId !== drag.pointer) return;
  const c = cell(e);
  const t = G.tile(drag.before, drag.id);
  const next = drag.sizing
    ? G.resize(drag.before, drag.id, c.x - t.x + 1, c.y - t.y + 1)
    : G.move(drag.before, drag.id, c.x - drag.dx, c.y - drag.dy);
  if (JSON.stringify(next) === JSON.stringify(layout)) return;
  layout = next;
  render();
});
function drop(e, keep) {
  if (!drag || e.pointerId !== drag.pointer) return;
  tiles.get(drag.id)?.classList.remove("held");
  const { before } = drag;
  const next = keep ? layout : before;
  drag = null;
  layout = before;
  commit(next, before);
}
grid.addEventListener("pointerup", e => drop(e, true));
grid.addEventListener("pointercancel", e => drop(e, false));

grid.addEventListener("click", e => {
  if (!arranging) return;
  e.preventDefault(); // no link opens while arranging
  const away = e.target.closest(".away");
  if (away) commit(G.remove(layout, away.closest(".tile").dataset.id));
});

// The same by keyboard: arrows move the focused tile, Shift+arrows resize it, Delete takes it off.
grid.addEventListener("keydown", e => {
  if (!arranging || !e.target.classList?.contains("tile")) return;
  const id = e.target.dataset.id;
  const t = G.tile(layout, id);
  const step = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key];
  if (step) {
    const hs = G.TILES[id].stepH;
    commit(e.shiftKey ? G.resize(layout, id, t.w + step[0], t.h + step[1] * hs) : G.move(layout, id, t.x + step[0], t.y + step[1]));
  } else if (e.key === "Delete" || e.key === "Backspace") {
    commit(G.remove(layout, id));
  } else return;
  e.preventDefault();
  tiles.get(id)?.focus({ preventScroll: true });
});

document.addEventListener("keydown", e => {
  if (!arranging) return;
  if (e.key === "Escape") setArranging(false);
  else if (e.key === "z" && (e.ctrlKey || e.metaKey)) back();
});

// Holding still anywhere on the page starts arranging — and if the hold is on
// a tile, that tile is already in hand, so hold-then-drag is one gesture. The
// press that did it must not also open the link or the search field under it.
let hold = null;
let swallowClick = false;
let heldAt = 0;
function endHold() { if (hold) { clearTimeout(hold.timer); hold = null; } }
document.addEventListener("pointerdown", e => {
  endHold();
  swallowClick = false;
  if (arranging || e.button !== 0 || e.target.closest("#bar, #arrange")) return;
  const at = { clientX: e.clientX, clientY: e.clientY, pointerId: e.pointerId };
  const tileEl = e.target.closest(".tile");
  hold = {
    x: e.clientX, y: e.clientY,
    timer: setTimeout(() => {
      hold = null;
      swallowClick = true;
      heldAt = Date.now();
      setArranging(true);
      if (tileEl?.isConnected) startDrag(tileEl, at, false);
    }, HOLD_MS),
  };
}, true);
document.addEventListener("pointermove", e => {
  if (hold && Math.hypot(e.clientX - hold.x, e.clientY - hold.y) > HOLD_SLOP) endHold();
});
for (const type of ["pointerup", "pointercancel", "dragstart", "scroll", "blur"]) window.addEventListener(type, endHold, true);
window.addEventListener("click", e => {
  if (swallowClick) { swallowClick = false; e.preventDefault(); e.stopPropagation(); }
}, true);
window.addEventListener("contextmenu", e => { // a finger's hold also asks for the menu
  if (Date.now() - heldAt < 800) e.preventDefault();
}, true);

arrangeButton.addEventListener("click", () => setArranging(true));
document.addEventListener("visibilitychange", () => { if (!document.hidden && !arranging && !drag) load(); });

render();
load();
