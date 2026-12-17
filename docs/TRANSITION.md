# Moving over, one system at a time

Each step replaces one old program. Every step has the same four parts: what to **do**, how it should **work** once
you are over, what to **test** before you trust it, and what is **in the way**, if anything. Do them in any order, stop
anywhere: none of them breaks the old program, so you can always go back.

Tell me the step and the line that did not hold ("2, Show in folder"), and what you saw.

| # | From | To | Ready? |
|---|---|---|---|
| 0 | | Install the newest apps | Do this first |
| 1 | 1Password | eusafe | Yes. The import has never met a real 1Password file |
| 2 | GNOME Files | eufiles | Yes for opening folders. "Show in folder" still opens GNOME Files |
| 3 | Thunderbird or Gmail's page | eumail on the computer | Yes |
| 4 | Gmail's app | eumail on the phone | Yes, with an app password |
| 5 | Google's page translation, Chrome's passwords | eubrowser | Yes on the computer |
| 6 | Signal and WhatsApp | eumessages | Never tried with a real account |
| 7 | Kindle | eubooks | Yes; app books go one by one |
| 8 | Zotero | eureferences | First try. Keep Zotero for shared papers |
| 9 | WPS or Word | euoffice | Yes |
| 10 | Google Calendar or Outlook | eucalendar | Yes |

## 0. Install first

    ./install-desktop.sh                      # the whole family; then close and reopen what was open
    eushell/install.sh                        # then log out and in
    ./install-phone.sh                        # the whole family, or name the apps

Each script ends with one line per app. If one says NOT YET or NOT INSTALLED, send me its last lines.

## 1. 1Password → eusafe

Install eusafe and eubrowser anew first: the faults in card filling are fixed only in the new ones.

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

**In the way**
- The import was built from 1Password's documented format and has never met a real export: yours is the first. If a
  count or a field looks wrong, undo it and tell me which kind of entry.
- The phone's eusafe has only been compiled by me, never run. Test it before you rely on it.
- Passkeys on the computer wait for your yes: [decision B14](FOR_JIM_DECISIONS.md), number 1.

## 2. GNOME Files → eufiles

**Do**, in a terminal:

    xdg-mime default eufiles.desktop inode/directory

Then pin eufiles to the dock (right-click its icon › Pin to Dash) and unpin Files. To go back:

    xdg-mime default org.gnome.Nautilus.desktop inode/directory

**How it should work**
- Any program that opens a folder opens it in eufiles. Downloads, Documents and drives are in its sidebar.
- A click on a name opens it; Delete goes to the bin, and deleting for good is a separate, asked choice.

**Test**
- `xdg-open ~/Downloads` opens eufiles.
- Plug in a USB stick: it is listed, opens, and a file copies both ways.
- Drag a file from eufiles onto a mail in eumail.
- Delete a file, find it in Trash, put it back.

**In the way**
- **"Show in folder"** in a browser or another program still opens GNOME Files: those programs ask for it by another
  road that eufiles does not answer yet. This is mine to build; nothing for you to decide.
- The window that asks "which file?" inside other programs stays GNOME's. So do icons on the desktop.
- Keep GNOME Files installed: other parts of Ubuntu use it.

## 3. Mail on the computer → eumail

**Do**
1. Start **eumail** from the menu and add your accounts (it starts empty; "Import" can bring them from a Thunderbird
   profile). Gmail's sign-in works here.
2. Make it the program for mail links, if you want that:

       xdg-mime default eumail.desktop x-scheme-handler/mailto

   At the moment Thunderbird has them. To go back, the same line with `thunderbird_thunderbird.desktop`.
3. The gear lists the other addresses your Gmail sends from; one click adds one or all. Signatures are by hand.

**How it should work**
- It is Thunderbird underneath, with its own profile. Your mail stays on Google's server, so the old program shows
  the same mail at any time.
- Names: whatever first or last name an address has ever used finds it, the one you use now on top.
- Files dropped on a mail are attached, from GNOME Files, eufiles, eubrowser's Downloads or another mail.

**Test**
- Send yourself a mail of several lines and blank lines: it arrives line for line.
- Type a first name whose newer address never came up before.
- Drag a file in from eubrowser's Downloads.
- Forward a mail with an attachment: the attachment arrives. (Until the version of 17 December it was left out.)

**In the way:** nothing.

## 4. Mail on the phone: Gmail's app → eumail

**Do**
1. `./install-phone.sh eumail`, then open it.
2. Make an *app password* on a computer: Google Account › Security › 2-Step Verification › App passwords. It is 16
   letters, shown once. (Google offers it only when 2-Step Verification is on.)
3. In eumail, add your Gmail account. If Google's own sign-in comes up and refuses, which is likely because that
   permission belongs to Thunderbird's own app, choose to enter a password and use the 16 letters. If it asks for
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

**In the way**
- Signing in with Google itself needs eumail registered with Google, about 20 minutes in Google's console; I write the
  exact steps when you want it: [decision M3](FOR_JIM_DECISIONS.md). One thing to remember then: "In production", not
  "Testing", or sign-ins end every 7 days. An app password does the same job meanwhile.
- A work or school account may not allow app passwords. Then it waits for M3.
- Not yet seen by me on a phone: the suggestions and the family's look.

## 5. Browser → eubrowser

It is already this computer's default browser.

**Do:** pair it with eusafe when asked (step 1). On the phone: Android's Settings › Apps › Default apps › Browser app ›
eubrowser.

**How it should work**
- Translate a site once and it stays translated: links inside it, and tabs opened from it.
- Files, mail and documents opened from it come up as tabs beside the page.

**Test:** translate a site, follow three links, open one in a background tab. All in your language.

**In the way:** staying translated is on the computer only so far. The phone's is next, and is mine to build.

## 6. Signal and WhatsApp → eumessages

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

**In the way**
- Neither has ever talked to the real service. Signal is built to its own "linked device" rules (like Signal Desktop),
  so your account isn't at risk: at worst the link fails or Signal drops it. If it fails, send me the exact message.
- With Signal linked, both apps notify: which to silence is [decision M1](FOR_JIM_DECISIONS.md).
- Telegram waits for an `api_id` from you: [jobs, section 5](FOR_JIM_JOBS.md#5-only-when-you-want-them).
- Text messages: eumessages can be the phone's SMS app, but has no picture or group texts yet. Leave it if you use those.

## 7. Kindle → eubooks

**Do**
1. Put the EPUBs you own into eubooks: "Find my copies in a folder", or drop them on the window.
2. Books read on a Kindle e-reader: connect it by USB with eubooks open. All its highlights come at once.
3. Books read in the Kindle app, one by one (Kindle has no "all books"): open the book › notebook icon › Export
   notebook › None › share to **eubooks** on the phone. Only books with highlights need it.
   `read.amazon.com/notebook` lists exactly those.

**How it should work**
- Books you own as EPUB get their highlights placed in the text. The others are kept as a book of highlights only, and
  are placed the day a copy arrives.
- A book opens where you left it, and the page follows your finger.

**Test:** one book with many highlights. Count them against Kindle's, and look at three in the text.

**In the way**
- Kindle cuts highlights short in the app's export once a book's limit is reached; the e-reader's file has no limit.
- A helper that saves every book's highlights at once from your own notebook page is [a decision](FOR_JIM_DECISIONS.md)
  (eubooks B3).

## 8. Zotero → eureferences

Ready for a first try; keep Zotero installed, nothing in it is changed.

**Do**
1. `./install-desktop.sh eureferences`, then open it from the menu.
2. With Zotero open: **Read my Zotero library**. Your whole library (4,829 works when I read it) should come in.
   Press it again any time; only what is new or different is taken.
3. A paper you are writing: open its .docx there. Typed citations that match one work for certain can be made
   live, or the whole paper put into another style. It writes a new file and leaves yours as it was.

**How it should work:** citations stay Zotero's own kind in the .docx, so people with Word and Zotero go on editing the
same paper.

**Test**, the one check I cannot do: in Word with Zotero (yours or a colleague's) open
`docs/samples/eureferences-live-citations.docx` (invented works). Zotero › Refresh should find three citations and the
list, and Document Preferences should change their style. **Until that has passed, keep writing shared papers with
Zotero.**

**In the way:** citing while you type is not there yet. In euoffice that is still Zotero's own button: in Zotero 7,
Settings › Advanced › tick "Allow other applications on this computer to communicate with Zotero".

## 9. Word or WPS → euoffice

**Do**, if euoffice should open office files by itself (at the moment WPS does):

    xdg-mime default euoffice.desktop \
      application/vnd.openxmlformats-officedocument.wordprocessingml.document \
      application/vnd.openxmlformats-officedocument.spreadsheetml.sheet \
      application/vnd.openxmlformats-officedocument.presentationml.presentation \
      application/msword application/vnd.ms-excel application/vnd.ms-powerpoint

To go back, the same with `wps-office-prometheus.desktop`.

**How it should work**
- A document opens ready to edit on the computer, and to read on the phone until you tap the pencil.
- It saves as the Microsoft format it was. The page stays on the screen while it loads and zooms.
- On the phone, touching commented words opens the comment.

**Test**
- A real .docx, .xlsx and .pptx of yours: look, change a word, save, and open it in the old program.
- Scroll and zoom a long one. No grey flashes.
- On the phone: a document with comments, and a pinch. The longer list is `docs/EUOFFICE.md` §12.

**In the way:** nothing known. The phone's version of 17 December has not been seen on a phone.

## 10. Google Calendar or Outlook → eucalendar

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

**In the way:** it has no internet, so a change made in Google's calendar comes only with a new export, or on the phone
through Google's own app.
