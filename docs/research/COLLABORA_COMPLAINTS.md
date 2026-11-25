# What people complain about in Collabora / LibreOffice, and what a thin layer can fix

Written 2026-11-23 by a research agent. Research and writing only: no code,
template or configuration was changed. For euoffice (`euoffice/CLAUDE.md`,
`docs/EUOFFICE.md`).

Jim, verbatim: *"euoffice presentation defaults are wack, like body slides
dont have large textbox and bullet points by default and things. i think
people probably complain about these things often"*; *"the slide themes and
styles are all way way wacky compared to most apps, really worth doing a heavy
thorough pass on collabora issues people raise, we can do better here"*; and
Microsoft formats stay the default, with ODF still supported.

## How this was checked, and how far to trust it

Each claim carries one of these marks.

| Mark | Meaning |
|---|---|
| **[src]** | Read in Collabora's source beside the repo (`~/Documents/GitHub/euoffice-collabora/src`, tag `coda-26.04.5.3-1`): registry schema (`engine/officecfg/registry/schema`), engine C++, the shipped templates unzipped and read. Nothing was run. |
| **[page]** | The linked page was fetched and read this session. |
| **[snippet]** | Seen only in a search-result snippet or a mailing-list mirror. The link is real; the detail (status, title wording) may be stale. |
| **[memory]** | Recalled, not confirmed on any page this session. Check before relying on it. |

Limits that apply to the whole document:

- **The Document Foundation's sites refuse automated reads.**
  `bugs.documentfoundation.org`, `wiki.documentfoundation.org` and
  `ask.libreoffice.org` returned a bot wall; so did `sdk.collaboraonline.com`.
  Every Bugzilla number below is therefore **[snippet]** unless marked
  otherwise, and **no duplicate, CC or dependency count could be read**, with
  one exception (the PPTX meta bug, 964 dependencies, from a snippet).
  "How common" is judged from repeated threads, the age of the bug, and
  how often the theme returns in Hacker News comments.
- **Reddit and Google Play reviews could not be read.** There is no
  r/libreoffice evidence here and no Play Store review evidence.
- **Hacker News quotes** came through the Algolia API; two were re-read on
  the page. The rest should be opened before being quoted anywhere public.
- **Microsoft's current numbers** (line spacing, placeholder sizes, theme
  colours) are not published on a Microsoft page that could be found. Those
  marked [memory] must be read from a fresh file made in current Microsoft
  365 (§5.5 says exactly which XML parts).
- **euoffice has never been run with a document by Jim's side of this
  work**; the mechanisms below were read in source, not observed.

---

## 0. The findings that matter most

1. **The "no big text box with bullets" problem has a cause in the source,
   and it hits exactly the decks people care about: ones made in PowerPoint.**
   The engine has no real slide layouts. On opening a .pptx it reduces each
   slide's layout to one of its own fixed "autolayouts" by the layout's
   `type` attribute (`engine/oox/source/ppt/slidepersist.cxx`,
   `getLayoutFromValueToken`) **[src]**:
   - PowerPoint's everyday body layout, **"Title and Content", has
     `type="obj"`**. The engine maps it to its autolayout 11, `AUTOLAYOUT_OBJ`,
     which is *a title and an embedded-object placeholder*
     (`sd/source/core/sdpage.cxx`: `LayoutDescriptor(Title, Object)`), not a
     title and a bulleted text box.
   - Layouts with `type` `secHead`, `picTx`, `twoTxTwoObj`, `objTx`,
     `mediaAndTx`, `dgm`, `cust`, and any layout with no type (custom
     layouts in corporate templates), map to autolayout 20, **blank**.
   - A new slide copies the autolayout of the slide before it
     (`sd/source/ui/view/viewshe3.cxx`, around line 207). The one exception
     written there: after a *Title Slide* it uses "Title, Content".

   So: in a deck that came from PowerPoint, "new slide" after a normal body
   slide gives a title and an object frame, and after a section header or a
   custom-layout slide gives an empty slide. Slides already in the file look
   right, because they carry their own shapes; only *new* ones are wrong.
   This is the engine's own behaviour, upstream too. A two-line patch fixes
   the common case (§6, item 2). **Not run**: read in source only.
2. **Upstream's blank presentation is LibreOffice's look saved as .pptx, not
   PowerPoint's.** `android/templates/untitled.pptx` and
   `browser/templates/Presentation.pptx` (byte-identical) **[src]**:
   - slide 10080625 x 5670550 EMU (28.0 x 15.75 cm); PowerPoint's is
     12192000 x 6858000 (33.87 x 19.05 cm);
   - **one** layout, named "Default", type `title`;
   - Arial throughout (theme fonts Arial / DejaVu Sans), title 44 pt, body
     32 / 28 / 24 / 20 pt;
   - bullets are private-use glyphs from Wingdings and Symbol at 45 % and
     75 % of the text size, line spacing 93 %;
   - colour scheme "Classic", black on white.

   On the smaller slide, 32 pt body text is as large as 38.7 pt would be on a
   PowerPoint slide (PowerPoint uses 28). Text fills the box sooner, autofit
   shrinks it sooner, and a deck made here looks oversized in PowerPoint.
   The layer already lays this file; replacing it is template work only
   (§6, item 1).
3. **Upstream's blank Word and Excel files are also LibreOffice's defaults**
   **[src]**: `untitled.docx` is Liberation Serif 12, no paragraph spacing,
   single line spacing, 2 cm margins, US Letter, one style ("Normal");
   `untitled.xlsx` is Arial 10 with row height 12.8 and column width 11.5.
   Word's is Aptos 12 with space after and headings; Excel's is Aptos Narrow
   11. Same fix: our own blank files (§6, items 3 and 4).
4. **Most of the rest is engine work no layer can do**: real per-master
   layouts, SmartArt editing, the Morph transition, autofit that matches
   PowerPoint exactly, slicers, LAMBDA, Excel-style spill, the newer chart
   kinds, threaded comments. They are listed so nobody spends a day looking
   for a switch.
5. **Several things people complain about in LibreOffice are already right
   in this Collabora tree**, checked in its schema **[src]**: Writer's word
   completion is off (`Writer/AutoFunction/Completion/Enable` = false; in
   LibreOffice it is on), new sheets start with one tab
   (`Calc/Defaults/Sheet/SheetCount` = 1), wildcards (not regular
   expressions) in formulas are on (`Calc/Calculate/Other/Wildcards` = true),
   CSV import does not turn text into dates by default
   (`Calc/Dialogs/CSVImport/DetectSpecialNumbers` = false), new .docx files
   are written in Word's current mode (`compatibilityMode` 15, seen in
   `untitled.docx`).

---

## 1. Impress (the priority)

### 1.1 New slides, layouts and placeholders

| Complaint | How common | Fixed? | What a layer can do |
|---|---|---|---|
| **New slide in a PowerPoint deck has no bulleted text box** (cause in §0.1) | The underlying gap is bug 62332, "Allow to assign Layouts to Master Slides", open since 2013, with duplicates 144606 and 132941 [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=62332>. Ask LibreOffice has repeated "lost with master slides and layouts" threads: <https://ask.libreoffice.org/t/impress-layouts-and-master-slides/102403>, <https://ask.libreoffice.org/t/im-totally-lost-on-what-to-do-with-impress-master-slides/125489>, <https://ask.libreoffice.org/t/unclear-documentation-regarding-master-slides-layouts-and-templates/98925> [snippet, titles only]. Collabora's own tracker has it as #15699 "impress Master slide and layouts", open, 2026-05, no plan stated [page] <https://github.com/CollaboraOnline/online/issues/15699> | No. No engine work on real layouts was found for 2024 to 2026. | **Small patch** (§6 item 2): treat `AUTOLAYOUT_OBJ` like the title slide when choosing the next slide's layout. No registry key governs this. |
| **Each PowerPoint layout becomes a separate master slide; unused layouts are dropped; custom layouts cannot be made** | Bug 144459: "Creating custom layouts is not supported in Impress (UI-wise)" [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=144459>. The Impress Guide says it outright: "Impress does not provide the capability to create custom layouts" [page] <https://books.libreoffice.org/en/IG262/IG26201-IntroducingImpress.html>. Meta bug 108392 collects master-slide bugs [snippet]. | No. Unused *masters* now survive a round trip (bug 155512 after 157740) [snippet]. | None. Consequence to plan for: after one save from euoffice, a deck's layout list is the engine's own (`sd/source/filter/eppt/pptx-epptooxml.cxx`: "Title Slide", "Title and text", "Title and object" …) [src]. |
| **Only twelve or so fixed layouts** (title; title + 1, 2, 3, 4, 6 contents; title only; blank; centred text; vertical variants) | Same threads as above. | No. | The set and its geometry are a file: `sd/xml/layoutlist.xml`, named by the registry key `org.openoffice.Office.Impress/Misc/LayoutListFiles` [src]. Positions are relative to the master's title and body boxes. A layer could ship its own list (for example a real "Section header" geometry), but each entry must reuse one of the engine's existing type names; new *kinds* are not possible. Modest gain; not in the top 20. |
| **Editing master slides is not possible in the online UI** | Stated by a commenter on #15699 [page]. | Open. | None. It makes the shipped template matter more: the person cannot repair a bad master in the app. |
| **"Empty" layout behaviour on phones** | #3927 (iOS), 10 comments, open since 2022 [page] <https://github.com/CollaboraOnline/online/issues/3927> | Open. | None known. |

Presentation styles are fixed too: "Presentation Styles cannot be created or
deleted" (Title, Subtitle, Outline 1 to 9, Background), only modified
[page] <https://books.libreoffice.org/en/IG262/IG26202-SlideMastersSlideTemplates.html>.
So everything a person experiences as "the theme" is the master in the
template the document started from.

### 1.2 Default look: fonts, sizes, bullets, slide size

| Complaint | Facts | What a layer can do |
|---|---|---|
| **Plain white slides, odd bullets, oversized text** | The built-in defaults are set in code (`sd/source/core/stlpool.cxx`: title 44 pt, bullet U+25CF, dashes U+2013 on alternate levels, autofit on the outline) and the font comes from `org.openoffice.VCL/DefaultFonts/<locale>/LATIN_PRESENTATION` (in this tree "Calibri;Carlito;Liberation Sans;…") [src]. But euoffice's new presentations do not use the built-in defaults: they are copies of the blank .pptx (§0.2). | **Template**: our own blank .pptx (§6 item 1). The registry font key only matters for documents created without a template, which euoffice does not do. |
| **16:9 or 4:3** | 16:9 has been the default since LibreOffice 6.0 (bug 93244, fixed 2017-08) [snippet] <https://lists.freedesktop.org/archives/libreoffice-commits/2017-August/140746.html>. The engine's default is 28 x 15.75 cm (`sd/source/core/drawdoc2.cxx`) [src], not PowerPoint's 33.87 x 19.05 cm. Same ratio, different size, so point sizes do not mean the same thing. | **Template** at PowerPoint's size. No registry key sets the slide size. |
| **Text autofit differs from PowerPoint** ("shrink text on overflow") | A cluster: bug 122023 (different size than PowerPoint, open), 132895 (duplicate), 90407 (algorithm changed in 7.6), 157773 (7.5 regression, fixed), meta 156920 still open [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=122023>. Collabora 25.04.4.3 and 25.04.6.3: "PPTX placeholder title text no longer shrinks after clicking in and out" [page] <https://www.collaboraonline.com/collabora-online-25-04-release-notes/> | **None directly.** A template with PowerPoint's sizes on PowerPoint's slide size makes the shrink start at the same amount of text, which removes most of the visible difference in new decks. |
| **"Select a template" dialog at start** | LibreOffice desktop only: `org.openoffice.Office.Impress/Misc/NewDoc/AutoPilot` (true) [src]; bug 127823 asked for it off by default [snippet]. | Nothing needed: Collabora's apps create documents from the start screen and never show that dialog. |

### 1.3 Bundled templates and "themes"

- **A complaint as old as the product.** openSUSE bug 738999 "LibreOffice
  Impress default template is Ugly" (2012) [snippet]
  <https://lists.opensuse.org/archives/list/bugs@lists.opensuse.org/thread/3DI6YRV3BAEPMK6JGUUJWU5WHHHUBV5O>;
  Launchpad 940405 "presentation templates could use an update" [snippet]
  <https://bugs.launchpad.net/ubuntu/+source/libreoffice/+bug/940405>;
  bug 72988 "still ugly, or better said unusable" [snippet]. A third-party
  pack of 246 templates exists because the bundled ones are "barebones
  templates that are not terribly useful" [page]
  <https://github.com/dohliam/libreoffice-impress-templates>.
- **What ships.** The engine's 23 presentation templates
  (`engine/extras/source/templates/presnt`: Beehive, Blue Curve, Blueprint
  Plans, Candy, DNA, Focus, Forestbird, Freshes, Grey Elegant, Growing
  Liberty, Inspiration, Lights, Metropolis, Midnightblue, Nature
  Illustration, Pencil, Piano, Portfolio, Progress, Sunset, Vintage, Vivid,
  Yellow Idea) [src]. Refreshed for 6.0 (bug 103317) and added to in 2020
  (bug 132019: Candy, Freshes, Grey Elegant, Growing Liberty, Yellow Idea)
  [snippet]. The guide notes they "contain only backgrounds and background
  objects" [page]: they do not restyle bullets, sizes or layouts.
- **No PowerPoint-style themes.** Theme *colours* arrived in 7.6
  (Format > Themes: 12 colours, per master, read and written in OOXML)
  [page] <https://itsfoss.com/news/libreoffice-7-6/>. Fonts, effects and
  layouts are not part of it; the original request is bug 134090 "Need
  support for PPTX themes" [snippet]. There is no Designer equivalent;
  Collabora 26.04 has an optional AI deck builder, off by default [page]
  <https://www.collaboraonline.com/collabora-office-26-04-release-notes/>.
- **Fix available to a layer: templates.** The gallery is a list in
  `browser/templates/templates.js` over files under
  `browser/templates/files/presentation`; `desktop/build.sh` step 4b already
  converts each to .pptx. A layer can remove entries, add its own, and
  reorder. Cost is design time, not engineering (§6 item 5).

### 1.4 Fonts in presentations

- **Missing fonts make text overflow its box.** Carlito fixes Calibri;
  small differences remain even then (bugs 136231, 149997, 138923)
  [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=136231>.
  Aptos has no free twin (§5.4).
- **Fonts embedded in a .pptx** are read and written since LibreOffice 25.8
  [page] <https://whatsnew.libreoffice.org/25.8/>. Collabora 25.04.5.3
  shows a notice for licence-restricted fonts. Still open: embedded fonts
  are not drawn during an online slideshow (#10471) [page]
  <https://github.com/CollaboraOnline/online/issues/10471>.
- **Layer**: the font aliases euoffice already lays
  (`engine/fc_euoffice.snippet`), extended to the remaining Office fonts
  (§5.4, §6 item 6).

### 1.5 Animations, transitions, media

| Complaint | Evidence | Fixed? | Layer |
|---|---|---|---|
| **No Morph transition** | Bug 116736 (2018), duplicate 126027 "Magic Move"; still asked on the users list in 2025 [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=116736>, <https://listarchives.libreoffice.org/global/users/2025/msg00097.html> | No sign of work. | None. |
| **Other PowerPoint 2013+ transitions missing** | A run of one-per-transition requests, bugs 120953 to 120974 and 123063 to 123069 [snippet] | Open. | None. The list of offered transitions is a file (`sd/xml/transitions.xml`, key `Impress/Misc/TransitionFiles`) [src], but it can only name effects the engine implements. |
| **Video in slides** | Black video, hangs, crashes: bugs 131310, 105168, 142807, 107322 [snippet]; Ask thread <https://ask.libreoffice.org/t/embedded-videos-not-working-in-impress-on-pptx-created-in-powerpoint/79340>. Online: #16318 autoplay and mute ignored (open, 2026-10), #13576 GIFs [page] | Desktop 26.04 added "videos start with their slide" and animated GIFs [page]. | None. |
| **Slow** | #15054 "26.04 generic Impress performance ticket", 28 comments, open; #11800 slideshow responsiveness [page] <https://github.com/CollaboraOnline/online/issues/15054>. "it would just freeze" (HN, 2026) <https://news.ycombinator.com/item?id=47716999> | Ongoing upstream. | None. `Impress/Misc/SlideshowRespectZOrder` = false is described in the schema as improving slideshow performance at the cost of correct layering [src]; not recommended as a default. |

### 1.6 Presenter view

- **Desktop LibreOffice** needs two displays for the Presenter Console
  [page] <https://books.libreoffice.org/en/IG262/IG26201-IntroducingImpress.html>;
  single-screen threads recur
  (<https://ask.libreoffice.org/t/is-there-a-way-to-use-the-presenter-console-with-a-single-monitor/57504>)
  [snippet]. Wayland two-screen trouble: bug 128214, KDE 450792 [snippet].
  The "StartAlways" expert setting named in those threads **is not in this
  tree's schema** (searched `officecfg/registry/schema`) [src]: Collabora's
  apps do not use that console.
- **Collabora's own presenter console** (notes, next slide, timer) and the
  browser-drawn slideshow arrived with 25.04 [page]
  <https://www.collaboraonline.com/blog/code-25-04-release/>. Desktop 26.04
  lists "multi-monitor presenting fixes". Open: #13773 (slide indicator
  wraps), #13516 (full-screen buttons on Android) [page].
- **Layer**: none. Worth one line in Jim's first-run checklist: present a
  deck with a second screen.

### 1.7 PPTX round trip: what breaks most

The meta bug is 108226, "[META] PPTX (OOXML) bug tracker"; a snippet gave
**964** bugs depending on it
<https://www.libreoffice.org/get-help/bug/showdependencytree.cgi?id=108226>.
Sub-metas [snippet]: 136372 shapes, 139898 master slides / notes / handouts,
139899 tables, 139900 text boxes, 139901 text effects, 139903 equations,
142614 slideshow settings, 120388 3D, 156920 autofit.

| Feature | State | Evidence |
|---|---|---|
| **SmartArt** | Drawn as plain shapes; cannot be edited or created as SmartArt. The most-cited single loss. | Bug 37932 under meta 113354; bug 127275: "A lot of SmartArt support is still missing" [snippet] <https://bugs.libreoffice.org/show_bug.cgi?id=127275>; <https://ask.libreoffice.org/t/when-converting-powerpoints-smartart-looks-weird/5103> |
| **Layouts and masters** | Reduced to autolayouts (§0.1); written back as the engine's own layouts. | [src] |
| **Autofit text** | Different size than PowerPoint in some decks. | §1.2 |
| **Effects** | Soft edges since 7.0/7.1, table shadows 7.1/7.2, glow on text in shapes 25.2. Some shadows and all 3D still lost (bugs 146237, 120388) [snippet]. | <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=49247> |
| **Transitions / animations** | Morph and newer ones dropped. | §1.5 |
| **Comments** | Comments exported to .pptx make PowerPoint offer a repair: #16270, open [page] <https://github.com/CollaboraOnline/online/issues/16270> | |
| **Master backgrounds, placeholder fills, theme colours** | Fixed in a stream of 25.04 point releases (backgrounds 25.04.11; placeholder background becoming "None", theme-colour round trip, SmartArt animation targets, 25.04.8.3) [page] <https://www.collaboraonline.com/collabora-online-25-04-release-notes/>. That they needed fixing in 2025 and 2026 says these are the live breakage areas. | |
| Charts, connectors, crop, ink, zoom/summary slides, WordArt | No specific evidence gathered. | |

**Layer**: none for the losses themselves. Two things help: start people
from a template that survives the trip (plain shapes, theme colours, no
effects), and say plainly in the app's help what is drawn but not editable.

### 1.8 The words people use about Impress

- "Unfortunately the LibreOffice Impress is pretty bad. PowerPoint is what
  keeps me using Office." (2025, read on the page)
  <https://news.ycombinator.com/item?id=44235547>
- "I tried LibreOffice (Impress) for something simple and it was not good -
  in fact it would just freeze." (2026, read on the page)
  <https://news.ycombinator.com/item?id=47716999>
- "inconsistencies of LibreOffice Impress and PowerPoint made one of my past
  presentations look like an utter mess" (2023)
  <https://news.ycombinator.com/item?id=37735492>
- "it's still far away from qualifying as a Powerpoint replacement" (2022)
  <https://news.ycombinator.com/item?id=34165487>
- "its Impress part is really cumbersome to use compared to PowerPoint"
  (2020) <https://news.ycombinator.com/item?id=22158567>
- "the best way to obtain certain layout combinations in Impress ends up
  being passing through Powerpoint" (bug 78156) [snippet]

Recurring: clunky, cumbersome, slow, freezes, ugly or dated templates, "a
mess" after conversion, confusing masters and layouts.

---

## 2. Writer against Word

Meta bugs [snippet]: 104520 "[META] DOCX (OOXML) bug tracker"
<https://www.libreoffice.org/bugzilla/showdependencytree.cgi?id=104520>;
104444 tables; 139532 floating tables; 143002 tracked changes of tables;
108770 bullets and numbering; 131304 "MS Word compatibilityMode = 15";
161389 font fallback lists.

### 2.1 Fonts

- **The single largest cause of "it looks different".** A document in a font
  that is not installed is drawn in another one, and lines and pages move.
- **What the engine does itself** [src, `VCL.xcu`]: Calibri → Carlito,
  Cambria → Caladea, Arial / Times New Roman / Courier New → Liberation.
  Upstream has **no Aptos entry** (searched the whole file).
- **Aptos.** LibreOffice's own discussion (bug 162872, 2024-09) settled on
  Source Sans as a fallback "as long we do not have a good alternative",
  with commenters measuring it as "not close enough … to be a proper
  equivalent" [snippet]
  <https://lists.freedesktop.org/archives/libreoffice-ux-advise/2024-September/047053.html>.
  Bug 159950: no source for Aptos "nor for a metrically equivalent font"
  [snippet]. euoffice already does better than upstream here: aliases to
  Selawik and Gelasio, measured (docs/EUOFFICE.md §5.3).
- **The replacement table** (Options > Fonts,
  `org.openoffice.Office.Common/Font/Substitution`, `Replacement` = false
  [src]) is not read by Collabora's apps (docs/EUOFFICE.md §5.3). Do not
  use it.
- **Layer**: fontconfig aliases and bundled fonts (§5.4; §6 item 6).

### 2.2 Default spacing, line height, page count

- **A new document looks cramped next to Word's.** Upstream's blank .docx is
  Liberation Serif 12, single spacing, no space between paragraphs, 2 cm
  margins [src]. Word's is Aptos 12 with space after each paragraph and
  1 inch margins (§5.1).
- **The same .docx can run to a different number of pages.** Line height is
  computed differently: a developer wrote that Word "is using a different
  process than we are to calculate the 'leading' of a font" [snippet]
  <https://listarchives.libreoffice.org/global/dev/2016/msg03473.html>;
  bugs 117881 (rounding of ascent and descent moves page breaks) and 119887
  [snippet]; a current thread:
  <https://ask.libreoffice.org/t/line-spacing-problem-between-libreoffice-writer-and-ms-word/123087>.
- **Layer**:
  - Our own blank .docx carrying Word's Normal and heading styles
    (§6 item 3). Because euoffice starts every document from that file, the
    registry keys `org.openoffice.Office.Writer/DefaultFont/Standard`,
    `StandardHeight`, `Heading` (all exist, no default) [src] are not
    needed; they only apply to documents made without a template.
  - `org.openoffice.Office.Common/Misc/FontsUseWinMetrics` exists
    (a string list of per-font line metrics) [src]. It looks like a lever
    for line-height drift on particular fonts. **Its exact meaning was not
    confirmed**; do not set it without a test document.
  - Nothing for the line-height algorithm itself.

### 2.3 Layout: tables, lists, sections

| Complaint | Evidence | Fixed? | Layer |
|---|---|---|---|
| **Floating tables** (tables text wraps around, across pages) | Asked for since 2013 (bug 61594). | Built by Collabora across 7.6 and 24.2; more in 26.2 (a split floating table is now several tables and exports to .docx) [page] <https://www.collaboraonline.com/blog/collabora-productivity-contributions-in-libreoffice-26-2/>. Cases still open (bug 116292) [snippet]. | None. |
| **Numbered lists restart or lose their restart** | Bugs 148455, 128756, 129221 [snippet] | Partly. | None. |
| **"Where are sections?"** Word puts headers, footers and page numbering in sections; Writer puts them in page styles, and its "sections" only change columns. A top confusion for people arriving from Word. | <https://ask.libreoffice.org/t/migrating-from-word-need-to-restart-page-number-after-word-section-break/75691>, <https://ask.libreoffice.org/t/first-page-header-different-from-following-pages-headers/43722> [snippet] | Import of "different first page" was mended in 2023. The model is unchanged. | None beyond help text. |
| **Styles against direct formatting** | No source found this session. | | |

### 2.4 Track changes and comments

- "almost every editor I've talked with has complained about OpenOffice (and
  to a lesser degree LibreOffice) screwing up comments and revision
  tracking." (HN, 2015) <https://news.ycombinator.com/item?id=9800978>
- Recent work: 25.2 (managing changes, replies promoted to root comments),
  25.8 ("reinstate": reject with history) [page]
  <https://whatsnew.libreoffice.org/25.8/>, 26.2 (layers of changes; a
  commented range deleted under tracking survives .docx) [page, Collabora
  post above]. Tracked table columns: meta 143002 [snippet]. Still listed in
  25.2.4: "DOCX edited with Writer moves comments in Word" [snippet].
- **Layer**: the colours and marks are registry keys, all present [src]:
  `org.openoffice.Office.Writer/Revision/TextDisplay/Insert/Attribute`
  (3 = underline) and `/Color` (-1 = by author), `…/Delete/Attribute`
  (3 = strike-through), `…/ChangedAttribute/Attribute` (1 = bold),
  `Revision/LinesChanged/Mark` (3 = outer margin). They already match Word's
  habits. euoffice's "Simple Markup" patch covers the display mode.
  Not found: moved-text round trip, resolved state of comments.

### 2.5 Fields, citations, equations, SmartArt, shapes

- **Content controls**: most inline Word controls map since 7.4 [page]
  <https://speakerdeck.com/vmiklos/content-controls-in-writer>.
- **Zotero**: a document shared with Word users must use bookmarks, not
  reference marks, in .docx (older forum thread) [snippet]
  <https://forums.zotero.org/discussion/comment/318589>; "Word found
  unreadable content" after sharing:
  <https://forums.zotero.org/discussion/111289/error-after-sharing-zotero-files-in-word-and-libreoffice-writer-word-found-unreadable-content>.
  Collabora's Zotero is a different integration from the LibreOffice
  plug-in; whether the same limit applies was **not checked**.
- **SmartArt and shapes in Writer**: open reports on wrap and size
  (bug 134898), images "behind text"
  (<https://ask.libreoffice.org/t/image-in-docx-with-wrap-set-to-behind-text-works-fine-in-microsoft-but-broken-in-libre/80011>)
  [snippet].
- Table of contents, cross-references, footnotes, equations, mail merge,
  WordArt, watermarks: **not researched to a source**.
- **Layer**: none.

### 2.6 Saving as .docx

| Complaint | Facts | Layer |
|---|---|---|
| **"Keep current format?" every time** | Irritant since 2011 [snippet] <https://listarchives.libreoffice.org/global/dev/2011/msg10395.html>, <https://listarchives.libreoffice.org/global/ux-advise/2015/01/msg00018.html> | **Already laid**: `org.openoffice.Office.Common/Save/Document/WarnAlienFormat` = false [src]. |
| **Saves as ODF unless told** | <https://ask.libreoffice.org/t/change-the-default-file-format-in-libreoffice/71872> [snippet] | **Already laid**: `org.openoffice.Setup/Office/Factories/<document service>/ooSetupFactoryDefaultFilter` [src]. |
| **Word opens the file in "Compatibility Mode"** | Meta 131304. New files are written as mode 15 since 7.0; files that came in with an older mode keep it [snippet] <https://www.libreoffice.org/bugzilla/show_bug.cgi?id=131304> | Nothing needed: `untitled.docx` carries `compatibilityMode` 15 [src]. Our own blank must keep that setting. |
| **"Word says the file is corrupt"** | A meta exists for it (number unconfirmed) and bug 134801 [snippet]; "they again rejected it due to formatting issues" (HN, 2022) <https://news.ycombinator.com/item?id=32402031> | None. A check for Jim's list: every template and blank we ship is opened in real Word once. |

### 2.7 Autocorrect

| Complaint | Key [src] | Value in this tree |
|---|---|---|
| Word completion pops up while typing (<https://thejournal.com/Articles/2019/10/08/How-to-Disable-AutoComplete-in-LibreOffice.aspx>) | `org.openoffice.Office.Writer/AutoFunction/Completion/Enable` | **false** already (LibreOffice ships true) |
| Lists start themselves (<https://ask.libreoffice.org/t/how-can-i-stop-writer-from-numbering-indenting-automatically/9118>) | `…/AutoFunction/Format/ByInput/ApplyNumbering/Enable` | true (Word does the same) |
| Dashes become bullets | `…/AutoFunction/Format/Option/ChangeToBullets/Enable` | true |
| First letter capitalised in slides | Collabora #16427 "do not auto-capitalise by default" (2026-11-19) [page] | Not a registry key: the capitalise, quote and URL switches live in the autocorrect files, **path not confirmed**. |

A reviewer of the new desktop app could not find the switch at all: "I can't
figure out how turn off auto-formatting" [page]
<https://fossforce.com/2025/11/collabora-for-desktop-brings-modern-ui-and-new-workflow-to-libreoffice/>.
Where upstream's UI does not show AutoCorrect options, the defaults we ship
are the only ones the person gets, which raises the stakes on choosing them.

### 2.8 Keyboard

- Writer's defaults [page]
  <https://help.libreoffice.org/latest/en-US/text/swriter/04/01020000.html>:
  Ctrl+1 to Ctrl+5 apply Heading 1 to 5 (Word: Ctrl+Alt+1 to 3; Ctrl+1/2/5
  set line spacing); Ctrl+Alt+Shift+V pastes unformatted; Ctrl+Enter page
  break; F12 numbered list (Word: Save As); Ctrl+D double underline (Word:
  Font dialog); Ctrl+Shift+P superscript.
- **No Microsoft preset exists.** Bug 128247 "Include a template for MS
  Office shortcuts" was closed into meta 98259; a developer objected that
  LibreOffice "isn't a clone of MSO" [snippet]
  <https://lists.freedesktop.org/archives/libreoffice-bugs/2019-October/225461.html>.
  "I cannot use my familiar Excel keyboard shortcuts" (HN, 2016)
  <https://news.ycombinator.com/item?id=11566161>.
- **Layer**: the engine's key table is configuration
  (`org.openoffice.Office.Accelerators/PrimaryKeys/Modules/<module>/<key>`,
  schema `Accelerators.xcs` present) [src], and Collabora's JavaScript has
  its own table (`browser/src/unoshortcuts.ts`) [src]. **Which of the two
  wins for a given key in the apps was not traced.** Treat a Word-keys set
  as a small investigation first (§6 item 13).

### 2.9 The ribbon

- LibreOffice's `org.openoffice.Office.UI.ToolbarMode` (Tabbed, and so on)
  [page, upstream source] does not apply: Collabora's apps draw their own
  interface in JavaScript, tabbed by default, which is the ribbon people
  ask LibreOffice for. Server setting `user_interface.mode`
  (default | compact | tabbed) [page]
  <https://www.collaboraonline.com/blog/howto-switch-collabora-online-classic-tool-bar-or-notebookbar/>.
- Open on Collabora's side: #16314 how tab groups fold in narrow windows
  (17 comments), #16309 the tab bar collapses and never expands again after
  compact view (26.04 regression), #16313 tooltips [page].

### 2.10 The words people use about Writer

- "LibreOffice just isn't capable of 100% replicating the formatting of a
  docx generated by Word" (2021)
  <https://news.ycombinator.com/item?id=28492639>
- "LibreOffice seems to make lossy conversions between formats." (2022)
  <https://news.ycombinator.com/item?id=29988146>
- On ONLYOFFICE: "It has better compatibility with Word than LibreOffice and
  has an easier-to-use, modern interface" (2025)
  <https://news.ycombinator.com/item?id=42877703>
- "The old memes of opening a word file and finding garbage is becoming less
  and less true." (2026-08) <https://news.ycombinator.com/item?id=49451335>

---

## 3. Calc against Excel

Meta bugs [snippet]: 108897 "[META] XLSX (OOXML) bug tracker"
<https://bugs.documentfoundation.org/showdependencytree.cgi?id=108897>;
113782 conditional formatting in .xlsx; 127172 comments; 142046 complex
charts; 159181 chart types asked for; 108827 functions.

### 3.1 Functions and formulas

| Topic | State | Layer |
|---|---|---|
| **Newer Excel functions** | 24.8: FILTER, LET, RANDARRAY, SEQUENCE, SORT, SORTBY, UNIQUE, XLOOKUP, XMATCH [page] <https://www.helpnetsecurity.com/2024/08/22/libreoffice-24-8-released/>. 25.8: CHOOSECOLS/ROWS, DROP, EXPAND, HSTACK, VSTACK, TAKE, TEXTAFTER/BEFORE/SPLIT, TOCOL/TOROW, WRAPCOLS/ROWS [page] <https://whatsnew.libreoffice.org/25.8/>. **Still missing: LAMBDA** (bug 138749) and **Excel-style spill** (bug 127808); a Collabora commit of 2026-04 adds a `#SPILL!` error, shipping version unknown [snippet]. | None. |
| **Sheet reference syntax** (`Sheet1!A1` against `$Sheet1.A1`) | Option: Formula syntax [page] <https://help.libreoffice.org/latest/en-US/text/shared/optionen/01060900.html> | **Already laid**: `org.openoffice.Office.Calc/Formula/Syntax/Grammar` = 1 [src]. |
| **`;` or `,` between arguments** | `…/Formula/Syntax/SeparatorArg`, `SeparatorArrayCol`, `SeparatorArrayRow` exist, empty by default [src]. Empty means "derive from the locale": comma where the decimal mark is a point, as Excel does (`sc/source/core/tool/formulaopt.cxx`) [src]. | Nothing needed. English gets `,`; French and German get `;`, as in their Excel. |
| **Wildcards or regular expressions in COUNTIF, VLOOKUP…** | The help page's own advice for Excel files: wildcards on, regular expressions off, whole-cell match on [page] <https://help.libreoffice.org/latest/en-US/text/shared/optionen/01060500.html> | Already so: `…/Calculate/Other/Wildcards` = true, `SearchCriteria` = true [src]. |
| **Case sensitivity of comparisons** | Excel compares text without regard to case. `…/Calculate/Other/CaseSensitive` is **true** in the schema [src]; the help page says "off" for Excel interoperability. Files loaded from .xlsx take their own setting, so this matters for new sheets. | **Candidate**: set false (§6 item 9). Check on a build that a new .xlsx made from our blank follows the registry value and not a value stored in the blank. |
| **Text that looks like a number in a formula** | `…/Formula/Syntax/StringConversion` (no default in schema; code default not read) and `EmptyStringAsZero` = false [src]. | Leave. |
| **Function names in the interface language** | `…/Formula/Syntax/EnglishFunctionName` = false [src] | Already a listed option (docs/EUOFFICE.md §6.13). |
| **Stale results in files from other programs** | | **Already laid**: `…/Formula/Load/OOXMLRecalcMode` = 0. Note the cost below (§3.5). |

### 3.2 Dates and typed input

- Epoch 1899-12-30 against Excel's deliberate 1900 leap-year mistake: dates
  before 1900-03-01 differ [page, help page above]. Rarely matters.
- **Things turning into dates** (gene names, part numbers). Recurring:
  <https://ask.libreoffice.org/t/feature-request-option-to-permanently-deactivate-automatic-date-formatting/20523>,
  <https://biostars.org/p/393391> [snippet]. On CSV import the control is
  "Detect special numbers"; `Calc/Dialogs/CSVImport/DetectSpecialNumbers` is
  **false** here, which is the safe choice [src]. For *typing* into a cell
  there is no global off switch (none found; Excel gained switches for this
  in 2023, §5.3).
- **Layer**: nothing to change for CSV. For typed input, none.

### 3.3 Pivot tables, Excel tables, filters

- **Slicers: not supported**; on import a slicer becomes a text box
  (bugs 122475, 119807) [snippet]. Still listed as missing by Collabora in
  2026-05 [page] <https://www.collaboraonline.com/blog/format-as-table/>.
- **"Format as Table"**: now present in Collabora (the 60 built-in table
  styles, header and totals rows, banding, .xlsx round trip). Missing:
  kept in .ods, convert to range, a default style, slicers [page, same
  post].
- **Pivot charts** become ordinary charts on .xlsx save (bug 120931)
  [snippet]. Pivot UI: "requires a separate dialog box with no simple live
  preview" (HN, 2022) <https://news.ycombinator.com/item?id=31561690>.
- **Layer**: none.

### 3.4 Charts and conditional formatting

- **Missing chart kinds**, each a long-open request [snippet]: waterfall
  (120609), treemap (72992), sunburst (159180), box plot (70361), funnel
  (97832), histogram (82716). LibreOffice 26.8 keeps such charts unchanged
  through a round trip without drawing them (press coverage only)
  <https://www.debugpoint.com/libreoffice-26-8-features/>; whether this
  Collabora release has that was **not checked**.
- **Default chart colours** are a registry list:
  `org.openoffice.Office.Chart/DefaultColor/Series` (a list of colour
  values) [src]. A layer can set Office's current six accents there
  (§5.2; §6 item 10). Charts inside a file that has a theme use the theme.
- **Conditional formatting**: whole-column ranges rewritten on import,
  priority order, an awkward dialog
  (<https://ask.libreoffice.org/t/conditional-formatting-priority-not-working/127423>)
  [snippet]. None for a layer.

### 3.5 Speed on large sheets

- The most repeated complaint about Calc on Hacker News: "unusably slow"
  (2022) <https://news.ycombinator.com/item?id=33368322>; "unbearably slow"
  (2024) <https://news.ycombinator.com/item?id=39929609>; "absolutely chugs
  when it comes to recalculating" (2020)
  <https://news.ycombinator.com/item?id=23796406>.
- Known slow cases: .xlsx with hundreds of thousands of formatted empty
  rows (bug 121094), whole-column formatting (160286) [snippet]. 25.8 is
  reported to open complex .xlsx up to 30 % faster (press).
- **Layer**: one decision. euoffice sets "recalculate Excel files on load:
  always". That is the safe choice for correctness and the slow one for big
  files; "never" (upstream's default) or "prompt" (value 2) are the other
  two. Threads are on by default
  (`Calc/Formula/Calculation/UseThreadedCalculationForFormulaGroups` = true)
  [src]. Worth timing one large real workbook on the phone before keeping
  "always" there (§6 item 16).

### 3.6 CSV

- The import dialog is both loved ("blows Excel out of the water when
  handling CSV files", HN 2023
  <https://news.ycombinator.com/item?id=34631995>) and resented when it
  appears for every file (bug 74580 from 2014, at least four Ask threads)
  [snippet]. LibreOffice 25.8 added an "Always show on import" checkbox
  [page] <https://whatsnew.libreoffice.org/25.8/>. **This tree's schema has
  no such key** under `Calc/Dialogs/CSVImport` (its keys: MergeDelimiters,
  RemoveSpace, EvaluateFormulas, SeparatorType, QuotedFieldAsText,
  DetectSpecialNumbers, DetectScientificNumbers, Language, Separators,
  TextSeparators, FixedWidth, FromRow, CharSet, Encoding, FixedWidthList)
  [src]. Whether Collabora's apps show the dialog at all for a .csv was not
  traced.
- **Layer**: none needed now.

### 3.7 Saving as .xlsx

- **Column widths and row heights shift** because widths are stored in
  characters of the default font: bugs 116738, 120288 [snippet]. Upstream's
  blank is Arial 10 [src]; Excel's is Aptos Narrow 11.
- Threaded comments not supported (bug 127105 under meta 127172) [snippet].
  VBA runs incompletely [page]
  <https://help.libreoffice.org/latest/en-US/text/sbasic/shared/vbasupport.html>;
  the new Collabora desktop can run macros, not edit them [page]
  <https://alternativeto.net/news/2025/11/collabora-launches-new-open-source-collabora-office-desktop-suite-for-linux-mac-and-windows>.
- **Layer**: our own blank .xlsx (§6 item 4).

### 3.8 Keys and editing habits

| Habit | Calc | Layer |
|---|---|---|
| **Backspace on a cell** | Opens a "Delete Contents" dialog; Excel clears. A standing irritation: <https://ask.libreoffice.org/t/libre-office-7-calc-how-do-i-set-backspace-to-delete-cell-contents-without-dialog-prompt/56134>, bugs 31652, 137948 [snippet]. | `org.openoffice.Office.Calc/Compatibility/KeyBindings/BaseGroup` (0 default, 1 "OpenOffice.org legacy") [src] swaps Backspace and Delete, which only moves the problem. The real fix is one key binding. **Whether Collabora's apps show that dialog was not checked**; test first. |
| **New line in a cell** | Ctrl+Enter (Excel: Alt+Enter); Alt+Enter fills the selection, the reverse of Excel. Named in complaints: <https://news.ycombinator.com/item?id=42027429> | A key binding swap, same uncertainty as §2.8. |
| **Same as Excel already** | F2, F4, Ctrl+D, Ctrl+;, Alt+=, F9, Ctrl+Shift+Enter [page] <https://books.libreoffice.org/en/CG262/CG26218-KeyboardShortcuts.html> | |
| **Enter moves down; autocomplete of typed text** | `Calc/Input/MoveSelection` = true, `Calc/Input/AutoInput` = true [src], both as Excel. | Nothing. |
| **Android: Enter does not move to the next cell** | #3058, open [page] | Upstream. |

---

## 4. General

### 4.1 Save format, recovery, PDF

| Topic | Facts | Layer |
|---|---|---|
| Default format and the question | §2.6. | Laid. |
| **Recovery** | LibreOffice 24.2 turned on AutoRecovery and backup copies by default [page] <https://www.phoronix.com/news/LibreOffice-24.2-Released>. Keys [src]: `org.openoffice.Office.Common/Save/Document/AutoSave` (false in this schema), `AutoSaveTimeIntervall` (10), `CreateBackup` (true), `BackupIntoDocumentFolder` (false). | Collabora's apps save through their own layer (the server's idle save is 30 s, autosave 300 s [page] <https://raw.githubusercontent.com/CollaboraOnline/online/distro/collabora/co-25.04/coolwsd.xml.in>). **How the phone and desktop apps autosave was not traced.** The Android forum complaint that documents reload "without saving changes" on rotation or backgrounding (§4.4) makes this worth a real test. |
| **PDFs open in Draw for editing** | A recurring surprise: <https://ask.libreoffice.org/t/trying-to-open-pdf-document-but-it-opens-in-libre-office-draw-format/41246> [snippet] | euoffice's desktop entry should not offer itself for PDFs (euview is the viewer). Check the menu entry's MIME list. |
| **Share as PDF in one step on the phone** | Already item 4 in docs/EUOFFICE.md §6. | Small patch. |

### 4.2 Look, dark mode, interface

- **"Dated look"** is LibreOffice's toolkit; Collabora's apps have their own
  web interface. The complaints move elsewhere: input lag, missing
  settings (§4.5).
- **Dark mode** is the largest complaint cluster on Ask LibreOffice
  ("Automatic" text stays black; the page goes dark when people want it
  white):
  <https://ask.libreoffice.org/t/automatic-font-color-remains-black-on-dark-mode/123660>,
  <https://ask.libreoffice.org/t/how-to-have-dark-theme-without-it-making-the-cells-dark-also/126098>
  [snippet]. Collabora: #9059 "A better dark mode" (6 reactions, 10
  comments), #16421 transition gallery unreadable in dark mode [page]. One
  HN commenter on the new desktop app: "the styles box appears to contain
  white text on a white background".
- **Layer**: `branding.css` already sets the family colours over
  Collabora's variables, light and dark. Add to Jim's checklist: every
  panel in dark mode, and the document page staying white unless asked.
- **Zoom**: #14938 "apply last-used zoom level as default for all
  documents" (12 reactions, 22 comments), #13126 "Phone: cannot see full
  page width at default zoom" [page]. No setting exists yet.

### 4.3 Fonts, spelling, language

- Fonts the engine brings (`engine/external/more_fonts`) [src]: Carlito,
  Caladea, Liberation (+ Narrow), DejaVu, Noto Sans / Serif (and Arabic,
  Hebrew, Armenian, Georgian, Lao, Lisu), Open Sans, Source Sans, Karla,
  Gentium, Linux Libertine G, Alef, Amiri, Reem, Scheherazade, Culmus,
  OpenDyslexic, and the Agdasima / Bacasime Antique / Belanosima /
  Caprasimo / Lugrasimo / Lumanosimo / Lunasima set (drawn as free
  stand-ins for other Microsoft fonts; **which font each stands in for
  was not looked up**).
- **Dictionaries.** "spellcheck doesn't seem to be working out of the box"
  (review of the desktop app, 2025-11) [page, FOSS Force link above]. On
  Android, "german dictonary not available" is open as #16306 [page]
  <https://github.com/CollaboraOnline/online/issues/16306>. Spell-check
  itself is on (`org.openoffice.Office.Linguistic/SpellChecking/IsSpellAuto`
  = true) [src]. **Which dictionaries euoffice's two packages actually
  carry was not established**: the built tree's `share/wordbook` has only
  word lists; the dictionaries' location in the build was not found in the
  time available. This needs one look on a build: type a misspelt word in
  English, French and German (Japanese has no dictionary).
- **Document language** follows the locale
  (`org.openoffice.Office.Linguistic/General/DefaultLocale`, empty) [src].
  A blank file can carry its own language; upstream's blank .docx says
  `en-US` [src], so a French person's new document is checked as English.
  Our blanks should carry no fixed language, or one blank per language
  (§6 item 12).

### 4.4 Collabora's Android app

Only forum and tracker evidence (Play Store reviews unreadable).

- A tablet user, 2026-07, unanswered [page]
  <https://forum.collaboraonline.com/t/android-annoyances-pan-instead-of-select-frequent-reloading-etc/4829>:
  "I can't edit the document without a physical keyboard"; dragging a
  selection handle pans instead of selecting; documents reload in viewing
  mode "without saving changes" on rotation, keyboard attach or
  backgrounding; "Disconnected from server".
- 2025-04 [page]
  <https://forum.collaboraonline.com/t/what-is-the-status-of-collabora-office-android/3593>:
  "a file is read-only", "menus look incomplete", "Has this app ever moved
  beyond the rough prototyping stage?".
- Slow, choppy scrolling against Word and Excel on the same phone [page]
  <https://forum.collaboraonline.com/t/spreadsheets-and-documents-exhibit-slow-and-choppy-scrolling/1391>.
  Collabora's own 25.04 post claims "a significant performance improvement
  on Android devices" [page]
  <https://www.collaboraonline.com/blog/collabora-office-25-04-for-mobile/>.
- Open issues, label `app: android` (60 open), by comments [page]: #13404
  custom fonts (13), #5040 insert camera image (11), #5808 does not load
  the whole document (11), #2438 cannot delete more than two characters
  with the AOSP keyboard (8), #9293 app terminates when closing a document
  (6), #13476 reflowable zoom for small screens, #7306 app exits when a
  Bluetooth keyboard connects (Samsung tablet), #3058 Enter does not move
  to the next cell, #16306 German dictionary.
- Touch and phone layout: #2629 cannot select several cells in a Writer
  table, #2321 "Mobile: improve select", #15421 zooming, #12111 search box
  hidden by the keyboard, #11614 laggy rendering (5 reactions), #13396 "add
  ui_default option to start in edit mode" (so read-only-first is a known
  wish upstream; Jim has decided to keep it, docs/EUOFFICE.md §6.1).
- **Layer**: almost none of this is configuration. What a layer can do is
  not make it worse (keep patches out of the editing path) and test the
  three that lose work: rotation, backgrounding, keyboard attach.

### 4.5 Collabora's new desktop app

- Released 2025-11-26; 26.04 on Linux is a Qt6 WebEngine app with a start
  screen and template gallery; "Documents open read-only by default"
  [page] <https://www.collaboraonline.com/blog/collabora-office-26-04-release/>
  (euoffice's launcher already passes `--edit`).
- Hacker News on the launch (read through a mirror; open the thread before
  quoting) <https://hn.nuxt.dev/item/46899591>: "The lag in Collabora is
  simply unacceptable."; "Typing in a word processor should not have input
  lag in 2025."; "features are missing; and it feels clunkier than LO
  itself."; "It is actually very, very janky". Some praise for
  responsiveness too.
- FOSS Force review [page, link in §2.7]: "some key components to the UI
  needed for user configuration are missing".
- Tracker: #13598 "Cannot choose document format and name when creating a
  new document" (10 comments), #13633 Flatpak crash on hybrid graphics (8
  reactions), #13331 interface font grows with display resolution (17
  comments) [page].
- **Layer**: because the app shows few settings, the shipped defaults are
  final for most people. That is the argument for getting the blanks, the
  templates and the registry values right once.

---

## 5. What Microsoft's defaults are today

Office changed its default theme in 2023 to 2024 (Version 2307 on Windows,
16.75 on Mac); the old one is now called "Office Theme 2013 – 2022" [page]
<https://techcommunity.microsoft.com/blog/microsoft365insiderblog/office-has-a-new-default-theme/4221212>,
<https://support.microsoft.com/en-us/office/new-office-theme-e7bbfe02-d1fb-4c4d-b3b7-6a47f0cefd3f>.

### 5.1 Word

| Property | Value | Mark |
|---|---|---|
| Body (Normal) | Aptos 12 pt | [page] <https://office-watch.com/2023/new-default-styles-word-powerpoint-outlook/> |
| Headings | Heading 1 Aptos Display 20, Heading 2 Aptos Display 16, Heading 3 Aptos 14, Heading 4 12 italic | [page] same |
| Line spacing | multiple 1.16 (`w:line="278"`), 8 pt after (`w:after="160"`). Microsoft's support page still says 1.15, which describes an older template. | **[memory]** |
| Heading 1 colour and spacing | 0F4761; 18 pt before, 4 pt after | **[memory]** |
| Margins | 1 inch (2.54 cm) all round | **[memory]**, unchanged for many versions |
| Paper | Letter or A4 by region | **[memory]** |
| Before 2023 (for comparison) | Calibri 11, 1.08, 8 pt after; headings Calibri Light | [memory] |

### 5.2 PowerPoint

| Property | Value | Mark |
|---|---|---|
| Slide size | Widescreen 16:9, 13.333 x 7.5 in = 12192000 x 6858000 EMU = 33.867 x 19.05 cm | [page] <https://support.microsoft.com/en-us/powerpoint/change-the-size-of-your-powerpoint-slides> (EMU by arithmetic) |
| Fonts | Aptos Display for titles, Aptos for body | [page] Office Watch link above |
| Theme name | "Office Theme" | [memory] |
| Layouts of the default master | Title Slide, Title and Content, Section Header, Two Content, Comparison, Title Only, Blank, Content with Caption, Picture with Caption, Title and Vertical Text, Vertical Title and Text | **[memory]**; Microsoft's page names only the first two in text <https://support.microsoft.com/en-us/office/what-is-a-slide-layout-99da5716-92ee-4b6a-a0b5-beea45150f3a> |
| Title size | 44 pt on body layouts; 60 pt on the title slide, subtitle 24 pt | **[memory]** |
| Body sizes by level | 28 / 24 / 20 / 18 / 18 pt | **[memory]** |
| Bullets | "•" in Arial at every level, text size; line spacing 90 %; 10 pt before level 1, 5 pt before the others | **[memory]** |
| Body autofit | shrink text on overflow | **[memory]** |
| New slide | same layout as the slide before; after a Title Slide, "Title and Content" | **[memory]** |
| Theme colours | dark 2 0E2841, light 2 E8E8E8, accents 156082, E97132, 196B24, 0F9ED5, A02B93, 4EA72E, link 467886, followed link 96607D | **[memory]**; direction confirmed by secondary sources ("Accent 4 has changed from Gold to Turquoise") <https://techcommunity.microsoft.com/blog/accessblog/microsoft-access-rolls-out-new-office-default-theme-and-font/3971470>. Do not use the Microsoft Q&A answer that lists other values. |

### 5.3 Excel

| Property | Value | Mark |
|---|---|---|
| Cell font | Aptos Narrow 11 | [page] <https://office-watch.com/2023/excel-365-new-default-styles/> (size from a user report on Microsoft's Q&A) |
| Column width / row height | 8.43 characters / 15 pt, as Microsoft still documents it | [page] <https://support.microsoft.com/en-us/excel/change-the-column-width-and-row-height>; whether Aptos Narrow changes the effective height is unknown |
| Sheets in a new workbook | 1 | [memory] |
| Automatic conversions | Switches under File > Options > Data to stop leading zeros being removed, long numbers becoming scientific notation, and letter-number text becoming dates | [page] <https://support.microsoft.com/en-us/excel/set-automatic-data-conversions> |

### 5.4 Fonts: which free font stands in for which

Aptos is Microsoft's, "All Rights Reserved"; it can be downloaded from
Microsoft for local use but not redistributed [page]
<https://learn.microsoft.com/en-us/typography/font-list/aptos>,
<https://www.microsoft.com/en-us/download/details.aspx?id=106087>. Family:
Aptos (Light to Black, with italics), Aptos Display, Aptos Narrow, Aptos
Serif, Aptos Mono. **No free font with Aptos's widths was confirmed.** A
project called "Akasia" is described in search results as a free
metric-compatible Aptos; its repository address returned "not found" twice
this session, so it is **unverified** and must be looked at by hand before
anyone relies on it.

| Office font | Free font with the same widths | In euoffice now? |
|---|---|---|
| Calibri | Carlito | Yes (engine) |
| Cambria | Caladea | Yes (engine) |
| Arial, Times New Roman, Courier New | Liberation Sans / Serif / Mono (also Arimo, Tinos, Cousine) | Yes (engine) |
| Arial Narrow | Liberation Sans Narrow | Yes (engine) |
| Georgia | Gelasio | Yes (layer) |
| Segoe UI | Selawik (kerning not identical) | Yes (layer) |
| Aptos family | none; Selawik / Gelasio / Liberation are the closest measured (docs/EUOFFICE.md §5.3) | Aliased (layer) |
| Helvetica | Nimbus Sans, TeX Gyre Heros | No |
| Century Gothic | URW Gothic, TeX Gyre Adventor | No |
| Palatino Linotype, Book Antiqua | P052, TeX Gyre Pagella | No |
| Garamond | Garamond No. 8 (one size only) | No |
| Bookman Old Style | Bookman URW, TeX Gyre Bonum | No |
| Century Schoolbook | C059, TeX Gyre Schola | No |
| Monotype Corsiva | Z003, TeX Gyre Chorus | No |
| Tahoma | Wine Tahoma | No |
| Verdana, Consolas, Trebuchet, Franklin Gothic | **none** (the usual mappings are explicitly not width-compatible) | — |
| Wingdings, Symbol | URW Dingbats, SymbolNeu; the engine's OpenSymbol | Engine's own |

Source for the table: the Arch wiki's "Metric-compatible fonts" page, read
through a mirror
<https://cdn.jsdelivr.net/npm/arch-wiki-md-repo@0.10.84/wiki/_content/english/Metric-compatible%20fonts.md>.
Licences of the URW and TeX Gyre families were **not checked** for bundling.

### 5.5 Closing the [memory] rows

One file from each app, made new in current Microsoft 365 and saved
untouched, settles every [memory] row above:

- Word: `word/styles.xml` (docDefaults, Normal, Heading 1 to 4),
  `word/document.xml` (`w:pgSz`, `w:pgMar`), `word/theme/theme1.xml`.
- PowerPoint: `ppt/presentation.xml` (`p:sldSz`),
  `ppt/slideMasters/slideMaster1.xml` (`p:txStyles`: title and body sizes,
  bullets, spacing), `ppt/slideLayouts/*.xml` (names, `type`, placeholder
  boxes), `ppt/theme/theme1.xml` (colours, fonts).
- Excel: `xl/styles.xml` (font 0), `xl/worksheets/sheet1.xml`
  (`sheetFormatPr`).

Those three files are also the best starting point for items 1, 3 and 4
below, if Jim makes them himself: a blank file a person made in their own
Office carries no Microsoft artwork, only numbers and names.

---

## 6. The twenty changes, ranked by complaints removed per unit of work

"Cost" is the layer work, not counting an engine rebuild where one is
needed. Mechanisms marked *(untested)* were read in source and never run.

| # | Change | Mechanism | Cost |
|---|---|---|---|
| 1 | **Our own blank presentation**, built to PowerPoint's numbers: 12192000 x 6858000 slide; title 44 pt, body 28/24/20/18/18; "•" bullets at text size; 90 % line spacing; shrink-on-overflow on the body; Office's current theme colours; fonts named Aptos Display / Aptos (drawn with the installed Aptos, else Selawik); first slide a Title Slide. | **Template.** Replace `browser/templates/Presentation.pptx` (desktop) and `android/templates/untitled.pptx` (phone) from a file kept in `euoffice/`, the way the layer already lays blanks. No upstream edit. | Half a day to author and read back, plus one look in real PowerPoint. Removes §0.2 entirely. |
| 2 | **New slide after a PowerPoint "Title and Content" slide gets a title and a bulleted text box.** | **Small patch** *(untested)*, `engine/sd/source/ui/view/viewshe3.cxx` near line 210: where it says `if (eStandardLayout == AUTOLAYOUT_TITLE)`, also accept `AUTOLAYOUT_OBJ`, giving `AUTOLAYOUT_TITLE_CONTENT`. One line, both trees, via `layer.py`. Optional second line: the same for `AUTOLAYOUT_NONE` only when the previous slide has a title placeholder (covers section-header and custom layouts); needs more care. An alternative is one line in `oox/source/ppt/slidepersist.cxx` (`XML_obj` → 1), which also changes how such slides are written back; riskier. Engine C++: needs Jim's sign-off and an engine rebuild. | An hour to write; an engine build to prove. Removes the complaint Jim named, for imported decks. |
| 3 | **Our own blank document** with Word's current Normal and headings: Aptos 12, Word's line spacing and space after, 1 inch margins, Heading 1 to 4, paper by locale, `compatibilityMode` 15 kept, no fixed language. | **Template.** `browser/templates/TextDocument.docx` and `android/templates/untitled.docx`. | Half a day. Needs §5.5 for the exact spacing. |
| 4 | **Our own blank workbook**: Aptos Narrow 11 (falls to Liberation Sans Narrow), Excel's default column width and row height, one sheet. | **Template.** `browser/templates/Spreadsheet.xlsx`, `android/templates/untitled.xlsx`. | Two hours. Check that column widths open the same in Excel. |
| 5 | **A short gallery of good presentation templates in place of the dated set**: keep the few that hold up, add four to six plain modern ones with correctly sized masters and theme colours. | **Templates** + the gallery list (`browser/templates/templates.js`, already steered from `branding.js`); `desktop/build.sh` 4b converts them. | Design time: days. Jim chooses from candidates, as with the marks. |
| 6 | **More Office fonts drawn with a same-width free font**: Century Gothic, Palatino / Book Antiqua, Bookman, Century Schoolbook, Helvetica, Garamond, Tahoma. | **Fonts + aliases**: add to `fonts/fetch_fonts.sh` and `engine/fc_euoffice.snippet`. First read each licence. | Half a day. Each added family costs package size (a few MB). |
| 7 | **Office's theme colours as the default chart colours** (new charts in new files look like Excel's). | **Registry**: `org.openoffice.Office.Chart/DefaultColor/Series` in `engine/euoffice.xcd` *(key exists; effect in the apps untested)*. | Minutes. |
| 8 | **Look for a real Aptos twin again** (Akasia, or anything since). | **Font**, the way Gelasio was added, if one exists and its widths check out against Jim's Aptos. | An hour to check. Large gain if real: Aptos is now the default in every new Office file. |
| 9 | **Text comparisons in new sheets ignore case, as Excel** (`="a"="A"` is true; affects VLOOKUP, COUNTIF). | **Registry**: `org.openoffice.Office.Calc/Calculate/Other/CaseSensitive` = false *(exists, default true; check a new .xlsx follows it)*. | Minutes plus one check. |
| 10 | **Spelling works at first start in en, fr, de**: confirm the dictionaries are in both packages; add what is missing; documents take the interface language. | **Build check**, then build flags or bundled dictionaries; blanks without a fixed language (item 3). | An hour to check; unknown if something is missing on Android (#16306 suggests it is). |
| 11 | **Backspace clears a cell without a dialog** (if the apps show the dialog at all). | **Key binding** in `org.openoffice.Office.Accelerators/PrimaryKeys/Modules/com.sun.star.sheet.SpreadsheetDocument` or Collabora's own key table *(which one applies: not traced)*. | An hour to find out; minutes to lay. |
| 12 | **Alt+Enter makes a new line in a cell**, as Excel. | Same as 11. | With 11. |
| 13 | **Word's heading and style keys** (Ctrl+Alt+1 to 3 for headings, F12 Save As) alongside the existing ones, not instead. | Same mechanism as 11; additive bindings only, so nobody loses a key they know. | Half a day including the tracing. |
| 14 | **Do not capitalise the first letter of every line in slides and cells.** | Autocorrect defaults *(location not confirmed: not a registry key; upstream issue #16427 is open)*. | Unknown until located. |
| 15 | **A real "Section header" and "Title only" geometry** in the layout list, matching PowerPoint's. | **File** named by `org.openoffice.Office.Impress/Misc/LayoutListFiles` (our own `layoutlist.xml`) *(untested; limited to the engine's existing layout types)*. | Half a day. Modest gain. |
| 16 | **Decide "recalculate Excel files on load" per device**: keep "always" on the desktop, consider "never" or "prompt" on the phone if a large workbook is slow to open. | **Registry**, already laid: `org.openoffice.Office.Calc/Formula/Load/OOXMLRecalcMode` (0 / 1 / 2). | A timing test. |
| 17 | **Share as PDF in one step on the phone.** | **Small patch** (docs/EUOFFICE.md §6.4). | As estimated there. |
| 18 | **The desktop entry never offers euoffice for PDFs**, so a PDF does not open as a drawing. | **Layer file**: the menu entry's MIME list. | Minutes. |
| 19 | **A short "what will not survive" note** in the app's help or first-run page: SmartArt and newer charts are shown but not editable; Morph is dropped; fonts not installed are drawn with the closest one. | **Layer text** (en, fr, ja, de). | An hour. It turns surprises into expectations. |
| 20 | **A release check that every blank and template we ship opens cleanly in real Word, Excel and PowerPoint** (no repair prompt, no compatibility banner, sizes right). | **Process**, one page in the checklist. | An hour per release, only when templates change. |

**Not on the list because no layer can do them**: real layouts per master,
editing master slides in the online interface, SmartArt, Morph, exact
autofit, the line-height algorithm, slicers, LAMBDA, spill, new chart kinds,
threaded comments, typing lag, the phone's selection and scrolling.

**Already done by the layer or by this Collabora release**: Microsoft
formats by default, no keep-format question, Excel formula syntax, Office
lock files, word completion off, one sheet per workbook, wildcards in
formulas, safe CSV import, Word's current compatibility mode, a tabbed
interface, track-changes display like Word's.

---

## 7. Could not be verified

- Any Bugzilla count, status or exact title (bot wall): all [snippet].
- Reddit, Google Play and F-Droid reviews: not read.
- Microsoft's exact Word line spacing, PowerPoint placeholder sizes, bullet
  and spacing values, layout list, and theme colour values: [memory], §5.5
  says how to settle them.
- "Akasia", the claimed free Aptos twin: address not found.
- The new-slide behaviour in §0.1 and the patch in item 2: read in source,
  never run. The first thing to do on a build is open a PowerPoint-made
  deck, stand on a body slide, and add a slide.
- Whether Jim's complaint came from a blank presentation, a gallery
  template or an imported deck. For the blank, the source says a new slide
  after the title slide *should* get "Title, Content"; if it does not on
  his build, there is a second cause not found here.
- Which key table (engine accelerators or Collabora's JavaScript) wins in
  the apps; whether the apps show Calc's Backspace dialog or the CSV
  dialog; where the autocorrect switches live.
- Which spelling dictionaries the two euoffice packages carry.
- How the phone and desktop apps autosave, and whether the reload-loses-
  changes report (§4.4) applies to this release.
- Whether registry values in `euoffice.xcd` (chart colours, case
  sensitivity) reach documents created from a blank file, which may carry
  its own setting.
- `Common/Misc/FontsUseWinMetrics`: exists; meaning not confirmed.
- Licences of the URW and TeX Gyre fonts for bundling.
- Whether Collabora's Zotero has the bookmarks-only limit of the LibreOffice
  plug-in.
- Collabora's SDK page for interface defaults (`ui_defaults`): unreadable.
