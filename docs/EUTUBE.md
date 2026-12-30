# eutube — notes

Status: **layer built, phone interface stage 1, the first half of stage 2,
and (2026-12-07) settings, a card's menu, background play, the small window
and Follow built, never run**. `eutube/` holds a thin layer over SmartTube 32.99s (32.87 until 2026-12-27; their
source beside this repo, not in it). One debug APK holds both faces:
SmartTube's TV interface in the family's colours, and a touch interface of
our own for phones (browse, play, search, no account yet; since the third
pass also the phone as a TV's remote, and the person's own sources beside
YouTube; since the sixth pass the phone player goes on where a video was
left, plays the next, offers quality, speed, captions and SponsorBlock over
SmartTube's own settings, and publishes a media session; since the seventh
pass it has a settings screen, a menu on every card, a channel screen with
Follow, picture-in-picture and, when turned on, sound in the background). It
builds, and its rules pass 349 tests on the JVM (fake data, and for our own carrier a real
socket on 127.0.0.1).
**It has not been installed or opened on any device: no screen of it has
been seen.**
**Mark: T7 (Jim, 2026-12-04)**, wired in as the launcher icon and on the
TV banner. Rules for working on it:
`eutube/CLAUDE.md`; the phone plan: `eutube/docs/phone.md`.

## What it is (Jim, 2026-12-04)

> "basically smarttube beta is absolutely brilliant, we want to clone it to be
> our own version to play with and customize but their root for sure. stylized
> to eumeter tones and visuals etc. using a customizable home grid for like
> recommended, followed creators, so on so forth would be awesome to bring
> into theme. customizable grids belong everywhere really. modular software
> usage it all integrates nicely its all tiles you can then store anywhere."

## What that fixes

- **SmartTube is the root.** Our own version built on theirs, to play with
  and customise; their work stays the base and is credited as such. This is
  the same shape as eubrowser (Firefox), eumail (Thunderbird) and euoffice
  (Collabora): upstream source kept outside this repo, a thin layer of ours,
  its own `eutube/CLAUDE.md`.
- **The family look**: eumeter's tones and visuals, dark by default.
- **A home grid the person arranges**: recommended, followed creators and so
  on as tiles, a suggested arrangement that can be changed
  (`docs/GRID_PRINCIPLE.md`).
- **Tiles that can live anywhere.** A eutube tile (a creator, a playlist,
  what is playing) can be put on eumeter's home or another family grid when
  the person asks, through the seam, like every other family app.
- The wider point Jim made: customisable grids belong in every app, and
  the family is modular, everything a tile that can be stored anywhere.

## What is built (2026-12-04)

Jim said to start. The first pass is identity and look only; the detail,
edit by edit, is `eutube/docs/layer.md`.

- **SmartTube's source** cloned beside the repo at
  `~/Documents/GitHub/eutube-smarttube/` (with its submodules
  MediaServiceCore and SharedModules), pinned to tag **32.87**, commit
  `81ddec7b24860f1720778c23683c5df1bea47042` (2026-12-01): the newest tag
  that day, on SmartTube's beta line (their stable line's newest tag was
  `32.80s`). **Moved 2026-12-27 to `32.99s`**, commit
  `c056940aa7074b767f610992f6b4c1b0c6f49c24` (2026-12-17; `32.99` is the same
  commit): see "The pin moved to 32.99s" below.
- **`eutube/android/apply.py`**, the layer: resets that tree to the pin,
  then makes each named edit, stopping by name if SmartTube moved the text.
  - app id `com.eumeter.eutube`, so it installs beside a real SmartTube;
  - the name "eutube" everywhere the app shows a name;
  - the family's colours as one more colour scheme, "eumeter", the default,
    with the tones read from eu-look's `EuPalette.kt`; SmartTube's own
    schemes stay selectable;
  - no self-update (below);
  - About: "Built on SmartTube", a link to their project, their licence
    text;
  - SmartTube's logo replaced everywhere: by eutube's mark (T7, below) as
    the launcher icon, the TV-channel picture and on the TV banner; the
    logo in the corner of SmartTube's home screen is empty.
- **`eutube/android/build.sh`** builds a debug APK of SmartTube's F-Droid
  flavour under the machine-wide build lock. It built on 2026-12-04:
  `eutube/android/out/eutube-arm64-v8a.apk`, `-armeabi-v7a`, `-x86`,
  `-universal` (not in git). Looked at only from outside (package
  `com.eumeter.eutube`, label "eutube", version 32.87, the eumeter colours
  and the empty update list are in it, signed with the Android debug key).
- **Not done**: the home grid (plan in `eutube/docs/home-grid.md`), anything
  through the family seam, a media session check for eumusic (the phone player has one since
  2026-12-06, below), a release build. **Nothing has been seen running.**

### Jim's answers (2026-12-04) and the second pass

- **Phone**: "eutube would love to make the mobile version 100p amazing if
  we can get it up to level." A phone (touch) eutube is wanted, to a high
  standard; the TV side stays as built.
- **Beta or stable line**: "either way really". The pin stays where it is
  (32.87, beta line).
- **TV banner**: plain text "eutube" on the banner until a mark is chosen
  (family tones, lowercase, no invented symbol). Done:
  `eutube/android/banner/`, Noto Sans Regular in `#E4DACD` on `#0D0A08`.
  Mark candidates are drawn separately (`eutube/art/`, `docs/marks/`); none
  is wired into the build. (Superseded the same day by the mark, next.)
- **Mark: T7 (Jim, 2026-12-04)**, chosen from the sheet
  `docs/marks/new-apps-candidates-2026-12-04.png`: the tube set in outline,
  its aerials in dots, play on the screen. His reason, for every later
  mark: "all logos use the colour tone but also a balance of the dots and
  icons. always some icon element, some dots playing a role." Wired in
  from the one file `eutube/art/mark-T7.xml`: the launcher icon (the
  family's rounded `#0D0A08` tile as a picture; an adaptive icon from
  Android 8), the TV-channel picture, and the TV banner with the name
  beside it. How, file by file: `eutube/docs/layer.md`. Checked in the
  built APK from outside; not seen in any launcher.

What the second pass built, in full in `eutube/docs/phone.md`:

- **What SmartTube gives a phone, read from its source.** Its data layer
  (MediaServiceCore) and its whole `common` module (presenters, the chain
  of player controllers, the ExoPlayer engine, settings) have no leanback
  in them. What is welded to TV is the screens: every one of them is a
  leanback fragment moved by a remote. So a phone eutube is new screens
  over their unchanged data and engine, not a rewrite of the app.
- **A module of our own, `:eutubephone`** (`eutube/android/layer/eutubephone/`),
  laid into SmartTube's build by `apply.py` at the cost of five small edits
  to their files. Plain Android Views in Kotlin, not Compose: SmartTube's
  build pins AndroidX older than Compose accepts, and lifting those pins
  would change how their modules build on every release we follow (decided
  from the build files; a Compose build was not tried).
- **One app, one icon.** The ordinary launcher opens our phone home; on a
  TV, or a screen without touch, it hands over at once to SmartTube's
  interface, which keeps the TV launcher's entry. The app no longer says
  leanback is required, so a phone is offered it.
- **Stage 1 screens**: home (sections that need no account as chips: Home,
  Trending, Music, News, Gaming, Live, Sports; shelves as rows that scroll
  sideways or one grid of cards), search (suggestions while typing, results
  as cards), player (SmartTube's engine; upright with the details below,
  turned or by button full screen; tap for controls, drag the bar, double
  tap a side to skip ten seconds and taps add up, double tap the middle to
  pause). In the family's tones from eu-look.
- **Tests**: the rules behind the three screens are pure Kotlin and run on
  the JVM with fake data and a fake player: 51 tests (home 18, search 11,
  player 22), run by `build.sh` before the app is assembled; all pass.
- **Verified**: it compiles; those tests pass; read from outside, the APK's
  launcher entry is `PhoneHomeActivity`, its TV launcher entry is
  SmartTube's `SplashActivity`, and leanback is marked not required.
- **Not verified, at all**: the adapters onto SmartTube's services and
  engine (`SmartTubeData`, `PhonePlayback`) and the three screens have only
  been compiled. Whether home loads, a video plays, a layout looks right,
  or a TV still opens SmartTube's interface through our entry is unknown
  until it is run on a phone and a TV.
- **Left out of stage 1 by name**: channels and playlists (cards that are
  not a video are not shown yet), anything signed in, SponsorBlock, history
  and resume, quality and speed, next video, background play, settings on
  the phone, links from other apps (they still open the TV interface). The
  stages that bring them, mostly by putting touch faces on SmartTube's own
  presenters: `eutube/docs/phone.md` §5.

### The third pass: remote control and the person's own sources

Jim, 2026-12-04: "ofc with eutube we also would like to ensure
cross-device remote control usage is handy. could even consider broadening
past youtube to any sites users might want to custom-put-in. not endorsing
or prohibiting any use just opening up its possibility space. but thats
many big tasks i just said at once so do what you can."

Both have a first stage built and the rest written down:
`eutube/docs/remote.md`, `eutube/docs/sources.md`.

- **Remote control.** SmartTube is a *receiver* only: it speaks YouTube's
  "lounge" protocol as a screen (`LoungeService`, `RemoteController`,
  `DialServer`, Settings › Remote control), so YouTube's phone app can
  already drive eutube on a TV. It has no sender. Built: the remote's
  rules (`core/Remote.kt`: linked TVs, linking by the TV's code, "Play on
  TV" that waits for a link, queue, play/pause/seek/volume/next/stop,
  position between reports), the lounge spoken from the remote's end
  (`core/LoungeWire.kt` pure text, `data/LoungeRemote.kt` the asking), a
  "Play on TV" screen, a button in the player and a hold-menu on every
  card. **The joining half of the protocol is not in SmartTube's source
  and is unverified**; the first real try against a TV will show.
- **Past YouTube.** A source is an address the person puts in; nothing is
  listed, endorsed or blocked. Built: the list and its store, a feed
  reader of our own (RSS, Atom, podcasts, PeerTube-shaped feeds, YouTube's
  own channel feeds), a page's feed found from the page, sources as chips
  on home after YouTube's, "Your sources" (add, change, order, remove),
  an entry with a direct media address played by SmartTube's engine, and
  everything else opened in the person's own browser (no app named). A
  "Page" source is just a tile that opens there. Extractors per site are
  not built and not proposed.
- **Tests**: 107 more, 158 in all (remote 38, lounge text 19, JSON 3,
  sources 14, feeds 24, source model 9; with home 18, search 11, player
  22), all on fakes and hand-written fixtures, run by `build.sh`; all
  pass. No request was made to YouTube or any site from this machine.
- **Verified**: it compiles against SmartTube's real classes; the tests
  pass; the built APK names the two new screens. **Not verified at all**:
  `LoungeRemote`, `WebFetch`, `PhonePlayback.openUrl` and the new screens
  have only been compiled.
- **SmartTube's own files**: no new edit. `apply.py` gained checks that
  the receiver's words the remote relies on, and the engine's
  `openUrlList`, are still there.
- **New for the app**: the phone interface itself now makes requests, to
  `youtube.com`'s lounge while a TV is being linked or controlled, and to
  addresses the person added when they open or refresh that source.
  Nothing in the background.

### The fourth pass: our own carrier, the background link, arranging

Jim, 2026-12-04, answering the third pass's questions: "carrier ideally
can do more than just youtube but be very safe. think for yourself how
please. background link yes. didnt understnd re pages but think for
yourself be smart and try your best bet. customizable of course. always eu
theme grids and customizability. ill be able to do the tv and phone test in
a week or so, for now develop as far as you can pre-test."

He left the how to us, so **everything below the quote is the lead
session's choice (and in details the builder's), recorded as defaults he
may change**, never as his words:

- **A carrier of our own** (`eutube/docs/remote.md` §8): eutube ↔ eutube on
  the local network, for a YouTube video or any http(s) media address, no
  server between. Off by default; bound to the local address; paired once
  with the person at both screens comparing six digits; every message
  encrypted and authenticated; a closed vocabulary checked field by field
  on the TV; strangers get nothing; the TV lists its paired phones and can
  turn any away. The design is the family's device-link crypto
  (`eu-common` `LinkCrypto`), written again because eutube cannot depend
  on this repo's modules. The threat model is in remote.md §8. The lounge
  sender stays for TVs that are not eutubes.
- **The link in the background** (remote.md §9): a foreground service with
  a notification (play/pause, next, stop, disconnect) and a media session
  standing for the linked TV; it says so when the link ends by itself.
- **Pages** (`eutube/docs/sources.md` §7): a Page source opens inside
  eutube in a closed-down page view, "Open in browser" always one tap
  away; per source: in eutube, in my browser, ask each time. Nothing is
  scraped.
- **Home is arrangeable** (`eutube/docs/home-grid.md`, last section):
  YouTube's sections and the person's sources as equal places; move, put
  first, hide, show, rows or grid; it starts exactly as it was; a way back
  to the suggested arrangement. Our settings (sources, arrangement) as a
  file of our own, because SmartTube's backup does not take them; linked
  TVs are not in it.
- **Undo** after removing a source or forgetting a TV (both still ask
  first), and a **first-test checklist** with a debug log that holds no
  keys, codes, ids or addresses (remote.md §10).

State: 221 JVM tests pass, including the carrier over a real socket on
127.0.0.1 and the phone's whole remote over it; the APKs build. **Nothing
has run on a TV or a phone.** The TV's hand-over to SmartTube's player, the
discovery, the notification and every screen are compiled only (remote.md
§11 says what is weakest).

### The fifth pass: the gaps closed before the device test

Asked by the lead session, from Jim's "always eu theme grids and
customizability" and "develop as far as you can pre-test". Built, and
like everything else never run on a device:

- **Arranging on home itself, as tiles**: hold a place and home becomes a
  board; tiles are dragged to their place, with put first, hide/show and
  rows-or-grid on each tile, Done, and the way back to the suggested
  arrangement with undo. The list screen stays as the route by buttons
  (`eutube/docs/home-grid.md`, round 5).
- **The plain player under a TV's remote**: OK, left/right with
  hold-to-accelerate, media keys, Back to stop, title and bar on the
  picture (`eutube/docs/remote.md` §15).
- **A linked TV that changed address is followed** by the id it announces,
  with the key kept from pairing; what cannot prove the key is refused
  and said so (§14).
- **"Ask each time"** is a small chooser.
- **Notifications**: the APK really targets Android level 34 (an earlier
  note said 27, wrongly), so eutube now asks itself, once, the first time
  a TV is linked; what happens on Android 13+ and 14+ is written out from
  the platform's rules, unverified (§13).
- **Queued YouTube videos and "next"**: read in SmartTube's source; the
  queue is what "next" takes (§16). Nothing changed.

240 JVM tests pass; the APKs build.

### The sixth pass: the phone player to SmartTube's standard (2026-12-06)

The plan's next stage that needed no decision. In full:
`eutube/docs/phone.md` §4b. It builds, its rules are tested on the JVM with
fake data, and it has never been installed or opened on any device.

- **A media session** for the phone player (title, channel, the card's
  picture, length, place, speed; play, pause, seek, next, previous, stop),
  through the platform's own `MediaSession`. Active only while the player's
  screen is up; no notification, no service, no permission, nothing new in
  the manifest.
- **Resume, next and previous, "when it ends", quality, speed, captions,
  SponsorBlock**, each over SmartTube's own store, setting, engine or
  service client, so the TV face and the phone face remember the same.
  Touch: previous and next beside play, and one button that opens a sheet
  for the rest.
- **Not by the planned road yet**: the player is not SmartTube's
  `PlaybackView`, because their controller chain needs their dialogs
  (stage 3) and starts their cast receiver by itself. What their
  controllers decide is written again as tested rules that name them;
  their recovery from a failing stream is still missing.
- **New requests, as SmartTube's TV face makes them**: a video's details
  when it is opened, and, while SmartTube's SponsorBlock switch is on
  (their default), that video's marked parts from SponsorBlock's server.
  YouTube's own watch history is not written.

70 more tests, 310 in all; the APKs build.

### The seventh pass: settings and menus, leaving the player, Follow (2026-12-07)

Jim, 2026-12-07, on the open questions (docs/FOR_JIM_DECISIONS.md §1): mostly not
big deals; build ahead on best reasoning, then say what was done so he can
correct it. So U1 (settings and menus, then background play and
picture-in-picture; sign-in left alone, it needs a real account) and U5's
Follow button were built. **Every choice below is the builder's, his to
change.** In full: `eutube/docs/phone.md` §4c, `eutube/docs/sources.md` §8.
It builds, its rules are tested on the JVM with fakes, and **it has never
been installed or opened on any device.** Nothing was asked of YouTube,
SponsorBlock or any other service from this machine.

- **Settings** (the gear in home's bar): one page in six groups with a
  field that finds a row. Playing: quality, speed kept, captions, play the
  next by itself, when it ends, SponsorBlock and which kinds are skipped,
  all SmartTube's own settings, **each starting where SmartTube has it**
  (next video on, SponsorBlock on). Leaving the player. TVs. Your sources
  and home. Kept on this phone: watched videos, places to go on from,
  hidden videos, the queue, pages' cookies, each counted and cleared by
  itself, asked first. About, with the credit.
- **A card's menu**, on the card's face (three dots) and by holding it:
  Play next, Add to queue, Play on TV, Share (the system's chooser), Copy
  link, Open channel, Open in browser, Hide, Remove from watched.
- **A channel screen** (plain: its shelves, Follow, share, copy, browser).
- **Picture-in-picture**, on by default: going home or to another app while
  a video plays keeps it in a small window, where Android offers one.
- **Sound in the background**, off until the person turns it on once (the
  player's sheet or Settings): screen off or app left, the sound goes on,
  with a media notification on the player's own session. The next video
  follows there too, by the same switch (2026-12-29).
- **Follow**: a channel's public feed added to the person's own sources,
  fetched only when opened.
- **The manifest**: the player says it supports picture-in-picture; one
  foreground service of ours of the media-playback kind, under permissions
  SmartTube's manifest already asks. **No permission added; no wake lock
  taken**, which may matter for long listening with the screen off on some
  phones: untested. (The built app already holds `WAKE_LOCK` through
  SmartTube's WorkManager library, so taking one later needs no new
  permission: Jim's call.)
- **SmartTube's own files**: no new edit. `apply.py` gained one check (their
  two foreground-service permissions are still asked).
- **Changed for what was there**: headphones pulled out now pause the phone
  player; there is one player at a time; the player's buttons under the
  title are drawn again for each video; cards have three dots; the phone's
  queue survives opening something else.

39 more tests, 349 in all; the APKs build.

Choices Jim may want to change, one line each:

1. Picture-in-picture is on by default; Back still closes the player (it
   does not shrink).
2. Background sound is off until chosen once, then stays on.
3. In the background a video's end stops the sound; "Go on to the next
   video in the background" is a separate switch, off.
4. Closing the small window stops playback even with background sound on.
5. "Hide" is this phone's own list, not YouTube's "not interested" (that
   needs an account); Settings shows hidden videos again.
6. "Watched videos" and "Places to go on from" are cleared separately.
7. Quality in Settings is a ceiling ("Up to 1080p"); SmartTube's own pick
   for the device stays until it is changed (often up to 2160p).
8. The settings groups are named Playing · Leaving the player · TVs · Your
   sources and home · Kept on this phone · About, in that order.
9. Follow names the source after the channel and sits on the channel screen
   and under the player's title; "Following" pressed asks before removing.
10. A kind of marked part turned on in Settings is "skipped with a word
    said" (SmartTube's default for a kind); "ask" stays settable on the TV.
11. The playback notification is there from the first play while background
    sound is on, also while the player is on screen.
12. The phone interface's own new settings (the three "leaving" switches,
    hidden videos) are not in the settings file of Your sources.

### The eighth pass: nothing on Home; Play on TV made plain (2026-12-08)

Jim, 2026-12-08, from his phone, the first words from a real run:
"eutube nothing on home or most pieces"; "play on tv should be less intense
info overload and make it easy to set up easiest one almost auto";
"YouTube on phone and smart tube beta on TV detect one another no set up
needed- between YouTube and smart tube and eutube I don't see why we can't
have it be that easy".

Built, tested on the JVM (403 tests), **not seen on a phone or a TV, and
nothing spoke to YouTube or to a TV from the machine it was written on**.

- **Nothing on Home** (`eutube/docs/phone.md` §4d). Cause, read from
  SmartTube's source: the phone face had no sign-in, YouTube gives a
  signed-out visitor no Home (SmartTube's own TV face starts such a person
  on Music for that reason), SmartTube's service ends an empty answer, a
  refusal and a refused connection the same silent way, and the phone face
  showed all of it as "Nothing here". Fixed: **sign-in on the phone**
  (SmartTube's own, with the code, Open the page, Copy code; Settings ›
  Account), and **every blank place now says why and offers the next step**
  (Sign in, Try again), counting what it left out as not a video.
- **Play on TV** (`eutube/docs/remote.md` §17 to §19). The phone now
  **finds TVs on the Wi-Fi the way YouTube's app does** (DIAL), only while
  that screen is open, and links one with a tap: no code. The screen is the
  TVs by name, linked ones first; everything else (TV code, eutube's own
  link, rename and forget, notes, the log) is behind one More. With a video
  waiting and exactly one TV answering, it goes there by itself. **No
  permission was added**: what it needs SmartTube's manifest already has.

Choices made, his to change:

1. Sign-in sits on an empty Home and in Settings, not on first start.
2. One TV found and a video waiting links without a tap.
3. The network is looked at each time Play on TV opens, and on "Look
   again"; never otherwise.
4. eutube's own carrier moved under More.
5. A TV linked by being found is asked again on the network when it
   answers there, so a changed screen id is followed.

For him to decide (`remote.md` §19): **should eutube on a TV show itself
in the cast list by default?** Today, as in SmartTube, the TV answers only
after Settings › Remote control and "Show in YouTube cast list (DIAL)" are
turned on there; that is the one piece of setup left between two eutubes.

### The ninth pass: a button that moves the subtitles (2026-12-14)

**Put right on 2026-12-23**, see "Subtitles: three places and a way to move the
third" near the end of this file. What follows is what was built then: its round
left the bottom out and it had no way to set a place.

Jim: "on eutube tv: sometimes subtitles and in-video captions overlap and
cant see real captions blocked by subtitles saying foreign language playing,
should have in quick place, like next to the on/off button, should have a
move location of subtitles button that rotates between where you were, and
top/bottom if werent there."

**TV.** In the player's row of buttons, right after SmartTube's subtitles
button (and shown whenever that one is), a button of ours, "Move
subtitles". Each press takes the subtitles to the next place: where the
person set them, then the top, then the bottom, then back; a place their
own setting already is, is left out (bottom by default, so: top, back).
It takes effect at once, a short message says which place ("Subtitles:
top"), and the row stays up so another press is one click away.

**It turns SmartTube's own setting** (Jim, later the same day: "why are
you doing your own thing instead of building on what our baseline smarttube
beta allows"). SmartTube already places subtitles by its "Subtitle bottom
shift" list (0 to 97.5 % in steps of 2.5; under a long press on the
subtitles button, and in Settings); it has no named top or bottom. The
button now sets that very setting through SmartTube's own setter: the top
is its 80 %, the bottom its 10 % (its default). So the place is saved as
SmartTube saves it (it stays after a restart), its list shows the value
chosen, and a value picked in that list is simply where the subtitles are,
and the person's new own place for the round. The first build had kept a
separate place of ours over the setting, which its list did not show; that
is gone, with the edit of SmartTube's SubtitleManager. Ours is only the
memory of where the person had them before the first press. The button's
picture is drawn in code in the weight of the row's other icons (a screen,
a line of subtitles, an arrow up and down); the mark is untouched.

**Phone.** The player's settings sheet has "Captions place" right under
"Captions": Bottom / Top, one tap, at once, lasting the same way.

Files: `android/layer/common/…/subtitles/SubtitlePlace.kt` (the rules),
`android/layer/smarttubetv/…/eutube/tv/SubtitlePlaceAction.java` (the
button), two lines of SmartTube's through `apply.py` ("subtitles: …"),
the phone's row in `PhonePlayerActivity`. Tests: `SubtitlePlaceTest` (JVM).
**Compiled and its rules tested; never seen on a TV or a phone**: that the
top place clears a video's own captions for two-line subtitles, how the icon
sits beside its neighbours and that the remote reaches it are unseen. For
Jim to say after seeing it: whether 80 % is the right top, and whether a
move should rather end with the video.

### The self-updater

SmartTube checks a JSON on its own GitHub releases at every start and offers
to download and install its APK. eutube is built from SmartTube's F-Droid
flavour, which has no update address; the layer also hands the updater an
empty list, ends a check at once, and takes the two update entries out of
About. eutube is updated by building a newer SmartTube with the layer.

## SmartTube's licence and terms (read 2026-12-04 at the pin)

- **Licence: MIT**, file `LICENSE` at the root of their repository (the same
  text is in `.reuse/dep5` and in both submodules). In full, the grant and
  its one condition:

  > "MIT License
  >
  > Copyright (c) 2020-present yuliskov
  >
  > Permission is hereby granted, free of charge, to any person obtaining a
  > copy of this software and associated documentation files (the
  > "Software"), to deal in the Software without restriction, including
  > without limitation the rights to use, copy, modify, merge, publish,
  > distribute, sublicense, and/or sell copies of the Software, and to permit
  > persons to whom the Software is furnished to do so, subject to the
  > following conditions:
  >
  > The above copyright notice and this permission notice shall be included
  > in all copies or substantial portions of the Software."

  A renamed, modified version is allowed. The condition is met by shipping
  their licence text in the app (Settings › About).
- **Forks, names, branding**: their README and repository say nothing about
  forks, about what a derived version may be called, or about their name
  and logo. There is no trademark notice. The layer still ships neither
  their name nor their logo as ours, and credits them in About.
- **Their code expects modified builds**: an app id it does not know gets a
  short About titled "<name> MOD" (`AboutSimpleSettingsPresenter`).
- **Where to get it**: "Do not download SmartTube from any app store, APK
  websites or blogs; these were uploaded by other people and may contain
  malware or ads. SmartTube is not officially published on any app store."
  (An F-Droid build exists, linked at the top of the same README.)
- **Update channel**: "The app has a built-in updater with changelog." No
  request is made of derived versions about it.
- **Donations**: "If you want to support my developments you are welcome to
  buy me a cup of coffee :)" with PayPal, Patreon and coin addresses. Their
  long About shows these; eutube's short About does not.
- **Liability**: "We take no responsibility for the use of our tool, or
  external instances provided by third parties. We strongly recommend you
  abide by the valid official regulations in your country." The README then
  quotes a clause numbered "16. Limitation of Liability" in the wording of
  the GNU GPL, although the licence file is MIT. Read as a disclaimer, not
  as a second licence; noted because it is odd.
- **Their security note** (top of the README): "My development environment
  was infected by unknown malicious software, as a result of which a few
  builds may have been affected." That is about their released APKs. eutube
  is built from their source, not from their APKs; the source at the pin
  has not been audited by us.
- **Third parties inside it**, each under its own licence, not read in this
  pass: ExoPlayer (Amazon's port), a patched AndroidX leanback and fragment,
  ChatKit, J2V8, Cronet, Glide and others; services it talks to besides
  YouTube: SponsorBlock, DeArrow, Return YouTube Dislike, and a QR-code
  service (`api.qrserver.com`) for showing links.

## What SmartTube supports (the phone / TV question, answered above)

- Their README: "SmartTube is a free and open-source media client for
  Android TVs and TV boxes." "Not supported: Smartphones …". "Though this
  app technically runs on smartphones and tablets, it is not optimized for
  such and offers no official support!" "**Touch input is not supported.**
  Mouse/touchpad scrolling neither." "**There will not be a phone
  version.**"
- The manifest requires `android.software.leanback` and declares a
  touchscreen as not required; the launcher entry is for both the TV
  launcher and an ordinary one. The interface is AndroidX leanback
  (D-pad focus, rows, a side list).
- So SmartTube itself is a **TV app** and stays one in eutube. The phone
  eutube is a touch interface of our own over SmartTube's data layer
  (MediaServiceCore) and engine: started 2026-12-04, stage 1 of 8
  (`eutube/docs/phone.md`). (As first written here, before the answer: "a
  different and much larger piece of work than this layer". It is.)

## Open questions for Jim

Answered 2026-12-04 (above): phone as well as TV; plain-text banner until
the mark; beta or stable either way.

1. **The mark.** Answered 2026-12-04: T7, wired in (above). Still yours:
   whether the mark also goes in the corner of SmartTube's home screen
   (empty today).
2. **Try it on your phone?** Stage 1 has never been run. Nothing is
   installed unless you ask; the first run is what turns it from "compiles"
   into something to mend and build on.
3. **What comes first after that**: the plan goes player to SmartTube's
   standard (SponsorBlock, resume, quality, next video), then settings and
   menus, then sign-in with subscriptions and history, then background play
   and picture-in-picture, then the home grid of tiles. If signing in or
   background play matters more to you day to day, say so and it moves up.
   (2026-12-07: settings and menus, background play and picture-in-picture
   were built ahead, the seventh pass above. Sign-in is next and needs a
   real account.)
4. **One icon, two faces.** The same app is SmartTube's interface on a TV
   and ours on a phone, chosen by the device. Should a phone also be able
   to open the TV interface (for a phone plugged into a television, or a
   tablet with a remote), from a setting?
5. **SmartTube's donation addresses**: show them in eutube's About (credit
   that reaches the author) or leave About as it is?
6. **"Enable voice search"** in About installs SmartTube's own bridge app
   from SmartTube's releases. Keep, hide, or decide after it is tried?
7. **Android 5.0 floor**: the F-Droid flavour was chosen because it has no
   crash reports and no updater; it needs Android 5.0 or newer (their other
   flavours go back to 4.2). Any TV in mind older than that?
8. **Signed in to YouTube under a new app id**: SmartTube signs in as a TV
   device with a code. Whether Google treats eutube's build, or a phone
   doing it, any differently is unknown until it is run. (The phone face
   can sign in since 2026-12-08; this is the first thing that run shows.)
9. **How it is given out** and under what release key: still open, as below.
10. **Remote control** (five questions, `eutube/docs/remote.md` §7): is
    speaking YouTube's lounge as a sender fine as the first carrier; a
    carrier of our own (an open port on the TV, local network, for your own
    sources and no server between); the link staying in the background;
    the computer as a remote; who may link.
11. **Your own sources** (six questions, `eutube/docs/sources.md` §6):
    fetch only when opened or also in the background; http as well as
    https; extractors never or a helper slot; pages in your browser or
    inside eutube; order against YouTube's sections; a "Follow" button
    that adds a channel's feed (built 2026-12-07).

12. **Round 4's defaults to confirm or change** (`eutube/docs/remote.md`
    §12): any http(s) media address over the carrier or YouTube only; the
    code compared rather than typed; pairing only while the TV's settings
    screen is open; the TV announcing itself on the network while on;
    linked TVs left out of the settings file; forget/remove asking AND
    offering Undo.
13. **After the first TV + phone test** (remote.md §10): send both logs.
    Since 2026-12-08 the test has a step 0 that needs nothing of ours on
    the TV: does the phone find the TV by itself (remote.md §17).
14. **The phone player's defaults are SmartTube's** (phone.md §4b): the
    next video plays by itself at the end, and SponsorBlock is on, which
    asks SponsorBlock's server about each YouTube video opened. Both are
    one tap in the player's sheet. Keep SmartTube's defaults on the phone,
    or start a phone with either off?
15. ~~eutube on a TV in the cast list by default?~~ Yes, since 2026-12-16
    (below).

## Built 2026-12-16: home, finding the TV, the computer as remote

- **The phone's home is a page of tiles** (Recommended, New from people you
  follow, the people, History, your sources), three sizes, arranged on the
  same board; **the TV's home is rows the person chooses** ("What Home
  shows": hold Home in the side list, or Settings, User interface).
  `eutube/docs/home-grid.md`, the last two sections.
- **A TV with eutube is found with nothing set up on it**: its place in the
  cast list is on from the first start, once (`remote.md` §17, §19).
  Android asks the TV's person for "display over other apps" before a video
  sent from a phone may open eutube when another app is in front.
- **The computer is a remote too**, in eubrowser (`remote.md` §5).
- **The opening shows its line** like the other apps ("know thy screen").

Built and tested on the JVM and against stand-ins; never run on a TV.

## Still to settle

- **How it is given out.** An app of this kind is installed from a file, not
  from the Play Store; that is separate from the Play Store plans for the
  rest of the family (`project_play_store_readiness`). Any public source goes
  under jimbonesgit, never the private account.
- **eumusic** controls whatever plays through the system's media controls.
  Both players now publish a media session: SmartTube's TV player
  (`PlaybackFragment` with `MediaSessionConnector`) and, since 2026-12-06,
  the phone player (`data/PlayerSession`, rules in `core/SessionRules`:
  title, channel, picture, place, speed; play, pause, seek, next,
  previous). Never tried against anything that reads sessions. The phone's
  is active while the player's screen is up and, since 2026-12-07 when the
  person turned background sound on, while the sound goes on behind it,
  with a playback notification (`eutube/docs/phone.md` §4c). (eumusic is for the same device; what
  carries control to another device is `eutube/docs/remote.md` §4.)
- Mark: T7 (Jim, 2026-12-04), chosen from a candidate sheet beside the family.

## The desktop screen (2026-12-17)

`./install-desktop.sh eutube` puts a TV screen on the computer, for an external monitor driven by the phone's remote.
What it is, and what is not proven: `eutube/docs/remote.md` §20.

## Films and series (2026-12-17)

Netflix, Disney+ and every other service the catalogue knows, in eutube's own search on the phone, the TV and the computer; a
title opens in the service's app (on the computer, its own page). Built, never run on a device: `eutube/docs/films.md`.

## A window on the computer; finding the TV (2026-12-20)

- The computer: "shouldnt force jump to full screen like it does, the logo doesnt show". eutube is an ordinary window now, with
  its mark, a start page and YouTube's ordinary page; the TV screen is a mode. Causes, and what is not proven: `eutube/docs/desktop.md`.
- The phone: a SmartTube TV that YouTube's app listed was not found. The look is wider and the TV's code is on the plain screen;
  SmartTube answers no look while its own switch is off: `eutube/docs/remote.md` §21.

## Looking around films; a found TV that did not link; the whole TV; VPNs (2026-12-21)

Jim, 2026-12-20 (docs/SWEEP_2026-12-20.md J33 to J35). Built, tests pass on the JVM and against stand-ins on this computer.
**None of it was tried on a real TV or phone**, and neither YouTube, the film catalogue nor any service was asked anything.

- **Films and series can be looked around in**, on the phone (a page of its own with chips), the TV (ready searches, and any
  such words by voice) and the computer (the strip opens on what is popular, with chips): by kind, film or series, years,
  language, service, what is popular, new or best. Words like "comedies" or "animated films from the 90s" are understood
  everywhere a film is searched. `eutube/docs/films.md`, "Looking around".
- **"It detected but could not reach"**: an Android TV answers for itself as well as for the app on it, and the TV's own
  answer never links. One TV is one row now, the app is asked first, and where YouTube will not link there is a way that
  needs nothing of YouTube. `eutube/docs/remote.md` §23.
- **The phone is the remote of the whole TV** (Android TV, Google TV): arrows, OK, back, home, volume, power, typing, any app,
  with nothing installed on the TV and no new permission. What other TVs would need: `remote.md` §24.
- **VPNs**: the phone's links to a TV in the room go by the Wi-Fi itself, past a VPN on the phone; a TV with a VPN no longer
  listens inside its tunnel. Reaching a TV from another network was designed that day and put to Jim: `remote.md` §25, §26.

## A paired TV reached from outside its network (2026-12-21, later)

Jim, 2026-12-21, to the first question of `eutube/docs/remote.md` §26: "eutube definitely trusted tv/phone fine to reach
from out of network". Built as §25.1 recommended; all of it in `remote.md` §27.

- **On the TV**, under Remote control from eutube: **Away from this network**, off until turned on. Its page says what it
  opens, what the person must have (an address their own network gives out: a private network of their own, an IPv6
  address the router lets through, or the port passed on by the router) and what eutube does not do (no relay server of
  ours, no account).
- **On the phone**, Play on TV › More › the TV › **Away**: the addresses the TV gave for itself, and one's own.
- **Pairing stays consent at the TV's screen, on its own network.** From outside nothing unpaired is answered, not even to
  say eutube is there: a paired phone knocks with a proof only the two devices can make, and does not name itself.
- **A hostile pass** (an outsider who finds the port, replay, a stolen phone, a TV whose address changes, a TV that lies,
  a router that hides the sender) is written into §27 with what each gets; four things it found were fixed before this
  was committed (the greeting that would have named the program to a scanner, the phone's id in the clear, outside
  connections taking the room's places, an old phone ended by the new word).
- **eubrowser's remote on the computer** has "one TV, one row" too (`eubrowser/desktop/layer/tabs/eu-tv-wire.mjs`).

**Never tried on a TV, a phone, a router or a real private network.** Tests: the JVM and real sockets on 127.0.0.1 only.
Not built, and still Jim's to decide (§26, 2 to 4): Fire TV, a list of the TV's apps, the carrier on by default.

## The phone's search fields are the family's one (2026-12-22)

Jim, 2026-12-22: "one shared search field" (docs/FAMILY_UI.md §21, eu-look `EuSearchField`). The layer cannot compile
eu-look, so the same field is drawn by hand in one place, `eutubephone/…/ui/SearchField.kt`: a pill 56 dp tall, the
family's outline (the accent and a heavier line while the words have the focus, a finger's or a remote's), the search
glyph before the words, a quiet placeholder, a × that empties it once something is typed and leaves the field ready.
The three searches of the phone's screens take it: Settings' "Find a setting" (an underline before), the video search
(bare over a hairline before; the hairline went with it) and films and series (an underline before; the Search button
that stood after it went the same day, by Jim's yes, so the glyph shows once: the words are sent by the keyboard's
Search key, a real keyboard's Enter, or the action key of a TV's keyboard, which OK on the field brings up). What each finds is unchanged. Fields that are not searches (a code, a name, an address) stay
`Look.field`. A remote reaches the words, then the ×, which turns to the accent under focus; the pill itself is not a stop.

Seen on an emulator (the release build, airplane mode, arrow keys standing in for a remote): the three fields at rest,
under focus and with words; the × by finger and by key; arrows from the words to the ×, to the row below and back to
the words. Films and series without its button: words sent by the keyboard's Search key and by Enter. **Never tried on a real phone
or a TV**, so a TV's own on-screen keyboard has not been seen sending the words.

**Up reaches the words** (later the same day). Android sends an arrow key to what is nearest, and from below the field
that was Back (from the films page's text, from a card at the left) or the ×. The three pages stand on one `SearchPage`
(beside `SearchField`): up from anything below the field's row lands on the words; Back is one step left of them (above
them in Settings), the × one step right; nothing else is redirected. With words in the field the first up or down moves
the caret to the start or the end, as in any Android field, and the next one leaves. Walked with arrow keys on the
emulator on all three pages, with what airplane mode leaves on them (settings rows, the films page's text and Set it
up, the search's message and Try again); **not with cards or suggestions on the page**, which need the network, and
never with a real remote. These pages are not shown on a TV: there the launcher hands over to SmartTube's interface.


## The TV home: where we differ from SmartTube and why (2026-12-23)

Jim, 2026-12-23: eutube's front page on the TV looked "very music focused and not as good recommendations" beside
SmartTube's, neither signed in; and the rule: "home screen stuff any differences from smarttubes default should be
justified." Read from the layer (`eutube/android/apply.py`, `android/layer/`) and SmartTube's source at the pin (32.87),
with nothing asked of YouTube and nothing run. The layer changes 40 of SmartTube's files and one of its service's
(`git diff --stat` in the laid tree); every one that touches what Home shows or asks for is in this table.

| What | SmartTube at the pin | eutube | Why | Can it change what Home recommends? |
|---|---|---|---|---|
| Home's rows, signed out | YouTube's home as it comes (`getHomeObserve()`) | The same call, untouched (`TvHome.observe`: "if not signed, SmartTube's") | Nothing to justify: no difference | No |
| Home's rows, signed in (`apply.py` "TV home: its rows are the person's"; `layer/common/…/tv/TvHome.kt`, `HomeRows.kt`) | YouTube's home shelves in YouTube's order | YouTube's first shelf, then New from people you follow, People you follow, History, then the rest of YouTube's home; each can be moved or taken off ("What Home shows"), Playlists added | Jim, 2026-12-04: "a customizable home grid for like recommended, followed creators, so on" | Not what YouTube sends, only where its shelves stand: three rows of the person's own come between the first shelf and the rest. Signed out: nothing |
| Names over Home's rows (`apply.py` "TV home: the names over its rows") | YouTube's titles; "Suggestions" where there is none | The same, but our three rows are named | They are rows of ours and need a name | No |
| "What Home shows" (held on Home, and in Settings, User interface) | Not there | One entry in each | The way to the choice above | No |
| The country sent with every request, `gl` (`apply.py` "the country is where the device is"; `LocaleManager.java` in MediaServiceCore) | The country of the device's language (English (United States) sends US wherever the TV stands), or the one chosen in Settings, Language and country | Where the device is: the mobile network's country, the SIM's, else the country of the clock's time zone (a TV has only the last); the language's country only when none of these is known. A country chosen in Settings wins, as in SmartTube | Jim, 2026-12-20: "nothing should ever default to united states" | **Yes.** Signed out, YouTube's home is made for the country sent. A TV that speaks American English outside the United States gets another country's home in eutube than in SmartTube |
| The language sent, `hl` | The device's language, or the one chosen | The same, untouched | | No |
| The identity YouTube knows a signed-out viewer by (visitor cookie and id; `AppServiceCore.getAppInfo`, `RetrofitOkHttpHelper` "improve Recommendations for everyone") | Asked for once, kept in the app's own data, sent with every browse, next and watch-statistics request | The same code, untouched; but eutube is another app (`com.eumeter.eutube`) with its own data, so it has its own, new one | The app id is ours so eutube installs beside SmartTube and never over it (`eutube/CLAUDE.md`) | **Yes, and by itself.** What a signed-out viewer watched is learnt under this identity. SmartTube's has everything watched in it since it was installed; eutube's begins with nothing |
| Which section opens first (`BrowsePresenter.refreshSections`, theirs) | Home; but signed out with nothing ever played in this install it opens on **Music** ("Empty Home on first run fix") | The same code, untouched; a new eutube is exactly that case until one video has been played in it | SmartTube's own rule, kept | It is not Home that is music then: the app stands on the Music section |
| Shelves taken off Home (`filterHomeIfNeeded`, theirs: news, some sports and advertising rows) | Removed | The same, untouched | | No |
| Sections in the side list and their order | SmartTube's defaults | The same, untouched; nothing preset | | No |
| Client name and version, key, user agent, device model sent | SmartTube's | The same, untouched (`AppClient`, `AppConstants` are not edited) | | No |
| Sign-in, accounts, history sent or paused, content filters, SponsorBlock | SmartTube's defaults | The same, untouched | | No |
| The check for a newer SmartTube at start (`apply.py` "updater") | Asks SmartTube's release list | Never asks | eutube never offers SmartTube's APK (`eutube/CLAUDE.md`) | No |
| Name, mark, colours on the home screen (`apply.py` "name", pictures, "colour scheme: eumeter by default") | SmartTube's name and logo, its "Dark" scheme | eutube, the mark T7, the family's scheme (theirs all still there) | Jim, 2026-12-04: "stylized to eumeter tones and visuals" | No |
| Found by phones from the first start (`apply.py` "a TV is in the cast list from the first start") | Its switch starts off | Turned on once on a TV | Jim, 2026-12-08: "detect one another no set up needed" | No |
| Films and series, the person's own sources, our carrier, the remote of the whole TV | Not there | In the search, the phone's screens and the settings; none of them puts anything on the TV's Home or changes a request for it | docs/films.md, sources.md, remote.md | No |

**Nothing was put back**: every difference above has Jim's word or is no difference. One is his to look at again: the
order of the signed-in rows is a suggestion of ours, built to his 2026-12-04 words but never shown to him.

**What explains what he saw, both apps signed out**, most likely first:

1. **A new eutube opens on Music, not on Home.** SmartTube does this itself for an install that is signed out and has
   never played anything; SmartTube on that TV has played things and opens on Home. After one video played in eutube
   it opens on Home like SmartTube.
2. **eutube is a new viewer to YouTube.** Signed out, YouTube still learns from what is watched, under an identity
   each app keeps for itself. SmartTube's has its whole past; eutube's has none, so its Home is YouTube's general one
   (and that one is heavy with music). This alone would explain "not as good", and only use mends it.
3. **The country may differ.** If the TV's language is English (United States) and it stands elsewhere, SmartTube asks
   for the United States' home and eutube for the home of the country the TV's clock is in.
4. **The version.** eutube is SmartTube 32.87 (the beta line). Which SmartTube is on the TV is not known here.

Not knowable without the TV: which of these it was, and what YouTube does with a signed-out identity on its side.

**To tell in a minute, on the TV:** (a) when eutube opens, is Music or Home lit in the side list? Go up to Home and
compare that with SmartTube's Home. (b) In both apps, Settings, Language and country: choose the same country in each,
then look at Home again. (c) Settings, About in SmartTube: its version, and whether it is the beta or the stable one.
What still differs after (a) and (b) is the new identity.

## Subtitles: three places and a way to move the third (2026-12-23)

Jim: "i was extremelyt extremly clear it is 3 options, top bottom and where you set them. now it rotates just
between top and where you set them. and the where you set them option was supposed to you know allow you to move
and ses them. a button next to the top bottom custom rotation that is move subtitle position and moves where the
cusotm part of the rotation goes thru."

**Why the bottom was missing.** The rule of 2026-12-14 left out of the round any place "the person's own setting
already was at". SmartTube's setting starts at 10 %, which is the bottom, so on a TV nobody had touched the round
was two stops: "where you set them" (which was the bottom, under another name) and the top. "Bottom" was never
said. It came from reading "rotates between where you were, and top/bottom if werent there" as "skip the one you
are at". And the second button, the one that sets the place, was not built at all: the only way to a place of
one's own was SmartTube's own list under a long press.

**Now.** Two buttons side by side in the TV player's row, right after SmartTube's subtitles button:

1. **Subtitle position: top, bottom, where you set them.** Always three places, always in that order; each press
   goes to the next and a short message says which ("Subtitles: top", "Subtitles: bottom", "Subtitles: where you
   set them"). No place is ever left out.
2. **Move subtitle position.** The row steps aside and the subtitles are moved while they are looked at: Up and
   Down on the remote move them a step (2.5 % of the picture, SmartTube's own step), OK keeps them there, Back
   leaves them as they were. With no subtitle on screen at that moment a sample line, "Subtitles will stand
   here", stands in their place, drawn by SmartTube's own subtitles view in the person's own subtitle style.
   Where they are kept IS the third place of the round, and the round is put on it.

Top (80 %) and Bottom (10 %) are fixed; moving never alters them. The moved place is kept in the layer's own
file (`eutube_subtitle_place`: the place, and which of the three the TV and the phone are on), so it is the
same after another video and after a restart. **Before anything is set** the third place is 30 % from the
bottom, clear of a video's own captions and neither the top nor the bottom, and its message says so: "None set
yet: Move subtitle position, the next button, sets it."

Both buttons still set SmartTube's own "Subtitle bottom shift" through its own setter, so SmartTube saves,
draws and lists the value as before; a value picked in that list which is neither the top nor the bottom is
taken as the person's place. Nothing else about subtitles is changed: on and off, language, style and that
list are SmartTube's. Moving is up and down only, since that is what SmartTube's setting holds.

**Phone.** The player's settings sheet has the same two, one under the other: "Captions place" (Top, Bottom,
Where you set them, one tap each) and "Move captions position", where the captions follow the finger; Keep and
"Leave as it was" are on a small card that stands under the picture, or in the half the captions are not in.

Files: `android/layer/common/…/subtitles/SubtitlePlace.kt` (the rules, plain Kotlin), `SubtitleMove.kt` (the
moving, the sample line, what is kept), `android/layer/smarttubetv/…/eutube/tv/SubtitlePlaceAction.java` and
`SubtitleMoveAction.java`, three lines of SmartTube's through `apply.py` ("subtitles: …"), the phone's rows in
`PhonePlayerActivity`. Tests: `SubtitlePlaceTest` (12, JVM): the round is three from every setting, the bottom
included; an unset third place; moving sets the third and never the other two; what is kept survives a round
trip and a damaged file.

**Seen on an emulator, offline, with a made-up video and a made-up subtitle file from 127.0.0.1.** Phone face:
the three places one after another with the video's own subtitles, the move by arrow keys and by finger, Keep,
the round then passing the kept place, "Leave as it was", the sample line with captions off, and the kept place
still there after the app was stopped and started. TV face (SmartTube's player opened on a video that cannot
load offline, so with no picture and no real subtitle): the two buttons side by side after the subtitles
button, reached by the arrow keys; three presses gave "Subtitles: top", "Subtitles: bottom", "Subtitles: where
you set them"; Move showed the sample line, Up moved it, OK kept it, Back left it.
The card with Keep and "Leave as it was" stood in the half of the screen the line was not in, and changed halves
as the line passed the middle.
**Never seen:** a real TV and a real remote; real subtitles moving in SmartTube's player over a playing
video (only the sample line was seen there); whether 30 % is the start Jim wants.

## What an update must keep (2026-12-27)

Jim, 2026-12-27: "Make sure eutube updates don't throw out learned recs when not signed in, remember profile, smooth
updating." He uses eutube without a Google sign-in. What SmartTube and our layer then keep on the device is all there
is of him in it, and an update must find it as it was: the same profile, nothing asked again, no first-run screen.

**What is kept, and where.** Everything is in the app's own folder, under the app's id `com.eumeter.eutube`. The
written list, name by name, is `eutube/android/keeps.list`; in short:

| Kept | Where | What loses it |
|---|---|---|
| **Who YouTube takes the device for, not signed in** (the visitor cookies its TV page sets; the recommendations of someone not signed in are learnt against them on YouTube's side), this device's id, the screen id a linked phone knows | `files/global_prefs/media_service_data` (fields 22, 3 and 2) | until 2026-12-27, **any start**: see below. Clearing the app's data, an uninstall, a restored backup that holds another |
| A sign-in, where there is one: the accounts and the one chosen | `files/global_prefs/media_service_account_data` | the same three |
| **The profile.** SmartTube keeps history and (when "each account its own settings" is on) settings per account; the name in use is `last_profile_name` in `shared_prefs/com.eumeter.eutube_preferences.xml`, with `multi_profiles`. Someone who never signed in has no name there and the plain files; after a sign-in and a sign-out the name is `anonymous`. The service's own files are always per profile (`anonymous_…` while not signed in) | that file, and the files named by it | a changed app id (the file is named by it) |
| Where each video was left, the history kept on the device (300 videos) | `files/app_prefs/state_updater_data` | "Clear history" |
| Subscriptions, channel groups and playlists kept on the device; what was searched for | `files/yt_service_prefs/<profile>_channel_group_data`, `…_playlist_group_data`, `…_search_tag_data` | their own "clear" |
| SmartTube's settings: general, the player (quality, speed, subtitles), the look, parts skipped, blocked channels, pinned sections, the remote switch | `files/app_prefs/general_data`, `video_player_data`, `video_player_tweaks_data`, `main_ui_data2`, `content_block_data`, `blocked_channel_data`, `sidebar_data`, `device_link_data`, `accounts_data`, `search_data` | |
| Language, country, the kind of recommendations | `shared_prefs/com.liskovsoft.sharedutils.prefs.GlobalPreferences.xml` (named by the class) | the class moved or renamed |
| The phone interface: the person's sources, how home is arranged, hidden videos, the TVs linked and paired with this phone's keys for them | `shared_prefs/eutube_phone.xml` | until 2026-12-27, restoring a SmartTube backup |
| The TV's side of pairing: its switch, its key, the phones paired | `shared_prefs/eutube_carrier.xml` | the same |
| Films and series (the key entered, the country, the services ticked); where the subtitles stand; that the notification question was asked | `shared_prefs/eutube_films.xml`, `eutube_subtitle_place.xml`, `eutube_phone_asked.xml` | the same |
| The TV home's rows; that the TV was put in phones' cast lists once | `files/app_prefs/eutube_tv_home_rows`, `eutube_tv_in_cast_list` | |

Nothing that matters is in the cache folder, in a database or in a WebView (the one WebView SmartTube uses has the
network blocked and is emptied each time).

**Every way an update could lose it, and whether it can today.**

- *Another id, another key, a lower number* (Android then refuses the update, and a person uninstalls to get it on,
  which takes everything): **no.** The release of 2026-12-26 is `com.eumeter.eutube`, number 2026122303, not
  debuggable, signed with the release key carrying the move from the debug key. Main builds the same id with the
  family's number (2026122601 today, never edited down); `build.sh --release` signs with the release key and the
  release is signed the family's way, `install-phone.sh` signs whatever `build.sh` last made the family's way too, a
  debug build included. Held now by the build itself (below).
- *SmartTube or the layer clearing something because the version changed*: **no.** SmartTube has no first-run
  screen, no "what's new" (its changelog is shown only by its own updater, which is off), no listener for its own
  update. The one thing it does on a changed version NAME (so when the pin moves, not at a rebuild) is forget which
  client it speaks as and which page failed. The layer has no code that asks the version at all. Stores are found by
  the app id and by class names (the build does not shorten names).
- *A start that forgets who the device is*: **yes, and at every start, not only after an update. Mended.** SmartTube
  sends the visitor cookies it keeps with the first request of each start (and every ten hours) and then kept ONLY
  what that answer set. An answer that set none of them left nothing kept, an answer that set one left one: the next
  start was a stranger's, with a stranger's recommendations. Whether YouTube sets them again each time cannot be
  known here (nothing here asks YouTube); the code left it to chance either way. Ours lays the answer over what is
  kept, name by name (`keep/VisitorKeep.java`): a cookie set again takes the new value, one not named stays, one the
  service takes back goes.
- *Something the stored identity depends on changing with the build*: **no.** The client names and versions sent to
  YouTube are constants of SmartTube's, not the build's number; the processes and the user id are compared by the
  build check.
- *An update while something unsaved is in memory*: **small, and narrowed.** SmartTube writes a change ten seconds
  after it happens (five for subscriptions and searches). An update ends the app at once. From the page of
  euinstaller the app has long been left by then. The daily check leaves an app that is in use (Android 14 on, Android
  says so); on Android 12 and 13 it now leaves any app while sound is playing (`leftForLater`, euinstaller's
  `core/Asking.kt`): before, a film on such a TV was ended in the middle. A silent, paused video in front on Android
  12 or 13 can still be ended; its place is kept as of the last time it was saved.
- *Restoring one of SmartTube's own backups*: **yes for our stores. Mended.** The restore emptied the whole
  preferences folder, ours with it, and its backups never held ours: the paired TVs, the sources and the films key
  were gone. Ours stay now (`keep/OursStay.java`).
- *A new phone, a reinstall, "clear data"*: **yes, by decision.** eutube is out of Android's backup since 2026-12-26
  (Jim: the sign-in and the history do not go to an account or a computer), so it starts empty. What can carry it
  over is SmartTube's own Backup and restore, on the TV face only (Settings, Backup and restore): it writes
  SmartTube's stores (the visitor cookies, a sign-in, history, subscriptions, settings) to
  `Android/media/com.eumeter.eutube/` and a zip in `Documents/SmartTubeBackup` (Android 11 on, no permission; older,
  the storage permission), and reads them back; our own stores are not in it, and the phone interface exports only
  its sources and arrangement to a file (`docs/sources.md` §7). **It also writes that backup by itself once a day
  wherever the TV face has been opened**, which nobody decided: put to Jim as a question.
- *euinstaller*: **no.** It never uninstalls: one session of Android's own, a full install over the app in place,
  after the list's signature, the file's size and sum, its id and its signer were checked. It does not start the
  app after an update, and nothing else does: it is opened by the person (Open on euinstaller's page, or its icon).
- *A TV*: the same file, the same stores, the same answers. On Android TV 11 and earlier Android asks at each
  update and nothing goes on by itself.

**What holds it now.**
- `eutube/android/keeps.list`: every store by name.
- `eutube/android/tests/update_keeps.py`, run by `android/build.sh` on what it built: the id; against the last
  release's file where the computer has one (`~/eusuite-release`), a key that one leads to and a number not lower,
  the same user and process names; every listed name still a name the built code uses; in the layer, no store
  opened that is not listed, none emptied or deleted, nothing that asks the version number or listens for its own
  update. A build that fails it is not to be put on over an earlier eutube, and says why. Its own test,
  `tests/test_update_keeps.sh` (made-up apps and made-up keys, 45), fails for each of those taken out.
- `apply.py` reads what SmartTube does on a changed version, where the visitor cookies are read back, and that its
  one call that forgets the visitor is still switched off: a new pin that changes any of them stops the build.
- `VisitorKeepTest` (6) and `OursStayTest` (3), in the phone interface's JVM tests, run by every build.
- `eutube/android/tests/update_walk.sh` with `tests/stores.py`: the proof on an emulator, to be run again whenever
  the pin moves.

**What the emulator showed (2026-12-27; Android 17, network proven closed, never signed in, nothing asked of YouTube).**
`update_walk.sh`, 23 lines ok; its 6 FAIL lines were all its own reading of Android's "Viewing full screen" window
over the TV face, mended in the script since and not run again.
- The released 2026122303 put on, three settings pressed on the phone's settings page, the TV face opened. Then the
  build over SmartTube 32.99s put on over it as `install-phone.sh` does (the family-signed file, `adb install -r`):
  Android took it as an update of the same install; the app was not started by it; the three settings read as they
  were set; no first screen, nothing asked again.
- Written by hand into the app's folder, because their screens need YouTube: visitor cookies and a device id (field
  21 and 2 of `media_service_data`), a video's place, two searches, one source of the phone interface. After the new
  build's first start, after the next build put on (number raised), and after that one's first start: every one of
  the 9 files says the same, and across the update itself each is the same byte for byte.
- The released kind of file (not debuggable, so judged by its screens): through euinstaller's page, Update pressed
  once, **Android asked nothing**, the page then said "Up to date" and Open; the settings read as before; both faces
  drew; no crash in the log of the whole run.
- An update ends the app if it is running and nothing starts it again (close means close).
- SmartTube's own daily backup did write by itself once the TV face had been opened: a folder under
  `Android/media/com.eumeter.eutube/` and a zip in `Documents/SmartTubeBackup`.

**What it could not show.** Offline, the request whose answer replaced the visitor cookies never gets an answer, so
the mend itself is proven by its tests only (`VisitorKeepTest`), not by a run. Whether YouTube goes on giving the same
recommendations to cookies that are kept, and whether its answer sets the visitor cookie again each time, can only be
seen against YouTube. The daily check putting an update on by itself was not walked this time (its rule is tested in
euinstaller). No TV and no Android 12 or 13 was run.

**What a person sees from "an update is there" to "eutube open again".**
- Phone, Android 12 on, eutube put on by euinstaller: by itself, 0 presses, 0 questions, at the daily check while
  eutube is not in use (Android 14 on: left alone while in use; 12 and 13: left alone while sound plays). By hand: open
  euinstaller, Update, Open: 3 presses, 0 questions. An app that came another way (a cable) is asked for once, by
  Android, the first time.
- TV with Android TV 11 or earlier: Android asks at every update (Update, then Install: its own two presses), and
  nothing goes on by itself. Newer Android TV: as the phone.
- Afterwards eutube opens where it always opens, with every setting, the video's place as last saved (SmartTube
  saves it ten seconds after a change), and nothing asked.

## The pin moved to 32.99s (2026-12-27)

**Why.** Jim, from his projector, not signed in: eutube played the day before; that day the first video played and
then none would, with or without subtitles; the messages went by too fast to read (SABR, PoToken, "Response code:
403"). SmartTube itself, which updates itself, played the same video on the same projector.

**What it was, by the code (not seen happening here: nothing of ours may ask YouTube).** In SmartTube 32.87 the first
time a web PoToken could not be made, `WebPoTokenProvider` marked the device's WebView as bad for as long as the app
ran; from then on `TvPoTokenProvider.getPoToken()` made no token at all, so every later video was asked for without
one and refused (403) until the app was closed and opened again. SmartTube's own mend of 2026-12-12 says it: "after
one failed WEB poToken, the TV one wasn't made till the app restarted". Between 32.87 and 32.99s SmartTube also
handles SABR errors in one place and switches SABR on for everyone (12-05), ported the PoToken work of another
project (12-05), aligned how the token is made (12-08), gave web tokens a WebView identity "so SABR attests them"
(12-11) and warms up the subtitle languages it already knows (12-10). What we found about the visitor cookie
("What an update must keep") acts at a start and every ten hours, so it does not explain one good video and then none.

**What was done**, by eutube/CLAUDE.md's steps:

- `PIN_TAG` 32.99s, `PIN` `c056940aa7074b767f610992f6b4c1b0c6f49c24` (2026-12-17; the tag 32.99 is the same commit),
  MediaServiceCore `7fb6662bf655696d34906db906a0a3f766f5d934`; SharedModules did not move.
- Their `LICENSE` is unchanged (MIT). Their README changed in its list of contributors and two wordings only.
- All 53 named edits found their text. One was mended: `MediaServiceData.getScreenId()` now gives the screen's id
  together with a secret (`ScreenIdV2`); our DIAL edit ("linking a phone: the TV names its screen") names the id only,
  as before. The credit, the licence text and "no self-update" are the same edits as before and hold.
- **Permissions: none arrived, none went.** No `AndroidManifest.xml` differs between the two pins, in SmartTube or in
  either submodule; of the build files only `smarttubetv/build.gradle` differs, in its two version lines. The built
  release APK was compared with the released one (number 2026122303): the same 21 permission lines, the same
  features and SDK levels; only the number and the name (32.87 to 32.99) differ.
- The visitor-cookie mend and the mend of their restore ("What an update must keep") were laid on the new pin unchanged: 32.99s did not
  touch either place.

**What an update to it changes for a person, theirs:** the TV's screen id at YouTube is stored in a new form (id and
secret); the old one is not read, so the TV takes a new one and a phone that was linked through YouTube's TV code is
linked once more. Our own carrier's pairing is not touched. `media_service_data` gained two fields at its end (an
authorization header and the TV PoToken a run made, kept for the next run); the older fields keep their places.

**Not proven:** that a video plays. No emulator walk can show it (it would ask YouTube), and no device of Jim's was
touched. It is proven when he plays one on the projector.

## Playback errors can be read (2026-12-27)

Jim, from the projector: "error messages too quick to catch". SmartTube says a playback error in a toast, each new one
cancelling the one before, and mends by itself (another client, the engine restarted, subtitles switched off). Nothing
of it could be read afterwards. Now:

- **The last 30 are kept** on the device (`shared_prefs/eutube_errors.xml`, in `keeps.list`): the time, the kind
  (source, renderer, unexpected; video, sound, subtitles), the error and what caused it, and where in the program. The
  same error again right after itself is counted, not written again.
- **Nothing in them says which video, whose account or which address.** Before an error is kept, web addresses are
  reduced to YouTube's own site name ("address at googlevideo.com"; any other site is only "a site"), named values (tokens, signatures, ids, cookies, sign-in
  headers) lose their value, mail and network addresses go, and so does every run of eleven signs or more that is not
  plainly words (a video's id is eleven). `PlaybackErrors.scrub`, tested with planted values (`PlaybackErrorsTest`). So the list is
  safe to copy and show.
- **A page, "Playback errors"**: on a TV in Settings, About (one long text that scrolls, with Copy all and Clear the
  list); on a phone in Settings, Kept on this phone (the text can be selected; Copy all, Clear the list).
- **One line in the TV player while it tries again**: "Playback error, trying again. It is kept in Settings, About,
  Playback errors." It goes when playing resumes, when the player closes, and by itself after 20 seconds: a change is
  said, no state is left standing.
- **When SmartTube switches subtitles off** because of an error or a stall in loading them, a line says so for 20
  seconds ("Subtitles were switched off after an error in loading them. The subtitles button switches them on again.")
  and the list keeps it. Before, captions simply went.
- SmartTube's own messages and its mending are as they were. The phone's own player shows its error where it always
  did and now keeps it in the same list.

Seen on the emulator with the network closed (`eutube/android/tests/errors_walk.sh`, 2026-12-30): a 403 from a stand-in
server in the phone's player, a made-up video that cannot load in the TV's, both pages, Copy all and Clear the list; the
note on subtitles only with its own entry called by a debugger. After a minute with nothing playing and no key pressed,
SmartTube's own dimming lies over the line too; any key takes it away. Not seen: a real error from YouTube, or a TV.
