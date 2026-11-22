# Music/audio sources other than Spotify and YouTube: terms for a third-party player (as of 2026-11-22)

Reading notes for the writer:
- "Read directly" = the primary page was fetched in this session. "Search summary" = seen only through a search-engine summary of the page; treat as weaker and re-verify before relying on it.
- Several pages could not be read (TIDAL's developer portal is rendered by JavaScript and returned only its title; Plex's terms and the Podcast Index API site returned HTTP 403). Those points are in Gaps, not in Cited Findings.
- Anything listed under "Inferences" or flagged "background knowledge, not verified this session" has NO source from this session.

## Apple Music (MusicKit for Android, MusicKit on the Web, Apple Music API)

### Takeaway
Apple has an official, currently documented route for Android and the web, and it permits full-song playback for subscribers inside a third-party app, but only "as rendered by" Apple's own MusicKit player: the app never receives the audio, may not download or modify it, may not "synchronize" it with other content, and may not monetise access. It is a remote-controlled Apple player inside your UI, not a source for your own audio engine.

### Cited Findings
- Apple states the Apple Music API is "available for Apple platforms, Android, and the web." (read directly) — [Apple MusicKit](https://developer.apple.com/musickit/)
- Android: "MusicKit for Android lets you build native Apple Music features into your Android app. Libraries are available to let users sign in to their Apple Music account and play music directly from your app." (read directly) — [Apple MusicKit](https://developer.apple.com/musickit/)
- Web: "Apple Music content can play directly in the browser. With MusicKit on the Web, users can stream songs, music videos, and radio from Apple Music on your website using MusicKit Web Components or a player you've customized using JavaScript." (read directly) — [Apple MusicKit](https://developer.apple.com/musickit/)
- Subscription: "Check if a user has an active Apple Music subscription before playing music or let them start a trial membership directly within your app." (read directly) — [Apple MusicKit](https://developer.apple.com/musickit/)
- Developer tokens: "visit Certificates, Identifiers & Profiles to create a media identifier and private key to sign your developer tokens." (read directly; this is the Apple Developer account area, the page itself does not name the fee) — [Apple MusicKit](https://developer.apple.com/musickit/)
- Definitions in the Apple Developer Program License Agreement: "'MusicKit APIs' means the set of APIs that enable Apple Music users to access their subscription through Your Application"; "'MusicKit JS' means the JavaScript library that enables Apple Music users to access their subscription through Your Applications, websites, or web applications." (read directly) — [Apple Developer Program License Agreement §1.2](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D) MusicKit, purpose and money: "You agree not to call the MusicKit APIs or use MusicKit JS ... for purposes unrelated to facilitating access to Your end users' Apple Music subscriptions. If You access the MusicKit APIs or MusicKit JS, then You must follow the Apple Music Identity Guidelines. You agree not to require payment for or indirectly monetize access to the Apple Music service (e.g. in-app purchase, advertising, requesting user info)". (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D), playback: "If You choose to offer music playback through the MusicKit APIs or MusicKit JS, full songs must be enabled for playback, and users must initiate playback and be able to navigate playback using standard media controls such as 'play,' 'pause,' and 'skip'". (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D), no download, no mixing: "You may not, and You may not permit Your end users to, download, upload, or modify any MusicKit Content and MusicKit Content cannot be synchronized with any other content, unless otherwise permitted by Apple in the Documentation". (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D), only Apple's renderer: "You may play MusicKit Content only as rendered by the MusicKit APIs or MusicKit JS and only as permitted in the Documentation (e.g., album art and music-related text from the MusicKit API may not be used separately from music playback or managing playlists)". (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D), library data: "Metadata from users (such as playlists and favorites) may be used only to provide a service or function that is clearly disclosed to end users and that is directly relevant to the use of Your Application". (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- §3.3.6(D), MusicKit JS must stay Apple-hosted and unbundled: "You may use MusicKit JS only as a stand-alone library ... (e.g., You agree not to recombine MusicKit JS with any other JavaScript code or separately download and re-host it)." (read directly) — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- General Apple Services clause (§2.8): "You agree not to charge any fees to end users solely for access to or use of the Apple Services". The same section says Apple Services are to be accessed "only through the mechanisms provided by Apple for such access and only for use on Apple-branded products" (general wording; the MusicKit definitions and Apple's own Android/web pages show MusicKit is offered beyond Apple hardware). (read directly) — [ADPLA §2.8](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)

### Inferences
- "Cannot be synchronized with any other content" plus "only as rendered by the MusicKit APIs" means: no crossfade into or out of an Apple Music track by the app's own engine, no EQ/gapless handled by the app, no offline cache. A mixed queue is possible only as a list of items where the app hands over to Apple's player when an Apple Music item comes up (two engines, one visible list). The terms as read do not forbid listing Apple Music items beside local files in one queue UI; "synchronized" is the nearest clause and its reach over a mere queue is not defined in the text read.
- The no-monetisation clause is harmless for a free, ad-free, telemetry-free app. "Requesting user info" as an example of indirect monetisation fits a no-telemetry app well.
- Linux desktop: MusicKit on the Web would have to run in an embedded browser view loading Apple's hosted script (it may not be re-hosted or bundled). Full-length playback in a browser needs the browser's DRM module (background knowledge, not verified this session), so an embedded engine without a licensed DRM module would only give previews.
- Background knowledge, not verified this session: token signing needs a paid Apple Developer Program membership (99 USD a year); the Android SDK was last given a major update years ago and plays through Apple's own native playback library with authentication through the Apple Music Android app; background playback on Android works through that library's media session. Re-verify all three.

### Gaps
- The Apple Developer Program fee and whether a free Apple account can create a MusicKit key: not on the pages read.
- The Apple Music Identity Guidelines (attribution/badge rules) were not read.
- Current maintenance state of the MusicKit for Android SDK in 2026 (version, last update, whether it works without the Apple Music app installed) was not checked.
- The date/version of the ADPLA copy read was not captured (the page is very long and was read in two 100,000-character windows; §3.3.6(D) was in the second).
- No statement was found on background playback specifically.

## TIDAL (Developer Platform, API, Player SDKs)

### Takeaway
TIDAL has an open developer portal and open-source SDKs (web, Android, iOS), but for an independent developer in 2026 the evidence found points to catalogue/library API access plus PREVIEW playback only, in a "development" mode with quotas; full-length playback was promised in 2024 through a "production mode request flow" that, by recent third-party reports, is still not visibly available. Currency could not be confirmed from TIDAL's own pages (portal not machine-readable).

### Cited Findings
- 2024-01-23, TIDAL staff (stefanmoro) announcing the web SDK: web apps built on the platform can "do playback of TIDAL preview tracks." (read directly) — [tidal-music discussion #40](https://github.com/orgs/tidal-music/discussions/40)
- 2024-08-28, TIDAL staff: "We currently don't have a fixed date for full-length playback", "aiming to enable it later this year as we open up our production mode request flow." (read directly; OLD, 2024) — [tidal-music discussion #40](https://github.com/orgs/tidal-music/discussions/40)
- 2023-09-21, TIDAL staff on controlling the TIDAL app from a third-party app (Spotify-Connect style): "we are currently not planning for such a solution", with the hope that "with time, the TIDAL Developer Platform will allow developers to build new experiences" including playback. 2023-10-17: "TIDAL connect integrations goes through a separate process". (read directly; OLD, 2023) — [tidal-music discussion #9](https://github.com/orgs/tidal-music/discussions/9)
- Search summary of TIDAL's Developer Terms: an offering stays "in development" with quota limits and use restrictions; extending quota requires submitting the offering for TIDAL's approval, at TIDAL's sole discretion. (search summary only; the page itself returned no text) — [TIDAL Developer Terms](https://developer.tidal.com/documentation/guidelines-developer-terms-1_0)
- Search summary of a secondary source: the Developer Terms allow the tools for non-commercial applications; targeting businesses, or "integrating TIDAL content with content from another service", needs TIDAL's written approval. (secondary, search summary only) — [Sonovault: TIDAL API (2026)](https://sonovault.now/tidal-api)
- Search summary: TIDAL's SDK documentation says the Player module is the only allowed way for third-party applications to play TIDAL content, scoped to previews with an unmodified Player module. (search summary only; the Player module page read directly did NOT contain this sentence, it points to a separate "Player specification") — [@tidal-music/player docs](https://tidal-music.github.io/tidal-sdk-web/modules/_tidal-music_player.html)
- Search summary of a third-party research issue (dated about two weeks before 2026-11-22): "no visible route to Production Mode today"; the dashboard shows no status, quota or submit-for-approval button. (third party, search summary only) — [WrzDJ issue #980](https://github.com/wrzonance/WrzDJ/issues/980)
- Search summary of the same secondary source: developers in TIDAL's GitHub discussions report no way to submit for production, and TIDAL staff said in 2025 they were not accepting requests for more quota. (secondary, search summary only) — [Sonovault: TIDAL API (2026)](https://sonovault.now/tidal-api)
- Search summary of API directories: audio bytes flow only through the official TIDAL Player SDK; the Playback API issues signed manifests. (aggregator, search summary only) — [apis.io: TIDAL](https://apis.io/providers/tidal/)

### Inferences
- If the secondary reading of the terms is right, TIDAL is the one major service that names combining its content with another service's as needing written approval. For a mixed-source player that is the decisive clause and must be read in the original before anything is built.
- Even with production access, playback is through TIDAL's Player module, not the app's engine: no shared gapless/crossfade/EQ chain.
- Practical position for a small non-commercial app today: library/playlist/search integration plus previews is reachable; full playback is not something to plan on.

### Gaps
- TIDAL's Developer Terms and playback guidelines could not be read directly (developer.tidal.com returned only "TIDAL Developer Portal" twice). Every terms statement above is second-hand. The writer should not present the combining clause or "non-commercial" wording as a verbatim quote.
- No official 2025 or 2026 TIDAL statement was found on whether full-length playback/production mode opened. Status "preview only for independents" is unconfirmed as of late 2026.
- Caching/offline, branding and user-cap clauses: not found.

## Deezer

### Takeaway
Deezer's developer site still exists and still describes the API, but Deezer staff confirmed in October 2025 that it has disabled the creation of new API accesses for private individuals, with no return date; nothing found shows this reversed in 2026.

### Cited Findings
- 2025-10-19, Deezer Community Manager (Jaime.Deezer): Deezer chose to "disable the possibility of creating new accesses enabling the use of our API by private individuals"; teams are working so they can "reconsider the conditions of access." No date given. (read directly) — [Deezer Community: api auth impossible](https://en.deezercommunity.com/features-feedback-44/api-auth-impossible-80857)
- 2025-06-18/21, a community member (not staff) in the same thread: "Deezer API was disabled for the time being so the team would be able to do some improvements"; "It will probably be up once deezer will do what is needed from their side". (read directly; not an official statement) — [Deezer Community: api auth impossible](https://en.deezercommunity.com/features-feedback-44/api-auth-impossible-80857)
- The developer home page, as it reads today, carries no notice; only the tagline "The API is the easiest way to integrate music data in your website and application", with links to Terms of use and Guidelines. (read directly) — [Deezer for developers](https://developers.deezer.com/)
- Deezer's developer FAQ (search summary): there is no paid API; partnership requests go through a contact form. — [Deezer FAQs For Developers](https://support.deezer.com/hc/en-gb/articles/360011538897-Deezer-FAQs-For-Developers)

### Inferences
- The home page's own wording, "music data", matches what the public API has been for years: metadata and 30-second previews, not full-track streams (background knowledge, not verified this session). The native Android/iOS SDKs that once allowed full playback were retired years ago (background knowledge, not verified this session).
- For a new independent app in late 2026, Deezer is effectively closed: no new app registration for individuals, and the partner form is the only door.

### Gaps
- Deezer's API terms of use (developers.deezer.com/termsofuse) were not read.
- Whether unauthenticated read-only catalogue endpoints still answer without an app in 2026 was not tested (no probing of public services was done).
- No 2026 official statement found either way; latest staff word is 2025-10-19.

## SoundCloud

### Takeaway
SoundCloud reopened self-service API registration in May 2026 after years closed, but only for accounts with an Artist Pro subscription; its API terms (effective 2024-03-30) expressly forbid the thing a mixed player wants: "any playback experience which aggregates and streams User Content with content from other services", along with offline access and file saving.

### Cited Findings
- Terms effective date: "Effective Date: 30 March 2024." (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Aggregation ban: the terms prohibit "any playback experience which aggregates and streams User Content with content from other services." (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- No saving, no offline: "Your app must not include file-save functionality"; "your app must not offer offline access to any User Content." (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Caching only within a session: allowed where "reasonably necessary for the operation of your app during that session"; "any cached content must cease to be available, accessible or playable within your app at the end of that session". (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Attribution: when displaying or streaming, the app must "credit the Uploader as the creator of that User Content" and "credit SoundCloud as the source of that User Content"; web pages must carry "clearly visible backlinks" to the sound's soundcloud.com URL. (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Commercial use: "Use of the SoundCloud API is permitted for some commercial purposes, provided you comply with all other provisions". (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Rate limits: SoundCloud may "impose restrictions and limitations on the number and frequency of calls made by your app"; "API calls are limited as per the documentation." (read directly; numbers not on this page) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- AI: User Content may not be used "to train or otherwise develop any artificial intelligence technology." (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Registration required: "To access the SoundCloud API, you must register your app through the SoundCloud API registration process." (read directly) — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- 2026-05-18 developer blog: self-service registration is open, "No more chatbots, no more manual review forms, and no more waiting"; Artist Pro subscribers can "instantly generate your own Client ID and Client Secret via our fully self-service portal." The post does not say how non-subscribers get keys. (read directly) — [SoundCloud blog, 2026-05-18](https://developers.soundcloud.com/blog/vibe-coding-ai-agent-docs-self-serve-api-keys)
- The getting-started guide lists "Create a SoundCloud account (Artist Pro required)" (search summary) — [SoundCloud: Get an API key](https://developers.soundcloud.com/docs/api/register-app)
- SoundCloud's help centre still describes applying by talking to its AI agent for a reviewed request (search summary; may be stale relative to the May 2026 change) — [SoundCloud Help: Public APIs](https://help.soundcloud.com/hc/en-us/articles/115003446727)

### Inferences
- Technically SoundCloud is the one commercial service here whose API hands the app a stream (an earlier blog post title refers to "AAC HLS on SoundCloud APIs"), so its audio could run through the app's own engine. Legally, the aggregation clause forbids putting those streams in a playback experience together with other services' content. Whether the user's own local files count as "content from other services" is not defined in the text read; the cautious reading is that a SoundCloud view would have to be its own, separate playback experience.
- The entry cost for an independent developer is now a paid creator subscription rather than a review queue.

### Gaps
- Artist Pro price, numeric rate limits, and the exact stream-URL rules (expiry, HLS only) were not read.
- Whether a non-Artist-Pro developer can still obtain keys in late 2026 is unclear (official pages conflict: help centre vs blog).
- The terms read are dated March 2024; no later revision was seen, but the page was fetched once and a newer version elsewhere cannot be excluded.

## Qobuz, Amazon Music and other closed services

### Takeaway
Neither has an API an independent developer can sign up for: Qobuz's API is partner-only on request, and Amazon Music's Web API is a closed beta for already approved developers.

### Cited Findings
- Qobuz: API access requires contacting Qobuz for an app id and secret; third-party directories describe it as partner-only. (aggregator, search summary only) — [apis.io: Qobuz](https://apis.io/providers/qobuz/)
- Qobuz: a Roon community poster reports Qobuz pulled its public documentation and replied that it is "not able to provide API credentials to individual users". (user report, search summary only, undated here) — [Roon community: Is there a Qobuz rest API?](https://community.roonlabs.com/t/is-there-a-qobuz-rest-api/183752)
- Amazon Music: the Web API is in closed beta, access limited to already approved developers. (search summary of Amazon's developer docs) — [Amazon Music developer docs](https://developer.amazon.com/docs/music/landing_home.html)
- Amazon Music: the older Device API is being deprecated and no longer onboards or certifies applications. (search summary) — [Amazon Music program overview](https://developer.amazon.com/docs/music/get_started_program-overview.html)

### Inferences
- Both are out of scope for a small open-source player unless a partnership is sought.

### Gaps
- Neither service's primary terms were read directly. No check was made of other services (e.g. Napster, Audiomack, Mixcloud, Audius, Pandora).

## Bandcamp

### Takeaway
Bandcamp's API is for labels and merch-fulfilment partners (accounts, sales reports, merch orders); there is nothing for fans or players. The fan route is the purchased download, which is an ordinary file for a local player.

### Cited Findings
- "Labels and merchandise fulfillment partners can interact with their accounts via the Bandcamp API." APIs listed: Account API, Sales Report API, Merch Orders API, over OAuth 2.0; access is by contacting Bandcamp with a description of the intended use. The page says nothing about fan collections or streaming. (read directly) — [Bandcamp developer](https://bandcamp.com/developer)

### Inferences
- A player can treat Bandcamp purchases only as local files the user downloaded. Bandcamp downloads are DRM-free in several formats (background knowledge, not verified this session), so they sit in the app's own engine with full gapless/crossfade/EQ.
- Streaming a fan's Bandcamp collection inside a third-party app would mean using undocumented endpoints; no official permission for that was found.

### Gaps
- Bandcamp's terms of use for fans (what may be done with purchased files, any clause on automated access) were not read.

## Self-hosted servers: OpenSubsonic/Navidrome, Jellyfin, Plex, Funkwhale, MPD, DLNA/UPnP

### Takeaway
These are where a third-party player is a first-class citizen: the user's own server hands the app the file or a transcoded stream, so one real queue with the app's own engine is the normal case. Only OpenSubsonic was verified from a primary page this session; the rest are stated from background knowledge and need a quick source check before publication.

### Cited Findings
- OpenSubsonic describes itself as "an open, collaboratively maintained specification"; "This project is built upon the original Subsonic API"; a goal is "Maintaining complete backwards compatibility with the existing Subsonic API." (read directly) — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)
- Servers listed as supporting it: Ampache, Astiga, EdgeSonic, funoteka, GainDrive, gonic, LMS, Navidrome, Nextcloud Music, Qm-Music, Radiccio Server, Supysonic. (read directly) — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)
- Endpoints listed by name include `stream`, `download`, `createPlaylist`, `scrobble`, `getTranscodeStream`, plus a "Transcoding" extension. (read directly; endpoint detail pages not read) — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)
- Third-party clients listed (showing an established client ecosystem): Airdrome, Airsonic Refix, Amperfy, Baton, Feishin, Radiccio, Solomorph, Supersonic, Symfonium, Tempus, tinysub. (read directly) — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)
- Note: opensubsonic.netlify.app now redirects (301) to opensubsonic.github.io. (observed directly) — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)

### Inferences
- One OpenSubsonic client implementation covers a dozen servers including Navidrome; `stream` and `download` give the app the audio bytes, so gapless, crossfade, EQ, offline caching and a single mixed queue with local files are all the app's own business, limited only by what the user's server allows.
- Background knowledge, not verified this session: Jellyfin is free software with a documented HTTP API and no developer agreement; third-party clients authenticate as the user and fetch direct or transcoded streams. Funkwhale is free software with its own API and a Subsonic-compatible one. MPD is a daemon that does the playing itself: a client is a remote control, so the app's own engine is not used unless it reads MPD's HTTP output stream. DLNA/UPnP media servers serve file URLs to any control point/renderer with no terms beyond the protocol.
- Background knowledge, not verified this session: Plex is the outlier in this group. It is proprietary, sign-in goes through plex.tv accounts, the server API was long unofficial, and its terms of service govern use; a third-party client is tolerated practice more than a granted right.

### Gaps
- Plex's terms of service returned HTTP 403 and were not read; no Plex developer/API terms were verified. Treat every Plex statement as unverified.
- Jellyfin, Navidrome, Funkwhale, MPD and DLNA documentation was not fetched (call budget). Licences (e.g. GPL/AGPL of servers) matter only if code is copied, not for talking to the API, but this was not checked against sources.
- Whether the OpenSubsonic spec itself carries a licence statement was not captured.

## Internet radio and podcasts (Radio Browser, Icecast/Shoutcast, RSS, Podcast Index)

### Takeaway
Radio Browser is free for any software, asks for a descriptive User-Agent, a click report per play and server discovery by DNS, and lists no rate limit. Radio and podcast audio arrive as plain HTTP streams/files, so they play in the app's own engine. Podcast Index terms could not be read.

### Cited Findings
- Radio Browser: the API is "completely free and open source"; "You may use it in free and non free software." (read directly) — [Radio Browser API](https://api.radio-browser.info/)
- User-Agent request: "Send a speaking http agent string (e.g. mycoolapp/1.4)". (read directly) — [Radio Browser API](https://api.radio-browser.info/)
- Click counting: "Send /json/url requests for every click the user makes", so that popular stations can be marked. (read directly) — [Radio Browser API](https://api.radio-browser.info/)
- Server discovery: "Do a DNS-lookup of 'all.api.radio-browser.info'." (a DNS SRV record `_api._tcp.radio-browser.info` is offered as an alternative); do not hard-code one server. (read directly) — [Radio Browser API](https://api.radio-browser.info/)
- No rate limit is stated on the page; it also says one may run one's own instance. (read directly) — [Radio Browser API](https://api.radio-browser.info/)

### Inferences
- The click report is a network request about what the user plays, sent to a community server. For an app with a no-telemetry stance this should be shown to the person as a choice or at least disclosed; the page phrases it as a request to client authors, not a licence condition.
- Icecast/Shoutcast streams and podcast enclosures are ordinary HTTP audio; the app's engine decodes them. Crossfade/EQ apply; gapless is not meaningful for live radio. Recording or caching radio is a copyright question per station, not an API-terms question.
- Podcasts need no API at all: RSS feeds are public by design; an index is only needed for search/discovery.
- Background knowledge, not verified this session: Podcast Index offers free API keys on sign-up, requires a User-Agent and signed auth headers, and publishes its database openly.

### Gaps
- Podcast Index: api.podcastindex.org returned HTTP 403 and the docs page returned only a title; cost, key terms, rate limits, licence and attribution are unverified.
- The licence of Radio Browser's station data (as opposed to its software) was not stated on the page read.
- No per-station terms can be generalised; station streams carry their own rights.

## Open catalogues: Internet Archive, Jamendo, Free Music Archive

### Takeaway
Internet Archive asserts no rights of its own over the material and aims to keep its database freely usable, with per-item licences; Jamendo has an API with file and stream endpoints under separate API terms that were not read; Free Music Archive was not checked.

### Cited Findings
- Internet Archive: "The Internet Archive does not assert any new copyright or other proprietary rights over any of the material in its database." Developer tools listed include Items, the Metadata API, the `ia` command-line tool, the `internetarchive` Python library and an S3-like API; the page links a "Bots, LLMs, and Automated Access" page. (read directly) — [Internet Archive developers](https://archive.org/developers/)
- Jamendo: API use requires accepting "Jamendo's Api terms of use"; the v3.0 docs list `radios/stream`, `tracks/file`, `albums/file`, `playlists/file` endpoints and describe a catalogue of "half-a-million tracks". (read directly) — [Jamendo API v3.0 docs](https://developer.jamendo.com/v3.0/docs)

### Inferences
- Both hand over real files/streams, so they fit the app's own engine and a single queue. Rights are per item (Creative Commons variants, public domain, or unclear for some Archive uploads), so the app should show each item's licence rather than assume.
- Background knowledge, not verified this session: Jamendo's free API tier is for non-commercial use with a monthly request cap and a client id.

### Gaps
- Jamendo API terms (devportal.jamendo.com/api_terms_of_use) were not read: non-commercial limits, caps, attribution unverified.
- Internet Archive's automated-access page (rate guidance, User-Agent) was not read.
- Free Music Archive: no source checked; whether its API is still offered in 2026 is unknown.

## Scrobbling and metadata: ListenBrainz, Last.fm, MusicBrainz, Cover Art Archive

### Takeaway
MusicBrainz and ListenBrainz ask for an identifying User-Agent and about one request per second; Last.fm's API is non-commercial only, requires credit and links, and caps usage. All three are open to an independent app.

### Cited Findings
- MusicBrainz: per source IP the limit is about 1 request per second on average ("unless agreed otherwise"); excess requests get HTTP 503; anonymous/generic User-Agents share a pooled limit of about 50 requests per second across everyone using them; the whole service allows about 300 per second. (read directly) — [MusicBrainz API Rate Limiting](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting)
- MusicBrainz User-Agent: must identify the application and a contact, in the form "Application name/<version> ( contact-url )" or "( contact-email )". (read directly) — [MusicBrainz API Rate Limiting](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting)
- ListenBrainz: "All users of the API must ensure that each of their client applications never make more than ONE call per second."; limits are reported in X-RateLimit-* headers; over the limit returns HTTP 429. (read directly) — [ListenBrainz API docs](https://listenbrainz.readthedocs.io/en/latest/users/api/index.html)
- ListenBrainz: "We require that all requests to the ListenBrainz API include a valid User-Agent header."; requests with an invalid one "may be blocked without further notice"; auth is the user's own token, `Authorization: Token <token>`; HTTPS only. (read directly) — [ListenBrainz API docs](https://listenbrainz.readthedocs.io/en/latest/users/api/index.html)
- Last.fm §3.1: "You are permitted to use the Last.fm Data solely for non-commercial purposes." Commercial use needs a separate agreement. (read directly) — [Last.fm API Terms of Service](https://www.last.fm/api/tos)
- Last.fm credit: "You must credit Last.fm and include links to the Last.fm site when You use the Last.fm Data."; §2.7 asks for links to the matching user/artist/album/track page and a "powered by AudioScrobbler" button, placements subject to approval. (read directly) — [Last.fm API Terms of Service](https://www.last.fm/api/tos)
- Last.fm limits: §4.4 "Last.fm sets and enforces limits on use of the API to prevent abuse."; §4.3.4 Reasonable Usage Cap of "a maximum of 100 MB"; "You will implement suitable caching in accordance with the HTTP headers sent with web service responses." (read directly; no date on the page, footer "© 2026") — [Last.fm API Terms of Service](https://www.last.fm/api/tos)

### Inferences
- The MusicBrainz User-Agent rule asks for a contact URL or email of the application's maintainer. Use a project URL, not a personal address. The limit is per IP, so each user's install has its own budget; lookups should still be queued at one per second and cached.
- Scrobbling sends listening history to a third party, so it must be an explicit opt-in per service; ListenBrainz needs only a user-pasted token, with no app registration.
- Last.fm's terms as read have no scrobbling-specific clause; a non-commercial open-source player fits §3.1. The attribution duties apply when Last.fm data is displayed (bios, similar artists), less obviously when only submitting scrobbles.
- Background knowledge, not verified this session: MusicBrainz core data is CC0 and its supplementary data CC BY-NC-SA; ListenBrainz data is CC0; Cover Art Archive images are served without an API key but each image's rights stay with its owner.

### Gaps
- Cover Art Archive terms and limits were not read. MusicBrainz/ListenBrainz data licences were not read this session.
- ListenBrainz listen-submission limits (listens per request, payload size) were not on the page read.
- Last.fm numeric rate limit and the date of its terms are not stated on the page.

## Which sources allow ONE real queue in the app's own audio engine?

### Takeaway
Only sources that deliver the audio to the app qualify: local and purchased DRM-free files, the user's own servers (OpenSubsonic family, and by the same mechanism Jellyfin/Funkwhale/DLNA), internet radio, podcasts, Internet Archive and Jamendo. Apple Music and TIDAL play only through their own players; SoundCloud delivers a stream but its terms forbid aggregating it with other services' content; Deezer, Qobuz and Amazon Music are closed to independents.

### Cited Findings
- Apple Music: playback "only as rendered by the MusicKit APIs or MusicKit JS"; content "cannot be synchronized with any other content"; no download or modification. — [ADPLA §3.3.6(D)](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/)
- TIDAL: third-party web playback announced as "playback of TIDAL preview tracks" (2024); full-length "no fixed date" (2024-08-28). — [tidal-music discussion #40](https://github.com/orgs/tidal-music/discussions/40)
- SoundCloud: no "playback experience which aggregates and streams User Content with content from other services"; no offline; session-only cache. — [SoundCloud API Terms of Use](https://developers.soundcloud.com/docs/api/terms-of-use)
- Deezer: creation of new API accesses for private individuals disabled (staff, 2025-10-19). — [Deezer Community](https://en.deezercommunity.com/features-feedback-44/api-auth-impossible-80857)
- Bandcamp: API is for "Labels and merchandise fulfillment partners" only. — [Bandcamp developer](https://bandcamp.com/developer)
- OpenSubsonic: open specification with `stream`, `download`, `getTranscodeStream` endpoints across twelve listed servers. — [OpenSubsonic docs](https://opensubsonic.github.io/docs/)
- Radio Browser: "You may use it in free and non free software." — [Radio Browser API](https://api.radio-browser.info/)
- Internet Archive: asserts no new rights over material in its database. — [Internet Archive developers](https://archive.org/developers/)

### Inferences
- Summary table (the "own engine" column follows from the findings above; rows marked * rest partly on background knowledge not verified this session):

| Source | Official route for an independent app, late 2026 | Audio reaches the app's engine? | One real queue with gapless/crossfade/EQ? | Offline/cache | Main conditions |
|---|---|---|---|---|---|
| Local files, Bandcamp purchases* | none needed | yes | yes | yes | none |
| OpenSubsonic servers (Navidrome, gonic, Ampache, ...) | open spec | yes | yes | yes (user's own server) | none |
| Jellyfin*, Funkwhale*, DLNA/UPnP* | open APIs/protocol | yes | yes | yes | none (unverified this session) |
| MPD* | open protocol | no (MPD plays; client controls) | only inside MPD | n/a | none (unverified) |
| Plex* | unclear | yes technically | technically yes | unclear | terms not read (403) |
| Internet radio (Radio Browser + streams) | free, any software | yes | crossfade/EQ yes; gapless n/a | station-dependent rights | descriptive User-Agent, click report, DNS server discovery |
| Podcasts (RSS; Podcast Index*) | RSS open; index terms not read | yes | yes | yes (downloads are the norm) | index: unverified |
| Internet Archive | open | yes | yes | per-item licence | automated-access page not read |
| Jamendo | API with terms | yes | yes | terms not read | API terms not read |
| SoundCloud | self-service only with Artist Pro (since May 2026) | yes technically | NO by terms (no aggregation with other services) | no (session cache only, no file save) | credit uploader and SoundCloud, backlinks |
| Apple Music | MusicKit Android / Web, developer token | no (Apple's player only) | no (two engines, no sync with other content) | no | subscriber's account, identity guidelines, no monetisation, MusicKit JS not re-hosted |
| TIDAL | portal open; previews only as far as found | no (TIDAL Player module) | no | not found | development mode quotas; combining with other services reportedly needs written approval (second-hand) |
| Deezer | closed to new individual developers since 2025 | no | no | no | partner form only |
| Qobuz, Amazon Music | partner-only / closed beta | no | no | no | business relationship |

- The honest design consequence: the "own engine" sources already cover local files, a personal server, radio, podcasts and free catalogues. Among commercial streaming services, only Apple Music offers an open, documented, full-track route for an independent Android/web app in late 2026, and it comes as a second player inside the app, not as part of the queue's audio chain.

### Gaps
- TIDAL's and Plex's rows rest on unread terms. Apple's Android SDK state and fee are unverified. No hands-on test of any API was done.
- Whether a combined on-screen queue that alternates between the app's engine and Apple's player breaches "cannot be synchronized with any other content" is a legal reading not settled by the text; Apple's Documentation and Identity Guidelines were not read.
