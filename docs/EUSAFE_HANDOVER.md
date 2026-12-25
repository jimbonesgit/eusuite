# eusafe: bringing the vault to a new device without typing the 24 words (proposal)

**Built on 2026-12-21 as advised (way C; answers 1 yes, 2 not now, 3 yes): docs/EUSAFE.md §14.24, which also says why
the six figures are typed into the device that GIVES the secret, not the other way round as proposed below. Jim,
2026-12-22: "All recommendations good." What follows is the proposal as it was written.**

2026-12-21. A proposal only: nothing here is built. Jim asked on 2026-12-20 whether the computer could hand the
words to the phone safely ("a QR code, for example") and to see it before it is built. The decisions are at the end.

## What has to cross

A new device needs two things. The vault's files, which eusync already carries. And the vault's secret: the 32 bytes
the 24 words stand for. Today the only way to give a device the secret is to type the words on it. The hand-over
would give it the same secret another way, so a device brought in this way is exactly as trusted as one where the
words were typed. Nothing weaker, nothing stronger.

The words stay what they are: the way back when every device is lost. The hand-over is a convenience beside them,
never instead of them.

## What must not be possible

1. Someone who can see or photograph a screen during the hand-over gets the secret.
2. Whoever holds the storage eusync uses (the Drive account, or someone who broke into it) gets the secret, or slips
   their own device in while yours is being added.
3. Someone far away gets you to hand it to their device without you standing at both screens.
4. A hand-over that was started and abandoned can be finished later by someone else.

## The ways weighed

| Way | What the person does | Why not, or why |
|---|---|---|
| **A. A QR code that holds the secret** | The computer shows a QR, the phone photographs it | A photo of the screen (a camera behind you, a screenshot, a screen share) is the whole vault, for ever. Fails point 1. Also needs the camera permission on the phone. **No.** |
| **B. A QR code that holds only a one-time public key** | The computer shows a QR, the phone photographs it, the secret then travels sealed | Safe: the picture is worthless to anyone else. But eusafe on the phone would need the **camera permission**, which it does not have and which is yours to grant. Possible later, beside C. |
| **C. Six figures compared (recommended)** | Both screens show the same six figures; you type the computer's six into the phone | Safe by the same reasoning Bluetooth pairing and Signal's safety numbers use. No camera, no new permission, built only from parts eusafe already has and has had reviewed (the phone-unlock code: one-time X25519 keys, HKDF, AES-GCM). **Yes.** |
| **D. A short code typed, with a password-based exchange (as Magic Wormhole does)** | The computer shows a code, you type it into the phone | As pleasant as C and as safe when done right, but needs a kind of cryptography (a PAKE) we do not have in the code and would have to write ourselves. A fault there is a quiet one. **Not when C does the same job with reviewed parts.** |

## C in full

On the computer, eusafe unlocked, Settings › Devices › **Add a phone or computer**. It asks for the passphrase again
(as showing the words does), then waits.

On the new device, first page, **I already use eusafe on another device** › **Bring it from that device**. As
decided on 2026-12-21, it sets its PIN or passphrase (and the fingerprint switch) **first**.

Then, without the person doing anything:

1. Each side makes a one-time key pair. Each first sends only a **commitment** (a hash of its public key and a random
   number), then the key and the number. Because both are committed before either is shown, nobody in the middle can
   choose keys that make the figures come out the same.
2. Both screens show **six figures** worked out from both public keys. The computer shows them large. The phone asks
   you to **type the computer's six figures** (typing, not a "they match" button, so it cannot be waved through).
3. Only if they are right does the computer seal the secret to the phone's one-time key and send it. The phone opens
   it, checks it against the vault's own record (the same check the typed words get), wraps it under the PIN it just
   set, and the vault opens. The one-time keys are thrown away on both sides.

One try per hand-over: a wrong figure ends it and a new one must be started on the computer. It ends by itself after
two minutes. The device that has the vault answers at most three asks in one hand-over (the new device starting
again twice) and a further ask ends it. So someone in the middle has at worst three chances in a million, and only
at a moment you chose to start one. (Until 2026-12-25 it answered every ask, which made that about 3 in 10 000
while this page said one in a million: docs/EUSAFE.md §14.47.)

**How the messages travel.** They are tiny and need no secrecy of their own (everything secret is sealed), so they
can go either way eusync already has: over the Bluetooth link between your devices when it is set up (seconds), or
through eusync's folder when it is not (each step waits for a sync on both sides: about a minute in all). eusafe
itself still never touches a network.

**Afterwards.** The computer's device list shows the new device and when it was added. Honest limit: a secret given
out cannot be taken back. If a device was added that should not have been, the remedy is the one for lost words: new
words (a new vault key), which eusafe would offer right there.

## What it does not protect against

- A computer that is already taken over while unlocked: it holds the secret anyway.
- You typing the figures from a screen that is not your computer's (someone on the phone to you reading out six
  figures and telling you to type them into a new phone they hold cannot work: the figures must be typed into the
  **new** device, which they would hold, and they would see **their** figures only if **your** unlocked computer
  started a hand-over, which shows a plain warning: "Only go on if the device is in your hands").

## Before it ships

Built behind the same rule as the rest of eusafe: tests of both ends with a hostile middle (swapped keys, replayed
messages, a second phone racing the first, a late answer after the two minutes), then a fresh-reader hostile pass,
then tried by you on your own two devices.

## Yours to decide

1. **Build C (six figures typed, no camera)?** My advice: yes.
2. **Also offer a QR code (way B), which needs the camera permission on eusafe's phone app?** My advice: not now; C
   covers it, and eusafe asking for the camera is one more thing to trust.
3. **May a hand-over also run through eusync's folder when the two devices are not linked by Bluetooth?** My advice:
   yes. The figures protect it equally either way; Bluetooth is only quicker.
