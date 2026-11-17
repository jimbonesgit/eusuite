#!/usr/bin/env python3
"""The graph baker on a small made-up town — no real extract, no network.

    bake/.venv/bin/python tests/test_bake_graph.py

Writes the town as OSM XML, bakes it with bake/bake_graph.py, checks the bundles with the
baker's own reference reader, and leaves them in tests/fixtures/route/ — the SAME files the
browser tests (tests/engine.test.js "routing:" sections) load, so the Python writer and the
JavaScript reader are held to one fixture.

THE TOWN (100 m blocks; rows run west–east, columns south–north; (row, col)):

    row 5   T                         T = end of an unpaved track from (4,0), in the tile to the north
    row 4   +--^--+-----+-----+-----+   ^ = a bend 30 m north of the street, between col 0 and col 1
    row 3   +-->--+-->--+-->--+-->--+   one way eastbound (for bicycles; anyone may walk it)
    row 2   +-----+-----+-----+-----+
            ║     s                 |   the river: only "Bridge Street" (col 4) crosses it;
    row 1   +-----+-----+-----+-----+   s = steps at col 1; ║ = a motorway at col 0 (not for us)
    row 0   +--.--+-----+-----+-----+   . = a point in the middle of a straight block (thinned away)
           col0  col1  col2  col3  col4

The z12 tile boundary runs between col 1 and col 2, so the town is two bundles that have to
join. A private driveway hangs off (0,4) and must not be in the graph. Just outside the
corner (0,0) lies a 20 m footpath that touches no street (an "island": OSM has thousands).
"""
import json, math, os, shutil, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'bake'))
import bake_graph as bg  # noqa: E402

OUT = os.path.join(HERE, 'fixtures', 'route')
LAT0 = 51.34
LON_EDGE = 2188 / 4096 * 360 - 180          # the boundary between z12 tiles x=2187 and x=2188
M_LAT = 111194.93                            # metres per degree on the baker's sphere
M_LON = M_LAT * math.cos(math.radians(LAT0))


def at(row, col):
    """(lon, lat) of a street corner; col may be fractional. Column 2 sits 50 m east of the tile edge."""
    return (round(LON_EDGE + ((col - 2) * 100 + 50) / M_LON, 7), round(LAT0 + row * 100 / M_LAT, 7))


def town():
    nodes = {}                                # id → (lon, lat)
    ways = []                                 # (id, [node ids], {tags})
    nid = lambda r, c: 100 + r * 10 + c
    for r in range(5):
        for c in range(5): nodes[nid(r, c)] = at(r, c)
    nodes[900] = at(0, 0.5)                                   # the needless point on row 0
    lon, lat = at(4, 0.5); nodes[901] = (lon, round(lat + 30 / M_LAT, 7))   # the bend on row 4
    nodes[902] = at(5, 0)                                     # the track's end
    nodes[903] = at(0, 4.6)                                   # the driveway's end
    nodes[904] = at(0.1, -0.1); nodes[905] = at(0.1, -0.3)    # the island: a path that touches no street
    for r in range(5):
        ids = [nid(r, c) for c in range(5)]
        if r == 0: ids.insert(1, 900)
        if r == 4: ids.insert(1, 901)
        tags = {'highway': 'residential', 'name': f'Row {r}'}
        if r == 3: tags['oneway'] = 'yes'
        ways.append((10 + r, ids, tags))
    for c in range(4):
        ways.append((20 + c, [nid(0, c), nid(1, c)], {'highway': 'residential', 'name': f'Col {c} South'}))
        ways.append((30 + c, [nid(2, c), nid(3, c), nid(4, c)], {'highway': 'residential', 'name': f'Col {c} North'}))
    ways.append((40, [nid(r, 4) for r in range(5)], {'highway': 'tertiary', 'name': 'Bridge Street'}))
    ways.append((50, [nid(1, 1), nid(2, 1)], {'highway': 'steps'}))
    ways.append((51, [nid(1, 0), nid(2, 0)], {'highway': 'motorway', 'name': 'A 99'}))
    ways.append((52, [nid(4, 0), 902], {'highway': 'track'}))
    ways.append((53, [nid(0, 4), 903], {'highway': 'service', 'service': 'driveway', 'access': 'private'}))
    ways.append((54, [nid(0, 0), nid(0, 1)], {'building': 'yes'}))           # not a way at all
    ways.append((55, [904, 905], {'highway': 'footway'}))                    # 20 m of path, 14 m from the corner (0,0), joined to nothing
    ways.append((56, [nid(0, 3), nid(0, 4)], {'highway': 'corridor'}))       # an indoor passage: left out
    return nodes, ways


def write_osm(path, nodes, ways):
    with open(path, 'w', encoding='utf-8') as f:
        f.write('<?xml version="1.0" encoding="UTF-8"?>\n<osm version="0.6" generator="eumaps test">\n')
        for i, (lon, lat) in sorted(nodes.items()): f.write(f'  <node id="{i}" version="1" lat="{lat:.7f}" lon="{lon:.7f}"/>\n')
        for i, refs, tags in ways:
            f.write(f'  <way id="{i}" version="1">\n')
            for r in refs: f.write(f'    <nd ref="{r}"/>\n')
            for k, v in tags.items(): f.write(f'    <tag k="{k}" v="{v}"/>\n')
            f.write('  </way>\n')
        f.write('</osm>\n')


fails = 0
def ok(cond, msg):
    global fails
    print(('  ok  ' if cond else 'FAIL  ') + msg)
    if not cond: fails += 1


def main():
    nodes, ways_in = town()
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(OUT)
    osm = os.path.join(OUT, 'town.osm')
    write_osm(osm, nodes, ways_in)

    # ── tags → flags ──
    F = bg.way_flags
    ok(F({'highway': 'residential'}) == bg.FLAG_FOOT | bg.FLAG_BIKE_FWD | bg.FLAG_BIKE_BACK, 'a street: walked, cycled both ways')
    ok(F({'highway': 'residential', 'oneway': 'yes'}) == bg.FLAG_FOOT | bg.FLAG_BIKE_FWD, 'one way: cycled forward only, walked either way')
    ok(F({'highway': 'residential', 'oneway': 'yes', 'oneway:bicycle': 'no'}) & bg.FLAG_BIKE_BACK, 'oneway:bicycle=no opens it against the flow')
    ok(F({'highway': 'residential', 'oneway': '-1'}) == bg.FLAG_FOOT | bg.FLAG_BIKE_BACK, 'oneway=-1 runs backward')
    ok(F({'highway': 'motorway'}) == 0 and F({'highway': 'construction'}) == 0 and F({'building': 'yes'}) == 0, 'motorways, building sites and non-ways are left out')
    ok(F({'highway': 'footway'}) == bg.FLAG_FOOT | bg.FLAG_PATH, 'a footway is walked, not cycled')
    ok(F({'highway': 'footway', 'bicycle': 'yes'}) & bg.FLAG_BIKE_FWD, '… unless the map says bicycles may')
    ok(F({'highway': 'steps'}) == bg.FLAG_FOOT | bg.FLAG_STEPS | bg.FLAG_PATH, 'steps are steps')
    ok(F({'highway': 'track'}) & bg.FLAG_UNPAVED and not F({'highway': 'track', 'surface': 'asphalt'}) & bg.FLAG_UNPAVED, 'a track is loose ground unless it says paved')
    ok(F({'highway': 'residential', 'access': 'private'}) == 0 and F({'highway': 'residential', 'access': 'private', 'foot': 'yes'}) == bg.FLAG_FOOT, 'private is shut; foot=yes opens it to walkers only')
    ok(F({'highway': 'service', 'service': 'driveway'}) == 0, 'driveways are left out')
    ok(F({'highway': 'trunk'}) == 0 and F({'highway': 'trunk', 'sidewalk': 'both'}) == bg.FLAG_FOOT, 'a trunk road only where the map gives it a sidewalk or a cycle lane')
    ok(F({'highway': 'cycleway', 'foot': 'no'}) == bg.FLAG_BIKE_FWD | bg.FLAG_BIKE_BACK | bg.FLAG_PATH, 'a cycleway closed to walkers')
    ok(F({'highway': 'residential', 'bicycle': 'dismount'}) == bg.FLAG_FOOT, 'bicycle=dismount: pushed, so walked')

    # ── the bake ──
    ways = bg.Ways()
    bg.read_extract(osm, ways, 'flex_mem')
    ok(len(ways.start) == 5 + 8 + 1 + 1 + 1 + 1, f'17 ways kept of {len(ways_in)} (no motorway, driveway, building or indoor corridor) — got {len(ways.start)}')
    bundles = bg.build(ways, None, 2.0)
    total, n = bg.write(bundles, OUT, ['town'], note='made by tests/test_bake_graph.py')
    ok(sorted(bundles) == [(2187, 1365), (2188, 1365)], f'two bundles, either side of the tile edge — got {sorted(bundles)}')
    west = bg.decode(open(os.path.join(OUT, 'food', 'graph', '12', '2187', '1365.bin'), 'rb').read())
    east = bg.decode(open(os.path.join(OUT, 'food', 'graph', '12', '2188', '1365.bin'), 'rb').read())
    ok(len(west['ownX']) == 12 and len(east['ownX']) == 15, f"25 corners and the island's two ends: 12 west, 15 east — got {len(west['ownX'])}, {len(east['ownX'])}")
    ok(len(west['forX']) == 6 and len(east['forX']) == 0, f"the west bundle reaches six junctions outside it: the five row streets' next corners, and the track's end in the tile to the north (which has no bundle) — got {len(west['forX'])}, {len(east['forX'])}")
    edges = len(west['a']) + len(east['a'])
    ok(edges == 20 + 12 + 4 + 1 + 1 + 1, f'39 edges (20 row blocks, 12 column blocks, 4 of Bridge Street, steps, track, island) — got {edges}')
    ok(list(west['a']) == sorted(west['a']) and all(a < len(west['ownX']) for a in west['a']), 'edges are sorted by their start, which is always an own junction')
    key = lambda d: list(zip(d['ownX'].tolist(), d['ownY'].tolist()))
    ok(key(west) == sorted(key(west)) and key(east) == sorted(key(east)), 'own junctions are sorted by (x, y)')
    # Every foreign junction of the west bundle is an own junction of the east one, at the same world position.
    east_world = {(2188 * 65536 + x, 1365 * 65536 + y) for x, y in key(east)}
    joined = [(int(x), int(y)) in east_world for x, y in zip(west['forX'], west['forY'])]
    north = [int(y) >> 16 for x, y in zip(west['forX'], west['forY']) if (int(x), int(y)) not in east_world]
    ok(sum(joined) == 5 and north == [1364], f'the bundles join: five of west\'s foreign junctions are east\'s own, at the same world position; the sixth lies in tile y=1364 — got {sum(joined)}, {north}')
    lens = sorted(west['len'].tolist() + east['len'].tolist())
    ok(lens.count(100) == 37 and lens[-1] in (116, 117) and lens[0] == 20, f'37 blocks of 100 m; the bent block is 117 m, the island path 20 m — got {lens[0]}…{lens[-1]}, {lens.count(100)}×100')
    ok(int(west['gcount'].sum()) == 1 and int(east['gcount'].sum()) == 0, f"only the bend keeps a shape point (the needless one on row 0 is thinned away) — got {int(west['gcount'].sum())}")
    ok(sorted(west['names'][1:]) == ['Col 0 North', 'Col 0 South', 'Col 1 North', 'Col 1 South'] + [f'Row {r}' for r in range(5)], f"the west bundle names its own streets only — got {sorted(west['names'][1:])}")
    steps = [(int(l), int(n)) for l, f, n in zip(west['len'], west['flags'], west['name']) if f & bg.FLAG_STEPS]
    ok(steps == [(100, 0)], f'one flight of steps, 100 m, unnamed — got {steps}')
    oneway = [int(f) for d in (west, east) for f, n in zip(d['flags'], d['name']) if d['names'][n] == 'Row 3']
    ok(len(oneway) == 4 and all(f == bg.FLAG_FOOT | bg.FLAG_BIKE_FWD for f in oneway), 'Row 3 is one way for bicycles on all four blocks')
    idx = json.load(open(os.path.join(OUT, 'food', 'graph', 'index.json')))
    ok(idx['format'] == 1 and sorted(idx['tiles']) == ['2187/1365', '2188/1365'] and idx['speeds']['walkKmh'] == 4.8 and idx['bytes'] == total, 'the index lists both bundles, the speeds and the size')
    ok(open(os.path.join(OUT, 'food', 'graph', '12', '2187', '1365.bin'), 'rb').read(2) == b'\x1f\x8b', 'a bundle is gzip-wrapped')

    # What the browser tests need to know about the town.
    json.dump({'lat0': LAT0, 'lonEdge': LON_EDGE, 'mLat': M_LAT, 'mLon': M_LON,
               'corners': {f'{r},{c}': list(at(r, c)) for r in range(5) for c in range(5)},
               'trackEnd': list(nodes[902]), 'island': [list(nodes[904]), list(nodes[905])], 'tiles': ['2187/1365', '2188/1365']},
              open(os.path.join(OUT, 'town.json'), 'w'), indent=1)
    print(f'\n{"FAIL" if fails else "PASS"} — {fails} failed; fixture in {os.path.relpath(OUT, ROOT)} ({total} bytes in {n} bundles)')
    return 1 if fails else 0


if __name__ == '__main__':
    sys.exit(main())
