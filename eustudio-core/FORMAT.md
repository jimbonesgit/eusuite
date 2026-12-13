# An eustudio project: the files

This describes format 1. It is written for whoever edits a project by hand:
a person, or a helper such as Claude Code opened in the project's folder.

An eustudio project is a folder of plain files. Everything the editor shows
is in them, and everything in them can be changed with a text editor. While
the project is open in eustudio, the editor watches the folder: save a file
and the editor reloads it within a second, keeps playing if it was playing,
and says in one line what changed.

Nothing here is audio that was generated. A project is notes, sounds and
where they go; the sound is made from them when it plays.

## The folder

    my-song/
      project.json            tempo, time signature, tracks, the timeline
      instruments/
        soft-wave.json        one file per instrument
        kit.json
      patterns/
        tune.json             one file per pattern (a few bars of notes)
        beat.json
      samples/
        hum.wav               recordings, as ordinary WAV files: what a sampler
                              plays, and what lies on the timeline as itself
      FORMAT.md               a copy of this page, laid here by the editor

- **An instrument's or pattern's id is its file name** without `.json`.
  `patterns/tune.json` is the pattern `tune`. Ids are lowercase letters,
  digits, `-` and `_` (at most 64 characters, not starting with `-` or `_`).
  To rename the id, rename the file and change every place that names it.
  The `"name"` inside a file is for people and can be anything.
- To add an instrument or pattern, add a file. To remove one, delete its file
  and remove what names it from `project.json`.
- Files are JSON: UTF-8, no comments, no comma after the last item.
- **Keys this version does not know are kept.** You may add keys of your own
  (`"why": "the hook comes back here"`) to any object: the editor writes them
  back untouched. `validate` lists them as notes, so a misspelt key is
  noticed.
- The editor writes a file only when its contents change, and lays its own
  values out in a fixed order. It never reorders or removes your keys.
- Do not leave half-written files where the editor can see them for long: it
  is tolerant (a file that cannot be read is skipped and said, the rest still
  loads), but that part will be silent until the file is whole again.

## Units, everywhere

| Thing | Unit |
|---|---|
| Time in the music | **beats**: one beat is a quarter note, whatever the time signature. At tempo 120 a beat is half a second. |
| Pitch | **MIDI note numbers**, whole: 60 is middle C (C4), 69 is the A above it (A4, 440 Hz), 12 to an octave. C2 = 36, C3 = 48, C5 = 72. |
| Velocity (how hard a note is played) | 0 to 1. It scales the note's loudness directly: 0.5 is half as loud as 1. |
| Gain | A multiplier: 1 leaves the level as it is, 0.5 is half (6 dB quieter), 0 is silent. Up to 4. |
| Pan | -1 is left, 0 the middle, 1 right. In the middle a sound plays in both sides in full; towards one side the other is turned down. |
| Time inside a sound (envelopes, recordings) | **seconds**. |
| Frequency | Hz. |

## project.json

```json
{
  "format": 1,
  "name": "First idea",
  "tempo": 100,
  "timeSignature": [4, 4],
  "key": "A minor",
  "master": { "gain": 0.8 },
  "loop": { "from": 0, "to": 16 },
  "tracks": [
    { "id": "melody", "name": "Melody", "instrument": "soft-wave", "gain": 1, "pan": 0, "mute": false, "solo": false },
    { "id": "drums", "name": "Drums", "instrument": "kit", "gain": 1, "pan": 0, "mute": false, "solo": false }
  ],
  "arrangement": [
    { "track": "melody", "pattern": "tune", "at": 0, "length": 16 },
    { "track": "drums", "pattern": "beat", "at": 0, "length": 16 }
  ]
}
```

| Key | Needed | Meaning |
|---|---|---|
| `format` | no (1) | The format's number. This page is 1. |
| `name` | no | The project's name, for people. |
| `tempo` | **yes** | Beats (quarter notes) a minute, 20 to 400. |
| `timeSignature` | no (`[4, 4]`) | `[beats in a bar, the beat's unit]`: `[3, 4]`, `[6, 8]`. The first is 1 to 32, the second 1, 2, 4, 8 or 16. It decides how long a bar is (in 6/8 a bar is 3 quarter-note beats) and nothing else: times are always in quarter-note beats. |
| `key` | no | A text for people and helpers ("D minor"). Nothing plays differently for it. When it names a note and a scale (`"A minor"`, `"F# major"`, `"Bb dorian"`, `"C"` alone for C major, `"Am"`; the scales known are major, minor, harmonic minor, melodic minor, dorian, phrygian, lydian, mixolydian, locrian, major pentatonic, minor pentatonic, blues, whole tone, chromatic), the editor's draw tool can keep a drawn line of notes to it. Any other text is kept and simply not used for that. |
| `master.gain` | no (0.8) | The level of everything together. Above the master sits a soft ceiling: samples up to 0.8 pass untouched, louder ones are rounded off smoothly and never pass 1. If `render` says the piece is loud, turn something down. |
| `master.effects` | no (none) | What the whole mix passes through, in order, before `master.gain` and the ceiling. See "Effects" below. |
| `loop` | no | `{ "from": beats, "to": beats }`: the part that goes round when looping is on in the editor. Without it, looping goes round the whole piece to the end of its last bar. |
| `tracks` | **yes** | The rows of the timeline, top to bottom. |
| `arrangement` | no | The patterns placed on the timeline. |
| `clips` | no (none) | The recordings placed on the timeline, played as themselves. See "Recordings on the timeline" below. |

A **track**:

| Key | Needed | Meaning |
|---|---|---|
| `id` | **yes** | Its id, unlike any other track's. |
| `name` | no (the id) | For people. |
| `instrument` | no | The id of the instrument that plays it (`instruments/<id>.json`). Several tracks may share one instrument. A track written without it (or with `""`) has no instrument: it is a row for recordings (`clips`), and patterns placed on it are silent. |
| `gain` | no (1) | 0 to 4. |
| `pan` | no (0) | -1 to 1. Added to its instrument's pan. |
| `mute` | no (false) | Silent. |
| `solo` | no (false) | When any track is solo, only the solo tracks sound. |
| `effects` | no (none) | What this track's sound passes through, in order, before its `gain` and `pan`. See "Effects" below. |

A **placement** in `arrangement` puts a pattern on a track's row:

| Key | Needed | Meaning |
|---|---|---|
| `track` | **yes** | A track's id. |
| `pattern` | **yes** | A pattern's id (`patterns/<id>.json`). |
| `at` | **yes** | Where it starts, in beats from the start of the piece. Bar 3 of a 4/4 piece starts at beat 8. |
| `length` | no (the pattern's length) | How long it plays, in beats. Longer than the pattern: the pattern repeats to fill it. Shorter: it is cut, and a note still sounding is let go there. |

The same pattern may be placed many times, on any tracks. Placements on one
track may overlap; both play. The piece ends where the last placement or
recording ends (and after that, when its effects have died away).

## Recordings on the timeline

A WAV file in the project folder can lie on a track's row and be played as
itself, beside the notes: a sung line, a guitar, anything recorded.

```json
"tracks": [
  { "id": "voice", "name": "Voice", "gain": 1, "pan": 0, "mute": false, "solo": false }
],
"clips": [
  { "track": "voice", "file": "samples/take-1.wav", "at": 8, "start": 0.5, "length": 6.2, "gain": 1 }
]
```

| Key | Needed | Meaning |
|---|---|---|
| `track` | **yes** | A track's id. Any track may carry recordings, one with an instrument too; the editor puts them on tracks without one. |
| `file` | **yes** | A WAV file inside the project folder, by its path from there (`samples/take-1.wav`). It must exist and be readable. |
| `at` | **yes** | Where it starts on the timeline, in **beats** from the start of the piece. |
| `start` | no (0) | Where in the file it begins, in **seconds**. |
| `length` | no (the rest of the file) | How much of the file plays, in **seconds**; never more than is left after `start`. |
| `gain` | no (1) | 0 to 4, on top of its track's. |

- The file is never changed by moving or trimming: `start` and `length` say
  which part of it is heard. To trim, change those two; to move, change `at`.
- A recording is **sound, not notes**: it plays at its own speed whatever the
  tempo, so when the tempo changes it still starts on its beat but ends at
  another one. Its place is in beats, its measure in seconds, for that reason.
- It is played in mono (a stereo file's two sides are mixed), at the file's
  own rate brought to the engine's; it passes through its track's `effects`,
  `gain`, `pan`, `mute` and `solo` like the track's notes.
- Each end is faded over 256 samples (6 ms), as is the start of play in the
  middle of one, so nothing clicks. Recordings on one track may overlap; both
  play.
- `clips` is written only when there is one. The editor writes them in the
  order of their tracks, then of `at`.

## Effects

A track and the master may each have `"effects"`: a list, and the sound goes
through it from the first to the last. A track's effects work on that
track's sound alone (one channel, before the track's gain and pan); the
master's work on everything together (both channels), before `master.gain`.
Every kind may stand in either list, any number of times.

```json
"tracks": [
  { "id": "melody", "name": "Melody", "instrument": "soft-wave", "gain": 1, "pan": 0, "mute": false, "solo": false,
    "effects": [
      { "type": "filter", "on": true, "mode": "lowpass", "cutoff": 2400, "resonance": 0.2 },
      { "type": "delay", "on": true, "time": 0.3, "beats": 0.75, "feedback": 0.35, "mix": 0.3 },
      { "type": "reverb", "on": true, "size": 0.5, "damp": 0.5, "mix": 0.25 }
    ] }
],
"master": {
  "gain": 0.8,
  "effects": [
    { "type": "compressor", "on": true, "threshold": 0.25, "ratio": 4, "attack": 0.01, "release": 0.15, "gain": 1 },
    { "type": "limiter", "on": true, "ceiling": 0.9, "release": 0.1 }
  ]
}
```

Every effect has:

| Key | Needed | Meaning |
|---|---|---|
| `type` | **yes** | `"filter"`, `"delay"`, `"reverb"`, `"compressor"` or `"limiter"`. One of a kind this version does not know is said as a problem, not played, and written back as it was. |
| `on` | no (true) | false: it stays in the list and is passed by. The sound is then exactly what it would be without it, sample for sample. |

`"type": "filter"`: keeps one side of the sound.

| Key | Needed | Meaning |
|---|---|---|
| `mode` | no (`"lowpass"`) | `"lowpass"` keeps what is below the cutoff (duller, rounder); `"highpass"` keeps what is above it (thinner). |
| `cutoff` | **yes** | Hz, 20 to 20000. At the cutoff itself the sound is 3 dB down; beyond it, 12 dB quieter for every octave. |
| `resonance` | no (0) | 0 to 1, a peak at the cutoff (0 none). |

`"type": "delay"`: echoes. The sound itself passes untouched; the echoes are added to it.

| Key | Needed | Meaning |
|---|---|---|
| `time` | no (0.3) | Seconds between echoes, 0.001 to 2. |
| `beats` | no | When written, the time between echoes in beats instead (0.01 to 16; 0.5 is an eighth note, 0.75 a dotted eighth), following the tempo, and `time` is not used. Never longer than 2 seconds. |
| `feedback` | no (0.35) | How loud each echo is beside the one before it, 0 to 0.9. 0 is one echo only. |
| `mix` | no (0.3) | How loud the first echo is beside the sound itself, 0 to 1. |

`"type": "reverb"`: a room. The sound itself passes untouched; the room is added to it.

| Key | Needed | Meaning |
|---|---|---|
| `size` | no (0.5) | 0 to 1: how long the room rings, from well under a second to more than ten. |
| `damp` | no (0.5) | 0 to 1: how quickly the ringing loses its brightness (1: a soft, curtained room). |
| `mix` | no (0.25) | How loud the room is beside the sound itself, 0 to 1. |

`"type": "compressor"`: evens loud and quiet out.

| Key | Needed | Meaning |
|---|---|---|
| `threshold` | no (0.25) | A level, 0.001 to 1 (0.25 is 12 dB under full). What is quieter passes untouched. |
| `ratio` | no (4) | 1 to 20. Above the threshold the loudness rises this many times more slowly, counted in decibels: at 4, a sound 12 dB over the threshold comes out 3 dB over it. 1 does nothing. |
| `attack` | no (0.01) | Seconds until it takes hold, 0.0001 to 1. Longer lets the start of each note through. |
| `release` | no (0.15) | Seconds until it lets go, 0.001 to 5. |
| `gain` | no (1) | A multiplier applied afterwards, 0 to 4, to make up for what was taken. |

`"type": "limiter"`: a ceiling.

| Key | Needed | Meaning |
|---|---|---|
| `ceiling` | no (0.9) | A level, 0.01 to 1. No sample leaves louder than this: one that would is turned down on the spot (there is no look-ahead, so nothing is delayed). What is quieter passes untouched. |
| `release` | no (0.1) | Seconds until it has let up again, 0.001 to 5. |

Echoes and rooms go on after the last note: `render` writes the piece until
they have died away (to 100 dB under full), so a piece with a long room is
longer than its timeline. A muted track's echoes are muted with it. What
plays in the editor and what `render` writes are the same samples.

## patterns/<id>.json

```json
{
  "name": "Tune",
  "length": 8,
  "notes": [
    { "start": 0, "length": 1, "pitch": 57, "velocity": 0.8 },
    { "start": 1, "length": 1, "pitch": 60, "velocity": 0.7 },
    { "start": 2, "length": 1.5, "pitch": 64, "velocity": 0.9 },
    { "start": 3.5, "length": 0.5, "pitch": 62, "velocity": 0.6 },
    { "start": 4, "length": 4, "pitch": 60, "velocity": 0.8 }
  ]
}
```

| Key | Needed | Meaning |
|---|---|---|
| `name` | no (the id) | For people. |
| `length` | **yes** | In beats, at least 0.25. Two bars of 4/4 is 8. |
| `notes` | **yes** | Any number, in any order; notes may overlap (chords). |
| `heard` | no | What was really sung or tapped, when the pattern was made from a recording: `{ "start", "length", "pitch" }` in beats and (fractional) MIDI pitch, before the grid. Kept for reference; never played. |

A **note**:

| Key | Needed | Meaning |
|---|---|---|
| `start` | **yes** | Beats from the pattern's start. Must be less than the pattern's `length` or it never plays. |
| `length` | **yes** | Beats, more than 0. A note may ring past the pattern's end. Drum pieces ignore it: a stroke rings out. |
| `pitch` | **yes** | 0 to 127, whole. On a drum track, the pitch chooses the piece (36 the kick, and so on: see the kit's file). |
| `velocity` | no (0.8) | 0 to 1. |

A pattern does not belong to an instrument: it is played by the instrument of
whichever track it is placed on.

## instruments/<id>.json

Every instrument has `type`, and these:

| Key | Needed | Meaning |
|---|---|---|
| `type` | **yes** | `"wave"`, `"sampler"` or `"drums"`. |
| `name` | no (the id) | For people. |
| `gain` | no (0.5) | 0 to 4. Half by default, so that a few instruments together stay under the master's ceiling. |
| `pan` | no (0) | -1 to 1. |

### `"type": "wave"`: a drawn wave

One cycle of a waveform, drawn by hand in the editor or written as numbers,
played over and over at the note's pitch.

```json
{
  "type": "wave",
  "name": "Soft wave",
  "gain": 0.5,
  "pan": 0,
  "envelope": { "attack": 0.01, "decay": 0.1, "sustain": 0.7, "release": 0.15 },
  "filter": { "cutoff": 2400, "resonance": 0.2 },
  "drawnEnvelope": { "seconds": 2, "points": [1, 0.6, 0.4, 0.3, 0.25] },
  "wave": [0, 0.38, 0.71, 0.92, 1, 0.92, 0.71, 0.38, 0, -0.38, -0.71, -0.92, -1, -0.92, -0.71, -0.38]
}
```

| Key | Needed | Meaning |
|---|---|---|
| `wave` | **yes** | The cycle: 4 to 8192 numbers, each -1 to 1, evenly spread over one cycle. How many there are does not change the pitch, only how finely the shape is drawn (the editor draws 128). The shape is the tone: a sine is pure, a ramp (`-1` rising to `1`) is bright and buzzy, a square (half `0.8`, half `-0.8`) is hollow, and anything in between is yours. Corners and jumps make it brighter. High notes are played with fewer overtones automatically, so that none fold back as false tones. Its average is ignored (a wave drawn off-centre sounds the same). |
| `envelope` | no | How each note's loudness moves. `attack`: seconds to rise from nothing to full (never quicker than 0.002). `decay`: seconds to fall from full to the sustain. `sustain`: the level held while the note lasts, 0 to 1 (0: the note dies by itself after the decay, like a pluck). `release`: seconds to die away after the note ends (never quicker than 0.005). Defaults as in the example. |
| `filter` | no (none) | A low-pass filter. `cutoff`: Hz, 20 to 20000; overtones above it are turned down (lower = duller, rounder). `resonance`: 0 to 1, a peak at the cutoff (0 none). |
| `drawnEnvelope` | no (none) | A loudness shape drawn by hand, multiplied with the envelope. `points`: numbers 0 to 1, spread evenly over `seconds` from the note's start; after that the last point is held. |

### `"type": "sampler"`: a recording played at pitch

```json
{
  "type": "sampler",
  "name": "My hum",
  "gain": 0.5,
  "pan": 0,
  "sample": "samples/hum.wav",
  "rootPitch": 60,
  "start": 0.12,
  "end": 1.4,
  "loop": false,
  "envelope": { "attack": 0.003, "decay": 0, "sustain": 1, "release": 0.05 }
}
```

| Key | Needed | Meaning |
|---|---|---|
| `sample` | **yes** | The WAV file, as a path inside the project folder. PCM of 8, 16, 24 or 32 bits or 32-bit float, any sample rate; stereo is mixed to one channel. |
| `rootPitch` | no (60) | The note at which the recording sounds exactly as recorded. Other notes play it faster (higher, shorter) or slower (lower, longer). For a recording that is not a pitched sound, leave it and write notes at this pitch. |
| `start`, `end` | no (the whole file) | The part to play, in seconds of the recording. |
| `loop` | no (false) | true: while the note is held the part between `start` and `end` goes round. false: it plays once and stops at `end`, even if the note is longer. |
| `envelope` | no | As for a wave. The default is the recording as it is, with a short fade when the note ends. |

### `"type": "drums"`: a kit made from nothing

Each piece is synthesised: a tone that falls in pitch, mixed with noise, both
dying away. A kick is nearly all tone, a hat all noise, a snare both. A note
whose pitch has no piece is silent.

```json
{
  "type": "drums",
  "name": "Kit",
  "gain": 0.5,
  "pan": 0,
  "pieces": [
    { "pitch": 36, "name": "Kick", "tune": 50, "sweep": 3, "noise": 0.02, "colour": 1000, "decay": 0.35, "gain": 1 },
    { "pitch": 38, "name": "Snare", "tune": 180, "sweep": 0.5, "noise": 0.7, "colour": 1500, "decay": 0.2, "gain": 0.8 },
    { "pitch": 39, "name": "Clap", "tune": 400, "sweep": 0, "noise": 1, "colour": 900, "decay": 0.12, "gain": 0.7 },
    { "pitch": 42, "name": "Closed hat", "tune": 400, "sweep": 0, "noise": 1, "colour": 7000, "decay": 0.05, "gain": 0.5 },
    { "pitch": 45, "name": "Tom", "tune": 110, "sweep": 1, "noise": 0.05, "colour": 1000, "decay": 0.3, "gain": 0.8 },
    { "pitch": 46, "name": "Open hat", "tune": 400, "sweep": 0, "noise": 1, "colour": 6000, "decay": 0.3, "gain": 0.45 }
  ]
}
```

A **piece**:

| Key | Needed | Meaning |
|---|---|---|
| `pitch` | **yes** | The note that plays it, 0 to 127; one piece per pitch. |
| `name` | no | For people; the editor's note grid labels its row with it. |
| `tune` | no (60) | The tone's resting pitch in Hz, 20 to 12000. |
| `sweep` | no (0) | How far above `tune` the tone starts, as a multiple: 3 means it starts at four times `tune` and falls to it within a few hundredths of a second (the thump of a kick). 0 to 16. |
| `noise` | no (0) | 0 all tone, 1 all noise. |
| `colour` | no (1000) | The noise keeps what is above this, in Hz: high is thin and bright (a hat), low is full (a snare's body). 20 to 16000. |
| `decay` | no (0.3) | Seconds until the piece has died away, 0.005 to 10. |
| `gain` | no (1) | 0 to 4. |

## A whole small project

`project.json`

```json
{
  "format": 1,
  "name": "Walk home",
  "tempo": 92,
  "timeSignature": [4, 4],
  "key": "A minor",
  "master": { "gain": 0.7 },
  "tracks": [
    { "id": "melody", "name": "Melody", "instrument": "soft-wave", "gain": 1, "pan": 0.15, "mute": false, "solo": false },
    { "id": "bass", "name": "Bass", "instrument": "soft-wave", "gain": 0.9, "pan": -0.1, "mute": false, "solo": false },
    { "id": "drums", "name": "Drums", "instrument": "kit", "gain": 0.9, "pan": 0, "mute": false, "solo": false }
  ],
  "arrangement": [
    { "track": "melody", "pattern": "tune", "at": 8, "length": 8 },
    { "track": "bass", "pattern": "bass-line", "at": 0, "length": 16 },
    { "track": "drums", "pattern": "beat", "at": 0, "length": 16 }
  ]
}
```

Here the bass and drums play from the start for four bars (their one-bar and
two-bar patterns repeating), and the melody comes in at bar 3.

`patterns/beat.json` (one bar: kick on 1 and 3, snare on 2 and 4, hats between)

```json
{
  "name": "Beat",
  "length": 4,
  "notes": [
    { "start": 0, "length": 0.25, "pitch": 36, "velocity": 0.9 },
    { "start": 0.5, "length": 0.25, "pitch": 42, "velocity": 0.5 },
    { "start": 1, "length": 0.25, "pitch": 38, "velocity": 0.8 },
    { "start": 1.5, "length": 0.25, "pitch": 42, "velocity": 0.5 },
    { "start": 2, "length": 0.25, "pitch": 36, "velocity": 0.9 },
    { "start": 2.5, "length": 0.25, "pitch": 42, "velocity": 0.5 },
    { "start": 3, "length": 0.25, "pitch": 38, "velocity": 0.8 },
    { "start": 3.5, "length": 0.25, "pitch": 46, "velocity": 0.4 }
  ]
}
```

`patterns/bass-line.json` (two bars)

```json
{
  "name": "Bass line",
  "length": 8,
  "notes": [
    { "start": 0, "length": 1.5, "pitch": 45, "velocity": 0.9 },
    { "start": 2, "length": 1.5, "pitch": 45, "velocity": 0.8 },
    { "start": 4, "length": 1.5, "pitch": 41, "velocity": 0.9 },
    { "start": 6, "length": 1, "pitch": 43, "velocity": 0.8 },
    { "start": 7, "length": 1, "pitch": 40, "velocity": 0.7 }
  ]
}
```

`patterns/tune.json` is the pattern shown earlier; `instruments/soft-wave.json`
and `instruments/kit.json` are the examples above.

## Checking your work without the window

Three small tools read a project folder and answer in plain text. From the
eustudio source tree (the `measure` repository), build them once:

    scripts/gb :eustudio-core:toolJar

and then, as often as you like (nothing is built, the answer is immediate):

    java -jar eustudio-core/build/libs/eustudio-tool.jar validate <project folder>
    java -jar eustudio-core/build/libs/eustudio-tool.jar describe <project folder>
    java -jar eustudio-core/build/libs/eustudio-tool.jar render <project folder> <out.wav>
    java -jar eustudio-core/build/libs/eustudio-tool.jar new <project folder> [name]

- **validate** lists every problem as `file: field: what is wrong`, for
  example `project.json: tracks[1].instrument: there is no
  instruments/bas.json (there are: kit, soft-wave)`, and ends with `ok` or the
  number of problems. Unknown keys are listed as `note:` lines and are not
  problems. It exits 0 when nothing is wrong, 1 otherwise.
- **describe** says the project back in plain words: tempo, length, each
  track with its instrument, its effects and what is placed where (by bar),
  each pattern with its notes. Read it to check that the files say what you
  meant.
- **render** writes the whole piece as a 16-bit stereo WAV at 44100 Hz and
  says how long it is and how loud its loudest sample was. The same project
  always renders the same samples.
- **new** lays a starting project (a soft wave, a kit, two empty patterns) in
  a new or empty folder.

## Working alongside the person

- The person may be editing in eustudio while you edit files. Every edit they
  make is written to these files at once, so read a file again just before
  you change it, and change only what you mean to.
- Prefer small files changed whole (a pattern, an instrument) over rewriting
  `project.json` when the timeline is not what you are changing.
- Give things names a person will recognise in the editor ("Chorus tune",
  not "pattern-7").
- Everything you make is theirs to change: write notes and settings, as a
  player and an arranger would, and leave the choices visible in the files.
