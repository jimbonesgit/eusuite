#!/usr/bin/env python3
"""Bake the country grid: which country a point is in, answered on the device.

    bake/.venv/bin/python bake/bake_countries.py -o web/data/country_grid.bin

eumaps needs the country a searched area is in (whose words stand on the signs, what a
kind of shop sells there, which clock the opening hours run on). It used to ask a server
for it. This file answers it with nothing sent: the world between 60° S and 84° N cut into
cells of 1/64° (about 1.7 km north–south), each holding a country or nothing (open sea).

Downloads nothing. It is made from two things already on the machine:

  · the timezone boundaries inside the `timezonefinder` package the baker already uses
    (timezone-boundary-builder: drawn from OpenStreetMap, © OpenStreetMap contributors, ODbL);
  · the IANA `zone.tab` of the system's tzdata (public domain): timezone → ISO 3166-1 code.

A timezone lies in one country, so the zone at a cell's middle names the cell's country.
That is as good as the grid: a place within about a kilometre of a border may be given the
neighbour. Good enough for a country code; a baked layer's own region record (bake.py
--region) is exact and is asked first.

The file (little-endian; read by web/src/region.js and tests/validate_data.py):

    'EUCG'  u8 version=1  u8 cells per degree  i16 top latitude  i16 bottom latitude
    u16 strip width in cells  u16 number of codes  codes (2 ASCII letters each; a cell's
    value is 1 + its index, 0 = no country)  u32 × strips: each strip's length in bytes
    then the strips, west to east. A strip is its rows from the top down, as records:
      0, varint n          the row above again, n times
      1, varint k, k × (varint columns since the last start, u8 value)   a row, in runs
      2, (k-1) nibbles     the row above with each run's start moved by -8…7 columns
"""
import argparse, os, struct, sys, time
from multiprocessing import Pool

N = 64                 # cells per degree
TOP, BOTTOM = 84, -60  # latitudes covered
STRIP_DEG = 8


def zone_countries(path):
    out = {}
    with open(path, encoding='utf-8') as f:
        for line in f:
            if line.startswith('#'): continue
            p = line.rstrip('\n').split('\t')
            if len(p) >= 3: out[p[2]] = p[0]
    return out


def sample(job):
    """The value of every cell of some rows."""
    rows, zone_tab = job
    from timezonefinder import TimezoneFinder
    tf = TimezoneFinder(in_memory=True)
    z2c = zone_countries(zone_tab)
    index = {c: i + 1 for i, c in enumerate(sorted(set(z2c.values())))}
    seen = {}
    out = []
    for r in rows:
        lat = TOP - (r + 0.5) / N
        row = bytearray(360 * N)
        for c in range(360 * N):
            z = tf.timezone_at(lat=lat, lng=-180 + (c + 0.5) / N)
            v = seen.get(z)
            if v is None: v = seen[z] = index.get(z2c.get(z), 0)
            row[c] = v
        out.append(bytes(row))
    return rows[0], out


def varint(out, n):
    while n >= 128:
        out.append(n & 127 | 128); n >>= 7
    out.append(n)


def runs_of(cells):
    starts, values, last = [], [], None
    for i, v in enumerate(cells):
        if v != last: starts.append(i); values.append(v); last = v
    return starts, values


def encode_strip(rows):
    out = bytearray(); prev_s = prev_v = None; rep = 0
    for cells in rows:
        s, v = runs_of(cells)
        if s == prev_s and v == prev_v: rep += 1; continue
        if rep: out.append(0); varint(out, rep); rep = 0
        if v == prev_v and all(-8 <= a - b <= 7 for a, b in zip(s, prev_s)):
            d = [(a - b) & 15 for a, b in zip(s[1:], prev_s[1:])]
            if len(d) % 2: d.append(0)
            out.append(2); out.extend((d[i] << 4) | d[i + 1] for i in range(0, len(d), 2))
        else:
            out.append(1); varint(out, len(s)); p = 0
            for a, b in zip(s, v):
                varint(out, a - p); out.append(b); p = a
        prev_s, prev_v = s, v
    if rep: out.append(0); varint(out, rep)
    return bytes(out)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('-o', '--out', default=os.path.join(os.path.dirname(__file__), '..', 'web', 'data', 'country_grid.bin'))
    ap.add_argument('--zone-tab', default='/usr/share/zoneinfo/zone.tab', help='IANA zone.tab (timezone → country code)')
    ap.add_argument('--jobs', type=int, default=max(1, (os.cpu_count() or 2) - 2))
    args = ap.parse_args(argv)
    codes = sorted(set(zone_countries(args.zone_tab).values()))
    if not codes or len(codes) > 255: sys.exit(f'{args.zone_tab}: {len(codes)} country codes (1–255 expected)')
    nrows = (TOP - BOTTOM) * N
    grid = [None] * nrows
    t0 = time.time()
    chunks = [(list(range(i, min(nrows, i + 32))), args.zone_tab) for i in range(0, nrows, 32)]
    with Pool(args.jobs) as pool:
        for done, (r0, rows) in enumerate(pool.imap_unordered(sample, chunks)):
            grid[r0:r0 + len(rows)] = rows
            if done % 40 == 0: print(f'  {done * 32:,} of {nrows:,} rows ({time.time() - t0:.0f} s)', file=sys.stderr, flush=True)
    width = STRIP_DEG * N
    strips = [encode_strip([row[c:c + width] for row in grid]) for c in range(0, 360 * N, width)]
    head = b'EUCG' + struct.pack('<BBhhHH', 1, N, TOP, BOTTOM, width, len(codes)) + ''.join(codes).encode('ascii')
    with open(args.out, 'wb') as f:
        f.write(head + struct.pack(f'<{len(strips)}I', *(len(s) for s in strips)) + b''.join(strips))
    print(f'wrote {args.out}: {os.path.getsize(args.out):,} bytes, {len(codes)} countries, cells of 1/{N}° ({time.time() - t0:.0f} s)', file=sys.stderr)


if __name__ == '__main__':
    main()
