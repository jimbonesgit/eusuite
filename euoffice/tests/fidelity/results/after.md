# PPTX fidelity — AFTER the layer of 2026-11-23, second pass (fonts and aliases incl. Wingdings measured now; the new-slide patches emulated through the API: EUFID_EMULATE=obj_as_content,next_master,master_styles; the export patches, item 1 and decision (c) need the engine build)

Judged against what each deck's OOXML specifies (no PowerPoint here). Opens = the engine's model and drawing of the deck as opened; survives = the same after a save as PPTX by the engine and a reopen (plus XML features still in the saved file).

| Feature | Opens right? | Survives save? | How far off |
|---|---|---|---|
| theme colours (schemeClr, lumMod/lumOff) | 7/7 ✓ | 7/7 ✓ | — |
| theme fonts (major/minor) | 5/5 ✓ | 5/5 ✓ | — |
| theme fonts: text box when the file names no font | 0/1 | 1/1 ✓ | Body font text p0.font = Carlito, want "Calibri" |
| master text styles (sizes by level) | 13/13 ✓ | 13/13 ✓ | — |
| placeholders: position from the layout | 16/16 ✓ | 16/16 ✓ | — |
| placeholders: text style from the layout | 5/5 ✓ | 5/5 ✓ | — |
| placeholders: position from the master | 4/4 ✓ | 4/4 ✓ | — |
| placeholders: own position on the slide | 4/4 ✓ | 4/4 ✓ | — |
| new slide after a title slide | 3/3 ✓ | 3/3 ✓ | — |
| layouts kept by name | 12/12 ✓ | 13/13 ✓ | — |
| bullets/numbering levels | 30/30 ✓ | 30/30 ✓ | — |
| line spacing (spcPct/spcPts) | 7/7 ✓ | 7/7 ✓ | — |
| new slide after a content slide: text styles | 25/25 ✓ | 6/25 | slide 1 new.p0.bullet = , want "•" (after save); slide 1 new.p0.bulletrelsize = 45, want 100 (after save);  new.p0.space_before off 1.5 mm (after save) |
| new slide after a content slide: box | 2/2 ✓ | 2/2 ✓ | — |
| new slide, master with prompt text (PowerPoint's own): text styles | 25/25 ✓ | 17/25 | slide 1 new.p1.bullet = –, want "•" (after save); slide 1 new.p1.bulletrelsize = 75, want 100 (after save); slide 1 new.p2.bullet = ●, want "•" (after save) |
| Wingdings/Symbol bullets drawn | 3/3 ✓ | 3/3 ✓ | — |
| autofit: normAutofit fontScale/lnSpcReduction | 4/4 ✓ | 4/4 ✓ | — |
| autofit: spAutoFit and noAutofit | 3/3 ✓ | 3/3 ✓ | — |
| text box insets and anchoring | 26/26 ✓ | 26/26 ✓ | — |
| tables: banded style, sizes | 6/6 ✓ | 6/6 ✓ | — |
| tables: merged cells, cell fills | 5/5 ✓ | 5/5 ✓ | — |
| grouped/rotated/flipped shapes | 40/40 ✓ | 40/40 ✓ | — |
| custom geometry, adjust values, connectors | 10/10 ✓ | 10/10 ✓ | — |
| fills: gradient, pattern, picture, transparency | 13/13 ✓ | 13/13 ✓ | — |
| effects: shadow, glow, soft edges | 7/7 ✓ | 7/7 ✓ | — |
| effects: inner shadow, reflection (kept on save) | – | 2/2 ✓ | — |
| charts (type, series) | 15/15 ✓ | 15/15 ✓ | — |
| SmartArt (drawn from its saved drawing) | 5/5 ✓ | 5/5 ✓ | — |
| embedded fonts | 1/1 ✓ | 1/1 ✓ | — |
| slide size (16:9, 4:3, custom) | 40/40 ✓ | 40/40 ✓ | — |
| footers, slide numbers, date fields | 9/11 | 9/11 | slide 1 date_visible = false, want true; slide 2 date_visible = false, want true |
| speaker notes | 1/1 ✓ | 1/1 ✓ | — |
| transitions | 2/2 ✓ | 4/4 ✓ | — |
| transitions (PowerPoint 2010+ / Morph) | – | 2/2 ✓ | — |
| animations (entrance on click) | 1/1 ✓ | 2/2 ✓ | — |
| hyperlinks | 3/3 ✓ | 3/3 ✓ | — |
| cropped images | 7/7 ✓ | 8/8 ✓ | — |
| media (embedded sound) | 1/1 ✓ | 1/2 | Sound clip media = shape missing, want true (after save) |
| character formatting | 12/12 ✓ | 12/12 ✓ | — |
| Google Slides export | 13/13 ✓ | 13/13 ✓ | — |
| Keynote export | 11/11 ✓ | 11/11 ✓ | — |
| fonts: Office fonts drawn by a metric twin | 16/16 ✓ | 16/16 ✓ | — |
| fonts: the name is kept | 24/24 ✓ | 23/24 | Font Helvetica p0.font = Arial, want "Helvetica" (after save) |
| fonts: Office fonts without a metric twin | 9/9 ✓ | 9/9 ✓ | — |
| Wingdings/Symbol text drawn | 1/2 | 1/2 | slide 1 pdf_font_of:abgdp = text not found, want "OpenSymbol/Symbol" |
| backgrounds (master, slide, picture, theme) | 4/4 ✓ | 4/4 ✓ | — |
| lines: dashes, arrows, widths | 6/6 ✓ | 6/7 | Line double xml_kept:cmpd=dbl = false, want true (after save) |

## Per deck: drawing before vs after the round trip, and what the saved XML lost

| Deck | Pixels changed by the round trip | What the saved file lost or changed |
|---|---|---|
| 01_theme_fonts_colors | 0.04 % | — |
| 02_placeholder_inheritance | 0.02 % | — |
| 03_master_text_styles | 0.04 % | — |
| 03b_master_prompts | 0.00 % | — |
| 04_bullets_numbering | 1.11 % | — |
| 05_autofit | 0.04 % | — |
| 06_insets_anchoring | 0.21 % | — |
| 07_line_spacing | 0.04 % | — |
| 08_tables | 0.00 % | s1 'Banded table' lost tableStyleId |
| 09_groups_rotation_flips | 0.00 % | s1 'Scaled group' box moved/resized by 11.2 mm; s1 'Rotated group' box moved/resized by 24.9 mm; s1 'Rotated group' rotation 20.0 -> 0.0 |
| 10_custom_geometry | 0.00 % | — |
| 11_fills | 0.27 % | s1 'Radial gradient' lost schemeClr |
| 12_effects | 0.00 % | s1 'Inner shadow' lost prstClr; s1 'Glow' lost satMod schemeClr |
| 13_charts | 0.01 % | — |
| 14_smartart | 0.00 % | — |
| 15_embedded_font | 0.02 % | embedded fonts ['Eutest Embedded'] -> ['Calibri Light', 'Eutest Embedded'] |
| 16a_size_4x3 | 0.00 % | — |
| 16b_size_google_16x9 | 0.01 % | — |
| 16c_size_keynote_1920 | 0.00 % | — |
| 16d_size_a4 | 0.01 % | s1 'Centre box' font sizes [24.55] -> [24.5] |
| 17_footers_fields | 0.04 % | s1 'Footer Placeholder 3' missing (by name); s1 'Slide Number Placeholder 4' missing (by name); s2 'Footer Placeholder 3' missing (by name); s2 'Slide Number Placeholder 4' missing (by name) |
| 18_notes | 0.00 % | — |
| 19_transitions_animations | 0.00 % | — |
| 20_hyperlinks | 0.01 % | — |
| 21_cropped_images | 0.00 % | s1 'Picture in ellipse' lost pic |
| 22_media | 0.00 % | s1 'Sound clip' missing (by name) |
| 23_text_formatting | 0.01 % | s1 'Formatted' font sizes [32.0] -> [18.0, 32.0] |
| 24_google_slides_style | 0.82 % | s1 'Google Shape;56;p13' lost buSzPts spcAft |
| 25_keynote_style | 0.01 % | — |
| 26_office2023_aptos | 0.02 % | — |
| 27_office_fonts | 0.25 % | — |
| 28_symbol_fonts | 0.04 % | — |
| 29_layout_types | 0.00 % | — |
| 30_backgrounds | 0.00 % | — |
| 31_lines_arrows | 0.28 % | s1 'Line 6pt round dot' lost prstGeom=line; s1 'Line arrows both' lost prstGeom=line; s1 'Line double' lost cmpd=dbl prstGeom=line; s1 'Line long dash dot' lost prstGeom=line |

Totals: opens right 456/460 checks; survives save 438/471.
