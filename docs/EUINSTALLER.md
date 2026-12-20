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
| Where | `euinstaller/` (Gradle module, `com.eumeter.euinstaller`) | `scripts/desktop-updates/eu-apply-updates fetch`, run daily by `eu-updates-fetch.timer` (by the clock, caught up after sleep). A computer set up from the source takes eubrowser, eumail, eutube and eushell from the releases too after `scripts/desktop-updates/follow-releases.sh` |
| Shown as | its own app: the family, what this phone has, Update / Get | no window: `eu-apply-updates status` and the helper's log |
| Installs | a newer build of the apps the phone has (by itself, once a day on an unmetered network, switch on by default); a new app only when the person presses Get | a newer build of the apps the computer has, each when that app is next closed; a new app only when asked by name: `sudo eu-apply-updates get <app…>` (or `all`; with no name it lists them) |
| Public users get it as | `euinstaller.apk` in a release (the same file as `euinstaller-<date>.apk`, under a name that never changes: `…/releases/latest/download/euinstaller.apk`) | `euinstaller.deb`, likewise (`scripts/desktop-updates/make-deb.sh`) |
| Jim's devices | `install-phone.sh` puts it on first | `install-desktop.sh` sets up the timer (setup.sh) |

**On a TV** (2026-12-19; Jim: "might even want the tv version to have euinstaller to update eutube automatically"):
the same app, on the TV's home screen (LEANBACK_LAUNCHER, a banner made of its mark unchanged). It shows eutube and
itself, and any other family app the TV already has (`OnTv.shows`); the page keeps in from the edges, the remote starts
on the first thing that can be pressed, and a line shows where it is. Android 12 and newer updates with no question;
older ones ask at each update, on the page. Android 8 at least. Not seen on a TV.

**The apps that are not one package** (2026-12-19): eubrowser, eumail and eutube on the computer are Mozilla's program
fetched from Mozilla with our layer, in the person's own folder. `scripts/desktop-updates/make-layer-debs.sh` packs the
layer and its installer (`/usr/share/eusuite/<app>/start`): the first start from the menu sets the app up with a
progress window, a newer package is laid at the next login or start, and an app installed from the source is never
touched. eushell (GNOME's part) is a package too. The same commit gives the same files.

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

The family's version numbers do not move with every build, so "newer" is decided by time and source
(`core/Family.kt` `decide`, `cmd_fetch` on the computer):
1. the same file (SHA-256) as installed or waiting: up to date;
2. the install was built from the very commit the list was built from: up to date (`install-phone.sh` tells the phone
   app over adb, through a receiver only the shell can reach; `install-desktop.sh` tells the helper with
   `stage --from`, only for a tree with no uncommitted changes);
3. what is installed came from an earlier list (euinstaller put that very file on): an update, whenever it was built (an
   app got at noon must still take the build made that morning and published that evening);
4. the list's build is later than this device's install of the app: an update;
5. otherwise the device's own build is the newer (a developer's): nothing is offered over it.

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
A checkout without `keystore.properties` installs as built.

## Android's questions

- Installing anything needs "Install unknown apps" for euinstaller, which Android asks once, in its settings.
- A new app (Get) always asks.
- An update asks until euinstaller is the app's installer of record. From Android 12, an update of an app euinstaller
  installed goes on with no question (`USER_ACTION_NOT_REQUIRED`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`).
  `install-phone.sh` installs with `-i com.eumeter.euinstaller` once euinstaller is on the phone, so Jim's phone gets
  there at once; a public user's phone gets there after the first update of each app.
- An update that needs a question while the page is not open waits on the page ("Allow"), and is told in a
  notification only if "Tell me when an update needs me" is switched on (which is when Android asks for that
  permission).

Permissions: INTERNET, REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION, ACCESS_NETWORK_STATE (the daily
check waits for an unmetered network; Android requires it for that), RECEIVE_BOOT_COMPLETED (the daily check kept
across restarts), POST_NOTIFICATIONS (asked only when switched on).

## Tests

- `scripts/gb :euinstaller:testDebugUnitTest`: the list's signature (made with openssl, as a release's), a changed
  list, another key, an older list, other packages, plain http; what is offered; the signer rule.
- `scripts/desktop-updates/test_fetch.sh`: the computer's fetch on a throwaway tree with a key of its own and file://
  addresses: staged when newer, not when not installed, not over a newer local build, not over the same source; a bad
  signature, a wrong file and an older list refused; off and on. `scripts/desktop-updates/test.sh` still passes (48).
- `euinstaller/tests/e2e.sh` (emulator, under `scripts/eu-run --mem 10G`): a list signed with the real key served to
  the emulator from this computer. 14 of 14 on 2026-12-18 (Pixel_8, Android 15, given 6 GB): Update over a
  debug-signed eumusic (one question; files kept, key move carried, euinstaller its installer), the next build by the
  daily job with no question, Get for eutime (holding the family door permission), a changed list refused. It found
  a crash first: Android 15 refuses a job that waits for Wi-Fi from an app without ACCESS_NETWORK_STATE, which
  ended euinstaller as it started; added, and a failed schedule can no longer end the app.

## Mark

I2e: I2's tray and dots as they were, the column only bent a little from the vertical. Jim, 2026-12-18, after
round 1 (`docs/marks/euinstaller-candidates.png`): "i1 too much like eusync, i think i2 is better there, but dots can
be a bit curved coming in for more playful vibe more like other apps." Round 2 (`docs/marks/euinstaller-candidates-2.png`,
I2a was in for a while) overdid it, and he said: "not 3d and not a hook i want, just a light curve from the vertical it
was at". Round 3 (`docs/marks/euinstaller-candidates-3.png`) is I2 beside I2e; I2e is in.

## Later

- F-Droid repositories: their signed index (`index-v2.json` and its JAR signature) as more sources beside the
  family's list, each source's key pinned when the person adds it.
- A desktop window (the computer's state, a Look now button), if wanted.
