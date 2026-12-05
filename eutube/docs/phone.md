# eutube on a phone: scope, architecture, stages

Jim, 2026-12-04: "eutube would love to make the mobile version 100p amazing
if we can get it up to level." TV stays as built.

SmartTube itself will never do this (its README: "There will not be a phone
version", "Touch input is not supported"). So the phone interface is ours.
This note says what of SmartTube it can stand on, how it is laid so their
updates can still be followed, what is built, and what it takes to be as
good as the TV app.

Read from SmartTube 32.87 (`81ddec7b`). Nothing here has been run on a
phone or against YouTube.

## 1. What SmartTube gives that has no TV in it

SmartTube is in layers, and the split is clean: **`common` does not import
leanback anywhere** (0 of its 212 source files), and MediaServiceCore knows
nothing of screens at all.

### The data layer: MediaServiceCore (submodule, untouched by us)

Reached through `mediaserviceinterfaces/ServiceManager`; the implementation
is `youtubeapi/…/service/YouTubeServiceManager.instance()`. Everything is
offered both blocking and as RxJava observables that work off the main
thread and answer on it.

| What | Where |
|---|---|
| Home / recommended, Trending, Music, News, Gaming, Live, Sports, Kids, Shorts | `ContentService.getHomeObserve()`, `getTrendingObserve()`, `getMusicObserve()` … (lists of `MediaGroup`, arriving in batches) |
| Subscriptions feed, followed creators (four orders), a creator's page, search inside a channel | `getSubscriptionsObserve()`, `getSubscribedChannels…Observe()`, `getChannelObserve()`, `getChannelSearchObserve()` |
| History, playlists, my videos, notifications | `getHistoryObserve()`, `getPlaylistsObserve()` / `getPlaylistRowsObserve()`, `getMyVideosObserve()`, `NotificationsService` |
| Search and its suggestions | `getSearchObserve(text[, options])`, `getSearchTagsObserve(text)` |
| More of any group | `continueGroupObserve(MediaGroup)` |
| A video's streams | `MediaItemService.getFormatInfoObserve(videoId)` → `MediaItemFormatInfo` (DASH, SABR, HLS, plain URLs; live; why it cannot play) |
| A video's details, what to play next, chapters | `getMetadataObserve(…)` → `MediaItemMetadata` |
| Like, dislike, subscribe, playlists, not interested, history position | `MediaItemService.setLikeObserve`, `subscribeObserve`, `addToPlaylistObserve`, `updateHistoryPositionObserve` … |
| SponsorBlock, DeArrow, Return YouTube Dislike | `getSponsorSegmentsObserve`, `getDeArrowDataObserve`, `getDislikeDataObserve` |
| Sign-in | `oauth/SignInService.signInObserve()` → `SignInCode` (a code and an address: the "enter this code at…" flow of a TV device), accounts, sign-out |
| Comments, live chat, casting | `CommentsService`, `LiveChatService`, `RemoteControlService` |

### The player engine: `common/exoplayer` (untouched by us)

`ExoPlayerInitializer` (buffers, audio focus, volume), `ExoPlayerController`
(open DASH / SABR / HLS / URL list, position, speed, formats),
`ExoMediaSourceFactory`, `TrackSelectorManager`, `RestoreTrackSelector`,
`CustomOverridesRenderersFactory`, on SmartTube's own copy of ExoPlayer
(`exoplayer-amzn-2.10.6`). The TV player builds exactly these
(`PlaybackFragment.createPlayer`); so does the phone player.

### The behaviour: `common/app` (untouched by us)

SmartTube is written model-view-presenter, and the **views are interfaces**
(`common/app/views`): `BrowseView`, `SearchView`, `PlaybackView`,
`ChannelView`, `ChannelUploadsView`, `SignInView`, `AddDeviceView`,
`AppDialogView`, `SplashView`, `WebBrowserView`. The presenters behind them
(`BrowsePresenter`, `SearchPresenter`, `PlaybackPresenter`,
`ChannelPresenter`, `SignInPresenter`, 15 settings presenters …) hold the
behaviour, and `ViewManager` maps each view interface to an Activity
(registered in `MainApplication.setupViewManager`).

The player's behaviour is a chain of controllers behind
`PlaybackPresenter`: `VideoLoaderController` (which stream, next video,
reloading), `ErrorFixerController` (their recovery when YouTube changes
something: the reason SmartTube keeps working), `VideoStateController`
(history, resume, remembered quality and speed), `SponsorBlockController`,
`SuggestionsController`, `HQDialogController` (quality), `PlayerUIController`,
`RemoteController` (casting), `ChatController`, `CommentsController`,
`AutoFrameRateController`. They talk to the screen only through
`PlaybackView` = `PlayerManager` = `PlayerEngine` (about 45 methods, nearly
all one line onto `ExoPlayerController`) + `PlayerUI` (about 32: show the
controls, set a button, update suggestions, seek-bar segments …).

Also free of TV: every setting (`common/prefs`: `PlayerData`, `MainUIData`,
`GeneralData`, `SponsorBlockData` …), the side list's order and pins
(`SidebarService`), backup and restore, `BackgroundPlaybackService`.

## 2. What is welded to the TV

All of module `smarttubetv` (186 files) and three helpers:

- every screen: `tv/ui/browse/*`, `search/*`, `channel/*`, `playback/*`,
  `signin/*`, `dialogs/*` (leanback fragments: `BrowseSupportFragment`,
  `RowsSupportFragment`, `GuidedStepSupportFragment`, leanback preferences);
- every card and row: `tv/presenter/*`, `tv/adapter/*`;
- the player's whole face: `PlaybackFragment` with `VideoPlayerGlue`,
  `LeanbackPlayerAdapter`, the action rows, the preview time bar;
- **every dialog and every settings page**: the presenters describe them as
  lists of options (`AppDialogPresenter` → `AppDialogView`), and the only
  thing that draws that is `AppDialogActivity`, a leanback preference
  screen moved by a remote;
- focus, keys and D-pad handling throughout (`KeyTranslator`,
  `MotherActivity`);
- `leanback-1.0.0` and `fragment-1.1.0`, SmartTube's patched copies of the
  AndroidX libraries, and `leanbackassistant` (the TV launcher's channels
  and system search).

So the cost of a phone app is the screens, not the service: nothing about
YouTube has to be written again.

## 3. The architecture

**Their data layer and player engine untouched; our touch interface as a
module of our own, laid in by `apply.py`.**

- `eutube/android/layer/eutubephone/` is a Gradle module (`:eutubephone`)
  that `apply.py` lays beside SmartTube's and names in their
  `settings.gradle`. It depends on `:common`, `:mediaserviceinterfaces`,
  `:youtubeapi`, `:sharedutils` and ExoPlayer's core, and changes none.
- SmartTube's own files get exactly five small edits for it (module named;
  built into the F-Droid flavour; leanback no longer *required* to install,
  in the two manifests that said so; the ordinary launcher's icon is ours). `EUTUBE_PHONE=0` lays everything
  but the phone interface.
- **One app, one icon, two faces.** `PhoneHomeActivity` is the launcher
  entry. On a TV, or a screen that cannot be touched, it hands over at once
  to SmartTube's interface, which also keeps the TV launcher's entry. So
  the same APK is the TV app on a TV and the phone app on a phone, with one
  account, one history and one set of settings.
- Inside the module, three parts:
  - `core/`: **the rules, with no Android, Rx or SmartTube in them**
    (`HomeModel`, `SearchModel`, `PlayerModel`), written against two small
    interfaces of ours, `PhoneData` and `Engine`. Everything testable on a
    plain JVM with fakes is here.
  - `data/`: the two real implementations. `SmartTubeData` asks
    SmartTube's services; `PhonePlayback` drives their engine.
  - `ui/`: the screens, which only draw a model's state.
- **Plain Android Views, in Kotlin; not Compose.** SmartTube's root
  `build.gradle` forces, for every module's every configuration,
  `androidx.annotation` 1.1.0 and `androidx.core` 1.9.0, removes
  `androidx.fragment` and `androidx.leanback` in favour of its patched
  copies, and keeps `androidx.activity` and lifecycle at their 2019
  versions; Kotlin is 1.8.10 on Gradle 7.5 and AGP 7.4.2. The Compose that
  goes with that Kotlin (1.4) asks for newer `androidx.activity`, lifecycle
  and annotation than those. Getting it in means lifting those pins for the whole build, which
  is changing how *their* modules resolve, on every release we follow. That
  is the opposite of a layer, so the interface is Views (RecyclerView,
  which they already ship, and Glide, likewise). This was decided from the
  build files; a Compose build was not attempted. It also means the
  family's Compose grid code (`ui-core`) cannot be used here as it is (§5,
  stage 7).

### The step that matters most: stage 2's player

Stage 1's player asks for the streams and opens them itself. It plays, and
that is all. The route to "as good as the TV app" is **not** to grow that:
it is to make the phone player implement SmartTube's `PlaybackView` and be
the Activity `ViewManager` starts for it on a phone. Then the whole
controller chain runs unchanged behind a touch face: their stream choice
and recovery, SponsorBlock, history and resume, quality, speed, next video,
suggestions, casting. `PlayerEngine`'s half is one-liners onto the engine
we already hold; `PlayerUI`'s half is our controls. The same is true screen
by screen: implement `BrowseView`, `SearchView`, `ChannelView`,
`SignInView` and the presenters come with them.

The one large piece with no shortcut is **`AppDialogView`**: a touch
renderer for SmartTube's option lists (radio, checked, switch, button, long
text). It is one component, and with it every settings page, every video
menu and the quality dialog work on a phone at once.

## 4. Built in this pass (stage 1)

Compiles into the app; rules tested with fakes; **never run**.

- **Home** (`PhoneHomeActivity`, `core/HomeModel`): a bar (the name in
  plain type, refresh, search), the sections that need no account as chips
  (Home, Trending, Music, News, Gaming, Live, Sports), and the open
  section's shelves: rows that scroll sideways, or one grid of cards when
  the section is a single run (columns by width). Shelves arrive in
  batches; the end of a shelf fetches more; loading, empty and failed are
  each said, failed with SmartTube's own message and "Try again".
- **Player** (`PhonePlayerActivity`, `core/PlayerModel`,
  `data/PhonePlayback`): SmartTube's engine on a `SurfaceView`. Upright,
  the picture at its own shape across the top with title, author and
  description below; turned, or by the full-screen button, the picture
  alone with the system bars away. Tap shows or hides the controls (they
  leave after three seconds while playing, stay while paused); the bar is
  dragged and playback goes there on release; double tap a side skips ten
  seconds and taps in a row add up ("+30 s"); double tap the middle plays
  or pauses. The screen stays awake only while playing; leaving the screen
  pauses.
- **Search** (`PhoneSearchActivity`, `core/SearchModel`): a field,
  SmartTube's suggestions while typing (only the latest text answered),
  results as cards.
- **The look**: `Eutube.Phone` theme and colours filled from eu-look's
  `EuPalette.kt` by `apply.py`: ground `#14110E`, cards on `#262119`, amber
  `#D4860A` for the open chip, the seek bar and the watched bar, text
  `#E4DACD`.

Stage 1 leaves out, on purpose and by name: channels and playlists (cards
without a video are not shown yet), anything signed in, SponsorBlock,
history and resume, quality and speed, next video and suggestions,
background play, links from other apps (they still open SmartTube's TV
interface), settings.

### Tests

`eutubephone/src/test`, plain JUnit on the JVM, run by `build.sh` before
the app is assembled (`:eutubephone:testStfdroidDebugUnitTest`):
`HomeModelTest` (18), `SearchModelTest` (11), `PlayerModelTest` (22), with
`FakeData` (answers when the test says so, as the network does) and
`FakeEngine`. They cover the rules: batches, merging, no repeats, stale
answers dropped after a section or search changes, more-of-a-shelf never
looping, controls hiding, skip adding up and stopping at the ends, the bar.

Since the third pass the same run also holds the remote's and the sources'
rules (`RemoteModelTest` 38, `LoungeWireTest` 19, `JsonTest` 3,
`SourcesTest` 14, `FeedTest` 22, `FeedMediumTest` 2, `SourceModelTest` 9):
158 in all. What those built is in `remote.md` and `sources.md`; they are
beside the stages below, not one of them.

Round 4 (2026-12-04) brought the run to **221**: `CarrierPairingTest` 10,
`CarrierSessionTest` 15, `CarrierWireTest` 9, `CarrierSocketTest` 3 (a real
socket on 127.0.0.1), `CarrierTransportTest` 9 (the phone's whole remote
over that socket), `ArrangementTest` 14, `SourcesTest` now 17. What they
built: our own carrier and the link in the background (`remote.md` §8–§12),
pages inside eutube and our settings file (`sources.md` §7), the arrangeable
home (`home-grid.md`, last section). New screens: `PhoneArrangeActivity`,
`PhonePageActivity`, `tv/TvCarrierActivity` (the one screen of ours that is
for a TV); new adapters: `LinkService`, `CarrierFind`, `CarrierLog`,
`tv/TvCarrier`.

Round 5 brought it to **240**: `TilesTest` 9 (dragging tiles),
`TvPlayerTest` 8 (the plain player under a TV's remote),
`CarrierTransportTest` now 11 (a linked TV followed to a new address; a
liar refused). New view: `ui/ArrangeBoard` (home as a board of tiles).

What they do **not** cover: `SmartTubeData`, `PhonePlayback` and the
Activities. Those compile against SmartTube's real classes and are
otherwise unproven. SmartTube's build has Robolectric (4.6.1, in its own
modules' tests) but it predates the SDK level the app compiles against, so
it was not leaned on for view tests. `PhoneHomeActivity.dataOverride`
exists so a later instrumented or Robolectric test, or a preview build, can
put `FakeData` behind the real screens.

## 5. The stages to "as good as the TV app, on a phone"

1. **Browse, play, search with no account.** Built, above. First thing to
   do with it: run it on a phone and mend what the first real run shows.
2. **The player becomes SmartTube's `PlaybackView`** (§3). Brings their
   loader and recovery, SponsorBlock, resume and history, next video and
   autoplay, suggestions under the player, speed. Then our controls gain
   the buttons that go with them: quality, speed, captions, like, subscribe.
3. **`AppDialogView` for touch**: one bottom-sheet renderer for
   SmartTube's option lists. Unlocks every settings page, the video
   long-press menu, quality/audio/subtitle choice, the account chooser.
4. **Sign-in**: `SignInView` on a phone (the code and the address, with
   "copy code" and "open the page"). Then the signed-in sections join the
   chips: Subscriptions, History, Playlists, Notifications, My videos.
5. **Channels and playlists**: `ChannelView` / `ChannelUploadsView`; cards
   for creators and playlists; subscribe; search inside a channel. Links
   and shares from other apps open in the phone interface.
6. **Background play and picture-in-picture**: a media session and a
   playback notification (what eumusic's tile needs,
   docs/EUTUBE.md), audio with the screen off, PiP on leaving the player,
   the mini player while browsing. SmartTube has
   `BackgroundPlaybackService` and builds a media session in its TV
   fragment; the phone needs its own wiring of both.
7. **The home grid Jim asked for** (docs/GRID_PRINCIPLE.md): recommended,
   subscriptions, followed creators, one creator, a playlist, continue
   watching, search as **tiles the person arranges**, starting from a
   suggested arrangement that is today's home. `HomeModel` already treats
   home as a list of shelves from a data interface, so a tile is "a shelf
   with a source and a size"; the arrangement is the new part. It has to be
   written for Views here (hold to arrange, drag, resize, take off, put
   back, back to the suggestion, undo), following the family's edit-mode
   rules rather than its Compose code. On a phone the family seam
   (`eu-seam`, `com.eumeter.eutube.family`) can then offer a eutube tile to
   eumeter's home.
8. **Polish to the family's standard**: comments and live chat, shorts as
   an upright pager, gestures (swipe down to shrink, brightness/volume),
   tablets, light look as an option, accessibility, every text copyable.

## 6. Risks

- **Nothing has been run.** The first real start may show anything from a
  wrong padding to a crash in how SmartTube's services expect to be
  started (`SmartTubeData.boot` copies what their splash screen does
  first; the rest of their start-up is not run from the phone entry).
- **The service is a moving target.** YouTube changes; SmartTube answers
  with a release, often within days. Stage 1's player has none of their
  recovery, so until stage 2 it is the part most likely to stop working
  between releases.
- **Signing in as a TV on a phone.** SmartTube identifies itself to
  YouTube as a TV client. Whether that is accepted the same from a phone,
  and whether formats offered to a "TV" suit a phone screen and battery,
  is unknown until tried.
- **Two faces to keep working per SmartTube release.** The interfaces we
  stand on (`ContentService`, `ExoPlayerController`, later `PlaybackView`)
  are theirs and can change shape. `apply.py` stops if a class we build on
  is gone; a changed method stops the build at compile time. That is the
  price of following them, and it is paid in the layer, not in their code.
- **Old libraries.** Their ExoPlayer is a 2019 fork and their AndroidX is
  pinned old. Modern phone features (predictive back, edge-to-edge,
  Material 3, Compose) are not free here.
- **Size.** The universal APK is about 60 MB; the phone interface adds
  little, but both faces ship in every install.
- **What the app is.** It plays YouTube without YouTube's app. SmartTube's
  README asks people to follow their country's rules; how eutube is given
  out is Jim's call (docs/EUTUBE.md).
