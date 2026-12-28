# CLAUDE.md — the eu family

This repo holds the whole **eu family** of apps, not just eumeter. When
Jim names an app, find it here first. Names are always lowercase.

| App | What it is | Where | Kind |
|---|---|---|---|
| **eumeter** | The main app ("know thyself"). No internet, ever. | `app/` (phone), `desktop/`, shared `ui-core/`, `core-sync/` | Gradle modules |
| **eusync** | The only app that syncs eumeter's record over a network. | `eusync/` (phone), `eusync-desktop/`, `eusync-core/` | Gradle modules |
| **euhome** | Home-screen accesses for eumeter. It carried the name eulock until 2026-10-29 and its app id is still `com.eumeter.eulock`: every `com.eumeter.eulock` in the repo is euhome's and must never be changed. Nothing to do with eusafe. On the desktop, euhome is the family's neutral window (docs/SHARED_TABS.md §13): every app, its windows and tabs; any app's tab can be brought into its strip. | `euhome/` (phone), `euhome-desktop/` | Gradle modules |
| **eumaps** | Food-finder map. Has its own `eumaps/CLAUDE.md`. | `eumaps/` (web), `eumaps/android/` | Web app + Gradle module |
| **euview** | File viewer. | `euview/` | Gradle module |
| **eufiles** | File manager. | `eufiles/` | Gradle module |
| **euweather** | Weather read as one graph, every claim with its figures and source (Open-Meteo; no account). The desktop draws the phone's own screens: `core/` and `shared/` (every screen, the store) are compiled by both; what differs is injected through `shared/Host.kt`. See `euweather/README.md`. | `euweather/` (phone), `euweather-desktop/` | Gradle modules |
| **eumessages** | Chats and texts in one inbox: notifications from every app, plus its own clients (SMS as default SMS app, Signal as a linked device; Telegram/Matrix planned). Has internet (Jim, 2026-11-20). Mail is eumail's, shown here through the seam as the person chooses. WhatsApp stays notification/Web-based. Plan: `docs/EUMESSAGES_CLIENTS.md`. | `eumessages/` (phone), `eumessages-desktop/` (reads the desktop notification bus; same store layout) | Gradle modules |
| **eubrowser** | Web browser = Firefox + a thin layer of ours. **Read `eubrowser/CLAUDE.md` before touching it** — it is NOT a Gradle module and Firefox's source lives outside this repo. | `eubrowser/` | Scripts + layer |
| **eumail** | Mail = Thunderbird for Android + a thin layer of ours (family look, the family seam). **Read `eumail/CLAUDE.md` before touching it** — NOT a Gradle module; Thunderbird's source lives outside this repo. Plan: `docs/EUMAIL.md`. Mark: M12 (Jim, 2026-11-20). | `eumail/` | Scripts + layer |
| **eutime** | (was euclock; Android id, namespace and Kotlin package still `com.eumeter.euclock`) The family's home for time: clock and world clocks, every alarm/timer/reminder in one list with the day strip, timers, stopwatches with laps, its own data page. With eumeter installed it shows and edits eumeter's alarms/timers/reminders through the seam and eumeter's engine rings; alone it rings with its own plain engine ("basics alone, richer together", docs/INTEGRATION.md §10.1). Mark C2. Plan + status: `docs/EUTIME.md`. | `eutime/` (phone; `core/` and `shared/` are also compiled by the desktop), `eutime-desktop/` | Gradle modules |
| **eusafe** | (was eulock; Android id `com.eumeter.keys`) The family's security home, security in general and not only passwords: a vault of logins / one-time codes / notes, usable at once with a PIN, passphrase or fingerprint, with a 24-word recovery phrase behind it; sealed backups of the family's apps. Standalone but for those backups and eubrowser's filling. NO INTERNET, ever: its known-breach check (off until switched on; docs/EUSAFE.md §14.9) is asked through eubrowser on the desktop and eusync on the phone, which fetch `https://api.pwnedpasswords.com/range/<5 hex>` and nothing else; no test or script may contact that service. Names it wrote before the rename stay: the vault folder `eulock/`, `*.eulock` files, `eusuite/eulock`. Plan + status: `docs/EUSAFE.md`. | `eusafe-core/` (+ `recovery/Recover.java`), `eusafe/` (phone), `eusafe-desktop/`, shared screens `eusafe-ui/` | Gradle modules |
| **euoffice** | Full office editing (documents, sheets, slides) = Collabora Office + a thin layer of ours, phone AND Linux desktop from one monorepo. **Read `euoffice/CLAUDE.md` before touching it** — NOT a Gradle module; Collabora's source lives outside this repo. Internet allowed, never required. One editor in the family (Jim, 2026-12-13): where euoffice is installed, euview's Edit on an office file hands the file to euoffice (`FilePlatform.editInOffice`) and euview's own light editing is not offered; alone, euview keeps it. Microsoft formats and compatibility first; Zotero from the person's own Zotero on the desktop; UI in English, French, Japanese, German. Plan: `docs/EUOFFICE.md`. Mark: E13r (Jim, 2026-12-27: a paperclip launched up, its dots a trail behind; was E3). | `euoffice/` | Scripts + layer |
| **eubooks** | Reader for the person's own books (EPUB first; MOBI/AZW3, TXT/FB2, PDF later) that brings a Kindle life over: the Kindle apps' Export notebook and the e-reader's My Clippings.txt, matched to the person's own copies, with every highlight placed in the text or kept as unplaced. Our own Compose engine, shared by phone and desktop, so the default page curl follows the finger. Mark B3n2 (Jim, 2026-12-27: a flat upright page with six dots, the cover opening as a parallelogram; was B3a). Plan + status: `docs/EUBOOKS.md`. | `eubooks/` (phone; `shared/` also compiled by the desktop), `eubooks-desktop/`, `eubooks-core/` | Gradle modules |
| **eutube** | Video = SmartTube + a thin layer of ours: SmartTube's TV interface in the family's tones, plus a touch interface of our own for phones (browse, play, search, the phone as a TV's remote, the person's own sources beside YouTube). Has internet. On the desktop it is a window on YouTube's ordinary page in eubrowser's engine (`eutube/desktop/`, eutube/docs/desktop.md), and with `--tv` a screen for the phone's remote (eutube/docs/remote.md §20). **Read `eutube/CLAUDE.md` before touching it** — NOT a Gradle module; SmartTube's source lives outside this repo (`../eutube-smarttube/`). Mark: T7 (Jim, 2026-12-04). Plan + status: `docs/EUTUBE.md`. | `eutube/` | Scripts + layer |
| **eustudio** | Making music from nothing: hum to notes, tap to rhythm, microphone and MIDI in, three instruments and an engine of our own, a project of plain files that a helper outside the window may edit while the window follows. No network. Phone app since 2026-12-09 (Jim: "of course would be cool yes"): the same studio (`eustudio/…/studio/`, compiled by the desktop too, the differences behind `studio/Host.kt`) under touch screens of its own (`eustudio/…/phone/`); its one permission is the microphone, asked at the first Record. Not eumusic (which only controls what other apps play). Mark: S6 (Jim, 2026-12-04). Plan + status: `docs/EUSTUDIO.md`. | `eustudio-core/`, `eustudio-desktop/`, `eustudio/` (phone) | Gradle modules |
| **eumusic** | Every player on the phone in one place, and the gate between them: a tile per app that plays (through Android's own media controls, never a service's interface), starting one pauses the others, a widget with the same buttons. Plays nothing itself, no internet, no permission; notification access is its one access. Phone only so far. Mark: U1 stands in until Jim picks from `docs/marks/eumusic-candidates.png`. Plan + status: `docs/EUMUSIC.md`. | `eumusic/` | Gradle module |
| **euinstaller** | Gets the family's apps and keeps them up to date from the public releases (jimbonesgit/eusuite), a new app and not eusync: an installer holds install power, eusync the record and cloud sign-in (Jim, 2026-12-18). Reads one signed list (`eu-index.json`, `scripts/release/make-index.py`, key `eu-index-key.pem` never in git), installs only files it names, family-signed. Every phone APK is signed by `scripts/release/family-sign.sh` (release key + v3 rotation from the debug key, `scripts/release/eu-signing.lineage`), by install-phone.sh and publish-release.sh alike. Runs on a TV too (eutube and itself; 2026-12-19). **It is the family's store (2026-12-20): every app has a page with pictures, features, every way to customise it, what it cannot do and what is new, in `store/apps/<app>.json` (`store/README.md`). An app, or a change a person would notice, is not done until its page says so.** Computer: a window (`euinstaller-desktop/`) over `eu-apply-updates fetch` + `eu-updates-fetch.timer`, as a deb for public users; `get <app…>\|all` puts on new ones, eubrowser/eumail/eutube/eushell included (`make-layer-debs.sh`). Debug builds only (`src/debug`) may read a test list from 10.0.2.2. Mark: I2e (Jim, 2026-12-18: I2 with "just a light curve from the vertical"; `docs/marks/euinstaller-candidates-3.png`). Plan + status: `docs/EUINSTALLER.md`. | `euinstaller/` (phone; `core/` and `shared/` also compiled by the desktop), `euinstaller-desktop/`, `scripts/desktop-updates/` (the computer's helper), `store/` (every app's page) | Gradle modules + scripts |
| **eureferences** | References put right by rule, no AI inside: reads citations and reference lists, matches them both ways, resolves a loose reference against a library (BibTeX, CSL-JSON, RIS, Zotero), writes the styles, proposes corrections, and keeps a Word document's citations live as Zotero's own fields. A desktop window of its own since 2026-12-16: the library (a plain CSL-JSON file), bring in from Zotero, a file or text, and a document's citations. A phone app since 2026-12-20, drawing the same screens (`shared/`, compiled by both); no internet, no permission, the library comes in as a file there. Never contacts a public service while developing; Zotero is only ever read. Mark: R14 (Jim, 2026-12-04). Plan + status: `docs/EUREFERENCES.md`. | `eureferences/` (phone; `shared/` also compiled by the desktop), `eureferences-core/`, `eureferences-desktop/`; the Word and Google Docs add-ons in `eureferences/addins/` (the core compiled to JavaScript by `build.sh`) | Gradle modules + add-ons |
| **eukeyboard** | The family's phone keyboard = HeliBoard + a thin layer of ours: swipe typing by an open engine (no closed library, ever), English and French dictionaries inside, the person's learnt words as plain files they own (keep a word for good with one press on the +, forget one, a page of all of them) that eusync may carry through the family door. NO internet permission, ever, checked in the built APK. **Read `eukeyboard/CLAUDE.md` before touching it**: NOT a Gradle module; HeliBoard's source lives outside this repo (`../eukeyboard-heliboard/`). Japanese since 2026-12-22, by Mozc inside the app (rōmaji on QWERTY and 12 keys with flicks; what it learns stays on the phone); never tried on a real phone yet. Mark: Q1 (Jim, 2026-12-22). Plan + status: `docs/EUKEYBOARD.md`. | `eukeyboard/` | Scripts + layer |
| **eucalendar** | The family's calendar: your own events, calendar files (.ics) exported from Google Calendar, Outlook or any other service, and (phone) the calendars other apps already keep on the phone, each a calendar with a dot and a switch in one shared space. NO internet (v1): nothing is fetched; a newer export updates by UID. With eumeter it shows eumeter's alarms and reminders on their days (read, opened in their home) and lends its days to the calendar that drops down from eumeter's greeting (eu-common `FamilyCalendar`, ui-core `GlanceEvents`). The desktop draws the phone's screens: `core/` (the .ics reader and writer, repeats, the files) and `shared/` (every screen, the store) are compiled by both; what differs is injected through `shared/Host.kt`. Mark: K2 (Jim, 2026-12-09). No internet and no exact-alarm permission, by his word the same day: it coordinates with the other apps. It shows no notification of its own (Jim, 2026-12-14: "remove"): an event's reminder stays in the event and its file, and is handed to eumeter from the event's page. Plan + status: `docs/EUCALENDAR.md`. | `eucalendar/` (phone), `eucalendar-desktop/` | Gradle modules |

Shared by the family (docs/INTEGRATION_BUILD.md): **`eu-common`** (plain
Kotlin: safe write, CSV, `eu://` links, the app list, use rows, room
context), **`eu-look`** (the family look, compiled as source, package
`com.eumeter.look`), **`eu-seam`** (phone: `FAMILY_SEAM`, one provider per
app `com.eumeter.<name>.family`, the client), **`eu-desk`** (desktop: the
family socket `$XDG_RUNTIME_DIR/eu/<app>.sock`, windows, paths). Reach for
these before writing another copy; `eu-widget-kit` is the phone widget face.
The desktop apps stand on one Java, packed at install (`eu-runtime/`, `scripts/desktop-runtime/`, docs/SHARED_RUNTIME.md).

## Leave nothing running (every agent, every time)

Jim, 2026-12-15: memory-heavy programs left running by agents that say they
are done, "even after log out log in", are "awful" and "happening too
frequently". Using memory while working is fine. Leaving it used is not.

1. **Gradle only through `scripts/gb <tasks>`.** Never `./gradlew`, never a
   Gradle or Kotlin daemon.
2. **Everything else that stays or grows goes through `scripts/eu-run`**: other
   builds (`scripts/eu-run --heavy --mem 10G --hours 8 euoffice -- euoffice/desktop/build.sh`),
   the emulator, headless browsers, Xvfb, soffice, servers, an app started to
   test it. It ends all of it, daemons too, when the command ends, is stopped or
   killed, or the session goes away. Never `nohup`, `disown`, a bare `&` or
   `setsid` for something that will outlive the command.
3. **One heavy job at a time**, and none while Jim runs an install script
   (`--heavy` and `gb` wait for both by themselves). `free -m` first.
   Small work (one module's compile, a few test classes, in a worktree of its
   own, 5G at most) goes beside it in the light lane: `scripts/eu-run --light`
   or `EU_GB_LIGHT=1 scripts/gb …`. It gives way when memory runs short; never
   judge a speed test there. An emulator walk proves the network gone with
   `scripts/emu-offline.sh` and nothing of its own.
4. **Before you say "done", run `scripts/eu-left`.** It must say "nothing left
   running", or name only jobs you say are still working. End what you started,
   by its pid or unit; what you cannot tie to your own work you report, never
   stop. Delete what you left on disk too: worktrees, `/tmp` folders, dumps.
5. **Say it in the report**: the last line of a finished piece of work, and of a
   helper's report to its lead, states what `eu-left` answered. A helper given
   work here is told these five points in its brief, and its lead runs `eu-left`
   again after it reports.

**A test never sees the real home** (docs/TESTS.md): every Gradle test runs
with a home, XDG folders and socket folder of its own and no display or session
bus (root `build.gradle.kts`; `EuTestHomeGuardTest` fails a module otherwise); a
real-world file a test needs is made up and committed as a test resource; a
script test points HOME and the XDG folders at a `mktemp` folder before it starts
anything; a test that starts eubrowser's engine starts it through
`own_home.start_engine`, so nothing leaves the machine
(`eubrowser/desktop/tests/check_closed.py`); a probe on the real session, screen
or microphone runs only when asked for by name.

Installing: `install-phone.sh` and `install-desktop.sh` at the repo root
install the whole family, or only the apps named (`./install-phone.sh
euweather`, `./install-desktop.sh eufiles eusafe`). Neither relaunches
anything: apps are started from the menu or tray.
Both end, however they end, with one line per app (installed and checked / NOT INSTALLED and
why / NOT YET, waits for the app to be closed) and exit 1 if any app is not on
(`scripts/eu-build-report.sh`; Jim, 2026-12-07: a build that hung had left them
installing nothing, silently, for days). One app's build failing no longer stops the
others. Keep that report the last thing printed; never add a step that can end
either script without it.

Renamed 2026-11-22 (Jim): **eulock → eusafe**, **euclock → eutime**. Old
names still read: `EuApps.FORMER_NAMES` (eu-common) is the one alias table
(`eu://euclock/…` links, routines, consents), the install scripts take the
old words, and the desktop apps take over `~/.config/<old>` and
`~/.local/share/<old>` at first start (eu-desk `OldHome`). Android ids and
anything already written to disk keep the old words on purpose; see the
comments at each `applicationId` and in `EuApps.kt` before "fixing" one.

A folder with its own `CLAUDE.md` (eumaps, eubrowser, eumail, euoffice, eutube, eukeyboard) is governed by that
file. Marks for every app are built from the same parts (the dial's dots,
LogoOrange → LogoAmber on `#0D0A08`); a new app's mark is chosen by Jim
from candidate sheets shown beside the existing family.
