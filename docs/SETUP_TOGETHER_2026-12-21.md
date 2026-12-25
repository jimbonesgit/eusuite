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
   Three things from 24 December to look for. A login box on a page opened INSIDE another app (a link in a mail
   or chat app) gives no login at a tap: eusafe's sheet says it cannot check which page it is, names the app and
   the page, and asks before anything goes in; that is meant. If a prompt says "Another app is drawing over the
   screen", close chat bubbles and floating buttons, and tell me if nothing of yours was open. And eusafe is
   locked whenever the phone's screen has been off.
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

## 3. eureferences beside Zotero: your collections, your PDFs, one library on the phone

Rewritten 2026-12-23 after your first try (nothing came in folders, PDFs did not show, the list felt slow). Zotero no
longer has to be open and no switch has to be ticked in it: eureferences reads Zotero's own folder, and only reads it.
You keep using Zotero as before; this is the pilot beside it. Gone over again 2026-12-24 after a hostile walk with
5,000 made-up works in 311 folders, and again after each walk since (the last 2026-12-25): what follows is as it stands now.

**Computer**
1. Open eureferences. Nothing else. Because your library already holds works that came from Zotero, it reads Zotero's
   folder as it opens (a second or two) and says at the bottom: "Zotero was read again: … folders added, … works'
   folders, tags, notes or files brought up to date". No work should be there twice. (Were the library empty, the
   first page would say "Your Zotero library is on this computer", name the folder, and offer **Read my Zotero
   library**; nothing is read before that press.)
2. Left: your collections as folders, in Zotero's order, **closed at first as in Zotero**: only the top ones show.
   The arrow before a folder opens it (it points right when closed, down when open). With the keyboard, once you
   pressed a folder: Up and Down go from one to the next, Right opens (and then goes in), Left closes (and then goes
   out). The double-arrow button beside "Folders" closes all or opens all. **Find a folder** finds one by name
   wherever it is nested and says where that is. What you open stays open the next time. Group libraries stand
   under "Group libraries", each with a people icon. **In no folder** is Zotero's "Unfiled". At the foot of the
   list: "Zotero read 2026/12/24 10:42", how many works are of My Library, of each group library and not in Zotero,
   and **Read again**. The gear › **Include subfolders** is Zotero's "show items from subcollections".
3. Middle: the works as a table. Click a column heading to sort; the heading the list is sorted by carries the
   arrow. Drag the edge between two headings to make a column wider, drag a heading sideways to move its column,
   and the columns button (right, above the table) chooses them: Creator, Year, Title, Publication, Item type, Date
   added, Date modified, Publisher, DOI, Tags, Notes, File. **Then by** in that menu is the second order, for works
   that stand level. Columns and order are the same in every folder, as in Zotero; "Own columns and order for …"
   in the same menu sets one folder apart. Rest the pointer on a title that is cut short and the whole of it shows.
   The title is always there: in a small window, or with a work open beside the list, the other columns leave
   (the one added last first, then the paperclip, then the year; never the creator) and are back when there is room.
   Try it with the window on half the screen.
   The two edges of the list (to the folders, to the open work) are dragged wider and narrower and stay where you
   put them. The paperclip column marks a work that has a file; a faint paperclip is a file Zotero has not
   downloaded onto this computer.
4. One click selects a work and shows it on the right, at once. **Double click, or Enter, opens its PDF here**, in
   eureferences' own reader, straight from Zotero's storage; nothing is copied or changed. Find in the reader looks
   as you type. In the reader the keys are a reader's: Page Down and Space go on, Page Up and Shift+Space back, Left
   and Right the page before and the next, Home and End the first and last page, Ctrl+F finds, Ctrl+G asks for a
   page, Ctrl with + and - is the size and Ctrl+0 fits it again; Escape empties the find field, then closes the find
   row, then leaves the reader. A PDF that cannot be opened is said on the work, with **Open outside** and **Find
   the file**. On the right: **Open the PDF** (the same reader), **Open outside** (the program your computer opens
   PDFs with), **Show in its folder**, and **Open in the browser** as the second way. The row's menu has the same
   two: Open the PDF, Open outside.
5. Keys: arrows, Page Up/Down, Home/End move; type the first letters of a title to jump there; Shift+arrows or
   Shift+click select several (the right side then says "6 works selected" and what can be done with them); Ctrl+A
   all; Delete asks first; Ctrl+F goes to search; Escape closes a menu or a dialog if one is open, else lets a selection go, else closes the work. The
   arrows keep moving the list after you pressed a button on the right. A search inside a folder that finds nothing
   offers **Look in all works**, with how many have it. The right button on a work opens its menu, and so does the
   menu key or Shift+F10. **Ctrl+Z takes back what you did, one act at each press**, newest first, also after its "Undo"
   chip has gone, and says which ("Taken back: Moved to the bin"); a reading of Zotero is one of the acts. **Ctrl+Y** (or
   Ctrl+Shift+Z) does it again. Both work wherever the keyboard is. F6 goes
   to the chip's Undo while it is shown. When the window opens the list of works has the keyboard: Down opens the
   first work without a click. In the Delete ask Enter says yes (the bin and Ctrl+Z are behind it). The folders at the left are one stop of the Tab key: arrows walk them, F2
   renames, Delete asks, Ctrl+N makes a folder, the menu key opens the folder's menu. In any field that finds
   (a folder, a tag, the bin), Escape empties the field first.
6. Drag and drop: works onto a folder (they are in it too; Shift moves them out of the folder you are in); a folder
   onto another, or between two, to nest or reorder; a PDF from your file manager onto a work (linked, not moved) or
   between two works (a new work made from the file, with Undo); a .bib, .ris or .json file onto the window (brought
   in; an EndNote .enw or .xml and a PubMed .nbib are read too; a text that is none of these is shown "by guess"
   first, each line to be left out or put right, and nothing is added until you press **Add these works**); a work
   out into a text editor or Word (its full entry as the list writes it in the style that is set, as Zotero gives
   it; Settings › **A work dragged out of the window** makes it the short citation instead); a file on the work's
   page out into a folder or a mail (the file).
7. Change something in Zotero (add a paper to a collection, rename a collection, put a paper in the trash), then
   **Read again**: it is here, what you arranged in eureferences is as you left it, and the line at the bottom says
   what changed by name ("1 folder renamed, 1 work no longer in Zotero, …"). **Bring in** lists each thing: which
   folder, which work. A field you changed here stays yours even if Zotero changes it too, and Bring in lists each
   such field.
8. A work you deleted in Zotero is not deleted here by itself. It is listed under **No longer in Zotero** (left, only
   when there is one), still in All works and its folders, and that page gives the two choices: **Remove here too**
   (asks, then to the bin) or **Keep as mine** (it stays and is no longer listed).
9. Go anywhere (Edit, Bring in, Settings, a PDF, a Word document) and come back: the list, the open work and the
   folders are where you left them.

**Phone: the same library, not a second one**
1. Computer: eureferences › gear › Settings › **Your library** › **The same library on your devices**: on. (Once.)
2. Phone: open eureferences. With eusync on the phone its first page says **Your library is on your computer: see it
   here through eusync** › **See my library here**. (Once. If you had brought a file in on the phone before:
   **Bring in** › **From your computer, through eusync**. The works you already have there are not doubled; it says
   how many became one.)
3. eusync brings it at its next round. If the phone still says "Waiting for eusync to bring your library", open eusync
   on the phone and press its sync once: the phone asking by itself is the part still being repaired.
4. The folders, tags and notes are the computer's. A work with a PDF says so, with "On your computer"; **Get the PDF**,
   at the top of the work's page, brings that one file (needs Settings › **PDFs for the phone** on the computer), and **Remove from this phone**
   takes it off again.
5. At the foot of the folders on both: "Last brought 2026/12/23 10:42" and, when something you changed has not left
   yet, "2 changes made here have not reached Computer yet". It never says "synced" by itself.

**Check, and tell me:**
- The count of works against Zotero's, and that no work is there twice. How: in Zotero click **My Library**, click
  once into the list of items, press Ctrl+A, and Zotero says "N items selected" on the right. In eureferences,
  **Bring in** › From Zotero says "As Zotero counts them, without its trash: My Library: N (… items, … files on
  their own, … notes on their own)", each group library the same way, and what "All works" is made of. The two N
  should be the same number.
- The first reading may say "N of them left out by an earlier version": works of Zotero's that eureferences had taken for
  another work (chapters under their book's DOI, volumes, two issues' editorials). Bring in names them. In
  **Duplicates**, "May be the same work" is what only you can say: **Keep this one**, or **These are two works**.
- Three collections you know well, one of them nested: the same works as in Zotero?
- Three PDFs opened by double click; one work whose PDF Zotero has not downloaded, and what it says.
- If Zotero's database is not as eureferences expects, it reads nothing and shows one sentence that starts "Zotero's
  database is not as eureferences expects" and ends "Please pass this sentence on." Copy it to me.
- Anything in the table, the keys or the dragging that still feels slow or wrong, and what you did when it did.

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
