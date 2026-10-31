// IndexedDB, kept tiny. Stores:
//   tiles   — Overpass results per tile key, with fetchedAt
//   areas   — country/subdivision codes per coarse cell, with fetchedAt
//   google  — cached Google fields per place id, with fetchedAt per tier
//   links   — OSM key ↔ Google place id (permanent; place ids may be stored indefinitely)
//   kv      — settings and small state
// Everything stays on this device; the shared group cache lives in the proxy.

const DB_NAME = 'eumaps';
const DB_VERSION = 1;

let dbPromise = null;
const OPEN_TIMEOUT_MS = 2500;

// If IndexedDB is missing, blocked or just never answers (private windows,
// some embedded browsers), every helper degrades to "no cache" rather than
// holding the app at boot.
function open() {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') { reject(new Error('IndexedDB unavailable')); return; }
    const timer = setTimeout(() => reject(new Error('IndexedDB did not open in time')), OPEN_TIMEOUT_MS);
    let req;
    try { req = indexedDB.open(DB_NAME, DB_VERSION); } catch (e) { clearTimeout(timer); reject(e); return; }
    req.onupgradeneeded = () => {
      const db = req.result;
      for (const name of ['tiles', 'areas', 'google', 'links', 'kv']) {
        if (!db.objectStoreNames.contains(name)) db.createObjectStore(name);
      }
    };
    req.onsuccess = () => { clearTimeout(timer); resolve(req.result); };
    req.onerror = () => { clearTimeout(timer); reject(req.error); };
    req.onblocked = () => { clearTimeout(timer); reject(new Error('IndexedDB blocked')); };
  });
  dbPromise.catch(() => { setTimeout(() => { dbPromise = null; }, 10000); }); // try again later
  return dbPromise;
}

function tx(store, mode, fn) {
  return open().then(
    (db) =>
      new Promise((resolve, reject) => {
        const t = db.transaction(store, mode);
        const s = t.objectStore(store);
        const out = fn(s);
        t.oncomplete = () => resolve(out && out.result !== undefined ? out.result : out);
        t.onerror = () => reject(t.error);
        t.onabort = () => reject(t.error);
      }),
  );
}

export const db = {
  async get(store, key) {
    try {
      return await new Promise((resolve, reject) => {
        open().then((d) => {
          const r = d.transaction(store, 'readonly').objectStore(store).get(key);
          r.onsuccess = () => resolve(r.result);
          r.onerror = () => reject(r.error);
        }, reject);
      });
    } catch { return undefined; }
  },
  async getMany(store, keys) {
    const out = new Map();
    try {
      await new Promise((resolve, reject) => {
        open().then((d) => {
          const s = d.transaction(store, 'readonly').objectStore(store);
          let pending = keys.length;
          if (!pending) return resolve();
          for (const k of keys) {
            const r = s.get(k);
            r.onsuccess = () => { if (r.result !== undefined) out.set(k, r.result); if (--pending === 0) resolve(); };
            r.onerror = () => { if (--pending === 0) resolve(); };
          }
        }, reject);
      });
    } catch { /* fall through */ }
    return out;
  },
  async set(store, key, value) {
    try { await tx(store, 'readwrite', (s) => s.put(value, key)); } catch { /* storage may be unavailable */ }
  },
  async setMany(store, entries) {
    try { await tx(store, 'readwrite', (s) => { for (const [k, v] of entries) s.put(v, k); }); } catch { /* ignore */ }
  },
  async delete(store, key) {
    try { await tx(store, 'readwrite', (s) => s.delete(key)); } catch { /* ignore */ }
  },
  async clear(store) {
    try { await tx(store, 'readwrite', (s) => s.clear()); } catch { /* ignore */ }
  },
  async count(store) {
    try { return await tx(store, 'readonly', (s) => s.count()); } catch { return 0; }
  },
  async keys(store) {
    try { return await tx(store, 'readonly', (s) => s.getAllKeys()); } catch { return []; }
  },
  async all(store) {
    try { return await tx(store, 'readonly', (s) => s.getAll()); } catch { return []; }
  },
};

/** Small typed helpers for settings. */
export const settings = {
  async get(key, fallback) {
    const v = await db.get('kv', key);
    return v === undefined ? fallback : v;
  },
  async set(key, value) { return db.set('kv', key, value); },
};
