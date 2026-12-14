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
| `desktop/install.sh` | Installs for this user, no sudo. Downloads Mozilla's Firefox once (checksum-verified, by `scripts/mozilla-engine.sh`, which eumail's desktop shares) into `~/.local/share/eubrowser/firefox`; rerun to lay a changed layer. A running eubrowser (or eumessages' unseen instance) is left alone: what changed waits in `~/.local/share/eubrowser/next` and the launcher puts it in place at the next start with nothing of eubrowser's running (`eubrowser --apply-pending`; docs/DESKTOP_UPDATES.md). |
| `desktop/eubrowser` | The launcher (`~/.local/bin/eubrowser`). Re-lays the layer on every start, then runs Firefox with eubrowser's own profile, name and icon. |
| `desktop/layer/` | **The desktop customisations.** `eubrowser.cfg` (default/locked settings), `policies.json` (Firefox enterprise policies), `chrome/eubrowser-chrome.css` (the browser's interface), `chrome/eubrowser-content.css` (pages). The person's own `userChrome.css`/`userContent.css` are theirs — the launcher only adds one `@import` line to them. **Nothing first-run** (2026-12-02): a fresh profile opens straight on its page — Mozilla's Terms of Use modal (`termsofuse.bypassNotification`; it stood invisibly over the toolbar and ate the clicks meant for Back), its spotlights/callouts/infobars (the ASRouter providers off) and the Firefox View tour are off by default; checked in a private test desktop with a fresh profile. Re-check after an engine jump: Mozilla moves first-run behind new names (docs/improvements.md). |
| `desktop/carry_over.py` | **The one-time carry-over from Firefox.** First open asks once whether to copy the person's Firefox profile (bookmarks, logins, extensions, settings) into eubrowser's own; after that the two diverge. Closed without answering = asked again next start. Asked for later from the app menu or Tools (“Bring over from Firefox…”: eubrowser closes, the carry-over asks, eubrowser opens again) or the launcher icon's right-click. Never deletes; never writes to Firefox. Android has no equivalent — there it is signing into the Mozilla account. |
| `desktop/layer/options.json` + `desktop/eubrowser_options.py` | **Every eubrowser switch, one list and one window** (app menu › “eubrowser options…”). A visible change is added HERE as a switch (one JSON entry: title, what it does, the Firefox settings it sets), never as a default. ON writes the settings as the person's own; OFF clears them; applied at the next start through `eubrowser.cfg`. The window reads the real profile, so it always shows what is set. A switch's ON value must differ from the default. |
| `desktop/layer/menu/` | **eubrowser's own actions in the browser's menus** (Jim, 2026-11-21): `EubrowserMenu.sys.mjs` adds “eubrowser options…”, “Bring over from Firefox…”, “Add an ad blocker…” to the app menu (under Settings) and to Tools; the launcher icon's right-click keeps them. Loaded like the eusafe module; only in windows the launcher started (`EUBROWSER_LAUNCHER`), so never in eumessages' instance. docs/improvements.md. Also `EubrowserTranslate.sys.mjs` (Jim, 2026-12-07): Firefox's "Translate this page" panel opens with "to" already at the person's language whenever Firefox left it empty (a page it took to be in that language, or could not tell); "from" is then left to choose. `desktop/tests/translate_browser_test.py`. |
| `desktop/layer/newtab/` | **The new tab: the person's own sites and bookmarks as a grid they arrange** (Jim, 2026-11-22: "home made eusuite style grid with familiar bookmarks … either frequent sites or pinned sites if pinned"; nothing of Mozilla's stories or weather, ever). Our own page (`newtab.html/.css/.js`, rules in `grid.mjs`) behind Firefox's own new-tab door (`AboutNewTab.newTabURL`), fed by `EubrowserNewtab.sys.mjs` + its actor pair; loaded like the eusafe module. **The default** (`defaultPref("eubrowser.newtab.grid", true)` in `eubrowser.cfg`); the switch "Firefox's own new tab" turns it off, "Blank new tab" still gives a blank one. Sites are tiles (pinned keep their place, most visited fill the rest; right-click / hold / "…" = Pin, Edit, Open in new or private window, Copy address, Dismiss with Undo; drag onto a place pins there; "Place on the page" or, while arranging, dragging its icon out makes a site a tile of its own, kept in our arrangement and not in Firefox's pinned list); Firefox's pinned search shortcuts ("@google") are shown and start a search; bookmarks start at the toolbar, folders open in place; a hold elsewhere arranges. Pins and dismissals live in Firefox's own lists (`NewTabUtils.pinnedLinks` / `blockedLinks`). The page is untrusted: every request is checked browser-side (`cleanSite`, `cleanPlace`). No network. All in docs/improvements.md. Browser side run only headless on a copy of the engine; not yet seen on a real screen. |
| `desktop/tests/newtab_grid_test.mjs`, `newtab_page_test.sh` (+`.html`), `newtab_browser_test.py` (+`NewtabSelfTest.sys.mjs`) | The rules (any Node); the real page in headless Chrome with a stand-in browser side (`…page_test.html?show` to look at it); the browser side on a COPY of the engine with a temporary profile (pin, edit, dismiss, bookmarks, windows; the "Firefox's own new tab" run is the control). |
| `desktop/tests/saved_pdf_test.py` (+`SavedPdfSelfTest.sys.mjs`) | Headless, on a copy of the engine: a PDF a lent app hands over as a file (eumail's attachment; `EubrowserTabs.sys.mjs` `openSaved`: checked to be a PDF, saved as this browser's download, opened in its reader), and the reader's saved signatures kept as one set with eumail (`scripts/mozilla/EuPdfSignatures.sys.mjs`, laid into `layer/tabs/` by install.sh). 2026-12-08. |
| `desktop/tests/mirror_test.py` (+`MirrorSelfTest.sys.mjs`) | Headless, on a copy of the engine: the family's mirror (`EubrowserTabs.sys.mjs` `mirror`) when the owner closes the tab that is in view here (eumail's composer written in a tab of its own, and Send): the owner's open tab comes into view, not the site that stood to the right (Firefox's own choice); a tab in view that is not going stays; a tab away on another page is only let go. Both tests take a staged engine update (`updated/`, `updates/`, `active-update.xml`) out of their COPY: the copy applied it at its start and replaced the folder, the test's module with it, and the test hung. 2026-12-14. |
| `desktop/eumeter_outbox.py` | **The hand-off to eumeter.** Opt-in only (eumeter writes `request.json`); exports raw rows of the person's own browsing data (visits, downloads, bookmarks, sessions, tracker counts) to an outbox that eumeter imports. Its docstring defines the protocol; `docs/eumeter-data.md` has the principle, the state and the catalogue. |
| `desktop/layer/eulock/` | **Filling logins from eusafe** (docs/EUSAFE.md, the 1Password model). `EulockFill.sys.mjs` (talks to eusafe's socket, toolbar button, Ctrl+\\, the menu, the save bar) + the page actor pair. Loaded by `eubrowser.cfg`, which `autoconfig.js` makes privileged (`general.config.sandbox_enabled` false — the one extension-like door the layer has; the engine is untouched). Laid beside the engine by the launcher (page processes may read only there). Inert unless the "Fill logins from eusafe" switch is on. The actor is `safeForUntrustedWebProcess`: the address used to match, fill and save is always the browser's own, never the page process's. |
| `desktop/layer/autofill/` | **Filling addresses and cards without overwriting** (Jim, 2026-11-24). Wraps Firefox's own page-side fill at run time: only empty fields (and the same group's earlier fill) are touched, a choice of how much in the list (Everything empty · Only the address · Only this field), Undo last fill. Default on; "Firefox's own form filling" (options) is stock; a moved hook = stock, logged. Tested by `tests/autofill_test.py`. docs/improvements.md. |
| `desktop/layer/eumessages/` | **Sending for eumessages** (2026-11-16; Jim: eumessages may run "its own small instance of eubrowser otherwise hidden that just runs whatsapp web" — the launcher's `--for-eumessages <profile> [--headless] <address>` mode starts exactly that, on eumessages' own profile, where alone the switch is on). `EumessagesWeb.sys.mjs` asks eumessages-desktop's socket (`$XDG_RUNTIME_DIR/eumessages/web.sock`) for work; `EumessagesWebChild.sys.mjs` opens the named conversation on the page, types the person's text into its box and presses Send, refusing rather than risking the wrong conversation. Every selector for the page sits in the `P` object at the top of the child — mend there when the page changes. Loaded like the eusafe module; inert unless the "Send from eumessages" switch is on. **Never run against a real signed-in page yet.** |
| `desktop/tests/update_continuity_test.sh` | A real Firefox update on a COPY (old release + Mozilla's signed partial update, staged by Mozilla's updater, swapped in at a start, Firefox's own Restart): the restarted browser is still eubrowser, the swapped engine has the current layer, a taken file is put back and said. Each case also against a control launcher without the fix. ~3 min; downloads once to `~/.cache/eubrowser-tests`. |
| `desktop/tests/eumessages_send_test.py` | Headless end-to-end test of that against a STAND-IN page (plumbing and refusal rules only; says nothing about the real page's shape). |
| `desktop/tests/eulock_fill_test.py` | Headless end-to-end test of the eusafe filling, on a COPY of the engine with a temporary profile (never your install or profile): fake eusafe by default; `--runtime` uses a real one (`EULOCK_E2E=1 … :eusafe-desktop:test --tests '*EubrowserEndToEnd*'`). |
| `desktop/layer/tabs/` | **eumail as a tab** (Jim, 2026-11-29; docs/SHARED_TABS.md §12): `EubrowserTabs.sys.mjs` adds "Open eumail in a tab" (Tools, a tab's menu): an ordinary tab, pinned or not, moved like any, the page `about:eumail` (privileged, never reachable by a web page) and, while that tab is open, has eushell lay eumail's own window over the page area. Laid like the other modules; inert until the person opens it; only closing the tab (or eubrowser) gives eumail its window back. The family's tab shape is ON by default since Jim asked for it (2026-11-30, his yes to a visible change: `defaultPref` in `eubrowser.cfg`), one switch away from Firefox's own ("Firefox's own tabs", `eubrowser.familyTabs` false; rules at the end of `eubrowser-chrome.css`). 2026-12-01 (docs/SHARED_TABS.md §16): each of eumail's own tabs is a tab here (`mirror`, eumail's strip hidden), family tabs show their app's icon and the family's orb for something new (`eu-badge`), closing eumail's last tab here closes eumail, the strip's tab labels are in eumeter's type, and the 120 px tab width no longer blocks Firefox's tab-close (the dead gap). After a restart (§17) a family tab is known by its address alone (Firefox 161 keeps no tab attributes): eumail's guest page becomes `about:eumail` and asks eumail again (pinned: at start), a Java owner's pinned guest wakes by the pin in its address, otherwise "Open <app> here". Third round (§18): an app's tab keeps the toolbar; the address bar says the app's name; an address typed there loads in that tab (the app left as a site is left, AWAY), Back comes back to it; Back/Forward use the app's own history first (eumail: Thunderbird's Go Back/Forward), Reload refreshes it (eumail: Get Messages for the folder shown). eumail is started with `--eu-tab=eubrowser` and never shows a window of its own on the way (eushell `unseen`); a web tab lent to another app likewise. `EubrowserScreens.sys.mjs`: a window kept for another screen opens scaled to this one. Fourth round (2026-12-02, docs/SHARED_TABS.md §19–21): **a lent app's notifications are eubrowser's** (an owner living only as a tab here says `notify`; `hostAlert` shows it as eubrowser's, "<app>: …", through `tabs/eu-notify.py` (one session-bus connection kept for the run; Firefox's own notifications reached nothing in a session without the portal, and are the fallback), clicked it chooses that tab and tells the owner `clicked`; eumail's on its line, the Java owners' on the family wire); **a family app's name typed in the address bar** opens it in that tab (`EubrowserAppBar.sys.mjs`: two address-bar providers + the window's `pickResult` asked first; former names too; apps that lend no tab come forward in their own window), **a program's name** offers "Open <Name> · program on this computer" (Enter starts it only for one word that is not in /usr/share/dict/words; started by eushell `launch`, else `gio launch` with eubrowser's own environment left out); **any program's window as a tab** (`EubrowserWindows.sys.mjs`, `about:euwindow`, Tools/tab menu "Bring a window in": eushell `others`/`adopt`/`adopted`). Fifth round (2026-12-02, §22): a window **dragged onto the strip by its own title bar** becomes a tab where Firefox's drop marker showed (eushell 3 `strip`, `winhover`/`windrop` said on eubrowser's line, `EubrowserTabs.onShell`); the new tab's **"Bring in a window"** button (newtab `Windows` → `EubrowserWindows.menuAt`, the picked window becomes that tab); **a program named in the address bar opens inside that tab** (eushell `launch` with a key, `launchInto`, its first window held before it is shown); **closing its tab closes the window** as its own ✕ would (eushell `close`; its "save changes?" over the tab, the tab kept until the window has gone; `gBrowser.removeTab` wrapped); "Give the window back" on the tab's menu, or its tab dragged out over nothing of the family (Firefox's tear-off for such a tab is stopped: `replaceTabsWithWindow` wrapped); dragged over another family app it goes there (`pass`/`offer` owner `window`, `EubrowserFamily.offerWindow`, and taken here by `takeOffered`); the dock's icon chooses its tab (`winwant`); **a link clicked in lent eumail** (§23) comes over its line or the family's words as `open {url, bg}` and becomes a tab right after eumail's, chosen (forward) or in the background (`EubrowserTabs.openFor`, http(s) only, null principal); after a restart the same window (same program and title, the only one) is taken again (`takeAgain`). Use `ownerDocument.defaultView`, never `tab.ownerGlobal`, in these modules (not the window object here; bit us). The family orb on a tab sits over its icon's top right corner (as eumeter's app icons wear it), the same pinned or not, under the pointer or not; the ✕ stays the ✕. **Closing a window closes what is in it** (2026-12-02, docs/SHARED_TABS.md §25; Jim: "just closes everything that's in the window you hit x on"): `EubrowserClose.sys.mjs` wraps the window's `onclose` and `goQuitApplication` at run time, Firefox's own questions first; then the brought-in windows are closed one by one and waited for (their "save changes?"; Cancel keeps the window and that tab), then, still on screen, eushell is told `ending` and each family app `back` + `close` (eumail quits, a Java app as its last tab's ✕), then the window closes / eubrowser quits. Only a crash gives windows back. The `unload` / `quit-application-granted` handlers are the fallback only: words written while Firefox closes its windows arrive after they have gone. |
| `android/layer/home/EubrowserHomeGrid.kt` | **The phone's home grid** (Jim, 2026-11-22: "a simple eusuite style grid"): OUR Compose file, laid by `apply.py` into Fenix's source, shown where Firefox's shortcuts section was (the upstream edit is the call's name + one import in `Homepage.kt`). Pinned then most-visited sites as family tiles; hold a tile = menu, hold empty grid space = arrange (move, take off, add back / a bookmark / a site, suggested arrangement, undo). The other home sections start off (their switches stay). `EUBROWSER_HOME_GRID=0` lays without it. Built; never run on a phone. |
| `android/apply.py` | **The Android customisations.** Resets Firefox's Android app source to what Mozilla shipped, then makes each named edit (app id `com.eumeter.eubrowser`, name, icon…). Fails loudly if a Firefox release moved the text an edit expects. |
| `docs/improvements.md` | **What eubrowser improves over Firefox**: what is applied, what waits on Jim, what was researched and rejected (with the exact setting names). Read before adding any setting; update it when one is added. |
| `art/` | The mark. `mark.xml` is THE chosen mark (B2, Jim 2026-11-13: wire globe, six dots swinging by); `build_icon.py` turns it into desktop icons and the Android launcher icon. `candidates*.py` + `family-sheet*.png` are the rounds Jim picks from. |

## How updates work

- **Desktop:** Firefox's own updater replaces the engine, signed by
  Mozilla: it STAGES the update in the background as a whole copy of the
  engine (`firefox/updated`, our files included as they were then), swaps it
  in at the next start and **restarts Firefox itself, without our launcher,
  with `--name`/`--class` dropped** (so do Restart and "Restart to update").
  2026-11-26 that made Jim's eubrowser come back as "firefox" (app id
  `firefox`: Firefox's name, a generic icon, beside its dock tile). So the
  launcher (1) exports `MOZ_APP_REMOTINGNAME=eubrowser`, which those
  restarts inherit and Firefox takes its app id, class, notification and
  remoting name from; (2) lays the layer into `firefox/updated` once a
  staged update is "applied", so the swap carries today's layer; (3) checks
  at every start against `layer-laid` (what it laid last time): anything an
  update took is put back and said in a notification; `engine-history`
  keeps one line per engine version. `eubrowser.cfg` clears
  `EUBROWSER_PREF_OPS` after applying it, so a restart does not hand it over
  twice. Proven by `desktop/tests/update_continuity_test.sh` (Firefox
  160.0.1 + Mozilla's signed 160.0.1→161.0 update, staged and swapped the
  way Firefox does; a control launcher without the fixes shows the fault).
  Anything new that the launcher passes on the command line or does before
  Firefox starts is LOST on those restarts: put it in the environment or
  the engine-side layer. eumail's launcher does the same (`eumail`).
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
