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
  - the native screens' family colours: LibreOfficeTheme.Base (the start
    screen, its toolbar and buttons, Settings) takes the family amber, ground
    and surface; the ＋ button and the recent list readable in dark mode
    (the colour values live in the branding folder: eu_family.xml)
  - Microsoft formats first: a new document is .docx / .xlsx / .pptx
  - the APK carries euoffice's fonts (Gelasio, Selawik) and the thesaurus
    files of the dictionaries upstream already bundles
  - "Simple Markup" (layer.lay_simple_markup, the one engine C++ edit): the
    hidden view of tracked changes keeps its change bars, on screen
  - the editor (LOActivity): the author name asked once before the first
    document (else "Guest User"; helper EuofficeAuthorName.java and its texts
    are layer-only), and the convert offer for .txt/.csv/.xlsb makes a
    .docx/.xlsx instead of an .odt/.ods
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
LIB = "android/lib"
LOACTIVITY = f"{LIB}/src/main/java/org/libreoffice/androidlib/LOActivity.java"
LIB_JAVA = f"{LIB}/src/main/java/com/eumeter/euoffice"
LIB_RES = f"{LIB}/src/main/res"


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

    # 2 · the native screens' family colours (values from the branding folder, copied in by upstream's
    #     copyBrandFiles: eu_family.xml, light and night). The start screen, its toolbar and Settings
    #     are themed with LibreOfficeTheme.Base (the layouts and SettingsActivity name it), not the
    #     app's LibreOfficeTheme, so the family colours go on Base and the app theme inherits them.
    #     colorPrimary paints the toolbar (AppBarLayout), the new-document buttons and their labels:
    #     upstream's white/grey there had no dark values. Upstream's colour names cannot be redefined
    #     from the branding folder (it is copied into the same res set: a duplicate), hence these lines.
    t.patch(THEMES, [
        ("the family colours on the native screens",
         '    <style name="LibreOfficeTheme.Base" parent="Theme.AppCompat.DayNight.NoActionBar"/>\n',
         '    <!-- euoffice: the family colours (euoffice/branding/android/values*/eu_family.xml) -->\n'
         '    <style name="LibreOfficeTheme.Base" parent="Theme.AppCompat.DayNight.NoActionBar">\n'
         '        <item name="colorPrimary">@color/eu_surface</item>\n'
         '        <item name="colorAccent">@color/eu_accent</item>\n'
         '        <item name="colorControlActivated">@color/eu_accent</item>\n'
         '        <item name="android:colorBackground">@color/eu_background</item>\n'
         '    </style>\n'),
        ("recent documents' names readable in dark mode (were always black)",
         '        <item name="android:textColor">@android:color/black</item>\n',
         '        <item name="android:textColor">?android:attr/textColorPrimary</item> <!-- euoffice -->\n'),
        ("the About/licence page's toolbar",
         '        <item name="colorPrimary">@color/toolbar_background</item>\n',
         '        <item name="colorPrimary">@color/eu_surface</item> <!-- euoffice -->\n'),
    ])
    t.patch(f"{APP}/src/main/res/layout/activity_document_browser.xml", [
        ("the ＋ button in the family's surface, its sign readable in dark mode",
         '                app:backgroundTint="@color/background_normal"\n',
         '                app:backgroundTint="@color/eu_surface"\n'
         '                app:tint="@color/eu_on_surface"\n'),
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
         '                "selawk*.ttf",   // euoffice: Segoe UI\'s widths\n'
         '                "fc_local.conf"  // euoffice: the engine\'s font aliases (Aptos, Segoe UI, Georgia → their twins)\n'),
        ("dictionaries: the thesaurus too",
         "                    details.file.name.endsWith('.xml'))\n",
         "                    details.file.name.endsWith('.xml') ||\n"
         "                    details.file.name.endsWith('.dat') || details.file.name.endsWith('.idx')) // euoffice: thesaurus\n"),
    ])
    # 5 · the editor (android/lib's LOActivity): two small patches, their texts and helper layer-only.
    for f in ("EuofficeAuthorName.java",):
        t.overlay(f"{LIB_JAVA}/{f}", os.path.join(HERE, "layer", "lib-java", f))
    for d in ("values", "values-fr", "values-ja", "values-de"):
        t.overlay(f"{LIB_RES}/{d}/eu_strings.xml", os.path.join(HERE, "layer", "lib-res", d, "eu_strings.xml"))
    t.patch(LOACTIVITY, [
        # 5a · the author name (docs/EUOFFICE.md §6.2): upstream signs comments and tracked changes
        #      "Guest User" until Settings › User Name is set. Asked once, before the first document
        #      (the engine takes the name once per process, at its first load): EuofficeAuthorName.
        ("the author name, asked once",
         "    private void loadDocument() {\n",
         "    private void loadDocument() {\n"
         "        // euoffice: the person's name for comments and tracked changes, asked once (else \"Guest User\")\n"
         "        if (com.eumeter.euoffice.EuofficeAuthorName.askOnce(this, sPrefs, USER_NAME_KEY, this::loadDocument)) return;\n"),
        # 5b · Microsoft formats first: editing a .txt / .csv (or a read-only .xlsb) offers a copy as
        #      .docx / .xlsx instead of .odt / .ods, the button naming that format (eu_use_format).
        ("convert offer: text becomes Word", 'extTemp = "odt";', 'extTemp = "docx"; // euoffice'),
        ("convert offer: csv and xlsb become Excel", 'extTemp = "ods";', 'extTemp = "xlsx"; // euoffice', 2),
        ("convert offer: text saved as Word", "requestCode = REQUEST_SAVEAS_ODT;", "requestCode = REQUEST_SAVEAS_DOCX; // euoffice"),
        ("convert offer: csv and xlsb saved as Excel", "requestCode = REQUEST_SAVEAS_ODS;", "requestCode = REQUEST_SAVEAS_XLSX; // euoffice", 2),
        ("convert offer: the button names the format (read-only xlsb)",
         "canBeExported ? getString(R.string.edit_copy) : getString(R.string.use_odf)",
         "canBeExported ? getString(R.string.edit_copy) : getString(R.string.eu_use_format, \"XLSX\")"),
        ("convert offer: the button names the format (txt, csv)",
         "getString(R.string.convert_odf_message), getString(R.string.use_odf),",
         "getString(R.string.convert_odf_message), getString(R.string.eu_use_format, ext.toUpperCase(java.util.Locale.ROOT)),"),
    ])
    # 5c · track changes like Word (Jim 2026-11-21): recording stays on while the markup is shown
    #      or hidden, and hidden ("No Markup") is editable — the engine's own Hide Changes mode. On
    #      a tablet and the desktop it is the Review tab's "View Changes" (Inline / Side by Side /
    #      Hidden). A phone's top bar has no Review tab, so the show/hide toggle joins it, for text
    #      documents, while editing (upstream's own command and icon; the hamburger's Track Changes
    #      menu keeps Record and Show too).
    t.patch("browser/src/control/Control.MobileTopBar.ts", [
        ("phone: the show/hide-changes toggle in the top bar (text documents)",
         "\t\t\t\t{type: 'customtoolitem',  id: 'comment_wizard', command: 'comment_wizard', w2icon: 'viewcomments'},\n"
         "\t\t\t\t{type: 'menubutton', id: 'userlist:UsersListMenu', visible: false},\n"
         "\t\t\t];\n"
         "\t\t} else if (this.docType == 'spreadsheet') {\n",
         "\t\t\t\t{type: 'customtoolitem',  id: 'comment_wizard', command: 'comment_wizard', w2icon: 'viewcomments'},\n"
         "\t\t\t\t{type: 'toolitem', id: 'showtrackedchanges', text: _UNO('.uno:ShowTrackedChanges', 'text'), command: '.uno:ShowTrackedChanges'}, // euoffice\n"
         "\t\t\t\t{type: 'menubutton', id: 'userlist:UsersListMenu', visible: false},\n"
         "\t\t\t];\n"
         "\t\t} else if (this.docType == 'spreadsheet') {\n"),
        ("phone: the toggle shows while editing, as undo and redo do",
         "const toolbarButtons: string[] = ['undo', 'redo', 'mobile_wizard', 'insertion_mobile_wizard', 'comment_wizard'];",
         "const toolbarButtons: string[] = ['undo', 'redo', 'mobile_wizard', 'insertion_mobile_wizard', 'comment_wizard'].concat(this.docType == 'text' ? ['showtrackedchanges'] : []); // euoffice"),
    ])
    # 6 · the preferred font first, else the closest (Jim 2026-11-21): the engine's fontconfig
    #     aliases (Aptos → Selawik …), carried into the APK by 4's fc_local.conf.
    layer.lay_font_aliases(t)
    # 7 · "Simple Markup" (Jim 2026-11-21, an engine change): the hidden view of tracked changes
    #     keeps its change bars in the margin, as Word's Simple Markup (docs/EUOFFICE.md §14.1).
    layer.lay_simple_markup(t)
    layer.lay_cross_pocheck(t)
    print(f"euoffice Android layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "android")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_ANDROID_TREE", default)))
