# sync & interfaces — design notes (2026-07-23)

Thinking-through of: Obsidian integration, bidirectional sync, Dropbox,
web/desktop interfaces. Decisions here are DIRECTION, not commitments — but the
security stance at the bottom is a hard constraint.

> **Update 2026-08-24:** bidirectional sync + shared rooms is now the active
> major goal. The engine design lives in
> [SYNC_ENGINE_SPEC.md](SYNC_ENGINE_SPEC.md); this doc remains the direction
> and security stance it builds on.

## Where we start from (already true today)

The backup folder is already a file-first mirror: `data.json` (merge-only,
never overwritten), `standing-notes/*.md` (real markdown), `quick-notes/`,
`audio/`, `rooms/<name>/` (each room's own `data.json`, per-session `.md`
files, and its own quick-notes/standing-notes/exports/audio). Any file-based tool —
Obsidian, Syncthing, rsync, git — can already SEE eumeter data. Everything
below builds on that surface rather than inventing a protocol.

## Obsidian

> **Superseded 2026-09-07** by [FILING_CABINET_SPEC.md](FILING_CABINET_SPEC.md).
> The direction is now *migration*, not integration: a vault is copied into
> `cabinet/` inside the record, browsed and edited there, and Obsidian (if
> still wanted) is pointed at `eumeter/cabinet/`. Phase 2 write-back into
> standing notes is dropped: the switch is one-way and one-time, every
> standing note is filed in a cabinet, and `.md` files stay projections
> that are never read back. The notes below remain as the reasoning that
> led here.

What Obsidian is, structurally: a folder of markdown it watches and edits.

**Phase 1 — read integration (nearly free).** Point an Obsidian vault at the
backup folder (or symlink `standing-notes/` into a vault). Standing notes are
already .md. Two cheap improvements make this genuinely good instead of merely
possible:
- Frontmatter on exported notes (`metric`, `tags`, `period`, `updated`) so
  Obsidian search/dataview can use them. Tags → `#tag` lines if we want them
  first-class in Obsidian.
- Quick notes exported as one .md per day (or per note) rather than whatever
  the current projection is — Obsidian-friendly granularity.

**Phase 2 — write-back (the real ask; bounded bidirectionality).** Only
STANDING NOTES are sensibly editable outside: they're documents; everything
else is append-only observations where outside edits would be lies. Rule:
- On backup (and on app open), if a `standing-notes/<name>.md` file's content
  differs from the note's current content AND the file's mtime is newer than
  the note's latest entry → ingest the file as a NEW VERSION ROW (normal save
  semantics, tagged in note e.g. "edited outside"). Never overwrite the file
  from our side without first ingesting; conflict = both versions kept as
  entries (our merge philosophy already).
This gives Obsidian-editing of standing notes with zero data-loss risk,
because ingestion is append-only into version history.

**Backlinks:** out of scope as a mechanism (Obsidian resolves its own
backlinks from plain `[[name]]` text). If our exports simply preserve
`[[...]]` text in note content — they do, it's just text — backlinks work
inside Obsidian for free. Nothing to build; correctly not the key point.

## Dropbox (and "not-Google" sync generally)

Google works today because the user's Drive client syncs a local SAF folder.
Dropbox's Android client does NOT expose a writable SAF folder that
auto-syncs. Options, in preference order:
1. **Syncthing/FolderSync-style bridge (recommend for now):** any third-party
   sync app that mirrors a local folder to Dropbox. Zero code from us; the
   backup folder stays the one canonical surface. Document it, don't build it.
2. **Dropbox API integration:** OAuth + upload/download of the backup tree.
   Real work (token storage, delta sync, conflict windows) and it creates a
   SECOND sync path that can fight the SAF one. Only worth it if users demand
   one-tap Dropbox; if built, it must reuse the exact merge/verify pipeline
   BackupUseCase has (contentsIdentical, conflict files, merge-only data.json).
3. WebDAV target: one implementation covers Nextcloud/Fastmail/etc. Same
   caveats as 2, broader payoff than Dropbox-specific work.

Key invariant regardless of transport: THE MERGE ENGINE IS THE PROTOCOL.
Any second device/interface writes through the same entry-merge (identity
keys, tombstones-as-markers, conflict copies) — never file-level "newest
wins".

**Transport reality with the desktop app (2026-08-24):** Ubuntu has no
official Google Drive client, so a Drive-centred loop on desktop means rclone
or third-party tools with polling latency. The better default for
phone↔desktop is **Syncthing**: point the phone's storage folder at a real
local folder that Syncthing shares with the desktop — propagation becomes
push-based and near-instant, everything stays on the user's own devices
(strictly BETTER for the security stance than any cloud hop), and the app
needs zero code changes because both ends just see a folder. Drive can stay
in the picture as cloud durability by having ONE side (e.g. desktop, via
rclone cron, or a machine with the official client) mirror the same folder
up. Phone-side cadence in "sync" schedule mode: 15-min background worker +
on-open pull + on-close push.

## Web vs desktop interface

The want: view/edit the record on a big screen; eventually maybe capture.

**Security stance (hard constraint, Jim):** if we cannot be fully sure that
trackers or bad actors couldn't use the user's browser context to estimate or
access their data, we are obligated to a desktop isolated app with
transparent code. Data security is uncompromisable; convenience never
outranks it.

Honest assessment of a hosted web app against that bar: it fails.
- A hosted page means our server sees data (or at minimum traffic patterns);
  browser extensions can read the DOM of any page; XSS/supply-chain risk on
  every dependency; the browser profile itself (history, service workers,
  storage) leaks existence-and-usage metadata even with E2E encryption.
- E2E-encrypted web apps still serve the JS that does the decrypting — a
  malicious or compelled server update can exfiltrate silently. "Trust us
  per-pageload" is the actual security model of the web.

Therefore: **local desktop app, file-first, no server.**
- The desktop app reads/writes THE SAME backup folder (already synced by
  Drive/Syncthing/whatever). No accounts, no network of ours, nothing to
  breach centrally. Sync remains the user's own channel.
- It embeds the same merge engine (port of the data.json merge + identity
  keys). Both sides append; merge reconciles; tombstones propagate. This is
  the bidirectional sync mechanism — not a protocol, a shared file contract.
- Transparent code: open-source the desktop client; reproducible builds if we
  can. Kotlin Multiplatform (Compose Desktop) lets us REUSE domain code
  (merge, period math, codecs) rather than reimplementing it — strongly
  preferred over an Electron rewrite, and no Chromium surface.
- If a "web-ish" experience is ever wanted, the acceptable form is the
  desktop app serving ITSELF on localhost only — never a hosted origin.

## Sequencing (when we get there)

1. Frontmatter + friendlier note/quick-note export shapes (small, pure win).
2. Standing-note write-back ingestion (bounded bidirectionality, append-only).
3. Document the Syncthing/FolderSync path for Dropbox users.
4. Desktop (Compose Multiplatform) viewer first — read-only data views over
   the backup folder; editing/capture later, through the merge engine.
5. WebDAV transport only if demand is real.
