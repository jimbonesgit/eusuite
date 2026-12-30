# eureferences — notes

Status: **the core, a desktop window, a References panel inside euoffice on the desktop, and the Word and Google Docs
add-ons (for sideloading) are built and tested; neither add-on has been in a real Word or Google Docs yet, nor in a
store** (2026-12-04, second round 2026-12-06, Word documents 2026-12-15, the window 2026-12-16, inside euoffice and
the add-ons 2026-12-19: "In euoffice" and "The add-ons" below). `eureferences-core` is a plain-Kotlin
module with no screen: it reads citations and reference lists by rule, matches
them both ways, holds a library (BibTeX, CSL-JSON, RIS files, or the person's
Zotero read live), resolves loose references, writes every CSL style, Zotero's
own format, through a processor of ours (15 styles and 63 languages come with
it, any .csl file can be added, and the person makes their own; "The styles"
below), proposes corrections,
writes a library back out as CSL-JSON or BibTeX, and reads and writes the live
citations of a Word document in Zotero's own fields ("Word documents" below). Tested only by its own unit
tests (`scripts/gb :eureferences-core:test`), beside Zotero's own citeproc.js on made-up works, and, once, on Jim's own Zotero
library ("The real library" below); never on a real manuscript. A phone app since 2026-12-20 ("The phone" below).
Not built: the add-ons' store listings (Jim's, docs/DEVELOPER_STEPS.md step 14). "Check online" is a page on the computer since 2026-12-21, but it has never
spoken to the real Crossref (a stand-in on this computer only, by rule). **Mark: R14 (Jim, 2026-12-04)**: the mortarboard, its tassel three
growing dots ("i like r14, is clever"), chosen from round 2
(`docs/marks/eureferences-candidates-2.png`; he took none of round 1, R1 to
R8: "always some icon element, some dots playing a role"). Its source is
`docs/marks/eureferences/mark-R14.xml` (drawn by
`docs/marks/eureferences-candidates-2.py`). The window carries it
since 2026-12-16, unchanged.

## What it is (Jim, 2026-12-04)

> "able to understand common reference formats thguoh logic and match to
> bibliography and vice versa, connect to reference manager including homebrew
> or zotero, and able to check internet to confirm and correct. not needing ai
> baked in, just to build it. to be able to integrate ofc with euoffice, but
> ideally also gdocs and word, as add ons, because the automatching feature
> would be awesome for most people. basically can be kinda like overleaf latex
> style of just refer to what it is and then the program can correct it."

So: write a reference however it comes to mind, and the program works out
which work is meant and puts it right, in the text and in the bibliography.

## The phone (2026-12-20; Jim: "no eureferences in mobile?")

`eureferences/` is the desktop window's own library, documents and bring-in screens on a phone: `shared/Store.kt` and
`shared/Screens.kt` are compiled by both, and what differs (picking and saving files, Zotero) is handed in. No internet
and no permission. Zotero has an Android app (Jim has it, 2026-12-23), but Android keeps each app's storage to itself and eureferences has no internet, so on a phone it reads nothing of Zotero's: the library comes in as a file (Zotero's export, or
eureferences' own from the computer), shared to it or opened from it.

## Beside Zotero's library, row by row (2026-12-21)

Jim, 2026-12-21: "eureferences needs full support for like tags and the way folders work and pdf reader and all
that. we are going full out here." What Zotero's library does, against what eureferences does today on the phone and
the computer. **yes** = there and tested; **partly** = there with the gap named; **no** = not there. Kept honest: a row
changes only when the code and its test are in.

| Zotero's library | eureferences | What exactly |
|---|---|---|
| Collections inside collections | yes | Folders in folders, any depth (`Arrangement`, `ArrangementTest`). |
| An item in several collections | yes | "Also in", ticks in Folders…, drag onto a folder; Shift-drag moves. |
| The person's own order of collections | yes | Zotero sorts them by name; here they stand as left: drag before / into / after (computer), Move up / down / to (both). |
| Drag items onto a collection | yes (computer) | By the system's own drag since 2026-12-23, so the same hold carries works onto a folder and out of the window ("Dragging" below). The phone has the menu and the selection bar instead. |
| Unfiled items | yes | "In no folder". |
| Trash, with restore | yes | "Bin": works with their folders, tags, notes; Put back; Empty. A deleted folder is not kept in the bin (its works stay), only the Undo chip brings it back. |
| Tags on items; automatic tags told apart | yes | Zotero's tags are marked "From Zotero". |
| Tag selector: filter by one or several | yes | Chips in the side list, every chosen tag must hold. |
| Tag selector: only the tags of what is shown, filter box, "show automatic" | yes | The side list shows the tags of the folder or view that is open, each with how many works choosing it would leave; a box to find one when there are many; "Tags that came from Zotero" on or off (2026-12-21). Every chosen tag must hold; there is no "any of these". |
| Coloured tags, at the top, a dot on the item | yes | Eight colours. No number keys 1 to 9 to assign them. |
| Rename, merge, delete a tag everywhere | yes | On "All tags": Rename, Merge into another… (works, saved searches and the colour follow), Delete; each taken back by Undo. |
| Tags read from imports, written on export | yes | Zotero live and RDF, BibTeX/BibLaTeX `keywords`, RIS `KW`, CSL JSON `keyword`; written back to each, and our own file (`ArrangementTest`: every kind of file out and in again). |
| Saved searches | yes | A folder that fills itself: words, tags, kinds, years, folder, with file / note. |
| Advanced search (any field, is / contains / before, match any or all, nested) | partly | Only the conditions above, all of which must hold. |
| Quick search: titles-creators-year / all fields and tags / everything | yes | Every field, tags, notes and file names; with "Also inside the PDFs" (2026-12-21) the words of the linked PDFs that are on this device too ("Search inside the PDFs" below). No narrower mode than every field. |
| My Publications | no | |
| Duplicates, and merging them | yes | By DOI, ISBN, or title + first name + year; keep one, it takes what only the others knew; "Merge all". No field-by-field choice of which version wins. |
| A preprint and its published version as one work | yes (Zotero: no) | "Preprints and their published versions" below (2026-12-23). Zotero keeps two items, and its duplicate merge refuses two of different types. Here: made one when the works say so, proposed with reasons when title, authors and dates fit, by hand otherwise; the published one is cited, the preprint kept inside; split exactly. A changed title is not found by rule. |
| Noticing online that a preprint was published | partly (computer) | "Look online…": Crossref, and arXiv for its own papers (2026-12-24), per preprint, on a press. Nothing unattended. Tried only against a stand-in. |
| Notes on an item | yes | Plain text. Zotero's formatted notes come over and are shown as plain text; the formatting is kept only until the note is changed here. |
| Notes standing alone | yes | A place of their own at the side, "Notes on their own" (2026-12-22): add, change, find by a word, copy, put with a work, and a work's note let stand on its own. Zotero's come over with their folders and tags, shown as words under the note. A note is not listed inside a folder's works and its folders and tags cannot be changed here yet; plain text only. |
| Attachments: linked files | yes | By path; opened in the person's own program. On the phone a linked PDF is fetched one at a time when asked for ("A PDF on the phone, when asked for" below; eusync's half is not built yet). |
| Attachments: stored copies, web snapshots, links to pages | yes, as Zotero has them (computer, 2026-12-23) | Read from Zotero's own folder ("Zotero's folder" below): a stored file and a snapshot by its place in `storage/<key>/`, a linked file by its path or Zotero's base folder, a link by its address; a file Zotero has not downloaded is listed and said. Opened where they are, never copied by the reading. "Bring my PDFs over" still copies linked PDFs into eureferences' own folder when asked. eureferences makes no snapshots of its own. |
| Related items | yes | Both ways; come over from Zotero. |
| Every item type and field | yes | CSL's 45 kinds, every field of each (`Fields`), which is what Zotero's own kinds become; "Extra" lines are read. Zotero-only fields with no CSL name (e.g. "Library catalog" variants) stay in Extra. |
| Creators of every role, one or two fields | partly | Every CSL role; an organisation as a single name. Typed one a line as "Family, Given", not Zotero's row per creator with a switch. |
| Sorting, columns chosen per collection | yes (computer) | Eight columns (the mark of a file among them), chosen and remembered per folder, sorted by their headings, made wider and narrower by dragging the edge between two headings (2026-12-23); the phone has two-line rows and a sort choice. No drag to reorder columns; no secondary sort. |
| PDF reader inside the program | yes | "Reading a PDF" below: pages one under another, zoom, find, the file's contents, the page it was left at. No two pages side by side, no rotating, no page thumbnails, no following a link inside the PDF. "Open with my default program" stays beside it. |
| Highlights, notes, area annotations | partly | Highlights in six colours with a comment, a note at a point, an area; kept in `annotations.json`, never in the PDF. No underline of our own, no ink, no text boxes, no picture of an area, and marks are not written into the PDF for other programs. A highlight is within one page. |
| Annotations into a note | yes | "Copy the marks into a note": each quotation with its page and comment, as plain text (no link back to the place). |
| Zotero's own annotations shown | partly | Read from Zotero when it is open (highlight, underline, note, area), shown and never changed; ink is left out. Tested on made-up answers in Zotero's shape, never against a real Zotero. Not carried by a Zotero RDF file. |
| Retrieve metadata for a PDF | partly (computer, 2026-12-23) | A PDF dropped between the works of the list becomes a work by what the file alone says (`FromFile`): the DOI printed on its first two pages, the title and author the file names for itself, the year in its name. Nothing is asked of anybody; "Check online" on that work is the person's next press. |
| Rename files from metadata | no | |
| Check a work against the public record, take corrections field by field | yes (computer) | "Check online" below: Crossref, PubMed, or Open Library for a book by its ISBN, asked only when pressed, after showing what is sent. Not on the phone, which has no internet. Never run against the real Crossref. |
| Add by identifier (DOI, ISBN, PMID) | yes (computer) | A typed DOI (Crossref), PubMed number (PubMed) or ISBN (Open Library): "By its number" on Bring in asks when the button is pressed, shows the work, adds it when told to. No arXiv id (it needs its own record). |
| Import: BibTeX, BibLaTeX, RIS, CSL JSON, Zotero RDF | yes | |
| Import: EndNote XML, MEDLINE/nbib, MODS, MARC, RefWorks, Mendeley/Citavi databases | no | |
| Export: the same five, and our own file with folders | yes | No Zotero-RDF "with files" bundle, no CSV, no COinS/MODS/TEI/Wikipedia. |
| Citation styles: any CSL style and language | yes | "The styles" above. |
| Quick copy | yes (computer) | Copy citation / entry / list in the chosen style from the menu and the selection bar, with italics; Ctrl+C on the table copies the citation; a work dragged out of the window drops its citation, plain and with italics (2026-12-23). No per-site style. |
| Sync between the person's devices | yes (2026-12-22) | Not Zotero's servers: eusync carries what each device changed ("The same library on every device" below). Tested between programs on one computer; never on a real phone or a real Drive. |
| Timeline, reports, feeds, groups | no | Not planned here. |

## The parts

- **Reading references by rule.** Recognise the common styles (author–date,
  numbered, footnote; APA, Harvard, Vancouver, Chicago, IEEE and the like) in
  running text and in a reference list, by plain parsing. No AI built in.
- **Matching both ways.** Each citation in the text to its entry in the
  bibliography, and each entry back to where it is cited: what is cited but
  missing from the list, what is listed but never cited, what is cited two
  different ways.
- **Refer loosely, get it corrected.** Like a LaTeX cite key: name the work
  roughly ("Smith 2019", a short title, a key) and the program resolves it to
  the one work and writes the citation and the entry in the chosen style.
- **A reference manager behind it.** The person's own Zotero, or a library of
  our own ("homebrew"). euoffice already plans Zotero from the person's own
  Zotero on the desktop (`docs/EUOFFICE.md`); this should be the same
  connection, not a second one.
- **Checking against the internet, when asked.** Confirm an entry against the
  public record of the work and offer corrections (wrong year, misspelt
  author, missing DOI). Works without internet for everything else.
- **Where it shows up.** In euoffice as part of the family. Ideally also as
  add-ons for Google Docs and Word, because the matching is useful to people
  who will never use the rest of the family.

## What is built (2026-12-04, 2026-12-06)

`eureferences-core/` (package `com.eumeter.eureferences`), pure JVM, no
dependencies at all (it has its own small JSON reader), so euoffice, a desktop
app or a phone app can each take it as it is. Rules only, no AI.

| File | What it does |
|---|---|
| `Model.kt` | `Person`, `Work` (authors, year, title, container, volume, issue, pages, DOI, URL, publisher…). |
| `Names.kt` | Names made comparable: accents, particles (van, de, von), ü = ue, a "near miss" (a letter or two off); author lists in every common order. |
| `InText.kt` | Citations in running text: author–date in brackets and in the sentence ("Smith and Jones (2019, p. 4)"), several per bracket, 2019a/b, numbered ([1], [2–4], [1, 3], [3, p. 14], superscripts, ^1), keys (`@smith2019`, `[@a; @b, p. 4]`, `\cite{a,b}`). With what the list and the library know (`ReadHints`, filled in by the matcher), also: numbers in round brackets "(1)", "(2–4)", "(3, p. 14)"; MLA's "(Tanaka 14)", "(Brandt, Ledger 201)", "(Tanaka)" and the page alone "(14)"; a family name of several words in the sentence ("García Márquez (2019)"); and an `@name` in prose only when it is a known key. See "What is only read with the list to go by". |
| `RefList.kt` | Finds the list under its heading (English, French, German, Japanese) and reads each entry into fields: APA, Harvard, Chicago author-date, Vancouver, IEEE, MLA; an unknown shape gives what could be found plus the raw text. |
| `Matcher.kt` | Citation → entry and entry → citations, and the report (below). It works out what the reader may safely read from the list it found (`hints`). |
| `Library.kt` | `ReferenceLibrary` (works, by key, by DOI, by words), `ListLibrary` (`load` and `save` a file by its ending), importers `BibTex`, `CslJson` (what Zotero exports), `Ris`; writers `CslJson.write` and `BibTex.write`, each read back to the same works. |
| `Zotero.kt` | `ZoteroLibrary`: the person's own Zotero as a `ReferenceLibrary`, read live from Zotero's local API through an injected `ZoteroFetch`; `ZoteroUnavailable` says in plain words why it could not be read; `ZoteroLocal` is the one fetch that opens the localhost connection. |
| `Json.kt` | The core's own small JSON reader and writer (no dependency). |
| `Resolver.kt` | A loose reference ("Smith 2019", a key, a DOI, a few title words) → the one work, or the candidates when unsure. |
| `CslStyle.kt`, `CslLocale.kt`, `CslItem.kt`, `CslText.kt`, `CslEngine.kt` | Our CSL 1.0.2 processor: a style and a language read, a work's fields, text with its looks, and a whole document written ("The styles"). |
| `Hand.kt` | One face for whatever writes a style (`Hand`); `CslHand` is a CSL style at work in a language. |
| `Styles.kt`, `StyleFolder.kt`, `StyleEdit.kt` | The styles at hand and how one is found; the folder they are kept in (JVM); a style changed by plain choices. |
| `Format.kt` | The six styles of before, by hand: still what the check falls back to where no CSL files are at hand. A work as a citation and as a list entry in APA 7, Harvard, Chicago author-date, MLA 9, Vancouver, IEEE. `entry` is plain text; `entryStyled` is the same text as a `Styled` (text + the ranges in italics). `NumberForm`: a numeric style's numbers as [1], (1) or ¹. |
| `Corrections.kt` | `propose(text, library, style, numberForm)` → a list of edits (span, old, new, reason, and the italics of the new text); `apply(text, edits)` applies exactly the edits passed in and refuses stale or overlapping ones. Nothing is ever applied by itself. |
| `Lookup.kt` | `WorkLookup` (by DOI; by title + author + year), `Compare` (differences → proposed field corrections, taken one by one), `CrossrefLookup` for api.crossref.org. |
| `LiveCitations.kt` | A citation as Zotero keeps it inside a document: the field's code and JSON, a work's address, the document's settings. Mendeley's is read too; EndNote's and Citavi's are recognised and never touched. |
| `WordFile.kt` | A .docx read and changed: its live citations, the works it carries, `linked` (typed citations made live), `restyled` (another style), `mended`. |
| `Check.kt` | The check from a terminal (`runCheck` is the same without the terminal, for tests). |
| `LiveStyle.kt` | Live citations written in a style, wherever they are kept: one reckoning of numbers, year letters and the list for `WordFile.restyled` and for euoffice. |
| `EditorRules.kt` | `EditorRules`: what an editor asks (check, search, cite, restyle), answered with places as words an editor can find, never offsets; `Markdown.plain`: the editor's Markdown back to the text as typed. Nothing of the JVM: the add-ons run this very file compiled to JavaScript. |
| `Editor.kt` | `EditorDesk`: `EditorRules` for euoffice, with the window's library (and Zotero when ticked) and a long .docx read from its file. |
| `Platform.kt` | The JVM's answers to the five things the rules ask of a platform (Unicode forms, Han letters, SHA-256, a random number, a group's place in a match). The add-ons carry their own (`eureferences/addins/kotlin/Platform.kt`). |
| `LibraryFiles.kt`, `Crossref.kt` | The JVM's side of `Library.kt` (a library file loaded and saved) and of `Lookup.kt` (Crossref over the network), kept apart so the rest compiles to JavaScript. |
| `EditorHelper.kt` | The same over a pipe, one JSON line each way: `eureferences --editor`, started by euoffice's door only. |

### Running the check

    scripts/gb :eureferences-core:jar
    java -cp eureferences-core/build/libs/eureferences-core.jar:<kotlin-stdlib.jar> \
      com.eumeter.eureferences.CheckKt <text file or .docx> [library.bib|.json|.ris | --zotero] \
      [--style=<any style here, by its file's name, or one of the six old names>] \
      [--numbers=square|round|superscript] [--entries] \
      [--live=<new .docx>] [--restyle=<new .docx>]

It prints the report; with a library, also the corrections it would propose
(it never changes the file). `--entries` lists every entry as the fields it
was read into, to see what the rules made of it. `--numbers` says how a
numeric style sets its numbers, [1], (1) or ¹; without it, numbers already in
the text stay as written and new ones go in square brackets. The text file is
plain text, Markdown or a Word document. `--live` and `--restyle` write a
changed copy of a Word document, never over a file that exists.

**The network.** The check opens no connection of any kind, with one
exception that has to be asked for by name: `--zotero` takes the library
from the person's own Zotero on the same computer (localhost only, read
only; next section) instead of from a file. Without that word nothing is
ever asked of Zotero, and no public service is asked anything in any case.
If Zotero is closed, or its switch is off, the check says so and stops.
`--zotero` has never been run: see the honest note below.

### What each line of the report means

- **Cited but not in the list**: a citation with no entry.
- **In the list but never cited**: an entry nothing points at.
- **Ambiguous**: two or more entries fit a citation equally (two "Brandt 2021"
  with no a/b); the program does not choose.
- **Year differs**: the names fit exactly one entry, the year does not.
- **Author spelled differently**: the year fits one entry and a name is a
  letter or two off (Tanaca / Tanaka).
- **Authors differ**: first author and year fit one entry, but the citation
  names a different number of authors (Okafor 2019 for a work by three).
- **Year letter on one side only**: 2021 against 2021a, one candidate.
- **Possibly one work cited two ways**: two unlisted citations a slip apart.
- **Duplicate entries**: same DOI, or same first author, year and title.
- **No reference list**: citations, but no heading that opens a list.

### The styles (2026-12-20)

Jim: "wildly underdeveloped in citation formats and things - use zoteros public and open formatting stuff to your
advantage. we can do everything zotero can, with a system that interfaces nicely with them, and more." A style is a
CSL file (Citation Style Language 1.0.2), the open format Zotero, Mendeley and the journals use. What writes it is
ours: plain Kotlin, nothing of the JVM, one engine for the window, the phone, euoffice's helper and the add-ons.

**What comes with it.** The 15 styles and 63 languages the Zotero program ships, unchanged, from the CSL project under
CC BY-SA 3.0 (`eureferences-core/src/main/resources/csl`, `NOTICE.txt`; each file names its makers): ACS, AMA, APA 7,
APSA, ASA, Chicago 18 (author-date, notes, shortened notes), Elsevier Harvard, Cite Them Right Harvard, IEEE, MHRA,
MLA, Nature, NLM/Vancouver. The six names used before (APA7, HARVARD, CHICAGO, MLA, VANCOUVER, IEEE) still open the
style they stood for, and a style Zotero renamed is found under its old name.

**More styles.** "Add styles": from a .csl file (also dropped on the window, or opened); on the computer from the
person's own Zotero (`~/Zotero/styles`, read only, at a press). A journal's style that only points at another says so
when that other is missing. `scripts/eureferences-styles.sh` fetches the whole public collection for a person who wants
it; it is never run by the program, and was not run here. A file that cannot be read is named with the line.

**The person's own.** "Make one of my own" from any style: how many names and then et al., "and", "&" or nothing,
first names, capitals, quotation marks, italics, the date, DOI and address, order, a line for the same authors, the set-in
lines, how numbers stand. The person's own works show every choice at once. Below, the CSL text itself, read as it is
typed, with what is wrong and its line. Saved as a .csl file any CSL program installs, with the makers of the style it
came from kept in it, as the licence asks. A choice a style answers in several ways reads "as it came" until chosen.

**Choosing.** Search by name, field or kind; what was used lately first, then the person's own, then by how a style
cites. Never a list by the alphabet. The language is the style's own or any of the 63.

**A citation** can hold several works, each with a place (29 kinds), words before and after, its names left out. Notes
styles write the full note, the short one and "ibid." by the note each citation stands in.

**A Word document** goes from a style in the text to one in footnotes and back: the citations move into new footnotes as
Zotero's own fields, or out of them (`WordFile.restyled`). A footnote with other words in it keeps them.

#### Beside Zotero's own processor

`CslOracleTest` writes 110 made-up works of every kind and a paper of 38 citations (repeats, pages, several at once,
words around) with our engine and with Zotero's citeproc.js, run from outside under node and never copied here, read or
ported. It runs only when `EUREF_CITEPROC`, `EUREF_STYLES` and `EUREF_LOCALES` name them. Each citation and entry is
compared letter for letter, then with its italics, bold, small capitals and raising.

Run of 2026-12-20, each style in its own language: **99.52 % of 7,640 letter for letter, 99.52 % with every look**.

| Style | Compared | Same text | Same text and looks |
|---|---|---|---|
| american-chemical-society | 512 | 99.2 % | 99.2 % |
| american-medical-association | 512 | 99.6 % | 99.6 % |
| american-political-science-association | 512 | 99.8 % | 99.8 % |
| american-sociological-association | 512 | 99.4 % | 99.4 % |
| apa | 508 | 99.4 % | 99.4 % |
| chicago-author-date | 506 | 99.8 % | 99.8 % |
| chicago-notes-bibliography | 500 | 99.8 % | 99.8 % |
| chicago-shortened-notes-bibliography | 506 | 99.6 % | 99.6 % |
| elsevier-harvard | 512 | 99.0 % | 99.0 % |
| harvard-cite-them-right | 512 | 99.6 % | 99.6 % |
| ieee | 512 | 99.6 % | 99.6 % |
| mhra-notes | 500 | 99.8 % | 99.8 % |
| modern-language-association | 512 | 99.4 % | 99.4 % |
| nature | 512 | 99.0 % | 99.0 % |
| nlm-citation-sequence | 512 | 99.6 % | 99.6 % |
| all | 7,640 | 99.52 % | 99.52 % |

The same 15 styles in other languages (98.96 % of 38,200 with the own language counted in, 98.85 % with looks):

| Language | Same text | The lowest |
|---|---|---|
| de-DE | 99.5 % | elsevier-harvard 99.0 % |
| fr-FR | 99.5 % | elsevier-harvard 99.0 % |
| ja-JP | 96.9 % | american-sociological-association 92.0 % |
| en-GB | 99.3 % | american-political-science-association 96.7 % |

The other 58 languages were read and write (`StylesTest`), and were not compared.

Every kind of difference left:

- Initials of a name half hyphenated ("Mei-ling"): ours keeps "M.-L.", theirs drops to "M." or "M ling".
- "———" for the same authors follows the order of the list, so it differs with the line below.
- A list's order where the sort keys are equal or a work has no author: one or two entries stand elsewhere.
- Theirs puts in what reads as a slip, and ours does not: Nature "(1890–(1911))", ACS "buoy?.", ASA's doubled marks
  ““Letters””, MLA "[NO_PRINTED_FORM]", Japanese "44年紀元後".
- Chicago shortened notes: a comma before a suffix goes inside the closing quotation mark here, outside there.
- A raised "o" in "nᵒ": one letter here, a raised "o" there. The same on paper; counted as equal.
- Japanese: whether a comma stands before と after three names or more, the order of 紀元後 and 年, and "in press年", which
  ours writes without the 年. APSA in British English: theirs takes the American date order the style has for en-US.

#### Beside Zotero, for a person writing a paper

| | Zotero | eureferences |
|---|---|---|
| Any CSL style, any CSL language | yes | yes |
| Find and install styles from inside the program | yes, online | from a file, or from Zotero's folder; no internet. The whole collection by a script |
| A style changed without writing CSL | no (a code editor) | yes, by plain choices, seen on your works |
| Place, label, prefix, suffix, names left out, several in one citation | yes | yes: to copy, in Word, in Google Docs |
| Only the names ("Okafor et al. (2019)") | by hand | copied ready; in a document read and kept |
| Citing while typing, live, in Word on the desktop | yes, its plugin | an add-in, for sideloading, never yet tried in a real Word |
| In LibreOffice | yes, its plugin | euoffice on the desktop; not LibreOffice itself |
| In Google Docs, live | yes | as text only |
| A document's style and language changed, live | yes | yes, on a .docx; into footnotes and back too |
| Works in the list that are not cited, works left out, an entry rewritten by hand | yes | **no**: a list edited so in Zotero is left as it is |
| Journal names abbreviated | yes (MEDLINE's list) | **no**: a style gets the short name only when the work has one |
| Typed citations found and made live | no | yes |
| Citations and list checked against each other, corrections proposed | no | yes |
| Formatted and HTML copy; BibTeX, BibLaTeX, RIS, CSL-JSON, Zotero RDF in and out | yes | yes |
| Other formats in (EndNote XML, MEDLINE, MARC, MODS…) | yes | **no** |
| Folders, saved searches, coloured tags, notes, related works, duplicates, bin | yes | yes |
| Works caught from a web page, or by DOI or ISBN | yes | **no**. What Zotero caught comes over; a work already here can be checked against Crossref on the computer |
| PDFs kept, read and marked; full text searched | yes | links to files only |
| Synced between devices; shared groups | yes | devices: **yes**, by eusync, switched on in Settings (2026-12-22); groups: **no** |

### Zotero, and the one connection

Two routes, the same works either way. **A file**: Zotero's own export (CSL
JSON, BibTeX or RIS) read into a `ListLibrary`. **Live** (written
2026-12-06): `ZoteroLibrary`, one more `ReferenceLibrary`, over the
connection euoffice already uses (`docs/EUOFFICE.md` §4, §4.1), not a second
design: Zotero 7's local API at `http://localhost:23119/api/`, user id `0`,
no key, once "Allow other applications on this computer to communicate with
Zotero" is on. Nothing leaves the computer and nothing is written to Zotero.

- **What it asks.** `GET users/0/items/top?format=csljson&sort=dateAdded&direction=asc&limit=100&start=N&v=3`,
  a page of 100 at a time, until the count in Zotero's `Total-Results`
  header is reached (or, if Zotero sends none, until a page comes back
  short). Plain requests with no key and no header of ours but a generic
  program name, as euoffice's probe (`items/top?limit=1&v=3`, which
  `ZoteroLibrary.unavailable` also asks). Items come as CSL-JSON, which
  `CslJson` already reads; an attachment standing alone is skipped, and a note
  standing alone is kept as one (2026-12-22, "Notes that stand alone" below).
- **Read once, then held.** `ZoteroLibrary.open(fetch)` reads the library and
  keeps it; `refresh()` reads it again and keeps the old one if Zotero has
  gone. Only the person's own library (`users/0`), not group libraries.
- **A work's key** is the item's citation key when Zotero gives one, else
  what Zotero gives as the item's id (the item's own address,
  `http://zotero.org/users/…/items/ABCD2345`), which is what a host needs to
  write a live Zotero field; `byKey("ABCD2345")` finds it too.
- **When it cannot be read**, `ZoteroUnavailable` carries a reason and a
  sentence to show as it is: Zotero is not running (nothing answers); the
  allow-other-applications switch is off (Zotero answers 403), with where
  the switch is; something answers but has no library API (404: a Zotero
  older than 7); anything else.
- **The fetch is injected** (`ZoteroFetch`: an address in, status + body +
  `Total-Results` out, null for "nothing answered"). Tests pass hand-written
  fixtures in Zotero's shape. `ZoteroLocal` is the one real fetch; it refuses
  any address that is not `http://localhost:23119/api/…`, and the only thing
  that ever calls it is the check with `--zotero` (or a host that chooses to).

**What a real Zotero answers** (Zotero 10, 2026-12-16). The library is asked
for with `format=json&include=csljson`: each item comes in an envelope with its
key and its library, and its CSL inside as TEXT holding a list of one (the web
API gives an object there). `format=csljson` alone is not enough: an item with
a citation key then has that key for an id and its address is nowhere, and a
live citation cannot be written without the address. `Total-Results` is sent.

### The real library (2026-12-16)

Jim's Zotero, 4,829 works, read once with his word, read-only; the copy was
deleted afterwards and nothing of it is in the repo. `RealLibraryTest` runs
only when `EUREF_LIBRARY` names a CSL-JSON file, and writes what went wrong
beside that file, never to the screen. What it measures:

- Each work cited in APA, Harvard and Chicago, alone, against all 4,829:
  **none tied to a wrong work**. 4,219 of 4,732 found in APA; the rest share first author and year
  with another work, and are left for the person to choose.
- 600 entries written and read back in each of six styles: 598 to 600 found,
  none wrong.
- A manuscript of 300 citations made live, through every style and back to
  the same text.
- Found and fixed by it: surnames that are also months ("Nowak & May"), grown
  particles ("deMenocal"), typographic hyphens and hard spaces in names, "et
  al." beside a two-author namesake, old Wiley DOIs with `<…>` in them, and speed
  (186 s to 9 s for the whole library).
- Our entries were held against the ones Zotero writes. Taken over: the
  letters of a DOI as published, capitals in Chicago and MLA titles and APA
  journals, shortened page ranges, months in IEEE and MLA, Chicago's 18th
  edition (three names then "et al."), "no date" and "et al." in Harvard.
  Kept different on purpose: no PubMed numbers, archive names or access
  dates; British quotation marks in Harvard; species names keep their small
  second word.

### Zotero's folder (2026-12-23)

Jim, 2026-12-23, after opening the release with his own library: "i open it and its just all my references and NONE of
the organization or folders… every single item is claimed in no folder… its not communicating with zotero well
clearly. and its not showing that i have pdfs its just offering open in browser for most things". The aim he named the
same night: pilot eureferences beside Zotero for a while before switching Zotero off, so reading Zotero has to hold.

**Why nothing came.** Until this day there was one way in from Zotero: the local connection above, only while Zotero
was open with its switch on, only when "Read my Zotero library" was pressed (`Store.fromZotero`). The window of
2026-12-16 brought works alone (`ZoteroLibrary.open().items()`); folders came with the build of 2026-12-20, and a
library that already existed was never read again: the program opened straight to its list. Files were kept only when
the connection's answer gave a `file:` address (`Zotero.kt`, the attachment's `links.enclosure.href`), which was written
from memory of Zotero's API and never seen to hold on a real Zotero. With no file, "Open in the browser" was the only
button on a work.

**What is read now** (`eureferences-core` `ZoteroData`, JVM only): Zotero's data folder itself.

- *Which folder.* By rule, in this order (`ZoteroData.places`): the folder Zotero's own settings name (each profile in
  `~/.zotero/zotero/profiles.ini`, its `prefs.js`: `extensions.zotero.dataDir` when `useDataDir` is set), `~/Zotero`,
  Flatpak's (`~/.var/app/org.zotero.Zotero/Zotero`, and `…/data/Zotero`), Snap's (`~/snap/zotero-snap/common/Zotero`).
  A folder is offered only when it holds `zotero.sqlite`. An empty library's first page ("Your Zotero library is on
  this computer", the folder, how it was found, "Read my Zotero library") and Bring in show the folder and how it was
  found before anything is read; "Choose another folder…" takes any other (the person points at its `zotero.sqlite`).
  `baseAttachmentPath` is read from the same `prefs.js` for linked files.
- *Never written, never blocking.* Zotero keeps its database locked while it runs. `zotero.sqlite` and, when there, its
  `-journal` and `-wal` are copied into eureferences' own folder (`<data>/zotero-read/zotero-copy/`), the three taken
  again if any changed size or time while they were copied (three tries), and the copy is what is opened; SQLite rolls
  a half-written change back in the copy. `PRAGMA quick_check` on the copy; not whole: nothing is read, said, tried
  again at the next start. The copy is deleted when the reading ends. Nothing in Zotero's folder is opened for
  writing, no lock is taken in it, no file is made in it (`ZoteroDataTest`: a second connection holds Zotero's
  exclusive lock with a change half written and a hot journal on disk; the folder's files are the same bytes and times
  afterwards). The driver is `org.xerial:sqlite-jdbc`, the one eumessages uses.
- *What comes.* Every library item that is not a note, an attachment or an annotation, as CSL (`ZoteroCsl`: Zotero's
  type and field names to CSL's, the date's sortable half, creators with their roles, one-field names as an
  organisation, "Extra" lines). Its collections, every one it is in. Tags, with automatic ones told apart. Child
  notes as plain text; notes standing alone, with their collections and tags. Related items, both ways. The day
  Zotero added it and the day it was last changed there (`custom.eureferences.added`, `.modified`). Attachments:
  a stored file and a snapshot at `storage/<attachment key>/<name>`, a linked file by its path, or under the base
  folder when its path starts `attachments:`, a link by its address; each is listed whether or not the file is on this
  computer. An attachment standing alone is a work of kind "document" with its file. Highlights, underlines, notes and
  areas marked in Zotero's reader. Tag colours. Group libraries: each a top folder of its own, named for the group,
  with its collections inside and its works in it, after the person's own collections.
- *What does not, and is said.* The trash (items and collections, counted: "3 items are in Zotero's trash and were
  left there."). Saved searches (named: they can be made here from the search box). Feeds. "My Publications" as a list.
  Ink annotations and embedded images. Full-text indexes. Nothing is ever read from zotero.org.
- *Collections.* A collection is the folder `zotero/<its key>`, so a rename or a move in Zotero is a rename or a move
  here and not a second folder. New folders stand in Zotero's order (by name, a number by its value, whatever the
  case); the person's own order of folders is never touched by a later reading. "In no folder" is Zotero's Unfiled.
  "Include subfolders" (the gear; it was "Folders show what is inside them", too long for the menu) is Zotero's "Show items from subcollections".
- *When the database is not what the reader expects* (a table or column gone or renamed): nothing is brought in, and
  one sentence is shown to be passed on: "Zotero's database is not as eureferences expects (the attachments: no such
  column: linkMode; Zotero's database is in its form 122). Nothing was read and nothing was changed, in Zotero or
  here. Please pass this sentence on." Tables Zotero has not always had (annotations, deleted collections, the
  combined type and field tables, relations) are left out with a line and the rest comes.

**Sure, and from memory.** No Zotero database was looked at to write this (Jim's is never opened by a helper or a
test). The made-up one the tests build (`MadeUpZotero`) and the reader are written from the same memory of Zotero 6
and 7's `userdata.sql` and `system.sql`, so the tests show that the two agree and that the rules hold on that shape,
not that the shape is Zotero's.
- *Held to be sure* (stable since Zotero 5, and what every third-party reader of the file uses): `items(itemID,
  itemTypeID, dateAdded, dateModified, libraryID, key)`, `itemData` / `itemDataValues` / `fields`, `itemTypes`,
  `creators(firstName, lastName, fieldMode)` / `itemCreators(orderIndex)` / `creatorTypes`, `collections(collectionName,
  parentCollectionID, libraryID, key)`, `collectionItems`, `itemNotes(parentItemID, note)`, `itemAttachments(parentItemID,
  linkMode, contentType, path)` with link modes 0 stored file, 1 stored web page, 2 linked file, 3 link, and `path`
  as `storage:<name>` or `attachments:<relative>` or a whole path; `tags` / `itemTags(type)` with 0 by hand and 1
  automatic; `deletedItems`; `libraries(type)`; `groups(groupID, libraryID, name)`; `storage/<key>/`.
- *From memory, less sure*: `itemAnnotations` (its column names, the numbers of its types 1 highlight, 2 note, 3 area,
  4 ink, 5 underline, and `position` as JSON with `pageIndex` and `rects`); `itemTypesCombined` and `fieldsCombined`
  (used when there, for custom types and fields); `deletedCollections` (Zotero 7); `syncedSettings` `tagColors` as a
  JSON list of name and colour; `itemRelations` with `relationPredicates` and `dc:relation`; `settings` `account`
  `userID` and `localUserKey`, which make an item's address (`http://zotero.org/users/<userID>/items/<KEY>`, or
  `users/local/<localUserKey>` with no account; `groups/<groupID>` for a group); how `prefs.js` writes `dataDir`;
  Flatpak's and Snap's places; the collation Zotero sorts collections by; link mode 4 (an image inside a note).
- *Not known at all*: what a Zotero newer than 7 changed. The note above under "What a real Zotero answers" says
  Jim's answered as Zotero 10. If its tables moved, the sentence above is what he sees, and nothing is brought in.

**A library that is already here is put right, not kept as it was** (`Shelf.bringIn` with `Gathered.covers`,
`ThreeWay`, `ZoteroKnown`; `Store.zoteroStart`).

- *By itself, at the start*, when the library already holds works of Zotero's (their ids are Zotero's addresses, or
  the folder was read before) and Zotero's database changed since the last reading (its three files' sizes and times):
  the person chose Zotero as the source once, and this carries that choice on. It is what repairs the library an older
  build brought in: just by opening the program, collections, files, tags, notes and dates come onto the works that are
  there. Said by a chip ("Zotero was read again: …"). Settings › Your library › Zotero switches it off. A library with
  nothing of Zotero's in it reads nothing until "Read my Zotero library" is pressed.
- *By the button*: "Read again" at the foot of the folders, with the time of the last reading, and "Read Zotero again"
  on Bring in, which also shows what the reading came to and what was left where it is.
- *The same work is the same work.* By Zotero's address (the id). A work standing under another id (a citation key,
  an address from another account, a name made here) is known for Zotero's by, in order: Zotero's address kept with it,
  the item's key, its DOI, a book's ISBN with the same title and year, then title with year and first name. It keeps
  the id it has (documents and the other devices know it by that) and carries Zotero's address in
  `custom.eureferences.zotero`. What Zotero does not have is left alone (`Shelf.notInZotero`). Reading again any
  number of times adds nothing and changes nothing (`ZoteroDataTest`, `ZoteroWindowTest`: the two files are the same
  bytes after three more readings).
- *Field by field, three ways.* What Zotero said at the last reading is kept (`brought.json`, `said`). At the next:
  a field the person did not change here takes what Zotero says now; a field they changed here stays theirs; where
  Zotero changed that same field too, theirs still stands and it is said, at every reading for as long as the two
  differ ("“Tidal memory…”: Pages stays “45-68” as you changed it, Zotero now says “45-70”."). For a library from
  before Zotero's folder was read, where it is not known what Zotero said last: a work never changed here takes what
  Zotero says and keeps what only it had; one changed here keeps its fields and gets those it lacks.
- *Arranging* goes by the rule that was there (`Shelf.placing`): what Zotero says of folders, tags, notes, files and
  related works is held against what it said last time, so what the person did here (a work put into a folder, a tag
  taken off, a folder moved, a file linked) stays, and only what changed in Zotero changes here.
- *Deleted in Zotero* (or put in its trash): the work stays here and is listed under "No longer in Zotero" at the side,
  which shows only when there are some. Nothing is removed by a reading. Deleted here: it stays out, and "Bring the
  deleted ones back too" is still there.

**Files** (`Store.mainFile`, `openOwn`, `whyAway`, `lookFiles`). A work with a file has a paperclip in the list (its
own column, and on the phone's rows); faint when the file is not on this device. A double click or Enter opens the
work's main file (its first PDF that is here, else its first file) in the person's own program for it, from where it
is. The work's page starts with "Open the PDF", "Show in its folder" (the desktop's `FileManager1.ShowItems`, else
the folder) and, as the second way, "Open in the browser". A file that is not there says why and opens nothing: "This
file has not been downloaded from Zotero's sync onto this computer. In Zotero, open the work's file once (or Sync),
then read Zotero again here."; a linked file under a base folder that is not set says that; any other says where it
was linked. Whether files are there is asked of the disk off the window's thread, after the list is up.

**The table** (`shared/Table.kt`, a computer; Jim: "the navigation feels cartoonish or laggy or just not efficient
snappy smooth the way even zotero is"). Rows of one line and one height (26 dp), one listener for the whole table
instead of four per row, no ripple and nothing that slides or fades. A press selects on the press and shows the work
beside the list (from 760 dp of width the work stands beside the list and never takes its place); a double click or
Enter opens the file; arrows, Page Up/Down, Home/End move; typing goes to the work that starts so, by the column the
list is sorted by; Shift with the arrows or a click selects a run, Ctrl a click more, Ctrl+A all; Delete asks; Ctrl+C
copies the citation; Ctrl+F goes to the search field; the right button opens the menu (with "Open the PDF" and "Show
in its folder" first). Headings sort; the edge between two is dragged to resize, remembered. With the work open beside
it the other columns give way so the title keeps at least 42% of the table (the year and the file's mark keep their
width). The right button is taken by the table's own listener: Compose's `awaitFirstDown` hears only the left button
on a computer, so the menu never opened until the real window was walked; Escape closes the menu before the work
behind it (`LocalBacks`). The arrows move the list from anywhere in
the window (after a button of the open work was pressed too: `LibraryScreen` hands them on). A search inside a folder
that finds nothing says so by the folder's name and offers "Look in all works: 3 have it". Enter on a work with no
file says "This work has no file. Drop a PDF on it to link one." The phone keeps its pages and two-line rows.

**Measured** (`SpeedTest`, run by name with `EUREFERENCES_SPEED=<file>`; off-screen at 1440×900, a made-up library of
5,000 works in 300 folders, a quiet machine; before = the tree at 836d34d1 with the same test). A press is timed from
the event to the picture that shows it.

| | before | after |
|---|---|---|
| Opening to the first list | 1036 ms | 642 ms |
| One notch of the wheel (median; worst) | 15.1 ms; 39 | 10.4 ms; 24 |
| A press on a work, shown beside the list (median; worst) | 61.0 ms; 231 | 37.7 ms; 91 |
| Arrow down | did nothing | 26.1 ms, moves and shows the work |
| A press on a folder, its works listed | 53.1 ms | 36.0 ms |
| Sorting by a heading | 73.7 ms | 41.7 ms |
| A letter typed in the search | not comparable (the old harness's letters did not reach the field) | 18.8 ms |
| Works filed into a folder (the store's whole cost, its worker run inline) | 10.7 ms | 82 ms |

The last one rose because every change now looks twice for preprints and their published versions
(`Shelf.versionPairs`, about 47 ms each at 5,000 works); in the program that runs off the window's thread, so the
folder's count changes at once. Reading the made-up Zotero of 5,010 works (4.1 MB): 405 ms; first bringing in 550 ms;
read again with nothing new 918 ms. In the real window (below) a press showed the work within about 50 to 100 ms once
warm; the very first press after opening took longer than 150 ms.

**Dragging** (a computer; eu-desk `DragOut`, eu-look `Modifier.dragOut`, `eureferences-desktop/…/shared/Drags.kt`;
the phone's half does nothing). Everything goes by the system's own drag, so one hold of the mouse serves in the
window and out of it.

| What is dragged | Where | What happens |
|---|---|---|
| Works (one, or all selected) | a folder at the side | They are in it too. With Shift: moved out of the folder that is open. Zotero is not written; the next reading keeps it (the arranging rule above). |
| Works | another program that takes files (a mail, a message, a web page, a file manager) | Each work's PDF, one for each work that has one here, as the file itself under its own name, always as a copy. (Jim, 2026-12-28: "just drag and drop as the attachment". `Store.pdfsOf`, `DragOut.filesAndText`: files and words are both offered, and the program let go on takes what it takes: LibreOffice Writer and GNOME's Text Editor take the file, so for words there it is "Copy the citation" or "Copy the entry". The right button's "Copy the PDF" puts the same on the clipboard. `eureferences-desktop/tests/attach_out.py` walks it.) |
| Works | another program that takes words only, or works with no PDF | Each work's entry as the list writes it in the style that is set (as Zotero gives it), as plain text and with its italics and hanging lines; with Settings › "Dragged out, a work is its citation in the text" on, the citation, such as (Okafor & Ferreira, 2024). A style with no list gives the citation. |
| A folder | another folder, or the edge between two | Nested, or put before or after (as before this day; inside the window only). |
| A file from another program | a work in the table | Linked to that work where it stands; nothing is copied or moved. |
| A file from another program | between two works, or a folder | A new work made from the file alone (`FromFile`), with the file linked, in that folder. |
| A .bib, .ris, .json, .rdf file | anywhere in the window | Brought in as a library file; a .csl is a style, a .docx a document. |
| A file on a work's page | another program | The file itself, as a copy. |

**Seen in the real window** (`eureferences-desktop/tests/window_play.sh`: the built program on an invisible GNOME
desktop of its own, an empty home in memory, no network, a real pointer and real keys, a made-up Zotero of 5,010
works, 311 collections and 3,005 stored files; each step judged by what the program wrote, what a stand-in `xdg-open`
was asked, or what the other window was given). Seen there, 2026-12-24: the first page names Zotero's folder and
reads it on the press; Enter and a double click open the PDF from `Zotero/storage/<key>/`; the arrows after a button
was pressed; the right button's menu; a search in a folder offering "Look in all works: 1 has it" and going there; a work dragged into a GTK window (text/plain and text/html, offered as a copy); a work, and four
selected works, onto a folder, the folder lit and a card at the pointer while held; "Read again" keeping that; a
folder into a folder; a work's file out as `text/uri-list`; from GNOME's Files a PDF onto a work (linked, the file
still where it was), a PDF between two works (a new work), a .bib onto the window (brought in); nothing made in
Zotero's folder. Only by the off-screen tests (`ZoteroWindowTest`, `WindowTest`): Shift moving works out of the open
folder, a folder dropped on the edge between two, a .csl and a .docx dropped. Never tried: Word or LibreOffice as
the place a work is dropped (a GTK text target stood in), KDE, a touch screen, and any real Zotero.

**One library on the phone** (Jim, 2026-12-23: "the phone eureferences - should sync thru eusync as an option, not
just a duplicate separate library… its one library. the phone just can see whats synced even if pdfs live on the
computer still"). The carrying was there ("The same library on every device" below); what changed:

- *Offered first.* With nothing in it, a phone that has eusync says "Your library is on your computer: see it here
  through eusync" and "See my library here"; a file is the second way and is named for what it is ("a copy made
  once"). One press is the whole yes on that device (it also lets eusync into eureferences' folder); the computer has
  its own one switch. Without eusync the file is the way, with a line that says what eusync would give. A computer's
  empty page has "My library is on another device: see it here through eusync". Bring in on a phone has the same
  offer above "From a file".
- *A copy made before joins, it is not doubled* (`LibrarySync.twins`, now also when a device begins): works both
  devices hold under two ids are one, by DOI, a book's ISBN, or the same title, year, first name and kind where no DOI
  or ISBN says otherwise. The one that stays is Zotero's when one of them is. What only the phone knew (a folder, a
  tag, a note, a field) is on it; where the phone's copy had been changed by hand and a field differs, the field is
  listed in Settings with "Take the other". Said: "This device now holds the library your other devices carry: 10
  works came, 1 work of this device was added to it." and "4 works that two devices each had are one now."
  (`OneLibraryTest`, that exact case, with a copy from a BibTeX file and with one from the computer's own export.)
- *What is carried of Zotero's.* Collections as folders with their nesting and order, tags, notes, related works,
  files with where they are, the day Zotero added a work and Zotero's address for it: all were rows already or travel
  in the work's `custom`. What Zotero said last (`brought.json`) stays on the computer that reads Zotero.
- *PDFs stay where they are.* The phone shows the paperclip and, on the work, "On your computer, 2.1 MB. Not on this
  phone." with "Get the PDF" (one file, through eusync, removable; "A PDF on the phone, when asked for" below). A file
  the computer has not offered yet says what to switch on there.
- *Said as it is.* At the foot of the folders on every device that carries: "Last brought 2026/12/23 10:42" or
  "Nothing has come from another device yet"; "2 changes made here have not reached Computer yet", from what the
  other device's own lines say it has read, never from this device's word. An empty phone that is switched on says
  "Waiting for eusync to bring your library" and what to do if nothing comes. On the real phone an app's asking eusync
  did nothing until eusync's own sync was pressed (2026-12-23); that is eusync's and is being repaired there.

**Checked.** `ZoteroDataTest` (core, 11): the folder found by rule; collections nested four deep, in order, a work in
several, an empty one, a group's, the trashed one left out; every field, tag, note, related work and date; files of
every link mode, a missing one, a snapshot, a link, a PDF standing alone; a locked database with a change half
written; the sentence; reading again and again; an old library put right; works under other ids known; three ways;
5,010 works with 311 collections and 3,008 files. `OneLibraryTest` (core, 3). `ZoteroWindowTest` and `SpeedTest`
(desktop). **Not checked:** any real Zotero, of any version; Flatpak's or Snap's Zotero; a library on a network
drive; Zotero's file sync half-way through a download; a group library with files; the real phone.

### The second walk: keeping the place, the tree, and what a second reading says (2026-12-24)

A second hostile reader (a Zotero expert, 5,010 made-up works in 311 folders, computer and phone size, the real
window too) said: speed and drag and drop hold; not yet something to pilot. Sixteen findings, each mended, and the
walk kept as a test (`HostileWalkTest`, desktop).

- **The place is kept.** The list of every place (All works, each folder, the side list, notes, bin, duplicates)
  keeps where it was scrolled, in the `Store` and not in the page (`Store.listState(slot)`), so a page opened and
  closed, Settings, a work on the phone and Back all return to the same line. Back from a work, that work is selected
  and, if it had gone out of view, brought into view.
- **The tree.** After a reading only the top level is open, as in Zotero (`Store.opened`, remembered; it replaced
  the list of closed folders, so 311 collections no longer stand open). The sign is a chevron, right when closed and
  down when open. One button collapses or expands all. Above twelve folders, "Find a folder" filters by name as it is
  typed and shows each hit with its path; pressing one opens the way to it. With the tree in focus: Up and Down move,
  Right opens or steps in, Left closes or steps to the parent. Group libraries stand apart under "Group libraries",
  with their own sign.
- **The folder dialogs** ("Also in", "Move to", a folder's parent): a search field above eight folders; the folders
  the work is in first, ticked; then those used lately (`Store.recentFolders`); then all, each with its full path
  where names repeat; the title at the size of the family's other dialogs.
- **Escape closes what is on top.** One shared menu, `EuMenu` (eu-look), tells the family's Back that it is open
  (`EuOpenMenus`), and `DeskBack.back()` asks it first; a dialog does the same with `EuClosesOnBack`. So Escape closes
  the menu, then the dialog, then the page, in that order. Every menu of eureferences is one, and so are eu-look's own
  (the gear menu, the sort button, a tab's menu, `EuConfirm`), which every desktop app that uses `DeskBack` gains at
  once; a menu an app draws itself with `DropdownMenu` gains it when it is changed to `EuMenu`.
- **A second reading says what changed, by name** (`Shelf.Brought`): folders renamed, moved, added, no longer in
  Zotero (gone here too when empty of anything the person put there; kept, and said, when not), works added, changed,
  no longer in Zotero, back in Zotero, and folders, tags, notes or files brought up to date. Each part is counted in
  the sentence and listed under "What changed" on Bring in ("Folder renamed: “Chapter 2” is now “Chapter 2:
  archives”"). "Unchanged" is said only of what is. Taking it back still restores everything
  (`ZoteroDataTest`, "every kind of change in Zotero is said by name": rename, move, add and delete a collection, a
  folder kept because the person filed into it, trash, restore, delete for good, a field, a work added, put into and
  taken out of a collection, a tag, a note and a file added and removed, a note standing alone, several at once, and
  the undo).
- **"No longer in Zotero"** says its rule on the page: nothing is removed by itself; "Remove these here too…"
  (which asks, and goes to the bin) or "Keep as mine" (`Shelf.keepAsMine`, after which the work is an ordinary work of
  this library and is not listed again). The same two on such a work's own page.
- **Counts that can be checked.** Bring in and the foot of the folders say "As Zotero counts them, without its
  trash: My Library: N; Group library “X”: M" (`ZoteroData.Read.counted`: top-level items, with files and notes that
  stand alone counted as Zotero counts them and named), and what is here from each (`Shelf.zoteroHere`).
- **One order and one set of columns everywhere**, unless a folder is set apart ("Own columns and order for …" in
  the columns menu; "Recently added" is always newest first). The order is always shown: by the arrow on a column, or,
  when no shown column says it, by a sort button in the bar. "Then by" gives a second order. Columns: Creator, Year,
  Title, Publication, Item type, Date added, Date modified, Publisher, DOI, Tags, Notes, File. The sorted column and
  the narrow ones keep their width, so "Year ↓" is never cut. A heading is dragged to reorder; its edge to resize.
  A cut cell shows its whole text after 700 ms of hover. Where there is not the room (a work open beside the list in
  a small window) the columns that say least leave, last first, instead of every one being cut to a few letters, and
  are back when there is room; what was chosen is not changed.
- **Panes.** The side list and the work's pane are dragged wider or narrower at their edge, and remembered.
- **Selected and hover.** A selected or open row has a plain, clearly lighter ground (neutral; amber stays for
  news), hover a fainter one; the tree the same.
- **Several selected**: the pane says "6 works selected" and what can be done with them; Escape lets the selection
  go before it closes the work standing behind it.
- **A work's page**, in order: title; authors (the first few, "All 60 authors" to unfold); year, journal, volume,
  pages; abstract (folded when long); the PDF's buttons (on the phone "Get the PDF (1.1 MB)" or "Open the PDF"
  there, said once and not again in the file's row); then
  folders, tags, notes, files, related; the citation to copy; the fields. Unlinking a file has its own sign and
  words ("Unlink: the file stays where it is") and can be taken back.
- **The phone**: a folder's page shows the folders inside it at its top; the bar while searching keeps to one line;
  "Also inside the PDFs" only where PDFs are.
- **Smaller**: "Preprints" in the side list, hidden when there are none; "Yes, one work" readable; the bar no longer
  grows when a search is typed; menus at the table's size and weight; the row menu has "Open in the browser", "Add a
  note…" and "Select this, to pick more"; Zotero's words where a Zotero user looks for them (Creator, Item type,
  Abstract, saved search); a library file dropped on the window stays where the person is and says what came, with
  "Take it back"; type-ahead brings the found row to the middle; the first page's sentences are no wider than a
  column of text; a sort press scrolls to the top without a second pass (`requestScrollToItem`).

### The third look: what a second reader who knows Zotero found (2026-12-24)

A second fresh reader went over the committed window (5,000 made-up works, a computer and a phone, the real window
too). The sixteen things of the walk before held; he found seventeen more. All are mended, and held by
`SecondWalkTest` (desktop) and `ShelfTest` (core).

- **The title never gives way.** The table (`shared/Table.kt`) gives the title 160 dp at the least. Where room is
  short the other columns first narrow a little (to seven tenths, never below their own heading), then leave: the one
  added last first, then the file's mark, then the year. The creator and the title are never taken away, and no
  column is drawn narrower than its heading. Beside an open work the list keeps 420 dp and the work's pane narrows
  first. A column that is added stands before the file's mark.
- **A folder found by typing** is read whole: its name on a line of its own, and under it where it is, cut from the
  left so the nearest folder stays (`FolderWhere`), in the side list and in every folder dialog.
- **A folder gone to from a work's chip** is shown: its parents open, it is lit and in view (`Store.showFolder`), and
  a folder whose name another has too says where it is in the heading ("Methods, in Thesis / Chapter 10").
- **The phone.** Back from a folder inside another is that other; the first page only from a folder at the top.
  What is typed in "Search everything" looks in all works. A folder filter left typed is gone on the way back.
- **A second reading says only what is true.** A folder Zotero no longer has that still holds something is "kept here
  because it is not empty". A reading that finds no work is still a reading (`brought.json` carries `read`), so what
  was Zotero's is listed as gone and the figures stay. **Before** that: when a reading holds less than a tenth of what
  Zotero had here (a new profile, the wrong folder, a Zotero emptied), nothing is changed and the person is asked
  "This Zotero has nothing in it. Is it the right one?" (`Store.zoteroAsk`); a reading nobody pressed for says so in
  a line and waits. A field kept as the person changed it against Zotero's change is said in the sentence beside
  "Read again", not "Nothing new".
- **The keyboard.** Once Tab is pressed, what has the keyboard is marked plainly, every button, row and chip, until
  the mouse is pressed again (eu-look `EuFocus.kt`, for every family window on a computer); a table or a list moved
  through by arrows has a thin ring (`euFocusRing`). Down from the search field goes to the list. One work picked by
  Shift and an arrow is shown as that work. Escape empties the search field being typed in before it closes the work.
- **A note** opens with the caret in it (a phone's keyboard comes up), with its name and a placeholder.
- **Every act leaves an Undo**: renaming a folder, moving it up or down, a note kept, changed or deleted, a file
  linked, two works related (several at once is one act), a tag's colour, a field edited (`Shelf.keptChange`).
- **Pickers** ("Related to", "Its preprint") put a title that starts with what was typed first, then titles that
  have the words, then names.
- **Search** finds inside words too ("rosion" finds "erosion"); works where what was typed begins a word stand first.
  What stands in quotes is a phrase. A single letter must begin a word. Measured at 5,000 works: see the speeds below.
- **"Open the PDF"** opens the reader here, as the file's row does; "Open outside" beside it is the person's own
  program.
- **A file that brought nothing says why**: empty, not BibTeX and at which line its entry is never closed, JSON that
  is no library, no reference recognised (`Shelf.whyNothing`). A work that is in one file several times is "appeared
  more than once in the file", not "the same as works you have".
- **Smaller.** The figures on Bring in are a line each; counts at the side keep a gap from the name; a long list of
  authors has "Fewer" at its top too; the Styles page shows a made-up article, book and chapter so two styles are
  told apart; the pane's short title takes a second line when one is too short for it, and in a narrow pane Edit
  and Delete stand in the menu.
- **The page that looked blank.** The second reader's made-up PDF "drew a blank page". Seen in the real window
  (2026-12-24): the first PDF opened in a new home waits about four seconds while the family's PDF reading lists the
  computer's fonts (2,090 files there), and the mark that says so stood at the middle of the page, under the fold
  of a page as wide as the window. It now stands at the top of the page with the words "Drawing the page…". The
  page, find (after Enter) and the contents were then seen to work on that file.
- **For the whole family (eu-look).** One scrollbar style (`desk/EuScrollbar.kt`: the tone half way between the text
  and its ground, stronger under the pointer, seen on a white page too), used by eureferences, euview and eustudio; the focus mark above; a table's sorted
  heading in the text's own tone (weight and arrow say it; amber is for news); Settings pages no wider than a
  sentence is read at (720 dp) on a computer; every drop-down menu of eumeter's, eumessages', eustudio's, euview's
  and euweather's desktop windows is the family's `EuMenu`, so Escape closes it first.
- **The real window's walk.** `eureferences-desktop/tests/window_play.py` `walk()` was measured again on the
  window as it stands (the tree closed at first, the pane's order, "Read again" at the foot) and presses "Open
  outside" where it pressed "Show in its folder", which now opens the person's file manager. `CarryTest`'s one
  failure in many runs was the test's own: sync settles two changes made in the same millisecond by the devices'
  drawn ids, and its two keeps were sometimes that close; they now stand 8 ms apart.

### The fourth look: what a third reader found on the paths beside (2026-12-25)

A third fresh reader went over the committed window (4,410 made-up works in 611 folders with 7,000 tags, a computer
and a phone). What the two walks before had mended held; he found eighteen more, most on the paths BESIDE the ones
mended. All are mended, and held by `ThirdWalkTest` (desktop), `ShelfTest` and `ZoteroDataTest` (core) and a third
measure in `SpeedTest`.

- **A file that is partly broken brings the rest, and says what it could not read.** BibTeX reading goes on at the
  next entry after one that is never closed (`BibTex.entries`); RIS says each record with no end, cut short or with
  no type; a JSON list says what in it is no work; plain lines that are no reference are counted. Every format hands
  this back the same way (`Gathered.unread`, `Gathered.left`), and Bring in and the chip of a dropped file say "2
  entries could not be read" with the line and the reason of each.
- **A file that is not UTF-8 is read as what it is** (`FileText`, core): UTF-8 (with or without its mark), UTF-16 by
  its mark, else Windows-1252 as older programs on Windows write, and that is said ("read as Windows-1252…"). A file
  that is no text at all (a document, a picture, an archive) is refused in words, nothing changed.
- **The library's own export carries the day each work was added** (`custom.eureferences.added` in the CSL-JSON that
  `Carried` writes and reads): the phone, whose only way in is that file, has the dates.
- **A new folder is where the person now is.** It stands among the person's own folders, above Zotero's group
  libraries (`Shelf.newFolder`), is picked, opened to and in view, with "Folder “X” made" and Undo. A name another
  folder beside it has already is said before it is made ("There is a folder called … already. Two of one name are
  allowed, and hard to tell apart."), in New folder and in Rename; it is not refused.
- **"Merge into one" asks, unless they look alike.** Works the list of doubles holds together merge at once as
  before. Any others ask first, saying what differs ("They do not look like the same work: 2 different titles…"),
  from the pane of several works and from the row's menu alike (`mergeAsked`, `Ask.Merge`).
- **Undo.** Ctrl+Z takes back the last thing done, also after its chip has gone (`EuChips.last`, `Store.undoLast`).
  F6 puts the keyboard on the chip's Undo while it is shown, where Enter presses it, and the chip stays while the
  keyboard is on it. The bin has "Put all N back", and with more than a few a field that finds in it ("Put these 3
  back"). "Keep as mine" has Undo; taking back what a file brought has "Bring it back"; a style removed has Undo.
- **The keyboard in the side list.** The side list is ONE stop of the Tab key, walked by the arrows (its rows, the
  chevrons and the tag chips are no stops; with a dozen tags or fewer the chips still are). On a folder: the menu key
  or Shift+F10 opens its menu, F2 renames, Delete asks, Ctrl+N makes a folder. On a work the menu key or Shift+F10
  opens the row's menu.
- **Escape empties the field being typed in first**, in every field that finds (`FindField`, the one component: Find
  a folder, Find a tag, the choosers, the bin, the reader's find, the pickers of a work), and only then closes what
  is open.
- **Every field that finds, finds inside words** and puts what begins so first, by one matcher (`Finding`, core),
  the same as the search of works.
- **One chooser of a folder, one of a tag.** `FolderPick` (a button that opens the folder chooser with its field and
  a list that draws only what is in view) replaces the drop-down of every folder in Bring in and in a saved search;
  `PickTag` replaces the drop-down of every tag in a saved search and in merging tags.
- **Speed at 4,410 works, 611 folders, 7,000 tags**: see the third measure below. The side list draws its tags a few
  lines at a time as the list comes to them; what a place shows and the tags in it are worked out once for what
  stands (`Memo`); doubles and preprint pairs are not looked for again when only where works are filed changed.
- **Columns with no room are said**: "2 columns not shown" beside the columns' button (a press names them), and ": no
  room at this width" in the columns' list.
- **Opening a work's PDF is one rule** (`Store.openFile`): Enter, a double click, the button and the row's menu open
  it in the reader here where it can be read here; "Open outside" stands beside each as the second way (Jim,
  2026-12-25). The reader's find looks as it is typed, a third of a second after the last letter.
- **Phone and narrow window.** A folder's chip on a work that has the whole page shows that folder's works, and Back
  is the work again, in the place it was opened from.
- **Writing that runs from right to left.** A title in Arabic or Hebrew stands at the right of its cell and of the
  work's page (`TextDirection.Content`), and in an entry or a citation it is set apart from the Latin around it
  (`apart`, Unicode's isolates, for the screen only: nothing of it is copied or written to a document).
- **A very wide window.** The title takes up to 720 dp, then the columns of words widen with it to twice their width
  at the most, then the title goes on to 1,080 dp; what is left stays empty at the right.
- **The phone takes the library's own file** from a file manager or a share: `application/json` in its two intent
  filters. No permission was added.
- **Smaller.** With every work in the bin the page says so and offers the bin, not the welcome of the first day.
  Zotero's database errors are said without "[SQLITE_…]". A save backed out of says "Not saved: no place was
  chosen…". "Notes on their own" at the side takes two lines where one has no room. A work typed while a folder is
  open says "Added, and filed in “X”, the folder that is open", with "Not in this folder". A file's path is whole
  and can be selected. The file dialog starts where the last one ended. Relating more than 40 at once says so and
  does nothing. Item type sorts by the word shown. A work's label is "Okafor 2019: Tidal memory".
- **The oddity** ("part 585" written as a chapter after a re-read) was the made-up Zotero's: every ninth made-up work
  was a book with a journal's fields, and a book with a container is written as a chapter in it. `MadeUpZotero` now
  makes a book as Zotero holds one (publisher, place); the re-read changed nothing.

**The third measure** (`SpeedTest`, its second test; off-screen at 1440×900; a made-up library of 4,500 works in 611
folders with 18,000 different tags (the walk had 7,000), made by the test; the machine busy with other builds, so these are the slow end). A
press is timed from the event to the second picture after it; the median of five, and the test fails at a tenth of a
second. "The walk" is what the third reader measured on the tree before.

| | the walk | now |
|---|---|---|
| Sorting by Title; by Year | 135-144 ms; 101-120 | 40 ms; 38 |
| A work's folders: Change | 133-174 ms | 83 ms |
| The folder chooser, each letter | 250-260 ms (the drop-down) | 39 ms |
| A work's tags: Add | 215 ms | 86 ms |
| Adding a tag, each letter | 97 ms | 43 ms |
| Show all tags | 3,287 ms, then 75 ms a picture | 33 ms, then 10 ms a picture |
| Find a tag, each letter | 405 ms | 33 ms |
| Bring in, opened; on a phone's screen | 317 ms on the phone | 27 ms; 37 |
| Back from Bring in | 133-143 ms | 94 ms |
| Quick settings | 76-105 ms | 26 ms |
| Works filed into a folder (one drop; the store's whole cost, its worker run inline) | 122 ms last round | 13 ms |

Any dialog costs about 75 ms here before it holds anything ("New folder", the smallest, is 74 ms): that is the
dialog's own layer being made, and what was above it was the whole page drawn again under it, which it no longer is
(`AsksOf` alone reads which dialog is open). "Read again" (605 ms in the walk) reads Zotero's database on a worker
of its own and not on the window's thread; the harness runs workers inline, so it is not a press measured here.

**In the real window** (`window_play.sh` with `play.json` `{"walk": false, "library": …, "java":
"-Deureferences.times=…"}`: the same made-up library, which there holds 18,000 different tags, opened in the packaged
program on the private desktop at 1200×940; each press timed by the program itself from the event to the second
picture after it, so no figure is under two pictures, 33 ms): sorting by a heading 55-86 ms, 103 the very first
press after the program started; a work's folders "Change" 34 ms, 123 the first dialog after the start; a letter in
the folder chooser 33-45; a work's tags "Add" 33-67; a letter there 17-34; Bring in 34 and Back from it 17-33; Quick
settings 33; New folder 64-70; "Show all 18000 here" 33; a letter in Find a tag 18-72; a press on a folder 44-54.
Sixty notches of the wheel down through all the tags took 0.4 s beyond their own pauses. A drop of works onto a
folder was done there (the walk, all ok) and not timed there.

**The harness** (`Screen.use`) runs a test's body on the thread Compose tells of changes on, as the program's window
does. On the test's own thread the two met now and then: a press was lost in three tests of one run, and once each
thread held what the other waited for and `SpeedTest` stood still for forty minutes. That was the harness's, not the
program's: in the program everything is on the window's thread already.

### The fifth look: what a fourth reader found, and the real window (2026-12-25)

A fourth fresh reader went over the committed window (5,010 made-up works in 311 folders, a computer and a phone's
screens). What the walks before had mended held; he found sixteen more. All are mended, each as its class, and held
by `WalkFourCoreTest` (core), `FourthWalkTest` and two more measures in `SpeedTest` (desktop). The real window, owed
from the round before, was run this time: what was SEEN in it is at the end.

- **A citation key is not a work** (`Shelf.bringIn`). A second person's file whose keys met the first's replaced
  those works and said "2 updated". Now a name that is an address (Zotero's, ours) is the work; a key from a file is
  the work only while what stands under it here is plainly that work (`like`: what the file called it when it came,
  kept with the work as six letters, `custom.eureferences.came`; else the same DOI; else the same title, a letter put
  right or a subtitle added, by the same first name). Anything else is another work and is kept beside, under the key
  and a number (`smith2020/2`), where the same file brought in again finds it. So a newer export of the same works
  still updates and adds nothing twice, in every format; Zotero's own re-read goes by Zotero's addresses and never
  by a key. Bring in says "2 of them kept beside other works that have the same citation keys" and names them. A
  twin under another key INSIDE one file is kept and stands in Duplicates; only the very same entry again is taken
  once ("appeared more than once in the file").
- **EndNote and PubMed files are read by readers of their own** (`Tagged.kt`, core, by rule): EndNote's tagged export
  (`.enw`, `%0 … %A …`), EndNote's XML (`<xml><records>`), PubMed's `.nbib` (`PMID- … AU - …`), each judged by what
  the file holds and not by its name alone. A text that is none of the kinds is no longer made into works unseen:
  Bring in shows what was read "by guess", line by line, with "Add these N works" and "Add nothing" (`Gathered.guessed`,
  `Store.guess`). A file that is of a kind by its name or its first lines and does not read as it says so ("The file does not read as
  EndNote XML (…). Nothing was changed.", `Shelf.Unread`), nothing added.
- **Undo is a stack** (`EuChips`, eu-look: `keep`, `takeBack`, an `offer` that may stand on it). Each Ctrl+Z takes
  back one act, newest first, and says which ("Taken back: Moved to the bin"); with nothing left it says "There is
  nothing to take back." On it: a delete, a merge, a move, a drop, a tag on one work, a note, a highlight or an area
  marked in the reader, "New folder with them" (one act: the folder and what was put in it), a work typed in or made
  from a dropped file, a file brought in, a style added or removed, "Put all N back". Ctrl+Z and F6 are the WINDOW's
  keys (`windowKey`, `Window(onKeyEvent)`): heard whatever has the keyboard, or nothing. A field being typed in
  keeps its own Ctrl+Z.
- **The PDF reader has its keys** (`Reading.key`): Page Down/Up and Space (Shift+Space back) by nine tenths of a
  page, the arrows (Left and Right the page before and after; across the page when it is wider than the room), Home
  and End, Ctrl+F (the keyboard in the find field), Ctrl+G (a page), Ctrl with + - 0. The pages have the keyboard
  when the file opens, after a press on them, and when the find row closes. Escape empties the find field, then
  closes the row, and only then leaves the reader. The size is a figure ("125%") that a press sets back; a page wider
  than the room has a bar across (`AcrossBar`). Go and Enter agree ("This file has 6 pages."). Contents headings are
  shown whole. A file of pictures says "A scanned file has no words to find" in the row itself.
  eubooks' PDF reader (`eubooks/…/shared/PdfReader.kt`, `Keys.kt`) has the same keys by code of its own; the two
  should share one small map of keys to acts later (in eu-look or a module both compile), not now: eubooks' files
  were another's unfinished work this round.
- **Too large and too deep are said at once**, with both sizes: "“big.bib” is too large: 50 MB, and this reads a
  library file of up to 8.0 MB at a time here. Nothing was changed. Export it in parts…" (`Store.mostBytes`, a
  forty-eighth of the memory the program runs in, measured in a program of its own at `-Xmx384m`: an 8 MB .bib of
  35,000 entries and an 8 MB CSL-JSON of 34,000 each come in whole into a library of 4,000, in 4.4 s and 2.4 s; with
  the limit lifted for the trial, 12, 16 and 24 MB did not). The phone asks the file's size before it
  copies it into its cache and counts while copying. JSON nested deeper than 200 is refused by the reader in words
  (`Json.DEEPEST`), and an OutOfMemoryError or StackOverflowError that still happens is said as what it is. NOT done:
  reading a large file as a stream (done the same day: "The sixth look").
- **Fields are no longer dropped without a word** (CSL-JSON, RIS, RDF): an author given as one string and a date
  given as a string are read (`CslLoose`); what in a list is no work is called what it is; a file cut off offers the
  whole entries before the cut and says where ("The file cannot be read from line 41 on (…): it may be cut off there.
  The 12 whole entries before it…"); RDF's messages say
  RDF; a RIS record with no title is said; UTF-16 without its mark, Windows-1251 and KOI8-R are read and said
  (`FileText`).
- **A PDF that cannot be opened is said on the work**, where the person stood (`Store.readFailed`), with "Open
  outside", "Find the file" and "Close". A PDF named at start or handed to the window makes a work of it as a drop
  does, with Undo (`Store.handed` → `makeNew`); several .docx and folders handed over are said, not passed over.
- **Numbers beside right-to-left words** stay in their order on the work's page (`dotted()`: each part its own
  direction only when a part is right-to-left).
- **The keyboard's road.** The table has the keyboard at the start; a column's heading is no Tab stop; Ctrl+F is the
  search from anywhere in the library. An ask has the keyboard while it is open: on Delete in the Delete ask (the bin
  and Undo are behind it: Enter loses nothing), on the button that changes nothing in any ask that loses something
  for good (`LocalEuAskFirst`, eu-look).
- **Enter chooses a single match** in the folder chooser as in the tag chooser; both show their bar; a saved search
  named as another is said before it is saved.
- **Word**: "1 entry"; the count after making live is the new document's; the message is said once.
- **Everything shown can be selected**: the quiet lines of every page and ask, the bin, Duplicates (titles too), the
  notes, the reader's contents. Each quiet line is selectable BY ITSELF (`Quiet`, `LocalQuietSelects`: on on a page
  and in an ask, off inside a row or card that is pressed as a whole), never the page as one selection around its
  buttons: tried that way first, the second of two quick presses on a button was taken for a double click on its
  word and did nothing (seen in `SpeedTest`'s table, where every second press on "Tags…" was lost; held now by two
  quick presses on a folder's row in `FourthWalkTest`). A menu's rows are pressed and never selected (`EuMenu`,
  eu-look: a row of a menu opened from inside selectable words lost its press). The long dash in the style option
  "a line ———" is what the style prints, and stays.
- **The add-ons read BibTeX again.** The round before wrote a pattern as `(?m)…`, which JavaScript refuses, so the
  rules compiled for Word and Google Docs failed on the first .bib; the add-ons' checks were not run that round. It
  is the option now (`RegexOption.MULTILINE`), and `eureferences/addins/tests/run.sh` is all passed (rules 1297,
  panes 51, static 36).
- **The phone takes what file managers hand over**: a second VIEW filter for `content:` addresses given as
  text/plain, octet-stream or XML by the file's name (.bib .bibtex .ris .rdf .enw .nbib), judged by what the file
  holds after opening. No permission added.

**Why the walk's times and `SpeedTest`'s disagreed.** The walk pressed on the tests' stage at the program's memory
while other builds had the machine, and timed until the words stood there; `SpeedTest` ran in the test's own larger
memory and timed two pictures. `SpeedTest` now does as the walk did (`AtProgramHeap`: a Java of its own with the
program's `-Xmx384m` and collector, a made-up Zotero of 5,010 works in 311 folders, each press timed from the press
until what it asks for is on the screen, five times, the median of the last three). Alone on the machine:

| Press (5,010 works) | The walk | Now, at the program's memory |
|---|---|---|
| Sort by Title; Creator; Year | 105-111 ms | 67; 52; 50 ms |
| A work's folders "Change" | 232 ms | 75 ms |
| On a work: Add a tag; Add a note | 194; 182 ms | 62; 61 ms |
| New saved search; a letter in it | 231 ms | 67; 27 ms |
| Bring in; Back from it | 129 ms (Back) | 20; 63 ms |
| Quick settings | 131 ms | 57 ms |
| Twenty selected: Tags…; Folders…; Delete… | 138; 194; 211 ms | 62; 66; 60 ms |
| Delete of all 5,010 | 360 ms | 106 ms |
| "Put all 5010 back" | 1,451 ms | 667 ms |
| The side list, every folder open, the wheel | 25 ms a frame | 14.5 ms a frame (worst 18) |

"Put all 5010 back" and the delete of every work are over a tenth of a second and are said as they run; every other
press is under it.

**In the real window** (the packaged program on the private desktop, a throwaway home, the made-up Zotero of 5,010;
`window_play.sh` with steps by hand; times by the program itself, from the event to the second picture after it):
with nothing pressed since the start, Down opened the first work, Delete asked, Enter deleted it (5,010 to 5,009),
Ctrl+Z put it back and the chip said "Taken back: Moved to the bin"; F6 and Enter pressed a chip's Undo. Tab from the
list goes to the open work's buttons, Shift+Tab twice reaches the search; no heading is a stop. Sorting 16-59 ms,
Recently added 15-89, All works 17-67, Change 69-74, Add a tag 60-72, Add a note 60-66, New saved search 69-81,
Quick settings 56-67, Bring in 33-45, the Delete ask 59-63; all 5,010 deleted by Enter, and "Put all 5010 back" was
0.72 s until the file was written, with its Undo chip. In the reader: Enter opened the PDF, Page Down moved it,
Ctrl+= twice showed "156%" and the bar across, Right moved across, Ctrl+0 fitted it, Ctrl+F and typing found the
word (1 of 1), Escape emptied the field, Escape again closed the row with the reader still open, Ctrl+G with a
number past the end kept the ask. In the folder chooser "zebra" and Enter ticked the one match. NOT seen there:
right-to-left titles (this made-up Zotero has none in view; they are held on the stage), a chooser's bar (one row),
keys over several pages (its PDFs have one page; held on the stage with six), a broken PDF on the work (stage).
The same steps were run again on the program as committed (after the quiet lines became selectable one by one):
the same answers at each step, every press timed between 16 and 93 ms but the very first arrow after the start
(199 ms, the first work drawn beside the list), "Put all 5010 back" 0.71 s, and Ctrl+G past the end says "This file
has 1 page."

### What a work is, and who said what of it (2026-12-25)

Five rounds of narrow rules for "is this the same work?" each left holes beside them. This is the model they were
replaced by. Where a rule elsewhere in these notes says otherwise, this one holds.

**A false split is a nuisance, a false join is a loss.** Where it is not certain, there are two works and the person is
asked.

**An identity.** A work has an id made by chance when it comes in (`eureferences/` and sixteen letters), for good. No
file's key, DOI or title is ever it; a file's key is kept as `citation-key`, the name the work is cited by. An item of
Zotero's keeps Zotero's own address as its id: it is made by chance too, once, for that one item, and two devices that
read the same Zotero agree on it without asking each other.

- *A library from before* keeps the ids it has, and nothing is changed in it. An old id that is a file's key is from now
  on only a name that happens to look like one: a file is never matched to it by that alone.
- *Two devices that share a library already* have agreed on `w/<id>`; those ids stay.
- *A library that begins to be shared* first gives each work that stands under a file's key (or under an old
  `eureferences/` id made of what a file said) an identity of its own (`LibrarySync.identities`), unless the carried
  library has that very name for a work that is certainly the same. So two smith2020 never meet in one row. Works both
  have are found by what they are, with the rule below (`twins`).
- *Beside an older device* the lines are the same: an id is any text to it, and its own ids are any text to us. What an
  older version does on its own side it still does (it joins by DOI alone, and mixes two works of one key when it begins
  to share), so every device is updated before the switch is turned on. The settings page's words did not change.

**Who said what** (`brought.json`, form 2). Apart, always:

- *Zotero*, by its address for the item: each field as it said it last, and the folders, tags, notes, files and related
  works it named, with which of the folders and related works its saying PUT here.
- *Files*, by the work here: each field as a file said it last under that key, and the folders, tags, notes and files
  that came in one.

A source can take back only what it said itself, and only while nobody changed it here. Zotero no longer naming a folder
takes the work out of it only where Zotero had put it in. What came in a file, the person's own "everything" export
included, is never Zotero's, and a file takes nothing back at all. What the person took off stays off, whoever says it
again. Our own export says of each work which fields the person changed and what Zotero had said of them, so on a second
computer Zotero's own changes still come and theirs stand.

**One work, or two** (`Same.judge`, the only place it is decided: files, devices, Zotero, Duplicates, "Merge all").
Zotero's own items are never joined with each other, whatever they share. For the rest nothing may speak against it: not
the year, volume, issue, edition, kind, pages, a report's or a part's number, a number in the title, a sign in it that means
something, the first author's
given name, the second author, the version; nor, where no identifier is the same, the publisher or school, a thesis's
degree, a translator, a web page's address. (Two DOIs, or an article and a chapter, are two works; where all else
agrees they are asked about, for one of them may be a slip.) Then it is one work when

1. the DOI (or PubMed number) and the title are the same;
2. for a book, an ISBN and the title are the same;
3. title, first author and year are the same. A title many works have ("Editorial", "Introduction") needs its journal's
   volume and issue, or its pages, as well; a book whose volume only one side names is not certain;
4. both came under one key, with one title and the same first author or none, and one side only leaves out what the other says;
5. nobody is named, and title and address are the same, or title, year and where it appeared;
6. the title differs in a letter or a subtitle, and an article's DOI is the same; or key, first author, journal, volume,
   first page and year all are.

The very same entry again is the work it gave (each entry a file gave is remembered by twelve letters), and so is an entry
that says just what our own file of that kind would say of a work here (`Taking.echoes`), whatever the format cannot hold.
An entry that is certainly each of two works that are not one another is neither. Whatever is only likely is kept as a work of its
own, counted and named when it is brought in, and shown in Duplicates under "May be the same", which "Merge all" does not touch and
"These are two works" settles for good.

**An entry put right in a newer export of one's own file is asked about, never decided** (`Taking.heirs`, `Shelf.putRight`):
a title, a year or a DOI changed under one key. For a day it was decided by the file (three of its entries known under their
keys); a colleague's file from Google Scholar passes that as well, its keys being author, year and first word for everybody,
and their other paper took the place of the person's. Both are kept, and the file's entry is listed against what is here, to
be ticked. What is ticked stays the work it was, with its notes, tags, folders and what was changed here, and takes the rest
from the file; the second goes, as one act with Undo. "Keep all as they are" settles them as two.

**A work whose title was edited in the released version**, which kept nothing of what its file had called it, is asked about
in the same way when that file comes again: the key and all but the title agree.

**Acts before a library was first shared** name works by the ids they had. Undo and Redo read them under the ids they
have now (`Shelf.turned`). A work that was changed since (here, or by another device having it too) stays when its deletion
is done again, and keeps what is arranged about it.

**Signs that carry meaning are never folded away for "certainly"** (`Same.signs`; the sixth walk, 5). A search folds a title to
plain words, and then "Programming in C", "C++" and "C#", CD4+ and CD4-, 5% and 5‰ are one. For "certainly one work" the
signs are compared as well: two unlike ones are two works, one that only one side has is asked about. A raised or lowered
figure (10², H₂O) is often lost by a file, so where only that differs the same DOI tells, and without a DOI the person.
Dashes between words, quotation marks and "&" say nothing.

**A likely group holds only works each of which may be every other in it** (`Doubles.groups`; 6). A record without its volume may
be volume 1, 2 or 3, and they are not one another: that is three groups of two, not one of four, so no press can put works
known to differ into the bin. A work may stand in several groups.

**A file brings a work up to date** field by field (`FileWay`): what it knows more is added (a field that was empty, a whole
name for "Okafor, J.", a day for a year, a cut abstract whole); what it does not say, or says more poorly or in other
capitals, changes nothing; **what it says otherwise is not taken, it is asked** (8). A key does not say whose file it is: a
colleague's file under the same key had put its publisher and its authors in the place of the person's. Only an entry that
carries the item's own address (Zotero's, ours) is that item by whoever sends it, and there an untouched field follows.

**Every question is kept until it is answered** (`Shelf.questions`, `Shelf.answer`; 7), in `brought.json`: an entry under a work's key
that may be it put right, and fields a file says otherwise. They stand on Bring in and under Duplicates alike, with one count, also after a
restart; what was only alike, with no key, stands among the works that may be the same, whatever else shares its title.
"Put right" and "Keep as they are" are each one act with Undo. The same file brought in again asks nothing twice.
A question stays on the device where the file was brought in.
**Decided by Jim, 2026-12-26**: nothing in that list is ticked to begin with, and "Tick all" is there when there are more than two; and
works that are only likely the same stay two until the person says.

**What is open holds what it began from** (`Meanwhile`; 2, 3, 4, 11, 12). A form, a note, a comment on a mark, a saved search, an act that is
taken back: each began from something, and another device, Zotero or a file may have changed the same work since. So
three things are compared, field by field: what it began from, what is written here, what stands now.

- A field not touched here is as it stands. One only changed here is taken. One both changed is shown with both, and nothing is
  written until the person chooses. The open form follows the work while it is open; what is half written is kept with what it
  began from (`half.json`), so it is held against the library in the same way when it comes back.
- A note is never put under a work nobody can see (`Shelf.keepNote`, `Shelf.arrange`): it goes to the work that one was made one
  with, or the person puts the deleted work back with it, or keeps it as a note on its own. It never takes the place of newer words: "Keep both", "Only mine",
  "Only the other". A form whose work was deleted says so, and "Put it back" brings the work with all that was on it.
- Undo takes back its own fields though others were changed since, and leaves the one that was changed again. What it could
  not take back it says, and when that is all of it, it says "Nothing was taken back". No act that changed nothing says that it did.
- A paste of a megabyte is not written down, and no longer takes the half note with it; a library that cannot be read leaves
  `half.json` as it is.

**What earlier versions lost.**

- *Works of Zotero's left out as "the same"*: the next reading brings them, each with its own tags, notes, files and
  folders, says how many ("3 of them left out by an earlier version") and names them, and takes off the other work what had been put on
  it in their name, where nobody had changed it.
- *Items of Zotero's made one with their book by themselves*, when two devices' libraries met: at the first reading each that
  is plainly another work stands again, once, with what was arranged about it. Merged by the person after that, it stays merged.
- *Notes and filings a reading of Zotero took away*: nothing on one computer alone kept them. Where the library was
  carried, the lines did: Settings offers them back (`LibrarySync.lost`), because a line does not say whether a reading
  or a person took a note off. An "everything" export that still has them brings them back when it is brought in.
- *Works replaced by another of the same key, or mixed on two devices*: they cannot be told apart again. The file they
  came from, brought in once more, adds the one that is missing.

**In a document, an address is the work** (`LiveStyle.met`, `ZoteroAddress.names`; the sixth walk, 1, 2026-12-26). Two cited
items are one work when they have an item's address in common (Zotero's, Mendeley's, ours), or when the person's library
holds both addresses as one work, because they were merged there (`ReferenceLibrary.at`). Never by DOI, title or likeness:
two chapters under their book's DOI, a paper and the reply to it, two people's "Introduction" were each written as the
other, in every version up to that day. A work of our own library is cited under a name it has for good
(`…invalid/works/<its sixteen letters>`), so a title corrected later is still that work, and it is written as the library
has it now. A DOI's page and the made-up `…invalid/items/` address of before name no item: under one of those two items
are one only where what they carry agrees (`ZoteroAddress.agree`). Two people's own Zotero copies of one work are therefore
two in one document, as they are for Zotero: shown twice, never one under the other's name.

- *What the fault had changed*: the text of the citation and the list, never the work the field carries (its address and its
  data, `citationItems`). Writing the citations again puts the names back. Where the text named another author of the
  document, that is said (`LiveStyle.misread`): in the check, and after a restyle.
- *Words typed by hand in a citation stay* (`EditorRules.restyle`; 9). The host says what each citation reads as now (Word: the
  field's own text; euoffice: the document's text, or its .docx as last saved when it is too long to be handed over), and one
  that no longer reads as a program last wrote it is left as it is and named. Google Docs has no live citations to write over. In a euoffice document cut
  short and never saved as .docx, and in its footnotes, this cannot be seen.
- *One work cited before and after its title was corrected is one* (10): by its lasting address; from a plain .bib, which has
  none, by its key where all but a letter or two of the title agrees.
- *Likeness is left for typed text alone* (`Works.same`, `Works.known`): a typed entry has no address, and what it is taken for is
  a proposal the person sees. It is asked for a typed entry against the library, for `@key` against the typed list, and for an
  entry listed twice. One DOI is no longer enough for it. Before a typed list is made live, which writes over it, every
  entry must certainly be a cited work (`Works.surely`, by `Same.judge`). A live citation is pointed at a published
  version by address alone (`PublishedCites`).

**What names a thing is what its source calls it** (the seventh walk, 1, 2026-12-26). A work of Zotero's always kept Zotero's address, so
two devices that read one Zotero agree on it; its folders and its notes got a chance id on each device, and stood twice once the
library was shared. Now a folder and a note that come from Zotero have an id made from Zotero's own key (`Shelf.zoteroId`), the same
everywhere, forever.

- *Libraries already doubled* are mended when they next meet (`Shelf.oneOfEach`, `LibrarySync.onlyOne`): of two folders or two
  notes with one key of Zotero's one is left, the works filed in both are in it, a name the person gave stands, and a note whose words
  differ in both loses neither: both stay, the second as a note of the person's own.
- *What was taken off on one device stays off* when another reads Zotero for the first time: the device asks the carried lines
  before it adds a folder, a filing, a tag or a note (`Shelf.elsewhere`).
- *What was deleted, or made one with another, stays so* (4), whatever a source reads: a work that came in a file and is in the
  bin is known by what it says, and Zotero's reading of the same work does not bring it back; where it went into another, what
  Zotero says goes to that one. Where it is only likely, the question stands under Duplicates and the words after the reading count it.
- *Undo across the first sharing* (8): a work deleted here before the first sharing, and one edited here, are still
  known as the works the other device has, by what the file or Zotero said of them. One work never stands twice after all is taken back.

**A document follows the library, and says so** (3). "Keep this one" says the two are one, and a title put right is put right:
the next time the citations are written they read as the kept work and as the title is now, each counted and named, in the window, in Word and
in euoffice (`LiveStyle.Plan.said`). For a merged work the citation goes on carrying what it was cited as, so splitting the two again and
writing the citations once more brings it back.

**Words typed inside a citation are found by what the citation must hold** (`EditorRules.changedByHand`; 2), not by what may be round it: in a
numbered style the numbers and in an author and year style the names and years are looked for in the brackets, and letters beside
them that no style of ours writes are the person's. It is left as it is and named.

**A file that says the same more fully adds; one that says more than one thing else asks** (`FileWay.fuller`; 5): "Okafor, J." to
"Okafor, Jane" is the same more fully; a longer title or one author more is something else.

**What is half written ends in one place** (7). A half note or form knows the id its work or note will have
(`Shelf.freshId`), so keeping it a second time, after a kill between the keeping and the clearing, changes nothing. A half file that
is cut short is put aside as `half-unread.json` and named; a folder that cannot be written is said once, while the words are still on the screen.

### The first meeting (2026-12-27)

Three walks in a row found the first meeting of two devices wanting, each time beside the last mend, because the meeting
compared two end states and each mend taught it one more way two states can differ. This is what the meeting is instead.
Where a rule elsewhere in these notes says otherwise, this one holds.

**A library is what its sources said, and what the person did since.** Zotero said things, files said things, and all of
it is remembered apart from what stands (`brought.json`, above). Everything else was done by the person: a field
changed, a tag, a folder, a note or a file put on a work or taken off it, a note's words changed, a work deleted, two
works made one, an entry put right, a folder renamed, moved or deleted. What they did needs no list of its own: it is
the difference between what the sources said and what stands (`LibrarySync.acts`, `Shelf.toldOf`). So it can be read
out of any library that remembers what its sources said, however old.

**A thing is named by its source, the same on every device, before any device has heard of another** (`Shelf.named`).

| Thing | Its name |
|---|---|
| An item of Zotero's | Zotero's address for it (as before). |
| A collection or a note of Zotero's | Made of Zotero's key (`Shelf.zoteroId`). Two collections of one name are two folders, also on one device alone. |
| A work that came as an entry of a file | Made of the entry itself, letter for letter (`Shelf.entryId`): the same .bib on two devices gives the same works. A key is no part of it, so two smith2020 that say different things are still two. |
| A group of a .bib | Made of its path: a .bib has names and nothing else (`Shelf.sourceId`). |
| A note that came in a file (.bib, RIS) | Made of the name the file's reader gives it, which is its words as the file had them (`Shelf.noteName`). Changed here afterwards, it is that note still. |
| A note that no source names | Made of its words (`Shelf.wordsId`). |
| Typed or made here | By chance, as before: no other device has it. |

A work brought in from now on has that name from the start. A library from before gets the names when it first meets
another (works that came from files, folders, notes), and Undo and Redo read what they hold under the new names
(`Shelf.turned`). A row a device has written already keeps its name for good.

**At the meeting a device says two kinds of thing, and compares nothing.**

- *What it holds as a source said it* is what it began with, written below every change (as before).
- *What the person did before* is a change, made before every change since: above all that any device merely holds,
  below everything changed after a meeting (`SyncFold.BEFORE`). A deletion is written one step lower.

The lines then decide, key by key, as they always did, so the end is the same in whatever order the devices begin and
their files arrive, also when two begin at the same moment:

| Before they met | After |
|---|---|
| One device changed a field, the other holds what the source said | The change. |
| A tag, a folder, a note or a file taken off on one | Off on both. (Before, the other device's copy put it back.) |
| A note's words changed on one | That note, once, with the new words. |
| A work deleted on one | In the bin of both, and the device that had deleted it says so when it joins ("1 work you had deleted on this device is deleted on your other devices too now. It is in the bin on each of them."). Deleted for good on one: gone on the other too, into its bin. |
| Two works made one on one device | One on both; what the other device held of the second, and what it had typed on it, is in its bin. The device that joins second is told so by name: "“A title typed on the laptop” was made one with “…” on Desk. Your copy of it, with what you had changed in it, is in the bin here." A work it held that was deleted elsewhere is named in the same way. (Both went under "This device now holds the library…" without a word: the ninth walk, 5.) |
| Two works made one on one device, while another typed a title into the one that stays | The typed title, on both, with nothing to ask. What the source said of the work that stays is held also after another was made one with it: only what the making one changed in it is the person's (`LibrarySync.acts`). (All its fields were said as the person's, and the file's title stood over the typed one or not by the chance of the two devices' names: the ninth walk, 3.) |
| Two works made one on one device (or an entry put right into another) while another device, not knowing, changed the second | One on both. The second stays gone until somebody puts it back: a change made without knowing of the merge does not make it stand again beside the first (it did, twice the same work). That change is in the bin of the device that made it, with the second. |
| A work changed and then deleted on one device, and put back after the meeting | It comes back as that device had it, with what was typed, not as the other device held it. |
| A folder deleted on one device, and put back later | Its works are out of it everywhere because the folder is gone, not because each device took them out: put back, it has them again. A device never says a filing in a folder it does not have. |
| A work deleted on one device, while a link to it from another work was rewritten elsewhere (that work was made one with a third) | Deleted: a link is no change of the work it points to. |
| Three devices, and one device's file reaches the third before another's: of a folder it has only heard that it was moved in the list, not yet its name | The folder is not there yet, and comes with its name. (It was made a folder with no name, and that device then said so as news: the name its maker gave it was gone everywhere.) |
| A file's question answered on one device (a field's value taken from the file, or an entry put right from a newer file), while another still holds what the older file said | The answer stands, also when the second entry is no longer known as one with the first (the work was made one with a third and put back). The library remembers which fields the person took from a file (`took`, beside what files said): they read as the file says and were merely held, so the older value of the device that began earlier stood over them and the answer was undone without a word. A question still open is held: nobody has said anything yet. |
| An entry put right on one (its question answered) | Put right on both; the second entry is not there twice. |
| Both changed the same field differently | One stands, the same on every device, and the other is listed in Settings with "Take the other". |
| Both changed the same note differently | Both are kept. |
| One deleted a work, the other changed it | It stands, with the change: words somebody typed outweigh a deletion made without knowing of them. |
| One device joins a library that others have carried and changed for months | What was changed after they met stands over what the newcomer did before; where a field differs, the newcomer's is listed. |

**The meeting is of things, not only of devices.** Two devices that carry one library already and each read the same
Zotero or the same file, before the other's lines have come, meet over every work in it. So the same holds for
anything no device has spoken of yet, whenever it comes: what the source said of it is held, below every change, and
only what the person did to it since is a change (`LibrarySync.edits`, `heldOf`). Said as changes, the later of the
two readings stood over what the other device's person had typed in between. What the person took off such a thing is
said as taken off also where nothing of it is held any more (a tag taken off a work that another was then made one
with: all of that work is what the person made it, and the tag stood on it again from the other devices' reading).

**Lines arrive in parts, and the end is the same** (the ninth walk, 1). A large library's first lines fill several
files, and a carrier brings files one by one, the later before the earlier, and half written. The lines decide key
by key in any order; what a device makes of them did not yet:

- *What a row is can hang on another row* (`LibrarySync.kin`). A work is gone while the line that made it one
  with another stands, and that line can come after the work's own. So whatever is read, the rows that hang on it
  are judged again with it: the work that was made one, and the work it went into. (Of forty merges in a library
  of 2,400 works twenty were undone on one device, without a word, and came back on the other as "20 works you
  deleted are back".)
- *A thing of which only a part has come is not there yet* (`rowOf`): a folder without its name, a work without
  any field of its own (a tag another device put on it, read before the lines of the device that holds it). It is
  made when the rest comes; made of the part, this device then said the rest "is nothing" as news of its own.
- *A folder's place in the list brings no deleted folder back* (`SyncFold.gone`). A device gives a folder another
  place when two stand at one, which nobody did by hand; said by a device that had read only a part of another's
  lines, not yet the deletion, it was "a change made after the deletion" and the folder stood again everywhere.

**What cannot be known is held, not said.** A library from the version of 2026-12-25 remembers nothing of what its
files said (it remembers the tags, folders and notes they gave, not the fields). A work the person changed there says
so (its mark), and all its fields count as done; one they did not change is what the file said. Each is named by what
it says now, which is the entry itself wherever its words were not changed (that version also marked the work that
others were made one with, whose words are the entry's still). A work changed there in a way that makes it another entry (its
title) has no name in common with the other device's copy: the two are found by likeness as before, and where they are
only likely the same they stay two under Duplicates.
A title typed wholly anew is like nothing: the two stand side by side and are not asked about.
And a note is its words: where two devices say the same words of a note, with another date or another source's name
beside them, nobody changed anything and nothing is said (`LibrarySync.copies`: every note of the file was kept twice for a moment and told as "3 notes were changed
on two devices at once").

A value that a source said on this device, where the carried library says another, is no difference to show: nobody
typed it. Only where nothing is remembered of a source is such a field listed in Settings, since it may have been typed.

**Beside a device of an older version** the older device says all it holds as held, under names of its own. What the newer
device did before the meeting stands; what the older one did may not, as before; the works both have are found by
likeness. Nothing is lost on either. Every device is updated before the switch is turned on (the Settings page says
so already).

**Libraries that earlier versions doubled** when they met: see "What earlier versions lost", and `oneOfEach` for folders
and notes of Zotero's. Two collections of one name that an earlier version took for one folder are two again at the next
reading of Zotero, each with its own works. And what the released version left twice when two devices had read one
file (it named a file's groups and notes by chance on each device) is one again at the next round, on every device
alike (`LibrarySync.onlyOne`, `Shelf.oneOfEach`): folders that stand at one place, the same names all the way up, are
one folder with everything filed in either, but for those that some device holds as one of Zotero's collections; and
of the notes of one work that say the same words one stays. The one a source names stays, else the smaller name.
Nothing typed goes with the other: it said the same.

**Proof** (`FirstMeetingTest`): generated cases, not the walks' examples. Two or three devices bring in the same .bib,
the made-up Zotero, or both; then random acts before the meeting (edits, tags on and off, filing and unfiling, folders
made, renamed and deleted, notes added, changed and deleted, works deleted and restored, two works made one, a newer
export brought in and its questions answered either way, Undo and Redo of all of these); then the meeting in every
order and timing (all at once, one after another, some seeing some, or already carrying an empty library and each
bringing the source in before the other's lines come). Afterwards: every device shows the same library and a further
round writes nothing; no work, note or folder stands twice; every word a device showed before is in the library, in its
bin or in the list of fields that differ; where only one device acted on a work it is as that device had it; where one
device alone acted, the library is that device's, and all of it taken back afterwards is the source again on every
device, and done again is what it was (but where the library says that something stood in the way of doing one of
them again, as it tells the person: then every device shows the same, without that one; a folder the act had made
and that was changed since counts as such a thing now, it was passed over without a word). 300 seeds in the suite,
and eleven that runs of 3000 found beside them (2026-12-27), kept; `-Deurefs.seeds=N` runs more, and a failure
names its seed, what was done, and the lines of what came back. The same cases are run again with every device's
files arriving in parts (200 seeds): each file a piece further at each round, cut at any line, each by itself, the
devices reading in any order or not at all. Taking it all back is not held there: in 2 of 200 a deleted folder that Undo
put back stood otherwise than at first (known, not mended).

A device of the released version is in it too, as its own compiled classes driven beside this version's
(`eureferences-core/older-version.sh` lays them out; `-Deurefs.old=<folder>`; without them that test is passed over
and says so): one device does things under the released version, is brought up to this one and meets a device of
this version; or meets it while still the released version and is brought up afterwards; or two devices of the
released version meet under it and both are brought up. Afterwards: equal, quiet, nothing twice, nothing typed lost.

### Whose words a citation's are (2026-12-27)

A live citation holds two things: the works it cites, and the words it reads as. The program writes the words, and
a person may type into them. The eighth walk found typed words written over in seven more forms, each a path
beside the ones mended before. So the thing is said once here, and the code is that.

**The rule.** A citation's words are the person's when the citation no longer reads as a program last wrote it.
What a program last wrote is in the field itself (Zotero's `plainCitation`). What it reads as now is in the
document. Where they differ (blanks and case apart), the citation is the person's: it is left exactly as it
stands, it is named in the report with the words that stand there, and everything else about it (its works, its
place in the numbering, its entries in the list) goes on as before. A citation marked by Zotero as kept
(`dontUpdate`, `custom`) was the person's already.

**What can be known.** That depends on what the editor hands over.

| The editor gives | Then | Where |
|---|---|---|
| each citation's own text now (`now`) | the rule is exact | Word's add-on; a saved Word file in the desktop window; a .docx in euoffice (below) |
| only the whole document's text (`md`, `text`) | the citations are looked for, as below | euoffice on an .odt, and on a .docx that has no file yet: its page gets each citation's code and the document's text, in which the fields' limits are gone (read in the engine's source, 2026-12-27) |
| a part of the text (`cut`), or a citation in a footnote | not finding it says nothing: nothing is called changed | long documents in euoffice |
| nothing: no citation's own text, no text of the document, no file (`blind`) | nothing is written, and that is said | euoffice on a document too long to hand over that is no saved .docx |

**A .docx in euoffice: the file answers.** Nobody can type inside a live citation of a .docx in euoffice: its engine
refuses it on purpose (found by the other helper, 2026-12-27, in `pam.cxx`). So words typed into one were typed in
Word, and are in the file when it is opened, however old the last save is. The panel names the file with every
"write the citations again" and "put in the list" (`path`, the text beside it), and each field's own text in the file
is what the citation reads as now (`EditorDesk.answer`): exact, as far as the file can be held to speak of the
citations now open (the ninth walk, 2a, 2026-12-27: it was trusted further than that):

- *A citation is known by what its code says* (its works, and what was last written in it), not by how the code is
  spelt: the open document hands a code over with other blanks than the file has, and with `\/` for `/`. Compared
  letter by letter, a citation with words typed into it was "not in the file", and written over.
- *A code that stands as often in the file as in the open document is taken in its order.* Where it stands more or
  less often (a copy deleted or made since the save), the file says what stands only if all its copies read alike.
  Where they do not, it cannot say which copy is which, and the text answers for all of them.
- *A citation that is not in the file* was put in since, or the path names another document: the text is asked
  about that one, with the others looked for as they read now.
- *A file that cannot be read* (not saved yet, moved, no document), or that holds none of the open citations,
  answers nothing, and the text does, as below.

In an .odt a citation is a reference
mark whose text can be typed in, so there the text is all there is. "Check the document" does not ask this question
and still reads what was just typed: it is not given the file unless the document is too long to hand over.

**Looking for them in the whole text** (`HandWords`):

1. *The list is no place where a citation stands.* It is known by what it must hold, the titles of the cited works
   one after another, each once, whatever its heading says or with no heading at all. ("Notes and references" was not a
   heading the reader of lists knew, and "[1]" in the list stood for the "[1]" a person had typed into.)
2. *The citations are looked for in their order*: each as it was last written, after the one before it and before
   the one after it, as many as can be found so; among as many, in places that are not inside the words of a
   longer citation ("[2]" typed over while "[2] for the coast" stands: the second is found, and the first is not
   found inside the second's words and written over). One that cannot be found is the person's. Of several that read
   alike and stand next to each other, with one too few in the text, nobody can say which was changed: all of
   them are left.
3. *A bracket that no program wrote*, between a citation's neighbours, that speaks of the same thing (one of its
   numbers, unless it counts a figure or a table there; its year with one of its names, or with no name; or its
   names and nothing else, which is a year put right by hand, "(Berg, in press)", "(Berg)", "(see Berg)": the ninth
   walk, 2b) may be
   that citation with words typed into it, while what was found is the same words typed elsewhere: "[1, 45–47]"
   where a typed "[1]" stands in another sentence. The text cannot say which is which. Writing over typed words
   is a loss, leaving a citation is not: it is left and named. Where as many citations are found one way as
   another, the one such a bracket speaks of is the one not found (also a bracket that reads as some citation was
   written, where that form stands more often than there are citations of it). A bracket inside the words of a citation that
   was found was written with it ("[2]" in "[1], [2], [3]"). A bracket that reads exactly as some citation was
   written is such a bracket too when that form stands in the text more often than there are citations of it:
   "(see Okoro 2020)" made "see Okoro (2020)" where "(2020)" is another citation. A citation by its number is one
   with no name and no year in it, whatever "p." or "ch." it carries.
4. *A document too long to be laid in order* (above some 2,400 citations) is judged by counting: each form as often
   in the text as there are citations of it. Counting cannot see a citation typed into while its old words stand
   typed elsewhere, so every citation of a form that a bracket of the person's speaks of is left as well. (There,
   all were written again and none named: the ninth walk, 2c.)

**Where nothing can be known, nothing is written** (`blind`). An editor that has neither each citation's text, nor
the document's text, nor a file to read cannot be told whose words any citation's are: euoffice on a document too
long to hand over that is no saved Word file, or on one with citations that are not in its saved file and no text
to ask about them. Every one of them was written again, and none named. Now the rules write nothing, and the
panel says why and what to do: save it as a Word document (.docx), then write them again.

**What this cannot see, said plainly.** From the whole text alone: a citation that is a raised number and nothing
else (every digit of the text reads like it); one typed over with words that share nothing with it while its
old words are typed by hand beside it; and words put before or after a citation that does not begin or end with a
bracket ("see [4]" made "see [4], as I read it"), which read as the sentence going on. The editors that give each
citation's text see all three, and so does a .docx in euoffice. And rule 3 leaves a
citation that nobody touched when the person typed a bracket of their own with its number or its year next to it:
it is named, and the person writes it again from the panel if they want it rewritten.

**What is left is given as it stands, to whoever writes.** Word's add-on writes each citation by itself and passes
over one that is left. euoffice cannot: its engine writes every live citation at once, in their order
(`.uno:TextFormFields`, `.uno:UpdateFields`), the left ones too, and the answer gave for a left one what a program
had last written. So "[2, my own words]" was named as left and stood as "[2]" afterwards (found in euoffice itself,
2026-12-27, `euoffice/tests/references/hand.mjs`). The answer now gives for a citation that is left what stands
there now (`shown`, `html`, `runs`), marks it (`left`), and says whether that is known (`known`): it is where the
editor or the file told each citation's text. Where only the whole text was read it is not (the citation was not
found as written, so what it reads as is exactly what nobody knows), and an editor that cannot pass over one then
writes nothing at all and says so: on an .odt in euoffice, and on a .docx its door has no file for, one citation
left holds back the writing of all of them. That is the careful side again, and it costs: rule 3's citation that
nobody touched holds the others back too. The mend that takes the cost away is in euoffice's engine (an entry with
no text is passed over: a few lines in each of the two commands, and a build of the engine); it is not made yet.
Proof: `WalkEightCoreTest` (from the file, from `now`, from the text alone), `HandWordsTest` (every generated form
is given back as it stands), and `hand.mjs` in the built euoffice.

**The reference list.** A line of the list changed by hand is asked about before the list is written again. A
citation's field says what a program last wrote in it; Zotero's field for the list says nothing of the kind, which
is why a changed line was written over without a word. So a list written here says what it was written as: a mark
of eight letters for each line, beside Zotero's own three settings in the field's code (`LiveField.listMarks`). A
line that stands in the list and has none of the marks was typed or changed by a person. Then the list is not
written: the answer names the line, and the list is written only when the person says so ("Write the list again":
their changes go, and the button says that). The citations are written either way. This holds in a saved Word file
(the window: "Write it again, the list too", into another new file) and in Word's add-on, which also no longer
writes the list over after every citation that goes in. A list that Zotero wrote last carries no marks (Zotero
writes its own code): nothing is known of it, nothing is claimed, and it is written as before. Not yet in
euoffice's panel, which writes the list without handing over its code.

**One work is written once in a citation.** Two works cited together and then made one in the library read
"(Berg, 2019; Berg, 2019, p. 4)". Of the items of one citation that are one work now, one that says nothing of
its own gives way to the one with a page or words; two pages of one work stay two. The field keeps every item, so
parting the two works again brings the old citation back.

**A key is not an address.** A citation made from a plain file carries the key the work had in that file. A
co-author's file calls another work by the same key. So a key alone never makes a citation mine: it is followed
only where what the citation carries is certainly my work, or is my work as my own file once said it before I
put it right (the library remembers the entries it was given: its other coats). Otherwise the citation is written
as the document has it, and one line says so.

What this costs, said plainly: someone who cites from a plain .bib with no library of ours, corrects a title in
that file and cites the work again has two entries in the list until the first citation is made again, and the
line says why. A library of ours does not have this: it remembers. (A name for the person's own file in the
address, so that their own key can be followed and nobody else's, would mend it; not built.)

**Proof.** `HandWordsTest`: documents are generated across the six styles of the short list (numbers and
author-year; pages, chapters, words before and after, the name left out, several works, year letters), with the
list under four headings or none, handed over three ways. Each is tried once as written (every citation
rewritten, none left) and once with a person's words in one citation in each place (end, beginning, middle, a
page, a colon, a year letter, the name taken out of the brackets, the year alone, all of it typed over), with the
old words typed by hand before or after it besides: that citation is never written over, it is named, and no
other is left that nothing put in doubt (none that shares no number and no word with it). The three things the text
cannot see are passed over there and said above. 150 documents in the suite and the three that a run of 3000
found beside them (2026-12-27), `-Deurefs.seeds=N` for more. The eighth
walk's own examples are kept as a test, and the saved file's answer in euoffice is held in
`WalkEightCoreTest.theSavedFileSaysWhoseWordsACitationsAreAndTheTextWhereItCannot` (one code standing twice, a
citation put in since the save, a file that is not there or is no document). The ninth walk's are in
`WalkNineCoreTest`: the code spelt otherwise or in two runs, a copy deleted since the save (read alike, and not),
another document's file, no text beside it; a bracket that names the citation's authors and no year, with the old
words typed before, after and at the end; 2,100 and 2,600 citations.

### The sixth look: what a fifth reader found (2026-12-25)

What was lost, mixed or doubled is the section above. The rest, each as its class:

- **Our own export always reads back** (`LibraryStream`). A library file is read entry by entry and written as it is
  made: our own, CSL-JSON, BibTeX, RIS, Zotero RDF, EndNote's two, PubMed's. What is held is the works. The library's own
  files are read and written so too, and what Zotero said and what files said stand in files of their own (`said.json`,
  `came.json`), the second read only when it is needed. Twenty thousand works with abstracts of 1,500 letters (47 MB)
  go out and come back at 384 MB, the window's memory, and at 256 MB (`LibraryStreamTest`, a program of its own each time;
  `SpeedTest`, through the window's own store): about 6 s in the core at 384 MB, 156 MB held with every work's words for the search.
  Only a list that does not say what it is and a JSON that is no list are held whole, up to a forty-eighth of the
  memory. A file whose works do not fit ends the reading in words, with nothing changed (`Store.room`). On the phone the
  app asks Android for the larger memory it gives (`largeHeap`; no permission). Never run on a phone.
- **A PDF's content is read once** (`FileHashes`): its name is kept by path, size and time, and while those stand the file is
  not opened. The reading is on a thread of its own, never the library's, and the list of links from elsewhere is read
  from the disk only when it changed. What this computer's own Zotero names is this computer's own at each reading. A PDF
  that another device linked and that is no longer the file it knew (marked up here, or another file) is named in
  Settings, and "They are mine, share all" settles all of them.
- **Lines read by guess** are each ticked or left out, and put right in place (title, authors, date, where it was
  published), with the words each was read from under it (`Store.GuessLine`). An entry that goes on over lines set in is
  one entry. A program's own table (CSV) and Better BibTeX's own JSON are said for what they are.
- **Undo and Redo.** A later reading of Zotero is on the stack like any act, with "Take it back" on its
  word; the first is where Ctrl+Z ends, so one press too many never empties the library. Ctrl+Y and
  Ctrl+Shift+Z do again what Ctrl+Z took back, act by act, until something else is done; marks in a PDF and styles have no
  redo. In the search field with nothing typed, both are the library's, and Escape gives the keyboard back to the list.
- **What is half written is the store's, not the page's**, and is written down as it is typed (`Store.half`, `half.json`): a
  note, a work's form, a comment on a mark, a style, a pasted list and its lines put right. A phone turned or a window made
  narrow draws another page for the same work, and the note went with the first; and when Android ends the app, or the
  window is closed, the words were gone. Now they stand at the next start where they were. Left on purpose or kept, they are gone
  from the file. Not among them: one-line names (a folder, a tag, a saved search), places in a citation.
- **Lists in French, German and Japanese** (`RefList`, `Names.ROLES`; the sixth walk, 13): "(dir.)", "(Hrsg.):", "(Hg.)", 編 are what a person
  did and no part of a name or a title; "(s. d.)" and "(o. J.)" are no date; "u." joins names, a stroke parts them; 森 彩 is family 森;
  第5巻第2号 and "Jg. 12, H. 3" are a journal's numbers, and 海岸研究 or 学会誌 by its name a journal.
- **The phone** takes what a file manager calls "some bytes" by Share, and several files at once (SEND_MULTIPLE). Not
  tried on a phone.

### The library of our own (`Shelf`, `Arrangement`)

`library.json` in one folder: CSL-JSON, each item whole as it came, our own
marks (added, edited) under `custom.eureferences`. `bin.json` beside it is the
bin: what was deleted, with its folders, tags and notes. `removed.json` names
what is not to come back when the same library is brought in again, unless
asked, and `brought.json`, `said.json` and `came.json` what Zotero and what files last said of
each work, to tell their changes from the person's. Since 2026-12-20
(Jim: "does eureferences not have folders????") `arrangement.json` beside them
holds everything about the works that is not the work: folders in the person's
own order, which works are in which, saved searches, tags and their colours,
notes, linked files, related works. A library from before opens unchanged and
gets that file at its first folder. A file that cannot be read is never written
over, and every write is a safe one (new file, then put in place).

Every removal and every bulk change gives back one `Change` that `undo` takes
back whole. Nothing is ever deleted by deleting a folder.

**What comes over from Zotero** (`Gathered`, read only):

| | Zotero, open on this computer | Zotero RDF (.rdf) | BibLaTeX (.bib) | CSL-JSON, RIS |
|---|---|---|---|---|
| Works, every field | yes | yes | yes, as its names allow | yes |
| Folders in folders | yes | yes | no | no |
| Tags (marked as Zotero's) | yes | yes | `keywords` | RIS `KW` |
| Notes | yes | yes | `annotation` | RIS `N1` |
| Notes that belong to no work | yes | yes | no | no |
| Links to files, by path | yes | yes | `file` | no |
| Related works | yes | yes | no | no |

A later bring-in adds what is new and takes what changed there, and leaves what
was arranged here: a work moved out of a Zotero folder here is not put back, a
renamed folder keeps its name, a tag taken off stays off, a note changed here is
not written over. eureferences' own export stays CSL-JSON any program reads and
carries folders, tags and notes under `custom.eureferences`; that is how the
phone and the add-ons get them.

**Notes that stand alone** (2026-12-22; `Loose`, `Arrangement.loose`, written
as `notes` at the top of `arrangement.json`): a note of no work, with the
folders it stands in and its tags. `Place.Notes` shows them, the newest first,
with a search of their own; "Put with a work…" makes one a note of a work and a
work's note has "Let it stand on its own" behind its three dots; every change
is taken back by its chip like any other. Zotero's own (top-level notes of the
local API, memos no work points at in an RDF file) come in with the library:
one that is news is added, one changed there and left alone here is brought up
to date, one deleted here stays away, and one deleted in Zotero goes here as
long as nobody changed it (`brought.json` keeps what each said, as for works'
notes). "eureferences, everything" carries them in the first work's `library`
object, so the phone gets them with the file; exporting a few works, or plain
CSL-JSON, does not. Checked by `LooseNotesTest` (core) and `NotesTest` (the
screens at both widths). Not built: a note listed among a folder's works,
changing a note's folders or tags here, writing them into an RDF export, and a
library that holds only notes and no work cannot carry them in an export (the
file has no work to carry them in).

**Measured** with 10,000 made-up works on this computer (`ArrangementTest`),
in milliseconds: bring in 699, file all into folders 70, open 388, rows 12,
fold for search (once) 603, one search 11, find duplicates 34, change one tag
28, delete one 202, move a thousand 14, undo it 21. Not measured on a phone.

### Reading a PDF (2026-12-21)

Jim, 2026-12-21: "pdf reader and all that"; his test: "browse the library and open a pdf". A work's linked PDF opens inside
eureferences on the phone and the computer (`shared/Reader.kt`); the button for the person's own program stays beside
it on the work's page and in the reader's menu, and a file that is not a PDF opens there as before.

- **Nothing draws a PDF a second time.** The pages, the letters where they stand and the outline are eubooks' own PDF
  reading: `PdfSource` in `:eubooks-core`, with PDFBox behind it on the computer (`eubooks-desktop/…/PdfDesk.kt`) and
  PDFBox's Android port plus Android's own renderer on the phone (`eubooks/…/PdfPhone.kt`). Those two files are compiled
  into eureferences as they stand (a `Sync` of the one file in each build script); nothing of eubooks was changed or
  moved. The phone app grows by PDFBox's Android port.
- **Reading.** Pages one under another, as wide as the room; larger and smaller by the buttons, two fingers, or Ctrl
  and the wheel, then sideways scrolling; "3 of 12" goes to a page; the page it was left at is remembered per file.
- **Find** looks through the whole file, four pages at a time off the window's thread, capitals or not, also across a
  line's end; the places are listed with the words around them and stepped through.
- **Contents**: the file's own outline, with the page of each line.
- **Selecting**: drag over words with a mouse; on a phone hold a word, then drag. A double press takes a word. The
  words are read in the order the file wrote them, so a column is not mixed with its neighbour (`PageText`), and a word
  cut at a line's end is whole again when copied.
- **Marks** (`Mark`, `MarkFile`): Highlight in one of six colours, Highlight and write, "Mark an area of a page", "Put
  a note on a page". A press on a mark opens it: its words, what was written about it, its colour, Delete (with Undo).
  They are kept in `annotations.json` beside the library, by work and file, as points on the page; **the PDF itself is
  never written**, and Zotero's storage neither.
- **Zotero's own annotations** come with "Read my Zotero library" (`items?itemType=annotation`), are shown beside
  the person's own, marked "from Zotero", and cannot be changed here. Each bringing in replaces them with what Zotero
  says now.
- **Copy with citation**: “the words” (Okafor et al., 2019, p. 51), in the chosen style, with italics for a word
  processor. The page is the printed one when the work's pages ("45–67") fit the file's page count (or one more, a
  cover sheet); else the page counted from 1 (`PageLabel`). A PDF's own page labels are not read.
- **Copy the marks into a note** puts every quotation with its page and comment into a note on the work.

Checked (`MarksTest`, `ArrangementTest`, `ReaderTest`): a made-up three-page PDF opened from the work's page off
screen, drawn, selected by dragging, quoted, highlighted, an area, the outline, find, zoom, the marks as a note, all of
it there after a restart, the PDF's bytes unchanged; a missing and a broken file said plainly; the phone's width.
**Not checked:** on a real phone or the emulator (the phone app compiles; Android's renderer and the copy of a
`content:` file were never run); a real paper of two columns, a scan (no words: nothing to select or find, and it says
so), a PDF of hundreds of pages, a rotated page (Zotero's marks would stand wrong on one); the installed program.
Marks are keyed to the file's content since 2026-12-21 and travel in the library file ("A PDF on the phone, when asked for" below).

### A PDF on the phone, when asked for (2026-12-21)

Jim, 2026-12-21: "phone app doesnt need to store whole pdf library, keep it available to download not downloaded
everything all at once instantly its too many pdfs for that." So: the library (works, folders, tags, notes, marks) is
on the phone whole; a work's PDF is not there until he asks for that one; then it comes, stays, and can be let go
again. Never all at once. The phone app has no internet and gets none: **eusync brings the file**, as the family's
carrier (docs/INTEGRATION.md §4, docs/EUSUITE.md §2 point 8).

**Where this is going** (Jim, 2026-12-21: "references structure will too [sync] before long and we'll move zotero
pdfs to gdrive storage that eureferences can access; we'll fully get out of zotero's payment for cloud storage"):
the PDFs live in his own Drive, in the folder eusync carries (`<record>/eusuite/eureferences/files/`, the way books
live in `eusuite/eubooks/`); the computer puts them there, Zotero's stored attachments included, as a deliberate step;
a phone fetches one when asked; and the library's structure is carried by eusync too. Built of that: everything on
eureferences' side for the PDFs (below), eusync's half of that, and the carrying of the structure ("The same library
on every device" below). None of it has run on a real phone or against a real Drive.

**Bring my PDFs over** (the computer; Settings, Your library, under "PDFs for the phone"). The page first counts and
weighs, copying nothing: how many linked PDFs, how many already in eureferences' own folder, how many elsewhere and
how many of those in Zotero's folder, how many are not on this computer, **what it takes: that many bytes more on
this computer (and how much is free) and the whole in the place eusync carries to**. Then "Bring N PDFs over": a
file at a time, each read where it stands, copied into `~/.local/share/eureferences/pdfs/<hash>.pdf`, the copy hashed
again, and only then does the work's link point to the copy (under the name it had; Zotero's key of it stays, so
reading Zotero again knows it and does not link it twice). Progress "12 of 40, 80 MB of 310 MB", Stop; stopped or
interrupted, what was copied stays and pressing again goes on. It refuses to start when the computer has not the
room. At the end the PDFs are lent to eusync (step 2 below) from eureferences' own folder. **Nothing in Zotero's
folder is ever changed, moved or deleted by eureferences**; what Jim does with Zotero's storage afterwards is his
own act in Zotero. The switch above it lends the PDFs where they stand, without copying, for whoever keeps Zotero.

**How it goes, end to end**

1. **The computer names each PDF by what is in it.** `PdfCarry.hash`: the first 32 hex digits of the file's SHA-256,
   kept with the link beside its size (`arrangement.json`: `"hash"`, `"size"`). Read once: when the file is opened in
   the reader, when the whole library is exported, and when lending is on; read again only when its size changed.
2. **The computer lends them** (Settings, Your library, "PDFs for the phone", off until switched on). It writes
   `~/.local/share/eureferences/carry/.lent`, in eu-common `CarryLent`'s own form (the form eubooks' books are lent in):
   one line a file, `files/<hash>⇥<size>⇥<hollow 0|1>⇥<path of the PDF>`. Nothing is copied: eusync reads each 500 KB
   piece (`files/<hash>.00000`, `.00001`, …) straight out of the PDF where it stands. A PDF no longer linked, and every
   one when the switch goes off, goes on as **hollow** (empty pieces), which gives its room back wherever it was carried.
3. **The library goes to the phone as it does today**: Export, "eureferences, everything", opened on the phone. That
   file now says each PDF's hash and size, and carries the marks.
4. **On the phone a file's row says where it is**: "On your computer, 3.2 MB. Not on this phone." with **Get the PDF**.
   The first time, one question ("Let eusync bring it?"): yes opens eureferences' carry folder to eusync (`EuCarry`,
   off until then). The hash goes on the phone's want list (`files/pdf/want.txt`, outside the carry folder: it is this
   phone's alone and is never carried), and eusync is told to look now.
5. **eusync brings the pieces of what is wanted, and of nothing else**, into the phone's carry folder
   (`files/carry/files/<hash>.NNNNN`). The row shows "Coming: 2 of 7 parts", with Stop.
6. **eureferences puts them together** (`PdfKeep.settle`): all pieces there, each of its size, and the whole hashing to
   its name, or it is not kept. Kept as `files/pdf/<hash>.pdf`; the pieces are deleted and it is taken off the want list.
   The row: "On this phone, 3.2 MB." and **Remove from this phone**. Settings, "PDFs on this phone": each one kept, its
   size, the total, Remove, Remove all.
7. **Marks follow the file's content**: `annotations.json` is keyed by the hash once it is known (`MarkFile.key`; what
   stood under the path or Zotero's key moves over, `MarkFile.moved`). The library file carries them (`custom.eureferences.marks`),
   and bringing a library file in merges them mark by mark (`MarkFile.merge`: a new one is added, a newer state wins, what
   was marked here stays; a mark deleted on the other device is not deleted here). So what is marked on the phone
   reaches the computer when the phone's library file is opened there, and the other way round.

Said plainly on the row when it cannot be: eusync not on the phone; eusync not carrying a record yet; an eusync that
does not know single files ("Update eusync": such an eusync is never let in, because it would bring every PDF); a
library file from a computer that never read its PDFs ("Export the library there again"); what arrived broken; a file
the computer no longer offers.

**What eusync must do (a ready brief; nothing of this is in eusync yet, and no eusync file was touched)**

eusync already carries `eusuite/eubooks/` in pieces with `BooksPass`. eureferences needs the same pass with one rule
added: **a device takes a piece only if it wants it.**

- *The computer (eusync-desktop).* Treat `<data>/eureferences/carry` like eubooks' carry folder: read `.lent` with
  `CarryLent`, and send the pieces (full or hollow) to `<record>/eusuite/eureferences/files/`. Never write a piece
  into that folder on a computer unless its base path is in `<data>/eureferences/carry/.want` (same lines as below;
  the file is absent today, so a computer takes none). `.want`, like `.lent`, is never carried.
- *The phone (eusync).* `carryList` on `com.eumeter.eureferences.family` answers `files`, `lent` and now **`want`**:
  lines `files/<hash>⇥<size>`. The key being there, even empty, means "pieces on demand". For such an app: bring the
  piece `files/<hash>.NNNNN` down (`carryWrite`) only when `files/<hash>` is in `want`; bring nothing else under
  `files/`; never delete or send back what the app deletes there. A piece whose size already stands in `files` is
  not brought again. Hollow pieces of a wanted file are brought too (empty), so the app can say it is no longer offered.
- *Now, not in fourteen minutes.* A new seam method `carryNow`, arg = the app's name (`"eureferences"`): run that
  app's pieces pass at once (as "something waits here" does for eubooks). Answer `ok`; only the app itself may ask
  for its own name.
- *Say so.* eusync's `hello` offers **`carryWant`** once all of the above holds. eureferences checks for `carrier`
  and `carryWant` before it ever opens its carry folder, so an older eusync is told "Update eusync" and brings nothing.
- *History.* "1 PDF brought for eureferences (3.2 MB)" in the digest; nothing per piece.
- A test to copy: `PdfPhoneTest.Carrier` (eureferences-desktop) is this brief in thirty lines.

**Built** (eureferences' side, phone and computer): all seven steps above; `PdfCarry.kt` (core: `PdfLend`, `PdfKeep`),
`Store` (`pdfAt`, `getPdf`, `stopPdf`, `letGoPdf`, `lend`), the row on the work's page, the two Settings entries, the
phone's door (`FamilyOffers`: the carry folder with `want`; fetched PDFs and pieces are left out of eusafe's backups,
they can be fetched again).
**Checked** (`PdfPhoneTest`, a computer's and a phone's library in temp folders and a stand-in for eusync that reads
the computer's list with eu-common's own `CarryLent`): the list is in the family's form and a piece is read out of the
PDF itself; nothing comes by itself; "no" to the question leaves the door shut; one file of three pieces comes alone,
its progress, the bytes equal; a second without a second question, opened in the reader with the mark made on the
computer; a mark made on the phone back on the computer; let go and asked again; Stop; a broken piece; a file no
longer lent; a library without hashes; the phone-width screen through all four states.
Also checked there: Bring my PDFs over (the count and sizes before, two files copied from a made-up "Zotero" folder
and another, the links and the mark following, the originals byte for byte and untouched, lent from the own folder,
nothing done twice, a copy cut short made again).
**eusync's half, built 2026-12-22** (docs/EUSYNC_SPEC.md §12; `eusync-core` `RefsPass`, `RefsPassTest`): the computer
sends the lent pieces, the phone's `want` is read with `carryList` and only those pieces come, `carryNow` runs it at
once, `carryWant` and `carryNow` are said in hello, the history says "1 PDF brought for eureferences (3.2 MB)". The two
halves have met only in tests, each against a stand-in for the other: never together, and never on a phone.
**Not checked:** a real phone and a real computer end to end. Never run on a
phone or the emulator, nor on a real Zotero folder (rule: Jim's is never read by a test; the first real run is his).
How long thousands of PDFs take was not measured.

A second computer cannot fetch a PDF yet (only the phone has "Get the PDF"). A fetched PDF is read here and is not
handed to another program on the phone. A PDF changed on the computer under the same size is not noticed until it is
opened there.

### The same library on every device (2026-12-22)

Jim, 2026-12-21: "references structure will too [sync] before long". One switch in Settings on each device, "The same
library on your devices", off until the person turns it on. On, what is changed on one device is on the others
without a file being exported and brought in: works and every field of them, folders with their names, places and
the person's order, tags with their colours, renames and merges, notes of a work and notes on their own, linked
files, related works, works made one, and what was marked in a PDF. Off, or with no eusync, nothing changes: the
library is this device's and goes elsewhere as a file, as before.

**Who does what.** eureferences opens no connection, on the phone or the computer. It writes what this device
changed as lines into its own files in its carry folder (`carry/log/<device>.00001.jsonl`, …), and reads the other
devices' files there. eusync carries the folder (`RefsPass`, docs/EUSYNC_SPEC.md §13): to
`<record>/eusuite/eureferences/log/` and back. No two devices ever write one file, so the carrier never has two
versions to choose between, and the merge is eureferences' own (`eureferences-core`: `SyncFold`, `SyncShape`,
`LibrarySync`). The phone asks eusync's hello for `carryLibrary` before it opens the folder: an eusync that does not
say it is told "This eusync cannot carry the library yet. Update eusync, then turn this on again." and nothing is
switched on.

**The form** is the family carrier's line (eu-common `CarryJournal`: `{"uid","at","by","data"}`), and the merge is
the idea of eumeter's record (core-sync: a row has an id, each field the time and writer of its last change, the
later change of a field stands, a deletion is an entry, "uid beats legacy key"), written again here because the core
depends on nothing.

- A row is a work `w/<id>`, a folder `d/<id>`, a tag `g/<id>`, a note of no work `l/<id>`, a work made one with
  another `s/<id>`, the marks in one file `m/<work>⇥<file>`, a device `dev/<id>`. A row is a set of keys: `c/title`
  (a field), `f/<folder>` (is in it), `t/<tag>`, `n/<note>`, `file/<name>`, `r/<work>` (related).
- A line sets some keys of one row at one moment; `null` takes a key away. Per key the later line stands (the later
  time, then the larger device id). Lines can be read in any order and any number of times.
- The time is not the clock alone: a device never writes a time that is not later than every line it has read, so a
  change made knowing of another is later than it whatever the clocks say.
- Each line says which change of the key it replaced (its time and device, not its value: a value set and set back
  must not hide what another device did meanwhile). So "changed on two devices without either knowing" can be told
  from "changed after".
- A deleted row keeps its keys and gets `~gone`. A key changed later than the deletion brings the row back.
- What a device held when it began is not a change. It is written with a time below every real one, the earlier the
  device began the higher. So any change made anywhere stands over it; of two devices that each began with a library
  the one that began first stands; and the end is the same whether the other devices' files were all there when a
  device began, or some, or none.

**What is decided, and how it is said.**

| What happened | What stands |
|---|---|
| Two devices changed different fields of one work | Both. |
| Two (or three) devices changed the same field, neither knowing | The later. Every other is listed in Settings ("1 field stands one way and was another") on every device, with "Take the other" and "Keep what stands", until a person says; said once, it is said everywhere. |
| A work deleted on one, changed on the other | Which came later. Changed later: the work is back ("1 work you deleted is back: it was changed there after you deleted it"). Deleted later: it goes to the bin of both, whole, and can be put back. |
| A tag renamed or merged on one while the other adds the old name | The other's work gets the new name: a tag is known by the name it was made under, not the one it shows. |
| A folder renamed, moved, deleted while the other files into it | The filing follows the rename and the move. A folder deleted on one and filed into on the other after that stands again, and stays. Two folders each moved into the other: one goes to the top, neither is lost. |
| The person's order of folders | Each folder has a number; a moved one gets a number between its neighbours, the rest keep theirs. |
| A note changed on both | Kept once for each ("A note was changed on two devices at once: both are kept."). A note added on each: both. Deleted on one, changed on the other: the changed one stays. |
| The same work brought in on two devices under two ids (same DOI; a book's same ISBN and volume) | One, the same one everywhere (the smaller id), with both devices' fields, folders, tags and notes. |
| Marks in a PDF | By mark, as the file export already did; Zotero's own too. |
| A device that begins with a library while others carry already | The carried one stands. What only the device has is added. A folder there that stands where a carried one stands (same path) is that folder. Where a field differs, the carried one is kept and the device's is listed there. |
| Zotero brought in again on the computer | Goes through the library's own rule (what the person changed here stands, `Shelf.bringIn`), and only what that changes is written as lines: it does not undo what another device did. |

The bin is each device's own: a work deleted elsewhere goes to the bin here if it was here, and each device empties
its own. Nothing is ever taken out of the lines.

**What the screens say** (Settings, "The same library on your devices"): each other device by name with "has
everything you changed here" or "N changes of yours have not reached it yet" (a device says in its own lines how far
it has read the others'); "Looked 2026/12/22 01:41"; "Last brought, …: 1 work changed on Phone."; what stands in the
way ("Waiting for eusync: a file from another device is only partly here"; "1 note is too large to be carried");
the list of fields that differ. While the window is open it looks every five seconds, which costs a comparison in
memory and no reading when nothing changed; a change is written at once and eusync is told eight seconds after the
last one (`carryNow`), not at every letter.

**Cost** (measured, a made-up library of 5,000 works, this computer, `LibrarySyncTest`): written for the first time
169 ms into 17 files, 4.9 MB in all; a look with nothing changed 7 ms; one change 56 ms and one file touched (a
small change never grows a file past 32 KB, so the carrier sends a few KB, not 300); a second device taking the
whole library 294 ms; taking one change 83 ms; opening again 193 ms. Not measured on a phone.

**Hostile pass** (a fresh reader given only the code, 2026-12-22; every finding traced, then fixed with a test, or
listed below):

- *A device switched on while its folder was still empty wrote its whole, older library as today's changes.* Now
  what a device began with is below every change, as above; `two devices that each began with a library…` and `a
  device that begins while only some of the files have arrived…`.
- *No room or no memory halfway left memory ahead of the library, and the next look wrote the difference as
  deletions.* Anything thrown halfway now means everything is read again from the files; and what is being put in
  is saved as pending first, so an app ended between the library and the state being saved makes the library say what
  the lines say before it writes anything (`no room or a stop…`).
- *Marks that cannot be read on one device were taken from every device.* Nothing is said of marks while they cannot
  be read.
- *A note kept twice brought a deleted work back.* Not for a deleted work.
- *A value set and set back hid the other device's change; of three devices only one other was shown.* Lines name the
  change they knew, and every other device's is shown or kept.
- *A copy of the library folder on a second computer was the same device twice.* The computer's name is kept with
  the state; in another place it is a new device, which joins.
- *One device's row grew with every round and was read quadratically.* Only what stands of it is kept in memory.
- *A folder that stood again fell when its work was taken out.* It is said to stand, once.
- *One line could outgrow what a file may be through the phone's door (512 KB).* A long row goes as several lines;
  one value over 160 KB (a note with a picture in it) is not carried, stays where it is, and is counted on the page.

**Forget this device** (Jim, 2026-12-22; built the same day). A device no longer used stood in the list for good as
"N changes of yours have not reached it yet". Each device on the page now has "Forget this device", which asks once
and says what it does. It takes the device out of the list, here at once and on the other devices when the line is
carried, and does nothing else:

- It is one line on the device's own row (`dev/<id>`, `forgot`), written by the device that forgets. **Not one line
  the forgotten device wrote is taken away or passed over**, before or after: they are part of what the library is,
  and a device that joins next year still reads them.
- *What it had changed and not sent.* Lines of it that arrive later are folded like any device's, by their own time:
  they stand where nothing later was changed, a field that was changed on both is listed with "Take the other", and
  what came is said by the device's name ("1 work added on Tablet"). Nothing of it is dropped and nothing is taken
  in without being said.
- *It comes back by itself.* A device is forgotten while the forgetting is later than everything the device itself
  has said. Old lines that turn up do not bring it back. The day it is used again, it reads the line and says its
  name again (a device never writes a time that is not later than every line it has read, so this holds with a clock
  months behind), is on every list again, and says on its own page: "This device had been taken off the list of
  devices on Computer. It carries the library again and is back on the list; nothing it changed was lost."
- *It cannot push an old library over the others.* What a device holds was never a change: only its lines are, each
  with the time it was made, so what the others changed since stands over them. A forgotten device whose library is
  put back from a backup begins again below every change, as any device does.
- Forgetting this device itself, an unknown device or one already forgotten writes nothing. Two devices forgetting
  the same one is one forgetting. A device forgotten by mistake while in use is back at its next change.

`LibrarySyncTest`, four more (25): off every list and the library untouched, the app closed and opened, a new device
still getting what the forgotten one made; back after weeks with an old library, also with a clock ninety days
behind; unsent changes that arrive without the device, then the device itself; a backup put back, forgotten while in
use, forgotten twice, and a quiet round after it writing nothing. `CarryTest` (desktop): the button, the ask and its
words on the Settings page, the row gone, the phone back on the list at its next change. Not seen on a phone.

**Decided 2026-12-22** (Jim: "All recommendations good"), each as it was recommended and as it is built:

| Question | Answer |
|---|---|
| Which device is switched on first? | The computer, where the library was brought in from Zotero: a device that joins later takes the carried library and adds what only it has. The switch says "Turn it on first on the device whose library is the right one." |
| Make the lines smaller (compaction)? | Not yet. 5,000 works are 5 MB; it waits until years of use have been measured. |
| One bin for all devices? | No: the bin stays each device's own. |
| Carry a note over 160 KB (a picture inside it)? | No: the limit stays, the note stays on its device and the page counts it. |
| How is a computer called in the list? | By the computer's own name. |
| Warn of a clock set far ahead? | No warning. |
| A note of its own shown inside its folder | Waits. |
| National libraries for books beside Open Library | Wait (`Isbn.group` is where one would go in). |
| "Forget this device" | Built, above. |

**Known, not built:**

- *The lines are never made smaller.* A work edited a thousand times is a thousand lines on the carrier and in
  memory. 5,000 works are 5 MB to begin with; years of use were not measured.
- *A forgotten device's lines stay* on the carrier and in memory, for the reason above: forgetting frees no room.
- *A clock set far ahead* on one device when it writes a change: every device then writes times after it until the
  date catches up. What was written knowing of a change still stands over it; between devices that have not heard
  of each other, "later" is then decided by how much each wrote, not by the hour. Field conflicts are still shown.
- *The bin is per device*, and a work deleted before a device ever had it is not put into that device's bin.
- *Two folders of one name made on two devices at once stay two.* (Only a device that begins takes a carried folder
  of the same path for its own.)
- *A library put back from an earlier day on the same device* (a backup): what that device wrote since stands, so
  the restore is undone by its own lines. On the phone a family backup leaves the lines and the state out, so a phone
  put back from one begins as a new device.
- *A kept-twice copy of a Zotero note* no longer says it came from Zotero.
- *The same computer name on two computers* defeats the copy check above.

**Checked.** `LibrarySyncTest` (21, the carrier stood in for by copying each device's files, whole or in part, in
any order): every row of the table above; clocks three days behind and forty ahead, a device back after weeks, a
file that arrives in part, the app closed halfway, a backup put back; every finding of the hostile pass; and three
devices over 140 mixed changes each time (bring in, edit, tag, untag, folders made, moved and deleted, notes, delete,
restore, rename a tag, loose notes; the carrier and the looks at random; an app closed now and then; every third
time each device begins with a library of its own): at the end all three hold the same library, nothing that was
made and not deleted is gone, and another round writes nothing. Run with 90 seeds once; 12 stay in the suite.
`RefsPassTest.twoLibrariesOfEureferencesBecomeOneThroughThePass` (eusync-core): eureferences' own `Shelf` and
`LibrarySync` on both ends and eusync's real pass with a folder standing in for Drive between them, 40 works, both
ways, a conflict shown and settled, a quiet round moving nothing. `CarryTest` (desktop, the real `Store` and
Settings page on both sides): off by default, an eusync that cannot is said, on, a tag one way and a note the other,
who has what, a conflict shown on the page (shot `65-carry`) and settled, off again. The phone app compiles.

**Not checked.** A phone or the emulator: the switch there, eusync's hello, the door, the folder. A real Drive. The
two apps and eusync running together (each was run against a stand-in for the other, or in one test process). A
real Zotero library joined on two devices. How it feels with 5,000 works on a phone. eusync's rhythm is unchanged:
the phone's pass runs when eureferences pokes it, when lines wait, or when the cheap look says the folder moved; how
long a change takes to reach the other device in real use was not measured.

### Search inside the PDFs (2026-12-21)

While something is typed in the search, the bar offers "Also inside the PDFs" (remembered). On, a work is also found
when its linked PDF says every word typed, by the same rule as everywhere (each word begins a word). The words of a
PDF are read out of it once, by the family's PDF reading, and kept as one plain text file a PDF in `words/` beside the
library (`PdfWords`, named by the PDF's content), so the first search takes as long as the PDFs are many and says
"Reading the words of PDF 3 of 40…"; after that it is a read of small files. Only files on this device are read: on
the phone, the PDFs that were got; the rest are counted and said. A scan has no words and is found by none.
**Checked** (`ReaderTest`): off by default and nothing kept; a word that only page three has; an answer belongs to
the search it was asked for; the words file is used again with the PDF gone. **Not checked:** a library of
thousands of PDFs (how long the first search takes, how long a search of the kept words takes), a real two-column
paper's word order, the phone. A saved search does not look inside PDFs.

### Check online (the computer only, 2026-12-21)

Jim, 2026-12-04: "able to check internet to confirm and correct". On the computer a work's menu, a selection's menu
and the list's right-click menu have "Check online…" (up to 40 works at once). The phone has no such entry: it has no
internet permission and gets none (`Side.records` is empty there).

- **Nothing leaves before "Ask".** The page (`shared/Online.kt`) first says to whom (the record's name and host),
  what goes with a request (the address, and that the program is called "eureferences": no name, no account, no
  cookie), and shows every address that would be asked, selectable: the DOI's address for a work that has one, the
  address with title, first family name and year only when there is no DOI or the DOI is not known there.
- **One after another**, a second apart, with Stop. For each work: the record's differences field by field ("Yours",
  "The record", why), each with its own "Take it"; nothing is taken together, a taken field can be put back from the
  chip, and what the form does not show of a work stays. Under each work: the addresses that were really sent.
- "has no record that is surely this work" when a search gives none or several; "could not be reached" and a bad
  answer said plainly, nothing changed.
- **A work by its DOI** (Bring in, "By its DOI"): the address is shown as soon as what is typed is a DOI, asked on
  the button, the work shown as an entry in the chosen style, added only on "Add it to the library".
- **Two records, picked on the page**: `RecordSource` (core, `Records.kt`) is one record: name, host, what it sends,
  the addresses for a work, how its answer reads, the number it can be asked by. `CrossrefSource`, and since
  2026-12-21 (Jim: PubMed next) `PubMedSource` (`PubMed.kt`): PubMed's public E-utilities, which answer in two steps
  (a search gives its numbers, "esummary" the works behind them); the page says so before anything is sent and shows
  the second address with "(the numbers it answered)" in the place of the numbers. It sends `tool=eureferences` in
  the address and no contact address, no key (Jim, 2026-12-21: no contact address to Crossref either). PubMed gives
  initials, not given names, so authors are compared by family name. OpenAlex, DataCite or a national library would
  each be one more.
- **A work by its number** (Bring in, "By its number"): a DOI goes to Crossref, a PubMed number ("PMID: 31452104"
  or the digits) to PubMed, one address, shown as soon as what is typed is one; the PubMed number is kept with the
  work.
- **Books by ISBN** (2026-12-21; Jim: "use your judgement", the lead's: Open Library). `OpenLibrarySource`
  (`OpenLibrary.kt`): openlibrary.org, a catalogue of books from every country that anyone can add to and correct,
  kept by the Internet Archive; no account, no key. It is asked **by ISBN only**, one address
  (`/api/books?bibkeys=ISBN:<13 digits>&format=json&jscmd=data`), and never by a title, because **an ISBN names an
  edition** and a title would be answered by another one. So: an ISBN typed on Bring in goes there; "Check online"
  with Open Library asks about each book by the ISBN it has here and says of a work without one that there is
  nothing to ask; two editions of one book in the library are each held against their own record. `Isbn` reads an
  ISBN in every way it is written (ten or thirteen digits, hyphens, spaces, "ISBN" before it), only with a right
  check digit, and holds it as thirteen digits so the two forms of one edition are one. The number of pages comes
  with the book. **A national library later**: `Isbn.group` says the registration group an ISBN stands in ("978-2",
  "978-3", "978-4"); a record that answers for a group is one more `RecordSource` whose `idAddress` takes only its
  group's ISBNs, listed before Open Library. None is built and no group or country is preferred.
- **In the connector** (`CatchRecords`, docs/EUREFERENCES_CONNECTOR.md): a page that names a book by an ISBN and no
  DOI is asked about at the records that answer by ISBN, and the edition found is merged like any record. It is in
  the core and **switched off** until eubrowser lets it in: `CatchSources.all(openLibrary = null)` leaves the record
  out. Needed in eubrowser (not this app's files): `openlibrary.org` in the catch's own list of hosts
  (`eubrowser/desktop/layer/eureferences/EureferencesCatch.sys.mjs`, `options.json`), and
  `-Deureferences.catch.openlibrary=` (empty for the real address) where it starts `eureferences --catch`.

**Checked** (`OnlineTest`, against a stand-in on 127.0.0.1 answering in Crossref's shape with made-up records): opening
the page sends nothing; after Ask exactly the address shown is asked, with `User-Agent: eureferences` and no cookie,
authorization, referer or from; year and pages proposed, one taken, the other left, a note kept; three works in turn;
a work unknown to the record; a 503; the record not there at all; no entry where there is no record to ask; a typed
DOI (not a DOI: nothing asked; unknown; found and added); PubMed in its own shape on the same stand-in: the two
addresses for a DOI, the search by title when there is none, no summary asked when the search finds nothing, no
"email=" and no key in any address, a number typed, a number PubMed does not know, a 503. Books (`IsbnTest`,
`OnlineTest`): ISBNs in eight spellings and nine things that are none; the groups; one address and nothing with it
that names the person; a book fetched and added with its ISBN and pages; a wrong check digit asking no one; an
article not asked about; two editions each put right from its own record; the connector's ask, answer, "no record",
a wait, and that it stays out until let in.
**Not checked:** the real Crossref, PubMed or Open Library, ever (rule; Open Library's answer is known from its documentation only, and it is community-kept: its editions are sometimes mixed or thin); so its real answers' oddities (several dates, titles in markup,
books in many editions) are known only from its documentation and the fixtures. Not tried in the installed program.

### Preprints and their published versions (2026-12-23)

Jim, 2026-12-23: Zotero "either treats [them] separate or says cant merge because not same [type], is very ignorant to
publishing system of preprints and publications being linked", and he would "prefer to cite publication once one
exists over the preprint". Here a preprint and the article it became are **one work in two versions**. All of it is
by rule, in `eureferences-core/Preprints.kt` (compiled to JavaScript too, so the add-ons have it), `Shelf`,
`Corrections`, `Matcher`, `WordFile`, `EditorRules`; the screens are `shared/Versions.kt`.

**Knowing a preprint** (`Preprints.sign`, which also says why): a DOI of a preprint server; a journal, publisher or
archive field that names one; an arXiv number in the DOI, number, address or Extra of a work with no journal of its
own; CSL's `article` (Zotero's "Preprint"); a `genre` that says preprint, working paper or e-print; BibTeX `@misc`,
`@unpublished` or `@article` with `eprint`/`archivePrefix` or `journal = {bioRxiv}`; RIS `UNPB` and `PREPRINT`. A work
with a journal of its own is the article, whatever number it carries in Extra. A version suffix (`v2`, `/v1`) is read
off and kept. The servers are data (`PreprintServers.ALL`):

- *Sure of the DOI pattern:* arXiv `10.48550/arxiv.`, bioRxiv and medRxiv `10.1101/` (only in their two shapes,
  `2023.04.01.535000` and the older six digits, because Cold Spring Harbor's journals share the prefix; which of the
  two is told by the work's other fields), PsyArXiv `10.31234/`, SocArXiv `10.31235/`, OSF Preprints `10.31219/`,
  SSRN `10.2139/ssrn.`, ChemRxiv `10.26434/chemrxiv`, Research Square `10.21203/rs.`, Preprints.org
  `10.20944/preprints`, TechRxiv `10.36227/techrxiv`, PeerJ Preprints `10.7287/peerj.preprints`, ESSOAr
  `10.1002/essoar.`, JMIR Preprints `10.2196/preprints.`, SciELO Preprints `10.1590/scielopreprints.`, Advance
  `10.31124/advance.`.
- *From memory, not looked up* (marked `sure = false`; a wrong one would only make a preprint go unrecognised by its
  DOI, or a rare work be taken for one and then need its type to agree): Cambridge Open Engage `10.33774/`,
  EarthArXiv `10.31223/`, EdArXiv `10.35542/`, MetaArXiv `10.31222/`, engrXiv `10.31224/`, SportRxiv `10.31236/`,
  AfricArXiv `10.31730/`, LawArXiv `10.31228/`, MindRxiv `10.31231/`, EcoEvoRxiv `10.32942/`, Authorea `10.22541/au.`,
  ESSOAr's second prefix `10.22541/essoar.`, Qeios `10.32388/`, ChinaXiv `10.12074/`.
- *Only with a type that says preprint* (they hold everything): Zenodo, HAL.

**Pairing, when both are in the library.**

1. *Stated by the works themselves* (sure): the preprint's CSL/Crossref `relation."is-preprint-of"` or a line
   "Published as:" / "Published in:" / "Journal reference:" with the article's DOI; the article's
   `relation."has-preprint"` or a line "Preprint:" with the preprint's DOI or arXiv number; the article carrying the
   preprint's arXiv number; both carrying the same journal DOI (an arXiv record does once its authors add it). These are made one **without asking**, said in
   a chip ("1 preprint is now kept inside its published version: the works themselves say so") whose Undo splits them
   and remembers not to do it again.
2. *By rule* (a guess, **only ever proposed**): the published work is an article, conference paper, chapter or book;
   same first author; title the same after folding (50), the same with a subtitle on one side (42), or at least 85%
   alike (35); both dated, the published one not earlier and at most 4 years later; at least half of the shorter
   author list shared (two thirds when the title is not exactly the same). Zotero's "Related" between the two adds
   weight and is still asked about. The reasons are shown as they are: "same title, 5 of 6 authors, 14 months apart".
   When two articles fit one preprint equally, neither is proposed.
3. *By hand*: a work's menu has "This is the preprint of…" and "Its preprint is…".

**What the rule does not pair, on purpose** (each in `PreprintsTest`): a reply, comment, erratum, correction or
retraction of a paper; part 1 and part 2; a conference abstract or poster; two papers of one group with nearly the
same title and different numbers in it; anything whose title differs in a word such as "revisited" or "protocol".
**What it misses, honestly:** a paper whose title was changed for the journal (very common), a preprint with a
different first author, a work without a date, a publication more than 4 years later. Those are found by a stated
link, by "Look for published versions" below, or by hand. "Not the same" and "Split them again" are remembered
(`not-versions`), so the same two are not proposed again.

**One work, nothing lost.** Both stay ordinary CSL items in `library.json`, untouched: any program that reads CSL JSON
reads two works, and an older eureferences reads the file as before. The link is in `arrangement.json`:

    "versions": {"<preprint id>": {"of": "<published id>", "how": "data|rule|hand|record", "at": "2026-12-23T10:00:00Z",
                                   "cite": "preprint", "gave-folders": [...], "gave-tags": [...]}},
    "not-versions": [["<id>", "<id>"]]

Lists, counts and search show the work once, as its published version; the preprint keeps its own DOI or arXiv
number, date, notes and files and is reached from the work's page ("Its preprint is kept inside it"). The published
work takes the preprint's folders and tags it did not have; which ones is recorded (`gave-…`), so **"Split them
again" takes exactly those back** and leaves everything as it was (`PreprintsTest`: the two files compared byte for
byte). The link travels in "eureferences, everything" exports (`custom.eureferences.library` of the first work) and
between devices (`LibrarySync` rows `v/<preprint>` and `x/<pair>`). Deleting or merging either work keeps the link
right. Per work: "Cite the preprint for this work" (`"cite": "preprint"`); for everything: Settings, Writing, "When a
preprint has been published" (on by default).

**Citing.** Nothing in a document is changed silently, and the other way round is never proposed (an article is not
turned back into its preprint).

- *Typed citations and the reference list* (`Corrections.propose`, so the window, the command line, euoffice and both
  add-ons): a citation of the preprint is proposed as the published version's, one edit per citation with the reason
  "cited as a bioRxiv preprint (2023); published in Journal of … (2024)"; pages and words around stay. The preprint's
  entry in the list is proposed as the published entry. When **both** are in the list, the report says so
  ("A preprint and its published version, both in the list"; from the list alone, by rule, with "it looks so: …") and
  the preprint's entry is proposed for removal. In a numbered list both entries are left, because their numbers are
  cited.
- *Live citations in Word* (`WordFile.published`, the document page's "Cite the published versions"; in the Word
  add-on the same button under the check, rules op `publish`): each Zotero field that cites such a preprint is
  rewritten to cite the published work, keeping locator, label, prefix, suffix and "suppress author"; when one
  bracket cites both, the preprint goes unless it carries a page or words of its own. Citations changed by hand are
  left and named. As always the result is a new file.
- **What Zotero then sees.** A field carries the item's Zotero address (`uris`) and its whole data (`itemData`). If
  the published work came from Zotero, the field gets that item's address and Zotero in Word treats it as its own.
  If it is **not in Zotero**, the field carries the whole work and a made-up address: Word shows it rightly, and
  Zotero's plugin, on its next refresh, will say the item is not in the library and offer to keep it as it is. The
  page says this before the button is pressed, and names each such work afterwards. eureferences never writes to
  Zotero, so the way to settle it is to add the article in Zotero.
- Google Docs keeps no fields: there the typed-citation path above is the whole of it.

**Styles.** A preprint is written in its own form. CSL styles get it from the item (`type: article`, `publisher` or
`archive`, `genre`): APA 7 gives "Okafor, A., … (2023). Title [Preprint]. bioRxiv. https://doi.org/…" where the
genre is there. The six hand-written styles put the repository where the journal would stand. One defect found and
mended: a style's `capitalize-first` turned "bioRxiv" into "BioRxiv" (Chicago); a first word with a capital inside
is now left as its owner writes it (bioRxiv, medRxiv, arXiv, eLife). Nature's style names no server, by its own file
("Preprint at https://doi.org/…"), as in Zotero. Not done: a version number ("Version 2") is not written by the
hand-written styles.

#### Look for published versions (the computer only, by the person's press)

What the computer app may fetch was already settled by "Check online": on a press, after a page that says to whom
and exactly what. This stands on the same door (`PublishedSource`, `PublishedAsk`, `PublishedAsked` in
`eureferences-core/PublishedAsk.kt`; the page is `PublishedScreen`). The phone has no internet and no such entry
(`Side.published` is empty there).

- Reached from "Preprints and their published versions": "Look online…". The page lists each preprint that is still
  on its own with the one address that would be asked, and sends nothing until "Ask about N preprints".
- **To whom, and what:** two records, and each preprint is asked about at the one that keeps it, so one request per
  preprint and never one at each. Crossref (`api.crossref.org`, the host "Check online" asks already):
  `GET /works/<the preprint's DOI>`. arXiv, for a paper that is arXiv's (Jim, 2026-12-24: "all recs good"; it was
  built and waiting): `GET export.arxiv.org/api/query?id_list=<the arXiv number>&max_results=1`. Both with
  `User-Agent: eureferences` and nothing else: no title, no name, no account, no cookie, no other work. Each sees the
  computer's internet address, as with any request. The page names both, with what each is sent, before the press.
- **What is read:** `message.relation."is-preprint-of"[].id` where `id-type` is `doi` (this shape is sure: it is
  Crossref's documented relation, and bioRxiv, medRxiv, Research Square and the OSF servers fill it in). An answer
  without `message` is "could not be read", never a guess. No relation means "names no published version", which the
  page explains can also mean that the server has not said so.
- One request a second, Stop, and resumable: answers are kept in `published-asked.json` beside the library (the
  preprint's id, the address sent, the DOI found, when). A preprint whose published version is known is never asked
  about again; "none yet" is asked again after 30 days; a failure is not kept and is asked again next time. Deleting
  the file forgets it.
- **Nothing is changed by an answer.** A found article that is in the library is listed under "Found online" with
  "Yes, one work" / "Not the same". One that is not in the library has "Add it and keep the preprint inside", which
  first shows the one further address (Crossref, the article's DOI) and asks it only on that press. A newly found
  publication is shown in the accent on the page where it was found; the standing list is not.
- **arXiv's answer** (`ArxivPublished`) is an Atom feed, read for `<arxiv:doi>` and `<arxiv:journal_ref>`, which a
  paper's authors fill in and many never do. **This shape is from memory and has never met arXiv's real answer**, so
  it is read strictly and fails soft: an answer that is empty, cut short, in another format, or whose entry is not a
  paper's own (arXiv answers an error as an entry) is "arXiv's answer could not be read. Nothing was concluded from
  it."; a whole feed with no entry is "arXiv does not know this preprint." Neither is kept, so it is asked again
  next time, and no DOI is ever taken out of such an answer. If the real service answers otherwise than remembered,
  that sentence is what a person sees, for every arXiv paper, and Crossref's side is untouched.
- **Not asked** (Jim, 2026-12-24): Zenodo's DOIs (DataCite's, not Crossref's); bioRxiv's own API, Europe PMC and
  OpenAlex, not built, to wait until a real library shows what these two miss. Nothing is asked at an interval or
  unattended: by the person's press only.

Checked: `PreprintsTest` (17: every server's pattern, the forms a file gives, pairs stated and by rule, the near
misses, one work and the exact undo, travel in files and between devices, each document path, the styles),
`PublishedAskTest` (4; arXiv's answer empty, cut short, an error's entry, another format and an empty feed among
them), `VersionsTest` on the screens at a computer's and a phone's width with a stand-in on 127.0.0.1 (5; the fifth
has both records named before the press, each preprint asked once at its own, and a cut and an empty arXiv answer
said plainly), and the add-ons' own checks (the rules compiled to JavaScript answer as the JVM's do, the new `publish` among
them). The add-ons' build had not compiled since 2026-12-21, when the rules began to name the PDF marks, which are
the JVM's; `addins/kotlin/Marks.kt` now stands in for what they name, as `Platform.kt` does. The pane's "Cite the
published versions" button was not pressed in a test. **Never tried:** a real library, a real Zotero, a real Word
document with Zotero's plugin looking at the changed fields, the real Crossref or arXiv.

### Saved from a page in eubrowser (the computer only, 2026-12-21)

Jim, 2026-12-21: "zotero connector browser replacement- we can do better". The research, the design, what is
built and what is not are in **docs/EUREFERENCES_CONNECTOR.md** (§5.1 is the state). In short, for this side:

- eureferences still opens no connection. eubrowser fetches; the rules are here: `Catch.kt` (which work a page is
  about, from the page's own metadata, its address, a selection), `CatchMerge.kt` (the page and the records laid
  together field by field, each with its source), `CatchDesk.kt` (the words eubrowser asks: `catch.see`, `.asks`,
  `.read`, `.have`, `.places`, `.save`, `.undo`; how a record's answer reads; "already yours"; the save),
  `CatchHelper.kt` (the pipe). All new files; nothing of the library's own code was changed for it.
- `eureferences --catch` is that helper: no window, started by eubrowser at the first question, gone after ten
  idle minutes. It READS the library. A save goes to the open window (`catch.save` / `catch.undo` on the family
  socket; `Store.caught` runs it on the library's own thread) so the file has one writer; the helper writes only
  when no window is open, by the same safe write. One save is one `Shelf.bringIn` change, so Undo takes it back
  whole, its PDF too.
- What it keeps: the work in `library.json` like any other, with where each field came from under
  `custom."eureferences-sources"`; folder and tags in `arrangement.json`; a PDF under `<library>/pdfs/` named
  `Family Year Title.pdf`, linked like a file the person linked.
- Tests: `:eureferences-core:test --tests '*Catch*'`; the whole way through a real headless eubrowser in
  `eubrowser/desktop/tests/eureferences_catch_test.py`. No test asks Crossref, PubMed or any site.

### The window and the phone's screens (`eureferences/shared`, 2026-12-16, folders 2026-12-20)

- **The side list** (the phone's first page): All works, Recently added, In no
  folder, Duplicates, Bin; the person's folders, nested, in their own order;
  saved searches that fill themselves; tags, coloured ones first. Works are
  dragged onto folders and folders into each other on the computer; "Also in"
  and "Move to" in a menu do the same on both. Several works are ticked at once.
- **The list**: columns on the computer (creator, year, title, publication,
  item type, added and more), chosen and sorted by a press on the head, one
  arrangement everywhere unless a folder is set apart; two-line rows with a sort choice on the phone. The search reads every
  field, notes and tags.
- **A work**: its citation and entry to copy, folders, tags, notes, files
  (opened with the program the computer or phone opens them with), related
  works, every field of its kind to edit, the kind itself to change.
- **Duplicates**: alike by DOI, ISBN, or title with name and year; keep one,
  which takes what only the others knew. Two chapters of one book are two works.
- **Bring in**: the person's Zotero (open on the same computer, read and never
  changed), a file (.bib, .json, .ris, .rdf; also dropped on the window), or
  pasted text; into a folder if wanted.
- **A document** (.docx): its citations matched to the library, made live or
  put into another style, always written to a new file.
- **Citing in the add-ons** can be narrowed to a folder or a tag (`places`, and
  `folder`/`tag` on `search`, in `EditorRules`). euoffice's own panel can ask the
  same two things and does not yet.

Data: `~/.local/share/eureferences/` (the `Shelf` above, and `settings.json`).
No internet by itself: it speaks to Zotero on this computer, and to Crossref only from "Check online" above. Checked:
its own tests; the packaged program started once in a private headless GNOME,
a second start handing its file to the first. Not checked: the button against
a real Zotero from the installed program (the same reader was run on Jim's
library from the tests).

### In euoffice (desktop, 2026-12-19)

Jim, 2026-12-04: "to be able to integrate ofc with euoffice". A text document open in euoffice has a
**References** button in the bar beside the tabs when eureferences is installed; without eureferences nothing of it
shows. It opens a panel at the right of the document, plain until asked, in the family's grounds and amber, every
line copyable, the lists scrolling. Three places and two settings:

- **Check.** The document as it stands, unsaved changes included, against its own list and the library: cited but
  not listed, listed but never cited, a year or a name that differs, two entries that fit, a list that is missing.
  A loose citation the list lacks comes with the work of the library it means, or the candidates. **Go to** selects
  the place in the text. Below them, the **corrections** the rules propose (a year put right, an entry written out
  from the library, a cited work added to the list), each with its reason, the old text and the new: **Accept**
  writes that one into the document as typing would (italics included; Undo takes it back), **Copy** copies it.
  Nothing is applied by itself and there is no "accept all". A correction that spans paragraphs (a whole list put
  in another order) can only be copied.
- **Cite.** The library, searched as you type; **Cite at the cursor** puts in the work as Zotero's own live citation
  (a field in a .docx, a reference mark in an .odt, as Zotero's Word and LibreOffice plugins write them), with a
  page if one is given. (The rules also take several works with places and words, and every CSL style, since 2026-12-20;
  this panel does not ask for them yet.) The numbers and year letters of the other live citations, and a live list if there is one,
  are put right at once.
- **Style.** "Write the live citations in this style" rewrites every live citation and the live list (the same
  reckoning as `WordFile.restyled`, `LiveStyle.kt`); typed citations follow through the check's corrections in the
  chosen style. "Put a live reference list at the cursor" adds Zotero's own list field there.
- **Style** at the top is "As the document is" until chosen: the rules then take the style of the kind the document
  cites in (numbers or names) that would change it least, and say which. A choice is kept for the next document.
- **Also my Zotero on this computer**, off until ticked: the person's own Zotero joins the window's library, read
  through its local API exactly as the window reads it, never written.

How it is put together (fitted to Collabora's own model, nothing of theirs edited, no engine rebuild):

- **The page**: `euoffice/branding/branding.js` asks euoffice's door whether eureferences is installed and, if so,
  puts the button in through upstream's own integrator hook (`UIManager.insertButton`, what the WOPI "Insert_Button"
  message calls; the press comes back as upstream's "Clicked_Button"). The panel is `branding-references.js`
  (loaded at the first press), its look in `branding.css` (the page's policy refuses styles written by a script).
  Upstream's `browser/Makefile.am` copies every `branding*` file into the page, so no build step changed. It speaks
  only upstream's words to the editor: the live body as Markdown (`.uno:ExtractDocumentStructure?filter=text`, the
  call upstream's AI panel uses), the live citations (`.uno:TextFormFields`, `.uno:Fields`, `.uno:Sections`, as
  upstream's Zotero plugin), a search as a regular expression (`.uno:ExecuteSearch`), `.uno:InsertText` and
  `.uno:Italic` as typing does, and the field commands of upstream's Zotero plugin. One private name is read: the
  document layer's `_onCommandValuesMsg`, watched and never swallowed, to hear those answers (the engine sends
  them without the command's name). A Collabora release that renames it leaves the panel unable to read the
  document; it then says that eureferences did not answer, nothing else breaks.
- **The door**: `euoffice/desktop/layer/euoffice-family.py` answers `GET /eureferences/hello` and
  `POST /eureferences/ask` on localhost:23129 with the same gate as Zotero's (Origin `file://`, its own host name;
  a website gets 403 and no word of the library), only the words check, search, cite, restyle, hello, styles, and a
  file only when it is a document open in this editor. It hands each question to `eureferences --editor` (found as
  the family finds programs: `/opt/eureferences/bin/eureferences`, `~/.local/bin/eureferences`) over a pipe, one
  JSON line each way. The helper starts at the first question, goes after ten idle minutes (and by itself after
  fifteen), and always when the door goes: its input closes. No socket, no window, no second copy of the rules.
- **The rules**: `EditorDesk` in the core. The answers name places as words: the stretch with as much of its own
  paragraph around it as makes it unique in the document, never across a live citation or a list number the
  editor draws, so the page finds it with one search. The live citations' text is never proposed as a typed
  correction. An insertion is carried out as the replacement of the words beside it. Report lines are given
  without long dashes.
- **Long documents**: the editor hands over at most 60,000 letters at once (`AIBodyTextMaxChars`, in the engine).
  A longer .docx is checked from its file as last saved, and the panel says so ("Save first to include the latest
  changes"); a longer document in another format is asked to be saved as .docx. Going to a place and accepting work
  on the open document as usual.

Checked (2026-12-19): the core's tests (`EditorTest`, 7, and the 162 before it, `WordFile.restyled` now on
`LiveStyle`); `euoffice/tests/references/door.test.sh` (who the door answers, the helper starting and leaving with
the door, the library never written); `run.sh` + `panel.mjs`, the built euoffice (the desktop package's stage of
2026-12-17 with this layer laid over it) in a closed network with a made-up library and paper: the button, the
check, Go to, Accept, a citation from the library as a live field, IEEE, a live list, saved and read back as fields
Word's Zotero finds; `long.mjs`, a paper past 60,000 letters checked from its file. **Not checked:** an .odt (the
reference-mark route is upstream's own and written to its shape, never run); a real manuscript; Zotero ticked
against a real Zotero; the French, Japanese and German words (written by us, not checked by a speaker).

Known: the editor does not hand over a live citation's shown text, so a live citation rewritten by hand is
rewritten again by Style and by the next citation's renumbering, as upstream's own Zotero refresh does (Zotero
in Word keeps those; a citation marked "don't update" in Zotero is kept here too). Making typed citations live
inside the editor is not there: the window does it on a file (`linked`).

### The add-ons: Word and Google Docs (2026-12-19)

Jim, 2026-12-19: "yes build the add-ons now so i can sideload them". Both are built in `eureferences/addins/` for
trying on his own documents by hand; the store listings stay his (docs/DEVELOPER_STEPS.md step 14, which has the
sideload steps). Each is the euoffice panel as far as its host allows: Check (findings with Go to; corrections each
accepted or copied, never all at once), Cite (the library searched as you type, a citation at the cursor), Style.

**Since 2026-12-20**: every style the program has (Docs: those that write in the text, with 15 languages), found by
words, what was used lately first; a .csl file added in the panel and kept there; the language; several works in one
citation, each with its place, words before and after and its names left out. In Word a notes style makes a footnote
with the field in it (`insertFootnote`, WordApi 1.5), and citations in footnotes are read and restyled. Moving a
document's citations into footnotes or back is the window's and the phone's to do, and the panel says so.

**One set of rules.** The rules are not written again in JavaScript: `EditorRules` and everything it stands on (the core's
files named in `build.sh`) are compiled by Kotlin/JS into one file, `out/rules/eureferences.js` (about
870 KB), which both add-ons load and ask in JSON exactly as euoffice's helper is asked (`ask`, plus `useLibrary` and
`forgetLibrary`, `eureferences/addins/kotlin/Api.kt`). For that the core was made platform-neutral where it was not:
the JVM's calls went behind `Platform.kt`, the file and network parts into files of their own, and five patterns
JavaScript cannot read were written in a form both read (`(?i)` as an option, `(?i:…)` letter by letter, `\p{IsHan}`
as `\p{Script=Han}`); the core's tests still pass. The compiler is the Kotlin/JS compiler Android Studio carries
(kotlinc-js 2.2.20 and its JavaScript standard library, on this machine): Gradle's own Kotlin/JS needs a JavaScript
standard library for 2.0.21 and a Node and Yarn download that its cache does not hold, so `build.sh` calls kotlinc-js
directly, through `scripts/eu-run`, in about ten seconds.

**The library** is a file the person picks in the panel (CSL JSON, BibTeX or RIS: Zotero's export, or the window's
`library.json`), read in the panel and kept in the panel's own browser storage (localStorage) when it fits (about 4 MB;
a larger one, or a browser that keeps nothing for the panel, is asked for again next time, and the panel says so).
Nothing of it, or of the document, is sent anywhere. Chosen over Word's document settings (they would put the library
inside the document) and over Docs' user properties (500 KB in all). **Zotero live is not possible**: Zotero's local
API answers only on the person's own computer, and the add-in is a web page inside Word or Docs; the panel says to
export instead.

**Word** (an Office add-in with a task pane; the XML manifest, which Word on the web, Windows and Mac all sideload;
provider Jim Bones; id `64961d03-be0f-435a-85cb-10d18815f4e1`, kept for good). `build.sh [BASE]` writes the site and
`out/manifest.xml` for an address (default `https://jimbonesgit.github.io/eureferences/`); `serve-local.sh` serves it
at `https://localhost:3000/` with a certificate it makes (a small authority the person trusts once, and a localhost
certificate it signs, in the ignored `.local-cert/`). What works (`word-host.js`):
- reading the body's paragraphs and Zotero's citation fields' codes (`body.fields`, WordApi 1.4), so live citations are
  never proposed as typed corrections and are restyled from their own data;
- Go to (a search for the place's text, the occurrence the rules' anchor says; a stretch past Word's 255-letter search
  as its head and tail); Accept (that text replaced run by run, italics as the rules mark them);
- Cite as Zotero's own field `ADDIN ZOTERO_ITEM CSL_CITATION {…}` through `insertField` (WordApi 1.5), the numbers and
  year letters of the other live citations put right after; where Word does not let an add-in make a field, the
  citation goes in as text and the panel says, in those words, that it is not live;
- Style: every live citation's code and shown text rewritten, a live list (`ADDIN ZOTERO_BIBL`) rewritten or put in.

Not there, and why: whether Word on the web lets an add-in insert an ADDIN field at all is unknown until tried (Word's
documentation lists the field types it inserts, and the fallback is built for the case it refuses); making typed
citations live (the window does it on a file, `linked`); a document's own Zotero settings (style) are not changed by
Style, as Zotero would; reading text boxes, and typed citations in footnotes.

**Google Docs** (Apps Script: `Code.gs`, `Sidebar.html` with the rules and the panel inlined, since an Apps Script page
loads no files of its own, and `appsscript.json` asking exactly `documents.currentonly` and `script.container.ui`).
Extensions › eureferences › Open eureferences opens the sidebar. What works (`Code.gs`, `docs-host.js`): the text read
paragraph by paragraph; Go to (`findText`, the occurrence the anchor says, `setSelection`); Accept (the text replaced
with its italics; a correction that adds an entry on a new line makes a new paragraph of the same kind); Cite as text
at the cursor. Docs keeps no fields, so there is no live citation, no live restyle and no live list in Docs: Style
there checks in the chosen style, and the typed citations are put right by the corrections, one by one. Zotero's own
Docs plugin keeps its citations as links to `https://www.zotero.org/google-docs/…` with their data in the document's
named ranges (its own format, not documented for others): those links' text is handed to the rules as live citations
(`shown`), so the check never proposes to rewrite one, and nothing of Zotero's is written or read further.

Checked (2026-12-19), `eureferences/addins/tests/run.sh` (a few minutes, nothing fetched, through `scripts/eu-run`):
`rules.test.mjs`, the compiled rules against the JVM's helper on the core's own made-up fixtures (every raw document of
the core's tests and the one-line ones, in four styles, search, cite, restyle, the SHA-256 addresses): 819 answers,
all the same; `static_test.py`, the manifest well-formed with every address under the base it was built for (Pages
and localhost), the Docs project's scopes exactly the two, the pages loading nothing but Office.js; serve-local.sh's
certificate and pages over https; `panes.mjs`, both panels in a headless Chrome with every address refused, the real
`pane.js`, `word-host.js` and built `Sidebar.html` with `Code.gs` against stand-ins for Word and Docs: the library
picked, kept, read again and forgotten, the citations and list read, findings, Go to, Accept (exact text and italics),
a long stretch, cite (a live field, and text where fields are refused), restyle in IEEE, a live list; in Docs, the
Zotero link kept and never corrected, an entry added as its own paragraph, cite at the cursor and without one (36
checks). The core's tests: 170 (6 skipped), all pass. Again on 2026-12-20 with the styles: 1,016
answers the same, every shipped style in three languages among them; 44 checks of the panels, a footnote with two works,
a style added from a file and a broken one among them; the core's tests 191. **Not checked:** the real Word (on the web or elsewhere) and the
real Google Docs: the stand-ins follow the APIs' documentation, not the hosts; whether Word on the web inserts the
ADDIN field; a real manuscript; the French, Japanese and German words (ours, not checked by a speaker).

### Word documents: live with people who use Zotero (2026-12-15)

Jim: "ensure eureferences word processing elements are compatible with
zoteros, so i can collaborate with zotero users still", and "not only in
collabora/linux environment but also normal windows and mac usrs". So there
is no field of our own. A citation is written as the field Zotero writes in
Word (`ADDIN ZOTERO_ITEM CSL_CITATION {…}`, the list as `ADDIN ZOTERO_BIBL`,
the settings in the document's properties), after Zotero's own sources.

- **Read.** Zotero's and Mendeley's citations, in the text and in notes, each
  with the work the document carries: a co-author's works can be read and
  restyled without their library (`WordFile.library()`).
- **Make live** (`linked`, `--live=`). Every typed citation that comes to
  exactly one work of the library is put into a field and reads as it did,
  its look kept. "Tanaka (2018)" keeps the name in the sentence; the field is
  the bracket. The reference list becomes the live list only when every entry
  is cited, because Zotero writes it anew from the citations and would drop
  the rest. What is not sure is left alone and named.
- **Change the style** (`restyled`, `--restyle=`). Citations and list together,
  in any style here, between the text and footnotes too. What a person rewrote by hand is left, as Zotero does.
- **Mend.** LibreOffice, and euoffice until its patch is built, drops the space
  before a field's code when it saves a .docx, and Zotero in Word searches for
  it. Every change puts those spaces back.
- **The rest of the file** stays byte for byte. No other program need be
  installed to open the result: it is an ordinary Word document.

Checked: unit tests; two real files of Mendeley's and EndNote's read; a
document typed in LibreOffice made live, restyled, opened and saved again by
LibreOffice 26.2 with its text, fields and settings intact. **Not checked:
in Word with Zotero, on Windows or Mac.** There is none here; the rules come
from reading the plugins' source.

Not done: OpenDocument (.odt) files; documents that keep their citations as
bookmarks (refused, with what to do in Zotero); a list with works added or left out by hand is left to
Zotero. A CSL id of the shape `13514722/V5D7Z3EL` is taken as a person's own
library; if it was a group's, Zotero does not find the work and uses the one
in the document.

### A library of our own: what exists, what is Jim's call

The store is built (`Shelf` above), a plain file of its own. Whether it is also
to be the family's list of works, shared with eubooks, is not settled (below).
The way in and out: `ListLibrary.load(file)`
and `ListLibrary.save(file)` (`.bib` as BibTeX, anything else as CSL-JSON),
on `CslJson.write` and `BibTex.write`. A library written to CSL-JSON and
read back is the same works, field for field (the year letter goes in CSL's
`year-suffix`, "author list cut short" in CSL's `custom` object); BibTeX
likewise, except that a work with no key is given one ("okafor2019") and a
work of no stated type is written `@misc`.

### Italics, without choosing a format

`Formatter.entryStyled` gives an entry as a `Styled`: the plain text, exactly
as `entry` gives it, and the ranges of it a style sets in italics (the
journal, in APA with its volume; the title of a book, report or thesis; the
book a chapter sits in; nothing in Vancouver). `Styled.runs()` gives the same
as pieces, each italic or not. Every `Edit` that writes an entry carries the
italics of its new text (`Edit.italics`, `Edit.styled()`), so euoffice or an
add-on can set real italics and a plain-text host can ignore them. Citations
in the text carry none (an MLA short title of a book would want them: not
done).

### An entry of a pasted list: what stands beside the title (2026-12-27)

What an entry says beside its title is read as what it is, whatever more it says of it (`RefList`; the eighth walk,
7, and the ninth, 6).

- *A bracket after a title that names an edition is the edition's, all of it*: "(3e édition revue et augmentée)",
  "(2nd ed., revised and enlarged)", "(2., überarb. Aufl.)", with the volume that may follow ("(2e éd., t. 3)"), and
  also where the edition has no number: "(Rev. ed.)", "（改訂版）". The number is the edition where there is one, else
  the words. Brackets that name no edition are the title's. ("revue et augmentée)" was left in the title, and
  （改訂版） went to the publisher.)
- *A family name written in capitals is the family name, wherever it stands* (`Names.natural`): "MOREAU Inès",
  as French lists write a name, also where the title stands in « ». Four letters at least: two or three capitals
  may be initials.
- *A thesis says so in square brackets*, also with "Unpublished" before it.

Not read yet, said plainly: a Japanese article written 「title」『journal』 is taken for a book, and "(dir.)",
"(Hrsg.)", （訳） after one name are taken off the name without making its bearer an editor or a translator.

### What is only read with the list to go by

Some shapes are citations in one document and ordinary prose in another, so
the reader is only allowed them when the document's own list (or the
library) says so. `InText.read(text)` alone reads none of these;
`Matcher.check` works out the permission and passes it on.

- **Numbers in round brackets**, "(1)", "(2–4)", "(1, 3)", "(3, p. 14)":
  only when the list is numbered, the document cites in no square bracket,
  and every number in the bracket is a label of the list. Even then a
  bracket is left alone when it stands like something else: an item of an
  enumeration ("three reasons: (1) cost, (2) time and (3) trust"), the
  number of an equation, figure, table or step, the start of a line, a line
  with an "=" in it, or stuck to a word ("f(1)"). The price of that care: a
  real citation in one of those places (at the start of a hard-wrapped line,
  or "(1)" straight after a comma and before a word) is not read, and its
  entry shows up as never cited.
- **MLA's name and page**, "(Tanaka 14)", "(Brandt and Tanaka 3–5)", "(Okafor
  et al. 45)", with a short title "(Brandt, Ledger 201)", with no page
  "(Tanaka)", and the page alone "(14)" when the sentence names exactly one
  first author of the list: only against an MLA list (not numbered, no entry
  in an author–date, Vancouver or IEEE shape, and an MLA-shaped entry or the
  heading Works Cited), and only when the name is the family name of a first
  author in it. "(Table 4)", "(May 12)", "(Leeds 2)" are not citations. The
  price: an MLA citation of a work the list lacks is not seen at all, so it
  is not reported as missing.
- **A family name of several words in the sentence**, "García Márquez
  (2019)", "Northern Rivers Health Organization (2020)": read whole only
  when the list or the library has exactly that family name (accents or
  not); otherwise the last word is the name, as before.
- **An `@name` in prose** is a cite key only when the library has the key or
  it reads as a name and year of the list ("@okafor2019" beside an Okafor
  entry). `[@key]` and `\cite{key}` are always keys. With no list and no
  library, a bare `@name` is nobody's key.

### Known limits (honest list)

- Heuristics, never yet run on a real manuscript. Real lists will show
  shapes the rules misread; `--entries` is there to find them.
- Typed footnotes ("Ibid.", a short form after a full one) are not read: in plain text a note is a mark here and words
  somewhere else. Notes styles are written, and live citations in notes are read and restyled.
- The careful readings have their price, each named under "What is only
  read with the list to go by": a round-bracket number where an enumeration
  would stand, and an MLA citation of a work missing from the list, are not
  seen. A one-digit page alone, "(5)", is not read either.
- Capitals are put on English titles only, told by the item's language or,
  without one, by its words. A document written in Chicago or MLA and turned
  into APA keeps those capitals for works the library does not know.
- MLA: a second work by the same author keeps the name rather than "---". When
  another style is turned into MLA the list's heading is left as it is.
- A superscript number cannot carry a page: asked for superscripts, a
  citation with a page is written "(2, p. 14)".
- Journal names are
  not abbreviated (that needs a list of abbreviations).
- The Zotero library reads the person's own library only (no group
  libraries), holds it in memory until `refresh()`, and uses `java.net.http`
  like the Crossref client (a desktop matter in any case).
- Japanese is best effort: 田中（2019） and （田中, 2019） are read and matched
  to 田中太郎; full-width punctuation inside entries is not.
- Converting between a numbered and an author–date style proposes the whole
  list as one edit (its order changes); entries the library does not know are
  kept word for word.
- `CrossrefLookup` sends `User-Agent: eureferences` and nothing personal. It
  has only ever been run against hand-written fixtures and a stand-in on this
  computer, in Crossref's shape.
  It uses `java.net.http`, which Android lacks: a phone passes its own fetch.

## A link another device wrote (2026-12-25)

A linked file is a path. With one library on every device that path may have been written by another device, or by whoever
can write the storage. `LinksFromElsewhere` keeps, on this device alone, which paths came from outside; such a file is lent,
copied into eureferences' own folder or named by its content only when it is a PDF whose content the link already says.
Linking the same file here makes it the person's own word. What is called .pdf and is none is no longer lent. Settings says
how many are not lent and why. docs/EUSYNC_SPEC.md §17.

## Starting again (2026-12-30)

Settings › Your library › "Start again with an empty library", asked once (`shared/StartAgain.kt`; how it reaches every
device: eu-common `FreshStart`, docs/EUBOOKS.md "Starting again"). The library's files, `pdfs/` and a phone's fetched PDFs
go by moving into `Set aside <date>` in eureferences' own folder; `sync.json` and what was read of Zotero are forgotten,
so the device joins as a new one and Zotero is read whole at the next press, never by itself. Styles and settings stay.
The lines after a start stand in `log/<start>/`. A device with something half written, or a PDF open, waits until it is not.
Not tried on a phone or a real Drive.

## To settle when it is taken up

- Which public sources to check against, and their terms (no automated hits
  on public services from Jim's machine while developing:
  `feedback_no_automated_hits_on_public_services`).
- Whether the "homebrew" library is a new store or simply the family's own
  list of works shared with eubooks. (Reading and writing it as a CSL-JSON
  or BibTeX file is done either way.)
- One matching engine in plain Kotlin shared by euoffice and the desktop, and
  what the Google Docs and Word add-ons would need instead (those run in the
  hosts' own add-on systems).
- ~~What a correction looks like on screen.~~ In euoffice (2026-12-19): one by
  one, each with its reason, old and new text; Accept or Copy; no "all".

Raised by the build:

- Crossref asks polite clients for a contact address in the User-Agent
  (their faster "polite pool"); the client sends none, by the no-personal-
  details rule. Whether the app ever sends one, and whose, is Jim's call.
  Other sources (OpenAlex, DataCite, PubMed, national libraries for books)
  would each be one more `WorkLookup`.
- ~~Which styles next, and whether to write them by hand or read CSL files.~~ CSL, since 2026-12-20 ("The styles").
- A citation that fits its entry except for the year or a letter of a name is
  linked to that entry and reported; a proposal then follows the library. If
  the library is the thing that is wrong, the proposal is wrong too: the
  reason line always says what was changed.
- Numbered styles are written `[1]` unless asked otherwise (`NumberForm`,
  `--numbers=`): `(1)` and superscripts are there for Vancouver. Which is
  the default for Vancouver on screen is open.
- In a document, "(Brandt, 2021)" is taken as the work by Brandt alone when
  the library has one, even if it also has Brandt & Tanaka 2021; typed loosely
  ("Brandt 2021") the same case gives both as candidates.
- ~~Writing accepted corrections back into an open document, with formatting.~~
  Done in euoffice ("In euoffice").
