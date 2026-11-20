#!/usr/bin/env python3
"""Lays euoffice's layer over Collabora Office's Android app.

    python3 apply.py <Collabora monorepo tree>      (default: ../euoffice-collabora/android)

euoffice is Collabora Office (MPL-2.0, gerrit.collaboraoffice.com/online)
with a thin layer of ours, built the way eumail is built from Thunderbird
(euoffice/CLAUDE.md). Most of the layer is NOT here: it is the branding
folder (euoffice/branding: colours, name, mark) and the configure switches
in build.sh, both upstream's own supported ways to brand a build. This
script makes the few named edits those cannot, each failing loudly when a
release moves its text.

What it lays (docs/EUOFFICE.md has the why):
  LAYER-ONLY (new files beside upstream's)
  - the family seam provider com.eumeter.euoffice.family (hello, recent)
    and the eu://euoffice links (doc, home), in Java as the app module is
  - the app's languages for Android's per-app language setting
    (res/xml/eu_locales.xml, from layer.LANGS)
  PATCHES TO UPSTREAM FILES (small, named, re-laid each release)
  - the app module's manifest: the seam permission, the family <queries>,
    the provider and the link activity, the app's languages
  - the native screens' accent: LibreOfficeTheme takes the family amber
    (the colour values live in the branding folder: eu_family.xml)
  - Microsoft formats first: a new document is .docx / .xlsx / .pptx
  - the APK carries euoffice's fonts (Gelasio, Selawik) and the thesaurus
    files of the dictionaries upstream already bundles
  NOT CHANGED, ON PURPOSE
  - opening links and sharing: upstream already uses plain ACTION_VIEW and
    the system chooser — the person's choice, never a family app forced
  - INTERNET stays (Jim 2026-11-20: allowed, never required); Collabora's
    Android app has no telemetry or update check, and the "rate the app"
    prompt is only built with --enable-android-google-play, which build.sh
    never passes
"""
import os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import layer  # noqa: E402

APP = "android/app"
MANIFEST = f"{APP}/src/main/AndroidManifest.xml"
THEMES = f"{APP}/src/main/res/values/themes.xml"
JAVA = f"{APP}/src/main/java/com/eumeter/euoffice"


def main(src):
    t = layer.Tree(src)
    if not os.path.isdir(os.path.join(t.src, APP)):
        sys.exit(f"no Collabora Android app at {t.src}/{APP} (see euoffice/CLAUDE.md)")

    # 1 · the family seam and links (layer-only files + the manifest entries naming them)
    for f in ("EuofficeFamilyProvider.java", "EuofficeLinkActivity.java"):
        t.overlay(f"{JAVA}/{f}", os.path.join(HERE, "layer", "java", f))
    t.patch(MANIFEST, [
        ("the family's permission and its siblings",
         '    android:installLocation="auto">\n',
         '    android:installLocation="auto">\n\n'
         '    <!-- euoffice: the family seam (eu-seam). Signature-level: only apps signed with the family key. -->\n'
         '    <permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="signature" />\n'
         '    <uses-permission android:name="com.eumeter.permission.FAMILY_SEAM" />\n'
         '    <queries>\n'
         + "".join(f'        <package android:name="{p}" />\n' for p in layer.FAMILY) +
         '    </queries>\n'),
        ("the app's languages (Settings › Apps › euoffice › Language)",
         '        android:theme="@style/LibreOfficeTheme">\n',
         '        android:theme="@style/LibreOfficeTheme"\n'
         '        android:localeConfig="@xml/eu_locales">\n'),
        ("the provider and the link activity",
         "\n    </application>",
         "\n        <!-- euoffice: the family's door (EuofficeFamilyProvider) and links (EuofficeLinkActivity) -->\n"
         "        <provider\n"
         "            android:name=\"com.eumeter.euoffice.EuofficeFamilyProvider\"\n"
         "            android:authorities=\"com.eumeter.euoffice.family\"\n"
         "            android:exported=\"true\"\n"
         "            android:permission=\"com.eumeter.permission.FAMILY_SEAM\" />\n"
         "        <activity\n"
         "            android:name=\"com.eumeter.euoffice.EuofficeLinkActivity\"\n"
         "            android:exported=\"true\"\n"
         "            android:theme=\"@android:style/Theme.Translucent.NoTitleBar\">\n"
         "            <intent-filter>\n"
         "                <action android:name=\"android.intent.action.VIEW\" />\n"
         "                <category android:name=\"android.intent.category.DEFAULT\" />\n"
         "                <data android:scheme=\"eu\" android:host=\"euoffice\" />\n"
         "            </intent-filter>\n"
         "        </activity>\n"
         "    </application>"),
    ])

    # 1b · the app's own language (Jim 2026-11-20: English, French, Japanese, German): with the
    #      languages listed, Android 13+ offers Settings › Apps › euoffice › Language, so the person
    #      can run euoffice in French on an English phone. The list is layer.LANGS, nothing else; the
    #      editor and the engine follow the app's language (LOActivity passes it on as &lang=).
    t.lay(f"{APP}/src/main/res/xml/eu_locales.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n'
          '<!-- euoffice: written by euoffice/android/apply.py from layer.LANGS; do not edit here -->\n'
          '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n'
          + "".join(f'    <locale android:name="{l}" />\n' for l in layer.LANGS) +
          '</locale-config>\n')

    # 2 · the native screens' accent (values from the branding folder, copied in by upstream's copyBrandFiles)
    t.patch(THEMES, [
        ("the family accent",
         '    <style name="LibreOfficeTheme" parent="LibreOfficeTheme.Base"/>\n',
         '    <!-- euoffice: the family amber (euoffice/branding/android/values*/eu_family.xml) -->\n'
         '    <style name="LibreOfficeTheme" parent="LibreOfficeTheme.Base">\n'
         '        <item name="colorAccent">@color/eu_accent</item>\n'
         '        <item name="colorControlActivated">@color/eu_accent</item>\n'
         '        <item name="android:colorBackground">@color/eu_background</item>\n'
         '    </style>\n'),
    ])
    # 3 · Microsoft formats first (Jim 2026-11-20: "all microsoft compatibility to start"):
    #     a new document is a .docx / .xlsx / .pptx (upstream ships those blank templates too)
    t.patch(f"{APP}/src/main/java/org/libreoffice/androidapp/ui/FileUtilities.java", [
        ("new documents: Word", 'DEFAULT_WRITER_EXTENSION = ".odt";', 'DEFAULT_WRITER_EXTENSION = ".docx"; // euoffice'),
        ("new documents: PowerPoint", 'DEFAULT_IMPRESS_EXTENSION = ".odp";', 'DEFAULT_IMPRESS_EXTENSION = ".pptx"; // euoffice'),
        ("new documents: Excel", 'DEFAULT_SPREADSHEET_EXTENSION = ".ods";', 'DEFAULT_SPREADSHEET_EXTENSION = ".xlsx"; // euoffice'),
    ])
    t.patch(f"{APP}/src/main/java/org/libreoffice/androidapp/ui/LibreOfficeUIActivity.java", [
        ("new documents: the extension added when the name has none",
         'extension = (requestCode == CREATE_DOCUMENT_REQUEST_CODE) ? "odt" : ((requestCode == CREATE_SPREADSHEET_REQUEST_CODE) ? "ods" : "odp");',
         'extension = (requestCode == CREATE_DOCUMENT_REQUEST_CODE) ? "docx" : ((requestCode == CREATE_SPREADSHEET_REQUEST_CODE) ? "xlsx" : "pptx"); // euoffice'),
    ])
    # 4 · the engine's files the APK carries: euoffice's two fonts (laid into the engine's font
    #     folder by build.sh) and the thesaurus files of the bundled dictionaries (de, en, fr …)
    t.patch("android/lib/build.gradle", [
        ("fonts: Gelasio (Georgia's widths) and Selawik (Segoe UI's)",
         '                "opens___.ttf"\n',
         '                "opens___.ttf",\n'
         '                "Gelasio-*.ttf", // euoffice: Georgia\'s widths\n'
         '                "selawk*.ttf"    // euoffice: Segoe UI\'s widths\n'),
        ("dictionaries: the thesaurus too",
         "                    details.file.name.endsWith('.xml'))\n",
         "                    details.file.name.endsWith('.xml') ||\n"
         "                    details.file.name.endsWith('.dat') || details.file.name.endsWith('.idx')) // euoffice: thesaurus\n"),
    ])
    print(f"euoffice Android layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "android")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_ANDROID_TREE", default)))
