# CLAUDE.md — eumail

eumail is the eu family's mail app. **On the phone it is Thunderbird for
Android with a thin layer of ours; on the desktop it is Thunderbird desktop
with a thin layer of ours — both built the way eubrowser is built from
Firefox** (Jim,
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
  trademarks): the name is **eumail**, lowercase; the mark is **M12** (Jim, 2026-11-20; from
  `art/mark-candidates-2.png`), laid as
  `android/layer/res/drawable/eu_mark_placeholder.xml` (old file name kept). From that one file apply.py
  also writes every other place the app shows a logo (2026-11-22): the launcher PNGs older phones use, `ic_app_logo`
  (About, home-screen shortcut), `ic_logo_thunderbird_white` (the checking / waiting-for-mail notifications' small icon),
  and Compose's `bolt_thunderbird_logo.xml` (welcome screen, account setup's header). Texts that speak truly of Thunderbird (its
  authors, its desktop program, donating to it) keep the name
  (`KEEP_THUNDERBIRD` / `KEEP_PREFIXES` / `KEEP_MODULES` in apply.py).
- **Never force a family app** (Jim, 2026-11-20): attachments, files and
  links open with the person's own choice (the system chooser / their
  default). euview, eufiles, eubrowser are options among the others,
  never the route.

## The desktop (eumail/desktop/, 2026-11-20)

Jim: *"we can use thunderbird indeed as desktop email under the hood"*.
Mozilla's own Thunderbird release, **never modified or compiled**, with our
layer beside it — exactly eubrowser's desktop mechanism (read
`eubrowser/CLAUDE.md`; same rules: invisible defaults only, a visible
change is Jim's call).

- **Install:** `eumail/desktop/install.sh` (also `./install-desktop.sh
  eumail`): no sudo, all under `~/.local`. The engine is fetched once by
  `scripts/mozilla-engine.sh` (shared with eubrowser) at the release pinned
  in install.sh (`PINNED`), checked against Mozilla's SHA256SUMS. After
  that **Thunderbird's own updater** keeps it current (Mozilla-signed, in
  the background), as eubrowser leaves Firefox's; the launcher re-lays the
  layer on every start so an update can never drop it.
  `install.sh --engine [version|latest]` fetches afresh. **Channel: Mozilla's
  monthly "release"** (decided 2026-11-23, docs/EUMAIL.md §10.16): install.sh
  refuses an ESR and any engine older than the profile (Thunderbird cannot
  open a profile a newer version used). After an engine update, run both
  tests on a copy of it.
- **Own identity, never mixed with a Thunderbird:** profile
  `~/.local/share/eumail/profile` (never `~/.thunderbird` /
  `~/.config/thunderbird`), window class and remoting name `eumail` (a
  Thunderbird running beside it neither gets eumail's links nor gives its
  own), menu entry `eumail.desktop`, icon from mark M12.
  Known shared corner: Thunderbird keeps crash reports per program, not per
  profile (`~/.config/thunderbird/Crash Reports`); with reports never sent
  that holds nothing of the person's mail.
- **Trademarks:** nothing is redistributed or changed — the person's
  machine downloads Mozilla's own build from Mozilla. What we ship (menu
  entry, icon, window name) says eumail and shows M12, and since
  2026-11-23 (Jim: "still says thunderbird") so do the windows:
  `layer/ui/EumailUi.sys.mjs` answers Thunderbird's brand files with
  eumail's at run time (title bar, Settings, About, account hub, prompts,
  notifications, window icon). About says eumail is Mozilla Thunderbird,
  unchanged; texts that name Thunderbird outright (licence, help, donation)
  keep it. `eumail.brand` = false undoes it.
- **eumail's own module** (`layer/ui/`, 2026-11-23): `eumail.cfg` runs with
  the program's rights (`general.config.sandbox_enabled` false in
  autoconfig.js, as eubrowser's) and loads `EumailUi.sys.mjs` from
  `<engine>/eumail-ui/` (laid by the launcher): the brand, a sane first
  window, the window size written promptly, the side bar hidden once, the
  gear at the top right, the ✕ / Esc over an open mail, empty folders left
  out, a new mail's window at the main window's corner, our start page
  (`start.html`); and for people coming from Gmail (§10.17): dark by default
  (gear: Dark · Light · As the device), Gmail's single keys, undo send (10 s),
  two-line mail list, a Gmail account's All Mail/Important not downloaded
  or indexed twice, Gmail's search words → saved search "Search", snooze
  (folder "Snoozed", `eumail-snoozed.json` in the profile), Gmail labels
  under a mail and edited from it ("Labels…"), the "Coming from Gmail" page
  (`gmail.html`). **Writing never opens a window** (MAIL-6, docs/EUMAIL.md
  §10.6): `ui/EumailCompose.sys.mjs` + `ui/compose.css` — panes at the
  bottom right over the mail area (fold to a bar, stack, ⤢ into a tab),
  reached by wrapping Thunderbird's `ComposeMessage`, the `mailto:` link
  actor and a command-line handler of our own; mails made and sent by
  Thunderbird's own send code without a window (`nsIMsgCompose.sendMsg`, as
  its `messages.sendMessage`); drafts autosaved; Send later
  (`eumail-scheduled.json` in the profile); templates; Thunderbird's full
  composer via ⋯ or Shift. On a mail's menu: copy its eu:// link, "Remind me
  in eumeter" / "Put on eumeter's home" (eumeter's socket ops `capture`,
  `pin`); on an attachment: "Open with" (the system's programs for the
  kind). Every visible thing has an `eumail.*` pref and a gear entry.
  docs/EUMAIL.md §10.
- **Colours:** `layer/chrome/eumail-chrome.css` + `eumail-content.css`,
  pulled in by one `@import` line in the person's userChrome/userContent
  (the eubrowser way), which pull in `eumail-tokens.css`. Since 2026-11-24
  also flat bars, cards, tonal buttons (docs/EUMAIL.md §11.3). Thunderbird's colour tokens: amber accent both
  sides, the family's warm grounds and text on the dark side; the selection
  is amber while Thunderbird's own accent setting is at its default (a
  colour the person picks there wins). Mails are never restyled.
- **Defaults** (`layer/eumail.cfg`, `defaultPref` only, nothing locked):
  telemetry/usage data/crash reports off unless turned on, no add-on
  recommendations, no "make Thunderbird the default mail app" question
  (it would register Thunderbird, not eumail; the person picks a default
  mail app in the system's settings, where eumail is offered).
- **The family door** (desktop seam): `layer/extension/` is a small
  MailExtension (Thunderbird's public API, nothing patched) laid by the
  launcher into `<profile>/extensions/family@eumail.eumeter.com.xpi`
  (since 2026-11-23; no policy, so Settings never says "managed by an
  organization" — eumail.cfg's `extensions.startupScanScopes` 5 /
  `autoDisableScopes` 14 make Thunderbird notice and enable it; the launcher
  removes the old policies.json it once laid; **bump its `version` with
  every change**). It connects over native messaging to
  `eumail-family.py`, which Thunderbird starts and which serves
  `$XDG_RUNTIME_DIR/eu/eumail.sock` (eu-desk's FamilySocket protocol) while
  eumail runs. The manifest goes to `~/.mozilla/native-messaging-hosts/`
  (where Thunderbird 160 looks — tested; it names only eumail's extension).
  Ops: `hello`, `status`, `show`, `accounts`, `inbox` (`max`, `only`), `read` (`ids`), `unread` (`ids`),
  `search` (`words`, `max`), `open` (`link`) — the phone provider's shapes.
  Desktop differences: a thread `id` is the newest mail's Message-ID (a
  phone id means nothing here and answers `not-found`, eumail comes
  forward), `preview` is empty, a thread = one subject within its folder.
- **Links:** `eumail --link=eu://eumail/thread/<id>` | `reply/<id>` |
  `compose?to=` (what eumeter's tiles and eufiles do for every family
  program); compose uses Thunderbird's own `-compose`, the others go over
  the door, starting eumail first when it is closed.
- **Never forced:** links in mail open in the person's default browser
  (eubrowser opens them as tabs of its window when it is that default),
  attachments with their default; our "Open with" lists every program the
  system has for the kind, the default first, none first for being ours.
- **Tests:** `python3 eumail/desktop/tests/ui_test.py <unpacked
  thunderbird>` (the module's touches; two starts) and
  `python3 eumail/desktop/tests/family_door_test.py <unpacked
  thunderbird>` — headless, on a FULL copy of the engine (the tests refuse
  to run if any file of the copy shares an inode with the engine given;
  never point them at a path they could write through), a throwaway
  HOME/profile/runtime folder, one made-up POP3 account on a `.invalid`
  host: every op, the links, the colours, the door closing, nothing under
  `~/.thunderbird`. Passed 2026-11-20 against Thunderbird 160.0.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Fetches/moves Thunderbird for Android's source beside the repo (newest release tag, or the one named). |
| `android/apply.py` | **The layer.** Resets the tree to upstream, then: app id `com.eumeter.eumail`, name, client name sent to servers, the family colours (XML overlay + Compose patch), the family seam provider + links, the placeholder mark. Each change named and marked LAYER-ONLY or PATCH in its docstring. |
| `android/layer/` | The layer's own files: `kotlin/EumailFamilyProvider.kt` (the seam: accounts, inbox, search; read / unread since v2), `kotlin/EumailLinkActivity.kt` (eu://eumail/thread, reply, compose), `kotlin/EumailOAuthConfigurationFactory.kt` (sign-in through eumail's own clients), `kotlin/EumailDeleteUndo.kt` + `EumailDeleteSnackbar.kt` (undo for every delete), `kotlin/EumailCheckLine.kt` (the drawer's "how new mail arrives"), `kotlin/EumailSendLater.kt` + `EumailComposeSendLater.kt` + `EumailScheduledMenu.kt` (send later; undo send lives in EumailDeleteUndo), `res-ui/`, `res-drawer/` (their texts, en/de/fr/ja), the placeholder mark. |
| `android/oauth-clients.properties` | eumail's own OAuth client ids and return addresses (public values; empty = that provider asks for a password). docs/EUMAIL.md §10.1. |
| `android/build.sh` | Lays the layer, builds Thunderbird's release, signs with the family key → `android/out/eumail.apk`. |
| `desktop/install.sh` | Installs the desktop eumail (engine, layer, launcher, icon, menu entry). |
| `desktop/eumail` | The launcher (`~/.local/bin/eumail`): lays the layer, runs Thunderbird as eumail, hands `--link=eu://eumail/…` over. |
| `desktop/layer/` | `eumail.cfg` + `autoconfig.js` (defaults; loads `ui/`), `chrome/` (colours, eumail's own controls), `extension/` (the door's MailExtension), `ui/` (EumailUi.sys.mjs, EumailCompose.sys.mjs + compose.css (the composer in the main window), brand texts, start page, `gmail.html`; the brand pictures are drawn by install.sh). |
| `desktop/eumail-family.py` | The door's other half: native-messaging host + the family socket. |
| `desktop/tests/family_door_test.py` | Headless end-to-end test (above). |
| `art/` | Mark candidates: `candidates.py` (the source; run it to regenerate) writes the sheets `mark-candidates.svg/.png` (round 1: M1–M8) and `mark-candidates-2.svg/.png` (round 2: M4 + M8 for reference, M9–M16 = M8's outline with the flap open and/or in smaller equal dots), each showing the family, the candidates large and at 48/32/24 px, and each beside the family, and each candidate as `mark-Mn.xml` (vector drawable) + `mark-Mn-512.png`. **M12 is the mark** (phone: laid by apply.py; desktop: `desktop/install.sh` draws the menu icons from `mark-M12.xml` with eubrowser's `art/build_icon.py --name eumail`). |

## The seam (what the family may ask)

`com.eumeter.eumail.family`, FAMILY_SEAM (signature): `hello`, `accounts`,
`inbox`, `search`, and since v2 (2026-11-21) `read` / `unread` — the one
change the family may make (eumessages' Mark all read and its Undo; never
move, delete or send). JSON in a Bundle (shape in the provider's
doc comment and in eumessages' `MailView.kt`, which reads it). Opening,
replying and writing are eu:// links. eumessages keeps no copy of mail.

## State

2026-11-24 (desktop): **conversation view of our own**
(`layer/ui/EumailConversation.sys.mjs` + `conversation.css`; each open mail is
Thunderbird's about:message), **whole-window family look**
(`chrome/eumail-tokens.css`), slowness measured: docs/EUMAIL.md §11.
`tests/conversation_test.py` (25), `ui_test.py`, `family_door_test.py` pass on a
copy of 160.0. Never seen on a real screen or with a real account.

2026-11-23 (desktop, late): **MAIL-6 composer in the main window**, **Send
later**, **Gmail label editing**, **templates**, MAIL-14 desktop parts
(copy link, remind / pin in eumeter, Open with) — docs/EUMAIL.md §10.6,
§10.14, §10.17. `ui_test.py` (76 checks, now with a stand-in SMTP server and
eumeter socket on the machine itself) and `family_door_test.py` (25) pass on
a full copy of Thunderbird 160.0. Never seen in a real window; labels never
tried on a real Gmail account.

2026-11-23 (late night): phone **undo send** (held in the Outbox, Undo →
Drafts → compose), **send later** (compose menu, "Scheduled" list, alarm +
boot receiver), the layer's texts in **en/de/fr/ja**; snooze designed
(docs/EUMAIL.md §10.21). Changed modules compile, manifest merges; app not
assembled, never run.

2026-11-23 (night): phone **undo for every delete** (the delete is held 10 s
behind "Deleted · Undo", not un-done afterwards) and **push mail by default**
for a new IMAP account's Inbox, with the drawer's line "how new mail arrives"
(docs/EUMAIL.md §10.21). Layer files `EumailDeleteUndo.kt`,
`EumailDeleteSnackbar.kt`, `EumailCheckLine.kt` (laid into legacy/core,
legacy/ui/legacy and the drawer module; `LAID_ELSEWHERE` in apply.py) +
five small patches; laid on THUNDERBIRD_25_0; the three changed modules
compile (release, offline); **app not assembled, never run**.

2026-11-23 (later): Gmail habits round (docs/EUMAIL.md §10.16–10.20):
`ui_test.py` (44 checks) and `family_door_test.py` (25) pass on a full copy
of Thunderbird 160.0. Phone: dark / usage data off / swipe-right archive
laid by apply.py on THUNDERBIRD_25_0, **not compiled**. Google sign-in:
iOS-type client decided, waiting for Jim's registration (§10.1 checklist).

2026-11-23: both desktop tests pass against Thunderbird 160.0 (the engine
Jim installed; the tests use a hard-link copy with the laid files
unlinked, and the launcher now renames files into place, never writing
into them — an earlier run had written the test's eumail.cfg into the real
engine through a hard link; repaired). Phone: own OAuth clients
(`android/oauth-clients.properties`, empty until Jim registers them:
Gmail asks for an app password until then) and a gear in the mail list;
laid by apply.py on THUNDERBIRD_25_0, **not compiled**.

Desktop (2026-11-20): written and tested headless against Thunderbird
160.0 (all 18 checks of `family_door_test.py` pass). `read` / `unread` (extension
1.2, 2026-11-21) are written and their checks added to the test, **not run
yet** (no Thunderbird engine on the machine it was written on). **Not installed on
Jim's computer** and never seen in a real window.

Phone:

Written 2026-11-20 against Thunderbird for Android main at
2d881297d9 (2026-11-19). `apply.py` was run against that tree and laid
cleanly; **eumail has never been BUILT or run** (Thunderbird's build is
large and needs its own JDK; the layer's Kotlin was never compiled). The
seam's `read` / `unread` (v2, 2026-11-21) are likewise unbuilt.
