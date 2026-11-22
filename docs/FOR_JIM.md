# Things only you can do

Everything that's waiting on you, in one place, in the order I'd do it.
Each step says what to run or tap, and what you should see.
Tick things off here (or tell me) and I'll keep this list up to date.

Last updated 2026-11-22.

---

## 0. The rename: eulock is eusafe, euclock is eutime (2026-11-22)

Built and unit-tested, not run on a device or installed.

- **Computer:** run `./install-desktop.sh eusafe eutime` (or the whole
  family; the old words `eulock` / `euclock` still work as arguments). It
  stops the old programs, installs `eusafe` and `eutime`, and removes the old
  packages `eulock` and `euclock` (the program only), saying so. Then start
  eusafe and eutime from the menu: at first start each renames its old
  folders (`~/.config/eulock` → `~/.config/eusafe`, `~/.local/share/eulock` →
  `~/.local/share/eusafe`, the same for euclock → eutime). You should see
  your vault and your stopwatches exactly as before. If a window says there
  are folders under both names, nothing was moved: tell me.
- **eubrowser on the computer:** reinstall it in the same go
  (`./install-desktop.sh eubrowser`) and restart it: its filling now looks
  for eusafe (`$XDG_RUNTIME_DIR/eusafe/agent.sock`). The connection you
  allowed and its switches are kept.
- **Phone:** run `./install-phone.sh` for the WHOLE family once (eumeter and
  eutime talk through a door named for the app, so both must be the new
  build; one without the other falls back to "eumeter isn't on this phone").
  eusafe and eutime update in place: same vault, same alarms, same icon
  position, the fingerprint and PIN, the autofill choice and the launcher
  shortcuts all stand. Only the name under the icon changes.
- Old `eu://euclock/…` links (tiles, notes) still open eutime. Nothing in
  the record is rewritten.

## 1. Picks and decisions (a minute each)

Settled 2026-11-21 (built): euview marks up PDFs; euview may keep playing
audio behind the lock screen (asked once, never again if you say no); room
captures go to the main record by default; routines have "Run now" and a
home tile; Done on an early "also" nudge leaves the real reminder coming;
eusafe keeps an unsaved entry through the 30 s lock; live feeds start with
the biggest cities, then Germany and Europe (§2); euweather's rain cut-off
is a setting. Routines' app blocks (built, `docs/ROUTINES.md` §8): Android's
Settings always opens, so euhome can always be switched off; a firm block's
emergency end counts down first, 1, 5 or 15 minutes as the step says (1 by default); and a block can let calls and
messages from chosen people and groups through ("only Family"), with
everyone else's held quietly until it ends.

Still open:

| What | Where to look | What I need |
|---|---|---|
| **euoffice: what to change after a first try** | `docs/EUOFFICE.md` §6 | nothing until you've used it |

---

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

Keys, if you ever need one for a download (Stockholm, Sydney): put them in
`eumaps/bake/feeds/keys.env` (one `NAME=value` per line; git ignores the file) or in the
environment. The catalogue row names the variable.

**The food layer is the default now.** With "Food layer address" empty in Settings,
the app uses the layer it carries or the one at
`https://jimbonesgit.github.io/eumaps-layer/food/`, whichever was baked later — so
once you publish, a newer bake reaches phones without a new app.

---

## 3. Build eumail and try it (about 30–60 minutes, mostly waiting)

eumail is Thunderbird for Android with our layer on top. It has never been
built yet. Its source lives beside this repo, not in it.

    cd ~/Documents/GitHub/measure
    eumail/fetch.sh                 # downloads Thunderbird's source to ../eumail-thunderbird/src
    JAVA_HOME=<a JDK 21> eumail/android/build.sh
    ./install-phone.sh eumail

For `<a JDK 21>`: Android Studio's own one works,
`~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr`, if it
is 21. Otherwise use any JDK 21. If the build stops with an error, send me
the last 30 lines.

**Then on the phone:**
1. Open eumail and add your Gmail account.
   - **If Google refuses the sign-in** (likely: Thunderbird's Google
     permission is tied to Thunderbird's own app name), you have two options:
     - (a) For now, sign in with a Gmail *app password*: Google Account ›
       Security › 2-Step Verification › App passwords.
     - (b) Later, register eumail's own Google sign-in. That's about 20
       minutes in the Google Cloud console, and I'll write the exact steps
       when you want it. One thing to remember: set it to "In production",
       not "Testing", or sign-ins expire every 7 days (the eusync lesson).
2. In eumessages, go to Settings › Mail and choose how mail shows: one
   place, two sides, or separate app.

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

---

## 3b. Build euoffice and try it (hours of waiting; start it before bed)

euoffice is Collabora Office with our layer (`euoffice/CLAUDE.md`). Its
source is already fetched beside the repo (`../euoffice-collabora/`, 4.2 GB,
with the French, Japanese and German translations and the two extra fonts).
It has never been built. Each build compiles Collabora's LibreOffice engine,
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

**Choices still waiting** (§1 above): the intro documents (they stay ODF
meanwhile), and Word's Simple Markup.

**Zotero:** euoffice talks to your local Zotero and has no sync of its own —
your library stays in Zotero, synced by Zotero's own sync and apps.
**Zotero from your own Zotero (desktop, about 2 minutes):** in Zotero 7,
Settings › Advanced › tick "Allow other applications on this computer to
communicate with Zotero". Start euoffice, open a text document: a Zotero
menu should appear in the References tab, showing your library, with no
API key set. If it doesn't, run the check in `docs/EUOFFICE.md` §4.2 and
send me what it prints.

---

## 4. Link Signal to eumessages (about 5 minutes; first real test)

This has never talked to Signal's servers. It's built to Signal's own
"linked device" rules (like Signal Desktop), so your account isn't at risk.
At worst the link fails or Signal drops it.

1. In eumessages, go to Settings › Signal › Link with Signal. A code appears.
2. Scan that code from Signal › Settings › Linked devices › "+".
   - **The catch:** if Signal is on the same phone, you can't point the
     phone at its own screen. Take a screenshot of the code, open it on
     the computer screen, and scan it from there.
3. If it links, send yourself a message from another person or device and
   see it arrive in eumessages.
4. If it fails, send me the exact message on screen. Unlinking is one tap
   in eumessages plus removing it from Signal's Linked devices.

---

## 5. Only when you want them

- **Telegram in eumessages:** register an app at https://my.telegram.org
  (API development tools; any name, e.g. "eumessages"). It gives an
  `api_id` and `api_hash`. Send me those and I'll build Telegram.
- **Google ratings and hours in eumaps:** `eumaps/docs/HOSTING.md` §7 has
  the step-by-step list. It needs a Google Cloud project with billing, so
  it waits until you decide it's worth it.

---

## 6. After each round

    ./install-phone.sh                  # the whole family
    ./install-phone.sh euview eumaps    # or only the ones named

On the computer, `./install-desktop.sh` works the same way. Start the apps
from the menu or tray afterwards.
