# eusuite

Everyday apps for an Android phone and a Linux computer that keep your data yours. No accounts of ours, no server of
ours, nothing collected. Where an app needs the internet (the browser, the weather, mail) it talks only to the
service you chose. Where it doesn't, it has no internet permission at all.

The apps share one look, and they work together when you have several. Each one also works on its own: "basics
alone, richer together".

This is a personal project, built in the open and used every day by its author. It is moving fast. Nothing here has
had an outside security review yet; read the code before trusting it with something that matters.

## The apps

| App | What it is | Phone | Computer |
|---|---|---|---|
| **eumeter** | Know thyself: track anything about yourself (feelings, habits, time, notes), on your own terms. No internet, ever. | yes | yes |
| **eusync** | The one app that syncs eumeter's record between your devices, through a folder or your own Google Drive. | yes | yes |
| **euhome** | Home-screen accesses for eumeter; on the computer, every app's windows and tabs in one place. | yes | yes |
| **eusafe** | Your passwords, one-time codes and notes, with a 24-word recovery phrase; fills logins in eubrowser. No internet, ever. | yes | yes |
| **eufiles** | A file manager. | yes | yes |
| **euview** | A file viewer. | yes | yes |
| **eumessages** | Chats and texts in one inbox: notifications from your messaging apps, SMS, Signal as a linked device, WhatsApp's web page. | yes | yes |
| **eumail** | Mail: Thunderbird with a thin layer of ours. | yes | yes |
| **eubrowser** | A web browser: Firefox with a thin layer of ours. | yes | yes |
| **euoffice** | Documents, spreadsheets and slides: Collabora Office with a thin layer of ours. Microsoft formats first. | yes | yes |
| **eutube** | Video: SmartTube with a layer of ours, a touch interface for phones, and the phone as a TV remote. | yes | yes |
| **euweather** | The forecast read as one graph, every claim with its figures and source (Open-Meteo). | yes | yes |
| **eutime** | Clock, world clocks, alarms, timers, stopwatches. | yes | yes |
| **eucalendar** | Your calendars, including files exported from Google Calendar or Outlook. No internet. | yes | yes |
| **eubooks** | A reader for your own books that brings your Kindle highlights over. | yes | yes |
| **eumaps** | A food finder on OpenStreetMap, with walking routes and city timetables. | yes | its web page (`eumaps/web`) |
| **eustudio** | Making music from nothing: hum, tap, play; no music experience needed. | yes | yes |
| **eumusic** | Every player on the phone in one place, one playing at a time. | yes | |
| **euinstaller** | Gets the family's apps and keeps them up to date, each file checked against a signed list. | yes, and on a TV | yes (no window) |
| **eureferences** | References and citations put right by rule, compatible with Zotero's fields in Word documents. | | yes |

## Getting them

**Ready-made, and kept up to date:** euinstaller gets the others, on the phone (Android 8 or newer), on a TV (eutube), and
on the computer (64-bit Ubuntu or Debian; euoffice wants Ubuntu 26.04).
- Phone or TV: open [euinstaller.apk](../../releases/latest/download/euinstaller.apk), install it, and touch Get beside
  the apps you want.
- Computer: download [euinstaller.deb](../../releases/latest/download/euinstaller.deb), then
  `sudo apt install ~/Downloads/euinstaller.deb` and `sudo eu-apply-updates get all` (or name the apps).

It believes the release's list only with a good signature and checks every file against it
([docs/EUINSTALLER.md](docs/EUINSTALLER.md)). Every phone app carries the same signing key, which is what lets them work
together. Coming from other apps? [The guide](docs/TRANSITION.md) takes them one at a time.

**From the source:**
- Phone apps and the computer's apps: `./install-phone.sh [apps…]` and `./install-desktop.sh [apps…]` build and install
  them (Android SDK, a JDK 17 and, for the computer, Ubuntu 24.04 or similar). Name apps to build only those.
- eubrowser, eumail, euoffice and eutube are layers over another project's app. Their folders' `CLAUDE.md` say how
  each is fetched, built and installed. The upstream source lives beside this repository, not in it.

## How it is made

- One Kotlin and Jetpack Compose code base. Each phone screen is, wherever possible, the same code the computer draws
  (`ui-core/`, and each app's `shared/` folder).
- The family's shared parts: `eu-common` (plain Kotlin), `eu-look` (the look), `eu-seam` (how phone apps talk to each
  other), `eu-desk` (the same on the computer).
- What each app does and why is written down as it was decided, in `docs/` and in each app's folder.
- Most of the code was written with Claude (Anthropic's AI model), working from its author's requests and decisions.
  The commits say so.

## Licences

This repository is under the GNU General Public License, version 3 (`LICENSE`). Parts that come from elsewhere keep
their own licences:
- **eubrowser:** Firefox, Mozilla Public License 2.0. eubrowser is not Mozilla's and carries none of its trademarks.
- **eumail:** Thunderbird for Android (Apache 2.0) and Thunderbird desktop (MPL 2.0).
- **euoffice:** Collabora Office and LibreOffice, MPL 2.0.
- **eutube:** SmartTube by yuliskov, MIT licence; its notice goes with every copy.
- **eumaps:** map data © OpenStreetMap contributors (ODbL); world place names from Natural Earth (public domain);
  MapLibre GL (BSD).
- **Fonts:** Noto (SIL Open Font License).

## Contact

Open an issue on this repository.
