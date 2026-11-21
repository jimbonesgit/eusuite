#!/usr/bin/env python3
"""The timetable baker on a small made-up network — no real feed, no network.

    bake/.venv/bin/python tests/test_bake_transit.py

Writes the network as a GTFS zip, bakes it with bake/bake_transit.py, checks the file with the
baker's own reference reader, and leaves it on a shelf in tests/fixtures/transit/transit/ (catalogue.json
+ town-<version>.bin, exactly as a phone downloads it) — the SAME file the
browser tests (tests/transit.test.js, part of tests/run.html) plan on and check against a
brute-force search, so the Python writer and the JavaScript reader are held to one fixture.

THE NETWORK (stops ~550 m apart; the window starts Monday 2026-11-16, 14 days):

          B1
          |
          B2                     A  tram  A1 → A5, every 10 min 06:00–23:50 and at 23:59 on weekdays (the
          |                              last ones run past midnight), every 20 min at weekends; an
    A1 -- A2 -- Centre -- A4 -- A5        EXPRESS on the same stops hourly at :02 that overtakes
    |           |               :         the local (so the pattern must be split); and back
    D_mid       B4              E1 -- E2  A5 → A1 every 15 min on weekdays.
     \\          |              /         B  bus   B1 → B5 every 15 min daily; the 23:05 trip lets
      `-------- B5 ------------'                   nobody board at B4.
                                          D  bus   A1 → D_mid → B5, every 30 min: no change but slow.
                                          E  bus   B5 → E1 → E2 every 20 min.

  Centre is ONE station with two platforms (A's and B's, 20 m apart); changing there takes 3 min
  (transfers.txt, station to station). A5 → E1 is forbidden (transfer_type 3) although they are
  150 m apart: E2 must be reached through B5. Thursday 2026-11-19 is a holiday: the weekday
  service is removed and the weekend one added (calendar_dates).
"""
import io, json, math, os, shutil, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(ROOT, 'bake'))
import bake_transit as bt  # noqa: E402

OUT = os.path.join(HERE, 'fixtures', 'transit')
LAT, LON, DLON, DLAT = 51.34, 12.30, 0.008, 0.006

STOPS = {  # id: (name, lat, lon, parent, platform)
    'A1': ('West', LAT, LON, '', ''), 'A2': ('Second', LAT, LON + DLON, '', ''),
    'C': ('Centre', LAT, LON + 2 * DLON, '', ''),
    'C:A': ('Centre', LAT, LON + 2 * DLON, 'C', '1'), 'C:B': ('Centre', LAT + 0.00018, LON + 2 * DLON, 'C', '2'),
    'A4': ('Fourth', LAT, LON + 3 * DLON, '', ''), 'A5': ('East', LAT, LON + 4 * DLON, '', ''),
    'B1': ('North End', LAT + 2 * DLAT, LON + 2 * DLON, '', ''), 'B2': ('North', LAT + DLAT, LON + 2 * DLON, '', ''),
    'B4': ('South', LAT - DLAT, LON + 2 * DLON, '', ''), 'B5': ('South End', LAT - 2 * DLAT, LON + 2 * DLON, '', ''),
    'Dm': ('Mill', LAT - DLAT, LON, '', ''),
    'E1': ('Harbour', LAT - 0.0012, LON + 4 * DLON, '', ''), 'E2': ('Lighthouse', LAT - 0.0012, LON + 5 * DLON, '', ''),
}


# ── GTFS-Realtime, written by hand (protobuf wire format; no library) — the fixtures the phone's reader is tested on ──
def _varint(n):
    n &= (1 << 64) - 1
    out = bytearray()
    while True:
        b = n & 0x7F; n >>= 7
        if n: out.append(b | 0x80)
        else: out.append(b); return bytes(out)
def _key(f, w): return _varint((f << 3) | w)
def pb_int(f, n): return _key(f, 0) + _varint(n)
def pb_str(f, s): b = s.encode('utf-8') if isinstance(s, str) else s; return _key(f, 2) + _varint(len(b)) + b
def pb_msg(f, *parts): return pb_str(f, b''.join(parts))
def pb_tr(f, *texts): return pb_msg(f, *[pb_msg(1, pb_str(1, t), *([pb_str(2, l)] if l else [])) for t, l in texts])

RT_AT = 1794812360  # 2026-11-16 06:59:20 UTC: 40 s before the app tests' clock (08:00 Berlin)

def feed(*entities): return pb_msg(1, pb_str(1, '2.0'), pb_int(2, 0), pb_int(3, RT_AT)) + b''.join(entities)

def trip_updates():
    """The 08:02 express on time at West, +2 min at Centre; the 08:05 bus 22 +4 min from Centre; the 08:20 bus cancelled;
    the 08:35 bus skipping South; a trip nobody knows; an update for another day (not today's trip)."""
    stu = lambda stop, arr=None, dep=None, rel=None: pb_msg(2, *([pb_msg(2, pb_int(1, arr))] if arr is not None else []), *([pb_msg(3, pb_int(1, dep))] if dep is not None else []), pb_str(4, stop), *([pb_int(5, rel)] if rel is not None else []))
    tu = lambda tid, *parts, date='20261116', rel=None: pb_msg(2, pb_str(1, f'tu-{tid}-{date}'), pb_msg(3, pb_msg(1, pb_str(1, tid), pb_str(3, date), *([pb_int(4, rel)] if rel is not None else [])), *parts))
    return feed(
        tu('Ax1', stu('A1', dep=0), stu('C:A', arr=120, dep=120)),
        tu('BWD8', stu('C:B', arr=210, dep=240)),
        tu('BWD9', rel=3),
        tu('BWD10', stu('B2', dep=60), stu('B4', rel=1)),
        tu('nobody-knows', stu('A1', dep=300)),
        tu('BWD11', stu('B1', dep=600), date='20261117'),
    )

def alerts():
    """Roadworks on line 22 (English and German), South closed, one long over."""
    period = lambda a, b: pb_msg(1, pb_int(1, a), pb_int(2, b))
    return feed(
        pb_msg(2, pb_str(1, 'roadworks'), pb_msg(5, period(RT_AT - 86400, RT_AT + 7 * 86400), pb_msg(5, pb_str(2, 'B')), pb_int(6, 10), pb_int(7, 3),
               pb_tr(10, ('Roadworks on the Ring', 'en'), ('Bauarbeiten am Ring', 'de')), pb_tr(11, ('Line 22 runs up to 5 min late.', 'en')))),
        pb_msg(2, pb_str(1, 'south'), pb_msg(5, pb_msg(5, pb_str(5, 'B4')), pb_int(7, 1), pb_tr(10, ('South stop closed', ''))))  ,
        pb_msg(2, pb_str(1, 'old'), pb_msg(5, period(RT_AT - 10 * 86400, RT_AT - 9 * 86400), pb_msg(5, pb_str(2, 'A')), pb_int(7, 1), pb_tr(10, ('Long over', 'en')))),
    )


def _local(h, m, s=0):
    """2026-11-16 h:m:s in Berlin → s since 1970 (CET: UTC+1)."""
    import datetime
    return int(datetime.datetime(2026, 11, 16, h, m, s, tzinfo=datetime.timezone(datetime.timedelta(hours=1))).timestamp())

def combined():
    """ONE feed with trip updates AND alerts (as gtfs.de, Tisseo), its trips named WITHOUT trip_id (as HSL):
    the 08:00 tram 1 WESTBOUND by route + start time + date + direction 1, +3 min from East (the eastbound 08:00
    has the same route, start and date: only the direction tells them apart); bus E's 08:10 and 08:30 by a stop
    and its scheduled time only (scheduled_time given; time − delay), +5 and +2 min at Harbour; the roadworks
    alert again (the same alert in two feeds is said once) and Harbour's lift out of order."""
    ev = lambda delay=None, time=None, sched=None: b''.join([*([pb_int(1, delay)] if delay is not None else []), *([pb_int(2, time)] if time is not None else []), *([pb_int(4, sched)] if sched is not None else [])])
    stu = lambda stop, dep: pb_msg(2, pb_msg(3, dep), pb_str(4, stop))
    period = lambda a, b: pb_msg(1, pb_int(1, a), pb_int(2, b))
    return feed(
        pb_msg(2, pb_str(1, 'hsl-1'), pb_msg(3, pb_msg(1, pb_str(2, '08:00:00'), pb_str(3, '20261116'), pb_str(5, 'A'), pb_int(6, 1)), stu('A5', ev(delay=180)))),
        pb_msg(2, pb_str(1, 'stop-1'), pb_msg(3, pb_msg(1, pb_str(5, 'E')), stu('E1', ev(time=_local(8, 14, 30) + 300, sched=_local(8, 14, 30))))),
        pb_msg(2, pb_str(1, 'stop-2'), pb_msg(3, pb_msg(1), stu('E1', ev(delay=120, time=_local(8, 34, 30) + 120)))),
        pb_msg(2, pb_str(1, 'roadworks'), pb_msg(5, period(RT_AT - 86400, RT_AT + 7 * 86400), pb_msg(5, pb_str(2, 'B')), pb_int(6, 10), pb_int(7, 3),
               pb_tr(10, ('Roadworks on the Ring', 'en'), ('Bauarbeiten am Ring', 'de')), pb_tr(11, ('Line 22 runs up to 5 min late.', 'en')))),
        pb_msg(2, pb_str(1, 'harbour-lift'), pb_msg(5, pb_msg(5, pb_str(5, 'E1')), pb_int(7, 11), pb_tr(10, ('Harbour: lift out of order', 'en')))),
    )


def hms(s): return f'{s // 3600:02d}:{s % 3600 // 60:02d}:{s % 60:02d}'


def network():
    trips, st = [], []

    def trip(tid, route, svc, head, start, stops, hops, dwell=30, pickup=None):
        trips.append((route, svc, tid, head, '1' if tid.startswith('Ar') else '0'))
        t = start
        for i, s in enumerate(stops):
            if i: t += hops[i - 1] if isinstance(hops, list) else hops
            arr = t
            dep = t + (dwell if 0 < i < len(stops) - 1 else 0)
            pu = '1' if pickup and s in pickup else ('1' if i == len(stops) - 1 else '0')
            do = '1' if i == 0 else '0'
            st.append((tid, hms(arr), hms(dep), s, i + 1, pu, do))
            t = dep
    A = ['A1', 'A2', 'C:A', 'A4', 'A5']
    for k, t in enumerate(list(range(6 * 3600, 24 * 3600, 600)) + [23 * 3600 + 59 * 60]): trip(f'Aw{k}', 'A', 'WD', 'East', t, A, 150)
    for k, t in enumerate(range(6 * 3600, 24 * 3600, 1200)): trip(f'Ae{k}', 'A', 'WE', 'East', t, A, 120)
    for k, h in enumerate(range(7, 22)): trip(f'Ax{k}', 'A', 'WD', 'East (express)', h * 3600 + 120, A, 60, dwell=0)
    for k, t in enumerate(range(6 * 3600, 23 * 3600, 900)): trip(f'Ar{k}', 'A', 'WD', 'West', t, A[::-1], 120)
    B = ['B1', 'B2', 'C:B', 'B4', 'B5']
    for svc in ('WD', 'WE'):
        for k, t in enumerate(range(6 * 3600 + 300, 23 * 3600 + 301, 900)):
            trip(f'B{svc}{k}', 'B', svc, 'South End', t, B, 150, pickup={'B4'} if t == 23 * 3600 + 300 else None)
    for k, t in enumerate(range(6 * 3600, 22 * 3600, 1800)): trip(f'D{k}', 'D', 'WD', 'South End', t, ['A1', 'Dm', 'B5'], [600, 900])
    for svc in ('WD', 'WE'):
        for k, t in enumerate(range(6 * 3600 + 600, 23 * 3600, 1200)): trip(f'E{svc}{k}', 'E', svc, 'Lighthouse', t, ['B5', 'E1', 'E2'], [240, 120])
    return trips, st


def write_gtfs(path):
    trips, st = network()
    files = {
        'agency.txt': 'agency_id,agency_name,agency_url,agency_timezone\nT,Town Transit,https://example.invalid,Europe/Berlin\n',
        'feed_info.txt': 'feed_publisher_name,feed_publisher_url,feed_lang,feed_start_date,feed_end_date,feed_version\nTown,https://example.invalid,en,20261101,20261231,test\n',
        'routes.txt': 'route_id,agency_id,route_short_name,route_long_name,route_type,route_color,route_text_color\n'
                      'A,T,1,Tram One,0,C0392B,FFFFFF\nB,T,22,,3,,\nD,T,D,Mill line,3,2E86C1,FFFFFF\nE,T,E,,3,,\n',
        'calendar.txt': 'service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n'
                        'WD,1,1,1,1,1,0,0,20261101,20261231\nWE,0,0,0,0,0,1,1,20261101,20261231\n',
        'calendar_dates.txt': 'service_id,date,exception_type\nWD,20261119,2\nWE,20261119,1\n',
        'stops.txt': 'stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station,platform_code\n' + ''.join(
            f'{k},{v[0]},{v[1]:.6f},{v[2]:.6f},{1 if k == "C" else 0},{v[3]},{v[4]}\n' for k, v in STOPS.items()),
        'trips.txt': 'route_id,service_id,trip_id,trip_headsign,direction_id\n' + ''.join(f'{r},{s},{t},{h},{d}\n' for r, s, t, h, d in trips),
        'stop_times.txt': 'trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type\n' + ''.join(','.join(map(str, r)) + '\n' for r in st),
        'transfers.txt': 'from_stop_id,to_stop_id,transfer_type,min_transfer_time\nC,C,2,180\nA5,E1,3,\n',
    }
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED) as z:
        for n, t in files.items(): z.writestr(n, t)
    return len(trips)


def main():
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(OUT)
    src = os.path.join(OUT, 'town-gtfs.zip')
    n_trips = write_gtfs(src)
    # several feeds of each kind, one of them carrying both (written relative: the phone reads them beside catalogue.json)
    rt = {'tripUpdates': ['rt/trip-updates.pb', 'rt/combined.pb'], 'alerts': ['rt/alerts.pb', 'rt/combined.pb'], 'source': {'name': 'Town Transit', 'url': 'https://example.invalid/rt', 'licence': 'none'},
          'headers': {'ET-Client-Name': 'jimbonesgit-eumaps'}}
    raw, meta = bt.bake(src, city_id='town', name='Town', start='20261116', days=14, realtime=rt, log=lambda *_: None)
    credit = [{'name': 'made up', 'url': '', 'licence': 'none', 'date': '2026-11-18'}]
    fails = []
    def check(cond, msg):
        print(('  ok  ' if cond else 'FAIL  ') + msg)
        if not cond: fails.append(msg)
    # the shelf: a stale file of the same city is replaced, another city's is left alone
    shelf = os.path.join(OUT, 'transit')
    os.makedirs(shelf)
    for n in ('town-000000000000.bin', 'other-111111111111.bin'): open(os.path.join(shelf, n), 'wb').write(b'old')
    gz, entry = bt.write(raw, meta, OUT, credit)
    plain_raw, plain_meta = bt.bake(src, city_id='town', name='Town', start='20261116', days=14, log=lambda *_: None)
    os.remove(src)
    body = open(os.path.join(shelf, entry['file']), 'rb').read()
    cat = json.load(open(os.path.join(shelf, 'catalogue.json'), encoding='utf-8'))
    import hashlib
    check(cat['format'] == 1 and [c['id'] for c in cat['cities']] == ['town'] and cat['cities'][0] == entry, 'the catalogue lists the city once, as written')
    check(entry['sha256'] == hashlib.sha256(body).hexdigest() and entry['bytes'] == len(body) == gz and entry['file'] == f'town-{entry["sha256"][:12]}.bin' and entry['version'] == entry['sha256'][:12], 'its file is named by its SHA-256; size and hash match the bytes')
    check(entry['end'] == '20261129', f'its window ends on the last baked day, 29 Nov (16 Nov + 14 days − 1) — got {entry["end"]}')
    check(sorted(os.listdir(shelf)) == sorted(['catalogue.json', entry['file'], 'other-111111111111.bin']), f'the city\'s older file is gone, another city\'s stays — {sorted(os.listdir(shelf))}')
    os.remove(os.path.join(shelf, 'other-111111111111.bin'))
    try:
        bt.main(['x.zip', '--id', 'x', '--name', 'x', '-o', os.path.join(ROOT, 'bake', 'out')]); refused = False
    except SystemExit: refused = True
    check(refused, 'baking into bake/out (the APK\'s assets) is refused')
    m, a = bt.decode(body)
    c = m['counts']
    check(c['trips'] == n_trips, f'every trip runs in the window and is kept ({c["trips"]} of {n_trips})')
    check(c['stops'] == 13 and c['stations'] == 12, f'13 stops (Centre has two platforms) in 12 stations — got {c["stops"]} / {c["stations"]}')
    check(m['start'] == '20261116' and m['days'] == 14 and m['bitDays'] == 15 and m['dayZero'] == '20261115', 'window: Mon 16 Nov + 14 days, baked from the Sunday before')
    # the express overtakes the local: route A eastbound is split into two patterns
    names = m['strings']['routes']
    a_route = [i for i in range(c['routes']) if names[a['rtShort'][i]] == '1'][0]
    stops_of = lambda p: tuple(a['psStop'][a['ptStops'][p]:a['ptStops'][p + 1]])
    east = [p for p in range(c['patterns']) if a['ptRoute'][p] == a_route and len(stops_of(p)) == 5]
    by_seq = {}
    for p in east: by_seq.setdefault(stops_of(p), []).append(p)
    check(sorted(len(v) for v in by_seq.values()) == [1, 2], f'route 1 eastbound is split in two (the express overtakes), westbound is one — got {sorted(len(v) for v in by_seq.values())}')
    # in every pattern no trip overtakes another
    tdep = []
    for p in range(c['patterns']):
        v = 0
        for k in range(a['ptTrips'][p], a['ptTrips'][p + 1]):
            v = a['trDep'][k] if k == a['ptTrips'][p] else v + a['trDep'][k]; tdep.append(v)
    def times(k):
        f = a['trProf'][k]; s, e = a['prStart'][f], a['prStart'][f + 1]; t, arr, dep = 0, [], []
        for j in range(s, e, 2): t += a['prVal'][j]; arr.append(tdep[k] + t); t += a['prVal'][j + 1]; dep.append(tdep[k] + t)
        return arr, dep
    fifo = True
    for p in range(c['patterns']):
        for k in range(a['ptTrips'][p] + 1, a['ptTrips'][p + 1]):
            (a0, d0), (a1, d1) = times(k - 1), times(k)
            if any(x < y for x, y in zip(a1, a0)) or any(x < y for x, y in zip(d1, d0)): fifo = False
    check(fifo, 'inside every pattern each trip leaves and arrives everywhere no earlier than the one before')
    check(max(tdep) == 23 * 3600 + 59 * 60, 'the last local leaves at 23:59 and its times run past midnight')
    # holiday: WD has no bit on Thu 19 Nov (day index 4), WE has
    nb = (m['bitDays'] + 7) // 8
    def runs(v, d): return (a['svBits'][v * nb + (d >> 3)] >> (d & 7)) & 1
    wd = a['trSvc'][0]; we = [a['trSvc'][k] for k in range(c['trips']) if a['trSvc'][k] != wd][0]
    days_wd = [d for d in range(m['bitDays']) if runs(wd, d)]; days_we = [d for d in range(m['bitDays']) if runs(we, d)]
    check((4 in days_we) != (4 in days_wd) and 6 in days_we + days_wd, f'Thursday 19 Nov runs the weekend service, not the weekday one — weekday days {days_wd}, weekend days {days_we}')
    # footpaths: Centre's platforms linked at the station's 3 minutes; A5 → E1 forbidden
    sid = {}
    stations = [m['strings']['names'][a['stName'][s]] for s in range(c['stations'])]
    for i in range(c['stops']): sid.setdefault(stations[a['spStation'][i]], []).append(i)
    ca, cb = sid['Centre']
    fp = lambda i: {a['fpTo'][j]: a['fpSec'][j] for j in range(a['fpStart'][i], a['fpStart'][i + 1])}
    check(fp(ca).get(cb) == 180 and fp(cb).get(ca) == 180 and a['spChange'][ca] == 180, 'Centre: platform to platform 180 s, and 180 s to change at one platform (station-wide transfer row)')
    check(sid['Harbour'][0] not in fp(sid['East'][0]), 'East → Harbour is forbidden although 150 m apart')
    check(sid['East'][0] in fp(sid['Harbour'][0]), '… while Harbour → East is an ordinary walking link')
    check(len(m['strings']['platforms']) == 3 and m['strings']['platforms'][a['spPlat'][ca]] == '1', 'platform codes are kept')
    # live feeds: the ids the phone needs to find our trips, stops and routes in them
    check(m['realtime'] == rt and entry['realtime'] == rt, 'the live feeds are in the file and in the catalogue')
    check(len(a['trKey']) == c['trips'] and len(set(a['trKey'])) == c['trips'] and bt.fnv1a32('Ax1') in a['trKey'], 'each trip carries the hash of its trip_id')
    check(m['strings']['stopIds'][ca] == 'C:A' and m['strings']['stationIds'][a['spStation'][ca]] == 'C' and 'B' in m['strings']['routeIds'], 'stop, station and route ids are kept for the live feeds')
    dirs = [a['trDir'][k] for k in range(c['trips'])]
    check(len(dirs) == c['trips'] and set(dirs) == {0, 1} and sum(dirs) == len([t for t in network()[0] if t[2].startswith('Ar')]),
          'each trip carries its direction_id (the westbound trams are 1)')
    # the command line's live-feed lists → the catalogue's block
    B = 'https://rt.example.invalid/'
    one = bt.rt_block([B + 'tu.pb'], [B + 'al.pb'], source='Op|https://op.invalid|CC0')
    check(one == {'tripUpdates': B + 'tu.pb', 'alerts': B + 'al.pb', 'source': {'name': 'Op', 'url': 'https://op.invalid', 'licence': 'CC0'}}, 'one feed of each kind: written as before (a plain address), so older apps read it')
    many = bt.rt_block([B + 'tu-a.pb', B + 'tu-b.pb'], [], [B + 'both.pb'], ['et-client-name: jimbonesgit-eumaps'], name='X')
    check(many == {'tripUpdates': [B + 'tu-a.pb', B + 'tu-b.pb', B + 'both.pb'], 'alerts': B + 'both.pb', 'source': {'name': 'X'}, 'headers': {'ET-Client-Name': 'jimbonesgit-eumaps'}}, f'several trip-updates feeds as a list, a combined feed under both, an allowed header in its own spelling — {many}')
    entur = bt.rt_block(['https://api.entur.io/realtime/v1/gtfs-rt/trip-updates?datasource=RUT'], name='Oslo')
    check(entur.get('headers') == {'ET-Client-Name': 'jimbonesgit-eumaps'}, 'Entur\'s feeds get the ET-Client-Name it asks for, unasked')
    def refused(*args):
        try: bt.rt_block(*args); return False
        except ValueError: return True
    check(refused([B + 'tu.pb'], [], [], ['Authorization: apikey 123']) and refused([B + 'tu.pb'], [], [], ['x-api-key: 1']) and refused([B + 'tu.pb'], [], [], ['ET-Client-Name: two\nlines']),
          'a header off the closed list (a key) or with a broken value is refused')
    check(refused(['http://rt.example.invalid/tu.pb']) and refused([B + '{mode}']) and refused([B + 'tu.pb?key=']) and refused([B + f'{i}.pb' for i in range(17)]),
          'a feed not on https, a placeholder, a key left blank, more than 16 of a kind: refused')
    check('trKey' not in [x[0] for x in plain_meta['sections']] and 'trDir' not in [x[0] for x in plain_meta['sections']] and 'stopIds' not in plain_meta['strings'] and 'realtime' not in plain_meta, f'a city baked without live feeds carries none of it ({len(plain_raw)} bytes raw against {len(raw)})')
    rtdir = os.path.join(shelf, 'rt'); os.makedirs(rtdir, exist_ok=True)
    open(os.path.join(rtdir, 'trip-updates.pb'), 'wb').write(trip_updates())
    open(os.path.join(rtdir, 'alerts.pb'), 'wb').write(alerts())
    open(os.path.join(rtdir, 'combined.pb'), 'wb').write(combined())
    with open(os.path.join(OUT, 'town.json'), 'w', encoding='utf-8') as f:
        json.dump({'stops': {k: [v[1], v[2]] for k, v in STOPS.items()}, 'tz': 'Europe/Berlin', 'start': '2026-11-16'}, f, indent=1)
    print(f'\n{len(fails)} failed; timetable {gz} bytes gzip, {len(raw)} raw → {OUT}')
    sys.exit(1 if fails else 0)


if __name__ == '__main__':
    main()
