# Finishing your set-up, step by step (2026-12-21)

For Jim, to do with me. Five things, in this order: get today's builds, passwords on both devices, Kindle, Zotero's
library and a PDF, and the Bluetooth link. At each **Check**, tell me what you see, word for word if it is not what is
written here. A screenshot is fine as long as nothing private shows.

What is **not ready to test yet**: opening the computer's eusafe with the phone's fingerprint. The locking and
answering of both ends is built and tested (docs/DEVICE_LINK.md §9), but none of it is wired into the apps yet. We test
it after the link in step 5 works.

## 0. The release on both devices, through euinstaller

Everything below needs release 2026-12-23.3 or later. From now on installing is euinstaller's job, not the
scripts' (Jim, 2026-12-23).

**If euinstaller is not on a device yet**, that one time only:
- **Phone:** in the phone's browser open `https://github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.apk`
  and install the file. Android asks once to let the browser install apps.
- **Computer:** download `https://github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.deb`
  and open it, or `sudo apt install ./euinstaller.deb` in the folder it came to.

**On the phone, before the first install** (your phone is the first anywhere to take each new build, so Google has
never seen these files):
- **Samsung's Auto Blocker** must be off, or every install from outside Play and the Galaxy Store is refused:
  Settings › Security and privacy › Auto Blocker.
- **Play Protect** asks to scan each app it has not seen. Either answer it each time (**More details** › **Install
  anyway**, or **Install without scanning**), or switch its scanning off for the session and on again after: Play
  Store › your picture › **Play Protect** › the gear › **Scan apps with Play Protect**. That is yours to choose;
  euinstaller never switches it off itself.
- Android asks once to let euinstaller install apps (**Install unknown apps**): allow it.
- An app that came from the install script before asks once at its first update through euinstaller; later updates
  of it go on unasked (but euhome, which Android asks about every time).

**Then, on each device:**
1. Open euinstaller › **Updates** › **Check for updates**.
2. Press **Update all**. An app not on the device yet is under **Apps**: press **Get** on its page. For the steps
   below the phone and the computer each need eusafe, eusync, eubrowser, eubooks and eureferences. eusafe and
   eusync go on together: one without the other cannot sync passwords.
3. **Phone:** Android asks once per app to confirm. Say yes to each.
4. **Computer:** an app that is open is listed under "Ready, waiting for the app to be closed". Close it (eusync
   and eumeter from their tray icon, Quit) and it goes on; then start it again from the menu.
5. On the phone too, close and open eusafe and eusync, so the new versions run.

**Check:** on both devices, Updates shows nothing left to update and each of the five apps reads "Up to date".
Anything that stays under Updates, says it could not be installed, or keeps waiting after the app is closed:
send me the app's name and the words euinstaller shows.

**If euinstaller itself cannot do it** (it does not open, or an app will not go on twice running), tell me before
reaching for the scripts: that is a fault in euinstaller to put right, and the scripts stay only as the fallback
(`./install-desktop.sh <apps>`, `./install-phone.sh <apps>` with the phone on USB).

## 1. Passwords on the computer and the phone

### 1a. The computer holds the vault and sends it

1. Open **eusync** on the computer. It should be signed in to your Google Drive record. Press **Quick sync** once.
2. Open **eusafe** and unlock it with your passphrase.
3. eusafe › **Your other devices**. It must say the vault is **kept in step by eusync** (or **Sent**).
   - If it offers **Keep it with eusync**: press it and wait. Today's eusafe first asks eusync whether your record
     already holds a vault, so it can take up to half a minute. Then it should say **Sent**.
   - If it says "eusync hasn't said yet whether your record already holds an eusafe vault": press Quick sync in eusync,
     then try again.
   - If it says "eusync already holds a different eusafe vault": **stop and tell me.** Nothing was changed. This is
     the case where your phone made a second vault earlier, and we sort out which one is yours together.

**Check:** the words on the **Your other devices** page.

### 1b. The phone

1. Open **eusync** on the phone and press **Quick sync**. Wait until it finishes.
2. Open **eusafe** on the phone. What you see depends on what the phone kept from last time:
   - **"eusafe is locked"**, with a PIN field and the 24 words below: choose a PIN, type it twice, turn on the
     fingerprint, then type your 24 words **once**. It opens by itself. From then on the PIN or finger opens it.
   - **"Open your vault on this phone"**: tap it, choose the PIN (and the finger) first, then the 24 words, once.
   - **"eusafe needs your 24 words, once"** (a damaged record): PIN first, then the words, as above.
   - **"I already have a vault" / "Set up eusafe"**, with nothing about eusync: tap **I already have a vault**, never
     Set up. If it asks "Do you already use eusafe?", answer **Yes, bring my vault here**.
3. Close eusafe (Home), open it again. It must ask only for the PIN or the finger.
4. eusafe › Settings › Autofill › **Open Android's autofill list** › choose **eusafe**.

**Check:** step 3 asks only for the PIN or finger, never the words. The locked page says the vault is on this phone and
how eusync keeps it.

### 1c. Filling, on both

**1Password beside eusafe.** Keep 1Password installed and signed in; nothing here needs it gone. So that you can
tell which of the two filled:
- **Phone:** Android fills from the one service chosen in its autofill list. Choosing eusafe there (1b, point 4) takes
  1Password out of that place; it is neither removed nor changed. If a suggestion from 1Password still shows, the
  list still has it chosen or ticked as an extra one: untick it for the test.
- **Computer:** if 1Password's extension is in eubrowser, switch it off for the test (eubrowser › Add-ons), or both
  offer under the same box and 1Password may ask to save what eusafe filled.

1. **Computer:** in eubrowser, open a site whose login you keep in eusafe, and click into its login box. The first time
   it asks **Fill your logins from eusafe?**: **Connect eusafe**, then **Allow** in eusafe's window. Your login shows
   under the box; a click fills it.
2. **Phone:** needs the builds from after 23 December (the one before filled nothing). In eubrowser, or in any
   app with a login (a bank, a shop), tap the user name box. **Unlock eusafe** shows under the box or above the
   keyboard; tap it. A small card comes up over the app you are in: finger, or eusafe's PIN. With one login for
   the place it is filled at once; with several they are listed under the box, one line each, and a tap fills.
   For the next half minute any login box shows your logins straight away. An app that has no login of its own
   but carries the name of a site you have one for shows that login "suggested for this app": tap it, read what
   eusafe says about the app, then **Fill this once**. Tell me what you see at each step, and whether Samsung
   Pass or the keyboard puts anything of its own in the way (Settings, General management, Passwords, passkeys
   and autofill: eusafe preferred, Samsung Pass off).
   In eubrowser, Settings, Passwords should say **Save and fill passwords in eubrowser itself** is off because
   eusafe fills; if it names passwords eubrowser still keeps, **Export for eusafe** brings them over.
3. **Both ways:** change one password on the computer (an entry you can safely test with, or a new entry "Test", user
   "test", password "one"). Press nothing in eusync: eusafe asks it to carry at every save (eusync must be running
   on the computer, its tray icon showing). On the phone, close eusafe if it is open, open it and unlock: within
   about half a minute the entry shows the new one. Then change it on the phone and look on the computer the same
   way (lock and unlock eusafe there). If one does not arrive after a minute, press Quick sync on the device it
   should have left, and tell me which side needed it.

**Check:** which of the three worked, and for the one that didn't, what you saw instead.

### 1d. Passkeys: 1Password's do not come over

1Password leaves passkeys out of its export, and no program can read them out of it. A passkey you made in
1Password stays only in 1Password. Nothing is lost while you keep 1Password, and each is lost the day 1Password is
closed unless a new one was made first.

1. In 1Password's search type `=passkey`, then plain `passkey` to catch any the first missed. That is the list.
2. For each site: sign in (with 1Password's passkey, or the password), open the site's own security or sign-in
   settings, and **add a passkey**. On the computer do it in eubrowser: eusafe offers to keep it. On the phone,
   Android offers eusafe once eusafe is chosen in **Passwords, passkeys and autofill** (passkeys there need
   Android 14).
3. Sign out of the site and in again with eusafe's passkey, before trusting it.
4. Leave 1Password's passkey on the site until the new one has worked on both devices. Make sure each of these
   sites also has another way in (a password, recovery codes).
5. Only when every site on the list is done is it safe to close 1Password.

**Check:** how many passkeys the list has; for the first one you move, whether eusafe offered to keep it and whether
signing in with it worked, on the computer and on the phone. Passkeys have never been tried on a real phone.

## 2. Kindle into eubooks, highlights placed

1. **Your own books first.** eubooks on the computer › **+**, or drop the folder of your books on its window (a whole
   folder works since today). Locked shop books don't open, and eubooks names each.
2. **The Kindle app's highlights, all books at once** (changed 2026-12-23: no switches any more). eubooks › **Bring
   your Kindle**. The first way, "Everything at once, from the Kindle website", is open on the page:
   1. **Open the helper page** and drag its button "eubooks: Kindle notes" to the bookmarks bar (Ctrl+Shift+B shows it).
   2. Choose your Amazon, press **Open Kindle's notebook page**, sign in, and click the bookmark there. Leave the page
      until its box says "saved" (about a second per book).
   3. Back in eubooks press **Look in Downloads for it** (or drop the saved file on the window). What came is shown.
3. **The e-reader's highlights, if you have a Kindle e-reader:** with that page open, plug it in by USB. Everything
   made on it comes at once.
4. **On the phone too:** on the shelf, say **Yes** to "Keep your books on all your devices?" on both, then Quick sync on
   both. A big library takes several runs; Settings › **Your devices** shows what is still on its way.

**Check:** the page "What came from Kindle" gives the figures: hold "books came over" and "Kindle's page listed" against
the number of books on Kindle's page, and one book's highlights against Kindle's count for it. Open three and see that
each sits in the text. Tell me the figures, and which books wait for a copy although you own the book (those are the
matching misses I want to see). The helper has never met the real page: if its box says the page is not what it expects,
press **Copy what I saw** and paste that to me (it holds no title and no word of a book).

## 3. eureferences: your Zotero library, and a PDF opened from it

**Computer**
1. Zotero 7 › Settings › Advanced › tick **Allow other applications on this computer to communicate with Zotero**. Leave
   Zotero open.
2. eureferences › **Bring in your library** › **Read my Zotero library**. Compare the count with Zotero's.
3. Browse: the side list (All works, Recently added, your folders as in Zotero), the search box (author, title, words),
   a work's page with its tags, notes and **Files**.
4. On a work that has a PDF in Zotero, click the file under **Files**. It opens in the program your computer opens PDFs
   with (eubrowser's reader, or another you chose), straight from Zotero's own storage. Nothing is copied or changed.

**Phone** (eureferences cannot read the Zotero app's own storage on a phone, and has no internet, so the library comes as a file)
1. Computer: eureferences › **Export the library…**, saved somewhere the phone can reach (or sent to the phone).
2. Phone: open that file with eureferences, or eureferences › **Bring in your library** › **From a file**.
3. A PDF on the phone: a work's page › **Files** › **Link a file** › pick the PDF on the phone. Tapping it then opens it
   with the phone's PDF app. (Files linked on the computer are on the computer's disk: the phone says so, and doesn't
   pretend it can open them.)

**Check:** both counts, one PDF opened on each, and anything in the browsing that felt wrong or slow.

## 4. The Bluetooth link, a first try

(Changed 2026-12-23 after your first try: Settings › Nearby is the page itself now, on both, with no second "Nearby"
inside it; the six digits show on that page and eusync's window comes forward for them; every switch says under it how
it is used; and with nothing paired the page has **Open Bluetooth settings**.)

1. Pair the phone and the computer once, in each one's own Bluetooth settings (Nearby's page says so and opens them
   while its list is empty).
2. **Computer:** eusync (tray › Show / hide window) › Settings › **Nearby** › turn on **Link with your phone** › click
   your phone's name.
3. **Phone:** eusync › gear › Open settings › **Nearby** › turn on **Link with your computer** › allow Nearby devices and
   notifications › tap the computer's name.
4. Both show six digits, at the top of that same Nearby page (the computer's window comes forward; on the phone, if
   eusync is not in front, a notice comes over what is). If they match: **Same code on the computer** on the phone,
   **Same code** on the computer. Either order.
5. **Sound first** (new, after "audio went from phone to comp, even for like a phone call"): pairing in Bluetooth
   settings is what let the phone use the computer as a speaker and for calls; the link never needed it.
   - Computer, the Nearby page: **Play the phone's sound and calls through this computer** is off. Leave it off: while
     eusync runs, the computer closes the phone's music and call connections whenever the phone opens them.
   - Phone, for good (also when eusync is closed): Settings › Connections › Bluetooth › the gear beside the computer's
     name › **Calls** off and **Audio** off. The phone's Nearby page has a button to those settings.
   - Then play something on the phone and, if you can, take a call: the sound must stay on the phone (or your
     headphones). Tell me if any reaches the computer, and for how long. With your two-device headphones on: music on
     the computer, then a call on the phone; tell me what the headphones did. Our link must change nothing there.
6. Switch on at **both** ends what to try (all start off): Open on the other device, Clipboard, Files, One-time codes.
   Under each switch is how it is used, both directions.
7. Try, one by one:
   - phone browser › Share › **Send to computer**: it asks "Open this on <computer>?" with the address in full
     (new: always asked, so no app can open a page there unseen) › **Open on …**: the page opens on the computer;
   - computer: copy text › tray › **Send clipboard to phone**: "Copied from <computer>" on the phone;
   - phone: Gallery › a photo › Share. Two places to look. At the top, among the people and devices Android offers
     first, **the computer by its name with eusync's icon** (new; it is there only while Nearby is on and the computer
     chosen; on a Samsung that row can be switched off, Settings › Advanced features › "Show contacts when sharing
     content", and I have not seen it on a real phone yet). Among the apps below it stands as **eusync**, with eusync's icon and "Send to computer" small under it (on the
     emulator the small line was cut to "Send to co…", which may be why you did not see it): slide the row of apps
     along, or press **More** at its end, since Android puts an app never shared to before far along. Either one: the photo lands in
     Downloads › From phone on the computer;
   - eubrowser on the computer › ≡ › **Open on phone**: a notification on the phone opens it.

**Check:** which worked, which didn't, and how long each took. This is the link's first time on real Bluetooth, so
anything odd is useful, including "it worked but took ten seconds".

## 5. After that: the phone's fingerprint for the computer

Once step 4 holds, I wire the unlock in (the link's unlock channel, eusync carrying the ask, eusafe's pages on both
ends, the phone's keystore key), have it reviewed again, and we test it together: on the locked computer you click
**Use my phone**, the phone shows three numbers, you tap the one the computer shows, then the finger. Nothing of your
vault ever travels; only a key that opens it on that computer, for that one unlock.

## 6. eukeyboard beside Gboard (added 2026-12-23)

Nobody has typed on eukeyboard on a real phone yet, and Japanese has only ever been typed on an emulator. Keep
Gboard installed: you go back to it with the keyboard switch at any moment, and nothing of Gboard's is changed.

1. euinstaller › **Apps** › eukeyboard › **Get** (phone only; there is no computer version).
2. Open eukeyboard. It leads to Android's keyboard list: switch **eukeyboard** on. Android warns, as for any
   keyboard, that it can see what you type; it has no internet permission, so nothing typed can leave the phone.
   Then choose it as the keyboard in use (the keyboard switch at the bottom corner while typing, or the same page).
3. **Languages:** eukeyboard's settings › **Languages & Layouts**: English, French and Japanese. Switching a second
   language on switches the first off unless you switch that on too. Japanese has two ways, both yours: rōmaji on
   QWERTY, and 12 keys with flicks.
4. **Swipe**, in a note to yourself, a few sentences in English and a few in French. That is the comparison with
   Gboard that has never been made.
5. **Japanese:** type a sentence each way. While converting, ‹ and › change the length of the part being converted.
6. **Your words:** type a name it does not know and press the **+** to keep it. eukeyboard does not read your
   contacts' names and cannot bring your words over from Gboard yet, so names are kept one by one as they come up.
   The page **Your words** lists them, with Forget.
7. **Later, not today:** Your words › **Carry with eusync** takes your words to your other devices. It has never
   been tried between two real devices; leave it off until the passwords step holds.

**Check:** for swipe, three or four words it got wrong and what it wrote instead, English and French apart. For
Japanese, whether each of the two ways typed and converted a sentence, and anything that felt wrong beside Gboard.
Whether the keyboard ever failed to come up, or closed. If it gets in your way, switch back to Gboard and tell me
where; that is a result too.

## Much later: clearing out what the family replaced (Jim, 2026-12-23)

Not a step for now. Once these apps have held up through months of real use, go through the software they
replaced (1Password and the like) and remove what is no longer needed. Until an app has proved itself that way,
what it replaces stays installed beside it.
