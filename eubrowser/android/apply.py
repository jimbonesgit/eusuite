#!/usr/bin/env python3
"""Lays eubrowser's layer over Firefox's Android app source.

    python3 apply.py <firefox source tree>

eubrowser for Android is Firefox's own app layer (mobile/android/fenix)
with a thin layer of ours, built against Mozilla's prebuilt engine. This
script IS that layer: it first returns the app's source to exactly what
Mozilla shipped, then makes each change below. A new Firefox release is
therefore: check out the new tag, run this again, build.

Every edit names the exact text it expects and fails loudly if that text
is missing or ambiguous — a Firefox release that moved something stops the
build here, with the name of the edit to look at, instead of quietly
producing an app that is half Firefox.

The layer, to start with, is identity only (Jim, 2026-11-13: "basically
a Firefox clone that I can customise as I find changes desired"):
  - its own app id (com.eumeter.eubrowser), so it installs beside Firefox
  - no shared user id with Mozilla's Firefox
  - the name "eubrowser" — in the system AND in every text the app shows
  - the family mark (eubrowser/art/mark.xml) wherever Firefox's logo stood:
    launcher, home wordmark, About, menu, notifications, splash, widget
  - the home page's dark ground in the family's warm dark instead of navy
  - a quiet first run: no Firefox onboarding, no default-browser asks,
    nothing sent and nothing switched remotely unless the person turns it on
  - the home screen's shortcuts as a family grid the person arranges
    (layer/home/EubrowserHomeGrid.kt, ours; one call in Firefox's Homepage.kt
    points at it), and the other home sections off until switched on.
    EUBROWSER_HOME_GRID=0 lays everything but this (Firefox's own home).
  - the grounds of its own screens follow the day and the seasons, the
    family's tide (eu-look EuTide), with its own switch; tide() below.
"""
import os, re, shutil, subprocess, sys

here = os.path.dirname(os.path.abspath(__file__))
art = os.path.join(here, "..", "art")
FENIX = "mobile/android/fenix"
# Firefox's shared Android component that builds the long-press menu of a link.
CONTEXT_MENU = "mobile/android/android-components/components/feature/contextmenu"
# the component files private_pages() edits, put back like the rest before every run
PRIVATE_PAGES = ["mobile/android/android-components/components/" + f for f in (
    "browser/state/src/main/java/mozilla/components/browser/state/selector/Selectors.kt",
    "feature/privatemode/src/main/java/mozilla/components/feature/privatemode/notification/PrivateNotificationFeature.kt",
    "feature/privatemode/src/main/java/mozilla/components/feature/privatemode/notification/AbstractPrivateNotificationService.kt",
    "feature/downloads/src/main/java/mozilla/components/feature/downloads/DownloadMiddleware.kt")]
GROUND = "#0D0A08"
# The home grid (see "THE HOME SCREEN" below). One flag: off = Firefox's own home, untouched.
HOME_GRID = os.environ.get("EUBROWSER_HOME_GRID", "1") != "0"

# Texts that keep the word "Firefox" because there it is true: they speak of
# Firefox on the person's other devices (sync is Mozilla's, and the other end
# is usually Firefox itself), or name Mozilla's own help page.
KEEP_FIREFOX = {
    "sign_in_instructions",                     # "On your computer open Firefox and go to https://firefox.com/pair"
    "sync_connect_device_dialog",               # "…sign in to Firefox on at least one other device."
    "sync_send_tab_empty_state_description",    # the same, on the send-tab screen
    "fxa_received_tab_channel_description",     # "…tabs received from other Firefox devices."
    "synced_tabs_no_tabs",                      # "You don't have any tabs open in Firefox on your other devices."
    "preference_search_learn_about_fx_suggest", # opens Mozilla's page about Firefox Suggest
}
_STRING = re.compile(r'<!--.*?-->|(<string\s+name="([^"]+)"[^>]*>)(.*?)(</string>)', re.S)

def rename_firefox(res):
    """Every text the app shows says eubrowser, in every language (see KEEP_FIREFOX for what stays)."""
    def sweep(path):
        text = open(path, encoding="utf-8").read(); out = []; pos = 0; changed = 0; kept = set(); loose = 0
        for m in _STRING.finditer(text):
            loose += text[pos:m.start()].count("Firefox"); out.append(text[pos:m.start()])
            piece = m.group(0)
            if m.group(2):   # a text, not a comment
                body = m.group(3)
                if "Firefox" in body:
                    if m.group(2) in KEEP_FIREFOX: kept.add(m.group(2))
                    else: body = body.replace("Firefox", "eubrowser"); changed += 1
                piece = m.group(1) + body + m.group(4)
            out.append(piece); pos = m.end()
        loose += text[pos:].count("Firefox"); out.append(text[pos:])
        if changed: open(path, "w", encoding="utf-8").write("".join(out))
        return changed, kept, loose
    base = os.path.join(res, "values")
    changed, kept, loose = sweep(os.path.join(base, "strings.xml"))
    # Loud if Firefox reshaped its texts: the sweep must have found its usual lot, every text we
    # deliberately keep must still exist, and no "Firefox" may sit where the sweep cannot see it.
    if changed < 40: sys.exit(f"eubrowser layer: the name sweep changed only {changed} texts in values/strings.xml. Firefox changed here.")
    if kept != KEEP_FIREFOX: sys.exit(f"eubrowser layer: kept-as-Firefox texts moved: {sorted(KEEP_FIREFOX ^ kept)}. Firefox changed here.")
    if loose: sys.exit(f"eubrowser layer: {loose} 'Firefox' outside <string> texts in values/strings.xml. Firefox changed here.")
    static, _, _ = sweep(os.path.join(base, "static_strings.xml"))   # the name placeholders (`firefox`, `app_name_firefox`) + untranslated texts
    names = open(os.path.join(base, "static_strings.xml"), encoding="utf-8").read()
    for want in ('<string name="firefox" translatable="false">eubrowser</string>',
                 '<string name="app_name_firefox" tools:ignore="BrandUsage">eubrowser</string>'):
        if want not in names: sys.exit(f"eubrowser layer: a name placeholder moved in values/static_strings.xml ({want}). Firefox changed here.")
    total = changed + static; files = 2
    for d in sorted(os.listdir(res)):
        f = os.path.join(res, d, "strings.xml")
        if d.startswith("values-") and os.path.isfile(f):
            n, _, _ = sweep(f); total += n; files += bool(n)
    print(f"  · the name in every text ({total} texts in {files} files; {len(KEEP_FIREFOX)} kept as Firefox on purpose)")

def family_code():
    """The family's one version number (gradle/eu-version.properties; docs/EUINSTALLER.md, "One number")."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "gradle", "eu-version.properties")
    m = re.search(r"^code=(\d+)$", open(path, encoding="utf-8").read(), re.M)
    if not m: sys.exit(f"no code= line in {path}")
    return int(m.group(1))


def main(src):
    app = os.path.join(src, FENIX, "app")
    if not os.path.isfile(os.path.join(app, "build.gradle")):
        sys.exit(f"not a Firefox source tree: {src}")
    # Back to what Mozilla shipped: tracked files restored, files we added removed.
    subprocess.run(["git", "-C", src, "checkout", "--", FENIX], check=True)
    subprocess.run(["git", "-C", src, "clean", "-fdq", "--", f"{FENIX}/app/src"], check=True)
    subprocess.run(["git", "-C", src, "checkout", "--", CONTEXT_MENU, *PRIVATE_PAGES], check=True)

    def edit(rel, name, old, new, within=None, base=None):
        """Replace `old` (must occur exactly once — inside `within`, a (start, end) pair of markers, if given)."""
        path = os.path.join(base or app, rel); text = open(path, encoding="utf-8").read()
        lo, hi = 0, len(text)
        if within:
            assert text.count(within[0]) == 1, f"{name}: start marker not unique in {rel}"
            lo = text.index(within[0]); hi = text.index(within[1], lo)
        n = text[lo:hi].count(old)
        if n != 1: sys.exit(f"eubrowser layer: edit '{name}' expected its text once in {rel}, found {n}. Firefox changed here.")
        text = text[:lo] + text[lo:hi].replace(old, new) + text[hi:]
        open(path, "w", encoding="utf-8").write(text)
        print("  ·", name)

    release = ("release releaseTemplate >> {", "benchmark releaseTemplate >> {")
    edit("build.gradle", "app id base", 'applicationId "org.mozilla"', 'applicationId "com.eumeter"')
    edit("build.gradle", "app id", 'applicationIdSuffix ".firefox"', 'applicationIdSuffix ".eubrowser"', release)
    edit("build.gradle", "deep link scheme", 'def deepLinkSchemeValue = "fenix"', 'def deepLinkSchemeValue = "eubrowser"', release)
    # The family's one version number in place of Fenix's clock-made one (2016203026 on 2026-12-20), so every app of
    # the family rises together with each release. The name stays Firefox's own (160.0…): it says which engine this is.
    edit("build.gradle", "the family's version number", 'def versionCodeOverride = Config.generateFennecVersionCode(abi)',
         f'def versionCodeOverride = {family_code()} // eubrowser: gradle/eu-version.properties')
    edit("build.gradle", "no shared user id (gradle)", '"sharedUserId": "org.mozilla.firefox.sharedID",', '', release)
    edit("src/release/AndroidManifest.xml", "no shared user id (manifest)", '    android:sharedUserId="${sharedUserId}"\n', '')
    edit("src/release/res/values/static_strings.xml", "name",
         '<string name="app_name" translatable="false">Firefox</string>', '<string name="app_name" translatable="false">eubrowser</string>')
    edit("src/release/res/values/colors.xml", "icon ground",
         '<color name="ic_launcher_background">@color/photonInk80</color>', f'<color name="ic_launcher_background">{GROUND}</color>')

    # the app's line under the mark as it opens (scripts/family_splash.py; Jim, 2026-11-26)
    splash = os.path.join(app, "src/main/res/drawable-xxhdpi"); os.makedirs(splash, exist_ok=True)
    shutil.copyfile(os.path.join(os.path.dirname(os.path.abspath(__file__)), "layer", "splash", "splash_branding.png"), os.path.join(splash, "splash_branding.png"))
    edit("src/main/res/values/styles.xml", "the line under the mark as it opens",
         '        <item name="postSplashScreenTheme">@style/NormalTheme</item>\n',
         '        <item name="postSplashScreenTheme">@style/NormalTheme</item>\n        <item name="android:windowSplashScreenBrandingImage">@drawable/splash_branding</item>\n')
    # THE OPENING SCREEN IS ALWAYS DARK (Jim, 2026-12-23; docs/FAMILY_UI.md §19). Firefox's follows the phone: a pale
    # ground (#FCF3EE) on a phone in light mode, purple in the dark. The family's is its dark ground whatever the
    # phone's mode and whatever theme is chosen in the app, with the clock and the navigation icons light on it
    # (the splash library's theme takes those from the phone's mode too, so they are named). Only the ground and
    # the bars: the mark is not touched.
    edit("src/main/res/values/styles.xml", "the opening screen is always dark",
         '        <item name="windowSplashScreenBackground">@color/fx_mobile_splashscreen_background</item>\n',
         f'        <item name="windowSplashScreenBackground">{GROUND}</item>\n'
         '        <item name="android:windowLightStatusBar">false</item>\n'
         '        <item name="android:windowLightNavigationBar" tools:targetApi="27">false</item>\n')

    # THE HOME PAGE'S GROUND IN THE DARK (first run on a phone, 2026-11-16: "the
    # home page's blue ground" still looked like Firefox). Firefox's home with
    # no wallpaper chosen is a navy gradient; here it is the family's warm dark
    # (docs/FAMILY_UI.md: background #14110E → surface #1C1815), and the tab
    # strip's tabs over it (tablets) take the two warm surfaces above those.
    # Colours only — the light ground is already a warm paper and is left, and
    # a wallpaper the person picks in Settings still replaces it as before.
    night = "src/main/res/values-night/colors.xml"
    edit(night, "home ground, dark: top",
         '<color name="homepage_edge_to_edge_gradient_start">#FF0A1A3B</color>', '<color name="homepage_edge_to_edge_gradient_start">#FF14110E</color>')
    edit(night, "home ground, dark: bottom",
         '<color name="homepage_edge_to_edge_gradient_end">#FF293564</color>', '<color name="homepage_edge_to_edge_gradient_end">#FF1C1815</color>')
    edit(night, "home ground, dark: tab on it",
         '<color name="homepage_tab_edge_to_edge_tab_strip_item_background_active">#213B6F</color>',
         '<color name="homepage_tab_edge_to_edge_tab_strip_item_background_active">#2E2820</color>')
    edit(night, "home ground, dark: other tabs on it",
         '<color name="homepage_tab_edge_to_edge_tab_strip_item_background_inactive">#0E1A40</color>',
         '<color name="homepage_tab_edge_to_edge_tab_strip_item_background_inactive">#262119</color>')

    # DARK BY DEFAULT (Jim, 2026-11-23: "defaults for everything always is in the
    # dark mode style"; docs/FAMILY_UI.md §19). Firefox's first run, finding no theme
    # chosen, writes "Follow device theme" (Android 9+) or "Light"; here it writes
    # "Dark". Settings › Customize still offers Light and Follow device theme, and a
    # theme already chosen (the next starts) is read as before. Pages are not
    # restyled: in its dark theme Firefox tells sites so, and a site with a dark
    # version of its own may show it.
    edit("src/main/java/org/mozilla/fenix/FenixApplication.kt", "dark by default (first run)",
         """            // First run of app no default set, set the default to Follow System for 28+ and Normal Mode otherwise
            else -> {
                if (SDK_INT >= Build.VERSION_CODES.P) {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                    settings.shouldFollowDeviceTheme = true
                } else {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                    settings.shouldUseLightTheme = true
                }
            }""",
         """            // First run of app no default set: eubrowser starts dark (its layer, apply.py)
            else -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                settings.shouldUseDarkTheme = true
            }""")

    # Invisible improvements, the same spirit as desktop/layer/eubrowser.cfg
    # (eubrowser/docs/improvements.md): changed DEFAULTS only — each is still
    # a switch in Settings, and nothing a person does works differently.
    settings = "src/main/java/org/mozilla/fenix/utils/Settings.kt"
    edit(settings, "usage data off by default",
         'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = true,',
         'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = false,')
    # Stock ties its "Studies" switch (and the daily-usage ping) to the
    # usage-data switch, so those now show off by default too — Jim,
    # 2026-11-13: remote switching off on both devices, so eubrowser's
    # defaults cannot be re-flipped from outside. The switch alone does not
    # do it: see "remote switches off by default" below.
    edit(settings, "no sponsored shortcuts",
         'key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),\n            default = true,',
         'key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),\n            default = false,')
    edit(settings, "no sponsored stories",
         'defaultValue = { homescreenSections[HomeScreenSection.POCKET_SPONSORED_STORIES] == true },',
         'defaultValue = { false },')

    # A NEW TAB IS A REAL TAB (Jim, 2026-12-28): the new tab page left in front is what comes back, also after
    # Android ended the app in the background. Firefox opened on the last page read then. The rule and its test:
    # layer/home/EubrowserNewTabRule.kt, tests/new_tab_test.sh. Firefox's own setting is asked as before.
    rule = os.path.join(here, "layer", "home", "EubrowserNewTabRule.kt")
    into = os.path.join(app, "src/main/java/org/mozilla/fenix/home/eubrowser"); os.makedirs(into, exist_ok=True)
    shutil.copyfile(rule, os.path.join(into, "EubrowserNewTabRule.kt"))
    edit(settings, "a new tab left in front comes back",
         "    fun shouldStartOnHome(): Boolean {\n        return when {",
         "    fun shouldStartOnHome(): Boolean =\n"
         "        org.mozilla.fenix.home.eubrowser.EubrowserNewTabRule.onNewTabPage(lastHomeActivity, lastBrowseActivity, firefoxStartsOnHome())\n\n"
         "    private fun firefoxStartsOnHome(): Boolean {\n        return when {")

    # ONE EMPTY TAB, ALWAYS THE LAST (Jim, 2027-01-01, T60: "make empty tabs real tabs but that there can only be 1 max
    # and its the last tab of the list"). Firefox can have its new tab page as a tab (its "homepage as a new tab", off
    # in its release version); on here, and layer/home/EubrowserEmptyTabs.kt keeps the one and last. Every way to a new
    # tab goes through Firefox's addNewHomepageTab. Rules: EubrowserOneEmptyTab.kt, tests/new_tab_swipe_test.sh.
    fenix = "src/main/java/org/mozilla/fenix/"
    for name in ("EubrowserOneEmptyTab.kt", "EubrowserEmptyTabs.kt"):
        shutil.copyfile(os.path.join(here, "layer", "home", name), os.path.join(into, name))
    edit(settings, "empty tab: the new tab page is a tab",
         "default = { FxNimbus.features.homepageAsNewTab.value().enabled },", "default = { true },")
    edit(fenix + "components/Core.kt", "empty tab: one, and the last",
         "                AboutHomeMiddleware(homepageTitle",
         "                org.mozilla.fenix.home.eubrowser.EubrowserEmptyTabs(),\n                AboutHomeMiddleware(homepageTitle")
    edit(fenix + "components/usecases/FenixBrowserUseCases.kt", "empty tab: Home leaves the page's tab alone",
         "        loadUrlUseCase.invoke(url = ABOUT_HOME_URL)\n", "        addNewHomepageTab()\n")
    # A page of the history loads in the empty tab when that is in front, in a tab of its own as until now when a page is.
    edit(fenix + "library/history/HistoryFragment.kt", "empty tab: the history never loads over a page",
         "            newTab = requireComponents.settings.enableHomepageAsNewTab.not(),\n",
         "            newTab = requireComponents.core.store.state.let { s -> s.tabs.find { it.id == s.selectedTabId } }\n"
         "                ?.content?.url != \"about:home\",\n")
    edit(fenix + "library/historymetadata/controller/HistoryMetadataGroupController.kt", "empty tab: a group of the history neither",
         "        if (settings.enableHomepageAsNewTab) {\n",
         "        if (browserStore.state.tabs.find { it.id == browserStore.state.selectedTabId }?.content?.url == \"about:home\") {\n")
    private_pages(src, edit, fenix)
    home = fenix + "home/HomeFragment.kt"
    # Firefox's home screen can come up with a page's tab in front (Back from a page with nothing behind it, the phone's
    # assistant); what is typed there would load over that page. It always belongs to the empty tab.
    edit(home, "empty tab: the new tab page belongs to it (call)",
         "        super.onResume()\n\n        hideToolbar()\n", "        super.onResume()\n\n        hideToolbar()\n        belongToTheEmptyTab()\n")
    edit(home, "empty tab: the new tab page belongs to it",
         "    override fun onResume() {\n",
         """    /** eubrowser: the empty tab this page last stood for. */
    private var emptyTab: String? = null

    private fun belongToTheEmptyTab() {
        viewLifecycleOwner.lifecycleScope.launch {
            val store = requireComponents.core.store
            store.stateFlow.first { it.restoreComplete }
            if (!isResumed || findNavController().currentDestination?.id != R.id.homeFragment) return@launch
            val private = requireComponents.appStore.state.mode.isPrivate
            val search = requireComponents.appStore.state.searchState
            val selected = store.state.tabs.find { it.id == store.state.selectedTabId }
            when (
                EubrowserOneEmptyTab.shown(
                    selectedFits = selected?.content?.private == private,
                    selectedHome = selected?.content?.url == ABOUT_HOME_URL,
                    editsPage = search.isSearchActive && search.sourceTabId != null,
                    closed = emptyTab != null && store.state.tabs.none { it.id == emptyTab },
                )
            ) {
                EubrowserOneEmptyTab.Shown.RIGHT -> emptyTab = selected?.id?.takeIf { selected.content.url == ABOUT_HOME_URL }
                EubrowserOneEmptyTab.Shown.PAGE -> {
                    emptyTab = null
                    findNavController().navigate(HomeFragmentDirections.actionGlobalBrowser(null))
                }
                EubrowserOneEmptyTab.Shown.EMPTY_TAB ->
                    emptyTab = requireComponents.useCases.fenixBrowserUseCases.addNewHomepageTab(private = private)
            }
        }
    }

    override fun onResume() {
""")
    edit(home, "empty tab: imports",
         "import kotlinx.coroutines.flow.distinctUntilChanged\n",
         "import kotlinx.coroutines.flow.distinctUntilChanged\nimport kotlinx.coroutines.flow.first\n")
    edit(home, "empty tab: imports (rule)",
         "import org.mozilla.fenix.home.ui.HomeSwipeIntegration\n",
         "import org.mozilla.fenix.home.eubrowser.EubrowserOneEmptyTab\nimport org.mozilla.fenix.home.ui.HomeSwipeIntegration\n")
    # The picture of the new tab page is kept under one name, so a swipe can show it before the tab is made.
    edit(fenix + "components/HomepageThumbnailIntegration.kt", "empty tab: its picture kept",
         "            requestHomepageScreenshot(bitmap.cropToBounds(homepageContentBounds()))\n",
         """            val page = bitmap.cropToBounds(homepageContentBounds())
            context.components.core.thumbnailStorage.saveThumbnail(
                mozilla.components.concept.base.images.ImageSaveRequest(
                    org.mozilla.fenix.home.eubrowser.EUBROWSER_NEW_TAB,
                    appStore.state.mode.isPrivate,
                ),
                page,
            )
            requestHomepageScreenshot(page)
""")
    edit(fenix + "components/HomepageThumbnailIntegration.kt", "empty tab: its picture kept (import)",
         "import org.mozilla.fenix.browser.browsingmode.BrowsingMode\n",
         "import org.mozilla.fenix.browser.browsingmode.BrowsingMode\nimport org.mozilla.fenix.ext.components\n")
    edit(fenix + "browser/TabPreview.kt", "empty tab: its picture shown",
         "                ImageLoadRequest(destination.id, size, destination.content.private),\n",
         "                ImageLoadRequest(\n"
         "                    if (destination.content.url == ABOUT_HOME_URL) {\n"
         "                        org.mozilla.fenix.home.eubrowser.EUBROWSER_NEW_TAB\n"
         "                    } else {\n                        destination.id\n                    },\n"
         "                    size,\n                    destination.content.private,\n                ),\n")

    # THE SWIPES ON THE BAR, ON A NEW TAB TOO (Jim, T60). Sideways: Firefox's own (ToolbarHorizontalGesturesHandler),
    # which it has on a new tab page that is a tab. And past the last tab it goes to the empty one, made by the swipe
    # where there is none (Jim: "swiping to the right from the very last open tab can be a shortcut to new tab").
    side = fenix + "components/toolbar/gestures/ToolbarHorizontalGesturesHandler.kt"
    edit(side, "sideways swipe: may go past the last tab",
         "    private val onTabSwitched: (TabSessionState) -> Unit = {},\n) : SwipeGestureListener {",
         "    private val onTabSwitched: (TabSessionState) -> Unit = {},\n"
         "    private val addEmptyTab: (Boolean) -> Unit,\n) : SwipeGestureListener {")
    edit(side, "sideways swipe: past the last tab, the empty one",
         "                Destination.Tab(tabs.elementAt(index))\n            } else {\n",
         """                Destination.Tab(tabs.elementAt(index))
            } else if (index == tabs.count() && currentTab.content.url != "about:home") {
                Destination.Tab(
                    mozilla.components.browser.state.state.createTab(
                        url = "about:home",
                        private = currentTab.content.private,
                        id = org.mozilla.fenix.home.eubrowser.EUBROWSER_NEW_TAB,
                    )
                )
            } else {
""")
    edit(side, "sideways swipe: lands on the empty one",
         "                    selectTabUseCase(tab.id)\n",
         """                    if (tab.id == org.mozilla.fenix.home.eubrowser.EUBROWSER_NEW_TAB) {
                        addEmptyTab(tab.content.private)
                    } else {
                        selectTabUseCase(tab.id)
                    }
""")
    edit(fenix + "browser/BrowserFragment.kt", "sideways swipe: a page may go past the last tab",
         "                    selectTabUseCase = components.useCases.tabsUseCases.selectTab,\n                    onSwipeStarted",
         "                    selectTabUseCase = components.useCases.tabsUseCases.selectTab,\n"
         "                    addEmptyTab = { components.useCases.fenixBrowserUseCases.addNewHomepageTab(private = it) },\n"
         "                    onSwipeStarted")
    edit(fenix + "home/ui/HomeSwipeIntegration.kt", "sideways swipe: the new tab page is the last",
         "                onSwipeStarted = {},\n", "                onSwipeStarted = {},\n                addEmptyTab = {},\n")
    # Up and down: on a page a swipe up on the bar with the
    # tab icon (down, on an address bar at the top) opens the tabs: Firefox's ToolbarVerticalGesturesHandler. Firefox
    # never gives it to the new tab page, whose bars are no views of their own. The same handler is given their places
    # there, and keeps reading the views on a page. Its switch is Firefox's own (Settings > Customize).
    # tests/new_tab_swipe_test.sh.
    swipe = "src/main/java/org/mozilla/fenix/components/toolbar/gestures/ToolbarVerticalGesturesHandler.kt"
    edit(swipe, "tabs swipe: takes the bars' places",
         "    private val navController: NavController,\n) : SwipeGestureListener {",
         "    private val navController: NavController,\n"
         "    private val toolbarLayoutRect: () -> android.graphics.Rect? = { toolbarLayout.getRectWithScreenLocation() },\n"
         "    private val navBarLayoutRect: () -> android.graphics.Rect? = { navBarLayout?.getRectWithScreenLocation() },\n"
         ") : SwipeGestureListener {")
    edit(swipe, "tabs swipe: started on a bar",
         "    private fun PointF.isInTarget(target: View?) = target?.getRectWithScreenLocation()?.contains(toPoint()) == true",
         "    private fun PointF.isInTarget(target: android.graphics.Rect?) = target?.contains(toPoint()) == true")
    edit(swipe, "tabs swipe: on the navigation bar", "isInTarget(navBarLayout)", "isInTarget(navBarLayoutRect())")
    edit(swipe, "tabs swipe: on the address bar", "isInTarget(toolbarLayout)", "isInTarget(toolbarLayoutRect())")
    edit(swipe, "tabs swipe: how far", "target.height / TOOLBAR", "target.height() / TOOLBAR")
    edit(swipe, "tabs swipe: which bar",
         "        when ((navBarLayout?.height ?: 0) > 0) {\n            true -> navBarLayout\n            else -> toolbarLayout\n",
         "        when ((navBarLayoutRect()?.height() ?: 0) > 0) {\n            true -> navBarLayoutRect()\n            else -> toolbarLayoutRect()\n")
    edit(home, "new tab: sideways, never over the suggestions while typing",
         "                toolbarLayoutRect = { toolbarBoundsInRoot.toScreenRect(contentLayout) },\n                tabPreview",
         "                toolbarLayoutRect = {\n"
         "                    toolbarBoundsInRoot.toScreenRect(contentLayout)\n"
         "                        .takeUnless { requireComponents.appStore.state.searchState.isSearchActive }\n"
         "                },\n                tabPreview")
    edit(home, "new tab: the bars feel a swipe",
         "            if (isToolbarSwipeToSwitchTabsEnabled()) {\n                wrapInSwipeLayout(",
         "            if (isToolbarSwipeEnabled()) {\n                wrapInSwipeLayout(")
    edit(home, "new tab: the neighbour's picture only where it is used",
         "            addView(\n                TabPreview(context)",
         "            if (isToolbarSwipeToSwitchTabsEnabled()) addView(\n                TabPreview(context)")
    edit(home, "new tab: where the bars stand",
         "remember { isToolbarSwipeToSwitchTabsEnabled() }", "remember { isToolbarSwipeEnabled() }")
    edit(home, "new tab: a swipe opens the tabs (call)",
         "        initSwipeToSwitchTabs(view)\n", "        initSwipeToSwitchTabs(view)\n        initSwipeToShowTabs(view)\n")
    edit(home, "new tab: a swipe opens the tabs",
         "    private fun Rect?.toScreenRect(contentLayout: ComposeView): Rect? {",
         """    /** eubrowser: either of Firefox's two swipes on the bars is on. */
    private fun isToolbarSwipeEnabled(): Boolean =
        isToolbarSwipeToSwitchTabsEnabled() || requireComponents.settings.isSwipeToolbarToShowTabsEnabled

    /** eubrowser: the swipe that opens the tabs on a page (BrowserFragment.setupToolbarSwipeBehavior), here too. */
    private fun initSwipeToShowTabs(view: View) {
        if (!requireComponents.settings.isSwipeToolbarToShowTabsEnabled) return
        val gestureLayout = view as? SwipeGestureLayout ?: return
        val contentLayout = homepageComposeView ?: return
        gestureLayout.addGestureListener(
            org.mozilla.fenix.components.toolbar.gestures.ToolbarVerticalGesturesHandler(
                appStore = requireComponents.appStore,
                toolbarLayout = contentLayout,
                navBarLayout = null,
                toolbarPosition = requireComponents.settings.toolbarPosition,
                navController = findNavController(),
                toolbarLayoutRect = { toolbarBoundsInRoot.toScreenRect(contentLayout) },
                navBarLayoutRect = { navbarBoundsInRoot.toScreenRect(contentLayout) },
            )
        )
    }

    private fun Rect?.toScreenRect(contentLayout: ComposeView): Rect? {""")

    # A QUIET FIRST RUN (2026-11-16, first run on a real phone showed "Welcome
    # to Firefox", Firefox's terms card and an unasked "Set as default
    # browser?"). The person just starts using eubrowser, as on desktop.
    #
    # Firefox's onboarding is not shown: a fresh install starts in the state
    # Firefox itself calls "onboarded" (the same flag its own flow sets at the
    # end), so nothing downstream waits for it (search widget, shortcuts).
    # Mozilla's Terms of Use are NOT accepted on the person's behalf — the
    # "accepted" setting stays false; Firefox's later terms prompt is off by
    # default in its own feature manifest (terms-of-use-prompt.enabled false).
    java = "src/main/java/org/mozilla/fenix/"
    edit(java + "onboarding/FenixOnboarding.kt", "first run: no Firefox onboarding",
         "private var onboardedVersion by intPreference(LAST_VERSION_ONBOARDING_KEY, default = 0)",
         "private var onboardedVersion by intPreference(LAST_VERSION_ONBOARDING_KEY, default = CURRENT_ONBOARDING_VERSION)")
    # The days-2/3/5/7 follow-ups (default-browser role request twice, a sync
    # card, a VPN prompt) never start — also for an install that did go
    # through Firefox's onboarding in an earlier build. While they count as
    # "not finished", Firefox also holds back its own repeating default-browser
    # ask, its rate-the-app prompt and its wallpaper pop-up.
    edit(java + "onboarding/continuous/ContinuousOnboardingStageProvider.kt", "first run: no follow-up days",
         """            if (onboardingCompletedTimestamp == -1L) {
                logger.info("Initial onboarding has not been completed.")""",
         """            if (EUBROWSER_NO_FOLLOW_UPS || onboardingCompletedTimestamp == -1L) {
                logger.info("Initial onboarding has not been completed.")""")
    edit(java + "onboarding/continuous/ContinuousOnboardingStageProvider.kt", "first run: no follow-up days (switch)",
         "private const val ONE_DAY = 1L\n",
         "/** eubrowser: the follow-up onboarding days are never shown. */\n"
         "private const val EUBROWSER_NO_FOLLOW_UPS = true\n\nprivate const val ONE_DAY = 1L\n")
    # Never asks to be the default browser by itself (Settings has the switch).
    edit("nimbus.fml.yaml", "never asks to be the default browser",
         "        description: Whether or not to enable the default browser prompt.\n        type: Boolean\n        default: true\n",
         "        description: Whether or not to enable the default browser prompt.\n        type: Boolean\n        default: false\n",
         ("  default-browser-prompt:\n", "  email-masks:\n"))
    edit(settings, "no default-browser banner in the menu",
         "key = appContext.getPreferenceKey(R.string.pref_key_show_menu_banner),\n            default = true,",
         "key = appContext.getPreferenceKey(R.string.pref_key_show_menu_banner),\n            default = false,")
    edit("messaging-evergreen-messages.fml.yaml", "no default-browser notification on day 3",
         """        # This message displays as a 'push' notification, asking the user to set Firefox as the default.
        # It is triggered three days after install.
        - value:
            messages:
              default-browser-notification:
                title: nimbus_notification_default_browser_title
                text: nimbus_notification_default_browser_text
                surface: notification
                style: NOTIFICATION
                trigger-if-all:
                  - DAY_3_AFTER_INSTALL
                exclude-if-any:
                  - I_AM_DEFAULT_BROWSER
                action: MAKE_DEFAULT_BROWSER

""", "")
    # Remote switching really off. The usage-data default above only turns
    # Firefox's own "Studies" switch off in Settings; the experiments library
    # underneath keeps its own two answers (studies, and "remote improvements"
    # = staged rollouts), both ON until told otherwise — stock Firefox tells it
    # from the onboarding card we no longer show. So tell it once, on the
    # first start: both off. After that the two Settings switches own them.
    edit(java + "experiments/NimbusSetup.kt", "remote switches off by default",
         """        .also { nimbusApi ->
            nimbusApi.recordIsReady(FxNimbus.features.nimbusIsReady.value().eventCount)
""",
         """        .also { nimbusApi ->
            nimbusApi.recordIsReady(FxNimbus.features.nimbusIsReady.value().eventCount)
            // eubrowser: studies and remote improvements start OFF (once; afterwards Settings decides).
            if (!settings.preferences.getBoolean(EUBROWSER_REMOTE_DEFAULT_APPLIED, false)) {
                nimbusApi.experimentParticipation = false
                nimbusApi.rolloutParticipation = false
                settings.preferences.edit().putBoolean(EUBROWSER_REMOTE_DEFAULT_APPLIED, true).apply()
            }
""")
    edit(java + "experiments/NimbusSetup.kt", "remote switches off by default (key)",
         'private val logger = Logger("service/Nimbus")\n',
         'private val logger = Logger("service/Nimbus")\n\n'
         '/** eubrowser: set once the off-by-default answer for studies and remote improvements has been given. */\n'
         'private const val EUBROWSER_REMOTE_DEFAULT_APPLIED = "eubrowser.remote_switches_default_applied"\n')

    # …and so that turning rollouts off takes nothing away: the Firefox 160
    # release itself carries three finished rollouts (res/raw/initial_experiments.json,
    # 100 % of people) that switch shipped features on. With rollouts off they
    # would be missing here, so their values become the plain defaults.
    # (The fourth, tab groups, and shake-to-summarize are already on in the manifest.)
    edit("nimbus.fml.yaml", "as in Firefox: drag tabs into groups",
         "      - channel: release\n        value:\n          enabled: false\n", "      - channel: release\n        value:\n          enabled: true\n",
         ("  tab-groups-drag-and-drop:\n", "  tab-groups-onboarding:\n"))
    edit("nimbus.fml.yaml", "as in Firefox: import bookmarks",
         "        description: If true, the import bookmarks feature will be enabled.\n        default: false\n",
         "        description: If true, the import bookmarks feature will be enabled.\n        default: true\n",
         ("  import-bookmarks:\n", "  setup-checklist:\n"))
    edit("nimbus.fml.yaml", "as in Firefox: voice search in the address bar",
         "        type: Boolean\n        default: false\n", "        type: Boolean\n        default: true\n",
         ("  voice-search-in-display-mode:\n", "  homepage-weather-widget:\n"))

    # NO VOICE SEARCH BUTTON BY DEFAULT (Jim, 2026-11-26: "take out audio
    # search in eubrowser mobile, it accidentally taps too often … they can get
    # it from their keyboard if needed anyway"). The microphone in the address
    # bar and the search bar starts off; Settings › Search › "Show voice search"
    # is still the person's switch, and a switch already set stays theirs. Both
    # defaults move: Settings.kt's (read everywhere the button is drawn) and the
    # switch's own (opening that Settings page would otherwise write "on").
    edit(settings, "no voice search button by default",
         "appContext.getPreferenceKey(R.string.pref_key_show_voice_search),\n            default = true,",
         "appContext.getPreferenceKey(R.string.pref_key_show_voice_search),\n            default = false,")
    edit("src/main/res/xml/search_settings_preferences.xml", "no voice search button by default (the switch)",
         'android:defaultValue="true"\n            android:key="@string/pref_key_show_voice_search"\n',
         'android:defaultValue="false"\n            android:key="@string/pref_key_show_voice_search"\n')

    # THE HOME SCREEN (Jim, 2026-11-22: "a simple eusuite style grid would be
    # a great thing to have here", "some balance is possible"). Firefox's home
    # is a column of sections; its first, the shortcuts, becomes OUR grid of
    # the same sites (pinned, then most visited; never a paid one): family
    # tiles, a hold on empty grid space to arrange (move, take off, add back,
    # add a bookmark or a site, suggested arrangement, undo). All of it is in
    # layer/home/EubrowserHomeGrid.kt, which takes exactly what Firefox's own
    # section took, so the edit to Firefox's file is the call's name and one
    # import, and that an empty list still shows it (its line says how to add). Firefox's section and everything it used stay in the source.
    # The other sections keep their switches in Settings > Homepage and start
    # OFF, so out of the box the home is the search bar and the grid: "jump
    # back in", the trackers-blocked card and the stories button (Mozilla's
    # content service) were on; bookmarks and recently visited already
    # started off. A switch the person already set is theirs and stays.
    if HOME_GRID:
        ours = os.path.join(here, "layer", "home", "EubrowserHomeGrid.kt")
        if not os.path.isfile(ours): sys.exit(f"eubrowser layer: the home grid's source is missing: {ours}")
        into = os.path.join(app, java, "home", "eubrowser"); os.makedirs(into, exist_ok=True)
        shutil.copyfile(ours, os.path.join(into, "EubrowserHomeGrid.kt"))
        print("  · home grid: our file laid")
        edit(java + "home/ui/Homepage.kt", "home grid: in place of the shortcuts section",
             "                                TopSitesSection(\n                                    state = topSiteState,\n",
             "                                EubrowserHomeGrid(\n                                    state = topSiteState,\n")
        edit(java + "home/ui/Homepage.kt", "home grid: import",
             "import org.mozilla.fenix.home.fake.FakeHomepagePreview\n",
             "import org.mozilla.fenix.home.eubrowser.EubrowserHomeGrid\nimport org.mozilla.fenix.home.fake.FakeHomepagePreview\n")
        # With no site at all Firefox leaves the whole section out; the grid then says in one line how to add one.
        edit(java + "home/topsites/TopSiteState.kt", "home grid: there on an empty home too",
             ".takeIf { settings.showTopSitesFeature && it.isNotEmpty() }", ".takeIf { settings.showTopSitesFeature }")
        edit("nimbus.fml.yaml", "home: the other sections start off",
             '            "top-sites": true,\n            "jump-back-in": true,\n            "pocket": true,\n            "pocket-sponsored-stories": true,\n'
             '            "synced-tabs": true,\n            "collections": true,\n            "privacy-report": true,\n',
             '            "top-sites": true,\n            "jump-back-in": false,\n            "pocket": false,\n            "pocket-sponsored-stories": false,\n'
             '            "synced-tabs": true,\n            "collections": true,\n            "privacy-report": false,\n')
    else:
        print("  · home grid: NOT laid (EUBROWSER_HOME_GRID=0), the home is Firefox's own")

    # THE NAME, EVERYWHERE THE APP SPEAKS. Firefox's texts name the app two
    # ways: through a placeholder (fixed by the two name strings in
    # static_strings.xml) and literally, "Firefox", in ~65 texts × 130
    # languages. Both are swept here: every text, every language. What stays
    # "Firefox" is listed in KEEP_FIREFOX — texts about Firefox on the
    # person's OTHER devices and Mozilla's own help page, where it is true.
    rename_firefox(os.path.join(app, "src", "main", "res"))
    # About: "<app> is produced by Mozilla" would now be false.
    edit(java + "settings/about/AboutFragment.kt", "about: who makes what",
         "val content = getString(R.string.about_content, appName)",
         'val content = "eubrowser is built on Firefox. " + getString(R.string.about_content, "Firefox")')

    # THE LONG-PRESS MENU OF A LINK (Jim, 2026-11-14): "Open link in new tab"
    # GOES THERE at once; a new "Open link in background tab" opens it and
    # stays put (what Firefox's "new tab" did, with its "Switch" note); "Open
    # link in private tab" is untouched — it already opens in the background.
    cm = os.path.join(src, CONTEXT_MENU, "src", "main")
    kt = "java/mozilla/components/feature/contextmenu/ContextMenuCandidate.kt"
    new_tab = ("fun createOpenInNewTabCandidate(", "fun createOpenInPrivateTabCandidate(")
    stays = """                action = { parent, hitResult ->
                    val tab =
                        tabsUseCases.addTab(
                            hitResult.getLink(),
                            selectTab = false,
                            startLoading = true,
                            textDirectiveUserActivation = true,
                            parentId = parent.id,
                            contextId = parent.contextId,
                        )

                    snackbarDelegate.show(
                        snackBarParentView = snackBarParentView,
                        text = R.string.mozac_feature_contextmenu_snackbar_new_tab_opened,
                        duration = Snackbar.LENGTH_LONG,
                        action = R.string.mozac_feature_contextmenu_snackbar_action_switch,
                    ) {
                        tabsUseCases.selectTab(tab)
                    }
                },
"""
    goes = """                action = { parent, hitResult ->
                    tabsUseCases.addTab(
                        hitResult.getLink(),
                        selectTab = true,
                        startLoading = true,
                        textDirectiveUserActivation = true,
                        parentId = parent.id,
                        contextId = parent.contextId,
                    )
                },
"""
    edit(kt, "link menu: new tab goes there", stays, goes, new_tab, base=cm)
    # the note is no longer shown, so its two parameters are unused — and this build fails on warnings
    edit(kt, "link menu: new tab (unused note)", "        fun createOpenInNewTabCandidate(",
         '        @Suppress("UNUSED_PARAMETER")\n        fun createOpenInNewTabCandidate(', base=cm)
    background = """        /**
         * Context Menu item: "Open Link in Background Tab" (eubrowser): opens the link in a new tab
         * and stays on the current one, with a note offering to switch.
         */
        fun createOpenInBackgroundTabCandidate(
            context: Context,
            tabsUseCases: TabsUseCases,
            snackBarParentView: View,
            snackbarDelegate: SnackbarDelegate = DefaultSnackbarDelegate(),
            additionalValidation: (SessionState, HitResult) -> Boolean = { _, _ -> true },
        ) =
            ContextMenuCandidate(
                id = "eubrowser.feature.contextmenu.open_in_background_tab",
                label = context.getString(R.string.mozac_feature_contextmenu_open_link_in_background_tab),
                showFor = { tab, hitResult ->
                    tab.isUrlSchemeAllowed(hitResult.getLink()) &&
                        hitResult.isHttpLink() &&
                        !tab.content.private &&
                        additionalValidation(tab, hitResult)
                },
""" + stays + """            )

"""
    marker = '        /**\n         * Context Menu item: "Open Link in Private Tab".\n'
    edit(kt, "link menu: background tab item", marker, background + marker, base=cm)
    listed = """createOpenInNewTabCandidate(
{i}    context,
{i}    tabsUseCases,
{i}    snackBarParentView,
{i}    snackbarDelegate,
{i}),
"""
    def with_background(i): return listed.format(i=i) + i + listed.format(i=i).replace("createOpenInNewTabCandidate", "createOpenInBackgroundTabCandidate")
    edit(kt, "link menu: listed (shared)", listed.format(i=" " * 16), with_background(" " * 16), base=cm)
    edit("res/values/strings.xml", "link menu: label",
         '<string name="mozac_feature_contextmenu_open_link_in_new_tab">Open link in new tab</string>\n',
         '<string name="mozac_feature_contextmenu_open_link_in_new_tab">Open link in new tab</string>\n'
         '    <string name="mozac_feature_contextmenu_open_link_in_background_tab" translatable="false">Open link in background tab</string>\n', base=cm)
    share = "src/main/java/org/mozilla/fenix/browser/NativeShareSheetContextMenuCandidate.kt"
    edit(share, "link menu: listed (app)", listed.format(i=" " * 12), with_background(" " * 12))
    imp = "import mozilla.components.feature.contextmenu.ContextMenuCandidate.Companion.createOpenImageInNewTabCandidate\n"
    edit(share, "link menu: import", imp, imp + "import mozilla.components.feature.contextmenu.ContextMenuCandidate.Companion.createOpenInBackgroundTabCandidate\n")

    # THE MARK, wherever Firefox's logo stood. One drawing (eubrowser/art/mark.xml,
    # 108-unit adaptive-icon space): the launcher takes it whole; everything
    # else takes its ink box (INK) so the mark fills the picture.
    mark = os.path.join(art, "mark.xml"); xml = open(mark, encoding="utf-8").read()
    res = os.path.join(app, "src", "release", "res")
    def overlay(folder, name, content):
        """A resource of ours in the release variant; it must be replacing one Firefox ships under that name."""
        stem = name.rsplit(".", 1)[0]
        shipped = [os.path.join(r, f) for root in (os.path.join(app, "src"), os.path.join(src, "mobile/android/android-components/components/ui/icons/src/main/res"))
                   for r, _, fs in os.walk(root) for f in fs if f.rsplit(".", 1)[0] == stem and os.sep + "res" + os.sep in os.path.join(r, f)]
        if not shipped: sys.exit(f"eubrowser layer: Firefox no longer has a picture called '{stem}' — nothing to replace. Firefox changed here.")
        os.makedirs(os.path.join(res, folder), exist_ok=True)
        path = os.path.join(res, folder, name)
        if isinstance(content, str): open(path, "w", encoding="utf-8").write(content)
        else: content.save(path, "WEBP", lossless=True)
    for f in ("ic_launcher_foreground.xml", "ic_launcher_monochrome.xml"):
        overlay("drawable", f, xml)
    # The launcher bitmaps older phones take: the family's one icon standard (scripts/family_icons.py,
    # docs/LAUNCHER_AND_ICONS.md §7), the same tile and mark size as every family icon.
    sys.path.insert(0, art); sys.path.insert(0, os.path.join(art, "..", "..", "eumaps", "art"))
    sys.path.insert(0, os.path.join(art, "..", "..", "scripts"))
    import cairo, io, build_icon as B, family_icons as F
    from PIL import Image, ImageDraw, ImageFont
    for d, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        for f, radius in (("ic_launcher.webp", F.RADIUS), ("ic_launcher_round.webp", 0.5)):
            path = os.path.join(res, f"mipmap-{d}", f)
            assert os.path.isfile(path), f"launcher bitmap moved: {path}"
            buf = io.BytesIO(); F.tile(mark, px, radius=radius).write_to_png(buf); buf.seek(0)
            Image.open(buf).save(path, "WEBP", lossless=True)
    print("  · launcher icon")

    # Vectors: the mark cropped to its ink (in colour), and the same in plain
    # white for places the system tints or that sit on a coloured ground.
    # left, top, side of the square the drawing fills (dots included), measured on the drawing as made
    # and carried through mark.xml's eu_standard group (the mark's size to the family standard)
    INK = F.standard_square(mark, 24.7, 28.9, 62.0)
    head, body = xml.split(">", 1); body = body.rsplit("</vector>", 1)[0]
    assert head.startswith("<vector ") and 'android:viewportWidth="108"' in head and "<path" in body, "mark.xml is not the 108-unit vector this expects"
    white, n = re.subn(r'><aapt:attr name="android:fillColor">.*?</aapt:attr></path>', ' android:fillColor="#FFFFFF" />', body, flags=re.S)
    white, m = re.subn(r'android:fillColor="#[0-9A-Fa-f]{6}"', 'android:fillColor="#FFFFFF"', white)
    assert n >= 1 and m > n and "gradient" not in white, "mark.xml: could not make the one-colour mark"
    def cropped(dp, paths):
        return ('<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
                f'android:width="{dp}dp" android:height="{dp}dp" android:viewportWidth="{INK[2]}" android:viewportHeight="{INK[2]}">\n'
                f'<group android:translateX="{-INK[0]}" android:translateY="{-INK[1]}">{paths}</group>\n</vector>\n')
    overlay("drawable", "ic_firefox.xml", cropped(48, body))                 # menu, tab strip, tab thumbnails, search widget, custom-tab menu
    overlay("drawable", "expressive_firefox.xml", cropped(35, body))         # trackers-blocked card, the middle of a shared QR code
    overlay("drawable", "mozac_ic_logo_firefox_24.xml", cropped(24, body))   # Firefox's shared menu/promo/summary icon (overrides the library's)
    overlay("drawable", "ic_status_logo.xml", cropped(24, white))            # the small icon of every notification
    overlay("drawable", "ic_splash_logo.xml", xml)                           # the opening screen (the system masks it like a launcher icon)
    overlay("drawable", "ic_launcher_private_foreground.xml", head + ">" + white + "</vector>\n")   # the "private browsing" home-screen shortcut
    print("  · the mark for Firefox's logo (menu, notifications, splash, private shortcut)")

    # Bitmaps: the home wordmark (mark + the word, separately), the About
    # header (mark and word in one picture) and the search widget's preview.
    font_file = "/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf"
    if not os.path.isfile(font_file): sys.exit(f"eubrowser layer: the wordmark's font is missing: {font_file}")
    def draw_mark(c, x, y, side):
        c.save(); c.translate(x, y); c.scale(side / INK[2], side / INK[2]); c.translate(-INK[0], -INK[1])
        F.draw(c, F.load(mark)); c.restore()
    def picture(w, h, paint):
        s = cairo.ImageSurface(cairo.FORMAT_ARGB32, w, h); paint(cairo.Context(s))
        buf = io.BytesIO(); s.write_to_png(buf); buf.seek(0)
        return Image.open(buf).convert("RGBA")
    def word(text, height, rgb):
        """`text` in the wordmark's face, its tallest letter exactly `height` px, in one colour on nothing."""
        size = height * 2
        for _ in range(2):   # measure, then correct the size so the ink is `height` tall
            font = ImageFont.truetype(font_file, max(4, round(size)))
            l, t_, r, b_ = font.getbbox(text); size *= height / (b_ - t_)
        font = ImageFont.truetype(font_file, max(4, round(size))); l, t_, r, b_ = font.getbbox(text)
        mask = Image.new("L", (r - l + 2, b_ - t_ + 2), 0)
        ImageDraw.Draw(mask).text((1 - l, 1 - t_), text, fill=255, font=font)
        out = Image.new("RGBA", mask.size, rgb + (0,)); out.putalpha(mask)
        return out
    INKC, PAPER = (0x15, 0x14, 0x1A), (0xFB, 0xFB, 0xFE)   # Firefox's own dark and light text colours
    overlay("drawable-nodpi", "ic_wordmark_logo.webp", picture(160, 160, lambda c: draw_mark(c, 0, 0, 160)))
    overlay("drawable-nodpi", "ic_wordmark_text_normal.webp", word("eubrowser", 93, INKC))
    overlay("drawable-nodpi", "ic_wordmark_text_private.webp", word("eubrowser", 93, PAPER))
    for d, k in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
        for name, rgb in (("ic_logo_wordmark_normal.webp", INKC), ("ic_logo_wordmark_private.webp", PAPER)):
            h = round(80 * k); w_ = word("eubrowser", round(h * 0.42), rgb)
            pic = picture(h + round(h * 0.16) + w_.size[0], h, lambda c: draw_mark(c, 0, 0, h))
            pic.alpha_composite(w_, (h + round(h * 0.16), (h - w_.size[1]) // 2 + round(h * 0.02)))
            overlay(f"drawable-{d}", name, pic)
        if d == "xxxhdpi": continue   # Firefox ships the widget preview in four densities
        W, H = round(338 * k), round(60 * k)
        def bar(c, k=k, W=W, H=H):
            B.rounded_rect(c, 8 * k, 4 * k, W - 16 * k, H - 12 * k, 12 * k); c.set_source_rgb(0xF9 / 255, 0xF9 / 255, 0xFB / 255); c.fill()
            draw_mark(c, 20 * k, 13 * k, 30 * k)
        pic = picture(W, H, bar); hint = word("Search the web", round(14.5 * k), INKC)
        pic.alpha_composite(hint, (round(66 * k), (H - round(8 * k) - hint.size[1]) // 2 + round(2 * k)))
        overlay(f"drawable-{d}", "fenix_search_widget.webp", pic)
    print("  · wordmark (home, About), search-widget preview")
    # A SITE TRANSLATED ONCE STAYS TRANSLATED (Jim, 2026-12-17). Two files of ours beside Firefox's translation
    # screens, and one line that lets them hear what the tabs do. The rules and their test: layer/translate,
    # tests/translate_site_test.sh; the desktop's are desktop/layer/menu/EubrowserTranslateSites.sys.mjs.
    into = os.path.join(app, "src/main/java/org/mozilla/fenix/translations")
    for name in ("EubrowserTranslateCore.kt", "EubrowserTranslateSites.kt"):
        shutil.copyfile(os.path.join(here, "layer", "translate", name), os.path.join(into, name))
    core = "src/main/java/org/mozilla/fenix/components/Core.kt"
    edit(core, "a site stays translated (import)", "import org.mozilla.fenix.translations.TranslationsEnabledSettings\n",
         "import org.mozilla.fenix.translations.EubrowserTranslateSites\nimport org.mozilla.fenix.translations.TranslationsEnabledSettings\n")
    edit(core, "a site stays translated", "                AboutHomeMiddleware(homepageTitle", "                EubrowserTranslateSites(context),\n                AboutHomeMiddleware(homepageTitle")
    # "FIND AN ARCHIVED VERSION" (Jim, 2026-12-27), under "Translate page" in the page's menu: two files of ours
    # beside the menu's own items and one line that shows the item. The rule and its test: layer/archive,
    # tests/archive_test.sh; the desktop's is desktop/layer/menu/EubrowserArchive.sys.mjs.
    into = os.path.join(app, "src/main/java/org/mozilla/fenix/components/menu/compose")
    for name in ("EubrowserArchiveCore.kt", "EubrowserArchiveMenuItem.kt"):
        shutil.copyfile(os.path.join(here, "layer", "archive", name), os.path.join(into, name))
    edit("src/main/java/org/mozilla/fenix/components/menu/compose/MoreSettingsSubmenu.kt", "find an archived version, under Translate page",
         "        TranslationMenuItem(\n            translationInfo = translationInfo,\n            isReaderViewActive = isReaderViewActive,\n        )\n        SummarizationMenuItem(\n",
         "        TranslationMenuItem(\n            translationInfo = translationInfo,\n            isReaderViewActive = isReaderViewActive,\n        )\n        EubrowserArchiveMenuItem() // eubrowser\n        SummarizationMenuItem(\n")
    # The sheet knows what language you read: "to" is the app's own where Firefox leaves it at "Choose a language"
    # (a page it could not tell, or took to be in your language already); "from" is then left open to choose.
    sheet = "src/main/java/org/mozilla/fenix/translations/TranslationsDialogBinding.kt"
    edit(sheet, "the sheet's to",
         "sessionTranslationsState.translationEngineState?.initialToLanguage(translateToLanguages)\n",
         # (also where Firefox has said nothing at all of the page yet: Jim, "even if browser hasnt detected")
         "sessionTranslationsState.translationEngineState?.initialToLanguage(translateToLanguages) ?: reading\n")
    edit(sheet, "the sheet's from",
         """                val fromSelected =
                    sessionTranslationsState.translationEngineState?.initialFromLanguage(translateFromLanguages)
""",
         """                val reading = translateToLanguages?.find { sameLanguage(it.code, Locale.getDefault().toLanguageTag()) }
                val fromSelected =
                    sessionTranslationsState.translationEngineState?.initialFromLanguage(translateFromLanguages)
                        ?.takeUnless { !sessionTranslationsState.isTranslated && sameLanguage(it.code, reading?.code) }
""")
    tide(app, edit)
    logins(app, edit)
    print("eubrowser layer laid over", os.path.relpath(app))


def tide(app, edit):
    """THE TIDE (Jim, 2026-11-18: "day/night and seasonal variation in tones … each app deserves them"; eu-look
    EuTide): the grounds of eubrowser's own screens follow the day and the seasons, on unless Settings › Customize ›
    "Tones follow the day and seasons" is turned off. Web pages keep their own colours; a private tab, the OLED theme
    and a chosen wallpaper are never moved.
      LAYER-ONLY (layer/tide): EubrowserTide.kt (the recipe, a faithful copy of EuTide; tests/tide_test.sh proves it
      answers the same), EubrowserTideTheme.kt (the Compose screens), EubrowserTones.kt + the generated overlays
      (eubrowser_tide_styles.xml, EubrowserTideStyles.kt; the View screens and the window's ground), the switch
      (EubrowserTonesSetting.kt + its texts) and the family door (EubrowserFamilyProvider.kt: "hello", "tones").
      PATCHES (one line each): FirefoxTheme's content goes through EubrowserTideOver; ThemeManager lays the overlay
      as it sets the activity's theme; the home's window ground (HomepageEdgeToEdgeFeature); the switch under the
      themes (CustomizationFragment); the door and the family's signature-level FAMILY_SEAM in the manifest."""
    ours = os.path.join(here, "layer", "tide")
    main_ = os.path.join(app, "src", "main")
    theme = os.path.join(main_, "java/org/mozilla/fenix/theme")
    for name in ("EubrowserTide.kt", "EubrowserTideTheme.kt", "EubrowserTones.kt", "EubrowserTideStyles.kt", "EubrowserFamilyProvider.kt"):
        shutil.copyfile(os.path.join(ours, name), os.path.join(theme, name))
    shutil.copyfile(os.path.join(ours, "EubrowserTonesSetting.kt"), os.path.join(main_, "java/org/mozilla/fenix/settings/EubrowserTonesSetting.kt"))
    shutil.copyfile(os.path.join(ours, "eubrowser_tide_styles.xml"), os.path.join(main_, "res/values/eubrowser_tide_styles.xml"))
    for values in ("values", "values-de", "values-fr", "values-ja"):
        os.makedirs(os.path.join(main_, "res", values), exist_ok=True)
        shutil.copyfile(os.path.join(ours, "res", values, "eubrowser_tones_strings.xml"), os.path.join(main_, "res", values, "eubrowser_tones_strings.xml"))
    print("  · the tide: our files laid")
    java = "src/main/java/org/mozilla/fenix/"
    edit(java + "theme/FirefoxTheme.kt", "the tide: every Compose screen",
         "            gradients = gradients,\n            content = content,\n",
         "            gradients = gradients,\n"
         "            content = { EubrowserTideOver(theme, content) }, // eubrowser: the family's tide moves the grounds (layer file)\n")
    edit(java + "theme/ThemeManager.kt", "the tide: the activity's theme (View screens)",
         "        activity.setTheme(currentThemeResource)\n",
         "        activity.setTheme(currentThemeResource)\n"
         "        EubrowserTones.tide(activity, activity.theme) // eubrowser: today's grounds over the theme (layer file)\n")
    edit(java + "home/HomepageEdgeToEdgeFeature.kt", "the tide: the window's ground behind the home",
         "        activity.window?.setBackgroundDrawableResource(\n",
         "        // eubrowser: the same ground moved by the family's tide (layer file); else Firefox's own, as before\n"
         "        if (!isPrivateMode && org.mozilla.fenix.theme.EubrowserTones.window(activity, background == Background.HomeEdgeToEdge)) return\n"
         "        activity.window?.setBackgroundDrawableResource(\n")
    edit(java + "settings/CustomizationFragment.kt", "the tide: the switch",
         "        setPreferencesFromResource(R.xml.customization_preferences, rootKey)\n",
         "        setPreferencesFromResource(R.xml.customization_preferences, rootKey)\n"
         "        EubrowserTonesSetting.settings(this) // eubrowser: \"Tones follow the day and seasons\" (layer file)\n")
    edit("src/main/AndroidManifest.xml", "the family door: FAMILY_SEAM",
         '    <uses-permission android:name="android.permission.INTERNET" />\n',
         '    <uses-permission android:name="android.permission.INTERNET" />\n'
         '    <!-- eubrowser: the eu family\'s own door, signature-level (granted silently, only to apps signed with the family\'s key;\n'
         '         never asked of a person; reaches nothing but the family\'s doors). The same definition every family app carries. -->\n'
         '    <permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="signature" />\n'
         '    <uses-permission android:name="com.eumeter.permission.FAMILY_SEAM" />\n')
    edit("src/main/AndroidManifest.xml", "the family door: the provider",
         '        <provider\n            android:name=".components.LensFileProvider"\n',
         '        <!-- eubrowser: the family\'s door (EubrowserFamilyProvider: "hello", "tones"; layer file) -->\n'
         '        <provider\n'
         '            android:name="org.mozilla.fenix.theme.EubrowserFamilyProvider"\n'
         '            android:authorities="com.eumeter.eubrowser.family"\n'
         '            android:exported="true"\n'
         '            android:permission="com.eumeter.permission.FAMILY_SEAM" />\n\n'
         '        <provider\n            android:name=".components.LensFileProvider"\n')

def private_pages(src, edit, fenix):
    """An empty private tab is no private browsing: nothing is open in it (layer/home/EubrowserEmptyTabs.kt gives it no
    engine session either). What Firefox does once the last private tab is closed, it does once the last private PAGE
    is: its notification goes, private downloads end, with its warning before."""
    state, feature, service, downloads = PRIVATE_PAGES
    edit(state, "private pages: the private tabs with something open in them",
         "/** List of normal (non-private) tabs. */\n",
         """/** eubrowser: the private tabs with something open in them, so without the empty one. */
val BrowserState.privatePages: List<TabSessionState>
    get() = privateTabs.filterNot {
        it.content.url == "about:home" && it.engineState.engineSession == null &&
            !it.content.canGoBack && !it.content.canGoForward
    }

/** List of normal (non-private) tabs. */
""", base=src)
    use = "import mozilla.components.browser.state.selector."
    for f, name, old, new in (
            (feature, "the notification comes", "state.privateTabs.isNotEmpty()", "state.privatePages.isNotEmpty()"),
            (service, "the notification goes", "state.privateTabs.isEmpty()", "state.privatePages.isEmpty()")):
        edit(f, f"private pages: {name}", old, new, base=src)
        edit(f, f"private pages: {name} (import)", use + "privateTabs\n", use + "privatePages\n", base=src)
    edit(downloads, "private pages: private downloads end",
         "                val privateTabs = store.state.getNormalOrPrivateTabs(private = true)\n                if (privateTabs.isEmpty()) {\n",
         "                if (store.state.privatePages.isEmpty()) {\n", base=src)
    edit(downloads, "private pages: private downloads end (import)", use + "getNormalOrPrivateTabs\n", use + "privatePages\n", base=src)
    # "Erase" in the notification opens an empty private tab; Firefox then showed the notification anew for it.
    edit(fenix + "session/PrivateNotificationService.kt", "private pages: no notification again after Erase",
         "                refreshNotification()\n", "                // eubrowser: not for an empty tab; a page opened later starts this service anew\n")
    tray = fenix + "tabstray/controller/TabManagerController.kt"
    edit(tray, "private pages: the warning about downloads, from the tabs screen",
         "                tabsTrayStore.state.privateBrowsing.tabs\n            } else {\n                tabsTrayStore.state.normalTabsState.items.toTabList()\n            }\n\n"
         "        val closingAllActiveTabs = closingTabIds.containsAll(activeTabs.map { it.id })\n",
         "                browserStore.state.privatePages.map { it.id }\n            } else {\n                tabsTrayStore.state.normalTabsState.items.toTabList().map { it.id }\n            }\n\n"
         "        val closingAllActiveTabs = closingTabIds.containsAll(activeTabs)\n")
    edit(tray, "private pages: the warning, from the tabs screen (import)", use + "privateTabs\n", use + "privatePages\n" + use + "privateTabs\n")
    bar = fenix + "components/toolbar/BrowserToolbarMiddleware.kt"
    edit(bar, "private pages: the warning, from a page",
         "                    val isLastTab = browserStore.state.getNormalOrPrivateTabs(selectedTab.content.private).size == 1\n",
         """                    val isLastTab =
                        if (selectedTab.content.private) {
                            browserStore.state.privatePages.all { it.id == selectedTab.id }
                        } else {
                            browserStore.state.getNormalOrPrivateTabs(private = false).size == 1
                        }
""")
    edit(bar, "private pages: the warning, from a page (import)", use + "getNormalOrPrivateTabs\n", use + "getNormalOrPrivateTabs\n" + use + "privatePages\n")

def logins(app, edit):
    """PASSWORDS ARE EUSAFE'S ON THE PHONE (Jim, 2026-12-23, from his phone: "eubrowser lsited as an option for autofill
    on android - why? thats a eusafe job", and a password "not in eusafe" filled in by itself with Firefox's own
    suggestions "forced in my way ... which i explicitly asked to be not on when eusafe for passwords is set up").
    Until this date the phone's layer set nothing here: Firefox's own saving, filling and suggesting ran as shipped.
      1. eubrowser is no autofill service: Firefox's service (which fills OTHER apps from Firefox's logins) leaves the
         manifest, and its switch "Autofill in other apps" leaves Settings. The family's filler is eusafe.
      2. Firefox's own saving, filling, suggestions and password generation stand down where eusafe is the phone's
         autofill service, unless the person chose otherwise with the one new switch on Settings › Passwords
         (layer/logins/EubrowserOwnLoginsRule.kt, tests/own_logins_test.sh). The choice is a setting of ours that no
         earlier eubrowser wrote, so an update takes nobody's Firefox defaults for a choice.
      3. What is already kept in eubrowser is never removed by this: the same page says how many passwords are still
         kept there, exports them for eusafe's "Bring in passwords", and removes them only when asked.
    Cards and addresses are left as Firefox ships them: GeckoView hands a form without a password box to no autofill
    service (docs/EUSAFE.md §14.13, 9a), so nobody else would fill them."""
    ours = os.path.join(here, "layer", "logins")
    main_ = os.path.join(app, "src", "main")
    for name in ("EubrowserOwnLoginsRule.kt", "EubrowserOwnLogins.kt"):
        shutil.copyfile(os.path.join(ours, name), os.path.join(main_, "java/org/mozilla/fenix/settings/logins", name))
    for values in ("values", "values-de", "values-fr", "values-ja"):
        shutil.copyfile(os.path.join(ours, "res", values, "eubrowser_own_logins_strings.xml"), os.path.join(main_, "res", values, "eubrowser_own_logins_strings.xml"))
    print("  · passwords are eusafe's: our files laid")
    edit("src/main/AndroidManifest.xml", "no autofill service of eubrowser's own",
         '        <service android:name=".autofill.AutofillService"\n'
         '            android:exported="true"\n'
         '            android:label="@string/app_name"\n'
         '            android:permission="android.permission.BIND_AUTOFILL_SERVICE">\n'
         '            <intent-filter>\n'
         '                <action android:name="android.service.autofill.AutofillService"/>\n'
         '            </intent-filter>\n'
         '            <meta-data\n'
         '                android:name="android.autofill"\n'
         '                android:resource="@xml/autofill_configuration" />\n'
         '        </service>\n',
         '        <!-- eubrowser: Firefox\'s autofill service is not offered. The family\'s filler is eusafe (apply.py, logins). -->\n')
    java = "src/main/java/org/mozilla/fenix/"
    edit(java + "FenixApplication.kt", "no autofill service: nothing to switch on or off",
         "        val service = ComponentName(this, AutofillService::class.java)\n",
         "        val service = ComponentName(this, AutofillService::class.java)\n"
         "        // eubrowser: the service is not in the manifest (apply.py, logins); asking Android about it would throw\n"
         "        if (runCatching { packageManager.getServiceInfo(service, 0) }.isFailure) return\n")
    edit("src/main/res/xml/logins_preferences.xml", "no 'Autofill in other apps'",
         '    <mozilla.components.feature.autofill.preference.AutofillPreference\n'
         '        android:key="@string/pref_key_android_autofill"\n'
         '        android:title="@string/preferences_android_autofill"\n'
         '        android:summary="@string/preferences_android_autofill_description" />\n', '')
    auth = java + "settings/logins/fragment/SavedLoginsAuthFragment.kt"
    edit(auth, "no 'Autofill in other apps' (its row's update)",
         "        requirePreference<AutofillPreference>(R.string.pref_key_android_autofill).apply {\n"
         "            update()\n"
         "        }\n\n", "")
    edit(auth, "no 'Autofill in other apps' (import)", "import mozilla.components.feature.autofill.preference.AutofillPreference\n", "")
    edit(auth, "eubrowser's own passwords: the switch and what is still kept",
         "        setPreferencesFromResource(R.xml.logins_preferences, rootKey)\n",
         "        setPreferencesFromResource(R.xml.logins_preferences, rootKey)\n"
         "        org.mozilla.fenix.settings.logins.EubrowserOwnLogins.settings(this) // eubrowser (layer file)\n")
    # THE RULE TAKES HOLD WITHOUT A RESTART, and this holds Firefox to it (2026-12-24): the engine's own switch is set
    # once at start (Core.kt), so what keeps Firefox from filling after eusafe is chosen while eubrowser runs is that
    # each of these asks the setting AT THAT MOMENT. Nothing is changed in them; were one reworded upstream, the
    # build stops here instead of the rule quietly waiting for a restart.
    def must(path, name, text):
        found = open(path, encoding="utf-8").read().count(text)
        assert found == 1, f"{name}: expected once, found {found} times in {path}"
        print(f"  · {name}: as expected")
    must(os.path.join(app, java, "gecko/GeckoProvider.kt"), "Firefox's logins are fetched only where the setting says so, asked each time",
         "                    isLoginAutofillEnabled = { context.components.settings.shouldAutofillLogins },\n")
    must(os.path.join(app, "..", "..", "android-components/components/service/sync-logins/src/main/java/mozilla/components/service/sync/logins/GeckoLoginStorageDelegate.kt"),
         "with the setting off, no login is handed to a page",
         "        if (!isLoginAutofillEnabled()) {\n            return CompletableDeferred(listOf())\n        }\n")
    must(os.path.join(app, java, "browser/BaseBrowserFragment.kt"), "a saved login is offered on a page only where the setting says so, asked each time",
         "                    isLoginAutofillEnabled = {\n                        context.components.settings.shouldAutofillLogins\n                    },\n")
    must(os.path.join(app, java, "browser/BaseBrowserFragment.kt"), "saving is offered only where the setting says so, asked each time",
         "                        context.components.settings.shouldPromptToSaveLogins\n")
    settings = java + "utils/Settings.kt"
    gate = "org.mozilla.fenix.settings.logins.EubrowserOwnLogins.on(appContext, preferences)"
    edit(settings, "Firefox's own saving of passwords stands down where eusafe fills",
         "    var shouldPromptToSaveLogins by\n",
         "    // eubrowser: Firefox's own value is kept as it was; what the app acts on also asks who keeps the passwords (layer/logins)\n"
         "    var shouldPromptToSaveLogins: Boolean\n"
         f"        get() = eubrowserFirefoxSaveLogins && {gate}\n"
         "        set(value) { eubrowserFirefoxSaveLogins = value }\n\n"
         "    private var eubrowserFirefoxSaveLogins by\n")
    edit(settings, "Firefox's own filling of passwords stands down where eusafe fills",
         "    var shouldAutofillLogins by\n",
         "    var shouldAutofillLogins: Boolean\n"
         f"        get() = eubrowserFirefoxAutofillLogins && {gate}\n"
         "        set(value) { eubrowserFirefoxAutofillLogins = value }\n\n"
         "    private var eubrowserFirefoxAutofillLogins by\n")


if __name__ == "__main__":
    if len(sys.argv) != 2: sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
