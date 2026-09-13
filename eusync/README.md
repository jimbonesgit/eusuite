# eusync

> The eu-family transport app (named 2026-08-25; "courier" in older
> notes). Brand mark: `eusync/art/family-preview.png` — eumeter's gradient
> and dot motif on the paper plane.

The tiny companion app that carries shared room folders (see
[docs/EUSYNC_SPEC.md](../docs/EUSYNC_SPEC.md)). eumeter itself never gets
network permission; this app has it, and can only ever touch the room
folders it is shown. Drive recipe only in v1.

## Build & install (same as main eumeter)

Android Studio: select the **eusync** run configuration and Run — it
installs alongside eumeter as its own app ("eusync"). CLI:

    java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain \
      -Dorg.gradle.java.home=<android-studio>/jbr :eusync:assembleDebug

APK lands in `eusync/build/outputs/apk/debug/`.

## One-time Google Cloud setup (~10 min, only the developer does this)

Google requires any app using the Drive API to be registered. Sign-in will
fail with a developer error until this is done:

1. console.cloud.google.com → create project (e.g. "eusync").
2. APIs & Services → **Library** → enable **Google Drive API**.
3. APIs & Services → **OAuth consent screen** → External → fill the two
   required fields → Publishing status stays **Testing** → add your own
   Gmail (and any tester's) under **Test users**.
4. APIs & Services → **Credentials** → Create credentials → **OAuth client
   ID** → type **Android** → package `com.eumeter.eusync` + your debug
   SHA-1, printed by:

       keytool -list -v -keystore ~/.android/debug.keystore \
         -alias androiddebugkey -storepass android | grep SHA1

   On this machine that is currently:

       B5:16:F2:50:DE:CA:6E:D0:A4:8F:FA:94:CF:B6:0C:8C:24:5A:23:5D

No config file to download — Android clients match by package + SHA-1.

5. APIs & Services → **Library** → enable **Google Picker API**, then
   **Credentials** → Create credentials → **API key** (restrict it to the
   Picker API). Copy `drive-picker.properties.example` to
   `drive-picker.properties` at the repo root and fill in `apiKey=`.

   This key is what lets someone JOIN a Drive room. Without it the join
   step says so plainly and WebDAV rooms still work; with it, joining is
   one confirm tap. See "Joining a Drive room" below for why it is needed.

Scope note: eusync requests only `drive.file` — access to files/folders it
created itself. The consent screen shows the gentle "only the specific
files you use with this app" wording, and the scope is non-restricted, so
no verification assessment is ever needed. The app keeps ONE folder
("eumeter", created at the Drive root) and can never see anything else.
While the consent screen is in Testing, only listed test users can sign in;
the "unverified app" screen is expected.

### Joining a Drive room (why there is a confirm step)

`drive.file` is access to *files this app created*. A shared room's folder
was created by the HOST's eusync, so the joiner's eusync cannot see it —
and Drive does not say "forbidden", it says **404 not found**, exactly as
if the folder did not exist. Worse, `files.list` on such a folder returns
an EMPTY LIST rather than an error, so a join that got past the 404 would
land in a room that silently syncs nothing forever.

A Drive permission grant does not fix this. Being *allowed* to read a
folder and having *authorised this app* for it are two different gates, and
an invite — link, code or QR — can only ever satisfy the first.

The second gate has exactly one key that doesn't mean asking for "see and
edit ALL your Drive files": **the user picking the folder in Google's own
picker**. Picking IS the grant — Google then adds that folder and its
contents to the app's `drive.file` set permanently, and every later sync
runs on the plain REST client.

So a Drive invite is a POINTER, not a credential:

- the invite (link / code / QR) says *which* room, and the picker opens
  straight onto it — the recipient confirms, they don't go browsing;
- the one tap in Google's chooser is what actually lets eusync read it.

WebDAV is different and stays different: that invite really does carry
access, which is why it needs no accounts and no picker.

**WARNING — Testing status expires every refresh token after 7 days.**
Google silently kills all of the project's OAuth tokens a week after they
were granted: the desktop stops with "signed out of Drive", Android bounces
through consent again. This is not a bug in eusync and reconnecting only
buys another week. The fix is the consent screen's **PUBLISH APP** button
(Testing → **In production**): `drive.file` is non-restricted, so no
verification review is required, and production tokens live until the user
revokes them. The "unverified app" warning remains until (optional)
verification, which is fine.

## Current scope

Two recipes behind one pluggable interface (`Endpoint`) — the working frame
of the final version:

- **Google Drive** (for hosts who already live on Drive): share IN PLACE —
  eusync adds no copies and no sync on the host's device, it only
  manages access: the invite window (open → people join → close; members
  keep access), per-email grants, evictions. Sign-in required, Drive rooms
  only.
- **WebDAV / "server"** (the accountless recipe, for studies and
  self-hosters): joiners need NOTHING but the invite — no Google, no
  sign-in. The invite carries the URL and credentials, so it is a key:
  share it privately; expiry/revocation live at the server. Hosting a
  server room: eusync creates the room folder + a local mirror, then
  in eumeter use **Manage → Rooms → "Share to a folder (no eusync)…"** on your room and
  pick the mirror — eumeter fills it, eusync carries it.
- **Joiner = mirror** on both recipes: mirrored into your rooms folder,
  linked in eumeter (Manage → Rooms → "Join a room from a folder (no eusync)…").
- **Carrying never depends on the screen.** Every sync — the gentle 6-hourly
  pass, eumeter's "just wrote, carry now" ping, and "Sync now" tapped by
  hand — runs as a WorkManager job, which holds a wakelock for the whole
  run. Screen off, app swiped away, process killed mid-transfer: the carry
  survives, and a reboot re-schedules it. ("Sync now" is *expedited*, so it
  starts immediately rather than at Doze's convenience.) The one thing that
  still runs on-screen is the Google consent bounce, which needs an
  activity — so a Drive sync settles consent first, then hands the transfer
  to the worker.
- **No network is not a failure, and costs nothing.** Before touching the
  radio, a run asks `Net` what is actually wrong — no connection, a
  connected-but-dead network (captive portal), Data Saver, a background
  restriction — and if the answer is "offline" it ENDS rather than
  retrying. Retry would be a timer waking the phone to rediscover the same
  thing; instead WorkManager's network constraint restarts the work the
  moment a usable network appears, at zero cost until then. Real failures
  (server down, half-finished transfer) do back off and retry.
- Invites travel as text codes or QR; bare Drive links and plain server
  URLs also parse. Drive invites only NAME the room (permissions decide);
  WebDAV invites CARRY access and the UI says so.
- UX: eumeter's exact palette and one card language; two screens (home +
  room), four dialogs, first-run checklist. Google sign-in is explicitly
  optional — WebDAV-only users never touch it.
- Not yet: QR scanning (paste works), invite-window auto-conversion to
  named grants, S3 recipe, per-room E2E.

## eusync-desktop (tray)

The desktop courier lives in `:eusync-desktop` (run: `:eusync-desktop:run`,
package: `:eusync-desktop:packageDeb`). It sits in the system tray, syncs
all rooms on a timer (default 10 min; close-to-tray, "Sync now" in the
menu), and accepts the SAME invite codes as the phone. Sync algorithm and
recipes are shared via `:eusync-core` — one implementation, two platforms.

### Desktop Drive setup (do once, developer only)

The Android client can't be reused here: Android clients authenticate by
package + SHA-1, while desktop uses Google's loopback OAuth, which needs a
client id **and secret**. So the Cloud project needs a SECOND client.

1. console.cloud.google.com → the same project as the Android client.
2. APIs & Services → **Credentials** → Create credentials → **OAuth client
   ID** → type **Desktop app** → name it e.g. "eusync desktop" → Create.
3. Copy the client id and client secret from the dialog.
4. Copy `eusync-desktop/src/main/resources/drive-client.properties.example`
   to `drive-client.properties` beside it and paste both values in.
5. Rebuild. `:eusync-desktop:packageDeb` prints a loud warning whenever
   this file is missing or blank, so a keyless build can't ship silently.

No redirect URI to configure — loopback is implicit for Desktop-app
clients. The file is gitignored; installed-app "secrets" are not
confidential per Google's OAuth docs, but there's no need to publish them.

**Why it matters for users:** with the key baked in, "Connect Google
Drive" opens the browser, the user signs in, and eusync finds or creates
the one `eumeter` folder by itself — no folder to pick, no link to paste,
no fields. WITHOUT the key, the desktop app says plainly that this build
was packaged without Google sign-in and points at WebDAV (which needs no
account at all); it never asks an ordinary user for an OAuth client id.

WebDAV rooms need no setup of any kind, on either platform.

Desktop eumeter links each room mirror from its Rooms tab ("Link a shared
room folder"), exactly like the phone links a courier mirror.
