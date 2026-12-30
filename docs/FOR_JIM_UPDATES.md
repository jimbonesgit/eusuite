# Updates: what was built, found and changed

Split out of [FOR_JIM.md](FOR_JIM.md) on 2026-12-17. To read, not to do: nothing here needs an answer. What to do
is in [the transition](TRANSITION.md), what to decide in [the decisions](FOR_JIM_DECISIONS.md).

## What you asked for and did not get

Every request since 16 November was checked against the code: 228 of them, 38 not as you asked or not provable.
They are worked through from the top. A row leaves this list only when the program does what you said, on every
device it is for. "Built" means built and tested here; it is on your devices after the next install.

| What you asked | Where it stands |
|---|---|
| "should enable in eumeter if as home to automatically add a tile for newly installed apps" (27 December) | Built: Settings, Home screen, **A tile for each newly installed app**, off until you turn it on. An app you install gets a tile on the home's last page, and a chip offers Undo; an update adds nothing. Seen on an emulator with made-up apps, on a home of one page; not on your phone. |
| "eumusic widgets don't work with resizing properly. just stretched smaller size version" (27 December) | Built: a layout for each size. One button on one cell, a line for each player, and with more room the first player with a large picture, its title and its buttons, which keep one size. Seen on an emulator's home screen at 4×1, 4×2, 4×3, 2×1, 2×2 and 1×2, and as a tile on eumeter's home, with made-up players; not on your phone, on a Samsung's home screen or with Spotify. |
| "instead of big whole panel new window needing to be forced up could drop down from the tray icon?" (eusafe, 28 December, T33) | Built; seen on a stand-in desktop with a made-up vault, not in your session. A click on the icon opens a small panel under it, the very one euweather has: the unlock, then a search with your logins, copy user name, password or one-time code, Lock, Open eusafe. What eubrowser or another program asks comes in that panel too. The right button has the menu, with Find a login. Unlocking, locking and clearing the clipboard are as they were. |
| "attach window opened by some apps still brings up nautilus" (27 December) | Built. Every family app on the computer now chooses files in eufiles, where eufiles stands in GNOME Files' place. For everything else, eubrowser's uploads included, eufiles' Settings has a switch, off: **Choose files for other programs**, from your next login. A folder, and where to save, still come from the system's chooser. Seen in real windows on a private desktop, not in your session. |
| "eusafe when browser or other program prompts to bring up should be very very snappy and immediate" (27 December), the phone | Built; seen on an emulator with a made-up vault, not on your phone. The unlock box is made first and takes your PIN; who asks is read behind it, and nothing of the vault is used before that is settled. eusafe's own part went from about 0.5 s to 0.25 s. On the emulator the screen was complete no sooner than before (its slow graphics hide the gain), and the fingerprint prompt came no sooner either; whether you notice it, your phone will show. Also closed: another app could get eusafe's own screen opened inside its own. |
| "e13r" for euoffice's mark (27 December) | Laid, exactly as on your sheet: the paperclip launched up, three dots behind it. It is in everything euoffice is built from (phone, computer, About), in eumeter's tile for euoffice and in the store; the other marks are unchanged, pixel for pixel. The icon of euoffice itself changes with its next build, a build of hours that was not started for this, and eumeter's tile at eumeter's next install. Not yet seen on your phone or in your windows. |
| "eubrowser should ideally turn down all the cookies it realistically can for you automatically" (27 December) | Built on the computer. About 2100 cookie boxes are known, by DuckDuckGo's open rules: refused where the box has a refusal, hidden where it has none, never accepted. A box it does not know, or one where refusing costs money, stays for you. One switch, **Leave cookie boxes to me**, turns it off. Seen on made-up pages only: real sites are yours to judge. The rules move only when we make a release. |
| "add button in the settings, like next to translate page, for 'find archived version'" (27 December) | Built. On the computer the entry is in eubrowser's menu right under Translate page, on the phone in the menu under More. It opens the Wayback Machine's newest copy in a new tab; its own bar there goes further back. Nothing is asked of it until you press. Seen with a stand-in archive, never with the real one. |
| "open with menu needs to have switch to make it the default or just once" (27 December) | Built on the computer, in eufiles and euview: two chips where you pick the app, **Just this once** and **Always**. Always makes it the computer's default for that kind of file. Seen in pictures of eufiles' real screen on a made-up computer, not in your window. The phone already has Android's own Always / Just once. |
| Is eukeyboard Gboard-sized now, and "coming from" for other keyboards (26 December) | **Gboard's size: yes**, measured on the emulator beside Gboard: upright the whole keyboard is within 1 px, lying down within 1 %, rows and keys within 2 px. Nothing had to change. **Coming from**: built. On the last page of the welcome and first in Appearance: Gboard, Samsung's, SwiftKey, the iPhone's, HeliBoard, or none of these, which changes nothing. Row heights, bottom row, pages of signs, what a held letter gives and what sliding does start as there. What you set yourself stays, is named there, can follow with one press, and Undo gives it back. Samsung's, SwiftKey and the iPhone's are from memory and say so; three pictures of your Samsung's own keyboard (letters, first page of signs, a held "e") would let me measure it. Seen on the emulator, not on a real phone. docs/EUKEYBOARD.md §15 and §26 |
| eusafe, read an eighth time by somebody set on breaking it: the vault itself and the phone (26 December; a check of what was built) | Nothing of yours was found lost with nobody hostile, and the update was walked on an emulator with a made-up vault: every entry, setting and way in was as before. Closed, each with the places beside it: two shared collections that claim the same entries are told apart by **who made them** and since when you are in them, with a look inside before you leave one, and what comes out of such a quarrel is shown but not filled until you say it is right; rubbish in the synced folder is no longer copied, not even a little at a time; a code link from another app **no longer stays in Android's recent apps**, secret and all. What you will notice: a login the released eusafe remembered for an app asks at every fill, and its card now says how to end that. And eusafe asks for your **finger by itself** when you come back after the screen went off; it did not, in the build you have. If two eusafes ever run on one vault, nothing either saves is lost. If you ever opened a one-time-code link into eusafe, swipe eusafe away from the recent apps once. Walked on an emulator from the released version over the early test build to this one; not tried: your phone, a real shared collection. docs/EUSAFE.md §14.54 |
| "on desktop/mobile, even when a eusuite product isnt on it, it should know the icon and fill in the tiles for it properly not just the unknown app thing", and "some actually arent seming linked - eutube for example is on this device but icon is not proper in eumeter" (25 December) | Built; seen on the emulator with no other eu app on it, and on the computer drawn in tests, never in your window or on your phone. Every eu app's tile wears its own mark and name whether the app is there or not. Not there: the mark is a little faded, a press says so, and if euinstaller is on the device "See it in euinstaller" is one press further. Put the app on and the tile lights up by itself. **You were right about eutube**: it was missing from the family's own list of apps. And eubrowser, eumail, eutube and euoffice as euinstaller puts them on a computer were looked for in the wrong places, so eumeter took them for not installed or unknown. A test now fails if an app is missing from the list. Other apps' tiles are as before. To check: eutube's tile on the computer, and one tile of an app that is not on your phone |
| "firefoxs built in pdf reader is pretty good, has text additio and signing … maybe euview should borrow much of this" and "Fine with up to step 2 for now" (24 December) | Steps 1 and 2 built, tried in a test page, once on an emulator and with eubrowser's real engine, all on made-up PDFs; never on your phone, never in your own windows. **On the phone, sign a PDF:** Annotate, then Sign: draw it, type it or pick a picture of it; it lands in the middle of the page you see, you move it and size it by its corners, the new bin button removes it and Undo brings it back. It is saved as your other marks are, never over the original unasked. "Keep it on this phone for next time" is ticked, as in Firefox's reader; kept ones are removed one by one where you sign or all at once in Settings, PDFs. It is a drawn signature, not a cryptographic one, and the dialog says so. The phone's kept signatures are not yet one set with the computer's. **On the computer,** where eubrowser is installed, a PDF in euview offers "Open in eubrowser's reader" (in its bar and under More): the same file opens as a tab in your eubrowser window, where it lies, nothing copied. Without eubrowser nothing is offered. |
| eufiles on the computer: a scrollbar missing (26 December) | Not one list in eufiles had the family's scrollbar. All of them have it now: folders, Home, the side list, search, Manage, the choosers, the dialogs, Open with. Pulling the bar scrolls and selects nothing under it. The look check now fails if a list in eufiles is added without one. Tried by tests that pull the bar in the real screens, not looked at in your window. The folded chooser eufiles borrows from eumeter (the cabinet picker) still has none: it is eumeter's and was left. On the phone nothing changes: a finger scrolls. |
| An invite that only says it is for a room you have (26 December; "good to close the possibility") | Closed on the computer and the phone. A room was known by a number in its record, and anyone who was once in the room could write that number into a storage of their own and invite you to it. Now what counts is where the room is. An invite to a room you share, from anywhere but where you share it, is never joined, whatever it leads to. For a room you only keep (you left it, or it came with your record), eusync compares what is there with what you have and then asks: which room, where the invite leads, how much of it is the same; "Keep them apart" is the way it leans. A storage that changes its story after you joined is stopped too. Tested with made-up rooms; docs/EUSYNC_SPEC.md §19. What it means for you: joining a shared room on a second device asks once. What it cannot see: whether a whole copy of a room you have left is the room, so it tells you to ask the host |
| "eusync also seems to bringing itself up to front on every unlock … eusync is meant to be nicest … when you dont even need to notice it" (26 December) | Found and fixed on the computer; tested with a stand-in for the tray and the lock, not in your session. The desktop takes its tray icons away while the screen is locked, and eusync took that for "nobody can see me" and opened its window, since 20 December. It now waits for the screen to be unlocked first, as eusafe and euweather did already. Two rarer ways it could come up by itself are closed too, and a test now fails if a new one is added. On the phone nothing in eusync opens itself |
| Early builds for your own testing through euinstaller instead of the install scripts, off by default (25 December) | Built. Settings on the phone, TV and computer has **Try early builds**, off: they are newer, less tested and may have faults. On, an app shows its early build while no newer public one is out, marked as early. Off again, nothing goes back by itself: an app on an early build stays until a newer public one comes. You publish with `scripts/publish-release.sh --early --go` (DEVELOPER_STEPS 10a). Tested with made-up lists and a stand-in for GitHub: a list served in the other's place, an old one and an unsigned one are refused. Never published for real, and not tried on your devices. Each device first needs an euinstaller that has the switch: one public release, or the install scripts once more |
| "when Bluetooth connection out of range don't need permanent notif, once that its gone is enough … only the changes not the state" (25 December) | Built for out of range; seen on an emulator with a stand-in for Bluetooth, not on your phone. A minute after the computer is out of range the standing notice goes and one quiet notice says so; when it is back, one says that. Both swipe away and clear themselves after ten minutes. A short break, or Bluetooth or Nearby switched off by you, says nothing. **While linked the notice is still there:** Android lets eusync keep the link in the background only with one, unless it gets one more permission. You can switch it off and the link stays: eusync on the phone, Settings › Nearby, "The notice while linked" (built 27 December on your yes; the button is not yet seen on a phone), or hold the notice itself |
| eubooks, walked a fourth, a fifth and a sixth time (26 and 27 December; the same check, by fresh pairs of eyes) | Twenty-one faults, thirteen of which lost or changed something. Mended as four rules. **Books**: one you take off stays off whatever a device's clock says, a newer edition is that edition on every device (the older file is named on the book's page, never thrown away for you), and a library folder that is empty or away means nothing: it is said, and nothing is taken off or brought in. **Notes**: one that arrives while you join or remove is kept; none is taken for another because the letters look alike. **Kindle**: the same words marked in three places are three highlights, a note or colour you change on the Kindle arrives with the next file where you did not touch it here, and Undo after "This is my copy" takes them out again. **A full disk** no longer makes a book "damaged" for good. New: words chosen with the keys alone (F7). Proved on a library made by the version you are testing now, and on sixty made-up runs of the two versions side by side: no note and no book lost by the new one. You will notice: some short highlights in several places say "to check", some Kindle highlights that had run together come apart, and a changed Kindle note may arrive. A home folder you copied from one computer to another before this version is still taken for one device; tell me if you ever did that. **You need to do nothing.** The same evening a fifth pair of eyes found eight more causes, mended too: a note at the end of a long highlight in a Kindle app's export goes onto that highlight, a computer that got a new system brings no removed book back, books that come while your library cannot be written wait and say why, and one highlight made longer on two devices is one. On 27 December a sixth found five more, mended too: a library folder you tidied by hand is still your library (its books had stopped being carried, without a word), a note in a Kindle export that names only pages stays on its highlight, a finger up or down the page no longer turns it, a volume key held down turns one page, and Undo of a highlight you made longer leaves what another device added. The phone was tried by touch on the emulator: with the phone on its side, a note's Keep and Cancel lay under the keyboard; they stand beside the field now. On a quiet computer it is as quick as the version you tested. No real Kindle file has been tried, only made-up ones in the form Kindle is described to write |
| eubooks, walked a third time by somebody set on finding what it loses (26 December; nothing you asked, the check before you move in) | Thirty faults, eleven of which lost something you had written. Mended as five rules, not thirty patches. **When the disk is full** it says so once and you read on; what you mark is held and written when there is room. **Two devices**: a note here and a colour or a removal there no longer undo each other, two notes written apart are both kept, a wrong clock wins nothing. **A book whose file changed** is still that book: place, highlights and notes are found by their words, and where it is not sure it asks. **Highlights of a book whose file is gone** stay listed, searched and exported. **A note half typed** is there again after closing. Undo for joining, placing by hand, a colour on many, and it outlives leaving the book. One old fault, in the version you have too: with books kept on all devices, eubooks took its own library for "on its way here" for some seconds after each start, and in that time a book you had taken off on another device could be put back on all of them; it no longer does. Proved on a library made by the released version itself: every highlight, note, colour, place and setting is there and equal. Tried with made-up books only, on an emulator and in windows drawn for the tests, not on your phone, in your window or with a book of yours. **You need to do nothing again.** You will notice: the tap hint once more, PDFs as pages, pages breaking elsewhere on the phone, some waiting Kindle books going into their copy by themselves. Update both devices the same day if you can |
| "smart personalised learning … learning which key mistakes are common and correcting accordingly would be fantastic" (25 December) | Built, measured with made-up hands, seen on an emulator; not on your phone, never with a real hand. Slips you put right the same way over and over were learnt already (since the 23rd). New: the pattern behind them: which key you hit for which, letters you leave out, double or swap, and where on the keys you land, so a word you never mistyped before is put right too. Your words, "Keys you often miss": each habit in plain words with a switch, Forget and Undo. Of 100 slips HeliBoard puts 87 right; with 5,000 words learnt 88, for a heavy habit up to eight more, for a light one next to nothing, for a hand without habits exactly as before. Names no dictionary has are changed no more often than before (6.5 in 100, 6.6 before). Only counts are kept, never what you typed, and eusync never carries them. docs/EUKEYBOARD.md §25 |
| Two rooms with one name, and a shared room that lands on a room of your own (25 December; found while the read before was mended; you: "good catch on shared name thing to close") | Proved and closed: the two were not kept apart as they must be. Now eusync asks which room a folder really is, before a join and before every sync; it joins nothing it cannot be sure of and says which room is in the way: ask the host to rename theirs, then the same invite works. A shared room that was joined that way before stops, and its history names the files that are in the shared storage too. eumeter no longer lets two rooms beside each other have one name. Tested with made-up rooms on the computer; the old fault was also seen on an emulator phone. If a room of yours says "Stopped", read its history before anything else. Still open: if a host renames their room to the name of yours, eumeter on the phone keeps both safe but the shared one stops reaching its people until one is renamed; eusync's card says so. The full cure is written down for after the test round. Also: eumeter keeps one marker file in the record's folder instead of adding one at every backup |
| "the new word add to dictionary needs an undo for misclicks on it" (25 December) | Built and seen on an emulator with made-up words; not on your phone. After the + the strip says "Kept: word" and Undo for eight seconds while you type on; Undo puts the word back exactly as it was, and if you touched the + in the middle of a word you simply go on with it. (An Undo of five seconds was there since the 23rd, but it left the press half learnt and the word broken.) Keep and Forget on Your words, Forget on a mistake you often correct, and bringing in a copy have Undo at the foot of the page now. For the big round, not the small release. docs/EUKEYBOARD.md §24 |
| eusafe and eusync, read a seventh time by somebody set on breaking them (25 December; "yes, do the small fix release") | One finding was serious and is closed as a class: whoever could write to the storage you sync with could make a device read and send files that are not part of what is carried. The same was then looked for everywhere and found twice more, in eureferences (a file linked on another device) and in eumeter's backup on the phone (where a recording's row says its sound is); both closed. Tested with made-up data; eumeter's also on an emulator, before and after; none of it on your phone or in your window. **Update eusync on the computer and the phone, eubooks and eumeter on the phone, and eureferences on the computer together.** Your old recordings are copied as before. If eusync's history says a list was removed from an app's folder, tell me. Also: what someone in a shared room puts there beside eusafe's collections is no longer fetched or passed on to your other rooms, and a vault left behind for a trip leaves no list of its files in eusync |
| eusafe, read a seventh time by somebody set on breaking it: the vault itself and the phone (25 December; a check of what was built) | Nothing of yours was found lost or hidden with nobody hostile. Closed, each with the places beside it: entries that vanish because someone wrote their ids into another shared collection are now said in ONE sentence with the number, first on the front page and on the phone's fill sheet, with "Leave" beside it (it was hundreds of lines in Settings), and what you moved or changed yourself stays in sight. Two more ways to fill your devices with rubbish through the synced folder. **On a phone with no space left your 24 words open eusafe again** (for a few hours of today's work neither they nor the PIN did). Bringing in from another manager: unknown columns come in hidden, no address is made out of a comma, Bitwarden's "never" is kept. An SSH key's secret half is really cleared after use. Seen on the emulator with a made-up vault (the two sentences and the way out, also on the fill sheet over Chrome; the words opening a phone filled to its last byte); not on your phone. docs/EUSAFE.md §14.51. Your two answers are in it (unknown columns come in hidden; of several addresses in Bitwarden's CSV the first is filled on): [decisions B26](FOR_JIM_DECISIONS.md). |
| eusafe's heart, read for the first time by somebody set on breaking it (25 December; a check of what was built) | Nothing high; the way the vault is locked held. Seven points, each closed with the places beside it. **The one that mattered:** someone you removed from a shared collection could put an entry of theirs in front of yours, and the password you changed next went to them. Now an entry is its collection and its id together: eusafe shows the one you moved there yourself, or neither, and names both collections; a change is saved only where the entry was when you opened it. A wrong PIN or passphrase is counted before it is checked, and on a full device the try is refused in words instead of being free. A file of rubbish in the synced folder is left where it is, not copied to every device; files too large to be a vault's are not read, and said. The release check reads the built app more strictly (system backup, shared user id, test builds, every part that can hand out files). A plain CSV export no longer hands a spreadsheet a formula. The recovery program hides the 24 words as you type. Vaults made by the released builds read as before; nothing was rewritten. Tried by tests with made-up vaults; not on a real device. docs/EUSAFE.md §14.48. One question for you: [decisions B23](FOR_JIM_DECISIONS.md). |
| eureferences, an eighth reader set on finding fault (27 December; the check before you pilot it) | Nine findings. Two of them were the same two places for the third walk in a row, so those two were not patched again: each is now said once in the plan as what it is, built as that, and held by thousands of made-up cases, not by the walk's examples. Tested with made-up libraries and documents only; not tried on your Zotero, your phone, real Word, or in euoffice's window. **Two devices that each did things before they first met** (a title changed, a tag or folder taken off, works deleted or made one, a note changed) now end with all of it standing on both, in whatever order they meet, also when one of them still runs the released version, and a library that version left with a folder or a note twice is put right. A work you deleted on one device before they met is deleted on the others too (in the bin on each), and the device says so. **Words you typed into a citation** stay in more cases when the citations are written again; in euoffice a Word document is judged by what each citation reads as in the saved file, which is exact, and such a citation stays as it stands when the others are written (run in the built euoffice with a made-up document: it had been named as left and written over). In a document that is not a Word file euoffice cannot tell what such a citation reads as now and cannot pass over one, so there it writes none of them and says so, until its engine is taught to pass over one. What the plain text of a document cannot tell is said in the plan ("Whose words a citation's are"). A line of the reference list you changed by hand is asked about before the list is written again (Word, and a saved Word file). Also: a work cited twice in one citation after a merge is written once; a co-author's citation whose key your library uses for another work is left as they wrote it and said; a preprint Zotero and a file both have is one work; pasted French, German and Japanese lists with editions, volumes and theses are read. One thing changes that you may notice: a field where an older FILE on one device said something else than the library the devices carry is no longer listed under the fields that differ, because nobody typed it. Detail: docs/EUREFERENCES.md, "The first meeting" and "Whose words a citation's are". |
| eureferences, a seventh reader set on finding fault (26 December; the check before you pilot it) | Ten findings, mended and tested with made-up libraries, not tried on your Zotero, your phone, or real Word. What you will notice: **two devices that both read your Zotero no longer have its folders and notes twice**, and a library already doubled is put right when they next meet (a note whose words differ on the two stays as both). What you deleted or merged stays so when Zotero is read again. After "Keep this one", or a title you put right, a document's citations follow the next time they are written, and it says how many. Words you typed inside a numbered or author-year citation are left alone. A co-author's file that names one author more than yours asks. Under Duplicates the buttons stand above the questions, and what differs in a pair is written on it. docs/EUREFERENCES.md, "What names a thing is what its source calls it" |
| eureferences, a sixth reader set on finding fault (26 December; the check before you pilot it) | **If you cited with eureferences in Word, Google Docs or euoffice, write your live citations again once** ("Write the live citations in this style"; on the computer, the document page's style). Two works with one DOI (two chapters of a book) or much alike could both be written under the first one's name, in the released version too. Only the words shown were wrong; each citation still carries its own work, so writing again puts the names back, and the check names those it can tell. Also mended, thirteen findings in all: **nothing is kept over what came meanwhile** (a form, a note, an Undo; where both changed the same thing both are shown), a file never replaces what you have but asks, and what it asks stays under **Duplicates** until you answer. Expect more to answer there after a co-author's file. docs/EUREFERENCES.md, "In a document, an address is the work" |
| eureferences beside your Zotero: "so we can pilot its use before switching off of zotero if it holds up for a while", walked once more by somebody set on finding what it loses (25 December) | It was not ready: five faults lost or mixed works, notes or filings. They are mended as one rule instead of five patches, held by made-up libraries sent out and back through every kind of file and between two devices, counted exactly; not tried on your Zotero, your window or your phone. What you will notice at the first reading: **works Zotero has and eureferences had left out come in** ("N of them left out by an earlier version", named under Bring in), so All works is Zotero's own number. Your notes, folders and edits are never Zotero's to take away. Two works become one only when they certainly are; what only may be stands in **Duplicates › May be the same work**, for you to say. When a file comes again with a title, a year or a DOI put right in it, Bring in shows both and asks; nothing is replaced by itself. If your devices still hold notes an earlier version took away, Settings offers them back, once. Also: your library's own export reads back whatever its size (tried with twenty thousand works), Ctrl+Y does again what Ctrl+Z took back, reading Zotero again can be taken back, the lines of a pasted list can be left out or put right, and thousands of PDFs are no longer read at each start. docs/EUREFERENCES.md, "What a work is" and "The sixth look" |
| eureferences, walked a fifth time by another reader set on finding fault, and the real window run that was owed (25 December; the check before you test it) | What the walks before mended held; he found sixteen more. All are mended and tested with a made-up Zotero and made-up files, not tried on yours, and not on a phone. What you will notice: **two files whose citation keys meet no longer replace each other's works** (it said "2 updated" and one person's works were gone under the other's); unlike works are both kept and named, and a newer export of the same works still updates them and adds nothing twice. **EndNote (.enw, .xml) and PubMed (.nbib) files are read**; a text that is no reference file is shown "by guess" first and adds nothing until you say so. **Ctrl+Z is act by act now**, says what it took back, and works wherever the keyboard is; a tag, a highlight, a folder made with works in it and a work made from a file are on it. **The PDF reader has a reader's keys** (Page Down, Space, arrows, Home/End, Ctrl+F, Ctrl+G, Ctrl + - 0, the size as a figure, Escape closing the find row first). A file too large is said at once with both sizes (8 MB a file at the memory the program runs in; a larger one is brought in in parts; reading it as a stream is not built). A cut-off file offers the whole entries before the cut. A PDF that cannot be opened is said on the work with "Open outside" and "Find the file". The list has the keyboard when the window opens; in the Delete ask Enter says yes, since the bin and Ctrl+Z are behind it. In the real window (the packaged program, a throwaway home, 5,010 made-up works) every press timed was 15 to 89 thousandths of a second; "Put all 5010 back" took 0.72 s and says so. The guide's steps 4, 5 and 6 for eureferences are changed to match. |
| eureferences, walked a fourth time by another reader set on finding fault (25 December; nothing you asked, the check before you test it), and your three answers: Enter and double click open the reader here, its find looks as you type, the Undo chips stay | What the walks before mended held; he found eighteen more, most on the paths beside the ones mended. All are mended and tested with a made-up Zotero and made-up files, not tried on yours. What you will notice: **Enter or a double click opens a work's PDF here**, and "Open outside" (on the work and in the row's menu) is your own program; find in the reader looks as you type. **Ctrl+Z takes back the last thing you did**, also after its Undo chip has gone, and F6 goes to the chip. A .bib or .ris file that is partly broken brings the rest and says how many entries could not be read, with the line of each; a file from an older Windows program comes in with its accents. A new folder is opened to, in view, above Zotero's group libraries, and a name already there is said before you make it. "Merge into one" asks first unless the works look alike. The bin has "Put all back" and a field to find in it. The folders at the left are one stop of the Tab key; F2, Delete, Ctrl+N and the menu key work on a folder, the menu key on a work. Escape empties the field you are finding in first, and every such field finds inside words. Choosing a folder or a tag among hundreds is a field and a short list everywhere. With 4,500 works, 611 folders and 18,000 tags every press measured is under a tenth of a second in the tests, and in the real window but for the very first sort and the very first dialog after it starts (103 and 123 thousandths); "Show all tags" took 3.3 seconds and takes 0.03. Columns with no room are said; a very wide window no longer gives it all to the title; Arabic and Hebrew titles stand at the right. The phone is offered for the library's .json file from a file manager (no permission added). The guide's steps 4 and 5 for eureferences are changed to match. |
| eubooks, what the first walk left ("all recs good, carry on", 24 December) | Built, tried by tests on the computer with made-up books; not yet on your phone or in your window. **A table in a book is a table now**: columns side by side, the head row again on each page a long one runs over, and one wider than the page moves sideways under your finger without turning the page. Read as one long column, the book keeps the **line** you were at, not only the stretch. Marking many books at once (read, a collection, Undo) is one writing: 2,000 books in about 15 thousandths of a second. A book read from the right has its contents and small words on the right sides. In a PDF read as its pages the phone's volume keys turn pages, and a Kindle highlight with no place can be given one (**Find its place**). Left by your word: naming a series by hand, an order by series, hyphens on the computer (what that needs is written in docs/EUBOOKS.md). The second walk's findings come next. |
| "eusafe when browser or other program prompts to bring up should be very very snappy and immediate ... its very slow now, should be snappiest, and keep loading in background other stuff" (26 December) | **The passphrase box is now the first thing eusafe makes** and takes your typing at once; its tray, its doors and its windows are made behind it. Not running: half a second instead of one; the first time 0.7 instead of 1.6. Already in the tray: 0.02 to 0.05 s, also the first time (it was 0.35). From Enter to the login in the page: 0.3 s instead of 0.9 from the tray. eubrowser now says "eusafe is opening" when you press; before, the same line came back and it looked as if nothing had happened. The windows of the other computer apps open sooner too (all but eumeter, which had its own way already): the search through all fonts is gone. The work your passphrase costs a thief is as it was. Measured on a stand-in desktop on this computer; not on your own, and not right after the computer started, which will be slower |
| "the unlock eusafe button didnt bring eusafe up properly, i ahd to enter my vault local password multiple times ... it prompted asking if i want to save it ... now im seeing TWO tray icons" (26 December) | You were right on every point. eubrowser started eusafe at every press, and two started within a second both stayed. **Now there is one eusafe**, however often and however fast it is started. **Unlock to fill** always brings the box to the front with the keyboard in it, once is enough, and the login comes up by itself. What eusafe itself filled is never offered for saving again, also where the password stands on a page of its own. Your vault lost nothing: you had saved nothing new meanwhile. On a stand-in desktop with a real mouse and real keys it holds, also with twenty starts at once, and with an eubrowser left open over the update. Not yet on yours. |
| "eusafe cant be properly closed without unlocking currently- should be able to close it without unlocking those arent tied togheter" (25 December) | You were right: the window's only Quit stood in Settings, behind the unlock. **Quit eusafe** now stands under the locked page, every page of setting up, the small unlock box and every question, and **Ctrl+Q** works in all eusafe's windows. It never asks you to unlock. A save still being written is finished first; words half typed on "Bring eusafe here" are asked about, as before. Seen on a stand-in desktop with the packaged eusafe, not yet on yours (docs/EUSAFE.md §14.52). |
| eusafe on the computer, the update itself, tried with the released package of 25 December (26 December; an eighth reading) | Nothing of your vault is lost or hidden. The switches kept beside it are not believed by the new eusafe (any program could have written them), and that left you with eubrowser silent and no word why. Now eusafe asks **once**, listing what was on, and one yes brings it all back: filling, eubrowser's permission, the SSH agent, the terminal command, the known-breach check; your lock time stays. eubrowser says it by itself where eusafe switched it off, and no notice takes another's place. Not yet tried in your own window (docs/EUSAFE.md §14.53). |
| eusafe on the computer, after a seventh reading by somebody set on breaking it (25 December; a check of what was built) | Two points and the notes around them, tried by tests with made-up vaults; not yet in your own window. eusafe, its tray icon and eubrowser went by a program's **name** to know who is asking, and a program can borrow a name: they go by the file it runs now, and look again when the answer leaves. A browser installed as a Flatpak or a Snap, and ssh inside a container, are refused and it is said. A deleted note of your lock time no longer lets a changed one in. While your vault can only be read, a switch off holds until eusafe is quit and a switch on is refused. A pointer resting over the window no longer keeps eusafe open by itself. What cannot be closed is listed in plain words (docs/EUSAFE.md §14.50). Your two answers stand as built (decisions, B25). |
| eusafe on the computer, read a fifth time by somebody set on breaking it (25 December; a check of what was built) | Nothing high, nothing out of a locked eusafe; fourteen points, each closed with the places beside it, tried by tests with made-up vaults and as the installed package on a stand-in desktop; not yet in your own window. A put-away eusafe asked for by another program comes up **locked** (quick find's key and a program pressing the tray's Open included); your own press on the tray icon brings it as you left it. A browser's permission counts only from that browser's program, and the question names the one program asking: **after this install eubrowser asks to connect once more** (Connect, then Allow). eubrowser checks it is eusafe answering before it sends anything. An older settings file put back is not believed, the known-breach check cannot be switched on by a file, the lock time is one of Settings' own. Copy by selection is cleared like a copied password. Questions come one at a time. `eusafe --get -` takes the name on standard input. A restored backup is readable by you only. Back from a trip with eusync busy, eusafe says it is still waiting and that pressing again is safe (the one failed test of the round before was eusync stamping two passes in one millisecond: fixed in eusync). Four choices for you: decisions, B24. docs/EUSAFE.md §14.49. |
| eusafe on the phone, read a fifth time by somebody set on breaking it (25 December; a check of what was built) | Nothing high; eight points, each closed with the places beside it. What you copy in eusafe by selecting it is now treated like a copied password (hidden from the preview, cleared after your time), in dialogs too, and the bar over a selection is eusafe's own with Copy, Paste, Cut and Select all only. A long address is shortened before its site, never at its end; titles name the site. Letting a device in with six figures answers at most three asks (it answered any number: about 3 chances in 10 000 for someone between the devices, where the notes said one in a million; now three in a million at worst). Wrong PIN tries are counted once for all of eusafe's screens, and no screen writes back an older record. A page's form is cleaned as it is read. A code from another scanner app is offered as handed over, with the app named. The release check now reads what a guard is worth and what each open part answers. Not seen on a real phone. docs/EUSAFE.md §14.47. |
| eusafe on the phone, read a fourth time by somebody set on breaking it (24 December; a check of what was built) | Nothing high. Eight more points closed: a one-time-code link from another app is only ever offered (said to be a link, and from whom), never put into a login you are editing; the door for such links takes one link and nothing else; a site's own names on the passkey sheet, a claimed address and the page around a frame are cleaned before they are shown; what the built app leaves open to other apps is a written list of six, checked on the built file, and two developer listeners are gone; the fill's lock is unconditional; eusafe's two minutes for its own camera errand are that errand's only; the hand-over figures use the secret keyboard. The ninth, the old debug key's family rights, is kept by your word until everyone is moved ([decisions B22](FOR_JIM_DECISIONS.md)). docs/EUSAFE.md §14.46. |
| "eusyncs tray icon now has frozen incomplete while saying sync carried, seen twice now. we had fixed this earlier to always show full logo when complete but seems to have reverted" (24 December) | Found and fixed on the computer; tested against a stand-in tray that listens the way Ubuntu's does, never seen in your tray. You were right that it had come back: it returned on 20 December, when eusync left the tray library that held its window still for a minute. With the library went the two things that had cured this in September (a short wait before the finished picture, and the finished picture repeated at rest), on the belief that our own icon always reaches the desktop. It does not always: Ubuntu's tray, while it is still fetching one picture, only notes that another has come and does not fetch it until something further changes. So when a sync ended within about a tenth of a second of the plane's last beat, the tray kept that beat until the next sync, while the menu, which travels another way, already said "record carried". Now the icon and its words are handed over together as one state, and once things have been quiet for half a second the tray is told the last state again, and once more two seconds later; the same for a failed sync and for offline. It is in the family's shared tray code, so euweather's and eusafe's icons, which could miss a quick second change the same way, are covered too; eumessages' icon never changes |
| eubooks, walked a second time by somebody set on finding fault (25 December; nothing you asked, the same check as the first walk) | Built, tried by tests on the computer with made-up books; never on your phone, in your window or with a book of yours. **Look up on a phone no longer sends your words anywhere unasked**: before the first time it says "Look up opens (the app's name), which is not eubooks and may use the internet", shows the words, and waits for Go on or Not now; if several apps can take a word you pick one; Settings › Library › Look up takes a yes back. The same on the computer. Search on the shelf looks through every book whatever was filtered before, finds Kindle highlights that have no place in their book yet, and says when it shows only the newest 200. A note you typed is kept when you press beside its box or Escape (only Cancel gives it up). After a jump, Escape goes back while "Back to 12%" shows, and Contents keeps "Where you were" until you use it. A click at the page's side turns at once, two clicks two pages. The shelf's filters and collections scroll away with the books; on the computer the shelf and All highlights answer Page Down, Space, the arrows, Home, End, Ctrl+F and typing, and have a scrollbar. All highlights opens folded when there are more than twelve books; no chip is cut off unsaid; Escape empties a search before it leaves. The same words highlighted twice are one highlight. Japanese readings stand small over their words. What you type straight after opening a box is never lost. Find opens where you left it and "Place 6 of 41" has next and previous (F3). "All are right" has Undo; Ctrl + and Ctrl - change the text size. With 423 books and 5,010 highlights every press answers in under a tenth of a second on this computer (marking all read was 736 ms, now under 80), but for the first book opened after starting (up to 163 ms). PDFs now do the same: Undo for a removed highlight, notes that are kept, one set of sides to turn the page, the way back, the places found one press apart. Left: vertical Japanese is still set across, and the store page says so. To decide: a note left by Escape or by a press beside its box is now kept as Keep would, and only Cancel gives it up; say if you would rather it were held as a draft to come back to (recommended: as built) |
| eubooks, walked by somebody set on finding fault (24 December; nothing you asked, a check of "navigation sucks … really underdeveloped" and "manage big amounts of books … highlights coherently") | Thirteen groups of faults mended, tried by 186 tests on the computer and a walk of the phone app on an emulator with made-up books; never yet on your phone, in your window or with a book of yours. What you will see: after Contents or a link your place is never lost (a chip "Back to 12%" is the only thing that goes back; leaving the book keeps where you were); Escape closes the note, menu or box on top and only then the book; a note given up leaves no highlight; **Select all shown** takes what a search left, Shift and a click a range, and marking read has Undo; **All highlights** says where each came from, its chapter and Kindle's own date ("no date from Kindle" where it gave none), narrows to From Kindle, Made here, Not placed, To check, removes only from a row's menu, opens a book to **Find its place** for one without a place, and saves everything as a Markdown file; the volume keys turn pages; the app opens again in your book after Android closed it; no eusync card on the shelf; **collections** (a book in several, made and renamed on the shelf, many books at once), **series** where the book's file names one, and a cover size; View opens beside or under the page, which changes as you choose; lines keep to about 65 letters on a wide window; a footnote's figure shows the note where you are. Left: tables are still cells one under the other; the computer cannot hyphenate; chosen words cannot cross a chapter's end; the volume keys do not turn a PDF's pages yet |
| eusafe on the phone, read a third time by somebody set on breaking it (24 December; nothing you asked, a check of what was built) | Ten more points, each closed or said plainly: on a page eusafe cannot check it no longer makes a password (an app that named a real site could have had one made for that site and offered as an update to your real login); Update and Save write only into a login of exactly that address; the app that asks has its id on a line of its own and its name is cleaned and cut, so a long name cannot hide the id; a password typed in eusafe is a password to the keyboard too, which then learns nothing of it; `install-phone.sh` puts on an eusafe that cannot be read over USB debugging, and checks the built app first; an http page is marked "not secure (http)" and asked about; at a number address (a router's) eusafe asks every time, because Android does not say the port; the fingerprint prompt says what it is for. Android goes on showing a box's list of names after eusafe locks; that cannot be taken back, so the words now say it. docs/EUSAFE.md §14.45. Seen on the emulator only, with a made-up app; never with a real fingerprint. **You will notice:** a router's or other number-address login asks "Fill it at this address?" each time. |
| eubooks' Kindle pages, walked by somebody set on finding fault (24 December; nothing you asked, a check of "the kindle import is weird") | What came from Kindle says nothing twice: one sentence on what just came, the figures, **What to do next** with its buttons, **Could not be read** (it said "Not read", which reads as a book not yet read), and the books as ONE list of lines you can search, grouped by what is still to do, the ones that ask you something first; 400 made-up books stay one short page. Where a book came from is in plain words ("From a Kindle app's export"). The row of Amazons wraps and is never cut off. Each step of the guide says what to do after its button. "Bring your Kindle" in the shelf's bar is no longer amber. Every Kindle highlight keeps where it came from, and from an e-reader Kindle's own date, page and location, so All highlights can show and sort by them (the showing is the reader's work). Seen in a window drawn for the tests with made-up exports at 5 and 400 books; not on a phone, and never with a real export. docs/EUBOOKS.md, "After the hostile walk" |
| eusafe on the phone, read a second time by somebody set on breaking it, and the permissions nobody asked for (24 December; nothing you asked, a check of what was built) | Fifteen more points, each closed or said plainly: a page with no address is never the app's own screen; in Chrome a frame with no address is no place and nothing is remembered for it; the screen going off and the tile lock eusafe whatever page it shows; the passkey sheet locks when left; a line under a login box no longer holds a password, so one Android keeps after eusafe locked asks for the unlock (seen on the emulator: Android does keep it); from a page eusafe cannot check, Save is always a new login. The built app carried four permissions a library brought since 18 November: three are out, a check stops a release that lists any outside a written list, and "start with the phone" is yours to decide (B21.11; B21.12 is the Wi-Fi mark in the slim strip). docs/EUSAFE.md §14.43, §14.44. Seen on the emulator only; never on Android 11 or your phone. |
| eusafe's filling on the phone, read again by somebody set on breaking it (24 December; nothing you asked, a check of what was built for "eusafe mobile sucks") | Real holes found and closed, each with a test that states the old answer: a page opened inside a mail or chat app got that app's own login; a browser eusafe knows only by name was one place for every site; the half minute did not run while the phone slept; the prompt could be drawn over; the suggestion's card said untrue things; a login saved for an app carried no signer. docs/EUSAFE.md §14.41; decisions B21.7 to B21.9. Seen on the emulator: see the section's last lines. Not on your phone. |
| "all recs good, yes to … the permission" (24 December): the permission that hides other apps' windows over eusafe, passkeys on the phone by the computer's rules, the tile to lock | Built, not tried on your phone. eusafe holds one more permission, granted at install, that lets nothing of another app be drawn over it (Android 12 and later). On the phone a site that requires or prefers the check gets it: no passkey is made without a fresh unlock, and "Sign in without the check" is only for a passkey made unchecked before; a proof counts for one minute there (yours to change, B21.10). The quick-settings tile "Lock eusafe" says Unlocked or Locked and a tap locks. docs/EUSAFE.md §14.42. |
| eureferences: "its just all my references and NONE of the organization or folders … every single item is claimed in no folder … its not showing that i have pdfs its just offering open in browser … the navigation feels cartoonish or laggy … make sure drag drops etc work too" (23 December, the computer) | Built and tested with a made-up Zotero of 5,010 works, 311 collections and 3,008 files; never run on a real Zotero, yours or anybody's, so step 3 of the guide is the test. eureferences now reads Zotero's own folder (found by rule, shown before it is read, only ever read; a private copy is what is opened, so Zotero may be running). Collections come nested and in order, a work in each of its collections, groups as folders of their own, with tags, notes, related works, dates and files. Your library as it is now is put right just by opening the new build: nothing twice, what you changed here kept, a field both changed said. A paperclip marks a work with a file; a double click or Enter opens the PDF in your own PDF program from Zotero's folder. The list is a table that selects on the press, with the keyboard throughout. Drag and drop was seen working in the real window with a real pointer on a hidden desktop (works onto a folder, one and several; a folder into a folder; a PDF from Files onto a work and between works; a .bib onto the window; a work out into another program as its full entry; a work's PDF out as the file), but never into Word itself. If your Zotero's database is laid out differently from versions 6 and 7 you will see one sentence beginning "Zotero's database is not as eureferences expects" and nothing will have changed. Detail: docs/EUREFERENCES.md, "Zotero's folder" |
| eureferences, walked again by somebody who knows Zotero well and was set on finding fault (24 December; nothing you asked, a check of what was built for "its not communicating with zotero well" and "the navigation feels cartoonish") | He said: fast, and drag and drop hold, but not yet something to pilot. All sixteen things he found are mended, built and tested with a made-up Zotero of 5,010 works in 311 folders; not tried on your Zotero. What you will notice: your place is kept after any page (the list, the open work, the folders; Back on the phone too); after a reading only the top folders are open, with arrows to open them, one button to open or close all, and "Find a folder"; reading Zotero again says what changed by name (a folder renamed, moved or gone, a work gone or back) and no longer says "unchanged" of what changed; "No longer in Zotero" says nothing is removed by itself and offers "Remove here too" or "Keep as mine"; the counts can be held against Zotero's own; Escape closes the menu on top and not the page behind it, in every eu app on the computer; one order and one set of columns everywhere unless you give a folder its own; the panes drag wider; a work's page starts with title, authors, year, abstract and the PDF. Step 3 of the guide is rewritten for it. Detail: docs/EUREFERENCES.md, "The second walk". |
| eureferences, walked a third time by another reader who knows Zotero well (24 December; nothing you asked, the check before you test it) | The sixteen things of the walk before held; he found seventeen more, all mended and tested with a made-up Zotero, not tried on yours. What you will notice: the Title column is always there, also with the window on half the screen (other columns leave first); a folder found by typing shows its whole name with where it is; going to a folder from a work opens the tree at it; if Zotero suddenly has nothing in it (a new profile, the wrong folder) eureferences asks "Is it the right one?" before it changes anything; everything you do has an Undo; search finds inside words and a phrase in quotes; after Tab you see what has the keyboard; "Open the PDF" reads it here and "Open outside" is your own program; a file that brings nothing says why; scrollbars can be seen. For every eu window on the computer: the same scrollbar, the same focus mark, a sorted column's heading no longer amber, Settings pages no wider than a sentence, and Escape closes any open menu first. |
| "the phone eureferences - should sync thru eusync as an option, not just a duplicate separate library … its one library. the phone just can see whats synced even if pdfs live on the computer still" (23 December) | Built and tested between two made-up homes on one computer; not on your phone. An empty phone with eusync first offers "Your library is on your computer: see it here through eusync", one press; a file stays as the second way and is named "a copy made once". The copy already on your phone joins without doubles (by Zotero's key, DOI, ISBN, or title with year and first name) and keeps what you did on the phone. PDFs stay on the computer; the phone shows the paperclip and "Get the PDF" for one. Each device says when something last came and whether its own changes have reached the others, from what they say. It depends on eusync carrying when asked, which is being repaired there |
| "eusafe search doesnt really work i found, first letter starts searching and rest get discarded" (23 December) | Found, fixed, and seen in the real window on a stand-in desktop with 304 made-up logins (not yet on your computer). Home drew its search box in one place while empty and in another once a letter was typed; the first letter swapped them and the new box did not have the keyboard. It is one box now. Search also finds by every word, in any order, without minding capitals or accents, best matches first; Enter opens the first, Esc empties it. docs/EUSAFE.md §14.40 |
| "the navigation is not smooth in clicks either" (23 December, eusafe) | You did not say where, so home, the lists, an entry, the settings and the pages home leads to were walked with a mouse in the real window on a stand-in desktop, and the rest read. Fixed: back from an entry the list is as you left it (it used to start again at the top, search emptied, long list shut); going back moves back (it came in as if going forward); the mouse's back button works; a double click on a row no longer presses something on the page it opens; Back from Recovery words, opened on home, goes home (it went into the settings). As you decided on 24 December: the lists stay last-used first, but rows no longer move while you are in a list or come back from an entry, a long list is where you left it, and the new order shows the next time you open the list. If it was something else, say which click. docs/EUSAFE.md §14.40 |
| "i imported 1password thru full export but dont see the github entry" (23 December) | Not found for certain without your file. By 1Password's published layout a login with a password and a one-time code comes in whole. Most likely it is there and the broken search hid it among 300; or it arrived archived or in Deleted, which the import only counted. To look now: Passwords, the foot of the page (Archived, Deleted); or Bring in passwords, Earlier imports. After the next install: type github on home; Earlier imports, What it brought, lists every entry with where it is. Three ways an item could be passed over without a word are closed, and the import names anything it does not bring |
| "eusafe mobile sucks ... the eusafe box is completely blank, i tap it and ... it f***ing swings me into eusafe itself ... i select one, and it takes me back to the website but f***ing nothings even filled in" (23 December) | You were right, and it had never worked on any phone: eusafe answered Android in a form Android throws away, so nothing could be filled. Rebuilt the way 1Password does it: tap the box, **Unlock eusafe**, a small card over the app you are in (fingerprint or PIN), then one login is filled or several are listed under the box. Seen working on an emulator, in a made-up app and in Chrome, light and dark. Not yet tried on your phone, and eubrowser's pages do not draw on the emulator, so not seen in eubrowser. docs/EUSAFE.md §14.39 |
| "an autocomplete filled in and asked me to save in eusafe - if wasnt in eusafe where did this come from and why did it autofill with my password without asking?" (23 December) | It came from Firefox's own password manager inside eubrowser on the phone, which was on and fills a page's one login unasked. eusafe then offered to save because Android asks its filler to save whatever stands in a password box when a form is sent. Built: eubrowser's own saving, filling and suggesting of passwords are off while eusafe is the phone's filler. The passwords eubrowser already holds are not deleted: Settings, Passwords in eubrowser says how many, with Export for eusafe and Remove from eubrowser. Its settings page seen on the emulator; the export and the removal not tried |
| "eubrowser lsited as an option for autofill on android - why? thats a eusafe job" (23 December) | Removed: Firefox ships an autofill service of its own and our layer had left it in. Seen on the emulator: the phone's list no longer has eubrowser. A test now fails the build of any family app but eusafe that declares one |
| "when an app had the exact name of a website, prompt that - dont force it of course could be risk of misleading" (23 December) | Built and seen on the emulator: an app with no login of its own is offered the login of the site it plainly belongs to (Android's own verified link first, then its id, then its name), marked "suggested for this app". Tapping it shows the app's real name, id and where it was installed from, with a warning where only the name matches; nothing is filled before you press. Fill and remember keeps it by the app's id and signer; Not for this app stops it |
| "eusafe password prompt works but box is big clunky can be less obstrusive" (23 December) | Read as the list under a login box in eubrowser on the computer: it is now one line a login, smaller, with no heading but "eusafe". Its test passes; not seen in your eubrowser. The unlock box itself is the small one built with the tray the same day |
| eubooks: "when a book is open how to get out of it or navigate it is entirely opaque. nothing visible" … "one click on a word should never ever … highlight" … "i cant remove test highlights" (23 December) | Built and tested with made-up books only, on the real screens drawn without a window at a computer's and a phone's size (clicked, dragged, held, keyed) and with 300 books and 3,000 highlights; the phone build was then walked by taps on an emulator with 40 made-up books (once in five walks the app was gone right after Highlight was pressed, the highlight kept; not seen again and not explained). Not yet seen in your window, on your phone or with your own books. The cause was one line: every press of the mouse on the page chose the word under it and wrote a highlight, so a click never reached the bar or a highlight's menu. Now a click turns the page at the edges, shows the bar in the middle (the arrow back to your books, contents, find, bookmark, View), and opens a highlight's menu on a highlight. Words are chosen on purpose: drag over them, double click a word, hold one with a finger; then Highlight, Note, Copy, Look up or Search. Every highlight has Remove, with Undo, also the ones made by accident, and it stays removed. Look up uses a dictionary already on the device; eubooks brings none |
| eubooks: "when on the first page it just endlessly keeps flipping page backwards, at front and back should be a hard limit" (23 December) | Built and tested as above, for every way of turning: clicks, drags, the wheel, keys, a held key. A turn with no page to go to never starts; the end of a book offers Mark as read and Back to the shelf. One push of the wheel is one page |
| eubooks: "a book got imported as 'test' by 'test' but opens as a proper book" … "some authors showing lastname, firstname … some books didnt pull the author properly. some gave weird all caps book title" … "my main concern now is the 'test' book as i want to import from kindle" (23 December) | Built and tested as above; no "test" of ours was ever written: the file itself says so. A title that is a placeholder gives way to the one in the book's contents file, then its title page, then the file's name, and the book's page says where its title came from. Capitals become title case, "Last, First" is turned round, dropped authors are found in the other places a book keeps them. Your books are read again once for this at the next start. You can correct title, author and cover by hand and that stays for good; the shelf's "Check details" lists the doubtful ones. Kindle highlights find a badly named book by their own words, and can always be paired by hand, both ways |
| eubooks: "some books the front page is not being pulled out as cover as it should despite there being one" (23 December) | Built and tested on every way a book names its cover that I know of (eight); whether yours now show is only known when you look. A book's page lets you choose a picture of your own or a page's picture as its cover |
| eubooks: "pdfs that looks lovely, book views, got butchered to be unreadable disgusting messes of text broken up on lines in weird ways … and the pdf i brought in i can still open and read wonderfully" … "need way more choice about how reading surfaces presented" (23 December) | You were right about the cause: since 20 December a PDF opened as text eubooks set anew from it by rule, and its own pages were a switch under "Aa". Built and tested with made-up PDFs only, on the real screens drawn without a window; never in a window, on a phone or with a PDF of yours. A PDF now opens as its own pages, drawn from the file, sharp at any closeness, with nothing to bring in again. View: one page, continuous, two pages; cut the white margins; paper as printed, dark or sepia; turn by quarter turns. Words are chosen by a drag and only then highlighted, noted, copied, looked up or searched; a highlight is removed from its own bar; contents, links, the PDF's own page numbers and Go to page work. "Read as flowing text" is still there at the foot of View, said to be rough, with "The pages" one press back. A scan says it has no words; nothing reads words out of pictures. A 600-page PDF: a page in about 20 ms, the whole program at 540 to 590 MB on the computer and not growing with the pages (it did grow in some runs until 24 December, when the cause was found and mended: docs/EUBOOKS.md, "A PDF is its pages") |
| eubooks: "the go on reading sucks, you open a book once and it forces that on you. and i want to be able to say which ive already read … things saying 0% … dont show a percent until its actually being read" (23 December) | Built and tested as above. A book is being read once you turn three pages onward in a sitting, or one page and two minutes; only then is it offered under Go on reading, with Not reading this beside it. Mark as read or unread from a book's menu, its page, the end of the book, many at once, or as you add them; the shelf filters by unread, reading, read. No "0%" anywhere. Books you had already opened before this and moved in stay "reading" until you say otherwise |
| eubooks: "even in reading mode need navigation and button for like about the book table of contents view preferences brightness whether to show clock" … "need way more choice about how reading surfaces presented" (23 December) | Built and tested as above (brightness and keep-the-screen-on are the phone's and were only compiled). The bar has About this book, Contents (your place marked; made from the headings where a book brings none), Go to a page, Find, Bookmark, Highlights, View, full screen. View: typeface, weight, spacing, first line set in, margins, line length, paper and ink, dimming and warmth, five page turns, what shows in the margins while reading (chapter, clock, battery, page, percent, time left), and views saved under a name. Not there: the typefaces inside a book, two pages side by side for text |
| eubooks: "lets you manage big amounts of books … highlights coherently and intuitively" (23 December) | Built and tested as above. The shelf is counted, can be a list, orders by title or author too, and picks many at once. "All highlights" is one page of every book's highlights: by book (folded to a list of books) or newest first, narrowed by words, colour, notes, bookmarks or one book; a press opens the book there and Back returns to the same spot; many can be removed, recoloured or copied at once |
| eubooks: "the kindle import is weird as f***. why is it switches and a 'show button' … without a physical kindle device we still dont have a method of doing all at once not book by book?" (23 December) | Built, and drawn and pressed in tests on the computer's and the phone's screens; not yet seen in a real window, and the helper has still never met Amazon's real page. There are no switches on Bring your Kindle any more. The method you remembered is the first thing on the page, open: "Everything at once, from the Kindle website", four steps with their buttons (Open the helper page, choose your Amazon and Open Kindle's notebook page, click the bookmark, Look in Downloads for it). The other ways are rows under it: an e-reader by USB, one book at a time from the app (said to be the slow way), a file you already have. What came is shown in figures you can hold against Kindle's: books, highlights, placed, waiting for a copy, not read and why, hidden by the publisher's limit. The old switches: the five "where do you read" ones only chose which steps were drawn; "All books at once" only showed the helper; "Also look in Downloads" is now your leave given with one button and used only while the page is open, with one setting in Settings › Kindle, "Keep looking for Kindle files", for all the time (on for you if you had the old one on). If the helper's box says the page is not what it expects, press Copy what I saw and paste it to me. docs/EUBOOKS.md, "Bring your Kindle, one plain page" |
| "eumail unified inbox is treating 475 spam messages like 475 unread again … the home page … is riddled with redundancy … the colour for first inbox being like identical to notif new message colour" (23 December, the computer) | Built and tested headless on a copy of the engine with made-up accounts (one with 475 unread in Spam); not yet seen in your window or with your accounts. The count: the earlier fixes only quietened a spam folder's own row. A folded account's row still showed Thunderbird's sum of everything under it, spam included, and since the one-inbox change those rows stood right under the Inbox, twice. A folded row now counts only what is news, and a folder that is only named Spam or Junk is known as spam. The list: one Inbox for everything, one row per account opening to its folders, nothing twice; the unified Drafts, Sent, Spam and Bin are one press away in the list's ⋯ menu. The colour: accounts take teal, blue, violet and so on, never amber; a colour you chose stays. The phone had the same count fault for a folder only named Spam and offered amber and orange as account colours: both mended, compiled and checked by rule, not seen on a phone. docs/EUMAIL.md §24 |
| "with phone computer bluetooth connected following prompts, audio went from phone to comp, even for like a phone call" (23 December) | Built on the computer and tested against a stand-in for its Bluetooth service; never run on a real adapter, so step 4 of the guide tests it. It was the pairing in Bluetooth settings, not our link: a paired computer offers itself to a phone as speaker and hands-free set, and Android takes both. An app cannot switch that off on the phone, so: the computer's Nearby page has "Play the phone's sound and calls through this computer", off, and while eusync runs it closes those two connections of your phone, and only of your phone, whenever they open (a moment of sound may come through first). With eusync closed they come back, so the guide also has you switch Calls and Audio off for the computer in the phone's Bluetooth settings, once. Headphones that know both devices are never named by any of it; what they do with a call and music at once I cannot know without them (docs/DEVICE_LINK.md) |
| eusync's Nearby after your first try: "'nearby' is the one and only option nested in 'nearby'"; "need to explain to users at the switches how one would use them"; "share photo on mobile i dont see send to computer"; "i confirmed on phone but its not showing up to confirm on desktop" (23 December) | Built; the computer's page drawn and pressed in tests, the phone's only compiled, none of it on your devices yet. Settings › Nearby is the page itself on both. Each switch says where to press on which device and what happens on the other, both directions. The six digits are at the top of the Nearby page on both and the computer's window comes forward for them (they were only on eusync's first page there, which is why you never saw them). With nothing paired the page has Open Bluetooth settings. Send to computer: by reading, the entry was in the share sheet all along, with eusync's icon, but as far along the row of apps as Android puts an app never shared to, or under More, and nothing said so. The switch and the guide now say where; and while Nearby is on the computer is also offered by its name at the top of the sheet. That last part has never run on a phone: step 4 of the guide is the test |
| eureferences: "noticing when a preprint gets published and consolidating them … prefer to cite publication once one exists over the preprint" (23 December) | Built and tested with made-up works, on the screens of the computer and the phone; not tried on your library, your Zotero or a real Word document. A preprint and its article are one work: made one at once when they name each other, proposed with the reasons when title, authors and dates fit (never on a guess alone), by hand otherwise; the published one is shown and cited, the preprint kept inside, split again exactly. A document citing the preprint is told, citation by citation; Word's live citations are pointed at the article in a new copy. On the computer "Look online…" asks Crossref what each preprint became, on your press, with its DOI and nothing else; only tried against a stand-in. Not found by rule: a paper whose title changed. Three things are yours to decide (docs/EUREFERENCES.md, "Preprints and their published versions"): arXiv as one more host, looking at an interval, more sources |
| "seems clear that phone just wasnt doing its syncs as it claimed to be" (23 December, getting in without the 24 words) | Found and fixed; not yet tried on your phone. It was eusafe, not eusync: on the new device it asked eusync to carry once, at the start, and then took eusync's "running" for an answer that never ends, so the key, the six figures and the sealed answer each waited for a sync nobody had asked for. It now asks at every step, about every 10 seconds, and when eusync on a device does not answer, cannot carry or has not finished, the page says so and what to press. A changed password is a different matter and was never sent at once: decisions B19. docs/EUSAFE.md §14.36 |
| B19, "all recs ok" (23 December): a changed password sent by itself, and a phone-and-computer test | Built. Every save in eusafe now asks eusync to carry the vault, and eusafe asks once each time you unlock it, so the other device's change is there when you open it; quiet where eusync is not running or has no record. Seen on an emulator phone and a computer's eusafe against a stand-in for Drive, nothing pressed in eusync: getting in without the 24 words (six figures 12 seconds after the press), a password changed on the computer shown on the phone after an unlock, a login added on the phone at the computer. The phone's eusync can use a stand-in in debug builds only, and only on an emulator. Not tried on your phone |
| "eukeyboard could use next word prediction if straightforward" (25 December) | English had it already (`how are` gives not, a, you), from its dictionary and from your typing. French did not, because its dictionary of 2014 carried no word pairs. After your yes, the newer French dictionary from HeliBoard's source is inside the app in its place: `je suis` gives dit, très, content, and more slips are corrected (14 of 15 made-up ones, 12 before). Seen on the emulator, not on a phone. After a swipe the strip still shows that swipe's other readings. docs/EUKEYBOARD.md §23 |
| "The emoji layout and navigation and search and all also needs improvement, more like gboard" (23 December) | Built and seen: one list, recent ones first, headings, the icons at the top follow. Search by name is there since 24 December, after your yes to the two files of emoji names (English and French, fetched once, checked, inside the app; Unicode License V3 and AGPL-3.0, their notice is on the licences page): the field at the left of the icons, results as you type. Seen on the emulator in English, French, and German (which has no names and searches the English ones). It looks much as Gboard's but is a screen of its own over the keyboard, left by its arrow or Back. A word that names an emoji now brings it into the strip too (Text correction, Suggest emojis). docs/EUKEYBOARD.md §22 |
| "if theres any way to import stuff from gboard" (23 December) | Built and seen with a made-up export: the words you added by hand come, shown before they are written, Undo. Shortcuts and what Gboard learnt from typing cannot come, and the page says so |
| "might be cool for eukeyboard to learn common typos that I correct" (23 December) | Built and seen on the emulator with made-up words; not on your phone. What you meant is first on the strip from the first time you put a slip right; after three corrections of your own the keyboard makes it for you; backspace puts back what you typed and counts against it (three times and it stops for good). A real word in any language you have on is never changed. Nothing in a password field. Your words lists each with a switch and Forget. With Carry with eusync on, the list now travels with your words. docs/EUKEYBOARD.md §19 |
| eukeyboard, the second walk (23 December): the strip, Japanese beside Gboard, the things never tried | Strip as high as Gboard's (47 dp; the top is at the same pixel). Japanese QWERTY has Gboard's second and bottom rows; the 12 keys already had its columns. Found and mended: holding a word and sliding along the strip wrote a word from the list above; the text emoticons lay over one another and some were in pieces; a rōmaji sentence could start in Latin letters; the settings' status bar was dark on dark in light mode. Walked: lying down, split screen, light mode, French swiped (18 of 21 words with a script's straight strokes). The 12 keys' top left key (language here, undo on Gboard) is yours to decide and was not changed: docs/EUKEYBOARD.md §20.2. All of it: §20, §21 |
| eukeyboard: "key sizes and layout should start matched to gboard" (23 December) | Built and measured on an emulator beside Gboard: every key named is within 2 px of Gboard's at two screen widths (it was up to 71 px off). Nothing to set; a size you set yourself is kept; Appearance has the one choice. Not measured on a Samsung phone. Figures: docs/EUKEYBOARD.md §15 |
| "I often accidentally hit emoji button aiming for spacebar" (23 December) | Built: with several languages on there is no key between the comma and the space bar, which is a key wider, as Gboard's is. Emoji and the language are under a hold of the comma. An emoji key you had switched on goes back to this once |
| "The pop up for saved word goes over text and should just stay in toolbar area" (23 December) | Built and seen: "Kept: word, Undo" is a line in the strip, for five seconds. So is "Forgotten" |
| "removing a past typo ... hold it and deleting" (23 December) | Built and seen: hold a word in the strip, press the bin (the whole word takes the press now, not only the small picture), Undo beside it |
| "that space is dead. think should be toolbar buttons until typing starting" (23 December) | Built and seen: the toolbar shows whenever there is nothing to suggest |
| "base as english and always goes back to english after any typing in anothr one" (23 December) | Built and seen, Japanese included. As you said the same day, the key is not in the row to start: hold the space bar for the list, or switch the key on in Preferences › Additional keys › Language switch key |
| "floating or one handed mode ... should be off by default and just easy to turn back on" (23 December) | Built: their one way in that was on, a hold of the comma, is behind a switch in Preferences |
| "never have any apps silently stay open when users try to close" (23 December) | Built on the computer, and seen running on a stand-in desktop with a real tray (not yet on yours). Closing eumessages quits it; listening with the window closed is a switch that puts its icon in the tray, with Open and Quit. It is off for you (the old default was not your choice) unless you had switched it or Start with the computer on yourself, and the window says what changed until you put the notice away. Every program was read for the same fault ([the table](FAMILY_UI.md#22-closing-an-app-closes-it-computer)): eusafe had it too (it stayed unseen whenever eubrowser's filling or the SSH agent was on; it has a tray icon now, and quits otherwise), and eufiles could be left running by another program. euinstaller names what is still running and has "Quit and update". The eumessages already running on your computer is the old one: it cannot be asked, so open it once and use the gear › Quit eumessages |
| "euinstaller i closed and reopned but still saus waiting to be closed" (25 December) | Built and seen on a stand-in desktop, not yet on yours. You had closed it, and it had closed; Java then froze on its last step, by chance, about one close in 160, and left a program with no window that no update could get past. That step is mended for all fourteen of our Java programs on the computer; should any other last step ever hang, the program is ended after ten seconds, never before what it had to save is saved. A leftover of an older version is ended by the next start of that app, and by euinstaller when an update waits for it. Two more things came up and are mended: an app started again while its tab stood behind another tab in another window showed nothing; now it comes to a window of its own. And euinstaller's own update is one press, **Update and open again**. **After the next update**: close and open each app once; if one ever still says it waits and nothing is open, tell me before you end it. The old one of 23 December has to be ended once by hand, since a frozen program cannot mend itself |
| Keys dead after an app is started again (26 December, found by a walk through eureferences) | Mended for every Java program on the computer, and seen on a stand-in desktop, not yet on yours. Started again, or a file opened with it, while its window was open, the window came forward and heard no key until you clicked in it: nine programs did so. After the next update: with eubooks open behind another window, start it again from the menu and press Tab or a shortcut |
| euinstaller as a store, on the phone and the computer (20 December) | Built: Apps, Updates, Settings; a page for every app with pictures, features, every way to customise it, what it asks for, what it cannot do yet and what is new; Get, Update, Update all, Check for updates, Open. Seen on an emulator; the computer's window and the TV only drawn in tests |
| "Newer than public" on apps that were up to date (20 December) | Fixed. Any app built here was compared with each new release by its source, so the next release made it "newer" for good. It now says Up to date and follows the releases |
| euinstaller blank while it checks (20 December) | Fixed: it opens on the last list it knew |
| eumessages: reactions, sent, communities, by app (20 December) | I had told you these were there, and they were not. Built now: Sent and Reactions have lists of their own, a community's groups stand together, and By app is a view of the same inbox instead of a second row over it, the apps you use first. Not tried with your real apps |
| eustudio: "Hear it" silent, no undo, rows of buttons (20 December) | Built: it was silent for every drawn and recorded sound, always. Undo and Redo on every page; five places: Song, Record, Notes, Sound, Mix. Not run on a phone or heard through a speaker |
| eutube on the computer: forced full screen, no logo (20 December) | Built: an ordinary window with its mark and a start page; full screen only when asked. Only tried on a stand-in for YouTube's page |
| eutube: the TV not found (20 December) | The phone looks harder, and linking with the TV's code is in plain sight. Likeliest cause, not proved: SmartTube's own switch (Settings › Remote control › Show in YouTube cast list) is off by default |
| Going from one app to another and back (20 December) | Built and seen on an emulator: an appointment or reminder opens in one tap, and Back returns to the same day; every gear has "Other eu apps"; Back goes one step in every app |
| eutime: link a stopwatch or timer to a metric for good (20 December) | Built and seen: "Linked to a metric"; every run is then recorded by itself |
| "so why is it saying an apple keychain, and why does the passkey for eusafe still need a password when 1paswword doesnt?" (23 December) | Found and fixed on the computer; not tried against Google. Both were eusafe's. The name: eusafe told sites nothing about which program made the passkey (sixteen zeros), and Google guessed; it now says a value of its own, which sites show by a generic word until eusafe is in the public list they take names from (yours to decide: decisions B20). The password: Google asks that you be checked "if possible", eusafe only checked when a site insisted, so your passkey was made unchecked and Google keeps asking for the password with it. eusafe now asks your passphrase in its small box whenever a site requires or prefers the check, and makes no passkey without it. Yours from today stays as Google recorded it: remove it on Google's page, remove it in eusafe (the login, Remove…), then add a passkey again; 1Password's can stay until that works. What the phone must do the same way is written down for the phone's work. ([§14.37](EUSAFE.md)) |
| eusafe "should have a general locked/unlocked icon and option to unlock … a keyboard shortcut for that would be cool"; "icon always showing" (23 December) | Built on the computer, and seen running on a stand-in desktop with a real tray (not yet on yours). eusafe's icon is in the tray for as long as eusafe runs: locked is the mark as it is, and unlocked is the same mark with its arc of dots swung open to the side, as you said after seeing the first three signs ([the sheet](marks/eusafe-tray-states.png)). Its menu says "eusafe is locked" or "eusafe is unlocked", then Unlock… or Lock now, Open eusafe, Quit eusafe. Unlock… brings a small box for the passphrase and nothing else; unlocked, no window comes and eusafe is open for eubrowser, ssh and the terminal command. Closing the window leaves it in the tray, as it was while filling, the SSH agent or the terminal command is on, and locked where none is, as you agreed on 24 December (with no tray, closing quits as before); you are told once in the window. The key is off until you choose it in Settings › Lock and unlock key: Super+Shift+L by default, one key that locks when unlocked and brings the box when locked. Without the passphrase the tray, the key and the socket can only lock. And by your word the same day ("bring to foreground"): whatever needs you (an unlock for a login, allowing a browser, a passkey, an SSH key, a command's secret, a hand-over's six figures) now comes to the front with the keyboard in it, the small ones as a small box over what you were in, and a notification says eusafe is waiting where the desktop refuses; nothing comes forward that needs nothing from you. Phone: nothing built; a question in [the decisions](FOR_JIM_DECISIONS.md). ([§14.35](EUSAFE.md)) |
| A clock that hides until tapped (20 December) | Built and seen: eumeter's home › + › New widget › Hidden clock |
| A room's session time, shown or hidden (20 December) | Built and seen: the room's ⋮ › Show session time; on the computer also in the room's settings |
| euoffice on the phone: a comment's tap, the list, the drag (20 December) | Built and tested in the phone's page. Not tried on a phone |
| eubooks: settings and getting about (20 December) | Built and seen: a gear, find, bookmarks, a slider, the book being read first |
| eumusic: more than a player (20 December) | Built: each app's own buttons and widget on its tile, and playlists kept by their link. It cannot list your Spotify playlists by itself: that needs a Spotify key and internet, and eumusic has none. Not tried with Spotify |
| eumaps: colours by kind, a place just outside the map (20 December) | Built. Not tried against the real map service |
| eureferences on the phone (20 December) | Built and seen |
| euweather: Explore starts open (20 December) | Built: what you want to know, and where; the climate table of a Wikipedia article first. Not seen with real weather |
| euhome: settings and a top bar like the others (20 December) | Built, phone and computer; the phone's seen |
| eubooks slipping back a page (20 December, found, not asked) | Fixed: opening the keyboard or changing the text size moved the book back a page each time |
| eucreate, a drawing app (20 December) | A sketch to read ([EUCREATE.md](EUCREATE.md)) and eight marks to choose from ([the sheet](marks/eucreate-candidates.png)). Nothing built |
| Found while taking the pictures, not asked (20 December) | euview's PDFs and EPUBs blank on the phone; euhome's page over a blocked app hidden by the home screen; eumail's read mails almost black on black on the phone; eubrowser's "Recently visited" always empty. All fixed |
| euweather: places to the right, no new place or map on the left (5 times) | Built, phone and desktop |
| eumeter's own tabs in another app's window (6 dates) | Built, and followed there and back in the packaged apps: eumeter, euoffice, eusync and eustudio. Needs eushell/install.sh. eusafe does not: see the decisions |
| euoffice: what lies past a slide's edge: seen, scrolled to, moved (3 points) | Built on the desktop and the phone. The phone's has not been seen running |
| euoffice: the load wheel for a minute after a show | Built |
| euoffice: deleted things still on the slide | A likely cause is mended (changes off the slide were never redrawn). Not proved: I could not make it happen |
| eumusic (3 times) | First version for the phone built. Not yet tried against Spotify or YouTube |
| Dates year/month/day everywhere | Built |
| Each app's line as it opens ("know thy weather") | Built in every phone app |
| Tones by day and season that can be seen | Built on the computer in every app. euoffice's phone build has them too (2026-12-17; not yet seen on a phone). eumail on the phone too (2026-12-18): every screen's grounds, the mail itself keeps its own colours; Settings › Display › "Tones follow the day and seasons" turns it off, and eumeter's "Apply to all family apps" now reaches it. Comes with ./install-phone.sh eumail; not seen on a phone. eubrowser on the phone too (2026-12-18): Firefox's own grounds on its toolbar, home, tabs, menus and Settings (never a web page, a private tab or the OLED theme); Settings › Customize › "Tones follow the day and seasons" turns it off, and eumeter's "Apply to all family apps" reaches it. Comes with ./install-phone.sh eubrowser; not seen on a phone. |
| One Java for all the desktop apps (you agreed 27 November) | Built: 2.3 GB on disk becomes 0.4 GB, a quarter less memory. Comes with the next ./install-desktop.sh |
| euoffice on the phone as good as on the desktop (twice) | The same work is in the phone's build. Not seen running |
| euoffice: the document flashing away with grey lines, jumpy zoom, jumpy loading | Built on the desktop and the phone. Measured: no empty or grey frame, and what is under the pointer stays there. Not seen on a phone |
| euoffice: comments on the phone | Built. They loaded, but touching the marked words opened nothing; now it does, in text, sheets and slides. Not seen on a phone |
| WhatsApp on the phone through its web page (twice) | Built. Only tried on a stand-in page: it needs you to link it once (eumessages › Settings) |
| Reactions, editing, unsending, and whether a message was read | Built for Signal. Never tried with a real account: it needs you to link it. Other apps do not let another program do it |
| Telegram as a real client | Not done |
| Pictures in WhatsApp and Signal chats | Built for Signal, once linked. WhatsApp: what a notification carries, and its own page |
| Phone's message history on the desktop | Over Bluetooth once paired, and since 2026-12-19 through eusync too (the last row) |
| eubrowser: Google Docs full screen scrolling sideways | Built |
| eumail on the phone: sign in with Google | Built (2026-12-19): setup takes a sign-in code (your client ID) and then offers Google's own page. Never tried against Google; an app password works meanwhile |
| Everything through euinstaller, eutube on the TV too (19 December) | Built: eumail is one build for everyone and eutube has a release build, so both are in a release; euinstaller runs on a TV and gets eutube there; on the computer `sudo eu-apply-updates get all` puts on every app, eubrowser, eumail, eutube and eushell included. Not seen on a TV |
| eumail: foreign mails not translated, no button anywhere (18 December) | Fixed on the computer: Thunderbird 162, which eumail updated itself to, moved the part that tells a mail's language, and every mail failed silently. Every mail's right-click menu now also has "Translate this mail". Tested on a copy of 162 with made-up mail. Comes with ./install-desktop.sh eumail. If it was on the phone, say so: the phone has its own translator, untouched by this |
| eumail: no calendar, tasks, chat or address book (18 December) | Built on the computer: their side bar, its button, the today pane, their menus and keys are gone; contacts still suggest addresses. The gear's "Thunderbird's calendar, tasks, chat and address book" brings them back. Comes with ./install-desktop.sh eumail |
| eumeter: an app's tile looks different on the computer (18 December) | Built: the computer now draws a family app's tile from the phone's own mark at the phone's size, instead of each program's menu icon (a dark square of its own, at sizes that had drifted). Comes with ./install-desktop.sh eumeter |
| eumail: Gmail's other sending addresses brought in by themselves | Built on the desktop: the gear lists those your sent mail shows, one click adds one or all, each with the signature its mails carry (2026-12-18). An address you already have keeps its own: the gear offers the one found, one click takes it. Never tried on a real Gmail account. Comes with ./install-desktop.sh eumail, then close and reopen eumail |
| eumail: name suggestions (4 times) | Built on the desktop: every name an address has used finds it, the one in use first. Noreply senders come last. Phone: the people of your mails beside your contacts, built, not yet seen on a phone |
| eumail: files dragged onto a mail (many times) | Built on the desktop, 2026-12-17: from GNOME Files, eufiles, eubrowser's Downloads, another mail. Comes with ./install-desktop.sh eumail, then close and reopen eumail |
| eumail: an empty area you can arrange | Built on the desktop, 2026-12-18: close a mail (✕ or Esc) and the area stays plain, with a quiet Arrange at its corner (or hold on it, or right-click › Arrange this area). Tiles: Unread (per account, click opens the folder), Recent from people, Search, any folder. Move, resize, take off, Undo; "Suggested arrangement" makes it plain again. Kept across restarts. Comes with ./install-desktop.sh eumail, then close and reopen eumail. Phone: not built |
| eutube: home as a grid with the people you follow | Built. Phone: one page of tiles you arrange. TV: the same parts as rows you choose (hold Home, "What Home shows"). Never seen on a TV |
| eutube: phone and TV find each other with nothing to set up | Built for a TV with eutube: nothing to switch on. A TV with SmartTube itself still needs its own switch. Never tried on a real TV. Anyone on your Wi-Fi can then send a video to it, as with any TV |
| eutube: the TV screen on the computer, for an external monitor, phone as remote | Built 2026-12-17, in ./install-desktop.sh. It is YouTube's own TV page without adverts, not SmartTube's interface. Tried on a stand-in YouTube and a stand-in phone only. Close eubrowser once so it takes the new version |
| eucalendar and others on the phone: no animation, jerky, under the clock and the buttons | Built 2026-12-17: pages slide in eucalendar, eutime, eumusic, eustudio, eubooks, eusafe and eusync; eucalendar follows the finger; eucalendar and eutime keep clear of the bars. Not seen on a phone |
| eumeter: changing tabs and coming back home is jumpy and slow | Built 2026-12-17, computer and phone: home arrives in one piece, the rows in view first. On the computer it took 2 to 4 times as long as the other tabs and now takes about twice as long (made-up record). Not measured on a phone |
| eumeter: a submitted note stays on the screen | Built 2026-12-17. On the computer it really came back by itself after the submit. Now it clears and says "Submitted · kept in History", on the phone too |
| eutube: Netflix, Disney+ and other services in the same search, opened in their own app | Built 2026-12-17, phone, TV and computer. On the computer a title opens on the service's own page, on the same screen. Needs a free key ([developer steps, K1](DEVELOPER_STEPS.md#5-the-film-catalogue-key-5-minutes)) and your services ticked, once per device. Never run on a device or against the live catalogue or a real service; whether Disney+ goes straight to the title on a phone or TV, and plays on the computer, is the first thing to look at. `eutube/docs/films.md` |
| eutube: the computer as remote | Built, in eubrowser: a small TV in the address bar on a YouTube video. Tried on a stand-in TV only |
| euview: no editor of its own | It goes when euoffice is installed. Without euoffice it is still there |
| euview on the desktop: mark up a PDF, play sound and video | Built. Sound and video need VLC's engine, which ./install-desktop.sh puts on |
| euoffice: copied slide's table grows | Not done: I could not make it happen here |
| euoffice: undoing a crop | Built. Cause: a picture with round corners lost its hidden part for good on opening and saving. One already saved that way cannot get it back |
| eubooks: fewest steps from Kindle | Built 2026-12-19: every book at once (your B3 answer), off until switched on in Bring your Kindle › More › "All books at once from Kindle in a browser"; then a helper you run on your own Kindle notebook page saves one file eubooks takes in. Never run against the real Amazon page, only a stand-in. Comes with ./install-desktop.sh and ./install-phone.sh |
| eureferences inside euoffice, Word and Google Docs | Built on the desktop 2026-12-19: a References button in a text document's bar when eureferences is installed; it checks citations against the list and your library both ways, cites from the library as Zotero's live fields, restyles, and proposes corrections you accept one by one. Comes with ./install-desktop.sh euoffice eureferences. Tested with a made-up library and paper; never tried on a real manuscript. Word and Google Docs add-ons built 2026-12-19 for you to sideload (developer steps 14a to 14c: Word on the web from this computer or from Pages, Google Docs as an Apps Script test): the same Check, Cite and Style panel, the same rules compiled to JavaScript, your library as a Zotero export you choose in the panel. In Word a citation goes in as Zotero's own field where Word allows it (said plainly where it does not); Google Docs keeps no fields, so there a citation is text. Tested against stand-ins for Word and Docs; never yet in the real ones. The stores are step 14d |
| eutime: the Stopwatch metrics it made by itself, removed | Built: gone at eumeter's next start on the phone. Any that hold times go to the archive instead |
| The phone's messages on the computer through eusync, as a searchable record (17 November) | Built, phone and computer (2026-12-19, eusafe Protect P4): the phone's chats and answer-later list, sealed on the phone with a key eusafe gives eumessages (eusync and the cloud can't read them), carried by eusync and shown and searched on the computer beside what Bluetooth brings, one copy each; deletions follow. Off until switched on at both ends: phone eumessages › Settings › Computer › Carry with eusync, computer eumessages › Settings › Phone › Through eusync; then unlock eusafe once on each. Comes with ./install-phone.sh eumessages eusafe and ./install-desktop.sh eumessages eusafe. Tested here with made-up messages; not seen on a phone. Fresh security review the same day (EUSAFE_PROTECT.md §6, R1–R8): recovering eusafe with new words now moves the carry to the new key at the next unlock (no switching off and on); a backup put back on a new phone starts its carry afresh instead of stopping silently; family apps on the phone only ever talk to the real family app at its door |

eusafe's window is not a tab in other apps, and stays so (you, 22 December: the advice stood; a page could draw
the same lock and catch your passphrase).

I cannot tell from here, without your devices: eumail leaving its tab · blurred icons on the opening screens ·
how fast slides, eumaps, eumail and eufiles feel · words running over in Explore · euweather's swipe to the left
being harder than to the right (dropped 2026-12-17 until you can make it happen; seen on a later place's page, not always).

## What the next install brings

What this brings: **euinstaller** (docs/EUINSTALLER.md): it goes on first, and every phone app moves onto the
family key in place, so your phone and everyone's take the same builds and euinstaller can update both (open it once
and allow it to install apps; developer steps, 1) · the computer looks once a day for newer builds of its apps
(`sudo eu-apply-updates fetch off` stops it) · eusafe's opening line now says "secure thyself" · line breaks kept in sent mail · drafts and sent mail no longer shown as unread · Send no longer
flickers through Drafts · Ctrl+B / I / U in the composer · eufiles on the phone no longer crashes at start ·
deleted rooms keep their content and can be restored · eusafe suggesting passwords at a new-password box in
eubrowser and on the phone · eucalendar without its own notifications · the From day on
every-N-days alarms · eutube opening on Music when signed out · every phone app's opening screen dark whatever the phone's mode · eumail: the empty mail area can hold tiles you arrange (Arrange at its
corner; `./install-desktop.sh eumail`, then close and reopen eumail).

## Try after installing

- Send yourself a mail of several lines and blank lines from eumail: it arrives line for line.
- Save a draft in eumail, look at Gmail's Drafts: not bold.
- Delete a room, then Manage › Rooms › Deleted rooms › Restore.
- Open eufiles on the phone.
- In eumail, close a mail (Esc), press Arrange at the bottom right, add Unread and a folder, drag one, Done; close
  and reopen eumail: they are still there. "Suggested arrangement" makes the area plain again.
- After installing eusafe and eubrowser on the computer: unlock eusafe. It asks once, **Switch these on again?**, and lists
  what was on (filling in eubrowser, the SSH agent, the known-breach check …) and eubrowser's own program. Choose
  **Switch them on**: your logins fill as before, with nothing to do in eubrowser.
- In eubrowser, on a sign-up page: click the new-password box, change the length on the suggestion, Fill. The
  save bar shows at once; reopen the list and that password is still there; it is in eusafe under "Made, not yet
  saved". (Never seen on a real screen or phone yet: tested headless and compiled.)

## euweather: Explore for a visit, places while you type, 23 December

**You, 23 December:** "explore is very year focused … a narrower time range or across seasons … more rain focused …
a potential holiday place"; "search should provide options before needing to hit search button too"; "after leaving
a searched place the name remains in search bar area not cleared".

| What you asked | What was built |
|---|---|
| Explore for a narrower time, a visit | Under Explore's places there is **When**: Whole year (Explore as it was), A visit: dates, Next 2 weeks, the four seasons, the twelve months. For the days chosen the page says what they were like in each past year (thirty, or back to 1940 on a press): by day and by night, sun and wind, where those days sit in the year, and whether they have changed over the years. A trend is said only when the years bear it out; otherwise the line and its figures, and "no trend can be claimed" |
| More on rain | Rain has as much room as temperature: rain days out of the visit's days, how much, the share of dry days, the wettest and driest year, a bar for every year, the chance of a dry day date by date, how much a rain day brings, whether it comes in bursts (the fewest days that held half of it), the longest dry run, and rain by the time of day (one larger request, on a press) |
| The past week or two | "Lately": the last 14 days as they were, beside the same dates in thirty years ("more than 20 of the 30"). They come from the forecast service's own reading of the days gone; the page says that this is another source than the past years |
| Places before pressing Search | Every place search (Find a place, Add a place, Explore's "+ Any place", the radar's and the map's) offers places while you type, after a short pause, from three letters. Search and Enter still work; on the computer the arrow keys go through the answers. Same-named places show their district, region and country |
| The name left in the field | The field is empty again once the place you found is left, by Back, the arrow, Save, another place, a link or the page keys; while the place is open it keeps the name |

Two places can be put side by side for a visit (Compare); two sets of dates side by side is not built. Compiled for
the phone and the computer, tested on made-up histories, and the pages drawn and looked at. **Not tried**: against
the real weather service (nothing may be asked of it from here), on a phone, or in a real window on your computer.
One rule changed with it, by your ask: a place name used to leave the device only when Search was pressed; now the
letters typed so far go after each pause. Settings › What leaves this phone says so. Detail: euweather/README.md,
"Round of 2026-12-23".

Later the same day, what that round had left unchecked: the test of the emptying field was shown to fail when the
emptying is taken out, and covers Escape, Alt+Left, the mouse's back button and a phone's Back each by itself; every
drawn page was looked at (the side-by-side table's headings collided on a phone and are short now: Day, Night, Wet,
Rain, Dry); if the weather service ever answers without a column that was asked for, the page names it and leaves out
only what rests on it; the exact addresses a visit asks are listed in euweather/README.md, to compare with your first
real use (the Source fold of a visit shows them). A debug build can now be pointed at a stand-in for the emulator; a
release build holds none of that (checked in the built file). Late in the evening it was seen on the emulator
with made-up answers: places offered while typing, the visit page and its When row, typed dates, rain by the time
of day, the words with no connection, and the field empty again after leaving a found place by the back gesture.
**Still not tried**: the real weather service and a real phone.

## eusync: a change it could not see, 23 December

eusync knows a file is unchanged by its size and its time, without opening it. A file written again with the same
length in the same instant as eusync's look at it (the same thousandth of a second on the computer; the same second
or two on storage that keeps times that coarsely) looked untouched afterwards, and was never sent, not that night
either. It was found by eusafe's tests, in a hand-over; eusafe was mended where it writes, and this is the rule
itself, for every app and for your record.

- eusync now remembers when it looked. A size and time is believed only if the file's time is safely older than
  that look. If not, the file is read once more and compared; from then on it is believed without reading.
- What eusync has just brought is read once more at the next look, for the same reason.
- Nothing is sent that did not change, and a quiet check reads nothing and asks nothing, as before.
- Checked without loading: a file is compared by reading it through in small parts, never held whole in memory,
  one at a time. Your 12 MB record and a long recording cost no more memory than a note.
- The first sync after the next install checks only the small files that apps rewrite in place (settings, places),
  once: on a made-up record of your size that was 500 files and under a megabyte, done in a blink on the computer,
  and reasoned at a few seconds on a phone. Journals, recordings, pictures, books and PDFs are not read for this.
- Could you have lost a change before? Only a file whose new content had exactly the old length and was written in
  the same instant eusync looked. eumeter's record grows as it is written, so it was hardly exposed; files of a
  fixed length were (eusafe's hand-over messages, found; a setting saved as a file of the same length). The file
  on the device was never harmed: it only stayed unsent.

What that first check does not look for: a recording, picture or other large file that an old sync missed in this
way before the update. It would go the next time that file changes.

Tested with made-up files and a stand-in storage (docs/EUSYNC_SPEC.md §14). Not tried on a phone, an SD card or
your real Drive.

## The opening screen is always dark, 23 December

Your word: the screen Android shows with an app's mark before the app draws is dark, always, in every phone app,
whatever the phone's mode and whatever theme was chosen in the app. Built, family-wide:

- **One place.** The sixteen apps we build ourselves take the opening from one shared style
  (`eu-look/res`, `Theme.Eu.Opening`): the mark's own ground `#0D0A08`, light bar icons. Before, each had its own
  copy and they were not the same tone (eusafe, eutime, eumusic and euinstaller opened on `#14110E`).
- **What really changed for the eye** is four of the five apps built on others: with the phone in light mode
  eubrowser, eumail, eukeyboard (its settings) and euoffice opened on a pale screen and then turned dark. They open
  dark now, each through its layer. eutube already opened dark.
- **Seen on the emulator** (Android 17, made-up data, network off; cold starts with the phone in light and in dark
  mode, the screen read about four times a second, and once more with Android's animations ten times slower):
  eumeter, eusync, eusafe, eufiles, eutime, eumaps, euhome, euinstaller, eubrowser, eumail, eukeyboard and euoffice
  each showed `#0D0A08` with light bar icons and then the dark app. No pale picture in any run.
- **The rule is held**: `scripts/check-family-look.py` fails an app whose opening is not the shared one (kind
  `opening`; docs/FAMILY_UI.md §19), and `publish-release.sh` runs it.
- **Not done, and why.** euoffice on Android 8 to 11 still opens in the phone's mode: there the opening is the
  window's own ground, which Collabora's screens also stand on, and changing it without a phone of that age to
  look at could turn a page pale-on-dark (docs/EUOFFICE.md §24). eutube on a TV opens on SmartTube's own dark
  `#131313`, not `#0D0A08`: dark, left as it is.
- **Never tried**: a real phone, a TV (no TV emulator here either), Android older than 12, and eutube was not
  built or installed by this work, so its one line (the phone opening's ground) is only compiled.
- **Seen beside it, not from this change**: between the opening and the first screen, eutime and eumeter sometimes
  show one black picture (eutime built as before showed it in 4 of 6 starts, as now in 2 of 6). Black, not pale;
  left alone. And eubrowser's engine ended itself a few seconds after opening in 3 of 6 starts on the emulator,
  which runs the phone's engine by translation; a style cannot do that, but the old build was not run beside it.

## Our tests and your own files, 22 December

One of our tests read your record, and it should never have. Plainly:

- **What it was.** A test of eumeter on the computer (`AudioPlaybackTest`, written 27 August) checked that a
  recording made on the phone plays on the computer. To have a phone recording to check, it took the real one:
  the first `.m4a` in `~/eumeter/audio`, and it read `~/eumeter/data.json` to follow up to five recording rows to
  their files.
- **Since when.** Every run of eumeter's desktop tests on this computer since 27 August, by me and by helpers.
- **What it did with them.** It read only. The recording was decoded in memory (up to 100 frames, about two
  seconds) to see that it was not silence; the record was parsed in memory. Nothing was written, copied, printed,
  kept or sent, and nothing of yours was changed.
- **Now.** The test uses two recordings of a made-up tone, written by Android's own encoder on the emulator, and a
  made-up record in a temp folder. It checks more than before, because it no longer skips when there is nothing.
- **So that it cannot happen again.** No test can see your home folder any more, whichever test it is: the build
  gives every test a home, settings, data and socket folder of its own, and no screen, and a check that runs with
  every module fails if that is ever not so ([the rule](TESTS.md)). All of the family's tests were run again this
  way, one module at a time.

Looking for more of the same, I found and closed these. None of them wrote to your record, vault or mail:

- Two tests of eumeter on the computer recorded under half a second from the microphone each time the tests ran
  (into a temp file, deleted at once). They now run only when asked for by name.
- One test listed the windows open on your screen (program and title) into the test report on this computer.
  Asked for by name now.
- Eight of eubrowser's tests started their own copy of the browser with your home folder visible to it. By the
  code, two of them (translate) would have taken your running eubrowser's place on the family socket while they
  ran, so another app asking eubrowser for a tab then would have got no answer until eubrowser was restarted; and
  the copy read your tones setting and your saved PDF signatures. They now have a home of their own.
- eushell's test ends "euhome" by name and could have ended your running euhome. It has its own programs now.
  Not run again since: it needs the four packages built.
- One of eumaps' test runners gave Chrome no profile of its own. It has one now.
- The tests of eubooks and eureferences on the computer let the PDF library keep its list of fonts in your home
  folder (`~/.pdfbox.cache`, the file the installed apps keep there too), and every test that draws a screen kept
  the drawing library's files in `~/.skiko`. Both now land in the tests' own home.

What is not settled: eubrowser's two translate tests run in their own home now, and some of their checks fail
there (1 of 7, and 9 of 22). I could not tell whether they failed before, because the old form cannot be run
without your home in view. The other five I ran pass (new tab, filling, sending for eumessages, passkeys, logins);
the one that takes the store's pictures was not run.

## eusafe, 21 and 22 December

**You, 22 December: "All recommendations good. Undone stuff should be done."** For eusafe that settled, as
advised (detail: docs/EUSAFE.md §14.29):
- **A new phone or computer without typing the 24 words:** built on 21 December as advised: six figures typed, no
  camera, no QR code, through eusync's folder where the devices are not linked (docs/EUSAFE.md §14.24).
- **eusafe's window as a tab in other apps:** stays out.
- **Trusted people:** where the pieces are typed back, the page now says how many people are needed and how
  many are still to come ("3 of the 5 people who hold a piece are needed, each with their own. 1 piece is
  here: 2 more people to go."), and on whose phone or computer to do it (whoever holds it sees every piece, and so
  the words). Phone and computer. Never seen on a screen.
- **The terminal command** keeps asking on every call, with no quieter mode; it still only reads. **Travel**
  keeps no "take these" mark; its switch stays asked by eusafe only.
  A piece sealed to a trusted person's own eusafe, and a printed sheet per piece, stay for later.
- **Undone until now, done:** what you share with someone through a room of eusync's had been left out of the
  small 15-minute check: every check listed that room's folders. It is part of the one small request now. A
  change still goes with the next sync; a full look every 8th check or 2 hours stands behind it, as for
  everything else. eusafe itself still touches no network: the change is in eusync.
- **The hostile read of that stage** found nothing new that someone with the Drive folder, a stolen phone or a
  trusted person could do. It found one older thing: Travel left the folder of what is shared through a room.
- **You, 22 December, on that: yes, "done right rather than fast".** Built (docs/EUSAFE.md §14.30). On a device
  that shares through a room, Travel now: has eusync send what you last changed to the people you share with;
  switches sharing through a room off on that device for the trip; deletes its folder, the room's name with it;
  and has eusync forget its list of those files. The Travel page says all of this before you press. If eusync
  cannot send (no network, an older eusync, no answer) Travel stops with nothing taken off, says which it was
  and who is waiting for what, and offers "Try to send it again" and "Take them off without sending it". Nothing
  is lost either way: what was not sent is in your vault's folder and reaches the others when sharing through a
  room is on again. **Coming back:** bring the vault back as before (Keep it with eusync). eusafe's first page
  then has a row, "Sharing through a room is off on this phone: switch it on again"; one press and everything
  returns, what the others changed meanwhile included. The same row shows on a phone that is new to your vault,
  so a return on a different phone goes the same way. While you are away the page shows nothing about it: a
  reminder would say what Travel hides.
- **Found while building it, and closed:** on a phone, with "Carry with eusync" on for the backups or the vault
  kept with eusync, eusync wrote the names of your shared rooms and the rooms' locked collections into eusafe's
  folder whether or not you had said yes to sharing through a room. It no longer can: eusafe's door keeps that
  folder out until you say yes. Install eusafe and eusync together: an older eusync beside the new eusafe says
  in its history that eusafe's part of a shared room stopped.
- **You, 22 December, two answers.** Travel leaves eusync's history as it is (it still says that a sync for
  that room moved something, with file names that are only numbers, and it still lists the room). And the
  trusted people page keeps its line about on whose phone or computer to type the pieces.
- **"The left undone stuff should be closed up": done for Travel** (docs/EUSAFE.md §14.31). My last report said
  that eusync's own part of Travel was only compiled, not run. It is run now. On the computer the test starts the
  real eusafe and the real eusync parts side by side, in folders of its own (never yours), and eusafe asks eusync
  the way the installed programs do; the whole trip, every "cannot send" and the return pass. For the phone, the
  rules that decide (what eusafe's door lets through, which wish opens it, what eusync answers) were moved out of
  the Android code into plain code that phone and computer both use, and the same trip is run through them. What
  stays unrun is the thin Android layer under them: a test on a computer cannot run it.
- **It found two things, both fixed.** On a phone, if you had been removed from a shared room and had changed
  something for it, eusync said nothing was waiting, so Travel took the unsent change off without asking. It
  now tells you and asks, like every other "cannot send". On the computer, two asks from eusafe close together
  could show "not running" for a moment between them; they no longer can.
- Not tried: anything against Google Drive, a phone, any of these pages on a real screen, Travel between the
  installed eusafe and eusync in your own session.

## eusync, 22 December: the late evening of 21 December is explained

You confirmed that the phone's battery was low on 21 December between 18:00 and 19:39. That explains it without
any fault: the 15-minute check asked Android for a battery that is not low, so with a low battery and no charger
it did not run at all, and what the computer had sent waited until you pressed. That condition was taken off the
15-minute check the same evening (it is two small requests). The six-hourly check and the books still wait for a
battery that is not low. Written down in docs/EUSYNC_LATE_ARRIVAL_2026-12-21.md ("Answered") and eusync's spec §10.

## eusafe, 15 and 16 December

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

## eureferences, euweather and euview, 22 December

**You, 22 December: "All recommendations good. Undone stuff should be done."** For these three that settled:

**eureferences, the same library on your devices** (detail: docs/EUREFERENCES.md, "The same library on every device"):

| Question | Your answer, as advised | What was done |
|---|---|---|
| A device you no longer use stays in the list for good | "Forget this device" | Built, phone and computer: beside each device's name in Settings › The same library on your devices. It asks once. The device leaves the list on every device; nothing in the library changes. If it is used again it comes back by itself and says so, what it had changed and not sent comes with it, and its old library is not put over anyone's. Tested, the hostile cases too. Not seen on a phone |
| Which device first | The computer | As built: the switch says to turn it on first where the library is the right one |
| Making what is carried smaller | Not yet | Nothing built; it waits for real use to be measured |
| One bin for all devices | No, each device its own | As built |
| A note over 160 KB (a picture in it) | Stays on its device, counted on the page | As built |
| The name a computer shows in the list | The computer's own name | As built |
| A warning when a clock is far ahead | None | Nothing built |
| A note of its own shown inside its folder; national libraries for books | Wait | Nothing built |

Also checked, since it had only been tried from a test: the eureferences you install does take the switch eubrowser
gives it for books by ISBN (Open Library). Tried on the built package itself and on the slimmed one that shares the
family's Java, in an empty home with no network. Nothing needed mending. It can be run again:
`eureferences-desktop/catch-launch-test.sh`.

**euweather:** the theme choice in Settings was the last one still drawn by the app itself. It is the family's row
now (Dark, Light, As the device), and the gear has it too. What you had chosen stays. Of the recorded question (the
order of the phone's page with location off), the answer was "as built": nothing was changed.

**euview, looking only where euoffice edits:** checked now, on a test phone and on the computer, with made-up files.
Without euoffice, euview edits office files lightly as before. With it, a document, sheet or deck says "Edit in
euoffice" and nothing else edits it, and euoffice is given the very same file, to write when euview could write it.
Three things were wrong and are mended: the computer offered "Edit in euoffice" on a book and on a web page; a
sheet had no button to euoffice at all in the plain table view; and when euoffice was removed while a file was open
the button stayed and led nowhere. Not seen on your own phone. One thing I could not finish: the real euoffice
opened on the press and asked for a name, but the test phone ran out of room before the document showed.
Detail: docs/EUVIEW.md, the last part.

## The family's look, 22 December

**You, 22 December: "All recommendations good."** The twelve questions about the look, each as advised (detail:
docs/FAMILY_UI.md §10 and §21, docs/SWEEP_2026-12-20.md). They were asked in the conversation and were never in
the decisions' waiting list, so nothing leaves it.

| Question | Your answer, as advised | What was done |
|---|---|---|
| Chips have two looks (a choice is Material's chip, a state a pill drawn by hand) | Keep both | Nothing changed; written down as the rule |
| The search field had six looks | One shared field | Built: one pill-shaped field (the search sign, a quiet hint, a × to empty it) in eumeter, eufiles, euview, euweather, eumessages, eubooks, eureferences, euinstaller, euhome, eusafe, eumusic and every app's settings search, phone and computer. Not on it: eumaps (the web page has its own pill) and eutube's "Find a setting" on the phone (SmartTube's own kind of screen). Compiled and the tests run; not looked at in a window or on a phone |
| eumessages' name and word fields more rounded than every other field | The usual corner | Done |
| The em dashes, then the check as a refusal | Yes | Every em dash in words you read is gone, 941 of them and some the check had missed, each rewritten as the sentence it was. A release now refuses when the look's check finds anything |
| A note version's header; the note editor's tool row | The family's bar; the tool row stays | Done; the tool row is excused by name |
| eumeter's drawer tile corner 8 (was 6) | Keep 8 | Nothing changed |
| The tile composer and the goal builder as dialogs (28) | Keep | Nothing changed |
| eusafe's travel "Take them off" in amber, not red | Keep amber | Nothing changed |
| "Ask Crossref" filled | Yes, for the whole family: the confirm of "this leaves your computer" is a weighty press | Written into the button rules (FAMILY_UI §10) |
| A launcher that starts no Java for the other programs | Yes, one at a time, euview first | Built for euview: a file opened with euview while it runs is handed over at once. Tested by its parts; not tried on an installed euview, not timed |
| eumeter on the computer: drag things out into other programs | Yes | Built: a cabinet's file (its row in the list, its chip) and a recording (its Play button in the log) drag out as a copy. Notes on the computer hold no pictures or files of their own. Never dragged in a real window |
| eusafe's entry rows as cards (12) | Yes | As built |

The lone "—" where a cell is empty stays, as the mark for "nothing here" (your answer, 22 December).

The readable files eumeter writes into your record folder have no dash any more (your word, 22 December: close what
was left). A room's session file is headed "Lab: session" (it was "Lab — session"), with "Lab: outside sessions" and
"Lab: quick notes, all together" beside it, and "quick notes, all together" for the main one; an entry's note follows
it as ", note: slept badly" (it was two spaces, a dash, two spaces), in the session files and in a text metric's log.
The period reports had nothing but the lone "—".

- Nothing reads these files back: the phone draws them from the record at every backup, and the record is what is
  merged. Every program was searched for a reader (phone, computer, eusync, import, the tests); the only uses are by
  folder name.
- Each file is rewritten once, at the first backup after the update, and then left. A second backup writes nothing.
  Two phones on this build draw the same bytes from the same record (but for the "written by install" line of the two
  all-together files, which names the phone that wrote it, as before).
- A phone still on an older build leaves the new files alone in its ordinary backups. On one of its rare runs that
  read every file it puts its dash back, once. The new build then leaves that file as it is until what the file says
  changes, so the two never rewrite each other in turns.
- Tested on made-up files in both forms (`RecordProseTest`: both forms are one file, a real change is still a change,
  once and settled, two new builds, an old build beside a new one). Never tried on a phone: the backup itself runs
  only on Android and has no test of its own there.

## eumessages on the computer, 22 December

**You, 22 December: "Undone stuff should be done", then yes to each recommendation.** What the computer's
eumessages lacked beside the phone's is built (docs/EUMESSAGES_CLIENTS.md, "The computer caught up with the
phone"). Your answers, recorded here so they are not asked again:

| Question | Your answer | What was done |
|---|---|---|
| Should eumessages on the computer hold another program's window, as the phone holds an app? | Yes: "desktop can hold windows of other apps just like how mobile can in app specific views" | Built: a conversation opened in its own program shows that program's window inside eumessages, and Back gives it back. Needs eushell; without it the program comes forward in its own window and eumessages says so. Never tried with a real WhatsApp or Signal window |
| After a message or file is handed to its program, is that program's window held too? | Yes, kept | As built; one switch turns all holding off (Settings › Reading and sending) |
| Panes slide into each other on the computer, with Classic motion to turn it off? | Yes, kept | As built |
| A message that reaches the phone and the computer was counted twice by eumeter | Fold the two into one, in eumeter | Built: every row stays in its file, and every figure counts the message once, the same on the phone and the computer. The phone now also shows messages heard only on the computer. A computer that was asleep and hears the message much later still counts it a second time. Not tried between your real devices |
| The computer's own linked Signal device (answer, edit, take back) | Not until the phone's has run against a real account | Nothing built |
| A reaction does not raise the unread count; "Open now" raises no notification on the computer | As advised | As built |

Found and fixed on the way: a chat export's zip lost every picture that came after its text file, on the phone
too; and "read in its own program" on the computer was now and then missed when a message and the closing of its
notification fell in the same millisecond (it goes by the order heard now, not by the clock).

## Your list of 14 December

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

## History: what to look at after the round of 7 December

Kept for reference only. **Don't install from here**: the commands below are of that day. To install and move
over, follow [the route](DEVELOPER_STEPS.md#start-here-the-sitting-in-order).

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
