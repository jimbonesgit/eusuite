# Getting started — install eumeter and share a room

About fifteen minutes, most of it waiting for installs.
This guide takes a brand-new user from an empty phone to a working record
that backs up to Google Drive, and joins them to a room shared by someone
who already uses eumeter.

Written for two people:

- **the host** — already uses eumeter, already backs up to Drive
- **the joiner** — brand new, will back up to their own Drive, and will
  share a room with the host

Anything only one of you does is marked **[host]** or **[joiner]**.

## The two apps, and why there are two

| App | What it does |
|---|---|
| **eumeter** | Records everything. Has no internet permission at all — it physically cannot send anything anywhere. |
| **eusync** | The carrier. The only app with network access, and it can only ever touch the folders you point it at. |

You need both. eumeter writes your record to a folder on the phone; eusync
carries that folder to Drive and brings other devices' changes back. Shared
rooms travel the same way.

---

## Part 1 — Get the two APK files

There is no Play Store listing yet, so the apps install from files.

**Where they are.** Built from this repo, the release APKs land at:

```
app/build/outputs/apk/release/app-release.apk        ← eumeter
eusync/build/outputs/apk/release/eusync-release.apk  ← eusync
```

If they are not there, or are older than the current code, build them from
the repo root:

```bash
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
  -Dorg.gradle.java.home=<android-studio>/jbr --no-configuration-cache \
  :app:assembleRelease :eusync:assembleRelease
```

**Getting them to the new user.** Any file transfer works — email the two
files, drop them in a Drive folder and share the link, or use USB. They are
about 4 MB and 9 MB.

> **Both files must come from the same build.** The two apps talk to each
> other through a permission that only works when they are signed with the
> same key. Mixing a release APK with a debug one, or files from two
> different machines, makes them stop talking silently. Send the pair.

### Pre-flight, once, before you send anything **[host]**

Drive sign-in only works if Google recognises the signing key of the exact
APKs you are handing out — **and debug and release builds use different
keys.** Your own phone running a debug build proves nothing about the
release APKs you send someone else.

Register BOTH fingerprints as Android OAuth clients for
`com.eumeter.eusync` in the Google Cloud console:

| Build | SHA-1 |
|---|---|
| debug (your dev phone) | `B5:16:F2:50:DE:CA:6E:D0:A4:8F:FA:94:CF:B6:0C:8C:24:5A:23:5D` |
| release (what you hand out) | `3F:46:2E:32:F6:2C:C0:06:8C:46:66:74:8D:42:1C:3E:64:BA:2F:D1` |

Miss the release one and the new user gets *"Google sign-in isn't switched
on in this build of eusync"* — which reads like a broken build but is purely
this registration. Print the fingerprint of any APK with:

```bash
~/Android/Sdk/build-tools/*/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

Also confirm the OAuth consent screen is **In production**, not Testing.
In Testing, Google silently expires everyone's sign-in after 7 days.

---

## Part 2 — Install on the phone **[joiner]**

1. **Open the eumeter file** (`app-release.apk`) from Files, Downloads, or
   the message it arrived in.
2. Android will say it can't install apps from this source. Tap
   **Settings** on that prompt, turn on **Allow from this source**, then
   back out and tap the file again.
3. Tap **Install**. If Play Protect warns about an unrecognised app, choose
   **Install anyway** — that warning is what an app outside the Play Store
   looks like, not a verdict about this one.
4. **Repeat for `eusync-release.apk`.** The permission toggle is per-source,
   so you may have to allow it once more.

You now have two icons: **eumeter** and **eusync**.

---

## Part 3 — Set up eumeter **[joiner]**

Open **eumeter** first. eusync has nothing to carry until eumeter exists.

1. Walk through the intro when it appears.
2. Go to **Settings** and scroll to **Storage folder**.
3. Tap the row (it reads **Not set**). The picker opens inside Documents —
   just tap **Use this folder**. eumeter makes an `eumeter` folder inside
   whatever you pick and keeps the record in there, so your files stay
   separate from it. (Picking an existing `eumeter` folder works too — it's
   used as-is rather than nested again.)

> **It must be a folder on the phone.** If you pick Google Drive, eumeter
> refuses it and explains why: *"Pick a folder on this phone — that folder
> lives in a cloud service. eumeter records on this phone and never touches
> the internet — carrying your record to Drive or a server is eusync's
> job."* That's the design, not a fault. Drive gets connected in Part 4.

4. **Record something** — anything, a quick check-in. An empty record gives
   eusync nothing to carry and makes the next part harder to confirm.

While you're here: **Include in Android backup** is a separate switch, off
by default. It's about Android's own device backup, not eusync. Leave it
alone.

---

## Part 4 — Connect eusync to Drive **[joiner]**

Open **eusync**. The welcome screen offers three doors; take the first:

> **I already use eumeter on this phone**

1. **One-time step — your eumeter folder.** Tap **Continue**, then pick the
   *same* folder eumeter uses — the `eumeter` folder itself, not the
   Documents folder containing it — and tap **Use this folder**. Android asks
   this once, ever. eumeter shows the exact folder under
   **Settings › Storage folder** if you need to check.
2. At **Where does your record sync?**, tap **Google Drive**.
3. Sign in with the Google account you want to back up to. Expect an
   "unverified app" screen — continue past it. eusync asks only for access
   to files it creates itself; it can never see the rest of your Drive.

   There is no folder to choose here. eusync creates one folder named
   **eumeter** at your Drive root and uses it — that's the whole setup.
4. Allow notifications when asked. That's how sync tells you what happened.
5. Back on the home screen, press **Full check**.

It should report files going up. In Drive you'll now see one **eumeter**
folder at the root — created and owned by eusync, and the only thing it can
touch.

From here on, backup is automatic: eumeter hands off to eusync whenever it
writes, plus a periodic background pass. **Quick sync** (just what changed)
and **Full check** (compares every file) are there when you want to force
it. There is no schedule or wifi-only setting to configure — deliberately.

You can watch the same thing from eumeter's side under
**Settings › eusync — backup & sync**, which has a **Back up now** row and
reports when eusync last carried.

Set your name once, under **Names & identity** — it's what the host sees
in the shared room.

---

## Part 5 — Create and share the room **[host]**

The host owns the room; the joiner joins it. Do this on the host's phone.

### 1. Make the room in eumeter

Rooms are created in eumeter, not eusync — and only from the home screen.

1. Tap **+** in the home header → **New room** ("A separate homescreen you
   enter — with its own panels, and optional sessions you start yourself").
2. Give it a **Name**. That name becomes a real folder, so keep it simple.
3. Decide how the room behaves, using **Require a session to record** on the
   same form:
   - **On** (the default) — "Recording needs a running session; entries link
     to it — sessions export as units." Good for anything you measure per
     sitting.
   - **Off** — "Record freely — the room is an organisation space; entries
     link to a session only while one runs." Good for a shared room that is
     just a space you both keep things in.

   Either way, **entering a room never starts a clock.** Walking in is just
   walking in — you can look around, configure and leave without recording
   anything. With the switch on, recording *nudges* you to start a session;
   sessions never start by themselves. You can change this later in the
   room's settings.

Then open **eusync** and press **Quick sync** once. The room has to exist in
Drive before it can be shared — otherwise the next step says *"isn't on
Drive yet — sync your record once, then share."*

### 2. Share it from eusync

Open **eusync** → **Share a room**. Your unshared rooms are listed; pick the
one you just made.

> **Read the warning on this screen before confirming.** If the room
> currently keeps content in your personal record, sharing **takes it out**:
> from then on that content lives only in the room, visible to everyone in
> it. Nothing is deleted, but it stops being part of your private record and
> undoing it later does not put it back. A room made fresh for sharing has
> nothing to lose — which is exactly why making a new room is the clean
> move.

Set **Your name in this room** — each room keeps its own name for you, so a
pseudonym here and your real name elsewhere is fine.

Tap **Share this room**. Because your record already lives in Drive, the
room folder is already there — eusync shares it **in place**, flips the
permissions, and copies nothing. The room screen opens with the invite
showing.

### 3. Let the new user in

Open the room in eusync → **Access** → **Show members & invite window**.

The cleanest way, since you know exactly who is joining:

- Type their Google address into **Invite by email** and tap **Invite**.

That grants that one account standing access you can withdraw later. Leave
the **Invite window** closed — you don't need it.

Then tap **Show invite (code + QR)** and **Copy invite code**, and send that
code to the joiner. On Drive the code does not carry access; it only names
the room. The email grant is what actually opens the door, which is why the
code is safe to send over anything.

Both of you will appear under **Access** as `email · role`, and **Evict**
removes someone without disturbing anyone else.

> **eumeter has its own folder-based sharing — you do not need it here.**
> Manage › Rooms offers **Share to a folder (no eusync)…** and **Join a
> room from a folder (no eusync)…**, a manual mechanism for Syncthing, USB
> sticks and hand-managed cloud folders. It has no invite codes. Following
> this guide, do all sharing and joining in eusync.

---

## Part 6 — Join the room **[joiner]**

Finish Parts 3 and 4 first — there is no join-only shortcut, because rooms
live inside your eumeter. You must be signed into eusync with **the same
Google account the host invited**.

1. Open **eusync** → **Join a room**.
2. Paste the invite code into the **Invite** field. (**Scan the host's QR**
   works too if you're sitting together — it uses the system scanner, so
   eusync never asks for camera access.)
3. Set **Your name in this room**.
4. Tap **Join**.

eusync pulls the room down. Open **eumeter** and the room appears as its own
door on the home screen — tap it to go in. You don't have to import or link
anything; it arrives by itself after the next sync. If the door is missing,
the room's page in eusync has **Show door on home**.

Anything either of you records inside the room now flows both ways. Anything
outside the room stays private: the host's personal record and their other
rooms were never part of what was shared.

---

## Checking it worked

Have the joiner record something inside the room, press **Quick sync**, then
have the host press **Quick sync** and open the room. The entry should be
there, under the joiner's room name.

**Sync history** in eusync names what actually moved, which is the fastest
way to tell "nothing changed" from "nothing happened."

## When something goes wrong

| What you see | What it is |
|---|---|
| "Google sign-in isn't switched on in this build of eusync" | The APK's signing key isn't registered in the Google Cloud console — not a fault on the user's phone, and not a different build. See the pre-flight in Part 1: the release APKs use a different key from debug builds, and **both** fingerprints have to be registered. |
| Signed out of Drive after about a week | The OAuth consent screen is still in Testing. It has to be published to production. |
| "Unable to resolve host" | Not DNS — the network path is blocked. Try another network; **Connection check** in eusync's menu says what it found. |
| Nothing syncs, no error | Being offline ends a run quietly on purpose. It resumes by itself when a usable network appears. |
| "Android is restricting eusync" card | Battery optimisation is holding background sync back. Tap **Open settings**, allow background running, then **Re-check**. |
| eusync shows the welcome screen again | It lost its folder. Point it at eumeter's folder again — sync state survives. |
| Host: "isn't on Drive yet" when sharing | The room hasn't reached Drive. Run **Quick sync** once, then share. |
| Joiner: "This room lives on Google Drive — sign in first" | Sign in with the account the host invited, not a different one. |
| The room's door vanished from home | Room page in eusync → **Show door on home**. |

Neither app ever needs an account of ours, and nothing is stored on any
server we run. The host's Drive holds the room; each of you holds your own
record.
