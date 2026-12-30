#!/usr/bin/env python3
"""Lays eutube's layer over SmartTube's source.

    python3 apply.py [<SmartTube source tree>]     (default: ../../../eutube-smarttube)

eutube is SmartTube (github.com/yuliskov/SmartTube, MIT) with a thin layer of
ours (Jim, 2026-12-04: "clone it to be our own version to play with and
customize but their root for sure"). This script IS that layer: it first
returns the SmartTube tree to exactly the pinned upstream commit, then makes
each change below. Moving to a new SmartTube release is therefore: change the
pin below, run this again, mend whatever edit says SmartTube moved, build.

Every edit names the exact text it expects and fails loudly if that text is
missing or ambiguous, so a release that moved something stops the build here
with the name of the edit to look at, instead of quietly producing an app
that is half SmartTube.

The layer, to start with, is identity and look only:
  - its own app id (com.eumeter.eutube), so it installs beside a real SmartTube
  - the name "eutube" in the system and in every text the app shows
  - no SmartTube logo anywhere; eutube's own mark, T7 (Jim, 2026-12-04), as the launcher icon,
    the TV-channel picture and, beside the name, on the TV banner
  - the family's colours as one more colour scheme, "eumeter", the default
    (tones read from eu-look's EuPalette.kt at apply time); SmartTube's own
    schemes stay selectable
  - no self-update: built from SmartTube's own F-Droid flavour, which has no
    update address and no crash reporting, and the updater is stopped as well
  - About says what eutube is built on, links SmartTube's project and shows
    its licence
  - THE PHONE INTERFACE (Jim, 2026-12-04: "eutube would love to make the mobile
    version 100p amazing"): a module of our own, layer/eutubephone, laid beside
    SmartTube's modules and built into the app; it is the launcher entry on a
    phone, SmartTube's own interface stays the entry on a TV. Plan and stages:
    eutube/docs/phone.md. EUTUBE_PHONE=0 lays everything but this.
"""
import os, re, shutil, struct, subprocess, sys, zlib

# THE PIN. SmartTube tag 32.99s (2026-12-17; the tag 32.99 is the same commit). Moved from 32.87 on 2026-12-27: 32.87
# stopped playing on a TV that day (docs/EUTUBE.md, "The pin moved to 32.99s"). Tags without a
# trailing "s" are SmartTube's beta line ("32.80s" was the newest stable-marked tag); beta is the
# line Jim uses. The two submodules are pinned by that commit itself; recorded to notice a change.
PIN_TAG = "32.99s"
PIN = "c056940aa7074b767f610992f6b4c1b0c6f49c24"
PIN_SUBMODULES = {
    "MediaServiceCore": "7fb6662bf655696d34906db906a0a3f766f5d934",
    "SharedModules": "3ba376dd50714984705314680d9a28a24c06a96d",
}

APP_ID = "com.eumeter.eutube"
NAME = "eutube"
MARK = "mark-T7.xml"                        # eutube/art: the mark Jim chose (2026-12-04), the one source of every picture of it
FLAVOUR = "stfdroid"                        # SmartTube's own flavour without updater or crash reporting
# The phone interface (see "THE PHONE INTERFACE" below). One flag: off = SmartTube as a TV app only, as before.
PHONE = os.environ.get("EUTUBE_PHONE", "1") != "0"
PHONE_MODULE = "eutubephone"

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "..", ".."))
layer = os.path.join(here, "layer")
PALETTE = os.path.join(repo, "eu-look", "kotlin", "com", "eumeter", "look", "EuPalette.kt")


def stop(msg):
    sys.exit(f"eutube layer: {msg}")


def git(src, *args, capture=False):
    r = subprocess.run(["git", "-C", src, *args], check=True, text=True, capture_output=capture)
    return r.stdout.strip() if capture else None


def reset(src):
    """Back to what SmartTube shipped at the pin: tracked files restored, files we added removed.
    Ignored files (build output, Gradle's caches) are left, so a rebuild stays incremental."""
    try:
        git(src, "cat-file", "-e", PIN + "^{commit}")
    except subprocess.CalledProcessError:
        stop(f"the pinned commit {PIN} ({PIN_TAG}) is not in {src}. Run eutube/fetch.sh.")
    git(src, "checkout", "-q", "--force", "--detach", PIN)
    git(src, "clean", "-fdq")
    git(src, "submodule", "update", "--init", "--recursive", "--force", "-q")
    git(src, "submodule", "foreach", "--recursive", "-q", "git checkout -q --force HEAD && git clean -fdq")
    for path, want in PIN_SUBMODULES.items():
        got = git(os.path.join(src, path), "rev-parse", "HEAD", capture=True)
        if got != want:
            stop(f"submodule {path} is at {got}, the pin expects {want}. Update PIN_SUBMODULES with the pin.")
    if git(src, "status", "--porcelain", capture=True):
        stop("the SmartTube tree is not clean after the reset.")


def palette():
    """The family's tones, from the one place they are written (eu-look EuPalette.kt)."""
    text = open(PALETTE, encoding="utf-8").read()
    tones = {m.group(1): "#" + m.group(2).upper() for m in re.finditer(r"val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)", text)}
    if len(tones) < 10: stop(f"could not read the family palette from {PALETTE}.")
    return tones


def png(path, w, h, rgba):
    """A flat one-colour PNG (no library needed)."""
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    raw = (b"\x00" + bytes(rgba) * w) * h
    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) \
        + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    open(path, "wb").write(data)


def png_size(path):
    head = open(path, "rb").read(24)
    if head[:8] != b"\x89PNG\r\n\x1a\n": stop(f"{path} is not a PNG any more. SmartTube changed here.")
    return struct.unpack(">II", head[16:24])


_STRING = re.compile(r'<!--.*?-->|(<string\s[^>]*>)(.*?)(</string>)', re.S)


def family_code():
    """The family's one version number (gradle/eu-version.properties; docs/EUINSTALLER.md, "One number")."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "gradle", "eu-version.properties")
    m = re.search(r"^code=(\d+)$", open(path, encoding="utf-8").read(), re.M)
    if not m: stop(f"no code= line in {path}")
    return int(m.group(1))


def main(src):
    src = os.path.abspath(src)
    if not os.path.isfile(os.path.join(src, "smarttubetv", "build.gradle")) or not os.path.isdir(os.path.join(src, ".git")):
        stop(f"not a SmartTube source tree: {src} (run eutube/fetch.sh)")
    if os.path.commonpath([src, repo]) == repo:
        stop("the SmartTube tree must live OUTSIDE this repo (eutube/CLAUDE.md).")
    print(f"eutube layer over SmartTube {PIN_TAG} ({PIN[:10]}) at {src}")
    reset(src)

    def edit(rel, name, old, new, count=1):
        """Replace `old`, which must occur exactly `count` times in `rel`."""
        path = os.path.join(src, rel); text = open(path, encoding="utf-8").read()
        n = text.count(old)
        if n != count: stop(f"edit '{name}' expected its text {count}× in {rel}, found {n}. SmartTube changed here.")
        open(path, "w", encoding="utf-8").write(text.replace(old, new))
        print("  ·", name)

    def must(rel, name, text, present=True):
        got = text in open(os.path.join(src, rel), encoding="utf-8").read()
        if got != present: stop(f"check '{name}' failed in {rel}. SmartTube changed here.")

    # ── IDENTITY ──────────────────────────────────────────────────────────────────────────────
    # Its own app id, on SmartTube's F-Droid flavour, so eutube installs beside any real SmartTube
    # (org.smarttube.beta / .stable, app.smarttube.fdroid) and never over one.

    def number(rel, name, pattern):
        """The one versionCode line of `rel` (whatever number upstream has there today) takes the family's number."""
        path = os.path.join(src, rel); text = open(path, encoding="utf-8").read()
        found = re.findall(pattern, text, re.M)
        if len(found) != 1: stop(f"edit '{name}' expected one versionCode line in {rel}, found {len(found)}. SmartTube changed here.")
        open(path, "w", encoding="utf-8").write(re.sub(pattern, lambda m: m.group(1) + str(family_code()), text, flags=re.M))
        print("  ·", name)

    gradle = "smarttubetv/build.gradle"
    edit(gradle, "app id", 'applicationId "app.smarttube.fdroid"', f'applicationId "{APP_ID}"')
    # The family's one version number in place of SmartTube's own count (2489 at 32.99), so every app of the family
    # rises together with each release. The name stays SmartTube's (32.99): it says which SmartTube this is.
    number(gradle, "the family's version number", r"^(\s*versionCode )\d+$")
    edit(gradle, "apk file name", 'def project = "SmartTube"', f'def project = "{NAME}"')
    # The search provider's authority is written out per flavour (SmartTube's own note: "values
    # linked with applicationId"); it must follow the id or two installs would collide.
    lb = f"leanbackassistant/src/{FLAVOUR}/res"
    edit(f"{lb}/values/strings.xml", "search authority",
         '<string name="search_authority">app.smarttube.fdroid.search_provider</string>',
         f'<string name="search_authority">{APP_ID}.search_provider</string>')
    edit(f"{lb}/xml/searchable.xml", "search authority (searchable)",
         'android:searchSuggestAuthority="app.smarttube.fdroid.search_provider"', f'android:searchSuggestAuthority="{APP_ID}.search_provider"')
    edit(f"{lb}/xml/searchable.xml", "search authority (intent data)",
         'android:searchSuggestIntentData="content://app.smarttube.fdroid.search_provider/video"',
         f'android:searchSuggestIntentData="content://{APP_ID}.search_provider/video"')
    must(f"leanbackassistant/src/{FLAVOUR}/AndroidManifest.xml", "provider authority follows the app id",
         'android:authorities="${applicationId}.search_provider"')

    # The name, lowercase like the family.
    names = f"smarttubetv/src/{FLAVOUR}/res/values/strings.xml"
    edit(names, "name", '<string translatable="false" name="app_name"><![CDATA[SmartTube F-Droid]]></string>',
         f'<string translatable="false" name="app_name"><![CDATA[{NAME}]]></string>')
    edit(names, "name on the home screen", '<string translatable="false" name="browse_title"><![CDATA[SmartTube F-Droid]]></string>',
         f'<string translatable="false" name="browse_title"><![CDATA[{NAME}]]></string>')

    # ...and in every text the app shows, in every language: SmartTube's translations name the app
    # in sentences ("Afslut SmartTube"). Only <string> bodies are touched; addresses and the backup
    # folder ("SmartTubeBackup", so a SmartTube backup can be restored into eutube) are not strings
    # of this kind and stay.
    swept = files = 0
    for module in ("common/src/main", "smarttubetv/src/main", f"smarttubetv/src/{FLAVOUR}",
                   "leanbackassistant/src/main", f"leanbackassistant/src/{FLAVOUR}"):
        res = os.path.join(src, module, "res")
        for d in sorted(os.listdir(res)):
            f = os.path.join(res, d, "strings.xml")
            if not (d == "values" or d.startswith("values-")) or not os.path.isfile(f): continue
            text = open(f, encoding="utf-8").read(); n = 0
            def one(m):
                nonlocal n
                if not m.group(1) or "SmartTube" not in m.group(2): return m.group(0)
                n += 1
                return m.group(1) + m.group(2).replace("SmartTube", NAME) + m.group(3)
            out = _STRING.sub(one, text)
            if n: open(f, "w", encoding="utf-8").write(out); swept += n; files += 1
            if "SmartTube" in re.sub(r"<!--.*?-->", "", out, flags=re.S):
                stop(f"'SmartTube' is still in {f} outside a plain <string>. SmartTube changed here.")
    if swept < 10: stop(f"the name sweep changed only {swept} texts. SmartTube changed here.")
    print(f"  · the name in every text ({swept} texts in {files} files)")

    # ── NO SELF-UPDATE ────────────────────────────────────────────────────────────────────────
    # SmartTube updates itself: AppUpdatePresenter hands the flavour's `update_urls` (a JSON on
    # SmartTube's GitHub releases) to SharedModules' AppUpdateChecker, which downloads SmartTube's
    # APK and opens the installer; checked at every start (BootDialogPresenter) and from About and
    # the video menu. That APK is SmartTube's, under SmartTube's id and key: it could never replace
    # eutube, but eutube must not fetch or offer it either. Three stops:
    #  1. the build is the F-Droid flavour, which has NO update address (checked here);
    #  2. the updater is given no addresses whatever the resources say;
    #  3. asked to check, it finishes at once.
    # eutube is updated by building a newer SmartTube with this layer (eutube/CLAUDE.md).
    if os.path.exists(os.path.join(src, "common", "src", FLAVOUR)):
        stop(f"common/src/{FLAVOUR} now exists: the F-Droid flavour may have gained an update address. SmartTube changed here.")
    live = re.sub(r"<!--.*?-->", "", open(os.path.join(src, "common/src/main/res/values/update_urls.xml"), encoding="utf-8").read(), flags=re.S)
    if "<item>" in live: stop("common/src/main/res/values/update_urls.xml now carries an update address. SmartTube changed here.")
    must(gradle, "no crash reporting in the F-Droid flavour", "stfdroidImplementation('com.google.firebase", present=False)
    upd = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/dialogs/AppUpdatePresenter.java"
    edit(upd, "updater: no addresses", "mUpdateManifestUrls = context.getResources().getStringArray(R.array.update_urls);",
         "mUpdateManifestUrls = new String[0]; // eutube: never SmartTube's update channel (eutube/android/apply.py)")
    edit(upd, "updater: a check ends at once",
         "    public void start(boolean forceCheck) {\n        mIsForceCheck = forceCheck;\n",
         "    public void start(boolean forceCheck) {\n        mIsForceCheck = forceCheck;\n\n"
         "        if (mUpdateManifestUrls.length == 0) { // eutube: nothing to check, nothing fetched\n"
         "            onFinish();\n            return;\n        }\n")

    # ── ABOUT: THE CREDIT ─────────────────────────────────────────────────────────────────────
    # An app id SmartTube does not know gets its short About ("<name> MOD": update switch, update
    # check, voice-search bridge). Here: the plain name, the two update entries replaced by what
    # eutube is built on, a link to SmartTube's project and SmartTube's licence text (the MIT
    # licence asks that its notice go with every copy). The bridge entry is SmartTube's and stays.
    about = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/settings/AboutSimpleSettingsPresenter.java"
    edit(about, "about: plain name", 'getContext().getString(R.string.app_name) + " MOD",', "getContext().getString(R.string.app_name),")
    edit(about, "about: the credit in place of the update entries",
         "        appendAutoUpdateSwitch(settingsPresenter);\n\n        appendUpdateCheckButton(settingsPresenter);\n",
         "        appendUpstreamCredit(settingsPresenter); // eutube\n"
         "        com.eumeter.eutube.errors.ErrorsPage.append(getContext(), settingsPresenter); // eutube: the last playback errors, to read and copy\n")
    edit(about, "about: the credit itself",
         "    private void appendInstallBridge(AppDialogPresenter settingsPresenter) {",
         "    // eutube: built on SmartTube. This credit, the link and the licence text must stay (eutube/CLAUDE.md).\n"
         "    private void appendUpstreamCredit(AppDialogPresenter settingsPresenter) {\n"
         "        java.util.List<OptionItem> credit = new java.util.ArrayList<>();\n"
         "        credit.add(UiOptionItem.from(getContext().getString(R.string.eutube_credit_line)));\n"
         "        credit.add(UiOptionItem.from(getContext().getString(R.string.eutube_credit_source),\n"
         "                option -> com.liskovsoft.smartyoutubetv2.common.utils.Utils.openLink(getContext(),\n"
         "                        com.liskovsoft.smartyoutubetv2.common.utils.Utils.toQrCodeLink(getContext().getString(R.string.eutube_upstream_url)))));\n"
         "        settingsPresenter.appendStringsCategory(getContext().getString(R.string.eutube_credit_title), credit);\n"
         "\n"
         "        StringBuilder licence = new StringBuilder();\n"
         "        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(\n"
         "                getContext().getResources().openRawResource(R.raw.smarttube_license), \"UTF-8\"))) {\n"
         "            String line;\n"
         "            while ((line = reader.readLine()) != null) {\n"
         "                licence.append(line).append('\\n');\n"
         "            }\n"
         "        } catch (java.io.IOException e) {\n"
         "            licence.append(\"MIT License. Copyright (c) 2020-present yuliskov. https://github.com/yuliskov/SmartTube/blob/master/LICENSE\");\n"
         "        }\n"
         "        settingsPresenter.appendLongTextCategory(getContext().getString(R.string.eutube_credit_licence), UiOptionItem.from(licence.toString()));\n"
         "    }\n\n"
         "    private void appendInstallBridge(AppDialogPresenter settingsPresenter) {")
    # SmartTube's licence, as shipped at the pin, into the app.
    raw = os.path.join(src, "common/src/main/res/raw"); os.makedirs(raw, exist_ok=True)
    licence = open(os.path.join(src, "LICENSE"), encoding="utf-8").read()
    if "MIT License" not in licence or "yuliskov" not in licence: stop("SmartTube's LICENSE is no longer the MIT text. STOP and read it (eutube/CLAUDE.md).")
    if os.path.exists(os.path.join(raw, "smarttube_license.txt")): stop("res/raw/smarttube_license.txt already exists upstream. SmartTube changed here.")
    shutil.copyfile(os.path.join(src, "LICENSE"), os.path.join(raw, "smarttube_license.txt"))
    print("  · SmartTube's licence text in the app")

    # ── THE FAMILY'S COLOURS ──────────────────────────────────────────────────────────────────
    # One more colour scheme, "eumeter", added LAST (SmartTube stores the chosen scheme as its
    # place in this list, so a restored SmartTube backup keeps the scheme the person chose) and
    # made the default for a fresh install. Dark, as everything in the family by default. The
    # styles are layer/smarttubetv/.../eutube_theme.xml; the tones come from eu-look.
    ui = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/prefs/MainUIData.java"
    text = open(os.path.join(src, ui), encoding="utf-8").read()
    schemes = text.count("mColorSchemes.add(new ColorScheme(")
    if schemes != 8: stop(f"SmartTube now has {schemes} colour schemes, the layer expects 8. SmartTube changed here.")
    edit(ui, "colour scheme: eumeter",
         '                "App.Theme.Leanback.Blue.OLED.Browse",\n                "App.Theme.Leanback.Blue.Preferences",\n                mContext));\n',
         '                "App.Theme.Leanback.Blue.OLED.Browse",\n                "App.Theme.Leanback.Blue.Preferences",\n                mContext));\n'
         '        // eutube: the family\'s colours, last so SmartTube\'s stored places keep their meaning.\n'
         '        mColorSchemes.add(new ColorScheme(\n'
         '                R.string.color_scheme_eumeter,\n'
         '                "App.Theme.Eutube.Player",\n'
         '                "App.Theme.Eutube.Browse",\n'
         '                "App.Theme.Eutube.Preferences",\n'
         '                mContext));\n')
    edit(ui, "colour scheme: eumeter by default", "mColorSchemeIndex = Helpers.parseInt(split, 3, 1);",
         f"mColorSchemeIndex = Helpers.parseInt(split, 3, {schemes}); // eutube: the family's scheme unless the person chose another")
    for attr in ("brandColor", "brandAccentColor", "shelfBackground", "cardDefaultBackground", "cardSelectedBackground", "cardProgressStyle", "appLogo"):
        must("smarttubetv/src/main/res/values/styles.xml", f"theme attribute {attr}", f'<attr name="{attr}" format="reference"/>')

    # Our own files, laid at the same paths; {{Tone}} filled from the family palette.
    tones = palette(); laid = 0
    # Asked of SmartTube's commit, not of the disk: our own module's build output survives the reset.
    if git(src, "ls-tree", "--name-only", PIN, PHONE_MODULE, capture=True): stop(f"SmartTube now has a folder named {PHONE_MODULE}. SmartTube changed here.")
    for root, dirs, fs in os.walk(layer):
        dirs[:] = [d for d in dirs if d != "__pycache__"]
        for f in fs:
            rel = os.path.relpath(os.path.join(root, f), layer); dst = os.path.join(src, rel)
            if not PHONE and rel.split(os.sep)[0] == PHONE_MODULE: continue
            if os.path.exists(dst): stop(f"layer file {rel} would overwrite a SmartTube file. SmartTube changed here.")
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            if f.endswith(".png"): shutil.copyfile(os.path.join(root, f), dst); laid += 1; continue
            body = open(os.path.join(root, f), encoding="utf-8").read()
            if f.endswith(".xml"):   # tones are asked for in resources only
                def tone(m):
                    if m.group(1) not in tones: stop(f"{rel} asks for the tone {m.group(1)}, which eu-look's EuPalette.kt no longer has.")
                    return tones[m.group(1)]
                body = re.sub(r"\{\{(\w+)\}\}", tone, body)
            open(dst, "w", encoding="utf-8").write(body); laid += 1
    print(f"  · {laid} layer files laid (tones from eu-look: ground {tones['BackgroundDeep']}, amber {tones['AmberGlow']})")

    # ── NO SMARTTUBE LOGO; THE MARK ───────────────────────────────────────────────────────────
    # SmartTube's logo must not ship as ours. eutube's mark is T7 (Jim, 2026-12-04: the tube set
    # in outline, its aerials in dots, play on the screen), eutube/art/mark-T7.xml, and every
    # picture of it comes from that one file:
    #  - the launcher icon, the alternative icon: icon/app_icon_320.png, the mark on the family's
    #    rounded #0D0A08 tile, drawn by make_icon.py with scripts/family_icons.py as every family
    #    icon is. Same size as SmartTube's files, so nothing else moves;
    #  - from Android 8 the launcher takes an adaptive icon instead (the layer's
    #    mipmap-anydpi-v26/app_icon.xml: the ground, and the vector itself as the foreground, laid
    #    here as mipmap-anydpi-v26/eutube_mark.xml: beside the icon and NOT in a drawable folder,
    #    where SmartTube's build would also draw it as PNGs for Android before 7, and that drawing
    #    loses the gradient: seen in the first APK). SmartTube has no adaptive icon; this is a
    #    file of ours under the name its manifest already asks for (@mipmap/app_icon);
    #  - the TV-channel picture: icon/generic_channels_300.png, the same on a full square;
    #  - THE TV BANNER: banner/*.png, the mark and beside it the word "eutube" in plain type,
    #    drawn by make_banner.py.
    # The logo in the corner of SmartTube's home screen stays empty (not asked for).
    clear = (0, 0, 0, 0); n = 0
    def flat(rel, colour):
        nonlocal n
        path = os.path.join(src, rel)
        if not os.path.isfile(path): stop(f"SmartTube's {rel} is gone. SmartTube changed here.")
        png(path, *png_size(path), colour); n += 1
    def ours(rel, folder, stem):
        """Our picture over SmartTube's, which must still be the size ours was drawn at."""
        nonlocal n
        path = os.path.join(src, rel)
        if not os.path.isfile(path): stop(f"SmartTube's {rel} is gone. SmartTube changed here.")
        size = png_size(path); mine = os.path.join(here, folder, f"{stem}_{size[0]}.png")
        if not os.path.isfile(mine) or png_size(mine) != size:
            stop(f"SmartTube's {rel} is now {size[0]}×{size[1]}; eutube/android/{folder} has no {stem} of that size "
                 f"(make_icon.py, make_banner.py). SmartTube changed here.")
        shutil.copyfile(mine, path); n += 1
    for base in ("smarttubetv/src/main/res/mipmap-nodpi", f"smarttubetv/src/{FLAVOUR}/res/mipmap-nodpi"):
        ours(f"{base}/app_icon.png", "icon", "app_icon")
        ours(f"{base}/app_banner.png", "banner", "app_banner")
        for logo in ("app_logo.png", "app_logo_semi_grey.png", "app_logo_semi_red.png"): flat(f"{base}/{logo}", clear)
    ours("smarttubetv/src/main/res/mipmap-nodpi/app_icon_alt.png", "icon", "app_icon")
    ours(f"smarttubetv/src/{FLAVOUR}/res/mipmap-nodpi-v30/app_icon.png", "icon", "app_icon")
    ours("leanbackassistant/src/main/res/drawable/generic_channels.png", "icon", "generic_channels")
    ours(f"leanbackassistant/src/{FLAVOUR}/res/drawable/generic_channels.png", "icon", "generic_channels")
    # The adaptive icon's foreground: the mark's vector as it is (108 units, sized to the family standard).
    must("smarttubetv/src/main/AndroidManifest.xml", "the app's icon is still @mipmap/app_icon", 'android:icon="@mipmap/app_icon"')

    # ── NOTHING LEAVES BY ANDROID'S BACKUP (Jim, 2026-12-25: "eutube out of Android backup") ───────────────────
    # SmartTube says allowBackup="true": Android's backup, and its transfer to a new device, would carry the sign-in,
    # the history kept on the device, the person's sources and the keys of paired TVs to an account or a computer.
    # Off, for Android 11 and earlier (fullBackupContent) and for 12 and later (dataExtractionRules, which also
    # closes the device-to-device transfer that allowBackup="false" alone leaves open there; the rules are ours,
    # layer/smarttubetv/…/res/xml/eutube_no_backup.xml: every domain excluded). SmartTube's own "Backup and restore"
    # in its settings is another thing (a folder the person chooses to write) and stays. Their manifest already
    # says tools:replace="android:allowBackup", so this value wins over their modules'.
    edit("smarttubetv/src/main/AndroidManifest.xml", "nothing leaves by Android's backup",
         '        android:allowBackup="true"\n        android:allowAudioPlaybackCapture="true"\n',
         '        android:allowBackup="false"\n        android:fullBackupContent="false"\n'
         '        android:dataExtractionRules="@xml/eutube_no_backup"\n        android:allowAudioPlaybackCapture="true"\n')
    must("smarttubetv/src/main/AndroidManifest.xml", "their manifest still lets the app's allowBackup win", 'tools:replace="android:theme,android:allowBackup"')
    if not os.path.isfile(os.path.join(src, "smarttubetv/src/main/res/xml/eutube_no_backup.xml")):
        stop("the layer's backup rules (res/xml/eutube_no_backup.xml) were not laid.")
    if not os.path.isfile(os.path.join(src, "smarttubetv/src/main/res/mipmap-anydpi-v26/app_icon.xml")):
        stop("the layer's adaptive icon (mipmap-anydpi-v26/app_icon.xml) was not laid.")
    mark = os.path.join(src, "smarttubetv/src/main/res/mipmap-anydpi-v26/eutube_mark.xml")
    if os.path.exists(mark): stop("mipmap-anydpi-v26/eutube_mark.xml already exists upstream. SmartTube changed here.")
    body = open(os.path.join(here, "..", "art", MARK), encoding="utf-8").read()
    if 'android:viewportWidth="108"' not in body or "<path" not in body: stop(f"eutube/art/{MARK} is not a 108-unit vector any more.")
    os.makedirs(os.path.dirname(mark), exist_ok=True)
    open(mark, "w", encoding="utf-8").write(re.sub(r"<!--.*?-->", f"<!-- eutube's mark (T7, Jim 2026-12-04). Laid by eutube/android/apply.py from eutube/art/{MARK}: do not edit. -->", body, count=1, flags=re.S))
    n += 1
    # Loud if SmartTube adds another picture of its logo to what we build. app_icon.xml and eutube_mark.xml are ours (the adaptive icon).
    known = {"app_icon.png", "app_icon_alt.png", "app_banner.png", "app_logo.png", "app_logo_semi_grey.png", "app_logo_semi_red.png", "app_logo_none.png"}
    for base in ("smarttubetv/src/main/res", f"smarttubetv/src/{FLAVOUR}/res"):
        for d in os.listdir(os.path.join(src, base)):
            if d.startswith("mipmap"):
                extra = set(os.listdir(os.path.join(src, base, d))) - known - ({"app_icon.xml", "eutube_mark.xml"} if d == "mipmap-anydpi-v26" else set())
                if extra: stop(f"new pictures in {base}/{d}: {sorted(extra)}. Look at them: SmartTube's logo must not ship. SmartTube changed here.")
    print(f"  · {n} pictures: SmartTube's logo replaced by eutube's mark (T7) as icon, adaptive icon, TV-channel picture and on the TV banner; the corner logo empty")

    # ── THE PHONE INTERFACE ───────────────────────────────────────────────────────────────────
    # SmartTube is a TV app: its screens are AndroidX leanback, moved by a remote, and its README
    # says touch is not supported. eutube on a phone is a touch interface of OUR OWN over
    # SmartTube's data layer (MediaServiceCore) and player engine (common/exoplayer), neither of
    # which is changed: the module layer/eutubephone, laid above with the other layer files.
    # What SmartTube's own files need for it is exactly this:
    #  1. the module is named to Gradle and built into the app (F-Droid flavour only);
    #  2. the app may be installed where there is no leanback (a phone): "required" → false;
    #  3. ONE icon per launcher. Ours (PhoneHomeActivity) is the ordinary launcher's entry and
    #     hands over to SmartTube's interface at once on a TV or a screen without touch;
    #     SmartTube's start keeps the TV launcher's entry (LEANBACK_LAUNCHER) and everything else
    #     it answers to (links, search, share).
    # Not touched: SmartTube's "alternative app icon" (an alias, off unless the person turns it on
    # in SmartTube's settings; on a phone it would be a second icon opening the TV interface).
    if PHONE:
        edit("settings.gradle", "phone: the module is named", "include ':smarttubetv', ':common',", f"include ':{PHONE_MODULE}', ':smarttubetv', ':common',")
        edit(gradle, "phone: built into the app", "    implementation project(':doubletapplayerview')\n",
             "    implementation project(':doubletapplayerview')\n"
             f"    {FLAVOUR}Implementation project(':{PHONE_MODULE}') // eutube: the phone interface (eutube/android/layer/{PHONE_MODULE})\n")
        manifest = "smarttubetv/src/main/AndroidManifest.xml"
        edit(manifest, "phone: installs without leanback",
             '        android:name="android.software.leanback"\n        android:required="true" />',
             '        android:name="android.software.leanback"\n        android:required="false" />')
        # SmartTube's TV-channels module says "required" too, and when manifests are merged one
        # "true" wins: both must say false or the built app still asks for leanback.
        edit("leanbackassistant/src/main/AndroidManifest.xml", "phone: installs without leanback (TV channels module)",
             '        android:name="android.software.leanback"\n        android:required="true" />',
             '        android:name="android.software.leanback"\n        android:required="false" />')
        must(manifest, "touch is already optional", '        android:name="android.hardware.touchscreen"\n        android:required="false" />')
        edit(manifest, "phone: one launcher icon, ours",
             '                <category android:name="android.intent.category.DEFAULT"/>\n'
             '                <category android:name="android.intent.category.LAUNCHER" />\n'
             '                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />\n',
             '                <category android:name="android.intent.category.DEFAULT"/>\n'
             '                <!-- eutube: the ordinary launcher\'s entry is the phone interface, which hands over to this one on a TV -->\n'
             '                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />\n')
        # Our launcher entry names SmartTube's start by name (it cannot see the class): keep them in step.
        must(manifest, "SmartTube's start is still where the phone entry sends a TV",
             'android:name="com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"')
        home = open(os.path.join(layer, PHONE_MODULE, "src/main/java/com/eumeter/eutube/phone/ui/PhoneHomeActivity.kt"), encoding="utf-8").read()
        if '"com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity"' not in home: stop("PhoneHomeActivity.TV_ENTRY no longer names SmartTube's start.")
        # The engine classes the phone player builds, as SmartTube's TV player does: loud if one moves.
        for cls in ("exoplayer/controller/ExoPlayerController", "exoplayer/other/ExoPlayerInitializer",
                    "exoplayer/versions/renderer/CustomOverridesRenderersFactory", "exoplayer/versions/selector/RestoreTrackSelector",
                    # their stores the phone player reads and writes (layer/…/data/Watched.kt): resume, quality/speed/captions, SponsorBlock
                    "app/models/playback/service/VideoStateService", "prefs/PlayerData", "prefs/PlayerTweaksData", "prefs/SponsorBlockData"):
            if not os.path.isfile(os.path.join(src, "common/src/main/java/com/liskovsoft/smartyoutubetv2/common", cls + ".java")):
                stop(f"SmartTube's {cls} is gone; the phone player (layer/{PHONE_MODULE}/…/data/PhonePlayback.kt, Watched.kt) is built on it. SmartTube changed here.")
        # The remote (layer/…/core/LoungeWire.kt) says the commands SmartTube's receiver listens for and
        # reads the reports it writes: loud if their side of those words moves. No edit of theirs.
        lounge = "MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/youtubeapi/lounge"
        for word in ("setPlaylist", "play", "pause", "seekTo", "setVolume", "next", "previous", "stopVideo"):
            must(f"{lounge}/models/commands/CommandItem.java", f"remote: the receiver still hears '{word}'", f'"{word}"')
        for word in ("nowPlaying", "onStateChange", "onVolumeChanged", "req0__sc", "req0_videoId", "req0_currentTime", "req0_duration", "req0_state", "req0_volume"):
            must(f"{lounge}/CommandParams.java", f"remote: the receiver still reports '{word}'", f'"{word}"')
        must(f"{lounge}/BindParams.java", "remote: the lounge is still where it was", '"https://www.youtube.com/api/lounge/bc/bind"')
        must(f"{lounge}/InfoManager.java", "remote: a screen's token is still asked for the same way", '"https://www.youtube.com/api/lounge/pairing/get_lounge_token_batch"')
        # Finding a TV on the network (layer/…/core/Dial.kt, data/DialFind.kt) is the sender's half of what SmartTube's
        # DialServer answers: loud if their half moves. No edit of theirs, and no permission of ours: the search is
        # sent under INTERNET, the multicast lock is taken under CHANGE_WIFI_MULTICAST_STATE, and a TV is asked by
        # plain http, all three of which SmartTube's own manifest carries for its own DIAL server.
        dial = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/DialServer.java"
        for what, text in (("the search it answers", '"urn:dial-multiscreen-org:service:dial:1"'), ("the app it serves", 'APP_NAME = "YouTube"'),
                           ("where its apps are", '"Application-URL"'), ("the code a launch carries", '.get("pairingCode")'),
                           ("the state it serves", '"  <state>"'), ("the name it gives", '"    <friendlyName>"')):
            must(dial, f"finding a TV: SmartTube's DIAL server still has {what}", text)
        must(f"{lounge}/InfoManager.java", "finding a TV: a launch's pairing code is still registered with the lounge", '"https://www.youtube.com/api/lounge/pairing/register_pairing_code"')
        for what, text in (("INTERNET", '<uses-permission android:name="android.permission.INTERNET" />'),
                           ("CHANGE_WIFI_MULTICAST_STATE", '<uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" />'),
                           ("plain http to a TV", 'android:usesCleartextTraffic="true"')):
            must(manifest, f"finding a TV: SmartTube's manifest still allows {what}", text)
        # Signing in on a phone (layer/…/core/SignIn.kt) sends the person to the address SmartTube's own sign-in names.
        must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/YTSignInPresenter.java",
             "sign-in: the code is still entered at the same address", 'SIGN_IN_URL = "https://yt.be/activate"')
        # Sound in the background (layer/…/data/PlayService.kt) and the link to a TV (LinkService.kt) are foreground
        # services of the media-playback kind under the permissions SmartTube's own manifest asks. We add none:
        # loud if theirs go, because the services would then fail when started.
        for permission in ("android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"):
            must("common/src/main/AndroidManifest.xml", f"background play: SmartTube's manifest still asks {permission.rsplit('.', 1)[1]}", f'<uses-permission android:name="{permission}"')
        # A thing from one of the person's own sources plays through their engine by its address.
        must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/exoplayer/controller/ExoPlayerController.java",
             "sources: the engine still opens a plain address", "public void openUrlList(List<String> urlList)")
        # The TV's end of our own carrier has one way in: a button at the end of SmartTube's own
        # "Remote control" settings, opening our screen by name (common cannot see the class).
        remote_settings = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/settings/RemoteControlSettingsPresenter.java"
        edit(remote_settings, "carrier: 'Remote control from eutube' in the remote control settings",
             "        appendRemoveAllDevicesButton(settingsPresenter);\n",
             "        appendRemoveAllDevicesButton(settingsPresenter);\n"
             "        // eutube: our own carrier's screen (eutube/android/layer/eutubephone, tv/TvCarrierActivity)\n"
             "        settingsPresenter.appendSingleButton(UiOptionItem.from(\"Remote control from eutube\", option -> {\n"
             "            try { getContext().startActivity(new android.content.Intent().setClassName(getContext(), \"com.eumeter.eutube.phone.tv.TvCarrierActivity\").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) { }\n"
             "        }));\n")
        # What the TV's carrier calls of SmartTube's: loud if one moves.
        must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/PlaybackPresenter.java", "the player is opened by id as the carrier does", "public void openVideo(String videoId, boolean finishOnEnded, long timeMs, boolean incognito)")
        must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/models/playback/controllers/VideoLoaderController.java", "next is still loadNext", "public void loadNext()")
        print("  · the phone interface is in")

    # ── A TV IS FOUND WITH NOTHING SET UP ON IT ───────────────────────────────────────────────
    # Jim, 2026-12-08: YouTube on the phone and eutube on the TV "detect one another no set up
    # needed". SmartTube answers a phone's search only once its DIAL switch is on, and it starts
    # off. On a TV ours turns it on once (layer/common/.../tv/TvInCastList.java); the switch is
    # theirs and stays the person's. docs/remote.md 17.
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/prefs/RemoteControlData.java", "a TV is in the cast list from the first start",
         "        mDialUdn = Helpers.parseStr(split, 9);\n",
         "        mDialUdn = Helpers.parseStr(split, 9);\n"
         "        if (com.eumeter.eutube.tv.TvInCastList.turnOnNow(mContext, mAppPrefs)) { mIsDialEnabled = true; persistState(); } // eutube\n")

    # ── THE TV'S HOME AS ROWS THE PERSON CHOOSES ──────────────────────────────────────────────
    # Jim, 2026-12-04: "a customizable home grid for like recommended, followed creators, so on".
    # Ours load the rows and hold the choice (layer/common/.../tv/HomeRows.kt, TvHome.kt); of
    # SmartTube's: where Home's rows come from, the names over ours, and the two ways to the choice.
    browse = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/BrowsePresenter.java"
    edit(browse, "TV home: its rows are the person's",
         "        mRowMapping.put(MediaGroup.TYPE_HOME, getContentService().getHomeObserve());\n",
         "        mRowMapping.put(MediaGroup.TYPE_HOME, com.eumeter.eutube.tv.TvHome.observe(getContext(), getContentService())); // eutube\n")
    edit(browse, "TV home: the names over its rows",
         "                                if (TextUtils.isEmpty(videoGroup.getTitle())) {\n                                    videoGroup.setTitle(getContext().getString(R.string.suggestions));\n",
         "                                String eutubeTitle = isHomeSection() ? com.eumeter.eutube.tv.TvHome.title(getContext(), mediaGroup) : null; // eutube\n"
         "                                if (eutubeTitle != null) videoGroup.setTitle(eutubeTitle);\n"
         "                                if (TextUtils.isEmpty(videoGroup.getTitle())) {\n                                    videoGroup.setTitle(getContext().getString(R.string.suggestions));\n")
    edit(browse, "TV home: shown again when its rows change",
         "    private void filterHomeIfNeeded(List<MediaGroup> mediaGroups) {\n",
         "    /** eutube: the person changed what Home shows. Another section on screen is left alone. */\n"
         "    public void homeRowsChanged() {\n        if (getView() != null && isHomeSection()) refresh();\n    }\n\n"
         "    private void filterHomeIfNeeded(List<MediaGroup> mediaGroups) {\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/dialogs/menu/SectionMenuPresenter.java", "TV home: 'What Home shows', held on Home",
         "        appendReturnToBackgroundVideoButton();\n        appendRefreshButton();\n        appendUnpinVideoFromSidebarButton();\n        appendUnpinSectionFromSidebarButton();\n        appendMarkAllChannelsWatchedButton();\n",
         "        appendReturnToBackgroundVideoButton();\n        appendRefreshButton();\n"
         "        if (mSection != null && mSection.getId() == MediaGroup.TYPE_HOME) com.eumeter.eutube.tv.TvHome.appendButton(getContext(), mDialogPresenter); // eutube\n"
         "        appendUnpinVideoFromSidebarButton();\n        appendUnpinSectionFromSidebarButton();\n        appendMarkAllChannelsWatchedButton();\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/settings/MainUISettingsPresenter.java", "TV home: 'What Home shows' in the settings",
         "        appendTopButtonsCategory(settingsPresenter);\n        appendColorScheme(settingsPresenter);\n",
         "        com.eumeter.eutube.tv.TvHome.appendButton(getContext(), settingsPresenter); // eutube\n"
         "        appendTopButtonsCategory(settingsPresenter);\n        appendColorScheme(settingsPresenter);\n")

    # ── WHERE THE SUBTITLES STAND: THREE PLACES AND A WAY TO MOVE THE THIRD ───────────────────
    # Jim, 2026-12-14: subtitles standing over a video's own captions. Jim, 2026-12-23: "it is 3
    # options, top bottom and where you set them", and "a button next to the top bottom custom
    # rotation that is move subtitle position". In the TV player's row, right after SmartTube's
    # subtitles button, two of ours: the first goes round the three places, the second lets the
    # third be moved and seen moving. Ours are the rules (layer/common/…/subtitles/SubtitlePlace.kt),
    # the window in which they are moved, the sample line and what is kept (…/subtitles/
    # SubtitleMove.kt) and the buttons (layer/smarttubetv/…/tv/SubtitlePlaceAction.java,
    # SubtitleMoveAction.java); of SmartTube's, three lines: the buttons are added to the row,
    # their press is heard before SmartTube's own actions, and the cues on their way to its
    # subtitles view pass ours, which shows a sample line in the place of none while they are
    # moved. Both buttons set SmartTube's own "Subtitle bottom shift" through its own setter, so
    # drawing, saving and its list are its.
    glue = "smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/playback/other/VideoPlayerGlue.java"
    edit(glue, "subtitles: the two buttons beside the subtitles button",
         "            adapter.add(mActions.get(R.id.lb_control_closed_captioning));\n",
         "            adapter.add(mActions.get(R.id.lb_control_closed_captioning));\n"
         "            adapter.add(new com.eumeter.eutube.tv.SubtitlePlaceAction(getContext())); // eutube: top, bottom, where you set them\n"
         "            adapter.add(new com.eumeter.eutube.tv.SubtitleMoveAction(getContext())); // eutube: move subtitle position\n")
    edit(glue, "subtitles: the two buttons' press",
         "    public void onActionClicked(Action action) {\n        if (!dispatchAction(action)) {\n",
         "    public void onActionClicked(Action action) {\n"
         "        if (com.eumeter.eutube.tv.SubtitlePlaceAction.clicked(getContext(), action)\n"
         "                || com.eumeter.eutube.tv.SubtitleMoveAction.clicked(getContext(), action, getHost())) return; // eutube\n"
         "        if (!dispatchAction(action)) {\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/exoplayer/other/SubtitleManager.java", "subtitles: a sample line while they are moved and none is on screen",
         "            mSubtitleView.setCues(forceCenterAlignment(cues));\n",
         "            mSubtitleView.setCues(com.eumeter.eutube.subtitles.SubtitleSample.or(mSubtitleView, forceCenterAlignment(cues))); // eutube\n")
    must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/exoplayer/other/SubtitleManager.java", "subtitles: SmartTube still lays them out by its own setting", "mSubtitleView.setBottomPaddingFraction(mPlayerData.getSubtitlePosition());")
    must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/prefs/PlayerData.java", "subtitles: the place is still getSubtitlePosition", "public float getSubtitlePosition()")
    must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/prefs/PlayerData.java", "subtitles: the place is still set by setSubtitlePosition", "public void setSubtitlePosition(float position) {")
    must("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/utils/AppDialogUtil.java", "subtitles: its list still goes in steps of 2.5 (80, 30 and 10 are on it)", "Helpers.range(0, 100, 2.5f)")

    # ── FILMS AND SERIES IN THE SEARCH ────────────────────────────────────────────────────────
    # Jim, 2026-12-17: one search over YouTube and the services the person pays for, a title
    # opening in the service's own app. Ours are the catalogue, the row and the opening (layer/common/
    # …/films/); of SmartTube's: the search asks ours beside its own, our row stands over YouTube's,
    # and a press, a hold, a selection or the row's end on a film is ours and never SmartTube's
    # (their cards lead to the player, and a film has no video). docs/films.md.
    search = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/SearchPresenter.java"
    edit(search, "films: asked beside YouTube", "        getView().clearSearch();\n\n        mLoadAction = contentService.getSearchObserve(",
         "        getView().clearSearch();\n\n"
         "        com.eumeter.eutube.films.TvFilms.search(getContext(), searchText, group -> { if (getView() != null) getView().updateSearch(group); }); // eutube\n\n"
         "        mLoadAction = contentService.getSearchObserve(")
    edit(search, "films: an old question is dropped", "    public void disposeActions() {\n", "    public void disposeActions() {\n        com.eumeter.eutube.films.TvFilms.stop(); // eutube\n")
    edit(search, "films: one selected is not a video to come back to", "        mCurrentVideo = item;\n",
         "        mCurrentVideo = com.eumeter.eutube.films.TvFilms.isFilm(item) ? null : item; // eutube\n")
    edit(search, "films: a press opens the service's app", "        VideoActionPresenter.instance(getContext()).apply(item);\n",
         "        if (com.eumeter.eutube.films.TvFilms.clicked(getContext(), item)) return; // eutube\n        VideoActionPresenter.instance(getContext()).apply(item);\n")
    edit(search, "films: a hold does the same", "        VideoMenuPresenter.instance(getContext()).showMenu(item);\n",
         "        if (com.eumeter.eutube.films.TvFilms.clicked(getContext(), item)) return; // eutube\n        VideoMenuPresenter.instance(getContext()).showMenu(item);\n")
    edit(search, "films: the row's next page is ours", '        if (item.getGroup() == null) {\n            Log.e(TAG, "Can\'t scroll. Video group is null.");\n',
         '        if (com.eumeter.eutube.films.TvFilms.isFilm(item)) { com.eumeter.eutube.films.TvFilms.more(getContext(), group -> { if (getView() != null) getView().updateSearch(group); }); return; } // eutube\n        if (item.getGroup() == null) {\n            Log.e(TAG, "Can\'t scroll. Video group is null.");\n')
    edit(search, "films: their settings in the search's own", "        appendFilterByDateCategory(settingsPresenter);\n        appendFilterByDurationCategory(settingsPresenter);\n",
         "        com.eumeter.eutube.films.TvFilms.appendButton(getContext(), settingsPresenter); // eutube\n        appendFilterByDateCategory(settingsPresenter);\n        appendFilterByDurationCategory(settingsPresenter);\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/presenters/settings/SearchSettingsPresenter.java", "films: their settings in Settings > Search",
         "        appendSpeechRecognizerCategory(settingsPresenter);\n        appendMiscCategory(settingsPresenter);\n",
         "        com.eumeter.eutube.films.TvFilms.appendButton(getContext(), settingsPresenter); // eutube\n        appendSpeechRecognizerCategory(settingsPresenter);\n        appendMiscCategory(settingsPresenter);\n")
    edit("smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/search/tags/SearchTagsFragment.java", "films: their row over YouTube's",
         "            attachAdapter(getResultsAdapter().size(), rowHeader, mediaGroupAdapter);\n",
         "            int eutubeFirst = mediaGroupId == com.eumeter.eutube.films.TvFilms.ROW ? findResultsIndex() : -1; // eutube: films over YouTube's rows\n"
         "            attachAdapter(eutubeFirst >= 0 ? eutubeFirst : getResultsAdapter().size(), rowHeader, mediaGroupAdapter);\n")
    # ── WHO YOUTUBE TAKES THE DEVICE FOR, NOT SIGNED IN, IS KEPT ────────────────────────────────
    # Jim, 2026-12-27: "make sure eutube updates don't throw out learned recs when not signed in". SmartTube sends
    # the visitor cookies it keeps with each start's first request and then keeps ONLY what that answer set: an
    # answer that sets none, or some, left a stranger at the next start. Every update is such a start. Ours lays the
    # answer over what is kept, name by name (layer/MediaServiceCore/…/keep/VisitorKeep.java, tested in eutubephone).
    edit("MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/youtubeapi/app/AppServiceCore.java", "the visitor is kept until YouTube gives another",
         "            getData().setVisitorCookie(RetrofitHelper.getCookies(response));\n",
         "            getData().setVisitorCookie(com.eumeter.eutube.keep.VisitorKeep.merge(visitorCookie, RetrofitHelper.getCookies(response))); // eutube: laid over what is kept, never in its place\n")
    must("MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/youtubeapi/app/AppServiceCore.java", "what is kept is what was sent", "        String visitorCookie = getData().getVisitorCookie();\n        Call<AppInfo> wrapper = mAppApi.getAppInfo(userAgent, visitorCookie);")
    # What SmartTube does when it finds its own version changed is read here, so a new pin that does more stops the
    # build: today it forgets which client it speaks as and which page failed, nothing a person would miss. And the
    # visitor cookies are still the 22nd field of the one file, read back at start (android/keeps.list has every
    # store's name; android/tests/update_keeps.py reads them in the built file).
    msd = "MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/youtubeapi/service/internal/MediaServiceData.java"
    must(msd, "a changed version resets only the client type and the failed page",
         "    private void resetSensitiveData() {\n        mClientType = -1;\n        mFailedAppInfo = null;\n    }\n")
    must(msd, "the visitor cookies are read back at start", "        mVisitorCookie = Helpers.parseStr(split, 21);\n")
    must(msd, "nothing but a changed version name resets", "        if (isAppUpdated) {\n            resetSensitiveData();\n")
    must("MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/youtubeapi/service/YouTubeServiceManager.java", "SmartTube's one call that forgets the visitor is still switched off",
         "        //AppService.instance().invalidateVisitorData();\n")
    # ── A RESTORED BACKUP LEAVES OUR OWN STORES ────────────────────────────────────────────────
    # SmartTube's restore (from the device, and from Google Drive) empties the whole preferences folder first. Ours
    # are not in its backups (some hold keys), so a restore took the paired TVs, the sources and the films key and
    # gave nothing back. Ours empties it of everything but the files named eutube_… (layer/common/…/keep/OursStay.java).
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/BackupAndRestoreManager.java", "a restored backup leaves our stores",
         "            // remove old data\n            FileHelpers.delete(mSharedPrefsDir);\n",
         "            // remove old data\n            com.eumeter.eutube.keep.OursStay.clear(mSharedPrefsDir); // eutube: all but ours, which no backup holds\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/GDriveBackupManager.java", "a backup restored from Drive leaves our stores",
         "                    for (String dataDir : mDataDirs) {\n                        FileHelpers.delete(dataDir);\n                    }\n",
         "                    for (String dataDir : mDataDirs) {\n                        com.eumeter.eutube.keep.OursStay.clear(new File(dataDir)); // eutube: all but ours\n                    }\n", count=2)
    # ── A PLAYBACK ERROR CAN BE READ ──────────────────────────────────────────────────────────
    # Jim, 2026-12-27, from his projector: "error messages too quick to catch". SmartTube says a playback error in a
    # toast that the next one cancels, and tries again by itself. Here each one is also kept (the last 30, with nothing
    # in them that says which video, whose account or which address: layer/common/…/errors/PlaybackErrors.java), one
    # line stands in the player while it tries again and goes when playing resumes, and when SmartTube switches
    # subtitles off because of an error it says so. The list is read in Settings > About (TV) and in the phone's
    # settings. SmartTube's own messages and its mending are left as they are.
    fixer = "common/src/main/java/com/liskovsoft/smartyoutubetv2/common/app/models/playback/controllers/ErrorFixerController.java"
    edit(fixer, "a playback error is kept and said while it tries again",
         "        if (applySabrErrorAction(error)) {\n            return;\n        }\n\n        applyEngineErrorAction(type, rendererIndex, error);\n",
         "        com.eumeter.eutube.errors.ErrorStore.engine(getContext(), getActivity(), type, rendererIndex, error); // eutube\n\n"
         "        if (applySabrErrorAction(error)) {\n            return;\n        }\n\n        applyEngineErrorAction(type, rendererIndex, error);\n")
    edit(fixer, "a video that could not be loaded is kept too",
         "        String message = error.getMessage();\n        String className = error.getClass().getSimpleName();\n",
         "        com.eumeter.eutube.errors.ErrorStore.format(getContext(), getActivity(), error); // eutube\n\n"
         "        String message = error.getMessage();\n        String className = error.getClass().getSimpleName();\n")
    edit(fixer, "subtitles switched off because of an error: said",
         "    private void disableSubtitles() {\n",
         "    private void disableSubtitles() {\n"
         "        com.eumeter.eutube.errors.ErrorStore.subtitlesOff(getContext(), getActivity()); // eutube: so the person knows why they went\n")
    edit(fixer, "the line goes when playing resumes",
         "        mBufferingDetector.onStopBuffering();\n        mSabrErrorFixAttempts = 0;\n",
         "        mBufferingDetector.onStopBuffering();\n        mSabrErrorFixAttempts = 0;\n"
         "        com.eumeter.eutube.errors.ErrorLine.gone(getActivity()); // eutube: a change is said, a state is not left standing\n")
    edit(fixer, "the line goes with the player",
         "    public void onFinish() {\n        mBufferingDetector.reset();\n",
         "    public void onFinish() {\n        mBufferingDetector.reset();\n"
         "        com.eumeter.eutube.errors.ErrorLine.closed(getActivity()); // eutube\n")
    must(fixer, "their own message is still shown", "            MessageHelpers.showLongMessage(getContext(), errorMessage);\n")

    # ── THE COUNTRY IS WHERE THE DEVICE IS, NOT WHAT IT SPEAKS ─────────────────────────────────
    # Jim, 2026-12-20: "nothing should ever default to united states". SmartTube tells YouTube the
    # country of the device's LANGUAGE; a phone in Berlin that speaks English (United States) was given
    # what is popular there. Now the country it is in (layer/common/…/films/Here.kt says the same for
    # films), unless the person chose one in SmartTube's own Settings › Language & country.
    edit("MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/googlecommon/common/locale/LocaleManager.java", "the country is where the device is",
         "        mCountry = locale.getCountry();\n",
         "        String eutubeHere = eutubeCountry(); // eutube: where the device is, not what it speaks\n"
         "        mCountry = eutubeHere != null ? eutubeHere : locale.getCountry();\n")
    edit("MediaServiceCore/youtubeapi/src/main/java/com/liskovsoft/googlecommon/common/locale/LocaleManager.java", "where the device is",
         "    private void initUtcOffset() {\n",
         "    /** eutube: the mobile network's country, the SIM's, or the clock's place; null when the person chose one, or none is known. */\n"
         "    private static String eutubeCountry() {\n"
         "        try {\n"
         "            if (!GlobalPreferences.isInitialized()) return null;\n"
         "            android.content.Context context = GlobalPreferences.sInstance.getContext();\n"
         "            String chosen = new LocaleUpdater(context).getPreferredCountry();\n"
         "            if (chosen != null && !chosen.isEmpty()) return null;\n"
         "            android.telephony.TelephonyManager phone = (android.telephony.TelephonyManager) context.getSystemService(android.content.Context.TELEPHONY_SERVICE);\n"
         "            String said = phone == null ? null : phone.getNetworkCountryIso();\n"
         "            if (said == null || said.length() != 2) said = phone == null ? null : phone.getSimCountryIso();\n"
         "            if ((said == null || said.length() != 2) && VERSION.SDK_INT >= 24) said = android.icu.util.TimeZone.getRegion(TimeZone.getDefault().getID());\n"
         "            return said != null && said.length() == 2 ? said.toUpperCase(Locale.ROOT) : null;\n"
         "        } catch (Exception e) { return null; }\n"
         "    }\n\n"
         "    private void initUtcOffset() {\n")
    # A TV running eutube names its screen in the state of its app, as a TV with YouTube's own app does, so a phone links
    # without waiting for YouTube to pass a code round (Jim, 2026-12-20: "the tv answered but youtube did not link it in
    # time"). And a code that could not be registered is tried again: theirs tried once and said nothing.
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/DialServer.java", "linking a phone: the TV names its screen",
         '                "  <state>" + (mAppRunning ? "running" : "stopped") + "</state>\\n" +\n',
         '                "  <state>" + (mAppRunning ? "running" : "stopped") + "</state>\\n" +\n'
         '                eutubeScreen() +\n')
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/DialServer.java", "linking a phone: which screen",
         "    private String appStatus() {\n",
         "    /** eutube: this TV's screen at YouTube, once it has one. */\n"
         "    private static String eutubeScreen() {\n"
         "        try {\n"
         "            com.liskovsoft.youtubeapi.lounge.models.bind.ScreenIdV2 screen = com.liskovsoft.youtubeapi.service.internal.MediaServiceData.instance().getScreenId(); // 32.99s: the id with its secret; only the id is named\n"
         "            String id = screen == null ? null : screen.getScreenId();\n"
         "            return id == null || id.isEmpty() ? \"\" : \"  <additionalData><screenId>\" + escapeXml(id) + \"</screenId></additionalData>\\n\";\n"
         "        } catch (Exception e) { return \"\"; }\n"
         "    }\n\n"
         "    private String appStatus() {\n")
    edit("common/src/main/java/com/liskovsoft/smartyoutubetv2/common/misc/DialServer.java", "linking a phone: a code is registered again when it failed",
         "            if (mRemoteControlService.registerPairingCode(pairingCode) && mOnLaunch != null) {\n",
         "            boolean registered = false;\n"
         "            for (int i = 0; i < 4 && !registered; i++) { // eutube: theirs tried once\n"
         "                try {\n"
         "                    if (i > 0) Thread.sleep(2_000);\n"
         "                    registered = mRemoteControlService.registerPairingCode(pairingCode);\n"
         "                } catch (Exception e) { Log.e(TAG, \"Pairing code: %s\", e.getMessage()); }\n"
         "            }\n"
         "            if (registered && mOnLaunch != null) {\n")
    print("eutube layer laid.")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(repo, "..", "eutube-smarttube"))
