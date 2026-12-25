# CLAUDE.md — eukeyboard

eukeyboard is the eu family's phone keyboard. **It is HeliBoard with a thin
layer of ours on top** (Jim, 2026-12-21, on docs/EUKEYBOARD.md: "go ahead with
all recs"). HeliBoard (github.com/HeliBorg/HeliBoard, GPL-3.0, by Helium314 and
contributors; itself built on Android's open keyboard, Apache-2.0) is the open
keyboard nearest Gboard that asks for no internet. The research, Jim's words,
the decisions and what is built: `docs/EUKEYBOARD.md`.

## The one rule

**HeliBoard stays the root. Everything of ours is a layer applied by script
(`android/apply.py`) over a pinned HeliBoard commit**, so their releases can be
followed: move the pin, run the script, mend what it names. Never edit the
HeliBoard tree by hand and leave it there: `apply.py` resets that tree first,
every time. A change belongs in `apply.py` (a named edit of HeliBoard's text,
its anchor counted) or in `android/layer/` (a file of our own, laid at the path
it takes in their tree).

Prefer what survives their updates: a file of ours and one line of theirs
pointing at it. Add beside what HeliBoard offers (our colour scheme sits beside
theirs, our words page beside their dictionary pages); taking something of
theirs away is Jim's call. Three things were taken away on his word (the doc's
decisions 2 and 5, and his yes of 2026-12-22): the loader for a closed swipe
library, the Contacts permission, and the door that opened a dictionary file
with the keyboard from outside (adding one from inside the settings stays).

## Unlike every other eu app

- **Not a Gradle module** of this repo. It is not in `settings.gradle.kts`.
  It shares no compiled code with the family: the tones are read from
  `eu-look/…/EuPalette.kt` by `apply.py` when the layer is laid, and two plain
  files of eu-common (`SafeFile.kt`, `CarryJournal.kt`) are copied in as source.
- **HeliBoard's source is NOT in this repo.** It lives beside it, at
  `~/Documents/GitHub/eukeyboard-heliboard/` (a clone, about 350 MB with build
  output, disposable, re-fetchable with `fetch.sh`). The swipe engine's source
  is a second clone, `~/Documents/GitHub/eukeyboard-swipe/`.
- **GPL-3.0.** The built app is HeliBoard's licence; every file of ours that
  is compiled into it says `GPL-3.0-only`. The swipe engine is MIT and its
  notice travels in the APK (`assets/euswipe/`).

## What must never ship

- **An internet permission, ever.** Not INTERNET, not ACCESS_NETWORK_STATE,
  nothing that reaches a network. `apply.py` stops if the manifest holds one,
  and `android/tests/apk_test.py` reads the built APK and fails on any
  permission outside its short list. A keyboard sees everything typed,
  passwords included: this is the promise the whole app stands on. Language
  files, the swipe model, anything fetched: by `fetch.sh` on the computer or by
  euinstaller, never by the keyboard.
- **A closed library.** HeliBoard can load Google's closed swipe library from
  a file the person supplies; here that loader is switched off (`JniUtils`) and
  its setting is gone. Swiping is done by the open engine in `libeuswipe.so`.
  `apk_test.py` fails on any native library it does not know.
- **Learning where it must not.** Nothing is counted or kept for a password
  field, an incognito field, or with personalised suggestions off. Our hooks
  sit inside the places where HeliBoard itself learns, which are not reached
  then; keep them there.
- **The words leaving by any road but the person's.** The words folder
  (`files/carry/words/`) is read and written only by the keyboard, and by
  eusync through the family door (`EuKeyboardFamilyProvider`): signature
  permission, eusync's package only, only while "Carry with eusync" is on, and
  only `words/<name>.jsonl` may be written. Never loosen a check there without
  a test for what it now lets through.
- **A copy the person did not make.** `android:allowBackup` is false (HeliBoard
  has it true): Android's backup would carry the learnt words, the typing
  history and the clipboard to an account or a computer. And nothing of ours
  is written to Android's shared personal dictionary, which every other
  keyboard and spell checker on the phone can read: the person's words reach
  the typing engine through a dictionary inside the app (`EuWordsDictionary`).
  `apk_test.py` fails a build with backup on, with a part open to other apps
  that it does not know by name, or with the family's permission at any level
  but signature. The hostile reading and what it changed: docs/EUKEYBOARD.md §13.
- **A debug build with real text.** HeliBoard's `--debug` kind logs what is
  typed. It is for the emulator and made-up words only.
- **Any mark but the chosen one.** The mark is **Q1** (`art/mark-Q1.xml`; Jim,
  2026-12-22, from `docs/marks/eukeyboard-candidates.png`). Do not wire another,
  and do not restyle it.
- **HeliBoard's name as ours, or a version without the credit.** The app is
  **eukeyboard**, lowercase. About keeps "Built on HeliBoard (GPL-3.0)", their
  licence text and the link to their source, as the GPL requires.

Also: public source or releases only under GitHub user **jimbonesgit**; Jim
runs the publish scripts himself. **Nothing is installed on a phone unless Jim
asks**; the build script only builds.

## Where the pins are

`android/apply.py`: `PIN_TAG` / `PIN` (HeliBoard **v4.2**), `SWIPE_PIN` (the
swipe engine: OpenSwipe by Destin Moss, MIT, as kept in
LeanBitLab/LeanType-Swipe-Plugin), `MODEL_SHA256` (the swipe model, MIT,
2.1 MB). `fetch.sh` holds the same pins and the model's address.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Clones HeliBoard and the swipe engine beside this repo at their pins and checks their licences. `fetch.sh --model` also downloads the swipe model (one file, from huggingface.co, checked by sha256) and `fetch.sh --mozc` the tools Mozc is built with (bazelisk, the Android NDK): both were run once on Jim's word (2026-12-22); **run either again only on his word**. The same holds for `fetch.sh --emoji` (the names emoji are searched by, English and French, two files; run once on his word, 2026-12-24) and `fetch.sh --french` (the French dictionary with next-word data, one file; run once on his word, 2026-12-25). Nothing in the built app ever fetches anything. |
| `android/apply.py` | **The layer.** Resets the HeliBoard tree to the pin, makes each named edit, lays `android/layer/`, copies the swipe engine's source and its licences in, the model too when it is there. Fails loudly, naming the edit, if HeliBoard moved the text an edit expects. |
| `android/layer/app/src/main/java/com/eumeter/eukeyboard/swipe/` | `EuSwipe` (the open swipe engine: word lists from the bundled dictionaries and the person's words, made in the background per layout) and its JNI face. Native side: `layer/app/src/main/jni/euswipe/`. |
| `android/layer/app/src/main/java/com/eumeter/eukeyboard/words/` | **The person's words.** `WordStore` (the rules and the plain files, pure Kotlin, tested on the JVM), `EuWords` (the keyboard's side: counted, kept, forgotten, given to the engine), `EuStrip` (the + on the strip: keep for good in one press), `WordsScreen` (Settings › Your words), `EuKeyboardFamilyProvider` (the family door for eusync). |
| `android/layer/app/src/main/java/com/eumeter/eukeyboard/look/` | The family's tones for the settings pages. The keys' colours are the "eumeter" scheme `apply.py` adds beside HeliBoard's. |
| `android/layer/app/src/test/` | JVM tests of our rules, made-up words only. |
| `android/build.sh` | Lays the layer, runs our JVM tests, builds → `android/out/eukeyboard.apk` (not in git), then `tests/apk_test.py`. Runs under `scripts/eu-run --heavy` by itself. `--release` signs the family's way (`scripts/release/family-sign.sh`). |
| `android/mozc-build.sh`, `MOZC_PIN` | Builds Mozc (Japanese) at its pin from the clone beside this repo, under `scripts/eu-run --heavy`, into `../eukeyboard-mozc-out/` (`libmozc.so`, `mozc.data`, licences); `--host` builds Mozc's own session tool for the desk tests. A release build stops without it. |
| `android/layer/app/src/main/java/com/eumeter/eukeyboard/japanese/` | Japanese: the client of Mozc, the two keyboards (rōmaji, 12 keys), composing text and the candidates row. Plan and what was typed: `docs/EUKEYBOARD.md` §10. |
| `android/tests/swipe_desk.sh`, `android/tests/mozc_desk.sh` | Desk tests: the swipe engine with the model as the keyboard reads it; Mozc's session tool with scenarios of ours. Made-up input only. |
| `android/tests/apk_test.py` | Reads the built APK: no network permission, no Contacts, only known native libraries, the licences and the English and French dictionaries inside. |
| `art/mark-Q1.xml`, `android/icon/`, `android/make_icon.py` | The mark (Q1) and its launcher pictures (run by hand). |

## Updating to a new HeliBoard release

1. `eukeyboard/fetch.sh` (new tags).
2. Read their `LICENSE` and README again if either changed since the pin.
   `apply.py` stops if `LICENSE` is no longer GPL version 3.
3. Set `PIN_TAG` and `PIN` in `android/apply.py` and `fetch.sh`.
4. `eukeyboard/android/build.sh`. Each edit that no longer finds its text
   stops the build by name: look at what HeliBoard changed there and mend that
   edit. Never loosen an edit just to make it pass. If upstream has merged its
   own swipe library or Japanese input, read docs/EUKEYBOARD.md before keeping
   ours beside it.

## Building

    eukeyboard/android/build.sh            # debug key
    eukeyboard/android/build.sh --release  # the family's release signing

Needs JDK 21 (or 17) under `~/.gradle/jdks`, the Android SDK with platform 37
and an NDK (HeliBoard names 28.0.13004108; the newest installed is used when
that one is absent). **Never run Gradle in the HeliBoard tree outside
`build.sh`**, and never two builds at once: the script waits its turn in the
family's one build queue.
