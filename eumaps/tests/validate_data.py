#!/usr/bin/env python3
"""Validate the knowledge files in web/data against their schemas.

The knowledge layer is data, not code, so this is the contract that keeps it
loadable: shapes, value ranges, and every cross-reference resolving. Run it
after editing anything under web/data:

    python3 tests/validate_data.py

Exit code 0 means every file passed. Pure standard library, no browser needed.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
# EUMAPS_DATA points the check at another copy (the merge tool checks fragments that way).
DATA = os.environ.get("EUMAPS_DATA") or os.path.join(HERE, "..", "web", "data")

ID_RE = re.compile(r"^[a-z0-9][a-z0-9_]*$")
# Only ISO 3166-1 alpha-2 and 3166-2 shapes are accepted; the UI compares them
# against what Overpass returns for the map centre.
GEO_RE = re.compile(r"^[A-Z]{2}(-[A-Z0-9]{1,3})?$")
SIGNAL_RE = re.compile(
    r"^(tag:[A-Za-z0-9_:.-]+(=[^=]*|~.+)|no_tag:[A-Za-z0-9_:.-]+|kind:[a-z_]+|"
    r"open_after:\d\d:\d\d|open_before:\d\d:\d\d|open_now|google:priceLevel<=[0-4]|"
    r"google:open_now|local_cuisine|osm_regional|name_vibe|cuisine:[a-z0-9_]+|dish_attr:[a-z_]+)$"
)
MATCH_KINDS = {"word", "prefix", "substring", "script"}

errors = []


def err(where, msg):
    errors.append(f"{where}: {msg}")


def load(rel):
    path = os.path.join(DATA, rel)
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def check_weight(where, v, lo=-1.0, hi=1.0):
    if not isinstance(v, (int, float)) or v < lo or v > hi:
        err(where, f"weight {v!r} outside [{lo}, {hi}]")


def main():
    index = load("index.json")
    for key in ("cuisines", "vibes", "name_lexicon", "dishes"):
        if key not in index:
            err("index.json", f"missing {key}")
    if errors:
        return finish()

    cuisines = load(index["cuisines"])["cuisines"]
    vibes = load(index["vibes"])["vibes"]
    lexicon = load(index["name_lexicon"])["tokens"]
    dish_files = [(f, load(f)["dishes"]) for f in index["dishes"]]

    cuisine_ids = set()
    for c in cuisines:
        w = f"cuisines/{c.get('id')}"
        for k in ("id", "label", "aliases", "osm_values", "parents", "neighbours", "local_to"):
            if k not in c:
                err(w, f"missing field {k}")
        cid = c.get("id", "")
        if not ID_RE.match(cid):
            err(w, "id must be snake_case ascii")
        if cid in cuisine_ids:
            err(w, "duplicate id")
        cuisine_ids.add(cid)
        for code in c.get("local_to", []):
            if not GEO_RE.match(code):
                err(w, f"local_to code {code!r} is not ISO 3166-1/-2 shaped")
        for v in c.get("osm_values", []):
            if v != v.lower():
                err(w, f"osm_value {v!r} must be lowercase (OSM values are)")
    for c in cuisines:
        w = f"cuisines/{c['id']}"
        for p in c["parents"]:
            if p not in cuisine_ids:
                err(w, f"parent {p!r} unknown")
            if p == c["id"]:
                err(w, "cuisine is its own parent")
        for n, wt in c["neighbours"].items():
            if n not in cuisine_ids:
                err(w, f"neighbour {n!r} unknown")
            check_weight(w + f"/neighbours/{n}", wt, 0.0, 1.0)
    # Parent graph must be acyclic.
    parents = {c["id"]: c["parents"] for c in cuisines}

    def has_cycle(start):
        seen, stack = set(), [start]
        while stack:
            n = stack.pop()
            for p in parents.get(n, []):
                if p == start:
                    return True
                if p not in seen:
                    seen.add(p)
                    stack.append(p)
        return False

    for cid in cuisine_ids:
        if has_cycle(cid):
            err(f"cuisines/{cid}", "parent cycle")

    vibe_ids = set()
    for v in vibes:
        w = f"vibes/{v.get('id')}"
        for k in ("id", "label", "aliases", "rules"):
            if k not in v:
                err(w, f"missing field {k}")
        vid = v.get("id", "")
        if not ID_RE.match(vid):
            err(w, "id must be snake_case ascii")
        if vid in vibe_ids:
            err(w, "duplicate id")
        vibe_ids.add(vid)
        for i, r in enumerate(v.get("rules", [])):
            rw = f"{w}/rules[{i}]"
            for k in ("signal", "weight", "confidence", "note"):
                if k not in r:
                    err(rw, f"missing {k}")
            sig = r.get("signal", "")
            if not SIGNAL_RE.match(sig):
                err(rw, f"signal {sig!r} not in the grammar")
            if sig.startswith("cuisine:") and sig[8:] not in cuisine_ids:
                err(rw, f"cuisine {sig[8:]!r} unknown")
            check_weight(rw, r.get("weight", 99), -1.0, 1.0)
            check_weight(rw + "/confidence", r.get("confidence", 99), 0.0, 1.0)

    seen_tokens = set()
    for t in lexicon:
        w = f"lexicon/{t.get('token')!r}"
        for k in ("token", "lang", "match", "implies"):
            if k not in t:
                err(w, f"missing field {k}")
        if t.get("match") not in MATCH_KINDS:
            err(w, f"match {t.get('match')!r} must be one of {sorted(MATCH_KINDS)}")
        key = (t.get("token", "").lower(), t.get("match"))
        if key in seen_tokens:
            err(w, "duplicate token/match pair")
        seen_tokens.add(key)
        if not t.get("implies"):
            err(w, "implies is empty")
        for k, wt in t.get("implies", {}).items():
            kind, _, ident = k.partition(":")
            if kind == "cuisine" and ident not in cuisine_ids:
                err(w, f"implies unknown cuisine {ident!r}")
            elif kind == "vibe" and ident not in vibe_ids:
                err(w, f"implies unknown vibe {ident!r}")
            elif kind not in ("cuisine", "vibe", "kind"):
                err(w, f"implies key {k!r} must start with cuisine:, vibe: or kind:")
            check_weight(w + "/" + k, wt, 0.0, 1.0)

    dish_ids = set()
    total_dishes = 0
    for fname, dishes in dish_files:
        for d in dishes:
            total_dishes += 1
            w = f"{fname}/{d.get('id')}"
            for k in ("id", "names", "cuisines", "attrs"):
                if k not in d:
                    err(w, f"missing field {k}")
            did = d.get("id", "")
            if not ID_RE.match(did):
                err(w, "id must be snake_case ascii")
            if did in dish_ids:
                err(w, "duplicate dish id")
            dish_ids.add(did)
            if not d.get("names"):
                err(w, "no names")
            for n in d.get("names", []):
                if not isinstance(n, dict) or not n.get("text") or not n.get("lang"):
                    err(w, f"name entry {n!r} needs text and lang")
            if not d.get("cuisines"):
                err(w, "no cuisines")
            for cid, wt in d.get("cuisines", {}).items():
                if cid not in cuisine_ids:
                    err(w, f"cuisine {cid!r} unknown")
                check_weight(w + "/" + cid, wt, 0.0, 1.0)
            for a in d.get("attrs", []):
                if not ID_RE.match(a):
                    err(w, f"attr {a!r} must be snake_case")

    print(f"{len(cuisines)} cuisines, {len(vibes)} vibes, {len(lexicon)} name tokens, "
          f"{total_dishes} dishes in {len(dish_files)} files")
    check_general(index)
    return finish()


STRENGTHS = {"definition", "usually", "sometimes"}
TAG_RULE_RE = re.compile(r"^[A-Za-z0-9_:.-]+=([A-Za-z0-9_:.-]+|\*)(&[A-Za-z0-9_:.-]+=([A-Za-z0-9_:.-]+|\*))*$")
TAG_SIGNAL_RE = re.compile(r"^tag:[A-Za-z0-9_:.-]+(=[^=&]*|~[^&]+)(&[A-Za-z0-9_:.-]+(=[^=&]*|~[^&]+))*$")


def food_kinds():
    """The food kinds of web/src/kinds.js (amenity= and shop= values): things may be offered there too."""
    src = open(os.path.join(HERE, "..", "web", "src", "kinds.js"), encoding="utf-8").read()
    out = set()
    for name in ("FOOD_AMENITIES", "FOOD_SHOPS"):
        m = re.search(name + r" = \[([^\]]*)\]", src)
        out.update(re.findall(r"'([a-z_]+)'", m.group(1)) if m else [])
    return out


def check_general(index):
    """The knowledge beyond food: kinds.json, things.json, inferences.json, words/*.json (docs/KNOWLEDGE.md)."""
    if not index.get("kinds"):
        return
    kinds = load(index["kinds"])
    things = load(index["things"]) if index.get("things") else {"things": []}
    inf = load(index["inferences"]) if index.get("inferences") else {"facilities": [], "hours": []}
    food = food_kinds()
    groups = {}
    for g in kinds.get("groups", []):
        if not ID_RE.match(g.get("id", "")) or not g.get("label") or g.get("rank") not in ("near", "prominence"):
            err(f"kinds.json/group {g.get('id')}", "needs id, label and rank near|prominence")
        groups[g.get("id")] = g
    kind_ids = set()
    for k in kinds.get("kinds", []):
        w = f"kinds.json/{k.get('id')}"
        kid = k.get("id", "")
        if not ID_RE.match(kid):
            err(w, "id must be snake_case ascii")
        if kid in kind_ids:
            err(w, "duplicate kind id")
        if kid in food:
            err(w, "is a food kind (web/src/kinds.js): food kinds stay there")
        kind_ids.add(kid)
        if not k.get("label"):
            err(w, "no label")
        if k.get("group") not in groups:
            err(w, f"unknown group {k.get('group')!r}")
        if not k.get("tags"):
            err(w, "no tags")
        for t in k.get("tags", []):
            if not TAG_RULE_RE.match(t):
                err(w, f"tag rule {t!r} must be key=value, key=* or a=b&c=d")
        if k.get("rank", "near") not in ("near", "prominence"):
            err(w, "rank must be near or prominence")
        if k.get("bake", "all") not in ("all", "named", "notable", "none"):
            err(w, "bake must be all, named, notable or none")
        if "prom" in k:
            check_weight(w + "/prom", k["prom"], 0.0, 1.0)
    for q in kinds.get("quick_food", []):
        if q not in food:
            err("kinds.json/quick_food", f"{q!r} is not a food kind")
    for sgn in kinds.get("prominence", []):
        if not TAG_SIGNAL_RE.match(sgn.get("signal", "")) or not sgn.get("says"):
            err("kinds.json/prominence", f"{sgn!r} needs a tag: signal and the words it says")
        check_weight("kinds.json/prominence/" + sgn.get("signal", "?"), sgn.get("add"), 0.0, 1.0)
    known = kind_ids | food
    offer_ids = set()
    def check_offer(fname, o, facility):
        w = f"{fname}/{o.get('id')}"
        if not ID_RE.match(o.get("id", "")):
            err(w, "id must be snake_case ascii")
        if o.get("id") in offer_ids:
            err(w, "duplicate id (things and facilities share one space)")
        offer_ids.add(o.get("id"))
        for f in ("label", "phrase", "at"):
            if not o.get(f):
                err(w, f"missing {f}")
        for kind, strength in o.get("at", {}).items():
            if kind not in known:
                err(w, f"at: unknown kind {kind!r}")
            if strength not in STRENGTHS:
                err(w, f"at {kind}: strength must be definition, usually or sometimes")
        for field in ("tagged", "denied"):
            for t in o.get(field, []):
                if not TAG_SIGNAL_RE.match(t):
                    err(w, f"{field}: {t!r} is not a tag: signal")
        for cc, local in o.get("where", {}).items():
            if not re.match(r"^[A-Z]{2}$", cc):
                err(w, f"where: {cc!r} is not an ISO 3166-1 code")
            for kind, strength in local.items():
                if kind not in known or (strength is not None and strength not in STRENGTHS):
                    err(w, f"where {cc}: {kind!r} → {strength!r}")
        for kind in o.get("load", []):
            if kind not in kind_ids:
                err(w, f"load: unknown kind {kind!r}")
        if facility and o.get("kind") and o["kind"] not in kind_ids:
            err(w, f"kind {o['kind']!r} is not a kind of kinds.json")
    for f in inf.get("facilities", []):
        check_offer("inferences.json", f, True)
    for t in things.get("things", []):
        check_offer("things.json", t, False)
    for h in inf.get("hours", []):
        if h.get("kind") not in known or not h.get("note"):
            err("inferences.json/hours", f"{h.get('kind')!r} needs a known kind and a note")
    n_words = 0
    langs = []
    for rel in index.get("words", []):
        f = load(rel)
        if not re.match(r"^[a-z]{2,3}$", f.get("lang", "")):
            err(rel, "lang must be a language code")
        langs.append(f.get("lang"))
        for short, long in f.get("abbreviations", {}).items():
            if not short or not long or " " in short:
                err(rel, f"abbreviations: {short!r} → {long!r} must be one short word and what it stands for")
        for section, ids in (("kinds", known), ("things", offer_ids)):
            for ident, words in f.get(section, {}).items():
                if ident not in ids:
                    err(rel, f"{section}: unknown id {ident!r}")
                seen = set()
                for entry in words:
                    word = entry if isinstance(entry, str) else entry.get("w") if isinstance(entry, dict) else None
                    if not word or word != word.strip():
                        err(rel, f"{section}/{ident}: bad word {entry!r}")
                        continue
                    if isinstance(entry, dict):
                        check_weight(f"{rel}/{ident}/{word}", entry.get("weight"), 0.0, 1.0)
                    if word.lower() in seen:
                        err(rel, f"{section}/{ident}: {word!r} listed twice")
                    seen.add(word.lower())
                    n_words += 1
    worded = set()
    for rel in index.get("words", []):
        worded.update(load(rel).get("things", {}).keys())
    for t in things.get("things", []):
        if t.get("id") not in worded:
            err("things.json/" + t.get("id", "?"), "no words in any language file: nobody could search for it")
    print(f"{len(kind_ids)} kinds beyond food in {len(groups)} groups, {len(things.get('things', []))} things, "
          f"{len(inf.get('facilities', []))} facilities, {len(inf.get('hours', []))} hours notes, "
          f"{n_words} words in {len(langs)} languages ({', '.join(langs)})")


def finish():
    if errors:
        for e in errors:
            print("ERROR", e)
        print(f"{len(errors)} problem(s)")
        return 1
    print("knowledge files OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
