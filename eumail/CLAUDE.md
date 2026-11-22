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
  `install.sh --engine [version|latest]` fetches afresh.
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
  entry, icon, window name) says eumail and shows M12; Thunderbird's own
  About, title bar and texts still say Thunderbird, which is true (it IS
  their unmodified program), as eubrowser leaves Firefox's.
- **Colours:** `layer/chrome/eumail-chrome.css` + `eumail-content.css`,
  pulled in by one `@import` line in the person's userChrome/userContent
  (the eubrowser way). Only Thunderbird's colour tokens: amber accent both
  sides, the family's warm grounds and text on the dark side; the selection
  is amber while Thunderbird's own accent setting is at its default (a
  colour the person picks there wins). Mails are never restyled.
- **Defaults** (`layer/eumail.cfg`, `defaultPref` only, nothing locked):
  telemetry/usage data/crash reports off unless turned on, no add-on
  recommendations, no "make Thunderbird the default mail app" question
  (it would register Thunderbird, not eumail; the person picks a default
  mail app in the system's settings, where eumail is offered).
- **The family door** (desktop seam): `layer/extension/` is a small
  MailExtension (Thunderbird's public API, nothing patched) installed by
  `layer/policies.json` (`ExtensionSettings`, normal_installed — it can be
  disabled, not removed; **bump its `version` with every change**, that is
  what makes Thunderbird take it). It connects over native messaging to
  `eumail-family.py`, which Thunderbird starts and which serves
  `$XDG_RUNTIME_DIR/eu/eumail.sock` (eu-desk's FamilySocket protocol) while
  eumail runs. The manifest goes to `~/.mozilla/native-messaging-hosts/`
  (where Thunderbird 160 looks — tested; it names only eumail's extension).
  Ops: `hello`, `status`, `show`, `accounts`, `inbox` (`max`, `only`), `read` (`ids`), `unread` (`ids`),
  `search` (`words`, `max`), `open` (`link`) — the phone provider's shapes.
  Desktop differences: a thread `id` is the newest mail's Message-ID (a
  phone id means nothing here and answers `not-found`, eumail comes
  forward), `preview` is empty, a thread = one subject within its folder.
  Side effect of having a policy at all: Thunderbird's Settings shows "is
  managed by an organization" (eubrowser avoids policies for that reason;
  here the door needs one — Jim may prefer sideloading instead).
- **Links:** `eumail --link=eu://eumail/thread/<id>` | `reply/<id>` |
  `compose?to=` (what eumeter's tiles and eufiles do for every family
  program); compose uses Thunderbird's own `-compose`, the others go over
  the door, starting eumail first when it is closed.
- **Never forced:** links in mail open in the person's default browser,
  attachments with their default / the "open with" Thunderbird asks —
  Thunderbird's own behaviour, left alone.
- **Test:** `python3 eumail/desktop/tests/family_door_test.py <unpacked
  thunderbird>` — headless, on a hard-link copy of the engine, a throwaway
  HOME/profile/runtime folder, one made-up POP3 account on a `.invalid`
  host: every op, the links, the colours, the door closing, nothing under
  `~/.thunderbird`. Passed 2026-11-20 against Thunderbird 160.0.

## What is where

| Path | What |
|---|---|
| `fetch.sh` | Fetches/moves Thunderbird for Android's source beside the repo (newest release tag, or the one named). |
| `android/apply.py` | **The layer.** Resets the tree to upstream, then: app id `com.eumeter.eumail`, name, client name sent to servers, the family colours (XML overlay + Compose patch), the family seam provider + links, the placeholder mark. Each change named and marked LAYER-ONLY or PATCH in its docstring. |
| `android/layer/` | The layer's own files: `kotlin/EumailFamilyProvider.kt` (the seam: accounts, inbox, search; read / unread since v2), `kotlin/EumailLinkActivity.kt` (eu://eumail/thread, reply, compose), the placeholder mark. |
| `android/build.sh` | Lays the layer, builds Thunderbird's release, signs with the family key → `android/out/eumail.apk`. |
| `desktop/install.sh` | Installs the desktop eumail (engine, layer, launcher, icon, menu entry). |
| `desktop/eumail` | The launcher (`~/.local/bin/eumail`): lays the layer, runs Thunderbird as eumail, hands `--link=eu://eumail/…` over. |
| `desktop/layer/` | `eumail.cfg` + `autoconfig.js` (defaults), `policies.json` (installs the door's extension), `chrome/` (colours), `extension/` (the door's MailExtension). |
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
