# eumail — the family's mail app

Started 2026-11-20. Jim: *"consider if it would be better to separate
email into a separate eumail and leave eumessages for socials and text,
with option to link them and show eumail in eumessages … eumail would start
nice and simple as just thunderbird, with eumeter retheming and suite
integration where it can be done nicely"*, and later: *"make sure the agent
thinks about and tries to bring eumail into eu design from base thunderbird
thinking about good optimizations"*.

How the folder works (scripts, layer, where upstream lives):
`eumail/CLAUDE.md`. This file is the plan, the rules for the layer and
the design walk-through.

## 1. What eumail is

**Thunderbird for Android** (MZLA / Mozilla, Apache-2.0,
github.com/thunderbird/thunderbird-android; the K-9 Mail lineage) with a
thin layer of ours, built exactly the way eubrowser is built from Firefox:

- upstream source lives **outside the repo** (`eumail/fetch.sh` →
  `~/Documents/GitHub/eumail-thunderbird/src`, at a release tag);
- the repo holds **only our layer and the scripts that lay it**
  (`eumail/android/apply.py`, `eumail/android/layer/`);
- `apply.py` resets the tree to what upstream shipped and re-applies every
  change by name, failing loudly when a release moves something.

Why Thunderbird rather than a client of our own: it is the mature open
Android mail client (IMAP, SMTP, POP3, OAuth for Gmail / Microsoft / Yahoo /
AOL / Fastmail and the rest, push via IMAP IDLE, OpenPGP, unified inbox,
threading, server-side search, autoconfig), maintained by a funded team.
Writing that again would take months and stay behind. A layer keeps every
security and protocol fix one `fetch.sh` + `build.sh` away.

## 2. The layer's rules

**May, as LAYER-ONLY** (new files beside upstream's; nothing of theirs edited):
resources that override theirs by name (colours, the launcher icon), new
Kotlin classes in the app module (the seam, link handling), new manifest
entries (laid by a named edit — the one kind of manifest patch allowed).

**May, as a PATCH** (a named `edit()` in apply.py, a few lines each):
identity (app id, name, client name sent to servers), colour values that
live in Kotlin (the Compose theme), dependency lines the layer's own
classes need, defaults (a `false` where upstream says `true`).

**May not, without Jim's sign-off:** change upstream behaviour beyond a
default, move or restructure upstream code, edit protocol / storage /
security code, or grow a patch past a few lines. Anything that would need
that is listed under §6 "needs patching upstream code" and waits.

**Never:** call it Thunderbird or show its logo (MZLA's trademarks) except
where a text is truly about Thunderbird (its authors, its desktop program,
donating to it — kept by name in apply.py); force a family app anywhere
(§5).

## 3. Taking an upstream release

1. `eumail/fetch.sh` (newest `THUNDERBIRD_*` release tag) or
   `eumail/fetch.sh THUNDERBIRD_x_y`.
2. `eumail/android/build.sh` — lays the layer (resetting the tree first),
   builds `:app-thunderbird:assembleRelease`, signs with the family key
   (debug key by default, as every family phone build; `--release` for the
   release key) → `eumail/android/out/eumail.apk`.
3. If an edit fails ("expected 1 of the text … found 0"), upstream moved
   that text: mend that one edit, nothing else.
4. `./install-phone.sh eumail` installs the last build (never rebuilds it).

The signature matters: eumail must carry the family key or the seam (a
signature permission) refuses it.

## 4. Stages

| Stage | What | State |
|---|---|---|
| **M0** | Identity (com.eumeter.eumail, "eumail" everywhere it isn't truly Thunderbird, client name), family colours (XML + Compose), placeholder mark, the family seam (`accounts`, `inbox`, `search`, read-only) and eu:// links (thread, reply, compose), install script entry | **written 2026-11-20**; apply.py laid cleanly on upstream main 2d881297d9 (2026-11-19); **never built** (Thunderbird's build is large and needs its own JDK; the layer's Kotlin was never compiled) |
| M1 | Quiet defaults (§6.1), telemetry off by default, funding prompts after the person's first month not first launch | not started |
| M2 | Family integration beyond the seam (§6.3): routine trigger "mail arrived", contacts shared with eumessages, eumeter use rows | not started |
| M3 | The real mark (Jim picks from candidates in `eumail/art/`) | candidates needed |
| M4 | Desktop = Thunderbird desktop + layer, like eubrowser desktop (Jim: "we can use thunderbird indeed as desktop email under the hood"): own profile/name/icon (M12), family colours, quiet defaults, the family door (socket `eumail.sock`, same shapes as the phone seam) and eu:// links — §9 | **written 2026-11-20**, headless end-to-end test passes on Thunderbird 160.0; not installed on Jim's computer yet |

## 5. Never force a family app

Jim, 2026-11-20: *"dont force attachments through euview, every … time we
let the users choose dont force"*. Attachments, saved files and links open
with the person's own choice — Android's chooser or their default app,
exactly as upstream does. euview, eufiles and eubrowser appear because they
register for those types like any app; eumail never routes to them, never
picks one without asking, never adds "Open in euview" as the only door.
The same holds in eumessages.

## 6. Design walk-through: Thunderbird's screens into the eu family

Reference: `docs/FAMILY_UI.md` (the family look), eu-look (palette,
`EuTopBar`, `EuSwitchRow`, `EuNavRow`, `EuListControls`: `EuSortButton`,
`EuViewToggle`, the gear's `View(…)`), memory rules: amber accent
(`#D4860A`, never logo orange as an interactive colour), tonal buttons by
default (filled only for weighty commits), icons over words for views,
sleek until asked (one "More"), everything selectable.

Two kinds of change: **[layer]** = done by the layer without touching
upstream code; **[patch]** = needs upstream code edited (kept small,
named, rebaseable — and anything beyond a few lines waits for Jim).

Thunderbird has two UI generations side by side: Compose screens (account
setup, onboarding, settings pieces, the new message list) themed by its
"Bolt" theme, and legacy XML screens (message view, compose, folder
lists) themed by Material 3 XML themes. The family colours reach both
(M0). Shapes, type scale and components differ per generation.

### 6.1 Account setup and onboarding
- *What it is:* welcome → address → autodiscovery (Thunderbird's ISPDB /
  provider's autoconfig) → OAuth or password → done. Good already: one
  field first, the rest only if autodiscovery fails — "sleek until asked"
  by nature.
- **[layer]** colours (done, M0). Name says eumail (done).
- **[patch, small]** skip the onboarding "import from Thunderbird desktop"
  prompt when no desktop is likely? — no: keep it (it is true and useful).
- **[patch, small, M1]** first-run funding / "support Thunderbird" prompt:
  defer (a default) rather than remove — it is honest about who builds it.
- Gmail/Outlook OAuth: upstream's client ids are registered to Thunderbird.
  A renamed app id may be refused by Google/Microsoft for those ids — **to
  check on the first build**; if refused, eumail needs its own OAuth client
  registrations (Jim's accounts, his decision), or password/app-password
  accounts until then.

### 6.2 Unified inbox and the message list
- *What it is:* the unified inbox + per-folder lists, threaded or flat,
  swipe actions, star, select mode, sort menu.
- **[layer]** colours (done): the accent on unread markers and the FAB is
  amber, surfaces warm.
- **[patch]** the sort menu and threaded/flat switch into the family's
  controls: `EuSortButton` (one icon button, the family's arrow) and
  `EuViewToggle` / the gear's `View(…)` (icons, never words). This needs
  eu-look's Kotlin compiled into Thunderbird's tree (copy as source, as
  the family's apps do) and the list screen's menu edited — **more than a
  few lines: waits for Jim's yes.**
- **[patch, one line each, M1] defaults:** threaded view on; swipe right =
  archive, left = delete with undo (upstream's choice already close);
  "show contact pictures" from the address book on; preview lines 2.
- *Trim (sleek until asked):* the message list's overflow carries ~10
  items; the family pattern is the plain few + one More. **[patch]** —
  waits.

### 6.3 The folder drawer
- *What it is:* account switcher at the top, unified inbox, folders,
  settings at the bottom.
- **[layer]** colours (done).
- *Optimisation:* "hide folders you never open" exists upstream (folder
  display classes); default it to show only Inbox, the special folders and
  folders with unread — **[patch, one default]**, M1.

### 6.4 Message view
- *What it is:* headers (collapsible), HTML body in a WebView, attachments
  row, reply / reply-all / forward, star, archive, delete, move.
- **[layer]** colours for the chrome (done). The HTML body keeps the
  sender's styling (a mail is not ours to restyle); upstream's dark-mode
  handling stays.
- Attachments: upstream's chooser stays the route (§5). **Nothing to build.**
- *Everything copyable:* the body is selectable upstream; header addresses
  long-press to copy — already so.

### 6.5 Compose
- *What it is:* from (identity), to/cc/bcc with contact suggestions,
  subject, body, attachments, signature, send / save draft / discard.
- **[layer]** colours (done).
- *Button weight:* Send is the screen's one weighty commit → filled amber
  is right by the family rule; upstream uses an icon in the bar — keep
  (icons over words).
- *Sleek until asked:* cc/bcc hidden behind one control upstream already.

### 6.6 Settings
- *What it is:* general (display, interaction, notifications, privacy,
  debug), per-account (fetching, sending, folders, notifications,
  security).
- **[layer]** colours (done).
- **[patch, M1, defaults]** telemetry ("Usage and technical data") OFF by
  default; "debug logging" off (already).
- The family's settings rows (`EuSwitchRow`, `EuNavRow`) would mean
  rewriting upstream's preference screens: **not done**; the colours make
  them sit in the family well enough until Jim says otherwise.

### 6.7 Family integration that fits naturally
- **eumessages' Email view** [layer, M0 built]: the seam `accounts`,
  `inbox`, `search`; eu:// links thread / reply / compose. eumessages
  chooses how mail shows (one place / two sides / mail stays in eumail) and
  which inboxes; it keeps no copy (docs/EUMESSAGES_CLIENTS.md §2).
- **"Mail arrived" as a routine trigger** [layer, M2]: eumail would offer
  a trigger over the seam (eu-common `FamilyTriggers`), fired from the
  layer's own listener on Thunderbird's `MessageListRepository` changes —
  layer-only if that listener API stays as it is.
- **Contacts shared with eumessages** [layer, M2]: both read Android's own
  contacts (each with the person's permission); nothing needs to pass
  between them.
- **eumeter use rows** [layer, M2]: "mail-use" rows (time + account, never
  who or what) via the seam `use`, like eumessages' mirror; opt-in.
- **Backups via eusafe** [layer, M2]: Thunderbird has its own settings
  export; mail itself lives on the servers. A seam `backup` of the settings
  export is possible; whether it is worth it is Jim's call.
- *Not done on purpose:* routing attachments to euview, saving files only
  via eufiles, opening links only in eubrowser (§5).

## 7. The seam (M0, written)

Authority `com.eumeter.eumail.family`, permission
`com.eumeter.permission.FAMILY_SEAM` (signature). It reads, and since
version 2 (2026-11-21, Jim: "why cant eumessage communicate with eumail")
marks mail read / unread. Nothing else changes: nothing is moved, deleted or sent.

| method | arg / extras | answer |
|---|---|---|
| `hello` | — | `version`, `app`, `offers` |
| `accounts` | — | `json`: `[{"id","name","address","folders":[{"id","name","inbox"}]}]` (S0: each account's Inbox and Archive) |
| `inbox` | arg = how many; extras `only` = `["<account>/<folder>"]` (absent = every Inbox) | `unread`, `json`: threads newest first |
| `search` | arg = words | `json`: threads |
| `read` (v2) | extras `ids` = thread ids (as `inbox` / `search` gave them) | `changed`: the references of the mails that went from unread to read (every unread mail of each thread, through Thunderbird's own `MessagingController.setFlag`, so the server learns it as from eumail itself) |
| `unread` (v2) | extras `ids` = mail references (what `read` answered) | `changed`: each one unread again (the exact way back) |

eumessages' Mark all read uses `read`, after its Undo chip has gone
(eumessages holds the batch 5 s, so an Undo in time never reaches eumail);
an eumail whose `hello` doesn't offer `read` is left alone and the chip says
so. **Unbuilt and unverified**: the thread lookup (`threads.root` in the
selection) and `setFlag(account, folderId, uid, Flag.SEEN, …)` are written
from Thunderbird's code as it stood, not compiled (§8).

A thread: `{"id","account","folder","subject","from","address","preview","time","unread","count"}`;
`id` = Thunderbird's message reference of the thread's newest message.

Links (VIEW, not BROWSABLE): `eu://eumail/thread/<id>`,
`eu://eumail/reply/<id>`, `eu://eumail/compose?to=<address>`.

Desktop: the same ops over the family socket `$XDG_RUNTIME_DIR/eu/eumail.sock`
(`hello`, `status`, `show`, `accounts`, `inbox` {max, only}, `search` {words,
max}, `open` {link}, `read` {ids: thread ids}, `unread` {ids: Message-IDs});
the answers carry the same `json` / `unread` / `changed`. On the desktop a
thread's mails are its subject's within its folder, as the inbox groups them;
read / unread use `messages.update` (extension 1.2, permission
`messagesUpdate`). §9.

## 8. Checks before the first build

- Thunderbird's JDK and Gradle needs at that tag (`build.sh` uses its own
  wrapper).
- `apply.py` edits all land (it says which one failed if not).
- The layer's Kotlin compiles against that tag's internals
  (`LegacyAccountManager.findAll`, `MessageListRepository.getThreadedMessages`,
  `MessageReference`, `MessageHomeActivity.actionDisplayMessageIntent`,
  `MessageActions.getActionReplyIntent`) — written against main 2026-11-19.
- Gmail / Microsoft OAuth with the renamed app id (§6.1).

## 9. The desktop (M4)

Mozilla's own Thunderbird release, untouched, with our layer beside it —
eubrowser desktop's mechanism exactly. How it works, file by file:
`eumail/CLAUDE.md` › "The desktop". In short:

- **Install** `./install-desktop.sh eumail` (→ `eumail/desktop/install.sh`):
  under `~/.local`, no sudo; the engine fetched once at the pinned release
  by `scripts/mozilla-engine.sh` (shared with eubrowser, SHA-256 checked);
  Thunderbird's own updater keeps it current after that, as Firefox's does
  for eubrowser. The launcher re-lays the layer at every start.
- **Separate** from any Thunderbird: own profile, window class, remoting
  name, menu entry; never reads or writes `~/.thunderbird`.
- **Look**: colour tokens only (amber accent; warm grounds on the dark
  side); Thunderbird's own accent choice, when the person makes one, wins.
- **Quiet**: telemetry, usage data and crash reports off by default
  (`defaultPref`, the person can turn them on); no "default mail app"
  question. Thunderbird's updater, its news and donation notes stay (the
  phone's M1 decides the latter first).
- **The family door**: a MailExtension (public API, installed by policy)
  ↔ native messaging ↔ `eumail-family.py` serving the socket while eumail
  runs. It reads, and marks read / unread (`read`, `unread`, 2026-11-21);
  open/reply/compose only bring eumail's window forward.
  Desktop ids are Message-IDs, so a phone thread link opened on the
  computer finds nothing (eumail comes forward); making ids portable would
  mean the phone seam answering Message-IDs too.
- **eumessages desktop shows eumail's mail** (2026-11-20), the phone's
  way: Settings › Mail with the same three choices and "Which inboxes"
  (same words, same pref names), the Messages | Email sides or one place,
  search reaching eumail ("In eumail"), opening / Reply / Write to / a new
  mail as `eumail --link=eu://eumail/…`, and "eumail is closed — Open"
  when the door doesn't answer. One copy of the rules and screens:
  `eumessages/src/main/kotlin/com/eumeter/eumessages/shared/` (`MailView`,
  `MailParts`) compiled by both apps; `eumessages-desktop/…/DeskEumail.kt`
  asks `eumail.sock` (`accounts`, `inbox` {max, only}, `search` {words,
  max}, `show`) instead of `EuSeam.call`. Nothing of the mail is kept.
  Both Email sides have the same sort (Date / From / Subject): shared
  `MailSortBar` / `rememberMailSort` in `MailParts.kt` on eu-look's
  `EuListBar` / `rememberEuSort`, kept in each app's own prefs.
  Without eumail on the computer the inbox is as it was. Open: eumail's
  own desktop notifications (Thunderbird's) still reach eumessages as
  "Thunderbird" when that source is on; the phone drops eumail's, the
  desktop can't yet tell eumail's Thunderbird from another one.
- **Trademarks**: nothing redistributed or modified; what we add says
  eumail and shows M12; Thunderbird's own windows still say Thunderbird,
  which is true.
- **Open for Jim**: Thunderbird's Settings shows "managed by an
  organization" because the door's extension is installed by policy (the
  alternative is sideloading it into the profile with
  `extensions.autoDisableScopes` relaxed — no notice, more moving parts).

