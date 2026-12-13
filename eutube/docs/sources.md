# eutube: past YouTube, the person's own sources

Jim, 2026-12-04: "could even consider broadening past youtube to any sites
users might want to custom-put-in. not endorsing or prohibiting any use just
opening up its possibility space."

So: **a source is an address the person puts in.** eutube lists none, suggests
none, blocks none and says nothing about what an address is. What it can do
with an address depends only on what the address answers with.

Stage 1 is built (below); compiled and rule-tested, **never run**.

## 1. The model

A **Source** is `name`, `address`, `kind` (`core/Sources.kt`).

- The person **adds, changes, removes and orders** them ("Your sources",
  reached from the last chip on home).
- They **appear on home beside YouTube's sections**, as chips in the
  person's order, after YouTube's. When the home grid is built
  (home-grid.md, phone.md stage 7) a source is a tile like any other: "a
  shelf with a source and a size".
- **Nothing is pre-listed.** A new install shows "No sources yet".
- An address is made whole (`example.org/feed` gains `https://`) and must
  be a web address (http or https, with a host). That is the only check.
  The same address is not added twice.
- A source with no name is named by its host.

Two kinds, the person's choice when adding, changeable later:

| Kind | What eutube does with the address |
|---|---|
| **Feed** (the default) | Fetches it when the source is opened or refreshed, reads it as a feed, shows the entries as cards. |
| **Page** | Keeps it as a tile. Opening it hands the address to the person's browser. Nothing is fetched by eutube. |

## 2. The three ways weighed

1. **A site as a tile that opens in a browser.** Cheap, works for
   anything, no reading of the site at all. **Built** (kind Page). It opens
   in *the person's* browser (their default, or the system's chooser): no
   app is named, the family's included. A WebView inside eutube was not
   built: SmartTube has one (`WebBrowserView`, a TV screen), a phone one
   would be a second browser to keep safe and current, and the person
   already has the browser they chose.
2. **Feeds.** A feed is the web's own, open way for a site to say "here
   are my videos / episodes": RSS, Atom, a podcast, a PeerTube channel or
   account, YouTube's own channel and playlist feeds, and most sites that
   publish media. No scraping, no site-specific code, nothing to break
   when a site changes its pages. **Built.** When the feed gives an
   address that plays as it is, eutube plays it in SmartTube's engine;
   otherwise the entry opens as its page in the person's browser.
3. **Pluggable extractors** (code per site that digs the media address
   out of a page, as SmartTube does for YouTube and as tools like yt-dlp
   do for many sites). **Not built, and not proposed as code of ours.**
   Each one is a standing maintenance promise against a site that does not
   want it; SmartTube exists because one person keeps exactly one of them
   working. If it is ever wanted, the honest shape is a slot: a source
   kind that asks a helper the person installed themselves for the media
   address of a page, with eutube shipping no extractor. That is a
   question for Jim (§6), not a stage.

## 3. What is built (stage 1)

### The rules (`core/`, pure Kotlin, tested on the JVM)

- **`Sources`**: the list and its store (text in the app's private
  preferences, through the same small `TextStore` the remote uses): add,
  change, remove (the place is kept so an undo can put it back exactly
  there), move earlier / later. A damaged store loses only the damaged
  rows.
- **`Feeds`** (`core/Feed.kt`) reads **RSS 2.0, RSS 1.0 and Atom** with the
  usual additions that carry media: `enclosure`, Atom
  `link rel="enclosure"`, Media RSS (`media:content`, `media:group`,
  `media:thumbnail`, `media:title`, `media:description`), the podcast
  fields (`itunes:duration`, `itunes:image`, `itunes:author`), `dc:creator`
  and `dc:date`, and YouTube's `yt:videoId`.
  - **Which address plays**: of all an entry offers, a picture before
    sound; of several sizes (PeerTube lists one per size) the largest up to
    1080, else the smallest above. The stated type decides (video, audio,
    HLS, DASH); with none, the address's ending; with neither, what Media
    RSS says it is. **Torrents, web pages, Flash and pictures are not
    media** and are passed over.
  - Relative addresses are completed against where the feed came from.
  - Titles and descriptions written as HTML become plain text.
  - Dates in both usual forms are read to a day; lengths in seconds or as
    a clock.
  - **An entry of YouTube's own feeds is an ordinary YouTube card**: it
    plays through SmartTube's engine like any other and can be sent to a
    TV. So a creator's channel feed is a way to follow them with no
    account.
  - The additions are recognised by their usual prefixes as written
    (`media:`, `itunes:`, `yt:`, `dc:`). A feed that binds those
    namespaces to other prefixes is read without them.
- **`Xml`** (`core/Xml.kt`): a forgiving reader written for this, so the
  code the tests run is the code the phone runs (the platform's XML parsers
  differ between a JVM and Android). It does not stop at a tag closed out
  of turn, an unknown entity or a feed cut off; **it never fetches or
  expands anything a document names** (no DTDs, no outside entities).
- **`SourceModel`**: showing one source. Fetch, read; **if the address is
  an ordinary web page that names its feed** (`<link rel="alternate"
  type="application/rss+xml">`), fetch that instead, once and no further;
  loading, shown, empty, "did not answer with a feed", failed (in the
  fetch's own words, with "Try again"); an answer for a source no longer
  open is dropped.
- **`Card`** gained `mediaUrl`, `link`, `description`, `fromSource`
  (defaults keep every YouTube card as it was).

### The adapters (`data/`, compiled only)

- **`WebFetch`**: a plain GET off the main thread. No cookies, no account,
  no identifier; the agent is "eutube". Redirects followed by hand (at
  most five, http and https only) so the final address is known; at most
  4 MB read; bytes read in the charset the document names. **Requests go
  only to addresses the person put in (or the feed such a page names), and
  only when they open or refresh that source**: nothing is fetched in the
  background, on a timer, or at start.
- **`PhonePlayback.openUrl`**: SmartTube's engine opening a plain address
  (`ExoPlayerController.openUrlList`, which tells a file from an HLS or
  DASH list by the address's ending). The request for the media itself is
  made by their engine with their settings (their agent string, their
  choice of network stack, their proxy if one is set).
- **`PhoneStore`**: the preferences file.

### The screens

- **Home**: after YouTube's chips, a chip per source in the person's
  order, then "+" (to "Your sources"). A feed's entries are one grid of
  cards. A page source shows its name, its address and "Open in browser".
  "Did not answer with a feed" and a failure both offer "Open in browser".
- **Your sources** (`ui/PhoneSourcesActivity`): what the screen is in two
  sentences; each source with ↑ ↓, Change, Open in browser, Remove (asked
  first); the form (address, name, Feed / Page with a line saying what
  each does).
- **A card from a source**: with a media address it plays in the same
  player (the description from the feed below it, "Open in browser" for
  its page); without one, tapping it opens its page in the person's
  browser. Holding any card with a page offers "Open in browser".

### Tests

All on hand-written fixtures; nothing was fetched from anywhere.
`SourcesTest` (14), `FeedTest` (22) and `FeedMediumTest` (2): a podcast, a
PeerTube-shaped channel with several sizes and torrents, an Atom site
feed, a YouTube channel feed, RSS 1.0, a broken and a cut-off feed, a
document that tries to name an outside entity, charsets, finding a page's
feed. `SourceModelTest` (9) with `FakeFetch`. Not covered: `WebFetch`,
`openUrl` and the screens, which are only compiled.

## 4. What it does not do yet

- **No memory of a feed**: every opening fetches it again; nothing is
  shown offline; no "new since last time".
- **No watched state, resume or history** for source items (SmartTube's
  are tied to YouTube's ids).
- **Sound-only items** play in the video player with a black picture: no
  cover art there, no background play (phone.md stage 6).
- **No paging**: a feed is what one fetch gives (at most 4 MB).
- **No sign-in to a source**, no private feeds with a password field (an
  address that carries its own token works as any address does).
- **Not on the TV face.** SmartTube's interface knows nothing of sources.
  Bringing them there is a section of our own beside theirs (the shape
  home-grid.md already describes).
- **Not in SmartTube's backup**: sources live in a preferences file of
  ours (`eutube_phone.xml`), and their backup copies only the preference
  files its own list names (`Utils.BACKUP_PREFS`). Round 4 gave ours a file
  of its own instead (§7).
- **Sent to a TV only over our own carrier** (round 4, remote.md §8): an
  item with an address that plays as it is goes to a eutube linked on the
  local network. The lounge still names YouTube ids only.
- **Search** searches YouTube only.
- **JSON Feed, OPML import/export, playlists (M3U)**: not read.

## 5. Stages

1. **Sources, feeds, pages, play by address.** Built, above; never run.
2. **Keep and compare**: a small cache per feed (shown at once, refreshed
   behind), "new" marks, resume and watched for source items in a store of
   ours, pull to refresh.
3. **Sound**: an audio face for sound-only items (cover, speed, sleep
   timer), with background play.
4. **Bring a library over**: OPML in and out (what podcast and feed
   readers export), a "paste several addresses" box.
5. **On the TV**: sources as a section of ours in SmartTube's side list.
6. **On the home grid**: a source, or one feed's newest, as a tile; a
   source tile on eumeter's home through the seam.
7. **To a TV**: needs the carrier of our own (remote.md stage 4).
8. **A helper slot for pages without a feed** (§2.3), only if Jim wants
   it.

## 6. Questions for Jim

1. **Fetching**: eutube itself now makes requests to whatever address the
   person adds (only when they open or refresh it). Is "only when opened"
   the right rule for good, or do you want a background refresh later
   (then: on Wi-Fi only? how often?).
2. **http** (not https) addresses are accepted, because old feeds and
   home servers use them, and the app already allows clear-text traffic
   (SmartTube's manifest). Keep, or https only with a switch?
3. **Extractors** (§2.3): never, or the helper slot?
4. **Pages inside eutube**: a Page source opens in your browser. Would
   you rather it open inside eutube (a WebView), knowing that is a browser
   we then have to keep safe?
5. **Order on home**: sources come after YouTube's sections. Should the
   person be able to put a source first, or hide YouTube's sections (that
   is the home grid's job; say if it should come sooner)?
6. **YouTube channel feeds as "follow without an account"**: it works with
   what is built, if the person knows a channel's feed address. Worth a
   "Follow" button on a channel that adds its feed as a source, once
   channels exist on the phone (phone.md stage 5)?

6 was answered by building it (§8, 2026-12-07).

---

## 7. Round 4 (2026-12-04): pages inside eutube, undo, our settings as a file

All of this section was decided by the lead session from Jim's words of 2026-12-04; the lead's defaults, his to change.

**A Page source opens inside eutube by default** (`ui/PhonePageActivity`):
the system's WebView in the family's dark tones, kept as closed as a page
view can be. No bridge from the page into the app (`addJavascriptInterface`
is used nowhere); no access to files or to other apps' content; third-party
cookies off; only http and https are followed (any other scheme goes
nowhere); no new windows; camera, microphone and location requests are
answered no; its cookies are this app's own and no browser's. A video can
go full screen; Back goes back in the page, then out. **"Open in browser"
is always in the bar**, and opens the person's own browser, whichever that
is (the system's choice; no family app is put forward).

**Per source** (Your sources › a Page source): *In eutube* · *In my
browser* · *Ask each time* (`OpenIn`; kept with the source; a source saved
before the choice existed opens in eutube). "Ask each time" (round 5): a
tap on the source shows a small chooser, *In eutube* · *In my browser*,
and nothing opens until one is chosen.

**"Play" and "Play on TV" from a page** appear only when the person
follows a link that is itself a media file: the page view is handed it as
a download of a video or sound kind, or the address ends as one (`.mp4`,
`.m3u8`, `.mpd`, `.mp3` …). The address offered is the one the person
chose. **Nothing is read out of a page**: no scraping, no looking through
its markup or its requests for media. Other downloads go to the person's
browser.

**Undo**: removing a source still asks first (a row going always asks),
and then offers Undo while the screen is up; it goes back to its place
under its own id (ids are never reused, removed sources included).
Forgetting a TV likewise.

**Our settings as a file** (`core/PhoneExport`; Your sources › Save
settings to a file / Read settings from a file): the sources and the
arrangement of home, as readable text, through the system's own file
chooser (no storage permission). **SmartTube's backup cannot take them**
(above), so they have this file of their own. **Linked TVs are not in
it**: a link is a key pair, and keys never leave the device; a TV is
linked again on the new phone. Reading a file that is not ours changes
nothing.

Tests added: `SourcesTest` +3 (17): the choice kept per source, old rows,
put back in place under its own id. `ArrangementTest` (14) covers the file.
The page view and the screens are compiled only.

Not done: the page view has no find-in-page, no "desktop site", no
per-site permissions, and shares one cookie jar across all sources (clearing
it is the system's "clear storage" for the app). Sources are still not on
the TV face.

## 8. Follow (built 2026-12-07; the builder's choices, Jim's to change)

**"Follow" on a channel adds the channel's public feed to the person's own
sources** (`core/Follow`, `core/Links.channelFeed`): a Feed source at
`https://www.youtube.com/feeds/videos.xml?channel_id=…`, named after the
channel. It is then a source like any other: a place on home after
YouTube's sections, arranged, renamed, removed and saved to the settings
file with the rest. **Following asks nothing of the network**; the feed is
fetched when the source is opened or refreshed, as every source is, and
never in the background. No account is used and YouTube is told nothing.

- **Where**: on the channel screen (`ui/PhoneChannelActivity`, reached from
  a card's menu, "Open channel") and in the player's row of buttons under
  the title, once the video's channel is known.
- **Followed**, the button reads "Following"; pressing it asks "Stop
  following …? It is removed from your sources." (a source going always
  asks). A feed of that channel the person typed in themselves counts as
  following; a source renamed since is still found.
- Only a real channel id (`UC` and 22 more) is offered Follow: only such an
  id has a feed.
- This is the one place eutube writes an address into the person's sources
  for them. It is YouTube's own feed of a channel they chose, on the
  service the app is already for: no other site is named anywhere.

Tests: `FollowTest` (6), `LinksTest` (3). The buttons are compiled only.
Not done: a "followed" section that gathers every followed channel's newest
into one list; following from a search result of channels (channel cards
are still not shown, phone.md stage 5).
