# Spotify: what the current developer terms and policies permit a third-party music app to do (read 2026-11-22)

Reading notes that apply to every section:

- All pages were fetched once on 2026-11-22 through a fetch tool that returns extracts, not the raw page. Quotes are the tool's verbatim extracts and are **short fragments** (it would not reproduce whole clauses). Section numbers are the tool's reading of the page's nested lists and may be off by a level. Anyone relying on a clause should open the page and read the whole sentence.
- Documents and versions read:
  - Spotify Developer Terms, **Version 10, effective 15 May 2025** (footer (c) 2026): https://developer.spotify.com/terms
  - Spotify Developer Policy, **effective 15 May 2025**: https://developer.spotify.com/policy
  - Design & Branding Guidelines, undated (footer (c) 2026): https://developer.spotify.com/documentation/design
  - Quota modes page, undated (footer (c) 2026), already reflecting the 2026 rules: https://developer.spotify.com/documentation/web-api/concepts/quota-modes
  - Blog posts dated 2024-11-27, 2025-04-15, 2026-02-06, 2026-06-18, 2026-07-23, 2026-08-13 (with an October 2026 update); Web API changelogs February, March and July 2026.
  - Spotify (end-user) Terms of Use, "Last Updated: September 4, 2026": https://www.spotify.com/us/legal/end-user-agreement/
- The Developer Terms and Developer Policy have NOT been re-versioned since 15 May 2025; the 2026 changes were made through blog posts, changelogs and the quota-modes page, not through new terms text.

## 1. Developer Terms and Developer Policy: the current text, clause by clause

### Takeaway
An app that plays Spotify music is a "Streaming SDA": Premium-only for music, no commercial use at all, no integration "with streams or content from another service", no mixing/crossfading/overlap with other audio, no voice control, no AI/ML use, and it must not "mimic, or replicate or attempt to replace a core user experience of Spotify". A multi-source player (local files + other services + Spotify) sits directly against Policy III.5, III.7, III.11 and the design rule that Spotify content is never "seated next to content from similar services"; a pure remote control that plays no Spotify audio is treated more leniently (a "Non-Streaming SDA") but the same Section III prohibitions still apply.

### Cited Findings

**(a) Streaming, SDKs, Premium**
- "Streaming" is defined as "using the Spotify Platform to enable playback of sound recordings available through the Spotify Service"; "the use of (i) Widgets or (ii) Audio Preview Clips, are not included in the definition of Streaming" (Terms II.14). A "Streaming SDA" "is an SDA or Approved Device that provides Streaming functionality or some subset of Streaming functionality" (II.15); a Non-Streaming SDA is one with no Streaming functionality (II.7, paraphrased by the tool) — [Developer Terms v10](https://developer.spotify.com/terms)
- The licence grant (Terms III.1.a) lets you develop and distribute SDAs "(i) for private personal use; and (ii) on Approved Devices; and (iii) in accordance with the Developer Policy", and "that comply with the Branding Guidelines". "Approved Devices" means "only desktop computers, laptops, netbook PCs, tablets, mobile, and such other devices that we approve in writing" — [Developer Terms v10](https://developer.spotify.com/terms)
- The Spotify Platform (SDKs) may be distributed "only in binary form as part of an SDA" (Terms III.1.b) — [Developer Terms v10](https://developer.spotify.com/terms)
- Policy IV.1: "Streaming of music sound recordings through the Spotify Platform shall only be made available to subscribers" [to Premium]; "Streaming of podcasts can be made available to all users of the Spotify Service."; Widgets and Audio Preview Clips "may be made available to Spotify users who do not subscribe to the Premium" service — [Developer Policy](https://developer.spotify.com/policy)
- Policy III.4: "Do not create any product or service which includes any non-interactive internet webcasting service." — [Developer Policy](https://developer.spotify.com/policy)
- Terms prohibit "disassembling, decompiling, reverse-engineering, or extracting source code from the Spotify Platform" (IV.2.a.ii), "attempting to circumvent or render ineffective any geographical restrictions" (IV.2.b.ii) and "facilitating "stream ripping" or other functionalities that make it easier for users to capture" content (IV.2.b.iii) — [Developer Terms v10](https://developer.spotify.com/terms)
- The fetch found no sentence literally saying "stream only through the official SDKs"; the effect comes from the definition of Streaming as use of the "Spotify Platform", the binary-only distribution grant, and the anti-reverse-engineering/ripping clauses — [Developer Terms v10](https://developer.spotify.com/terms)

**(b) Combining with other services; mimic/replace; mixing; synchronising**
- Policy III.5: "Do not create any product or service which is integrated with streams or content from another service." — [Developer Policy](https://developer.spotify.com/policy)
- Policy III.11: "Do not build products or services that mimic, or replicate or attempt to replace a core user experience of Spotify"; "Your product or service must add independent value or functionality that improves users' interactions with Spotify." — [Developer Policy](https://developer.spotify.com/policy)
- Policy III.7: "Do not permit any device or system to segue, mix, re-mix, or overlap any Spotify Content with any other audio content" — [Developer Policy](https://developer.spotify.com/policy)
- Policy III.6: "Do not synchronize any sound recordings with any visual media, including any advertising, film, television program," … — [Developer Policy](https://developer.spotify.com/policy)
- Policy III.9: "Do not build an SDA that enables the transfer of data to another service, except for the purpose" [of transferring a user's own personal data] "or the metadata of the user's playlists to another service." (the middle of the sentence was not returned; read the page) — [Developer Policy](https://developer.spotify.com/policy)
- Design guidelines: "Spotify content should never be seated next to content from similar services."; "Dedicate the full row (shelf) in the view to Spotify content." — [Design & Branding Guidelines](https://developer.spotify.com/documentation/design)
- Terms IV.2.a.ii restricts "modifying, editing, altering, creating derivative works" of the Platform, Service or Content; the Terms themselves contain no crossfade/mix clause (that is in the Policy) — [Developer Terms v10](https://developer.spotify.com/terms)
- Other Section III prohibitions: "Do not create a game, including trivia quizzes." (III.2); "Do not build products and services which are targeted to children." (III.8); "Do not build products or services which are targeted for use by businesses" (III.10); "Do not analyze the Spotify Content or the Spotify Service for any purpose, including without limitation, creating new or derived listenership metrics, benchmarking, functionality, usage statistics, user metrics" (III.13) — [Developer Policy](https://developer.spotify.com/policy)

**(c) Offline, caching, downloading**
- Terms IV.3.b: "Do not locally cache any Spotify Content, except as strictly necessary to enhance the performance of your SDA"; permitted is "temporary caching of:" "metadata and cover art; or" Conditional Downloads; ""Conditional Downloads" means time-limited offline syncing."; "Caching of Conditional Downloads of sound recordings must only be available to subscribers to the Premium Service." — [Developer Terms v10](https://developer.spotify.com/terms)
- Terms IV.3.a.i: "you may not store, aggregate or create compilations or databases of Spotify Content,"; "Do not store Spotify Content indefinitely."; "You must use reasonable efforts to ensure that any data you display to users is the most up to date data" — [Developer Terms v10](https://developer.spotify.com/terms)
- Terms IV.2.d.i prohibits "using any robot, spider, site search/retrieval application, or other tool to retrieve, duplicate, or index" content — [Developer Terms v10](https://developer.spotify.com/terms)
- On termination: "you must immediately cease and desist from using the Spotify Platform and delete all Spotify Content" (IX.8.g) — [Developer Terms v10](https://developer.spotify.com/terms)
- The Developer Policy has no separate offline/download clause — [Developer Policy](https://developer.spotify.com/policy)

**(d) Metadata, artwork, attribution, linking back**
- Policy II.4.1: "If you display any Spotify Content you must clearly attribute the content as being supplied and made available by Spotify" "by using the Spotify Marks."; II.4.2: "Metadata, cover art and Audio Preview Clips must be accompanied by a link back to the applicable album" [/artist/playlist on Spotify]; II.4.3: "You must not offer metadata, cover art, and/or Audio Preview Clips as a standalone service or product." — [Developer Policy](https://developer.spotify.com/policy)
- Policy II.5: "If you offer a Streaming SDA, metadata and cover art may only be used in connection with the underlying content," and "there shall be no playback of Spotify Content without showing relevant cover art and metadata in your SDA." — [Developer Policy](https://developer.spotify.com/policy)
- Policy VI.2: "the name should not begin with "Spot" or be confusing in sound or spelling to Spotify."; II.1: "don't build an SDA which implies or suggests any endorsement, tie-in, co-branding or promotion by Spotify" — [Developer Policy](https://developer.spotify.com/policy)
- Terms IV.2.a.ii: "You may adjust the size of metadata or cover art as necessary;" — [Developer Terms v10](https://developer.spotify.com/terms)
- Design guidelines: "you must always attribute content from Spotify with the logo."; link text "OPEN SPOTIFY, PLAY ON SPOTIFY or LISTEN ON SPOTIFY" when the app is installed, "GET SPOTIFY FREE" when it is not; "Artwork must be kept in its original form."; "Don't crop the artwork in any way."; "Don't overlay images or text on top of the artwork."; "Artwork corners must be rounded to create optical blending with nearby UI elements."; "Track, artist, playlist, and album titles must always be presented with the metadata provided by Spotify."; "You may truncate metadata if space is limited." but "The user should always be able to view the entire metadata."; "Play controls must either have a disabled state to indicate that they are restricted" …; "The app name should not include 'Spotify' or be similar to 'Spotify' in sound or spelling."; South Korea: "your app must display an explicit content badge next to the title of any explicit track or podcast episode." — [Design & Branding Guidelines](https://developer.spotify.com/documentation/design)

**(e) Commercial use**
- Policy IV.2: "Except for the limited commercial uses for Non-Streaming SDAs (set out below) commercial uses are not permitted" for SDAs. For Streaming SDAs the prohibited acts are "the sale, whether integrated or as a standalone product, of a Streaming SDA, the Spotify Platform," …; "any e-commerce (e.g., in-app payment or monetization) initiated via a Streaming SDA;"; "the sale of advertising, sponsorships, or promotions on the Streaming SDA itself." — [Developer Policy](https://developer.spotify.com/policy)
- Policy IV.3: "Limited commercial use permitted for Non-Streaming SDAs.": "the sale of advertising, sponsorships, or promotions on the Non-Streaming SDA;" and "the sale of, or sale of access to, a Non-Streaming SDA (including any e-commerce initiated via the Non-Streaming SDA)." — [Developer Policy](https://developer.spotify.com/policy)
- Terms V.5: "You will not sell any Spotify Content or other data obtained from Spotify."; IV.2.e bars transferring content to "any ad network, ad exchange, data broker, or other advertising or monetization-related toolset" "even if a user consents to such transfer or use." — [Developer Terms v10](https://developer.spotify.com/terms)
- Web Playback SDK page: "This SDK must not be used in commercial projects without Spotify's prior written approval." — [Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk)

**(f) ML / AI**
- Terms IV.2.a.i prohibits "using the Spotify Platform or any Spotify Content to train a machine learning or AI model" "or otherwise ingesting Spotify Content into a machine learning or AI model;" — [Developer Terms v10](https://developer.spotify.com/terms)
- Policy III.14: "Do not use the Spotify Platform or any Spotify Content to train a machine learning or AI model" "or otherwise ingest Spotify Content into a machine learning or AI model." — [Developer Policy](https://developer.spotify.com/policy)

**(g) Voice**
- Policy III.3: "Do not create a voice-enabled SDA that enables a user to control Spotify with their voice," "or any kind of voice assistant that provides voice-control functionality." The Terms themselves have no voice clause — [Developer Policy](https://developer.spotify.com/policy); [Developer Terms v10](https://developer.spotify.com/terms)

**Enforcement and revocation**
- "We may take enforcement action at any time, including while we investigate your SDA."; licences end automatically on breach; enforcement may include revoking Security Codes or disabling the SDA with or without notice (IX.8); "Spotify may use quotas and place use restrictions" (VI.7.a); client credentials must be embedded "in a secure manner not accessible by third parties" (VI.1.b) — [Developer Terms v10](https://developer.spotify.com/terms)

### Inferences
- "ingesting Spotify Content into a machine learning or AI model" is broad enough to cover sending track metadata or listening history to an LLM for recommendations, not only training.
- Policy III.5 + III.7 + the "never seated next to" design rule together mean a unified library/queue that interleaves Spotify tracks with local files or another service, and any gapless/crossfade transition between a Spotify track and a non-Spotify track, is against the written rules. Keeping Spotify in its own clearly separate, attributed section and never overlapping audio is the conservative reading; whether a separate tab in a multi-source app already counts as "integrated with streams or content from another service" is not defined.
- The client secret confidentiality clause (VI.1.b) is awkward for open source: an open-source app cannot ship a secret. PKCE with a user-supplied or public client ID is the usual answer, but with the 5-user cap (section 2) a single shared client ID cannot serve a public user base anyway; each user would need their own client ID (and Premium).
- "private personal use" in the licence grant plus the non-commercial rule fit a personal app; public distribution of a Streaming SDA to arbitrary users is in practice blocked by the access tiers rather than by the terms.

### Gaps
- Whole-sentence text of several clauses (III.1.a, III.5, III.9, IV.3.b) was not returned in full; fragments only.
- No definition in the documents of "integrated with … content from another service" or of "core user experience"; no official clarification found in this session (the community forum was not searched for one).
- The Widgets/Embeds Terms of Use were not read.

## 2. Access tiers: development mode vs extended quota mode, and removed endpoints

### Takeaway
As of the pages read on 2026-11-22: development mode requires the app OWNER to hold Spotify Premium, allows at most 5 allowlisted users per client ID (down from 25), up to 25 client IDs per developer account sharing one quota (was cut to 1 in Feb 2026, raised to 25 in July 2026), and a reduced endpoint set. Extended quota is open only to registered organisations with at least 250k monthly active users, so an individual/open-source project is permanently in development mode.

### Cited Findings

**Development mode today**
- "The app owner must have a Spotify Premium account for apps in development mode to function."; up to 5 authenticated users, each added to the allowlist (name + Spotify email, in the dashboard); non-allowlisted users get 403; quota exceeded returns 429 with reason "QUOTA_EXCEEDED"; endpoint groupings and limits "are subject to change." — [Quota modes](https://developer.spotify.com/documentation/web-api/concepts/quota-modes)
- If the owner's Premium lapses "the app will stop working." and resumes on resubscription; "All Development Mode apps require the app owner to have an active Spotify Premium subscription." — [February 2026 migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide)
- Blog 2026-02-06: from 11 Feb 2026 new development-mode client IDs get: Premium required, one development-mode client ID per developer, five authorised users per client ID, a smaller endpoint set; from 9 Mar 2026 the Premium, one-client-ID and five-user rules apply to existing apps too. Reason given: "advances in automation and AI have fundamentally altered the usage patterns and risk profile of developer access". Development mode "should not be relied on as a foundation for building or scaling a business on Spotify." and remains for learning, experimentation and personal non-commercial projects — [Blog 2026-02-06](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security)
- A later update on the same post says the ENDPOINT access changes for EXISTING development-mode integrations were postponed after community feedback; Spotify "will share further details on updated timelines as soon as we're able to share more." — [Blog 2026-02-06](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security)
- Blog 2026-07-23: client IDs per developer account raised from 1 to 25; quota is now counted per developer account, so all development-mode client IDs "will share the same quota buckets."; 429 body now carries `"reason": "QUOTA_EXCEEDED"` — [Blog 2026-07-23](https://developer.spotify.com/blog/2026-07-23-web-api-quota-updates); [July 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/july-2026)
- Blog 2026-06-18: refresh tokens now expire 6 months after the user's original authorisation ("Refreshing an access token does not reset or extend the refresh token's 6-month lifetime."); enforced for new apps from 18 Jun 2026 and existing apps from 20 Jul 2026; Authorization Code and PKCE flows; on `invalid_grant` "Do not retry the refresh — discard the stored token and redirect the user to sign in again." — [Blog 2026-06-18](https://developer.spotify.com/blog/2026-06-18-refresh-token-expiration)
- An "OAuth Migration - 27 November 2025" reminder post (2025-10-14) exists; not read — [Spotify for Developers community/news page](https://developer.spotify.com/community)

**Extended quota mode**
- "Spotify only accepts applications from organizations (not individuals)." as of 15 May 2025; requirements listed: established (legally registered) business entity; active, launched service; minimum 250k monthly active users; availability in key Spotify markets; commercial viability; adherence to terms; applied for by company email through a Partner Application form; review up to six weeks — [Quota modes](https://developer.spotify.com/documentation/web-api/concepts/quota-modes)
- Blog 2025-04-15 (effective 15 May 2025): "extended Web API access will be reserved for apps with established, scalable, and impactful use cases"; "development mode will remain accessible for experimentation and personal use."; previously approved apps "in compliance with our Developer Terms will remain unaffected by this change."; "over 95% of the applications we receive for extended Web API access fall short of basic security" [privacy, licensing standards]. The blog post itself does not state the 250k figure; that is on the quota-modes page — [Blog 2025-04-15](https://developer.spotify.com/blog/2025-04-15-updating-the-criteria-for-web-api-extended-access)
- "Apps in extended quota mode are not affected by any of the changes described in this guide." (the Feb 2026 changes) — [February 2026 migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide)

**Endpoints removed, 27 Nov 2024** (apps registered on/after that date, and existing development-mode apps without a pending extension request; existing extended-mode apps "remain unaffected by this change"; reason: "with the aim of creating a more secure platform")
- "Related Artists"; "Recommendations"; "Audio Features"; "Audio Analysis"; "Get Featured Playlists"; "Get Category's Playlists"; "30-second preview URLs, in multi-get responses (`SimpleTrack` object)"; "Algorithmic and Spotify-owned editorial playlists" — [Blog 2024-11-27](https://developer.spotify.com/blog/2024-11-27-changes-to-the-web-api)

**Endpoints removed / changed, February 2026** (development mode; new apps from 11 Feb 2026; existing apps originally 9 Mar 2026 but endpoint part postponed, see above)
- Removed outright: Get Artist's Top Tracks; Get Available Markets; Get New Releases; Get Several Albums/Artists/Audiobooks/Chapters/Episodes/Shows/Tracks (the batch "several" endpoints); Get Several Browse Categories; Get Single Browse Category; Get User's Playlists (`/users/{id}/playlists`); Get User's Profile (`/users/{id}`) — [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)
- Replaced: all type-specific save/remove/check/follow/unfollow endpoints by `PUT /me/library`, `DELETE /me/library`, `GET /me/library/contains`; playlist `/tracks` endpoints by `/playlists/{id}/items`; `POST /users/{user_id}/playlists` by `POST /me/playlists` — [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)
- Search: `limit` maximum reduced from 50 to 10, default from 20 to 5 — [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)
- Fields removed: Album `album_group`, `available_markets`, `label`, `popularity`; Artist `followers`, `popularity`; Track `available_markets`, `linked_from`, `popularity`; User `country`, `email`, `explicit_content`, `followers`, `product`; Show/Audiobook `available_markets`, `publisher`; Chapter `available_markets`. Playlist `tracks` renamed `items`; only the user's own playlists return an `items` object, others metadata only — [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)
- Playlist items reading is "Only available for playlists the user owns or collaborates on." — [February 2026 migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide)
- March 2026: removal of `external_ids` on Album and Track reverted: "This field was previously marked as removed in the February 2026 changelog but will continue to be available." — [March 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/march-2026)

### Inferences
- With `product` removed from the User object, a development-mode app can no longer ask the API whether the signed-in user has Premium; it has to find out from a playback call failing.
- The user cap history is 25 (before Feb/Mar 2026) to 5 now; the July 2026 increase is to client IDs (1 to 25), NOT to users per client ID. Search snippets conflate the two.
- For an open-source app the only workable public model is "bring your own client ID": each user (who must have Premium) registers their own development-mode app. Spotify's terms do not say this is forbidden, but each such user personally accepts the Developer Terms.
- The player (playback control) endpoints, top items and recently played do not appear in the February 2026 removal list, so they appear to remain available in development mode.

### Gaps
- Whether the postponed endpoint removal for EXISTING development-mode apps has since been applied is not confirmed; neither the blog update nor the March/July changelogs give a new date. Changelogs for April-June and August-November 2026 were not checked (only February, March and July were surfaced).
- The changelog's "endpoints still available" list was not returned by the fetch, so continued availability of player/top/recently-played endpoints is by absence from the removal list, not by positive confirmation.
- Exact quota numbers per bucket are not published on the pages read.

## 3. What each official route can do today

### Takeaway
No official route hands Spotify audio to a third party's own audio engine. Every route either remote-controls a Spotify-made player (Web API, Android App Remote, the new Soloist terminal client) or plays inside a Spotify-controlled sandbox (Web Playback SDK in a browser, Embeds). For a Linux desktop app the newly announced official option is Spotify Soloist (Aug 2026), a headless Connect client with a local WebSocket control API; for Android it is the App Remote SDK controlling the installed Spotify app.

### Cited Findings

**Web API (remote control of the user's devices)**
- Start/Resume Playback: "Start a new context or resume current playback on the user's active device."; "This API only works for users who have Spotify Premium."; "The order of execution is not guaranteed when you use this API with other Player API endpoints."; scope `user-modify-playback-state` ("Control playback on your Spotify clients and Spotify Connect devices.") — [Web API reference: Start/Resume Playback](https://developer.spotify.com/documentation/web-api/reference/start-a-users-playback)
- Search, library (generic `/me/library`), own playlists (`/playlists/{id}/items`, `/me/playlists`) remain, with the Feb 2026 limits in section 2 — [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)

**Web Playback SDK**
- "a client-side only JavaScript library designed to create a local Spotify Connect device in your browser."; "The Web Playback SDK requires a Spotify Premium subscription" "(mobile only types of premium subscriptions are excluded)"; "supported by most web browsers (Chrome, Firefox, Safari and Microsoft Edge)" on desktop (macOS, Windows, Linux) and mobile (Android, iOS); may "require iframes to allow encrypted-media and autoplay in cases of cross origin iframes."; "This SDK must not be used in commercial projects without Spotify's prior written approval." — [Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk)
- The page says nothing about Electron, embedded WebViews or desktop wrappers, and does not name Widevine/EME; the only hint is the "encrypted-media" iframe permission — [Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk)

**Android SDK**
- Two parts: Authorization Library ("responsible for authorizing your app and fetching the access token") and App Remote Library ("allows you to control playback in the Spotify app after user logs in with the access token."). The Spotify app runs "in the background as a service"; playback is "always in sync with Spotify app"; playback, caching and network traffic are handled by the Spotify app; works offline and online; handles audio focus and lockscreen controls. The page still carries a beta notice: "The content and functionality is likely to change significantly without warning in future versions." Versions mentioned are only 0.2.0, 0.4.0, 0.5.0; no release dates on the page — [Android SDK](https://developer.spotify.com/documentation/android)

**Embeds / iFrame API**
- "Using an Embed, you can add a podcast, an album, or other audio content to your website that your users can listen to."; the iFrame API lets web apps "dynamically load, play and pause Spotify podcast episodes in an Embed."; "By using Spotify Embeds, you accept the Spotify Developer Terms of Service." plus a separate Embeds Terms of Use — [Embeds](https://developer.spotify.com/documentation/embeds)
- Widgets and Audio Preview Clips are outside the "Streaming" definition and may be shown to non-Premium users (Terms II.14, Policy IV.1); "Audio Preview Clips may only be used to promote the underlying content and not for personalization or messaging products," and "must be accompanied by a link back" (Policy V.2) — [Developer Terms v10](https://developer.spotify.com/terms); [Developer Policy](https://developer.spotify.com/policy)

**Spotify Soloist (new, announced 2026-08-13; update October 2026)**
- "Spotify Soloist is a new Spotify Connect terminal client for headless and DIY setups."; "It shows up in the Spotify app like any other device."; "a local WebSocket API with playback control" (play, pause, seek, volume, shuffle, repeat, events) and "queue access with full track metadata for up to 80 upcoming tracks."; "Music, Podcasts and Audiobooks: the whole catalogue, streaming into your custom setup."; "A Premium account is needed to set up Spotify Soloist, but once it's running both Free and Premium users can connect."; "It runs on Raspberry Pis and Linux."; October 2026 update: also macOS and Windows; lossless (up to 24-bit/44.1 kHz), crossfade and automix are Premium-only — [Blog 2026-08-13](https://developer.spotify.com/blog/2026-08-13-introducing-spotify-soloist)
- "Spotify Soloist is a headless Spotify client." that "advertises itself on your local network, authenticates through Spotify Connect, and plays audio through the device's audio system."; "It is available for Linux, Apple Silicon Mac, and x86_64 Windows devices."; "On Linux, Spotify Soloist tries PipeWire first." (PulseAudio fallback); "Use `--pipewire-device DEVICE` when you need to route audio to a specific PipeWire node name or ID."; a local process can "observe playback events and send playback commands"; the WebSocket API "is separate from Spotify Connect." — [Soloist overview](https://developer.spotify.com/documentation/soloist/concepts/overview)
- Per a search-result summary of the Soloist docs (pages not opened): the WebSocket API is off by default (enabled with `--ws ADDR:PORT`), has no built-in authentication/TLS/origin checks, and use of the software means accepting Spotify's Terms and Conditions of Use — [Soloist WebSocket API reference](https://developer.spotify.com/documentation/soloist/reference/websocket-api); [Soloist docs](https://developer.spotify.com/documentation/soloist)

### Inferences
- Audio into your own engine: not permitted by any route. Web API and App Remote carry no audio; the Web Playback SDK plays inside the browser's protected media path; Soloist outputs to the OS audio system itself. Routing Soloist to a dedicated PipeWire node is technically offered by Spotify (`--pipewire-device`), but capturing that node into your own mixer to crossfade/mix with other audio would hit Policy III.7 and the anti-capture clause (Terms IV.2.b.iii).
- Web Playback SDK inside a desktop app: no rule read forbids an embedded browser as such, but it needs a browser engine with a working protected-media (EME) stack, which stock WebViews on Linux generally lack; the docs give no support statement for it. Treat as unsupported/ambiguous.
- Soloist looks like the best-fitting official Linux route for a personal app: the app would be a controller (Non-Streaming-like role) for a Spotify-made player, similar to App Remote on Android. Whether an app that launches and controls Soloist counts as a "Streaming SDA" is not stated.
- App Remote needs the official Spotify app installed and logged in on the phone; Premium is not mentioned on the SDK page, but on-demand playback limits of free accounts would apply through the Spotify app itself.

### Gaps
- Soloist: the governing licence, whether third-party apps may bundle/redistribute the binary, whether the WebSocket API may be used by distributed third-party apps, and its relation to the Developer Terms/Policy are NOT stated on the pages read. The Soloist licence/third-party-licences pages and GitHub repository were not opened. This is the most important open item.
- Embeds: the page read does not say what a logged-out or free listener hears (preview vs full track), nor whether the iFrame API controls music as well as podcasts. Not confirmed in this session.
- Android SDK: no dated maintenance signal on the docs page; the GitHub releases page was not checked, so 2026 maintenance status is unconfirmed (the page still says beta and cites only old 0.x versions).
- The Web API "Spotify Connect" concept page URL tried returned 404; device-transfer limitations were not read.
- Which free-tier behaviours the Web API player endpoints have beyond "only works for users who have Spotify Premium" was not checked endpoint by endpoint.

## 4. librespot and unofficial clients

### Takeaway
The developer documents never name librespot; unofficial clients fall under the reverse-engineering prohibition in the Developer Terms and the end-user terms' "not expressly permitted" rule, with account suspension as the stated remedy. No report was found of Spotify deliberately banning librespot or its users in 2024-2026; what is documented is repeated server-side breakage (Nov 2025, Aug 2026) and, since Aug 2026, an official alternative (Soloist) for the same headless use case.

### Cited Findings
- Developer Terms prohibit "disassembling, decompiling, reverse-engineering, or extracting source code from the Spotify Platform" (IV.2.a.ii) and facilitating capture of streams (IV.2.b.iii); no clause mentions unofficial/undocumented APIs by name — [Developer Terms v10](https://developer.spotify.com/terms)
- End-user Terms (Last Updated September 4, 2026): users agree "not to use the Spotify Service, the Content, or any part thereof in any manner not expressly permitted by the Agreements."; the grant is "limited, non-exclusive, revocable permission to make personal, non-commercial use of the Spotify Service and the Content."; Spotify may "suspend your access to the Spotify Service at any time if we believe you have breached any of these Terms." The detailed User Guidelines are a separate linked page and were not read — [Spotify Terms of Use](https://www.spotify.com/us/legal/end-user-agreement/)
- librespot issue #1623 "Librespot fails to play any tracks", opened 6 Nov 2025: playback failed across platforms on v0.7.0/0.7.1 after what the reporter called Spotify having "changed something again on their servers."; fixed by PR #1622 and released as v0.8.0 around 10 Nov 2025; the thread contains no statement of deliberate blocking or account bans — [librespot issue #1623](https://github.com/librespot-org/librespot/issues/1623)
- A Mopidy forum thread reports librespot-based streaming stopping on 10 Aug 2026 (seen only as a search-result summary; thread not opened, resolution unknown) — [Mopidy discourse](https://discourse.mopidy.com/t/mopidy-spotify-not-working-gstreamer-no-resource-found/6324)
- Spotify's stated reason for the 2026 tightening is automation and AI changing "the usage patterns and risk profile of developer access" — [Blog 2026-02-06](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security)

### Inferences
- A librespot-based player is outside every licence Spotify grants, is the only way to get decoded Spotify audio into one's own engine, and is fragile (two documented outages in ten months). The risk falls on the end user's Spotify account, and on the project if it distributes it.
- Soloist's arrival (headless Linux/Raspberry Pi Connect client) removes the main legitimate reason projects gave for using librespot, which may make Spotify less tolerant of it; that is speculation, no source says so.

### Gaps
- No reliable source found on account bans or legal action against librespot users/projects in 2024-2026; absence of evidence only (one search, tech press not surveyed in depth).
- Spotify User Guidelines text (the page that would name circumvention, unauthorised clients and scraping explicitly) not read.

## 5. Ambiguous or recently changed points an app owner should know

### Takeaway
The rules moved four times in 2026 alone (Feb access cut, Mar partial revert, Jun token expiry, Jul quota change) plus a new official client in Aug; anything built on Spotify should be an optional, isolated module that tolerates removal. The written policy is hostile to exactly the multi-source design described, so the Spotify part should be a clearly separated, attributed remote control, not a merged library or shared audio path.

### Cited Findings
- Spotify says it will keep evolving the access model and share further changes over time; development mode "should not be relied on as a foundation for building or scaling a business on Spotify." — [Blog 2026-02-06](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security)
- Development-mode limits and endpoint groupings "are subject to change." — [Quota modes](https://developer.spotify.com/documentation/web-api/concepts/quota-modes)
- Users must re-authorise every 6 months (refresh-token expiry) — [Blog 2026-06-18](https://developer.spotify.com/blog/2026-06-18-refresh-token-expiration)
- Voice control of Spotify is prohibited by Policy III.3 ("Do not create a voice-enabled SDA that enables a user to control Spotify with their voice,") — [Developer Policy](https://developer.spotify.com/policy)
- Analysis of listening is prohibited by Policy III.13 ("Do not analyze the Spotify Content or the Spotify Service for any purpose, including without limitation, creating new or derived listenership metrics, benchmarking, functionality, usage statistics, user metrics,") — [Developer Policy](https://developer.spotify.com/policy)
- Indefinite storage is prohibited ("Do not store Spotify Content indefinitely."; "you may not store, aggregate or create compilations or databases of Spotify Content,") — [Developer Terms v10](https://developer.spotify.com/terms)
- Transfer to another service is limited to the user's personal data / "the metadata of the user's playlists" (Policy III.9) — [Developer Policy](https://developer.spotify.com/policy)

### Inferences
- Features that collide with the written rules for a family app of this kind: logging Spotify listening history into a permanent personal record or statistics (Terms IV.3.a "indefinitely", Policy III.13 "usage statistics"); a voice command that plays Spotify (III.3); a unified queue or crossfade across sources (III.5, III.7); feeding Spotify metadata to any AI model (III.14); showing Spotify rows beside other services' rows (design rule).
- Things that fit: a separate, logo-attributed Spotify section that searches, shows the user's own library/playlists, and remote-controls the official Spotify app (Android App Remote) or a Spotify-made Connect device (Web API player endpoints; Soloist on Linux), with "OPEN SPOTIFY" links, unmodified artwork, temporary metadata cache only, for a Premium user using their own client ID.
- Playlist-metadata export to another service is the one cross-service move the policy expressly tolerates (III.9), so "export my own playlist list" is safer than "import/merge into a shared library".
- Practical ceiling: 5 allowlisted users per client ID and no path to extended quota for an individual means the app cannot ship with one built-in client ID to the public.

### Gaps
- No official statement found on "bring your own client ID" distribution for open-source apps.
- Whether personal, on-device logging of what the user played (by the user's own app, for the user only) is treated as prohibited "analysis"/"storage" in practice is not clarified anywhere read; the text read is broad enough to cover it.
- Everything dated 2026 here comes from developer.spotify.com pages fetched today; independent press dating was not used, and full clause text should be re-read at source before design decisions are fixed.
