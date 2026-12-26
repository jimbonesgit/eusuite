# What every phone app of the family asks Android for

MADE BY `scripts/release/permissions-doc.py` from each app's `permissions.allow`: do not edit this page, change
the app's list and run the script (`--check` fails when the two differ, and a release is not gathered then).

Jim, 2026-12-25: "written permissions list for every phone app". Each app has one file, `<app>/permissions.allow`
(eumeter's is `app/permissions.allow`), naming every permission its built APK may list and why it holds it.
`install-phone.sh` and `scripts/publish-release.sh` read the BUILT file against it
(`scripts/release/check-apk-permissions.py`): an APK that lists one more is not installed and not published.
The source's manifest is not enough to go by: libraries add permissions of their own when an app is built,
which is how eusafe carried four that nobody had asked for (docs/EUSAFE.md §14.43).

- A permission is added to a list only on Jim's word. A library's that the app does not need is taken out in
  the app's manifest (`tools:node="remove"`).
- eumeter, euhome, euview, eufiles, eusafe, eutime, eubooks, eucalendar, eustudio, eureferences, eumusic, eukeyboard never hold the internet
  permission: the check refuses it for them whatever a list says.
- A name that starts `com.eumeter.` is the family's own or the app's own: Android gives it only to apps signed
  with the family's key, never asks a person for it, and it reaches nothing of the phone's.
- "IN QUESTION" marks a permission that came with the program a layer app is built on (Firefox, SmartTube,
  Collabora Office) and that Jim has not yet said to keep or take out.

## In short

| App | Internet | Android's permissions | The family's and its own |
|---|---|---|---|
| eumeter | no | 12 | 7 |
| eusync | yes | 10 | 4 |
| euhome | no | 11 | 3 |
| eumaps | yes | 5 | 3 |
| euweather | yes | 6 | 3 |
| euview | no | 2 | 2 |
| eufiles | no | 3 | 4 |
| eumessages | yes | 12 | 4 |
| eusafe | no | 3 | 2 |
| eutime | no | 9 | 2 |
| eubooks | no | 0 | 2 |
| eucalendar | no | 1 | 2 |
| eustudio | no | 1 | 2 |
| eureferences | no | 0 | 2 |
| eumusic | no | 0 | 3 |
| euinstaller | yes | 6 | 2 |
| eubrowser | yes | 33 | 4 |
| eumail | yes | 15 | 2 |
| euoffice | yes | 3 | 2 |
| eutube | yes | 19 | 2 |
| eukeyboard | no | 4 | 2 |

## eumeter

`app/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.RECORD_AUDIO` | voice notes and recordings; asked when a recording is first started |
| `android.permission.FOREGROUND_SERVICE` | a recording, and a ringing alarm, each run in a service that shows itself, so Android does not cut them when the screen locks |
| `android.permission.FOREGROUND_SERVICE_MICROPHONE` | the kind of that service while recording (Android 14 asks for the kind by name) |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the kind of that service while an alarm rings (AlarmRingService) |
| `android.permission.POST_NOTIFICATIONS` | alarms, timers and reminders are told as notifications |
| `android.permission.USE_FULL_SCREEN_INTENT` | a ringing alarm shows over the lock screen |
| `android.permission.VIBRATE` | an alarm or timer that vibrates |
| `android.permission.RECEIVE_BOOT_COMPLETED` | alarms, timers and reminders are put back after the phone restarts |
| `android.permission.SCHEDULE_EXACT_ALARM` | an alarm at its exact minute on Android 12; asked when something exact is armed |
| `android.permission.USE_EXACT_ALARM` | eumeter is an alarm clock (Jim, 2026-10-27, after the silent alarm): Android 13 on grants exact alarms to one outright |
| `android.permission.WAKE_LOCK` | STAYS, brought by WorkManager and not asked in eumeter's own manifest: on Android 8 to 11 the job that keeps a backup run from being frozen halfway (BackupRunner, RunKeepAliveWorker) runs as foreground work, which holds the processor awake; taken out, that run would fail there |
| `android.permission.ACCESS_NETWORK_STATE` | STAYS, brought by WorkManager and not asked in eumeter's own manifest: the Wi-Fi level in eumeter's own top bar is read with it (eu-seam PhoneBar.wifi; without it the bar shows none). It says whether and how the phone is connected and reaches nothing: eumeter has no internet |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.SYNC_SEAM` | the family's own (signature): eumeter and eusync speak to each other over it; reaches nothing of Android's |
| `com.eumeter.permission.HOME_SEAM` | the family's own (signature): eumeter and euhome speak over it (screen lock, the bell, phone use); reaches nothing of Android's |
| `com.eumeter.permission.MESSAGES_SEAM` | the family's own (signature), made here and not held: it guards what eumeter, as the home app, passes to eumessages |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature), made here and not held: it guards the favourite colours the family's widgets ask eumeter for |
| `com.eumeter.permission.FOLDER_SEAM` | the family's own (signature): eufiles asks where the eumeter folder is over it, and eumeter opens a cabinet's linked folder in eufiles; hands out a place, never access |
| `com.eumeter.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eumeter's own in-app listeners closed to other apps; made by eumeter, held by eumeter alone |

## eusync

`eusync/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | the reason eusync is a separate app: it carries the record to the person's own cloud folder and devices, so that eumeter never holds this |
| `android.permission.ACCESS_NETWORK_STATE` | picks a network that really reaches the internet, and names the real blocker (Data Saver, dead Wi-Fi) instead of a raw error; WorkManager needs it too for work that waits for a connection |
| `android.permission.FOREGROUND_SERVICE` | a sync asked for by hand must not die when the screen goes off: before Android 12 it runs as a short service that shows itself (WorkManager's) |
| `android.permission.FOREGROUND_SERVICE_DATA_SYNC` | the kind of that service (Android 14 asks for the kind by name) |
| `android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE` | the kind of the service that keeps the Nearby link with the person's computer while Nearby is on (docs/DEVICE_LINK.md) |
| `android.permission.POST_NOTIFICATIONS` | the short "carrying" line while a sync runs, and a change in Nearby said once; without it the line is only hidden |
| `android.permission.BLUETOOTH_CONNECT` | Nearby: the Bluetooth link with one computer the person paired; connect only, no scanning, no location. Asked when Nearby is switched on |
| `android.permission.BLUETOOTH` | the same on Android 11 and earlier (not asked from Android 12 on) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | the timetable of syncs and the Nearby link are put back after the phone restarts |
| `android.permission.WAKE_LOCK` | STAYS, brought by WorkManager and not asked in eusync's own manifest: a carry that runs as foreground work (EusyncWorker.setForeground) holds the processor awake until it is done |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.SYNC_SEAM` | the family's own (signature): eumeter and eusync speak to each other over it; reaches nothing of Android's |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.eusync.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eusync's own in-app listeners closed to other apps; made by eusync, held by eusync alone |

## euhome

`euhome/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.PACKAGE_USAGE_STATS` | phone use (Jim, 2026-10-29): usage access lives here, never in eumeter; a special access the person gives in Android's settings, never asked at install |
| `android.permission.ACCESS_WIFI_STATE` | the quick-settings tiles (Jim, 2026-11-03): whether Wi-Fi is on. Read only; granted at install |
| `android.permission.ACCESS_NETWORK_STATE` | the same tiles: whether mobile data is on. Read only; says how the phone is connected and reaches nothing |
| `android.permission.NFC` | the same tiles: whether NFC is on. Read only |
| `android.permission.BLUETOOTH` | the same tiles on Android 11 and earlier: whether Bluetooth is on |
| `android.permission.BLUETOOTH_CONNECT` | the Bluetooth switch itself (Jim, 2026-11-07: "tap to turn on off"): Android's one-tap dialog needs it from Android 12; asked on euhome's screen |
| `android.permission.ACCESS_NOTIFICATION_POLICY` | the Do not disturb switch, and quiet during a block; given by the person on euhome's screen |
| `android.permission.WRITE_SETTINGS` | the brightness slider; a special access the person gives on euhome's screen |
| `android.permission.RECEIVE_BOOT_COMPLETED` | a running app block outlives a restart: at boot its book is settled and its notice put back (docs/ROUTINES.md §8) |
| `android.permission.READ_CONTACTS` | let through during a block (docs/ROUTINES.md §8.6): whose call or message it is, and the person's own groups; asked only once "let through" is turned on |
| `android.permission.SCHEDULE_EXACT_ALARM` | a block's end wakes euhome to lift the quiet on time |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.HOME_SEAM` | the family's own (signature): eumeter and euhome speak over it; reaches nothing of Android's |
| `com.eumeter.eulock.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps euhome's own in-app listeners closed to other apps; made by euhome, held by euhome alone (euhome's app id is still com.eumeter.eulock) |

## eumaps

`eumaps/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | a map: places from OpenStreetMap, map tiles and, when set up, the group's Google proxy all come over the network |
| `android.permission.ACCESS_COARSE_LOCATION` | where you are on the map; Android asks only when the locate button is tapped |
| `android.permission.ACCESS_FINE_LOCATION` | the same, exactly; asked at the same tap |
| `android.permission.ACCESS_BACKGROUND_LOCATION` | Settings, "Record where I go" (Jim, 2026-11-20): off to begin with, asked only after the person says yes to recording |
| `android.permission.RECEIVE_BOOT_COMPLETED` | that recording, when it is on, survives a restart; with recording off it does nothing |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.eumaps.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eumaps's own in-app listeners closed to other apps; made by eumaps, held by eumaps alone |

## euweather

`euweather/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | the forecast (Open-Meteo), and nothing else |
| `android.permission.ACCESS_COARSE_LOCATION` | "Use my location": asked the moment it is tapped; rounded before it leaves the phone |
| `android.permission.ACCESS_BACKGROUND_LOCATION` | Weather history, "Follow the phone in the background": asked only when that is switched on |
| `android.permission.POST_NOTIFICATIONS` | More, Tell me: asked the moment something is first asked to be told |
| `android.permission.RECEIVE_BOOT_COMPLETED` | the background refresh (the telling, the widget, the history) survives a restart |
| `android.permission.ACCESS_NETWORK_STATE` | that refresh waits for a connection, and Android requires this of any job that does (2026-11-14); says whether there is a network, nothing about it |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.euweather.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps euweather's own in-app listeners closed to other apps; made by euweather, held by euweather alone |

## euview

`euview/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.FOREGROUND_SERVICE` | "Keep playing in the background": Android's media-playback service, only after the person said yes to it |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the kind of that service (Android 14 asks for the kind by name) |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.euview.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps euview's own in-app listeners closed to other apps; made by euview, held by euview alone |

## eufiles

`eufiles/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.MANAGE_EXTERNAL_STORAGE` | "Allow access to all files", only when the person chooses eufiles as their file manager (Jim, 2026-11-13); otherwise a folder comes through the system's picker |
| `android.permission.WRITE_EXTERNAL_STORAGE` | the same on Android 8 to 10, where it is the ordinary storage permission (not asked later) |
| `android.permission.READ_EXTERNAL_STORAGE` | the same on Android 8 to 10 |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.FOLDER_SEAM` | the family's own (signature): eufiles asks eumeter where its folder is; hands out a place, never access |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.eufiles.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eufiles's own in-app listeners closed to other apps; made by eufiles, held by eufiles alone |

## eumessages

`eumessages/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.POST_NOTIFICATIONS` | only for "eumessages delivers the notifications": its own notice of a message; asked when that is switched on |
| `android.permission.READ_CONTACTS` | names instead of numbers, a person's chat or call opened through the address book; asked when contacts are switched on |
| `android.permission.BLUETOOTH_CONNECT` | the link with eumessages on the person's own computer: one paired computer they choose; asked when it is switched on |
| `android.permission.BLUETOOTH` | the same on Android 11 and earlier |
| `android.permission.INTERNET` | an account linked to eumessages itself (Signal as a linked device; Jim, 2026-11-20). Nothing taken from notifications goes online |
| `android.permission.ACCESS_NETWORK_STATE` | the work that fetches and sends for a linked account waits for a connection, and Android requires this of any job that does |
| `android.permission.READ_SMS` | texts: only when the person makes eumessages the phone's SMS app, or asks to bring in the texts already on the phone |
| `android.permission.SEND_SMS` | texts: sending, as the phone's SMS app |
| `android.permission.RECEIVE_SMS` | texts: receiving, as the phone's SMS app |
| `android.permission.RECEIVE_MMS` | picture messages: receiving, as the phone's SMS app |
| `android.permission.RECEIVE_WAP_PUSH` | the signal a picture message arrives by (Android requires it of an SMS app) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | STAYS, brought by WorkManager and not asked in eumessages' own manifest: the timetable that fetches a linked account's messages (every 15 minutes) is put back after the phone restarts without eumessages being opened |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.MESSAGES_SEAM` | the family's own (signature): eumessages and eumeter, as the home app, speak over it; reaches nothing of Android's |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.eumessages.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eumessages's own in-app listeners closed to other apps; made by eumessages, held by eumessages alone |

## eusafe

`eusafe/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.USE_BIOMETRIC` | the system's own fingerprint prompt for quick unlock; granted at install |
| `android.permission.HIDE_OVERLAY_WINDOWS` | no other app's window over eusafe's screens (Jim, 2026-12-24); gives sight of nothing |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through |
| `com.eumeter.keys.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eusafe's own in-app listeners closed to other apps; made by eusafe, held by eusafe alone |
| `android.permission.RECEIVE_BOOT_COMPLETED` | STAYS (decided 2026-12-24, docs/EUSAFE.md §14.45; named on the store page as "Start with the phone"): puts the sealed backups' timetable back after the phone restarts. Brought by WorkManager; in every eusafe since 2026-11-18 |

## eutime

`eutime/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.POST_NOTIFICATIONS` | running stopwatches and timers, and a ring's notification; asked the first time |
| `android.permission.USE_EXACT_ALARM` | an alarm clock's exact signal (Android 13 on) |
| `android.permission.SCHEDULE_EXACT_ALARM` | the same on Android 12 (not asked from Android 13 on) |
| `android.permission.FOREGROUND_SERVICE` | the ring plays in a service that shows itself |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the kind of that service (Android 14 asks for the kind by name) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | alarms and snoozes are put back after the phone restarts |
| `android.permission.WAKE_LOCK` | the ring wakes the phone |
| `android.permission.VIBRATE` | a ring that vibrates |
| `android.permission.USE_FULL_SCREEN_INTENT` | the ring shows over the lock screen |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.euclock.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eutime's own in-app listeners closed to other apps; made by eutime, held by eutime alone (eutime's app id is still com.eumeter.euclock) |

## eubooks

`eubooks/permissions.allow`

| Permission | Why |
|---|---|
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.eubooks.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eubooks's own in-app listeners closed to other apps; made by eubooks, held by eubooks alone |

## eucalendar

`eucalendar/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.READ_CALENDAR` | "Show the calendars on this phone": asked the moment that is tapped. Read only; there is no WRITE_CALENDAR |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.eucalendar.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eucalendar's own in-app listeners closed to other apps; made by eucalendar, held by eucalendar alone |

## eustudio

`eustudio/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.RECORD_AUDIO` | the microphone, for a take (hum to notes, tap to rhythm, a recording kept); asked at the first Record, and the app works without it |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.eustudio.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eustudio's own in-app listeners closed to other apps; made by eustudio, held by eustudio alone |

## eureferences

`eureferences/permissions.allow`

| Permission | Why |
|---|---|
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.eureferences.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eureferences's own in-app listeners closed to other apps; made by eureferences, held by eureferences alone |

## eumusic

`eumusic/permissions.allow`

| Permission | Why |
|---|---|
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.permission.COLOUR_SEAM` | the family's own (signature): the home-screen widgets share eumeter's favourite colours over it; reaches nothing of Android's (eu-widget-kit) |
| `com.eumeter.eumusic.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eumusic's own in-app listeners closed to other apps; made by eumusic, held by eumusic alone |

## euinstaller

`euinstaller/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | reads the family's signed list and the apps from the public releases, and nothing else |
| `android.permission.REQUEST_INSTALL_PACKAGES` | installs them; Android also asks the person once, in its own settings |
| `android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION` | Android 12 on: updates of apps it installed go on without a question |
| `android.permission.ACCESS_NETWORK_STATE` | the daily check waits for Wi-Fi or another unmetered network, and Android requires this of a job that does |
| `android.permission.RECEIVE_BOOT_COMPLETED` | the daily check is kept across a restart |
| `android.permission.POST_NOTIFICATIONS` | only asked when "Tell me when an update needs me" is switched on |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's (eu-seam) |
| `com.eumeter.euinstaller.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps euinstaller's own in-app listeners closed to other apps; made by euinstaller, held by euinstaller alone |

## eubrowser

`eubrowser/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | a web browser |
| `android.permission.ACCESS_NETWORK_STATE` | whether there is a connection, and whether it is metered (downloads, sync) |
| `android.permission.ACCESS_LOCAL_NETWORK` | pages on the person's own network (Android 16 asks leave for that by name) |
| `android.permission.ACCESS_COARSE_LOCATION` | a site that asks where you are, only after you say yes to that site |
| `android.permission.ACCESS_FINE_LOCATION` | the same, exactly |
| `android.permission.CAMERA` | a site that asks for the camera after you say yes, and scanning a QR code |
| `android.permission.RECORD_AUDIO` | a site that asks for the microphone after you say yes, and voice search |
| `android.permission.MODIFY_AUDIO_SETTINGS` | calls in a page (routing sound to the earpiece or speaker) |
| `android.permission.POST_NOTIFICATIONS` | downloads, media controls, and sites you allowed to notify |
| `android.permission.FOREGROUND_SERVICE` | downloads, playing media and private tabs each keep a service that shows itself |
| `android.permission.FOREGROUND_SERVICE_DATA_SYNC` | the kind of that service for a download |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the kind of that service while a page plays sound or video |
| `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` | the kind of that service for the private-tabs notice and the profiler |
| `android.permission.WAKE_LOCK` | sound keeps playing with the screen off; background work is finished |
| `android.permission.VIBRATE` | a page that vibrates, and touch feedback |
| `android.permission.RECEIVE_BOOT_COMPLETED` | background work (WorkManager) is put back after the phone restarts |
| `android.permission.DOWNLOAD_WITHOUT_NOTIFICATION` | a download handed to Android's own download manager without a second notice |
| `android.permission.READ_EXTERNAL_STORAGE` | choosing a file to upload, on Android 12 and earlier |
| `android.permission.WRITE_EXTERNAL_STORAGE` | saving a download, on Android 9 and earlier |
| `android.permission.READ_MEDIA_AUDIO` | choosing a sound file to upload, Android 13 on |
| `android.permission.READ_MEDIA_VISUAL_USER_SELECTED` | choosing only the pictures you pick to upload, Android 14 on |
| `android.permission.USE_BIOMETRIC` | the fingerprint before saved logins and cards are shown |
| `android.permission.USE_FINGERPRINT` | the same on Android 9 and earlier |
| `android.permission.CREDENTIAL_MANAGER_SET_ORIGIN` | passkeys: tells the phone's password manager which site is asking |
| `android.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS` | passkeys: asks the phone's password manager which it has for the site |
| `android.permission.QUERY_ALL_PACKAGES` | a link opened in the app that handles it ("Open in app") |
| `android.permission.REQUEST_INSTALL_PACKAGES` | opening a downloaded .apk hands it to Android's installer |
| `android.permission.REQUEST_DELETE_PACKAGES` | IN QUESTION, Firefox's: asks to uninstall the app itself, for an "uninstall survey" experiment of Mozilla's |
| `com.android.launcher.permission.INSTALL_SHORTCUT` | "Add to home screen" |
| `com.google.android.c2dm.permission.RECEIVE` | IN QUESTION, Firefox's: push messages through Google's service (web push, Firefox sync's "send tab") |
| `com.google.android.gms.permission.AD_ID` | IN QUESTION, Firefox's: the phone's advertising id, read by Firefox's install-attribution library (Adjust); telemetry is off in eubrowser |
| `com.google.android.finsky.permission.BIND_GET_INSTALL_REFERRER_SERVICE` | IN QUESTION, Firefox's: asks Google Play which advert an install came from; eubrowser does not come from Play |
| `com.adjust.preinstall.READ_PERMISSION` | IN QUESTION, Firefox's: reads whether a phone maker pre-installed the app (Adjust) |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's |
| `com.eumeter.eubrowser.permission.PROFILER_INTERNAL` | Firefox's own (signature), made here: its profiler's commands come only from eubrowser itself |
| `com.eumeter.eubrowser.permission.RECEIVE_DOWNLOAD_BROADCAST` | Firefox's own (signature), made here: its download notices are heard only by eubrowser itself |
| `com.eumeter.eubrowser.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eubrowser's own in-app listeners closed to other apps; made by eubrowser, held by eubrowser alone |

## eumail

`eumail/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | mail: the person's own mail servers |
| `android.permission.ACCESS_NETWORK_STATE` | whether there is a connection, before mail is fetched or sent |
| `android.permission.POST_NOTIFICATIONS` | new mail |
| `android.permission.FOREGROUND_SERVICE` | push mail keeps a connection to the server in a service that shows itself |
| `android.permission.FOREGROUND_SERVICE_DATA_SYNC` | the kind of that service while mail is fetched |
| `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` | the kind of that service for push mail |
| `android.permission.WAKE_LOCK` | a fetch or a send is finished with the screen off |
| `android.permission.RECEIVE_BOOT_COMPLETED` | mail is checked again after the phone restarts |
| `android.permission.SCHEDULE_EXACT_ALARM` | push mail renews its connection on time |
| `android.permission.READ_SYNC_SETTINGS` | follows Android's own "sync automatically" switch |
| `android.permission.READ_CONTACTS` | names and addresses offered while writing; asked when first used |
| `android.permission.CAMERA` | scanning the QR code that brings accounts over from another phone |
| `android.permission.VIBRATE` | a new-mail notice that vibrates |
| `android.permission.USE_BIOMETRIC` | the fingerprint before a saved password is shown or accounts are moved |
| `android.permission.USE_FINGERPRINT` | the same on Android 9 and earlier |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's |
| `com.eumeter.eumail.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eumail's own in-app listeners closed to other apps; made by eumail, held by eumail alone |

## euoffice

`euoffice/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | allowed, never required: only what the person sets up (a Collabora Online server, Zotero's web library); the editor itself talks to its own engine inside the app |
| `android.permission.MANAGE_EXTERNAL_STORAGE` | IN QUESTION, Collabora's: all-files access for its own file browser. euoffice opens what another app or the system's chooser hands it and asks no storage permission for that |
| `android.permission.WRITE_EXTERNAL_STORAGE` | Collabora's: saving beside the document on Android 9 and earlier; not asked for a document another app handed over |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: the door the family apps ask each other through; reaches nothing of Android's |
| `com.eumeter.euoffice.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps euoffice's own in-app listeners closed to other apps; made by euoffice, held by euoffice alone |

## eutube

`eutube/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | it plays YouTube; SponsorBlock, the person's own sources, a TV on the local network |
| `android.permission.ACCESS_NETWORK_STATE` | the player (ExoPlayer) reads whether there is a connection, and which kind |
| `android.permission.CHANGE_WIFI_MULTICAST_STATE` | finding and being found by a TV on the same Wi-Fi (DIAL) |
| `android.permission.FOREGROUND_SERVICE` | sound goes on when the app is left: a media-playback service that shows itself |
| `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the kind of that service |
| `android.permission.POST_NOTIFICATIONS` | the controls while something plays |
| `android.permission.WAKE_LOCK` | brought by SmartTube's background work (WorkManager): work that shows itself is finished with the screen off |
| `android.permission.RECORD_AUDIO` | search by voice, on the TV; asked when the microphone is first pressed |
| `android.permission.BLUETOOTH` | SmartTube's shared code asks it: the name of a connected Bluetooth remote or headset (Android 11 and earlier's name for it) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | on a TV: the home screen's channels are filled again after a restart |
| `android.permission.QUICKBOOT_POWERON` | the same on TVs that start by "quick boot" |
| `com.android.providers.tv.permission.READ_EPG_DATA` | on a TV: reads its own rows on the TV's home screen |
| `com.android.providers.tv.permission.WRITE_EPG_DATA` | on a TV: writes its rows (Subscriptions, History, Recommended) on the TV's home screen |
| `android.permission.SYSTEM_ALERT_WINDOW` | the small window over other apps on devices without Android's own, and starting from the background on a TV; off until the person allows it |
| `android.permission.ACTION_MANAGE_OVERLAY_PERMISSION` | SmartTube lists it beside the one above; it is the name of a settings screen, and Android grants nothing by it |
| `android.permission.READ_EXTERNAL_STORAGE` | SmartTube's own backup and restore of its settings to a folder (Android 12 and earlier) |
| `android.permission.WRITE_EXTERNAL_STORAGE` | the same, writing (Android 9 and earlier) |
| `android.permission.REQUEST_INSTALL_PACKAGES` | IN QUESTION, SmartTube's: its own updater, which eutube never uses (eutube/docs/layer.md, "No self-update"; euinstaller updates eutube) |
| `android.permission.REQUEST_DELETE_PACKAGES` | IN QUESTION, SmartTube's: offers to remove an older SmartTube on some TVs |
| `com.eumeter.eutube.ACCESS_VIDEO_DATA` | SmartTube's own (signature), made here: the rows it gives the TV's home screen are read only by eutube itself |
| `com.eumeter.eutube.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eutube's own in-app listeners closed to other apps; made by eutube, held by eutube alone |

## eukeyboard

`eukeyboard/permissions.allow`

| Permission | Why |
|---|---|
| `android.permission.VIBRATE` | a key press that vibrates, when that is switched on |
| `android.permission.READ_USER_DICTIONARY` | HeliBoard's: reads Android's shared personal dictionary, so words kept there are suggested |
| `android.permission.WRITE_USER_DICTIONARY` | HeliBoard's: its own "add to dictionary". Nothing of eukeyboard's own learnt words is written there |
| `android.permission.RECEIVE_BOOT_COMPLETED` | HeliBoard's: the keyboard is ready, with its dictionaries, straight after the phone restarts |
| `com.eumeter.permission.FAMILY_SEAM` | the family's own, held only by apps signed as the family: eusync may carry the person's words through this door, only while "Carry with eusync" is on |
| `com.eumeter.eukeyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Android's own library adds it to every app: it keeps eukeyboard's own in-app listeners closed to other apps; made by eukeyboard, held by eukeyboard alone |
