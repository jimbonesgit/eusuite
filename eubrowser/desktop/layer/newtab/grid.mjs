/* eubrowser's new tab — the arrangement, as plain data and pure functions.
 *
 * No DOM and no browser here, so tests/newtab_grid_test.mjs can run it as it
 * is. An arrangement is { v: 1, tiles: [{ id, x, y, w, h }] } on a grid COLS
 * wide and as tall as it needs; a tile that is not in the list is not shown
 * (it can be added back). Every function returns a NEW arrangement.
 *
 * The same for the list of sites the Sites tile shows (pinAt, unpinned,
 * merged, freePlace, at the end).
 */

export const COLS = 12;
export const MAX_Y = 60;

/* What can sit on the page, in the order "add back" offers it. w/h: the size
 * it takes when added; min/maxH: how far it can be resized; stepH: heights it
 * snaps to (a row of site tiles is two grid rows tall). */
export const TILES = {
  search:    { title: "Search",           w: 8,  h: 1, minW: 3, minH: 1, maxH: 1,  stepH: 1 },
  sites:     { title: "Sites",            w: 10, h: 4, minW: 2, minH: 2, maxH: 12, stepH: 2 },
  bookmarks: { title: "Bookmarks",        w: 10, h: 3, minW: 3, minH: 2, maxH: 12, stepH: 1 },
  visited:   { title: "Recently visited", w: 5,  h: 4, minW: 3, minH: 2, maxH: 12, stepH: 1 },
  mark:      { title: "eubrowser",        w: 4,  h: 2, minW: 2, minH: 1, maxH: 3,  stepH: 1 },
};

/* Names a tile had in an earlier build → its name now. */
const WAS = { shortcuts: "sites" };

/** The arrangement a new tab starts with: search, two rows of the person's sites, their bookmarks. */
export function suggested() {
  return {
    v: 1,
    tiles: [
      { id: "search", x: 2, y: 0, w: 8, h: 1 },
      { id: "sites", x: 1, y: 2, w: 10, h: 4 },
      { id: "bookmarks", x: 1, y: 6, w: 10, h: 3 },
    ],
  };
}

const int = (v, d) => (Number.isFinite(+v) ? Math.round(+v) : d);
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

function fit(t) {
  const k = TILES[t.id];
  const w = clamp(int(t.w, k.w), k.minW, COLS);
  let h = clamp(int(t.h, k.h), k.minH, k.maxH);
  h = Math.max(k.minH, h - (h % k.stepH));
  return { id: t.id, x: clamp(int(t.x, 0), 0, COLS - w), y: clamp(int(t.y, 0), 0, MAX_Y), w, h };
}

const overlap = (a, b) => a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;

/* No two tiles overlap: [first] stays exactly where it is, the others keep
 * their place when they can and otherwise go straight down, top ones first. */
function settle(tiles, first) {
  const placed = [];
  const rest = tiles.filter(t => t.id !== first).sort((a, b) => a.y - b.y || a.x - b.x);
  const lead = tiles.find(t => t.id === first);
  if (lead) placed.push(lead);
  for (const t of rest) {
    const n = { ...t };
    for (let hit; (hit = placed.find(p => overlap(p, n))); ) n.y = hit.y + hit.h;
    placed.push(n);
  }
  return placed.sort((a, b) => a.y - b.y || a.x - b.x);
}

/** Anything stored or handed over → a valid arrangement (the suggested one if it is not an arrangement at all). */
export function normalise(raw) {
  if (!raw || typeof raw !== "object" || !Array.isArray(raw.tiles)) return suggested();
  const seen = new Set();
  const tiles = [];
  for (const one of raw.tiles) {
    if (!one || typeof one !== "object") continue;
    const t = Object.hasOwn(WAS, one.id) ? { ...one, id: WAS[one.id] } : one;
    if (!Object.hasOwn(TILES, t.id) || seen.has(t.id)) continue;
    seen.add(t.id);
    tiles.push(fit(t));
  }
  return { v: 1, tiles: settle(tiles) };
}

export const tile = (layout, id) => layout.tiles.find(t => t.id === id) || null;
export const rows = layout => layout.tiles.reduce((m, t) => Math.max(m, t.y + t.h), 0);
export const same = (a, b) => JSON.stringify(normalise(a)) === JSON.stringify(normalise(b));
export const isSuggested = layout => same(layout, suggested());

/** The tiles that are not on the page, in the order they are offered. */
export const removed = layout => Object.keys(TILES).filter(id => !tile(layout, id));

function change(layout, id, next) {
  if (!tile(layout, id)) return layout;
  const tiles = layout.tiles.map(t => (t.id === id ? fit({ ...t, ...next }) : { ...t }));
  return { v: 1, tiles: settle(tiles, id) };
}

export const move = (layout, id, x, y) => change(layout, id, { x, y });

export function resize(layout, id, w, h) {
  const t = tile(layout, id);
  if (!t) return layout;
  return change(layout, id, { w: clamp(int(w, t.w), 1, COLS - t.x), h });
}

export const remove = (layout, id) => ({ v: 1, tiles: layout.tiles.filter(t => t.id !== id).map(t => ({ ...t })) });

/** Back on the page at its usual size, in the first free place reading down the page. */
export function add(layout, id) {
  if (!Object.hasOwn(TILES, id) || tile(layout, id)) return layout;
  const k = TILES[id];
  const n = { id, x: 0, y: 0, w: k.w, h: k.h };
  for (let y = 0; y <= MAX_Y; y++) {
    for (let x = 0; x + n.w <= COLS; x++) {
      const at = { ...n, x, y };
      if (!layout.tiles.some(t => overlap(t, at))) {
        return { v: 1, tiles: settle([...layout.tiles.map(t => ({ ...t })), at]) };
      }
    }
  }
  return layout;
}

/** The grid cell under a point. box: the grid's { left, top, width }; rowH and gap in px. */
export function cellAt(px, py, box, rowH, gap) {
  const colW = (box.width - gap * (COLS - 1)) / COLS;
  return {
    x: clamp(Math.floor((px - box.left + gap / 2) / (colW + gap)), 0, COLS - 1),
    y: clamp(Math.floor((py - box.top + gap / 2) / (rowH + gap)), 0, MAX_Y),
  };
}

/** How many rows of site tiles the sites tile shows (0 when it is not on the page). */
export function siteRows(layout) {
  const t = tile(layout, "sites");
  return t ? Math.floor(t.h / TILES.sites.stepH) : 0;
}

/* ── the sites: pinned ones keep their place, the most visited fill the rest ──
 *
 * The browser side and the page both use these, so the page can show what a
 * change will do before the browser has answered. A place is an index into
 * the list of pinned sites, which has holes (null) where nothing is pinned.
 */

/** [pins] with [site] put at [index]. What stood there, and its neighbours up to the first hole, move one along:
 * towards the place the site itself left if it was pinned before that (so moving one reorders the rest), else to the right. */
export function pinAt(pins, site, index) {
  const from = pins.findIndex(p => p && p.url === site.url);
  const out = pins.map(p => (p && p.url !== site.url ? p : null));
  const at = Math.max(0, Math.min(Number.isInteger(index) ? index : 0, 400));
  while (out.length <= at) out.push(null);
  if (out[at]) {
    const step = from >= 0 && from < at ? -1 : 1;
    let hole = at;
    while (out[hole]) hole += step;
    for (let i = hole; i !== at; i -= step) out[i] = out[i - step];
  }
  out[at] = site;
  return trimmed(out);
}

/** [pins] without the site at [url]; the others stay exactly where they are. */
export const unpinned = (pins, url) => trimmed(pins.map(p => (p && p.url !== url ? p : null)));

function trimmed(pins) {
  const out = pins.map(p => p || null);
  while (out.length && !out[out.length - 1]) out.pop();
  return out;
}

/** What the sites tile shows: each pinned site at its place, the rest filled in order from [frequent]; null = an empty place before a later pin. */
export function merged(pins, frequent, max) {
  const rest = [...frequent];
  const out = [];
  for (let i = 0; i < max && (i < pins.length || rest.length); i++) out.push(pins[i] || rest.shift() || null);
  return trimmed(out);
}

/** The first place among the first [capacity] that no pinned site holds (-1: every one is pinned). */
export function freePlace(sites, capacity) {
  for (let i = 0; i < capacity; i++) if (!sites[i] || !sites[i].pinned) return i;
  return -1;
}
