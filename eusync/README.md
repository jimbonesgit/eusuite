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

Scope note: eusync requests only `drive.file` — access to files/folders it
created itself. The consent screen shows the gentle "only the specific
files you use with this app" wording, and the scope is non-restricted, so
no verification assessment is ever needed. The app keeps ONE folder
("eumeter", created at the Drive root) and can never see anything else.
While the consent screen is in Testing, only listed test users can sign in
(fine for now); the "unverified app" screen is expected.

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
  in eumeter use **Manage → Rooms → "Share via folder…"** on your room and
  pick the mirror — eumeter fills it, eusync carries it.
- **Joiner = mirror** on both recipes: mirrored into your rooms folder,
  linked in eumeter (Manage → Rooms → Join a shared room). Sync is manual
  ("Sync now") for now — automation (intent ping from eumeter + gentle
  periodic) comes next.
- Invites travel as text codes or QR; bare Drive links and plain server
  URLs also parse. Drive invites only NAME the room (permissions decide);
  WebDAV invites CARRY access and the UI says so.
- UX: eumeter's exact palette and one card language; two screens (home +
  room), four dialogs, first-run checklist. Google sign-in is explicitly
  optional — WebDAV-only users never touch it.
- Not yet: QR scanning (paste works), invite-window auto-conversion to
  named grants, S3 recipe, per-room E2E.

## Baking Drive credentials into the desktop build (do once)

Copy `eusync-desktop/src/main/resources/drive-client.properties.example` to
`drive-client.properties` beside it and fill in the DESKTOP-type OAuth
client's id + secret from the Cloud project. From then on, no user of the
build ever sees credential fields — "Connect Google Drive" just opens the
browser. (The file is gitignored; installed-app secrets are not
confidential per Google's docs, but there's no need to publish them.)

## eusync-desktop (tray)

The desktop courier lives in `:eusync-desktop` (run: `:eusync-desktop:run`,
package: `:eusync-desktop:packageDeb`). It sits in the system tray, syncs
all rooms on a timer (default 10 min; close-to-tray, "Sync now" in the
menu), and accepts the SAME invite codes as the phone. Sync algorithm and
recipes are shared via `:eusync-core` — one implementation, two platforms.

Drive on desktop uses Google's standard loopback OAuth: in the same Cloud
project, create a second OAuth client of type **Desktop app**, paste its
client id + secret into eusync-desktop's Google Drive card, and hit
Connect — the browser opens, consent lands back on 127.0.0.1, done. WebDAV
rooms need no setup at all.

Desktop eumeter links each room mirror from its Rooms tab ("Link a shared
room folder"), exactly like the phone links a courier mirror.
