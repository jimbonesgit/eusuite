#!/usr/bin/env python3
"""Lays eukeyboard's layer over HeliBoard's source.

    python3 apply.py [<HeliBoard source tree>]     (default: ../../../eukeyboard-heliboard)

eukeyboard is HeliBoard (github.com/HeliBorg/HeliBoard, GPL-3.0) with a thin layer of ours (Jim, 2026-12-21:
"go ahead with all recs"; docs/EUKEYBOARD.md). This script IS that layer: it first returns the HeliBoard tree to
exactly the pinned upstream commit, then makes each change below and lays the files of android/layer/. Moving to a
new HeliBoard release is therefore: change the pin, run this again, mend whatever edit says HeliBoard moved, build.

Every edit names the exact text it expects and fails loudly if that text is missing or ambiguous, so a release that
moved something stops the build here with the name of the edit to look at.

What the layer is (eukeyboard/CLAUDE.md has the rules):
  - its own app id (com.eumeter.eukeyboard) and the name "eukeyboard"; HeliBoard is credited in About
  - NO INTERNET, checked here and again on the built APK; the Contacts permission taken out with its setting
  - no closed library, ever: HeliBoard's door for a person-supplied (Google) glide library is shut in every build
  - swipe typing by the open engine (OpenSwipe, MIT, with LeanBitLab's changes), compiled into the app's own
    native build as libeuswipe.so; its model laid as an asset when eukeyboard/fetch.sh --model has fetched it
  - the family's look: one more colour scheme, "eumeter", the default by day and by night; HeliBoard's stay
  - the person's words as plain files (layer/.../words), Keep in one press, Forget, the page "Your words"
  - no dictionary file taken from another app: dictionaries are added from inside the settings only
  - Japanese by Mozc (layer/.../japanese; docs/EUKEYBOARD.md §10): two keyboards (romaji on the letters, the 12
    keys with flicks), Mozc's library and dictionary laid from ../eukeyboard-mozc-out when mozc-build.sh made them
    from the pinned commit, their licences beside them; without them the app is built without Japanese conversion
"""
import hashlib, html, io, os, re, shutil, subprocess, sys, tarfile

# THE PINS. HeliBoard 4.2 (the newest release marked Latest when eukeyboard started, 2026-12-21; 4.3 was in beta).
PIN_TAG = "v4.2"
PIN = "0c60dffb03a4e2e7a37cb82210f5299f93c03979"
# The swipe engine: LeanBitLab/LeanType-Swipe-Plugin (MIT), whose plugin/app/src/main/cpp/engine is OpenSwipe's
# engine (github.com/itsdestin/openswipe at e70d642a, MIT, (c) 2026 Destin Moss) with LeanBitLab's changes.
SWIPE_PIN = "5d77eb7bc7708306ca0a28dfb366b7fc6c0c448d"
SWIPE_ENGINE = "plugin/app/src/main/cpp/engine"
# The engine's model (huggingface.co/youcoded/swipe-typing, MIT, trained on FUTO's MIT swipe data): laid only when
# fetch.sh --model put it beside the repo and it is this very file.
MODEL_SHA256 = "941272a7017229a73e07d1c0bd766757e739174db3a42fb622c26256b8c46110"
# The names emoji are searched by, English and French: HeliBoard's own emoji dictionaries, from its dictionaries
# source (codeberg.org/Helium314/aosp-dictionaries, emoji_cldr_signal_dictionaries; Unicode License V3 for CLDR's
# names and AGPL-3.0 for Signal's), fetched once by fetch.sh --emoji (Jim, 2026-12-24). Laid only when both files
# are beside the repo and are these very files, with their notice (android/emoji/LICENSE-emoji-names.txt).
# The French dictionary with next-word data: HeliBoard's "main_fr__experimental.dict" from the same source (folder
# dictionaries; 2023-09-09, 670,922 words, source lists under CC BY 4.0), fetched once by fetch.sh --french (Jim,
# 2026-12-25: "yes download the french dictionary"). Laid in place of HeliBoard's main_fr.dict (2014, no next-word
# data) only when the file beside the repo is this very file, with its notice (android/french/).
FRENCH_SHA256 = "17965a492f20ab1ba06f95704f9754a1f82e54be6581c50bb1d11b37e12a85a0"   # 5,011,226 bytes
EMOJI_SHA256 = {
    "emoji_en.dict": "4102dd0cbed74fd1f81f69ce99ec07e6c474f257501f8273338cfb2725fd85c4",   # 281,398 bytes
    "emoji_fr.dict": "5a815de12d1751968b52e9f6f102944ecd171da6bc2974db40479a2cb3c6bece",   # 332,844 bytes
}
# Mozc (github.com/google/mozc, BSD-3-Clause), the Japanese converter: built beside the repo by mozc-build.sh from
# this commit (2026-12-21), never in the HeliBoard tree.
MOZC_PIN = "09af99ec7bc6626a9b48a04a10cdf97f35b5ac1e"
# The processors Mozc's library is laid for. A release carries the two kinds phones have; every other build carries
# the emulator's two as well, so that Japanese can be tried there (Jim, 2026-12-22: "all recommendations good").
MOZC_KINDS_RELEASE = ("arm64-v8a", "armeabi-v7a")
MOZC_KINDS_ALL = MOZC_KINDS_RELEASE + ("x86", "x86_64")
MOZC_LICENCES = ("LICENSE-mozc.txt", "LICENSE-mozc-dictionary.txt", "mozc-credits.html")

APP_ID = "com.eumeter.eukeyboard"
NAME = "eukeyboard"
MARK = "mark-Q1.xml"     # eukeyboard/art: Q1, chosen by Jim (2026-12-22) from docs/marks/eukeyboard-candidates.png

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "..", ".."))
beside = os.path.abspath(os.path.join(repo, ".."))
layer = os.path.join(here, "layer")
PALETTE = os.path.join(repo, "eu-look", "kotlin", "com", "eumeter", "look", "EuPalette.kt")
COMMON = os.path.join(repo, "eu-common", "src", "main", "kotlin", "com", "eumeter", "common")
# plain Kotlin of the family's, compiled into the app as source (never a copy kept in the layer)
COMMON_FILES = ("SafeFile.kt", "CarryJournal.kt")


def stop(msg):
    sys.exit(f"eukeyboard layer: {msg}")


def git(src, *args, capture=False, binary=False):
    r = subprocess.run(["git", "-C", src, *args], check=True, text=not binary, capture_output=capture or binary)
    return r.stdout if binary else (r.stdout.strip() if capture else None)


def reset(src):
    """Back to what HeliBoard shipped at the pin: tracked files restored, files we added removed. Ignored files
    (build output, Gradle's caches) are left, so a rebuild stays incremental."""
    try:
        git(src, "cat-file", "-e", PIN + "^{commit}")
    except subprocess.CalledProcessError:
        stop(f"the pinned commit {PIN} ({PIN_TAG}) is not in {src}. Run eukeyboard/fetch.sh.")
    git(src, "checkout", "-q", "--force", "--detach", PIN)
    git(src, "clean", "-fdq")
    if git(src, "status", "--porcelain", capture=True):
        stop("the HeliBoard tree is not clean after the reset.")


def palette():
    """The family's tones, from the one place they are written (eu-look EuPalette.kt)."""
    text = open(PALETTE, encoding="utf-8").read()
    tones = {m.group(1): m.group(2).upper() for m in re.finditer(r"val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)", text)}
    if len(tones) < 10: stop(f"could not read the family palette from {PALETTE}.")
    return tones


def plain_text(page):
    """A page of licences (Mozc's credits) as plain text, for the app's own page: the texts kept, the tags gone."""
    page = re.sub(r"(?is)<(script|style|head)\b.*?</\1>", "", page)
    page = re.sub(r"(?i)<br\s*/?>|</(p|div|h\d|li|tr|pre|title|span)>", "\n", page)
    lines = [l.rstrip() for l in html.unescape(re.sub(r"<[^>]+>", "", page)).splitlines()]
    out = []
    for l in lines:
        if l.strip() or (out and out[-1]): out.append(l if l.strip() else "")
    return "\n".join(out).strip() + "\n"


def main(src, swipe, model_dir, mozc_out, release):
    src = os.path.abspath(src)
    if not os.path.isfile(os.path.join(src, "app", "build.gradle.kts")) or not os.path.isdir(os.path.join(src, ".git")):
        stop(f"not a HeliBoard source tree: {src} (run eukeyboard/fetch.sh)")
    if not os.path.isdir(os.path.join(swipe, ".git")):
        stop(f"no swipe engine source at {swipe} (run eukeyboard/fetch.sh)")
    reset(src)
    print(f"eukeyboard layer over HeliBoard {PIN_TAG} ({PIN[:10]}) at {src}")
    tones = palette()

    def read(rel): return open(os.path.join(src, rel), encoding="utf-8").read()

    def write(rel, text):
        path = os.path.join(src, rel); os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "w", encoding="utf-8").write(text)

    def edit(rel, name, old, new, count=1):
        """Replace `old`, which must occur exactly `count` times in `rel`."""
        text = read(rel); n = text.count(old)
        if n != count: stop(f"edit '{name}' expected its text {count}× in {rel}, found {n}. HeliBoard changed here.")
        write(rel, text.replace(old, new))
        print("  ·", name)

    def must(rel, name, text, present=True):
        if (text in read(rel)) != present:
            stop(f"check '{name}': {rel} {'lacks' if present else 'holds'} {text!r}. HeliBoard changed here.")

    # ── the licences this stands on ──
    if "GNU GENERAL PUBLIC LICENSE" not in read("LICENSE")[:200] or "Version 3" not in read("LICENSE")[:200]:
        stop("HeliBoard's LICENSE is no longer the GPL version 3. Read it, and record the change in docs/EUKEYBOARD.md.")
    try:
        git(swipe, "cat-file", "-e", SWIPE_PIN + "^{commit}")
    except subprocess.CalledProcessError:
        stop(f"the swipe engine's pinned commit {SWIPE_PIN} is not in {swipe}. Run eukeyboard/fetch.sh.")
    if not git(swipe, "show", f"{SWIPE_PIN}:LICENSE", capture=True).startswith("MIT License"):
        stop("the swipe engine's LICENSE is no longer MIT. Read it, and record the change in docs/EUKEYBOARD.md.")

    G = "app/build.gradle.kts"
    M = "app/src/main/AndroidManifest.xml"
    J = "app/src/main/java/helium314/keyboard/"
    R = "app/src/main/res/"

    # ── identity: its own app, beside a real HeliBoard ──
    edit(G, "app id", 'applicationId = "helium314.keyboard"', f'applicationId = "{APP_ID}"')
    # one id in every build type: a debug build is the same app, as the family's debug builds are
    edit(G, "no .debug id", '            applicationIdSuffix = ".debug"\n', "", count=2)
    edit(G, "the APK's name", 'output.outputFileName = "HeliBoard_${defaultConfig.versionName}-${variant.buildType}.apk"',
         'output.outputFileName = "eukeyboard-${variant.buildType}.apk"')
    edit(G, "version says what it is built on", 'versionName = "4.2"', 'versionName = "4.2-eu"')
    # the family's one rising number (gradle/eu-version.properties; docs/EUINSTALLER.md, "One number"), whatever
    # number HeliBoard has there today; their version name is kept
    vp = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "gradle", "eu-version.properties")
    vm = re.search(r"^code=(\d+)$", open(vp, encoding="utf-8").read(), re.M)
    if not vm: stop(f"no code= line in {vp}")
    text = read(G); found = re.findall(r"^\s*versionCode = \d+$", text, re.M)
    if len(found) != 1: stop(f"edit 'the family's version number' expected one versionCode line in {G}, found {len(found)}. HeliBoard changed here.")
    write(G, re.sub(r"^(\s*versionCode = )\d+$", lambda m: m.group(1) + vm.group(1), text, flags=re.M))
    print(f"  · the family's version number ({vm.group(1)})")
    # HeliBoard names an NDK; the one on this machine is used when that one is not installed (EUKEYBOARD_NDK names another)
    ndk_root = os.path.join(os.environ.get("ANDROID_HOME", os.path.expanduser("~/Android/Sdk")), "ndk")
    want = "28.0.13004108"; must(G, "the NDK HeliBoard names", f'ndkVersion = "{want}"')
    have = sorted(os.listdir(ndk_root), key=lambda v: [int(x) if x.isdigit() else 0 for x in v.split(".")]) if os.path.isdir(ndk_root) else []
    ndk = os.environ.get("EUKEYBOARD_NDK") or (want if want in have else (have[-1] if have else want))
    if ndk != want:
        edit(G, f"NDK {ndk} (HeliBoard names {want}, not installed here)", f'ndkVersion = "{want}"', f'ndkVersion = "{ndk}"')

    edit(R + "values/donottranslate.xml", "name", '<string name="english_ime_name" translatable="false">HeliBoard</string>',
         f'<string name="english_ime_name" translatable="false">{NAME}</string>')
    edit(R + "values/donottranslate.xml", "About says what it is built on",
         '<string name="app_slogan" translatable="false">100% FOSS keyboard, based on AOSP.</string>',
         '<string name="app_slogan" translatable="false">The keyboard of the eu family. Built on HeliBoard (GPL-3.0), itself built on the open keyboard of Android. No internet.</string>')
    for kind in ("debug", "debugNoMinify"):
        write(f"app/src/{kind}/res/values/strings.xml", '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n</resources>\n')
    print("  · no \"HeliBoard debug\" names")
    # every text the app shows under its own name, in every language; the texts of HeliBoard's gesture-data project
    # (never shown here: they need the closed library) speak truly of HeliBoard and keep it
    renamed = 0
    res = os.path.join(src, "app", "src", "main", "res")
    for d in sorted(os.listdir(res)):
        f = os.path.join(res, d, "strings.xml")
        if not d.startswith("values") or not os.path.isfile(f): continue
        text = open(f, encoding="utf-8").read()

        def one(m):
            nonlocal renamed
            if m.group(1).startswith("gesture_data") or "HeliBoard" not in m.group(0): return m.group(0)
            renamed += 1
            return m.group(0).replace("HeliBoard", NAME)
        new = re.sub(r'<string name="([^"]+)"[^>]*>.*?</string>', one, text, flags=re.S)
        if new != text: open(f, "w", encoding="utf-8").write(new)
    if renamed < 10: stop(f"only {renamed} texts named HeliBoard. HeliBoard changed here.")
    print(f"  · {renamed} texts say {NAME}")
    for f, key in (("clip_provider.xml", "clipboard_provider_authority"), ("gesture_data.xml", "gesture_data_provider_authority")):
        for kind in ("main", "debug", "debugNoMinify"):
            rel = f"app/src/{kind}/res/values/{f}"
            text = read(rel); new, n = re.subn(r'(<string name="%s"[^>]*>)helium314\.keyboard(\.debug)?\.' % key, r"\g<1>%s." % APP_ID, text)
            if n != 1: stop(f"provider name {key} in {rel}. HeliBoard changed here.")
            write(rel, new)
    print("  · its own provider names")

    # ── no internet, no contacts (Jim, 2026-12-21, decision 5: names come by Keep, not from the address book) ──
    must(M, "no INTERNET upstream", "android.permission.INTERNET", present=False)
    edit(M, "no Contacts permission", '    <uses-permission android:name="android.permission.READ_CONTACTS" />\n', "")
    edit(J + "settings/screens/TextCorrectionScreen.kt", "no contacts setting",
         "        Settings.PREF_USE_CONTACTS,\n        Settings.PREF_USE_APPS,\n", "        Settings.PREF_USE_APPS,\n")
    edit(J + "settings/SettingsActivity.kt", "no contacts setting for the spell checker",
         "                                settingsContainer[Settings.PREF_USE_CONTACTS]!!.Preference()\n", "")

    # ── no file handed in by another app (Jim, 2026-12-22, on docs/EUKEYBOARD.md §12 question 4: take it away) ──
    # HeliBoard lets any app "open" a .dict file with the keyboard's settings, which copy it into the cache before
    # asking. A keyboard does not need that door: dictionaries are still added from inside the settings
    # (Languages & Layouts, Dictionaries), through the system's own file chooser. The screen stays for the
    # keyboard's own use (the settings key, the spell checker's settings), closed to every other app.
    edit(M, "no app can hand the keyboard a dictionary file",
         '            android:windowSoftInputMode="adjustResize"\n            android:exported="true">\n'
         '            <!-- intent filter for opening .dict files -->\n'
         '            <intent-filter>\n'
         '                <action android:name="android.intent.action.VIEW" />\n'
         '                <category android:name="android.intent.category.DEFAULT" />\n'
         '                <category android:name="android.intent.category.BROWSABLE" />\n'
         '                <data android:mimeType="application/octet-stream" android:scheme="content" android:host="*" android:pathPattern=".*\\\\.dict" />\n'
         '            </intent-filter>\n'
         '        </activity>\n',
         '            android:windowSoftInputMode="adjustResize"\n            android:exported="false">\n'
         '        </activity>\n')
    must(M, "no screen takes a file to view", "android.intent.action.VIEW", present=False)
    # the launcher's screen can still be started by name with a file attached: that file is never read
    edit(J + "settings/SettingsActivity.kt", "a file attached to the settings' start is never read",
         "        if (intent?.action == Intent.ACTION_VIEW) {\n            intent?.data?.let {\n"
         "                cachedDictionaryFile.delete()\n"
         "                FileUtils.copyContentUriToNewFile(it, this, cachedDictionaryFile)\n"
         "                dictUriFlow.value = it\n            }\n            intent = null\n        }\n",
         "        if (intent?.action == Intent.ACTION_VIEW) intent = null // eukeyboard: nothing another app hands in is read\n")
    # and the page of tips no longer says it can be done, in any language. The tips are one long text of items that
    # each begin with an arrow; the item is the same one, by its place, wherever the translation has every item, and
    # is found by a word of its own in the few translations that are shorter or longer.
    ODD = {"values-es-rUS": "abriéndolos", "values-gl": "abríndoos", "values-is": "skráavafra", "values-bn": "ফাইল এক্সপ্লোরারে", "values-eu": None}

    def tips(d):
        f = os.path.join(src, R, d, "strings.xml")
        if not os.path.isfile(f): return None
        text = open(f, encoding="utf-8").read()
        m = re.search(r'(<string name="hidden_features_message"[^>]*>)(.*?)(</string>)', text, re.S)
        if not m: return None
        at = [x.start() for x in re.finditer("[►◄]", m.group(2))] + [len(m.group(2))]
        return f, text, m, at
    f, text, m, at = tips("values")
    place = [k for k in range(len(at) - 1) if "You can add dictionaries by opening them in a file explorer" in m.group(2)[at[k]:at[k + 1]]]
    if len(place) != 1: stop("edit 'the tips do not offer the closed door': the English tip is not there once. HeliBoard changed here.")
    cut = 0
    for d in sorted(os.listdir(os.path.join(src, R))):
        got = tips(d) if d.startswith("values") else None
        if not got: continue
        f, text, m, a2 = got
        body = m.group(2)
        if d in ODD:
            if ODD[d] is None:
                # Basque: one paragraph without arrows; the tip is two sentences between two breaks
                s = re.findall(r"Hiztegiak gehi ditzakezu fitxategi-esploratzaile batean irekita:.*?funtzionatzea\. &lt;br&gt; &lt;br&gt; ", body)
                if len(s) != 1: stop(f"edit 'the tips do not offer the closed door': {d} no longer has its tip once. HeliBoard changed here.")
                open(f, "w", encoding="utf-8").write(text[:m.start(2)] + body.replace(s[0], "") + text[m.end(2):])
                cut += 1; continue
            k = [k for k in range(len(a2) - 1) if ODD[d] in body[a2[k]:a2[k + 1]]]
            if len(k) != 1: stop(f"edit 'the tips do not offer the closed door': {d} no longer has its tip once. HeliBoard changed here.")
            k = k[0]
        elif len(a2) == len(at): k = place[0]
        else: stop(f"edit 'the tips do not offer the closed door': {d} has {len(a2) - 1} tips, English {len(at) - 1}: name its tip in ODD. HeliBoard changed here.")
        open(f, "w", encoding="utf-8").write(text[:m.start(2)] + body[:a2[k]] + body[a2[k + 1]:] + text[m.end(2):])
        cut += 1
    print(f"  · the tips do not offer the closed door ({cut} languages)")

    # ── no closed library, in any build (docs/EUKEYBOARD.md §3.2) ──
    U = J + "latin/utils/JniUtils.java"
    edit(U, "no person-supplied library",
         'if (!BuildConfig.BUILD_TYPE.equals("nouserlib") && userSuppliedLibrary != null) {',
         'if (false) { // eukeyboard: no library from outside the APK is ever loaded')
    edit(U, "no Google library from the system",
         "        if (!sHaveGestureLib) {\n            // try loading google library, will fail unless the library is in system and this is a system app\n",
         "        if (false) { // eukeyboard: never Google's closed glide library\n")
    edit(J + "settings/screens/AdvancedScreen.kt", "no 'load gesture library' setting",
         'if (BuildConfig.BUILD_TYPE != "nouserlib") SettingsWithoutKey.LOAD_GESTURE_LIB else null', "null")

    # ── swipe by the open engine (layer/.../swipe, jni/euswipe) ──
    SW = "com.eumeter.eukeyboard.swipe.EuSwipe"
    edit(J + "latin/settings/SettingsValues.java", "glide is on with our engine",
         "mGestureInputEnabled = JniUtils.sHaveGestureLib && ", f"mGestureInputEnabled = (JniUtils.sHaveGestureLib || {SW}.available()) && ")
    edit(J + "settings/SettingsContainer.kt", "glide settings exist",
         "if (JniUtils.sHaveGestureLib) createGestureTypingSettings(context)", f"if (JniUtils.sHaveGestureLib || {SW}.available()) createGestureTypingSettings(context)")
    edit(J + "settings/screens/MainSettingsScreen.kt", "glide settings are listed",
         "                if (JniUtils.sHaveGestureLib)\n                    Preference(\n                        name = stringResource(R.string.settings_screen_gesture),",
         f"                if (JniUtils.sHaveGestureLib || {SW}.available())\n                    Preference(\n                        name = stringResource(R.string.settings_screen_gesture),")
    edit(J + "settings/screens/TextCorrectionScreen.kt", "glide counts as on in text correction",
         "val gestureEnabled = JniUtils.sHaveGestureLib && ", f"val gestureEnabled = (JniUtils.sHaveGestureLib || {SW}.available()) && ")
    edit(J + "settings/WelcomeWizard.kt", "the welcome says glide",
         "            if (JniUtils.sHaveGestureLib)\n                Text(\n                    stringResource(R.string.setup_welcome_additional_description),",
         f"            if (JniUtils.sHaveGestureLib || {SW}.available())\n                Text(\n                    stringResource(R.string.setup_welcome_additional_description),")
    F = J + "latin/DictionaryFacilitatorImpl.kt"
    edit(F, "a swipe goes to the open engine",
         "        val proximityInfoHandle = keyboard.proximityInfo.nativeProximityInfo\n        val weightOfLangModelVsSpatialModel = floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL)\n",
         "        if (composedData.mIsBatchMode) // eukeyboard: the open swipe engine answers; null only while it is being made\n"
         f"            {SW}.results(composedData, ngramContext, keyboard, dictionaryGroups[0].getDict(Dictionary.TYPE_MAIN), ::isBlacklisted) {{\n"
         "                // what HeliBoard's own dictionaries (the language's and the person's history) expect after the words before\n"
         "                val nothingTyped = ComposedData(helium314.keyboard.latin.common.InputPointers(1), false, \"\")\n"
         "                dictionaryGroups.flatMap { g -> getSuggestions(nothingTyped, ngramContext, settingsValuesForSuggestion, sessionId,\n"
         "                    keyboard.proximityInfo.nativeProximityInfo, floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL), g) }.map { it.word }\n"
         "            }?.let { return it }\n"
         "        val proximityInfoHandle = keyboard.proximityInfo.nativeProximityInfo\n        val weightOfLangModelVsSpatialModel = floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL)\n")
    edit(J + "keyboard/KeyboardSwitcher.java", "the engine is made when a keyboard is shown",
         "            keyboardView.setKeyboard(newKeyboard);\n            mCurrentInputView.setKeyboardTopPadding(newKeyboard.mTopPadding);\n",
         "            keyboardView.setKeyboard(newKeyboard);\n"
         f"            if (currentSettingsValues.mGestureInputEnabled) {SW}.prepare(mLatinIME, newKeyboard); // eukeyboard\n"
         "            mCurrentInputView.setKeyboardTopPadding(newKeyboard.mTopPadding);\n")
    edit("app/src/main/jni/Android.mk", "the swipe engine in the native build",
         "include $(LOCAL_PATH)/CleanupNativeFileList.mk\n",
         "include $(LOCAL_PATH)/CleanupNativeFileList.mk\n\n# eukeyboard: the open swipe engine, a second library\ninclude $(LOCAL_PATH)/euswipe/Android.mk\n")

    # ── the person's words: plain files they own (com.eumeter.eukeyboard.words; docs/EUKEYBOARD.md §7) ──
    W = "com.eumeter.eukeyboard.words"
    edit(J + "keyboard/KeyboardSwitcher.java", "the words are read when the keyboard starts",
         f"            if (currentSettingsValues.mGestureInputEnabled) {SW}.prepare(mLatinIME, newKeyboard); // eukeyboard\n",
         f"            {W}.EuWords.start(mLatinIME); // eukeyboard\n"
         f"            if (currentSettingsValues.mGestureInputEnabled) {SW}.prepare(mLatinIME, newKeyboard); // eukeyboard\n")
    edit(F, "a word typed and left standing is counted",
         "        if (words.size == 1) // ignore if more than a single word, which only happens with (badly working) spaceAwareGesture\n"
         "            adjustConfidences(suggestion, wasAutoCapitalized)\n",
         "        if (words.size == 1) // ignore if more than a single word, which only happens with (badly working) spaceAwareGesture\n"
         "            adjustConfidences(suggestion, wasAutoCapitalized)\n"
         "        // eukeyboard: the + on the strip keeps this word; that press is counted once, there, and can be taken back whole\n"
         f"        if ({W}.EuWords.isKeeping()) return\n"
         "        // eukeyboard: the person's own words, in plain files. Only where the keyboard learns at all (this is not\n"
         "        // reached for a password or incognito field, and personalised suggestions must be on).\n"
         "        if (words.size == 1) currentlyPreferredDictionaryGroup.let { g ->\n"
         "            val history = g.getSubDict(Dictionary.TYPE_USER_HISTORY) ?: return@let\n"
         "            val main = g.getDict(Dictionary.TYPE_MAIN)\n"
         f"            {W}.EuWords.used(history.mContext, suggestion, g.locale,\n"
         "                main == null || main.isValidWord(suggestion) || main.isValidWord(suggestion.lowercase(g.locale)),\n"
         "                wasAutoCapitalized || ngramContext.isBeginningOfSentenceContext) // the sentence's capital is not the word's\n"
         "        }\n")
    edit(F, "a word taken back counts against it",
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n",
         f"        if (!Settings.getValues().mIncognitoModeEnabled) // eukeyboard: a password or incognito field teaches nothing, in either direction\n"
         f"            {W}.EuWords.undone(currentlyPreferredDictionaryGroup.getSubDict(Dictionary.TYPE_USER_HISTORY)?.mContext, word, currentlyPreferredDictionaryGroup.locale)\n"
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n")
    edit(J + "latin/LatinIME.java", "the strip's bin forgets the word in the files too",
         "    public void removeSuggestion(final String word) {\n        mDictionaryFacilitator.removeWord(word);\n",
         "    public void removeSuggestion(final String word) {\n"
         "        // eukeyboard: forgotten in the files too; what HeliBoard's own forgetting does is noted, and Undo puts it back\n"
         f"        {W}.EuWords.forgetFromStrip(this, word, () -> mDictionaryFacilitator.removeWord(word));\n")
    # Undo of the strip's + (EuStrip, EuUndo): the caret goes back into the word, as it was before a finger met the +
    # in the middle of it. Only while that word still stands right before the caret; else the text is left alone.
    edit(J + "latin/inputlogic/InputLogic.java", "Undo of the strip's + goes back into the word",
         "    private void restartSuggestions(final TextRange range) {\n",
         "    /** eukeyboard: the strip's + put [word] in the text and that was taken back: it is being typed again. */\n"
         "    public void euBackInto(final SettingsValues settingsValues, final String currentKeyboardScript, final String word) {\n"
         "        if (mWordComposer.isComposingWord() || mConnection.hasSelection()) return;\n"
         "        final CharSequence before = mConnection.getTextBeforeCursor(word.length(), 0);\n"
         "        if (before == null || !word.contentEquals(before)) return;\n"
         "        mSpaceState = SpaceState.NONE;\n"
         "        restartSuggestionsOnWordTouchedByCursor(settingsValues, currentKeyboardScript);\n"
         "    }\n\n"
         "    /** eukeyboard: the word being typed stands where a sentence begins: the keyboard put its capital there, or the text says so. */\n"
         "    public boolean euSentenceStart(final SettingsValues settingsValues) {\n"
         "        return mWordComposer.wasAutoCapitalized() || getNgramContextFromNthPreviousWordForSuggestion(\n"
         "                settingsValues.mSpacingAndPunctuations, mWordComposer.isComposingWord() ? 2 : 1).isBeginningOfSentenceContext();\n"
         "    }\n\n"
         "    private void restartSuggestions(final TextRange range) {\n")
    edit(J + "latin/LatinIME.java", "and the strip can ask for it",
         "    @Override\n    public void removeSuggestion(final String word) {\n",
         "    /** eukeyboard: the word being typed stands where a sentence begins (its capital is the sentence's). */\n"
         "    public boolean euSentenceStart() { return mInputLogic.euSentenceStart(mSettings.getCurrent()); }\n\n"
         "    /** eukeyboard: see InputLogic.euBackInto. */\n"
         "    public void euBackInto(final String word) {\n"
         "        mInputLogic.euBackInto(mSettings.getCurrent(), mKeyboardSwitcher.getCurrentKeyboardScript(), word);\n"
         "    }\n\n"
         "    @Override\n    public void removeSuggestion(final String word) {\n")
    # Two languages on one layout (Jim types English and French together): HeliBoard corrects a word that is a real
    # word of the OTHER language to the nearest word of the language it currently believes in ("the" became "thé"
    # at the start of a text, seen on the emulator 2026-12-22). A word typed exactly, which one of the person's own
    # languages knows well, stands; the other language's word stays one press away on the strip.
    edit(J + "latin/Suggest.kt", "a real word of the person's other language is never corrected into this one",
         "                    return true to (dictLocale == firstSuggestion.mSourceDict.mLocale)\n",
         "                    return true to false // eukeyboard (was: dictLocale == firstSuggestion.mSourceDict.mLocale)\n")
    # the first screens a person meets were HeliBoard's blue on pale blue: the family's tones, like the settings
    WZ = J + "settings/WelcomeWizard.kt"
    edit(WZ, "the welcome in the family's tones: its boxes",
         "    val stepBackgroundColor = Color(ContextCompat.getColor(ctx, R.color.setup_step_background))\n",
         "    val stepBackgroundColor = MaterialTheme.colorScheme.surfaceVariant // eukeyboard\n")
    edit(WZ, "its texts",
         "    val textColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_action))\n",
         "    val textColor = MaterialTheme.colorScheme.onSurface // eukeyboard\n")
    edit(WZ, "its title",
         "    val titleColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_title))\n",
         "    val titleColor = MaterialTheme.colorScheme.onSurface // eukeyboard\n")
    # the person's words reach the typing engine as a dictionary of its own kind, inside the app: nothing of ours is
    # written to Android's shared user dictionary (every other keyboard and spell checker on the phone reads that)
    DF = J + "latin/DictionaryFacilitator.java"
    edit(DF, "the person's words are a dictionary the engine asks",
         "            Dictionary.TYPE_USER_HISTORY,\n            Dictionary.TYPE_USER};\n",
         "            Dictionary.TYPE_USER_HISTORY,\n            Dictionary.TYPE_USER,\n"
         f"            {W}.EuWordsDictionary.TYPE}}; // eukeyboard\n", count=2)
    edit(F, "that dictionary is always in use",
         "        val subDictTypesToUse = listOfNotNull(\n            Dictionary.TYPE_USER,\n",
         f"        val subDictTypesToUse = listOfNotNull(\n            Dictionary.TYPE_USER,\n            {W}.EuWordsDictionary.TYPE, // eukeyboard\n")
    edit(F, "and is made like the others",
         "                    Dictionary.TYPE_USER -> UserBinaryDictionary.getDictionary(context, locale, dictFile, dictNamePrefix)\n",
         "                    Dictionary.TYPE_USER -> UserBinaryDictionary.getDictionary(context, locale, dictFile, dictNamePrefix)\n"
         f"                    {W}.EuWordsDictionary.TYPE -> {W}.EuWordsDictionary.getDictionary(context, locale, dictFile, dictNamePrefix) // eukeyboard\n")
    edit(F, "a word forgotten on another device leaves this engine's history; what is undone stands on its block list as before",
         "    private var dictionaryGroups = listOf(DictionaryGroup())\n",
         "    private var dictionaryGroups = listOf(DictionaryGroup())\n"
         f"    private val euEngine = {W}.EuWords.Engine( // eukeyboard\n"
         "        forget = { w -> dictionaryGroups.forEach { it.getSubDict(Dictionary.TYPE_USER_HISTORY)?.removeUnigramEntryDynamically(w) } },\n"
         "        blocked = { w -> dictionaryGroups.any { it.isBlacklisted(w) } },\n"
         "        unblock = { w -> dictionaryGroups.forEach { it.removeFromBlacklist(w) } },\n"
         "        block = { w -> dictionaryGroups.forEach { if (it.getDict(Dictionary.TYPE_MAIN)?.isValidWord(w) == true) it.addToBlacklist(w) } },\n"
         "        history = { w -> dictionaryGroups.mapNotNull { it.getSubDict(Dictionary.TYPE_USER_HISTORY) }.filter { it.isInDictionary(w) }.takeIf { it.isNotEmpty() }?.let { had -> {\n"
         "            // given back as a word typed three times: offered again, as it was\n"
         "            had.forEach { h -> repeat(3) { UserHistoryDictionary.addToDictionary(h, NgramContext.EMPTY_PREV_WORDS_INFO, w, true, (System.currentTimeMillis() / 1000).toInt()) } }\n"
         "        } } }\n"
         f"    ).also {{ {W}.EuWords.engine(it) }}\n")
    # HeliBoard's own "Restore" empties the files folder first: the words are part of what it saves and puts back
    edit(J + "settings/preferences/BackupRestorePreference.kt", "HeliBoard's backup holds the words, so its restore does not lose them",
         '    "clipboard/.*".toRegex(),\n',
         '    "clipboard/.*".toRegex(),\n    "carry${File.separator}words${File.separator}[A-Za-z0-9_-]{1,64}(\\\\.conflict-copy)?\\\\.jsonl".toRegex(), // eukeyboard\n')
    edit(J + "settings/preferences/BackupRestorePreference.kt", "and a restore from a backup without them keeps the ones here",
         "                Database.copyFromDb(restoredDb, ctx)\n                filesDir2.deleteRecursively()\n",
         "                Database.copyFromDb(restoredDb, ctx)\n"
         f"                {W}.EuWords.afterRestore(ctx, filesDir2) // eukeyboard\n"
         "                filesDir2.deleteRecursively()\n")
    # Android's own backup (to the account's cloud, or to a computer over a cable) would carry out everything the
    # keyboard holds: the learnt words, the typing history, the clipboard. Never.
    edit(M, "nothing leaves by Android's backup", '            android:allowBackup="true"\n', '            android:allowBackup="false"\n')
    S = J + "latin/suggestions/SuggestionStripView.kt"
    edit(S, "keep this word for good, in one press",
         "            context, suggestedWords, suggestionsStrip, this\n        )\n        isExternalSuggestionVisible = false\n",
         "            context, suggestedWords, suggestionsStrip, this\n        )\n"
         f"        {W}.EuStrip.mark(this, suggestionsStrip, wordViews, suggestedWords, if (::listener.isInitialized) listener else null) // eukeyboard\n"
         "        isExternalSuggestionVisible = false\n")
    N = J + "settings/SettingsNavHost.kt"
    edit(N, "Your words has a page",
         "        composable(SettingsDestination.About) {\n            AboutScreen(onClickBack = ::goBack)\n        }\n",
         "        composable(SettingsDestination.About) {\n            AboutScreen(onClickBack = ::goBack)\n        }\n"
         f"        composable(\"eu_words\") {{ {W}.WordsScreen(onClickBack = ::goBack) }} // eukeyboard\n")
    edit(J + "settings/screens/MainSettingsScreen.kt", "Your words is listed, after the languages",
         "                Preference(\n                    name = stringResource(R.string.settings_screen_preferences),\n",
         "                Preference( // eukeyboard\n                    name = stringResource(R.string.eu_words_title),\n"
         "                    description = stringResource(R.string.eu_words_title_summary),\n"
         "                    onClick = { helium314.keyboard.settings.SettingsDestination.navigateTo(\"eu_words\") },\n"
         "                    icon = R.drawable.ic_dictionary\n                ) { NextScreenIcon() }\n"
         "                Preference(\n                    name = stringResource(R.string.settings_screen_preferences),\n")
    # the family's door: eusync, and only eusync, may carry the words folder, and only while the person has it on
    edit(M, "the family's permission is named", '    <uses-permission android:name="android.permission.VIBRATE" />\n',
         '    <uses-permission android:name="android.permission.VIBRATE" />\n'
         '    <!-- eukeyboard: the family\'s signature permission, defined here too so the door is guarded whichever\n'
         '         family app is installed first. Not a permission the person is asked for. -->\n'
         '    <permission android:name="com.eumeter.permission.FAMILY_SEAM" android:protectionLevel="signature" />\n')
    edit(M, "the family's door", '        <provider android:name="helium314.keyboard.latin.database.ClipboardContentProvider"\n',
         f'        <provider android:name="{W}.EuKeyboardFamilyProvider"\n'
         f'            android:authorities="{APP_ID}.family"\n'
         '            android:exported="true"\n'
         '            android:permission="com.eumeter.permission.FAMILY_SEAM" />\n'
         '        <provider android:name="helium314.keyboard.latin.database.ClipboardContentProvider"\n')
    edit(G, "the tests read real JSON", '    testImplementation("junit:junit:4.13.2")\n',
         '    testImplementation("junit:junit:4.13.2")\n    testImplementation("org.json:json:20240303") // eukeyboard: the words store\'s tests\n')

    # ── the family's look: one more colour scheme, the default; HeliBoard's stay beside it ──
    K = J + "keyboard/KeyboardTheme.kt"
    edit(K, "scheme name", '        const val THEME_VIOLETTE = "violette"\n',
         '        const val THEME_VIOLETTE = "violette"\n        const val THEME_EUMETER = "eumeter" // eukeyboard: the family\'s tones\n')
    edit(K, "scheme listed first, by day and by night",
         "        fun getAvailableDefaultColors(prefs: SharedPreferences, isNight: Boolean) = listOfNotNull(\n",
         "        fun getAvailableDefaultColors(prefs: SharedPreferences, isNight: Boolean) = listOfNotNull(\n            THEME_EUMETER,\n")
    c = lambda t: f'"#{tones[t][2:]}".toColorInt()'
    edit(K, "scheme colours",
         "                THEME_VIOLETTE -> DefaultColors(\n",
         "                THEME_EUMETER -> DefaultColors( // eukeyboard: eu-look EuPalette, read when the layer is laid\n"
         "                    themeStyle,\n                    hasBorders,\n"
         f"                    {c('AmberGlow')},\n"            # accent: what can be pressed, and the swipe's trail
         f"                    {c('BackgroundDeep')},\n"       # background
         f"                    {c('SurfaceElevated')},\n"      # a key
         f"                    {c('SurfaceDark')},\n"          # a functional key
         f"                    {c('SurfaceElevated')},\n"      # the space bar
         f"                    {c('OnSurfaceWarm')},\n"        # key text
         f"                    {c('OnSurfaceMuted')},\n"       # hint text
         "                    keyboardBackground = backgroundImage\n                )\n"
         "                THEME_VIOLETTE -> DefaultColors(\n")
    D = J + "latin/settings/Defaults.kt"
    edit(D, "dark by default, by day", "const val PREF_THEME_COLORS = KeyboardTheme.THEME_LIGHT", "const val PREF_THEME_COLORS = KeyboardTheme.THEME_EUMETER")
    edit(D, "and by night", "const val PREF_THEME_COLORS_NIGHT = KeyboardTheme.THEME_DARK", "const val PREF_THEME_COLORS_NIGHT = KeyboardTheme.THEME_EUMETER")
    edit(R + "values/strings.xml", "scheme's name",
         '    <string name="theme_name_light" tools:keep="@string/theme_name_light">Light</string>\n',
         '    <string name="theme_name_light" tools:keep="@string/theme_name_light">Light</string>\n'
         '    <string name="theme_name_eumeter" tools:keep="@string/theme_name_eumeter" translatable="false">eumeter</string>\n')
    T = J + "latin/utils/Theme.kt"
    edit(T, "settings in the family's tones", "    val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {",
         "    val colorScheme = if (com.eumeter.eukeyboard.look.EuScheme.OURS) com.eumeter.eukeyboard.look.EuScheme.of(dark)\n    else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {")
    edit(T, "settings dark by default", "fun Theme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {",
         "fun Theme(dark: Boolean = true, content: @Composable () -> Unit) { // eukeyboard: dark by default, always")
    # the settings are dark whatever the phone's mode, so the clock and the icons above them are always the pale
    # ones: on a phone in light mode they were dark on dark, all but unreadable (seen on the emulator, 2026-12-23)
    edit(J + "settings/SettingsActivity.kt", "the clock and icons above the settings are pale, as the pages are dark",
         "        enableEdgeToEdge()\n",
         "        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), // eukeyboard\n"
         "            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))\n")
    for rel in (R + "values/platform-theme.xml", R + "values-v31/platform-theme.xml"):
        must(rel, "the settings window's theme", '<style name="platformActivityTheme"')
    # THE OPENING SCREEN IS ALWAYS DARK (Jim, 2026-12-23; docs/FAMILY_UI.md §19). HeliBoard's settings window names a
    # ground that follows the phone (Android's own pale neutral by day from Android 12, and the bar above it pale
    # before that), so on a phone in light mode eukeyboard opened pale and then turned dark. The window's ground,
    # and the opening screen Android 12 draws from it, are the family's dark ground whatever the phone's mode, the
    # bars' icons light on it. The settings pages draw their own ground over it (Theme.kt above), so nothing in
    # the app changes. The mark is not touched.
    OPENING = "#0D0A08"   # the ground the mark is drawn on, as every family app's opening (eu-look/res eu_opening.xml)
    head = '    <style name="platformActivityTheme" parent="@android:style/Theme.Material.NoActionBar">\n'
    edit(R + "values/platform-theme.xml", "the opening screen is always dark (before Android 12)", head,
         head + f'        <item name="android:windowBackground">{OPENING}</item> <!-- eukeyboard -->\n')
    edit(R + "values/platform-theme.xml", "and the bar above it",
         '    <style name="platformActivityTheme" parent="@android:style/Theme.Material.NoActionBar">\n'
         f'        <item name="android:windowBackground">{OPENING}</item> <!-- eukeyboard -->\n'
         '        <item name="android:colorAccent">@color/accent</item>\n\n'
         '        <item name="android:statusBarColor">@color/action_bar_color</item>\n',
         '    <style name="platformActivityTheme" parent="@android:style/Theme.Material.NoActionBar">\n'
         f'        <item name="android:windowBackground">{OPENING}</item> <!-- eukeyboard -->\n'
         '        <item name="android:colorAccent">@color/accent</item>\n\n'
         f'        <item name="android:statusBarColor">{OPENING}</item> <!-- eukeyboard -->\n')
    edit(R + "values-v31/platform-theme.xml", "the opening screen is always dark (Android 12 on)",
         '        <item name="android:windowBackground">@color/setup_background</item>\n',
         f'        <item name="android:windowBackground">{OPENING}</item> <!-- eukeyboard -->\n'
         f'        <item name="android:windowSplashScreenBackground">{OPENING}</item>\n'
         '        <item name="android:windowLightStatusBar">false</item>\n'
         '        <item name="android:windowLightNavigationBar">false</item>\n')

    # ── Japanese, composed by Mozc (layer/.../japanese; docs/EUKEYBOARD.md §10) ──
    # Every hook is one line into our own code; where there is no Japanese keyboard on the screen, or no Mozc in the
    # build, each of them answers "not mine" and HeliBoard goes on exactly as it did.
    JA = "com.eumeter.eukeyboard.japanese.EuJapanese"
    A = J + "keyboard/KeyboardActionListenerImpl.kt"
    edit(A, "a key on a Japanese keyboard goes to Mozc first",
         "        latinIME.onEvent(event)\n        metaAfterCodeInput(primaryCode)\n",
         f"        if ({JA}.key(latinIME, connection, primaryCode)) {{ // eukeyboard: composed by Mozc\n"
         "            keyboardSwitcher.onEvent(event, latinIME.currentAutoCapsState, latinIME.currentRecapitalizeState)\n"
         "            metaAfterCodeInput(primaryCode)\n            return\n        }\n"
         "        latinIME.onEvent(event)\n        metaAfterCodeInput(primaryCode)\n")
    edit(A, "text put in whole comes after what is being composed",
         "    override fun onTextInput(text: String?) = latinIME.onTextInput(text)\n",
         f"    override fun onTextInput(text: String?) {{\n        {JA}.beforeText(connection) // eukeyboard\n        latinIME.onTextInput(text)\n    }}\n")
    L = J + "latin/LatinIME.java"
    edit(L, "the strip can be reached to show Mozc's candidates",
         "    private void setSuggestedWords(final SuggestedWords suggestedWords) {\n",
         "    /** eukeyboard: the strip above the keys, or null when there is none. */\n"
         "    public SuggestionStripView euStrip() { return hasSuggestionStripView() ? mSuggestionStripView : null; }\n\n"
         "    private void setSuggestedWords(final SuggestedWords suggestedWords) {\n")
    edit(L, "a caret moved by someone else ends what Mozc was composing",
         "        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,\n                composingSpanStart, composingSpanEnd);\n",
         "        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,\n                composingSpanStart, composingSpanEnd);\n"
         f"        {JA}.selection(mInputLogic.mConnection, oldSelStart, oldSelEnd, newSelStart, newSelEnd, composingSpanStart, composingSpanEnd); // eukeyboard\n")
    edit(L, "a new field starts Mozc afresh",
         "        super.onStartInputView(editorInfo, restarting);\n\n        setGestureDataGatheringMode(editorInfo, restarting);\n",
         "        super.onStartInputView(editorInfo, restarting);\n\n"
         f"        {JA}.fieldStarted(mInputLogic.mConnection); // eukeyboard\n"
         "        setGestureDataGatheringMode(editorInfo, restarting);\n")
    edit(L, "a field left keeps what was composed as it reads",
         "        mInputLogic.finishInput();\n        mKeyboardActionListener.resetMetaState();\n",
         f"        {JA}.fieldFinished(mInputLogic.mConnection); // eukeyboard\n"
         "        mInputLogic.finishInput();\n        mKeyboardActionListener.resetMetaState();\n")
    IL = J + "latin/inputlogic/InputLogic.java"
    edit(IL, "no capitals by themselves while Mozc composes",
         "        if (!settingsValues.mAutoCap) return Constants.TextUtils.CAP_MODE_OFF;\n\n        final EditorInfo ei = getCurrentInputEditorInfo();\n",
         "        if (!settingsValues.mAutoCap) return Constants.TextUtils.CAP_MODE_OFF;\n"
         f"        if ({JA}.noCapitals()) return Constants.TextUtils.CAP_MODE_OFF; // eukeyboard\n\n"
         "        final EditorInfo ei = getCurrentInputEditorInfo();\n")
    edit(IL, "HeliBoard does not take up a word under the caret while Mozc composes",
         "            final String currentKeyboardScript) {\n        // HACK: We may want to special-case some apps that exhibit bad behavior in case of\n",
         "            final String currentKeyboardScript) {\n"
         f"        if ({JA}.typing()) return; // eukeyboard\n"
         "        // HACK: We may want to special-case some apps that exhibit bad behavior in case of\n")
    # Without this, deleting back through "hello" on a Japanese keyboard taught the keyboard "hell", "hel" and "he":
    # HeliBoard notes the word under the caret at each key so as to learn it when the caret leaves, and relies on
    # having taken that word up to compose, which it does not do while Mozc composes (the edit above).
    edit(IL, "a word the caret passes through on a Japanese keyboard is not learnt",
         "        if (!mConnection.hasSlowInputConnection() && !mWordComposer.isComposingWord()\n"
         "                && (settingsValues.isWordCodePoint(processedEvent.getCodePoint())\n",
         f"        if (!mConnection.hasSlowInputConnection() && !mWordComposer.isComposingWord() && !{JA}.typing() // eukeyboard\n"
         "                && (settingsValues.isWordCodePoint(processedEvent.getCodePoint())\n")
    edit(S, "Mozc's candidates stay on the strip until Mozc takes them off",
         "    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {\n        clear()\n",
         f"    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {{\n        if ({JA}.keepsStrip()) return // eukeyboard\n        clear()\n")
    edit(J + "keyboard/KeyboardSwitcher.java", "a keyboard shown says whether it is a Japanese one",
         f"            {W}.EuWords.start(mLatinIME); // eukeyboard\n",
         f"            {W}.EuWords.start(mLatinIME); // eukeyboard\n            {JA}.keyboardShown(mLatinIME, newKeyboard); // eukeyboard\n")
    edit(J + "keyboard/internal/GestureEnabler.java", "nothing is swiped on a Japanese keyboard",
         "        return mShouldHandleGesture;\n", f"        return mShouldHandleGesture && !{JA}.shown(); // eukeyboard\n")
    # the 12 keys' flick: the finger stays on the key it came down on, and the way it went when lifted chooses
    PT = J + "keyboard/PointerTracker.java"
    edit(PT, "a flick key is remembered",
         "    private int mStartX;\n", "    private Key mEuFlickKey; // eukeyboard: the key of the 12 this finger came down on, while it is down\n    private int mStartX;\n")
    edit(PT, "from where the finger comes down",
         "        Key key = onDownKey(x, y, eventTime);\n        // Key selection by dragging finger is allowed when 1) key selection by dragging finger is\n",
         "        Key key = onDownKey(x, y, eventTime);\n"
         f"        mEuFlickKey = key != null && {JA}.flickKey(key.getCode()) ? key : null; // eukeyboard\n"
         f"        if (mEuFlickKey != null) {JA}.flickDown(key.getCode(), key.getX(), key.getY(), key.getWidth(), key.getHeight()); // eukeyboard: its five kana are drawn around it\n"
         "        // Key selection by dragging finger is allowed when 1) key selection by dragging finger is\n")
    edit(PT, "a flick does not slide onto the next key, and is no long press",
         "    private void onMoveEventInternal(final int x, final int y, final long eventTime) {\n        final Key oldKey = mCurrentKey;\n",
         "    private void onMoveEventInternal(final int x, final int y, final long eventTime) {\n        final Key oldKey = mCurrentKey;\n"
         "        if (mEuFlickKey != null && oldKey == mEuFlickKey) { // eukeyboard\n"
         "            mLastX = x;\n            mLastY = y;\n"
         f"            if ({JA}.flickBegun(x - mStartX, y - mStartY, oldKey.getWidth(), oldKey.getHeight()))\n"
         "                sTimerProxy.cancelKeyTimersOf(this);\n"
         "            return;\n        }\n")
    edit(PT, "the way the finger went chooses the kana",
         "        detectAndSendKey(currentKey, mKeyX, mKeyY, eventTime);\n        if (isInSlidingKeyInput) {\n",
         "        if (mEuFlickKey != null && currentKey == mEuFlickKey) { // eukeyboard\n"
         "            mEuFlickKey = null;\n"
         f"            final int flicked = {JA}.flicked(currentKey.getCode(), x - mStartX, y - mStartY, currentKey.getWidth(), currentKey.getHeight());\n"
         "            if (flicked != currentKey.getCode()) {\n"
         "                callListenerOnCodeInput(currentKey, flicked, mKeyX, mKeyY, eventTime, false);\n"
         "                callListenerOnRelease(currentKey, currentKey.getCode(), false);\n"
         "                return;\n            }\n        }\n"
         "        detectAndSendKey(currentKey, mKeyX, mKeyY, eventTime);\n        if (isInSlidingKeyInput) {\n")
    # held, a key of the 12 shows its five kana around the finger (FlickGuide) and nothing else: no popup opens over
    # them, sliding chooses, letting go without sliding writes the key's own kana
    edit(PT, "a key of the 12 has no long press",
         "        if (sInGesture) return;\n        if (key == null) return;\n        if (!key.isLongPressEnabled()) return;\n",
         "        if (sInGesture) return;\n        if (key == null) return;\n        if (mEuFlickKey != null) return; // eukeyboard\n        if (!key.isLongPressEnabled()) return;\n")
    edit(PT, "the kana around the finger go when the press is taken away",
         "    private void onCancelEventInternal() {\n        sTimerProxy.cancelKeyTimersOf(this);\n",
         f"    private void onCancelEventInternal() {{\n        if (mEuFlickKey != null) {{ mEuFlickKey = null; {JA}.flickEnded(); }} // eukeyboard\n        sTimerProxy.cancelKeyTimersOf(this);\n")
    edit(PT, "and when the finger is lifted, however that ends",
         "    private void onUpEventInternal(final int x, final int y, final long eventTime) {\n",
         f"    private void onUpEventInternal(final int x, final int y, final long eventTime) {{\n        if (mEuFlickKey != null) {JA}.flickEnded(); // eukeyboard\n")
    edit(J + "keyboard/MainKeyboardView.java", "the layer swipe trails are drawn on also draws the 12 keys' flick",
         "        mSlidingKeyInputDrawingPreview.setDrawingView(drawingPreviewPlacerView);\n",
         "        mSlidingKeyInputDrawingPreview.setDrawingView(drawingPreviewPlacerView);\n"
         "        com.eumeter.eukeyboard.japanese.FlickGuide.install(this, drawingPreviewPlacerView); // eukeyboard\n")
    edit(J + "keyboard/MainKeyboardView.java", "a key of the 12 shows its kana around it and not HeliBoard's picture of the key",
         "        if (withPreview && key.hasPreview() && mKeyPreviewDrawParams.isPopupEnabled()) {\n",
         "        if (withPreview && key.hasPreview() && mKeyPreviewDrawParams.isPopupEnabled()\n"
         "                && !com.eumeter.eukeyboard.japanese.FlickGuide.owns(key.getCode())) { // eukeyboard\n")
    # a password is typed in letters: the 12 keys, which have none, give way to the plain letters there, as HeliBoard
    # already does for a field that asks for letters (the romaji keyboard is letters, and stays)
    edit(J + "keyboard/KeyboardLayoutSet.kt", "no kana keyboard for a password",
         "            val forceAscii = (params.editorInfo.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII) != 0\n",
         "            val forceAscii = (params.editorInfo.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII) != 0\n"
         '                || (subtype.locale.language == "ja" && InputTypeUtils.isAnyPasswordInputType(params.editorInfo.inputType)) // eukeyboard\n')
    # switching Japanese on does not say "without a dictionary...": Mozc's dictionary is inside
    edit(J + "settings/screens/LanguageScreen.kt", "Japanese is not told it lacks a dictionary",
         "                if (it && !dictsAvailable(subtype.locale(), ctx))\n",
         '                if (it && !dictsAvailable(subtype.locale(), ctx)\n'
         '                    && !(subtype.locale().language == "ja" && com.eumeter.eukeyboard.japanese.MozcEngine.inApk(ctx))) // eukeyboard\n')
    edit(J + "keyboard/internal/keyboard_parser/KeyboardParser.kt", "the 12 keys carry no digits under their kana",
         '        "pcqwerty" -> true\n', '        "pcqwerty", "japanese_12" -> true // eukeyboard\n')
    # the two Japanese keyboards, listed with the other languages. The first is the letters the person already has
    # (QWERTY here; any other letters layout can be chosen for it in Languages & Layouts), the second the 12 keys.
    def subtype(label, ident, layouts, ascii):
        return ('    <subtype android:icon="@drawable/ic_ime_switcher"\n'
                f'        android:label="@string/{label}"\n        android:subtypeId="{ident}"\n'
                '        android:imeSubtypeLocale="ja"\n        android:languageTag="ja"\n        android:imeSubtypeMode="keyboard"\n'
                f'        android:imeSubtypeExtraValue="KeyboardLayoutSet={layouts},EmojiCapable"\n'
                f'        android:isAsciiCapable="{ascii}"\n    />\n')
    KO = ('    <subtype android:icon="@drawable/ic_ime_switcher"\n        android:label="@string/subtype_generic"\n'
          '        android:subtypeId="0x456d04f2"\n        android:imeSubtypeLocale="ko"\n')
    must(R + "xml/method.xml", "no Japanese upstream", 'android:languageTag="ja"', present=False)
    edit(R + "xml/method.xml", "Japanese: romaji on the letters, and the 12 keys", KO,
         subtype("eu_subtype_japanese_romaji", "0x65750a01", "MAIN:qwerty", "true")
         + subtype("eu_subtype_japanese_12", "0x65750a02", "MAIN:japanese_12|FUNCTIONAL:functional_keys_japanese_12", "false") + KO)
    edit("app/proguard-rules.pro", "Mozc finds its door by name",
         "# Keep native methods\n",
         "# eukeyboard: libmozc.so ties itself to this class and these methods by their names\n"
         "-keep class com.google.android.apps.inputmethod.libs.mozc.session.MozcJni { *; }\n\n# Keep native methods\n")
    # the licences of the parts, shown from the files the APK carries (About, under HeliBoard's own licence)
    AB = J + "settings/screens/AboutScreen.kt"
    edit(AB, "About lists the licences of the parts",
         "        SettingsWithoutKey.LICENSE,\n        SettingsWithoutKey.HIDDEN_FEATURES,\n",
         '        SettingsWithoutKey.LICENSE,\n        "eu_licences", // eukeyboard\n        SettingsWithoutKey.HIDDEN_FEATURES,\n')
    edit(AB, "and opens their page",
         "    Setting(context, SettingsWithoutKey.HIDDEN_FEATURES, R.string.hidden_features_title, R.string.hidden_features_summary) {\n",
         '    Setting(context, "eu_licences", R.string.eu_licences_title, R.string.eu_licences_summary) { // eukeyboard\n'
         "        Preference(\n            name = it.title,\n            description = it.description,\n"
         '            onClick = { helium314.keyboard.settings.SettingsDestination.navigateTo("eu_licences") },\n'
         "            icon = R.drawable.ic_settings_about_license\n        ) { helium314.keyboard.latin.utils.NextScreenIcon() }\n    },\n"
         "    Setting(context, SettingsWithoutKey.HIDDEN_FEATURES, R.string.hidden_features_title, R.string.hidden_features_summary) {\n")
    edit(N, "the licences have a page",
         f"        composable(\"eu_words\") {{ {W}.WordsScreen(onClickBack = ::goBack) }} // eukeyboard\n",
         f"        composable(\"eu_words\") {{ {W}.WordsScreen(onClickBack = ::goBack) }} // eukeyboard\n"
         "        composable(\"eu_licences\") { com.eumeter.eukeyboard.look.LicencesScreen(onClickBack = ::goBack) } // eukeyboard\n")

    # ── where the keys sit at the start: as in Gboard (Jim, 2026-12-23; layer/.../fit; docs/EUKEYBOARD.md §15) ──
    # Sizes are HeliBoard's own settings: only their DEFAULTS are set, for the screen as it is, each time HeliBoard
    # reads its settings (EuStart.refresh). A size the person set is a stored value and is never read from a default.
    FIT = "com.eumeter.eukeyboard.fit"
    # EuFit mirrors HeliBoard's arithmetic: these fractions are what it rests on
    for rel, name, text in (
            (R + "values/config.xml", "top padding", '<fraction name="config_keyboard_top_padding_holo">2.335%p</fraction>'),
            (R + "values/config.xml", "bottom padding", '<fraction name="config_keyboard_bottom_padding_holo">4.669%p</fraction>'),
            (R + "values/config.xml", "row gap", '<fraction name="config_key_vertical_gap_holo">3.527%p</fraction>'),
            (R + "values/config.xml", "key gap", '<fraction name="config_key_horizontal_gap_holo">1.089%p</fraction>'),
            (R + "values-land/config.xml", "top padding lying down", '<fraction name="config_keyboard_top_padding_holo">2.727%p</fraction>'),
            (R + "values-land/config.xml", "bottom padding lying down", '<fraction name="config_keyboard_bottom_padding_holo">2.5%p</fraction>'),
            (R + "values-land/config.xml", "row gap lying down", '<fraction name="config_key_vertical_gap_holo">4.85%p</fraction>'),
            (R + "values/config-common.xml", "side padding", '<fraction name="config_keyboard_left_padding">8%p</fraction>')):
        must(rel, f"the starting sizes rest on HeliBoard's {name}", text)
    must(J + "keyboard/internal/KeyboardParams.java", "the starting sizes rest on HeliBoard's arithmetic",
         "            mBaseHeight = mOccupiedHeight - mTopPadding - mBottomPadding + mVerticalGap;\n")
    edit(J + "latin/settings/Settings.java", "the starting sizes are set for this screen whenever the settings are read",
         "            final SharedPreferences prefs = mPrefs;\n            Log.i(TAG, \"loadSettings\");\n",
         "            final SharedPreferences prefs = mPrefs;\n            Log.i(TAG, \"loadSettings\");\n"
         f"            {FIT}.EuStart.refresh(context, prefs); // eukeyboard\n")
    # the strip above the keys is not one of HeliBoard's settings but a fixed 40 dp: with the starting state "as in
    # Gboard" it is as high as Gboard's on a phone held upright (EuStart.strip; measured, docs/EUKEYBOARD.md §15),
    # so the top of the keyboard is where Gboard's is. Every place that read the height reads it there.
    must(R + "values/config.xml", "the strip's own height is HeliBoard's 40 dp", '<dimen name="config_suggestions_strip_height">40dp</dimen>')
    must(R + "layout/strip_container.xml", "the strip's box takes its height from that", 'android:layout_height="@dimen/config_suggestions_strip_height">')
    STRIP = f"{FIT}.EuStart.strip"
    edit(J + "latin/utils/FloatingKeyboardUtils.kt", "the strip's height is asked of the starting state (floating)",
         "        else resources.getDimension(R.dimen.config_suggestions_strip_height).toInt()\n",
         f"        else {STRIP}(resources).toInt() // eukeyboard\n")
    edit(J + "latin/utils/ResourceUtils.java", "the strip's height is asked of the starting state (the other keyboards' height)",
         "            return keyboardHeight - (int) res.getDimension(R.dimen.config_suggestions_strip_height);\n",
         f"            return keyboardHeight - (int) {STRIP}(res); // eukeyboard\n")
    edit(J + "latin/utils/InlineAutofillUtils.java", "the strip's height is asked of the starting state (what a password app fills in)",
         "        final int height = context.getResources().getDimensionPixelSize(R.dimen.config_suggestions_strip_height);\n",
         f"        final int height = (int) {STRIP}(context.getResources()); // eukeyboard\n")
    edit(J + "latin/suggestions/SuggestionStripLayoutHelper.java", "the strip's height is asked of the starting state (the words)",
         "        mSuggestionsStripHeight = res.getDimensionPixelSize(\n                R.dimen.config_suggestions_strip_height);\n",
         f"        mSuggestionsStripHeight = (int) {STRIP}(res); // eukeyboard\n")
    edit(J + "latin/suggestions/SuggestionStripView.kt", "the strip's height is asked of the starting state (the toolbar's keys)",
         "resources.getDimension(R.dimen.config_suggestions_strip_height).toInt())\n",
         f"{STRIP}(resources).toInt()) // eukeyboard\n")
    edit(J + "latin/suggestions/SuggestionStripView.kt", "the strip's height is asked of the starting state (a pressed toolbar key)",
         "resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) / 2.1f\n",
         f"{STRIP}(resources) / 2.1f // eukeyboard\n")
    edit(J + "keyboard/KeyboardSwitcher.java", "the strip's box is made that high",
         "        mStripContainer = mCurrentInputView.findViewById(R.id.strip_container);\n",
         "        mStripContainer = mCurrentInputView.findViewById(R.id.strip_container);\n"
         f"        {FIT}.EuStart.fitStrip(mStripContainer); // eukeyboard\n")
    edit(J + "keyboard/KeyboardSwitcher.java", "and again whenever a keyboard is shown (the choice may have changed)",
         "            mCurrentInputView.setKeyboardTopPadding(newKeyboard.mTopPadding);\n",
         f"            {FIT}.EuStart.fitStrip(mStripContainer); // eukeyboard\n"
         "            mCurrentInputView.setKeyboardTopPadding(newKeyboard.mTopPadding);\n")

    # Japanese on QWERTY is read from Gboard's romaji keyboard as measured (EuStart.layoutFor; docs/EUKEYBOARD.md §20)
    LP = J + "keyboard/internal/keyboard_parser/LayoutParser.kt"
    edit(LP, "the file a keyboard is read from is asked of the starting state",
         "        val layoutName = if (layoutType == LayoutType.MAIN) params.mId.subtype.mainLayoutName\n"
         "            else params.mId.subtype.layouts[layoutType] ?: Settings.readDefaultLayoutName(layoutType, context.prefs())\n",
         "        val euOwnLayoutName = if (layoutType == LayoutType.MAIN) params.mId.subtype.mainLayoutName\n"
         "            else params.mId.subtype.layouts[layoutType] ?: Settings.readDefaultLayoutName(layoutType, context.prefs())\n"
         f"        val layoutName = {FIT}.EuStart.layoutFor(layoutType.name, params.mId.locale.language, params.mId.subtype.mainLayoutName, euOwnLayoutName) // eukeyboard\n")

    # the two defaults are read from EuStart where HeliBoard reads them (a var in Defaults itself made a class the
    # dexer refused)
    SV = J + "latin/settings/SettingsValues.java"
    edit(SV, "the language key's default is the starting state's",
         "prefs.getBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY);",
         f"prefs.getBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, {FIT}.EuStart.languageKey); // eukeyboard")
    edit(SV, "and the emoji key's",
         "prefs.getBoolean(Settings.PREF_SHOW_EMOJI_KEY, Defaults.PREF_SHOW_EMOJI_KEY);",
         f"prefs.getBoolean(Settings.PREF_SHOW_EMOJI_KEY, {FIT}.EuStart.emojiKey); // eukeyboard")
    PS = J + "settings/screens/PreferencesScreen.kt"
    edit(PS, "the language key's switch shows the same default",
         "        SwitchPreference(it, Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY) {",
         f"        SwitchPreference(it, {FIT}.EuStart.languageKey) {{ // eukeyboard\n")
    edit(PS, "and the emoji key's switch",
         "        SwitchPreference(it, Defaults.PREF_SHOW_EMOJI_KEY) {",
         f"        SwitchPreference(it, {FIT}.EuStart.emojiKey) {{ // eukeyboard\n")
    # The Kotlin compiler (2.x, as HeliBoard v4.2 pins it) writes a broken start-up for Defaults once this layer's
    # edits are in: of HeliBoard's five `Array(n) { value }` in a row, the second's counter is read before it is
    # set, and the dexer refuses the class ("Invalid stack map table ... iload 3", seen 2026-12-23 in a clean
    # build, every time). The same arrays written out mean the same and compile right.
    edit(D, "the size defaults are written out, not looped (a compiler fault, see above)",
         "Array(4) { DEFAULT_SIZE_SCALE }",
         "arrayOf(DEFAULT_SIZE_SCALE, DEFAULT_SIZE_SCALE, DEFAULT_SIZE_SCALE, DEFAULT_SIZE_SCALE) // eukeyboard", count=4)
    edit(D, "and the side padding's",
         "    val PREF_SIDE_PADDING_SCALE = Array(8) { 0f }\n",
         "    val PREF_SIDE_PADDING_SCALE = arrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) // eukeyboard\n")
    # HeliBoard's own list is left word for word under another name and asked through one function of ours
    # (written into the list itself, as an if or as a call, the dexer refused the class: D8, "Invalid stack map")
    edit(D, "the second symbols page and the bottom row start as Gboard's",
         "    val LayoutType.default get() = when (this) {\n",
         f"    val LayoutType.default get() = {FIT}.EuStart.layout(heliBoardsDefault) // eukeyboard\n\n"
         "    private val LayoutType.heliBoardsDefault get() = when (this) {\n")
    # ── holding the space bar: the list of languages (Jim, 2026-12-23: "holding space suffices i think") ──
    # HeliBoard's list put every other keyboard on the phone first, by name, then ours by name, on a pale sheet
    # when the phone is in light mode. Ours come first now, in the person's own order (the base first), and every
    # dialog the keyboard shows is dark, as the keyboard is.
    IP = J + "latin/utils/InputMethodPicker.kt"
    edit(IP, "this keyboard's languages head the list",
         "        .sortedBy { it.hashCode() }.sortedBy { it.loadLabel(pm).toString() } // first label, then hashCode\n",
         "        .sortedBy { it.hashCode() }.sortedBy { it.loadLabel(pm).toString() } // first label, then hashCode\n"
         "        .sortedBy { it != thisImi } // eukeyboard: ours first\n")
    edit(IP, "in the person's order, not by name",
         "            else richImm.getEnabledInputMethodSubtypes(imi, true).sortedBy { it.displayName() }\n",
         "            else SubtypeSettings.getEnabledSubtypes(true) // eukeyboard: the person's order\n")
    edit(J + "latin/utils/DialogUtils.kt", "the keyboard's dialogs are dark whatever the phone's mode",
         "    return ContextThemeWrapper(context, R.style.platformActivityTheme)\n",
         "    val night = android.content.res.Configuration(context.resources.configuration) // eukeyboard\n"
         "    night.uiMode = (night.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or\n"
         "        android.content.res.Configuration.UI_MODE_NIGHT_YES\n"
         "    val dark = runCatching { context.createConfigurationContext(night) }.getOrDefault(context)\n"
         "    return ContextThemeWrapper(dark, R.style.platformActivityTheme)\n")

    # ── one-handed and floating are not fallen into (Jim, 2026-12-23: "most users don't use floating or one handed
    # mode and complain finding themselves in accidentally, should be off by default and just easy to turn back
    # on"). HeliBoard's one way in that is on by default is a hold of the comma; the toolbar's keys for them and
    # the split keyboard are off until the person switches them on. The two under the comma follow one switch of
    # ours (Preferences), off to start; while the keyboard floats its key stays there, as the way out.
    edit(TK0 := J + "keyboard/internal/keyboard_parser/floris/TextKeyData.kt", "one-handed is under the comma only when asked for",
         "            if (!params.mId.oneHandedModeEnabled && !Settings.getValues().mIsFloatingKeyboard)\n",
         f"            if ({FIT}.EuStart.modes && !params.mId.oneHandedModeEnabled && !Settings.getValues().mIsFloatingKeyboard) // eukeyboard\n")
    edit(TK0, "and so is floating, which stays there while the keyboard floats",
         "            if (!params.mId.deviceLocked)\n                keys.add(ToolbarKey.FLOATING.name.lowercase())\n",
         f"            if (!params.mId.deviceLocked && ({FIT}.EuStart.modes || Settings.getValues().mIsFloatingKeyboard)) // eukeyboard\n"
         "                keys.add(ToolbarKey.FLOATING.name.lowercase())\n")
    must(J + "latin/utils/ToolbarUtils.kt", "the toolbar still starts without the one-handed, floating and split keys",
         "    val default = listOf(SETTINGS, VOICE, CLIPBOARD, UNDO, REDO, SELECT_WORD, COPY, PASTE, LEFT, RIGHT)\n")
    must(D, "the split keyboard is still off to start", "    const val PREF_ENABLE_SPLIT_KEYBOARD = false\n")
    must(D, "one-handed is still off to start", "    const val PREF_ONE_HANDED_MODE = false\n")
    PR0 = J + "settings/screens/PreferencesScreen.kt"
    edit(PR0, "the switch for the two keys under the comma is listed",
         "        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,\n        Settings.PREF_LANGUAGE_SWITCH_KEY,\n",
         f"        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,\n        Settings.PREF_LANGUAGE_SWITCH_KEY,\n        {FIT}.EuStart.PREF_MODES, // eukeyboard\n")
    edit(PR0, "and is a switch that makes the keyboard again",
         "    Setting(context, Settings.PREF_SHOW_EMOJI_KEY, R.string.show_emoji_key) {\n",
         f"    Setting(context, {FIT}.EuStart.PREF_MODES, R.string.eu_modes_title, R.string.eu_modes_summary) {{ // eukeyboard\n"
         "        SwitchPreference(it, false) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }\n    },\n"
         "    Setting(context, Settings.PREF_SHOW_EMOJI_KEY, R.string.show_emoji_key) {\n")
    # held, the comma offers emoji first (so a hold and a release opens emoji, as in Gboard), then what HeliBoard has
    TK = J + "keyboard/internal/keyboard_parser/floris/TextKeyData.kt"
    edit(TK, "a hold of the comma opens emoji first",
         "            val keys = mutableListOf<String>()\n"
         "            if (!params.mId.deviceLocked)\n"
         "                keys.add(\"!icon/clipboard_normal_key|!code/key_clipboard\")\n"
         "            if (!params.mId.emojiKeyEnabled && !params.mId.element.isNumberLayout)\n"
         "                keys.add(\"!icon/emoji_normal_key|!code/key_emoji\")\n",
         "            val keys = mutableListOf<String>()\n"
         "            if (!params.mId.emojiKeyEnabled && !params.mId.element.isNumberLayout) // eukeyboard: first\n"
         "                keys.add(\"!icon/emoji_normal_key|!code/key_emoji\")\n"
         "            if (!params.mId.deviceLocked)\n"
         "                keys.add(\"!icon/clipboard_normal_key|!code/key_clipboard\")\n")
    AP = J + "settings/screens/AppearanceScreen.kt"
    edit(AP, "Coming from is the first line of Appearance",
         "        R.string.settings_screen_theme,\n        Settings.PREF_THEME_STYLE,\n",
         f"        {FIT}.EuStart.PREF, // eukeyboard\n        R.string.settings_screen_theme,\n        Settings.PREF_THEME_STYLE,\n")
    edit(AP, "and is one choice, with what stays the person's own under it",
         "    Setting(context, Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, R.string.prefs_keyboard_height_scale) { setting ->\n",
         f"    Setting(context, {FIT}.EuStart.PREF, R.string.eu_from_title, R.string.eu_from_none_about) {{ // eukeyboard\n"
         f"        {FIT}.FromPreference()\n    }},\n"
         "    Setting(context, Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, R.string.prefs_keyboard_height_scale) { setting ->\n")
    # "Coming from": for a setting the person never set, HeliBoard and its pages are answered by the start they chose
    # (EuFrom, EuPrefs). One place, so that no reader and no page can say something else.
    edit(J + "latin/utils/DeviceProtectedUtils.java", "a setting never set starts where the keyboard the person comes from has it",
         "        // from androidx.preference.PreferenceManager\n"
         "        return context.getSharedPreferences(context.getPackageName() + \"_preferences\", Context.MODE_PRIVATE);\n",
         "        // from androidx.preference.PreferenceManager\n"
         f"        return {FIT}.EuPrefs.over( // eukeyboard\n"
         "            context.getSharedPreferences(context.getPackageName() + \"_preferences\", Context.MODE_PRIVATE));\n")
    edit(J + "keyboard/internal/keyboard_parser/KeyboardParser.kt", "the small signs on the letters are the start's, when it has its own",
         "        val layout = LayoutParser.parseLayout(LayoutType.SYMBOLS, params, context)\n",
         f"        val layout = {FIT}.EuStart.from.hints?.map {{ LayoutParser.parseSimpleString(it.replace(' ', '\\n')).single() }} // eukeyboard\n"
         "            ?: LayoutParser.parseLayout(LayoutType.SYMBOLS, params, context)\n")
    # first setup asks it on its last page, already answered: nobody has to press anything
    edit(WZ, "the last page of the welcome asks which keyboard the person comes from",
         "                        painterResource(R.drawable.sym_keyboard_language_switch),\n                        close\n                    )\n",
         "                        painterResource(R.drawable.sym_keyboard_language_switch),\n                        close\n                    )\n"
         "                    Spacer(Modifier.height(4.dp)) // eukeyboard\n"
         f"                    Box(Modifier.background(color = stepBackgroundColor)) {{ {FIT}.FromPreference() }}\n")

    # ── the strip is never dead space: the toolbar's buttons stand there while there is nothing to suggest ──
    # (Jim, 2026-12-23: "when the cursor is start of a new message or new block, no suggestions yet, also no
    # toolbar, that space is dead"). HeliBoard has both halves as settings, off: they start on. Theirs to switch.
    edit(D, "the toolbar shows while there is nothing to suggest", "    const val PREF_AUTO_SHOW_TOOLBAR = false\n", "    const val PREF_AUTO_SHOW_TOOLBAR = true // eukeyboard\n")
    edit(D, "and gives way to suggestions", "    const val PREF_AUTO_HIDE_TOOLBAR = false\n", "    const val PREF_AUTO_HIDE_TOOLBAR = true // eukeyboard\n")

    # ── languages: switching a second one on keeps the first; the key goes back as Gboard's does ──
    # With nothing switched on by hand HeliBoard uses the phone's own languages; the first language switched on by
    # hand then replaced them, so English went when French came (seen on the emulator, 2026-12-23).
    SS = J + "latin/utils/SubtypeSettings.kt"
    edit(SS, "switching a language on keeps the ones that were in use",
         "    fun addEnabledSubtype(prefs: SharedPreferences, newSubtype: InputMethodSubtype) {\n"
         "        val subtype = newSubtype.toSettingsSubtype()\n",
         "    fun addEnabledSubtype(prefs: SharedPreferences, newSubtype: InputMethodSubtype) {\n"
         "        if (enabledSubtypes.isEmpty() && prefs.getString(Settings.PREF_ENABLED_SUBTYPES, Defaults.PREF_ENABLED_SUBTYPES).isNullOrEmpty()) { // eukeyboard\n"
         "            val own = getDefaultEnabledSubtypes().filter { it != newSubtype }\n"
         "            if (own.isNotEmpty()) {\n"
         "                prefs.edit { putString(Settings.PREF_ENABLED_SUBTYPES, createPrefSubtypes(own.map { it.toSettingsSubtype() })) }\n"
         "                enabledSubtypes.addAll(own)\n"
         "            }\n        }\n"
         "        val subtype = newSubtype.toSettingsSubtype()\n")
    SU = J + "latin/utils/SubtypeUtils.kt"
    edit(SU, "the language key's rule is the layer's (EuFit.next): back to the first language, or the plain round",
         "        if (oldCurrentSubtypeHasBeenUsed\n"
         "            && isEnabled(lastActiveSubtype)\n"
         "            && (currentSubtype != lastActiveSubtype)\n"
         "        ) {\n"
         "            switchToSubtype(lastActiveSubtype)\n"
         "            return\n"
         "        }\n"
         "        // switchSubtype is called only for internal switching, so let's just switch to the next subtype\n"
         "        switchToSubtype(richImm.getNextSubtypeInThisIme(true))\n",
         "        // eukeyboard: one rule, tested on the desk\n"
         "        val enabled = SubtypeSettings.getEnabledSubtypes(true)\n"
         "        // the base: the language of the phone if it is switched on, or else the first in the list\n"
         "        val phone = SubtypeSettings.getSystemLocales().firstOrNull()?.language\n"
         f"        val base = if (!{FIT}.EuStart.base) null\n"
         "            else enabled.firstOrNull { it.locale().language == phone } ?: enabled.firstOrNull()\n"
         f"        val next = {FIT}.EuFit.next(enabled, currentSubtype, lastActiveSubtype, oldCurrentSubtypeHasBeenUsed, base)\n"
         "        switchToSubtype(next ?: richImm.getNextSubtypeInThisIme(true))\n")
    PR = J + "settings/screens/PreferencesScreen.kt"
    edit(PR, "how the language key chooses is listed",
         "        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,\n        Settings.PREF_LANGUAGE_SWITCH_KEY,\n",
         f"        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,\n        Settings.PREF_LANGUAGE_SWITCH_KEY,\n        {FIT}.EuStart.PREF_SWITCH, // eukeyboard\n")
    edit(PR, "and is a choice of two",
         "    Setting(context, Settings.PREF_SHOW_EMOJI_KEY, R.string.show_emoji_key) {\n",
         f"    Setting(context, {FIT}.EuStart.PREF_SWITCH, R.string.eu_switch_title) {{ // eukeyboard\n"
         "        ListPreference(\n            it,\n            listOf(\n"
         f"                stringResource(R.string.eu_switch_base) to {FIT}.EuStart.BASE,\n"
         f"                stringResource(R.string.eu_switch_round) to {FIT}.EuStart.ROUND\n"
         f"            ),\n            {FIT}.EuStart.BASE\n        )\n    }},\n"
         "    Setting(context, Settings.PREF_SHOW_EMOJI_KEY, R.string.show_emoji_key) {\n")
    # typing Japanese goes through Mozc and not through HeliBoard's own typing, which is where a language is noted
    # as used: without this the key never went back from a Japanese keyboard
    edit(L, "a language typed in through Mozc counts as used",
         "    private boolean isShowingOptionDialog() {\n",
         "    /** eukeyboard: something was typed in the language in use (the language key then goes back to the one before). */\n"
         "    public void euLanguageUsed() { mSubtypeState.setCurrentSubtypeHasBeenUsed(); }\n\n"
         "    private boolean isShowingOptionDialog() {\n")
    edit(A, "and says so",
         f"        if ({JA}.key(latinIME, connection, primaryCode)) {{ // eukeyboard: composed by Mozc\n",
         f"        if ({JA}.key(latinIME, connection, primaryCode)) {{ // eukeyboard: composed by Mozc\n"
         "            if (primaryCode > 0) latinIME.euLanguageUsed()\n")

    # ── forgetting a wrong word from the strip: a hold, then one press anywhere on that word ──
    # HeliBoard shows a bin on the held word and takes a press on the bin's own 24 dp only; a thumb misses it
    # (Jim, 2026-12-23: "just as important as adding words ... is removing a past typo").
    # a held word can be dragged onto its bin, and a slide along the strip no longer picks a word from the further
    # suggestions (EuStrip.drag)
    edit(S, "a held word says it is held",
         "            wordView.ellipsize = TextUtils.TruncateAt.END\n            val downOk = AtomicBoolean(false)\n            wordView.setOnTouchListener { _, motionEvent ->\n",
         "            wordView.ellipsize = TextUtils.TruncateAt.END\n            val downOk = AtomicBoolean(false)\n"
         f"            {W}.EuStrip.held(wordView, w) // eukeyboard\n"
         "            wordView.setOnTouchListener { _, motionEvent ->\n"
         f"                if ({W}.EuStrip.drag(motionEvent, this, true, {{ removeSuggestion(it) }}, {{}})) return@setOnTouchListener true // eukeyboard\n")
    edit(S, "a held thing without a bin is not dragged",
         "        if (showIcon) {\n            val icon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_BIN, context)!!\n",
         f"        {W}.EuStrip.held(null, 0) // eukeyboard\n"
         "        if (showIcon) {\n            val icon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_BIN, context)!!\n")
    edit(S, "a slide along the strip with a word held goes to the bin, not into the further suggestions",
         "    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {\n        moreSuggestionsView.touchEvent(motionEvent)\n",
         "    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {\n"
         f"        if ({W}.EuStrip.drag(motionEvent, this, false, {{ removeSuggestion(it) }}, {{ dismissMoreSuggestionsPanel() }})) return true // eukeyboard\n"
         "        moreSuggestionsView.touchEvent(motionEvent)\n")
    edit(S, "the bin of a held word is a finger wide and as high as the strip",
         "                    if (0 < x && x < w && 0 < y && y < h) {\n", 
         "                    if (com.eumeter.eukeyboard.words.EuStrip.onBin(wordView, x, w) && 0 < y && y < wordView.height) { // eukeyboard (was the bin's own w and h)\n", count=2)

    # the middle word is forgotten like the side ones (Jim, 2026-12-28): HeliBoard gave no bin to what is being typed
    edit(S, "a hold on the word being typed offers the bin too",
         "            if (type == Dictionary.DICTIONARY_USER_TYPED || type == Dictionary.DICTIONARY_HARDCODED)\n",
         "            if (type == Dictionary.DICTIONARY_HARDCODED) // eukeyboard\n")

    # ── what the keyboard says, it says in the strip, never over the text (layer/.../words/EuStrip.kt) ──
    edit(S, "a line of ours in the strip is seen at once, and the toolbar comes back after it",
         "    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {\n",
         "    /** eukeyboard: the strip is shown and drawn again now, so that a line of ours (Kept, Forgotten) is seen at once. */\n"
         "    fun euNote() {\n"
         f"        if (!{W}.EuStrip.noting()) return\n"
         "        setToolbarVisibility(false)\n"
         f"        {W}.EuStrip.mark(this, suggestionsStrip, wordViews, suggestedWords, if (::listener.isInitialized) listener else null)\n"
         "    }\n\n"
         "    /** eukeyboard: that line is gone: with nothing to suggest, the toolbar's buttons stand there again. */\n"
         "    fun euRest() {\n"
         "        if (suggestedWords.isEmpty && !isExternalSuggestionVisible && Settings.getValues().mAutoShowToolbar) setToolbarVisibility(true)\n"
         "    }\n\n"
         "    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {\n")
    edit(S, "the toolbar does not cover 'Forgotten: word, Undo'",
         "        if (this.suggestedWords.isEmpty && Settings.getValues().mAutoShowToolbar) {\n",
         f"        if (this.suggestedWords.isEmpty && Settings.getValues().mAutoShowToolbar && !{W}.EuStrip.noting()) {{ // eukeyboard\n")
    # HeliBoard shows the toolbar by itself only at the start of a text or a line; an empty strip anywhere is as dead
    edit(L, "the toolbar stands wherever there is nothing to suggest",
         "                    || codePointBeforeCursor == Constants.NOT_A_CODE\n"
         "                    || codePointBeforeCursor == Constants.CODE_ENTER) {\n"
         "                mSuggestionStripView.setToolbarVisibility(true);\n",
         "                    || codePointBeforeCursor == Constants.NOT_A_CODE\n"
         "                    || codePointBeforeCursor == Constants.CODE_ENTER\n"
         f"                    || (neutralSuggestions.isEmpty() && !{W}.EuStrip.noting() && !{JA}.keepsStrip())) {{ // eukeyboard\n"
         "                mSuggestionStripView.setToolbarVisibility(true);\n")

    # ── the emoji page as one list (edits_emoji.py; docs/EUKEYBOARD.md §16) ──
    # loaded by its path: build.sh runs this script with python3 -I, which does not look beside the script
    import importlib.util
    spec = importlib.util.spec_from_file_location("edits_emoji", os.path.join(here, "edits_emoji.py"))
    emoji = importlib.util.module_from_spec(spec); spec.loader.exec_module(emoji)
    emoji.edits(edit, must, read, J, R)

    # ── the mistakes a person often corrects: noted, listed, offered and corrected (edits_mistakes.py; §17, §19) ──
    spec = importlib.util.spec_from_file_location("edits_mistakes", os.path.join(here, "edits_mistakes.py"))
    mistakes = importlib.util.module_from_spec(spec); spec.loader.exec_module(mistakes)
    mistakes.edits(edit, must, read, J, R)

    # ── four plain rules of correcting (edits_typing.py; §27) ──
    spec = importlib.util.spec_from_file_location("edits_typing", os.path.join(here, "edits_typing.py"))
    typing = importlib.util.module_from_spec(spec); spec.loader.exec_module(typing)
    typing.edits(edit, must, J)

    # ── addresses are left alone and offered again; next words learn (edits_address.py; §27.3, §27.4) ──
    spec = importlib.util.spec_from_file_location("edits_address", os.path.join(here, "edits_address.py"))
    address = importlib.util.module_from_spec(spec); spec.loader.exec_module(address)
    address.edits(edit, must, J)

    # ── Undo and Redo keep the strip as it is until something else is used (edits_strip.py; §27) ──
    spec = importlib.util.spec_from_file_location("edits_strip", os.path.join(here, "edits_strip.py"))
    strip = importlib.util.module_from_spec(spec); spec.loader.exec_module(strip)
    strip.edits(edit, must, J)

    # ── the layer's own files, at the path they take in HeliBoard's tree; {{Tone}} is filled in .xml and .kt ──
    laid = 0
    for root, dirs, fs in os.walk(layer):
        dirs.sort()
        for f in sorted(fs):
            if f.endswith((".pyc", ".swp")) or "__pycache__" in root: continue
            rel = os.path.relpath(os.path.join(root, f), layer); dst = os.path.join(src, rel)
            if os.path.exists(dst): stop(f"layer file {rel} would overwrite a HeliBoard file. HeliBoard changed here.")
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            if f.endswith((".xml", ".kt")):
                text = open(os.path.join(root, f), encoding="utf-8").read()

                def tone(m):
                    if m.group(1) not in tones: stop(f"{rel} asks for tone {m.group(1)}, which eu-look does not have.")
                    return tones[m.group(1)]
                open(dst, "w", encoding="utf-8").write(re.sub(r"\{\{(\w+)\}\}", tone, text))
            else:
                shutil.copyfile(os.path.join(root, f), dst)
            laid += 1
    print(f"  · {laid} layer files laid (tones from eu-look: ground #{tones['BackgroundDeep'][2:]}, amber #{tones['AmberGlow'][2:]})")

    # ── the family's plain Kotlin, as source ──
    for f in COMMON_FILES:
        dst = os.path.join(src, "app", "src", "main", "java", "com", "eumeter", "common", f)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        if os.path.exists(dst): stop(f"{f} is already in the tree.")
        shutil.copyfile(os.path.join(COMMON, f), dst)
    print(f"  · eu-common as source: {', '.join(COMMON_FILES)}")

    # ── the swipe engine's source, exactly as its pin has it ──
    eng = os.path.join(src, "app", "src", "main", "jni", "euswipe", "engine")
    tar = tarfile.open(fileobj=io.BytesIO(git(swipe, "archive", SWIPE_PIN, SWIPE_ENGINE, binary=True)))
    n = 0
    for m in tar.getmembers():
        if not m.isfile(): continue
        relm = os.path.relpath(m.name, SWIPE_ENGINE)
        if relm.startswith("..") or os.path.isabs(relm): stop(f"the swipe engine's archive holds {m.name}.")
        dst = os.path.join(eng, relm); os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, "wb").write(tar.extractfile(m).read()); n += 1
    for need in ("src/swipe_engine.cpp", "include/swipekb/swipe_engine.hpp", "LICENSE", "FUTO-SWIPE-DATA-LICENSE.txt"):
        if not os.path.isfile(os.path.join(eng, need)): stop(f"the swipe engine at its pin lacks {need}.")
    # the licences travel with the app (MIT asks for its notice with every copy; the model's data licence with the model)
    notices = os.path.join(src, "app", "src", "main", "assets", "euswipe")
    os.makedirs(notices, exist_ok=True)
    open(os.path.join(notices, "LICENSE-swipe-engine.txt"), "w", encoding="utf-8").write(
        git(swipe, "show", f"{SWIPE_PIN}:LICENSE", capture=True) + "\n\n" + open(os.path.join(eng, "LICENSE"), encoding="utf-8").read())
    shutil.copyfile(os.path.join(eng, "FUTO-SWIPE-DATA-LICENSE.txt"), os.path.join(notices, "FUTO-SWIPE-DATA-LICENSE.txt"))
    model = os.path.join(model_dir, "swipe-model.bin")
    if os.path.isfile(model):
        if hashlib.sha256(open(model, "rb").read()).hexdigest() != MODEL_SHA256:
            stop(f"{model} is not the pinned swipe model (its SHA-256 differs). Remove it, or run eukeyboard/fetch.sh --model.")
        shutil.copyfile(model, os.path.join(notices, "swipe-model.bin"))
        print(f"  · swipe engine laid ({n} files at {SWIPE_PIN[:10]}) WITH its model")
    else:
        print(f"  · swipe engine laid ({n} files at {SWIPE_PIN[:10]}), NO MODEL: this build swipes by shape alone (eukeyboard/fetch.sh --model)")

    # ── the names emoji are searched by, with their notice: both files or neither ──
    emoji_dir = os.environ.get("EUKEYBOARD_EMOJI_DICT", os.path.join(beside, "eukeyboard-emoji-dict"))
    have = [f for f in EMOJI_SHA256 if os.path.isfile(os.path.join(emoji_dir, f))]
    if have and len(have) != len(EMOJI_SHA256):
        stop(f"{emoji_dir} holds {have} and not the other emoji dictionary. Run eukeyboard/fetch.sh --emoji, or remove it.")
    if have:
        for f, want in EMOJI_SHA256.items():
            if hashlib.sha256(open(os.path.join(emoji_dir, f), "rb").read()).hexdigest() != want:
                stop(f"{os.path.join(emoji_dir, f)} is not the pinned file (its SHA-256 differs). Remove it, or run eukeyboard/fetch.sh --emoji.")
            if os.path.exists(os.path.join(src, "app", "src", "main", "assets", "dicts", f)):
                stop(f"HeliBoard now carries its own {f}. Read docs/EUKEYBOARD.md §22 before laying ours over it.")
            shutil.copyfile(os.path.join(emoji_dir, f), os.path.join(src, "app", "src", "main", "assets", "dicts", f))
        ea = os.path.join(src, "app", "src", "main", "assets", "euemoji")
        os.makedirs(ea, exist_ok=True)
        shutil.copyfile(os.path.join(here, "emoji", "LICENSE-emoji-names.txt"), os.path.join(ea, "LICENSE-emoji-names.txt"))
        print("  · emoji names laid (English, French) with their notice: emoji can be searched")
    else:
        print("  · NO emoji names: this build has no emoji search (eukeyboard/fetch.sh --emoji)")

    # ── the French dictionary with next-word data, in place of HeliBoard's of 2014, with its notice ──
    fr = os.path.join(os.environ.get("EUKEYBOARD_FRENCH_DICT", os.path.join(beside, "eukeyboard-fr-dict")), "main_fr__experimental.dict")
    fr_asset = os.path.join(src, "app", "src", "main", "assets", "dicts", "main_fr.dict")
    if os.path.isfile(fr):
        if hashlib.sha256(open(fr, "rb").read()).hexdigest() != FRENCH_SHA256:
            stop(f"{fr} is not the pinned file (its SHA-256 differs). Remove it, or run eukeyboard/fetch.sh --french.")
        if not os.path.isfile(fr_asset) or os.path.getsize(fr_asset) > 2_000_000:
            stop("HeliBoard's own main_fr.dict is gone or is no longer the small one of 2014. Read docs/EUKEYBOARD.md §23 before laying ours over it.")
        shutil.copyfile(fr, fr_asset)
        fa = os.path.join(src, "app", "src", "main", "assets", "eufrench")
        os.makedirs(fa, exist_ok=True)
        shutil.copyfile(os.path.join(here, "french", "NOTICE-french-dictionary.txt"), os.path.join(fa, "NOTICE-french-dictionary.txt"))
        print("  · French dictionary with next-word data laid in place of HeliBoard's, with its notice")
    else:
        print("  · HeliBoard's own French dictionary (2014): French offers no next word from it (eukeyboard/fetch.sh --french)")

    # ── Mozc's library, its dictionary and their licences, when mozc-build.sh made them from the pinned commit ──
    # Laid whole or not at all: a build with the library and no dictionary, or either without its licence, stops.
    pin_file = os.path.join(mozc_out, "PIN")
    if os.path.isfile(pin_file):
        if open(pin_file, encoding="utf-8").read().strip() != MOZC_PIN:
            stop(f"{mozc_out} was built from another commit of Mozc than the pinned {MOZC_PIN[:10]}. Run eukeyboard/android/mozc-build.sh again.")
        kinds = MOZC_KINDS_RELEASE if release else MOZC_KINDS_ALL
        need = [os.path.join("libs", k, "libmozc.so") for k in kinds] + ["mozc.data"] + [os.path.join("licences", f) for f in MOZC_LICENCES]
        lacks = [n for n in need if not os.path.isfile(os.path.join(mozc_out, n)) or os.path.getsize(os.path.join(mozc_out, n)) == 0]
        if lacks: stop(f"{mozc_out} lacks {', '.join(lacks)}. Run eukeyboard/android/mozc-build.sh again.")
        for k in kinds:
            dst = os.path.join(src, "app", "src", "main", "jniLibs", k); os.makedirs(dst, exist_ok=True)
            shutil.copyfile(os.path.join(mozc_out, "libs", k, "libmozc.so"), os.path.join(dst, "libmozc.so"))
        ma = os.path.join(src, "app", "src", "main", "assets", "mozc"); os.makedirs(ma, exist_ok=True)
        shutil.copyfile(os.path.join(mozc_out, "mozc.data"), os.path.join(ma, "mozc.data"))
        for f in MOZC_LICENCES: shutil.copyfile(os.path.join(mozc_out, "licences", f), os.path.join(ma, f))
        credits = plain_text(open(os.path.join(mozc_out, "licences", "mozc-credits.html"), encoding="utf-8").read())
        if len(credits) < 2000: stop("Mozc's credits came out nearly empty as plain text. Mozc changed here.")
        open(os.path.join(ma, "CREDITS-mozc.txt"), "w", encoding="utf-8").write(credits)
        print(f"  · Mozc laid ({MOZC_PIN[:10]}): its library for {', '.join(kinds)}, its dictionary, three licences")
    elif release:
        stop(f"a release carries Japanese: no Mozc at {mozc_out}. Run eukeyboard/fetch.sh --mozc, then eukeyboard/android/mozc-build.sh (docs/EUKEYBOARD.md §10).")
    else:
        print(f"  · NO MOZC at {mozc_out}: this build has the Japanese keyboards without conversion (eukeyboard/android/mozc-build.sh)")

    # ── the mark: Q1, chosen by Jim 2026-12-22 (eukeyboard/CLAUDE.md); the pictures are made by make_icon.py ──
    mark = open(os.path.join(here, "..", "art", MARK), encoding="utf-8").read()
    for rel in ("drawable/ic_launcher_foreground.xml", "drawable-v24/ic_launcher_background.xml"):
        if not os.path.isfile(os.path.join(src, R + rel)): stop(f"{rel} is gone. HeliBoard changed here.")
    write(R + "drawable/ic_launcher_foreground.xml", mark)
    write(R + "drawable-v24/ic_launcher_background.xml",
          '<?xml version="1.0" encoding="utf-8"?>\n<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n'
          '    <solid android:color="#0D0A08" />\n</shape>\n')
    for which in ("ic_launcher.xml", "ic_launcher_round.xml"):
        edit(R + "mipmap-anydpi-v26/" + which, f"{which}: no one-colour version of the mark (none is drawn)",
             '    <monochrome android:drawable="@drawable/ic_launcher_foreground"/>\n', "")
    pics = 0
    for d in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
        for which in ("ic_launcher.png", "ic_launcher_round.png"):
            dst = os.path.join(src, R + f"mipmap-{d}", which); ours = os.path.join(here, "icon", f"{d}-{which}")
            if not os.path.isfile(dst): stop(f"mipmap-{d}/{which} is gone. HeliBoard changed here.")
            if not os.path.isfile(ours): stop(f"no {ours}: run eukeyboard/android/make_icon.py")
            shutil.copyfile(ours, dst); pics += 1
    left = [os.path.join(r, f) for r, _, fs in os.walk(os.path.join(src, "app", "src", "main", "res")) for f in fs
            if "launcher" in f and not f.startswith("ic_launcher")]
    if left: stop(f"a launcher picture the layer does not know: {left}. HeliBoard changed here.")
    print(f"  · the mark ({MARK}) as the launcher icon, {pics} pictures")

    # ── last: what must never ship ──
    must(M, "no INTERNET", "android.permission.INTERNET", present=False)
    must(M, "no Contacts", "READ_CONTACTS", present=False)
    for rel in ("app/src/main/jni/euswipe/jni_euswipe.cpp", J.replace("helium314/keyboard/", "com/eumeter/eukeyboard/swipe/EuSwipe.kt"),
                J.replace("helium314/keyboard/", "com/eumeter/eukeyboard/japanese/EuJapanese.kt"),
                "app/src/main/java/com/google/android/apps/inputmethod/libs/mozc/session/MozcJni.java",
                "app/src/main/assets/layouts/main/japanese_12.json"):
        if not os.path.isfile(os.path.join(src, rel)): stop(f"{rel} was not laid.")
    print("eukeyboard layer laid.")


if __name__ == "__main__":
    a = [x for x in sys.argv[1:] if not x.startswith("-")]
    main(a[0] if a else os.environ.get("EUKEYBOARD_HELIBOARD", os.path.join(beside, "eukeyboard-heliboard")),
         os.environ.get("EUKEYBOARD_SWIPE", os.path.join(beside, "eukeyboard-swipe")),
         os.environ.get("EUKEYBOARD_SWIPE_MODEL", os.path.join(beside, "eukeyboard-swipe-model")),
         os.environ.get("EUKEYBOARD_MOZC_OUT", os.path.join(beside, "eukeyboard-mozc-out")),
         bool(os.environ.get("EUKEYBOARD_RELEASE")))
