# For Jim: start here

Last updated 2026-12-17. Five short lists, then the detail for whoever wants it.

## What you asked for and did not get

Every request since 16 November was checked against the code: 228 of them, 38 not as you asked or not provable.
They are worked through from the top. A row leaves this list only when the program does what you said, on every
device it is for. "Built" means built and tested here; it is on your devices after the next install.

| What you asked | Where it stands |
|---|---|
| euweather: places to the right, no new place or map on the left (5 times) | Built, phone and desktop |
| eumeter's own tabs in another app's window (6 dates) | Built, and followed there and back in the packaged apps: eumeter, euoffice, eusync and eustudio. Needs eushell/install.sh. eusafe does not: see the question below the table |
| euoffice: what lies past a slide's edge: seen, scrolled to, moved (3 points) | Built on the desktop and the phone. The phone's has not been seen running |
| euoffice: the load wheel for a minute after a show | Built |
| euoffice: deleted things still on the slide | A likely cause is mended (changes off the slide were never redrawn). Not proved: I could not make it happen |
| eumusic (3 times) | First version for the phone built. Not yet tried against Spotify or YouTube |
| Dates year/month/day everywhere | Built |
| Each app's line as it opens ("know thy weather") | Built in every phone app |
| Tones by day and season that can be seen | Built on the computer in every app. euoffice's phone build has them too (2026-12-17; not yet seen on a phone). On the phone not yet in eumail and eubrowser |
| One Java for all the desktop apps (you agreed 27 November) | Built: 2.3 GB on disk becomes 0.4 GB, a quarter less memory. Comes with the next ./install-desktop.sh |
| euoffice on the phone as good as on the desktop (twice) | The same work is in the phone's build. Not seen running |
| euoffice: the document flashing away with grey lines, jumpy zoom, jumpy loading | Built on the desktop and the phone. Measured: no empty or grey frame, and what is under the pointer stays there. Not seen on a phone |
| euoffice: comments on the phone | Built. They loaded, but touching the marked words opened nothing; now it does, in text, sheets and slides. Not seen on a phone |
| WhatsApp on the phone through its web page (twice) | Built. Only tried on a stand-in page: it needs you to link it once (eumessages › Settings) |
| Reactions, editing, unsending, and whether a message was read | Built for Signal. Never tried with a real account: it needs you to link it. Other apps do not let another program do it |
| Telegram as a real client | Not done |
| Pictures in WhatsApp and Signal chats | Built for Signal, once linked. WhatsApp: what a notification carries, and its own page |
| Phone's message history on the desktop | Only over Bluetooth, once paired |
| eubrowser: Google Docs full screen scrolling sideways | Built |
| eumail on the phone: sign in with Google | Waits for the Google registration (section 1, M3). An app password works meanwhile |
| eumail: Gmail's other sending addresses brought in by themselves | Built on the desktop: the gear lists those your sent mail shows, one click adds one or all. Each address's signature is still by hand |
| eumail: name suggestions (4 times) | Built on the desktop: every name an address has used finds it, the one in use first. Noreply senders come last. Phone: the people of your mails beside your contacts, built, not yet seen on a phone |
| eumail: files dragged onto a mail (many times) | Built on the desktop, 2026-12-17: from GNOME Files, eufiles, eubrowser's Downloads, another mail. Comes with ./install-desktop.sh eumail, then close and reopen eumail |
| eumail: an empty area you can arrange | Not done |
| eutube: home as a grid with the people you follow | Built. Phone: one page of tiles you arrange. TV: the same parts as rows you choose (hold Home, "What Home shows"). Never seen on a TV |
| eutube: phone and TV find each other with nothing to set up | Built for a TV with eutube: nothing to switch on. A TV with SmartTube itself still needs its own switch. Never tried on a real TV. Anyone on your Wi-Fi can then send a video to it, as with any TV |
| eutube: the computer as remote | Built, in eubrowser: a small TV in the address bar on a YouTube video. Tried on a stand-in TV only |
| euview: no editor of its own | It goes when euoffice is installed. Without euoffice it is still there |
| euview on the desktop: mark up a PDF, play sound and video | Built. Sound and video need VLC's engine, which ./install-desktop.sh puts on |
| euoffice: copied slide's table grows | Not done: I could not make it happen here |
| euoffice: undoing a crop | Built. Cause: a picture with round corners lost its hidden part for good on opening and saving. One already saved that way cannot get it back |
| eubooks: fewest steps from Kindle | Guided, but book by book |
| eureferences inside euoffice, Word and Google Docs | Not done |
| eutime: the Stopwatch metrics it made by itself, removed | Built: gone at eumeter's next start on the phone. Any that hold times go to the archive instead |

**Yours to decide: should eusafe's window be a tab in other apps?** I left it out. If you get used to typing your
passphrase inside a browser window, a web page could draw the same lock and catch it. My advice is to leave it out.

I cannot tell from here, without your devices: eumail leaving its tab · blurred icons on the opening screens ·
how fast slides, eumaps, eumail and eufiles feel · words running over in Explore · euweather's swipe to the left
being harder than to the right (dropped 2026-12-17 until you can make it happen; seen on a later place's page, not always).

## A. Run these (nothing below is on your devices until you do)

    ./install-desktop.sh                      # the whole family; then close and reopen what was open
    eushell/install.sh                        # then log out and in
    ./install-phone.sh                        # the whole family, or name the apps

Each script ends with one line per app. If one says NOT YET or NOT INSTALLED, send me its last lines.

What this brings: line breaks kept in sent mail · drafts and sent mail no longer shown as unread · Send no longer
flickers through Drafts · Ctrl+B / I / U in the composer · eufiles on the phone no longer crashes at start ·
deleted rooms keep their content and can be restored · eusafe suggesting passwords at a new-password box in
eubrowser and on the phone · eucalendar without its own notifications · the From day on
every-N-days alarms · eutube opening on Music when signed out.

## Your transfers (yours to do, in your own time; each can be stopped and taken up again)

**1. 1Password → eusafe.** Logins and cards. Install eusafe and eubrowser anew first (B17): the faults in
card filling are fixed only in the new ones.
1. 1Password on the computer: File › Export › your account › **1PUX**. Save it on this computer's own disk, not
   in a synced folder.
2. eusafe: Settings › Bring in passwords › choose the file. It shows what would come in before anything is
   written, and the whole import can be undone.
3. Check ten entries you know, with a one-time code, a card and an attachment among them.
4. "Delete the export file…" in eusafe, then empty the bin. Until then anyone who opens that file reads it all.
5. Sign in to each site that uses a **passkey** and make a new one for eusafe: 1Password's do not come across.
6. Keep 1Password, unused, for a month. Then close it.
The import was built from 1Password's documented format and has never met a real export: yours is the first. If a
count or a field looks wrong, undo it and tell me which kind of entry.

**2. Kindle → eubooks.**
1. Put the EPUBs you own into eubooks: "Find my copies in a folder", or drop them on the window.
2. Books read on a Kindle e-reader: connect it by USB with eubooks open. All its highlights come at once.
3. Books read in the Kindle app, one by one (Kindle has no "all books"): open the book › notebook icon › Export
   notebook › None › share to **eubooks** on the phone. Only books with highlights need it.
   `read.amazon.com/notebook` lists exactly those.
4. Books you own as EPUB get their highlights placed in the text. The others are kept as a book of highlights
   only, and are placed the day a copy arrives.
Kindle cuts highlights short in the app's export once a book's limit is reached; the e-reader's file has no limit.

**3. Zotero → eureferences.** Ready for a first try; keep Zotero installed, nothing in it is changed.
1. `./install-desktop.sh eureferences`, then open it from the menu.
2. With Zotero open: **Read my Zotero library**. Your whole library (4,829 works when I read it) should come in.
   Press it again any time; only what is new or different is taken.
3. A paper you are writing: open its .docx there. Typed citations that match one work for certain can be made
   live, or the whole paper put into another style. It writes a new file and leaves yours as it was.
4. The one check I cannot do: in Word with Zotero (yours or a colleague's) open
   `docs/samples/eureferences-live-citations.docx` (invented works). Zotero › Refresh should find three citations
   and the list, and Document Preferences should change their style. **Until that has passed, keep writing
   shared papers with Zotero.**
Not there yet: citing while you type. In euoffice that is still Zotero's own button.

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

**B8. eusafe tried hard** (14 December; the faults it found are fixed, list under [Detail](#eusafe-tried-hard-what-it-found)).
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

**B15. Sharing: built 15 December (b96f7f74, 5ff67305, 5e6693c1, ce6009b8), never seen in a window.**
Nothing to answer; your words of the day are in: membership stays with the owner; eusync carries what you
share only after a yes to a plain prompt (also a switch on Sharing, per device); the room is proposed with the
other rooms, a new room and "as a file" beside it, never picked silently. Look at these first when you
install: the prompt and the room sheet were pressed by nobody.

As you asked: Share MOVES the entry and it stays in the list, search and filling where it was, marked "Shared
with ..."; nothing shows under Deleted; Stop sharing brings it back as yours. Between two people with eusync a
collection travels by itself: one shared room between you in eusync, add each other in eusafe (code or scan,
ten words), choose the room once on that person's page, Share. The hand-over file stays under More.
Also there: collections, a sealed page for someone without eusafe (one file, opens offline with 12 words),
"Keep it with eusync" as the one plain button for the vault, the chosen folder under More.
Not in it: files and passkeys inside shared entries (refused in words).
Weaknesses, plainly: removing someone does not take back what they saw; whoever carries the files can hold
back the newest lines; if a collection's owner loses vault and words its membership is frozen; everyone in the
shared room can see THAT you two share and when it changes, never what; it moves at eusync's pace (minutes);
a WebDAV room typed two ways on the two sides would not connect (untested on a real server).
Detail: docs/EUSAFE.md §14.11. Ran: eusafe core 355, desktop 108 (3 skipped, need a real eubrowser), eusync
core 274. Phone compiled only. No real eusync run has carried a vault or a collection: yours is the first.

**B17. eusafe read by a fresh reader, 15 December: three serious holes found and closed (be81b048).**
A reader who had built none of it attacked the code. Found: a member of a shared collection could forge your
own records (a "checked" person) and could collect your real password through "Update ...?"; phone autofill
could fill a hostile page that framed the real site; desktop fill could go to a frame of another site; a
paired browser could read every login; an https login was offered on http; a hostile export could plant
trusted people. Each now has a test that proved the attack first. Detail: docs/EUSAFE.md §14.12.
What you will notice: a login not saved for the page is confirmed in eusafe's own window; shared rows say
"shared with ..."; a sign-in matching only a shared login offers "Save as my own" first; on the phone only
Chrome, Firefox and eubrowser are believed about which page asks (others: "Another login"); a kept file that
is a program will not Open.
Your answers (15 December): no other phone browsers, the desktop bounds stay, the clipboard as I judge (it will be
cleared when eusafe locks or quits, and after a made password copied in eubrowser), a paired program's reach and
the synced folder's risk stay as documented.
**Cards and identities, 16 December: all six serious faults and the eleven lesser ones are fixed (aae4bbdd)**, but for
one: Firefox's own "restore my tabs" may still remember a filled box, and there is no way to leave one out. Real
cards can go in once `./install-desktop.sh eusafe eubrowser` (and `./install-phone.sh eusafe`) has run. Nobody has
looked at the new windows with their own eyes, and nothing was tried on a phone. What you will notice: picking an
address fills the part of the form you are in, with one tick for the rest; a card's security code is confirmed in
eusafe's own window, once per shop for ten minutes; the save bar says old and new; a list closes if the page moves
you to another box. What stays possible: a paired program can ask for one card's number without a question, never
its code and never a second card. On the phone, forms without a password box may never offer a card in eubrowser or
Firefox: that is for your phone to show. Detail: docs/EUSAFE.md §14.13.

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

**Your list of 14 December (five points), where each stands:**
- A link in a eumail attachment (PDF) opened in eubrowser: **done**, it opens as a tab of its own beside the PDF.
- eumail hover shows the people in full, name and address: **done** (mail list, search results, conversation).
- A person chosen in eumail's search: **done**, the box keeps "Name <address>".
- Ctrl+Shift+T: **done** in every family window with tabs. It brings the last closed tab back at its old place
  as it was, another app's tab too (its app is started again if need be). In eumeter it survives a restart; in
  the other apps it lasts for the run (say if those should survive too). A program's window that was brought in
  as a tab and closed cannot come back; the key says so. Tested in harnesses; two real apps side by side not run.
- eutube TV: **done**, "Move subtitles" right after the subtitles button: your place → top → bottom → back.
  Since your word it turns SmartTube's own "Subtitle bottom shift" (top = its 80 %, bottom = its 10 %), so
  SmartTube saves it and its list shows it. Built, not seen on a TV: whether 80 % clears a video's own captions
  is for your eye. The phone player has "Captions place".

Older open decisions are in [§1 Decisions](#1-decisions); the longer jobs (publishing eumaps, building eumail and
euoffice, linking Signal) are §2 to §5.

## C. Try after installing

- Send yourself a mail of several lines and blank lines from eumail: it arrives line for line.
- Save a draft in eumail, look at Gmail's Drafts: not bold.
- Delete a room, then Manage › Rooms › Deleted rooms › Restore.
- Open eufiles on the phone.
- In eubrowser, on a sign-up page: click the new-password box, change the length on the suggestion, Fill. The
  save bar shows at once; reopen the list and that password is still there; it is in eusafe under "Made, not yet
  saved". (Never seen on a real screen or phone yet: tested headless and compiled.)

---

# Detail: the why of the above, then the older decisions and longer jobs

## eusafe tried hard: what it found

14 December. Tests that kill eusafe at every step of a write, damage its files, run two and three devices
against each other, and feed it hostile input; the format is written down in `docs/EUSAFE_FORMAT.md`. No file
format changed. All of these are fixed:

- Two devices could show different passwords for good (a device that lost the end of its file and wrote on).
- Lines the vault folder had lost were never put back unless the device that wrote them came back.
- An address could be read as another site's: `https://evil.com\@bank.com`, `evil.com/?next=https://bank.com`
  and three more shapes were all read as bank.com.
- A page with no host (localhost) matched an entry saved for the browser as an app.
- The recovery tool printed "?" for every accented letter on a computer with a plain locale, and gave up on
  one unreadable file.
- A damaged first line, or an empty vault file, passed without a word; a newer-format vault that lost its
  header was written into.
- The lock timer could lock a vault a moment early (the test that failed now and then was right).
- Setting the computer's clock forward ended the wrong-PIN wait; setting it back kept the vault open.
- The browser's door kept a thread for every connection for as long as the other end liked.
- A crash in the middle of a write left a "damaged line" for ever; an export was readable by others for a
  moment; an import of any size was read into memory.

Still weak, in order (full text in `docs/EUSAFE_FORMAT.md` §14; PBKDF2 was first and is replaced by Argon2id
since 15 December, `docs/EUSAFE.md` §14.5): a short phone PIN (B9.3); nothing notices a folder that lost its newest lines when no device that held
them remains; no Public Suffix List (`wordpress.com` matches `anyone.wordpress.com`); http and https are one
site; Android browsers are known by package name only; secrets are ordinary text in memory while the vault is
open. Not covered by any test: everything on the phone.


What "built" means below: compiled and tested off the device. Unless a line says otherwise, nothing has been seen
on your phone, TV or in a real window. Everything is committed on main and not pushed.

## Round of 13–14 December

### 14 December: the mail that lost its line breaks, and your answers

**The line breaks.** It was fixed on 8 December and the fix is not on your computer: the eumail composer installed
here is the 7 December one (I compared the files; the installer has put nothing newer in place since). Until
`./install-desktop.sh eumail` runs and eumail is closed and opened again, every plain mail goes out as one
run-on line. Today's code: a mail of typed lines and blank lines goes through a stand-in mail server in the test
and arrives line for line (new check, passing), as do the three kinds read back from the Outbox.
**The mail flickering in and out of Drafts on Send: found and fixed** (tested against a stand-in mail server). With
Drafts on a mail server, each replaced draft was taken off the list, listed again by the next re-read, then taken
off again. The server is now told first, so it goes once. Also fixed: a draft left behind when Send overtook a
save on a slow server; Undo after Send from a composer opened into its own tab brought back nothing.

**The jump out of the browser tab on Send: NOT proved.** A real desktop session cannot be driven from a test.
What is known: Send from the docked composer says nothing to the browser or to the shell about the window. If
the composer was in a tab of its own (the ⤢ button), Send closes that tab and the browser then showed the site
to the right instead of eumail: fixed. Two more places were hardened without proof (eumail tells the shell a
new window title only once it has settled; the shell no longer lets a held window go over a title alone).
To get all of it: `./install-desktop.sh eumail eubrowser`, and `eushell/install.sh` then log out and in.
Five answers would settle it:
1. Was the composer the pane at the bottom right, or opened into its own tab (⤢)?
2. Was eumail already open (maximised) before its tab was opened in eubrowser, or started by the tab?
3. Did the window stay out until you did something, or flash out and come back? Any small dialog?
4. Once, or on every Send?
5. Is that account Gmail / IMAP (Drafts kept on the server)?

| Your answer | What was done |
|---|---|
| R1: tied to the dead room and restorable | **Built** (below: "Rooms, as you ruled"). |
| Y1: phone; I may load YouTube | Done once on the emulator, signed out (row below). |
| K3: remove | eucalendar shows no notification of its own, on phone or computer, and no longer asks for the notification or start-at-boot permissions. An event's reminder stays part of the event and its file. On an own event's page the button is "Remind me in eumeter"; without eumeter one quiet line says eucalendar does not remind by itself. Tests pass (56); screens compiled only. |
| M6: bold is good | Nothing changed. |
| C2: let people choose, default from when it is made | An "every N days / weeks" alarm has a **From** day beside the interval: today when you make it, any day you like, future included (nothing rings before it). It rings that day and every N days after. Alarms you already have keep ringing on exactly the days they do now, and the editor shows the day they are in fact counted from. Phone, computer and eutime share the one rule. 16 new tests; 1313 pass in the shared module. |

**Rooms, as you ruled.** Phone and computer:
- **Deleting or leaving a room** now takes its door away and nothing else. Its tiles, metrics, entries, notes,
  cabinets and sessions stay tied to it, out of the main record file, out of home, Manage, pickers, search and
  the log. Every delete path (home, Manage, eusync's leave, eufiles' ask, a delete arriving from your other
  device) is one function now. Nothing is archived by a delete any more.
- **Restore:** Manage › Rooms on the phone and Rooms on the computer have a quiet "Deleted rooms" fold: each
  room with what it holds (tiles, entries, notes, sessions) and one Restore. The door comes back with the inside
  as it was; a room that was shared comes back unshared, and the fold says so. Restoring on one device restores
  on the other.
- **Rooms you deleted in the past:** their sessions and session-tied entries go back with the room; notes and
  other captures the old "rescue" had released into your general record go back where that room's rule for the
  kind was room-only; metrics the old delete archived and that sit on no tile go back inside. All of it leaves
  the main record file at the next backup and sits in the room's folder. **Anything that has a tile on your home
  now is left exactly where it is** (it cannot be told from one you put there); the backup's log counts them.
- Nothing is erased, and there is no "erase for good" (not asked for).
- The spec no longer says a dead room's content reverts (`docs/SYNC_ENGINE_SPEC.md` §10.6).

Tested: 16 new tests on the phone side, 4 on the computer, 1 in the sync core; full suites pass (phone unit 137,
sync core 254, computer 416, shared 1313). **Compiled only:** the two "Deleted rooms" folds as screens, and the
whole backup run end to end against a real database (its parts are tested). Until both devices have the new
build, the old one can still pull a dead room's content back into the general record.
**Not started on the emulator:** the phone eumeter and eucalendar built, but the emulator hung before either app
was started (stopped after an hour; your CPU complaint). So the new rooms wiring has never run on a phone or the
emulator; a phone start-up check is still owed.

**Drafts showing as unread in Gmail (14 December).** Real, and not fixed before today. Thunderbird uploads a draft
to the mail server marked as a draft and nothing else, never as read, so Gmail and every other program showed
eumail's drafts as new. Reproduced with the stand-in server, fixed: each saved draft or template is now told to the
server as read at once. Checked by the eumail test (98 pass). Drafts already sitting unread in Gmail stay so until
they are opened or saved again. It is in the same `./install-desktop.sh eumail` as the line-break fix.

Choices made in building it; say if any is wrong:
1. A deleted room's alarms, timers and reminders stop ringing until it is restored.
2. A room you host and share, then delete: your copy of its content is still kept current in that room's folder
   (never the deletion itself, so the others keep their room). The alternative is to freeze the folder at the delete.
3. A deleted room's readable files (notes as text, exports, audio) stay as they were at the delete; only its
   record is kept current.
4. eufiles still says of a deleted room "only its folder is left" and offers no Restore there.

Found, unchanged: **Manage's metric list shows live rooms' metrics** beside your own (no room filter), and the
widget chooser lists rooms' tiles under room sections. Tell me if Manage should show only what is outside rooms.

Left as they are, say if you want otherwise:
- **A repeating event's reminder** handed to eumeter is one reminder for the next occurrence; you tap again after
  it. A later change to the event does not follow into eumeter.
- **eutime alone cannot take an event's reminder** (its door has no dated reminder), so without eumeter an
  event does not remind at all now.
- Any save of an old every-N-days alarm writes its From day into it. No ring moves.

### What you reported, and where it stands

| You said | Cause | Now |
|---|---|---|
| eufiles (phone) crashes every time | Android refuses to load the browsing screen: it was one function too large for the phone's verifier (the desktop's Java tolerates it). Reproduced on the emulator with your build. | Split into parts, nothing changed in what it does. On the emulator: starts, browse, search, row menu, Move to…, new folder, delete + undo, rename. |
| eumail: Ctrl+B / Ctrl+I don't work | The composer's text sits in Thunderbird's main window, where none of a web editor's keys exist; the window's own keys took them (Ctrl+U opened the mail's source). | Ctrl+B I U, K (link), \ (remove formatting), Z / Shift+Z / Y, Shift+7 8 9 (lists, quote). Tested; failed before. |
| eumail: name suggestions, an old contact above a frequent one | (1) your install predates the 8 December fix; (2) found now: the lookup took every address containing the typed letters anywhere and kept an arbitrary 2000 before counting anyone, so a frequent contact could be cut. | Looks only where a name or address word starts with what you typed; everyone found is counted. Search test passes. |
| eumail: only Inbox is news | | Only the Inbox count is the amber pill, on computer and phone. Drafts, Sent and the rest are plain. |
| eumail: an attachment opened as the wrong kind | It trusted the sender's label over the file's name. | Opens as the kind the file is; the same table now answers in eufiles, euview and eusync on the computer. |
| euview has its own editor, separate from euoffice | euview's office view is an upstream engine (OpenDocument.core) from before euoffice existed, and its light editing was kept beside euoffice; the hand-off was planned and never built. | **One editor:** with euoffice installed, Edit on an office file says "Edit in euoffice" and hands the same file over (phone and computer); euview's own editing is not offered then. Alone, euview keeps its light edit. Seen on the emulator. |
| eutube: decoder failed on a 2160p60 video | The phone's decoder refuses that format. | Steps down (1080p60 → 1080p → 720p → 360p) and says so. Built; not seen on your phone. |
| eutube: home shows nothing | Signed out, YouTube sends no Home, so the phone opened on a screen with one sentence on it (seen on the emulator, 14 Dec). | A fresh signed-out start opens **Music** instead, as SmartTube's own start does; Home tapped stays Home and says why. Emulator: Music's videos show. If you ARE signed in on that phone and Home is empty, tell me: that is a different fault. |
| An alarm cleared on the phone stays up on the computer | The computer's notification was never taken down when the firing was answered elsewhere. | Taken down when the synced record shows it answered. Tested. |
| "know thy tune" | | eustudio's motto is "know thy sounds". |

### Rooms: I got this wrong, and it needs your word (R1)

I told a helper to make every room delete archive the room's metrics, "because otherwise they fall back into the
main record". You were right to stop it: archiving only hides room content inside your personal record. It is
reverted and was never committed.

What the code does today, on every phone path: a room's metric is the room's only through its tile. When the room
is deleted or left, the tiles go and the metrics, their entries and the room-only notes stay in the database tied
to nothing, so they count as general content and are written into your main `data.json`. `docs/SYNC_ENGINE_SPEC.md`
§10.6 has said so since the August build ("content of DEAD rooms … reverts to the general record"), under your
separation ruling, which it contradicts. Other people's rows are still kept out; your own entries made in someone
else's room are not.

What I think your rules require: a deleted or left room keeps its content tied to the dead room, out of the main
record, home, Manage and every general stream; it comes back only if the room is restored; erasing is a separate,
explicit act; and content that already reverted from rooms you deleted in the past is pulled back out.

**R1, answered 14 December: tied to the dead room and restorable.** Built; see "Rooms, as you ruled" above.

### Decided by reasoning and built (correct me where wrong)

| What | The answer taken, and why |
|---|---|
| Two edits of one row in the same millisecond | The later stamp wins; on an equal stamp the greater device id wins, everywhere through one function. Each device used to keep its own version for good. No format change. Tested. |
| A row the phone could not take while reading a journal | A row that can never be read is passed over (one bad row must not block the journal). One refused for a passing reason (its parent not here yet, the database busy, the disk full) is read again, up to 8 runs, then the run says so and asks for the full check. |
| A second firing of a reminder on the computer | As on the phone: it replaces the earlier note, which is taken down, so no note is left that can't be withdrawn. |
| The phone's `data.json` | Written beside and renamed into place, so eusync can never send a short one. |
| WebDAV uploads | Sent under a temporary name, then moved over the target; a server that refuses the move gets the old direct upload. Tested against a stand-in server. |
| A room folder with rows held back | Not marked as read, so the next run reads it again (same limit of 8). |
| Pasted text in eumail's composer | Keeps bold, links and lists; drops the page's colours and typefaces (black text on the dark composer could not be read). Ctrl+Shift+V still pastes the words alone. Gear: "Pasted text drops the page's colours and typefaces". |
| eufiles: a plain copy | Now also carries `.git` and the other hidden names (leaving them out lost them on a move). Compress still leaves them out. |
| A 7-hour (or any interval) alarm | One steady chain from when it was set, not restarted each midnight. |
| eucalendar | Mark K2. No internet, no exact-alarm permission: it coordinates with the other apps. |
| eustudio | A phone app exists (the same studio under touch screens). |

### Bugs found by reading, not reported by you (five read-throughs)

The serious ones; the commits carry the rest.

- **Survey answers from another device overwrote this one's** when both answered before syncing. Fixed, tested.
- **eufiles: moving a folder to another disk could lose files** (hidden names left behind, links followed and
  their targets emptied, an unreadable folder copied as empty); emptying the Trash could empty a folder a trashed
  link pointed at. Fixed, tested.
- **eumeter never re-armed alarms when the time zone changed.** After a flight, 07:00 rang at the old zone's
  seven. Fixed; the behaviour itself is not test-proven.
- **eutime alone: an alarm could go silent for good** after two rings went unanswered at once. Fixed, tested.
- **eusync on the computer: a Drive download cut short was taken for the whole file.** Fixed, tested.
- **eucalendar: a calendar file that could not be read was taken for an empty calendar** and would have been
  overwritten by the next event; an event it could not read was dropped on save. Fixed, tested.
- **eumessages: the other person's "ok" was dropped if you had just sent "ok"**; repeated short messages were
  dropped on import; a failed long text could show as sent. Fixed; the first and third compiled only.
- **A shared room's new metric could land in the personal record** if the app was killed mid-ingest. Fixed,
  compiled only.
- **A session paused on two devices kept one pause;** a very long note could run the merge out of memory; a ring
  with no sound counted as playing; a missed eutime alarm rang a day late. Fixed.

What ran, all passing: core-sync 253, eusync-core 272, the phone app's unit tests 121, eumeter desktop 412, ui-core
1297, eutime 141, eumessages 193, eucalendar 60, eubooks-core 32, eufiles-desktop 22, eumessages-desktop 70, and
eumail's composer, UI and search tests.

### New: every phone app is started on an emulator

`scripts/phone-smoke.sh [app…]` installs each built app on the emulator (it refuses a real phone), asks Android to
verify every class, starts the app and prints one line each. It would have caught eufiles. Last run: every app
started; eucalendar has no build yet. Largest functions to watch, all loading today: eumeter's `performBackup`
and `applyAll`.

### Questions from this round

All five (R1, Y1, K3, M6, C2) were answered on 14 December; see the top of this section.


Still not looked at: the phone's snapshot export, eusync's phone worker and its desktop app, most of
eumessages-desktop, eubooks' highlight placement, euweather and euhome beyond a scan.

---

## 0. Install and try (in the order I would do it)

### On the computer

    cd ~/Documents/GitHub/measure
    ./install-desktop.sh eumeter euweather eumail eubrowser eustudio euview eufiles eutime eusafe euhome

Start each from the menu afterwards. What is new in each:

| App | What to look at |
|---|---|
| **eumeter** | A metric's settings › Tile look › More › **Open the composer**: drag ingredients onto Colour and Bar, onto a card (it asks how to join), off to remove; every drag has a tap. A compound tile now has the same Tile look. "Another tile" also lists metrics that are **Not on a tile**. Settings › Manage goals. A routine can start **when a timer ends, when a reminder is marked done, or when something is recorded** (the trigger editor's chips; "Only if latest value is over N" gives a level). An alarm's ring sound is a row in the plain form, no longer behind More. On a metric's data page, tap any figure, bar or square for the entries behind it. |
| **euweather** | The three fixes from 4 December. **New 7 Dec:** the tray panel's graph has an arrow on the right for the next day and one on the left to come back (from now → Tomorrow → each day the forecast has); it opens at now every time. |
| **eumail** | The arrow keys no longer jump the list. An older update was also waiting; it goes in with this one. **New 7 Dec: a mail in another language is translated** on this computer (a line under its header: Show original · Never translate …; the gear's "Mails in another language": translate / offer / leave). The first mail in a language fetches that language's files from Mozilla (20–60 MB). One real translation was run on a throwaway copy with your word (German → English: good English, the link kept, under 3 seconds with the fetch); never yet seen in your own window. **Also 7 Dec: mails you send say "Mozilla Thunderbird" as their program again** (they said "eumail", a name no receiving filter knows); every sent mail is now checked to read as an ordinary Thunderbird mail (`docs/EUMAIL.md` §15). |
| **eubrowser** | Translate this page: "to" is already your language whenever Firefox used to leave it at "Choose a language". |
| **eustudio** | First install. A sound comes out when you play (never heard yet). Then: the microphone (hum a line), a MIDI keyboard if you have one, the computer's keys as a piano, dragging notes. New: redo, several notes at once (Shift or Ctrl), copy and paste, a velocity lane, Listen before keeping a take, Export, deleting a pattern or an instrument. |
| **euview** | An animated GIF or WebP plays, with Pause (key P). |
| **eufiles** | A row's menu: **Move to…** and **Copy to…** with a folder chooser (Undo as for a paste). A Recent row: Remove from Recent. Right-click a tab: Duplicate, Close, Close others. Under the search field: chips for kind and date. |
| **eutime** | Data: tap any figure, tag bar or square of the week for the rows behind it. The metronome's tick is rebuilt to be heard over music. |

### On the phone

    ./install-phone.sh

The whole family in one go (eumeter and its companions talk through doors
named for the app, so they should be the same build). Then:

| App | What to look at |
|---|---|
| **eumeter** | The same tile work as on the computer: Tile look, the composer by finger, a compound tile's look, an information tile, Manage goals. A home-screen widget of a tile with a bar should show the bar. A metric's data page: tap any figure, bar or square for the entries behind it; a row's pencil opens the entry. The new routine triggers (a timer ends, a reminder done, something recorded). An alarm's ring sound in the plain form. |
| **eutime** | Your three points of 6 December: **Data** (tap any figure, bar or square: the rows behind it, how it was worked out, a kept run opens); the tab words fit their tabs; the **metronome** is much louder (tell me if it is harsh, or still not enough), with a switch "Lower other sound while it ticks", off unless you turn it on. Also Settings › What rings › Vibrate when ringing (shown only when eumeter is not installed). |
| **euhome** | In settings: the battery row, **Test blocking** (a real 20-second block on a sample app), **Turn everything off**. |
| **euview** | A picture's ⋮ › **Crop…**; Save asks before writing over the original, Save a copy sits beside it. |
| **eumessages** | Settings › Mirror: tap either half of the top sentence, any square, the night line or an app's bar for the arrivals behind it; a row opens its conversation. |
| **euview** (settings) | Settings are in three groups with search. |
| **eumail** | Rebuilt 7 Dec, evening (`eumail/android/out/eumail.apk`; `./install-phone.sh eumail`): Undo after delete and after send, send later, push on by default, the "checks every…" line. **New: a mail in another language offers "Translate to English"** above its text (on the phone itself; a language's files come from Mozilla on the first tap, 20–60 MB; Settings › Display: translate / offer / leave). Its parts pass against Mozilla's real files on the computer; on a phone it has never run: open a foreign mail on Wi-Fi and say what the line says. **A mail sent later now carries the time it is sent**, not the time it was written. |
| **eusync + eumessages** | The device link over Bluetooth (`docs/DEVICE_LINK.md` §7 has the walk): pair, send a link, the clipboard, a file, a one-time code. Never run over real Bluetooth. |

### eutube (phone and TV)

    ./install-phone.sh eutube

It goes on with the whole family too (`./install-phone.sh`), as the build
for the phone's own processor. The television takes the same file by hand:
`adb -s <the TV> install -r eutube/android/out/eutube-arm64-v8a.apk` (or
`-armeabi-v7a` on an older set).

It has never been opened on any device. On the phone: browse, search, play;
in the player the top-right button holds Quality, Speed, Captions, When it
ends and Skip marked parts; previous and next sit beside play; a headset
button should pause it. Then the TV and phone test:
`eutube/docs/remote.md` §10. Send me both logs afterwards.

### eureferences (a terminal, two minutes)

`docs/EUREFERENCES.md` › "Running the check". With Zotero 7 open and its
"Allow other applications on this computer to communicate with Zotero"
ticked, adding `--zotero` reads your library from your own computer. That
would be its first real run: I have never called your Zotero.

---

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
| R5 | ~~Where it shows first?~~ | A small window of its own, built 16 December; euoffice next. |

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
| B3 | A helper you run in your own browser on your own notebook page, to save every book's highlights at once? | Not built. |
| B4 | The library's place: `~/Documents/eubooks/`? | That place. |

### eumessages, eumail, euoffice, euweather

| # | Question | If you say nothing |
|---|---|---|
| M1 | With Signal linked, Signal and eumessages both notify for a one-to-one text: silence which? | Both notify. |
| M2 | eumail phone: switch push on for accounts that already exist? Ask for "Alarms & reminders" (send later to the minute)? | New accounts only; not asked. |
| M3 | eumail's own Google sign-in (about 20 minutes in Google's console), or app passwords? | App password. |
| M4 | euoffice: Excel's three conversion switches; which of `docs/EUOFFICE.md` §6 to take after a first try. | Upstream's behaviour. |
| M5 | euweather phone: the order of the page with location off; the graph sits about a screen down (the Now block could fold). | As built. |

### The family as a whole

| # | Question | If you say nothing |
|---|---|---|
| F1 | One shared runtime, one class archive and process groups for the desktop apps: decided 27 November (`docs/SHARED_RUNTIME.md`), not built; it is large and touches every package. Build it now? | Each app keeps its own runtime. |
| F2 | Should eumeter know people, or only hold links to eumessages threads? A calendar as a family app? (`docs/INTEGRATION.md` §11) | Neither built. |
| F3 | Device link: one computer, or several? | One. |
| F4 | Grouped settings in eusafe and euhome too? | **Built 7 Dec:** eusafe's and euhome's settings are in groups with search. |
| F6 | eumail's translator takes Mozilla's language lists over HTTPS without checking Mozilla's signature on them (Thunderbird's checking code only speaks to Thunderbird's server; `docs/EUMAIL.md` §14). Each file is checked against the list. Acceptable, or should translating wait for a checked list? | Stays as built: on, automatic. |
| F5 | Published builds and an update channel for eubrowser, eumail, euoffice, eutube (under jimbonesgit). The biggest missing piece for anyone but you. | Not published. |

---

## 2. Publish the eumaps maps and timetables (about 15 minutes once, then 2 minutes per refresh)

The app already looks for its maps and timetables at
`https://jimbonesgit.github.io/eumaps-layer/`. Until this is published, nobody's
phone finds a city to download (yours included). Everything is already
baked on this computer:
- the food layer in `eumaps/bake/out/food` (148 MB);
- Leipzig and Paris timetables in `eumaps/bake/timetables/transit` (3 MB).

**Public things go under `jimbonesgit`, never `the private account`** (the private account is the private
account this repo lives in). This computer's `gh` is signed in as the private account, so
first run `gh auth login` and sign in as jimbonesgit (`gh auth switch`
changes between them later; `gh auth status` shows which is active).

**Once:** create the site (skip this if `github.com/jimbonesgit/eumaps-layer` already exists):

    gh repo create jimbonesgit/eumaps-layer --public --description "eumaps food layer and timetables (OpenStreetMap, ODbL; GTFS)"

**Each time you publish.** Paste this whole block from the `eumaps/` folder:

    cd ~/Documents/GitHub/measure/eumaps
    rm -rf /tmp/eumaps-layer && mkdir /tmp/eumaps-layer
    cp -r bake/out/food /tmp/eumaps-layer/food
    cp -r bake/timetables/transit /tmp/eumaps-layer/transit
    touch /tmp/eumaps-layer/.nojekyll
    printf 'OpenStreetMap food places for eumaps.\n\n(c) OpenStreetMap contributors, Open Database Licence (ODbL).\n\nPublic-transport timetables for eumaps, baked from the operators'"'"' GTFS feeds; licences per city in transit/catalogue.json.\n' > /tmp/eumaps-layer/README.md
    cd /tmp/eumaps-layer && git init -q -b gh-pages && git add -A && git commit -q -m "publish $(date +%F)"
    git push --force https://github.com/jimbonesgit/eumaps-layer.git gh-pages

**Once, after the first push:** turn the site on. On github.com, open the
repository, then Settings › Pages › Source "Deploy from a branch" ›
`gh-pages`, folder `/`, then Save. It takes a minute or two to go live.

**Check it** by opening these in a browser. Both should show text, not "404":
- https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json
- https://jimbonesgit.github.io/eumaps-layer/food/index.json

**Keeping timetables fresh.** Paris's feed only covers about four weeks, and
Leipzig's covers a year. When a city runs out, its row in eumaps says
"Ends …". Then:
1. Download that city's new GTFS zip from the operator into
   `eumaps/data/gtfs-src/<city>/`.
2. Re-bake it:

       bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/<city>/<file>.zip --id <city> --name "<Name · Operator>" --days 60

3. Run the publish block again.

I'm not allowed to download feeds from this computer myself, so I can't do this step for you.

### Live times (delays, cancellations, alerts), city by city

You asked for the biggest cities in the world first, then Germany, then Europe. I read
each operator's public pages and put every city, with its addresses, licence and the page
each fact comes from, in `eumaps/bake/feeds/catalogue_sources.json` (90 rows). I did not
download any feed.

**No keys are needed for the first batch.** A feed that needs a key can't be used yet: the
key would be published in `catalogue.json` for anyone to read, and most key terms forbid
sharing it or cap use per key. Those cities (Sydney, Melbourne, Stockholm, Zürich, Dublin,
Chicago and others) would need a small relay of ours that holds the key, like the Google
proxy. That relay isn't built. Don't register for anything until you decide you want it.

**The first batch, best value for the least effort:**

| # | City | Feeds | What to know |
|---|---|---|---|
| 1 | Berlin (VBB) | delays | CC BY 4.0; no alerts feed |
| 2 | Boston (MBTA) | delays, alerts | Credit "MassDOT" |
| 3 | Toronto (TTC) | delays, alerts | First open https://gtfsrt.ttc.ca/ in a browser to confirm the address |
| 4 | Seattle (King County Metro) | delays, alerts | Must show "…data provided by permission of King County" (it's the credit line) |
| 5 | Madrid and Barcelona (Renfe Cercanías/Rodalies) | delays, alerts | Commuter rail only; Spain has no metro or bus feeds |
| 6 | Oslo (Entur) | delays, alerts | Open (NLOD) |
| 7 | Toulouse (Tisséo) | delays, alerts | ODbL |
| 8 | Lille (ilévia) | delays | Served through France's national cache, which is the best case |
| 9 | Munich, through gtfs.de (all of Germany) | delays | Trial: see below |
| 10 | Amsterdam (OVapi, all of the Netherlands) | delays, alerts | Heavy: about 3.7 MB a minute while a journey is open |

Ready after these: Rennes, Nantes, Bordeaux, SNCF trains, Kraków, Szczecin and Turin (Turin is
non-commercial only).

**Big cities with no live feed anyone can use:**
- None at all: London, Paris (its live data isn't GTFS-Realtime), Tokyo (bus positions only),
  Seoul, São Paulo, Singapore, Madrid's metro and buses, Istanbul, Hong Kong, Mumbai, Beijing
  and Shanghai.
- Mexico City and Bogotá: not clear yet.
- New York: the MTA forbids apps fetching its feeds directly, so it needs the relay.

**Germany beyond Berlin.** Munich, Hamburg, Leipzig, Frankfurt, Köln and the rest publish no
live feed of their own. gtfs.de publishes one free feed for the whole country (CC BY-SA, beta).
It only matches timetables baked from gtfs.de's own Germany zip, not from the city's own zip, so
Leipzig would have to be re-baked from gtfs.de. Its size is not published. Before more cities:
1. Open https://realtime.gtfs.de/realtime-free.pb once in your browser and note its size.
2. If it's more than a few MB, write to info@gtfs.de and ask whether phones may fetch it
   directly.

**Steps:**
1. See the list: `cd ~/Documents/GitHub/measure/eumaps && python3 bake/fetch_and_bake.py --list`
2. See what it would do, without downloading anything:
   `python3 bake/fetch_and_bake.py first --dry-run`
3. Do it: `python3 bake/fetch_and_bake.py first`, or name cities, as in
   `python3 bake/fetch_and_bake.py berlin boston`.
   - It downloads each timetable once into `data/gtfs-src/` and bakes it with its live feeds.
     It prints what it did and a summary at the end.
   - The Germany and Netherlands zips are 270 MB each. Leave them for last, or skip them.
   - Bordeaux and SNCF have no direct download link. The script says where to get the zip and
     where to put it.
4. Publish with the block above.
5. On the phone, open a city, then a stop's departures. The line under them should say "Live
   times from …'s own feed".
6. A city whose timetable runs out needs re-baking. Run the same command with `--refresh`, then
   publish again.

Keys, if you ever need one for a download (Stockholm, Sydney): put them in
`eumaps/bake/feeds/keys.env` (one `NAME=value` per line; git ignores the file) or in the
environment. The catalogue row names the variable.

**The food layer is the default now.** With "Food layer address" empty in Settings,
the app uses the layer it carries or the one at
`https://jimbonesgit.github.io/eumaps-layer/food/`, whichever was baked later — so
once you publish, a newer bake reaches phones without a new app.

---

## 3. Build eumail and try it (about 30–60 minutes, mostly waiting)

eumail is Thunderbird for Android with our layer on top. Its source lives
beside this repo, not in it. **Built again on 2026-12-06** with every phone
round laid since (`eumail/android/out/eumail.apk`): `./install-phone.sh eumail`
is all that is left. To rebuild after a later round:

    cd ~/Documents/GitHub/measure
    eumail/fetch.sh                 # downloads Thunderbird's source to ../eumail-thunderbird/src
    JAVA_HOME=<a JDK 21> eumail/android/build.sh
    ./install-phone.sh eumail

For `<a JDK 21>`: Android Studio's own one works,
`~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr`, if it
is 21. Otherwise use any JDK 21. If the build stops with an error, send me
the last 30 lines.

**Then on the phone:**
1. Open eumail and add your Gmail account.
   - **If Google refuses the sign-in** (likely: Thunderbird's Google
     permission is tied to Thunderbird's own app name), you have two options:
     - (a) For now, sign in with a Gmail *app password*: Google Account ›
       Security › 2-Step Verification › App passwords.
     - (b) Later, register eumail's own Google sign-in. That's about 20
       minutes in the Google Cloud console, and I'll write the exact steps
       when you want it. One thing to remember: set it to "In production",
       not "Testing", or sign-ins expire every 7 days (the eusync lesson).
2. In eumessages, go to Settings › Mail and choose how mail shows: one
   place, two sides, or separate app.

**eumail on the computer** (Thunderbird desktop with our layer; separate
from any Thunderbird you have — its own profile, menu entry and window; it
never reads ~/.thunderbird):

    ./install-desktop.sh eumail     # downloads Thunderbird 160.0 once (~100 MB, checksum-checked), no sudo

Then start **eumail** from the menu and add your accounts (it starts empty;
Thunderbird's "Import" can bring them from a Thunderbird profile if you
want). Gmail sign-in works here: on the desktop it really is Thunderbird.
Two things to tell me: does it look right (amber, warm dark), and do you
mind Settings saying "Thunderbird is managed by an organization" (the
price of the small add-on that lets eumessages see your inboxes; I can
switch to a way without that line).

---

## 3b. Build euoffice and try it (hours of waiting; start it before bed)

euoffice is Collabora Office with our layer (`euoffice/CLAUDE.md`). Its
source is already fetched beside the repo (`../euoffice-collabora/`, 4.2 GB,
with the French, Japanese and German translations and the two extra fonts).
Both are built (desktop .deb of 2026-12-02, installed; the phone APK). A
later round that changes the engine needs the build again. Each build compiles Collabora's LibreOffice engine,
so it is long, big and hungry. **Run one at a time, and not while other big
builds run** (the machine has 30 GB of RAM; an engine link plus Gradle
builds ran it out of memory on 2026-11-20).

Honest cost on this machine (8 cores, 30 GB RAM, ~350 GB free), estimated,
not measured:

| Build | Time, first run | Disk added | RAM |
|---|---|---|---|
| desktop (.deb) | about 2–3 hours | about 20–30 GB | peaks of 8–16 GB while linking |
| phone (APK, arm64) | about 2–4 hours | about 25–40 GB | the same |
| a later release | about the same (new engine); a layer-only change: minutes | — | — |

**Once, the build packages** (Ubuntu 24.04; from Collabora's qt/README.md):

    sudo apt install -y autoconf automake build-essential cmake fontconfig git \
      libcap-dev libcppunit-dev libpam0g-dev libpng-dev libssl-dev libtool \
      libzstd-dev npm pkg-config python3-lxml python3-polib qt6-base-dev \
      qt6-tools-dev qt6-tools-dev-tools qt6-webengine-dev qt6-websockets-dev \
      libnss3-dev bison flex gperf nasm zip unzip

and the engine's own build packages: tick "Source code" in Software &
Updates, then `sudo apt build-dep libreoffice` (JDK, gettext and the rest
its configure asks for). The first builds download the engine's third-party
sources, the editor's npm packages and Gradle's parts; euoffice itself never
needs the network afterwards.

**Desktop:**

    cd ~/Documents/GitHub/measure
    nice euoffice/desktop/build.sh        # → euoffice/desktop/out/euoffice_…_amd64.deb
    ./install-desktop.sh euoffice

Then start euoffice from the menu.

**Phone** (needs the NDK the release names, once:
`~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "ndk;29.0.14206865" "platforms;android-37.0"`):

    JAVA_HOME=~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 nice euoffice/android/build.sh
    ./install-phone.sh euoffice

If a build stops with an error, send me the last 40 lines. To take a newer
Collabora release later: `euoffice/fetch.sh latest`, then the build again.

Spelling, hyphenation and thesaurus for English, French and German, and
Japanese fonts, come from Ubuntu's packages; the install script (dpkg)
doesn't add them by itself, so once:

    sudo apt install hunspell-en-us hunspell-fr hunspell-de-de hyphen-en-us hyphen-fr hyphen-de mythes-en-us mythes-fr mythes-de fonts-noto-cjk

**What to look at:** the step-by-step list is `docs/EUOFFICE.md` §12
(about 15 minutes each, desktop and phone). In short: the colours (a light touch: amber for what is chosen, the start screen on the warm ground, the rest upstream's greys) in light and dark;
that a new document is a .docx/.xlsx/.pptx; that a .docx/.xlsx/.pptx of
yours looks right (a Georgia or Segoe UI text should keep its line breaks);
the interface in French/Japanese/German if you switch to them; on the
desktop, that a second launch with a file opens it in the running window.

**New since the last list (2026-11-21, not yet built):** on the desktop a
document you double-click opens ready to edit, and the template gallery
makes .docx/.pptx files (the desktop build converts them after the engine;
if a template still makes an .odt, the build log says why). Excel files are
recalculated when they open. On the phone, euoffice asks "Your name" once
before the first document (that is what signs your comments; skip it and
they say "Guest User"), the start screen wears the family colours in light
and dark, and editing a .csv/.txt offers an .xlsx/.docx copy instead of an
ODF one.

**New on 2026-11-21 (your decisions, not yet built):** track changes as in
Word — Review › View Changes › Hidden reads the clean text and you keep
editing while every change is still recorded (Inline shows the markup, Side
by Side the original beside the final); on the phone the show/hide button
sits in the top bar. The sidebar starts closed, the tools stay in the tabs
at the top (View › Sidebar opens it and it is remembered). The look is
lighter: amber accent and the start screen's ground only. Fonts: your own
Aptos (or Georgia, Segoe UI, Calibri …) when installed, else the closest
free one (Aptos → Selawik, measured against your Aptos). The phone opens
documents view-only until you tap the pencil, as you asked.

**Choices still waiting** (§1 above): the intro documents (they stay ODF
meanwhile), and Word's Simple Markup.

**Zotero:** euoffice talks to your local Zotero and has no sync of its own —
your library stays in Zotero, synced by Zotero's own sync and apps.
**Zotero from your own Zotero (desktop, about 2 minutes):** in Zotero 7,
Settings › Advanced › tick "Allow other applications on this computer to
communicate with Zotero". Start euoffice, open a text document: a Zotero
menu should appear in the References tab, showing your library, with no
API key set. (In every euoffice before 16 December this could not work; it
needs the new one.) The styles Zotero has on this computer work with no internet; the full list of styles needs it.

---

## 4. Link Signal to eumessages (about 5 minutes; first real test)

This has never talked to Signal's servers. It's built to Signal's own
"linked device" rules (like Signal Desktop), so your account isn't at risk.
At worst the link fails or Signal drops it.

1. In eumessages, go to Settings › Signal › Link with Signal. A code appears.
2. Scan that code from Signal › Settings › Linked devices › "+".
   - **The catch:** if Signal is on the same phone, you can't point the
     phone at its own screen. Take a screenshot of the code, open it on
     the computer screen, and scan it from there.
3. If it links, send yourself a message from another person or device and
   see it arrive in eumessages.
4. If it fails, send me the exact message on screen. Unlinking is one tap
   in eumessages plus removing it from Signal's Linked devices.

---

## 5. Only when you want them

- **Telegram in eumessages:** register an app at https://my.telegram.org
  (API development tools; any name, e.g. "eumessages"). It gives an
  `api_id` and `api_hash`. Send me those and I'll build Telegram.
- **Google ratings and hours in eumaps:** `eumaps/docs/HOSTING.md` §7 has
  the step-by-step list. It needs a Google Cloud project with billing, so
  it waits until you decide it's worth it.

---

## 6. After each round

    ./install-phone.sh                  # the whole family
    ./install-phone.sh euview eumaps    # or only the ones named

On the computer, `./install-desktop.sh` works the same way. Start the apps
from the menu or tray afterwards.
