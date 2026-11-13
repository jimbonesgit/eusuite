# CLAUDE.md — eubrowser

eubrowser is the eu family's web browser. **It is Firefox with a thin layer
of ours on top — nothing more** (Jim, 2026-11-13: "just the top layer is
more than enough"). It starts as plain Firefox and is customised only as
Jim asks for changes.

## The one rule

**Never modify, patch or compile Firefox's engine.** Everything of ours is a
layer laid over what Mozilla ships. That is what keeps Firefox's security
updates automatic (desktop) or one command (Android). A change that cannot
be made in the layer needs Jim's sign-off before anything else.

## Unlike every other eu app

- **Not a Gradle module** of this repo. It is not in `settings.gradle.kts`
  and shares no code with eumeter, `:ui-core` or `:core-sync`.
- **It has internet, obviously.** eumeter's no-internet rule is about
  eumeter; eubrowser is its own app and talks to none of the family.
- **Firefox's source is NOT in this repo.** It lives beside it, at
  `~/Documents/GitHub/eubrowser-firefox/` (source tree, Mozilla's build
  toolchain, build output — ~25 GB, disposable, re-fetchable). This folder
  holds only our layer and the scripts that apply it.
- Nothing we ship may be called "Firefox" or carry its logo (Mozilla's
  trademarks). The name is **eubrowser**, lowercase, like the family.

## What is where

| Path | What |
|---|---|
| `desktop/install.sh` | Installs for this user, no sudo. Downloads Mozilla's Firefox once (checksum-verified) into `~/.local/share/eubrowser/firefox`; rerun to lay a changed layer. |
| `desktop/eubrowser` | The launcher (`~/.local/bin/eubrowser`). Re-lays the layer on every start, then runs Firefox with eubrowser's own profile, name and icon. |
| `desktop/layer/` | **The desktop customisations.** `eubrowser.cfg` (default/locked settings), `policies.json` (Firefox enterprise policies), `chrome/eubrowser-chrome.css` (the browser's interface), `chrome/eubrowser-content.css` (pages). The person's own `userChrome.css`/`userContent.css` are theirs — the launcher only adds one `@import` line to them. |
| `desktop/carry_over.py` | **The one-time carry-over from Firefox.** First open asks once whether to copy the person's Firefox profile (bookmarks, logins, extensions, settings) into eubrowser's own; after that the two diverge. Closed without answering = asked again next start. Later: app-menu action “Bring over from Firefox…”. Never deletes; never writes to Firefox. Android has no equivalent — there it is signing into the Mozilla account. |
| `android/apply.py` | **The Android customisations.** Resets Firefox's Android app source to what Mozilla shipped, then makes each named edit (app id `com.eumeter.eubrowser`, name, icon…). Fails loudly if a Firefox release moved the text an edit expects. |
| `docs/improvements.md` | **What eubrowser improves over Firefox**: what is applied, what waits on Jim, what was researched and rejected (with the exact setting names). Read before adding any setting; update it when one is added. |
| `art/` | The mark. `mark.xml` is THE chosen mark (B2, Jim 2026-11-13: wire globe, six dots swinging by); `build_icon.py` turns it into desktop icons and the Android launcher icon. `candidates*.py` + `family-sheet*.png` are the rounds Jim picks from. |

## How updates work

- **Desktop:** Firefox's own updater replaces the engine in the background,
  signed by Mozilla. We do nothing. The launcher re-lays the layer each
  start, so an update can never drop it.
- **Android:** check out the new `FIREFOX-ANDROID_<version>_RELEASE` tag in
  `eubrowser-firefox/src`, run `android/apply.py`, build. The engine comes
  prebuilt from Mozilla (artifact mode); only the app layer is compiled.

## Making a change Jim asks for

- **Invisible vs visible.** Improvements must not change base behaviour: a
  person coming from Firefox should notice only that annoyances are gone.
  Invisible fixes are changeable defaults (`defaultPref`), never locks and
  never `policies.json` (any policy makes Firefox say it is "managed by your
  organization"). Anything a person would notice needs Jim's yes.

- Desktop: edit `desktop/layer/`, run `desktop/install.sh`, restart eubrowser.
- Android: add a named `edit(...)` (or an overlaid resource) to
  `android/apply.py`. Never hand-edit the tree in `eubrowser-firefox/src` —
  the next `apply.py` wipes it.
- Keep the two in step where a change makes sense on both: they are a pair.

## Building and installing

- Desktop: `desktop/install.sh` (also run by the repo's `install-desktop.sh`).
- Android: `android/build.sh` → `android/out/eubrowser.apk` (~20 min; signed
  with the family key from `keystore.properties`). The repo's
  `install-phone.sh` installs that last build and never rebuilds it.

## State

See the "eubrowser" memory for what is built and verified so far.
