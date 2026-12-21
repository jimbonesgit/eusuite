# eukeyboard — research and a proposal

Status: **started (2026-12-21).** Jim read the research below the same day and
said "go ahead with all recs": the ten decisions of §4 are decided as
recommended (§6). `eukeyboard/` now stands as a layer over HeliBoard v4.2 and
builds an APK: tap and swipe typing in English and French, swiping by an open
engine, the person's words as plain files with Keep in one press, Forget and a
page of them, the family door for eusync. **Japanese is not built. Nothing has
been tried on a real phone, and nobody has typed on it for a day yet.** What
is built, how it was tested and what is not known: §7 to §11. The research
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
   unreasonable. Not started (§10).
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
    tone, one icon, dots). **Q1 stands in** as the launcher icon until he
    picks, as U1 does for eumusic.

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
  start with the phone, read and write Android's personal dictionary.
- **The family look**: a colour scheme "eumeter" (eu-look's tones, read when
  the layer is laid) is the default by day and by night, beside every scheme
  HeliBoard has; the settings pages are dark by default in the same tones.
  Amber is used once: the + beside a new word.
- **English and French**: HeliBoard's own dictionaries for French, English
  (US) and English (UK) are in the APK (and fifteen other languages'); nothing
  is downloaded. Typing both without switching is HeliBoard's "multilingual
  typing", set per layout in Languages & Layouts.
- **Swiping**: §8.
- **The person's words**: §9.
- **In the family**: a row in CLAUDE.md, `EuApps.EUKEYBOARD`, eu-seam's
  package list (so eusync can see it), `install-phone.sh eukeyboard`, the
  release's list of layer apps, a store page.

What HeliBoard had that eukeyboard does not: loading a closed swipe library
from a file, names from contacts. Everything else of theirs is there,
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

**The model, and why this build has none.** OpenSwipe also has a small trained
model (2.1 MB, MIT, trained on FUTO's MIT set of real swipes; English, French,
German, Spanish) that re-orders the shape matches. It is one file on
huggingface.co. The brief for this work allowed fetching source by git clone
and no other network use, so **it was not downloaded: every figure below and
the APK built today are shape alone.** `eukeyboard/fetch.sh --model` fetches
it (checked by sha256), and the next build puts it in; the app says which it
has at the foot of Your words. Whether to do that is Jim's (§12).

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
sentence can. HeliBoard's sentence context (which word follows which) is
**not** given to this engine yet: the suggestions after a swipe are ordered by
shape and frequency only. That is the first thing to add, and the likeliest
reason it will feel worse than Gboard in French. Stage 0's fair comparison of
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

**The rule** (`WordStore`, pure Kotlin, 17 JVM tests with made-up words):

- A word no dictionary knows, typed and left standing, is a candidate. At the
  third time (the setting) it is learnt: offered, swipeable, no longer
  corrected.
- Deleting or correcting it afterwards counts against it; a candidate at
  nothing leaves no line.
- **Keep** makes it `kept` at once, under no language (a name belongs to all).
- **Forget** makes it `forgotten`: not offered, and not relearnt by any device
  that reads the line. Typing it again three times starts it again.
- Several devices' files read together: what a person decided (kept,
  forgotten) beats what a keyboard observed; the newer decision wins; counts
  take the largest, never the sum, so reading a file twice changes nothing.
- A word the keyboard capitalised by itself counts only toward a word already
  seen, never starts one.

**In the keyboard.**

- *Keep in one press*: when the word being typed is unknown, the strip above
  the keys begins with a button of its own, an amber + and the word. Press
  it: kept, and put in the text as typed. The suggestions beside it do what
  they always did. (When HeliBoard is about to correct the word it shows the
  typed word too, so it is there twice and the strip is crowded: to tidy.)
- *Forget*: HeliBoard's long-press on a suggestion and its bin, which now
  also writes `forgotten` for a word of the person's.
- *Settings › Your words*: kept, learnt, seen and forgotten, newest first in
  each, with the count, the language and the last day; Keep and Forget on
  each; one field that searches and adds by hand; the learn-after number; the
  Carry with eusync switch; the file this phone writes; what the swipe engine
  has.
- *The engine's copy*: a kept or learnt word is also written to Android's own
  personal dictionary, which is where HeliBoard's typing engine reads personal
  words. The files are the record; that is the cache.
- *Not learnt*: password fields, incognito, personalised suggestions off. The
  hooks sit inside HeliBoard's own learning, which is not reached then.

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
4. Not built: eusafe's sealed backup of this folder; "Save a copy" / "Bring in
   a copy" for use without eusync (HeliBoard's own backup of its settings and
   learnt history is still there meanwhile).

**Not built of §3.4**: `pairs.csv` (which word follows which stays in
HeliBoard's own binary history, on the device only); undo after Forget; "one
letter from a common word needs more evidence"; bringing in Gboard's exported
dictionary; HeliBoard's history as a cache rebuilt from our files (it is still
its own, beside ours).

## 10. Japanese: not built

Nothing of Japanese is in the build: no layout, no conversion. HeliBoard v4.2
has none to start from. Mozc needs a Bazel build and a session protocol
between keyboard and engine, composing text shown while a word is being
converted, and 12-key keys HeliBoard does not have; that is a stage of its
own and was not begun in the first evening. Found while looking: LeanBitLab's
CJK plugin (GPL-3.0) does romaji to kana to kanji from an SKK dictionary in
about 10 MB, a third route beside Mozc and Sumire, lighter than both and
weaker than Mozc on sentences (their words; not tried). Until then Japanese
needs another keyboard beside this one, switched with the globe key.

## 11. How it was tested, and what was never tried

**On the desk** (2026-12-21 and the night after):

- `eukeyboard/android/build.sh` builds the APK from a clean layer: HeliBoard
  v4.2 with every named edit applied, the swipe engine compiled by the NDK for
  four processor kinds, shrunk, signed. It carries the family's one version
  number (2026122100).
- 20 JVM tests of our own rules pass in HeliBoard's test run: 17 of the words
  store (a typo typed once is not learnt; three uses learn; keep is at once
  and for every language; forget holds on another device; reading files twice
  or in any order changes nothing; a torn or lying line is skipped; a long
  file is written down), 3 of the family door's checks (only a words file may
  be named; no path steps outside; a write in flight is not listed).
- `apk_test.py` on the built APK: no network permission, no Contacts, five
  permissions in all, only known native libraries, the licences and the
  English and French dictionaries inside, the family's version number.
- eu-common's tests and the desktop's family-marks test pass with eukeyboard
  in the app list; `store/build.py` says the store is good.

**On an emulator** (Pixel 8 image, network off, the keyboard chosen as the
input method, made-up words; ended afterwards):

- Settings open in the family's tones; About carries the credit and licence.
- Tapping types, with suggestions. Swiping types: eight common English words
  swiped along straight ideal paths gave seven right first time and the
  eighth was cut off by the field's length, not misread; "hello" twice. The
  page said "159298 words, by shape alone".
- An unknown word shows the amber + button; one press kept it, put it in the
  text, and it stood under "Kept by you" at once. Typed again it was not
  corrected. A second word typed three times stood under "Learnt"; a third
  typed once under "Seen, not yet learnt". Keep from the page's field worked.
- The store's three pictures are from that run.

**Never tried at all:**

- **A real phone, and a real thumb.** Everything about how typing and swiping
  feel, how fast the engine is made on first use, memory, battery, the lock
  screen, other apps' text fields, autocorrect in French.
- **French and both languages together** on any device: the dictionaries are
  in the APK and the desk bench swiped French, but no French word was typed
  or swiped in the app.
- **Forget from the strip's bin**, the learn-after setting changed, a password
  or incognito field (reasoned from HeliBoard's code, not watched).
- **The family door with a real eusync**: only its checks are tested. No
  second device, no carry, no reconcile after a carry.
- **The release signing** (`build.sh --release`) and installing over an older
  build; `install-phone.sh eukeyboard` (it has never been run).
- **The swipe model**: no build has had it.
- A hostile reading of the layer by fresh eyes, which a keyboard deserves
  before it is his daily one (§3.5).

## 12. Still Jim's to decide

1. **The swipe model**: may `eukeyboard/fetch.sh --model` download one 2.1 MB
   file from huggingface.co (MIT, its sha256 pinned) to the computer, to be
   built into the app? Recommended: yes. Its makers' figures on real swipes
   (91.5% English, 68% French) are with it; without it nobody has measured
   real swipes at all. It is fetched once by hand on the computer, never by
   the keyboard.
2. **The mark**: which of Q1 to Q6 (`docs/marks/eukeyboard-candidates.png`)?
   No recommendation: it is his eye.
3. **Where the words files live before the phone is first unlocked.**
   HeliBoard keeps everything in storage that is readable before the first
   unlock after a restart (so the keyboard works on the lock screen), and the
   words files are there too. Moving them to storage that opens only after
   unlock means no personal words on the lock screen's password field, which
   is no loss. Recommended: move them; it was not done today because Android
   gives no public way to reach that storage from an app set up as HeliBoard
   is, and it needs care.
4. **The fifteen other dictionaries HeliBoard bundles** (German, Spanish,
   Russian and so on, about 20 MB together): keep them, or only English and
   French with the rest as files to add? Recommended: keep; taking away is
   easy later.
5. **The motto** in the family's app list is "know thy words". His to change.
