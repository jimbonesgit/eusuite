# How long the desktop apps take to start (2026-12-28)

Jim, 2026-12-28: "eufiles, eusafe, others are really really slow to load and
start. The same program in classic versions like 1password or nautilus are
basically instant." And: "on desktop going to home still takes several
seconds."

## How it is measured

`scripts/desktop-runtime/start-time.sh <out> <name>=<folder with bin/<app>>…`
starts each copy of an app on an invisible desktop of its own (an empty home
in memory, no network), on made-up things of a lived-in size: eufiles a folder
of 2,000 files, euview a picture and a PDF of 20 pages, eusafe a vault of 300
logins, eumeter a record of 12,000 entries. The desktop itself says when the
window was made, first drawn, uncovered (eu-desk keeps a new window
see-through until its first frame stands still, docs/FIRST_FRAME_2026-12.md)
and when the screen stood still. It takes the machine's whole turn
(`eu-run --alone`), several copies of one app take turns start by start, and
each start says how many processors everything else used meanwhile: a start
timed beside other work is no verdict. The vault
and the record are made by two tests that run only when asked
(`EU_PLAY_BIG=1`: SafeTrayTest `aMadeUpVaultOfThreeHundred`,
TabSpeedHarnessTest `aMadeUpRecordForThePlay`).

## What it showed

Milliseconds from the command, the middle of seven starts, the old and the new
taking turns start by start, nothing else at work (2026-12-29; "before" is main
at 6cc3ee22, as installed):

| App, on what | | window made | first picture | seen | screen still |
|---|---|---|---|---|---|
| eufiles, a folder of 2,000 | before | 877 | 1007 | 1214 | 1100 |
| | after | 738 | 897 | 1098 | 985 |
| eumeter, 12,000 entries | before | 588 | 600 | 1479 | Home begins 1457 |
| | after | 453 | 472 | 685 | Home begins 1387 |
| euview, a picture | before | 744 | 755 | 985 | 875 |
| | after | 635 | 646 | 873 | 751 |
| euview, a PDF of 20 pages | before | 801 | 814 | 1102 | 1424 |
| | after | 618 | 626 | 957 | 1249 |
| eusafe, a vault of 300, locked | before | 702 | 713 | 960 | 1382 |
| | after | 719 | 726 | 1014 | 1306 |

"Seen" is when the window loses its see-through. eusafe from Enter to the open
vault: 515 ms, to its list standing still 932 ms; unchanged. euview's and
eusafe's "after" rows are the three or four starts that ran alone (other work
came back on the machine during their turns).

The same programs beside four to seven busy processors (other builds, the same
night): eufiles 2.8 to 7.6 s, eumeter's Home 2.7 to 4 s, eusafe 4 to 6 s,
euview 1.5 to 7 s. A start costs two to five processor seconds; where the
processors are taken, it waits.

eumeter from another tab to Home is not a start and is measured by
`TabSpeedHarnessTest`: with 12,000 entries, first picture after 107 to 181 ms.

## What was mended

1. **Swing's look is set after the first window is drawn** (eu-desk
   `SwingLook`; every package starts with `-Dskiko.rendering.laf.global=false`,
   root `build.gradle.kts`). Compose loaded GTK's look for Swing on the main
   thread before making its window; only the file dialogs use it. 110 to 180 ms
   sooner in eufiles, eumeter and euview. eusafe already had that work beside
   its start (`Early`) and is unchanged. The file dialog was looked at before
   and after, at scale 1 and 2: the same.
2. **eumeter's window is seen before the whole app is laid out** (`App.kt`
   `RootContent`; eu-desk `WindowMemory.shown`). On a quiet machine the record
   was read before eu-desk uncovered the window; the whole app was then laid
   out on the window's thread and the window stayed see-through for all of it.
   Now Home is laid out once the window is uncovered: seen at 0.7 s and not
   1.5 s, Home at the same moment as before.

3. **eumeter's Home is drawn twenty times a second and not sixty**
   (2026-12-29). Three endless animations ran for as long as Home was shown:
   the Pulse button's glow, the turning of the sync icon while nothing was
   carried, and the mark of a tile being held over another in the tile
   editor. An endless animation has the whole window drawn again at every
   picture of the screen, whether or not anything shows it. The last two now
   exist only while they are seen; the glow keeps its look, moves twenty
   times a second and rests while another window is in front.

   eumeter at rest, percent of one processor (`EU_REST=10`; `EU_SOFT=1` for
   the second line):

   | | before, in front | after, in front | before, put away | after, put away |
   |---|---|---|---|---|
   | with the graphics card | 35 | 17 | 2 | 1 |
   | drawn without one | 52 | 18 | 56 | 0 |

4. **eusafe is drawn at its size on a dense screen** (2026-12-29). `Early`
   brought up the drawing library before Compose had told it to sense the
   screen's scale, which it does once, as it comes up. A window kept from
   before is reopened as large as it was on the screen, so it is small for its
   contents until it is made larger once.

Tried and left out, each measured:

- **The window uncovered at its first finished picture** (2026-12-29): asked
  every 8 ms whether it stands as it will stay (AWT's own word and the X
  server's) and uncovered 40 ms after the first picture drawn since. No jump at
  scale 1 and 2, floating and maximised, but only 72 to 118 ms sooner (eufiles
  1130 to 1043, eumeter 709 to 591, eusafe 1001 to 929, eutime 897 to 791,
  euview 885 to 797; seven starts each, alone), for some 80 lines in the code
  every window depends on. The four looks stay.
- An archive of each app's own classes on top of the family's (AppCDS): no
  gain to the first picture (eusafe, euview) nor to eumeter's Home (1506 to
  1525 ms against 1507 to 1531).
- eumeter's record read from the program's first line: Home no sooner (the
  pause before Home is the laying out, not the read), and laid out inside the
  first picture it kept the window unseen 2 s longer on a busy machine.

## What the rest is made of

- Java, the window kit and the drawing library coming up: 450 to 740 ms until
  the window is made. Shared by every app; the family's class archive already
  covers it.
- **The see-through wait: 200 to 300 ms in every app** between the first
  picture and the window being seen (`WindowMemory.whenStill`: four looks 50 ms
  apart that the window stands still, then 40 ms; 200 ms more for each
  correction of a title bar). It is the guard of docs/FIRST_FRAME_2026-12.md
  against a window seen in a wrong place first, and was left as it is. A window
  that draws its own bar (eufiles, euhome) is never corrected and could be
  uncovered at its first picture.
- eufiles: its folder's rows are drawn 150 ms after the window is made.
- eumeter: 0.6 to 0.9 s between the first page and Home: the record read, then
  Home laid out for the first time, cold. Only the tab shown is laid out, and
  Home's rows out of view already come later (`rememberArrivingRows`). Asked for
  its threads in that time, the window's thread was measuring the text of the
  tiles in view and loading classes. Sooner would take tiles drawn first without their
  words, or their text measured on another thread before the window asks.

## Not measured

Jim's own session: his record, vault and folders (never read), his graphics
card (the invisible desktop uses this computer's, but shows nothing on a real screen), a disk that has not read the
programs yet (the first start after the computer is switched on), and the
computer while it does other work.
