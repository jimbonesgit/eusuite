#!/usr/bin/env python3
"""Judges a probe run (probe.py) against the corpus (corpus.py) and writes the report.

    python3 report.py CORPUS_DIR RESULTS_DIR [--label NAME]

Three questions per feature row:
  opens right?   the engine's model of the deck as opened, against what the deck's XML
                 says (expect.json), plus the drawn PDF (fonts used, text, pixels).
                 Without PowerPoint here, "right" means "as the OOXML specifies".
  survives save? the same checks on the deck after a save as PPTX by the engine and a
                 reopen, plus whether XML features are still in the saved file.
  how far off?   the worst misses, in plain units (mm, pt, colour).
And per deck: the pixel difference between the first drawing and the drawing after the
round trip, and the XML features the saved file lost or changed.

Writes RESULTS_DIR/report.md and RESULTS_DIR/report.json. Needs poppler (pdftoppm,
pdftohtml) and Pillow.
"""
import json, os, re, subprocess, sys, zipfile
import xml.etree.ElementTree as ET
from collections import OrderedDict, defaultdict

try:
    from PIL import Image, ImageChops
except ImportError:
    Image = None

A = "{http://schemas.openxmlformats.org/drawingml/2006/main}"
P = "{http://schemas.openxmlformats.org/presentationml/2006/main}"
R = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}"

# ------------------------------------------------------------------ PDF helpers

_pdfcache = {}
def pdf_texts(pdf):
    """[(page, text, font family, size pt, left, top, width, height)] in points (pdftohtml -xml, zoom 1)."""
    if pdf in _pdfcache: return _pdfcache[pdf]
    out = []
    if os.path.exists(pdf):
        x = subprocess.run(["pdftohtml", "-xml", "-i", "-stdout", "-zoom", "1", "-q", pdf], capture_output=True, text=True).stdout
        fonts = {}
        try:
            root = ET.fromstring(x)
        except ET.ParseError:
            root = ET.fromstring(re.sub(r"<!DOCTYPE[^>]*>", "", x))
        for page in root.iter("page"):
            n = int(page.get("number"))
            for fs in page.iter("fontspec"):
                fonts[fs.get("id")] = (re.sub(r"^[A-Z]{6}\+", "", fs.get("family")), float(fs.get("size")))
            for t in page.iter("text"):
                txt = "".join(t.itertext())
                fam, size = fonts.get(t.get("font"), ("?", 0))
                out.append((n, txt, fam, size, float(t.get("left")), float(t.get("top")), float(t.get("width")), float(t.get("height"))))
    _pdfcache[pdf] = out
    return out

def pdf_fonts(pdf):
    if not os.path.exists(pdf): return []
    x = subprocess.run(["pdffonts", pdf], capture_output=True, text=True).stdout.splitlines()[2:]
    return [re.sub(r"^[A-Z]{6}\+", "", l.split()[0]) for l in x if l.strip()]

_pngcache = {}
def pages_png(pdf, dpi=40):
    key = (pdf, dpi)
    if key in _pngcache: return _pngcache[key]
    out = []
    if os.path.exists(pdf) and Image:
        prefix = pdf[:-4] + ".r%d" % dpi
        subprocess.run(["pdftoppm", "-r", str(dpi), "-png", pdf, prefix], check=False)
        d = os.path.dirname(pdf)
        base = os.path.basename(prefix)
        files = sorted((f for f in os.listdir(d) if f.startswith(base + "-") and f.endswith(".png")), key=lambda f: int(re.findall(r"-(\d+)\.png$", f)[0]))
        out = [Image.open(os.path.join(d, f)).convert("RGB") for f in files]
    _pngcache[key] = out
    return out

def pixel_diff(pdf_a, pdf_b):
    a, b = pages_png(pdf_a), pages_png(pdf_b)
    if not a or not b: return None
    if len(a) != len(b): return 100.0
    tot = bad = 0
    for x, y in zip(a, b):
        if x.size != y.size: y = y.resize(x.size)
        d = ImageChops.difference(x, y).convert("L")
        h = d.histogram()
        bad += sum(h[40:]); tot += sum(h)
    return round(100.0 * bad / tot, 2)

# ------------------------------------------------------------------ XML of a PPTX

def rels(z, part):
    d, f = os.path.split(part)
    rp = os.path.join(d, "_rels", f + ".rels")
    out = {}
    if rp in z.namelist():
        for r in ET.fromstring(z.read(rp)):
            t = r.get("Target")
            if r.get("TargetMode") != "External": t = os.path.normpath(os.path.join(d, t))
            out[r.get("Id")] = (r.get("Type").rsplit("/", 1)[-1], t)
    return out

def slide_parts(z):
    pres = ET.fromstring(z.read("ppt/presentation.xml"))
    rl = rels(z, "ppt/presentation.xml")
    return [rl[s.get(R + "id")][1] for s in pres.iter(P + "sldId")]

NOISE = {"t", "rPr", "endParaRPr", "lstStyle", "avLst", "spLocks", "picLocks", "cNvPr", "cNvSpPr", "nvPr", "nvSpPr", "r", "p", "bodyPr",
         "spPr", "txBody", "off", "ext", "xfrm", "pPr", "cNvPicPr", "nvPicPr", "grpSpPr", "nvGrpSpPr", "cNvGrpSpPr", "latin", "ea", "cs",
         "extLst", "graphicFrameLocks", "cNvGraphicFramePr", "nvGraphicFramePr", "cNvCxnSpPr", "nvCxnSpPr", "fillRect", "style", "lnRef",
         "fillRef", "effectRef", "fontRef", "chOff", "chExt", "sym", "rect", "gd", "ph"}

def shape_features(el):
    tags = set()
    for e in el.iter():
        tag = e.tag.split("}")[-1]
        if tag in NOISE: continue
        if tag == "prstGeom": tag = "prstGeom=" + e.get("prst", "")
        if tag in ("normAutofit",) and e.get("fontScale"): tag = "normAutofit(fontScale)"
        if tag == "ln" and e.get("cmpd") == "dbl": tags.add("cmpd=dbl")
        tags.add(tag)
    sizes = sorted({int(r.get("sz")) / 100 for r in el.iter(A + "rPr") if r.get("sz")})
    xf = None
    for x in el.iter():
        if x.tag in (A + "xfrm", P + "xfrm"):
            o, e = x.find(A + "off"), x.find(A + "ext")
            if o is not None and e is not None:
                xf = (int(o.get("x")), int(o.get("y")), int(e.get("cx")), int(e.get("cy")), int(x.get("rot", 0)))
            break
    return tags, sizes, xf

def deck_xml(path):
    z = zipfile.ZipFile(path)
    names = z.namelist()
    info = {"slides": [], "layouts": [], "masters": 0, "media": [n for n in names if n.startswith("ppt/media/")],
            "fonts": [n for n in names if n.startswith("ppt/fonts/")], "charts": [n for n in names if n.startswith("ppt/charts/chart")]}
    pres = ET.fromstring(z.read("ppt/presentation.xml"))
    s = pres.find(P + "sldSz")
    info["sldSz"] = (int(s.get("cx")), int(s.get("cy")))
    ef = pres.find(P + "embeddedFontLst")
    info["embedded"] = [f.find(P + "font").get("typeface") for f in ef] if ef is not None else []
    for n in names:
        if re.match(r"ppt/slideLayouts/slideLayout\d+\.xml$", n):
            l = ET.fromstring(z.read(n))
            info["layouts"].append((l.find(P + "cSld").get("name"), l.get("type")))
        if re.match(r"ppt/slideMasters/slideMaster\d+\.xml$", n): info["masters"] += 1
        if re.match(r"ppt/theme/theme1\.xml$", n):
            t = ET.fromstring(z.read(n))
            info["theme_fonts"] = [x.find(A + "latin").get("typeface") for x in (t.iter(A + "majorFont")) ] + \
                                  [x.find(A + "latin").get("typeface") for x in (t.iter(A + "minorFont"))]
            cs = t.find(f"{A}themeElements/{A}clrScheme")
            info["theme_colors"] = [(c.tag.split("}")[-1], (c[0].get("val") if c[0].tag.endswith("srgbClr") else c[0].get("lastClr"))) for c in cs]
    for sp in slide_parts(z):
        x = ET.fromstring(z.read(sp))
        rl = rels(z, sp)
        lay = next((t for k, (ty, t) in rl.items() if ty == "slideLayout"), None)
        layname = None
        if lay and lay in names:
            l = ET.fromstring(z.read(lay)); layname = l.find(P + "cSld").get("name")
        shapes = OrderedDict()
        tree = x.find(f"{P}cSld/{P}spTree")
        for el in (list(tree) if tree is not None else []):   # top level only: a group's children are in its own coordinates
            if el.tag == "{http://schemas.openxmlformats.org/markup-compatibility/2006}AlternateContent":
                el = next((c for c in el.iter() if c.tag in (P + "sp", P + "pic", P + "graphicFrame")), el)
            if el.tag in (P + "sp", P + "pic", P + "graphicFrame", P + "grpSp", P + "cxnSp"):
                nv = next((c for c in el.iter() if c.tag == P + "cNvPr"), None)
                if nv is None: continue
                name = nv.get("name")
                f = shape_features(el)
                k = name
                while k in shapes: k += "'"
                shapes[k] = f
        raw = z.read(sp).decode("utf-8")
        info["slides"].append({"part": sp, "layout": layname, "shapes": shapes, "raw": raw,
                               "notes": any(t == "notesSlide" for t, _ in rl.values())})
    return info

def xml_diff(a, b):
    """What the saved file lost or changed, in words."""
    out = []
    if max(abs(a["sldSz"][i] - b["sldSz"][i]) for i in (0, 1)) > 3600: out.append("slide size %s -> %s" % (a["sldSz"], b["sldSz"]))
    if a.get("theme_fonts") != b.get("theme_fonts"): out.append("theme fonts %s -> %s" % (a.get("theme_fonts"), b.get("theme_fonts")))
    ac, bc = dict(a.get("theme_colors", [])), dict(b.get("theme_colors", []))
    ch = [k for k in ac if ac.get(k) != bc.get(k)]
    if ch: out.append("theme colours changed: " + ", ".join("%s %s->%s" % (k, ac[k], bc.get(k)) for k in ch))
    al, bl = [n for n, _ in a["layouts"]], [n for n, _ in b["layouts"]]
    if sorted(al) != sorted(bl):
        out.append("layouts %d -> %d (%s)" % (len(al), len(bl), ", ".join(bl)))
    if a["masters"] != b["masters"]: out.append("masters %d -> %d" % (a["masters"], b["masters"]))
    if a["embedded"] != b["embedded"]: out.append("embedded fonts %s -> %s" % (a["embedded"], b["embedded"]))
    if bool(a["media"]) and not b["media"]: out.append("media parts lost")
    if len(a["charts"]) != len(b["charts"]): out.append("charts %d -> %d" % (len(a["charts"]), len(b["charts"])))
    if len(a["slides"]) != len(b["slides"]): out.append("slides %d -> %d" % (len(a["slides"]), len(b["slides"])))
    for n, (sa, sb) in enumerate(zip(a["slides"], b["slides"]), 1):
        if sa["layout"] != sb["layout"]: out.append("s%d layout '%s' -> '%s'" % (n, sa["layout"], sb["layout"]))
        if sa["notes"] and not sb["notes"]: out.append("s%d notes lost" % n)
        for name, (tags, sizes, xf) in sa["shapes"].items():
            if name == "": continue
            if name not in sb["shapes"]:
                out.append("s%d '%s' missing (by name)" % (n, name)); continue
            t2, s2, x2 = sb["shapes"][name]
            lost = sorted(tags - t2)
            if lost: out.append("s%d '%s' lost %s" % (n, name, " ".join(lost)))
            if sizes and s2 and sizes != s2: out.append("s%d '%s' font sizes %s -> %s" % (n, name, sizes, s2))
            if xf and x2:
                dx = max(abs(xf[i] - x2[i]) for i in range(4)) / 36000
                if dx > 0.5: out.append("s%d '%s' box moved/resized by %.1f mm" % (n, name, dx))
                if abs(xf[4] - x2[4]) > 60000 * 0.2: out.append("s%d '%s' rotation %.1f -> %.1f" % (n, name, xf[4] / 60000, x2[4] / 60000))
    return out

# ------------------------------------------------------------------ checks

def find_shape(slide, name):
    for s in slide["shapes"]:
        if s.get("name") == name: return s
    return None

def close(v, want, tol):
    if isinstance(want, list):
        if not isinstance(v, list) or len(v) != len(want): return False, None
        res = [close(a, b, tol) for a, b in zip(v, want)]
        ok = all(r[0] for r in res)
        devs = [r[1] for r in res if r[1] is not None]
        return ok, (max(devs) if devs else None)
    if isinstance(want, bool) or isinstance(v, bool):
        return v == want, None
    if isinstance(want, (int, float)) and isinstance(v, (int, float)):
        d = abs(v - want)
        return d <= (tol if tol is not None else 0.051), d
    if isinstance(want, str) and isinstance(v, str) and re.fullmatch(r"[0-9A-F]{6}", want) and re.fullmatch(r"[0-9A-F]{6}", v):
        d = max(abs(int(v[i:i + 2], 16) - int(want[i:i + 2], 16)) for i in (0, 2, 4))
        return d <= (tol if tol is not None else 3), d
    if isinstance(want, str) and "|" in want:
        return v in want.split("|"), None
    return v == want, None

def rgb_of(img, xp, yp):
    w, h = img.size
    return "%02X%02X%02X" % img.getpixel((min(w - 1, int(w * xp / 100)), min(h - 1, int(h * yp / 100))))

def eval_check(c, model, pdf, rt_xml, phase, xml_ok_for_a=None):
    """-> (state, got, deviation). state: pass / FAIL / n/a."""
    prop = c["prop"]
    slide = model["slides"][c["slide"] - 1] if model and c["slide"] - 1 < len(model["slides"]) else None
    if prop.startswith("xml_kept:") or prop.startswith("xml:"):
        if phase == "a": return "n/a", None, None
        key = prop.split(":", 1)[1]
        if prop.startswith("xml:"):
            if key == "layout_count":
                n = len(rt_xml["layouts"]); return ("pass" if n >= c["want"] else "FAIL"), n, None
        raw = rt_xml["slides"][c["slide"] - 1]["raw"] if c["slide"] - 1 < len(rt_xml["slides"]) else ""
        pat = {"innerShdw": "innerShdw", "reflection": "<a:reflection", "animEffect": "animEffect", "ellipse": 'prst="ellipse"', "cmpd=dbl": 'cmpd="dbl"',
               "transition:fade": "<p:fade", "transition:push": "push", "transition:vortex": "vortex", "transition:morph": "morph"}.get(key, key)
        if key.startswith("media_part"):
            ext = "." + key.split(":")[1] if ":" in key else ".wav"
            ok = bool(rt_xml["media"] and any(m.endswith(ext) for m in rt_xml["media"]))
        else:
            ok = pat in raw
        return ("pass" if ok else "FAIL"), ok, None
    if prop.startswith("pdf_") or prop.startswith("pixel:"):
        texts = pdf_texts(pdf)
        pg = [t for t in texts if t[0] == c["slide"]]
        if prop.startswith("pdf_text:"):
            s = prop.split(":", 1)[1]
            ok = any(s in t[1] for t in pg) or s in " ".join(t[1] for t in pg)
            return ("pass" if ok else "FAIL"), ok, None
        if prop.startswith("pdf_font_of:"):
            s = prop.split(":", 1)[1]
            fams = [t[2] for t in pg if s in t[1]]
            ok = bool(fams) and any(fams[0].replace(" ", "").lower().startswith(w.replace(" ", "").lower()) for w in c["want"].split("|"))
            return ("pass" if ok else "FAIL"), (fams[0] if fams else "text not found"), None
        if prop.startswith("pdf_text_absent:"):
            s = prop.split(":", 1)[1]
            joined = "".join(t[1] for t in pg)
            return ("pass" if s not in joined else "FAIL"), joined[:24], None
        if prop.startswith("pdf_text_any:"):
            s = prop.split(":", 1)[1]
            joined = "".join(t[1] for t in pg)
            ok = all(ch in joined for ch in s)
            return ("pass" if ok else "FAIL"), joined[:20], None
        if prop.startswith("pdf_font:"):
            s = prop.split(":", 1)[1]
            fams = pdf_fonts(pdf)
            ok = any(s.lower() in f.lower() for f in fams)
            return ("pass" if ok else "FAIL"), ",".join(fams), None
        if prop.startswith("pdf_font_for:"):
            fname = prop.split(":", 1)[1]
            cand = [t for t in pg if t[1].startswith(fname + ":")] or [t for t in pg if fname in t[1]]
            fams = [t[2] for t in cand] if cand else pdf_fonts(pdf)
            norm = lambda s: s.replace(" ", "").replace("-", "").lower()
            alts = [norm(w) for w in c["want"].split("|")]
            fam = fams[0] if cand else ",".join(fams)
            ok = any(any(norm(f).startswith(a) for a in alts) for f in fams[:1 if cand else None])
            return ("pass" if ok else "FAIL"), fam, None
        if prop.startswith("pixel:"):
            xp, yp = map(float, prop.split(":")[1].split(","))
            imgs = pages_png(pdf, 30)
            if len(imgs) < c["slide"]: return "FAIL", None, None
            got = rgb_of(imgs[c["slide"] - 1], xp, yp)
            want = c["want"]
            if "~" in want:
                lo, hi = want.split("~")
                ok = all(min(int(lo[i:i + 2], 16), int(hi[i:i + 2], 16)) - 6 <= int(got[i:i + 2], 16) <= max(int(lo[i:i + 2], 16), int(hi[i:i + 2], 16)) + 6 for i in (0, 2, 4))
                return ("pass" if ok else "FAIL"), got, None
            ok, d = close(got, want, c["tol"] if c["tol"] is not None else 12)
            return ("pass" if ok else "FAIL"), got, d
    if slide is None: return "FAIL", "no slide", None
    if prop.startswith("new."):
        v = (model or {}).get("new_slide", {}).get(prop)
        ok, d = close(v, c["want"], c["tol"])
        return ("pass" if ok else "FAIL"), v, d
    if c["shape"] is None:
        v = slide.get(prop)
    else:
        s = find_shape(slide, c["shape"])
        if s is None: return "FAIL", "shape missing", None
        if prop == "text_bottom_within":
            last = (s.get("paras") or [{}])[-1].get("t", "")[:8]
            hits = [t for t in pdf_texts(pdf) if t[0] == c["slide"] and last and last in t[1]]
            if not hits: return "FAIL", "text not found", None
            bottom = max(t[5] + t[7] for t in hits)
            box = (s["cy"] + s["h"] / 2) * 72 / 2540
            d = (bottom - box) * 25.4 / 72
            return ("pass" if d <= 0.5 else "FAIL"), "ends %.1f mm %s the box" % (abs(d), "below" if d > 0 else "inside"), max(0, d)
        v = s.get(prop)
    ok, d = close(v, c["want"], c["tol"])
    return ("pass" if ok else "FAIL"), v, d

UNITS = {"cx": "mm", "cy": "mm", "w": "mm", "h": "mm"}
def describe(c, got, d):
    p = c["prop"]
    if p in ("cx", "cy", "w", "h") or p.endswith("indent_left") or p.startswith("ins_") or p.endswith("space_before") or p.endswith("space_after") \
            or p in ("shadow_blur", "glow_radius", "softedge_radius", "linewidth", "colspacing"):
        if d is not None: return "%s %s off %.1f mm" % (c["shape"] or "", p, d / 100)
    if p.endswith(".size") and d is not None:
        return "%s %s %s pt, want %s" % (c["shape"] or "", p, got, c["want"])
    g = json.dumps(got, ensure_ascii=False) if not isinstance(got, str) else got
    if g and len(g) > 60: g = g[:57] + "..."
    return "%s %s = %s, want %s" % (c["shape"] or "slide %d" % c["slide"], p, g, json.dumps(c["want"], ensure_ascii=False))

def main():
    corpus, res = sys.argv[1], sys.argv[2]
    label = sys.argv[sys.argv.index("--label") + 1] if "--label" in sys.argv else os.path.basename(res.rstrip("/"))
    exp = json.load(open(os.path.join(corpus, "expect.json")))
    rows = OrderedDict()
    decks = OrderedDict()
    models = {}
    for name in exp["decks"]:
        m = {}
        for ph in ("a", "b"):
            p = os.path.join(res, "%s.%s.json" % (name, ph))
            m[ph] = json.load(open(p)) if os.path.exists(p) else None
        models[name] = m
        orig_xml = deck_xml(os.path.join(corpus, name + ".pptx"))
        rtp = os.path.join(res, name + ".rt.pptx")
        rt_xml = deck_xml(rtp) if os.path.exists(rtp) else None
        decks[name] = {"pixel_diff": pixel_diff(os.path.join(res, name + ".a.pdf"), os.path.join(res, name + ".b.pdf")),
                       "xml_diff": xml_diff(orig_xml, rt_xml) if rt_xml else ["not saved"], "orig": orig_xml, "rt": rt_xml}
    results = []
    for c in exp["checks"]:
        name = c["deck"]
        r = {"check": c}
        for ph in ("a", "b"):
            model = models[name][ph]
            pdf = os.path.join(res, "%s.%s.pdf" % (name, ph))
            rt = decks[name]["rt"]
            if model is None and not c["prop"].startswith(("xml", "pdf", "pixel")):
                r[ph] = ("FAIL", "not opened", None)
            elif rt is None and c["prop"].startswith("xml") and ph == "b":
                r[ph] = ("FAIL", "not saved", None)
            else:
                r[ph] = eval_check(c, model, pdf, rt, ph)
        results.append(r)
        row = rows.setdefault(c["row"], {"a": [0, 0], "b": [0, 0], "miss_a": [], "miss_b": [], "decks": set()})
        row["decks"].add(name)
        for ph in ("a", "b"):
            st, got, d = r[ph]
            if st == "n/a": continue
            row[ph][1] += 1
            if st == "pass": row[ph][0] += 1
            else: row["miss_" + ph].append(describe(c, got, d))
    # write
    L = ["# PPTX fidelity: %s" % label, "",
         "Judged against what each deck's OOXML specifies (no PowerPoint here). Opens = the engine's model and drawing of the deck as opened; "
         "survives = the same after a save as PPTX by the engine and a reopen (plus XML features still in the saved file).", "",
         "| Feature | Opens right? | Survives save? | How far off |", "|---|---|---|---|"]
    def frac(x): return "–" if x[1] == 0 else ("%d/%d" % tuple(x)) + (" ✓" if x[0] == x[1] else "")
    for k, row in rows.items():
        miss = row["miss_a"][:3] + [m + " (after save)" for m in row["miss_b"] if m not in row["miss_a"]][:3]
        L.append("| %s | %s | %s | %s |" % (k, frac(row["a"]), frac(row["b"]), "; ".join(miss).replace("|", "/") or "—"))
    L += ["", "## Per deck: drawing before vs after the round trip, and what the saved XML lost", "",
          "| Deck | Pixels changed by the round trip | What the saved file lost or changed |", "|---|---|---|"]
    for name, d in decks.items():
        xd = d["xml_diff"]
        L.append("| %s | %s | %s |" % (name, "–" if d["pixel_diff"] is None else "%.2f %%" % d["pixel_diff"],
                                        ("; ".join(xd[:8]) + (" … (+%d)" % (len(xd) - 8) if len(xd) > 8 else "")).replace("|", "/") or "—"))
    ta = sum(r["a"][0] for r in rows.values()), sum(r["a"][1] for r in rows.values())
    tb = sum(r["b"][0] for r in rows.values()), sum(r["b"][1] for r in rows.values())
    L += ["", "Totals: opens right %d/%d checks; survives save %d/%d." % (ta + tb)]
    open(os.path.join(res, "report.md"), "w").write("\n".join(L) + "\n")
    json.dump({"label": label, "rows": {k: {"opens": v["a"], "survives": v["b"], "miss_opens": v["miss_a"], "miss_survives": v["miss_b"]} for k, v in rows.items()},
               "decks": {k: {"pixel_diff": v["pixel_diff"], "xml_diff": v["xml_diff"]} for k, v in decks.items()},
               "checks": [{"check": r["check"], "opens": list(r["a"]), "survives": list(r["b"])} for r in results]},
              open(os.path.join(res, "report.json"), "w"), indent=1, ensure_ascii=False, default=str)
    print("\n".join(L))

if __name__ == "__main__":
    main()
