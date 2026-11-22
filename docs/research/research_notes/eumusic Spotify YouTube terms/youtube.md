# YouTube and YouTube Music: what the current API terms permit a third-party music/player app (read 2026-11-22)

How these notes were made: the primary Google pages were each downloaded once on 2026-11-22 and quoted from the page text. Quotes in "double quotes" are verbatim from the page named in the link. "Page footer date" is the "Last updated … UTC" stamp Google prints on the page; it is a page-build stamp, not the legal effective date. The latest substantive change listed in the official revision history is 1 June 2026. Items from web-search summaries (not read in full) are marked "(search summary, not read in full)".

Documents read and their dates:

| Document | URL | Date on page |
|---|---|---|
| YouTube API Services Terms of Service (default/Americas text, YouTube LLC) | https://developers.google.com/youtube/terms/api-services-terms-of-service | footer 2026-11-06 |
| Developer Policies | https://developers.google.com/youtube/terms/developer-policies | footer 2026-11-06 |
| Required Minimum Functionality (RMF) | https://developers.google.com/youtube/terms/required-minimum-functionality | footer 2026-11-06 |
| Complying with the Developer Policies (guide) | https://developers.google.com/youtube/terms/developer-policies-guide | footer 2026-09-14 |
| ToS Revision History | https://developers.google.com/youtube/terms/revision-history | latest entry June 1, 2026 |
| Branding Guidelines | https://developers.google.com/youtube/terms/branding-guidelines | not noted |
| Quota and Compliance Audits | https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits | footer 2026-11-12 |
| Quota cost table | https://developers.google.com/youtube/v3/determine_quota_cost | footer 2026-11-12 |
| IFrame Player API reference | https://developers.google.com/youtube/iframe_api_reference | footer 2026-10-15 |
| Player parameters | https://developers.google.com/youtube/player_parameters | not noted |
| Data API: playlists, playlistItems.list, channels | https://developers.google.com/youtube/v3/docs/playlists etc. | footer 2026-11-12 |
| YouTube APIs and services (list of all APIs) | https://developers.google.com/youtube/apis | footer 2026-11-05 |
| YouTube Devices partner site | https://developers.google.com/youtube/devices | footer 2025-08-20 |
| YouTube Terms of Service (user-facing, EEA/Germany version, English) | https://www.youtube.com/t/terms?hl=en&gl=DE | "Dated: January 5, 2022" |
| Help: Embed videos and playlists | https://support.google.com/youtube/answer/171780?hl=en | undated |
| Help: Use your YouTube Premium benefits | https://support.google.com/youtube/answer/6308116?hl=en | undated |
| yt-dlp PO Token Guide (wiki) | https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide | page edited Jul 12, 2026 |
| ytmusicapi README | https://github.com/sigma67/ytmusicapi | main branch, 2026-11-22 |

## 1. API Services ToS and Developer Policies: playback, audio, visibility, ads, storage, aggregation, obligations

### Takeaway
The current text is unchanged in substance from prior years and is explicit: YouTube content may be played only in the unmodified YouTube embedded player, visible on the screen the user is looking at, at least 200x200 px, with nothing in front of it, ads untouched, no audio-only, no background play, no download/cache/offline. The policies bind anyone who uses any YouTube API Service (the embedded player counts), commercial or not; there is no exemption for personal, small or open-source apps.

### Cited Findings

Who is bound, and by what
- The "YouTube API Services" include the players and the data they deliver: "(iii) data, content (including audiovisual content) and information provided to API Clients … through the YouTube API services (the "API Data")". An "API Client" is "a website or software application (including a mobile application) developed by you that accesses or uses the YouTube API Services." — [Developer Policies, IV Definitions](https://developers.google.com/youtube/terms/developer-policies)
- The Policies are "a component of the Agreement, so you must comply with them"; "must" = "absolute requirements", "must not" = "an absolute prohibition", "should" = "general best practice". — [Developer Policies, intro and I](https://developers.google.com/youtube/terms/developer-policies)
- Access only as documented: "only access (or attempt to access) the YouTube API Services to develop and operate your API Client(s) by the means described in the Agreement, including in accordance with the documentation". YouTube "may suspend or terminate your access … for any violation". — [API ToS 3.1](https://developers.google.com/youtube/terms/api-services-terms-of-service)
- Changes: notice by posting on the revision history; they "will become effective no sooner than 30 calendar days after posting". — [API ToS 2.3](https://developers.google.com/youtube/terms/api-services-terms-of-service)

(a) Playback only through the official player; no other technology
- You must not "use any technology other than YouTube API Services to access or retrieve API Data, including to access any portion of any YouTube audiovisual content". — [Developer Policies III.I (list item 14)](https://developers.google.com/youtube/terms/developer-policies)
- "You must not use undocumented APIs without express permission." and "You must not reverse engineer undocumented YouTube API services". — [Developer Policies III.D "Undocumented Services"](https://developers.google.com/youtube/terms/developer-policies)
- Scraping: "must not … directly or indirectly, scrape YouTube Applications or Google Applications, or obtain scraped YouTube data or content." — [Developer Policies III.E "Scraping"](https://developers.google.com/youtube/terms/developer-policies)

(b) No separating audio, no audio-only, no background play
- Must not "separate, isolate, or modify the audio or video components of any YouTube audiovisual content made available as part of, or in connection with, YouTube API Services." — [Developer Policies III.I (item 7)](https://developers.google.com/youtube/terms/developer-policies)
- Must not "promote separately the audio or video components of any YouTube audiovisual content". — [Developer Policies III.I (item 8)](https://developers.google.com/youtube/terms/developer-policies)
- Must not "create, include, or promote features that play content, including audio or video components, from a background player, meaning a player that is not displayed in the page, tab, or screen that the user is viewing". — [Developer Policies III.I (item 9)](https://developers.google.com/youtube/terms/developer-policies)
- The enforcement guide's "Do not" list: "Allow for background play of the YouTube video player. Example: Using YouTube's API to allow videos to play even when your API service window is closed or minimized." and "Offer users the ability to download or separate audio tracks". — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)

(c) Visible, minimum size, no overlays, no ad blocking, no altering
- "Embedded players must have a viewport that is at least 200px by 200px. If the player displays controls, it must be large enough to fully display the controls without shrinking the viewport below the minimum size. We recommend 16:9 players be at least 480 pixels wide and 270 pixels tall." — [RMF, Embedded YouTube Player size](https://developers.google.com/youtube/terms/required-minimum-functionality) (same sentence in the [IFrame API reference](https://developers.google.com/youtube/iframe_api_reference))
- "You must not display overlays, frames, or other visual elements in front of any part of a YouTube embedded player, including player controls. Similarly, you must not use overlays, frames or other visual elements to obscure any part of an embedded player". — [RMF, Overlays and frames](https://developers.google.com/youtube/terms/required-minimum-functionality)
- "You must not make changes to the YouTube player that are not explicitly described by the API documentation." — [RMF, YouTube Player attributes](https://developers.google.com/youtube/terms/required-minimum-functionality)
- Must not "modify, build upon, or block any portion or functionality of a YouTube player"; must not "modify, interfere with, replace, or block advertisements placed or served by YouTube"; "you must not remove, obscure, alter, or disable any links that appear in YouTube players or in API Data." — [Developer Policies III.I (items 4-6)](https://developers.google.com/youtube/terms/developer-policies)
- Softening in the guide (guidance, not the legal text): "Overlays for the purposes of obtaining user consent or playback controls (e.g. mute, full screen, play, pause, etc.) are acceptable so long as they do not conflict with the YouTube player UI elements." and "Custom play buttons over the YouTube thumbnail are acceptable, but tapping must initiate playback." It also requires: "Links must open in the YouTube application whenever the application is available on a user's device, or if not installed, via the system web browser." and forbids "Overriding the platform-specific rendering of the YouTube video player." — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)
- `controls=0` ("Player controls do not display in the player") is a documented parameter, so hiding the controls is a documented change; `modestbranding` "is deprecated and has no effect"; `showinfo`, `autohide`, `theme` are gone. — [Player parameters](https://developers.google.com/youtube/player_parameters)
- "You must not use mouseovers or touch events on a YouTube player to initiate any action on the user's behalf". — [RMF, Mouseovers](https://developers.google.com/youtube/terms/required-minimum-functionality)
- Nested iframes: must not "situate the YouTube player in a nested or hierarchical iframe lineage to circumvent YouTube policies or otherwise obfuscate the source of use" (added June 2, 2022). — [Developer Policies III.I (item 21)](https://developers.google.com/youtube/terms/developer-policies), [Revision history](https://developers.google.com/youtube/terms/revision-history)

(d) No downloading, caching, storing of content
- Must not "download, import, backup, cache, or store copies of YouTube audiovisual content without YouTube's prior written approval", nor "make content available for offline playback". — [Developer Policies III.E "Audiovisual Content"](https://developers.google.com/youtube/terms/developer-policies)

(e) Autoplay and multiple players
- "an API Client must not initiate an automatic playback until the player is visible and more than half of the player is visible on the page or screen." — [RMF, Autoplay and scripted playbacks](https://developers.google.com/youtube/terms/required-minimum-functionality)
- "A page or screen must not have more than one YouTube player that automatically plays content simultaneously." — same section. The section covers players that "programmatically initiate automatic playback using the YouTube IFrame Player API", i.e. scripted `playVideo`/`loadVideoById` as well as `autoplay=1`.
- "Any YouTube thumbnail that initiates a playback must be at least 120 pixels wide and 70 pixels tall." — same section.
- With autoplay on, "playback data collection and sharing will therefore occur upon page load". — [Developer Policies III.E.4](https://developers.google.com/youtube/terms/developer-policies)
- Help centre: "Embedded videos that are autoplayed don't increment video views." — [Help: Embed videos and playlists](https://support.google.com/youtube/answer/171780?hl=en)

(f) Storing API data; links, attribution, branding
- Non-authorised data (search results, public metadata): "API Clients may temporarily store limited amounts of Non-Authorized Data for as long as is necessary for the purposes of the API Client but not longer than 30 calendar days", then "delete or refresh". — [Developer Policies III.E.4.d](https://developers.google.com/youtube/terms/developer-policies)
- Authorised data (the user's playlists, likes): "for no longer than 30 calendar days. After 30 calendar days, the API Client must either delete or refresh the stored data." Authorization tokens "for as long as is necessary". — [Developer Policies III.E.4.a-c](https://developers.google.com/youtube/terms/developer-policies)
- Deletion: on a user's request "within 7 calendar days"; after revocation through the app, Authorized Data deleted "within 7 calendar days"; after revocation on Google's page, "within 30 calendar days"; the app must offer "a clearly explained and easy way for users to revoke". — [Developer Policies III.D "Revocation", III.E.4](https://developers.google.com/youtube/terms/developer-policies)
- No derived data: must not "(i) replace API Data with similar, independently calculated data, or (ii) access or use API Data to create new or derived data or metrics"; own figures shown beside API data need "a clear and prominent disclosure" that they "are not from YouTube". — [Developer Policies III.E.4](https://developers.google.com/youtube/terms/developer-policies)
- Attribution: any "page or feature that displays YouTube content – including, without limitation, search results, YouTube videos, channels, playlists, thumbnails, and YouTube players – must make clear to the viewer that YouTube is the source". — [Developer Policies III.F "Branding"](https://developers.google.com/youtube/terms/developer-policies)
- App naming: "You must never use the YouTube name or any abbreviation, acronym, or variant of the word YouTube, such as YT or You-Tube in conjunction with the overall name of your application." A YouTube logo "must link back to YouTube content or to a YouTube component of that application". An app that "would still be useful if you removed its YouTube functionality" uses the plain YouTube logo (not "developed with YouTube"). — [Branding Guidelines](https://developers.google.com/youtube/terms/branding-guidelines)
- Metadata must stay intact: "video metadata such as thumbnail and title must be visible to the viewer and unmodified. The video thumbnail must not be altered." — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)

(g) Mixing YouTube with other services / presenting it as your own
- Mixed sources need per-item attribution: an app "that displays search results from YouTube and from other sources on the same page needs to clearly identify YouTube as the source of only the search results from YouTube … The API Client cannot provide one general set of attribution for all search results from various sources." and "Content that does not originate from YouTube must not be shown in a way that suggests that the content is originating from YouTube". — [Developer Policies III.F "Branding"](https://developers.google.com/youtube/terms/developer-policies)
- Search results: "must not modify or replace the text, images, information, or other content of, the search results"; "must not merge or intermix results from sources other than YouTube and present them as YouTube search results." — [Developer Policies III.C.5](https://developers.google.com/youtube/terms/developer-policies)
- YouTube actions must be "clearly and unequivocally identifiable as a YouTube action", "distinct and not mixed with your API Client's functionality", and "clearly initiated by the user" ("Examples of actions include playing a video, liking a video, adding a video to a playlist"). — [Developer Policies III.C.2](https://developers.google.com/youtube/terms/developer-policies)
- Multi-service apps "should offer feature parity" and "must not consistently present YouTube features in a detrimental way". — [Developer Policies III.C.9](https://developers.google.com/youtube/terms/developer-policies)
- No clone: must not "create, offer, or act as a substitute for, or substantially similar service to, any YouTube Applications"; must not "mimic or replicate YouTube's core user experiences … unless they add significant independent value". — [Developer Policies III.I (item 1)](https://developers.google.com/youtube/terms/developer-policies)
- The guide gives mixing with other platforms as an allowed example: "A Search engine that lists YouTube videos alongside videos available on other platforms while clearly distinguishing them from what's on YouTube is a good example of an API service that provides independent value." — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)
- "Data Aggregation: Do not aggregate API Data except …" same-content-owner channel data; the stated aim is not gaining "insights into YouTube's usage, revenue, or any other aspects of YouTube's business". — [Developer Policies III.E "Data Aggregation"](https://developers.google.com/youtube/terms/developer-policies)

(h) Privacy policy, ToS link, credentials, audits, quota
- "API Clients must display a link to YouTube's Terms of Service (https://www.youtube.com/t/terms), and they must also state in their own terms of use that, by using those API Clients, users are agreeing to be bound by the YouTube Terms of Service." — [Developer Policies III.A.1](https://developers.google.com/youtube/terms/developer-policies)
- "Each API Client must require users to agree to a privacy policy before users can access the API Client's features and functionality." It must "notify users that the API Client uses YouTube API Services", "reference and link to the Google Privacy Policy at http://www.google.com/policies/privacy", and, if it uses Authorized Data, point to https://security.google.com/settings/security/permissions and give a contact. — [Developer Policies III.A.2](https://developers.google.com/youtube/terms/developer-policies); also [API ToS 7](https://developers.google.com/youtube/terms/api-services-terms-of-service)
- Open source and keys: "you must not share or disclose your API Credentials to any other third party … or embed your API Credentials in open source projects." One API Project per API Client ("exactly one (1) API Project"). — [Developer Policies III.D "API Credentials"](https://developers.google.com/youtube/terms/developer-policies)
- Updatability: "Non-website API Clients, like mobile apps or installed applications, must be capable of being remotely updated". — [Developer Policies III.B](https://developers.google.com/youtube/terms/developer-policies)
- Default quota (NEW wording, page stamped 2026-11-12): "a default quota allocation of 100 search.list calls, 100 videos.insert calls, and 10,000 units per day combined for all other endpoints." "The search.list and videos.insert methods have their own quota buckets. Each of these methods has a default daily limit of 100 per day. The quota cost is 1 per call." Quotas "reset at midnight Pacific Time". Costs: playlists/playlistItems/videos/subscriptions `list` = 1; playlists and playlistItems `insert`/`update`/`delete` = 50 each. — [Quota and Compliance Audits](https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits), [Quota cost table](https://developers.google.com/youtube/v3/determine_quota_cost)
- More quota needs an audit: "you must first complete an audit to show that your project is in compliance with the YouTube API Services Terms of Service"; there are also "periodic audits". — [Quota and Compliance Audits](https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits)
- Monitoring: YouTube "may monitor, review and inspect your API Client(s), and monitor and audit your access … at any time and without further notice"; on request you must "provide YouTube with account(s) necessary to access all features". Inactivity: access may be curtailed "if your API Project has been inactive for 90 consecutive days". — [API ToS 6](https://developers.google.com/youtube/terms/api-services-terms-of-service), [Developer Policies III.H, III.D](https://developers.google.com/youtube/terms/developer-policies)
- Commercial points (mostly moot for a free app): "API Clients must not charge users to watch content in an embedded YouTube player"; selling an API Client is permitted. — [Developer Policies III.F, III.G](https://developers.google.com/youtube/terms/developer-policies)
- Made for Kids: "API Clients must look up the Made For Kids status of each YouTube video that it embeds" and turn off tracking for those. — [Developer Policies III.E.4](https://developers.google.com/youtube/terms/developer-policies)

### Inferences
- A music app that shows a visible, unobscured YouTube player of at least 200x200 px for a YouTube item, stops it when the app leaves the foreground or the screen goes off, labels every YouTube row with YouTube branding, and keeps YouTube search results in their own clearly labelled list fits the text. A "one unified queue that plays YouTube audio like a local file with a mini-bar" does not: it runs into III.I items 7-9, the size rule and the overlay rule.
- The old default-quota arithmetic (search = 100 units, so about 100 searches/day out of 10,000) has been replaced by a separate bucket of 100 `search.list` calls/day; the practical ceiling of about 100 searches per day per project is the same, but search no longer eats the 10,000 units. For a personal app that ceiling is per API project, not per user.
- The ban on embedding credentials in open-source projects means an open-source app using the Data API has to have each user (or each builder) supply their own API key/OAuth client, or keep the keys out of the repository. The IFrame player itself needs no key.
- The custom-controls allowance in the guide (own play/pause/mute buttons outside or over the player "so long as they do not conflict with the YouTube player UI elements") plus the documented `controls=0` means the app's own transport buttons can drive the embedded player via the IFrame API; this is guidance, the binding RMF sentence on overlays is stricter, so buttons beside (not over) the player are the safe reading.

### Gaps
- The API ToS page prints no "effective date" in its body; only the footer stamp (2026-11-06) and the revision history (last entry June 1, 2026, about analytics-only derived-metrics policies) date it. The text read is the default version naming YouTube LLC; the revision history lists a separate EMEA version, which I did not open, so any EMEA-specific differences (governing law, contracting entity) are unconfirmed.
- No definition of "limited amounts" of Non-Authorized Data is given.
- Whether a minimised-but-visible player (e.g. Android picture-in-picture or split screen) satisfies "displayed in the … screen that the user is viewing" is not addressed anywhere in the documents read.

## 2. Practical options per platform today

### Takeaway
The only sanctioned playback route on both Android and Linux desktop is the IFrame player inside a WebView/embedded browser, with the app identifying itself through the HTTP Referer (mandatory since July 2025; missing = "error 153"). The native Android Player API is gone. The Data API v3 covers search, reading and writing the user's ordinary playlists and liked videos, within a small default quota; it has no YouTube Music-specific surface.

### Cited Findings

IFrame player in an Android WebView / desktop embedded browser
- WebView embedding is expressly contemplated: "In WebView integrations such as a mobile app or desktop app, HTTP Referer is empty by default and the Referer is typically set using one of these techniques" (Android `loadDataWithBaseURL` with a base URL for bundled HTML, or `loadUrl` with a Referer header; desktop: "set the Referer by adding it as an HTTP Header"). — [RMF, API Client Identity and Credentials](https://developers.google.com/youtube/terms/required-minimum-functionality)
- "API Clients that use the YouTube embedded player (including the YouTube IFrame Player API) must provide identification through the HTTP Referer request header." Referer format: HTTPS URL whose "domain name must be your application identifier ("app ID") that is registered with the store that distributed your app". "Failure to comply with these requirements might result in reduced functionality in the YouTube embedded player." For high-volume clients "additional credentials might be required". Added July 7, 2025. — [RMF](https://developers.google.com/youtube/terms/required-minimum-functionality), [Revision history](https://developers.google.com/youtube/terms/revision-history)
- User-visible effect: "Our Terms of Service require embedders to provide a HTTP Referer. If this information is missing, viewers … will encounter blocked playback and an error screen ("error 153")." — [Help: Embed videos and playlists](https://support.google.com/youtube/answer/171780?hl=en)
- "When integrating the YouTube embedded player in a WebView, use one of the OS-provided WebView types when available. For example: Android OS: WebView or CustomTabs". — [RMF, WebView Type](https://developers.google.com/youtube/terms/required-minimum-functionality)
- Android attestation: "YouTube has extended the Android WebView Media Integrity API to enable embedded media players, including YouTube player embeds in Android applications, to verify the embedding app's authenticity. With this change, embedding apps automatically send an attested app ID to YouTube. The data collected … is the app metadata (the package name, version number, and signing certificate) and a device attestation token generated by Google Play services." "The configuration supports an opt-out option." — [IFrame Player API reference](https://developers.google.com/youtube/iframe_api_reference)
- Must not "Restrict or fail to provide accurate signals that allow YouTube to verify the origin and context of a playback", including "Interfering with playback context information (including cookies) being sent to YouTube". — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)
- Autoplay is also limited by the browser engine: `onAutoplayBlocked` "fires any time the browser blocks autoplay or scripted video playback features", e.g. "unmuted playback without user interaction". — [IFrame Player API reference](https://developers.google.com/youtube/iframe_api_reference)
- The IFrame player "does not require authorization". — [Developer Policies III.D](https://developers.google.com/youtube/terms/developer-policies)
- The official player list today: IFrame Player API, iOS Helper Library, Player Parameters, Subscribe Button, Playables. No Android native player and no desktop SDK are listed. — [YouTube APIs and services](https://developers.google.com/youtube/apis)

Background, screen-off, picture-in-picture
- Policy: no "background player, meaning a player that is not displayed in the page, tab, or screen that the user is viewing"; guide example: playing "even when your API service window is closed or minimized." — [Developer Policies III.I](https://developers.google.com/youtube/terms/developer-policies), [guide](https://developers.google.com/youtube/terms/developer-policies-guide)

Old YouTube Android Player API
- "References to the "Android Player API" have been removed from the Developer Policies and the Required Minimum Functionality. The Android Player API was deprecated in 2023 and is no longer available." (entry dated January 23, 2025). — [Revision history](https://developers.google.com/youtube/terms/revision-history)
- Its old documentation URL https://developers.google.com/youtube/android/player returned HTTP 404 on 2026-11-22 (own fetch).

Data API v3: search, playlists, library
- The Data API can "upload videos, create and manage playlists, edit video metadata, and more"; auth "API Key / OAuth 2.0". — [YouTube APIs and services](https://developers.google.com/youtube/apis)
- Playlists resource supports `list`, `insert` ("Creates a playlist"), `update`, `delete`; "you can retrieve all playlists that the authenticated user owns". Special lists named are "uploaded videos" and "positively rated (liked) videos", found via the channel resource. — [Playlists](https://developers.google.com/youtube/v3/docs/playlists)
- `contentDetails.relatedPlaylists.likes`: "The ID of the playlist that contains the channel's liked videos. Use the playlistItems.insert and playlistItems.delete methods to add or remove items from that list." `favorites` is deprecated. — [Channels](https://developers.google.com/youtube/v3/docs/channels)
- Not readable: "watchLaterNotAccessible – Items in "watch later" playlists cannot be retrieved through the API." and "The API does not support the ability to list videos in the specified playlist." — [playlistItems.list](https://developers.google.com/youtube/v3/docs/playlistItems/list)
- Read scope shown in the official samples: `https://www.googleapis.com/auth/youtube.readonly`. — [playlistItems.list](https://developers.google.com/youtube/v3/docs/playlistItems/list)
- Scopes policy: "only request access to authorization scopes that they currently use"; no future-proofing. — [Developer Policies III.D](https://developers.google.com/youtube/terms/developer-policies)
- OAuth for installed apps: Google sign-in must not run in an embedded WebView ("disallowed_useragent – The authorization endpoint is displayed inside an embedded user-agent disallowed by Google's OAuth 2.0 Policies"); desktop apps use the loopback IP redirect; apps requesting certain user data "must complete a verification process" or show the unverified-app screen. — [OAuth 2.0 for installed apps](https://developers.google.com/youtube/v3/guides/auth/installed-apps) (footer 2026-11-19)
- Embedded-player search by query is gone: `listType=search` "is deprecated and will no longer be supported as of 15 November 2020"; playlists can still be loaded by ID (`listType=playlist&list=PLAYLIST_ID`). — [Player parameters](https://developers.google.com/youtube/player_parameters)

### Inferences
- Android: a WebView holding the IFrame player, in the foreground, screen on, at least 200x200 px, is allowed. Audio continuing after the activity is backgrounded or the screen is off is the "background player" the policy forbids; the app should pause the player in `onStop`/screen-off rather than keep the WebView alive in a service. Picture-in-picture of the app's own window is not addressed by the text (see Gaps).
- A sideloaded app uses "the app ID that is registered with the operating system during app install" (RMF, Referer format), i.e. the Android application ID as the Referer host (`https://<application.id>`), set through the bundled-HTML `baseUrl` technique or a Referer header. Whether the Play-services-based Media Integrity attestation degrades playback for builds not installed from Play is not stated; the page only says an opt-out exists.
- Linux desktop: an embedded browser view (the family already has an embedded-browser layer) loading the IFrame player with a Referer header is the documented "desktop app" case. The same visibility/size/overlay rules apply; "window … minimized" playback is the guide's own example of a violation.
- A user's playlists made in YouTube Music are ordinary YouTube playlists on the same account, so `playlists.list?mine=true` should return them, and creating/editing playlists via the Data API (50 units per write, so roughly 200 writes/day on default quota) is supported. This is an inference from how the products share playlists, not a statement in the docs.
- Because Google blocks sign-in inside embedded WebViews, the embedded player in an app is in practice signed out; the user's Premium status, history and recommendations are not carried into it unless the WebView shares the system browser's cookies (it does not on Android WebView).

### Gaps
- The Data API docs do not mention YouTube Music at all. Whether the YouTube Music "Liked Music" auto-playlist (community-known ID "LM"), the Music library (saved albums/artists/songs), uploads, or Music history are reachable through the Data API is NOT documented; I found no official source saying they are, and the search turned up no documentation for "LM". Treat the Music library beyond ordinary playlists and the general liked-videos list as not officially available.
- I did not re-read the full list of Data API write scopes (`youtube`, `youtube.force-ssl`) on the current pages; only `youtube.readonly` was confirmed in the fetched text.
- No official statement on Android picture-in-picture for WebView embeds was found.
- Many music videos/"Art Tracks" are blocked from embedding by their rights holders (player error 101/150); I did not fetch a current official page quantifying or describing this, so it is unsourced here.

## 3. YouTube Music: official API, SDK, partner programmes, Cast

### Takeaway
There is no public YouTube Music API or SDK in late 2026. The only "partner" routes Google documents are for device makers (certifying a device to carry YouTube's own apps) and rights holders (Content ID); neither is something an independent player app can join to gain playback or library access.

### Cited Findings
- Google's complete list of YouTube APIs (page stamped 2026-11-05) contains: IFrame Player API, iOS Helper Library, Player Parameters, Subscribe Button, Playables; Data API, Live Streaming API, "YouTube Video Third-Party Trainability API", Analytics API, Reporting API, Content ID API ("Restricted to YouTube Partners"); and under "Devices and Integrations" only "Cobalt … for running the YouTube TV app on living room devices" for "Device Manufacturers & Porters". Nothing named YouTube Music. — [YouTube APIs and services](https://developers.google.com/youtube/apis)
- The devices programme: "This content is for YouTube device partners who are interested in enabling and distributing the YouTube applications on their devices." (certification for "Living Room" devices). — [YouTube Devices partner site](https://developers.google.com/youtube/devices) (footer 2025-08-20)
- ytmusicapi describes itself as "Unofficial API for YouTube Music" which "emulates YouTube Music web client requests using the user's cookie data for authentication". — [ytmusicapi README](https://github.com/sigma67/ytmusicapi)
- Google Cast's model is a sender app controlling the developer's own or a default media receiver; the Cast docs searched do not describe any way for a third-party sender to drive YouTube's receiver. (search summary, not read in full) — [Google Cast SDK](https://developers.google.com/cast/)
- A community project reimplements the receiver side ("yt-cast-receiver", a "YouTube Cast Receiver for Node" with a DIAL server, also accepting casts from YouTube Music); it is not an official SDK. (search summary, not read in full) — [yt-cast-receiver on npm](https://www.npmjs.com/package/yt-cast-receiver)

### Inferences
- Cast does not open a route: an app's own Cast receiver would have to obtain YouTube streams itself (prohibited), and launching YouTube's own receiver with a chosen video uses YouTube's private "lounge" protocol, which is an undocumented API ("You must not use undocumented APIs without express permission"). The compliant "cast" story is simply that the user casts from YouTube's own app.
- Integrations such as speaker makers' YouTube Music support are negotiated commercial partnerships; no public application route exists in the developer documentation.

### Gaps
- I found no official Google statement that says in so many words "there is no YouTube Music API"; the finding is the absence from the official list.
- I did not read the Cast SDK terms or the Cast pages in full; whether any Cast document explicitly forbids third-party control of the YouTube receiver is unconfirmed.

## 4. YouTube's own Terms of Service (user-facing) and Premium

### Takeaway
The user ToS (Germany/EEA version, dated 5 January 2022) allows viewing through the service and the embeddable player, and forbids downloading, circumventing restrictions and automated access, each with an "as permitted by applicable law" carve-out. Premium's background play is a feature of YouTube's own mobile apps; nothing in the API policies makes an exception for Premium users in third-party embeds.

### Cited Findings
- Version read: "Dated: January 5, 2022"; provider for the EEA and Switzerland is "Google Ireland Limited"; "If you are based in Germany, this Agreement … will be governed by the laws of Germany". — [YouTube Terms of Service (gl=DE)](https://www.youtube.com/t/terms?hl=en&gl=DE)
- "You may view or listen to Content for your personal, non-commercial use. You may also show YouTube videos through the embeddable YouTube player." — same
- Not allowed to "access, reproduce, download, distribute, transmit, broadcast, display, sell, license, alter, modify or otherwise use any part of the Service or any Content except: (a) as specifically permitted by the Service; (b) with prior written permission from YouTube and, if applicable, the respective rights holders; or (c) as permitted by applicable law". — same
- Not allowed to "circumvent, disable, fraudulently engage, or otherwise interfere with the Service … including security-related features or features that: (a) prevent or restrict the copying or other use of Content; or (b) limit the use of the Service or Content". — same
- Not allowed to "access the Service using any automated means (such as robots, botnets or scrapers) except: (a) in the case of public search engines …; (b) with YouTube's prior written permission; or (c) as permitted by applicable law". — same
- Not allowed to "use the Service to view or listen to Content other than for personal, non-commercial use (for example, you may not publicly screen videos or stream music from the Service)". — same
- Premium background play: "Background play is available on YouTube, YouTube Music, and YouTube Kids mobile apps … when you're signed in with your YouTube Premium membership account." Offline: "using the YouTube app … the YouTube Music app". — [Help: Use your YouTube Premium benefits](https://support.google.com/youtube/answer/6308116?hl=en)
- Premium ads: "Ad-free videos are supported across all devices and platforms with access to YouTube—including on compatible smart TVs/gaming consoles and the YouTube, YouTube Music, and YouTube Kids mobile apps". — same
- The guide's only Premium mention forbids apps to "Allow users to download videos for offline play outside of the YT Premium experience." — [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)
- The Developer Policies contain no reference to Premium at all (text search of the page read 2026-11-22). — [Developer Policies](https://developers.google.com/youtube/terms/developer-policies)

### Inferences
- Premium does not change what a third-party embed may do: the background-player and audio-separation bans are unconditional. At most, a Premium user who is signed in inside the same browser context may see no ads in the embed; community posts assert this, no official page read confirms it for embeds, and an app WebView is normally signed out anyway.
- The "(c) as permitted by applicable law" carve-outs matter in Germany in principle (statutory exceptions cannot be contracted away where mandatory), but see section 5 for how German courts have treated stream-ripping tools.

### Gaps
- No official statement found on Premium behaviour inside third-party embedded players (ads or background).
- The January 2022 date is what the page showed on 2026-11-22; I did not check whether a newer version has been announced but not yet in force.

## 5. Unofficial routes: ytmusicapi, NewPipe/NewPipeExtractor, yt-dlp, Invidious/Piped, InnerTube

### Takeaway
All of these work by imitating YouTube's own clients against its private (InnerTube) endpoints or by extracting streams, which the user ToS (automated access, circumvention, download) and, for anyone who also uses the official APIs, the Developer Policies (undocumented APIs, "any technology other than YouTube API Services", scraping) prohibit. Through 2025-2026 YouTube has steadily hardened playback (PO tokens bound to each video, SABR-only streaming, DRM on some clients, IP/account blocks), so these routes break often; in Germany, the Hamburg courts have treated YouTube's "rolling cipher" as an effective technical protection measure under copyright law.

### Cited Findings
- Policy basis (developers): "You must not use undocumented APIs without express permission."; must not "use any technology other than YouTube API Services to access or retrieve API Data, including to access any portion of any YouTube audiovisual content"; no scraping or obtaining "scraped YouTube data or content". — [Developer Policies III.D, III.I, III.E](https://developers.google.com/youtube/terms/developer-policies)
- Policy basis (users): the download, circumvention and automated-means clauses quoted in section 4. — [YouTube Terms of Service](https://www.youtube.com/t/terms?hl=en&gl=DE)
- yt-dlp, PO tokens (wiki page edited Jul 12, 2026): "Proof of Origin (PO) Token is a parameter that YouTube requires to be sent with requests from some clients. Without it, requests for the affected clients' format URLs may return HTTP Error 403, or result in your account or IP address being blocked." "YouTube is at present rolling out changes to enforce PO Tokens for video playback." "YouTube now binds PO Tokens to the video ID, so a new token needs to be generated for each video." The client table notes "Only SABR formats available" for some clients and "All formats DRM'd if cookies (logged-in or active guest) aren't passed" for one; `web_music` is listed as needing a GVS PO token. — [yt-dlp PO Token Guide](https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide)
- yt-dlp issue tracker in 2026 carries reports of YouTube "forcing SABR streaming" for clients and session-level "SABR-only" experiments. (search summary, not read in full) — [yt-dlp issue 16150](https://github.com/yt-dlp/yt-dlp/issues/16150), [yt-dlp issue 16747](https://github.com/yt-dlp/yt-dlp/issues/16747)
- NewPipe: 0.27.6 fixed YouTube "by performing the integrity checks now required by Google"; 0.28.x worked around SABR enforcement by switching player clients; releases continued through 2026 (0.29.x). (search summaries, not read in full) — [NewPipe blog, 0.27.6](https://newpipe.net/blog/pinned/announcement/newpipe-0.27.6-rewrite-team-states/), [NewPipe releases](https://github.com/teamnewpipe/newpipe/releases)
- ytmusicapi: maintained; README says it "emulates YouTube Music web client requests using the user's cookie data for authentication" and offers library, playlists, history, uploads. Its OAuth path has required the user's own Google client ID/secret since late 2024 according to community reports. (README read; OAuth point is a search summary) — [ytmusicapi README](https://github.com/sigma67/ytmusicapi), [ytmusicapi discussion 682](https://github.com/sigma67/ytmusicapi/discussions/682)
- Invidious: the project's instance page says the public list is short "due to the recent YouTube issues" and asks people to "host Invidious at home"; public instances have been blocked periodically since mid-2023. Piped has had the same problem since it proxies streams through servers. (search summaries, not read in full) — [Invidious instances](https://docs.invidious.io/instances/), [Piped issue 2487](https://www.github.com/TeamPiped/Piped/issues/2487)
- Germany: the Landgericht Hamburg (2023) held the hoster Uberspace liable for hosting the youtube-dl website; the Hanseatisches Oberlandesgericht Hamburg rejected the appeal in full (reported date 21 November 2024, reported file number 5 U 54/23) and confirmed the view that YouTube's "rolling cipher" is an effective technical protection measure; press reports say the court also described users of such downloads as acting in "bad faith". (press and search summaries; judgment not read) — [heise: OLG Hamburg, Uberspace liable](https://heise.de/-10179284), [heise: users act in "bad faith"](https://heise.de/-10181247), [netzpolitik.org](https://netzpolitik.org/2024/entscheidung-des-olg-hamburg-youtube-dl-org-bleibt-gesperrt/), [TorrentFreak](https://torrentfreak.com/court-rejects-appeal-of-youtube-dl-hosting-provider-uberspace-241127-1/), [LTO on the first-instance ruling](https://www.lto.de/recht/hintergruende/h/urheberrecht-youtube-musik-videos-download-haftung-uberspace-youtube-dl)

### Inferences
- For a developer in Germany the documented legal risk point is not only contract breach: Hamburg case law treats tools that get past YouTube's stream-URL protection as circumventing a technical measure (the German circumvention provision, § 95a UrhG), and liability reached even a hosting provider. Shipping or bundling an extractor (NewPipeExtractor, yt-dlp) in a published app sits squarely in that fact pattern. This is a note on documented cases, not legal advice.
- Technically these routes now need per-video attestation tokens produced by running YouTube's own JavaScript challenge, and risk account/IP blocks when used with a logged-in account (the yt-dlp guide itself says so). Using the user's Google cookies with ytmusicapi puts the user's Google account at the stated risk.
- Mixing an unofficial route with official API use in the same app also puts the API project at risk (the policies cover "you and your API Clients").

### Gaps
- I did not find (in this pass) a primary source for any 2025-2026 legal action by Google/YouTube against NewPipe, yt-dlp, Invidious or ytmusicapi themselves; none is asserted here. Earlier events (the 2020 RIAA takedown of youtube-dl on GitHub, a 2023 cease-and-desist to Invidious) are from memory, older, and were not re-verified.
- Current working state of each tool on 2026-11-22 was not tested (and should not be, per the no-automated-hits rule); statuses above are from project pages and dated reports.
- Whether a further appeal in the Uberspace case reached the Bundesgerichtshof is unconfirmed.
- A commercial blog's claim of a mass yt-dlp 403 breakage on 17 August 2026 was seen only in a search summary from a low-authority source; unverified.

## 6. Android MediaSession / notification-listener control of YouTube's own apps

### Takeaway
None of the YouTube documents read mentions MediaSession, media controllers or notification listeners. Controlling YouTube or YouTube Music's own app through the OS transport controls does not use any YouTube API Service, so the API terms do not reach it by their own definitions; playback stays inside YouTube's app under the user's own account (including Premium background play).

### Cited Findings
- The policies apply to an "API Client", defined as software "that accesses or uses the YouTube API Services"; "YouTube Applications" (YouTube's own apps and sites) are defined separately and "excluding YouTube API Services". — [Developer Policies IV Definitions](https://developers.google.com/youtube/terms/developer-policies)
- The one clause about YouTube's own apps: "your API Clients must not change or interfere with user interfaces in YouTube Applications unless you have obtained YouTube's prior written approval." — [Developer Policies III.F "YouTube Look and Feel"](https://developers.google.com/youtube/terms/developer-policies)
- Related general clauses: must not "interfere, or attempt to interfere, in any way with the proper workings of any aspect of YouTube API Services, YouTube Applications"; must not "automate or trigger views, uploads, comments, likes, dislikes, or other actions without the user's prior specific and express consent". — [Developer Policies III.I](https://developers.google.com/youtube/terms/developer-policies)
- User ToS: the automated-means clause concerns accessing "the Service using any automated means (such as robots, botnets or scrapers)". — [YouTube Terms of Service](https://www.youtube.com/t/terms?hl=en&gl=DE)
- Text search of the API ToS, Developer Policies, RMF and guide for "MediaSession", "notification" (in this sense) and "media controller": no occurrences (own check of the pages fetched 2026-11-22). — [Developer Policies](https://developers.google.com/youtube/terms/developer-policies)

### Inferences
- Sending play/pause/next/seek to the session that YouTube's app itself publishes, on the user's tap, is the same act as pressing a headset button or a lock-screen control: it does not alter YouTube's UI, does not access content, and does not automate views. It is the cleanest way for the app to "include" YouTube Music: show what the YouTube app reports (title, artist, artwork from the session metadata) and offer transport buttons, with YouTube's app doing the playing.
- Two cautions follow from the quoted clauses if the same app is also an API Client: scripted, non-user-initiated control (e.g. looping plays unattended) would look like automating views, and metadata read from the session is not "API Data" but should still not be presented as coming from the app's own catalogue.
- Storing what the session reports (a listening log in the user's own private record) is not covered by the 30-day API-data rule, since it is not obtained through YouTube API Services; this is an inference from the definitions, not something YouTube states.

### Gaps
- No YouTube or Google statement specifically about third-party media controllers acting on YouTube's app was found; the conclusion rests on the definitions and on the silence of the documents.
- Android/Google Play policy on notification-listener access (a separate rulebook) was outside this brief and not read.

## 7. Ambiguous or recently changed

### Takeaway
The substantive playback rules have not moved; what has changed since 2025 is enforcement plumbing (mandatory Referer identity, Android attestation, error 153), the removal of the Android Player API from the policies, and the quota wording. The main ambiguities are overlay controls (guide vs RMF), picture-in-picture, and how a non-store app identifies itself.

### Cited Findings
- July 7, 2025: "Added API Client Identity and Credentials to the YouTube embedded player section of Required Minimum Functionality." — [Revision history](https://developers.google.com/youtube/terms/revision-history)
- January 23, 2025: Android Player API references removed; "deprecated in 2023 and is no longer available." — [Revision history](https://developers.google.com/youtube/terms/revision-history)
- May 4 and June 1, 2026: "Additional policies on derived metrics and data storage", "only applicable to audited developers with analytics use cases"; these are the newest entries and do not touch playback. — [Revision history](https://developers.google.com/youtube/terms/revision-history), [Developer Policies III.L](https://developers.google.com/youtube/terms/developer-policies)
- Quota page (stamped 2026-11-12) now gives `search.list` and `videos.insert` their own buckets of 100 calls/day at cost 1, beside "10,000 units per day combined for all other endpoints". — [Quota and Compliance Audits](https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits)
- Android WebView Media Integrity attestation for embeds, with opt-out. — [IFrame Player API reference](https://developers.google.com/youtube/iframe_api_reference)
- A new public "YouTube Video Third-Party Trainability API" appears in the API list (irrelevant to playback; shows the list is current). — [YouTube APIs and services](https://developers.google.com/youtube/apis)
- Guide vs RMF on overlays: RMF "must not display overlays … in front of any part of a YouTube embedded player"; guide: overlays "for the purposes of obtaining user consent or playback controls … are acceptable so long as they do not conflict with the YouTube player UI elements". The guide states of itself that it "does not replace any existing documents". — [RMF](https://developers.google.com/youtube/terms/required-minimum-functionality), [Developer Policies guide](https://developers.google.com/youtube/terms/developer-policies-guide)

### Inferences
- The quota change is not in the ToS revision history (which tracks legal documents only), so its exact start date is unknown from the pages read; it is new relative to the long-standing "search costs 100 units" rule.
- The Referer/attestation changes show the direction: YouTube wants every embed tied to an identifiable app. An app that hides or fakes its identity to get playback is now a named violation, and an anonymous one simply gets error 153.

### Gaps
- The date the quota buckets changed, and whether existing projects were migrated, was not found.
- Apps distributed outside a store ARE covered by the Referer rule: "If your app is provided to users through an alternative distribution channel, use the app ID that is registered with the operating system during app install. In most cases, your app ID will be a reversed domain name". ([RMF, Referer format](https://developers.google.com/youtube/terms/required-minimum-functionality)) The page lists per-platform examples including Android (application ID) and "Linux distributions" (it names Fedora's App ID); what counts as the registered app ID for a plain .deb on other distributions is not spelled out.
- Whether Media Integrity attestation is, or will become, mandatory for playback (it is described as automatic with an opt-out) is not stated.
