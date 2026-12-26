# Developer steps: one sitting, start to finish

Last updated 2026-12-19. Everything only the owner of eusuite's accounts, keys and source can do, numbered in the
order you do it: work down the page. Each step says how long it takes, what you need, exactly what to do, and how to
tell it worked. The transition's steps (moving over to each app) slot in where the route below says; they too are
numbered in the order you do them.

## Start here: the sitting in order

| Stage | Do | Meanwhile, while it builds | Working afterwards |
|---|---|---|---|
| 1. Get ready | [Back up](#back-up-first-the-files-only-this-computer-has) (done) and [0](#0-before-you-start-5-minutes) | | |
| 2. Install | [1](#1-install-on-both-devices-an-hour-or-more-the-first-time-building-by-itself) | [2](#2-github-as-jimbonesgit-10-minutes) to [6](#6-telegram-5-minutes), in the browser | every app on both devices |
| 3. Move over on the computer | transition [1 to 8](TRANSITION.md#1-1password--eusafe), in order | between them, [7](#7-publish-the-source-20-minutes) and [8](#8-publish-the-eumaps-maps-and-timetables-15-minutes) | passwords, browser, mail, files, calendar, references, books, messages |
| 4 to 6 in one go | [one script, then leave](#steps-9-to-11-in-one-go-start-it-and-leave) | anything light, or sleep | all of 4, 5 and 6, but for the signing in and the looking |
| 4. Mail on the phone | [9](#9-build-eumail-for-the-phone-and-sign-in-about-an-hour-mostly-waiting), then transition [9](TRANSITION.md#9-mail-on-the-phone-gmails-app--eumail) | carry on with stage 3 | Gmail on the phone |
| 5. Updates for everyone | [10](#10-a-release-anyone-can-download-an-hour-of-building-then-15-minutes) | transition [10](TRANSITION.md#10-smarttube-or-youtube-on-a-tv--eutube), eutube | your devices and everyone's update themselves from here on |
| 6. Overnight | [11](#11-euoffice-hours-of-building-start-it-last); in the morning transition [11](TRANSITION.md#11-word-or-wps--euoffice) | sleep | euoffice with the References panel |
| 7. When you like | [12](#12-live-times-for-the-first-ten-cities-30-minutes-optional), [13](#13-google-places-for-eumaps-about-an-hour-optional-a-card-is-needed), [14](#14-eureferences-in-word-and-google-docs-30-minutes-to-try-both-on-your-own-documents-the-stores-later) | | live times, Google ratings, the Word and Docs add-ons |

Only one thing builds at a time. If something does not go as written, tell me the step and the last lines on the
screen.

**Three rules for the whole sitting**
- **Everything of eusuite is under `jimbonesgit`**, the private working copy (`jimbonesgit/eusuite-work`) included.
  The old private account appears nowhere; the scripts check that it never comes back.
- **What has a free cap stays private.** Where a free allowance counts users or uses (Google's 100 accounts for an
  unverified sign-in client, and the like), eusuite's own key or client is never in the public source or a public
  build: it lives in a file git ignores and goes only to people you give it to. The public source says how anyone
  gets their own, as you did, since each person's own allowance is enough for them. What scales without limit goes
  in everyone's hands. The list: [What stays private](#what-stays-private-because-it-has-a-cap).
- **A key goes in the place the step names, and into eusafe as a note.** Never into a chat, a document or any file
  git keeps (each step says which files git ignores).
- **One big build at a time.** This computer has 30 GB of memory; two big builds at once have run it out before.
  Everything here that builds says so.

## Back up first: the files only this computer has

These are kept out of git on purpose, so no copy of them exists anywhere else. If this computer is lost, so are they,
and three of them cannot be made again: without the first four rows no app of the family can ever be updated again on
any phone, yours or anyone's.

| File | What it is | If lost |
|---|---|---|
| `~/Documents/GitHub/measure/eumeter-upload.jks` | the release signing key | no phone app can be updated again, anywhere |
| `~/Documents/GitHub/measure/keystore.properties` | that key's passwords | the same (or keep the passwords in eusafe) |
| `~/.android/debug.keystore` | the old key every app was signed with before 18 December; signing now uses it too | apps can no longer be signed for Android 8, and the key move has to be redone |
| `~/Documents/GitHub/measure/eu-index-key.pem` | signs the list euinstaller reads | no euinstaller anywhere believes a new list until people reinstall it by hand |
| `~/Documents/GitHub/measure/eusync-desktop/src/main/resources/drive-client.properties` | eusync's Google sign-in on the computer | made again in Google's console (an hour) |
| `~/Documents/GitHub/measure/drive-picker.properties` | the Google Picker for shared rooms | the same |

**Done 2026-12-19:** the six are in your Dropbox, at `~/Dropbox/Other/eukeys` (your choice: the cloud, not a USB
stick), each compared byte for byte with the original. Check that Dropbox shows them synced (its tray icon, or
dropbox.com › Other › eukeys).

**Again whenever one of them changes** (a minute):

    cd ~/Documents/GitHub/measure
    B=~/Dropbox/Other/eukeys
    cp -p eumeter-upload.jks keystore.properties eu-index-key.pem drive-picker.properties \
          eusync-desktop/src/main/resources/drive-client.properties ~/.android/debug.keystore "$B"/
    ls -l "$B"                # six files

Put the passwords from `keystore.properties` in eusafe as a note too. Since these files now sit in your Dropbox
account, keep that account's two-step sign-in on: anyone who gets into it could sign apps as eusuite. Never put them
in a chat, an email or a repository.

**Worked if** `ls -l ~/Dropbox/Other/eukeys` lists six files of the sizes they have here.

## 0. Before you start (5 minutes)

**Have to hand**
- The phone and its USB cable (or wireless debugging already paired), for steps 1 and 9.
- eusafe open, to note each key as you get it.
- Sign-ins: the jimbonesgit GitHub account, your public Google account (the one eumaps names as contact,
  jimbonesmail@gmail.com), and for step 4 a Microsoft account.

**Check the computer is free.** In a terminal:

    cd ~/Documents/GitHub/measure
    free -m                   # "available" in the Mem row: more than 12000 is comfortable
    scripts/eu-left           # should say "nothing left running"
    git status --short        # anything listed is not committed; only committed work is published

If `eu-left` names something running, let it finish or end it before step 9.

## 1. Install on both devices (an hour or more the first time, building by itself)

Each script builds first, then installs, and ends with one line per app: installed and checked, NOT YET (that app was
open: close it and run the script again with its name) or NOT INSTALLED and why. Nothing is started for you. One script
at a time; while one builds, do steps 2 to 6 in the browser.

1. **The computer:**

       cd ~/Documents/GitHub/measure
       ./install-desktop.sh        # asks for your password once at the start

   It also sets up the daily look for newer builds (`eu-updates-fetch.timer`). It never puts an older release over a
   build made here.
2. **The phone.** Once: Settings › About phone › tap "Build number" seven times; then Settings › Developer options ›
   USB debugging on. Plug in the cable and say yes on the phone's screen. Then:

       ./install-phone.sh

   The first time, it puts euinstaller on first, then moves every app onto the family key in place (step 10 says why).
   The apps simply carry on; nothing is reinstalled. If one says "signed with a different key", tell me before
   uninstalling anything.
3. **On the phone, open euinstaller once** and allow it to install apps (Android asks once). Your own builds show "Up
   to date" or "This phone's build is newer".
4. **Other programs' windows as tabs** (GNOME):

       eushell/install.sh          # then log out and in, when it suits you

**Worked if** both scripts' last lines say "installed and checked" for each app, and `scripts/eu-left` says "nothing
left running".

**Later:** run 1 and 2 again whenever you want the newest of everything, or only the apps named
(`./install-phone.sh eumail`). From step 10 on, euinstaller and the daily look do it for you.

## 2. GitHub as jimbonesgit (10 minutes)

Since 19 December everything of eusuite is under jimbonesgit, the private backup included: this repository's history
was rewritten so that every commit is by Jim Bones, and nothing in it names the old private account. **Both accounts
stay signed in:** your other projects keep using the old one, and only this folder (and eusuite's publishing) uses
jimbonesgit, whichever account is active. Use a second terminal if an install is running in the first.

1. Both accounts in `gh`: `gh auth status` lists jimbonesgit and the old one. If jimbonesgit is missing,
   `gh auth login` and sign in as it in the browser. Make active the account your other projects use
   (`gh auth switch -u <its name>`): nothing here depends on which one is active.
2. This folder signs in as jimbonesgit by name (set here on 19 December; needed again only in a fresh clone):

       cd ~/Documents/GitHub/measure
       git config --local --replace-all credential.https://github.com.helper ''
       git config --local --add credential.https://github.com.helper '!f() { test "$1" = get || exit 0; echo username=jimbonesgit; echo "password=$(gh auth token -u jimbonesgit)"; }; f'

3. The private backup's new home, once:

       cd ~/Documents/GitHub/measure
       export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit
       gh repo create jimbonesgit/eusuite-work --private --description "eusuite, working copy"
       git push -u origin main   # the remote already points at it

4. VS Code: nothing to change, stay signed in as you are. Source Control › Sync Changes in this folder goes through
   the setting of point 2, so it backs up to `jimbonesgit/eusuite-work` as jimbonesgit; your other folders sync as
   before.
5. On github.com, signed in as the old account: archive or delete its old copy of this repository, once
   `jimbonesgit/eusuite-work` shows today's commits.

**Worked if**, in this folder, `printf 'protocol=https\nhost=github.com\n\n' | git credential fill | head -3` shows
`username=jimbonesgit`; github.com/jimbonesgit/eusuite-work shows the newest commit by Jim Bones; and VS Code's Sync
goes through.

## 3. Register eumail with Google (20 minutes)

**Your decision (2026-12-18): Gmail sign-in in eumail on the phone, "of course".** eumail's layer for it is built and
waiting for this registration. Until it is done, Gmail on the phone works only with an app password.

**What it means, so nothing surprises you later**
- eumail signs in through Google's page in the browser, which names eumail. It uses an **iOS-type** sign-in client of
  eumail's own. Google's Android-type clients would need Google Play services' sign-in, which the open-source
  Thunderbird that eumail is built on doesn't have. Several open mail apps do the same. Google doesn't intend it, and
  could close it. Then app passwords remain, and they always work.
- Full Gmail access (`https://mail.google.com/`) is what Google calls a **restricted** permission. Until Google
  verifies eumail:
  - each person signing in first sees "Google hasn't verified this app", then taps Advanced › Go to eumail;
  - **at most 100 different Google accounts can ever sign in**, counted over the project's life. Yours is one. So
    the client goes only into the builds you give people yourself, never into the public source or release (rule
    "What has a free cap stays private" at the top): strangers can't use up your 100.
- **Past those 100,** everyone else uses an app password until Google verifies eumail. Verification asks for:
  - a home page and a privacy policy on a domain you own and prove to Google;
  - a short video of the sign-in;
  - a written reason for full mail access;
  - a yearly security assessment by a lab Google approves, which you pay for.
  Nothing to do about it now; it is the road if eumail gets popular.
- **Settled for you:** the project is set up as *External* and *In production*, not *Personal*. Personal skips the
  warning but signs in your own account only, so the builds you give others could not sign them in. And never leave it
  in *Testing*: there every sign-in lapses after 7 days.
- The client ID goes into a file git ignores (point 6), never into the public source: not because it is secret (an
  installed app's client ID isn't), but because of the cap. People building eumail from the public source register
  their own client the same way (docs/EUMAIL.md §10.1), each with their own 100.

**First, the privacy page Google asks for** (5 minutes, once). Google will not publish the app without a privacy
policy at an address on a domain you hold. It is written: `site/` in this repository is eusuite's home page and its
one privacy policy, `privacy.html`, with a part each for eumeter, eusync and eumail (the eumail part carries Google's
"Limited Use" sentence). This block puts it at `https://jimbonesgit.github.io/`, and turns the old eumeter and eusync
page (`jimbonesgit.github.io/eumeter-site/`, the address eusync's consent screen names) into a page in the same
design that sends to it. Only that site's `index.html` is replaced; anything else on it stays. Paste the whole block:

    export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit; other folders keep their account
    cd ~/Documents/GitHub/measure
    gh repo create jimbonesgit/jimbonesgit.github.io --public --description "eusuite"
    rm -rf /tmp/eusite && cp -r site /tmp/eusite && touch /tmp/eusite/.nojekyll
    cd /tmp/eusite && git init -q -b main && git add -A && git -c user.name="Jim Bones" -c user.email="$(gh api user -q .id)+jimbonesgit@users.noreply.github.com" commit -q -m "site $(date +%F)"
    git push --force https://github.com/jimbonesgit/jimbonesgit.github.io.git main
    cd /tmp && rm -rf eumeter-site && git clone -q https://github.com/jimbonesgit/eumeter-site.git && cd eumeter-site
    cp ~/Documents/GitHub/measure/docs/play-store/privacy-policy.html index.html
    git add index.html && git -c user.name="Jim Bones" -c user.email="$(gh api user -q .id)+jimbonesgit@users.noreply.github.com" commit -q -m "The policy is eusuite's, at jimbonesgit.github.io/privacy.html" && git push -q
    cd ~/Documents/GitHub/measure && rm -rf /tmp/eusite /tmp/eumeter-site
    gh api -X POST repos/jimbonesgit/jimbonesgit.github.io/pages -f 'source[branch]=main' -f 'source[path]=/'

The last `gh api` line may answer that the site already exists: that is fine. Commits are made as Jim Bones with
jimbonesgit's no-reply address, never your own git name.

**Worked if**, after a minute or two, https://jimbonesgit.github.io/privacy.html opens (dark, amber links, "eusuite
privacy policy"), and https://jimbonesgit.github.io/eumeter-site/ lands on its eumeter part. Later changes to `site/`:
the same block without `gh repo create`.

In Google's console below, on **Branding**: app home page `https://jimbonesgit.github.io/`, privacy policy
`https://jimbonesgit.github.io/privacy.html`, authorized domain `jimbonesgit.github.io`. Terms of service may stay
empty.

**Do** (signed in to Google as jimbonesmail@gmail.com)
1. https://console.cloud.google.com › the project list at the top › **New project**, name `eumail` › Create. Make sure
   `eumail` is the project chosen at the top.
2. Left menu › **Google Auth Platform** › Get started:
   - App name `eumail`, support email jimbonesmail@gmail.com › Next.
   - Audience: **External** › Next.
   - Contact information: jimbonesmail@gmail.com › Next › agree › Create.
3. **Data access** › Add or remove scopes › at the bottom, "Manually add scopes", paste `https://mail.google.com/` ›
   Add to table › Update › **Save**. It is listed under "Your restricted scopes".
4. **Audience** › Publishing status › **Publish app** › Confirm. It says "In production". If it offers to start
   verification, decline for now.
5. **Clients** › Create client:
   - Application type **iOS**, name `eumail phone`, Bundle ID `com.eumeter.eumail`. Leave the rest empty.
   - Create, and copy the Client ID. It looks like `123456789012-abc123def456.apps.googleusercontent.com`.
6. It is kept in `~/Documents/GitHub/measure/eumail/android/oauth-clients.local.properties` (git ignores it; done for
   you on 19 December from the value you entered), on the `google.client_id` line. No build reads it: that client ID
   **is the sign-in code** you paste in eumail yourself, and send to the people you give it to (step 9).

7. Note the client ID in eusafe ("eumail Google client").

**Worked if** the console's Audience page says "In production" and Clients lists `eumail phone` (iOS). The real test
is step 9.

## 4. Register eumail with Microsoft (20 minutes, only with an Outlook, Hotmail or work account)

Skip it if you have none: the step changes nothing for Gmail. Microsoft needs no verification for personal accounts.
A work account's administrator may have to approve eumail as an unverified publisher. There is no 7-day lapse.

**Do** (signed in to Microsoft with the account you want to own the registration)
1. https://entra.microsoft.com › Applications › **App registrations** › New registration:
   - Name `eumail`.
   - Supported account types: **Accounts in any organizational directory and personal Microsoft accounts**.
   - Register. Copy the **Application (client) ID** from the overview.
2. **Authentication** › Add a platform › **Android**:
   - Package name `com.eumeter.eumail`.
   - Signature hash `tRbyUN7KbtCkj/qUz7YMjCRaI10=` (the debug key your own phone's builds carry) › Configure.
3. **API permissions** › Add a permission › **APIs my organization uses** › search "Office 365 Exchange Online" ›
   Delegated › tick `IMAP.AccessAsUser.All` and `SMTP.Send` › Add. Then Add a permission › Microsoft Graph › Delegated
   › tick `offline_access` › Add.
4. In `eumail/android/oauth-clients.properties`, the two Microsoft lines:

       microsoft.client_id=<the Application (client) ID>
       microsoft.redirect_uri=msauth://com.eumeter.eumail/tRbyUN7KbtCkj%2FqUz7YMjCRaI10%3D

5. Note the client ID in eusafe.

The release builds of step 10 carry another key, so their hash is another. When you want Outlook sign-in in the public
eumail, tell me and I will give you the second hash to add as a second Android platform.

## 5. The film catalogue key (5 minutes)

It puts Netflix, Disney+ and the other services you subscribe to into eutube's search. A result opens in the
service's own app; eutube never plays it. Free, no card: 1,000 searches a month, shared by all your devices. A search
repeated within the hour on one device is not counted again.

**Do**
1. Make an account at https://developers.movieofthenight.com and copy your key. Note it in eusafe.
2. Enter it on each device:
   - Phone: eutube › Settings › Films and series › Your key.
   - TV or projector: eutube › Settings › Search › Films and series.
   - Computer: in eutube, move the mouse › Films and series › Settings.
3. On each, tick the services you have and check the country.

**Worked if** a search for a film you know is on one of your services shows it with that service's name, and opening
it starts that service's app.

## 6. Telegram (5 minutes)

Telegram in eumessages is not built yet. It needs an app key from Telegram, which may be built into the app but never
published with its source (Telegram's rule), so it lives in a file git never keeps.

**Do**
1. https://my.telegram.org › sign in with your phone number (Telegram sends a code to your Telegram app) › **API
   development tools**.
2. App title `eumessages`, short name `eumessages`, platform Android, the rest empty › Create.
3. Put the two values in a file at the top of the repository (open it in VS Code: `code ~/Documents/GitHub/measure/telegram.properties`):

       api_id=<the number>
       api_hash=<the 32 letters and digits>

   Save, then in a terminal `chmod 600 ~/Documents/GitHub/measure/telegram.properties`. git ignores the file, and the
   source check refuses to publish if it was ever committed.
4. Note both in eusafe as "Telegram for eumessages" too. (They can always be read again at my.telegram.org.)

**Worked if** `git status --short` in the repository does not list `telegram.properties`. Nothing uses it until
Telegram is built in eumessages; then the build reads it.

## 7. Publish the source (20 minutes)

You decided on 2026-12-18 to make the whole source public, so that anyone can use the apps and see how they are
progressing. It goes to **github.com/jimbonesgit/eusuite**, with its history, under the GPL 3 licence already at the
top of the repository. Everything below happens in one terminal, from the repository's folder.

**Where things stand (19 December).** This repository's history was rewritten: every commit is by Jim Bones, and the
old private account appears in no commit and no file. Your private working copy moves to
`jimbonesgit/eusuite-work` (point 1), so everything of eusuite is under jimbonesgit. The old history is kept, outside
the repository, in `~/Documents/GitHub/measure-history-before-jimbones.bundle`; delete it once you are happy.

**What the public copy is.** The script makes a copy of the history and publishes that. In every commit of the copy:
- every commit is credited to jimbonesgit (its GitHub no-reply address, never your mail address);
- your given name reads **Jim** everywhere, also in file names and paths. Your last name appears nowhere;
- swear words are starred (`f***`, `s***`, `d***`), all quotes of you;
- Python's cache files and an office lock file are left out.
Data that is other people's words is left as it is (place names, test fixtures). Before anything is pushed, every
commit and every file of the copy is read again, and the script refuses if any of these words is left. The same
history always makes the same copy, so publishing again later only adds the new commits on top. Your private copy
(`eusuite-work`) keeps everything as it is.

**Not in it** (the script checks each time):
- no key, password or signing file, now or in any earlier commit;
- nothing with a free cap: your eumail Google client and your Telegram key live in files git ignores
  ([What stays private](#what-stays-private-because-it-has-a-cap)), and were taken out of the history too;
- no data of yours (record, messages, mail, Zotero, Kindle), and no file too large for GitHub.

**Public once published:** your words in the docs (as Jim, swears starred), "Jim Bones" on the release key,
plans and open questions in `docs/`, and jimbonesmail@gmail.com (already in eumaps).

**Do**
1. **Your private copy at jimbonesgit**: [step 2](#2-github-as-jimbonesgit-10-minutes), points 2 to 5, if not done
   yet (both accounts stay signed in; only this folder uses jimbonesgit). If you did not run step 3's site block
   (the privacy page at jimbonesgit.github.io), run it now.
2. **The check** (publishes nothing, uses no network):

       scripts/publish-source.sh

   It must end with "Nothing stops it". If it says "NOT PUBLISHED", send me its last 20 lines.
3. **Publish:**

       scripts/publish-source.sh --go

   The first time, it creates the public repository. It ends with "PUBLISHED: github.com/jimbonesgit/eusuite now has
   main as of …".
4. **On github.com/jimbonesgit/eusuite:**
   - ⚙ beside About: add the topics `android`, `linux`, `privacy`, `kotlin`, `compose`.
   - Settings › General › Features: keep **Issues** on (the README sends people there). Turn off Wiki and Projects,
     unless you want them.
   - Settings › Code security: turn on **Secret scanning** and **Push protection** (free for public repositories).

**Worked if**
- github.com/jimbonesgit/eusuite-work (private) shows the newest commit by Jim Bones, and VS Code's Sync goes through;
- github.com/jimbonesgit/eusuite shows the README "eusuite" and the app table, newest commit today's, by jimbonesgit;
- your other projects still sync with the old account.

**Afterwards:** `scripts/publish-source.sh --go` whenever you want the public copy to catch up. It is never
automatic.

## 8. Publish the eumaps maps and timetables (15 minutes)

Every eumaps app already looks for its maps and timetables at `https://jimbonesgit.github.io/eumaps-layer/`. Until
they are there, no phone finds a city to download, yours included. Everything is baked on this computer: the food
layer in `eumaps/bake/out/food` (148 MB), and the Leipzig and Paris timetables in `eumaps/bake/timetables/transit`
(3 MB).

**Do**
1. Create the site, once (skip if `github.com/jimbonesgit/eumaps-layer` exists):

       export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit; other folders keep their account
       gh repo create jimbonesgit/eumaps-layer --public --description "eumaps food layer and timetables (OpenStreetMap, ODbL; GTFS)"

2. Publish. Paste this whole block:

       export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit; other folders keep their account
       cd ~/Documents/GitHub/measure/eumaps
       rm -rf /tmp/eumaps-layer && mkdir /tmp/eumaps-layer
       cp -r bake/out/food /tmp/eumaps-layer/food
       cp -r bake/timetables/transit /tmp/eumaps-layer/transit
       touch /tmp/eumaps-layer/.nojekyll
       printf 'OpenStreetMap food places for eumaps.\n\n(c) OpenStreetMap contributors, Open Database Licence (ODbL).\n\nPublic-transport timetables for eumaps, baked from the operators'"'"' GTFS feeds; licences per city in transit/catalogue.json.\n' > /tmp/eumaps-layer/README.md
       cd /tmp/eumaps-layer && git init -q -b gh-pages && git add -A && git -c user.name="Jim Bones" -c user.email="$(gh api user -q .id)+jimbonesgit@users.noreply.github.com" commit -q -m "publish $(date +%F)"
       git push --force https://github.com/jimbonesgit/eumaps-layer.git gh-pages
       cd ~/Documents/GitHub/measure && rm -rf /tmp/eumaps-layer

   (This one force-pushes on purpose: the site holds only the newest bake, never a history.)
3. Turn the site on, once:

       gh api -X POST repos/jimbonesgit/eumaps-layer/pages -f 'source[branch]=gh-pages' -f 'source[path]=/'

   or on github.com: the repository › Settings › Pages › Source "Deploy from a branch" › `gh-pages`, folder `/`, Save.
   It takes a minute or two to go live.

**Worked if** both of these open as text in a browser, not "404":
- https://jimbonesgit.github.io/eumaps-layer/transit/catalogue.json
- https://jimbonesgit.github.io/eumaps-layer/food/index.json

Then on the phone: eumaps › Settings › Transit › Timetables for a city lists Leipzig and Paris.

**When a timetable runs out.** Paris's feed covers about four weeks, Leipzig's a year. A city that has run out says
"Ends …" in eumaps. Download that city's new GTFS zip from its operator into `eumaps/data/gtfs-src/<city>/`, then:

    cd ~/Documents/GitHub/measure/eumaps
    bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/<city>/<file>.zip --id <city> --name "<Name · Operator>" --days 60

and run the publish block again (2 minutes). Downloads of feeds are yours to do: the agents never contact those
servers.

## Steps 9 to 11 in one go: start it and leave

One script does all the building and installing of steps 9, 10 and 11, one thing after another, never two at once.
Phone connected by USB, charger in, lid open, other big programs closed; in a terminal window of its own:

    cd ~/Documents/GitHub/measure
    scripts/build-queue.sh --publish

- It asks for your password once, at the start, and nothing after that. Then leave. The screen may lock; don't log out
  or close the window. Expect 5 to 10 hours at most; less where only what changed is compiled again.
- **`--publish`** also publishes the source as it is now and the release (step 10, point 4), and only if every build
  succeeded. Leave the word out to look at the release's list first; the script then ends with the line that publishes.
- Commit nothing meanwhile: an app changed after it was built is left out of the release.
- A step that fails does not stop the others. The last lines say what happened to each and what is left for you. Run
  the same line again and it does only what is missing.

Left for you afterwards: the Google sign-in in eumail on the phone (step 9, from point 3) and the look at euoffice
(step 11, "Look at"). The three steps below are the same work by hand, and what each thing is.

## 9. Build eumail for the phone and sign in (about an hour, mostly waiting)

eumail is Thunderbird for Android with our layer on top. Thunderbird's source lives beside this repository, in
`~/Documents/GitHub/eumail-thunderbird/`. This is a big build: start nothing else big while it runs.

**Do**
1. Build (about 5 minutes when little changed, up to an hour):

       cd ~/Documents/GitHub/measure
       JAVA_HOME=~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr eumail/android/build.sh --release

   - **There is one eumail for everyone.** It holds no client of yours, so the same file is on your phone, in the
     release and in euinstaller. Who may use your Google client is decided by whom you give the code to.
   - Thunderbird's source is already beside the repository, at THUNDERBIRD_25_0, the release our layer is laid on and
     tested with. **Don't run `eumail/fetch.sh`**: without a tag it moves to Thunderbird's newest release, where our
     layer has never been laid.
   - If it stops with an error, send me the last 30 lines.
2. Put it on the phone: `./install-phone.sh eumail`, or publish it (step 10) and take it in euinstaller.
3. Your code: copy the value after `google.client_id=` in `eumail/android/oauth-clients.local.properties` (or from
   eusafe) to the phone.
4. On the phone, in eumail: add an account › your Gmail address. Under the password field: **I have a sign-in code for
   Google** › paste it › **Sign in with Google**.
   - Google's page opens in the browser and says "Google hasn't verified this app": Advanced › Go to eumail (unsafe) ›
     allow. You come back to eumail and the Inbox fills.
   - **This has never been tried with Google.** If it shows "Error 400: redirect_uri_mismatch", Google refuses the
     return address eumail uses (`com.eumeter.eumail:/oauth2redirect`) for this kind of client. Tell me, and use
     an app password meanwhile (touch **Use an app password or another code**).
   - An account that already works keeps working, whichever way it was set up.
5. Notifications for the Inbox only, if asked. In eumessages: Settings › Mail, choose how mail shows there.

**Worked if**
- a mail read on the phone shows as read on the computer;
- a mail sent from the phone is in Sent on the computer;
- a mail sent to you arrives with the screen off.

**eumail on the computer** needs nothing from this step: there it really is Thunderbird, and Google's sign-in works
as in Thunderbird. Install it with `./install-desktop.sh eumail`, start it from the menu, add your accounts.

## 10. A release anyone can download (an hour of building, then 15 minutes)

The published source (step 7) lets people build the apps. A release lets them simply install them, and keeps them up
to date:
- the phone apps as `.apk` files, all signed the family's one way (below), euinstaller among them;
- the computer's apps as whole `.deb` packages, each with its own Java; eubrowser, eumail, eutube and eushell as small
  packages that set themselves up (their engines come from Mozilla); and euinstaller for the computer;
- `euinstaller.apk` and `euinstaller.deb`, under names that never change: the two addresses the guide gives;
- `eu-index.json` and `eu-index.json.sig`: the signed list of everything in the release. euinstaller reads the newest
  list once a day, on the phone and on the computer, and installs a newer build of each app a person has;
- checksums and short install notes.

It goes to github.com/jimbonesgit/eusuite › Releases, named by the day. The newest release is the one euinstaller
reads.

**One key, your phone and everyone's.** Every phone app, the ones `install-phone.sh` puts on your phone and the ones
in a release, is signed the same way by `scripts/release/family-sign.sh`: with your release key, carrying a "key
move" from the debug key your phone's apps were built with until now (`scripts/release/eu-signing.lineage`, Android's
APK Signature Scheme v3 rotation). So:
- the first `install-phone.sh` after 18 December updates each app on your phone in place, onto the family key.
  Nothing is reinstalled and nothing is lost (tried on an emulator: the app's files stayed, the family door stayed
  open between apps on either key, and a build signed with the debug key alone was refused afterwards);
- from then on a release build and your own build are updates of each other, so euinstaller can keep your phone up
  to date from the releases as it does everyone's. It offers no public build made from the same commit your phone's
  came from (`install-phone.sh` tells it), and nothing built before your phone's own install;
- a phone on Android 8 sees the debug key's signature on the same file (the key move needs Android 9); that is fine;
- the debug key now matters: it is in the backup at the top of this page.

**Once, before anyone uses the release: tell Google the release key, for eusync's Drive** (5 minutes). On a phone Google
knows eusync by its package and the key it is signed with. Until 18 December that was the debug key; a release carries
the release key. Without this, "Sign in with Google" in eusync on a phone may answer "Google sign-in isn't switched on in
this build of eusync".
1. https://console.cloud.google.com, the account and project that hold **eusync**'s sign-in (not eumail's) › Google Auth
   Platform › **Clients**. Leave the Android client that is there (the debug key).
2. Create client › **Android** › name `eusync release` › package `com.eumeter.eusync` › SHA-1:

       3F:46:2E:32:F6:2C:C0:06:8C:46:66:74:8D:42:1C:3E:64:BA:2F:D1

   Create. Nothing has to be downloaded or built again; Google may need a few minutes.
3. **Audience** says "In production". In Testing only listed people can sign in, and each is signed out after 7 days.

**Do**
1. Build the Gradle apps (about an hour; one big build, start nothing else):

       cd ~/Documents/GitHub/measure
       scripts/publish-release.sh build

   Its first line is "This release is number 2026122201, named 2026-12-22": the family's one version number, moved on
   in `gradle/eu-version.properties` before anything is built (the day and that day's count). Every phone app built
   from now on carries it, so a phone refuses any older build over this one. Commit that file with the release
   (`git add gradle/eu-version.properties && git commit -m "the release's number" -- gradle/eu-version.properties`),
   before the source is published. Always this step first, then the layer apps: they read the same file.
2. The layer apps' phone builds, one after another, each with the release key. Only the ones that changed since they
   were last built; the list in point 3 says which are too old. One built before 2026-12-21 still carries a number of
   its own until it is built again; gathering names those ("Still carrying a version number of their own"):

       JBR=~/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr
       eubrowser/android/build.sh --release                                    # about 20 minutes
       JAVA_HOME=$JBR eumail/android/build.sh --release                        # 5 minutes to an hour
       eutube/android/build.sh --release                                       # about 5 minutes; phones and TVs, one file
       eukeyboard/android/build.sh --release                                   # about 5 minutes
       JAVA_HOME=~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 nice euoffice/android/build.sh --release   # hours, if its engine changed

   euoffice for the computer is step 11. eubrowser, eumail, eutube and eushell for the computer need no building: their
   packages are made while gathering.
   eukeyboard's release build stops if the swipe model is not beside the repo
   (`~/Documents/GitHub/eukeyboard-swipe-model/swipe-model.bin`). It is there on this computer since 2026-12-22; on
   another computer, once: `eukeyboard/fetch.sh --model` (one 2.1 MB file from huggingface.co, checked by SHA-256).
   It also stops if Japanese's engine is not built beside the repo (`~/Documents/GitHub/eukeyboard-mozc-out/`, there on
   this computer since 2026-12-22). On another computer, once: `eukeyboard/fetch.sh --mozc` (Mozc's source and its
   build tools, about 5 GB beside the repo), then `eukeyboard/android/mozc-build.sh` (about 15 minutes).
3. Gather, publishing nothing yet:

       scripts/publish-release.sh

   It lists what it gathered into `~/eusuite-release/<date>/` and what it left out, with the reason. A file is only
   taken when it was built with the release key and is newer than the last change to its app. Each phone app is then
   signed the family's way, the computer's updater is packed, and the list is written and signed with the list key
   (`eu-index-key.pem`; it checks that key is the one whose public half the apps carry). "eu-index.json and its
   signature: list good" means the list checks out exactly as the apps will check it.
4. Publish (the source must be published first, step 7):

       scripts/publish-release.sh --go

   A second release on the same day is named `<date>.2` by itself. It ends with "PUBLISHED:" and the release's address. About 1.5 GB is uploaded.
5. Delete the gathered folder: `rm -rf ~/eusuite-release`.

### 10a. Early builds: for yourself and whoever helps try them out

The same builds, put out so that only a device with "Try early builds" on is offered them (euinstaller, Settings). It
takes the place of the install scripts for your own testing. The first time, each device needs an euinstaller that has the
switch: publish one public release first, or run the install scripts once more.
1. Build, exactly as in points 1 and 2 above (`scripts/publish-release.sh build`, then the layer apps that changed), and commit
   the number's file. An early build takes the family's next number like any other. A public release after it is always higher,
   also when you make it from a branch.
2. Publish the source (step 7), as for any release: the apps' licences ask that whoever gets a build can get its source.
3. Look first, publishing nothing: `scripts/publish-release.sh --early`. It gathers into `~/eusuite-release/early-<date>/`.
4. Publish: `scripts/publish-release.sh --early --go`. It ends with "PUBLISHED as early builds:". GitHub shows `early-<date>` (a second
   one that day: `.2`) and `early`, where euinstaller looks, both marked Pre-release; "Latest" stays the public one.
   "NOT FINISHED" gives the one command that finishes it.
5. On a device: euinstaller, Settings, Try early builds, then Updates.

An old early release may be deleted on GitHub at any time, but never the one named `early` nor the newest `early-<date>`. Each takes
about 1.5 GB there.

**Worked if** the release page lists the files, and an `.apk` downloaded on another phone installs and opens.

**How people stay up to date:** on the phone, euinstaller (installed from the release once, by hand) gets the other
apps and, once a day on Wi-Fi, installs newer builds of the ones the phone has. Android asks once per app (when
euinstaller first updates an app it did not install); after that the updates go on without a question (Android 12 and
later). On a TV it does the same for eutube. On the computer, euinstaller.deb brings `sudo eu-apply-updates get` (an app,
several, or all) and sets up a daily check; each newer app goes on when that app is next closed. Both believe a list only with a good signature, check every file's SHA-256 against it, and
refuse a list older than one they have seen.

## 11. euoffice (hours of building; start it last)

euoffice is Collabora Office with our layer. Since its last build (17 December), two changes wait for a desktop
build: a document saved under a name at the first Save As is no longer offered later as unsaved, and eureferences'
References panel in a text document's bar (needs eureferences installed too: `./install-desktop.sh euoffice
eureferences`). The engine built last time is still on disk (`~/Documents/GitHub/euoffice-collabora`, 31 GB), so
only what changed is compiled again: likely well under the first-run times below, but plan for them. Each build compiles
Collabora's engine, so it is long, big and hungry. Start it as the last thing, and let nothing else big run beside it.

| Build | Time, first run | Disk added | Memory |
|---|---|---|---|
| computer (.deb) | about 2 to 3 hours | about 20 to 30 GB | peaks of 8 to 16 GB while linking |
| phone (APK) | about 2 to 4 hours | about 25 to 40 GB | the same |
| a change to our layer only | minutes | | |

**Do** (the build packages and Collabora's source are already on this computer)

    cd ~/Documents/GitHub/measure
    nice euoffice/desktop/build.sh        # makes euoffice/desktop/out/euoffice_…_amd64.deb
    ./install-desktop.sh euoffice eureferences

If it stops with an error, send me the last 40 lines. The phone build is the one in step 10.2, without `--release`
for your own phone:

    JAVA_HOME=~/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 nice euoffice/android/build.sh
    ./install-phone.sh euoffice

**Look at, on the computer** (about 15 minutes)
1. Start euoffice from the menu: the start screen on the family's warm ground with amber accents, titled euoffice.
2. Menu entry › right-click › New document: `~/Documents/Text Document.docx` opens ready to edit. Type, Save: no
   "keep format?" question.
3. **The fix:** a new document › File › Save As › a name and folder of your choosing › close euoffice › start it
   again. It must not offer the untitled document as unsaved.
4. Double-click a .docx of yours: it opens ready to edit; save; still a .docx, line breaks unchanged.
5. A spreadsheet from Excel opens recalculated; `=XLOOKUP(…)` works.
6. Review › Record on, add a comment: it is signed with your name. View Changes › Hidden: the text reads clean, with a
   change bar in the margin; Inline shows the changes marked.
7. Template gallery: "Business Letter" makes `Business Letter.docx`.
8. With Zotero running and its "Allow other applications on this computer to communicate with Zotero" ticked (Zotero ›
   Settings › Advanced): References › Add Citation shows your library.
9. A second launch with a file opens it as a tab in the running window.

**On the phone** (about 15 minutes)
1. ＋ › text document: the name ends `.docx`; it opens; type, save; it opens in another app as a .docx.
2. Before the first document: "Your name". It then signs comments and tracked changes.
3. A .xlsx from Downloads opens; from a mail attachment it opens read-only, and the pencil offers "Edit a copy".
4. A document opens view-only first; the pencil makes it editable. The show/hide-changes button sits in the top bar.
5. Dark mode (system): everything readable, amber for what is chosen.

Send me what differs.

## 12. Live times for the first ten cities (30 minutes, optional)

Delays, cancellations and alerts from each city's own public feed, shown in eumaps while a journey or a stop's
departures are open. The first ten need no key:

| # | City | Feeds | Note |
|---|---|---|---|
| 1 | Berlin (VBB) | delays | CC BY 4.0; no alerts feed |
| 2 | Boston (MBTA) | delays, alerts | credit "MassDOT" |
| 3 | Toronto (TTC) | delays, alerts | first open https://gtfsrt.ttc.ca/ in a browser to confirm the address works |
| 4 | Seattle (King County Metro) | delays, alerts | its credit line must show (the bake adds it) |
| 5 | Madrid and Barcelona (Renfe Cercanías/Rodalies) | delays, alerts | commuter rail only |
| 6 | Oslo (Entur) | delays, alerts | open (NLOD) |
| 7 | Toulouse (Tisséo) | delays, alerts | ODbL |
| 8 | Lille (ilévia) | delays | |
| 9 | Munich and all of Germany, through gtfs.de | delays | beta; a 270 MB timetable; leave it for last |
| 10 | Netherlands (OVapi) | delays, alerts | a 270 MB timetable, and heavy while a journey is open: about 3.7 MB a minute |

**Do**
1. See what it would do, downloading nothing:

       cd ~/Documents/GitHub/measure/eumaps
       python3 bake/fetch_and_bake.py first --dry-run

2. Do it, without the two big ones:

       python3 bake/fetch_and_bake.py berlin boston toronto seattle madrid-cercanias barcelona-rodalies oslo toulouse lille

   It downloads each timetable once into `data/gtfs-src/`, bakes it with its live feeds, and ends with a summary. The
   two big ones, when you want them: `python3 bake/fetch_and_bake.py munich-gtfsde netherlands`.
3. Run the publish block of step 8 again.

**Worked if** on the phone, a stop's departures in one of these cities say "Live times from …'s own feed" under them.

**Not possible yet, so don't register for these:**
- Cities whose feeds want a key (Sydney, Melbourne, Stockholm, Zürich, Dublin, Chicago, New York): the key would be
  published with the maps for anyone to read. They need a small server of ours that holds it, which isn't built.
- No usable live feed exists at all for London, Paris, Tokyo, Seoul, São Paulo, Singapore, Istanbul, Hong Kong,
  Mumbai, Beijing or Shanghai.

## 13. Google Places for eumaps (about an hour, optional; a card is needed)

Google's ratings, opening hours and closures beside OpenStreetMap's places. eumaps works fully without it. The key must
never be in the app. It lives in a small Cloudflare Worker of ours (already written, in `eumaps/worker/`), which holds
the key, caps every kind of call below Google's free monthly allowance, and keeps answers so a place is paid for once.
At a handful of people the expected bill is zero. The first thing to run out is ratings, after about 27 new places a
day across everyone; past that, rows show no rating until the month turns.

**Decide first.** Google's terms forbid showing its place data on, or next to, a map that is not Google's. eumaps puts
Google-only places as pins on an OpenStreetMap map, and ratings in the list beside it. Read the terms Google shows you
in step 2; if they still say this, tell me before deploying, and Google-only places will go in the list with a link
out, not on the map.

**Do: Google** (signed in as jimbonesmail@gmail.com)
1. https://console.cloud.google.com › New project `eumaps`.
2. Billing › link a billing account (a card; required even for free use). Read the Maps Platform terms shown.
3. APIs & Services › Library › **Places API (New)** › Enable. Not the old "Places API". Nothing else.
4. APIs & Services › Credentials › Create credentials › API key. Edit it:
   - API restrictions › Restrict key › only Places API (New).
   - Application restrictions: None. The Worker has no fixed address to restrict to; the caps are the fence.
5. APIs & Services › Places API (New) › Quotas: Text Search requests per day **3000**; Place Details (Get Place)
   requests per day **430**.
6. Billing › Budgets & alerts › a budget of 1 in your currency, alerts at 50% and 100% to your email. (An alert only
   tells you; the Worker's caps are what stop spending.)
7. Copy the key straight into the Worker in the next part. Never into a file, a chat or eumaps' settings.

**Do: Cloudflare** (a free account at https://dash.cloudflare.com)
1. Workers & Pages › Create › Worker › name `eumaps-proxy` › Deploy › Edit code: replace everything with the contents
   of `eumaps/worker/src/index.js` › Deploy.
2. Storage & Databases › KV › Create a namespace `EUMAPS`. Then the Worker › Settings › Bindings › Add › KV namespace,
   variable name `EUMAPS`, namespace `EUMAPS`.
3. The Worker › Settings › Variables and Secrets:
   - Secret `GOOGLE_API_KEY`: the key from Google.
   - Secret `GROUP_KEY`: a long random string. Make one with `openssl rand -hex 24`, and note it in eusafe.
   - Plain-text variables: every one under `[vars]` in `eumaps/worker/wrangler.toml`, with the values there. Except
     `ALLOWED_ORIGINS`, which is `https://appassets.androidplatform.net,https://jimbonesgit.github.io`.
4. Copy the Worker's address (`https://eumaps-proxy.<you>.workers.dev`).

**Do: eumaps** on the phone › Settings › "Google, through a group proxy": the Worker's address and the group key.

**Worked if** Settings shows this month's use as zeros, and a search in a city you know offers the sort "Google rank"
and moves the counts.

## 14. eureferences in Word and Google Docs (30 minutes to try both on your own documents; the stores later)

eureferences' checker as an add-on beside a document in Word and in Google Docs, for people who do not use euoffice
(Jim, 2026-12-04; built 2026-12-19). The same panel as in euoffice: Check (findings, Go to, corrections accepted one
by one), Cite (your library searched, a citation at the cursor), Style. What each host allows and what it does not:
[EUREFERENCES.md](EUREFERENCES.md#the-add-ons-word-and-google-docs-2026-12-19). Try them on your own documents first
(14a to 14c); the stores (14d) only when you want them for everyone.

**Your library in either add-on** is a file you choose in the panel: from Zotero, File › Export Library… › CSL JSON
(or BibTeX, or RIS), or eureferences' own `~/.local/share/eureferences/library.json`. The panel keeps it in its own
browser storage; nothing of it is sent anywhere. An add-in on a web page cannot reach the Zotero on your computer, so
the export is the way in (export again when your Zotero has changed).

### 14a. Build both (2 minutes)

    cd ~/Documents/GitHub/measure
    eureferences/addins/build.sh

It ends with "built:" and three folders: `eureferences/addins/out/word-site` (the Word panel's pages),
`eureferences/addins/out/manifest.xml` (what you upload in Word, for the Pages address), `eureferences/addins/out/gdocs`
(the three Google Docs files).

### 14b. Word on the web: from this computer, or from GitHub Pages

Word loads an add-in's pages only from an https address. Either way below works; the first publishes nothing.

**From this computer** (nothing public; only while the script runs):
1. Start it, in a terminal of its own, and leave it running while you use the add-in:

       cd ~/Documents/GitHub/measure
       eureferences/addins/serve-local.sh

   The first time it makes its own certificate in `eureferences/addins/.local-cert/` (never in git). It ends its lines
   with "serving … at https://localhost:3000/". Ctrl+C stops it; nothing is left running.
2. Trust its certificate in your browser, once:
   - Chrome: Settings › Privacy and security › Security › Manage certificates › Authorities (on newer Chrome: Local
     certificates › Custom › Installed by you › Trusted certificates) › Import ›
     `~/Documents/GitHub/measure/eureferences/addins/.local-cert/eureferences-local-ca.crt` › tick "Trust this
     certificate for identifying websites" › OK.
   - Firefox: Settings › Privacy & Security › Certificates › View Certificates… › Authorities › Import… › the same
     file › tick "Trust this CA to identify websites" › OK.

   Check: https://localhost:3000/index.html opens with no warning. The certificate's key stays in that folder, which
   only your account can read; to undo, delete the authority "eureferences local authority" in the same place and
   delete the folder.
3. In Word on the web (https://www.office.com › Word › a document of yours, ideally a copy): Home › Add-ins › More
   Add-ins (or Advanced…) › My Add-ins › Upload My Add-in (top right; on some accounts under Manage My Add-ins) ›
   Browse › `~/Documents/GitHub/measure/eureferences/addins/out/manifest.xml` › Upload.

   serve-local.sh rewrote that manifest for https://localhost:3000/; after `build.sh` alone it points at Pages again,
   so start serve-local.sh before uploading.

**From GitHub Pages** (public: the panel's pages, never your documents or library; step 2 first):
1. Create the site, once (skip if `github.com/jimbonesgit/eureferences` exists):

          export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit; other folders keep their account
          gh repo create jimbonesgit/eureferences --public --description "eureferences for Word: the add-in's pages"

2. Publish. Paste this whole block:

       export GH_TOKEN=$(gh auth token -u jimbonesgit)   # this terminal acts as jimbonesgit; other folders keep their account
       cd ~/Documents/GitHub/measure
       eureferences/addins/build.sh https://jimbonesgit.github.io/eureferences/
       rm -rf /tmp/eureferences-site && cp -r eureferences/addins/out/word-site /tmp/eureferences-site
       touch /tmp/eureferences-site/.nojekyll
       cd /tmp/eureferences-site && git init -q -b gh-pages && git add -A && git -c user.name="Jim Bones" -c user.email="$(gh api user -q .id)+jimbonesgit@users.noreply.github.com" commit -q -m "publish $(date +%F)"
       git push --force https://github.com/jimbonesgit/eureferences.git gh-pages
       cd ~/Documents/GitHub/measure && rm -rf /tmp/eureferences-site

   (It force-pushes on purpose: the site holds only the newest build.)
3. Turn the site on, once:

       gh api -X POST repos/jimbonesgit/eureferences/pages -f 'source[branch]=gh-pages' -f 'source[path]=/'

   It takes a minute or two; then https://jimbonesgit.github.io/eureferences/index.html opens.
4. In Word on the web, as in point 3 above, upload `~/Documents/GitHub/measure/eureferences/addins/out/manifest.xml`
   (built for the Pages address by the block in 2).

**Worked if** Home shows a **References** button (or the add-in sits under Add-ins › My Add-ins); it opens the panel;
after "Choose a library file" and "Check the document" it lists the document's citations. An uploaded add-in stays
until the browser's site data is cleared; upload the manifest again then.

### 14c. Google Docs (10 minutes)

1. https://script.google.com › New project. Name it `eureferences` (top left).
2. Project Settings (⚙, left) › tick "Show "appsscript.json" manifest file in editor".
3. Editor (‹›, left). Open each file below in VS Code (`code ~/Documents/GitHub/measure/eureferences/addins/out/gdocs`),
   Ctrl+A, Ctrl+C, and paste over the file of the same name in the Apps Script editor:
   - `Code.gs` over `Code.gs`;
   - `appsscript.json` over `appsscript.json`;
   - `Sidebar.html`: first ＋ beside Files › HTML › name it `Sidebar` (no ending), then paste.

   Save (Ctrl+S).
4. Deploy › Test deployments › Select type ⚙ › Editor Add-on › Create new test: Version "Latest code", Config
   "Installed and enabled", Test document: a Google document of yours (a copy is safer) › Save test. Select the test ›
   Execute. The document opens.
5. In the document: Extensions › eureferences › Open eureferences. The first time Google asks you to allow it: it asks
   for "this document only" and "display in a sidebar", nothing else. Google says it has not verified the app (it is
   yours and unpublished): Advanced › Go to eureferences › Allow.

   Quicker, for one document only: in that document, Extensions › Apps Script, paste the three files as in 3, save,
   reload the document; the menu entry is then under Extensions › eureferences.

   With Google's `clasp` (only if you have it; nothing needs it): `cd eureferences/addins/out/gdocs && clasp create
   --type docs --title eureferences && clasp push`.

**Worked if** the sidebar opens, "Choose a library file" takes your export, and "Check the document" lists the
citations of the document.

### 14d. The stores (when you want them for everyone; Microsoft's and Google's reviews take days to weeks)

**Word** (a Microsoft account of yours; the one for step 4 will do)
1. https://partner.microsoft.com › Join › the free developer programme, as an individual, named Jim Bones.
2. The site from 14b on Pages (the store needs a public address), with a privacy page: the panel's `index.html`
   already says what is and is not sent; tell me if you want a separate privacy page and it is added.
3. Partner Center › Marketplace offers › New offer › Office add-in › upload
   `~/Documents/GitHub/measure/eureferences/addins/out/manifest.xml` (built for Pages) › support and privacy pages
   (`https://jimbonesgit.github.io/eureferences/index.html`) › Submit.

**Google Docs** (signed in as jimbonesmail@gmail.com)
1. https://console.cloud.google.com › the project made in step 3 (or New project `eureferences`).
2. APIs & Services › OAuth consent screen: External; app name `eureferences`; support email; the scopes
   `https://www.googleapis.com/auth/documents.currentonly` and `https://www.googleapis.com/auth/script.container.ui`
   only (the "this document only" scope avoids Google's security assessment).
3. The Apps Script project from 14c › Project Settings › Google Cloud Platform project › Change project › that
   project's number.
4. Deploy › New deployment › Add-on; then Google Workspace Marketplace SDK › App configuration (Editor add-on, Docs,
   the deployment's ID) and Store listing (privacy and terms pages: the Pages site's `index.html`), Publish.

**Worked if** "eureferences" can be found in Word's Add-ins store and in Google Workspace Marketplace.

## What stays private because it has a cap

Everything here that scales without limit is in the public source and builds. What draws on a free allowance that
counts users or uses stays out of them; each person gets their own, as you did, and the public source says how.

| What | Its cap | Where yours is | What the public gets |
|---|---|---|---|
| eumail's Google sign-in client | 100 Google accounts, ever, until Google verifies eumail | `eumail/android/oauth-clients.local.properties` (ignored) | the same eumail; it asks for an app password, or takes a sign-in code: yours from you, or one a person registers themselves (the transition, step 9) |
| Telegram's app key | none published, but Telegram forbids publishing it | `telegram.properties` (ignored) | builders register their own at my.telegram.org |
| The film catalogue key | 1,000 searches a month per key | typed into eutube on each device | each person gets their own free key; the app asks for it |
| Google Places for eumaps | Google's free monthly allowance | the Cloudflare Worker's secrets, and the group key | nothing: a group's own Worker, shared by its key |

Not capped, so in the public builds: eusync's Google Drive sign-in (the narrow `drive.file` permission has no user
limit), the maps and timetables, translation, Signal and WhatsApp linking. To decide: the maps site on GitHub Pages
has a soft limit of about 100 GB of downloads a month, which a public eumaps draws on.

## Where every key is

| Key | For | Where it goes | Kept by git? | State |
|---|---|---|---|---|
| eumail Google client ID | Gmail sign-in on the phone: the sign-in code you paste, and give to people (100-account cap) | `eumail/android/oauth-clients.local.properties` | no (ignored; no build reads it; the source check and the release refuse it) | in place, 19 December |
| eumail Microsoft client ID | Outlook sign-in on the phone | the same file | yes, public by nature | step 4, if wanted |
| Film catalogue key | eutube's Netflix and others | eutube's settings on each device | no | step 5 |
| Telegram `api_id`, `api_hash` | Telegram in eumessages | `telegram.properties` at the top of the repository, and eusafe | no (ignored; the source check refuses it) | step 6 |
| Google Places key | eumaps ratings | the Cloudflare Worker's secret only | no | step 13, optional |
| eumaps group key | phones reaching the Worker | the Worker's secret, eumaps' settings | no | step 13, optional |
| Release signing key | every phone app, yours and the public ones | `eumeter-upload.jks`, `keystore.properties` | no (ignored) | in place; backed up in `~/Dropbox/Other/eukeys`, the passwords in eusafe too: lose them and no app can ever be updated, on any phone |
| Debug key | the start of the key move (every app before 18 December) | `~/.android/debug.keystore` | no (outside the repository) | in place; in the backup at the top. `family-sign.sh` signs with it and the release key |
| euinstaller's list key | signing `eu-index.json` | `eu-index-key.pem` at the top of the repository | no (ignored) | made 2026-12-18; in the backup at the top. Lost, no euinstaller anywhere believes a new list until people install a new euinstaller by hand. Its public half, `scripts/release/eu-index-public.pem`, is in git and in every euinstaller |
| Google sign-in for eusync | Google Drive from the computer | `eusync-desktop/src/main/resources/drive-client.properties` | no (ignored) | in place; not checked lately that Google still accepts it |
| Google Picker | joining a shared room on Drive | `drive-picker.properties` | no (ignored) | in place, same |
| Microsoft Partner Center account | publishing eureferences' Word add-in | Microsoft's site only; nothing on this computer | no | step 14, not made |
| Google OAuth consent (Docs, this document only) | eureferences' Google Docs add-on | the Google Cloud project; nothing on this computer | no | step 14, not made |
| eureferences' local certificate | the Word add-in served from this computer (14b) | `eureferences/addins/.local-cert/` (made by `serve-local.sh`), its authority trusted in your browser | no (ignored) | made at the first `serve-local.sh`; to undo, remove "eureferences local authority" from the browser and delete the folder |
| Sydney, Stockholm timetables | downloading those two | `eumaps/bake/feeds/keys.env` (`TFNSW_KEY=…`, `TRAFIKLAB_STATIC_KEY=…`) | no (ignored) | not needed yet |

The ignored files are not in the public source and not in any backup git makes: a new computer needs them copied over
by hand. Needs no key at all: the maps, euweather, translation in eubrowser and eumail, eureferences, and Signal and
WhatsApp, which link from your phone.

What any person can switch on in the apps themselves (linking Signal and WhatsApp, pairing eusafe with eubrowser,
Zotero, Kindle, notification access) is in [the transition guide](TRANSITION.md#extras-you-can-switch-on). It is for
everyone moving to eusuite, not only for you.
