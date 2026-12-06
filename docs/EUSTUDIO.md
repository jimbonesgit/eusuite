# eustudio — notes

Status: **first pass built** (2026-12-04, the same day Jim said to start),
**second pass 2026-12-06**: a `.deb` and its line in `install-desktop.sh`, and
the window's plainest gaps (redo; several notes at once with copy, cut, paste,
delete and moving together; velocity in the grid; listening back to a take;
export from the window; deleting a pattern or an instrument).
`eustudio-core` (the project format, three instruments, the engine, hum to
notes, tap to rhythm, the edits to several notes, the command-line tools) with
60 unit tests passing; `eustudio-desktop`, one window, with 5 off-screen
tests of the real screens passing, driven by real pointer and key events.
**Seen**: the screens drawn off screen, and (first pass) the real window
opened once on this computer on a hand-written project, where it took up two
files changed under it and said so. **Not yet tried by anyone**: hearing it
(the output line opened and ran, nothing was played through it), the
microphone, a MIDI device, the computer's keys as a piano, typing in its
fields, dragging in the real window, the system's save dialog for an export,
the installed `.deb` (it was built and looked into, never installed or
started from the menu). Everything of the second pass is **built and tested
off screen; never heard, never seen in the real window**.
**Mark: S6 (Jim, 2026-12-04)**, the window's icon and the launcher's.
Installed with `./install-desktop.sh eustudio`. Not the same app as
eumusic (`docs/EUMUSIC.md`), which controls what other apps play; eustudio is
for making music.

## What it is (Jim, 2026-12-04)

> "music mixer, able to be really creative with nothing to start. mic and midi
> support of course needed. but want cool new ideas like with drawing
> soundwaves and such. this one probably could best benefit from claude code
> integration. the concept is quincyjonesing it - if you hear it in your head
> but cant play an instrument or use complex software can work together to get
> from head to sound. not generative ai of the music itself importantly per
> se, but as arranger and translator from idea to sounds within a navigable
> customizable editor. making and arranging components but leaving all the
> real freedom in user hands to tweak anything"

## What that fixes

- **Start from nothing.** No instrument, no samples, no knowledge of music
  software needed to make a first sound.
- **Microphone and MIDI** are required: sing, hum, tap or play something in.
- **New ways in**, such as drawing a soundwave by hand.
- **"Quincy Jonesing it."** The person hears it in their head; the program
  works with them to get from head to sound. The helper is an **arranger and
  translator**: it turns a described or hummed idea into parts, notes,
  sounds and an arrangement inside the editor.
- **Not generated music.** The helper does not produce finished audio. It
  makes and arranges components that are ordinary, editable things in the
  editor.
- **Everything stays in the person's hands.** Whatever the helper made can be
  opened and changed like anything the person made themselves.
- **A navigable, customisable editor**, in the family's shape (tiles, a
  suggested arrangement that can be changed).
- **Claude Code integration** is where the helper would most plausibly come
  from: the project is a set of plain files the helper can read and edit, and
  the editor shows the result.

## What is built (first pass 2026-12-04, second pass 2026-12-06)

Two modules, registered in `settings.gradle.kts`.

### `eustudio-core` (plain Kotlin, no screen, no audio device, no network)

Depends only on `eu-common` (the family's safe write). Package
`com.eumeter.eustudio`.

- **The project is a folder of plain files** (`ProjectFiles.kt`, `Model.kt`,
  `Json.kt`): `project.json` (tempo, time signature, key, master, loop,
  tracks, the arrangement), `instruments/<id>.json`, `patterns/<id>.json`,
  `samples/*.wav`. The file's name is the id. Reading is tolerant (a broken
  file or a value out of range is a problem with its file and field, and the
  rest still loads); unknown keys are kept and written back; every write goes
  through `SafeFile`, and only files whose text changes are written. The JSON
  reader is our own so that key order is kept and an error names its line.
  **The format is documented for a helper in `eustudio-core/FORMAT.md`**, and
  the editor lays a copy of it in every project folder.
- **Instruments** (`Sounds.kt`): a **drawn wave** (one cycle as numbers, taken
  apart into its overtones and rebuilt as eleven tables so that high notes
  carry no false tones; attack/decay/sustain/release; an optional drawn
  loudness shape; a two-pole low-pass; gain, pan), a **sampler** (a WAV played
  at pitch, start/end, loop, envelope) and a **drum kit made from nothing**
  (each piece a falling tone mixed with noise: kick, snare, clap, hats, tom).
- **Patterns, tracks, the arrangement** (patterns placed on a timeline; a
  placement longer than its pattern repeats it, a shorter one cuts it),
  per-track gain/pan/mute/solo, a master gain with a soft ceiling.
- **The engine** (`Engine.kt`): `Engine.render(buffer, frames)` is pulled by
  whoever owns the audio line; play, stop, seek, loop, position; 96 voices;
  notes start on their exact sample and never start or stop faster than a few
  milliseconds; nothing is allocated while rendering (measured in a test).
  `Render` runs the same engine offline to float PCM or a 16-bit WAV, and the
  same project always gives the same samples, whatever the buffer sizes.
- **Ways in**: **hum to notes** (`Hum.kt`: YIN pitch tracking, notes cut where
  the pitch or the voice breaks, set on a chosen grid, with what was really
  sung kept beside them as `heard`), **tap to rhythm** (`Tap.kt`: onsets in a
  recording, the tempo the person kept, a pattern), **notes played in time**
  (`NoteTake`: key down/up times in beats to notes, used for MIDI and the
  computer's keys).
- **Two hands on one project** (`Merge.three`): when the files changed while
  an edit was being made in the window, each piece (a pattern, an instrument,
  each of project.json's values) is taken from whoever changed it.
- **Edits to several notes, and taking a piece out** (`Edits.kt`, second
  pass): what a band holds, a group moved together (it stops whole at the
  pattern's edges; on a kit a row is a piece), velocity on the chosen notes,
  copy and paste (a paste leaves out what would never sound or is already
  there, and says how many), a pattern or an instrument removed with what
  cannot stay without it and the words of the question asked first, and the
  undo/redo stacks. The engine can also play a recording as itself beside
  the piece (`Engine.listen`: a take heard back), outside any render.
- **Tools without the window** (`Tool.kt`), for a helper to check its work:
  `validate`, `describe`, `render`, `new`. Built once as a jar
  (`scripts/gb :eustudio-core:toolJar`), then
  `java -jar eustudio-core/build/libs/eustudio-tool.jar validate <folder>`
  answers at once without taking a build's turn. Also
  `scripts/gb -q :eustudio-core:tool --args="describe <folder>"`.

### `eustudio-desktop` (Compose for Desktop, the family look from `eu-look`)

Installed with `./install-desktop.sh eustudio` (a `.deb` with a menu entry
"eustudio" and the mark as its icon, built like eutime's and eubooks': the
desktop entry named for the window's class, staged and installed when the
app is not running, docs/DESKTOP_UPDATES.md; the no-argument run includes
it). While developing: `scripts/gb :eustudio-desktop:run` (a folder may be
given: `--args="/path/to/project"`). Dark by default, amber accent; the
window reopens where it was left (`eu-desk` `WindowMemory`). No tray, as
eutime and eubooks have none: it is a window that is opened and closed.

- **Open or make a project**: a name and "New project" makes a folder in
  `~/Music/eustudio/`; "Open a project folder…" is the system's own dialog.
- **The files are the project**: every edit in the window is written at once
  (at the end of a drag). The folder is looked at twice a second; when files
  change the project is read again, **the transport keeps playing**, and one
  line at the foot says what changed ("Changed on disk: tempo 100 → 84;
  pattern Tune: 3 → 5 notes"). A file that cannot be read is said there
  with its line; that one piece is silent until the file is whole again, and
  the window never writes over it. Undo (Ctrl+Z) steps back over a helper's
  change like any other; **Redo** (Ctrl+Shift+Z or Ctrl+Y, and the arrow
  beside Undo) does again what was undone, until a new act is made.
- **Timeline**: tracks as rows (mute, solo, add), patterns as blocks with
  their notes in small; drag to move (to another row too), drag the right
  edge to repeat or cut, double-click a row to place the chosen pattern,
  right-click or Delete to remove; the ruler seeks on a click and marks the
  loop on a drag. Play, stop, loop, tempo, position.
- **Notes** (the pattern grid): click to write a note (it sounds), click a
  note to remove it, drag to move, drag its end for length; grid of 1/4 to
  1/32 and triplets; on a kit the rows are its pieces.
- **Several notes at once** (second pass; all of the above still works as
  it did): with Shift or Ctrl held, a click on a note adds it to the chosen
  ones or drops it, and a drag from an empty place draws a band that takes
  what it touches (with notes already chosen, it adds to them). While notes
  are chosen the pattern's row is the family's selection bar ("3 selected":
  copy, cut, paste, remove, and the cross to choose none). A chosen note
  dragged takes the others along. Ctrl+C, Ctrl+X, Ctrl+V, Delete, Ctrl+A
  (all), Escape (none). A paste goes after what was copied, so a phrase
  copied and pasted repeats in time, and each further paste follows the
  last; into another pattern it goes where it was copied from; what was cut
  goes back where it was. Notes are chosen by what they are (a note has no
  id in its file), so two notes alike in everything are chosen together.
- **Velocity** (second pass): a lane under the grid, a stem per note as high
  as it is played hard; a press or a stroke across the lane sets it for the
  notes at that place in time, or only for the chosen ones when some are
  chosen; the value is said beside it.
- **Deleting a pattern or an instrument** (second pass): the bin beside the
  pattern's name; "Delete instrument…" on the Sound tab. Each asks first and
  says what goes with it (a pattern's blocks on the timeline; an
  instrument's tracks and what is placed on them; a sampler's recording
  stays in the folder), removes the file, and the line at the foot offers
  Undo beside "Pattern Tune deleted".
- **Export** (second pass): the arrow in the top bar asks where with the
  system's own save dialog (zenity, kdialog, or Swing's), then writes the
  whole piece as a WAV file, the very render the `render` tool makes, and
  says its length and how loud it got. A piece too long for the program's
  memory is refused in words.
- **Sound**: the drawn wave (a canvas: draw one cycle with the pointer and
  hear it at once from the keys; Sine, Triangle, Ramp, Square, Soft, Smooth
  it), its envelope, filter and optional drawn loudness; a sampler's part,
  note and loop over its outline; every piece of a kit.
- **Play and record**: the computer's keys as a piano (A S D F… white, W E T
  Y U black, Z/X octaves), every MIDI input device the system offers
  (`javax.sound.midi`), "record what is played into the chosen pattern while
  the piece plays"; the microphone (`javax.sound.sampled`): a take becomes
  **notes from a hum**, **a rhythm from taps** (with the tapped tempo
  offered), or **an instrument** (a sampler tuned to the note it heard).
  Before any of those, **Listen** plays the take back as it was recorded
  (second pass); recording again stops it, so the microphone never hears it.
- **Work with a helper**: a panel with the project folder's path and the
  FORMAT.md path (both selectable, each with Copy), and one sentence: a
  helper such as Claude Code opened in that folder can read and change the
  project and the window follows. Nothing of a helper is in the program: no
  model, no key, no network code at all.

### The helper workflow, as it stands

1. The person opens a project in eustudio and a helper (Claude Code) in the
   project's folder.
2. The helper reads `FORMAT.md` there, then the files; writes or changes
   patterns, instruments, the arrangement; checks with `validate`,
   `describe` and `render`.
3. The window takes each saved file up within a second and says what
   changed; the person hears it, changes anything by hand, or undoes it.

The helper is therefore reached by the person's own means and costs what
their own helper costs; the app is complete without one.

## Decided for this first pass (the lead session's defaults; Jim may change any)

- **Desktop (Linux) first.** The core has no desktop code in it, so a phone
  app can compile the same engine later.
- **Our own small engine**, not an open-source one under a layer: the first
  ideas (a drawn cycle, hum to notes) need little, and a small engine keeps
  the project format ours and plain.
- **The project is a folder of plain, readable files**; the helper edits
  those files, there is no sketch language of our own.
- Smaller choices made on the way, as easily changed: beats are quarter
  notes everywhere; velocity and gain are plain multipliers (0 to 1, 0 to 4);
  pan is a balance (the middle plays both sides in full); the master has a
  soft ceiling above 0.8; 44100 Hz; new projects go to `~/Music/eustudio/`;
  a pattern belongs to no instrument (the track it is placed on plays it);
  when the window and the files both changed the same piece, the edit made
  by hand wins.

## To settle

Settled for now by the defaults above, and open to Jim: desktop first; the
plain-files format; our own engine; the helper reached from outside, at no
cost of ours. Still open:

- **Mark: S6 (Jim, 2026-12-04)**, chosen from the sheet
  `docs/marks/new-apps-candidates-2026-12-04.png`: the editor's roll, notes
  as bars on a grid of dots. Its source is `docs/marks/eustudio/mark-S6.xml`
  (drawn by `docs/marks/eustudio-candidates.py`); the window's icon is
  `eustudio-desktop/src/main/resources/eustudio-icon.png`, the family's
  tile, written by `python3 scripts/family_icons.py lay eustudio` and set in
  `Main.kt` as the other desktop apps set theirs. Compiled; not seen on a
  running window. The same file is the launcher's icon in the `.deb`
  (second pass). No tray: none was asked for, and its nearest siblings
  (eutime, eubooks) have none.
- **The editor as tiles** ("navigable, customisable", the grid principle):
  this pass is one fixed window (timeline above; Notes, Sound, Play and
  record below). Making its parts tiles of eumeter's edit grid is not begun.
- **The helper inside the window or only beside it.** Now it is only beside
  it (a terminal in the project folder). Whether eustudio should start one,
  show its words, or hand it what is selected ("make this bar busier") is
  Jim's call, and would be the first network-adjacent thing in the app.
- **Phone**: nothing built. Audio latency and MIDI are the questions there.
- **Which new ideas next**: drawing a melody as a line, drawing a rhythm,
  layering takes, scales (snap a hum to the project's key: the key is
  written in the project but nothing uses it yet).
- **Family plumbing left out on purpose in this pass**: the family socket
  and shared tabs (`eu-desk`, docs/SHARED_TABS.md), the theme and tones
  settings rows (it is always dark, following the tide), a data page.
- **A plain click on a note still removes it**, as in the first pass, and
  choosing needs Shift or Ctrl (a new way was put beside the old one, not
  in its place). If a plain click should choose instead (and removing be
  the right button and Delete only), that is Jim's call.
- **Left for later in what the second pass built**: the notes copied are
  not on the system's clipboard (they cannot be pasted into a text, or
  between two eustudio windows); a paste always lands by rule (after the
  last, or where it was copied from), never at a place pointed to; several
  blocks on the timeline cannot be chosen together; a take is listened to
  whole, with no place shown in it; export writes WAV only, the whole piece.
- **Not built**: effects (reverb, delay); more than one time signature or
  tempo in a piece; audio tracks (a long recording played as itself is a
  sampler note for now).
