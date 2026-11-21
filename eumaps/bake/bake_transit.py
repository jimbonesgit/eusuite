#!/usr/bin/env python3
"""Bake a city's public-transport timetable (GTFS) into the compact file the app plans with.

    bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/leipzig/mdv_mastscharf_gtfs.zip \
        --id leipzig --name "Leipzig · MDV" --days 60

Reads the GTFS zip directly (nothing is fetched), keeps the trips that run on some day of
the window, and writes the city into the TIMETABLE SHELF (default bake/timetables/transit/,
gitignored, NOT under bake/out — nothing here rides in the APK):

    transit/catalogue.json          which cities can be downloaded: box, window (start, days,
                                    end), version, file, size, SHA-256, credits
    transit/<id>-<version>.bin      one city (gzip-wrapped), read by web/src/transit/timetable.js;
                                    the version is the start of the file's SHA-256, so a new
                                    bake never reuses a name (no host or phone cache can hand
                                    out a stale copy under it); the city's older file is removed

TIMETABLES PER CITY, ON DEMAND (Jim, 2026-11-19). Nothing is bundled with the app or sent to
everyone: the shelf folder is published by hand beside the web app's static files
(docs/HOSTING.md › Timetables), and a person who wants a city taps "Get" in Settings › Transit.
The phone reads catalogue.json only then (or when they tap Refresh), downloads the one file,
checks its size and SHA-256 against the catalogue, and only then replaces its old copy
(web/src/transit/shelf.js). Re-bake a city when its window runs out; nobody's phone
refreshes by itself unless that person switched "Keep up to date" on for that city.

The app plans journeys on the device with RAPTOR (web/src/transit/raptor.js): no server is
asked for a baked city. Times are SCHEDULED times; live delays are a separate, opt-in layer.

WHAT IS KEPT
  * stops = the places a vehicle halts at (GTFS location_type 0; platforms / masts where the
    feed has them), each pointing at its STATION (its parent_station, else itself), with the
    platform code where the feed gives one;
  * routes with short / long name, kind (tram, metro, rail, bus, ferry, cable, funicular,
    coach) and colours where the feed has them;
  * PATTERNS: trips of one route with the same stop sequence and the same may-board /
    may-alight flags, split further so that no trip overtakes another inside a pattern (the
    router finds "the next trip" by binary search, which needs that order);
  * each trip as (first departure, time PROFILE, service, headsign). A profile is the list of
    arrival / departure offsets along the pattern; trips that run the same profile at
    different times of day share it — that is most of the saving;
  * services resolved from calendar + calendar_dates into one bit per day of the WINDOW
    (start = --start or today, --days long, cut to the feed's own end date);
  * footpaths: GTFS transfers (type 2 = minimum time, type 3 = forbidden; trip- or
    route-specific rows are skipped; a row between stations applies to their platforms), and
    walking links to the nearest stops within --walk-m metres (at most --walk-k of them),
    at 4.8 km/h on the straight line × 1.3 — the same estimate the app states elsewhere.

THE FILE (little-endian; gzip-wrapped):

    'EUTT'  u8 format=1  u8[3] 0  u32 metaBytes  meta (UTF-8 JSON)  sections…

  meta.sections lists [name, dtype, count] in file order; dtype is u8 / u16 / u32 / i32.
  Every multi-byte section is stored BYTE-SHUFFLED (all low bytes, then all second bytes …)
  as in bake_graph.py, so gzip sees the runs of zero high bytes. meta also carries the
  string tables (names, platforms, route names, headsigns), the window and the credits.

  Sections (S stations, N stops, R routes, P patterns, T trips, F profiles, V services):
    stLat stLon i32[S]       station position, 1e-6 degrees
    stName u32[S]            index into meta.strings.names
    spLat spLon i32[N]       stop position
    spStation u32[N]         its station
    spPlat u16[N]            index into meta.strings.platforms (0 = none)
    spChange u16[N]          seconds needed to change vehicles at this stop
    rtShort rtLong u16[R]    indices into meta.strings.routes (0 = none)
    rtKind u8[R]             KIND below
    rtColor rtText u32[R]    0xRRGGBB; NO_COLOR = the feed has none
    rtAgency u16[R]          index into meta.agencies
    ptRoute u32[P]
    ptStops u32[P+1]         CSR into psStop / psFlags
    ptTrips u32[P+1]         CSR into the trip arrays (trips of a pattern sorted by departure)
    psStop u32[sum]          stop of each pattern position
    psFlags u8[sum]          1 = may not board here, 2 = may not alight here
    trDep u32[T]             departure at the first stop, seconds after the service day's
                             midnight; stored as the step from the trip before inside its
                             pattern (the first trip of a pattern absolute)
    trProf u32[T]            its profile
    trSvc u16[T]             its service
    trHead u16[T]            index into meta.strings.headsigns
    prStart u32[F+1]         CSR into prVal (two values per pattern position)
    prVal u16[sum]           per position: seconds from the previous position's departure to
                             this arrival (0 at the first), then seconds stood at the stop
    svBits u8[V*ceil(days/8)]  bit d of service v = it runs on window day d (day 0 = start)
    fpStart u32[N+1]         CSR: footpaths out of each stop
    fpTo u32[sum]  fpSec u16[sum]

  LIVE FEEDS (only when the city is baked with --rt-trip-updates, --rt-alerts and/or --rt-feed): the
  phone then reads the city's own GTFS-Realtime feeds (web/src/transit/realtime.js, gtfsrt.js) and
  needs the feed's ids to find our trips, stops and routes in them. The file then also carries
    trKey u32[T]             FNV-1a 32 of each trip's GTFS trip_id (fnv1a32 below; a collision is
                             caught by checking the update's stops and times)
    trDir u8[T]              each trip's direction_id (0 / 1; 255 = not given) — for feeds that name
                             trips by route + start time + direction instead of trip_id (HSL)
  and meta.strings gains stopIds [N], stationIds [S] (a station's own id, or its stop's) and
  routeIds [R]; meta.realtime (and the catalogue entry's `realtime`) = { tripUpdates, alerts,
  source: { name, url, licence }, headers? }. tripUpdates and alerts are each ONE address (a
  string, the first form, still read by every app) or, when there are several (New York's eight,
  a city's trains apart from its buses), a list. A feed carrying both (gtfs.de, Tisseo) is listed
  under both (--rt-feed) and fetched once. headers: what the operator asks clients to send
  (Entur's ET-Client-Name), from the closed list RT_HEADERS — never a key: the catalogue is public.
  A city without feeds pays nothing for this.
"""
import argparse, csv, datetime, glob, gzip, hashlib, io, json, math, os, sys, time, zipfile
from collections import defaultdict

FORMAT = 1
NO_COLOR = 0xFFFFFFFF
WALK_KMH = 4.8
DETOUR = 1.3
CHANGE_S = 60                 # default seconds to change vehicles at the same stop
M_LAT = 111194.93

# GTFS route_type (basic and extended) → our kinds.
KIND = {'tram': 0, 'metro': 1, 'rail': 2, 'bus': 3, 'ferry': 4, 'cable': 5, 'funicular': 6, 'coach': 7}


# Request headers a catalogue may ask the phone to send with a city's feeds (realtime.js FEED_HEADERS,
# MainActivity.FEED_HEADERS: the same closed list). Never a key: catalogue.json is public.
RT_HEADERS = ('ET-Client-Name',)
# What an operator asks every client for, added when its feeds are baked without saying it.
OPERATOR_HEADERS = {'api.entur.io': {'ET-Client-Name': 'jimbonesgit-eumaps'}}


def rt_headers(pairs, urls):
    """["Name: value", …] + the operators' own asks → the catalogue's headers map; refuses names off the list."""
    from urllib.parse import urlparse
    out = {}
    for u in urls:
        out.update(OPERATOR_HEADERS.get(urlparse(u).hostname or '', {}))
    for p in pairs:
        name, sep, val = p.partition(':')
        name, val = name.strip(), val.strip()
        canon = next((h for h in RT_HEADERS if h.lower() == name.lower()), None)
        if not sep or not canon:
            raise ValueError(f'--rt-header "{p}": only {", ".join(RT_HEADERS)} may be sent (and never a key — the catalogue is public)')
        if not (1 <= len(val) <= 200) or any(not (0x20 <= ord(c) <= 0x7e) for c in val):
            raise ValueError(f'--rt-header "{p}": the value must be 1–200 printable ASCII characters')
        out[canon] = val
    return out


def rt_block(trip_updates=(), alerts=(), feeds=(), headers=(), source='', name=''):
    """The `realtime` block from the command line's lists: one address stays a string, several are a list."""
    tu = list(dict.fromkeys([*trip_updates, *feeds]))
    al = list(dict.fromkeys([*alerts, *feeds]))
    for u in tu + al:
        if not u.startswith('https://'):
            raise ValueError(f'a live feed must be https:// (the phone refuses anything else): {u}')
        if any(c in u for c in ' {}') or u.rstrip().endswith('='):
            raise ValueError(f'a live feed address must be plain (no key, no placeholder): {u}')
    if len(tu) > 16 or len(al) > 16:
        raise ValueError('at most 16 feeds of each kind (the phone reads no more)')
    if not (tu or al):
        return None
    one = lambda l: l[0] if len(l) == 1 else l
    rt = {k: one(v) for k, v in (('tripUpdates', tu), ('alerts', al)) if v}
    rt['source'] = dict(zip(('name', 'url', 'licence'), source.split('|'))) if source else {'name': name}
    h = rt_headers(headers, tu + al)
    if h:
        rt['headers'] = h
    return rt


def fnv1a32(s):
    """The trip id hash the phone computes the same way (gtfsrt.js fnv1a32)."""
    h = 0x811c9dc5
    for b in s.encode('utf-8'):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def kind_of(route_type):
    t = int(route_type or 3)
    basic = {0: 'tram', 1: 'metro', 2: 'rail', 3: 'bus', 4: 'ferry', 5: 'tram', 6: 'cable', 7: 'funicular', 11: 'bus', 12: 'metro'}
    if t in basic: return KIND[basic[t]]
    if 100 <= t < 200: return KIND['rail']
    if 200 <= t < 300: return KIND['coach']
    if 400 <= t < 500: return KIND['metro'] if t in (400, 401, 402, 405) else KIND['rail']
    if 700 <= t < 800: return KIND['bus']
    if 800 <= t < 900: return KIND['bus']
    if 900 <= t < 1000: return KIND['tram']
    if 1000 <= t < 1300: return KIND['ferry']
    if 1300 <= t < 1400: return KIND['cable']
    if t == 1400: return KIND['funicular']
    return KIND['bus']


def rows(z, name):
    """A GTFS table as dicts; an absent optional table is empty."""
    try: f = z.open(name)
    except KeyError: return
    with f:
        r = csv.reader(io.TextIOWrapper(f, encoding='utf-8-sig', newline=''))
        head = next(r, None)
        if not head: return
        head = [h.strip() for h in head]
        for row in r:
            if row: yield dict(zip(head, row))


def secs(t):
    if not t: return None
    h, m, s = t.strip().split(':')
    return int(h) * 3600 + int(m) * 60 + int(s)


def ymd(s): return datetime.date(int(s[:4]), int(s[4:6]), int(s[6:8]))


def color(s):
    s = (s or '').strip().lstrip('#')
    if len(s) == 6:
        try: return int(s, 16)
        except ValueError: pass
    return NO_COLOR


def walk_s(m): return int(math.ceil(m * DETOUR / (WALK_KMH / 3.6)))


def dist_m(lat1, lon1, lat2, lon2):
    x = (lon2 - lon1) * M_LAT * math.cos(math.radians((lat1 + lat2) / 2))
    y = (lat2 - lat1) * M_LAT
    return math.hypot(x, y)


def shuffled(values, dtype):
    size = {'u8': 1, 'u16': 2, 'u32': 4, 'i32': 4}[dtype]
    fmt = {'u8': 'B', 'u16': 'H', 'u32': 'I', 'i32': 'i'}[dtype]
    import array
    a = array.array(fmt, values)
    if sys.byteorder != 'little': a.byteswap()
    b = a.tobytes()
    if size == 1: return b
    n = len(a)
    return b''.join(b[p::size] for p in range(size)) if n else b''


def unshuffled(buf, off, n, dtype):
    import array
    size = {'u8': 1, 'u16': 2, 'u32': 4, 'i32': 4}[dtype]
    fmt = {'u8': 'B', 'u16': 'H', 'u32': 'I', 'i32': 'i'}[dtype]
    raw = buf[off:off + n * size]
    if size > 1:
        out = bytearray(n * size)
        for p in range(size): out[p::size] = raw[p * n:(p + 1) * n]
        raw = bytes(out)
    a = array.array(fmt); a.frombytes(raw)
    if sys.byteorder != 'little': a.byteswap()
    return list(a)


def bake(gtfs_path, *, city_id, name, start=None, days=60, walk_m=300, walk_k=12, bbox=None, realtime=None, log=print):
    t0 = time.time()
    z = zipfile.ZipFile(gtfs_path)
    feed = next(rows(z, 'feed_info.txt'), {}) or {}
    agencies = list(rows(z, 'agency.txt'))
    tz = (agencies[0].get('agency_timezone') if agencies else '') or 'UTC'
    start = ymd(start) if start else datetime.date.today()
    end = ymd(feed['feed_end_date']) if feed.get('feed_end_date') else None
    if end is None:   # no feed_info: the last day any service runs
        last = [ymd(r['end_date']) for r in rows(z, 'calendar.txt')] + [ymd(r['date']) for r in rows(z, 'calendar_dates.txt') if r.get('exception_type') == '1']
        end = max(last) if last else None
    if end is not None:
        days = max(1, min(days, (end - start).days + 1))
    day0 = start - datetime.timedelta(days=1)   # the day before: its trips that run past midnight
    nd = days + 1                               # window days as baked: [start-1, start+days)

    # services → bits over [start-1 … start+days-1]
    bits = defaultdict(lambda: [0] * nd)
    for r in rows(z, 'calendar.txt'):
        a, b = ymd(r['start_date']), ymd(r['end_date'])
        wd = [r['monday'], r['tuesday'], r['wednesday'], r['thursday'], r['friday'], r['saturday'], r['sunday']]
        v = bits[r['service_id']]
        for i in range(nd):
            d = day0 + datetime.timedelta(days=i)
            if a <= d <= b and wd[d.weekday()] == '1': v[i] = 1
    for r in rows(z, 'calendar_dates.txt'):
        i = (ymd(r['date']) - day0).days
        if 0 <= i < nd: bits[r['service_id']][i] = 1 if r['exception_type'] == '1' else 0
    live_svc = {s for s, v in bits.items() if any(v)}
    log(f'  services {len(bits)}, running in the window {len(live_svc)}')

    routes = {r['route_id']: r for r in rows(z, 'routes.txt')}
    trips = {}
    for r in rows(z, 'trips.txt'):
        if r['service_id'] in live_svc and r['route_id'] in routes: trips[r['trip_id']] = r
    log(f'  trips running in the window {len(trips)}')

    stops_raw = {}
    for r in rows(z, 'stops.txt'):
        try: lat, lon = float(r['stop_lat']), float(r['stop_lon'])
        except (KeyError, ValueError): lat = lon = None
        stops_raw[r['stop_id']] = (r.get('stop_name', ''), lat, lon, r.get('location_type') or '0', r.get('parent_station') or '', (r.get('platform_code') or '').strip())

    def inside(sid):
        if not bbox: return True
        s = stops_raw.get(sid)
        return s and s[1] is not None and bbox[1] <= s[1] <= bbox[3] and bbox[0] <= s[2] <= bbox[2]

    # stop_times, trip by trip (the file is grouped by trip; checked)
    stop_ix = {}            # gtfs stop id → our stop index
    pattern_ix = {}         # (route, stops, flags) → pattern
    pattern_key = []
    profile_ix = {}         # (pattern, offsets) → profile
    profile_vals = []
    trips_by_pattern = defaultdict(list)   # pattern → [(dep, profile, svc, head, arrs, deps)]
    seen = set()
    cur, buf = None, []
    n_st = 0

    def flush(tid, buf):
        tr = trips.get(tid)
        if not tr or len(buf) < 2: return
        buf.sort(key=lambda x: x[0])
        if bbox:
            buf = [x for x in buf if inside(x[1])]
            if len(buf) < 2: return
        sids, flags, arr, dep = [], [], [], []
        for seq, sid, a, d, pu, do in buf:
            if sid not in stops_raw: return
            a = a if a is not None else d
            d = d if d is not None else a
            if a is None: return     # an untimed stop: interpolation is not done here
            sids.append(stop_ix.setdefault(sid, len(stop_ix)))
            flags.append((1 if pu == '1' else 0) | (2 if do == '1' else 0))
            arr.append(a); dep.append(d)
        flags[0] |= 2; flags[-1] |= 1          # nobody alights at the first stop or boards at the last
        for i in range(1, len(arr)):
            if arr[i] < dep[i - 1]: arr[i] = dep[i - 1]
            if dep[i] < arr[i]: dep[i] = arr[i]
        if dep[0] < arr[0]: dep[0] = arr[0]
        arr[0] = dep[0]
        pk = (tr['route_id'], tuple(sids), tuple(flags))
        p = pattern_ix.get(pk)
        if p is None: p = pattern_ix[pk] = len(pattern_key); pattern_key.append(pk)
        base = dep[0]
        vals = []
        for i in range(len(arr)):
            vals.append(0 if i == 0 else arr[i] - dep[i - 1]); vals.append(dep[i] - arr[i])
        if max(vals) > 65535: return
        fk = (p, tuple(vals))
        f = profile_ix.get(fk)
        if f is None: f = profile_ix[fk] = len(profile_vals); profile_vals.append(vals)
        trips_by_pattern[p].append((base, f, tr['service_id'], (tr.get('trip_headsign') or '').strip(), [x - base for x in arr], [x - base for x in dep], tid))

    for r in rows(z, 'stop_times.txt'):
        tid = r['trip_id']
        if tid != cur:
            if cur is not None:
                if cur in seen: raise SystemExit(f'stop_times.txt is not grouped by trip ({cur} comes back) — sort it first')
                seen.add(cur); flush(cur, buf)
            cur, buf = tid, []
        n_st += 1
        if tid in trips:
            buf.append((int(r['stop_sequence']), r['stop_id'], secs(r.get('arrival_time')), secs(r.get('departure_time')), r.get('pickup_type', ''), r.get('drop_off_type', '')))
    if cur is not None: flush(cur, buf)
    log(f'  stop_times read {n_st:,}; stops used {len(stop_ix):,}; patterns {len(pattern_key):,}; profiles {len(profile_vals):,}  ({time.time() - t0:.0f} s)')

    # split patterns so that no trip overtakes another (FIFO), order trips by departure
    final = []      # (route, stops, flags, [trip tuples])
    for p, pk in enumerate(pattern_key):
        lst = sorted(trips_by_pattern[p], key=lambda t: (t[0], t[4][-1]))
        subs = []
        for t in lst:
            for s in subs:
                last = s[-1]
                if all(t[0] + t[4][i] >= last[0] + last[4][i] and t[0] + t[5][i] >= last[0] + last[5][i] for i in range(len(t[4]))):
                    s.append(t); break
            else:
                subs.append([t])
        for s in subs: final.append((pk[0], pk[1], pk[2], s))
    log(f'  patterns after the no-overtaking split {len(final):,}')

    # stations and stops
    stops = [None] * len(stop_ix)
    for sid, i in stop_ix.items(): stops[i] = sid
    station_ix, stations = {}, []
    sp_station = []
    for sid in stops:
        nm, lat, lon, lt, parent, plat = stops_raw[sid]
        key = parent if parent and parent in stops_raw else sid
        if key not in station_ix:
            pn, plat_, plon, *_ = stops_raw[key]
            station_ix[key] = len(stations); stations.append((pn or nm, plat_ if plat_ is not None else lat, plon if plon is not None else lon))
        sp_station.append(station_ix[key])

    names, name_ix = [''], {'': 0}
    def sidx(table, index, s):
        s = s or ''
        if s not in index: index[s] = len(table); table.append(s)
        return index[s]
    plats, plat_ix = [''], {'': 0}
    rnames, rname_ix = [''], {'': 0}
    heads, head_ix = [''], {'': 0}

    st_name = [sidx(names, name_ix, s[0]) for s in stations]
    sp_plat = [sidx(plats, plat_ix, stops_raw[sid][5]) for sid in stops]

    # min change at a stop, and footpaths
    change = [CHANGE_S] * len(stops)
    children = defaultdict(list)
    for i, sid in enumerate(stops):
        children[sid].append(i)
        parent = stops_raw[sid][4]
        if parent: children[parent].append(i)
    fp = defaultdict(dict)              # from → {to: seconds}
    forbidden = set()
    n_tr = 0
    for r in rows(z, 'transfers.txt'):
        if r.get('from_trip_id') or r.get('to_trip_id') or r.get('from_route_id') or r.get('to_route_id'): continue
        a, b = children.get(r.get('from_stop_id', '')), children.get(r.get('to_stop_id', ''))
        if not a or not b: continue
        ty = (r.get('transfer_type') or '0').strip()
        mt = int(r['min_transfer_time']) if (r.get('min_transfer_time') or '').strip().isdigit() else None
        n_tr += 1
        for i in a:
            for j in b:
                if ty == '3': forbidden.add((i, j)); continue
                if i == j:
                    if ty == '2' and mt is not None: change[i] = min(65535, mt)
                    continue
                s = mt if (ty == '2' and mt is not None) else walk_s(dist_m(stops_raw[stops[i]][1], stops_raw[stops[i]][2], stops_raw[stops[j]][1], stops_raw[stops[j]][2]))
                fp[i][j] = min(fp[i].get(j, 1 << 30), max(s, 0))
    log(f'  transfers used {n_tr:,}')

    # walking links: nearest stops within walk_m (a grid of ~walk_m cells)
    cell = walk_m / M_LAT
    grid = defaultdict(list)
    lat_of = [stops_raw[s][1] for s in stops]; lon_of = [stops_raw[s][2] for s in stops]
    coslat = math.cos(math.radians(sum(lat_of) / max(1, len(lat_of))))
    for i in range(len(stops)): grid[(int(lat_of[i] / cell), int(lon_of[i] * coslat / cell))].append(i)
    n_walk = 0
    for i in range(len(stops)):
        gy, gx = int(lat_of[i] / cell), int(lon_of[i] * coslat / cell)
        near = []
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for j in grid.get((gy + dy, gx + dx), ()):
                    if j == i: continue
                    d = dist_m(lat_of[i], lon_of[i], lat_of[j], lon_of[j])
                    if d <= walk_m or sp_station[j] == sp_station[i]: near.append((d, j))
        near.sort()
        same = [x for x in near if sp_station[x[1]] == sp_station[i]]
        other = [x for x in near if sp_station[x[1]] != sp_station[i]][:walk_k]
        for d, j in same + other:
            if j in fp[i] or (i, j) in forbidden: continue
            s = walk_s(d)
            if sp_station[j] == sp_station[i]: s = max(s, CHANGE_S)
            fp[i][j] = s; n_walk += 1
    for (i, j) in forbidden: fp[i].pop(j, None)
    log(f'  walking links added {n_walk:,}')

    # routes in use
    route_ix, route_list = {}, []
    for rid, *_ in final:
        if rid not in route_ix: route_ix[rid] = len(route_list); route_list.append(rid)
    agency_ix = {a.get('agency_id', ''): k for k, a in enumerate(agencies)}
    rt = {'rtShort': [], 'rtLong': [], 'rtKind': [], 'rtColor': [], 'rtText': [], 'rtAgency': []}
    for rid in route_list:
        r = routes[rid]
        rt['rtShort'].append(sidx(rnames, rname_ix, (r.get('route_short_name') or '').strip()))
        rt['rtLong'].append(sidx(rnames, rname_ix, (r.get('route_long_name') or '').strip()))
        rt['rtKind'].append(kind_of(r.get('route_type')))
        c = color(r.get('route_color'))
        rt['rtColor'].append(c)
        rt['rtText'].append(color(r.get('route_text_color')) if c != NO_COLOR else NO_COLOR)
        rt['rtAgency'].append(agency_ix.get(r.get('agency_id', ''), 0) if len(agencies) > 1 else 0)

    # services in use, renumbered
    svc_ix, svc_list = {}, []
    pt_route, pt_stops, pt_trips, ps_stop, ps_flags = [], [0], [0], [], []
    tr_dep, tr_prof, tr_svc, tr_head, tr_key, tr_dir = [], [], [], [], [], []
    prof_ix2, pr_start, pr_val = {}, [0], []
    for rid, sids, flags, lst in final:
        pt_route.append(route_ix[rid])
        ps_stop.extend(sids); ps_flags.extend(flags); pt_stops.append(len(ps_stop))
        prev = 0
        for k, (dep, f, svc, head, _a, _d, tid) in enumerate(lst):
            tr_dep.append(dep if k == 0 else dep - prev); prev = dep
            tr_key.append(fnv1a32(tid))
            d = (trips[tid].get('direction_id') or '').strip()
            tr_dir.append(int(d) if d in ('0', '1') else 255)
            if f not in prof_ix2:
                prof_ix2[f] = len(pr_start) - 1; pr_val.extend(profile_vals[f]); pr_start.append(len(pr_val))
            tr_prof.append(prof_ix2[f])
            if svc not in svc_ix: svc_ix[svc] = len(svc_list); svc_list.append(svc)
            tr_svc.append(svc_ix[svc])
            tr_head.append(sidx(heads, head_ix, head))
        pt_trips.append(len(tr_dep))
    nb = (nd + 7) // 8
    sv_bits = []
    for svc in svc_list:
        v = bits[svc]; row = [0] * nb
        for d in range(nd):
            if v[d]: row[d >> 3] |= 1 << (d & 7)
        sv_bits.extend(row)
    assert len(svc_list) < 65536 and len(heads) < 65536 and len(rnames) < 65536 and len(plats) < 65536

    fp_start, fp_to, fp_sec = [0], [], []
    for i in range(len(stops)):
        for j, s in sorted(fp[i].items(), key=lambda x: x[1]):
            fp_to.append(j); fp_sec.append(min(65535, s))
        fp_start.append(len(fp_to))

    sections = [
        ('stLat', 'i32', [round(s[1] * 1e6) for s in stations]), ('stLon', 'i32', [round(s[2] * 1e6) for s in stations]),
        ('stName', 'u32', st_name),
        ('spLat', 'i32', [round(x * 1e6) for x in lat_of]), ('spLon', 'i32', [round(x * 1e6) for x in lon_of]),
        ('spStation', 'u32', sp_station), ('spPlat', 'u16', sp_plat), ('spChange', 'u16', change),
        ('rtShort', 'u16', rt['rtShort']), ('rtLong', 'u16', rt['rtLong']), ('rtKind', 'u8', rt['rtKind']),
        ('rtColor', 'u32', rt['rtColor']), ('rtText', 'u32', rt['rtText']), ('rtAgency', 'u16', rt['rtAgency']),
        ('ptRoute', 'u32', pt_route), ('ptStops', 'u32', pt_stops), ('ptTrips', 'u32', pt_trips),
        ('psStop', 'u32', ps_stop), ('psFlags', 'u8', ps_flags),
        ('trDep', 'u32', tr_dep), ('trProf', 'u32', tr_prof), ('trSvc', 'u16', tr_svc), ('trHead', 'u16', tr_head),
        ('prStart', 'u32', pr_start), ('prVal', 'u16', pr_val),
        ('svBits', 'u8', sv_bits),
        ('fpStart', 'u32', fp_start), ('fpTo', 'u32', fp_to), ('fpSec', 'u16', fp_sec),
    ]
    if realtime: sections += [('trKey', 'u32', tr_key), ('trDir', 'u8', tr_dir)]
    lats = [s[1] for s in stations]; lons = [s[2] for s in stations]
    meta = {
        'format': FORMAT, 'id': city_id, 'name': name, 'tz': tz,
        'start': start.strftime('%Y%m%d'), 'days': days, 'dayZero': day0.strftime('%Y%m%d'), 'bitDays': nd,
        'bbox': [round(min(lons), 5), round(min(lats), 5), round(max(lons), 5), round(max(lats), 5)],
        'baked': datetime.date.today().isoformat(),
        'feed': {k: feed.get(k, '') for k in ('feed_publisher_name', 'feed_publisher_url', 'feed_version', 'feed_start_date', 'feed_end_date')},
        'walk': {'kmh': WALK_KMH, 'detour': DETOUR, 'linkM': walk_m, 'changeS': CHANGE_S},
        'agencies': [a.get('agency_name', '') for a in agencies] if len(agencies) > 1 else [agencies[0].get('agency_name', '') if agencies else ''],
        'counts': {'stations': len(stations), 'stops': len(stops), 'routes': len(route_list), 'patterns': len(pt_route), 'trips': len(tr_dep), 'profiles': len(pr_start) - 1, 'services': len(svc_list), 'footpaths': len(fp_to)},
        'strings': {'names': names, 'platforms': plats, 'routes': rnames, 'headsigns': heads},
        'sections': [[n, t, len(v)] for n, t, v in sections],
    }
    if realtime:
        meta['realtime'] = realtime
        meta['strings'].update({'stopIds': stops, 'stationIds': [k for k, _ in sorted(station_ix.items(), key=lambda x: x[1])], 'routeIds': route_list})
    mj = json.dumps(meta, ensure_ascii=False, separators=(',', ':')).encode('utf-8')
    parts = [b'EUTT', bytes([FORMAT, 0, 0, 0]), len(mj).to_bytes(4, 'little'), mj]
    parts += [shuffled(v, t) for n, t, v in sections]
    raw = b''.join(parts)
    log(f'  {meta["counts"]}  raw {len(raw) / 1e6:.2f} MB  ({time.time() - t0:.0f} s)')
    return raw, meta


def decode(data):
    """The reference reader (the twin of web/src/transit/timetable.js decode) → (meta, {name: list})."""
    raw = gzip.decompress(data) if data[:2] == b'\x1f\x8b' else data
    assert raw[:4] == b'EUTT' and raw[4] == FORMAT, 'not an eumaps timetable'
    n = int.from_bytes(raw[8:12], 'little')
    meta = json.loads(raw[12:12 + n].decode('utf-8'))
    off = 12 + n
    out = {}
    for name, t, cnt in meta['sections']:
        out[name] = unshuffled(raw, off, cnt, t)
        off += cnt * {'u8': 1, 'u16': 2, 'u32': 4, 'i32': 4}[t]
    assert off == len(raw), 'timetable is cut short'
    return meta, out


CATALOGUE_FORMAT = 1


def end_day(meta):
    """The window's last day, YYYYMMDD (start + days - 1): the day after it, the city row says "Ended"."""
    d = datetime.datetime.strptime(meta['start'], '%Y%m%d').date() + datetime.timedelta(days=meta['days'] - 1)
    return d.strftime('%Y%m%d')


def write(raw, meta, out_root, sources):
    """Put one city on the shelf: <out_root>/transit/<id>-<version>.bin + its catalogue.json entry → (bytes, entry)."""
    d = os.path.join(out_root, 'transit')
    os.makedirs(d, exist_ok=True)
    gz = gzip.compress(raw, 9, mtime=0)
    sha = hashlib.sha256(gz).hexdigest()
    version = sha[:12]
    name = f'{meta["id"]}-{version}.bin'
    for old in glob.glob(os.path.join(d, f'{glob.escape(meta["id"])}-*.bin')):
        if os.path.basename(old) != name: os.remove(old)
    with open(os.path.join(d, name), 'wb') as f: f.write(gz)
    cp = os.path.join(d, 'catalogue.json')
    try:
        with open(cp, encoding='utf-8') as f: cat = json.load(f)
    except (OSError, ValueError): cat = {}
    if cat.get('format') != CATALOGUE_FORMAT: cat = {'format': CATALOGUE_FORMAT, 'cities': []}
    entry = {k: meta[k] for k in ('id', 'name', 'tz', 'start', 'days', 'bbox', 'baked', 'counts')}
    entry.update({'end': end_day(meta), 'version': version, 'file': name, 'bytes': len(gz), 'rawBytes': len(raw), 'sha256': sha, 'sources': sources})
    if meta.get('realtime'): entry['realtime'] = meta['realtime']
    cat['cities'] = sorted([c for c in cat.get('cities', []) if c.get('id') != meta['id']] + [entry], key=lambda c: c['id'])
    cat['updated'] = datetime.date.today().isoformat()
    tmp = cp + '.tmp'
    with open(tmp, 'w', encoding='utf-8') as f: json.dump(cat, f, ensure_ascii=False, indent=1)
    os.replace(tmp, cp)
    return len(gz), entry


def drop(out_root, city_id):
    """Take a city off the shelf (its file and its catalogue entry)."""
    d = os.path.join(out_root, 'transit')
    for old in glob.glob(os.path.join(d, f'{glob.escape(city_id)}-*.bin')): os.remove(old)
    cp = os.path.join(d, 'catalogue.json')
    with open(cp, encoding='utf-8') as f: cat = json.load(f)
    cat['cities'] = [c for c in cat.get('cities', []) if c.get('id') != city_id]
    with open(cp, 'w', encoding='utf-8') as f: json.dump(cat, f, ensure_ascii=False, indent=1)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('gtfs', nargs='?', help='a GTFS zip on disk')
    ap.add_argument('--id', help='short file name: leipzig, paris …')
    ap.add_argument('--name', help='what the app calls it')
    ap.add_argument('--start', help='first day of the window, YYYYMMDD (default today)')
    ap.add_argument('--days', type=int, default=60, help='window length in days, cut to the feed\'s end (default 60)')
    ap.add_argument('--walk-m', type=int, default=300, help='walking links to stops within this many metres (default 300)')
    ap.add_argument('--walk-k', type=int, default=12, help='at most this many walking links per stop to other stations (default 12)')
    ap.add_argument('--bbox', help='keep only stops inside west,south,east,north')
    ap.add_argument('--source', action='append', default=[], help='credit line(s): "name|url|licence|date"')
    ap.add_argument('--rt-trip-updates', metavar='URL', action='append', default=[], help='a GTFS-Realtime TripUpdates feed of the city (delays, cancellations): read by the phone, only while a journey or a stop\'s departures are open. Repeat it for a city whose updates are split (by line group, by mode)')
    ap.add_argument('--rt-alerts', metavar='URL', action='append', default=[], help='a GTFS-Realtime service alerts feed of the city (repeatable)')
    ap.add_argument('--rt-feed', metavar='URL', action='append', default=[], help='one feed carrying both trip updates and alerts (gtfs.de): read for both, fetched once (repeatable)')
    ap.add_argument('--rt-header', metavar='"NAME: value"', action='append', default=[], help='a header the operator asks clients to send with its feeds; only ' + ', '.join(RT_HEADERS) + ' (repeatable; never a key)')
    ap.add_argument('--rt-source', default='', help='credit for the live feeds: "name|url|licence"')
    ap.add_argument('--drop', metavar='ID', help='take this city off the shelf instead of baking')
    ap.add_argument('-o', '--out', default='bake/timetables', help='the shelf folder; the city goes into <out>/transit/ (default bake/timetables)')
    a = ap.parse_args(argv)
    if a.drop:
        drop(a.out, a.drop); print(f'dropped {a.drop} from {a.out}/transit/catalogue.json'); return
    if not (a.gtfs and a.id and a.name): ap.error('a GTFS zip, --id and --name are needed')
    apk = os.path.realpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'out'))
    if os.path.realpath(a.out) == apk or os.path.realpath(a.out).startswith(apk + os.sep):
        ap.error('bake/out rides in the Android app (its assets); timetables are downloaded per city, never bundled — use the default bake/timetables')
    bbox = [float(x) for x in a.bbox.split(',')] if a.bbox else None
    print(f'baking {a.gtfs} → {a.id}')
    try:
        realtime = rt_block(a.rt_trip_updates, a.rt_alerts, a.rt_feed, a.rt_header, a.rt_source, a.name)
    except ValueError as e:
        ap.error(str(e))
    raw, meta = bake(a.gtfs, city_id=a.id, name=a.name, start=a.start, days=a.days, walk_m=a.walk_m, walk_k=a.walk_k, bbox=bbox, realtime=realtime)
    sources = [dict(zip(('name', 'url', 'licence', 'date'), s.split('|'))) for s in a.source]
    gz, entry = write(raw, meta, a.out, sources)
    print(f'  wrote {a.out}/transit/{entry["file"]}  {gz / 1e6:.2f} MB gzip ({len(raw) / 1e6:.2f} MB raw); window {meta["start"]} + {meta["days"]} days (ends {entry["end"]}); sha256 {entry["sha256"][:16]}…')
    print(f'  catalogue: {a.out}/transit/catalogue.json — publish the transit/ folder beside the web app (docs/HOSTING.md › Timetables)')


if __name__ == '__main__':
    main()
