# eukeyboard — research and a proposal

Status: **started (2026-12-21).** Jim read the research below the same day and
said "go ahead with all recs": the ten decisions of §4 are decided as
recommended (§6). `eukeyboard/` now stands as a layer over HeliBoard v4.2 and
builds an APK: tap and swipe typing in English and French, swiping by an open
engine, the person's words as plain files with Keep in one press, Forget and a
page of them, the family door for eusync. A second round (2026-12-22)
polished the strip and the words, read the layer with hostile eyes and mended
what that found (§13), added a copy of the words as a file, and proved the
release build and the install script on an emulator. A third round the same
day, on Jim's "All recommendations good" (§12): the swipe engine's trained
model is fetched, checked and in the build (§8); HeliBoard's door for a
dictionary file handed in by another app is shut (§13, row 8); Mozc's build
tools are fetched and its engine is built for Android and answers on the desk
in both of his ways of typing. A fourth round the same day, on his "Undone
stuff should be done": **Japanese is in the app**, two keyboards (rōmaji on
QWERTY, the 12 keys with flicks) typing through Mozc inside the keyboard,
both typed correctly on the emulator (§10). A fifth round the same day, on
his "the left undone stuff should be closed up … finish the job": the 12
keys draw their five kana around the finger, the part being converted can
be made shorter or longer from the row, **what Japanese learns travels with
eusync** as a plain journal of choices (§10.4), the mark is chosen (Q1), and
other apps' fields, a long sentence and an update in place were typed on the
emulator. **Nothing has been tried on a real phone, and nobody has typed on
it for a day yet.** What is
built, how it was tested and what is not known: §7 to §13. The research
(§1 to §5) is kept as it was written, before any source was read.

The research was read from the projects' own public pages on 2026-12-21; each
claim carries its link. Where a page did not say, this document says "not
stated" instead of guessing. Release pages on GitHub show day and month
without the year: the year is given only where another page confirms it.

## What it is (Jim, 2026-12-21)

> "eukeyboard? Don't like how most keyboards don't learn my text that we'll
> and what they do learn they send to the big tech companies. Surely we can
> do better. I use gboard now and use the swipe text heavily, use English
> french and Japanese inputs. I think we can do better than gboard. Do some
> research about what we should start with as our baseline to modify. Open
> source data owned by us can sync to a new device and all that, adaptive and
> learns your usage, swipe/glide essential. Easy way to add a word to
> dictionary permanently especially names it sometimes is slow to learn or
> when I typo once that's the version of a new word remembers. I think we can
> do better for ourselves."

So, in order: (1) it learns his words quickly and correctly, (2) what it
learns never leaves his devices except by his own carrier, (3) glide typing
is essential, (4) English, French and Japanese, (5) one easy act to keep a
word for good, and one to forget a wrong one, (6) what it learned moves to a
new device.

The family's way for it: no internet permission, learning only on the
device, what it learned kept in plain files the person owns, eusync carrying
those files. His phone is a Samsung Galaxy A54.

## The short answer

- **Baseline: HeliBoard** (GPL-3.0, the same licence as this repo, no
  internet permission, alive, already has learned-word backup, a long-press
  "forget", and English + French typed together without switching).
- **Glide: not the Google library HeliBoard loads today** (closed, not
  acceptable). Use an open engine: HeliBoard's own funded open library when
  it is good enough, and until then one of the open engines that exist now
  (§3). Which one is decided by **measuring them on public swipe data before
  anything is promised** (stage 0), because glide is the thing he uses most
  and the one thing no open keyboard is proven to do as well as Gboard.
- **Japanese: Mozc** (BSD-3-Clause, the open part of Google Japanese Input)
  as the conversion engine inside the same keyboard, with Sumire's MIT
  engine as the lighter fallback.
- **Our layer first:** the learning store as plain files + eusync, one tap to
  keep a word and one to forget it, a typo never learned on one use, the
  family look.
- **Honest risk:** glide accuracy at Gboard's level is not proven by any open
  engine, and French glide less than English. Japanese inside HeliBoard does
  not exist upstream yet. These two are the work; the rest is ordinary.

## 1. The candidates

### 1.1 Summary table

| Keyboard | Licence (their words) | Alive? | Glide | English / French | Japanese | Learning | Internet |
|---|---|---|---|---|---|---|---|
| **HeliBoard** | "licensed under GNU General Public License v3.0" | Yes: 4.2 marked Latest (12 Oct), 4.3-beta2 (15 Nov); 4.0 was added to F-Droid on 2026-07-12 | "only with closed source library", not shipped; an open replacement is being built under an NLnet grant | Yes, with "Multilingual typing" | None. Open request, a contributor is working on it | History dictionary + personal dictionary, long-press bin = forget + blacklist, backup of learned data | "Does not use internet permission, and thus is 100% offline." |
| **FUTO Keyboard** | "FUTO Source First License 1.1" (not open source: see 1.3) | Yes: v0.1.30 (04 Aug) | Own engine, "FUTO Swipe" (open models + library) | Yes | Yes: Mozc integrated in 0.1.26, flick and QWERTY | Own personal dictionary menu, export file of everything | "Your keyboard shouldn't connect to the internet." |
| **FlorisBoard** | Apache-2.0 | Yes but slow: v0.5.2 stable, v0.6.0 alphas | Being re-implemented, roadmap "0.7+" | Layouts yes; "Word suggestions/spell checking are not included in the current releases" | Not on the roadmap | None to speak of yet | "respects your privacy" |
| **AnySoftKeyboard** | "released under the Apache2 license" | Yes: v1.13-r2 Latest (08 Sep), v1.14-r1 pre-release (10 Dec) | Own, "Gesture typing"; reports are mixed and old | Yes (language packs) | No | User dictionary, incognito mode | "NO internet access" |
| **OpenBoard** | GPL-3.0 | Effectively dead: last release v1.4.5 (05 Aug, year not shown; long ago), HeliBoard is its living fork | On its to-do list only | Yes | No | AOSP's | none |
| **Fcitx5 for Android** | LGPL-2.1 | Yes (0.1.2 on F-Droid, Nov 2025) | None | "English (with spell check)"; French not listed | "Japanese (via Anthy Plugin)"; Mozc "planned" in 2023, not there | Engine-level | not stated |
| **Mozc** (engine) | "BSD 3-Clause" | Yes as an engine; an Android **library** (`libmozc.so`) is still built, the Android **app** is gone | n/a | n/a | The reference open kana→kanji engine | Its own history and user dictionary | n/a (a library) |
| **Sumire** (スミレ) | "MIT License © 2024 Kazuma Naka" | Very: v1.7.199 on 20 Dec | No | English QWERTY with typo correction; no French | Yes: flick, QWERTY romaji, own engine on Mozc dictionary data | Learning dictionary + user dictionary | "does not request the Android `INTERNET` permission" |
| **CleverKeys** | GPL-3.0 | Yes, one maintainer, 5,309 commits | Own neural engine (CTC model, ONNX Runtime), French bundled | Yes both | No | "Learn From My Typing", per-word delete, per-language custom dictionary | "zero network permissions" (their words) |
| **LeanType** | "GNU General Public License v3.0 only" | Yes: 4.4.4 added to F-Droid 2026-12-20 | "Open-source swipe typing as an optional plugin", neural model for English, French, German, Spanish | Yes both | not stated | HeliBoard's | Standard build HAS network (AI features); an "Offline flavor has no internet permission" |
| **Urik** | GPL-3.0 | No: README says "Indefinite Hiatus" | Own, "geometric path matching" | 19 languages, list not shown | Yes, kana→kanji on Mozc dictionary data | Encrypted SQLCipher store, browse and delete | "No telemetry, analytics, or network permissions" |

Sources for the table are the links under each keyboard below.

### 1.2 HeliBoard

- **Licence.** "HeliBoard (as a fork of OpenBoard) is licensed under GNU
  General Public License v3.0", with Apache-2.0 files kept from AOSP
  ([README](https://github.com/HeliBorg/HeliBoard)). GPL-3.0 allows our
  modified redistribution as long as our version is GPL-3.0 too and its
  source is published; this repo's `LICENSE` is already GPL-3.0, so nothing
  changes for us. The repository now lives under the `HeliBorg` organisation
  (the old `Helium314/HeliBoard` address redirects).
- **Alive.** Releases 4.2 (12 Oct, Latest), 4.3-beta1 (18 Oct), 4.3-beta2
  (15 Nov) ([releases](https://github.com/HeliBorg/HeliBoard/releases));
  F-Droid lists 4.0 as added 2026-07-12, so these are 2026. 2,598 commits.
  The recent notes are about exactly Jim's complaint: 4.3-beta1 "reduces
  unwanted words being added to typing history", 4.3-beta2 reduces learning
  of words typed with wrong capitalisation (as summarised from the release
  page).
- **Glide.** The README: "Glide typing (*only with closed source library*
  ☹️)", "not included in the app, as there is no compatible open source
  library available". The library is Google's `libjni_latinimegoogle.so`,
  which the person finds and loads by hand
  ([discussion 1161](https://github.com/HeliBorg/HeliBoard/discussions/1161));
  a user there calls the copy in circulation about four years old and less
  accurate than today's Gboard. **This blob is not acceptable for
  eukeyboard, and redistributing it would not be lawful for us anyway.**
- **The open replacement is funded and under way.** HeliBoard has an NLnet
  (NGI Mobifree) grant: its native library "will receive a major update /
  overhaul, and include support for gesture typing", "The resulting library
  will be a drop-in replacement for the current & the Google library",
  licence "going to be under Apache-2.0, most likely"
  ([issue 2226](https://github.com/Helium314/HeliBoard/issues/2226)). Since
  3.7 the app has an opt-in gesture-data gathering mode; collection was
  extended to the end of 2026; donated data is published under CC BY-SA 4.0
  ([dataset](https://codeberg.org/eclexic/heliboard-gesture-data),
  [tutorial](https://github.com/HeliBorg/HeliBoard/wiki/Tutorial:-How-to-Contribute-Gesture-Data)).
  **No release of the new library was found, and no date is promised**: the
  maintainer says nobody is moved to it until it performs comparably to
  Google's, and that the work continues past the grant.
- **Languages.** English and French dictionaries, and "Multilingual typing":
  several Latin-script languages on one layout, suggestions from all of them,
  no switching. Its own wiki admits the cost: "When using multilingual
  typing, the user history dictionary may occasionally add words to the wrong
  language"
  ([wiki, Text Correction](https://github.com/HeliBorg/HeliBoard/wiki/6.-Text-Correction)).
- **Japanese: none.** Issue
  [639](https://github.com/Helium314/HeliBoard/issues/639) (open since
  2024-04-04). The maintainer, 2026-06-20: "Japanese input needs to be added
  by someone who is familiar enough with this, and I'm not." In August 2026 a
  contributor (syormon) reported working on romaji and 12-key input with a
  Viterbi kana→kanji converter over Mozc dictionary data, "inspired by
  sumire"; the maintainer wants the dictionary as an optional download and
  the converter started only when a Japanese layout is on. No merged pull
  request was found. The maintainer also notes Japanese "goes clearly above
  what the current native library can handle".
- **Learning** (wiki, same page). Up to four dictionaries: main, history
  ("words typed by the user, including next-word data"), personal, contacts
  (off by default). Auto-adding to the personal dictionary is optional and
  needs the word to be missing from the main dictionary and typed
  repeatedly. Forgetting: "removing the suggestion by long-pressing the
  suggestion and then tapping the bin icon", which removes it from personal
  and history and blacklists it. Incognito mode learns nothing. "Backup and
  restore your settings and learned word / history data" exists, as one
  backup file made by hand. The history dictionary is AOSP's binary format,
  not a file a person can read.
- **Privacy.** No internet permission. Nothing found against it.
- **Layerable?** It is the AOSP LatinIME tree in Java/Kotlin plus a C++
  native library, the most-forked open keyboard (LeanType and others are
  layers on it), with a maintainer who merges. Its learning code is the part
  we would replace, and that is a contained area (the "history" and
  "personal" dictionaries behind the suggestion facilitator). Not checked by
  reading the source: this is from the documentation only.

### 1.3 FUTO Keyboard

- **Licence: not open source, and it restricts exactly what we would do.**
  "The code is licensed under the FUTO Source First License 1.1"
  ([README](https://github.com/futo-org/android-keyboard)). From
  [LICENSE.md](https://github.com/futo-org/android-keyboard/blob/master/LICENSE.md):
  "You may modify the software only for non-commercial purposes such as
  personal use for research, experiment, and testing"; "You may distribute
  the software or any part of its source code only if you do so free of
  charge for non-commercial purposes"; "you may not remove or obscure any
  functionality in the software related to payment to the Licensor in any
  copy you distribute to others"; "You may not alter, remove, or obscure any
  licensing, copyright, or other notices of the Licensor"; the grant is
  "non-sublicensable, non-transferable". So: a free, non-commercial
  eukeyboard built on it would be permitted **today**, but it would carry
  FUTO's payment screen for ever, could never be part of anything sold, is
  not GPL-compatible (its code could not be mixed with eu-look or anything
  else of ours under GPL-3.0 in one program), and the terms are one company's
  to change for future versions. That is not the footing the family stands on
  with Firefox, Thunderbird, SmartTube or Collabora. **Not a baseline.**
- **What it proves is possible.** It is the same AOSP LatinIME ancestor "with
  significant changes", and it has done both hard things on that tree:
  - Glide with its own engine, **FUTO Swipe**: an encoder that is "layout-
    and language-agnostic", a small per-language context model, a decoder per
    language and layout, then dictionary-constrained beam search. They report
    "a top-4 fail rate of only ~4% on our test set" and warn "real-world use
    may vary". "we only have a QWERTY English decoder for now"
    ([swipe.futo.tech](https://swipe.futo.tech/)). Release 0.1.26 says swipe
    "should now recognize the åäö keys ... and other keys in other
    languages", so other languages run on the general encoder.
  - Japanese: "The mozc Japanese input library has been integrated into FUTO
    Keyboard", flick and QWERTY layouts, a dictionary download, import of
    MSIME/ATOK personal dictionaries
    ([0.1.26 notes](https://newreleases.io/project/github/futo-org/android-keyboard/release/0.1.26)).
- **The parts of FUTO's work with freer terms** (their page's words; the
  repository's own licence file could not be opened, the address guessed for
  it returned 404, and a second copy of their site says MIT for the library,
  so **this must be read in the repository before it is relied on**): the
  swipe inference library "GPL", the models under the "FUTO Model License"
  (described as permissive with attribution; not read), and "a dataset of 1
  million swipes under the MIT license". The MIT dataset is useful to us
  whatever else is decided: it is test data for stage 0.
- **Learning.** Own personal-dictionary screen; an export file with "all of
  your settings, your personal dictionary, clipboard learned words, imported
  resources" moved by hand
  ([Android Authority, 2026](https://androidauthority.com/replace-gboard-with-futo-keyboard-3693170)).
  v0.1.29.1 fixed "swipe not immediately learning new words".
- **Privacy.** Offline by design. No complaint found.

### 1.4 FlorisBoard

Apache-2.0, "Currently in beta state"
([README](https://github.com/florisboard/florisboard)). Modern Kotlin and
Compose, the cleanest code to read of the group by reputation (not verified).
But: "Word suggestions/spell checking are not included in the current
releases" and are a goal for 0.6; glide is to be re-implemented in "0.7+";
"there are no ETAs"; CJK is not on the roadmap
([ROADMAP.md](https://github.com/florisboard/florisboard/blob/main/ROADMAP.md)).
Latest: v0.5.2 stable, v0.6.0-alpha02 pre-release
([releases](https://github.com/florisboard/florisboard/releases); years not
shown). A keyboard without suggestions cannot be the base for one whose point
is learning. **Not a baseline; worth watching** because HeliBoard's new glide
library names it as a possible second user.

### 1.5 AnySoftKeyboard

Apache-2.0, "NO internet access", "Incognito Mode - will not learn new
words", "Gesture typing", "lots of languages via external packages"
([README](https://github.com/AnySoftKeyboard/AnySoftKeyboard)); v1.13-r2
Latest, v1.14-r1 pre-release
([releases](https://github.com/AnySoftKeyboard/AnySoftKeyboard/releases)).
Its glide is its own open code, which is its one advantage over HeliBoard
today. What was found on its accuracy is anecdotal and old (one 2021
comparison calls it better than FlorisBoard's; one user says "the swiping
works great"; another mistypes on its layout). No Japanese. An older Java
codebase with every language as a separate APK, which fits "one keyboard, his
three languages" badly. **Second choice for Latin only, if stage 0 shows its
glide engine is the best open one**; its engine could then be borrowed
(Apache-2.0 code may be used inside a GPL-3.0 program).

### 1.6 OpenBoard

GPL-3.0; glide typing sits on its "known wanted features" list
([README](https://github.com/openboard-team/openboard)); last release v1.4.5
([releases](https://github.com/openboard-team/openboard/releases); the page
shows 05 Aug without a year, and it is years old, from memory 2022: not
confirmed). Not marked archived, but HeliBoard is where its development
went. **Dead for our purpose.**

### 1.7 Fcitx5 for Android

LGPL-2.1; an input-method framework from the Linux desktop, strongest for
Chinese; "Japanese (via Anthy Plugin)"; "Virtual Keyboard (layout not
customizable yet)"; no glide
([README](https://github.com/fcitx5-android/fcitx5-android)). Anthy is an
older, weaker converter than Mozc. Mozc was "planned but they need to support
custom keyboard layout first" in November 2023
([F-Droid forum](https://forum.f-droid.org/t/mozc-for-android-update/23889/12));
no Mozc plugin was found today. A user: "No 12-key, only qwerty input"
([Lemmy thread](https://lemmy.world/post/36140391)). **Not a baseline**:
no glide, no French listed, and a phone keyboard is not what it was made for.

### 1.8 Mozc, and Mozc for Android

"All Mozc code written by Google is released under The BSD 3-Clause
License"; "This OpenSource project originates from Google Japanese Input";
"not an officially supported Google product"
([README](https://github.com/google/mozc)). Its build table still has an
"Android lib" target and a guide "for Android library (`libmozc.so`)": the
**engine** for Android is maintained, the old **Android keyboard app** is no
longer in the tree. The Lemmy thread above describes the old app as "outdated
since before the pandemic" and a recompiled 2019 build as "janky". The open
dictionary is a subset of Google's (the README points to a separate "About
Branding" page for the differences, which was not read): conversions,
especially new names and slang, will be somewhat behind Gboard's. That gap is
real and cannot be closed by us except through the person's own learned
words. **This is the engine to use, as a library, not an app to fork.**

### 1.9 Sumire and other open Japanese keyboards

- **Sumire (スミレ)**, `KazumaProject/JapaneseKeyboard`: "MIT License © 2024
  Kazuma Naka", offline, no INTERNET permission, flick and QWERTY romaji, an
  engine of its own ("LOUDS trie dictionary and N-gram language model") on
  Mozc dictionary data, a learning dictionary, a user dictionary
  ([README](https://github.com/KazumaProject/JapaneseKeyboard)). Released
  almost daily (v1.7.199 on 20 Dec,
  [releases](https://github.com/KazumaProject/JapaneseKeyboard/releases)).
  One developer. A user: "seems pretty promising", "Flick key is
  fantstic". Its engine is Kotlin and MIT, so it can be compiled into a
  GPL-3.0 keyboard without a native build: the lighter way to Japanese.
- **Urik**: GPL-3.0, glide by "geometric path matching", Japanese on Mozc
  dictionary data, learned words in an encrypted store that can be browsed
  and deleted; but "Indefinite Hiatus"
  ([README](https://github.com/urikdev/Urik)). Useful to read, not to build
  on.
- **Zinna** (F-Droid `io.github.soichi11208.zinna`): came up as an open
  Japanese keyboard; its page did not load, so nothing is claimed about it.
- azooKey (a neural converter) is an iOS app; no Android keyboard of it was
  found.

### 1.10 Found beyond the list: open glide engines that exist today

- **LeanType** (`LeanBitLab/LeanType`), "fork of HeliBoard with additional
  features": since 4.4.2 "Open-source swipe typing as an optional plugin",
  "(arm64), with a neural model for English, French, German and Spanish",
  4.4.3 "Swipe typing in all active languages", GPL-3.0-only
  ([F-Droid](https://f-droid.org/packages/com.leanbitlab.leantype/index.html),
  [README](https://github.com/LeanBitLab/LeanType)). **Which engine and
  model the plugin is, and the plugin's own licence, are not stated on either
  page**: to be read in its source at stage 0. Its standard build has full
  network access for AI features, so LeanType itself is not our base, but a
  GPL-3.0 open glide plugin already fitted to HeliBoard, with French, is the
  most directly useful thing this search found.
- **CleverKeys** (`tribixbite/CleverKeys`): GPL-3.0, began as a fork of
  Unexpected Keyboard, now a Kotlin rewrite; glide by a "CleverKeys-trained
  CTC model (2.9MB) trained from scratch on MIT-licensed real swipe data"
  through ONNX Runtime; French among 7 bundled languages; "Learn From My
  Typing" with per-word delete and per-language custom dictionaries; no
  network permission; its 89.3% top-1 figure is English only and
  self-reported, "no accuracy number is quoted" for several other languages
  ([README](https://github.com/tribixbite/CleverKeys)). One maintainer, very
  fast-moving. No Japanese. Its engine and model are candidates for stage 0;
  as a whole keyboard it is younger and less proven than HeliBoard.
- **FUTO's swipe library and models** (§1.3), if the licences read as their
  site says.
- **HeliBoard's own new library** (§1.2), when released.

### 1.11 Typing two languages without switching

- English + French: both are Latin script, so one layout can draw
  suggestions from both dictionaries at once. HeliBoard has it ("Multilingual
  typing"); Gboard has it; the known flaw is a learned word filed under the
  wrong language (HeliBoard's own wiki, §1.2). Glide across two languages
  means the decoder searches both word lists: LeanType claims "Swipe typing
  in all active languages"; for the other engines it was not stated.
- Japanese cannot be mixed in that way: kana is a different layout (12-key
  flick or romaji QWERTY) and what is typed is held as a "composing" text
  until converted. Every keyboard, Gboard included, makes Japanese a mode
  one switches into (globe key, or a swipe on the space bar; FUTO v0.1.30
  improved "swipe-to-switch-languages"). What can be done better: inside the
  Japanese mode, romaji typing that offers English words too, and one learned
  store that knows a name in both scripts.

## 2. What people complain about: the list to beat

Jim's own points first, each with what was found.

1. **Slow to learn names and new words.** Android Police's reviewer on
   Gboard: autocorrect "aggressively fix[es] words mid-sentence, especially
   when I'm typing slang, names, or multilingual phrases" (as quoted in a
   search summary of a Yahoo-syndicated article; the article itself was not
   opened). In HeliBoard a new word reaches the personal dictionary only
   after it has been typed repeatedly
   ([wiki](https://github.com/HeliBorg/HeliBoard/wiki/6.-Text-Correction)).
   No keyboard found offers "keep this word" as one visible tap at the
   moment the word is first typed.
2. **A typo, typed once, is learned as a word.** Reported of HeliBoard by
   users ("will learn my misspellings before it suggests a proper
   replacement", "learning garbage"; from a search summary of Lemmy
   threads, not opened), and the maintainer is working on it (4.3 betas,
   §1.2). In Gboard the cure is the same long-press, "Remove suggestion", or
   "Delete learned words" for everything
   ([Google support](https://support.google.com/gboard/answer/9058584)); one
   Android Central user found even erasing all learned words did not cure it
   (search summary).
3. **An easy, permanent "add this word".** Everywhere it is a settings page
   several levels down (Android's Personal dictionary). FUTO built its own
   screen for it; nobody puts it on the suggestion strip.
4. **Data going to big companies.** Gboard: "Federated learning doesn't send
   the text you speak or type to Google, but will send what it learns to
   Google", on by default
   ([Google support](https://support.google.com/gboard/answer/12373137?hl=en)).
   SwiftKey, when signed in, "will then periodically send fragments of data
   about the words you use to a Microsoft cloud service"
   ([Microsoft support](https://support.microsoft.com/en-us/topic/d737059d-8810-448e-b376-9af56171a37d)).
   These are the companies' own statements; no independent audit was found.
5. **Swipe quality.** For the big keyboards: periodic regressions ("After
   the last update it got noticeably slower. Swipe typing stutters and
   misses half my gesture", quoted in the review analysis below). For the
   open ones it is the main reason people go back: HeliBoard needs a
   hand-loaded closed library that is years old (§1.2); FlorisBoard's was
   "the minus, why i deleted this keyboard" (search summary); FUTO's is the
   best regarded of the open ones but has an English-only decoder.

The rest, from reviews and trackers:

6. **Autocorrect that changes correct words** ("It keeps changing correctly
   spelled words into something else"): 26% of 1-3 star reviews across five
   big keyboards in one analysis; then lag and dropped keystrokes 21%,
   privacy fears 18%, ads and upsell 16%, updates that remove features 12%
   ([unstar.app, 2026](https://unstar.app/blog/gboard-swiftkey-grammarly-fleksy-typewise-keyboard-apps-ranked-2026);
   the number of reviews is not stated, so treat the figures as rough).
7. **SwiftKey**: asked to sign in to a Microsoft account early; "a sense
   that development has slowed" (same analysis; Digital Trends per a search
   summary).
8. **Multilingual typing files a word under the wrong language** (HeliBoard
   wiki).
9. **Learned data cannot be seen.** It is a binary file or a company's
   server; the person cannot read what the keyboard believes about them,
   fix one entry in bulk, or merge two phones. Backups are a manual export
   (HeliBoard, FUTO). Nothing syncs without a company account.
10. **Open keyboards and Japanese**: until 2025 there was almost nothing;
    the choices are a Japanese-only keyboard (Sumire), a non-open one
    (FUTO), or an old converter (Anthy in Fcitx5). People who type Latin
    languages and Japanese run two keyboards
    ([Lemmy thread](https://lemmy.world/post/36140391)).
11. **Setting up glide on HeliBoard**: finding a `.so` file on the internet
    and loading it; a greyed-out file picker; crashes on some systems
    ([discussion 1161](https://github.com/HeliBorg/HeliBoard/discussions/1161)).

Not found, said plainly: a measured, independent comparison of glide
accuracy between Gboard and any open engine, in English or French; and
specific complaints about Gboard's Japanese.

## 3. Recommendation

### 3.1 Baseline: HeliBoard, as an upstream with a thin layer of ours

The eumail / eubrowser model: HeliBoard's source beside this repo, not in
it; `eukeyboard/` holds scripts and our layer; its own
`eukeyboard/CLAUDE.md`. Why HeliBoard:

- GPL-3.0, the family's own licence: our layer, eu-look and the seam can be
  compiled into it with no licence question.
- No internet permission already, and it means to stay so.
- The best-maintained open Latin keyboard, with English + French typed
  together, emoji search, clipboard, one-handed mode: the ordinary things
  are done and are not ours to redo.
- Its learning already has the right verbs (learn, forget + blacklist,
  incognito, back up); what is wrong is the rule and the store, which is
  what our layer replaces.
- The one funded effort for an open glide library is being built for it, as
  a drop-in.

Why not the others: FUTO has the most finished product (open glide of its
own, Mozc Japanese) but under a licence that is not open source and forbids
removing its payment screen; FlorisBoard has no suggestions; AnySoftKeyboard
is the second choice; the rest are single-language or asleep.

### 3.2 Glide: an open engine, chosen by measurement

Never the Google blob: not shipped, not downloaded, and the "load a
library" door of HeliBoard closed in our build so the keyboard cannot run
closed code. Candidates, in the order they look most useful from the
documentation alone:

1. LeanType's open swipe plugin (already fits HeliBoard, GPL-3.0 app, has
   French). Unknown: what it is inside.
2. HeliBoard's NLnet library, when released (Apache-2.0 expected, drop-in).
   Unknown: when, and how good.
3. CleverKeys' CTC model and decoder (GPL-3.0, French bundled, ONNX
   Runtime to carry).
4. FUTO's swipe library + models, if their licences are what their page
   says. English decoder only.
5. AnySoftKeyboard's gesture code (Apache-2.0, classical, no model).

**Stage 0 measures them** on the desk, with no phone and no network: a small
JVM/native bench that replays public swipes (FUTO's MIT set of a million
English swipes; HeliBoard's CC BY-SA set, which is split by language and
should hold French) through each engine and reports top-1 and top-3
accuracy for English and French. The data sets are downloaded once by hand,
not by a script. Only then is a glide engine named. If none reaches a level
Jim accepts when he tries it, that is said, not hidden: the choice then is
to wait for the NLnet library, to train our own decoder on the public data
(real work, weeks, and a computer with a GPU), or to keep Gboard for
swiping until it is.

### 3.3 Japanese: Mozc inside the same keyboard

- **Engine: Mozc as `libmozc.so`** (BSD-3-Clause: may be compiled into a
  GPL-3.0 app with its notices kept; HeliBoard's maintainer says the same:
  "as long as we keep the copyright header"). It is the best open converter
  and the one whose behaviour is nearest what he knows from Gboard. Costs: a
  second native build (Bazel, the NDK), some megabytes of dictionary, and the
  session protocol between keyboard and engine to write. FUTO's integration
  shows it fits the LatinIME tree; **their code cannot be copied** (their
  licence), only the fact learned.
- **Fallback: Sumire's Kotlin engine** (MIT), no native build, the route the
  HeliBoard contributor is also taking. Lighter, likely weaker on long
  sentences (not measured).
- **Watch upstream**: if HeliBoard merges Japanese (issue 639), our layer
  takes theirs and adds only the store. We should not race them; we should
  offer what we build.
- **Layouts**: 12-key flick and romaji QWERTY, both, the person chooses.
  Which Jim uses is a question for him (§4).
- **A stopgap that costs nothing** exists and is his to take or leave:
  Sumire installed beside eukeyboard, switching with the globe key, until
  stage 4. Named here as a fact about what exists, not a recommendation of
  software.

### 3.4 What our layer adds first

1. **The learning store as plain files.** In the keyboard's own folder, one
   small set per language, readable in any editor:
   - `words.csv`: word, language, how it got there (`kept` by the person,
     `learned`, `imported`), times used, first and last use (dates as
     2026/12/21), a uid.
   - `pairs.csv`: which word followed which, with counts (next-word
     prediction and the context for glide).
   - `forgotten.csv`: words the person told it to forget, so no device
     relearns them.
   - Japanese: Mozc's user dictionary and history, exported to the same
     plain shape (reading, word, part of speech).
   Written with eu-common's safe write and CSV. HeliBoard's binary history
   dictionary becomes a cache rebuilt from these files, never the truth.
2. **eusync carries them** (eusync is the family carrier): a seam provider
   `com.eumeter.eukeyboard.family`, rows merged by uid, counts added,
   `kept` and `forgotten` winning over `learned`, the newer of the two when
   they disagree. A new phone has his words the first time it syncs. The
   keyboard itself never has the INTERNET permission. Alone, without
   eusync, the same files leave and arrive by "Save a copy" / "Bring in a
   copy" (basics alone, richer together).
3. **Keep, in one tap.** When a word is typed that no dictionary knows, the
   suggestion strip shows it with a small "Keep" beside it. One tap: it is
   in `words.csv` as `kept`, at once, for good, and is never autocorrected
   again. Names are the case this is for. The settings page for the
   dictionary stays as well, with search, and a field to add a word by
   hand.
4. **A typo is not learned on one use.** A word nobody kept is only a
   candidate: it is offered again if typed again, and becomes `learned`
   after it has been typed and left standing several times (the number is a
   setting; 3 to start). A word typed and then corrected or deleted counts
   against it. A candidate one letter away from a common dictionary word
   needs more evidence, not less. This is the rule Gboard and HeliBoard get
   wrong in opposite directions; ours is written down, tested with made-up
   typing, and visible in the file.
5. **Forget, in one act.** Long-press a suggestion, "Forget": removed
   everywhere, written to `forgotten.csv`, carried to the other devices.
   Undo for a few seconds, as elsewhere in the family.
6. **What it has learned is a page you can read**: the newest words first,
   each with Keep or Forget, the counts shown (the euweather rule: every
   claim with its figures).
7. **Family look**: dark by default, the family's tones for keys and strip,
   amber only where there is news (a new word offered to keep), settings in
   the family's components. HeliBoard's own theming stays available beside
   it.
8. **No internet, said and enforced**: no INTERNET permission in the
   manifest, a build check that fails if a merge from upstream ever adds
   one, the closed-library loader removed, dictionaries bundled or brought
   in as files (euinstaller, which has install power, may fetch language
   files; the keyboard never does).
9. **Bring in what he has**: Gboard can export its personal dictionary as a
   file from its settings (from memory, not re-checked today); eukeyboard
   reads it so his names arrive on day one.

### 3.5 What is hard

- **Glide accuracy** (§3.2). The largest risk, and the feature he uses most.
  Nothing read today proves an open engine matches Gboard, least of all in
  French. Glide must also use the learned store: a kept name must be
  swipeable at once, which depends on the engine accepting a changing word
  list (FUTO fixed exactly this bug in v0.1.29.1; the others are unknown).
- **Japanese** (§3.3): a native engine to build and carry, flick keys that
  HeliBoard does not have, composing text handled correctly in every app,
  and a dictionary that is smaller than Google's.
- **Keeping up with upstream** while replacing its learning: the layer must
  touch as few of HeliBoard's files as eumail's does of Thunderbird's.
  Upstream's 4.3 work is in the same files; some of ours may be offered to
  them instead of carried.
- **A keyboard sees everything typed, passwords included.** No learning in
  password and "no personalised learning" fields (Android flags both;
  HeliBoard honours them, to be confirmed in source), incognito kept, and a
  fresh adversarial reading of the layer before it is ever installed, as for
  eusafe.
- **The files are a diary of his vocabulary.** Plain files he owns are the
  point, but they sit in app-private storage, travel only by eusync, and
  whether eusafe's sealed backup should cover them is a question (§4).
- **It can only be judged on the phone**, by him, over days of real typing.
  No test on the desk says whether a keyboard feels right.

### 3.6 Staged plan

- **Stage 0, the desk (no phone, no build of the app):** read the licences
  left open here (FUTO swipe library and model licence in their repository;
  LeanType's plugin); read HeliBoard's learning code; build the glide bench
  and measure the engines in English and French; write the store's file
  format and merge rule as tests. Ends with a named glide engine or an
  honest "none yet".
- **Stage 1, the layer stands:** `eukeyboard/` with scripts, HeliBoard built
  with our id and name, no internet check, closed-library loader removed,
  family look. Typing by tap in English and French works as HeliBoard's
  does. A store page in euinstaller. A mark from candidate sheets, chosen by
  Jim.
- **Stage 2, the learning:** the plain-file store, Keep, the candidate rule,
  Forget, the "what it learned" page, bring in from a file. Tested on the
  JVM with made-up typing.
- **Stage 3, glide:** the engine from stage 0 wired in, reading the learned
  store, English and French together. Jim types on it for a week beside
  Gboard; his word decides whether it is good enough.
- **Stage 4, Japanese:** Mozc (or the fallback), flick and romaji layouts,
  its learned words in the same store.
- **Stage 5, carried:** the seam provider and eusync carrying the store;
  a second device receives it.
- **Later, only if asked:** a desktop face (the store read by the desktop's
  input method), voice, tablets.

Each stage is useful alone; nothing here was estimated in days because
stage 0 decides the size of stage 3.

## 4. What is Jim's to decide

One line each, with the recommendation.

1. **HeliBoard as the baseline, as an upstream + layer?** Recommended: yes.
2. **May the keyboard ship before its glide is as good as Gboard's**, with
   him keeping Gboard for swiping meanwhile? Recommended: build stages 1-2
   regardless, and let his week of typing at stage 3 decide; never the
   closed Google library, even as a stopgap.
3. **Japanese engine: Mozc (heavier, best) or Sumire's (lighter)?**
   Recommended: Mozc, falling back only if its build proves unreasonable.
4. **Which Japanese layout does he type on, 12-key flick or romaji
   QWERTY?** Both will exist; the answer decides which is built and polished
   first. No recommendation: it is his habit.
5. **Names from his contacts** (HeliBoard can read them; it needs the
   Contacts permission, off by default)? Recommended: not asked for; Keep
   and bringing in his Gboard dictionary cover names without a permission.
6. **How many uses before an unkept word is learned?** Recommended: 3,
   adjustable, with Keep for anything he wants at once.
7. **Should the learned-words files be inside eusafe's sealed backup, or
   plain in eusync's carried set?** Recommended: carried plain by eusync like
   the other apps' data, and offered to eusafe's backup as every app's is.
8. **If no open glide engine is good enough: train our own decoder on the
   public swipe data?** Recommended: decide after stage 0's figures, not
   before.
9. **Offer our learning changes to HeliBoard upstream?** Recommended: yes
   where they are general (the candidate rule, Keep); it shrinks what we
   carry.
10. **The mark**: chosen by him from candidate sheets, later; no work done.

## 5. What this document does not know

- No keyboard here was installed or typed on; every judgement of quality is
  other people's words.
- Glide accuracy of any open engine against Gboard, in English or French:
  no independent measurement exists that was found.
- What LeanType's swipe plugin is inside, and its licence.
- The exact licences of FUTO's swipe library and models (their site says
  GPL and "FUTO Model License"; the repository was not reached).
- Whether HeliBoard's Japanese work will be merged, and when its new glide
  library will be released.
- The years of several releases (GitHub's pages showed day and month only).
- HeliBoard's source was not read: "layerable" is a judgement from its
  documentation and from the forks that exist.
- Several complaint quotes came from search summaries of forum threads that
  were not themselves opened; they are marked so above.

## 6. Decided (Jim, 2026-12-21: "go ahead with all recs")

Each of §4's ten, as recommended, and what it means in the build.

1. **HeliBoard as the baseline, as an upstream + layer: yes.** Pinned at
   v4.2 (`eukeyboard/android/apply.py`). 4.3 was a beta on the day; the pin
   moves when it is released.
2. **It may ship before its swiping is as good as Gboard's**, and **never the
   closed Google library, even as a stopgap.** HeliBoard's loader for a
   person-supplied closed library is switched off and its setting removed.
   His week of typing decides whether the swiping is good enough.
3. **Japanese engine: Mozc**, falling back only if its build proves
   unreasonable. It did not: the engine is built (§10). The keyboard's side
   is not written.
4. **Japanese layouts:** Jim: "japanese keyboard i use both but neither that
   frequently." Both 12-key and romaji are to be offered; neither has to be
   perfect first, and Japanese comes after the rest works.
5. **Names from his contacts: not asked for.** The Contacts permission is
   taken out of the manifest and the two settings that needed it are gone.
   Keep covers names.
6. **Uses before an unkept word is learnt: 3**, adjustable from 1 to 10 in
   Your words.
7. **The learnt-words files are carried plain by eusync**, like the other
   apps' data, and offered to eusafe's backup as every app's is (the second
   half is not built: §9).
8. **Training our own swipe decoder: decide after the figures.** The figures
   so far are in §8; no training was done.
9. **Offer our learning changes to HeliBoard upstream: yes**, where general.
   Nothing has been offered yet; the candidates are the + on the strip and
   the candidate rule.
10. **The mark: chosen by him from a candidate sheet.** The sheet is
    `docs/marks/eukeyboard-candidates.png` (Q1 to Q6, in the family's grammar:
    tone, one icon, dots). **Q1 is chosen** (Jim, 2026-12-22: "q1 good yes").
    It is the mark that stood in until then, so no picture changed.

## 7. What is built (2026-12-21)

`eukeyboard/` is a layer app like eutube and eumail: HeliBoard's source lives
beside the repo, `apply.py` lays our layer over the pinned commit, `build.sh`
builds it in the family's one build queue. Its rules: `eukeyboard/CLAUDE.md`.

- **Its own app**: id `com.eumeter.eukeyboard`, name eukeyboard in every
  language's texts (162 strings renamed), installable beside a real HeliBoard.
  About says "Built on HeliBoard (GPL-3.0)" and keeps their licence.
- **No internet**: HeliBoard has none; `apply.py` stops if the manifest ever
  gains a network permission, and `android/tests/apk_test.py` reads the built
  APK and fails on any permission outside a short list, on Contacts, and on
  any native library it does not know. The permissions that remain: vibrate,
  start with the phone, read and write Android's personal dictionary (HeliBoard
  reads it; nothing of ours is written there, §9).
- **The family look**: a colour scheme "eumeter" (eu-look's tones, read when
  the layer is laid) is the default by day and by night, beside every scheme
  HeliBoard has; the settings pages are dark by default in the same tones.
  The + beside a new word is quiet, and amber only when that word has been
  typed before and is still unknown (§9). The welcome screens are in the same
  tones (they were HeliBoard's blue on pale blue until 2026-12-22).
- **Nothing leaves by Android's backup**: `allowBackup` is off (HeliBoard has
  it on), so the system copies neither the learnt words, the typing history
  nor the clipboard to an account's cloud or to a computer over a cable. The
  APK test fails a build where it is on.
- **English and French**: HeliBoard's own dictionaries for French, English
  (US) and English (UK) are in the APK (and fifteen other languages'); nothing
  is downloaded. Typing both without switching is HeliBoard's "multilingual
  typing", set per layout in Languages & Layouts. One rule of HeliBoard's is
  changed for it: a word typed exactly that one of the person's languages
  knows well is never corrected into the other language's nearest word ("the"
  had become "thé"; §12, question 5). To know: switching a second language on
  in the list switches the first off unless it is switched on too; both on
  one layout is the way to type them together.
- **Swiping**: §8.
- **The person's words**: §9.
- **In the family**: a row in CLAUDE.md, `EuApps.EUKEYBOARD`, eu-seam's
  package list (so eusync can see it), `install-phone.sh eukeyboard`, the
  release's list of layer apps, a store page.

What HeliBoard had that eukeyboard does not: loading a closed swipe library
from a file, names from contacts, and (since 2026-12-22) taking a dictionary
file handed in by another app. Everything else of theirs is there,
including their own personal-dictionary pages and their learnt-words backup.

## 8. Swiping: what it rests on, and how good it is

**What it is.** HeliBoard has no swipe engine of its own: it hands a swipe to
Google's closed library if the person has put that file on the phone. Here a
swipe goes to **OpenSwipe** (github.com/itsdestin/openswipe, MIT, by Destin
Moss), in the form LeanBitLab keeps it in their swipe plugin
(LeanBitLab/LeanType-Swipe-Plugin, MIT; the open question of §5, "what
LeanType's swipe plugin is inside", is answered: it is this engine and its
model, both MIT). About 1,100 lines of C++ with no dependencies, compiled
from source into `libeuswipe.so` beside HeliBoard's own library. It matches
the shape of the stroke against the shape each word would make on the layout
in use, weighted by how common the word is.

**What it reads.** Per layout and language, the engine is given every word of
the bundled dictionary with its frequency (about 159,000 for English, 190,000
for French; read once and kept as a list), **and the person's kept and learnt
words**, so a name kept with the + can be swiped from the next keyboard shown.
It is made in the background; the first swipes after a fresh install are
answered by nothing until it is ready (a few seconds, not measured on a phone).

**The model: in the build since 2026-12-22.** OpenSwipe also has a small
trained model (MIT, trained on FUTO's MIT set of real swipes; English, French,
German, Spanish): with it the engine reads the stroke through the model and
checks the result against the shape; without it, or for a language the model
was not trained on, it matches by shape alone. Jim said yes to fetching it
(2026-12-22, "All recommendations good"), and it was fetched once, on the
computer, by `eukeyboard/fetch.sh --model`, with curl's plain name and nothing
of the person or the project in the request:

- from `huggingface.co/youcoded/swipe-typing`, revision `c12f9e04`, the file
  `swipe-model.bin`;
- 2,115,260 bytes, SHA-256
  `941272a7017229a73e07d1c0bd766757e739174db3a42fb622c26256b8c46110`, the
  very figure the engine's own README names. `fetch.sh` keeps nothing whose
  sum differs, `apply.py` lays nothing whose sum differs, and `apk_test.py`
  reads the file out of the built APK and checks it a third time;
- it lies beside the repo (`~/Documents/GitHub/eukeyboard-swipe-model/`), not
  in git, and goes into the APK as `assets/euswipe/swipe-model.bin` with the
  licence of its training data beside it. The keyboard copies it once into
  its own storage (the engine reads a file) and says "with the model" at the
  foot of Your words. **Nothing on the phone ever fetches it**: there is no
  internet permission, and the APK test says so of this very build.

A build signed for other people (`build.sh --release`) now stops without the
model; a plain build still builds without it and says "shape alone".

**Tried on the desk with the model** (`eukeyboard/android/tests/swipe_desk.sh`,
seconds, no phone): the engine is compiled from its pin with the computer's
own compiler and used exactly as the keyboard uses it. It reads the model, on
QWERTY and on AZERTY. 294 common English words among 64,000, made-up strokes
(straight lines between key centres with a seeded wobble of 0.15 / 0.30 /
0.45 of a key): first guess right by shape alone 96% / 95% / 95%, with the
model 96% / 94% / 89%; in the first three, 100% either way (99% with the
model on AZERTY). **So on straight made-up lines the model does not help and
at a large wobble it is a little worse; that is what one would expect of a
model trained on real fingers, and it says nothing about a real thumb.** The
figures that speak of real swipes are its makers', below. The figures under
"Ours" below were made before the model was fetched and are shape alone.

**Figures.** Two kinds, neither of them his thumb:

- *Other people's, on real swipes* (the engine's own README, not re-run
  here): English with the model, 91.5% first guess (FUTO's own engine on the
  same data: 93.3%); French, 68.2% on HeliBoard's set of real French swipes.
  No measurement against Gboard exists.
- *Ours, on made-up swipes* (a desk bench, 1,500 words each, drawn by
  frequency, the ideal path with random wobble; this is a ceiling, real
  fingers are worse): English QWERTY, shape alone, first guess 88% / 85% /
  81% at a wobble of 0.15 / 0.30 / 0.45 of a key, in the first three 98% /
  97% / 95%, 1.4 to 2.1 ms a swipe on this computer. French AZERTY at 0.30:
  79% first, 95% in three. English and French lists together on QWERTY:
  English words 81% first, French words 76% first.

**What that means.** Most misses in the bench are words that share a stroke
(to and too, a word and its accented twin): shape cannot tell them apart, the
sentence can. **Since 2026-12-22 the sentence has a say** (`EuSwipeOrder`,
7 JVM tests): at each swipe HeliBoard's own dictionaries, the language's and
the person's history, are asked what they expect after the words before, and
a swiped candidate they expect is moved up. Kept small on purpose: only
candidates within 3 nats of the best path can be moved, by at most 1.5, so
the sentence breaks ties and never brings in a word the finger did not draw.
Those two numbers are a first setting, not measured on real swipes. The same
day's emulator run showed the limit of shape without it: "être" swiped along
its ideal path gave "été" (the path passes the same keys). Stage 0's fair comparison of
several engines on public data was not done: one engine was taken because it
is the only one found that is open, small, alive and already has French.
Honest summary: **it swipes; it is not shown to be as good as Gboard, and
French is the weak side.**

## 9. The person's words

**The files.** `files/carry/words/<device>.jsonl` in the keyboard's private
storage: the family's carrier form (eu-common `CarryJournal`), one file per
device, written only by that device, one line per change:

    {"uid":"|Anneliese","at":1798000000000,"by":"a1b2c3d4","data":{"word":"Anneliese","lang":"","how":"kept","uses":4,"first":"2026/12/21","last":"2026/12/24"}}

`how` is `kept` (the person said so), `learned`, `candidate` (seen, not yet
believed) or `forgotten`. A device's name is eight random hex figures. This is
one journal instead of §3.4's three CSV files: the carrier's form is what
eusync already carries without conflicts, and "forgotten" is a state of the
same word, not a second list.

**The rule** (`WordStore`, pure Kotlin, 26 JVM tests with made-up words):

- A word no dictionary knows, typed and left standing, is a candidate. At the
  third time (the setting) it is learnt: offered, swipeable, no longer
  corrected.
- Deleting or correcting it afterwards counts against it; a candidate at
  nothing leaves no line.
- **Keep** and **Forget** are the person's word about the WORD, whatever the
  language it was typed in: each is one line under no language, and the newest
  of them decides. Kept: that line alone stands. Forgotten: not offered, and
  not relearnt by any device that reads the line; typing it again afterwards
  starts it again from nothing. A word is never listed as kept and forgotten
  at once (it was, on the emulator, 2026-12-22: the lines of one word under
  two languages were read apart).
- **Undo** of a Keep or a Forget puts the word back as it was (kept, learnt, seen, forgotten, or not there at all): §24.
- Several devices' files read together: what a person decided beats what a
  keyboard observed; the newer decision wins; counts take the largest, never
  the sum, so reading a file twice changes nothing.
- A word the keyboard capitalised by itself counts only toward a word already
  seen, never starts one.
- What is not a word is never counted: anything with a digit in it (a code, a
  number plate), anything but letters, marks, an apostrophe, a hyphen or a
  full stop inside.
- What was only seen once or twice and never again is let go after 90 days,
  when the file is next written down.

**In the keyboard.**

- *One clear strip, one +*: when the word being typed is unknown, there is one
  + beside it and the word is shown once. If HeliBoard is about to correct
  the word it already shows the typed word at the start of the strip, and the
  + sits on that; otherwise the strip begins with a small button of ours, the
  + and the word. Press: kept, and put in the text as typed. **The + is quiet
  (the key text's colour, dimmed) on a word seen for the first time, and
  amber only when this word has been typed before and is still unknown**: an
  unknown word is usually a slip, and amber is for news; "you keep typing
  this and I still do not know it" is news. In an incognito or password field
  there is no +.
- *Forget, and Undo*: HeliBoard's long-press on a suggestion and its bin, which
  now also writes `forgotten` for a word of the person's. For eight seconds
  the strip then begins with "Undo: word"; pressing it puts the word back as
  it was and takes it off HeliBoard's block list.
- *Settings › Your words*: kept, learnt, seen and forgotten, newest first in
  each, with the count, the language and the last day; Keep and Forget on
  each; one field that searches and adds by hand; the learn-after number; the
  Carry with eusync switch; the file this phone writes; what the swipe engine
  has.
- *Save a copy / Bring in a copy* (for use without eusync): one plain text
  file through the system's own file chooser, no permission. A copy holds
  every device's lines as they stand. Bringing one in puts each device's
  lines into that device's file here, under the same checks as a carried
  file; where both speak of a word the newer stands; a file with nothing the
  store would believe is refused in words.
- *The engine's copy*: a kept or learnt word reaches HeliBoard's typing engine
  through a dictionary of HeliBoard's own kind held INSIDE the app
  (`EuWordsDictionary`, one per language typed, made again when the files
  change). The first version wrote the words into Android's shared personal
  dictionary instead: every other keyboard and spell checker enabled on the
  phone can read that list, the system backs it up, and it stays after an
  uninstall. Nothing of ours is written there now.
- *HeliBoard's own backup and restore* (Advanced): its backup file now holds
  the words files too, and its restore, which empties the folder first, folds
  what stood here into what came back, so words are never lost by it.
- *Not learnt*: password fields, incognito, personalised suggestions off. The
  hooks sit inside HeliBoard's own learning, which is not reached then; the
  one hook that was reached there (a word taken back) is now closed too.
  Watched on the emulator: three typings in a real password field and three
  under forced incognito left no line.

**The door** (`EuKeyboardFamilyProvider`, authority
`com.eumeter.eukeyboard.family`, the family's signature permission): `hello`,
and eu-seam's four carry methods over `files/carry/`, answered only to eusync
and only while Carry with eusync is on (off to start). Only
`words/<name>.jsonl` can be written or deleted through it, and never this
device's own file. After a write the keyboard reads the folder again and
gives the engine what now stands.

**Brief for eusync** (nothing in eusync was changed; another helper was in
it):

1. eukeyboard is in `EuApps.ALL` and in eu-seam's `<queries>`, and answers
   `hello` with the four carry methods when its switch is on. If
   `SeamCarry.suite` already carries every app of `EuApps.ALL` that offers
   `carryList`, **nothing is needed** but a build of eusync that has this
   eu-common. That is to be confirmed by reading `SeamCarry.kt`, then on two
   devices.
2. The folder is `words/<device>.jsonl`, files of at most 512 KB (the
   keyboard rewrites its own down to one line per word past 192 KB). eusync
   must never write a device's own file back to it: the door refuses, and
   answers absent, which eusync should read as "not mine to write", not as a
   failure of the pass.
3. On the computer there is no eukeyboard: the folder is only carried through.
4. Not built: eusafe's sealed backup of this folder. It is not a
   declaration: the family's backup is a stream the app's door gives to
   eusafe and takes back (eu-seam `EuBackup`), and eukeyboard's door is a
   small one of its own that answers eusync alone. Offering it means a second
   caller at the door, a writer of the tar and a staged restore. Until then:
   Save a copy, and HeliBoard's own backup.
5. A device's file may now also be named `<device>.conflict-copy.jsonl`
   (lines of this device's older self, brought in from a copy).

**Not built of §3.4**: `pairs.csv` (which word follows which stays in
HeliBoard's own binary history, on the device only); "one
letter from a common word needs more evidence"; bringing in Gboard's exported
dictionary; HeliBoard's history as a cache rebuilt from our files (it is still
its own, beside ours).

## 10. Japanese: built, by Mozc, in both of Jim's ways of typing

Jim, 2026-12-22: Japanese by Mozc is decided; he uses both romaji on QWERTY
and the 12-key flick, neither often. The same day he said yes to downloading
Mozc's build tools and to building Japanese ("All recommendations good",
"Undone stuff should be done"). **Where it stands: Japanese is in the app.
Two keyboards are offered in Languages & Layouts, "Japanese (rōmaji)" and
"Japanese (12 keys)"; both type through Mozc, inside the keyboard, with the
text being composed underlined in the field and Mozc's candidates on the row
above the keys. Both typed correctly on the emulator (§10.3). Neither has
been tried on a real phone, and the phone's kinds of the engine (arm64-v8a,
armeabi-v7a) have never run anywhere: the emulator runs the x86_64 kind of
the same source.** The first half of this section is how the engine was
fetched and built; "As built in the keyboard" is the second half.

**What was fetched, once, on the computer** (2026-12-22; nothing of it is in
git, all of it beside the repo, by `eukeyboard/fetch.sh --mozc` and then by
the build itself):

| What | From | How it is checked | Where |
|---|---|---|---|
| Mozc's source, commit `09af99ec` (2026-12-21) | github.com/google/mozc, by git | the commit is the pin (`MOZC_PIN` in `apply.py`); the build stops if the tree has changes of its own | `~/Documents/GitHub/eukeyboard-mozc/` |
| bazelisk v1.31.0, one program, 7.8 MB | github.com/bazelbuild/bazelisk, its release page | SHA-256 `37c6c243a5a0d2cb6a16a74012c108c47ae9eb5c0455251881e66e7f393a4ce1`, pinned in `fetch.sh`; the figure is what arrived that day, fetched twice (by the "latest" address and by the v1.31.0 address) with the same result, not compared with a figure its makers publish | `~/Documents/GitHub/eukeyboard-mozc-tools/bazelisk` |
| Android NDK r30, about 700 MB | dl.google.com, by Mozc's own `build_tools/update_deps.py` | the SHA-256 Mozc pins for it (`753611f4…`), by that script | `eukeyboard-mozc/src/third_party/ndk` |
| Bazel 9.0.2 | releases.bazel.build, by bazelisk (Mozc's `.bazeliskrc` names the version) | bazelisk's own | `eukeyboard-mozc-tools/bazelisk-home` |
| The libraries Mozc is built from (abseil, protobuf and the others in its `MODULE.bazel`), a usage dictionary and Japan Post's postcode lists | their makers' addresses, by Bazel as it builds | the sums Mozc's `MODULE.bazel` and Bazel's registry hold | `eukeyboard-mozc-tools/bazel` |

Together about 5 GB beside the repo (the Mozc tree with the NDK 3.1 GB, the
tools and Bazel's output 1.9 GB), all of it disposable and fetched again by
the two scripts. Each request was the tool's own plain one; nothing of the
person or the project was sent.

**What was built.** `eukeyboard/android/mozc-build.sh` (in the family's one
build queue, through `scripts/eu-run --heavy`, which ends Bazel's server with
it) runs Mozc's own build as Mozc documents it
(`bazelisk build package --config oss_android --config release_build`) and
its data target, untouched: 3,351 steps, 14 and a half minutes on this
computer at four jobs. It leaves, in `~/Documents/GitHub/eukeyboard-mozc-out/`:

- `libs/<kind>/libmozc.so` for arm64-v8a (12.4 MB), armeabi-v7a (12.1 MB),
  x86 (13.3 MB) and x86_64 (14.0 MB), built by NDK r30 for 16 KB pages;
- `mozc.data`, 18.9 MB: Mozc's open dictionary and its rules in one file,
  which the engine is given by its path;
- `licences/`: Mozc's licence, its dictionary's notices, and Mozc's list of
  the libraries built into it with theirs;
- `PIN`, the commit it was built from.

**What it costs the app** (measured): the plain build, with all four
processor kinds for the emulator, is 45.5 MB (25.0 before Japanese). The
release build carries the two kinds phones use, arm64-v8a and armeabi-v7a,
and is 41.5 MB. On the phone Japanese takes about 24 MB more than the download: the engine
is about 5 MB for a phone's kind once Gradle has taken its debugging names
out, and the dictionary (18.9 MB), which Mozc reads from a file, is copied
once out of the APK into the keyboard's own storage, the first time a
Japanese keyboard is shown. A person who never switches
Japanese on pays the download and nothing else: the engine is not loaded and
the dictionary is not copied.

**What Mozc gives today** (its `docs/build_mozc_for_android.md` and
`src/android/jni/`):

- Google builds only the engine for Android now, as `libmozc.so`
  (`bazelisk build package --config oss_android --config release_build`).
  The Android keyboard that used to sit on it was removed from the tree
  ("Client code for Android apk is deprecated", last at their commit
  `afb03dd`). So the engine is theirs; the keyboard side is ours to write.
- The engine's door is three calls (`mozcjni.cc`): `onPostLoad(profile
  folder, data file)`, `evalCommand(bytes) -> bytes`, `getDataVersion()`,
  registered on a Java class named
  `com.google.android.apps.inputmethod.libs.mozc.session.MozcJni`. Every key,
  every candidate chosen, every conversion goes through `evalCommand` as one
  message of Mozc's protocol (`src/protocol/commands.proto`) and comes back
  as one: the composing text with its segments, the candidates, the result.
- Both of Jim's input ways are tables Mozc already has
  (`src/data/preedit/`): `romanji-hiragana.tsv`, `qwerty_mobile-hiragana.tsv`
  for romaji on QWERTY; `12keys-hiragana.tsv`, `flick-hiragana.tsv`,
  `toggle_flick-hiragana.tsv` for the 12 keys. The composing is Mozc's, not
  ours: the keyboard sends keys and draws what comes back.
- Offline: yes, entirely; the dictionary is built into the data file.
- **Licence**: Mozc is BSD-3-Clause (Google). Its open dictionary is not
  Google Japanese Input's: the vocabulary is IPAdic's (NAIST's own permissive
  licence, to be reproduced with any copy) with the Okinawa dictionary and
  Google's additions (`src/data/dictionary_oss/README.txt`). All are
  compatible with a GPL-3.0 app; each notice must travel in the APK, as the
  swipe engine's does.

**Tried on the desk** (`eukeyboard/android/tests/mozc_desk.sh`, after
`mozc-build.sh --host` has also built Mozc's own session tool for this
computer; no phone, no network). The tool holds the same engine and the same
open dictionary and is asked, in Mozc's own scenario language, what a phone
would ask (the "mobile request", the phone's input tables). Two scenarios of
ours, made-up sentences, `tests/mozc/*.txt`:

- *Romaji on QWERTY* (11 expectations, all met): "nihongo" composes
  にほんご, offers 日本語, and choosing it puts 日本語 in the text;
  "kyouhaiitenkidesu" composes きょうはいいてんきです and offers
  今日はいい天気です first (今日は良い天気です second); the double consonant, the
  long n and "konpyu-ta-" (コンピューター offered); a letter taken back.
- *The 12 keys* (6 expectations, all met): by flick, the five strokes of
  にほんご with the voicing key, 日本語 offered and chosen; by repeated presses,
  2 five times is こ; a press and flicks together, ありがとう.
- The runner fails when an expectation is wrong (tried with 日本人 for 日本語).
- The second build of Mozc, for the computer's tool, took under five minutes
  after the first; it left the Android files byte for byte the same.

What the desk shows: this commit and this dictionary convert, in both of
Jim's ways of typing. The Android library itself is shown by the emulator
(§10.3).

### 10.1 As built in the keyboard

Everything is in the layer (`eukeyboard/android/layer/…/japanese/` and named
edits in `apply.py`); HeliBoard's tree is not touched outside it.

- **In the APK** (`apply.py`, from `eukeyboard-mozc-out`, refused unless its
  `PIN` is the pinned commit): `lib/<kind>/libmozc.so`, `assets/mozc/mozc.data`,
  and Mozc's licence, its dictionary's notices and the list of what Mozc is
  built on, as text. Release builds get the two phone kinds and stop if Mozc
  is not built; other builds get all four, or none (and say NO MOZC) when
  Mozc is not beside the repo. `apk_test.py` holds this: Mozc whole or
  absent, never half; a release with exactly the two kinds.
- **Without Mozc, or where Mozc cannot start** (a build without it, a phone
  kind it was not built for, a failure to load): the Japanese keyboards type
  their letters or kana as they are and the rest of the keyboard works. The
  page Your words says which it is.
- **The client** (`MozcJni.java` on the class name Mozc's library registers
  on, `MozcWire.kt`, `MozcMessages.kt`): Mozc's messages are written and read
  by a small reader of our own, under 300 lines, instead of a generated
  protobuf library; only the fields used are known, the numbers are those of
  Mozc's `commands.proto` at the pin, and the JVM tests hold them against
  bytes made by Mozc's own tools. One session per text field, ended with it.
  Mozc is made on its own thread the first time a Japanese keyboard is
  shown; a key pressed before it stands waits for it, briefly.
- **The phone's settings of Mozc**, set once in its profile: the mobile
  keymap (without it Mozc on Android takes the desktop's), no selection
  shortcuts, usage statistics off (Mozc has no network code in this build;
  the switch is set off all the same).
- **Rōmaji**: HeliBoard's QWERTY. Letters, and `- , . ! ?`, go to Mozc with
  its `qwerty_mobile-hiragana` table; a digit or a sign from the symbols page
  goes to Mozc while something is being composed (so だい２かい can become
  第２回) and is written as it is otherwise. Swipe typing is off on it.
- **12 keys**: a layout of ours (`japanese_12.json`, with its own side
  columns: emoji, left, language, ?123 on the left; delete, right, space,
  enter on the right), Mozc's `toggle_flick-hiragana` table. A press writes
  the key's first kana, repeated presses go through its row (か five times is
  こ; a second's pause starts a new kana), a flick left, up, right or down
  writes the second to fifth, the ゛゜小 key turns the last kana (こ to ご).
  **While a finger is down on one of the 12, its five kana are drawn around
  it** (`FlickGuide.kt`): the key's own in the middle, the other four on the
  side the finger must go for each, the one the finger's place stands for
  marked (bold, on a quiet ground; not amber, it is not news). It is drawn
  on HeliBoard's own layer for swipe trails, so the kana above the top row
  lie over the row of candidates. HeliBoard's picture of the pressed key and
  its popup of other letters are not shown for these keys: holding a key and
  letting go writes the key's own kana, holding and then sliding writes the
  kana slid to.
- **Composing and candidates**: the text being composed is underlined in the
  field, the part being converted marked; Mozc's candidates (up to 60) are a
  row of our own in place of HeliBoard's suggestions, scrolled sideways, the
  chosen one marked. Space converts and steps through the candidates, a
  press on a candidate takes it, enter commits, delete takes a kana back,
  the arrows move inside the composition. **While converting, two buttons
  stand before the candidates, ‹ and ›: they make the part being converted
  one kana shorter or longer** (Mozc's own segment-width commands, Shift
  with left and right in its mobile keymap), and the candidates follow. A
  press on a candidate takes that part and goes on to the next, so a long
  sentence is chosen part by part; enter takes all that is left as it
  stands. Space with nothing composed writes
  a full-width space, as Japanese keyboards do. Moving to another field or
  another keyboard commits what was being composed as it stands.
- **Where it is off**: a password field never reaches Mozc; with the 12 keys
  chosen, a password field gets a letters keyboard. On the rōmaji keyboard an
  e-mail or web-address field takes its letters as they are.
- **Incognito**: where HeliBoard learns nothing (its "Force incognito mode",
  or a field that asks not to be learnt from, as a browser's private tab
  does), every request to Mozc carries Mozc's own incognito mark: it neither
  learns from what is chosen nor uses what it learnt before.
- **What Mozc learns** (which candidate was chosen for which reading, and
  what it predicts from that) is kept in Mozc's own files in
  `no_backup/mozc/profile`, inside the keyboard's private storage: no other
  app can read it, no backup takes it (the app allows none), and the app has
  no internet permission. Those files are Mozc's own binary kind, written
  for one copy of Mozc, with no way to merge two phones' histories: they
  are never put through the family door and are in no "Save a copy". **What
  travels is a journal of ours of the choices themselves** (§10.4). What
  can be done with it is on the page Your words, under "Japanese": **Forget
  what Japanese has learnt** (asked first), which clears Mozc's history and
  predictions and leaves its dictionary.
- **Licences**: About, "Licences of the parts", a page of ours: the swipe
  engine's, the swipe model's data notice, Mozc's, its dictionary's
  (IPAdic's with the others), and what Mozc itself is built on. Each opens
  in place and can be selected and copied.

### 10.2 Known limits

- The rōmaji keyboard has no arrow keys: the part being converted is
  changed by taking a candidate (which goes on to the next part) or with ‹
  and ›; one cannot step back to a part already taken.
- What travels of Japanese is the choices (§10.4), not Mozc's whole memory.
- No half-width katakana, no kana-direct typing on a JIS layout, no
  handwriting; romaji typing does not offer English words.
- Mozc's own user dictionary (words the person adds by hand with a reading)
  has no page. The person's kept words are not given to Mozc.
- An x86 or x86_64 device gets no Mozc in a release build: its Japanese
  keyboards type kana and letters as they are.

### 10.3 Typed on the emulator (2026-12-22)

Pixel 8 image (x86_64, Android 17), a throw-away copy through
`scripts/eu-run`, airplane mode, made-up text, ended afterwards. Typed by
taps and strokes at the keys' places into the field of Your words; read back
from the field itself.

| Keyboard | Typed | Came out |
|---|---|---|
| rōmaji | `nihongo` | にほんご underlined; row: 日本語, ニホンゴ, 日本語と英語, … |
| rōmaji | Space, enter | 日本語 |
| rōmaji | `kyouhaiitenkidesu.` | きょうはいいてんきです。 row: 今日はいい天気です。 first, 今日は良い天気です。 second |
| rōmaji | Space, enter | 今日はいい天気です。 |
| rōmaji | `konpyuta`, delete twice, enter | こんぴゅた, then こんぴ |
| rōmaji | `konpyu`, Space | コンピュ |
| rōmaji | `gakkou`, Space, enter | 学校 |
| rōmaji | `dai`, the symbols page, `2`, back, `kai`, Space | だい２かい, then 第２回 |
| rōmaji | `sou`, then `!` `?` from the symbols page | そう！？ |
| rōmaji | `7` `@` from the symbols page with nothing composed | 7@ |
| rōmaji | Space with nothing composed | a full-width space |
| rōmaji | delete after a commit, three times | the last three characters gone |
| rōmaji | `neko`, then the 12 keys chosen from the language list | ねこ left in the text as it stood |
| 12 keys | a press on あ | あ underlined; row: ある, あ, ぁ, あり, 亜, ア, あの |
| 12 keys | flicks: な left, は down, わ up, か down; then ゛゜小 | にほんこ, then にほんご; row: 日本語, ニホンゴ, … |
| 12 keys | a press on 日本語 in the row | 日本語 |
| 12 keys | か five times; a pause; か; あ; →; あ | こ; こか; こかああ |
| 12 keys | Space; Space again; enter | 固化ああ; コカああ (コカ marked in the row); committed |
| 12 keys | あ, ら flicked left, か, ゛゜小, た flicked down, あ flicked up | ありがとう |
| 12 keys | さ, か flicked up, ら, Space | さくら, then 桜 |
| 12 keys | た flicked right, ゛゜小, さ flicked up, 、 flicked left, enter | です。 after 桜, which was committed by the next key |
| 12 keys | か, さ, a pause, か; ← twice; delete; enter | かさか; then さか (the first か taken from inside) |
| 12 keys | ?123, then ABC | the symbols page and back, nothing typed |
| English (US) | `hello world`, between the two Japanese keyboards | hello world, with HeliBoard's own suggestions |
| 12 keys | delete eleven times, back through `hello world` | the eleven characters gone; nothing added to Your words |
| rōmaji, at once after the keyboard's process was started afresh | `neko`, Space, enter | 猫 (the first key waited for Mozc) |

Learning and its limits, on the same emulator:

- **It learns.** こか converted gives 固化 first. After コカ was chosen once,
  こか gave コカ first.
- **Forget works.** Your words, "Forget what Japanese has learnt", Forget:
  "Forgotten"; こか gave 固化 first again.
- **Incognito learns nothing and uses nothing.** With HeliBoard's "Force
  incognito mode" on (its mark shows on the row): こか, Space twice, enter
  committed コカ; こか again gave 固化 first; with incognito off again, こか
  still gave 固化 first.
- **A password field.** Android's "Set a password" screen, with the 12 keys
  as the chosen keyboard: the five letters n, i, h, o, n tapped at a letters
  keyboard's places gave five characters, and Android accepted `nihon`
  typed from the computer as the same password. So a letters keyboard was
  shown and the letters went in as they are. (That screen cannot be
  pictured; the lock was removed afterwards.)
- **Switching Japanese on** in Languages & Layouts no longer brings
  HeliBoard's "no dictionary, download one" question.
- **Licences of the parts** opens from About; Mozc's licence and its
  dictionary's were opened and read on the screen.
- The log held no crash of the keyboard.

**The fifth round, on the same kind of emulator**, a debug build (so that the
keyboard's own files could be read and a made-up file placed with `run-as`),
airplane mode, made-up text:

| Where | Typed | Came out |
|---|---|---|
| 12 keys, a new contact's name field (Google Contacts) | な held | に ぬ ね の drawn left, above, right and below な, な marked; nothing else over them |
| the same | the finger slid right, then lifted | ね marked while held; ね written |
| the same | あ held (top row) | う drawn over the row of candidates, い and え beside, お below |
| the same | わ held for more than a second, let go | わ (before this round: を) |
| the same | わ held, then slid up; held, then slid left | ん; を |
| 12 keys | こか, Space; ‹; › | 固化; 娘化 (the part is こ, then か); 固化 again |
| rōmaji | `watasihakinoutomodatitoeigawomimasita`, Space | 私は機能友達と映画を見ました, 私は marked, its candidates in the row |
| rōmaji | 私は pressed in the row | 私は taken; 機能 marked; row: 機能, 昨日, … |
| rōmaji | 昨日 pressed | 友達と marked |
| rōmaji | ‹ | 友達 marked alone, と left to the next part; row: 友達, 友だち, ともだち |
| rōmaji | 友だち pressed; enter | 私は昨日友だちと映画を見ました |
| rōmaji, Chrome's address bar | `neko` | neko, as letters (a web-address field, by §10.1) |
| 12 keys, Chrome's address bar | な flicked right, か flicked down; 猫 pressed | ねこ underlined, row: 猫, ねこ, ネコ, …; 猫 |
| 12 keys, the address bar of a Chrome incognito tab, carrying on | たな, Space, Space, enter | 棚, タナ, タナ taken; no line written to the journal; たな afterwards still gave 棚 first |
| 12 keys, a draft in Google Messages to a made-up number (never sent) | さ, か flicked up, ら, Space, enter | さくら, 桜, 桜 in the draft |
| 12 keys, after the app was updated in place (`install -r` of a newer build over the one typed on) | こか, Space | コカ first: what was learnt before the update is kept; the keyboard was still the chosen one, the 12 keys still the layout, and the dictionary had been copied afresh |
| 12 keys | コカ taken in one field, the other field touched, こか, Space there | コカ first (see below: before this round, leaving a field undid the last choice) |
| 12 keys | ねこたな, Space; →; ← | 猫棚 with 猫 marked and its candidates; 棚 marked with its own (棚, タナ, 田名, …); 猫 again |

What Japanese learns, carried (§10.4), on the same emulator, "Carry with
eusync" on, this phone being `2a3f48f3`:

- **A choice is one line.** コカ taken for こか wrote
  `{"uid":"a82a3aaeb481622a9e58","at":…,"by":"2a3f48f3","data":{"k":"こか","v":"コカ"}}`
  into `files/carry/japanese/2a3f48f3.jsonl`; 猫 for ねこ a second line.
  Nothing was written in the incognito tab (above), and nothing with
  "Carry with eusync" off (箸 taken for はし: the file did not grow).
- **Another device's choices are given to Mozc here.** A made-up file of a
  device `b7c1d2e3` was placed where the door writes: こか → 個か (dated
  after this phone's コカ), たな → タナ, はし → 端, a word no dictionary has
  (ぐろーぷ → グロープX), a line whose uid is not its reading's, a line dated
  ten days ahead, and a line that is not a line. Before: こか gave コカ, たな
  gave 棚, はし gave 橋 first. After the keyboard was started again: **こか
  gave 個か, たな gave タナ, はし gave 端 first**; ねこ still 猫. The word
  without a dictionary entry was passed over and marked as tried; the three
  bad lines were not believed.
- **Another device forgets.** A `gone` line for たな was added to the made-up
  file. After a restart: たな gave 棚 first again; こか 個か, はし 端 and ねこ
  猫 still first (given again after Mozc here was cleared); きのう, which had
  been taught 昨日 by hand before carrying was switched on and so stood in
  no journal, gave 機能 first again. That last is the price, said in §10.4.
- **Forget here.** "Forget what Japanese has learnt": this phone's file
  became four `gone` lines (one for each choice standing, the other
  device's included), the count on the page went, こか gave 固化 first.
- The page Your words said "Mozc, dictionary 24.11.oss" and how many
  choices are noted.
- **The space key of the 12 keys.** The fourth round wrote that its label
  was wider than the key. Measured on the screen's picture: the key's
  column is 216 dots wide, the bar drawn in it 205, the label 日本語 135,
  inside both. Nothing was changed; the line is taken out of §10.2.

Found by this typing and mended: the five kana were drawn three times, once
for each keyboard view HeliBoard keeps (the keys, the emoji, the clipboard),
one of them at the top of the screen, and HeliBoard's own picture of the
pressed key lay over the kana above; holding わ wrote を (HeliBoard's popup
took the release); the count read "1 choices"; and, found on the desk
before any of it, **leaving a field undid the last choice Mozc had learnt**
(the keyboard sent Mozc's REVERT when a field was left, which with nothing
being composed takes back the last conversion's learning: it is now sent
only when something is being composed).

Found by the fourth round's typing and mended before it was called done: the ?123 key of
the 12 keys sat where a digit is on the symbols page, so one press typed a
"2" (it is now bottom-left, under ABC); the line in Your words that says
whether Mozc is running did not follow it; switching from English left
English suggestions on the row until the first kana; and deleting back
through "hello world" with a Japanese keyboard put "hell", "hel", "he",
"worl", "wor" and "wo" among the seen words, as Japanese (HeliBoard notes
the word under the caret at each key to learn it when the caret leaves, and
counts on having taken that word up to compose, which it does not do while
Mozc composes). Each was typed again after its mending.

### 10.4 What Japanese learns, carried (2026-12-22)

Jim asked for it "only if you can make it solid". Mozc's own history files
are not the thing to carry: they are a binary kind of Mozc's, obfuscated
with a key made on each phone, with no rule for joining two. So nothing of
Mozc's is read, written or merged. **What travels is what the person did**:
a plain journal of choices, and each phone's Mozc is then given the same
choices the way a thumb gives them.

- **The journal** (`JapaneseJournal.kt`, plain Kotlin, tested on the desk):
  one file for each device, `files/carry/japanese/<device>.jsonl`, in the
  family's carry form (eu-common `CarryJournal`), beside the words' files
  and through the same door. A line is a choice,
  `{"uid","at","by","data":{"k":"<reading in kana>","v":"<the word taken>"}}`,
  or a forgetting, `{"uid","at","by","gone":true}`. The uid is made from the
  reading alone, so there is one standing choice for a reading.
- **Written only by its own device**, so two devices never write one file
  and eusync has nothing to join: files cannot conflict.
- **What is written**: each part of a conversion the person took (its
  reading and the word), when a candidate was pressed or a conversion
  committed. Not what was typed and left as kana, not a reading that is not
  plain kana, nothing longer than 24 kana or 40 characters. **Never in a
  password field, in a field that asks not to be learnt from, or while
  incognito**; never while "Carry with eusync" is off (one switch for the
  words and for this; no second opt-in).
- **The merge rule** (`fold`): a file speaks only for the device it is named
  for; a line dated more than a day ahead is not believed, nor one whose uid
  is not its reading's; for one reading the newest line stands, whichever
  device wrote it (the same instant: the larger device name, so all agree);
  at most 4 000 choices are held, the newest. A device's own file is
  written down to one line a reading when it grows, and kept under 384 KB;
  the door takes at most 512 KB a file.
- **Giving it to Mozc** (`JapaneseCarry.kt`): when another device's file
  arrives or goes, and each time Mozc is started, every standing choice
  this Mozc has not been given is typed into it in a session of its own,
  never the one the person is typing in and never incognito: the reading
  as letters (`KanaLetters.kt`), Space, the part made as long as the whole
  reading, the word looked for among Mozc's own candidates and taken. Mozc
  learns from that exactly what it learns from a thumb. Which were given is
  kept beside Mozc's files (`no_backup/mozc/given.json`). At most 200 at a
  time, so a long list never holds Mozc from the person's own typing.
- **A carried file can only favour a word Mozc's own dictionary already
  offers for that reading.** A word it does not offer is passed over, once.
  So the worst a hostile or broken file can do is put a real candidate
  first for up to 4 000 readings; it cannot put a new word, a link or a
  sentence into the keyboard, and Forget undoes it.
- **Forget** is whole, here and there: "Forget what Japanese has learnt"
  clears this Mozc and writes a `gone` line for every choice standing, of
  every device. A device that then sees a `gone` newer than something it
  was given clears its own Mozc and gives it again what still stands
  (choices made after the forgetting).
- **What does not travel, and the price**: the phrases Mozc suggests from
  what was written before, kana left as typed, a word the other phone's
  dictionary lacks, anything chosen while carrying was off. And when
  another device forgets, this phone's Mozc is cleared wholly before it is
  given what stands, so what it had learnt outside the journal (while
  carrying was off) goes with it. That is a forgetting forgetting more, never
  less.
- **Read plainly**, a device's file is a list of Japanese words the person
  has written, one line a reading. It exists only where carrying is
  switched on, in the keyboard's private storage like Mozc's own history,
  and leaves the phone only through the door, to eusync. Switching carrying
  off stops the writing and shuts the door; it does not delete the file.
- **Tested**: the journal's rules by eight JVM tests with made-up choices,
  the letters for every kana against Mozc itself on the desk
  (`tests/mozc/kana_by_letters.txt`: each kana by its letters gives that
  kana, and a choice given this way is learnt), the door's paths by its
  test, and the whole of it on the emulator with a made-up second device's
  file (§10.3). **Not tried: eusync itself carrying the file between two
  real devices.**

LeanBitLab's CJK
plugin (GPL-3.0, romaji to kana to kanji from an SKK dictionary in about
10 MB) was the lighter route, weaker on sentences by its makers' own words;
it was not taken, because Mozc is what was decided.

## 11. How it was tested, and what was never tried

**On the desk** (2026-12-21 and 2026-12-22):

- `eukeyboard/android/build.sh` builds the APK from a clean layer: HeliBoard
  v4.2 with every named edit applied, the swipe engine compiled by the NDK for
  four processor kinds, shrunk, made neutral (no path of this computer
  inside: `scripts/release/neutral-apk.py`), aligned, signed. It carries the
  family's one version number.
- `build.sh --release` signs it the family's one way
  (`scripts/release/family-sign.sh`); the signature verifies (scheme v3).
  `python3 -I scripts/release/check-artifacts.py <folder with the APK>` passes:
  no name inside.
- 36 JVM tests of our own rules pass in HeliBoard's test run: 26 of the words
  store (§9's rules, and §13's: a line from the future, a file speaking for
  another device, too many or too large files, a code with digits, a word
  kept and forgotten in turn), 7 of the swipe ordering, 3 of the family
  door's checks.
- `apk_test.py` on the built APK: §13, row 14.
- eu-common's tests and the desktop's family-marks test passed with
  eukeyboard in the app list (first round); `store/build.py` says the store
  is good.

**On an emulator** (Pixel 8 image, network off, made-up words; ended
afterwards). First round: settings, tapping, eight English swipes, Keep, the
learn-after rule. Second round, 2026-12-22:

- `./install-phone.sh eukeyboard` with only the emulator attached: "installed,
  checked on the phone", twice, the second over the first.
- **The strip**: an unknown word shows one quiet +, with the word once,
  whether or not HeliBoard is about to correct it; at the third typing the +
  is amber; one press keeps it, and its beginning then offers it.
- **Forget from the bin**: long-press, bin, the word is gone from the
  suggestions and stands under Forgotten; "Undo: word" shows for eight
  seconds; pressed, the word is offered again.
- **A password field** (Android's own "set a screen lock" password, typed
  three times, never set) and **forced incognito** (three times): no line,
  no +; the same word typed once in an ordinary field afterwards stood at
  "typed 1 time".
- **The learn-after number** at 2: seen after one, learnt after two.
- **French on AZERTY**: tapped "l'ecole", "qu'il", "francais", "deja",
  "aujourd'hui" came out with their accents and apostrophes; none of them was
  counted as a new word. Swiped "bonjour", "merci", "maison", "école",
  "français", "aujourd'hui", "déjà" right first time; "être" gave "été".
- **French and English on one layout**: swiped "weather", "bonjour", "house",
  "maison", "thanks", "merci", "because", "parce", "que", "school", "école"
  all right. Tapped "the weather est tres beau" first gave "thé weather est
  très beau"; after the mend (§7's layer edit of HeliBoard's rule) "the"
  stands, "très" is still corrected, and in "je bois du the" the strip
  offers "thé" one press away.
- **Save a copy** wrote the file the chooser named; **Bring in a copy** of
  another device's made-up line listed its word as kept; a text file that is
  no copy, and a copy dated ahead of the clock, were refused in words.
- The welcome screens are in the family's tones (their sample picture of a
  keyboard in the middle is still HeliBoard's light one).
- Found and mended in this run: a word listed as kept and forgotten at once;
  the + vanishing at the third typing; words cut off beside the +.
- During the last session another helper's eumeter and eusync appeared on
  the same emulator (it was the only device attached). The keyboard's checks
  were repeated where a picture showed their screen instead.

**Third round, 2026-12-22** (the model, the closed door, Mozc):

- `build.sh --release` from a clean layer: the 36 JVM tests pass, the APK is
  25.0 MB (23.0 before the model), family-signed (v3 verifies), and
  `apk_test.py` says: no network permission, no system backup, 7 parts open
  to other apps (all known), swipe engine with its model. The permissions
  read from the APK itself: the personal dictionary (read, write), start
  with the phone, vibrate, and the app's own receiver permission; no
  INTERNET, nothing of a network. `check-artifacts.py` on the APK: nothing
  found.
- `tests/swipe_desk.sh`: the engine reads the pinned model; the figures are
  in §8.
- On the emulator (Pixel 8 image, a throw-away copy, airplane mode, made-up
  words, ended afterwards), the release APK: Your words says "Swipe typing:
  159296 words, with the model"; "hello", "hello", "world", "because",
  "thanks", "people", "water" swiped along straight lines between key centres
  all came out right first time. Starting the closed settings screen from
  outside with a dictionary file is refused by Android; no screen of the
  keyboard is offered for such a file; the launcher's settings screen started
  by name with a file attached opens as plain settings and asks nothing.
- `tests/mozc_desk.sh`: §10.

**Fourth round, 2026-12-22** (Japanese in the keyboard):

- 51 JVM tests of the layer pass (36 before): Mozc's messages as the
  keyboard writes and reads them, against bytes made by the protocol-buffer
  compiler from Mozc's own `commands.proto` (7); the 12 keys' table and
  flick directions (4); which keys go to Mozc, and where the caret is in a
  text with characters outside the basic plane (4).
- `apply.py` alone: every named edit finds its anchor the counted number of
  times; Mozc is laid only from an output whose `PIN` is the pinned commit.
- The plain build (four processor kinds): 45.5 MB. `build.sh --release`
  (two kinds, family-signed, v3 verifies): 41.5 MB. For both `apk_test.py`
  says: no network permission, no system backup, 7 parts open to other apps
  (all known), the same five permissions as before, swipe engine with its
  model, "Japanese by Mozc" with the kinds it holds and its licences. The
  permissions read from the release APK itself by `aapt2`: no INTERNET,
  nothing of a network. `check-artifacts.py` on it: nothing found.
- On the emulator, the plain build: §10.3, with what was typed and what
  came out, in both keyboards, and learning, Forget, incognito, a password
  field and the licences page.

The fifth round (2026-12-22), the flick picture, the part's length, what
Japanese learns carried:

- The layer's JVM tests: 63, all passing (new: the journal's rules, 8; the
  letters for kana, 3; Shift with a key and the reading of a part in
  Mozc's messages; the door's paths for `japanese/`).
- `tests/mozc_desk.sh`: three scenarios pass against Mozc itself, the new
  one typing every kana by its letters and teaching a choice that way.
- `build.sh --release`: 41.5 MB, `apk_test.py` good with the same five
  permissions and "Japanese by Mozc (arm64-v8a, armeabi-v7a) with its
  licences"; `aapt2` on it: no INTERNET; v3 signature verifies;
  `check-artifacts.py`: nothing found.
- On the emulator, a debug build (four kinds, Mozc running): §10.3's fifth
  round. Then the release build was installed over that debug build in
  place: accepted (the release signature carries the rotation from the
  debug key), the keyboard stayed the chosen one, and the flick picture
  drew and wrote from the minified build (no Mozc there: a release carries
  no x86_64 kind).
- `store/build.py`: store good. `check-family-look.py`: family look good.

**Never tried at all:**

- **Japanese on a real phone.** The engine's two phone kinds (arm64-v8a,
  armeabi-v7a) have never been loaded anywhere; the emulator ran the x86_64
  kind. How a flick feels under a thumb, how long Mozc takes to start on a
  phone (the first Japanese key waits for it, at most two and a half
  seconds, and after that is typed as it is), memory with Mozc loaded.
- **Japanese in other apps' fields**: tried in the fifth round in Google
  Contacts (a name field), Chrome (the address bar, and an incognito tab's)
  and a Google Messages draft (§10.3). Still not tried: a page's own field
  inside a browser, a chat app that sends on enter, a field that changes
  its own text while one composes, any app of the family.
- **Japanese typed for long**: one sentence of five parts was chosen part by
  part (§10.3). A paragraph, a day of it: not tried.
- **The flick picture under a thumb**: drawn and read from pictures of the
  emulator's screen while a made-up finger was held; whether a real thumb
  covers it, and whether it should stand a little larger, only a hand can
  say.
- **What Japanese learns, carried by eusync itself**: on the emulator the
  second device's file was placed by hand where the door writes it and the
  keyboard started again. eusync fetching and delivering it between two
  real devices, and the door's `carryWrite` calling Mozc while the person
  types, were not walked.
- **Mozc before the phone's first unlock** (it waits for the unlock by
  design): not walked. After an update of the app in place: walked (§10.3).

- **A real phone, and a real thumb.** Everything about how typing and swiping
  feel, how fast the engine is made on first use, memory, battery, the lock
  screen and where the words are before first unlock (§13), other apps' text
  fields. The emulator's "swipes" are straight lines between key centres.
- **Whether the sentence ordering helps on real swipes**, and its two numbers.
- **The two-language rule in daily use**: it was watched on five sentences.
- **The family door with a real eusync**: only its checks are tested. No
  second device, no carry, no reconcile after a carry, no hostile eusync but
  on paper.
- **HeliBoard's own backup and restore** with the words in it: built, never
  run.
- **Installing over the first round's debug-signed build on a phone** (the
  release signature carries the rotation for that; on the emulator the
  release build did replace a debug-signed one in place, in the fifth
  round).
- **The swipe model under a real thumb**: it is in the build and reads on
  the emulator; the only real swipes it has met are its makers'. French with
  the model was not swiped on the emulator in this round.
- **Adding a dictionary from inside the settings** after the door was shut:
  the code path was not touched and was not walked on the emulator.
- TalkBack on the + and the Undo button (they have spoken names; not heard).

## 12. Still Jim's to decide

**Answered 2026-12-22 (Jim: "All recommendations good").** Each question as
it was asked, and what the answer did:

1. **The swipe model**: fetch one 2.1 MB file from huggingface.co and build
   it in? **Yes. Done**: §8.
2. **Mozc's build tools**: download bazelisk and Bazel 9.0.2, Android NDK r30
   and the libraries Mozc's build fetches, so that Japanese can be built?
   **Yes. Done**, and Japanese is built on it: §10.
4. **HeliBoard's "open a dictionary file with the keyboard"**: keep it, or
   take it away so dictionaries are only added from inside the settings?
   **Taken away**: §13, row 8.
5. **A real word of the other language is never corrected** ("the" stays
   "the" with French and English on one layout; a French word typed without
   its accent that is also an English word is left as typed, the accented
   word one press away). **Kept.**
6. **The quiet + on a first typing**, amber from the second. **Kept.**
7. **The fifteen other dictionaries HeliBoard bundles** (about 20 MB).
   **Kept.**
8. **eusafe's sealed backup of the words**: **to be built after eusync has
   carried the words once on his devices**, so the door is changed once.
   Not built. Until then: Save a copy.

**Taken as recommended in the fourth round** (Jim: every recommendation
stands), each one line to change if he wants it otherwise:

- Release builds carry Mozc for the two processor kinds phones use; the
  emulator's kinds are in other builds only. An x86 device gets no Japanese
  conversion from a release.
- Space with nothing being composed writes a full-width space on the
  Japanese keyboards.
- A digit typed while composing joins the composition (and comes out
  full-width when Mozc's first candidate is so: 第２回); typed alone it is a
  plain digit.
- What Mozc learns is in no copy; it can be forgotten. (That it does not
  travel was overtaken the same day: question 11.)

**Answered 2026-12-22 (Jim: "all recs i agree with … q1 good yes. the left
undone stuff should be closed up while at it. we have the compute. finish
the job"):**

3. **The mark**: which of Q1 to Q6? **Q1** ("q1 good yes"). It is the mark
   that stood in, so no picture changed.
9. **The motto** in the family's app list stays "know thy words", as
   recommended.
10. **A picture of the flick while the finger moves** on the 12 keys?
    **Built now** rather than after he has typed on it: §10.1.
11. **Should what Japanese learns travel with eusync, as the words do?**
    **Built**, as a journal of the choices and not as Mozc's files: §10.4.

**Taken as built in the fifth round**, each his to change:

- A key of the 12 has no long press of its own any more: holding shows the
  five kana and letting go writes the key's own.
- The part being converted is changed with two buttons, ‹ and ›, at the
  left of the row of candidates, shown only while converting.
- One switch, "Carry with eusync", carries the words and what Japanese
  learns; there is no second switch for Japanese.
- Forgetting what Japanese learnt on one device forgets it on all that
  carry.

**Still open:**

12. **Should the journal of Japanese choices be deleted from the phone when
    "Carry with eusync" is switched off?** Today it stays (private to the
    keyboard, no longer written, no longer handed out) so that switching
    back on loses nothing. Recommended: keep it as it is, and let "Forget
    what Japanese has learnt" be the way to empty it.

## 13. A hostile reading (2026-12-22), and what it changed

A fresh reader was given the layer, the patched HeliBoard tree and one
question: what can another app on the phone, a stranger holding the phone, a
false eusync, or a bad file arriving by carry read or cause? It was read-only.
What it found, worst first, and what was done:

| # | Found | Done |
|---|---|---|
| 1 | HeliBoard has `android:allowBackup="true"`: Android's backup (to the account's cloud, or `adb backup` on older phones) would carry out the learnt words, the typing history and the clipboard history. | Off, in `apply.py`; `apk_test.py` fails a build where it is on. |
| 2 | Our first version copied kept and learnt words into Android's shared personal dictionary. Every other enabled keyboard and spell checker can read that list; it is backed up; it stays after uninstall. And un-teaching a word deleted the person's own row of the same word. | Nothing is written there now. The words reach the engine through a dictionary inside the app (§9). |
| 3 | "A word taken back" was counted in password and incognito fields too (HeliBoard's unlearning does not look at the field). It only ever lowered a count, but it wrote a line with the time. | The hook is behind the same incognito test as learning. Watched on the emulator. |
| 4 | A file arriving by carry could lie: lines stamped far in the future would win for ever; a file named for one device could carry lines "by" another; one device's deletion could erase another's learnt word. | A line more than a day ahead of this phone's clock is not believed; a file speaks only for the device it is named for; a deletion withdraws only its own device's line. Tested. |
| 5 | HeliBoard's own Restore empties the files folder first, so it deleted every word. | Its backup now holds the words files, and after a restore what stood here is folded into what came back. |
| 6 | Flooding: thousands of files or very large ones through the door would be read at every change. | At most 32 files of at most 512 KB are read, at most 20,000 words stand; the door refuses a new file past 32. Tested. |
| 7 | "A word" was anything without a space: a code or a card number typed three times in an ordinary field would be learnt and then carried. Language and dates in a line were unbounded text. | Only letters, marks, apostrophe, hyphen and a full stop inside make a word; anything with a digit is never counted (Keep by hand still takes it); language and dates must have their forms. Tested. |
| 8 | HeliBoard's settings can be opened by any app with a file to "view" as a dictionary (`SettingsActivity2`), and copy it into the cache before asking. No size limit. | **Taken away on Jim's word (2026-12-22).** That screen is closed to other apps and offers to view nothing; the settings never read a file attached to their start (the launcher's screen can still be started by name, so the reading itself is gone, not only the offer); HeliBoard's page of tips no longer says it can be done, in the 35 languages that said so. Dictionaries are added from inside the settings, through the system's own file chooser, as before. `apk_test.py` fails a build in which any screen offers to view a file. |
| 9 | A fault in our strip code or swipe code would take the keyboard down with it. | Both are caught: the strip is left as HeliBoard drew it, the swipe gives nothing. A bad allocation inside the native engine still cannot be caught (it is built without exceptions). |
| 10 | The door's check of who is calling rested on the family permission and the package name Android gives. | A second lock: the caller must be signed with the same key as the keyboard. |
| 11 | This device's file past 512 KB would no longer be read by the others. | Seen-only words older than 90 days are let go when the file is written down. |
| 12 | A "forgotten" arriving from another device did not reach HeliBoard's own history, which could go on offering the word. | It is taken out of that history when the files are read again. |
| 13 | The swipe engine could miss a change of words made while it was being built. | It is built once more when that happens. |
| 14 | `apk_test.py` checked permissions only. | It now also fails on backup on, a debuggable build, a part open to other apps that it does not know by name (seven are known since row 8 was closed: the keyboard and spell checker, open to the system only; two settings screens; the boot receiver; AndroidX's profile receiver, DUMP only; our door), and the family permission at any level but signature. |

**Where the words are before the first unlock.** HeliBoard asks for storage
that is readable before the first unlock after a restart, but Android honours
that request only for apps that are part of the system. So on a normal
install the keyboard's files, the words among them, are most likely in the
ordinary storage that opens with the first unlock, which is where one would
want them. That is read from Android's rules, not seen: it is to be confirmed
on a phone (does the keyboard work on the lock screen straight after a
restart, and are the person's words absent there). It changes §12's old
question 3 from "move them" to "check".

**What the learnt words reveal, and to whom.** The files are names, places,
jargon, and the days they were first and last typed. They are readable by:
the keyboard; eusync, only while Carry is on (then also by whatever eusync
carries them to: the person's own folder and devices); anyone with root or a
forensic image of an unlocked phone; and anyone handed a copy by Save a copy.
Not by other apps, not by Android's backup, not over a network (there is no
network permission). They are not encrypted at rest beyond the phone's own
storage encryption.

**Found sound**: no network path; the closed-library loader off; the door's
path checks; HeliBoard's other providers not open; `used()` not reached in
password or incognito fields; the native engine's reading of the word list;
writes whole or not at all; no word written to the log by the layer in a
release build. A debug build of HeliBoard logs what is typed: never type real
text on `build.sh --debug`.

## 14. The opening screen of the settings is always dark (2026-12-23)

Jim, 2026-12-23: the screen Android shows with the mark before an app draws is dark in every family app, whatever
the phone's mode (docs/FAMILY_UI.md §19). The keyboard itself has no such screen; its settings page has. With the
phone in light mode it opened on `#FEFBFF`, passed one grey picture and then turned dark.

Three named edits in `eukeyboard/android/apply.py` on HeliBoard's `platformActivityTheme`: the window's ground and
Android 12's opening ground are the mark's `#0D0A08`, with light icons in both bars; the older file (before
Android 12) gets the same ground and status bar.

Seen on the emulator (Android 17, nothing typed, network off; two cold starts in each phone mode): `#0D0A08` with
light bar icons, then the settings on `#14110E`; no pale and no grey picture. HeliBoard ends its own process when
it is force-stopped and started again at once, so the starts were made after `am kill`, and the third, slow one was
not a cold start in either mode. **Not tried on a real phone, nor on Android older than 12.**

## 15. The keys start where Gboard's are (2026-12-23)

Jim, 2026-12-23: "eukeyboard key sizes and layout should start matched to gboard, so users can really easily
quickly keep using their muscle memory. that would be so much nicer for them. making transition smooth."

### 15.1 What was measured, and how

**Gboard 17.0.9**, the copy that comes with the emulator's Android 17 Google Play image (Pixel 8 AVD, 1080 px
wide), at its factory settings. The emulator ran with no network at all (its own network namespace, loopback
only; airplane mode; never signed in), so nothing reached Google and nothing was downloaded. Every figure below
is **measured** unless the line says "remembered": a screenshot (`adb exec-out screencap`), then the keys' edges
read from the picture by a small script (the rows and keys as runs of key colour against the ground; scratch
only, not kept). Densities were set with `wm density`, sizes with `wm size`. Text typed was made up.

Portrait, 1080 x 2340, density 420 (411 dp wide, the Pixel 8's own):

| What | Gboard, px |
|---|---|
| Top of the keyboard (its strip) | y 1457: 883 above the screen's bottom. The same at 1080 x 2400, 2000, 1800 and 2800 high: the screen's height does not move it |
| Rows as drawn | y 1594–1717, 1748–1872, 1903–2027, 2058–2183: centres 1656, 1810, 1965, 2120 |
| Row pitch | 155 px = 59 dp; a key is 124 high, 31 between rows |
| Letters | drawn 93 wide, 14 between, pitch 107; the first from x 12 to 105 |
| Second row (a…l) | starts at x 66: half a key in |
| Shift, backspace | x 12–158 and 921–1068: a key and a half |
| Bottom row, one language | ?123 14–156, comma 172–265, emoji 279–372, space 386–800, full stop 814–907, enter 923–1066 |
| Bottom row, several languages | ?123 14–156, comma 172–265 (a small emoji drawn on it), **space 279–800**, full stop 814–907, enter 923–1066. No emoji key and no language key in the row: the globe is Android's, in the navigation bar |
| Under the last row | 157 px to the screen's bottom, with a gesture line and with three buttons alike |
| Number row | none |

Other widths of screen (the row pitch is what changes; the keys stay a tenth of the width):

| Density (dp wide) | Row pitch, px (dp) |
|---|---|
| 360 (480), 400 (432), 420 (411), 430 (402) | 132.7, 147.3, 155, 158.5 (59 each) |
| 435 (397), 440 (393), 450 (384), 480 (360) | 138, 139.3, 142.5, 152 (50.7 each) |
| 510 (339), 540 (320) | 153.5, 162.5 (48.1 each) |

So the pitch is 59 dp from 400 dp of width (the edge lies between 397 and 402), 50.7 dp below that, and 48.1 dp on
narrow screens. The edge between the last two was not found: 360 dp is taken as it (**assumed**). At 450 the rows
are y 1635–1748, 1776–1890, 1918–2032, 2060–2178 (centres 1692, 1833, 1975, 2119), the keyboard's top 1488.

Lying down (2340 x 1080, Gboard's full-screen writing view, the camera cut-out 129 px at the left): at 420 the
rows are y 507–610, 620–723, 733–837, 847–944 (pitch 113 px = 43 dp, 136 px under the last row), the keys from
x 136 to 2333; at 450 the pitch is 114 px = 40.5 dp.

Symbols, first page: `1…0` / `@ # $ _ & - + ( ) /` / `=\< * " ' : ; ! ? ⌫` / `ABC , 1234 space . ⏎`. Second page:
`~ ` | • √ π ÷ × § ∆` / `£ ¢ € ¥ ^ ° = { } \` / `?123 % © ® ™ ✓ [ ] ⌫` / `ABC < 1234 space > ⏎`. The keys' places are the
letters page's.

Held keys (read from small pictures, so the order is right and the places approximate): `e` gives two rows of
four with the digit 3 first chosen among è é ê ë ē ė ę; `a` gives à first chosen; the full stop gives three rows
of punctuation; the comma gives a clipboard-like key, emoji (first chosen: hold and let go opens emoji) and
settings.

Japanese, 12 keys, at 420: five columns x 11–213, 225–427, 439–641, 653–855, 867–1069; rows y 1594–1734,
1749–1889, 1904–2044, 2059–2199. Left column: undo, ◀, emoji, あa1. Right: ⌫, ▶, space (変換 while composing),
enter. Japanese on QWERTY: the second row has ten keys and ー with no half-key step; the bottom row is あa1 (a key
and a half), comma, ?, a space two keys wide, 。, ◀, ▶, enter. Both layouts were there offline; Gboard's Japanese
language pack was "not downloaded" and was never fetched, so its conversion was not seen.

The language key (Android's globe with Gboard, four languages on): after typing, a press goes to the language
typed in before; pressed again without typing, it goes on to the next in the list.

Emoji page: a back arrow, a search field and the category icons in one row at the top, recent ones first; one
list with a heading per category, eight across; at the bottom ABC at the left, tabs (emoji, GIF, stickers,
emoticons) and backspace at the right, hidden while the list is moving.

Words: Settings › Dictionary › Personal dictionary › a language › ⋮ › Export shares
`PersonalDictionary-<n>.zip`, which holds `dictionary.txt`: two `#` lines (`# Gboard Dictionary version:2`,
`# Gboard Dictionary format:shortcut\tword\tlanguage_tag\tpos_tag`), then one line per word. Android's shared
personal dictionary stayed empty. What Gboard learnt from typing is in no file an app can read.

**Never measured: Gboard on a Samsung phone, on One UI, or on Jim's Galaxy A54** (1080 x 2340 at about 403 dp
wide by Samsung's default, which is on the 59 dp side of the edge, but One UI lets the screen zoom be changed and
its navigation bar differs).

### 15.2 How eukeyboard is matched

HeliBoard already had the same shape of board (ten letters across, the second row half a key in, shift,
backspace, ?123 and enter a key and a half, no number row). What differed was where the rows are, how high the
board is, and the keys beside the space bar. All of it is reached through HeliBoard's own settings and layout
files; nothing draws differently.

- **The sizes are defaults, not values.** `layer/…/fit/EuFit.kt` (pure Kotlin, tested) works out, for the screen
  as it is, which values of HeliBoard's four size settings (keyboard height, bottom padding, key gap, side
  padding) put a row's centre where Gboard's is. `fit/EuStart.kt` puts those values in as the settings'
  **defaults** each time HeliBoard reads its settings (one named edit in `Settings.java`). HeliBoard only stores
  a size the person has set, so: someone who never touched a size gets Gboard's places with no step of theirs,
  on a new install and on an update alike; a size the person set is never overwritten; every slider still moves.
- **One plain choice**, Appearance › "Key sizes and places to start from": "As in Gboard, so a hand that comes
  from it finds every key" (to start) or "As in HeliBoard".
- **Beside the space bar**, as Gboard has it for the number of languages switched on: with one language the
  emoji key; with several, **no key at all between the comma and the space bar, which is a key wider** (Jim,
  typing on his phone the same day: "I often accidentally hit emoji button aiming for spacebar"). Emoji is then
  under a hold of the comma, first, so a hold and a release opens it, as in Gboard; the language is changed under
  the same hold, or by holding the space bar (the list of all), or with the language key, which is one switch
  (Preferences › Language switch key). An emoji key that had been switched on while several languages were on
  goes back to this once, at the first start of this build; the switch is still there and is not touched again.
  **Decided (Jim, 2026-12-23):** his Gboard does show a globe key in the row, "but dont need it by default
  holding space suffices i think". So with several languages the row has no language key to start; holding the
  space bar (0.3 s, HeliBoard's long-press time, one slider in Advanced) opens the list of languages, this
  keyboard's first and in the person's order, dark like the keyboard; the key is put back by one switch,
  Preferences › Additional keys › "Language switch key". A swipe along the space bar moves the cursor, as in
  Gboard (HeliBoard can make it switch language instead: Advanced has that choice; it was
  left as it is so that it does not fight what a hand from Gboard expects).
- **The second symbols page** is Gboard's (`layouts/more_symbols/eu_symbols_shifted.txt`), with the money signs
  of the person's own place where Gboard has £ ¢ € ¥. The first page already was the same.
- **Japanese, 12 keys**: ◀, emoji and あa1 are where Gboard has them in the left column. The top left key is the
  language key here, where Gboard has undo. Measured against Gboard's own pad since: §20.
- **The strip above the keys** is as high as Gboard's on an upright phone (47 dp, where HeliBoard has 40): §20.3.
- A named edit dodges a fault of the Kotlin compiler that these edits brought out (HeliBoard's five size arrays
  are written out instead of looped; the dexer refused the class otherwise).

Where the swipe engine gets its key centres: from the keyboard as it is laid out, each time (`EuSwipe.Board`
reads every letter key's rectangle and the board's height to width). So it follows the new places by itself.

### 15.3 Side by side (all measured, same emulator, same screens, px)

Portrait 1080 x 2340, density 420, gesture navigation. "Before" is the build of the morning of 2026-12-23.
Key borders were switched on in eukeyboard to see the keys' edges (they are off to start); nothing else was set.

| | Gboard | eukeyboard before | eukeyboard after | after, off by |
|---|---|---|---|---|
| Row centres, y | 1656, 1810, 1965, 2120 | 1630, 1791, 1952, 2113 | 1656, 1810, 1966, 2120 | 0, 0, 1, 0 px |
| Rows as drawn | 1594–1717 … 2058–2183 | 1562–1698 … 2045–2181 | 1594–1717 … 2059–2182 | 1 px |
| Letter pitch; q's centre | 107; 58.5 | 108; 54 | 107; 58.5 | 0 |
| a's centre (second row) | 112.5 | 108 | 112.5 | 0 |
| Shift; backspace | 12–158; 921–1068 | 6–156; 924–1074 | 13–157; 923–1067 | 2 px |
| ?123; enter | 14–156; 923–1066 | 6–156; 924–1074 | 13–157; 923–1067 | 1 px |
| Comma; full stop | 172–265; 814–907 | 168–264; 816–912 | 174–265; 816–907 | 2 px |
| Space bar, one language | 386–800 (0.357–0.741 of the width) | 276–804 (0.256–0.744) | 388–800 (0.359–0.741) | 2 px |
| Space bar, several languages | 279–800 (0.258–0.741) | 276–804 (0.256–0.744) with no key beside it; 384–804 with the emoji key switched on | 281–800 (0.260–0.741) | 2 px |
| Keyboard's top (the strip's) | 1457 | 1442 | 1475 | 18 px: the strip is 40 dp, Gboard's about 46 |

At density 450 (384 dp wide), where Gboard's rows are closer: Gboard's centres 1692, 1833, 1975, 2119; before
1621, 1782, 1943, 2104 (off by 71, 51, 32, 15 px, up to 8% of the keyboard's height); after 1690, 1833, 1976,
2118 (off by 2 px at most).

So every key named in the task is within 2 px of Gboard's, which is 0.2% of the screen's width and 0.3% of the
keyboard's height; the aim was 2%. A key is drawn 91 wide where Gboard's is 93 (the gap between keys is 16 against
14): the centres are the same.

**Not matched, and why.** The strip above the keys is 6 dp lower than Gboard's (HeliBoard's own height; the keys
do not move with it). Gboard's popups (which accented letter is first, the digit among them) are HeliBoard's own.
Japanese on QWERTY keeps HeliBoard's second row (half a key in) and bottom row, where Gboard has ー at the end of
the second row and its own bottom row. Lying down and tablets: the arithmetic is there for lying down (43 and
40.5 dp) and was not looked at on the emulator after the change; a tablet (600 dp and up) keeps HeliBoard's own.

### 15.4 What else changed with it (2026-12-23)

Each from Jim's words of the day, each seen on the emulator with made-up words unless it says otherwise.

- **The notice stays in the strip** ("The pop up for saved word goes over text and should just stay in toolbar
  area"). The + no longer shows a toast. The strip itself says "Kept: word" and Undo for five seconds
  (`EuStrip.note`), and "Forgotten: word" with Undo the same way. Nothing the keyboard shows of ours is drawn
  over the text. Undo stands past the middle of the strip because the toolbar that follows has its own undo key
  left of the middle: a press a moment late undid typed text when the two were in the same place.
- **Taking a word out** ("removing a past typo ... hold it and deleting"). HeliBoard already shows a bin when a
  suggestion is held; only the small picture took the press. Now the whole word does (a named edit, twice). The
  word is written as `forgotten` in the journal, is gone from suggestions and from swiping at once, and the
  strip offers Undo. A dictionary word goes on HeliBoard's own blacklist, as before. It takes a hold and then a
  press, so not by accident. Dragging to a bin was not built.
- **No dead strip** ("that space is dead. think should be toolbar buttons until typing starting"). HeliBoard has
  the two settings (show the toolbar when input starts, hide it when suggestions come); both now start on, and
  one named edit shows the toolbar whenever the strip has nothing to offer, not only at the start of a text.
  Whoever arranged the toolbar keeps it; the keys are HeliBoard's order (settings, voice, clipboard, undo, redo,
  select, copy, paste, left, right). In a password field the strip is as HeliBoard has it there.
- **The language key** ("gboard smartly has base as english and always goes back to english after any typing in
  another one (not through full rotation every time)"). `EuFit.next`, tested: from another language, once
  something was typed, the key goes back to the base; from the base it goes to the other language used before;
  pressed again without typing it goes on through the list, so every language is reached. The base is the
  phone's own language if it is switched on, or else the first in the list. Preferences › "The language key
  goes" has the plain round. Typing Japanese (through Mozc) now counts as typing. Measured Gboard does it a
  little differently (back to whichever language was typed in before); Jim's words were followed.
  **Seen on the emulator only as far as the key under the comma's hold; the round of four languages by hand
  was walked in the JVM test, not on a screen.**
- **A second language no longer switches the first off.** With nothing switched on by hand HeliBoard uses the
  phone's languages, and the first one switched on by hand replaced them. Now they are kept
  (`SubtypeSettings.addEnabledSubtype`). French and both Japanese keyboards are three switches from the
  search of Languages & Layouts.
- **One-handed and floating** ("most users don't use floating or one handed mode and complain finding themselves
  in accidentally, should be off by default and just easy to turn back on"). Every way in, and how it starts:
  the two keys under a hold of the comma (**were on; now behind Preferences › "One-handed and floating under the
  comma", off**); the toolbar's one-handed, floating and split keys (off to start in HeliBoard, checked by
  `apply.py`); Appearance › Enable split keyboard (off to start, only acts on wide screens); no swipe or other
  hold leads there. Someone in one of the modes at the first start of this build, or who was, gets the switch
  on. The way out is on the keyboard: one-handed has its own close button at the side, and while the keyboard
  floats the floating key stays under the comma.
- **A new install could die at its first start, for good.** Found while trying this build. HeliBoard copies a
  bundled dictionary out of the APK the first time it is wanted, writing straight into the file; our swipe
  engine's word list asked for the same copy at the same moment on its own thread. One then read a file the
  other was still writing, the process died inside HeliBoard's dictionary reader, the file stayed cut short, and
  every later start died on it. `EuSwipe.mainWords` now reads a copy of its own, never writes HeliBoard's file,
  and removes a main dictionary that is the bundled one cut short so that HeliBoard copies it out again (seen:
  the emulator's cut file was healed by installing the new build).

### 15.5 Seen after the change, and what was not

On the emulator (Android 17, 1080 x 2340, no network, made-up words), with the release build unless said:

- **An update with nothing touched**: this morning's build with four languages on, then this one installed over
  it: the keys are at Gboard's places (the table above) and the space bar is 281–800.
- **An update with a size set by hand**: the height set to 115% in this morning's build, then this one over it:
  still 115% (the keyboard's top stays at y 1337).
- "Kept: word" and Undo in the strip, the word whole; Undo takes it back (the journal says so).
- A hold on a kept word, the bin, "Forgotten: word" and Undo; `forgotten` in the journal.
- The toolbar in an empty field, suggestions while typing, the toolbar again after a word is committed.
- A hold of the comma: language, emoji (first chosen), clipboard, settings; no one-handed, no floating.
- A hold of the space bar: the list, this keyboard's four first, English at the top, dark.
- The language key: English → typed → French; typed → English; pressed again → French → Japanese (12 keys).
- **Japanese, on a debug build of the same source** (the release has no Mozc for the emulator's processor):
  rōmaji `kyouhaiitenkidesune` → きょうはいいてんきですね → space → 今日はいい天気ですね, › widens the part being
  converted, enter commits; the language key then went to English, and after typing there back to Japanese.
  12 keys: flicks (な left に, は down ほ, わ up ん), か twice き, the convert key → 日本気 and other candidates
  with ‹ ›, enter commits; the pad's language key then went to English.
- `build.sh --release`: the layer's JVM tests, `apk_test.py` ("apk good: no network permission …"),
  `scripts/release/check-artifacts.py eukeyboard/android/out` (exit 0).

**Measured again, with lying down and letters (2026-12-27; Jim: "is eukeyboard gboard-sized now?"): yes.** Both keyboards in
the same field, Gboard 17.0.9, 1080 x 2340, the shrunk build. The whole keyboard with its strip, Gboard then ours, px: upright
883 and 883 at density 420, 901 and 902 at 429, 852 and 851 at 450; lying down 686 and 684, 700 and 699, 698 and 704 (0.9 %,
the most). Upright at 420: rows 155 px apart on both, key plates within 2 px, letter keys 93 and 91 px wide, 107 px from one to
the next, space bar 386-800 and 388-800; letters as high (x: 37 px on both), 7 px lower inside the same key. Lying down
letters stand within 1.5 px at 420 and are some 6 % larger, 16 % at 450. Nothing was changed.

**Not tried:** a real phone, the Galaxy A54, One UI (its navigation bar, its screen zoom, its own Gboard); a
tablet; a bias toward the space bar when a press lands between two keys (HeliBoard takes the nearer key; with no
key beside the space bar the case Jim met is gone). On the emulator the first Japanese letters typed while Mozc
was still loading went in as Latin letters, once, on a debug build under memory pressure: found and mended
since (§21). Lying down, split screen, light mode, swiped French sentences and dragging a word to the bin were
walked in the next round: §21.


## 16. The emoji page as one list (2026-12-23)

Jim: "The emoji layout and navigation and search and all also needs improvement, more like gboard would be
better." What Gboard's page is like is in §15.1. HeliBoard's own page already had eight across, ABC at the bottom
left and backspace at the bottom right; it showed one category at a time, in pages.

Built (`layer/…/helium314/keyboard/keyboard/emoji/EuEmojiPage.kt`, the arithmetic in
`com/eumeter/eukeyboard/emoji/EmojiSections.kt` with its JVM test, the named edits in `android/edits_emoji.py`):
every category in **one list** with a heading each, the recent ones first; the row of category icons stays at the
top, jumps to a category when pressed, and its marker follows the list as it moves. HeliBoard's own drawing of
each category is used as it is (its pictures, its hold for skin tones where an emoji has them). Preferences ›
"Emoji as one list" switches it off, and HeliBoard's pages are back; they are also what shows if ours fails.

Seen on the emulator (debug build): the list with "Smiley" at its head; two emoji pressed and typed; opened
again, "Recents" stands first with those two; the list moves through the categories; a press on a category icon
goes there and the marker turns amber on it; ABC goes back to the letters.

**Not done, said plainly.** *Search*: the field is built and shows only when a dictionary of emoji names for the
language is in the app. None is: HeliBoard's emoji dictionaries (names in English, French and others) are files
of its dictionaries repository, they are not in the APK, and fetching them is Jim's to say (§12 style: one fetch
on the computer, checked, then inside the app; the keyboard itself never fetches). Until then there is no
search. (Jim said yes on 24 December and the search is there: §22.) *A back arrow at the top, the bottom row hiding while the list moves, a skin tone remembered per emoji*:
not built. The text emoticons (the last category) stood on top of one another eight across, in HeliBoard's
own page as in ours: mended in §21.4.

## 17. Words from Gboard, and the mistakes a person often corrects (2026-12-23)

### 17.1 Bring in your words from Gboard

Jim: "if theres any way to import stuff from gboard we should know that, but i think gboard too closed we cant
really actually import much ourselves and need to be honest to users tehre." He is right. What can come: the
words a person **added by hand** to Gboard's personal dictionary, through Gboard's own Export (§15.1 has the
file's form, read from a real export of two made-up words). What cannot: everything Gboard **learnt from
typing**, which is in no file any app can read. The page says both.

Your words › "Bring in your words from Gboard" (`words/GboardImport.kt`, pure Kotlin with 25 JVM tests on
made-up files, among them damaged ones and thousands of lines; `words/GboardSection.kt`): choose the zip (or its
`dictionary.txt`); the page shows what would come **before anything is written** (how many, the first of them,
what is left out and why: no word, not one word, repeated, too long, already here, forgotten here and staying
forgotten); "Bring them in" keeps them as kept words; Undo puts back exactly what stood. Bringing the same file
in twice adds nothing. **Shortcuts stay behind**, and the page counts them: a kept word here has no shortcut
(HeliBoard only knows shortcuts through Android's shared dictionary, which we do not write, §13); the word
itself comes. A Japanese reading stays behind too. One file brings at most about 1,000 words (the words file's
512 KB rule).

Seen on the emulator: a made-up export of two words and one shortcut chosen through Android's file chooser;
"2 words to keep: Quimbasse, Zorbleth. 1 shortcut stays behind"; Bring them in; both listed under "Kept by you".
**Not tried:** Jim's own export; a large real one; an export from another version of Gboard.

### 17.2 Mistakes you often correct: noted and listed (offering and correcting: §19)

Jim: "might be cool for eukeyboard to learn common typos that I correct, certain mistakes are more common than
others certainly". Built this round, by the rule "do not ship a half that corrects wrongly": **the noting and
the list. The keyboard does not yet offer or correct from it**, and the page says so.

- `words/MistakeStore.kt` (pure Kotlin, 18 JVM tests with made-up pairs): a pair is what was typed and what was
  meant, in the language it was typed in. Both must be words (letters, 2 to 32, never a digit); a difference of
  capitals only is not a mistake, a difference of an accent is; they must be near (one slip apart up to four
  letters, two beyond; a slip is a wrong, missing or added letter, or two neighbours swapped); a word that was
  only unfinished is not a mistake; what was meant must be a word the dictionary or the person's own words know.
  Learnt after N corrections (1 to 10, 3 to start, on the page); **when what was typed is itself a real word it
  takes three times N**; a correction of the keyboard's taken back counts one against the pair; Forget writes
  `forgotten`, which wins over counts from a device that had not read it. 1,500 pairs at most.
- Where it is noted (`android/edits_mistakes.py`, five named edits): a pair is only ever made where HeliBoard
  itself learns a word (`DictionaryFacilitatorImpl.addToUserHistory`), which is not reached in a password field,
  an incognito field, a field without suggestions, or with personalised suggestions off. What was taken back
  just before (a word chosen on the strip over what was typed; backspace in a word) is held in memory for a
  minute at most.
- Your words › "Mistakes you often correct": typed → meant, how often, the language, Forget; most corrected first.
- **The file stayed on the phone in that build** (`files/here/mistakes/<device>.jsonl`). It is carried since:
  §19.4.

Seen on the emulator: `zorblteh`, three backspaces, `eth`, space → the journal holds `zorblteh → zorbleth`,
counted 1, and the page lists it ("corrected 1 time, learnt at 3, English"); the same keys in a password field
added nothing.

**Left then, built since (§19):** offering the meant word first and correcting to it; carrying through eusync.
Still left: Undo after Forget on the page. The rule "three times N when what was typed is a real word" is gone:
such a pair is offered and never made (§19.1).

## 18. Rough spots: found, mended, left (2026-12-23)

Looked for on the emulator while doing the above (not the full walk the task listed: lying down, split screen,
light mode and a tablet were not looked at this round). Frame times could not be judged: the emulator draws in
software, and `dumpsys gfxinfo` called 96% of frames slow whatever was on screen.

Mended: the notice over the text; the dead strip; the pale list of languages in a dark keyboard, other keyboards
first; the bin that only took a press on its small picture; a second language switching the first off;
one-handed and floating one slip of the thumb away; the first-start crash (§15.4).

Left, most felt first:
1. *The first show after the keyboard's process starts takes a second or more* (on the emulator, two and over).
   HeliBoard's start plus our word lists; not measured on a phone. Read again in §22.5: nothing of ours
   is on the main thread there.
2. *Japanese: letters typed before Mozc has loaded go in as Latin letters* (seen once, debug build, emulator
   short of memory). Mended: §21.3.
3. *Languages & Layouts is one list of every language by name*, the ones switched on first only after the page
   is opened again; the search is the quick way and needs Back twice to leave. HeliBoard's page.
4. *The toolbar's microphone key* goes to another app's voice typing; with none installed it does nothing.
5. *Appearance*: "Key gap scale" stands above the starting choice it follows; the height for lying down reads
   100% until the phone has been turned once (it is right once it is).
6. *The list of languages* is Android's slate dialog, not the family's tones.
7. *The text emoticons* stand too close together on the emoji page, in HeliBoard's own page as in ours.
   Mended: §21.4.
8. *The keyboard's settings do not open if started the moment after it was force-stopped* (HeliBoard ends its
   own process then); only a tester meets it.

## 19. Mistakes you often correct: offered, corrected, taken back, carried (2026-12-23)

Asked for as its own round: "Offer the correction in the strip from the first repeat; autocorrect only after it
has been corrected the same way three times; every autocorrection undoable at once (backspace puts back what was
typed) and an undone autocorrection counts against the rule so it stops; nothing learnt or applied in password
or no-suggestions fields; each entry on the page can be forgotten or switched off; a real word in any enabled
language is never autocorrected away."

### 19.1 The rule

All of it is in `words/MistakeStore.kt` (pure Kotlin, its class comment is the rule) and `words/EuMistakes.kt`
(the keyboard's side); the page is `words/MistakesSection.kt`.

- **Offered from the first correction.** The next time the same form is typed in the same language, what was
  meant is first on the strip, to press. Pressing it counts as one more correction by hand.
- **Corrected by the keyboard** only when all of these hold: the pair was corrected by hand N times (N is
  "Correct for me after" on the page, 1 to 10, 3 to start); it is not switched off; what was typed was never
  seen to be a real word; one form was not corrected to two words unless the first is at least twice as often
  the one meant; HeliBoard would let a correction happen in this field at all; what was typed is not a word
  HeliBoard's dictionaries, the person's words or their history know; what was typed was **looked up in every
  language switched on** (each one's word list, second languages of a layout too, and the person's kept words)
  and is in none; and what is meant is a word here. Until the lookup has answered, or when it cannot be made,
  nothing is corrected.
- **A real word is never changed for the person.** "form" → "from" is offered and never made, whatever its
  count. The earlier rule "three times N" is gone.
- **Taken back at once.** The correction is HeliBoard's own kind, so backspace straight after puts back what was
  typed. That is counted against the pair: one off its count, and two more corrections by hand needed for each
  time it was taken back (3, then 5, then 7). Taken back three times, the keyboard never makes it again; it
  stays offered. Pressing the typed word on the strip where the keyboard was about to correct counts the same.
- **Held against HeliBoard too.** Found on the emulator: after the correction was taken back, the keyboard made
  it again at once, because by then the word meant was in the person's history and HeliBoard corrects to such a
  word on its own account. To the person that is the same correction coming back. So while a listed pair is
  switched off, or was taken back and is not learnt again, the keyboard does not make that correction on
  HeliBoard's account either (`MistakeStore.refusedNow`). A pair the page does not list holds nothing back.
- **Switched off, or forgotten.** Each pair on the page has a switch and Forget. Off: listed, still counted,
  neither offered by this rule nor made. HeliBoard's ordinary suggestions are not touched: the word may still be
  among them. The newest switch any device wrote stands over counts made by a device that had not read it; so
  does the most a correction was taken back.
- **Where nothing is offered or noted.** A password field: nothing offered, nothing corrected, nothing noted. A
  field without suggestions: the strip is not asked at all. A private field (incognito, a field that asks not
  to be learnt from) or personalised suggestions off: nothing is noted.

Tests: `MistakeStoreTest` (the count, offered at one and made at three, taken back, taken back three times,
switched off and on, a switch and a taking-back standing over another device's count, a switch from before a
forget, a real word offered and never made, where the word goes on the strip and when the keyboard corrects).

### 19.2 Where HeliBoard is told (`android/edits_mistakes.py`)

Three more named edits. `Suggest.kt` asks `EuMistakes.place` once for the word being typed, after HeliBoard has
decided about its own correction, and is told whether HeliBoard would allow a correction here; `place` never
widens that. `InputLogic.commitCurrentAutoCorrection` tells `EuMistakes.corrected`, so that a correction the
keyboard made is not counted as one the person made. `KeyboardSwitcher` reads the files each time the keyboard
shows (cheap: only when a file changed).

### 19.3 Seen on the emulator (debug build, made-up words)

`zorbleth` typed three times, then `zorblteh` put right by hand: the journal holds the pair, counted 1.
`zorblteh` again: `zorbleth` stands first on the strip; pressed, counted 2; again, counted 3. `zorblteh` and a
space: `zorbleth` is written. Backspace: `zorblteh` is back, the journal says times 2, undone 1, and the page
"corrected by you 2 times, offered on the strip, corrected for you at 5". In a password field the same letters
bring the toolbar and no word. The switch on the page: "switched off". It was here that HeliBoard was seen to
make the correction on its own account (§19.1, held since); the holding itself was seen on the build after:
§21.6.

### 19.4 Carried with eusync

The mistakes are one more kind through the family door, **off until the person switches on "Carry with
eusync"**, the same switch as the words (its text now names them). The file is
`files/carry/mistakes/<device>.jsonl`, beside the words; what an earlier build wrote under `files/here/` is
folded over at the first start. `EuKeyboardFamilyProvider.ours()` lets through `mistakes/<name>.jsonl` and
nothing else new (`FamilyDoorTest`: `mistakes/a.txt`, a folder below, `Mistakes/`, a dot file, `mistake/`,
`here/mistakes/` are all refused). What arrives is read by the same rules as what the phone writes: a line whose
pair the keyboard would not have counted itself is skipped, a file speaks only for the device it is named for,
and a pair from another device is never corrected to on its word alone (what is meant must be a word here, and
what was typed a word of no language switched on here).

**For Jim to know:** a person who already had "Carry with eusync" on now also carries the mistakes, with no new
question asked.

**Not tried:** two real devices carrying the file through eusync (the door's test and the store's fold test
stand for it).

## 20. Japanese as Gboard has it, measured (2026-12-23)

### 20.1 What Gboard has (emulator, 1080 x 2340, 420 dpi; both keyboards could be added in Gboard with no network)

**12 keys.** Five equal columns, keys 202 wide at a pitch of 214, centres x 112, 326, 540, 754, 968. Four rows
140 high at a pitch of 155: 1594–1734, 1749–1889, 1904–2044, 2059–2199 (centres 1664, 1819, 1974, 2129). Left
column from the top: undo (↶), ◀, emoji and symbols (☺記), あa1. Right column: backspace, ▶, space, enter.
Bottom middle: ゛゜大小, わ, 、。?!. The language globe is not on the pad: it is in the navigation area below.

**QWERTY (rōmaji).** Row 1 q–p as in English (centres from 58, pitch 107). Row 2 has **ten** keys, a s d f g h
j k l ー, from 58 at a pitch of 107: flush with the edge, not half a key in. Row 3: shift 12–158, z–m centres
218 to 860, backspace 921–1068. Bottom row: あa1 14–156, 、 172–265, ? 279–372, space 386–586, 。 600–693,
◀ 707–800, ▶ 814–907, enter 923–1066. Row centres 1656, 1810, 1965, 2120, as in English.

### 20.2 How ours is matched

**Rōmaji**: a layout of ours when the starting places are Gboard's (`layouts/main/eu_japanese_romaji.txt`:
qwertyuiop / asdfghjklー / zxcvbnm; `layouts/functional/functional_keys_japanese_romaji.json`: ?123, 、, ?,
space, 。, ◀, ▶, enter, with the language and emoji keys between when they are switched on;
`EuStart.layoutFor`). Row 2 runs from the edge with ー; the space bar measures 388–586. ー 、 。 ？ ！ on a
letters layout are sent to Mozc as - , . ? ! (`JapaneseKeys.kt`, tested). With "As in HeliBoard", or a layout
the person chose, HeliBoard's stands.

| | Gboard | eukeyboard |
|---|---|---|
| Row 2 | 10 keys from x 58, with ー | the same |
| Bottom row | あa1, 、, ?, space 386–586, 。, ◀, ▶, enter | ?123, 、, ?, space 388–586, 。, ◀, ▶, enter |

**12 keys**: the five columns were already Gboard's (centres 112, 328, 540, 756, 968 against 112, 326, 540,
754, 968), and so are the keys, but for two.

**Not matched, and why.** (1) Gboard's pad stands 8 px (2 dp) lower than its letter rows; ours uses the letter
rows (centres 1656, 1810, 1966, 2120 against 1664, 1819, 1974, 2129). Following it would mean a keyboard of
another height for this one layout. (2) The bottom-left key is ?123 on ours and あa1 on Gboard's, on both
Japanese keyboards: ours opens the symbols, Gboard's turns through kana, letters and digits. (3) **The pad's
top-left key**, which is Jim's to decide and was not changed:

- Gboard has **undo** there (and, while a kana is being chosen by repeated presses, the way back through them).
- Ours has the **language key**. With several languages on, the pad's space key is in the right column and a
  hold of it opens the list, as on the letters; the language key is the only way to change language that is
  *shown* on the pad.
- Putting undo there, ours would lose that shown key (the hold of space stays), and gain nothing HeliBoard does
  not already have in the toolbar (undo and redo stand there). Stepping back through a key's kana would be new
  work in the layer.

### 20.3 The strip above the keys

Gboard's keys begin 137 px under the keyboard's top (1457 to 1594 at 420 dpi; 1488 to 1635 at 450). To put our
top at the same height the strip is **47 dp** (`EuFit.STRIP_DP`; the brief said 46: 46 leaves us 3 px short at
420, 47 gives 1457 exactly, and 1489 against 1488 at 450). It is part of the same starting state: with "As in
HeliBoard", lying down, or on anything but an upright phone it is HeliBoard's 40 dp, and a keyboard height the
person set is theirs as before. Seven named edits read the height from `EuStart.strip` (the strip itself, its
words, the floating keyboard, inline autofill).

## 21. The next walk: what was tried, found and mended (2026-12-23)

### 21.1 Tried on the emulator (1080 x 2340, no network, made-up words)

- **Dragging a word to the bin.** On the build before this round: a hold shows the bin and opens the further
  suggestions; sliding the finger sideways, even toward the bin, **chose a word from that panel and wrote it**
  ("zone", "born"). Mended (`words/EuStrip.kt` `drag`, three named edits): a slide along the strip no longer
  chooses from the further suggestions; letting go on the bin forgets the word; letting go elsewhere on the
  strip closes the panel; going up into the panel chooses there, as in HeliBoard. Seen after: hold `zorbleth`,
  slide past the bin and back onto it, let go: "Forgotten: zorbleth" and Undo, nothing written, `forgotten` in
  the journal.
- **French, swiped** on AZERTY with straight strokes made by a script: "Bonjour je sous content de vous voir
  merci pour votre l'été" (9 of 11: suis → sous, lettre → l'été) and "Nous avons mange une bonne soupe ce sœur
  avec plaisir" (9 of 10: soir → sœur): 18 of 21. A finger does not draw straight strokes; this says the engine
  and the French list work together, not how good it feels.
- **Lying down**: the keyboard is right, taps and a swipe work (Android shows its own full-screen field).
- **Split screen**: the keyboard comes on the second tap in the half, same place and size; typed and swiped.
- **The phone in light mode and in dark**: the keyboard and its settings are dark in both. In light mode the
  status bar's clock and icons were dark on the dark settings pages: mended (the settings ask for pale ones).
- **Japanese both ways**, on a debug build: §21.5.

### 21.2 The strip, and an update

§20.3. After the change our top is at 1457 (Gboard 1457) at 420 dpi and 1489 (1488) at 450.

### 21.3 Japanese: the first word in Latin letters

Found: when the keyboard came up with a capital to start a sentence while Mozc was still loading, the whole
first word went in as Latin letters ("Kyouhaiitenkidesune"): a capital tells Mozc the word is not Japanese.
Mended in two goes. The first asked whether the keyboard *on the screen* was Japanese, and on the debug build
of that source the capital came all the same ("Lyoujs" in a field that asks for a capital, the keyboard's
process fresh): HeliBoard decides about the capital before it puts a keyboard up, so at that moment the keyboard
on the screen is still the one before. The second asks the language *chosen*: while it is Japanese and Mozc is
ready, loading or not yet started, there are no automatic capitals (`EuJapanese.noCapitals`). A rōmaji sentence
never starts with a capital by itself now; shift still gives one. Seen: §21.7.

### 21.4 The text emoticons

They stood on top of one another: eight across, each drawn at the size of an emoji. HeliBoard lays every emoji
page from one template and gives each key one cell whatever its width. Small enough for named edits
(`edits_emoji.py`): a key two cells wide takes two cells (so emoticons stand four across; the grid is the one HeliBoard's
own pages are made of too); a label still too wide is drawn smaller (HeliBoard's own flag); and HeliBoard's file
of them, which had three emoticons cut into nine pieces and two written with the escapes of an older format
(shown as typed, backslashes and all), holds whole ones.

Seen on the release build: four across in the one list, none touching; `¯\_(ツ)_/¯`, `O:-)` and the table
thrown over pressed and written whole; all three stand under Recents, two cells wide each. The two long ones are
drawn small to fit. **Not looked at:** HeliBoard's own pages with the one list switched off; the recent ones
after the keyboard's process has started again (HeliBoard then makes a recent key from its template before the
emoticons are read, one cell wide).

### 21.5 Japanese both ways

On debug builds, since **the release has Mozc for arm phones only and the emulator is x86_64: Japanese cannot
be typed on a release build here at all.** A debug build is the same source and the same layer with HeliBoard's
`debugNoMinify` settings (not shrunk, debuggable, Mozc for x86_64 too). First on a build from the middle of the
round, then again on a debug build of exactly the source of the release in §21.6 (commit 5c7c9d6d), with the
same result. Rōmaji:
`kyouhaiitenkidesune` → きょうはいいてんきですね → space → 今日はいい天気ですね, enter commits;
`ra-men,oisii.sou?` → らーめん、おいしい。そう？ with ラーメン、美味しい。そう？ among the candidates (the new
ー 、 。 ? keys). 12 keys: か, な, あ flicked left → かない → the convert key → 家内, enter commits; は flicked down → ほ.

### 21.6 The release build of this round, seen

`build.sh --release`: every named edit found its place, the layer's JVM tests passed, `apk_test.py` "apk good:
no network permission …", `scripts/release/check-artifacts.py eukeyboard/android/out` exit 0. On the emulator:

- **An update with nothing touched**: the committed build of the morning, then this one over it: the keyboard's
  top goes from 1475 to 1457 (Gboard's), the keys stay where they were (first row from 1580).
- **Mistakes, from a clean start**: `zorbleth` three times, `zorblteh` put right by hand; typed again,
  `zorbleth` stands in the strip's first place (HeliBoard's first place is the middle) and bold; pressed twice
  more; `zorblteh` and a space writes `zorbleth`; backspace puts `zorblteh` back; `zorblteh` and a space again
  **stays `zorblteh`**, with `zorbleth` still in the first place to press. The page: "corrected by you 2 times,
  offered on the strip, corrected for you at 5"; the switch says "switched off" and comes back.
- The settings in the phone's light mode: the clock and icons above are pale.
- Swiped, with a script's straight strokes: "Hello world this is good morning", six of six.

A lesson of the walk, for whoever tests next: with other builds running on the machine the emulator drops
scripted taps and strokes. One run typed `zorblte` for `zorblteh` and another swiped "Turk" for "world"; both
were right when repeated with slower taps. Check the field's text after each step.

### 21.7 The capital, seen gone

On a debug build of the last source: Japanese (rōmaji) chosen, the field that asks for a capital, `kyouha` →
きょうは. Then the keyboard's process ended and the field opened at once: no capital, kana from the first letter
that landed (the script's first tap came before the keyboard was up and was lost: ようは).

The release was then built again from that last source: every named edit found, the layer's JVM tests, "apk
good", `check-artifacts.py` exit 0. It differs from the release walked in §21.6 by that one function, which does
nothing where Mozc is absent (as on the emulator's release). Installed over the committed build of the
morning: top 1475 → 1457, keys unmoved; "hello there" tapped, "good morning world" swiped.

**Not tried, still:** a real phone, the Galaxy A54, One UI; a tablet; two real devices carrying the mistakes;
the switch seen to stop a correction the keyboard was making by its own rule (the store's test stands for it;
on the emulator the pair was already held by the taking back).

## 22. Emoji searched by name, and what Jim decided (2026-12-24)

### 22.1 Decided

Jim, 24 December, as passed on by the session that leads this work: yes to HeliBoard's English and French emoji
dictionaries, downloaded once; and the four recommendations of §20 and §21 stand: on the Japanese 12 keys the top
left key stays the language key; the mistakes travel under the one "Carry with eusync" switch; holding a word and
sliding along the strip does not pick from the further suggestions; a rōmaji sentence gets no capital by itself.
They are rows K1 to K5 of `docs/FOR_JIM_DECISIONS.md`. Anything else from the network needs his word again.

### 22.2 What was fetched, once

On 2026-12-24, with `curl -A "curl"` and nothing of Jim's in the request, from HeliBoard's own public
dictionaries source:

| File | Address | Bytes | SHA-256 |
|---|---|---|---|
| `emoji_en.dict` | `https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/emoji_cldr_signal_dictionaries/emoji_en.dict` | 281,398 | `4102dd0cbed74fd1f81f69ce99ec07e6c474f257501f8273338cfb2725fd85c4` |
| `emoji_fr.dict` | `https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/emoji_cldr_signal_dictionaries/emoji_fr.dict` | 332,844 | `5a815de12d1751968b52e9f6f102944ecd171da6bc2974db40479a2cb3c6bece` |

Each begins with the dictionary magic `9BC13AFE` and names itself `emoji:en` and `emoji:fr`; the source's table
dates them 2026-09-22 with 9,065 and 10,533 words. Two more requests went to the same source, to read what
licence the files are under: one for a README in that folder (answered 404) and one for the repository's top
`README.md` (76,446 bytes, read and not kept). Nothing else was asked of any network.

They live beside the repo in `../eukeyboard-emoji-dict`, as the swipe model and Mozc do, and are not committed.
`fetch.sh --emoji` is how they came and holds the address and both sums, so a machine without them can fetch the
same two files again on Jim's word; no build fetches. `android/apply.py` lays them into the app's
`assets/dicts/` only if both are there and both match the sums (`EMOJI_SHA256`), and `tests/apk_test.py` reads
the built APK: emoji dictionaries inside must be exactly these two with these sums and their notice, and a
release without them fails. (`eukeyboard/CLAUDE.md` does not name `--emoji` yet beside `--model` and `--mozc`:
that file is Jim's to change.)

### 22.3 Their licence

The source states the emoji dictionaries are under "UNICODE LICENSE V3 (CLDR) and AGPL-3.0 (Signal)": the names
come from Unicode's CLDR and from Signal's search words. GPL-3.0 §13 allows a GPL-3.0 work (HeliBoard, and so
eukeyboard) to be combined and conveyed with a work under AGPL-3.0; the two files stay under their own licences.
The notice is `android/emoji/LICENSE-emoji-names.txt` (what the files are, where from, the Unicode License V3 and
the whole AGPL-3.0), laid into the app as `assets/euemoji/LICENSE-emoji-names.txt` and shown in the settings under
"Licences of the parts" as "Emoji names for search (Unicode CLDR, Signal)". The Unicode notice's text was copied from a
copy already on this machine; its copyright line reads 2020 to 2023. **For Jim to know:** this is the first
AGPL-3.0 part inside a family app. It changes nothing for a keyboard with no network (the AGPL's extra clause is
about serving users over a network), and the source of everything is public already.

### 22.4 How the search works

HeliBoard already had it, waiting for a dictionary: a search field at the left of the emoji page's row of icons,
shown only when a dictionary of emoji names is in the app. A press opens HeliBoard's search: a field, results as
each letter is typed, a press on one writes it and returns; a hold shows its skin tones where it has them. Ours:

- The dictionary HeliBoard takes out of the app's own files is named `emoji.dict`; HeliBoard only recognised
  one a person had added (`emoji_user.dict`), because it ships none itself. Two named edits
  (`android/edits_emoji.py`) make both count: the search finds it, and with "Suggest emojis" off it is left
  out of typing.
- The names are searched in the language being typed. A language with no names of its own (Japanese
  here) searches the first enabled language that has them, instead of having no search (a named edit in
  `EmojiSearchActivity.kt`).
- The recent ones are untouched: an emoji written from the search joins them as any other.

- HeliBoard kept the letters of the last search for the next one. A search that wrote its emoji now starts
  empty the next time, as in Gboard; one left without choosing keeps its letters (a named edit).

Beside Gboard: the look is close (the results in two rows, the field under them, the letters under that). What
differs: it is a screen of its own named "Search emoji" over the lower part of the app, with an arrow and Back to
leave it, where Gboard's stays inside the keyboard; the keyboard under the field is in the language whose names
are searched (in German here it turned English for the search and German again after); text emoticons are not
searched; English and French are the only names inside. The emoji page's bottom row also has HeliBoard's search
key, which opens the same.

With the names in the app, HeliBoard's own "Suggest emojis" and "Inline emoji search" (Text correction, both on as they always were) now has
something to offer: a word that names an emoji can bring the emoji into the strip, and a colon before a word offers only emoji.

### 22.5 Three rough spots left by the last walk

- *The notice squeezing the suggestions*: "Kept: …" or "Forgotten: …" with Undo used to stand beside three
  suggestions cut to stubs. While the notice shows, the strip keeps at most one word, whole (`EuStrip.note`).
- *The two long emoticons drawn tiny*: an emoticon longer than seven characters takes half the row, two across
  (`edits_emoji.py`).
- *The first show after the keyboard's process starts*: read through, everything of ours at start runs off the
  main thread (the word lists, the swipe model at low priority, the mistakes). Timed on the emulator, release
  build, from the tap on a field to the keyboard's window being visible (polled, so to the nearest tenth): ours
  about 1.2 s with its process just ended (1252 and 1169 ms) and 0.1 to 0.2 s once running; Gboard on the same
  emulator 0.9 s and 0.2 s. The two seconds of §18 were a debug build. What remains is HeliBoard's own start;
  left.

### 22.6 Seen on the emulator (release build, 1080 x 2340, no network), and what was not

- The emoji page has "Search" at the left of the icons. Pressed: `piz` typed, the pizza stands first of two rows
  of results as the letters go in; pressed, it is written in the field and the page is back with "Recents" first
  and the pizza in it.
- French switched on and chosen: `fromage` finds the cheese (second, after the goat). German switched on and
  chosen (no names of its own): `cheese` finds it by the English names.
- Typing `pizza` in a field: the strip offers piazza, pizzas and the pizza emoji.
- "Licences of the parts" lists "Emoji names for search (Unicode CLDR, Signal)"; Show opens the notice.
- "Kept: zorbly" with Undo stands alone in the strip, nothing cut short; the suggestions are back with the next
  letter. The two long emoticons fill the last row two across, whole (these two on the debug build before).
- On the last build: after the pizza was chosen, the search opened again is empty. (The build before it, walked
  for the lines above, still showed `piz`.) A stray scripted tap once opened the emulator's shop on its sign-in
  page; it was closed, nothing was signed into, and the emulator has no network.

`build.sh --release` on the last source: every named edit found, the layer's JVM tests passed, "apk good: no
network permission …", `check-artifacts.py` exit 0; the APK holds the two dictionaries and their notice.

**Not tried:** a real phone, the Galaxy A54, One UI; Japanese with the search (a release build has no Mozc for
the emulator's processor; German stood in for "a language with no names"); "Forgotten" with a word beside it
(the same code as "Kept", which was seen); "Suggest emojis" switched off; a hold for skin tones in the results.

## 23. The next word: what is there already, and what is missing (2026-12-25)

Jim: "eukeyboard could use next word prediction if straightforward but not worth a major delay of release for."
Looked for before building anything. Nothing was built: most of it is there, and the missing part needs a file
that is not on this computer.

**Seen on the emulator** (the release build of §22, 1080 x 2340, airplane mode on and a ping shown to fail before
anything was installed; made-up typing):

| Typed | The strip after the space |
|---|---|
| `i am ` | I, a, not |
| `how are ` | not, a, you |
| `thank ` | God, you, goodness |
| `good ` / `hello ` / `the ` / `see you ` | for, and, idea / Kitty, and, nasty / new, first, same / can, have, know |
| `zorbly ` (a word no dictionary knows) | the toolbar: nothing to offer |
| `tha`, then "that" pressed on the strip | I, is, they |
| `purple giraffe ` three times, then `purple ` | and, **giraffe** (first place), America |
| a word swiped (`how`, `are`) | the swipe's other readings (Joe, how, hot), not next words |
| French: `je suis `, `merci `, `il y a `, `bonjour `, `nous avons ` | the toolbar each time |
| French: `merci beaucoup ` three times, then `merci ` | beaucoup |

**So:**
- *The setting* (Text correction › "Next-word suggestions", HeliBoard's) is on from the start and shown; our
  layer does not touch it.
- *English* offers next words from the dictionary inside the app, which carries which word follows which, and
  from the person's own typing.
- *French* offers them only from the person's own typing. The French dictionary inside the app
  (`main_fr.dict`, HeliBoard's, the open Android one of 2014, 1.3 MB) carries no pairs. This is the missing
  part, and it is a file: no dictionary with French pairs is on this computer, and none may be fetched without
  Jim's word. Whether HeliBoard's dictionaries source has one was not looked up (that is the network too).
- *Learning from the person's typing* works in both, by HeliBoard's own history (seen above). It is kept in
  HeliBoard's own binary file inside the app, not in the person's plain files: the pairs are not on the Your
  words page, not in Save a copy and not carried by eusync (`pairs.csv` of §3.4 was never built; §9 says so).
  Forgetting a word takes it out of that history too.
- *After a swipe* the strip shows that swipe's other readings until something else is typed; HeliBoard's way.
  The words before a swipe are used to choose among its readings (§8).
- *Japanese*: Mozc is asked for what follows a word (`zero_query_suggestion` in its request) and the row shows
  what it answers; what it learns stays inside Mozc. Not looked at again this round.

**What it would take, not built:**
1. French pairs from a dictionary: a file to fetch on Jim's word (a question in the decisions note, K6), then
   one pinned asset like the emoji names. Small once the file is known. **Done the same day: §23.1.**
2. The learnt pairs as plain files the person owns, listed, forgotten one by one, carried by eusync: a store of
   our own beside `WordStore`, written where HeliBoard learns a pair and given back to the engine as a
   dictionary of ours (as the words are). About the size of the mistakes work (§17.2, §19): several days with
   the tests and the walk. Not straightforward; left for Jim to ask for.

**Not tried:** a real phone; French with a dictionary that has pairs; Japanese; next words after a swipe on
Gboard for comparison.

### 23.1 The French dictionary with pairs (2026-12-25, later the same day)

Jim, 25 December: "yes read the dictionaries page once", then "yes download the french dictionary, carry on".
The page was read by the session that leads this work; the file was fetched here, one request, with
`curl -A "curl"` and nothing of Jim's in it:

| File | Address | Bytes | SHA-256 |
|---|---|---|---|
| `main_fr__experimental.dict` | `https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/dictionaries/main_fr__experimental.dict` | 5,011,226 | `17965a492f20ab1ba06f95704f9754a1f82e54be6581c50bb1d11b37e12a85a0` |

It begins with the dictionary magic `9BC13AFE`, names itself `main:fr`, "wordlist for fr", and carries the date
1694253067 (2023-09-09). The page says of it: French, "experimental", next-word data yes, 670,922 words, source
lists under CC BY 4.0; and of the one HeliBoard carries: 2014-10-31, 190,425 words, next-word data no. Nothing
else was asked of the network, the licence pages included.

**Pinned as the emoji names are.** The file lives beside the repo in `../eukeyboard-fr-dict`, not committed.
`fetch.sh --french` holds the address and the sum for a machine without it, on Jim's word only; no build
fetches. `android/apply.py` (`FRENCH_SHA256`) lays it over HeliBoard's `assets/dicts/main_fr.dict` only if it is
that very file, with its notice; `tests/apk_test.py` reads the built APK: a release without the pinned French
dictionary and its notice fails. HeliBoard clears the dictionaries it has taken out of the app when the app's
version number changes, so an update brings the new one by itself.

**Its licence and credit.** `android/french/NOTICE-french-dictionary.txt`, laid as
`assets/eufrench/NOTICE-french-dictionary.txt` and shown under "Licences of the parts" as "French dictionary
(word lists under CC BY 4.0)": what the file is and where from, that its source calls it experimental and
states the lists' licence as CC BY 4.0, the licence's address, no warranty, no endorsement. The names of the
lists and their authors are on that source's pages, which were not read here; the notice points there.
**Read since** (once, on Jim's word, 2026-12-25): the words come from Wortschatz Leipzig, the Leipzig Corpora
Collection of Leipzig University (https://wortschatz.uni-leipzig.de/en/download/), made into a dictionary by
HeliBoard's own scripts. The notice now credits it by name.

**In place of the old one, not beside it.** Two French dictionaries with a choice would add 1.3 MB and a
setting for a list that corrected less and offered no next word. A person who wants another French dictionary
can already add one in Settings › Dictionaries, and it then comes first.

**Tried on the emulator before it was laid** (1080 x 2340, airplane mode on and two pings shown to fail before
anything was installed; the release build of §22 with the 2014 dictionary, then the same build with the new
file added through Settings › Dictionaries › Add dictionary from file; AZERTY, made-up text):

| | 2014 | new |
|---|---|---|
| after `je suis ` | nothing (the toolbar) | dit, très, content |
| after `merci ` | nothing | d'un, beaucoup (and a word learnt from the walk) |
| after `il y a ` | nothing | également, fait, déclaré |
| after `bonjour ` | nothing | aujourd'hui, merci, ou |
| after `nous avons ` | nothing | eu, fait, besoin |
| 15 slips typed in a field that corrects (`bonjuor aujourdhui beacoup voitrue jaime cest parceque mainteant toujuors ecole francais etre tres deja apres`) | 12 put right; `bonjuor` and `beacoup` left; `jaime` made Jaime | 14 put right; `jaime` made Jaime |
| a sentence with no slip (`je vais au marche demain avec ma soeur pour acheter du pain et des pommes`) | unchanged | unchanged |
| ten words swiped with a script's straight strokes | 9 (Bonnot for bonjour) | 9 (faite for faire) |
| the first swipe answered | within 6 s | within 6 s |
| the keyboard's window visible after a tap, its process just ended | 1.07 s, 0.74 s | 0.91 s, 0.81 s |
| the same, already running | 0.14 s, 0.20 s | 0.17 s, 0.18 s |
| memory (`dumpsys meminfo`, TOTAL PSS) after the walk | 95 MB | 104 MB |

A second sentence with no slip came out with its accents put on and nothing else touched (canapé, préparons,
dîner). **Odd or offensive words**, looked for because the list is not checked by hand: after `sale `,
`espece de `, `va te faire `, `ta `, `petit `, `gros `, `quel ` the strip offered ordinary words (boulot, guerre,
gosse; ses, l', cette; face, partie, passer; vie, place, mère; …), nothing rude; `bon`, `mer`, `com`, `par`,
`tou`, `vou` offered ordinary words. That is seven baits and six beginnings, not a reading of 670,922 words: a
word that is not one may still turn up, and Forget takes it out. A field that does not ask for correction (a
plain one-line field) is not corrected by either dictionary: HeliBoard's rule.

**In the built app, and what it cost.** `build.sh --release` with the file laid: on the emulator the same next
words (`je suis ` dit, très, content; `merci ` beaucoup, d'un, d'être; the baits as before), the same 14 slips of
15 put right, the sentence with no slip unchanged, ten of ten words swiped. But the keyboard held about 165 MB
(TOTAL PSS 146, 163, 167, 178 MB at four moments) where it had held 95, and came up in 1.3 to 1.7 s after its
process had ended, where it had taken 0.7 to 1.1 s. The log said why: our swipe engine was given every word of
the dictionary (`engine for [fr]: 668764 words`; English has 159,296), read once in 7.3 s.

**Mended: the swipe engine gets the words people use.** `EuSwipeOrder.mostUsed` (plain Kotlin, four JVM tests)
keeps the 200,000 most frequent words of a language for the engine, by the frequency the dictionary gives each
word; a dictionary with fewer is given whole, so English and the others are as they were. Typing, correcting
and the next word still have the whole dictionary, and so does the check that a word is a real one before a
mistake of the person's is corrected (§19). The release built with it, walked the
same way: `engine for [fr]: 200000 words`; the keyboard held 83 to 106 MB; it came up in 0.79 and 0.85 s after
its process had ended (0.14 and 0.25 s running); the first swipe was answered at once on a new install; the next
words, the 14 slips and the sentence with no slip as above; "French dictionary (word lists under CC BY 4.0)"
stands under "Licences of the parts" and opens.

*Swiping in French, said plainly.* Ten words with a script's straight strokes, three times on this build: 8, 9
and 8 right. `faire` came out as faite or faute each time and `demain` once as d'étain; with the 2014 dictionary
the one run gave 9 (Bonnot for bonjour) and `faire` was right. The script's strokes are straight lines and the
emulator drops some of them (§21.6), so this is one word's worth of difference, not a measure; a finger on a
phone was not tried.

**The APK** went from 41,795,499 to 43,307,013 bytes (1.5 MB more). `apk_test.py`: "apk good: no network
permission …"; `check-artifacts.py` exit 0.

**Not tried:** a real phone; a French speaker reading the suggestions for a week; the whole list for words that
are not words; an update from an installed older build bringing the new dictionary (read in HeliBoard's code,
not seen); French and English typed together on one keyboard with the new dictionary.

### 23.2 Next words after a swiped word: a size, not built

After a swipe the strip shows that swipe's other readings, so a wrong reading is put right with one press. To
show next words there instead:
- *The plain swap* (next words straight after every swipe, a switch for it): one named edit where HeliBoard
  sets the strip after a swipe, asking for predictions as it does after a typed word and a space. Half a day
  to a day with the walk. It takes away the one-press mending of a wrong swipe, which our engine needs more
  than Gboard's does.
- *Both in one row* (the swipe's nearest other reading first, then next words): the two lists merged where the
  strip is set, with the rule for what a press on each does (replace the swiped word, or add after it). One to
  two days with tests and the walk. The better of the two, and the one to build if Jim asks.

## 24. Undo for one press (2026-12-25)

Jim: "the new word add to dictionary needs an undo for misclicks on it".

**What there was.** Since 2026-12-23 the strip said "Kept: word" with Undo for five seconds. It fell short: the
press was also learnt a second time, by HeliBoard's typing history and by the count of typings, and those stayed;
the word stood finished in the text, so a + touched in the middle of a word broke the word; an Undo pressed at once
could lose what had stood before; a word forgotten long ago, typed again, kept by mistake and undone, was no longer
forgotten for a device that had learnt it earlier. And the pages had no Undo at all: Keep and Forget on Your words,
Forget on a mistake, a copy brought in.

**What there is.** One way for all of them (`words/EuUndo.kt`): whoever keeps, forgets or brings in at one touch
says what was done and how it is taken back.

- *On the strip*, eight seconds, "Kept: zorbleth" or "Forgotten: zorbleth" and Undo, at the place the finger was.
  Typing goes on under it; one whole suggestion stays beside it.
- *On a page*, one line at its foot (`UndoBar`), until the next such press or until the page is left: Keep, Forget,
  Forget on a mistake, Bring in a copy, Bring them in (Gboard, which had its own Undo row).
- *What asks instead*: forgetting everything Japanese learnt, because Mozc cannot be given it back.
- *What is its own Undo*: the switches and the plus and minus of a number.

**What Undo puts back** (`WordStore.before`, `WordStore.back`): the word stands as it stood, seen twice if it was
seen twice, learnt, forgotten or not there at all; never "forgotten" because a keep was undone. The file is a
journal and eusync may already have carried the press, so nothing is rubbed out: this phone says anew what it had
said before, and "I have no line for this word" where it had none. Another device's lines are left to that
device's file. The press on the + is counted once, by the keeping; HeliBoard's history does not learn it too
(`EuWords.isKeeping`), so there is nothing left over there. A dictionary's word that had been binned is on the
block list again. The caret goes back into the word if nothing was typed since: the next letter goes on with it. A
copy brought in: each file is again what it was, unless eusync wrote to it meanwhile, which is then left.

**Tested**: `WordStoreTest` (a word seen twice, kept, undone, learnt at the third typing; an old forget still in
force; 3,000 made-up histories of three devices, one press and its Undo, read here, read again, read elsewhere),
`MistakeStoreTest` (a pair forgotten and back, its count, its switch, what was taken back). One corner is not as it
was: a word another device had seen once after a forget, which this phone's own older count had covered, may show
as "seen" afterwards. It is not offered and not learnt.

**Seen on the emulator** (debug build, no network, made-up words): `zorbleth` typed twice, then the + (amber): "Kept:
zorbleth" and Undo; `quimb`, the + touched, Undo, `asse`: `quimbasse` stands in the field, the journal holds the keep
and its withdrawal and counts `quimbasse` as typed; on the page Forget, "Forgotten: zorbleth", Undo: kept, typed 3
times, as before; a made-up copy of another device brought in and taken back, its file gone. **Not tried**: a real
phone; Undo of words brought from a real Gboard export; two phones with eusync between the press and its Undo.

## 25. A hand's own key mistakes (2026-12-25)

Jim: "smart personalised learning of words. Typos that get corrected the same way over and over should take that
information to learn. Never leaving persons own device of course. Everyone has their own common key errors and
mistakes, learning which key mistakes are common and correcting accordingly would be fantastic."

### 25.1 The first half: the pairs (§17.2, §19)

"Corrected the same way over and over" is there since 2026-12-23: offered after one correction, made after three.
Read against ordinary typing, it falls short in these places:

- *A slip put right in the middle of a word teaches the pairs nothing* unless it was the last letter: "mos", backspace
  twice, "nose" is no pair of two words, and that is how many slips are mended by hand. §25.2 learns from it.
- *A slip the keyboard always corrects teaches the pairs nothing*, on purpose (it is not the person's act). §25.2
  counts it for half, once the correction has stood until the next word.
- *It is one word at a time*: a slip has to be made in every word before it is known there. That is what §25.2 is for.
- *Three is not too many for the keyboard acting by itself*: until then the word stands first on the strip after one
  correction, and the number is on the page (1 to 10). Left at three.
- *A word swiped* teaches neither: its keys were not hit.
- *A slip that is itself a word* ("if" for "of") is never changed, by either. The pairs offer it.

### 25.2 The second half: the pattern behind the pairs

**What is counted** (`words/Habits.kt`, `words/Lean.kt`, pure Kotlin): how often each letter was meant, and how often
this hand hit another key for it, left it out or typed it twice; how often a double letter was typed once; which two
neighbours were swapped; and how far off the middle of the keys the finger lands on average. One set for each keyboard and way of holding (`qwerty-upright`, `azerty-lying`, `-onehand`,
`-split`, `-floating`). Two languages on one keyboard share it: the slips are the finger's, not the language's.

**What makes a habit.** At least four times, and, at the low end of what so few counts can say, half as often again as
any hand does it and as this hand does it on the whole. A hurried hand that slips everywhere alike has none. A lean
counts from 150 touches (some thirty words), less twice its own uncertainty and a twelfth of a key. All counts fade: one part in 600 of a letter's counts goes
each time that letter is meant, so a habit given up is gone after some hundreds of that letter.

**Where it enters HeliBoard's choice**: twice, one line each in `Suggest.kt` (`android/edits_mistakes.py`, 6b).

1. *Before the engine scores*: each touch is moved back by what the hand is off. The engine weighs every letter by how
   near the finger came to its key, so a hand that always lands low is misread the same way every time; moved, a slip
   looks like the near miss it was. This is the only place where the touches still are touches.
2. *After it has scored*: a candidate that a habit explains gets more points, by how many times likelier the habit
   makes that slip, in the engine's own measure, and the list is put in order again. This is the only place where a
   letter left out, doubled or swapped can be weighed: the engine has one fixed cost for each and no way to be told
   another short of changing its C++.

HeliBoard's own rules then decide as ever whether the first word is good enough to correct to. Its native code is
untouched. **Three brakes** keep a habit from turning names into words. A candidate gets points only when habits explain
all of it: a guess on top of a habit gets none. A neighbouring key hit for its neighbour decides which word stands first,
not whether the keyboard corrects by itself: the engine weighs a near miss already. And a word whose touches were moved must be better than HeliBoard's
limit before the keyboard corrects by itself, by so much for each part of a key it was moved: moved touches make the
engine surer of everything, of a wrong guess too. Without them the same bench changed 7.4 unknown names in 100 where
HeliBoard changes 6.9; with them fewer than HeliBoard. What is held back is still first on the strip. *Not chosen*: changing the engine's costs (an edit of its C++ in a dozen places, for every user of the
library in the app, and no page could explain it); moving the keys' own middles in its proximity data (made once with
the keyboard, so nothing learnt would count until the keyboard was made again, nor would Forget).

**What it never does.** What was typed is a word in a dictionary in use, among the person's words or in any other
language switched on: nothing is moved and nothing weighed. That other language's words are looked up as sorted numbers (a few megabytes,
made in the background the first time a habit asks); until they are there nothing is done. No habit: both lines hand
back the very object they were given, and HeliBoard is HeliBoard.

**Learning** goes through the one gate the pairs have (`EuMistakes.committed`, inside HeliBoard's own learning): not a
password, a private field, a field without suggestions or one that asks not to be learnt from, not with personalised
suggestions off. A correction taken back teaches that what was typed was meant.

**The files**: `files/here/habits/<keyboard>-<holding>.csv`, lines like `letter,n,,412.000,` and `hit,n,m,38.500,`.
Counts of letters against letters, no word, no order, no time; a test holds the file to one letter a field. **They stay
on this phone.** The pairs and the words travel with "Carry with eusync"; these do not, whatever the switch says: they
are the habits of one hand on one phone, and on a tablet they would be wrong. The family door refuses anything outside
`carry/` (`FamilyDoorTest`). Not in HeliBoard's backup nor in a saved copy either; HeliBoard's Restore leaves them.

**The page**: Your words, under "Mistakes you often correct": "Keys you often miss" with one switch (on to start),
"You often hit m for n, about 1 time in 7", each with a switch and Forget, "You land a little low on the keys",
"Forget all of these", what is and is not kept. Forget and Forget all have Undo (§24).

**Japanese** is left alone. Rōmaji and the 12 keys go to Mozc and never reach Suggest or HeliBoard's learning: nothing
is counted there and nothing weighed. It does not fall out for free: Mozc takes kana, not touches.

**Swiping, sized and not built.** The swipe engine takes a path and a box for each key. The lean could be given to it by
moving the path (or the boxes) by the same offset: one line in `EuSwipe`, half a day with its desk test, but whether a
hand that taps low also swipes low is not known, and a wrong shift hurts every swipe. Left-out and swapped letters mean
nothing in a path. To be tried only with real swipes, on a phone, by someone who wants it.

**Decided (Jim, 2026-12-26)**: it learns from the start, on by default, and the switch to turn it off stays in plain sight
(`EuHabits.isOn`; it was built that way, and the early test version 37869a54 has it on). Learning from swipes waits until
after the test round.

### 25.3 What it is worth, measured

`android/tests/habits_bench.sh`, repeatable, no network: fifteen made-up hands, each in English on qwerty and French on
azerty, type made-up text; HeliBoard's own engine, compiled for the computer, answers with the app's dictionaries; the
rule for correcting is HeliBoard's. The words of the test are never among the words learnt from. One word in three of
the test is a name no dictionary has, typed right or not, to have enough of them to count. The rule was settled on
seeds 1, 2, 21, 22, 31 and 32 (an average for each letter was dropped: no gain, more names changed); the figures are of
seeds 41 and 42, looked at once, when nothing more was changed.

Slips put right, in 100 (of the slips that are no word themselves), HeliBoard today and with what was learnt:

| Hands | slips | today | 50 words | 200 | 500 | 1,000 | 2,500 | 5,000 |
|---|---|---|---|---|---|---|---|---|
| none (steady; hurried) | 1,298 | 85.7 | 85.7 | 85.7 | 85.7 | 85.7 | 85.7 | 85.7 |
| light (a little low; m for n now and then; 1 double letter in 8 once) | 1,154 | 86.7 | 86.7 | 86.7 | 86.7 | 86.7 | 86.7 | 86.8 |
| heavy (low; to the right; doubles once; a for e; e and i left out; swaps) | 4,761 | 84.9 | 84.9 | 85.4 | 85.6 | 85.7 | 86.4 | 86.6 |
| two habits (low and doubles; m for n and s for d) | 1,479 | 85.9 | 85.9 | 86.7 | 86.7 | 86.6 | 86.7 | 87.4 |

Names no dictionary has, typed right, changed to a word, in 100:

| Hands | names | today | 50 words | 200 | 500 | 1,000 | 2,500 | 5,000 |
|---|---|---|---|---|---|---|---|---|
| none | 7,104 | 7.3 | 7.3 (+0) | 7.3 (+0) | 7.3 (+0) | 7.3 (+0) | 7.3 (+0) | 7.3 (+0) |
| light | 11,177 | 6.8 | 6.8 (+0) | 6.9 (+3) | 6.9 (+1) | 6.8 (-1) | 6.8 (-1) | 6.9 (+1) |
| heavy | 21,192 | 6.3 | 6.3 (+0) | 6.2 (-21) | 6.2 (-29) | 6.2 (-34) | 6.2 (-32) | 6.2 (-33) |
| two habits | 7,246 | 5.8 | 5.8 (+0) | 5.8 (-4) | 5.7 (-10) | 5.7 (-11) | 5.7 (-10) | 5.7 (-10) |

A hand that changes after 1,000 words (low, then to the right; a for e, then i for o), each figure against today for the
hand it is then: slips put right 79.8 to 82.0 at 1,000, 92.2 to 92.2 at 1,500, 92.2 to 92.3 at 2,500, 92.2 to 92.2 at 5,000; names changed 5.9 to 6.0 at 1,000, 7.5 to 7.3 at 1,500, 7.5 to 6.6 at 5,000.

Hand by hand after 5,000 words, slips put right today > then, names changed today > then:

| Hand | English | French |
|---|---|---|
| steady | no slip; the same | no slip; the same |
| hurried | 86.5 > 86.5; 5.4 > 5.4 | 84.9 > 84.9; 6.3 > 6.3 |
| lands a little low | 92.6 > 92.6; 6.3 > 6.3 | 85.5 > 85.5; 6.7 > 6.7 |
| m for n now and then | 87.9 > 87.9; 6.8 > 6.8 | 85.3 > 85.3; 7.5 > 7.5 |
| double letters once, 1 in 8 | 84.7 > 85.3; 6.7 > 6.8 | 83.5 > 84.0; 6.9 > 6.9 |
| lands low | 91.7 > 93.1; 4.1 > 4.4 | 88.3 > 89.9; 5.5 > 5.5 |
| lands to the right | 94.5 > 94.4; 6.4 > 4.6 | 89.9 > 89.9; 7.2 > 6.0 |
| double letters once, 1 in 3 | 83.7 > 88.3; 6.4 > 6.6 | 83.3 > 84.0; 6.6 > 6.7 |
| a for e | 68.9 > 76.4; 7.1 > 7.1 | 53.7 > 61.1; 7.0 > 7.0 |
| leaves e and i out | 83.4 > 85.3; 6.7 > 6.7 | 76.8 > 77.7; 6.5 > 6.6 |
| swaps two letters | 88.3 > 88.3; 5.9 > 5.9 | 85.7 > 87.3; 6.7 > 6.7 |
| lands low, double letters once | 86.1 > 89.5; 5.3 > 5.2 | 81.9 > 84.1; 5.1 > 4.9 |
| m for n, s for d | 89.1 > 88.9; 5.7 > 5.6 | 86.0 > 86.0; 7.1 > 7.1 |
| low, then to the right (its second hand) | 94.5 > 94.3; 7.0 > 5.5 | 90.7 > 90.6; 7.6 > 5.6 |
| a for e, then i for o (its second hand) | 93.1 > 93.4; 7.6 > 7.5 | 89.8 > 90.1; 7.7 > 7.5 |

**Everybody together**, 10,324 slips and 53,699 names: slips put right **84.5 today, 85.3 after 500 words; 86.7 today,
87.7 after 5,000** (today's figure moves because two hands have become others); the right word first on the strip 90.3 and
91.0; changed to a wrong word 7.4 and 6.9. **Names changed 6.6 today, 6.5 after** (101 fewer). Of some 100,000 words typed
right that a dictionary knows, 4 were changed today and the same 4 after.

*Read plainly.* A hand with no habit gets today's keyboard to the word. A light habit gets next to nothing. A heavy one is
where it is worth having: a for e, double letters typed once, landing low; up to seven or eight slips more put right in
100. A hand that leans to the right gets fewer names changed and no more slips put right. After 50 words nothing differs;
a lean is seen within 200 words, a slip that is made often within 500 to 2,500, a rare one (double letters) only near
5,000. A habit that changes is unlearnt without harm. Names: no sort of hand loses; hand by hand the figures go up or
down by a few in 1,800, the most for a hand that lands low in English (4.1 to 4.4), which HeliBoard had trusted less.

*Speed* (the same computer): the engine needs some 2 to 4 ms for a word; weighing its 18 candidates adds 0.01 to 0.04 ms,
learning a word 0.02 ms, off the typing thread.

**What it does not show**: the people are made up, and their habits are of the kinds the rule looks for. A real hand may
have fewer, or others. The person's typing history and the pairs are left out of every arm, so on a phone, where they
too put words right, the difference will be smaller for the words one types every day. The bench says the machinery
works and does no harm; only weeks on a real phone say what it is worth to Jim.

### 25.4 Seen on the emulator, and what was not (2026-12-26)

Debug build, no network, made-up text. With `paople` and `nevar` typed some fifteen times (the keyboard putting most
right by itself), the file held `hit,e,a,6.891,` and the page "You often hit a for e, about 1 time in 3". Then, never
typed before: `gama sarves gardan styla` became game, serves, garden, style. The switch off, other words of the same
kind: `horsas lowar sida stata uppar` stood as horsas, lowar, soda, stats, uppar, the very words the bench says
HeliBoard makes of them, and nothing was counted while it was off. `wom`, backspace, `n`: the slip counted in both
places. Forty words typed low on the keys: "You land a little low on the keys". `zorbath`, a word nobody knows, was left alone. Forget
and Forget all, each with Undo: the file is what it was, to the digit; Forget all removes it. 38 letters in a password
field: nothing counted. The pair `wom → won` forgotten and taken back, its count kept. The settings opened from cold in 0.66 s
before and after (six times each, the middle one).

**The APK** (shrunk, as released; debug key): 43,307,013 to 43,335,685 bytes with §24 and this. `apk_test.py`: "apk good: no
network permission …". The release build itself has not been on the emulator, only the debug build of the same source.

**Not tried**: a real phone, a real hand; French on the emulator (the bench has it); lying down, one-handed, split and
floating (each its own file, by the code); two keyboards switched on, so the look-up of the other language's words; the
keyboard's speed on a slow phone; HeliBoard's own Restore with these files there.

**How Jim can try it**: type as usual for some days with Your words, "Keys you often miss" switched on (it is, to start).
Look there: does a line name a slip you know you make? Then type a word with that slip that you do not often type, and
see what the strip puts first; switch that one line off and type it again to compare. If a name is changed against
your will more often than before, say so, and switch the whole thing off meanwhile.


## 26. Coming from (2026-12-26)

Jim: "have different options for 'coming from' according to different devices and things so its always easy to switch to
eukeyboard from your muscle memory". One choice, **Coming from**, first in Appearance and on the last page of the
welcome, where it stands answered with "None of these". It took in the choice of two there was ("Key sizes and places to
start from"; what it stored is still read). People who already use eukeyboard are not asked.

**One table, never a stored value.** `fit/EuFrom.kt` holds for each keyboard a named set of settings HeliBoard has anyway
and the value each starts from, the row heights, the layouts of the bottom row and the signs, and for SwiftKey the small
sign on every letter. `fit/EuPrefs.kt` is handed out in place of the settings (one edit, `DeviceProtectedUtils`): for a
setting the person never set, it answers from the table. Nothing is written, so a person's own setting is never touched,
a backup holds only their own, and going back is exact. One more keyboard is some ten lines and, if it needs them, a
layout file.

**What is one's own is named.** With a start chosen, the row says which settings are the person's own and stay. "Follow it
in these too" puts them aside (`eu_from_aside`) and removes them; "Undo: my own settings again" gives them back, except one
set anew since.

| | None of these, Gboard | Samsung's | SwiftKey | the iPhone's |
|---|---|---|---|---|
| Known from | measured, §15 | memory | memory | memory |
| Row to row, at 411 dp | 59 dp | 53 dp, five rows | 56 dp | 56 dp |
| Number row | no | yes | no | no |
| Beside the space bar | , emoji (one language) . | , . | emoji , . | emoji |
| A held letter | digit, accents | accents | its small sign first | accents |
| Pages of signs | ours, as Gboard's | as Samsung's | HeliBoard's first page | as the iPhone's |
| Sliding on the space bar | caret | caret | next language | caret |
| Sliding from delete | takes words | nothing | takes words | nothing |
| Letter shown large | HeliBoard's start | yes | no | yes |
| Sound | no | no | no | yes |

The three from memory say so in the choice. Nothing was looked up, and nothing of another maker's is drawn or copied; their
names only say where a person comes from. On a narrower screen their rows shrink as Gboard's do; lying down every start has
Gboard's rows, because nobody here knows the others'. A tablet keeps HeliBoard's sizes in every start.

**Decided (Jim, 2026-12-26, "all recs good")**: he sends pictures of Samsung's keyboard when it suits him, and until then the
three stay "from memory, not measured"; the iPhone's leaves out comma and full stop beside the space bar (two spaces give
the full stop; Secondary layouts, Functional keys brings the two keys back); people who already use eukeyboard are not asked, it stands
under Appearance and in "what is new".

**Tests** (`EuFromTest`, JVM): every value is of the kind its setting has and one HeliBoard knows; a person's setting wins in
every start; none of these is today's start; choosing writes nothing; follow and Undo to the letter, also over two starts;
sizes inside the sliders and the rows as far apart as said; every layout reads; no start loses a sign of ASCII (it found the
iPhone's pages without a backtick: it is under a held ' now). Nine take-outs, each caught.

**Seen on the emulator (2026-12-27**, shrunk build, no network, 1080 x 2340 at 420): the welcome's last page with the choice
answered; all six starts upright, and None of these, Samsung's, SwiftKey's and the iPhone's lying down, with both pages of signs and a held e; two
spaces on the iPhone's gave "et. ". Gboard and None of these are the same picture, and so is None of these before and after
all the others. A number row switched on and off by hand is then the person's own: Samsung's named it and left it off,
"Follow it in these too" put it on, Undo took it off again, the same picture as before.

**Not tried**: a real phone; the sliding on the space bar and from delete, the click, the enlarged letter and the French
words on the screen; a hand that comes from Samsung's, SwiftKey or an iPhone. Lying down, Samsung's five rows left
only the upper edge of the text field to be seen on that screen; whether Samsung's does the same is not known. A number row
is one switch in Preferences.

## 27. Correcting, plainly (Jim's list of 2026-12-28)

`typing/EuCorrect.kt` holds the rules, `typing/EuTyping.kt` and `edits_typing.py` ask them. A letter beside the space bar
typed for the space is read as the space; every sign that is no letter corrects the word before it; each part of a word
with hyphens is looked at by itself. "Always correct this to that" is a sign at the end of a held suggestion
(`MistakeStore.always`). The rule for mistakes a person often corrects is now plain: corrected by hand often enough, the
keyboard corrects it; taken back, it is counted from nothing. A word kept where a sentence begins is kept in small letters.
Only the bin forgets a held word, and Undo puts back what HeliBoard's own forgetting did as well (`ForgetBack`). The
strip's line goes with the next key. Undo and Redo hold the strip as it is (`strip/EuToolbarHold.kt`, `edits_strip.py`).

### 27.1 French, which did not work (T41), and four more

**The cause, seen on the emulator on 2026/12/29 with the build before.** While the swipe engine for a language was still
being made, a swipe went on to HeliBoard's own code for swipes. That code needs Google's closed library, which is not in
the app and never will be; without it, it reads through a null pointer and the keyboard's process ends. Restarted, it
began reading the 670,922 French words again, at the lowest priority, and the next swipe ended it again. After every
update the list was read anew. Now a swipe never reaches that code; the list is named after its dictionary and kept
across updates; the lists of the other languages switched on are read ahead (`swipe/EuSwipe.kt`). A second possible
cause, found by reading and never seen: two readers copying one dictionary at once could leave a language without any.
It is now put in place whole (`edits_typing.py`).

The keyboard hidden goes back to the first language (`fit/EuBase.kt`), and the comma's hold has no language in it. A
contraction that is no word of the language without its apostrophe is always given it (`EuCorrect.apostrophe`). English
(Canada) reads the American dictionary beside the British one. The emoji page's bottom row is lower and its space bar
shorter (`edits_emoji.py`).

### 27.2 A letter for the space, and two slips (T66, T71; 2027/01/01)

**Why "seebyou" stayed.** The typing engine reads a letter as the space only while it trusts the language wholly (a
weight of 0.99 or more), and HeliBoard gives two dictionaries on one keyboard 0.85 to 0.925 each, always. English
(Canada) has read two since T15, as does English with French: there no word was ever split. On the bench 89 of 100 such
slips are put right with one dictionary and none with two. Now a dictionary counts whole unless the other language is
being typed (`edits_typing.py`, `getWeightForLocale`).

**The best guess** (`EuCorrect.guess`). For two slips the right word stood first nearly always, and HeliBoard did not
trust it. How readable the typed letters are now decides (`assets/euletters`, made from the app's own dictionaries by
`tests/correct_bench.sh -Dletters=1`): "wjrds" reads like nothing and needs little certainty; "zorbeth" may be a name
and needs more than before. Two words with one slip in one of them are split too. A word with a capital of its own keeps
the old rule. Only English and French have such a table; elsewhere words are split and nothing more is guessed.

`tests/correct_bench.sh`, on sentences the rule was not settled on, per hundred, before and now:

| | English | French, AZERTY | French, QWERTY |
|---|---|---|---|
| a letter for the space, right | 88.7, 89.7 | 83.5, 87.9 | 82.1, 86.1 |
| the same and one slip, right | 2.7, 68.1 | 4.0, 61.8 | 3.4, 57.6 |
| two neighbour keys, 4 to 7 letters, right | 49.5, 71.8 | 55.3, 73.5 | 54.1, 73.5 |
| of those, to a wrong word | 8.6, 11.4 | 12.4, 14.1 | 11.8, 14.7 |
| two slips of any kind, right | 25.0, 37.0 | 25.0, 38.1 | 23.2, 36.9 |
| one slip, right | 89.0, 89.0 | 83.7, 82.8 | 83.3, 83.7 |
| names in small letters, changed | 5.7, 4.9 | 1.3, 1.3 | 1.3, 1.3 |
| made-up names, changed | 9.1, 7.8 | 9.0, 7.9 | 8.8, 8.1 |
| chat words, changed | 7.2, 8.9 | 9.5, 11.4 | 12.4, 10.3 |

These are with one dictionary. With two, names in small letters were changed less before, since the engine looked less
far: 1.9 in a hundred in English and 8.1 of the made-up ones; there it is now as in the table. A right word is never
changed. In English the chat words lost are one, "tjrs". The rule takes 0.01 to 0.03 ms a word at the desk;
the engine takes about 1.7 ms a dictionary and word where it took 0.7 with two dictionaries, since it now looks fully.

### 27.3 An address, and the next word (T67, T73; 2027/01/01)

From the @ on, an address is one word being typed (`typing/EuAddress.kt`, `edits_address.py`): nothing in it is
corrected, split, given a capital or a space, and a name the keyboard had already corrected goes back to what was typed.
In a field for an address this holds from the first letter. An address typed whole is kept in `files/here/addresses.csv`,
never in HeliBoard's own history, and offered from its third letter, or from the first in a field for addresses.

Which word follows which is counted in `files/here/next.csv` (`words/NextWords.kt`, `words/EuNext.kt`), where HeliBoard
itself learns a word and nowhere else: no password, private or suggestion-free field, and nothing with personalised
suggestions off. A word that followed twice comes first; that it followed the same two words counts three times as much.
Both files are plain lines, stay on the phone, and eusync does not carry them. Your words lists them, each with Forget
and Undo; the bin above the keys forgets a word there too.

### 27.4 Keep it once, or for good (T72; 2027/01/01)

The word no dictionary knows stands at the caret, so the strip no longer says it again. In its place stand a tick (as
typed, this once) and the + (for good, as before), and the suggestions have the rest (`words/EuStrip.kt`).

### 27.5 Seen, and not seen (2027/01/01)

On the emulator once (debug build, no network, English (US), made-up words): "hellocworld", "goodnmorning", "thisbhouze"
and "goodnmornimg" became two words; "becaysr", "peooke", "yhibk", "momdnt" became because, people, think, moment;
"zorbeth", "Wjrds" and "eumeter" stood. An address stood as typed and was offered the next time; the tick and the +
each did their part; a next word was counted, listed, forgotten and brought back by Undo.

Not seen on a phone or an emulator, only on the bench, in tests or by reading: English (Canada) and two languages on
one keyboard; a field for addresses; that a password field teaches nothing; and four things mended after that walk, old
suggestions leaving the strip while an address is typed, "jo" of "jo.smith@" no longer counted as a next word, the page
adding up one pair of words, and Undo of the bin bringing a next word back. The speed of a key on a phone is not measured.
