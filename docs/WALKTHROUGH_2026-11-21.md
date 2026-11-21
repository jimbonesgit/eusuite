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
