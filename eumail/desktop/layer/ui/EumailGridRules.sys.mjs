/* eumail's empty mail area as a grid the person arranges (docs/EUMAIL.md §10.4) — the arrangement, as plain data
 * and pure functions. No DOM, no Thunderbird: tests/grid_rules_test.mjs runs it in any Node.
 *
 * The same rules as eubrowser's new tab (eubrowser/desktop/layer/newtab/grid.mjs), the family's grid on the web
 * side: a grid COLS wide and as tall as it needs; a tile moved or resized keeps the place it is given and what it
 * covers goes straight down (`settle`); a tile added takes the first free place reading down. Every function
 * returns a NEW arrangement.
 *
 * The suggested arrangement is PLAIN: no tile at all (Jim, 2026-11-23: "a custom grid that starts out plain").
 * An arrangement is { v: 1, tiles: [{ id, x, y, w, h, uri? }] }; a folder's tile is "folder1"… with its folder's
 * address (`uri`), one per folder.
 */

export const COLS = 12;
export const MAX_Y = 80;

/* What can be put on the area, in the order "+" offers it. w/h: its size when added; min/max: how far it resizes. */
export const TILES = {
  unread: { title: "Unread", w: 6, h: 4, minW: 3, minH: 2, maxH: 16 },
  people: { title: "Recent from people", w: 12, h: 6, minW: 4, minH: 2, maxH: 20 },
  search: { title: "Search", w: 12, h: 1, minW: 4, minH: 1, maxH: 1 },
};
export const FOLDER = { title: "Folder", w: 6, h: 5, minW: 3, minH: 2, maxH: 20 };
export const FOLDERS_MAX = 24;
export const isFolder = id => typeof id === "string" && /^folder[0-9]{1,2}$/.test(id);
export const spec = id => (isFolder(id) ? FOLDER : TILES[id]);
const known = t => (isFolder(t.id) ? typeof t.uri === "string" && t.uri.length > 0 && t.uri.length < 2000 : Object.hasOwn(TILES, t.id));

/** Plain: nothing on the area. */
export const suggested = () => ({ v: 1, tiles: [] });

const int = (v, d) => (Number.isFinite(+v) ? Math.round(+v) : d);
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

function fit(t) {
  const k = spec(t.id);
  const w = clamp(int(t.w, k.w), k.minW, COLS);
  const h = clamp(int(t.h, k.h), k.minH, k.maxH);
  const n = { id: t.id, x: clamp(int(t.x, 0), 0, COLS - w), y: clamp(int(t.y, 0), 0, MAX_Y), w, h };
  if (isFolder(t.id)) n.uri = t.uri;
  return n;
}

const overlap = (a, b) => a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;

/* No two tiles overlap: [first] stays where it is, the others keep their place when they can, else go straight down. */
function settle(tiles, first) {
  const placed = [];
  const lead = tiles.find(t => t.id === first);
  if (lead) placed.push(lead);
  for (const t of tiles.filter(t => t.id !== first).sort((a, b) => a.y - b.y || a.x - b.x)) {
    const n = { ...t };
    for (let hit; (hit = placed.find(p => overlap(p, n))); ) n.y = hit.y + hit.h;
    placed.push(n);
  }
  return placed.sort((a, b) => a.y - b.y || a.x - b.x);
}

/** Anything stored → a valid arrangement (plain if it is not an arrangement at all). */
export function normalise(raw) {
  if (typeof raw === "string") { try { raw = JSON.parse(raw); } catch (e) { raw = null; } }
  if (!raw || typeof raw !== "object" || !Array.isArray(raw.tiles)) return suggested();
  const seen = new Set();
  const tiles = [];
  for (const t of raw.tiles) {
    if (!t || typeof t !== "object" || typeof t.id !== "string" || !known(t) || seen.has(t.id)) continue;
    if (isFolder(t.id) && seen.has("uri:" + t.uri)) continue;   // a folder is placed once
    seen.add(t.id);
    if (isFolder(t.id)) seen.add("uri:" + t.uri);
    if (tiles.length >= FOLDERS_MAX + Object.keys(TILES).length) break;
    tiles.push(fit(t));
  }
  return { v: 1, tiles: settle(tiles) };
}

export const tile = (layout, id) => layout.tiles.find(t => t.id === id) || null;
export const rows = layout => layout.tiles.reduce((m, t) => Math.max(m, t.y + t.h), 0);
export const same = (a, b) => JSON.stringify(normalise(a)) === JSON.stringify(normalise(b));
export const isSuggested = layout => normalise(layout).tiles.length === 0;
/** What is stored: nothing at all while the area is plain, so a better suggestion could still reach whoever never arranged. */
export const stored = layout => (isSuggested(layout) ? "" : JSON.stringify(normalise(layout)));

/** The tiles (not folders) that are not on the area, in the order they are offered. */
export const removed = layout => Object.keys(TILES).filter(id => !tile(layout, id));
export const folders = layout => layout.tiles.filter(t => isFolder(t.id));
export const hasFolder = (layout, uri) => folders(layout).some(t => t.uri === uri);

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

/** A tile back on the area at its usual size, in the first free place reading down. */
export function add(layout, id) {
  if (!Object.hasOwn(TILES, id) || tile(layout, id)) return layout;
  const k = TILES[id];
  return firstFree(layout, { id, x: 0, y: 0, w: k.w, h: k.h });
}
/** A folder's tile (its address); a folder already there, or one more than FOLDERS_MAX, changes nothing. */
export function addFolder(layout, uri) {
  if (typeof uri !== "string" || !uri || hasFolder(layout, uri) || folders(layout).length >= FOLDERS_MAX) return layout;
  let n = 1;
  while (tile(layout, "folder" + n)) n++;
  return firstFree(layout, { id: "folder" + n, uri, x: 0, y: 0, w: FOLDER.w, h: FOLDER.h });
}

function firstFree(layout, n) {
  for (let y = 0; y <= MAX_Y; y++) {
    for (let x = 0; x + n.w <= COLS; x++) {
      const at = { ...n, x, y };
      if (!layout.tiles.some(t => overlap(t, at))) return { v: 1, tiles: settle([...layout.tiles.map(t => ({ ...t })), at]) };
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
