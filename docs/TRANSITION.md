# Moving to eusuite, one system at a time

For anyone coming from 1Password, Gmail, Kindle, Zotero, SmartTube and the like. Each step replaces one old program
and stands alone. Every step has the same four parts: what to **do**, how it should **work** once you are over, what to
**test** before you trust it, and what it **cannot do yet**. They are numbered in a good order to take them (the ones
others lean on first), but each stands alone: skip any, stop anywhere. No step breaks the old program, so you can
always go back.

You need an Android phone, a computer with Linux (the steps are written for Ubuntu with GNOME), or both.

| # | From | To | Ready? |
|---|---|---|---|
| 0 | | Install the apps | Do this first |
| 1 | 1Password | eusafe | Yes. Keep 1Password for a month beside it |
| 2 | Chrome or Firefox | eubrowser | Yes |
| 3 | Thunderbird, or Gmail's page | eumail on the computer | Yes |
| 4 | GNOME Files | eufiles | Yes: one switch in eufiles' Settings (folders and "Show in folder"); new, not yet tried on this computer |
| 5 | Google Calendar or Outlook | eucalendar | Yes |
| 6 | Zotero | eureferences | First try. Keep Zotero for shared papers |
| 7 | Kindle | eubooks | Yes: every book at once, with one switch in eubooks |
| 8 | Signal and WhatsApp | eumessages | New: keep the original apps |
| 9 | Gmail's app | eumail on the phone | Yes, with an app password |
| 10 | SmartTube, or YouTube on a TV | eutube on a TV, a projector or a computer's screen | New: keep SmartTube until yours works |
| 11 | Word or WPS | euoffice | Yes |

## Extras you can switch on

Each of these is an extra and is off until you set it up; the apps work without them. Each joins the original service
the way that service allows, but none has been proven against the real one yet, so keep the original app until yours
works. "Tried" is what has been checked so far.

| Extra | App | What it gives | You do | Tried |
|---|---|---|---|---|
| Signal, linked | eumessages | Your Signal chats in the one inbox: pictures, replies, reactions, edits, unsending, read marks | Step 8 | Against a made-up Signal only |
| WhatsApp, linked through its own page | eumessages | Your WhatsApp chats whole, and answering from the inbox | Step 8 | Against a made-up page only |
| A WhatsApp backup, read with your key | eumessages | Old WhatsApp history and its pictures | eumessages › Settings › Where messages come from › WhatsApp backup; your 64-digit key from WhatsApp › Chats › Chat backup › End-to-end encrypted backup | Against a made-up backup only |
| eusafe paired with eubrowser | eubrowser, eusafe | Your logins filled and saved, as 1Password's browser extension does | Accept the pairing the first time eubrowser asks (step 1, step 2) | Here, with test entries |
| eusafe as the phone's autofill | eusafe | Logins filled in other apps | Step 1, point 5 | Compiled, never run on a phone |
| Your Zotero, read | eureferences, euoffice | Your library and live citations | Step 6; Zotero's "Allow other applications…" switch | One real library read, nothing written |
| Kindle highlights | eubooks | Highlights placed in your own EPUBs, every book at once | Step 7: the switch "All books at once from Kindle in a browser" | Made-up exports and a stand-in of Amazon's notebook page only |
| Films and series | eutube | Netflix, Disney+ and others in the one search | Step 10, last part; a free key | Made-up catalogue only |
| The phone as the TV's remote | eutube | Play on TV, controls from the phone | Step 10 | Made-up TV and phone only |
| Notification access | eumusic, eumessages | Every player in one place; every app's messages in the inbox | Android asks the first time; Settings › Apps › Special access › Notification access | eumessages: yes. eumusic: never run |
| The phone and computer joined by Bluetooth | eusync | Links, the clipboard, a file or a one-time code sent between them; the phone's texts on the computer | Pair in eusync on both | Never over real Bluetooth |
| Google sign-in for eumail on the phone | eumail | Sign in with Google instead of an app password | Nothing: it comes in an eumail built after eusuite's maker registers it with Google; until then an app password (step 9) | Built, waiting for that registration; never run against Google |

## 0. Install the apps

In a terminal, from the folder that holds eusuite's source:

    ./install-desktop.sh                      # every app on this computer, or name the ones you want
    ./install-phone.sh                        # the same for the phone
    eushell/install.sh                        # GNOME only: other programs' windows as tabs; then log out and in

- For the phone, first switch on **USB debugging** (Settings › About phone › tap "Build number" seven times; then
  Developer options › USB debugging), connect it by cable and say yes on its screen.
- Each script builds first, then installs: the first time this can take an hour or more. Run one at a time.
- Each script ends with one line per app: installed, NOT YET (close the app and run it again) or NOT INSTALLED and why.
- An app that was open keeps running as it was until it is closed and opened again.
- `install-phone.sh` looks for Android's tools at the two addresses near its top (`JBR` and `ADB`). On another computer,
  change those two lines. Ready-made downloads do not exist yet.

## 1. 1Password → eusafe

**Do**
1. 1Password on the computer: File › Export › your account › **1PUX**. Save it on this computer's own disk, not
   in a synced folder.
2. eusafe: Settings › Bring in passwords › choose the file. It shows what would come in before anything is
   written, and the whole import can be undone.
3. "Delete the export file…" in eusafe, then empty the bin. Until then anyone who opens that file reads it all.
4. Sign in to each site that uses a **passkey** and make a new one for eusafe: 1Password's do not come across.
5. On the phone: eusafe's settings, the filling page, leads to Android's own "Autofill service". Choose eusafe.
6. Keep 1Password, unused, for a month. Then close it.

**How it should work**
- You unlock eusafe once with your PIN, passphrase or finger. In eubrowser, clicking a login box shows your login for
  that site; a click fills it. Nothing is filled without your pick.
- At a new-password box it suggests one, and the save bar offers to keep what you typed.
- A login not saved for the page you are on is confirmed in eusafe's own window.
- Your one-time codes, cards, notes and attached files are in eusafe beside the logins.
- The vault reaches your phone through eusync, after one yes to a plain prompt.

**Test**
- Ten entries you know, with a one-time code, a card and an attachment among them.
- Sign in to three sites in eubrowser, and in one app on the phone.
- Change a password through the suggestion, close everything, sign in with it.
- Settings › Test your recovery, with the 24 words.

**Cannot do yet**
- The import follows 1Password's documented format and is new. Compare the counts; if something looks wrong, undo it and
  keep the export until you know.
- Passkeys cannot be used on the computer yet, only on the phone.

## 2. Chrome or Firefox → eubrowser

**Do**
1. Computer: Settings › Default Apps › Web › eubrowser. Phone: Settings › Apps › Default apps › Browser app › eubrowser.
2. From Firefox: the first start offers to bring your whole profile over (later: the app menu › "Bring over from
   Firefox…"). From Chrome: Settings › General › Import browser data.
3. Pair it with eusafe when asked (step 1), and it fills your logins.

**How it should work**
- Translate a site once and it stays translated: links inside it, and tabs opened from it.
- Files, mail and documents opened from it come up as tabs beside the page.

**Test:** translate a site, follow three links, open one in a background tab. All in your language.

**Cannot do yet:** nothing known.

## 3. Mail on the computer → eumail

**Do**
1. Start **eumail** from the menu and add your accounts (it starts empty; "Import" can bring them from a Thunderbird
   profile). Gmail's sign-in works here.
2. Make it the program for mail links, if you want that:

       xdg-mime default eumail.desktop x-scheme-handler/mailto

   To go back, the same line with your old program, for example `thunderbird_thunderbird.desktop`.
3. The gear lists the other addresses your Gmail sends from; one click adds one or all, each with the signature your
   sent mails from it carry.

**How it should work**
- It is Thunderbird underneath, with its own profile. Your mail stays on Google's server, so the old program shows
  the same mail at any time.
- Names: whatever first or last name an address has ever used finds it, the one you use now on top.
- Files dropped on a mail are attached, from GNOME Files, eufiles, eubrowser's Downloads or another mail.

**Test**
- Send yourself a mail of several lines and blank lines: it arrives line for line.
- Type a first name whose newer address never came up before.
- Drag a file in from eubrowser's Downloads.
- Forward a mail with an attachment: the attachment arrives.

**Cannot do yet:** nothing.

## 4. GNOME Files → eufiles

**Do**: in eufiles, Settings › This computer's file manager › **Open folders for other programs**. If GNOME Files
is open, it closes (its windows with it). Then pin eufiles to the dock (right-click its icon › Pin to Dash) and unpin
Files. To go back, turn the same switch off: GNOME Files becomes the program for folders again.

**How it should work**
- Any program that opens a folder opens it in eufiles. Downloads, Documents and drives are in its sidebar.
- **"Show in folder"** in a browser's downloads or another program opens the folder in a new eufiles tab with the
  file picked. If eufiles is closed, it starts for it.
- A click on a name opens it; Delete goes to the bin, and deleting for good is a separate, asked choice.

**Test**
- `xdg-open ~/Downloads` opens eufiles.
- Download something in eubrowser, then "Show in folder" in its Downloads list: eufiles opens Downloads with the
  file picked. Close eufiles and do it again: eufiles starts and does the same.
- Plug in a USB stick: it is listed, opens, and a file copies both ways.
- Drag a file from eufiles onto a mail in eumail.
- Delete a file, find it in Trash, put it back.

**Cannot do yet**
- Programs that ask for a file's "Properties" get the file picked in its folder: eufiles has no separate
  properties window.
- The window that asks "which file?" inside other programs stays GNOME's. So do icons on the desktop.
- Keep GNOME Files installed: other parts of Ubuntu use it.

## 5. Google Calendar or Outlook → eucalendar

**Do**
1. In the old calendar, export it as a file (.ics). Google: Settings › Import and export › Export; it comes as a .zip,
   so unpack it first.
2. eucalendar: the calendars page › Import a calendar file.
3. On the phone you can instead let it show the calendars other apps already keep there.

**How it should work**
- Swipe for the next month or day; touch the month's name to jump to another; hold a day to add an event.
- Bringing in a newer export updates what is there and doubles nothing.
- It shows no notifications. "Remind me in eumeter" on an event hands the reminder over.

**Test:** a repeating event, an all-day one and one in another time zone, against the old calendar.

**Cannot do yet:** it has no internet, so a change made in Google's calendar comes only with a new export, or on the phone
through Google's own app.

## 6. Zotero → eureferences

Ready for a first try; keep Zotero installed, nothing in it is changed.

**Do**
1. `./install-desktop.sh eureferences`, then open it from the menu.
2. With Zotero open: **Read my Zotero library**. Your whole library should come in; compare the count with Zotero's.
   Press it again any time; only what is new or different is taken.
3. A paper you are writing: open its .docx there. Typed citations that match one work for certain can be made
   live, or the whole paper put into another style. It writes a new file and leaves yours as it was.

**How it should work:** citations stay Zotero's own kind in the .docx, so people with Word and Zotero go on editing the
same paper.

**Test:** in Word with Zotero (yours or a colleague's) open `docs/samples/eureferences-live-citations.docx` (invented
works). Zotero › Refresh should find three citations and the list, and Document Preferences should change their style.
**Until that holds for you, keep writing shared papers with Zotero.**

**While you write**
- In euoffice on the computer, with eureferences installed (`./install-desktop.sh euoffice eureferences`): a
  **References** button in a text document's bar checks the citations against the list and your library, cites from
  your library as Zotero's own live fields, restyles, and proposes corrections you take one at a time.
- Zotero's own button in euoffice keeps working beside it: in Zotero 7, Settings › Advanced › tick "Allow other
  applications on this computer to communicate with Zotero".
- In Word or Google Docs the same panel comes as an add-on, for now only for eusuite's maker to try (the developer
  steps); in the stores later.

**Cannot do yet:** the References panel is new and has met only a made-up paper; try it on a copy of a real one first.

## 7. Kindle → eubooks

**Do**
1. Put the EPUBs you own into eubooks: "Find my copies in a folder", or drop them on the window.
2. Books read on a Kindle e-reader: connect it by USB with eubooks open. All its highlights come at once.
3. Books read in the Kindle app, all at once:
   1. Switch it on first: eubooks › Bring your Kindle › **More** › **All books at once from Kindle in a browser**.
   2. On the computer, press **Open the helper page** there and drag its link "eubooks: Kindle notes" to your
      browser's bookmarks bar. (On the phone: **Copy the helper**, then make a bookmark with it as the address.)
   3. Open `read.amazon.com/notebook` in that browser, signed in, and click the bookmark. Leave the page open until
      its small box says "saved" (about a second a book).
   4. Put the file it saved, `kindle-notebook-<date>.html`, in `~/Documents/eubooks/From Kindle/` or drop it on
      eubooks' window. With "Also look in Downloads" on (same place), it is found by itself. On the phone, share
      the file to eubooks.

   The other way, one book at a time: in the Kindle app open the book › notebook icon › Export notebook › None ›
   share to **eubooks**. Use it when the helper cannot run (some phone browsers do not run bookmarks).

**How it should work**
- Books you own as EPUB get their highlights placed in the text. The others are kept as a book of highlights only, and
  are placed the day a copy arrives.
- A book opens where you left it, and the page follows your finger.

**Test:** one book with many highlights. Count them against Kindle's, and look at three in the text. Run the helper
again a week later: nothing doubles, and a highlight you removed in eubooks stays removed.

**Cannot do yet**
- Kindle cuts highlights short in the app's export and on its notebook page once a book's limit is reached; the
  e-reader's file has no limit.
- The helper has only been run against a stand-in of Amazon's page. If Amazon changes its page, it may stop
  finding your books; the one-book-at-a-time way still works.

## 8. Signal and WhatsApp → eumessages

Both keep working in their own apps; eumessages joins as a linked device, as a computer does.

**Do, Signal** (about 5 minutes)
1. In eumessages: Settings › Signal › Link with Signal. A code appears.
2. Scan that code from Signal › Settings › Linked devices › "+".
   - **The catch:** if Signal is on the same phone, you can't point the phone at its own screen. Take a screenshot of
     the code, open it on the computer screen, and scan it from there.

**Do, WhatsApp** (about 3 minutes)
1. In eumessages: Settings › WhatsApp's own page › Link WhatsApp.
2. On the page choose "Log in with phone number" and enter your number; it shows a code.
3. In WhatsApp: Linked devices › link with a phone number instead › enter the code.

**How it should work**
- One inbox. A chat shows whole, with pictures, and you answer from there.
- Signal: reactions, editing, unsending and read marks too.
- WhatsApp: what its page shows, and what its notifications carry.

**Test**
- Have someone write to you; see it arrive in eumessages, and answer from there.
- The same chat in the original app shows your answer.
- Unlink is one tap in eumessages, plus removing it from the app's Linked devices.

**Cannot do yet**
- Both links are new and little tried. They join the way Signal Desktop and WhatsApp Web do, and can be removed at any
  time from the original app's Linked devices.
- With Signal linked, both apps notify. Silence one of them in Android's settings.
- Telegram is not there yet.
- Text messages: eumessages can be the phone's SMS app, but has no picture or group texts yet. Leave it if you use those.

## 9. Mail on the phone: Gmail's app → eumail

**Do**
1. `./install-phone.sh eumail`, then open it.
2. Only if your eumail has no "Sign in with Google" (point 3): make an *app password* on a computer: Google Account › Security › 2-Step Verification › App passwords. It is 16
   letters, shown once. (Google offers it only when 2-Step Verification is on.)
3. In eumail, add your Gmail account. With an eumail that offers **Sign in with Google**, use it: Google's page says it
   hasn't verified eumail, then Advanced › Go to eumail. Otherwise, or if Google refuses, choose to enter a password
   and use the 16 letters. If it asks for
   servers: IMAP `imap.gmail.com` port 993, SMTP `smtp.gmail.com` port 465, both SSL/TLS, your full address as name.
4. Turn on notifications for the Inbox only, if you are asked.
5. In eumessages: Settings › Mail. Choose how mail shows there: one place, two sides, or a separate app.
6. Once it has run for a few days, switch off notifications in Gmail's app, so each mail is told once.

**How it should work**
- The same mail as on the computer, with read and sent kept alike, since both use Google's server.
- New mail is told within moments on an account with push. Only the Inbox count is amber.
- Writing to someone offers the people of your mails beside your contacts.

**Test**
- Read a mail on the phone: it is read on the computer. Send one from the phone: it is in Sent on the computer.
- A mail sent to you arrives with the screen off.
- Attach a photo and send it to yourself.

**Cannot do yet**
- "Sign in with Google" needs an eumail built after its registration with Google (the developer's step). Before that, an
  app password does the same job. Once registered, at most 100 Google accounts can sign in until Google verifies
  eumail; past that, app passwords.
- A work or school account may not allow app passwords. Such an account has to wait for that registration.

## 10. SmartTube or YouTube on a TV → eutube

eutube is SmartTube with eusuite's look, plus a phone app that browses, plays and is the TV's remote. It installs
**beside** SmartTube, so you can try it without removing anything.

### On a projector, a TV or a box that runs Android

**Do**
1. If you have SmartTube there: Settings › Backup/Restore › Backup app data. Write down where it says the file went.
2. Let the projector install apps from files. In its Settings, under Apps › Security (or Privacy) › **Unknown sources**
   (or "Install unknown apps"), allow the app you will use to open the file: **Downloader** in way A, the file manager
   in way B.
3. Put eutube on it, whichever way is easiest. The file is always `eutube-universal.apk`: it fits every processor.

   **A. Over Wi-Fi, with the Downloader app** (from the projector's app store; the usual way SmartTube gets there)
   - On the computer, in eusuite's folder:

         cd eutube/android/out
         hostname -I                       # the first number is the computer's address
         python3 -m http.server 8000       # leave it running; Ctrl+C when you are done

   - On the projector, on the same Wi-Fi: open Downloader and enter `http://ADDRESS:8000/eutube-universal.apk`, with the
     computer's address. It downloads and offers **Install**.
   - Back on the computer, press Ctrl+C. While it runs, anyone on your network can fetch the files in that folder.

   **B. With a USB stick**
   - Copy `eutube/android/out/eutube-universal.apk` to the stick, plug it into the projector, open its file manager,
     choose the file, **Install**.

   **C. From the computer, with nothing typed on the projector**
   - On the projector: Settings › About › press OK on "Build" seven times; then Developer options › **USB debugging** (or
     "Network debugging") on. Its address is under Settings › Network.
   - On the computer:

         adb connect ADDRESS:5555          # say yes on the projector
         adb -s ADDRESS:5555 install -r eutube/android/out/eutube-universal.apk
         adb disconnect

   - On Android 11 and newer use Developer options › Wireless debugging instead: "Pair device with pairing code" shows an
     address and a code for `adb pair ADDRESS:PORT`, and the page itself shows the address for `adb connect`.
   - Turn debugging off again afterwards.
4. Open eutube. If it is not on the first screen, it is under Apps › See all. It starts with the TV's interface by itself
   on anything with no touch screen.
5. Sign in if you want your own subscriptions: Settings › Accounts. It shows a code to enter on your phone or computer.
6. Your SmartTube settings: Settings › Backup/Restore › restore, and choose the file from point 1. It should be taken,
   but has not been tried; setting the few things you use again is the sure way.
7. On your phone install eutube too (`./install-phone.sh eutube`). With both on the same Wi-Fi, touch the **TV icon**: the
   projector is listed by its name. Touch it once; from then on the phone is its remote.
8. **Films and series on the TV** (don't skip it: it is the one device where the key is easy to forget). On the TV:
   eutube › Settings › Search › Films and series › the key field. Paste the free key (below) rather than typing it:
   copy it on your phone, then paste with the Google TV app's keyboard, if your TV works with it. Tick the services you
   have and check the country.

**How it should work**
- Find something on the phone, "Play on TV", and it plays there. The phone has play, pause, seek, next and volume, and
  keeps them in its notification.
- YouTube's own phone app can cast to it as well.
- No adverts, and sponsors' messages in a video are skipped, as in SmartTube.
- It never updates itself. To update, install the newer file over it the same way; your settings stay.

**Test**
- A video started from the phone; pause, seek, and volume from the phone.
- Turn the projector off and on: eutube opens, and the phone finds it again.
- Then, and only then, remove SmartTube if you like.

**If something is wrong**
- *"App not installed"*: a file that did not download whole, no space left, or an eutube made on another computer is already
  there. Remove that one first.
- *The phone does not see it*: both on the same Wi-Fi, not a guest network. Otherwise on the projector: Settings › Remote
  control › on, then **Add device**, and type the code it shows on the phone.
- *The picture stutters*: choose a lower quality in the player; a small projector may not manage 4K, or 60 frames a second.

### On a screen joined to a computer

**Do:** `./install-desktop.sh eubrowser eutube`, close eubrowser once and open it again, then open **eutube** from the menu.
It fills the screen that is not the laptop's own.

**How it should work**
- The phone finds it like any TV and controls it the same way. Move the mouse for its bar: which screen, in a window or
  full, whether marked parts are skipped, whether phones can find it, Close.
- It is YouTube's own TV page with its adverts taken out, not SmartTube's interface.

**Test:** start a video from the phone's TV icon, pause it, and move it to the other screen from the bar.

**Cannot do yet:** it is new, and YouTube's page has not been tried with it yet.

### Netflix, Disney+ and others in the same search (phone, TV and computer)

**Do**, once on each device
1. Get a free key at `developers.movieofthenight.com`: it belongs to the catalogue that knows what is on each service.
   No card is needed; it covers 1,000 searches a month.
2. Phone: eutube's Settings › Films and series › Your key, then tick the services you have. TV: Settings › Search › Films and
   series. To save typing the key with a remote, paste it from the Google TV app on your phone, if the TV works with it.
   Computer: move the mouse in eutube › Films and series, then the same.
3. Check the country. On a phone or TV, install the services' own apps and sign in to them as usual. On the computer you
   sign in on the service's page the first time you open a title.

**How it should work**
- Search as always. On the phone and the TV, "Films and series" stands over YouTube's results, and a title opens in its own app.
- On the computer a strip with the titles rises at the foot of the screen; click one, or press Tab and Enter. Ctrl+F opens
  it any time, with a search of its own. The service's page fills the screen; the mouse brings **Back to YouTube**
  and **Open in my browser**. A video started from the phone comes back in front by itself.

**Test:** search a title you know is on each service, on each device, and play it.

**Cannot do yet:** it is new. Some apps may open without going to the title. If a service will not play in eutube on the
computer, use Open in my browser. Sending a film from the phone to the TV is not there.

## 11. Word or WPS → euoffice

**Do**, if euoffice should open office files by itself:

    xdg-mime default euoffice.desktop \
      application/vnd.openxmlformats-officedocument.wordprocessingml.document \
      application/vnd.openxmlformats-officedocument.spreadsheetml.sheet \
      application/vnd.openxmlformats-officedocument.presentationml.presentation \
      application/msword application/vnd.ms-excel application/vnd.ms-powerpoint

To go back, the same with your old program, for example `wps-office-prometheus.desktop`.

**How it should work**
- A document opens ready to edit on the computer, and to read on the phone until you tap the pencil.
- It saves as the Microsoft format it was. The page stays on the screen while it loads and zooms.
- On the phone, touching commented words opens the comment.

**Test**
- A real .docx, .xlsx and .pptx of yours: look, change a word, save, and open it in the old program.
- Scroll and zoom a long one. No grey flashes.
- On the phone: a document with comments, and a pinch.

**Cannot do yet:** nothing known.
