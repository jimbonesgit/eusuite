# The device link as a family piece (plan, 2026-11-18)

INTEGRATION.md §5.5, which Jim marked "very good idea, worth doing".
Nothing here is built yet. Points that need Jim's decision are marked
**(sign-off)**.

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
