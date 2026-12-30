# eumessages — beyond notifications

2026-11-20. Jim: *"eumessages deserves more than its got … more
integration with things that are possible than just a notif reader and
interacter"*; *"of course a messaging app needs internet"*; *"definitely
eumessages can get sms permission. not forced of course and usable
without"*; *"signal license fine, go ahead with signal too"*; and on mail:
*"consider … a separate eumail and leave eumessages for socials and text,
with option to link them and show eumail in eumessages"* — then *"in
settings can decide like also show my email here or emails from which
inbox, you can use it as single all comms place, split them but in same
app, or separate apps"*.

eumessages stays first a notification inbox (every app, nothing to set
up). On top of that it now **carries some conversations itself** where
that can be done properly and officially. Nothing here is forced: each is
offered in Settings, and eumessages is fully usable without any of it.

**Messages, not mail (2026-11-22).** Jim: *"eumessages maybe should
focus on messages not email, turn off email stuff by default and stick to
messages, eumail for email, but have in settings that can turn on both
standalone eumessages and even better via integration with eumail."* Out
of the box eumessages shows chats and texts only; mail is two switches in
Settings › Mail, both off (§2).

## 1. Where each kind comes from

| Kind | Route | State |
|---|---|---|
| Any app's messages | notifications (the listener, as before) | built |
| **Mail** | **off unless switched on** (§2): mail apps' notifications, and/or **eumail** (Thunderbird + layer, its own app: docs/EUMAIL.md) read over the family seam | built (M0 seam; eumail itself never built) |
| **Text messages** | eumessages as the phone's **SMS app** (Android's SMS role, offered) | **SMS1 built** |
| **Signal** | eumessages as a **linked Signal device** (libsignal) | **S1 built, never run against Signal** |
| Telegram | TDLib (official) | plan, needs Jim (§T) |
| Matrix | matrix-rust-sdk | plan (§M) |
| WhatsApp | notifications; **the person's own nightly backup, read with their 64-digit key** (opt-in, §WB); **its own web page inside eumessages** (opt-in, §W): sends, and since 2026-12-17 is read for the chat opened (own messages, pictures, reactions, ticks) | notifications built; **backup WB1 built, never run against a real backup**; **Web page built 2026-12-16 (reading 2026-12-17), not yet linked to a real account** |

## 2. Mail in eumessages (built; off by default since 2026-11-22)

Out of the box: no mail rows, no Email tab, no "Email" chip in New, no
mail app among the app chips or Settings › Apps, and eumail is not asked
anything. Nothing on the main surface mentions mail.

Settings › **Mail** has the two ways, each one switch that is the whole
consent (no second confirmation, no other switch elsewhere):
- **Show mail here by itself** — eumessages' own handling: what mail apps
  (desktop: mail programs, a mail site in a browser) announce is taken
  from their notifications and listed. Off: none is recorded, and what
  was recorded earlier stays in the store, hidden from every list and
  count. (`Store.showEmails` on the phone, `Store.mailAlone` on the
  desktop, pref `mailAlone`.)
- **Show mail from eumail** — eumail's inboxes over the family seam (the
  desktop: its family door), read when a screen shows them, **never
  copied** (`MailView.kt`, `Eumail.kt`, `DeskEumail.kt`; pref
  `mailFromEumail` on both). Offered only with eumail installed; without
  it the row is ghosted and says "eumail is not on this phone/computer",
  nothing more. Mail rows open, answer and write in eumail (eu:// links).
  eumail's own notifications are never taken in.

Once either is on (`MailView.inForce`):
- **How mail shows here** — *Two sides* (Messages | Email tabs, the
  default) or *One place* (chats and mail in one inbox, newest first,
  pinned on top). The old third choice "Mail stays in eumail" is what the
  switches being off now means; a stored one reads as the default.
- **Which inboxes** (eumail on) — eumail's accounts' folders; default
  every account's Inbox.

**Both on: no mail twice** (`MailView.withoutDoubles`; Jim, 2026-11-22
evening: duplicates are not wanted). The rule, in full:
- A conversation taken from a mail app's notifications is left out of the
  list (and of the unread count) when eumail's list has a thread **from
  the same sender** (by address when both give one, else by name). The
  mail is in eumail's row, which opens, answers and marks read.
- A second way to the same mail: the thread's subject (8 letters or more)
  stands in the notification's words. That catches a sender the phone's
  contacts name differently, and another writer in the same thread.
- **No clock in it.** The first version asked that eumail's thread be no
  more than two hours older than the notification; a mail app that fetched
  later than that (a laptop asleep overnight announces the night's mail in
  the morning) then showed the mail twice. A notification's time says when
  the mail app fetched, not when the mail was sent, so no number of hours
  is right.
- What keeps a row: the notification says which account the mail came to
  (many mail apps write the account's address under it; kept as the
  conversation's `context`) and eumail shows no such account
  (`MailView.heldAddresses`: the accounts of the chosen inboxes). eumail
  cannot have that mail, so it stays where it can be read. And of course a
  sender eumail lists nothing from stays.
- Known limit: where the notification names no account (the desktop's
  never do; the phone's when the mail app does not write one), a mail to
  an account eumail does not hold is hidden while eumail lists another
  thread from that same sender. Nothing is deleted; switching eumail's
  side off lists the conversation again.

**Stop showing mail here** (Jim, 2026-11-22: "a way to say unlink email
quickly easily, to undo"). One item where the mail is: in the gear on the
Email side (or in the one place), in a mail conversation's menu (More…),
and for eumail's rows in their menu (desktop: right click or ⋮; phone:
long press, then ⋮). It turns both switches off at once; the chip says
"Mail off here · Settings › Mail" with **Undo**, which puts back exactly
the switches that were on. Nothing stored is deleted and nothing changes
in eumail or the mail apps (`Eumail.stopShowing`, `DeskEumail.stopShowing`,
`MailView.STOP_TITLE`).

**Who had mail before** (nothing stored is deleted either way):
- phone, by itself: unchanged from 2026-11-20 — an install that already
  held mail taken from notifications when the switch was first read keeps
  it on; everyone else off. Reviewed 2026-11-22 against Jim's "turn it
  off" (said of the desktop): holding mail was never the same as choosing
  it, but a phone's working list is not emptied silently. So it stays on,
  and **whoever's mail was showing when the update first looked is told
  once**: the first time they open the Email side (or the one place), one
  quiet line "Mail is still shown here, as it was before." with **Stop
  showing mail here** beside it. Not a dialog; gone when they leave the
  side, never shown again (pref `mailKeptHint`: 0 not due, 1 due, 2 said;
  judged once in `Eumail.noteKept`, so someone who switches mail on later
  in Settings is never told).
- eumail's side (phone and desktop): kept on only for a person who had
  picked how it shows (anything but "Mail stays in eumail") with eumail
  installed, or picked which inboxes (`MailView.hadEumailOnPurpose`, read
  once and written down). Before, it showed by itself as soon as eumail
  was installed; whoever never touched it gets the new default.
- desktop, by itself: there was no switch before (mail programs'
  notifications were simply in the list), so the code cannot tell a
  deliberate set-up from the old default and starts **off** — except
  where the person had said in Settings › Browsers that a browser's
  notifications are a mail site's, which was setting mail up. What the
  desktop recorded before stays in its store and shows again when the
  switch is turned on. Jim, 2026-11-22: "turn it off" — so it stays
  off; nothing else switches it on (the getter's one-time rule above, the
  Settings switch and the Undo of "Stop showing mail here" are the only
  writers of `mailAlone`; the phone link
  and the bus both ask it before taking mail in).

**The phone widget** names a side ("unread in Messages") only while mail
has a tab of its own; with mail off, or in one place, it says the plain
"unread conversations" (`widgetSide`).

Rooms: eumessages has no room switch of its own for mail; what a room
holds in eumeter's bell is the bell's (euhome / eumeter, `NotifBell`) and
is not changed by this.

Search is shared: a search on either side finds conversations of both
kinds that eumessages holds, plus eumail's threads ("In eumail").

**A mail's date is only believed when it could be true** (2026-11-23;
`shared/MailTime.kt`, `MailTimeTest`). The date a mail carries is whatever
its sender wrote (nothing, 1970, the nineties, next century), and a list in
date order that trusts it lets such a mail stand first. One rule for
eumail's threads and for what is taken from notifications, on both apps:
the sent date stands when it is after 1990, not ahead of now and, where
the time the mail ARRIVED is known, within a year before that; otherwise
the arrival time stands in (eumail's seam gives it as `received`: the
server's date; a notification's is when it was posted); with neither, the
row is undated: it shows no date and stands after every dated row,
newest first or oldest first. A conversation whose stored last time is
ahead of now (kept from before the rule) no longer stands first either.
The desktop's eumail door does not give `received` yet (Thunderbird's
message list has only the carried date), so there an impossible date makes
the row undated.

## 3. One inbox, no duplicates: the dedupe rule

**Once eumessages carries an app's conversations itself, that app's
notifications are no longer taken in** (`OwnRoutes.supersedes`):
- while eumessages holds the SMS role: the former SMS app's notifications
  (it gets no texts then anyway);
- while a Signal account is linked, Signal's notifications only stand in
  for the link where it does not get there (§S, "The link is the record");
- always: eumail's notifications.

**Several alike in one posting are several messages (2026-12-17).** The
same conversation, time, sender and words is the same message, except that
the n-th of its like within one posting is a message of its own when fewer
than n+1 are held (photos sent together in one second: `shared/Landing.kt`).
A message WhatsApp's own page wrote down first is matched by `WaPage` (§W).

Conversations already taken from notifications before stay as they were
(nothing recorded is discarded). Client conversations are keyed by the
service's own ids (`sms:<last nine digits>`, `aci:<uuid>`, `grp:<group id>`),
so they never collide with notification-keyed ones. A Signal chat known
from notifications before linking stays beside the linked one. The two are
never joined: a notification does not say whose account it is about, and a
guess can be wrong (two rows for one person are bearable, a wrong person is not).

**Read state.** For conversations eumessages carries itself, reading here
IS reading: SMS writes read/seen into the phone's message store; Signal
sends a read receipt (when the account sends them) and a read sync to the
person's other devices; reads on other devices mark it read here. For
notification-sourced chats the old rule stands (reading here tells nobody
unless "mark read there").

**One path for read (2026-11-20, `Reading.kt`).** Opening a thread, the
row's menu, the selection bar, Mark all read, eumessages' own notification
and the computer link all go through `Reading.markRead`: texts → the
phone's message store (only as the SMS app; Mark unread puts the newest
text back to unread there too); Signal one-to-one → read receipt (if the
account sends them, in a group to each writer) + read sync; a
notification-sourced chat → here, and the app's own "mark as read" button
when "Reading here marks it read there" is on (or the press means the app,
as eumessages' own notification's Mark read); eumail's threads → not
marked (eumail's seam is read-only; Mark all read says so). The desktop
marks read there, closes its notifications and tells the phone, which uses
the same path.

**Several at once (2026-11-20).** A long press on a row of the list
picks it (eu-look `EuSelectionBar`, the family's selection); actions: read
/ unread, notifications (as usual / always through / quiet), archive /
unarchive, delete (asks), select all, pin, and for one its whole menu.
**Mark all read** (`DoneAll`) in the top bar reads everything the list
shows: the side, the filters, the search. The same on the desktop
(long press or Ctrl+click).

**Sending.** Every send path (thread, notification Reply, send-later,
the computer link) goes through `InboxService.reply`, which hands
conversations eumessages carries itself to their own route
(`OwnRoutes.send`) — replies work at any time, not only while a
notification is up.

## SMS — the phone's SMS app (stage SMS1, built)

Settings › Text messages: plain words on what changes and what doesn't
yet, then **Make eumessages the SMS app** (Android's own role dialog) or,
when it is, **Choose another SMS app**. **Bring in the texts already on
this phone** asks READ_SMS only if eumessages isn't the SMS app.
- Receives texts (SMS_DELIVER), writes them where the phone keeps texts
  (required of the SMS app; the next SMS app finds them), lands them,
  notifies (respecting quiet conversations and rounds).
- Sends via SmsManager (multipart), writes the sent box, tells a failure.
- "Reply with a message" from the call screen; sms:/smsto: links from
  anywhere open the conversation with the words as a draft.
- Reading here marks read on the phone.
- **Not yet (SMS2):** picture and group messages (MMS). While eumessages
  holds the role an MMS is announced by a notification but not fetched —
  said before the person switches. RCS stays with Google Messages.
- Files: `Sms.kt`, `SmsRules.kt` (+ `SmsRulesTest`), `SmsSettings.kt`,
  manifest receivers/service.

## S — Signal as a linked device (stage S1, built, never run)

**License.** libsignal is **AGPL-3.0**. Jim accepted it for eumessages
(2026-11-20). What that implies: eumessages, as distributed with
libsignal inside, is a work under the AGPL — whoever receives the APK
must be able to get its complete source (eumessages and the family code
compiled into it: eu-look, eu-common, eu-seam, eu-widget-kit) under the
AGPL. Fine for Jim's own use and for publishing; it would matter if
eumessages were ever to be closed or sold without source. The other family
apps are unaffected (they don't contain libsignal).

**What S1 does** (`signal/`):
- Link: Settings › Signal › Link with Signal → libsignal's provisioning
  connection gives an address → a QR code (`sgnl://linkdevice?uuid=…&pub_key=…`)
  to scan with Signal on the phone (Settings › Linked devices) → the
  provisioning message is opened with libsignal's
  `RecvProvisionCiphertextState` → `PUT /v1/devices/link` with the
  device's keys (signed + Kyber last-resort, ACI and PNI) and its sealed
  name "eumessages" → one-time keys uploaded.
- Account secrets (identity private keys, password, profile key) sealed
  with an Android Keystore key, never logged (`SignalStore`, `Sealer`).
- Receive: libsignal's authenticated chat connection; sealed-sender and
  session messages opened with libsignal; text, quotes (shown as "↩ “…”"
  lines), reactions (as the inbox's reaction lines → chips, on exactly the
  message they name), edits (new words shown, the first ones kept behind
  "Edited"), messages taken back (kept, marked), pictures (fetched from
  Signal's server, checked, opened: `SignalPictures`), other files (as
  "[attachment: name]" lines), group messages (below), messages sent from the person's other devices, read syncs.
  Acknowledged to the server only once written down.
- Send: one-to-one text (sessions from the server's key bundles, device
  list corrected on 409/410), plus a sent transcript to the person's own
  other devices; read receipts + read sync. On a tapped message: React,
  Answer (a quoted reply), Edit and Take back (one's own, for a day, as
  Signal allows). One's own messages say "Arrived" and "Read" when the
  other side's Signal tells.
- Names: profile names opened with the profile key messages carry.
- Background: connected while eumessages is open; otherwise a
  WorkManager fetch every 15 minutes with a network (no standing
  foreground service: battery). Notifications from eumessages follow the
  existing "eumessages delivers the notifications" switch.

**The link is the record (2026-12-30; `SignalRule`, `Store.land`, `hear`,
`reveal`, `settle`).** A message of the link's is known by its
conversation's id, its writer's account and its sent time (table `linked`),
and nothing else. Signal on the same phone goes on notifying; what its
notifications list is noted apart (table `heard`), and the link connects
afresh, since Signal's server says once a connection that nothing more is
queued. At that word everything noted before the connection began is over:
the link has brought the message, or a plain line in its place, "[Open
Signal to see this message]" (a sticker, a poll, a contact, a message that
would not open). Does the connection fail, or not get there within a minute,
the notes become provisional rows in a conversation of the notification's
own, readable and answerable there, until a later connection does. No word,
time, name or reaction is compared to tell whether two things are the same.
- Words that could be read here never go for "[Open Signal to see this
  message]". Where the link met something in a round that it could not open or
  show, the provisional rows of that round all stay, beside what it did bring:
  nothing tells for certain which is which, and twice is better than lost. So
  they do where a message was opened and eumessages ended before writing it
  down (Signal then calls it a duplicate); where the notification is older
  than 25 days (the server may have let its copy go); and where the account
  was linked anew or unlinked meanwhile. While something the link brought
  could not be written down, nothing is over.
- An answer written in a provisional conversation stays there: nothing says
  for certain that Signal has sent it on. A conversation with a message
  waiting to go or a reminder stays too.
- What a notification listed once is not taken again, so a message deleted
  here does not come back. Of a line that is over only a digest is kept, 90
  days. Rows on screen go once the person has left them.
- Connecting afresh (`SignalRule.Pace`): not when the link has already
  brought as many messages of that instant as were notified (looked at for
  this alone, never to join or take away); at most once a minute while a
  connection stands; after a failure again in half a minute, then after twice
  as long each time, five times; never before the time Signal asks to wait.
- KNOWN, left as it is: while a message cannot be written down, nothing is
  over and new ones stand twice. A line noted before eumessages was ended is
  asked after at the next notification, opening, or 15-minute round. Where
  nobody can be told for a message, its sender's clock runs ahead and the
  notification comes after that round, only the settings page counts it. Two
  people writing in one millisecond, one of them muted: the other's line may
  wait for the next connection. A notification that names no conversation id
  is known by its title, so two people of one name would share its Reply. A
  quoted answer finds the quoted message by its words, perhaps the wrong one
  of two alike.
- KNOWN, for every app data step: a newer database restored into an older
  eumessages (an eusafe backup made by a later version) makes that one close
  at every start; the file is unhurt and a newer eumessages opens it.
- The sender of a message that would not open is asked for it again, once,
  with libsignal's own DecryptionErrorMessage. One whose sender cannot be
  told is counted on the settings page.

**Groups (2026-12-28, T27; `SignalGroups.kt`).** A group message carries
only the group's key. From it eumessages asks Signal's storage server for
the sealed group, showing a zkgroup credential that proves membership and
names nobody, and opens its name, picture, members (with their profile
keys, so names follow), disappearing time and "only admins write". Asked
when a group is first seen, when a message carries a higher revision, and
once a day; a refusal is tried again after five minutes.
- A group known before from notifications stays beside the linked one, as a
  person's conversation does.
- Writing, reactions, quoted answers, edits and taking back go to each
  member by itself (not with sender keys: Signal's own fallback, more
  requests but the same message), then to the person's own devices. A
  member it did not reach is tried once more and then named in a notice;
  one with no Signal account any more (the server's 404) is passed by, and
  a line that is down stops the send at once (`SignalRule.toEach`).
- A message taken back by an admin is marked only when the group is known
  and that member is one of its admins.
- Who wrote what is kept (`signal.db` author table): reactions, quotes,
  receipts and read marks name a message by its writer.
- Mentions show the name. Arrived / Read is not said in a group: one
  reader's word is not everybody's.
- Members: in the conversation's menu.
- Not sealed-sender: Signal's server sees that this device writes to these
  people, as it already does for chats of two here.
- Not done: asking a sender again for a message that could not be opened
  (counted, as before); groups listed before anyone writes in them; making
  or changing a group.
- Proved offline only (`SignalGroupsTest`: libsignal's own server half plays
  the server). First to try on a real group: the name and picture appear,
  a message goes and arrives, a reaction lands on the right message.

**Not yet (S2):** sending pictures and files, showing
voice messages and videos, contacts sync, stories (ignored).

**Tests (offline):** `SignalCoreTest` runs libsignal itself on the JVM
(its Linux library) with two devices in one process: a first message from
eumessages to a person (session from their published keys, PREKEY
envelope), opened by them, and their answer back (CIPHERTEXT); the
linking message sealed with libsignal's `Provisioning` and opened with ours;
the link request's fields; profile names; the server's device corrections.
`SignalProtosTest`: the wire format, padding.

**Checked against Signal's published sources on 2026-12-16** (read on
GitHub; no Signal server is ever contacted from the development machine).
What that changed, each of which would have broken a real link:
1. Signal's apps name people in 16 bytes and no longer in text: both are
   read and written. As it was, what the person sent from their phone,
   reactions and read marks would have been lost.
2. The server refuses a new device that does not declare
   `usernameChangeSyncMessage`: declared.
3. There are two sealed-sender trust roots now: both held.
4. A quote's author and a file's size stood under the wrong numbers.
The link request's and the messages' JSON match Signal-Desktop's and the
server's own. **Still to be seen only with a real link:**
1. The account login's username form (`aci.deviceId`).
2. Whether Signal accepts a linked device on a phone that is also the
   primary (it does for desktop; a second Android client is unusual).
Risk to Jim's account: a linked device is Signal's own mechanism (as
Signal Desktop); the account cannot be banned for it, but a client that
misbehaves can be unlinked by the server. Unlinking is one tap here plus
removing it in Signal's Linked devices.

## T — Telegram (plan)

TDLib (Telegram's official client library, Boost Software License 1.0 —
permissive). Needs an **api_id/api_hash registered by Jim** at
my.telegram.org (Telegram's rule for third-party clients). Login by phone
code; TDLib keeps its own database and does sync, files, read state,
reactions, replies. Native library per ABI (~20 MB). Same merge rule:
keys `tg:<chat id>`, Telegram's notifications superseded once logged in.
**Decision for Jim:** register an api_id (his account) — then T1 can be
built like S1.

## M — Matrix (plan)

matrix-rust-sdk (Apache-2.0; its Kotlin bindings are what Element X uses).
Login with homeserver + password or OIDC; sliding sync; E2EE built in.
Keys `mx:<room id>`. No account restrictions; lowest-risk client of all.
Not started; order after Signal S2 unless Jim wants it sooner.

## W — WhatsApp (notifications; its own web page, built 2026-12-16)

Jim asked on 11-20 and 11-23 whether the phone could do as the desktop
does: run WhatsApp's own web page and work it. It can, and now does. No
unofficial client: the page is WhatsApp's, linked as a computer is.

- Settings › WhatsApp's own page › Link WhatsApp. The page opens in
  eumessages; on the same phone the link is made with "Log in with phone
  number" (a code typed into WhatsApp), since a phone cannot scan its own
  screen. Off until linked; Unlink wipes what the page kept.
- **Sending.** A chat with a notification up is still answered through it.
  Without one, a message used to have to be handed to WhatsApp; linked, it
  goes through the page (`web/WaWeb.kt`, `assets/waweb.js`, the twin of the
  desktop's page actor, same refusals: never the wrong chat, never twice).
  The bubble says Sending, then nothing or "Not sent · Retry", and the
  reason comes as a note. A message for later goes the same way.
- **Seeing the whole chat.** ⋮ in a conversation › See the whole chat: the
  page at that chat, fitted to the phone (list or chat, never both), with
  its pictures, reactions, ticks, edits, and sending a picture.
- **Receiving** stays with the notifications. **Reading the page (built
  2026-12-17;** Jim: *"eumessages still could use seeing sent, icons for
  whatsapp contacts in groups etc right, communities, not all photos show if
  multiple sent together, reactions still. knowing if a message is read or
  not instead of always assuming no in the other app"*): "nothing is read out
  of the page" was our own limit, not his. Now, linked, opening a WhatsApp
  conversation in eumessages reads that chat on the page (`WaWeb.read`,
  `waweb.js` `read`, at most every 20 s while the thread is in front, never
  while the page itself is on the screen):
  - the chat's **unread count in WhatsApp**, from its row in the page's list;
  - if that is 0 (read in WhatsApp), the chat is opened quietly, its last
    40 messages read (theirs and the person's own, the sender and time the
    page writes on each, words, up to 8 pictures redrawn to ≤1280 px,
    reactions, ticks), and **closed again**, so what arrives next is not
    shown as read there. **A chat still unread in WhatsApp is NOT opened**
    (opening it there shows the other side blue ticks), unless the person
    turned on "When you read here, also mark read in other apps"; only its
    count is learnt. A chat already open on the page is read where it stands.
  - **Merged by rule** (`shared/WaPage.kt`, tested): a page message matches a
    held one by the page's own id (`msg.wid`, schema v15) or, the first time,
    by side + words (a caption-less picture = "📷 Photo"/`[picture]`) + the
    page's minute holding the notification's second (±2 min), several alike
    in order; the rest are written down as new, raising no count (the chat is
    read there). The other way round, a notification arriving after the page
    wrote a message lands on the page's row (`Store.pageTwin`, `WaPage.twin`),
    so neither order makes a duplicate. An album the page draws as one
    message becomes one row per picture (`wid`, `wid#1`, …), as the
    notifications bring them.
  - What each of Jim's points now does, **and only under two conditions**:
    WhatsApp's page is linked (a WhatsApp never linked gives none of this),
    and the chat was opened here while WhatsApp had already read it. Built
    against the stand-in page, never seen against the real one. **Seeing
    sent** = the person's own
    words written in WhatsApp itself come in as theirs; **reactions** = the
    reactions the page draws under a message (made anywhere) stand as its
    chips (`msg.wreact`), names from the notifications' lines where they
    match, the lines still readable under them; **read** = the page's ticks
    on the person's own messages: two ticks "Arrived", blue "Read" (without a
    clock: the page gives none), one tick or nothing says nothing; and the
    thread's "Still unread in WhatsApp" line now follows the page (gone when
    WhatsApp has the chat read, shown when it has it unread even with no
    notification up), as does "stays unread there" under Mark read.
  - Nothing read leaves the phone; the page is still let go five minutes
    after its last use.
  - **Never seen against WhatsApp's real page.** Its selectors are guesses
    from the page's known shape (`data-id`, `data-pre-plain-text`,
    `msg-check`/`msg-dblcheck` icons, blue for read, an `aria-label` with a
    number for the unread badge, Escape to close a chat), all in `P`; the
    stand-in page proves the rules, not the shape. The desktop reads its page
    the same way (below).
- **Faces in groups** (notifications, not the page): each sender's picture
  from the group notification (MessagingStyle person icon) is kept small per
  conversation and sender (`Store.senderFace`, at most 64 per conversation,
  refreshed at most twice a day, `shared/GroupFaces.kt`) and stands beside the
  first bubble of each run from them; their initial where none came.
- **Communities** (corrected 2026-12-20: this said they were filed, while
  nothing in eumessages showed the word, and only a title of the form
  "Community: Group" was read). Android's notification has **no field for a
  community**. `shared/Communities.kt` reads what an app may write: the title
  ("School: Parents", when the announcements group, the line under the title
  or a sister group confirms it), else the line under the title (sub text,
  else summary text), else a second title reading "Community: this group". A
  line that also stands under a chat of two is the signed-in account and
  files nothing. Groups held from before are filed once, at the upgrade. What
  a real WhatsApp community notification holds is **not known from here**: a
  conversation's ⋮ › Details shows its fields, to be looked at once. An app
  that writes a workspace or server there (Slack, Discord) is headed the same
  way. Shown as a headed section with its groups under it, a Communities
  chip, and found by name; the computer takes the phone's filing over the
  link, since desktop notifications name no community. By hand ("Group
  under…") always wins.
- **Several photos sent together** were folded into one: WhatsApp writes the
  second, and photos sent together share it, the sender and the words, the
  old identity of a message, and their pictures shared one file name.
  Now the n-th of several alike in a posting is its own message with its own
  file (`shared/Landing.kt`, `SeveralPicturesTest`, which failed before).
- One page, held only while wanted, gone five minutes after the last use.
- Tested against a stand-in page (`eumessages/tests/waweb/run.sh`, now also
  reading: in/out, ticks, reactions, an album of three, a group, a chat
  unread there left closed), NOT against WhatsApp's: that takes a linked
  account.
- **The desktop reads too (2026-12-18).** eumessages-desktop's socket gives
  eubrowser's page actor a `read` job beside `send` (`Web.read`; answered
  with `{"op":"page","n","reading"}`), the child reads the chat with the
  same parts as `waweb.js` (its `P`), and `PageRead` lands it with the shared
  `WaReading`/`WaPage` into the desktop store (v10: `wid`, `wreact`, `got`,
  `seen`; `Store.mergePage`, the phone's line for line). An open WhatsApp
  conversation is read at most every 20 s while the window is in front; a
  chat still unread in WhatsApp is never opened there, only counted, and
  read in WhatsApp = read here. Bubbles say "Arrived" / "Read" and carry the
  page's reactions. Tests: `PageReadTest` (desktop),
  `eubrowser/desktop/tests/eumessages_send_test.py` (a real headless engine,
  a stand-in page: the open chat, ticks, a reaction, a chat left unopened).
  Never against WhatsApp's real page. If WhatsApp changes its
  page, the place to mend is `P` at the top of `waweb.js` (and the desktop's
  twin). WhatsApp signs a linked page out when the phone's own WhatsApp has
  not been online for about two weeks.

## WB — WhatsApp's own backup, read with the person's key (MSG-3, built 2026-11-23, never run against a real backup)

Jim asked (docs/ROUND_2026-11-23.md §12.3). It fills exactly what
notifications leave out: what the person sent from WhatsApp itself,
reactions, replies, groups and communities' groups, messages that never
showed as a notification, and everything from before eumessages listened.
It is a day behind at worst; notifications cover the day.

**Where:** Settings › Where messages come from › **WhatsApp backup**. Off
until switched on ("Read my WhatsApp backup"; the switch is the whole
consent). Then two things, each once:
- **The folder**, through Android's own folder picker (opened at
  Android › media › com.whatsapp › WhatsApp › Databases where the phone
  allows; the WhatsApp folder above it works too). The grant is that one
  folder, kept; **no storage permission** is asked.
- **The key**: the 64 hex digits WhatsApp shows when end-to-end encrypted
  backup is set up **with a key, not a password** (WhatsApp › Settings ›
  Chats › Chat backup). Typed or pasted once (spaces allowed), kept sealed
  by Android's keystore (the same `Sealer` as Signal's account), never shown
  again; **Forget key** removes it. A password-protected backup derives its
  key on WhatsApp's servers, so it cannot be read this way (said under the
  switch).

**What happens:** every six hours (WorkManager, battery not low) and on
**Read now**, the newest `msgstore….crypt15` in the folder is looked for and
read **once**, when it is new (name, date and size differ from the last
read). It is decrypted into eumessages' private cache, opened read-only,
landed, and the copy deleted whatever happened. Settings says "From your
WhatsApp backup of 2026/11/22" and what the read did ("Read 41 chats, 1 203
new messages", or plainly why not: wrong key, no backup there, crypt14, a
database of an unknown shape); a WhatsApp conversation says the same line
under its bar. Nothing is sent anywhere and WhatsApp is never contacted;
eumessages' Internet permission is not used by any of it.

**Landing** (`Store.convForBackup`, `Store.importBackupChat`,
`wabackup/BackupMerge`):
- A chat goes to the conversation already here with the same WhatsApp id
  (`447700900123@s.whatsapp.net`, `1203…@g.us`: what WhatsApp names its
  chats in its notifications too), else a one-to-one chat with the same
  number (last nine digits), else a group of the same name; else a new one
  under that id. A one-to-one chat's name: the conversation's own, else the
  phone's contact for the number (only with Settings › Contacts on), else
  the number. A group's: its subject.
- **No doubles:** a message already here (from a notification, or an
  earlier backup) is the same conversation, side and words within a minute
  and a half; it is kept as it is. Rows an earlier backup wrote are also
  matched without their reply and file lines, so each night's read adds
  only what is new.
- Replies show the words they answer on a "↩ “…”" line above (as Signal's
  quotes). Pictures, videos, voice messages and files are a line naming the
  file (`[picture: IMG-….jpg]`), with the caption under it: **referred to,
  not copied** (they sit in WhatsApp's own Media folders; the path is kept
  with the row, `msg.ref`, DB v12). **Shown inline from there**
  (`wabackup/WaMedia.kt`, `WaInline.kt`): read through the folder the
  person granted, only when the bubble is drawn, scaled to 720 px; a
  picture opens full size in the viewer (Share, no Save: it already is a
  file on the phone), a video shows its poster frame and plays in the
  phone's own video player (the person's choice), a voice message plays
  and pauses in the bubble (one at a time). This needs the grant to reach
  Media: the picker suggests the WhatsApp folder; with Databases alone, or
  a file gone, the named line stays as it was. Reactions land as
  the line a notification would have carried ("Reacted 👍 to “…”"), placed
  on their message so the thread shows the chip; a reaction taken back is
  not landed; one already there is not doubled. WhatsApp's own lines (joins,
  calls, changed numbers) are left out. The status list is not a chat.
- Nothing becomes unread and nothing is announced: it is history.

**The format** (`wabackup/Crypt15.kt`), as the open tool wa-crypt-tools
publishes it (read 2026-11-23: `lib/db/dbfactory.py`, `db15.py`,
`key/key15.py`, `utils.py`, `proto/backup_prefix.proto`, `C15_IV.proto`):
varint header length; protobuf `BackupPrefix` whose field 3 (`C15IV`,
field 1) is the 16-byte IV (field 2 set instead = crypt14: refused);
AES-256-GCM over the zlib-compressed SQLite database; 16-byte tag; 16-byte
MD5 of everything before it (absent in a multi-file backup: told apart by
whether it matches). Key = HKDF-SHA256(root key, salt 32 zero bytes, info
"backup encryption"), one block. The platform's GCM holds a whole message
before it answers, and a backup can be hundreds of megabytes, so GCM is
done from its parts, streamed: the platform's AES in counter mode and the
tag's GHASH in Kotlin (4-bit tables), checked at the end; nothing is used
unless the tag matched.

**The database** (`wabackup/WaRead.kt`), tables as the open
WhatsApp-Chat-Exporter (KnugiHK, `android_handler.py`) reads the current
schema: `message`, `chat`, `jid` (required), `message_quoted`,
`message_media`, `message_add_on` + `message_add_on_reaction` (each read
only when present).

**Tests (offline, synthetic, never real data):** `WaBackupTest` builds a
small msgstore.db with JDBC (invented people and words), compresses and
seals it with the JVM's own AES-GCM in the documented layout, opens it with
`Crypt15` and reads it with `WaRead`: sizes across block and read edges,
multi-file tails, a two-byte header length, wrong key, a damaged byte,
crypt14 refused, the merge rule, and the rows as landed (replies, pictures,
reactions, the status list left out). Test dependency:
`org.xerial:sqlite-jdbc:3.41.2.2` (the desktop's).

**Not yet / risks:**
- **Communities** come in as their groups (each with its own name); filing
  a group under its community needs the table that links them, which no
  open documentation read here names. To check against a real backup's
  schema (`.tables` on a decrypted copy) before it is built.
- Group senders newer WhatsApp writes as "LID" ids (`…@lid`) are shown by
  that id until the mapping table is read (also unverified).
- A picture taken from a notification without words ("📷 Photo") and the
  same picture from the backup are not matched: it can show twice.
- WhatsApp can change the file or the schema at any update; then reading
  stops and says so until this follows.
- Files: `wabackup/Crypt15.kt`, `WaRead.kt`, `BackupMerge.kt`, `WaMedia.kt`, `WaInline.kt`,
  `WaBackup.kt` (folder, key, reading, the worker), `WaBackupSettings.kt`.

## The home: each app for itself, the shared inbox by a switch (2026-12-21)

Jim, 2026-12-18: "at the top is like just filter for app with notif orbs if
any, and tapping goes and you just see that app its full thing itself then
below … a messaging app manager rather than the version where its the full
messaging app replacement itself". Two tries missed it: a strip laid over the
whole inbox (2026-12-18; "garbage … its own list conflicts instead of being an
alternative I requested") and "By app" as a third view of the inbox
(2026-12-20). Jim, 2026-12-20: "we want the each app for itself actually as
default and main, we have the shared inbox (this can be turned on or off, just
each app for themself or ALSO the shared inbox), the shared inbox can behave
basically as our best does today".

**What stands now, on the phone and the computer alike** (`shared/Places.kt`
the rules, `shared/Strip.kt` the strip and an app's head, `shared/ByApp.kt` the
order; `PlacesTest`, `ByAppTest`):

- **One strip at the top is the only navigator.** Its entries, in order: the
  **Inbox** (only while the shared inbox is switched on), then **each
  messaging app really used**, then **All apps**. Below the strip stands the
  place chosen and nothing else: no row of app chips beside it, no second list.
- **Order by real use** over 30 days, never A to Z: each conversation counts
  once a day by the most done with it (opened or answered 100, read elsewhere
  25, only received 1). Worked out when eumessages comes to the front (on the
  computer: when the window opens, and again after five minutes away) and left
  alone in between, so nothing moves under the hand. An app with nothing in 30
  days is not in the strip until it has something or is pinned; it waits under
  All apps › Others.
- **An orb only where something is unseen**: an app's unread conversations in
  the accent; the Inbox's sum in plain grey (it is no news of its own); All
  apps carries what the strip does not show, so nothing unseen is out of sight.
- **Where it opens**: where the person left it, while that place still
  exists; the first time, and whenever that place is gone, the app used most.
  Never the shared inbox unasked.
- **An app's own place** says in one head what it is: "WhatsApp · Reply here",
  the line that explains it, **what is not here** (`ByApp.lacks`: what you
  write in the app itself, others' reactions, read marks, voice and video; for
  a linked Signal: sending pictures and files, voice, video), the one
  button **Open WhatsApp**, and once, "Link it to see everything here". Under
  it: that app's conversations with Unread, Archived, Sent, Reactions and the
  rest, and its search.
- **What "in full" honestly is, app by app.** Android lets no app draw
  another app inside itself, and that is not a permission eumessages could
  ask for. So:
  - Texts (eumessages as the SMS app): **the app itself**. Everything here.
  - Signal linked: **the app itself**, chats of two and groups; pictures and
    files are sent in Signal, and the place says so.
  - WhatsApp with its page linked: **WhatsApp's own page**, whole, in the
    place (tabs: Its own page | Kept here).
  - Every other app, and those three unlinked: **its conversations as its
    notifications brought them, with the reply box where a notification takes
    an answer**, and one tap into the app itself, beside eumessages where the
    phone shows two apps.
  - On the computer "Open WhatsApp" holds the program's own window beside the
    list where eushell is installed (`AppFrame.kt`, `HomeDesk.kt` ProgramPane);
    without eushell it comes forward in its own window, and that is said.
- **The shared inbox is one switch** (gear › Shared inbox; Settings ›
  Appearance › Home), on until switched off: nobody loses the list they had.
  It is today's inbox: newest first, List or Grid, Unread, To answer,
  Communities, your groups, Archived, Sent, Reactions, Pictures. Off: the
  entry is gone and each app stands for itself.
- **All apps** is what "By app" was: every app with who wrote last, what can
  be done with it, pin, arrange by hand, Others. The strip follows its order.
  A press held on an app in the strip goes there to arrange.

**A tap in the shared inbox opens the conversation here, always** (Jim,
2026-12-29). The rule of 2026-12-21 (sometimes here, sometimes in the app,
with an arrow on the row and a switch) is gone. "Open in <app>" is in the
conversation's bar and its menu.

**What became of the earlier asks, checked in the code 2026-12-21:**

| Ask | Phone | Computer |
|---|---|---|
| Seeing sent messages (2026-12-17) | Sent, in every place's row of kinds (`Kinds.SENT`, `FoundList`): what was sent from here and what an app lists of the person's own; the rest only with a link, and the line over the list says so | the same list (`HomeDesk.FoundList`) |
| Icons for WhatsApp contacts in groups | each sender's picture from the group notification beside their bubbles (`Store.senderFace`, `shared/GroupFaces.kt`) | **cannot exist**: a desktop notification carries one picture. Names are shown. Said in Settings › What eumessages can and cannot see |
| Communities | headed sections, a Communities chip (`shared/Communities.kt`); what a real WhatsApp community notification holds is still not known | the phone's filing over the link, same sections; desktop notifications name none (said in the same page) |
| All photos when several are sent together | each its own message and file (`shared/Landing.kt`, `SeveralPicturesTest`) | **cannot exist** by notification (words only); said in the same page |
| Reactions | Reactions list, chips under a held message, the line as it came otherwise | the same |
| Read in the other app | "Still unread in WhatsApp" with "Mark read there" in the thread; read elsewhere marks it read here (`ReadElsewhereTest`) | a notification closed as read marks it read here (`Parse.closedReads`); the row's menu says where a Mark read reaches (`ReadReach`) |
| Desktop reading (2026-12-18) | n/a | WhatsApp's page read for an open chat (`PageRead`, `PageReadTest`), stand-in page only |
| SMS delivery reports (2026-12-18) | Settings › Text messages › delivery reports; "Arrived" on the bubble (`Sms.kt`, `SmsRulesTest`) | n/a |

What cannot exist is said in the app where the person would look: on each
app's own place (`ByApp.lacks`), over an empty Sent or Reactions
(`Kinds.why`), and in Settings › Where messages come from › "What eumessages
can and cannot see" (now on the computer too, with its own honest text).

**The computer's catch-up (Jim, 2026-12-20: "feels extremely neglected").**
The same strip, the same places, the same head over an app, the same order,
the same words (`Places` holds the strings both say; the empty list's lines
were two wordings), the shared inbox's switch in the same two spots, and the
"can and cannot see" page. Its bar is still drawn by hand (sweep A2).

Tests: `PlacesTest` (the places, the strip, what is not here),
`ByAppTest` (the order), `HomeTest` (the computer's store: the old switch and
the old third view are not kept, the place and the switch are), `HomeShotTest`
draws the computer's window at every place and the strip at a phone's size
(`EUMESSAGES_SHOT=<folder>`).

**Not tried**: anything on a real phone (no phone was connected; the phone
module compiles and its unit tests pass), with real notifications, with a real
program's window held by eushell, or with any linked account.

## The phone's history on the computer through eusync (built 2026-12-19)

Jim, 2026-11-17: "messages from phone to desktop through eusync as a searchable record". Beside the Bluetooth
link (live, both ways, only in reach), the phone's chats and answer-later list can now travel through eusync,
sealed with a key eusafe hands eumessages, so eusync and the cloud can't read them (docs/EUSAFE_PROTECT.md §6 has
the design and the attacks). Off until switched on at both ends: phone Settings › Computer › **Carry with eusync**
(shown once eusync offers `carrier`), computer Settings › Phone › **Through eusync**; then eusafe unlocked once on
each device. The computer lands every carried message through the same `ingest` the link uses, as history (never
news, never unread), so a message the link already brought stays one copy; a deletion on the phone deletes the
row it landed on here. Everything carried is searched like the rest. Code: `shared/ThreadCarry.kt` (both),
`PhoneCarry.kt` (phone), `DeskCarry.kt` (computer).

## The computer caught up with the phone (2026-12-22)

Jim, 2026-12-22: "Undone stuff should be done", and the computer's eumessages was behind the phone's.
The two were read side by side, and what the phone had and the computer did not was built, the phone's
words, order and behaviour kept. What is a rule or a word is now ONE file both compile
(`eumessages/…/eumessages/shared/`); what is a window is the computer's own.

| The phone has | The computer before | Now |
|---|---|---|
| A search lists what was found by date | the same | **Both: the people first** (a name that matches stands above a message that does; each part newest first). `shared/Search.kt` `peopleFirst`, used by both stores |
| Answer later: a time and a word to yourself; the row and the thread say so; it comes back unread with a notification; "Dealt with" | the columns only (carried by eusync) | built: menu, dialog (the phone's four moments, "Pick a time…" asks a typed time), the row's line, the thread's line, the notification |
| Send later (the clock beside Send); the waiting rows with Send now / Take back | nothing | built. A message due while nothing can take it WAITS and says so, never sent blind, as on the phone |
| The wait before sending, with Undo (Settings › Sending) | nothing | built (Settings › Reading and sending) |
| Rounds: notifications held until chosen times, the held line with "Open now", the gear's switch | nothing | built, for what eumessages itself notifies on the computer. Always through still comes at once |
| The mirror (what arrived, eight weeks, every figure opens its messages) | nothing | built: the phone's screen moved to `shared/MirrorView.kt`, both draw it; what differs (the word "phone"/"computer", "Tap"/"Click", the icons) comes in through `MirrorHost` |
| A conversation's menu: Pin to top, Mark read, Answer later…, Mute (with its honest line), Archive, More… | another order and other words, Mute two levels down | the phone's order and words |
| Muted: a grey count, never amber | amber | grey |
| "Also in": the same person in other apps, above the thread | nothing | built (by number, as the phone) |
| A message that did not go: "Put back in the box", "Remove" | "Remove" only | both |
| Appearance: Theme colour, Text size, Rows, Messages | "Compact rows" and other words | the phone's labels and choices |

Shared now (one copy): `Moments` (the later moments, a typed time), `Rounds` (the times, the next one, whether
one is due, the round's words), `LaterWords` (every word of Answer later, Send later, Sending, the three
notification choices, what Mute says), `MirrorRows`, `Reflection`, `MirrorView`, `Search.peopleFirst`. The
computer's own: `DeskLater.kt` (the engine: one timer armed for the next thing that waits and none when nothing
does, so nothing ticks in an idle window), `LaterDesk.kt` (its dialogs, rows and settings).

On the way, one fault of the phone's was put right: taking back a waiting message while something was typed
dropped its words. They are joined to the box now, on both.

**Cannot exist on a computer, on purpose:** being the default SMS app, Android's notification access (the
computer reads the desktop's notification bus instead), the contacts permission, the widget and the launcher's
shortcuts, senders' faces in groups and several photos (a desktop notification carries neither), the "mark read
there too" switch (the phone follows its own rule), the "a tap opens here" switch (the computer always opens
here: "Where a tap in the shared inbox goes", rule 3).

### Second round, the same day: what was still lacking

Jim's word stood ("Undone stuff should be done"), so the list that closed the first pass was built, in its order.

| The phone has | The computer now |
|---|---|
| A long conversation read by pages (80, then 200 more near the oldest shown) | **built.** `Store.page` reads the newest bubbles with their reaction lines, the thread asks further back as it is scrolled, a thread opened at a message reads far enough to hold it. The sizes and the rule are the phone's own (`shared/ThreadPages.kt`, the phone uses it too) |
| A picture opened full size, pinch to zoom, Save, Share | **built.** The phone's viewer moved to `shared/PictureView.kt` and both draw it; the computer adds the wheel, and its two acts are "Save a copy…" (the system's own dialog) and "Open in another program" (`xdg-open`: whatever the person's computer opens pictures with, never a family app chosen for them) |
| Attach (the paperclip); files or words shared into eumessages | **built** (`FilesDesk.kt`). eumessages sends words only, here as there, so a file is HANDED: asked first, then copied to the clipboard as files (eu-desk `DragOut`'s form) and the conversation's program brought forward to paste into. The thread keeps "[file: name]" as handed, never as sent, and only when the copy and the program both happened. Files or text dropped on the window, or named when eumessages is started (a second copy hands them to the running one over the family socket, op `share`), wait above the list for a conversation to be picked; words go into its box |
| "Also in eumeter's reminders" (Answer later) | **built** (`DeskFamily.kt` `DeskEumeter`): eumeter's own `capture` door on the family socket, with the conversation's `eu://` link. Shown only where eumeter is installed; eumeter closed, busy or declining is said in a line and the reminder in eumessages stands either way |
| The Messages switch; Notifications passed over | **built.** Off: nothing of a chat or text is recorded (bus and phone link alike), earlier ones are kept and hidden by the one clause every list, count and search already uses, nothing is filled in afterwards. Passed over keeps the last forty with how the program described itself and the LENGTH of its text, never its words. Words shared: `shared/KindSwitch.kt` |
| "Let eumeter record these" | **built** (`DeskUse`): op `use` on the family socket answers one row per message that arrived, its time and its program, never who or what; off until switched on, and eumeter's "What is recorded" turns the same switch. eumeter's desktop gained the `messages-use` source (`desktop/…/DesktopFamilyUse.kt`) and seals it into the phone's own metrics ("Messages arrived", "Messages: Signal") |
| Earlier messages from a file | **built** (`ImportDesk.kt`, Settings › Earlier messages, or a chat export dropped on the window): a WhatsApp chat export (text or zip with pictures), a Signal chat export, Signal's whole history (`main.jsonl`). The readers and the import screen are the phone's (`shared/ChatExport.kt`, `SignalExport.kt`, `ImportView.kt`, `BackupMerge.kt` `HeldOnce`); a date is read day first or month first as THIS computer writes one, never assumed. The same file again adds nothing |
| The picture behind; classic motion | **built** (`MoreSettings.kt`): a picture of the person's choosing, kept as eumessages' own copy, dimmed by a slider; panes slide and fade into each other, and "Classic motion" turns that off |
| Edited / Deleted by the sender | **not built: no source on the computer carries it.** A desktop notification is a title and a text; the phone link's carried message (`ThreadCarry.Msg`) has neither mark; WhatsApp's page is read for messages, ticks and reactions only. Nothing false is shown |
| Reactions | received ones were already shown (chips under the message, from a notification's line and from WhatsApp's page) and now come with their page. Sending one: no door on the computer |
| Suggested replies | **not built: no source.** They are Android's, on a notification; the desktop's bus has none |
| The linked Signal device's doors (answer, edit, take back) | **not built: the computer has no such client.** libsignal and the linked device are the phone's; the computer's Signal is Signal's own program, kept and typed into (`Own.kt`). Building these would be a second linked device, which is its own piece of work and Jim's to ask for |

### A conversation's program, held in the window

Jim, 2026-12-22: "desktop can hold windows of other apps just like how mobile can in app specific views." The
computer already held a program's window in its own place (the strip's "Open WhatsApp", `AppFrame.kt`
`AppWindows`, through eushell: SHARED_TABS.md, any window as a tab). Now a CONVERSATION opened in its own
program is held the same way, by the same code: "Open in Signal" in a thread's bar, or a message or file handed
to its program, shows that program's window beside the list, and Back (or Esc) returns to the conversation.

- **When it holds:** the switch is on (Settings › Reading and sending, "Programs open inside eumessages"; on
  unless switched off, as the phone's view is simply there) AND eushell answers on this session.
- **When it lets go:** Back, Esc, another pane, the program's window closing, eumessages quitting. The window
  is given back as it was, never closed; nothing is started that the person did not open.
- **Without eushell** (another desktop, the extension off): the program comes forward in its own window as
  before, and the window says so once (`ProgramHold.cannot`). With the switch off nothing is said or held.
- eushell is reached only through `WindowShell`, so tests give it a made-up desktop.

**Still lacking on the computer:** sending a reaction, Edited / Deleted marks, suggested replies and the linked
Signal device's doors, each for the reason in the table.

**Never tried:** everything above was run in tests on made-up people with a clock of the test's own, and drawn
off-screen; never in Jim's own window with real notifications, never with a real phone link, a real WhatsApp
or Signal page, or GNOME's own do-not-disturb. A round's "Open now" on the computer brings what was held
without a notification (the window is already in front); the phone posts one.

Of the second round: holding a program's window was tested only against a made-up desktop in code
(`CaughtUpTest`): this machine has no Xvfb, so no stand-in window was ever mapped, and it has NEVER been tried
on GNOME Wayland with eushell and a real WhatsApp or Signal window (the older "Open WhatsApp" pane stands on
the same calls and carries the same caveat). Never tried either: a real drop from a file manager or a browser;
a paste of the copied files into the real WhatsApp page or Signal; the system's file dialogs; eumeter really
answering `capture` and reading `use` over the socket (both ends are tested, each against a stand-in for the
other); a real export file from WhatsApp or Signal (the tests write made-up ones in the documented form); the
picture behind and the motion in a real window (drawn off-screen only). 

**One message on two devices is one (closed the same day, Jim: fold the two in eumeter).** A message that
reaches both the computer and the phone is two raw rows, one in each writer's sealed files, and both stay.
eumeter's views count it once: rows of different writers that name the same program and lie within a minute
and a half of each other are the same arrival, one row answering for one (`UseRows.folded`, eu-common; the
minute and a half is the one `HeldOnce` already uses for a clock that tells only the minute). It depends only on
which rows there are, never on the order they came in, so every device with the same files shows the same
figure. The computer applies it where it reads the files (`FamilyUseFiles.rows`); the phone, which showed only
its own eumessages' rows, now reads every writer's sealed days too (`FamilyUseSealed`), so a message heard only
on the computer is on the phone as well. Not folded: two messages from one program that reached only one device
each within that minute and a half would count as one; and a computer that was asleep hears a message when it
wakes, long after the phone did, and that one is still counted twice. Never tried between a real phone and a
real computer.

## Text across messages, and other languages (T28, 2026-12-29)

- **Selecting.** A conversation's list of messages is one selection
  (`EuSelectable` around the list, `shared/Words.kt`): it runs on from message
  to message, each copied on a line of its own; days, times, names, reactions
  and buttons are not part of it.
- **Translating** (`shared/Translated.kt`, both apps). eumessages has no
  translator, no language files and no new permission: it asks eumail, through
  the family's door (`translate`, `never`: docs/EUMAIL.md §3), so the engine
  and the 20 to 60 MB a language are there once. eumail's choice (translate,
  offer, leave), its languages and its "never" list are the rule here too.
  It works where an eumail with that door is installed, on the computer while
  eumail runs; otherwise nothing is shown.
  - The newest 40 messages that came in are looked at when a conversation is
    open and in front. A message with few words is told by its sender's others.
  - Under it: "Translated from German · Show original". Where eumail offers:
    one "Translate to English" under the newest, which goes for the
    conversation. "Never translate German" is among a tapped message's acts.
  - Kept with the message (column `trans`), so it is there at once the next
    time and goes with it; not shown once the sender changes the words.

## Notifications from eumessages itself

Unchanged switch ("eumessages delivers the notifications"). For texts while
eumessages is the SMS app it always notifies (nothing else would), with
quiet conversations staying quiet and rounds holding as usual. Failures
("a text didn't go", "a message didn't go through Signal") are lines in the
conversation's own notification.

## Read: one rule, said where it happens (2026-11-21)

Jim: *"it seems like its entirely opaque to users whether mark as read
applies within eumessages or to the other apps … make sure this is
intelligently designed."*

**The rule.** Reading in eumessages is reading. Every path below (opening, a
row's Mark read, the selection bar, Mark all read, eumessages' own
notification, the computer link) goes by one route per source
(`Reading.route`):

- **Our own clients are always told.** Text messages while eumessages is the
  SMS app (the phone's store), a linked Signal (a read receipt if the account
  sends them, plus a read sync to the person's other devices). eumessages *is*
  the app for these, so their unread lives here.
- **eumail is told** (seam `read` / `unread`, docs/EUMAIL.md §7) by Mark all read and a mail thread's own Mark read / Mark unread; an older eumail without the op is left as it is, said "this eumail can't mark mail yet".
  Opening a mail thread opens eumail itself, which reads it there.
- **Another app (WhatsApp, Telegram, …) is told only by its own "mark as
  read" button**, when its notification offers one and the person has turned
  on **the one setting**: "When you read here, also mark read in other apps"
  (Settings › Notification access; off by default). Pressing that button can
  show the other side the message as read: blue ticks are a social signal the
  person should choose. An app whose notification has no such button can't be
  told at all.
- **Whatever isn't told is said:** the chip after a read of several reads
  "12 marked read · also in Signal, eumail · WhatsApp stays unread there"; a
  conversation's Mark read / Mark unread carries a muted line ("Also in
  Signal", "Here only · WhatsApp stays unread there"); the thread keeps its
  line "Still unread in WhatsApp: reading here tells nobody. [Mark read
  there]".
- **A read of several waits 5 s for its Undo** (Mark all read, the selection
  bar's Mark read: `HeldReads`). Nothing leaves before the chip has gone, and
  an Undo in time means nothing ever left. Opening one conversation is not
  held: reading on opening is what a messenger is expected to do, and there is
  no Undo for opening.
- **Reading at the source comes back here** where eumessages can see it: an
  app's notification taken down by the app means read there, then read here
  (a take-down by euhome or the person is not a read). Signal's read sync
  from the person's other devices. eumail's threads are asked live. Not seen:
  texts read in another SMS app while eumessages is the SMS app (Android tells
  the SMS app nothing about that).

Desktop: reading on the computer tells the phone for what the phone carries
(the phone then follows its own rule above) and closes the desktop's
notifications for it. A program on the computer (Signal Desktop,
Thunderbird's notifications) is not told: "Signal stays unread there".
Mark all read / Mark read of several are held the same 5 s.

**The person's own messages, read by the other side (2026-12-17).** Under a
bubble of the person's own only what is known is said: "Arrived" / "Read"
from a linked Signal's receipts (with the time), and from WhatsApp's page's
ticks (no time: the page gives none, `WaPage.NO_CLOCK`); unknown says nothing,
never "not read". Texts (2026-12-18): Settings › Text messages › "Ask for
delivery reports" (off until switched on, as in other SMS apps) asks the
network for a report on each text's last part (`SmsDeliveredReceiver`,
`SmsRules.report`: GSM TP-Status, CDMA error class); delivered = "Arrived"
with the time the report came, and the phone's own text store gets the same
STATUS. Texts have no read receipts, so nothing says "Read".

### What each path does (audit, 2026-11-21; ✔ told, — not told)

| Path | Text messages (as SMS app) | Signal (linked) | WhatsApp & other notification apps | eumail | Held 5 s / Undo |
|---|---|---|---|---|---|
| Open a conversation (phone) | ✔ store marked read | ✔ receipt + read sync | ✔ only with the setting on and a "mark as read" button; else — (thread line says so) | opening a thread opens eumail, which reads it | no (as messengers do) |
| Reply from eumessages | read here (a reply means it was read); store: — | read here; Signal: — (no receipt on reply) | the app itself usually marks read on a reply through its notification | writing is eumail's | no |
| Mark all read (phone) | ✔ after 5 s | ✔ after 5 s | as opening, after 5 s; chip names what stays unread | ✔ after 5 s (seam v2); older eumail: — and said | **yes**, chip with Undo |
| Selection bar Mark read | ✔ after 5 s | ✔ after 5 s | as opening, after 5 s | ✔ after 5 s: threads are picked like any conversation (long press; desktop also Ctrl+click) | **yes** (2026-11-21; before: at once, no Undo) |
| Selection bar Mark unread | ✔ newest text unread | — | — | ✔ each thread's newest mail (`unread`); older eumail: said | no |
| A row's Mark read | ✔ at once | ✔ at once | as opening; muted line says which | ✔ desktop right-click menu ("Also in eumail"); phone: pick it, then Mark read (held, Undo) | no; line under it says where |
| A row's Mark unread | ✔ newest text unread in the store | — (Signal has no unread to tell) | — | ✔ the thread's newest mail unread (`unread`) | no; "Here only" / "Also in Text messages" / "Also in eumail" |
| "Mark read in WhatsApp" (row › More, thread line) | | | ✔ presses the app's button, whatever the setting | | no |
| eumessages' own notification › Mark read | ✔ | ✔ | ✔ where offered (the press means the app too) | | no |
| Read on the computer (desktop open / Mark read) | phone told → phone's rule | phone told → phone's rule | phone told → phone's rule; desktop notification closed | — | Mark all read / several: yes |
| Read in the source app → eumessages | — (not seen as SMS app); via the SMS app's notification when eumessages isn't it | ✔ read sync | ✔ when the app takes its notification down | ✔ live | |

## Dependencies added to :eumessages (2026-11-20)

| Dependency | License | Why |
|---|---|---|
| `org.signal:libsignal-android:0.108.3` (+ `libsignal-client`, its kotlin-stdlib 2.2.20, kotlinx-coroutines 1.10.2) | AGPL-3.0 (stdlib/coroutines Apache-2.0) | Signal S1 |
| `com.android.tools:desugar_jdk_libs:2.1.5` | GPL-2.0 with Classpath Exception | libsignal-android requires core library desugaring |
| `com.google.zxing:core:3.5.3` | Apache-2.0 | the linking QR code (same as eusync) |
| `androidx.work:work-runtime-ktx` (repo's version) | Apache-2.0 | the 15-minute Signal fetch |
| test: `org.signal:libsignal-client:0.108.3` | AGPL-3.0 | libsignal on the JVM for offline tests |

Build notes: Signal's own Maven repository added in `settings.gradle.kts`
for the `org.signal` group only; `-Xskip-metadata-version-check` in
:eumessages (libsignal's Kotlin is 2.2, the repo's 2.0.21); libsignal's
desktop native libraries excluded from the APK; ABIs limited to arm64-v8a
and x86_64.

## Calls (Jim, 2026-11-26)

Calls are routed, never carried: eumessages shows a call (incoming, missed, a Discord voice channel and who is in it) and
takes the person there at one tap — WhatsApp to start or answer a call, Signal the same, Discord to the channel. No calling
inside eumessages. A future **euphone** would take calling on if anything ever needs it (a heavy build with its own
complications).
