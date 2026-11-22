# Questions for Jim — 2026-11-22

The open questions from today's round, in one place. Answer by number; "yes/no"
or a few words is enough. Each says what happens if left as it is. New
questions from work still running are added at the end.

## euweather

1. **"Today: high · low · rain" line above the graph.** It was not in the old
   layout; kept as one quiet line. Keep or remove? (Left as is: stays.)
2. **Radar pill beside the sentence** (adds no height). Keep or remove?
3. **Scrubbing the graph on the phone**: hold, then drag (so a plain swipe
   turns the page), or plain drag scrubs as before (then swipes over the graph
   scrub instead of paging)?
4. **Wordings** "Likely range", "Notify me", "Nearby" were kept; only "Best
   match" was put back. Keep the new words, or all the old ones ("How sure",
   "Tell me", "Around here")?

## eumaps

5. **Geography zoomed out**, once you have looked at it on the phone: fine as
   it is; or brighten the base map's country/city/water labels ourselves; or
   use a style with terrain at the wide zooms (a few more requests to the same
   tile host); or a different tile source?
6. **City zoom**: density shown as small points (as built), or count badges
   ("23 places")?
7. **Your saved stars**: visible at every zoom, smaller and quieter far out (as
   built), or hidden below some zoom?

## euoffice

8. **"Hamburger top right"** in the editor: was the problem the glyph (now
   drawn as three dots, still top right, where every family app's menu is) or
   the position (it can move to sit right after the back button)?
9. **The start screen's gear** (replacing the hamburger and side drawer) costs
   about 12 changed lines of Collabora's Java, the edge of the "few lines"
   rule. Keep it?
10. **Further consistency, each optional**: (a) start-screen bar flat on the
    page ground like the family's (small); (b) editor close button as the
    family's back arrow (small); (c) the document's name in the phone editor's
    top bar (medium: a change in Collabora's TypeScript). Which, if any?

## euview

11. **One-finger drag across a video to seek**: add it? (It never existed; the
    jumping was the double-tap skip, now fixed. Left as is: seek by the bar,
    ±10 s, double tap on a side.)

## Routines and hiding the clock

12. **A room calling a routine**: that routine's Record steps write to the
    general record, at a moment the room's session set. Acceptable, or may a
    room only call routines that record nothing?
13. **Conditions (and/or/not) and several triggers per routine**: build as
    designed in `docs/ROUTINES.md` §11? The catch: a device still on an older
    build ignores the condition and runs the routine anyway.
14. **Hide the status bar over eumeter's home** while the clock is hidden? No
    permission needed, but the last change of that kind caused the September
    freeze, so it would need your test on the phone.
15. **Lock screen and other apps**: may euhome be given "display over other
    apps" or accessibility access so the clock can be covered there too? (The
    real clock would still flash first on the lock screen. Left as is: nothing
    of the kind is added, and the clock is hidden only on our own surfaces.)

## eutime

16. **The "Stopwatch" metrics eutime forced into your record**: approve a
    one-time cleanup that lists duration metrics named "Stopwatch" /
    "Stopwatch (N)" made on or after 2026-11-21, with their entry counts, and
    deletes only the ones you confirm? It means reading that part of your
    record, and deleting one removes every run recorded in it, for good.
    (Left as is: nothing is touched; you can delete them yourself in eumeter:
    Manage metrics › Archive › Delete permanently.)
17. **eumeter's own running-timer notification**: add a Discard button? It
    means editing the timer engine, left alone so far because of the ring path.
18. **Editing older runs in eutime**: should eutime read a linked metric's
    entries from eumeter (a new read through the seam), or should "Keep every
    run here" default to on?
19. **eumeter's capture dialog** still offers "A new duration metric
    'Stopwatch'" as a line to pick; no family app uses it any more. Remove it?
20. **Quick timers** ("Start once") still make a timer metric named "Quick
    timer" in eumeter so that its engine rings them. Keep, or is that the same
    offence as the forced Stopwatch metric?
21. **Timer tiles**: should they also get a "log runs into…" link to a metric,
    as stopwatches have?

## eumusic

22. **Plan eumusic** as: a proper player for your own files, plus one queue and
    one set of controls that drives Spotify and whatever else is playing
    through Android's media controls (not one audio engine mixing services,
    which their terms do not allow)? I would check their current terms first.

## eumessages (mail now off by default)

23. **Desktop**: mail-program notifications were always listed before (there
    was no switch), so the code cannot tell a deliberate set-up from the old
    default; it now defaults off, and mail already listed is hidden (kept, not
    deleted) until "Show mail here by itself" is turned on. Right, or should a
    desktop that already holds mail conversations keep it on, as the phone does?
24. **Both switches on**: the same mail is shown once (eumail's row wins). The
    match is narrow on purpose; the cost is that a mail fetched more than 2
    hours late, whose notification lacks the subject, can show twice. Looser?
25. **Phone widget** still says "unread in Messages" when mail is off. Plain
    "unread conversations" then?

## eutime and eumeter's home

26. **Alarms and reminders made in eutime** still get a tile on eumeter's home
    at once (you said "timers and stopwatches", so they were left). Should
    they also wait for "Put on home"?
27. **When eumeter is not the phone's home app**, "Put on home" goes to the
    other launcher as a shortcut (as for eumessages); the timer then reaches
    eumeter's grid only through eumeter's own "No tile here › Put here".
    Acceptable, or should eutime keep a direct way onto eumeter's grid?
28. **Tiles already forced onto your home**: only "Quick timer" tiles can be
    told apart from ones you placed. Remove those in a one-time cleanup (the
    tile only; nothing is deleted), or leave them for you to remove by hand?

## eubrowser's new tab

29. **Desktop**: our arrangeable new tab is built behind a switch that ships
    OFF, because it has no stories and no weather (Mozilla network services)
    and shortcuts cannot yet be pinned/edited/dismissed from it. Once shortcut
    editing is wired, should it become the default, or stay a switch?
30. **Phone** (Firefox's home is its own native code): (a) long hold gives a
    list to drag the existing sections into order and switch them on/off:
    about 40 changed lines of Firefox's code plus about 200 of ours, redone
    when Mozilla reshapes that screen; (b) a real free grid: replaces
    Firefox's home screen, redone at every release, against the layer rule;
    (c) leave the phone's new tab as Firefox's. Recommended: (c) now, (a) if
    you want the phone to follow the principle.
31. **Resizing our shortcuts tile** writes Firefox's own "rows of shortcuts"
    setting (so Firefox's page agrees). Right, or keep ours separate?

## The grid principle (euweather first; survey in `docs/GRID_PRINCIPLE.md`)

32. **The shared grid has fixed-height rows**; euweather's parts are as tall as
    their content. So arranging uses the family's shared grid code, but
    DRAWING the page is euweather's own small layout (a departure from "one
    grid everywhere"). May the shared grid get an opt-in "content rows" mode
    (about 30 lines, off by default, eumeter's home untouched) so it draws
    euweather's page too?
33. **Arranging shows a plan of named tiles**, not the live graph and figures.
    Acceptable, or should arranging show the live faces (a larger change to
    the shared grid's edit code)?
34. **One arrangement for all places** (as built), or one per place?
35. **Entering arranging**: gear › Arrange, or a hold on the empty space under
    the last tile. Never from inside a tile, because a hold in the graph
    scrubs and a hold on words selects them. Enough?
36. **Which app next?** Suggested order: live with euweather first; then
    eutime's Clock tab; eumeter's metric data page (where would its
    arrangement be kept: in the record, or per device?); euweather's Climate
    and model screens; euview's start screen.

Older open points are in `docs/USABILITY_2026-11-21.md` ("Waiting on Jim").
