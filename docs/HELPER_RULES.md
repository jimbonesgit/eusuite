# Rules for every helper in the 2026-11-23 round

Repo: /home/jim/Documents/GitHub/measure (the "eu family" of apps). Read the root CLAUDE.md first, and the CLAUDE.md of any folder that has one before touching it. The full list of Jim's points, with ids, is docs/ROUND_2026-11-23.md (read it; do NOT edit it — report back instead). docs/FAMILY_UI.md is the family look; docs/GRID_PRINCIPLE.md the grid principle.

## Safety (each of these has gone wrong before)
- BUILDS: only through `scripts/gb <tasks> --no-configuration-cache` (it takes a machine-wide lock; it will wait its turn, possibly many minutes: that is expected, be patient, never bypass). Never `./gradlew`, never two builds at once, never a build in the background beside another. A heavy non-Gradle build goes through `scripts/eu-run --heavy <label> -- <cmd>`. Compile only the modules you changed; run only the tests of those modules.
- **LEAVE NOTHING RUNNING** (root CLAUDE.md, Jim 2026-12-15): anything that stays or grows (browser, emulator, server, soffice, Xvfb) only through `scripts/eu-run <label> -- <cmd>`; never nohup, disown, a bare `&` or setsid. Before reporting run `scripts/eu-left`, end what you started, and make its answer the last line of your report.
- About ten other helpers are editing this same working tree right now. Stay inside your area (given in your task). Change existing files with targeted edits only, never rewrite a whole existing file. Never run git stash / checkout / restore / reset / clean / add / commit. If a build fails in a file outside your area, another helper is probably mid-edit: wait a few minutes and retry, do not "fix" their file.
- Never read the person's record (~/eumeter or any app's data folders under ~/.local/share, ~/.config). Never use adb, never install or launch/relaunch apps.
- TESTS never see the real home either, and the build sees to it (docs/TESTS.md, 2026-12-22): every Gradle test runs with a home, XDG folders and socket folder of its own and no display or session bus, and a guard test in every module fails the run otherwise. A test needing a real-world file gets a made-up one as a test resource; a script test points HOME and the XDG folders at a `mktemp` folder before it starts anything. One module's tests per `scripts/gb` call.
- Never make automated requests to public services from this machine (Overpass, Nominatim, OSM/any tile hosts, Open-Meteo, Photon…). Code may call them at runtime; you may not probe them. Reading documentation pages on the web is fine.
- Upstream-based apps (eubrowser, eumail, euoffice): upstream source lives outside the repo and is never hand-edited; work through the layer as their CLAUDE.md says. Do not start a full upstream build (hours) — make the layer change, run whatever cheap checks the layer has (apply.py dry runs, its tests), and say plainly that it is unbuilt.

## How Jim wants things made
- Do what the point asks; do not invent features, limits or extra chrome. Where the choice is really his, take the conservative default and list the question.
- App names lowercase. UI says "tile" (code keeps "panel"). Family accent is amber; buttons tonal by default. Anything that can grow must scroll. Never order navigation alphabetically. All shown text copyable. One shared component per control: reuse eu-look / ui-core / eu-common / eu-desk before writing another copy.
- A screen starts as the familiar suggested arrangement; long hold makes it a customisable grid; "back to the suggested arrangement" always offered.
- Prefer new tabs to new windows, always.
- UI words and comments: plain, short, no jargon.

## Your final report (it is all I will see)
For each point id: state = built (compiles + tests pass) / partly / not done, in one or two lines what changed and which files; the exact build/test commands you ran and their result (say so plainly if something was not compiled or a test fails); questions that need Jim. No padding.
