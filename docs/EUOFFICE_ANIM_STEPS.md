# euoffice: the slide at a step of its animations (passes 13e, 13f, 2026-12-01)

Jim, 2026-12-01: "it would be incredibly cool if euoffice presentations could enable editing directly on
like animation timepoint layers, so not showing whats not visible at that point in the sequence, so one can
edit appearances directly component by component. a checkbox for whether movements and text edits should
apply only to that layer (add a move/appear/change animation) or the default more typical where it applies to
every layer its just what you can or cant see. if first one is more complicated, 99% of use cases will be the
second … ux should be in animation pane if opened, maybe towards bottom, a frame by frame stepper, first is
'all elements visible' which is default normal stuff, then a frame click forward/previous button that can
step thru the steps of the slide".

## The step viewer: the 99 % case (built; 13e, end states 13f)

**Where**: the bottom of the animation pane, a "Steps" row (then the checkbox "Apply changes only to this step", then the line): **All visible** · **‹** · "Step 2 of 5" · **›**,
and under it one line saying what that step brings ("Click 2: Box B › “B first” appears (and 1 more with
it)"). All visible is the default and what every slide opens with; ‹ from Start goes back to All visible.

**Steps**: step 0 ("Start") is the slide as the show opens it (what starts with the slide has run); step k is
the slide after the k-th click (an effect "with previous" or "after previous" belongs to the click before it).

**What a step shows** (pass 13f: the slide as the show really has it after that click): for each object and each
animated paragraph, entrances show it, exits hide it, "After animation: hide" hides it; what first enters starts
hidden, what first leaves starts shown. Paragraphs not yet in (a box built by paragraph) are drawn transparent, so
the others stay where the show has them. And what the emphasis and motion effects up to that click leave behind:
- **motion paths**: the object where the last path up to the click leaves it (the path's end point times the slide's
  size added to its centre, as the show's PathAnimation does; a closed path ends where it began);
- **Grow/Shrink** (scale about the centre, text included, as in the show), **Spin** (turned about the centre),
  **Transparency**, **Fill/Line/Font Color** (whole box or one paragraph), **Bold/Italic/Underline** set by an effect.
  A "To" value replaces, a "By" value adds to what earlier effects left (the show's FromToByActivity);
- only what an effect *holds* once done: its fill resolved as the show resolves SMIL fill (BaseNode.ts: the node's
  own, else its parent's; "auto" holds only an untimed node), and nothing from an effect that plays back
  (autoreverse: Pulse, Teeter, Color Pulse) — those leave the object as it was;
- "with previous" and "after previous" belong to the click before them (step 0, Start, is what starts with the slide).
Read from the slide's effects (sd's CustomAnimationEffect nodes: the same data the show is given) with the show
engine's rules (`browser/src/slideshow/engine`); drawn per view (see How). **Not shown**: colour changes given as a
"By" (Darken, Lighten, Complementary, Desaturate), font size/typeface changes, effects on a paragraph other than its
colour and visibility, triggers (interactive sequences).

**What a click does at a step**: an object not shown at the step is not hit — the click goes to what is shown
beneath (svx's hit test asks the step; a frame dragged round objects leaves them out too). An object drawn moved,
grown or turned is hit where it is drawn. Its selection frame and handles stay at its place in the file (where its
path starts, as PowerPoint frames it), and a drag's outline is drawn from there.

**Editing stays ordinary** (the default): every edit (moving, resizing, typing, formatting) is an edit of the object,
the same on every step; selection, caret and mouse work as usual. The step is only a way of looking.

**How, in Collabora's model**: the slide editor's tiles are painted by the engine through sd's `ViewRedirector`
(`sdview.cxx`), per view. The step is a state of that view, never of the document (`sd/source/ui/inc/euanimstep.hxx`:
one look per object). Objects not shown are not drawn; an object moved/scaled/turned is drawn through a transform
(transparent through a transparence); one whose colours or text change is drawn from a copy (not in the document)
with those colours, and hidden paragraphs fully transparent. A group's look applies to its members. A change of step
invalidates the view's tiles. Nothing is written to the file; the step is cleared on another slide and when the pane
goes. The slide panel's pictures are the slide as it is (the kit's preview paint is counted and the step not drawn
there).

**Known limits**: while a box's text is being edited, its edit view shows all its text, at the box's own place; a
drag of a moved object shows its outline from the object's own place; the pane's new words are English only (fr/ja/de
to add with the other layer strings).

## "Apply changes only to this step" (pass 13f, built)

A checkbox under the stepper, off by default (off: edits apply to the object on every step, as above). On, at a
click's step (1 and later), an edit is not written to the object but kept as an animation at that click, placed at
the end of the click's own effects ("after previous"; several objects together "with previous"), so before that click
the slide is as it was:

| Edit at step k | Recorded as | PowerPoint |
|---|---|---|
| Move (drag, arrow keys, position) | a straight motion path from where the object is at step k to where it was put, 0.5 s | Custom path (`presetClass="path"`), relative to the object's place; later moves chain from the end of the earlier path |
| Fill / line / font colour of chosen objects | Fill Color / Line Color / Font Color emphasis to that colour, 0.5 s | `animClr` (+ `fill.type`/`fill.on` for fill) |
| An object put on the slide (drawn, text box, picture) | the object + an Appear entrance at k | Appear (`presetID="1"`) |
| Anything else (resize, rotate, typing, other formats, delete) | an ordinary edit, on every step; the pane line says so | — |

Each recorded edit is one undo step (the animation change; an inserted object and its Appear together). At Start and
All visible the checkbox changes nothing (the line says so). Resizing is left an ordinary edit on purpose: the show's
Grow/Shrink scales the drawing (text included) and would not show a resized box as it was edited.

How: svx's move of the chosen objects (`SdrEditView::MoveMarkedObj`, which drags, arrow keys and the position field
end in) and insertion (`InsertObjectAtView`) ask the step through hooks sd sets only while the checkbox is on at a
click's step; colours are taken where sd's view applies attributes (`sd::View::SetAttributes`, not while text is being
edited). The pane then appends the effect to the main sequence (`EffectSequenceHelper`, with `UndoAnimation`), as its
own Add does.

## Verified (pass 13f, docs/ROUND_2026-11-23.md)

Live in a private instance with the real pointer on decks of our own (`../euoffice-collabora/perf/anim-steps2/`):
each step against the show's own frame after the same clicks — same places, sizes, colours, turn, transparency.
One difference, the show's: our slideshow does not play a whole box's Font Color (PowerPoint does; the step shows it).
Saved at a step and reopened, PPTX: nothing of the step in the file; kept edits are ordinary PowerPoint effects
(custom motion path, Change Fill/Font Color, Appear). Corpus shows (decks 19, 32): 21/21 frames equal.
