# Things only you can do

Everything that's waiting on you, in one place, in the order I'd do it.
Each step says what to run or tap, and what you should see.
Tick things off here (or tell me) and I'll keep this list up to date.

Last updated 2026-11-20.

---

## 1. Picks and decisions (a minute each)

| What | Where to look | What I need |
|---|---|---|
| **eumail's mark** | `eumail/art/` (candidate sheet, M1–M8, beside the family) | the one you like |
| **euview: Zotero** | `docs/EUVIEW.md`, "Decisions" | whether euview may use the network for Zotero sync (it has no internet now) |
| **Home notes on disk** | the next round report | yes or no, if moving them out of `cabinets/` on disk needs your sign-off |

---

## 2. Publish the eumaps maps and timetables (about 15 minutes once, then 2 minutes per refresh)

The app already looks for its maps and timetables at
`https://the private account.github.io/eumaps-layer/`. Until this is published, nobody's
phone finds a city to download (yours included). Everything is already
baked on this computer:
- the food layer in `eumaps/bake/out/food` (148 MB);
- Leipzig and Paris timetables in `eumaps/bake/timetables/transit` (3 MB).

**Once:** create the site (skip this if `github.com/the private account/eumaps-layer` already exists):

    gh repo create the private account/eumaps-layer --public --description "eumaps food layer and timetables (OpenStreetMap, ODbL; GTFS)"

**Each time you publish.** Paste this whole block from the `eumaps/` folder:

    cd ~/Documents/GitHub/measure/eumaps
    rm -rf /tmp/eumaps-layer && mkdir /tmp/eumaps-layer
    cp -r bake/out/food /tmp/eumaps-layer/food
    cp -r bake/timetables/transit /tmp/eumaps-layer/transit
    touch /tmp/eumaps-layer/.nojekyll
    printf 'OpenStreetMap food places for eumaps.\n\n(c) OpenStreetMap contributors, Open Database Licence (ODbL).\n\nPublic-transport timetables for eumaps, baked from the operators'"'"' GTFS feeds; licences per city in transit/catalogue.json.\n' > /tmp/eumaps-layer/README.md
    cd /tmp/eumaps-layer && git init -q -b gh-pages && git add -A && git commit -q -m "publish $(date +%F)"
    git push --force https://github.com/the private account/eumaps-layer.git gh-pages

**Once, after the first push:** turn the site on. On github.com, open the
repository, then Settings › Pages › Source "Deploy from a branch" ›
`gh-pages`, folder `/`, then Save. It takes a minute or two to go live.

**Check it** by opening these in a browser. Both should show text, not "404":
- https://the private account.github.io/eumaps-layer/transit/catalogue.json
- https://the private account.github.io/eumaps-layer/food/index.json

**Keeping timetables fresh.** Paris's feed only covers about four weeks, and
Leipzig's covers a year. When a city runs out, its row in eumaps says
"Ends …". Then:
1. Download that city's new GTFS zip from the operator into
   `eumaps/data/gtfs-src/<city>/`.
2. Re-bake it:

       bake/.venv/bin/python bake/bake_transit.py data/gtfs-src/<city>/<file>.zip --id <city> --name "<Name · Operator>" --days 60

3. Run the publish block again.

I'm not allowed to download feeds from this computer myself, so I can't do this step for you.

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
