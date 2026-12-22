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
  layer on every start AND into a staged update (`thunderbird/updated`), and
  exports `MOZ_APP_REMOTINGNAME=eumail`, because Thunderbird restarts itself
  after swapping an update in without the launcher and without
  `--name`/`--class` (eubrowser/CLAUDE.md, "How updates work"; proven there
  2026-11-26).
  `install.sh --engine [version|latest]` fetches afresh. **Channel: Mozilla's
  monthly "release"** (decided 2026-11-23, docs/EUMAIL.md §10.16): install.sh
  refuses an ESR and any engine older than the profile (Thunderbird cannot
  open a profile a newer version used). After an engine update, run both
  tests on a copy of it. A running eumail is left alone: what changed (layer,
  family door, an `--engine` fetch) waits in `~/.local/share/eumail/next` and
  the launcher puts it in place at the next start with nothing of eumail's
  running (`eumail --apply-pending`; docs/DESKTOP_UPDATES.md).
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
  kind). Every visible thing has an `eumail.*` pref and a line on eumail's
  settings page.
  docs/EUMAIL.md §10.
- **A short gear, and eumail's settings page** (2026-12-20, Jim): the gear holds only what is reached for often (Dark /
  Light / As the device, Conversation view, Show empty folders, Arrange tiles, Scheduled mails, How new mail arrives, Move
  to / Back to its own window, then "Open eumail's settings" and "Open Thunderbird's settings"; `fillGear`). Everything
  else eumail adds is on ONE page, `layer/ui/settings.html` + `.css` + `.mjs`, in groups with a search: **a new choice goes
  into `GROUPS` there, not into the gear.** It opens in a tab as `chrome://eumail/content/settings.html` (registered at run
  time in `init`, onto the module folder; a chrome address, because the page writes prefs), one tab of it at a time, and
  follows a pref changed elsewhere. Older notes here that say "the gear's …" mean its line on that page. ui_test.py
  (`--look FOLDER` also pictures it).
- **Dates are the family's** (2026-12-20): `intl.date_time.pattern_override.date_short` defaults to `yyyy/MM/dd`
  (eumail.cfg; the time alone for today stays Thunderbird's). A folded conversation's row shows its newest mail's date
  (`date(row)` in EumailThreads.sys.mjs), which is what Thunderbird already sorts by. conversation_test.py.
- **eumail as a tab of eubrowser** (2026-11-29, docs/SHARED_TABS.md §12): `layer/ui/EumailTabs.sys.mjs`
  serves `$XDG_RUNTIME_DIR/eu/eumail-tabs.sock`; lent, the main window is laid by eushell over
  the page area of the eubrowser window its tab is in (its window buttons hidden, `eu-lent` in eumail-chrome.css); given back, it
  is its own window again. Does nothing until eubrowser asks. The gear: "Back to its own window".
- **Round of 2026-11-30** (Jim): a tab dragged out of eumail's strip and let go over another
  family app's window takes eumail there (EumailTabs.sys.mjs `attach`; Thunderbird's tabs live in
  its one window, so the window moves, with that tab open); eumail's tab in eubrowser dragged out
  does the same, and eubrowser's tab then goes (`moved`). The junk folder is quiet (not bold, a
  plain muted count; eumail-chrome.css). Every folder is turned newest-first once, the first time
  eumail shows it (`newestFirst`, folder property `eumail.newestFirst`); the person's later order
  stays. The launcher drops the engine's startup cache (`.purgecaches`) whenever a layer file changed.
- **Round of 2026-12-01** (Jim): the strip is always there (also with one tab, whatever
  `mail.tabs.autoHide` says) with the family's round + after the last tab (a new folder tab of the folder
  shown, Thunderbird's own "Open in New Tab"); any tab of it, the first too, drags as eumail, shown as the
  tab, carrying the family's drag type `application/x-eu-tab`, which eubrowser's strip accepts with its
  own drop marker, eushell or not (EumailTabs.sys.mjs `attach`, `newTab`; docs/SHARED_TABS.md §15).
- **Second round of 2026-12-01** (Jim; docs/SHARED_TABS.md §16): lent to a host that asks to `mirror` (eubrowser,
  the Java hosts), eumail's own strip is hidden (`eu-mirrored`) and each of its tabs is a tab of the host's strip
  (EumailTabs.sys.mjs `tabs`, `pick`, `shut`, `new`); a new mail while lent puts the family's orb on its tab there
  (`badge`); its last tab closed in the host quits eumail (`back` with `close`); since §25 so does the host's window closing
  or the host quitting (eumail says eushell `ending` first, so its window is not seen on the way out); only the host
  crashing gives its window back. Tab labels in eumeter's type (Noto Sans Medium 12).
- **Round of 2026-12-08** (Jim): Reply and Reply all side by side on every mail and at the foot (never hidden);
  the Drafts count is plain muted figures, no amber pill, no bold (eumail-chrome.css, as junk); a right click in the
  composer's text or subject brings a menu (spelling suggestions, Add to dictionary, Ignore, Cut/Copy/Paste/Select all;
  EumailCompose.sys.mjs `textMenu`: the pane lives in the window's own document, which has no menu of its own); a PDF
  attachment while lent to eubrowser goes to THAT browser's reader and downloads (`EumailPdf.sys.mjs`, the tab line's
  `open {saved, name}`; pref `eumail.pdf.inHolder`); the reader's saved signatures are one set with eubrowser
  (`scripts/mozilla/EuPdfSignatures.sys.mjs`, laid into both layers by their install.sh; the file
  `$XDG_DATA_HOME/eu/pdf-signatures.json`; pref `eu.pdf.shareSignatures`). Tested headless: compose_test.py (spelling,
  the PDF wrap in place), eubrowser's saved_pdf_test.py (the browser's half, the signatures). The hand-over itself,
  eumail to a real eubrowser, has NOT been run end to end.
- **Later on 2026-12-08** (Jim): **a mail with no formatting was SENT AS ONE RUN-ON LINE** ("no linebreaks, making me
  look like a fool … some emails it worked some didn't"): `deliver` swapped the body for plain text when Thunderbird's
  "Auto" chose plain, and Thunderbird, composing in HTML, read that text as HTML. The body now always stays the pane's
  HTML and `params.format` says HTML outright; Thunderbird makes the plain text itself. "Plain text only" had the same
  fault. The pane's own plain text (`plainOf`) no longer doubles blank lines. Pinned by compose_test.py: three mails
  queued to the Outbox and read back as bytes. **Suggestions of people** (2026-12-08, done
  over 2026-12-17): Thunderbird's index names an address ONCE, from the first mail it saw, so `EumailSearch.sys.mjs` reads
  every name an address goes by from the mails' own From/To lines (`learnNames`) and the address books; accents and
  "Surname, Firstname" do not matter; of one person's addresses the one last used comes first, and a dead one keeps its own
  low place (`rankPeople`); noreply addresses come after everyone and are no person in a search (`noReply`). search_test.py's "Wanda" and compose_test.py. The phone by the same rules: `EumailPeople`,
  `EumailPeopleCore` (tests/people_test.sh), the people of the mails beside the phone's contacts.
- **How new mail arrives** (Jim 2026-12-01: "transparent and editable, easy to find"): the gear's section of that
  name shows each account's line in plain words; each line is a submenu that changes it on the spot (push on/off for IMAP,
  only when asked, or every 1/5/10/15/30/60 minutes) with the account's full server settings one click away
  (EumailUi.sys.mjs `arrivalChoices`). Same settings as Thunderbird's server page; nothing new stored.
- **Third round of 2026-12-01** (Jim; docs/SHARED_TABS.md §18): started by eubrowser for its tab (`--eu-tab=eubrowser`,
  the launcher → `EUMAIL_TAB_FOR`, cleared at once), eumail asks eushell for the page before it has a window (`unseen`):
  the window is never seen on its own, born lent (`eu-lent`/`eu-mirrored` as its document is made, `Tabs.early`), shown
  only where it is laid (EumailTabs.sys.mjs UNSEEN). The host's Back/Forward/Reload reach it (`go`, `reload`; its tabs say
  `nav`). **Conversations in the mail list** (`layer/ui/EumailThreads.sys.mjs`, pref `eumail.threads`, the gear's section of
  that name): one entry per conversation (default; threaded, folded, the row naming everyone in it latest first, "Ann, Bob,
  me (4)", the person's replies from Sent counted), opened out, or each mail separately; each folder takes it once
  (`eumail.threadsMode`), Thunderbird's own View menu stays the person's for that folder after. A single mail whose
  relatives are in Sent opens as its conversation at once (it showed as the plain mail first). A window kept for another
  screen opens scaled to this one (`fitScreens`, `eumail.window.screen`).
- **Its notifications while lent** (2026-12-02, docs/SHARED_TABS.md §19; Jim: "notifs should either come from the app
  its open in or be silent"): EumailTabs.sys.mjs `routeAlerts` wraps Thunderbird's `MailNotificationManager._showAlert` and
  `_showCustomizedAlert` (both kinds of new-mail alert) at run time: lent, the alert goes to the holder as `notify` (eubrowser's
  line, or the family wire), which shows it as its own; the holder's `clicked` opens that mail here
  (`MailUtils.displayMessageInFolderTab`). A holder that doesn't show it: nothing is shown. Not lent: Thunderbird's own, unchanged.
  The new-mail sound is the person's setting and stays. A release that renames those two methods leaves alerts as Thunderbird's (logged).
  Taken back when read (2026-12-03, §28): each alert told keeps its mails; once all are read (opened, marked read, synced) or
  gone, eumail says `unnotify`, and `badge` off once nothing the orb was for is unread (EumailTabs `told`, `sweep`, `watchRead`).
- **Any program's window as a tab of eumail** (2026-12-02, docs/SHARED_TABS.md §22; Jim: "no reason only browser"):
  `layer/ui/EumailWindows.sys.mjs` (loaded by EumailTabs on first use, `attach` per main window): a window of a program that is
  not the family's, dragged onto eumail's strip by its title bar (eushell 3 `winhover`/`windrop`, an amber line on the tab edge
  where it goes), picked from "Bring a window in" (a tab's menu, the +'s right click), or handed over from another family
  strip (`offer` owner `window` on eumail's door), is a Thunderbird "contentTab" (about:blank) wearing the program's title and
  icon, the window laid by eushell over `#tabpanelcontainer`. Closing that tab closes the window as its own ✕ would (its
  question over the tab; the tab kept until it has gone); "Give the window back", or its tab dragged out over nothing of the
  family. **Closing eumail's window closes what is in it** (§25): a `close` listener on the main window and
  `goQuitApplication` (Thunderbird's questions first) close the held windows one by one and wait (Cancel keeps eumail open
  with that tab chosen); only a crash gives them back. Each tab is `about:blank?eu-window=…` (Thunderbird switched to an
  open content tab of the same address, so a second window took the first one's tab). `tabmail.closeTab`,
  `replaceTabWithWindow`, `setTabTitle` wrapped at run time; EumailTabs' eushell line now hands
  lines said unasked to `onShell` listeners instead of taking them for answers; its own strip drags leave such tabs alone.
- **Links in a mail** (2026-12-02, docs/SHARED_TABS.md §23; Jim: "clicking links in eumail also doesnt open in new
  tab, even when eumail is in the browser itself anyway"): `layer/ui/EumailLinks.sys.mjs` wraps Thunderbird's
  `LinkClickHandlerParent.receiveMessage` at run time (its word `openLinkExternally` only; message pane, conversation view)
  and each mail page's own `openLinkExternally` (the menu's "Open Link In Browser"). Lent to eubrowser: the link goes to the
  holder (`open {url, bg}` on eubrowser's line, answered `opened`; the family's `open {tab, lease, url, bg}`) and becomes a
  tab of THAT window right after eumail's tab, chosen; a middle click or Ctrl+click (said by our small actor
  `EumailLinksChild.sys.mjs`) leaves it in the background. Own window, or lent to a Java host: Thunderbird's own
  `openLinkExternally` (the default browser). Thunderbird's phishing question is asked first as Thunderbird asks it.
  No answer from the holder within 1.5 s, or `eumail.links.inHolder` false: the default browser. A release whose link actor
  no longer reads as on 161 is left alone (logged).
- **Search, and a tab only when asked** (2026-12-02, docs/EUMAIL.md §12; Jim: "every search, every click on a search,
  new tab new tab new tab … search was surprisingly bad in quality"): `layer/ui/EumailSearch.sys.mjs` + `search.css`.
  Thunderbird's index (Gloda) asked on its own connection with our own questions (read only): people first (To/Cc/From
  through its `involves` records — its text column never holds Cc names, and writes "undefined" for addresses without a
  card), then the words; sender 60, recipient 56, subject +25, text +8, phrase +12, recency up to +40 halving every 90
  days; grouped into conversations. Under the search box as you type: People (address, how many mails), Mails (sender,
  subject, the line with the words marked, date), "Search all mail for …"; ↑ ↓ Enter Esc; middle/Ctrl click = new tab.
  Results are Thunderbird's own mail list in THIS tab (a synthetic view; Best match (default) · Newest, ✕), each row naming who
  is in it, the words marked, the line they were found in. In place (`eumail.inPlace`): searches, suggestions,
  Thunderbird's own ways to its results tab (`tabmail.openTab` wrapped for `glodaFacet`/`glodaTableList`, and for a
  `mail3PaneTab` with a `syntheticView`: "Open message in conversation"), a double click / Enter on a mail
  (`cmd_openMessage` wrapped: the mail fills the mail area, `eumail-reading`, until Back/Esc/✕). A tab: middle click,
  Ctrl/⌘ + click or Enter, Alt+Enter in the box, Thunderbird's "Open in New Tab" entries. Back/Forward (each 3-pane's
  `commandController` wrapped for `cmd_goBack`/`cmd_goForward`, so the holder's buttons too) step through searches and
  views first, then Thunderbird's own mail history. Gear: "Search: people, suggestions, best results" (`eumail.search`),
  "Searches and opened mails in the same tab". Measured (made-up 3267 mails): the person's newest mail in the top 3 for
  13/50 full names in Thunderbird's results, 50/50 with eumail; first names 12/42 → 41/42 (best match), 38/42 (newest).
  `tests/search_test.py` (+ `search_selftest.js`, `search_corpus.py`).
- **The composer's keys, To/Cc/Bcc suggestions, From** (2026-12-03, docs/EUMAIL.md §13; Jim: "arrow keys in navigating
  compose … do not work at all. 'to' and cc/bcc should provide suggestions … and should let you pick sending address as
  gmail does"). CAUSE of the keys: the text is an editable `<div>` in Thunderbird's main window (a chrome document); there
  Gecko runs the window's caret-browsing commands for ← → ↑ ↓ Home End PgUp PgDn (Ctrl too), which move the caret and then
  move the focus "to the caret", landing on the side bar's pinned button: one key worked, the keyboard left the mail, every
  key after went nowhere (own window and lent alike; any editable div there does it; `<input>`s and Shift+keys were fine).
  `caretKeys` in EumailCompose.sys.mjs does those collapsing moves with `Selection.modify` on keydown. To/Cc/Bcc suggest
  the people written with (EumailSearch's `people()`, the search box's own ranking: how much and how recently; Sent counts)
  then address-book cards; name + address; after every comma; ↑ ↓ Enter Tab Esc, click. From: shown whenever there are two
  or more addresses across accounts (as before); ⋯ "Send from another address…" opens Thunderbird's own "Manage
  Identities…" for the account (account settings tab, its identities list opened there); a pane picks up a new address the
  next time it is used. `tests/compose_test.py` (+ `compose_selftest.js`).
- **Gmail's "send as" addresses and their signatures** (2026-12-16 / 12-18, docs/EUMAIL.md §10.11): `layer/ui/EumailAddresses.sys.mjs`
  reads them from the person's own Sent, no Google permission: the gear's "Your other addresses (send as)" and ⋯ in a pane.
  An address added takes the signature its newest mails carry (Gmail's `gmail_signature` div, or a `-- ` block the same in
  two of the newest three; read only from the copy on this computer, never fetched; cleaned by `cleanSignature`: no script,
  no remote picture). An identity already set up is never changed unasked: the gear offers the one found, one click.
- **The composer's format keys** (2026-12-13, Jim: "ctrl i ctrl b for text editing dont even work"): same cause as the
  arrows (an editable `<div>` in a chrome document gets none of a web editor's keys; the window's own took them, Ctrl+U
  the mail's source). EumailCompose.sys.mjs `formatKey`: Ctrl/⌘ + B I U, K (link), \\ (remove formatting), Z / Shift+Z / Y,
  Shift+7 8 9 (numbered, bulleted, quote), only with the keyboard in the text; the buttons' tips name them. compose_test.py.
- **A paste keeps its form, not the page's dress** (2026-12-13): EumailCompose.sys.mjs `cleanPaste` / `undress`: text pasted
  from a web page keeps bold, links and lists and drops colours, grounds, typefaces and sizes (black text pasted into the
  dark composer could not be read, and the composer has no tool for those). Ctrl+Shift+V and pasted files stay Gecko's.
  Pref `eumail.compose.cleanPaste`, the gear's "Pasted text drops the page's colours and typefaces". compose_test.py.
- **Send shows the mail once in Drafts, then in Sent** (2026-12-14, Jim: "when i hit send, eumail was in browser tab,
  got glitchy jumped out full screened appeared in drafts and deleted and again then finally in sent. buggy."). Proved
  with a stand-in mail server (`tests/imap_standin.py`): with Drafts on a server, Thunderbird's `deleteMessages` takes
  the copy off the list first and tells the server after, and a re-read of the folder in between (the next save's
  upload, the Sent copy) lists it again: gone, back, gone, for every copy replaced and for the draft at Send.
  EumailCompose.sys.mjs `dropMessage` now tells the server first on such a folder (`storeImapFlags`, the key kept from
  the save: `deliver` reads `messageSend.messageKey`), so the list follows once; local folders were never affected and
  go as before. `sendNow` waits for a save still on its way (the copy it made stayed behind on a slow server) and the
  autosave holds while a send runs. Send from a pane in a tab of its own goes back to the dock for the wait (`popIn`,
  not `closeTab`, which left the pane in the removed tab: Undo brought back nothing) and Undo opens its tab again.
  **The jump out of the tab is NOT proved** (no GNOME session can be driven from a test). What is known: Send in the
  docked pane says nothing to the host or to eushell (checked); Send from a tab of its own closes that tab, and
  eubrowser then showed the site to the right instead of eumail (fixed there, `mirror`; eubrowser's mirror_test.py).
  Hardened without proof: EumailTabs.sys.mjs tells eushell a new title only once it has stood for a tick (the
  document's title is ahead of the window's), and eushell lets a held window go for a title only when another window
  of the same program carries it (it freed the window to its own place, maximised if it had been). ui_test.py's third
  start: lent to a stand-in host with a stand-in eushell, Drafts and Sent on the stand-in server.
- **A saved draft is read** (2026-12-14, Jim: "anything i made on eumail is 'unread' - what? i wrote them"):
  Thunderbird uploads a draft to a mail server flagged `\Draft` only (seen with `imap_standin.py`), so Gmail's own
  pages showed eumail's drafts as new. EumailCompose.sys.mjs `keptAsRead`, from `deliver` after every save that is
  not a send: the server is told `\Seen` by the number the save was given (`storeImapFlags`), a copy the list
  already holds is marked read. ui_test.py's third start checks every copy uploaded to Drafts and Sent.
- **What is in Sent is read** (2026-12-14, Jim: "its not d*** unread if i am the one who sent it"): the copy
  Thunderbird keeps is uploaded read (checked); an unread one in Sent was put there by something else (the provider's
  own copy, another program). EumailCompose.sys.mjs `sentIsRead`: every folder flagged Sent is looked at at start and
  4 s after each send, what is unread there is marked read (told to the server), and each mail arriving in one after
  (`msgAdded`). Pref `eumail.sent.read`, the gear's "Sent mail is always read". ui_test.py plants an unread mail in
  the stand-in's Sent. A conversation's row in the Inbox is not touched by this.
- **A lent window's size is never its own** (2026-12-02, docs/SHARED_TABS.md §26): while lent, `EumailTabs.keepOwn` takes
  `screenX screenY width height sizemode` out of the main window's `persist`, so Thunderbird neither saves the tab's size
  as eumail's own (before: eumail remembering "maximised" was left "normal, 952×652" after one lending) nor, born for a tab
  (`beforeLayout`, at `document-element-inserted`, before Thunderbird reads its kept state), opens maximised for it. Given
  back, `persist` is whole again and a window born for a tab takes its kept size, place and maximised (`ownPlace`); one lent
  while open is put back by eushell. First run: only the account hub (needed) and Thunderbird's "Know your rights" bar
  (a non-blocking notice) appear on a fresh profile; nothing to turn off was found.
- **The three panes always fit** (2026-12-04, Jim: "the default width for inbox vs message area was so wide if i didnt
  have such a big screen i wouldnt have been able to even adjust it"): `layer/ui/EumailPanes.sys.mjs` + `panes.css`, per
  about:3pane. CAUSE: Thunderbird's first widths are fixed lengths (folders 18em, mail 54em), and once a mail width exists
  (dragged, or kept in xulstore) its pane-splitter PINS folders and list at their pixels (`width: …px !important`,
  `resize-with-window`/`resize-lock-ids`) so only the mail follows the window; made narrower (smaller window, other screen,
  lent into a tab) the mail hits its 300 px least and the grid runs past the right edge — list widened on 1920, then 900:
  the list/mail splitter beyond the window. Now: no width of the person's → proportions (folders 17 % in 180–260 px, mail
  50 % in 380–1000 px, list the rest); on load, every size change and every pin, a pinned pane that no longer fits is held by
  `max-width` (folders leave the list its least, the list leaves the mail its least), the pin itself untouched, so with room
  again (window wider, tab given back) it is exactly its kept width; Thunderbird's least widths scale down below a 1000 px
  tab (14 / 30 / 30 %). Nothing written to xulstore (Thunderbird still writes only on a drag). `eumail.panes.fit` false:
  Thunderbird's own. Measured headless + live at 1900/1240/900/lent 1000 → given back: no overflow, exact restore.
- **The split is the person's, as shares of the width** (2026-12-07, Jim: "way wack compared to where id last left it …
  the problem was not fixed"): the 12-04 fit only kept the panes inside the window. Thunderbird keeps folders and mail as
  PIXELS, so a split set in one window size is a different split in every other (own window ↔ a tab of eubrowser).
  EumailPanes `keep` records what is seen when a splitter is let go as shares of the tab's width (`eumail.panes.shape`),
  `lay` lays them at load and at every width (through the splitters' own `width`; xulstore never written by us). No share
  yet: Thunderbird's pixels stand unless they leave the list under a fifth of the tab. `ui_test.py` checks three sizes.
- **A single key while lent does nothing until eumail was touched** (2026-12-07, Jim: opened in eubrowser it "randomly
  popped up the compose editor"): not reproduced; the only unasked way to a pane is Gmail's key `c` landing in eumail's
  window while the person types for the host. EumailUi `keys`: lent, single keys act only after a click in eumail or a
  moving key since the keyboard came to it; a held key never repeats a command. Own window: unchanged.
- **A mail in another language is translated** (2026-12-07, docs/EUMAIL.md §14; Jim: "bake in auto-translate"):
  `layer/ui/EumailTranslate.sys.mjs`, per about:message. The engine's own translator (Firefox's, shipped but off in
  Thunderbird), on this computer; a line under the header (Show original · Never translate <language>);
  `eumail.translate` auto | ask | off, the gear's "Mails in another language". The language lists and files come
  from Mozilla through eumail's own `source()` (HTTPS, size + SHA-256; Mozilla's signature on the lists NOT
  checked), kept in `<profile>/eumail-translate/`. `tests/translate_test.py` (stand-in servers). Every other
  test sets `eumail.translate` off: **no test may fetch from Mozilla**, but for `tests/translate_real_test.py`
  (one real German → English translation; by hand, with Jim's word: run once 2026-12-07, it worked, 2.7 s
  with the fetch of 23 MB).
  **The phone has it too** (same day, §14.1; Jim: "phone should also have translation in eumail"): the same
  engine (Mozilla's Bergamot) in a web view no window holds, the same lists and files from Mozilla (size +
  SHA-256; signature NOT checked), a line above the mail, default **offer** (not translate: 20–60 MB a
  language, perhaps on mobile data). `android/layer/assets/eumail-translate/bergamot-translator.js` is
  Mozilla's file, whole, from the desktop engine's omni.ja (Thunderbird 161.0): **renew it together with
  `EumailTranslateCore.WASM_MAJOR` / `MODEL_MAJOR`** (the glue and the binary must be of one major version).
- **A mail sent reads as an ordinary Thunderbird mail** (2026-12-07, docs/EUMAIL.md §15; Jim: "sent mail from eumail
  wont be identified as weird by receivers in any way"): **nothing of ours may show in a mail that leaves** — no header,
  no program name, no markup. `EumailUi.sys.mjs` `sentAsThunderbird` puts `User-Agent: Mozilla Thunderbird` back (the
  windows' brand had made it "eumail"); `ui_test.py` checks every mail its stand-in server receives. Phone: upstream's
  message builder is untouched; a mail sent later is dated when it goes (`EumailSendLater.freshDate`).
- **The empty mail area as tiles** (2026-12-18; Jim 2026-11-23: "a custom grid that starts out plain"):
  `layer/ui/EumailGrid.sys.mjs` + `grid.css`, rules `EumailGridRules.sys.mjs` (eubrowser's new tab's). Over the message
  pane while no mail is shown; plain until arranged (a quiet "Arrange tiles" at its corner, the gear, a hold, or a right
  click); after a change the family's Undo chip stands over the bar about ten seconds, also after Done; tiles Unread, Recent from people, Search, any folder; kept in `eumail.grid.tiles`; `eumail.grid` false
  (settings: "Tiles where no mail is open") removes it. `tests/grid_rules_test.mjs` (Node), `tests/grid_test.py` (~2 min,
  two starts). docs/EUMAIL.md §10.4.
- **Mail only** (2026-12-19; Jim: "eumail doesnt need thunderbirds calendar/tasks/chat/address book sidebar stuff or
  any of that really, its a mail service moreso, we have eu alternatives for those anyway"): pref `eumail.mailOnly`
  (default true). eumail-chrome.css hides under it the spaces side bar and its pinned button, the today pane, their
  toolbar items, menus and app-menu entries; EumailUi `mailOnly` hides the menu entries inside closed menus (only what
  it hid comes back), disables their keys (Ctrl+Shift+B, F11, the calendar's), closes their tabs a session restored,
  and follows the pref live. Nothing deleted: contacts still suggest addresses, calendars and chat accounts stay as
  they were. The gear's "Thunderbird's calendar, tasks, chat and address book" brings them back. ui_test.py.
- **eumail as any family app's tab** (2026-11-29, docs/SHARED_TABS.md §14): the same door speaks the
  family's tab words (eu-desk TabWire), so the main window can be laid into any family app's strip;
  the gear's "Move to <app>"; eu-desk TabDoor and eubrowser name `eumail-tabs.sock` as eumail's door for tabs.
- **The family's tabs** (2026-11-29): Thunderbird's tab strip dressed to docs/FAMILY_UI.md §16 in
  eumail-chrome.css, on by default (`eumail.familyTabs`, the gear's "The family's tabs").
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
  (eubrowser opens them as tabs of its window when it is that default; lent
  to eubrowser, they go to that window over the tab wire, below),
  attachments with their default; our "Open with" lists every program the
  system has for the kind, the default first, none first for being ours.
- **Files in the composer** (Jim, 2026-12-17: "nothing receives attachment drop"). `DataTransfer.types` names a file
  only "Files"; ask `mozTypesAt(i)` for `application/x-moz-file` (`attachable`, `carried`). Files of another mail and whole
  mails are read by `allOf` (a stream listener): the old loop asked an ended stream for more and threw every time, so a
  forward, a reopened draft and a scheduled mail went without their files, silently. Now a file that cannot be read is
  named in the pane, such a draft is not replaced, and a scheduled mail is not sent without it.
  `eumail/desktop/tests/drop_test.sh [pictures' folder]`: real drags on an invisible desktop, ~3 min.
  2026-12-21 (Jim: "i was just trying to drop a pdf into an email and it just doesnt work at all"; the 12-17 code he
  ran had passed every real drag of drop_test.sh, so the source of his drag is not known): `attachable` also takes
  `text/uri-list` with file:// addresses, `application/x-moz-file-promise-url` and the types of every item, `carried`
  falls back to the uri-list and to `dt.files` (`mozFullPath`). Every drag let go on or over the composer, and every drop
  in eumail's window outside one, is noted by its KINDS ONLY (never a name or a content) in
  `~/.local/share/eumail/last-drops.txt` (`noteDrag`): the file to ask for when a drop is still not taken.
- **Attach… with eufiles** (2026-12-21, Jim: "the attach button still uses nautilus not eufiles despite other things
  being eufiles by now"): when `/opt/eufiles/bin/eufiles` is there and stands in GNOME Files' place
  (`~/.config/eufiles/system-role.json` `on`), `pickFiles` runs `eufiles --pick --multiple --out=<tmp file>`
  (eufiles-desktop `PickMode`: a window of its own, the paths written NUL-separated, exit 4 = closed without a choice);
  it cannot start → the system's chooser. Pref `eumail.attach.eufiles`, settings' "Attach with eufiles". Never forced:
  it follows the person's own eufiles switch.
- **One inbox for every account** (2026-12-21, Jim: "desktop eumail should have shared inbox view like mobile does";
  docs/EUMAIL.md §21.1): `layer/ui/EumailUnified.sys.mjs`. Thunderbird's own Unified Folders mode, laid above All Folders
  ONCE per profile when there are two mail accounts or more (noted in xulstore, `folderTree` `eumail-unified`; the folder
  pane's own menu is the person's after), and the first tab of a start opens on the unified Inbox where Thunderbird would
  open an account's Inbox or nothing. Pref `eumail.unified`, settings' "One inbox for every account" (`Unified.set`).
- **The name receivers see** (2026-12-21, Jim: "should just trust what gmail had it not force its own"; §21.2):
  `layer/ui/EumailNames.sys.mjs`. An identity's name is taken ONCE from the newest mail in the account's Sent (the copy
  here, never fetched) that Thunderbird did not write (`EumailAddresses.byThunderbird`: Message-ID 8-4-4-4-12@), when it
  differs from the typed one; said at the foot of the window (Keep “typed”), on the settings page per address, and under
  Your Name in Thunderbird's am-main. Kept with the identity (`eumail_name_sent` / `_typed` / `_choice` / `_read`). Pref
  `eumail.names.fromSent`. An account just added has its Sent LIST read at once for this (`readSent`: `updateFolder`,
  headers only; pref `eumail.names.readSent`). **Never change an identity's name any other way.** `tests/unified_test.py` covers both.
- **Tests:** `python3 eumail/desktop/tests/compose_test.py <unpacked thunderbird>` (the composer's keys, suggestions, From; ~1 min), `python3 eumail/desktop/tests/search_test.py <unpacked thunderbird>` (search ranking against Thunderbird's
  own, suggestions' speed, in-place opening and Back; ~3 min), `python3 eumail/desktop/tests/ui_test.py <unpacked
  thunderbird>` (the module's touches; three starts, the third lent to a stand-in host with Drafts and Sent on
  `imap_standin.py`, a mail server on this machine; ~5 min) and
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
| `android/layer/` | The layer's own files: `kotlin/EumailFamilyProvider.kt` (the seam: accounts, inbox, search; read / unread since v2), `kotlin/EumailLinkActivity.kt` (eu://eumail/thread, reply, compose), `kotlin/EumailOAuthConfigurationFactory.kt` (sign-in through eumail's own clients), `kotlin/EumailDeleteUndo.kt` + `EumailDeleteSnackbar.kt` (undo for every delete), `kotlin/EumailCheckLine.kt` (the drawer's "how new mail arrives"), `kotlin/EumailSendLater.kt` + `EumailComposeSendLater.kt` + `EumailScheduledMenu.kt` (send later; undo send lives in EumailDeleteUndo), `kotlin/EumailTranslateLine.kt` (the line above a mail in another language, the setting) + `EumailTranslateEngine.kt` (the translator in a hidden web view) + `EumailTranslateCore.kt` (Mozilla's lists, which files, the checks; plain Kotlin) + `EumailZstd.kt` (unpacks Mozilla's files; plain Kotlin) + `assets/eumail-translate/` (the engine's page; `bergamot-translator.js` is Mozilla's, MPL-2.0), `kotlin/EumailSignInFacts.kt` (which providers want an app password, the words shown; plain Kotlin) + `EumailSignIn.kt` (what the server last said, per account) + `EumailSignInNotice.kt` (the line under the mail screen's top bar: "Couldn't sign in to …", Check password, Try again) + `EumailAppPasswordHint.kt` (the line under a password field), `kotlin/EumailReplyButtons.kt` (Reply all beside Reply in a mail's header), `kotlin/EumailQuietBadge.kt` (Drafts' count, muted), `res-ui/`, `res-drawer/`, `res-server/` (their texts, en/de/fr/ja; `res-ui/layout/` the notice), the placeholder mark. |
| `android/tests/translate_test.sh` | Checks the translator's plain parts on this computer (`TranslateTest.kt`: 75 checks; stand-in servers on 127.0.0.1, the unpacker against the `zstd` program), `worker.js` against a stand-in translator (`worker_selftest.js`: 12) and the page's scripts' syntax. No Gradle run, no phone, **nothing asked of Mozilla**. |
| `android/layer/tide/` | The tide (docs/EUMAIL.md §18): `EumailTide.kt` (into the theme library: a faithful copy of eu-look's EuTide, the clock through kotlinx-datetime; every Compose screen's scheme goes through `follow`), `EumailTones.kt` (legacy/ui/base: the switch, prefs `eu-tones`/`follow`, and the overlay laid over the older screens' themes), `eumail_tide_styles.xml` + `EumailTideStyles.kt` (**generated** from EuTide by `tests/tide_test.sh --write`; never hand-edit), `EumailTonesSetting.kt` (Settings › Display › "Tones follow the day and seasons"; texts in `res-ui/values*/eumail_tones_strings.xml`). |
| `android/tests/tide_test.sh` | Proves `EumailTide.kt` answers exactly as eu-look's `EuTide.kt` (compiled side by side with small stand-ins for Compose), that on Thunderbird's own ThemeColors.kt only the grounds move with text kept at 4.5 : 1, and that the generated overlays are what EuTide makes today (`--write` remakes them; run it after any change to EuTide or the palette). No Gradle run, no phone. |
| `android/tests/signin_test.sh` | Checks `EumailSignInFacts.kt` on this computer (`SignInTest.kt`: 25 checks). No Gradle run, no phone, **nothing asked of any mail provider**. |
| `android/oauth-clients.properties` | OAuth client ids and return addresses built into eumail (empty = that provider asks for a password). eusuite's own Google client is capped at 100 accounts, so it is NOT built in (2026-12-19): **one eumail for everyone**, and a person given the client pastes it in setup as a sign-in code ("I have a sign-in code for Google"; `EumailSignInFacts.googleCode`, kept in prefs `eumail-signin-code`). `oauth-clients.local.properties` (ignored) is only where its maker keeps it; nothing reads it. docs/EUMAIL.md §10.1. |
| `android/build.sh` | Lays the layer, builds Thunderbird's release, signs with the family key → `android/out/eumail.apk`. |
| `desktop/install.sh` | Installs the desktop eumail (engine, layer, launcher, icon, menu entry). |
| `desktop/eumail` | The launcher (`~/.local/bin/eumail`): lays the layer, runs Thunderbird as eumail, hands `--link=eu://eumail/…` over. |
| `desktop/layer/` | `eumail.cfg` + `autoconfig.js` (defaults; loads `ui/`), `chrome/` (colours, eumail's own controls), `extension/` (the door's MailExtension), `ui/` (EumailUi.sys.mjs, EumailCompose.sys.mjs + compose.css (the composer in the main window), EumailGrid.sys.mjs + EumailGridRules.sys.mjs + grid.css (the empty mail area as tiles, docs/EUMAIL.md §10.4), brand texts, start page, `gmail.html`; the brand pictures are drawn by install.sh). |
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
Since 2026-12-18 also `tones` ("on"/"off", eumeter only: its "Apply to all family apps" sets eumail's
"Tones follow the day and seasons"; eu-common `TonesFamily`), answered without being listed in `hello`'s offers, as
eu-seam's providers answer it.

## State

2026-12-20 (phone, night; docs/EUMAIL.md §20): **no standing notice at all**: push runs from an ordinary service
(`EumailPush.kt`; apply.py takes `startForeground` out of PushService), so "Waiting for new emails" is gone; with battery
use "Unrestricted" mail still arrives at once, the drawer's line says which. **People from all mail** (`EumailHeaders`,
`EumailHeader`) and **search as on the computer** (`EumailSearchPanel`, `EumailSearchCore`): people first, then the
server's mails as one types. Seen on an emulator against a stand-in server (`imap_standin.py` now answers word searches;
IDLE added only in a scratch copy). Published in a release that day.

2026-12-20 (phone, later): **Reply stood UNDER Reply all** since it was built on 2026-12-08 (never seen on a phone till
now): ConstraintLayout's copy of a view's params carries that view's own place along. `EumailReplyButtons` gives the second
button params of its own; seen side by side on an emulator, Reply answering the sender alone. `out/eumail.apk` built with it.

2026-12-20 (phone): **read mails and the line under a subject can be read in the dark**: upstream draws both in
`colorOutline`, which on the family's grounds was dark brown on black; `MessageViewHolderColors.kt` now takes
`colorOnSurfaceVariant` (apply.py, one named edit, two places). Seen on an emulator before; `out/eumail.apk` built with it.
Pictures for the store's page (desktop): `desktop/tests/store_shots.py <engine> <folder>`, made-up mails, nothing sent.

2026-12-18 (phone; docs/EUMAIL.md §18): **the tones follow the day and the seasons**, as in every family app: the
Compose screens through the theme library (EumailTide.follow), the older screens through theme overlays made from
EuTide; Settings › Display › "Tones follow the day and seasons", on by default; eumeter's "Apply to all" reaches it
(the door's `tones`). Six one-line upstream edits. `tests/tide_test.sh` passes (20 checks). Laid on THUNDERBIRD_25_0;
`build.sh` assembled `out/eumail.apk` (offline, JDK 21, under eu-run 10G); the APK holds the 90 overlays and the
switch's texts; no new permission. **Not seen on a phone.**

2026-12-08 (phone; docs/EUMAIL.md §17): **never a lone Outbox without a word** (Jim: "I just see outbox, no actual
mail"): an account whose folder list was never fetched has only its local Outbox, and upstream says why only in a
system notification or the log. Now the mail screen says it ("Couldn't sign in to <account>: <the server's words>",
Check password, Try again; Google's app password said at the notice and under every password field). **Reply and
Reply all side by side** in a mail's header; **Drafts' count muted**; "How new mail arrives" names notifications off
and battery saving. Upstream lines: MessagingController +5, MessageHeader.java +2, MessageViewFragment 1 changed,
FolderListItem +1, the two server forms +1 each, setup's password step +4. Laid on THUNDERBIRD_25_0 (twice,
identical); every changed module and the app module compile and their resources link (offline, JDK 21);
`tests/signin_test.sh` 25 passed. **App NOT assembled this round** (5.5 GB free, swap full: `out/eumail.apk` is
still 2026-12-07's, without this); nothing seen on a phone; the cause of Jim's own lone Outbox is read, not proved.
Google / Microsoft sign-in without a password still waits for his OAuth clients (§10.1).
**Assembled later that day** (`out/eumail.apk`, 2026-12-08): upstream's own snapshot library
`net.thunderbird.components.core:outcome:0.1.0-SNAPSHOT` had aged off Sonatype's snapshots, and the failed online
look-up also made Gradle forget its cached copy. `build.sh` now takes `EUMAIL_GRADLE_ARGS` (e.g. `--offline
--max-workers=2`) and `EUMAIL_KEPT_SNAPSHOTS` (a Maven folder of such libraries, offered first through
`kept-snapshots.init.gradle`; the copy saved from the cache is at `~/.gradle/eumail-kept-snapshots`). Built with both
set, JDK 21, `GRADLE_OPTS=-Dorg.gradle.jvmargs=-Xmx5g`. A plain `build.sh` fails until upstream republishes or the
pin moves (`install-phone.sh` never rebuilds eumail: it installs the APK last built).

2026-12-07 (later): **sent mail reads as ordinary mail** (docs/EUMAIL.md §15): desktop `User-Agent` is
Thunderbird's own again (`ui_test.py` passes with the new check on every sent mail); phone: a mail sent later is
dated when it goes (compiled, not run). **One real translation run on the desktop** (worked). The phone's
translator parts pass against the real files it fetched (`android/tests/real_files_test.sh`, nothing asked of a
server; in node, not a web view). **Phone app assembled** (`android/out/eumail.apk`); still never run on a phone
by us.

2026-12-07 (phone): **a mail in another language is translated** (docs/EUMAIL.md §14.1): four layer files
beside the message view, the engine's page as assets, texts en/de/fr/ja, three one-line upstream edits. Laid
on THUNDERBIRD_25_0; `:legacy:ui:legacy` compiles (release, offline) and its assets merge;
`android/tests/translate_test.sh` passes (75 + 12 checks). **App not assembled, never run on a phone, no real
translation ever run** (Mozilla's files may not be fetched by a test); the line was never seen.

2026-12-22 (desktop and phone): **quoted text at a mail's end starts closed**
(Jim: "collapsed and expandable"). Desktop: `layer/ui/EumailQuotes.sys.mjs`, attached to every
message page (the conversation view and a mail read alone), pref `eumail.quotes.fold`
(Settings, Reading). Phone: `android/layer/kotlin/EumailQuoteFoldCore.kt` and
`EumailQuoteFold.kt` (no script in the mail page: a checkbox, its label and one style rule),
Settings, Display. Only a quote at the END closes; print and Reply carry the whole mail.
26 made-up mails in `desktop/tests/quotes/` serve both: `desktop/tests/quotes_test.py`,
`android/tests/quotes_test.sh`. docs/EUMAIL.md §22. Never seen in a real window or with a real account.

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
