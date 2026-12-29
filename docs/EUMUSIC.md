# eumusic — plan

Status: **first version for the phone built 2026-12-16** (module `eumusic`),
asked for three times on 2026-11-22 and left as this plan until then. Core
tests pass; it has not yet been tried against Spotify, YouTube or any real
player (see "To test", all still open). Not built: the desktop.

What stands:

- **A tile per app that plays**, on eumeter's grid, full width until resized:
  what is on, its picture, where it stands, previous / play / next. A tap
  opens it large: moving along it, its queue where the app gives one, "Open
  Spotify". An app that goes away keeps its tile.
- **The gate**: starting one here pauses the others first. "One at a time" is
  a switch (gear and Settings). It acts only on a press made in eumusic or
  its widget.
- **Waking one that is closed**: play presses that app's own play button; if
  nothing sounds after a few seconds eumusic says so and offers to open it.
- **The widget** "Players": a layout for each size (`core/WidgetPlan.kt`;
  Jim, 2026-12-27: "just stretched smaller size version"). One cell: play or
  pause. Narrow and tall: a button per player. Then a line per player, and
  once each has one, the first is a card with its picture, title and buttons
  in all the height left. The buttons keep one size. A real app widget, so
  eumeter's home takes it as a tile.
- **Access**: no permission and no internet. Notification access is asked on
  its first page, with why; every kind of notification is filtered out in
  the manifest. Nothing played is written down, only which apps have a tile.
- **Mark**: U1 stands in. The candidates are `docs/marks/eumusic-candidates.png`.

The terms research behind this is in
`docs/research/reports/eumusic Spotify YouTube terms.md`.

## What it is (Jim, 2026-11-22)

> "the best case is widgets controlling and on screen multicontrol. so cant
> like form a multiqueue, but can have the spotify widget and a youtube player,
> which you can pause one play the other, make a queue in both apps separarely
> that then is ready there to play back and forth. just a centralized
> controller and gate rather than the engine. the thalamus of the media
> experiences."

So eumusic is **one place to see and control everything that plays, and the
gate between them**. It is not an audio engine for the services and it does not
merge their catalogues or queues.

- **A tile per player.** Whatever is playing or ready on the device shows as a
  tile: what it is, where it stands, play/pause, previous/next, seek. Spotify's
  app, YouTube's, YouTube Music's, a podcast app, a browser tab, eubrowser,
  euview: all the same kind of tile, because they all come from the system's
  own media controls.
- **The gate.** Starting one pauses the others (the default; a switch for
  people who want two at once). "Back and forth" is one tap: pause this, resume
  that, each exactly where its own app left it.
- **Queues stay where they are.** Each service's queue is made in that
  service's own app and is simply ready there. eumusic never builds a queue
  across services and never hands off automatically from one service to
  another.
- **The family shape.** eumusic has its own grid of these tiles, a suggested
  arrangement that can be changed (`docs/GRID_PRINCIPLE.md`), and any tile can
  be put on eumeter's home only if the person asks ("Put on home"), as
  eumessages and eutime do.

## Why this shape (the terms, briefly)

- Neither Spotify nor YouTube lets another app play their audio in its own
  engine, and Spotify's developer policy forbids integrating Spotify with
  another service's content and any segue or overlap with other audio. A
  merged queue is therefore out; a controller that keeps them apart is the
  honest design.
- Reading and controlling whatever plays **through the system** (Android: a
  media session per app, seen with notification access; Linux: MPRIS) uses no
  service's API and needs no registration with them. YouTube's API terms do not
  reach it. Spotify's are not explicit; nothing found shows an app being
  challenged for it.
- So eumusic **does not register as a Spotify developer app and does not use
  YouTube's API** in this plan. It shows no service's logo as its own; a tile
  is named by the app the system reports.
- The gate only ever pauses and resumes at the person's tap. It never skips,
  mutes or otherwise acts on adverts.

## Rules it inherits from the family

- Notification access on the phone is the one permission it needs, asked for
  plainly at the moment it is needed; nothing else. (New permission in a new
  app: Jim's sign-off when the app is set up.)
- No internet needed for any of this.
- Nothing about what was played is kept unless the person turns that on
  (then: raw rows, one per play, into eumeter through the seam, as the family
  does: "data, not summaries").
- Its mark is chosen by Jim from a candidate sheet beside the family.

## To test on the phone before designing further

No document could answer these; the design above depends on them.

1. Which commands Spotify, YouTube and YouTube Music actually obey from another
   app's controller (play, pause, next, previous, seek).
2. Whether a paused app's session stays available to resume after minutes or
   hours, or disappears until the app is opened again.
3. What each app publishes: title, artist, artwork, position, and its queue
   (most publish no queue; then the tile shows only what is current).
4. On a sideloaded build, the extra "Allow restricted settings" step Android
   wants before notification access can be given.
5. On the desktop: what the Spotify client and a browser tab expose over MPRIS
   (a browser shows one player for the whole browser, not one per tab).

## Settled (Jim, 2026-11-22)

- **Your own files**: eumusic need not play them itself. euview is the better
  place for playing a file; eumusic controls euview like any other player (so
  euview must publish a proper media session: play/pause/seek, title, position).
- **YouTube**: controlling YouTube's own app is enough, as long as it can be
  seen in eumusic (what is playing, its controls). Only if that turns out not
  to be possible on the phone would YouTube's API and embedded player be
  considered.
- **Phone first.**

## Round of 2026-12-20 (Jim: "I didn't say just player")

- **The app's own buttons**: what a playing app offers through Android's media controls beyond play and skip (shuffle,
  repeat, like) stands on its tile.
- **Its own widget** on its tile, when the app has one (Android asks once before eumusic may host it).
- **Playlists kept by their link** (`core/Kept.kt`): share a playlist or album from Spotify or eutube to eumusic, or paste
  its link; it is a button that opens and plays it in its own app.
- **What it cannot do, and why**: list a person's Spotify playlists by itself. Spotify gives that only to an app with a
  developer key and an account signed in over the internet; eumusic has no internet. The links are the way round it.
- Tests pass and its pages were seen on the emulator. **Not tried with Spotify.**
