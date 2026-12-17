#!/usr/bin/env python3
"""Download a city's timetable (GTFS) and bake it, with its live feeds where they may be used.

FOR JIM TO RUN, BY HAND, ON HIS OWN MACHINE. Agents never run this (it downloads feeds).

    cd ~/Documents/GitHub/measure/eumaps
    python3 bake/fetch_and_bake.py --list              # every city: status, first-batch rank
    python3 bake/fetch_and_bake.py first               # the ten of the first batch, one after the other
    python3 bake/fetch_and_bake.py berlin boston       # just these
    python3 bake/fetch_and_bake.py berlin --dry-run    # say what would happen, download nothing

What it does, per city (the facts come from bake/feeds/catalogue_sources.json):
  1. downloads the city's GTFS zip into data/gtfs-src/<id>/ (gitignored) — once; a zip less
     than a day old is reused, --refresh fetches it again. One download at a time.
     Cities whose zip has no direct address say so: put the zip there by hand and run again.
  2. bakes it with bake/bake_transit.py into the shelf bake/timetables/transit/, with the
     credit line, the bbox / name / days from the catalogue, and — only when the city's status
     is "ready" — its live feeds (--rt-trip-updates, --rt-alerts, --rt-source). A feed that
     needs a key is never baked in: the address would be published in catalogue.json for
     everyone to read. Those cities are baked without live times.
  3. prints what it did. Publishing stays the block in docs/DEVELOPER_STEPS.md section 2.

Keys (only some STATIC downloads need one, e.g. Trafiklab, TfNSW) come from environment
variables, or from bake/feeds/keys.env (gitignored; lines NAME=value). The variable each city
needs is in its catalogue row (static.key.env).

Downloads send the User-Agent in EUMAPS_USER_AGENT (default
"eumaps-timetable-baker (+https://jimbonesgit.github.io/eumaps-layer/)"); some publishers (OVapi,
ZDiTM) ask for one that says who is asking. It names the app and its page, never a person.

A city's live feeds may be several per kind (rt.trip_updates / rt.alerts: one address or a list);
an address under both is one feed carrying both (--rt-feed); rt.headers (e.g. Entur's
ET-Client-Name) go to the baker as --rt-header and on into the catalogue the phones read.
"""
import argparse, datetime, hashlib, json, os, shutil, subprocess, sys, time, urllib.request, zipfile
from urllib.parse import urlencode, urlparse, urlunparse, parse_qsl

HERE = os.path.dirname(os.path.abspath(__file__))           # eumaps/bake
EUMAPS = os.path.dirname(HERE)
CATALOGUE = os.path.join(HERE, 'feeds', 'catalogue_sources.json')
KEYS_FILE = os.path.join(HERE, 'feeds', 'keys.env')
SRC = os.path.join(EUMAPS, 'data', 'gtfs-src')
SHELF = os.path.join(HERE, 'timetables')
BAKER = os.path.join(HERE, 'bake_transit.py')
FRESH_S = 24 * 3600


def load_keys():
    keys = {}
    if os.path.exists(KEYS_FILE):
        for line in open(KEYS_FILE, encoding='utf-8'):
            line = line.strip()
            if line and not line.startswith('#') and '=' in line:
                k, v = line.split('=', 1)
                keys[k.strip()] = v.strip().strip('"').strip("'")
    keys.update({k: v for k, v in os.environ.items() if v})
    return keys


def is_plain_url(u):
    return bool(u) and u.startswith(('https://', 'http://')) and ' ' not in u


def as_list(v):
    """A catalogue address field: one address, a list of them, or nothing."""
    return [u for u in (v if isinstance(v, list) else [v]) if u]


def rt_usable(c):
    """(trip_updates, alerts, both, headers, why_not) — live feeds only for 'ready' rows with clean https addresses.

    trip_updates / alerts may each be one address or a list; an address under both is ONE feed carrying both
    (gtfs.de): it goes to the baker as --rt-feed, so the phone fetches it once and reads it for both."""
    rt = c.get('rt') or {}
    tu, al = as_list(rt.get('trip_updates')), as_list(rt.get('alerts'))
    if not (tu or al):
        return [], [], [], {}, 'no live feed'
    if c['status'] != 'ready':
        return [], [], [], {}, f'live feeds left out (status: {c["status"]})'
    ok = lambda u: u.startswith('https://') and ' ' not in u and '{' not in u and not u.rstrip().endswith('=')
    tu, al = [u for u in tu if ok(u)], [u for u in al if ok(u)]
    if not (tu or al):
        return [], [], [], {}, 'live feed address is not plain https'
    both = [u for u in tu if u in al]
    tu, al = [u for u in tu if u not in both], [u for u in al if u not in both]
    return tu, al, both, dict(rt.get('headers') or {}), ''


def store_path(c, shared):
    st = c['static']
    name = st.get('file') or 'gtfs.zip'
    if shared.get(st['url'], 1) > 1:   # one zip for several cities (gtfs.de, Renfe): kept once
        return os.path.join(SRC, '_shared', urlparse(st['url']).hostname or 'feed', name)
    return os.path.join(SRC, c['id'], name)


def with_key(url, key_spec, keys):
    headers = {}
    if not key_spec:
        return url, headers, ''
    val = keys.get(key_spec['env'])
    if not val:
        return None, None, f'needs the key {key_spec["env"]} (environment or bake/feeds/keys.env)'
    if key_spec['how'] == 'query':
        p = urlparse(url)
        q = parse_qsl(p.query) + [(key_spec['name'], val)]
        url = urlunparse(p._replace(query=urlencode(q)))
    else:
        headers[key_spec['name']] = key_spec.get('prefix', '') + val
    return url, headers, ''


def download(url, headers, dest, log):
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    part = dest + '.part'
    req = urllib.request.Request(url, headers={'User-Agent': os.environ.get('EUMAPS_USER_AGENT', 'eumaps-timetable-baker (+https://jimbonesgit.github.io/eumaps-layer/)'),
                                               'Accept-Encoding': 'identity', **headers})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=120) as r, open(part, 'wb') as f:
        n = 0
        while True:
            b = r.read(1 << 20)
            if not b:
                break
            f.write(b); n += len(b)
    try:
        with zipfile.ZipFile(part) as z:
            if 'stop_times.txt' not in z.namelist():
                raise ValueError('no stop_times.txt inside')
    except Exception as e:
        os.remove(part)
        raise RuntimeError(f'not a GTFS zip ({e})')
    os.replace(part, dest)
    log(f'  downloaded {n / 1e6:.1f} MB in {time.time() - t0:.0f} s → {os.path.relpath(dest, EUMAPS)}')


def baker_python():
    venv = os.path.join(HERE, '.venv', 'bin', 'python')
    return venv if os.path.exists(venv) else sys.executable


def one(c, a, keys, shared, log):
    st = c['static']
    dest = store_path(c, shared)
    rel = os.path.relpath(dest, EUMAPS)
    # 1. the timetable
    have = os.path.exists(dest)
    fresh = have and time.time() - os.path.getmtime(dest) < FRESH_S
    if have and (a.no_download or (fresh and not a.refresh)):
        log(f'  using {rel} (from {datetime.datetime.fromtimestamp(os.path.getmtime(dest)):%Y-%m-%d %H:%M})')
    elif a.no_download:
        return 'skipped', f'no zip at {rel} (and --no-download)'
    elif not is_plain_url(st.get('url')):
        return 'skipped', f'no direct download address; get it by hand from: {st.get("url") or "(none known)"}  → save it as {rel}'
    else:
        url, headers, why = with_key(st['url'], st.get('key'), keys)
        if why:
            return 'skipped', why
        if a.dry_run:
            log(f'  would download {st["url"]} → {rel}')
        else:
            try:
                download(url, headers, dest, log)
            except Exception as e:
                return 'failed', f'download failed: {e}' + (f' (kept the older {rel})' if have else '')
    # 2. the bake
    b = c.get('bake') or {}
    cmd = [baker_python(), BAKER, dest, '--id', c['id'], '--name', b.get('name') or c['city'],
           '--days', str(a.days or b.get('days') or 60), '-o', SHELF]
    if b.get('bbox'):
        cmd += ['--bbox', b['bbox']]
    if c.get('credit'):
        cmd += ['--source', f'{c["credit"]}|{datetime.date.today().isoformat()}']
    tu, al, both, headers, why_no_rt = rt_usable(c) if not a.no_live else ([], [], [], {}, 'live feeds left out (--no-live)')
    for u in tu:
        cmd += ['--rt-trip-updates', u]
    for u in al:
        cmd += ['--rt-alerts', u]
    for u in both:
        cmd += ['--rt-feed', u]
    any_rt = tu or al or both
    for k, v in headers.items():
        if any_rt:
            cmd += ['--rt-header', f'{k}: {v}']
    if any_rt and c.get('rt_credit'):
        cmd += ['--rt-source', c['rt_credit']]
    count = lambda n, word: f'{n} {word}' + ('s' if n > 1 else '')
    live = ('live: ' + ', '.join(x for x in (tu and count(len(tu), 'trip-updates feed'), al and count(len(al), 'alerts feed'),
                                               both and count(len(both), 'feed with both')) if x)) if any_rt else why_no_rt
    if a.dry_run:
        log('  would run: ' + ' '.join(repr(x) if ' ' in x else x for x in cmd))
        return 'dry run', live
    if not os.path.exists(dest):
        return 'skipped', f'no zip at {rel}'
    r = subprocess.run(cmd, cwd=EUMAPS)
    if r.returncode != 0:
        return 'failed', f'bake_transit.py stopped (exit {r.returncode})'
    return 'baked', live


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('cities', nargs='*', help='city ids from the catalogue, or "first" for the first batch')
    ap.add_argument('--list', action='store_true', help='list every city with its status and stop')
    ap.add_argument('--dry-run', action='store_true', help='say what would be downloaded and run; download and bake nothing')
    ap.add_argument('--refresh', action='store_true', help='download the zip again even if it is less than a day old')
    ap.add_argument('--no-download', action='store_true', help='only use zips already in data/gtfs-src/')
    ap.add_argument('--no-live', action='store_true', help='bake without live feeds')
    ap.add_argument('--days', type=int, help='window length (default: the catalogue\'s, else 60)')
    a = ap.parse_args(argv)

    cat = json.load(open(CATALOGUE, encoding='utf-8'))
    cities = cat['cities']
    by_id = {c['id']: c for c in cities}
    shared = {}
    for c in cities:
        u = c['static'].get('url')
        if is_plain_url(u):
            shared[u] = shared.get(u, 0) + 1

    if a.list or not a.cities:
        print(f'{"rank":>4}  {"id":<22} {"status":<12} city')
        for c in sorted(cities, key=lambda c: (c['first_batch_rank'] or 99, c['tier'] != 'world', c['tier'] != 'germany')):
            print(f'{c["first_batch_rank"] or "":>4}  {c["id"]:<22} {c["status"]:<12} {c["city"]}')
        if not a.cities:
            print('\nGive city ids (or "first") to download and bake them; --dry-run to see what would happen.')
        return 0

    want = []
    for x in a.cities:
        if x == 'first':
            want += [c['id'] for c in sorted(cities, key=lambda c: c['first_batch_rank'] or 99) if c['first_batch_rank']]
        elif x in by_id:
            want.append(x)
        else:
            ap.error(f'unknown city "{x}" (see --list)')
    want = list(dict.fromkeys(want))

    keys = load_keys()
    results = []
    for cid in want:
        c = by_id[cid]
        print(f'\n{c["city"]} ({cid}) — status {c["status"]}')
        try:
            status, what = one(c, a, keys, shared, print)
        except KeyboardInterrupt:
            print('  stopped'); results.append((cid, 'stopped', '')); break
        print(f'  → {status}: {what}')
        results.append((cid, status, what))

    print('\nSummary')
    for cid, status, what in results:
        print(f'  {cid:<22} {status:<8} {what}')
    if any(s == 'baked' for _, s, _ in results):
        print(f'\nThe shelf is {os.path.relpath(SHELF, EUMAPS)}/transit/. Publish it with the block in docs/DEVELOPER_STEPS.md section 2.')
    return 0 if all(s in ('baked', 'dry run') for _, s, _ in results) else 1


if __name__ == '__main__':
    sys.exit(main())
