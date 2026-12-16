# euoffice: the mouse and selection in the slide editor (pass 13, 2026-11-30)

Jim, 2026-11-30: "euoffice the cursor mouse stuff is really kinda atrocious … if we can get mouse
controls behaving were onto something finally." The target is PowerPoint's behaviour, built in
Collabora's own model (Jim: "blindly following libre when we based more on collabora can lead to
these issues").

The layer: `euoffice/layer_mouse.py` (the desktop and, since 2026-12-16, the phone; its edits of a file another list already patches
ride at the end of that list, `Tree.extra`), `euoffice/branding/branding.js` (the ribbon's fields).
Checks: `euoffice/tests/live/` (`mkmouse.py` the deck, `mouse/*.sh|mjs|py` the runs), driven by the
real Mutter pointer in the private headless GNOME at Jim's two screens.

## How Collabora's slide editor takes the mouse

- The engine draws the slide into tiles and owns the selection, the text edit and the hit test.
- Over the tiles the client keeps canvas **sections** (`CanvasSectionContainer`). For each mouse
  event the topmost section whose `isHit()` contains the point is the target; the event goes to it
  and to the sections bound to it. Over the slide that is `SelectionRectangle` (the rubber band),
  `MouseControl` (sends the mouse to the engine: a click only when the button comes up, a press only
  once it has become a drag, a hover 100 ms after the last move) and, for a chosen object,
  `ShapeHandlesSection` (the whole chosen rectangle: moves it) with one sub-section per handle
  (resize, rotate, crop, points: each sends `.uno:MoveShapeHandle` when the drag ends).
- The pointer shape is set by whichever section the mouse **entered** last, and by the engine's own
  answer (`mousepointer:`), which arrives later, for the last place MouseControl reported.
- A drag of a handle or of the chosen object is drawn by the client (a picture of the object) and
  committed at the end; a drag that starts elsewhere is the engine's own.

So most of what Jim met is routing: which section is under the press, what it does with it, and
which of two pointers wins.

## What others met (research, 2026-11-30)

Collabora's tracker (github.com/CollaboraOnline/online) and LibreOffice's Bugzilla, read for the same
families: the stale section owning the pointer (#13521, fixed upstream, in this release); a resize
preview not applied (#15893, open) and handles hidden while text is edited (#11035) — family B2; text
selection starting a shape drag (#10650) — family B; handles on one object of several (#16300, Writer,
fixed in 26.04 after our tag) — family E; the ratio rule (#12352, #14961 `doWeKeepRatio`) — family D;
the area outside the slide not drawn (#9325 open, #14734 closed as vector-only) — family L; the right
button's release running a menu entry (#15680) — family I; pasted shapes on top of the original
(tdf#97993) — family I2; crops outside the image (tdf#90869) — G2. Nothing found for the nudge undo, the
font size field or the contextual tabs switching on every click.

## Families

Each: what Jim saw, the cause in the code, PowerPoint's behaviour, the fix, its status.
(Filled from the source and the live checks; see "Status" and pass 13 in docs/ROUND_2026-11-23.md.)

### A. Which pointer wins (points 1, 2)

- **Seen**: the pointer does not change over a resize handle, the rotation knob, a crop handle or a
  line's end; what a click does "depends on where coming from".
- **Cause**: two writers of one `canvas.style.cursor`. A section sets its pointer when the mouse
  *enters* it; the engine's pointer (`mousepointer:`, `CanvasTileLayer._onMousePointerMsg`) arrives
  100 ms and a round trip later, for the last place `MouseControl` reported, and was put on the canvas
  whatever was under the mouse by then. Coming onto a handle from the text, the engine's late "text"
  replaced the handle's resize arrows; coming from empty slide, its "arrow". Pass 12 fixed the other
  direction (`onMouseEnter` clearing the engine's pointer over the document). Upstream's own fix for
  the same class (#13521: a stale `lowestPropagatedBoundSection`) is already in this release.
  The rotation knob showed the link hand (`'pointer'`).
- **PowerPoint**: the pointer always tells what a press there would do: resize arrows on handles, a
  circular arrow on the rotation knob, the move cross on an object's edge (and body, for shapes and
  pictures), the I-beam on text.
- **Fix**: the engine's pointer is shown only while the mouse is over the document itself, never over
  a handle or a selection's frame (MouseControl puts it back on its next move there); the rotation
  knob has a turning pointer (an inline SVG of ours, white-edged so it reads on any slide).

### B. One way to click a box (points 3, 4, 10)

- **Seen**: "same object can be clicked so many ways, sometimes text editable, sometimes corners
  draggable, sometimes movable"; "need to double click sometimes to enter text not other times".
- **Cause**: the chosen object's `ShapeHandlesSection` covers its whole rectangle. A press on the text
  of a box *not* chosen goes to `MouseControl` → the engine → caret at once (one click), drag selects
  text. The same press on the same box once it *is* chosen lands on the section: a drag moves the box,
  a click is held 250 ms and re-sent (so a quick second click is a double click: a word selected). And
  while the text is edited the section and all handles are switched off (`onTextCursorVisibility`),
  so the box could then be neither moved nor resized: three behaviours for one place, decided by
  state the person cannot see.
- **PowerPoint**: a text box's text is text (I-beam; a click puts the caret there, a drag selects),
  whether the box is chosen or not, edited or not; its edge is the box (move cross; drag moves it;
  click chooses the box as an object); its handles are there in both states. A picture or a shape is
  moved from anywhere on it; text inside a shape is text.
- **Fix**: the selection's section is hit only on a band along its frame (5 CSS px each side) and on
  the part of the object that holds no text (`isHit`): the text itself (the engine's text bounds,
  `innerTextRect`, which include text overflowing the frame; all of the inside for title, body and
  text frames, and while the text is edited) goes to the document as on an unchosen box. The section
  stays reachable while the text is edited, so the edge moves the box then too.

### C. The rubber band (point 10)

- **Cause**: `SelectionRectangle` drew a band on *every* drag that began on the slide and on no handle,
  also when the engine was selecting text.
- **Fix**: the band waits 120 ms for the engine's answer and is not drawn while there is a caret or a
  text selection.

### D. Ratio while resizing (point 6)

- **Cause**: `HandleScaling.keepsRatio` in the tile view: a shape kept its ratio only with Ctrl *and*
  Shift; for a picture those keys turned the kept ratio *off*; a corner followed only the pointer's x
  (dragging a corner straight down did nothing).
- **PowerPoint**: a picture's corners keep its ratio; Shift keeps it for anything; a side handle
  stretches one way.
- **Fix**: that rule, with the corner following whichever way the pointer went further.

### E. Several objects chosen (points 5, 8)

- **Cause**: the engine reports a selection of several as one rectangle and the ids of its members;
  the client drew one frame and one set of handles round them all, nothing on each.
- **PowerPoint**: each chosen object shows its own frame; a drag of a handle scales them together.
- **Found live** (Picture A, Ctrl+click Picture B): the engine sent each object's own 8 handles (16),
  the client drew only the first of each kind, so the handles sat on B alone; a drag of one was sent by
  its number in B's own list to the engine's list of all: both pictures were stretched in height only
  (A 8x4 → 8x5.38 cm, B 6x3 → 6x4.04 cm). Jim's three reports exactly.
- **Fix**: in the kit a selection of several has one frame of handles round all of it (upstream already
  does so for its vector view: `ImpIsFrameHandles`), and the engine also sends each chosen object's
  frame (`euFrames`), drawn dashed amber on each. A corner then scales every object together.

### B2. The handles while the text is edited (points 3, 8)

- **Cause**: upstream hides every handle while there is a caret (a resize sent during the engine's text
  edit is not applied: upstream #11035), so a box being typed in looks different and cannot be resized.
- **Fix**: the handles stay; a drag of one sends Esc first (the box stays chosen), then the resize.

### C2. Text that runs out of its frame (point 10)

- **Found live** (slide "Overflow": four lines in a frame for two): a press on the third or fourth line
  hit the object but not its text (the engine's text-edit area is the frame), so a drag moved the box.
- **Fix** (svx `PickAnything`, kit only): the area that enters the text is the frame and everything the
  object draws; a drag over the bottom line now selects it.

### F. Hit areas (point 7)

- **Cause**: a handle is hit only over what is drawn: 8 CSS px (pass 10), 11 device px at 133 %.
- **Fix**: every handle is caught over 18 CSS px round its middle and drawn at its own size.

### G. Lines that stay (point 14)

- **Cause**: what the last drag snapped to stayed "found" after the button came up and was drawn on
  every repaint of the selection.
- **Fix**: the alignment lines are drawn only while a drag runs.

### G2. What a handle drag shows is what it does (points 9, 14)

- **Cause**: the preview of a handle drag followed the raw pointer; the snap was looked for half a handle
  up and left of the pointer; at the end the handle was committed to the snapped line instead, up to
  10 px + half a handle from what was shown ("crops … move and adjust … post hoc"); a crop snapped to
  other objects' edges too.
- **Fix**: the snap is looked for at the pointer, the preview follows the snapped point, a crop does not
  snap. An outward crop drag gives the cut part back and then empty space (PowerPoint's way).

### G3. A click never dropped between two sections (point 2)

- **Cause**: a click whose press and release were over different sections (the edge band and the inside,
  a handle's catch area and the frame, the slide and a handle that appeared meanwhile) reached nobody.
- **Fix**: it goes to the section pressed, at the press.

### H. Undo of nudges (point 15)

- **Cause**: each arrow key press is its own "Move" (sd `FuPoor::KeyInput` → `MoveAllMarked`).
- **Fix**: a nudge whose undo would land right on top of the previous nudge of the same objects is
  merged into it (`SfxUndoManager::LeaveAndMergeListAction`); anything in between starts a new step.

### I. The menu under the pointer (point 16)

- **Cause**: the context menu opened with its first entry under the pointer; a left click that did not
  move ran it (Paste, pass 7's entry).
- **Fix**: the menu opens 3 px off the pointer, as GTK's and Windows' do.

### I2. Paste lands where the copy was (point 17)

- **Found live**: a rectangle copied at (20, 5) cm pasted at (0, 0). The desktop app's copy goes out to
  the system clipboard and comes back as a new transferable, so the engine's "own data keeps its place"
  branch (`sdview3.cxx`) is never taken and the drawing sits at its model's origin.
- **Fix** (sd `sdview2.cxx`): the engine remembers where its last copy or cut came from; a paste of
  objects that size goes there, 0.25 cm down and right where an object already sits exactly there (the
  original, still in place), as PowerPoint cascades; paste and placing are one undo step.

### J. Ribbon fields (point 18)

- **Fix** (branding.js): the first press into a value field of the ribbon, sidebar or a dialog selects
  all of it; a second press places the caret.

### K. Contextual tabs (point 19)

- **Cause**: `Notebookbar.updateTabsVisibilityForContext` clicked the tab of every new context (Table
  Design on each click in the same table, Shape on a click into a text box) and Home whenever one
  ended.
- **Fix**: the tab shown stays while it is still there; contextual tabs appear beside it; only when
  the tab shown goes away (its object no longer chosen) does Home come back.

### L. Off the slide: the pasteboard (points 11, 12) — DONE 2026-12-16

- **Cause**: the client asked only for tiles inside the slide and scrolled only over it, the server refused tiles at
  negative places, and the engine cut a change before the origin off at 0.
- **Now** (`layer_board.py`): Collabora's own layout for its vector view (the slide in the middle of an area three pages
  wide and two high, the document's origin still at the slide's corner) is used with tiles too, so nothing is offset and
  no file is written differently. Tiles at negative places are let through by the client and the server, and the engine
  tells of changes there.
- **Minus signs**: several of the client's readers of the engine's rectangles read "-4329" as 4329; mended where found.
- **A text box made by a double click** was thrown away when the click fell a few units before a grid point, off the
  slide or on it: its start was snapped and its end was not (`futext.cxx`).
- **Checked** (`tests/board/`): a box drawn left, above, right and below the slide is seen, chosen and dragged; text typed
  left and right of it stands where it was clicked and is in the saved file.
- Laid in the phone app too (2026-12-16, with the mouse, show and undo layers). Built, and the phone checks of text
  documents pass; a slide has not been worked in by touch yet.

### M. Deleted objects still on the editor (point 13) — NOT REPRODUCED, a likely cause mended

- 2026-12-16: a change off the slide was never redrawn (§L), so an object deleted there stayed on the screen. Not
  proved to be the one Jim saw.

- Not met in our decks (no video: the test machine has no encoder to make one). The likeliest class is a
  client overlay left behind (the object's SVG/video preview element), not tiles: upstream #14967 is
  that class for a text box. If Jim meets it again: which kind of object, and whether it goes after
  a zoom (a tile) or not (an overlay).

### M2. What a crop cut away comes back (point 9 again) — DONE 2026-12-16

Jim: "underneath changes so not what i cropped, and uncropping and its empty deleted cant recover".

- **Cause**: a plain picture keeps what was cropped. A picture in a shape (round corners, an oval, most pictures from
  PowerPoint's own styles) is a shape filled with a picture, and the engine had no crop for those: dragging the crop
  handle stretched the picture, the import cut the hidden part off for good and saving wrote only what was left. A turned
  picture was also drawn over again at another size. The file's own crop and turn of such a fill were not read at all.
- **Now** (`layer_crop.py`): the engine keeps the whole picture behind each cut one and where the cut lies
  (`SdrWholePicture`). The crop handles show and move the cut over the picture, which stays where it is; pulled out again,
  what was cut is back, in this session and after saving and opening; the file holds the whole picture and its crop, as
  PowerPoint writes them. Crop is in the Shape tab for such pictures.
- **Checked** (`tests/crop/`): plain, round-cornered, mirrored and turned pictures: cut, pulled back, taken past the
  edge, left and entered again, undone, saved: the file has the whole 800 x 400 picture each time.

## Status (pass 13, 2026-12-01)

| Point | Family | Status |
|---|---|---|
| 1 pointer feedback | A | fixed: engine's pointer never over a handle/frame; rotation pointer; crosshair on points. Live race test: old build showed the I-beam over a resize handle (dwell 50 ms), new keeps the resize arrows |
| 2 depends where coming from | A, G3 | fixed as far as found (pointer race, click across sections) |
| 3 one select type | B, B2 | fixed: text is text (one click caret, drag selects) chosen or not; edge moves (also while editing); handles in both states |
| 4 double click to enter text | B | fixed for the chosen box (its text no longer captured by the frame section) |
| 5 multi-select | E | fixed: frames on each, one handle frame, corner scales all proportionally |
| 6 Shift ratio | D | fixed (Shift 5x3 → 7x4.24; picture corner keeps; side stretches) |
| 7 hit boxes | F | fixed (18 CSS px catch, drawn 8) |
| 8 can't see selection | E, B2 | fixed for multi-select and text edit |
| 9 crop | G2, M2 | fixed: no post-hoc snap; outward drag restores, also for pictures in a shape (2026-12-16) |
| 10 bottom line | C, C2 | fixed: overflow is text; no rubber band over text |
| 11, 12 off the slide | L | done |
| 13 deleted still visible | M | not reproduced |
| 14 lines stay | G | fixed |
| 15 nudge undo | H | fixed (5 nudges, one Ctrl+Z) |
| 16 right/left click paste | I | fixed (menu offset + a click that did not move runs nothing) |
| 17 paste place | I2 | fixed (same slide: +0.25 cm; another slide: same place) |
| 18 font size field | J | fixed (select all on entering; typed 12 → 12) |
| 19 contextual tabs | K | fixed (Home stays in a table and in a text box; Table Design/Table offered) |
| 21 (pass 13d) click in edited text under a picture | B | fixed: the whole text area being edited is the text's (svdedxv IsTextEditHit, kit); was: the picture chosen, or the caret at the line's end within 2 cm |
