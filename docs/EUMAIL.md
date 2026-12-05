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
  **Confirmed refused** (Google, 2026-11-23: `Error 400:
  redirect_uri_mismatch`): eumail now signs in only through clients of its
  own, and until there are any, setup asks for a password. §10.1.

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
- Gmail / Microsoft OAuth with the renamed app id: answered, §10.1.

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
  eumail and shows M12. Since 2026-11-23 the windows say eumail too (§10.2:
  Thunderbird's brand files are answered by ours at run time), and About
  says plainly that eumail is Mozilla Thunderbird, unchanged.
- **No policy since 2026-11-23** (§10.20): the door's extension is laid in
  the profile's extensions folder, so Settings no longer says "managed by
  an organization".

## 10. Round 2026-11-23 (MAIL-1 … MAIL-14)

Jim's points are in `docs/ROUND_2026-11-23.md`. What the layer does now,
and the designs for what it cannot do yet. Desktop parts are in
`eumail/desktop/layer/` (`eumail.cfg`, `ui/EumailUi.sys.mjs`, `ui/brand`,
`ui/start.html`, `chrome/eumail-chrome.css`) and are checked by
`eumail/desktop/tests/ui_test.py` (headless, Thunderbird 160.0: 76 checks since the composer, §10.6).
Phone parts are in `eumail/android/apply.py` and `layer/kotlin`; the phone
is **unbuilt** (apply.py lays cleanly on THUNDERBIRD_25_0; nothing compiled).

**How the desktop layer reaches inside the windows.** `eumail.cfg` now runs
with the program's own rights (`general.config.sandbox_enabled` false in
`autoconfig.js`, as eubrowser's does) and loads eumail's one module,
`EumailUi.sys.mjs`, laid beside the engine in `eumail-ui/`. Each visible
thing it adds has an `eumail.*` setting to turn it off. Thunderbird's files
are untouched.

### 10.1 Signing in with Google, Microsoft, Yahoo (MAIL-1)

**Cause.** Thunderbird for Android signs in with Google using Thunderbird's
own OAuth client (`560629489500-…`), registered for the app id
`net.thunderbird.android`, and sends the person back to
`<app id>:/oauth2redirect` (`TbOAuthConfigurationFactory`, release flavour).
Our layer changed the app id to `com.eumeter.eumail`, so eumail asked
Google to return to `com.eumeter.eumail:/oauth2redirect` with a client that
only knows `net.thunderbird.android:/oauth2redirect`: `Error 400:
redirect_uri_mismatch`. Microsoft (`msauth://net.thunderbird.android/<hash
of Thunderbird's key>`), Yahoo, AOL, Fastmail and Thundermail are the same
in kind: each client names Thunderbird's app, so they fail, or (Microsoft)
hand the answer to Thunderbird if it is installed. Answering
Thunderbird's address from eumail would work technically, but it would be
eumail passing itself off as Thunderbird to Google: not done.

**What the layer does now.** `EumailOAuthConfigurationFactory` (layer-only)
takes upstream's list of servers, endpoints and scopes and swaps in
eumail's own client and return address from
`eumail/android/oauth-clients.properties`; one line in Thunderbird's Koin
module points at it. A provider with no eumail client is left out of the
list, so account setup offers a password instead (Thunderbird's own path
for servers without sign-in): no more dead end at Google. apply.py adds an
intent filter for any return address whose scheme is not the app id.
Today the file is empty, so: **Gmail works with an app password** (Google
account › Security › 2-Step Verification › App passwords), Outlook.com
likewise where Microsoft still allows passwords (personal accounts mostly
do not).

**Decided 2026-11-23 (Jim: "use your judgement what's best"): Google
signs in through an iOS-type OAuth client of eumail's own, registered by
Jim under jimbonesgit; app passwords stay as the way that always works.**
The routes weighed, each checked against Google's pages that day:

| Route | What it needs | Weekly sign-in? | Upstream patch | Screens |
|---|---|---|---|---|
| (a) The Google account already on the phone, through Android's `AccountManager` with token type `oauth2:https://mail.google.com/` (FairEmail's route) | Still an **Android-type client registered by package + SHA-1**: Google Play services tells apps apart that way (FairEmail: its quick setup "is not available for third party builds, such as the F-Droid build, because Google approved the use of OAuth for official builds only"). No new manifest permission (Android's account chooser, `newChooseAccountIntent`, needs none; `GET_ACCOUNTS` only to list accounts silently). Google's current Android pages no longer document this route at all (they send apps to `AuthorizationClient`); it works today by inheritance and could be closed. | No (Play services holds the grant) | **Large**: Thunderbird's account setup and its token store (AppAuth state with refresh tokens) would both need a second path for tokens from Android — far beyond "a few lines" | Google's own consent sheet |
| (b1) **iOS-type client** of eumail's own, return address `com.googleusercontent.apps.<id>:/oauth2redirect` | Jim registers it (steps below) | **No**, if the project is *In production* (Testing = every 7 days) or *Personal* | **None more**: the layer is already built (`EumailOAuthConfigurationFactory`, `oauth-clients.properties`, apply.py's intent filter) | Google's sign-in page in the browser, naming eumail; an "unverified app" warning first unless Personal |
| (b2) Android-type client + Google's `AuthorizationClient` | `play-services-auth` (not in the foss build eumail uses) and an access token each hour with no refresh token on the phone | No | Large (same token-store problem as (a)) | Google's consent sheet |
| (c) App password | 2-Step Verification on, one password per device (Google account › Security) | No | None (works today) | Thunderbird's password field |

Why (b1): it is the only one that needs no more code, keeps upstream's own
sign-in (AppAuth, browser, refresh tokens) exactly as Thunderbird uses it,
and its screens are honest (Google's page says "eumail"). Google's own
native-app page says "Custom URI schemes are no longer supported on Android"
(Android-type clients) — an iOS-type client's return address is the form
Google's iOS sign-in itself uses; using it from Android is not what Google
intends, and Google could close it: then (c) remains, and (a) is the
designed next step (cost: about a week of layer code plus two upstream
hooks — Jim's sign-off). Google's "Personal" project mode ("your app is
restricted exclusively to your Google Account, does not display the
unverified app screen, and does not need to go through verification") fits
Jim alone; whether it allows the restricted Gmail scope is not stated on
that page, so the checklist tries it first and falls back to *In
production*, unverified (a warning screen, at most 100 people; verification
for the restricted scope includes Google's paid security assessment).
Nothing new is asked of the phone: no permission is added.

**Jim's checklist — Google** (public identity jimbonesgit, never the private account):
1. console.cloud.google.com, signed in as jimbonesgit › new project "eumail".
2. Google Auth Platform › Get started: try **Personal** (console.cloud.google.com/auth/overview/personal); if it refuses Gmail's scope, **External**, app name eumail, your public address.
3. Data access › Add scope `https://mail.google.com/`.
4. Audience: if External, press **Publish app** (In production). Never leave it in Testing (sign-in lapses every 7 days).
5. Clients › Create client › **iOS**, bundle ID `com.eumeter.eumail` → copy the client ID `NNN-xxx.apps.googleusercontent.com`.
6. In `eumail/android/oauth-clients.properties`: `google.client_id=NNN-xxx.apps.googleusercontent.com` and `google.redirect_uri=com.googleusercontent.apps.NNN-xxx:/oauth2redirect`.
7. `eumail/android/build.sh`; apply.py prints "OAuth sign-in through eumail's own clients: google".

**Jim's checklist — Microsoft** (Outlook.com, Hotmail, work accounts):
Entra admin centre (entra.microsoft.com) as jimbonesgit's Microsoft account ›
App registrations › New: "eumail", *any organisational directory and
personal Microsoft accounts* › Authentication › Add a platform › Android:
package `com.eumeter.eumail`, signature hash `tRbyUN7KbtCkj/qUz7YMjCRaI10=`
(debug key) › API permissions › Add › APIs my organisation uses ›
"Office 365 Exchange Online" › delegated `IMAP.AccessAsUser.All`,
`SMTP.Send`, plus `offline_access` (Microsoft Graph). Then
`microsoft.client_id=<Application (client) ID>` and
`microsoft.redirect_uri=msauth://com.eumeter.eumail/tRbyUN7KbtCkj%2FqUz7YMjCRaI10%3D`.
Microsoft needs no verification for personal accounts (a work account's
administrator may have to approve an unverified publisher); no weekly
lapse. Same reasoning as Google's (b1): no code beyond what is built.

The older notes, kept for the detail they give:

- *Google.* Google stopped app-own return addresses for **new Android-type
  clients** ("Custom URI schemes are no longer supported on Android",
  Google's native-app OAuth page); Thunderbird's older client is
  grandfathered. An Android-type client (package `com.eumeter.eumail`,
  SHA-1 of the signing key: debug key
  `B5:16:F2:50:DE:CA:6E:D0:A4:8F:FA:94:CF:B6:0C:8C:24:5A:23:5D`; release:
  `keytool -list -v -keystore eumeter-upload.jks -alias eumeter`) would
  need Google Play services' sign-in API, which the foss build has not and
  which is not a small patch. What remains:
  1. **an iOS-type client** (Google Cloud console › new project "eumail" ›
     OAuth consent screen: External, name eumail, scope
     `https://mail.google.com/` › Credentials › OAuth client ID › iOS,
     bundle ID `com.eumeter.eumail`). It gives `NNN-xxx.apps.googleusercontent.com`;
     put it in `google.client_id` and
     `com.googleusercontent.apps.NNN-xxx:/oauth2redirect` in
     `google.redirect_uri`. This is how several open mail apps do it; it
     uses an iOS client on Android, which Google does not intend, and
     Google could close it.
  2. keep app passwords (works today, nothing to register).
  Either way `https://mail.google.com/` is a *restricted* scope: in
  "Testing" only listed test users can sign in and their sign-in lapses
  every 7 days (eusync met this, 2026-09-05); "In production" without
  Google's verification shows an "unverified app" screen and stops at 100
  people; verification for restricted scopes includes a yearly paid
  security assessment. For Jim alone: production, unverified, is enough.
- *Microsoft.* Entra admin centre › App registrations › New (accounts in
  any organisation and personal Microsoft accounts) › Authentication › Add
  platform Android: package `com.eumeter.eumail`, signature hash (debug key:
  `tRbyUN7KbtCkj/qUz7YMjCRaI10=`; release:
  `keytool -exportcert -alias eumeter -keystore eumeter-upload.jks | openssl sha1 -binary | openssl base64`)
  › API permissions (delegated): `IMAP.AccessAsUser.All`, `SMTP.Send`,
  `offline_access`, `openid`, `profile`, `email`. Then `microsoft.client_id`
  = the Application (client) ID, `microsoft.redirect_uri` =
  `msauth://com.eumeter.eumail/tRbyUN7KbtCkj%2FqUz7YMjCRaI10%3D` (the
  hash URL-encoded; a release-signed eumail needs its own line).
- *Yahoo / AOL:* a Yahoo developer app with Mail read/write, return
  address `com.eumeter.eumail://oauth2redirect` if Yahoo accepts it
  (not checked). *Fastmail* registers clients on request.
- Then rebuild (`eumail/android/build.sh`): apply.py prints which providers
  sign in.

**Desktop:** not affected. eumail desktop is Mozilla's unmodified program
and signs in with Thunderbird desktop's own clients, which Google and
Microsoft accept for it; the consent screen says Thunderbird, which is
true.

### 10.2 The name and the mark inside the desktop windows (MAIL-2)

Thunderbird asks a handful of brand files for its name and logo
(`chrome://branding/…` and Fluent's `branding/brand.ftl`). `EumailUi`
answers them with eumail's (`ui/brand/brand.dtd`, `brand.properties`,
`ui/l10n/branding/brand.ftl`, and pictures drawn at install from M12 on
the family's dark tile by `install.sh`). So the title bar, Settings, About,
the account hub's header, questions and permission prompts, and the system
notifications (Gecko names them by the brand's short name) say **eumail**;
the window icon follows the brand name too (Gecko looks up the icon named
after it: `eumail`, which install.sh puts in the icon theme). Texts that
name Thunderbird outright (its licence, help pages, donation pages, the
updater's notes) are not brand files and keep the name, which there is
true. About's codename picture (Thunderbird's art) is hidden; About's
trademark line says "eumail is Mozilla Thunderbird, unchanged, with the eu
family's layer over it". `eumail.brand` = false brings Thunderbird's own
back. Not covered: the account hub's background picture (Thunderbird's
art, no logo), and the compose window's own icon on desktops that use a
window's icon rather than its menu entry (Thunderbird ships that picture
inside the engine; GNOME uses eumail.desktop's). The phone layer's sweep
(apply.py `rename_thunderbird`, KEEP_* lists) was rechecked against
THUNDERBIRD_25_0: only funding and component-catalogue texts keep the word.
Desktop icon: the rounded `#0D0A08` tile from eubrowser's `build_icon.py`
(confirmed).

### 10.3 The window's size (MAIL-3)

Two causes. (1) Thunderbird's first window is the full height of the screen
and 90 % of its width, maximised outright below 1422 px; GNOME maximises a
window that size by itself, every start. (2) Thunderbird notes size and
place as they change but writes them to the profile 30 s later or at a
clean quit, so a session ended by logging out, a crash or a kill forgets
them. The layer: once per profile, an ordinary window (at most 1180 × 780,
under four fifths of the screen, centred); and the size is written about
two seconds after the window stops changing, when it loses focus, and as
it closes (Thunderbird's own writer, called sooner). Tested: a window
resized to 940 × 640 and killed reopens at 940 × 640. Nothing was resetting
the profile.

### 10.4 Closing the open mail (MAIL-4)

A ✕ at the top of the message pane while a mail is shown, and Esc (outside
text fields): nothing selected, a plain area. **Later — the grid:** the
plain area is where the family grid would start (docs/GRID_PRINCIPLE.md):
the start page (§10.10) is already ours, so it can become eumail's grid
page (tiles: unread per account, today's mail from people, a search) with
long hold to arrange and "back to the suggested arrangement". Needs Jim's
picture of what goes on it.

### 10.5 Tabs (MAIL-5)

Thunderbird already opens a mail in a tab on double click, Enter and middle
click (`mail.openMessageBehavior` 2, its default) and reopens the last
session's tabs. The layer keeps the tab bar always shown
(`mail.tabs.autoHide` false: with one tab Thunderbird hid it, which reads as
"no tabs"), and writes sizes promptly (§10.3); Thunderbird writes its tab
list every few seconds itself. Windows that still open: a `.eml` file
opened from the file manager, "Open in new window" on the context menu
(the person's explicit choice), and writing a mail (§10.6).

### 10.6 Writing a mail without a new window (MAIL-6)

Jim: *"new mail on eumail should open collapsible tab bottom right above the
main email area, so can navigate behind across emails… Don't like anything
ever opening a new window"*. **Built (desktop, 2026-11-23), way 2 below: our
own small composer**, `layer/ui/EumailCompose.sys.mjs` + `compose.css`,
checked by `ui_test.py`. Not yet seen in a real window.

- **Where.** A pane at the bottom right of the main window, over the mail
  area (never taller than it), with the list and the mail behind it still
  usable. Several at once stand side by side, the newest to the left
  (Gmail's stack); when the window is too narrow the older ones fold. Each
  folds to a bar ("Lunch on Friday — to Anna"; click to open again), and
  **⤢ moves it into a tab** of its own (a long mail; ⤡ brings it back to the
  corner). No window opens, for anything: Write, `c`, Ctrl+N, Reply / Reply
  all / Forward (buttons, menus, Gmail's `r a f`), a draft opened from
  Drafts, "Edit as new", a `mailto:` link in a mail, and `eumail mailto:…` /
  `eumail -compose …` from outside (the `eu://eumail/compose` links of
  eumeter, eumessages, eufiles) all open a pane.
- **How it reaches Thunderbird.** Thunderbird's own `ComposeMessage` (every
  Write / Reply / Forward of the main window and of a message window goes
  through it) is wrapped; `mailto:` links through the `MailLinkParent`
  actor's handler; the command line through our own handler ahead of
  Thunderbird's (`a-eumail-compose`). Thunderbird's code is untouched.
- **Sending is Thunderbird's.** The mail is made and sent by Thunderbird's
  own send code without a window (`nsIMsgCompose` + `sendMsg`, exactly what
  its extensions' `messages.sendMessage` uses in 160): the identity (From:
  when there are several), its SMTP server, the Sent copy, HTML or plain
  ("Auto": plain when nothing needs HTML, both parts otherwise), the Outbox
  when offline. Undo send (§10.17) holds it 10 s first ("Sending … · Undo ·
  Send now"). A reply carries In-Reply-To / References and marks the mail
  replied; a forward marks it forwarded.
- **What the pane does.** To / Cc / Bcc with suggestions from the address
  books (and the addresses Thunderbird collected), Subject, the text (bold,
  italic, underline, lists, quote, link, remove formatting behind "Aa";
  "Plain text only" in ⋯), attachments (Attach, or drop files on the pane),
  the identity's signature (under the text, above the quote; Thunderbird's
  signature settings), a reply's quote folded under the text behind "···"
  (Gmail's), a forward with the mail and its files, Ctrl+Enter to send,
  Thunderbird's own two questions in the pane (no subject; "attached" in the
  text and nothing attached, from its attachment-reminder words), templates
  (⋯ › Insert template / Save as a template: Thunderbird's Templates folder,
  Gmail's canned replies).
- **Drafts.** Saved to the identity's Drafts 15 s after the last change
  (`eumail.compose.autosave_seconds`), on ✕ ("Saved in Drafts"), before
  quitting and before the main window closes; one copy only (the previous
  one is taken away). Discard removes it from Drafts too. A draft's files are
  copied to private temporary files when it is opened, so they stay when
  the draft they came from is replaced.
- **Quoted mail is made safe** before it enters the pane (Gecko's own
  sanitizer: no scripts, no handlers, no forms, no remote pictures, no style
  sheets; the text area is contained so nothing in it reaches outside).
- **Thunderbird's full compose window stays reachable** for what the pane
  does not do (encryption, return receipts, priority, other formats):
  ⋯ › "Open in the full composer" (carries over what is written), or Shift
  with Write / Reply / Forward (Thunderbird's "other format" key). That window
  is still put at the main window's bottom right (`eumail.compose.corner`).
- **Switches** (gear): "Write in the main window" (`eumail.compose.pane`;
  off = everything as Thunderbird, a window), "Replies and forwards there
  too" (`eumail.compose.pane_replies`), "Send later (beside Send)"
  (`eumail.compose.send_later`).
- **Not in the pane:** S/MIME / OpenPGP, return receipt, delivery status,
  priority, vCard, spell-check language choice (the system's spell check
  runs), inline pictures from the clipboard. Thunderbird's full composer has
  them.

**Send later (§10.17 "schedule send"), built:** the ▾ beside Send offers
Gmail's choices — Tomorrow morning (08:00), Tomorrow afternoon (13:00), Monday
morning (08:00; left out when that is tomorrow), Pick a time…. The mail is
saved in Drafts with an `X-Eumail-Send-At` header and listed in the
profile's `eumail-scheduled.json`; eumail sends it at the time (checked every
30 s) through the same send path, takes it out of Drafts and off the list.
One whose time passed while eumail was closed is sent soon after the next
start and the main window says so ("Sent “…”: it was to go tomorrow 08:00,
while eumail was closed"). Gear › "Scheduled mails (n)": each with Send now ·
Edit · Don't send (keep in Drafts). Opening a scheduled draft takes it off
the schedule and says so; Send ▾ schedules it again. Plainly: it goes only
while eumail runs (as Thunderbird's "Send Later" extension); a server that is
unreachable at the time is tried again (5 times) and then reported.

The three ways weighed before building (kept for the record):
1. *Load the composer page inside a panel of the main window*:
   `messengercompose.xhtml` (~10 000 lines) assumes it owns its window;
   following that every monthly release: rejected.
2. *Our own small composer* sending through Thunderbird's send code: **built**.
3. *Wait for upstream* (bug 449299, open since 2008): no date.

### 10.7 The side bar (MAIL-7)

Hidden once per profile (contacts, calendar, tasks, chat); its button stays
at the bottom left of the window, and the gear has "Side bar: contacts,
calendar, tasks, chat" to bring it back.

### 10.8 Folders in use (MAIL-8)

A folder holding no mail (itself and everything under it) is left out of
the folder list, unless it is Inbox, Sent, Drafts, Templates, Bin, Junk,
Archives, Outbox, a saved search, a favourite, or the folder open. The
gear's "Show empty folders" shows all (`eumail.folders.show_empty`).
Thunderbird now asks every folder's count when it checks mail
(`mail.server.default.check_all_folders_for_new`), so mail filed into a
folder makes it appear; a new account's folders can show for a moment
before their counts arrive.

### 10.9 A conversation with my replies (MAIL-9)

**Replaced 2026-11-24 by eumail's own view, §11.** What follows is history.

Turned on: Thunderbird's own conversation view (`mail.thread.conversation.enabled`).
Its code ships in the release; only its Settings switch is left out of
release builds and upstream calls it an early preview. Selecting a thread
shows its mails from every folder, the person's own replies from Sent
among them, one open at a time, each opening in place. The gear's
"Conversation view" turns it off. (The research note
`docs/research/THUNDERBIRD_VS_GMAIL.md` §1.1 says this pref "does nothing
in the release build": checked against 160's code, it does.)
`mail.identity.default.fcc_reply_follows_parent` is **not** set: on Gmail
the server already keeps a sent copy, so filing another beside the
original may double each reply; to be tried on a real Gmail account first.

**The fuller view — Thunderbird Conversations (extension), designed, not
bundled** (the lead's decision this round): MPL-2.0, ~24 000 people, the
Gmail look (one column of cards, quick reply at the foot, own replies
inline). It would be installed by `policies.json` (`ExtensionSettings`,
normal_installed, from addons.thunderbird.net, so its own updates arrive)
with its options preset through `3rdparty` policy keys where it reads
them. It replaces the reading pane and has broken on monthly releases.
Not bundled after the channel decision (§10.16): Thunderbird's own view is
on, and its duplicate-entries fix (bug 2087742) arrives with 162; Gmail's
keys, undo send and the rest are eumail's own code (§10.17), so no
third-party extension is bundled.

### 10.10 Our own start page (MAIL-10)

`ui/start.html`: the mark, "eumail", "Pick a mail on the left to read it
here." In the family's grounds, light or dark; nothing fetched, no script.
Set by `mailnews.start_page.url` (defaultPref) to the file beside the
engine; Thunderbird's own (live.thunderbird.net: news, donation) is no
longer shown.

### 10.11 Gmail's "send as" addresses (MAIL-11)

What exists: Gmail's other addresses and names ("send as") live only in
Gmail's settings; IMAP does not carry them. The Gmail API's
`users.settings.sendAs.list` gives them, with the scope
`gmail.settings.basic` (or `gmail.readonly`) — a scope neither Thunderbird
nor eumail is granted (mail.google.com covers IMAP/SMTP, not the API's
settings).

Built (no new scope): the gear's "Your other addresses (send as)…" opens
the account's settings where Thunderbird's "Manage Identities…" adds each
address and name; Thunderbird then picks the right one when replying to
mail sent to it.

The full import, designed: after a Gmail account is added, our extension
asks once "Bring over your other Gmail addresses?" → a Google sign-in for
`gmail.settings.basic` alone (eumail's own Google client, §10.1; desktop:
the extension's `identity.launchWebAuthFlow`) → `sendAs.list` → one
Thunderbird identity per address (`accounts.identities` API in a
MailExtension: create with name, address, reply-to, signature), the default
one first. It needs eumail's own Google client (Thunderbird's is not ours
to ask for more) and a second restricted-ish scope on the consent screen.
Phone: same steps through the seam later.

### 10.12 How often mail is checked (MAIL-12)

**Defaults, plainly.** Desktop (Thunderbird's): IMAP accounts get new mail
in the open folder at once (push, "IDLE"), and check every 10 minutes
(`mail.server.default.check_time`); eumail adds: every folder's count on
each check. Phone (Thunderbird for Android): every 15 minutes
(`EmailCheckFrequency.DEFAULT`), push off.

Desktop, built: the gear lists each account with how its mail arrives, in
words ("at once in the folder that is open (push), the rest every 10
minutes — change…"), opening that account's server settings where both
are set. Phone, **laid 2026-11-23 (unbuilt)**: the same line at the top of
the folder drawer under the account ("New mail arrives at once · also checks
every 15 minutes", "Checks every 15 minutes · push off"); a tap opens its two
choices (push on/off, "Change" the interval → Thunderbird's Fetching mail
screen). A layer file plus one line in the drawer: §10.21. Phone default
since then: push on for a new IMAP account's Inbox.

### 10.13 The gear, and eumail against the family look (MAIL-13)

Built: desktop gear at the top right, before Thunderbird's own menu button
(the family's order: quick choices, then "Open settings" last); phone: a
gear in the mail list's top bar opening Settings (a small patch in
`MessageHomeActivity`; Thunderbird's own stays at the drawer's foot).

Differences from `docs/FAMILY_UI.md`, and what the layer can do:

| Family rule | eumail today | What the layer can do |
|---|---|---|
| §1 colours: amber accent, warm grounds | done (tokens, both platforms); light side keeps Thunderbird's grounds on the desktop | the light grounds too: same token file, one block — visible, Jim's eye |
| §2 type: platform font, 14/16 sizes | Thunderbird's font size and density settings | defaults `mail.uidensity`, font size: visible, Jim's call |
| §3 one-line labels | Thunderbird wraps some | nothing cheap |
| §5 top bar: plain row, 48 dp | Thunderbird's unified toolbar (customisable) | colours only |
| §6 the gear, last at the top right, "Open settings" last | built (desktop: before Thunderbird's ≡ menu, which stays) | — |
| §6 menus text only, ordered by use | Thunderbird's menus have icons and long lists | not ours to reorder |
| §8 settings rows | Thunderbird's Settings page | colours only |
| §10 button weight: tonal by default | Thunderbird's primary buttons are filled (amber via tokens) | a CSS rule making `.primary` buttons tonal: visible, Jim's call |
| §16 tabs: the family strip | Thunderbird's tab strip, tinted | colours only (the doc already lists it as other people's chrome) |
| §18 window reopens as left | built (§10.3) | — |
| §18 notification orb | Thunderbird's own notifications, now named eumail | nothing (Thunderbird posts them) |

The cheap ones that are not visible choices were done (colours, the gear,
the window). Density, font size and tonal primary buttons change how
Thunderbird looks, so they wait for Jim.

### 10.14 eubrowser and eumeter (MAIL-14)

All through the family seam (phone) and socket (desktop); every one is an
offer beside the person's own choice, never the route.

**Desktop, built 2026-11-23** (`EumailUi.sys.mjs`, checked by `ui_test.py`
against a stand-in eumeter socket):
- **Links → eubrowser's window as tabs: already so, nothing added.** Read in
  160: a link in a mail goes to `openLinkExternally` → the system's default
  handler (no question for http/https). When eubrowser is the default,
  its menu entry runs `eubrowser %u`, which hands the address to the
  eubrowser already running (Firefox's remoting) and Firefox opens an outside
  link as a tab of its window. Any other default browser is used as it is.
- **"Copy link to this mail"** (a mail's menu): `eu://eumail/thread/<Message-ID>`,
  which an eumeter note turns into a link back to the mail. eumeter's socket
  has no op that adds a link to a note (its ops: open, pin, capture, …), so
  "Link to eumeter note" is this copy, not a direct write.
- **"Remind me in eumeter" ▸ Later today / Tomorrow / This weekend / Next
  week / Without a time** — eumeter's `capture` op (eu-common FamilyCapture:
  kind reminder, text = subject — sender, `at`, link = the mail's eu:// link;
  eumeter asks the person the first time). Shown only while eumeter's socket
  is there; the main window says what eumeter answered.
- **"Put on eumeter's home"** — eumeter's `pin` op (eumeter asks where).
- **Attachments: "Open with" ▸** every program this computer lists for the
  file's kind (the `.desktop` files under XDG_DATA_HOME / XDG_DATA_DIRS, as a
  file manager reads them), the system's default first, nothing put first for
  being ours; euview appears where its entry lists that kind; eufiles lists
  only folders (`inode/directory`), so it is offered for none. Saved to a
  private temporary file (Thunderbird's own), started with `gio launch`.
  Thunderbird's own Open (the default program) is unchanged above it.
- Switch: gear › "eumeter on a mail's menu" (`eumail.family.menu`),
  "\"Open with\" on attachments" (`eumail.attachments.open_with`).

The design notes as written before (the phone side is still design):
- **Links in a mail → eubrowser's open window as a tab.** Thunderbird hands
  links to the system's default browser; when that default is eubrowser,
  eubrowser already opens them as tabs in its open window. Nothing to
  force: eumail could add "Open in eubrowser" to the link context menu
  (MailExtension `menus` API) when eubrowser answers its socket.
- **A mail linked from an eumeter note.** eumail's door already answers
  `open` with `eu://eumail/thread/<id>` (desktop id: Message-ID). Add
  "Copy link to this mail" (extension menu, phone: share target) giving
  that link, which eumeter's editor turns into a tappable link. Portable
  ids (the phone answering Message-IDs) make one link work on both.
- **A reminder from a mail.** "Remind me…" on a mail (menu) → eutime/
  eumeter's reminder op over the seam with the subject and the eu:// link;
  the reminder opens the mail. Needs eumeter's reminder op to accept a link.
- **eusafe filling.** Thunderbird keeps its own saved passwords; eusafe
  could fill the account hub's password field the way it fills eubrowser's
  (eubrowser's `EulockFill` module, loaded by eumail.cfg the same way).
- **eufiles for attachments.** Thunderbird's "Save" asks the system's file
  chooser; eufiles is offered there only if the person made it their file
  chooser. "Save to eufiles…" on the attachment menu would be an offer
  beside Save, never instead.

### 10.15 Questions for Jim (this round)

1. ~~Google sign-in~~ decided (§10.1): an iOS-type client; the checklist is there.
2. ~~Desktop channel~~ decided (§10.16): monthly.
3. ~~Compose in the main window~~ built (§10.6, way 2: our own composer).
4. Visible looks: tonal primary buttons, density, font size, the light
   side's grounds (§10.13).
5. ~~Phone: the "how often checked" line~~ built (laid, unbuilt), §10.21.
6. `fcc_reply_follows_parent` on a real Gmail account: try it?

### 10.16 Which Thunderbird the desktop follows: the monthly channel (decided)

Jim, 2026-11-23: "dont have strong opinions a priori, it depends on other
factor considerations". **Decision: Mozilla's monthly "release" channel,
as today; reconsider when the next long-term release (ESR, expected July
2027) has caught up with the profile's version.** The factors, checked:

| Factor | Monthly (160 → 161 …) | ESR 153 |
|---|---|---|
| The conversation view eumail turns on (§10.9) | yes; its fix for duplicate entries (bug 2087742) lands in 162 | its code is in 153 (UI component landed in 144, bug 1935043; fixes to 148) but the 162 fix is not |
| Account hub, browser sign-in (153 announcement) | yes | yes |
| MailExtension APIs the family door uses (`accountsRead`, `messagesRead`, `messagesUpdate`, `compose`, `nativeMessaging`) | yes | yes (all older than 128) |
| eumail's own module (EumailUi: keys, undo send, search, snooze, labels…) | reaches into Thunderbird's windows, so a release can move something; every touch fails quietly to "not there", and the two headless tests re-check all of it against a new engine in about four minutes | moves once a year |
| Extensions (research §5.1) | none bundled any more (§10.17): Quicktext's "ESR only" does not apply; Send Later and tbkeys-lite would keep up anyway | — |
| Security fixes | every release | backported to ESR |
| **The profile** | Jim's profile was made by 160 | **Thunderbird refuses a profile last opened by a newer version**: going to 153 means a new profile (accounts set up again) |

The last row decides it now; the others lean monthly too, because nothing
of ours depends on an extension's internals. What follows from it:
`install.sh` says `CHANNEL=release`, refuses an ESR version, refuses an
engine older than the profile's `LastVersion`, and warns if the engine's
own update channel (defaults/pref/channel-prefs.js) is not "release";
Thunderbird's own updater (Mozilla-signed, unchanged) does the rest.
Upkeep: after a monthly update, run `ui_test.py` and `family_door_test.py`
on a copy of the new engine (they make a full copy themselves).

### 10.17 Gmail's habits, and Thunderbird's known complaints (Jim: "so many of those are crucial")

From `docs/research/THUNDERBIRD_VS_GMAIL.md`. Every default below is what
most people coming from Gmail expect, and every one has a switch: the gear
(top right) for eumail's own, Thunderbird's own Settings for the rest.
Desktop parts are in `layer/eumail.cfg` and `layer/ui/EumailUi.sys.mjs`
(checked by `ui_test.py`, 76 checks, all passing on 160); phone parts are
patches in `android/apply.py` (laid on THUNDERBIRD_25_0, not compiled).

**The research's top 15, in its order:**

1. **Gmail's keys, no key that destroys mail** — built (desktop). Our own
   code, no extension: `j k` older/newer, `e` archive, `#` delete, `!` spam,
   `r a f` reply / all / forward, `c` write, `s` star, `m` mute, `z` undo,
   `o` open, `u` back to the list, `/` search, `Shift+i / u` read / unread.
   Thunderbird's own `j` (junk), `a` (archive), `r` (thread read), `c` (mark
   by date dialog) no longer act. Never while typing. Gear: "Gmail's keys".
   Tested with real key presses (j moves and junks nothing; k; s; off → f).
2. **Reply on top** — built: `reply_on_top` 1, `sig_bottom` false
   ("On … wrote:" was already the default). Phone: upstream already writes
   above the quote (`DEFAULT_REPLY_AFTER_QUOTE = false`).
3. **Own replies in the thread** — Thunderbird's conversation view (§10.9).
   `fcc_reply_follows_parent` still waits for a real Gmail test.
4. **Undo send** — built (desktop): a mail sent now waits 10 s (gear: "Undo
   send"; `eumail.send.undo_seconds`), its window out of sight (or the pane,
   §10.6), a strip at the bottom of the main window: "Sending “…” in 7 s ·
   Undo · Send now".
   Uses Thunderbird's own `beforesend` hook; the window comes back just
   before the mail goes, so Thunderbird's questions (no subject, forgotten
   attachment) and a failed send are never hidden. Tested: held, Undo
   brings the window back, nothing sent. **Schedule send** — built
   (desktop, 2026-11-23, §10.6 "Send later"): ▾ beside Send with Gmail's
   choices and Pick a time; kept in Drafts (`X-Eumail-Send-At`), sent at the
   time while eumail runs, at the next start (said) when it was closed;
   gear › Scheduled mails. Tested: sent at its time with a Sent copy, out of
   Drafts; cancelled = stays in Drafts. Phone: none (upstream #688).
5. **A Gmail-shaped first window** — built, small: Thunderbird 160 already
   opens with Gmail's "reading pane on the right" (cards, threads, newest
   first); the difference was three lines per mail against Gmail's one or
   two: two now. Gear: "Two-line mail list" (off = Thunderbird's three).
6. **A real conversation view** — Thunderbird's own (§10.9). The full
   Gmail stack (cards, quick reply at the foot) is designed only: an own
   reading pane is weeks and breaks monthly; Thunderbird's own grows.
7. **Gmail's All Mail duplicates** — built (untested on a real Gmail
   account): once per Gmail account, All Mail and Important are not
   downloaded for offline use and not indexed by Thunderbird's search (no
   doubles in search or conversations, half the disk); they stay in the
   folder list. Also once: Thunderbird's junk filter off for Gmail (Gmail's
   has acted; research §1.16), and only the Inbox is asked for new mail on
   each check (§10.8's "every folder" stays for other accounts).
8. **"Coming from Gmail" page** — built: `ui/gmail.html` (labels =
   folders, categories as Gmail filters, archive/delete/spam, the keys, the
   search words, what stays in Gmail on the web). Opens once when the first
   Gmail account is set up; gear: "Coming from Gmail".
9. **One archive folder** — built: `archive_granularity` 0.
10. **Snooze** — built (desktop): "Snooze" on a mail's menu (Later today
    18:00 · Tomorrow 08:00 · This weekend · Next week): the mail moves to
    the account's folder "Snoozed" and comes back to where it was, unread,
    at that time (checked every minute; on next start if eumail was
    closed). Said plainly on the Gmail page: only while eumail runs; it
    returns at its own date in the list; in Gmail it is a label "Snoozed".
    Tested: away, back unread. Phone: none (large: upstream has no move-
    and-return job).
11. **Gmail's search words** — built (desktop): in the search box at the
    top, `from: to: cc: subject: is:unread/read/starred has:attachment
    label:/in: before: after: older_than: newer_than:` and other words (in
    subject, sender or text) open the saved search "Search" in Local
    Folders; a Gmail account is searched in All Mail on the server (archived
    mail too, once each). Text without these words is Thunderbird's own
    search. Tested: from, subject, word+from, has:attachment, in:, typed
    into the box.
12. **Labels shown on the mail** — built, read-only: "Labels: Inbox · Work"
    under the header, from the labels Thunderbird already fetches from
    Gmail (`X-GM-LABELS`); gear switch. Tested with a set label (not yet on
    a real Gmail account). **Editing, built (2026-11-23):** "Labels…" beside
    that line and "Labels" on a mail's menu (Gmail accounts): Starred, Inbox
    and the person's own labels as ticks, "New label…". Adding copies the
    mail into the label's folder (Gmail adds the label); removing deletes it
    from that folder only, for good, not to the Bin (Gmail removes just that
    label — moving to the Bin would remove all of them); unticking Inbox is
    archiving; Gmail's own folders are not offered. Thunderbird's copy of the
    labels is updated at once. Gear: "Edit Gmail labels from a mail"
    (`eumail.labels.edit`). Tested on folders of a test account (copy in,
    only that copy out); **not yet on a real Gmail account** — in particular
    that Gmail's IMAP setting "auto-expunge" (its default) is on.
13. **Calendar and contacts at setup** — nothing to build (153's account
    hub adds them); to check on a real account.
14. **Phone defaults** — built (unbuilt APK): dark (§10.19), usage data
    off, swipe right = archive (left stays mark read/unread), threads and
    two preview lines were already upstream's.
15. **Channel** — decided (§10.16).

**Every complaint in the research, and where it stands**

| Complaint (research §) | State | Mechanism |
|---|---|---|
| Threads stop at the folder; own replies missing (1.1) | partly | Thunderbird's conversation view on (pref); full Gmail stack designed |
| Search slow / no query language (1.2) | partly | Gmail's words → saved search, server-side on Gmail (EumailUi); Gloda's speed is upstream's |
| Compose is always a window (1.3) | fixed (desktop) | our composer in the main window: panes at the bottom right, a tab for long mails, Thunderbird's send code (§10.6) |
| Reply position dated (1.3) | fixed | prefs |
| Templates / canned replies (1.4) | fixed (desktop) | the pane's ⋯ › Insert template / Save as a template (Thunderbird's Templates folder); Quicktext not bundled |
| Labels vs folders (1.5) | fixed (desktop; untested on Gmail) | labels shown, added and removed from the mail (copy / delete-in-folder, EumailUi) |
| All Mail duplicates (1.6) | fixed (untested on Gmail) | per-folder settings at setup |
| Archive meaning; yearly archive folders (1.6) | fixed | pref; Gmail page explains |
| Delete semantics on Gmail (1.6) | partly | explained on the Gmail page (Bin removes every label) |
| Label changes made on the web seen late (1.6) | not possible in a layer | upstream's IMAP code |
| OAuth sign-in failing (1.7) | desktop: fixed upstream (browser sign-in); phone: decided, needs Jim's client | §10.1 |
| Slow on big mailboxes (1.8) | partly | no double download of All Mail/Important; storage is upstream's |
| Moving to Local Folders can lose mail (1.8) | not possible in a layer | upstream bug 462156 |
| Notifications: duplicates, unimportant folders (1.9) | partly | Gmail: Inbox only, no All Mail/Important doubles; per-importance rule upstream's |
| Density / looks (1.10) | fixed | two-line list default, gear switch; dark default |
| Setup (1.11) | fixed upstream | account hub |
| Calendar / contacts (1.12) | fixed upstream | — |
| Single keys dangerous, Gmail keys missing (1.13) | fixed | EumailUi keys |
| Snooze (1.14) | fixed (desktop) | EumailUi snooze |
| Undo send (1.14) | fixed (desktop) | EumailUi undo send |
| Schedule send (1.14) | fixed (desktop) | Send later in the pane: Drafts + `eumail-scheduled.json`, sent by eumail (§10.6) |
| Filters client-side only (1.15) | not needed for Gmail | Gmail's filters run on the server; Gmail page says so |
| Two spam filters (1.16) | fixed | Thunderbird's junk filter off for Gmail accounts at setup |
| Extensions break on updates (1.17) | fixed for eumail | nothing bundled; own code under test |
| Donation prompts (1.17) | left on purpose | honest about who builds it |
| "Unsubscribe" at the top (3, row 38) | already in Thunderbird 160 | List-Unsubscribe shown by Thunderbird |
| Categories / tabs missing (3, row 10) | not possible in a layer | Gmail page: three Gmail filters bring them as folders |
| Vacation reply, confidential mode, smart compose (3) | not possible in a layer | Google-side; Gmail page says so |
| Phone: push unreliable / hard (2) | partly (laid, unbuilt) | push on by default for a new IMAP account's Inbox, quiet notification, the drawer's line + switch (§10.21); the sync code itself stays upstream's |
| Phone: no labels (2) | not possible in a layer cheaply | upstream (2027 or undated) |
| Phone: threads stop at folder (2) | not possible in a layer cheaply | upstream "Message List Improvements" 2027 |
| Phone: plain-text compose (2) | not possible in a layer | upstream's editor |
| Phone: no send later / undo send (2) | built (compiles, not run) | undo send: "Sending · Undo" 10 s, the mail held in the Outbox, Undo → Drafts → compose; send later: compose's menu "Send later" (Gmail's choices), the mail list's "Scheduled" (§10.21) |
| Phone: delete has no undo, only a confirmation (2, #624) | built (laid, unbuilt) | every delete waits 10 s behind "Deleted · Undo" (§10.21) |
| Phone: no snooze (2) | designed | "Snoozed" folder (upstream's RemoteFolderCreator, as its Create archive folder), move there, back unread at the time by Message-ID through send later's alarm: ~4–5 days (§10.21) |
| Phone: weak search (2) | not possible in a layer cheaply | upstream |
| Phone: telemetry asked nowhere (2) | fixed | off by default (apply.py) |
| Phone: account switcher slow; no templates; no S/MIME; folder create (2) | not possible in a layer | upstream |
| Phone: Gmail-app swipe | fixed | swipe right archives (apply.py) |

### 10.18 Phone defaults (apply.py, laid on THUNDERBIRD_25_0, not compiled)

Three one-line patches in apply.py's "3c": `DISPLAY_SETTINGS_DEFAULT_APP_THEME`
= DARK, `enableTelemetry` default false, swipe right = Archive. All remain
in Thunderbird's Settings. Push was left off here; Jim then asked for it
(2026-11-23, "push mail like gmail style"): on by default since §10.21.

### 10.19 Dark by default (Jim: "always dark… light only as a choice")

Desktop: `extensions.activeThemeID` defaults to Thunderbird's own dark
theme (a new profile starts dark); once per profile EumailUi moves a profile
still on "follow the system" to dark (the eubrowser pattern: only when the
theme is unset or the default). The gear offers the family's three: **Dark
· Light · As the device**. Our pages (start, Coming from Gmail) are dark
first. Mails keep their own colours. Tested (fresh profile: dark theme, dark
colour scheme). Phone: the app theme defaults to Dark (§10.18); both of the
family's palettes stay laid, so Light and "Follow system" in Settings ›
Display › Theme still look like the family. The mail itself keeps
Thunderbird's fixed message theme (the mail's own colours).

### 10.20 The family door without "managed by an organization"

The door's MailExtension is no longer installed by `policies.json`: the
launcher lays it as `<profile>/extensions/family@eumail.eumeter.com.xpi`,
and eumail.cfg tells Thunderbird to look in the profile's folder at every
start (`extensions.startupScanScopes` 5 = its 4 + the profile) and to enable
what it finds there instead of holding it for approval
(`extensions.autoDisableScopes` 14 = its 15 without the profile). Read in
160's add-on manager: without the first, a changed file in the profile
folder is not noticed on an ordinary start; without the second, it arrives
disabled. Only the profile's folder is opened this way (whoever can write
there can change everything in the profile anyway); other places stay as
Thunderbird ships them. The launcher removes the policies.json it laid
before (only one that names the door). A profile that had the door from the
policy keeps it (same id; the laid file is taken as its update). The door
can be disabled or removed in Add-ons like any extension. Tested: no policy
active, the door answers every op.

### 10.21 Phone: undo for delete and send, send later, push mail Gmail-style (laid on THUNDERBIRD_25_0; the changed modules compile; app not built)

Jim, 2026-11-23: "delete should absolutely have an undo"; "push mail like
gmail style to make switch from gmail easiest is of value".

**Undo for every delete — the route.** Two ways were possible: delete at
once and un-delete on Undo (move back from Trash, restore flags, hope the
server's command had not expunged yet), or **hold the delete and do it
later**. eumail holds it, because Thunderbird already has the first half:
a deleted mail is hidden at once from every list (`MessageListCache`,
"suppressed") and the real delete runs a moment later in the background
(local move to Trash, mark read if set, then the server command). The patch
hands that background step to `EumailDeleteUndo` (layer file) instead of
running it. The step runs when the 10 s are over (the desktop's undo send
waits 10 s too), when the mail screen goes away (eumail left, screen off,
another screen opened, e.g. a reply), when the "Deleted · Undo" bar is
swiped away, or when the next delete starts (one undo at a time, like
Gmail's). **Undo shows the mails again; nothing was moved, flagged or sent,
so nothing has to be put back** — no un-delete on the server, no guessing at
flags, Trash untouched. If Android ends eumail inside those seconds (rare:
the screen going away runs the delete first), the delete is simply not done
and the mail stays: the safe way to fail. With no mail screen open (a
notification's Delete) a delete is done at once, as upstream's.

Covered: the list's Delete, multi-select Delete, a swipe set to Delete, the
message view's Delete, deleting in Trash (all end in MessagingController's
`deleteThreads` / `deleteMessages`; also the new message list behind
Thunderbird's feature flag). The bar: "Deleted · Undo" (one) or "3 deleted ·
Undo", for the time left, above the write button (it moves up out of the
way). Turning the phone keeps the bar for the time left. Upstream's "confirm
delete" setting is still there (off by default upstream).

**Push mail.** Thunderbird for Android has push (IMAP IDLE: one connection
per account kept open, renewed every 24 minutes with an exact alarm, inside
a foreground service whose notification Android requires), but leaves every
folder's push switch off, and the only switch is buried in each folder's
own settings. Why off upstream: the always-on notification, the battery,
and Android 12+'s "Alarms & reminders" permission push needs (their own
reports call push the main cause of low ratings; their July 2026 report
planned "on by default", **not in 25.0**: checked in the source). Now:
- a new IMAP account (Gmail included) gets push on for its Inbox, next to
  the sync and notification switches upstream already turns on there;
  existing accounts are left as they are; POP3 has no push;
- the 15-minute check stays as the fallback (push only covers the Inbox;
  other folders and a dropped connection are caught by the timer);
- push's notification: upstream's is already silent and lowest priority;
  its channel now starts at "minimum" (no icon in the status bar; folded at
  the foot of the shade) instead of "low". Its text is upstream's ("Waiting
  for new emails · Tap to learn more", the tap opening upstream's "Push
  info" page, which says why it is there and how to hide it);
- the cost, said in the drawer's dialog: a little battery, and Android's
  notification. On Android 12+ push also needs "Alarms & reminders": Android
  14+ does not grant it to a newly installed app, so until the person allows
  it upstream's notification says "Missing permission to schedule alarms ·
  Tap to grant permission", the drawer line says "Push waits for a
  permission · checks every 15 minutes", and its dialog has **Allow**.

**The line (§10.12), built.** Under the account at the top of the folder
drawer: "New mail arrives at once · also checks every 15 minutes" /
"Push waits for a permission · checks every 15 minutes" / "Checks every 15
minutes · push off" / "Checks only when you pull down" (POP3: no "push"
words). Tap → "How new mail arrives": **At once (push)** with its switch
and one sentence of cost; Allow when the permission is missing; "Checks
every 15 minutes · Change" (Thunderbird's own Fetching mail screen); Done.
Push on = the Inbox's own push switch; push off = every folder's (so the
line never says off while a folder still pushes). Nothing new is stored.

**Files and patch sizes** (apply.py "3d", "3e"):

| Change | Kind | Size |
|---|---|---|
| `layer/kotlin/EumailDeleteUndo.kt` → legacy/core (the hold) | layer file | ~160 lines |
| `layer/kotlin/EumailDeleteSnackbar.kt` → legacy/ui/legacy (the bar) | layer file | ~70 lines |
| `layer/res-ui/values/eumail_undo_strings.xml` | layer file | 3 strings |
| MessagingController: `deleteThreads` and `deleteMessages` hand their background step to the hold | patch "delete{Threads,Messages} waits for its undo" | 2 × (+6 −2) lines |
| MessageHomeActivity.onCreate: attach the bar | patch "the mail screen shows the undo" | +1 line |
| DefaultSpecialFolderUpdater: push on for a new account's Inbox | patch "push on for a new account's Inbox" | +1 line |
| NotificationChannelManager: push channel LOW → MIN | patch "push's notification at its quietest" | 1 line changed |
| `layer/kotlin/EumailCheckLine.kt` → the drawer module (line + dialog) | layer file | ~280 lines |
| `layer/res-drawer/values/eumail_check_strings.xml` | layer file | 19 strings |
| DrawerContent: the line under the account | patch "how new mail arrives, under the account" | +1 line |

Upstream code changed: 15 lines added, 5 changed, in five files; everything
else is our own files beside theirs. The line opens Thunderbird's Fetching
mail screen by class name and route (the drawer module cannot see the
launcher); apply.py fails loudly if either moves.

**Compiled, not built, never run.** apply.py lays all of it on THUNDERBIRD_25_0
and a second run changes nothing; the three changed modules compile
(`:legacy:core:compileReleaseJavaWithJavac`, `:legacy:ui:legacy:compileReleaseKotlin`,
`:feature:navigation:drawer:dropdown:compileReleaseKotlin`, offline, JDK 21). The app was
not assembled; unit tests were not run (their test libraries are not in the offline cache). To check on the first build and phone:
the bar appears and Undo brings the mail back (swipe, list, message view,
multi-select, Trash); the delete happens after 10 s and on leaving eumail;
a new Gmail account shows "New mail arrives at once" and mail arrives
within seconds; the permission flow on Android 14+; the notification has no
status-bar icon. New texts are English only (Thunderbird's translators do
not see ours).

**The research's phone complaints (§10.17) after this round.** Closed or
eased by the layer: telemetry off, Gmail-app swipe, dark, delete undo,
push by default + the line. Left, each beyond a small patch: labels (no
upstream support), threads across folders (upstream 2027), rich compose
(upstream's editor), undo send (~2–3 days, designed above in §10.17's
table), send later and snooze (~1 week each), search, account switcher,
templates, S/MIME, folder create (upstream). Still to check on a real Gmail
account: archive goes to All Mail without choosing a folder.

**Undo send (coordinator for Jim, 2026-11-23: "Sending · Undo", 10 s, as
the desktop).** First checked: can Thunderbird reopen an Outbox mail in
compose? Compose's "edit draft" opens any mail, but it then takes the mail's
id for a draft *of the Drafts folder*: sending or saving would leave the
Outbox copy behind, to be sent anyway. So eumail does not edit the Outbox
copy. **Route chosen: the mail stays in the Outbox (it is on disk from the
first moment, as upstream writes it), only the sending waits.** The send
pass (also when a mail check or push starts it) skips a held mail. Undo
moves it to Drafts exactly as upstream's own "Move to Drafts" does (draft
saved first; the Outbox copy removed only once the draft exists) and opens
the draft in compose. **If eumail is killed during the 10 s, the hold (in
memory only) dies with it and the mail is sent by the next send pass**, like
any Outbox mail: never lost, at worst sent although Undo was meant. If it
cannot be made a draft, it is kept in the Outbox marked as a draft (the send
pass skips drafts), never sent, and a message says so. While a sent mail is
being written to the Outbox, that account's send pass waits (at most 5 s)
until the hold is registered, so no pass slips in between. The bar shows on
the mail screen under compose; one undo at a time with deletes. An account
with no Drafts folder sends at once (nowhere to bring it back to).

**Send later.** Compose's menu: **Send later** → Tomorrow morning (08:00) ·
Tomorrow afternoon (13:00) · Monday morning (08:00) · Pick date and time
(each showing the day and time). It then presses compose's own Send, so
every upstream check runs; when a check stops it, nothing is scheduled and
the next Send is ordinary. The mail goes to the Outbox like any sent mail;
its time is kept in eumail's own small settings file (`eumail_send_later`:
account|Outbox uid → time), and the send pass skips it until then. Closing
eumail or restarting the phone loses nothing: the mail is in the Outbox, the
time on disk, the alarm set again at boot and on every change. At the time
an alarm takes it off the list and starts upstream's send pass: exact when
"Alarms & reminders" is allowed (the permission push's line already asks
for), otherwise Android's inexact alarm (a few minutes late while the phone
sleeps; the confirmation says so). **Scheduled** in the mail list's menu
(only while something waits) lists them by time ("Tue 25 Nov 08:00 ·
Subject · to Anna"); each can be **Sent now** or brought **Back to Drafts**
(moved while still on the list, then opened in compose). The mails are also
visible in the Outbox; upstream's Outbox "Send" does not send a scheduled
one before its time (Scheduled › Send now does). About 2 days of the
1-week estimate: Thunderbird's Outbox already did the hard part.

**Translations.** Every text the phone layer adds (undo, send later,
Scheduled, the check line, How new mail arrives) is in en, de, fr, ja
(`layer/res-ui/values*`, `layer/res-drawer/values*`; the family's languages
as euoffice's). The earlier layer texts were renames inside upstream's own
translated strings (eumail for Thunderbird) and need nothing.

**Snooze (designed, not built: next round).** Same model as the desktop:
"Snooze" on a mail (message view and selection menu) → Later today 18:00 ·
Tomorrow 08:00 · This weekend · Next week; the mail moves to the account's
folder "Snoozed" and comes back to where it was, unread, at that time.
Pieces upstream already has: creating a server folder (RemoteFolderCreator,
used by its "Create archive folder"), moves, flags. Ours: the list (account,
Message-ID, home folder, time) in the same small settings file as send
later, the same alarm and boot receiver, finding the mail again in
"Snoozed" by Message-ID (its uid changes with the move), a menu provider.
About 4–5 days; the risk is the uid change after a move on a folder that is
not synced, so the first step is a test on a real IMAP account.

**Sizes added this round** (upstream code): MessagingController +6 (pause,
hold-or-schedule, skip), MessageCompose +3 (menu, checks passed, the built
mail's time), the app manifest +10 (receiver). Layer files:
`EumailSendLater.kt` (~175 lines, legacy/core, with the receiver),
`EumailComposeSendLater.kt` (~145), `EumailScheduledMenu.kt` (~135),
undo send inside `EumailDeleteUndo.kt` (now ~330). Checks:
`:legacy:core:compileReleaseJavaWithJavac`, `:legacy:ui:legacy:compileReleaseJavaWithJavac`,
`:feature:navigation:drawer:dropdown:compileReleaseKotlin`, both modules'
`verifyReleaseResources`, `:app-thunderbird:processFossReleaseMainManifest`
pass (offline, JDK 21); apply.py twice, identical. Not run on a phone: check
Undo send (bar under compose, back as a draft), a kill during the hold
(mail sent later), send later across a restart, Scheduled › Send now / Back
to Drafts.

## 11. Round 2026-11-24 (Jim: "eumail is slow, still doesnt have convo views proper, feels like it could be made more eu-themed overall")

All of it on the desktop, in the layer; headless on copies of Thunderbird
160.0 with made-up mail; nothing installed, never seen on a real screen, never
run on a real account.

### 11.1 The conversation view (`layer/ui/EumailConversation.sys.mjs`, `conversation.css`)

Opening a thread shows all its mails on one scrolling page: oldest first, the
person's own sent ones in their place, folded to one line (name, first words,
date); the newest, the unread and the chosen one open (four at first, the
rest on a click); more than eight = the middle behind "n older mails"; the
quote at a mail's end folded behind •••; at the foot Reply to <name> · Reply
all · Forward (the composer pane). Top bar: subject, count, mark unread,
archive, delete, open or fold all, ⋯, ✕ (also Esc).

- **Which mails**: the thread in the folder's summary at once; then relatives
  in that account's Inbox and Sent (their own summaries, so the index may be
  off or behind); then Thunderbird's search index for every other folder
  (such a mail names its folder). One copy of each; Bin and Junk left out. A
  lone row whose answer is only in Sent becomes a conversation too. A mail
  with no relatives, a hand-made selection, feeds, drafts: Thunderbird's own.
- **Safety**: each open mail IS Thunderbird's `about:message` (its sanitising,
  sandbox, remote-content bar, attachments, OpenPGP, junk and phishing
  notices). Our page takes only plain text of a mail (`textContent`). A signed
  or encrypted mail shows Thunderbird's header as well; ⋯ › Show the header
  does for any.
- **The right mail**: marking read is Thunderbird's, per open mail. Reply /
  Forward from a mail, from inside it, or from the foot act on that mail; the
  window's own (toolbar, Ctrl+R, r a f) on the mail last touched, else the
  newest. Archive / delete / star / unread inside a mail act on that mail
  alone; on the bar, on the conversation's mails in the folder shown (never
  the sent copies).
- **Off**: gear › Conversation view (`eumail.conversation`) → Thunderbird's
  plain view. A hook Thunderbird moves: plain view, logged.

Missing: the reply is written in the pane at the bottom right, not inside the
page; double-clicking a thread still opens Thunderbird's own tabs; a
conversation over two accounts joins only through the search index; find (Ctrl+F)
searches the mail last touched, not the whole page; "fold all" keeps the
newest; texts are English.

### 11.2 Slow: what was measured

47 887 made-up mails (28 315 Inbox, 19 572 Sent), the layer on against stock,
four rounds each, medians (a busy machine; ±20 %):

| | stock | layer |
|---|---|---|
| start to ready (ms) | 1302 | 1408 |
| CPU after 4 s (ms) | 2033 | 1988 |
| a 20 000-mail folder, first / again (ms) | 161 / 67 | 142 / 57 |
| one mail open (ms) | 39 | 42 |
| a thread (ms) | 9 (a list, no mail) | 52 (the mail itself) |
| memory (MB) | 285 | 309 |

So the layer costs about 0.1 s at start and 24 MB. **One thing of ours was badly
slow: the default of 2026-11-23, Thunderbird's preview conversation view.** It
asks the search index alone and stays BLANK when the thread is not in it yet
(a new profile, new mail, the index off): 14 of 14 threads showed nothing in
3 s. Replaced by §11.1: 74 ms median on the same mails.

Tried, no measured gain, not kept: `mail.chat.enabled` false;
`mail.dark-reader.enabled` false; the indexer off or on while working (no
difference in opening). `check_all_folders_for_new` (ours, §10.8), on a
stand-in IMAP server, 45 folders, 60 ms a command: 105 folder selections a
check instead of 22, but folders and mails opened in the same time while it
ran (medians ~100 ms both; single spikes to 0.7 s only with it on): kept, for
Jim if the server is slow. Not measurable here: painting with a real graphics driver, a
real Gmail connection, first download and indexing of a real mailbox. If it is
still slow, Help › Troubleshooting › the profiler on that machine is the next
step.

### 11.3 The look

`layer/chrome/eumail-tokens.css` (new, laid by the launcher, read by windows
and about: pages): the family's dark (#0D0A08 around, #14110E page, #1C1815 /
#262119 surfaces), amber accent, and the family's light side when the person
chooses light; Thunderbird's grey, ink and blue ramps moved whole.
`eumail-chrome.css`: flat bars, a tab strip with one amber line, cards without
outlines, soft amber selection, tonal buttons (also New Message — §10.13's
open question, answered by "more eu-themed"), amber unread marks, quiet folder
colours, warm scrollbars, warning bars and dialogs. A mail that sets no colours
gets the warm dark page instead of the cold one; a mail's own colours stay. A
theme of the person's own and a high-contrast desktop keep theirs.
Contrast (worst): #9A8878 on #262119 4.7, #D4860A on #14110E 6.5, #F0C27A on
#3A2A10 8.4; light #8A5500 on #EDE5D8 5.0, #5E544A on #E6DCCB 5.4; the red
trash icon #CF4A35 on #14110E 4.2 (an icon: floor 3).
Looked at, dark: mail list, conversation, one mail, compose pane, Settings,
account settings, Add-ons, address book, calendar, filters, quick filter; light:
list, conversation, one mail, Settings, accounts. Not looked at: menus (a
headless snapshot leaves them out), the separate compose window beyond its
corner, the account-creation screens.

### 11.4 Tests

`tests/conversation_test.py` (25 checks, 24 with `--no-index`): pass both ways.
`ui_test.py` and `family_door_test.py`: pass.

## 12. Round 2026-12-02: search that finds, and tabs only when asked (desktop)

Jim: *"eumail in browser tab opens new tabs so much, like every search, every click on a search, new tab new tab new
tab. shouldnt be. only if requested. do it in same tab. and search was surprisingly bad in quality like best match was
horrible i searched a (common) name from a recent email to find it and was a total mess in results. ideally this can
be better, search preview would be cool or suggestions and people etc like gmail does."*

All in the layer: `layer/ui/EumailSearch.sys.mjs` + `layer/ui/search.css`, hooked from `EumailUi.sys.mjs`. Nothing of
Thunderbird's changed on disk; its search index (Gloda) is read on its own connection, never written or rebuilt.

### 12.1 Why Thunderbird's search found the wrong mails

The box at the top is Thunderbird's global search (Gloda). Enter opened its results tab ("glodaFacet"), ordered by
"relevance" (`gloda.facetview.sortby` 2): points for where the words were found — subject 20, sender 16, recipients
12, text 4 (+1 per extra mention, up to 10) — the date only breaking exact ties. Measured on a made-up mailbox (below):

- **Recency is ignored.** A short mail from the person last week (sender + their name once in the text ≈ 20) sinks under
  every old long thread whose quoted headers and signatures repeat the name (24–30) and every newsletter with the name
  in its subject (20+).
- **People in Cc are not in the index's text at all.** Gloda's text column for recipients is the To header only
  (`mime2DecodedRecipients`), and since a `?.displayName` change it appends the word "undefined" for every address
  without an address-book card (also counting each as "in the address book" for its notability). A mail where the person
  was in Cc is found only by its body. Measured: a first name whose newest mail had the person in Cc was not in the
  results at all.
- **Words under three letters are dropped** from the question (`GlodaMsgSearcher.buildFulltextQuery`): "Al", "Li", "Bo".
- **Not about indexing here**: every mail of the made-up mailbox was indexed. On a Gmail account, eumail does not index
  All Mail (§10.17, to avoid doubles), so a mail that is only archived is not in the index; Gmail's words (`from:` …)
  still search the server.

### 12.2 What eumail does

- **Ranking** (`score`): the index's people first — its contacts and addresses, matched word by word (name or address,
  To/Cc/From alike through its "involves" records) — then the words (FTS, `matchinfo` per column). Sender 60, recipient
  or Cc 56, the words as a whole in the subject +25, in the text +8 (+2 once the person is found: their name in quoted
  headers says nothing more), the exact phrase +12; recency adds up to 40 points, halving every 90 days. Mails are grouped
  into Gloda's conversations; a conversation scores as its best mail. Two queries instead of one JOIN: SQLite walks the
  full-text table once per mail in the JOIN Gloda uses (0.5 s for a common word against 10 ms).
- **As you type** (the panel under the box, `#eumailSuggest`): People (initial, name, address, how many mails), Mails
  (sender, subject, the line with the words marked, date), "Search all mail for '…'". ↑ ↓, Enter, Esc closes (a second Esc
  clears, as before), a click; a middle click or Ctrl+click opens it in a new tab. Thunderbird's own suggestion popup is
  not opened while this is on. Picking a person shows every conversation they are in; picking a mail shows it in its
  folder, selected (read whole when the list has no reading pane).
- **Results in place**: Thunderbird's own mail list in the tab the person is in, fed by eumail (a "synthetic view", as
  its own "open as list"; the folder pane stays), so selecting, keys, delete, archive and the conversation view (§11.1)
  work as in any folder. One row per conversation when "Conversations in the mail list" is "one entry" (each matching
  mail otherwise); each row names who is in the conversation ("Sarah, Alex, me (14)"), marks the words, and has a third
  line: the line the words were found in (the index's own snippet, put in as text only). The bar over the list: Newest ·
  Best match (remembered, `eumail.search.order`, default newest as asked), ✕ (= Back). The search box keeps the words
  and follows the tab shown.
- **A tab only when asked** (`eumail.inPlace`, gear: "Searches and opened mails in the same tab"): in place are a search
  from the box, a suggestion, Thunderbird's other ways to its results tab (the address book's "Search messages", the
  quick filter's "search everywhere": `tabmail.openTab` wrapped for `glodaFacet`/`glodaTableList`), "Open message in
  conversation" (a Gloda synthetic view: shown in this tab), and a double click or Enter on a mail (`cmd_openMessage`
  wrapped): the mail fills the tab's mail area (`eumail-reading`, the list steps aside) until Back, Esc or ✕. A new tab:
  a middle click, Ctrl/⌘ with a click or Enter, Alt+Enter in the box, and Thunderbird's own "Open in New Tab" menu
  entries (untouched). Thunderbird has no "in place" value for `mail.openMessageBehavior` (0 window, 1 existing window,
  2 tab) and no pref for its search tab, hence the wraps. The same lent to eubrowser and in its own window: a tab of
  eumail is a tab of the holder's strip there (§16 of docs/SHARED_TABS.md), so a tab only when asked is right for both.
- **Back / Forward** (`cmd_goBack`/`cmd_goForward` on each 3-pane's controller, which the toolbar, the mouse's back
  button and the holder's buttons all use — docs/SHARED_TABS.md §18): eumail's steps between views first (folder →
  results → a folder chosen from them → a mail read whole), Thunderbird's own steps between mails when there are none.
- **Off** (gear: "Search: people, suggestions, best results", `eumail.search`): Thunderbird's own popup and results tab.

### 12.3 Measured

A made-up mailbox (`tests/search_corpus.py`): 3267 mails over two years, 50 people (four Sarahs, three Toms, three
Alexes, two Marias), threads with quoted replies and signatures, Cc's, a mailing list, weekly newsletters naming famous
Sarahs/Toms/Alexes, an old 14-mail thread saying "Sarah" again and again, and a short recent "Saturday" from Sarah Okafor.
The question: is the person's newest mail (they in From/To/Cc) in the top 3? (Thunderbird: the mail's place in its
results tab; eumail: its conversation's place.)

| question (n) | Thunderbird top 3 | eumail best match top 3 | eumail newest first top 3 | median rank TB / best / newest |
|---|---|---|---|---|
| full name (50) | 13 | 50 | 50 | 25 / 1 / 1 |
| surname (50) | 14 | 50 | 50 | 25 / 1 / 1 |
| first name, shared (42) | 12 | 41 | 38 | 31.5 / 1 / 1 |

"Sarah": Thunderbird 34th of 581; eumail 1st both ways. "Sarah Okafor": 40th of 83 → 1st. "Tom": 123rd → 1st (best)
/ 10th (newest: newer newsletters naming Tom Hanks come first — newest first means newest, which is why Best match is a
click away). "Maria" (newest mail had her in Cc): not in Thunderbird's results at all → 2nd / 1st. Search 3–25 ms,
suggestions 2–20 ms on this mailbox (`tests/search_test.py` prints both sides each run).

Seen on a screen: private headless GNOME 50, copies of Thunderbird 161 and Firefox 161, private HOME/profiles/buses,
dead proxy: eumail in its own window and lent to eubrowser (suggestions, results, best match, a result opened, double
click read whole, Esc, Back from eumail and from eubrowser's own Back button, middle click → a background tab in
eubrowser's strip, a person picked).

`tests/search_test.py` (29 checks: the ranking above against Thunderbird's own, suggestion speed and people, results in
this tab with their rows, Back / Forward through a folder chosen from results, a double click on a result and on a folded
conversation of a folder read here — Thunderbird would open a tab per mail of the conversation —, the address book's and
"Open message in conversation"'s ways in place, Best match's order, a tab when asked, Alt+Enter, a suggested mail, the
switch off): passes on a copy of Thunderbird 161.0.

Seen on the way, not ours, not fixed: lent to eubrowser while its last own window was maximized, eumail stayed maximized
over the whole screen until un-maximized (eushell's lay did not take; once un-maximized it followed the tab); a fresh
eubrowser profile's Firefox "spotlight" welcome dialog sat invisibly over the toolbar and ate clicks on Back.

Not done: a real mailbox or a real Gmail account (the index's coverage there is the person's); the phone; texts are
English; the snippet is the index's (quoted text included); "Open message in conversation" shows Gloda's view without
our row lines; a search's results are not kept across a restart (the tab comes back as Thunderbird keeps it).

## 13. Round 2026-12-03: the composer's arrow keys, To/Cc/Bcc suggestions, From (desktop)

Jim: "arrow keys in navigating compose in eumail, at least when in browser tab, do not work at all. 'to' and cc/bcc
should provide suggestions, of course, and should let you pick sending address as gmail does."

**Why the arrows did nothing.** Measured on Thunderbird 161 (headless, synthetic keys, and in a private GNOME with real
key presses, own window and lent into eubrowser's tab): in the pane's text, the first ←/→/↑/↓/Home/End/Page Up/Page
Down (and Ctrl+←/→/Home/End) moved the caret once and the keyboard focus jumped to the side bar's pinned button
(`#spacesPinnedButton`); every key after went there. The text is an editable `<div>` in the main window, a chrome
document, and there Gecko answers caret keys with the window's caret-browsing commands, which end by moving the focus
to the caret (MOVEFOCUS_CARET) — not to an editable div. A bare editable div in the same window does the same. The
To/Cc/Bcc/Subject `<input>`s were not affected (real keys, own window and lent); Shift+keys (selecting), typing,
Backspace and Delete were not either. Lent or not made no difference: the cause is in the window's document.

**Fix** (`EumailCompose.sys.mjs` `caretKeys`): those collapsing moves are done on keydown by the selection itself
(`Selection.modify`: character / word / line / line boundary; Ctrl+Home/End to the first/last place; Page Up/Down by the
lines that fit), so the window never sees them. Shift and the rest stay Gecko's.

**Suggestions** (`suggest`): from the first letter and after every comma, the people the person has written with
(EumailSearch's new `people()`: the index's To/Cc/From records, the search box's own ranking — whole name +10,
12·log₂(1+mails), up to 40 for the newest mail halving every 45 days; the person's replies in Sent count), then
address-book cards not among them; up to 8; name and address on each line; addresses already in the field left out;
↑ ↓ choose, Enter or Tab take, Esc closes, a click takes. Without an index (turned off, not built yet) only the
address books.

**From**: as before, a From row whenever there are two or more addresses across all accounts. ⋯ gains "Send from another
address…" ("Add an address to send from…" once there are two): Thunderbird's account settings for the account of the
address written from, with its own "Manage Identities…" list opened there (Gmail's "Send mail as"). A pane looks at the
addresses again when it is next used, so one added there is in From without reopening the mail. Changing From still
re-applies the signature.

**Tested.** `tests/compose_test.py` (24 checks: the keys in To/Cc/Bcc/Subject/text and that the keyboard stays in the
text, Shift+End still selects; suggestions' order, ↓ ↑ Enter Tab Esc, after a comma, Cc, an address-book card; From with
one and with two addresses, the identities list opened) passes on a copy of 161; `ui_test.py` (76) and `search_test.py`
(24) still pass. Live in the private GNOME (Wayland): before the fix one End in the text sent the focus to the pinned
button and four arrows after it did nothing; after it, the caret went where each key said, in eumail's own window and
lent into eubrowser's tab; the suggestion list under To with real typing.

Not done: a real Gmail account's index (suggestions are as good as Thunderbird's index of that mailbox); Gmail's
"send as" addresses are still added by hand (§10.11's import is still a design).
