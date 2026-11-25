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
  eumeter; eubrowser is its own app. It talks to the family in exactly three
  places, all opt-in: the eumeter outbox (below), **filling logins from
  eusafe** (Jim, 2026-11-15: "for browser this is the only way and we
  absolutely do want" — no Firefox extension is planned), and **sending for
  eumessages** through a messenger's own page (below). Everything else in
  the family stays independent.
- **Firefox's source is NOT in this repo.** It lives beside it, at
  `~/Documents/GitHub/eubrowser-firefox/` (source tree, Mozilla's build
  toolchain, build output — ~25 GB, disposable, re-fetchable). This folder
  holds only our layer and the scripts that apply it.
- Nothing we ship may be called "Firefox" or carry its logo (Mozilla's
  trademarks). The name is **eubrowser**, lowercase, like the family.

## What is where

| Path | What |
|---|---|
| `desktop/install.sh` | Installs for this user, no sudo. Downloads Mozilla's Firefox once (checksum-verified, by `scripts/mozilla-engine.sh`, which eumail's desktop shares) into `~/.local/share/eubrowser/firefox`; rerun to lay a changed layer. |
| `desktop/eubrowser` | The launcher (`~/.local/bin/eubrowser`). Re-lays the layer on every start, then runs Firefox with eubrowser's own profile, name and icon. |
| `desktop/layer/` | **The desktop customisations.** `eubrowser.cfg` (default/locked settings), `policies.json` (Firefox enterprise policies), `chrome/eubrowser-chrome.css` (the browser's interface), `chrome/eubrowser-content.css` (pages). The person's own `userChrome.css`/`userContent.css` are theirs — the launcher only adds one `@import` line to them. |
| `desktop/carry_over.py` | **The one-time carry-over from Firefox.** First open asks once whether to copy the person's Firefox profile (bookmarks, logins, extensions, settings) into eubrowser's own; after that the two diverge. Closed without answering = asked again next start. Asked for later from the app menu or Tools (“Bring over from Firefox…”: eubrowser closes, the carry-over asks, eubrowser opens again) or the launcher icon's right-click. Never deletes; never writes to Firefox. Android has no equivalent — there it is signing into the Mozilla account. |
| `desktop/layer/options.json` + `desktop/eubrowser_options.py` | **Every eubrowser switch, one list and one window** (app menu › “eubrowser options…”). A visible change is added HERE as a switch (one JSON entry: title, what it does, the Firefox settings it sets), never as a default. ON writes the settings as the person's own; OFF clears them; applied at the next start through `eubrowser.cfg`. The window reads the real profile, so it always shows what is set. A switch's ON value must differ from the default. |
| `desktop/layer/menu/` | **eubrowser's own actions in the browser's menus** (Jim, 2026-11-21): `EubrowserMenu.sys.mjs` adds “eubrowser options…”, “Bring over from Firefox…”, “Add an ad blocker…” to the app menu (under Settings) and to Tools; the launcher icon's right-click keeps them. Loaded like the eusafe module; only in windows the launcher started (`EUBROWSER_LAUNCHER`), so never in eumessages' instance. docs/improvements.md. |
| `desktop/layer/newtab/` | **The new tab: the person's own sites and bookmarks as a grid they arrange** (Jim, 2026-11-22: "home made eusuite style grid with familiar bookmarks … either frequent sites or pinned sites if pinned"; nothing of Mozilla's stories or weather, ever). Our own page (`newtab.html/.css/.js`, rules in `grid.mjs`) behind Firefox's own new-tab door (`AboutNewTab.newTabURL`), fed by `EubrowserNewtab.sys.mjs` + its actor pair; loaded like the eusafe module. **The default** (`defaultPref("eubrowser.newtab.grid", true)` in `eubrowser.cfg`); the switch "Firefox's own new tab" turns it off, "Blank new tab" still gives a blank one. Sites are tiles (pinned keep their place, most visited fill the rest; right-click / hold / "…" = Pin, Edit, Open in new or private window, Copy address, Dismiss with Undo; drag onto a place pins there; "Place on the page" or, while arranging, dragging its icon out makes a site a tile of its own, kept in our arrangement and not in Firefox's pinned list); Firefox's pinned search shortcuts ("@google") are shown and start a search; bookmarks start at the toolbar, folders open in place; a hold elsewhere arranges. Pins and dismissals live in Firefox's own lists (`NewTabUtils.pinnedLinks` / `blockedLinks`). The page is untrusted: every request is checked browser-side (`cleanSite`, `cleanPlace`). No network. All in docs/improvements.md. Browser side run only headless on a copy of the engine; not yet seen on a real screen. |
| `desktop/tests/newtab_grid_test.mjs`, `newtab_page_test.sh` (+`.html`), `newtab_browser_test.py` (+`NewtabSelfTest.sys.mjs`) | The rules (any Node); the real page in headless Chrome with a stand-in browser side (`…page_test.html?show` to look at it); the browser side on a COPY of the engine with a temporary profile (pin, edit, dismiss, bookmarks, windows; the "Firefox's own new tab" run is the control). |
| `desktop/eumeter_outbox.py` | **The hand-off to eumeter.** Opt-in only (eumeter writes `request.json`); exports raw rows of the person's own browsing data (visits, downloads, bookmarks, sessions, tracker counts) to an outbox that eumeter imports. Its docstring defines the protocol; `docs/eumeter-data.md` has the principle, the state and the catalogue. |
| `desktop/layer/eulock/` | **Filling logins from eusafe** (docs/EUSAFE.md, the 1Password model). `EulockFill.sys.mjs` (talks to eusafe's socket, toolbar button, Ctrl+\\, the menu, the save bar) + the page actor pair. Loaded by `eubrowser.cfg`, which `autoconfig.js` makes privileged (`general.config.sandbox_enabled` false — the one extension-like door the layer has; the engine is untouched). Laid beside the engine by the launcher (page processes may read only there). Inert unless the "Fill logins from eusafe" switch is on. The actor is `safeForUntrustedWebProcess`: the address used to match, fill and save is always the browser's own, never the page process's. |
| `desktop/layer/autofill/` | **Filling addresses and cards without overwriting** (Jim, 2026-11-24). Wraps Firefox's own page-side fill at run time: only empty fields (and the same group's earlier fill) are touched, a choice of how much in the list (Everything empty · Only the address · Only this field), Undo last fill. Default on; "Firefox's own form filling" (options) is stock; a moved hook = stock, logged. Tested by `tests/autofill_test.py`. docs/improvements.md. |
| `desktop/layer/eumessages/` | **Sending for eumessages** (2026-11-16; Jim: eumessages may run "its own small instance of eubrowser otherwise hidden that just runs whatsapp web" — the launcher's `--for-eumessages <profile> [--headless] <address>` mode starts exactly that, on eumessages' own profile, where alone the switch is on). `EumessagesWeb.sys.mjs` asks eumessages-desktop's socket (`$XDG_RUNTIME_DIR/eumessages/web.sock`) for work; `EumessagesWebChild.sys.mjs` opens the named conversation on the page, types the person's text into its box and presses Send, refusing rather than risking the wrong conversation. Every selector for the page sits in the `P` object at the top of the child — mend there when the page changes. Loaded like the eusafe module; inert unless the "Send from eumessages" switch is on. **Never run against a real signed-in page yet.** |
| `desktop/tests/eumessages_send_test.py` | Headless end-to-end test of that against a STAND-IN page (plumbing and refusal rules only; says nothing about the real page's shape). |
| `desktop/tests/eulock_fill_test.py` | Headless end-to-end test of the eusafe filling, on a COPY of the engine with a temporary profile (never your install or profile): fake eusafe by default; `--runtime` uses a real one (`EULOCK_E2E=1 … :eusafe-desktop:test --tests '*EubrowserEndToEnd*'`). |
| `android/layer/home/EubrowserHomeGrid.kt` | **The phone's home grid** (Jim, 2026-11-22: "a simple eusuite style grid"): OUR Compose file, laid by `apply.py` into Fenix's source, shown where Firefox's shortcuts section was (the upstream edit is the call's name + one import in `Homepage.kt`). Pinned then most-visited sites as family tiles; hold a tile = menu, hold empty grid space = arrange (move, take off, add back / a bookmark / a site, suggested arrangement, undo). The other home sections start off (their switches stay). `EUBROWSER_HOME_GRID=0` lays without it. Built; never run on a phone. |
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
- Android: `android/build.sh` → `android/out/eubrowser.apk` (~20 min). Signed
  with the same key as the family's other phone builds: the debug key by
  default (what `install-phone.sh` installs for every app), the release key
  from `keystore.properties` with `--release`. Since 2026-11-18; before that
  it always took the release key, so a phone holding that older build needs
  one uninstall before the new one goes on. The repo's `install-phone.sh`
  installs that last build and never rebuilds it.

## State

See the "eubrowser" memory for what is built and verified so far.
