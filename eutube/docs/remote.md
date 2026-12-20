# eutube: one device controlling another

Jim, 2026-12-04: "ofc with eutube we also would like to ensure cross-device
remote control usage is handy."

This note says what SmartTube already has, what the phone interface now has
on top of it, what should carry a remote in the family and what should not,
and the stages. Read from SmartTube 32.87 (`81ddec7b`).
**Nothing here has been run: not against YouTube, not against a TV.**

The newest part is at the end: round 6 (§17 to §19), finding a TV on the
network with no setup and the "Play on TV" screen made plain.

## 1. What SmartTube has: a receiver, and only a receiver

SmartTube can be controlled by the YouTube app on a phone, the way a smart
TV can. It speaks YouTube's own remote protocol, called the "lounge": both
devices talk to `youtube.com/api/lounge/…`, never to each other, so they
need the internet but not the same Wi-Fi.

| What | Class (module) |
|---|---|
| The lounge itself: makes this screen's id and token, shows a pairing code, holds the long request commands arrive on, posts the screen's state | `lounge/LoungeService`, `BindManager`, `InfoManager`, `CommandManager`, `BindParams`, `CommandParams` (MediaServiceCore `youtubeapi`) |
| The commands it understands | `lounge/models/commands/CommandItem`: `setPlaylist`, `updatePlaylist`, `play`, `pause`, `seekTo`, `setVolume`, `next`, `previous`, `stopVideo`, `getNowPlaying`, `dpadCommand`, `voiceCommand`, `setSubtitlesTrack`, `remoteConnected`, `remoteDisconnected` |
| The same as an interface the app uses | `mediaserviceinterfaces/RemoteControlService`, `data/Command`; `youtubeapi/service/YouTubeRemoteControlService`, `service/data/YouTubeCommand` |
| What the player does with a command | `common/app/models/playback/controllers/RemoteController`: open the video (with its place in the sender's queue), seek, play, pause, next, previous, volume (absolute or a step; the TV's own volume changes are reported back), stop, arrow keys and OK/Back, subtitles; and it reports now-playing, play/pause/position and volume to the sender |
| Showing the code | `common/app/presenters/AddDevicePresenter`, `views/AddDeviceView`; TV screen `tv/ui/adddevice/AddDeviceActivity`, `AddDeviceFragment` |
| Being found on the same Wi-Fi without a code | `common/misc/DialServer`: a small DIAL server (SSDP on 1900, HTTP on 8090) that makes the app appear in the YouTube app's cast list; the sender's launch request carries a pairing code, registered with the lounge |
| Staying reachable in the background | `common/misc/RemoteControlService` (a foreground service), `RemoteControlReceiver`, `RemoteControlWorker` |
| The settings | `common/prefs/RemoteControlData`, `common/app/presenters/settings/RemoteControlSettingsPresenter`: Settings › Remote control: on/off, "Show in YouTube cast list (DIAL)", **Add device** (shows the twelve-digit code), remove all devices, close the app when the phone disconnects, keep remote plays out of history |

So on a TV, eutube can already be driven from **YouTube's own phone app**:
turn on Settings › Remote control, then either pick it from the cast list
(DIAL, same Wi-Fi) or type the code from "Add device" into the YouTube app
(Settings › Watch on TV). That is SmartTube's, unchanged, and untested by
us.

**What SmartTube does not have is the other end.** Nothing in its source
sends: no asking which screen a code belongs to, no joining a screen's
session as a remote, no writing of commands, no searching for screens on
the network. Its lounge code can only be a screen. A phone eutube that
controls a TV eutube therefore needs a sender written by us.

## 2. What is built: the phone as the remote (stage 1)

Compiles into the app; rules tested on the JVM with a fake carrier;
**never run**.

### The rules (`core/Remote.kt`, pure Kotlin)

`RemoteModel` knows nothing of how commands travel. It is written against a
small interface, `RemoteTransport` (`pair`, `connect`, `send`), so the
carrier can be changed without touching a rule (§4).

- **The TVs the person linked**: remembered by name, newest first; rename,
  forget (asked first: linking again needs a new code from the TV). A TV
  linked again keeps the name the person gave it.
- **Linking** by the code a TV shows: twelve digits however typed
  ("123 456 789 012", with dashes, with a line end); anything else is said
  to be not a code and nothing is asked.
- **"Play on TV" from a card or the player**: sent at once when linked;
  while a link is opening, it waits and is sent when it opens; with exactly
  one TV known, that TV is linked without asking; with none or several, the
  video waits ("Waiting for a TV: …", with Cancel) while the person links
  or chooses one. The last video chosen is the one sent.
- **Queue**: "Add to the TV's queue" goes behind what is playing, or plays
  when nothing is; a video is queued once. The phone lists what *it* sent
  (the TV names videos only by id, and does not say what another remote
  added).
- **Controls**: play/pause (follows what the TV reports, never guessed),
  seek by the bar and ±10 s (kept inside the video; off until the TV has
  said the length), previous/next, volume in steps (only once the TV has
  said its volume; kept 0–100), stop (the TV stops, the link stays),
  disconnect.
- **Where playback stands**: the position runs on between the TV's reports
  while it plays, stands still while paused, never passes the end.
- **Endings told apart**: the link failing (said in the carrier's own
  words, with "Try again") and the TV closing the session.
- A late word from a link that was dropped is ignored.
- Only YouTube's videos can be sent (§4); a thing from one of the person's
  own sources (`sources.md`) is not offered.

### The carrier (`core/LoungeWire.kt`, `data/LoungeRemote.kt`)

The lounge, spoken from the remote's end. Split so that everything that is
text is tested: `LoungeWire` (pure) writes commands as form fields, reads
the session's stream, reads the two answers of joining; `LoungeRemote` only
does the asking (plain `HttpURLConnection`, off the main thread).

What it stands on, honestly:

- **Taken from SmartTube's source** (the receiver's side, mirrored): the
  address of the session (`BindParams`), the address a screen's token is
  asked from (`InfoManager.getTokenInfo`), the command names and fields the
  receiver reads (`CommandItem`, `PlaylistParams`, `SeekToParams`,
  `VolumeParams`), the three reports it writes and their fields and state
  numbers (`CommandParams`: `nowPlaying`, `onStateChange`,
  `onVolumeChanged`), and the shape of the stream (their own test record,
  `youtubeapi/src/test/resources/lounge/bind.txt`). `apply.py` now checks
  those words are still in their source and stops the build by name if one
  moves.
- **Not in SmartTube's source, written from how the protocol is commonly
  described, unverified**: the address that turns a code into a screen
  (`/api/lounge/pairing/get_screen`), the opening request as a remote
  (`device=REMOTE_CONTROL` and the fields beside it), the `addVideo`
  command, and the `loungeScreenDisconnected` report. These are the places
  the first real try is most likely to need mending.

It is a private protocol of YouTube's: nothing promises it stays as it is.
SmartTube's receiver lives with the same risk and is mended by their
releases; our sender would be mended by us.

What is sent, and when: only while the person is linking or linked;
to `youtube.com` only; the TV's screen id and token, a random id made once
for this phone, and the name shown on the TV ("<model> · eutube"). No
account. The screen id is kept on the phone so the TV can be linked again
without a code; "Forget" deletes it.

### The screens

- **Play on TV** (`ui/PhoneRemoteActivity`): one page that scrolls. What
  waits to play; the state of the link in words; while linked, what plays
  with its bar and buttons; "Your TVs" (Connect, Rename, Forget); "Link a
  TV" (where to find the code on the TV, the field, what the link is and
  is not). Reached from the TV icon on home.
  **Redrawn in round 6 (§18)**: the TVs by name, one tap, first; the rest
  behind More.
- **In the player**: a "Play on TV" button under the title. It pauses the
  phone and opens the remote.
- **On every card**: hold it for "Play on TV" and, while a TV is playing,
  "Add to the TV's queue".

Not built in stage 1: nothing runs in the background (the link lives as
long as the app's process and is not kept alive by a service or shown as a
notification); no finding TVs on the Wi-Fi; no arrow keys; no "continue on
the phone from where the TV is"; the TV does not show who is connected
beyond what SmartTube shows.

### Tests

`RemoteModelTest` (38) with `FakeTransport` and `FakeStore`: the rules
above. `LoungeWireTest` (19): commands, the stream in pieces of any size
with brackets inside text, the reports, the answers of joining, on records
written by hand in the shape of SmartTube's own. `JsonTest` (3): the small
reader both use. They do not cover `LoungeRemote` or the screen, which are
only compiled.

## 3. How to try it (when asked; nothing is installed otherwise)

1. TV: eutube › Settings › Remote control › on, then Add device. A code
   shows.
2. Phone: eutube › TV icon › type the code › Link.
3. Play something on the phone, "Play on TV".

First also worth trying, because it is SmartTube's own and needs nothing of
ours: the same code typed into YouTube's phone app.

## 4. What should carry eutube's remote, and what should not

Three things in the family touch "one device controlling another". They
are not the same thing and should not be merged.

| | What it is | Use for eutube |
|---|---|---|
| **The lounge** (this note) | YouTube's protocol between a YouTube remote and a YouTube screen, through YouTube's servers | **Phone ↔ TV, for YouTube's videos.** It is what the TV side already speaks, it also drives a TV running YouTube's own app, and it needs no shared network. It can only name a YouTube video id: it cannot carry one of the person's own sources. |
| **eumusic** (`docs/EUMUSIC.md`) | A controller of whatever plays **on the same device**, through the system's media controls (Android media session, Linux MPRIS). No service's API. | **Same device only.** eutube must publish a proper media session (title, position, play/pause/seek, next) so its tile in eumusic works like any other player's. On the TV, SmartTube's player already builds one (`PlaybackFragment`, `MediaSessionConnector`); the phone player does not yet (phone.md stage 6). eumusic should **not** carry commands to another device: it never needs the network. But once eutube's remote is linked, the *phone's* eutube can publish a second session that stands for the TV ("eutube on Living room"), and eumusic then shows and gates it with no new code of its own. That is the join between the two, and it is one session, not a protocol. |
| **The family's device link** (`docs/DEVICE_LINK.md`) | One Bluetooth link between **the person's phone and their computer**, owned by eusync, with channels (`open`, `clip`, `file`, `code`, …), each a switch on both ends | **Phone ↔ computer only; a TV is not on it** (a TV is not paired to the phone and should not be made to). Its `open` channel is the right way to say "open this video on the computer" (in the person's own browser there, or the desktop's TV screen, §20). It should not carry transport controls for a TV. |

A fourth carrier is missing and is the one stage 3 needs:

- **A carrier of our own between two eutubes on the same network**, for
  what the lounge cannot carry: the person's own sources (an address
  instead of a video id), and control with no YouTube server between. The
  rules would not change: it is another `RemoteTransport`, and
  `RemoteCommand.PlayNow` would gain "or this address". It needs a
  receiver on the TV side (a file of ours beside SmartTube's
  `RemoteController`, listening on the local network only while switched
  on, paired by a code shown on the TV), so it is new code on both ends
  and a new open port on a TV: Jim's sign-off before it is built.

## 5. The computer as a remote (built 2026-12-16; never run against a real TV)

**eubrowser is the computer's remote** (the computer as a SCREEN is §20): on a
YouTube video a small TV stands in its address bar (also Tools and the app
menu, "TV remote…", and "Play on the TV" in a YouTube link's menu). It finds
the TVs on this network the way the phone does (§17), or takes a code; sends
the tab's video on from where it stands and pauses it there; then queue,
play/pause, ten seconds either way, next, previous, volume and stop. Nothing
is searched or asked before it is opened, and no account goes along.

The words are the phone's (`core/Dial.kt`, `core/LoungeWire.kt`) said again in
JavaScript, `eubrowser/desktop/layer/tabs/eu-tv-wire.mjs`: change one, change
the other. The rest is `EubrowserTv.sys.mjs`. Tested against a stand-in TV and
a stand-in lounge on this computer (`eubrowser/desktop/tests/tv_test.py`).

A firewall on the computer may drop the TVs' answers to the search; the code
works all the same.

## 6. Stages

1. **The phone as remote over the lounge.** Built, above; never run. First
   thing to do with it: try it against a TV and mend the unverified half.
2. **Make it stay**: keep the link while the app is in the background (a
   foreground service only while linked, with a notification that has
   play/pause and disconnect), a media session for the linked TV (so the
   phone's volume keys and eumusic work on it), "what is playing on the
   TV" as a strip on home, reconnecting after the network changes.
3. **Find TVs without a code** on the same Wi-Fi: DIAL from the sender's
   side (SmartTube's `DialServer` is the receiver's half and shows what is
   expected). Built in round 6 (§17); never run.
4. **A carrier of our own** for the person's own sources and for control
   with no server between (§4).
5. **Continue here / there**: take what the TV plays over to the phone at
   its position, and back.
6. **The TV remote's arrows** (`dpadCommand`): the phone as a plain remote
   for SmartTube's whole interface, not only its player.
7. **The computer** (§5).

## 7. Questions for Jim

1. **Speaking YouTube's lounge as a sender**: it is the only way to control
   a TV with what SmartTube already has, and it is YouTube's private
   protocol through YouTube's servers. Fine as the first carrier, or should
   eutube ↔ eutube go straight to a carrier of our own on the local network
   (stage 4), with the lounge left to YouTube's own phone app?
2. **A carrier of our own means an open port on the TV** while switched on
   (local network only, paired by a code). Wanted?
3. **Background**: should the link to a TV stay while the phone does other
   things (a notification with controls), like YouTube's app does?
4. **The computer**: is a "Play on TV" page in eubrowser, or a tile in
   euhome's desktop, something you want, or is the phone enough?
5. **Who else can control the TV**: SmartTube's "Remote control" switch is
   one switch for everything (YouTube's app, and now ours). Anyone who is
   shown the code can link. Enough, or should eutube list linked remotes
   and let one be turned away?

---

# Round 4 (2026-12-04): a carrier of our own, the link in the background

Jim, 2026-12-04, on the questions above: "carrier ideally can do more
than just youtube but be very safe. think for yourself how please.
background link yes. […] customizable of course. always eu theme grids and
customizability. ill be able to do the tv and phone test in a week or so,
for now develop as far as you can pre-test."

What follows was decided by the lead session from those words. **They are
the lead's defaults, not Jim's words, and each is his to change**
(§13 lists the ones most likely to be).

## 8. eutube's own carrier (built; never run on a device)

eutube ↔ eutube, on the local network, for anything eutube can play: a
video of YouTube's (by id) **or an http(s) media address** (a thing from
one of the person's own sources). Nothing goes through YouTube or any
server: the phone opens one TCP connection to the TV. The lounge sender
(§2) stays as the route to every TV that is not a eutube with the carrier
on; the phone uses our carrier for the TVs linked over it and the lounge
for the rest, behind the one "Play on TV" screen (`core/Transports`).

### What "very safe" is made of

- **Off by default.** The TV listens only while "Remote control from
  eutube" is on (Settings › Remote control › Remote control from eutube).
  Off, the port is closed and nothing is announced.
- **Local only.** The socket is bound to the TV's own private address
  (`CarrierSocket.localAddress()`), never to every interface; a connection
  from an address that is not private, link-local or loopback is closed
  unread; the phone refuses to dial anything else; a typed address must be
  a private IPv4 address (no names: nothing is looked up).
- **Pairing with the person at both screens, once.** A phone never seen is
  answered only while the TV's "Remote control from eutube" screen is open.
  Both screens then show the same six digits; the person says "The same"
  on the phone and "Allow" on the TV. Three tries that end without Allow
  are free; then pairing closes for a minute, doubling to fifteen
  (`PairGate`).
- **Every message sealed.** After pairing each end holds the other's
  long-term key; every session derives fresh keys and every line is
  encrypted and authenticated, in order, per direction.
- **A stranger learns nothing.** A greeting from an unknown or forgotten
  device gets the same shaped answer as a known one's, then silence and
  the end. Nothing says "wrong key" or "unknown device".
- **A closed vocabulary.** Play (a YouTube id or an http(s) media address,
  a title, a position), queue, resume, pause, seek, next, previous, volume,
  stop, "what is playing?". The TV answers with what plays, its volume, or
  goodbye. There is no word for an intent, a file path, a setting, a
  command line, or anything else, and no way to add one from outside.
- **Every field checked on the TV** (`CarrierWire.command`): ids must look
  like YouTube's eleven characters; addresses must be http or https with a
  host, at most 2048 characters; titles lose control characters and are cut
  at 300; numbers must be in range; an unknown or repeated field, or a line
  over 8192 bytes, ends the connection.
- **The TV lists its paired phones** and can turn any away (asked first):
  it is dropped at once and can only return by pairing again. The phone
  can forget a TV (asked first, with Undo while the screen is up).
- **The TV says so**: a short note on screen when a remote links and when
  one starts something ("<phone>: <title>").
- **Limits**: four connections at once; two minutes to finish a handshake;
  a session silent for ninety seconds is closed (the phone asks "what is
  playing?" every 25 s, which also keeps the position honest).

### The crypto, in five lines

1. Each end has a long-term **P-256** key pair, made at first need and kept
   in the app's private storage; a device's id is the first 16 bytes of the
   SHA-256 of its public key, in hex.
2. **Pairing is commit-then-reveal**: the phone sends SHA-256(its key ‖ a
   random) first, the TV answers with its key and a random, the phone then
   reveals; both show `SHA-256(phone key ‖ TV key ‖ both randoms) mod 10⁶`.
   Someone in the middle would have to guess the six digits in one try
   before seeing what they must match.
3. **Every session**: both ends send a fresh P-256 key and a 16-byte nonce;
   the key material is ECDH(fresh, fresh) ‖ ECDH(long-term, long-term), so
   a recorded session cannot be opened later even with a device's long-term
   key, and nobody without a paired long-term key can derive it at all.
4. **HKDF-SHA256** (salt = both nonces) gives two AES-256 keys, one per
   direction; every line is **AES-256-GCM** with a counter nonce and the
   direction as associated data, so a line changed, repeated, reordered or
   reflected does not open, and one that does not open ends the session.
5. A phone is kept by the TV only when the person chose Allow **and** the
   phone's first sealed line opened; the TV is kept by the phone only when
   the TV's sealed welcome opened.

### What was found in the family to reuse

`eu-common/…/LinkCrypto.kt` (docs/DEVICE_LINK.md §6), written for eusync's
device link, is this same design: P-256 identities, commit-and-reveal with a
six-digit code, ephemeral + identity ECDH into HKDF-SHA256, AES-256-GCM boxes
with counter nonces and the direction as associated data. **The design is
reused; the code is written again** (`carrier/CarrierCrypto.kt`), because
eutube is built inside SmartTube's Gradle build, outside this repo's, and
cannot depend on `eu-common`; and because SmartTube's minimum Android has no
`java.util.Base64`, so the wire is hex. If eutube's build ever gains a way to
take family modules, the two should become one. Only the JDK's own
primitives are used (`KeyPairGenerator`, `KeyAgreement`, `Mac`, `Cipher`);
nothing is invented below that line.

### What it protects against, and what it does not

Protects against:

- **Anyone else on the same Wi-Fi**: they cannot pair without the TV's
  screen open and Allow chosen by someone looking at a matching code; they
  cannot read or change what a paired phone sends; they cannot make the TV
  play anything.
- **A recorded handshake or session**: the session keys need a fresh secret
  from each end that is never sent, so a recording stays closed.
- **Replay**: a recorded line sent again does not open (counter), in either
  direction or in another session (fresh keys).
- **A rogue app or device on the network** pretending to be a known phone
  or TV: it does not have the long-term key, so its first sealed line does
  not open and the connection ends without a word.
- **Guessing**: three free tries at pairing, then a wait that doubles.

Does not protect against:

- **A compromised TV or phone.** The keys are in the app's private storage,
  not in hardware; whoever controls a paired device controls what it could.
- **Someone standing at the TV** who opens the pairing screen and allows
  their own phone. Pairing is consent at the screen, by design.
- **What a played address does.** A paired phone can make the TV fetch any
  http(s) address as media. It is fetched by the player and nothing else,
  but the TV does make that request.
- **Being seen.** While on, the TV announces "eutube · <model>", a port
  and (since round 5, §14) its device id on the local network (mDNS), and
  the port answers a greeting. That a
  eutube is listening is visible to the network; nothing more is.
- **Blocking.** Anyone on the network can fill the four connections or cut
  the Wi-Fi. Nothing is lost but the link.

### Where it is

| File | What |
|---|---|
| `layer/common/…/eutube/carrier/CarrierCrypto.kt` | Keys, the code, session keys, the sealed box. Pure JDK. |
| `…/carrier/CarrierWire.kt` | The vocabulary and its checks. |
| `…/carrier/CarrierPeers.kt` | Both ends' conversation as state machines over lines (`CarrierScreen`, `CarrierRemote`), the paired book, the pairing gate. No sockets. |
| `…/carrier/CarrierSocket.kt` | The sockets: `serve` (TV), `dial` (phone), the limits. |
| `eutubephone/…/core/CarrierTransport.kt` | The phone's end as a `RemoteTransport`; `core/Remote.kt` gained `pairAt`, `codeIsSame`, `offers`, `Transports`. |
| `eutubephone/…/data/CarrierFind.kt` | Finding eutubes that announce themselves (Android NSD), only while "Play on TV" is up. |
| `eutubephone/…/tv/TvCarrier.kt` | The TV's end: listens, announces, does what was asked, reports what plays. |
| `eutubephone/…/tv/TvCarrierActivity.kt` | The TV's screen: switch, address, the code with Allow / Refuse, paired phones with Turn away, the log switch. |
| `eutubephone/…/tv/TvCarrierBoot.kt` | Starts listening with the app if it was left on (a provider that provides nothing: no edit to SmartTube's application class). |

One named edit to SmartTube carries the way in: a button at the end of its
own "Remote control" settings (`apply.py`, "carrier: 'Remote control from
eutube'…"; layer.md).

On the TV a video of YouTube's is handed to SmartTube's own player the way
its remote control opens one (`PlaybackPresenter.openVideo(id, …)`; play,
pause, seek on its `PlaybackView`; next and previous through its
`VideoLoaderController`; volume through its `Utils.setVolume`). A media
address is played by our plain player (`PhonePlayerActivity`, the phone's,
which SmartTube's engine drives): SmartTube's TV player has no way to be
handed an address that is not YouTube's. That player has no TV-shaped
controls yet; the TV's own remote gets OK = play/pause, left/right = skip,
Back = close.

### Tests (JVM, real runs)

`carrier/CarrierTest.kt` (37): pairing end to end in memory; a wrong
commitment, a changed key, a refused or closed pairing, the gate's waits;
sessions (replay, reorder, reflection, a changed line, a stranger, a
forgotten device, a turned-away device mid-session); the vocabulary's checks
(bad ids, `file:`/`intent:`/`javascript:` addresses, over-long lines,
unknown and repeated fields); HKDF against RFC 5869; **a real socket on
127.0.0.1** (pair, play, report, dismiss; a stranger sending HTTP or a line
too long gets nothing). `core/CarrierTransportTest.kt` (9): the phone's
whole end (`RemoteModel` → `Transports` → `CarrierTransport`) against the
carrier's TV end **over a real 127.0.0.1 socket**: link by address and
compare, "not the same" keeps nothing on either end, an address and a
YouTube id both arrive, reports are shown, turned away at the TV ends the
link and it cannot be reopened, relinking without pairing, forget and undo,
an address never goes to a lounge TV, only private addresses are taken.

Not tested, only compiled: everything Android (`TvCarrier`, its screen, the
hand-over to SmartTube's player, NSD, the notification).

## 9. The link in the background (built; never run on a device)

`data/LinkService.kt`: while a TV is being reached or is linked, a
foreground service holds the app's process, with one quiet notification
(what the TV plays; play/pause, next, stop, disconnect; a tap opens "Play on
TV") and a platform media session that stands for the linked TV, so the
phone's own media controls and a headset's keys reach it. It ends when the
person disconnects or the TV goes; when the link ends without the person's
asking, a plain notification says which TV and why. It plays nothing and
holds no wake lock.

**Corrected in round 5.** This paragraph first said the app targets
Android level 27. That was wrong (it was assumed from SmartTube's older
build files). The built APK was read: `aapt2 dump badging` gives
**`targetSdkVersion 34`, `minSdkVersion 21`, compiled against 34**. What
follows from that is §13.

## 10. First test, on a TV and a phone

Nothing below has been done by anyone. Both devices on the same Wi-Fi;
install the same build on both (`eutube/android/out/`).

**On the TV**
1. Open eutube › Settings › Remote control › **Remote control from eutube**
   (last button of that list).
2. Choose **Turn on the carrier's debug log**, then **Turn on**. The screen
   should say `This TV is "eutube · <model>" at 192.168.x.x`. Leave this
   screen open.

**On the phone**
3. Open eutube › the TV icon (Play on TV) › **More** (since round 6 the
   carrier is there, §18). Scroll to the bottom, **Turn on the carrier's
   debug log**.
4. Under "eutube's own link, on this network only" the TV should appear as
   a button within a few seconds. Tap it; if it does not appear, type the address
   the TV shows and tap Link.
5. Both screens show six digits. Same? **The same** on the phone, **Allow**
   on the TV. The phone should say "Linked to eutube · <model>"; the TV
   should show a brief note that the phone is linked, and list it under
   "Paired phones".
6. Leave the TV's settings (Back). On the phone, long-press a YouTube card ›
   **Play on TV**. Then pause, seek, volume − / +, next, stop.
7. Add a source with direct media (a podcast feed), open it, long-press an
   item › **Play on TV**.
8. Press Home on the phone: the notification should stay with its buttons.
   Use them. Then **Disconnect**.
9. On the TV, back in the screen of step 1: **Turn away** the phone. On the
   phone, Connect to that TV again: it should fail, saying the TV does not
   know this phone.

**What to look for**
- Step 4: does the TV appear by itself (NSD), or only by typing?
- Step 5: are the two codes the same? (If not: choose Not the same and
  Refuse, and send the logs. That would be a bug, or someone in between.)
- Step 6: does the TV's player open and play? Does the phone's position
  follow? Do pause / seek / volume / next do what they say?
- Step 7: does our plain player open on the TV and play? Do the TV remote's
  OK / left / right / Back work in it?
- Step 8: does the link survive leaving the app, and for how long?

**Round 6 adds a step 0, which needs nothing of ours on the TV** (§17): on
the TV, SmartTube or eutube › Settings › Remote control › on, and "Show in
YouTube cast list (DIAL)" on. On the phone, eutube › the TV icon: does the
TV appear by its name within about four seconds? Tap it: does it say
"Connected to …"? Then Play on TV from a card with no TV linked and only
that TV on: does the video go there by itself? If the TV does not appear
but YouTube's own phone app sees it, that is the finding; if it appears
but "YouTube did not link it in time", that is the lounge's `get_screen`.
There is no log of this path (it would have to hold addresses).

**What to send back**: the log from both ends. Each screen shows it under
its switch (selectable on the phone); or from a computer,
`adb logcat -d -s eutube-carrier` on each device. With the switch off
nothing is logged at all. On, the log holds steps and the first eight
characters of a key's fingerprint, e.g. `tv: listening on 192.168.1.20`,
`tv: pairing: a remote asks, code on show`, `tv: pairing: allowed,
1a2b3c4d`, `tv: session: 1a2b3c4d joined`, `tv: command: Play`, `phone:
session: open with 5e6f7a8b`, `phone: sent Play: true`. **It never holds a
key, a code, a title, a video id or a media address**; there is no switch
that makes it hold them. (The lead asked for these to be recordable "unless
switched on"; no such second switch was built: nothing so far needs them,
and a log that cannot hold them cannot leak them.)

## 11. What round 4 did not build

- **The lounge sender is still never run** (§2); the carrier does not
  replace it for TVs that are not eutubes.
- **The TV's hand-over is the unverified half**: `TvCarrier.run` calls
  SmartTube's presenter as its own remote control does, but through public
  methods, not through `RemoteController` itself (its `processCommand` is
  private; using it would need a wider edit to SmartTube). Queueing a
  YouTube video adds it to SmartTube's `Playlist`; whether "next" then
  takes it is the first thing a test will show.
- **Listening needs eutube running on the TV.** There is no background
  service on the TV for the carrier; SmartTube's own "run in background"
  for its lounge receiver is separate.
- (Closed in round 5, §14: a TV that changed address is followed; the
  plain player has a TV remote's controls.)
- **IPv6** addresses are not taken.

## 12. Decisions Jim may want to change (all the lead's or the builder's)

1. The carrier is offered for **any http(s) media address**, not only
   YouTube. Narrower (YouTube only) is one line in `CarrierWire`.
2. **Port 47216**, fixed, with any free port as the fallback (the TV shows
   it).
3. **Six digits compared**, not typed. Typing the TV's code into the phone
   would prove the person read it; comparing is what the family's device
   link does.
4. **Pairing only while the TV's settings screen is open.** Stricter than
   "while the switch is on".
5. **The TV announces itself on the network while on** (mDNS). Without it
   the address must be typed.
6. **Three free tries, then 1 → 15 min.**
7. **Forget / remove ask first AND offer Undo** (a row going always asks;
   the lead asked for Undo).
8. **Linked TVs are not in the settings file** (keys never leave a device).
9. **No log of ids or addresses at all** (see §10).

---

# Round 5 (2026-12-04): closing what could be closed before the device test

Asked by the lead session ("close the gaps you listed that can be closed
before the device test"). Still nothing has run on a device.

## 13. Notifications and the foreground service on Android 13+ and 14+

**From the platform's documented rules for an app that targets 34, read
against the built APK's manifest. Unverified on a device.**

The APK: target 34; permissions present (all SmartTube's own):
`POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`; our service is declared with
`foregroundServiceType="mediaPlayback"`.

- **Android 12 and earlier**: notifications need no leave. Nothing is asked.
- **Android 13 and later** (the app targets 33+, so the system does **not**
  ask by itself; the app must): the first time a TV is being linked, with
  "Play on TV" on screen, eutube asks for notifications
  (`PhoneRemoteActivity.askNotifications`, the system's own dialog), once.
  Not at install, not at first launch, not from our other screens.
  SmartTube's own code may ask at another moment for its own reasons; that
  is theirs and was not changed.
  - **Allowed**: the link's notification shows, with its buttons.
  - **Refused**: the link works exactly the same. The service still runs
    (a foreground service does not need the permission to start; it is
    then listed in the system's "active apps" panel instead of the
    drawer, where the person can stop it). "Play on TV" shows one line
    saying notifications are off and a button to the app's notification
    settings. The platform's documents say notifications tied to a media
    session are exempt from this permission, so the media controls may
    show anyway; that is the system's choice and was not relied on.
  - It is asked once. After a refusal the system would not show the
    dialog again in any case after two refusals; the settings button is
    the way back.
- **Android 14 and later** (target 34): a foreground service must name
  its kind in the manifest and hold the matching permission, or starting
  it throws. Ours names `mediaPlayback`, the permission is in the
  manifest, and `startForeground` passes the same kind explicitly on
  Android 10+. **Why `mediaPlayback`**: the service holds a media session
  and transport controls for media that plays (on the TV); the platform's
  other fitting kind is `connectedDevice`, which would need a permission
  SmartTube's manifest does not have
  (`FOREGROUND_SERVICE_CONNECTED_DEVICE`). If Google Play's review of
  declared kinds ever matters, `connectedDevice` is the more literal one;
  adding its permission is one manifest line, and Jim's call.
- **Starting it from the background** (Android 12+, target 31+) is not
  allowed, and is never needed: the service is started the moment the
  person links or connects, which is always from a screen of ours. The
  start is wrapped: if the system refuses, the link lives as long as the
  app's screens do.
- **Pending intents** in the notification are immutable (required from
  target 31).

## 14. A linked TV that changed address is followed (built)

The TV's announcement on the local network (mDNS) now carries its device
id beside its name and port: the same hash of its public key that pairing
already shows. The phone, while "Play on TV" is up, matches an
announcement's id against the TVs it is linked to
(`CarrierTransport.seenAt`):

- A linked TV at a new address is shown as "Connect to <its name> ·
  <address>". The new address is only *noted*. The next connect goes
  there **with the key kept from pairing and no pairing again**.
- **The announcement is a claim; the key is the proof.** The address
  replaces the old one only once the session has opened, which needs the
  TV's long-term key. If what answers cannot prove it, the phone refuses,
  says so ("something announced itself as this TV at a new address but
  could not prove it…"), drops the noted address and **keeps the old
  one**; nothing waiting to play is sent.
- An announcement under an id the phone is not linked to is just a TV to
  pair with, as before.

What the id adds to what the network can see: a stable identifier for the
TV while its carrier is on. It was already derivable by anyone who began a
pairing; it is now visible without one. Named in §8's "being seen".

Tests (`CarrierTransportTest`, now 11), both over 127.0.0.1 with two
ports: the same TV served on a second port is followed without pairing
(pairing closed on the TV to prove none happened) and the address is
kept; another device with another key announcing our TV's id is refused
with that message, receives no command, pairs nothing, and the old
address still links.

Not verified: that Android's NSD delivers the TXT attribute on every
Android version (the API is there from 21; some old versions are known to
drop attributes on resolve). Where it is dropped, the TV simply appears
as one to pair, as in round 4.

## 15. The plain player with a TV remote (built)

When the carrier plays a media address on the TV, our plain player now
knows a remote (`PlayerModel.tvKey`, `holdSeek`, `holdEnd`; the screen
only names the keys, in `dispatchKeyEvent`):

- The title on the picture, a progress bar with both times, play/pause
  focused and ringed in the family's amber; what only a finger can use
  (the back arrow, the full-screen button) is gone on a TV.
- **OK** (also Enter, Space): play or pause. Held, it does not flicker.
- **Left / Right** (also Rewind / Fast-forward): the place on the bar
  moves 10 s per step; held, the steps grow (30 s after five repeats,
  60 s after fifteen, 120 s after thirty). Playback goes there **once,
  when the key is let go**; the bar shows where meanwhile.
- **Play, Pause, Play/Pause** media keys do what they say and no more.
- **Up / Down**: bring the controls up. They leave by themselves while
  playing, and stay while paused or while a key is held.
- **Back** and **Stop**: close, which stops.

Tests: `TvPlayerTest` (8). The view is compiled only. A device counts as
a TV when Android says its UI mode is television or it has no touch
screen.

## 16. A queued YouTube video and "next" (read, not changed)

Read in SmartTube 32.87: `Playlist.add(video)` appends at the end of its
list (and only swaps in place when the video is the one playing);
`Playlist.getNext()` is the item after the current one;
`SuggestionsController.getNext()` asks `Playlist.getNext()` **first** and
marks it `fromQueue`, before any suggestion; `VideoLoaderController
.loadNext()` (our "next", and SmartTube's own end-of-video step in its
"play all" modes) opens exactly that. So what the TV's end queues **is**
what "next" plays, provided the video playing is the last one opened,
which it is after a Play from the remote. Two limits, both SmartTube's:
at the end of a video the queue is taken only in the playback modes that
go on to a next video (in "one" or "pause" mode it waits for Next); and
opening something else on the TV by hand in between puts that after the
queue. No code was changed for this.

---

# Round 6 (2026-12-08): "Play on TV" made plain; TVs found on the network

Jim, 2026-12-08, from his phone: "play on tv should be less intense info
overload and make it easy to set up easiest one almost auto", and: "YouTube
on phone and smart tube beta on TV detect one another no set up needed-
between YouTube and smart tube and eutube I don't see why we can't have it
be that easy."

**It builds and its rules are tested on the JVM against a fake TV and a fake
lounge. Nothing here has been run on a phone, against a TV, or against
YouTube.**

## 17. Finding a TV with no setup (DIAL, from the sender's end)

What YouTube's phone app and SmartTube on a TV do when they "detect one
another" is DIAL (dial-multiscreen.org) on the local network, then the
lounge (§1). SmartTube has the TV's half (`common/misc/DialServer`); round 6
wrote the phone's half as its mirror.

| Step | Who | What |
|---|---|---|
| 1. The search | phone → the network's multicast group `239.255.255.250:1900` | `M-SEARCH` for `urn:dial-multiscreen-org:service:dial:1`, five times over three seconds; widened when nothing answers (§21) |
| 2. The answer | each DIAL device → the phone | `LOCATION: http://<its address>/dd.xml` and its id (`USN`) |
| 3. The description | phone → that address | the TV's name (`friendlyName`) and, in the header `Application-URL`, where its apps are |
| 4. The YouTube app | phone → `<Application-URL>/YouTube` | 404: not a TV with YouTube, left out. Otherwise its state, and on a TV running YouTube's own app, its lounge screen id (`additionalData/screenId`) |
| 5a. A screen that is named | phone → the lounge | `get_lounge_token_batch` for that screen (as §2 already did when connecting) |
| 5b. A screen that is not named (SmartTube, eutube) | phone → TV, then the lounge | `POST <app>` with `pairingCode=<a code made up on the phone for this one try>&theme=cl`; the TV registers the code for its screen (`DialServer.onLaunch` → `LoungeService.registerPairingCode`); the phone asks the lounge `get_screen` for that code, up to eight times with a pause between, as it does for a code typed from the TV |
| 6. Linked | | the screen is remembered and connected to exactly as in §2 |

Where it is: `core/Dial.kt` (`Dial`: every text written and read, every
check; `DialLink`: steps 4 to 5 as one blocking path with the network
behind parameters), `data/DialFind.kt` (`DialFind`: steps 1 to 4 on a
thread; `LocalHttp`; `LocalNetwork`), `LoungeRemote.pairFound`, the rules in
`core/Remote.kt` (below).

**When it looks.** Once when the "Play on TV" screen comes up (which is
also where "Play on TV" from a card or the player lands) and again when the
person taps **Look again**; while the screen stays open and has found none,
quietly again every 6 seconds, six times at most. One look is five small packets
and about five seconds (more when it asks round, §21). Nothing looks, listens or announces at any other time, and the
look ends when the screen goes. This is the rule "a request the person did
not cause" in `eutube/CLAUDE.md`, kept.

**What is checked.** An answer can only point the phone at plain `http://`
on a literal private IPv4 address (10/8, 172.16/12, 192.168/16, 169.254/16):
never a name (nothing is looked up), never https or another scheme, never
the phone itself, never an address with a user part, never the internet.
The same check stands before every request to a TV. Redirects are not
followed, an answer is read up to 64 KB, at most 32 devices are asked per
look, each once. A name is plain text cut at 80 characters. A screen id is
letters, digits, `-` and `_` or it is not taken; a screen a TV names is
taken only if the lounge knows it.

**On which network.** On Android 6 and later the search and every request
to a TV are bound to the phone's Wi-Fi (or cable) network, so a phone that
also has mobile data sends none of it there; with no such network the
screen says the phone is not on Wi-Fi and nothing is sent.

**Permissions: none added, none asked of the person.**

- Sending the search and hearing its answers needs only `INTERNET` (the
  answers come back addressed to the phone, not to the group).
- The Wi-Fi **multicast lock** is taken for the seconds of a look under
  `CHANGE_WIFI_MULTICAST_STATE`, a permission that asks the person nothing
  and that **SmartTube's own manifest already has** for its DIAL server.
  `apply.py` now stops if it, `INTERNET` or `usesCleartextTraffic` leave
  their manifest. Without the lock the look is tried anyway.
- `NEARBY_WIFI_DEVICES` is for Wi-Fi scanning, Wi-Fi Direct and Wi-Fi Aware.
  Sockets on the network the phone is already on do not need it. Not asked.
- **Android's local-network permission** (announced with Android 16, where
  it is opt-in for testing; planned to be required of apps that target a
  later level): eutube targets level 34, so it is not asked for and not
  needed today. **The day the target is raised to a level that enforces
  it, looking for TVs, asking a TV, eutube's own carrier (§8) and its
  finding (NSD) all need the person's leave**, and that is a decision for
  Jim then. `DialFind.ENABLED` is the one switch in code for the look; it
  is on. This paragraph is from the platform's announcements as known to
  the builder, not from a device.

**What it shows on the network.** While a look runs, any device on the same
network can see that this phone asked for DIAL screens. A TV that is asked
sees the phone's address and the request; the launch carries the made-up
pairing code and nothing else of the phone. That code travels over plain
http on the local network (DIAL has nothing else): someone listening on the
same Wi-Fi in that moment could use it to link to the same TV. That is
DIAL as YouTube's own app speaks it, and the lounge's own limit from §1:
**any device on the same Wi-Fi can link to a TV that shows itself this
way**. eutube's own carrier (§8) remains the link that needs the person at
both screens.

**What the TV must have on: nothing** (Jim, 2026-12-08: "detect one another
no set up needed"). eutube on a TV turns on SmartTube's "Show in YouTube cast
list (DIAL)" by itself, once, at its first start
(`common/…/com/eumeter/eutube/tv/TvInCastList.java`, one edit in
`RemoteControlData`); it listens from then on, also after the TV restarts.
Turned off by the person it stays off. Never on a phone. What it means: anyone
on that Wi-Fi can send a video to the TV, as with any TV that has YouTube's
own app. **SmartTube itself** still needs that switch (Settings › Remote
control). A cast that arrives while eutube is not on screen can open the
player only with Android's "display over other apps" leave, which eutube does
not ask for by itself; with eutube on screen nothing is needed.

**Not verified, by name.** Whether YouTube's lounge still answers
`get_screen` for a code registered through a launch (the same unverified
address §2 depends on); the launch body's exact fields (`theme=cl` is what
SmartTube's server expects to see and ignores); whether a real TV's app
state carries `screenId` as written here; how phones' Wi-Fi drivers treat
the search with and without the lock; Android 16's behaviour with its
opt-in restriction turned on.

## 18. The screen, and the rules behind it

**The plain case** (`ui/PhoneRemoteActivity`, rules `RemoteUi.tvs`,
`RemoteModel.choose` / `linkFound` / `looked`):

- What waits to play, with Cancel (only when something waits).
- One line of state, only while there is one: "Connecting to …",
  "Connected to …", or why it failed with Try again. Not linked and nothing
  going on: no line.
- While linked: what the TV plays and its controls, as before.
- **The TVs, each a row with its name, one tap.** The ones linked before
  first, newest first; then the ones that answered on this network just
  now. A TV linked before that also answered is one row, not two.
- Under them only what is true now: "Looking for TVs on this Wi-Fi…";
  or, when a look found none and none is linked, that none answered and
  what to do (same Wi-Fi; on the TV, Settings › Remote control and "Show in
  YouTube cast list (DIAL)"; or the TV's code); or that the phone
  is not on Wi-Fi. **Look again.**
- **Link with the TV's code**, on the plain screen since 2026-12-20, open by
  itself when no TV was found.
- **More**: eutube's own link on this network (the
  eutubes that announce themselves, the address field) · Your TVs (Rename,
  Forget) · what the link is and is not · the carrier's debug log. It opens
  by itself only to show a complaint about something typed there.

**Almost auto.** "Play on TV" on a card or in the player, then:

- one TV linked before: it is connected to and the video goes there
  (as before);
- no TV linked before and **exactly one TV answers** the look: it is
  linked, connected to, and the video goes there, with no tap. Only once
  the look is over, so that a second TV has had its chance to answer;
- several: the video waits, the person taps one.

Without a video waiting nothing is ever linked by itself.

**Remembered.** A TV linked by being found is kept like any other (on the
phone only, `remote.devices`) and offered first next time, under the name
the person gave it. Which found device it is, is kept beside it
(`remote.found`: the id the TV announces → the screen's id; on the phone
only, not in the settings file). Tapping it while it answers on this
network asks it again there, so a screen id the service has changed since
is followed and the row stays one row with its name; when it does not
answer here (another network, or DIAL off), it is reached as it was linked,
through the lounge. Forget drops both, and Undo brings both back.

**Tests** (`DialTest.kt`): `DialTest` 23 (the texts and their checks on
records written by hand in the shape of SmartTube's `DialServer` and of a TV
that names its screen; the whole of steps 4 to 5 against a fake TV and a
fake lounge: launched with a code made here, the lounge asked again with a
pause, a named screen not launched, a made-up screen not believed, each way
of failing said, giving up stops it, an address that is not local never
asked), `FoundTvTest` 13 (the rules above). `data/DialFind.kt`,
`LocalHttp` and the screen are compiled only.

## 19. Decisions for Jim (round 6)

1. eutube on a TV, shown in the cast list by default: **yes** (Jim, 2026-12-08; built 2026-12-16, §17).
2. **One TV found and a video waiting links by itself.** Wanted, or always
   a tap?
3. **A look each time the screen opens**, plus Look again. Or only on a
   tap?
4. **eutube's own carrier is now under More.** It is the safer link and
   the only one that carries your own sources. A eutube that announces its
   carrier could be shown in the plain list too; pairing it still needs
   the two codes compared.

## 20. The computer as a screen (2026-12-17)

Since 2026-12-20 this is one mode of eutube on the computer; it opens as a window (desktop.md).

Jim: "make sure eutube tv can go on desktop as i requested and gets included with install desktop script, to use as
external monitor controlled by phone eutube remote."

`eutube/desktop/`: the launcher `eutube`, its menu entry and `install.sh` (called by `./install-desktop.sh`, app name
`eutube`; needs eubrowser, whose engine it runs on a profile of its own, `~/.local/share/eutube/profile`). As a TV screen
(`eutube --tv`) it opens **YouTube's own TV page**, full screen, on the screen that is not the computer's own. SmartTube is an Android app and
does not run here; what it does to the page is done by the layer instead:

| File | What |
|---|---|
| `layer/EutubeTv.sys.mjs` | The window: nothing of a browser round the page, the screen chosen and remembered, one window however often it is opened, the bar that comes with the mouse (To <screen>, In a window, Skip marked parts, Phones can find it, Close). Loaded by eubrowser.cfg only when `EUTUBE_TV` is set |
| `layer/EutubeTvChild.sys.mjs` | In the page: advertising taken out of the JSON the page reads, marked parts skipped (SponsorBlock, asked by the first four characters of the video's hash, never by its name), the TV's user agent |
| `layer/EutubeDial.sys.mjs` | Found by phones as any TV is (§17, the TV's half): SSDP on 1900 and the description, on the local network only, no web page may use it (Origin and Host checked); a launch hands the phone's code to the page, which registers it with the lounge |

`tests/tv_screen_test.py` drives all of it in a closed network: a made-up YouTube page, a made-up phone, a made-up
SponsorBlock. **Never run against the real YouTube**: whether it gives its TV page to this engine, and whether a phone
links to it, is for the first real run to tell. Films and series from other
services are here too: films.md, "On the computer".

## 21. A TV that YouTube's app found and eutube did not (2026-12-20)

Jim: "eutube play on th didn't detect smart tube TV app that YouTube native app did find".

**What YouTube's app knows that a look cannot.** SmartTube answers a look on the network only while its "Show in YouTube cast
list (DIAL)" is on, and it is **off** until the person turns it on (SmartTube's `DialServer`, at our pin). YouTube's app also lists TVs it
was linked to before, by a code, through YouTube's own service: such a TV is listed without answering anything. eutube has no way
to ask for that list. So a SmartTube TV with that switch off can be in YouTube's list and cannot be found by eutube, whatever is
sent. **This is the likeliest cause, not a proven one.** The sure way is the TV's code, once: then it is remembered.

**What was too narrow in our look, and is widened** (`core/Dial.kt` `DialLook`, `Dial.describe`, `data/DialFind.kt`):

| Before | Now |
|---|---|
| The question sent twice, a second apart | Five times over three seconds: a TV whose Wi-Fi sleeps misses the first |
| Only the question put to all, which many routers do not pass between devices | When half the look brought no TV, each address of the same **home-sized** network (256 addresses or fewer) is asked the same question once. Larger networks never |
| The TV asked only at the address it writes in its answer | Also at the address the answer came from (a TV on cable and Wi-Fi may name the wrong one). `Dial.local` still checks both |
| With a VPN on, Android refused the socket and the look found nothing, silently | The system's own way to the Wi-Fi is tried, and the screen says a VPN may hide the TV |
| One look, then "Look again" | Quiet looks while the screen is open (§17) |

No permission was added. The computer's remote in eubrowser (§5) has not had the same widening.

**Not proven:** which of these it was on his network, and the code path against YouTube's real service. `DialTest.kt` covers the rules
with a made-up network; the sockets and the screen are compiled only.

## 22. Found, and not linked (2026-12-20)

Jim, on their own TV: "it detected but could not reach, the tv answered but youtube did not link it in time".

**What happened, by the code.** The TV's DIAL service took the launch with our pairing code. The app on the TV then has to start and
register that code with YouTube before YouTube will tell us which screen it is. We asked for 11 seconds and gave up; a TV whose
YouTube is not running needs longer.

| Before | Now (`core/Dial.kt` DialLink, `core/LoungeWire.kt`, `data/LoungeRemote.kt`) |
|---|---|
| Asked YouTube for about 11 s | About 40 s, saying that it waits |
| The code handed over once | A second time after a while: an app that was just starting may have missed the first |
| Only the code's way | A TV that names its screen in its DIAL answer (`additionalData/screenId`) is linked by that, without the code |
| "did not link in time", whatever was wrong | What YouTube answered last, and a separate sentence for a TV without YouTube |
| The session's fields in the address | In the body, as the remotes that are known to work send them |

eutube on a TV (`apply.py`, SmartTube's DialServer) now names its screen in that answer, and registers a code up to four times.

**Not proven:** nothing was asked of YouTube and no TV was at hand. `DialTest`, `LoungeWireTest` cover the rules with made-up answers.
**The sure way stays the TV's own code,** once.
