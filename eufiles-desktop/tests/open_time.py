"""Run by open_time_test.sh inside its private desktop: each copy of eufiles under /tmp/app is asked for a folder the
ways it really is, and the time to the folder's rows is measured. Written to /tmp/out/times.json and said as a table."""
import ctypes, glob, json, os, select, statistics, struct, subprocess, sys, threading, time, zlib

HOME, OUT, RUNS = os.environ["HOME"], "/tmp/out", int(os.environ.get("RUNS", "5"))
assert not os.path.exists(HOME + "/eumeter"), "this home must be the empty one"


def shell(js):
    r = subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell", "--object-path", "/org/gnome/Shell", "--method", "org.gnome.Shell.Eval", js], capture_output=True, text=True).stdout.strip()
    i = r.find("'")
    if not r.startswith("(true"): print("shell:", r[:400]); return None
    return json.loads(r[i + 1:r.rfind("'")].replace("\\\\", "\\").replace("\\'", "'") or "null")


def png(n):
    """A small real picture (the thumbnails are really made)."""
    w = h = 64
    raw = b"".join(b"\x00" + bytes(v for x in range(w) for v in ((x * n) % 256, (y * 3) % 256, (x + y + n) % 256)) for y in range(h))
    def chunk(k, d): return struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


def lay(folder, files):
    """A Downloads as they are: thousands of files of the usual kinds, some pictures, some folders with things in them."""
    os.makedirs(folder)
    kinds = ["pdf", "pdf", "pdf", "docx", "xlsx", "zip", "jpg", "txt", "csv", "deb", "pptx", "mp4", "epub", "html"]
    for i in range(files):
        k = kinds[i % len(kinds)]
        with open(f"{folder}/Made up file {i:04d} of a download.{k}", "wb") as f: f.write(b"made up\n" * (1 + i % 40))
    for i in range(150):
        with open(f"{folder}/Picture {i:03d}.png", "wb") as f: f.write(png(i + 1))
    for i in range(40):
        os.makedirs(f"{folder}/A folder {i:02d}")
        for j in range(i % 7): open(f"{folder}/A folder {i:02d}/inside {j}.txt", "w").write("x")


class Read:
    """When a folder is next read by any program: the one moment that a copy which says none still shows (the installed
    one of before), and so what the two are compared by."""
    libc = ctypes.CDLL("libc.so.6", use_errno=True)

    def __init__(self, folder):
        self.at, self.fd = None, Read.libc.inotify_init1(0)
        Read.libc.inotify_add_watch(self.fd, folder.encode(), 0x20)  # IN_OPEN
        threading.Thread(target=self.run, daemon=True).start()

    def run(self):
        end = time.time() + 30
        while self.at is None and time.time() < end:
            if not select.select([self.fd], [], [], 1)[0]: continue
            now, data, i = time.time() * 1000, os.read(self.fd, 65536), 0
            while i + 16 <= len(data):
                _, mask, _, n = struct.unpack_from("iIII", data, i); i += 16 + n
                if n == 0 and mask & 0x40000000: self.at = now  # the folder itself, not a file in it
        os.close(self.fd)

    def since(self, t0, seconds=6):
        end = time.time() + seconds
        while self.at is None and time.time() < end: time.sleep(.01)
        return None if self.at is None else self.at - t0


def marks(path):
    out = {}
    try:
        for l in open(path):
            t, name = l.rstrip("\n").split("\t", 1); out.setdefault(name, int(t))
    except OSError: pass
    return out


def wait_mark(path, name, seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        m = marks(path)
        if name in m: return m
        time.sleep(.01)
    return marks(path)


FIRST = ("{ const G = imports.gi.GLib; global._euFirst = 0; if (!global._euHook) { global._euHook = global.display.connect('window-created', (d, w) => { "
         "const a = w.get_compositor_private(); if (a && w.get_window_type() === 0) a.connect('first-frame', () => { if (!global._euFirst) global._euFirst = G.get_real_time(); }); }); } 1 }")


def first_frame(seconds=40):
    """When the compositor drew the first normal window made since FIRST was run (ms since 1970), or None."""
    end = time.time() + seconds
    while time.time() < end:
        v = shell("global._euFirst")
        if v: return v / 1000
        time.sleep(.05)
    return None


def stop(app):
    subprocess.run(["pkill", "-f", app + "/"]); end = time.time() + 10
    while time.time() < end and subprocess.run(["pgrep", "-f", app + "/"], capture_output=True).returncode == 0: time.sleep(.1)
    time.sleep(.5)


def bus_env(**kv):
    args = ",".join(f"'{k}': '{v}'" for k, v in kv.items())
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/org/freedesktop/DBus", "--method", "org.freedesktop.DBus.UpdateActivationEnvironment", "{" + args + "}"], capture_output=True)


def show_items(uri):
    subprocess.Popen(["gdbus", "call", "--session", "--dest", "org.freedesktop.FileManager1", "--object-path", "/org/freedesktop/FileManager1", "--method", "org.freedesktop.FileManager1.ShowItems", f"['{uri}']", ""], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def measure(app, name):
    exe = app + "/bin/eufiles"; res = {}
    # "by its command" is what the menu's entry and xdg-open run: the small launcher where the package has one (eu-open)
    cmd = app + "/bin/eufiles-open" if os.path.exists(app + "/bin/eufiles-open") else exe
    env = dict(os.environ)
    def one(kind, i, go, folder, reveal=None, keep=False):
        mk = f"{OUT}/marks-{name}-{kind}-{i}.txt"
        if os.path.exists(mk): os.unlink(mk)
        shell(FIRST); seen = Read(folder); t0 = time.time() * 1000
        go(mk)
        m = wait_mark(mk, "rows " + folder, 6) if marked[0] is not False else {}
        if marked[0] is None: marked[0] = bool(m)
        row = {"folder read": seen.since(t0)}
        if not kind.startswith("warm"):
            ff = first_frame(); row["window drawn"] = None if ff is None else ff - t0
        if m:
            if reveal: m = wait_mark(mk, "revealed " + reveal, 6)
            row["rows"] = m.get("rows " + folder, 0) - t0 if ("rows " + folder) in m else None
            if reveal: row["file shown"] = m["revealed " + reveal] - t0 if ("revealed " + reveal) in m else None
            for k in ("main", "ready", "window", "library", "manager"):
                if k in m: row["· " + k] = m[k] - t0
            for k in ("asked", "listed"):
                if (k + " " + folder) in m: row["· " + k] = m[k + " " + folder] - t0
        else: time.sleep(1.5)
        res.setdefault(kind, []).append(row)
        if not keep: stop(app)
    marked = [None]
    dl, other, third = HOME + "/Downloads", HOME + "/Documents/Papers", HOME + "/Pictures/Scans"
    pick = dl + "/Made up file 2400 of a download.pdf"
    # the bus starts eufiles for a call, as on a computer where it stands in GNOME Files' place
    os.makedirs(HOME + "/.config/eufiles", exist_ok=True); os.makedirs(HOME + "/.local/share/dbus-1/services", exist_ok=True)
    open(HOME + "/.config/eufiles/system-role.json", "w").write('{"on": true, "before": ""}')
    open(HOME + "/.local/share/dbus-1/services/org.freedesktop.FileManager1.service", "w").write(f"[D-BUS Service]\nName=org.freedesktop.FileManager1\nExec={exe} --file-manager1\n")
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.freedesktop.DBus", "--object-path", "/org/freedesktop/DBus", "--method", "org.freedesktop.DBus.ReloadConfig"], capture_output=True)
    # one start that is not counted: the settings are made, and (as on a computer in use) tabs were left open last time
    p = subprocess.Popen([exe, other], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(8)
    subprocess.Popen([exe, third], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).wait(); time.sleep(3); stop(app)
    for i in range(RUNS):
        one("cold, by its command", i, lambda mk: subprocess.Popen([cmd, dl], env=dict(env, EUFILES_MARKS=mk), stdout=open(f"{OUT}/{name}.log", "a"), stderr=subprocess.STDOUT), dl)
    for i in range(RUNS):
        one("cold, Show in folder", i, lambda mk: (bus_env(EUFILES_MARKS=mk), show_items("file://" + pick.replace(" ", "%20"))), dl, reveal=pick)
    # warm: a window is open on another folder
    mk0 = f"{OUT}/marks-{name}-warm.txt"
    if os.path.exists(mk0): os.unlink(mk0)
    subprocess.Popen([exe, other], env=dict(env, EUFILES_MARKS=mk0), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(8)
    for i in range(RUNS):
        d = f"{HOME}/Warm/by command {i}"; lay_small(d)
        seen = Read(d); t0 = time.time() * 1000
        subprocess.Popen([cmd, d], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        m = wait_mark(mk0, "rows " + d, 8) if marked[0] else {}
        res.setdefault("warm, by its command", []).append(dict({"folder read": seen.since(t0)}, **({"rows": m["rows " + d] - t0} if ("rows " + d) in m else {}))); time.sleep(1.5)
    for i in range(RUNS):
        d = f"{HOME}/Warm/by the bus {i}"; lay_small(d); f = d + "/file 150.txt"
        seen = Read(d); t0 = time.time() * 1000
        show_items("file://" + f.replace(" ", "%20"))
        m = wait_mark(mk0, "revealed " + f, 8) if marked[0] else {}
        res.setdefault("warm, Show in folder", []).append(dict({"folder read": seen.since(t0)}, **({"rows": m.get("rows " + d, 0) - t0, "file shown": m["revealed " + f] - t0} if ("revealed " + f) in m else {}))); time.sleep(1.5)
    # what a eufiles that stays costs: the memory of the one that has been open through the above
    for pid in subprocess.run(["pgrep", "-f", app + "/"], capture_output=True, text=True).stdout.split():
        try: kb = int(next(l for l in open(f"/proc/{pid}/status") if l.startswith("VmRSS")).split()[1])
        except (OSError, StopIteration): continue
        res.setdefault("memory of the one running, MB", []).append({"resident": kb / 1024})
    stop(app)
    return res


def lay_small(d):
    os.makedirs(d)
    for j in range(300): open(f"{d}/file {j:03d}.txt", "w").write("x")


def main():
    shell("Main.overview.hide(); 1")
    lay(HOME + "/Downloads", 3000); lay(HOME + "/Documents/Papers", 200); lay(HOME + "/Pictures/Scans", 200)
    allr = {}
    for app in sorted(glob.glob("/tmp/app/*")):
        name = os.path.basename(app); print("==", name, flush=True)
        r = measure(app, name); allr[name] = r
        for kind, rows in r.items():
            keys = []
            for row in rows:
                for k in row:
                    if k not in keys: keys.append(k)
            said = []
            for k in keys:
                v = [row[k] for row in rows if row.get(k) is not None]
                if v: said.append(f"{k} {statistics.median(v):.0f}" + ("" if "MB" in kind else " ms") + (f" ({min(v):.0f}–{max(v):.0f})" if not k.startswith("·") else ""))
            print(f"  {kind}: " + "; ".join(said), flush=True)
        # the settings and the open tabs of this copy are not the next one's
        subprocess.run(["rm", "-rf", HOME + "/.config/eufiles", HOME + "/Warm"])
    json.dump(allr, open(OUT + "/times.json", "w"), indent=1)
    return 0


if __name__ == "__main__": sys.exit(main())
