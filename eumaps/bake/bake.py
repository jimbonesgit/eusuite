#!/usr/bin/env python3
"""Bake the eumaps food layer from OpenStreetMap extracts.

    bake/.venv/bin/python bake/bake.py bake/extracts/sachsen-latest.osm.pbf [more.osm.pbf ...] -o bake/out

Reads each extract once (pyosmium), keeps every place that serves or sells food
(the same amenity= / shop= lists as web/src/kinds.js), resolves ways and
multipolygons to a centre point, and writes:

    out/food/index.json            coverage: which z12 bundles exist, bake date, extracts, timezones
    out/food/12/<x>/<y>.json       {"elements": [...]} in Overpass's `out center tags meta` shape

The app (web/src/foodlayer.js) reads bundles for the tiles it needs and falls
back to Overpass only where the layer has no coverage. Host out/food/ on any
static server; point eumaps → Settings → "Food layer address" at it.

Extracts: https://download.geofabrik.de/ (a country or region; several at once
are fine — the same place in two extracts is written once). Download the
extract's .poly too (same folder there, e.g. ontario.poly beside
ontario-latest.osm.pbf): it is the extract's exact boundary, so the app knows
that Detroit is not part of an Ontario bake although a bundle reaches across
the river.
"""
import argparse, collections, datetime, json, math, os, sys, time
import osmium
try:
    from timezonefinder import TimezoneFinder  # real zone boundaries; `pip install timezonefinder`
except ImportError:
    TimezoneFinder = None

# Mirror of web/src/kinds.js — keep the two in step.
FOOD_AMENITIES = {'restaurant', 'cafe', 'fast_food', 'bar', 'pub', 'biergarten', 'food_court', 'ice_cream', 'nightclub', 'marketplace'}
FOOD_SHOPS = {'bakery', 'pastry', 'deli', 'confectionery', 'chocolate', 'convenience', 'kiosk', 'supermarket', 'greengrocer', 'butcher', 'cheese', 'seafood', 'wine', 'alcohol', 'beverages', 'coffee', 'tea', 'health_food', 'frozen_food', 'food', 'farm', 'spices', 'dairy', 'nuts'}
# Tags nobody searches by; everything else is kept (the sheet shows all tags under More).
DROP_PREFIXES = ('source', 'created_by', 'fixme', 'FIXME', 'note', 'import', 'ref:', 'tiger:', 'gnis:', 'nhd:', 'yh:', 'KSJ2', 'osak:', 'it:fvg', 'naptan', 'mapillary', 'survey', 'image', 'wikimedia_commons', 'building', 'roof', 'area', 'layer', 'height', 'ele')
BUNDLE_ZOOM = 12


def is_food(tags):
    a = tags.get('amenity'); s = tags.get('shop')
    return (a in FOOD_AMENITIES) or (s in FOOD_SHOPS)


def keep_tags(tags):
    out = {}
    for k, v in tags.items():
        if k.startswith(DROP_PREFIXES): continue
        out[k] = v
    return out


def read_poly(path, step=0.002):
    """An extract's boundary (Osmosis .poly, as Geofabrik publishes beside each extract):
    its outer rings as [[lon, lat], …], thinned to a point every ~200 m. Holes are ignored."""
    rings, ring, hole = [], None, False
    for line in open(path, encoding='utf-8'):
        t = line.split()
        if not t: continue
        if len(t) == 2 and ring is not None:
            try: lon, lat = float(t[0]), float(t[1])
            except ValueError: continue
            if not ring or abs(lon - ring[-1][0]) + abs(lat - ring[-1][1]) >= step: ring.append([round(lon, 4), round(lat, 4)])
        elif t[0] == 'END':
            if ring is not None:
                if len(ring) >= 3 and not hole: rings.append(ring)
                ring = None
        elif ring is None and rings is not None and line[0] not in ' \t' and t[0] != 'END' and len(t) == 1:
            if line.strip() and not line.strip()[0].isdigit() and not hasattr(read_poly, '_named'):
                read_poly._named = True   # the file's first line is its name
                continue
            hole = t[0].startswith('!'); ring = []
    read_poly.__dict__.pop('_named', None)
    return rings


def tile_xy(lat, lon, z):
    n = 2 ** z
    x = int((lon + 180.0) / 360.0 * n)
    r = math.radians(lat)
    y = int((1.0 - math.log(math.tan(r) + 1.0 / math.cos(r)) / math.pi) / 2.0 * n)
    return max(0, min(n - 1, x)), max(0, min(n - 1, y))


class Baker(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.elements = {}   # "n123" / "w123" / "r123" → element
        self.seen_nodes = 0
        self.cells = set()   # 0.05° cells holding any OSM node at all: the ground this bake has seen

    def _stamp(self, o):
        try:
            return o.timestamp.strftime('%Y-%m-%dT%H:%M:%SZ') if o.timestamp else None
        except Exception:
            return None

    def node(self, n):
        self.seen_nodes += 1
        # Coverage from every 8th node: any mapped ground has plenty, and the bake stays fast.
        if not self.seen_nodes & 7 and n.location.valid():
            self.cells.add((int(n.location.lat * 20 + 2000), int(n.location.lon * 20 + 4000)))
        if not is_food(n.tags): return
        if not n.location.valid(): return
        tags = keep_tags(dict(n.tags))
        self.elements[f'n{n.id}'] = {'type': 'node', 'id': n.id, 'lat': round(n.location.lat, 7), 'lon': round(n.location.lon, 7), 'tags': tags, 'timestamp': self._stamp(n), 'version': n.version}

    def area(self, a):
        # Closed ways and multipolygon relations: one point at the centre of the outer ring(s).
        if not is_food(a.tags): return
        lat = lon = 0.0; n = 0
        try:
            for ring in a.outer_rings():
                for p in ring:
                    if p.location.valid():
                        lat += p.location.lat; lon += p.location.lon; n += 1
        except Exception:
            return
        if not n: return
        typ = 'way' if a.from_way() else 'relation'
        oid = a.orig_id()
        self.elements[f'{typ[0]}{oid}'] = {'type': typ, 'id': oid, 'center': {'lat': round(lat / n, 7), 'lon': round(lon / n, 7)}, 'tags': keep_tags(dict(a.tags)), 'timestamp': self._stamp(a), 'version': a.version}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('extracts', nargs='+')
    ap.add_argument('-o', '--out', default='bake/out')
    ap.add_argument('--idx', default='flex_mem', help="pyosmium node index; for a large extract on a busy machine use a file: sparse_file_array,/tmp/eumaps-nodes.idx")
    args = ap.parse_args()

    baker = Baker()
    names = []
    polys = []       # each extract's boundary, when its .poly sits beside it
    have_all = True
    t0 = time.time()
    for path in args.extracts:
        names.append(os.path.basename(path).replace('-latest.osm.pbf', '').replace('.osm.pbf', ''))
        poly = os.path.join(os.path.dirname(path), names[-1] + '.poly')
        if os.path.exists(poly): polys.extend(read_poly(poly))
        else:
            have_all = False
            print(f'  no {poly}: coverage near this extract\'s edge will be approximate (download it from beside the extract)', file=sys.stderr)
        print(f'reading {path} …', file=sys.stderr, flush=True)
        baker.apply_file(path, locations=True, idx=args.idx)
        print(f'  {len(baker.elements):,} food places so far ({baker.seen_nodes:,} nodes read, {time.time() - t0:.0f} s)', file=sys.stderr, flush=True)

    bundles = {}
    for e in baker.elements.values():
        lat = e.get('lat') or e['center']['lat']; lon = e.get('lon') or e['center']['lon']
        x, y = tile_xy(lat, lon, BUNDLE_ZOOM)
        bundles.setdefault((x, y), []).append(e)

    root = os.path.join(args.out, 'food')
    os.makedirs(root, exist_ok=True)
    keys = []
    total = 0
    # Opening hours are local to the place: each bundle names its timezone (the zone most of
    # its places are in), so the app reads "open now" on the places' clock, not the phone's.
    tf = TimezoneFinder() if TimezoneFinder else None
    zone_of = {}
    if not tf: print('timezonefinder not installed: bundles carry no timezone (pip install timezonefinder)', file=sys.stderr)
    for (x, y), els in sorted(bundles.items()):
        if tf:
            votes = collections.Counter()
            for e in els[:: max(1, len(els) // 9)]:
                z = tf.timezone_at(lat=e.get('lat') or e['center']['lat'], lng=e.get('lon') or e['center']['lon'])
                if z: votes[z] += 1
            if votes: zone_of[f'{x}/{y}'] = votes.most_common(1)[0][0]
    for (x, y), els in sorted(bundles.items()):
        d = os.path.join(root, str(BUNDLE_ZOOM), str(x))
        os.makedirs(d, exist_ok=True)
        els.sort(key=lambda e: (e['type'], e['id']))
        with open(os.path.join(d, f'{y}.json'), 'w', encoding='utf-8') as f:
            json.dump({'elements': els}, f, ensure_ascii=False, separators=(',', ':'))
        keys.append(f'{x}/{y}')
        total += len(els)

    # Coverage: the bounding box of everything baked, per extract name, so the app knows where
    # an absent bundle means "nothing here" and where it means "not baked".
    lats = [e.get('lat') or e['center']['lat'] for e in baker.elements.values()]
    lons = [e.get('lon') or e['center']['lon'] for e in baker.elements.values()]
    index = {
        'format': 1,
        'baked': datetime.date.today().isoformat(),
        'zoom': BUNDLE_ZOOM,
        'extracts': names,
        'bbox': [min(lats), min(lons), max(lats), max(lons)] if lats else None,
        'places': total,
        'tiles': keys,
    }
    # Coverage: which z12 tiles the extracts had any mapped thing in. There, a missing bundle
    # means "no food place here"; anywhere else it means "not baked — ask Overpass". (An
    # extract's bounding box would claim the neighbours: Ontario's box holds Detroit and Buffalo.)
    seen = {}
    for (ci, cj) in baker.cells:
        for di in (0.0, 1.0):
            for dj in (0.0, 1.0):
                x, y = tile_xy((ci - 2000 + di * 0.999) / 20.0, (cj - 4000 + dj * 0.999) / 20.0, BUNDLE_ZOOM)
                k = f'{x >> 2}/{y >> 2}'
                seen[k] = seen.get(k, 0) | (1 << ((y & 3) * 4 + (x & 3)))
    # Exact where every extract brought its boundary; the cells are the fallback.
    if have_all and polys: index['polys'] = polys
    else: index['seen'] = seen   # z10 tile → 16-bit mask of its z12 children
    zones = sorted(set(zone_of.values()))
    if len(zones) == 1: index['tz'] = zones[0]
    elif zones: index['zones'] = zones; index['tzByTile'] = {k: zones.index(z) for k, z in zone_of.items()}
    with open(os.path.join(root, 'index.json'), 'w', encoding='utf-8') as f:
        json.dump(index, f, ensure_ascii=False, separators=(',', ':'))
    print(f'wrote {total:,} places in {len(keys):,} z{BUNDLE_ZOOM} bundles to {root} ({time.time() - t0:.0f} s)', file=sys.stderr)


if __name__ == '__main__':
    main()
