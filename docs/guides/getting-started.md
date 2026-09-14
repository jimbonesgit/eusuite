# Share a room — two people, one shared space

For two people who each already have eumeter and eusync on their phone,
with their own backup to Google Drive working, who now want a room they
both record into.

About ten minutes, and most of it is on one phone.

Neither of you has to be the experienced one. One of you makes the room and
sends an invite; the other accepts it. That's the whole shape.

- **the host** — makes the room and sends the invite
- **the joiner** — accepts it

Pick who is who now. It doesn't matter which of you it is, and it doesn't
make that person an administrator of anything except who else can get in.
Steps only one of you does are marked **[host]** or **[joiner]**; everything
else you both do.

## What a shared room is

A room is a separate homescreen you walk into. It has its own panels, and
what you record inside it belongs to the room rather than to your personal
record.

Shared, that room becomes a space you are both inside. Anything either of
you records in it, the other sees after the next sync.

**Nothing else is shared.** Your personal record, and any other rooms you
have, were never part of it — not visible, not carried, not touched. The
room is the only thing that crosses over.

Physically, the room is one folder in the **host's** Google Drive. The host
isn't given anything extra by that; it just has to live somewhere, and the
host's Drive is where it lives.

---

## Before you start — check three things each

The rest of this guide assumes all three. They take a minute to confirm and
save a confusing failure later.

1. **eumeter has a storage folder.** Open eumeter → **Settings** →
   **Storage folder**. It should name a folder, not read *Not set*.
2. **eusync is signed in and syncing.** Open eusync. The home screen shows
   **Signed in:** with your Google address, and pressing **Full check**
   reports files moving rather than an error.
3. **You have each recorded something.** A completely empty record makes
   every later step harder to tell apart from a failure.

Also set your name, once, in eusync under **Names & identity**. It's what
the other person sees next to anything you record in the room, and a room
with two people called *(unnamed)* in it is no fun.

> **Are you on the same Google account?** You need to know the **email
> address the joiner signed into eusync with** — not necessarily the one
> they read mail on. The joiner can read it off eusync's home screen, next
> to **Signed in:**. The host needs it in Part 2.

---

## Part 1 — Make the room **[host]**

Rooms are made in **eumeter**, not eusync, and only from the home screen.

1. Tap **+** in the home header → **New room**.
2. Give it a **Name**. That name becomes a real folder, so keep it simple —
   letters and spaces, nothing exotic.
3. Decide how the room behaves with **Use sessions in this room** on the
   same form:
   - **Off** (the default) — record freely; the room is an organisation
     space, and entries link to a session only while one happens to be
     running. Good for a shared room that is simply a space you both keep
     things in.
   - **On** — recording needs a running session, and entries link to it, so
     sessions export as units. Good for anything you measure per sitting.

   If you're not sure, leave it **off**. It's the less surprising of the two
   for a first shared room, and you can change it later in the room's
   settings.

> **Entering a room never starts a clock.** Walking in is just walking in —
> look around, set it up, leave again, and nothing has been recorded.
> Sessions only ever start because you started one.

**Make a NEW room for this rather than sharing an existing one.** If a room
already holds content in your personal record, sharing it **takes that
content out** — from then on it lives only in the room, where the other
person can see it. Nothing gets deleted, but it stops being private and
undoing it later doesn't put it back. eusync warns you in red if you pick
such a room. A room made fresh has nothing to lose, which is the whole
reason to make one.

Then open **eusync** and press **Quick sync** once.

The room has to reach Drive before it can be shared. If you skip this,
sharing waits for it — the screen says *"Putting … on Drive first"* — so
pressing the button first only makes the next part instant.

---

## Part 2 — Share it and send the invite **[host]**

Open **eusync** → **Share a room**.

1. Your unshared rooms are listed. **Tap the one you just made.** Tapping
   only selects it — nothing is shared until the next step.
2. Read the screen. A plain room says your record and your other rooms stay
   private. A room that would leave your personal record says so **in red** —
   if you see red and didn't expect it, go back and make a fresh room.
3. Set **Your name in this room**. Each room keeps its own name for you, so
   a pseudonym here and your real name elsewhere is fine. If you have no
   default name yet, it offers to make this one your default.
4. Tap **Share this room**.

Because your record already lives in Drive, the room folder is already
there. eusync shares it **in place** — it flips the permissions and copies
nothing. The room's own screen opens.

### Let the joiner in — by email

On the room screen: **Access** → **Show members & invite window**.

Type the joiner's Google address (the one from their eusync home screen)
into **Invite by email** and tap **Invite**.

That grants that one account access, which you can withdraw later. Leave the
**Invite window** switch alone — it's a looser option for inviting people
you can't name, and you don't need it here.

Both of you will now appear under **Access** as `email · role`. **Evict**
removes someone without disturbing anyone else.

### Send the invite

Still on the room screen, tap **Show invite (code + QR)**, then the big
**Send the invite** button.

Your phone's usual share sheet opens — messages, email, whatever you two
use. It sends a short message that explains itself at the other end,
containing:

- what this is,
- the invite code (what the joiner pastes into eusync),
- a Google Drive link to the room,
- a line warning them that Google will ask them to pick the room under
  *Shared with me*.

**Copy invite** puts the same message on the clipboard if you'd rather paste
it somewhere yourself. If you're sitting together, the joiner can just scan
the QR instead and you can skip sending anything.

> **The invite code is safe to send over anything.** On Drive it opens
> nothing by itself — it only *names* the room. The email invite you just
> did is what actually opens the door. (A room hosted on your own server is
> the opposite: that invite really does carry access. Not what you're doing
> here.)

---

## Part 3 — Join the room **[joiner]**

You need to be signed into eusync with **the same Google account the host
invited**. If you're not sure, check the address next to **Signed in:** on
eusync's home screen and confirm it with the host.

1. Open **eusync** → **Join a room**.
2. Paste the invite into the **Invite** field. Paste the whole message the
   host sent — eusync finds the code inside it. Just the code line works
   too, as does a plain Google Drive folder link on its own. (If the message
   leads with a link that opens eusync, tapping it lands here with the invite
   already filled in.)

   **Scan the host's QR** works instead if you're sitting together, and
   saves the copy-paste entirely; it uses the system scanner, so eusync
   never asks for camera access.
3. Set **Your name in this room**.
4. Tap **Join**.

### Then Google asks you to pick the room's files

You are picking *files*, not the room: Google grants eusync access one
file at a time, and picking a folder on its own grants nothing inside it.
Every file in a shared room is made by the host — the record
(`data.json`), `revoked.json`, and a `journal` folder holding the host's
journal and six empty slots that joining devices write into.

Google's chooser opens **on *your* Drive, so the room is not on the first
screen** — it lives in the host's Drive, under *Shared with me*.

1. Open **Shared with me** (a tab, or the **☰** menu), or search for the
   room's name.
2. Open the folder **named after the room**. Inside: `data.json`,
   `revoked.json` and a `journal` folder.
3. **Select all three** — tap each once so it highlights. Tap the `journal`
   folder once; don't open it yet.
4. **Open `journal`** and select **every file in it**, then tap **Select**.

eusync checks the pick. If part of the room is still unseen, a **Nearly
there** screen names what is missing and offers the chooser again; earlier
picks stay picked. Once complete, it's complete for good.

If you shared a room with a build older than 13 September 2026, the host
taps **Check / prepare** under **Joiners' files** on the room's page in
eusync first. A Drive room carries everything you type, tap or tick, but
not audio recordings made inside it.

### You're in

eusync pulls the room down. Open **eumeter** and the room is a door on your
home screen — tap it to walk in. Nothing to import or link; it arrives by
itself. If the door is missing, the room's page in eusync has **Show door
on home**.

From here on it's automatic in both directions. Anything either of you
records inside the room flows to the other; anything outside it stays
private.

---

## Checking it worked

Do this once, together — it's the difference between believing it works and
knowing it does.

1. **[joiner]** Record something inside the room. Anything.
2. **[joiner]** Open eusync, press **Quick sync**.
3. **[host]** Open eusync, press **Quick sync**.
4. **[host]** Open eumeter and walk into the room.

The joiner's entry should be there, under the joiner's room name. Then do it
the other way round, host to joiner, because the two directions can fail
independently.

**Sync history** in eusync names what actually moved — it's the fastest way
to tell "nothing changed" from "nothing happened."

If an entry hasn't arrived, give it a minute and sync again before assuming
it's broken. eusync carries on a 15-minute pass of its own, and the two
buttons only ever hurry it along.

---

## When something goes wrong

| What you see | What it is |
|---|---|
| Joiner: Google's chooser opens, but the room isn't in it | Almost always: you are looking at your own Drive. Switch to **Shared with me** (tab or ☰ menu), or search the room's name. If it isn't there either, the host's email invite hasn't landed on this account — check the address next to **Signed in:** matches what the host typed under **Invite by email**. |
| Joiner: The chooser shows a list of files, not folders | You tapped *into* the room. That's fine — tap **Select** to choose the folder you're in, or go up one level and select it from outside. |
| Joiner: "Google returned without showing the folder chooser" | The chooser was dismissed before anything was picked. Start the join again; the pick has to happen once. |
| Joiner: "That doesn't look like an invite." | Nothing recognisable got pasted — the code went missing somewhere between the two phones. Ask the host to send it again, or scan their QR instead. |
| Joiner: "That isn't the room in the invite" | A different folder got picked. The message names the right one — start the join again and look under **Shared with me**. |
| Joiner: "Drive picker isn't set up" | This build of eusync was made without the Picker API key. Not fixable on the phone; whoever built it has to add it (see the developer notes below). |
| Joiner: "eusync couldn't open that room" | The room is there; this phone hasn't been let in yet. Try the join again and pick the room under **Shared with me** when Google asks. If you already did, check the host actually invited **this** Google account. |
| Joiner: "opened, but eusync can't see anything inside it" | The host hasn't synced the room yet. Ask them to open eusync and press **Quick sync**, then join again. |
| Joiner: "This room lives on Google Drive — sign in first" | Sign in with the account the host invited, not a different one. |
| Host: "hasn't reached Drive yet" when sharing | eusync waited for it and carried it, and it still isn't there. Run **Full check** once, then share again. |
| Host: no rooms listed under **Share a room** | Either there are no unshared rooms, or the room hasn't synced. Make it in eumeter, sync, then look again. |
| The room's door vanished from home | Room page in eusync → **Show door on home**. |
| "Unable to resolve host" | Not DNS — the network path is blocked. Try another network; **Connection check** in eusync's menu says what it found. |
| Nothing syncs, no error | Being offline ends a run quietly on purpose. It resumes by itself when a usable network appears. |
| "Android is restricting eusync" card | Battery optimisation is holding background sync back. Tap **Open settings**, allow background running, then **Re-check**. |
| eusync shows the welcome screen again | It lost its folder. Point it at eumeter's folder again — sync state survives. |
| Signed out of Drive after about a week | The build's Google project is still in Testing. Only the developer can fix it; see below. |

> **eumeter has its own folder-based sharing — you do not need it here.**
> Manage › Rooms offers **Share to a folder (no eusync)…** and **Join a room
> from a folder (no eusync)…**, a manual mechanism for Syncthing, USB sticks
> and hand-managed cloud folders. It has no invite codes. Following this
> guide, do all sharing and joining in eusync.

Neither app ever needs an account of ours, and nothing is stored on any
server we run. The host's Drive holds the room; each of you holds your own
record.

---

## Appendix A — If you don't have the apps yet

Skip this if you both already have eumeter and eusync installed with backup
working. It's here so the guide stands alone.

### The two apps, and why there are two

| App | What it does |
|---|---|
| **eumeter** | Records everything. Has no internet permission at all — it physically cannot send anything anywhere. |
| **eusync** | The carrier. The only app with network access, and it can only ever touch the folders you point it at. |

You need both. eumeter writes your record to a folder on the phone; eusync
carries that folder to Drive and brings other devices' changes back. Shared
rooms travel the same way.

### Install

There is no Play Store listing yet, so the apps install from files. Whoever
gave you eumeter sends you two APK files, roughly 4 MB and 9 MB.

> **Both files must come from the same build.** The two apps talk to each
> other through a permission that only works when they are signed with the
> same key. Mixing a release APK with a debug one, or files from two
> different machines, makes them stop talking silently. Install the pair you
> were sent, together.

1. **Open the eumeter file** from Files, Downloads, or the message it
   arrived in.
2. Android says it can't install apps from this source. Tap **Settings** on
   that prompt, turn on **Allow from this source**, back out, tap the file
   again.
3. Tap **Install**. If Play Protect warns about an unrecognised app, choose
   **Install anyway** — that warning is what an app outside the Play Store
   looks like, not a verdict about this one.
4. **Repeat for the eusync file.** The permission toggle is per-source, so
   you may have to allow it once more.

### Set up eumeter

Open **eumeter** first — eusync has nothing to carry until eumeter exists.

1. Walk through the intro.
2. **Settings** → **Storage folder**. Tap the row (it reads **Not set**).
   The picker opens inside Documents — tap **Use this folder**. eumeter
   makes an `eumeter` folder inside whatever you pick, so your files stay
   separate from it.

> **It must be a folder on the phone.** Pick Google Drive and eumeter
> refuses, explaining that it records on this phone and never touches the
> internet — carrying your record to Drive is eusync's job. That's the
> design, not a fault.

3. **Record something.** An empty record gives eusync nothing to carry and
   makes the next part harder to confirm.

**Include in Android backup** is a separate switch, off by default. It's
about Android's own device backup, not eusync. Leave it alone.

### Connect eusync to Drive

Open **eusync**. The welcome screen offers three doors; take the first:
**I already use eumeter on this phone**.

1. Tap **Continue**, then pick the *same* folder eumeter uses — the
   `eumeter` folder itself, not the Documents folder containing it — and tap
   **Use this folder**. Android asks this once, ever. eumeter shows the exact
   folder under **Settings › Storage folder** if you need to check.
2. At **Where does your record sync?**, tap **Google Drive**.
3. Sign in. Expect an "unverified app" screen — continue past it. eusync
   asks only for access to files it creates itself; it can never see the
   rest of your Drive.

   There is no folder to choose. eusync creates one folder named **eumeter**
   at your Drive root and uses it — that's the whole setup.
4. Allow notifications when asked. That's how sync tells you what happened.
5. Press **Full check**. It should report files going up, and one **eumeter**
   folder appears at your Drive root.

Backup is automatic from here: eumeter hands off to eusync whenever it
writes, plus a background pass every 15 minutes. **Quick sync** (just what
changed) and **Full check** (compares every file) force it. There is no
schedule or wifi-only setting to configure — deliberately.

Set your name once under **Names & identity**, then come back to the top of
this guide.

---

## Appendix B — Developer pre-flight

Only the person **building and handing out the APKs** does this, once. If
you were given the apps by someone else, none of this is yours to do — but
three of the failures in the table above are caused by skipping it, which is
why it's written down.

### 1. Register both signing keys

Drive sign-in only works if Google recognises the signing key of the exact
APKs you hand out — **and debug and release builds use different keys.** A
dev phone running a debug build proves nothing about the release APKs.

Register BOTH fingerprints as Android OAuth clients for `com.eumeter.eusync`
in the Google Cloud console:

| Build | SHA-1 |
|---|---|
| debug (dev phone) | `B5:16:F2:50:DE:CA:6E:D0:A4:8F:FA:94:CF:B6:0C:8C:24:5A:23:5D` |
| release (what you hand out) | `3F:46:2E:32:F6:2C:C0:06:8C:46:66:74:8D:42:1C:3E:64:BA:2F:D1` |

Miss the release one and the new user gets *"Google sign-in isn't switched
on in this build of eusync"* — which reads like a broken build but is purely
this registration. Print the fingerprint of any APK with:

```bash
~/Android/Sdk/build-tools/*/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

### 2. Provide the Picker API key — joining needs it

**Without this key, nobody can join a Drive room at all.** The join step
ends at *"Drive picker isn't set up"*, and there is no workaround on the
phone.

eusync asks Google only for `drive.file` — files this app created — which is
what keeps the consent screen gentle and the scope non-restricted. The cost
is that a room folder created by the *host's* eusync is invisible to the
joiner's: Drive answers 404, and `files.list` returns an empty list rather
than an error. A Drive permission grant does not fix that; being *allowed*
to read a folder and having *authorised this app* for it are two different
gates, and an invite can only ever satisfy the first. The user picking the
folder in Google's own chooser is the second gate's only key that doesn't
mean asking for "see and edit ALL your Drive files".

That chooser needs a browser API key:

1. Cloud console, same project as the OAuth client → **Library** → enable
   **Google Picker API**.
2. **Credentials** → Create credentials → **API key**, restricted to the
   Picker API.
3. Copy `drive-picker.properties.example` to `drive-picker.properties` at
   the repo root and fill in `apiKey=`. The file is gitignored; the build
   reads it at configuration time.

Build with the file absent and the app says so plainly rather than opening a
blank chooser — but it still can't join.

### 3. Publish the consent screen

Confirm the OAuth consent screen is **In production**, not Testing. In
Testing, Google silently expires everyone's sign-in after 7 days —
reconnecting only buys another week. `drive.file` is non-restricted, so
publishing needs no verification review. The "unverified app" warning stays,
which is fine.

### 4. Build the pair

```bash
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home=<android-studio>/jbr --no-configuration-cache \
  :app:assembleRelease :eusync:assembleRelease
```

```
app/build/outputs/apk/release/app-release.apk        ← eumeter
eusync/build/outputs/apk/release/eusync-release.apk  ← eusync
```

Send both files from the same build, by any means — email, a Drive link,
USB.
