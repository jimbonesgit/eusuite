#!/usr/bin/env python3
"""The slide panel's cut, copy, paste and move of slides in the engine built on this machine,
headless (docs/EUOFFICE.md §18), as the editor drives them: slideclip.cxx, built in seconds against
the engine's headers (no engine build), with a clipboard shared by every document as in the desktop
app. Two decks from the fidelity corpus (29: eight slides; 30: four), each case a fresh engine.

  slideclip.py PROGRAM WORK      (run.sh passes them)

A case's expectation lists the slides after it: "s3" is the 4th slide of deck A as it started (the
same slide, by its id), "b1" of deck B, "+" a new slide (a copy with an id of its own). A pasted
slide keeps its id wherever that id is free: after a cut, and in another deck, the pasted slides
are listed as the slides they came from (a cut and paste is a true move).
"""
import json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))

# deck A (29_layout_types): s0 Title Slide, s1 Title and Content, s2 Section Header, s3 Two Content,
# s4 Title Only, s5 (no name), s6 Picture with Caption, s7 Title and Vertical Text
CASES = [
    ("copy two slides, paste after the current slide (same deck)",
     "only 1\nsel 2 1\nuno .uno:CopySlide\nonly 4\nuno .uno:Paste\n",
     {"A": "s0 s1 s2 s3 s4 + + s5 s6 s7"}),
    # engine item 14 (layer.lay_slide_panel): "names" also checks every slide that was there keeps its
    # name and no two slides share one; "after build": counted only with EUOFFICE_ENGINE_BUILT=1
    ("copy within its own deck: the originals keep their names, the copies' names are unique (item 14)",
     "only 1\nsel 2 1\nuno .uno:CopySlide\nonly 4\nuno .uno:Paste\n",
     {"A": "s0 s1 s2 s3 s4 + + s5 s6 s7", "names": True, "after build": True}),
    ("the engine's own .uno:Cut does nothing to selected slides (why the layer cuts as copy + delete)",
     "only 1\nsel 2 1\nuno .uno:Cut\n",
     {"A": "s0 s1 s2 s3 s4 s5 s6 s7"}),
    ("cut two slides (copy, then delete), paste after the current slide (same deck)",
     "only 1\nsel 2 1\nuno .uno:CopySlide\nuno .uno:DeletePage\nonly 2\nuno .uno:Paste\n",
     {"A": "s0 s3 s4 s1 s2 s5 s6 s7"}),
    ("cut the last two slides (the panel then makes the slide before them current), paste after the first",
     "only 6\nsel 7 1\nuno .uno:CopySlide\nuno .uno:DeletePage\ncur 5\nonly 0\nuno .uno:Paste\n",
     {"A": "s0 s6 s7 s1 s2 s3 s4 s5"}),
    ("copy two slides, paste into another deck after its current slide (two tabs)",
     "only 1\nsel 2 1\nuno .uno:CopySlide\ndoc B\nonly 0\nuno .uno:Paste\n",
     {"A": "s0 s1 s2 s3 s4 s5 s6 s7", "B": "b0 s1 s2 b1 b2 b3"}),
    ("cut two slides, paste into another deck",
     "only 1\nsel 2 1\nuno .uno:CopySlide\nuno .uno:DeletePage\ndoc B\nonly 1\nuno .uno:Paste\n",
     {"A": "s0 s3 s4 s5 s6 s7", "B": "b0 b1 s1 s2 b2 b3"}),
    ("drag three selected slides (not next to each other) after the 7th: moved together, in order",
     "only 0\nsel 3 1\nsel 5 1\nmove 6\n",
     {"A": "s1 s2 s4 s6 s0 s3 s5 s7"}),
    ("the engine moves the current slide too even when it was unselected (Ctrl+click)",
     "only 2\nsel 4 1\nsel 2 0\nmove 6\n",
     {"A": "s0 s1 s3 s5 s6 s2 s4 s7"}),
    ("the layer's remedy: a selected slide made current first, the others selected again",
     "only 1\nsel 3 1\nsel 5 1\ncur 3\nsel 5 1\nmove 6\n",
     {"A": "s0 s1 s2 s4 s6 s3 s5 s7"}),
]


def build(prog, work):
    exe = os.path.join(work, "slideclip")
    src = os.path.join(HERE, "slideclip.cxx")
    inc = os.path.join(prog, "..", "..", "include")
    if not os.path.exists(exe) or os.path.getmtime(exe) < os.path.getmtime(src):
        subprocess.run(["g++", "-std=c++20", "-O1", "-I", inc, src, "-o", exe, "-ldl"], check=True)
    return exe


def run(exe, prog, work, script):
    prof = "file://" + os.path.join(work, "profile")
    r = subprocess.run([exe, prog, prof], input=script, capture_output=True, text=True, timeout=600)
    if r.returncode:
        raise RuntimeError(r.stderr[-2000:])
    return [json.loads(l) for l in r.stdout.splitlines() if l.startswith("{")]


def judge_names(start, after):
    """Every slide that was there keeps its name; no two slides share a name."""
    names = {}
    for snap in start.values():
        names.update(zip(snap["ids"], snap["slides"]))
    problems = [f"{names[pid]!r} renamed {name!r}" for name, pid in zip(after["slides"], after["ids"])
                if pid in names and names[pid] != name
                and not (re.fullmatch(r"Slide \d+", names[pid]) and re.fullmatch(r"Slide \d+", name))]
    # (an unnamed slide is shown as "Slide N", N its place: that changes with the place)
    seen = [n for n in after["slides"]]
    problems += [f"{n!r} twice" for n in sorted(set(seen)) if seen.count(n) > 1]
    return problems


def judge(start, after, want):
    """start: {doc: snapshot}; after: snapshot; want: the expectation string. Returns problems."""
    ids = {}
    for doc, snap in start.items():
        letter = "s" if doc == "A" else "b"
        for i, pid in enumerate(snap["ids"]):
            ids[pid] = f"{letter}{i}"
    got = []
    for name, pid in zip(after["slides"], after["ids"]):
        got.append(ids.get(pid) or "+" + re.sub(r"_clipboard\d+$", "", name).replace(" ", "_"))
    problems = []
    want = want.split()
    if len(got) != len(want):
        problems.append(f"{len(got)} slides, expected {len(want)}")
    for k, (g, w) in enumerate(zip(got, want)):
        if w == "+" and g.startswith("+"):
            continue
        if g != w:
            problems.append(f"slide {k + 1}: {g}, expected {w}")
    return got, problems


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    prog, work = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])
    corpus = os.path.join(work, "corpus")
    decks = {"A": os.path.join(corpus, "29_layout_types.pptx"), "B": os.path.join(corpus, "30_backgrounds.pptx")}
    if not all(os.path.exists(p) for p in decks.values()):
        os.makedirs(corpus, exist_ok=True)
        subprocess.run([sys.executable, os.path.join(HERE, "..", "fidelity", "corpus.py"), corpus,
                        os.path.join(prog, "..", "share", "fonts", "truetype")], check=True, capture_output=True)
    exe = build(prog, work)
    head = "".join(f"load {d} {p}\nparts start{d}\n" for d, p in decks.items()) + "doc A\n"
    failed = 0
    lines = []
    for title, script, want in CASES:
        out = run(exe, prog, work, head + script + "doc A\nparts endA\ndoc B\nparts endB\n")
        snaps = {o["label"]: o for o in out}
        start = {"A": snaps["startA"], "B": snaps["startB"]}
        verdicts = []
        for doc, w in want.items():
            if doc in ("names", "after build"):
                continue
            got, problems = judge(start, snaps["end" + doc], w)
            if want.get("names"):
                problems += judge_names(start, snaps["end" + doc])
            verdicts.append((doc, got, problems))
        ok = all(not p for _, _, p in verdicts)
        waits = not ok and want.get("after build") and not os.environ.get("EUOFFICE_ENGINE_BUILT")
        failed += not ok and not waits
        lines.append(("ok   " if ok else "WAITS (the engine build) " if waits else "FAIL ") + title)
        for doc, got, problems in verdicts:
            lines.append(f"       {doc}: {' '.join(got)}" + ("" if not problems else "   <- " + "; ".join(problems)))
    print("\n".join(lines))
    print(f"slide panel, engine: {len(CASES) - failed}/{len(CASES)} as expected or waiting for the engine build"
          " (EUOFFICE_ENGINE_BUILT=1 counts those)")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
