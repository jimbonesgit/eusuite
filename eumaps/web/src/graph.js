// The on-device walk/bike graph: baked by bake/bake_graph.py beside the food layer
// (<food layer>/graph/index.json + graph/12/<x>/<y>.bin), read here, and swept ONCE from
// the origin (Dijkstra) so that every listed place gets its minutes at the same time.
// The way to one place comes out of the same sweep. Nobody is asked anything.
//
// No DOM in here: the same code runs in the page and in a Web Worker (routeworker.js).
// The file format is described in bake/bake_graph.py, whose decode() is this file's twin.

export const BUNDLE_ZOOM = 12;
const SUB = 16;                              // bits of position inside a tile
const WORLD = 2 ** (BUNDLE_ZOOM + SUB);      // world positions run 0 … WORLD
const EARTH_M = 40075016.686;

export const FLAG = { FOOT: 1, BIKE_FWD: 2, BIKE_BACK: 4, STEPS: 8, UNPAVED: 16, PATH: 32 };

/** The speeds every minute is worked out with — one place, stated in the legend. */
export const SPEEDS = { walkKmh: 4.8, stepsKmh: 2.4, bikeKmh: 15, bikeUnpavedKmh: 10 };

// ── positions ─────────────────────────────────────────────────────────────
export function lonToWorld(lon) { return ((lon + 180) / 360) * WORLD; }
export function latToWorld(lat) {
  const r = (Math.max(-85.05, Math.min(85.05, lat)) * Math.PI) / 180;
  return ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * WORLD;
}
export function worldToLon(x) { return (x / WORLD) * 360 - 180; }
export function worldToLat(y) { return (Math.atan(Math.sinh(Math.PI * (1 - (2 * y) / WORLD))) * 180) / Math.PI; }
/** Metres per world unit at a latitude (the map stretches away from the equator). */
export function metresPerUnit(lat) { return (EARTH_M * Math.cos((lat * Math.PI) / 180)) / WORLD; }

/** The z12 bundle keys ("x/y") whose tiles touch a box of lon/lat. */
export function bundleKeysFor(b) {
  const n = 2 ** BUNDLE_ZOOM;
  const x0 = Math.floor((lonToWorld(b.west) / WORLD) * n), x1 = Math.floor((lonToWorld(b.east) / WORLD) * n);
  const y0 = Math.floor((latToWorld(b.north) / WORLD) * n), y1 = Math.floor((latToWorld(b.south) / WORLD) * n);
  const out = [];
  for (let x = Math.max(0, x0); x <= Math.min(n - 1, x1); x++) for (let y = Math.max(0, y0); y <= Math.min(n - 1, y1); y++) out.push(`${x}/${y}`);
  return out;
}

// ── reading a bundle ──────────────────────────────────────────────────────
/** A bundle as served: gzip-wrapped (unwrapped here) or already plain (a host that unwrapped it). */
export async function gunzip(buf) {
  const u = new Uint8Array(buf);
  if (u.length < 2 || u[0] !== 0x1f || u[1] !== 0x8b) return u;
  const stream = new Blob([u]).stream().pipeThrough(new DecompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

/** n items of `size` bytes stored low-bytes-first → a typed array. */
function unshuffle(u, off, n, size, Type) {
  const out = new Type(n);
  if (size === 1) { out.set(u.subarray(off, off + n)); return out; }
  const bytes = new Uint8Array(out.buffer);
  for (let p = 0; p < size; p++) { const src = off + p * n; for (let i = 0; i < n; i++) bytes[i * size + p] = u[src + i]; }
  return out;
}

/** One bundle's plain bytes → its arrays. Throws on anything that is not a bundle. */
export function decodeBundle(u) {
  if (u.length < 40 || u[0] !== 0x45 || u[1] !== 0x55 || u[2] !== 0x47 || u[3] !== 0x52 || u[4] !== 1) throw new Error('not an eumaps graph bundle');
  const h = new DataView(u.buffer, u.byteOffset, 40);
  const [x, y, nOwn, nFor, nE, nG, nNames, nBytes] = [8, 12, 16, 20, 24, 28, 32, 36].map((o) => h.getUint32(o, true));
  let off = 40;
  const take = (n, size, Type) => { const a = unshuffle(u, off, n, size, Type); off += n * size; return a; };
  const b = { zoom: u[5], x, y, nOwn };
  b.ownX = take(nOwn, 2, Uint16Array); b.ownY = take(nOwn, 2, Uint16Array);
  b.forX = take(nFor, 4, Uint32Array); b.forY = take(nFor, 4, Uint32Array);
  b.a = take(nE, 4, Uint32Array); for (let i = 1; i < nE; i++) b.a[i] += b.a[i - 1];
  b.b = take(nE, 4, Uint32Array);
  b.len = take(nE, 2, Uint16Array); b.flags = take(nE, 1, Uint8Array); b.name = take(nE, 2, Uint16Array); b.gcount = take(nE, 2, Uint16Array);
  b.gdx = take(nG, 4, Int32Array); b.gdy = take(nG, 4, Int32Array);
  if (off + nBytes !== u.length) throw new Error('graph bundle is cut short');
  b.names = [''].concat(nNames ? new TextDecoder().decode(u.subarray(off, off + nBytes)).split('\n') : []);
  return b;
}

// ── joining bundles into one graph ────────────────────────────────────────
const CELL_SHIFT = 10;                       // snapping grid: 1024 world units ≈ 100 m at 50° N

/**
 * Several bundles as ONE graph. A junction on a tile's edge is "own" in its tile's bundle
 * and "foreign" in the neighbour whose edge reaches it; both name the same world position,
 * and that is how they are joined (own junctions are sorted, so it is a binary search).
 */
export function joinBundles(bundles) {
  const byTile = new Map(bundles.map((b, i) => [`${b.x}/${b.y}`, i]));
  const base = []; let n = 0, m = 0, g = 0;
  for (const b of bundles) { base.push(n); n += b.nOwn; m += b.a.length; g += b.gdx.length; }
  // Foreign junctions whose own bundle is not loaded become junctions of their own (a dead end).
  const loose = new Map();
  const forIx = bundles.map((b) => {
    const out = new Int32Array(b.forX.length);
    for (let i = 0; i < out.length; i++) {
      const gx = b.forX[i], gy = b.forY[i];
      const t = byTile.get(`${gx >>> SUB}/${gy >>> SUB}`);
      let v = -1;
      if (t !== undefined) {
        const o = bundles[t], lx = gx & 0xffff, ly = gy & 0xffff;
        let lo = 0, hi = o.nOwn - 1;
        while (lo <= hi) { const mid = (lo + hi) >> 1; const d = o.ownX[mid] - lx || o.ownY[mid] - ly; if (d === 0) { v = base[t] + mid; break; } if (d < 0) lo = mid + 1; else hi = mid - 1; }
      }
      if (v < 0) { const k = gx * WORLD + gy; v = loose.get(k); if (v === undefined) { v = n + loose.size; loose.set(k, v); } }
      out[i] = v;
    }
    return out;
  });
  const N = n + loose.size;
  const G = { n: N, m, vx: new Int32Array(N), vy: new Int32Array(N), ea: new Int32Array(m), eb: new Int32Array(m), elen: new Uint16Array(m), eflags: new Uint8Array(m), ename: new Int32Array(m), egOff: new Int32Array(m + 1), gx: new Int32Array(g), gy: new Int32Array(g), names: [''] };
  for (const [k, v] of loose) { G.vx[v] = Math.floor(k / WORLD); G.vy[v] = k % WORLD; }
  let e = 0, gp = 0;
  bundles.forEach((b, bi) => {
    const ox = b.x * 65536, oy = b.y * 65536, nameBase = G.names.length - 1;
    for (let i = 0; i < b.nOwn; i++) { G.vx[base[bi] + i] = ox + b.ownX[i]; G.vy[base[bi] + i] = oy + b.ownY[i]; }
    for (let i = 1; i < b.names.length; i++) G.names.push(b.names[i]);
    let q = 0;
    for (let i = 0; i < b.a.length; i++, e++) {
      const a = base[bi] + b.a[i];
      G.ea[e] = a; G.eb[e] = b.b[i] < b.nOwn ? base[bi] + b.b[i] : forIx[bi][b.b[i] - b.nOwn];
      G.elen[e] = b.len[i]; G.eflags[e] = b.flags[i]; G.ename[e] = b.name[i] ? nameBase + b.name[i] : 0;
      G.egOff[e] = gp;
      let px = G.vx[a], py = G.vy[a];
      for (let k = 0; k < b.gcount[i]; k++, q++, gp++) { px += b.gdx[q]; py += b.gdy[q]; G.gx[gp] = px; G.gy[gp] = py; }
    }
  });
  G.egOff[m] = gp;
  // Who meets at each junction (both ends of every edge).
  const deg = new Int32Array(N + 1);
  for (let i = 0; i < m; i++) { deg[G.ea[i] + 1]++; deg[G.eb[i] + 1]++; }
  for (let i = 0; i < N; i++) deg[i + 1] += deg[i];
  G.adjStart = deg; G.adj = new Int32Array(2 * m);
  const fill = deg.slice(0, N);
  for (let i = 0; i < m; i++) { G.adj[fill[G.ea[i]]++] = i; G.adj[fill[G.eb[i]]++] = i; }
  // Which junctions hang together. OSM is full of small islands — a footpath across a square
  // that touches no street, an indoor passage — and a sweep begun on one reaches nothing.
  G.comp = new Int32Array(N).fill(-1); G.compSize = [];
  const stack = [];
  for (let s = 0; s < N; s++) {
    if (G.comp[s] >= 0) continue;
    const c = G.compSize.length; let size = 0;
    G.comp[s] = c; stack.push(s);
    while (stack.length) {
      const v = stack.pop(); size++;
      for (let k = G.adjStart[v]; k < G.adjStart[v + 1]; k++) { const e = G.adj[k], u = G.ea[e] === v ? G.eb[e] : G.ea[e]; if (G.comp[u] < 0) { G.comp[u] = c; stack.push(u); } }
    }
    G.compSize.push(size);
  }
  buildGrid(G);
  return G;
}

/** The points of an edge, start to end, as a flat [x0, y0, x1, y1, …] (world positions). */
export function edgePoints(G, e) {
  const out = [G.vx[G.ea[e]], G.vy[G.ea[e]]];
  for (let k = G.egOff[e]; k < G.egOff[e + 1]; k++) out.push(G.gx[k], G.gy[k]);
  out.push(G.vx[G.eb[e]], G.vy[G.eb[e]]);
  return out;
}

/** A grid over the graph's ground: for each cell, the edges passing through it (for snapping). */
function buildGrid(G) {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (let i = 0; i < G.n; i++) { if (G.vx[i] < x0) x0 = G.vx[i]; if (G.vx[i] > x1) x1 = G.vx[i]; if (G.vy[i] < y0) y0 = G.vy[i]; if (G.vy[i] > y1) y1 = G.vy[i]; }
  if (!G.n) { x0 = y0 = 0; x1 = y1 = 0; }
  const cx0 = x0 >> CELL_SHIFT, cy0 = y0 >> CELL_SHIFT;
  const cols = (x1 >> CELL_SHIFT) - cx0 + 1, rows = (y1 >> CELL_SHIFT) - cy0 + 1;
  const cellOf = (x, y) => { const c = (x >> CELL_SHIFT) - cx0, r = (y >> CELL_SHIFT) - cy0; return c < 0 || r < 0 || c >= cols || r >= rows ? -1 : r * cols + c; };
  const half = 1 << (CELL_SHIFT - 1);
  // Walk every edge's shape in half-cell strides; `visit` gets (cell, edge) once per run of the same cell.
  const walk = (visit) => {
    for (let e = 0; e < G.m; e++) {
      const p = edgePoints(G, e);
      let last = -2;
      for (let i = 0; i + 3 < p.length; i += 2) {
        const dx = p[i + 2] - p[i], dy = p[i + 3] - p[i + 1];
        const steps = Math.max(1, Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / half));
        for (let s = 0; s <= steps; s++) { const c = cellOf(Math.round(p[i] + (dx * s) / steps), Math.round(p[i + 1] + (dy * s) / steps)); if (c !== last && c >= 0) { visit(c, e); last = c; } }
      }
    }
  };
  const start = new Int32Array(cols * rows + 1);
  walk((c) => { start[c + 1]++; });
  for (let i = 0; i < cols * rows; i++) start[i + 1] += start[i];
  const items = new Int32Array(start[cols * rows]);
  const fill = start.slice(0, cols * rows);
  walk((c, e) => { items[fill[c]++] = e; });
  G.grid = { cx0, cy0, cols, rows, start, items };
}

// ── costs ─────────────────────────────────────────────────────────────────
/** Seconds per metre along an edge, [a → b, b → a]; Infinity = not that way, in that mode. */
export function costsFor(mode, speeds = SPEEDS) {
  const walk = 3.6 / speeds.walkKmh, steps = 3.6 / speeds.stepsKmh, bike = 3.6 / speeds.bikeKmh, loose = 3.6 / speeds.bikeUnpavedKmh;
  const fwd = new Float32Array(64), back = new Float32Array(64);
  for (let f = 0; f < 64; f++) {
    const onFoot = f & FLAG.FOOT ? (f & FLAG.STEPS ? steps : walk) : Infinity;
    if (mode === 'bike') {
      // Ridden where riding is allowed that way; pushed (at walking pace) where only walking is.
      const ride = f & FLAG.STEPS ? Infinity : f & FLAG.UNPAVED ? loose : bike;
      fwd[f] = f & FLAG.BIKE_FWD ? Math.min(ride, onFoot) : onFoot;
      back[f] = f & FLAG.BIKE_BACK ? Math.min(ride, onFoot) : onFoot;
    } else { fwd[f] = onFoot; back[f] = onFoot; }
  }
  return { fwd, back, walk };
}

// ── snapping a point to the nearest way ───────────────────────────────────
/** A point further than this from every usable way is not on the network (a missing bundle, an unmapped yard). */
export const SNAP_MAX_M = 150;
/** A way this much further off than the nearest one is still preferred when far more of the network hangs on it. */
export const SNAP_PREFER_M = 50;

/**
 * The nearest point on a usable way: { e, t, d, x, y, comp } — the edge, how far along it
 * (0 at its start … 1 at its end, by length), metres off it, the point itself, and which
 * connected part of the network it belongs to. null when no way is within SNAP_MAX_M (the
 * place is then left to the estimate).
 *
 * `comp` ≥ 0 (a PLACE): only ways of that part count — the part the sweep's origin is on;
 * anything else cannot be reached anyway. `comp` < 0 (the ORIGIN): of the parts with a way
 * within SNAP_PREFER_M of the nearest one, the LARGEST wins — standing on a little path in
 * a square, the sweep starts from the street beside it, not from the path that leads nowhere.
 */
export function snap(G, x, y, costs, mPerUnit, comp = -1) {
  const g = G.grid;
  const c = (x >> CELL_SHIFT) - g.cx0, r = (y >> CELL_SHIFT) - g.cy0;
  let best = null, bestD = Infinity;
  const perComp = new Map(); // the nearest way of each part (origin only)
  const seen = new Set();
  for (let ring = 1; ring <= 3 && !best; ring++) {
    for (let rr = r - ring; rr <= r + ring; rr++) {
      if (rr < 0 || rr >= g.rows) continue;
      for (let cc = c - ring; cc <= c + ring; cc++) {
        if (cc < 0 || cc >= g.cols) continue;
        const cell = rr * g.cols + cc;
        for (let k = g.start[cell]; k < g.start[cell + 1]; k++) {
          const e = g.items[k];
          if (seen.has(e)) continue;
          seen.add(e);
          const f = G.eflags[e] & 63;
          if (!isFinite(costs.fwd[f]) && !isFinite(costs.back[f])) continue;
          const ec = G.comp[G.ea[e]];
          if (comp >= 0 && ec !== comp) continue;
          const p = edgePoints(G, e);
          let total = 0, at = 0, bx = 0, by = 0, bd = Infinity;
          for (let i = 0; i + 3 < p.length; i += 2) {
            const dx = p[i + 2] - p[i], dy = p[i + 3] - p[i + 1], len = Math.hypot(dx, dy);
            const u = len ? Math.max(0, Math.min(1, ((x - p[i]) * dx + (y - p[i + 1]) * dy) / (len * len))) : 0;
            const qx = p[i] + dx * u, qy = p[i + 1] + dy * u, d = Math.hypot(x - qx, y - qy);
            if (d < bd) { bd = d; bx = qx; by = qy; at = total + len * u; }
            total += len;
          }
          const cand = { e, t: total ? at / total : 0, d: bd * mPerUnit, x: bx, y: by, comp: ec };
          if (bd < bestD) { bestD = bd; best = cand; }
          if (comp < 0) { const was = perComp.get(ec); if (!was || cand.d < was.d) perComp.set(ec, cand); }
        }
      }
    }
  }
  if (!best || best.d > SNAP_MAX_M) return null;
  if (comp < 0) for (const cand of perComp.values()) if (cand.d <= Math.min(SNAP_MAX_M, bestD * mPerUnit + SNAP_PREFER_M) && G.compSize[cand.comp] > G.compSize[best.comp]) best = cand;
  return best;
}

// ── the sweep ─────────────────────────────────────────────────────────────
/**
 * Dijkstra outward from one point until `maxS` seconds. Returns { time, metres, via, from }:
 * for every junction the seconds and metres to it, and the edge it was reached by (−1 = from
 * the origin itself). null when the origin is not near any usable way.
 */
export function sweep(G, origin, mode, { speeds = SPEEDS, maxS = 3600 } = {}) {
  const costs = costsFor(mode, speeds);
  const ox = Math.round(lonToWorld(origin.lon)), oy = Math.round(latToWorld(origin.lat));
  const mpu = metresPerUnit(origin.lat);
  const from = snap(G, ox, oy, costs, mpu);
  if (!from) return null;
  const time = new Float32Array(G.n).fill(Infinity), metres = new Float32Array(G.n), via = new Int32Array(G.n).fill(-2);
  // A binary heap of (seconds, junction); a junction may sit in it twice — the stale one is skipped.
  let cap = 1024, size = 0, hk = new Float32Array(cap), hv = new Int32Array(cap);
  const push = (k, v) => {
    if (size === cap) { cap *= 2; const nk = new Float32Array(cap), nv = new Int32Array(cap); nk.set(hk); nv.set(hv); hk = nk; hv = nv; }
    let i = size++;
    while (i > 0) { const p = (i - 1) >> 1; if (hk[p] <= k) break; hk[i] = hk[p]; hv[i] = hv[p]; i = p; }
    hk[i] = k; hv[i] = v;
  };
  const pop = () => {
    const top = hv[0]; const k = hk[--size], v = hv[size];
    let i = 0;
    for (;;) { let c = 2 * i + 1; if (c >= size) break; if (c + 1 < size && hk[c + 1] < hk[c]) c++; if (hk[c] >= k) break; hk[i] = hk[c]; hv[i] = hv[c]; i = c; }
    hk[i] = k; hv[i] = v;
    return top;
  };
  const off = from.d * costs.walk;                    // getting from the spot to the way, on foot
  const f0 = G.eflags[from.e] & 63, len0 = G.elen[from.e];
  const seed = (v, s, m) => { if (isFinite(s) && s < time[v]) { time[v] = s; metres[v] = m; via[v] = -1; push(s, v); } };
  seed(G.ea[from.e], off + from.t * len0 * costs.back[f0], from.d + from.t * len0);
  seed(G.eb[from.e], off + (1 - from.t) * len0 * costs.fwd[f0], from.d + (1 - from.t) * len0);
  while (size) {
    const t = hk[0], v = pop();
    if (t > time[v]) continue;
    if (t > maxS) break;
    for (let k = G.adjStart[v]; k < G.adjStart[v + 1]; k++) {
      const e = G.adj[k], f = G.eflags[e] & 63;
      const forward = G.ea[e] === v, w = forward ? G.eb[e] : G.ea[e];
      const c = forward ? costs.fwd[f] : costs.back[f];
      if (!isFinite(c)) continue;
      const nt = t + c * G.elen[e];
      if (nt < time[w]) { time[w] = nt; metres[w] = metres[v] + G.elen[e]; via[w] = e; push(nt, w); }
    }
  }
  return { time, metres, via, from, costs, mode, origin, mpu };
}

/**
 * Seconds and metres from the swept origin to a point. { s, m, snap, end } — `end` says by
 * which end of its edge it is reached (0 = start, 1 = end, 2 = along the origin's own edge).
 * null when no way is near it or the sweep did not reach it.
 */
export function reach(G, S, target) {
  const x = Math.round(lonToWorld(target.lon)), y = Math.round(latToWorld(target.lat));
  const to = snap(G, x, y, S.costs, S.mpu, S.from.comp);
  if (!to) return null;
  const f = G.eflags[to.e] & 63, len = G.elen[to.e], a = G.ea[to.e], b = G.eb[to.e];
  const off = to.d * S.costs.walk;
  let s = Infinity, m = 0, end = -1;
  const viaA = S.time[a] + to.t * len * S.costs.fwd[f];            // a → the point runs forward
  if (viaA < s) { s = viaA; m = S.metres[a] + to.t * len; end = 0; }
  const viaB = S.time[b] + (1 - to.t) * len * S.costs.back[f];     // b → the point runs backward
  if (viaB < s) { s = viaB; m = S.metres[b] + (1 - to.t) * len; end = 1; }
  if (to.e === S.from.e) {
    const along = Math.abs(to.t - S.from.t) * len * (to.t >= S.from.t ? S.costs.fwd[f] : S.costs.back[f]) + S.from.d * S.costs.walk;
    if (along < s) { s = along; m = Math.abs(to.t - S.from.t) * len + S.from.d; end = 2; }
  }
  if (!isFinite(s)) return null;
  return { s: s + off, m: m + to.d, snap: to, end };
}

// ── the way to one place ──────────────────────────────────────────────────
/** A stretch of an edge's shape between two fractions of its length, as [[lon, lat], …]. */
function partOf(G, e, t0, t1) {
  const p = edgePoints(G, e);
  let total = 0; const cum = [0];
  for (let i = 0; i + 3 < p.length; i += 2) { total += Math.hypot(p[i + 2] - p[i], p[i + 3] - p[i + 1]); cum.push(total); }
  const lo = Math.min(t0, t1) * total, hi = Math.max(t0, t1) * total;
  const at = (d) => { for (let i = 1; i < cum.length; i++) if (d <= cum[i] || i === cum.length - 1) { const seg = cum[i] - cum[i - 1], u = seg ? (d - cum[i - 1]) / seg : 0; return [p[2 * i - 2] + (p[2 * i] - p[2 * i - 2]) * u, p[2 * i - 1] + (p[2 * i + 1] - p[2 * i - 1]) * u]; } return [p[0], p[1]]; };
  const pts = [at(lo)];
  for (let i = 1; i < cum.length - 1; i++) if (cum[i] > lo && cum[i] < hi) pts.push([p[2 * i], p[2 * i + 1]]);
  pts.push(at(hi));
  if (t1 < t0) pts.reverse();
  return pts.map(([x, y]) => [worldToLon(x), worldToLat(y)]);
}

/** Are two [lon, lat] points more than about a metre apart? (The line does not stutter where a place sits on a junction.) */
function apart(a, b) { return Math.abs(a[0] - b[0]) > 1.5e-5 || Math.abs(a[1] - b[1]) > 1e-5; }

function bearing(a, b) {
  const toR = Math.PI / 180, dLon = (b[0] - a[0]) * toR;
  const y = Math.sin(dLon) * Math.cos(b[1] * toR), x = Math.cos(a[1] * toR) * Math.sin(b[1] * toR) - Math.sin(a[1] * toR) * Math.cos(b[1] * toR) * Math.cos(dLon);
  return (Math.atan2(y, x) * 180) / Math.PI;
}

/** The turn between two headings: 'straight' | 'slight left' | 'left' | 'sharp left' | … | 'back'. */
export function turnWord(before, after) {
  const d = ((after - before + 540) % 360) - 180;
  const a = Math.abs(d), side = d < 0 ? 'left' : 'right';
  if (a < 25) return 'straight';
  if (a > 160) return 'back';
  return a < 50 ? `slight ${side}` : a > 125 ? `sharp ${side}` : side;
}

/**
 * The way from the swept origin to a point: { seconds, metres, coords: [[lon, lat], …],
 * steps: [{ turn, name, kind: 'street' | 'path' | 'steps', m }] }, or null when it cannot
 * be reached. Consecutive stretches of the same street are one step.
 */
export function pathTo(G, S, target) {
  const r = reach(G, S, target);
  if (!r) return null;
  // The edges walked, last first: [edge, from fraction, to fraction].
  const legs = [];
  if (r.end === 2) legs.push([r.snap.e, S.from.t, r.snap.t]);
  else {
    legs.push([r.snap.e, r.end === 0 ? 0 : 1, r.snap.t]);
    let v = r.end === 0 ? G.ea[r.snap.e] : G.eb[r.snap.e];
    for (let guard = 0; guard < G.n + 2; guard++) {
      const e = S.via[v];
      if (e === -1) { legs.push([S.from.e, S.from.t, G.ea[S.from.e] === v && !(G.eb[S.from.e] === v && S.from.t > 0.5) ? 0 : 1]); break; }
      if (e < 0) return null;
      const forward = G.eb[e] === v && !(G.ea[e] === v && G.ea[e] === G.eb[e]);
      legs.push([e, forward ? 0 : 1, forward ? 1 : 0]);
      v = forward ? G.ea[e] : G.eb[e];
    }
  }
  legs.reverse();
  const coords = [[S.origin.lon, S.origin.lat]];
  const steps = [];
  let heading = null;
  for (const [e, t0, t1] of legs) {
    const pts = partOf(G, e, t0, t1);
    const m = Math.abs(t1 - t0) * G.elen[e];
    for (const p of pts) if (apart(coords[coords.length - 1], p)) coords.push(p);
    if (pts.length < 2 || m < 0.5) continue;
    const f = G.eflags[e], name = G.names[G.ename[e]] || '';
    const kind = f & FLAG.STEPS ? 'steps' : f & FLAG.PATH ? 'path' : 'street';
    const first = bearing(pts[0], pts[1]), lastB = bearing(pts[pts.length - 2], pts[pts.length - 1]);
    const prev = steps[steps.length - 1];
    if (prev && prev.name === name && prev.kind === kind && (name || turnWord(heading, first) === 'straight')) prev.m += m;
    else steps.push({ turn: heading === null ? 'start' : turnWord(heading, first), name, kind, m });
    heading = lastB;
  }
  if (apart(coords[coords.length - 1], [target.lon, target.lat])) coords.push([target.lon, target.lat]); else coords[coords.length - 1] = [target.lon, target.lat];
  for (const s of steps) s.m = Math.round(s.m);
  return { seconds: r.s, metres: r.m, coords, steps };
}

// ── the engine: fetches bundles, keeps the graph and the last sweep ───────
/**
 * Loads bundles (once each), joins the ones a question needs, sweeps and answers.
 *   times({ base, keys, origin, mode, targets: [lon, lat, …], speeds, maxS }) → { ok, seconds: Float32Array, metres: Float32Array, loaded, edges }
 *   route({ base, keys, origin, mode, target, speeds, maxS }) → { ok, seconds, metres, coords, steps } | { ok: false, why }
 * `seconds[i]` is NaN where the graph has no answer for target i (no way near it, or out of reach).
 */
export class GraphEngine {
  constructor({ fetchImpl = globalThis.fetch, maxBundles = 24 } = {}) {
    this.fetch = (...a) => fetchImpl.call(globalThis, ...a);
    this.maxBundles = maxBundles;
    this.bundles = new Map();   // base + key → Promise<bundle | null>
    this.graphKey = ''; this.graph = null;
    this.sweeps = new Map();    // mode + origin → the sweep (a few: walk and bike of the same origin are both wanted)
  }

  bundle(base, key) {
    const id = base + key;
    if (!this.bundles.has(id)) {
      if (this.bundles.size >= this.maxBundles) this.bundles.delete(this.bundles.keys().next().value);
      this.bundles.set(id, this.fetch(`${base}${BUNDLE_ZOOM}/${key}.bin`)
        .then(async (r) => { if (r.status === 404) return null; if (!r.ok) throw new Error(`graph ${r.status}`); return decodeBundle(await gunzip(await r.arrayBuffer())); })
        .catch((e) => { this.bundles.delete(id); throw e; }));
    }
    return this.bundles.get(id);
  }

  async graphFor(base, keys) {
    const id = base + [...keys].sort().join(' ');
    if (id !== this.graphKey) {
      const got = (await Promise.all(keys.map((k) => this.bundle(base, k)))).filter(Boolean);
      this.graph = got.length ? joinBundles(got) : null;
      this.graphKey = id; this.sweeps.clear();
    }
    return this.graph;
  }

  async sweepFor(q) {
    const G = await this.graphFor(q.base, q.keys);
    if (!G) return { G: null, S: null };
    const id = `${q.mode}|${q.origin.lon.toFixed(6)},${q.origin.lat.toFixed(6)}|${q.maxS || 3600}|${JSON.stringify(q.speeds || SPEEDS)}`;
    if (!this.sweeps.has(id)) {
      if (this.sweeps.size >= 4) this.sweeps.delete(this.sweeps.keys().next().value);
      this.sweeps.set(id, sweep(G, q.origin, q.mode, { speeds: q.speeds || SPEEDS, maxS: q.maxS || 3600 }));
    }
    return { G, S: this.sweeps.get(id) };
  }

  async times(q) {
    const n = q.targets.length / 2;
    const seconds = new Float32Array(n).fill(NaN), metres = new Float32Array(n).fill(NaN);
    const { G, S } = await this.sweepFor(q);
    if (!G || !S) return { ok: false, why: G ? 'origin' : 'graph', seconds, metres };
    for (let i = 0; i < n; i++) {
      const r = reach(G, S, { lon: q.targets[2 * i], lat: q.targets[2 * i + 1] });
      if (r && r.s <= (q.maxS || 3600)) { seconds[i] = r.s; metres[i] = r.m; }
    }
    return { ok: true, seconds, metres, junctions: G.n, edges: G.m };
  }

  async route(q) {
    const { G, S } = await this.sweepFor(q);
    if (!G || !S) return { ok: false, why: G ? 'origin' : 'graph' };
    const p = pathTo(G, S, q.target);
    return p ? { ok: true, ...p } : { ok: false, why: 'unreachable' };
  }
}
