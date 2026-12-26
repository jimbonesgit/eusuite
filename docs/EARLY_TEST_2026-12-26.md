# The early test round (2026-12-26)

For Jim. About an hour, in parts. Part 1 waits for the small release; the rest does not wait for part 1, only for part 2. Each step says what should happen. If something
else does, tell me the step's number and the words on screen. Anything that feels wrong counts too, not only faults.

**Not in this round:** eureferences (its insides were rebuilt and are being checked again; Zotero stays your library),
and the computer's eusafe opened with the phone's fingerprint.

**Nothing here is your only copy.** Keep your Kindle and Zotero as they are. If an app loses something you wrote, stop
using that app and tell me before you try again.

## 1. First, together: move the other users over

Do this with the small release of 26 December, not with the test build.

1. Each person opens **euinstaller** on their phone, then **Updates**, **Check for updates**, **Update all**. Without
   euinstaller they get it first: `https://github.com/jimbonesgit/eusuite/releases/latest/download/euinstaller.apk`.
2. **Right:** Updates has nothing left, and their apps open with everything in them.
3. An app that refuses to update: **do not uninstall it**, its data would go with it. Send me its name and the words.
4. Tell me when **everyone** is over. Only then is the old key retired.

## 2. Put the test build on your two devices (10 to 30 minutes, mostly waiting)

Before you start: make one backup in eumeter, and have eusafe's 24 words at hand. You should need neither.

1. **Computer.** It asks for your password once, at the start:

   ```
   cd ~/.cache/eu-early/measure && ./install-desktop.sh eumeter euhome eusync eufiles euview eumessages eusafe eutime euweather eubooks eucalendar eustudio euinstaller eubrowser eumail
   ```

   **Right:** one line per app at the end: "installed now", or "will update when it next closes". The old eusafe and
   eumessages may never close by themselves. If any app still waits, **restart the computer once**.
2. **Phone,** plugged in with USB debugging on, or over wireless debugging:

   ```
   cd ~/.cache/eu-early/measure && ./install-phone.sh euinstaller eumeter eusync euhome eumaps euweather euview eufiles eumessages eusafe eutime eubooks eucalendar eustudio eumusic eubrowser eumail eukeyboard
   ```

   **Right:** each app says "installed, checked on the phone".
3. If a line says **NOT**, send me that line. **Do not uninstall anything**, whatever the line suggests: the app's data
   would go with it.

Put eusafe **and** eubrowser on together: filling in works only when both are new. eutube and euoffice have not changed,
and eureferences stays as it is.

## 3. eusafe (10 minutes)

1. **Computer:** open eusafe and unlock it. **Right:** it asks once whether to switch back on what was on before. Say yes.
2. In eubrowser, go to a site you have a login for. **Right:** eusafe's suggestion is under the box, and it fills.
3. Close eusafe's window. **Right:** its icon is in the tray. Lock it there: the icon changes.
   Now quit it while it is locked, from the tray or with **Quit eusafe** in its window. **Right:** it ends without asking you to unlock.
4. **Phone:** open eusafe. **Right:** your logins are all there, and fingerprint and PIN both work.
5. Fill a login in an app on the phone. **Right:** "Unlock eusafe" is offered, under the box or in the keyboard's strip.
   An app you had let eusafe remember asks again at every fill. To end that: open the login, take off that app's line,
   fill once more and choose to remember.
6. Your Google passkey: make it again if it did not work before, then sign in with it once.
7. Select a password with your finger and copy it. **Right:** eusafe says when it will clear it.

## 4. eubooks (15 minutes)

Put this on the computer and the phone **the same day**. Nothing is lost if you don't, but until both have it, a note
you rewrite on the older one may show its earlier text beside it for a while.

These changes are meant: the hint about where to tap shows once more, a PDF opens as its pages and no longer as text,
and Kindle books that were waiting for your yes may have found their own copy.

**Try it, but don't move over yet.** A last hostile walk found rare ways a note or a removed book still goes wrong. They
are being mended for the next round. Until then:

- Keep your Kindle, its highlights and any file you export from it.
- Write a note on **one** device, sync, and only then change the same note on another.
- A book you take off may come back. If a book stands there **twice**, take neither off: the other device could lose its
  only copy. Keep your own copies of the files.
- If you take a book off and want it back: use **Add books**, or leave eubooks open for a minute before you copy the
  file in. If it goes again all the same, on the computer it is in the wastebasket; on the phone add it again from your
  own file. Its highlights, notes and place are kept.
- After bringing your Kindle, look at a few **very short** highlights. The same words marked in several places become
  one, and a short one may stand in the wrong chapter.
- At "which copy is yours?", check the title before you press. Undo there does not yet take the highlights back.

1. Open a book you had begun. **Right:** it opens on the page that holds the place you left, and your highlights are
   there. Pages break in new places on the phone, so that place may be near the foot of the page.
2. Highlight a line and write a note on it. Start a second note and press Escape or Back half way. **Right:** it is kept.
   Known: with the phone on its side and the keyboard open, **Keep** and **Cancel** can be out of sight. Back keeps the note.
3. Follow a footnote and come back. Turn some pages with the volume keys on the phone.
4. Open a PDF: highlight, remove the highlight, press **Undo**.
5. Look up a word. **Right:** it names the app it would open and asks first.
6. **Bring your Kindle**, if you have ten minutes more: follow the page. If it says Amazon's page is not what it
   expected, press the button that copies what it saw and send me that. It holds no titles.
7. Tell me how reading **feels**: page turns, text size, finding your way. That is what no test can tell me.

## 5. The keyboard (5 minutes, then a few days of ordinary typing)

1. Type a word it does not know, press the **+** in the strip, then **Undo**. **Right:** as if you had not pressed.
2. In French, type "je suis" and a space. **Right:** next words are offered.
3. After some days: **Your words**, **Keys you often miss**. Does it name a slip you know?

## 6. Smaller things (10 minutes)

1. **eutime:** start the metronome with **Lower other sound while it ticks** on, then press play in your music app.
   **Right:** the music goes quieter within about half a second.
2. **eusync, computer:** sync, then look at the tray icon. **Right:** the whole plane, not half of it.
3. **eumeter:** try to give a room the name of another. **Right:** it says which room has it.
4. **Closing, computer:** close euinstaller, eumessages and eubooks. **Right:** none of them is left running. eumessages
   stays in the tray only if you switched that on.
   Known, on the computer: if an app is already open and you start it again from the menu, its window comes forward but
   may not take the keyboard until you click in it. Nine apps do this; the next round mends it.
5. **eumeter, phone:** make one backup and read the report in Settings. If it says recordings were "left where they
   are", send me that line and change nothing.
6. **eubrowser, phone:** open it, visit two or three sites, close it and open it again. **Right:** no "eubrowser crashed".
   I can't test this one well here: the emulator can't run its engine properly.

## 7. Tell me

- the numbers of the steps that went wrong, with the words on screen
- what felt slow, unclear or in the way
- what you would miss if you had to use only this
