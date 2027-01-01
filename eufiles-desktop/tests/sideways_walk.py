"""Two fingers pushed sideways on a touchpad, over the real eufiles (Jim, 2027-01-01: "sidescroll on eufiles and likely
other desktop doesnt register"). Run in the private desktop of drag_out_test.sh:
  scripts/gb :eufiles-desktop:createDistributable
  EUFILES=eufiles-desktop/build/compose/binaries/main/app/eufiles DROP_PY=$PWD/eufiles-desktop/tests/sideways_walk.py \\
      eufiles-desktop/tests/drag_out_test.sh <pictures' folder>
A folder stands open with a column dragged so wide that the list is wider than its window: a push to the right must show the columns further on, a
push to the left bring them back, and up and down go on as they did."""
import os, sys, time, subprocess
REPO = os.path.abspath(os.path.dirname(os.path.abspath(__file__)) + "/../..")
sys.path.insert(0, REPO + "/eumail/desktop/tests"); sys.dont_write_bytecode = True
import drop_desktop as T
from PIL import Image, ImageChops
HOME, OUT = os.environ["HOME"], "/tmp/out"


def push(dx, dy=0, n=20):
    for _ in range(n): T.hand(f"v.notify_scroll_continuous(t, {dx}, {dy}, C.ScrollSource.FINGER, C.ScrollFinishFlags.NONE)"); time.sleep(.012)
    time.sleep(.8)


def band(name, box):
    T.shot(name); return Image.open(f"{OUT}/{name}.png").convert("L").crop(box)


def moved(a, b): return sum(ImageChops.difference(a, b).histogram()[40:])


def main():
    T.shell("Main.overview.hide(); imports.gi.Gio.Settings.new('org.gnome.desktop.interface').set_boolean('enable-hot-corners', false); 1")
    deep = HOME + "/" + "/".join(f"A folder with a long name {i}" for i in range(1, 8)); os.makedirs(deep)
    for i in range(60): open(f"{deep}/Report {i:02}.txt", "w").write("made up\n")
    T.start("eufiles", "/tmp/eufiles/bin/eufiles", deep)
    if not T.until(lambda: T.window("eufiles"), 40): print("WRONG eufiles never opened"); return 1
    time.sleep(5); T.put("eufiles", 20, 180, 640, 780); time.sleep(1.5)
    x, y, w, h = T.window("eufiles")["at"]; bad = 0
    # (a window this narrow has the places over the files until a press beside them; GNOME's own notes come and go above it)
    # (the test desktop's own first press goes nowhere, drag_out.py: one on the empty bar is for that)
    T.click(x + w // 2, y + 18); time.sleep(.6); T.click(x + w // 2, y + 18); time.sleep(.6)
    T.click(x + w - 60, y + h - 200); time.sleep(1.5)
    # the Name column made 300 wider by its edge, as a person does: now the list is wider than its window
    T.drag((x + 244, y + 199), (x + 544, y + 199))
    def check(what, ok):
        nonlocal bad; print(("ok    " if ok else "WRONG ") + what, flush=True); bad += not ok
    way, files = (x + 10, y + 95, x + w - 10, y + 130), (x + 10, y + 190, x + w - 40, y + h - 40)
    T.move(x + w // 2, y + 400); time.sleep(.5); way0, files0 = band("1-opened", way), band("1-opened", files)
    time.sleep(1.5); check("nothing moves by itself", moved(way0, band("1b-still", way)) < 50 and moved(files0, band("1b-still", files)) < 50)
    # the list, its columns wider than the window
    push(15); f1 = band("2-list-right", files); check("over the files, a push to the right shows the columns further on", moved(files0, f1) > 2000)
    push(-15, n=40); f2 = band("3-list-back", files); check("and a push to the left brings them back", moved(files0, f2) < 400)
    # up and down is as it was
    T.move(x + w // 2, y + 400); time.sleep(.5); f3 = band("7-before-down", files); w3 = band("7-before-down", way)
    push(0, 15); f4 = band("8-down", files); w4 = band("8-down", way)
    check("a push down scrolls the files and leaves the way", moved(f3, f4) > 1500 and moved(w3, w4) < 200)
    subprocess.run(["pkill", "-f", "/tmp/eufiles/"]); print("ALL GOOD" if not bad else f"{bad} WRONG"); return bad


sys.exit(1 if main() else 0)
