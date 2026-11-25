# Thunderbird against Gmail web: complaints, gaps, and what eumail's layer can close

Researched 2026-11-23 for eumail (`eumail/CLAUDE.md`, `docs/EUMAIL.md`).
Question from Jim: what do people complain about in Thunderbird, how does
it compare one-to-one with Gmail web (where most of our users come from),
and what would make the move easy enough that offline mail and family
integration win.

Nothing here has been tried in eumail. Every "our layer could" is a
proposal; on the desktop a visible change is Jim's call
(`eumail/CLAUDE.md`).

## 0. Read this first

**Versions.** The brief said "ESR 140 and the monthly releases". The ESR is
now **153 "Meadow"** (July 2026), which succeeded 140 "Eclipse" (July 2025)
([153 announcement](https://blog.thunderbird.net/2026/07/thunderbird-153-meadow-is-out-now/),
[140 announcement](https://blog.thunderbird.net/2025/07/welcome-to-thunderbird-140-eclipse/)).
eumail's desktop pins **160.0** (`eumail/desktop/install.sh`, `PINNED`) and
then lets Thunderbird's updater run, so **eumail is on the monthly release
channel**. That matters for every extension below: extensions that reach
into Thunderbird's internals break on monthly releases more often than on
the ESR (section 1.1, 1.3, and the Quicktext note in 1.4).

**What the layer can do, by side.**

| Side | Mechanisms we have | What that rules out |
|---|---|---|
| Desktop (Mozilla's unmodified build) | `defaultPref` in `layer/eumail.cfg`; CSS in `layer/chrome/`; `policies.json` (installs extensions; can pass settings to an extension that reads managed storage); our own MailExtension (`layer/extension/`, public API) | Any change to Thunderbird's own code. No patches at all: the engine is never compiled. |
| Phone (built from source) | Named patches of a few lines in `android/apply.py` (defaults, identity, colours); new files beside upstream's | Anything that restructures upstream code without Jim's sign-off |

So on the desktop every gap is closed by a pref, by CSS, by somebody's
extension, or by code in our own extension. On the phone a gap is closed by
a default flip or it is "large work".

**What I could and could not read.** Read directly: Thunderbird's roadmaps,
release posts, the add-on site's API (versions, licences, user counts),
Bugzilla's API (votes, status), GitHub's API for the Android issues, two
Hacker News threads (first half of each), Thunderbird's pref source files.
Refused or unreadable (HTTP 403 / script-only pages): Mozilla Connect idea
pages (kudos counts), support.mozilla.org knowledge-base articles, the
add-on site's HTML pages, the Android Authority article, Reddit (not
attempted through search results; nothing from r/Thunderbird is cited).
Those are quoted only from search-result summaries and are marked
"(summary only)". The list of unverified points is section 6.

---

## 1. Thunderbird desktop: the recurring complaints

"How common" uses what could be counted: Bugzilla votes, add-on daily
users, repeated threads. Bugzilla votes are low numbers by nature (392 is
the most-voted open bug in the product), so 100+ is a lot.

### 1.1 Conversation view and threading

- **The complaint.** Thunderbird threads within one folder. Your own
  replies live in Sent, so a thread in the Inbox shows only the other
  side. There is no Gmail-style stack of messages that expands in place.
  This is the most repeated complaint from Gmail users: the Mozilla
  Connect idea "True threaded conversations in Thunderbird" has years of
  comments calling it "table stakes" and "the biggest complaint I hear
  about Thunderbird" ([idea thread](https://connect.mozilla.org/t5/ideas/true-threaded-conversations-in-thunderbird/idc-p/42224), summary only);
  Bugzilla has the meta bug [1920833 "Implement proper conversation view like GMail"](https://bugzilla.mozilla.org/show_bug.cgi?id=1920833)
  (open, last touched 2026-11-15) and
  [1843075 "Ability to include Sent email in threaded view"](https://bugzilla.mozilla.org/show_bug.cgi?id=1843075) (open).
- **Fixed by a release?** No. The [desktop roadmap](https://roadmaps.thunderbird.net/en-US/desktop)
  (updated 2026-10-22) lists Conversation View as **Planned**, blocked on
  the new global database ("Panorama"), which is **Active** with no target
  version. A Nightly-only pref `mail.thread.conversation.enabled`
  ("experimental conversation view based on Gloda") exists in the source
  ([all-thunderbird.js](https://raw.githubusercontent.com/mozilla/releases-comm-central/master/mail/app/profile/all-thunderbird.js),
  added by [bug 1920834](https://bugzilla.mozilla.org/show_bug.cgi?id=1920834));
  it sits in a Nightly-only block. **Corrected 2026-11-23 (eumail work):**
  only the pref's *default* and its Settings checkbox are Nightly-only; the
  view's code (`message-pane.mjs`, `conversation-view.mjs`) ships in the
  160 release build, so setting the pref turns it on. eumail now sets it
  (with a switch in the gear); not yet seen in a real window.
- **What fixes it today.**
  - *Built in, partial:* threaded view is the default since 102; the
    Appearance settings added in 140 set threading and sort order for
    every folder at once ([140 release notes](https://www.thunderbird.net/en-US/thunderbird/140.0esr/releasenotes/)).
    Prefs: `mailnews.default_view_flags` (1 = threaded, the default),
    `mailnews.default_sort_order` (2 = descending, the default),
    `mailnews.default_sort_type` (18 = date)
    ([mailnews.js](https://raw.githubusercontent.com/mozilla/releases-comm-central/master/mailnews/mailnews.js)).
  - *Built in, partial:* "Open Message in Conversation" (Ctrl+Shift+O)
    opens a tab with every sent and received message of the thread from
    all folders; it needs the global search index on, and people report it
    greyed out at times ([support thread](https://support.mozilla.org/en-US/questions/1429274), summary only).
  - *Built in, partial:* a saved-search folder over Inbox + Sent, threaded
    (the workaround given in bug 1843075).
  - *Pref, untested for Gmail:* `mail.identity.default.fcc_reply_follows_parent`
    (default false; the setting "Place replies in the folder of the
    message being replied to"). With it on, your reply is filed beside the
    message it answers, so the native thread shows both sides. On a Gmail
    account Thunderbird normally files no sent copy at all (Gmail's SMTP
    does it), so whether this pref takes effect there, and whether Gmail
    then shows the sent mail with the Inbox label, **must be tested**.
  - *Extension:* **Thunderbird Conversations** (was "Gmail Conversation
    View"). MPL-2.0, version 4.3.18 of 2026-10-31, compatible 140 to
    162.0a1, about 23,900 daily users, rating 3.8 of 5
    ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/gmail-conversation-view/),
    [source](https://github.com/thunderbird-conversations/thunderbird-conversations)).
    It replaces the reading pane with a Gmail-like stack: own replies
    inline (found through the global index), collapsed older messages,
    quick reply at the bottom. Maintained, but it has broken on new
    monthly releases more than once ("again broken with TB 136", Connect
    thread above; 4.3.9 was a fix for 149). Its README promises the latest
    release "where possible", with lag.

### 1.2 Search

- **The complaint.** Global search (the "Gloda" index) is slow on big
  mailboxes, sometimes incomplete until the index is rebuilt, matches word
  stems so results are noisy, and has no query language. Seen in both
  Hacker News threads read ("search matches word stems… a 13-year-old
  bug"; "it just needed better search", [TB 140 thread](https://news.ycombinator.com/item?id=44492682),
  [April 2026 thread](https://news.ycombinator.com/item?id=47700388)),
  in support threads ([1317213 "Global Search is very slow and incomplete"](https://support.mozilla.org/en-US/questions/1317213), summary only),
  and in [bug 538821](https://bugzilla.mozilla.org/show_bug.cgi?id=538821)
  (98 votes, open since 2010: Gmail-style expressions in the quick filter).
- **Fixed by a release?** No. The rewrite waits on Panorama (roadmap:
  Active, no version).
- **Today.** Three built-in searches, none like Gmail's box: Quick Filter
  (current folder, instant, toggles for unread/starred/contact/tags/
  attachment), Global Search (Ctrl+K, facets), and Search Messages
  (Ctrl+Shift+F, field rules, can run on the server). Prefs:
  `gloda.show_as_list_by_default` (results as a plain list instead of the
  facet page; default false). Extension: **Expression Search - NG** (by
  opto; version 4.9.58 of 2026-10-18, compatible 140 to 160.*, about 3,400
  users; [add-on API search](https://services.addons.thunderbird.net/api/v4/addons/search/?app=thunderbird&q=expression%20search&sort=users&page_size=5));
  it adds typed expressions such as `from:` `to:` `s:` to the quick filter
  bar. **Licence not checked; its 160.* ceiling means it may already be
  refused by 161.**

### 1.3 Compose

- **The complaint.** Compose is always its own window: no pane in the
  corner, no writing in a tab ([bug 449299](https://bugzilla.mozilla.org/show_bug.cgi?id=449299),
  227 votes, the third most-voted open bug, open since 2008, still NEW).
  Smaller ones: plain-text/HTML switching ([bug 140800](https://bugzilla.mozilla.org/show_bug.cgi?id=140800), 100 votes),
  mangled line breaks (HN April 2026), reply position defaults that look
  dated to a Gmail user.
- **Fixed?** No. The roadmap's "Calendar Dialogs UI/UX" item says it
  "delivers a major part of the compose window refresh"; no date.
- **Today.** Prefs only for the defaults:
  `mail.identity.default.reply_on_top` (0 bottom, **1 top**; default 0),
  `mail.identity.default.sig_bottom` (true = signature below the quote;
  false puts it above, as Gmail does),
  `mailnews.reply_header_type` (2 = "On <date> <author> wrote:", Gmail's
  wording), `mail.compose.default_to_paragraph`,
  `mailnews.sendInBackground` (send without holding the window; marked
  experimental in the source). Thunderbird Conversations adds an inline
  quick reply under the thread, which is the closest thing to Gmail's
  reply-in-place.

### 1.4 Templates and canned text

- Built in: a Templates folder and "Save as Template"; reply-with-template
  is still an open request ([bug 21210](https://bugzilla.mozilla.org/show_bug.cgi?id=21210), 66 votes, 1999).
- Extension: **Quicktext** (MPL-2.0, about 99,700 users, version 6.9.5 of
  2026-10-15, compatible 148 to 160.*). Its own description says it "is
  still a legacy extension and requires updates for each new Thunderbird
  version" and that users "need to use Thunderbird's ESR channel"
  ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/quicktext/)).
  **Not safe to bundle while eumail follows monthly releases.**

### 1.5 Labels against folders

- **The complaint.** Gmail has labels (many per message); Thunderbird shows
  each label as an IMAP folder. A message with three labels is three
  copies locally; you cannot see or edit a message's labels from the
  message. [Bug 800010 "Provide user interface for Gmail labels (X-GM-LABELS)"](https://bugzilla.mozilla.org/show_bug.cgi?id=800010)
  is open since 2012; [bug 1554529](https://bugzilla.mozilla.org/show_bug.cgi?id=1554529)
  (redundant copies of multi-labelled messages) is open since 2019.
- **Fixed?** No, and not on the roadmap.
- **Today.** Copying a message to another folder adds that label on
  Gmail's side (one message, two labels there; two copies here)
  ([Thunderbird and Gmail](https://support.mozilla.org/en-US/kb/thunderbird-and-gmail), summary only).
  Thunderbird's own Tags (keys 1 to 9) are IMAP keywords, not Gmail
  labels; they do not show in Gmail web. Extension: **GMail Labels** (MIT,
  version 0.3 of 2024-08-05, about 1,000 users, compatible "78 to *"):
  shows a message's labels in the header, read-only, worked out from which
  folders hold a copy; no update in over two years and reviewers say it
  does not work with Thunderbird Conversations
  ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/gmail-labels/)).
  **Whether it still works on 160 is not known.**

### 1.6 Gmail/IMAP sync quirks (All Mail, duplicates, archive, delete)

- **All Mail.** Every message is in All Mail and in each label's folder,
  so with All Mail subscribed everything downloads twice, search finds it
  twice, and new-mail alerts can fire twice
  ([bug 573987](https://bugzilla.mozilla.org/show_bug.cgi?id=573987), closed INCOMPLETE).
  Mozilla's own article recommends unsubscribing from All Mail
  (right-click the account, Subscribe). The cost: archived mail (which on
  Gmail means "only in All Mail") is then invisible in Thunderbird.
- **Archive.** On a Gmail account Thunderbird archives to All Mail, which
  is Gmail's meaning of archive (same article). Reports say archiving from
  a label's folder does not remove the Inbox copy ([Connect/support threads](https://support.mozilla.org/en-US/questions/1463711), summary only).
  For non-Gmail accounts the default is yearly archive folders
  (`mail.identity.default.archive_granularity`: 0 single folder, 1 yearly,
  2 monthly; default 1); 0 is the Gmail-like value.
- **Delete.** Deleting from a label's folder in Thunderbird can leave the
  message in All Mail, depending on Gmail's own IMAP settings; people
  expect "gone" and get "archived" or the reverse
  ([bug 1759335](https://bugzilla.mozilla.org/show_bug.cgi?id=1759335),
  [bug 1649789](https://bugzilla.mozilla.org/show_bug.cgi?id=1649789)).
  Pref: `mail.server.default.delete_model` (1 = move to Trash, the
  default). Moving to `[Gmail]/Trash` is the one action that removes every
  label at once.
- **Label changes made in Gmail web** are picked up only when a header is
  fetched ([bug 798667](https://bugzilla.mozilla.org/show_bug.cgi?id=798667)); seen as "missing
  messages in a thread until I re-label".
- **Fixed?** None of this changed in 140 to 153. No pref removes the
  duplication; the choice is which folders to subscribe to. Our own
  extension cannot unsubscribe folders through the public API as far as I
  know (**not verified**).

### 1.7 OAuth sign-in

- **The complaint.** Google sign-in failing in Thunderbird's built-in
  sign-in window: cookies disabled in Thunderbird, stale saved passwords,
  "malformed request" errors, hardware keys not working
  ([support 1376290](https://support.mozilla.org/en-US/questions/1376290), summary only; HN 140 thread on YubiKeys).
- **Fixed?** Largely, recently. 153 moved OAuth sign-in to the person's
  default browser (153 announcement); the roadmap lists "OAuth2
  Enhancements" (PKCE, browser-based sign-in) as shipped, delivery from
  154, September 2026. A browser sign-in uses the browser's passkeys and
  hardware keys.
- **For eumail:** nothing to add on the desktop (Mozilla's build, Mozilla's
  client id). On the phone the open check stands (`docs/EUMAIL.md` §6.1:
  the renamed app id may be refused for Thunderbird's client ids).

### 1.8 Performance on large mailboxes, and reliability

- **The complaint.** Slow UI since the 115 rewrite, improved since
  (a team member in the Connect latency thread: 140.3 "faster than what was
  available in January", [thread](https://connect.mozilla.org/t5/discussions/reduce-thunderbird-ui-latency-improve-responsiveness/m-p/142452), summary only);
  HN April 2026: "consistently poor performance", "grindy disk caching".
  Storage is one mbox file per folder; compaction is blamed for corruption;
  maildir is still unfinished ([bug 845952](https://bugzilla.mozilla.org/show_bug.cgi?id=845952), 49 votes, 2013).
  The most serious recurring item on HN (about six commenters in the 140
  thread): moving mail from IMAP to Local Folders can delete the server
  copy before the local one is safely written
  ([bug 462156](https://bugzilla.mozilla.org/show_bug.cgi?id=462156), open 17 years;
  [bug 742072](https://bugzilla.mozilla.org/show_bug.cgi?id=742072)).
- **Fixed?** Partly (speed). Panorama is the structural fix; no date.
- **Today.** For Gmail the big lever is not syncing All Mail twice (1.6).
  Prefs: `mail.server.default.autosync_max_age_days` (-1 = keep
  everything offline, the default; a number limits how far back bodies are
  kept), `mail.server.default.offline_download` (true). For eumail, whose
  selling point is offline mail, the defaults are already the right ones.

### 1.9 Notifications

- **The complaint.** Alerts for folders nobody cares about, duplicates
  through All Mail, no "only important mail" rule
  ([bug 11040](https://bugzilla.mozilla.org/show_bug.cgi?id=11040), 104 votes, 1999).
- **Fixed?** Improved: 140 made alerts native OS notifications with
  actions; 153 added mark read / delete / spam from the notification (153
  announcement; roadmap "Native OS Notifications", shipped July 2025).
- **Today.** `mail.server.default.check_all_folders_for_new` is false by
  default, which is right for Gmail (Inbox only). No per-importance rule.

### 1.10 Density and looks

- **The complaint.** Two opposite camps. Long-time users: too much
  whitespace since 115, layout "reshuffled" by updates (HN April 2026).
  Newcomers: dated, cluttered, too many panes and menus. Settings are hard
  to find (the roadmap has "Settings Interface Improvements" active, first
  refresh aimed at end of 2026).
- **Today (all prefs, all verified in source).** `mail.uidensity` (0
  compact, 1 normal, 2 touch); `mail.threadpane.listview` (cards or table;
  the source comment does not give the numbers, 0 = cards as I remember
  it, **check**); `mail.threadpane.cardsview.rowcount` (2 or 3 lines per
  card); `mail.pane_config.dynamic` (pane arrangement; default 2, the
  vertical three-column layout; 0 is classic, list above message, which is
  nearer Gmail's default); `mail.tabs.autoHide`;
  `mail.openMessageBehavior` (what Enter/double-click does: window, tab…).
  CSS in userChrome can go further (our layer currently touches colour
  tokens only).

### 1.11 Setup

- **The complaint.** Adding an account hung or confused ("endless
  animation" in 140, HN); calendars and address books needed separate
  setup.
- **Fixed?** Yes, mostly. The Account Hub was finished and made the
  first-run flow in March 2026 and reworked again for 153: one flow that
  also finds and adds the account's calendars and address books (roadmap;
  153 announcement).

### 1.12 Calendar and contacts sync

- CalDAV and CardDAV are built in since 102; Google calendars are found
  from the Gmail address, and 153's Account Hub offers them during setup.
  Older reports: Google contacts needing a hand-typed CardDAV address,
  new contacts landing in Google's "Other contacts"
  ([support threads](https://support.mozilla.org/en-US/questions/1392981), summary only; they predate 153).
  Extensions people used before (TbSync, Provider for Google Calendar,
  CardBook) are no longer needed for the plain case. **Google Tasks** are
  not covered by CalDAV; I did not verify the state of any extension for
  them.
- Settings sync between machines is a standing request
  ([bug 446444](https://bugzilla.mozilla.org/show_bug.cgi?id=446444), 52 votes; about four commenters in the HN 140 thread).

### 1.13 Keyboard shortcuts

- **The complaint.** Single keys act at once and cannot be turned off or
  changed: [bug 615957 "disable single-key shortcuts"](https://bugzilla.mozilla.org/show_bug.cgi?id=615957)
  (35 votes, open since 2010, now ASSIGNED and touched 2026-11-20, so
  work may be under way). Reports of mail archived or junked by a stray
  key. No shortcut editor.
- **For a Gmail user this is a trap, not just a gap.** Thunderbird's
  single keys overlap Gmail's with different meanings. From Thunderbird's
  shortcut article ([link](https://support.mozilla.org/en-US/kb/keyboard-shortcuts-thunderbird);
  the page would not load, so apart from A and J, which other sources
  confirm, this row is from memory and **must be checked in the app**):

  | Key | In Gmail | In Thunderbird |
  |---|---|---|
  | j | next (older) conversation | **mark as junk** |
  | k | previous conversation | ignore (mute) thread |
  | a | reply all | **archive** |
  | r | reply | mark thread as read |
  | c | compose | mark as read by date (a dialog) |
  | e | archive | nothing |
  | # | delete | nothing |
  | s | star | star (same) |
  | f | forward | next message |
  | x | select | nothing |
  | / | search | (quick filter is Ctrl+Shift+K, global search Ctrl+K) |

- **Today.** Extension **tbkeys-lite**: MPL-2.0, version 2.4.4 of
  2026-08-31, compatible 128 to 162.*, about 6,300 users, rating 4.6
  ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/tbkeys-lite/)).
  Its default bindings are already modelled on Gmail's: c compose, r
  reply, a reply all, f forward, # delete, u refresh/close message, j
  next, k previous, o open, x archive; it has an "unset singles" action
  for Thunderbird's own single keys
  ([README](https://github.com/wshanks/tbkeys)). It works through an
  Experiment (privileged code), because the ordinary extension
  `commands` API does not allow keys without a modifier. Its settings are
  a JSON object in the add-on's own storage; the README describes no way
  to preset them from a policy.

### 1.14 Snooze, send later, undo send

- **Snooze.** Not built in; asked for repeatedly
  ([support 1265927](https://support.mozilla.org/questions/1265927),
  [Connect "flag reminder of emails"](https://connect.mozilla.org/t5/ideas/flag-reminder-of-emails/idc-p/29970), summary only).
  Extensions exist but all are small: **RemindMe** (MIT, 2.30 of
  2026-01-05, about 400 users, rating 3.6; moves the mail to a folder and
  back at the chosen time; a reviewer on 143 reported it stopped working
  after a permissions update)
  ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/remindme/));
  "Snooze – Remind Me Later" (1.2.4 of 2026-11-17, about 110 users),
  "SnoozeFlow" (about 100 users), "Snooze Ninja" (paid). mailmindr, the old
  answer, is dead. None is established enough to bundle. Gmail's own
  snoozed state is not visible over IMAP (a snoozed mail simply leaves the
  Inbox folder; **from memory, not verified**).
- **Send later and undo send.** Built in is only "Send Later" = park in
  the Outbox until you say "send unsent". Extension **Send Later**:
  MPL-2.0, version 10.8.0 of 2026-11-22, compatible 133 to 162.*, about
  121,800 users, rating 4.7; the most-used extension in this document and
  actively kept up
  ([add-on API](https://services.addons.thunderbird.net/api/v4/addons/addon/send-later-3/)).
  Its setting **"Send" delays messages by N minutes** is, in its guide's
  words, the "cancel sending a message for a short period" other providers
  offer, i.e. undo send; scheduled mail waits in Drafts and can be edited
  or cancelled ([guide](https://extended-thunder.github.io/send-later/)).
  Limits: Thunderbird must be running at the send time (Gmail's scheduled
  send is on the server), and the delay is whole minutes, not Gmail's 5 to
  30 seconds.

### 1.15 Filters

- Thunderbird's filters run in the client, only while it runs. Requests
  that never landed: regular expressions ([bug 19442](https://bugzilla.mozilla.org/show_bug.cgi?id=19442), 113 votes),
  filters shared across accounts ([bug 34973](https://bugzilla.mozilla.org/show_bug.cgi?id=34973), 65),
  import/export ([bug 166842](https://bugzilla.mozilla.org/show_bug.cgi?id=166842), 45),
  Sieve ([bug 79525](https://bugzilla.mozilla.org/show_bug.cgi?id=79525), 47).
- For a Gmail account the Gmail filters keep running on the server and
  their results arrive as folders. Nothing needs to be rebuilt in
  Thunderbird; the gap is only that they are edited in Gmail web.

### 1.16 Spam

- Thunderbird has its own trainable junk filter (the J key). On Gmail,
  Google's filter has already acted and the Spam label arrives as a
  folder; two filters cause confusion more than they help. Thunderbird's
  per-account junk setting can be switched off for Gmail accounts; I did
  not find a current source recommending either way.

### 1.17 Also raised often

- Extensions breaking on updates and layout changes between versions (HN,
  both threads). This is the main risk of leaning on extensions.
- Donation prompts (HN April 2026). `eumail.cfg` leaves these on purpose.

---

## 2. Thunderbird for Android: the recurring complaints

Counts are thumbs-up on open issues in
[thunderbird/thunderbird-android](https://github.com/thunderbird/thunderbird-android/issues)
(GitHub API, 2026-11-23). The [Android roadmap](https://roadmaps.thunderbird.net/en-US/android)
was updated 2026-10-22.

| Complaint | Evidence | State | What eumail's layer can do |
|---|---|---|---|
| **Notifications and push are unreliable**; setting up push is too hard | The team's own reports call it the cause of low store ratings ([July 2026 report](https://blog.thunderbird.net/2026/07/mobile-progress-report-july-2026/)); issues #9326, #10098, #10713 | Roadmap: **Active**, split out as its own item. Push (IMAP IDLE) on by default for new accounts from about August 2026 (said in the July report; **not confirmed shipped**) | Nothing safe. This is sync/notification code we may not patch. Take upstream releases promptly. |
| **No Gmail labels / tags** | [#769](https://github.com/thunderbird/thunderbird-android/issues/769) (114, open since 2015), #752 | Not on the roadmap (maintainer, July 2025); a community design was posted October 2026 | Nothing. Labels show as folders, as on the desktop. |
| **Threads stop at the folder; own replies missing** | [#735 "Threaded view across folders"](https://github.com/thunderbird/thunderbird-android/issues/735) (54, 2015); #6197 "Conversation View" (18) | "Message List Improvements" planned **for 2027** | Nothing small. |
| **Plain-text compose only** (no bold, no inline pictures) | [#1745](https://github.com/thunderbird/thunderbird-android/issues/1745) (33, 2016); Connect idea "Add HTML support/text styling" | HTML *signatures* shipped September 2026; a rich editor is being built for iOS, Android unanswered (July report) | Nothing. |
| **No send later / undo send** | #688 (19, 2015) | Not planned | Nothing small. (Delete has a confirmation instead of an undo: #624, 23.) |
| **No snooze** | [Connect idea](https://connect.mozilla.org/t5/ideas/add-the-ability-to-snooze-emails-on-thunderbird-android/idi-p/73169), summary only | Not planned | Large work. |
| **No calendar; invitations are attachments** | #930 (40, 2015) | "Calendar Exploration" active | Nothing; the system's calendar app opens the `.ics` (never forced, §5). |
| **Search is weak** | HN 140 thread | Not on the roadmap by name | Nothing. |
| **Account switcher got slower in 12.0** | #9568 (36, 79 comments) | Open | Nothing small. |
| **Telemetry choice not offered at first run** | #8199 (122) | Open | Already planned: off by default (M1). |
| No templates; no S/MIME (#1003, 84); no folder create/rename (#1389, 34) | issues; July report comments | Open | Nothing. |
| Message view (zoom, images, attachments) behind competitors | Roadmap | Phase 1 shipped June 2026; phase 2 planned 2027 | Comes with releases. |

**What this means.** On the phone the app a Gmail person is leaving has
conversations, labels, snooze, undo send, schedule send and rich compose,
and Thunderbird for Android has none of them; the layer's rules allow
defaults and colours only. The honest position: the phone eumail is a
dependable second screen for the desktop eumail (and the door to
eumessages), not yet a like-for-like replacement for the Gmail app. The
defaults already listed in `docs/EUMAIL.md` §6.2/§6.3 (threaded on, swipe
right = archive, swipe left = delete, two preview lines, hide unused
folders) are the cheap wins and match Gmail's phone habits. **Check on the
first build** that archive on a Gmail account goes to All Mail without the
person choosing an archive folder (I believe upstream detects the special
folders; not verified).

---

## 3. One to one: Gmail web against Thunderbird desktop

"Cheapest close" names the mechanism on the **desktop** layer: **pref**
(`eumail.cfg`), **css**, **bundle** (someone's extension installed by
`policies.json`), **ours** (code in our MailExtension), **none/large**.
Cost: S = hours, M = days, L = weeks or more.

| # | Gmail web habit | Thunderbird today | Verdict | Cheapest close | Cost |
|---|---|---|---|---|---|
| 1 | Conversation view: one row per conversation | Threaded list, one expandable row per thread, default on | Same in the list, per folder only | pref defaults already right; keep `mailnews.default_view_flags`=1 | none |
| 2 | Own replies inline in the conversation | Not shown (they are in Sent) | **Missing** | (a) pref `fcc_reply_follows_parent` if the Gmail test passes; (b) bundle Thunderbird Conversations (MPL-2.0) | S to test / M |
| 3 | Messages stacked, expand in place, reply box under the thread | One message at a time in the reading pane; reply opens a window | **Differs** | bundle Thunderbird Conversations; native version is planned upstream with no date | M, with upkeep risk |
| 4 | Labels as the left list | Labels appear as folders | Same to look at | none needed | none |
| 5 | Several labels on one message, shown on the message, add/remove | Copies in several folders; not shown on the message; "copy to folder" adds a label | **Differs** | bundle GMail Labels (MIT) for read-only display, if it still works; real label editing needs IMAP access the extension API does not give | M (unsure) / L |
| 6 | Archive (e) = leave the inbox, keep in All Mail | Archive (A) goes to All Mail on Gmail accounts | Same, different key | key map (row 20); for other accounts pref `archive_granularity`=0 | S |
| 7 | Delete (#) = to Trash, everywhere | Delete = to Trash folder; result on Gmail depends on Gmail's IMAP settings | Mostly same | none in the layer; a first-run note | S (words) |
| 8 | Stars | Star, synced both ways (IMAP flag); a Starred folder | Same | none | none |
| 9 | Importance markers, Priority Inbox | `[Gmail]/Important` arrives as a folder; no marker on messages, no learning | **Differs** | none | none |
| 10 | Categories / tabs (Primary, Promotions, Social…) | Not exposed over IMAP: everything sits in one Inbox (from memory, **verify**) | **Missing**, and a shock on day one | no layer fix. Workaround on Gmail's side: filters that label by `category:` and skip the inbox, which then arrive as folders | S (words), person does it |
| 11 | Search box with operators (`from:`, `has:attachment`, `older_than:`) | Quick Filter (folder), Global Search (facets), Search Messages (rules); no operators | **Differs** | bundle Expression Search - NG (licence to check, ceiling 160.*), or ours: a small box that turns a few operators into `messages.query` | M / M |
| 12 | Search is instant and complete | Local index, slower, at times incomplete; works offline | Worse online, better offline | none until Panorama | none |
| 13 | Snooze | None | **Missing** | ours: move to a "Snoozed" folder and back with `messages.move` + `alarms` (what RemindMe does, MIT); only fires while eumail runs, and the Snoozed folder shows in Gmail as a label | M |
| 14 | Undo send (5 to 30 s) | None | **Missing** | bundle Send Later (MPL-2.0), "Send delays messages by 1 minute" | M (needs its setting preset, see 5.2) |
| 15 | Schedule send | Outbox only | **Missing** | bundle Send Later; eumail must be running at the time | same as 14 |
| 16 | Compose in a corner pane, several drafts open, minimise | Separate window per draft; several at once works | **Differs** | none (bug 449299, 2008). Conversations' quick reply covers replies only | none |
| 17 | Templates ("canned responses") | Templates folder, Save as Template | Differs (clumsier) | none now; Quicktext is ESR-only | none |
| 18 | Smart Compose / Smart Reply / "Help me write" | None (Thunderbird's AI work is in the paid "Pro" services) | **Missing** | none | none |
| 19 | Spelling as you type | Yes, dictionaries per language | Same | none | none |
| 20 | Keys j k e # r a c / s x u g-i | Different single keys, some destructive under Gmail's letters (1.13) | **Differs, hazardous** | bundle tbkeys-lite (MPL-2.0; Gmail-like defaults, minus e/s/x differences) or carry its Experiment in our own extension with Gmail's exact map | M |
| 21 | Several send-as addresses, a signature each | Identities per account, each with its own signature, reply-to, Sent folder; picks the identity the mail was sent to | Same or better | none; Gmail's signatures are not imported | none |
| 22 | Filters | Client-side filters; Gmail's own keep running on the server | Same result for Gmail accounts | none; a link to Gmail's filter page at most | none |
| 23 | Vacation responder | None for Gmail (it is a Gmail-side setting) | **Missing** in the app | none; set in Gmail web, keeps working | none |
| 24 | Contacts autocomplete | Autocomplete from address books; collects addresses you write to; Google contacts through CardDAV (offered at setup since 153) | Same once the address book is added | none | none |
| 25 | Attachment previews (inline images, PDF viewer) | Images inline; PDFs open in the built-in viewer tab; others open with the system's app | Mostly same | none (never force a family app) | none |
| 26 | Drive links for big files; "Save to Drive" | FileLink offers upload-and-link for big attachments through provider extensions; no Google Drive provider built in | **Differs** | none; a Drive link in a received mail opens in the browser as any link | none |
| 27 | Calendar invitations: Yes / Maybe / No in the mail | Built-in calendar shows an accept/decline bar; writes to the Google calendar if it is set up | Same once the calendar is added | none beyond making sure setup adds the calendar (153 does) | none |
| 28 | Mute a conversation | "Ignore thread" (K); local only, Gmail does not learn it | Differs | none | none |
| 29 | Confidential mode | Received: a link that opens in the browser. Sending: not possible | **Missing** (Google-only feature) | none | none |
| 30 | Offline | Full copy of the mail, search and compose offline, send on reconnect | **Better** | defaults already right (`offline_download`, `autosync_max_age_days`=-1) | none |
| 31 | Density: Default / Comfortable / Compact | Density (compact/normal/touch), cards or table, 2 or 3 lines per card | Same or better | pref `mail.uidensity`, `mail.threadpane.listview`, `mail.threadpane.cardsview.rowcount` | S |
| 32 | Left list hides unused labels ("More"), per-label show/hide | Folder pane modes: All, Unified, Unread, Favourites, Recent; Subscribe hides a folder entirely. Gmail's own per-label "Show in IMAP" also applies | Differs | no pref found for the starting mode (**not verified**); Gmail-side "Show in IMAP" does the rest | S if a pref exists |
| 33 | Reading pane off by default: click opens the mail full-width, back returns to the list | Three panes by default; Enter/double-click opens a tab | Differs | pref `mail.pane_config.dynamic` (0 or 1 = wider list), `mail.openMessageBehavior` | S |
| 34 | Newest reply at the bottom, write above the quote, quote hidden behind "…" | Reply below the quote by default; quote always shown | Differs | pref `reply_on_top`=1, `sig_bottom`=false, `reply_header_type`=2 | S |
| 35 | Sign-in with Google, passkeys | Browser sign-in since 153/154 | Same | none | none |
| 36 | Unread count in the tab title; desktop notifications | Tray/taskbar count; native notifications with actions | Same or better | none | none |
| 37 | Report spam / not spam | Junk key trains a local filter; moving to `[Gmail]/Spam` is what tells Google | Differs | none found | none |
| 38 | "Unsubscribe" link at the top | **Not checked** whether current Thunderbird shows List-Unsubscribe | unknown | check in the app | n/a |
| 39 | Tasks / Keep / Chat side panel | Calendar and tasks tabs (Google Tasks not through CalDAV) | Differs | none | none |

---

## 4. Top 15 changes that would most ease a Gmail-web person into eumail

Ranked by how much day-one friction each removes against its cost and
risk. "Mechanism" is the desktop unless marked phone. S/M/L as above.

1. **Remove the key traps: Gmail's keys work, and no Gmail key destroys
   anything.** Mechanism: tbkeys-lite bundled by policy (MPL-2.0,
   maintained, 128 to 162.*), or its Experiment carried in our own
   extension with Gmail's exact map (j/k move, e archive, # delete, r/a/f
   reply/all/forward, c compose, s star, / search) and Thunderbird's
   clashing singles unset. Cost M. Risk: an Experiment can break on a
   monthly release; without it, "j" junks mail.
2. **Reply the Gmail way by default.** `mail.identity.default.reply_on_top`
   = 1, `mail.identity.default.sig_bottom` = false,
   `mailnews.reply_header_type` = 2. Three `defaultPref` lines. Cost S.
3. **Own replies in the thread.** First test
   `mail.identity.default.fcc_reply_follows_parent` = true on a Gmail
   account (does it file a copy; does Gmail show one message with the
   Inbox label, not two). If it passes: one pref, cost S, and the native
   threaded list reads like a Gmail conversation. If not, this folds
   into 6.
4. **Undo send and schedule send.** Bundle Send Later (MPL-2.0, about
   122,000 users, updated yesterday) with "Send delays messages by 1
   minute" preset. Cost M (the preset is the open part, 5.2).
5. **A Gmail-shaped window at first start.** Prefs: `mail.uidensity`,
   `mail.threadpane.listview` / `cardsview.rowcount` (two-line cards read
   like Gmail's rows), `mail.pane_config.dynamic`, newest first (already
   the default), threads on (already). Cost S; needs Jim's eye since it
   is visible.
6. **A real conversation view.** Bundle Thunderbird Conversations
   (MPL-2.0, about 24,000 users, 3.8 stars). It is the single biggest
   "this feels like Gmail" change and the riskiest: it replaces the
   reading pane and has broken on monthly releases. Cost M now, upkeep
   after. Decide together with 15. Upstream's native view has no date.
7. **Sort out All Mail at setup, once, for Gmail accounts.** Either leave
   All Mail unsubscribed (no duplicates, half the download, single
   notifications; archived mail found by server search) or keep only All
   Mail + Inbox. Mechanism: no pref; a first-run page from our extension
   that explains it in two sentences and opens Subscribe, unless the
   extension API turns out to allow unsubscribing (not verified). Cost
   S to M.
8. **A first-run page "coming from Gmail".** One page from our extension,
   shown once: labels are the folders on the left; copying to a folder
   adds a label; archive and delete mean what they meant; categories do
   not come over IMAP and how to get them back as labels with three Gmail
   filters; vacation reply and filters stay in Gmail web; what works
   offline. Cost S. It turns the "missing" rows of section 3 that nothing
   can fix (10, 22, 23, 29) into known facts instead of surprises.
9. **Archive into one folder for non-Gmail accounts.**
   `mail.identity.default.archive_granularity` = 0. Cost S.
10. **Snooze.** In our own extension: Snooze on the message menu and
    toolbar, a "Snoozed" folder, back to the Inbox as unread at the time
    (public API: `messages.move`, `alarms`). Cost M. Limits to state: it
    returns only while eumail is running, and the folder appears in Gmail
    as a label "Snoozed".
11. **Search with Gmail's words.** Ours: accept `from:`, `to:`,
    `subject:`, `has:attachment`, `is:unread`, `is:starred`, `label:`,
    `before:`/`after:` in one box and run `messages.query`; or bundle
    Expression Search - NG after checking its licence and that it runs on
    161+. Cost M.
12. **Labels shown on the message.** Bundle GMail Labels (MIT) if it still
    works on 160, else the same idea in our extension (which folders hold
    this Message-ID). Read-only. Cost M. Lower rank because folders
    already carry most of the meaning.
13. **Calendar and contacts present from the start.** Nothing to build:
    153's Account Hub adds the Google calendar and address book during
    setup. Verify on a real Gmail account that invitations then show the
    accept bar and autocomplete finds Google contacts; if a step is
    missed, add it to the first-run page. Cost S (a check).
14. **Phone: the Gmail-app defaults.** Already in `docs/EUMAIL.md` M1:
    threaded on, swipe right archive / left delete, two preview lines,
    hide never-opened folders, telemetry off. One-line defaults in
    `apply.py`. Cost S each. The larger phone gaps (labels, cross-folder
    threads, rich compose, snooze, undo send) are upstream's and are
    dated 2027 or undated.
15. **Choose the release channel on purpose.** eumail follows monthly
    releases. Items 1, 4, 6, 11, 12 depend on extensions that track
    Thunderbird's internals; on the ESR (153) they break once a year, on
    monthly they can break any month, and Quicktext (templates) only
    supports the ESR. Pinning the desktop engine to the ESR channel is one
    line in `install.sh` plus the updater's channel. Cost S; a decision
    for Jim, since it trades newest features (for example the 154
    sign-in work) for stability. It should be settled before 6.

What is deliberately not on the list: compose in a corner pane (not
possible without changing Thunderbird; bug 449299), categories, smart
compose, confidential mode, vacation responder (Google-side features with
no IMAP surface).

---

## 5. Notes on mechanisms

### 5.1 Licences of the extensions named

| Extension | Licence | Version, date | Compatible | Daily users | Bundle? |
|---|---|---|---|---|---|
| Send Later | MPL-2.0 | 10.8.0, 2026-11-22 | 133 to 162.* | ~121,800 | Yes |
| tbkeys-lite | MPL-2.0 | 2.4.4, 2026-08-31 | 128 to 162.* | ~6,300 | Yes |
| Thunderbird Conversations | MPL-2.0 | 4.3.18, 2026-10-31 | 140 to 162.0a1 | ~23,900 | With care (breaks on releases) |
| Quicktext | MPL-2.0 | 6.9.5, 2026-10-15 | 148 to 160.* | ~99,700 | No while on monthly (ESR-only by its author's word) |
| Expression Search - NG | not checked | 4.9.58, 2026-10-18 | 140 to 160.* | ~3,400 | Check licence and 161+ |
| GMail Labels | MIT | 0.3, 2024-08-05 | 78 to * | ~1,000 | Only after testing on 160 |
| RemindMe | MIT | 2.30, 2026-01-05 | 140 to * | ~400 | No; use as a model |

All figures from the add-on site's API on 2026-11-23. Installing by
policy from the add-on site's own download address means we redistribute
nothing (as the engine itself is fetched from Mozilla). MPL-2.0 and MIT
both also allow shipping a copy or a modified copy, with the source of
changed MPL files made available.

### 5.2 Presetting an extension's settings

`policies.json` can pass settings to an extension under
`3rdparty` › `Extensions` › `<extension id>`, which the extension reads
as managed storage ([Thunderbird policy templates](https://thunderbird.github.io/policy-templates/templates/esr128)).
This only works if the extension reads managed storage. **I did not
confirm that Send Later, tbkeys-lite or Conversations do.** If one does
not, the choices are: accept its defaults (tbkeys-lite's are already
Gmail-like; Send Later's delay is off by default), or ship our own build
with different defaults (allowed by MPL-2.0; then we own its updates).

### 5.3 Side effect already noted in `eumail/CLAUDE.md`

Any policy makes Settings say "managed by your organization". Bundling
more extensions by policy does not make that worse, but it is the same
open question for Jim.

---

## 6. Could not verify

- Mozilla Connect kudos counts and idea statuses (pages refused). The
  threads are cited from search summaries only.
- r/Thunderbird: nothing read; not cited.
- Thunderbird's keyboard-shortcut article would not load. The single-key
  table in 1.13 is from memory except A (archive) and J (junk).
- `mail.threadpane.listview`: which number is cards and which is table.
- `fcc_reply_follows_parent` on a Gmail account (does Thunderbird file a
  copy at all there; does Gmail merge it).
- That Gmail categories and Gmail's snoozed state are invisible over IMAP
  (from memory).
- A pref for the folder pane's starting mode (Unified / Favourites).
- Whether the MailExtension API can subscribe/unsubscribe IMAP folders or
  create saved-search folders.
- Whether any of the extensions read managed storage (5.2).
- Expression Search - NG's licence; whether it and Quicktext (both capped
  at 160.*) install on 161+.
- GMail Labels on Thunderbird 160 (last release August 2024).
- Whether current Thunderbird shows a List-Unsubscribe control.
- Google Tasks support through any current extension.
- Phone: that archive on Gmail goes to All Mail unprompted; that
  push-on-by-default shipped; Play Store rating figures (none found).
- The Android Authority article "I ditched Gmail for Thunderbird"
  (October 2026) could not be opened; only its headline claim is known.
- Both Hacker News threads were read to about the halfway point (page
  size limit); counts of commenters per theme are from that half.
- Current behaviour of delete on Gmail accounts across Gmail's IMAP
  settings (sources are old bug threads; Google has changed its IMAP
  settings pages since).
