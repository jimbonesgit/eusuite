# eubrowser — improvements over plain Firefox

Researched 2026-11-13 (Betterfox, arkenfox, Mozilla's policy docs, Firefox's
own source, Hacker News, Play-review analysis, Mozilla Connect recaps).
The rule (Jim): improve **without changing base behaviour** — invisible
fixes go in by default; anything a person would notice is Jim's call.

Status key: **APPLIED** (in `desktop/layer/eubrowser.cfg`), **ASK** (waiting
on Jim), **NO** (researched and rejected).

Limits of the research: Mozilla Connect and Reddit could not be read
directly, so "how common" is a judgment, not a count. Names marked (unverified)
were not checked against Firefox 160's source.

## Applied (desktop) — invisible, all still changeable by the person

| What goes away | Status |
|---|---|
| Usage data, health reports, pings to Mozilla | APPLIED |
| Studies (experiments run on a sample of people) | APPLIED |
| Automatic crash-report sending | APPLIED |
| Paid shortcuts and paid stories on the new tab page | APPLIED |
| Paid and ad-network suggestions in the address bar | APPLIED |
| Promotions for Mozilla VPN, Relay, the mobile app, "More from Mozilla", feature/extension recommendations, feedback prompts | APPLIED |
| "Make Firefox your default?" nag; "What's new" page after updates; about:config warning page | APPLIED |

All as changeable defaults (`defaultPref`), never policies: a `policies.json`
with anything in it makes Firefox say "Your browser is being managed by your
organization", which is exactly the kind of surprise to avoid.

## Approved 2026-11-13 and applied (desktop)

Jim: "all of the proposals from last messages sounded good, yes."
APPLIED in `eubrowser.cfg`: staged rollouts off; no first-run tour; Global
Privacy Control; no trending rows; no Add-ons recommendations pane; AI
features off by default with Translation kept; real URL on search pages;
find highlights all; middle-click autoscroll. APPLIED in `carry_over.py`:
a once-only "Make eubrowser your default browser?" after the carry-over.
APPLIED in `layer/chrome/`: the one-colour family theme (accent only; since
2026-11-17 the family's interactive amber `#D4860A` dark / `#8A5500` light,
per `docs/FAMILY_UI.md` — the logo's orange → amber is for the mark only).
Android: usage data, sponsored content and remote switches off (`apply.py`);
the home page's dark ground is the family's warm dark instead of navy
(2026-11-17, colours only, `apply.py` "home ground, dark: …").

SWITCHES, NOT DEFAULTS (Jim, same day: "custom is king, and familiar to
Firefox users is the starting point"):
- **Vertical tabs** — left off; it is Firefox's own switch (Settings, or
  right-click the tab bar).
- **Ad blocker** — never pre-installed; the app icon's menu has "Add an ad
  blocker…", which opens the add-on's own page for a one-click install.
Rule from here on: anything visible or opinionated is a switch or an action
the person takes; only invisible fixes are defaults.

## The options window (built 2026-11-13)

25 switches in `desktop/layer/options.json`, all off until the person turns
them on: look (tabs down the side, compact, scrollbars, bookmarks bar, dark
pages), new tab (quiet, blank), warm reading view, tabs (keep window, next
to current, recent order, restore session, bookmarks in new tab,
double-click close, warn on close), full address, privacy (strict, clean
links, https only, no notification asks), features (AI, ask where to save,
nothing plays by itself, backspace back, quiet translation). Tested: every
switch on, then off, through a real start in a scratch profile. Not tested:
each switch's visible effect, and the window itself on screen.

LINK MENU (Jim, 2026-11-14). Android (`apply.py`, in Firefox's shared
context-menu component): "Open link in new tab" goes there at once; a new
"Open link in background tab" opens it and stays; "Open link in private
tab" unchanged (background). Desktop: switch "A link opened in a new tab
comes to the front" (`browser.tabs.loadInBackground` false); a separate
"background tab" item in the desktop right-click menu needs the extension.

WAITING ON THE SIGNED EXTENSION (a browser extension of ours, signed free
by Mozilla under Jim's add-on developer account — release Firefox loads
nothing unsigned): per-site "always open privately", articles opening
straight into reading view, send page/selection to a eumeter note, time on
each site. None of these can be done with settings alone.

More switch ideas, not built: reopen closed tabs after restart, per-site
zoom memory off, picture-in-picture button on every video, search box
separate from the address bar, tab unloading when memory is short,
smooth-scroll off, new-tab shortcuts rows.

The tables below are the original candidate lists, kept for the names.


**Warm reading view: links in the family accent (2026-11-17).** Unvisited
links were logo amber (`#fbb82e`), which the family look keeps for the mark
only; they are now the accent `#d4860a`, and visited links (which had that
colour) the muted text colour `#9a8878`. The view is always the dark ground
(`#14110e`), so the dark accent is the one used; the light accent `#8a5500`
stays as the selection colour. A switch may now list its earlier values
under `"was"` in `options.json`, and the options window reads those as ON
too (`is_on` in `eubrowser_options.py`): someone who had the switch on
still sees it on and keeps the old colours until it is turned off and on
again — nothing is rewritten for them. Checked by hand against `is_on`
(new values, old values, a mix, none); not through a real start.

## eubrowser's own actions in the browser's menus (Jim, 2026-11-21)

"eubrowser options…", "Bring over from Firefox…" and "Add an ad blocker…"
were only on the launcher icon's right-click (`eubrowser.desktop`, where they
stay). Now also inside the browser: the app menu (≡), right under Settings,
and the menu bar's Tools menu (Alt), at its end. `desktop/layer/menu/
EubrowserMenu.sys.mjs`, loaded by `eubrowser.cfg` like the eusafe module —
Firefox's files untouched; the items are added to the app menu's view
(found through Firefox's own `PanelMultiView.getViewNode`, in its template
or in the window) and one window-wide `command` listener acts on our ids.

- **eubrowser options…** runs the launcher's `--options` (the same window).
- **Bring over from Firefox…** can only copy while eubrowser is closed (the
  carry-over refuses a profile in use). From inside it asks "eubrowser will
  close, ask you what to bring over, then open again", starts a small waiter
  (`/bin/sh`, outlives the browser), and quits eubrowser; once the process
  has ended the waiter runs the launcher's `--carry-over`, which asks its own
  question, copies, and starts eubrowser again. If quitting is called off
  (a "close tabs?" question cancelled), the waiter gives up after a minute.
- **Add an ad blocker…** opens the same add-on page as the launcher action,
  in a new tab.

Only in eubrowser's own windows: the launcher exports `EUBROWSER_LAUNCHER`
(itself) and the module adds nothing without it, so eumessages' unseen
instance (`--for-eumessages`) has no such items. Plain English labels, like
the launcher's. Android: nothing to add — there is no options window or
carry-over on Android, and Firefox's own menu already has Extensions.
Checked: the launcher lays the module beside a stand-in engine and passes
`EUBROWSER_LAUNCHER` (not in eumessages mode); the module and `.cfg` parse.
**Not yet seen in a real eubrowser** (no install or launch was made):
Jim, open ≡ and Tools after the next `install.sh`.

## Filling logins from eusafe (Jim, 2026-11-15)

Two switches in the options window, area "Passwords", both off until chosen:

- **Fill logins from eusafe** (`eubrowser.eulock.fill`): an eusafe toolbar
  button and Ctrl+\ fill the page from eusafe; a short list appears under a
  focused login box (eusafe's own setting can turn that off); signing in
  somewhere new shows a bar "Save … to eusafe?" / "Update the password of …".
  Needs eusafe running with "Let eubrowser fill and save logins" on; eubrowser
  asks to connect once and the person allows it in eusafe. Built in
  `layer/eulock/`; tested headless (`tests/eulock_fill_test.py`).
- **Let eusafe keep the passwords** (`signon.rememberSignons` false): Firefox's
  own password saving and filling off, as 1Password advises for itself.

Android needs nothing: Firefox for Android hands login forms to Android's
autofill (GeckoView `Autofill.java`: page domain, password/email hints), and
eusafe's autofill service answers there. The person may want to turn off
eubrowser's own "Save passwords" in its settings — not changed for them.

**Other password managers on Android (1Password, 2026-11-18).** eubrowser
hands over the page's domain exactly as Firefox does, but an autofill
service only believes that domain from apps on ITS OWN list of known
browsers (any app could claim any domain). Mozilla's service shows the rule:
android-components `feature/autofill/.../ParsedStructure.kt`
`getLookupDomain` uses `webDomain` only when `Browsers.isBrowser(package)`,
otherwise the package name. `com.eumeter.eubrowser` is on nobody's list, so
1Password treats eubrowser as an app called eubrowser: no matches for the
site, and once a login has been filled or saved from it, 1Password ties that
login to the app and offers it on every site. Not fixable in the layer (the
app id must stay ours). The person: remove the eubrowser app link 1Password
added to that login, and ask 1Password to add `com.eumeter.eubrowser` to
its browsers. Desktop is unaffected by this: there the 1Password extension
reads real tab addresses as in any Firefox.

## Waiting on Jim — small but noticeable

| Change | Setting | Note |
|---|---|---|
| Staged rollouts off | `nimbus.rollouts.enabled = false` | Mozilla switches some features on region by region (sponsored suggestions, VPN, Smart Window). Off = our defaults can't be re-flipped remotely, but new features may arrive later than in Firefox. Left ON for now so eubrowser matches the Firefox people came from. |
| Skip Firefox's first-run tour | `browser.aboutwelcome.enabled = false` | The tour pushes import / pin / default / sign-in. Our carry-over already covers import. |
| Global Privacy Control | `privacy.globalprivacycontrol.enabled = true` | Sends sites a "do not sell my data" signal. Invisible. |
| No "Trending on Google" rows in the empty address bar | `browser.urlbar.trending.featureGate = false` | |
| No pre-seeded shortcut tiles on a fresh new tab | `browser.newtabpage.activity-stream.default.sites = ""` | |
| Hide the "Recommendations" pane in Add-ons | `extensions.getAddons.showPane = false` | |
| Terms of Use prompt | `termsofuse.bypassNotification = true` | Removes a nag, but means accepting Mozilla's terms on the person's behalf. |
| "Make eubrowser the default browser" | ours, not Firefox's | Firefox's own button would register Firefox. Could be offered once, next to the carry-over. |

## Waiting on Jim — visible changes people commonly make

AI
- One switch for AI features off (chatbot sidebar, AI tab grouping, link-preview summaries), keeping on-device Translation. `browser.ai.control.default = "blocked"` + per-feature prefs. A top complaint of 2025–26.

Address bar
- Keep the real URL on search result pages: `browser.urlbar.showSearchTerms.enabled = false`.
- Show the full URL: `browser.urlbar.trimURLs = false`.

Tabs and windows
- Vertical tabs (the most praised feature of other browsers; native, one pref): `sidebar.verticalTabs = true`.
- Closing the last tab keeps the window: `browser.tabs.closeWindowWithLastTab = false`.
- New tabs open next to the current one: `browser.tabs.insertAfterCurrent = true`.
- Ctrl+Tab in recently-used order: `browser.ctrlTab.sortByRecentlyUsed = true`.
- Bookmarks menu stays open on middle-click: `browser.bookmarks.openInTabClosesMenu = false`.

Small comforts
- Find bar highlights all matches: `findbar.highlightAll = true`.
- Shorter "is now full screen" warning: `full-screen-api.warning.timeout = 1250` (0 is a security trade).
- Translation popup doesn't appear by itself: `browser.translations.automaticallyPopup = false`.
- Download panel doesn't pop open: `browser.download.alwaysOpenPanel = false` (reported flaky — test).

Privacy
- Tracking protection "Strict": `browser.contentblocking.category = "strict"` (occasional embed/login breakage).
- Strip tracking parameters from links: `privacy.query_stripping.enabled = true`.
- New tab page without stories / weather.

Linux
- Middle-click autoscroll: `general.autoScroll = true`.
- Alt doesn't jump to the menu bar: `ui.key.menuAccessKeyFocuses = false`.
- Desktop's own file chooser: `widget.use-xdg-desktop-portal.file-picker = 1`.
- Force hardware video decoding: `media.hardware-video-decoding.force-enabled = true` (can glitch).

Needs an extension (no native route)
- Ad blocking (uBlock Origin — the most common first install, and the main reason people give for staying on Firefox).
- Web apps on Linux, tree-style tabs, mouse gestures.

Interface CSS (tabs below toolbar, auto-hiding toolbars, multi-row tabs,
tighter menus): all possible in `eubrowser-chrome.css`, all visible, and
all at risk of breaking with each Firefox redesign — add one at a time,
when asked.

## Rejected

Breaks sites or takes away things people use: `privacy.resistFingerprinting`,
first-party isolation, HTTPS-only mode, disabling the disk cache, clearing
data on exit, turning off speculative loading / captive-portal detection /
Safe Browsing download checks, blocking location or WebRTC, turning off
form history / password saving / search suggestions, disabling Sync, DRM,
the PDF viewer, Screenshots or Picture-in-Picture.

Placebo "speed tweaks" (no measured gain, some harmful): raised connection
counts, long DNS cache, network buffer sizes, `content.notify.interval`,
image/font cache sizes, 60-minute media read-ahead, forcing WebRender,
process-count and JIT tweaks, longer session-save interval.

Not possible: turning off the "Nova" redesign (default since 157; its
off-switch is locked in upcoming versions — never build on it).

## What other browsers are praised for, and where Firefox stands

Already in Firefox and on by default: tab groups, split view, profiles,
link previews, tab hover previews, Picture-in-Picture, mini window (160).
One setting away: vertical tabs. Not available without an extension:
built-in ad blocker, workspaces, web apps on Linux.

## Android

Only defaults in Firefox's Android app layer can change (edits in
`android/apply.py`).

APPLIED in `android/apply.py` — invisible, same spirit as desktop:
- Usage data off by default (`pref_key_telemetry`; the daily-usage ping and
  the "Studies" switch take their default from it).
- Sponsored shortcuts off (`pref_key_enable_contile`).
- Sponsored stories off (`pref_key_pocket_sponsored_stories`).

APPLIED 2026-11-16, after the first run on a real phone (it opened with
"Welcome to Firefox", Firefox's terms card, an unasked "Set as default
browser?" and the Firefox logo on the home page). Each line is a named edit:

A quiet first run — the person just starts using it:
- **No Firefox onboarding** (`first run: no Firefox onboarding`): a fresh
  install starts in the state Firefox calls "onboarded"
  (`FenixOnboarding.onboardedVersion` defaults to the current version).
  Chosen over Firefox's own off-switch (`FeatureFlags.onboardingFeatureEnabled`)
  because that one leaves the app "not onboarded" for ever, which makes the
  search widget and the app shortcuts refuse to open a search.
- **Mozilla's Terms of Use are not accepted for the person.** Only the
  onboarding card ever set `pref_key_terms_accepted`; it stays false. Nothing
  in the app layer requires acceptance before use: the later reminder sheet is
  a remote feature that is off in Firefox's own manifest
  (`terms-of-use-prompt.enabled: false`), and the setting otherwise only feeds
  telemetry and a privacy-notice banner shown to people who HAD accepted.
- **No follow-up days** (`first run: no follow-up days`): Firefox's days
  2/3/5/7 (default-browser request twice, sync card, VPN prompt) never start.
  While they count as unfinished Firefox also withholds its repeating
  default-browser ask, its "rate the app" prompt and its wallpaper pop-up.
- **Never asks to be the default browser**: `default-browser-prompt.enabled`
  false in `nimbus.fml.yaml`; the "make default" banner in the menu off
  (`pref_key_show_menu_banner`); the day-3 "Make … your default browser"
  notification removed from `messaging-evergreen-messages.fml.yaml`.
  Settings › "Set as default browser" is untouched.
- **Remote switching really off** (`remote switches off by default`): the
  experiments library keeps its own two answers — studies and "remote
  improvements" (staged rollouts) — both ON until told otherwise, whatever
  the Settings switch shows; stock Firefox tells it from the onboarding card.
  eubrowser tells it once, at the first start: both off. Settings › Data
  collection (Studies) and › Remote improvements still turn them on.
  The list of experiments is still downloaded (it comes with Firefox's
  Remote Settings, which also carries search engines and block lists);
  none is joined.
- **Nothing lost by that** (`as in Firefox: …`): the Firefox 160 release
  ships three finished 100 % rollouts inside the app
  (`res/raw/initial_experiments.json`) that switch on dragging tabs into
  groups, importing bookmarks and the voice-search button in the address
  bar. With rollouts off they would be missing, so they are plain defaults
  in `nimbus.fml.yaml`. Check that file's list again at every Firefox
  release. Not carried over: the one bundled *experiment*
  (`homescreen-default-content-android-new-users-v2`, new installs only: no
  collections on the home page, half without "jump back in").

What is sent by default, checked in the 160 source: usage data, daily-usage
ping, studies, rollouts — off (above). Marketing data (Adjust) — off, and
this build has no Adjust token, so it cannot start at all. Crash reports —
never sent by themselves: the default is "Ask" (`CrashReportOption.Ask`),
no Sentry token in this build. If the person turns usage data ON, the pings
go to Mozilla under an app id Mozilla does not know (`com.eumeter.eubrowser`).

The name and the mark:
- **Every text says eubrowser** (`the name in every text`): the two name
  placeholders (`firefox`, `app_name_firefox`) and every literal "Firefox" in
  the app's texts, all languages (~4,900 texts). Kept as "Firefox" on purpose
  (`KEEP_FIREFOX` in `apply.py`): texts about Firefox on the person's other
  devices (pairing, send tab, synced tabs) and "Learn more about Firefox
  Suggest" (Mozilla's page). In other languages the word is swapped as it
  stands, so declined forms read "eubrowserin" and the like.
- **About** (`about: who makes what`): "eubrowser is built on Firefox.
  Firefox is produced by Mozilla." — the stock line would have said eubrowser
  is produced by Mozilla. Wording is Jim's to change.
- **The mark for Firefox's logo**: home wordmark (mark + the word
  "eubrowser", Noto Sans Medium — font not yet chosen by Jim), About
  header, menu / tab-strip / tab-thumbnail icon, notification icon, opening
  screen, private-browsing shortcut, search widget and its preview, the
  trackers-blocked card and shared QR codes.

Still Firefox's, left alone: the fox/"Kit" mascot drawings on empty states
and error screens; the alternative launcher icons (a remote feature, off);
the onboarding pictures (never shown); "Mozilla" wherever it names Mozilla
(account, sync, VPN, privacy notice, crash reporter's "Send to Mozilla").

Top complaints we cannot fix from the layer: since 157 tapping the address
bar clears the URL instead of selecting it, and a new tab no longer opens
the keyboard; the redesigned menu and tab tray; no tab groups or containers.

Candidates for Jim: pull-to-refresh off, inactive-tabs archive off, list
instead of grid tab view, toolbar position, strict tracking protection,
about:config enabled.
