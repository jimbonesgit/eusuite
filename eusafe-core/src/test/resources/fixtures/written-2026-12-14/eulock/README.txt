eusafe — an encrypted vault
===========================

This folder holds an eusafe vault: passwords, one-time codes and other
secrets, encrypted with a key that only the 24-word recovery phrase can
rebuild. Without the phrase it cannot be read by anyone, including us.

TO RECOVER, you need only two things:
  1. your 24-word recovery phrase, and
  2. the files in vault/ (any that survive — each device wrote its own).

Easiest: install eusafe on any phone or computer, choose
"I have a recovery phrase", point it at this folder and type the words.

Without eusafe: any computer with Java 11 or newer can run the
single-file recovery program Recover.java from eusafe's source
(eusafe-core/recovery/Recover.java):

    java Recover.java /path/to/this/eulock

It asks for the phrase and prints every entry.

PLEASE DON'T edit, rename or delete files here. Each device only ever
adds to its own file; nothing is lost by keeping old ones.

Format, for the record: each line of a vault/*.eulock file is
  EL1 <keyId> <base64(nonce[12] | AES-256-GCM ciphertext | tag[16])>
with associated data "EL1 <keyId>". The key is HKDF-SHA256 of the
phrase's 32 bytes (BIP39, English list) with salt "eulock/v1" and info
"vault-key"; keyId is the hex of 8 bytes with info "key-id".
