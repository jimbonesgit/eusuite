# euoffice against PowerPoint's defaults (pass 13b, 2026-12-01)

Jim (2026-11-30): "weird defaults about sizes of text location, new slide what type, title slide looks
identical to body slide except main box not bulleted, generally just pass through for powerpoint weird
deviations from defaults and expected behaviours"; "new slide button is defaulting to no content".

The reference is PowerPoint's blank presentation (Office Theme, 16:9, 13.333 x 7.5 in), the figures as
PowerPoint 2013–2022 writes them into a new .pptx (EMU). Fonts stay Calibri Light / Calibri (PowerPoint
2013–2022) and not Aptos (365 since 2023): Calibri is drawn with Carlito, its exact widths, so lines break
as in PowerPoint (docs/EUOFFICE.md §17.6); Aptos has no free twin.

How it was checked: the blank euoffice makes (`euoffice/templates/blank_office.py`, laid as the app's
`Presentation.pptx`) opened in the built engine headless, slides added as the editor adds them
(`.uno:InsertPage`, `euoffice/tests/tables/tableclip.cxx`), saved, and the boxes read back
(`slinfo.py`, the geometry below). Also a PowerPoint-made layout set (the fidelity corpus, deck 29).

## The list

| # | What | PowerPoint | euoffice before | Now |
|---|---|---|---|---|
| 1 | First slide of a new deck | Title Slide: centred title (1524000, 1122363, 9144000 x 2387600, bottom-anchored, 60 pt) over a centred subtitle (1524000, 3602038, 9144000 x 1655762, 24 pt, no bullets) | The Title Slide layout drew its title at the top and its subtitle over the text area (the body box); only the first slide's own boxes were moved low, left-aligned | The layout is PowerPoint's; the first slide uses it as it is |
| 2 | Title Slide vs Title and Content | Clearly different (above) | "Looks identical to body slide except main box not bulleted": the layout itself was a body slide with an unbulleted box | Fixed with 1 |
| 3 | New slide after the title slide | Title and Content: title top left 44 pt, bulleted box 28 pt | The engine kept the title slide's layout (its master): a big centred title and the text squeezed into the subtitle's place. This is what forced the workaround in 1 (an engine patch meant to fix it, "item 4", never acted: see below) | Title and Content, its own placeholders (title 838200, 365125, left, 44 pt; box 838200, 1825625, 28 pt) |
| 4 | New slide after any other slide | The same layout as that slide | Same, except a slide whose layout the import could not name (AutoLayout "none": Section Header, Picture with Caption and custom layouts in PPTX decks): the new slide had no placeholder at all ("defaulting to no content") | The layout of the slide's master; where that has no name either, what the master holds (title, one or two text boxes); a Blank slide's new slide stays blank (engine, `viewshe3.cxx`) |
| 5 | Theme colours | Office: dk1 000000, dk2 44546A, lt2 E7E6E6, accent1–6 4472C4 ED7D31 A5A5A5 FFC000 5B9BD5 70AD47, hlink 0563C1, folHlink 954F72 | Our own "Plain" palette (dk1 1F1F1F, accent1 2F5597 …) | Office's |
| 6 | Master title | 838200, 365125, 10515600 x 1325563, centred vertically, 44 pt, line 90 % | Same | Same |
| 7 | Master body | 838200, 1825625, 10515600 x 4351338; 28/24/20/18/18 pt; "•" Arial; 90 % lines; 10 pt before level 1, 5 pt after the others | Same | Same |
| 8 | Section Header | Title 831850, 1709738 (60 pt, bottom); text 831850, 4589463 (24 pt, grey: text 1 at 75 %) | Same, but its text black | Grey as PowerPoint's |
| 9 | Footers (date, footer, number) | 12 pt, text 1 at 75 %, along the bottom | Same | Same |
| 10 | Layouts offered | 11 (Title Slide, Title and Content, Section Header, Two Content, Comparison, Title Only, Blank, Content with Caption, Picture with Caption, Title and Vertical Text, Vertical Title and Text) | 6 (the first four, Title Only, Blank) | Unchanged: the editor's layout menu lists the engine's own layouts, not the deck's; the missing five are open |
| 11 | New shapes | Accent 1 fill (4472C4), darker outline, white 18 pt text, centred | The engine's own default drawing style | Open (needs the engine to read the theme's default shape) |
| 12 | New table | Medium Style 2 – Accent 1, banded rows, header row | The engine's default table design | Open |

## Item 4, the engine patch that never acted

`layer.lay_pptx_fidelity` item 4 (`sd/source/ui/view/viewshe3.cxx`, laid 2026-11-23, built 2026-11-24): after a
PowerPoint title slide, the new slide moves to the deck's "Title and Content" layout. Measured with the
built engine on PowerPoint's layout set (deck 29) and on the blank: the new slide stayed on the title
slide's master. Cause (found with a trace in the engine): it read each master's `SlideLayout` (a long) into a
`sal_Int16`; a UNO `Any` holding a long does not extract into a short, so every master read as -1 and none
matched. Now a `sal_Int32` (layer.py), and the slide's placeholders are made anew from the master it moves to
(they had kept the title slide's centred 60 pt title; layer_show.py). Checked headless: the blank's cover, two
new slides: both "Title and Content", title 838080, 365040 left 44 pt, box 838080, 1825560 28 pt; deck 29 (every
PowerPoint layout): a new slide after each is its own layout, after the title slide Title and Content, after
Blank a blank slide; the fidelity harness's "new slide after a title slide" stays 3/3.

Why the fidelity harness's row read 3/3 before: not looked into (its results of 2026-11-23 were made with the
item emulated through the API, `EUFID_EMULATE=next_master`).
