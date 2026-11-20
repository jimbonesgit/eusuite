# CLAUDE.md — eumail

eumail is the eu family's mail app. **It is Thunderbird for Android with a
thin layer of ours — built the way eubrowser is built from Firefox** (Jim,
2026-11-20: "eumail would start nice and simple as just thunderbird, with
eumeter retheming and suite integration where it can be done nicely").
Plan, stages and the design walk-through: `docs/EUMAIL.md`.

## The one rule

**Upstream's code stays upstream's.** Everything of ours is a layer laid by
`android/apply.py`: new files beside theirs (LAYER-ONLY), or small named
edits to theirs (PATCHES), each failing loudly when a release moves its
text. The patch set stays small and rebaseable; a change that needs more
than a few lines of upstream code needs Jim's sign-off first. That is
what keeps taking a new Thunderbird release one command.

## Unlike most eu apps

- **Not a Gradle module** of this repo; not in `settings.gradle.kts`.
- **Thunderbird's source is NOT in this repo.** `fetch.sh` (run by Jim)
  puts it beside the repo at `~/Documents/GitHub/eumail-thunderbird/src`,
  at a release tag. Disposable and re-fetchable. Never hand-edit that tree:
  the next `apply.py` resets it.
- **It has internet, obviously** (it is a mail client).
- Nothing we ship may be called "Thunderbird" or carry its logo (MZLA's
  trademarks): the name is **eumail**, lowercase; the mark is a placeholder
  until Jim picks one from the candidate sheet
  (`art/mark-candidates.png`, M1–M8 beside the family; round 2 around
  Jim's favourites M4 + M8: `art/mark-candidates-2.png`, M9–M16; **mark:
  candidates made 2026-11-20 — Jim picks**; the pick's `art/mark-Mn.xml` then
  replaces `android/layer/res/drawable/eu_mark_placeholder.xml`). Texts that speak truly of Thunderbird (its
  authors, its desktop program, donating to it) keep the name
  (`KEEP_THUNDERBIRD` / `KEEP_PREFIXES` / `KEEP_MODULES` in apply.py).
- **Never force a family app** (Jim, 2026-11-20): attachments, files and
  links open with the person's own choice (the system chooser / their
  default). euview, eufiles, eubrowser are options among the others,
  never the route.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Fetches/moves Thunderbird for Android's source beside the repo (newest release tag, or the one named). |
| `android/apply.py` | **The layer.** Resets the tree to upstream, then: app id `com.eumeter.eumail`, name, client name sent to servers, the family colours (XML overlay + Compose patch), the family seam provider + links, the placeholder mark. Each change named and marked LAYER-ONLY or PATCH in its docstring. |
| `android/layer/` | The layer's own files: `kotlin/EumailFamilyProvider.kt` (the seam: accounts, inbox, search — read-only), `kotlin/EumailLinkActivity.kt` (eu://eumail/thread, reply, compose), the placeholder mark. |
| `android/build.sh` | Lays the layer, builds Thunderbird's release, signs with the family key → `android/out/eumail.apk`. |
| `art/` | Mark candidates: `candidates.py` (the source; run it to regenerate) writes the sheets `mark-candidates.svg/.png` (round 1: M1–M8) and `mark-candidates-2.svg/.png` (round 2: M4 + M8 for reference, M9–M16 = M8's outline with the flap open and/or in smaller equal dots), each showing the family, the candidates large and at 48/32/24 px, and each beside the family, and each candidate as `mark-Mn.xml` (vector drawable) + `mark-Mn-512.png`. None wired in. |

## The seam (what the family may ask)

`com.eumeter.eumail.family`, FAMILY_SEAM (signature): `hello`, `accounts`,
`inbox`, `search` — read-only, JSON in a Bundle (shape in the provider's
doc comment and in eumessages' `MailView.kt`, which reads it). Opening,
replying and writing are eu:// links. eumessages keeps no copy of mail.

## State

Written 2026-11-20 against Thunderbird for Android main at
2d881297d9 (2026-11-19). `apply.py` was run against that tree and laid
cleanly; **eumail has never been BUILT or run** (Thunderbird's build is
large and needs its own JDK; the layer's Kotlin was never compiled).
