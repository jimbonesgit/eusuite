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

APPLIED in `android/apply.py` — invisible, same spirit as desktop (experiments/rollouts deliberately left as in Firefox, pending the same decision as desktop):
- Usage data off by default (`pref_key_telemetry`; daily-usage ping and experiments follow it).
- Sponsored shortcuts off (`pref_key_enable_contile`).
- Sponsored stories off (`pref_key_pocket_sponsored_stories`).

Top complaints we cannot fix from the layer: since 157 tapping the address
bar clears the URL instead of selecting it, and a new tab no longer opens
the keyboard; the redesigned menu and tab tray; no tab groups or containers.

Candidates for Jim: pull-to-refresh off, inactive-tabs archive off, list
instead of grid tab view, toolbar position, strict tracking protection,
about:config enabled.
