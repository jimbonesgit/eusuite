/* eubrowser's new tab — the page.
 *
 * A grid of the person's own things (grid.mjs): search, their sites (pinned
 * ones at their place, the most visited in the places left), their bookmarks
 * (the toolbar first; a folder opens in place), and, if added, their recent
 * visits and the mark.
 *
 * A site is a tile of its own: a press opens it; a right-click, a hold, or
 * its "…" button opens its menu (pin / unpin, edit, open in a new or a
 * private window, copy the address, dismiss); dragging it onto another place
 * pins it there. Bookmarks and visits have the same menu, with "Pin to
 * sites". "Place on the page" in those menus (or, while arranging, dragging
 * a site's icon out of the sites tile) makes the site a tile of its own, to
 * put and size like any other; taken off the page it is one of the sites
 * again. A hold on any other part of the page, or the Arrange button, starts
 * arranging: drag a tile to move it, drag its corner to resize it, × takes it
 * off, the bar adds one back or returns to the suggested arrangement. After a
 * change the family's chip takes it back (docs/FAMILY_UI.md §14): about ten
 * seconds, also after Done; while arranging Ctrl+Z still does after that.
 *
 * The page itself may do nothing a web page may not. What it shows and
 * everything it changes go through the browser (EubrowserNewtabChild hears
 * the "EubrowserNewtab:send" events below and answers with
 * "EubrowserNewtab:recv"), which checks each request.
 */
import * as G from "./grid.mjs";

const HOLD_MS = 500;
const HOLD_SLOP = 8;
const KINDS = ["sites", "bookmarks", "visited"];
const CHIP_MS = 10000; // as the family's UndoChip

const grid = document.getElementById("grid");
const bar = document.getElementById("bar");
const menu = document.getElementById("menu");
const chip = document.getElementById("chip");
const dialog = document.getElementById("edit");
const arrangeButton = document.getElementById("arrange");

let layout = G.suggested();
let drawn = false; // nothing is drawn until the person's own arrangement is known
let data = { sites: [], bookmarks: null, visited: [] };
let privateWindows = true;
let arranging = false;
let undo = []; // arrangements the chip and Ctrl+Z go back to, the last change last
let stepShown = false; // the chip now shown is that one
const tiles = new Map(); // id → element
const items = new WeakMap(); // a site tile or a list row → what it stands for
let shownRows = 0; // rows of sites now drawn
let perRow = 0; // sites across, as now drawn
let capacity = 0; // places the sites tile now shows
let folderAt = null; // the bookmarks folder now open (null: where the tile starts)
const icons = new Map(); // address → icon, of everything shown so far (a placed site's tile draws from it)
const remember = list => { for (const i of list || []) if (i?.url && i.icon) icons.set(i.url, i.icon); };
const titleOf = t => (G.isSite(t.id) ? t.title || hostOf(t.url) : G.TILES[t.id].title);
const hostOf = url => { try { return new URL(url).hostname.replace(/^www\./, ""); } catch (e) { return url; } };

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
  } else if (m.name === "Sites") {
    data.sites = m.data || [];
    remember(data.sites);
    fill("sites");
  } else if (m.name === "SearchState") {
    searchState(m.data);
  }
});

/** The kinds of content the arrangement shows — only those are asked for. */
const kinds = () => KINDS.filter(k => G.tile(layout, k));
const got = k => (k === "bookmarks" ? !!data.bookmarks : data[k].length > 0);

async function load() {
  const first = await ask("Load", { kinds: kinds() });
  if (!first) { if (!drawn) render(); return; }
  if (!arranging) { // while arranging, the page's own is the newest
    const kept = G.normalise(first.layout);
    if (stepShown && !G.same(kept, layout)) hush(); // arranged elsewhere since: that is not this chip's to undo
    layout = kept;
  }
  privateWindows = first.privateWindows !== false;
  for (const [url, icon] of Object.entries(first.icons || {})) if (icon) icons.set(url, icon);
  // The stored arrangement may show more than the suggested one this was asked for.
  const more = kinds().filter(k => !(k in first));
  const rest = more.length ? await ask("Load", { kinds: more }) : null;
  take(first);
  take(rest);
  render();
  for (const k of KINDS) fill(k);
  for (const t of G.placed(layout)) fill(t.id);
  if (folderAt && G.tile(layout, "bookmarks")) openFolder(folderAt); // stay in the folder that was open
}
function take(o) {
  if (!o) return;
  if (Array.isArray(o.sites)) data.sites = o.sites;
  if (Array.isArray(o.visited)) data.visited = o.visited;
  if (o.bookmarks && Array.isArray(o.bookmarks.items) && !folderAt) data.bookmarks = o.bookmarks;
  remember(o.sites); remember(o.visited); remember(o.bookmarks?.items);
}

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
  e.append(...children.filter(c => c !== null && c !== undefined));
  return e;
}

/* The few pictures the page draws itself (docs/FAMILY_UI.md §4: an icon, not a typed glyph). Fixed text, nothing from outside. */
const PICTURES = {
  more: '<circle cx="5" cy="12" r="1.7"/><circle cx="12" cy="12" r="1.7"/><circle cx="19" cy="12" r="1.7"/>',
  close: '<path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
  back: '<path d="M14.5 5.5L8 12l6.5 6.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
  into: '<path d="M9.5 5.5L16 12l-6.5 6.5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
  plus: '<path d="M12 5v14M5 12h14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
  folder: '<path d="M3.5 7.5a2 2 0 0 1 2-2h4l2 2.2h7a2 2 0 0 1 2 2v7.8a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/>',
};
function picture(name) {
  const s = el("span", { class: "pic" });
  s.setAttribute("aria-hidden", "true");
  s.innerHTML = `<svg viewBox="0 0 24 24" fill="currentColor">${PICTURES[name]}</svg>`;
  return s;
}

function render() {
  drawn = true;
  document.body.classList.remove("waiting");
  for (const [id, e] of tiles) {
    if (!G.tile(layout, id)) { e.remove(); tiles.delete(id); }
  }
  for (const t of layout.tiles) {
    let e = tiles.get(t.id);
    if (!e) {
      e = el("section", { class: "tile" },
        el("div", { class: "content" }),
        el("button", { class: "away", type: "button", title: "Take off the page", ariaLabel: "Take " + titleOf(t) + " off the page" }, picture("close")),
        el("div", { class: "size", title: "Drag to resize" }));
      e.dataset.id = t.id;
      if (G.isSite(t.id)) e.classList.add("placed");
      tiles.set(t.id, e);
      grid.append(e);
      fill(t.id);
    }
    if (G.isSite(t.id) && (e.dataset.url !== t.url || e.dataset.name !== t.title)) fill(t.id); // edited, or back from an undo
    e.setAttribute("aria-label", titleOf(t));
    e.style.gridColumn = `${t.x + 1} / span ${t.w}`;
    e.style.gridRow = `${t.y + 1} / span ${t.h}`;
    e.tabIndex = arranging ? 0 : -1;
  }
  // While arranging there is always room to drop a tile lower down.
  grid.style.minHeight = arranging ? `calc(${G.rows(layout) + 3} * (var(--row) + var(--gap)))` : "";
  if (shownRows !== G.siteRows(layout) || perRow !== sitesAcross()) fill("sites"); // a resize changes how many it shows
  if (arranging) drawBar();
}

function linkFace(item, size) {
  if (item.icon) {
    const img = el("img", { alt: "", width: size, height: size, src: item.icon, draggable: false });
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

/** A row of a list: a bookmark or a visit (a link), or a bookmarks folder (opens in place). */
function row(i) {
  if (i.folder) {
    const b = el("button", { class: "link folder", type: "button" }, picture("folder"), el("span", { textContent: i.title }), picture("into"));
    b.addEventListener("click", () => { if (!arranging) openFolder(i.folder, true); });
    return b;
  }
  const face = i.icon ? linkFace(i, 16) : el("span", { class: "dot" });
  const a = el("a", { class: "link", href: i.url, title: i.url }, face, el("span", { textContent: i.title || i.url }));
  items.set(a, { site: { url: i.url, title: i.title || "" } });
  return a;
}

/** How many site tiles fit across the sites tile at its present width. */
function sitesAcross() {
  const wrap = tiles.get("sites")?.querySelector(".sites");
  const t = G.tile(layout, "sites");
  if (!t) return 0;
  const cs = getComputedStyle(document.documentElement);
  const least = parseFloat(cs.getPropertyValue("--site")) || 76;
  const gap = parseFloat(cs.getPropertyValue("--gap")) || 12;
  const width = wrap?.clientWidth || 0;
  return width ? Math.max(1, Math.floor((width + gap) / (least + gap))) : t.w;
}

function siteTile(s, place) {
  const go = el("a", { class: "go", href: s.url, title: s.search ? "Search with " + s.search.slice(1) : s.url }, el("span", { class: "face" }, linkFace(s, 32)), el("span", { class: "name", textContent: s.title }));
  // A search shortcut ("@google"): a press starts a search with that engine in the address bar.
  if (s.search) go.addEventListener("click", ev => { ev.preventDefault(); if (!arranging) ask("Fill", { label: s.search }); });
  const more = el("button", { class: "more", type: "button", title: "More", ariaLabel: "More for " + s.title }, picture("more"));
  const e = el("div", { class: "site" + (s.pinned ? " pinned" : "") }, go, more);
  e.dataset.place = place;
  items.set(e, { site: s, place });
  more.addEventListener("click", ev => {
    ev.preventDefault();
    const r = more.getBoundingClientRect();
    openMenu(siteMenu(s, place), r.left, r.bottom + 4, more);
  });
  return e;
}

function fill(id) {
  const box = tiles.get(id)?.querySelector(".content");
  if (!box) return;
  if (G.isSite(id)) {
    // A site placed as a tile of its own: the whole tile is the site.
    const t = G.tile(layout, id);
    const s = { url: t.url, title: titleOf(t), icon: icons.get(t.url) || "" };
    const e = tiles.get(id);
    e.dataset.url = t.url;
    e.dataset.name = t.title;
    const go = el("a", { class: "go", href: s.url, title: s.url }, el("span", { class: "face" }, linkFace(s, 32)), el("span", { class: "name", textContent: s.title }));
    const one = el("div", { class: "site" }, go);
    items.set(one, { site: s, tile: id });
    box.replaceChildren(one);
  } else if (id === "mark") {
    const img = el("img", { alt: "", src: "mark.png" });
    img.addEventListener("error", () => img.remove());
    box.replaceChildren(el("div", { class: "mark" }, img, el("span", { textContent: "eubrowser" })));
  } else if (id === "search") {
    if (box.firstChild) return;
    const b = el("button", { class: "search", type: "button" }, el("i", { class: "caret" }), el("span", { textContent: "Search or enter address" }));
    b.addEventListener("click", () => { if (!arranging) ask("Search", {}); });
    box.replaceChildren(b);
  } else if (id === "sites") {
    let wrap = box.querySelector(".sites");
    if (!wrap) {
      wrap = el("div", { class: "sites" });
      box.replaceChildren(wrap);
      new ResizeObserver(() => { if (perRow !== sitesAcross()) fill("sites"); }).observe(wrap);
    }
    shownRows = G.siteRows(layout);
    perRow = sitesAcross();
    capacity = shownRows * perRow;
    wrap.style.gridTemplateColumns = `repeat(${perRow}, minmax(0, 1fr))`;
    const cells = [];
    let offered = false; // one "add a site", in the first place nothing holds
    for (let i = 0; i < capacity; i++) {
      const s = data.sites[i];
      if (s) { cells.push(siteTile(s, i)); continue; }
      let c;
      if (!offered) {
        offered = true;
        c = el("button", { class: "site add", type: "button", title: "Add a site" }, el("span", { class: "face" }, picture("plus")), el("span", { class: "name", textContent: "Add a site" }));
        c.addEventListener("click", () => { if (!arranging) editSite(null, i); });
      } else {
        c = el("span", { class: "site hole" });
      }
      c.dataset.place = i;
      cells.push(c);
    }
    wrap.replaceChildren(...cells);
  } else if (id === "bookmarks") {
    const v = data.bookmarks;
    const head = el("div", { class: "head" });
    if (v && !v.top) {
      const back = el("button", { class: "back", type: "button", title: "Back", ariaLabel: "Back" }, picture("back"));
      back.addEventListener("click", () => { if (!arranging) openFolder(v.up, true); });
      head.append(back);
    }
    head.append(el("h2", { textContent: v?.title || G.TILES.bookmarks.title }));
    box.replaceChildren(el("div", { class: "list" }, head, el("div", { class: "links" }, ...(v?.items || []).map(row))));
  } else {
    box.replaceChildren(el("div", { class: "list" }, el("div", { class: "head" }, el("h2", { textContent: G.TILES[id].title })), el("div", { class: "links" }, ...(data[id] || []).map(row))));
  }
}

async function openFolder(folder, byHand = false) {
  const v = await ask("Folder", { folder: folder || null });
  if (!v || !Array.isArray(v.items)) {
    if (folder) openFolder(null, byHand); // the folder is gone: back to where the tile starts
    return;
  }
  data.bookmarks = v;
  folderAt = v.folder || null;
  fill("bookmarks");
  if (byHand) tiles.get("bookmarks")?.querySelector(".back, .link")?.focus({ preventScroll: true });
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

// ── a site's menu ─────────────────────────────────────────────────────────
function siteMenu(s, place) {
  if (s.search) {
    return [
      { label: "Unpin", act: () => ask("Unpin", { url: s.url }) },
      null,
      { label: "Arrange tiles", act: () => setArranging(true) },
    ];
  }
  return [
    s.pinned
      ? { label: "Unpin", act: () => ask("Unpin", { url: s.url }) }
      : { label: "Pin", act: () => ask("Pin", { url: s.url, title: s.title, index: place }) },
    { label: "Edit…", act: () => editSite(s, place) },
    { label: "Place on the page", act: () => placeSite(s) },
    ...openItems(s),
    { label: "Dismiss", act: () => dismiss(s, place) },
    null,
    { label: "Arrange tiles", act: () => setArranging(true) },
  ];
}
/** The menu of a bookmark or a visit. */
function linkMenu(s) {
  return [
    ...(G.tile(layout, "sites") ? [{ label: "Pin to sites", act: () => pinNew(s) }] : []),
    ...(G.placed(layout).some(t => t.url === s.url) ? [] : [{ label: "Place on the page", act: () => placeSite(s) }]),
    ...openItems(s),
    null,
    { label: "Arrange tiles", act: () => setArranging(true) },
  ];
}
/** The menu of a site placed as a tile of its own. */
function placedMenu(s, id) {
  return [
    { label: "Edit…", act: () => editSite(s, undefined, id) },
    ...openItems(s),
    { label: "Take off the page", act: () => change(G.remove(layout, id), "Taken off the page") },
    null,
    { label: "Arrange tiles", act: () => setArranging(true) },
  ];
}
function openItems(s) {
  return [
    { label: "Open in new window", act: () => ask("Open", { url: s.url, where: "window" }) },
    ...(privateWindows ? [{ label: "Open in private window", act: () => ask("Open", { url: s.url, where: "private" }) }] : []),
    { label: "Copy address", act: () => copy(s.url) },
  ];
}

let menuBack = null; // what gets the focus back when the menu closes
function openMenu(entries, x, y, from) {
  closeMenu();
  menuBack = from || document.activeElement;
  menu.replaceChildren(...entries.map(i => {
    if (!i) return el("hr");
    const b = el("button", { type: "button", role: "menuitem", textContent: i.label });
    b.addEventListener("click", () => { closeMenu(false); i.act(); });
    return b;
  }));
  menu.hidden = false;
  const r = menu.getBoundingClientRect();
  menu.style.left = Math.max(8, Math.min(x, innerWidth - r.width - 8)) + "px";
  menu.style.top = Math.max(8, Math.min(y, innerHeight - r.height - 8)) + "px";
  menu.querySelector("button")?.focus({ preventScroll: true });
}
function closeMenu(giveBack = true) {
  if (menu.hidden) return;
  menu.hidden = true;
  menu.replaceChildren();
  if (giveBack && menuBack?.isConnected) menuBack.focus({ preventScroll: true });
  menuBack = null;
}
menu.addEventListener("keydown", e => {
  const all = [...menu.querySelectorAll("button")];
  const at = all.indexOf(document.activeElement);
  if (e.key === "ArrowDown") all[(at + 1) % all.length]?.focus();
  else if (e.key === "ArrowUp") all[(at - 1 + all.length) % all.length]?.focus();
  else if (e.key === "Home") all[0]?.focus();
  else if (e.key === "End") all.at(-1)?.focus();
  else if (e.key === "Escape" || e.key === "Tab") closeMenu();
  else return;
  e.preventDefault();
  e.stopPropagation();
});
document.addEventListener("pointerdown", e => { if (!menu.hidden && !e.target.closest("#menu")) closeMenu(false); }, true);
window.addEventListener("scroll", () => closeMenu(false), true);
window.addEventListener("resize", () => closeMenu(false));
window.addEventListener("blur", e => { if (e.target === window) closeMenu(false); }); // the window's own, not a field's

/** What a site tile or a list row stands for, from anything inside it. */
function itemAt(target) {
  const node = target?.nodeType === 1 ? target : target?.parentElement;
  const e = node?.closest?.(".site, .link");
  const it = e && items.get(e);
  return it ? { ...it, element: e } : null;
}
function menuFor(it) {
  if (it.tile) return placedMenu(it.site, it.tile);
  return it.place === undefined ? linkMenu(it.site) : siteMenu(it.site, it.place);
}

// ── what a site's menu does ───────────────────────────────────────────────
/** Pin a bookmark or a visit: the first place no pinned site holds; if every place shown is pinned, one more row. */
function pinNew(s) {
  let at = G.freePlace(data.sites, capacity);
  if (at < 0) {
    at = capacity;
    const t = G.tile(layout, "sites");
    const grown = t && G.resize(layout, "sites", t.w, t.h + G.TILES.sites.stepH);
    if (grown && G.tile(grown, "sites").h > t.h) {
      layout = grown;
      save();
      render();
    }
  }
  ask("Pin", { url: s.url, title: s.title, index: at });
}

/** A site (or a bookmark, or a visit) as a tile of its own, in the first free place. */
function placeSite(s) {
  if (s.icon) icons.set(s.url, s.icon);
  const next = G.place(layout, s);
  if (next !== layout) change(next, "Placed on the page");
}

/* A change to the arrangement made from a menu. While arranging it is a step
 * like any other (the chip); otherwise the word after it offers Undo. */
function change(next, word) {
  if (arranging) { commit(next); return; }
  if (G.same(next, layout)) return;
  const before = layout;
  layout = next;
  save();
  show();
  say(word, "Undo", () => { layout = before; save(); show(); });
}

function dismiss(s, place) {
  ask("Dismiss", { url: s.url });
  say("Dismissed " + s.title, "Undo", () => ask("Undismiss", { url: s.url, title: s.title, pinned: !!s.pinned, index: place }));
}

async function copy(text) {
  try {
    await navigator.clipboard.writeText(text);
  } catch (e) {
    const t = el("textarea", { value: text });
    document.body.append(t);
    t.select();
    try { document.execCommand("copy"); } catch (err) {}
    t.remove();
  }
  say("Address copied");
}

/* The word after an act (docs/FAMILY_UI.md §14): a pill at the bottom, with
 * Undo where the act can be taken back; it goes after a while. */
let chipTimer = 0;
function say(text, action, act) {
  clearTimeout(chipTimer);
  stepShown = false;
  if (!arranging) undo = [];
  const parts = [el("span", { textContent: text })];
  if (action) {
    const b = el("button", { type: "button", textContent: action });
    b.addEventListener("click", () => { hush(); act(); });
    parts.push(b);
  }
  chip.replaceChildren(...parts);
  chip.hidden = false;
  chipTimer = setTimeout(hush, CHIP_MS);
}
function hush() {
  clearTimeout(chipTimer);
  stepShown = false;
  if (!arranging) undo = [];
  chip.hidden = true;
  chip.replaceChildren();
}
/* The chip for the arrangement's own steps: Undo alone. Each press takes one more step back. */
function offerBack() {
  if (!undo.length) { hush(); return; }
  clearTimeout(chipTimer);
  const b = el("button", { type: "button", textContent: "Undo", title: "Take the last change back" });
  b.addEventListener("click", back);
  chip.replaceChildren(b);
  chip.hidden = false;
  stepShown = true;
  chipTimer = setTimeout(hush, CHIP_MS);
}

/** A web address as typed → the address, or null. "example.org" is https://example.org/. */
export function address(typed) {
  const v = String(typed || "").trim();
  if (!v || /\s/.test(v)) return null;
  let u;
  try { u = new URL(/^[a-z][a-z0-9+.-]*:\/\//i.test(v) ? v : "https://" + v); } catch (e) { return null; }
  if ((u.protocol !== "http:" && u.protocol !== "https:") || !u.hostname) return null;
  if (!u.hostname.includes(".") && u.hostname !== "localhost") return null;
  return u.href;
}

/* Edit a site's name and address, or (s null) add one at [place]. */
let editing = null;
function editSite(s, place, tile) {
  const f = dialog.querySelector("form");
  editing = { s, place, tile };
  dialog.querySelector("h2").textContent = s ? "Edit site" : "Add a site";
  f.elements.title.value = s?.title || "";
  f.elements.url.value = s?.url || "";
  f.querySelector(".wrong").hidden = true;
  f.querySelector("[value=save]").textContent = s ? "Save" : "Add";
  dialog.showModal();
  (s ? f.elements.title : f.elements.url).focus();
}
dialog.querySelector("[value=cancel]").addEventListener("click", () => dialog.close());
dialog.querySelector("form").addEventListener("submit", e => {
  e.preventDefault();
  const f = e.target;
  const url = address(f.elements.url.value);
  f.querySelector(".wrong").hidden = !!url;
  if (!url || !editing) return;
  const title = f.elements.title.value.trim();
  const { s, place, tile } = editing;
  if (tile) change(G.renamed(layout, tile, { url, title }), "Changed");
  else if (s) ask("Edit", { was: s.url, url, title, index: place });
  else ask("Pin", { url, title, index: place });
  dialog.close();
});
dialog.addEventListener("close", () => { editing = null; });

// ── arranging ─────────────────────────────────────────────────────────────
function setArranging(on) {
  if (arranging === on) return;
  closeMenu(false);
  arranging = on;
  if (!stepShown) undo = [];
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
  offerBack();
}
/** Draw the arrangement, and fetch what a tile that has just come onto the page shows. */
function show() {
  render();
  if (kinds().some(k => !got(k))) load();
}

function back() {
  if (!undo.length) return;
  layout = undo.pop();
  save();
  show();
  offerBack();
}

function drawBar() {
  const button = (text, act, title) => {
    const b = el("button", { type: "button", textContent: text });
    if (title) b.title = title;
    b.addEventListener("click", act);
    return b;
  };
  const parts = G.removed(layout).map(id => button("+ " + G.TILES[id].title, () => commit(G.add(layout, id)), "Put back on the page"));
  if (G.tile(layout, "sites")) {
    parts.push(button("Add a site", () => {
      const free = G.freePlace(data.sites, capacity);
      editSite(null, free < 0 ? capacity : free);
    }));
  }
  if (parts.length) parts.push(el("span", { class: "gap" }));
  if (!G.isSuggested(layout)) parts.push(button("Suggested arrangement", () => commit(G.suggested()), "Back to how the page started (Undo brings yours back)"));
  parts.push(button("Done", () => setArranging(false)));
  const had = document.activeElement?.parentNode === bar ? document.activeElement.textContent : null;
  bar.replaceChildren(...parts);
  measureBar();
  if (had) ([...bar.querySelectorAll("button")].find(b => b.textContent === had) || bar.lastChild).focus({ preventScroll: true });
}

// The chip stands over the bar, however many lines the bar has.
const measureBar = () => document.body.style.setProperty("--bar", bar.offsetHeight + "px");
new ResizeObserver(measureBar).observe(bar);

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
// While arranging, a site's ICON in the sites tile is a handle on that site:
// dragged, the site comes out as a tile of its own, already in hand. (The
// rest of the sites tile moves the sites tile.)
let pull = null;
grid.addEventListener("pointerdown", e => {
  if (!arranging || e.button !== 0) return;
  const face = e.target.closest(".sites .site .face");
  const it = face && itemAt(face);
  if (it && it.place !== undefined && !it.site.search) {
    pull = { site: it.site, pointer: e.pointerId, x: e.clientX, y: e.clientY };
    try { grid.setPointerCapture(e.pointerId); } catch (err) {}
    e.preventDefault();
    return;
  }
  const tileEl = e.target.closest(".tile");
  if (!tileEl || e.target.closest(".away")) return;
  startDrag(tileEl, e, !!e.target.closest(".size"));
  e.preventDefault();
});
grid.addEventListener("pointermove", e => {
  if (pull && e.pointerId === pull.pointer && Math.hypot(e.clientX - pull.x, e.clientY - pull.y) > HOLD_SLOP) {
    const { site } = pull;
    pull = null;
    try { grid.releasePointerCapture(e.pointerId); } catch (err) {}
    if (site.icon) icons.set(site.url, site.icon);
    const origin = layout;
    const c = cell(e);
    const next = G.place(origin, site, c.x, c.y);
    const made = next !== origin && G.placed(next).find(t => t.url === site.url);
    if (!made) return;
    layout = next;
    render();
    // From here it is a tile being moved; letting go keeps it, and Undo takes the whole step back.
    drag = { id: made.id, sizing: false, before: next, origin, dx: 0, dy: 0, pointer: e.pointerId };
    const tileEl = tiles.get(made.id);
    tileEl.classList.add("held");
    try { tileEl.setPointerCapture(e.pointerId); } catch (err) {}
    return;
  }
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
  const before = drag.origin || drag.before;
  const next = keep ? layout : before;
  drag = null;
  layout = before;
  commit(next, before);
}
const endPull = e => { if (pull && e.pointerId === pull.pointer) pull = null; };
grid.addEventListener("pointerup", e => { endPull(e); drop(e, true); });
grid.addEventListener("pointercancel", e => { endPull(e); drop(e, false); });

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
    const hs = G.spec(id).stepH;
    commit(e.shiftKey ? G.resize(layout, id, t.w + step[0], t.h + step[1] * hs) : G.move(layout, id, t.x + step[0], t.y + step[1]));
  } else if (e.key === "Delete" || e.key === "Backspace") {
    commit(G.remove(layout, id));
  } else return;
  e.preventDefault();
  tiles.get(id)?.focus({ preventScroll: true });
});

document.addEventListener("keydown", e => {
  if (!arranging || dialog.open || !menu.hidden) return;
  if (e.key === "Escape") setArranging(false);
  else if (e.key === "z" && (e.ctrlKey || e.metaKey)) back();
});

// ── dragging a site (or a bookmark, or a visit) onto a place pins it there ──
// The browser's own drag of a link, so it can still be dropped on the tab
// bar or the bookmarks toolbar as from any page.
let dragged = null;
const overPlace = e => {
  const node = e.target?.nodeType === 1 ? e.target : e.target?.parentElement;
  const c = node?.closest?.(".sites .site");
  return c && c.dataset.place !== undefined ? c : null;
};
const clearOver = () => { for (const c of grid.querySelectorAll(".site.over")) c.classList.remove("over"); };
grid.addEventListener("dragstart", e => {
  endHold();
  closeMenu(false);
  if (arranging) { e.preventDefault(); return; }
  dragged = itemAt(e.target);
});
grid.addEventListener("dragover", e => {
  const c = dragged && overPlace(e);
  if (!c) return;
  e.preventDefault();
  if (e.dataTransfer) e.dataTransfer.dropEffect = "move";
  if (!c.classList.contains("over")) { clearOver(); c.classList.add("over"); }
});
grid.addEventListener("dragleave", e => { if (!overPlace(e)) clearOver(); });
grid.addEventListener("drop", e => {
  const c = dragged && overPlace(e);
  clearOver();
  if (!c) return;
  e.preventDefault();
  const place = +c.dataset.place;
  const { site, place: from } = dragged;
  dragged = null;
  if (from !== place) ask("Pin", { url: site.url, title: site.title, index: place });
});
grid.addEventListener("dragend", () => { dragged = null; clearOver(); });

// ── the hold ──────────────────────────────────────────────────────────────
// Holding still on a site, a bookmark or a visit opens its menu. Holding
// still anywhere else on the page starts arranging — and if that hold is on a
// tile, the tile is already in hand, so hold-then-drag is one gesture. The
// press that did either must not also open the link or the field under it.
let hold = null;
let swallowClick = false;
let heldAt = 0;
function endHold() { if (hold) { clearTimeout(hold.timer); hold = null; } }
document.addEventListener("pointerdown", e => {
  endHold();
  swallowClick = false;
  if (arranging || e.button !== 0 || dialog.open || e.target.closest("#bar, #arrange, #menu, #chip, .more")) return;
  const at = { clientX: e.clientX, clientY: e.clientY, pointerId: e.pointerId };
  const tileEl = e.target.closest(".tile");
  const it = itemAt(e.target);
  hold = {
    x: e.clientX, y: e.clientY,
    timer: setTimeout(() => {
      hold = null;
      swallowClick = true;
      heldAt = Date.now();
      if (it?.element.isConnected) {
        openMenu(menuFor(it), at.clientX, at.clientY, it.element.querySelector("a") || it.element);
        return;
      }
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

// A right-click (or the menu key) on a site, a bookmark or a visit: its menu.
// With Shift, and everywhere else on the page, the browser's own menu.
window.addEventListener("contextmenu", e => {
  if (Date.now() - heldAt < 800) { e.preventDefault(); return; } // a finger's hold also asks for the menu
  if (arranging || e.shiftKey || dialog.open) return;
  const it = itemAt(e.target);
  if (!it) return;
  e.preventDefault();
  endHold();
  let x = e.clientX, y = e.clientY;
  if (!x && !y) { const r = it.element.getBoundingClientRect(); x = r.left + r.width / 2; y = r.top + r.height / 2; }
  openMenu(menuFor(it), x, y, it.element.querySelector("a") || it.element);
}, true);

arrangeButton.addEventListener("click", () => setArranging(true));
// "Bring in a window": eubrowser's own list of the other programs' windows opens under the button; the one picked becomes this tab
document.getElementById("windows").addEventListener("click", e => {
  const r = e.currentTarget.getBoundingClientRect();
  ask("Windows", { x: Math.round(r.left), y: Math.round(r.top) });
});
document.addEventListener("visibilitychange", () => { if (!document.hidden && !arranging && !drag && !dragged && !dialog.open && menu.hidden) load(); });

// The first drawing waits for the browser's answer, so the page opens on the
// person's own arrangement with its sites in it: drawing the suggested one
// first showed it, empty, a moment before theirs. Should no answer come, the
// suggested one after a moment.
setTimeout(() => { if (!drawn) render(); }, 1500);
load();
