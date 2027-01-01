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
  - sign-in with Google / Microsoft / Yahoo… through eumail's OWN OAuth clients
    (oauth-clients.properties; MAIL-1): a provider with none is left out, so setup asks
    for a password instead of failing at the provider with redirect_uri_mismatch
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
  - the app module's manifest: the provider, the link activity, the seam permission,
    the return address of each eumail OAuth client whose scheme is not the app id
  - the app's Koin module: its OAuth list goes through EumailOAuthConfigurationFactory
  - a gear at the top right of the mail list that opens Settings (MAIL-13; the
    family's apps keep theirs there; Thunderbird's own stays at the drawer's foot)
  - the app module's dependencies: the five modules the provider reads through
  - defaults (one value each, all still settings): dark theme, usage data off, swipe right archives
  - release signing: left to build.sh (the family's key), never Thunderbird's
  - the Compose screens' logo (welcome, account setup's header): the one
    art file bolt_thunderbird_logo.xml is replaced whole by the mark
    (Compose resources are not Android resources: no overlay can win)
  - every delete can be undone (EumailDeleteUndo / EumailDeleteSnackbar, layer files in legacy/core and
    legacy/ui/legacy): MessagingController hands its two background deletes to the undo (2 x 7 lines),
    MessageHomeActivity attaches "Deleted · Undo" (1 line)
  - undo send and send later (same hold, EumailSendLater + its alarm receiver, compose's "Send later" menu,
    the mail list's "Scheduled" menu; layer files): MessagingController 3 small edits (pause the Outbox while a
    mail is written, hold/schedule it, the send pass skips held/scheduled mails), MessageCompose 3 lines, the
    manifest's receiver; the layer's texts in en, de, fr, ja
  - push (new mail at once) on for a new IMAP account's Inbox (1 line); push with no standing notification
    (2026-12-20; EumailPush, layer file: PushService loses its startForeground, PushServiceManager starts an
    ordinary service, its channel goes; looked at again by PushController / BaseActivity / MailSyncWorker, 1 to 5 lines each); the drawer's line "how new mail arrives" + its choices (EumailCheckLine, layer file;
    1 line in DrawerContent)
  - a mail in another language is translated on the phone (docs/EUMAIL.md §14): layer files EumailTranslateLine
    (the line above the mail, the setting), EumailTranslateEngine (Mozilla's Bergamot in a web view no window
    holds), EumailTranslateCore (Mozilla's lists, the size + SHA-256 check), EumailZstd (unpacks the files), the
    engine's page (layer/assets/eumail-translate/, with Mozilla's bergamot-translator.js, MPL-2.0, its arithmetic
    for web views, gemm.js, and the language teller CLD2, Apache-2.0; §28); "Translate" in a mail's menu (menu xml
    and MessageViewFragment, 1 line each); the texts in
    en, de, fr, ja; MessageContainerView 2 lines (where a mail's text is shown; where it is redrawn),
    GeneralSettingsFragment 1 line (the setting)
  - the quoted mail at a mail's end starts closed behind "Show quoted text" (2026-12-22, docs/EUMAIL.md §22): layer
    files EumailQuoteFoldCore (legacy/core: the rules, plain Kotlin + jsoup) and EumailQuoteFold (the words, the
    setting); the texts in en, de, fr, ja; MessageContainerView 1 line changed (the page shown),
    GeneralSettingsFragment 1 line (the setting)
  - round of 2026-12-08 (docs/EUMAIL.md §17), "3g"…"3i":
    never a lone Outbox without a word: EumailSignIn (legacy/core) keeps what the server said, EumailSignInNotice
    (legacy/ui/legacy, + its layout and texts) says it under the top bar with Check password / Try again;
    MessagingController 5 lines (one each: nothing to sign in with, folder list failed, fetched, a sync failed,
    a sign-in worked). EumailSignInFacts (mail/common, plain Kotlin): which providers want an app password.
    EumailAppPasswordHint (feature/account/server/settings): the line under a password field; IncomingFormItems
    and OutgoingFormItems 1 line each, account setup's password step 4 lines.
    Reply and Reply all side by side (EumailReplyButtons): MessageHeader.java 2 lines, MessageViewFragment 1
    line changed (the header's Reply replies at once). Drafts' count plain and muted (EumailQuietBadge):
    FolderListItem 1 line. "How new mail arrives" also names notifications off and battery saving
    (EumailCheckLine, layer file only).
  - signing in is plain before anyone picks a way (2026-12-20; §17.4): EumailBeforeAddress (in EumailAppPasswordHint),
    EumailImportSignIn (legacy/core), EumailImportNotes (feature/settings/import), texts; OnboardingNavHost 1 line,
    AccountAutoDiscoveryContent 4, SettingsImporter 1, PasswordPromptDialogFragment 1, SettingsImportFragment 1,
    its layout 1 text.
  - spam is not unread mail, and an account never wears amber (Jim, 2026-12-23; §24): EumailAsideCore,
    EumailAccountColours (mail/common, plain Kotlin: the colours a NEW account is offered), EumailAsideCounts
    (legacy/core), `account_colors` over the theme library's; DefaultMessageCountsProvider 1 line. Since 2026-12-28
    nothing moves or redraws an account's colour (Jim: "just leave the colours where they are").
  - To/Cc/Bcc suggest the people of the mails, not only the phone's contacts (Jim, 2026-12-17; §13): EumailPeople,
    EumailPeopleCore; RecipientLoader 1 line.
  - every account's Starred, Drafts, Sent, Archive, Spam and Trash together under the Unified Account (Jim,
    2026-12-27; §25): EumailUnified (feature/search/impl-legacy, plain Kotlin), EumailUnifiedFolders (the drawer),
    EumailUnifiedList (legacy/ui/legacy), texts; NavigationDrawerModule 2 changed, FolderListItem 3 changed + 1,
    MessageListLoader 1 changed, MessageListFragment and LegacyMessageListFragment 2 changed + 1 each,
    MessageHomeActivity 1.
  - one search of every account, kept beside the screens (Jim, 2027-01-01; docs/EUMAIL.md §27): EumailFound,
    EumailFind, EumailImapAsk, EumailKept; RealImapFolder +1, RealImapStore 4, ImapSync 1 changed,
    MessagingController 2 changed, LocalMessageLoader +1, MessageViewContainerFragment +1, MessageHomeActivity +1,
    MessageListLoader +3; RealImapConnection 5 changed + 3 (times, §29; waits, §30); DefaultGlobalCssStyleProvider +1, MessageWebView +6.
  - the tones follow the day and the seasons (eu-look EuTide; docs/EUMAIL.md §18): tide() below. Layer files
    EumailTide (theme library), EumailTones + generated overlays (legacy/ui/base), EumailTonesSetting + texts;
    SelectThemeColorScheme, legacy/ui/base's build file, BaseActivity, MessageViewFragment, MessageCompose,
    GeneralSettingsFragment 1 line each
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
    "settings_ui_telemetry_description",      # Mozilla's data collection is about Thunderbird (off by default in eumail since 2026-11-23: "usage data off by default")
    "onboarding_welcome_developed_by",        # "Developed by … MZLA Technologies …": who made it
    "migration_qrcode_scanning_instructions", # the QR code comes from Thunderbird Desktop, truly
}
# …and texts whose names start so: bringing accounts over from Thunderbird on the desktop.
KEEP_PREFIXES = ("onboarding_migration_thunderbird_",)
# Whole modules whose texts speak of Thunderbird itself and stay true: donating to the
# Thunderbird project (its funding screens), and the component catalogue (a developer tool).
KEEP_MODULES = ("feature/funding/", "components/ui/catalog/")
_STRING = re.compile(r'<!--.*?-->|(<string\s+name="([^"]+)"[^>]*>)(.*?)(</string>)', re.S)


def family_code():
    """The family's one version number (gradle/eu-version.properties; docs/EUINSTALLER.md, "One number")."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "gradle", "eu-version.properties")
    m = re.search(r"^code=(\d+)$", open(path, encoding="utf-8").read(), re.M)
    if not m: sys.exit(f"no code= line in {path}")
    return int(m.group(1))


def main(src):
    if not os.path.isdir(os.path.join(src, APP)):
        sys.exit(f"no Thunderbird for Android source at {src} (see eumail/CLAUDE.md)")
    # 1 · back to exactly what upstream shipped, for everything the layer touches
    subprocess.run(["git", "-C", src, "checkout", "--", "."], check=True)
    subprocess.run(["git", "-C", src, "clean", "-fdq", "--", f"{APP}/src", *LAID_ELSEWHERE, *LAID_BEFORE], check=True)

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


    def number(rel, name, pattern):
        """The one versionCode line of `rel` (whatever number upstream has there today) takes the family's number."""
        path = os.path.join(src, rel); text = open(path, encoding="utf-8").read()
        found = re.findall(pattern, text, re.M)
        if len(found) != 1: sys.exit(f"edit '{name}': expected one versionCode line in {rel}, found {len(found)}. Upstream moved it; mend this edit.")
        open(path, "w", encoding="utf-8").write(re.sub(pattern, lambda m: m.group(1) + str(family_code()), text, flags=re.M))

    gradle = f"{APP}/build.gradle.kts"
    # the app's line under the mark as it opens (scripts/family_splash.py; Jim, 2026-11-26)
    overlay(f"{APP}/src/main/res/drawable-xxhdpi/splash_branding.png", source=os.path.join(os.path.dirname(os.path.abspath(__file__)), "layer", "splash", "splash_branding.png"))
    edit(f"{APP}/src/main/res/values/themes.xml", "the line under the mark as it opens",
         '    <style name="Theme.Thunderbird.Startup" parent="Theme2.Main.Startup" />\n',
         '    <style name="Theme.Thunderbird.Startup" parent="Theme2.Main.Startup">\n'
         '        <item name="android:windowSplashScreenBrandingImage">@drawable/splash_branding</item>\n    </style>\n')
    # THE OPENING SCREEN IS ALWAYS DARK (Jim, 2026-12-23; docs/FAMILY_UI.md §19). PATCH, the same style. Thunderbird's
    # opening theme is its dark one only before Android 9; from there on it follows the phone (values-v28 makes
    # Theme2.Main.Startup the day-and-night theme), so a phone in light mode opened eumail pale. Here it is their dark
    # theme on every Android, on the family's dark ground, the bars' icons light. Each screen still sets the theme
    # the person chose as it is made (BaseActivity), so nothing in the app changes: only what shows before it.
    edit(f"{APP}/src/main/res/values/themes.xml", "the opening screen is always dark",
         '    <style name="Theme.Thunderbird.Startup" parent="Theme2.Main.Startup">\n',
         '    <style name="Theme.Thunderbird.Startup" parent="Theme2.Main.Dark">\n'
         f'        <item name="android:windowBackground">{GROUND}</item>\n'
         f'        <item name="android:windowSplashScreenBackground">{GROUND}</item>\n'
         '        <item name="android:windowLightStatusBar">false</item>\n'
         '        <item name="android:windowLightNavigationBar">false</item>\n')
    # 2 · identity
    edit(gradle, "app id", 'applicationId = "net.thunderbird.android"', f'applicationId = "{APP_ID}"')
    # The family's one version number in place of Thunderbird's own count (34 at 25.0), so every app of the family
    # rises together with each release. The name stays Thunderbird's (25.0): it says which Thunderbird this is.
    number(gradle, "the family's version number", r"^(\s*versionCode = )\d+$")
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
    for f in ("EumailFamilyProvider.kt", "EumailLinkActivity.kt", "EumailOAuthConfigurationFactory.kt"):
        overlay(f"{kt}/{f}", source=os.path.join(layer, "kotlin", f))
    clients = oauth_clients()
    overlay(f"{kt}/EumailOAuthClients.kt", oauth_clients_kt(clients))
    edit(f"{APP}/src/main/kotlin/net/thunderbird/android/ThunderbirdKoinModule.kt", "eumail's own OAuth clients",
         "    single<OAuthConfigurationFactory> { TbOAuthConfigurationFactory() }\n",
         "    // eumail: its own OAuth clients (layer/kotlin/EumailOAuthConfigurationFactory.kt)\n"
         "    single<OAuthConfigurationFactory> {\n"
         "        net.thunderbird.android.eumail.EumailOAuthConfigurationFactory(TbOAuthConfigurationFactory(), get())\n"
         "    }\n")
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
         "        <!-- eumail: send later's alarm, and setting it again after the phone restarts (EumailSendLater) -->\n"
         "        <receiver\n"
         "            android:name=\"com.fsck.k9.controller.EumailSendLaterReceiver\"\n"
         "            android:exported=\"false\">\n"
         "            <intent-filter>\n"
         "                <action android:name=\"android.intent.action.BOOT_COMPLETED\" />\n"
         "                <action android:name=\"android.intent.action.MY_PACKAGE_REPLACED\" />\n"
         "            </intent-filter>\n"
         "        </receiver>\n"
         + redirect_filters(clients) +
         "    </application>")

    # 3b · the gear at the top right (MAIL-13): one menu item the main screen adds, opening Settings
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageHomeActivity.kt", "the gear at the top right",
         "        initializeActionBar()\n"
         "        initializeDrawer()\n",
         "        initializeActionBar()\n"
         "        initializeDrawer()\n"
         "        // eumail: a gear at the top right, as in the family's other apps (opens Settings)\n"
         "        addMenuProvider(\n"
         "            object : androidx.core.view.MenuProvider {\n"
         "                override fun onCreateMenu(menu: android.view.Menu, menuInflater: android.view.MenuInflater) {\n"
         "                    menu.add(android.view.Menu.NONE, 0x0E0E0001, 1000, R.string.prefs_title)\n"
         "                        .setIcon(Icons.Outlined.Settings)\n"
         "                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)\n"
         "                }\n"
         "                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {\n"
         "                    if (menuItem.itemId != 0x0E0E0001) return false\n"
         "                    SettingsActivity.launch(this@MessageHomeActivity)\n"
         "                    return true\n"
         "                }\n"
         "            },\n"
         "        )\n")

    # 3c · defaults most people want (Jim, 2026-11-23; docs/EUMAIL.md §10.18). One value each;
    #      every one stays a setting the person can change.
    # Dark by default ("always dark… light only as a choice"): Settings › Display › Theme still
    # offers Light and "Follow system". A mail keeps its own colours (fixed message theme, upstream's).
    edit("core/preference/api/src/commonMain/kotlin/net/thunderbird/core/preference/display/coreSettings/DisplayCoreSettings.kt",
         "dark by default",
         "val DISPLAY_SETTINGS_DEFAULT_APP_THEME = AppTheme.FOLLOW_SYSTEM",
         "val DISPLAY_SETTINGS_DEFAULT_APP_THEME = AppTheme.DARK // eumail: dark by default")
    # Nothing is reported to Thunderbird's makers unless the person turns it on (stage M1;
    # upstream asks nothing at first run and starts with it on: issue #8199).
    edit("legacy/core/src/main/java/com/fsck/k9/K9.kt", "usage data off by default",
         'isTelemetryEnabled = storage.getBoolean("enableTelemetry", true)',
         'isTelemetryEnabled = storage.getBoolean("enableTelemetry", false) // eumail: off unless turned on')
    # Swiping a mail to the right archives it, as in the Gmail app (upstream: select it). A POP3
    # account or one with no archive folder gets upstream's own "set up an archive folder" in its place.
    edit("core/preference/api/src/commonMain/kotlin/net/thunderbird/core/preference/interaction/InteractionSettings.kt",
         "swipe right archives",
         "    rightAction = SwipeAction.ToggleSelection,\n",
         "    rightAction = SwipeAction.Archive, // eumail: as in the Gmail app\n")

    # 3d · every delete can be undone (Jim, 2026-11-23: "delete should absolutely have an undo"; docs/EUMAIL.md §10.21).
    #      Upstream hides a deleted mail at once and does the real delete in the background; the patch hands that
    #      background step to EumailDeleteUndo (layer file), which runs it after 10 s, when the mail screen goes
    #      away, or when the next delete starts. Undo = show the mails again: nothing was changed yet.
    #      Covers the list's Delete, multi-select Delete, a swipe set to Delete, and the message view's Delete
    #      (all of them end in these two methods). With no mail screen open (a notification's Delete) it is upstream's.
    for f in ("EumailDeleteUndo.kt",):
        overlay(f"legacy/core/src/main/java/com/fsck/k9/controller/{f}", source=os.path.join(layer, "kotlin", f))
    overlay("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailDeleteSnackbar.kt",
            source=os.path.join(layer, "kotlin", "EumailDeleteSnackbar.kt"))
    for values in LAYER_VALUES:  # English + the family's languages (de, fr, ja)
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_undo_strings.xml",
                source=os.path.join(layer, "res-ui", values, "eumail_undo_strings.xml"))
    mc = "legacy/core/src/main/java/com/fsck/k9/controller/MessagingController.java"
    for kind, call in (("Threads", "deleteThreadsSynchronous(account, messageFolder.getDatabaseId(), accountMessages, false)"),
                       ("Messages", "deleteMessagesSynchronous(account, messageFolder.getDatabaseId(), accountMessages, skipTrashFolder)")):
        edit(mc, f"delete{kind} waits for its undo",
             "            suppressMessages(account, accountMessages);\n"
             f"            putBackground(\"delete{kind}\", null, () ->\n"
             f"                {call}\n"
             "            );\n",
             "            suppressMessages(account, accountMessages);\n"
             "            // eumail: the real delete waits for its undo (EumailDeleteUndo); Undo shows the mails again\n"
             "            EumailDeleteUndo.hold(account.getUuid(), accountMessages.size(),\n"
             f"                () -> putBackground(\"delete{kind}\", null, () ->\n"
             f"                    {call}\n"
             "                ),\n"
             "                () -> unsuppressMessages(account, accountMessages)\n"
             "            );\n")
    # Undo send (§10.21): the same hold around the Outbox send. The mail is written to the Outbox first (upstream),
    # only the sending waits; Undo moves it to Drafts (upstream's own "Move to Drafts") and reopens it in compose.
    edit(mc, "a sent mail waits for its undo",
         "            outboxStateRepository.initializeOutboxState(messageId);\n\n"
         "            sendPendingMessages(account, listener);\n",
         "            outboxStateRepository.initializeOutboxState(messageId);\n\n"
         "            // eumail: the mail stays in the Outbox for its undo (EumailDeleteUndo.holdSend), then is sent\n"
         "            if (!EumailDeleteUndo.holdSend(this, account, outboxFolderId, messageId, message, listener)) {\n"
         "                sendPendingMessages(account, listener);\n"
         "            }\n")
    edit(mc, "the Outbox waits while a mail is written",
         "            message.setFlag(Flag.SEEN, true);\n\n"
         "            MessageStore messageStore = messageStoreManager.getMessageStore(account);\n"
         "            SaveMessageData messageData",
         "            message.setFlag(Flag.SEEN, true);\n"
         "            EumailDeleteUndo.pauseOutbox(account.getUuid()); // eumail: until its hold is registered (max 5 s)\n\n"
         "            MessageStore messageStore = messageStoreManager.getMessageStore(account);\n"
         "            SaveMessageData messageData")
    edit(mc, "the send pass skips a held mail",
         "                    long messageId = message.getDatabaseId();\n"
         "                    OutboxState outboxState = outboxStateRepository.getOutboxState(messageId);\n",
         "                    long messageId = message.getDatabaseId();\n"
         "                    // eumail: a mail waiting for its undo or its send-later time is not sent yet\n"
         "                    if (EumailDeleteUndo.isSendHeld(account.getUuid(), messageId)\n"
         "                        || EumailSendLater.isScheduled(account.getUuid(), message.getUid())) continue;\n"
         "                    OutboxState outboxState = outboxStateRepository.getOutboxState(messageId);\n")
    edit(mc, "a mail that waited is dated when it goes",
         "                    localFolder.fetch(Collections.singletonList(message), fp, null);\n"
         "                    try {\n"
         "                        if (message.getHeader(K9.IDENTITY_HEADER).length > 0",
         "                    localFolder.fetch(Collections.singletonList(message), fp, null);\n"
         "                    try {\n"
         "                        EumailSendLater.freshDate(account.getUuid(), message); // eumail: send later\n"
         "                        if (message.getHeader(K9.IDENTITY_HEADER).length > 0")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageHomeActivity.kt", "the mail screen shows the undo",
         "        super.onCreate(savedInstanceState)\n\n"
         "        featureFlagProvider.provide(GeneratedFeatureFlagKey.DISABLE_FONT_SIZE_CONFIG)\n",
         "        super.onCreate(savedInstanceState)\n"
         "        EumailDeleteSnackbar.attach(this) // eumail: \"Deleted · Undo\" (layer file)\n\n"
         "        featureFlagProvider.provide(GeneratedFeatureFlagKey.DISABLE_FONT_SIZE_CONFIG)\n")

    # Send later (§10.21): compose's menu "Send later" (EumailComposeSendLater), the time kept beside the Outbox
    # mail (EumailSendLater) and an alarm (EumailSendLaterReceiver, in the manifest edit above), the list in the
    # mail list's menu "Scheduled" (EumailScheduledMenu, attached with the undo bar).
    overlay("legacy/core/src/main/java/com/fsck/k9/controller/EumailSendLater.kt",
            source=os.path.join(layer, "kotlin", "EumailSendLater.kt"))
    for f in ("EumailComposeSendLater.kt", "EumailScheduledMenu.kt"):
        overlay(f"legacy/ui/legacy/src/main/java/com/fsck/k9/activity/{f}", source=os.path.join(layer, "kotlin", f))
    # Search and the people of the mails (§19, Jim 2026-12-20): who one writes to is learnt from the headers on the
    # account's own server, suggested from the first letter; the search box shows people and mails as one types.
    overlay("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailSearchPanel.kt", source=os.path.join(layer, "kotlin", "EumailSearchPanel.kt"))
    overlay("backend/api/src/main/java/com/fsck/k9/backend/api/EumailHeader.kt", source=os.path.join(layer, "kotlin", "EumailHeader.kt"))
    overlay("backend/imap/src/main/java/com/fsck/k9/backend/imap/EumailHeaders.kt", source=os.path.join(layer, "kotlin", "EumailHeaders.kt"))
    for values in LAYER_VALUES:
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_search_strings.xml", source=os.path.join(layer, "res-ui", values, "eumail_search_strings.xml"))
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_times_strings.xml", source=os.path.join(layer, "res-ui", values, "eumail_times_strings.xml"))
    edit("backend/api/src/main/java/com/fsck/k9/backend/api/Backend.kt", "a backend can read headers",
         "    fun createPusher(callback: BackendPusherCallback): BackendPusher\n",
         "    fun createPusher(callback: BackendPusherCallback): BackendPusher\n\n"
         "    /** eumail: the newest mails' headers; nothing is stored (EumailHeaders). */\n"
         "    fun eumailHeaders(folderServerId: String, newest: Int): List<EumailHeader> = emptyList()\n\n"
         "    /** eumail: every mail the server finds: the newest few are handed over at once, the numbers of the rest come back (EumailHeaders.find). */\n"
         "    fun eumailFind(folderServerId: String, question: EumailQuestion, text: Boolean, had: Set<String>, live: () -> Boolean, got: (List<EumailHeader>) -> Unit): List<String> = emptyList()\n\n"
         "    /** eumail: the headers of the first [most] of these mails, in pieces ([dated]: put by date first); those left over come back in order. */\n"
         "    fun eumailRead(folderServerId: String, uids: List<String>, most: Int, dated: Boolean, live: () -> Boolean, got: (List<EumailHeader>) -> Unit): List<String> = uids\n\n"
         "    /** eumail: this mail is put on the phone whole. */\n"
         "    fun eumailWhole(folderServerId: String, uid: String) = Unit\n\n"
         "    /** eumail: these mails are put on the phone as a folder's list has them, and stay while the search does (EumailKept). */\n"
         "    fun eumailKeep(folderServerId: String, uids: List<String>) = Unit\n\n"
         "    fun eumailHold(folderServerId: String, uids: List<String>) = Unit\n")
    edit("backend/imap/src/main/java/com/fsck/k9/backend/imap/ImapBackend.kt", "IMAP does",
         "    override fun refreshFolderList(): FolderPathDelimiter? {\n",
         "    // eumail (layer file EumailHeaders)\n"
         "    private val eumailStorage = backendStorage\n"
         "    override fun eumailHeaders(folderServerId: String, newest: Int) = EumailHeaders.read(imapStore, folderServerId, newest)\n"
         "    override fun eumailFind(folderServerId: String, question: com.fsck.k9.backend.api.EumailQuestion, text: Boolean, had: Set<String>, live: () -> Boolean, got: (List<com.fsck.k9.backend.api.EumailHeader>) -> Unit) =\n"
         "        EumailHeaders.find(imapStore, folderServerId, question, text, had, live, got)\n"
         "    override fun eumailRead(folderServerId: String, uids: List<String>, most: Int, dated: Boolean, live: () -> Boolean, got: (List<com.fsck.k9.backend.api.EumailHeader>) -> Unit) = EumailHeaders.read(imapStore, folderServerId, uids, most, dated, live, got)\n"
         "    override fun eumailWhole(folderServerId: String, uid: String) = EumailHeaders.whole(imapStore, eumailStorage, folderServerId, uid)\n"
         "    override fun eumailHold(folderServerId: String, uids: List<String>) = com.fsck.k9.backend.api.EumailKept.hold(accountName, folderServerId, uids)\n"
         "    override fun eumailKeep(folderServerId: String, uids: List<String>) { eumailHold(folderServerId, uids); EumailHeaders.keep(imapStore, eumailStorage, folderServerId, uids) }\n\n"
         "    override fun refreshFolderList(): FolderPathDelimiter? {\n")
    for f in ("MessageListFragment.kt", "LegacyMessageListFragment.kt"):
        ml = f"legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/{f}"
        edit(ml, "Enter keeps what search found",
             "                override fun onQueryTextSubmit(query: String): Boolean {\n",
             "                override fun onQueryTextSubmit(query: String): Boolean {\n"
             "                    if (com.fsck.k9.activity.EumailSearchPanel.submitted(searchView)) return true // eumail (layer file)\n")
        edit(ml, "search shows what it finds",
             "        this.searchView = searchView\n",
             "        this.searchView = searchView\n"
             "        com.fsck.k9.activity.EumailSearchPanel.attach(searchView) // eumail (layer file)\n")
    # the search itself (§27, Jim 2027-01-01: "unusably slow", "missed several", "gave up when I switched"): layer files
    # EumailFound (the search and all it found, kept beside the screens), EumailFind (every account's server at the same
    # time), EumailImapAsk (what an IMAP server is asked), EumailKept (found mails a check leaves on the phone).
    for to, f in SEARCH_KT: overlay(to, source=os.path.join(layer, "kotlin", f))
    imap = "mail/protocols/imap/src/main/java/com/fsck/k9/mail/store/imap"
    edit(f"{imap}/RealImapFolder.kt", "the layer may ask on a folder's line",
         "    private fun checkOpen() {\n",
         "    internal fun eumailLine(): ImapConnection { checkOpen(); return connection!! } // eumail (layer file EumailImapAsk)\n\n"
         "    private fun checkOpen() {\n")
    edit(f"{imap}/RealImapStore.kt", "a line that stood for minutes is not trusted",
         "    private val connections: Deque<ImapConnection> = LinkedList()\n",
         "    private val connections: Deque<ImapConnection> = LinkedList()\n"
         "    private val eumailRested = java.util.WeakHashMap<ImapConnection, Long>() // eumail: when each was last given back\n")
    edit(f"{imap}/RealImapStore.kt", "and a new one is opened in its place",
         "            val connection = pollConnection() ?: return createImapConnection()\n",
         "            val connection = pollConnection() ?: return createImapConnection()\n"
         "            // eumail: a new one takes half a second; finding out that this one is dead takes four\n"
         "            if (System.currentTimeMillis() - (synchronized(connections) { eumailRested[connection] } ?: 0L) !in 0..120_000L) { com.fsck.k9.mail.EumailTimes.step(\"an old line let go\"); connection.close(); continue }\n")
    edit(f"{imap}/RealImapStore.kt", "the time it was given back",
         "                    connections.offer(connection)\n",
         "                    connections.offer(connection)\n                    eumailRested[connection] = System.currentTimeMillis() // eumail\n")
    edit(f"{imap}/RealImapStore.kt", "a dead line is known at once",
         "                connection.executeSimpleCommand(Commands.NOOP)\n",
         "                // eumail: a line the phone slept through, or of another network, answers nothing: 60 seconds were waited on each\n"
         "                connection.setSocketReadTimeout(4_000)\n"
         "                com.fsck.k9.mail.EumailTimes.timed(\"a line kept open answers\") { connection.executeSimpleCommand(Commands.NOOP) }\n"
         "                connection.setSocketDefaultReadTimeout()\n")
    edit(f"{imap}/RealImapStore.kt", "and so are the others beside it",
         "            } catch (ioe: IOException) {\n                connection.close()\n            }\n        }\n",
         "            } catch (ioe: IOException) {\n                connection.close()\n"
         "                synchronized(connections) { connections.toList().also { connections.clear() } }.forEach { it.close() } // eumail: those beside it went with it\n"
         "            }\n        }\n")
    # no wait without an end a person would stay for (§30)
    edit(f"{imap}/RealImapConnection.kt", "a dead address is left quickly", "        socket.connect(socketAddress, socketConnectTimeout)\n",
         "        socket.connect(socketAddress, minOf(socketConnectTimeout, com.fsck.k9.mail.EumailPatience.reach(--eumailLeft, eumailAll))) // eumail\n")
    edit(f"{imap}/RealImapConnection.kt", "a line whose answer nobody wants any more", "    private fun adjustDNSCacheTTL() {\n",
         "    /** eumail: whoever waits on it is told at once that it is gone. */\n"
         "    internal fun eumailCut() { runCatching { socket?.close() } }\n\n"
         "    private fun adjustDNSCacheTTL() {\n")
    edit(f"{imap}/RealImapConnection.kt", "how many addresses there are", "        val inetAddresses = InetAddress.getAllByName(settings.host)\n",
         "        val inetAddresses = InetAddress.getAllByName(settings.host)\n        eumailAll = inetAddresses.size; eumailLeft = eumailAll\n")
    edit(f"{imap}/RealImapConnection.kt", "kept while they are tried", "    private var retryOAuthWithNewToken = true\n",
         "    private var retryOAuthWithNewToken = true\n    private var eumailAll = 1\n    private var eumailLeft = 1\n")
    edit(f"{imap}/RealImapConnection.kt", "a silent server is waited for as long as this thread would", "        setSocketReadTimeout(socketReadTimeout)\n",
         "        setSocketReadTimeout(com.fsck.k9.mail.EumailPatience.silence(socketReadTimeout)) // eumail\n")
    # how long each took on this phone (§29)
    for what, old, step in (("the way to the server", "            socket = connect()\n", "connected"),
                            ("its first words", "            readInitialResponse()\n", "line made safe, first word of the server"),
                            ("signing in", "            val responses = authenticate()\n", "signed in")):
        call = old.strip().split(" = ")
        edit(f"{imap}/RealImapConnection.kt", f"how long it takes: {what}", old,
             " " * 12 + (call[0] + " = " if len(call) > 1 else "") + f'com.fsck.k9.mail.EumailTimes.timed("{step}") {{ {call[-1]} }}\n') # (§29)
    edit("backend/imap/src/main/java/com/fsck/k9/backend/imap/ImapSync.kt", "a check leaves found mails on the phone",
         "                    if (remoteUidMap[localMessageUid] == null) {\n",
         "                    if (remoteUidMap[localMessageUid] == null && !com.fsck.k9.backend.api.EumailKept.held(accountName, folder, localMessageUid)) { // eumail\n")
    mc = "legacy/core/src/main/java/com/fsck/k9/controller/MessagingController.java"
    edit(mc, "a mail tapped is fetched at once", "        put(\"loadMessageRemotePartial\", listener, () ->\n",
         "        threadPool.execute(() -> // eumail: not behind the checks of every account in the one queue\n")
    edit(mc, "and so is the whole of it", "        put(\"loadMessageRemote\", listener, () ->\n", "        threadPool.execute(() -> // eumail: as above\n")
    ui = "legacy/ui/legacy/src/main/java/com/fsck/k9"
    edit(f"{ui}/ui/message/LocalMessageLoader.java", "a found mail is fetched when it is opened",
         "        try {\n            if (onlyLoadMetadata) {\n",
         "        try {\n            com.fsck.k9.activity.EumailFound.bring(messageReference); // eumail (layer file)\n            if (onlyLoadMetadata) {\n")
    edit(f"{ui}/ui/messageview/MessageViewContainerFragment.kt", "a found mail's pages are what was found",
         "    fun setViewModel(viewModel: MessageListViewModel) {\n",
         "    fun setViewModel(viewModel: MessageListViewModel) {\n"
         "        if (com.fsck.k9.activity.EumailFound.pages(this, { messageReference }, ::updateMessageList)) return // eumail (layer file)\n")
    # The page of every mail was 8 px wider than the screen (width 100% beside the body's own margin), so the first
    # swipe on each only slid it those 8 px and the next mail came at the second (§27).
    edit("feature/mail/message/reader/impl/src/commonMain/kotlin/net/thunderbird/feature/mail/message/reader/impl/css/DefaultGlobalCssStyleProvider.kt",
         "a mail is as wide as the screen", "        |    padding: 0 8px;\n", "        |    padding: 0 8px;\n        |    max-width: calc(100% - 16px);\n")
    edit(f"{ui}/view/MessageWebView.kt", "a mail a hair wider than the screen is swiped, not slid",
         "    fun displayHtmlContentWithInlineAttachments(\n",
         "    // eumail: asked by TouchInterceptView, whether a swipe is the page's or goes to the next mail\n"
         "    override fun canScrollHorizontally(direction: Int): Boolean {\n"
         "        val at = computeHorizontalScrollOffset()\n"
         "        val left = if (direction < 0) at else computeHorizontalScrollRange() - computeHorizontalScrollExtent() - at\n"
         "        return left > 16 * resources.displayMetrics.density\n"
         "    }\n\n"
         "    fun displayHtmlContentWithInlineAttachments(\n")
    edit(f"{ui}/activity/MessageHomeActivity.kt", "a mail deleted from its page leaves what was found",
         "    override fun performNavigationAfterMessageRemoval() {\n",
         "    override fun performNavigationAfterMessageRemoval() {\n"
         "        EumailFound.took(messageViewContainerFragment?.messageReference) // eumail (layer file)\n")
    edit(f"{ui}/ui/messagelist/MessageListLoader.kt", "what was found, as a list",
         "        return when {\n            threadId != null -> {\n",
         "        com.fsck.k9.activity.EumailFound.listItems(config.search, account) { // eumail (layer file)\n"
         "            messageListRepository.getMessages(accountUuid, it, emptyArray(), sortOrder, mapper)\n"
         "        }?.let { return it }\n\n"
         "        return when {\n            threadId != null -> {\n")
    rv = "legacy/ui/legacy/src/main/java/com/fsck/k9/view/RecipientSelectView.java"
    edit(rv, "suggestions from the first letter", "MINIMUM_LENGTH_FOR_FILTERING = 2;", "MINIMUM_LENGTH_FOR_FILTERING = 1; // eumail: from the first letter")
    edit(rv, "Android's own field waits for two letters too",
         "        setAdapter(adapter);\n\n        setLongClickable(true);\n",
         "        setAdapter(adapter);\n        setThreshold(MINIMUM_LENGTH_FOR_FILTERING); // eumail: from the first letter\n\n        setLongClickable(true);\n")
    for f in ("EumailPeople.kt", "EumailPeopleCore.kt", "EumailSearchCore.kt"):
        overlay(f"legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/{f}", source=os.path.join(layer, "kotlin", f))
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/RecipientLoader.java", "the people of the mails are suggested too",
         "            fillContactDataFromQuery(query, recipients, recipientMap);\n",
         "            fillContactDataFromQuery(query, recipients, recipientMap);\n"
         "            EumailPeople.add(query, recipients, recipientMap); // eumail: the people written with (layer file)\n")
    compose = "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageCompose.java"
    edit(compose, "compose offers Send later",
         "        super.onCreate(savedInstanceState);\n"
         "        cameraCaptureHandler.restoreInstanceState(savedInstanceState);\n",
         "        super.onCreate(savedInstanceState);\n"
         "        EumailComposeSendLater.attach(this); // eumail: \"Send later\" in the menu (layer file)\n"
         "        cameraCaptureHandler.restoreInstanceState(savedInstanceState);\n")
    edit(compose, "the checks passed",
         "            sendMessageHasBeenTriggered = true;\n",
         "            sendMessageHasBeenTriggered = true;\n"
         "            com.fsck.k9.controller.EumailSendLater.confirm(this); // eumail: send later\n")
    edit(compose, "a built mail carries its time",
         "            currentMessageBuilder = null;\n"
         "            new SendMessageTask(",
         "            currentMessageBuilder = null;\n"
         "            com.fsck.k9.controller.EumailSendLater.stamp(this, message); // eumail: send later\n"
         "            new SendMessageTask(")

    # 3e · new mail at once, as in the Gmail app (Jim, 2026-11-23: "push mail like gmail style"; §10.21).
    #      Thunderbird for Android has push (IMAP IDLE: one open connection per account, renewed every 24 min) but
    #      leaves every folder's push switch off. A new IMAP account (Gmail too) now gets push on for its Inbox,
    #      next to the sync and notification switches upstream already turns on there; the 15-minute check stays
    #      as the fallback. Existing accounts are left as they are. POP3 has no push and is unaffected.
    edit("legacy/core/src/main/java/com/fsck/k9/mailstore/DefaultSpecialFolderUpdater.kt", "push on for a new account's Inbox",
         "                syncEnabled = true,\n"
         "                notificationsEnabled = true,\n"
         "            )\n",
         "                syncEnabled = true,\n"
         "                notificationsEnabled = true,\n"
         "                isPushEnabled = true, // eumail: new mail at once (push), as the Gmail app\n"
         "            )\n")
    #      NO standing notification, ever (Jim, 2026-12-20: "make double extra super sure that the constant …
    #      'waiting for new emails' banner is gone"; docs/EUMAIL.md §17.5). Upstream's PushService is a foreground
    #      service, which Android always shows a notification for. eumail's is an ordinary one (EumailPush.kt, layer
    #      file): its whole startForeground goes, it is started with startService, and its channel is deleted.
    push = "legacy/core/src/main/java/com/fsck/k9/controller/push"
    overlay(f"{push}/EumailPush.kt", source=os.path.join(layer, "kotlin", "EumailPush.kt"))
    edit(f"{push}/PushService.kt", "push without a notification: started",
         "        if (isAutomaticRestart) {\n"
         "            maybeStartForeground()\n"
         "            initializePushController()\n"
         "        } else {\n"
         "            startForeground()\n"
         "        }\n",
         "        if (isAutomaticRestart) {\n"
         "            initializePushController()\n"
         "        }\n"
         "        EumailPush.started(this) // eumail: an ordinary service, no standing notification (layer file)\n")
    edit(f"{push}/PushService.kt", "push without a notification: stopped",
         "        pushNotificationManager.setForegroundServiceStopped()\n",
         "        EumailPush.stopped() // eumail\n"
         "        pushNotificationManager.setForegroundServiceStopped()\n")
    path = os.path.join(src, push, "PushService.kt")
    text = open(path, encoding="utf-8").read()
    a, b = text.find("    private fun maybeStartForeground() {\n"), text.find("    private fun notifyServiceStarted() {\n")
    if not 0 < a < b or b - a > 1800:
        sys.exit("edit 'push without a notification': PushService.kt's startForeground moved; mend this edit.")
    text = text[:a] + text[b:]
    for gone in ("android.app.ForegroundServiceStartNotAllowedException", "android.content.pm.ServiceInfo", "android.os.Build"):
        if text.count(f"import {gone}\n") != 1: sys.exit(f"edit 'push without a notification': no import {gone} in PushService.kt")
        text = text.replace(f"import {gone}\n", "")
    if "startForeground" in text: sys.exit("edit 'push without a notification': a startForeground is left in PushService.kt")
    open(path, "w", encoding="utf-8").write(text)
    edit(f"{push}/PushServiceManager.kt", "push without a notification: an ordinary start",
         "            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {\n"
         "                context.startForegroundService(intent)\n"
         "            } else {\n"
         "                context.startService(intent)\n"
         "            }\n"
         "        } catch (e: Exception) {\n",
         "            context.startService(intent) // eumail: never a foreground service (EumailPush.kt)\n"
         "        } catch (e: Exception) {\n"
         "            isServiceStarted.set(false) // eumail: Android may refuse in the background; asked again later\n")
    edit(f"{push}/PushServiceManager.kt", "push without a notification: an import less", "import android.os.Build\n", "")
    edit(f"{push}/PushController.kt", "push looked at again on every opening",
         "            if (initializationStarted) {\n"
         "                return\n",
         "            if (initializationStarted) {\n"
         "                launchUpdatePushers() // eumail: Android may have ended the service since (EumailPush.kt)\n"
         "                return\n")
    edit("legacy/ui/base/src/main/java/com/fsck/k9/ui/base/BaseActivity.kt", "push looked at again on every opening: the screens",
         "    private fun initializePushController() {\n",
         "    // eumail: Android's battery page may just have been answered, or the push service ended (EumailPush.kt)\n"
         "    override fun onResume() {\n"
         "        super.onResume()\n"
         "        initializePushController()\n"
         "    }\n\n"
         "    private fun initializePushController() {\n")
    edit("legacy/core/src/main/java/com/fsck/k9/job/MailSyncWorker.kt", "push looked at again after a timed check",
         "        val success = messagingController.performPeriodicMailSync(account)\n",
         "        val success = messagingController.performPeriodicMailSync(account)\n"
         "        com.fsck.k9.controller.push.EumailPush.afterCheck(applicationContext) // eumail\n")
    edit("legacy/core/src/main/java/com/fsck/k9/notification/NotificationChannelManager.kt", "push's notification channel goes",
         "        notificationManager.createNotificationChannel(getChannelPush())\n",
         "        com.fsck.k9.controller.push.EumailPush.forgetOldNotice(notificationManager) // eumail: no such notice\n")
    #      The line under the account in the folder drawer saying how new mail arrives (§10.12), and its two choices.
    drawer = "feature/navigation/drawer/dropdown/src/main"
    overlay(f"{drawer}/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/EumailCheckLine.kt",
            source=os.path.join(layer, "kotlin", "EumailCheckLine.kt"))
    for values in LAYER_VALUES:
        overlay(f"{drawer}/res/{values}/eumail_check_strings.xml",
                source=os.path.join(layer, "res-drawer", values, "eumail_check_strings.xml"))
    edit(f"{drawer}/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/DrawerContent.kt", "how new mail arrives, under the account",
         "                    isShowAnimations = areAnimationsEnabled,\n"
         "                )\n\n"
         "                DividerHorizontal()\n",
         "                    isShowAnimations = areAnimationsEnabled,\n"
         "                )\n"
         "                EumailCheckLine(accountId = selectedAccount.id) // eumail: how new mail arrives (layer file)\n\n"
         "                DividerHorizontal()\n")
    # The line opens Thunderbird's "Fetching mail" screen by name (the drawer module cannot see the launcher's classes):
    # fail here, loudly, if a release renamed either.
    for rel, text in (("feature/launcher/src/main/kotlin/app/k9mail/feature/launcher/FeatureLauncherActivity.kt",
                       "class FeatureLauncherActivity"),
                      ("feature/account/settings/api/src/main/kotlin/net/thunderbird/feature/account/settings/api/AccountSettingsRoute.kt",
                       'const val ACCOUNT_SETTINGS_BASE_PATH = "app://account/settings"')):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'how new mail arrives': '{text}' is gone from {rel}. Upstream moved it; mend EumailCheckLine.kt.")
    if 'BASE_PATH = "$ACCOUNT_SETTINGS_BASE_PATH/fetching_mail"' not in open(os.path.join(src,
            "feature/account/settings/api/src/main/kotlin/net/thunderbird/feature/account/settings/api/AccountSettingsRoute.kt"),
            encoding="utf-8").read():
        sys.exit("edit 'how new mail arrives': the Fetching mail route moved in AccountSettingsRoute.kt; mend EumailCheckLine.kt.")

    # 3f · a mail in another language is translated, on the phone (Jim, 2026-12-07: "phone should also have
    #      translation in eumail"; docs/EUMAIL.md §14). Layer files beside the message view, the engine's page as
    #      assets of the same module, and three one-line hooks.
    mv = "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview"
    for f in TRANSLATE_KT:
        overlay(f"{mv}/{f}", source=os.path.join(layer, "kotlin", f))
    for f in TRANSLATE_ASSETS:
        overlay(f"{TRANSLATE_ASSET_DIR}/{f}", source=os.path.join(layer, "assets", "eumail-translate", f))
    # a foreign mail is translated when it ARRIVES (T23, Jim 2026-12-28): the controller's list of extensions,
    # empty upstream, names the layer's listener (EumailTranslateArrival.kt)
    edit("legacy/common/src/main/java/com/fsck/k9/LegacyCommonAppModule.kt", "a mail that comes in is considered for translating",
         "    single(named(\"controllerExtensions\")) { emptyList<ControllerExtension>() }\n",
         "    single(named(\"controllerExtensions\")) {\n"
         "        listOf<ControllerExtension>(com.fsck.k9.ui.messageview.EumailTranslateArrival) // eumail (layer file)\n"
         "    }\n")
    # Mozilla's glue file is taken whole from the desktop engine (docs/EUMAIL.md §14 says which release and how to
    # renew it); its major version and EumailTranslateCore.WASM_MAJOR go together. Fail here if it is not that file.
    glue = open(os.path.join(layer, "assets", "eumail-translate", "bergamot-translator.js"), encoding="utf-8").read()
    if "function loadBergamot(Module)" not in glue or "Mozilla Public" not in glue[:600] or "mozIntGemm" not in glue:
        sys.exit("edit 'translate': layer/assets/eumail-translate/bergamot-translator.js is not Mozilla's file (docs/EUMAIL.md §14).")
    for values in LAYER_VALUES:
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_translate_strings.xml",
                source=os.path.join(layer, "res-ui", values, "eumail_translate_strings.xml"))
    container = f"{mv}/MessageContainerView.kt"
    edit(container, "a shown mail is considered for translating",
         "            onPageFinishedListener = onRenderingFinishedListener::onLoadFinished,\n"
         "        )\n",
         "            onPageFinishedListener = onRenderingFinishedListener::onLoadFinished,\n"
         "        )\n"
         "        EumailTranslateLine.consider(this, messageText, messageViewInfo.attachmentResolver) // eumail: translate (layer file)\n")
    edit(container, "a redrawn mail keeps its translation",
         "    private fun refreshDisplayedContent() {\n"
         "        val htmlText = checkNotNull(currentHtmlText)\n",
         "    private fun refreshDisplayedContent() {\n"
         "        val htmlText = EumailTranslateLine.shown(this) ?: checkNotNull(currentHtmlText) // eumail: the translation while it is shown\n")
    # "Translate" in every mail's menu, recognised or not (Jim, 2027-01-01: "no button to manually translate"; §28)
    edit("legacy/ui/legacy/src/main/res/menu/message_view_option_menu.xml", "Translate in a mail's menu",
         "    <item\n        android:id=\"@+id/show_headers\"\n",
         "    <item\n        android:id=\"@+id/eumail_translate\"\n        android:title=\"@string/eumail_translate_action\"\n"
         "        app:showAsAction=\"never\"\n        />\n\n    <item\n        android:id=\"@+id/show_headers\"\n")
    edit(f"{mv}/MessageViewFragment.kt", "Translate pressed",
         "            R.id.show_headers -> onShowHeaders()\n",
         "            R.id.eumail_translate -> EumailTranslateLine.choose(messageTopView) // eumail (layer file)\n"
         "            R.id.show_headers -> onShowHeaders()\n")
    # READ MAILS WERE NEARLY INVISIBLE (seen 2026-12-20): upstream writes a read mail's line and every preview in its OUTLINE
    # colour, a mid grey there; the family's outline is a hairline's colour, dark brown on near black. The family's muted text it is.
    hues = "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/item/MessageViewHolderColors.kt"
    for part in ("read", "previewText"):
        edit(hues, f"the mail list: {part} can be read", f"                {part} = theme.resolveColorAttribute(MaterialR.attr.colorOutline),",
             f"                {part} = theme.resolveColorAttribute(MaterialR.attr.colorOnSurfaceVariant),")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/GeneralSettingsFragment.kt", "the setting: mails in another language",
         "        setPreferencesFromResource(R.xml.general_settings, rootKey)\n",
         "        setPreferencesFromResource(R.xml.general_settings, rootKey)\n"
         "        com.fsck.k9.ui.messageview.EumailTranslateLine.settings(this) // eumail: \"Mails in another language\" (layer file)\n")
    # The setting is added to the settings group named so, and the line re-shows a mail through these two by name:
    # fail here, loudly, if a release renamed them.
    for rel, text in (("legacy/ui/legacy/src/main/res/xml/general_settings.xml", 'android:key="messageview_preferences"'),
                      ("legacy/ui/legacy/src/main/res/layout/message_container.xml", 'android:id="@+id/message_content"'),
                      ("legacy/ui/legacy/src/main/java/com/fsck/k9/view/MessageWebView.kt", "fun displayHtmlContentWithInlineAttachments(")):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'translate': '{text}' is gone from {rel}. Upstream moved it; mend EumailTranslateLine.kt.")

    # 3f2 · the earlier mail quoted at a mail's end starts closed (Jim, 2026-12-22: "it would be nice if quoted parts
    #       were collapsed and expandable"; docs/EUMAIL.md §22). Two layer files, the texts, and two one-line hooks:
    #       the page a mail is shown as goes through EumailQuoteFold.fold; the setting stands with the mail view's.
    overlay(QUOTES_CORE, source=os.path.join(layer, "kotlin", "EumailQuoteFoldCore.kt"))
    overlay(f"{mv}/EumailQuoteFold.kt", source=os.path.join(layer, "kotlin", "EumailQuoteFold.kt"))
    for values in LAYER_VALUES:
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_quotes_strings.xml",
                source=os.path.join(layer, "res-ui", values, "eumail_quotes_strings.xml"))
    edit(container, "the quote at a mail's end starts closed",
         "            htmlText = textToDisplay,\n"
         "            attachmentResolver = messageViewInfo.attachmentResolver,\n",
         "            htmlText = EumailQuoteFold.fold(context, textToDisplay), // eumail: the quote at its end closed (layer file)\n"
         "            attachmentResolver = messageViewInfo.attachmentResolver,\n")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/GeneralSettingsFragment.kt", "the setting: quoted text",
         "        com.fsck.k9.ui.messageview.EumailTranslateLine.settings(this) // eumail: \"Mails in another language\" (layer file)\n",
         "        com.fsck.k9.ui.messageview.EumailTranslateLine.settings(this) // eumail: \"Mails in another language\" (layer file)\n"
         "        com.fsck.k9.ui.messageview.EumailQuoteFold.settings(this) // eumail: \"Quoted text starts closed\" (layer file)\n")
    # The core reads the page with jsoup, which legacy/core already uses: fail here, loudly, if that changes.
    if "implementation(libs.jsoup)" not in open(os.path.join(src, "legacy/core/build.gradle.kts"), encoding="utf-8").read():
        sys.exit("edit 'the quote at a mail's end starts closed': legacy/core no longer uses jsoup; mend EumailQuoteFoldCore.kt's place.")

    # 3g · never a lone Outbox without a word (Jim, 2026-12-08: "I just see outbox, no actual mail"; docs/EUMAIL.md §17).
    #      An account whose folder list was never fetched has one folder, the local Outbox, and upstream's mail screen
    #      falls back to it (DefaultFolderProvider: "Until the UI can handle the case where no remote folders have been
    #      fetched yet"). Why it was never fetched is told only by a system notification (a refused sign-in) or by the
    #      log (anything else). EumailSignIn keeps what happened; EumailSignInNotice says it on the mail screen.
    overlay("mail/common/src/main/java/com/fsck/k9/mail/EumailSignInFacts.kt", source=os.path.join(layer, "kotlin", "EumailSignInFacts.kt"))
    overlay("legacy/core/src/main/java/com/fsck/k9/controller/EumailSignIn.kt", source=os.path.join(layer, "kotlin", "EumailSignIn.kt"))
    overlay("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailSignInNotice.kt",
            source=os.path.join(layer, "kotlin", "EumailSignInNotice.kt"))
    overlay("legacy/ui/legacy/src/main/res/layout/eumail_signin_notice.xml",
            source=os.path.join(layer, "res-ui", "layout", "eumail_signin_notice.xml"))
    overlay("legacy/ui/legacy/src/main/res/values/eumail_ids.xml", source=os.path.join(layer, "res-ui", "values", "eumail_ids.xml"))
    for values in LAYER_VALUES:
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_signin_strings.xml",
                source=os.path.join(layer, "res-ui", values, "eumail_signin_strings.xml"))
    edit(mc, "nothing to sign in with is noted",
         "                Log.d(\"Authentication will fail. Skip refreshing the folder list.\");\n",
         "                Log.d(\"Authentication will fail. Skip refreshing the folder list.\");\n"
         "                EumailSignIn.missing(account.getUuid()); // eumail: said on the mail screen (EumailSignInNotice)\n")
    edit(mc, "a fetched folder list is noted",
         "            account.setLastFolderListRefreshTime(now);\n",
         "            account.setLastFolderListRefreshTime(now);\n"
         "            EumailSignIn.ok(account.getUuid()); // eumail\n")
    edit(mc, "a failed folder list is noted",
         "            Log.e(e, \"Could not refresh folder list for account %s\", account);\n",
         "            Log.e(e, \"Could not refresh folder list for account %s\", account);\n"
         "            EumailSignIn.listFailed(account.getUuid(), e); // eumail: with the server's words\n")
    edit(mc, "a refused sign-in during a sync is noted",
         "            syncFailed = true;\n\n"
         "            if (exception instanceof AuthenticationFailedException) {\n",
         "            syncFailed = true;\n"
         "            EumailSignIn.syncFailed(account.getUuid(), exception); // eumail: with the server's words\n\n"
         "            if (exception instanceof AuthenticationFailedException) {\n")
    edit(mc, "a sign-in that worked is noted",
         "        public void syncAuthenticationSuccess() {\n",
         "        public void syncAuthenticationSuccess() {\n"
         "            EumailSignIn.ok(account.getUuid()); // eumail\n")
    # The notice finds upstream's screen and its settings page by these names: fail here, loudly, if a release renamed them.
    for rel, text in (("legacy/ui/legacy/src/main/res/layout/message_list.xml", 'android:id="@+id/content_container"'),
                      ("legacy/ui/legacy/src/main/res/layout/message_list.xml", 'android:layout_below="@id/app_bar_layout"'),
                      ("legacy/ui/legacy/src/main/res/layout/split_message_list.xml", 'android:layout_below="@id/app_bar_layout"'),
                      ("feature/launcher/src/main/kotlin/app/k9mail/feature/launcher/FeatureLauncherTarget.kt",
                       "data class AccountEditIncomingSettings(val accountUuid: String)"),
                      ("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/DefaultFolderProvider.kt",
                       "?: outboxFolderManager.getOutboxFolderIdSync(account.id)")):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'sign-in notice': '{text}' is gone from {rel}. Upstream moved it; mend EumailSignInNotice.kt.")

    #      At the password field itself: Google (and Yahoo, AOL, iCloud, Fastmail) take only an app password from a
    #      mail app, Microsoft none. With no OAuth client of eumail's own for a provider (oauth-clients.properties),
    #      setup asks for a password, and until now said nothing more.
    settings = "feature/account/server/settings/src/main"
    overlay(f"{settings}/kotlin/app/k9mail/feature/account/server/settings/ui/common/EumailAppPasswordHint.kt",
            source=os.path.join(layer, "kotlin", "EumailAppPasswordHint.kt"))
    for values in LAYER_VALUES:
        overlay(f"{settings}/res/{values}/eumail_hint_strings.xml",
                source=os.path.join(layer, "res-server", values, "eumail_hint_strings.xml"))
    hint = "app.k9mail.feature.account.server.settings.ui.common.EumailAppPasswordHint"
    for side, required in (("incoming", ""), ("outgoing", "                isRequired = true,\n")):
        edit(f"{settings}/kotlin/app/k9mail/feature/account/server/settings/ui/{side}/content/{side.capitalize()}FormItems.kt",
             f"the {side} password field says what the provider takes",
             "                onPasswordChange = { onEvent(Event.PasswordChanged(it)) },\n" + required +
             "                contentPadding = defaultItemPadding(),\n"
             "            )\n"
             "        }\n",
             "                onPasswordChange = { onEvent(Event.PasswordChanged(it)) },\n" + required +
             "                contentPadding = defaultItemPadding(),\n"
             "            )\n"
             "        }\n"
             f"        item {{ {hint}(host = state.server.value, contentPadding = defaultItemPadding()) }} // eumail (layer file)\n")
    host_of = "(state.autoDiscoverySettings?.incomingServerSettings as? app.k9mail.autodiscovery.api.ImapServerSettings)?.hostname?.value"
    again = "{ onEvent(Event.EmailAddressChanged(state.emailAddress.value)); onEvent(Event.OnNextClicked) }"
    edit("feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt",
         "setup's password field says what the provider takes",
         "                modifier = Modifier.testTag(\"account_setup_password_input\"),\n"
         "            )\n",
         "                modifier = Modifier.testTag(\"account_setup_password_input\"),\n"
         "            )\n"
         f"            {hint}( // eumail: an app password, where it is needed (layer file)\n"
         "                host = (state.autoDiscoverySettings?.incomingServerSettings as? app.k9mail.autodiscovery.api.ImapServerSettings)?.hostname?.value,\n"
         "                address = state.emailAddress.value,\n"
         "            )\n"
         "            // eumail: or Google's own sign-in, with a code the person was given (layer file)\n"
         "            app.k9mail.feature.account.server.settings.ui.common.EumailSignInCode(\n"
         f"                host = {host_of}, address = state.emailAddress.value,\n"
         f"                onCode = {again},\n"
         "            )\n")
    edit("feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt",
         "the way back from a sign-in code",
         "                isEnabled = isAutoDiscoverySettingsTrusted || isConfigurationApproved,\n"
         "            )\n",
         "                isEnabled = isAutoDiscoverySettingsTrusted || isConfigurationApproved,\n"
         "            )\n"
         "            app.k9mail.feature.account.server.settings.ui.common.EumailSignInCodeForget( // eumail (layer file)\n"
         f"                host = {host_of}, address = state.emailAddress.value,\n"
         f"                onForgotten = {again},\n"
         "            )\n")
    # 3g2 · Signing in is plain before anyone picks a way (Jim, 2026-12-20: "put the info in the app … before they get
    #       misled"; docs/EUMAIL.md §17.4). "Start" opens the address page at once: the page between offered Thundermail's
    #       own sign-in, which needs a client eumail has not got. The address page says what comes next, and what a QR
    #       code can bring before the camera opens; an imported account eumail cannot sign in to on the provider's page
    #       asks for a password, and says which.
    edit("feature/onboarding/main/src/main/kotlin/app/k9mail/feature/onboarding/main/navigation/OnboardingNavHost.kt",
         "Start opens the address page",
         "                onStartClick = { onFinish(OnboardingRoute.ThundermailAddAccount) },\n",
         "                onStartClick = { navController.navigateToAccountSetup() }, // eumail: no Thundermail page between\n")
    setup_page = "feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt"
    edit(setup_page, "no Thundermail or bare QR button above the address",
         "        AnimatedVisibility(state.emailAddress.value.isBlank()) {\n",
         "        AnimatedVisibility(false) { // eumail: EumailBeforeAddress, below the address, instead\n")
    edit(setup_page, "what comes next, under the address",
         "            modifier = Modifier.testTag(\"account_setup_email_address_input\"),\n"
         "        )\n",
         "            modifier = Modifier.testTag(\"account_setup_email_address_input\"),\n"
         "        )\n"
         "        if (state.emailAddress.value.isBlank()) { // eumail (layer file)\n"
         "            app.k9mail.feature.account.server.settings.ui.common.EumailBeforeAddress(onScan = onScanQrCodeClick)\n"
         "        }\n")
    overlay("legacy/core/src/main/java/com/fsck/k9/preferences/EumailImportSignIn.kt",
            source=os.path.join(layer, "kotlin", "EumailImportSignIn.kt"))
    edit("legacy/core/src/main/java/com/fsck/k9/preferences/SettingsImporter.kt", "an imported account can be signed in to",
         "        val currentAccount = accountSettingsUpgrader.upgrade(contentVersion, validatedAccount)\n",
         "        val currentAccount = EumailImportSignIn.usable(accountSettingsUpgrader.upgrade(contentVersion, validatedAccount)) // eumail\n")
    imports = "feature/settings/import/src/main"
    overlay(f"{imports}/kotlin/app/k9mail/feature/settings/import/ui/EumailImportNotes.kt",
            source=os.path.join(layer, "kotlin", "EumailImportNotes.kt"))
    for values in LAYER_VALUES:
        overlay(f"{imports}/res/{values}/settings_import_eumail_strings.xml",
                source=os.path.join(layer, "res-import", values, "settings_import_eumail_strings.xml"))
    edit(f"{imports}/kotlin/app/k9mail/feature/settings/import/ui/PasswordPromptDialogFragment.kt",
         "the password question says which password",
         "        incomingServerNameView.text = getString(",
         "        EumailImportNotes.password(passwordPromptIntro, incomingServerName, outgoingServerName) // eumail\n"
         "        incomingServerNameView.text = getString(")
    edit(f"{imports}/res/layout/fragment_settings_import.xml", "what a QR code brings, above the import buttons",
         "    <com.google.android.material.button.MaterialButton\n"
         "        android:id=\"@+id/pickDocumentButton\"\n",
         "    <!-- eumail -->\n"
         "    <com.google.android.material.textview.MaterialTextView\n"
         "        android:id=\"@+id/eumailBeforeScan\"\n"
         "        android:layout_width=\"match_parent\"\n"
         "        android:layout_height=\"wrap_content\"\n"
         "        android:padding=\"16dp\"\n"
         "        android:text=\"@string/settings_import_eumail_before_scan\"\n"
         "        android:textAppearance=\"?attr/textAppearanceBodyMedium\"\n"
         "        app:layout_constraintTop_toTopOf=\"parent\"\n"
         "        />\n\n"
         "    <com.google.android.material.button.MaterialButton\n"
         "        android:id=\"@+id/pickDocumentButton\"\n")
    edit(f"{imports}/kotlin/app/k9mail/feature/settings/import/ui/SettingsImportFragment.kt", "that text only beside the button",
         "        scanQrCodeButton.isInvisible = !model.isScanQrCodeButtonVisible\n",
         "        scanQrCodeButton.isInvisible = !model.isScanQrCodeButtonVisible\n"
         "        requireView().findViewById<View>(R.id.eumailBeforeScan).isVisible = model.isScanQrCodeButtonVisible // eumail\n")
    # upstream reads its list of sign-in clients once, at start; a code pasted later must count at once
    edit("core/common/src/commonMain/kotlin/net/thunderbird/core/common/oauth/InMemoryOAuthConfigurationProvider.kt",
         "sign-in clients read each time",
         "    private val hostnameMapping: Map<String, OAuthConfiguration> = buildMap {\n",
         "    private val hostnameMapping: Map<String, OAuthConfiguration> get() = buildMap { // eumail: read each time\n")

    # 3h · Reply and Reply all side by side on every mail (Jim, 2026-12-08: "both are equally important shouldnt
    #      prioritize one"). Upstream: one button, and a sheet asking which when there are several recipients.
    overlay("legacy/ui/legacy/src/main/java/com/fsck/k9/view/EumailReplyButtons.kt",
            source=os.path.join(layer, "kotlin", "EumailReplyButtons.kt"))
    header = "legacy/ui/legacy/src/main/java/com/fsck/k9/view/MessageHeader.java"
    edit(header, "Reply all beside Reply",
         "        menuPrimaryActionView.setOnClickListener(this);\n",
         "        menuPrimaryActionView.setOnClickListener(this);\n"
         "        EumailReplyButtons.attach(menuPrimaryActionView, itemId -> messageHeaderClickListener.onMenuItemClick(itemId)); // eumail (layer file)\n")
    edit(header, "both or neither",
         "        setDefaultReplyAction(replyActions.getDefaultAction());\n",
         "        setDefaultReplyAction(replyActions.getDefaultAction());\n"
         "        EumailReplyButtons.show(menuPrimaryActionView); // eumail\n")
    edit(f"{mv}/MessageViewFragment.kt", "the header's Reply replies at once",
         "        override fun onMenuItemClick(itemId: Int) {\n"
         "            when (itemId) {\n"
         "                R.id.reply -> onReply()\n",
         "        override fun onMenuItemClick(itemId: Int) {\n"
         "            when (itemId) {\n"
         "                R.id.reply -> onReply(forceReplyAction = true) // eumail: Reply all has its own button beside it\n")
    # The second button copies the first and names upstream's icon and action: fail here if a release renamed them.
    for rel, text in (("legacy/ui/legacy/src/main/res/layout/message_view_header.xml", 'android:id="@+id/menu_primary_action"'),
                      ("legacy/ui/legacy/src/main/res/menu/single_message_options.xml", 'android:id="@+id/reply_all"')):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'Reply all beside Reply': '{text}' is gone from {rel}. Upstream moved it; mend EumailReplyButtons.kt.")

    # 3i · the Drafts count is not news (Jim, 2026-12-08): plain muted figures, the smaller label type, no dot.
    overlay(f"{drawer}/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/folder/EumailQuietBadge.kt",
            source=os.path.join(layer, "kotlin", "EumailQuietBadge.kt"))
    edit(f"{drawer}/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/folder/FolderListItem.kt", "Drafts' count is quiet",
         "                    badge = {\n"
         "                        FolderListItemBadge(\n",
         "                    badge = {\n"
         "                        if (eumailIsQuietFolder(displayFolder)) EumailQuietBadge(unreadCount) else // eumail (layer file)\n"
         "                        FolderListItemBadge(\n")

    # 3j · spam is not unread mail, and an account never wears amber (Jim, 2026-12-23; docs/EUMAIL.md §24).
    #      PATCH, one line: an account's unread figure also leaves out a folder that is spam by its NAME (upstream
    #      leaves out only the folders the account's settings name). LAYER-ONLY: the rules (plain Kotlin, tests/
    #      aside_test.sh), the colours a new account takes and the list its settings offer (`account_colors`, the
    #      theme library's, overridden by name from the app module). An account's colour is never moved or redrawn
    #      (2026-12-28; the move and the lighter/darker drawing of 12-23 are gone).
    overlay("mail/common/src/main/java/com/fsck/k9/mail/EumailAsideCore.kt", source=os.path.join(layer, "kotlin", "EumailAsideCore.kt"))
    overlay("mail/common/src/main/java/com/fsck/k9/mail/EumailAccountColours.kt", source=os.path.join(layer, "kotlin", "EumailAccountColours.kt"))
    overlay("legacy/core/src/main/java/com/fsck/k9/controller/EumailAsideCounts.kt", source=os.path.join(layer, "kotlin", "EumailAsideCounts.kt"))
    edit("legacy/core/src/main/java/com/fsck/k9/controller/DefaultMessageCountsProvider.kt", "spam by its name is not unread mail",
         "            excludeSpecialFolders(account, outboxFolderId = outboxFolderManager.getOutboxFolderIdSync(account.id))\n"
         "            limitToDisplayableFolders()\n",
         "            excludeSpecialFolders(account, outboxFolderId = outboxFolderManager.getOutboxFolderIdSync(account.id))\n"
         "            EumailAsideCounts.exclude(this, account, messageStoreManager) // eumail (layer file)\n"
         "            limitToDisplayableFolders()\n")
    overlay(f"{APP}/src/main/res/values/eu_account_colors.xml", account_colours_xml(layer))
    overlay("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailAccountColoursOnce.kt",
            source=os.path.join(layer, "kotlin", "EumailAccountColoursOnce.kt"))
    # a new account's colour comes from its address, by the rule the computer has too (Jim, 2026-12-28: "if its
    # deterministic theres 0 reason phone and desktop shouldnt use same"); upstream took a least-used one at random
    edit("app-common/src/main/kotlin/net/thunderbird/app/common/account/AccountCreator.kt", "a new account's colour by its address",
         "        newAccount.chipColor = accountColorPicker.pickColor()\n",
         "        newAccount.chipColor = com.fsck.k9.mail.EumailAccountColours.of(account.emailAddress) // eumail (layer file)\n")

    # 3k · every account's Starred, Drafts, Sent, Archive, Spam and Trash together, beside the Unified Inbox (Jim,
    #      2026-12-27: "eumail unified inbox should have unified of all the normal things like starred sent drafts
    #      etc"; docs/EUMAIL.md §25). Thunderbird's own model: its Unified Account in the drawer, its own mail list
    #      over several accounts. Layer files: EumailUnified (the rules, plain Kotlin, beside SearchAccount),
    #      EumailUnifiedFolders (the drawer's rows), EumailUnifiedList (the mail screen's side), the texts. Upstream
    #      lines: NavigationDrawerModule 2 changed (its two use cases wrapped), FolderListItem 3 changed + 1 (a row's
    #      name, icon, press, open at first), MessageListLoader 1 changed (what is asked of each account), the two
    #      list screens 2 changed + 1 each (title, the line under it, pulled down), MessageHomeActivity 1 (the
    #      drawer's row).
    dd = f"{drawer}/kotlin/net/thunderbird/feature/navigation/drawer/dropdown"
    overlay(UNIFIED_RULES, source=os.path.join(layer, "kotlin", "EumailUnified.kt"))
    overlay(f"{dd}/ui/folder/EumailUnifiedFolders.kt", source=os.path.join(layer, "kotlin", "EumailUnifiedFolders.kt"))
    overlay(UNIFIED_LIST, source=os.path.join(layer, "kotlin", "EumailUnifiedList.kt"))
    for values in LAYER_VALUES:
        overlay(f"{drawer}/res/{values}/eumail_unified_strings.xml",
                source=os.path.join(layer, "res-drawer", values, "eumail_unified_strings.xml"))
        overlay(f"legacy/ui/legacy/src/main/res/{values}/eumail_unified_strings.xml",
                source=os.path.join(layer, "res-ui", values, "eumail_unified_strings.xml"))
    uf = "net.thunderbird.feature.navigation.drawer.dropdown.ui.folder"
    edit(f"{dd}/NavigationDrawerModule.kt", "every account's folders together: the Unified Account's list",
         "        GetDisplayFoldersForAccount(\n"
         "            displayFolderRepository = get(),\n"
         "            unifiedFolderRepository = get(),\n"
         "        )\n",
         f"        {uf}.EumailUnifiedFoldersForAccount( // eumail (layer file)\n"
         "            GetDisplayFoldersForAccount(\n"
         "                displayFolderRepository = get(),\n"
         "                unifiedFolderRepository = get(),\n"
         "            ),\n"
         "            accountManager = get(),\n"
         "            messageCountsProvider = get(),\n"
         "        )\n")
    edit(f"{dd}/NavigationDrawerModule.kt", "every account's folders together: under one row that folds",
         "        GetDisplayTreeFolder(\n"
         "            logger = get(),\n"
         "        )\n",
         f"        {uf}.EumailUnifiedTree(GetDisplayTreeFolder(logger = get())) // eumail (layer file)\n")
    item = f"{dd}/ui/folder/FolderListItem.kt"
    edit(item, "every account's folders together: the row that folds, open when one of its lists is in front",
         "    val isExpanded = rememberSaveable(isExpandInitial) { mutableStateOf(isExpandInitial) }\n",
         "    val isExpanded = rememberSaveable(isExpandInitial) { mutableStateOf(isExpandInitial || eumailUnifiedStartsOpen(displayFolder, selectedFolderId)) } // eumail\n"
         "    val eumailOpen = eumailUnifiedOpener() // eumail (layer file): what a press on such a row opens\n")
    edit(item, "every account's folders together: a press",
         "                    else -> onClick(displayFolder)\n",
         "                    else -> if (!eumailUnifiedClick(displayFolder, isExpanded, onClick, eumailOpen)) onClick(displayFolder) // eumail\n")
    edit(item, "every account's folders together: a row's name",
         '        else -> throw IllegalArgumentException("Unknown display folder: $displayFolder")\n',
         '        else -> eumailUnifiedName(displayFolder) ?: throw IllegalArgumentException("Unknown display folder: $displayFolder") // eumail\n')
    edit(item, "every account's folders together: a row's icon",
         '        else -> throw IllegalArgumentException("Unknown display folder type: $folder")\n',
         '        else -> eumailUnifiedIcon(folder) ?: throw IllegalArgumentException("Unknown display folder type: $folder") // eumail\n')
    ml = "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist"
    edit(f"{ml}/MessageListLoader.kt", "every account's folders together: what is asked of each account",
         "            .withConditions(config.search.conditions)\n",
         "            .withConditions(EumailUnifiedList.conditions(config.search, account)) // eumail (layer file)\n")
    for screen in ("MessageListFragment.kt", "LegacyMessageListFragment.kt"):
        edit(f"{ml}/{screen}", f"every account's folders together: the title ({screen})",
             "        val title = when {\n"
             "            isUnifiedFolders -> getString(R.string.integrated_inbox_title)\n",
             "        val title = EumailUnifiedList.title(localSearch, resources) ?: when { // eumail (layer file)\n"
             "            isUnifiedFolders -> getString(R.string.integrated_inbox_title)\n")
        edit(f"{ml}/{screen}", f"every account's folders together: the line under the title ({screen})",
             "        val subtitle = account.let { account ->\n"
             "            if (account == null || isUnifiedFolders || accountManager.getAccounts().size == 1) {\n",
             "        val subtitle = EumailUnifiedList.subtitle(localSearch, resources) ?: account.let { account -> // eumail\n"
             "            if (account == null || isUnifiedFolders || accountManager.getAccounts().size == 1) {\n")
        edit(f"{ml}/{screen}", f"every account's folders together: pulled down, those folders are fetched ({screen})",
             "        } else if (allAccounts) {\n"
             "            messagingController.checkMail(null, true, true, false, activityListener)\n",
             "        } else if (EumailUnifiedList.refresh(localSearch)) { // eumail (layer file): each account's folder of the kind\n"
             "        } else if (allAccounts) {\n"
             "            messagingController.checkMail(null, true, true, false, activityListener)\n")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageHomeActivity.kt",
         "every account's folders together: the drawer's row",
         "            when {\n"
         "                singleFolderMode -> search.getFolderIdAtIndexOrNull(0)?.let { folderId ->\n",
         "            when {\n"
         "                com.fsck.k9.ui.messagelist.EumailUnifiedList.select(search, drawer) -> Unit // eumail (layer file)\n"
         "                singleFolderMode -> search.getFolderIdAtIndexOrNull(0)?.let { folderId ->\n")
    # What the layer files stand on, by name: fail here, loudly, if a release renamed any of it.
    for rel, text in ((f"{dd}/domain/entity/MailDisplayFolder.kt", "fun createMailDisplayAccountFolderId(accountId: String, folderId: Long): String"),
                      (f"{dd}/DropDownDrawer.kt", "selectedFolderId = createMailDisplayAccountFolderId(accountUuid, folderId),"),
                      (f"{dd}/domain/entity/UnifiedDisplayAccount.kt", 'const val UNIFIED_ACCOUNT_ID = "unified_account"'),
                      ("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageHomeActivity.kt", "fun actionDisplaySearch("),
                      (f"{ml}/MessageListLoader.kt", "private fun buildSelection(account: LegacyAccount, config: MessageListConfig)"),
                      ("legacy/storage/src/main/java/com/fsck/k9/storage/messages/RetrieveMessageListOperations.kt", "AND empty = 0 AND deleted = 0")):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'every account's folders together': '{text}' is gone from {rel}. Upstream moved it; mend EumailUnified*.kt.")

    # 3l · a mail opens as its conversation, in one column, the person's own replies among the others (Jim,
    #      2026-12-28: "thread view doesn't include my own f***ing sent message"; docs/EUMAIL.md §26). LAYER-ONLY:
    #      EumailConversation beside the mail view. Upstream lines: MessageViewFragment +1 (the hook), the two list
    #      screens 1 changed each (a conversation's row opens its newest mail, not a second list).
    overlay(CONVERSATION, source=os.path.join(layer, "kotlin", "EumailConversation.kt"))
    edit(f"{mv}/MessageViewFragment.kt", "a mail opens as its conversation",
         "        setFragmentResultListener(MessageDetailsFragment.FRAGMENT_RESULT_KEY, ::onMessageDetailsResult)\n",
         "        setFragmentResultListener(MessageDetailsFragment.FRAGMENT_RESULT_KEY, ::onMessageDetailsResult)\n"
         "        EumailConversation.attach(this) // eumail: the conversation's other mails in the same column (layer file)\n")
    for screen in ("MessageListFragment.kt", "LegacyMessageListFragment.kt"):
        edit(f"{ml}/{screen}", "a conversation's row opens its newest mail",
             "                fragmentListener.showThread(messageListItem.account, messageListItem.threadRoot)\n",
             "                openMessage(messageListItem.messageReference) // eumail: the conversation is in the mail's own column\n")
    for rel, text in ((f"{mv}/MessageViewFragment.kt", "lateinit var messageReference: MessageReference"),
                      ("legacy/ui/legacy/src/main/res/layout/message.xml", 'android:id="@+id/message_scrollview"'),
                      ("legacy/storage/src/main/java/com/fsck/k9/storage/StoreSchemaDefinition.java", "UPDATE threads SET root=id WHERE root IS NULL AND ROWID = NEW.ROWID; "),
                      ("legacy/storage/src/main/java/com/fsck/k9/storage/messages/ThreadMessageOperations.kt", "getThreadInfo(database, folderId, reference, onlyEmpty = false)")):
        if text not in open(os.path.join(src, rel), encoding="utf-8").read():
            sys.exit(f"edit 'a mail opens as its conversation': '{text}' is gone from {rel}. Upstream moved it; mend EumailConversation.kt.")

    # 3m · Sent is kept like the Inbox (Jim, 2026-12-28: "no f***ing sent message loaded"; docs/EUMAIL.md §26).
    #      LAYER-ONLY: EumailSent (the account's Sent folder is checked with the Inbox from now on). Upstream lines
    #      in MessagingController: +1 (the hook), +1 (Sent is read right after a send the server files itself),
    #      1 changed ("load more", asked by the person, goes ahead of background work in the one queue).
    overlay(SENT, source=os.path.join(layer, "kotlin", "EumailSent.kt"))
    mc = "legacy/core/src/main/java/com/fsck/k9/controller/MessagingController.java"
    edit(mc, "Sent is checked with the Inbox",
         "        try {\n"
         "            LocalStore localStore = localStoreProvider.getInstance(account);\n"
         "            for (final LocalFolder folder : localStore.getPersonalNamespaces(false)) {\n",
         "        try {\n"
         "            EumailSent.kept(context, account, messageStoreManager); // eumail: Sent too (layer file)\n"
         "            LocalStore localStore = localStoreProvider.getInstance(account);\n"
         "            for (final LocalFolder folder : localStore.getPersonalNamespaces(false)) {\n")
    edit(mc, "what was just sent is read from the server's Sent",
         "            Log.i(\"Not uploading sent message; deleting local message\");\n"
         "            message.destroy();\n",
         "            Log.i(\"Not uploading sent message; deleting local message\");\n"
         "            message.destroy();\n"
         "            if (account.hasSentFolder()) synchronizeMailbox(account, account.getSentFolderId(), false, null); // eumail: the server's copy, now\n")
    edit(mc, "load more goes ahead of background work",
         "        putBackground(\"loadMoreMessages\", null, () -> loadMoreMessagesSynchronous(account, folderId));\n",
         "        put(\"loadMoreMessages\", null, () -> loadMoreMessagesSynchronous(account, folderId)); // eumail: the person asked\n")


    # 4 · the family's colours: XML screens (overlay) and Compose screens (patch)
    overlay(f"{APP}/src/main/res/values/eu_colors.xml", colours_xml())
    recolour_bolt(src)
    tide(src)

    # 5 · the mark (M12, chosen by Jim 2026-11-20; eumail/art)
    overlay(f"{APP}/src/main/res/drawable/eu_mark_placeholder.xml", source=os.path.join(layer, "res", "drawable", "eu_mark_placeholder.xml"))
    overlay(f"{APP}/src/main/res/values/eu_launcher.xml", '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            f'    <color name="eu_launcher_ground">{GROUND}</color>\n</resources>\n')
    overlay(f"{APP}/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", source=os.path.join(layer, "res", "mipmap-anydpi-v26", "ic_launcher.xml"))
    # …and everywhere else Thunderbird's own logo was still shown (Jim, 2026-11-22: "still use old logos heavily").
    # Before Android 8 the launcher takes these PNGs (drawn from the same mark to the family's icon standard:
    # python3 scripts/family_icons.py mipmaps eumail eumail/android/layer/res):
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


# The layer's own texts: English, and the family's languages (euoffice's UI languages: de, fr, ja).
LAYER_VALUES = ("values", "values-de", "values-fr", "values-ja")

# Translating on the phone (3f): the layer's Kotlin beside the message view, and the engine's page.
TRANSLATE_KT = ("EumailTranslateLine.kt", "EumailTranslateEngine.kt", "EumailTranslateCore.kt", "EumailZstd.kt",
                "EumailTranslateArrival.kt")
TRANSLATE_ASSET_DIR = "legacy/ui/legacy/src/main/assets/eumail-translate"
TRANSLATE_ASSETS = ("engine.html", "engine.js", "worker.js", "gemm.js", "bergamot-translator.js", "cld-worker.js", "cld-worker.js.mem",
                    "cld-worker.LICENSE.txt")

# The quote at a mail's end starts closed (3f2): its rules live where jsoup is.
QUOTES_CORE = "legacy/core/src/main/java/com/fsck/k9/message/html/EumailQuoteFoldCore.kt"

# Every account's Starred, Drafts, Sent… together (3k): the rules beside Thunderbird's own search, the mail screen's side.
UNIFIED_RULES = "feature/search/impl-legacy/src/commonMain/kotlin/net/thunderbird/feature/search/legacy/EumailUnified.kt"
UNIFIED_LIST = "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/EumailUnifiedList.kt"
# One search of every account (§27).
SEARCH_KT = (
    ("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailFound.kt", "EumailFound.kt"),
    ("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/EumailFind.kt", "EumailFind.kt"),
    ("mail/protocols/imap/src/main/java/com/fsck/k9/mail/store/imap/EumailImapAsk.kt", "EumailImapAsk.kt"),
    ("backend/api/src/main/java/com/fsck/k9/backend/api/EumailKept.kt", "EumailKept.kt"),
    # how long each step took on this phone, and the page that shows it (§29)
    ("mail/common/src/main/java/com/fsck/k9/mail/EumailTimes.kt", "EumailTimes.kt"),
    ("mail/common/src/main/java/com/fsck/k9/mail/EumailPatience.kt", "EumailPatience.kt"), # how long a silent server is waited for (§30)
    ("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview/EumailTimesPage.kt", "EumailTimesPage.kt"),
)
CONVERSATION = "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview/EumailConversation.kt"
SENT = "legacy/core/src/main/java/com/fsck/k9/controller/EumailSent.kt"

# Layer files laid outside the app module (their modules' own code calls them); removed before each lay.
# Files an older layer laid and this one no longer has (the colour system, cut 2026-12-28): cleared from a tree
# that still holds them, or they would be compiled without what they stood on.
LAID_BEFORE = (
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailAccountColoursOnce.kt",   # (laid now; listed here so it is cleared first)
    "feature/navigation/drawer/dropdown/src/main/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/common/EumailDrawnColour.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailAccountColoursMove.kt",
)

LAID_ELSEWHERE = tuple(f"{m}/{v}/{f}" for v in LAYER_VALUES for m, f in (
    ("legacy/ui/legacy/src/main/res", "eumail_undo_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_translate_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_signin_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_tones_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_search_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_times_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_quotes_strings.xml"),
    ("feature/account/server/settings/src/main/res", "eumail_hint_strings.xml"),
    ("feature/settings/import/src/main/res", "settings_import_eumail_strings.xml"),
    ("feature/navigation/drawer/dropdown/src/main/res", "eumail_check_strings.xml"),
    ("feature/navigation/drawer/dropdown/src/main/res", "eumail_unified_strings.xml"),
    ("legacy/ui/legacy/src/main/res", "eumail_unified_strings.xml"))) + (
    "legacy/core/src/main/java/com/fsck/k9/preferences/EumailImportSignIn.kt",
    "feature/settings/import/src/main/kotlin/app/k9mail/feature/settings/import/ui/EumailImportNotes.kt",
    "legacy/core/src/main/java/com/fsck/k9/controller/EumailDeleteUndo.kt",
    "legacy/core/src/main/java/com/fsck/k9/controller/EumailSendLater.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailComposeSendLater.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailScheduledMenu.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/EumailPeople.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/EumailSearchCore.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailSearchPanel.kt",
    "backend/api/src/main/java/com/fsck/k9/backend/api/EumailHeader.kt",
    "backend/imap/src/main/java/com/fsck/k9/backend/imap/EumailHeaders.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/compose/EumailPeopleCore.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailDeleteSnackbar.kt",
    "feature/navigation/drawer/dropdown/src/main/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/EumailCheckLine.kt",
    TRANSLATE_ASSET_DIR,
    "mail/common/src/main/java/com/fsck/k9/mail/EumailSignInFacts.kt",
    "legacy/core/src/main/java/com/fsck/k9/controller/EumailSignIn.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/EumailSignInNotice.kt",
    "legacy/ui/legacy/src/main/res/layout/eumail_signin_notice.xml",
    "legacy/ui/legacy/src/main/res/values/eumail_ids.xml",
    "feature/account/server/settings/src/main/kotlin/app/k9mail/feature/account/server/settings/ui/common/EumailAppPasswordHint.kt",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/view/EumailReplyButtons.kt",
    QUOTES_CORE,
    "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview/EumailQuoteFold.kt",
    "feature/navigation/drawer/dropdown/src/main/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/folder/EumailQuietBadge.kt",
    "mail/common/src/main/java/com/fsck/k9/mail/EumailAsideCore.kt",
    "mail/common/src/main/java/com/fsck/k9/mail/EumailAccountColours.kt",
    "legacy/core/src/main/java/com/fsck/k9/controller/EumailAsideCounts.kt",
    UNIFIED_RULES, UNIFIED_LIST, CONVERSATION, SENT, *(to for to, _ in SEARCH_KT),
    "feature/navigation/drawer/dropdown/src/main/kotlin/net/thunderbird/feature/navigation/drawer/dropdown/ui/folder/EumailUnifiedFolders.kt",
    # the tide (tide())
    "components/ui/bolt/src/commonMain/kotlin/net/thunderbird/components/ui/bolt/theme/EumailTide.kt",
    "legacy/ui/base/src/main/java/com/fsck/k9/ui/base/EumailTones.kt",
    "legacy/ui/base/src/main/java/com/fsck/k9/ui/base/EumailTideStyles.kt",
    "legacy/ui/base/src/main/res/values/eumail_tide_styles.xml",
    "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/EumailTonesSetting.kt",
) + tuple(f"legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview/{f}" for f in TRANSLATE_KT)

PROVIDERS = ("google", "microsoft", "yahoo", "aol", "fastmail", "thundermail")


def oauth_clients():
    """eumail's own OAuth clients: {provider: (client id, redirect uri)}.

    oauth-clients.properties (in git, public) holds none of eusuite's own: a client with a cap (Google lets at most 100
    accounts sign in through an unverified client) must never reach anyone who has not been given it. Since 2026-12-19
    no build carries one: it is given as a sign-in code, pasted at setup (EumailSignInFacts.googleCode), so there is one
    eumail for everyone. eusuite's own code is kept in oauth-clients.local.properties, which git ignores and nothing
    here reads (docs/EUMAIL.md §10.1)."""
    vals = {}
    paths = [os.path.join(here, "oauth-clients.properties")]
    for path in paths:
        for line in open(path, encoding="utf-8"):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                if v.strip() or path == paths[0]: vals[k.strip()] = v.strip()
    out = {}
    for p in PROVIDERS:
        cid, uri = vals.get(f"{p}.client_id", ""), vals.get(f"{p}.redirect_uri", "")
        if bool(cid) != bool(uri): sys.exit(f"oauth-clients.properties: {p} needs both client_id and redirect_uri (or neither)")
        if uri and not re.match(r"^[a-z][a-z0-9+.-]*:", uri): sys.exit(f"oauth-clients.properties: {p}.redirect_uri is not an address: {uri}")
        if cid: out[p] = (cid, uri)
    print("OAuth sign-in through eumail's own clients: " + (", ".join(out) or "none yet (setup asks for passwords)"))
    return out


def oauth_clients_kt(clients):
    kq = lambda t: '"' + t.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'
    rows = "".join(f"        {kq(p)} to ({kq(c)} to {kq(u)}),\n" for p, (c, u) in clients.items())
    return ("// Written by eumail/android/apply.py from oauth-clients.properties: do not edit.\n"
            "package net.thunderbird.android.eumail\n\n"
            "/** eumail's own OAuth clients: provider to (client id, return address). Empty until Jim registers them. */\n"
            "internal object EumailOAuthClients {\n"
            "    val ALL: Map<String, Pair<String, String>> = mapOf(\n" + rows + "    )\n}\n")


def redirect_filters(clients):
    """The return addresses Thunderbird's manifest does not already answer (it answers <app id>: and msauth://<app id>)."""
    schemes = []
    for _, uri in clients.values():
        scheme = uri.split(":", 1)[0]
        if scheme not in (APP_ID, "msauth") and scheme not in schemes: schemes.append(scheme)
    if not schemes: return ""
    return ("        <!-- eumail: return addresses of its own OAuth clients (oauth-clients.properties) -->\n"
            "        <activity android:name=\"net.openid.appauth.RedirectUriReceiverActivity\" android:exported=\"true\">\n"
            + "".join("            <intent-filter>\n"
                      "                <action android:name=\"android.intent.action.VIEW\" />\n"
                      "                <category android:name=\"android.intent.category.DEFAULT\" />\n"
                      "                <category android:name=\"android.intent.category.BROWSABLE\" />\n"
                      f"                <data android:scheme=\"{s}\" />\n"
                      "            </intent-filter>\n" for s in schemes) +
            "        </activity>\n")


FAMILY = ["com.eumeter.app", "com.eumeter.eumessages", "com.eumeter.euview", "com.eumeter.eufiles", "com.eumeter.keys", "com.eumeter.eulock"]


# The mark's own box inside the launcher's 108-unit space (its outline runs 30…78 across), with a little air,
# measured on the drawing as made; mark_box() carries it through the mark file's eu_standard group (the mark's
# size to the family standard, scripts/family_icons.py), so the logos below keep filling their box.
MARK_BOX = (27.0, 27.0, 54.0)


def mark_box():
    sys.path.insert(0, os.path.join(here, "..", "..", "scripts"))
    import family_icons as F
    return F.standard_square(os.path.join(layer, "res", "drawable", "eu_mark_placeholder.xml"), *MARK_BOX)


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
    x, y, side = mark_box()
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- eumail's mark (M12), filling its box. Written by eumail/android/apply.py from the layer's mark: do not edit. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
            f'android:width="{dp}dp" android:height="{dp}dp" android:viewportWidth="{side:g}" android:viewportHeight="{side:g}">\n'
            f'<group android:translateX="{-x:g}" android:translateY="{-y:g}">\n{paths}\n</group>\n</vector>\n')


def account_colours_xml(layer):
    """`account_colors` as EumailAccountColours.PALETTE has it (one list, the Kotlin file's)."""
    kt = open(os.path.join(layer, "kotlin", "EumailAccountColours.kt"), encoding="utf-8").read()
    body = re.search(r"val PALETTE.*?\n    \)", kt, re.S)
    found = re.findall(r"0xFF([0-9A-F]{6})\.toInt\(\)", body.group(0) if body else "")
    if len(found) != 8: sys.exit(f"account colours: expected 8 in EumailAccountColours.PALETTE, found {len(found)}")
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             "<!-- eumail: the colours an account may take, none of them the amber of news (docs/EUMAIL.md §24). Over the",
             "     theme library's list of the same name; the app module wins. Written from EumailAccountColours.kt. -->",
             "<resources>"]
    lines += [f'    <color name="eu_account_{i + 1}">#{c}</color>' for i, c in enumerate(found)]
    lines.append('    <integer-array name="account_colors">')
    lines += [f"        <item>@color/eu_account_{i + 1}</item>" for i in range(len(found))]
    return "\n".join(lines + ["    </integer-array>", "</resources>"]) + "\n"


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


def tide(src):
    """THE TIDE (Jim, 2026-11-18; docs/EUMAIL.md §18): the grounds follow the day and the seasons, as in every family
    app (eu-look EuTide), on unless Settings › Display › "Tones follow the day and seasons" is turned off.
      LAYER-ONLY: EumailTide.kt into the theme library (the recipe, a faithful copy of EuTide; tests/tide_test.sh proves
      it answers the same), EumailTones.kt + the generated overlays (eumail_tide_styles.xml, EumailTideStyles.kt) into
      legacy/ui/base, EumailTonesSetting.kt + its texts into legacy/ui/legacy.
      PATCHES (one line each): the theme library's scheme goes through EumailTide.follow (every Compose screen);
      legacy/ui/base may use the theme library; a screen's theme (BaseActivity), a mail's and the composer's
      (their own theme wrappers) take the overlay; the setting under the themes."""
    tide_dir = os.path.join(layer, "tide")
    def lay(rel, name):
        path = os.path.join(src, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copyfile(os.path.join(tide_dir, name), path)
    def edit(rel, name, old, new):
        path = os.path.join(src, rel)
        text = open(path, encoding="utf-8").read()
        if text.count(old) != 1:
            sys.exit(f"edit '{name}': expected 1 of the text in {rel}, found {text.count(old)}. Upstream moved it; mend this edit.")
        open(path, "w", encoding="utf-8").write(text.replace(old, new))
    bolt = "components/ui/bolt/src/commonMain/kotlin/net/thunderbird/components/ui/bolt/theme"
    lay(f"{bolt}/EumailTide.kt", "EumailTide.kt")
    edit(f"{bolt}/SelectThemeColorScheme.kt", "the tide: every Compose screen",
         "    return when {\n"
         "        darkTheme -> themeConfig.colors.dark\n"
         "        else -> themeConfig.colors.light\n"
         "    }\n",
         "    return EumailTide.follow( // eumail: the family's tide moves the grounds (EumailTide.kt, layer file)\n"
         "        when {\n"
         "            darkTheme -> themeConfig.colors.dark\n"
         "            else -> themeConfig.colors.light\n"
         "        },\n"
         "        darkTheme,\n"
         "    )\n")
    base = "legacy/ui/base/src/main"
    for f in ("EumailTones.kt", "EumailTideStyles.kt"):
        lay(f"{base}/java/com/fsck/k9/ui/base/{f}", f)
    lay(f"{base}/res/values/eumail_tide_styles.xml", "eumail_tide_styles.xml")
    edit("legacy/ui/base/build.gradle.kts", "the tide: legacy/ui/base reads the theme library's EumailTide",
         "    implementation(projects.legacy.logging)\n",
         "    implementation(projects.legacy.logging)\n"
         "    implementation(libs.tb.mobile.components.ui.bolt) // eumail: EumailTones sets EumailTide (layer file)\n")
    edit("legacy/ui/base/src/main/java/com/fsck/k9/ui/base/BaseActivity.kt", "the tide: every screen's theme",
         "        setTheme(theme)\n",
         "        setTheme(theme)\n"
         "        EumailTones.tide(this, this.theme) // eumail: today's grounds over the screen's theme (layer file)\n")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messageview/MessageViewFragment.kt", "the tide: a mail's own theme",
         "        val themedContext = ContextThemeWrapper(inflater.context, messageViewThemeResourceId)\n",
         "        val themedContext = ContextThemeWrapper(inflater.context, messageViewThemeResourceId)\n"
         "        com.fsck.k9.ui.base.EumailTones.tide(themedContext, themedContext.theme) // eumail: the tide (layer file)\n")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageCompose.java", "the tide: the composer's own theme",
         "        ContextThemeWrapper themeContext = new ContextThemeWrapper(this, messageComposeThemeResourceId);\n",
         "        ContextThemeWrapper themeContext = new ContextThemeWrapper(this, messageComposeThemeResourceId);\n"
         "        com.fsck.k9.ui.base.EumailTones.tide(themeContext, themeContext.getTheme()); // eumail: the tide (layer file)\n")
    lay("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/EumailTonesSetting.kt", "EumailTonesSetting.kt")
    for values in LAYER_VALUES:
        shutil.copyfile(os.path.join(layer, "res-ui", values, "eumail_tones_strings.xml"),
                        os.path.join(src, "legacy/ui/legacy/src/main/res", values, "eumail_tones_strings.xml"))
    translate_line = ("        com.fsck.k9.ui.messageview.EumailTranslateLine.settings(this) // eumail: \"Mails in another language\""
                      " (layer file)\n")
    edit("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/GeneralSettingsFragment.kt", "the tide: the setting",
         translate_line,
         translate_line + "        EumailTonesSetting.settings(this) // eumail: \"Tones follow the day and seasons\" (layer file)\n")
    # The setting goes into the group named so, after the composer's theme: fail here, loudly, if a release renamed them.
    gs = open(os.path.join(src, "legacy/ui/legacy/src/main/res/xml/general_settings.xml"), encoding="utf-8").read()
    for key in ('android:key="global_preferences"', 'android:key="message_compose_theme"'):
        if key not in gs: sys.exit(f"edit 'the tide: the setting': '{key}' is gone from general_settings.xml; mend EumailTonesSetting.kt.")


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
