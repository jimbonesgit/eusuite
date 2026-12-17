# Developer steps: keys, publishing, builds

Last updated 2026-12-17. What only the owner of eusuite's accounts and source can do. Moving from old programs is in
[the transition](TRANSITION.md), questions and news are in [the decisions](FOR_JIM_DECISIONS.md) and
[the updates](FOR_JIM_UPDATES.md). Sections 2 to 3b keep the numbers other documents use.

| Section | |
|---|---|
| [1. Keys and registrations](#1-keys-and-registrations) | Every key in one place: which are in, which something waits for |
| [2. Publish the eumaps maps](#2-publish-the-eumaps-maps-and-timetables-about-15-minutes-once-then-2-minutes-per-refresh) | No key, only the jimbonesgit sign-in. Until it is done, no phone finds a city |
| [3. Build eumail](#3-build-eumail-and-try-it-about-3060-minutes-mostly-waiting), [3b. Build euoffice](#3b-build-euoffice-and-try-it-hours-of-waiting-start-it-before-bed) | Only to rebuild |
| [6. After each round](#6-after-each-round) | Installing |

## 1. Keys and registrations

The extras anyone can switch on themselves (linking Signal and WhatsApp, pairing eusafe with eubrowser, Zotero, Kindle,
notification access…) are listed in [the transition](TRANSITION.md#extras-you-can-switch-on).

**Where a key may be:** in the place named here, and in eusafe as a note. Never in a chat, a document or anything git
keeps. Public accounts are `jimbonesgit`, never `the private account`.

### Waiting, best value first

| | Key | What it opens | Cost | Time | Goes into |
|---|---|---|---|---|---|
| K1 | Film catalogue (Movie of the Night) | eutube: Netflix, Disney+ and the others in its search | Free, no card, 1,000 searches a month | 5 min | eutube's settings, on each device |
| K2 | Google sign-in for eumail | eumail on the phone: "Sign in with Google" instead of an app password | Free | 20 min | `eumail/android/oauth-clients.properties` |
| K3 | Telegram `api_id` and `api_hash` | eumessages: Telegram, which can then be built | Free | 5 min | Keep both in eusafe until it is built |
| K4 | Google Places | eumaps: Google's ratings, hours and closures | A card is required; held inside the free allowance | about an hour | A Cloudflare Worker's secret, never the app |
| K5 | Microsoft sign-in for eumail | eumail on the phone: Outlook and work accounts | Free | 20 min | The same file as K2 |

**K1. Film catalogue**
1. Make an account at `developers.movieofthenight.com` and copy the key.
2. The same key works on every device:
   - Phone: eutube › Settings › Films and series › Your key.
   - TV or projector: Settings › Search › Films and series.
   - Computer: move the mouse in eutube › Films and series › Settings.
3. Tick your services and check the country on each.
4. Every device draws on the same 1,000 a month. A search repeated within the hour on one device is not counted again.

**K2. Google sign-in for eumail.** First say yes to [decision M3](FOR_JIM_DECISIONS.md).
1. console.cloud.google.com, signed in as jimbonesgit › new project "eumail".
2. Google Auth Platform › Get started. Try **Personal**; if it refuses Gmail's scope, **External**.
3. Data access › Add scope `https://mail.google.com/`.
4. If External: Audience › **Publish app**. Left in "Testing", every sign-in ends after 7 days.
5. Clients › Create client › **iOS**, bundle ID `com.eumeter.eumail`. Copy the client ID, `NNN-xxx.apps.googleusercontent.com`.
6. In `eumail/android/oauth-clients.properties`:

       google.client_id=NNN-xxx.apps.googleusercontent.com
       google.redirect_uri=com.googleusercontent.apps.NNN-xxx:/oauth2redirect

7. Rebuild (section 3). It prints "OAuth sign-in through eumail's own clients: google".

Why an iOS client, and what Google may object to: `docs/EUMAIL.md`.

**K3. Telegram**
1. Sign in at https://my.telegram.org with your phone number › API development tools › any name, for example "eumessages".
2. Put the `api_id` and `api_hash` in eusafe and tell me they exist, not what they are. I will build Telegram to read
   them from a file git does not keep.

**K4. Google Places for eumaps.** Only if ratings are worth a card and a small server; eumaps works without.
The steps are in `eumaps/docs/HOSTING.md` §7.2 (Google) and §7.3 (Cloudflare, which also wants a free account). The
Worker's own caps keep it under the free allowance.

**K5. Microsoft for eumail.** Only with an Outlook, Hotmail or work account. The steps are in `docs/EUMAIL.md`,
"Jim's checklist — Microsoft".

### Not worth getting yet

- **Live times for cities that want a key** (Sydney, Melbourne, Stockholm, Zürich, Dublin, Chicago, New York and others).
  The key would be published with the maps for anyone to read. They need a small server of ours that is not built. The
  first batch in section 2 needs no key.
- **Timetables of Sydney and Stockholm:** `TFNSW_KEY` and `TRAFIKLAB_STATIC_KEY`, one `NAME=value` per line in
  `eumaps/bake/feeds/keys.env`. Used only on this computer, to download them.
- **eumaps learning new food words:** `ANTHROPIC_API_KEY` on the same Worker as K4. Paid by use; off.

### Already in place on this computer

| Key | For | File |
|---|---|---|
| Google sign-in for eusync | Google Drive from the computer | `eusync-desktop/src/main/resources/drive-client.properties` |
| Google Picker | Joining a shared room on Drive | `drive-picker.properties` |

Both are filled in; whether Google still accepts them was not checked. Git keeps neither, so a new computer needs them
copied over.

### Needs no key

The map itself, euweather, translation in eubrowser and eumail, eureferences, Signal and WhatsApp (they link from your phone).

## 2. Publish the eumaps maps and timetables (about 15 minutes once, then 2 minutes per refresh)

The app already looks for its maps and timetables at
`https://jimbonesgit.github.io/eumaps-layer/`. Until this is published, nobody's
phone finds a city to download (yours included). Everything is already
baked on this computer:
- the food layer in `eumaps/bake/out/food` (148 MB);
- Leipzig and Paris timetables in `eumaps/bake/timetables/transit` (3 MB).

**Public things go under `jimbonesgit`, never `the private account`** (the private account is the private
account this repo lives in). This computer's `gh` is signed in as the private account, so
first run `gh auth login` and sign in as jimbonesgit (`gh auth switch`
changes between them later; `gh auth status` shows which is active).

**Once:** create the site (skip this if `github.com/jimbonesgit/eumaps-layer` already exists):

    gh repo create jimbonesgit/eumaps-layer --public --description "eumaps food layer and timetables (OpenStreetMap, ODbL; GTFS)"

**Each time you publish.** Paste this whole block from the `eumaps/` folder:

    cd ~/Documents/GitHub/measure/eumaps
    rm -rf /tmp/eumaps-layer && mkdir /tmp/eumaps-layer
    cp -r bake/out/food /tmp/eumaps-layer/food
    cp -r bake/timetables/transit /tmp/eumaps-layer/transit
    touch /tmp/eumaps-layer/.nojekyll
    printf 'OpenStreetMap food places for eumaps.\n\n(c) OpenStreetMap contributors, Open Database Licence (ODbL).\n\nPublic-transport timetables for eumaps, baked from the operators'"'"' GTFS feeds; licences per city in transit/catalogue.json.\n' > /tmp/eumaps-layer/README.md
    cd /tmp/eumaps-layer && git init -q -b gh-pages && git add -A && git commit -q -m "publish $(date +%F)"
    git push --force https://github.com/jimbonesgit/eumaps-layer.git gh-pages

**Once, after the first push:** turn the site on. On github.com, open the
repository, then Settings › Pages › Source "Deploy from a branch" ›
`gh-pages`, folder `/`, then Save. It takes a minute or two to go live.

**Check it** by opening these in a browser. Both should show text, not "404":
- https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json
- https://jimbonesgit.github.io/eumaps-layer/food/index.json

**Keeping timetables fresh.** Paris's feed only covers about four weeks, and
Leipzig's covers a year. When a city runs out, its row in eumaps says
"Ends …". Then:
1. Download that city's new GTFS zip from the operator into
   `eumaps/data/gtfs-src/<city>/`.
2. Re-bake it:

       bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/<city>/<file>.zip --id <city> --name "<Name · Operator>" --days 60

3. Run the publish block again.

I'm not allowed to download feeds from this computer myself, so I can't do this step for you.

### Live times (delays, cancellations, alerts), city by city

You asked for the biggest cities in the world first, then Germany, then Europe. I read
each operator's public pages and put every city, with its addresses, licence and the page
each fact comes from, in `eumaps/bake/feeds/catalogue_sources.json` (90 rows). I did not
download any feed.

**No keys are needed for the first batch.** A feed that needs a key can't be used yet: the
key would be published in `catalogue.json` for anyone to read, and most key terms forbid
sharing it or cap use per key. Those cities (Sydney, Melbourne, Stockholm, Zürich, Dublin,
Chicago and others) would need a small relay of ours that holds the key, like the Google
proxy. That relay isn't built. Don't register for anything until you decide you want it.

**The first batch, best value for the least effort:**

| # | City | Feeds | What to know |
|---|---|---|---|
| 1 | Berlin (VBB) | delays | CC BY 4.0; no alerts feed |
| 2 | Boston (MBTA) | delays, alerts | Credit "MassDOT" |
| 3 | Toronto (TTC) | delays, alerts | First open https://gtfsrt.ttc.ca/ in a browser to confirm the address |
| 4 | Seattle (King County Metro) | delays, alerts | Must show "…data provided by permission of King County" (it's the credit line) |
| 5 | Madrid and Barcelona (Renfe Cercanías/Rodalies) | delays, alerts | Commuter rail only; Spain has no metro or bus feeds |
| 6 | Oslo (Entur) | delays, alerts | Open (NLOD) |
| 7 | Toulouse (Tisséo) | delays, alerts | ODbL |
| 8 | Lille (ilévia) | delays | Served through France's national cache, which is the best case |
| 9 | Munich, through gtfs.de (all of Germany) | delays | Trial: see below |
| 10 | Amsterdam (OVapi, all of the Netherlands) | delays, alerts | Heavy: about 3.7 MB a minute while a journey is open |

Ready after these: Rennes, Nantes, Bordeaux, SNCF trains, Kraków, Szczecin and Turin (Turin is
non-commercial only).

**Big cities with no live feed anyone can use:**
- None at all: London, Paris (its live data isn't GTFS-Realtime), Tokyo (bus positions only),
  Seoul, São Paulo, Singapore, Madrid's metro and buses, Istanbul, Hong Kong, Mumbai, Beijing
  and Shanghai.
- Mexico City and Bogotá: not clear yet.
- New York: the MTA forbids apps fetching its feeds directly, so it needs the relay.

**Germany beyond Berlin.** Munich, Hamburg, Leipzig, Frankfurt, Köln and the rest publish no
live feed of their own. gtfs.de publishes one free feed for the whole country (CC BY-SA, beta).
It only matches timetables baked from gtfs.de's own Germany zip, not from the city's own zip, so
Leipzig would have to be re-baked from gtfs.de. Its size is not published. Before more cities:
1. Open https://realtime.gtfs.de/realtime-free.pb once in your browser and note its size.
2. If it's more than a few MB, write to info@gtfs.de and ask whether phones may fetch it
   directly.

**Steps:**
1. See the list: `cd ~/Documents/GitHub/measure/eumaps && python3 bake/fetch_and_bake.py --list`
2. See what it would do, without downloading anything:
   `python3 bake/fetch_and_bake.py first --dry-run`
3. Do it: `python3 bake/fetch_and_bake.py first`, or name cities, as in
   `python3 bake/fetch_and_bake.py berlin boston`.
   - It downloads each timetable once into `data/gtfs-src/` and bakes it with its live feeds.
     It prints what it did and a summary at the end.
   - The Germany and Netherlands zips are 270 MB each. Leave them for last, or skip them.
   - Bordeaux and SNCF have no direct download link. The script says where to get the zip and
     where to put it.
4. Publish with the block above.
5. On the phone, open a city, then a stop's departures. The line under them should say "Live
   times from …'s own feed".
6. A city whose timetable runs out needs re-baking. Run the same command with `--refresh`, then
   publish again.

Keys for a download (Stockholm, Sydney): [section 1](#1-keys-and-registrations).

**The food layer is the default now.** With "Food layer address" empty in Settings,
the app uses the layer it carries or the one at
`https://jimbonesgit.github.io/eumaps-layer/food/`, whichever was baked later — so
once you publish, a newer bake reaches phones without a new app.

## 3. Build eumail and try it (about 30–60 minutes, mostly waiting)

eumail is Thunderbird for Android with our layer on top. Its source lives
beside this repo, not in it. **Built again on 2026-12-06** with every phone
round laid since (`eumail/android/out/eumail.apk`): `./install-phone.sh eumail`
is all that is left. To rebuild after a later round:

    cd ~/Documents/GitHub/measure
    eumail/fetch.sh                 # downloads Thunderbird's source to ../eumail-thunderbird/src
    JAVA_HOME=<a JDK 21> eumail/android/build.sh
    ./install-phone.sh eumail

For `<a JDK 21>`: Android Studio's own one works,
`~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr`, if it
is 21. Otherwise use any JDK 21. If the build stops with an error, send me
the last 30 lines.

Setting it up on the phone is step 4 of [the transition](TRANSITION.md#4-mail-on-the-phone-gmails-app--eumail).

**eumail on the computer** (Thunderbird desktop with our layer; separate
from any Thunderbird you have — its own profile, menu entry and window; it
never reads ~/.thunderbird):

    ./install-desktop.sh eumail     # downloads Thunderbird 160.0 once (~100 MB, checksum-checked), no sudo

Then start **eumail** from the menu and add your accounts (it starts empty;
Thunderbird's "Import" can bring them from a Thunderbird profile if you
want). Gmail sign-in works here: on the desktop it really is Thunderbird.
Two things to tell me: does it look right (amber, warm dark), and do you
mind Settings saying "Thunderbird is managed by an organization" (the
price of the small add-on that lets eumessages see your inboxes; I can
switch to a way without that line).

## 3b. Build euoffice and try it (hours of waiting; start it before bed)

euoffice is Collabora Office with our layer (`euoffice/CLAUDE.md`). Its
source is already fetched beside the repo (`../euoffice-collabora/`, 4.2 GB,
with the French, Japanese and German translations and the two extra fonts).
Both are built (desktop .deb of 2026-12-02, installed; the phone APK). A
later round that changes the engine needs the build again. Each build compiles Collabora's LibreOffice engine,
so it is long, big and hungry. **Run one at a time, and not while other big
builds run** (the machine has 30 GB of RAM; an engine link plus Gradle
builds ran it out of memory on 2026-11-20).

Honest cost on this machine (8 cores, 30 GB RAM, ~350 GB free), estimated,
not measured:

| Build | Time, first run | Disk added | RAM |
|---|---|---|---|
| desktop (.deb) | about 2–3 hours | about 20–30 GB | peaks of 8–16 GB while linking |
| phone (APK, arm64) | about 2–4 hours | about 25–40 GB | the same |
| a later release | about the same (new engine); a layer-only change: minutes | — | — |

**Once, the build packages** (Ubuntu 24.04; from Collabora's qt/README.md):

    sudo apt install -y autoconf automake build-essential cmake fontconfig git \
      libcap-dev libcppunit-dev libpam0g-dev libpng-dev libssl-dev libtool \
      libzstd-dev npm pkg-config python3-lxml python3-polib qt6-base-dev \
      qt6-tools-dev qt6-tools-dev-tools qt6-webengine-dev qt6-websockets-dev \
      libnss3-dev bison flex gperf nasm zip unzip

and the engine's own build packages: tick "Source code" in Software &
Updates, then `sudo apt build-dep libreoffice` (JDK, gettext and the rest
its configure asks for). The first builds download the engine's third-party
sources, the editor's npm packages and Gradle's parts; euoffice itself never
needs the network afterwards.

**Desktop:**

    cd ~/Documents/GitHub/measure
    nice euoffice/desktop/build.sh        # → euoffice/desktop/out/euoffice_…_amd64.deb
    ./install-desktop.sh euoffice

Then start euoffice from the menu.

**Phone** (needs the NDK the release names, once:
`~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "ndk;29.0.14206865" "platforms;android-37.0"`):

    JAVA_HOME=~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 nice euoffice/android/build.sh
    ./install-phone.sh euoffice

If a build stops with an error, send me the last 40 lines. To take a newer
Collabora release later: `euoffice/fetch.sh latest`, then the build again.

Spelling, hyphenation and thesaurus for English, French and German, and
Japanese fonts, come from Ubuntu's packages; the install script (dpkg)
doesn't add them by itself, so once:

    sudo apt install hunspell-en-us hunspell-fr hunspell-de-de hyphen-en-us hyphen-fr hyphen-de mythes-en-us mythes-fr mythes-de fonts-noto-cjk

**What to look at:** the step-by-step list is `docs/EUOFFICE.md` §12
(about 15 minutes each, desktop and phone). In short: the colours (a light touch: amber for what is chosen, the start screen on the warm ground, the rest upstream's greys) in light and dark;
that a new document is a .docx/.xlsx/.pptx; that a .docx/.xlsx/.pptx of
yours looks right (a Georgia or Segoe UI text should keep its line breaks);
the interface in French/Japanese/German if you switch to them; on the
desktop, that a second launch with a file opens it in the running window.

**New since the last list (2026-11-21, not yet built):** on the desktop a
document you double-click opens ready to edit, and the template gallery
makes .docx/.pptx files (the desktop build converts them after the engine;
if a template still makes an .odt, the build log says why). Excel files are
recalculated when they open. On the phone, euoffice asks "Your name" once
before the first document (that is what signs your comments; skip it and
they say "Guest User"), the start screen wears the family colours in light
and dark, and editing a .csv/.txt offers an .xlsx/.docx copy instead of an
ODF one.

**New on 2026-11-21 (your decisions, not yet built):** track changes as in
Word — Review › View Changes › Hidden reads the clean text and you keep
editing while every change is still recorded (Inline shows the markup, Side
by Side the original beside the final); on the phone the show/hide button
sits in the top bar. The sidebar starts closed, the tools stay in the tabs
at the top (View › Sidebar opens it and it is remembered). The look is
lighter: amber accent and the start screen's ground only. Fonts: your own
Aptos (or Georgia, Segoe UI, Calibri …) when installed, else the closest
free one (Aptos → Selawik, measured against your Aptos). The phone opens
documents view-only until you tap the pencil, as you asked.

**Choices still waiting** ([the decisions](FOR_JIM_DECISIONS.md), M4): the intro documents (they stay ODF
meanwhile), and Word's Simple Markup.

**Zotero:** euoffice talks to your local Zotero and has no sync of its own —
your library stays in Zotero, synced by Zotero's own sync and apps.
**Zotero from your own Zotero (desktop, about 2 minutes):** in Zotero 7,
Settings › Advanced › tick "Allow other applications on this computer to
communicate with Zotero". Start euoffice, open a text document: a Zotero
menu should appear in the References tab, showing your library, with no
API key set. (In every euoffice before 16 December this could not work; it
needs the new one.) The styles Zotero has on this computer work with no internet; the full list of styles needs it.

## 6. After each round

    ./install-phone.sh                  # the whole family
    ./install-phone.sh euview eumaps    # or only the ones named

On the computer, `./install-desktop.sh` works the same way. Start the apps
from the menu or tray afterwards.
