# eufiles beside GNOME's Files (Nautilus 50.2)

2026-11-30. Jim: "see how gnome's files works. study it closely and get ux and backend optimizations and
improvements, gnome files still is more elegant than eufiles for many things … eufiles in principle could do all of
it and more … no excuse for weakness." With it, three named pains: idle memory, a slow start "sometimes", and copying
the current location.

How it was studied: Nautilus 50.2.2 started in a private headless GNOME Shell on the same test folders (a 20,000-file
folder, 300 photos, nested projects) — there it drew its window, sidebar and path bar but never its folder contents
(no localsearch or GPU in that sandbox), so the comparison rests mostly on its own UI definitions, read from the binary's resources
(`gresource extract /usr/bin/nautilus /org/gnome/nautilus/shortcuts-dialog.ui`, the path bar and folder menus,
the properties window); its loading and thumbnail behaviour from what it does on screen and in `~/.cache/thumbnails`.

## 1. The numbers (eufiles, before → after)

Same machine, same private test home, same steps (start with the 20,000-file folder's tab restored; Pictures as a
list; Pictures as a grid scrolled through 300 photos; the 20,000-file folder; then 90 s untouched). RSS = resident
memory, PSS = its fair share of shared pages.

| Moment | before RSS / PSS | after RSS / PSS |
|---|---|---|
| Started, 20,000-file folder restored | 363 / 289 MB | 329 / 268 MB |
| Pictures (list) | 292 / 218 MB | 346 / 285 MB |
| Pictures (grid, 300 photos scrolled) | 323 / 249 MB | 403 / 342 MB |
| The 20,000-file folder | 449 / 375 MB | 402 / 341 MB |
| **Left alone 90 s** | **457 / 367 MB** | **271 / 210 MB** |
| Left alone 120 s | — | 271 / 209 MB |

Idle is what Jim named: **−186 MB resident (−41 %)**. Where it was: the Java heap itself was ~25 MB used of
42 MB committed; metaspace ~49 MB; the rest native, most of it glibc malloc arenas holding memory Skia, AWT and the JIT
had already freed (`jcmd <pid> System.trim_native_heap` on the old build: 346 → 289 MB at once). In use, the grid's
peak is higher than before: the thumbnails are now also written to the shared cache (PNG encoding), and that
transient is given back within half a minute.

Start (the same machine under a parallel Gradle build, the 20,000-file tab restored; window = mapped on screen):

| | before | after |
|---|---|---|
| Cold (eufiles' files evicted from the page cache) | window 3.09 s, CPU 6.6 s | window 2.88 s, CPU 6.0 s |
| Warm (two runs each) | 2.49 / 2.53 s, CPU 6.9 / 6.6 s | 2.41 / 2.43 s, CPU 6.0 / 5.8 s |

On a quiet machine earlier the same day the old build mapped its window in 1.08 s warm and showed the 20,000 files by
≈1.9 s. "Sometimes slow" is mostly the machine: a JVM program's start is CPU-bound class loading and JIT, and it
doubles when the laptop is busy or its pages were swapped out (swap was 7 of 7 GB full on 2026-11-30). What eufiles
itself added on top — the full walk of every linked folder, the backup and the publishing to the eumeter folder, all at
start — now waits until the window and its folder are up. The rest is the shared runtime's work (one class-data
archive: docs/SHARED_RUNTIME.md).

## 2. Side by side

| | GNOME's Files | eufiles before | eufiles now |
|---|---|---|---|
| Path bar | Crumbs; Ctrl+L, a click on the empty end, or typing `/` or `~` turns it into a location entry in the same place; Escape or a click elsewhere turns it back; Tab completes; "Copy Location" in the folder menu | Ctrl+L opened a tall outlined "Go to" field under the header (everything below jumped down ~24 px); it stayed until Escape, Enter or its ✕; "Copy this folder's path" sat behind "More…" | **Fixed.** One quiet row at one height (`PathBar`, Crumbs.kt): crumbs or the path as text, whole path picked so Ctrl+L, Ctrl+C copies; goes back by itself the moment the focus leaves; `/`, `~`, Tab completion; right-click a crumb or the bar → Copy location / Open in new tab / Edit location; **Ctrl+Shift+C** copies the folder's location; "Copy location" top-level in the folder's right-click menu |
| Name order | Natural ("photo-2" before "photo-10") | Plain text order ("photo-1, photo-10, photo-100, photo-101…") | **Fixed.** `NaturalNames` (ListColumns.kt), no allocation per comparison; also the secondary order under Size and Type |
| Following a folder | File monitors (inotify): changes appear at once | The folder's modified time looked at every 2 s per folder on screen; a file written in place (size, time) stayed stale until a reload | **Fixed.** `FilesHost.watch` + `FolderWatch` (inotify through WatchService): at once, nothing done while nothing changes; bursts folded to one look a second; network places (gvfs) keep the 2 s look |
| Thumbnails | Thumbnailer programs for every kind (videos, PDFs, fonts, WebP/HEIC), saved in `~/.cache/thumbnails` and shared | Read that cache; drew JPEG/PNG itself and kept nothing; a video or PDF never shown in GNOME's Files had no picture | **Fixed.** `SystemThumbs`: the same `/usr/share/thumbnailers` programs, and everything made is saved to the shared cache with Thumb::URI/MTime (GNOME's Files reuses it, eufiles' next start skips the decode) |
| Thumbnail memory | Bounded caches | Up to 240 decoded pictures of any size (system "large"/"x-large" thumbnails kept at 256–1024 px) for the life of the program | **Fixed.** 24 MB budget by weight; pictures kept at the size shown |
| Keyboard | See `shortcuts-dialog.ui` | Most of GNOME's set already (Ctrl+L/H/D/I/S/1/2/±/0, F2, Shift+Del, Alt+arrows, Ctrl+Shift+I/N, Ctrl+Z/Y) | **Added** Ctrl+Shift+C, `/`, `~`, Ctrl+Enter (folder in a new tab), Alt+Enter (details), Alt+Down (into the folder), Shift+F10 / Menu (the menu of what is picked), Ctrl+. (terminal here) |
| F2 rename | Name picked without its extension; "x.tar.gz" picks "x" | Picked "x.tar" | **Fixed** (`stemEnd`) |
| Start | GTK app, window at once, folder fills in batches | Window ≈1.1 s warm; every linked folder walked (and backed up, and published) at once beside the first listing | **Changed.** The walk waits 4 s (the folder in view first); GNOME stars' copy waits 2 s; the side list's lookers-out slow to 10 s while no eufiles window is in use |
| Idle memory | ~ (GTK, C) | ~350 MB resident idle after use, of which the Java heap was ~25 MB; glibc's malloc arenas held freed memory | **Changed.** `-XX:TrimNativeHeapInterval=30000` (memory given back every 30 s), fewer JIT/GC threads; see §1 |
| Standing in for the other | Holds `org.freedesktop.FileManager1` on the session bus (every program's "Show in folder", ShowItems/ShowFolders/ShowItemProperties) and is the default for `inode/directory` | Could be made the default for folders by hand (`xdg-mime`); "Show in folder" always went to GNOME's Files | **Added 2026-12-17, off until turned on** (Jim: "fully capable replacement, not turned on yet but capable"). Settings › This computer's file manager: the default for folders (the one before kept and put back), the bus name while eufiles runs (GNOME's Files asked to close once, then queued behind eufiles), a service file in `~/.local/share/dbus-1/services` so the bus starts eufiles windowless for a call (`SystemFiles.kt`, `SystemFilesTest` on a private bus, `RevealTest`). ShowItemProperties picks the file: eufiles has no separate properties window. Still GNOME's: the file chooser inside other programs (the portal) and the desktop icons |
| Rubber band, undo/redo, trash with undo, batch rename, select matching, invert selection, zoom, list/grid, columns, Open With, compress, permissions, bookmarks shared with GNOME, starred, recent | yes | yes (earlier rounds) | — |

Also fixed on the way: in an empty folder the list's column headings lay over "Nothing here" (they are left out when
there is nothing to sort, as GNOME's empty page has none).

## 3. What GNOME's Files still does better (not done this round)

Done since (2026-12-06; compiled and unit-tested, never on a screen; docs/FILES_ROADMAP.md §9.2–9.3 has each in full):
~~Move to… / Copy to… with a folder chooser~~ (a row's and the selection's menu; the window's `Paster` does the putting,
so its ask, progress and Undo are the paste's), ~~Remove from Recent~~ (out of eufiles' list only, said on the row, with
Undo; the system's list and the file are untouched), ~~a tab's own menu~~ (Duplicate, Close, Close other tabs, before
"Move to <app>"), ~~search by kind and by date~~ (chips under the search field; GNOME's "What" and "When", without its
"last opened", which no host here can tell).

- **Loading in batches.** GNOME's Files shows a huge folder's first hundred files while it reads the rest; eufiles
  reads the whole folder (20,000 files ≈ 0.6 s here) and then shows it. `FilesHost.list` would need to stream.
- **Rename in place.** GNOME's Files renames in a small popover at the file; eufiles uses a dialog (same picking).
- **Properties.** GNOME's adds created/accessed times, free space of the drive, the default app ("Open With"
  choice), and media/document details from extensions; eufiles shows path, kind, size, modified, permissions,
  where else it is kept.
- **Spring-loaded folders.** Holding a drag over a folder opens it in GNOME's Files.
- **Indexed search** (localsearch/tracker) across the home folder; eufiles walks (and can search contents).
- **Ctrl+M** in GNOME's Files makes a link to the copied item (Ctrl+Shift+M: to the selected one); eufiles' Ctrl+M
  links the selected one. Left as it is: changing what a key already does is Jim's call.
- **Memory floor.** A JVM + Skia program still rests at a few hundred MB; GTK's floor is lower. The family's shared
  runtime (docs/SHARED_RUNTIME.md: one runtime, one class-data archive, one process for the offline apps) is where
  the rest is won; nothing here works against it (the flags are per app, the code is the app's).

## 4. What eufiles does that GNOME's Files doesn't

- **Rooms and eumeter's record** as places: cabinets, rooms, notes as readable copies; deleting a room or cabinet
  is asked of eumeter (docs/EUFILES_RECORD_OPS.md).
- **The family's tabs**: a folder's tab moves into any family app's strip and back (docs/SHARED_TABS.md §13).
- **Split view** (F3), which GNOME's Files removed.
- **Every device's folders**: linked folders' lists shared through the eumeter folder; "Also on the phone",
  "In your eumeter backup"; backups with versions; restore.
- **Inside archives** as folders (zip, tar…), without extracting first.
- **Duplicates**, search inside file contents without an indexer, select-matching, batch rename, templates.
- **An arranged grid**: drag tiles where you want them, per folder; list or grid per folder.
- Bookmarks before places, thin dividers, double-click by default, resizable columns with the modified time
  (Jim's earlier choices), GNOME's own bookmarks and stars read and edited in place.
