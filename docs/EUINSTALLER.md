# euinstaller

Gets the family's apps and keeps them up to date, on the phone and on the computer, from the public releases at
github.com/jimbonesgit/eusuite. Started 2026-12-18. Jim asked for it that day:

> "i think eusync as the updater is best to be in the family, with eusync being made the installer and the host of the
> eufamily maybe. … consider whether should be eusync itself or a new app, euinstaller or suchlike, since principle is
> slightly different. euinstaller could house fr-droid or open source repos in itelf too in the genre of eu-suite meta
> housing other apps or enabling total freedom."

## Why a new app, not eusync

eusync holds the record and the sign-in to the person's cloud. An installer holds the power to put programs on the
phone. Kept apart, a fault in one cannot reach what the other guards, and each asks Android only for what it needs.
euinstaller is also where other open-source sources (F-Droid repositories) can come later, which has nothing to do
with syncing.

## What it is

| | Phone | Computer |
|---|---|---|
| Where | `euinstaller/` (Gradle module, `com.eumeter.euinstaller`) | a window, `euinstaller-desktop/` (Gradle module), over the update helper `scripts/desktop-updates/eu-apply-updates`, whose `fetch` is run daily by `eu-updates-fetch.timer` (by the clock, caught up after sleep). A computer set up from the source takes eubrowser, eumail, eutube and eushell from the releases too after `scripts/desktop-updates/follow-releases.sh` |
| Shown as | its own app: Apps, Updates, Settings, and a page for every app | the same screens in a window; in a terminal `eu-apply-updates status` and the helper's log |
| Installs | a newer build of the apps the phone has (by itself, once a day on an unmetered network, switch on by default); a new app only when the person presses Get | a newer build of the apps the computer has, each when that app is next closed; a new app only when asked for: Get in the window, or `sudo eu-apply-updates get <app…>` (or `all`; with no name it lists them) |
| Public users get it as | `euinstaller.apk` in a release (the same file as `euinstaller-<date>.apk`, under a name that never changes: `…/releases/latest/download/euinstaller.apk`) | `euinstaller.deb`, likewise: the window and the helper in one package (`:euinstaller-desktop:packageDeb`, which lays the helper in with `scripts/desktop-updates/make-deb.sh --into`; its version is the clock's) |
| Jim's devices | `install-phone.sh` puts it on first | `install-desktop.sh` puts it on like any app, and sets up the timer (setup.sh) |

**On a TV** (2026-12-19; Jim: "might even want the tv version to have euinstaller to update eutube automatically"):
the same app, on the TV's home screen (LEANBACK_LAUNCHER, a banner made of its mark unchanged). It shows eutube and
itself, and any other family app the TV already has (`OnTv.shows`); the page keeps in from the edges, the remote starts
on the first thing that can be pressed, and a line shows where it is. Android 12 and newer updates with no question;
older ones ask at each update, on the page. Android 8 at least. Not seen on a TV.

**The apps that are not one package** (2026-12-19): eubrowser, eumail and eutube on the computer are Mozilla's program
fetched from Mozilla with our layer, in the person's own folder. `scripts/desktop-updates/make-layer-debs.sh` packs the
layer and its installer (`/usr/share/eusuite/<app>/start`): the first start from the menu sets the app up with a
progress window, a newer package is laid as soon as it is installed (and again before a start), and the newer of the package and a copy
installed from the source is the one that stands (2026-12-20; `scripts/desktop-updates/test-layer-start.sh`). eushell (GNOME's part) is a package too. The same commit gives the same files.

## The store

Jim, 2026-12-20: "in euinstaller, since its also like the store essentially, should have info and details about them
available to users before installation, seeing the tools, some screenshots even of pretend cases … versions and whats new
with updates"; "Navigation more like normal. Open the apps right from there should be possible."; "euinstaller on open
should know what it knows already and then quick check for changes".

- **Three places**: Apps (under headings, in the family's own order, with a search over everything on every page), Updates
  (how many, what each brings, Update all, Check for updates, Lately), Settings. Along the foot of a
  phone, down the side of a wide screen or a TV. One button per app: Get, Update, Allow, Open, or Stop.
- **An app's page by a link** (2026-12-25): `eu://euinstaller/app/<name>`, from eumeter's tile of an app that is not on
  the device (LAUNCHER_AND_ICONS.md §9). It shows the page and does nothing else: no link can fetch or install.
- **An app's page**: pictures, what it does, every way to make it yours, what it does with the others, what it asks for and
  why, what it cannot do yet, what is new, where its source is. Written in `store/apps/<app>.json` (`store/README.md`
  says how); `store/build.py` checks them, and no release is gathered with a page missing or a picture it does not have.
- **How it travels**: the signed list names one more file, `"store": { "file": "eu-store.json", "size", "sha256" }`, which
  names every picture with its size and SHA-256. The app fetches a picture when it is first shown, checks it, and
  keeps it. A list without `store` still works: the names and lines then come from the app itself.
- **One set of screens**: `euinstaller/…/core/` (the list, the pages; plain Kotlin) and `euinstaller/…/shared/` (every screen)
  are compiled by the phone, which is also the TV, and by `euinstaller-desktop`; what differs is behind `StoreHost`.
- **It opens on what it knew**: the last list believed is kept with its signature (`KeptList`) and shown at once, checked
  again as any list is; the new one is read beside it. Only the very first time is there nothing to show, and then
  the page says so and offers Try again.
- **Why something did not go on** is said on the page in words (`refusal`), also when Android says no after its own question.

**The computer's window** does nothing as root itself. Get, Update, Take off and the daily switch ask the system's own
password question (`pkexec`, `scripts/desktop-updates/com.eumeter.euinstaller.policy`) for `/usr/lib/euinstaller/do`, which takes only the
words get, remove and fetch with the family's names, and hands them to `eu-apply-updates`: which file goes on is decided
there from the signed list, never by the window. Taking an app off is `dpkg -r`: what the person keeps stays.

## The list

Each release carries `eu-index.json` and `eu-index.json.sig`, made by `scripts/release/make-index.py` when
`scripts/publish-release.sh` gathers. Both apps read the newest one at
`https://github.com/jimbonesgit/eusuite/releases/latest/download/eu-index.json`.

    {
     "format": 1,
     "published": "2026-12-18T18:30:20Z",          when the list was made (UTC)
     "release": "2026-12-18",                        the release's tag
     "commit": "ed09a4c8…",                          the source it was built from
     "base": "https://github.com/jimbonesgit/eusuite/releases/download/2026-12-18/",
     "store": { "file": "eu-store.json", "size", "sha256" },          the pages (above); optional
     "phone": [ { "app", "package", "file", "size", "sha256", "built", "versionCode", "versionName", "minSdk", "signer" } ],
     "computer": [ { "app", "package", "file", "size", "sha256", "built", "version", "arch" } ]
    }

`built` is when the file was built (its time is kept through signing). The signature is ECDSA P-256 over SHA-256, in
DER, as `openssl dgst -sha256 -sign` writes it.

## Trust

- **The list** is believed only when the public key the app carries accepts its signature
  (`scripts/release/eu-index-public.pem`; in the phone app as `Family.INDEX_KEY`; on the computer at
  `/usr/local/share/eu-updates/index-public.pem`), and only when it is not older than the last list believed. An old
  list replayed cannot hold an app back. The private key, `eu-index-key.pem`, is kept out of git
  (DEVELOPER_STEPS.md, the key table).
- **A file** is installed only when the list names it, its size and SHA-256 are the list's, its package is the
  list's and is the family's (`com.eumeter.<word>` on the phone, `eu<letters>` on the computer). On the phone it must
  also be signed by the family's key (Android 9 on: the release certificate; Android 8: the debug certificate the key
  move starts from).
- **Addresses** are https only. A debug build of the phone app may read a list from the computer an emulator runs on
  (`10.0.2.2`, plain http) for the tests; that code and permission are in `src/debug` and are not in a release build.
- **On the computer** the fetch runs as root and stages into the root-owned folder the helper already installs from:
  no ordinary user's process can put a package there.

## Newer, without version numbers

The family's version number moves with every release ("One number", below), not with every build, and until
2026-12-21 it did not move at all, so "newer" is decided by time and source
(`core/Family.kt` `decide`, `cmd_fetch` on the computer):
1. the same file (SHA-256) as installed or waiting: up to date;
2. the install was built from the very commit the list was built from: up to date (`install-phone.sh` tells the phone
   app over adb, through a receiver only the shell can reach; `install-desktop.sh` tells the helper with
   `stage --from`, only for a tree with no uncommitted changes);
   found so once, it is remembered (`Installed.sameAs`): from then on that app follows the lists as if it had come from
   one. Before 2026-12-20 the next list, of another commit, made every such app "Newer than the public one", for good;
3. what is installed came from an earlier list (euinstaller put that very file on): an update, whenever it was built (an
   app got at noon must still take the build made that morning and published that evening);
4. the list's build is later than this device's install of the app: an update;
5. otherwise the device's own build is the newer (a developer's): it reads "Up to date" and nothing is offered over it
   unasked.

**A higher number is the newer, whatever the times say** (Jim, 2026-12-30: "why are other users and me getting such
different builds"): on a phone the numbers decide first, for public and early lists alike, and on the computer a copy of
eubrowser, eumail, eutube or eushell put on from the source is an update like any other. "Your own builds" and "Take the public
builds" are gone: everybody updates the one way, through euinstaller, Jim too. The install scripts are for developing.

## One number

Jim, 2026-12-21, yes to: every phone app's version number rises with each release, so Android itself refuses an older
build of the family, whoever offers it and whether or not anybody presses a button.

- **The number** is `gradle/eu-version.properties`, the one place: `code` is Android's versionCode, the day and that
  day's count, YYYYMMDDNN (2026122101 is the first of 21 Dec 2026); `name` is the versionName people read, the day
  ("2026-12-21", the day's second "2026-12-21.2"). It is under Android's ceiling (2,100,000,000) until the year 2100
  and above everything shipped before it: the Gradle apps' 1 to 3, eumail's 34, eutube's 2477, eubrowser's 2016203026.
- **Who moves it**: `scripts/publish-release.sh build`, before it builds (`scripts/release/eu-version.py next`; a
  clock set back still gives a higher number; `scripts/release/test-eu-version.sh`, 13). The file is committed with
  the release. Nothing else writes it.
- **Who reads it**: the root `build.gradle.kts` (`euVersionCode`, `euVersionName`), from which all 16 Gradle phone
  modules take both and write none of their own; and the four layer apps, each the way its upstream takes a number:
  eubrowser, eumail and eutube through `android/apply.py` (the one versionCode line of Fenix's, Thunderbird's and
  SmartTube's build file), euoffice through Collabora's own `--with-android-package-versioncode` in `android/build.sh`.
  Their names stay upstream's (160.0, 25.0, 32.99, 26.04.5.3): they say which engine is inside. Each takes the number
  at its next build; none was built for this (hours). eukeyboard is not wired (it arrived the same day, another's work).
- **A build of one's own** (`install-phone.sh`, any debug build) carries the number as the file stands: the last
  release's, or the next one's once `build` has moved it. So it is never lower than a release made from this checkout
  (the phone does not refuse Jim's own install), and never higher than the next release (the public build goes over
  it). An older checkout does make a lower number: the phone then refuses it, and `install-phone.sh` says that is why.
  A number of the clock was not chosen for these builds: every own build would then be above the newest release, and
  a release could never go over them.
- **The list** carries each app's number as before (`versionCode`, read from the file by `make-index.py`).
- **euinstaller** says no before Android has to (`core/Family.kt`): a listed build with a lower number than the one
  installed is never an update (`decide`), so the daily check does not even fetch it; and a download whose number is
  lower than the installed one, or is not the number the list gives, is refused before a session is made, in words
  ("the list names an older build (number …) than the one here (number …)"). A build of one's own with a higher number
  than the public one is not offered for exchange.
- **Not covered**: two builds of an app made between two releases share a number (a layer app built twice before the
  next `build`), so one can go over the other either way, as before. Apps not built since 2026-12-21 keep their old
  number until they are; the first release after that goes over them as an ordinary update.

- **One number, however many branches** (2026-12-26): an early build is made from main, a public release may be made from
  a branch beside it (`release-2026-12-25` was), and each has its own copy of the file. `next` therefore goes above the
  highest number anywhere: its own file's, every branch's, and the last one given out from any worktree of the
  repository, kept in `.git/eu-version-last` whether or not it was committed. So a public release built after an early one
  is always the higher. Another clone of the repository knows only what was committed and fetched there: build releases from this one.

## Early builds

Jim, 2026-12-25, agreed: early builds for their own testing come through euinstaller, not the install scripts; off by
default, so that no one else meets unfinished work.

**The switch.** Settings, "Try early builds", on the phone, the TV and the computer; off. On: beside the public list the
device reads the early one, and each app is offered in the newer of the two builds, marked "early build" in its row and on
its page (which is then the page that came with that build). "Update by itself" treats an early build like any other update.
A public release that is newer wins, also with the switch on.

| | Which build is the newer |
|---|---|
| Phone, TV | the app's own versionCode ("One number"). The same number, or the same file: the public one. An early build this Android is too old for hides nothing. An early build with a higher number is also offered over a build of one's own that was put on after it was made (`decide`), which the times alone would call the newer |
| Computer | a package has no such number, so the release's: the highest versionCode among the list's phone apps. The release with the higher one gives every app it has; the same number: the public one |

It is one device's choice, never synced. On the phone it is a file in Android's no-backup folder: eusafe's sealed backup carries
euinstaller's settings, and put back on another phone they must not switch it on there. On the computer it is
`/var/lib/eu-updates/early.on`, which only root writes, asked for by the window through `do early on|off` behind the same
password as "Update by itself" (in a terminal: `sudo eu-apply-updates early on`). No link, app, file or list sets it.

**Off again.** Nothing is uninstalled or taken back. An early build that was downloaded and had not gone on is put aside (what
stood before it stands again). An app already on an early build stays on it until a newer public one comes. On the phone
Android refuses the older version in any case. The computer could go back, but what a newer version has written an older one
may not be able to read, so euinstaller recommends staying, says it in the same words on every device (`EARLY_STAYS`), and
the helper never puts a build of a lower number over an early one: not by the daily fetch, not by `get all`, not by name,
not when the early list cannot be read (`early/<package>` holds the sum and number of every early build it took). A person
who wants the older one all the same takes the app off and gets it again.

**The address.** `releases/latest/download/…` never shows a pre-release, and asking GitHub's API which one is newest would be a
counted request (60 an hour for an address, shared behind one router), made by every device every day. So there is one fixed pre-release tagged
`early`, the pointer: it holds only `eu-early.json` and its signature, replaced with each early release, and that list's
`base` names the dated pre-release (`early-2026-12-26`) whose files it lists. What it costs:
- one more entry on the releases page, which says it is nothing to download;
- a few seconds, while the two files are replaced, in which a reader may find one missing or not matching. It then keeps what
  it had and says the early builds could not be read; the next look is right;
- the pointer's own source archive stays that of the day it was first made. Each dated release is tagged properly;
- whoever deletes a dated early release the pointer names leaves a list whose files are gone: the download then fails, and the public builds are not affected.

**The two lists cannot stand in for each other.** Both are signed by the one list key, so each says inside, under the signature,
which it is: public is `"format": 1` with no channel, early is `"format": 2, "channel": "early"`, in a file of another name. A
reader takes the one kind at the one address and the other at the other, and refuses anything else, whoever serves it. The
format differs and not only a word, because every euinstaller and helper from before this day believes any signed list of
format 1: format 2 it refuses outright (tried with the helper of 771c3ab9). `make-index.py` makes and
checks each only under its own name and tag, and will not make one beside the other.

**An older list** is refused per channel: the time of the last one believed is kept for each by itself, on the phone, in the
window and in the helper. So a public list older than the early one is still read, and switching either way locks nobody out.
An early list that is missing, unsigned, swapped or old never stands in the public one's way.

**Publishing**: `scripts/publish-release.sh --early`, and `--early --go` (`scripts/release/publish-early.sh`; DEVELOPER_STEPS.md
step 10a). The same gathering and the same refusals as a public release (keys, names, permissions, look, store pages), without the two
files a newcomer starts with. It refuses when the builds' number is not above the newest public release's, since nobody
would be offered them, and when the early list out now is newer.

**The first time**: an euinstaller that has the switch must be on the device first, so it comes with the next public release (or the install scripts).

## A small release: one app or two new, the rest as they are

`scripts/publish-release.sh --only euinstaller --rest <the last release's folder> [--go]` (2026-12-26; several with a comma: `--only euinstaller,eutube`,
2026-12-27). What is named is gathered from its build as
always; every other apk and deb is the last release's own file, not signed again, its time kept. A device goes by an entry's sum,
number and build time, so an unchanged entry offers nobody anything, and an own build that is newer stays. Building everything again
for the sake of one app would give every app a new number: everybody would fetch them all, and they would go over any early build of
a lower number, from a tree that may be older. `scripts/release/rest-of-release.py` refuses a last folder that is not whole and signed (one byte, one file),
and, once the new list is made, any other entry or store page that differs and an app that is missing or no newer. All files are uploaded
again, since a list has one address for its files. Tried in `test-early-publish.sh` (70 with these, one of them that the last folder is never written over).

## One key

Until 2026-12-18 `install-phone.sh` installed debug-signed apps, and a release carried the release key: Android does
not update an app across keys. Now every phone app is signed by `scripts/release/family-sign.sh`: v2 with the debug
key (what Android 8 sees), v3 with the release key and the lineage `scripts/release/eu-signing.lineage`, which says the
debug key handed over to the release key (installed data, shared id, permissions and auth kept; rollback off, so the
debug key alone can sign no update any more). Tried on the Pixel_8 emulator (Android 15), 2026-12-18:
- a debug-signed eumusic took the family-signed build as an update, its files kept;
- the family door permission (`FAMILY_SEAM`, signature level) stayed granted with a debug-signed eutime beside it;
- a debug-only build was then refused (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).

`install-phone.sh` and `publish-release.sh` both sign this way, so Jim's phone and everyone's take the same builds.

### One key: the day the old key is dropped

**What stands today, and what follows from it** (found by a hostile read of eusafe, 2026-12-24; docs/EUSAFE.md
§14.46). The lineage leaves the debug key's "permission" and "auth" rights on. Android therefore still counts an
app signed with the debug key alone as the family's: it is granted `FAMILY_SEAM`, and a comparison of signatures
between it and a release-signed family app says "same" (`EuSeam.isFamilyDoor` and the checks built on it). The
debug key is the stock Android one of the building machine, with the stock password. Whoever has a copy of that
file, and gets an app of theirs installed under a family id that is not on the phone, is believed as that app by
the others. Jim, 2026-12-24: it stays so for now. A couple of people still run debug-signed apps, and dropping
the rights would cut their apps off from each other; it is dropped when he confirms they are moved
(docs/FOR_JIM_DECISIONS.md B22). Nothing in the lineage, the keys, `family-sign.sh` or `install-phone.sh` was
changed.

**What dropping it is.** One change to `scripts/release/eu-signing.lineage`, then every app signed again and
released. On a copy first:

    cp scripts/release/eu-signing.lineage /tmp/try.lineage
    apksigner lineage --in /tmp/try.lineage --out /tmp/try.lineage \
      --signer --ks ~/.android/debug.keystore --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
      --set-permission false --set-auth false
    apksigner lineage --in /tmp/try.lineage --print-certs -v     # the first signer: permission false, auth false; installed data and shared uid still true

(Written from apksigner's own description of `lineage`; not run here, since Jim decided to keep the rights. Run
it on the copy and read what it prints before the real file is replaced.) "Installed data" stays on: that is what
lets a phone holding a debug-signed app take the release-signed one as an update, and it must not be dropped
while any such phone is left.

**What it does.**
- A phone whose family apps are all release-signed: nothing changes for the person. An app signed with the debug
  key alone is no longer granted `FAMILY_SEAM` and no longer compares as the family's.
- A phone still holding a debug-signed family app beside updated ones: that app still updates to the
  release-signed build (installed data), but until it does it is outside the family: the door between it and the
  updated apps closes (no sync of its data through eusync, no alarms shown in eutime, no Protect switches). That
  is why it waits for everyone to be moved.
- Android 8: no change either way. It reads the debug key's signature and no lineage.
- The rights are read from each installed app's own copy of the lineage, so the change is in force on a phone
  only once the apps there carry the new one: every app is signed again and released together.
- `install-phone.sh` falls back to "signed with the debug key only" where the release key is not on the machine.
  After the drop such a build is not family to release-signed apps on the phone; the fallback should then say so
  in its report line, or go.

**What to try then, on the emulator** (as on 2026-12-18): (1) a family-signed eusafe and eusync, new lineage: the
door works both ways; (2) a made-up app signed with the debug key alone, under a family id that is not installed,
asking for `FAMILY_SEAM`: not granted, and eusafe's family provider refuses it; (3) a debug-signed eumusic, then
the newly signed build over it: taken as an update, its files kept; (4) a debug-only build over a newly signed
app: refused; (5) an app signed with the OLD lineage beside one with the new: which of the two Android believes,
so the release can say whether the apps must be updated together.
A checkout without `keystore.properties` installs as built.

## Android's questions

Jim, 2026-12-21: "if its at all possible to make it so euinstaller doesnt need to get permission to install unknown app
without scanning every time would be nice, on first time ofc makes sense but with each app each update its a lot of
repetition it would be nice to cut out if theres a way to."

Two parties ask, and they are not the same. **Android** asks whether to install. **Play Protect** (Google's, in Google
Play services) asks whether to scan. euinstaller can settle the first for updates; nothing an app may do settles the second.

**What Android asks** (the rules are `PackageInstaller.SessionParams.setRequireUserAction`'s own text in the SDK's
sources, android-36.1; in the app as `core/Asking.kt`, tested):

| | Asked? |
|---|---|
| "Install unknown apps" for euinstaller | once, in Android's settings |
| A new app (Get) | always. No app without a system's privilege can put a new app on unasked |
| An update, Android 12 and newer, euinstaller is the app's installer of record | **no** |
| An update of an app that came another way (adb without `-i`, a file opened by hand, an euinstaller before 2026-12-18) | once; that install makes euinstaller its installer of record, and the next ones are not asked about. The page says why, once on the phone (`ONCE_WORDS`), not at every update |
| euinstaller's own update | no (an installer updating itself needs no record) |
| An update of an app made for too old an Android | **every time**. The floor rises with each Android: target level 29 on Android 12, 30 on 13, 31 on 14, 33 on 15, 34 on 16. **euhome targets 32 on purpose** (its Bluetooth switch, `euhome/build.gradle.kts`), so on Android 15 and newer every euhome update is asked about; its page in euinstaller says so (Jim, 2026-12-21: left as it is). eutube targets 34: the next Android after 16 may ask for it. Everything else targets 35 or more |
| Any update, Android 8 to 11 | every time |

What makes the "no": a session of euinstaller's own (it has been one since the first version) with
`USER_ACTION_NOT_REQUIRED`, the manifest's `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (a normal permission: nothing is asked for it),
and euinstaller as installer of record. `install-phone.sh` installs with `-i com.eumeter.euinstaller` once euinstaller is
on the phone, which writes that record over adb: after one run of it every app on Jim's phone is euinstaller's and no
update asks (but euhome's, above). A public user's phone gets there after the first update of each app.

**Update ownership (Android 14) is not asked for.** `setRequestUpdateOwnership(true)` needs one more permission,
`ENFORCE_UPDATE_OWNERSHIP`, and only takes at an app's FIRST install. It would make any other installer (Play, Galaxy
Store, both of which may otherwise update unasked) ask "update from here instead?" before taking a family app over.
Today no other store carries the family's apps, and none could update them without the family's key, so it guards
nothing yet. Jim, 2026-12-21: not now; again if the family goes on Play. adb is exempt from that question either way, so
`install-phone.sh` would keep working as it does.

**What Play Protect asks**, as Google writes it (developers.google.com/android/play-protect/warning-dev-guidance and
support.google.com/android/answer/2812853, read 2026-12-21): when an app from outside Play is installed and Google has
never seen that exact file, it asks to send it for a scan ("Play Protect hasn't seen this app before"), and "if you're
an app developer, you may be asked to send each new version of your app to Google". Appeals "won't remove this
message". So what decides it is whether Google already knows the file, not who installs it: the first phone to take a
new build is asked, and Jim's is that phone for every build. What is ours to set is set:
- the session says the file comes from a store (`PACKAGE_SOURCE_STORE`, Android 13 on). Google blocks outright, with no
  question, some apps that come from "internet-sideloading sources" (a browser, a chat, a file manager) and ask for SMS,
  notification or accessibility access; eumessages asks for the first two. A store is not such a source;
- euinstaller is the installer of record, and the reason kept is "the person asked" (`INSTALL_REASON_USER`);
- an update carries the same signer as the app it replaces (it always did).
Not known, and not seen: whether the scan question is put when an update goes on in the background with nobody at the
phone. euinstaller never switches Play Protect off and never tells anyone to. Play Protect has a setting of its own,
"Improve harmful app detection", which sends unknown apps to Google without asking each time; whether that removes the
question is not known here, and it is the person's to choose. Samsung's Auto Blocker, where it is on, refuses every
install that is not from Play or the Galaxy Store, euinstaller's too; euinstaller says what Android said.

**What still protects, asked or not** (the hostile pass, 2026-12-21):
- nothing changed in what is checked: the list's signature, then size and SHA-256 of the download, then its package and
  its signer, all BEFORE the session is made; the session is written from that same private file;
- a new app is never put on unasked: the daily check only updates what is installed, and Android asks for a new one anyway;
- a signer that changed is refused twice, by euinstaller (`signedByFamily`) and by Android;
- a hostile list needs the list key, and even then can only name files signed with the family's key, of the family's
  packages. What it could do is name an OLDER family-signed build of an app: Android refuses a lower version number,
  but the family's version numbers do not move with every build, so an older build with the same number would go on,
  now with nobody pressing a button. Closed 2026-12-21 ("One number", above): the number rises with every release,
  euinstaller refuses a lower one before making a session, and Android refuses it itself;
- an update ends the app it replaces. From Android 14 the daily check asks Android first whether the app is being used
  (`checkInstallConstraints`, `GENTLE_UPDATE`) and leaves it for the next day if so: a ringing alarm is not cut off by
  an update. On Android 12 and 13 there is no such question to ask, and no way without a permission to know which
  app is playing or in front: there, while sound is playing on the device, only an app that itself plays (it has a
  media playback service: eutube) is left, so a film on a TV is not ended in the middle, and every other app is
  updated (2026-12-28; before, every app waited; `leftForLater` in `core/Asking.kt`, tested; never run on an
  Android 12 or 13). A silent app in front there can still be ended;
- an update that asks Android for something the build before did not says so in its line under Lately (ordinary
  permissions are given at install with no question; the ones Android asks the person for are still asked by the app);
- a TV: the same rules, Android TV 12 or newer for "no"; it shows only eutube, itself and what the TV has.

**How an update is told** (no standing notification, no amber mark): Updates ends with **Lately**, one quiet line for
each app put on or updated, the newest first, thirty at most: "eumusic updated by itself, 2026/12/21 03:12". An update
that needs a question while the page is not open waits on the page ("Allow"), and is told in a notification only if
"Tell me when an update needs me" is switched on (which is when Android asks for that permission). Settings says in
four lines what is still asked and by whom.

Permissions: INTERNET, REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION, ACCESS_NETWORK_STATE (the daily
check waits for an unmetered network; Android requires it for that), RECEIVE_BOOT_COMPLETED (the daily check kept
across restarts), POST_NOTIFICATIONS (asked only when switched on).

## An update that waits for its app (computer, 2026-12-23)

An app that is running is never updated under itself: its new build is staged and goes on once the app is closed
(docs/DESKTOP_UPDATES.md). Jim, 2026-12-23: eumessages had gone on for three days with no window and no icon, and
"Ready, waiting for the app to be closed" left him with nothing on screen to close. Two things follow.

- **The row says what is still running.** euinstaller asks the app on its family socket (eu-desk `FamilyQuit`:
  `hello` says whether it has a window and whether its tray icon shows): "eumessages is still running, with no
  window", "eusync is still running, in the tray", "euview is open". An app from before that day says nothing of
  itself: "… is still running. Open it, then quit it from its own menu". Nothing answering for this person: the
  plain "Goes on when you close …" (the helper counts every account's programs; the socket is this person's).
- **Quit and update.** The button asks the app to quit, by its own Quit on its socket: it saves what it holds
  (eumeter its open editors, eusafe locks and clears what it copied), its tabs go home, and it ends itself. Never
  a kill, never as root; the socket is the person's own, so whoever can ask could already close it. The helper,
  which looks every two seconds, then puts the update on, and the row follows for twenty seconds. What is said
  after: it has quit and its update goes on (and, for one that was in the tray, that it is started again from the
  menu: nothing is ever relaunched); it cannot be asked (a version from before: open it and use its own Quit, or
  log out); it said yes and is still there (it may be asking something in its window).

- **euinstaller's own update** (2026-12-25). It cannot go on while euinstaller is the window being looked at, so its
  row says so ("euinstaller's own update is ready. It needs euinstaller closed for a moment") and its button is
  **Update and open again**: a small script outside euinstaller (`Computer.reopenAfter`) waits until the program is
  gone and the helper has put the update on (or put the old one back), then starts it; after two minutes it starts
  it in any case. It is the one program started again, since the press says so. The script's command line names no
  file under /opt, or the helper would take it for euinstaller still running.
- **What a closed copy left behind** (2026-12-25; docs/FAMILY_UI.md §22, "Closed is gone"). An update that waits
  for an app that answers nobody: if what runs is only a copy frozen in Java's exit, euinstaller ends it (eu-desk
  `EndSure.clearLeftovers`; its saving is over, or it is left alone), and the helper goes on. Seen with
  euinstaller itself: closed on 23 December, its update still waiting on the 25th.

Since the same day no family program stays running where it cannot be seen (docs/FAMILY_UI.md §22), so the
first case should not come up again; the row and the button stay for the tray apps and for a window left open
on another workspace.

## With the screen locked (Jim, 2026-12-30)

An app whose page is not on the screen is soon stopped by Android, its connections with it, so "Update all" stood still
once the phone locked. A press on Install or Update now also sets a job (`CheckJob.HOLD`, expedited from Android 12)
that does nothing but last as long as the work (`Updater.held`). It needs no permission and shows no notice. Ended early
by Android, it is set again by Android, and what is still wanted is kept (`Store.wanted`), so it goes on in a new process
too. A cut download goes on from the byte it reached (`core/Download.kt`). While the page is watched and something is
being put on, the screen stays on. An update Android asks about still waits for the person.

Seen on an emulator (2026-12-30, `tests/locked.sh`, airplane mode, 4 of 4): with the screen dark a slow download was cut,
went on from the byte it had reached, and the update went on; the job ended with it. The job was started by hand there
(it waits for a network, and airplane mode has none); Android starting it by itself is not seen yet.

## A nudge from the family

Jim, 2026-12-27: "Our apps can also update themselves, euinstaller should itself but apps can even ping euinstaller to
check for updates and trigger it if it wasn't for any reason."

**Why the daily check can fail to happen** (read from the code and from Android's and systemd's own rules):

| | Where | What stops it |
|---|---|---|
| 1 | Phone, TV | euinstaller was put on and never opened. Its daily job is set when its process first starts (`InstallerApplication`), and Android starts nothing of an app that was never started |
| 2 | Phone, TV | Android stopped it ("Force stop", or a maker's battery manager that does the same): its jobs are dropped with it, the one "kept across a restart" too, until it is opened again |
| 3 | Phone, TV | the battery rules. An app nobody opens sinks to Android's rare or restricted bucket, where a job may run once a day at best and, restricted, only while charging; a maker's "sleeping apps" list stops it altogether. Nobody opens euinstaller: that is the point of it |
| 4 | Phone, TV | the job's own period. Android runs a job "once in each 24 hours", at a moment of its choosing: late in one period and early in the next is legal, and so is nearly two days between two runs |
| 5 | Phone, TV | the check ran and failed (no connection, a list half replaced). The job reports done, and the next try is the next day's |
| 6 | Phone, TV | the app was in use when the check came (from Android 14 it is left; on Android 12 and 13 an app that plays is left while sound plays): next day. An app in use every evening at that hour is left every evening |
| 7 | TV | a box whose power is cut with the TV: the job has only the hours the TV is on, in which the app that matters (eutube) is the one in use |
| 8 | Phone | never on Wi-Fi, or the battery low whenever it is: the check waits for an unmetered network and a battery that is not low. By design, and a nudge does not change it |
| 9 | Any | "Update by itself" switched off. The person's choice, and a nudge does not change it |
| 10 | Computer | the timer waits up to an hour after it is due (`RandomizedDelaySec=1h`), also after a start that catches up a missed day. A computer used for less than that each day may be looked for on no day |
| 11 | Computer | six tries without a connection end the day's look (`StartLimitBurst=6`); the next is the next day's |
| 12 | Computer | the timer is not running: stopped or masked by hand, or the package was laid where systemd was not running |

Of these a nudge mends 1, 2 and 5 (the job is set again; a failed check is tried again within hours and not the next
day) and 10 to 12. For 3, 4, 6 and 7 it is one more chance each time an app is opened, under the same rules of
Android: the job it sets is a job like the daily one, and Android may put that off too. 8 and 9 it leaves as they
are, on purpose.

**What a nudge is.** A family app that starts says "check, if you have not lately". It says it to euinstaller through the
family's own door and to nobody else; it fetches nothing, reads nothing and learns nothing. An app with no internet has
none after this, and no app holds a permission more than before (no manifest changed). euinstaller decides, and what
it then does is its own daily check: the same job under the same conditions, which puts on what the daily check would
have put on and asks what it would have asked. A nudge names no app and no file and carries no word of the caller's.

**Never forced.** Where euinstaller is not installed nothing is asked, kept, said or offered. Nothing comes to the
front, and nothing is shown by the app that nudged; an update is told as it always is ("How an update is told").

| | Phone, TV | Computer |
|---|---|---|
| Who nudges | every app that carries eu-seam (the 15 Gradle apps besides euinstaller): `EuNudge.atStart`, from `EuFamilyProvider.onCreate`, the one place each passes as its process starts | every app that carries eu-desk: `DeskNudge.atStart`, from `FamilySocket.start`, and only when the program is an installed one (it runs from `/opt/eu…`), so that a test or an app run from its source never reaches the real helper |
| When | 10 seconds after the process started, on a thread of its own: no start waits for it | the same |
| How often | once per start, and one app no more than once in 6 hours (the time of a file in Android's no-backup folder) | once per start, and all of one person's apps together no more than once in 6 hours (`~/.local/state/eu/nudged`) |
| The door | `nudge` on `com.eumeter.euinstaller.family` (FAMILY_SEAM, signature level; `EuSeam.call` first checks that the door is euinstaller's own) | a connection to `/run/eu-updates-nudge.sock` that says nothing (systemd's `eu-updates-nudge.socket`, one run of `eu-apply-updates nudge` for each); no program is started by the app, so no password can be asked |
| Who is let in | the family: the door's permission, and again in euinstaller (`Nudge.family`: a `com.eumeter.…` package signed as euinstaller is, as Android names and signs it). A stranger gets no answer | anyone on the computer: all it can bring about is the look the timer makes anyway |
| Taken when | "Update by itself" is on, the last DAILY check that read its list is 24 hours old or more (a look at the page does not count: it puts nothing on), and no nudge was taken in the last hour | fetching is on, the last look that went well, every download of it, is 24 hours old or more (`fetch/good`), and no nudge was taken in the last hour (`fetch/nudged`) |
| A failed check | moves neither time of a good one: the next nudge, an hour later at the soonest, is taken | the same |
| A clock set back | a time ahead of the clock counts for nothing, at both ends | the same |
| What is done | the daily job is set again if Android had dropped it, and the daily check runs once as a job of its own (`CheckJob.NUDGED`): unmetered network, battery not low, kept across a restart | `eu-apply-updates fetch`, as the timer runs it |
| The app that nudged | is in the person's hands this minute, and an update ends the app it replaces: it is not updated by that run (`daily(except)`). An update left for that, or because its app was in use, is looked at again 3 hours later, 3 times at most, then left to the next day | an update goes on when its app is next closed, as always |

**An older euinstaller** does not know the word and answers nothing. Being asked has still started it (Android starts
an app whose door is knocked on, a stopped one too), and it sets its daily job as it starts: rows 1 and 2 are mended
for an euinstaller of 2026-12-25 or later. An earlier one is not seen by the other apps at all: Android shows an app
only the apps it names (eu-seam's `<queries>`, where euinstaller is not named) or that take a link it may send, and
euinstaller takes the family's `eu://` links since that day. No manifest was changed for this.

**The numbers**, in one place: 10 seconds, 6 hours (the app's side, `EuNudge`, `DeskNudge`); 24 hours, 1 hour, 3 hours
three times (euinstaller's side, `core/Nudge.kt`; the helper's `NUDGE_FRESH`, `NUDGE_TRY`). So the list is read at most
once an hour while every read fails, once a day when they go well, and three times more on a day when an update was
left behind.

**Left out, and why.**
- eutube, on the phone and on a TV. It has no family door and does not hold FAMILY_SEAM (`eutube/permissions.allow`);
  to nudge it would need that permission, which is Jim's to give. On a TV with only eutube and euinstaller nothing
  nudges yet; rows 1 to 7 stand there as before. Asked of Jim, with the answer recommended: yes.
- eubrowser, eumail, euoffice and eukeyboard on the phone hold the permission and have doors of their own, written
  in their layers and not eu-seam's: each would take its own copy of some thirty lines and one of its long builds.
  Not built.
- eubrowser, eumail, eutube and euoffice on the computer start through layers of their own, not eu-desk. Not built.
- The computer's side reaches a computer when its helper is next updated (the package, or `install-desktop.sh`).

**Seen on an emulator** (2026-12-29, Android 17, airplane mode, 35 of 35): eumusic, eucalendar and eureferences each
start with the nudge in them; euinstaller, put on and never opened, was started by eumusic's 12 seconds after eumusic
was asked to open, set its two jobs, and nothing came forward; after Force stop the next nudge brought it back; with
"Update by itself" off it did nothing. A start costs no more: 48 cold starts of eumusic, median 1930 ms with it and
2168 ms without (2026-12-27). **Not tried:** any real phone, and systemd's own socket: the helper was run through
`systemd-socket-activate`, which hands a connection over the same way, and the two unit files pass
`systemd-analyze verify`.

## Tests

- `scripts/gb :euinstaller:testDebugUnitTest`: the list's signature (made with openssl, as a release's), a changed
  list, another key, an older list, other packages, plain http; what is offered; the signer rule; what Android will
  ask (`AskingTest`: the floors, another installer, itself, euhome's level 32, the quiet line, new permissions).
- `scripts/gb :euinstaller-desktop:test`: the window's side on a throwaway folder: what this computer has, a list not signed,
  opening on what was known, the helper's words; an update that waits: a made-up app on a socket of the test's own
  is named as running with no window, asked to quit and gone, one from before is named and cannot be asked, and
  with nothing answering the plain words stay. `StoreShotsTest` draws the store for its own page.
- "Early builds" (2026-12-26): `EarlyTest` (each list in the other's place, half of one and half of the other, another key, an
  older one; which build is offered; the pages), `EarlyComputerTest` (the window: off, on, no password, off again, lists not
  believed), `scripts/desktop-updates/test_early.sh` (the helper over http from 127.0.0.1, 47: the switch, what stays, and the attacks,
  against the helper from before too), `scripts/release/test-early-publish.sh` (publish-release.sh whole, on a throwaway copy with
  throwaway keys and a stand-in for `gh`, 38), `scripts/release/test-eu-version.sh` (a branch beside main).
  `euinstaller/tests/early.sh` on the emulator in airplane mode, both lists over `adb reverse`: 17 of 17 on 2026-12-26 (the switch
  pressed on the screen, the early build put on, off again, the daily check leaving it, each list in the other's place refused).
  **Not tried:** a real early release on GitHub, any real phone, a TV, the computer's window and its password question.
- "A nudge from the family" (2026-12-27): `NudgeTest` (euinstaller: a day old, fresh, a failed check, twenty apps at once, a clock
  set back, the switch off, a stranger, three later looks), `EuNudgeTest` (eu-seam: six hours, never itself, the start does
  not wait), `DeskNudgeTest` (eu-desk: one connection that says nothing, six hours between all apps, no helper, only an
  installed program), and the helper's `nudge` in `test_fetch.sh` (21 of its 50), once through `systemd-socket-activate`. Each rule was taken out and its test seen to
  fail (22 in the Kotlin, 9 in the helper). `euinstaller/tests/nudge.sh` is the emulator's part: 35 of 35 on 2026-12-29.
- `scripts/desktop-updates/test_fetch.sh`: the computer's fetch on a throwaway tree with a key of its own and file://
  addresses: staged when newer, not when not installed, not over a newer local build, not over the same source; a bad
  signature, a wrong file and an older list refused; off and on; get, remove, and what `do` lets through (29). `scripts/desktop-updates/test.sh` still passes (48).
- `euinstaller/tests/e2e.sh` (emulator, under `scripts/eu-run --mem 10G`): a list signed with the real key served to
  the emulator from this computer. 14 of 14 on 2026-12-18 (Pixel_8, Android 15, given 6 GB): Update over a
  debug-signed eumusic (one question; files kept, key move carried, euinstaller its installer), the next build by the
  daily job with no question, Get for eutime (holding the family door permission), a changed list refused. It found
  a crash first: Android 15 refuses a job that waits for Wi-Fi from an app without ACCESS_NETWORK_STATE, which
  ended euinstaller as it started; added, and a failed schedule can no longer end the app.
  25 of 25 on 2026-12-21 (the same emulator, which reports Android 17, level 37, Google's own image with no maker's
  layer; Play Protect switched off for the run, as before). The questions Android put, with their words:
  "Update this app? eumusic, Cancel / Update" at the first update of an app adb had put on (once); none at the next
  update by the daily check; "Install this app? eutime, Cancel / Install" at Get; none at the first update of an app
  put on with `adb install -i com.eumeter.euinstaller` (install-phone.sh's way); none when adb installs over an app
  euinstaller put on. Also seen: Android keeps the install as a store's (package source 2), the line said once is
  said after the first question and not again, and Lately says "updated" and "updated by itself" with the time.
  27 of 27 later the same day, with every app built on the family's one number (2026122100): the same, and a newer
  list naming an earlier release's eumusic (number 1) over the one on the phone was neither put on by the daily
  check nor offered as an update. The refusal before a session is made (`olderThanHere`) is in `VersionTest` (7): the
  page cannot reach it, because such a build is never offered.
  **Not tried, 2026-12-21:** the four layer apps built with the number (their edits were checked against upstream's
  own text, each finds its one line; the builds take hours and were not run); a release made with
  `publish-release.sh build` since; any real phone, Jim's Samsung among them (One UI has its own installer screens and
  Auto Blocker); Play Protect's question in any form; Android 12 to 16 (only this one image is on the computer: the
  floors for those are Android's written ones, not seen); an Android before 12; a TV; an app held back because it was
  in use; euhome's question at every update on Android 15 and newer (the rule is Android's text, the case was not run).

## Mark

I2e: I2's tray and dots as they were, the column only bent a little from the vertical. Jim, 2026-12-18, after
round 1 (`docs/marks/euinstaller-candidates.png`): "i1 too much like eusync, i think i2 is better there, but dots can
be a bit curved coming in for more playful vibe more like other apps." Round 2 (`docs/marks/euinstaller-candidates-2.png`,
I2a was in for a while) overdid it, and he said: "not 3d and not a hook i want, just a light curve from the vertical it
was at". Round 3 (`docs/marks/euinstaller-candidates-3.png`) is I2 beside I2e; I2e is in.

## Later

- F-Droid repositories: their signed index (`index-v2.json` and its JAR signature) as more sources beside the
  family's list, each source's key pinned when the person adds it.
