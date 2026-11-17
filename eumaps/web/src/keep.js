// Kept areas: places fetched live, held on this device like a small baked region.
//
// A live tile is normally reused for a week and then refreshed. A tile of a KEPT area is
// never asked for again by itself and survives "Clear cached map data" — so the places of
// a trip stay searchable with no connection at all. Keeping costs no request: it marks
// what a search already brought. The list of kept areas lives in the `kv` store.
// (The MAP PICTURE of a kept area is not kept — tiles come from the tile host. Without a
// connection the places are dots on plain ground, and the list works in full.)

import { db } from './db.js';
import { tilesForBounds } from './overpass.js';

const KEY = 'keptAreas';

/** [{ id, name, bounds, tiles: [key], places, keptAt }] */
export async function keptAreas(store = db) { return (await store.get('kv', KEY)) || []; }

/** Keep every tile of `bounds` that is on the device. Returns the record, or null when nothing is there to keep. */
export async function keepArea({ name, bounds, now = Date.now() }, store = db) {
  const tileKeys = tilesForBounds(bounds).map((t) => t.key);
  const cached = await store.getMany('tiles', tileKeys);
  if (!cached.size) return null;
  // The other kinds of place searched for here (overpass.js generalKey: "g/<kind>/<tile>") are kept with the area.
  const inArea = new Set(tileKeys);
  const others = (await store.keys?.('tiles') || []).filter((k) => typeof k === 'string' && k.startsWith('g/') && inArea.has(k.split('/').slice(2).join('/')));
  for (const [k, c] of await store.getMany('tiles', others)) cached.set(k, c);
  const ids = new Set();
  for (const c of cached.values()) for (const e of c.elements || []) ids.add(`${e.type[0]}${e.id}`);
  await store.setMany('tiles', [...cached].map(([k, c]) => [k, { ...c, kept: true }]));
  const record = { id: `k${now}`, name: name || 'Kept area', bounds, tiles: [...cached.keys()], places: ids.size, keptAt: now };
  await store.set('kv', KEY, [...(await keptAreas(store)), record]);
  return record;
}

/** Let an area go: its tiles become ordinary cache again (unless another kept area holds them). */
export async function removeKept(id, store = db) {
  const list = await keptAreas(store);
  const gone = list.find((r) => r.id === id);
  if (!gone) return list;
  const rest = list.filter((r) => r.id !== id);
  const held = new Set(rest.flatMap((r) => r.tiles));
  const free = await store.getMany('tiles', gone.tiles.filter((k) => !held.has(k)));
  await store.setMany('tiles', [...free].map(([k, c]) => { const { kept, ...plain } = c; return [k, plain]; }));
  await store.set('kv', KEY, rest);
  return rest;
}

/** "Clear cached map data": everything but the kept areas. Returns how many tiles stayed. */
export async function clearUnkept(store = db) {
  const keys = await store.keys('tiles');
  const all = await store.getMany('tiles', keys);
  let stayed = 0;
  for (const k of keys) { if (all.get(k)?.kept) stayed++; else await store.delete('tiles', k); }
  return stayed;
}

/** Is this point inside a kept area? */
export function keptAt(list, lat, lon) {
  return list.find((r) => lat >= r.bounds.south && lat <= r.bounds.north && lon >= r.bounds.west && lon <= r.bounds.east) || null;
}
