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
  - the name "eubrowser"
  - the family mark as the launcher icon (eubrowser/art/mark.xml)
"""
import os, re, subprocess, sys

here = os.path.dirname(os.path.abspath(__file__))
art = os.path.join(here, "..", "art")
FENIX = "mobile/android/fenix"
# Firefox's shared Android component that builds the long-press menu of a link.
CONTEXT_MENU = "mobile/android/android-components/components/feature/contextmenu"
GROUND = "#0D0A08"

def main(src):
    app = os.path.join(src, FENIX, "app")
    if not os.path.isfile(os.path.join(app, "build.gradle")):
        sys.exit(f"not a Firefox source tree: {src}")
    # Back to what Mozilla shipped: tracked files restored, files we added removed.
    subprocess.run(["git", "-C", src, "checkout", "--", FENIX], check=True)
    subprocess.run(["git", "-C", src, "clean", "-fdq", "--", f"{FENIX}/app/src"], check=True)
    subprocess.run(["git", "-C", src, "checkout", "--", CONTEXT_MENU], check=True)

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
    edit("build.gradle", "no shared user id (gradle)", '"sharedUserId": "org.mozilla.firefox.sharedID",', '', release)
    edit("src/release/AndroidManifest.xml", "no shared user id (manifest)", '    android:sharedUserId="${sharedUserId}"\n', '')
    edit("src/release/res/values/static_strings.xml", "name",
         '<string name="app_name" translatable="false">Firefox</string>', '<string name="app_name" translatable="false">eubrowser</string>')
    edit("src/release/res/values/colors.xml", "icon ground",
         '<color name="ic_launcher_background">@color/photonInk80</color>', f'<color name="ic_launcher_background">{GROUND}</color>')

    # Invisible improvements, the same spirit as desktop/layer/eubrowser.cfg
    # (eubrowser/docs/improvements.md): changed DEFAULTS only — each is still
    # a switch in Settings, and nothing a person does works differently.
    settings = "src/main/java/org/mozilla/fenix/utils/Settings.kt"
    edit(settings, "usage data off by default",
         'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = true,',
         'appContext.getPreferenceKey(R.string.pref_key_telemetry),\n            default = false,')
    # Stock ties "experiments" (Mozilla's studies AND its staged remote
    # feature switches) to the usage-data switch, so they are now off by
    # default too — Jim, 2026-11-13: remote switching off on both devices,
    # so eubrowser's defaults cannot be re-flipped from outside.
    edit(settings, "no sponsored shortcuts",
         'key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),\n            default = true,',
         'key = appContext.getPreferenceKey(R.string.pref_key_enable_contile),\n            default = false,')
    edit(settings, "no sponsored stories",
         'defaultValue = { homescreenSections[HomeScreenSection.POCKET_SPONSORED_STORIES] == true },',
         'defaultValue = { false },')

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

    # The mark: adaptive foreground, themed (monochrome) icon, and the plain bitmaps old launchers use.
    mark = os.path.join(art, "mark.xml"); xml = open(mark, encoding="utf-8").read()
    res = os.path.join(app, "src", "release", "res")
    for f in ("ic_launcher_foreground.xml", "ic_launcher_monochrome.xml"):
        open(os.path.join(res, "drawable", f), "w", encoding="utf-8").write(xml)
    sys.path.insert(0, art); sys.path.insert(0, os.path.join(art, "..", "..", "eumaps", "art"))
    import cairo, io, build_icon as B
    from PIL import Image
    for d, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        for f, radius in (("ic_launcher.webp", 0.22), ("ic_launcher_round.webp", 0.5)):
            path = os.path.join(res, f"mipmap-{d}", f)
            assert os.path.isfile(path), f"launcher bitmap moved: {path}"
            s = cairo.ImageSurface(cairo.FORMAT_ARGB32, px, px); c = cairo.Context(s)
            B.rounded_rect(c, 0, 0, px, px, px * radius); c.clip()
            c.set_source_rgb(*B.hex_rgb(GROUND)); c.paint()
            c.translate(px / 2, px / 2); c.scale(px / 108 * 1.42, px / 108 * 1.42); c.translate(-54, -54)
            B.draw_android_vector(c, mark)
            buf = io.BytesIO(); s.write_to_png(buf); buf.seek(0)
            Image.open(buf).save(path, "WEBP", lossless=True)
    print("  · launcher icon")
    print("eubrowser layer laid over", os.path.relpath(app))

if __name__ == "__main__":
    if len(sys.argv) != 2: sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
