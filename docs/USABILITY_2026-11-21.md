# Usability pass, 2026-11-21: what a stranger hits

Jim: "imagine being a user with the stated use cases and finding where
things they need are not findable or disappear on them or just completely
don't work."

This is a ranked work list for whoever is editing the code. It is a second,
harsher pass than `docs/WALKTHROUGH_2026-11-21.md`: that one asked "does the
flow exist"; this one asked "would someone who has never seen the app, coming
from the corporate equivalent, get there without being told". Findings the
walkthrough already fixed are not repeated.

## How to read it

- **Everything here is from reading code.** Nothing was run on a phone or a
  desktop. No build, no test, no network.
- Each item has a status:
  - **[checked]** the cited code was re-read a second time and does what the
    item says.
  - **[read]** one careful reading; line numbers given. Re-read before
    changing.
  - **[device]** depends on layout, timing or Android's own behaviour; needs
    Jim's eyes on hardware before or after the fix.
  - **[upstream]** depends on source that is not in this repo.
- **Line numbers drift.** Several of these files were being edited while they
  were read (`eumaps/web/src/main.js`, `euclock/…/shared/*`, eufiles, eumail,
  euhome). Find the code by the names quoted, not only the number.
- **euclock was mid-rewrite.** `shared/` was becoming tile grids while
  `euclock/src/main/kotlin/com/eumeter/euclock/App.kt:126,160-161` still called
  the old `TimersTab` / `HistoryPage` / `WatchesPage` signatures. The euclock
  items are written against the new `shared/` design.
- Severity: **blocker** = can't be done, or loses data or a message;
  **major** = can be done only if told how; **minor** = friction.
- Items are numbered `U1…` in the order they should be done. Later sections
  are grouped by app, worst first inside each.

---

## Part 1. The six recurring faults

These recur in every app. Fixing instances one by one will not hold unless the
rule is applied to new work too. Each is written as a rule and a check.

### F1. Silent failure

A thing that did not happen must say so, where the person is looking, until
they have seen it.

- Seen in: unsent messages drawn as sent (eumessages), failed file operations
  whose message is erased (eufiles), confirmations sent to a hidden element
  (eumaps), a dead blocking service shown as "Switched on" (euhome), layer
  errors that go to the console or stderr (eubrowser, eumail), a missing
  ring permission mentioned once (euclock).
- Check for any change: for every `runCatching`, `catch`, `?: return` and
  `getOrNull` on a path the person started, name the sentence they will see.
  If there is none, that is a bug.
- A notification is not a place to report failure: it is invisible when
  notifications are refused, which is exactly when things fail.

### F2. Work lost on leaving

Anything typed or half-done survives Back, rotation, a switch to another app,
and the system ending the process.

- Seen in: euview's editor, PDF annotations and office edits; euclock's
  half-entered alarm; eufiles' place, selection, pending copy and undo;
  eumessages' "failed" line; euweather's overlay state.
- The model already exists: eulock's parked draft ("What you hadn't saved is
  back. Save to keep it."). Copy that shape.
- Check: with a draft on screen, (a) Back, (b) rotate, (c) Home and return
  after the process is killed. Each must either keep the work or ask.

### F3. The plain answer under the clever one

The first screen answers the question a stranger opened the app to ask, in two
seconds, in plain figures. The depth sits under it, not instead of it.

- Seen in: today's high and low below the graph (euweather); call, website
  and save under "More" (eumaps); nine taps to a 7:00 alarm (euclock); codes
  only inside an entry (eulock).
- Check: write the app's top five questions; each must be answered or
  startable from the first screen without scrolling.
- This does not remove the depth. It follows `feedback_sleek_until_asked`:
  plain case plain, complexity behind one "More".

### F4. First run demands instead of delivering

The first minute shows the app doing its job. Setup is offered as steps the
person can see and defer, never as a wall before any use.

- Seen in: 24 words before one login (eulock), the whole world and "Zoom in
  to search" (eumaps), an empty inbox with no next step (eumessages), a page
  of prose (euhome), "No messages yet. Listening…" (eumessages desktop).
- Check: fresh install, every permission refused. Is there one obvious next
  action on screen, and can the app do something useful before any setup?

### F5. Actions hidden behind long-press and unlabelled icons

Every action has a visible door. A long press or a swipe may be a shortcut,
never the only way. An icon without a word needs to be one of the handful
everyone knows (search, back, share, bin, gear).

- Seen in: every app. eufiles rows without ⋮, eumessages row actions and four
  unlabelled bubble icons, euview's seven PDF icons and "go to page" as a tap
  on the page count, euclock's alarm switch as an icon, euweather's radar.
- `docs/FAMILY_UI.md` §11 already asks for a ⋮ on every row.

### F6. The system can't reach the apps

Other apps, the launcher, the desktop search and the voice assistant must be
able to hand work to the family. An app only reachable by its own icon is not
a replacement for the one the system knows.

- Seen in: no alarm or timer intents, no navigation scheme, no desktop
  keywords, no launcher shortcuts, a half-working file picker, and no
  published builds at all for eubrowser, eumail and euoffice.

---

## Part 2. Do first: small and trust-breaking

Each of these is a few lines to a few dozen, and each one either loses
something or lies about what happened. Do them before any redesign.

### U1. eumessages: messages arrive silently if a thread was left open [checked]

- **Scenario:** read Mum's texts, press Home, pocket the phone. Her next text
  makes no sound and shows no unread count.
- **Why:** `store.openConv` is set when a thread is shown and cleared only on
  dispose (`eumessages/src/main/kotlin/com/eumeter/eumessages/MainActivity.kt:953`).
  Nothing reacts to the app going to the background (no onPause/onStop/
  lifecycle observer in the app except `SmsSettings.kt:41`). A message for
  the "open" conversation returns `fresh = 0` (`Store.kt:441,449`), so no
  notification is posted (`Sms.kt:151`, `signal/SignalLink.kt:250`).
- **Worst when:** eumessages is the SMS app or the linked Signal device,
  because then it is the only notifier.
- **Desktop:** the same with the window hidden, and it also marks each new
  message read (`eumessages-desktop/src/main/kotlin/com/eumeter/eumessages/desktop/Main.kt:742-745`).
- **Fix:** a conversation counts as open only while its screen is resumed and
  the window is in front. Clear `openConv` on ON_STOP and set it again on
  ON_START; on desktop tie it to window focus/visibility.

### U2. eumessages: imported texts have a dead Send [checked]

- **Scenario:** "Bring in the texts already on this phone" without making
  eumessages the SMS app (or after giving the role back). Type a reply, press
  Send: nothing happens.
- **Why:** imports are filed under the made-up package `"sms"` (`Sms.kt:44,127`).
  `canSend` needs the role (`OwnRoutes.kt:30`). The composer says "Write here,
  send in Text messages", but `handOff` does `setPackage("sms")`, which fails
  inside `runCatching` (`InboxService.kt:459-468`; called at `MainActivity.kt:1125`).
- **Also:** new texts then arrive under the real SMS app's package, so one
  person becomes two conversations.
- **Fix:** for `Sms.PKG` without the role, hand off with `ACTION_SENDTO`
  `smsto:<number>` and `sms_body` to the system's SMS app. Merge
  conversations by number. When no route can send, say so in the composer
  instead of offering Send.

### U3. eufiles: a failed operation says nothing [checked]

- **Scenario:** a copy fails because the disk is full, or a rename hits a
  taken name. The screen shows the old listing and no message.
- **Why:** `operate` sets `problem` on failure, then calls `refreshNow()`
  (`eufiles/src/main/kotlin/com/eumeter/eufiles/Library.kt:369-376`), whose
  first line is `problem = null` (`Library.kt:70`).
- **Also:** a multi-item paste stops at the first failure
  (`EufilesActivity.kt:416`) just as silently.
- **Fix:** keep the operation's problem across the refresh (clear it at the
  start of `operate`, not in `refreshNow`). The bar stays until dismissed and
  says how many of N were done: "Copied 3 of 12. Stopped: no space left."

### U4. eufiles: Undo after "New folder" can delete an existing folder [checked]

- **Scenario:** make a folder named "Photos" where one already exists; the
  chip says "Made 'Photos' · Undo"; tap Undo; the existing folder goes.
- **Why:** the undo is registered whether or not anything was made
  (`ui-core/src/main/kotlin/com/eumeter/ui/filesmanager/BrowseScreen.kt:745-747`).
  In a picker-linked folder `Saf.ensureDir` returns the existing folder with
  no error (`eufiles/…/Saf.kt:103`), and Undo deletes it and its contents for
  good (`Browse.kt:246`). On phone storage the "already there" error is
  swallowed by U3 and Undo sends the existing folder to the trash.
- **Fix:** `newFolder` / `newFile` report whether they made something;
  register the undo only then. Otherwise say "Photos is already here" and
  open or highlight it.
- **Residue:** nothing to clean up in stored data, but check the other
  `prefs.did(…)` call sites in `BrowseScreen.kt` for the same
  register-before-success shape.

### U5. eumaps: confirmations never appear [checked]

- **Scenario:** save a place, copy an address, start a compare. Nothing
  confirms it and there is no Undo.
- **Why:** `eumaps/web/index.html` has two elements with `id="chips"` (line
  40, the query-chip row, `hidden`; line 137, the `.eu-chips` notice host).
  `eumaps/web/src/main.js:175` does `new Chips($('#chips'))`, which takes the
  first. Notices go into the hidden row, or get wiped by the next
  `renderChips` → `replaceChildren()` (`src/ui.js:174`).
- **Lost today:** "Saved… the gear lists your saved places" + Undo, "Copied",
  the go-to hint, "Minutes are now from…", compare instructions, Undo for
  clearing recents.
- **Fix:** give the notice host its own id (`eu-chips`) and point `Chips` at
  it. Add a test that `document.querySelectorAll('[id]')` has no duplicates.

### U6. euhome: a firm block's emergency end may not be able to finish [checked code, device]

- **Scenario:** a firm block with a 5- or 15-minute emergency wait. The
  screen sleeps after 30 s to 2 min; the wait starts again each time.
- **Why:** the countdown is dropped in `onStop`
  (`euhome/src/main/kotlin/com/eumeter/euhome/BlockedActivity.kt:57-60`) and
  nothing keeps the screen on (no `FLAG_KEEP_SCREEN_ON` in euhome).
- **Fix (pick with Jim, it touches how firm "firm" is):** keep the screen
  awake while the wait runs; or let the wait survive screen-off but not a
  switch to another app. Either way add one line on the block screen:
  "Android's Settings stay open: App blocking can be switched off there."
- **Device check:** start a 5-minute wait, let the screen time out, confirm.

### U7. euclock: no standing warning when an alarm may not ring [read]

- **Scenario:** tap "Not now" on the notification ask once. Alarms are set
  and shown as armed; the ring screen cannot show over the lock.
- **Why:** the rationale is asked once ever; "Not now" sets
  `askedNotifications` (`euclock/…/App.kt:117,180`). After that the only
  warning is one line in Settings (`Screens.kt:325-333`). Nothing checks
  full-screen-intent or battery restriction, and a failed exact-alarm check
  is only logged (`OwnEngine.kt:163`).
- **Fix:** a banner at the top of the Alarms tab whenever any of
  notifications / exact alarms / full-screen intent / unrestricted battery is
  missing: "Alarms may not show or ring on time · Fix", opening the exact
  system switch. No ring path changes (`feedback_alarms_must_ring`).

### U8. eumessages: failed sends look sent [read]

- **Scenario:** send a text with no signal. The bubble looks like every other
  sent bubble.
- **Why:** SMS and Signal return true and the bubble is written at once
  (`MainActivity.kt:997-999`). A failure is only a notification (`Sms.kt:274-278`,
  `SignalLink.kt:277-281`), dropped when notifications are off
  (`Notifier.kt:92`). There is no failed mark and no Retry. The "failed" line
  is lost on rotation (`MainActivity.kt:966`).
- **Desktop:** `Hand.send` only copies to the clipboard but records the
  message as sent (`eumessages-desktop/…/Hand.kt:43`).
- **Phone hand-off:** the draft is cleared even if the person backs out of
  the other app (`MainActivity.kt:1125`).
- **Fix:** a per-message state stored with the row: sending → sent, or
  "Not sent · Retry" on the bubble. Record "sent" only when the route says
  so; a hand-off is "handed to <app>", and the draft is kept until then.

### U9. euview: typing is lost when the app is left [read]

- **Scenario:** type in a text file, switch to another app to copy something,
  come back: the text is as it was on disk.
- **Why:** the draft lives only in `remember`
  (`ui-core/src/main/kotlin/com/eumeter/ui/files/FileEditor.kt:107,178`);
  `onSaveInstanceState` keeps only the URI
  (`euview/src/main/kotlin/com/eumeter/euview/ViewActivity.kt:306-310`). The
  process being ended, or a font-size or language change (not in the
  manifest's `configChanges`, `euview/src/main/AndroidManifest.xml:40`),
  drops it. PDF annotations and office edits go the same way.
- **Fix:** on ON_STOP with a dirty editor, write the draft to app-private
  storage keyed by the file; on open, offer "What you hadn't saved is back."
  Same for the PDF annotation layer.

### U10. euclock: a half-entered alarm is discarded without asking [read]

- Back and Cancel drop the editor's content (`App.kt:119-121`;
  `shared/Editor.kt:237`).
- **Fix:** with changes, ask "Leave without saving?" (Keep editing / Leave),
  the same dialog eulock's editor now uses.

---

## Part 3. Blockers that need more than a patch

Ranked by how many people they stop.

### U11. eubrowser, eumail, euoffice: nobody but Jim can get them [read]

- No built APK or .deb, no release, no build service (`.github/` absent);
  install scripts are tied to this machine (`install-phone.sh:66-67`,
  `install-desktop.sh:20`).
- Cost to build: eubrowser phone ~25 GB and the Mozilla toolchain, arm64 only
  (`eubrowser/android/build.sh:39`); eumail phone 30–60 min, never built;
  euoffice 2–4 h and 20–40 GB on each platform, never built. Only eubrowser's
  desktop install is one script.
- **Fix:** one build job per app that publishes signed packages per upstream
  release, and a download page (public things under jimbonesgit, never the private account).
  Until this exists every other item on these three is moot for anyone else.

### U12. eubrowser, eumail, euoffice: no security updates, and no sign of age [read]

- Phone updates mean: check out a new tag, re-run `apply.py`, rebuild,
  install over a cable (`eubrowser/CLAUDE.md`, "How updates work"). euoffice
  has no update check on either platform (`docs/EUOFFICE.md:174-176`).
- A browser and a mail client parse hostile input every day.
- **Fix:** a version feed beside the published builds, and one line in each
  app's About/Settings: "This build is N days behind <upstream>'s latest."
  Phone first.

### U13. eulock: it can't be tried [read]

- First run is Welcome → Intro → 24 words on paper → retype four → folder →
  fingerprint before one login can be saved
  (`eulock-ui/kotlin/com/eumeter/keys/ui/Setup.kt:292-396`; it says "about
  three minutes" and asks for pen and paper).
- **Fix (security-model question, Jim signs off):** the vault opens at
  once. A standing task on home, "Write down your recovery words", and a cap
  (say ten entries, or seven days) until it is done. The words step itself
  is unchanged.

### U14. eulock: lose the paper and one settings change loses the vault [checked code]

- The phone never shows the words again (`eulock/…/AndroidPlatform.kt:92`,
  `eulock-ui/…/Settings.kt:158-159`) and nothing makes a new phrase.
- When a fingerprint is added to the phone or the screen lock changes, quick
  unlock is thrown away (`eulock-ui/…/Model.kt:266-275`): "Open with the 24
  words". Without the paper the vault is gone.
- **Fix (Jim signs off):** while unlocked, behind a fresh fingerprint,
  offer "Make new recovery words" (re-wraps the vault key, old words stop
  working) or "Show my recovery words". At minimum, when unlocked and the
  words were last confirmed long ago, ask "Do you still have your paper?"

### U15. eulock: no fingerprint reader means 24 words every 30 seconds away [read]

- Quick unlock is strong biometric only (`AndroidPlatform.kt:102-103`). The
  phone has no PIN or passphrase; the desktop has one. The alternative is
  "Use the 24 words each time" (`Setup.kt:393`) after every 30 s away
  (`Model.kt:762`, not adjustable), including inside the autofill sheet
  (`eulock/…/fill/FillActivity.kt:97`).
- **Fix:** the desktop's passphrase unlock on the phone too.

### U16. eulock: no export [checked]

- Import exists (`Settings.kt:234-240`); there is no export anywhere. The
  only way out is `java Recover.java` (`Settings.kt:203-210`).
- **Fix:** Settings › "Export" to CSV (the common columns) and to an
  encrypted file, behind a fresh unlock, with a plain warning that the CSV is
  readable by anyone.

### U17. eumessages: nothing but text can be sent, and pictures received are stuck [read]

- **Send:** the composer is a text field, a clock and Send
  (`MainActivity.kt:1095-1136`). No picker anywhere. The share sheet takes
  only text or zip; a shared image ends in "Not a chat export"
  (`AndroidManifest.xml:93-117`, `MainActivity.kt:388`).
- **Receive as SMS app:** picture and group texts are dropped. The only trace
  is a notification "A picture message arrived" with no sender and nothing in
  the inbox (`Sms.kt:245-261`).
- **View:** `PictureView` is one image and tap-to-close
  (`MainActivity.kt:1275-1282`); the file is in app-private storage. Same
  from the Pictures wall (`Found.kt`).
- **Fix, in order:** (1) Save / Share / pinch-zoom on a received picture.
  (2) A line in the sender's conversation for an MMS that could not be shown,
  with "Open in <previous SMS app>". (3) An attach button; where the route
  can't carry a file, open the other app with it attached. (4) Real MMS.
- **Decision for Jim:** whether the SMS role should be offered at all
  before (2) exists. Today taking the role loses messages the stock app would
  have shown.

### U18. eumaps: first open without location is a dead end [read]

- The map opens on the whole world (`DEFAULT_VIEW` zoom 1.6,
  `eumaps/web/src/main.js:35`). Typing gives "Zoom in to search (city level)"
  (`main.js:1030`). Place-name search has no default server
  (`src/route.js:102-104`, `url: ''`), so "Lisbon" resolves only from a baked
  gazetteer; otherwise "isn't a word eumaps knows yet" + "Teach eumaps this
  word" (`main.js:2596-2598`) and a pointer to "Settings › Getting there"
  (`main.js:2571`).
- **Fix:** first run shows a "Where to?" box. If the name isn't on the
  device, a button right there: "Search place names online (asks once)".
  Whether the published layer ships a gazetteer was not checked (no network);
  if it does, the box must work with it before any setting.

### U19. eumaps: filters produce nothing and the app blames the map [checked]

- With filters on and no typed words the empty state says "No food places
  around here. Move the map somewhere busier and tap 'Search this area'"
  (`main.js:2587-2588`). Without typed words that button reads "Load places
  here" or is hidden (`main.js:1050-1051`). With words it says "No matches…
  zoom out" (`main.js:2596`).
- Neither names the active filters. There is no clear-filters control
  anywhere. Filters persist in URL/state and narrow later searches unseen.
- **Fix:** "0 of 84 places pass your filters: Open now, Vegetarian ·
  Clear filters". A count on the Filters button whenever any is on.

### U20. euclock: a 7:00 alarm takes about nine taps [read, device]

- The new-alarm editor opens with nothing filled in. The time is a 34dp by
  86dp box labelled "Time" taking typed text (`QuietField` in
  `ui-core/src/main/kotlin/com/eumeter/ui/reminder/ReminderTimes.kt`;
  `euclock/…/shared/Editor.kt:296`). The dial is behind a 28dp chevron.
- **Device:** whether the box brings up letters or digits, and whether the
  keyboard covers Save. The scrolling column has `imePadding`
  (`Editor.kt:162`); the Save/Cancel row (`Editor.kt:236`) was read as having
  none.
- **Fix:** "+" opens the time dial at once, prefilled with the next sensible
  time; OK saves a one-off alarm and returns to the list. Repeat, sound and
  the rest are on the saved row's editor. Target: four taps.

### U21. euview: photos are zoom only [read]

- Pictures have pinch-zoom and nothing else
  (`ui-core/…/files/Pictures.kt:107-147`); the ⋮ has Share, Print, Settings
  (`FileViewers.kt:185-196`). No rotate, crop, info, delete, "set as".
- Swiping to the next photo works only inside a Places folder or a multi-share
  (`ViewActivity.kt:222-227,332-337`). The header never hides.
- **Fix:** full-screen on tap, swipe through the containing folder whenever
  it can be read, Info (size, date, place), Rotate, Delete (to trash, with
  the ask), Share.

---

## Part 4. Major, by app

"Can be done only if told how." Worst first inside each app.

### eumessages

Paths: `eumessages/src/main/kotlin/com/eumeter/eumessages/` (phone),
`eumessages-desktop/src/main/kotlin/com/eumeter/eumessages/desktop/` (desktop).

- **U22. Linking Signal makes Signal worse.** [read]
  - Background fetch every 15 minutes (`signal/SignalLink.kt:359-365`).
  - No eumessages notification unless "eumessages notifies" is on, off by
    default (`SignalLink.kt:250`), while Signal's own notifications are
    discarded once linked (`InboxService.kt:127`).
  - Every group is titled "Signal group" and can't be replied to; pictures
    become "[attachment: …]" (`SignalLink.kt:83,233,244`).
  - The link is a QR only, "Scan this with Signal on your phone", impossible
    when Signal is on the same phone (`SignalSettings.kt:55-59`).
  - Errors show Java class names (`SignalLink.kt:110,118`).
  - Fix: before linking, a plain list of what the link carries and what it
    does not. Keep taking Signal's notifications for what the link can't
    carry (groups, pictures). Turning the link on turns notifying on
    (`feedback_no_stacked_opt_ins`). A copyable link code beside the QR.
- **U23. The default setup is a passive mirror.** [read] With `deliver` off
  (`Store.kt:125`) notifications are the other apps' and tapping them opens
  those apps. Reply works only while that notification lives
  (`InboxService.kt:350`). After granting access the empty inbox says
  "Messages appear here as they arrive." (`MainActivity.kt:582`).
  - Fix: a setup card on the empty inbox with three rows and their state:
    "Notify through eumessages", "Be the SMS app", "Link Signal".
- **U24. Search lands at the bottom of the thread.** [read] A hit opens the
  conversation at its newest message (`MainActivity.kt:612`; `Thread` takes
  only an id). No in-thread search on phone or desktop.
  - Fix: open at the matched message, highlighted, with next/previous.
- **U25. Starting a chat needs insider knowledge.** [read] "+" opens app
  chips and an empty list; names find nothing until contacts are allowed, and
  that link is at the bottom (`MainActivity.kt:515`, `NewMessage.kt:253-258`).
  Unless eumessages is the SMS app the first message is always handed to the
  other app. One recipient only (`MainActivity.kt:236`).
  - Fix: the contacts ask at the top of an empty list; a typed number is
    always accepted; say plainly "This opens in <app> to send".
- **U26. "Quiet" isn't mute.** [read] ⋮ › More… › Notifications… › Quiet,
  four taps. It removes the unread badge entirely (`Store.kt:438-439`), and
  with default settings the source app still buzzes.
  - Fix: "Mute" on the first menu level; keep a grey count; say whether the
    source app itself will still sound.
- **U27. Desktop can't start a conversation and shows no pictures.** [read]
  - Header has only "Write mail in eumail" and the gear (`Main.kt:335-347`).
  - `BubbleRow` never draws `m.media` (`Main.kt:806-835`).
  - First run: "No messages yet." / "Listening…" with no route to linking
    (`Main.kt:385,671-682`).
  - Closing the window hides it (no tray); Quit is at the bottom of Settings
    (`Main.kt:207,989`).
  - Keys: only Enter and Esc-for-selection (`Main.kt:332,792`). No Ctrl+F,
    Ctrl+N, Esc to go back.
  - Fix: New button, pictures, a first-run "Link your phone / WhatsApp /
    Signal" card, a tray entry or Quit in the gear's first level, the keys.

### eumaps

Paths: `eumaps/web/` (`index.html`, `styles.css`, `src/main.js`, `src/ui.js`,
`src/route.js`, `src/state.js`); `eumaps/android/src/main/kotlin/com/eumeter/eumaps/MainActivity.kt`.
`eumaps/CLAUDE.md` governs this folder.

- **U28. Filters is off-screen.** [read] Last item of a one-line,
  sideways-scrolling toolbar with a hidden scrollbar (`index.html:90-114`,
  `styles.css:155-156`), after Open now, Open for…, Recommended, Nearest,
  walk/bike, Within. Fix: Filters first, or pinned outside the scroller.
- **U29. Call, website, hours and save are buried.** [read] The card strip is
  Route · Google Maps · Share · More (`ui.js:366-373`). Phone, website and
  menu are under More after About, Details, Hours (`ui.js:404`). "Save place"
  is a text button near the bottom under "Elsewhere", among "Compare…",
  "Fix in OSM", "Exact spot as a pin" (`ui.js:415-423`).
  - Fix: Call / Website / Save in the strip (shown when the place has them);
    today's hours and open/closed on the card head.
- **U30. Saved places have one door.** [read] gear › "Saved places"
  (`ui.js:822`), under "Quick settings". Not drawn on the map. Fix: a "Saved"
  chip in the quick row; stars on the map.
- **U31. Directions start from an unstated place.** [read] Without location
  the route starts from "the middle of the searched area"
  (`main.js:1593-1600,2023`); only the legend says so (`main.js:2936`). The
  only way to pick a start is "Minutes from here" on another place's card or
  a long-press spot (`ui.js:734`).
  - Fix: a "From: … (change)" line above the steps; ask for location when
    Route is tapped.
- **U32. No driving; transit vanishes.** [read] No driving mode
  (`TRAVEL_MODES`, `ui.js:802`). Transit shows only if a city timetable is on
  the device or a server URL was typed into Settings (`route.js:83-85`; gates
  at `ui.js:706`, `main.js:733`); otherwise the control is absent.
  - Fix: always show Transit; when unavailable: "No timetable for this city ·
    Get one". Driving is a scope decision for Jim.
- **U33. Tapping a suggestion chip weakens it.** [read] A tap steps the
  weight down ●●● → ●● → ● → struck out (`ui.js:189-193`). Fix: tap is on/off;
  weights behind a hold or the chip's own "More".
- **U34. Panning behaves two opposite ways.** [read] With typed words the
  list freezes and "Search this area" appears; without, the list follows the
  map and replaces itself (`main.js:1094`, `followHere`); on ground the
  device doesn't hold, a differently named "Load places here". Fix: one
  behaviour, one label.
- **U35. Back doesn't undo a route or close a place on the web.** [read]
  Opening a place uses `replaceState` (`main.js:2692`, `state.js:101-102`).
  Android Back closes the card (`main.js:243-248`) but ignores a drawn route
  or active navigation, then `finish()` (`MainActivity.kt:228-233`).
  - Fix: Back unwinds navigation → route → card → search → leave; the web
    pushes a history entry for a place and a route.

### eulock

Paths: `eulock-ui/kotlin/com/eumeter/keys/ui/` (`Setup.kt`, `Settings.kt`,
`Model.kt`, `VaultScreens.kt`), `eulock/src/main/kotlin/com/eumeter/keys/`,
`eulock-desktop/src/main/kotlin/com/eumeter/keys/desktop/`.

- **U36. Autofill is buried.** [read] Welcome promises filling
  (`Setup.kt:269`); the switch is gear › Open settings › "Family — What else
  on this phone uses eulock" › Turn on (`Settings.kt:64`,
  `fill/FillActivity.kt:224-244`). Fix: offer it after the first saved login;
  name the row "Autofill".
- **U37. No list of codes.** [read] A code is visible only inside its entry
  (`VaultScreens.kt:346`). The home scan icon exists only once a login exists
  (`:250-251`). No live scanner: a photo is taken, then decoded
  (`eulock/…/Scan.kt:107-113`). Google Authenticator's export QR is refused
  (`eulock-core/…/Totp.kt:95-98`). The field is "One-time code key
  (optional)".
  - Fix: a Codes view (all codes, seconds left, tap to copy); accept the
    Authenticator export format; label the field "Authenticator code".
- **U38. Turning the fingerprint on later takes all 24 words.** [read]
  (`Settings.kt:116-127`; the gear's switch just lands on that field.) Fix:
  while unlocked, a fresh device credential is enough.
- **U39. "Choose where your vault is kept."** [read] "Pick a folder your
  devices already sync, for example the one eumeter uses" (`Setup.kt:365`),
  then Android's raw folder picker. eulock syncs nothing itself. Skipping
  leaves a permanent warning on home that can't be tapped
  (`VaultScreens.kt:183`). Fix: the warning is a button, "Set up a backup
  folder"; plain words on what does and does not sync.
- **U40. Save is the last item of a long scrolling form.** [read]
  (`VaultScreens.kt:554`.) Fix: Save in the top bar.
- **U41. Desktop has no keyboard handling.** [read] No `keyboardActions` or
  key handler in eulock. Enter does not unlock (`VaultScreens.kt:90-93`); no
  Ctrl+F, no search focus on open, no copy shortcuts. Filling works in
  eubrowser only (`eulock-desktop/…/Main.kt:282-289`).
- **U42. Finding one among 300.** [read] Search is not focused and ignores
  notes and extra fields (`VaultScreens.kt:278-282`). No favourites, folders
  or tags (imported tags become a text field). Rows have no copy buttons.
  Each group shows 6 then "Show all N". Fix: copy-user and copy-password on
  each row; search over every field; recents first (not A–Z,
  `feedback_no_alphabetical_navigation`).
- **U43. Adding after the first entry.** [read] A bare "+" in the "Logins"
  head (`:252`); "Bring in passwords" leaves home once anything exists
  (`:242`). Fix: a labelled add; import stays findable in Settings and says
  so.

### euhome

Path: `euhome/src/main/kotlin/com/eumeter/euhome/`.

- **U44. "Switched on" is not "working".** [read] The page reads the settings
  string alone (`BlockService.kt:70-74`, `MainActivity.kt:104,295`).
  `BlockService.instance` is never read, so a service the system killed shows
  as on (the notification section does report "not connected").
  `Blocks.start` posts "Blocking N apps until…" without checking the access
  (`Blocks.kt:62`). Fix: "On, but not running: switch off and on"; a
  notification when a block starts or continues unenforced.
- **U45. Links from eumeter land at the top.** [read] The "block" and
  "through" asks only create a notification channel (`MainActivity.kt:142-145`);
  no scroll code. "service" and "notifs" jump straight into Android settings
  with no explanation (`:137-139`). Fix: scroll to and highlight the section;
  one sentence before leaving for Android settings.
- **U46. Granting is a hunt.** [read, device] Two "Turn on…" buttons open the
  general Accessibility list (`:229,298`), where the person must tell
  "euhome" from "euhome · App blocking". Notification and usage access also
  open general lists (`:259,282`). Nothing mentions Android 13+'s "Restricted
  setting" wall for sideloaded apps. Fix: deep-link to euhome's own row where
  Android allows; a line "what you will see, and what to tap".
- **U47. First open is a wall of prose.** [read] Headed "The home-screen
  accesses eumeter never holds itself" (`:215`). No summary of what is on,
  off or needed, no check that eumeter is installed, nothing on what
  uninstalling breaks. Fix: a status list at the top, one row per capability
  (on / off / needs attention), each opening its section.
- **U48. A gentle block's pause is hollow.** [read] "Open anyway" waits 10 s;
  "End this block" beside it ends everything at once with no ask
  (`BlockedActivity.kt:146-152`). Fix: the same wait, or an ask.

### euweather

Path: `euweather/src/main/kotlin/com/eumeter/euweather/` (`shared/`, `core/`
are compiled by the desktop too).

- **U49. Today's high and low are off the first screen.** [read] Only in the
  Today row of the day list, below the graph (214dp + axis), span slider, ten
  line chips, model chips and two paragraphs (`shared/Screen.kt:699-756`),
  about 700dp down. Fix: "H 12° · L 4° · rain 60% 2.4 mm" under the big
  temperature.
- **U50. Looking at another city moves the widget and the warnings there.**
  [checked] The page settled on becomes `store.selected`
  (`shared/Screen.kt:414-416`); the widget and the telling follow it
  (`Widget.kt:54`, `Background.kt:122,153`). Fix: a home place chosen in
  Places (default: the first, or "here") for the widget and telling; later,
  per-place choices.
- **U51. No hourly strip.** [read] "Tomorrow afternoon" = scroll to the day
  list, tap a row with no chevron (the hint is inside a collapsed info line,
  `shared/Days.kt:60,97`), touch a graph with no per-hour weather icons
  (`core/Graph.kt`). Fix: a scrollable hourly row (time, icon, temperature,
  rain %) under the header; a chevron on day rows.
- **U52. UV, humidity, pressure, air quality: off by default, never stated.**
  [read] (`shared/Store.kt:73`; `Screen.kt:681-691`.) Each exists only as a
  graph strip switched on from a sideways-scrolling chip row. Fix: a "Now"
  grid of plain figures with their source, each opening its strip.
- **U53. Swiping to the next city scrubs the graph.** [read] A sideways drag
  on the graph changes the hour (`core/Graph.kt:155-163`); the big
  temperature silently becomes that hour's, with a small "Now" pill to undo.
  Page marks are 6–11dp (`Screen.kt:552-561`). Fix: scrub on press-and-hold;
  while scrubbing the header reads "Sat 15:00" in the accent; larger marks.
- **U54. Five model lines on by default.** [read] Each chip cycles shown →
  picked → hidden, explained only in prose (`Screen.kt:724-748`). Fix: one
  "Compare models" chip, off by default; inside it, plain on/off chips.
- **U55. Radar is behind an unlabelled map icon.** [read] The labelled row
  ("Explore <place>") is at the bottom (`Screen.kt:567,760`). Fix: a "Radar"
  chip near the top.

### euclock

Path: `euclock/src/main/kotlin/com/eumeter/euclock/` (`shared/`, `core/` are
compiled by the desktop too).

- **U56. Timer presets vanish once one timer runs.** [read] Presets are shown
  only in the empty branch of `shared/TimersTab.kt`. A second timer costs
  "+" › chip › "Start once"; "Add" versus "Start once" is unexplained. A
  finished one-off disappears after "Tap to turn off" (`timersOf`). Fix: the
  preset row always visible; a short "Recent" list.
- **U57. The stopwatch tile has no Lap and no Stop.** [read] Lap is inside
  the tile's page. "Reset" ends the run, and with a metric tied it reads
  "Record" (`shared/Watches.kt:290-303`). By default only the last run per
  stopwatch is kept (`core/WatchKeeper.kt:112`), so a second Reset overwrites
  the first. Fix: Lap and Stop on the tile; keep every run by default
  (`feedback_data_not_summaries`).
- **U58. An alarm's on/off is an unlabelled icon at the row's left.** [read]
  (`shared/AlarmsTab.kt:124`.) Fix: a switch on the right, the time large.
- **U59. Grids arrange by hold only; a small tile loses its start button.**
  [read] (`Watches.kt:202,219`.) Fix: an "Arrange" entry in the gear; the
  smallest tile is still a start button.
- **U60. Every screen opens with ownership prose.** [read] "eumeter rings
  them" (`AlarmsTab.kt:78`; `Editor.kt:95-99`). Alone, the reminder and
  named-timer editors open and then say "install eumeter" in red
  (`Editor.kt:166`). Fix: don't offer what can't be done; one line in
  Settings on who rings.
- **U61. No time-zone or clock-change receiver.** [checked] None in
  `euclock/src/main/AndroidManifest.xml`; rescheduling is at boot and in
  `MainActivity.onResume` (`:108`). Whether a reschedule recomputes from wall
  time was not read. Fix: handle TIMEZONE_CHANGED and TIME_SET in the own
  engine as eumeter and euhome do; add a test for an alarm set before a zone
  change.
- **U62. On desktop an own alarm is one silent notification.** [read] Only
  while euclock is open; no sound code found in the desktop module
  (`Editor.kt:105`; `euclock-desktop/…/DeskFiles.kt:95`). Fix: say so in the
  editor on desktop until it rings, or make it ring.

### eufiles

Paths: `eufiles/src/main/kotlin/com/eumeter/eufiles/` (`Library.kt`,
`EufilesActivity.kt`, `Browse.kt`, `Saf.kt`);
`ui-core/src/main/kotlin/com/eumeter/ui/filesmanager/` (`BrowseScreen.kt`,
`ManagerUi.kt`, `BrowseUi.kt`, `Catalog.kt`). eufiles-desktop was read only
through the shared screens.

- **U63. Search finds nothing by default.** [read] Home's "Find a file on any
  device" searches only tracked-folder inventories (`ManagerUi.kt:561`,
  `Catalog.kt:42-54`); with all-files access and nothing tracked: "Nothing
  called that, anywhere." Inside a folder, that folder only until the
  "Subfolders" chip is noticed (`BrowseScreen.kt:179,549`). Fix: home search
  walks phone storage; folder search includes subfolders; progress shown.
- **U64. Rename, share, details, "open with" are behind an unhinted long
  press.** [read] Rows have no ⋮ (`BrowseScreen.kt:691-712`); long press
  (`:639`), then the selection bar's ⋮; on a phone Share and Select all are
  inside that too (`:459-479`). Fix: a ⋮ on every row (FAMILY_UI §11) and a
  visible "Select".
- **U65. Rotation returns to Home; a big copy loses its progress.** [read]
  No `configChanges`, no saved state in eufiles or filesmanager. Selection,
  pending Copy/Cut, search and undo are dropped. A running copy belongs to
  `lifecycleScope` (`EufilesActivity.kt:66`); no foreground service; no
  Cancel on the progress bar (`ManagerUi.kt:357-364`). Fix: keep place and
  selection across rotation; copy/move as a cancellable job with a
  notification.
- **U66. WhatsApp files are invisible in Recent and "By kind".** [read] Every
  path containing `/Android/` is excluded (`Browse.kt:88`). Fix: include
  `Android/media/**`; keep `Android/data` and `obb` out.
- **U67. As a picker for other apps it half works.** [read] Only
  `GET_CONTENT`. The asked-for type and multi-select are ignored. While
  choosing, a tap on a file in the Recent strip, Recent or Starred opens it
  instead of returning it (`ManagerUi.kt:588`, `BrowseScreen.kt:1008,1033`).
  Fix: honour `intent.type` and `EXTRA_ALLOW_MULTIPLE`; in choosing mode
  every file tap returns the file.
- **U68. Every small action re-walks all tracked folders.** [read] Even a
  rename re-walks every tracked folder and runs backup and publish under one
  lock (`Library.kt:370-377`), queued behind the walk started on every resume
  (`EufilesActivity.kt:157`). Fix: refresh only the folder touched; publish
  off the lock.
- **U69. Without all-files access: no Recent, no Downloads, no trash;
  deletes are permanent.** [read] (`Browse.kt:42-63`.) The only Downloads
  advice is "link the folders inside Download". Fix: say on the first screen
  what the one permission buys, with the limited mode described honestly;
  the delete ask says "forever" when there is no trash.

### euview

Paths: `ui-core/src/main/kotlin/com/eumeter/ui/files/`,
`euview/src/main/kotlin/com/eumeter/euview/`. Line references here were read
once and not re-checked.

- **U70. Editing a file from mail or chat fails at Save.** [read] Edit is
  offered for every URI with no warning (`ViewActivity.kt:432`). Save fails
  as read-only and only then does "Save a copy…" appear (`FileEditor.kt:203`).
  The copy never clears the dirty flag, so Back still asks "Discard
  changes?". Fix: say "Lent to read: your changes save as a copy" on
  entering; "Save a copy…" always there; a saved copy counts as saved.
- **U71. The PDF toolbar overflows with unsaved changes.** [read, device] One
  unscrolled row holds the page count, two Save buttons and five icons,
  about 520dp on a 360–411dp phone (`PdfEngine.kt:292-322`); the pencil and
  Night are squeezed out. Fix: Save on its own row; the rest overflow into ⋮.
- **U72. The text editor has no find, replace or undo.** [read]
  (`FileEditor.kt:191-259`.)
- **U73. CSV, large and non-UTF-8 files hit a wall.** [read] No table editing
  (`FileViewers.kt:472`); "Too large to edit here" over 1 MB and "Not UTF-8
  text" with no way out (`TextEdit.kt:70-74`); non-UTF-8 text shows as
  mojibake (`FileViewers.kt:232-235`). Fix: an encoding choice; "Open with…"
  on every refusal.
- **U74. Up to seven unlabelled icons on a PDF.** [read] "Go to page" is a
  tap on the "12 / 310" text (`PdfEngine.kt:294`); the same pencil means
  annotate, edit text and edit-in-page. Fix: words in the ⋮; an explicit
  "Go to page".
- **U75. No desktop euview.** [read] (`docs/EUVIEW.md:615`.) The shared
  viewers have no key handling. "Open this PDF" on Linux has no standalone
  family answer. Scope decision for Jim.

### The system's doors (family-wide)

- **U76. No app answers "set an alarm" or "set a timer".** [checked] Nothing
  registers `SET_ALARM`, `SET_TIMER`, `SHOW_ALARMS`, `SHOW_TIMERS`; the only
  mention is a `<queries>` entry in `euhome/src/main/AndroidManifest.xml:86`.
  Fix: euclock's `MainActivity` takes the four; with eumeter it passes them
  through the seam, alone it uses its own engine; `EXTRA_SKIP_UI` creates and
  confirms in one line.
- **U77. Desktop search can't find the apps by what they do.** [checked code,
  device] The six Compose desktop apps only rewrite `Categories=`
  (`euclock-desktop/build.gradle.kts:68` and siblings: `desktop/`,
  `eufiles-desktop/`, `eulock-desktop/`, `eumessages-desktop/`,
  `eusync-desktop/`, `euweather-desktop/`). No `GenericName`, `Comment`,
  `Keywords`. eubrowser, eumail and euoffice have them. Fix: three `echo`
  lines per app beside the `sed`, for example:
  - euclock: `GenericName=Clock`, `Keywords=alarm;timer;stopwatch;world clock;time;`
  - euweather: `GenericName=Weather`, `Keywords=forecast;rain;temperature;radar;`
  - eulock: `GenericName=Passwords`, `Keywords=password;login;2fa;authenticator;vault;keys;`
  - eufiles: `GenericName=Files`, `Keywords=folder;file manager;documents;downloads;`
  - eumessages: `GenericName=Messages`, `Keywords=chat;sms;text;signal;whatsapp;inbox;`
  - eumeter: `Keywords=notes;habits;tracker;journal;metrics;reminders;`
  - eusync: `GenericName=Sync`, `Keywords=sync;backup;devices;`
- **U78. eumaps is offered for `geo:` only.** [checked] Many apps start
  navigation with `google.navigation:q=…`, a scheme any app may register.
  Fix: a filter for it that opens the route sheet with the destination
  filled in. (`MainActivity.kt:359` already parses Google Maps web links;
  how those reach it was not traced.)
- **U79. No long-press shortcuts on the phone icons.** [checked] Only
  eumessages has any. Add: euclock "New alarm / Start timer / Stopwatch";
  eulock "Search / Codes"; eufiles "Downloads / Recent"; eumaps "Search here
  / Saved"; euweather one per place.
- **U80. euclock and eulock differ by one letter.** [Jim's call] A–Z they
  sit two apart; every app shares "eu", so the first letters narrow nothing;
  euhome's id is still `com.eumeter.eulock`. No rename proposed. Wherever the
  family lists itself, a subtitle: "eulock · passwords", "euclock · alarms".

### eubrowser, eumail, euoffice (what the layer does)

Each folder's own `CLAUDE.md` governs it. Upstream behaviour was not read.

- **U81. eumail phone: Gmail and Outlook sign-in expected to be refused.**
  [upstream] The app id is renamed (`eumail/android/apply.py:108`) but
  upstream's OAuth client ids are kept; `docs/EUMAIL.md:121-123` and
  `docs/FOR_JIM.md:174` expect a refusal. The person would see a provider
  error. Fix: eumail's own OAuth clients before any build is handed out;
  until then the setup screen says "use an app password" for those two.
- **U82. eumail phone: telemetry is still on.** [checked comment] Desktop
  turns it off (`eumail/desktop/layer/eumail.cfg:24-35`). On the phone "M1
  telemetry off" is "not started" (`docs/EUMAIL.md:77`) and `apply.py` has no
  such edit, while its comment at `:73` says it "is off in eumail". Fix: land
  the default; correct the comment until then.
- **U83. eumail desktop: nothing asks to open mail links.** [read]
  Thunderbird's ask is turned off (`eumail.cfg:49`) with no replacement;
  eubrowser has one (`eubrowser/desktop/carry_over.py:141`). Fix: reuse it
  for `eumail.desktop`.
- **U84. eumail: a stale family link fails without a word.** [read] Phone: a
  translucent activity flashes and closes
  (`eumail/android/layer/kotlin/EumailLinkActivity.kt:26-27`). Desktop: the
  launcher swallows every failure (`eumail/desktop/eumail:104`). Fix: open
  the inbox with "That mail is no longer here".
- **U85. eubrowser phone has none of the layer's additions.** [read] No
  options screen, no carry-over, no default-browser ask (removed with
  onboarding, `eubrowser/android/apply.py:168`), no "Add an ad blocker".
- **U86. eubrowser phone: "Open link in new tab" jumps to it for everyone.**
  [read] (`apply.py:302`.) On desktop the same thing is the opt-in
  "links-front" switch (`desktop/layer/options.json:99`). The added "Open
  link in background tab" is English-only (`apply.py:343`). Breaks the repo's
  rule "visible things = switches". Fix: a setting, default stock.
- **U87. eubrowser phone: other password managers don't recognise it.**
  [read] `com.eumeter.eubrowser` is on no autofill service's browser list
  (`eubrowser/docs/improvements.md:150-164`); nothing in the app says so.
  Fix: a first-run note; eulock's own fill covers the family case.
- **U88. eubrowser desktop: the options window can do nothing at all.**
  [read] Without zenity or kdialog the menu item does nothing; the message
  goes to stderr (`desktop/eubrowser_options.py:96`). Changes apply at the
  next start; "Saved" shows only with zenity (`:115`). "Bring over from
  Firefox…" gives up silently after 60 s if quitting is cancelled
  (`layer/menu/EubrowserMenu.sys.mjs:117`). Fix: options as an in-browser
  page, applied live.
- **U89. eubrowser: an eulock fill that fails just closes.** [read]
  (`layer/eulock/EulockFill.sys.mjs:326-330`.) Fix: "Couldn't fill this
  page" in the panel.
- **U90. euoffice desktop: the install skips dependencies, dictionaries and
  Asian fonts.** [checked] `dpkg -i` (`install-desktop.sh:136`) resolves
  neither `Depends` (Qt6 WebEngine, `euoffice/desktop/build.sh:150`) nor
  `Recommends` (`build.sh:151`). The script's comment (`:13`) says `dpkg -i`
  is deliberate because apt skips a same-version package. Fix: keep `dpkg -i`
  and follow it with `apt-get -f install`, naming the dictionaries and fonts
  explicitly.
- **U91. euoffice desktop: reinstalling kills a running euoffice.** [checked]
  `pkill`, then `pkill -9` (`install-desktop.sh:131-133`); unsaved work is
  lost. Fix: if it is running, say so and stop, unless a flag says go.
- **U92. euoffice phone: "why can't I type?"** [read] Documents open
  view-only until the pencil is tapped, and a "Your name" dialog comes before
  the first document even for viewing (`docs/EUOFFICE.md:802-806`). Desktop
  opens ready to edit. Fix: a one-time "Tap the pencil to edit"; ask the name
  at the first edit or comment.
- **U93. Languages.** [read] euoffice is built for en-US, fr, ja, de only
  (`euoffice/layer.py:33`); desktop has no in-app language setting
  (`docs/EUOFFICE.md:613-616`). eubrowser desktop installs en-US unless
  `EUBROWSER_LANG` is set (`eubrowser/desktop/install.sh:19`), and the
  layer's menu and 29 switches are English-only
  (`EubrowserMenu.sys.mjs:22-24`). eumail desktop is English by default
  (`eumail/desktop/install.sh:27`). Fix: take the language from `$LANG` at
  install.

---

## Part 5. Minor

### eumessages
- **U94.** Delete has no undo; one message can't be deleted.
- **U95.** Tapping a bubble gives four unlabelled icons
  (`MainActivity.kt:1197-1210`).
- **U96.** Row actions are behind an unhinted long press.
- **U97.** A notification for a deleted conversation opens a blank screen
  (`MainActivity.kt:915`).

### eumaps
- **U98.** Errors are 12px muted text at the map's top-left
  (`styles.css:134`), hidden when the map is folded. Web location refusal is
  a sentence with no action (`main.js:3202`). Quiet locate and catalogue
  failures are swallowed (`main.js:197,3179`).
- **U99.** A tap on the 28px divider hides the whole map (`main.js:801`).
  Chips 30px, pills 32px, the status action 28px: under finger size.
- **U100.** List rows and map dots share no number or letter (`ui.js:253`).
- **U101.** Jargon: "Fix in OSM", "The record", "OpenStreetMap says it has: …
  (tag)", "Teach eumaps this word", "Get real times", "Keep this area",
  "Minutes" as a mode, "Google, through a group proxy". The logo is an
  unlabelled second Settings button.
- **U102.** The interface is English only (strings hard-coded in
  `index.html` and `ui.js`); the 26 languages cover search words. No
  language setting.

### eulock
- **U103.** Back on "Write them down" discards the words; starting again
  shows different ones, unsaid (`Setup.kt:311`; the earlier fix covered only
  the Confirm page).
- **U104.** Errors vanish after 8 s (`Settings.kt:305`), including a failed
  save. See F1.
- **U105.** A corrupt device file looks like a first run
  (`AndroidPlatform.kt:108-109` swallows the error). A phone-only vault then
  can't be recovered in the UI, because Recover needs a folder
  (`Setup.kt:461`).
- **U106.** Jargon: "Sealed backups of the family's apps", "Family", "Other
  secrets", "Vault key … format".

### euhome
- **U107.** Running blocks are one text line far down the page
  (`MainActivity.kt:300-308`) with no End; the notification's tap opens the
  page top (`Blocks.kt:258-260`).
- **U108.** The block screen lists nothing that still opens, has no "Open X"
  once the block is over (`BlockedActivity.kt:115-119`), and does not refresh
  when the block ends (`:108`).
- **U109.** Only reachable from eumeter, with no hint in euhome: making or
  editing blocks, bell settings, quick-settings tiles, adding widgets.

### euweather
- **U110.** Units are always °C / km/h / mm on first run regardless of
  locale (`shared/Store.kt:76-80`); 12/24h has no in-app setting.
- **U111.** "Getting the forecast…" is plain text, no spinner
  (`Screen.kt:493`); overlay state is `remember` (`Screen.kt:338`).
- **U112.** Wording: "Tell me", "Your conditions", "How sure", "Best match",
  "Around here"; Settings is a wall of folds.

### euclock
- **U113.** A mistyped snooze ("ten") saves as no snooze: Save does not call
  `alarmSnoozeProblem` (`shared/Editor.kt:241-252`).
- **U114.** Vibration is fixed, no setting (`RingService.kt:139`).
- **U115.** The data page is an unlabelled bar-chart icon.
- **U116.** Ring sound and message are behind "More".

### eufiles
- **U117.** A name collision on paste silently becomes "name (2)".
- **U118.** The trash dialog offers "Put back" / "Delete forever" with no
  Cancel (`BrowseUi.kt:149-152`).
- **U119.** Folders show no size; sorting by size leaves them unordered.
- **U120.** The hamburger exists only on Home.

### euview
- **U121.** A Places folder loads blank, no spinner (`Home.kt:222`).
- **U122.** An office engine crash drops edits without saying so.
- **U123.** No search of recents.
- **U124.** Recents from chat apps mostly fail on tap: the grant was for one
  look. Fix: don't list what can't be reopened, or say "ask for it again in
  <app>".

### eumail, euoffice
- **U125.** eumail desktop starts empty: no carry-over from an existing
  Thunderbird and no pointer to its Import; pinned to 160.0
  (`eumail/desktop/install.sh:29`).
- **U126.** euoffice: Zotero's menu is simply absent when a setting inside
  Zotero is off (`euoffice/…/branding/branding.js:127-131`); template
  conversion failures appear only in the build log; About links to
  collaboraoffice.com (`branding.js:12`).
- **U127.** A missing build is one line mid-output ("NOT installed — no
  build yet", `install-phone.sh:143`). Fix: a summary at the end of what was
  and wasn't installed.

---

## Part 6. Expected and simply absent

Not bugs: things a person coming from the corporate app will look for and not
find. For Jim to rank; none should be built without that.

| App | Absent |
|---|---|
| eumessages | attachment and voice sending; MMS and group SMS; Signal group send and names; delete or forward one message; quote-reply; block / spam; delivery and read ticks; in-thread search; undo delete; export or backup from the UI; a desktop tray; one view of a person across apps (only "Also in" chips) |
| eumaps | driving directions; address / place search by default; autocomplete; price and rating filters (ratings only via the optional Google proxy); photos and reviews; clear filters; an interface language choice; saved lists and saved places on the map; a choose-start field; a heading arrow / accuracy circle (not verified) |
| eulock | export; emptying Deleted; cards and identities; attachments; passkeys; weak / reused / breached warnings; favourites, folders, tags, sort; a standalone generator; code auto-copy after a fill; extensions for other browsers; a tray icon; its own sync or device-to-device transfer |
| euhome | a check that eumeter is installed; notice that the service died; battery-optimisation guidance; what uninstalling breaks; a test button for blocking; the list of apps a block covers; one "turn everything off" |
| euweather | official severe-weather warnings (`core/Alerts.kt` holds only the app's own notices); beyond 8 days (`core/OpenMeteo.kt:44`); snow amounts; pollen; moon; a daily summary notification; per-place notifications |
| euclock | bedtime / sleep; home-screen widgets; a time-zone converter ("3pm here = ?"); per-alarm vibration, gradual volume, skip next; a ring sound on desktop |
| eufiles | a storage analyser; replace / skip / keep-both on collisions; cancel for running operations; a DocumentsProvider and multi-pick; USB and network places on the phone; 7z / RAR; folder sizes; batch rename |
| euview | pictures: rotate, crop, EXIF, delete, set as, slideshow; PDF: rotate / reorder / merge pages, a signature tool; editor: replace, undo / redo, encoding choice, "Save as" up front; media: next / previous in a folder; the desktop app |

---

## Part 7. Order of work

1. **Part 2 (U1–U10).** Small, and each one loses something or lies.
2. **U11–U12** if anyone other than Jim is to use eubrowser, eumail or
   euoffice; otherwise park those three entirely.
3. **The first screens (F3, F4):** euweather U49–U55 and euclock U20,
   U56–U60 first, since they are the most used and the fixes are layout, not
   engines. Then eumessages U23, eumaps U18–U19 and U28–U30, eulock U13 and
   U36–U37.
4. **The doors (F6):** U76–U79 are cheap and make every app easier to reach.
5. **F2 and F5 sweeps** across the family, using the checks in Part 1.
6. **Decisions only Jim can make,** collected: U6 (how firm is firm),
   U13–U15 (eulock's security model), U17 (offer the SMS role before MMS?),
   U22 (offer the Signal link as it stands?), U32 (driving), U75 (desktop
   euview), U80 (names), and Part 6.

## Jim's decisions (2026-11-22)

"The top priority is the recurring things as listed at the top; make sure
those are looked for thoroughly through the apps. It's a frequent issue."
So F1–F6 are swept in every app, beyond the numbered items.

- **U6, the emergency wait:** survives the screen going dark. (Built: only a
  switch to something else drops it.)
- **U13–U15, eulock:** "keep it simple. Fingerprint is easiest; a phone PIN /
  password is fine for most cases; users can choose more secure when wanted.
  It's supposed to be usable and secure, not locking down a bank history."
  So: usable at once, the recovery words offered and deferrable; unlock by
  fingerprint or a PIN / passphrase on the phone as on the desktop; stricter
  settings are choices, not the default.
- **U17 and U22, eumessages:** work both in parallel. The Signal link IS
  wanted: build everything up to it (what can be built without a linked
  account), so the link is honest about what it carries when it is proposed.
- **U32, driving in eumaps:** lower priority than making the rest usable.
  Until then, a "Drive (in Google Maps)" hand-off link for driving directions.
- **U75, desktop euview:** yes, it should exist.
- **U80, names:** open to a good rename of either. Where a subtitle is used,
  eulock is the family's security home in general, not only passwords.
  **Decided later the same day: eulock → eusafe, euclock → eutime** ("would
  remove the room for error on both sides"). To be done after the eulock and
  euclock rounds land: the shown name, folders, modules, docs and install
  arguments change; the Android app ids do NOT (the phone must see an update,
  not a second empty app); old `eu://euclock/…` links, desktop data folders
  and socket names keep being read under the old name.

## Status of the numbered items (2026-11-22, evening)

Everything below is compiled and unit-tested where it says so, and NOTHING
has been run on a phone or a desktop. Commits are on main.

| Round | Commit | Items |
|---|---|---|
| The small trust-breaking ones | b36bd7d | U1, U2, U3, U4, U6, U7, U10 |
| Install scripts | f91a894 | U82 (comment only), U90, U91, U127 |
| euhome, desktop search keywords | 643ca7e | U44–U48, U77, U107–U109 |
| euclock | 3cc1f77 | U20, U56, U57 (tile), U58–U62, U76, U79 (euclock), U113, U115 |
| euweather | 8e68cf9 | U49–U55, U110–U112 |
| eumaps | 7023ecd | U18, U19, U28–U33, U34 (label only), U35, U78, U79 (eumaps), U98–U101 |
| euview | bf16dac | U9, U21 (no crop / set as), U70–U74 (no CSV cells, 1 MB limit kept), U121–U124 |
| eufiles | 6cee888 | U63–U69, U79 (eufiles), U117, U118, U119 (partly), U120 |
| eulock | 1115893 | U13, U14 (show the words; not "make new words"), U15, U16, U36–U43, U79 (eulock), U103–U106 |
| eumessages | f06171c | U8, U17 (no MMS sending), U22 (no group names), U23–U27, U79 (eumessages), U94–U97 |
| euview on the desktop | 73722c6 | U75 (PDF and media not yet) |
| The renames: eulock → eusafe, euclock → eutime | a7f78b7 | U80 |
| PDF pages in desktop euview (the system's poppler tools) | see git log, "euview on the desktop opens PDFs" | U75 |

Already fixed before this pass started: U5.

From here on this file says eusafe and eutime for what the items above call
eulock and euclock; the items themselves are left as written on the day.

**The sweep for F1–F6** was each round's main instruction. What it found
beyond the numbered items is in each commit message; in short: about thirty
silent failures in eumessages, ten in euhome, the same again across euclock,
euweather, eufiles, euview and eulock now end in a sentence on screen; editors
and half-set forms in euclock, euweather, eufiles, euview and eumessages
survive turning the phone and the process being ended; every list row that
had only a long press has a menu; every app has launcher shortcuts.

### Open: not built

- **U11, U12** published builds and an update channel for eubrowser, eumail,
  euoffice. Untouched: the biggest remaining item for anyone but Jim.
- **U81** eumail's own Google / Microsoft sign-in clients; **U82** phone
  telemetry off (only the false comment was corrected); **U83–U89, U92, U93**
  the layer apps' smaller items; **U125, U126**.
- **U14** "Make new recovery words": every key derives from the words, so it
  needs its own design. "Show my recovery words" is built.
- **U17** sending picture texts, and fetching a received one (the line in the
  conversation can only say one arrived). **U22** Signal group names (the
  messages carry only the group's key).
- **U32** real driving directions (the Google Maps hand-off is built).
- **U57** keep every stopwatch run by default: NOT changed, because the
  euclock redesign records Jim saying "don't need history of every
  stopwatch and timer by default".
- **U102** eumaps' interface in other languages: about 600 strings in 8
  files; several days plus the translations.
- A number keyboard for the full editor's time box (ui-core's
  `QuietField`). (**U114**, the vibration setting, is built: 2026-12-06,
  eutime Settings › "Vibrate when ringing", eutime's own ring only.
  **U116** is built, 2026-12-06, compiled and unit-tested, never on a
  device: the ring sound is one quiet row in the plain form of an alarm and
  of a countdown, in eumeter's editor and eutime's, wherever the host has a
  picker; its ✕ goes back to Random. "More" no longer lists it, since its
  entry could only show a row already on screen; the message stays behind
  "More".)
- euview: CSV cell editing, a larger edit limit. Desktop euview: audio /
  video, HEIC / AVIF. (Built 2026-12-06: picture crop on the phone; animated
  GIF / WebP playing on the desktop. "Use as…" was already there.)
- euhome: eumeter's own End for a gentle block still ends it at once (it is
  in `app/`). (Built 2026-12-06, compiled and unit-tested, never on a phone:
  eumeter's routine note now tells a blocking service that is switched on
  but not answering from one that is off, and says to switch “euhome · App
  blocking” off and on again under Accessibility: `Routines.blockNotKeptNote`,
  from euhome's answer and the Accessibility switch eumeter already reads.)
  (Built 2026-12-06, compiled and unit-tested, never run on a
  phone: "Test blocking…" and the battery-optimisation row under App
  blocking, and "Turn everything off" at the foot of euhome's page.)
- Part 6 (expected and absent) is otherwise as listed.

### Waiting on Jim

1. **eumaps:** should the list follow the map when panning in both cases, or
   never? Is Call / Website / Save on a second line under the strip
   acceptable (seven buttons don't fit a narrow phone)?

what both cases? use your judgement.
second line is better yes.

2. **euclock:** the gear now holds Data, Earlier runs and Arrange, which
   FAMILY_UI reserves for settings: keep, or another home? Keep every run by
   default after all?

   sure.
   
3. **euweather:** the graph now sits about a screen down, under the strip and
   the Now block (the Now block could fold). Picking out one model line is
   gone with "Compare models". The new plain labels want a look.
4. **eulock:** "phone PIN" was read as eulock's own PIN, not Android's screen
   lock.
5. **eumessages:** with Signal linked, Signal and eumessages both notify for
   one-to-one text: silence which? A one-to-one Signal picture lands in a
   second conversation for that person. Groups muted in Signal no longer
   appear. Offer the SMS role before picture texts can be fetched? A Signal
   message that can never be opened is now counted and let go (it was
   redelivered for ever).
6. **euview:** write access to Places folders, so pictures there can be
   deleted and rotated in place? **eufiles:** two permissions for a
   copy-progress notification? A menu on grid tiles too?
7. **euhome:** close eumeter's instant End for gentle blocks the same way?

## Device checks for Jim

Nothing here was run. First, what the builds of 2026-11-22 need seen on
hardware (each round's commit message has the detail):

- **eumessages:** read a thread, press Home, have a text sent to it: it must
  notify. Airplane mode: "Not sent", then Retry. Hand a text and a picture to
  WhatsApp. A real picture text as the SMS app. Save / share a picture.
  Search, tap a hit. Delete, Undo.
- **eulock:** first run (cancel the fingerprint prompt too). The PIN's time on
  the lock screen. Add a fingerprint in Android, then open with the PIN. The
  autofill sheet with a PIN. Export.
- **euclock:** an alarm in four taps and its chip. An assistant's "set an
  alarm" / "set a timer". Save above the keyboard. The red banner with
  notifications refused. A zone change.
- **euweather:** swipe against hold-and-drag on the graph. The widget staying
  on the home place. First run with location refused.
- **eufiles:** turn the phone mid-copy; cancel a big copy; attach one and
  several files from another app; WhatsApp files in Recent; New folder with a
  taken name.
- **euview:** type, press Home, end the app, reopen. The same for a PDF
  annotation. Rotate a camera photo.
- **euhome:** a 5-minute emergency wait across the screen going dark. App
  blocking switched off mid-block. Opening euhome cold.
- **eumaps:** first open with location refused; the filter line and Clear;
  Back through route, card, search; a navigation link from another app.
- **Desktop:** menu search for "weather", "clock", "password", "viewer";
  euview from the file manager twice (one process, two windows); type in a
  text file, kill euview, reopen.

Then the ones where reading could not settle the original finding:

- U6: a 5-minute emergency wait across a screen timeout.
- U20: the alarm time box's keyboard (letters or digits) and whether the
  keyboard covers Save.
- U46: Android's "Restricted setting" wall when granting euhome's accesses
  on a sideloaded build.
- U71: the PDF toolbar with unsaved changes on a narrow phone.
- U77: typing "weather", "clock", "password" in the desktop's app search
  before and after the keywords.
- U49: how far down today's high and low actually sit on your phone.
