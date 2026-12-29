# eucreate: a sketch (2026-12-20)

Jim, 2026-12-20: *"next up: eucreate. procreate analogy but works on touch devices besides apple. For now just make a
sketch of what you envision how to start whether scratch or open source basis and logo ideas"*.

**State: a sketch. Nothing is built, no module exists.** Its mark is chosen: C1e (Jim, 2026-12-29; below).

## What it is

Drawing and painting with a finger or a pen on an Android phone, an Android tablet and a Linux touch screen. What makes
Procreate good is not its number of tools. The canvas fills the screen, two sliders sit at the thumb, the hands do the rest
(two fingers undo, pinch, turn), and the line is under the pen at once. That is what eucreate has to get right first.

## The screen

```
┌──────────────────────────────────────────────┐
│ ←  ⚙                     brush  smudge  erase  layers  ● │   one quiet bar; a tap with four fingers hides it
│                                              │
│ ┃ size                                       │   two sliders at the side of the hand not drawing
│ ┃                                            │   (left or right, a setting)
│ ┃ opacity         the picture                │
│                                              │
│                                              │
└──────────────────────────────────────────────┘
```

- **The gallery** is the first page: the pictures as tiles, the newest touched first, stacks, plus, search, gear. It is the
  family's own grid, so Arrange, sorting and the gear are where they are everywhere else.
- **The hands:** two fingers tapped is undo, three is redo, pinch moves and turns, a held finger picks the colour under it, a
  line held still at its end becomes straight (or a circle). With a pen, the finger can be set to move only.
- **The colour** ● can be dragged onto a shape to fill it.
- **On a phone** the same bar is at the foot and the sliders are shorter. A phone is where Procreate has its smaller
  sibling and where Krita does not go, so the phone is designed first and the tablet gets more room.

## Its own from day one

Every brush editable (tip, grain, spacing, what pressure, tilt and speed do), shareable as a file. The gestures, the side of
the sliders and the bar's contents are the person's. A time-lapse is kept as strokes, so it costs little. No account and no
internet, as eustudio.

## From scratch, or on something?

| | What it would give | Why not, or why |
|---|---|---|
| **Krita** (as eubrowser is Firefox) | A whole studio, its brushes, PSD files | Made for a desktop's screen. Its Android version is for tablets and Chromebooks, not phones, and is called beta [1][2]. Its own team wrote that keeping it running on Android took the time meant for a tablet interface [3]. A layer over it would be a fight with its interface, which is the very part that has to be different. |
| **Android's Ink library** (androidx.ink) | Strokes with pressure, very little delay, kept up by Google | 1.0 is out; its custom brushes with grain are still marked experimental [4]. It draws strokes, not paint: no smudging, no wet edges. Android only, so the computer would need another engine. Good for a pen-notes app, not for this. |
| **libmypaint** (MyPaint's brush engine) | Many years of natural brushes that smudge and blend, as a small C library | Already wrapped for Android by others [5]. Usable on both phone and computer. Its licence is, from memory, a permissive one (ISC): to be read before use. |
| **From scratch** | Our own canvas, shared by phone and desktop as eustudio's engine is | The canvas, layers and gestures are ours to write anyway, whatever makes the brush marks. |

**Recommended: our own app and canvas, and our own simple brushes first, with the brush engine behind one small door**, so
that libmypaint can be put in as a second kind of brush once the canvas feels right. This is how eustudio was made (own
engine, plain project files) and not how eumail was (a whole program under a layer), because here the interface *is* the
product.

## How it would be built

- `eucreate-core/` (plain Kotlin): the picture as tiles of 256 × 256, so a large canvas costs only what is painted on;
  layers with blend modes; strokes; undo as the tiles that changed. Tested without a screen.
- `eucreate/` (phone and tablet) and `eucreate-desktop/`, one set of screens compiled by both.
- **The delay** decides everything. On Android 10 and newer, the line being drawn can go straight to the screen
  (androidx.graphics, low latency) [6], and the finished stroke then joins the picture. Older phones draw the ordinary way.
- **The file** is a folder or zip of plain parts (layers as PNG, a small text file), close to OpenRaster (.ora), which Krita,
  GIMP and MyPaint open. Export: PNG, JPEG, the time-lapse. PSD later. Reading Procreate's own files: not promised.

## Steps

1. **The feel** (the one that decides whether to go on): one canvas, a pencil, an ink pen and an eraser, pinch and turn, undo
   by two fingers. Tried on a real phone with a finger and, where there is one, a pen. Nothing else until the line feels
   right under the hand.
2. Layers, colour, fill, the gallery, saving.
3. The brush editor, smudge, libmypaint's brushes if step 1 left a wish for them.
4. Straightening of lines, symmetry, reference picture, time-lapse, the desktop window.

## What I do not know

- How little delay the phones at hand can do: only step 1 tells.
- Whether a pen's tilt comes through on each of them.
- On the Linux computer, pressure of a pen may not reach a Compose window; it would then need a small native part.

## The marks

`docs/marks/eucreate-candidates.png`: one drawing tool or canvas each, solid, with the dial's dots as what it makes. C1, a
brush whose stroke is the dots, is the plainest; C6, the layers, says most
about what the app does.

**Chosen: C1e** (Jim, 2026-12-29: "yes, C1e is final for eucreate"): C1's brush with C1c's dots, on
`docs/marks/eucreate-candidates-3.png`; the drawing to use is `docs/marks/eucreate/mark-C1e.xml` (and `mark-C1e-512.png`).
It is wired into nothing yet: it takes the place of today's eustudio mark when the music app moves under eucreate.

## Sources (read 2026-12-20)

1. https://krita.org/en/posts/2020/first-krita-beta-for-android-and-chromeos-in-play-store/
2. https://krita.org/en/posts/2026/krita-5.3.1.1-released/
3. https://krita.org/en/posts/2024/2024-roadmap/
4. https://developer.android.com/jetpack/androidx/releases/ink
5. https://pub.dev/documentation/mypaint_ffi/latest/
6. https://medium.com/androiddevelopers/stylus-low-latency-d4a140a9c982
