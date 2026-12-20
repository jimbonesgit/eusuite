# eustudio — notes

**The latest: "A first song without being shown how" (2026-12-20), below.**

Status: **first pass built** (2026-12-04, the same day Jim said to start),
**second pass 2026-12-06**: a `.deb` and its line in `install-desktop.sh`, and
the window's plainest gaps (redo; several notes at once with copy, cut, paste,
delete and moving together; velocity in the grid; listening back to a take;
export from the window; deleting a pattern or an instrument).
**Third pass 2026-12-07** (Jim, the same day: build ahead, then be
corrected): a plain click on a note chooses it; a line of notes drawn across
the grid, kept to the project's key; effects on each track and on the whole
mix; recordings on the timeline, played as themselves.
`eustudio-core` (the project format, three instruments, the engine, effects,
recordings on the timeline, hum to notes, tap to rhythm, the edits to several
notes, the command-line tools) with 92 unit tests passing;
`eustudio-desktop`, one window, with 9 off-screen tests of the real screens
passing, driven by real pointer and key events.
**Seen**: the screens drawn off screen, and (first pass) the real window
opened once on this computer on a hand-written project, where it took up two
files changed under it and said so. **Not yet tried by anyone**: hearing it
(the output line opened and ran, nothing was played through it), the
microphone, a MIDI device, the computer's keys as a piano, typing in its
fields, dragging in the real window, the system's save dialog for an export,
the installed `.deb` (it was built and looked into, never installed or
started from the menu). Everything of the second and third passes is **built
and tested off screen; never heard, never seen in the real window** (the
effects are tested as numbers: impulse responses, levels, tails; no ear has
judged how they sound).
**Mark: S6 (Jim, 2026-12-04)**, the window's icon and the launcher's.
Installed with `./install-desktop.sh eustudio`. Not the same app as
eumusic (`docs/EUMUSIC.md`), which controls what other apps play; eustudio is
for making music.

## A first song without being shown how (2026-12-20)

Jim, on both apps: "year it button doesn't work, all buttons being side scroll equal is horrible to navigate. No
undo. Super unintuitive still although better. Imagine being a naive user and wanting to put a track together - what
all do they need and where would they look to find them?" This section is how the screens are **now**; where an older
section below says otherwise, this one holds.

**"Hear it" was silent, and why.** The button sent a note's start and its end in the same instant. Both reached the
engine in one stretch of sound, where the note's loudness had not begun to rise; the engine took a note let go at
loudness nothing for one that was over, and threw it away. So every drawn sound and every recorded one was silent,
always, on both apps (a kit's drums ring on after they are let go, so those did sound). Proven by
`HearItTest.aNotePressedAndLetGoAtOnceIsHeard`, which failed on the old engine. Two repairs: the engine lets any note
played by hand sound for at least a twentieth of a second, and "Hear it" is no longer a note at all but the sound
rendered by itself and played whole (`Hearing.sound`: a drawn sound in the middle of what its track plays, a kit's
drums one after the other), with its second press as Stop. Also found and put right on the way:

- a track muted, turned down or beside a soloed one made it silent too (now it is heard whatever the mix says);
- on the computer a sound line that failed once was never tried again until the window was closed;
- on the phone nothing asked for the phone's sound (audio focus), so another app could go on over it; and with the
  media volume at zero nothing was said. Both are done now, by Play and "Hear it" alike;
- Play on a song with nothing in it ran in silence. Now it says there is nothing to hear yet, and what keeps it
  silent when something does (all muted, levels at zero, a loop round an empty part); past the last note it starts over.

**Undo and Redo** are two buttons with their words, in the same place on every page: in the bar above the phone's
pages, beside Play in the computer's bar (and Ctrl+Z, Ctrl+Shift+Z, Ctrl+Y). Every change is one step: notes, blocks,
tracks, sounds, levels, effects, speed, key, loop, names, takes. What is taken out is also said in the family's chip
with Undo. Deleting a whole song from the phone's list can be undone while its chip is there (`Library.putAside`).
What can be undone is kept while the song is open, not after it is closed.

**Undo and a helper's changes (decided).** Undo takes back **what was done here and nothing else** (`Acts.kt`: only the
values, tracks, blocks and notes the act itself changed). What a helper wrote in the files meanwhile stays; where it
wrote the very same thing, that is left as it is and the line says so. A helper's change has its own way back, "Put it
back" beside the line that says it, and that is a step of undo too. (Until now Undo stepped back over a helper's change
like any other, which could throw away work done outside.)

**Where things are.** The same five places in the same order on both, the order a song is made in:

| Place | What it is for |
|---|---|
| **Song** | Every track and its blocks; "Add a track" under them. On the computer it is always there, above the tabs |
| **Record** | Keys or pads, a tap pad (phone), the microphone; then "What was it?": a tune, a rhythm, kept as it is, or an instrument |
| **Notes** | The chosen block's notes |
| **Sound** | How the chosen track sounds, with "Hear it" at the top |
| **Mix** | Every track's level, left or right, Mute, Solo; the whole song's level; on the computer the effects |

- **Phone** (`phone/App.kt`, `Song.kt`, `Record.kt`, `Roll.kt`, `Sound.kt`, `Mix.kt`): the places are the bar at the
  foot; above it, on every page, Start, Play, Loop, the bar and speed, Undo, Redo. No row of buttons is scrolled
  sideways any more (only the song's bars and the notes' beats are). On Song the foot of the page shows what can be
  done to the one thing chosen: an empty block asks how to fill it (Hum or Tap, Play, Write); a block has Edit notes,
  Repeat, Copy, Take off, and the rest under its three dots; an empty place takes a new or copied block; a track has
  its notes, keys, sound, and its own three dots (rename, remove). Which track and which block a page works on are
  fields that open, not rows of chips. Share is in the top bar; the song's name opens name, speed and key.
- **Computer**: one bar always there (Play, Loop, Undo, Redo, Record keys, speed, key, Export, three dots, gear), the
  song under it, and tabs Record, Notes, Sound, Mix. The helper's panel and opening another song are under the three dots.
  In a narrow window the bar's words go and its icons stay.
- **Add a track** (both) asks in the words of a song: a beat, a bass, chords (each ready-made in a feel that can be
  heard first, in the song's key, the one that goes with what is there first; or empty), a tune, a sound you draw, your
  voice, a sound file. (`Grooves.add`)
- **A phone on its side**: playing and the places share one row at the foot, what can be done stands beside the tracks,
  and the record button stands beside the track's name, so that the keys and the notes have the height. (In a split
  screen of about 330 dp, little of the notes shows at once; the other pages scroll.) The piano's keys are light and
  dark the right way round in the light theme too.
- **An empty page says what it is for** and has the one button that begins it.
- **The gear**, last in the bar on both: the theme at hand, and the settings (look, microphone on the phone, keys on
  the computer, MIDI, where the songs are). The computer's theme is kept as its siblings keep theirs.

**New on the phone**: renaming a track or a block, left or right and the whole song's level, recording files brought in
through Add a track. Nothing was taken away; the phone still has no page for effects (they play, and Mix says so).

**Tested**: `HearItTest`, `ActsTest` (core); `StudioActsTest` (25 kinds of change undone and done again, in the project
and in its files; "Hear it" from the press to the sound, its Stop, and its reasons); `PhoneSceneTest`: the phone's real
screens, drawn at 360 by 780 and walked as a newcomer walks them, by their words, also with letters twice as large,
each page checked for anything beyond the sides; the same on its side (800 by 360) and in a low
split screen, in the light theme. (The phone's screens are compiled into the computer's tests with a
stand-in for what is Android's, `phone/Door.kt`.) `SceneTest` and `EditingSceneTest` walk the computer's.
**Not tested**: nothing of this has been on a phone or heard through a speaker; the audio focus, the media volume and
the microphone's question are Android's and compiled only.

## Easier to use (2026-12-17)

Jim, on both apps: "drawn sound but where's the drawing? back button always leaves the project instead of
navigating … sometimes drums sometimes melody. the keyboard record yes no should be … like a record button to start,
see it getting recorded. see the grid overall of the tracks and segments to move around and work with and copy repeat
… desktop also is a very confusing starter, we want no music experience needed."

- **Start from a feel** (`eustudio-core/Grooves.kt`, both apps): Bright and steady, Slow and warm, Laid back,
  Driving, Dark and slow. Each makes drums, a bass line and chords that fit (the progression every songbook gives
  for that feel), eight bars, and an empty "Your tune" track, chosen. Fixed recipes, not generated; ordinary notes.
  "Nothing yet" / "Start empty instead" keeps the old empty piece. Desktop: the welcome screen; phone: New piece.
- **Record is a button** (both): pressed, the piece plays from the chosen block and what is played goes into it,
  shown in red as it lands (desktop: in the note grid; phone: a strip under the button); pressed again, it stops and
  the notes are kept. Replaces the "Keep what I play" switch and the armed toggle (`Studio.recordKeys`,
  `recordedSoFar`, `NoteTake.sofar`).
- **The grid of tracks and blocks** (phone, `phone/Grid.kt`, top of Tracks): a row per track named with its kind
  (Notes, Drums, Recordings), blocks where they play with a sketch of their notes, the playhead. Tap a block to choose
  it, twice for its notes, hold and drag to move it (to another row only where the same kind of sound plays). Under
  it: Notes, Repeat, Copy, Earlier, Later, Shorter, Longer, Go round this, Take off, Delete block; on an empty place:
  Paste, New block here. Desktop's timeline gains Repeat, Copy and Paste (at the playhead, on the chosen row). Rules
  in `Arrange.kt`: Repeat moves what follows to make room; drums never land on a notes track or back.
- **Back goes back** (phone): pages in the order visited; only Tracks with nothing behind it leaves the piece; "Close
  this piece" in the menu.
- **Which track** (phone): Notes, Play and Sound start with the tracks as chips and one line saying what the chosen
  track is (a drum kit: each row one drum; notes: higher rows higher).
- **Drawn sound shows its drawing** (phone): adding one opens its drawing; a wave track's row shows its wave, a tap
  opens it to draw again.

Tested: `StartersTest` (every feel writes, reads back, sounds without clipping; the chords and bass; repeat; where
blocks may go; watching a take), the desktop scene `aFeelStartsABandBlocksRepeatAndPasteAndRecordIsWatched`. The
phone's screens are compiled only: never drawn, touched or heard. Nobody has heard the feels.

## The phone app (first pass 2026-12-09)

Jim, 2026-12-09, asked whether there should be one: "eustudio phone app of
cousre would be cool yes." Module `eustudio/`, app id `com.eumeter.eustudio`,
mark S6 (the same drawing, path for path). **Built and compiled into an APK;
never run on a phone, never heard, never touched.** Installed with
`./install-phone.sh eustudio`.

**One studio, two hosts.** The open project and everything done to it
(`Studio.kt`: the edits, undo and redo, the files written at once and read
back when they change, takes, hum and tap, export) moved out of the desktop
module into `eustudio/src/main/kotlin/com/eumeter/eustudio/studio/`, which
the desktop compiles as source. What the two do differently is
`studio/Host.kt` (`StudioHost`, `SoundOut`, `MicIn`, `MidiDoor`): on the
computer javax.sound, the settings file and the system's dialogs
(`eustudio-desktop/…/Studio.kt`, now only `DeskHost`); on the phone
AudioTrack, AudioRecord, Android's MIDI, the app's own files and the system's
file chooser (`phone/PhoneAudio.kt`, `phone/MainActivity.kt`).
`eustudio-core` is used as it is; it needed nothing changed to run on
Android.

**The screens are the phone's own** (`phone/App.kt`, `Roll.kt`, `Play.kt`),
written for fingers; none of the desktop's mouse-shaped screens is shared.

- **The shelf**: the pieces on this phone, the one changed last first. New
  piece; bring one in from a file; save one as a file; delete (asks).
- **The desk**, one piece open: undo, redo, play/stop, going round, the bar
  and beat, and five pages.
  - **Tracks**: each track with Mute, Solo, its level, and what it plays in
    order as chips (blocks, then recordings). For the chosen block: Edit
    notes, New block, Again, Earlier/Later by a bar, Go round this, Take off,
    Delete block (asks). Add a drawn-sound track or a drum kit; remove a
    track (asks).
  - **Notes**: the grid for fingers. A tap on an empty place writes a note
    one step long and sounds it; a tap on a note chooses it; hold a note and
    drag to move the chosen ones; hold a note's end and drag to change their
    length; a plain drag scrolls both ways; two fingers, or Narrower/Wider,
    change how wide a beat is. Every one of those is also a button under the
    grid (Shorter, Longer, Earlier, Later, Up, Down, Delete, Copy, Cut,
    Paste, Choose all, how hard), so nothing depends on a fine movement. The
    step (1 to 1/8 beat), the block's length in bars, the key's notes shown.
  - **Play**: a piano's keys as wide as fingers (Lower/Higher by an octave)
    or the kit's pieces as pads, several fingers at once, a slide from key to
    key. "Keep what I play" writes it into the chosen block while the piece
    plays.
  - **Record**: a **tap pad** (a rhythm from fingers on the glass, at the
    tempo the taps kept, no microphone), and the microphone: Record, Record
    along with the piece, then Listen, Hummed: to notes, Tapped: to a rhythm,
    Keep as an instrument, Onto the piece as it is, Let it go.
  - **Sound**: a drawn wave drawn with a finger (and Soft, Pure, Square,
    Saw), how it comes in and dies away, level, left/right; a kit's pieces
    (pitch, tone or noise, dying away, level); a recording's pitch and loop.
- **Out and in**: the sound as a WAV file saved where the person says, or
  shared to another app; the piece as one zip (unzipped on a computer it is
  the project's folder) and a zip brought in beside the others, never over
  one. All through the system's chooser: no storage permission.
- **A MIDI keyboard on the USB socket** (Android's own MIDI, no permission);
  Bluetooth MIDI is left out because it needs the Bluetooth permissions.

**Permissions**: `RECORD_AUDIO` only, asked by Android when the person first
taps Record, after one sentence of ours saying why; refused, everything but
recording still works, and the sentence then points at the phone's settings.
No internet. Out of sight the piece stops, a take in progress ends and the
sound line is given back.

**New rules, in the core with tests** (`PhoneRulesTest`, 9 tests):
`RollTouch` (which note a finger is on and whether its end, the note a tap
adds, lengths changed on the grid, zoom held between its ends, taps on the
glass as a rhythm) and `Library` (the shelf; a project as one zip and back,
taking only the format's own files, refusing paths that reach outside, a zip
with no project, or one too big).

**Not in this pass, said plainly**: effects (a piece's effects still play and
are kept; there is no page to change them); trimming or dragging a recording
on a timeline (it can be moved a beat at a time and taken off); a drawn
timeline (blocks are chips in order, moved by a bar); drawing a line of notes;
the drawn loudness shape and the filter of a drawn sound; renaming a track or
a block; a recording played at pitch chosen from the project's samples;
playing in the background or with the screen off; the family seam offers
nothing yet (the door answers only "hello"); eusync carrying and eusafe
backup of the phone's pieces. `EuApps.EUSTUDIO` is new (it had no entry while
it was desktop only), so eustudio now appears wherever the family's apps are
listed.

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

## What is built (first pass 2026-12-04, second 2026-12-06, third 2026-12-07)

Two modules, registered in `settings.gradle.kts`.

### `eustudio-core` (plain Kotlin, no screen, no audio device, no network)

Depends only on `eu-common` (the family's safe write). Package
`com.eumeter.eustudio`.

- **The project is a folder of plain files** (`ProjectFiles.kt`, `Model.kt`,
  `Json.kt`): `project.json` (tempo, time signature, key, master, loop,
  tracks with their effects, the arrangement, the recordings on the
  timeline), `instruments/<id>.json`, `patterns/<id>.json`, `samples/*.wav`. The file's name is the id. Reading is tolerant (a broken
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
- **The key, understood** (`Scale.kt`, third pass): the project's `key` text
  ("A minor", "F# major", "Bb dorian", "Am", "C") read as a note and one of
  fourteen scales; a text not understood is no scale and nothing is refused.
  **A drawn line as notes** (`Edits.kt`: `DrawnLine`, `NoteEdits.line`): the
  steps between two sightings of the pointer are filled in, a level stretch
  is one held note (on a kit every step is a stroke), a step where that
  pitch already sounds is left out.
- **Effects** (`Effects.kt`, third pass): a list on each track (before its
  gain and pan) and one on the whole mix (before the master gain and the
  ceiling), played in order: **filter** (low or high pass), **delay** (timed
  in seconds or in beats that follow the tempo), **reverb**, **compressor**,
  **limiter**. Each has `"on"`; switched off, or absent, the sound passes
  bit for bit as if it were not there. They live in project.json (`effects`
  on a track, `master.effects`), documented in FORMAT.md; a kind this
  version does not know is kept as written and passes the sound through.
  An echo or a room keeps sounding over an edit (its state outlives the
  score) and after the last note: the piece ends when they have died away.
  What plays live and what the export writes are the same samples, whatever
  the buffer sizes (tested through the window's own engine).
- **Recordings on the timeline** (`Model.kt` `Clip`, third pass): `clips` in
  project.json, each a WAV file of the project folder on a track, with where
  it starts (beats), from where in the file (seconds), how much of it
  (seconds) and a gain. Played as itself (mono, at its own speed whatever
  the tempo), through its track's effects, gain, pan, mute and solo, with
  short fades at every edge; in the export like everything else. A track
  may now have no instrument (a row for recordings).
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
  the window never writes over it. Undo (Ctrl+Z) takes back what was done
  here, never a helper's change, which has "Put it back" beside the line that
  says it (see "A first song", 2026-12-20); **Redo** (Ctrl+Shift+Z or Ctrl+Y, and the arrow
  beside Undo) does again what was undone, until a new act is made.
- **Timeline**: tracks as rows (mute, solo, add), patterns as blocks with
  their notes in small; drag to move (to another row too), drag the right
  edge to repeat or cut, double-click a row to place the chosen pattern,
  right-click or Delete to remove; the ruler seeks on a click and marks the
  loop on a drag. Play, stop, loop, tempo, position.
- **Notes** (the pattern grid): click an empty place to write a note (it
  sounds), drag a note to move it, drag its end for length; grid of 1/4 to
  1/32 and triplets; on a kit the rows are its pieces. **A plain click on a
  note chooses it** (third pass; until then it removed it): the note is the
  one chosen, the selection bar says what it is ("A#4 · bar 1 · 1 beat"),
  and Delete, copy, velocity and a drag act on it. **Removing** is a double
  click on the note, the right button, or Delete on what is chosen. A click
  on one of several chosen notes leaves that one alone chosen. A note just
  written is not chosen (so a run of clicks writes a run of notes).
- **Drawing a line of notes** (third pass): the pencil beside the grid
  sizes is the draw tool; while it is on, a drag across the grid lays notes
  under the pointer, one grid step at a time, beside what is already there,
  as one step of undo. **Alt held** does the same for one drag without the
  tool. A level stretch becomes one held note; on a kit each step is a
  stroke. When the project's key is understood, a chip beside the pencil
  names the scale ("A minor") and, while it is lit (it is by default), the
  line keeps to that scale's notes and their rows are lit in the grid; the
  key is typed in the **Key** field beside Tempo in the top bar. With the
  tool on, a click on a note still chooses it and a drag of a note still
  moves it: only a drag from an empty place draws (Shift or Ctrl still
  draws a band there).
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
- **Effects** (third pass): a fourth tab. On the left the chosen track's
  effects, on the right the whole mix's (with its level). "Add an effect"
  opens a list that says what each does; each effect is a card with its
  switch, arrows to play it earlier or later in the row, the bin, and its
  knobs (levels are shown as numbers and in dB; a delay is timed in seconds
  or in beats, named as note values). Every change is written at once and
  is a step of undo; a helper's change to the list is followed and said.
- **Recordings on the timeline** (third pass): a recording lies on its
  track's row as a block with its outline. Three ways in: **"A recording on
  the timeline"** among what a take can become (at the playhead, on the
  chosen track when that is one for recordings, otherwise on a new track
  "Recording"); **"Record while the piece plays"**, which starts the piece
  and the microphone together and lays the take where it was sung; and in
  the timeline's + menu **"A sound file (WAV), at the playhead…"** (the
  system's dialog; the file is copied into the project's `samples/`) beside
  **"A track for recordings"**. A drag by its middle moves it (to quarter
  beats; to another row too), a drag by either end trims it (the sound stays
  where it is in time; the file is never changed), the right button or
  Delete takes it off the timeline (the file stays in the folder), and the
  timeline's header says which is chosen with "Remove from timeline".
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
   changed; the person hears it, changes anything by hand, or puts it back.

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
  record, Effects below). Making its parts tiles of eumeter's edit grid is not begun.
- **The helper inside the window or only beside it.** Now it is only beside
  it (a terminal in the project folder). Whether eustudio should start one,
  show its words, or hand it what is selected ("make this bar busier") is
  Jim's call, and would be the first network-adjacent thing in the app.
- **Phone**: nothing built. Audio latency and MIDI are the questions there.
- **Which new ideas next**: snapping a hum to the project's key (the key is
  now understood and used by the draw tool only), choosing several blocks
  or recordings on the timeline at once, a picture of the level while
  recording.
- **Family plumbing left out on purpose in this pass**: the family socket
  and shared tabs (`eu-desk`, docs/SHARED_TABS.md), the theme and tones
  settings rows (it is always dark, following the tide), a data page.
- **Choices of the third pass, each Jim's to change.** *Notes*: a plain
  click chooses (this replaced "a click removes", the one behaviour that
  changed; Jim, FOR_JIM_DECISIONS S1); a double click (two clicks on the same
  note within 450 ms) removes; a note just written is not chosen. *Drawing*:
  a tool (the pencil) and Alt for one drag; keeping to the key is on by
  default; a level stretch is one long note; drawn notes are played at 0.8.
  *Effects*: the tab is called "Effects" and comes last; a delay's and a
  reverb's `mix` adds the echo to the full sound (it does not cross-fade
  away from it); threshold and ceiling are levels from 0 to 1, shown in dB
  too; feedback stops at 0.9 and a delay at 2 seconds; track effects come
  before the track's gain and pan, the mix's before the master gain.
  *Recordings*: placed in beats, measured in seconds (they do not stretch
  with the tempo); a file from elsewhere is copied into `samples/` under a
  lowercase name; a take lands at the playhead to the quarter beat, a file
  at the start of the playhead's bar; a new track for them is named
  "Recording"; removing one from the timeline keeps its file.
- **Left for later in what the third pass built**: recordings are played in
  mono, and a track's effects work on one channel before the pan (the mix's
  are stereo); a take recorded while the piece plays is laid exactly where
  the transport was, with nothing taken off for the delay of the sound card
  and microphone (it may sit a few hundredths late; it can be dragged), and
  without headphones the microphone hears the piece; the limiter has no
  look-ahead; a delay's time changed while it sounds jumps rather than
  glides; a recording cannot be cut in two, faded
  by hand or given its own level in the window (`gain` is in the file for a
  helper); while notes are chosen the selection bar takes the place of the
  row holding the grid sizes and the pencil, as it did before.
- **Left for later in what the second pass built**: the notes copied are
  not on the system's clipboard (they cannot be pasted into a text, or
  between two eustudio windows); a paste always lands by rule (after the
  last, or where it was copied from), never at a place pointed to; several
  blocks on the timeline cannot be chosen together; a take is listened to
  whole, with no place shown in it; export writes WAV only, the whole piece.
- **Not built**: more than one time signature or tempo in a piece;
  stretching a recording to the tempo; effects beyond the five (chorus,
  distortion, equaliser), and a knob moved over time.
