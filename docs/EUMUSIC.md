# eumusic — plan

Status: **decided in outline, nothing built** (2026-11-22). No module, no mark
yet. The terms research behind this is in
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

## Open

- **Your own files**: does eumusic also play local music itself (a real player
  with its own queue, which the terms allow freely), or is it purely the
  controller, with files left to whatever player the person uses?
- **A visible YouTube player inside eumusic** (YouTube's embedded player, on
  screen, video showing) is permitted, but means using YouTube's API terms
  (attribution, privacy policy, no background play). Wanted, or is controlling
  YouTube's own app enough?
- Desktop and phone together, or phone first?
