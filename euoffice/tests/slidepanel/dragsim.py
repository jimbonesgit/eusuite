#!/usr/bin/env python3
"""The slide panel's drag of many slides, in headless Chrome on the laid editor file itself
(docs/EUOFFICE.md §18): a 120-slide panel with the tree's own CSS (its gap transitions), three
slides selected and dragged ("one": a single slide), the pointer brought near the panel's bottom (or top) once and then
held still.
Measured over 3 s: does the panel keep scrolling, smoothly (no step much larger than the usual
one), does the drop gap only ever move forward (never hop back), and does it go on when the
pointer leaves past the bottom, or when the engine holds animation frames back.

  dragsim.py TREE [--upstream]    (TREE: a tree's root; --upstream runs upstream's file, from git)

Headless Chrome draws no frames under virtual time, so a 60 Hz frame clock stands in for the
screen ("noframes": none at all). Prints one line per case and exits 1 when a case of the laid file fails. Nothing is fetched; the
page is a local file in a temporary folder.
"""
import json, os, re, subprocess, sys, tempfile

CASES = ["one", "still", "up", "leave", "noframes"]

PAGE = r"""<!doctype html><html><head><meta charset="utf-8">
<style>:root{--duration-fast:150ms;--ease-out:ease-out}
body{margin:0} #panel{position:absolute;top:0;left:0;width:220px;height:420px;overflow:hidden}
.preview-img{display:block;width:160px;height:90px}</style>
<style>__CSS__</style>
<style>/* under virtual time no frame is drawn and CSS transitions stand still: the gap opens at once */
* { transition: none !important; }
</style></head><body>
<!-- the left panel as the editor lays it: the sorter at most 95 % of the panel (the tree's CSS) -->
<div id="panel"><div id="slide-sorter"></div></div><pre id="out">running</pre>
<script>
window.mode = { isDesktop: function () { return true; }, isTablet: function () { return false; } };
window.L = { Control: { extend: function (o) { return o; } }, control: {},
  DomUtil: { forceLayoutFlush: function (el) { return el.offsetHeight; } } };
var CASE = '__CASE__';
var selected = CASE === 'one' ? { 3: 1 } : { 3: 1, 10: 1, 20: 1 };
window.app = { impress: { sections: [], partList: [], isSlideSelected: function (i) { return !!selected[i]; },
  getSelectedSlidesCount: function () { return 3; } }, file: {} };
// Headless Chrome under virtual time draws no frames: a 60 Hz frame clock stands in for the screen.
var frameIds = 0, frames = {};
window.requestAnimationFrame = function (cb) {
  var id = ++frameIds;
  frames[id] = setTimeout(function () { cb(performance.now()); }, 1000 / 60);
  return id;
};
window.cancelAnimationFrame = function (id) { clearTimeout(frames[id]); };
if (CASE === 'noframes') {
  // frames held back while the pointer rests (what a native drag may do): none ever comes
  window.requestAnimationFrame = function () { return 1; };
  window.cancelAnimationFrame = function () {};
}
</script>
<script src="__SCRIPT__"></script>
<script>
var cont = document.getElementById('slide-sorter');
var pp = Object.create(window.L.Control.PartsPreview);
pp._partsPreviewCont = cont; pp._direction = 'y'; pp._gridMode = false; pp._sectionHeaders = [];
pp._previewTiles = [];
pp._ensureVisiblePreviews = function () {};
pp._map = { isEditMode: function () { return true; }, _docLayer: { _selectedPart: 3, _parts: 120 } };
for (var i = 0; i < 120; i++) {
  var f = document.createElement('div'); f.className = 'preview-frame';
  var img = document.createElement('img'); img.className = 'preview-img'; f.appendChild(img);
  cont.appendChild(f); pp._previewTiles.push(img);
}
if (CASE === 'up') cont.scrollTop = 8000;
pp._beginDrag(3, CASE !== 'one');
var samples = [], t0 = null;
function ev(y) { return { clientX: 100, clientY: y, preventDefault: function () {}, stopPropagation: function () {},
  dataTransfer: { types: ['application/x-cool-slide'] }, relatedTarget: document.body, target: document.body }; }
setTimeout(function () {
  var r = document.getElementById('panel').getBoundingClientRect(); // what the person sees
  r = { top: r.top, bottom: Math.min(r.bottom, cont.getBoundingClientRect().bottom) };
  pp._handleContainerDragOver(ev(CASE === 'up' ? r.top + 12 : r.bottom - 12)); // once; then it rests
  if (CASE === 'leave') {
    pp._handleContainerDragOver(ev(r.bottom - 4));
    pp._handleContainerDragLeave(ev(r.bottom + 30)); // out past the bottom, and rests there
  }
  t0 = performance.now();
  var tick = setInterval(function () {
    var s = pp._dragState;
    samples.push([Math.round(performance.now() - t0), cont.scrollTop, s ? s.insertIndex : null]);
    if (performance.now() - t0 > 3000) {
      clearInterval(tick);
      document.getElementById('out').textContent = 'RESULT ' + JSON.stringify(samples);
    }
  }, 16);
}, 300);
</script></body></html>"""


def run(tree, upstream, case, tmp):
    src = os.path.join(tree, "browser/src/control/Control.PartsPreview.js")
    css = open(os.path.join(tree, "browser/css/partsPreviewControl.css"), encoding="utf-8").read()
    script = src
    if upstream:
        script = os.path.join(tmp, "upstream.js")
        with open(script, "w") as f:
            f.write(subprocess.run(["git", "-C", tree, "show", "HEAD:browser/src/control/Control.PartsPreview.js"],
                                   capture_output=True, text=True, check=True).stdout)
    page = os.path.join(tmp, f"drag-{case}.html")
    with open(page, "w") as f:
        f.write(PAGE.replace("__CSS__", css).replace("__CASE__", case).replace("__SCRIPT__", "file://" + script))
    r = subprocess.run(["google-chrome", "--headless=new", "--disable-gpu", "--no-first-run", "--no-default-browser-check",
                        "--user-data-dir=" + os.path.join(tmp, "profile"), "--allow-file-access-from-files",
                        "--virtual-time-budget=8000", "--dump-dom", "file://" + page],
                       capture_output=True, text=True, timeout=120)
    m = re.search(r"RESULT (\[.*?\])</pre>", r.stdout, re.S)
    if not m:
        return None
    return json.loads(m.group(1))


def judge(samples):
    """Movement per 100 ms window from 0.5 s on: every window moves (no stop while the pointer
    rests), and no window moves more than twice the usual (no jumps)."""
    scroll = [s[1] for s in samples]
    windows = {}
    for (t, y, _) in samples:
        if t >= 500:
            windows.setdefault(t // 100, []).append(y)
    moves = [max(w) - min(w) for k, w in sorted(windows.items())][:-1]
    index = [s[2] for s in samples if s[2] is not None]
    up = scroll[-1] < scroll[0]
    back = sum(1 for a, b in zip(index, index[1:]) if (b > a if up else b < a))
    usual = sorted(moves)[len(moves) // 2] if moves else 0
    stops = sum(1 for m in moves if m == 0)
    return {"scrolled": abs(scroll[-1] - scroll[0]), "usual": usual, "largest": max(moves) if moves else 0,
            "stops": stops, "gap_back": back,
            "ok": abs(scroll[-1] - scroll[0]) > 1500 and back == 0 and stops == 0 and max(moves or [0]) <= 2 * usual + 2}


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    tree, upstream = os.path.abspath(sys.argv[1]), "--upstream" in sys.argv
    failed = 0
    with tempfile.TemporaryDirectory() as tmp:
        for case in CASES:
            samples = run(tree, upstream, case, tmp)
            if samples is None:
                print(f"{case}: no result from the page"); failed += 1; continue
            j = judge(samples)
            failed += not j["ok"]
            print(("ok   " if j["ok"] else "FAIL ") + f"{case}: scrolled {j['scrolled']} px in 3 s; per 100 ms "
                  f"{j['usual']} px (largest {j['largest']}), stopped in {j['stops']} of 25 windows; "
                  f"gap moved back {j['gap_back']}x")
    print(("upstream" if upstream else "laid") + f": {len(CASES) - failed}/{len(CASES)} as expected")
    sys.exit(1 if failed and not upstream else 0)


if __name__ == "__main__":
    main()
