#!/usr/bin/env python3
"""The browser side of eubrowser's own new tab, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine with a temporary profile
(your eubrowser install and profile are never touched), then:

  1. as installed (nothing switched): a new tab opens the layer's page, in a
     web page process, with the address bar empty and focused; the page shows
     the profile's sites and bookmarks (the test gives the temporary profile
     a few made-up ones); pinning, editing, dismissing and their undo, asked
     for through the page's own door, land in Firefox's own lists and on the
     page; what is not a web address is refused; a folder of bookmarks opens;
     a new and a private window open; a private window keeps
     about:privatebrowsing; the default home page follows; stories, weather
     and everything paid are off by default;
  2. "Firefox's own new tab" switched on: the new tab and the home page are
     Firefox's own (the control for the focus check), still without stories
     and weather;
  3. "Blank new tab" switched on: Firefox's blank new tab, not our page.

    python3 eubrowser/desktop/tests/newtab_browser_test.py [--engine DIR] [--keep]

Nothing is fetched from anywhere: the made-up sites end in ".invalid" and are
only written into the temporary profile, and the one address opened is this
computer on a port nothing listens on.

The page's own drawing and arranging are tested without a browser of ours by
newtab_page_test.sh, and the rules by newtab_grid_test.mjs.
"""
import argparse, json, os, shutil, subprocess, sys, tempfile
from own_home import own_home, copy_engine, no_way_out

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")
PAGE = "resource://eubrowser-newtab/newtab.html"

def run(engine, work, name, prefs=()):
    profile = os.path.join(work, "profile-%s" % name); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        # What the run is about (nothing: eubrowser as installed).
        for k, v in prefs:
            f.write('user_pref("%s", %s);\n' % (k, v))
        # A brand-new profile opens Firefox's first-run screens; a real one has none.
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false"),
                     ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false"),
                     # The test itself asks the network for nothing either (the stories and weather
                     # settings are NOT set here: the layer's own defaults are what is being checked).
                     ("browser.search.update", "false"), ("extensions.update.enabled", "false"), ("extensions.getAddons.cache.enabled", "false"),
                     ("network.captive-portal-service.enabled", "false"), ("network.connectivity-service.enabled", "false"),
                     ("browser.safebrowsing.malware.enabled", "false"), ("browser.safebrowsing.phishing.enabled", "false"),
                     ("browser.safebrowsing.downloads.remote.enabled", "false"), ("services.settings.server", '"data:,#remote-settings-dummy/v1"'),
                     ("browser.region.network.url", '""'), ("browser.region.update.enabled", "false"),
                     ("network.dns.disablePrefetch", "true"), ("network.prefetch-next", "false"), ("network.http.speculative-parallel-limit", "0"),
                     ("browser.urlbar.speculativeConnect.enabled", "false"), ("browser.places.speculativeConnect.enabled", "false"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true")] + no_way_out():
            f.write('user_pref("%s", %s);\n' % (k, v))
    result = os.path.join(work, "result-%s.json" % name)
    env = dict(os.environ, EUBROWSER_NEWTAB_SELFTEST=result, MOZ_HEADLESS="1")
    env.pop("EUBROWSER_LAUNCHER", None)
    own_home(env, work)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=300)
    if os.environ.get("EUBROWSER_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "newtab" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result))

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eubrowser-newtab-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eubrowser-newtab-test-")
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-newtab"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "newtab")):
            shutil.copy(os.path.join(LAYER, "newtab", n), mod)
        shutil.copy(os.path.join(HERE, "NewtabSelfTest.sys.mjs"), mod)
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (newtab_browser_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUBROWSER_NEWTAB_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-newtab/NewtabSelfTest.sys.mjs").start(r);
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        T = "eubrowser-test.invalid"
        ours = lambda pins: [p for p in (pins or []) if p is None or T in p]   # the places as the test left them (a hole is None)
        def trim(pins):
            pins = list(pins)
            while pins and pins[-1] is None: pins.pop()
            return pins
        one, two, three = ("https://%s.%s/" % (n, T) for n in ("one", "two", "three"))
        N1, N2, N3 = ("%s.eubrowser-test" % n for n in ("one", "two", "three"))   # Firefox's own short names for them

        print("as installed (nothing switched):")
        r = run(engine, work, "default")
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("on") is True and r.get("onIsDefault") is True, "eubrowser's own new tab is on by default")
        check(r.get("newTabURL") == PAGE and r.get("windowNewTabURL") == PAGE, "the new tab is the layer's page (%s)" % r.get("newTabURL"))
        check(r.get("loaded") == PAGE, "a new tab loads it (%s)" % r.get("loaded"))
        check(r.get("preloaded") == PAGE and r.get("preloadUsed") is True, "it was loaded and ready before the tab was opened, as Firefox keeps its own (%s)" % r.get("preloaded"))
        check((r.get("remoteType") or "").startswith("web"), "in a web page process (%r)" % r.get("remoteType"))
        check(r.get("principal") == "resource://eubrowser-newtab", "as an ordinary page of its own site (%s)" % r.get("principal"))
        check(r.get("urlbarValue") == "", "the address bar is empty (%r)" % r.get("urlbarValue"))
        check(r.get("urlbarHoldsFocus") is True, "and typing goes to it (focus is on %s)" % r.get("focusedTag"))
        check(r.get("live", 0) >= 1, "the page reached the browser (%s)" % r.get("live"))
        seen = r.get("seen") or {}
        check(sorted(seen.get("tiles", [])) == ["bookmarks", "search", "sites"], "it draws the suggested arrangement: search, sites, bookmarks (%s)" % seen.get("tiles"))
        check(seen.get("bar") is False, "not arranging until asked")
        check(seen.get("sites") == [N1, N2, N3], "the sites are the profile's most visited, most visited first (%s)" % seen.get("sites"))
        check(seen.get("add") is True and (seen.get("places") or 0) >= 4, "with a place to add one (%s places)" % seen.get("places"))
        bm = seen.get("bookmarks") or []
        check("Marked" in bm and "Trips/" in bm and "Bookmarks menu/" in bm and bm.index("Marked") < bm.index("Trips/"), "the bookmarks are the toolbar's own, in its order, folders among them (%s)" % bm)
        check(seen.get("outside") == [], "the page loaded nothing from outside itself (%s)" % seen.get("outside"))
        st = r.get("steps") or {}
        p = st.get("pin") or {}
        check(p.get("answer") is True and trim(ours(p.get("pins")))[:1] == [two + " as Second"], "Pin: the site is in Firefox's own pinned list, at the place asked, under the name given (%s)" % p.get("pins"))
        check(p.get("seen") == ["Second*", N1, N3], "and the page shows it there, the others around it (%s)" % p.get("seen"))
        f = st.get("refused") or {}
        no = f.get("answers") or []
        check(len(no) == 10 and all(x is False for x in no[:8]) and no[8] is None and isinstance(no[9], dict) and "threw" in no[9],
              "refused: javascript:, file:, a place below zero or not a number, an edit of about:config, a dismissal of a chrome: page, opening about:config, opening somewhere other than a window, a folder that is not one, a request that does not exist (%s)" % no)
        check(f.get("pins") == p.get("pins"), "and none of them changed anything")
        e = st.get("edit") or {}
        check(e.get("answer") is True and trim(ours(e.get("pins"))) == [two + "timetable as Renamed"], "Edit: new name and address, the same place (%s)" % e.get("pins"))
        check(e.get("seen") == ["Renamed*", N1, N3], "on the page too, and the same site is not shown a second time (%s)" % e.get("seen"))
        b = st.get("pinBefore") or {}
        check(b.get("answer") is True and trim(ours(b.get("pins"))) == [three, two + "timetable as Renamed"], "a site pinned where another stands: that one moves along (%s)" % b.get("pins"))
        check(b.get("seen") == [N3 + "*", "Renamed*", N1], "the page follows (%s)" % b.get("seen"))
        d = st.get("dismiss") or {}
        check(d.get("answers") == [True, True] and d.get("blocked") == [True, True], "Dismiss: both sites are in Firefox's own list of dismissed ones")
        check(trim(ours(d.get("pins"))) == [None, two + "timetable as Renamed"] and d.get("seen") == ["Renamed*"], "the pinned one is unpinned, the other pin has not moved, and neither is shown (%s, %s)" % (d.get("pins"), d.get("seen")))
        u = st.get("undismiss") or {}
        check(u.get("answers") == [True, True] and u.get("blocked") == [False, False], "Undo of a dismissal: no longer dismissed")
        check(trim(ours(u.get("pins"))) == [three, two + "timetable as Renamed"] and u.get("seen") == [N3 + "*", "Renamed*", N1], "the pinned one is pinned where it was; both are shown again (%s)" % u.get("seen"))
        n = st.get("unpin") or {}
        check(n.get("answer") is True and trim(ours(n.get("pins"))) == [None, two + "timetable as Renamed"], "Unpin: the other pin stays exactly where it is (%s)" % n.get("pins"))
        check(n.get("seen") == [N1, "Renamed*", N3], "and the most visited fill the place left (%s)" % n.get("seen"))
        if st.get("firefoxStarted") in ("already", "started"):
            check(st.get("firefoxKnows") == [two + "timetable"], "Firefox's own list of top sites (its new tab, the address bar's empty list) heard of it (%s)" % st.get("firefoxKnows"))
        else:
            print("  --   NOT CHECKED: whether Firefox's own list of top sites follows (its new-tab machinery %s in this profile)" % st.get("firefoxStarted"))
        pl = st.get("placed") or {}
        kept = json.loads(pl.get("kept") or "null") or {}
        mine = [t for t in kept.get("tiles", []) if t.get("id") == "site1"]
        check(pl.get("answer") is True and mine == [{"id": "site1", "x": 0, "y": 0, "w": 2, "h": 3, "url": one, "title": "Mine"}], "a site placed as a tile of its own is kept in our arrangement, with its address, name and size and nothing else (%s)" % mine)
        check(pl.get("pinsSame") is True, "Firefox's list of pinned sites is not touched by it")
        check(N1 not in (pl.get("sites") or [N1]) and len(pl.get("sites") or []) == 2, "and the site is not shown among the sites as well (%s)" % pl.get("sites"))
        check(pl.get("refused") is True and pl.get("afterRefused") == "", "an arrangement whose placed tile is not a web address is not kept (the page is back at the suggested one)")
        check(pl.get("back") is True and N1 in (pl.get("sitesBack") or []) and pl.get("blocked") is False, "taken off the page, the site is among the sites again, and was never dismissed (%s)" % pl.get("sitesBack"))
        sh = st.get("search") or {}
        if sh.get("alias"):
            check(sh.get("shown") == [[sh["alias"], sh["alias"], True]], "a search shortcut Firefox pinned is shown among the sites (%s)" % sh.get("shown"))
            check(sh.get("answer") is True and sh.get("mode") == sh.get("engine"), "a press starts a search with that engine in the address bar (%s)" % sh.get("mode"))
            check(sh.get("refused") == [False, False], "only for a shortcut that is pinned")
        else:
            print("  --   NOT CHECKED: search shortcuts (no engine with an @ alias in this profile)")
        k = st.get("bookmarks") or {}
        check("Marked" in (k.get("top") or []) and "Trips/" in (k.get("top") or []), "bookmarks: where the tile starts (%s)" % k.get("top"))
        check(k.get("trips") == ["Inside"] and k.get("tripsUp") is None, "a folder opens; a bookmark that is not a web address (a bookmarklet) is not offered (%s)" % k.get("trips"))
        check("In the menu" in (k.get("menu") or []) and k.get("gone") is None, "the bookmarks menu opens as a folder; a folder that does not exist gives nothing")
        m = st.get("menu") or {}
        check(m.get("prevented") is True and m.get("open") is True and m.get("closed") is True, "a right-click on a site opens its menu on the real page, Escape closes it (%s)" % m)
        check(m.get("words") == ["Pin", "Edit…", "Place on the page", "Open in new window", "Open in private window", "Copy address", "Dismiss", "|", "Arrange tiles"], "the menu: %s" % m.get("words"))
        o = st.get("open") or {}
        check(o.get("answers") == [True, True] and o.get("window") == {"private": False} and o.get("private") == {"private": True}, "a new window and a new private window open when asked (%s)" % o)
        check(r.get("privateNewTabURL") == "about:privatebrowsing", "a private window keeps Firefox's page (%s)" % r.get("privateNewTabURL"))
        check(r.get("homeDefault") == PAGE, "the default home page follows (%s)" % r.get("homeDefault"))
        quiet = r.get("mozilla") or {}
        check(quiet and all(v is False for v in quiet.values()), "stories, weather, picture of the day and everything paid are off by default (%s)" % quiet)
        print("    tab title %r" % r.get("tabTitle"))

        print("\"Firefox's own new tab\" switched on:")
        r = run(engine, work, "firefox", [("eubrowser.newtab.grid", "false")])
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("newTabURL") == "about:newtab" and r.get("loaded") == "about:newtab", "the new tab is Firefox's own (%s)" % r.get("loaded"))
        check(r.get("preloaded") != PAGE, "and our page is not the one kept ready (%s)" % r.get("preloaded"))
        check(r.get("homeDefault") == "about:home", "so is the home page (%s)" % r.get("homeDefault"))
        # The control for the focus check above: the same steps on Firefox's own page.
        check(r.get("urlbarHoldsFocus") is True, "typing goes to the address bar there too (focus is on %s)" % r.get("focusedTag"))
        check(r.get("live", 0) == 0, "our page is never opened")
        check(r.get("privateNewTabURL") == "about:privatebrowsing", "private windows as before")
        quiet = r.get("mozilla") or {}
        check(quiet and all(v is False for v in quiet.values()), "and on Firefox's page too, stories, weather and everything paid are off by default (%s)" % quiet)

        print("\"Blank new tab\" switched on:")
        r = run(engine, work, "blank", [("browser.newtabpage.enabled", "false")])
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("newTabURL") != PAGE and r.get("loaded") != PAGE and r.get("live", 0) == 0, "the new tab is Firefox's blank one, not our page (%s)" % r.get("loaded"))
        check(r.get("homeDefault") == "about:home", "and the default home page is Firefox's (%s)" % r.get("homeDefault"))
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
