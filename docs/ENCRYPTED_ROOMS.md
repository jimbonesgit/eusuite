# Encrypted rooms — decision (2026-10-22, not built)

**Decided with Jim:** encryption is chosen **per room**, not per record or per cabinet.

- Rooms are already physically separate (a room folder is the sole record of its room), so a room is the natural encryption boundary. Cabinets live inside one record and cannot be kept apart cleanly.
- Sensitive things go in an encrypted room. Things meant to be read by Obsidian or other tools go in an unencrypted room or the main record. Windows onto an encrypted room still work inside eumeter.
- The main record stays unencrypted by default, so the Obsidian-readable markdown keeps working. Whether the main record itself can be encrypted is left open.

## Shape

- **Where:** eumeter and eusync encrypt each file of an encrypted room before eusync uploads it and decrypt after download. Drive only ever holds ciphertext. Merging stays on-device, unchanged.
- **Journals:** encrypted per line, so quick sync still appends and carries only what changed.
- **Change detection:** eusync tracks plaintext hashes locally (FileState), never ciphertext hashes from Drive.
- **Keys:** one key per room. Shared rooms hand the key over once at invitation (QR code or passphrase, in person). Removing a member means rotating the key and re-encrypting the room.
- **Readable projections** (standing-notes/*.md, quick-notes/) are not written in plaintext for an encrypted room.
- **Recovery:** a lost key is a lost room, by design. A written-down recovery phrase and plain warnings are required before this ships.

Until this is built, eumeter must keep advising against putting truly sensitive content in any record.
