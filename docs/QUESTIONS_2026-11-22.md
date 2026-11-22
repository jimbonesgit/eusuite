# Questions for Jim — 2026-11-22

The open questions from today's round, in one place. Answer by number; "yes/no"
or a few words is enough. Each says what happens if left as it is. New
questions from work still running are added at the end.

## euweather

1. **"Today: high · low · rain" line above the graph.** It was not in the old
   layout; kept as one quiet line. Keep or remove? (Left as is: stays.)

stay is fine as long as simple minimal unobstrusive.

2. **Radar pill beside the sentence** (adds no height). Keep or remove?

keep for now i guess

3. **Scrubbing the graph on the phone**: hold, then drag (so a plain swipe
   turns the page), or plain drag scrubs as before (then swipes over the graph
   scrub instead of paging)?

   as before was fine

4. **Wordings** "Likely range", "Notify me", "Nearby" were kept; only "Best
   match" was put back. Keep the new words, or all the old ones ("How sure",
   "Tell me", "Around here")?

more descriptive wordings are certainly better yes.

## eumaps

5. **Geography zoomed out**, once you have looked at it on the phone: fine as
   it is; or brighten the base map's country/city/water labels ourselves; or
   use a style with terrain at the wide zooms (a few more requests to the same
   tile host); or a different tile source?

what do you recommend? showing real geopgrahy is awesome, having more layers in general is a future feature request for eumaps we get a lot. so could be the time to develop the layers alerady.

6. **City zoom**: density shown as small points (as built), or count badges
   ("23 places")?

small points is better

7. **Your saved stars**: visible at every zoom, smaller and quieter far out (as
   built), or hidden below some zoom?

   quiter and smaller far out is good.

## euoffice

8. **"Hamburger top right"** in the editor: was the problem the glyph (now
   drawn as three dots, still top right, where every family app's menu is) or
   the position (it can move to sit right after the back button)?

location certainly, style can also be more consistent in places where icons might as well be shared.

9. **The start screen's gear** (replacing the hamburger and side drawer) costs
   about 12 changed lines of Collabora's Java, the edge of the "few lines"
   rule. Keep it?

which few lines rule? i think small changes like this are fine.

10. **Further consistency, each optional**: (a) start-screen bar flat on the
    page ground like the family's (small); (b) editor close button as the
    family's back arrow (small); (c) the document's name in the phone editor's
    top bar (medium: a change in Collabora's TypeScript). Which, if any?

     a and b are easy and worth, c not so important, more aesthetics things could be improved for consistency was intent.

## euview

11. **One-finger drag across a video to seek**: add it? (It never existed; the
    jumping was the double-tap skip, now fixed. Left as is: seek by the bar,
    ±10 s, double tap on a side.)

    i asked about zooming. one finger drag seems worth too, but two finger zoom should be important. euview really is incredibly light on the useful features that are supposed to be thre. the eu concept means the best of all right, all the handiness thigns you might expect or appreciate in one place.

## Routines and hiding the clock

12. **A room calling a routine**: that routine's Record steps write to the
    general record, at a moment the room's session set. Acceptable, or may a
    room only call routines that record nothing?

    acceptable.

13. **Conditions (and/or/not) and several triggers per routine**: build as
    designed in `docs/ROUTINES.md` §11? The catch: a device still on an older
    build ignores the condition and runs the routine anyway.

devices with old builds dont have routines, nows the time to have conditions made right before it goes out to more users.

14. **Hide the status bar over eumeter's home** while the clock is hidden? No
    permission needed, but the last change of that kind caused the September
    freeze, so it would need your test on the phone.

    status bar we still want like battery and signal i think as info, so with no notifs and no time nothing else on the status bar needs to go.

15. **Lock screen and other apps**: may euhome be given "display over other
    apps" or accessibility access so the clock can be covered there too? (The
    real clock would still flash first on the lock screen. Left as is: nothing
    of the kind is added, and the clock is hidden only on our own surfaces.)

    euhome can get that permission for that yes, just ask users when it would be of use and make clear what for letting other things that dont need it work without it.

## eutime

16. **The "Stopwatch" metrics eutime forced into your record**: approve a
    one-time cleanup that lists duration metrics named "Stopwatch" /
    "Stopwatch (N)" made on or after 2026-11-21, with their entry counts, and
    deletes only the ones you confirm? It means reading that part of your
    record, and deleting one removes every run recorded in it, for good.
    (Left as is: nothing is touched; you can delete them yourself in eumeter:
    Manage metrics › Archive › Delete permanently.)

i can do it.

17. **eumeter's own running-timer notification**: add a Discard button? It
    means editing the timer engine, left alone so far because of the ring path.

    a discard button for timers and stopwatches running is useful yes.

18. **Editing older runs in eutime**: should eutime read a linked metric's
    entries from eumeter (a new read through the seam), or should "Keep every
    run here" default to on?

default should be linking to eumeter. eutime can read eumeter.

19. **eumeter's capture dialog** still offers "A new duration metric
    'Stopwatch'" as a line to pick; no family app uses it any more. Remove it?

yes

20. **Quick timers** ("Start once") still make a timer metric named "Quick
    timer" in eumeter so that its engine rings them. Keep, or is that the same
    offence as the forced Stopwatch metric?

it sounds like the same offence to me. 

21. **Timer tiles**: should they also get a "log runs into…" link to a metric,
    as stopwatches have?

of course. thats the whole d*** point here. ugh. 

## eumusic

22. **ANSWERED (2026-11-22)**: a centralised controller and gate, not an
    engine and not a merged queue ("the thalamus of the media experiences").
    Plan: `docs/EUMUSIC.md`. Three smaller points are open there: does it also
    play your own files itself; is a visible YouTube player inside it wanted,
    or is controlling YouTube's own app enough; phone first or both.

## eumessages (mail now off by default)

23. **Desktop**: mail-program notifications were always listed before (there
    was no switch), so the code cannot tell a deliberate set-up from the old
    default; it now defaults off, and mail already listed is hidden (kept, not
    deleted) until "Show mail here by itself" is turned on. Right, or should a
    desktop that already holds mail conversations keep it on, as the phone does?

turn it off. phone also should have a way to say unlink email quickly easily, to undo for users who might now want to switch over to eumail and not keep them linked.

24. **Both switches on**: the same mail is shown once (eumail's row wins). The
    match is narrow on purpose; the cost is that a mail fetched more than 2
    hours late, whose notification lacks the subject, can show twice. Looser?

dont understand the q, 2 hours late and duplicates sounds unideal but not sure of whole question.

25. **Phone widget** still says "unread in Messages" when mail is off. Plain
    "unread conversations" then?

    sure.

## eutime and eumeter's home

26. **Alarms and reminders made in eutime** still get a tile on eumeter's home
    at once (you said "timers and stopwatches", so they were left). Should
    they also wait for "Put on home"?

    also wait for put on home when new. 

27. **When eumeter is not the phone's home app**, "Put on home" goes to the
    other launcher as a shortcut (as for eumessages); the timer then reaches
    eumeter's grid only through eumeter's own "No tile here › Put here".
    Acceptable, or should eutime keep a direct way onto eumeter's grid?

eu apps should always get a direct route to grid. if eumeter isnt home app, there should be add to eumeter as well as add to home.

28. **Tiles already forced onto your home**: only "Quick timer" tiles can be
    told apart from ones you placed. Remove those in a one-time cleanup (the
    tile only; nothing is deleted), or leave them for you to remove by hand?

    i remove by hand.

## eubrowser's new tab

29. **Desktop**: our arrangeable new tab is built behind a switch that ships
    OFF, because it has no stories and no weather (Mozilla network services)
    and shortcuts cannot yet be pinned/edited/dismissed from it. Once shortcut
    editing is wired, should it become the default, or stay a switch?

    i do not want the mozilla weather and stories s*** absolutely not, im talking home made eusuite style grid with familiar bookmarks. im not talking firefox baseline as starting point, im talking about what shows when that is off which is either frequent sites or pinned sites if pinned. thats what can easily become custom eu grid.

30. **Phone** (Firefox's home is its own native code): (a) long hold gives a
    list to drag the existing sections into order and switch them on/off:
    about 40 changed lines of Firefox's code plus about 200 of ours, redone
    when Mozilla reshapes that screen; (b) a real free grid: replaces
    Firefox's home screen, redone at every release, against the layer rule;
    (c) leave the phone's new tab as Firefox's. Recommended: (c) now, (a) if
    you want the phone to follow the principle.

some balance is possible. a simple eusuite style grid would be a great thing to have here. 

31. **Resizing our shortcuts tile** writes Firefox's own "rows of shortcuts"
    setting (so Firefox's page agrees). Right, or keep ours separate?

    not sure what you mean but above ma y have answered it. 

## The grid principle (euweather first; survey in `docs/GRID_PRINCIPLE.md`)

32. **The shared grid has fixed-height rows**; euweather's parts are as tall as
    their content. So arranging uses the family's shared grid code, but
    DRAWING the page is euweather's own small layout (a departure from "one
    grid everywhere"). May the shared grid get an opt-in "content rows" mode
    (about 30 lines, off by default, eumeter's home untouched) so it draws
    euweather's page too?

    i didnt follow but seems fine yeah.

33. **Arranging shows a plan of named tiles**, not the live graph and figures.
    Acceptable, or should arranging show the live faces (a larger change to
    the shared grid's edit code)?

    yes, live faces would be too heavy, just showing what it is/will be.

34. **One arrangement for all places** (as built), or one per place?

ideally uses choose if same for all places or per place. in theory could even have two pages of same city with differente elements if one really wants.

35. **Entering arranging**: gear › Arrange, or a hold on the empty space under
    the last tile. Never from inside a tile, because a hold in the graph
    scrubs and a hold on words selects them. Enough?

sure try it this way to start.

36. **Which app next?** Suggested order: live with euweather first; then
    eutime's Clock tab; eumeter's metric data page (where would its
    arrangement be kept: in the record, or per device?); euweather's Climate
    and model screens; euview's start screen.

sure.

# Second round (evening of 2026-11-22)

Questions from the work done on your answers above. Already answered in chat
and acted on: eubrowser's three (own-size site tiles: yes; phone "remove"
hides: yes; search shortcuts kept), routines' four (Run now overrides Only if;
any number of routines per room event; "today" follows eumeter's day; has-run-
today my judgement), hide-clock's first four (icons covered too; plain patch
fine; hidden in all family apps).

## euoffice

37. **The editor's menu was not moved.** You said the location was the
    problem, but every family app puts its one menu last at the top right, so
    the bar was rearranged around it instead (way out, undo, redo at the
    start; tools and the three dots at the end). Which did you mean: (1) this;
    (2) the menu button right after the back arrow; (3) where the menu OPENS
    (it opens as a sheet from the bottom, far from its button; making it drop
    down under the button means changing Collabora's code)?

## euview

38. **A file now starts playing as it opens** (it used to open paused); a
    switch in Settings, on by default. Keep on?
39. **Subtitle files beside a video show by default.** Keep, or start off?
40. **Opening from eufiles gives euview only the one file**, so no
    next/previous, folder swipe or subtitle pickup from there. May eufiles
    hand euview the folder's list of files?

## eumaps layers

41. **Geography restyling below city zoom** is on by default. Right, or a
    switch?
42. **"Standard"** as the name of that base map? And there are three doors to
    the base-map choice (Layers, the gear menu, Settings): keep all three?
43. **Real terrain** needs a second provider (the current one has no elevation
    data). Wanted? (Candidates noted in eumaps' DECISIONS; terms unread.)
44. **"Relief far out"**: an off-by-default option that makes a few extra
    requests to the same host. Acceptable?
45. **Which overlays next?** Buildings were left out; bus, cycle and hiking
    routes and contours are not in this map data at all.
46. **Languages** for the Layers sheet: it is in English, German, French and
    Japanese; 22 others show English.

## eumessages

47. **No-duplicates rule** uses no clock now: a mail notification row is
    hidden whenever eumail lists a thread from the same sender. Cost: mail to
    an account eumail does not hold, from someone who also writes to one it
    does, can be hidden (not deleted). Acceptable, or a time limit again
    (which brings back occasional duplicates)?
48. **Desktop**: also show the one-time "Mail is still shown here" line with
    "Stop showing mail here"?

## eutime

49. **A linked timer that runs to its end records itself** when turned off
    (as eumeter's own linked timers always have). Or should it only offer
    "Record last"?
50. **eutime can read and edit runs of any duration or number metric** opened
    from it (eumeter cannot tell which ones are linked). Tighten to linked
    metrics only?
51. **eumeter's own timer link picker** lists only duration metrics. List
    number metrics too?

## euweather

52. **Weather "today" and the 4:00 day**: the sentence's "tomorrow" follows
    it now. The day rows and "Today: high · low · rain" are the provider's
    midnight-to-midnight figures. (a) leave; (b) compute each day from hourly
    data over 04:00–04:00 and say so (needs yesterday's hours; between
    midnight and 04:00 the first row is no longer the calendar date);
    (c) only relabel (misstates the figures; advised against).
53. **Per-place arrangements are per device**, not carried by eusync. Right?
54. The reset under "Only <place>" reads "Start again from the arrangement
    for every place". Keep, reword, or remove?

## Hiding the clock

55. **"Show the clock"** in the other family apps is on the slim strip (tap
    "Clock hidden"). Enough, or also in each app's gear?
56. **eumaps** does not follow yet (its map is a web page; needs a bridge).
    Build it? And keep opening hours while hiding arrival times?
57. **Home-screen widgets** redraw on their own schedule, so a time can linger
    after hiding. Force a redraw the moment the clock is hidden or shown?
58. **Routines, "Days of the week" in a condition** is the weekday on the
    clock (so it agrees with a time trigger's own days), not the 4:00 day.
    Right?

## Phone test for hiding the clock (the freeze risk comes first)

1. **eumeter.** Run a routine with "Hide the clock" for 5 minutes. Expect:
   Android's bar slides away; a slim bar shows "Clock hidden" at the left and
   signal/battery at the right; nothing below jumps. Then enter and leave a
   room, open Settings and the files screen, rotate. FAILURE: any freeze or
   stall (especially on leaving a room), a double gap under the bar, content
   under the camera, or the bar not returning after "Show the clock".
2. **Other family apps.** With the clock hidden open eutime, eumessages,
   euweather, eufiles, euview, eusafe, eusync and euhome. Expect the same slim
   bar and no clock time anywhere; dates and durations still there. FAILURE:
   any readable time of day, a broken top of the screen, a bar over
   full-screen video in euview.
3. **Way back.** In any of them tap "Clock hidden" › "Show the clock": times
   return there at once and in eumeter within a moment.
4. **End on time.** Let a step run out with eumeter swiped away, then open
   eutime: times are back.
5. **Other apps.** Turn on "…and in other apps (euhome)" (euhome explains,
   then Android's switch for "euhome · Hide the clock"). Open a non-family app
   with a few notifications pending. Expect one patch over the clock and the
   notification icons; signal, Wi-Fi and battery fully visible; touches pass
   through. FAILURE: a status icon covered, the patch across the whole bar, a
   readable clock, the patch lingering over full-screen video. Read what
   euhome's page says it found; if it says "by hand", try the side buttons.
6. **Shade and lock.** Pull the shade; lock and wake. Note what is and is not
   covered (the lock-screen part is the least certain).
7. **Desktop.** With eumeter desktop hiding the clock, open eutime or
   eumessages on the desktop: "Clock hidden · Show the clock" above the
   content and no times. Quit eumeter desktop: times return within seconds.
8. **Speed.** With euhome's access on and no hide active, other apps should
   feel no slower.

Older open points are in `docs/USABILITY_2026-11-21.md` ("Waiting on Jim").
