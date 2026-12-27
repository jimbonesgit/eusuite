# Decisions waiting for Jim

Split out of [FOR_JIM.md](FOR_JIM.md) on 2026-12-17. Only questions and choices: what was built is in
[the updates](FOR_JIM_UPDATES.md), what to do is in [the transition](TRANSITION.md). Nothing here stops work: where
you say nothing, the answer named is the one in force.

## The ones that hold something up

| What it holds up | The decision |
|---|---|
| Telegram in eumessages | Register an app for an `api_id` ([developer steps, 6](DEVELOPER_STEPS.md#6-telegram-5-minutes)) |
| Opening a film on the TV from the phone | U9 |
| Passkeys on the computer | B14, number 1 |

## B. Answer these (a word each is enough)

**B1. eumail jumping out of the browser tab on Send** (not proved; these settle it):
1. Was the composer the pane at the bottom right, or opened into its own tab (⤢)?
2. Was eumail already open before its tab was opened in eubrowser, or started by the tab?
3. Did the window stay out, or flash out and come back? Any small dialog?
4. Once, or on every Send?
5. Is that account Gmail / IMAP?

**B2. Sent mail shown as unread:** where do you see it: in the Sent folder, or on a conversation's row in the
Inbox? (Fixed for the Sent folder today; a conversation row is a different place.)

**B3. Rooms, four choices I took** (say "fine" or name the number to change):
1. A deleted room's alarms, timers and reminders stop ringing until it is restored.
2. A shared room you host, then delete: your copy in that room's folder is still kept current (the others keep
   their room). Alternative: freeze the folder at the delete.
3. A deleted room's readable files (notes as text, exports, audio) stay as they were at the delete.
4. eufiles says of a deleted room "only its folder is left" and offers no Restore there.

**B4. Manage lists live rooms' metrics beside your own**, and the widget chooser lists rooms' tiles under room
sections. Should Manage show only what is outside rooms?

**B5. The emulator:** the rooms build has never been started on a phone or the emulator (the emulator hung and I
stopped it for your CPU). May I run that start-up check again (about 10 minutes of load)?

**B6. eusafe's suggested passwords** (built 14 December; say "fine" or name the number):
1. Reopening the list shows the held password as dots with Show, not in the clear (a list that opens by itself
   should not put a password on screen unasked). In the clear instead?
2. With eusafe in use, eubrowser's own password saving, filling and suggestion are off. Its filling of addresses
   and cards is left on, since eusafe keeps neither. Did "identities" mean those too?
3. There is no page in eusafe listing the sites whose length and symbols it remembers. Wanted?
4. A password changed through a suggestion leaves one restorable held entry in eusafe's Deleted. Fine, or quieter?
5. On the phone the autofill row reads "eusafe: fill, or suggest a password" and the choice is made in eusafe's
   sheet. A row of its own in Android's dropdown needs a device to check.
6. Suggestions are passwords only, no passphrases.

**B7. eusafe, the first build-out stage** (built 14 December: nine more kinds incl. Wi-Fi with a join code,
card, identity; favourites, tags, archive; the per-site page; password health). Choices I took, say if wrong:
1. "Old password" warnings are off by default (age alone is not a fault in a long random password); 1, 2, 3 or
   5 years can be chosen.
2. "Weak" means under 60 bits or one of the commonest passwords; the page shows the figures for each verdict.
3. A card's last four digits are not shown on the home row.
4. Closed folds on home are not remembered across restarts.
5. An entry another manager's export marks as archived still arrives in Deleted (to change with the imports).
6. Wi-Fi security choices: WPA, WPA3 only, WEP, Open.

**B8. eusafe tried hard** (14 December; the faults it found are fixed, list under [the updates](FOR_JIM_UPDATES.md#eusafe-tried-hard-what-it-found)).
Choices taken, say if wrong:
1. A device copies another device's lines into its own file when the vault folder has lost them (otherwise
   devices could disagree for good).
2. An address that is not a web address (`ssh://…`, `user:pass@host` with no `https://`) matches no site.
3. A sealed export naming more than 5 million key rounds is refused (it was 20 million; a hostile file could
   hold the computer for seconds).

Yours to say:
4. If the private copy is wiped and no vault folder is set, eusafe opens an empty vault without a word. Shall
   it keep a count and say "this vault had N entries"?
5. The desktop passphrase may be 8 characters until Argon2id is in (next but one). Raise it meanwhile?
6. Phone, eusafe in the background: Android does not say what is on the clipboard, and eusafe clears it anyway,
   perhaps something you copied elsewhere since. Clear regardless, or leave it when it cannot tell?
7. **The phone's eusafe has never been run by me**, only compiled. It needs a real phone before anyone's
   secrets go on it.

**B9. eusafe: Argon2id is in** (15 December; every typed passphrase or PIN is now stretched with Argon2id,
64 MiB, 3 passes; an old file still opens and is brought over at the next unlock). Yours to say:
1. It needed one library, Bouncy Castle (the phone app grows by about 4 MB). Fine?
2. Same cost on the phone (an estimated 0.6 to 1 s per unlock, 2 s on an old one), or lighter there?
3. **A 6-digit PIN is not strong, Argon2id or not.** The docs had said PIN guesses must be made on the phone;
   that was wrong and is corrected. Whoever can use the phone's key once can guess elsewhere, about 50 hours
   of one laptop core for all six digits. Three ways, pick any: (a) the phone's key works only while the phone
   is unlocked (closes most of it; the key is lost if you remove the screen lock, and the passphrase or the 24
   words are then needed); (b) a longer minimum PIN; (c) the set-up screen says what a short PIN is worth.
4. A backup of your computer taken before the change keeps the weaker form for ever; only changing the
   passphrase answers that. Shall eusafe say so once?

**B10. eusafe: imports and the recovery sheet** (15 December). Import reads the managers' own files (1Password
.1pux, Bitwarden .json, Proton Pass, KeePass XML, LastPass, NordPass, Dashlane, the browsers' CSVs), shows what
it would do before writing, and can be undone as a whole. The fixtures are hand-made to the documented formats:
**no file written by a real manager has been tried**, so try one of your own exports. Yours to say:
1. KeePass .kdbx and Bitwarden's password-protected export are refused (nothing on this machine to check a
   reader against). Build them once KeePassXC or the Bitwarden CLI is here to make test files?
2. The same login from a browser (named by site) and a manager (named by title) arrives as two entries.
   Treat same user + same site as the same login, whatever the name?
3. "Delete the export file" after an import is for good, not to the bin. Keep?
4. The recovery sheet has no QR of the words (a camera glance would take the vault). Stay without?
5. The sheet prints straight to the printer; "Save as a PDF file" is under More with a warning. Keep it or
   take it out?

**B11. eusafe fills cards and identities** (15 December; in eubrowser, run headless only, never looked at;
on the phone compiled only). Nothing is filled without a pick in eusafe's list; a card only on https; only
the frame you clicked in; never a field you cannot see. eubrowser's own address and card saving stand down
with its passwords. Yours to say:
1. Identities are offered on http pages too, cards never. Identities https only as well?
2. Bring eubrowser's saved cards into eusafe? It means eubrowser asking the system key ring for them.
   (Saved addresses can already be brought in: "Bring eubrowser's saved addresses into eusafe…".)
3. A card's security code is saved only if you tick a box in the save bar (off by default), and is filled
   when saved. Should it ever be filled, or only copied from eusafe?
4. Should eusafe's own window confirm a card's first fill on a site?
5. "Keep eubrowser's own password saving too" also keeps its address and card lists beside eusafe's. Should
   it cover passwords only?
6. A field counts as "in view" from 8×8 px and 30 % opaque. Stricter?
7. Phone: switch off eubrowser for Android's own address and card saving when eusafe is the autofill service?

**B12. eusafe keeps files with an entry** (15 December; desktop tested but never used in a window, phone
compiled only). A scan, a licence, a key file: sealed in the vault folder, opened with your own program from a
private copy that goes at lock. 1Password and KeePass imports now bring their files. Yours to say:
1. Limits: 100 MiB a file, 50 files an entry, 1 GiB a vault. Right?
2. Sizes are padded (up to about 12 % more space) so the folder does not show exact sizes. Keep?
3. Remove keeps the bytes and can be undone; "Erase for good" also exists. Keep both?
4. The encrypted export includes files by default. Right?
5. An opened copy can be edited and the edits are lost (the page says so). Make it read-only instead?
6. On the phone the vault stays open up to two minutes while a viewer is in front. Right?

**B13. eusafe's known-breach check** (15 December; off until you switch it on in eusafe's Settings). eusafe
still has no internet: eubrowser (desktop) or eusync (phone) fetches for it, and only the first 5 characters of
each password's hash leave the machine. **The real service has never been contacted**, only a stand-in on this
computer, so the first real "Check now" is yours; say if it reports nonsense. Yours to say:
1. Is eusync the right carrier on the phone?
2. Should eusync on the desktop carry it too, for people without eubrowser?
3. A finding shows on the pages only, no notification. Right?
4. Re-check every 30 days. Right?
5. The service can tell roughly how many different passwords you have. Ask for decoys too (more requests)?

**B14. eusafe passkeys** (15 December; desktop run headless against a real eubrowser, phone compiled only,
no real site ever registered with). Yours to say:
1. **The desktop way needs your yes.** Firefox's own passkey machinery cannot be answered from our layer, so
   for people with eusafe paired, eubrowser puts its own passkey functions over the page's. A page that looks
   hard can tell, or go round it, and then only reaches Firefox's own passkey prompt. Acceptable, or leave
   desktop passkeys to Firefox until there is a better way? (Off with "No passkeys from eusafe".)
2. Done 2026-12-15 (your word): the phone's two browser fingerprints (Chrome, Firefox) were compared with
   Google's published list in one fetch and both match exactly. Only those two browsers are believed; the list
   names 74 (Brave, Edge, Samsung, Vivaldi, DuckDuckGo, Chrome beta...). Say which others you want.
3. A sign-in is confirmed in the browser's panel only; making a passkey also asks in eusafe's window. Ask in
   eusafe for every sign-in too?
4. A second passkey for the same account on a site: keep both (now) or replace the older?

**B16. 1Password parity: what is still missing after sharing.** You (15 December): build the ones with the
highest value for the effort; item 10 agreed as not for us. Order I will take after sharing: a fresh-reader
vulnerability pass over all of eusafe, then 3 (codes brought over), 6 (travel mode), 5 (quick find), 4 (SSH),
7 (emergency access). Item 1: no other browsers needed (you, 15 December).
1. Other browsers and systems: 1Password fills in Chrome, Safari, Edge, on Windows, macOS, iPhone. eusafe fills
   only in eubrowser and Android. The largest gap.
2. An outside security audit. Theirs are published; ours has had none. Matters more than any feature.
3. Authenticator replacement, finished: bring codes over from Google Authenticator, Aegis, 2FAS; health says
   which of your sites offer two-step or passkeys (needs a carried list). Duo/Microsoft push approvals cannot be
   replaced: they need the company's server.
4. SSH keys served to the terminal and git signing; a command-line tool.
5. Quick find from anywhere (a global key), filling into desktop programs.
6. Travel mode (collections taken off a device for a border crossing).
7. Emergency access for a named person after a wait.
8. Passkeys: sign-in offered in the box itself, more key types.
9. Health extras: cards and passports about to expire.
10. Not for us unless you say: masked email, virtual cards, business single sign-on.

**B18. eusafe in the tray, locked or unlocked** (23 December; built on the computer, docs/EUSAFE.md §14.35).
**All answered 24 December: "all recommendations agreed".** 2: yes, off until chosen, Super+Shift+L. 3: yes, the
phone's tile is to be built (with the phone's work). 4: yes, the notification stays. 5: yes, and built the same
day: with filling, the SSH agent and the terminal command all off, closing the window locks, unless you set the
switch yourself, which is never overridden. One new question since, 6 below. As they were asked:
1. Answered 23 December: none of the three signs (dot, ring, tick). Built as you said: locked is the mark as it
   is, unlocked is the same mark with its arc of dots flipped about its right foot, as a padlock's shackle swings
   round. Nothing added. [The sheet](marks/eusafe-tray-states.png) shows it at 16, 22, 24 and 32 points. Two
   things to correct if you want: the open padlock is wider, so it is drawn about a fifth smaller to fit the
   square; and at a bar's small sizes its dots are thickened so they do not break up.
2. The key is off until you choose it in Settings, as quick find's is, because it writes the computer's keyboard
   settings. Its default is Super+Shift+L (beside the desktop's Super+L, which locks the screen). Keep it off by
   default with that combination? I recommend yes.
3. On the phone there is no quick lock outside the app: eusafe locks 30 seconds after you leave it, after its idle
   time, and by "Lock now" in home's gear menu; it has no notification and no quick-settings tile. Do you want a
   quick-settings tile "Lock eusafe" (it shows locked or unlocked and a tap locks; unlocking stays in the app,
   with the fingerprint)? It adds no permission and no notification. I recommend yes, as a small next piece;
   nothing was built on the phone today. Built on 24 December after your yes: the tile "Lock eusafe" is in the
   phone's quick-settings list to drag in. It says Unlocked or Locked, a tap locks, and a tap while locked opens
   eusafe at its lock (docs/EUSAFE.md §14.42).
4. Built since, by your word that what needs you must come to the front: eubrowser, ssh and the terminal command,
   finding eusafe locked, bring the small unlock box, and each question (allow a browser, a passkey, an SSH key,
   a secret for a command, a fill that asks) comes in a small window of its own over what you were in, with the
   keyboard. Where the desktop refuses, a notification "eusafe is waiting for you" brings it up when pressed. Is
   that notification wanted, or should eusafe then only wait? I recommend keeping it: a question nobody sees
   runs out and the login or the command fails without a word.
5. Closing the window leaves eusafe in the tray as it was, so an unlocked eusafe stays unlocked (your words: a
   quick option to lock or unlock as the user desires), until its idle time, the screen lock or sleep. The idle
   time counts any use of the computer, so while you work it stays open. "Closing the window locks it" is a
   switch in Settings, off. Should it be on by default for someone with eubrowser's filling, the SSH agent and
   the terminal command all off (for them an unlocked eusafe with no window serves only quick find)? I recommend
   yes; it is off for everyone as built.
6. New, 24 December, from a fresh reader's hostile pass: on the computer, eusafe in the tray stays unlocked for
   as long as the computer is being used at all, because its idle time counts any use of the computer (as
   1Password's does), and locks only with the screen, with sleep, or by your hand. With eubrowser's filling on,
   that means a whole working day unlocked after one passphrase in the morning. Do you want eusafe to count its
   OWN use as well while its window is closed: no use of eusafe itself (its window, a login filled, an SSH
   signature, a command's secret) for a time locks it, whatever else you do on the computer? I recommend yes, on
   by default at one hour, with "only with the screen and sleep" as a choice in Settings beside it; unlocking is
   one passphrase in the small box. Nothing of this is built.

**B19. eusafe and eusync between your phone and computer** (23 December, after the hand-over that needed three
pressed syncs; fixed, docs/EUSAFE.md §14.36; say "fine" or name the number):
1. A password you change is not sent at once: eusafe has never asked eusync on a save. It leaves with eusync's
   next run on that device (15 minutes on the phone, later when Android holds it back) and arrives with the other
   device's next run, so up to about half an hour without pressing Quick sync on each. Should every save ask
   eusync to carry the vault now, as "Keep it with eusync" does? It costs one short run a save (several saves
   close together make one), no permission, nothing standing. I recommend yes: a changed password that is on one
   device only is the thing the vault's copy elsewhere is for.
2. While a hand-over waits, each device asks eusync every 10 seconds (every 20 after three quiet minutes), and
   each ask looks into about six folders on Drive. It could be one small request by asking Drive's changes feed
   first, as the timed look does. That needs a new word between eusafe and eusync, and an older eusync would
   answer it by doing nothing, so both must be updated first. I recommend leaving it: a hand-over is a few
   minutes, a few times in a phone's life.
3. To try a hand-over between a phone and a computer here before you do (the emulator's eusafe and eusync
   against a stand-in for Drive, a computer's two programs in a throwaway home), the phone's eusync needs a way,
   in debug builds only, to use a made-up sign-in and a stand-in address on the computer in place of Google's.
   Release builds would not hold it. I recommend yes: it is the one test that would have caught 23 December, and
   every other phone-and-computer path of eusync has the same gap.

   **Answered 23 Dec ("all recs ok"):** 1 yes, built: every save asks eusync by itself, and eusafe asks once at
   each unlock so the other device's change is fetched when you open it; quiet where eusync is absent or carries
   no record (docs/EUSAFE.md §14.38). 2 stays as it is. 3 yes, built, in debug builds only
   (docs/EUSYNC_SPEC.md §16).

**B20. eusafe's passkeys: made checked, and eusafe's own name** (23 December, after your Google passkey showed as
"iCloud Keychain … can only be used with a password"; built on the computer, docs/EUSAFE.md §14.37).
**All answered 24 December: "all recommendations agreed".** 1: you left it to us ("i am honestly ignorant and
prefer you to think and research and decide what is best for us"), and it is decided: not now. eusafe's value is
proposed to the public list at the wider release, after you have remade a passkey with this build and seen it
work; nothing is sent before. 2: yes, no passkey without the proof. 3: yes, "Sign in without the check" stays
until yours is remade. 4: yes, two minutes. 5: yes, a page's own passkey list is built next, after the phone.
As they were asked:
1. eusafe now tells sites which model made a passkey, with a value of its own
   (`0b200d29-d2bb-435e-9238-e37db822e0dd`), in place of zeros that a site read as another maker's. Sites take the
   name and icon they show from a public list on GitHub (passkeydeveloper/passkey-authenticator-aaguids). Until
   eusafe is in it, a site shows a generic word or "unknown". Getting in means a public pull request under the
   project's name with three things: that value, the name "eusafe", and a small icon in light and dark (the
   mark is yours, so the icon needs your word). Nothing was sent. Shall it be proposed, and with which icon? I
   recommend yes, with the mark as it is, after you have made a passkey with this build and seen it work.
2. Where a site only prefers that you are checked and you do not type the passphrase, eusafe makes no passkey
   at all (before, it made one that then needed your password, without saying so). Keep that? I recommend yes.
3. A passkey from before today (yours for Google) can still sign in without the passphrase where the site only
   prefers the check: the box offers "Sign in without the check" and says the site will ask for your password
   as well. Keep that way round, or always ask the passphrase? I recommend keeping it until you have remade
   that passkey; it can go afterwards.
4. Each sign-in with a passkey now asks your passphrase in the small box, unless you unlocked or typed it in
   the last two minutes. Is two minutes right? Longer is fewer boxes and a weaker "checked". I recommend two
   minutes on the computer; on the phone the fingerprint makes it a touch.
5. Passkeys in a page's own autofill list (the kind that appears in the username field) are not eusafe's yet:
   the site's "sign in with a passkey" button is. Build it next? I recommend yes, after the phone.

**B21. Filling on the phone** (23 December, rebuilt after it failed on your phone; docs/EUSAFE.md §14.39).
**1 to 6 answered 24 December: "all recs good".** 1: as built, off only while eusafe is the phone's autofill
service. 2: yes, Firefox's own cards and addresses in eubrowser go off the same way; to be built. 3: yes, eusafe
may see which apps can be opened. 4: yes, 30 seconds. 5: yes, and built (below). 6: nothing to decide. 7 to 10
came after that answer and are still yours to correct. As they were asked:
1. eubrowser's own passwords (Firefox's) are off on the phone only while eusafe is the phone's autofill service,
   and a switch on eubrowser's Passwords page turns them either way for good. You said they should be off "when
   eusafe for passwords is set up", so that is what is built. Should they be off for everybody always, also for
   somebody without eusafe, who would then have no password saving in eubrowser until they switch it on? I
   recommend as built.
2. Firefox's own filling of cards and addresses in eubrowser on the phone is left on, as Firefox ships it. eusafe
   fills cards and identities too. Should those be off in the same way? I recommend yes, as the next small piece;
   not done today because you named passwords.
3. To name the asking app truthfully and to notice two apps with one name, eusafe now sees which apps on the
   phone can be opened (a line in its manifest; not a permission, nothing is asked, and eusafe has no internet).
   Is that acceptable? I recommend yes: without it a name match cannot be offered safely. Say no and the name
   rule goes; the verified link and the id rule stay.
4. An unlock made for a fill keeps eusafe open for filling for 30 seconds after the prompt has gone (the same
   half minute as leaving eusafe's own screen), so the password page after a user name page asks nothing more.
   1Password keeps it for minutes. Should it be longer, or follow "Lock by itself after"? I recommend 30 seconds.
5. Built on 24 December, as recommended: a login saved for an app's id alone, without who signed the app, no
   longer counts for that app by itself. At the next fill there it is shown as a suggestion with the reason, and
   "Fill and remember this app" keeps it with the app's signer from then on. Say if you would rather it stayed
   as it was.
6. On your Samsung, Samsung Pass may show beside eusafe. To take it out: Settings, General management, Passwords,
   passkeys and autofill: choose eusafe as the preferred service and switch Samsung Pass off under additional
   services. Tell me if anything of Samsung's still shows in a login box after that.

7. A second hostile reading of the phone's filling found real holes (docs/EUSAFE.md §14.41); they are closed.
   Two of the fixes change what you see, so they are yours to correct. First: eusafe now locks when the phone's
   screen goes off, its own screen too. Until now, screen off and on again within half a minute left it open. Is
   that right for you, or should eusafe's own screen keep its half minute across a screen that went off? I
   recommend as built: nobody reads a screen that is off, and the finger opens it again.
8. Second: the unlock and fill prompts now take no tap while another app draws anything over the screen (a chat
   bubble, a floating button, a screen filter), and say so. That closes a real trick, covering eusafe's warning
   and leaving its button bare. I could not try it on One UI: if something of Samsung's own (an edge panel's
   handle) counts as another app there, the prompt will say "Another app is drawing over the screen" until that is
   closed. Tell me if you see that line with nothing of yours open. The stronger way, hiding other apps' windows
   while a screen of eusafe is up, needs an Android permission (granted at install, never asked of you, gives
   eusafe sight of nothing). Answered 24 December ("all recs good, yes to … the permission") and built the same
   day: eusafe now holds that permission, and on Android 12 and later nothing of another app is drawn
   over eusafe at all (docs/EUSAFE.md §14.42).
9. Samsung Internet on your phone is now believed as a browser because it came with the phone (nobody can install
   another app under the id of one the phone came with), so eusafe matches page by page there as in Chrome. A
   browser installed later that is neither Chrome nor Firefox nor eubrowser (Brave, Edge, Vivaldi, DuckDuckGo)
   stays "eusafe cannot check which page asks": every fill there is asked about and a saved login asks you to
   check the site's address. To believe those too, eusafe needs their signing certificates, which Google
   publishes in one list. Reading that list once means this computer contacts gstatic.com once (not the phone,
   not eusafe). Should I fetch it and add the browsers you name? I recommend yes for the ones you use, and no
   guessing otherwise. Which do you use on the phone besides eubrowser?
10. Passkeys on the phone now follow the computer's rules (docs/EUSAFE.md §14.42): the check is asked where a
   site requires or prefers it, no passkey is made without it, and "Sign in without the check" is only for a
   passkey made unchecked before. On the computer a proof counts for two minutes (your yes to B20.4). On the
   phone I built one minute: the proof there is your finger, so it need not be stretched, and a minute is how
   long the phone keeps eusafe open while you pick the passkey in Android's list, so you are not asked twice in
   a row. Shorter would ask twice at every sign-in; longer serves nothing. Is one minute right? I recommend yes.
11. **eusafe on the phone carried four permissions nobody asked for** (found 24 December in the built app;
   docs/EUSAFE.md §14.43). A library eusafe uses for one thing, the six-hourly timetable of the sealed backups,
   adds them to any app that uses it: keep the phone awake, see the network's state, run in the foreground,
   start with the phone. They were in every eusafe built since 18 November, the six releases of 20 to 23
   December included, and nothing in eusafe's source or on its store page showed them. None is the internet.
   Three are taken out (eusafe never used them for the backups), and a check now stops a release whose eusafe
   lists anything outside a written list. **The fourth is yours: "start with the phone".** What it is for:
   after a restart the timetable is gone, and with this permission Android wakes eusafe once when the phone has
   started, so it can put the timetable back. It lets eusafe see or reach nothing. Without it the backups come
   back only when eusafe next starts for another reason: you open it, you tap a login box it fills, you use its
   tile, or another family app asks it something. Somebody who restarts the phone and does none of these gets
   no sealed backup until they do, with nothing said. If you say nothing it stays, as it has been, and the
   store page now names it. I recommend keeping it: a backup that stops without a word is the worse fault, and
   eumeter, eutime and eusync hold the same one so that what they do goes on after a restart. Say "take it out" and it goes with one line.
12. With "see the network's state" gone, eusafe's own slim status strip (the one an app draws while your clock
   is hidden) no longer shows the Wi-Fi mark; battery, signal and airplane mode stay. It only ever showed there
   because of the permission nobody had asked for. The strip already has no Wi-Fi mark in eucalendar, eufiles,
   eumusic, eureferences, eustudio, eutime and euview, for the same reason; eumeter has it because
   euhome tells it. Should euhome tell every family app's strip, so the mark is everywhere with no app holding
   a network permission for it? It means each of those apps may ask euhome that one thing (the family's own
   door, signed apps only; a line in each app's manifest). I recommend yes, as one small family piece; not built,
   because it changes eight apps and adds a line of permission to each.

B15 (sharing) and B17 (the fresh reader's attack) asked nothing more: they are in [the updates](FOR_JIM_UPDATES.md).

**B22. The old debug key's family rights** (24 December; you: "Don't drop it yet, a couple users haven't been
migrated yet"). Kept, and nothing was changed. What it leaves open: an app signed with a copy of the building
machine's Android debug key still counts as family on a phone (docs/EUSAFE.md §14.46, point 1). The change for the
day, the exact command and what to try are written in docs/EUINSTALLER.md ("One key: the day the old key is
dropped"). **Waiting on you: say when everyone is on the release-signed apps.** Until then the answer in force is
"keep".

**B23. After the sixth read of eusafe** (25 December; docs/EUSAFE.md §14.48). Three things were chosen and
built; each is for correcting. Say nothing and they stand.

1. *Two shared collections that hold an entry under one id: which is shown?* Built: the one you moved there
   yourself (your own vault says so, and nobody else can write that), and where your vault says nothing,
   neither, with both collections named. The reader proposed "the collection you joined first"; that can be
   arranged by whoever made the older collection, so it was not used. The cost of what is built: someone who can
   write into one collection you joined can make an entry of another disappear from your list (never read it,
   never replace it), and you are told at once. **I recommend keeping it:** an entry that hides loudly is better
   than one that is quietly replaced.
2. *The plain CSV export and spreadsheets.* Built: a cell that a spreadsheet would run as a formula (it begins
   with = + - or @) is written with a ' before it, and eusafe takes it off again when it reads the file. Another
   password manager reading that file keeps the ': a password of yours that begins with one of those signs
   arrives there with a ' in front. The page where the export is made says so. **I recommend keeping it**; the
   other choice is a file that can run a formula on whoever opens it in a spreadsheet.
3. *The release check now reads more of a built app, and only eusafe has a written list for it.* Would you
   like every phone app to get its list, written as the app is today, so that a change is caught at release?
   Nothing would change in any app. What the lists would record as they stand: eumeter lets the system back it
   up through its own backup agent; euoffice and eutube let the system back them up; eubrowser, eumail and
   eutube allow unencrypted connections (their engines'). **I recommend yes to the lists**, and that you say
   separately whether euoffice and eutube should stop being backed up by the system (a manifest line each;
   not changed).

**B24. eusafe on the computer, four choices taken in the fifth read's fixes** (25 December; docs/EUSAFE.md §14.49;
say "fine" or name the number):
1. The desktop's key for quick find, pressed while eusafe is open but put away (window closed, icon in the tray),
   now asks you to unlock first. Any program can send that same request, and before, Enter then copied the first
   password. With eusafe's window on screen, or eusafe already locked, nothing changes. Recommended: keep. The
   alternative is quick find coming up unlocked from the key as before, with only Enter's short wait as the guard.
2. Quit pressed in the tray's menu by another program, or asked over the family's socket (an update of eusafe asks
   this way), still ends eusafe, and the next start now tells you when and how. Recommended: keep; a program of
   your account can end eusafe anyway, so refusing would only break the updater.
3. When eusafe's settings file is not its own newest writing (changed from outside, or an older copy put back),
   every switch in it now goes off: the allowed browsers, the SSH agent and the terminal command as before, and now
   also offer to save, the list under a box, suggestions, forms and passkeys. You are told and switch on what you
   use. Recommended: keep.
4. On a desktop whose tray is drawn by a program eusafe does not know (not GNOME, KDE, Cinnamon, Xfce, LXQt, MATE,
   Budgie or waybar), every press on the tray's Open counts as from outside, so eusafe comes up locked. Recommended:
   keep, and add a panel's name when someone meets it.

**B25. DECIDED (Jim, 25 December: both as recommended). eusafe on the computer, two choices from the seventh read's
fixes** (docs/EUSAFE.md §14.50). Nothing left to answer:
1. `ssh` or `git` run inside a container (Docker, toolbox, a Flatpak terminal) that was given eusafe's agent gets no
   keys any more. In there any program can carry any name, so eusafe's question could not say truly who asks.
   They stay refused. (The other way was a question at every single signature that says eusafe cannot name the program.)
2. While your vault can only be read (a newer eusafe wrote it, or the disk is full), switching something off in
   eusafe's Settings holds until eusafe is quit, and switching something on is refused, both said. It stays so.
   (The other way was everything off at every start until eusafe is updated.)

**B26. DECIDED (Jim, 25 December: both as recommended). eusafe, two choices taken in the seventh read's fixes**
(docs/EUSAFE.md §14.51).

1. *Columns eusafe does not know, when you bring in a file.* Built: they come in hidden (dots until Show, not found by
   searching), harmless ones like "Company" too, because eusafe cannot tell. **I recommend keeping it:** a card number
   in the open is worse than a company name behind dots.
2. *Several web addresses of one login in Bitwarden's CSV.* Bitwarden puts commas between them, and an address may hold
   a comma itself. Built: the first is used for filling, the rest is kept as text in the entry. Its .json file has no such
   trouble. **I recommend keeping it.**

## 1. Decisions

Each line says what happens if you say nothing. Since 7 December ("better to build ahead, tell me what
you did so i can correct small things") the ordinary ones are built on my best reasoning and marked
**Built**: those are for correcting, not answering. Answer by number
("T2 join, H4 yes") or in your own words.

### eumeter tiles (`docs/TILE_COLOUR_CHANNELS.md`)

| # | Question | If you say nothing |
|---|---|---|
| T1 | An ingredient dropped on a channel's heading: replace what the channel followed, or join it? | Replaces; Undo brings it back. |
| T2 | Offer standing notes under "Not on a tile"? | **Built 7 Dec:** standing notes are offered under "Not on a tile". |
| T3 | On a compound tile, "entries / total / freshness" read all its metrics together. Right meaning? | Yes; one member alone is "of another tile". |
| T4 | Should the home-screen widget show a compound tile's own look? | **Built 7 Dec:** the widget shows a compound tile's own look. |
| T5 | Data page, yes/no metrics: "yes for / no for" counts from the newest entry, so an entry repeating the answer restarts it. Count from when the answer last changed? | **Built 7 Dec:** counts from when the answer last changed; the sentence behind the figure says so. |
| T6 | Data page, by period: "Last" was showing the period's oldest entry; it now shows the newest. Right? | Newest. |
| T7 | The same "rows behind" for a session's "During it" line and for period reports (about half a day each)? | **Built 7 Dec:** a session's "During it" line and period reports open the rows behind them (phone and computer). |

### eutube (`docs/EUTUBE.md` "Open questions", `eutube/docs/remote.md` §7 and §12, `eutube/docs/sources.md` §6)

| # | Question | If you say nothing |
|---|---|---|
| U1 | After the first run, what next: settings and menus, sign-in with subscriptions and history, or background play and picture-in-picture? | **Built 7 Dec (phone):** settings, a channel's page, background play as a service. Sign-in not built. |
| U2 | Keep SmartTube's defaults on the phone: the next video plays by itself, and SponsorBlock is on (it asks SponsorBlock's server about each video opened)? | Kept; both are one tap in the player. |
| U3 | The remote: any http(s) media address over our own carrier, or YouTube only? The pairing code compared, not typed? Pairing only while the TV's settings are open? The TV announcing itself on the network while on? | As built: any address, compared, settings open, announces. |
| U4 | Should the link to a TV stay while the phone does other things? Should the computer be a remote too? | Stays (a notification with controls); computer: not built. |
| U5 | Your own sources: fetch only when opened, or also in the background? http as well as https? A "Follow" button that adds a channel's feed? | **Built 7 Dec:** fetched only when opened; http accepted; a Follow button on a channel's page. |
| U6 | May a phone open the TV interface from a setting (phone plugged into a television)? | No setting. |
| U7 | The mark also in the corner of SmartTube's home screen? SmartTube's donation addresses in About? Keep "Enable voice search" (it installs SmartTube's bridge app)? | Corner empty; About as it is; voice search kept. |
| U8 | How it is given out, and under which key. | Not given out. |
| U9 | May the linked phone tell the TV to open a film (a service's name and a title's number, nothing else)? It widens what the TV accepts. | Not built: open it on the TV itself. |

### eustudio (`docs/EUSTUDIO.md`)

| # | Question | If you say nothing |
|---|---|---|
| S1 | A plain click on a note: choose it, or remove it as now? | **Built 7 Dec:** a plain click chooses; the pencil (or Alt) draws and removes. |
| S2 | The helper inside the window (start one, show its words, hand it what is selected), or only beside it? | Only beside it. |
| S3 | What next: the editor as tiles, effects, audio tracks, drawing a melody, a phone version? | **Built 7 Dec, unheard:** effects, audio clips in the project, drawing a melody in a key and scale. No tiles editor, no phone. |

### eureferences (`docs/EUREFERENCES.md`)

| # | Question | If you say nothing |
|---|---|---|
| R1 | ~~Your Zotero, read once?~~ Yes, 16 December. | **Done:** 4,829 works, none tied to a wrong one. `docs/EUREFERENCES.md`, "The real library". |
| R2 | Which public sources to check works against, and does Crossref get a contact address (theirs is faster with one)? | None contacted; no address sent. |
| R3 | Styles written by hand (six now), or read from CSL style files as Zotero does? | By hand. |
| R4 | ~~Our own library?~~ | A plain file of its own (CSL-JSON, which Zotero also reads). |
| R5 | ~~Where it shows first?~~ | A small window of its own, built 16 December; inside euoffice on the computer, built 19 December. |
| R6 | Build the Word and Google Docs add-ons? | Decided 19 Dec: "word and googl doc add ons go to developer tasks". Your part is [developer steps, 14](DEVELOPER_STEPS.md#14-eureferences-in-word-and-google-docs-30-minutes-to-try-both-on-your-own-documents-the-stores-later); the add-ons themselves were built on 19 Dec ("build the add-ons now so i can sideload them"). |
| R7 | In euoffice, Style rewrites every live citation, also one you changed by hand (the editor does not say which were), as Collabora's own Zotero refresh does. | Rewrites them; a citation set to "don't update" in Zotero is kept. |
| R8 | ~~Should arXiv be asked as well as Crossref by "Look for published versions"?~~ | **Yes** (24 December: "all four recommendations agreed"). Switched on the same day: the arXiv number to `export.arxiv.org`, the DOI to Crossref, one request per preprint at the one that keeps it, both named before the press. Its answer's shape is from memory, so one it does not expect is said plainly and nothing is concluded. |
| R9 | ~~Should the look for published versions ever run by itself, for example monthly?~~ | **No** (24 December): by your press only. |
| R10 | ~~More records to ask (bioRxiv's own, Europe PMC, OpenAlex)?~~ | **Not now** (24 December): wait until a real library shows what Crossref and arXiv miss. |
| R11 | ~~A pair the data states is made one at once with Undo; a pair found by rule is always asked. Keep that?~~ | **Yes** (24 December). |

### euhome and routines (`docs/ROUTINES.md` §11.1a)

| # | Question | If you say nothing |
|---|---|---|
| H1 | "Turn everything off" also switches off the lock / power-menu service, which watches nothing? | Yes: the name says everything. |
| H2 | "Turn everything off" is refused while a block runs? | Yes, or it would be a way round the block. |
| H3 | Test blocking opens the sample app itself? | Yes: 20 seconds is too short to find it by hand. |
| H4 | eumeter's own End still ends a gentle block at once. Close it the way euhome's is closed? | **Built 7 Dec:** eumeter's End on a gentle block asks through euhome, as euhome's own does. |
| H5 | "When something is recorded" and the other new triggers fire only on the device where it happened, not for entries arriving by sync. Right? | Yes, or a sync would set off a burst of routines. |
| H6 | An entry a routine records may start another routine (never itself, at most 4 deep). Or should routine-written entries start nothing? | Chaining kept. |
| H7 | More triggers: a metric crossing a level as its own trigger, "any metric recorded", entering or leaving a room, euhome's first unlock, weather from euweather. | **Built 7 Dec:** a level crossed, anything recorded, entering or leaving a room, weather from euweather. Not built: euhome's first unlock. |

### eutime

| # | Question | If you say nothing |
|---|---|---|
| C0 | An alarm's "More" no longer lists Ring sound, now that its row is always in view. Keep a second entry there anyway? | Kept out. |
| C1 | Keep every stopwatch run by default? You said "sure" on 21 November, and earlier "don't need history of every stopwatch and timer by default". | Off by default; the switch is there. |

### euview and eufiles

| # | Question | If you say nothing |
|---|---|---|
| V1 | A cropped JPEG is written once at quality 95 and keeps dates, camera, shot and place, not maker notes. Fine? | Yes. |
| V2 | euview: write access to the Places folders, so pictures there can be deleted and rotated in place? | No extra access. |
| V3 | eufiles: 7z / RAR and the like (needs a library); double-click to open; "Open with" default. | Not built. |
| V5 | eufiles: Remove from Recent hides the row in eufiles only and never rewrites the system's own recent list. Fine? Move to… / Copy to… sit in the row menu's main part, not behind More. Fine? | Both as built. |
| V4 | The seven older questions on device folders, Drive and Dropbox: `docs/FILES_ROADMAP.md` §8. | Nothing built on them. |

### eusafe and locked rooms (`docs/EUSAFE.md` §12)

| # | Question | If you say nothing |
|---|---|---|
| L1 | How deep the phone's lock goes: an honest gate, or a database per room? | Locked rooms stay unbuilt. |
| L2 | May a locked room's name show on its door, or does the door say "Locked room"? | — |
| L3 | A locked room's reminder says "Reminder in <room>" with no text? | — |
| L4 | A vetted library (Tink) for the public-key parts, when they come. This also holds back the device link's unlock and no-server sync. | Not built. |
| L5 | "Make new recovery words" needs its own design: wanted? | Only "Show my recovery words". |

### eubooks (`docs/EUBOOKS.md`)

| # | Question | If you say nothing |
|---|---|---|
| B1 | A real export from you (one book's Export notebook from the Kindle app, and My Clippings.txt if you have an e-reader) would settle most open points. | Tested on invented samples only. |
| B2 | Watch Downloads by default on the desktop for people who chose a Kindle app? | Off until switched on. |
| B3 | A helper you run in your own browser on your own notebook page, to save every book's highlights at once? | **Decided 19 Dec: built, off until switched on** (Jim: "yes build b3 behind a switch, off by default. include it in the transition guide as the usage"). Bring your Kindle › More › "All books at once from Kindle in a browser"; the transition guide's step 7 uses it. |
| B4 | The library's place: `~/Documents/eubooks/`? | That place. |
| B5 | A volume key held down in a book: one page, or page after page while it is held? | **Built 27 Dec:** one press is one page, however long it is held. |

### eumessages, eumail, euoffice

| # | Question | If you say nothing |
|---|---|---|
| M1 | With Signal linked, Signal and eumessages both notify for a one-to-one text: silence which? | Both notify. |
| M2 | eumail phone: switch push on for accounts that already exist? Ask for "Alarms & reminders" (send later to the minute)? | New accounts only; not asked. |
| M3 | eumail's own Google sign-in (about 20 minutes in Google's console), or app passwords? | **Decided 18 Dec: Google sign-in** (Jim: "i do want gmail support in eumail mobile of course"). External and In production; what that means (the warning, at most 100 accounts until Google verifies eumail) and the steps: [developer steps, 3](DEVELOPER_STEPS.md#3-register-eumail-with-google-20-minutes). App passwords stay as the way that always works. |
| M4 | euoffice: Excel's three conversion switches; which of `docs/EUOFFICE.md` §6 to take after a first try. | Upstream's behaviour. |
| M5 | eumail on the computer: should a click on an account's row open its Inbox, not Thunderbird's account page? | **Answered by default, 2026/12/23:** Thunderbird's page stays; the Inbox is the first row under the account. |
| M6 | eumail on the computer: Archives and Templates are left out of a folded account's unread figure, with spam, bin, drafts and sent. Keep them out? | **Answered by default, 2026/12/23:** kept out; mail there was put away by you. |
| M7 | eumail on the phone: an account wearing one of Thunderbird's amber, orange or deep orange takes a family colour once, even if you had picked it by hand (the two cannot be told apart). Fine? | **Answered by default, 2026/12/23:** yes, once; what you pick afterwards stays. |
| M8 | eumail on the phone: should a folder that is spam only by its name also become the account's Spam folder, so "mark as spam" moves mail there? | **Answered by default, 2026/12/23:** no; it is only left out of the unread figures. Where mail goes is not changed unasked. |
| M9 | eumail on the computer: "Spam of every account together" (the folder list's ⋯ menu) holds the folders a server or Thunderbird marks as spam. A folder that is spam only by its name is not in it (it is under its account, quiet). Mark such a folder as the account's spam folder, so it is in there too? | **Answered by default, 2026/12/23:** no; marking it also makes Thunderbird move mail it judges junk into it. Say so if you want it. |
| M10 | eumail: a colour you chose for an account can be too dark to see on the dark ground (#123456 on the phone's drawer was all but invisible), or too light on a light one. Draw it adjusted so it can be seen, and leave what you chose as you chose it? | **Answered by default, 2026/12/23:** yes, on the phone and the computer alike. It is drawn nearer the light (or the dark) only as far as it takes to stand out 3 to 1; the account keeps the colour exactly as chosen and its settings show that one. A colour that can already be seen is drawn untouched. Say so if a chosen colour should always be drawn exactly. |

### eukeyboard (`docs/EUKEYBOARD.md` §19 to §22)

| # | Question | If you say nothing |
|---|---|---|
| K1 | On the Japanese 12 keys, the top left key: language (ours) or undo (Gboard's)? | **Decided 24 Dec:** it stays the language key. |
| K2 | Do the mistakes you often correct travel under the same "Carry with eusync" switch as your words? | **Decided 24 Dec:** yes, one switch. |
| K3 | Holding a word and sliding along the strip no longer picks from the further suggestions; only sliding up into them does. | **Decided 24 Dec:** kept. |
| K4 | A rōmaji sentence never starts with a capital by itself; shift still gives one. | **Decided 24 Dec:** kept. |
| K5 | Emoji search needs HeliBoard's English and French emoji dictionaries, which are not in the app. Download them? | **Decided 24 Dec:** yes, once (fetched and pinned the same day; Unicode License V3 and AGPL-3.0, their notice is in the app; `docs/EUKEYBOARD.md` §22). Anything else from the network needs your word again. |
| K6 | French offered a next word only from your own typing: the French dictionary inside eukeyboard carried no word pairs. Read HeliBoard's dictionaries page once, and download its French dictionary that has them? | **Decided 25 Dec:** yes to both ("yes read the dictionaries page once", "yes download the french dictionary"). One file fetched once and pinned (5,011,226 bytes, word lists under CC BY 4.0, its credit on the licences page); it takes the place of the one of 2014. `docs/EUKEYBOARD.md` §23.1. Anything else from the network needs your word again. |

### The family as a whole

| # | Question | If you say nothing |
|---|---|---|
| F1 | One shared runtime, one class archive and process groups for the desktop apps: decided 27 November (`docs/SHARED_RUNTIME.md`), not built; it is large and touches every package. Build it now? | Each app keeps its own runtime. |
| F2 | Should eumeter know people, or only hold links to eumessages threads? A calendar as a family app? (`docs/INTEGRATION.md` §11) | Neither built. |
| F3 | Device link: one computer, or several? | One. |
| F4 | Grouped settings in eusafe and euhome too? | **Built 7 Dec:** eusafe's and euhome's settings are in groups with search. |
| F6 | eumail's translator takes Mozilla's language lists over HTTPS without checking Mozilla's signature on them (Thunderbird's checking code only speaks to Thunderbird's server; `docs/EUMAIL.md` §14). Each file is checked against the list. Acceptable, or should translating wait for a checked list? | Stays as built: on, automatic. |
| F5 | Published builds and an update channel for eubrowser, eumail, euoffice, eutube (under jimbonesgit). The biggest missing piece for anyone but you. | **Decided 18 Dec: publish** (Jim: "publish the whole open access stuff in the jimbonesgit to make fully public, and let potential online users … use things or see how things are progressing"). The source with its history at github.com/jimbonesgit/eusuite (`scripts/publish-source.sh`) and releases of every app (`scripts/publish-release.sh`), both run by Jim: [developer steps, 7 and 10](DEVELOPER_STEPS.md#7-publish-the-source-20-minutes). Still open: an update channel inside the apps (users check the Releases page), and eutube's phone build in a release form. |
| F7 | A lone "—" where a cell of a table or a figure is empty. | **Answered 22 Dec:** it stays, as the mark for "nothing here". |
| F8 | The readable files eumeter writes into your record folder had dashes in their headings and lines. | **Done 22 Dec** (Jim: "the left undone stuff should be closed up"): reworded as sentences; each file is rewritten once, and a dash put back by a phone on an older build is left until the file's content changes. |
