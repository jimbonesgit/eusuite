"""Run by run.sh (EUT_PLAY=corners) inside its private desktop: every family window has the same four corners, and a full one none."""
import os, sys, time
sys.argv = ["x"]
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "tabs.py")).read()
exec(src[:src.index("\ndef inside(")])   # (check, shell, windows, until, shot: the same as the tabs' play)
import struct, subprocess, zlib


def start(app, *args):
    subprocess.Popen([f"{OPT}/{app}/bin/{app}", *args], stdout=open(f"{OUT}/{app}.log", "w"), stderr=subprocess.STDOUT, start_new_session=True)


def pixels(name):
    d = open(f"{OUT}/{name}.png", "rb").read(); i = 8; idat = b""
    while i < len(d):
        n, t = struct.unpack(">I4s", d[i:i + 8]); b = d[i + 8:i + 8 + n]; i += 12 + n
        if t == b"IHDR": w, h, _, kind = struct.unpack(">IIBB", b[:10])
        if t == b"IDAT": idat += b
    c = {2: 3, 6: 4}[kind]; raw = zlib.decompress(idat); row = w * c; out = []; prev = bytearray(row)
    for y in range(h):
        f = raw[y * (row + 1)]; cur = bytearray(raw[y * (row + 1) + 1:(y + 1) * (row + 1)])
        for x in range(row):
            a = cur[x - c] if x >= c else 0; u = prev[x]; ul = prev[x - c] if x >= c else 0
            if f == 1: cur[x] = (cur[x] + a) & 255
            elif f == 2: cur[x] = (cur[x] + u) & 255
            elif f == 3: cur[x] = (cur[x] + (a + u) // 2) & 255
            elif f == 4:
                p = a + u - ul; q = min((abs(p - a), 0, a), (abs(p - u), 1, u), (abs(p - ul), 2, ul))[2]; cur[x] = (cur[x] + q) & 255
        out.append(cur); prev = cur
    return lambda x, y: tuple(out[y][x * c:x * c + 3])


def corners(at, px):
    """For each corner, how far along its edge the window begins: 15 of radius begin about 9 px in; square is 0. (The ground is blue, its shadowed part too; no window's edge is.)"""
    x, y, w, h = at
    blue = lambda p: p[2] > p[0] + 25
    return [next((n for n in range(40) if not blue(px(cx + n * dx, cy))), 40) for cx, dx in ((x, 1), (x + w - 1, -1)) for cy in (y, y + h - 1)]


round_ = lambda c: 8 <= min(c) and max(c) <= 14 and max(c) - min(c) <= 4      # (a light window shows its faintest edge pixels sooner than a dark one)
shell("Main.overview.hide()"); time.sleep(2)     # (a session starts in the overview)
shot("0-ground"); ground = pixels("0-ground")(60, 900); print("the ground is", ground, flush=True)
for app in ["euhome", "eusync", "eumeter"]:
    start(app)
    got = until(lambda: next((w for w in windows() if w["app"] == app and w["seen"]), None), 60)
    if not check(f"{app} has a window", got, windows()): continue
    time.sleep(4)
    move = "global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() === %d).forEach(w => { w.%s; w.raise(); })"
    shell(move % (got["pid"], "move_resize_frame(true, 200, 150, 1000, 640)")); time.sleep(2)
    at = next(w["at"] for w in windows() if w["pid"] == got["pid"] and w["seen"]); shot(f"corner-{app}")
    c = corners(at, pixels(f"corner-{app}"))
    check(f"{app}: all four corners are round, and alike", round_(c), (at, c))
    shell(move % (got["pid"], "maximize()")); time.sleep(2); shot(f"full-{app}")
    f = next(w["at"] for w in windows() if w["pid"] == got["pid"] and w["seen"]); px = pixels(f"full-{app}")
    cut = [px(f[0] + 1, f[1] + 1) == ground, px(f[0] + f[2] - 2, f[1] + f[3] - 2) == ground]
    check(f"{app}: filling the screen it has square corners", not any(cut), (f, cut))
    shell(move % (got["pid"], "unmaximize()")); time.sleep(1.5); shot(f"back-{app}")
    at = next(w["at"] for w in windows() if w["pid"] == got["pid"] and w["seen"]); c = corners(at, pixels(f"back-{app}"))
    check(f"{app}: and round again after", round_(c), (at, c))
    shell("global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() === %d).forEach(w => w.minimize())" % got["pid"]); time.sleep(1)
print(open(f"{OUT}/shell.log").read()[-1500:] if bad else "", flush=True)
sys.exit(1 if bad else 0)
