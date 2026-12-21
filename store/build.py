#!/usr/bin/env python3
"""Checks the store's pages (store/README.md) and gathers them for a release.

    store/build.py                    checks every page and picture
    store/build.py <release folder>   checks, then writes eu-store.json and its pictures into that folder
"""
import hashlib, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
# the order shown, and the headings it is shown under: never alphabetical
SECTIONS = (
    ("Start here", "eumeter euhome eusync eusafe"),
    ("People and the web", "eumessages eumail eubrowser eukeyboard"),
    ("Files, reading and work", "eufiles euview euoffice eubooks eureferences"),
    ("Days, weather and places", "eucalendar eutime euweather eumaps"),
    ("Music and video", "eumusic eustudio eutube"),
    ("This app", "euinstaller"),
)
APPS = [a for _, apps in SECTIONS for a in apps.split()]
WHERE = ("phone", "computer", "tv")
DATE = re.compile(r"20\d\d-\d\d-\d\d")


def webp_size(b):
    if b[:4] != b"RIFF" or b[8:12] != b"WEBP": return None
    kind = b[12:16]
    if kind == b"VP8X": return 1 + int.from_bytes(b[24:27], "little"), 1 + int.from_bytes(b[27:30], "little")
    if kind == b"VP8 ": return int.from_bytes(b[26:28], "little") & 0x3FFF, int.from_bytes(b[28:30], "little") & 0x3FFF
    if kind == b"VP8L":
        v = int.from_bytes(b[21:25], "little"); return (v & 0x3FFF) + 1, ((v >> 14) & 0x3FFF) + 1
    return None


def read():
    bad, pages, used = [], [], {}
    for app in APPS:
        path = os.path.join(HERE, "apps", app + ".json")
        try: p = json.load(open(path, encoding="utf-8"))
        except (OSError, ValueError) as e: bad.append(f"{app}: {e}"); continue
        def no(what): bad.append(f"{app}: {what}")
        def words(x, what, most=700):
            if not isinstance(x, str) or not x.strip(): no(f"{what} is empty"); return
            if len(x) > most: no(f"{what} is {len(x)} characters (at most {most})")
            if "—" in x: no(f"{what}: an em dash")
            # (the author's public name; built from pieces so this file does not hold the other one)
            if re.search(r"\b" + "Ja" + r"mes\b", x): no(f"{what}: the public name is Jim")
        known = {"app", "line", "about", "platforms", "groups", "custom", "together", "needs", "notyet", "source", "builton", "shots", "new"}
        if set(p) - known: no(f"unknown fields {sorted(set(p) - known)}")
        if known - set(p): no(f"missing fields {sorted(known - set(p))}"); continue
        if p["app"] != app: no("the app's name is not the file's")
        words(p["line"], "line", 100)
        for i, t in enumerate(p["about"]): words(t, f"about {i + 1}")
        if not p["platforms"] or set(p["platforms"]) - set(WHERE): no("platforms")
        if not p["groups"]: no("no groups")
        for g in p["groups"]:
            words(g.get("title"), "a group's title", 60)
            for it in g.get("items") or [no(f"group {g.get('title')} has no items") or {"title": "x", "text": "x"}]:
                words(it.get("title"), "an item's title", 70); words(it.get("text"), f"{it.get('title')}: text", 420)
        if not p["custom"]: no("no custom")
        for it in p["custom"]: words(it.get("title"), "a custom title", 70); words(it.get("text"), f"{it.get('title')}: text", 420)
        for it in p["together"]:
            if it.get("app") not in APPS: no(f"together: {it.get('app')}")
            words(it.get("text"), "together", 420)
        for k in ("internet", "account", "system"): words(p["needs"].get(k), "needs " + k, 420)
        for it in p["needs"].get("permissions", []): words(it.get("name"), "permission", 70); words(it.get("why"), "permission why", 300)
        for t in p["notyet"]: words(t, "notyet", 420)
        if not os.path.isdir(os.path.join(HERE, "..", p["source"])): no(f"no folder {p['source']}")
        dates = [n.get("date", "") for n in p["new"]]
        if not dates or any(not DATE.fullmatch(d) for d in dates) or dates != sorted(dates, reverse=True): no("new: dates, newest first")
        for n in p["new"]:
            for t in n.get("items") or [""]: words(t, "new", 300)
        if not p["shots"]: no("no pictures")
        for s in p["shots"]:
            f = s.get("file", "")
            if f.endswith("-icon.webp"): no(f"{f}: that name is the icon's"); continue
            if not re.fullmatch(re.escape(app) + r"-[a-z0-9-]+\.webp", f): no(f"picture {f}: its name"); continue
            if s.get("where") not in WHERE: no(f"{f}: where")
            words(s.get("caption"), f"{f}: caption", 200)
            try: b = open(os.path.join(HERE, "shots", f), "rb").read()
            except OSError: no(f"{f}: not there"); continue
            size = webp_size(b)
            if not size: no(f"{f}: not a webp"); continue
            if len(b) > 400_000: no(f"{f}: {len(b) // 1000} KB (at most 400)")
            s.update(width=size[0], height=size[1], size=len(b), sha256=hashlib.sha256(b).hexdigest()); used[f] = b
        # its icon, as its launcher shows it (store/icons.py makes these from each app's own; never drawn here)
        try: b = open(os.path.join(HERE, "icons", app + ".webp"), "rb").read()
        except OSError: no("no icon"); continue
        size = webp_size(b)
        if not size or size[0] != size[1] or len(b) > 60_000: no("its icon"); continue
        f = f"{app}-icon.webp"
        p["icon"] = {"file": f, "where": "", "caption": "", "width": size[0], "height": size[1], "size": len(b), "sha256": hashlib.sha256(b).hexdigest()}
        used[f] = b
        pages.append(p)
    for f in sorted(set(os.listdir(os.path.join(HERE, "shots"))) - set(used)): bad.append(f"shots/{f}: no page shows it")
    return bad, pages, used


def main():
    bad, pages, used = read()
    if bad: sys.exit("The store's pages are not right:\n  " + "\n  ".join(bad))
    total = sum(map(len, used.values()))
    if len(sys.argv) > 1:
        out = sys.argv[1]
        for f, b in used.items():
            with open(os.path.join(out, f), "wb") as fh: fh.write(b)
        with open(os.path.join(out, "eu-store.json"), "w", encoding="utf-8") as fh:
            json.dump({"format": 1, "sections": [{"title": t, "apps": a.split()} for t, a in SECTIONS], "apps": pages}, fh, ensure_ascii=False, separators=(",", ":"))
    print(f"store good: {len(pages)} pages, {len(used)} pictures, {total / 1e6:.1f} MB")


if __name__ == "__main__": main()
