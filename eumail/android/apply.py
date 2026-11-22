#!/usr/bin/env python3
"""Lays eumail's layer over Thunderbird for Android's source.

    python3 apply.py <thunderbird-android source tree>

eumail is Thunderbird for Android (Apache-2.0, github.com/thunderbird/
thunderbird-android) with a thin layer of ours — built the way eubrowser is
built from Firefox (eumail/CLAUDE.md). This script IS the layer: it first
returns every file it touches to exactly what upstream shipped, then makes
each change below. A new Thunderbird release is therefore: check out the
new tag (fetch.sh), run this again, build (build.sh).

Every edit names the exact text it expects and fails loudly if that text is
missing or ambiguous: a release that moved something stops here, with the
edit's name, instead of quietly producing an app that is half Thunderbird.

What the layer does (docs/EUMAIL.md has the why and the plan):
  LAYER-ONLY (new files laid beside upstream's, nothing of theirs edited)
  - the family's colours for the legacy (XML) screens: an app-module
    resource file that overrides the theme library's colour names
  - the family seam provider com.eumeter.eumail.family (accounts, inbox,
    search; read / unread through Thunderbird's own controller, v2) and the
    eu://eumail links (thread, reply, compose)
  - the mark (M12, Jim 2026-11-20) wherever the app shows a logo through
    an Android resource: the launcher (adaptive + the PNGs older phones
    use), About and the home-screen shortcut (ic_app_logo), the small icon
    of the "checking mail / waiting for mail" notifications
    (ic_logo_thunderbird_white). Same-named files in the app module, which
    win over the theme library's.
  PATCHES TO UPSTREAM FILES (small, named, re-applied each release)
  - app id com.eumeter.eumail, name "eumail" (system and every text shown)
  - the client name sent to mail servers (IMAP ID): "eumail"
  - the Compose screens' colours (Thunderbird's Bolt theme colour values)
  - the app module's manifest: the provider, the link activity, the seam permission
  - the app module's dependencies: the five modules the provider reads through
  - release signing: left to build.sh (the family's key), never Thunderbird's
  - the Compose screens' logo (welcome, account setup's header): the one
    art file bolt_thunderbird_logo.xml is replaced whole by the mark
    (Compose resources are not Android resources: no overlay can win)
"""
import os, re, shutil, subprocess, sys

here = os.path.dirname(os.path.abspath(__file__))
layer = os.path.join(here, "layer")
APP = "app-thunderbird"
THEME_KT = "components/ui/bolt/src/commonMain/kotlin/net/thunderbird/components/ui/bolt/theme/thunderbird/ThemeColors.kt"
NAME = "eumail"
APP_ID = "com.eumeter.eumail"

# ── the family's colours (eu-look EuFamilyTheme: dark and light, copied, never re-chosen) ──
GROUND = "#0D0A08"
DARK = {
    "Primary": "#D4860A", "OnPrimary": "#14110E", "PrimaryContainer": "#8A5500", "OnPrimaryContainer": "#E8B84B",
    "Secondary": "#FDD835", "OnSecondary": "#14110E", "SecondaryContainer": "#262119", "OnSecondaryContainer": "#E4DACD",
    "Tertiary": "#E8B84B", "OnTertiary": "#14110E", "TertiaryContainer": "#262119", "OnTertiaryContainer": "#E4DACD",
    "Error": "#CF4A35", "OnError": "#E4DACD", "ErrorContainer": "#3A1A14", "OnErrorContainer": "#F2B8AA",
    "SurfaceDim": "#14110E", "Surface": "#1C1815", "SurfaceBright": "#2E2820", "OnSurface": "#E4DACD", "OnSurfaceVariant": "#9A8878",
    "SurfaceContainerLowest": GROUND, "SurfaceContainerLow": "#1C1815", "SurfaceContainer": "#262119",
    "SurfaceContainerHigh": "#2E2820", "SurfaceContainerHighest": "#2E2820",
    "SurfaceInverse": "#E4DACD", "OnSurfaceInverse": "#14110E", "PrimaryInverse": "#8A5500",
    "Outline": "#332C26", "OutlineVariant": "#332C26",
}
LIGHT = {
    "Primary": "#8A5500", "OnPrimary": "#E4DACD", "PrimaryContainer": "#E6DCCB", "OnPrimaryContainer": "#1A130A",
    "Secondary": "#8A5500", "OnSecondary": "#E4DACD", "SecondaryContainer": "#E6DCCB", "OnSecondaryContainer": "#1A130A",
    "Tertiary": "#8A5500", "OnTertiary": "#E4DACD", "TertiaryContainer": "#E6DCCB", "OnTertiaryContainer": "#1A130A",
    "Error": "#CF4A35", "OnError": "#FFFFFF", "ErrorContainer": "#F9DED8", "OnErrorContainer": "#3A1A14",
    "SurfaceDim": "#E0D6C6", "Surface": "#EDE5D8", "SurfaceBright": "#F5EFE6", "OnSurface": "#1A130A", "OnSurfaceVariant": "#5E544A",
    "SurfaceContainerLowest": "#FBF7F1", "SurfaceContainerLow": "#F5EFE6", "SurfaceContainer": "#F1EADF",
    "SurfaceContainerHigh": "#EBE3D5", "SurfaceContainerHighest": "#E6DCCB",
    "SurfaceInverse": "#2E2820", "OnSurfaceInverse": "#E4DACD", "PrimaryInverse": "#D4860A",
    "Outline": "#8A7D6E", "OutlineVariant": "#D3C8B6",
}
# Bolt's Compose scheme names the same roles in lowerCamel; a few differ in name
BOLT_NAME = {"SurfaceInverse": "inverseSurface", "OnSurfaceInverse": "inverseOnSurface", "PrimaryInverse": "inversePrimary"}

# Texts that keep the word "Thunderbird" because there it is true (Thunderbird's own
# services, its donation pages, its desktop program). Grown as releases need.
KEEP_THUNDERBIRD = {
    "about_app_authors_thunderbird",          # "Thunderbird Mobile Team": who wrote it
    "settings_ui_telemetry_description",      # Mozilla's data collection is about Thunderbird (to be OFF by default in eumail: stage M1 of docs/EUMAIL.md, NOT DONE YET: until it is, this build still has it on)
    "onboarding_welcome_developed_by",        # "Developed by … MZLA Technologies …": who made it
    "migration_qrcode_scanning_instructions", # the QR code comes from Thunderbird Desktop, truly
}
# …and texts whose names start so: bringing accounts over from Thunderbird on the desktop.
KEEP_PREFIXES = ("onboarding_migration_thunderbird_",)
# Whole modules whose texts speak of Thunderbird itself and stay true: donating to the
# Thunderbird project (its funding screens), and the component catalogue (a developer tool).
KEEP_MODULES = ("feature/funding/", "components/ui/catalog/")
_STRING = re.compile(r'<!--.*?-->|(<string\s+name="([^"]+)"[^>]*>)(.*?)(</string>)', re.S)


def main(src):
    if not os.path.isdir(os.path.join(src, APP)):
        sys.exit(f"no Thunderbird for Android source at {src} (see eumail/CLAUDE.md)")
    # 1 · back to exactly what upstream shipped, for everything the layer touches
    subprocess.run(["git", "-C", src, "checkout", "--", "."], check=True)
    subprocess.run(["git", "-C", src, "clean", "-fdq", "--", f"{APP}/src"], check=True)

    def edit(rel, name, old, new, count=1):
        path = os.path.join(src, rel)
        text = open(path, encoding="utf-8").read()
        n = text.count(old)
        if n != count:
            sys.exit(f"edit '{name}': expected {count} of the text in {rel}, found {n}. Upstream moved it; mend this edit.")
        open(path, "w", encoding="utf-8").write(text.replace(old, new))

    def overlay(rel, content=None, source=None):
        path = os.path.join(src, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if source: shutil.copyfile(source, path)
        else: open(path, "w", encoding="utf-8").write(content)

    gradle = f"{APP}/build.gradle.kts"
    # 2 · identity
    edit(gradle, "app id", 'applicationId = "net.thunderbird.android"', f'applicationId = "{APP_ID}"')
    edit(gradle, "client name sent to servers", '"\\"Thunderbird for Android\\""', f'"\\"{NAME}\\""')
    edit(gradle, "release signing is build.sh's",
         "            signingConfig = signingConfigs.getByType(SigningType.TB_RELEASE)\n",
         "            // eumail: signed by eumail/android/build.sh with the family's key\n")
    edit(gradle, "the modules the family provider reads through",
         "    implementation(projects.legacy.core)\n",
         "    implementation(projects.legacy.core)\n"
         "    // eumail: the family seam provider (layer/kotlin)\n"
         "    implementation(projects.legacy.di)\n"
         "    implementation(projects.legacy.mailstore)\n"
         "    implementation(projects.legacy.message)\n"
         "    implementation(projects.core.android.account)\n"
         "    implementation(projects.mail.common)\n")
    edit(f"{APP}/src/main/res/values/strings.xml", "app name",
         '<string name="app_name" translatable="false">Thunderbird</string>',
         f'<string name="app_name" translatable="false">{NAME}</string>')
    rename_thunderbird(src)

    # 3 · the family seam and links (layer-only files + the manifest entries that name them)
    kt = f"{APP}/src/main/kotlin/net/thunderbird/android/eumail"
    for f in ("EumailFamilyProvider.kt", "EumailLinkActivity.kt"):
        overlay(f"{kt}/{f}", source=os.path.join(layer, "kotlin", f))
    manifest = f"{APP}/src/main/AndroidManifest.xml"
    edit(manifest, "the family's permission and its siblings",
         '    android:installLocation="auto"\n    >\n',
         '    android:installLocation="auto"\n    >\n\n'
         '    <!-- eumail: the family seam (eu-seam). Signature-level: only apps signed with the family key. -->\n'
         '    <permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="signature" />\n'
         '    <uses-permission android:name="com.eumeter.permission.FAMILY_SEAM" />\n'
         '    <queries>\n'
         + "".join(f'        <package android:name="{p}" />\n' for p in FAMILY) +
         '    </queries>\n')
    edit(manifest, "the provider and the link activity",
         "\n    </application>",
         "\n        <!-- eumail: the family's door (EumailFamilyProvider) and links (EumailLinkActivity) -->\n"
         "        <provider\n"
         "            android:name=\"net.thunderbird.android.eumail.EumailFamilyProvider\"\n"
         "            android:authorities=\"com.eumeter.eumail.family\"\n"
         "            android:exported=\"true\"\n"
         "            android:permission=\"com.eumeter.permission.FAMILY_SEAM\" />\n"
         "        <activity\n"
         "            android:name=\"net.thunderbird.android.eumail.EumailLinkActivity\"\n"
         "            android:exported=\"true\"\n"
         "            android:theme=\"@android:style/Theme.Translucent.NoTitleBar\">\n"
         "            <intent-filter>\n"
         "                <action android:name=\"android.intent.action.VIEW\" />\n"
         "                <category android:name=\"android.intent.category.DEFAULT\" />\n"
         "                <data android:scheme=\"eu\" android:host=\"eumail\" />\n"
         "            </intent-filter>\n"
         "        </activity>\n"
         "    </application>")

    # 4 · the family's colours: XML screens (overlay) and Compose screens (patch)
    overlay(f"{APP}/src/main/res/values/eu_colors.xml", colours_xml())
    recolour_bolt(src)

    # 5 · the mark (M12, chosen by Jim 2026-11-20; eumail/art)
    overlay(f"{APP}/src/main/res/drawable/eu_mark_placeholder.xml", source=os.path.join(layer, "res", "drawable", "eu_mark_placeholder.xml"))
    overlay(f"{APP}/src/main/res/values/eu_launcher.xml", '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            f'    <color name="eu_launcher_ground">{GROUND}</color>\n</resources>\n')
    overlay(f"{APP}/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", source=os.path.join(layer, "res", "mipmap-anydpi-v26", "ic_launcher.xml"))
    # …and everywhere else Thunderbird's own logo was still shown (Jim, 2026-11-22: "still use old logos heavily").
    # Before Android 8 the launcher takes these PNGs (drawn from the same mark by eubrowser/art/build_icon.py's tile):
    for d in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
        overlay(f"{APP}/src/main/res/mipmap-{d}/ic_launcher.png", source=os.path.join(layer, "res", f"mipmap-{d}", "ic_launcher.png"))
    # LAYER-ONLY: the theme library's logo drawables, overridden by name from the app module (as eu_colors.xml does
    # its colours). ic_app_logo is the theme's `appLogo`: About, and the icon of a home-screen shortcut.
    mark = open(os.path.join(layer, "res", "drawable", "eu_mark_placeholder.xml"), encoding="utf-8").read()
    overlay(f"{APP}/src/main/res/drawable/ic_app_logo.xml", mark_close(mark, 72))
    overlay(f"{APP}/src/main/res/drawable/ic_app_logo_monochrome.xml", mark_close(mark, 72, white=True))
    overlay(f"{APP}/src/main/res/drawable/ic_logo_thunderbird_white.xml", mark_close(mark, 24, white=True))
    # PATCH (an art file replaced whole): the Compose screens' logo — the welcome screen, account setup's header.
    bolt_logo = "components/ui/bolt/src/commonMain/composeResources/drawable/bolt_thunderbird_logo.xml"
    if not os.path.isfile(os.path.join(src, bolt_logo)):
        sys.exit(f"edit 'Compose logo': {bolt_logo} is gone. Upstream moved its logo; mend this edit.")
    overlay(bolt_logo, mark_close(mark, 72))
    print("eumail layer laid.")


FAMILY = ["com.eumeter.app", "com.eumeter.eumessages", "com.eumeter.euview", "com.eumeter.eufiles", "com.eumeter.keys", "com.eumeter.eulock"]


# The mark's own box inside the launcher's 108-unit space (its outline runs 30…78 across), with a little air.
MARK_BOX = (27.0, 27.0, 54.0)


def mark_close(mark, dp, white=False):
    """The launcher's mark (drawn small in the middle of 108 units, as an adaptive icon wants) as a logo that
    FILLS its box, for the places that draw a logo edge to edge. [white]: one flat colour, for a notification's
    small icon and a themed icon (Android uses only its shape). One source: the layer's mark file."""
    body = re.search(r"<vector[^>]*>(.*)</vector>", mark, re.S)
    if not body or "<path" not in body.group(1): sys.exit("the mark file is not a vector with paths (eumail/android/layer/res/drawable)")
    paths = body.group(1).strip()
    if white:
        paths = re.sub(r"<aapt:attr name=\"android:fillColor\">.*?</aapt:attr>", "", paths, flags=re.S)
        paths = re.sub(r' android:fillColor="[^"]*"', "", paths)
        paths, n = re.subn(r"<path ", '<path android:fillColor="#FFFFFF" ', paths)
        if "gradient" in paths or n == 0: sys.exit("the mark could not be made one colour (its file changed shape)")
    x, y, side = MARK_BOX
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- eumail's mark (M12), filling its box. Written by eumail/android/apply.py from the layer's mark: do not edit. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
            f'android:width="{dp}dp" android:height="{dp}dp" android:viewportWidth="{side:g}" android:viewportHeight="{side:g}">\n'
            f'<group android:translateX="{-x:g}" android:translateY="{-y:g}">\n{paths}\n</group>\n</vector>\n')


def colours_xml():
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             "<!-- eumail: the family's colours over Thunderbird's theme library (same names; the app module wins). -->",
             "<resources>"]
    for scheme, prefix in ((LIGHT, "light"), (DARK, "dark")):
        for role, hexv in scheme.items():
            lines.append(f'    <color name="{prefix}{role}">{hexv}</color>')
    lines.append(f'    <color name="launcher_icon_background">{GROUND}</color>')
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def recolour_bolt(src):
    """Thunderbird's Compose screens take their colours from ThemeColors.kt: each role the family names is rewritten there."""
    path = os.path.join(src, THEME_KT)
    text = open(path, encoding="utf-8").read()
    for block, scheme in (("lightThemeColorScheme", LIGHT), ("darkThemeColorScheme", DARK)):
        start = text.find(f"internal val {block} = ThemeColorScheme(")
        if start < 0: sys.exit(f"edit 'Compose colours': {block} not found in {THEME_KT}")
        end = text.find("\n)\n", start)
        body = text[start:end]
        for role, hexv in scheme.items():
            name = BOLT_NAME.get(role, role[0].lower() + role[1:])
            pat = re.compile(r"(\n    " + re.escape(name) + r" = Color\(color = )0x[0-9A-Fa-f]{8}(\),)")
            body, n = pat.subn(lambda m: m.group(1) + "0xFF" + hexv[1:].upper() + m.group(2), body)
            if n != 1: sys.exit(f"edit 'Compose colours': role {name} found {n} times in {block}")
        text = text[:start] + body + text[end:]
    open(path, "w", encoding="utf-8").write(text)


def rename_thunderbird(src):
    """Every text the app shows says eumail, in every language (KEEP_THUNDERBIRD names what stays)."""
    changed = 0
    for root, dirs, files in os.walk(src):
        dirs[:] = [d for d in dirs if d not in (".git", "build", ".gradle")]
        rel = os.path.relpath(root, src).replace(os.sep, "/") + "/"
        if "/src/main/res/values" not in "/" + rel or rel.startswith(KEEP_MODULES): continue
        for f in files:
            if not f.endswith(".xml") or not f.startswith("strings"): continue
            path = os.path.join(root, f)
            text = open(path, encoding="utf-8").read()
            if "Thunderbird" not in text: continue
            def sub(m):
                if not m.group(2) or m.group(2) in KEEP_THUNDERBIRD or m.group(2).startswith(KEEP_PREFIXES) or "Thunderbird" not in m.group(3): return m.group(0)
                return m.group(1) + m.group(3).replace("Thunderbird for Android", NAME).replace("Thunderbird", NAME) + m.group(4)
            new = _STRING.sub(sub, text)
            if new != text:
                open(path, "w", encoding="utf-8").write(new); changed += 1
    print(f"renamed Thunderbird → {NAME} in {changed} string files")


if __name__ == "__main__":
    if len(sys.argv) != 2: sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
