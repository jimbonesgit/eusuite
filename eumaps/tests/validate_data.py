#!/usr/bin/env python3
"""Validate the knowledge files in web/data against their schemas.

The knowledge layer is data, not code, so this is the contract that keeps it
loadable: shapes, value ranges, and every cross-reference resolving. Run it
after editing anything under web/data:

    python3 tests/validate_data.py
    python3 tests/validate_data.py --words web/data/words/fr.json   # one language file on its own

Exit code 0 means every file passed. Pure standard library, no browser needed.
"""
import json
import os
import re
import sys
import unicodedata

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
        seen_cc = set()
        for codes, local in o.get("where", {}).items():
            for cc in codes.split(","):
                if not re.match(r"^[A-Z]{2}$", cc):
                    err(w, f"where: {cc!r} is not an ISO 3166-1 code (several are joined by commas, no spaces)")
                if cc in seen_cc:
                    err(w, f"where: {cc} stands in two entries")
                seen_cc.add(cc)
            if "_why" in local and not (isinstance(local["_why"], str) and local["_why"].strip()):
                err(w, f"where {codes}: _why must say the reason in words")
            if set(local) == {"_why"} and not o.get("at"):
                err(w, f"where {codes}: only a reason, and nothing it applies to")
            for kind, strength in local.items():
                if kind == "_why":
                    continue
                if kind not in known or (strength is not None and strength not in STRENGTHS):
                    err(w, f"where {codes}: {kind!r} → {strength!r}")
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
    check_languages(index, kinds, known, kind_ids, offer_ids, groups, things, inf)


# ── words in every language (web/data/words/<lang>.json, docs/KNOWLEDGE.md) ──
LANG_RE = re.compile(r"^[a-z]{2,3}(-[A-Z][a-z]{3})?$")
# What a file's `script` promises about its letters: the Unicode name of every letter starts with one of these.
SCRIPTS = {
    "Latn": ("LATIN",), "Cyrl": ("CYRILLIC",), "Grek": ("GREEK",), "Arab": ("ARABIC",), "Hebr": ("HEBREW",),
    "Deva": ("DEVANAGARI",), "Thai": ("THAI",), "Hang": ("HANGUL",), "Jpan": ("CJK", "HIRAGANA", "KATAKANA", "IDEOGRAPHIC"),
    "Hans": ("CJK",), "Hant": ("CJK",),
}
# Characters that only the one or the other Chinese writing has: a simplified file holding 藥 was mixed up.
HANT_ONLY = "藥館車銀醫廁書園場機郵劇鐵電麵飯門樓國廣樂兒寵貨髮診圖學橋買賣紀銷術傘陽鏡鑰錢幣櫃廳餅雜誌筆紙禮寶龍點燈攝會議辦員碼號線運動網裝區領釣漁鮮雞魚麥"
HANS_ONLY = "药馆车银医厕书园场机邮剧铁电饭门楼国广乐儿宠货诊图学桥买卖纪销术伞阳镜钥钱币柜厅饼杂笔纸礼宝龙点灯摄会议办员码号线运动网装区领钓渔鲜鸡鱼麦"
UI_IDS = {"usually", "sometimes", "what_for", "likely", "on_signs", "read_as", "in_language"}
# The Layers sheet (web/src/layers.js LAYER_STRINGS; tests/layers.test.js checks en.json holds every one).
UI_IDS |= {"layers_title", "layers_base", "layers_shown", "layers_far", "layers_globe", "layers_globe_note", "layers_in_base", "layers_no_tiles", "base_dark", "base_liberty", "base_liberty_note", "base_positron", "base_bright", "base_satellite", "base_satellite_note", "ov_transit", "ov_transit_note", "ov_cycling", "ov_cycling_note", "ov_walking", "ov_walking_note", "ov_water", "ov_water_note", "ov_nature", "ov_nature_note", "ov_borders", "ov_borders_note", "ov_relief", "ov_relief_note"}
WORD_SECTIONS = ("kinds", "things", "labels", "signs", "thing_labels")


def fold(s):
    """The same folding as web/src/knowledge.js `normalize`: what two spellings must share to be one word."""
    table = {"ß": "ss", "ẞ": "ss", "ł": "l", "ø": "o", "đ": "d", "ð": "d", "þ": "th", "æ": "ae", "œ": "oe", "ı": "i",
             "ى": "ي", "ة": "ه", "ی": "ي", "ک": "ك"}
    out = []
    for ch in unicodedata.normalize("NFKD", s):
        o = ord(ch)
        if 0x300 <= o <= 0x36F or 0x64B <= o <= 0x65F or o in (0x670, 0x640) or (0x591 <= o <= 0x5C7 and o not in (0x5BE, 0x5C0, 0x5C3, 0x5C6)):
            continue
        if ch in "’'`´":
            continue
        ch = ch.lower()
        for c in table.get(ch, ch):
            out.append(c if unicodedata.category(c)[0] in "LNM" else " ")
    return " ".join(unicodedata.normalize("NFC", "".join(out)).split())


def no_dupes(pairs):
    seen = {}
    for k, v in pairs:
        if k in seen:
            raise ValueError(f"duplicate key {k!r}")
        seen[k] = v
    return seen


def word_of(entry):
    return entry if isinstance(entry, str) else entry.get("w") if isinstance(entry, dict) else None


def check_script(rel, f, where, text):
    """Every letter of `text` is in the script the file claims (Latin only when the file lists the word under `latin`)."""
    allowed = SCRIPTS.get(f.get("script"), ())
    latin_ok = {fold(w) for w in f.get("latin", [])}
    has_latin = False
    for ch in text:
        if unicodedata.category(ch)[0] != "L":
            continue
        name = unicodedata.name(ch, "")
        if name.startswith("FULLWIDTH"):
            err(rel, f"{where}: {text!r} holds a full-width letter — write plain letters")
        elif name.startswith("LATIN"):
            has_latin = True
        elif not name.startswith(allowed):
            err(rel, f"{where}: {text!r} holds {ch!r} ({name.split(' ')[0].lower()}), not {f.get('script')}")
    if has_latin and f.get("script") != "Latn" and fold(text) not in latin_ok:
        err(rel, f"{where}: {text!r} is written in Latin letters — list it under \"latin\" if that is how it is written here")
    if f.get("script") == "Hans" and any(c in HANT_ONLY for c in text):
        err(rel, f"{where}: {text!r} holds traditional characters in a simplified file")
    if f.get("script") == "Hant" and any(c in HANS_ONLY for c in text):
        err(rel, f"{where}: {text!r} holds simplified characters in a traditional file")


def check_words_file(rel, f, known, offer_ids, group_ids, strict=True):
    """One language file. → {section: {id: [words]}} of what is used for matching."""
    lang = f.get("lang", "")
    if not LANG_RE.match(lang):
        err(rel, "lang must be a language code (fr, zh-Hans)")
    if os.path.basename(rel) != lang + ".json":
        err(rel, f"the file of language {lang!r} is called {lang}.json")
    if f.get("script") not in SCRIPTS:
        err(rel, f"script must be one of {sorted(SCRIPTS)}")
    for field in ("name", "confidence"):
        if strict and not (isinstance(f.get(field), str) and f[field].strip()):
            err(rel, f"missing {field} (the language's own name; how sure the words are and what a native speaker should look at)")
    for short, long in f.get("abbreviations", {}).items():
        if not short or not long or " " in short:
            err(rel, f"abbreviations: {short!r} → {long!r} must be one short word and what it stands for")
    for short, long in f.get("suffix_abbreviations", {}).items():
        if not short or not long or " " in short or " " in long:
            err(rel, f"suffix_abbreviations: {short!r} → {long!r} must be one word ending and what it stands for")
    for a, b2 in f.get("spellings", {}).items():
        if len(a) != 1 or not isinstance(b2, str):
            err(rel, f"spellings: {a!r} → {b2!r} must be one letter and the other way it is typed")
    for pair in f.get("endings", []):
        if not (isinstance(pair, list) and len(pair) == 2 and all(isinstance(x, str) for x in pair) and pair[0]):
            err(rel, f"endings: {pair!r} must be [typed ending, dictionary ending]")
    for pre in f.get("prefixes", []):
        if not isinstance(pre, str) or not pre:
            err(rel, f"prefixes: {pre!r}")
    seen_filler = set()
    for w in f.get("filler", []):
        if not isinstance(w, str) or not w.strip() or w != w.strip():
            err(rel, f"filler: bad word {w!r}")
            continue
        check_script(rel, f, "filler", w)
        if strict and w in seen_filler:
            err(rel, f"filler: {w!r} listed twice")
        seen_filler.add(w)
    for k, v in f.get("ui", {}).items():
        if k not in UI_IDS:
            err(rel, f"ui: unknown string id {k!r} (known: {sorted(UI_IDS)})")
        if not isinstance(v, str) or not v.strip():
            err(rel, f"ui/{k}: empty")
        elif k in ("read_as", "in_language") and "{language}" not in v:
            err(rel, f"ui/{k}: must hold {{language}}")
        else:
            check_script(rel, f, f"ui/{k}", v.replace("{language}", ""))
    for k, v in f.get("groups", {}).items():
        if k not in group_ids or not isinstance(v, str) or not v.strip():
            err(rel, f"groups: {k!r} → {v!r}")

    def section(holder, name, where, used):
        out = {}
        data = holder.get(name, {})
        if not isinstance(data, dict):
            err(rel, f"{where}: must be an object")
            return out
        ids = offer_ids if name in ("things", "thing_labels") else known
        for ident, val in data.items():
            base, _, cc = ident.partition("@")
            if cc and (name != "signs" or not re.match(r"^[A-Z]{2}$", cc)):
                err(rel, f"{where}: {ident!r} — only a sign word may differ by country (id@CC)")
            if base not in ids:
                err(rel, f"{where}: unknown id {ident!r}")
                continue
            if name in ("labels", "signs", "thing_labels"):
                if not isinstance(val, str) or not val.strip() or val != val.strip():
                    err(rel, f"{where}/{ident}: must be one name, got {val!r}")
                    continue
                if len(val) > 40:
                    err(rel, f"{where}/{ident}: {val!r} is too long for a one-line label (40)")
                check_script(rel, f, f"{where}/{ident}", val)
                out[ident] = [val]
                continue
            if not isinstance(val, list):
                err(rel, f"{where}/{ident}: must be a list of words")
                continue
            seen = set()
            out[ident] = []
            for entry in val:
                word = word_of(entry)
                if not word or word != word.strip():
                    err(rel, f"{where}/{ident}: bad word {entry!r}")
                    continue
                if isinstance(entry, dict):
                    check_weight(f"{rel}/{ident}/{word}", entry.get("weight", 1), 0.0, 1.0)
                    for cc2 in entry.get("where", []):
                        if not re.match(r"^[A-Z]{2}$", cc2):
                            err(rel, f"{where}/{ident}/{word}: where {cc2!r} is not an ISO 3166-1 code")
                    if set(entry) - {"w", "weight", "where"}:
                        err(rel, f"{where}/{ident}/{word}: unknown fields {sorted(set(entry) - {'w', 'weight', 'where'})}")
                if len(fold(word).split()) > 8:
                    err(rel, f"{where}/{ident}: {word!r} is longer than eight words")
                if not fold(word):
                    err(rel, f"{where}/{ident}: {word!r} has no letters")
                if word.lower() in seen:
                    err(rel, f"{where}/{ident}: {word!r} listed twice")
                seen.add(word.lower())
                check_script(rel, f, f"{where}/{ident}", word)
                if used:
                    out[ident].append(word)
        return out

    used = {name: section(f, name, name, True) for name in WORD_SECTIONS}
    unsure = f.get("unsure", {})
    n_unsure = 0
    if not isinstance(unsure, dict):
        err(rel, "unsure: must be an object like the file itself (kinds, things, labels, signs, thing_labels, notes)")
    else:
        for name in unsure:
            if name not in WORD_SECTIONS + ("notes",):
                err(rel, f"unsure: unknown section {name!r}")
        for name in WORD_SECTIONS:
            got = section(unsure, name, f"unsure/{name}", True)
            n_unsure += sum(len(v) for v in got.values())
            # A doubtful word must not also be in use: it is one or the other.
            for ident, ws in got.items():
                live = {fold(w) for w in used[name].get(ident, [])}
                for w in ws:
                    if fold(w) in live:
                        err(rel, f"unsure/{name}/{ident}: {w!r} is also in use — it is sure or it is not")
    used["_unsure"] = n_unsure
    return used


def builtin_food_words():
    """The food kinds' own words (KIND_ALIASES in web/src/search.js): folded word → kind."""
    src = open(os.path.join(HERE, "..", "web", "src", "search.js"), encoding="utf-8").read()
    m = re.search(r"const KIND_ALIASES = \{(.*?)\n\};", src, re.S)
    out = {}
    for kind, body in re.findall(r"^\s*([a-z_]+): \[(.*?)\],?$", m.group(1) if m else "", re.M):
        for w in re.findall(r"'((?:[^'\\]|\\.)*)'", body):
            out[fold(w)] = kind
    return out


def check_languages(index, kinds, known, kind_ids, offer_ids, groups, things, inf):
    files = {}
    for rel in index.get("words", []):
        try:
            with open(os.path.join(DATA, rel), encoding="utf-8") as fh:
                f = json.load(fh, object_pairs_hook=no_dupes)
        except ValueError as e:
            err(rel, str(e))
            continue
        files[rel] = (f, check_words_file(rel, f, known, offer_ids, set(groups)))
    langs = [f.get("lang") for f, _ in files.values()]
    if len(set(langs)) != len(langs):
        err("index.json/words", "a language is listed twice")
    meta = index.get("languages", {})
    for lang in langs:
        if lang not in meta:
            err("index.json/languages", f"{lang!r} has a file but no entry (file, script, name, bytes)")
    for lang, m in meta.items():
        rel = m.get("file")
        if rel not in files:
            err("index.json/languages", f"{lang!r}: file {rel!r} is not listed under words")
            continue
        f = files[rel][0]
        if f.get("lang") != lang or f.get("script") != m.get("script") or f.get("name") != m.get("name"):
            err("index.json/languages", f"{lang!r}: lang, script and name must repeat the file's own (run tests/validate_data.py --index to rewrite them)")
        for a in m.get("also", []):
            if a in meta:
                err("index.json/languages", f"{lang!r}: also {a!r} is a language of its own")
    worded = set()
    for f, used in files.values():
        worded.update(used["things"].keys())
        worded.update(k for k in used["thing_labels"].keys())
    for t in things.get("things", []):
        if t.get("id") not in worded:
            err("things.json/" + t.get("id", "?"), "no words in any language file: nobody could search for it")

    # Where the map is → the languages on its signs (countries.json).
    if index.get("countries"):
        countries = load(index["countries"])
        for code, ls in countries.get("languages", {}).items():
            if not GEO_RE.match(code):
                err("countries.json", f"{code!r} is not an ISO 3166-1 / 3166-2 code")
            for l in ls:
                if l not in langs:
                    err("countries.json", f"{code}: language {l!r} has no words file")
        check_country_grid({c.split("-")[0] for c in countries.get("languages", {})})
        check_world_places()

    # One folded word, several languages: do they mean the same? A word that means DIFFERENT
    # things in two languages (no kind or thing in common) must be acknowledged in
    # words/collisions.json — the search then settles it by rule (the phone's languages, then
    # the languages of where the map is, then English) and shows the reading it took.
    # Words whose meanings overlap need no entry: the rule alone is enough.
    readings = {}
    fillers = {}
    facility_ids = {x.get("id") for x in inf.get("facilities", [])}
    for f, used in files.values():
        lang = f.get("lang")
        for name, typ in (("kinds", "kind"), ("labels", "kind"), ("signs", "kind"), ("things", "thing"), ("thing_labels", "thing")):
            for ident, ws in used[name].items():
                if name == "thing_labels" and ident in facility_ids:
                    continue  # the name of something found inside other places is typed as the kind of that name
                for w in ws:
                    readings.setdefault(fold(w), {}).setdefault(lang, set()).add(f"{typ}:{ident.partition('@')[0]}")
        for w in f.get("filler", []):
            fillers.setdefault(fold(w), set()).add(lang)
    allowed = {}
    if index.get("collisions"):
        col = load(index["collisions"])
        for c in col.get("collisions", []):
            if not c.get("word") or not c.get("note"):
                err("collisions.json", f"{c!r} needs the word and a note saying what it means where")
            allowed[fold(c.get("word", ""))] = c
    builtin = builtin_food_words()
    true_col, soft_col, filler_col, builtin_col = [], 0, 0, []
    for key, by_lang in sorted(readings.items()):
        sets = list(by_lang.items())
        differ = any(a[1] != b2[1] for a in sets for b2 in sets)
        disjoint = [(a[0], b2[0]) for i, a in enumerate(sets) for b2 in sets[i + 1:] if not (a[1] & b2[1])]
        if disjoint:
            true_col.append(key)
            if key not in allowed:
                err("collision", f"{key!r} means different things: " + "; ".join(f"{l}: {', '.join(sorted(r))}" for l, r in sets) + " — check both, then acknowledge it in words/collisions.json")
        elif differ:
            soft_col += 1
        if key in fillers and fillers[key] - set(by_lang):
            filler_col += 1
        if key in builtin:
            other = {l for l, r in sets if f"kind:{builtin[key]}" not in r}
            if other:
                builtin_col.append(key)
                if key not in allowed:
                    err("collision", f"{key!r} is the food kind {builtin[key]!r} in the search's own words, but " + "; ".join(f"{l}: {', '.join(sorted(by_lang[l]))}" for l in sorted(other)) + " — acknowledge it in words/collisions.json")
    for key in allowed:
        if key not in true_col and key not in builtin_col:
            err("collisions.json", f"{key!r} is no collision (any more): remove it")

    total_bytes = 0
    print(f"{len(kind_ids)} kinds beyond food in {len(groups)} groups, {len(things.get('things', []))} things, "
          f"{len(inf.get('facilities', []))} facilities, {len(inf.get('hours', []))} hours notes")
    print(f"{'lang':8} {'script':5} {'words':>6} {'labels':>6} {'signs':>5} {'things':>6} {'unsure':>6} {'bytes':>7}")
    n_total = 0
    for rel, (f, used) in files.items():
        n = sum(len(v) for name in WORD_SECTIONS for v in used[name].values())
        size = os.path.getsize(os.path.join(DATA, rel))
        total_bytes += size
        n_total += n
        print(f"{f.get('lang', '?'):8} {f.get('script', '?'):5} {n:6} {len(used['labels']):6} {len(used['signs']):5} {len(used['thing_labels']):6} {used['_unsure']:6} {size:7}")
    print(f"{n_total} words in {len(langs)} languages, {total_bytes} bytes; "
          f"{len(true_col)} words mean different things in two languages (all acknowledged: {not any(k not in allowed for k in true_col)}), "
          f"{soft_col} overlap, {filler_col} are filler elsewhere (a known word beats filler), {len(builtin_col)} differ from a food kind's own word")


def check_one_words_file(path):
    """`--words <file>`: one language file on its own (ids, shapes, script) — for whoever is writing or reviewing it."""
    index = load("index.json")
    kinds = load(index["kinds"])
    food = food_kinds()
    known = {k["id"] for k in kinds["kinds"]} | food
    offers = {t["id"] for t in load(index["things"])["things"]} | {x["id"] for x in load(index["inferences"])["facilities"]}
    try:
        with open(path, encoding="utf-8") as fh:
            f = json.load(fh, object_pairs_hook=no_dupes)
    except ValueError as e:
        err(path, str(e))
        return finish()
    used = check_words_file(path, f, known, offers, {g["id"] for g in kinds["groups"]})
    n = sum(len(v) for name in WORD_SECTIONS for v in used[name].values())
    missing = sorted(known - set(used["labels"]))
    missing_t = sorted(offers - set(used["thing_labels"]))
    print(f"{f.get('lang')}: {n} words, {len(used['labels'])} of {len(known)} kind names, {len(used['thing_labels'])} of {len(offers)} thing names, "
          f"{len(used['signs'])} sign words, {used['_unsure']} unsure, {os.path.getsize(path)} bytes")
    if missing:
        print("kinds with no name here (English is shown):", ", ".join(missing))
    if missing_t:
        print("things with no name here (English is shown):", ", ".join(missing_t))
    return finish()


def country_grid(path):
    """Reads country_grid.bin (bake/bake_countries.py; the app reads it in web/src/region.js) → at(lat, lon) and its codes."""
    import struct
    b = open(path, "rb").read()
    if b[:4] != b"EUCG" or b[4] != 1:
        raise ValueError("not a country grid")
    n, top, bottom, width, count = struct.unpack_from("<BhhHH", b, 5)
    codes = [None] + [b[14 + 2 * i:16 + 2 * i].decode("ascii") for i in range(count)]
    strips = 360 * n // width
    table = 14 + 2 * count
    lengths = struct.unpack_from(f"<{strips}I", b, table)
    starts_at, off = [], table + 4 * strips
    for ln in lengths:
        starts_at.append((off, off + ln)); off += ln
    if off != len(b):
        raise ValueError("lengths do not add up")

    def at(lat, lon):
        if not (bottom <= lat < top):
            return None
        row, col = int((top - lat) * n), int(((lon + 180) % 360) * n)
        p, end = starts_at[col // width]
        x, cur, starts, values = col % width, -1, [], []

        def varint():
            nonlocal p
            v = shift = 0
            while True:
                c = b[p]; p += 1
                v |= (c & 127) << shift; shift += 7
                if not c & 128:
                    return v
        while p < end and cur < row:
            tag = b[p]; p += 1
            if tag == 0:
                cur += varint()
            elif tag == 1:
                k, pos, starts, values = varint(), 0, [], []
                for _ in range(k):
                    pos += varint(); starts.append(pos); values.append(b[p]); p += 1
                cur += 1
            else:
                for i in range(1, len(starts)):
                    byte = b[p + ((i - 1) >> 1)]
                    d = byte & 15 if (i - 1) & 1 else byte >> 4
                    starts[i] += d - 16 if d > 7 else d
                p += len(starts) >> 1; cur += 1
        if cur < row:
            return None
        i = len(starts) - 1
        while i > 0 and starts[i] > x:
            i -= 1
        return codes[values[i]]
    return at, codes


def check_country_grid(sign_countries):
    """The country grid carried with the app: readable, small, right at known spots, and it knows every country that has sign words."""
    path = os.path.join(DATA, "country_grid.bin")
    if not os.path.exists(path):
        return err("country_grid.bin", "missing (bake/bake_countries.py writes it)")
    try:
        at, codes = country_grid(path)
    except Exception as e:  # noqa: BLE001
        return err("country_grid.bin", f"unreadable: {e}")
    if os.path.getsize(path) > 450_000:
        err("country_grid.bin", f"{os.path.getsize(path):,} bytes: over the 450 kB it is allowed")
    spots = {"Leipzig": (51.34, 12.37, "DE"), "Naples": (40.85, 14.27, "IT"), "Bangkok": (13.75, 100.5, "TH"), "Mexico City": (19.43, -99.13, "MX"), "Lima": (-12.05, -77.04, "PE"),
             "Tokyo": (35.68, 139.76, "JP"), "Toronto": (43.65, -79.38, "CA"), "Detroit": (42.33, -83.05, "US"), "Vienna": (48.21, 16.37, "AT"), "mid-Atlantic": (30.0, -40.0, None)}
    for name, (lat, lon, want) in spots.items():
        got = at(lat, lon)
        if got != want:
            err("country_grid.bin", f"{name}: {got!r}, expected {want!r}")
    for c in sorted(sign_countries - set(codes)):
        err("country_grid.bin", f"{c} has sign words (countries.json) but is not a country of the grid")
    # Where each country is, for finding it by name (bake/bake_country_points.py, from the grid alone).
    pts_path = os.path.join(DATA, "country_points.json")
    if not os.path.exists(pts_path):
        return err("country_points.json", "missing (bake/bake_country_points.py writes it)")
    doc = json.load(open(pts_path, encoding="utf-8"))
    pts, none = doc.get("countries", {}), set(doc.get("none", []))
    if set(pts) - set(codes) or set(pts) | none != {c for c in codes if c} or len(none) > 5:
        err("country_points.json", f"not the grid's countries: extra {sorted(set(pts) - set(codes))}, missing {sorted({c for c in codes if c} - set(pts) - none)}, none {sorted(none)}")
    for c, v in pts.items():
        if not (isinstance(v, list) and len(v) == 6 and all(isinstance(x, (int, float)) for x in v) and -90 <= v[0] <= 90 and -180 <= v[1] <= 180 and v[3] <= v[0] <= v[5]):
            err("country_points.json", f"{c}: {v!r} is not [lat, lon, west, south, east, north] around its point")
        elif at(v[0], v[1]) not in (c, None):
            err("country_points.json", f"{c}: its point {v[0]}, {v[1]} lies in {at(v[0], v[1])!r}")
    for name, (code, lat, lon) in {"France": ("FR", 46.6, 2.4), "Japan": ("JP", 36.5, 138.0), "Peru": ("PE", -9.5, -75.0)}.items():
        p = pts.get(code)
        if not p or abs(p[0] - lat) > 3 or abs(p[1] - lon) > 4:
            err("country_points.json", f"{name}: {p!r}, expected near {lat}, {lon}")


def check_world_places():
    """The world's cities, towns and provinces (bake/bake_world_places.py, Natural Earth; read by web/src/names.js worldEntries)."""
    name = "world_places.json"
    path = os.path.join(DATA, name)
    if not os.path.exists(path):
        return err(name, "missing (bake/bake_world_places.py writes it)")
    size = os.path.getsize(path)
    if size > 1_000_000:
        err(name, f"{size:,} bytes: over the 1 MB it is allowed (it rides in the APK and the offline cache)")
    doc = json.load(open(path, encoding="utf-8"))
    src = doc.get("source", {})
    if src.get("name") != "Natural Earth" or not src.get("version") or not src.get("files"):
        err(name, f"source must name Natural Earth, its version and the files used: {src!r}")
    langs = doc.get("langs")
    if langs != ["en", "de", "fr", "ja"]:
        err(name, f"langs {langs!r}: names.js reads them in this order")
    regions, places = doc.get("regions", []), doc.get("places", [])
    if len(regions) < 3000 or len(places) < 5000:
        return err(name, f"only {len(regions)} regions and {len(places)} places")
    at, codes = country_grid(os.path.join(DATA, "country_grid.bin"))
    is_num = lambda x: isinstance(x, (int, float)) and not isinstance(x, bool)
    is_cc = lambda c: isinstance(c, str) and len(c) == 2 and c.isupper()
    for i, r in enumerate(regions):
        if not (isinstance(r, list) and len(r) == 10 and isinstance(r[0], str) and r[0].split("|")[0]
                and all(is_num(x) for x in r[1:7]) and -90 <= r[1] <= 90 and -180 <= r[2] <= 180 and all(isinstance(x, int) for x in r[3:7]) and r[3] + r[5] >= 0 and r[4] + r[6] >= 0
                and is_cc(r[7]) and isinstance(r[8], int) and isinstance(r[9], int) and -1 <= r[9] < len(regions)):
            err(name, f"region {i}: {r!r} is not [names, lat, lon, west, south, east, north (tenths of a degree from the point; the point may lie outside), cc, scalerank, up]")
            break
    off = 0
    for i, p in enumerate(places):
        if not (isinstance(p, list) and len(p) == 7 and isinstance(p[0], str) and p[0].split("|")[0]
                and is_num(p[1]) and is_num(p[2]) and -90 <= p[1] <= 90 and -180 <= p[2] <= 180
                and (p[3] == "" or is_cc(p[3])) and isinstance(p[4], int) and -1 <= p[4] < len(regions)
                and isinstance(p[5], int) and p[5] >= 0 and p[6] in (0, 1, 2) and (p[3] or p[4] >= 0)):
            err(name, f"place {i}: {p!r} is not [names, lat, lon, cc or \"\", region, population in thousands, capital]")
            break
        if "|" in p[0] and len(p[0].split("|")) < 5:
            err(name, f"place {i}: {p[0]!r} has fewer than local + en, de, fr, ja names")
            break
        cc = p[3] or regions[p[4]][7]
        got = at(p[1], p[2])
        if got is not None and got != cc:
            off += 1
    # Natural Earth's points against the country grid: a few lie across a border or on another's coast cell.
    if off > len(places) * 0.03:
        err(name, f"{off} of {len(places)} places lie in another country by the country grid")
    if any(places[i][5] < places[i + 1][5] for i in range(len(places) - 1)):
        err(name, "places must be listed biggest first")

    def find(local_or_en, cc):
        for p in places:
            f = p[0].split("|")
            if (local_or_en in (f[0], f[1] if len(f) > 1 else "")) and (p[3] or regions[p[4]][7]) == cc:
                return p, f
        return None, None
    for want, cc, lat, lon, ja in [("Paris", "FR", 48.86, 2.35, "パリ"), ("Tokyo", "JP", 35.69, 139.7, "="), ("Lima", "PE", -12.05, -77.04, "リマ"),
                                   ("Bangkok", "TH", 13.75, 100.5, "バンコク"), ("Naples", "IT", 40.85, 14.27, "ナポリ"), ("Leipzig", "DE", 51.34, 12.37, "ライプツィヒ")]:
        p, f = find(want, cc)
        if not p:
            err(name, f"{want} ({cc}) is missing")
        elif abs(p[1] - lat) > 0.3 or abs(p[2] - lon) > 0.3 or (len(f) > 4 and f[4] != ja):
            err(name, f"{want}: {p!r}, expected near {lat}, {lon} and Japanese {ja!r}")
    paris, _ = find("Paris", "FR")
    if paris and regions[paris[4]][0].split("|")[0] != "Île-de-France":
        err(name, f"Paris lies in {regions[paris[4]][0]!r}, expected Île-de-France")
    by = {r[0].split("|")[0]: r for r in regions}
    for rn, lat, lon in [("Sachsen", 51.0, 13.4), ("Texas", 31.0, -99.0), ("東京都", 35.68, 139.6), ("Île-de-France", 48.7, 2.5)]:
        r = by.get(rn)
        if not r:
            err(name, f"region {rn} is missing")
            continue
        w, s_, e, n = r[2] - r[3] / 10, r[1] - r[4] / 10, r[2] + r[5] / 10, r[1] + r[6] / 10
        if not (w <= lon <= e and s_ <= lat <= n) or e - w > 20:
            err(name, f"region {rn}: bounds {w:.1f}, {s_:.1f}, {e:.1f}, {n:.1f} do not hold {lat}, {lon} (or are far too wide)")


def finish():
    if errors:
        for e in errors:
            print("ERROR", e)
        print(f"{len(errors)} problem(s)")
        return 1
    print("knowledge files OK")
    return 0


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--words":
        sys.exit(check_one_words_file(sys.argv[2]))
    sys.exit(main())
