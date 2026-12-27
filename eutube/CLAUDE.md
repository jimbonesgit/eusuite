# CLAUDE.md — eutube

eutube is the eu family's video app. **It is SmartTube with a thin layer of
ours on top** (Jim, 2026-12-04: SmartTube "is absolutely brilliant, we want
to clone it to be our own version to play with and customize but their root
for sure. stylized to eumeter tones and visuals"). SmartTube
(github.com/yuliskov/SmartTube, MIT licence, by yuliskov) is a YouTube client
for Android TV. The brief, Jim's words and the open questions:
`docs/EUTUBE.md`.

## The one rule

**SmartTube stays the root. Everything of ours is a layer applied by script
(`android/apply.py`) over a pinned SmartTube commit**, so their releases can
be followed: move the pin, run the script, mend what it names. Never edit the
SmartTube tree by hand and leave it there: `apply.py` resets that tree first,
every time, and a hand edit is gone at the next build. A change belongs in
`apply.py` (a named edit of SmartTube's text) or in `android/layer/` (a file
of our own, laid at the same path).

Prefer what survives their updates: a new file of ours and one line of theirs
pointing at it, over rewriting their classes. Add beside what SmartTube
offers (our colour scheme sits beside theirs); taking something of theirs
away is Jim's call.

## Unlike every other eu app

- **Not a Gradle module** of this repo. It is not in `settings.gradle.kts`
  and shares no code with eumeter, `:ui-core`, `eu-look` or `eu-seam`
  (SmartTube is Java + Android TV's leanback views, not Compose; our phone
  interface is plain Android Views in Kotlin, because SmartTube's build pins
  AndroidX too old for Compose, `docs/phone.md` §3). The family's tones are read from `eu-look/…/EuPalette.kt` by `apply.py` when
  the layer is laid, so the colours cannot drift.
- **It has internet, obviously** (it plays YouTube). eumeter's no-internet
  rule is about eumeter.
- **SmartTube's source is NOT in this repo.** It lives beside it, at
  `~/Documents/GitHub/eutube-smarttube/` (an ordinary clone with its two
  submodules, MediaServiceCore and SharedModules, plus build output; about
  1 GB, disposable, re-fetchable with `fetch.sh`). This folder holds only our
  layer and the scripts that apply it.
- **Two faces in one app.** SmartTube is made for Android TV: leanback
  views, driven by a remote, and its README says touch does not work and
  there will be no phone version. Jim wants the phone version too, to a
  high standard (2026-12-04), with the TV side staying as built. So the TV
  face is SmartTube's, and the **phone face is a touch interface of our own**
  (`android/layer/eutubephone/`, module `:eutubephone`) over SmartTube's data
  layer and player engine, which it does not change. One launcher icon:
  ours, which hands over to SmartTube's interface on a TV or a screen
  without touch. Plan, stages and what is built: `docs/phone.md`.

## What must never ship

- **SmartTube's name or logo as ours.** The app is **eutube**, lowercase.
  `apply.py` renames every text and replaces every picture of their logo,
  and stops if a new one appears.
- **A version without the credit.** Settings › About must keep "Built on
  SmartTube", the link to their project and their licence text (the MIT
  licence requires its notice to go with every copy). Do not remove or hide
  these.
- **Any mark but the chosen one.** **Mark: T7 (Jim, 2026-12-04)**: the
  tube set in outline, its aerials in dots, play on the screen
  (`art/mark-T7.xml`, the one source). It is the launcher icon (the
  picture and, from Android 8, an adaptive icon), the TV-channel picture
  and, beside the name "eutube", the TV banner; how: `docs/layer.md`. The
  other candidates in `art/` (T1 to T6, T8) were not chosen and are never
  wired in. Never change the mark, its size or its colours, and never draw
  another, without Jim asking.
- **SmartTube's update channel.** eutube never checks for, downloads or
  offers SmartTube's APK (see "No self-update" in `docs/layer.md`).
- **A source of our choosing.** Past YouTube, eutube shows only addresses
  the person put in (`docs/sources.md`): none is pre-listed, suggested,
  endorsed or blocked, and no code is written for a particular site, but
  for films and series (Jim, 2026-12-17, docs/films.md): the catalogue's
  own list of services, none ticked until the person ticks it, opened in
  their own apps (on the computer, on their own pages) and never played by eutube
  (Jim, 2026-12-04: "not endorsing or prohibiting any use just opening up
  its possibility space"). Links open in the person's own browser; no app
  is named, the family's included.
- **A carrier that listens unasked, or says more.** The TV's end of our
  own carrier (docs/remote.md §8) listens only while the person has turned
  "Remote control from eutube" on, on the local address only, and answers
  a phone never seen only while that screen is open. From outside the
  local network it answers only the knock of a phone already paired, and
  only while "Away from this network" is on at the TV (docs/remote.md §27;
  Jim, 2026-12-21); that switch never starts on, and pairing is never
  answered from outside. Its vocabulary is the
  closed list in `carrier/CarrierWire.kt`: never add a word that names an
  intent, a file, a setting or a command, and never loosen a check there
  without a test in `CarrierTest.kt` for what it now lets through. The
  debug log never holds a key, a code, an id or an address.
- **A page view with a bridge.** `PhonePageActivity` has no
  `addJavascriptInterface`, no file or content access, and reads nothing
  out of a page. Keep it so.
- **A request the person did not cause.** The phone interface asks the
  network only for what is on screen: a source when it is opened or
  refreshed, the lounge while a TV is being linked or controlled, a sign-in
  code when "Get a code" is pressed, the films catalogue once per search
  submitted or page of browsing looked at, and only with a key the person entered. Nothing in the background without
  Jim's say.
- **A look at the network outside "Play on TV".** TVs are looked for on the
  local network (`data/DialFind`, docs/remote.md §17) once when that screen
  opens and when the person taps Look again, and quietly at most six times
  more while that screen stays open with no TV found (§21; a look may ask
  the addresses of a home network of 256 or fewer one by one, never a
  larger one): never at start, never in the
  background, never while another screen is up. What answers may only point
  the phone at plain http on a private address (`Dial.local`, tested): never
  loosen that check without a test in `DialTest.kt` for what it now lets
  through. That path writes no log at all. **No permission was added for
  it; adding one (or raising the target to a level that asks the person's
  leave for the local network) is Jim's call**, and `DialFind.ENABLED` is
  where the look is turned off meanwhile.

- **A remote of the whole TV that reaches further.** `core/TvLink` (docs/remote.md
  §24) speaks only to a private address on the local network, only while
  its screen is up (and half a minute after), and never to a device whose
  certificate is not the one kept from pairing. It opens what the person
  put on a button: a package name or an https address, nothing else
  (`TvApps.typed`, tested). No permission was added for it.

Also: public source or releases only under GitHub user **jimbonesgit**, never
the private account. Jim decided on 2026-12-18 to publish the source and releases there; he runs
`scripts/publish-source.sh` and `scripts/publish-release.sh` himself. eutube is in a release since
2026-12-19: `android/build.sh --release` (not debuggable, the release key), the universal file, for
phones and TVs alike; euinstaller, which runs on a TV too, gets it and keeps it up to date. **Nothing is
installed on a phone, TV or emulator unless Jim asks**; the build script
only builds.

## Where the pin is

`android/apply.py`: `PIN_TAG` / `PIN` (SmartTube **32.99s**, commit
`c056940aa7074b767f610992f6b4c1b0c6f49c24`, 2026-12-17; the tag `32.99` is the same commit) and `PIN_SUBMODULES`.
SmartTube's tags without a trailing `s` are its beta line (the one Jim
uses); `32.80s` style tags are its stable line.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Clones SmartTube with its submodules beside this repo if missing, fetches new tags, lists the newest. Does not move the pin. |
| `android/apply.py` | **The layer.** Resets the SmartTube tree to the pin (git checkout/clean in that tree only; build output is kept), then makes each named edit and lays `android/layer/`. Fails loudly, naming the edit, if SmartTube moved the text an edit expects. Safe to run again and again. |
| `android/layer/` | Files of our own, at the path they take in SmartTube's tree: the "eumeter" colour scheme (`smarttubetv/…/eutube_theme.xml`, tones filled from eu-look), its progress bar, the adaptive launcher icon (`smarttubetv/…/mipmap-anydpi-v26/app_icon.xml`, its ground in `values/eutube_icon.xml`), our texts (`common/…/eutube_strings.xml`). `{{Tone}}` is filled in `.xml` files only. |
| `android/layer/eutubephone/` | **The phone interface**, a Gradle module of SmartTube's build (not of this repo's). `core/` is the rules, pure Kotlin, tested on the JVM with fakes (`src/test`); `data/` is the real adapters (onto SmartTube: `SmartTubeData`, `SmartTubeAccounts` (their sign-in), `PhonePlayback`, `Watched` for their stores and settings (resume, quality, speed, captions, SponsorBlock); `PlayerSession`, the phone player's media session; onto the network: `LoungeRemote` for a TV, `DialFind` for the TVs on this Wi-Fi, `TvHub` for the whole TV's own remote (rules: `core/TvWire`, `core/TvLink`), `WebFetch` for the person's sources; `PhoneStore`, `RemoteHub`); `ui/` is the screens (home, sign-in, search, player, Play on TV, Your sources, Arrange home as a list and, on home itself, as a board of dragged tiles (`ArrangeBoard`; its rules are `core/Tiles.kt`), the page view); `tv/` is the TV's end of our own carrier (`TvCarrier`, its settings screen, its start with the app). New rules go in `core/` with a test. |
| `android/layer/common/…/com/eumeter/eutube/carrier/` | **Our own carrier's rules** (crypto, vocabulary, both ends' conversation, sockets): pure Kotlin and JDK, laid into SmartTube's `common` module so both ends can use it, tested from `eutubephone/src/test/…/carrier/`. Self-contained on purpose: it imports nothing of SmartTube's or of the phone module's. |
| `android/banner/`, `android/make_banner.py` | The TV banner, the mark with the name beside it (two sizes), and the script that drew them (run by hand; the mark from `art/mark-T7.xml`, the word in Noto Sans, `#E4DACD` on `#0D0A08`). |
| `android/icon/`, `android/make_icon.py` | The launcher icon and the TV-channel picture as PNGs, and the script that drew them from `art/mark-T7.xml` with `scripts/family_icons.py` (run by hand). `apply.py` lays them over SmartTube's, and lays the vector itself as the adaptive icon's foreground. |
| `desktop/` | **eutube on the computer** (docs/desktop.md): a window on YouTube's ordinary page with a bar and a start page of ours, in eubrowser's engine on a profile of its own; `--tv` is the TV screen for the phone's remote (docs/remote.md §20): YouTube's TV page without adverts, found by phones like any TV. Marked parts skipped, films and series from other services (docs/films.md) in both. `install.sh` is called by `./install-desktop.sh`. Checked by `desktop/tests/window_test.py` and `tv_screen_test.py` (closed network; about a minute each). |
| `art/` | `mark-T7.xml`: **the mark** (Jim, 2026-12-04), read by the build. The rest is the candidate round it was chosen from (`candidates.py`, T1 to T8), not part of the build. |
| `android/build.sh` | Lays the layer, runs the phone interface's JVM tests, and builds a debug APK of SmartTube's F-Droid flavour with SmartTube's own Gradle wrapper → `android/out/eutube-<abi>.apk` (not in git). `EUTUBE_PHONE=0` builds without the phone interface (SmartTube's TV app with the rest of the layer). **Takes the machine-wide build lock itself** (scripts/gb: one build at a time, no daemon, two workers). |
| `docs/layer.md` | What the layer changes and why, edit by edit; what is not done. |
| `docs/phone.md` | The phone interface: what SmartTube gives free of leanback and what is welded to TV, the architecture, what stage 1 built, the stages to come, the risks. §4d: why Home was empty on the first real run, sign-in, and what a blank place says. |
| `docs/home-grid.md` | The plan for the home grid, naming SmartTube's classes that draw home today (TV: not built). Last section: the phone's home is arrangeable (built). |
| `docs/remote.md` | One device controlling another: SmartTube's receiver (class by class), the phone as the TV's remote over YouTube's lounge (never run), **our own carrier** on the local network (§8: what makes it safe, the crypto, the threat model), the link in the background, **the first TV + phone test** (§10), what is not built, the defaults Jim may change; round 6 (§17 to §19): TVs found on the Wi-Fi with no setup (DIAL), the "Play on TV" screen made plain, the permission question, what Jim is to decide; 2026-12-21 (§23 to §26): why a found TV did not link, the phone as the remote of the whole TV, VPNs, what is designed and not built; §27: a TV already paired reached from outside its network, behind a switch on the TV, and the hostile pass on it. |
| `docs/desktop.md` | The window on the computer: what it is, why YouTube's ordinary page, what was wrong before, what is not proven. |
| `docs/films.md` | Films and series from the services the person has (Netflix, Disney+ …) in the one search, phone, TV and computer: the catalogue, what is sent, how a title opens in its app, looking around by kind and the words understood, what no device has shown yet. |
| `docs/sources.md` | Past YouTube: the person's own sources (feeds and pages), what stage 1 built, what it does not do, the stages; §7: pages inside eutube, undo, our settings as a file. |

## Updating to a new SmartTube release

1. `eutube/fetch.sh` (new tags).
2. Read their `LICENSE` and README again if either changed since the pin
   (`git -C ../eutube-smarttube diff <old>..<new> -- LICENSE README.md`).
   `apply.py` stops if `LICENSE` is no longer the MIT text. Record a change
   of terms in `docs/EUTUBE.md` before going on.
3. Set `PIN_TAG`, `PIN` and `PIN_SUBMODULES` in `android/apply.py`
   (`git -C ../eutube-smarttube rev-parse <tag>`,
   `git -C ../eutube-smarttube ls-tree <tag> MediaServiceCore SharedModules`).
4. `eutube/android/build.sh`. Each edit that no longer finds its text stops
   the build by name: look at what SmartTube changed there and mend that
   edit. Never loosen an edit just to make it pass.

## Building

    eutube/android/build.sh

Needs JDK 17 (SmartTube builds with Gradle 7.5 and Android Gradle Plugin
7.4.2; the script uses `~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2`,
override with `EUTUBE_JDK`) and the Android SDK at `~/Android/Sdk`. SmartTube
asks for SDK platform 34 and build-tools 30.0.3; the Android Gradle Plugin
downloads them into the SDK the first time.

**Never run two builds at once, never run Gradle in the SmartTube tree
outside `build.sh`**: parallel builds have run this machine out of memory.
The script waits on `${EU_BUILD_LOCK:-/tmp/eu-build.lock}`, the lock every
family build takes.

The build is debug, signed with Android's standard debug key like the rest
of the family's debug builds. A release build, its key and how eutube is
given out are not decided.
