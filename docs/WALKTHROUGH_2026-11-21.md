# Everyday use, walked through (2026-11-21)

Jim: "walk through everyday use thoroughly, with all the apps." Each
section is one walk-through; sections are added as they are done.

## euclock, euweather, eulock, eufiles — everyday use (2026-11-21)

Walked through the code and tests as someone using each app every day,
phone first, then the desktop twin. Nothing here was run on a device; the
touched modules' tests pass. Verdicts: **works** (the flow is there and
findable), **fixed** (broken or confusing, changed today), **proposal**
(a taste question or a bigger change, for Jim). Commits: euclock 3b332f6,
euweather 42c7632, eulock 0196937, eufiles 2c4c72b.

### euclock (`euclock/`, `euclock-desktop/`)

| Flow | Verdict |
|---|---|
| Wake-up alarm on weekdays, custom sound or Random | **works.** Alarms › + (with eumeter: Alarm / Reminder) opens eumeter's own fields (`AlarmFormFields`): Weekly with Mo–Fr, Ring sound with Random first, a file copied into the app that rings it (§6.2). The list says it in eumeter's words ("Weekly Mo, Tu, We, Th, Fr at 07:00") and "in 9 h 12 min". |
| Kitchen timer, several at once | **works.** Timers: one tap on a preset starts it; tap again for another; each running one is a card with Pause / +1 min / Stop, a finished one turns red with Off. **Fixed:** standalone (no eumeter), the first countdown never asked for notifications (only opening the editor did), so on Android 13+ a ring could not show over the lock screen; a start now asks once, as the alarm editor does. |
| Stopwatch laps | **works.** Lap / Pause / Resume / Stop, last three laps on the card, "All n laps", the run page with Lap · Split · Total and "To stop". **Fixed (findability):** after Stop the run vanished from the tab with nothing saying where; the empty tab now says stopped ones are kept in History (the list icon at the top). Phone and desktop. |
| World clocks | **works.** Clock tab › Other time zones › + : search by city or zone, offset shown; each row says how far ahead/behind; the bin removes it. |
| With eumeter vs alone (same alarms, no duplicates, hand-over) | **works, one hole fixed.** With eumeter, the lists are eumeter's items and own alarms are handed over (taken ones dropped here, so nothing rings twice). **Fixed:** an own alarm eumeter did NOT take (a refused edit, a custom sound it couldn't carry) stays armed and rings from euclock, and a PAUSED own countdown is never handed over — but the lists then showed eumeter's items only, so that alarm rang from nowhere and could be neither seen nor switched off in euclock. They are now listed beside eumeter's ("Still euclock's own: eumeter didn't take it"), and their switch, edits, delete and timer buttons act on euclock's own book; the editor says it is euclock's own. Phone and desktop (`withOwnLeftovers`, `Clocks.isOwn`; `LeftoverTest`). No ring path changed. |
| Snooze / dismiss from the lock screen | **works (by reading).** Alone: the ring screen shows over the lock (showWhenLocked + turnScreenOn + full-screen notification) with a big Off, up to three Snooze buttons and "Log as no response"; the notification has Off and the first snooze. With eumeter, eumeter's own ring screen does this (not euclock code). |
| The data page | **works.** The chart icon on every tab: runs, time on the watch, laps, time per tag, given to eumeter's metrics, the week of starts, laps per run, alarm answers (eumeter's with eumeter, the own engine's alone), CSV export, "Let eumeter record these" (off by default). |

Proposals (euclock):
- A kept preset can't be removed: "Keep it as a preset" adds one for good. A hold on a preset chip → "Remove" (needs a family chip with a hold, none exists in eu-look yet).
- Quick timers have no name ("Pasta"): the Other… dialog could take one (the seam already carries `name`).
- Time zones can't be reordered (they keep the order added); `EuDragColumn` would do it.
- Two ring screens: euclock alone rings with buttons (Off, Snooze n min); eumeter's ring screen is "drag the bell onto Off or Snooze". Someone who installs eumeter later meets a different ring. One shared ring face (ui-core) would match "one alarm, one editor".
- Own alarm answers (from before eumeter arrived) stop showing on the data page once eumeter answers; they could be added to eumeter's figures.

Proposals built (euclock, 2026-11-21, later the same day; phone and desktop — `shared/` is compiled by both):
- **Kept presets can be removed.** "Other…" lists the kept presets, each with the bin (where they are kept is where they go; no new hold-chip was needed).
- **Quick timers can be named.** "Other…" takes an optional name ("Pasta"); the card, the ring and, with eumeter, the quick timer through the seam carry it.
- **Time zones reorder** by the grip, with eu-look's `EuDragColumn` (the family's one reorder, as euweather's places and eumeter's reminders).
- **Own alarm answers stay on the data page** once eumeter answers: under eumeter's figures, "Alarm answers (euclock's own, where it rang alone)", shown when there are any. Different rings, so nothing counts twice.
- **One ring screen.** eumeter's ring face moved to ui-core as `RingScreen` (ui-core/src/phone, with `RingChoiceField`; the pure geometry `RingChoice` in ui-core/time; the orb into eu-look `EuOrb`, which ui-core's `drawNotificationOrb` now calls). eumeter's `AlarmRingActivity` and euclock's `RingActivity` both draw it. ONLY THE FACE MOVED: every engine call, the service start/stop, the silent-ring guard (`ringIfSilent` / `OwnEngine.guard`), the finish rules stayed where they were, untouched; euclock's choices still stop the sound at once (`RingService.stop`) then call `off`/`snooze` as before. euclock's ring screen now also takes Back and the volume keys while sounding (they only bring the hint) and keeps the screen on, as eumeter's does — and it **no longer offers "Log as no response" while the alarm sounds** (the stray-tap trap eumeter removed on 2026-11-17). The desktop has no ring screen (it notifies), so nothing to change there. `RingChoiceTest` moved with the geometry and passes in ui-core.

#### euclock redesigned (2026-11-21, evening): things you keep, not runs you file

Jim used it on his phone: names were kept from eumeter, "assign to eumeter"
showed nothing until the run ended and then it couldn't be resumed, Stop threw
the stopwatch away, the clock looked low-res, "Next:" named a reminder
manager, and the timers page was a strip of presets over "eumeter's timers".
Redesigned, not trimmed: docs/EUCLOCK.md §8. **Nothing here ran on a phone or
a desktop**; the touched modules compile and their tests pass.

| Point | Now |
|---|---|
| Names travel with the data | Every clock-use row has a `label` (the stopwatch's, timer's or alarm's name; eu-common `UseRows`, written only where a row has one); eumeter shows it as the entry's note, phone and desktop. A tied run's entry carries the name, the span, laps and tags in its note. The "never names" words are gone from the switch, ClockUse and the trigger. |
| Stopwatches you keep | A grid of named stopwatches plus the general one. Start · Pause · Resume · Lap; **Reset** (the old Stop) ends the run and reads 0 — the stopwatch stays, the run is its last run. No history of every run unless Settings › Keep every run here; earlier runs stay under the list icon. |
| Tie to a metric, any time | On a stopwatch's page: **Record into eumeter…** opens eumeter's duration metrics right then (FoldedGroups by where they live, search, a new one on top). The tie stays; the button then says **Record**, and each run goes in at once (`clock-entry`), from the screen or the notification. A run eumeter couldn't take waits ("waiting for eumeter") and goes the next time. The general stopwatch records one run at a time, also after the fact ("Record this run into…"). |
| Timers | euclock's own grid of timers, one design with the stopwatches. **+ New timer** has the presets inside (Add keeps it; Start once runs a one-off). Presets stand on the page only while there are no timers. With eumeter each is an eumeter TIMER metric; **Put on eumeter's home** gives it a tile there — the same timer. |
| Next | "Next: Take pills · 18:00": a reminder set is a group; its lines are what happens. The Alarms list draws a set as a header over its lines (each with its time and switch); the day strip names lines. |
| The clock | Drawn at its real size every frame: sixty minute ticks, hands from the millisecond, a sweeping seconds hand. |
| Migration | First start: live stopwatches keep their runs (first unnamed → the general one); each name in the history becomes a stopwatch with its last run and the metric it was last given to; a run "waiting" for its metric is sent. Old files untouched (`WatchMigrationTest`). |

Phone checks (Jim):
1. Update euclock, open the Stopwatch tab: your stopwatches are tiles (one per name you used, the general "Stopwatch" first); one that was running still runs, at the right time.
2. Tap the general Stopwatch's ▶ on its tile, then open it: Pause, Resume, Lap work; **Reset** brings it to 0 and the run shows as "Last run" with its laps.
3. **+ New stopwatch** "Reading", start it, then (while it runs) **Record into eumeter…**: the picker lists eumeter's duration metrics grouped Home · page 1 / cabinets / No tile, with search; pick one (or the new "Reading" on top). The page says "Into Reading"; the button says **Record**.
4. Press **Record**: it reads 0 and "Recorded into Reading in eumeter" shows under Last run; in eumeter, Reading has the entry, its note "Reading · 18:02–18:14 · …".
5. Start Reading again and press **Record** from the notification instead: the entry arrives just the same.
6. On a phone without eumeter: no "Record into eumeter", no picker, Reset says Reset; euclock is a whole stopwatch app on its own.
7. Hold empty space on the grid: eumeter's edit mode (drag, resize, Done in the bar).
8. Timers tab with no timers: the presets row starts a one-off; **+ New timer** (bar) → pick 10 min, name "Tea", **Add**: a Tea tile; ▶ on the tile starts it; tap it: +1 min, Stop; **Put on eumeter's home** → eumeter's home has a Tea tile; starting it there shows here.
9. Clock tab: the seconds hand sweeps; "Next:" names the reminder or alarm itself, never "Appointments".
10. Alarms tab: a reminder set shows as a header with "n reminders", each line with its own time and bell.

Desktop checks (Jim):
1. Stopwatch tab: the same tiles as described above (the desktop's own book, migrated the same way); a right-click on empty space arranges.
2. With eumeter desktop running: Record into eumeter… lists its metrics; **Record** puts an entry in (eumeter's window shows it); with eumeter closed, the run waits and goes when it starts again.
3. Timers: **+ New timer** → Add; the tile starts and pauses; Escape leaves a timer's page.
4. Clock tab: the face sweeps smoothly at any window size.

### euweather (`euweather/`, `euweather-desktop/`)

| Flow | Verdict |
|---|---|
| "Do I need an umbrella today?" | **works.** The one sentence under the temperature says it: "Light rain until 16:00", "Overcast, rain from 21:00"; the rain bars on the graph, the blue mm on Today's row. |
| "…a jacket?" | **works.** "Feels 4° · wind 25 km/h NW" under the temperature; Today's low–high bar; touch the graph for any hour. |
| "This weekend" | **works.** The day rows name Sat / Sun with their sky, rain in mm, low and high on one scale; a tap opens the day's hours, rain, wind, sun and each model. |
| Adding a place | **works.** Swipe to the last page, "Add a place" (also Places › +): search by name (sent only on Search, never per keystroke), or "Use my location" on the phone; the desktop by name or a spot held on the map. Places reorders by the grip. |
| No network | **works, said better.** The kept forecast stays, the bar said only "Couldn't update · from Wed 14:00" — the same as a refusing service. **Fixed:** it now says why — "Couldn't update: no connection", "…: no answer in time", or the service's own reason ("…: the weather service answered 503"); the empty page and the place search say it too (`OpenMeteo.whyFailed`, `WhyFailedTest`). Phone and desktop (shared code). |
| The sources shown | **works.** Source fold: model, grid point and height, when fetched, the request; "every hour as numbers ›"; each model chip; Climate and "Which model does best here" end in their sources. |

Proposals (euweather):
- The day rows give rain in mm only; the chance of rain (the ensemble's "rain in n of 51") is shown only for the hour looked at. A day's chance beside its mm would answer "will it rain Saturday" more directly.

Built (2026-11-21, 77c3959): each day row shows the day's chance before its mm ("60% 2.4"), from Open-Meteo's `precipitation_probability_max` (already fetched, now shown), only from 10% and never as "0%" when unknown; the header now says "rain %, mm", and its explanation names both figures and their source. Phone and desktop (shared). Two taste choices for Jim: the 10% cut-off, and the source in the header's explanation rather than on each row.

**Built (2026-11-21, later): the cut-off is a setting.** Settings › **Chance of rain** (a closed fold after Units; its line says "Shown from 10%" / "Always shown"): "Show chance of rain from" Always / 10% / 20% / 30% / 50%, default 10%. It lives in the shared store (`Store.dayChanceFrom`, key `day_chance_from`), so phone and desktop read it the same way. The fold's note says which figure it is and where it comes from (Open-Meteo's `precipitation_probability_max`, from ensemble models), and that a day without one shows none; the day rows' own explanation now gives the chosen figure and where to change it. "Always" shows every chance the service gave, "0%" included, but never one it didn't give. Tests: `ForecastTest.dayRowChanceFollowsTheSetting`, `DeskStoreTest.chanceOfRainSettingIsKept`.

#### euweather redesigned (2026-11-21, night): the Map apart, Explore asked any way

Jim: the map and around here are not Explore; radar wanted for every place, not only local; graphs janky with text overflowing; Explore assumed months on x. Commits 1192061 (plan in README), cc81904 (engine, plot), d347cee (screens). Checked by reading the code, the unit tests and renders at 360 dp / font 1.3 — **not run on a phone or on the desktop**.

| Walk (phone · desktop) | Verdict |
|---|---|
| Today | **works, unchanged.** Temperature, the sentence, the 48-hour graph, the days. The bar's icons are now update · Explore (chart) · gear; the status line drops under the page marks when the bar is narrow (it was cut to "Updated …" at 360 dp / 1.3). A long place name in the bar is still cut with an ellipsis (family rule); Places shows it whole. |
| The next days | **works, unchanged.** Day rows open into their hours. |
| Radar for another city | **fixed.** Phone: swipe to the Map page — every saved place is a chip, "Find a town" searches any name and holds it (its weather, Save, Climate); the next hour is worked out again wherever the map settles. Desktop (had no radar at all): the Map page is the radar round any saved place or any town found by name. Both: each place's page has a **Radar** fold (150 km round the place, rings, the other places, what the pixels say, the motion of the last half hour). |
| Explore "is it getting warmer" | **fixed.** Chart icon › Explore › "Getting warmer?": each year's mean temperature 1940–last year as points with the fitted line, "+x °C a decade (1940–2025, 86 points, r = …)" under it. Before, years could not be put on x in any useful way. |
| Compare two places | **works, clearer.** "+ Compare a place" (saved, any town, or a spot held on the map › "Explore its past beside your places"): each place its own colour on the same scale; a long name in its chip gives way with an ellipsis and its close mark always shows (it was cut off). |
| Explore's other questions | **built.** Starting questions: every summer since 1940 (boxes), days over 30°, first frost, last frost, hot days then and now (histogram, 1951–1980 beside the last thirty years), rain against warmth, this year against the usual, wet months, a day's hours, chance of frost by date; then "Ask it differently" for any quantity, figure, axis, step and form. |
| Scrubbing a plot | **fixed.** Was a full redraw per finger move; now the plot is a layer and only the cursor moves (73–75 → 27 ms a frame on the desktop's software renderer, two lines of 31,412 days). |

Phone checks needed (Jim), euweather:
1. Map page: tap each place chip — the map goes there; Find a town › "Lyon" › Go › the chip — the map goes there and the card below shows Lyon's weather; pan far away, wait two seconds with Next hour on — the predicted hour is worked out there.
2. A place page › Radar fold: the picture appears within seconds, rings and the other places are where they should be, the sentence under it matches what is seen; Play steps through two hours.
3. Desktop: the Map page (left of Here) › a place chip, then a town by name — the radar appears; "Save … as a place" adds it.
4. Explore › each starting question with real data: nothing overflows, the first-frost dates look right for Berlin (October–November), "A day's hours" fetches the hours once (one larger request) and then draws.
5. Drag a finger along a 30-year daily line: the cursor follows without lag.

### eulock (`eulock/`, `eulock-desktop/`, `eulock-ui/`)

| Flow | Verdict |
|---|---|
| First set-up and the 24 words | **works, one trap fixed.** Two doors, "Your key is 24 words", Write them down, Check four, where the vault is kept, fingerprint. **Fixed:** Back on "Check your paper" went all the way to the welcome and threw the words away; starting again showed NEW words, so the paper already written no longer matched, with nothing to say so. Back now returns to the same words (one Back = one step). |
| Adding a login, copying the password (clipboard cleared?) | **fixed.** Copying from a saved entry asks for the fingerprint (or 30 s grace), flags the clip sensitive and clears it after 20 s / 45 s / 2 min — cleared on the phone and the desktop. **But** the editor had no copy: someone who generated a password and wanted it for the site's sign-up form had to select and copy it by hand, which left it on the clipboard for good (not sensitive, never cleared). The password field now has a Copy icon that copies it as a secret, cleared like any other. **And** Back in the editor dropped what was typed at once (a generated password already given to a site lost with one stray Back); leaving with changes now asks "Leave without saving?" (Keep editing / Leave). Nothing of the security model changed: the draft is still memory only. |
| A one-time code | **works.** In the editor: "One-time code key", paste or scan (phone: camera app / picture / scanner, no camera permission), "Recognised."; on the entry: the code in threes, seconds left, copy (cleared). A scan outside an editor asks which login it goes to. |
| Locking and unlocking | **works.** The gear: Lock now, Lock after, Clear copies after; locks after idle and 30 s away; fingerprint on the phone, a passphrase on the desktop, the words always. |
| Recovering on a new device | **works.** "I have a recovery phrase": choose the folder (it says whether a vault is there), type the words (four letters each is enough, "?" for one unreadable word); one slip is found and named. |

Proposals (eulock):
- An unsaved editor is still lost when eulock locks itself (30 s away), e.g. while away pasting the new password into a site. Keeping the draft past a lock would hold a secret in memory while locked (a security-model question); saving the draft as a version when the lock comes, or a "Save first" nudge on Copy in a new login, are options for Jim.
- A hidden extra field can't be shown while editing (no eye on it).
  **Built (2026-11-21, d7c3795):** a field marked Hidden has the same eye as the password (one `RevealToggle` for both, eulock-ui, so phone and desktop); it starts hidden, shown state is memory only. Auto-lock untouched.
- Desktop clears every copy after the time, plain ones too (a username); harmless, but differs from the phone.

**Built (2026-11-21, later): an unsaved editor survives the lock** (Jim: "never have something lost after 30s idle"). Phone and desktop (the model and screens are shared, `eulock-ui`).
- When the vault locks with an editor holding changes (30 s away, idle, Lock now, the desktop window closing while eubrowser filling is on), the model seals what is typed **with the vault's own key, exactly as an entry is** (AES-256-GCM, a fresh nonce), but under its own tag `ELD1` in the associated data, so a draft can never be read as a vault entry nor an entry as a draft (`Seal.sealAs/openAs`, `ParkedEditor`, `VaultSession.sealDraft/openDraft`). The sealed line is kept in memory and in the device's **private** copy (`vault-local/unsaved-editor` on the phone, `~/.local/share/eulock/local/unsaved-editor`, 0700, on the desktop) — never in the synced folder, never in plain text.
- After the unlock the editor reopens with the text as typed (password hidden again) and says "What you hadn't saved is back. Save to keep it." Back still asks "Leave without saving?"; Save or Leave drops the sealed copy. An editor with nothing changed keeps nothing.
- Other losses closed: Android ending eulock while it is away (the draft is sealed to disk the moment eulock goes out of sight, and dropped again on return to the live editor), the screen being re-created (the editor seals itself when its screen goes, and the new screen takes it back), the process ending while locked (read from disk after the unlock), and the desktop's Quit / window close (sealed before the keys are wiped).
- Hardening found on the way: a wiped vault key now refuses to be used (before, a save racing the desktop's Quit could have sealed under the zeroed key).
- What it does not change: the keys are still wiped at the lock; nothing is sealed after that (a draft can only be made while the vault is open, so a locked eulock never decrypts anything). The plaintext the editor held is dropped with its screen, as before; the JVM may keep old string copies until garbage collection, as it always could for anything shown. No saved-state Bundle holds anything: eulock uses no `rememberSaveable` / `onSaveInstanceState` (a test checks the sources and Compose's saved state through the real screens). Autofill's sheet never shows the editor and never takes a draft.
- Tests: `ParkedEditorTest` (core: round trip as typed, no plaintext in the line, other key → nothing, never a vault line, nothing sealed after wipe); `EditorKeptTest` (desktop: survives the lock, sealed at rest with no plaintext in any file, never in the synced folder, back after the unlock, after the process ended while locked, after Quit while open; back to a live editor drops the copy; another vault's draft is dropped unopened; through the real screens the editor reopens with the text and Compose's saved state holds none of it).

### eufiles (`eufiles/`, `eufiles-desktop/`)

| Flow | Verdict |
|---|---|
| Browse | **was broken, rebuilt (evening, below).** Jim on the phone: Back closed the app instead of going up; the arrow climbed folders never visited. |
| Open / Open with (system chooser, never forced) | **fixed.** The phone opened every file in euview whenever euview was installed, ahead of the person's default app — against "never force family apps". Open now goes to the person's default (or Android's chooser where none is set), euview being one of the offers; also for a file inside an archive and a note's readable copy. "Open with…" is Android's chooser. On the desktop "Open with…" only ran xdg-open, the same as Open: it is no longer offered there (the folders-manager sheet says "Open") — `FilesHost.canOpenWith`. |
| Share | **works.** ⋮ › Share (one or several, Android's share sheet); not on the desktop (nothing to share to). |
| Rename, move | **works.** ⋮ › Rename; Cut/Copy + Paste, or the manager's "Move to…"; a move or copy has Undo. |
| Delete with undo or confirm | **works.** Always asked first, saying where it goes ("eufiles' trash — 30 days" or "for good" for a picker folder); then an Undo bar where a trash holds it; eumeter's things are never deleted as files (eumeter is asked). |
| Search | **works.** The magnifier on any folder: this folder, or "Subfolders"; on home "Find a file" across every known folder and device. |
| Grid / list | **works.** The icon at the end of the sort strip, per folder; the gear on home sets the default. |
| eumeter's record view | **was bad, rebuilt (evening, below).** Jim: led by tiny Bluetooth-style tiles; the grid the same list wrapped; a note "opened a new version"; Back from it dropped him on eumeter's home. |

Proposals (eufiles):
- A real "Open with…" on the desktop (the apps `gio mime` lists for the type, in a picker).
  **Built (2026-11-21, 16c1616):** eu-desk `DesktopApps` reads the apps for the type from the desktop files (`$XDG_DATA_HOME`, `$XDG_DATA_DIRS`, snap/flatpak exports) and mimeapps.list in the spec's order (defaults, added, removed; `Hidden`, `OnlyShowIn`/`NotShowIn`, `TryExec`, localised names); the dialog (ui-core's `FoldedGroups`) shows the person's default first, marked, every other app behind one "Other apps" fold, with search past 8. It opens through the app's own Exec line without a shell (terminal apps via `gio launch`), remembers and changes nothing. Family apps are only listed where the system lists them. Back on the ⋮ menu and the folders manager's sheet.

#### eufiles rebuilt: navigation, the record, notes (2026-11-21, evening)

Design and causes: docs/EUFILES_RECORD_OPS.md §7. Built from code reading and
unit tests; **nothing here ran on a phone or a desktop** (no install, no launch).

| What Jim hit | Cause | Now |
|---|---|---|
| Back closed the app | A place opened from a tile, the widget or another app was the only screen in the history; a second open stacked a second eufiles; Back was six handlers ordered by composition | The history starts at eufiles' top with the place on it; eufiles is singleTop and a second open is a step in the open window; ONE back handler runs the chain (drawer → what the screen holds → history → extra tab → leave) |
| Up climbed storage › 0 › … | The bar's arrow was Up, not Back; crumbs always began at the root | The arrow is Back everywhere; the crumbs go up: ⌂ (the top) › … › Pictures › 2024 — a jump's crumbs start where it landed, "…" unfolds the rest; a crumb you came down from is a return, not a new step |
| Bluetooth tiles first | The record listed home's tile order, which starts with controls | Grouped by kind: Cabinets, Rooms, Notes & to-dos, Tracking, Alarms timers & reminders, then "On home only" (apps, quick settings, spacers) folded closed; home's order inside each |
| Grid = the list wrapped | Same rows, small tiles | Large tiles two to a row, each kind under its header; a cabinet's or room's tile lists the first things inside |
| A note "opened a new version" | The editor's dirty check compared raw stored text with its rebuilt pages; a paged note stored with blank lines after headings was "dirty" untouched, and leaving saved a version (with the room's session) | Dirty only when the note reads differently through the editor's pages (`sameDoc`); opening never writes |
| Back from the note → eumeter's home | The link opened in eumeter's main activity: the launcher's task | eumeter's new link window (`FamilyLinkActivity`) opens inside eufiles' task; Back returns to eufiles. Row menu › **Versions** opens eumeter's log narrowed to the note |

Phone checks (Jim):
- Open eufiles from the launcher. Drawer › Pictures, open a sub-folder: crumbs read ⌂ › … › Pictures › 2024. Back (gesture and button) → Pictures → eufiles' top → leaves. The top-left arrow does the same.
- Tap "…" in the crumbs: the whole path shows; tap "0": it opens; Back returns to 2024.
- A bookmark from the eufiles widget, or a folder tile on eumeter's home: the folder opens; Back → eufiles' top, not out of the app. Tap the widget again while eufiles is open: the folder opens in the same window, Back returns to where you were.
- Phone storage › DCIM › Camera, tap crumb "Internal storage" (or the root's name): you're there; Back → eufiles' top (not back down into Camera).
- Long-press a file (select), search, open the drawer: each Back puts away one of them first.
- Open a PDF: it opens in your default app; Back returns to the same folder at the same scroll.
- eumeter › Your record: Cabinets, Rooms, Notes & to-dos, Tracking … each under a header; "On home only" is closed at the bottom and opens in place. Rows read "12 versions · edited 2 h ago", "Number · 340 entries · last 3 days ago".
- Switch to grid: two large tiles to a row; a cabinet's tile lists a few things inside.
- In a room with sessions (none running), tap a note: eumeter's editor shows it; Back → eufiles' record, same place and scroll. eumeter's own log shows no new version from that visit.
- A note's ⋮ › Versions: eumeter's log of that note; tap a version's Edit, then Back twice → eufiles.
- eumeter as the home app: press Home after all this — eumeter's home as usual, no note window left over it.

Desktop checks (Jim):
- A folder: the arrow, Alt+Left and the mouse's back button go back through the history; Alt+Up / Backspace and the crumbs go up; ⌂ goes to the top.
- Record › a note's ⋮ › Versions: eumeter (running) shows the note's history.

### Phone checks needed (Jim) — these four apps

1. euclock alone: start a 1-minute preset timer on a fresh install — the notification ask comes; lock the phone; the ring shows over the lock screen with Off.
2. euclock with eumeter: the Alarms list shows nothing marked "Still euclock's own" in normal use; if one shows, its switch turns it off.
3. euclock: Stopwatch tab empty text reads well on a small screen.
4. euweather: airplane mode, pull down — the bar says "Couldn't update: no connection · from …".
5. eulock: new login › Generate › Use › the copy icon in the field — the notice says it will be cleared, and it is; Back with typed text asks first; on "Check your paper", Back shows the same 24 words.
6. eufiles: with euview installed, tap a PDF — Android's default (or its chooser) opens it, not euview by force; ⋮ › Open with… shows the chooser.
7. euclock alone: set an alarm a minute ahead, lock the phone — the ring is eumeter's screen (drag the orb onto Off or a snooze), it SOUNDS throughout, Off by dragging stops it; a snooze comes back; Back and the volume keys only bring the hint; no "Log as no response" while it sounds. A timer ring shows only Off.
8. eumeter: an alarm rings exactly as before (same screen, same drag, snoozed notification → Off / Log as no response).
9. euclock: Timers › Other… — name "Pasta", 1 min, Start: the card and the ring say Pasta (alone and with eumeter); a kept preset's bin removes its chip.
10. euclock: Clock tab, two zones — drag the grip to swap; the order stays after reopening (phone and desktop).
11. euclock with eumeter, on a phone where euclock rang alone before: Data page shows eumeter's answers and, below, euclock's own.
12. euweather: on a rainy week each day row shows "n% mm" and still fits on a small screen; tap the header for the explanation.
13. eulock: Edit a login › More fields › a field marked Hidden shows dots with the eye; the eye shows and hides it; untick Hidden and the eye goes.
14. eufiles desktop: ⋮ › Open with… on a PDF and a .txt — the default first and marked, matching the system's own list; Other apps unfolds; a snap/flatpak editor opens the file; Escape closes.
15. eulock: New login, type a name and a password, press Home and wait over 30 s (or lock the phone), come back and unlock — the editor is back with the text, the password hidden, the note says so; Back asks "Leave without saving?".
16. eulock: the same, but swipe eulock away in Recents while it is out of sight (the process ends) — after the unlock the editor is back.
17. eulock: type in an editor, Save — lock and unlock — home opens, no old editor comes back.
18. euweather: Settings › Chance of rain › 30% — day rows under 30% show the mm only; Always shows e.g. "0%" on dry days; the choice stays after reopening (phone and desktop).

## euview, eubrowser, eumail — everyday use (2026-11-21)

Walked through the code as someone using each app every day, phone first.
Nothing was run on a device. euview: `:euview` compiles and its tests pass.
eubrowser and eumail: only our layer was read and changed; neither engine
was built. Verdicts as above: **works**, **fixed**, **proposal**.
Commits: euview 2bc187a, eubrowser 0796b07, eumail 9e82155.

### euview (`euview/`, shared viewers in `ui-core/…/files`)

Two passes were already done (07874d8..502502b: open, read, zoom, find,
reopen, office edits, Zotero, print, share). This pass went where they
didn't.

**Start screen, empty and full**
- Empty: "Open a file", Recent ("Files you open appear here."), Places
  with "Add a folder", Zotero with one sentence and "Add Zotero". **Works**:
  nothing bare, nothing in the way.
- Full: Recent as tiles (the default) or rows, sorted Opened / Name / Kind.
  **Fixed**: how far a PDF or book was read ("p. 42 of 310", "37%") showed
  only in the row view, so with the default tiles nobody saw it. A tile now
  has that one quiet line under its name.

**Removing a recent, removing a place**
- **Fixed**: removing was a long press only, with nothing on screen to say
  so. List rows now have their ⋮ (FAMILY_UI §11: rows keep their ⋮; tiles
  don't): "Remove from recents", "Remove from places", "Remove Zotero".
  Tiles keep the long press. TalkBack offers the same as actions on every
  row and tile, and a hold is announced as "Options".
- **Fixed**: a recent that no longer opens said "the app it came from lent
  it for one look" whatever had happened. Now it is a dialog that says why:
  - lent for one look only;
  - moved, renamed or deleted;
  - the folder's (or Zotero's) permission is gone.
  On a recent it offers **Remove from recents** right there.

**Places (added folders)**
- Browse, folders first, sort, list or grid, pictures swipe. **Works.**
- **Fixed**: an empty folder and an unreadable one gave the same muddled
  line ("Nothing here — or euview can no longer read this folder…"). Now:
  "This folder is empty.", or, when its grant is gone or it moved, says so
  with a **Remove from places** button.

**Every kind it claims**
- Video: Media3, fitted, double-tap skip, scrub with frames, speed, full
  screen, picture-in-picture, resume. Audio: artwork, the same controls.
  **Works.** **Fixed (TalkBack)**:
  - the controls no longer fade while TalkBack is on;
  - the picture is a "Show/Hide the controls" button for it;
  - the seek bar reads the time ("1:02 of 4:10"), not a percentage;
  - the skip buttons no longer read "10" twice.
- Audio when euview leaves the screen keeps playing, but with no
  notification or lock-screen controls and only until the system closes
  euview. That needs a media foreground service, which means a permission
  euview may not have: **proposal** below.
- Archives (zip, tar, tar.gz, gz): listed, an entry opens over the list,
  its ⋮ saves a copy. 7z/RAR say they can't be opened yet and offer Open
  with. **Works.**
- CSV: columns line up, sticky header, filter, header-row switch, tap a
  heading to sort. **Fixed**: the direction was an arrow typed into the
  heading ("Name ↓"). FAMILY_UI §12 says the direction is the family's
  arrow glyph. It now is, the sorted heading is in the accent, and TalkBack
  says "Sort by Name". An empty CSV said "No viewer for this kind yet". It
  now says "This table is empty."
- Markdown: eumeter's note renderer, find, edit. **Works.**
- Big pictures: Telephoto sub-sampling. **Works.** **Fixed**: a picture
  that would not decode (damaged, a kind the phone lacks, grant gone) left
  a blank screen. It now says so, with Open with.

**Errors and edge cases**
- A zero-byte file: **fixed** for every kind that isn't text. Each viewer
  used to fail its own way ("damaged", "can't be opened here yet", a blank
  page). Now they all say "This file is empty (0 bytes)". Text kinds still
  open empty, so they can be written into.
- A damaged PDF: **fixed**. It showed pdf.js's raw words ("Invalid PDF
  structure."). Now "This PDF is damaged, or isn't a PDF (…)". A book says
  "it may be damaged, or of a kind euview doesn't know".
- A revoked grant while opening: **fixed**. A PDF showed "Unexpected server
  response (404) while retrieving PDF https://appassets…/doc/<token>"; a
  book said "unsupported"; an office file said "The office engine couldn't
  lay this file out: Permission Denial…". Each now says euview can no longer
  read the file and why that happens.
- A password PDF or office file, Cancel pressed: **fixed**. That left
  nowhere to go but Open with (office offered "Show its text", which a
  locked file doesn't have either). Both now offer **Enter the password**.
- A huge EPUB or PDF: loaded whole into the page engine. A killed renderer
  is rebuilt twice, then explained. **Works** (as the earlier pass found).

**Accessibility**
- Font scale: the Compose screens scale. **Fixed**: books ignored the
  phone's font size; a WebView follows neither setting by itself. A book
  now uses euview's text size × the system's font size. PDF and office
  pages are laid-out pages and zoom instead.
- TalkBack: the rows, the player and the table headings above. **Fixed**:
  the accent swatches in Settings are radio buttons ("Teal accent,
  selected"); before, "chosen" was folded into their names.

**Landscape tablet**
- Tiles fill the width (about 112 dp each). PDFs fit the width; books keep
  a 720 dp measure; Settings and audio are capped. **Works.** The start
  screen's rows and the Zotero sentence run edge to edge on a wide screen:
  **proposal**.

**The menus' wording**
- The viewer's bar: Open with… (icon), then ⋮ Share · Print · Save a copy…
  (a file from inside another) · Settings. The start screen's gear: Wrap
  code and data · Text size · Theme · Open settings. **Works.** One
  mismatch is listed as a proposal.

**Proposals (taste or rules; for Jim)**
1. Audio that goes on in the background with a notification and lock-screen
   controls needs `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK`.
   euview has no permissions by rule. Keep as is, or allow these two?
2. A "Clear recent files" button in Settings. Today, turning "Remember
   recent files" off and on again does the same thing.
3. On a wide screen (tablet, landscape), cap the start screen at a reading
   width, or show Recent and Places side by side.
4. The gear's "Wrap code and data" and the Settings page's "Wrap long
   lines in code and data" are one setting with two names: pick one.
5. A recent that no longer opens could be marked on its tile (ghosted)
   before it is tapped. That needs a read of every recent when the start
   screen opens.

### eubrowser (`eubrowser/`: Firefox + our layer)

Read: `eubrowser/CLAUDE.md`, `docs/improvements.md`, the desktop launcher,
`carry_over.py`, `eubrowser_options.py`, `layer/` (cfg, options, chrome
CSS, policies), `android/apply.py`. Nothing built.

**First run**
- Desktop: the first open asks once to bring Firefox over (Bring over /
  Start fresh). Closing it unanswered asks again next time. Then it asks
  once to be the default browser, through the system's own xdg-settings,
  because Firefox's own ask would register Firefox. **Works.**
- Android: no Firefox onboarding, no default-browser asks, Terms not
  accepted on the person's behalf, studies and rollouts off once (then
  Settings own them). **Works.**

**Defaults: "custom is opt-in" against the invisible fixes**
- Every default in `eubrowser.cfg` is `defaultPref`, nothing is locked,
  and `policies.json` holds no policy (the "managed by your organization"
  banner comes with a policy). The visible items are the ones Jim
  approved on 2026-11-13. **Works**: the rule holds.
- The 29 switches in `options.json`: each ON value differs from Firefox
  160's default, as the file's rule requires. All are off until switched
  on, and the window reads the real profile. **Works.**

**Is anything of ours confusing or hard to find?**
- **Hard to find (proposal 1)**: "eubrowser options…", "Bring over from
  Firefox…" and "Add an ad blocker…" live only in the launcher icon's
  right-click menu. Inside eubrowser nothing leads to them, and nothing
  ever says they exist.
- **Fixed (wording)**: the "Send from eumessages" switch read as if
  eumessages needed it. It is only for sending from a WhatsApp Web tab in
  the person's own eubrowser; eumessages-desktop also sends through its own
  unseen copy, which sets this itself. The switch now says that.
- Android: `apply.py` was re-run on the tree at
  `FIREFOX-ANDROID_160_0_BUILD1` and **laid cleanly** (every named edit
  found once). The Android layer itself was not changed.

**Proposals**
1. Put "eubrowser options…" (and "Bring over from Firefox…") in the
   browser's own app menu. The privileged cfg can add a menu item the way
   the eulock module adds its button. This is visible, so it is Jim's
   call. A smaller step: say once, in the first-open dialog, where the
   options are.
2. Hide "Send from eumessages" from the person's options when eumessages
   has its own WhatsApp linked. Otherwise their tab and eumessages' copy
   both ask eumessages for the same work: two ways to do one thing, and
   which one sends is whichever asked first.

### eumail (`eumail/`: Thunderbird + our layer, phone and desktop)

Read: `eumail/CLAUDE.md`, `docs/EUMAIL.md`, `android/apply.py`, the
provider and link activity, the desktop launcher, cfg, policies and the
door's MailExtension, and eumessages' side (`Eumail.kt`, `MailView`,
eu-common `EuLink`). Nothing built. **The Thunderbird for Android source is
not on this machine** (`~/Documents/GitHub/eumail-thunderbird` is absent),
so `apply.py` could not be re-run here: run `eumail/fetch.sh` and then
`apply.py` before the next build.

**Flows**
- Adding an account, reading, replying, attachments: Thunderbird's own
  screens, in the family's colours, the name swept to eumail. Attachments
  open through Android's chooser (desktop: Thunderbird's "open with"). No
  family app is forced. **Works** as designed; nothing of ours is in the
  way.
- Search through the seam (what eumessages' Email view asks): **fixed** on
  both sides. It matched the typed words as ONE phrase, so "anna invoice"
  never found "Invoice from Anna". Now every word must appear (subject,
  sender, or on the phone the preview), in any order, like the family's
  other searches. On the phone a typed `%` or `_` is that character, not
  a wildcard. On the desktop the door's extension asks Thunderbird for
  the longest word and keeps only the messages that hold them all (its
  version is now 1.1, so Thunderbird takes the change).
- Unread count in eumessages: **fixed** on the phone. It counted mail
  deleted on the server but not yet expunged, and thread placeholders. It
  now skips `deleted` and `empty` rows.
- Opening, replying and writing from eumessages: eu://eumail/thread |
  reply | compose. The ids travel percent-encoded and decode back whole.
  On the desktop a phone id answers "not-found" and eumail comes forward,
  as documented. **Works.**
- **The mark M12**: laid as the phone's launcher icon (adaptive, mark
  inside the safe zone, the same drawing as `art/mark-M12.xml`, comment
  aside) and as the desktop's menu icons (`install.sh` draws them from
  `mark-M12.xml`). **Laid.** Not checked, because the source isn't here:
  whether Thunderbird shows its own logo inside the app (the welcome
  screen's picture, About). If it does, that is MZLA's mark and should be
  overlaid with M12 too. To check on the next fetch:
  `grep -rn "logo" app-thunderbird feature/onboarding core/ui --include=*.kt`.

**Proposals**
1. The welcome / About logo: overlay M12 wherever Thunderbird's own
   picture shows, as eubrowser does for Firefox's (after the check above).
2. The phone's `inbox` reads each chosen folder whole, then keeps 60. A
   folder with many thousands of mails costs a full read each time
   eumessages' mail screen opens. Upstream's repository takes no LIMIT;
   a small patch could pass one. Jim's call (it is a patch, not a
   layer file).

### Phone checks needed (Jim): these three apps

euview:
1. Recent, list view: each row's ⋮ → Remove from recents. Places row ⋮ →
   Remove from places. Grid: long press still opens the same menu.
2. Open a PDF halfway, go back: its tile shows "p. N of M" under the name.
3. A recent from a mail attachment, a day later: the dialog says "lent for
   one look", and Remove from recents takes it off.
4. A 0-byte .pdf / .jpg / .zip: "This file is empty (0 bytes)". A 0-byte
   .txt opens empty and can be typed into.
5. A password PDF → Cancel → "Enter the password" brings the prompt back.
   The same for a password .docx.
6. A damaged .jpg: words and Open with, not a blank screen.
7. TalkBack on, a video: the controls stay; the seek bar reads times.
8. System font size at maximum: an EPUB's text grows with it.
9. A CSV: tap a heading. The arrow glyph and the accent show on it; a
   third tap unsorts.

eumail (after `fetch.sh` + `apply.py` + build):
10. In eumessages' Email view, search two words in either order.
11. The unread count matches Thunderbird's own after deleting a mail on
    the server.
12. Look for Thunderbird's logo on the welcome screen and in About.

eubrowser desktop:
13. Open "eubrowser options…": the "Send from eumessages" line reads well.

## eumeter

Walked as an everyday person on the phone (`:app`, shared `:ui-core`), through
the code and the tests. No device was used, and the record was not read.
**Fixed** = changed in this round; **Fine** = checked, nothing to do;
**Proposal** = a question of taste or a placement decision for Jim.

### Flows and verdicts

| Flow | Verdict |
|---|---|
| First run: empty home | Fine: a welcome, one line, "Add a tile" (`HomeEmptyState`). Loading shows nothing rather than a false empty. |
| First run: adding the first thing | **Fixed.** With no metric yet, "Add a tile" and the + area skipped the chooser and opened "New metric", which offers only measurement types. A newcomer could not make a note, to-do list, alarm, timer, reminder, room, cabinet, drawer, widget or file tile until they had made a metric. The chooser now always opens. "Something you have" and "Refile items here" are ghosted while there is nothing to pick. |
| Adding one of each kind | Fine: each kind has its own option, the form scrolls, Save stays reachable, the tile lands in the first free cell of the surface you are on. **Fixed:** the button read "Create metric & tile" for an alarm, room, note, timer… It now names what is being made ("Create alarm"). |
| Validation | Fine: name required (except alarm, timer, single reminder, spacer); alarm/timer problems are named. **Fixed:** a snooze typed as "ten" or "5 min" saved as *no* snooze while the switch read on. Such text now makes the field red and blocks Save with "Snooze takes minutes, like 10 or 5, 10." This applies to the phone (new and edit) and the desktop editor. |
| Logging from a tile, undo/redo/edit chip | Fine (`EntryUndoViewModel`, tested by `EntryUndoEditTest`). |
| Double-tap opens history | Fine: one route for every tile (`EumeterNavHost`). |
| Deleting a wrong entry | **Fixed.** Delete on a metric's data page or in the log was final from the person's side: the row is only tombstoned, but nothing offered it back, and the log's dialog said "This action cannot be undone." A delete now raises the usual chip, "‹name› · Deleted — tap to undo", which restores the row. The dialogs say so. The pulse delete wording now matches what happens (marks, never erases). |
| Editing an entry | Fine (`EntryEditSheet`, lock-aware). **Fixed:** what was typed in it (value, note, tags, time, annotation) survives a turn of the phone. |
| A metric's data and stats | Fine: separate loading, empty and full states; views scroll. **Fixed:** the person's own values, notes, annotations and tags on the data page could not be selected or copied (the log could). They are now selectable, and a tap still expands a note. **Fixed:** opening the data page of something deleted elsewhere (an old link) loaded forever. It now says it is no longer in the record. |
| Writing a note | Fine: autosave on leave and to background; an empty untitled note is not kept. |
| To-do list | **Fixed.** A task typed in the add field but not yet added was lost on Back. It is now added when you leave (not on a mere screen rebuild). The add and edit fields survive rotation. |
| Quick notes | **Fixed.** While editing, a stray tap outside the dialog or Back threw the changes away. With changes typed, only Save or Cancel close it. Reading a quick note: its text is now selectable. |
| Finding things: search | Fine: finds notes by body text, has an empty line ("Nothing matches…"), Back closes it first, results copyable. **Fixed:** the file-name half of search ran on the main thread on every keystroke, over every device's file list. It now runs after the same pause as the record search, off the main thread. |
| Cabinets, File in | Fine: the destination picker scrolls; organise uses the shared `FoldedGroups`. |
| Log screen | Fine: copyable rows, a "Search everything" button. **Fixed:** day rows had no keys, so on a long record a new or deleted entry recomposed every row below it and the scroll could jump. They are now keyed (unique by construction). **Fixed:** Back closes the log's metric search before leaving the log. **Fixed:** "Add past entry" kept nothing over a rotation; the sheet and its fields now survive it. |
| Quick alarm, alarm editor | Fine: one time field, "No repeat ▾", More with ✕ on each extra. **Fixed:** the typed time field committed each partial reading, so "7:75" saved as 07:07 behind a red box. A reading that never made sense now puts back what was saved before typing began. This is the same shared field for alarms, reminders and "also" times. |
| Timer | Fine: a bad length is red with words and blocks Save; runs are persisted and restored. |
| Reminders | Fine: the manager shows "next in…", Done with Undo, history. **Fixed:** "Done" on a notification removed the *first* one-off with the same words. "Call mum" today and tomorrow: Done on today's took tomorrow's out. It now picks the one whose day and time match the firing. |
| Ring screen, snooze, dismiss | Fine: drag-only while ringing, persisted across process death. Not touched: no clear bug was found in the ring path. |
| Time dial dialog | **Fixed:** the dial now scrolls inside its dialog, so OK and Cancel stay in reach on a phone held sideways. |
| Sessions | Fine: start (double-tap guarded), pause, save & end, hold-to-discard; they survive the app being killed. **Fixed:** the "No session running" nudge drew white text on the room's own colour, so a pale room colour was unreadable. The text is now dark on a pale colour, and it wraps instead of pushing "Start" off. |
| Routines | Fine: steps, reorder, undo, a confirm before delete. **Fixed:** edits were written only on leaving, so a turn of the phone or a theme switch reloaded the routine and lost them. The draft now survives the rebuild. **Fixed:** "Make routine" from an alarm, then Back, left an empty "Morning" routine in the list. A new routine left as it was first shown is not kept. |
| Entering and leaving a room | Fine: the room banner shows where you are; Back walks out the way you came; Home goes straight home. **Fixed:** room settings (open state, name, colour) survive rotation. |
| Arranging home | Fine: move, resize, remove, drawer drop and page carry all have undo; Back order is search, then folder, then drawer manager, then edit mode, then room. **Fixed:** with tiles picked, Back now lets go of the picks first (as a tap on empty space does) instead of leaving edit mode. |
| Open drawer / folder in light mode | **Fixed.** Names in an open drawer and in the edit folder popup were white on the light theme's pale card, close to invisible. They now use the theme's text colour, and stay white only while being dragged out over the scrim. |
| Widgets | Fine: the chooser orders by page, row and column; config cancels unless something is picked. Proposal below on its fold control. |
| Settings: day change time | **Fixed.** It was a free field that stored and synced every keystroke ("0", "04", "04:"), and "4pm" was taken as nothing. It now saves only a real time, read by the same parser as the alarm fields ("4", "430", "4:30am"). Anything else shows red with "Not a time — like 04:00 or 4am", and leaving the field shows the saved time. |
| Settings: Manage › Metrics, empty | **Fixed.** On the Archived tab it said "No metrics yet. Tap + to create your first one." even with plenty of live metrics. It now says "Nothing archived." or "Every metric is archived." The chosen tab survives rotation. |
| Backup ("Back up now") | **Fixed.** A failure showed raw exception text, or a bare class name such as "SecurityException", and vanished after 4 s. It now reads "Not written — ‹what happened and what to do›" (lost folder access: choose it again; folder gone; out of memory). eumeter's own written messages pass through. A failure stays until the next try. **Fixed:** the section's wording "control panel" (rule: no "panel" in what people read). |
| Import dialogs and save errors | **Fixed.** Imports (folder of notes, Habits, voice notes), metric create/edit saves, and home/manage load errors showed `e.message ?: e.toString()` ("java.io.FileNotFoundException: …") or "Unknown error". They now go through one plain-words mapping (`domain/PlainError.kt`). **Fixed:** the "Import a folder of notes" dialog did not scroll. |
| Restore | Fine by design: restoring is eusync's job, and eumeter has no restore of its own. See the proposal. |
| Back navigation | Fine on home, the tile sheet and the pulse overlay. Two fixes above (log search, picked tiles). |
| Rotation / dark mode | `MainActivity` has no `configChanges`, so both rebuild the screen. The typed-text losses found are fixed above. The pulse annotation sheet is not fixed: its target entry is not saveable, so it needs a ViewModel home, and it stays a known gap. |
| Long record | Fine: home's whole-table reads are suspend calls off the main thread. Two fixes above (log keys, file search). |
| Copyable text | Fixed on the data page and in the quick-note reader. Already fine: log rows, version history, search results, sticky notes. |
| Scrolling | All 112 phone `AlertDialog`s were scanned. **Fixed:** the cloud-migration prompt, the time dial, and the folder-of-notes import. The rest hold fixed text or already scroll. |

### Proposals (taste or placement: Jim decides)

1. **Captures made inside a room go to the main record by default.** A new room's capture scope (pulses, words, quick notes, hues, audio) is "general" unless changed in room settings › Go to (`RoomCaptureScope.kt:21`). That reads against "nothing a person logs in a room lands in the main record unless opted in". Where data lives is your call, so it is not changed here. Option: a new room defaults to "In room".
2. **The add chooser is a flat list of 15.** It scrolls and the order is yours. The rarer entries (spacer, refile, import a folder, a file) could sit behind one "More".
3. **Widget chooser has its own fold code** (`widget/WidgetChooser.kt`) instead of `FoldedGroups`. Moving it needs `FoldedGroups` to learn "starts open" (Home is always open there), so it was left as is.
4. **Rooms in Manage are A–Z** (`RoomDao ORDER BY name`), and the "Add past entry" metric picker is A–Z within each type. By where they live, like the other choosers?
5. **The layout undo chip shows only in edit mode.** A move undone after tapping Done is not offered, though it is kept for 10 s more. Should the chip outlive Done?
6. **A size changed in the tile's settings sheet has no undo** (a size changed on the grid has one).
7. **Settings is long and has no search.** "Appearance" also holds launcher items. Tags, surveys, cabinets, routines and the tutorial sit under no heading. Rooms are only in Manage. Diagnostics (freeze log, alarm log, animation playground) come after eusync, so eusync is not last. A small reorder plus one "Diagnostics" fold would help.
8. **Theme switch label flips** ("Dark theme" / "Light theme"): when off, it reads as "Light theme" switched off.
9. **Routines are only in Settings › Routines and an alarm's settings,** with no "Run now" to try one (ROUTINES.md lists "by hand").
10. **The alarm editor never says when it will next ring** for repeats; only the tile does.
11. **"Done" on an early "also" nudge** takes the whole one-off out, so the main time never fires. Intended?
12. **A one-off on a day already past** saves with only a hint ("That's already passed").
13. **Untitled note's bin:** one tap deletes a new note with text in it, with no ask. It was chosen as "text or not", but a mis-tap loses the words.
14. **Widget whose metric was deleted:** it says "Metric not found / Tap to open eumeter" and keeps fixed dark colours. Should a tap open the chooser to repoint it?
15. **String and multiple-choice value dialogs:** Save with nothing typed does nothing, without a word. Duration disables its button instead. One behaviour for all three?
16. **"no entries" label** in the log's per-metric rows, and the "Nothing opened here yet" heading in search, label an absence.

### Jim's decisions on the proposals (2026-11-21)

- **1. Room captures: Jim's decision, no change.** Captures made in a
  room keep going to the main record unless the room's settings (room
  settings › Go to) say otherwise. This is Jim's call on where data
  lives (`RoomCaptureScope.kt`), not an oversight.
- **9. Routines get "Run now": done.** On the phone and the desktop, each
  routine's row in Settings › Routines and the top bar of its editor carry
  one shared control, "Run now" (`RoutineRunNowButton`, ui-core
  `routine/RoutineScreens.kt`; ghosted while the routine has no steps,
  reads "Ran" for a moment after a press). It runs the steps at once
  through the engine's own firing path (`RoutineEngine.runNow` on the
  phone, `DesktopRoutineEngine.runNow` on the desktop, both calling the
  same `fire` a scheduled slot calls), under a by-hand slot
  (`Routines.handSlotLabel`), so each press records its own rows and no
  scheduled slot is spent. The schedule and its "handled through" mark are
  untouched. From the editor, unsaved changes are saved first and the
  routine runs as shown. Record rows appear under Recent with Undo; an Ask
  opens at once on the phone, and waits in the window on the desktop.
  Tests: desktop `DesktopRoutinesTest` (Run now records, asks, leaves the
  schedule mark alone, a second press is its own run, 17:00 still fires),
  ui-core `RoutineTest` (hand slot label).
- **11. Done on an early "also" nudge: fixed as Jim asked** ("if another
  reminder is coming, don't clear it until the actual reminder and time
  pass"). Done on a notification now answers only that nudge. The item
  leaves the set only when none of its live times is still to come
  (shared rule `reminderIndexDoneTakesOut`, ui-core
  `time/ReminderSpecs.kt`, used by the phone's `ReminderEngine.respond`).
  So the main time still fires, and Done on *that* one clears the item.
  The manager's own check still marks the item done at once, since that is
  the person's say. Nothing in scheduling or ringing changed: the fired
  one-off still stands itself down, and the main time stays armed and
  scheduled. euclock reads the same row through the seam, so it shows the
  main time still coming. The desktop has no Done on its notifications
  (only the manager's check), so it needs no change. Tests: ui-core
  `ReminderEarlyDoneTest`.

### Phone checks needed (nothing here ran on a device)

- Fresh install: "Add a tile" opens the chooser; the two "what you have" rows are ghosted.
- Delete an entry from a data page and from the log: the chip appears, and a tap brings the row back.
- Long-press a value or note on a data page: it selects, and a tap still expands a note.
- Light theme: names in an open drawer and in the edit-mode folder popup read clearly. A pale room colour's session nudge reads.
- Rotate during: Add past entry, the entry editor, room settings, a routine being edited, a to-do with a half-typed task.
- To-do: type a task, press Back, reopen: the task is there.
- Quick note edit: tap outside with changes: it stays open.
- Alarm: type "7:75" in the time, leave the field: the saved time is what it was before. Snooze "ten": red, and Save names the problem.
- Settings day change: type "4am": saved as 04:00; type "x": red; leave: shows the saved time.
- Search everything with eufiles folder lists present: typing stays smooth.
- Log on a long record: scrolling and deleting feel steady.
- Routines: Settings › Routines, press "Run now" on a routine's row: its
  values appear in the record and under Recent (Undo works); an Ask opens
  its input. In the editor, change something, press "Run now": the change
  is kept and the routine runs. Its next scheduled time still fires.
- Reminder with an early "also": "Call mum" at 18:00 plus a separate
  reminder at 17:30. At 17:30 press Done on the notification: the
  reminder stays in the manager (and in euclock) with 18:00 next, and
  18:00 notifies. Press Done then: it leaves the set (Restore in History
  brings it back).

## eumessages, euhome, eusync — everyday use (2026-11-21)

Walked through the code and tests as someone using each app every day,
phone first, then the desktop twin. Nothing was run on a device; no record,
message or real data was read. Verdicts as above: **works**, **fixed**,
**proposal**. Commits: eumessages e5fab99, euhome 7f78227, eusync f20c244 and f1c373f.

### eumessages (`eumessages/`, `eumessages-desktop/`)

| Flow | Verdict |
|---|---|
| First setup: notification access | **works.** An empty inbox without access is the welcome page: what eumessages reads, that it stays on the phone (online only for a Signal account linked by hand), one tonal "Allow notification access". With messages already there and access lost, a card on top of the list says so and takes you there. **Fixed:** while eumessages is the SMS app that card said "new messages are not arriving here" — texts still do; it now says which still arrive. |
| First setup: default SMS app | **fixed (findability).** Settings › Text messages offers "Make eumessages the SMS app" (Android's own dialog) with what changes and what doesn't (MMS, RCS) said first, and "Bring in the texts already on this phone". It sat under Mirror, Rounds, Sending and Appearance; Text messages and Signal now follow Notification access at the top — where messages come from, together. **Fixed:** after "Choose another SMS app" (answered in Android's settings) the section still said eumessages was the SMS app until the page was left; it reads the role again on coming back. |
| Reading and replying to a text | **works**, one hole **fixed.** Opening a thread reads it (`Reading.markRead`: the phone's store as SMS app, a read receipt for Signal, the app's own "mark read" only by the person's rule); the composer says where the words go ("Reply through WhatsApp" / "Write here, send in …" with a line saying it opens the app). Send later is the clock beside Send. **Fixed:** with eumessages as the SMS app, New offered "eumessages" itself as the app to write in (the SMS app's package is our own); its chats couldn't send, handed the words back to ourselves through an `smsto:` link and left an empty conversation behind. New now offers "Text messages", lands in the very conversation a text from that number lands in (by its last nine digits) and sends from there; `sms:` links use the same path (contacts' name when allowed). Text conversations also show the text-message icon instead of a blank grey disc (they belong to no installed app). |
| A WhatsApp / Signal conversation via notifications | **works.** Rows show the app's badge, "Also in" chips cross to the same person in other apps, "Still unread in WhatsApp: reading here tells nobody" with "Mark read there", reactions as chips, suggestions as chips. Replies go through the notification's reply door while it lives — also after euhome took the notification down for "only in the bell" (a listener's take-down is never read as "read elsewhere", and the reply door is kept). |
| Finding an old message (search) | **fixed.** The magnifier in the bar (phone) / the search pill (desktop) finds names and message words, eumail's threads under "In eumail". The words had to stand together as one phrase ("dinner anna" found nothing while "anna" … "dinner" did), and `%`/`_` acted as wildcards. Now every word, in any order, in the name or any message — the rule eumail's search just got — and the line under a hit is the newest message holding the words the name lacks (`shared/Search.kt`, one copy for phone and desktop; `SearchTest` both sides, the desktop one on real SQLite). Each key pressed started a whole-history search (on the desktop on the window's thread); both now wait for typing to pause (250 ms). |
| Long-press multiselect | **works.** A long press picks; taps pick/unpick; the family selection bar (`EuSelectionBar`): read/unread, notifications, archive, delete (asks; "the phone keeps its texts" for SMS), Select all, pin, the one row's whole menu behind More. Back/Escape leaves. Desktop: long press or Ctrl+click. |
| Mark all read | **works** (moved into the gear menu, with an Undo chip, later the same day: see Jim's notes below). `DoneAll` in the bar, ghosted when nothing shown is unread; reads exactly what the list shows (side, filter, search), each by its own route; says that eumail's mail stays unread until read in eumail. |
| Muting; "always through" vs "only in the bell" | **works.** Row menu › More › Notifications… : As usual / Always through / Quiet, each with one line of what it does; the selection bar does several. "Always through" is honoured by euhome's take-down (re-checked against eumessages' list when its moment comes) and by eumessages' own rounds; a conversation's notification carries the Through mark. |
| The Email side (eumail through the seam), sort | **works.** Two sides by default once mail comes in (TabRow, as eumeter's Manage); the Email side's sort is the shared `MailSortBar` on eu-look's `EuListBar`; New on the Email side writes in eumail, else a mail window that hands the mail to the person's chosen mail app. Without eumail and with mail notifications off there is no Email tab. |
| Contacts | **works.** Off by default; asked only from Settings › Contacts or New ("Search your contacts here too"); "Choose from contacts" works without the permission (Android's picker). |
| Grid / list | **works.** The family's `EuViewToggle` at the start of the chip row and "Home" in the gear; the grid is eumeter's `EditTileGrid` with its edit header. |
| Rooms | **works (now euhome's).** eumessages holds no room switch since 2026-11-20 (old keys are cleared on start); the only room-facing thing it supplies is the always-through list. |
| Coming back from background | **works.** onResume re-reads notification access, asks Android to rebind a granted-but-unbound listener, wakes Signal; lists follow the store's version while away. |
| Many threads (performance) | **fixed, three costs.** (1) Every change in the store (each arriving message, each read) re-counted pictures/links/files/stars over the whole history — four full scans, one reading every message's words — only to know whether to show each chip; now each stops at the first message found (`contentCounts`, EXISTS). (2) Every row entering the list asked the package manager for its app's icon and decoded it on the main thread; now once per app. (3) Faces were decoded again each time a row came back into view (initial first, then the face); kept in a 12 MB cache. |
| Desktop twin | **works**; Delete in a conversation's menu now sits last after a divider, as on the phone (§6). |

Proposals (eumessages):
- The welcome page offers notification access only. A quiet second line "Or make eumessages the SMS app" (to Settings › Text messages) would serve someone who wants texts only.
- Settings is one long page (access, Text messages, Signal, Mirror + rounds + sending + appearance, computer, contacts, kinds, mail, apps, earlier messages). Splitting "Mirror" from Rounds/Sending/Appearance (they sit under its heading) would read better; a taste call.
- The row menu's "Delete…" asks "Nothing changes in Text messages" for a text conversation; the selection bar's wording ("the phone keeps its texts") is clearer and could be used for one too.
- The desktop's `loaded` still reads the store on the window's thread for every change (now only after typing pauses for search); moving it off-thread as the phone does is a bigger change.

Phone checks (eumessages):
- As the SMS app: New › "Text messages" chip (with the SMS icon) › a contact or a typed number → the thread sends directly; no "eumessages" chip in New; no stray empty conversation.
- Settings: Text messages and Signal right under Notification access; "Choose another SMS app" in Android's settings, Back → the section says texts reach eumessages through the SMS app's notifications.
- Search "word1 word2" in either order finds a conversation where they are in different messages; the line under it shows the message.
- Scroll a long inbox quickly: faces stay put, no initial-then-face flicker on rows coming back.

Proposals taken up (eumessages, same day):
- **Done:** the welcome page has a quiet second line, "Or make eumessages the SMS app" (a text link under the one tonal button). It opens Settings at Text messages. Shown only where the phone can have an SMS app and eumessages isn't it already.
- **Done:** Settings › Rounds, Sending, Mirror and Appearance are four groups under their own headings. They used to be one block under "Mirror". When messages reach you and how they go out come first, right after the delivery switches, then the mirror, then the look.
- **Done:** deleting one text conversation now says what happens: "Removes “X” from eumessages only. The texts stay in the phone's message store, where other text apps still show them." It was true already (`Store.deleteConv` touches only eumessages' own tables and files). The row menu and the selection bar now use one sentence (`deleteWords`, Selecting.kt).
- **Done:** the desktop's `loaded` reads the store off the window's thread, as the phone does (`produceState` on IO; the last value stays on screen while the next is read). The thread pane is keyed by conversation and waits for its first read, so "gone" is never mistaken for "not read yet".

Phone checks (these changes):
- With notification access off and an empty inbox: "Or make eumessages the SMS app" under the button. It opens Settings scrolled to Text messages. There is no such line once eumessages is the SMS app.
- Settings: Rounds, Sending, Mirror, Appearance each under its own heading.
- A text conversation's menu › Delete… shows the "from eumessages only" sentence. Desktop: opening conversations and typing in search feel the same or smoother; a conversation opens on its last message.

Jim's notes after using it (2026-11-21, late), built:
- **Unread count follows the selection.** The "Unread N" filter chip counted every unread conversation whichever tab was chosen. Now the Messages tab counts messages, the Email tab counts mail (the mail-app conversations eumessages keeps, plus eumail's threads with something unread), and One place counts both (`MailView.unreadShown`, MailSides.kt). The home-screen widget counts what it opens on: messages only when mail is on its own tab or kept in eumail, and it says "unread in Messages"; with One place it counts every conversation. Desktop: the same rule (`DeskEumail.sideUnread`), and both of its Unread chips now show the number too. The header and the tabs carry no count; the launcher dot is Android's, drawn from notifications.
- **Mark all read moved into the gear menu** (top item, then a divider), no longer a bar button one stray tap away. It is ghosted when nothing shown is unread. (Desktop: the same since Jim's answers below.)
- **The family chip with Undo.** After Mark all read: "12 conversations marked read | Undo" in eumeter's recorded-metric chip, at the bottom centre (5 s; swipe sideways to dismiss). Undo puts each conversation back to the unread count it had (3 stays 3, not 1). A message that arrived since is added on top. A text message is also put back to unread in the phone's message store. Signal and other apps' "mark as read" can't be taken back, so those are unread again here only. (Superseded by Jim's answers below: everything outside now waits 5 s, mail included.) The chip is eu-look's `EuChip` / `EuChips` / `EuChipHost`. eumeter's entry chip now draws the same component. The two remaining toasts (a family link to a conversation not on this phone, a reaction button that went with its notification) are this chip now.

Phone checks (these):
- With two tabs and unread in both: the Unread chip's number changes when you switch tabs. On the Email tab it includes eumail's unread threads. Set Settings › Mail to One place: one number for everything.
- Widget, two tabs: the count matches the Messages tab's Unread chip and the line reads "unread in Messages".
- The bar has no double-tick button. Open the gear: "Mark all read" is at the top (greyed out when nothing is unread). Tap it → the chip "N conversations marked read | Undo". Tap Undo → the same conversations are unread again with their old numbers (badges).
- Let the chip sit: it goes after about 5 s. Swipe it sideways: it goes at once.
- eumeter: record a metric. The chip looks and acts as before (name ✎ Edit | Undo; Undo, then tap to redo).

Jim's answers (2026-11-21, later): "just do it on a 5 second delay so the undo can work before its sent"; "why cant eumessage communicate with eumail"; "consistency for desktop of course". Built:
- **Mark all read is held 5 s before anything leaves.** The conversations read in eumessages at once. Everything outside waits as one batch for the chip's life (5 s): the SMS store, Signal's read receipt and read sync, other apps' "mark as read", eumail, and on the desktop the phone link and closing desktop notifications. Undo in that time takes the batch back, and nothing ever went out. The batch is written down at once (`shared/HeldReads.kt`; phone `HeldRead`, desktop `DeskHeldRead`). If eumessages is killed or closed first, it goes on the next start and is never dropped. Only whoever takes it out of the list acts on it, so it is never sent after an Undo. On the desktop, the phone's own (older) unread count can't turn a held conversation unread meanwhile.
- **Mail is marked too, through eumail.** eumail's seam gained `read` / `unread` (v2: phone provider via Thunderbird's own `setFlag`; desktop extension 1.2 via `messages.update`; docs/EUMAIL.md §7). Mark all read includes eumail's unread threads in the list. They show read in eumessages at once and go to eumail after the 5 s. An eumail that doesn't offer `read` yet (any installed today) is left alone, and the chip says "this eumail can't mark mail yet". eumail's phone layer is unbuilt; the desktop door's new checks are written but not run.
- **Desktop: Mark all read is in the gear's menu**, as on the phone. The gear replaces the plain Settings button and keeps "Open settings" under it.
- The chip now lasts 5 s (the hold), in both apps.

Phone checks (these):
- Mark all read with a Signal chat and a WhatsApp chat unread, then Undo within 5 s. The sender gets no read receipt (Signal on another device still shows the chat unread). WhatsApp's notification stays up.
- Mark all read and wait: about 5 s later Signal's other device shows it read, and WhatsApp's notification goes (with "Reading here marks it read there" on).
- As the SMS app: Mark all read → Undo. The texts stay unread in the phone's SMS store. Without Undo they are read there after about 5 s.
- Mark all read, then swipe eumessages away from recents at once. Opening it again (or any eumessages notification arriving) sends the batch: Signal's other device shows it read.
- With an eumail that has the new layer: on the Email tab, Mark all read → the threads show read at once and in eumail after about 5 s. Undo in time: eumail never changes. With today's eumail: the chip says "this eumail can't mark mail yet" and mail stays unread.
- Desktop: the gear next to the search has "Mark all read" then "Open settings"; the same chip and Undo.

Jim again: "it seems like its entirely opaque to users whether mark as read applies within eumessages or to the other apps … make sure this is intelligently designed." Built: one rule, said where it happens (docs/EUMESSAGES_CLIENTS.md §Read has the rule and the audit table of every path).
- **The rule:** reading here is reading. Text messages (as the SMS app), a linked Signal and eumail are always told. Another app (WhatsApp …) is told by its own "mark as read" only when the person turns on the one setting, renamed "When you read here, also mark read in other apps" (off by default: it can show the other side blue ticks). Whatever isn't told is said.
- **Said where it happens:** the chip after a read of several reads "12 marked read · also in Signal, eumail · WhatsApp stays unread there". A conversation's Mark read / Mark unread has a muted line under it: "Also in Signal", "Here only · WhatsApp stays unread there", "Also in Text messages". Desktop: "Also on the phone" / "Here only · Signal stays unread there".
- **The selection bar's Mark read is now a read of several, like Mark all read**: held 5 s, with the chip and Undo (phone and desktop). Opening one conversation still reads at once (receipts on opening are what messengers do).

Phone checks (these):
- Long-press a WhatsApp chat › menu: under "Mark read" it says "Here only · WhatsApp stays unread there". Turn on Settings › "When you read here, also mark read in other apps": it says "Also in WhatsApp" (while its notification is up).
- A linked Signal chat: "Also in Signal". A text, as the SMS app: "Also in Text messages"; on a read text, "Mark unread · Also in Text messages".
- Mark all read with Signal, WhatsApp and texts unread: the chip names where it went and that WhatsApp stays unread there.
- Select two chats › Mark read: the same chip with Undo; Undo within 5 s and the sender sees no receipt.
- Mail threads are picked like any conversation: long press a thread (desktop: long press or Ctrl+click) and the selection bar comes; chats and threads mix in one selection, Select all takes both. Mark read → "N marked read · also in eumail | Undo" (held 5 s). Mark unread → the thread's newest mail unread in eumail. With only threads picked: no Notifications / Archive / Delete (those are eumessages' own), More › "Open in eumail" for one. With today's eumail: "This eumail can't mark mail yet".
- Desktop: right click on a thread: "Mark read" / "Mark unread" with "Also in eumail" under it (greyed with "This eumail can't mark mail yet" on today's eumail).


### euhome (`euhome/`)

| Flow | Verdict |
|---|---|
| What a person sees | **works.** One page (`EuTopBar` "euhome"): each access as a section with what it lets eumeter do and what it reads, its state in the accent when on, a tonal "Turn on…/Allow…" while off and a plain link once on. Lock now / Power menu to try the first. |
| Notification dots and the bell | **works.** The section says presence only, unless eumeter's bell is on (eumeter › Settings › Notifications), then two weeks of content on this phone; "Listening. 3 apps have a notification right now." or "Allowed, but Android has not connected the listener yet — switch it off and on". euhome's own one notification ("7 came while you were in Work") asks its own permission only once the bell is in use. Every switch is eumeter's; a room's "only in the bell" is the consent (no second switch). Take-down waits 6 s and re-checks "always through". |
| Quick settings | **works**, one dead end **fixed.** Brightness (Modify system settings), Do not disturb (access), Bluetooth (Nearby devices) — each with its grant, and the line saying which switches no app may flip. **Fixed:** once Android had refused the Bluetooth question twice it stopped showing it, and "Allow…" did nothing at all; it now opens euhome's page in Android's settings. |
| Hosted widgets | **fixed (findability).** euhome hosts other apps' widgets for eumeter's home (Android 11+), but its page never said so — someone wondering where widgets come from, or why euhome is needed for them, found nothing. A section now says it, how one is added and that Android asks once per app. |
| Phone use | **works.** Usage access, said to keep nothing itself. |

Proposals (euhome):
- euhome is always dark (`EuFamily(dark = true)`) while the other family apps follow the phone; follow it?
- A list of the widgets euhome holds, with "release" for one left behind by a removed tile (bindings are released when eumeter deletes the tile; one lost in between stays bound).

Phone checks (euhome):
- Refuse Nearby devices twice, then "Allow…" → euhome's app info page opens.
- The new "Other apps' widgets" section reads right.

Proposals taken up (euhome, same day):
- **Done:** euhome follows the phone's light or dark (`isSystemInDarkTheme()` into eu-look's `EuFamily`, system bar icons to match). It was `EuFamily(dark = true)`.
- **Done:** under "Other apps' widgets", each widget euhome holds is listed (app · widget, "On eumeter's home now" when it is on show), with Release. Release asks first, then does exactly what eumeter's "delete" does when a tile goes: the surface is let go and the binding deleted (`Hosted.release`). A tile that still shows it then hears "This widget is no longer here" on its next look (within 20 s, or on coming back) and shows that.

Phone checks (these changes):
- Phone in light mode: euhome's page is light, with readable status bar icons. In dark mode it is dark.
- With a widget on eumeter's home: it is listed as "On eumeter's home now". Release → confirm → the tile says the widget is no longer here. Adding it again from eumeter's home works.

### eusync (`eusync/`, `eusync-desktop/`, `eusync-core/`)

| Flow | Verdict |
|---|---|
| First pairing / linking (Drive, a server) | **works, slightly confusing.** Phone: the welcome's three cards, then "Where does your record sync?" — Google Drive (eusync finds or makes the one `eumeter` folder, nothing to pick) or My own server; changing carrier clears the per-file state first, so the mirror can never delete. Desktop: the same wizard, its "Not sure?" pointing at the phone's "Your record" card. Its first two cards ("I already use eumeter", "My record is on another device") do the same thing (proposal). A server's address and secret are typed again on each device. |
| "Is my stuff synced?" at a glance | **fixed.** The phone's record card said "Last try · Wed 14:22 · failed: …" where 14:22 was the last *success* (the time is only written on success), and a weekday can't tell this week from last; the desktop room card had no time at all and kept the last good run's "2 down" after a failed full check while the tray showed an X. Now one shared line (`SyncNote.lastCarriedLine`, eusync-core, `LastCarriedLineTest`): "Last carried 12 min ago · 2 down, 1 up", or "failed: … · last carried 3 h ago" / "not carried yet" — phone record card, room rows and room screen, desktop room card (refreshed every 30 s). Tray icon and every status text still come from one state (`SyncManager.carry` → `trayStatusText`); offline rests as "Offline — waiting for a connection". |
| A conflict | **works.** Phone home shows "N to sort out" only when a person is needed, plus "Conflicts (n)" at the foot; desktop "Conflicts (n)" in amber and the room card says "see Conflicts below"; both count by the same rule. Journals and data.json copies resolve themselves. Text files get piece pickers (All of it / Only this device's / Only X's), others "Keep the one here / Keep X's". |
| Offline and back | **works.** Phone: a run asks Android what's wrong first and ends at once with "waiting for the network — <why>", then a network-gated catch-up at 1, 2, 4, 8, then at most 15 min (never WorkManager's own backoff); eumeter is told "carries itself when the network is back". Desktop: a probe first; a 20 s watcher asks for a quick sync when the connection returns or the laptop wakes. |
| Revoking a device | **works, honest about its limits.** Devices › Remove writes `revoked.json` (merged, never replaced, fails open); the removed device stops, says "this device was removed by X", and the phone offers "Remove it from this device" / "Keep it for now" — never deletes the record. Cooperative only; the dialog says to change the folder's real access too. |
| Sync history | **works; desktop fixed.** Runs grouped by surface, the record first; "when · device · how long" + a summary from the run's counts; a row opens the "Changes" digest in words (JournalDigest) and the files. **Fixed (desktop):** it listed raw paths only — each now named first ("recent changes", "the record", … via `ChangeSummary.describePath`, as the phone); failure rows were red (now neutral, as the phone); its run-cost line falsely said every file was compared. |
| Battery and data use | **works; one open question.** Phone: a 15-min quick pass and a 6-hourly pass, both needing a connection and not-low battery; the full walk only when `WalkSchedule` says one is due (about nightly); opening the app starts nothing; a run turns into a foreground "Syncing" notification only after 90 s; eusync's own other notification is "needs attention" (sign-in/consent trouble or 3 days without a sync). Desktop: a quick pass every N min (default 15) + the change watcher; **fixed** its Settings label, which said "Background full check every (minutes)" for what is the quick look ("Look for other devices' changes every (minutes)"). No Wi-Fi-only choice: the nightly walk and big uploads can use mobile data (proposal). |
| Never pushed on someone who doesn't use it | **fixed, several places.** Phone Settings said in error red that the record "doesn't travel yet" without eusync — now neutral: "…stays on this phone only, which is fully supported"; "Back up now" said "eusync called to carry" without eusync; the room settings dialog (phone and desktop) said "Sharing a room needs eusync — see Settings" and showed a "Share with eusync…" that did nothing — both now only where eusync is installed; the desktop's first-run "Open the eusync app…", "Open eusync" button and "Start eusync alongside eumeter" switch weren't gated, and its folder line said "install the eusync companion" (now affirms local-only). Already right: gear menus gated, "eusync is closed" nudges gated and neutral, the phone's eusync section at the bottom of Settings. |

Nothing in the merge engine, the home/ disk-migration code or the backup
code was changed. eusync-core and eusync-desktop: 257 tests, 0 failures;
`:eusync`, `:app`, `:desktop` compile.

Proposals (eusync):
- Desktop eumeter Settings has its eusync material near the top (Folder, Sync, Startup); the phone keeps it at the bottom. Move it to a bottom eusync section?
- The phone tutorial (TutorialScreen.kt 107–119) has a whole "Other devices & sharing — eusync" page saying all sync "goes through" eusync. Only with eusync installed, or reworded as optional?
- Still ungated eusync mentions: the legacy cloud-migration dialog (HomeScreen ~753) and record-move flow, "(no eusync)" labels in Manage › Rooms, eufiles views' "Back up with eusync" (ui-core ManagerUi, RecordParts, FolderLinkViews). Keep, gate or reword?
- Developer leftovers every person sees: the phone header "build <time>", "Drive sharing test" in the phone's foot links and Settings, and its file-id field in desktop Settings › Google Drive. Behind a debug switch?
- "Wi-Fi only for the nightly full check and large transfers" (quick passes stay on any network)?
- Desktop welcome: merge or tell apart "I already use eumeter" / "My record is on another device".
- Smaller: phone "Sync all rooms" also carries the record; desktop "record FAILED" in capitals; desktop Drive "Disconnect" acts on one tap without asking; after desktop "Sign in again" no sync starts by itself (noted 2026-09-05); a few direct status writes on the desktop (Main.kt ~1490, ~1502, ~2919) can read "Error — …" under an error icon.

Phone checks (eusync):
- Record card after a good carry: "Last carried N min ago · …"; in airplane mode a Quick sync keeps the last real carry's time ("failed: … · last carried …" or "waiting…"), never "Last try · <old time>". Room rows and room screen the same.
- eumeter Settings without eusync: neutral grey "eusync isn't installed: your record stays on this phone only, which is fully supported"; "Back up now" ends without "eusync called to carry"; room settings dialog shows no eusync line or Share button (with eusync: both, and Share opens eusync on the room).
- Desktop: the room card's time updates; a failed full check reads "failed: …"; history detail names files in words; eumeter shows nothing of eusync when `/opt/eusync` is absent.

Proposals taken up (eusync, never forced, same day):
- **Done:** the phone tutorial's "Other devices & sharing — eusync" page appears only when eusync is installed. Without it, the folder page doesn't mention eusync either.
- **Done:** the legacy cloud-migration prompt on eumeter's home appears only with eusync installed. The move hands the carrying to eusync, so without it the move would quietly end the person's cloud copy. Without eusync the prompt just waits; it is not dismissed. Its button is "Set it up", no longer "Set it up (recommended)". The record-move flow's last dialog says "open eusync" only when eusync is there; otherwise it ends with "Done".
- **Done:** Manage › Rooms says "Join a room from a folder…" / "Share to a folder…" and doesn't mention eusync's invite codes unless eusync is installed. With eusync installed, the "(no eusync)" labels stay: they tell the two mechanisms apart.
- **Done:** eufiles (phone and desktop, shared ui-core screens) offers "Back up with eusync" only with eusync installed (`FilesHost.eusyncHere`). A folder whose backup is already on keeps its switch, so it can be turned off. Without eusync, the folder strip, Settings, "What the marks mean" and eumeter-folder delete/refusal texts don't say eusync carries anything (`RecordParts.whyNot` / `rawDeleteWords` take `eusync`; tested).
- **Done:** developer leftovers are folded away. eusync phone: "build <time>" is no longer under the name, and "Drive sharing test" is no longer in the foot links. Both now sit in Settings › Checks › Diagnostics, a fold that starts closed (eu-look `EuFoldHeader`). eusync desktop: the Drive file-id test field moved to the foot of the Google Drive card, under a closed Diagnostics fold. eumeter's own "build <time>" line in its Settings was left to the agent reordering those screens (their diagnostics fold).
- **Done:** the desktop welcome's two same-doing cards are now one: "I already use eumeter — here or on another device". The carrier is picked next either way: a record already there flows down, one here goes up.
- **Done (phone):** Settings › Your record › "Full check on Wi-Fi only" (off by default). With it on and the phone on a metered network, no unattended walk runs: the nightly one, or a periodic escalation into one. The 6-hourly pass stays quick, and an escalation says "the full check waits for Wi-Fi". Quick passes still use any network. A hand-pressed Full check always runs. Gate: `Net.holdFullCheck`, read by `RoomSync.walkRetryOk` (every unattended walk passes through it) and the worker's walk-due test. The merge engine is unchanged. Big single transfers inside a quick pass are not held: that would need the engine. **Not on the desktop:** Linux gives no portable "metered" signal without NetworkManager, and the desktop mostly lives on Wi-Fi or a cable.

Phone checks (these changes):
- Without eusync installed: the tutorial (Settings › tour) has no eusync page. Manage › Rooms buttons have no "(no eusync)". eufiles shows no "Backup…" on a folder and no "Back up with eusync" in its Settings. A legacy cloud-folder record gets no home prompt.
- With eusync installed: all of the above as before.
- eusync: the header has no build line. The foot links have no "Drive sharing test". Settings › Checks › Diagnostics opens to both.
- eusync › Settings › "Full check on Wi-Fi only" on, on mobile data overnight: history shows quick passes only. On Wi-Fi the nightly check runs. Full check pressed by hand on mobile data runs.
- Desktop eusync, first run: one "I already use eumeter — here or on another device" card, then the wizard.

### Second pass: standing rules applied (2026-11-21)

Several proposals above were breaches of rules Jim had already set, so they
were fixed rather than left for him. What changed:

- **Widget chooser on the shared fold** (proposal 3). `FoldedGroups` learned
  "starts open" (`FoldGroup.startsOpen`); the widget chooser now uses it
  (Home starts open, the rest as its order says) and the shared search field.
  Its own fold code is gone. Home can now be folded by a tap, like any group.
- **Never A–Z** (proposal 4). Manage › Rooms orders rooms by where their doors
  stand (room inside room, then page, row, column; doorless last), through
  `roomsInDoorOrder`, now shared with the widget choosers. "Add past entry"
  groups metrics by place, in the routine picker's order (home page by page,
  then cabinets, then "No tile"; a room's metrics last, oldest first), through
  the shared `placedMetricGroups`. The desktop's "Add past entry" does the same
  with `DesktopRoutines.choices`.
- **Never A–Z on the desktop's rooms.** The desktop's Rooms tab listed room
  folders by name; it now lists them in door order too. The ordering moved
  into `:ui-core` (`ui/room/RoomDoorOrder.kt`, generic over how a platform
  names a room), and the phone's `roomsInDoorOrder` now only adapts its
  chooser models to it, so the two cannot drift. The desktop's edge is
  `store/RoomDoors.kt`: doors on the main home come from this device's layout
  (or the newest other one), doors inside a room from that room folder's own
  arrangement; nesting is the folder nesting the tab already shows. The note
  editor's "Add a window" picker listed rooms A–Z as well: same order now,
  each room under the room it is inside. Pinned by `RoomDoorOrderTest`.
  Swept and left as they are: the desktop's "No tile here" list (things with
  no tile have no place, so name is the only order, as on the phone),
  Manage › Metrics (A–Z on the phone too: a list, not a picker), the reminder
  manager, survey pickers, and the cabinet/drawer destination trees
  (`CabinetOps`, the phone's `FileNoteUseCase` row for row). Cabinets in
  door order would be the next step, on both platforms at once.
- **Add chooser** (proposal 2). The decided order is kept. The four rare
  entries (a file, spacer, refile, import a folder) sit behind one "More"
  (phone and desktop).
- **Settings** (proposal 7, in part). eusync is the last section on both
  platforms. The freeze log, alarm log and animation playground sit in one
  closed "Diagnostics" fold above it (phone). On the desktop the Sync section
  moved from the top to the bottom. **Skipped:** a settings search. Settings is
  a hand-built column with no list of entries to search, so a search is not
  cheap with what exists. The wider regrouping (launcher items under
  Appearance, the unheaded rows) is left for Jim.
- **Absence labels** (proposal 16). The log's per-metric "no entries" is gone
  (the ghosted 0 says it). Search's "Nothing opened here yet" heading is gone
  (the space stays empty). Honest empty states that say what to do were kept.
  The alarm tile's "no alarm set" (armed, but nothing will ring) was kept: it
  warns of something that will not happen.
- **Layout undo after Done** (proposals 5, 6). The chip keeps its ten seconds
  after Done on the phone, the desktop and `PagedTileGrid` (every family grid).
  A size changed in a tile's settings sheet offers "Undo resize". The desktop
  has no size in its tile settings, so nothing to add there.
- **Small fixes.** The theme switch reads "Dark theme" always (proposal 8).
  A repeating alarm or reminder shows "Next: Tue 25 Nov, 07:00" under its
  repeat, from the engine's own `AlarmSpec.nextAt` (proposal 10). A one-off on
  a moment already gone says "That time has passed today — set it for
  tomorrow?" (or "That day has passed…") with "Set it", which puts it back on
  the next time the clock reads it (proposal 12). The untitled note's bin asks
  first when there is text, as every other note's delete does; empty, it goes
  at once (phone and desktop; proposal 13). A widget whose metric or tile was
  deleted says so, and a tap opens the chooser for that widget; it says to hold
  it to remove it (proposal 14). The text and "Other…" value dialogs ghost Save
  while empty (proposal 15).
- **Pulse annotation sheet** keeps its typed text, the entry it is for and its
  open state through a rotation: the state moved into `PulseViewModel`.

Not touched (Jim's): where room captures go by default (proposal 1), routines
"Run now" (9), "Done" on an early "also" nudge (11).

Phone checks for this pass:

- Widget set-up: Home is open, the rest folded with counts; search opens matches.
- Manage › Rooms: rooms in the order their doors stand on home.
- Desktop Rooms tab and a note's "Add a window": rooms in the order their doors
  stand on home; a room inside a room comes right after it.
- Log › Add past entry: groups "Home · page 1", cabinets, "No tile", "In rooms".
- Add chooser: eleven entries and "More"; More shows the four others.
- Settings: Diagnostics fold above eusync; eusync is last.
- Arrange home, move a tile, tap Done: the undo chip stays and works.
- Tile settings sheet: change the size: "Undo resize" appears.
- Alarm editor: a weekly alarm shows "Next: …". A one-off with today's date
  and a past time shows the warning; "Set it" makes the day field read
  "Tomorrow".
- New untitled note with text: the bin asks. Empty: it goes at once.
- A metric widget, then delete its metric: the widget says so; tap: the
  chooser opens for it.
- Text tile: Save is ghosted until something is typed.
- Pulse: open the annotation sheet, type a note, rotate: the note is still there.

## Routines' Block apps: Jim's decisions built (2026-11-21, evening)

Jim: "keep settings open, emergency end with a wait, can have phone calls
or messages from certain contacts or things be exceptions to blocks …
including as groups". Built as `docs/ROUTINES.md` §8.2 and §8.6, compiled and
unit-tested, **not run on a phone**.

- **Settings is always open** in every mode (eu-common `ALWAYS_OPEN`, plus
  whatever answers Android's Settings on this phone). The step and euhome's
  page say so. A person can always switch euhome's App blocking off.
- **A firm block's emergency end waits**: 1, 5 or 15 minutes, chosen on the
  step under Firm ("Emergency end waits", default 1 min, named in the step's
  line only when not 1 min). A visible countdown on euhome's block screen, "Keep the block" to cancel. Leaving the screen
  cancels it too. Still recorded as `ended=emergency`. Gentle blocks are
  unchanged.
- **Let through**: the step's "Calls and messages" part, "As usual" by
  default or "Only from chosen people", with groups (the person's contact
  labels, starred, eumessages' always-through) and people in the family
  chooser. Calls from others are silenced (call screening), messages from
  others are held in the bell and said once when the block ends; chosen
  people ring as usual; a repeat caller within 15 minutes rings. euhome now
  asks for **Contacts** and the **call-screening role**, each on its page,
  only once the step turns this on.

### Phone checks needed (Jim): Block apps decisions

- A firm "All but essentials" block: open Android's Settings — it opens.
  Accessibility › euhome · App blocking can be switched off there.
- Firm step: "Emergency end waits" shows 1 min / 5 min / 15 min chips (only
  for Firm). Pick 5 min: the step's line ends "…, emergency end after 5 min";
  at 1 min the line doesn't mention it.
- Firm block screen: "Emergency: end this block" counts down from 60 s (or
  5:00 / 15:00 as chosen).
  "Keep the block" stops it; going Home stops it. Let it reach 0: the app
  opens again, and the block-use row says `ended=emergency`.
- A Block apps step: "Calls and messages" reads "As usual". Switch to "Only
  from chosen people": the note names what euhome still needs. "Set up in
  euhome" opens euhome's "Let people through a block" section.
- On euhome's page: Contacts asks Android's question once. Say no, press
  again: euhome's app page opens instead (no second question). Call
  screening asks once, then opens Default apps. Do not disturb access and
  notification access show their state.
- "Choose people and groups…": your contact labels are listed with counts,
  then Starred, then (with eumessages) "Always through in eumessages", then
  people. Select all / Deselect all and search work. Tick only Family: the
  step reads "…, lets Family through".
- Run the routine. A "Blocking apps" do-not-disturb rule comes on (shade).
  Someone in Family calls: it rings. Someone else calls: it shows, does not
  ring, and is in missed calls. They call again within 15 min: it rings.
- During the block: a WhatsApp/Signal/SMS from Family sounds (euhome's copy
  is beside the original, tapping opens the chat, and it goes when the
  original is read). One from anyone else is silent and leaves the shade
  after a few seconds.
- An alarm set inside the block rings.
- At the block's end (on time, and also with an emergency end): do-not-disturb
  goes off by itself, and one notification says "N messages came during
  “…”". A tap opens eumeter's bell with them.
- A block with "As usual": nothing about calls, messages or do-not-disturb
  changes.

## eumaps — Jim's notes from the phone (2026-11-21, evening)

Five notes from using it, plus a walk through it as a regular user (find food
nearby, open a place, get there, switch the way of going, go back). Commits
51ea1d4, 3879ece, 0f99011, 5ce8aa9, 38aa55d. Decisions: `eumaps/docs/DECISIONS.md`
(the four 2026-11-21 sections at the end).

1. **Google Maps opened the wrong place** ("Killimanjaro" opened the mountain).
   A name went to Google's undocumented "search here" link, and a famous
   namesake beat the map's position. Now a name is only sent together with its
   full address (street, number, postcode or town); otherwise Google Maps gets
   the exact coordinates as a pin. With Google's own id, that very place.
   Directions were already coordinates. Share, "Check reviews" and "Exact spot
   as a pin" use the same forms; "Other map apps" is the phone's chooser with a
   `geo:` point and the name as its label.
2. **Dots overlapping where it is dense.** Dots are smaller zoomed out (55% at
   zoom 12, 85% at 15, full size from 17) and a further 40% smaller where six or
   more places stand within 40 m. The finger's target is unchanged.
3. **What open/closed/unknown means was stated nowhere.** The legend (ⓘ on the
   map, and the order's words under the list's header) now opens with a key:
   each kind of dot drawn as the map draws it, with its meaning in words (Open
   now, Closed now, Hours unknown, Food shop, its card is open, known only from
   Google; with a search the first 10, further down, likely). Rows and the card
   say "hours unknown" where nobody knows. The colours are unchanged.
4. **The order of the list wasn't coherent.** One rule, "Recommended": what you
   searched (places a tag states it of before those only their name suggests),
   then open now, hours unknown, closed, then nearest. "Nearest" beside it. The
   order is said under the header ("Open now first, then nearest", "Surest
   match, then open now, then nearest", "Nearest first").
5. **The same button twice with a route open.** The way drawn is now offered
   once: the strip's Route (pressed; a tap clears it) and the map's pill.
   "Getting there" lists only the other ways ("Or 🚲 4 min"), all as plain text
   buttons, with no extra "Clear route" (transit too).

Also: confirmations of acts (saved, copied, minutes from here, compare, clear
recent, timetables, a learned word) are the family's chip at the bottom, with
Undo where it can be undone. The map's status line keeps only what the app is
doing. Small things found on the walk: the lit "Nearest" pill without a search
while the list was actually sorted another way, and the card's strip hiding an
unknown state (both fixed). Two noticed and left alone: the card's line gives
the straight-line distance while a drawn route gives the walked one, and
"Check reviews for …" opens a pin when there is no full address (then the place
is the one under the pin).

### Phone checks needed (Jim): eumaps

- Open a place with no full address in OSM (e.g. a kiosk, or Killimanjaro if it
  has none), tap Google Maps: a pin on its exact spot, never a namesake
  elsewhere. A place with street, number and town: its card in Google Maps.
  More › Elsewhere says which it will be.
- Directions in Google Maps (Walk / Bike / Transit under Getting there): the
  destination is the spot. Share the place: the link in the text opens the same
  spot. In the app, "Other map apps": the chooser, with your other map apps.
- Zoom out over a dense centre (zoom 12–14): dots smaller, not piled up; zoom in
  to 17+: full size. Tapping a small dot still opens the right place.
- Tap ⓘ on the map: the key first (open now, closed now, hours unknown…), then
  the sentences. List rows and the card say "hours unknown" where there are no
  hours.
- The list header: "Recommended | Nearest", and the line under it says the order
  ("Open now first, then nearest"; with a search "Surest match, then open now,
  then nearest"). Search "pizza": open pizzerias nearest first, closed ones after.
- Open a place, tap Route: the strip shows "🚶 N min" pressed; More: Getting there
  shows only "Or 🚲 …" (and Transit where there is a timetable), no second walk
  button, no "Clear route". The strip's button again (or the pill's ×) clears it.
- Save a place: a chip at the bottom, "Saved on this device… | Undo"; Undo takes
  it off. Copy coordinates: a chip, no Undo. Minutes from here: a chip with Undo
  that goes back to where the minutes were measured from.

## Chips, family-wide (2026-11-21)

Every word after an act is now eumeter's chip (the one a recorded metric
raises): a rounded pill, the words, an Undo or other way back after a thin
line, swiped sideways to go. docs/FAMILY_UI.md §14 has the list.

Phone:
- eumeter: record a metric. The chip is as before (name ✎ Edit | Undo).
- eumeter home, edit mode: move, resize, merge, remove a tile. The undo
  chip (layout undo, "Undo merge" under the drawer, "Undo remove") is now
  the same pill as the recorded chip; a tap undoes, a swipe sends it away.
  On a 1×1 tile its words stay readable (cut short with … at most).
- eumeter, a pulse capture: the "Logged…" / "Discarded" chip, same pill.
- eumeter, a note's Move to… / File in… / Add a window, a cabinet file
  that can't be deleted or opened, long-press a colour in the Log: the word
  comes up in the chip stack at the bottom, not as a grey system toast.
- eumeter, a note merged with another device's edits: "Merged with another
  device's edits · both kept in history" is a chip above the text; a tap
  puts it away.
- eumeter, reminder manager: check a reminder. "Done · … | Undo" is a chip;
  Undo brings it back.
- eufiles: copy, move or delete something. "Moved 3 items | Undo" is a chip
  at the bottom; Undo works. Linking a folder: "Linked …" chip.
- euview: open a video you watched before. "Picked up at 12:30 | Start
  over" is a chip; Start over goes to 0. Save a copy / save annotations /
  print with no print service: the word is a chip at the bottom.
- eulock: copy a password. "Copied. eulock clears it…" is a chip at the
  bottom; a long refusal wraps onto a few lines and its words can be
  selected; a swipe puts it away. Same in the autofill window.

Desktop:
- eumeter: the edit-grid undos and the layout undo are the same pill as on
  the phone. A note merged by itself while you were away shows the chip
  "Merged with X's edits · both kept in history".
- eufiles desktop: the same chips as the phone.
- eulock desktop: notices are the chip, bottom centre.
