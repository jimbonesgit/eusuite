#!/usr/bin/env python3
"""The one-time carry-over from Firefox (Jim, 2026-11-13).

The easiest move to eubrowser is to start using it "as if nothing even
changed": on the FIRST open it asks once whether to bring everything over
from Firefox — bookmarks, history, saved logins, extensions, open tabs,
every setting. Yes copies the person's Firefox profile into eubrowser's
own. From then on the two are separate and diverge freely; Firefox itself
is never written to.

    carry_over.py --first-open   the ask at first start (the launcher runs
                                 this until it has been ANSWERED)
    carry_over.py --again        the same, asked for on purpose later
                                 (app menu › "Bring over from Firefox…")

Rules:
  - An ask that is closed without an answer is not an answer: it comes
    back at the next start. Only "Start fresh" or a finished copy ends it.
  - Nothing is ever deleted. What eubrowser held before a copy is moved
    aside to profile.before-carry-over-<time>, and the dialog says so.
  - Firefox must be closed while its profile is copied (its databases are
    mid-write otherwise); if it is open the person is asked to close it.
  - The dialogs are the desktop's own (zenity / kdialog). With neither
    there is no way to ask, so nothing is copied and nothing is recorded.

Answer recorded in <eubrowser home>/carry-over (one line).
Testing hooks: EUBROWSER_HOME, EUBROWSER_FIREFOX_ROOTS (":"-separated),
EUBROWSER_ANSWER=yes|no|close (answers every dialog, no window shown).
"""
import configparser, os, shutil, subprocess, sys, time

HOME = os.path.expanduser("~")
APP = os.environ.get("EUBROWSER_HOME") or os.path.join(HOME, ".local", "share", "eubrowser")
PROFILE = os.path.join(APP, "profile")
STATE = os.path.join(APP, "carry-over")

# Where a Firefox keeps its profiles: its own package, the snap, the flatpak, the XDG layout.
ROOTS = [
    os.path.join(HOME, ".mozilla", "firefox"),
    os.path.join(HOME, "snap", "firefox", "common", ".mozilla", "firefox"),
    os.path.join(HOME, ".var", "app", "org.mozilla.firefox", ".mozilla", "firefox"),
    os.path.join(HOME, ".config", "mozilla", "firefox"),
]
if os.environ.get("EUBROWSER_FIREFOX_ROOTS") is not None:
    ROOTS = [r for r in os.environ["EUBROWSER_FIREFOX_ROOTS"].split(":") if r]

# Never copied: locks, and caches Firefox rebuilds by itself. compatibility.ini
# and addonStartup record the OLD install's paths — without them eubrowser's
# engine simply re-registers the profile and its extensions as its own.
SKIP = {"lock", ".parentlock", "parent.lock", "cache2", "startupCache", "jumpListCache", "OfflineCache",
        "crashes", "minidumps", "saved-telemetry-pings", "compatibility.ini", "addonStartup.json.lz4"}


def ini(path):
    c = configparser.RawConfigParser(); c.optionxform = str
    try: c.read(path, encoding="utf-8")
    except (configparser.Error, OSError): pass
    return c

def profiles_in(root):
    """The profile folders a Firefox root names, the one it actually opens first."""
    found = []
    def add(path, is_relative=True):
        p = os.path.join(root, path) if is_relative else path
        if os.path.isfile(os.path.join(p, "prefs.js")) and p not in found: found.append(p)
    inst = ini(os.path.join(root, "installs.ini"))
    for s in inst.sections():                       # what each installed Firefox opens
        if inst.has_option(s, "Default"): add(inst.get(s, "Default"))
    prof = ini(os.path.join(root, "profiles.ini"))
    secs = [s for s in prof.sections() if s.startswith("Profile") and prof.has_option(s, "Path")]
    for s in sorted(secs, key=lambda s: prof.get(s, "Default", fallback="0") != "1"):
        add(prof.get(s, "Path"), prof.get(s, "IsRelative", fallback="1") == "1")
    return found

def last_used(profile):
    t = 0
    for f in ("places.sqlite", "prefs.js", "sessionstore.jsonlz4"):
        try: t = max(t, os.path.getmtime(os.path.join(profile, f)))
        except OSError: pass
    return t

def firefox_profile():
    """The Firefox profile to bring over: each Firefox's default, the most recently used of them."""
    firsts = [p[0] for p in (profiles_in(r) for r in ROOTS if os.path.isdir(r)) if p]
    firsts = [p for p in firsts if os.path.realpath(p) != os.path.realpath(PROFILE)]
    return max(firsts, key=last_used) if firsts else None

def in_use(profile):
    """A running Firefox holds `lock` → "<host>:+<pid>"; a crashed one leaves it behind, so the pid must be alive."""
    try: target = os.readlink(os.path.join(profile, "lock"))
    except OSError: return False
    try: pid = int(target.rsplit("+", 1)[1])
    except (IndexError, ValueError): return True
    return os.path.isdir(f"/proc/{pid}")


def dialog(text, yes, no=None, title="eubrowser"):
    """→ "yes" | "no" | "close" (closed without choosing) | None (no way to ask)."""
    forced = os.environ.get("EUBROWSER_ANSWER")
    if forced: return forced
    if shutil.which("zenity"):
        # --info with an extra button: OK exits 0, the extra button prints its label, closing does neither.
        cmd = ["zenity", "--info", "--title", title, "--no-wrap", "--text", text, "--ok-label", yes]
        if no: cmd += ["--extra-button", no]
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode == 0: return "yes"
        return "no" if no and r.stdout.strip() == no else "close"
    if shutil.which("kdialog"):
        if not no:
            return "yes" if subprocess.run(["kdialog", "--title", title, "--msgbox", text]).returncode == 0 else "close"
        r = subprocess.run(["kdialog", "--title", title, "--yesnocancel", text, "--yes-label", yes, "--no-label", no, "--cancel-label", "Later"])
        return {0: "yes", 1: "no"}.get(r.returncode, "close")
    return None

def record(line):
    os.makedirs(APP, exist_ok=True)
    with open(STATE, "w", encoding="utf-8") as f: f.write(line + "\n")

def copy(src):
    """Copy the Firefox profile in beside the live one, then swap — a copy that fails leaves eubrowser as it was."""
    tmp = PROFILE + ".carrying-over"
    shutil.rmtree(tmp, ignore_errors=True)
    def skip(d, names): return [n for n in names if (d == src and n in SKIP) or n.endswith((".lock", "-wal.lock"))]
    try:
        shutil.copytree(src, tmp, symlinks=True, ignore=skip, ignore_dangling_symlinks=True)
    except shutil.Error as e:
        # Sockets and the like cannot be copied and do not matter; a real file that failed does.
        real = [x for x in e.args[0] if os.path.isfile(x[0])]
        if real: shutil.rmtree(tmp, ignore_errors=True); raise
    aside = None
    if os.path.isdir(PROFILE):
        aside = PROFILE + ".before-carry-over-" + time.strftime("%Y%m%d-%H%M%S")
        os.rename(PROFILE, aside)
    os.rename(tmp, PROFILE)
    return aside


DEFAULT_STATE = os.path.join(APP, "default-browser")
DESKTOP_ID = "eubrowser.desktop"

def offer_default():
    """Asked once, after the carry-over: should links from other apps open in eubrowser?
    Firefox's own "make default" is off in eubrowser — it would register Firefox. This is
    the desktop's own setting (xdg-settings), the same one System Settings changes."""
    if os.path.exists(DEFAULT_STATE): return
    def note(line):
        os.makedirs(APP, exist_ok=True)
        with open(DEFAULT_STATE, "w", encoding="utf-8") as f: f.write(line + "\n")
    if os.environ.get("EUBROWSER_ANSWER") is None:
        if not shutil.which("xdg-settings"): return
        try: now = subprocess.run(["xdg-settings", "get", "default-web-browser"], capture_output=True, text=True, timeout=10).stdout.strip()
        except (OSError, subprocess.SubprocessError): return
        if now == DESKTOP_ID: note("already"); return
    a = dialog("Make eubrowser your default browser?\n\nLinks you open from other apps will then open in eubrowser. "
               "You can change this at any time in your system settings.", "Make default", "Not now")
    if a == "no": note("declined " + time.strftime("%Y-%m-%d"))
    elif a == "yes":
        if os.environ.get("EUBROWSER_ANSWER") is None:
            r = subprocess.run(["xdg-settings", "set", "default-web-browser", DESKTOP_ID], capture_output=True, text=True)
            if r.returncode != 0:
                dialog("eubrowser could not be made the default:\n" + (r.stderr.strip() or "unknown error") + "\n\nYou can set it in your system settings.", "OK"); return
        note("set " + time.strftime("%Y-%m-%d"))
    # closed, or no way to ask: not an answer — asked again next start


def main(mode):
    if mode == "--first-open":
        rc = carry_over(mode) if not os.path.exists(STATE) else 0
        if os.path.exists(STATE): offer_default()      # only once the carry-over has been answered
        return rc
    return carry_over(mode)

def carry_over(mode):
    if in_use(PROFILE):
        dialog("Close eubrowser first, then choose “Bring over from Firefox…” again.", "OK"); return 1
    src = firefox_profile()
    if not src:
        if mode == "--again": dialog("No Firefox was found on this computer to bring anything over from.", "OK")
        else: record("nothing-to-carry")      # no Firefox here: a plain fresh start, nothing to ask
        return 0

    has_own = os.path.isdir(PROFILE) and os.path.exists(os.path.join(PROFILE, "places.sqlite"))
    text = ("Bring over your bookmarks, history, saved logins, extensions and settings from Firefox?\n\n"
            "eubrowser gets its own copy and the two go their own ways from here. Firefox is left exactly as it is.")
    if has_own and mode == "--again":
        text += "\n\nWhat eubrowser holds now is replaced by the copy. It is not deleted: it is kept aside in\n" + APP
    a = dialog(text, "Bring over", "Start fresh" if mode == "--first-open" else "Cancel")
    if a is None: print("eubrowser: no dialog tool (zenity/kdialog) — cannot ask about carrying over from Firefox", file=sys.stderr); return 0
    if a == "no":
        if mode == "--first-open": record("declined " + time.strftime("%Y-%m-%d"))
        return 0
    if a != "yes": return 0                     # closed: not an answer — asked again next start

    while in_use(src):
        a = dialog("Firefox is open.\n\nClose Firefox, then press Continue — its data can only be copied safely while it is closed.", "Continue", "Not now")
        if a != "yes": return 0                 # still unanswered: asked again next start
    try:
        aside = copy(src)
    except Exception as e:                      # noqa: BLE001 — whatever went wrong, say it and leave things as they were
        dialog(f"Nothing was brought over — the copy failed:\n{e}\n\neubrowser is as it was.", "OK"); return 1
    record(f"done {time.strftime('%Y-%m-%d')} from {src}" + (f" (previous kept in {aside})" if aside else ""))
    return 0

if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    if mode not in ("--first-open", "--again"): sys.exit(__doc__)
    sys.exit(main(mode))
