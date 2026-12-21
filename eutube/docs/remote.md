# eutube: one device controlling another

Jim, 2026-12-04: "ofc with eutube we also would like to ensure cross-device
remote control usage is handy."

This note says what SmartTube already has, what the phone interface now has
on top of it, what should carry a remote in the family and what should not,
and the stages. Read from SmartTube 32.87 (`81ddec7b`).
**Nothing here has been run: not against YouTube, not against a TV.**

The newest part is at the end (2026-12-21): why a TV that was found did not
link (§23), the phone as the remote of the whole TV (§24), and a link that
holds with a VPN on either end (§25). Before it, round 6 (§17 to §19):
finding a TV with no setup and the "Play on TV" screen made plain.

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
  a private IPv4 address (no names: nothing is looked up). Since 2026-12-21
  there is one exception, behind a second switch on the TV that is off until
  turned on: a phone **already paired** may be answered from outside the
  local network (§27). Pairing is not part of it.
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

---

# 2026-12-21: found and not linked, the whole TV, and VPNs

Jim, 2026-12-20: "connect to tv doesnt work - just tried, it detected but could not reach, the tv answered but youtube did
not link it in time. try again, or link with the tvs code. i think we want the tv to be a really thoroughly controlled by
phone as remote, not only eutube even but also as taken to other apps like disney plus or what have you. might need a new tv
app to enable this best? or on phone too? especially nice would be if either/both could be on a vpn and still connected
because they are intrinsically linked. thats the optimal case indeed. but getting basics working is a start."

**Nothing below was tried on a TV or a phone: none was at hand.** The rules run on the JVM against stand-ins on 127.0.0.1
(a stand-in Android TV with real TLS both ways, a stand-in DIAL TV, a stand-in lounge). YouTube was never asked anything.

## 23. Why a TV that was found did not link

§22 gave the TV more time. That was a guess at the cause. Reading the path again, with what is known of the TVs themselves:

**The cause that fits his words.** An Android TV or Google TV answers a look on the network **twice**. Once for SmartTube or
eutube on it (their own small DIAL server, port 8090), and only while that app's "Show in YouTube cast list" is on, which in
SmartTube it is not until the person turns it on. And once **for the TV itself**: its built-in cast receiver (port 8008) also
says "I have a YouTube app". That second one takes our launch with a polite 201 and then nothing: it hands no pairing code to
any app that would register it, and names no screen. YouTube's own TV app stopped taking a code from a launch (ytcast, a
sender that is known to work, says so and links such TVs by the screen they name, or by the TV's code). So the phone showed
"the TV", it "answered", and YouTube was asked forty seconds long for a code nobody had registered. No wait is long enough.

Two things in our code made that the likely outcome:

| Was | Now (`core/Dial.kt`) |
|---|---|
| Every program that answered was a row of its own, two rows for one television, named almost alike, the receiver's often first | **One TV, one row** (`Dial.oneEach`): what answers at one address is one television. The program whose link is sure (its maker is SmartTube, as eutube's is too, or it names its screen) gives the row its name and is asked first |
| The row tapped was asked alone, for the whole wait | The TV's programs are asked **one after the other** (`DialLink.screen`, `FoundTv.also`): the sure one for about 11 s (an app that registers a code does it in two or three), then the other for the whole wait, each with a code of its own. The receiver is not launched at all when the app links: launching it would put another app in front |
| "did not say within 40 seconds", and no way on | The sentence says what this is (many Android TVs answer for the TV itself and not for the app), and under it stands **Use the TV's own remote** (§24): the video that waits is opened by the TV itself, with no link through YouTube at all |

With "one TV, one row" a TV that answers twice also counts as the one TV found, so a video waiting goes there without a tap.

**What it does not fix.** A TV on which only the receiver answers (SmartTube with its switch off, no eutube) still cannot be
linked by being found: nothing on it will ever register a code. For that TV the ways are the TV's code (once; then it is
remembered and reached through YouTube from anywhere), turning the switch on in SmartTube, installing eutube (its switch is
on from the first start and it names its screen, §22), or the TV's own remote (§24).

**Not proven.** That this is what happened on his TV: it is the cause that fits the words and the code, read, not seen.
Whether his TV's receiver answers the look at all, and with 201, is for the first try to show. The eubrowser remote on the
computer (§5) speaks the same words in JavaScript and **has the same change since 2026-12-21** (`eu-tv-wire.mjs` `oneEach`,
`sure`; `EubrowserTv.sys.mjs` asks a TV's programs one after the other): its stand-in TV answers twice, is one row, and its
receiver is never started (`tests/tv_wire_test.mjs`, `tests/tv_test.py`). It has no "Use the TV's own remote": that is the phone's.

Tests: `DialTest`, five new (a TV that answers twice is one row and SmartTube is asked, the receiver left alone; the receiver
alone fails after the whole wait; an app that does not link gives way to the other with a code of its own; the failure said
is the one that got furthest; SmartTube is known by its maker or by naming its screen).

## 24. The phone as the remote of the whole TV (built 2026-12-21)

"Play on TV" › **Control the whole TV**, or Settings › TVs. Arrows and OK (held: held on the TV), Back, Home, Menu, volume
and mute (the phone's own volume keys too, while the screen is up), power, rewind / play-pause / forward, **typing** into the
field the TV has open, Delete and Enter, and **Open on the TV**: a button per app (YouTube and the services ticked for films
to begin with; any other by its package name or an https address; the app in front on the TV can be added by one tap). A
film found in eutube's search or browsing (films.md) can be opened "in Netflix on the TV". The TV used last is connected to
when the screen opens; the connection is held only while that screen is up and half a minute after.

**How, and why not a TV app of ours.** Every Android TV and Google TV already carries a remote service (the one Google's own
Home app and Google TV app speak to: "Android TV Remote", version 2). The phone speaks it: two TLS connections on the local
network (pairing on port 6467, the remote on 6466), each side showing a certificate of its own making. The first time the TV
shows six signs, typed on the phone; from then on the phone's certificate is known to the TV, and the TV's is kept by the
phone (`WholeTv.seal`), so that what is typed for the TV (a password, say) is never sent to another device that took its
address. **Nothing is installed on the TV, and no permission was added on the phone**: it is a plain connection under
`INTERNET`, to a private address only (`Dial.local`), by the Wi-Fi itself where Android allows (§25).

**What Android TV permits, honestly.**

| | Without anything new | Would need |
|---|---|---|
| Keys, text, volume, power, opening an app or an address, on an Android TV / Google TV | Yes: the TV's own remote service (built) | |
| Knowing which app is in front | Yes, the TV says its package | |
| Listing the apps the TV has | No: the service does not say. The buttons are the person's own list; an app the TV lacks opens its store page or nothing | eutube on the TV asking Android for the apps a TV's home shows (a line in its manifest, not a permission) and a **new word in our own carrier** to tell the phone, which is closed on purpose: **Jim's call** |
| The same from **eutube on the TV** instead (a TV app of ours as the receiver) | It could **start** another app while eutube is in front (an ordinary intent, no permission). It could **not** press a key inside that app: Android gives key injection to no ordinary app | An accessibility service the person turns on in the TV's settings (and only Android 13+ lets one press arrows), plus a keyboard of ours chosen on the TV for typing. Much asked of the person for less than the TV already does |
| Fire TV | No: Amazon's TVs do not carry Google's remote service | Its own way in is ADB over the network, a developer switch on the TV: **Jim's call** |
| Roku, Apple TV, Samsung (Tizen), LG (webOS) | No | A protocol each, written each |
| Voice | Not built (the service takes a microphone stream) | The phone's microphone: a permission the phone face does not have |

So the answer to "might need a new tv app?": **no, not for Android TV and Google TV**, and a TV app of ours could not do as
much without the person granting it an accessibility service. A TV app would be the way only for Fire TV.

Where: `core/TvWire.kt` (every word: the few lines of protobuf needed, the pairing's proof, the keys, `PhoneKey`: this
phone's key and the certificate that carries it), `core/TvLink.kt` (the conversation, plain Java sockets), `core/TvApps.kt`,
`data/TvHub.kt` (the key and the TVs kept; `TvFind`: TVs that announce `_androidtvremote2._tcp`, and the ones found by the
look for TVs that answer on 6466), `ui/PhoneTvActivity.kt`.

Tests: `TvLinkTest` (7), the whole conversation against a stand-in TV on 127.0.0.1 with real TLS and client certificates:
pairing with the code (a slip of the finger is caught on the phone and the TV's code stays up), every state the TV reports,
keys short and held, text into the field the TV named, an app opened, a dropped connection taken up again, another device at
the kept address not spoken to, a TV that does not know the phone, the key read back from the store, messages that are not
messages refused.

**Not proven**: the protocol is Google's and is not published; the field numbers are the ones every open remote uses
(`TvWire`), written from those, **never tried against a TV**. The places most likely to need mending on the first try: the
code's proof (`TvWire.secret`), the typing message, and whether a given TV opens `market://launch?id=<package>` for an app
it has. If pairing fails on his TV, the TV's screen and the phone's sentence together say where.

## 25. A link of our own, and VPNs

**What there is.** Three links, and which needs what:

| Link | Carries | Goes through | Same network needed |
|---|---|---|---|
| YouTube's lounge (§2, §17) | YouTube's videos, to any YouTube screen | YouTube's servers | Only to **find** the TV. Once linked (found, or by the TV's code) it is reached from anywhere, VPN or not, on either end |
| eutube's own carrier (§8) | Anything eutube plays, to a eutube TV | Nothing: phone to TV | Yes |
| The TV's own remote (§24) | The whole TV, any Android TV | Nothing: phone to TV | Yes |

So a link that does not depend on YouTube's pairing exists twice over. What was wrong with both was the VPN case.

**Built now (safe: it narrows where traffic goes, it opens nothing).**

- **Phone on a VPN.** A plain socket goes into the tunnel, and the TV in the room is not at the far end of it. The carrier's
  connections now go out by a socket bound to the Wi-Fi itself (`LocalNetwork.socket`, handed to `CarrierTransport`), as the
  look for TVs (§21) and the TV's own remote already did. Android allows an app this unless the VPN is set to "block
  connections without VPN"; then nothing local can be reached by any app, and the screens say a VPN may be in the way.
- **TV on a VPN.** The carrier chose "the first private address" to listen on. A tunnel has a private address too
  (10.x.x.x as a rule), so with a VPN on, the TV could listen inside the tunnel, where no phone can come, and show that
  address on its screen. It now never takes a tunnel's address and prefers Wi-Fi and cable (`CarrierSocket.pick`, tested).
  Whether the TV's **answers** then leave by the Wi-Fi is the VPN app's choice ("allow local network", "LAN access", split
  tunnelling: most have it, some default it off). An app cannot override that for a socket it accepts.

**Reaching the TV when the two are not on one network** (phone on mobile data, or the VPN on either end forbids
the local network). The first of the three below is **built since 2026-12-21, by Jim's word: §27**; the other two are not,
and are not recommended. As it was written before his answer:

1. **Pair once at home, then reach the TV wherever a path exists.** After pairing, each end holds the other's key, and every
   session proves it (§8). So the address need not be trusted: it only has to lead somewhere. The phone would keep, beside
   the TV's local address, any other address the TV reports for itself inside a sealed session (its address on a private
   overlay such as WireGuard or Tailscale: 100.64.0.0/10, or an IPv6 one), and try them in turn. **What it costs**: the
   carrier's two "local only" checks (`CarrierSocket.isLocal` on both ends, and "only a private IPv4 address may be typed")
   would be loosened *for paired devices only*, and the TV would listen on more than its Wi-Fi address. `eutube/CLAUDE.md`
   says never to loosen those without Jim. **Recommended, behind a switch on the TV that starts off** ("Also reachable
   outside this network, by phones already paired"), pairing itself staying local for good.
2. **The family's own carrier as the go-between** (eusync's device link is Bluetooth, phone to computer; its file carrier
   is the cloud folder the person chose). A sealed line "play this" dropped there by the phone and picked up by the TV
   would work across any network, slowly (seconds to a minute): fine for "play this", useless for arrows. It needs eusync or
   its folder on a TV, which does not exist. **Not recommended now.**
3. **A relay server of ours.** Fast and simple, and the family has no server on purpose. **Not recommended.**

For YouTube's videos none of this is needed: the lounge is already "intrinsically linked" once the TV is linked, and that is
what YouTube's own app relies on. The gap is only our own sources and the whole-TV remote.

## 26. For Jim

1. **§25.1**: may a TV that is already paired be reached at an address outside the home network (behind a switch on the TV,
   off to begin with)? Recommended: yes. **Answered, Jim, 2026-12-21: "eutube definitely trusted tv/phone fine to reach from
   out of network". Built: §27.**
2. **Fire TV**: wanted? It needs the TV's developer switch (ADB). Recommended: only if you have one. **Still open; not built.**
3. **A list of the TV's apps** instead of a list you keep: needs eutube on the TV and a new word in our carrier's closed
   vocabulary ("which apps have you"). Recommended: not yet; the app in front can be added by a tap. **Still open; not built.**
4. **eutube's own carrier on by default on a TV**: today the person turns it on (§8), so a eutube TV is found for YouTube
   videos at once but for your own sources only after a visit to the TV's settings. Recommended: leave off; pairing is
   consent at the screen. **Still open; it stays off.**

## 27. A paired TV reached from outside its network (built 2026-12-21)

Jim, 2026-12-21: "eutube definitely trusted tv/phone fine to reach from out of network". §25.1 as designed, for eutube's own
carrier (§8): what plays, on a eutube TV. **Never tried on a TV, a phone, a router or a real overlay network.** The rules
run on the JVM and over real sockets on 127.0.0.1.

**What the person sees.** On the TV, under Settings › Remote control › Remote control from eutube, below the paired
phones: **Away from this network**, off. The page says, before the switch, what it opens (the TV then listens on every
address it has, and a phone already paired is answered from outside), what the person must have (an address that leads to
the TV from outside, which only their own network can give: a private network of their own that both devices are on, an
IPv6 address the router lets through, or the carrier's port passed on by the router), what eutube does not do (no relay
server of ours, no account: without such an address the switch changes nothing), and that a lost paired phone can then use
the TV from anywhere until it is turned away. On, it lists the TV's other addresses. On the phone, Play on TV › More › the
TV's row › **Away**: the addresses the TV gave, and a field for one's own (a home's address or a name for it).
A remote that links from outside is said so on the TV's screen ("… is linked as a remote, from outside this network").

**How.**

- **The TV** (`TvCarrier`, `CarrierSocket.serveWide`): with the switch on, the one port is bound on every address, and each
  connection is judged as it comes (`CarrierSocket.fromOutside`): it is the room's only when it came from a local address
  to the TV's own local address; every other is from outside, a tunnel's private address and another program on the TV
  included. With the switch off nothing changed: one address, the local one, and anything not local closed unread.
- **A connection from outside** gets a stricter session (`CarrierScreen.session(…, outside = true)`): **pairing is never
  answered**, whether or not the pairing screen is open; the greeting that names its sender (§8, "hi <id> …") is never
  answered; the only thing that is, is a **knock**.
- **The knock** (`CarrierCrypto.knock`): "hi2 <fresh key> <nonce> <mac>", the MAC keyed from DH(the phone's identity key,
  the TV's identity key), which only the two paired devices can work out. The TV tries its paired phones' knock keys
  (the newest 32) and answers, as it answers a greeting, only when one fits and that knock was not heard before; otherwise
  **not a byte**, and the connection ends. The session then runs exactly as in §8 (fresh keys both ways, DH of the fresh
  keys and of the identity keys, every line sealed and counted). The phone's id is not on the wire, and nothing in one
  knock is in the next.
- **How the phone knows where** (`CarrierReport.Reach`, the one word added to the closed vocabulary): when a phone
  links, the TV tells it, sealed, its other addresses (`CarrierSocket.reach`: at most six, numbers only, never its local
  one, never one that means "this cable only"), or an empty list when the switch is off, which drops the ones kept. Only a
  phone that said in its first sealed line that it knows the word is sent it (an end of the first version would take an
  unknown word for the end of the session). The phone checks every one (`CarrierWire.hostPort`: a number address with a
  port; no name, nothing looked up, not the phone itself) or drops the whole report. It is a report, not a command: a
  phone cannot say it.
- **The phone** (`CarrierTransport.connect`): the local address first, by the Wi-Fi itself as before (4 s when there is
  more to try); then the addresses the TV gave, then the one the person typed (`typed`: numbers, or a name with a dot;
  no scheme, no path), each by an ordinary socket (so a private network's tunnel carries it), each with the knock, 6 s to
  connect and 15 s to open. The first that opens is the session. The address kept for home is not changed by it.
  A typed name is looked up when the person links, not before.

**Hostile pass (2026-12-21).** What was asked, what was found, what was done.

| Who, and what they try | What they get | Done |
|---|---|---|
| Someone who finds the port from outside and sends anything: HTTP, a pairing, a greeting under an id they saw on the home network, a knock they made up, an over-long line | The port accepts and closes. Not a byte comes back, so nothing says eutube is there | Found in the design as first built (the greeting of §8 is answered alike to everyone, which from outside would have named the program to any scanner): the knock replaced it for outside. Tests `aStrangerFromOutsideGetsNotAWordWhateverItSends`, `fromOutsideAStrangerOnTheSocketGetsNothing…` |
| The same, to pair while someone at home has the pairing screen open | Nothing: pairing from outside is refused before the gate is asked, and does not count against it | Test `pairingIsNeverAnsweredFromOutsideEvenWithThePairingScreenOpen` |
| Someone who records a paired phone's connection from outside and sends the knock again | Nothing, while the TV has run since (it remembers the last 4096 knocks it answered). **After the TV's app restarted** the old knock gets one line back (a fresh key and nonce) and then nothing for 15 s: they learn that the TV is running at that address, which the recording already told them. They cannot go on: the session needs the identity key | Kept in memory only, on purpose (a TV's clock is not to be trusted for a time window). Test `aRecordedKnockSentAgainIsNotAnswered` |
| Someone who watches the network the phone is on, to follow the phone by its id | From outside there is no id on the wire; two knocks share nothing | Found: §8's greeting carries the id in the clear, fine in the room, a tracker on mobile data. Test `theKnockDoesNotNameThePhone` |
| Someone who changes a recorded knock (the key, the nonce, the MAC) | Nothing | Test `aChangedKnockIsNotAnswered` |
| Someone outside who opens connections and says nothing | Two are held for 15 s each, the third is closed at once. **The room's four places are not theirs to fill** | Found: outside connections first shared the four places and the two minutes a pairing may take, so one outsider could have kept the room's phones out. A count and a time of their own. Test `connectionsFromOutsideCannotTakeTheRoomsPlaces`. Not fixed: by holding both they keep a paired phone **outside** out for as long as they keep at it |
| A stolen or lost paired phone | The TV from anywhere, as the phone had it at home: the closed vocabulary of §8, until the person turns it away at the TV (at once, and for good). The TV says on screen that a remote linked from outside | Not fixable in the carrier: the phone's key is in the app's private storage, not in hardware, and is not behind the phone's lock. Said on the switch's page. A paired phone can make the TV fetch an http(s) address as media, **now also one inside the home, without seeing the answer** (it learns only whether it plays) |
| A phone turned away | Its knock is not answered | Test `aPhoneTurnedAwayKnocksInVain` |
| The TV's address outside changes (a new IPv6 prefix, a new public address) | The phone asks the old one and then the others; the TV gives its list again, whole, every time the phone links, at home or away. A name the person typed follows whatever they point it at | Stale until the next link at home: then said ("did not answer on this network or at its addresses outside it"). Tests `aPairedTvIsReachedAtTheAddressItGave…`, `aTvThatTurnedTheSwitchOffTakesItsAddressesBack` |
| Someone else now has the address the TV had, or controls the name | They get one knock: a fresh key, a nonce and a MAC they cannot check. They can answer in the right shape; the phone's next line is sealed with keys they cannot make, their answer to it does not open, and nothing that waits to play is sent. They learn that a eutube phone asked | Test `whatAnswersAtAnAddressOutsideWithoutTheTvsKeyIsToldNothingAndGetsNoCommand` |
| A paired TV that lies about its addresses (a TV someone else controls) | It can make the phone open up to six connections to number addresses of its choosing and send one knock line to each. No name is looked up for it, the phone itself is never one, and nothing but that line is sent | Bounded in `CarrierWire.hostPort` and the report's check; test `aReportOfAddressesIsCheckedWholeOrIsNothing` |
| A router that passes the port on and writes its own local address as the sender | Such a connection looks like the room's. It can ask to pair, and gets what anyone in the room gets: a code, only while the pairing screen is open, and nothing kept unless someone at the TV presses Allow on a code that matches a phone in their hand | Not fixed: the TV cannot tell. Pairing is consent at the screen |

Found on the way, and older than this: the TV's list of live connections was copied without its lock, so a connection that
ended at the moment the TV told its remotes something, or was switched off, could throw; on a TV that thread's fall would
have ended the app. Anyone who can connect could have tried for it, more easily once the port is open wider. Copied under
the lock now (`CarrierSocket.Server.now`); the test that caught it is `connectionsFromOutsideCannotTakeTheRoomsPlaces`.

Also checked: a session from outside is held to the same vocabulary and cannot start a pairing; nothing sealed is said before
a session is open; an end of the first version is not sent the new word (`aPhoneOfTheFirstVersionIsNotToldTheNewWord`).

**What it does not do.** It makes no path: no relay, no hole-punching, no asking a server for the home's public address,
no opening of the router by UPnP. The whole-TV remote (§24) is not part of it: that is Google's service on the TV, which
listens where it listens. For YouTube's videos the lounge already reaches a linked TV from anywhere (§25).

**Not proven** (no device): that Android lets the port be bound on every address on a TV and gives the address a
connection arrived at as §27 reads it (`Socket.getLocalAddress`); what a given VPN app on a TV does with a connection that
comes in by the Wi-Fi while its tunnel is up; that a phone's ordinary socket reaches a private network's address while
another VPN is the active one; IPv6 through a real router. Compiled only: the switch and its page on the TV, the phone's
Away dialog.

Tests: `CarrierAwayTest` (14), `CarrierSocketTest` (three more, over 127.0.0.1), `CarrierTransportTest` (five more: the
phone's whole end against a stand-in TV on 127.0.0.1 that judges every connection to be from outside; the addresses asked
for are made-up ones, led to the stand-in by the test's socket).
