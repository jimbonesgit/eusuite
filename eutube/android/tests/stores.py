#!/usr/bin/env python3
"""What eutube keeps on a device, read from a copy of its folder (update_walk.sh takes the copies with run-as).

    stores.py seed <copy> <out>          the made-up values a screen would need the network to write, laid over <copy>'s
                                         own files into <out> (the walk then writes exactly these into the app)
    stores.py bytes <before> <after>     every file, byte for byte: exit 1 if one of them is gone or changed
    stores.py meaning <before> <after>   what was kept is still there and says the same: exit 1 if not
All names and values are made up. docs/EUTUBE.md, "What an update must keep".
"""
import hashlib, os, re, sys
import xml.etree.ElementTree as ET

OB = "%OB%"
VISITOR = "VISITOR_INFO1_LIVE=madeUpVisitor01; VISITOR_PRIVACY_METADATA=madeUpPrivacy%3D%3D; YSC=madeUpSession"
DEVICE = "0f0f0f0f-made-4up0-9999-000000000001"
WATCHED = "madeUpVid01&sf;61000&sf;600000&sf;1.0"
SEARCHED = "made up search one%AR%made up search two"
SOURCE = "s1\tMade-up feed\thttps://feed.invalid/videos.xml\tFEED\tHERE"
KEPT = ("shared_prefs/", "files/app_prefs/", "files/global_prefs/", "files/yt_service_prefs/")


def files(root):
    out = {}
    for d, _, fs in os.walk(root):
        for f in fs:
            p = os.path.join(d, f); out[os.path.relpath(p, root)] = p
    return out


def read(path):
    try: return open(path, encoding="utf-8").read()
    except (OSError, UnicodeDecodeError): return None


def prefs(path):
    """A shared preferences file as name → (kind, value)."""
    out = {}
    try: root = ET.parse(path).getroot()
    except (OSError, ET.ParseError): return None
    for e in root:
        if e.tag == "set": out[e.get("name")] = ("set", tuple(sorted((c.text or "") for c in e)))
        else: out[e.get("name")] = (e.tag, e.text if e.tag == "string" else e.get("value"))
    return out


def seed(copy, out):
    def put(rel, text):
        p = os.path.join(out, rel); os.makedirs(os.path.dirname(p), exist_ok=True)
        open(p, "w", encoding="utf-8", newline="").write(text); print("  written by hand:", rel)
    # who YouTube takes the device for: the service's one file, as MediaServiceData writes it (27 fields)
    had = read(os.path.join(copy, "files/global_prefs/media_service_data"))
    f = had.split(OB) if had and had.strip() else []
    f += ["null"] * (27 - len(f))
    if f[2] == "null": f[2] = DEVICE
    if f[3] == "null": f[3] = "32.87"
    if f[4] == "null": f[4] = "-1"
    f[21] = VISITOR
    put("files/global_prefs/media_service_data", OB.join(f))
    # where a video was left (VideoStateService: states joined by &si;)
    had = read(os.path.join(copy, "files/app_prefs/state_updater_data")) or ""
    put("files/app_prefs/state_updater_data", (had + "&si;" if had.strip() else "") + WATCHED)
    # what was searched for, not signed in (SearchTagStorage, profile "anonymous")
    put("files/yt_service_prefs/anonymous_search_tag_data", SEARCHED)
    # a source of the person's own, in the phone interface's store (Sources: rows of tab-separated fields)
    p = os.path.join(copy, "shared_prefs/eutube_phone.xml")
    root = ET.parse(p).getroot() if os.path.isfile(p) else ET.Element("map")
    for e in [e for e in root if e.get("name") in ("sources", "sources.last")]: root.remove(e)
    for name, value in (("sources", SOURCE), ("sources.last", "1")):
        e = ET.SubElement(root, "string"); e.set("name", name); e.text = value
    put("shared_prefs/eutube_phone.xml", "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n" + ET.tostring(root, encoding="unicode") + "\n")


def compare_bytes(a, b):
    A, B = files(a), files(b); bad = 0
    for rel in sorted(set(A) | set(B)):
        if rel not in B: print("  GONE     ", rel); bad += 1
        elif rel not in A: print("  new      ", rel)
        elif hashlib.sha256(open(A[rel], "rb").read()).digest() != hashlib.sha256(open(B[rel], "rb").read()).digest():
            print("  CHANGED  ", rel); bad += 1
    same = sum(1 for r in A if r in B) - bad
    print(f"  {len(A)} files before, {len(B)} after: {same} the same byte for byte, {bad} gone or changed")
    return 1 if bad else 0


def compare_meaning(a, b):
    A, B = files(a), files(b); bad = 0
    def fault(msg):
        nonlocal bad; bad += 1; print("  NOT KEPT:", msg)
    for rel in sorted(A):
        if not rel.startswith(KEPT): continue
        if rel not in B: fault(f"{rel} is gone"); continue
        ta, tb = read(A[rel]), read(B[rel])
        if ta == tb: print("  same     ", rel); continue
        if rel.startswith("shared_prefs/"):
            pa, pb = prefs(A[rel]), prefs(B[rel])
            if pa is None or pb is None: fault(f"{rel} cannot be read as preferences"); continue
            lost = [k for k in pa if k not in pb]; other = [k for k in pa if k in pb and pa[k] != pb[k]]; new = [k for k in pb if k not in pa]
            for k in lost: fault(f"{rel}: '{k}' is gone (it was {pa[k][1]!r:.80})")
            for k in other: fault(f"{rel}: '{k}' was {pa[k][1]!r:.60}, is {pb[k][1]!r:.60}")
            if not lost and not other: print(f"  same in every value kept ({len(pa)}), {len(new)} new: {', '.join(map(str, new))[:120]}  ", rel)
        elif rel == "files/global_prefs/media_service_data":
            fa, fb = (ta or "").split(OB), (tb or "").split(OB)
            names = {1: "the screen id", 2: "this device's id", 21: "the visitor cookies"}
            before = bad
            for i, what in names.items():
                va = fa[i] if len(fa) > i else "null"; vb = fb[i] if len(fb) > i else "null"
                if va != "null" and va != vb: fault(f"{rel}: {what} was {va[:60]!r}, is {vb[:60]!r}")
            moved = [i for i in range(max(len(fa), len(fb))) if (fa[i] if len(fa) > i else None) != (fb[i] if len(fb) > i else None)]
            if bad == before: print(f"  kept: the visitor cookies, the ids (fields that moved: {moved})  ", rel)
        elif rel.endswith("state_updater_data"):
            ids = lambda t: [s.split("&sf;")[0] for s in (t or "").split("%OB%")[0].split("&si;") if s.strip()]
            lost = [i for i in ids(ta) if i not in ids(tb)]
            if lost: fault(f"{rel}: the places of {lost} are gone")
            else: print(f"  every place kept ({len(ids(ta))}), now {len(ids(tb))}  ", rel)
        else:
            fault(f"{rel} says something else now: {ta[:100]!r} → {tb[:100]!r}" if ta is not None and tb is not None else f"{rel} changed")
    for rel in sorted(set(B) - set(A)):
        if rel.startswith(KEPT): print("  new      ", rel)
    print(f"  {'KEPT' if not bad else 'NOT ALL KEPT'}: {bad} faults")
    return 1 if bad else 0


if __name__ == "__main__":
    if len(sys.argv) != 4 or sys.argv[1] not in ("seed", "bytes", "meaning"): sys.exit(__doc__)
    if sys.argv[1] == "seed": seed(sys.argv[2], sys.argv[3]); sys.exit(0)
    sys.exit((compare_bytes if sys.argv[1] == "bytes" else compare_meaning)(sys.argv[2], sys.argv[3]))
