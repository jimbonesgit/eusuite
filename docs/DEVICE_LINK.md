# The device link as a family piece (plan 2026-11-18; L0–L3 built 2026-12-02)

INTEGRATION.md §5.5, which Jim marked "very good idea, worth doing".
Jim, 2026-12-02: "build out this bluetooth stuff sounds very potentially
useful. clipboard do what makes sense to you to start and ill evaluate."
L0–L3 are built and tested off the device (§7). Jim linked his own phone and
computer over real Bluetooth on 2026-12-23 ("mostly works"); what that first
try showed, and what was changed for it, is §6 "After the first real try". Points that need Jim's decision are marked **(sign-off)**.

## 1. What exists

eumessages joins the phone to one computer over Bluetooth. It is the only
channel the family has that works with no network at all.

- **Phone** (`eumessages/…/Link.kt`). The phone connects (RFCOMM, service
  `9ae33b5c-…`) to the one paired computer the person chose. It tries when
  there is something to tell, when the computer comes into reach (ACL
  connected), and when the app opens, at most once every 30 seconds. It holds
  `BLUETOOTH_CONNECT`, and only that.
- **Computer** (`eumessages-desktop/…/Link.kt`). The computer listens through
  a small Python helper (`resources/link.py`, using BlueZ) and talks to it
  through the helper's pipes. The `Wire` interface keeps the logic testable.
- **Wire**: one JSON object per line. The messages are `hello`, `since`,
  `msg`, `state`, `send`/`sent`, `read` and `face`. `epoch` and `id` mean a
  reconnect brings only what is new.
- **Trust**: the Bluetooth pairing the person made themselves, which also
  encrypts the link. Each end answers only its chosen peer, and the link is
  off unless asked for.

Everything on the wire today is about messages, and only eumessages can
speak on it.

## 2. What it should become

**One link per phone–computer pair, used by every family app.** The link has
one owner on each device. Every other app reaches it the way it reaches
anything else in the family:
- on the phone, through `FAMILY_SEAM`;
- on the computer, through the family socket (`eu-desk`).

No second app asks for Bluetooth.

| Channel | From → to | What it carries | Who uses it |
|---|---|---|---|
| `msg` (today) | both ways | messages, replies, read marks, faces | eumessages |
| `open` | both ways | a family link or a web address, to open on the other device | every app's "Open on computer / phone" |
| `clip` | both ways | text the person **chose** to send (never read in the background) | a tray item, a quick-settings tile, the share sheet |
| `file` | both ways | one file in chunks, with a checksum, resumable, size cap | eufiles "Send to…", eumessages media |
| `code` | phone → computer | a one-time code eumessages saw arrive (§5.4) | eubrowser's fill, beside eusafe's |
| `unlock` | computer → phone → computer | "unlock eusafe on the computer": the phone asks for a fingerprint and answers with a key share | eusafe |
| `sync` | both ways | an eusync pass between the two devices, with no server | eusync |

## 3. Shape

- **Frames.** Today's lines stay as they are. A frame of any other channel
  carries `"ch"`. `hello` gains `"v": 2` and the list of channels each end
  has switched on. A v1 peer, which sends no `ch`, is plain `msg`, so
  nothing old breaks. The framing, chunking and checksums go into
  `eu-common` as pure code (`LinkFrames`) and are tested both ways, as
  `CarryJournal` is.
- **Switches.** Each channel is a switch, and it must be on at **both** ends
  before it carries anything. Open, Clipboard and Files are on once the two are
  linked (2026-12-29); the others start off. The link's settings
  page lists them, in the same neutral tone the family's other settings use.
- **Fairness.** One reader and one writer per link. A `file` transfer is cut
  into small frames, so a message never waits behind a large file.
- **Sizes.** `file` is capped (proposed: 50 MB) and refuses anything larger
  with a reason. Anything bigger goes by eusync's carrier.
- **Trust, later.** Once eusafe's recovery phrase is the family's pairing
  identity (§5.11), `hello` can prove that both ends belong to the same
  person, beyond the Bluetooth pairing. `unlock` and `sync` wait for that
  proof.

## 4. Stages

| Stage | What | Size | Waits on |
|---|---|---|---|
| L0 | `LinkFrames` in eu-common; hello v2; the owner's seam and socket doors `link.send(ch, …)`; `msg` reworked on top, wire unchanged | M | the owner decision (§5) |
| L1 | `open` and `clip`: "Open on computer" in eumeter, eufiles, euweather, eumaps; a tray item and quick tile that send what the person chose | S | L0 |
| L2 | `file`: eufiles "Send to computer / phone", landing in a chosen folder | M | L0 |
| L3 | `code`: a one-time code shown on the phone is offered to the computer's fill | S | L0, §5.4 |
| L4 | `unlock`: eusafe on the computer unlocked with the phone's fingerprint | M–L | L0, eusafe's key seam |
| L5 | `sync`: eusync's mirror between the two devices with no server, with the link as the remote | L | L0, the carrier |

L1 alone is useful: it gives the "send it to my other device" people ask for
(INTEGRATION.md §8, wish 12) with no cloud.

## 5. Decisions for Jim

1. **Who owns the link on each device.** Jim, 2026-11-18: not
   eumessages, since not every user has it; a new "eupair" is acceptable
   (mark: a phone and a laptop joined by the family's dots) but may not be
   needed. **Decided 2026-11-18 (Jim): eusync owns it** — "that makes perfect sense".
   - Moving things between the person's devices is already eusync's whole
     job: the link becomes its third carrier, beside Drive and WebDAV.
   - Stage L5 (a sync with no server) is eusync's own work anyway.
   - eusync is opt-in and never pushed, so someone who wants only the
     nearby link turns eusync on with no account at all ("nearby only").
   - The cost: eusync has internet, so things sent over Bluetooth pass
     through an app that could also reach the network. eusync already holds
     the record and, later, eusafe's secrets, so this adds no new trust.
   - eumessages keeps its own v1 link as a fallback while eusync is absent,
     and moves onto eusync's link when eusync is present.
   - eupair stays the answer if Jim prefers the link apart from anything
     with internet.
2. **Clipboard: only what is chosen (recommended), or followed
   automatically?** Android lets an app read the clipboard only while it is
   in front, so "following" would never work reliably on the phone anyway.
3. **One computer, or several?** Today it is one. Several means a peer list
   and a choice on every send. Recommended: one, until the need shows.

## 6. As built (2026-12-02)

### Status per stage

| Stage | State | Where |
|---|---|---|
| L0 | **Built, tested off the device.** One engine for both ends: `eu-common` `LinkFrames` (words, sizes, line reader), `LinkCrypto` (§6 below), `LinkHome` (what each end keeps), `LinkSession` (hello, pairing, switches, the fair writer, files), `LinkFamily` (the words apps use). eusync owns the link on both devices: phone `eusync/…/nearby/` (Bluetooth client, a foreground service while there is a link to hold, the seam), computer `eusync-desktop/…/nearby/` (the BlueZ helper `nearby-link.py`, the family socket). Apps reach it through eu-seam `EuNearby` and eu-desk `DeskNearby`. eumessages rides the `msg` channel whenever eusync's Nearby is on, and uses its own v1 link exactly as before when it isn't. | |
| L1 `open`, `clip` | **Built.** Phone: share sheet "Send to computer" (a lone link: "Open on …" or "Copy on …"; other text: clipboard), the quick-settings tile "Send clipboard to computer", "On your computer" in a note's *Add a window* (eumeter), "Open on computer" in a place's menu (euweather) and on a place's card (eumaps, Android app). Computer: tray "Send clipboard to phone", the launcher's right-click "Send clipboard to phone" (`eusync --send-clipboard`), "Open on phone" in eubrowser's app menu and Tools. | |
| L2 `file` | **Built.** Chunked (12 KB parts), SHA-256 checked end to end, resumable across a dropped connection, 50 MB cap (refused with a reason before anything is kept). Phone: share sheet "Send to computer" for files and photos, "Send to computer" in eufiles' menus. Computer: tray "Send a file to phone…", "Send to phone" in eufiles' menus, `eusync --send-file <paths>`. Lands in Downloads › From phone (computer) and Download › From computer (phone), with a notification that opens it. | |
| L3 `code` | **Built.** eumessages finds a one-time code in a fresh incoming message (`eu-common` `OneTimeCode`: the message must say it is a code) and sends it, only when the channel is on at both ends. On the computer eusync keeps it 5 minutes, in memory only; eubrowser offers "Code from your phone: …" under a code box (with or without eusafe's filling on). | |
| L4 `unlock`, L5 `sync` | **Not built**, as decided: they wait for eusafe's identity proof. The channel names are reserved (`LinkFrames.LATER`), refused on the wire, and the place to add them is `LinkSession.sealedLocked` (a channel is one `when` branch) plus a switch in each Nearby page. | |

### After the first real try (Jim, 2026-12-23)

- **"'nearby' is the one and only option nested in 'nearby'".** On the
  computer, Settings › Nearby opened a page whose one card was headed Nearby
  again; on the phone the group held a heading Nearby over one row Nearby
  that led to the page. Both are the page itself now: `NearbySettingsPage`
  (computer; `NearbySection` has no heading of its own, under the welcome
  page's fold either) and `NearbyBody` (phone; `NearbyScreen` is the same
  cards under a bar, for the welcome page's line and a notification).
  Search finds the page by its switches, not by its own name twice.
- **"explain to users at the switches how one would use them".** Each
  switch's words are `LinkFrames.about(ch, phone)`: where to press on which
  device and what then happens on the other, one line per direction, only
  ways in that exist. What exists, per channel:

  | Channel | Phone → computer | Computer → phone |
  |---|---|---|
  | Open | Share › Send to computer on a page (it opens at once; with Clipboard on too, a choice: open or copy); Open on computer in euweather and eumaps; "On your computer" in a note's Add a window (eumeter) | eubrowser ≡ › Open on phone (a notification, opened by a tap). No other app on the computer has a way in yet |
  | Clipboard | Share › Send to computer on selected text; the quick-settings tile | eusync's tray › Send clipboard to phone; the button on the Nearby page; the launcher's right-click; `eusync --send-clipboard` |
  | Files | Share › Send to computer; eufiles › a file's menu › Send to computer | tray › Send a file to phone…; the button on the Nearby page; eufiles › Send to phone; `eusync --send-file` |
  | Messages | eumessages on both, nothing to press | the same |
  | One-time codes | eumessages sees the code arrive | no direction back: the computer only receives (eubrowser's code box) |

- **"share photo on mobile i dont see send to computer".** Read, not
  reproduced: the entry was declared rightly (`SendActivity`, exported, SEND
  and SEND_MULTIPLE of any type, label "Send to computer", never disabled),
  so it was in the sheet, among every app that takes a share and where
  Android ranks an app never shared to: far along the row, or under More.
  Nothing said where to look. Now: (1) while Nearby is on and a computer is
  chosen, eusync publishes a sharing shortcut (`NearbyLink.shareTarget`,
  `res/xml/shortcuts.xml`), so the computer stands by its name, with
  eusync's icon, among the direct targets at the top of the sheet; (2) the
  Files switch and the guide say both places. **Seen on a stock emulator
  (Android 17 image, 2026-12-24)**, sharing a made-up picture from the
  Photos viewer: the computer by its name with eusync's icon alone in the
  top row, and among the apps a tile that reads **eusync** with "Send to
  co…" cut short under it, which is the likeliest reason it was not seen;
  the words at the switch and in the guide now say "eusync". Not seen on a
  Samsung: its sheet draws both rows its own way and shows direct targets
  only with "Show contacts when sharing content" on.
- **Nothing paired.** The page says to pair the two in the system's
  Bluetooth settings first, with **Open Bluetooth settings**: the phone's
  own settings (`Settings.ACTION_BLUETOOTH_SETTINGS`, no permission); on the
  computer the session's own desktop's page (`eu-desk` `BluetoothSettings`:
  GNOME, KDE, Budgie, COSMIC by XDG_CURRENT_DESKTOP, else blueman or
  blueberry when installed; none found: the words without the button), and
  **Look again**. The phone reads its list again when the person comes back.
- **The codes were only on eusync's first page** (the computer), so Jim,
  sitting in Settings › Nearby, confirmed on the phone and never saw them on
  the computer. They are on the settings page too, eusync's window comes
  forward when they arrive (`NearbyDesk.pairing` → `showWindow`), and only
  one card can draw at a time. On the phone the codes are the first card of
  the page; with eusync in front on another page the Nearby page takes its
  place; with eusync not in front the notice is on a channel of its own that
  may come over what is in front ("Pairing code to confirm").

### The changes, not the state (Jim, 2026-12-25)

"When Bluetooth connection out of range don't need permanent notif, once
that its gone is enough then until reconnected don't need notif, only the
changes not the state."

**What the phone says.** `NearbyNews` is the rule, plain Kotlin and tested:

| What happens | What is shown |
|---|---|
| Linked | the standing notice, as before (see below) |
| Out of range, or the computer off | after a minute the standing notice goes, and one quiet notice: "<computer> went out of range". It can be swiped away and goes by itself after ten minutes. Then nothing |
| Back | one quiet notice, "<computer> is connected again", in the same place and with the same end; only if "went out of range" was said |
| Away for less than a minute | nothing, either way. Within half an hour of a "went out of range" the grace is five minutes, so the edge of the room is no stream |
| Bluetooth off, its permission taken back, the pairing removed, Nearby off, another computer chosen, the key forgotten | nothing: the person did it |
| The phone restarted, or eusync updated, while out of range | nothing new; "is connected again" still comes |
| Restarted or updated while linked, and then out of range | "went out of range" once, at the next try |

The two have a channel of their own, "Computer gone or back". A page, a
file, a pairing code and copied text are said as before, and the Nearby page
always shows the true state (while it is looked at it tries the computer
itself, every half minute).

**How the link comes back with nothing running.** `NearbyService` now runs
from a connection until its grace has passed, not for as long as Nearby is
on. Then:

1. *The computer's knock*, every 25 seconds while it waits. Android gives
   ACL_CONNECTED to a receiver named in the manifest though the app is not
   running, and lets an app start a foreground service for a moment after it
   (`PowerExemptionManager.REASON_BLUETOOTH_BROADCAST`), so the service is
   started before the try and ends with it when nothing came of it.
2. *The phone's own try* (`NearbyRetry`, WorkManager, every quarter of an
   hour: the shortest Android allows; put off in deep sleep). A job may not
   start such a service, but a link it makes raises the same broadcast.
3. A restart, an update, eusync opened, something sent.

Not covered by any of these, as before: eusync force-stopped, or set to
"Restricted" in the phone's battery settings.

**While linked the standing notice stays**, for now. Android ties holding a
link to it:
- An ordinary service, or none: Android puts a background app to sleep
  shortly after it leaves the screen (seen on the emulator: frozen within a
  minute and a half). The link then looks up and nothing is read from it:
  copied text and files wait, and the drop is not noticed.
- WorkManager: at most ten minutes at a time.
- `CompanionDeviceManager` (Android 12 and later) is the way Android offers:
  the system itself keeps eusync awake while the computer is connected, with
  no notice. It needs one more permission,
  REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE, and Android's own question,
  once, to link eusync with the computer. Not built.
- Without any change: hold the notice and switch its category "Nearby link"
  off. The link goes on and the notice is gone; the changes have their own
  category. Seen on the emulator (Android 17): the service still held, the
  app awake, nothing in the shade. **Chosen (Jim, 2026-12-26):** the Nearby
  page has the card "The notice while linked", which says so and whose button
  opens that category's page in Android's settings (`NearbyNotice`).

**Proved on an emulator** (Android 17 image, 2026-12-26, airplane mode), by a
trial build never committed in which a local socket stood for Bluetooth and a
broadcast from the shell, with Android's own ten-second exemption, for the
knock: a knock with the process dead links and the service runs; away 30 s
nothing, away 80 s the service and its notice gone and one notice said; a
short break silent; Bluetooth off silent and the notice gone at once; updated
and restarted while away nothing, and "is connected again" on the next knock;
a job with the process dead links, is refused the service ("Background
started FGS: Disallowed"), and the next broadcast starts it. **Not proved:**
real Bluetooth, the real knock's exemption, and a Samsung's own battery rules.

The computer's side was read for the same fault: it posts a notice for a
clip, a file and a pairing, never for the link's state; that is in the tray
menu and on the page. eusync's other standing notice, "carrying your record",
lasts only as long as the sync it belongs to.

### The phone's sound and calls stay on the phone (Jim, 2026-12-23)

"with phone computer bluetooth connected following prompts, audio went from
phone to comp, even for like a phone call. unexpected behaviour like that is
bad ofc."

**What happened** (from how the parts work; not measured on his devices). Our
link is one serial service and never carries sound. But step 1 is a pairing
in the system's Bluetooth settings, and a Linux desktop's sound service
(PipeWire with WirePlumber, on BlueZ) by default offers a paired phone two
more things: to be its speaker (A2DP sink) and its hands-free set (HFP/HSP).
Android connects every profile a newly paired device offers, each time the
two meet, and then sends media and call sound there. Our helper's knock
(which brings the two together every 25 seconds while unlinked) made that
meeting happen often.

**Sure of:** an Android app holding only BLUETOOTH_CONNECT cannot change a
paired device's "Calls" and "Audio" switches (that takes a privileged
permission), so the phone's side can only be said to the person, not done.
BlueZ lets the session's user close one profile of one device
(`org.bluez.Device1.DisconnectProfile(uuid)`), with no system configuration.
**Not sure of, never run against a real adapter:** that BlueZ files the
hands-free connection PipeWire holds under the phone's audio-gateway UUID as
it does the music one; how quickly a given phone reconnects after being
closed; LE Audio, which this does not name.

**What eusync does.** A switch on the computer's Nearby page, **Play the
phone's sound and calls through this computer**, off as it starts
(`LinkHome.phoneAudio`). While it is off, and for as long as the helper runs
(Nearby on, that phone chosen), `nearby-link.py` `AudioGuard` asks BlueZ to
close three connections **of the chosen phone's own object only**: A2DP
source (its music), hands-free and headset audio gateway (its calls). It
does so when the phone connects, when a sound stream of that phone appears,
and every four seconds while the phone is connected (calls leave no object
to hear of). A moment of sound may reach the computer first. Switched on,
it closes nothing more; the phone connects again by itself or from its
Bluetooth settings. Nothing is written: no BlueZ setting, no PipeWire or
WirePlumber configuration, no trust or block flag. Nearby switched off,
another phone chosen, or eusync closed: the helper is gone and with it
everything it did, which is also the limit, said at the switch: **with
eusync closed the phone's sound goes to the computer again**. For good it is
switched off on the phone (Samsung: Settings › Connections › Bluetooth › the
gear beside the computer › Calls and Audio off); the phone's Nearby page
says so with a button to those settings, and the guide makes it a step.

**Headphones that know both devices (multipoint), both with Bluetooth on.**
Our link is a connection between phone and computer; the headphones hold
their own two, one to each. The guard names the phone's object on the
computer and nothing else, so no state of the switch changes a connection of
the headphones, on either device (tested: a second device connecting and
playing is never named).
- Switch **off** (the default): the phone's sound never leaves the phone by
  way of the computer. A call on the phone goes phone → headphones; music on
  the computer goes computer → headphones; which of the two the headphones
  play when both sound is the headphones' own rule (most let a call take
  over and give the music back after), as it was before our link existed.
- Switch **on**: the phone now has two places to send sound, the headphones
  and the computer, and picks one itself (often the one connected last). If
  it picks the computer, a call or the phone's music goes phone → computer,
  and the computer plays it wherever its own sound goes, which may be the
  same headphones: two hops, and for a call the computer's microphone. That
  is what the switch says it does; it is for a person with no headphones on
  the phone.
- **Cannot be known without his headset:** which device it prefers when both
  play, whether it hands a call over cleanly, and whether his phone, with
  the computer closed by the guard every few seconds, ever shows it as the
  active sound device for a moment (the guard closes it, the phone then
  falls back to the headphones; a short gap in the sound would be the sign).

### The clipboard (Jim: "do what makes sense to you to start")

- **Only what the person sends.** Nothing reads the clipboard in the
  background, on either device; there is no "follow".
- Phone → computer: the quick-settings tile "Send clipboard to computer"
  (it opens an invisible window for a moment, because Android lets an app
  read the clipboard only while it has focus), or Share › "Send to
  computer" from any app's text.
- Computer → phone: the tray's "Send clipboard to phone", or the launcher's
  right-click action. A keyboard shortcut is one step for the person: GNOME
  Settings › Keyboard › Custom Shortcuts, command
  `/opt/eusync/bin/eusync --send-clipboard`. We write nothing into GNOME's
  settings ourselves.
- The receiver puts it on its clipboard and shows one quiet notification,
  "Copied from <device>", with the first line.
- **Text only for now.** Images could follow as a `clip` frame that names a
  `file` transfer (`{ch:clip, image:<file id>, mime}`): the picture rides
  the file channel (chunked, checked) and the receiver puts it on the
  clipboard as an image once it has arrived (Android: a content URI from
  eusync's provider; GNOME: `image/png` on the AWT clipboard).

### Security

- **Today's floor stays:** the Bluetooth pairing the person made, which also
  encrypts the radio link, and each end answers only its chosen device.
- **Added, at the app layer, with platform crypto only** (Android 8+ and
  JDK 17 both have it; `LinkCrypto`):
  - each end makes an identity key (P-256) once;
  - **first link:** the two exchange keys by commit-and-reveal (the phone
    commits to its key and a random value before it sees the computer's),
    and both screens show the **same six-digit code**; the person confirms
    on both, and only then does each end keep the other's key. A device in
    the middle gets one guess in a million;
  - **every connection:** fresh ephemeral keys; the session keys come from
    both the ephemeral and the identity keys (HKDF-SHA256), so only the two
    paired devices can make them, and an identity key stolen later doesn't
    open recorded sessions;
  - **every frame** after the greeting is sealed with AES-256-GCM, one key
    per direction, the nonce a counter: a frame changed, replayed, dropped
    or reordered fails to open and the connection is closed;
  - a new device, or a changed key, means a new code to confirm; the old
    key stays until then ("Forget …'s key" clears it on purpose).
- **Limits, said plainly:** the identity key is kept in eusync's private
  files (the phone's Keystore can't do ECDH below Android 12, so it isn't
  used); an older eumessages at the other end (v1) is spoken to in plain
  lines, messages only, exactly as before (Bluetooth's own encryption
  alone).

### What an app on the phone can make the computer do (2026-12-23)

The link itself is sealed between the two devices, but its ways in on the
phone are not all behind the family's signature. Read as someone who has
got an ordinary app onto the phone and has it in front:

| Way in | Who can reach it | What it could do | Now |
|---|---|---|---|
| `SendActivity` ("Send to computer"), exported, as a share target must be | **any app in front** (Android lets an app start another's exported window from the foreground) | **open**: with only Open switched on, a lone link opened in the computer's browser **at once, with nothing asked**: pages of the app's choosing opened on the computer, seen on the phone only as a toast | **Closed.** A link that would open is always asked about first, "Open this on <computer>?", with the address in full; nothing leaves the phone before the press (`NearbyShare.asksFirst`) |
| | | **clipboard**: text put on the computer's clipboard (at most `CLIP_CAP`), replacing what was there | **As it was, by decision** (text goes without a question). Seen each time: a toast on the phone, and "Copied from <phone>" with the first line on the computer. What stays possible: a paste on the computer, soon after, of something the person did not copy. Only with Clipboard on at both ends |
| | | **files**: a file into Downloads › From phone | **As it was.** Never opened or run by us; the name is made safe, nothing is written over, 50 MB each, a notice each. What stays possible: unwanted files in that one folder |
| | | **files read with eusync's own rights**: the app names a path (`file:`) inside eusync's private folder, or a family app's door, and eusync reads it and sends it: the link's identity key or the cloud sign-in would have landed in a plain folder on the computer | **Closed.** Only `content:` addresses handed over by another app are read; never a path, never eusync's own providers, never a family door (`NearbyShare.readable`) |
| | | **codes, messages** | not reachable from here |
| The family door (`linkSend`, `linkStatus`) | apps signed with the family's key (`FAMILY_SEAM`) | open and clipboard for any family app; `msg` and `code` for eumessages alone; no files | unchanged |
| `ClipActivity` | not exported: only the tile | | unchanged |
| `NearbyTile`, `NearbyReceiver` | the system only (the tile's bind permission; broadcasts only Android may send) | | unchanged |
| A text message from anyone | whoever can send the phone a message that says it is a code | "Code from your phone: …" **offered** under a code box in eubrowser for five minutes; never filled without a click | unchanged; written here so it is known |

**The computer trusts nothing the phone says about an address.** Both ends
ask one gate, `LinkFrames.openTarget`, when sending and again when
receiving, and the computer once more at the last step before a program is
started (`Nearby.RealPorts.open`). Only: a web address (http or https) with a
host, nothing before the host that could pass for one (`user@`), no space,
control character or line break, at most 8000 characters; or a well-formed
family link to an app of the family. Never `file:`, `javascript:`, `data:`,
`intent:`, `content:` or any other scheme, and what is opened is exactly the
checked text, trimmed. On the phone a page from the computer is a
notification, never opened by itself, and it shows the address under the
title the computer gave (the title is the sender's word). Tested with
hostile addresses: `eu-common` `LinkOpenGateTest`, and through the link in
`NearbyDeskTest` (a phone engine sending them raw).
**Not looked at:** what every family app does with every kind of family
link it is handed (`eu://<app>/…` reaches that app's own "open"). A
lookalike host in another alphabet passes, as it does in any browser: the
confirming step shows the address in full so the person can read it.

### The rule between eusync and eumessages

Whenever eusync's Nearby is on, eumessages' own link stands down on that
device (both would claim the same Bluetooth service) and messages ride
eusync's `msg` channel, if it is switched on there; eumessages' settings say
which. eusync absent or its Nearby off: eumessages' own link, unchanged.
A phone with eusync talks to a computer with only eumessages (and the other
way round): the newer end notices the older one and speaks messages only.

## 7. Tested, and what only real hardware can prove

- `eu-common` `LinkSessionTest` (both ends over a real local socket pair,
  the same byte stream RFCOMM gives): open, clipboard and files are on once linked, the others off; pairing pins
  both keys and the next connection needs no code; codes that don't match
  keep nothing; a stranger's key means a new code; each channel carries only
  when on at both ends; messages both ways in v1 words; a file arrives whole
  and checked; over 50 MB is refused; a message arrives while a 6 MB file is
  still going; a transfer cut after 30 parts carries on from where it
  stopped; a changed line closes the connection; a v1 phone is heard as
  messages only (and not at all with Messages off); a phone facing a v1
  computer speaks plain messages after its silence. `OneTimeCodeTest`.
- `eusync-desktop` `NearbyDeskTest`: the computer end (helper stand-in)
  against the phone's engine: off by default, pairing (the window is asked
  forward once), every channel lands (clipboard, opener, downloads folder,
  eumessages stand-in), the socket ops; and the settings page drawn with no
  window: the codes on it once (with a second card beside it), confirmed by
  a press there, gone when linked; no heading Nearby; each switch's words;
  with nothing paired, the button and Look again; the sound switch (off
  from the start, told to the helper, kept); and the helper's `AudioGuard`
  run by python3 against a stand-in for BlueZ: only the chosen phone, only
  its three sound connections, nothing while switched on or away. `eu-desk`
  `BluetoothSettingsTest`: each desktop's own page, never another's.
- `eumessages-desktop` `LinkThroughEusyncTest`: riding eusync, swapping
  live, lines both ways, up/down.
- `eusync` `NearbyShareTest`: what shared text becomes; a page that would
  open is always asked about, text never; only `content:` handed over by
  another app is read; every paired device offered, computers first, in
  Android's own order.
- **On an emulator (2026-12-24, a debug build, the family's other apps taken
  off it for the run, its network cut off):** the Nearby page from the
  welcome line: the link switch, with nothing paired the words and **Open
  Bluetooth settings** (which opens Android's Connected devices), each
  switch's how-to text read off the screen, the sound card; with a chosen
  computer written into the app's own file (an emulator has no Bluetooth
  peer to pair with): the sharing shortcut published and shown in the real
  share sheet, a picture shared to it queued for the computer, "Open this
  on Test computer?" with the address in full for a shared page, text gone
  without a question, and a path into eusync's own folder refused ("Those
  files could not be read."). No crash in the log. **Not shown by an
  emulator:** a paired device in the list, the codes, anything arriving,
  the notice channels, the tile; and Settings › Nearby itself was not
  reached (eusync's settings need a record set up), only the same cards
  under the welcome page's line.
- **Only real hardware proves:** that the guard really keeps the phone's
  sound and calls on the phone (BlueZ closing what PipeWire holds, the
  phone's reconnecting); BlueZ registering the service and the
  RFCOMM connection; the computer's knock waking the phone; Android's
  foreground service and its start from a knock; the clipboard tile on
  Android 14+; the AWT clipboard under Wayland; MediaStore's Download
  folder; the tray items in GNOME; eubrowser's code row on a real page.

## 8. How to try it (Jim)

**Install.** Computer: `./install-desktop.sh eusync eumessages eufiles eubrowser`.
Phone: `./install-phone.sh eusync eumessages eufiles euweather eumaps eumeter`
(eumeter only for "On your computer" in a note; eumessages for messages and codes).

1. Pair the phone and the computer once, in each one's Bluetooth settings (if not already).
2. **Computer:** open eusync from the tray (Show / hide window) › Settings › Nearby
   (with nothing set up: the welcome page's "Nearby: this computer and your phone").
   Turn on "Link with your phone" and click your phone's name.
3. **Phone:** open eusync › gear › Open settings › Nearby (with nothing set up: the
   welcome page's last line, "Nearby: link this phone with your computer over
   Bluetooth"). Turn on "Link with your computer", allow Nearby devices and
   notifications, tap your computer's name.
4. Both screens show six digits. If they are the same, tap "Same code on the
   computer" on the phone and click "Same code" on the computer.
5. Open on the other device, Clipboard and Files are on now. Messages and
   One-time codes: switch them on at **both** ends if you want them.
6. Try:
   - phone, any browser › Share › **Send to computer** › Open on <computer>;
   - phone, select text › **To computer** in the menu beside Copy: it is on the computer's clipboard;
   - phone, copy text › quick settings (edit tiles once, add **Send clipboard to
     computer**) › tap it: "Copied from <phone>" on the computer;
   - computer, copy text › tray › **Send clipboard to phone**: "Copied from <computer>" on the phone;
   - phone, Gallery or Photos › Share › the computer's name at the top, or **Send to computer** among the apps
     (slide the row along or press More): Downloads › From phone, with a notification;
   - computer, tray › **Send a file to phone…** (or eufiles › a file's menu › Send to phone):
     Download › From computer, with a notification;
   - eubrowser › ≡ › **Open on phone**: a notification on the phone opens the page;
   - euweather › a place's menu › **Open on computer**; eumaps › a place's card › the open-in-new
     button; eumeter › a note › Add a window › **On your computer**;
   - a sign-in code by SMS: in eubrowser click the site's code box › "Code from your phone: …".

## 9. L4: the computer's eusafe opened by the phone's fingerprint (design v2, 2026-12-21)

Jim, 2026-12-21: "first test of desktop-mobile Bluetooth link and potentially using that to unlock desktop thru
phone fingerprint if can be done sufficiently safely." Design v1 was reviewed by two hostile reviewers and their
verifiers the same day: the shape held, five holes did not (asks not signed by the computer, nothing proving the person
is at the computer, rotation trusting acks, an enrolment signature without label or binding, the phone's keystore
details left open). v2 below closes them.

### 9.1 What the person sees

- **Once, on the computer** (eusafe open, Settings › This computer › **Unlock with your phone**): the computer shows a
  name for itself (editable) and asks the phone. The phone's eusafe (opened by its own PIN or finger) shows
  "Let eusafe on <name> be opened with this phone's fingerprint?", and the fingerprint confirms. The computer then says
  "Your phone opens eusafe here".
- **Each time**, on the computer's locked page: **Unlock with your phone** (only after a click; never sent by itself).
  The page shows a two-digit number and "Asked on your phone…". The phone's notification "Unlock eusafe on the
  computer?" (no name on the lock screen) opens eusafe, which shows the computer's name as it was set up, three numbers,
  and "Only if you are at that computer right now". The right number, then the fingerprint, and the computer opens.
  The passphrase stays and works as before.
- **Said plainly when it can't:** "Your phone isn't linked right now", "Unlock is off in eusync's Nearby on one side",
  "Declined on your phone", "No answer from your phone", "Your phone's fingerprints changed: unlock with the
  passphrase, then turn it on again". After a refusal or a wrong number, the phone ignores that computer for 10
  minutes; "This wasn't me" on the phone turns it off for that computer until it is set up again there.
- **Stop:** on the computer (works without the phone: a lost phone), and on the phone (Settings › This phone ›
  The computer it opens › Forget; works without the computer). Both delete everything of that pairing.
- Needs: eusync's Nearby linked with **Unlock** on at both ends (off by default), the same vault on both, and a strong
  (class 3) fingerprint on the phone; without one it is not offered, and the reason is shown.
- **One computer and one phone** for now (the link has one peer); a second enrolment is refused, not half-supported.

### 9.2 Keys and messages

- **What it protects is the 24 words' secret** (the computer's passphrase wrap seals the same; §9 never claims less).
- **The computer** keeps, in its own `device.json` (never synced): an Ed25519 **ask key Kc** made at enrolment, the
  enrolment (ids, the phone's RSA public key, the name, the link peer's identity), and at most **two wraps** of the
  root, generations g and g+1, each `AES-256-GCM(HKDF(W_g, salt = enrolment id, "eusafe phone unlock wrap v1"))` with
  AAD = label ‖ enrolment id ‖ computer deviceId ‖ keyId ‖ g. It keeps the highest generation it has accepted and refuses
  any lower.
- **The phone** keeps, in eusafe's own files: the enrolment (ids, Kc's public key, the name, the link peer's identity)
  and up to two W ciphertexts by generation, each RSA-OAEP to a keystore key of its own alias
  `eusafe.phoneunlock.<enrolment id>`: RSA 3072, PURPOSE_DECRYPT, OAEP with SHA-256 and MGF1-SHA-1 (stated explicitly
  on both ends: older Android allows MGF1-SHA-1 only), user authentication for every use, BIOMETRIC_STRONG only
  (never the screen PIN), invalidated by a new fingerprint, unlocked device required. Decryption only through
  BiometricPrompt with the cipher as its CryptoObject. The OAEP plaintext is W ‖ g ‖ enrolment id ‖ keyId, checked after
  decryption.
- **Enrolment** (computer unlocked; phone's eusafe unlocked): computer → phone `enrol-ask {enrolment id, challenge
  (32 random, 2 minutes), computer deviceId, keyId, name, Kc_pub, link identity}` signed with **share-ed25519** under
  label `eusafe-phone-unlock computer v1`. The phone checks it against its own share key (same words), shows the name,
  takes the fingerprint, makes the keystore key, and answers `enrol-key {RSA SPKI, phone deviceId, challenge}` signed
  with share-ed25519 under `eusafe-phone-unlock phone v1`. The computer checks it, makes W_1, wraps, sends
  `enrol-w {g = 1, RSA-OAEP(W_1 ‖ 1 ‖ ids)}` signed by Kc. Only two holders of this vault can enrol; nothing in between
  can swap a key. A forgotten phone's RSA key fingerprint is kept on the computer and refused for good.
- **An ask** (computer locked): `ask {enrolment id, ask id, nonce, one-time X25519 public key, every generation it still accepts (newest last; naming only the newest locked out a phone whose newest W was lost), the number,
  expiry 120 s}` signed by **Kc** under `eusafe-phone-unlock ask v1`. The phone's eusafe checks the signature, the
  enrolment, the link peer's identity and the time BEFORE anything is shown; an ask that fails is dropped without a word
  (and logged). One waiting ask at a time; the number is picked from three.
- **The answer**: the phone decrypts W_g (the finger), checks g and ids, makes its own one-time X25519 key, and sends
  `answer {ask id, g, phone one-time public key, AES-GCM(W_g)}` under
  `HKDF(X25519, salt = nonce, info = label ‖ hash(signed ask) ‖ both one-time public keys ‖ g ‖ ids)`, AAD the same. The
  computer accepts exactly one answer for the waiting ask, unwraps generation g, checks the root's key id against the
  record, and wipes W, the one-time key and the root's copy once the vault keys are made.
- **A new W, retired by use, never by an ack**: right after an unlock with W_g the computer writes the wrap of a fresh
  W_g+1 to disk first, then sends `enrol-w {g+1, …}` signed by Kc. Generation g is dropped only when an unlock with g+1
  succeeds (a good AEAD unwrap is the proof). A new rotation replaces a pending one: never more than two. The phone
  keeps the newest two.
- **Refusals** (`no {ask id, why}`: declined, wrong number, key gone, not enrolled, paused) are shown but change nothing on the computer
  (built unsigned for now: a refusal only ends that one ask; signing them with the share key while the phone's eusafe is open is planned).
- **eusync on both devices carries only signed or sealed bytes**, in memory only, never in its history, digest or log.
  On the phone the ask reaches eusafe through eusync's signature-guarded door; the notification is only a pointer (no
  extras that matter), and eusafe's activity is not exported.
- Phone asks never touch the computer's wrong-try counter. A log of every ask (time, outcome) is kept on the phone.

### 9.3 What it protects, and what not (said plainly in Settings)

- A stolen laptop, offline: its disk holds wraps without W and an ask key that only makes the phone ask; nothing opens.
- A stolen laptop near the person's phone: it can make the phone ask, but only the person at that computer can pick the
  number; a refusal pauses it for 10 minutes; "This wasn't me" ends it. The passphrase was never weaker than this.
- A stolen phone: W ciphertexts need the finger, and W opens nothing without the computer's disk.
- A compromised eusync (either side) or another family app: cannot sign an ask (no Kc), cannot read W (sealed to the
  computer's one-time key), cannot enrol (no share key).
- Not protected: a program running as the person on the computer (it can read the passphrase as it is typed, and can
  read Kc); a person who picks the right number for someone else.

### 9.4 Where it goes

`eusafe-core` `PhoneUnlock` (both ends' messages, signatures, wraps and answer crypto, as plain JVM with the keystore
behind an interface; tested end to end with a stand-in keystore); `eu-common` `LinkFrames.UNLOCK` out of `LATER`,
carried like `code`; eusync relays `unlock` frames (computer: its family socket to eusafe; phone: a pointer
notification and eusafe's door); eusafe desktop (Settings, the locked page); eusafe phone (the keystore key, the
prompt, the computer it opens).

Status: **design v2; the crypto of both ends is built** (`eusafe-core` PhoneUnlock.kt, every message checked by PhoneUnlockTest: enrol, unlock, rotation retired by use, tamper on every field, replay, stale asks, a forged ask key, a wrong vault's root). The one-time keys are X25519 (eusafe-core already carries it for sharing); the phone's keystore key stays RSA-OAEP. Not wired yet: the link's UNLOCK channel, eusync's relay, eusafe's pages on both ends, the phone's keystore key. Not seen on real hardware until Jim and I test it together.

## 10. The phone's internet over Bluetooth (wanted by Jim, 2026-12-25; to build after the coming test round)

Jim: "can the bluetooth link carry internet like ubuntus built in bluetooth tether? … useful when not wanting to fully
go hotspot". Not through eusync's own link: Android's Bluetooth tethering and Ubuntu's side of it exist already.
eusync adds what is missing around them.

- **Computer:** "Use the phone's internet" in Nearby: connect, disconnect, and whether it is in use.
- **Phone:** an ordinary app may not switch tethering on. eusync opens Android's own settings page for it, once if the
  phone keeps the switch on. To find out: whether a Samsung does.
- **While it is in use** eusync holds back large transfers on the computer and euinstaller its downloads, and both say
  so: it is slow (an estimate, not measured: 1 to 2 Mbit/s) and spends the person's mobile data.
- No new permission. Off unless pressed. Sound over the same Bluetooth beside it: to be tried on real devices.
- First ask Jim whether the plain tether, tried by hand, was fast enough to be worth the button.
