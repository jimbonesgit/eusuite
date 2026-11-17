#!/usr/bin/env python3
"""eubrowser options — every eubrowser switch in one window (Jim,
2026-11-13: "custom is king, and familiar to Firefox users is the starting
point").

eubrowser starts as Firefox. Whatever goes beyond that is a SWITCH the
person turns on here, never something turned on for them. The switches
are the list in layer/options.json; each one is ordinary Firefox settings,
so everything here can also be changed in Firefox's own Settings, and this
window always shows what is really set (it reads the profile), not what it
last wrote.

    eubrowser_options.py          the window (app menu › "eubrowser options…")
    eubrowser_options.py --emit   print the changes waiting to be applied (the launcher)

How a change lands: turning a switch ON writes its settings as the
person's own choice; OFF clears them back to the default. Firefox only
takes settings from outside at start-up, so the change waits in
<eubrowser home>/options-pending.json and the launcher hands it to
eubrowser.cfg at the next start (a moment later if eubrowser is closed;
otherwise the window says so).

The window is the desktop's own (zenity / kdialog).
Testing hooks: EUBROWSER_HOME; EUBROWSER_ANSWER="key,key" = the switches
left on when OK is pressed ("close" = window closed), no window shown.
"""
import json, os, re, shutil, subprocess, sys

HOME = os.path.expanduser("~")
APP = os.environ.get("EUBROWSER_HOME") or os.path.join(HOME, ".local", "share", "eubrowser")
PROFILE = os.path.join(APP, "profile")
LIST = os.path.join(APP, "layer", "options.json")
PENDING = os.path.join(APP, "options-pending.json")


def options():
    with open(LIST, encoding="utf-8") as f: return json.load(f)["options"]

def user_prefs():
    """What the person has set, straight from the profile: {name: value}."""
    out = {}
    try:
        with open(os.path.join(PROFILE, "prefs.js"), encoding="utf-8") as f:
            for m in re.finditer(r'^user_pref\("((?:[^"\\]|\\.)+)",\s*(.*)\);\s*$', f.read(), re.M):
                try: out[m.group(1)] = json.loads(m.group(2))
                except ValueError: pass
    except OSError: pass
    return out

def pending():
    try:
        with open(PENDING, encoding="utf-8") as f: ops = json.load(f)
        return [o for o in ops if isinstance(o, list) and len(o) >= 2 and o[0] in ("set", "clear")]
    except (OSError, ValueError): return []

def state():
    """The settings as they WILL be at the next start: the profile, then whatever is still waiting."""
    prefs = user_prefs()
    for op in pending():
        if op[0] == "set": prefs[op[1]] = op[2]
        else: prefs.pop(op[1], None)
    return prefs

def is_on(opt, prefs):
    """ON when every setting has the switch's value. A switch whose values were
    changed lists the earlier ones under "was" (each a dict of only the settings
    that differed): someone who turned it on before still sees it on, and keeps
    the values they have until they turn it off and on again."""
    return any(all(name in prefs and prefs[name] == want for name, want in {**opt["prefs"], **earlier}.items())
               for earlier in [{}] + opt.get("was", []))

def running():
    try: pid = int(os.readlink(os.path.join(PROFILE, "lock")).rsplit("+", 1)[1])
    except (OSError, IndexError, ValueError): return False
    return os.path.isdir(f"/proc/{pid}")


def ask(opts, on):
    """→ the set of keys left switched on, or None if the window was closed."""
    forced = os.environ.get("EUBROWSER_ANSWER")
    if forced is not None:
        return None if forced == "close" else {k for k in forced.split(",") if k}
    text = "eubrowser starts as Firefox. Switch on what you want different."
    if shutil.which("zenity"):
        cmd = ["zenity", "--list", "--checklist", "--title", "eubrowser options", "--text", text,
               "--width", "860", "--height", "640", "--separator", "\n", "--print-column", "2", "--hide-column", "2",
               "--column", "", "--column", "key", "--column", "", "--column", "Switch", "--column", "What it does"]
        for o in opts: cmd += ["TRUE" if o["key"] in on else "FALSE", o["key"], o["area"], o["title"], o["says"]]
        r = subprocess.run(cmd, capture_output=True, text=True)
        return {k for k in r.stdout.split("\n") if k} if r.returncode == 0 else None
    if shutil.which("kdialog"):
        cmd = ["kdialog", "--title", "eubrowser options", "--separate-output", "--checklist", text]
        for o in opts: cmd += [o["key"], f'{o["area"]} · {o["title"]} — {o["says"]}', "on" if o["key"] in on else "off"]
        r = subprocess.run(cmd, capture_output=True, text=True)
        return {k for k in r.stdout.split("\n") if k} if r.returncode == 0 else None
    print("eubrowser: no dialog tool (zenity/kdialog) to show the options", file=sys.stderr)
    return None

def main():
    opts = options(); prefs = state()
    was = {o["key"] for o in opts if is_on(o, prefs)}
    now = ask(opts, was)
    if now is None or now == was: return 0
    ops = pending()
    for o in opts:
        k = o["key"]
        if (k in now) == (k in was): continue
        names = set(o["prefs"])
        ops = [op for op in ops if op[1] not in names]          # the newest word on a setting is the only one kept
        ops += [["set", n, v] for n, v in o["prefs"].items()] if k in now else [["clear", n] for n in o["prefs"]]
    os.makedirs(APP, exist_ok=True)
    tmp = PENDING + ".writing"
    with open(tmp, "w", encoding="utf-8") as f: json.dump(ops, f)
    os.replace(tmp, PENDING)
    if running() and os.environ.get("EUBROWSER_ANSWER") is None and shutil.which("zenity"):
        subprocess.run(["zenity", "--info", "--title", "eubrowser options", "--no-wrap",
                        "--text", "Saved. The change shows the next time eubrowser starts."])
    return 0

if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--emit":
        ops = pending()
        if ops: print(json.dumps(ops, separators=(",", ":")))
        sys.exit(0)
    if len(sys.argv) > 1: sys.exit(__doc__)
    sys.exit(main())
