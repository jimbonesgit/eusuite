# eutube: what the layer changes, and why

Everything here is done by `eutube/android/apply.py` over SmartTube 32.99s
(`c056940aa7074b767f610992f6b4c1b0c6f49c24`; 32.87 until 2026-12-27). SmartTube's own tree is never
edited by hand (eutube/CLAUDE.md).

## The flavour

SmartTube builds three flavours: `stbeta` (`org.smarttube.beta`), `ststable`
(`org.smarttube.stable`) and `stfdroid` (`app.smarttube.fdroid`). eutube is
built from **`stfdroid`**: it is the same code as beta at that commit, and
it is SmartTube's own flavour with no update address and no Firebase
Crashlytics (the other two send crash reports to SmartTube's Firebase
project when their `google-services.json` is present). Its minimum Android
is 5.0 (API 21); beta/stable go down to 4.2.

## Identity

- **App id `com.eumeter.eutube`** (`smarttubetv/build.gradle`, the
  `stfdroid` flavour), so eutube installs beside any real SmartTube and never
  over one. The Java package `com.liskovsoft.smartyoutubetv2…` is theirs and
  stays.
- **The search provider's authority** follows the id
  (`leanbackassistant/src/stfdroid`: `search_authority`, `searchable.xml`
  twice). SmartTube writes it out per flavour; left alone, eutube and
  SmartTube's F-Droid build could not both be installed.
- **The name "eutube"**: `app_name`, `browse_title`, the search label, and
  every translated text that names the app (24 texts in 6 files at this pin;
  the English texts do not name it). The APK file is `eutube_…apk`.
- Kept as SmartTube's on purpose: the backup folder `SmartTubeBackup` (a
  SmartTube backup can then be restored into eutube; not tried), link
  addresses, class and package names.

## No SmartTube logo; the mark (T7)

Every picture of SmartTube's logo in what we build is replaced, same size,
and SmartTube's own logo ships nowhere. **eutube's mark is T7** (Jim,
2026-12-04: the tube set in outline, its aerials in dots, play on the
screen). Its one source is `eutube/art/mark-T7.xml`, an Android vector in
the launcher's 108-unit space, sized to the family standard; every picture
below is drawn from that file.

- **Launcher icon** (`mipmap-nodpi/app_icon.png` in `main` and `stfdroid`,
  `mipmap-nodpi-v30/app_icon.png`, and SmartTube's alternative icon
  `app_icon_alt.png`; all 320 × 320): `android/icon/app_icon_320.png`, the
  mark on the family's rounded `#0D0A08` tile (corner 22 %, the mark's span
  63 % of the tile), drawn by `android/make_icon.py` with
  `scripts/family_icons.py` like every family icon.
- **Adaptive icon** (Android 8 and later): SmartTube has none, and a phone
  launcher would shrink the picture above onto a plate of its own. So the
  layer adds `mipmap-anydpi-v26/app_icon.xml` under the name SmartTube's
  manifest already asks for (`@mipmap/app_icon`; no edit of theirs): the
  ground `#0D0A08` (`values/eutube_icon.xml`) and the mark's vector itself
  as the foreground, laid by `apply.py` as
  `mipmap-anydpi-v26/eutube_mark.xml`. (Beside the icon, not in a
  `drawable` folder: there SmartTube's build also draws a vector as PNGs
  for Android before 7, and that drawing loses the gradient. Seen in the
  first APK, where the PNGs showed the aerials alone.) No round icon and
  no themed (one-colour) icon: SmartTube's manifest asks for neither.
- **TV-channel picture** (`leanbackassistant/…/generic_channels.png`,
  300 × 300, also the small icon of SmartTube's recommendations):
  `android/icon/generic_channels_300.png`, the same mark on a full square.
- **The logo in the corner of SmartTube's home screen** stays empty (and
  the eumeter scheme shows none). Putting the mark there has not been asked.

The **TV banner** (what a TV launcher shows instead of an icon) is the mark
with the name "eutube" beside it, on the same ground:
`android/banner/app_banner_640.png` and `_320.png`, drawn by
`android/make_banner.py`: the mark from the same vector, the word in Noto
Sans Regular, `#E4DACD` (OnSurfaceWarm). The mark's orange-to-amber is for
the mark alone; the word does not take it.

`apply.py` checks that each picture of ours is the size of the one it
replaces, and still stops if SmartTube adds a picture to its `mipmap`
folders. To change the mark's drawing: change `art/mark-T7.xml`, run
`make_icon.py` and `make_banner.py`, build. A different mark is Jim's
choice alone.

## The family's colours

SmartTube has colour schemes (Settings › User interface › Color scheme):
Teal, Dark Grey, Red, and five more. The layer **adds a ninth, "eumeter",
and makes it the default**; theirs stay selectable. It is added last because
SmartTube stores the chosen scheme as its place in the list.

Tones, read from `eu-look/kotlin/com/eumeter/look/EuPalette.kt` when the
layer is laid (roles after `EuFamilyTheme`'s dark scheme):

| SmartTube's theme attribute | Tone | Value |
|---|---|---|
| window and shelf background | BackgroundDeep | `#14110E` |
| `brandColor` (the side list of sections), preferences primary | SurfaceDark | `#1C1815` |
| `cardDefaultBackground` | SurfaceElevated | `#262119` |
| `cardSelectedBackground` (the focused card; SmartTube writes dark text on it) | OnSurfaceWarm | `#E4DACD` |
| `brandAccentColor` (search), `colorAccent`, player progress and highlight, card progress | AmberGlow | `#D4860A` |
| player progress, buffered part | GoldBright | `#E8B84B` |

The grounds are the palette's warm dark greys, **not `#0D0A08`**: EuPalette
says "dark warm GREY, not near-black", and `#0D0A08` is the ground of the
family's marks, used here for the icon and banner only.

Not yet in the family's colours (SmartTube does not theme them per scheme
either): the sign-in and add-device screens (their theme is fixed in the
manifest, `#131313`), the first frame before the scheme is applied, the
search orbs' grey, text colours and fonts, the settings dialog's panel. The
player's own background stays black, as it should under video.

## Out of Android's backup (2026-12-26)

Jim, 2026-12-25: "eutube out of Android backup". SmartTube's manifest says `allowBackup="true"`, so Android's
backup to the person's Google account, and its transfer to a new phone or TV, carried eutube's files: the sign-in,
what was watched, the person's sources, the keys of paired TVs. `apply.py` now sets `allowBackup="false"`,
`fullBackupContent="false"` (Android 11 and earlier) and `dataExtractionRules` (Android 12 and later, where
`allowBackup="false"` alone still lets a device-to-device transfer through), the rules being a file of ours that
excludes every domain (`layer/smarttubetv/src/main/res/xml/eutube_no_backup.xml`). SmartTube's own "Backup and
restore" (a folder the person chooses to write) is untouched. **Not built yet**: the next `android/build.sh` will
show it; `scripts/release/check-apk-permissions.py --attributes eutube/android/out/eutube-universal.apk` must then
print `allowBackup=false, fullBackupContent=false, dataExtractionRules=set` (it still fails that APK for
`usesCleartextTraffic=true`, which is SmartTube's and is needed for a TV on the local network).

Every permission the built eutube may list, and why, is `eutube/permissions.allow` (docs/PERMISSIONS.md); the
install and the release refuse a build that lists one more.

## Kept through an update (2026-12-27)

Jim, 2026-12-27: "Make sure eutube updates don't throw out learned recs when not signed in, remember profile, smooth
updating." What is kept, every way of losing it and the proof: `docs/EUTUBE.md`, "What an update must keep". The
layer's part:

- **The visitor is kept until YouTube gives another.** One line of `AppServiceCore.getAppInfo` (edit "the visitor is
  kept until YouTube gives another"): SmartTube replaced the visitor cookies it keeps with whatever the answer to
  each start's first request set, nothing included. Now `keep/VisitorKeep.merge(kept, answer)`
  (`layer/MediaServiceCore/youtubeapi/…/keep/VisitorKeep.java`, the first file of ours laid in their service
  module: it must stand where the service can reach it) lays the answer over what is kept, by cookie name.
- **A restored backup leaves our stores.** `BackupAndRestoreManager.restoreData` and the two restores of
  `GDriveBackupManager` emptied the whole preferences folder; `keep/OursStay.clear` (`layer/common/…/keep/`) empties
  it of everything but the files named `eutube_…`, which their backups never hold.
- **Read, not changed** (`must` in `apply.py`): what SmartTube resets on a changed version name (the client type
  and the failed page, nothing else), where the visitor cookies are read back (field 22), and that its one call
  that forgets the visitor is still commented out.
- **`android/keeps.list`** names every store; `android/tests/update_keeps.py` reads it against the built file, the
  layer and the last release's file at the end of every `build.sh`. A new store of the layer's goes on the list in
  the same change, or the build fails and says which.

## Playback errors kept to be read (2026-12-27)

`layer/common/…/com/eumeter/eutube/errors/`: `PlaybackErrors` (plain Java: what an error is written as, what is taken
out of it, the list of 30), `ErrorStore` (the store `eutube_errors`, and what the players call), `ErrorLine` (the one
line in the TV player), `ErrorsPage` (the page in the TV's About). Five edits in SmartTube's
`ErrorFixerController`, each one added line: an engine error is kept and said before their mending runs; a video
whose formats could not be loaded likewise; `disableSubtitles()` says that subtitles went; `onPlay()` takes the line
away; `onFinish()` too. One line more in our own About edit opens the page. The phone: a row in `PhoneSettingsActivity`
and two calls in `PhonePlayback`. Their toasts and their mending are not changed (a `must` holds their message in
place). docs/EUTUBE.md, "Playback errors can be read".

## No self-update

How SmartTube updates itself: `AppUpdatePresenter` (common) hands the
flavour's `update_urls` resource (a JSON on SmartTube's GitHub releases) to
`AppUpdateChecker` (SharedModules `appupdatechecker2`), which downloads
SmartTube's APK and opens the system installer. It runs at every start
(`BootDialogPresenter`) and from About and the video menu's "Check for
updates".

What the layer does:

1. Builds the F-Droid flavour, which has **no update address**; `apply.py`
   stops if it ever gains one.
2. `AppUpdatePresenter` is given an empty address list whatever the
   resources say.
3. `AppUpdatePresenter.start()` finishes at once when there is nothing to
   check, so no request is made and no spinner waits.
4. The two update entries leave eutube's About.

The updater's code (SharedModules) is untouched and unused. eutube is
updated by building a newer SmartTube with this layer.

**Left as SmartTube's, to decide**: About › "Enable voice search" downloads
SmartTube's voice-search bridge APK from SmartTube's releases when the
person asks for it. It is a separate small app, not an update of eutube;
whether it would hand searches to eutube rather than to SmartTube is not
known.

## About: the credit

An app id SmartTube does not know gets SmartTube's short About, titled
"<name> MOD". In eutube it is titled "eutube <version>" and shows:

- **Built on SmartTube**: "eutube is SmartTube by yuliskov with a thin layer
  on top. SmartTube is free software under the MIT licence."
- **SmartTube's project: github.com/yuliskov/SmartTube** (opens the address
  the way SmartTube opens its own links, as a QR code to scan from the sofa).
- **SmartTube's licence (MIT)**: the full text, copied from their `LICENSE`
  at the pin into the app (`res/raw/smarttube_license.txt`).

SmartTube's donation and support-chat entries are in its long About, which
eutube does not show. Nothing was removed to achieve that; whether to show
SmartTube's donation addresses in eutube is a question for Jim.

## The phone interface

A touch interface of our own, the module `:eutubephone`
(`android/layer/eutubephone/`), over SmartTube's data layer and player
engine. What it is, how it is built and where it goes: `phone.md`. What it
costs SmartTube's own files is five edits, all in `apply.py` under "THE
PHONE INTERFACE", all skipped with `EUTUBE_PHONE=0`:

1. `settings.gradle`: the module is named.
2. `smarttubetv/build.gradle`: the module is built into the F-Droid flavour
   (`stfdroidImplementation`).
3. `smarttubetv/src/main/AndroidManifest.xml`: `android.software.leanback`
   is no longer *required*, so the app can be offered to a phone.
4. `leanbackassistant/src/main/AndroidManifest.xml`: the same. SmartTube's
   TV-channels module says "required" too, and when the manifests are
   merged one "true" wins (found in the built APK after the first build
   with only edit 3).
5. The ordinary launcher's entry (`LAUNCHER`) leaves SmartTube's
   `SplashActivity`, which keeps the TV launcher's (`LEANBACK_LAUNCHER`)
   and everything else it answers to (links, search, share).
   `PhoneHomeActivity` is the ordinary launcher's entry and hands over to
   `SplashActivity` at once on a TV or a screen without touch. One app, one
   icon.

`apply.py` also checks that the class our entry names is still SmartTube's
start, and that the four engine classes the phone player builds still
exist.

**The remote and the person's own sources** (`remote.md`, `sources.md`)
cost SmartTube's files nothing: no edit. They are files of ours in the
same module, two more screens in the module's own manifest
(`PhoneRemoteActivity`, `PhoneSourcesActivity`, neither exported) and no
new permission. What they rely on of SmartTube's is checked by `apply.py`,
which stops the build by name if it moves: the command names its lounge
receiver hears (`CommandItem`), the reports and field names it writes
(`CommandParams`), the lounge's address (`BindParams`) and the address a
screen's token is asked from (`InfoManager`), and
`ExoPlayerController.openUrlList`, by which an entry of a source plays.

Round 4 added **one more edit** to SmartTube's files (six in all), also
under "THE PHONE INTERFACE" and skipped with `EUTUBE_PHONE=0`:
`RemoteControlSettingsPresenter.createAndShowDialog` gains a last button,
"Remote control from eutube", which opens our screen
(`com.eumeter.eutube.phone.tv.TvCarrierActivity`) by name. It is the only
way in to the TV's end of our own carrier (remote.md §8). `apply.py` also
checks, without changing them, the two SmartTube methods the TV's carrier
calls (`PlaybackPresenter.openVideo(String, boolean, long, boolean)`,
`VideoLoaderController.loadNext()`).

The pass of 2026-12-07 (phone.md §4c) added **no edit** to SmartTube's
files. Our own manifest gained two screens (`PhoneSettingsActivity`,
`PhoneChannelActivity`, neither exported), `supportsPictureInPicture` on the
phone player, and one foreground service of the media-playback kind
(`data.PlayService`, not exported) for sound in the background. It adds
**no permission**: it runs under `FOREGROUND_SERVICE` and
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`, which SmartTube's own manifest asks,
and `apply.py` now stops by name if either is no longer asked there.

Round 4 also lays a package of our own into SmartTube's `common` module
(`layer/common/src/main/java/com/eumeter/eutube/carrier/`, four files, pure
Kotlin and JDK, touching nothing of SmartTube's): the carrier's rules, so
that both the TV's end and the phone's can use them. And the phone module's
manifest gained: two screens (Arrange, the page view), the link service
(`foregroundServiceType="mediaPlayback"`), the TV carrier's screen, and a
provider that provides nothing (`TvCarrierBoot`, authority
`${applicationId}.eutube.carrierboot`, not exported) so the TV listens
again at the app's start **if and only if the person left it on**. No new
permission: `INTERNET`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS` and
`CHANGE_WIFI_MULTICAST_STATE` are SmartTube's already. The built APK
targets Android level **34** (read from the APK in round 5; an earlier
note here and in remote.md said 27, wrongly): what that means for the
notification and the service is remote.md §13.

Left as it is: SmartTube's "alternative app icon" (an alias, off unless
turned on in SmartTube's settings). On a phone it would be a second icon
that opens the TV interface. The other hardware features the manifest
names (USB host, Bluetooth, Wi-Fi) come from SmartTube and its libraries
and are not changed.

## The two subtitle buttons (2026-12-14, put right 2026-12-23)

Three edits of SmartTube's text, each one line or two (`apply.py`, "subtitles: …"):
`VideoPlayerGlue.onCreateSecondaryActions` adds our `SubtitlePlaceAction` and
`SubtitleMoveAction` right after the subtitles button, inside the same "button
enabled" test; `VideoPlayerGlue.onActionClicked` hands a press to their
`clicked` first; and in `SubtitleManager` the cues on their way to
SmartTube's subtitles view pass `SubtitleSample.or`, which returns them
untouched except while the subtitles are being moved and none is on screen,
when it gives one sample line. Both buttons call SmartTube's own
`PlayerData.setSubtitlePosition` (80 % for the top, 10 % for the bottom, the
person's place for the third), exactly as its "Subtitle bottom shift" list
does: SmartTube saves it, its SubtitleManager draws it, its list shows it
chosen. Moving is a transparent window of ours over the player
(`SubtitleMove.show`) that sets the view's bottom padding as SmartTube does,
and on OK sets the setting. Ours alone, in the preference file
`eutube_subtitle_place`: the person's place ("set") and which of the three
the TV and the phone are on ("tv", "phone"). The rules are
`layer/common/…/subtitles/SubtitlePlace.kt`; what was decided, and why the
first build's round had no bottom, is in `docs/EUTUBE.md`, "Subtitles: three
places and a way to move the third".

## Not verified

The app has **never been run**: not on a TV, a phone or an emulator. That
the eumeter scheme looks right, that About reads well, that the icon
(adaptive on a phone, the picture on a TV) and the banner look right in a
launcher, that sign-in works
under a new app id, that the phone screens draw, load and play, and that a
TV still opens SmartTube's interface through our entry are all unseen. What
is known is from the build and from reading the APK from outside: it
compiles, the phone rules pass their JVM tests with fakes, and the manifest
says what the edits above intend.
