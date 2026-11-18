# eulock protects the family's data (design, 2026-11-18)

Jim, 2026-11-18: "want an easy way for eulock to secure the record and
phone etc. … a backup system for all eu apps, eumeter being the main
priority … eumessages and such too … opt in to any specific apps and ask
again if a new one is installed, enable but don't force blanket accept …
easy to add new ones. eusync and eulock of course work tightly together."

This builds on [EULOCK.md](EULOCK.md). Its rules stand: never forced,
manual until trusted, eusync never holds a content key, a lost key is lost
data. Nothing here is built yet.

## 1. What "protect" means here

There are two different things, and they shouldn't be confused:

1. **Sealed backups** (proposed first). eulock keeps encrypted, versioned
   copies of each protected app's data, sealed with the key behind the
   24 words.
   - A lost phone, a broken laptop, a bad sync or a mistaken delete can then
     be undone, on any device, with the 24 words.
   - Nothing about how the apps work changes.
2. **Sealed at rest and in transit**: the data itself encrypted where it
   lives and wherever eusync carries it. That is EULOCK.md's encrypted rooms
   and sealed carry folders, already planned room by room and app by app.
   - For the main record it would also lock out the person's own tools that
     read it (desktop, Obsidian, plain files). It stays a later, per-room
     choice.

## 2. Sealed backups

- **eulock › Protect**: a list of the family apps installed on this device,
  each with a switch. Every switch starts off; there is no "protect
  everything" without seeing the list.
  - When a new family app is installed, eulock shows it at the top of the
    list as "New: not protected yet" the next time it is opened.
  - eulock never interrupts another app, and no other app prompts.
- **What each app gives**: a `backup` offer on its family door (phone seam,
  desktop socket) that returns its own export.
  - **eumeter**: the record (data.json, journals, rooms, cabinets, sealed use
    files), streamed rather than read whole into memory (data.json is
    around 12 MB, and a whole copy in memory has crashed the phone before).
  - **eumessages**: its database export.
  - **euweather**: places, settings and history.
  - **eulock**: its vault already is sealed and carried.

  An app with no `backup` offer shows as "can't be protected yet".
- **Sealing**: each backup is sealed with a key derived from the vault (the
  24 words), using eulock-core's existing sealing. eusync carries only the
  sealed files and can't open them.
- **Where**:
  - In `<record>/eusuite/eulock/backups/<app>/<device>/<date>.sealed`,
    carried by eusync like every carry file (EUSUITE.md).
  - And/or in a folder the person picks, such as a USB stick or a second
    cloud.
- **Versions**: daily for the last week, weekly for a month, monthly for a
  year, adjustable. Backups are cut into pieces so unchanged parts aren't
  sent again.
- **Restore**: on a new device, enter the 24 words in eulock, choose an app
  and a date, and it is handed to the app through its family door, so the
  app writes its own data.
  - eumeter restores into a new folder, never over the live record, and the
    person then chooses it.
- **Tells the truth**: each app's row says when it was last protected and
  where. If a backup fails, the row says so plainly the next time eulock is
  opened, and eulock's tray icon on the desktop shows it.

## 3. Stages

| Stage | What |
|---|---|
| P1 | eulock › Protect, eumeter's `backup` offer (streamed), sealed backups to a picked folder, restore into a new folder |
| P2 | Backups carried in `eusuite/eulock/backups` by eusync; versions kept by the schedule above |
| P3 | `backup` offers in eumessages, euweather, eufiles, eusync (settings, without its tokens) |
| P4 | Sealed carry for eumessages; encrypted rooms (EULOCK.md) |

## 4. Decision for Jim

1. Do sealed backups first (recommended) and leave at-rest encryption of the
   main record for later, per room? Or did "secure the record" mean
   encrypting the record itself now?
