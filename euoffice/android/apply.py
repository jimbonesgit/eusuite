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
  - the start screen's bar the family's way (docs/FAMILY_UI.md §5, §6): no
    hamburger and no side drawer (it held only Settings and About under an
    empty black header); the gear, last at the top right, holds them, its
    last item "Open settings" (the gear's picture is layer-only); the bar
    flat on the page's ground with a divider under it; the new-document
    labels rounded; Settings on the family ground, its section names in the
    text colour (the editor's own top bar is CSS: branding/branding.css)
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
import layer_undo  # noqa: E402
import layer_board  # noqa: E402
import layer_crop  # noqa: E402  (2026-12-16, a picture cut to a shape keeps its whole picture)

APP = "android/app"
MANIFEST = f"{APP}/src/main/AndroidManifest.xml"
THEMES = f"{APP}/src/main/res/values/themes.xml"
JAVA = f"{APP}/src/main/java/com/eumeter/euoffice"
LIB = "android/lib"
LOACTIVITY = f"{LIB}/src/main/java/org/libreoffice/androidlib/LOActivity.java"
LIB_JAVA = f"{LIB}/src/main/java/com/eumeter/euoffice"
LIB_RES = f"{LIB}/src/main/res"
# Material's Settings (Apache-2.0), the family's gear (docs/FAMILY_UI.md §4)
GEAR = ("M19.43,12.98c0.04,-0.32 0.07,-0.64 0.07,-0.98s-0.03,-0.66 -0.07,-0.98l2.11,-1.65c0.19,-0.15 0.24,-0.42 0.12,-0.64l-2,-3.46"
        "c-0.12,-0.22 -0.39,-0.3 -0.61,-0.22l-2.49,1c-0.52,-0.4 -1.08,-0.73 -1.69,-0.98l-0.38,-2.65C14.46,2.18 14.25,2 14,2h-4"
        "c-0.25,0 -0.46,0.18 -0.49,0.42l-0.38,2.65c-0.61,0.25 -1.17,0.59 -1.69,0.98l-2.49,-1c-0.23,-0.09 -0.49,0 -0.61,0.22l-2,3.46"
        "c-0.13,0.22 -0.07,0.49 0.12,0.64l2.11,1.65c-0.04,0.32 -0.07,0.65 -0.07,0.98s0.03,0.66 0.07,0.98l-2.11,1.65"
        "c-0.19,0.15 -0.24,0.42 -0.12,0.64l2,3.46c0.12,0.22 0.39,0.3 0.61,0.22l2.49,-1c0.52,0.4 1.08,0.73 1.69,0.98l0.38,2.65"
        "c0.03,0.24 0.24,0.42 0.49,0.42h4c0.25,0 0.46,-0.18 0.49,-0.42l0.38,-2.65c0.61,-0.25 1.17,-0.59 1.69,-0.98l2.49,1"
        "c0.23,0.09 0.49,0 0.61,-0.22l2,-3.46c0.12,-0.22 0.07,-0.49 -0.12,-0.64l-2.11,-1.65z"
        "M12,15.5c-1.93,0 -3.5,-1.57 -3.5,-3.5s1.57,-3.5 3.5,-3.5 3.5,1.57 3.5,3.5 -1.57,3.5 -3.5,3.5z")


# 5i · the pinch's frame (ZoomControl.ts; main() has the why)
PINCH = r"""	// euoffice: the page follows a pinch, and what was under the fingers stays under them.
	// base: the scale (pixels per twip) the pinch began at; at: the canvas point between the fingers.
	private euPinch: { base: number; at: number[] } | null = null;
	private euPinchWatched: boolean = false;

	private euPinchFrame(ratio: number): void {
		const layout = this.layout;
		if (!layout || !this.pinchAnchor || !this.pinchAnchorOnCanvas) return;
		if (layout.type === 'ViewLayoutMultiPage' || layout.type === 'ViewLayoutVector') return;
		if (!this.euPinch) {
			if (window.L.Browser.cypressTest || app.sectionContainer.getAnimatingSectionName()) return;
			// A pinch the system takes away (touchcancel) is told to nobody upstream: it is settled here, and
			// the next one, whose start is then not told either, begins from the zoom there is.
			if (!this.euPinchWatched) {
				this.euPinchWatched = true;
				document.getElementById('document-canvas')?.addEventListener('touchcancel', () => {
					this.euPinchEnd();
					this.pinchStartDistance = this.pinchTargetZoom = this.pinchAnchor = this.pinchAnchorOnCanvas = null;
				});
			}
			this.pinchStartZoom = app.map.getZoom();
			this.euPinch = { base: app.twipsToPixels, at: [this.pinchAnchorOnCanvas.pX, this.pinchAnchorOnCanvas.pY] };
			layout.beginZoom(this.pinchAnchor);
		}
		this.pinchTargetZoom = app.activeDocument.getScaleZoom(ratio, this.pinchStartZoom);
		layout.stepZoom(app.activeDocument.getZoomScale(app.map._limitZoom(this.pinchTargetZoom), this.pinchStartZoom));
		app.sectionContainer.requestReDraw();
	}

	// Ends the frame at the nearest level (a clear move never falls back to the level it began at). The layout
	// centres the point it is given: it is given the one that puts the pinched place back under the fingers.
	private euPinchEnd(): boolean {
		const pinch = this.euPinch;
		if (!pinch) return false;
		this.euPinch = null;
		const start = this.pinchStartZoom === null ? app.map.getZoom() : this.pinchStartZoom;
		const want = this.pinchTargetZoom === null ? start : this.pinchTargetZoom;
		let zoom = Math.round(want);
		if (zoom === start && Math.abs(want - start) >= 0.3) zoom = start + Math.sign(want - start);
		zoom = OverviewFade.handleZoomBeyondLimit(zoom) ? start : app.map._limitZoom(zoom);
		if (app.map._docLayer._docType === 'spreadsheet') OtherViewCellCursorSection.closePopups();
		const scale = pinch.base * app.activeDocument.getZoomScale(zoom, start);
		const area = app.sectionContainer.getDocumentAnchorSection();
		const anchor = this.pinchAnchor && area
			? new cool.SimplePoint(
				this.pinchAnchor.x + (area.myTopLeft[0] + area.size[0] / 2 - pinch.at[0]) / scale,
				this.pinchAnchor.y + (area.myTopLeft[1] + area.size[1] / 2 - pinch.at[1]) / scale)
			: this.layout.zoomAnchorPoint();
		this.layout.endZoom(zoom, anchor);
		return true;
	}

"""


def dictionaries(t):
    """The engine's dictionary folders for layer.LANGS: the code itself (pt-BR) or its language
    (en-US → en), where the engine has one (engine/dictionaries/Dictionary_<code>.mk)."""
    import subprocess
    out = []
    for lang in layer.LANGS:
        for code in (lang, lang.split("-")[0]):
            if subprocess.run(["git", "-C", t.src, "cat-file", "-e", f"HEAD:engine/dictionaries/Dictionary_{code}.mk"],
                              capture_output=True).returncode == 0:
                out.append(code)
                break
    return out


def main(src):
    t = layer.Tree(src)
    # the desktop's lists too (9 below), but for the files of the Qt window, which the phone has not
    for more in (layer.layer_mouse.EDITS, layer.layer_show.EDITS, layer_undo.EDITS, layer_board.EDITS, layer_crop.EDITS):
        for rel, edits in more.items():
            if not rel.startswith("qt/"):
                t.extra.setdefault(rel, []).extend(edits)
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
        # The editor keeps its document through two more changes (research §4.4: "documents reload
        # in viewing mode without saving changes on rotation, keyboard attach or backgrounding";
        # upstream #7306 "app exits when a Bluetooth keyboard connects"). Upstream already handles
        # the keyboard itself (onConfigurationChanged → updateHardwareKeyboardState), but a keyboard
        # with arrow keys also changes `navigation`, and resizing a split screen, folding or
        # unfolding, or a desktop window (DeX, Chromebook) changes `smallestScreenSize`: either one
        # was not listed, so Android rebuilt the editor and the document was opened again.
        ("the editor survives a keyboard with arrow keys and a resized or folded window",
         '            android:configChanges="orientation|screenSize|screenLayout|keyboard|keyboardHidden|uiMode"\n'
         '            android:launchMode="singleTask"\n',
         '            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboard|keyboardHidden|navigation|uiMode"\n'
         '            android:launchMode="singleTask"\n'),
        # OPEN WITH (2026-11-27, "docs had trouble opening"): many apps hand a document over as
        # application/octet-stream (chat apps, mail, some file managers) or with a macro-enabled
        # Office type; then euoffice was not among the apps offered at all. Upstream already matches
        # ODF files by their name for any type (its Chrome OS filter); Office's names join them, and
        # the macro-enabled types join the type list.
        ("open with: Office's macro-enabled types",
         '                <data android:mimeType="application/pdf" />\n',
         '                <data android:mimeType="application/pdf" />\n'
         '                <!-- euoffice: Office\'s macro-enabled documents and templates -->\n'
         + "".join(f'                <data android:mimeType="{m}" />\n' for m in (
             "application/vnd.ms-word.document.macroenabled.12",
             "application/vnd.ms-word.template.macroenabled.12",
             "application/vnd.ms-powerpoint.presentation.macroenabled.12",
             "application/vnd.ms-powerpoint.slideshow.macroenabled.12",
             "application/vnd.ms-excel.template.macroenabled.12"))),
        ("open with: Office documents by their name, whatever type the sending app gives",
         '                <data android:pathPattern=".*\\\\..*\\\\..*\\\\..*\\\\..*\\\\..*\\\\..*\\\\.odp" />\n',
         '                <data android:pathPattern=".*\\\\..*\\\\..*\\\\..*\\\\..*\\\\..*\\\\..*\\\\.odp" />\n'
         '                <!-- euoffice: Office\'s names too (a document sent as application/octet-stream) -->\n'
         + "".join('                <data android:pathPattern=".*' + "\\\\..*" * k + "\\\\." + e + '" />\n'
                   for e in ("docx", "doc", "xlsx", "xls", "pptx", "ppt", "rtf") for k in range(5))),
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
    # the app's line under the mark as it opens (scripts/family_splash.py; Jim, 2026-11-26)
    with open(os.path.join(HERE, "splash", "splash_branding.png"), "rb") as f:
        t.write_bytes(f"{APP}/src/main/res/drawable-xxhdpi/splash_branding.png", f.read())
    t.patch(THEMES, [
        ("the line under the mark as it opens",
         '    <style name="LibreOfficeTheme" parent="LibreOfficeTheme.Base"/>\n',
         '    <style name="LibreOfficeTheme" parent="LibreOfficeTheme.Base">\n        <item name="android:windowSplashScreenBrandingImage">@drawable/splash_branding</item>\n    </style> <!-- euoffice -->\n'),
        ("the family colours on the native screens",
         '    <style name="LibreOfficeTheme.Base" parent="Theme.AppCompat.DayNight.NoActionBar"/>\n',
         '    <!-- euoffice: the family colours (euoffice/branding/android/values*/eu_family.xml) -->\n'
         '    <style name="LibreOfficeTheme.Base" parent="Theme.AppCompat.DayNight.NoActionBar">\n'
         '        <item name="colorPrimary">@color/eu_surface</item>\n'
         '        <item name="colorAccent">@color/eu_accent</item>\n'
         '        <item name="colorControlActivated">@color/eu_accent</item>\n'
         '        <item name="android:colorBackground">@color/eu_background</item>\n'
         '        <item name="android:windowBackground">@color/eu_background</item>\n'
         '        <item name="preferenceTheme">@style/EuofficePreferences</item>\n'
         '        <!-- euoffice 2026-11-23: dialogs on the family\'s dialog ground, their bars and buttons amber\n'
         '             (the editor\'s dialogs are the platform\'s own, which read android:alertDialogTheme) -->\n'
         '        <item name="colorBackgroundFloating">@color/eu_dialog</item>\n'
         '        <item name="android:alertDialogTheme">@style/EuofficeDialog</item>\n'
         '    </style>\n'),
        ("the new-document labels on the family's surface, corners 8 dp (eu_label.xml, branding folder)",
         '        <item name="android:background">?android:attr/colorPrimary</item>\n',
         '        <item name="android:background">@drawable/eu_label</item> <!-- euoffice -->\n'),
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
        # 2b · THE START SCREEN'S BAR FLAT ON THE PAGE (Jim 2026-11-22, question 10a; docs/FAMILY_UI.md §5:
        #      "a plain row on the page's own background: no coloured band, no elevation", a divider under it).
        #      Here and not on the theme: colorPrimary also paints the new-document buttons, which keep it.
        ("start screen: the bar on the page's ground, no shadow",
         '        <com.google.android.material.appbar.AppBarLayout\n'
         '            android:layout_width="match_parent"\n'
         '            android:layout_height="wrap_content">\n',
         '        <com.google.android.material.appbar.AppBarLayout\n'
         '            android:layout_width="match_parent"\n'
         '            android:layout_height="wrap_content"\n'
         '            android:background="?android:attr/colorBackground"\n'
         '            app:elevation="0dp">\n'),
        ("start screen: the bar itself casts no shadow",
         '                android:elevation="3dp"\n'
         '                app:theme="@style/LibreOfficeTheme.Base"\n',
         '                android:elevation="0dp"\n'
         '                app:theme="@style/LibreOfficeTheme.Base"\n'),
        ("start screen: the divider under the bar (it leaves and returns with the bar)",
         '                app:layout_scrollFlags="enterAlways|scroll" />\n',
         '                app:layout_scrollFlags="enterAlways|scroll" />\n\n'
         '            <View\n'
         '                android:layout_width="match_parent"\n'
         '                android:layout_height="1dp"\n'
         '                android:background="@color/eu_outline_variant"\n'
         '                app:layout_scrollFlags="enterAlways|scroll" />\n'),
    ])
    # 3 · Microsoft formats first (Jim 2026-11-20: "all microsoft compatibility to start"):
    #     a new document is a .docx / .xlsx / .pptx (upstream ships those blank templates too)
    t.patch(f"{APP}/src/main/java/org/libreoffice/androidapp/ui/FileUtilities.java", [
        ("new documents: Word", 'DEFAULT_WRITER_EXTENSION = ".odt";', 'DEFAULT_WRITER_EXTENSION = ".docx"; // euoffice'),
        ("new documents: PowerPoint", 'DEFAULT_IMPRESS_EXTENSION = ".odp";', 'DEFAULT_IMPRESS_EXTENSION = ".pptx"; // euoffice'),
        ("new documents: Excel", 'DEFAULT_SPREADSHEET_EXTENSION = ".ods";', 'DEFAULT_SPREADSHEET_EXTENSION = ".xlsx"; // euoffice'),
    ])
    #     The blanks themselves are euoffice's (2026-11-23): Word's and Excel's page, and a plain deck
    #     whose new slides have a title and a large bulleted box (euoffice/templates/blank_office.py).
    #     They take the place of upstream's android/templates/untitled.* (what the APK carries).
    layer.lay_blank_office(t, {"docx": "android/templates/untitled.docx", "xlsx": "android/templates/untitled.xlsx",
                               "pptx": "android/templates/untitled.pptx",
                               # A4 blanks; the Letter twins for the places that use Letter (picked in 3c)
                               "docx-letter": "android/templates/untitled-letter.docx",
                               "xlsx-letter": "android/templates/untitled-letter.xlsx"})
    #     and Word / Excel / PowerPoint come first in the editor's Save as and Export as lists
    layer.lay_office_first(t)
    t.patch(f"{APP}/src/main/java/org/libreoffice/androidapp/ui/LibreOfficeUIActivity.java", [
        ("new documents: the extension added when the name has none",
         'extension = (requestCode == CREATE_DOCUMENT_REQUEST_CODE) ? "odt" : ((requestCode == CREATE_SPREADSHEET_REQUEST_CODE) ? "ods" : "odp");',
         'extension = (requestCode == CREATE_DOCUMENT_REQUEST_CODE) ? "docx" : ((requestCode == CREATE_SPREADSHEET_REQUEST_CODE) ? "xlsx" : "pptx"); // euoffice'),
        # 3c · the paper of a new document follows the phone's region (2026-11-23): US Letter in the
        #      countries the engine itself gives Letter (i18nutil PaperInfo::getDefaultPaperForLocale),
        #      else A4. Android has no LC_PAPER; the region of the phone's language decides.
        ("new documents: Letter paper where the region uses it",
         'templateFileStream = getAssets().open("templates/untitled." + extension);',
         'templateFileStream = getAssets().open("templates/untitled" // euoffice: Letter where the region uses it\n'
         '                            + (("docx".equals(extension) || "xlsx".equals(extension)) && java.util.Arrays.asList('
         '"US", "PR", "CA", "VE", "CL", "MX", "CO", "PH", "BZ", "CR", "GT", "NI", "PA", "SV")'
         '.contains(java.util.Locale.getDefault().getCountry()) ? "-letter." : ".") + extension);'),
        # 3d · dark by default (Jim 2026-11-23: "defaults for everything always is in the dark mode
        #      style"; light stays a choice): Settings › Theme starts on Dark instead of following the
        #      system; Light and System default stay in that list and are remembered.
        ("dark by default: the start screen and Settings",
         "int mode = prefs.getInt(NIGHT_MODE_KEY, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);",
         "int mode = prefs.getInt(NIGHT_MODE_KEY, AppCompatDelegate.MODE_NIGHT_YES); // euoffice: dark unless chosen"),
        # 3b · THE START SCREEN'S BAR, THE FAMILY'S WAY (Jim 2026-11-22: "hamburger menu … very at odds with
        #      our themology"; docs/FAMILY_UI.md §5–6). Upstream: a hamburger at the start opening a side drawer
        #      that holds two items (Settings, About) under an empty black header. The family: the title at the
        #      start, and the gear LAST at the top right, its menu ending in "Open settings". The drawer stays in
        #      upstream's layout and code, shut (nothing of theirs is removed): four small edits here, the gear's
        #      menu in view_menu.xml, its picture and its one new text layer-only.
        ("start screen: no hamburger, the drawer stays shut",
         "        drawerToggle.setDrawerIndicatorEnabled(true);\n",
         "        drawerToggle.setDrawerIndicatorEnabled(false); // euoffice: the gear holds Settings and About\n"
         "        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED); // euoffice\n"),
        ("start screen: no arrow in the hamburger's place",
         "            actionBar.setDisplayHomeAsUpEnabled(true);\n",
         "            actionBar.setDisplayHomeAsUpEnabled(false); // euoffice\n"),
        ("start screen: the gear's menu has its divider",
         "        inflater.inflate(R.menu.view_menu, menu);\n",
         "        inflater.inflate(R.menu.view_menu, menu);\n"
         "        androidx.core.view.MenuCompat.setGroupDividerEnabled(menu, true); // euoffice\n"),
        ("start screen: the gear's items do what the drawer's did",
         "        if (item.getItemId() == R.id.action_open_file) {\n",
         "        if (item.getItemId() == R.id.action_settings) { // euoffice: the gear's items (the drawer's, moved)\n"
         "            startActivity(new Intent(getApplicationContext(), SettingsActivity.class));\n"
         "            return true;\n"
         "        }\n"
         "        if (item.getItemId() == R.id.action_about) {\n"
         "            new AboutDialogFragment().show(getSupportFragmentManager(), \"AboutDialogFragment\");\n"
         "            return true;\n"
         "        }\n"
         "        if (item.getItemId() == R.id.action_open_file) {\n"),
        # 3f · opening from the start screen (2026-11-27, with LOActivity's 5f): a document picked where only
        #      reading is allowed (a read-only provider, some cloud folders) ended the app: the lasting grant was
        #      asked with writing too (SecurityException), and the editor was started granting a write access
        #      euoffice did not hold. Now each asks only what was given; the document opens view-only.
        ("opening: a picked document keeps only the access it was given",
         "                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);\n"
         "\n"
         "                open(uri);\n",
         "                try { // euoffice: only the access the picker gave (read-only places give no writing)\n"
         "                    getContentResolver().takePersistableUriPermission(uri, data.getFlags()\n"
         "                            & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));\n"
         "                } catch (SecurityException e) {\n"
         "                    Log.w(LOGTAG, \"no lasting access to \" + uri + \": \" + e.getMessage());\n"
         "                }\n"
         "\n"
         "                open(uri);\n"),
        ("opening: the editor granted writing only when euoffice holds it",
         "        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);\n",
         "        if (!\"content\".equals(uri.getScheme()) || checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)\n"
         "                == PackageManager.PERMISSION_GRANTED) // euoffice: never grant what euoffice does not hold\n"
         "            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);\n"),
    ])
    t.patch(f"{APP}/src/main/res/menu/view_menu.xml", [
        ("start screen: the gear, last at the top right",
         '        android:icon="@drawable/ic_folder_black_24dp"/>\n',
         '        android:icon="@drawable/ic_folder_black_24dp"/>\n\n'
         '    <!-- euoffice: the family\'s gear (docs/FAMILY_UI.md §6): text items, "Open settings" last under a divider -->\n'
         '    <item android:id="@+id/eu_gear"\n'
         '        android:title="@string/action_settings"\n'
         '        app:showAsAction="always"\n'
         '        android:icon="@drawable/eu_gear">\n'
         '        <menu>\n'
         '            <group android:id="@+id/eu_gear_about">\n'
         '                <item android:id="@+id/action_about" android:title="@string/action_about"/>\n'
         '            </group>\n'
         '            <group android:id="@+id/eu_gear_settings">\n'
         '                <item android:id="@+id/action_settings" android:title="@string/eu_open_settings"/>\n'
         '            </group>\n'
         '        </menu>\n'
         '    </item>\n'),
    ])
    # the gear's picture: Material's Settings, tinted as the bar's other icon is (upstream's own gear has no tint: black in the dark)
    t.lay(f"{APP}/src/main/res/drawable/eu_gear.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n'
          '<!-- euoffice: written by euoffice/android/apply.py; do not edit here -->\n'
          '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp"\n'
          '    android:viewportWidth="24" android:viewportHeight="24" android:tint="?android:attr/colorControlNormal">\n'
          '    <path android:fillColor="#FF000000" android:pathData="' + GEAR + '"/>\n'
          '</vector>\n')
    # 3e · Settings › Theme in the family's words and order (eu-look EuTheme: Dark · Light · As the
    #      phone; Dark the default, 3d). Upstream's list is already Dark, Light, then "System default";
    #      that last one takes the family's words (eu_theme_as_phone, en/fr/ja/de, lib-res).
    t.patch(f"{APP}/src/main/res/layout/theme_selection.xml", [
        ("theme: the family's 'As the phone'", 'android:text="@string/theme_system_default"', 'android:text="@string/eu_theme_as_phone"'),
    ])
    t.patch(f"{APP}/src/main/java/org/libreoffice/androidapp/SettingsActivity.java", [
        ("theme: the family's 'As the phone' (the setting's summary)",
         "themePreference.setSummary(R.string.theme_system_default);",
         "themePreference.setSummary(org.libreoffice.androidlib.R.string.eu_theme_as_phone); // euoffice"),
    ])
    # 4 · the engine's files the APK carries: euoffice's two fonts (laid into the engine's font
    #     folder by build.sh) and the thesaurus files of the bundled dictionaries (de, en, fr …)
    t.patch("android/lib/build.gradle", [
        ("fonts: Gelasio (Georgia's widths) and Selawik (Segoe UI's)",
         '                "opens___.ttf"\n',
         '                "opens___.ttf",\n'
         '                "Gelasio-*.ttf", // euoffice: Georgia\'s widths\n'
         '                "selawk*.ttf",   // euoffice: Segoe UI\'s widths\n'
         '                "texgyre*.otf",  // euoffice: Century Gothic, Palatino, Bookman, Schoolbook widths\n'
         '                "fc_local.conf"  // euoffice: the engine\'s font aliases (Aptos, Segoe UI, Georgia → their twins)\n'),
        ("dictionaries: the thesaurus too",
         "                    details.file.name.endsWith('.xml'))\n",
         "                    details.file.name.endsWith('.xml') ||\n"
         "                    details.file.name.endsWith('.dat') || details.file.name.endsWith('.idx')) // euoffice: thesaurus\n"),
        # The APK carried NO spelling dictionary at all (found 2026-11-23 in the APK built 2026-11-22;
        # upstream's #16306 "German dictionary not available"): the engine installs them under
        # share/dictionaries/dict-<lang> (its registry points there), upstream's list still copies
        # share/extensions/dict-<lang>, which no longer exists. The list is now layer.LANGS' own
        # dictionaries (spelling, hyphenation, thesaurus) where the engine has one (Japanese has none).
        ("dictionaries: where the engine puts them, for euoffice's languages",
         "        includes = ['extensions/dict-de/**', 'extensions/dict-en/**', 'extensions/dict-es/**', 'extensions/dict-fr/**', 'extensions/dict-pt-BR/**']\n",
         "        includes = [" + ", ".join(f"'dictionaries/dict-{d}/**'" for d in dictionaries(t)) + "] // euoffice: layer.LANGS\n"),
        ("new documents: the Letter twins in the APK",
         '            "${rootProject.getRootDir()}/templates/untitled.docx"\n',
         '            "${rootProject.getRootDir()}/templates/untitled.docx",\n'
         '            "${rootProject.getRootDir()}/templates/untitled-letter.docx", // euoffice: Letter paper\n'
         '            "${rootProject.getRootDir()}/templates/untitled-letter.xlsx"\n'),
    ])
    # 5 · the editor (android/lib's LOActivity): two small patches, their texts and helper layer-only.
    for f in ("EuofficeAuthorName.java", "EuofficeShare.java", "EuofficeOpen.java"):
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
        # 5d · dark by default (Jim 2026-11-23), here too: the editor is often opened straight from
        #      another app, before the start screen ever ran, so it sets the app's night mode itself
        #      (the native parts, status bar) and gives the page dark unless Light was chosen.
        ("dark by default: the editor opened from another app",
         "        super.onCreate(savedInstanceState);\n        this.savedInstanceState = savedInstanceState;\n",
         "        // euoffice: dark unless the person chose otherwise (Settings › Theme), even when opened from another app\n"
         "        AppCompatDelegate.setDefaultNightMode(getSharedPreferences(EXPLORER_PREFS_KEY, MODE_PRIVATE)\n"
         "                .getInt(NIGHT_MODE_KEY, AppCompatDelegate.MODE_NIGHT_YES));\n"
         "        super.onCreate(savedInstanceState);\n        this.savedInstanceState = savedInstanceState;\n"),
        ("dark by default: the page",
         "int mode = recentPrefs.getInt(NIGHT_MODE_KEY, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);",
         "int mode = recentPrefs.getInt(NIGHT_MODE_KEY, AppCompatDelegate.MODE_NIGHT_YES); // euoffice: dark unless chosen"),
        # 5e · share a PDF in one step (docs/EUOFFICE.md §6.4; research item 17): after Export as › PDF
        #      is written where the person chose, a bar says so with "Share" (the system's share
        #      sheet, the person's choice of app). Both of upstream's export paths.
        ("share the PDF: Export as (downloadas)",
         "                        outputStream.flush();\n                        _tempFile = tempFile;\n",
         "                        outputStream.flush();\n                        _tempFile = tempFile;\n"
         "                        if (requestCode == REQUEST_SAVEAS_PDF && !requestCopy) // euoffice: offer to share it\n"
         "                            com.eumeter.euoffice.EuofficeShare.offer(this, intent.getData(), \"application/pdf\");\n"),
        ("share the PDF: Export as PDF with its options (exportfile)",
         "                    outputStream.flush();\n"
         "                } catch (Exception e) {\n"
         "                    Toast.makeText(this, \"Something went wrong while exporting: \"",
         "                    outputStream.flush();\n"
         "                    if (srcFile.getName().toLowerCase(java.util.Locale.ROOT).endsWith(\".pdf\")) // euoffice: offer to share it\n"
         "                        com.eumeter.euoffice.EuofficeShare.offer(this, intent.getData(), \"application/pdf\");\n"
         "                } catch (Exception e) {\n"
         "                    Toast.makeText(this, \"Something went wrong while exporting: \""),
        # 5f · OPENING A DOCUMENT FROM ANOTHER APP (Jim 2026-11-27: "on mobile docs had trouble opening";
        #      EuofficeOpen.java has the whole why). Upstream copied every content:// document into its cache
        #      while the main thread waited (a large deck froze the screen, "not responding"), 1 KB at a time,
        #      crashed the app on a SecurityException (access ended), and never removed a copy (the phone
        #      filled, the next copy failed). The copy now runs before the editor starts, off the main thread,
        #      with its progress; copyFileToTemp takes its result.
        ("opening: the copy's result, kept for copyFileToTemp",
         "    private File mTempFile = null;\n",
         "    private File mTempFile = null;\n"
         "    private com.eumeter.euoffice.EuofficeOpen.Copy mEuCopy = null; // euoffice: the document's copy, made off the main thread\n"),
        ("opening: the document copied off the main thread, its progress shown",
         "    private void init() {\n",
         "    private void init() {\n"
         "        // euoffice: a document from another app (content://) is copied first, on a thread of its own\n"
         "        if (mEuCopy == null && com.eumeter.euoffice.EuofficeOpen.needsCopy(getIntent())) {\n"
         "            mEuCopy = com.eumeter.euoffice.EuofficeOpen.start(this, getIntent(), mProgressDialog, this::init);\n"
         "            return;\n"
         "        }\n"),
        ("opening: copyFileToTemp takes the copy already made",
         "    private boolean copyFileToTemp() {\n",
         "    private boolean copyFileToTemp() {\n"
         "        if (mEuCopy != null) { // euoffice: made in init(), off the main thread\n"
         "            mTempFile = mEuCopy.file;\n"
         "            if (mEuCopy.error != null)\n"
         "                Toast.makeText(this, mEuCopy.error, Toast.LENGTH_LONG).show();\n"
         "            return mTempFile != null;\n"
         "        }\n"),
        # every euoffice build has the same source commit, so an updated APK never unpacked its files again
        ("opening: the engine's files unpacked again after each update (check)",
         'sPrefs.getString(ASSETS_EXTRACTED_GIT_COMMIT, "").equals(BuildConfig.GIT_COMMIT)',
         'sPrefs.getString(ASSETS_EXTRACTED_GIT_COMMIT, "").equals(com.eumeter.euoffice.EuofficeOpen.assetsStamp(this, BuildConfig.GIT_COMMIT))'),
        ("opening: the engine's files unpacked again after each update (stamp)",
         "putString(ASSETS_EXTRACTED_GIT_COMMIT, BuildConfig.GIT_COMMIT)",
         "putString(ASSETS_EXTRACTED_GIT_COMMIT, com.eumeter.euoffice.EuofficeOpen.assetsStamp(LOActivity.this, BuildConfig.GIT_COMMIT))"),
        # Android 12 and older: a document handed over by another app is already our copy; refusing
        # the storage permission closed it anyway ("storage permission required")
        # 5g · THE EDITOR CLEAR OF THE SYSTEM'S BARS (Jim 2026-12-08, on the phone: "edit button hidden behind menu
        #      buttons at bottom", "can't even access any menu … a thick wall of text"). An app that targets
        #      Android 15 or newer is drawn under the status bar and the navigation buttons; upstream keeps the page
        #      out from under them (and above the keyboard) with a listener on the web view that turns the bars'
        #      sizes into margins. A listener only hears of the sizes when they are next handed out: upstream sets
        #      it inside onCreate, before the first hand-out. Here the editor's set-up comes later (5f: a document
        #      from another app is copied first; also upstream's own unpacking after an update), after that
        #      hand-out, so the listener never ran: the page's top bar (Back, comments, More) lay under the status
        #      bar and the Edit button and the bottom toolbar under the navigation buttons, until a keyboard or a
        #      rotation changed the sizes. One line asks for them again once the listener is there.
        ("the page kept clear of the status bar, the navigation buttons and the keyboard, whenever the editor is set up",
         "                    return WindowInsets.CONSUMED;\n"
         "                });\n",
         "                    return WindowInsets.CONSUMED;\n"
         "                });\n"
         "                mWebView.requestApplyInsets(); // euoffice: set up after the first hand-out (a copied document, an update)\n"),
        ("opening: no storage permission asked for a document another app handed over",
         "            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {\n"
         '                Log.i(TAG, "asking for read storage permission");\n',
         "            if (mTempFile == null // euoffice: a content:// document is our own copy\n"
         "                    && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {\n"
         '                Log.i(TAG, "asking for read storage permission");\n'),
    ])
    # Excel's Enter keys in a sheet (a hardware keyboard on a tablet or phone)
    layer.lay_excel_enter(t)
    # the slide panel: cut/copy/paste of slides, dragging many with smooth scrolling (docs/EUOFFICE.md §18)
    layer.lay_slide_panel(t)
    # Office's keys the editor decides: F12 Save As; Ctrl+Shift+N the Normal style in text documents
    layer.lay_office_keys(t)
    # the loading spinner in the family's accent (Jim 2026-11-23: "eu theme not collabora")
    layer.lay_eu_colours(t)
    # Jim's first real talk with the app (2026-11-24): layer_use.py
    layer.layer_use.lay(t)
    layer.layer_use.lay_engine(t)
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
        # 5h · COMMENTS WHILE ONLY LOOKING (Jim 2026-12-08: "can't see or interact with comments"). A phone opens
        #      every document view-first, and upstream means the comments button to stay in the bar then: it hides
        #      the editing buttons and shows that one again. But hiding is queued (the layouting task) and showing
        #      first asks "is it hidden?": not yet, so nothing is asked for, and then the queued hiding runs. The
        #      button was gone until Edit was tapped (seen in the phone page run headless: tests/phone). It is
        #      no longer hidden in the first place.
        ("phone: the comments button stays in the bar while only looking",
         "\t\t\ttoolbarButtons.forEach((id) => {\n"
         "\t\t\t\tthis.showItem(id, false);\n"
         "\t\t\t});\n"
         "\t\t\tthis.showItem('comment_wizard', true);\n",
         "\t\t\ttoolbarButtons.forEach((id) => {\n"
         "\t\t\t\tif (id !== 'comment_wizard') // euoffice: the queued hiding outlived upstream's showing below\n"
         "\t\t\t\t\tthis.showItem(id, false);\n"
         "\t\t\t});\n"
         "\t\t\tthis.showItem('comment_wizard', true);\n"),
    ])
    # 5i · A STEADY PINCH (Jim 2026-12-08: "zoom in out glitches"). Upstream (this release, its zoom being moved
    #      off the map): while two fingers move nothing is drawn; when they lift the zoom jumps to the next whole
    #      level in that direction, however small the move, and the place that was between the fingers is put in
    #      the middle of the screen. Here the page follows the fingers, drawn by the layout's own zoom frame (the
    #      one upstream's animated zoom from the menu draws: beginZoom / stepZoom / endZoom), the zoom settles on
    #      the nearest level, and what was under the fingers stays under them. One owner of the gesture: the
    #      editor's own (the web view's zoom stays off, upstream's viewport). The layouts that place the anchor
    #      themselves (multi-page, vector) keep upstream's way. tests/phone/pinch.mjs.
    t.patch("browser/src/canvas/sections/ZoomControl.ts", [
        ("pinch: the frame's methods",
         "\tpublic onMultiTouchStart(e: TouchEvent): void {\n",
         PINCH +
         "\tpublic onMultiTouchStart(e: TouchEvent): void {\n"
         "\t\tthis.euPinchEnd(); // euoffice: a pinch that was cut short\n"),
        ("pinch: the page follows the fingers",
         "\t\tthis.pinchTargetZoom = app.activeDocument.getScaleZoom(\n"
         "\t\t\tratio,\n"
         "\t\t\tthis.pinchStartZoom,\n"
         "\t\t);\n",
         "\t\tthis.pinchTargetZoom = app.activeDocument.getScaleZoom(\n"
         "\t\t\tratio,\n"
         "\t\t\tthis.pinchStartZoom,\n"
         "\t\t);\n"
         "\t\tthis.euPinchFrame(ratio); // euoffice\n"),
        ("pinch: it settles where the fingers left it",
         "\t\tif (this.pinchTargetZoom !== null && this.pinchAnchor) {\n"
         "\t\t\tconst delta = this.pinchTargetZoom - this.pinchStartZoom;\n",
         "\t\tif (this.euPinchEnd()) {\n"
         "\t\t\t// euoffice: settled by the frame\n"
         "\t\t} else if (this.pinchTargetZoom !== null && this.pinchAnchor) {\n"
         "\t\t\tconst delta = this.pinchTargetZoom - this.pinchStartZoom;\n"),
    ])
    # 6 · the preferred font first, else the closest (Jim 2026-11-21): the engine's fontconfig
    #     aliases (Aptos → Selawik …), carried into the APK by 4's fc_local.conf.
    layer.lay_font_aliases(t)
    # 7 · "Simple Markup" (Jim 2026-11-21, an engine change): the hidden view of tracked changes
    #     keeps its change bars in the margin, as Word's Simple Markup (docs/EUOFFICE.md §14.1).
    layer.lay_simple_markup(t)
    layer.lay_pptx_fidelity(t)
    # 8 · citations stay live for people with Zotero in Word (2026-12-15; docs/EUOFFICE.md §4.3).
    layer.lay_citation_fields(t)
    layer.lay_cross_pocheck(t)
    # 9 · the slides as on the desktop (Jim, twice on 2026-12-08): choosing, sizing and moving as PowerPoint does,
    #     the show and its animations, tables, undo back to the saved state, the area round the slide.
    layer.layer_mouse.lay(t)
    layer.layer_show.lay(t)
    layer_board.lay(t)
    layer_undo.lay(t)
    for rel in [r for r in t.extra if r not in t.patched]: t.patch(rel, [])
    print(f"euoffice Android layer laid ({t.changed} file(s) written).")


if __name__ == "__main__":
    if len(sys.argv) > 2: sys.exit(__doc__)
    default = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "euoffice-collabora", "android")
    main(os.path.abspath(sys.argv[1] if len(sys.argv) == 2 else os.environ.get("EUOFFICE_ANDROID_TREE", default)))
