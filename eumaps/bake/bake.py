#!/usr/bin/env python3
"""Bake the eumaps food layer from OpenStreetMap extracts.

    bake/.venv/bin/python bake/bake.py bake/extracts/sachsen-latest.osm.pbf [more.osm.pbf ...] -o bake/out

Reads each extract once (pyosmium), keeps every place that serves or sells food
(the same amenity= / shop= lists as web/src/kinds.js), resolves ways and
multipolygons to a centre point, and writes:

    out/food/index.json            coverage: which z12 bundles exist, bake date, extracts
    out/food/12/<x>/<y>.json       {"elements": [...]} in Overpass's `out center tags meta` shape

The app (web/src/foodlayer.js) reads bundles for the tiles it needs and falls
back to Overpass only where the layer has no coverage. Host out/food/ on any
static server; point eumaps → Settings → "Food layer address" at it.

Extracts: https://download.geofabrik.de/ (a country or region; several at once
are fine — the same place in two extracts is written once).
"""
import argparse, datetime, json, math, os, sys, time
import osmium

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

    def _stamp(self, o):
        try:
            return o.timestamp.strftime('%Y-%m-%dT%H:%M:%SZ') if o.timestamp else None
        except Exception:
            return None

    def node(self, n):
        self.seen_nodes += 1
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
    args = ap.parse_args()

    baker = Baker()
    names = []
    t0 = time.time()
    for path in args.extracts:
        names.append(os.path.basename(path).replace('-latest.osm.pbf', '').replace('.osm.pbf', ''))
        print(f'reading {path} …', file=sys.stderr, flush=True)
        baker.apply_file(path, locations=True, idx='flex_mem')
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
    with open(os.path.join(root, 'index.json'), 'w', encoding='utf-8') as f:
        json.dump(index, f, ensure_ascii=False, separators=(',', ':'))
    print(f'wrote {total:,} places in {len(keys):,} z{BUNDLE_ZOOM} bundles to {root} ({time.time() - t0:.0f} s)', file=sys.stderr)


if __name__ == '__main__':
    main()
