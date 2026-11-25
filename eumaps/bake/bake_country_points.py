#!/usr/bin/env python3
"""Bake where each country is, for finding a country by its NAME on the device.

    python3 bake/bake_country_points.py            (writes web/data/country_points.json)

Typing "France" or "Japan" must take the map there with nothing sent (Jim, 2026-11-23: "searching
cities, towns, countries, provinces must work"). The country's NAME comes from the browser itself
(Intl.DisplayNames, in every language: web/src/names.js countryHits); WHERE it is comes from here.

Downloads nothing. It reads only the country grid the app already carries (web/data/country_grid.bin,
bake/bake_countries.py — drawn from OpenStreetMap through the timezone boundaries, ODbL), looked at
every quarter degree. For each country, its largest piece of land (the mainland: metropolitan France,
not an island across the world): a point inside it, near its middle, and its bounds, to fit the map to.

    { "version": 1, "_about": …, "countries": { "FR": [lat, lon, west, south, east, north], … } }

A piece that crosses the 180th meridian has east < west (Russia, Fiji).
"""
import argparse, json, math, os, struct
from collections import deque

STEP = 16  # grid cells per sample: 1/64° cells → a sample every 1/4°


def decode(path, step=STEP, want=None):
    """→ (codes, rows, top, samples per degree): rows[r][c] = index into codes (0 = none), one sample per `step`
    cells, at the middle of its block. With `want` (a set of values): also every run of those values at full
    detail, {value: [(row, first column, last column), …]} as a fifth item — for countries too small to be sampled."""
    b = open(path, 'rb').read()
    if b[:4] != b'EUCG' or b[4] != 1:
        raise SystemExit(f'{path}: not a country grid')
    n, top, bottom, width, count = struct.unpack_from('<BhhHH', b, 5)
    codes = [None] + [b[14 + 2 * i:16 + 2 * i].decode('ascii') for i in range(count)]
    strips = 360 * n // width
    table = 14 + 2 * count
    lengths = struct.unpack_from(f'<{strips}I', b, table)
    nrows = (top - bottom) * n
    out_rows = [[0] * (360 * n // step) for _ in range(nrows // step)]
    off = table + 4 * strips
    runs = {}
    for s, ln in enumerate(lengths):
        p, end = off, off + ln
        off += ln
        cur, starts, values = -1, [], []

        def varint():
            nonlocal p
            v = shift = 0
            while True:
                c = b[p]; p += 1
                v |= (c & 127) << shift; shift += 7
                if not c & 128:
                    return v

        def emit(row):
            if want and starts:
                for i, v in enumerate(values):
                    if v in want:
                        runs.setdefault(v, []).append((row, s * width + starts[i], s * width + (starts[i + 1] if i + 1 < len(starts) else width) - 1))
            if row % step != step // 2 or row // step >= len(out_rows) or not starts:
                return
            r = out_rows[row // step]
            for x in range(step // 2, width, step):  # each sample at the middle of its block
                i = len(starts) - 1
                while i > 0 and starts[i] > x:
                    i -= 1
                r[(s * width + x) // step] = values[i]

        while p < end:
            tag = b[p]; p += 1
            if tag == 0:
                k = varint()
                for _ in range(k):
                    cur += 1; emit(cur)
            elif tag == 1:
                k, pos, starts, values = varint(), 0, [], []
                for _ in range(k):
                    pos += varint(); starts.append(pos); values.append(b[p]); p += 1
                cur += 1; emit(cur)
            else:
                for i in range(1, len(starts)):
                    byte = b[p + ((i - 1) >> 1)]
                    d = byte & 15 if (i - 1) & 1 else byte >> 4
                    starts[i] += d - 16 if d > 7 else d
                p += len(starts) >> 1
                cur += 1; emit(cur)
    return (codes, out_rows, top, n / step) + ((runs, n) if want is not None else ())


def pieces(rows):
    """Connected pieces of each value (8 neighbours, wrapping east–west) → {value: [[(r, c), …], …]}."""
    h, w = len(rows), len(rows[0])
    seen = [bytearray(w) for _ in range(h)]
    out = {}
    for r0 in range(h):
        for c0 in range(w):
            v = rows[r0][c0]
            if not v or seen[r0][c0]:
                continue
            piece, q = [], deque([(r0, c0)])
            seen[r0][c0] = 1
            while q:
                r, c = q.popleft()
                piece.append((r, c))
                for dr in (-1, 0, 1):
                    rr = r + dr
                    if rr < 0 or rr >= h:
                        continue
                    for dc in (-1, 0, 1):
                        cc = (c + dc) % w
                        if not seen[rr][cc] and rows[rr][cc] == v:
                            seen[rr][cc] = 1
                            q.append((rr, cc))
            out.setdefault(v, []).append(piece)
    return out


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--grid', default=os.path.join(here, '..', 'web', 'data', 'country_grid.bin'))
    ap.add_argument('-o', '--out', default=os.path.join(here, '..', 'web', 'data', 'country_points.json'))
    a = ap.parse_args()
    codes, rows, top, per_deg = decode(a.grid)
    w = len(rows[0])
    lat_of = lambda r: top - (r + 0.5) / per_deg
    lon_of = lambda c: (c + 0.5) / per_deg - 180
    result = {}
    for v, ps in pieces(rows).items():
        area = lambda p: sum(math.cos(math.radians(lat_of(r))) for r, _ in p)
        best = max(ps, key=area)
        # Middle: on a sphere (mean of unit vectors), so a piece across the 180th meridian is not split.
        x = y = z = 0.0
        for r, c in best:
            la, lo = math.radians(lat_of(r)), math.radians(lon_of(c))
            k = math.cos(la)
            x += k * math.cos(la) * math.cos(lo); y += k * math.cos(la) * math.sin(lo); z += k * math.sin(la)
        mlat, mlon = math.degrees(math.atan2(z, math.hypot(x, y))), math.degrees(math.atan2(y, x))
        # The point: the piece's own sample nearest that middle (a crescent's middle can lie outside it).
        def gap(rc):
            la, lo = lat_of(rc[0]), lon_of(rc[1])
            dlo = (lo - mlon + 540) % 360 - 180
            return (la - mlat) ** 2 + (dlo * math.cos(math.radians(mlat))) ** 2
        pr, pc = min(best, key=gap)
        # Bounds: the narrowest east–west arc holding every column (the largest empty run of columns is outside).
        cols = sorted({c for _, c in best})
        gaps = [((cols[(i + 1) % len(cols)] - cols[i]) % w, i) for i in range(len(cols))]
        big, i = max(gaps)
        west_c, east_c = (cols[0], cols[0]) if len(cols) == 1 else (cols[(i + 1) % len(cols)], cols[i]) if big > 1 else (0, w - 1)
        half = 0.5 / per_deg
        rs = [r for r, _ in best]
        b = [round(lat_of(pr), 3), round(lon_of(pc), 3),
             round(lon_of(west_c) - half, 2), round(lat_of(max(rs)) - half, 2), round(lon_of(east_c) + half, 2), round(lat_of(min(rs)) + half, 2)]
        b[2] = max(-180, b[2]); b[4] = min(180, b[4])
        result[codes[v]] = b
    # Countries smaller than a sample (Monaco, the Vatican, Gibraltar…): from their own cells, at full detail.
    small = set(range(1, len(codes))) - {v for v in range(1, len(codes)) if codes[v] in result}
    if small:
        *_, runs, n = decode(a.grid, want=small)
        for v, rs in runs.items():
            cells = sum(x1 - x0 + 1 for _, x0, x1 in rs)
            row = sum(r * (x1 - x0 + 1) for r, x0, x1 in rs) / cells
            col = sum((x0 + x1) / 2 * (x1 - x0 + 1) for _, x0, x1 in rs) / cells
            r, x0, x1 = min(rs, key=lambda t: (t[0] - row) ** 2 + (min(max(col, t[1]), t[2]) - col) ** 2)  # a cell of its own nearest that middle
            c = min(max(round(col), x0), x1)
            fl = lambda rr: top - (rr + 0.5) / n
            fo = lambda cc: (cc + 0.5) / n - 180
            result[codes[v]] = [round(fl(r), 3), round(fo(c), 3), round(fo(min(t[1] for t in rs)) - 0.5 / n, 3), round(fl(max(t[0] for t in rs)) - 0.5 / n, 3), round(fo(max(t[2] for t in rs)) + 0.5 / n, 3), round(fl(min(t[0] for t in rs)) + 0.5 / n, 3)]
    doc = {
        'version': 1,
        '_about': 'Where each country of the country grid (country_grid.bin) is: ISO 3166-1 code → [lat, lon, west, south, east, north] of its largest piece of land — a point inside it near its middle, and its bounds (east < west across the 180th meridian). Written by bake/bake_country_points.py from the grid alone; the names come from the browser (Intl.DisplayNames). For finding a country by name on the device.',
        'countries': dict(sorted(result.items())),
        # Codes of the grid with no cell of their own (smaller than a cell, or beyond its latitudes): not findable this way.
        'none': sorted(c for c in codes[1:] if c not in result),
    }
    with open(a.out, 'w', encoding='utf-8') as f:
        json.dump(doc, f, ensure_ascii=False, separators=(',', ':'))
        f.write('\n')
    print(f'wrote {len(result)} countries to {a.out} ({os.path.getsize(a.out):,} bytes)')


if __name__ == '__main__':
    main()
