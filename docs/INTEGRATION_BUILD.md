# Integration: the build plan (2026-11-17; nothing built)

The thinking is in [INTEGRATION.md](INTEGRATION.md): what should connect,
what is duplicated, and why. This page is the order of work, concrete
enough to start from. It was written from a read of the code while another
session was changing it, so §8 lists what to re-check first.

**Do not start while another session is editing the apps.** Stage 1 moves
shared files that session is touching.

## 1. Before anything

1. The other session has finished and the tree is committed. On 2026-11-17
   there were about 70 uncommitted paths, and the count was rising.
2. A snapshot is taken (`git stash create`, plus a tar of untracked files)
   before any stage that moves files.
3. The sign-offs in §7 are answered.

## 2. What already exists (do not build again)

Built by the other session on 2026-11-16/17, found in the tree:

| Piece | Where | What it already answers |
|---|---|---|
| Family look: palette, type, shapes, bar, settings rows, confirm dialog | `ui-core/…/ui/files/EuFamilyTheme.kt`, `EuFamilyParts.kt`, `EuGlyphs.kt`; rules in [FAMILY_UI.md](FAMILY_UI.md) | the shared theme (INTEGRATION §10.3), for euview, eufiles and eumessages so far |
| `eu-widget-kit`, an Android library: one widget face (`EuFace`), tone picker, glyphs | `eu-widget-kit/`; used by euweather | **live faces on the phone** (INTEGRATION §3.4): a family app's widget, hosted in eumeter through euhome |
| `PinWidgetActivity` + `PinInbox` in eumeter | `app/…/widget/` | **Put on home for widgets**: an app's "Add to the home screen" now reaches eumeter, which asks once and places it |
| `COLOUR_SEAM` + `ColourSeamProvider` | `app/…/widget/`, kit's `EuFavourites` | the first piece of shared appearance: one list of favourite colours, eumeter's when present, the app's own otherwise |

Consequences for this plan:

- On the phone, a "face" **is** a family widget from the kit. No second
  mechanism is added. Only the desktop needs a face of its own (stage 9).
- "Put on home" needs adding only for **links** (stage 4), beside the
  widget path, in the same manner: the ask, then `PinInbox`.
- `EuFavourites` is the pattern for every seam client: try eumeter, fall
  back to a local copy, never fail.

## 3. The shared family module: four small parts

One module cannot serve everything, for a reason already met by ui-core:
desktop apps use JetBrains Compose and phone apps use AndroidX Compose,
the package names are the same, and a compiled jar of one collides with
the other. So code with Compose in it is shared **as source**, and code
without it is shared as an ordinary module.

| Part | Kind | Holds | Used by |
|---|---|---|---|
| `eu-common` | plain Kotlin module (no Android, no Compose) | safe file write; CSV read and write; zip read; the family link; the use-stream shape; conflict-copy names; device identity model; search matcher; app registry (name → package, program) | every app, phone and desktop, as a normal dependency. `core-sync` depends on it |
| `eu-look` | shared source folder (as `eulock-ui` is today) | the family look moved out of `ui-core/…/ui/files`; later the shared grid and the shared use views | every Compose app, by `srcDir` |
| `eu-seam` | Android library | the `FAMILY_SEAM` permission; the seam client (`try the other app, else null`); the provider base class; signature check | every phone app |
| `eu-desk` | plain Kotlin module (desktop) | single instance; the family socket; raising a window; autostart entry; XDG paths; posting a notification | every desktop app |

`eu-widget-kit` stays as it is, beside `eu-seam`.

Rules for the parts:

- `eu-common` depends on nothing in the repo. Nothing from eumeter's
  record model goes in it.
- An app with internet may depend on all four. None of them can read the
  record: no record-reading code lives in them.
- Each piece arrives with the tests of the best existing copy, and each
  old copy is deleted in the same change that switches its caller.

## 4. Seam conventions (decided once, used by every stage)

**Phone**

- One new signature permission, `com.eumeter.permission.FAMILY_SEAM`, for
  all new everyday seams. All family apps are signed alike, so separate
  permissions per pair add no protection between them. The existing
  SYNC / HOME / MESSAGES / COLOUR seams stay. Secrets keep their own
  (`KEY_SEAM`, in the eulock plan).
- Each app that offers anything has one provider,
  `com.eumeter.<app>.family`, answering `call(method, arg, extras)`:
  - `hello` → `{version, offers:[…]}`. Everything else is optional.
  - An unknown method returns null. **A null, an exception and a missing
    app all mean "absent"**, and the caller carries on without it.
- Things eumeter announces go out as a broadcast guarded by the same
  permission, and can also be asked for with a `call`, for an app that
  started late.
- Opening a thing is always an ordinary VIEW of an `eu://` link, sent to
  the family app's package by name.

**Desktop**

- One socket per running app: `$XDG_RUNTIME_DIR/eu/<app>.sock`, folder
  0700, socket 0600. One JSON line in, one out, 64 KB at most. Built on
  eulock's bridge (the best of the three today), with eusync's hardening:
  a deadline per connection, an accept loop that never blocks, short
  client timeouts, recovery from a wedged instance.
- Common ops every app answers: `show`, `status`, `open {link}`. Others by
  offer: `face`, `search`, `pin`, `use`.
- Anything sensitive keeps eulock's pairing: the person says yes once in
  the answering app, the caller keeps a token.
- eusync's present TCP line protocol and eumessages' "show" file keep
  working for one release beside the socket, then go.

**Both**

- A seam is a switch in the offering app, off until turned on (the
  exception: `hello`, `show`, `open`, which reveal nothing).
- Every reply carries `version`. A newer caller must work with an older
  answerer.

## 5. Stages

Each stage leaves every app working and can be the last one done.

### Stage 0 — repairs found while planning (small, independent)

| Fix | Where | Why |
|---|---|---|
| Guard the `com.eumeter.app.action.EUSYNC` activity action | `app/src/main/AndroidManifest.xml:122`, `MainActivity.kt:145-194` | **any app on the phone can send it today**, including "purge this writer" and "leave this room". Check the caller's signature, or move the extras behind `SYNC_SEAM` |
| Guard eufiles' `OPEN_PLACE` the same way | eufiles manifest | open to any app |
| eufiles-desktop reads `folderPath`; eumeter writes `folder` | `eufiles-desktop/…/DesktopLibrary.kt:87`, `desktop/…/Prefs.kt:78` | the lookup of eumeter's folder can never succeed |
| eufiles-desktop `DeskConfig.save()` writes straight over its file | `DesktopLibrary.kt:56` | the torn-file fault eusync had on 2026-09-05 |
| One signing key per build kind for every phone app | `eubrowser/android/build.sh:35` signs with the release key while the rest of the phone family is debug-signed; eumaps has no signing block | a signature seam between differently signed apps silently fails. **Every seam below depends on this** |
| `isEuFamily` learns eumessages and eubrowser | `ui-core/…/widget/Widgets.kt:151` | |

Done when: a test app without the family signature cannot trigger the
EUSYNC extras; `./install-phone.sh` reports no signature mismatch.

### Stage 1 — `eu-common`

1. Create the module; `core-sync`, `eusync-core`, `eulock-core` and every
   app depend on it.
2. Move in, one piece per change, switching callers as each lands:

| Piece | Take from | Replaces |
|---|---|---|
| `SafeFile.write / read` (temp file, flush to disk, atomic move, plain-move fallback) | `eulock-core/…/Vault.kt:132` (the most careful) | about twelve copies; on the phone `android.util.AtomicFile` stays where already used |
| `Csv.parse / line / sniff` | `ui-core/…/files/Csv.kt` plus a writer | `BrowserUseFormat.records`, `Import.parseCsv`, `HabitsExport.csv`, `BackupUseCase.csvField`, and `PhoneUseFormat`'s comma split |
| `ConflictNames` | `eusync-core/…/ConflictSet.kt` | the copies in ui-core, core-sync, eulock |
| `EuLink` (parse, format, label) and `EuApps` (name → package, program, mark) | new | — |
| `Match` (one text matcher and ranking) | `ui-core/…/cabinet/CabinetSearch.kt` | eufiles `Catalog.search`, eulock `Matching.kt`, the two eumessages LIKE searches |
| `DeviceIdentity` (id, name, kind) | new; see stage 8 | — |

Care:

- `PhoneUseFormat` files are sealed and already on disk. Switching its
  parser must read every existing file identically: add a test over
  sample lines before changing it, and never rewrite a sealed file.
- Search ranking in eumeter must not change; the shared matcher starts as
  eumeter's own.

Done when: all existing suites pass (`:core-sync:test`,
`:eusync-core:test`, `:eulock-core:test`, `:ui-core:test`, `:desktop:test`,
`:app:testDebugUnitTest`) and no copy listed above remains.

### Stage 2 — `eu-look`

1. Move `EuFamilyTheme.kt`, `EuFamilyParts.kt`, `EuGlyphs.kt` from
   `ui-core/…/ui/files/` to the `eu-look` source folder. euview, eufiles
   and ui-core point at it; eumessages' `sharedFamilyLook` copy task
   becomes a plain `srcDir`.
2. Bring the remaining copies onto it, one app per change: eulock-ui
   `Theme.kt`, eumessages-desktop `Theme.kt`, eusync `Theme.kt` and
   eusync-desktop's inline scheme, euweather and euhome's inline themes.
3. eumeter's own `EumeterTheme` keeps its extras but takes its base
   colours from the same file, so "copied value for value" ends.
4. One accent function: today `withAccent` exists twice with different
   mixing (`ui-core/theme/Accent.kt` takes a hex string; eumessages' takes
   a colour and also tints secondary). Keep eumeter's.

Done when: one palette file exists; each app's screenshot tests (where
they exist: eulock, eumessages) are unchanged or changed only towards
FAMILY_UI.md. Jim looks at eusync, whose old theme differs most.

### Stage 3 — `eu-seam` and `eu-desk`

1. `eu-seam`: the permission, `EuSeam.call(ctx, app, method, …): Bundle?`
   (null when absent; modelled on `EuFavourites.remote`), `EuSeamProvider`
   base (checks the caller's signature, answers `hello`), `EuSeam.open(link)`.
2. `eu-desk`: `SingleInstance`, `FamilySocket` (server and client),
   `RaiseWindow` (from `desktop/…/ui/X11Windows.kt`; eumessages' `Hand.kt`
   copy goes), `Autostart`, `XdgPaths`, `DeskNotify`.
3. Every app gains its `…family` provider and its socket, answering only
   `hello` / `show` / `status` / `open`. Nothing else yet.
4. eusync-desktop and eumeter's `EusyncCall` move onto `FamilySocket`,
   keeping the old port for one release. eulock's bridge and eumessages'
   web socket become ops on their app's family socket.

Done when: from each app, `hello` to every other installed app answers,
and to a missing one returns null within the timeout; killing an app
mid-call never hangs the caller (test in `eu-desk`).

### Stage 4 — links, and Put on home for links

1. **Opening.** Each phone app takes VIEW for `eu://<its name>/…`; each
   desktop app answers `open`. A desktop dispatcher is registered for the
   scheme (the `.deb` repack step that already patches each `.desktop`
   file adds `x-scheme-handler/eu` to eumeter's).
   - First link kinds: eumessages `thread`, eumaps `place` and `search`,
     euweather `place` (its first inbound entry point), eufiles `folder`
     (wrapping `OPEN_PLACE`), euview `file`, eulock `entry`, eusync
     `room`, eumeter `metric` / `note` / `room` / `cabinet`.
2. **In notes: already works.** The note editor opens a link of any
   scheme (`NoteEditorScreen.kt:945`, desktop `openNoteLink`). Only the
   ghosted look for an absent app is new.
3. **On the grid.** A new `WidgetKind.LINK` (`url` = the link, name = its
   label). Sites to touch are listed in the survey: the enum and
   `PanelIcon.kt:221`; phone `AndroidWidgets.kt` (`native` :464, `run`
   :762, settings sheet :990, chooser :1500); desktop `DesktopWidgets.kt`
   (run :170, link section :442, chooser :777) and
   `DesktopCounterparts.find` :91.
4. **Putting it there from another app.**
   - Phone: Android's own "pin a shortcut" request, which goes to the home
     app. eumeter answers it next to `PinWidgetActivity`: ask once, then
     `PinInbox`. This works for any app on the phone, not only the family,
     and family apps need nothing eumeter-specific. A family shortcut
     carries its `eu://` link, which is what the tile keeps so it also
     works on the desktop.
   - Desktop: the `pin {link, label}` op on eumeter's socket; eumeter asks
     the same way.
5. **On reminders.** `ReminderItem` has no link field; add one in its
   `extra`, and make the reminder notification's tap open it
   (`TimeSignals.kt:430`).

Done when: a person, a place and a folder can each be put on the home from
their own app on both devices, open the right thing, and show ghosted on a
device without that app.

### Stage 5 — use streams

1. In `eu-common`: `UseStream(dir, configKey, header, parse, line, keyOf,
   valueOf, dayOver)` and `UseDay` (one sealed-day writer over an abstract
   folder, so SAF and plain files share it; one cached reader).
2. Re-seat phone-use and browser-use on it **without changing a byte of
   their files**. Each keeps its header and its own day-over rule. The
   duplicated halves of `PhoneUseFiles` / `BrowserUseFiles` and the chained
   lookups in `HomeAdapter`, `MetricDataScreen` and the phone repository
   become one loop over a registry.
3. New streams use one common header,
   `kind,subject,start,end,tzOffsetMin,tzId,value`, and phone-use's
   day-over rule (it is safe across time zones).
4. First new streams:
   - **messages-use**: eumessages offers `use(from, to)` on its provider
     (rows from the arrivals Mirror already reads; never content);
     eumeter imports as it does from euhome's `UsageProvider`. Desktop:
     the `use` op.
   - **weather-use**: euweather offers observed hours for the place marked
     "here".
5. In `eu-look`: `UseViews` (weekday × hour heatmap, per-subject bars,
   daily totals) taking plain timed rows. Mirror is redrawn with it, and
   eumeter's data screen gains the same views for use metrics, so the two
   agree.
6. Later, same pattern: a data page inside euhome and eubrowser; maps-use,
   files-use, sync-use, keys-use (INTEGRATION §10.6).

Done when: existing phone-use and browser-use metrics show exactly what
they showed; one week of messages-use reads the same in Mirror and in
eumeter.

### Stage 6 — context out

1. eumeter announces room enter / leave and session start / pause / end
   from the existing choke points (phone `HomeViewModel.enterRoomView`
   :380, `exitRoomView` :1508, `startSession` :1462, `pauseSession`,
   `endSession`; desktop `App.kt` `openRoom` and `Ops.startSession…`),
   and alarm ringing / answered. Desktop: `$XDG_RUNTIME_DIR/eu/context.json`.
2. House rules are one new key in `RoomEntity.config`, which already
   syncs as part of the room's row: `{holdMessages, quiet, sessionStreams:[…]}`.
3. Followers, each behind its own "Follow eumeter rooms" switch:
   eumessages holds into a round and releases on leaving; euhome flips
   do-not-disturb.
4. The session view gains its window onto the chosen use streams for the
   session's span. Read at display time; nothing written to the room.

Care: only the room's uid and name leave eumeter, never room content.
For a shared room, the rules sync with the room but each participant's
own apps follow them on their own device.

Done when: entering a room with "hold messages" holds them and leaving
releases them; a past session shows phone use for its span; a shared
room's folder is byte-identical before and after viewing that.

### Stage 7 — capture in

1. eumeter's provider answers `capture` with kinds `note`, `reminder`,
   `todo`, `entry`, fronting `NewLooseNoteUseCase`, `ReminderEngine
   .replaceItems`, `TodoDoc.addTask` and `LogMetricEntryUseCase` (desktop:
   `CabinetOps.createLooseNote`, `Ops.logEntry`, the `capture` op).
2. A share target on the phone (`ACTION_SEND` text and files): quick note,
   reminder, or file into a cabinet through the existing File-in chooser.
3. First callers: eumessages answer-later (eumeter's reminder when
   present, its own otherwise); a euweather condition window opening;
   "note this" in eubrowser, eumaps, euview.

Care: `reminder` and `entry` change the record, so each calling app is
allowed once by the person in eumeter (the pairing idea, on the phone
too). A capture made while in a room goes where the person says, by the
room capture scope that already exists.

### Stage 8 — the carrier

1. **A suite folder beside the record**, with one subfolder per app:
   `eusuite/<app>/…`. Not inside the record, so an app with internet never
   holds access to the record's folder.
2. Each app keeps a private `carry/` folder of per-device append-only
   files. On the phone eusync reaches it through the app's provider
   (`carry.list / read / write`), wrapped as a `LocalTree`, the interface
   `MirrorSync` already takes. Nothing sits in shared storage. On the
   desktop it is a plain folder.
3. eusync gains a room kind `suite` beside `room` and `main`. The
   quick-skip probe and `pullRecentChanges` assume the record's layout
   (`journal/`, `rooms/`) and need a plain path for this kind.
4. Order of adoption:
   - `eusuite/family/`: device identity (one name per device, shown by
     every app; eumeter's `writerId` is recorded beside it and never
     changed), appearance, places.
   - euweather: places, conditions, units.
   - eulock: the vault, offered as "let eusync carry it" beside today's
     pick-a-folder.
   - eumessages: after its shared core exists and eulock can seal it.
5. eusync's history names what moved per app.

Done when: a second device given the folder shows euweather's places and
the first device's name everywhere, with no step taken in those apps.

### Stage 9 — the shared grid, and faces on the desktop

- **Grid.** ui-core today shares the layout and the arithmetic
  (`PanelGridLayout`, `GridEdit`) but not the drag: that lives in eumeter's
  `HomeScreen` and `EditGridPane`. The column count is a constant 8.
  1. Make columns a parameter; lift a small general drag host into
     `eu-look` beside the arithmetic.
  2. eumessages adopts it (4 columns, its three tile sizes).
  3. eumeter's home keeps its own host until that is proven; it is large
     and has years of tuning.
  - eumessages' grid today flows tiles in order; the shared one places
    them at coordinates. That is a visible change **(sign-off, §7)**.
- **Faces on the desktop**: the `face {key}` op; a LINK tile shows the
  line it returns. On the phone nothing is needed (§2).

### Later, each with its own short plan

The morning; verification codes; family search (the hook exists:
`CabinetSearchResults` already merges eufiles' hits); weather that acts;
euhealth (a reader offering `health-use`, nothing more); a calendar;
eumessages' shared core; the device link.

## 6. How each stage is checked

- The suites named in stage 1 stay green after every change.
- Each seam has a test for the three absences: app missing, app old
  (unknown method), app slow. All three must read as "absent" and never
  block a screen.
- Each stage that touches rooms has a test that a shared room's folder is
  unchanged by it.
- Each stage ends with a run on the emulator and on the desktop; anything
  not run on a real phone is said so, not assumed.
- Builds run one at a time (the machine ran out of memory otherwise).

## 7. Sign-offs wanted before starting

1. **The four parts and their names** (`eu-common`, `eu-look`, `eu-seam`,
   `eu-desk`).
2. **One `FAMILY_SEAM` permission** for the new everyday seams.
3. **One signing key per build kind** for every phone app, eubrowser and
   eumaps included.
4. **The suite folder beside the record** (`eusuite/`), not inside it.
5. **eumessages' grid moving from flowing order to placed tiles** when it
   takes the shared grid; or keep flow as an option of the shared grid.
6. **Stage 0 now?** The EUSYNC guard is a security fix and touches two
   files; it could go ahead of everything, when the other session allows.

Still open from INTEGRATION.md §11 and not blocking: whether eumeter knows
people; one notification listener or two; the device link; a calendar.

## 8. Re-check at the start

These were read from a moving tree:

- the file and line numbers above;
- whether `EuFamilyParts.kt`, `eu-widget-kit` and `PinInbox` landed as
  described, and which apps now use the family look;
- whether the family accent was settled (FAMILY_UI.md says amber; the
  first-run notes list it as Jim's call);
- whether install scripts and signing changed;
- the survey could not confirm whether eumeter's own desktop notifications
  land in eumessages-desktop's inbox.
