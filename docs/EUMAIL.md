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
| `translate` (v3) | extras `text` (a message of the asking app), `sample` (words to tell its language from), `asked` (the person pressed Translate) | `state` (none, offer, busy = ask again, done, failed), `from`, `to`, `fromName`, `toName`, `text`, `toFetch` (bytes), `why`: by eumail's own translator and choice (§14); nothing of it is kept here |
| `never` (v3) | arg = a language tag | `ok`: on eumail's own "never translate" list |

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
max}, `open` {link}, `read` {ids: thread ids}, `unread` {ids: Message-IDs}, `translate` {text, sample, asked}, `never` {language}; these two reach
EumailTranslate through the door extension's own experiment API, `layer/extension/translate/`);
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

**Since 2026-12-19: one eumail for everyone, and a sign-in code** (Jim: "why cant eutube and eumail go through
euinstaller? we should have everything we can just thru there simply"; and the day before, what is capped is given only
by permission). The Google client is built into no eumail. Setup for a Google account shows the app-password field and
under it "I have a sign-in code for Google"; pasted, the code (the client ID itself) is kept on the phone, the server
is looked up again, and "Sign in with Google" appears, with a way back beside it. The return address is the same for
every code, `com.eumeter.eumail:/oauth2redirect` (the scheme is the app id, which Thunderbird's manifest already
answers), since an address made of the client ID would have to be in the manifest. An account signed in keeps its
client with its tokens, so it outlives any later build. **Not tried against Google**: that it takes this address for an
iOS-type client with bundle ID `com.eumeter.eumail` is read in its documentation's form, not seen. If it refuses
(`redirect_uri_mismatch`), the next way is a desktop-type client with a loopback address.

**Decided 2026-11-23 (Jim: "use your judgement what's best"): Google
signs in through an iOS-type OAuth client of eumail's own, registered by
Jim under jimbonesgit; app passwords stay as the way that always works.**
**Decided 2026-12-18 (Jim: "i do want gmail support in eumail mobile of course"): register it, as External and In
production** (not Personal: Personal signs in Jim's own account only, so the public releases could not sign anyone
else in). Until Google verifies eumail: a warning screen, and at most 100 accounts over the project's life, the public
releases' users included. The steps: docs/DEVELOPER_STEPS.md, step 3.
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
6. That client ID is the sign-in code: paste it in eumail's setup (above). Nothing is built in.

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
text fields): nothing selected, a plain area.

**The plain area is a grid that starts out plain** (built 2026-12-18, desktop; Jim 2026-11-23: "Maybe let that be
a custom grid that starts out plain"). `layer/ui/EumailGrid.sys.mjs` + `grid.css`, the rules in
`EumailGridRules.sys.mjs` (eubrowser's new tab's rules: a moved or resized tile keeps the place it is given and what
it covers goes straight down; an added one takes the first free place reading down; 12 columns, rows of 40 px).
One per about:3pane, laid over the message pane whenever no mail is shown there (closed, nothing picked yet, or our
start page §10.10 showing: the plain area looks as before, the start page through it).

- **Plain by default**: no tile, nothing said; only a quiet "Arrange tiles" at the bottom right corner (eubrowser's new
  tab has the same button in the same place).
- **Ways in** (the family's, docs/GRID_PRINCIPLE.md): the Arrange tiles button; the gear's Arrange tiles; a hold (half a second, still) anywhere on
  the area that has no use of its own for a press (not on a row, the search box or a button); a right click ›
  "Arrange this area" / "Add a tile ›". While arranging: drag a tile to move it, its amber corner to resize it, × to
  take it off; arrows move the focused tile, Shift+arrows resize it, Delete takes it off, Ctrl+Z undoes, Esc is Done.
  The bar: "+ Unread", "+ Recent from people", "+ Search", "+ A folder" (every account's folders, in the folder
  list's order), "Suggested arrangement" (back to plain) and Done. Every change is taken back by the family's Undo chip, over the
  bar for about ten seconds, also after Done (2026-12-20; it was a button in the bar).
- **Tiles** (decided here, small set): **Unread** (each account's Inbox with its unread count in amber, then every
  other folder that has unread mail, plain count; Junk, Bin, Sent, Drafts, Templates, Outbox, archives and saved
  searches left out so nothing is counted twice); **Recent from people** (the newest mails of every Inbox, newest
  first, not from the person's own addresses and not from noreply-type senders, EumailSearch's `noReply`; up to 40,
  the tile scrolls); **Search** (a box; Enter = eumail's own search in this tab, Alt/Ctrl+Enter a new tab); **a
  folder** (any folder, up to 24: its name, which opens it, its unread count, its newest 40 mails; in Sent, Drafts and
  the Outbox each row names who it is to). A click on a row opens the mail or folder in this tab through eumail's
  search module (Back returns), a middle click or Ctrl+click a tab; Enter on a focused row too. Words on tiles can be
  selected and copied (a click that selected words does not open); the right click on a row adds Open and Open in a
  new tab, and Copy when words are selected. Counts and rows follow as mail comes, goes and is read (a folder listener; refreshed only while seen).
- **Kept** per profile in the pref `eumail.grid.tiles` (JSON; nothing kept while plain, so a better suggestion could
  still reach whoever never arranged); every 3-pane tab shows the same and follows a change made in another.
  `eumail.grid` false (eumail's settings, "Tiles where no mail is open") takes the grid and the button away.
- **Tested**: `tests/grid_rules_test.mjs` (any Node, 31 checks) and `tests/grid_test.py` (headless, a copy of the
  engine, a throwaway profile, made-up local mail, two starts, 26 checks: plain and over the start page, giving way to
  a mail, the bar, every tile's contents, drag, keys, Undo, ×, opening a mail and a folder from a tile, the count
  following, hold, right click, a second tab, the gear's switch, kept across a restart, back to plain; `--look DIR`
  saves pictures). `ui_test.py`, `conversation_test.py` and `search_test.py` still pass. Never seen in Jim's window.
- **The phone (not built)**: Thunderbird for Android shows the message list full screen and a mail on its own
  screen; there is no empty mail area to put tiles on. It would need a screen of our own (a home before the list,
  or a tab of the drawer) drawn with the family grid (ui-core `PagedTileGrid`, which eumail's phone build does not
  compile today), fed by the same counts upstream's folder list has. A larger change to upstream than the layer's
  rule allows without Jim's word.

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
- **What the pane does.** To / Cc / Bcc with suggestions from the people
  written with, under every name their mails have given them, then the
  address books, Subject, the text (bold,
  italic, underline, lists, quote, link, remove formatting behind "Aa";
  "Plain text only" in ⋯), attachments (Attach, or drop files anywhere on the pane: from a file manager, eubrowser's Downloads,
  another mail's file, a whole mail from the list; a drop did nothing until 2026-12-17, `tests/drop_test.sh` now
  makes each with a real pointer),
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
  one is taken away). Discard removes it from Drafts too. Where Drafts is on a
  mail server the server is told first and the list follows once (2026-12-14:
  a copy taken away came back and went again, at every save and at Send);
  Send waits for a save still on its way. A draft's files are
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

Built 2026-12-16, for any mail service and with no permission from Google (`layer/ui/EumailAddresses.sys.mjs`): every
mail sent from such an address lies in Sent with its name and address on it, so they are read from there. The gear's
"Your other addresses (send as)" and ⋯ in a mail being written list them, the most used first, with the name last used
and how many mails; a click sets one up (same server, same Sent, no signature or reply-to taken over from the other
address), "All of them" the lot, and From offers it. Thunderbird then answers from the address a mail came to. "Another
address…" is still Thunderbird's own page. An address never yet sent from is not found. Checked in `tests/compose_test.py`.

**Each address's signature** (built 2026-12-18; Jim: "go ahead with the gmail signatures. of course nothing on by
default that wouldnt be already"), the same way and in the same module, still with no permission from Google (the API's
`sendAs` signature needs the same settings scope) and nothing fetched:

- **Where it is read.** The newest mails sent from that address (up to 8), as kept on this computer: Thunderbird's own
  reading of a mail (`MsgHdrToMimeMessage`, download not allowed). A mail in an IMAP folder that is not kept offline is
  skipped, never fetched for this; Thunderbird keeps IMAP mail on the computer by default, Sent included, so an address
  whose mails are not kept here simply has no signature found.
- **What counts as one.** (1) The newest of those mails whose HTML carries Gmail's signature, `<div class="gmail_signature"
  data-smartmail="gmail_signature">` (Gmail's page writes it after its `-- ` prefix), or Thunderbird's own `moz-signature`:
  that element's HTML, never one inside a quote (`blockquote`, `gmail_quote`, a forward). (2) Otherwise a plain block
  after a `-- ` line, up to a quoted mail, at most 12 lines: taken only when the newest mail that could be read has it and
  at least two of the newest three carry the same block. Nothing else is guessed (a trailing block without `-- ` is not
  taken): a wrong signature is worse than none.
- **Cleaned** (`cleanSignature`): Gecko's sanitizer (no scripts, handlers, forms), then: no sheets, frames, media; a
  picture stays only when it is carried inside the signature (`data:` PNG/GIF/JPEG/WebP/BMP); a picture on a web server
  is dropped, its alt text kept in its place (it would be fetched each time a mail is written, and Gmail's are on
  Google's servers); a style that fetches (`url(…)`) goes; links only http(s), mailto, tel. Colours and bold stay. The
  composer pane now lays every identity's signature through the same cleaning, so a colour or an inline picture in one
  shows (the mail sanitizer it used dropped both).
- **What happens on its own:** an address added from the sent mail (gear or ⋯) takes its signature with it, HTML as HTML
  (`htmlSigText` + `htmlSigFormat`), plain as plain; Gmail already put that signature on that address's mails. None found:
  none set. The pane writing from it shows it at once; changing From re-applies each identity's (Thunderbird's own
  fields, so Thunderbird's full composer shows the same).
- **What is only offered:** an address already set up, the main one included, is never changed unasked. The gear's "Your
  other addresses (send as)" adds a line for each one that has no signature here but one was found: "Signature found for
  x@y: take it (“the first words”)", the whole of it in the line's tip; one click takes it. One that has a signature of
  its own gets a line only when the one found differs ("Another signature found for x@y: use it instead of yours").
  A signature kept in a file is left alone. No pref, nothing on by default, no signature of eumail's own anywhere.
- Checked in `tests/compose_test.py` (11 checks: Gmail's HTML from the newest mail with someone else's quoted signature
  left, the cleaning, the pane, a plain `-- ` block with a reply's quote after it, an address with none, the main address
  offered and unchanged until the click, a differing one offered and kept).

The phone: Thunderbird's own "Export for Mobile" on the computer (a code the phone reads) takes the addresses with it.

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
After a change of the door's extension: `door_update_test.py` (the released version's profile, updated with eumail open, still answers).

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
Thunderbird's fixed message theme (the mail's own colours). Since 2026-12-18 the phone's grounds follow
the day and the seasons, as the family's do (§18).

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
quote at a mail's end closed behind "Show quoted text" (§22; it was ••• until
2026-12-22); at the foot Reply to <name> · Reply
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
"send as" addresses were still added by hand then (§10.11 since 2026-12-16: found in the sent mail; since 2026-12-18
with each address's signature).

## 14. Round 2026-12-07: a mail in another language is translated (desktop)

Jim: "please bake in auto-translate into eumail. would be handy."

`layer/ui/EumailTranslate.sys.mjs` (+ a few lines in eumail-chrome.css; the gear's "Mails in another
language"). Built ahead; every choice below is Jim's to change.

- **What happens.** When a mail has loaded (the mail pane, a mail in its own tab or window, each mail of the
  conversation view: all are Thunderbird's about:message), its language is told from its words. If it is none
  of the person's languages and the translator knows it, the mail's text is translated in place into the first
  of the person's languages the translator writes. A quiet line under the header: "Translated from German on
  this computer." · **Show original** / **Show translation** · **Never translate German**.
- **The person's languages** are the list Firefox goes by (languages asked of web pages, the program's, the
  system's): `TranslationsParent.getPreferredLanguages()`.
- **Settings.** `eumail.translate` = `auto` (default) | `ask` (the line offers "Translate to English"; nothing
  is done or fetched until asked) | `off`. `eumail.translate.never` = languages never translated.
- **The engine** is the one Firefox translates pages with (toolkit's Translations: Bergamot in the engine's own
  closed process). Thunderbird ships it switched off (`browser.translations.enable` false) and with no way in;
  eumail turns the switch on (default branch) and calls it directly (`Translator.create` + `translate(html)`),
  piece by piece: every element that holds words of its own; a plain-text mail paragraph by paragraph.
  Thunderbird's own header block inside a mail (kept for printing) is left alone.
- **The mail never leaves the computer.** What is fetched, from Mozilla, is the list of languages and, once per
  language, its files (about 20–60 MB; the line says so while it happens).
- **Where the files come from, and what is NOT checked.** Firefox reads the lists from Mozilla's settings
  server and checks Mozilla's signature on them. Thunderbird asks its own settings server, which has none of
  them (measured: "Unable to retrieve the translation models"), and the lists this release needs
  (`translations-models-v2`, `translations-wasm-v2`) are not shipped in the engine. So eumail's `source()`
  reads the two lists over HTTPS from `firefox.settings.services.mozilla.com` (`eumail.translate.lists`; kept
  in `<profile>/eumail-translate/`, read again at most daily), fetches a file from Mozilla's file server
  (`eumail.translate.files`) and uses it only if its size and SHA-256 are the list's. **Mozilla's signature
  on the lists is not checked** (the code that checks it is tied to Thunderbird's one settings server). The
  source reaches the translator through `TranslationsParent.applyTestingMocks` (real engine kept), the only
  door it has; a release without it: the line says the mail could not be translated.
- **Test:** `python3 eumail/desktop/tests/translate_test.py <unpacked thunderbird>` (22 checks, ~1 min): telling
  the language, the line and its three buttons, plain text, offer / never / off, the file source (fetched once,
  checked, kept; a wrong file refused), the engine's process starting. Its servers are stand-ins on the machine.
  The other tests set `eumail.translate` off so they ask Mozilla nothing.
- **One real translation, run 2026-12-07 with Jim's word** (`tests/translate_real_test.py`, the only test that
  asks Mozilla; by hand, rarely): on a throwaway copy, the German test mail came out as "Dear friends, here is
  the plan for the garden this autumn. We want to plant three apple trees and renew the old bed next to the
  house before winter comes. Please look at the drawing and tell me what you think of it. …", its link kept
  around "the drawing", 2.7 s from opening the mail to the translation including the fetch (the two lists, and
  three files: the model 21.6 MB, the vocabulary 0.35 MB, the translator 1.2 MB; Mozilla serves them packed and
  the engine unpacks them); opened again: at once, nothing fetched. Show original gave the German back. So the
  list format, the file source and the door into the engine are right against Mozilla's real data. Still never
  seen in a real window or on a real mail of Jim's.
- **Broken by Thunderbird 162, fixed 2026-12-19** (Jim, 2026-12-18: "got some foreign language emails, not auto
  translated and no translate mail option button visible anywhere"). 162 moved the language detector from
  `resource://gre/modules/translations/` to `moz-src:///toolkit/components/translations/`; loading it threw on every
  mail, the error went to the console only, and no line was ever shown. Each place is now tried, the newest first,
  and a detector found in neither says so in the line. The test had passed on 161 and failed 10 of 22 on 162
  (run on a copy of the engine the self-update had brought).
  **"Translate this mail" on every mail's menu** (right click in the mail; "Show the original" once translated):
  always there while a mail is shown, whatever its language, a language of the person's own or one set to never
  included; when it cannot be done, the line says why (too few words, a language the translator does not have, the
  engine's parts missing) instead of nothing happening. `translate_test.py` 24 checks, all pass on 162.
- **Not built:** translating what is being written, choosing another target language from the line. (The
  phone: §14.1.)

### 14.1 The phone (2026-12-07; Jim: "phone should also have translation in eumail")

**Later the same day:** the app is assembled (`android/out/eumail.apk`, 7 minutes, with the engine's page
inside) and the phone's parts were run against Mozilla's REAL lists and files, the ones the desktop's one real
run had fetched, with nothing more asked of any server (`android/tests/real_files_test.sh <kept folder>`): the
phone reads the real lists (404 files) and picks the very files the desktop engine picked; its own unpacker
gives exactly the bytes Mozilla's list names (model 21.6 → 31.6 MB in a quarter of a second on this computer);
Mozilla's translator, started by the phone's `worker.js` with those bytes, turns the German test sentences
into English with the link kept (in node). **Still never run on a phone:** whether Android's web view starts
the translator, how fast and how heavy it is there, and how well Android tells languages are unknown. Where
the lines below say "no real translation has ever been run", this is what has been run since.

Thunderbird for Android has no translator inside, so the layer brings one. Built ahead; every choice below is
Jim's to change. **Laid by apply.py on THUNDERBIRD_25_0; the changed module compiles (`:legacy:ui:legacy:compileReleaseKotlin`, `compileReleaseJavaWithJavac`, `mergeReleaseAssets`; release, offline, JDK 21); app not assembled, never run on a
phone, and no real translation has ever been run** (no test may fetch from Mozilla, and the language files
are Mozilla's).

- **What the person sees.** A quiet line above the mail's text, under the header (the words can be selected
  and copied): "This mail is in German." · **Translate to English** · **Never translate German**. Translated:
  "Translated from German on this phone." · **Show original** / **Show translation** · **Never translate
  German**. While files come: "Translating from German… This language's files are fetched from Mozilla once
  (12 of 34 MB); the mail stays on this phone." Before fetching, when the size is known, the line says it
  ("…fetches this language's files from Mozilla once (34 MB)…") and says when the phone is on a metered
  connection. After "Never translate German": "Mails in German are left as they are." · **Undo**.
- **Three choices**, Settings › Display › the message view's group › "Mails in another language": Translate |
  Offer to translate | Leave as they are. **The phone's default is "offer"** (the desktop's is translate): the
  files are 20–60 MB a language and the phone may be on mobile data. In "translate", a mail whose files would
  have to come over a metered connection is offered, not fetched. Below it, only when there is something to
  show: "Languages never translated" (untick one) and "Language files kept for translating" (size; Remove).
  Kept in eumail's own preferences (`eumail_translate`), not in Thunderbird's settings store, so Thunderbird's
  settings export does not carry them and its settings search does not find them.
- **Telling the language:** Android's own on-device `TextClassifier.detectLanguage` (Android 10 and later;
  an older phone, or one whose system has no language model, is offered nothing). Acted on from 0.7 sure.
  The words are the mail's HTML without tags, styles and scripts, the first 6000 letters; under 40: left alone.
- **The person's languages:** the app's own language when one is set, then the system's list
  (`LocaleListCompat.getAdjustedDefault()`). The mail is turned into the first of them the translator writes.
- **In "offer", opening a mail asks no server anything.** The lists are read from Mozilla only when the
  person taps (the first time ever), so that first offer names the person's first other language without
  knowing yet whether the translator knows the mail's ("The translator does not know that language yet." if
  not). Once lists are kept, a mail in a language the translator does not know gets no line, and the offer
  says the size beforehand. (The desktop reads the lists as soon as a foreign mail is opened, in "ask" too.)
- **The translator** is the desktop's: Mozilla's Bergamot (WebAssembly), in an Android `WebView` that no
  window ever holds (`EumailTranslateEngine.kt`). Its page is the layer's own, at a made-up address
  (`https://eumail-translate.invalid/`); the app answers EVERY request of that view itself (the page's files
  from the APK's assets, the language files from where they are kept, the mail in hand; "not there" for
  anything else), so the page has no way to a network. The mail's HTML is read there into a document that is
  never shown (`DOMParser`: nothing of the mail runs, no picture loads), cut into pieces by the desktop's rule
  (every element holding words of its own; a plain-text mail paragraph by paragraph), each translated as HTML
  and put back; the result is shown by the mail's own view (which keeps JavaScript off), the mail as it came
  kept for "Show original". Not piece by piece on screen: the whole mail changes when it is done. The
  translator stays loaded for the next mail in that language and is let go after 3 minutes idle. One mail at a time: what a
  person presses or opens goes before the mails that wait because they only came in (2026-12-30; the one in hand is finished first).
- **Mozilla's files in the layer** (`layer/assets/eumail-translate/`, MPL-2.0, headers kept):
  `bergamot-translator.js` is taken **whole and unchanged** from the desktop engine,
  `omni.ja!chrome/toolkit/content/global/translations/bergamot-translator.js` of **Thunderbird 161.0** (Gecko
  161.0, build 20261120171716; Bergamot v0.6.0+eea6e5a8; SHA-256 `faff1ef6…e66797b47d`); `worker.js` is that
  release's `translations-engine.worker.js` cut down (said in its header). `engine.js`, `engine.html` are ours.
  **The glue file and the translator binary must be of the same major version**: this glue drives binaries of
  major version 4 (`BERGAMOT_MAJOR_VERSION`) and models of major version 3
  (`LANGUAGE_MODEL_MAJOR_VERSION_MIN/MAX`); `EumailTranslateCore.WASM_MAJOR` / `MODEL_MAJOR` say the same and
  pick records as that engine's `getMaxSupportedVersionRecords` does. To renew: take the three from a newer
  engine's omni.ja together (glue file, the two numbers from `actors/TranslationsParent.sys.mjs`, the worker's
  changes by hand). When Mozilla retires version 4 binaries from its list, the phone says the translator does
  not know the language until that is done.
- **Where lists and files come from: exactly the desktop's** (§14): the lists `translations-models-v2` and
  `translations-wasm-v2` from `firefox.settings.services.mozilla.com` (kept in `files/eumail-translate/`,
  read again at most daily, the kept copy serving offline and for an hour after a failed read); each file from
  `firefox-settings-attachments.cdn.mozilla.net/<attachment.location>`, used only if its size and SHA-256 are
  the list's, kept in the same folder. Records: no variants, no `lex` files (the engine's default), each
  pair's files at its model's version; a pair without English goes through English in two steps.
  **Mozilla's signature on the lists is not checked**, as on the desktop. A record whose file place is not a
  plain path on Mozilla's file server is left out. Requests carry no cookie and the client name "eumail".
- **Unpacking.** Mozilla serves these files packed with Zstandard and Android has nothing that unpacks it,
  so the layer has its own unpacker (`EumailZstd.kt`, plain Kotlin, RFC 8878, the frame's own checksum
  checked). The unpacked copy lives in the app's cache (`cache/eumail-translate/`, made again when Android
  clears it). So a language takes about twice its download on the phone.
- **Upstream edits: three lines.** `MessageContainerView`: one where a mail's text is shown
  (`EumailTranslateLine.consider`), one where the view redraws it, so "Show pictures" keeps the translation
  (`EumailTranslateLine.shown`); `GeneralSettingsFragment`: one for the setting. No new permission
  (INTERNET and ACCESS_NETWORK_STATE were Thunderbird's), no new dependency.
- **Test:** `eumail/android/tests/translate_test.sh` (~1 min, no Gradle run, no phone). `TranslateTest.kt`,
  75 checks: the unpacker against the `zstd` program's own output (levels 1–19, long windows, 24 MB, damaged
  files), the version order, choosing records, the steps through English, when a mail is left alone, the
  daily rule, the source against stand-in servers on 127.0.0.1 (fetched once, checked, kept; a wrong file
  refused). `worker_selftest.js`, 12 checks: worker.js's messages against a stand-in for Mozilla's translator.
  The page's three scripts' syntax. Nothing is asked of Mozilla. Not covered by any test: `engine.js` (the
  page: cutting the mail into pieces, starting the worker), `EumailTranslateEngine.kt`,
  `EumailTranslateLine.kt` (they need a phone).
- **Not verified, said plainly.** Never run on a phone or an emulator. No real translation ever ran, on
  phone or computer: the engine's page was only checked for syntax; whether Mozilla's binary starts in
  Android's WebView (it falls back to its own slower arithmetic where Firefox has a built-in one), how long a
  mail takes and how much memory a model needs there are unknown. **Known risk:** the WebView's process is
  shared by every web view of the app; if Android ends it for memory while a large model is loaded, the
  engine's own view says so in the line, but Thunderbird's mail view has no handling of a lost process
  (upstream has none anywhere) and Android then ends the app. The line's look was never seen. The German,
  French and Japanese texts are unreviewed. Error reasons inside "(…)" are English only.
- **Not built:** translating a mail the phone could not tell the language of (no "Translate" entry in the
  menu), choosing another target language from the line, translating what is being written, the unsigned
  part of a signed mail (shown as plain text below the mail).

## 15. Round 2026-12-07: a mail sent from eumail reads as an ordinary mail

Jim: "pay attention that sent mail from eumail wont be identified as weird by receivers in any way, dont want
my emails suddenly getting quarantined by filters". What a receiving server judges is the mail as it arrives
and the server it came from. The second is the account's own mail service (Gmail's, …) on both computer and
phone: eumail hands every mail to it exactly as Thunderbird does, so SPF, DKIM and DMARC are the service's and
unchanged. The first was read line by line; two things of ours were wrong and are mended.

- **Desktop, mended: the program's name in the mail.** Thunderbird writes `User-Agent: Mozilla Thunderbird`
  from the brand's full name. eumail's brand (§10) answers that name with "eumail" for the windows, so every
  mail sent, from our composer or Thunderbird's own, said `User-Agent: eumail`: a program name no receiving
  filter has ever seen. `EumailUi.sys.mjs` `sentAsThunderbird` wraps Thunderbird's
  `MimeMessage._gatherMimeHeaders` at run time and puts Thunderbird's own words back in that one line. The
  person's own settings for the line (none at all, or the long form) stand. A release that renames the method:
  logged, the line is "eumail" again, and `ui_test.py` fails on it.
- **Phone, mended: a mail sent later carried the time it was written.** Send later (§10.21) keeps the finished
  mail in the Outbox, Date line and all. Sent hours or days after, it would have arrived dated in the past:
  filed far down the receiver's list, and a date long before the receiving time is a thing spam filters count
  against a mail. `EumailSendLater.freshDate` (one more one-line edit in the send pass, "a mail that waited is
  dated when it goes") gives a mail that waited the time it is really sent, as Gmail does for its own
  scheduled mails. The person's "hide the time zone" choice is kept. Only the copy handed to the server is
  changed; the copy in the phone's own Sent folder may still show the time it was written. Not yet run on a
  phone. (The desktop's send later builds the mail afresh at its time, so its date was always right; checked.)
- **Checked and found ordinary, desktop** (`ui_test.py`, new check on every mail its stand-in server receives:
  a new mail with a file, a reply, a scheduled mail): From, To, Subject, Date, Message-ID, MIME-Version and
  Content-Type each exactly once; the Message-ID Thunderbird's own, at the sender's domain; the date the time
  of sending; no header of ours (`X-Eumail-Send-At` stays on the draft and never leaves), no Bcc, no
  Thunderbird-internal line; HTML never without its plain-text twin; nothing of the composer's own markup in
  the HTML; no over-long line; replies carry In-Reply-To and References. The mail is built and sent by
  Thunderbird's own send code (§10.6), so encoding and structure are Thunderbird's.
- **Checked and found ordinary, phone** (read in the source, not run): the mail is built by upstream's
  `MessageBuilder`, untouched by the layer: `User-Agent: Thunderbird for Android` (the layer never renamed that
  text), a Message-ID at the sender's domain, no default signature, nothing added by eumail. The name "eumail"
  goes only to the person's own IMAP server as the client's name (IMAP ID), never into a mail. Undo send holds
  a mail 10 seconds, which changes nothing a receiver could tell.
- **What stays the person's own doing:** many recipients, link-heavy text, a From address that is not the
  account's own (an identity added by hand whose domain does not allow the sending service) can still be
  judged by a filter, in eumail as in any mail program.


## 16. Round 2026-12-07 (evening): the split as the person left it; no pane unasked

Jim, after opening eumail in eubrowser: the compose pane "randomly popped up … when i never hit the new button",
and "the width of the email list vs selected mail area was way wack compared to where id last left it. i raised this
as an issue once already … the problem was not fixed".

- **The split.** He was right that it was not fixed: the round of 2026-12-04 (`EumailPanes.sys.mjs`) only made sure no
  pane ran past the window's edge. The cause of a split that is not the one he left is elsewhere: Thunderbird keeps
  the folders' and the mail's widths as pixels (his: folders 168, mail 1014) and gives the list what is left. Set in
  one size, that is another split in every other size, and eumail is opened in many (its own window, a tab of
  eubrowser, another screen). Now what is on screen when a splitter is let go is kept as shares of the tab's width
  (`eumail.panes.shape`) and laid again at load and at every change of width. Thunderbird's own saved pixels are still
  written only by Thunderbird. Before the first drag there is no share: Thunderbird's pixels stand unless they leave
  the list under a fifth of the tab, in which case the first proportions are used. **One drag is needed once** for
  eumail to know his split. `ui_test.py`: shares hold at 1300, 1000 and 1150; kept pixels from a large window do not
  crush the list in a smaller one; a splitter let go is kept and laid in another size.
- **The pane that opened by itself. Not reproduced; the cause is the likeliest one, not a proven one.** Nothing in
  eumail opens a pane at start (no draft is reopened, the launcher passes no compose request). The one unasked way is
  Gmail's single key `c` reaching eumail's window: as a tab of eubrowser the keyboard can be in eumail's window while
  the person types for eubrowser. Now, while lent, single keys act only once eumail itself was touched since the
  keyboard came to it (a click in it, or arrows/Tab/Page/Home/End/Enter), and until then they are swallowed (they
  would otherwise fall to Thunderbird's own single keys, which mark mails read). A held key never repeats a command.
  In eumail's own window nothing changes. If a pane opens unasked again, it is something else: what was on screen
  and what was typed just before is what to note.


## 17. Round 2026-12-08 (phone): never a lone Outbox without a word; Thunderbird for Android's common complaints; Drafts quiet; Reply and Reply all side by side

Jim, from his phone: "eumail mobile I just see outbox, no actual mail, something buggy?"; "generally do a research and
improvement pass for common thunderbird complaints"; of Drafts, "shouldnt be orange like its a new notifs"; "the reply and
reply all buttons should be visible side by side both are equally important".

**Nothing below was seen on a phone.** His phone was not looked at; the cause of his lone Outbox is read from the source,
and which of the ways into that state was his is not known.

### 17.1 "I just see outbox": what the source says

- **Why it is the Outbox that shows.** A new account has one folder of its own making, the local Outbox
  (`AccountCreator`: `createSpecialLocalFolders`); every other folder, the Inbox too, exists only once the folder list
  has been fetched from the server (`refreshFolderListBlocking`, right after). The mail screen opens the account's
  Inbox, and with no Inbox falls back to the Outbox: upstream's own comment in `DefaultFolderProvider` reads "Until the
  UI can handle the case where no remote folders have been fetched yet, we fall back to the Outbox". The drawer lists
  the account's folders, so it lists one. With a single account the unified inbox is switched off
  (`UnifiedInboxConfigurator`), so there is nothing else to land on. In the Outbox, pulling down does nothing
  (`isPullToRefreshAllowed` is false there); the ways out are the drawer's refresh button and the 15-minute check.
- **Where the reason goes.** `MessagingController.refreshFolderListSynchronous`:
  - nothing to sign in with (no password kept, or a provider sign-in that was never done): the fetch is skipped, and a
    system notification "Authentication failed" is posted;
  - the server refuses the sign-in: the same notification, without the server's words;
  - anything else (no network at that moment, the server closing the connection, a server error): **the log only**.
  In the release build the in-app notices upstream is building are off (`display_in_app_notifications` false), so the
  notification is the only word, and it is seen only if notifications are allowed for the app (Android 13+ asks; a
  "no" is silent). So the app can sit on an empty Outbox with no explanation anywhere on screen. That is the fault.
- **How an account gets there.** Account setup checks the password with the server before the account is made
  (`BaseServerValidationViewModel`: "Authentication error" with the server's message), so a wrong password stops setup
  and makes no account. That leaves, in likelihood order as far as reading goes:
  1. an account **brought in** rather than set up: Thunderbird's settings file, or the QR code from the desktop
     ("Export for Mobile"). A file carries no passwords; a Gmail account from the desktop arrives set to Google's
     own sign-in, which eumail cannot do until its own OAuth clients exist (§10.1; `oauth-clients.properties` is still
     empty). Such an account is skipped at every fetch (`isAuthenticationProblem`): Outbox only, for good.
     The import screens themselves were not traced step by step;
  2. the fetch right after setup failing for a reason that is not the password (network, the server) with the next
     15-minute checks failing too, or not yet run;
  3. a password that worked at setup and was since withdrawn (an app password deleted in the Google account).
- **Ruled out by reading:** the folder display mode (new accounts show every folder but "second class",
  `FolderMode.NOT_SECOND_CLASS`; a fetched Inbox is always shown); push or the timer being off (the folder list is
  fetched by setup itself, and every check fetches it again when it is missing; the default is every 15 minutes);
  Android's background limits (they delay later mail, not the fetch setup makes on screen); the unified inbox being
  hidden (it is, with one account, but the account's own Inbox takes its place when there is one).
- **At the password field** nothing said that Google takes only an app password: setup's password step and the
  server settings screens showed a bare field.

### 17.2 What eumail does now (laid on THUNDERBIRD_25_0)

- **The mail screen says it** (`EumailSignIn` in legacy/core keeps what happened, `EumailSignInNotice` in
  legacy/ui/legacy shows it): under the top bar, above the mail, while any account cannot sign in or has never fetched
  its folders: "Couldn't sign in to <account>: <the server's words>" (or "eumail has nothing to sign in to <account>
  with…", or "Couldn't fetch the folders of <account>: <words>. Only the Outbox is shown until that works."), with
  **Check password** (upstream's own incoming-server settings for that account), **Try again** (upstream's folder
  fetch, then a mail check; "Trying…" until it answers) and **Not now** (put aside until eumail is next started).
  For a Gmail account with a password it says once: "Google only takes an app password here, not the account's usual
  one. It is made at Google account › Security › 2-Step Verification › App passwords." Yahoo, AOL, iCloud, Fastmail:
  an app password, made in the account's security settings. Microsoft: no password is taken at all and eumail cannot
  yet sign in on Microsoft's page. An account set to a provider's own sign-in: set Authentication to "Normal password"
  under Check password. No link is opened; a server's words that hold an address are plain text; all of it can be
  selected and copied. The line goes when a fetch or a sign-in works. What is kept: per account, the kind of trouble,
  when, the words (`eumail_sign_in`, this app's own settings file), so it is still said after a restart.
- **At the password field** (`EumailAppPasswordHint`, feature/account/server/settings): the same sentence under the
  password in account setup's password step and in the incoming and outgoing server settings, whenever the server is
  Google's (by host, so Google Workspace domains too, or by a gmail.com / googlemail.com address), one of the
  app-password providers, or Microsoft's. Nothing for any other server.
- **Upstream code changed:** MessagingController +5 lines (one each: nothing to sign in with, the folder list failed,
  the folder list was fetched, a sync was refused, a sign-in worked); IncomingFormItems +1, OutgoingFormItems +1,
  AccountAutoDiscoveryContent +4 (one call). The notice is attached from the line MessageHomeActivity already had.
  Nothing above "a few lines" in any one file.
- **Not done:** signing in to Google or Microsoft without a password still waits for Jim's OAuth clients (§10.1).
  (An account brought in by QR code is mended since 2026-12-20: §17.4.) A second account's
  trouble shows after the first one's is solved or put aside (one line at a time).

### 17.4 Signing in is plain before anyone picks a way (2026-12-20)

Jim: "the qr code seems appealing and most users will try it if its not clear that it wont work for them"; "put the
info in the app not only the guide so its there before they get misled".

- **What was wrong.** Start led to a page offering "Sign in with Thundermail", which needs a client eumail has not got;
  the address page offered that and a bare "Scan QR code". A Gmail account scanned from the computer arrived set to
  Google's page with nothing to sign in with, and stood on a lone Outbox for good.
- **Phone.** Start opens the address page at once. Under the empty address: what comes next, that Gmail wants an app
  password, that Outlook.com can't sign in yet; "Bring accounts from a computer" says what a QR code can and cannot
  bring before it offers the camera (`EumailBeforeAddress`); so does Import settings. Under a Google password field:
  the steps, and "Open Google's page". **An imported account whose provider's page eumail cannot use is brought in with
  a password instead** (`EumailImportSignIn`), so the import asks for one and says which (`EumailImportNotes`). With a
  sign-in code kept on the phone the provider's page opens as upstream has it.
- **Computer.** Settings › Export for Mobile says above Export what the phone will ask for (`exportNote`, EumailUi);
  Thunderbird hides its own note exactly when every chosen account signs in on a web page. Its link to Thunderbird on
  Google Play now names euinstaller.
- Built; the computer's part in `ui_test.py`. **The phone's screens have not been seen on a phone.**

### 17.3 Common complaints about Thunderbird for Android, ranked (searched 2026-12-08)

Sources read: Thunderbird's blog (mobile progress reports, April and July 2026), its Android roadmap, its own
support-report dashboards (which count the themes of Play Store reviews each month), GitHub issues of
thunderbird/thunderbird-android by comments and reactions. Reddit, support.mozilla.org question pages and Mozilla
Connect refused automated reading, so anything from them is from search snippets only. The order follows Thunderbird's
own Play-review counts first, then GitHub. Earlier research on the same ground: `docs/research/THUNDERBIRD_VS_GMAIL.md`
§2 and §10.17's table.

| # | Complaint | Evidence | eumail |
|---|---|---|---|
| 1 | New mail is late or never announced; it shows only when the app is opened | Top Play theme every month (51 mentions May 2026, 40 November); "our users' biggest pain point" (blog); #8434 #9239 #8751 #7839 #9326 #9402 | **Partly handled before** (push on for a new IMAP account's Inbox, the drawer's line, §10.21). **Fixed now:** the line says when notifications are off; "How new mail arrives" names notifications off and battery saving, each with the button to Android's own page. The sync code itself is upstream's |
| 2 | Push is hard to set up: off by default, per folder, battery optimisation | Blog July 2026 ("has to change"); the dashboards blame phone makers' battery management | **Handled before** (on by default, one dialog); battery row **now** |
| 3 | Switching accounts and folders takes more taps since the side rail went | #9568 (79 comments, open), #10161 | Not a small change (the drawer's structure); upstream is reworking it. Planned: nothing yet |
| 4 | No calendar | Top wish on Mozilla Connect; second Play theme November 2026 | Not ours to fix (upstream "exploring") |
| 5 | No spam filter, no filters | 8–11 Play mentions a month | Not ours to fix; Gmail filters on its servers |
| 6 | Crashes and things broken after big updates | Lowest-rated Play theme (1.8 stars); #9737 #9567 #10486 #10889, mostly closed | eumail takes a release only when it is re-laid and built here (fetch.sh at a tag); nothing more to do in a layer |
| 7 | Font size settings removed | #9709 (open), #9674 #9531 | **For Jim:** the old settings are still in the source behind upstream's flag `disable_font_size_config`; one line in the flag catalogue would bring them back, untested since upstream turned them off. Not done |
| 8 | Sign-in and sending failures, Microsoft most | #9160 #9934 #10372 #10787; Gmail #8736 | **Fixed now** as far as saying it goes (§17.2). Signing in without a password waits for §10.1 |
| 9 | Bringing accounts over from the desktop (QR, settings file) fails | #8520 (100 comments), #10347 | Not mended; in eumail such an account now says why it shows nothing (§17.2). Planned with §10.1 |
| 10 | Writing is plain text only; signature editing | #1745 #8867 #8841 | Not possible in a layer (upstream's editor). Line breaks: see below |
| 11 | Folders cannot be made, renamed or deleted | #1389 #10079 | Not ours to fix |
| 12 | Dark theme, and read against unread in the list | #8448 (closed), #9688 #9684 | Dark by default in the family's tones (§10.19); **not checked on a phone** |
| 13 | Delete: no undo, only a confirmation | #624 (open since 2015) | **Handled before** (every delete waits 10 s behind "Deleted · Undo", §10.21) |
| 14 | No Gmail labels | #769 | Not possible in a layer cheaply |
| 15 | A conversation stops at the folder; own replies missing | #735 | Not possible in a layer cheaply |
| 16 | No send later, no undo send | #688 | **Handled before** (§10.21) |
| 17 | Attachments and inline pictures awkward | #10989 #9450 | Not ours to fix (upstream's message view, phase 2 "2027") |
| 18 | No Exchange, S/MIME, JMAP | #1003 #3272 | Not ours to fix |
| – | Reply all behind a chooser | #3738 (open) | **Fixed now** (§17.4) |

Looked for and **not found as a common complaint**: a missing "last checked" time, the standing "waiting for new
emails" notification, app-password confusion, pictures not loading, a default "Sent from" signature, wrong unread
counts, snooze, battery drain. An account showing only the Outbox turned up in search snippets of support threads
that could not be opened, said there to follow a failed sign-in.

Checked in the source for this round, no change needed: **line breaks when a mail is sent** (the desktop composer's
fault of the same day): the phone's composer is a plain text field; sent as HTML (the default) the text goes through
`TextToHtml` (each line break becomes `<br>`, pinned by upstream's `HtmlConverterTest`) beside the plain text as typed;
sent as plain text it goes as typed (`MessageBuilderTest`'s body has a line break). Read, not run: upstream's unit
tests need test libraries that are not in the offline cache. **Signature:** none by default (no "Sent from…").
**Remote pictures:** never loaded unasked (upstream's default, a privacy choice) with upstream's "Show pictures" on
the mail; left. **Conversations:** on by default upstream. **Swipes:** right archives (§10.18).

### 17.4 Drafts, and Reply beside Reply all

- **Drafts.** The phone's drawer never had the desktop's amber pill: every folder's figure is plain text in the row's
  own colour (`NavigationDrawerItemBadge`), and the figure is the folder's unread count, so drafts written on the
  phone (saved as read) show none. A draft made elsewhere and still unread did show like new mail in the Inbox. Now
  Drafts' figure is its own (`EumailQuietBadge`, the drawer module): the muted tone, the smaller label type, no dot,
  no star figure, the same whether the row is selected or not. FolderListItem +1 line. Not changed: the home-screen
  "unread" widget, which shows a red pill for whatever folder the person points it at (upstream's; pointing it at
  Drafts is the person's own choice). The account list's coloured unread figure is the account's total, not Drafts'.
- **Reply and Reply all.** Upstream's mail header has one reply button; with several recipients a tap opens a sheet
  asking which, and with one recipient Reply all is offered nowhere. Now a second button stands to its right, the same
  48 dp box, padding and touch feedback: **Reply · Reply all**, on every mail that can be answered (one recipient
  too), each acting at once (`EumailReplyButtons`, legacy/ui/legacy; MessageHeader.java +2 lines, MessageViewFragment
  1 line changed so the header's Reply no longer asks). A mail with nobody to answer shows neither, as upstream. The ⋮
  menu is upstream's. The date and names beside them have 48 dp less room.

### 17.5 Files, checks, what was not verified

Layer files (laid by apply.py "3g"…"3i"): `EumailSignInFacts.kt` (mail/common, plain Kotlin), `EumailSignIn.kt`
(legacy/core), `EumailSignInNotice.kt` + `res-ui/layout/eumail_signin_notice.xml` + `eumail_signin_strings.xml`
(legacy/ui/legacy), `EumailAppPasswordHint.kt` + `res-server/…/eumail_hint_strings.xml` (feature/account/server/settings),
`EumailReplyButtons.kt` + `eumail_ids.xml` (legacy/ui/legacy), `EumailQuietBadge.kt` (the drawer), `EumailCheckLine.kt`
and its texts (grown). Texts in en, de, fr, ja.

**Checked on this computer (2026-12-08):**
- `eumail/android/tests/signin_test.sh`: 25 passed (which servers want an app password, the words shown, what is kept);
  plain Kotlin, nothing asked of any server. `translate_test.sh` still passes (75 + 12).
- `apply.py` lays all of it on THUNDERBIRD_25_0; a second run leaves the tree identical.
- Offline, JDK 21, heap held to 4 GB: `:mail:common:compileKotlin`, `:legacy:core:compileReleaseJavaWithJavac`,
  `:feature:account:server:settings:compileReleaseKotlin`, `:feature:account:setup:compileReleaseKotlin`,
  `:feature:navigation:drawer:dropdown:compileReleaseKotlin`, `:legacy:ui:legacy:compileReleaseJavaWithJavac`, the three
  changed modules' `verifyReleaseResources`, and `:app-thunderbird:compileFossReleaseKotlin` +
  `processFossReleaseResources`: all pass.

**Not done, not verified:**
- **The app was not assembled** (`build.sh` not run): the computer had 5.5 GB free with its swap full and another
  session's build running, and the last step of Thunderbird's build (shrinking) wants more than that.
  `eumail/android/out/eumail.apk` is still the build of 2026-12-07, **without this round**.
- Never run, never seen on a phone: the notice's place under the top bar (also in the two-pane layout), its text
  with a real server's words, Try again, the second reply button's place in the header on a narrow screen, the Drafts
  figure, the two new rows of "How new mail arrives".
- No real account was signed in to and no server was asked anything: what Gmail's server actually says to a usual
  password is not known here (the notice shows whatever it says).
- Whether Mozilla's settings list for gmail.com still offers a password at all (if it lists only Google's own
  sign-in, setup goes to its manual screens, where the line under the password field appears once the server name is
  imap.gmail.com). Not looked up: no outside service is asked from this computer.
- The German, French and Japanese texts were written here and not read by a speaker.

## 18. Round 2026-12-18 (phone): the tones follow the day and the seasons

Jim, 2026-11-18: "day/night and seasonal variation in tones … each app deserves them … keeping the core palette the
same, and still prioritizing user freedom of customization … not needing internet, just by datetime simple recipes".
The desktop eumail had it; the phone's was the one family app (with eubrowser) without it.

**What moves.** Only the grounds: Thunderbird's surface and every surface step (its background is its surface, its
surfaceVariant its surfaceContainerHighest). Never the amber, the text, the outlines, errors, the inverse colours, or a
mail's own colours. Midday a touch brighter and cooler, night a touch dimmer and warmer, summer brighter and warmer;
continuous through midnight and the year; text kept at 4.5 : 1 or no lower than the plain palette had it. The recipe is
the family's, eu-look `EuTide.kt`, number for number: nothing asked, nothing fetched.

**Where.**
- **Compose screens** (the mail list's rows, the drawer, account setup and its settings, onboarding, dialogs): one patch
  in Thunderbird's theme library, `SelectThemeColorScheme.kt`, sends the scheme through `EumailTide.follow`
  (`android/layer/tide/EumailTide.kt`, laid into `components/ui/bolt`). The library is Kotlin Multiplatform, so eu-look's
  file cannot be compiled into it as it stands (java.util.Calendar); `EumailTide.kt` is a faithful copy that reads the
  clock through kotlinx-datetime, and `tests/tide_test.sh` compiles it beside EuTide.kt and proves they answer the same.
  Re-read every 5 minutes; a new scheme only when one of EuTide's 32 steps is crossed (no constant redraws).
- **The older screens** (the list's ground, a mail, the composer, Settings): their colours come from Android themes,
  which cannot change while a screen is open. `EumailTones.tide` lays one of 90 theme overlays
  (`eumail_tide_styles.xml`: the day in 9 steps, the year in 5, dark and light; generated FROM EuTide itself by
  `tests/tide_test.sh --write`, so there is no third copy of the recipe) over a screen's theme as it is made: every
  screen (BaseActivity), a mail's own theme, the composer's own theme. They change when a screen is opened again. Only
  over the family's own dark or light theme (recognised by its surface); any other theme is left alone.
- **Not following:** the mail itself (its own colours, Thunderbird's fixed message theme), the launcher icon and every
  logo (unchanged), system bars and notifications (Android's).

**The switch.** Settings › Display, right under the themes: "Tones follow the day and seasons" (eu-look
`EuTones.LABEL`; de/fr/ja written here), on by default. Kept as every family app keeps it on the phone (private
preferences `eu-tones`, key `follow`). Turned, Settings is made again so its own grounds show the choice; Compose
screens follow at once. eumeter's "Apply to all family apps" now reaches eumail too: its family door answers `tones`
(only for eumeter, "on"/"off"; eu-common `TonesFamily` no longer lists eumail as without tones on the phone).

**Upstream lines:** SelectThemeColorScheme.kt (the `when` wrapped), legacy/ui/base's build file +1 (the theme library),
BaseActivity +1, MessageViewFragment +1, MessageCompose.java +1, GeneralSettingsFragment +1. No permission, no logo.

**Checked on this computer (2026-12-18):** `eumail/android/tests/tide_test.sh`: 20 passed (EumailTide = EuTide at every
quarter hour of every kind of day and hour by hour over three years; every ground of both palettes and the whole scheme
the same as EuTide.scheme; dark and light lighter at 13:00 than at 01:00, warmer at night; nothing but the grounds
changes; text at 4.5 : 1 or no lower than before at every step; off gives Thunderbird's scheme untouched) and the
overlays in the layer are what EuTide makes today. Made sure the test can fail: one amount changed in the copy, it
failed. eu-common's TonesFamilyTest passes with eumail a target. apply.py lays all of it on THUNDERBIRD_25_0;
`build.sh` assembled `out/eumail.apk` (offline, JDK 21): the APK holds the 90 overlays and the switch's four texts.

**Not done, not verified:** never run, never seen on a phone (the emulator is Jim's to start): how the grounds look
at midday against night, the switch's place in Display, Settings made again on turning it, eumeter's "Apply to all"
reaching eumail. The German, French and Japanese texts were written here, not read by a speaker. A screen left open
keeps its older-screen grounds until it is opened again (by design; the step is far below what an eye sees).

## 19. A short gear and eumail's settings page (2026-12-20)

The gear on the computer had grown into a settings page in a menu. It now holds what is reached for often (the colours,
Conversation view, Show empty folders, Arrange tiles, Scheduled mails, How new mail arrives, and the way to its own
window or another app's), then "Open eumail's settings" and "Open Thunderbird's settings". Every other choice eumail adds
is on one page, in groups, with a search (`layer/ui/settings.html`, `.css`, `.mjs`). Where this document says "the gear's
…", it is that page's line unless it is named here. New there: how long Undo send waits, and the two-line mail list.

Dates in the mail list are written 2026/12/20 (a default, changeable; today's mails show the time), and a folded
conversation's row shows its newest mail's date. Thunderbird's own full composer should then write the date that way in
"On … wrote:" too; that was not tested. eumail's own pane is as it was.

Tested headless on a copy of the engine: `ui_test.py` 118, `compose_test.py` 59, `conversation_test.py` 29, `grid_test.py`
28. The open gear could not be pictured (a headless Thunderbird draws no menus); its lines are checked by the test.

## 20. Round 2026-12-20 (phone): no standing notice; people and search as on the computer

Jim: "make double extra super sure that the constant … 'waiting for new emails' banner is gone"; "mobile eumail doesn't
seem to have the intelligence of contacts and past mail names and priorities that we did before"; "I search a name and
it's just blank with nothing, very bad"; "search suggestions should show people like desktop does and then load
everything with them if searched".

**The notice.** Upstream keeps push in a FOREGROUND service, and Android shows a notification for every one while it
runs. `EumailPush.kt` (into legacy/core) makes PushService an ordinary service: apply.py takes `startForeground` out of
it, so there is no notice to hide (the old channel `push` is deleted). An ordinary service is stopped by Android about a
minute after the app is left unless the app's battery use is "Unrestricted" (only read, never asked by a dialog); so
unrestricted: mail at once; otherwise the timed check, and at once while eumail is open. The drawer's line says which
("New mail arrives at once · also checks every 15 minutes" / "Checks every 15 minutes · tap for mail at once"), and its
dialog opens the app's page. Seen on an emulator with a stand-in IMAP server that answers IDLE: the push service ran,
not in the foreground, with no eumail notification, 90 s after eumail was left (Unrestricted), and the line changed.
**Not proved:** a new mail arriving at once in the background (the stand-in does not announce new mail during IDLE).

**People.** The phone keeps only the newest 25 mails a folder, so a person met long ago was unknown to it.
`EumailHeaders.kt` reads the From/To/Cc lines of the server's mails (headers only, in the background, kept per account)
and `EumailPeople` ranks them by the desktop's rules (§12, `EumailPeopleCore`: every name an address goes by, accents and
"Surname, Firstname" ignored, the last used address first, noreply last). The composer suggests from the first letter.

**Search** (`EumailSearchPanel.kt` + `EumailSearchCore.kt`, under upstream's search box): as one types, People (address,
how many mails) and Mails (sender, subject, the line with the words marked, date); from three letters each account's
server is asked too (`UID SEARCH`, TEXT where the server has it, else SUBJECT/FROM/TO/CC/BCC), and a mail found only
there is fetched when tapped. A person tapped searches by their address, everything. Enter asks the servers for all of
it. "Show as a list" opens upstream's own list. Back from a found mail comes back to the search (upstream opens a mail by
a new intent on the same screen, which threw the search away; the panel keeps the words ten minutes).

Seen on an emulator (stand-in server, Wanda's 40 mails all older than the newest 25): "W" in To suggests Wanda
Lindqvist; "Wa" in search shows her under People (40 mails) and her mails from the server; tapping her lists them all;
one opens with its text. The Back fix was compiled but not yet seen. `tests/people_test.sh` passes.

## 21. Round 2026-12-21 (desktop): one inbox for every account; the name receivers see

Jim: "desktop eumail should have shared inbox view like mobile does, all the accounts in sorted list. and for name
the receivers see from sent email should just trust what gmail had it not force its own, it asked name and im scared its
using that in a weird way, dont want people im in contact with to see changes suddenly."

### 21.1 One inbox (`layer/ui/EumailUnified.sys.mjs`, pref `eumail.unified`)

Thunderbird's own mechanism, nothing of ours in the mail store: the folder pane's "Unified Folders" mode (its hidden
"smart mailboxes" account: one saved search per kind over every account's folder of that kind). With two or more mail
accounts eumail lays that mode above "All Folders" once per profile (noted in Thunderbird's xulstore beside its own note
of the modes: `folderTree` `eumail-unified`), also when the second account is added while eumail runs. So the one Inbox,
by date as every folder, heads the folder list, each account's inbox is a row under it, and every account's own folders
stay below. After that once, the folder pane's own menu (⋯ › Folder Modes) is the person's.

First thing shown: at a start, where the first tab would open on an account's own Inbox (Thunderbird's start folder) or
on no folder, it opens on the one Inbox. A tab restored on any other folder stays there.

eumail's settings, Reading: "One inbox for every account". Off takes the mode out of the folder list and lays nothing;
on puts it back and shows it. With one account the setting alone is kept, for when a second comes.

What eumail adds works there because all of it goes by a mail's own folder: conversations in the list (one row a
conversation, everyone named), newest first, the tiles, the unread counts (amber for the inboxes alone: the one inbox
and each account's; eumail-chrome.css already said so), and the composer: a reply is written from the address the mail
came to (Thunderbird's `getIdentityForHeader` reads the mail's real folder). A NEW mail written while the one inbox is
shown starts from the default account, as Thunderbird's does, with every address under From. Search asks Thunderbird's
index, not the folder shown, so it is the same from there; it was not run again in this view.

Two things found by the test and put right: Thunderbird's own start folder is laid over the first tab until its start
is over, so the one inbox is shown only after `mail-startup-done`; and a folder over several accounts stays "loading"
until every account has answered (an account offline: never) though its mails are listed at once, so newest-first and
the conversations' choice, which waited for the loading to end, never reached it. They no longer wait for such a folder.

### 21.2 The name receivers see (`layer/ui/EumailNames.sys.mjs`, pref `eumail.names.fromSent`)

**What happened before.** Thunderbird's account setup asks "Your full name" and keeps it as the identity's name; its
help says of that field: "the name that will appear in messages you send in the From field"
(support.mozilla.org/kb/configuration-options-accounts). eumail's own composer wrote From from the same field
(`deliver`: `makeMimeAddress(identity.fullName, identity.email)`). So (a) a Gmail account's main address went out under
whatever was typed at setup, from the first mail on, whatever name Gmail's own pages had been sending; (b) a send-as
address added from Sent (§10.11) already took the name last used with it in Sent, and one added by hand in
Thunderbird's identities took what was typed there.

**What Gmail's server does with it.** Sent through smtp.gmail.com, a From ADDRESS that is neither the account's nor one
of its "Send mail as" addresses is replaced by the account's own (Google's people on its forums: so that no one can
write as an address they have not proved; the address asked for is kept in `X-Google-Original-From`). Google's help for
its own pages says the name people see is the one in Settings › Accounts › "Send mail as"
(support.google.com/mail/answer/22370, support.google.com/a/answer/13339889), and its API says an alias without a name
takes the primary address's. None of Google's pages says what its server does with the NAME a mail program sends; what
is reported everywhere, and what Thunderbird's help assumes, is that the program's name goes out as written. That is
the case eumail guards against. **Not checked by us**: no test may contact Google.

**What eumail does now.** The name an address's mails already went out under is read from the person's own Sent as
kept on this computer (the folders' lists of mails; nothing is fetched for it): the name on the newest mail from that
address that Thunderbird did not write. A mail written by this program, another Thunderbird or the phone's has a
Message-ID that is a random number in the form 8-4-4-4-12 before the @ (`byThunderbird`), and carries the typed name, so
it says nothing; Gmail's own pages write `…@mail.gmail.com`. That is what makes it work for an account that has been in
eumail for weeks: the mails sent from here do not count, the last one from Gmail's own page does.

- The two names differ: the sent mail's name is used, ONCE per address, and said at once at the foot of the window:
  "People see you as: Jim B <…> (as your mails from Gmail did)." with "Keep “<typed name>”" (one click) and "Settings".
- eumail's settings, New mail and accounts: each address has the line "People see you as: …" with why, and the one
  click the other way ("Use the typed name" / "Use “Jim B”"). The same words stand under Your Name in Thunderbird's own
  account settings. "Your name on mail is the one your sent mail carries" off: nothing is looked for.
- After that once nothing changes by itself: the choice made, either way, or a name typed by hand in Thunderbird's
  settings, stays (kept with the identity: `eumail_name_sent`, `eumail_name_typed`, `eumail_name_choice`).
- Sent not on this computer yet (a new account): the typed name is used and the line says so; it is looked at again
  whenever a Sent folder has been read or gains a mail. So that no mail leaves under the typed name meanwhile (Jim,
  2026-12-21: yes), an account just added has the LIST of its Sent read at once: Thunderbird's own reading of a folder,
  as a click on it does, the mails' headers and no mail's text or files (`readSent`; asked again at 1.5, 8, 30 and 90 s
  until the account's folders are listed). Pref `eumail.names.readSent`, settings' "Read a new account's sent mail list
  for it"; off, it waits until Thunderbird reads Sent by itself or the person opens it. An account that was there
  before is not asked at a start. The test (28 checks now) says "added" itself for an account present from the
  start and sees the stand-in asked for Sent's headers only, Sent never opened by hand; an account really added in the
  account dialog while eumail runs was not driven.
- An address whose Sent holds only mails written by Thunderbird (a POP account, a long-time Thunderbird user): nothing
  to go by, the typed name stands.
- A send-as address added from Sent takes the same name (the newest not written by Thunderbird, else the last used).
- Nothing of this is in a mail: the From line carries a name and an address, as before.

**Tests** (`tests/unified_test.py` + `unified_selftest.js`, headless on a copy of the engine, ~1 min, 27 checks, for
§21.1 and §21.2 both): a POP account on
a .invalid host and one on the stand-in server (`imap_standin.py`), sending through ui_test.py's stand-in SMTP. The
server's Sent says "Jim B" (and, newer, one mail in Thunderbird's form under the typed name) while setup typed "Robin
Something Else": the next mail leaves as "Jim B"; Keep sends the one after as typed; the settings page takes it back.

**Not tried:** a real Gmail account (the Sent of a real one, Gmail's own Message-IDs, what Gmail's server does with
the name), a real window. A provider whose own pages write Message-IDs in Thunderbird's form would be read as
"nothing to go by" (none is known).

## 22. Round 2026-12-22: the quoted mail at a mail's end starts closed (computer and phone)

Jim: *"when opening a previous mail in a conversation, it works great but the quoated part below always is expanded so
scrolling between messages becomes long. it would be nice if quoted parts were collapsed and expandable instead as the
view so its not always forced on you like that."*

**What was there.** The computer's conversation view (§11.1) already folded a quote behind a small amber "•••", but
only some of them. Run against 26 made-up mails in the shapes mail programs really write, the code of before
- left open: Outlook on the desktop (its quoted mail has no mark but a ruled-off header block), plain text after
  "-----Original Message-----" (English or German) or a line of underscores, and EVERY mail read outside a conversation
  (a mail alone, a mail in its own tab or window: the fold lived in the conversation view only);
- closed half: an iPhone's reply (two quotes, the first inside a box: only that one went), "On … <address>" / "wrote:"
  broken over two lines (the first line stayed), Proton's and plain text's introducing line;
- closed what is no quote: a new Outlook mail got a "•••" that hid nothing;
- and a quote opened by a press could be cut off: the mail's height was only measured again because the press asked
  for it, never when the mail itself changed height later (the observer was made in the page around the mail, which
  is never told of a size inside it). Print showed the control (its rule stood before the one that drew it).
Which of these Jim met is not known: his mail was not read. The phone never closed any quote.

**What it is now**, the same on both:
- One small quiet control where the quote begins: **Show quoted text**, and open, **Hide quoted text** (a forwarded
  mail: Show / Hide forwarded mail). Tonal from the mail's own text colour, no amber: it is no news. A press opens the
  quote in place, another closes it; the page grows and shrinks with it.
- A quote is what the programs mark as one (Thunderbird's and Apple Mail's cited blockquote, Gmail's `gmail_quote`,
  Yahoo's, Proton's, Outlook's reply blocks on the web, the phone and the desktop, a ruled line followed by "From:"),
  with the line that introduces it ("On … wrote:", also broken in two, also in German and the other languages mail
  is written in here); in plain text the "> " lines, and what follows "-----Original Message-----" and its like.
- Only at the END: nothing of the writer's own may follow it (a signature may, and stays shown; a tracking picture
  does not count). Words written between quoted parts stay as written with every quote above them, and only the
  quoted part after the last of them closes.
- Never the whole mail: a mail that is nothing but a quote or a forward stays open.
- **A forwarded mail under a note of the sender's own starts open** (Jim, later the same day: the forwarded mail is
  usually the point): it has the control, reading "Hide forwarded mail", so it can be closed by hand. Replies' quotes
  start closed as above.
- In a conversation and in a mail read alone alike.
- Nothing of the mail is changed: the quoted pieces get an attribute and a style rule hides them on a screen. Print
  shows the whole mail without the control. Reply and Forward read the mail from its folder, not from the page.
  Which pictures a mail may fetch is decided exactly as before; the fold adds no address and removes none.
- **The setting** (no such choice upstream on either side): "Quoted text starts closed", on by default. Computer:
  eumail's settings, Reading (`eumail.quotes.fold`; turned while a mail is shown, that mail follows at once). Phone:
  Settings, Display, with the mail view's choices (kept in eumail's own preferences, `eumail-quotes`).

**Computer** (`layer/ui/EumailQuotes.sys.mjs`): attached to every message page (about:message), which is what the
conversation view is made of, so one piece of code serves both; `EumailConversation.sys.mjs` lost its own fold. The
conversation's height observer is now made in the mail's own page.
Select + copy reach the quoted text while it is open. **Search in a mail (Ctrl+F) reaches a closed quote** (Jim, later
the same day): the engine does not find text that is not drawn, so the module follows each result of the page's own
search (`watchFind`, a result listener on the message browser's finder); when the words sought stand in a closed quote
it is opened and, if nothing had been found in what was drawn, the same search is asked again, so the match is found
inside; if something had been found above, that place stays and the count and marks take the opened quote in. Next
and Previous then step through it as through any text. Closed again by hand it stays closed until the next search.

**Phone** (`layer/kotlin/EumailQuoteFoldCore.kt` in legacy/core, plain Kotlin + jsoup; `EumailQuoteFold.kt` beside
the message view: the words in en/de/fr/ja, the setting). The same rules, written again for jsoup, with two
differences the phone's own pipeline asks for: its sanitiser takes the "cite" mark off blockquotes, so every
blockquote counts as a quote there; and its plain-text conversion draws a line of underscores as a rule. The mail's
page runs no script, so the control is a checkbox with its label and ONE style rule (`body:has(#box:not(:checked))
[eumail-quoted]`); a web view too old for `:has` shows the mail whole and no control. Upstream lines: MessageContainerView
1 changed (the page shown goes through `EumailQuoteFold.fold`), GeneralSettingsFragment +1 (the setting). A
translated mail is folded the same way (EumailTranslateLine, ours).

**Tests.** The mails are made up (`eumail/desktop/tests/quotes/`: 27 bodies, each with what must stay shown and what
must be closed), and both sides are run against the same ones.
- `desktop/tests/quotes_test.py <engine>` (headless on a copy of the engine, ~2 min, 106 checks): all 27 in one
  conversation, each earlier mail opened by a press on its line; closed text, the control's words, open, the page's
  height, closed again; search and copy when open; print (the print medium asked of the page); Reply is for that
  mail; nothing fetched from a stand-in picture server, closed or open; a mail alone in Thunderbird's own view; the
  setting off and on while a mail is shown; a forward under a note open from the first look; the mail's own find bar
  on a closed quote (words only in the quote, a word above and inside, words nowhere, closed again by hand). `conversation_test.py` (29) and `ui_test.py` pass with it.
- `android/tests/quotes_test.sh` (157 checks, no phone, no Gradle run): each mail first through upstream's OWN
  plain-text conversion and sanitiser (compiled from the source beside the repo), then the fold.
- Seen in the app itself on an emulator (Android 17, no name resolution, a made-up account on a stand-in mail server
  on the same machine, eight of the mails): Gmail's, Outlook desktop's, the iPhone's and the plain-text reply closed
  behind "Show quoted text"; a press opened the quote in place and the control read "Hide quoted text", another closed
  it and the mail was short again; the forward with a note read "Show forwarded mail" (it was still closed then; that it
  now starts open was not looked at on the emulator again); the mail answered between the
  lines and the mail that is only a quote were whole, with no control; a signature under the quote stayed shown
  below the control; Reply quoted the whole mail, the closed part included; the switch under Settings, Display turned
  off showed every mail whole, and on again closed them. There the web view darkens a dark mail's page and takes a faint ground away with it, so the phone's
  control also carries a hairline in the text's colour.

**Not tried.** Jim's own eumail, his accounts or his phone; a real window on his screen (the computer's side ran
headless only); paper (print was asked of the page as a medium, not of a printer); a mail really written by Gmail,
Outlook or Apple Mail (the made-up ones follow their published shapes); the phone's translated-mail path and its
light side on a device.

**Said by Jim the same day, and built:** forwards under a note start open; Ctrl+F opens a closed quote (both above).
The phone has no search inside a mail (upstream's message view has none, and the mail's page runs no script), so
there is nothing there for a search to open.

## 23. Round 2026-12-23 (phone): the opening screen is always dark

Jim, 2026-12-23: the screen Android shows with the mark before an app draws is dark in every family app, whatever
the phone's mode and whatever theme was chosen (docs/FAMILY_UI.md §19). eumail's was Thunderbird's
`Theme.Thunderbird.Startup`, which followed the phone: in light mode it opened on `#FEF7FF` with dark bar icons and
then turned dark.

One named edit in `eumail/android/apply.py` gives that theme the dark parent and the mark's ground `#0D0A08` for the
window and for Android 12's opening, with light icons in both bars. Only the opening wears it: every activity sets
its real theme itself when it starts (`BaseActivity`), so the theme chosen in the app is as it was.

Seen on the emulator (Android 17, a fresh eumail with no account, network off; three cold starts in each phone mode,
one with animations ten times slower): `#0D0A08` with light bar icons, then the first screen on `#1E1914`. No pale
picture. **Not tried on a real phone, nor on Android older than 12, nor with an account set up** (the opening comes
before any of that).

## 24. Round 2026-12-23: spam is not unread mail; each inbox once; an account never wears amber (computer first, then the phone)

Jim, 2026-12-23: "eumail unified inbox is treating 475 spam messages like 475 unread again. frustrating. the home page
with unified inbox each subinbox then whole other section with each separate inbox is riddled with redundancy. …
the colour for first inbox being like identical to notif new message colour also a bad choice, very confusing, i
thought it was listing one inbox as entirely unread for a minute." And the same day: "the spam count i didnt mention
phone, that was desktop. the shared inbox now treats the spam as valid when summarizing inbox by inbox it seems."

All three were the computer's folder list, and all three were ours.

### 24.1 Why the spam count came back

The two earlier fixes (2026-11-30, the junk folder quiet; 2026-12-09, only the inbox is news; both rules in
`eumail-chrome.css`) restyle a folder's OWN row, and know a spam folder only by Thunderbird's Junk flag. Two things
were never covered:

- **A folded account's row.** Its figure is Thunderbird's sum of every folder under it, spam, bin and drafts
  included, and the rule that makes a figure plain left account rows out. So "Orchard 476" stood in the amber pill
  with 475 of it in Spam. Before 2026-12-21 that was one row low in the list. The one-inbox change of that day
  (§21.1) laid Thunderbird's Unified Folders above All Folders, which lists every account again under the unified
  Inbox: the folded account rows, with their sums, became the first thing under the Inbox, twice. That is the
  "summarizing inbox by inbox".
- **A folder that is only NAMED Spam.** A server that marks no folder as spam (many POP and older IMAP services)
  leaves it with no flag, so not even its own row was quiet.

### 24.2 What counts now (`layer/ui/EumailHome.sys.mjs`, rules in `EumailHomeRules.sys.mjs`)

A folder is **put aside** when Thunderbird flags it Junk, Trash, Drafts, Sent, Outbox, Templates, Archives or as a
saved search, or when its own name means spam (`spamName`: whole names only, in the languages mail services write
it in; "Spam reports from the choir" is the person's own folder), or when it is one of Gmail's copies ([Gmail]/All
Mail, Important, Starred). An inbox never is, whatever it is named. Every place a figure is made:

| Where | What it counts | Changed |
|---|---|---|
| A folder's own row | That folder's unread mail (Thunderbird). Spam, bin, drafts, sent, templates, archives: plain muted figures, never the pill | A folder that is spam by name now takes Thunderbird's junk dress too |
| A FOLDED row (an account, or a folder with folders under it) | Its own unread plus that of every folder under it that is not put aside, nor under one that is (`news`) | Was Thunderbird's sum of everything. This is the 475 |
| The one Inbox | Every folder flagged Inbox, summed by eumail for the row at the head of the list (Thunderbird's own figure for its saved search can stay behind, §24.7) | Counted here |
| The Unread tile (§10.4) | Inboxes, then other folders, never one put aside or under one | By-name spam and Gmail's copies now left out |
| The family door's `inbox` → `unread` (eumessages, eumeter) | Unread mail in inboxes only | Was every new mail the door had seen, in any folder (door extension 1.3) |
| The new-mail alert, and with it the orb on eumail's tab while lent | Thunderbird skips flagged folders | A folder that is spam by name is skipped too (`quietAlerts`) |
| The system's badge | Inboxes (Thunderbird's own default) | No |
| A folder tile | The folder the person put there | No |

Switch: settings, Reading, "Unread figures leave out spam, bin, drafts and sent" (`eumail.home.news`). Off gives
Thunderbird's own sums back.

### 24.3 Each thing once

Before: the heading "Unified Folders", the Inbox, six more unified folders (Drafts, Templates, Sent, Archives, Spam,
Trash), every account; then the heading "All Folders" and every account again. Now one list with no headings:

- **Inbox**: every account's mail together. One row, nothing under it.
- **One row per account**, in the person's own order (never by name). Opened, its folders, its Inbox first.
- Local Folders last, as Thunderbird has it.

Thunderbird's Unified Folders mode stays switched on underneath (it is what keeps the one Inbox's search current);
its section is not shown, its rows cannot be reached by the keyboard, and the Inbox row is laid at the head of the
one list. **Nothing was removed.** Where each thing that went from sight is:

| What stood there twice | Where it is now |
|---|---|
| Each account, in both sections | Once |
| An account's own Inbox | Under its account, first |
| Drafts, Templates, Sent, Archives, Spam and Trash of every account together | The folder list's ⋯ menu, "Drafts, sent, spam and bin of every account together" (also settings, Reading; `eumail.home.more`): they come back as rows under the Inbox. Off to start: sleek until asked |
| Thunderbird's two sections with their headings | Settings, Reading, "Each inbox once in the folder list" off (`eumail.home.once`); Thunderbird's own Folder Modes in the ⋯ menu work as before |

An arrangement the person made themselves (any other set of Folder Modes) is never touched: the one list is laid
only where the modes are exactly the two that §21.1 laid. With "One inbox for every account" off there is only All
Folders, as before.

### 24.4 An account never wears amber

Amber means news in the family (docs/FAMILY_UI.md) and nothing else may wear it. Three things did: the inbox icon
(`--folder-color-inbox`, set to the accent by our own tones), every account's icon (Thunderbird's `--primary`), and
the bar beside each mail in the one Inbox, which for an account whose colour nobody chose falls back to the inbox
colour. So the first account read as "all unread".

**Cut back on 2026/12/28** (Jim: the colours changed "every time it's opened closed updated"; "just leave the
colours where they are"; "if its deterministic theres 0 reason phone and desktop shouldnt use same"; "have existing
accounts brought into line, then can customize from there… set once now"). What stood here until then handed each
account one of eight colours by a kept note (`eumail.home.colourOf`), with a switch for it. That is gone. Now:

- **One rule, the same on phone and computer.** An account nobody gave a colour has the one its ADDRESS gives: the
  address trimmed and in lower case, each letter folded in turn (`h = (h * 31 + letter) % 65536`), then the eight
  tones of the phone's list by `h % 8` (`colourOf` in `EumailHomeRules.sys.mjs`; `EumailAccountColours.of` on the
  phone, where a new account takes it at its making). The same table of made-up addresses is in
  `home_rules_test.mjs` and `AsideTest.kt`. On the computer it is only drawn, nothing is stored for it.
- **Once, at the first start of this eumail, every account is brought to that colour**, because the jumping had left
  no colour truly attached to any account: on the computer every account's kept Thunderbird colour is let go
  (`intoLine` in `EumailHome.sys.mjs`, mark `eumail.home.coloursSet`), on the phone every account's colour is set
  (`EumailAccountColoursOnce.kt`, mark `colours-set` in the app's own `eumail-home` settings; not marked while there
  is no account). The mark lives through restarts and updates; with it set nothing touches a colour again.
- **A colour the person chooses after that stands**, drawn exactly as chosen.
- The inbox icon and the Outbox's icon are the quiet text tone; nothing is amber but news.

### 24.5 The phone (same class, checked)

- **Count.** Upstream leaves out of an account's unread figure (its row, the sum for all accounts, the widget) only
  the folders the ACCOUNT names as Spam, Bin, Drafts, Sent and Outbox, by id. Where the server marks none, a folder
  named Spam was counted. `EumailAsideCounts` (one line in `DefaultMessageCountsProvider`) also leaves out a folder
  that is spam by name, by `EumailAsideCore`, whose words are the computer's (the test compares the two lists). The
  seam's `inbox` already counted inboxes only (and Archive when asked for); a folder's own row and the Unified Inbox
  (the folders the person switched in) are as they were.
- **Once.** The drawer shows the chosen account's folders, with the Unified Inbox as one row and each account once
  in the rail. Nothing is listed twice; not changed.
- **Colour.** Upstream's sixteen account colours began with amber, orange, deep orange and red, and a new account
  took a least-used one at random. `account_colors` is now the family's eight (`EumailAccountColours.PALETTE`, one
  middle tone each because the phone keeps one number per account: 3 : 1 or more on both grounds), for the list offered in an account's settings; a new account takes the one its address gives (§24.4; upstream
  took a least-used one at random). The one-time move of accounts wearing upstream's amber, orange or deep orange
  (`EumailAccountColoursMove.kt`) is removed; §24.4's once-for-all takes its place.

### 24.6 Tested, and not

- `node eumail/desktop/tests/home_rules_test.mjs`: 73 checks of the rules (which folders are put aside, the folded
  figure, the colours). With the by-name rule taken out, 4 fail.
- `python3 eumail/desktop/tests/home_test.py <thunderbird> [--look FOLDER]`: headless, a copy of the engine, three
  made-up accounts, one with 475 unread in a folder only named Spam: the one list, the keyboard's rows, the folded
  figures (3, 1, 3 where Thunderbird summed 476), no alert for the by-name spam, each switch off and on, a mode of
  the person's left alone, the colours given, chosen, reset. With the row's figure left as Thunderbird's, it fails.
- `eumail/android/tests/aside_test.sh`: 23 checks of the phone's rules and colours, plain Kotlin. With the by-name
  rule taken out, 4 fail.
- ui, unified, family door, grid, conversation and search tests pass with it.
- The phone app was laid on THUNDERBIRD_25_0 and assembled (`build.sh`, offline, JDK 21, under eu-run): `out/eumail.apk`
  carries `account_colors` as the eight. Its signin, people, quotes, tide and translate tests pass as before.
- Seen once on an emulator (Android 17, no way out of the machine, that APK, two made-up accounts brought in from a
  settings file, mail from a stand-in server of this machine). Orchard came in amber (#FFB300) and Lantern workshop
  in a colour of its own (#123456): at the first mail list Orchard was teal, the first of the eight, and Lantern
  workshop kept its own. Orchard's folder only named Spam (the server marks it as nothing, the app draws it as a
  plain folder) held 12 unread once opened and loaded: its own row said 12, Orchard still said 2, Lantern workshop 2,
  the Unified Account 4.

**Not tried:** Jim's own eumail, accounts or screen (headless only, made-up accounts); a real Gmail account (§24.7's
is Gmail-shaped, on a stand-in that is not Gmail); a real phone; on the emulator, a colour chosen after the move,
the notification's figure, the widget (a second start is in §24.8).

### 24.7 A first-time person's walk with five accounts (`tests/home_walk_test.py`)

The three accounts above and two on stand-in mail servers of this machine (`imap_standin.py`, which now also says
what a folder is for, RFC 6154, when a test asks it to): "Quay office", whose server marks a folder NAMED Quarantine
as its junk (40 unread), and "Gull", a Gmail-shaped tree ([Gmail]/All Mail 30 unread, Spam 20, Important 1, Trash 2,
Drafts 1, and Receipts 2 beside the Inbox). Checked, and each picture looked at:

- At a start: the Inbox says 9 (every inbox, nothing else; the family door says 9 too), then Harbour 3, Orchard 1,
  Lantern 3, Quay 3, Gull 3, where Thunderbird's own sums were 11, 476, 12, 46 and 57. No section names.
- Opened out: no folder twice; Quarantine 40, All Mail 30, Gmail's Spam 20, Important 1 and every bin and drafts
  folder as plain figures; [Gmail] folded says nothing; only inboxes and folded accounts wear the amber figure.
- The Unread tile lists inboxes and the person's own folders (Choir, Projects, Receipts), nothing put aside.
- The ⋯ menu's item brings Drafts, Templates, Sent, Archives, Spam and Trash of every account under the Inbox; each
  opens. The unified Spam holds Harbour's 6, Quay's 40 and Gull's 20, and the one that came late.
- "Each inbox once" off: Thunderbird's two sections with their names, every account in both; on again, one list.
- Orchard taken away: the other four keep their colours, and the Inbox says one fewer.

**Found on the walk and mended:** Thunderbird writes the name of a folder that just took new mail in the news
colour, bold, with a spark. After the servers' folders were first read, "Spam", "Trash", "Drafts", "Archives" and
Gmail's "Important" stood in amber. A folder put aside now never does (`data-eumail-aside`, eumail-chrome.css); the
Gmail rule goes by the folder tree (right under "[Gmail]" or "[Google Mail]"), no longer by a property of the
server that could not be checked.

**Mended after the lead's reading of that walk** (the same class Jim named: amber where there is no news):
- **New mail in a folder put aside is not news.** A folder put aside is never marked as having new mail, and a
  FOLDED account's name turns to the news colour only for new mail in its inbox or the person's own folders, by
  the rule of its figure (`fresh`; Thunderbird's `updateNewMessages` and the list's `changeNewMessages` wrapped).
  The walk puts one late mail into Quay's bin and Quarantine, Gmail's Important and Gull's inbox: Quay's name
  stays plain with 3, Gull's turns with 4. With the wrap taken out, three checks fail.
- **No spark in the mail list of a folder put aside.** While such a folder is shown (an account's, or every
  account's together), a mail just fetched is the plain unread dot (`eumail-shown-aside`); in an inbox it keeps
  Thunderbird's spark.
- **The one Inbox's figure is counted from the inboxes.** Thunderbird keeps a figure of its own for that saved
  search, and it stayed behind once (10 shown with 9 unread, after an account was taken away). The row at the head
  now sums every inbox's unread mail itself and says it again whenever an inbox changes.
- **The unified Spam says what is not in it.** It is Thunderbird's and goes by its flag, so a folder that is spam
  only by NAME is not in it (decisions, M9: left so). Pointed at, the row now says: "Not in here: Spam of Orchard,
  Bulk Mail of Lantern workshop. The mail service does not mark them as spam, so they stay under their account."
- **The fifth picture's empty lower half was the test's own doing**, not the window and not the drawing: to read
  each account's colour the test hung a probe `<span>` on the 3-pane's `<body>`, which is the grid of the three
  panes, and one more child there is one more row (the panes measured 441 of 881 px). The probe now hangs, hidden,
  inside the folder pane and is taken away; the test checks the folder pane fills the tab. Nothing a person does
  adds a child there, and eumail's own layer adds none.

**Still as Thunderbird has it, said plainly:** the unified Trash held Quay's and Harbour's but not "[Gmail]/Trash":
without a real Gmail server Thunderbird does not take that folder as the account's bin (it goes by the name in
the account's settings). Its row is still plain figures and it is never news.

### 24.8 (removed 2026/12/28) A chosen colour was drawn lighter or darker

Until 2026/12/28 a chosen colour that was hard to see on the ground was drawn lighter or darker (`readable`,
`EumailAccountColours.drawn`, `EumailDrawnColour.kt`), and on the phone the drawer's ground follows the day, so the
same account could look different from one opening to the next. Removed on both platforms: a colour is drawn as it
is. A dark colour on a dark ground is hard to see; the person picks another.

## 25. Round 2026-12-27 (phone): every account's Starred, Drafts, Sent, Archive, Spam and Trash together

Jim, 2026-12-27: "eumail unified inbox should have unified of all the normal things like starred sent drafts etc".

### 25.1 What was there, and what was missing

| | The phone (Thunderbird for Android 25.0) | The computer (Thunderbird 161) |
|---|---|---|
| Every account's inbox together | Its "Unified Account" in the drawer's list of accounts, whose folder list holds ONE row, Inbox ("Unified Inbox"): one search over every account for the folders switched into it | Its own Unified Folders mode; eumail shows the one Inbox at the head of the one list (§21.1, §24.3) |
| Every account's Drafts, Sent, Archive, Spam, Trash together | **Nothing.** Each only under its own account | Thunderbird's own (also Templates). Since 2026/12/23 out of sight until asked: the folder list's ⋯ menu, "Drafts, sent, spam and bin of every account together" (`eumail.home.more`, also settings, Reading), then rows under the Inbox (§24.3) |
| Every account's starred mail together | **Nothing** | **Nothing**: Thunderbird has no such unified folder |
| What eumail had changed there before | The unread figure leaves out spam by name (§24.5), Drafts' and every non-inbox figure plain and muted (§17), the accounts' colours (§24.5, §24.8) | §21.1, §24 |

So the phone had none of it, and this round is the phone's. The computer has all but Starred, one step away; what
it should show from the start is Jim's (FOR_JIM, below §25.6).

### 25.2 What is there now (phone)

Under the **Unified Account**, below Thunderbird's Inbox row, one row **Other folders** that folds, and under it,
in the order of use and never by name: **Starred, Drafts, Sent, Archive, Spam, Trash**. Each opens Thunderbird's own
mail list over every account, titled with the kind and "Every account" under it, each mail wearing its account's
colour chip as in the Unified Inbox.

- **A kind is the account's own choice**, as everywhere in Thunderbird for Android: the folder the account's
  settings name as its Drafts, Sent, Archive, Spam or Trash (the one the drawer draws with that icon; Account
  settings, Folders). Never a folder's name, never what the server calls it. An account that names no Archive gives
  nothing to Archive. Folder numbers mean something only inside one account (number 1 is one account's inbox and
  another's Sent), so each account is asked for its own folder: `EumailUnified.forAccount`.
- **Starred** is a mark and no folder: every starred mail the phone has, in any folder but the account's Trash and
  Spam.
- **With one account nothing is added** (`EumailUnified.shown`): there is nothing to bring together. Thunderbird
  itself hides the Unified Account then; if the person switched it on by hand, it still holds only the Inbox.
- **The row starts folded and opens at a press**: the list is two rows, Inbox and Other folders, until asked. It is
  open from the start when the list in front is one of its six, so the selected row is never out of sight
  (`EumailUnified.STARTS_OPEN`, one line to start it open always; FOR_JIM).
- **Figures.** A kind's row says the unread mail of those folders, which is what each account's own row says,
  summed, in the plain muted figures of every folder that is not an inbox (`EumailQuietBadge`): never the amber of
  news. Starred says none. "Other folders", folded, says none. The Unified Account's own figure and the Inbox row
  are Thunderbird's, untouched.
- **Actions act in the mail's own account.** These are Thunderbird's own lists over several accounts, as its
  Unified Inbox is: every row carries its account and the folder it is in, and opening, replying, forwarding,
  starring, moving, archiving and deleting go by those two. A reply is written from the account the mail is in
  (`MessageCompose`: `relatedMessageReference.getAccountUuid()`); a mail in an account's own Drafts opens in the
  composer and is saved back there (`MessageHomeActivity.openMessage`: `folderId == account.draftsFolderId`).
  Nothing of ours stands in that path. A NEW mail written from such a list starts from the default account, as from
  the Unified Inbox.
- **The mail is fetched when a kind is opened, and when its list is pulled down.** Thunderbird for Android fetches
  only the inboxes by itself (and whatever folders the person set to sync), so "Sent of every account" would have
  held only what this phone sent. Opening a kind asks Thunderbird's own controller for each account's folder of
  that kind, as opening that folder under its account does; pulling the list down asks again
  (`EumailUnifiedList.fetch`). Starred has no folder to fetch: it shows the starred mail the phone already has.

### 25.3 How it sits on Thunderbird (the layer)

Thunderbird's own model is kept: its Unified Account, its drawer rows (`DisplayFolder`), its mail list for a search
over all accounts (`LocalMessageSearch`), its controller. Nothing is written to a mail store or an account.

| Layer file | Laid into | What |
|---|---|---|
| `EumailUnified.kt` | feature/search/impl-legacy, beside `SearchAccount` | The rules, plain Kotlin: the kinds and their order, one account → nothing, the search handed around (every account, the kind in its id; by itself it finds nothing, so a place that does not know it shows an empty list and never all mail), what is asked of one account, which kinds say a figure |
| `EumailUnifiedFolders.kt` | the drawer module | The rows: the two use cases wrapped (list and tree), a row's name, icon and press, the figures |
| `EumailUnifiedList.kt` | legacy/ui/legacy, beside the mail list | Per account conditions for the list, title and the line under it, the drawer's row for the list shown, the fetch |
| `res-drawer/…/eumail_unified_strings.xml`, `res-ui/…/eumail_unified_strings.xml` | both | The words, en / de / fr / ja |

Upstream lines (each a named edit in `apply.py`, 3k): NavigationDrawerModule 2 changed (the two use cases wrapped),
FolderListItem 3 changed + 1 (name, icon, press, open at first), MessageListLoader 1 changed (what is asked of each
account), MessageListFragment and LegacyMessageListFragment 2 changed + 1 each (title, the line under it, pulled
down), MessageHomeActivity 1 (the drawer's row). Sixteen lines in six files; six names the layer files stand on are
checked at every lay.

### 25.4 Tested

`eumail/android/tests/unified_test.sh [thunderbird source]`: no Gradle run, no phone, nothing asked of any server.
`EumailUnified.kt` is compiled with Thunderbird's own search classes; what it asks of each of three made-up
accounts is turned into SQL by Thunderbird's own `SqlWhereClause`; `unified_test.py` builds three mail stores in
memory from Thunderbird's own table definitions and asks them Thunderbird's own three questions, taken from its
source as they stand (the mail list, the list as conversations, a figure). The accounts are made to trap: folder
numbers collide across them, one has a folder only NAMED Archive and an old "Sent Items" it does not name as its
Sent, one names a folder called Quarantine as its spam, one has no Sent, Archive, Spam or Trash at all; every folder
holds read, unread, starred, deleted and empty mail. 195 checks:

- each kind holds exactly the mail of the folder each account names for it, from every account, and none else, as a
  plain list and as conversations; every row is in a folder of its own account;
- the search handed around is over every account, is not a typed search, and by itself lists and counts nothing;
- a kind's figure is the accounts' own rows summed; Starred says none;
- the order is Starred, Drafts, Sent, Archive, Spam, Trash and is not by name; one account or none: nothing added;
- Thunderbird's own lines that send an action to the mail's own account are still in its source.

`unified_test.sh --takeouts`: eleven rules taken out of a copy one at a time (Sent asked of another folder, the
archive taken from elsewhere, binned and spam mail left among the starred, an account with no such folder giving
everything, the account left off what is asked, the handed search finding mail, one account enough, the order
changed, Starred given a figure, a row number that could be a folder's, a kind not found by its id): the test fails
every time.

The layer's Kotlin is compiled by Thunderbird's own build on a copy of its source with the layer laid
(`:feature:navigation:drawer:dropdown:compileReleaseKotlin :legacy:ui:legacy:compileReleaseKotlin`, and the search
module they stand on): it builds.

### 25.5 Not tried

- Seen since (29 December, an emulator in airplane mode, two made-up accounts, `eumail/android/tests/unified_walk.sh`):
  the row, how it folds, the six lists and their titles, the figures, the fetch on opening, a reply from every account's
  Sent leaving by its own account with its copy in that account's own Sent, nothing added with one account. A
  changed draft is saved back into its own account's drafts (the sixth run, 38 of 38).
- A real phone, and real providers. Gmail in particular: a starred mail that Gmail keeps in two of its folders shows
  twice in Starred if the phone has fetched both.
- One account on a device (the rule "one account: nothing added" is held by the test, and is one line).
- The light theme, a tablet's two panes, a search typed inside one of the six lists.
- The row does not remember across a restart whether it was left open or folded.
- The computer: nothing changed there this round (§25.1).

### 25.6 FOR_JIM

1. Which folders count: the six built, without Outbox, Templates, All mail, Unread. Recommended: these six.
2. Spam and Trash among them, last and quiet. Recommended: yes.
3. "Other folders" starts folded on the phone (`EumailUnified.STARTS_OPEN`, one line to start it open). It could as
   well start open, since the Unified Account's list holds nothing else but the Inbox. Recommended: folded, as built.
4. The computer: the same row under the Inbox from the start, folded, holding Thunderbird's own unified Drafts,
   Sent, Archives, Spam and Bin, plus a Starred of ours (a saved search). Recommended: yes, as a round of its own;
   not built ahead, since the list was emptied on his word on 2026/12/23.
5. Sixteen lines of Thunderbird's own code in six files (§25.3) against "a few lines": recommended to accept, the
   2026-12-08 round was of the same size.
6. Starred holds what the phone has fetched, never a search on the servers. Recommended: leave it so.

## 26. Round 2026-12-28/29 (phone): a mail is its conversation, Sent is there, a translation is kept, the line says what is true (T21 to T24)

Jim's words are in docs/TESTING_2026-12-28.md. Colours (T36): §24.4.

- **T21, one column.** Cause: Thunderbird for Android threads mails inside one folder only (`ThreadMessageOperations`
  asks by folder), so a reply in Sent was never in an Inbox conversation, and a conversation's row opened a second list,
  a page per mail. Now the row opens the newest mail, and the conversation's other mails, from every folder of the
  account but Trash, Spam and Drafts, are lines in its column: a press opens one in place, another closes it
  (`EumailConversation.kt`; upstream lines: `MessageViewFragment` 1, the two list screens 1 each). Only what the phone
  holds is read.
- **T22, Sent.** Cause: Thunderbird checks only folders whose sync switch is on, and turns it on for the Inbox alone.
  Sent gets the switch once (`EumailSent.kt`); it is read right after a send that the server files itself (Gmail);
  "load more" goes ahead of background work in the one queue. Upstream lines: `MessagingController` 3.
- **T23, translating.** Cause: on the web view tried (145) the translator had never run at all. Its page was handed over as
  text (`loadDataWithBaseURL`), whose own `data:` request came to our client, which answers "not there" to what is not
  ours: a blank page, two minutes' wait, "the translator did not answer". Loaded by its address, the page is ready in half
  a second (proved both ways with a small app on the emulator). Beside that: leaving the mail threw the work away, a
  second mail took the first one's place, results were kept in memory only, and a call of 24 paragraphs said nothing
  until it ended. The engine will be slower here than in Firefox: Mozilla's glue uses arithmetic built into Firefox,
  which Android's web view does not have. How long a real mail takes is not known (no language files on this computer).
  Now a translation belongs to the mail: it goes on when the screen goes, waits its turn, says "8 of 20", is kept on the
  phone (`files/eumail-translated`, the newest 300), and a foreign mail is translated when it arrives
  (`EumailTranslateArrival.kt`), where the language's files are already on the phone or "Translate" is chosen.
  A plain-text mail is cut into its paragraphs again: Thunderbird lays it in a `<div>` inside the `<pre>`, which the
  cutter did not know, so the whole mail went in one call with no figure. Test: `tests/translate_page_test.js`.
- **T24, the line under the account.** Push on and battery use Unrestricted: "New mail arrives at once". Push on without
  that: "New mail at once while eumail is open · otherwise checks every 15 minutes · tap", which is what Android allows.
- **Computer: a copied file is pasted as an attachment.** Cause: while the clipboard holds only files, Gecko offers no
  paste at all (no event, the command off). Ctrl+V and the text menu's Paste now read `text/uri-list` themselves and
  attach as a drop does (`EumailCompose.sys.mjs`, `copiedFiles`). Test: `DROP_PASTE=1 eumail/desktop/tests/drop_test.sh`.

**Walk:** `eumail/android/tests/phone_walk.sh` (emulator, airplane mode, made-up accounts on 127.0.0.1).
Seen in its fifth run (29 December): a mail sent from an account whose server files its own copy stood in Sent 18 seconds
after the server had it, without a pull, and search found it; the person's reply opened in the mail's own column and
closed again; both texts of the line. Its T23 part needs a build of its own, whose translator is a stand-in
(`standin_translator.js`; Mozilla's files are never fetched here), and says so when there is none.
In the seventh, T23: a German mail translated on the press; there to show after going back and after
eumail was ended and started again; a German mail that came in was ready at its first opening. Not seen in the app: the
moving figure (the cutter was mended after that run; the page test shows it). The unified folders' walk: 38 of 38.

## 27. Round 2027-01-01 (phone): finding and reading your own mail (T55 to T59)

Jim: "searching in eumail mobile is still unbelievably, unusably slow … Gmail mobile doesn't have this problem, neither should we".

**Why §20 was not enough.** It asked the servers, but one after another and for the wrong thing, kept the search inside the
search box, and left a found mail to Thunderbird's ordinary ways, which know nothing of a list found on servers. It was only
ever tried against one small, instant server.

**Causes, read in the source.**
- *Slow.* Three threads for all accounts' searches, for searches of letters typed before, and for fetching a mail that was
  tapped; an account's folders one after another; nothing shown of a folder before all its headers (up to 1000) were read; a
  connection the phone had slept through waited 60 seconds each before it was given up.
- *"Gave up."* The search lived in the search box, which Android takes away whenever the app is left or the menu is made anew
  (also when a check of mail ends). It was thrown away with it.
- *"Loading message" for ages.* Only the headers of a tapped mail were fetched; its text then waited in the one queue behind
  every check of mail.
- *Mails missing, newer ones too.* Twelve folders an account at most; of each the 60 highest numbers, which are not the newest
  in a folder that took in old mail; one folder that failed ended its account; two words asked as one phrase ("Berg, Anna" is
  not "anna berg"); one line for a subject, the best match first. "2 mails" was a figure of names learnt, not of mails found.
- *Back, swipe, "View as list".* A found mail was opened as if from its folder: the folder's mails were beside it, and the
  list asked for afterwards was that folder's.
- *"No right swipe."* The page of every mail was 8 px wider than the screen (Thunderbird's style: the whole width, beside the
  page's own margin). The first swipe on a mail only slid it those 8 px and the next mail came at the second try, in both
  directions, in any folder. The page is now as wide as the screen, and a mail less than 16 dp wider is swiped, not slid.

**What is there now.** The search is the app's, not the box's (`EumailFound.kt`): leave and come back, and it has gone on.
Every account is asked at the same time, on three lines of its own, each folder by itself, who and subject first, then the texts
(`EumailFind.kt`, `EumailImapAsk.kt`; Gmail is asked in Gmail's own way). The list is every mail that answers, newest first,
in pieces as they come; the figure is what is found, "so far" while a server still answers. Of very many, each folder's
newest 200 are read and the list goes on as it is scrolled, never with a gap. A tapped mail comes whole (to 256 KB) on a line
of its own, its neighbours after it. Its pages are the found list, both ways; Back is the list; "Show as a list" is the same
mails of every account on Thunderbird's list, where they can be selected, moved and deleted. A check of a folder leaves found
mails on the phone as long as the search lasts (`EumailKept.kt`).

**Measured on this computer, not on a phone** (on a good line; §30 has the bad ones), the layer's own code against stand-in servers (`tests/search_bench.sh`: four accounts, 19,600
mails, 80 ms there and back, 8 Mbit/s, one server slow with texts; "before" is the old way kept in the test):

| | first mails | everything | found |
|---|---|---|---|
| one address, before | 1313 ms | 6483 ms | 172 of 190, newer ones missing |
| one address, now | 870 ms | 2636 ms | 190 of 190 |
| the same, lines already open, before | 756 ms | 5728 ms | 172 of 190 |
| the same, lines already open, now | 472 ms | 2252 ms | 190 of 190 |
| a name of two words, before | 1117 ms | 6279 ms | 70 of 190 |
| a name of two words, now | 893 ms | 5149 ms | 190 of 190 |
| a word in 1303 mails, before | 1710 ms | 7826 ms | 1253 of 1303 |
| a word in 1303 mails, now | 871 ms | 5967 ms | 1303 counted, the list without a gap, the rest as it is scrolled |
| every open line dead (another network), now | 4718 ms | 6513 ms | 190 of 190 |
| after an hour asleep, now | 733 ms | 2496 ms | 190 of 190 |

"Everything" waits for the slow server's texts. The text of a mail tapped while the search goes on: 5890 ms before, 566 ms now.

**Seen on the emulator** (`tests/search_walk.sh`, four made-up accounts, a build of before the last mends): all 190 mails of one
person counted after 5.7 s (a reading of the screen takes most of that), newest first; search there as it was after eumail was
left; a tapped mail open with its text; Back to the list; "Show as a list" with the mails of all accounts. Swiping went through
the found list but at every second try: that is the 8 px above. **Its mend was not seen on a phone or the emulator**: on this
computer the same page in Chrome was 508 px on a screen of 500 before and 500 after, and the app builds with it.

**Not tried:** a real phone, a real server (Gmail's own search only as a stand-in answers it), mobile data that comes and goes.
Mail found only on a POP3 server is not searched for there: POP3 cannot.

## 28. Round 2027-01-01 (phone): translating a mail (T61)

Jim: "translate doesn't recognize languages often and no button to manually translate, and translations that do go are still
absolutely incredibly slow … eubrowser is so much faster".

**eubrowser beside eumail.** Both run Mozilla's translator. Firefox has the arithmetic it lives on built in
(`WebAssembly.mozIntGemm`); in Android's web view it fell back to imitating an old PC's instructions. Firefox shows a page
piece by piece; eumail showed nothing until the whole mail was done, the long mail quoted under a one-line answer too, and an
answer typed outside any paragraph was one piece together with that quote. eumail read and summed the language's files (up to
60 MB) again for every mail. Firefox tells languages by CLD2; eumail asked Android alone, which says nothing where it is not
sure or has no such part, and read "f&uuml;r" as "f r".

**What is there now.**
- *The arithmetic* (`gemm/make.py` writes `gemm.js`): the same seven functions, with the one instruction phones have for it
  (relaxed SIMD, web view 114 and later). It is used only after it has computed a small product rightly on that phone; else
  Mozilla's own. Mozilla's file is unchanged. Against the imitation, on this computer: 1.6 to 2 times as quick for a product of the
  translator's usual size (`tests/gemm_test.js`); a phone's processor has more to gain, which was not measured.
- *The mail's own words first*, on screen as soon as they are done; the quote after them. Where the language's files are on the
  phone, the work begins when the mail is opened and the press only shows it. The files are summed once.
- *The language* is told by Android where it is sure, else by CLD2 (`cld-worker.js` and its `.mem`, from Firefox's source,
  Apache 2.0, whole and unchanged), from six letters on, from what the mail says itself without its links and quotes. "Passt
  mir gut, bis morgen!" is German.
- *Translate* is in every mail's menu, recognised or not: it asks from which language, the recognised one first.
- eumessages asks eumail for its translations and has all of this with it; nothing of it was changed.

**Seen on the emulator**, with a stand-in for Mozilla's translator: Translate in the menu, asking from which language, and the
translation after it; a long mail's first words 2.2 s after the press; the new arithmetic in use in the web view. A German line
over an English quote was *not* recognised there: the line "On Monday Robin wrote:" was told with it. That line is now left out
and twelve letters are enough; seen in the tests and with CLD2 on this computer, not on a phone.

**Not tried:** Mozilla's real language files with the new arithmetic (none are on this computer and no test may fetch them), and
any of it on a real phone. How many seconds a mail takes there is not known.

## 29. How long it took, from the phone itself (2027-01-01)

Jim: "i was complaining about phone, clearly, you seem to have docued only on desktop". Searching and translating took him
minutes. The numbers in §27 and §28 are this computer's; where a phone's minutes go they cannot say. So eumail keeps the
steps of the last 24 searches, found mails opened and translations, each with how long it took, on a page under Settings ›
Display › "How long searching and translating took", to be read and copied.

Among the steps: each account's server connected to, made safe, signed in to, each folder opened and searched, its headers
read; the phone's own mails looked through; the first mail on screen; the language told and by whom; each language file
checked and unpacked; the web view started, its page running, the program and the languages loaded, quick or slow sums; each
call of the translator with its letters; the network, and when it changed; whether eumail was in front, the phone idle, or
asleep in between.

**What is never in it:** an address, a name, a subject, a word searched for, a server, a line of a mail. Accounts are 1, 2, 3
and a failure is its kind alone (`EumailTimes.kt`; `tests/TimesTest.kt`). It is one file of eumail's own on the phone, sent
nowhere.

## 30. Searching, from minutes down (T55 open again, 2027-01-01)

Jim: "not oh just a tiny bit of lag … multi minute unusable on phone". §27 measured a good line on this computer. This round
starts from what can add up to a minute on a phone, each wait with what bounds it now. **No phone has run it yet**: what is
below is read in the source and tried against stand-in servers that misbehave.

| the wait | before | now |
|---|---|---|
| a letter typed: the phone's own mails and their texts are looked through first, letter after letter on one thread, the servers only after that | with 50,000 mails on this computer up to 1.5 s a letter for a beginning many words share; a phone takes several times that, for every letter | the servers are asked 0.35 s after the last letter, and wait 1.5 s at most for the addresses a name is known by; texts are looked through once, for the last word, on a thread of their own |
| the newest 8000 mails read anew while searching, every 5 s | 0.55 s here, and nothing else of the phone's answered meanwhile | 0.3 s here, every 20 s at most, the list already there answers meanwhile |
| a server's addresses that do not answer | 30 s each, one after another | 1 to 8 s each, 10 s the last |
| a server that lets connect and says nothing | 60 s for each word of the sign-in, for each folder | 12 s, once more, then that account is said to be missing; its other folders are not tried |
| a line the phone slept through | 60 s each | 4 s for all, none after two minutes' rest |
| a server slow to answer a search | 60 s, then the account was given up | 60 s for who and subject, 180 s for texts, on lines of their own; no other account or folder waits |
| more connections than the server allows | the account was given up | the folder waits for a line |
| a word given up for the next | its searches ran to their end, the new ones behind them | its lines are cut at once |
| up to 200 headers of each folder before the next folder's first | all of it | each folder's newest 25 first, the rest behind |
| a mail tapped while headers come | shared the line with them | they pause; its text is the first thing asked (12 s to reach the server, 15 s to read) |
| a mail of more than 256 KB, pictures and all | whole | its words first, as before this round |

Gmail: where the server says it can (X-GM-EXT-1) it is asked in Gmail's own way (X-GM-RAW), in All Mail alone, one question
for the whole account: the index Gmail's own app asks.

**What a big mailbox costs** (50,000 made-up mails, 372 MB, this computer): the people and newest mails shown while typing
come from memory; read at the first search after eumail starts, 0.3 s; whole texts 0.08 s for a rare word, 1.3 s for a beginning many
words share. Mails older than the newest 8000 on the phone are found by their text there, or by the server.

**When things go wrong** (`tests/search_bench.sh bad`: 300 ms there and back, 1 Mbit/s shared by every line, four answers in a
hundred held up 1 to 5 s; one person in 190 mails of four accounts; the machine otherwise idle, 2027-01-01):

| | first mails | the other accounts whole | the bad one |
|---|---|---|---|
| a poor line, eumail looking for new mail meanwhile | 2.6 s | all four after 15.4 s | |
| the same, the old way | 3.3 s | over after 25 s, 172 of 190 found | |
| one server takes 20 s over every question | 2.6 s | 7.5 s | its 17 folders after 128 s, as they come |
| one server never says a word | 2.6 s | 13.3 s | given up after 24 s and said; asked again, 4.7 s |
| one server lets two lines in, one of them taken | 2.6 s | 5.7 s | whole after 21.8 s |
| three words typed, a server of 20 s | 1.8 s | 4.4 s | not waited for in this test |
| a mail tapped two seconds into a search | | | its text after 1.9 s |

The old way took 25 s here, not minutes: this computer's bench does not reproduce what Jim met. What it lacks is the phone's own
processor and database, and the first rows of the table above are about those.

**Only the phone can tell:** how long its own database takes, what its network does between rooms, and how quickly Jim's own
servers answer. The page of §29 says each of them; one ordinary search copied from it names the wait that is left.

## 31. Translating, from minutes down (T61 open again, 2027-01-01)

**Where minutes can come from.** One product of the translator's usual size takes 0.9 ms here with the quick sums, 1.3 ms with the
imitated ones, and twice that before the browser has compiled it for speed (`tests/gemm_test.js`; `--liftoff-only`). By reckoning, not
measured (no language files are on this computer), a word is some twenty to thirty million multiplications in a small model, twice
that through English: a line is well under a second here, and ten times slower is still not minutes. So minutes are likely
waiting, or a processor held back. Each below is read in the source; which of them Jim met is not known:
- *The page was hidden.* No window held the translator's view. To the web view that is a page nobody looks at: it may run on the
  phone's slow cores, behind everything, and be stopped after some minutes. It now stands in the window of the mail being read, one
  transparent dot, and leaves it with the mail (`EumailTranslateEngine.near`).
- *The mail in hand came first.* A long newsletter that had only come in was translated to its end before the mail someone had opened.
  It now gives way after the few lines it has in hand and is done later (`giveWay`).
- *One thread for everything small.* Telling a language may take ten seconds, and mails that came in stood in the same row as the mail on
  screen; so did their language files. They have rows of their own.
- *Mozilla's list was waited for once a day*, up to a minute on a bad network, before the line said anything. The kept list serves
  and is read again behind it. It was also read anew from its file for every mail opened.
- *Files:* never copied as text; served as they are. Unpacked once (ZSTD here), again only if Android has cleared the cache.

**The three ways weighed.**
1. *The web view mended* (built, above). Stays in the layer, no permission, nothing moved.
2. *Mozilla's translator built for the phone's processor, inside eumail.* The quickest: its own ARM arithmetic, several threads, no
   page. It needs Mozilla's C++ source (bergamot-translator with Marian and its parts) fetched and pinned beside Thunderbird's, and
   the NDK. None of it is on this computer, and fetching it is Jim's decision.
3. *Asking eubrowser.* Firefox's translator works on a page in a tab; nothing in it takes a text and gives one back. eubrowser would have to
   open a hidden page of eumail's text, translate it and read it back, and be started for it. More parts, and no gain without eubrowser.

**Recommended:** use 1 now; if the phone's own figures (§29: "translated N letters", "slow sums", "program", "languages") still show
more than a few seconds for a screenful, build 2. **Not seen on a phone**: that the dot in the window makes the difference there.
