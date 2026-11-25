#!/usr/bin/env python3
"""The slideshow as the app plays it, measured (docs/EUOFFICE.md §17.8).

The app's slideshow asks the engine for one bitmap per layer of each slide (background, master,
slide objects, and one layer per animated shape). slidelayers.cxx asks the built engine for those
same layers, headless; this script builds that small client (no engine build), runs it on each deck
and judges what the slideshow would show:

  - an animated layer that comes back EMPTY (the shape would never appear when its animation runs),
    unless the shape lies entirely off the slide;
  - all layers laid over each other (the end of the slide, every entrance done) against the engine's
    own drawing of the slide (<deck>.a.pdf from probe.py): the share of 8x8 blocks that differ, i.e.
    what the slideshow draws differently from the screen;
  - the videos the slideshow is handed: an empty address never plays; and whether the slideshow
    can see the step that starts each video (its media command in the slide's animations, matched
    to the video by the shape's hash: docs/EUOFFICE.md §17.8 item 13).

    slideshow.py PROGRAM_DIR RESULTS_DIR OUT_DIR DECK.pptx [DECK.pptx ...]

RESULTS_DIR holds probe.py's PDFs (optional: without one only the layers are judged). Writes
OUT_DIR/slideshow.md and slideshow.json. Needs g++, pdftoppm and Pillow. One engine at a time.
"""
import json, os, shutil, subprocess, sys
from PIL import Image, ImageChops

HERE = os.path.dirname(os.path.abspath(__file__))
W, H = 640, 360


def build(prog, work):
    exe = os.path.join(work, "slidelayers")
    src = os.path.join(HERE, "slidelayers.cxx")
    if not os.path.exists(exe) or os.path.getmtime(exe) < os.path.getmtime(src):
        inc = os.path.normpath(os.path.join(prog, "..", "..", "include"))
        subprocess.run(["g++", "-std=c++20", "-O1", "-I", inc, src, "-o", exe, "-ldl"], check=True)
    return exe


def layers_of(exe, prog, deck, out):
    shutil.rmtree(out, ignore_errors=True); os.makedirs(out)
    prof = "file://" + os.path.join(out, "profile")
    r = subprocess.run([exe, prog, prof, deck, out, str(W), str(H)], capture_output=True, timeout=1800)
    shutil.rmtree(os.path.join(out, "profile"), ignore_errors=True)
    if r.returncode != 0 or not os.path.exists(os.path.join(out, "layers.jsonl")):
        return None, None
    rows = [json.loads(l) for l in open(os.path.join(out, "layers.jsonl"))]
    info = json.load(open(os.path.join(out, "presentation.json")))
    return rows, info


def pdf_pages(pdf, out, w, h):
    if not pdf or not os.path.exists(pdf): return {}
    prefix = os.path.join(out, "pdf")
    subprocess.run(["pdftoppm", "-r", "0", "-scale-to-x", str(w), "-scale-to-y", str(h), "-png", pdf, prefix], check=False)
    pages = {}
    for f in os.listdir(out):
        if f.startswith("pdf-") and f.endswith(".png"):
            pages[int(f[4:-4])] = Image.open(os.path.join(out, f)).convert("RGB")
    return pages


def judge(rows, info, pages, out):
    slides = {}
    sw, sh = info.get("docWidth", 1), info.get("docHeight", 1)
    for r in rows:
        s = slides.setdefault(r["slide"], {"layers": 0, "animated": 0, "empty": [], "img": None, "w": r.get("w"), "h": r.get("h")})
        if "error" in r: s["error"] = r["error"]; continue
        s["layers"] += 1
        msg = r["msg"]
        if not r["file"]: continue
        im = Image.frombytes("RGBa", (r["w"], r["h"]), open(os.path.join(out, r["file"]), "rb").read()).convert("RGBA")
        if msg.get("type") == "animated":
            s["animated"] += 1
            if im.getchannel("A").getbbox() is None:
                b = msg.get("content", {}).get("bounds", {})
                off = b and (b["x"] >= sw or b["y"] >= sh or b["x"] + b["width"] <= 0 or b["y"] + b["height"] <= 0)
                if not off: s["empty"].append(r["k"])
        base = s["img"] or Image.new("RGBA", im.size, (255, 255, 255, 255))
        s["img"] = Image.alpha_composite(base, im)
    for n, s in slides.items():
        s["blocks_off"] = None
        if s["img"] is not None and n in pages:
            a = s["img"].convert("RGB").resize((s["w"] // 8, s["h"] // 8), Image.BOX)
            b = pages[n].resize(a.size, Image.BOX)
            d = ImageChops.difference(a, b)
            off = sum(1 for px in d.get_flattened_data() if max(px) > 32)
            s["blocks_off"] = round(100.0 * off / (a.size[0] * a.size[1]), 2)
        s["img"] = None
    videos = []
    for i, sl in enumerate(info.get("slides", []), 1):
        # the media commands the slide's animations carry, by the shape they target (item 13)
        targets, commands = set(), [0]
        def walk(node):
            if not isinstance(node, dict): return
            if node.get("nodeName") in ("Command", "Audio"):
                commands[0] += 1
                if node.get("targetElement"): targets.add(node["targetElement"])
            for c in node.get("children", []): walk(c)
        walk((sl.get("animations") or {}).get("root"))
        for v in sl.get("videos", []):
            videos.append({"slide": i, "plays_from": "nothing (empty address)" if not v.get("url") else "a file",
                           "has_commands": commands[0] > 0,
                           "start_seen": bool(v.get("hash")) and v.get("hash") in targets})
    return slides, videos


def main():
    prog, results, out = sys.argv[1:4]
    decks = sys.argv[4:]
    os.makedirs(out, exist_ok=True)
    exe = build(prog, out)
    report = {}
    for deck in decks:
        name = os.path.basename(deck)[:-5]
        work = os.path.join(out, name + ".layers")
        rows, info = layers_of(exe, prog, deck, work)
        if rows is None:
            report[name] = {"error": "the engine gave no layers"}; continue
        w = next((r["w"] for r in rows if "w" in r), W); h = next((r["h"] for r in rows if "h" in r), H)
        pages = pdf_pages(os.path.join(results, name + ".a.pdf"), work, w, h)
        slides, videos = judge(rows, info, pages, work)
        shutil.rmtree(work, ignore_errors=True)
        report[name] = {"slides": {str(k): {x: v for x, v in s.items() if x in ("layers", "animated", "empty", "blocks_off", "error")}
                                   for k, s in sorted(slides.items())}, "videos": videos}
    json.dump(report, open(os.path.join(out, "slideshow.json"), "w"), indent=1)
    L = ["# The slideshow's own layers", "",
         "Each slide drawn as the app's slideshow asks for it (one layer per animated shape), headless. "
         "Empty = an animated shape whose layer came back empty (it never appears when its animation runs). "
         "Off = share of 8x8 blocks where all layers together differ from the engine's drawing of the slide.", "",
         "| Deck | Slides | Animated layers | Empty animated layers (slide: count) | Slides off by more than 2 % | Videos with no address | Videos whose start (click) the slideshow sees |",
         "|---|---|---|---|---|---|---|"]
    tot_anim = tot_empty = tot_seen = tot_timed = 0
    for name, r in report.items():
        if "error" in r: L.append(f"| {name} | {r['error']} | | | | | |"); continue
        ss = r["slides"]
        anim = sum(s["animated"] for s in ss.values()); empty = {k: len(s["empty"]) for k, s in ss.items() if s["empty"]}
        tot_anim += anim; tot_empty += sum(empty.values())
        off = [f"{k} ({s['blocks_off']} %)" for k, s in ss.items() if s.get("blocks_off") is not None and s["blocks_off"] > 2]
        novid = [str(v["slide"]) for v in r["videos"] if v["plays_from"].startswith("nothing")]
        timed = [v for v in r["videos"] if v["has_commands"]]
        seen = f"{sum(v['start_seen'] for v in timed)}/{len(timed)}" if timed else "—"
        tot_seen += sum(v["start_seen"] for v in timed); tot_timed += len(timed)
        L.append(f"| {name} | {len(ss)} | {anim} | {', '.join(f'{k}: {v}' for k, v in empty.items()) or '—'} | "
                 f"{', '.join(off) or '—'} | {', '.join(novid) or '—'} | {seen} |")
    L += ["", f"Totals: {tot_anim - tot_empty}/{tot_anim} animated layers drawn; "
          f"{tot_seen}/{tot_timed} videos with a timed start have it seen by the slideshow."]
    open(os.path.join(out, "slideshow.md"), "w").write("\n".join(L) + "\n")
    print(f"slideshow: {tot_anim - tot_empty}/{tot_anim} animated layers drawn, {tot_seen}/{tot_timed} video starts seen"
          f" -> {os.path.join(out, 'slideshow.md')}")


if __name__ == "__main__":
    main()
