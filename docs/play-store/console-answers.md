# Play Console form answers — paste-ready

Everything the Console asks in runbook steps 4–6, answered once here.
FIRST the one prerequisite (the hosted privacy policy URL — the forms ask
for it early and often), then the answers in the order the Console asks.

## 0. Host the privacy policy — do this first

**Since 2026-12-19:** eusuite has one privacy policy, at `https://jimbonesgit.github.io/privacy.html` (source
`site/privacy.html`); `jimbonesgit.github.io/eumeter-site/` sends there (developer steps, step 3). Use the new address
in any form from now on; the old one keeps working. The steps below are how the old site was first made.

Both apps and the OAuth consent screen use one URL. Do it entirely in the
browser, signed into the PUBLISHING GitHub account (not any account that
happens to be logged in on this machine):

1. In the browser, sign into github.com as the publishing account.
2. New repository → name `eumeter-site` → Public → Create.
3. "uploading an existing file" link on the empty-repo page → upload
   `docs/play-store/privacy-policy.html` from this repo, renamed to
   `index.html` (rename the local copy before uploading, or use
   "Create new file" named `index.html` and paste the contents in).
4. Repo Settings → Pages → Source: Deploy from a branch → `main` / `/ (root)`
   → Save.
5. After a minute the page is live at
   `https://<publishing-account>.github.io/eumeter-site/` — that string is
   your privacy policy URL everywhere below.

(Any other static host works the same; the only requirements are a stable
public URL and that YOU control it.)

## 1. App creation (both apps)

| Field | eumeter | eusync |
|---|---|---|
| App name | eumeter | eusync |
| Package | com.eumeter.app | com.eumeter.eusync |
| Free/paid | Free | Free |
| App or game | App | App |
| Category | Health & Fitness (alt: Lifestyle) | Tools |

## 2. Data safety (both apps)

- Does your app collect or share any of the required user data types? → **No**
- Encrypted in transit? → skipped when nothing is collected; if shown for
  eusync answer **Yes** (Drive/WebDAV over HTTPS).
- Do you provide a way for users to request that their data is deleted? →
  **Yes** — data lives only on the user's device and their own storage; they
  delete it directly (say exactly that in the free-text field).

The honest nuance for eusync: Google's definition of "collect" is
transmission off the device TO THE DEVELOPER or to third parties on the
developer's behalf. eusync transfers only to storage the USER configures
(their own Drive / their own WebDAV), so "No" is the correct answer, not a
fudge.

## 3. Foreground service declarations

- **eumeter** → type `microphone`. Declaration text: "Records an audio note
  the user has explicitly started, continuing reliably while the screen is
  off or the user briefly leaves the app. Recording only ever starts from a
  user action." (A short screen recording demonstrating start → screen off →
  stop is required — capture it on the phone QA pass.)
- **eusync** → type `dataSync`. Declaration text: "Completes a user-initiated
  sync of the user's own data to their chosen storage after the user leaves
  the app, so a backup is never silently truncated."

## 4. Content rating questionnaire (both apps)

Email: the publishing account's. Category: Utility/Productivity/Other. All
content questions: No (no violence, sexuality, profanity, controlled
substances, gambling, user-generated public content — rooms are private
invite-only sharing, not open UGC). Expected outcome: Everyone / PEGI 3.

## 5. Target audience (both apps)

18 and over only. Not appealing to children. This keeps the Families policy
entirely out of scope.

## 6. Ads

Both apps: contains no ads.

## 7. App access (for review)

Both apps work without accounts. eusync: state "All features work without
credentials. Google Drive connection uses the reviewer's own Google account;
WebDAV requires the reviewer's own server. Core sync can be reviewed with a
local folder only."

## 8. Government / news / financial / health declarations

- Health apps question: eumeter is a personal wellness journal, not a medical
  device — if the health-apps declaration appears, declare it as a wellness /
  self-tracking app that provides no medical advice, diagnosis, or treatment.
- News app: No. Financial features: None. Government app: No.
