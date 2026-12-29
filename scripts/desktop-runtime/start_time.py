"""Run by start-time.sh inside its private desktop: each copy of an app under /tmp/opt/<name>/<app> is started as a
person starts it, on made-up things of a lived-in size, and the desktop itself says when its window was made, when it
was first drawn, when it was uncovered (eu-desk WindowMemory keeps a new window see-through until its first frame
stands) and when the screen stood still. Written to /tmp/out/times.json and said as a table.

The made-up things: eufiles opens a folder of 2,000 files; euview a picture and a PDF of 20 pages; eusafe a vault of
300 logins (EU_VAULT: a home's .config/eusafe and .local/share/eusafe, as eusafe-desktop's SafeTrayTest
`aMadeUpVaultOfThreeHundred` writes it with EU_PLAY_BIG=1), unlocked by typing; eumeter a record of 12,000 entries
(EU_RECORD: the folder desktop's TabSpeedHarnessTest `aMadeUpRecordForThePlay` writes with EU_PLAY_BIG=1). Several
copies of one app take turns, start by start."""
import glob, json, os, statistics, struct, subprocess, sys, threading, time, zlib

HOME, OUT, RUNS = os.environ["HOME"], "/tmp/out", int(os.environ.get("RUNS", "5"))
RUN = os.environ["XDG_RUNTIME_DIR"]
assert not os.path.exists(HOME + "/eumeter"), "this home must be the empty one"
PASS = "madeup4821play"


def shell(js):
    r = subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell", "--object-path", "/org/gnome/Shell", "--method", "org.gnome.Shell.Eval", js], capture_output=True, text=True).stdout.strip()
    i = r.find("'")
    if not r.startswith("(true"): print("shell:", r[:300], file=sys.stderr); return None
    return json.loads(r[i + 1:r.rfind("'")].replace("\\\\", "\\").replace("\\'", "'") or "null")


# every normal window's life, by the desktop's own clock (ms since 1970): made, first drawn, each later drawing, the keyboard
HOOK = """global.euLog = []; if (!global.euHook) { const G = imports.gi.GLib; const say = (what) => { if (global.euLog.length < 20000) global.euLog.push([G.get_real_time() / 1000, what]); };
global.euHook = global.display.connect('window-created', (d, w) => { if (w.get_window_type() !== 0) return; say('made'); const a = w.get_compositor_private();
if (a) { a.connect('first-frame', () => say('frame')); a.connect('damaged', () => say('drawn')); }
const at = () => { const r = w.get_frame_rect(); say(`at ${r.x},${r.y} ${r.width}x${r.height}`); }; at(); w.connect('size-changed', at); w.connect('position-changed', at); });
global.display.connect('notify::focus-window', () => { if (global.display.focus_window) say('keyboard'); }); } 1""".replace("\n", " ")
# EU_LOOK=1: what the screen showed, a picture every 16 ms or so, from the window made on (a dense screen's are four times
# as large: fewer of them, or they fill the memory this is given)
LOOK = """global.euPics = []; (async () => { const G = imports.gi.GLib, Sh = imports.gi.Shell; const end = G.get_monotonic_time() + 6e6; let from = 0;
while (G.get_monotonic_time() < end && global.euPics.length < (global.stage.width * global.stage.height > 2e6 || imports.gi.St.ThemeContext.get_for_stage(global.stage).scale_factor > 1 || global.display.get_monitor_scale(0) > 1 ? 30 : 90) && (!from || G.get_monotonic_time() < from + 2.5e6)) {
if (!global.euLog.some(l => l[1] === 'made')) { await new Promise(r => G.timeout_add(0, 5, () => { r(); return false; })); continue; }
from ||= G.get_monotonic_time(); const t = G.get_real_time() / 1000; const [c, s] = await new Sh.Screenshot().screenshot_stage_to_content(); global.euPics.push([t, c.get_texture(), s]); await new Promise(r => G.timeout_add(0, 14, () => { r(); return false; })); }
for (const [t, x, s] of global.euPics) { const st = imports.gi.Gio.File.new_for_path(`/tmp/out/look/${global.euTag}/${Math.round(t)}.png`).replace(null, false, 0, null);
await Sh.Screenshot.composite_to_stream(x, 0, 0, -1, -1, s, null, 0, 0, 1, st); st.close(null); } global.euPics = 'done'; imports.system.gc(); })().catch(e => { global.euPics = 'done'; global.euWhy = `${e}`; }); 1""".replace("\n", " ")
log = lambda: shell("global.euLog") or []
now = lambda: time.time() * 1000


def shot(name):
    subprocess.run(["gdbus", "call", "--session", "--dest", "org.gnome.Shell.Screenshot", "--object-path", "/org/gnome/Shell/Screenshot", "--method", "org.gnome.Shell.Screenshot.Screenshot", "false", "false", f"{OUT}/{name}.png"], capture_output=True)


def keys(codes, gap=0.03):
    shell("global.euKeys ??= global.stage.context.get_backend().get_default_seat().create_virtual_device(1); 1")
    for k in codes:
        shell(f"for (const d of [1, 0]) global.euKeys.notify_keyval(imports.gi.GLib.get_monotonic_time(), {k}, d)"); time.sleep(gap)


def chord(mod, key):
    """A key with one held (Ctrl+1); when it went down, by the desktop's clock."""
    return shell(f"(() => {{ const G = imports.gi.GLib, k = global.euKeys; k.notify_keyval(G.get_monotonic_time(), {mod}, 1); const t = G.get_real_time() / 1000; k.notify_keyval(G.get_monotonic_time(), {key}, 1); k.notify_keyval(G.get_monotonic_time(), {key}, 0); k.notify_keyval(G.get_monotonic_time(), {mod}, 0); return t; }})()")


class Uncovered:
    """When the app's window lost the see-through it is made with (the X property eu-desk sets), looked for every 3 ms."""
    def __init__(self):
        from Xlib import display
        self.d = display.Display(); self.root = self.d.screen().root
        self.list, self.op = self.d.intern_atom("_NET_CLIENT_LIST"), self.d.intern_atom("_NET_WM_WINDOW_OPACITY")
        self.before = set(self.clients()); self.at = self.mapped = None; self.veiled = False
        threading.Thread(target=self.run, daemon=True).start()

    def clients(self):
        p = self.root.get_full_property(self.list, 0)
        return list(p.value) if p else []

    def run(self):
        end = time.time() + 40
        while self.at is None and time.time() < end:
            try:
                for w in self.clients():
                    if w in self.before: continue
                    if self.mapped is None: self.mapped = now()
                    if self.d.create_resource_object("window", w).get_full_property(self.op, 0) is None: self.at = now(); break
                    self.veiled = True
            except Exception: pass
            time.sleep(.003)


def still(since, quiet=600, most=20):
    """The last drawing before the screen stood still for [quiet] ms (a caret's blink is one drawing every half second
    and does not count as movement), in ms since 1970; and how many drawings there were until then."""
    end = time.time() + most
    while time.time() < end:
        time.sleep(.25)
        d = [t for t, w in log() if w == "drawn" and t >= since]
        if not d: continue
        # a lone drawing with nothing within 120 ms either side is a blink
        busy = [t for i, t in enumerate(d) if (i > 0 and t - d[i - 1] < 120) or (i + 1 < len(d) and d[i + 1] - t < 120)]
        last = busy[-1] if busy else d[0]
        if now() - last > quiet: return last, len([t for t in d if t <= last])
    return None, 0


def cpu(pid):
    try: return sum(map(int, open(f"/proc/{pid}/stat").read().rsplit(")", 1)[1].split()[11:13])) / os.sysconf("SC_CLK_TCK")
    except OSError: return None


def busy():
    """Every processor's work so far, in seconds (the whole computer's: a start beside other work is no verdict)."""
    v = list(map(int, open("/proc/stat").readline().split()[1:9])); return (sum(v) - v[3] - v[4]) / os.sysconf("SC_CLK_TCK")


def works():
    """Each program's processor seconds so far, by pid (with its name): who the others at work are."""
    got = {}
    for p in filter(str.isdigit, os.listdir("/proc")):
        try: name, rest = open(f"/proc/{p}/stat").read().split("(", 1)[1].rsplit(")", 1); got[int(p)] = (name, sum(map(int, rest.split()[11:13])) / os.sysconf("SC_CLK_TCK"))
        except (OSError, ValueError, IndexError): pass
    return got


def stop(app):
    subprocess.run(["pkill", "-f", f"/{app}/bin/{app}"]); end = time.time() + 10
    while time.time() < end and subprocess.run(["pgrep", "-f", f"/{app}/bin/{app}"], capture_output=True).returncode == 0: time.sleep(.1)
    subprocess.run(["pkill", "-9", "-f", f"/{app}/bin/{app}"]); time.sleep(.7)


def png(w, h, n=7):
    raw = b"".join(b"\x00" + bytes(v for x in range(w) for v in ((x * n) % 256, (y * 3) % 256, (x + y + n) % 256)) for y in range(h))
    def chunk(k, d): return struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


def pdf(pages):
    """A small real PDF: [pages] pages of made-up lines."""
    objs = ["<< /Type /Catalog /Pages 2 0 R >>", None, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
    kids = []
    for p in range(pages):
        text = "BT /F1 12 Tf 72 760 Td 14 TL " + " ".join(f"(Made-up line {i} of page {p + 1}, nothing of anybody's.) '" for i in range(45)) + " ET"
        objs.append(f"<< /Length {len(text)} >>\nstream\n{text}\nendstream"); objs.append(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents {len(objs)} 0 R /Resources << /Font << /F1 3 0 R >> >> >>"); kids.append(f"{len(objs)} 0 R")
    objs[1] = f"<< /Type /Pages /Kids [{' '.join(kids)}] /Count {pages} >>"
    out, at = b"%PDF-1.4\n", []
    for i, o in enumerate(objs): at.append(len(out)); out += f"{i + 1} 0 obj\n{o}\nendobj\n".encode()
    x = len(out); out += f"xref\n0 {len(objs) + 1}\n0000000000 65535 f \n".encode() + b"".join(f"{a:010d} 00000 n \n".encode() for a in at)
    return out + f"trailer\n<< /Size {len(objs) + 1} /Root 1 0 R >>\nstartxref\n{x}\n%%EOF\n".encode()


def lay():
    d = HOME + "/Made-up papers"; os.makedirs(d)
    kinds = ["pdf", "pdf", "pdf", "docx", "xlsx", "zip", "jpg", "txt", "csv", "deb", "pptx", "mp4", "epub", "html"]
    for i in range(1900):
        with open(f"{d}/Made up file {i:04d} of a folder.{kinds[i % len(kinds)]}", "wb") as f: f.write(b"made up\n" * (1 + i % 40))
    for i in range(70): open(f"{d}/Picture {i:03d}.png", "wb").write(png(64, 64, i + 1))
    for i in range(30): os.makedirs(f"{d}/A folder {i:02d}")
    open(HOME + "/made-up picture.png", "wb").write(png(1600, 1200)); open(HOME + "/made-up paper.pdf", "wb").write(pdf(20))
    if os.path.isdir("/tmp/in/EU_VAULT"):
        for p in (".config", ".local/share"): os.makedirs(f"{HOME}/{p}", exist_ok=True); subprocess.run(["cp", "-r", f"/tmp/in/EU_VAULT/{p}/eusafe", f"{HOME}/{p}/eusafe"], check=True)
    if os.path.isdir("/tmp/in/EU_RECORD"):
        subprocess.run(["cp", "-r", "/tmp/in/EU_RECORD", HOME + "/made-up record"], check=True); os.makedirs(HOME + "/.config/eumeter", exist_ok=True)
        open(HOME + "/.config/eumeter/desktop.properties", "w").write(f"folder={HOME}/made-up record\nwriterId=desk-1\nlaunchEusync=false\n")


# what each app is started on, and what is done once it stands (returns more times for the row)
def after_eusafe(row, t0, app, said):
    """The passphrase typed into the locked page; from Enter to the vault open (eusafe's own word, EUSAFE_STEPS) and to
    the list of logins standing still."""
    time.sleep(1.0); keys([ord(c) for c in PASS]); time.sleep(.3)
    ent = shell("(() => { const G = imports.gi.GLib; const t = G.get_real_time() / 1000; for (const d of [1, 0]) global.euKeys.notify_keyval(G.get_monotonic_time(), 0xff0d, d); return t; })()")
    end = time.time() + 20; opened = None
    while opened is None and time.time() < end:
        time.sleep(.05)
        opened = next((float(l.split(" ", 2)[1]) for l in open(said, errors="replace") if l.startswith("step ") and l.rstrip().endswith("page Open") and float(l.split(" ", 2)[1]) >= ent), None)
    if opened is None: return
    last, n = still(opened - 50)
    row["Enter to the vault open"] = opened - ent; row["Enter to the list still"] = None if last is None else max(last, opened) - ent


CASES = {
    "eufiles": [("a folder of 2,000", [HOME + "/Made-up papers"], None)],
    "euview": [("a picture", [HOME + "/made-up picture.png"], None), ("a PDF of 20 pages", [HOME + "/made-up paper.pdf"], None)],
    "eusafe": [("a vault of 300, locked", [], after_eusafe)],
    # (its Home never stands still: the Pulse button glows; "drawn again after a pause" is Home after the light first page)
    "eumeter": [("a record of 12,000 entries", [], None)],
}


def rest(row, pid, secs):
    """EU_REST: what the window costs while nobody touches it, in front and then put away: the app's and this desktop's own
    processor time (percent of one processor), and drawings a second."""
    me = int(subprocess.run(["pgrep", "-o", "-x", "gnome-shell"], capture_output=True, text=True).stdout)
    for what, js in (("in front", "1"), ("put away", "(() => { for (const a of global.get_window_actors()) if (a.meta_window.get_window_type() === 0) a.meta_window.minimize(); return 1; })()")):
        shell(js); time.sleep(4); shell("global.euLog = []; 1"); a, g, t = cpu(pid), cpu(me), time.time(); time.sleep(secs)
        took = time.time() - t; a, g = cpu(pid) - a, cpu(me) - g
        row[f"{what}: app %"], row[f"{what}: desktop %"] = 100 * a / took, 100 * g / took
        row[f"{what}: drawings a second"] = len([1 for t, w in log() if w == "drawn"]) / took


def one(exe, app, args, after, tag, env=None):
    shell(HOOK); shell("global.euLog = []; 1"); seen = Uncovered(); mk = f"{OUT}/marks-{tag}.txt"
    if os.path.exists(mk): os.unlink(mk)
    if os.environ.get("EU_LOOK"): os.makedirs(f"{OUT}/look/{tag}", exist_ok=True); shell(f"global.euTag = {json.dumps(tag)}; 1"); shell(LOOK)
    t0 = now(); b0 = busy(); w0 = works()
    p = subprocess.Popen([exe] + args, env=dict(os.environ, EUFILES_MARKS=mk, EUSAFE_STEPS="1", **(env or {})), stdout=open(f"{OUT}/{tag}.log", "w"), stderr=subprocess.STDOUT)
    # EU_STACKS=1: what the app's threads are doing, asked every 15 ms of the first four seconds (into its .log; its times are no figures)
    if os.environ.get("EU_STACKS"):
        def ask():
            while time.time() * 1000 < t0 + 4000 and p.poll() is None:
                if time.time() * 1000 > t0 + 300: p.send_signal(3)
                time.sleep(.015)
        threading.Thread(target=ask, daemon=True).start()
    # (two seconds of quiet: eumeter draws a first light page, reads the record and only then draws Home; with less,
    # the light page was taken for the end)
    last, n = still(t0, quiet=2000, most=8)
    # (a window may stay see-through well after its picture is ready: waited for, since that is when a person sees it)
    end = time.time() + 5
    while seen.at is None and seen.mapped is not None and time.time() < end: time.sleep(.02)
    e = log(); first = lambda what: next((t - t0 for t, w in e if w == what), None)
    row = {"window made": first("made"), "first drawn": first("frame"), "uncovered": None if seen.at is None else seen.at - t0,
           "screen still": None if last is None else last - t0, "drawings": n, "processor s": cpu(p.pid)}
    # what the rest of the computer did meanwhile, in processors (this desktop's own drawing is in it: about 0.3)
    if row["processor s"] is not None: row["others at work"] = (busy() - b0 - row["processor s"]) / max(0.1, (now() - t0) / 1000)
    # shown to the person: drawn AND uncovered (a window with no see-through is shown when first drawn)
    w1 = works(); took = sorted(((w1[k][1] - w0.get(k, ("", 0))[1], w1[k][0]) for k in w1 if k != p.pid), reverse=True)[:4]
    row["the others"] = [f"{n} {s:.1f} s" for s, n in took if s >= 0.1]
    if os.environ.get("EU_LOOK"):
        end = time.time() + 60
        while time.time() < end and shell("global.euPics === 'done'") is not True: time.sleep(.2)
        for f in os.listdir(f"{OUT}/look/{tag}"): os.rename(f"{OUT}/look/{tag}/{f}", f"{OUT}/look/{tag}/{int(f[:-4]) - round(t0):05d}.png")
        if shell("global.euWhy ?? null"): print("look:", shell("global.euWhy"))
    # where the window stood, each change of it; and the changes AFTER it could be seen, of which there may be none
    row["places"] = [(round(t - t0), w[3:]) for t, w in e if w.startswith("at ")]
    row["changed when seen"] = len({w for t, w in row["places"] if row["uncovered"] is not None and t > row["uncovered"]} - {[w for t, w in row["places"] if t <= (row["uncovered"] or 1e9)][-1]}) if row["places"] else 0
    # each drawing's moment (in the file, not the table): what was on the window before it was uncovered
    row["drawn at"] = [round(t - t0) for t, w in e if w == "drawn"][:40]
    # drawn again after a pause of 400 ms or more: what came once something was read (eumeter's Home after its light page)
    d = [t - t0 for t, w in e if w == "drawn"]; gaps = [(d[i + 1] - d[i], d[i + 1]) for i in range(len(d) - 1) if d[i + 1] - d[i] >= 400]
    if gaps: row["drawn again after a pause"] = max(gaps)[1]
    if row["first drawn"] is not None: row["shown"] = max(row["first drawn"], row["uncovered"] or 0) if seen.veiled else row["first drawn"]
    try:
        for l in open(mk):
            t, name = l.rstrip("\n").split("\t", 1)
            for k in ("main", "window", "manager", "rows "):
                if name.startswith(k): row.setdefault("· " + k.strip(), int(t) - t0)
    except OSError: pass
    if os.environ.get("EU_REST") and row["processor s"] is not None: rest(row, p.pid, float(os.environ["EU_REST"]))
    if after and last is not None: after(row, t0, app, f"{OUT}/{tag}.log")
    return row, p


def main():
    shell("Main.overview.hide(); 1"); lay()
    # (the first key of a keyboard made new is lost in the desktop itself: a Shift now, so that no letter is it)
    keys([0xffe1]); time.sleep(.5)
    allr = {}; only = os.environ.get("ST_ONLY", "").split(); apps = {}
    for d in sorted(glob.glob("/tmp/opt/*/*")):
        name, app = d.split("/")[3], d.split("/")[4]
        if not only or app in only or name in only: apps.setdefault(app, []).append((name, f"{d}/bin/{app}"))
    for app, copies in apps.items():
        for case, args, after in CASES.get(app, [("nothing named", [], None)]):
            tag = lambda name: f"{name}-{app}-{case.split()[1] if len(case.split()) > 1 else case}".replace(",", "")
            # starts of each that are not counted: the settings are made, the files are in memory
            first = {}
            for name, exe in copies:
                first[name], p = one(exe, app, args, None, tag(name) + "-0"); time.sleep(1.5); shot(tag(name) + "-first")
                # moved as a person moves it (EU_MAX=1: and made as large as the screen): the counted starts open it where it
                # was left, and one more start that is not counted lets it learn its title bar, as every start in use has
                shell("(() => { const w = global.display.focus_window ?? global.get_window_actors().map(a => a.meta_window).find(w => w.get_window_type() === 0); if (!w) return 0; w.move_frame(true, 210, 90); if (%s) imports.gi.GLib.timeout_add(0, 900, () => { w.set_maximize_flags ? w.set_maximize_flags(3) : 0; w.maximize(3); return false; }); return 1; })()" % ("true" if os.environ.get("EU_MAX") else "false"))
                time.sleep(2.5); stop(app)
                one(exe, app, args, None, tag(name) + "-00"); time.sleep(1); stop(app)
            # THE COPIES TAKE TURNS, start by start: what else the computer does meanwhile falls on all of them alike
            rows = {name: [] for name, exe in copies}
            for i in range(RUNS):
                for name, exe in copies:
                    # (a copy started only to write something, a class archive or where its time goes, is measured once)
                    if i > 0 and name.endswith(("-dump", "-s")): continue
                    row, p = one(exe, app, args, after, f"{tag(name)}-{i + 1}"); rows[name].append(row)
                    if i == 0: time.sleep(.5); shot(tag(name))
                    stop(app)
            if os.environ.get("EU_DETAIL"):
                for name, exe in copies:
                    one(exe, app, args, None, tag(name) + "-detail", {"JAVA_TOOL_OPTIONS": f"-Xlog:class+load:file={OUT}/classes-{tag(name)}.txt:uptime"}); stop(app)
            for name, exe in copies:
                keysof = []
                for r in rows[name]:
                    for k in r:
                        if k not in keysof: keysof.append(k)
                keysof = [k for k in keysof if k not in ("drawn at", "the others", "places")]
                mid = {k: statistics.median([r[k] for r in rows[name] if r.get(k) is not None]) for k in keysof if any(r.get(k) is not None for r in rows[name])}
                allr[f"{name} {app}: {case}"] = {"middle": mid, "first start": first[name], "runs": rows[name]}
                print(f"{name:10} {app:8} {case:28} " + "; ".join(f"{k} {v:.0f}" if k not in ("processor s", "others at work") else f"{k} {v:.1f}" for k, v in mid.items()), flush=True)
            json.dump(allr, open(f"{OUT}/times.json", "w"), indent=1)

main()
