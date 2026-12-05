# eureferences — notes

Status: **the core is built and unit-tested; nothing else exists**
(2026-12-04). `eureferences-core` is a plain-Kotlin module with no screen: it
reads citations and reference lists by rule, matches them both ways, holds a
library (BibTeX, CSL-JSON, RIS files), resolves loose references, writes five
styles and proposes corrections. Tested only by its own unit tests on invented
samples (90 tests, `scripts/gb :eureferences-core:test`), never on a real
manuscript. Not built: any app or screen, the euoffice integration, the
Google Docs and Word add-ons, a live Zotero connection. The Crossref client is
written but has never spoken to Crossref (fixtures only, by rule). **Mark: R14 (Jim, 2026-12-04)**: the mortarboard, its tassel three
growing dots ("i like r14, is clever"), chosen from round 2
(`docs/marks/eureferences-candidates-2.png`; he took none of round 1, R1 to
R8: "always some icon element, some dots playing a role"). Its source is
`docs/marks/eureferences/mark-R14.xml` (drawn by
`docs/marks/eureferences-candidates-2.py`). There is no app to carry it yet,
so it is wired in nowhere.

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

## What is built (2026-12-04)

`eureferences-core/` (package `com.eumeter.eureferences`), pure JVM, no
dependencies at all (it has its own small JSON reader), so euoffice, a desktop
app or a phone app can each take it as it is. Rules only, no AI.

| File | What it does |
|---|---|
| `Model.kt` | `Person`, `Work` (authors, year, title, container, volume, issue, pages, DOI, URL, publisher…). |
| `Names.kt` | Names made comparable: accents, particles (van, de, von), ü = ue, a "near miss" (a letter or two off); author lists in every common order. |
| `InText.kt` | Citations in running text: author–date in brackets and in the sentence ("Smith and Jones (2019, p. 4)"), several per bracket, 2019a/b, numbered ([1], [2–4], [1, 3], [3, p. 14], superscripts, ^1), keys (`@smith2019`, `[@a; @b, p. 4]`, `\cite{a,b}`). |
| `RefList.kt` | Finds the list under its heading (English, French, German, Japanese) and reads each entry into fields: APA, Harvard, Chicago author-date, Vancouver, IEEE, MLA; an unknown shape gives what could be found plus the raw text. |
| `Matcher.kt` | Citation → entry and entry → citations, and the report (below). |
| `Library.kt` | `ReferenceLibrary` (works, by key, by DOI, by words), `ListLibrary`, importers `BibTex`, `CslJson` (what Zotero exports), `Ris`. |
| `Resolver.kt` | A loose reference ("Smith 2019", a key, a DOI, a few title words) → the one work, or the candidates when unsure. |
| `Format.kt` | A work as a citation and as a list entry in APA 7, Harvard, Chicago author-date, Vancouver, IEEE. |
| `Corrections.kt` | `propose(text, library, style)` → a list of edits (span, old, new, reason); `apply(text, edits)` applies exactly the edits passed in and refuses stale or overlapping ones. Nothing is ever applied by itself. |
| `Lookup.kt` | `WorkLookup` (by DOI; by title + author + year), `Compare` (differences → proposed field corrections, taken one by one), `CrossrefLookup` for api.crossref.org. |
| `Check.kt` | The check from a terminal. |

### Running the check

    scripts/gb :eureferences-core:jar
    java -cp eureferences-core/build/libs/eureferences-core.jar:<kotlin-stdlib.jar> \
      com.eumeter.eureferences.CheckKt <text file> [library.bib|.json|.ris] \
      [--style=apa|harvard|chicago|vancouver|ieee] [--entries]

It prints the report; with a library, also the corrections it would propose
(it never changes the file and never touches a network). `--entries` lists
every entry as the fields it was read into, to see what the rules made of it.
The text file is plain text or Markdown: reading .docx/.odt is the host's job.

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

### Zotero, and the one connection

Today the Zotero route is a file: Zotero's own export (CSL JSON, BibTeX or
RIS) read into a `ListLibrary`. No live connector is written. euoffice
(`docs/EUOFFICE.md` §4, §4.1) talks to the person's own Zotero on the same
computer: Zotero 7's local API at `http://localhost:23119/api/`, user id `0`,
no key, once "Allow other applications on this computer to communicate with
Zotero" is on; with Zotero's web API and the person's key as the fallback;
citations stored in the document as Zotero's own fields. A live library here
should be one more `ReferenceLibrary` over that same local API (its items
come as CSL-JSON with `format=csljson`, which `CslJson` already reads), and
the corrections should be able to write Zotero's fields in euoffice rather
than plain text, so a document stays live for Zotero's Word and LibreOffice
plugins. That is one connection for both, not a second.

### Known limits (honest list)

- Heuristics, tested on invented samples only. Real lists will show shapes
  the rules misread; `--entries` is there to find them.
- Not read: footnote styles (Chicago notes, OSCOLA), MLA's author–page
  citations "(Smith 45)", numbers in round brackets "(1)". MLA is read in a
  list but not written.
- An `@name` in prose that is not an address is taken for a cite key.
- Two-word family names without a particle are read inside brackets but not
  in the sentence form ("García Márquez (2019)" reads as Márquez).
- Output is plain text: no italics (journal and book titles), and Vancouver
  journal names are not abbreviated (that needs a list of abbreviations).
- Japanese is best effort: 田中（2019） and （田中, 2019） are read and matched
  to 田中太郎; full-width punctuation inside entries is not.
- Converting between a numbered and an author–date style proposes the whole
  list as one edit (its order changes); entries the library does not know are
  kept word for word.
- `CrossrefLookup` sends `User-Agent: eureferences` and nothing personal. It
  has only ever been run against hand-written fixtures in Crossref's shape.
  It uses `java.net.http`, which Android lacks: a phone passes its own fetch.

## To settle when it is taken up

- Which public sources to check against, and their terms (no automated hits
  on public services from Jim's machine while developing:
  `feedback_no_automated_hits_on_public_services`).
- Whether the "homebrew" library is a new store or simply the family's own
  list of works shared with eubooks.
- One matching engine in plain Kotlin shared by euoffice and the desktop, and
  what the Google Docs and Word add-ons would need instead (those run in the
  hosts' own add-on systems).
- What a correction looks like on screen. In the core it is settled: a list
  of proposals (place, old, new, reason), and only what the person accepts is
  applied. How they are shown and accepted (one by one, all, per kind) is not.

Raised by the build:

- Crossref asks polite clients for a contact address in the User-Agent
  (their faster "polite pool"); the client sends none, by the no-personal-
  details rule. Whether the app ever sends one, and whose, is Jim's call.
  Other sources (OpenAlex, DataCite, PubMed, national libraries for books)
  would each be one more `WorkLookup`.
- Which styles next, and whether to keep writing styles by hand (five now) or
  read CSL style files, which is what Zotero and euoffice's plugin use.
- A citation that fits its entry except for the year or a letter of a name is
  linked to that entry and reported; a proposal then follows the library. If
  the library is the thing that is wrong, the proposal is wrong too: the
  reason line always says what was changed.
- Numbered styles are written `[1]` for both IEEE and Vancouver (Vancouver
  also allows `(1)` and superscripts).
- In a document, "(Brandt, 2021)" is taken as the work by Brandt alone when
  the library has one, even if it also has Brandt & Tanaka 2021; typed loosely
  ("Brandt 2021") the same case gives both as candidates.
- The check reads plain text. Reading citations out of a .docx/.odt, and
  writing the accepted corrections back with formatting, is the euoffice side.
