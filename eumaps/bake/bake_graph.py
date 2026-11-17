#!/usr/bin/env python3
"""Bake the eumaps walk/bike graph from the same OpenStreetMap extracts as the food layer.

    bake/.venv/bin/python bake/bake_graph.py bake/extracts/sachsen-latest.osm.pbf [more.osm.pbf ...] -o bake/out

(or `bake/bake.py … --graph`, which runs this after the food layer). Reads each
extract once (pyosmium), keeps every way a person may walk or cycle, cuts the
ways at their junctions and writes, beside the food layer:

    out/food/graph/index.json          which z12 bundles have a graph, bake date, the stated speeds
    out/food/graph/12/<x>/<y>.bin      one bundle: junctions, edges (length, flags, street name), edge shapes

The app (web/src/graph.js) loads the bundles around where a search was made and
sweeps outward from the origin once (Dijkstra): every listed place gets its
walking and cycling minutes, and the way to one place is drawn from the same
sweep. Nothing is asked of anyone.

WHERE: by default only the z12 tiles that hold a food place (out/food/index.json,
so bake the food layer first) plus the ring of tiles around them — the graph is
for getting to food, and Ontario's forest tracks would triple it for nothing.
`--all-tiles` bakes every tile the extract has ways in.

THE BUNDLE (little-endian; the whole file is gzip-wrapped; multi-byte arrays are
stored BYTE-SHUFFLED — all low bytes, then all second bytes … — so gzip sees the
runs of zero high bytes):

    'EUGR'  u8 version=1  u8 zoom  u16 0   u32 tileX  u32 tileY
    u32 nOwn  u32 nForeign  u32 nEdges  u32 nGeom  u32 nNames  u32 namesBytes
    ownX u16[nOwn]  ownY u16[nOwn]         junctions inside this tile: position in the tile, 1/65536 of
                                           its width (≈ 0.1 m), sorted by (x, y) so another bundle can
                                           find one by binary search
    forX u32[nForeign]  forY u32[nForeign] junctions outside it that its edges reach: world position
                                           (tile * 65536 + position). The SAME junction is "own" in its
                                           tile's bundle — that is how bundles join.
    aDelta u32[nEdges]                     edge start (an own junction), as the step from the previous
                                           edge's start (edges are sorted by start)
    b u32[nEdges]                          edge end: < nOwn an own junction, else nOwn + a foreign one
    len u16[nEdges]                        metres along the real way (before its shape was thinned)
    flags u8[nEdges]                       FLAG_* below
    name u16[nEdges]                       1-based index into names; 0 = unnamed
    gcount u16[nEdges]                     how many shape points lie between its two ends
    gdx i32[nGeom]  gdy i32[nGeom]         those points, each as the step from the point before
                                           (the first from the edge's start), in world position units
    names                                  UTF-8, one per line

An edge is stored once, in the bundle of the tile its first junction lies in, and
is walked both ways (cycling: the two FLAG_BIKE_* bits say which ways).
"""
import argparse, array, datetime, gzip, json, math, os, sys, time
import numpy as np

BUNDLE_ZOOM = 12
SUB = 16                      # bits of position inside a tile
FORMAT = 1

FLAG_FOOT = 1                 # may be walked
FLAG_BIKE_FWD = 2             # may be cycled from its start to its end
FLAG_BIKE_BACK = 4            # … and the other way
FLAG_STEPS = 8                # stairs
FLAG_UNPAVED = 16             # track, path or a loose surface: cycling is slower
FLAG_PATH = 32                # not a street: footway, path, pedestrian area, steps, track, cycleway

# What the app assumes when it turns metres into minutes — written into the index so the
# legend can state them from the bake itself.
SPEEDS = {'walkKmh': 4.8, 'stepsKmh': 2.4, 'bikeKmh': 15.0, 'bikeUnpavedKmh': 10.0}

ROADS = {'residential', 'living_street', 'unclassified', 'service', 'road',
         'tertiary', 'tertiary_link', 'secondary', 'secondary_link', 'primary', 'primary_link'}
# Not 'corridor' (indoor passages): without floors they join what is not joined, and they are shut at night.
PATHS = {'footway', 'path', 'pedestrian', 'steps', 'track', 'cycleway', 'platform', 'crossing'}
TRUNK = {'trunk', 'trunk_link'}
YES = {'yes', 'designated', 'permissive', 'official', 'destination', 'customers'}
NO = {'no', 'private', 'use_sidepath', 'agricultural', 'forestry', 'delivery', 'military'}
LOOSE = {'unpaved', 'gravel', 'fine_gravel', 'dirt', 'earth', 'ground', 'grass', 'sand', 'mud', 'pebblestone',
         'cobblestone', 'unhewn_cobblestone', 'woodchips', 'rock', 'grass_paver'}
PAVED = {'paved', 'asphalt', 'concrete', 'concrete:plates', 'concrete:lanes', 'paving_stones', 'sett', 'compacted', 'metal', 'wood'}


def way_flags(tags):
    """The FLAG_* bits of one way from its tags, or 0 when nobody may walk or cycle it."""
    hw = tags.get('highway')
    if hw not in ROADS and hw not in PATHS and hw not in TRUNK: return 0
    if tags.get('area') == 'yes' and hw not in ('pedestrian', 'footway'): return 0
    if tags.get('indoor') == 'yes' or tags.get('tunnel') == 'building_passage' and tags.get('access') in NO: return 0
    access = tags.get('access')
    foot_tag = tags.get('foot'); bike_tag = tags.get('bicycle')
    shut = access in NO
    if hw == 'service' and tags.get('service') == 'driveway' and access not in YES: shut = True
    if hw in TRUNK:
        # A trunk road is walked or cycled only where the map says so.
        foot = foot_tag in YES or tags.get('sidewalk') in ('both', 'left', 'right', 'yes', 'separate')
        bike = bike_tag in YES or any(tags.get(k) in ('lane', 'track', 'shared_lane') for k in ('cycleway', 'cycleway:right', 'cycleway:left', 'cycleway:both'))
    else:
        foot = (foot_tag in YES) if shut else (foot_tag not in NO)
        if hw in ('footway', 'pedestrian', 'steps', 'platform', 'crossing'): bike = bike_tag in YES
        else: bike = (bike_tag in YES) if shut else (bike_tag not in NO and bike_tag != 'dismount')
    if tags.get('motorroad') == 'yes' and foot_tag not in YES: foot = False
    if tags.get('motorroad') == 'yes' and bike_tag not in YES: bike = False
    if not foot and not bike: return 0
    f = FLAG_FOOT if foot else 0
    if bike:
        ow = tags.get('oneway:bicycle') or tags.get('oneway')
        if tags.get('junction') in ('roundabout', 'circular') and not ow: ow = 'yes'
        contra = tags.get('oneway:bicycle') == 'no' or any(str(tags.get(k, '')).startswith('opposite') for k in ('cycleway', 'cycleway:left', 'cycleway:right', 'cycleway:both'))
        if ow in ('yes', 'true', '1') and not contra: f |= FLAG_BIKE_FWD
        elif ow in ('-1', 'reverse') and not contra: f |= FLAG_BIKE_BACK
        else: f |= FLAG_BIKE_FWD | FLAG_BIKE_BACK
    if hw == 'steps': f |= FLAG_STEPS
    if hw in PATHS: f |= FLAG_PATH
    surface = tags.get('surface')
    if surface in LOOSE or (hw in ('track', 'path') and surface not in PAVED): f |= FLAG_UNPAVED
    return f


class Ways:
    """Every usable way of the extracts, as flat arrays (a Python object per node would not fit)."""
    def __init__(self):
        self.lon = array.array('i'); self.lat = array.array('i')   # 1e-7 degrees, every node of every kept way
        self.ref = array.array('q')                                 # its OSM node id
        self.start = array.array('q'); self.flags = array.array('B'); self.name = array.array('i')
        self.names = ['']; self.name_ix = {'': 0}
        self.seen = set()

    def add(self, wid, tags, nodes):
        """nodes: [(node id, lon, lat)] in order."""
        if wid in self.seen or len(nodes) < 2: return
        f = way_flags(tags)
        if not f: return
        self.seen.add(wid)
        nm = tags.get('name') or ''
        ix = self.name_ix.get(nm)
        if ix is None: ix = self.name_ix[nm] = len(self.names); self.names.append(nm)
        self.start.append(len(self.ref)); self.flags.append(f); self.name.append(ix)
        for r, lo, la in nodes:
            self.ref.append(r); self.lon.append(int(round(lo * 1e7))); self.lat.append(int(round(la * 1e7)))


def read_extract(path, ways, idx):
    import osmium
    class H(osmium.SimpleHandler):
        def way(self, w):
            if 'highway' not in w.tags: return
            tags = {t.k: t.v for t in w.tags}
            if not way_flags(tags): return
            try: nodes = [(n.ref, n.lon, n.lat) for n in w.nodes if n.location.valid()]
            except Exception: return
            ways.add(w.id, tags, nodes)
    kw = {'locations': True, 'idx': idx}
    try: H().apply_file(path, filters=[osmium.filter.KeyFilter('highway')], **kw)   # pyosmium ≥ 4: ways without highway never reach Python
    except (TypeError, AttributeError): H().apply_file(path, **kw)


def world(lon7, lat7):
    """1e-7 degrees → world position at BUNDLE_ZOOM with SUB bits inside the tile (int64)."""
    n = float(1 << (BUNDLE_ZOOM + SUB))
    lon = lon7.astype(np.float64) * 1e-7; lat = np.clip(lat7.astype(np.float64) * 1e-7, -85.05, 85.05)
    gx = np.floor((lon + 180.0) / 360.0 * n).astype(np.int64)
    r = np.radians(lat)
    gy = np.floor((1.0 - np.log(np.tan(r) + 1.0 / np.cos(r)) / math.pi) / 2.0 * n).astype(np.int64)
    return np.clip(gx, 0, int(n) - 1), np.clip(gy, 0, int(n) - 1)


def shuffled(a, dtype):
    """An array as bytes, low bytes of every item first (see the module text)."""
    a = np.ascontiguousarray(a, dtype=dtype)
    if a.dtype.itemsize == 1 or a.size == 0: return a.tobytes()
    return np.ascontiguousarray(a.view(np.uint8).reshape(-1, a.dtype.itemsize).T).tobytes()


def thin(keep, gx, gy, vertex, tol_units, rounds=6):
    """Drop shape points that sit within `tol_units` of the straight line between their
    neighbours. Junctions never go. Done over all ways at once, odd and even points in turn
    so two neighbours never leave together."""
    quiet = 0
    for r in range(rounds * 2):
        idx = np.flatnonzero(keep)
        if len(idx) < 3: break
        mid = idx[1:-1]; a = idx[:-2]; b = idx[2:]
        cand = (~vertex[mid]) & ((np.arange(len(mid)) & 1) == (r & 1))
        ax = gx[a].astype(np.float64); ay = gy[a].astype(np.float64)
        bx = gx[b].astype(np.float64) - ax; by = gy[b].astype(np.float64) - ay
        px = gx[mid].astype(np.float64) - ax; py = gy[mid].astype(np.float64) - ay
        ln = np.hypot(bx, by)
        d = np.where(ln > 0, np.abs(bx * py - by * px) / np.maximum(ln, 1e-9), np.hypot(px, py))
        # Between its neighbours, not beyond them: a point where the way doubles back stays.
        t = np.where(ln > 0, (px * bx + py * by) / np.maximum(ln * ln, 1e-9), 0.0)
        drop = cand & (d < tol_units) & (t > 0) & (t < 1)
        quiet = 0 if drop.any() else quiet + 1
        if quiet >= 2: break
        keep[mid[drop]] = False
    return keep


def build(ways, tiles_wanted=None, tol_m=2.0, log=lambda *_: None):
    """→ { (x, y): bytes } — one finished (not yet gzipped) bundle per z12 tile."""
    N = len(ways.ref)
    if not N: return {}
    ref = np.frombuffer(ways.ref, dtype=np.int64)
    gx, gy = world(np.frombuffer(ways.lon, dtype=np.int32), np.frombuffer(ways.lat, dtype=np.int32))
    lat = np.frombuffer(ways.lat, dtype=np.int32).astype(np.float64) * 1e-7
    lon = np.frombuffer(ways.lon, dtype=np.int32).astype(np.float64) * 1e-7
    start = np.frombuffer(ways.start, dtype=np.int64)
    W = len(start)
    way_of = np.repeat(np.arange(W, dtype=np.int64), np.diff(np.append(start, N)))
    first = np.zeros(N, dtype=bool); first[start] = True
    last = np.zeros(N, dtype=bool); last[np.append(start[1:], N) - 1] = True

    # Metres from each point to the next along its way (equirectangular: exact enough at street scale).
    seg = np.zeros(N, dtype=np.float64)
    mlat = np.radians((lat[:-1] + lat[1:]) / 2)
    seg[:-1] = np.hypot(np.radians(lon[1:] - lon[:-1]) * np.cos(mlat), np.radians(lat[1:] - lat[:-1])) * 6371000.0
    seg[last] = 0.0
    cum = np.concatenate(([0.0], np.cumsum(seg)))      # cum[i] = metres before point i
    del lat, lon, mlat, seg

    # A junction: a node used at more than one place among the kept ways, or a way's end.
    _, inv, counts = np.unique(ref, return_inverse=True, return_counts=True)
    vertex = (counts[inv] > 1) | first | last
    del inv, counts, ref
    log(f'  {W:,} ways, {N:,} way points, {int(vertex.sum()):,} junction visits')

    # Thin the shapes (lengths were measured above, on the full shape).
    cos_mid = math.cos(math.radians(float(np.median(np.frombuffer(ways.lat, dtype=np.int32))) * 1e-7))
    unit_m = 40075016.686 * cos_mid / float(1 << (BUNDLE_ZOOM + SUB))
    keep = thin(np.ones(N, dtype=bool), gx, gy, vertex, tol_m / unit_m)
    log(f'  shapes thinned to {int(keep.sum()):,} points (within {tol_m} m)')

    # Edges: from each junction visit to the next one on the same way.
    vpos = np.flatnonzero(vertex)
    same = way_of[vpos[:-1]] == way_of[vpos[1:]]
    ea = vpos[:-1][same]; eb = vpos[1:][same]
    kcum = np.concatenate(([0], np.cumsum(keep)))       # kept points before position i
    del vertex
    e_len = np.clip(np.rint(cum[eb] - cum[ea]), 1, 65535).astype(np.int64)
    e_flags = np.frombuffer(ways.flags, dtype=np.uint8)[way_of[ea]]
    e_name = np.frombuffer(ways.name, dtype=np.int32)[way_of[ea]]
    e_g0 = kcum[ea + 1]; e_gn = kcum[eb] - kcum[ea + 1]   # its inner shape points, in kept-point order
    kept_gx = gx[keep]; kept_gy = gy[keep]
    ax = gx[ea]; ay = gy[ea]; bx = gx[eb]; by = gy[eb]
    del cum, way_of, keep, kcum, vpos, same, first, last
    tile_a = ((ax >> SUB) << 16) | (ay >> SUB)
    if tiles_wanted is not None:
        m = np.isin(tile_a, np.array(sorted((x << 16) | y for x, y in tiles_wanted), dtype=np.int64))
        ax, ay, bx, by, e_len, e_flags, e_name, e_g0, e_gn, tile_a = (v[m] for v in (ax, ay, bx, by, e_len, e_flags, e_name, e_g0, e_gn, tile_a))
    log(f'  {len(ax):,} edges in the tiles asked for')
    order = np.lexsort((ay, ax, tile_a))
    ax, ay, bx, by, e_len, e_flags, e_name, e_g0, e_gn, tile_a = (v[order] for v in (ax, ay, bx, by, e_len, e_flags, e_name, e_g0, e_gn, tile_a))
    cuts = np.flatnonzero(np.diff(tile_a)) + 1
    bounds = np.concatenate(([0], cuts, [len(tile_a)]))
    mask = (1 << SUB) - 1
    out = {}
    for i in range(len(bounds) - 1):
        s, e = int(bounds[i]), int(bounds[i + 1])
        if s == e: continue
        tx = int(ax[s] >> SUB); ty = int(ay[s] >> SUB)
        A = (ax[s:e] << 32) | ay[s:e]; B = (bx[s:e] << 32) | by[s:e]
        inside_b = ((bx[s:e] >> SUB) == tx) & ((by[s:e] >> SUB) == ty)
        own = np.unique(np.concatenate((A, B[inside_b])))          # sorted by (x, y)
        foreign = np.unique(B[~inside_b])
        a_ix = np.searchsorted(own, A)
        b_ix = np.where(inside_b, np.searchsorted(own, B), len(own) + np.searchsorted(foreign, B))
        # The shapes, as steps from the point before.
        gn = e_gn[s:e]
        total = int(gn.sum())
        if total:
            src = np.repeat(e_g0[s:e], gn) + (np.arange(total) - np.repeat(np.cumsum(gn) - gn, gn))
            px = kept_gx[src]; py = kept_gy[src]
            firsts = np.cumsum(gn) - gn
            prevx = np.empty(total, dtype=np.int64); prevy = np.empty(total, dtype=np.int64)
            prevx[1:] = px[:-1]; prevy[1:] = py[:-1]
            has = gn > 0
            prevx[firsts[has]] = ax[s:e][has]; prevy[firsts[has]] = ay[s:e][has]
            gdx = px - prevx; gdy = py - prevy
        else:
            gdx = gdy = np.zeros(0, dtype=np.int64)
        # Street names of this bundle only.
        used, name_ix = np.unique(e_name[s:e], return_inverse=True)
        table = [ways.names[int(u)] for u in used if u != 0][:65535]
        if len(used) and used[0] == 0: name_local = name_ix               # '' sorts first: already 0
        else: name_local = name_ix + 1
        name_local = np.where(name_local > 65535, 0, name_local)
        names = '\n'.join(n.replace('\n', ' ') for n in table).encode('utf-8')
        head = b'EUGR' + bytes([FORMAT, BUNDLE_ZOOM, 0, 0]) + np.array([tx, ty, len(own), len(foreign), e - s, total, len(table), len(names)], dtype='<u4').tobytes()
        parts = [head,
                 shuffled((own >> 32) & mask, '<u2'), shuffled(own & mask, '<u2'),
                 shuffled(foreign >> 32, '<u4'), shuffled(foreign & 0xFFFFFFFF, '<u4'),
                 shuffled(np.diff(a_ix, prepend=0), '<u4'), shuffled(b_ix, '<u4'),
                 shuffled(e_len[s:e], '<u2'), shuffled(e_flags[s:e], 'u1'), shuffled(name_local, '<u2'),
                 shuffled(np.minimum(gn, 65535), '<u2'), shuffled(gdx, '<i4'), shuffled(gdy, '<i4'), names]
        out[(tx, ty)] = b''.join(parts)
    return out


def unshuffled(buf, off, n, dtype):
    """The reverse of shuffled(): n items of dtype at buf[off:] → (array, next offset)."""
    size = np.dtype(dtype).itemsize
    raw = np.frombuffer(buf, dtype=np.uint8, count=n * size, offset=off)
    if size > 1 and n: raw = np.ascontiguousarray(raw.reshape(size, n).T)
    return raw.view(dtype).reshape(-1).copy() if n else np.zeros(0, dtype=dtype), off + n * size


def decode(data):
    """A bundle file back into plain arrays — the format's reference reader (tests use it;
    web/src/graph.js is the same thing in JavaScript)."""
    raw = gzip.decompress(data) if data[:2] == b'\x1f\x8b' else data
    assert raw[:4] == b'EUGR' and raw[4] == FORMAT, 'not an eumaps graph bundle'
    tx, ty, n_own, n_for, n_e, n_g, n_names, n_bytes = (int(v) for v in np.frombuffer(raw, dtype='<u4', count=8, offset=8))
    off = 40
    own_x, off = unshuffled(raw, off, n_own, '<u2'); own_y, off = unshuffled(raw, off, n_own, '<u2')
    for_x, off = unshuffled(raw, off, n_for, '<u4'); for_y, off = unshuffled(raw, off, n_for, '<u4')
    a_d, off = unshuffled(raw, off, n_e, '<u4'); b, off = unshuffled(raw, off, n_e, '<u4')
    ln, off = unshuffled(raw, off, n_e, '<u2'); flags, off = unshuffled(raw, off, n_e, 'u1')
    name, off = unshuffled(raw, off, n_e, '<u2'); gcount, off = unshuffled(raw, off, n_e, '<u2')
    gdx, off = unshuffled(raw, off, n_g, '<i4'); gdy, off = unshuffled(raw, off, n_g, '<i4')
    names = raw[off:off + n_bytes].decode('utf-8').split('\n') if n_names else []
    assert off + n_bytes == len(raw), 'bundle length does not match its header'
    return {'zoom': raw[5], 'x': tx, 'y': ty, 'ownX': own_x, 'ownY': own_y, 'forX': for_x, 'forY': for_y, 'a': np.cumsum(a_d), 'b': b,
            'len': ln, 'flags': flags, 'name': name, 'gcount': gcount, 'gdx': gdx, 'gdy': gdy, 'names': [''] + names}


def food_tiles(out_root, ring=1):
    """The z12 tiles of the food layer in out_root, and `ring` tiles around each."""
    idx = json.load(open(os.path.join(out_root, 'food', 'index.json'), encoding='utf-8'))
    tiles = set()
    for k in idx['tiles']:
        x, y = (int(v) for v in k.split('/'))
        for dx in range(-ring, ring + 1):
            for dy in range(-ring, ring + 1): tiles.add((x + dx, y + dy))
    return tiles, idx


def write(bundles, out_root, extracts, note=''):
    root = os.path.join(out_root, 'food', 'graph')
    total = 0; keys = []
    for (x, y), raw in sorted(bundles.items()):
        d = os.path.join(root, str(BUNDLE_ZOOM), str(x))
        os.makedirs(d, exist_ok=True)
        data = gzip.compress(raw, 9, mtime=0)
        with open(os.path.join(d, f'{y}.bin'), 'wb') as f: f.write(data)
        total += len(data); keys.append(f'{x}/{y}')
    index = {'format': FORMAT, 'baked': datetime.date.today().isoformat(), 'zoom': BUNDLE_ZOOM, 'extracts': extracts,
             'speeds': SPEEDS, 'bytes': total, 'tiles': keys}
    if note: index['note'] = note
    os.makedirs(root, exist_ok=True)
    with open(os.path.join(root, 'index.json'), 'w', encoding='utf-8') as f: json.dump(index, f, separators=(',', ':'))
    return total, len(keys)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('extracts', nargs='+')
    ap.add_argument('-o', '--out', default='bake/out')
    ap.add_argument('--idx', default='flex_mem', help='pyosmium node index; for a large extract: sparse_file_array,/tmp/eumaps-nodes.idx')
    ap.add_argument('--all-tiles', action='store_true', help='every tile with a way, not only the food tiles and the ring around them')
    ap.add_argument('--ring', type=int, default=1, help='tiles around each food tile that also get a graph (default 1)')
    ap.add_argument('--tolerance', type=float, default=2.0, help='metres a thinned shape may stray from the real way (default 2)')
    args = ap.parse_args(argv)
    t0 = time.time()
    log = lambda *a: print(*a, file=sys.stderr, flush=True)
    wanted = None
    if not args.all_tiles:
        try: wanted, _ = food_tiles(args.out, args.ring)
        except FileNotFoundError:
            log(f'no {args.out}/food/index.json — bake the food layer first (bake/bake.py), or pass --all-tiles'); return 2
    ways = Ways(); names = []
    for path in args.extracts:
        names.append(os.path.basename(path).replace('-latest.osm.pbf', '').replace('.osm.pbf', '').replace('.osm', ''))
        log(f'reading {path} …')
        read_extract(path, ways, args.idx)
        log(f'  {len(ways.start):,} ways kept so far ({time.time() - t0:.0f} s)')
    ways.seen = None
    bundles = build(ways, wanted, args.tolerance, log)
    total, n = write(bundles, args.out, names)
    log(f'wrote {n:,} graph bundles, {total / 1e6:.1f} MB, to {os.path.join(args.out, "food", "graph")} ({time.time() - t0:.0f} s)')
    return 0


if __name__ == '__main__':
    sys.exit(main())
