#!/usr/bin/env python3
"""Bake the eumaps food layer from OpenStreetMap extracts.

    bake/.venv/bin/python bake/bake.py bake/extracts/sachsen-latest.osm.pbf [more.osm.pbf ...] -o bake/out

Reads each extract once (pyosmium), keeps every place that serves or sells food
(the same amenity= / shop= lists as web/src/kinds.js), resolves ways and
multipolygons to a centre point, and writes:

    out/food/index.json            coverage: which z12 bundles exist, bake date, extracts, timezones
    out/food/12/<x>/<y>.json       {"elements": [...]} in Overpass's `out center tags meta` shape
    out/food/graph/…               with --graph: the walk/bike street network (see bake_graph.py)
    out/food/places/12/<x>/<y>.json  every OTHER kind of place (web/data/kinds.json: pharmacies, stations,
                                   museums, shops, parks …), compact: [["n123", lat, lon, {tags}], …]
    out/food/names/places.json     the gazetteer: towns, suburbs, villages and major named features,
                                   findable from anywhere in the app with no connection
    out/food/names/s/<letter>.json street names with the locality and town each lies in

--food-only writes the food layer alone (as before 2026-11-17); --no-streets leaves the street names out.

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
import re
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

# ── every other kind of place: web/data/kinds.json is the one list (the app reads the same file) ──
KINDS_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'web', 'data', 'kinds.json')
# Tags a general place keeps: its name, what makes it its kind, and what the search and the card read.
GENERAL_KEEP = {'name', 'name:en', 'int_name', 'alt_name', 'short_name', 'official_name', 'opening_hours', 'wikidata', 'wikipedia', 'heritage',
                'website', 'contact:website', 'phone', 'contact:phone', 'addr:street', 'addr:housenumber', 'addr:postcode', 'addr:city', 'addr:suburb',
                'brand', 'operator', 'wheelchair', 'fee', 'access', 'atm', 'toilets', 'toilets:wheelchair', 'internet_access',
                'internet_access:fee', 'changing_table', 'drinking_water', 'covered', 'religion', 'denomination', 'sport', 'stars', 'uic_ref', 'iata',
                'railway:station_category', 'station', 'information', 'dispensing', 'emergency', 'capacity', 'parking', 'self_service', 'compressed_air',
                'second_hand', 'description', 'museum', 'artwork_type', 'memorial', 'castle_type', 'bench', 'shelter', 'lockers', 'luggage_locker',
                'cash_in', 'train', 'repair', 'rental', 'cafe', 'restaurant', 'vending', 'tower:type', 'key_cutting', 'shower', 'playground', 'socket', 'food'}
LEAN_KEEP = {'name', 'shelter', 'bench', 'covered', 'wheelchair', 'wikidata', 'wikipedia'}   # kinds.json `lean`: bus stops, post boxes, playgrounds
GENERAL_KEEP_PREFIX = ('service:bicycle:', 'recycling:')
PLACE_TYPES = {'city': 'c', 'town': 't', 'village': 'v', 'suburb': 's', 'hamlet': 'h', 'quarter': 'q', 'neighbourhood': 'q'}
STREET_HIGHWAYS = {'residential', 'living_street', 'pedestrian', 'unclassified', 'tertiary', 'secondary', 'primary', 'trunk', 'road'}


class Kinds:
    """web/data/kinds.json as a matcher: the first kind in the file's order that fits the tags."""
    def __init__(self, path=KINDS_FILE):
        data = json.load(open(path, encoding='utf-8'))
        self.kinds = data['kinds']
        self.keys = {}     # key → [(order, kind, value or None for any, [(key, value) also required])]
        for order, k in enumerate(self.kinds):
            for spec in k['tags']:
                conds = [c.split('=', 1) for c in spec.split('&')]
                key, val = conds[0]
                self.keys.setdefault(key, []).append((order, k, None if val == '*' else val, [(a, b) for a, b in conds[1:]]))
        self.keep = GENERAL_KEEP | set(self.keys)

    def of(self, tags):
        """The kind of a place with these tags, or None. `tags` needs .get()."""
        best = None
        for key, specs in self.keys.items():
            v = tags.get(key)
            if v is None: continue
            for order, k, val, more in specs:
                if best is not None and order >= best[0]: continue
                if val is not None and v != val: continue
                if any(tags.get(a) != b for a, b in more): continue
                best = (order, k)
        return best[1] if best else None

    def compact(self, tags, lean=False):
        if lean: return {k: v for k, v in tags.items() if k in self.keys or k in LEAN_KEEP}
        # Names in other languages ride along (measured 2026-11-17: +0.1% on Saxony's places): a
        # traveller finds the place by the name they know, and reads it in their language.
        name = tags.get('name')
        return {k: v for k, v in tags.items() if k in self.keep or k.startswith(GENERAL_KEEP_PREFIX) or (NAME_LANG.match(k) and v != name)}


def fold(s):
    """A name folded for matching, the way web/src/names.js folds it (accents off, ß → ss, lowercase, words)."""
    import unicodedata
    s = unicodedata.normalize('NFKD', s)
    s = ''.join(FOLD_LETTERS.get(c, c) for c in ''.join(c for c in s if not unicodedata.combining(c)).lower())
    return ' '.join(''.join(c if c.isalnum() else ' ' for c in s).split())


# Letters that do not come apart into base + accent (web/src/knowledge.js FOLD_TABLE): a street
# is filed under the first letter of its folded name, so Łódzka is found under "l".
FOLD_LETTERS = {'ß': 'ss', 'ł': 'l', 'ø': 'o', 'đ': 'd', 'ð': 'd', 'þ': 'th', 'æ': 'ae', 'œ': 'oe', 'ı': 'i'}
# A name in another language: name:<language code>, optionally with a script (name:ja-Latn, name:zh-Hant).
# Not name:prefix, name:signed, name:etymology:… — those are not names.
NAME_LANG = re.compile(r'^name:[a-z]{2,3}(-[A-Za-z]{2,8})?$')


def other_names(tags):
    """The place's names in other languages, each once, as one string (the gazetteer matches any word of it)."""
    seen, out = {tags.get('name')}, []
    for k, v in tags.items():
        if (NAME_LANG.match(k) or k == 'int_name') and v and v not in seen:
            seen.add(v); out.append(v)
    return ' '.join(out)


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
    def __init__(self, kinds=None, streets=True):
        super().__init__()
        self.elements = {}   # "n123" / "w123" / "r123" → element
        self.seen_nodes = 0
        self.cells = set()   # 0.05° cells holding any OSM node at all: the ground this bake has seen
        self.kinds = kinds   # None = the food layer alone
        self.general = {}    # "n123" → [key, lat, lon, tags, kind id]
        self.places = {}     # node id → [name, type letter, lat, lon, population, other name]
        self.streets = {} if (kinds and streets) else None   # (folded name, ~1 km cell) → [name, lat, lon]

    def _general(self, key, tags, lat, lon):
        k = self.kinds.of(tags)
        if not k: return
        bake = k.get('bake', 'all')
        if bake == 'none' or (bake != 'all' and 'name' not in tags): return
        if bake == 'notable' and not (tags.get('wikidata') or tags.get('wikipedia') or tags.get('heritage')): return
        self.general[key] = [key, round(lat, 5), round(lon, 5), self.kinds.compact(dict(tags), lean=k.get('lean')), k['id']]

    def way(self, w):
        # Street names for the gazetteer: one point per name per ~1 km cell (joined per locality later).
        if self.streets is None: return
        tags = w.tags
        hw = tags.get('highway')
        if hw not in STREET_HIGHWAYS: return
        name = tags.get('name')
        if not name: return
        try:
            loc = w.nodes[len(w.nodes) // 2].location
            if not loc.valid(): return
            lat, lon = loc.lat, loc.lon
        except Exception:
            return
        key = (fold(name), int(lat * 100), int(lon * 100))
        if key not in self.streets: self.streets[key] = [name, round(lat, 5), round(lon, 5)]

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
        if not len(n.tags): return   # most nodes are bare points of a line
        if not is_food(n.tags):
            if self.kinds is not None and n.location.valid():
                pt = PLACE_TYPES.get(n.tags.get('place'))
                if pt and n.tags.get('name'):
                    try: pop = int(''.join(c for c in n.tags.get('population', '') if c.isdigit()) or 0)
                    except ValueError: pop = 0
                    self.places[n.id] = [n.tags['name'], pt, round(n.location.lat, 5), round(n.location.lon, 5), pop, other_names(dict(n.tags))]
                self._general(f'n{n.id}', n.tags, n.location.lat, n.location.lon)
            return
        if not n.location.valid(): return
        tags = keep_tags(dict(n.tags))
        self.elements[f'n{n.id}'] = {'type': 'node', 'id': n.id, 'lat': round(n.location.lat, 7), 'lon': round(n.location.lon, 7), 'tags': tags, 'timestamp': self._stamp(n), 'version': n.version}

    def area(self, a):
        # Closed ways and multipolygon relations: one point at the centre of the outer ring(s).
        food = is_food(a.tags)
        if not food and (self.kinds is None or not self.kinds.of(a.tags)): return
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
        if not food:
            self._general(f'{typ[0]}{oid}', a.tags, lat / n, lon / n)
            return
        self.elements[f'{typ[0]}{oid}'] = {'type': typ, 'id': oid, 'center': {'lat': round(lat / n, 7), 'lon': round(lon / n, 7)}, 'tags': keep_tags(dict(a.tags)), 'timestamp': self._stamp(a), 'version': a.version}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('extracts', nargs='+')
    ap.add_argument('-o', '--out', default='bake/out')
    ap.add_argument('--idx', default='flex_mem', help="pyosmium node index; for a large extract on a busy machine use a file: sparse_file_array,/tmp/eumaps-nodes.idx")
    ap.add_argument('--food-only', action='store_true', help='the food layer alone: no other kinds of place, no gazetteer')
    ap.add_argument('--no-streets', action='store_true', help='leave street names out of the gazetteer (towns and major features stay)')
    ap.add_argument('--region', action='append', default=[], metavar='EXTRACT=CODE[:NAME]', help='the ISO 3166-2 region an extract is, e.g. sachsen=DE-SN:Saxony (or a country: peru=PE). Written into index.json so the app knows the country and region of baked ground with nothing asked of any server. Repeat per extract.')
    ap.add_argument('--stamp-regions', action='store_true', help='read nothing: only write --region into the index.json of the bake already in --out (the extracts are named for their .poly files)')
    ap.add_argument('--graph', action='store_true', help='also bake the walk/bike graph beside the food layer (bake_graph.py): minutes and routes on the device')
    args = ap.parse_args()

    if args.stamp_regions:
        path = os.path.join(args.out, 'food', 'index.json')
        index = json.load(open(path, encoding='utf-8'))
        names = [extract_name(p) for p in args.extracts]
        if names != index.get('extracts'): sys.exit(f'{path} was baked from {index.get("extracts")}, not {names}')
        counts = [len(read_poly(poly_of(p))) if os.path.exists(poly_of(p)) else 0 for p in args.extracts]
        index['regions'] = regions_of(args.region, names, counts if 'polys' in index else None)
        with open(path, 'w', encoding='utf-8') as f: json.dump(index, f, ensure_ascii=False, separators=(',', ':'))
        print(f'wrote {len(index["regions"])} region(s) into {path}', file=sys.stderr)
        return
    baker = Baker(kinds=None if args.food_only else Kinds(), streets=not args.no_streets)
    poly_counts = []
    names = []
    polys = []       # each extract's boundary, when its .poly sits beside it
    have_all = True
    t0 = time.time()
    for path in args.extracts:
        names.append(extract_name(path))
        poly = poly_of(path)
        if os.path.exists(poly): rings = read_poly(poly); polys.extend(rings); poly_counts.append(len(rings))
        else:
            have_all = False; poly_counts.append(0)
            print(f'  no {poly}: coverage near this extract\'s edge will be approximate (download it from beside the extract)', file=sys.stderr)
        print(f'reading {path} …', file=sys.stderr, flush=True)
        baker.apply_file(path, locations=True, idx=args.idx)
        print(f'  {len(baker.elements):,} food places, {len(baker.general):,} other places so far ({baker.seen_nodes:,} nodes read, {time.time() - t0:.0f} s)', file=sys.stderr, flush=True)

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
    # Which country and region each extract is (--region): the app then knows where baked ground lies with nothing asked.
    if args.region: index['regions'] = regions_of(args.region, names, poly_counts if 'polys' in index else None)
    if baker.kinds is not None: index['general'] = write_general(baker, root)
    zones = sorted(set(zone_of.values()))
    if len(zones) == 1: index['tz'] = zones[0]
    elif zones: index['zones'] = zones; index['tzByTile'] = {k: zones.index(z) for k, z in zone_of.items()}
    with open(os.path.join(root, 'index.json'), 'w', encoding='utf-8') as f:
        json.dump(index, f, ensure_ascii=False, separators=(',', ':'))
    print(f'wrote {total:,} places in {len(keys):,} z{BUNDLE_ZOOM} bundles to {root} ({time.time() - t0:.0f} s)', file=sys.stderr)
    # The street network for getting there, for the tiles just written (a second read of the extracts).
    if args.graph:
        del baker
        import bake_graph
        sys.exit(bake_graph.main([*args.extracts, '-o', args.out, '--idx', args.idx]))


def extract_name(path):
    return os.path.basename(path).replace('-latest.osm.pbf', '').replace('.osm.pbf', '')


def poly_of(path):
    return os.path.join(os.path.dirname(path), extract_name(path) + '.poly')


def regions_of(specs, names, poly_counts):
    """--region sachsen=DE-SN:Saxony → [{country, subdivisions: [{code, name, level}], polys: [indices into index.polys]}].
    A bare country (peru=PE) has no subdivisions. poly_counts = how many boundary rings each extract brought (None: the bake has none)."""
    out = []
    for spec in specs:
        m = re.match(r'^([^=]+)=([A-Z]{2})(-[A-Z0-9]{1,3})?(?::(.+))?$', spec)
        if not m or m.group(1) not in names: sys.exit(f'--region {spec}: expected EXTRACT=CODE[:NAME] with EXTRACT one of {names} and CODE like DE-SN or PE')
        region = {'country': m.group(2), 'subdivisions': [{'code': m.group(2) + m.group(3), 'name': m.group(4) or m.group(2) + m.group(3), 'level': 4}] if m.group(3) else []}
        if poly_counts is not None:
            i = names.index(m.group(1)); first = sum(poly_counts[:i])
            region['polys'] = list(range(first, first + poly_counts[i]))
        out.append(region)
    return out


def write_general(baker, root):
    """The other kinds of place (places/12/x/y.json) and the gazetteer (names/). Returns what index.json says of them."""
    import shutil
    for sub in ('places', 'names'):
        shutil.rmtree(os.path.join(root, sub), ignore_errors=True)
    bundles = {}
    per_kind = collections.Counter()
    for key, lat, lon, tags, kind in baker.general.values():
        bundles.setdefault(tile_xy(lat, lon, BUNDLE_ZOOM), []).append([key, lat, lon, tags])
        per_kind[kind] += 1
    nbytes = 0
    for (x, y), els in sorted(bundles.items()):
        d = os.path.join(root, 'places', str(BUNDLE_ZOOM), str(x))
        os.makedirs(d, exist_ok=True)
        els.sort(key=lambda e: e[0])
        body = json.dumps(els, ensure_ascii=False, separators=(',', ':'))
        nbytes += len(body.encode('utf-8'))
        with open(os.path.join(d, f'{y}.json'), 'w', encoding='utf-8') as f: f.write(body)

    # The gazetteer. Places: towns, suburbs, villages (largest first). Features: named places of the
    # kinds marked `gaz` in kinds.json, and anything named that has both a Wikidata entry and a Wikipedia article.
    places = sorted(baker.places.values(), key=lambda p: ('cthsqv'.index(p[1]) if p[1] in 'ct' else 2, -p[4], p[0]))
    gaz = {k['id'] for k in baker.kinds.kinds if k.get('gaz')}
    features = []
    for key, lat, lon, tags, kind in baker.general.values():
        if tags.get('name') and (kind in gaz or (tags.get('wikidata') and tags.get('wikipedia'))):
            features.append([tags['name'], kind, lat, lon, key, 1 if tags.get('wikidata') else 0])
    features.sort(key=lambda f: (-f[5], f[0]))
    os.makedirs(os.path.join(root, 'names'), exist_ok=True)
    # Streets: each name once per locality, with the locality and the town it lies in (indexes into `places`).
    shards, n_streets, s_bytes = {}, 0, 0
    if baker.streets is not None:
        grid = {}
        for i, p in enumerate(places): grid.setdefault((int(p[2] * 5), int(p[3] * 5)), []).append(i)   # 0.2° cells
        def nearest(lat, lon, types, reach):
            best, bd = -1, 1e9
            ci, cj = int(lat * 5), int(lon * 5)
            cos = math.cos(math.radians(lat))
            for di in range(-reach, reach + 1):
                for dj in range(-reach, reach + 1):
                    for i in grid.get((ci + di, cj + dj), ()):
                        p = places[i]
                        if p[1] not in types: continue
                        d = (p[2] - lat) ** 2 + ((p[3] - lon) * cos) ** 2
                        if d < bd: best, bd = i, d
            return best
        seen = set()
        for (folded, _, _), (name, lat, lon) in sorted(baker.streets.items()):
            loc = nearest(lat, lon, 'ctvshq', 1)
            town = nearest(lat, lon, 'ct', 2)
            if (folded, loc) in seen: continue
            seen.add((folded, loc))
            ch = folded[:1]
            shards.setdefault(ch if ch.isascii() and ch.isalnum() else '_', []).append([name, lat, lon, loc, town])
            n_streets += 1
        os.makedirs(os.path.join(root, 'names', 's'), exist_ok=True)
        for ch, rows in shards.items():
            body = json.dumps(rows, ensure_ascii=False, separators=(',', ':'))
            s_bytes += len(body.encode('utf-8'))
            with open(os.path.join(root, 'names', 's', f'{ch}.json'), 'w', encoding='utf-8') as f: f.write(body)
    body = json.dumps({'format': 1, 'places': places, 'features': [f[:5] for f in features], 'streets': sorted(shards)}, ensure_ascii=False, separators=(',', ':'))
    with open(os.path.join(root, 'names', 'places.json'), 'w', encoding='utf-8') as f: f.write(body)
    print(f'wrote {len(baker.general):,} other places in {len(bundles):,} bundles ({nbytes / 1e6:.1f} MB); gazetteer: {len(places):,} towns and villages, '
          f'{len(features):,} features ({len(body.encode("utf-8")) / 1e6:.2f} MB), {n_streets:,} street names ({s_bytes / 1e6:.1f} MB)', file=sys.stderr)
    print('  by kind: ' + ', '.join(f'{k} {n:,}' for k, n in per_kind.most_common(25)), file=sys.stderr)
    return {'places': len(baker.general), 'tiles': [f'{x}/{y}' for (x, y) in sorted(bundles)], 'bytes': nbytes,
            'names': {'places': len(places), 'features': len(features), 'streets': n_streets}}


if __name__ == '__main__':
    main()
