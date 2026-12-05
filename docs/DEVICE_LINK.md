# The device link as a family piece (plan 2026-11-18; L0–L3 built 2026-12-02)

INTEGRATION.md §5.5, which Jim marked "very good idea, worth doing".
Jim, 2026-12-02: "build out this bluetooth stuff sounds very potentially
useful. clipboard do what makes sense to you to start and ill evaluate."
L0–L3 are built and tested off the device (§7); nothing has run over real
Bluetooth yet. Points that need Jim's decision are marked **(sign-off)**.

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
  before it carries anything. Every channel starts off. The link's settings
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
| L0 | **Built, tested off the device.** One engine for both ends: `eu-common` `LinkFrames` (words, sizes, line reader), `LinkCrypto` (§6 below), `LinkHome` (what each end keeps), `LinkSession` (hello, pairing, switches, the fair writer, files), `LinkFamily` (the words apps use). eusync owns the link on both devices: phone `eusync/…/nearby/` (Bluetooth client, a foreground service while Nearby is on, the seam), computer `eusync-desktop/…/nearby/` (the BlueZ helper `nearby-link.py`, the family socket). Apps reach it through eu-seam `EuNearby` and eu-desk `DeskNearby`. eumessages rides the `msg` channel whenever eusync's Nearby is on, and uses its own v1 link exactly as before when it isn't. | |
| L1 `open`, `clip` | **Built.** Phone: share sheet "Send to computer" (a lone link: "Open on …" or "Copy on …"; other text: clipboard), the quick-settings tile "Send clipboard to computer", "On your computer" in a note's *Add a window* (eumeter), "Open on computer" in a place's menu (euweather) and on a place's card (eumaps, Android app). Computer: tray "Send clipboard to phone", the launcher's right-click "Send clipboard to phone" (`eusync --send-clipboard`), "Open on phone" in eubrowser's app menu and Tools. | |
| L2 `file` | **Built.** Chunked (12 KB parts), SHA-256 checked end to end, resumable across a dropped connection, 50 MB cap (refused with a reason before anything is kept). Phone: share sheet "Send to computer" for files and photos, "Send to computer" in eufiles' menus. Computer: tray "Send a file to phone…", "Send to phone" in eufiles' menus, `eusync --send-file <paths>`. Lands in Downloads › From phone (computer) and Download › From computer (phone), with a notification that opens it. | |
| L3 `code` | **Built.** eumessages finds a one-time code in a fresh incoming message (`eu-common` `OneTimeCode`: the message must say it is a code) and sends it, only when the channel is on at both ends. On the computer eusync keeps it 5 minutes, in memory only; eubrowser offers "Code from your phone: …" under a code box (with or without eusafe's filling on). | |
| L4 `unlock`, L5 `sync` | **Not built**, as decided: they wait for eusafe's identity proof. The channel names are reserved (`LinkFrames.LATER`), refused on the wire, and the place to add them is `LinkSession.sealedLocked` (a channel is one `when` branch) plus a switch in each Nearby page. | |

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

### The rule between eusync and eumessages

Whenever eusync's Nearby is on, eumessages' own link stands down on that
device (both would claim the same Bluetooth service) and messages ride
eusync's `msg` channel, if it is switched on there; eumessages' settings say
which. eusync absent or its Nearby off: eumessages' own link, unchanged.
A phone with eusync talks to a computer with only eumessages (and the other
way round): the newer end notices the older one and speaks messages only.

## 7. Tested, and what only real hardware can prove

- `eu-common` `LinkSessionTest` (both ends over a real local socket pair,
  the same byte stream RFCOMM gives): every channel starts off; pairing pins
  both keys and the next connection needs no code; codes that don't match
  keep nothing; a stranger's key means a new code; each channel carries only
  when on at both ends; messages both ways in v1 words; a file arrives whole
  and checked; over 50 MB is refused; a message arrives while a 6 MB file is
  still going; a transfer cut after 30 parts carries on from where it
  stopped; a changed line closes the connection; a v1 phone is heard as
  messages only (and not at all with Messages off); a phone facing a v1
  computer speaks plain messages after its silence. `OneTimeCodeTest`.
- `eusync-desktop` `NearbyDeskTest`: the computer end (helper stand-in)
  against the phone's engine: off by default, pairing, every channel lands
  (clipboard, opener, downloads folder, eumessages stand-in), the socket ops.
- `eumessages-desktop` `LinkThroughEusyncTest`: riding eusync, swapping
  live, lines both ways, up/down.
- `eusync` `NearbyShareTest`: what shared text becomes.
- **Only real hardware proves:** BlueZ registering the service and the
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
5. Switch on what you want, at **both** ends (all start off): Open on the other
   device, Clipboard, Files, Messages, One-time codes.
6. Try:
   - phone, any browser › Share › **Send to computer** › Open on <computer>;
   - phone, copy text › quick settings (edit tiles once, add **Send clipboard to
     computer**) › tap it: "Copied from <phone>" on the computer;
   - computer, copy text › tray › **Send clipboard to phone**: "Copied from <computer>" on the phone;
   - phone, Photos › Share › **Send to computer**: Downloads › From phone, with a notification;
   - computer, tray › **Send a file to phone…** (or eufiles › a file's menu › Send to phone):
     Download › From computer, with a notification;
   - eubrowser › ≡ › **Open on phone**: a notification on the phone opens the page;
   - euweather › a place's menu › **Open on computer**; eumaps › a place's card › the open-in-new
     button; eumeter › a note › Add a window › **On your computer**;
   - a sign-in code by SMS: in eubrowser click the site's code box › "Code from your phone: …".
