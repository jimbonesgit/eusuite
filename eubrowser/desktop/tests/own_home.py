"""A home of the test's own for the browser a test starts.

A test's browser must never see the home of whoever runs the test: with the real HOME and the real
XDG_RUNTIME_DIR the layer's family modules read the person's own files (their tones, their saved signatures)
and take the place of the running eubrowser on the family socket. Every test here that starts the engine
passes its environment through own_home() first (2026-12-22; before it, eight of them did not).
"""
import os, shutil

def own_home(env, work):
    """Points HOME and the XDG folders of `env` into `work`, and takes the person's session out of it.

    A socket folder the test has already named (XDG_RUNTIME_DIR different from the caller's own) is kept:
    it is where the test's stand-in listens.
    """
    home = os.path.join(work, "home")
    folders = {"XDG_CONFIG_HOME": ".config", "XDG_DATA_HOME": ".local/share", "XDG_STATE_HOME": ".local/state", "XDG_CACHE_HOME": ".cache"}
    for name, sub in folders.items():
        os.makedirs(os.path.join(home, sub), exist_ok=True)
        env[name] = os.path.join(home, sub)
    env["HOME"] = home
    if env.get("XDG_RUNTIME_DIR") == os.environ.get("XDG_RUNTIME_DIR"):
        # (with the family's folder in it, as a session has: a browser started as the launcher starts it listens there)
        run = os.path.join(work, "run-own"); os.makedirs(os.path.join(run, "eu"), mode=0o700, exist_ok=True); os.chmod(run, 0o700)
        env["XDG_RUNTIME_DIR"] = run
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
    return env

def copy_engine(installed, to):
    """A copy of the installed engine for a test to lay its own modules into, WITHOUT an engine update that is
    staged and not yet applied: applied by the copy at its start, the update replaces the folder (the test's
    module with it) and the run waits for a result that never comes (as autofill_test.py says; five tests here
    still copied it, and timed out whenever an update was waiting)."""
    shutil.copytree(installed, to, symlinks=True,
                    ignore=lambda d, names: [n for n in names if d == installed and n in ("updated", "updates", "active-update.xml")])
