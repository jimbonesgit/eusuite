# Encrypted rooms — decisions (2026-10-22, revised 2026-10-29; not built)

**Decided with Jim:** encryption is chosen **per room**, not per record or per cabinet.

- Rooms are already physically separate (a room folder is the sole record of its room), so a room is the natural encryption boundary. Cabinets live inside one record and cannot be kept apart cleanly.
- Sensitive things go in an encrypted room. Things meant to be read by Obsidian or other tools go in an unencrypted room or the main record. Windows onto an encrypted room still work inside eumeter.
- The main record stays unencrypted for now, so the Obsidian-readable markdown keeps working. It should **eventually** be encryptable too; how is not yet clear, so it stays deferred.

## Rollout — manual only, earned trust

The data-loss stakes are high (a lost key is a lost room; backups are ciphertext too), so:

1. **Nothing encrypts automatically.** A room is encrypted only when the person switches it on by hand for that room.
2. **First use is in unimportant private rooms**, with rigorous tests: sync both ways, quick sync and Full checks, journal segments, conflicts, backup restore, key loss and recovery.
3. **Encryption by default is considered only once it is highly trusted.**

## Roles — three apps, three jobs

- **eumeter** does the cipher work. It encrypts each file of an encrypted room as it writes the room folder, and decrypts on read. Merging stays on-device, unchanged. It writes **no** plaintext projections (standing-notes/*.md, quick-notes/) for an encrypted room. eumeter can **lock** a room itself (by hand, on leaving, or on a timeout) and then forgets the key. It can never open a locked room on its own; it asks eulock.
- **eulock** (new; the old accessibility/notification/usage helper is now **euhome**) is **mainly for keys**: it stores room keys, unlocks a room (PIN / fingerprint / passphrase) and hands eumeter that room's key over a signature-only seam, keeps the recovery phrase, makes and reads invitation QR codes, and rotates a room's key when a member is removed. It has **no special access** (no accessibility, no notification or usage access, no internet). It exists on **phone and desktop**, built as one job.
- **eusync** never holds a key. It carries ciphertext like any other file. Its sync history cannot name what changed in an encrypted room ("3 changes in Private").

Keeping keys out of eusync means the only networked app can never read an encrypted room. Keeping keys out of euhome keeps the most-reviewed, most-privileged helper separate from custody.

## Shape

- **Encrypt at the folder, not at upload:** the room folder on disk holds only ciphertext. This also covers the phone's shared-storage folder (Documents/…), which file managers and broad-storage apps can read today. Drive only ever holds ciphertext.
- **Journals:** encrypted per line (authenticated), so quick sync still appends and carries only what changed, and a damaged line fails visibly instead of decoding to garbage.
- **Primitives:** AES-GCM from the platform (no new dependency). Deriving a key from a typed passphrase properly wants Argon2, which is a dependency, so ask before adding it.
- **Keys:** one key per room. Shared rooms hand the key over once at invitation (QR code or passphrase, in person). Removing a member means rotating the key and re-encrypting the room. Rotation protects what comes after; it cannot take back what a former member already saw.
- **Recovery:** a lost key is a lost room, by design. Android deletes keystore keys when eulock is uninstalled, so the written-down recovery phrase is the only way back. It is **required before the first encrypted room exists**, with plain warnings.

## Open

- Desktop key custody: system keyring (Secret Service / GNOME Keyring) vs a passphrase on each open.
- Main-record encryption (see above).

Until this is built and trusted, eumeter must keep advising against putting truly sensitive content in any record.
