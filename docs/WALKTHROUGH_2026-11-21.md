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
- Desktop clears every copy after the time, plain ones too (a username); harmless, but differs from the phone.

### eufiles (`eufiles/`, `eufiles-desktop/`)

| Flow | Verdict |
|---|---|
| Browse | **works.** Home: the phone's usual places, linked folders, eumeter's; crumbs, one Back = one step, tabs on the desktop. |
| Open / Open with (system chooser, never forced) | **fixed.** The phone opened every file in euview whenever euview was installed, ahead of the person's default app — against "never force family apps". Open now goes to the person's default (or Android's chooser where none is set), euview being one of the offers; also for a file inside an archive and a note's readable copy. "Open with…" is Android's chooser. On the desktop "Open with…" only ran xdg-open, the same as Open: it is no longer offered there (the folders-manager sheet says "Open") — `FilesHost.canOpenWith`. |
| Share | **works.** ⋮ › Share (one or several, Android's share sheet); not on the desktop (nothing to share to). |
| Rename, move | **works.** ⋮ › Rename; Cut/Copy + Paste, or the manager's "Move to…"; a move or copy has Undo. |
| Delete with undo or confirm | **works.** Always asked first, saying where it goes ("eufiles' trash — 30 days" or "for good" for a picker folder); then an Undo bar where a trash holds it; eumeter's things are never deleted as files (eumeter is asked). |
| Search | **works.** The magnifier on any folder: this folder, or "Subfolders"; on home "Find a file" across every known folder and device. |
| Grid / list | **works.** The icon at the end of the sort strip, per folder; the gear on home sets the default. |
| eumeter's record view | **works (by reading).** Connect once ("Connect eumeter's folder?"), then cabinets and rooms read-only, notes as readable copies with "Edit in eumeter". |

Proposals (eufiles):
- A real "Open with…" on the desktop (the apps `gio mime` lists for the type, in a picker).

### Phone checks needed (Jim) — these four apps

1. euclock alone: start a 1-minute preset timer on a fresh install — the notification ask comes; lock the phone; the ring shows over the lock screen with Off.
2. euclock with eumeter: the Alarms list shows nothing marked "Still euclock's own" in normal use; if one shows, its switch turns it off.
3. euclock: Stopwatch tab empty text reads well on a small screen.
4. euweather: airplane mode, pull down — the bar says "Couldn't update: no connection · from …".
5. eulock: new login › Generate › Use › the copy icon in the field — the notice says it will be cleared, and it is; Back with typed text asks first; on "Check your paper", Back shows the same 24 words.
6. eufiles: with euview installed, tap a PDF — Android's default (or its chooser) opens it, not euview by force; ⋮ › Open with… shows the chooser.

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
