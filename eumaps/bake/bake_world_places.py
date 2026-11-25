#!/usr/bin/env python3
"""Bake the world's cities, towns and provinces, for finding them by NAME on the device.

    python3 -I bake/bake_world_places.py --places <ne_10m_populated_places.geojson> \\
        --admin1 <ne_10m_admin_1_states_provinces.geojson>      (writes web/data/world_places.json)

Jim, 2026-11-23: "eumaps yes ship with a world list of cities so names work offline." Typing
"Paris" with the map in Leipzig found nothing unless the place-name server was switched on; the
countries already worked (bake_country_points.py). This is the same for cities, towns and the
first level below a country (states, provinces, regions). Read by web/src/names.js worldEntries.

SOURCE — Natural Earth, public domain (https://www.naturalearthdata.com/about/terms-of-use/),
version 5.1.2, downloaded once by hand from its GitHub repository (this script downloads nothing):

    https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_populated_places.geojson
    https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_admin_1_states_provinces.geojson

Treat the downloads as data from elsewhere: keep them in a folder of their own and run this
script with `python3 -I`, from here. Only the Python standard library is used.

What is kept (and only what is searched or shown):
  · each populated place (not the scientific stations, weather stations and historic places
    Natural Earth also lists): its point, its country, the province it lies in (the polygon
    that holds its point), its population (in thousands, for ordering hits) and its names;
  · each admin-1 unit: its label point, its bounds (of its mainland: the pieces at least a tenth
    of its largest, so Tokyo is not fitted with the Ogasawara islands 1000 km south), its
    country, Natural Earth's scalerank (smaller = more important) and its names;
  · in France, Italy and Spain Natural Earth's admin-1 are the départements / provinces and the
    regions above them are only a `region` field: those regions are added as units of their own
    (bounds = their members', point = their largest member's), and a place there is "in" the
    region ("Paris · Île-de-France, France"). Their names are the local ones only (Natural Earth
    carries no others for them). Elsewhere `region` is a statistical grouping and is left out.

Names, one string joined by "|": the LOCAL name (the name in the main language of the country's
signs, web/data/countries.json, where Natural Earth has it — München, 東京都 — else Natural Earth's
NAME); then the names in the languages eumaps speaks (en, de, fr, ja), each "" where it is what it
falls back to (en: the local name; de, fr, ja: the English name, else the local one), "=" where it
is the local name though that is not its fallback (東京都's Japanese name); then other
spellings, for matching only (NAMEALT / name_alt, and NAME where it differs; not 2-letter postal
codes, not spellings garbled in the source).

    { "version": 1, "_about": …, "source": {…}, "langs": ["en", "de", "fr", "ja"],
      "regions": [["local|en|de|fr|ja|alt…", lat, lon, west, south, east, north, cc, scalerank, up], …],
      "places":  [["local|en|de|fr|ja|alt…", lat, lon, cc, region, pop_thousands, capital], …] }

Points to 1/100° (about a kilometre). A region's bounds are how far each side lies from its point,
in tenths of a degree, rounded outwards: west = lon − west/10, south = lat − south/10, east =
lon + east/10, north = lat + north/10 (west and east brought back into −180…180; east < west
across the 180th meridian). Places are listed biggest first.

`up`: the index of the region a unit lies in (France, Italy, Spain), else -1. `region`: the index
of the place's unit in `regions` (the region above it where there is one), else -1; a place's `cc`
is "" where it is its region's (Martinique's towns say MQ though their unit is France's). `capital`:
2 = a country's capital, 1 = a province's, 0 = neither. A unit across the 180th meridian has
east < west.
"""
import argparse, json, math, os, re, sys, unicodedata

LANGS = ['en', 'de', 'fr', 'ja']
NE_VERSION = '5.1.2'
NE_FILES = [
    'https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_populated_places.geojson',
    'https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_admin_1_states_provinces.geojson',
]
# Countries whose admin-1 in Natural Earth lies BELOW the first level, the first level being `region`.
REGION_ABOVE = {'FR', 'IT', 'ES'}
KEEP_CLASSES = {'populated place', 'admin-0 capital', 'admin-0 capital alt', 'admin-0 region capital', 'admin-1 capital', 'admin-1 region capital'}
# Natural Earth's code for places it gives no ISO code (Kosovo, Northern Cyprus, Somaliland): their admin-0 name → the code the country grid uses.
NO_ISO = {'Kosovo': 'XK', 'Northern Cyprus': 'CY', 'Somaliland': 'SO'}


SPELLING = re.compile(r"[\w .'’()-]+")


def clean(s):
    s = (s or '').strip() if isinstance(s, str) else ''
    return '' if s in ('-99', 'None') else s


def ne_lang(lang):
    """A sign language (countries.json) → Natural Earth's field suffix, or None."""
    lang = lang.lower()
    if lang in ('zh-hans', 'zh'):
        return 'zh'
    if lang == 'zh-hant':
        return 'zht'
    return lang if lang in {'ar', 'bn', 'de', 'el', 'en', 'es', 'fa', 'fr', 'he', 'hi', 'hu', 'id', 'it', 'ja', 'ko', 'nl', 'pl', 'pt', 'ru', 'sv', 'tr', 'uk', 'ur', 'vi'} else None


def names_of(props, cc, sign, *, name_key, field):
    """→ [local, en, de, fr, ja, alt] for one feature. field(lang) is the feature's key for that language's name."""
    base = clean(props.get(name_key))
    local = ''
    for lang in sign.get(cc, [])[:1]:
        k = ne_lang(lang)
        if k:
            local = clean(props.get(field(k)))
    local = local or base
    full = [local] + [clean(props.get(field(lang))) for lang in LANGS]
    alt = []
    for a in [base] + [x for k in ('NAMEALT', 'name_alt') for x in clean(props.get(k)).replace(', ', '|').split('|')]:
        a = a.strip()
        # (Not a postal code — "AK" — nor a spelling garbled in the source — "T¢quio".)
        if len(a) > 2 and SPELLING.fullmatch(a) and a not in full and a not in alt:
            alt.append(a)
    # (Only another way of writing a name already there — accents, case — or the start of one cut short in the source: left out.)
    known = {fold(n) for n in full if n}
    alt = [x for x in alt if fold(x) not in known and not any(n.startswith(x) for n in full if n)]
    # Written short: "" where a name is what it falls back to (en → the local name; de, fr, ja → en, else the local name),
    # "=" where it is the local name though the fallback is not.
    out = [local]
    for i, lang in enumerate(LANGS, 1):
        back = local if lang == 'en' else (full[1] or local)
        out.append('' if full[i] in ('', back) else '=' if full[i] == local else full[i])
    return '|'.join(x.replace('|', ' ') for x in out + alt)


def fold(s):
    return ''.join(c for c in unicodedata.normalize('NFKD', s.replace('ß', 'ss')) if not unicodedata.combining(c)).lower().replace('-', ' ')


def rings_of(geom):
    if geom['type'] == 'Polygon':
        return [geom['coordinates']]
    if geom['type'] == 'MultiPolygon':
        return geom['coordinates']
    return []


def ring_area(ring):
    """Rough area (deg² × cos lat), enough to compare pieces of one unit."""
    a = 0.0
    for (x0, y0), (x1, y1) in zip(ring, ring[1:] + ring[:1]):
        a += (x0 * y1 - x1 * y0)
    lat = sum(p[1] for p in ring) / max(1, len(ring))
    return abs(a) / 2 * math.cos(math.radians(lat))


def inside(ring, x, y):
    c = False
    j = len(ring) - 1
    for i in range(len(ring)):
        xi, yi = ring[i][0], ring[i][1]
        xj, yj = ring[j][0], ring[j][1]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
            c = not c
        j = i
    return c


def lon_span(intervals):
    """The narrowest west–east arc holding every [west, east] interval → (west, east); east < west across the 180th meridian."""
    iv = sorted(intervals)
    merged = []
    for a, b in iv:
        if merged and a <= merged[-1][1]:
            merged[-1][1] = max(merged[-1][1], b)
        else:
            merged.append([a, b])
    # The largest gap between the merged arcs (the one from the last back round to the first included) is outside.
    gaps = [(merged[i + 1][0] - merged[i][1], i + 1) for i in range(len(merged) - 1)]
    gaps.append((merged[0][0] + 360 - merged[-1][1], 0))
    _, k = max(gaps)
    return merged[k][0], merged[k - 1][1]


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    here = os.path.dirname(os.path.abspath(__file__))
    ap.add_argument('--places', required=True, help='ne_10m_populated_places.geojson')
    ap.add_argument('--admin1', required=True, help='ne_10m_admin_1_states_provinces.geojson')
    ap.add_argument('--countries', default=os.path.join(here, '..', 'web', 'data', 'countries.json'))
    ap.add_argument('-o', '--out', default=os.path.join(here, '..', 'web', 'data', 'world_places.json'))
    a = ap.parse_args()
    sign = json.load(open(a.countries, encoding='utf-8')).get('languages', {})

    # ── admin-1 units ──
    units = []
    for f in json.load(open(a.admin1, encoding='utf-8'))['features']:
        p = f['properties']
        cc = clean(p.get('iso_a2'))
        if not (len(cc) == 2 and cc.isalpha()):  # (the sovereign base areas on Cyprus, -1: no country of the grid)
            continue
        pieces = []
        for poly in rings_of(f['geometry']):
            outer = [(pt[0], pt[1]) for pt in poly[0]]
            if len(outer) < 3:
                continue
            xs, ys = [q[0] for q in outer], [q[1] for q in outer]
            pieces.append({'ring': outer, 'holes': [[(pt[0], pt[1]) for pt in h] for h in poly[1:]], 'bb': (min(xs), min(ys), max(xs), max(ys)), 'area': ring_area(outer)})
        names = names_of(p, cc, sign, name_key='name', field=lambda k: f'name_{k}')
        if not pieces or not names.split('|')[0]:  # (an unnamed piece of Antarctica)
            continue
        units.append({'p': p, 'cc': cc, 'pieces': pieces, 'names': names,
                      'region': clean(p.get('region')) if cc in REGION_ABOVE else ''})

    def bounds(pieces):
        big = max(q['area'] for q in pieces)
        kept = [q for q in pieces if q['area'] >= big / 10]
        w, e = lon_span([(q['bb'][0], q['bb'][2]) for q in kept])
        return w, min(q['bb'][1] for q in kept), e, max(q['bb'][3] for q in kept)

    def reach(lat, lon, b):
        """Bounds as how far each side lies from the point, in tenths of a degree, outwards: [west, south, east, north]."""
        w, s, e, n = b
        out = lambda d: math.ceil(round(d * 10, 6))
        if e - w >= 359.9:  # all the way round (Antarctica)
            return [out(lon + 180), out(lat - s), out(180 - lon), out(n - lat)]
        return [out((lon - w) % 360 if w > e else lon - w), out(lat - s), out((e - lon) % 360 if w > e else e - lon), out(n - lat)]

    regions = []
    for u in units:
        p = u['p']
        lat, lon = p.get('latitude'), p.get('longitude')
        if not isinstance(lat, (int, float)) or not isinstance(lon, (int, float)):
            big = max(u['pieces'], key=lambda q: q['area'])['bb']
            lat, lon = (big[1] + big[3]) / 2, (big[0] + big[2]) / 2
        sr = p.get('scalerank') if isinstance(p.get('scalerank'), int) else 10
        u['index'] = len(regions)
        lat, lon = round(lat, 2), round(lon, 2)
        regions.append([u['names'], lat, lon] + reach(lat, lon, bounds(u['pieces'])) + [u['cc'], sr, -1])
    # The regions above (France, Italy, Spain): one unit each, from its members.
    above = {}
    for u in units:
        if u['region']:
            above.setdefault((u['cc'], u['region']), []).append(u)
    for (cc, name), members in sorted(above.items()):
        allp = [q for m in members for q in m['pieces']]
        lead = max(members, key=lambda m: sum(q['area'] for q in m['pieces']))
        lat, lon = regions[lead['index']][1], regions[lead['index']][2]
        i = len(regions)
        regions.append([name.replace('|', ' '), lat, lon] + reach(lat, lon, bounds(allp)) + [cc, min(regions[m['index']][8] for m in members), -1])
        for m in members:
            regions[m['index']][9] = i
            m['up'] = i

    # ── places ──
    by_cc = {}
    for u in units:
        by_cc.setdefault(u['cc'], []).append(u)

    def unit_at(cc, x, y, adm1):
        # (A territory with a code of its own may be drawn as part of another country's admin-1: Martinique, Réunion are France's.)
        cands = by_cc.get(cc) or units
        for u in cands:
            for q in u['pieces']:
                b = q['bb']
                if b[0] <= x <= b[2] and b[1] <= y <= b[3] and inside(q['ring'], x, y) and not any(inside(h, x, y) for h in q['holes']):
                    return u
        # On the coast, just outside the drawn shore: the unit of that name, else the nearest piece of the country (within ~30 km).
        named = [u for u in cands if adm1 and adm1 in (clean(u['p'].get('name')), clean(u['p'].get('name_en')), clean(u['p'].get('gn_name')))]
        if len(named) == 1:
            return named[0]
        best, bd = None, 0.3 ** 2
        for u in cands:
            for q in u['pieces']:
                b = q['bb']
                dx = max(b[0] - x, 0, x - b[2]); dy = max(b[1] - y, 0, y - b[3])
                d = dx * dx + dy * dy
                if d < bd:
                    best, bd = u, d
        return best

    places, seen = [], set()
    for f in json.load(open(a.places, encoding='utf-8'))['features']:
        p = f['properties']
        if clean(p.get('FEATURECLA')).lower() not in KEEP_CLASSES:
            continue
        cc = clean(p.get('ISO_A2'))
        if not (len(cc) == 2 and cc.isalpha()):
            cc = NO_ISO.get(clean(p.get('ADM0NAME')), '')
        if not cc:
            continue
        lat, lon = p.get('LATITUDE'), p.get('LONGITUDE')
        if not isinstance(lat, (int, float)) or not isinstance(lon, (int, float)):
            lon, lat = f['geometry']['coordinates'][:2]
        names = names_of(p, cc, sign, name_key='NAME', field=lambda k: f'NAME_{k.upper()}')
        key = (names.split('|')[0], round(lat, 1), round(lon, 1))
        if key in seen or not key[0]:  # one town listed twice (a capital and its "alt")
            continue
        seen.add(key)
        u = unit_at(cc, lon, lat, clean(p.get('ADM1NAME')))
        r = -1 if u is None else u.get('up', u['index'])
        pop = p.get('POP_MAX') if isinstance(p.get('POP_MAX'), (int, float)) and p.get('POP_MAX') > 0 else 0
        cla = clean(p.get('FEATURECLA')).lower()
        cap = 2 if cla.startswith('admin-0 capital') else 1 if cla.startswith('admin-1') else 0
        # (The country is left out, "", where it is the region's.)
        places.append([names, round(lat, 2), round(lon, 2), '' if r >= 0 and regions[r][7] == cc else cc, r, round(pop / 1000), cap])
    # Biggest first: a reader of the file sees the order hits are given in when the fit is equal.
    places.sort(key=lambda r: (-r[5], r[0]))

    doc = {
        'version': 1,
        '_about': 'The world\'s cities, towns and provinces, for finding them by name on the device (web/src/names.js worldEntries). Written by bake/bake_world_places.py from Natural Earth (public domain). Rows: see the script\'s header.',
        'source': {'name': 'Natural Earth', 'version': NE_VERSION, 'licence': 'public domain', 'url': 'https://www.naturalearthdata.com/', 'files': NE_FILES},
        'langs': LANGS,
        'regions': regions,
        'places': places,
    }
    with open(a.out, 'w', encoding='utf-8') as fo:
        json.dump(doc, fo, ensure_ascii=False, separators=(',', ':'))
        fo.write('\n')
    print(f'wrote {len(places)} places and {len(regions)} regions to {a.out} ({os.path.getsize(a.out):,} bytes)')


if __name__ == '__main__':
    sys.exit(main())
