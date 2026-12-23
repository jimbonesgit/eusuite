"""A home of the test's own for the browser a test starts.

A test's browser must never see the home of whoever runs the test: with the real HOME and the real
XDG_RUNTIME_DIR the layer's family modules read the person's own files (their tones, their saved signatures)
and take the place of the running eubrowser on the family socket. Every test here that starts the engine
passes its environment through own_home() first (2026-12-22; before it, eight of them did not).
"""
import os, shutil, subprocess

def own_home(env, work):
    """Points HOME and the XDG folders of `env` into `work`, and takes the person's session out of it.

    A socket folder the test has already named (XDG_RUNTIME_DIR different from the caller's own) is kept:
    it is where the test's stand-in listens. So are a home and XDG folders the test has already named.
    """
    mine = lambda name: env.get(name) and env.get(name) != os.environ.get(name)
    home = env["HOME"] if mine("HOME") else os.path.join(work, "home")
    folders = {"XDG_CONFIG_HOME": ".config", "XDG_DATA_HOME": ".local/share", "XDG_STATE_HOME": ".local/state", "XDG_CACHE_HOME": ".cache"}
    for name, sub in folders.items():
        if not mine(name): env[name] = os.path.join(home, sub)
        os.makedirs(env[name], exist_ok=True)
    env["HOME"] = home
    if env.get("XDG_RUNTIME_DIR") == os.environ.get("XDG_RUNTIME_DIR"):
        # (with the family's folder in it, as a session has: a browser started as the launcher starts it listens there)
        run = os.path.join(work, "run-own"); os.makedirs(os.path.join(run, "eu"), mode=0o700, exist_ok=True); os.chmod(run, 0o700)
        env["XDG_RUNTIME_DIR"] = run
    for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY", "http_proxy", "https_proxy", "HTTP_PROXY", "HTTPS_PROXY", "all_proxy", "ALL_PROXY"): env.pop(k, None)
    return env

def no_way_out(local=()):
    """Prefs (name, JavaScript value) for a test's profile, so that nothing leaves this computer: whatever is not
    local goes to a proxy that is not there, no name is looked up, and the engine does not update itself. `local`
    names the made-up sites a test serves from 127.0.0.1 (they are in network.dns.localDomains too).

    Why it is needed although the tests set a stand-in settings server and app.update.disabledForTesting: a release
    engine ignores both outside Mozilla's own automation. Seen 2026-12-23 with a local proxy that refuses and writes
    down: a test's browser asked for firefox.settings.services.mozilla.com, push.services.mozilla.com,
    aus5.mozilla.org (updates, at 20 and 30 seconds), update.googleapis.com and ciscobinary.openh264.org. With the
    network open and an update waiting at Mozilla, the first run of a test can fetch and stage it, and the second run
    then starts as a copy of the first: its layer and not the one just laid. That is the one explanation found for
    translate_site_test.py's nine failing checks of 2026-12-22 (the layer's module "not started" in both runs); it
    was not tried again, since trying it means asking Mozilla."""
    return [("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"),
            ("network.proxy.ssl", '"127.0.0.1"'), ("network.proxy.ssl_port", "9"),
            ("network.proxy.no_proxies_on", '"%s"' % ", ".join(["127.0.0.1", "localhost", ".localhost"] + list(local))),
            ("network.proxy.allow_hijacking_localhost", "false"), ("network.proxy.socks", '""'), ("network.proxy.failover_direct", "false"),
            ("network.trr.mode", "5"), ("network.dns.disabled", "true"),
            ("app.update.auto", "false"), ("app.update.background.enabled", "false"), ("app.update.staging.enabled", "false"),
            ("media.gmp-manager.updateEnabled", "false"), ("dom.push.connection.enabled", "false")]

def close_profile(profile, local=(), more=()):
    """Writes no_way_out() at the end of the profile's user.js, where it has the last word over what the test wrote
    before; `more` (name, JavaScript value) comes after it, for the one thing a test must have otherwise (a proxy of
    its own on this computer). For a test that starts the engine through a launcher of ours; the others never call
    this: start_engine does."""
    with open(os.path.join(profile, "user.js"), "a") as f:
        f.write("\n// own_home.close_profile: nothing leaves this computer\n")
        for k, v in no_way_out(local) + list(more): f.write('user_pref("%s", %s);\n' % (k, v))

def start_engine(engine, profile, env, work, local=(), more=(), args=(), wait=True, timeout=300):
    """THE way a test starts its copy of the engine (check_closed.py fails a test file that starts it by itself):
    headless, on the test's profile, in a home of the test's own (own_home), with the profile closed (close_profile).
    wait=True gives what subprocess.run gives, the output in .stdout; wait=False the running process, in a session
    of its own, for a test that drives it while it runs."""
    close_profile(profile, local, more)
    own_home(env, work)
    env.update(MOZ_HEADLESS="1", MOZ_CRASHREPORTER_DISABLE="1")
    cmd = [os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile] + list(args)
    if wait: return subprocess.run(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    return subprocess.Popen(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)

def copy_engine(installed, to):
    """A copy of the installed engine for a test to lay its own modules into, WITHOUT an engine update that is
    staged and not yet applied: applied by the copy at its start, the update replaces the folder (the test's
    module with it) and the run waits for a result that never comes (as autofill_test.py says; five tests here
    still copied it, and timed out whenever an update was waiting)."""
    shutil.copytree(installed, to, symlinks=True,
                    ignore=lambda d, names: [n for n in names if d == installed and n in ("updated", "updates", "active-update.xml")])

def still_laid(engine, folder, names):
    """Ends the test with a sentence if the engine copy is no longer the one the test laid its files into (an engine
    update swapped in at a start replaces the whole folder): what was checked would not be what was laid."""
    missing = [n for n in names if not os.path.exists(os.path.join(engine, folder, n))]
    if missing: raise SystemExit("the copy of the engine was replaced during the run (an engine update?): %s is gone from %s" % (", ".join(missing), folder))
