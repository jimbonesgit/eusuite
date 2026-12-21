# Moving to eusuite, one system at a time

> **Jim's first run: pick up here** (written 20 December 2026; only for Jim, and goes once this is done)
>
> The Gmail account has been removed from eumail on the phone. First, in euinstaller: **Updates** › **Check for updates** › **Update all**
> (eumail's sign-in screens now say what each kind of account needs; euinstaller is a store now, with a page for every app). Then:
>
> 1. Get the sign-in code onto the phone: the part after `google.client_id=` in
>    `eumail/android/oauth-clients.local.properties`. Send it to yourself privately (Signal › Note to Self).
> 2. eumail: **Start**, type the Gmail address, **Next**, leave the password empty, touch **I have a sign-in code for Google** and
>    paste it.
> 3. **Sign in with Google**. If Google says it hasn't verified eumail: **Advanced** › **Go to eumail** › allow it.
> 4. "Error 400" instead? Go back, **Use an app password or another code**, and follow "with an app password" in
>    [step 9](#9-mail-on-the-phone-gmails-app--eumail). Say which of the two happened.
> 5. eusync: sync once more, to see that Google Drive still lets it in.
> 6. Once, on the computer, so that every app there updates itself from now on:
>    `cd ~/Documents/GitHub/measure && scripts/desktop-updates/follow-releases.sh`
> 7. Then start at [step 0](#0-get-the-apps) as a newcomer would. Wherever you hesitate, note the step and what you saw.

For anyone coming from 1Password, Gmail, Kindle, Zotero, SmartTube and the like. Each step replaces one old program
and stands alone. Every step has the same four parts: what to **do**, how it should **work** once you are over, what to
**test** before you trust it, and what it **cannot do yet**. They are numbered in a good order to take them (the ones
others lean on first), but each stands alone: skip any, stop anywhere. No step breaks the old program, so you can
always go back.

You need an Android phone (Android 8 or newer; eusafe needs Android 11), a computer with Linux (64-bit; the steps are written for Ubuntu 26.04,
which euoffice also needs), or both. Nobody has to build anything: the apps are ready-made, and one small app,
**euinstaller**, gets them and keeps them up to date. Start with step 0.

How the steps are written: **bold** is a button or a line you touch; "Settings › Mail" means open Settings, then Mail.
In most of these apps Settings is the gear at the top; if a small menu opens, choose **Open settings**. Settings has a
search box, which finds any line named here.
Lines set apart like this one are typed in the computer's Terminal (press the Super key, type "terminal", Enter):

    echo hello

| # | From | To | Ready? |
|---|---|---|---|
| 0 | | Get the apps, with euinstaller | Do this first |
| 1 | 1Password | eusafe | Computer: yes. Phone: filling in other apps is not yet tried on a real phone. Keep 1Password for a month beside it |
| 2 | Chrome or Firefox | eubrowser | Yes |
| 3 | Thunderbird, or Gmail's page | eumail on the computer | Yes |
| 4 | GNOME Files | eufiles | Built, little tried: one switch in eufiles' Settings (folders and "Show in folder") |
| 5 | Google Calendar or Outlook | eucalendar | Yes |
| 6 | Zotero | eureferences | First try, not yet on a real manuscript. Keep Zotero for shared papers |
| 7 | Kindle | eubooks | Books: yes, every kind, on the computer. Needs the next version. On the phone PDFs and books from the computer are not yet tried on a real one |
| 8 | Signal and WhatsApp | eumessages | Built, not yet tried with a real account: keep the original apps |
| 9 | Gmail's app | eumail on the phone | Yes, with an app password. The sign-in code is not yet tried with Google |
| 10 | SmartTube, or YouTube on a TV | eutube on a TV, a projector or a computer's screen | Built, not yet seen on a real TV: keep SmartTube until yours works |
| 11 | Word or WPS | euoffice | Yes |

## Extras you can switch on

Each of these is an extra and is off until you set it up; the apps work without them. Each joins the original service
the way that service allows, but none has been proven against the real one yet, so keep the original app until yours
works. "Tried" is what has been checked so far.

| Extra | App | What it gives | You do | Tried |
|---|---|---|---|---|
| Signal, linked | eumessages | Your one-to-one Signal chats in the one inbox: pictures, replies, reactions, edits, unsending, read marks | Step 8 | Against a made-up Signal only |
| WhatsApp, linked through its own page | eumessages | Your WhatsApp chats whole, and answering from the inbox | Step 8 | Against a made-up page only |
| A WhatsApp backup, read with your key | eumessages | Old WhatsApp history and its pictures | eumessages › Settings › Where messages come from › WhatsApp backup: switch it on and choose the folder it names; your 64-digit key is in WhatsApp › Settings › Chats › Chat backup › End-to-end encrypted backup | Against a made-up backup only |
| eusafe paired with eubrowser | eubrowser, eusafe | Your logins filled and saved, as 1Password's browser extension does | One yes, at the first login box: step 2, point 3 | Here, with test entries |
| eusafe as the phone's autofill | eusafe | Logins filled in other apps | Step 1, point 8 | Compiled, never run on a phone |
| Your Zotero, read | eureferences, euoffice | Your library and live citations | Step 6; Zotero's "Allow other applications…" switch | One real library read, nothing written |
| Kindle highlights | eubooks | Highlights placed in your own EPUBs, every book at once | Step 7: the switch "All books at once from Kindle in a browser" | Made-up exports and a stand-in of Amazon's notebook page only |
| Films and series | eutube | Netflix, Disney+ and others in the one search | Step 10, last part; a free key | Made-up catalogue only |
| The phone as the TV's remote | eutube | Play on TV, controls from the phone | Step 10 | Made-up TV and phone only |
| Notification access | eumusic, eumessages | Every player in one place; every app's messages in the inbox | Android asks the first time; Settings › Apps › Special access › Notification access | eumessages: yes. eumusic: never run |
| The phone and computer joined by Bluetooth | eusync | Links, the clipboard, a file or a one-time code sent between them; the phone's texts on the computer | Pair them in both Bluetooth settings, then switch the link on in eusync › Nearby on both, and check that both show the same code | Never over real Bluetooth |
| Google sign-in for eumail on the phone | eumail | Google's own sign-in page instead of an app password | A sign-in code, from Jim or of your own (step 9) | Built; never run against Google |

## 0. Get the apps

### On the phone (5 minutes)

1. On the phone, open this address in its browser. The download starts by itself:

   `https://github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.apk`

   If the browser asks whether to keep the file, keep it.
2. Open the downloaded file (the browser's Downloads, or the Files app › Downloads).
3. Android says your phone isn't allowed to install apps from there: **Settings** › switch on **Allow from this
   source** › Back › **Install**. If Play Protect says it doesn't know the app: **More details** › **Install anyway**.
   Both are Android's usual questions for an app that is not from its store.
4. Open **euinstaller**. At the top touch **Allow euinstaller to install apps**, switch it on, and come back.
5. Touch an app's name to see what it does: pictures, features, what it asks for, what it cannot do yet. Beside each
   app you want, touch **Get**, and say yes when Android asks. If one says **Needs a newer Android**, this
   phone is too old for that one. What this guide uses:

   | App | For |
   |---|---|
   | eusafe | passwords |
   | eubrowser | the web |
   | eumail | mail |
   | eucalendar | your calendar |
   | eubooks | your books |
   | eumessages | chats |
   | euoffice | documents |
   | eutube | YouTube |
   | eumeter, eusync | a diary of your day, and what carries it and your passwords between phone and computer |

From then on euinstaller brings newer builds once a day on Wi-Fi. On Android 12 and newer it does so without asking
(the first time for an app you installed another way, it asks once). **Updates** › **Check for updates** does it at once,
and says what each update brings.

If an app later says Android **restricted** a setting (notification access, autofill): Settings › Apps › that app ›
**⋮** at the top › **Allow restricted settings**, then try again.

### On the computer (10 minutes)

1. Open this address in the computer's browser; it saves a file to Downloads:

   `https://github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.deb`

2. In the Terminal (it asks for your password; nothing shows while you type it):

       sudo apt install ~/Downloads/euinstaller.deb

   A last line about "unsandboxed" download or `_apt` is harmless.
3. Open **euinstaller** from your apps. Click an app's name to see what it does; click **Get** beside the ones you want
   (all of them are about 1.7 GB). It asks for your password.

   Rather type? `sudo eu-apply-updates get all` gets every app, or name them: `sudo eu-apply-updates get eusafe eumail`.
4. Open them there (**Open**) or from the menu like any program. eubrowser, eumail and eutube set themselves up the first time you open
   them (they fetch Firefox or Thunderbird, which they are built on, from Mozilla; a minute or two).
5. Only if you want other programs' windows as tabs inside these apps, and only on Ubuntu's normal desktop (GNOME): get **eushell** in euinstaller too, log
   out and in, then:

       gnome-extensions enable eushell@eumeter.com

From then on the computer looks for newer builds once a day, and each app takes its new version the next time it is
closed. An app that is open is never closed for you.

### Phone and computer together (10 minutes, only if you want your passwords on both)

eusync carries things between the two through a folder in your own Google Drive, or your own server. It travels with
**eumeter**, a diary of your day, so eumeter has to be on the phone first, even if you don't use it yet.

1. Phone: open **eumeter**. Its short tour has a page "Where your record lives": **Choose a folder** (Documents is fine).
2. Phone: open **eusync** › **I already use eumeter on this phone** › **Continue** › pick that same folder › **Set up
   record sync…** › **Google Drive** › sign in.
3. Computer: open **eusync** › **I already use eumeter — here or on another device** › **Google Drive** › **Open browser
   and sign in**, with the same Google account. If Google warns that the app is unverified: **Advanced**, and continue.

(For developers who would rather build the apps: [README](../README.md#getting-them).)

## 1. 1Password → eusafe

On the computer, get eubrowser too (step 0): it is what fills your logins there.

**This computer only, or your phone too?**
- **Only this computer:** do 1 to 5, and stop there. The phone can join any day; nothing has to be done twice.
- **Both:** first "Phone and computer together" in step 0, unless eusync already syncs on both. Then 1 to 8, straight
  through.

**Do**
1. 1Password on the computer: File › Export › your account › **1PUX**. Save it on this computer's own disk, not
   in a synced folder. Have a pen and paper ready.
2. Open **eusafe** on the computer › **Bring in passwords**, and choose a passphrase. eusafe then shows you **24
   recovery words**: write them on paper, and type four of them back from it. They are the only way back in if this
   computer is lost or you forget the passphrase, so keep the paper safe. (No pen? **Later** goes on without them, and
   eusafe's first page keeps asking until it is done.)
3. The import page opens by itself: **Choose the export file**. It shows what would come in before anything is written,
   and the whole import can be undone.

   Already set eusafe up? Open it: it asks for the 24 words if they are not written down yet, and **Bring in
   passwords** is on the same page.
4. **Delete the export file…** in eusafe. If it can't delete it from there, delete it yourself and empty the bin. Until
   then anyone who opens that file reads all your passwords.
5. Sites where you sign in with a **passkey** (a finger or face instead of a password): 1Password leaves passkeys out of
   its export and gives no list of them. To find them, type `=passkey` in 1Password's search, then plain `passkey` to
   catch any the first missed. At each of those sites sign in once more and make a new one, in eubrowser after step 2,
   point 3. Keep 1Password until that is done.
6. Computer, for the phone: the import page ends with **Also on your phone?** (later: eusafe's first page › **Your other
   devices**). Press **Keep it with eusync**, and wait until it says **Sent**.
7. Phone: open **eusafe**. Its first page says your vault is in eusync: **Open your vault on this phone** (if it says
   it is still looking, wait a moment, or open eusync and let it sync). It is fetched while you watch. Choose a PIN (and
   your finger), then type your 24 words, once: it opens by itself, and from then on opens with the PIN or finger.
8. Phone: eusafe › Settings › Autofill › **Open Android's autofill list**, and choose eusafe.
9. Keep 1Password, unused, for a month. Then close it.

From then on a password changed on one is on the other after a **Quick sync** on each.

> **Apps from before 21 December 2026** (release 2026-12-20.4 and older) name this differently and do not carry the vault
> with Quick sync. There, for 6: eusafe › Settings › Recovery › **Keep a copy outside this computer** › **Keep it with
> eusync**, then **Full check** in eusync. For 7: **I have a recovery phrase** › **Bring it back with eusync**, then **Full
> check** in eusync on the phone, then **Look again** in eusafe. Updating both apps on both devices first is easier.

**How it should work**
- You unlock eusafe once with your PIN, passphrase or finger. In eubrowser, clicking a login box shows your login for
  that site; a click fills it. Nothing is filled without your pick.
- At a new-password box it suggests one, and the save bar offers to keep what you typed.
- A login not saved for the page you are on is confirmed in eusafe's own window.
- Your one-time codes, cards, notes and attached files are in eusafe beside the logins.

**Test**
- Ten entries you know, with a one-time code, a card and an attachment among them.
- Sign in to three sites in eubrowser (after step 2, point 3), and in one app on the phone.
- Change a password through the suggestion, close everything, sign in with it.
- Settings › Recovery › **Test your recovery**, with the 24 words.

**Cannot do yet**
- The import follows 1Password's documented format and is new. Compare the counts; if something looks wrong, undo it and
  keep the export until you know.
- Passkeys on the computer work in eubrowser only.

## 2. Chrome or Firefox → eubrowser

**Do**
1. Computer: at its first start eubrowser asks to be your browser: **Make default** (later: Settings › Apps › Default
   Apps › Web). Phone: Settings › Apps › Default apps › Browser app › eubrowser.
2. Computer, from Firefox: close Firefox; eubrowser's first start offers to bring your whole profile over (later:
   right-click its icon › "Bring over from Firefox…"). From Chrome: Settings › General › Import browser data. On the phone
   eubrowser starts empty.
3. Computer: let eusafe fill your logins, once. Click into the login box of any site: eubrowser asks **Fill your logins
   from eusafe?** Choose **Connect eusafe**, then **Allow** in eusafe's window. Your logins for that site then show under the box.

   No question under the box? Then eubrowser is from before 21 December 2026: update it in euinstaller, and close and open it.

   On the phone, eusafe fills eubrowser as it does every app: step 1, point 8.

**How it should work**
- Translate a page (the ☰ menu › Translate page…) and the whole site stays translated: links inside it, and tabs opened from it.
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
3. If your Gmail also sends from other addresses: the gear › **Your other addresses (send as)**. Once your Sent folder has
   loaded it lists the ones found there; one click adds one or all, each with the signature your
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

**Do**: in eufiles, Settings › Appearance and browsing › This computer's file manager › **Open folders for other programs**. If GNOME Files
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
2. eucalendar: the **Calendars** button at the top (the layers icon) › **Import a calendar file**.
3. On the phone you can instead show the calendars other apps already keep there: same page › **Show the calendars on
   this phone**.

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
1. Open **eureferences** from the menu (`sudo eu-apply-updates get eureferences` if it is not there).
2. In Zotero 7: Settings › Advanced › tick **Allow other applications on this computer to communicate with Zotero**, and
   leave Zotero open. In eureferences: **Bring in your library** › **Read my Zotero library**. Your whole library should come in; compare the count with Zotero's.
   Press it again any time; only what is new or different is taken.
3. A paper you are writing: open its .docx there. Typed citations that match one work for certain can be made
   live, or the whole paper put into another style. It writes a new file and leaves yours as it was.

**How it should work:** citations stay Zotero's own kind in the .docx, so people with Word and Zotero go on editing the
same paper.

**Test:** in Word with Zotero (yours or a colleague's) open [this sample](samples/eureferences-live-citations.docx) (invented
works; on its page, the download button). Zotero › Refresh should find three citations and the list, and Document Preferences should change their style.
**Until that holds for you, keep writing shared papers with Zotero.**

**While you write**
- In euoffice on the computer, with eureferences installed (`sudo eu-apply-updates get euoffice eureferences`): a
  **References** button in a text document's bar checks the citations against the list and your library, cites from
  your library as Zotero's own live fields, restyles, and proposes corrections you take one at a time.
- Zotero's own button in euoffice keeps working beside it: in Zotero 7, Settings › Advanced › tick "Allow other
  applications on this computer to communicate with Zotero".
- In Word or Google Docs the same panel comes as an add-on, for now only for eusuite's maker to try (the developer
  steps); in the stores later.

**Cannot do yet:** the References panel is new and has met only a made-up paper; try it on a copy of a real one first.

## 7. Kindle → eubooks

**Do**
1. Put the books you own into eubooks: **+** (Add books, top right), or on the computer drop them, or a whole folder of them, on
   the window. Every kind goes: EPUB, PDF, MOBI, AZW, AZW3, FB2, Word, text, comics (CBZ). Books locked by a shop don't open,
   and eubooks says so for each. Long PDFs are made ready one after another; the shelf says how many are left.
2. With eusync set up: say **Yes** to "Keep your books on all your devices?" on the shelf, on the computer and on the phone.
   A large library takes several runs of eusync; Settings › **Your devices** shows what is still on its way.
3. Books read on a Kindle e-reader, on the computer: **Bring your Kindle** (top right) › switch on **A Kindle e-reader** ›
   **Show the steps**. Then connect it by USB with eubooks open: all its highlights come at once.
4. Books read in the Kindle app, all at once:
   1. eubooks › **Bring your Kindle** › switch on **Kindle in a web browser** › **Show the steps**. In the card "eubooks is
      ready" press **More** and switch on **All books at once from Kindle in a browser**.
   2. On the computer, press **Open the helper page** there and drag its link "eubooks: Kindle notes" to your
      browser's bookmarks bar (Ctrl+Shift+B shows it). (On the phone: **Copy the helper**, then make a bookmark with it as the address.)
   3. Open `read.amazon.com/notebook` in that browser, signed in, and click the bookmark. Leave the page open until
      its small box says "saved" (about a second a book).
   4. Put the file it saved, `kindle-notebook-<date>.html`, in `~/Documents/eubooks/From Kindle/` or drop it on
      eubooks' window. With "Also look in Downloads" on (same place), it is found by itself. On the phone, share
      the file to eubooks.

   The other way, one book at a time: in the Kindle app open the book › notebook icon › Export notebook › None ›
   share to **eubooks**. Use it when the helper cannot run (some phone browsers do not run bookmarks).

**How it should work**
- Books you own get their highlights placed in the text. The others are kept as a book of highlights only, and
  are placed the day a copy arrives.
- A book opens where you left it, and the page follows your finger. When you were further on another device, it says so and you choose.
- A PDF reads like any other book, in your type and size. Tap the middle of the page › **Aa** › **The PDF's own pages** shows it as printed.
- A book removed in eubooks goes from all your devices. Its highlights stay.

**Test:** one book with many highlights. Count them against Kindle's, and look at three in the text. Run the helper
again a week later: nothing doubles, and a highlight you removed in eubooks stays removed.

**Cannot do yet**
- Words in a scanned PDF can't be searched or highlighted: its pages are shown as pictures.
- Kindle cuts highlights short in the app's export and on its notebook page once a book's limit is reached; the
  e-reader's file has no limit.
- The helper has only been run against a stand-in of Amazon's page. If Amazon changes its page, it may stop
  finding your books; the one-book-at-a-time way still works.

## 8. Signal and WhatsApp → eumessages

Both keep working in their own apps; eumessages joins as a linked device, as a computer does.

**Do first:** open eumessages. On its first page, beside **Read other apps' messages**, touch **Allow**, and switch
eumessages on in Android's list. (If Android says the setting is restricted: step 0.) Most messages arrive this way, also
once the links below are made.

**Signal and WhatsApp on the computer's eumessages** (about 5 minutes; you need the phone in your hand)
1. **Computer:** open eumessages › the gear › Settings › **WhatsApp, Signal and your phone** › **Link Signal** (or **Link WhatsApp**).
   The messenger's own window opens on the computer and shows a code. (Signal's button needs Signal's program on this
   computer; WhatsApp's needs eubrowser.)
2. **Phone:** open Signal (or WhatsApp) › Settings › **Linked devices** › **Link a device**, and point the phone at the
   computer's screen.
3. **Computer:** when your chats appear in that window, close it. eumessages goes on by itself.

**Signal on the phone's eumessages** (about 5 minutes; the computer is only the second screen)
1. **Phone:** join the Wi-Fi the computer is on. eumessages › Settings › Where messages come from › Signal › **Link with
   Signal**. It shows an address, such as `http://192.168.1.23:4711/7391`.
2. **Computer:** open any browser, type that address at the top, Enter. The code appears there.
3. **Phone:** open Signal › your picture at the top › **Linked devices** › **Link a new device**, and point the phone at
   the computer's screen.
4. **Phone:** come back to eumessages. It says **Linked**.

   (From eusuite's build after 2026-12-20.4. Older ones only show the code on the phone itself, where nothing can scan it:
   wait for the update.)

**WhatsApp on the phone's eumessages** (about 3 minutes, all on the phone)
1. In eumessages: Settings › Where messages come from › WhatsApp's own page › **Link WhatsApp**.
2. On the page choose "Log in with phone number" and enter your number; it shows a code.
3. In WhatsApp: Settings › Linked devices › Link a device › Link with phone number instead, and type the code.

**How it should work**
- One inbox, and you answer from there.
- Signal: one-to-one chats with the pictures you receive, reactions, editing, unsending and read marks. Groups come only
  from Signal's notifications. Pictures and voice messages can't be sent from here, and older messages don't come over.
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
- Text messages: eumessages can be the phone's SMS app, but it has no picture or group texts yet. Leave it if you use those.

## 9. Mail on the phone: Gmail's app → eumail

There are two ways to sign in to Gmail. **An app password** works for everyone. **A sign-in code** gives you Google's
own sign-in page instead, and comes from Jim, who can give out at most 100; or make one of your own (below).

**Do, with an app password**
1. On a computer, open `https://myaccount.google.com/apppasswords`. Name it eumail and **Create**. It shows 16 letters
   once; leave them on the screen.
   - If Google says the setting is not available: switch on 2-Step Verification first (Google Account › Security),
     then open that address again.
2. On the phone open **eumail** (euinstaller › Get, if it is not there) and add your Gmail address.
3. When it asks for a password, type the 16 letters, not your Google password. Spaces don't matter.
   - If it asks for servers: IMAP `imap.gmail.com` port 993, SMTP `smtp.gmail.com` port 465, both SSL/TLS, your full
     address as the name.

**Or bring the account over from eumail on the computer, with a QR code.** It saves typing the servers. It saves the
password only when the account uses a password on the computer; Gmail usually signs in on Google's page there, and then
the phone still asks for an app password, so make one first (point 1 above).
1. On the computer: eumail › Settings › **Export for Mobile**. Choose the account, tick **Include account passwords in
   the QR code** if it is offered, and **Export**. Let nobody else see the screen: a password may be in the picture.
2. On the phone: eumail › **Start** › **Bring accounts from a computer** › **Scan QR code**. It asks for the camera.
3. If it asks for a password, it says which one, and where to make it.

**Do, with a sign-in code**
1. Copy the code you were given (it ends in `.apps.googleusercontent.com`).
2. In eumail, add your Gmail address. Under the password field touch **I have a sign-in code for Google** and paste it.
3. **Sign in with Google** appears. Google says it hasn't verified eumail: **Advanced** › **Go to eumail** › allow it.
4. If Google shows "Error 400" instead, the code is not accepted: go back, touch **Use an app password or another
   code**, and use an app password. Please tell Jim.

**Then**
1. Turn on notifications for the Inbox only, if you are asked.
2. In eumessages: Settings › Messages and mail › **Mail**. Choose whether and how mail shows there, or leave it off.
3. Once it has run for a few days, switch off notifications in Gmail's app, so each mail is told once.

**How it should work**
- The same mail as on the computer, with read and sent kept alike, since both use Google's server.
- New mail is told within moments on an account with push. Only the Inbox count is amber.
- Writing to someone offers the people of your mails beside your contacts.

**Test**
- Read a mail on the phone: it is read on the computer. Send one from the phone: it is in Sent on the computer.
- A mail sent to you arrives with the screen off.
- Attach a photo and send it to yourself.

**Cannot do yet**
- Outlook.com and Hotmail accounts can't sign in on the phone yet. On the computer they can be tried.
- A work or school account may allow neither app passwords nor the code. Such an account has to wait until Google has
  verified eumail.

**A sign-in code of your own** (about 15 minutes, free, no limit but Google's own): at `console.cloud.google.com` make a
project; in Google Auth Platform set it up as External, add the scope `https://mail.google.com/` and press **Publish
app**; under Clients make one of type **iOS** with the bundle ID `com.eumeter.eumail`. Its client ID is your code.

## 10. SmartTube or YouTube on a TV → eutube

eutube is SmartTube with eusuite's look, plus a phone app that browses, plays and is the TV's remote. It installs
**beside** SmartTube, so you can try it without removing anything.

### On a projector, a TV or a box that runs Android (called the projector below)

**Do**
1. If you have SmartTube there: Settings › Backup/Restore › Backup app data. Write down where it says the file went.
2. Let the projector install apps from files. In its Settings, under Apps › Security (or Privacy) › **Unknown sources**
   (or "Install unknown apps"), allow the app you will use to open the file: **Downloader** in way A, the file manager
   in way B.
3. Put **euinstaller** on it; it gets eutube and keeps it up to date.

   **A. With the Downloader app** (from the projector's app store; the usual way SmartTube gets there)
   - Open Downloader and enter this address. With the Google TV app on your phone you can paste it instead of typing:

     `github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.apk`

   - It downloads and offers **Install**.

   **B. With a USB stick**
   - On the computer, open the same address with `https://` in front, copy `euinstaller.apk` to the stick, plug it into
     the projector, open its file manager, choose the file, **Install**.

   Then open euinstaller on the projector (if it is not on the first screen: Apps › See all). Choose **Allow euinstaller
   to install apps** and switch it on (on some sets: Settings › Apps › Security › Unknown sources › euinstaller), go
   Back, and choose **Get** beside eutube.
   - If the projector is older than Android 8, euinstaller does not run there: put eutube on it the same way instead,
     with `eutube-…apk` from `github.com/jimbonesgit/eusuite/releases`. It has no updates by itself then.
4. Open eutube. If it is not on the first screen, it is under Apps › See all. It starts with the TV's interface by itself
   on anything with no touch screen.
5. Sign in if you want your own subscriptions: Settings › Accounts › **Sign in**. It shows a code to enter on your phone or computer.
6. Your SmartTube settings: Settings › Backup/Restore › **Restore app data**, and pick the backup if it is in the list.
   This has not been tried; if nothing is found, set the few things you use again by hand.
7. On your phone get eutube too (euinstaller › Get). Once eutube has been opened on the projector, and with both on the
   same Wi-Fi, touch the **TV icon** at the top of eutube on the phone: the
   projector is listed by its name. Touch it once; from then on the phone is its remote.
8. **Films and series on the TV** (don't skip it: it is the one device where the key is easy to forget). On the TV:
   eutube › Settings › Search › Films and series › **Enter your key**. Paste the free key (below) rather than typing it:
   copy it on your phone, then paste with the Google TV app's keyboard, if your TV works with it. Tick the services you
   have and check the country.

**How it should work**
- Find something on the phone, "Play on TV", and it plays there. The phone has play, pause, seek, next and volume, and
  keeps them in its notification.
- YouTube's own phone app can cast to it as well.
- No adverts, and sponsors' messages in a video are skipped, as in SmartTube.
- euinstaller on the projector looks for a newer eutube once a day; your settings stay. On Android 12 or newer it goes
  on by itself. On an older set Android wants a yes each time: open euinstaller there now and then and choose Update.

**Test**
- A video started from the phone; pause, seek, and volume from the phone.
- Turn the projector off and on: eutube opens, and the phone finds it again.
- Then, and only then, remove SmartTube if you like.

**If something is wrong**
- *"App not installed"*: a file that did not download whole, no space left, or an eutube somebody built themselves is already
  there. Remove that one first.
- *The phone does not see it*: both on the same Wi-Fi, not a guest network. Otherwise on the projector: Settings › Remote
  control › on, then **Add device**, and type the code it shows on the phone.
- *The picture stutters*: choose a lower quality in the player; a small projector may not manage 4K, or 60 frames a second.

### On a screen joined to a computer

**Do:** `sudo eu-apply-updates get eutube` (not needed after `get all`), then open **eutube** from the menu.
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

**Do**: open your documents with **euoffice**, on the computer and the phone. If euoffice should open office files by itself on the computer:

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
