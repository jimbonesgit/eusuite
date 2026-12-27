package com.eumeter.keys.core

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom

/**
 * The vault folder, as it sits in the person's synced folder:
 *
 *   eusafe/
 *     eulock.json          plain: {"kind":"eulock-vault","format":1,"keyId":"…","created":…}
 *     README.txt           plain: what this is and how to recover it
 *     vault/
 *       <deviceId>.eulock  one per device that ever wrote — sealed lines only
 *
 * RECOVERY NEEDS ONLY THE PHRASE AND WHATEVER .eulock FILES SURVIVE. Nothing
 * else (not eulock.json, not any device) holds anything needed to read them.
 *
 * Every device appends only to its own file, so two devices never write the
 * same file and a sync tool never has to choose between copies. Conflict
 * copies a sync tool makes anyway ("abc (1).eulock") are read too: the same
 * version seen twice is the same version.
 */
object Layout {
    const val DIR = "eulock"
    const val HEADER = "eulock.json"
    const val README = "README.txt"
    const val VAULT = "vault"
    /** The sealed files kept with entries ([Blob]), one each, beside [VAULT]: `files/<id>.eufile`. */
    const val FILES = "files"
    /**
     * An unsaved editor put away when the vault locked ([ParkedEditor]):
     * sealed, in a device's PRIVATE copy only — never written to the synced folder.
     */
    const val DRAFT = "unsaved-editor"
    const val EXT = ".eulock"
    const val FORMAT = 1
    /**
     * THE MOST RUBBISH ONE FILE IS READ FOR (2026-12-25, docs/EUSAFE.md §14.48, §14.51), in `vault/` and in a
     * collection alike: 32 MB and 100,000 lines OF WHAT DOES NOT OPEN ([LineTake]). Lines that open are not counted: a
     * device's honest file may hold any number (a few large imports make tens of thousands), and every other device
     * reads them all. Without a ceiling the holder of the folder chose how much every device reads at each look.
     */
    const val MAX_FILE_BYTES = 32L * 1024 * 1024
    const val MAX_FILE_LINES = 100_000

    fun ownFile(deviceId: String) = "$deviceId$EXT"

    fun isVaultFile(name: String) = !name.startsWith(".") && name.contains(EXT)

    data class Header(val format: Int, val keyId: String?)

    fun header(keyId: String, created: Long): String =
        JSONObject().put("kind", "eulock-vault").put("format", FORMAT).put("keyId", keyId).put("created", created)
            .toString(2) + "\n"

    fun parseHeader(text: String?): Header? = runCatching {
        val o = JSONObject(text ?: return null)
        if (o.optString("kind") != "eulock-vault") return null
        Header(o.optInt("format", 0), o.optString("keyId").takeIf { it.isNotBlank() })
    }.getOrNull()

    /** Whose lines a folder's files hold ([keyIds]), and whether any is of a later format: each file looked through line by line, never held. */
    class Ids(val keyIds: Set<String>, val later: Boolean)
    fun idsIn(f: VaultFolder): Ids {
        val ids = sortedSetOf<String>(); var later = false
        for (n in f.vaultFiles()) LineTake.scan(f.openVault(n)) { l -> if (ids.size < 100) Seal.keyIdOf(l)?.let { ids += it }; if (!later && Seal.newerFormatOf(l) != null) later = true; true }
        return Ids(ids, later)
    }

    val README_TEXT = """
        eusafe — an encrypted vault
        ===========================

        This folder holds an eusafe vault: passwords, one-time codes and other
        secrets, encrypted with a key that only the 24-word recovery phrase can
        rebuild. Without the phrase it cannot be read by anyone, including us.

        TO RECOVER, you need only two things:
          1. your 24-word recovery phrase, and
          2. the files in vault/ (any that survive — each device wrote its own),
             and, for files kept with entries, the sealed files in files/;
             what you share with other people, and they with you, is in shared/.

        Easiest: install eusafe on any phone or computer, choose
        "I have a recovery phrase", point it at this folder and type the words.

        Without eusafe: any computer with Java 11 or newer can run the
        single-file recovery program Recover.java from eusafe's source
        (eusafe-core/recovery/Recover.java):

            java Recover.java /path/to/this/eulock

        It asks for the phrase and prints every entry. Files kept with entries
        are named, and written out (unencrypted) only when you ask:

            java Recover.java /path/to/this/eulock --files /an/empty/folder

        PLEASE DON'T edit, rename or delete files here. Each device only ever
        adds to its own file; nothing is lost by keeping old ones.

        Format, for the record: each line of a vault/*.eulock file is
          EL1 <keyId> <base64(nonce[12] | AES-256-GCM ciphertext | tag[16])>
        with associated data "EL1 <keyId>". The key is HKDF-SHA256 of the
        phrase's 32 bytes (BIP39, English list) with salt "eulock/v1" and info
        "vault-key"; keyId is the hex of 8 bytes with info "key-id".
        files/<id>.eufile is one file kept with an entry, sealed in pieces with
        a key of its own that its entry's line holds (docs/EUSAFE_FORMAT.md §15).
    """.trimIndent() + "\n"
}

/** The eusafe/ directory, wherever it lives (a plain folder, or Android's SAF). */
interface VaultFolder {
    val label: String
    fun readText(name: String): String?
    fun writeText(name: String, text: String)
    fun vaultFiles(): List<String>
    fun readVault(name: String): String?
    /** `vault/<name>` from its start, to be read line by line and never held whole ([LineTake]); null when it is not there. The caller closes it. */
    fun openVault(name: String): java.io.InputStream? = readVault(name)?.byteInputStream()
    /** How long `vault/<name>` is, in bytes, WITHOUT reading it; -1 where the folder cannot say (it is then judged once read). */
    fun vaultSize(name: String): Long = -1
    /** Replace the whole file (atomically where the platform allows). */
    fun writeVault(name: String, text: String)
    /** Remove a [writeText] file (a missing one is fine). */
    fun deleteText(name: String) = writeText(name, "")
    /** Remove a vault file that holds nothing ([VaultSession]'s own file after a first save that was cut short). */
    fun deleteVault(name: String) = writeVault(name, "")
    /** Whether [deleteVault] takes the file away; false where it can only be emptied (a folder chosen through Android). */
    val removes: Boolean get() = false
    /** Add one line, durably. */
    fun appendVault(name: String, line: String) = appendVaultLines(name, listOf(line))

    /** Add several lines in one write, durably. */
    fun appendVaultLines(name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        val now = readVault(name).orEmpty()
        writeVault(name, now + (if (now.isEmpty() || now.endsWith("\n")) "" else "\n") + lines.joinToString("\n", postfix = "\n"))
    }

    /**
     * [f] while no other eusafe on this device is inside this for the same [what] ([OneWriter]); it is told whether that is
     * certain. For the device's OWN copy, whose folder has a file for it: never asked of the synced folder. [SENDING] may be
     * held around [WRITING], never the other way round.
     */
    fun <T> alone(what: String, f: (sure: Boolean) -> T): T = f(true)
    companion object {
        /** Around every reading of a file of this copy that ends in writing it, and around every save. */
        const val WRITING = ".writing"
        /** Around the sending of this device's own files to a folder (which may be slow: so no save waits for it to be written). */
        const val SENDING = ".sending"
    }

    // ---- sealed files (files/, 2026-12-15) ----------------------------------------

    /** One file in `files/`: its name there, its length, when it was last written (ms; 0 where the folder cannot say). */
    class BlobInfo(val name: String, val size: Long, val modified: Long)

    /** Everything in `files/`, whatever its name (a blob, something left by a write that never finished, a stranger). */
    fun blobs(): List<BlobInfo> = emptyList()
    /** The bytes of `files/<name>`; null when it is not there. The caller closes it. */
    fun openBlob(name: String): java.io.InputStream? = null
    /** Make `files/<name>` from what [write] writes: whole or not there, where the folder can promise that. */
    fun writeBlob(name: String, write: (java.io.OutputStream) -> Unit) { throw java.io.IOException("this folder cannot hold files") }
    fun deleteBlob(name: String) {}

    // ---- shared collections (shared/<cid>/, 2026-12-15; docs/EUSAFE_FORMAT.md §19.1) ----

    /** The collections this folder holds a directory for (an empty directory counts: it asks to be filled). */
    fun shareIds(): List<String> = emptyList()
    fun shareFiles(cid: String): List<String> = emptyList()
    fun readShare(cid: String, name: String): String? = null
    /** As [openVault], for `shared/<cid>/<name>`. */
    fun openShare(cid: String, name: String): java.io.InputStream? = readShare(cid, name)?.byteInputStream()
    /** As [vaultSize], for `shared/<cid>/<name>`. */
    fun shareSize(cid: String, name: String): Long = -1
    fun writeShare(cid: String, name: String, text: String) { throw java.io.IOException("this folder cannot hold shared collections") }
    /** Remove one file of a collection (what [OneWriter] put beside this device's own, once it is in it): a device's own copy only. */
    fun deleteShare(cid: String, name: String) { throw java.io.IOException("this folder cannot remove a shared collection's file") }
    /** Take a collection's directory off this folder, whole ([VaultSession.travel]: a device's own copy only). */
    fun dropShare(cid: String) { throw java.io.IOException("this folder cannot drop a shared collection") }
    fun appendShare(cid: String, name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        val now = readShare(cid, name).orEmpty()
        writeShare(cid, name, now + (if (now.isEmpty() || now.endsWith("\n")) "" else "\n") + lines.joinToString("\n", postfix = "\n"))
    }
}

/** A plain directory: the desktop's folder, and every device's private copy. */
class FileFolder(val root: File, override val label: String = root.path) : VaultFolder {
    private val vaultDir get() = File(root, Layout.VAULT)

    override fun <T> alone(what: String, f: (sure: Boolean) -> T): T = OneWriter.held(File(root, what), f = f)

    override fun readText(name: String): String? = File(root, name).takeIf { it.isFile }?.readText()

    override fun writeText(name: String, text: String) { root.mkdirs(); atomicWrite(File(root, name), text) }

    override fun deleteText(name: String) { File(root, name).delete() }

    override fun vaultFiles(): List<String> =
        vaultDir.listFiles()?.filter { it.isFile && Layout.isVaultFile(it.name) }?.map { it.name }?.sorted().orEmpty()

    override fun readVault(name: String): String? = File(vaultDir, name).takeIf { it.isFile }?.readText()

    override fun openVault(name: String): java.io.InputStream? = File(vaultDir, name).takeIf { it.isFile }?.inputStream()

    override fun vaultSize(name: String): Long = File(vaultDir, name).takeIf { it.isFile }?.length() ?: -1

    override fun writeVault(name: String, text: String) { vaultDir.mkdirs(); atomicWrite(File(vaultDir, name), text) }

    override val removes get() = true
    override fun deleteVault(name: String) { File(vaultDir, name).delete() }

    /** Appended and flushed to the disk; a torn last line gets its newline first (eu-common's SafeFile). */
    override fun appendVaultLines(name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        com.eumeter.common.SafeFile.appendLines(File(vaultDir, name), lines)
    }

    private val filesDir get() = File(root, Layout.FILES)

    override fun blobs(): List<VaultFolder.BlobInfo> =
        filesDir.listFiles()?.filter { it.isFile }?.map { VaultFolder.BlobInfo(it.name, it.length(), it.lastModified()) }?.sortedBy { it.name }.orEmpty()

    override fun openBlob(name: String): java.io.InputStream? = File(filesDir, name).takeIf { it.isFile }?.let { java.io.FileInputStream(it) }

    /** The family's safe write, streamed: `.<name>.part` beside it, flushed, moved over, the folder flushed. */
    override fun writeBlob(name: String, write: (java.io.OutputStream) -> Unit) {
        filesDir.mkdirs()
        com.eumeter.common.SafeFile.writeStream(File(filesDir, name), body = write)
    }

    override fun deleteBlob(name: String) { File(filesDir, name).delete() }

    private fun shareDir(cid: String): File { require(Sharing.isCid(cid)); return File(File(root, Sharing.DIR), cid) }
    override fun shareIds(): List<String> = File(root, Sharing.DIR).listFiles()?.filter { it.isDirectory && Sharing.isCid(it.name) }?.map { it.name }?.sorted().orEmpty()
    override fun shareFiles(cid: String): List<String> = shareDir(cid).listFiles()?.filter { it.isFile && Sharing.isShareFile(it.name) }?.map { it.name }?.sorted().orEmpty()
    override fun readShare(cid: String, name: String): String? = File(shareDir(cid), name).takeIf { it.isFile }?.readText()
    override fun openShare(cid: String, name: String): java.io.InputStream? = File(shareDir(cid), name).takeIf { it.isFile }?.inputStream()
    override fun shareSize(cid: String, name: String): Long = File(shareDir(cid), name).takeIf { it.isFile }?.length() ?: -1
    override fun writeShare(cid: String, name: String, text: String) { shareDir(cid).mkdirs(); atomicWrite(File(shareDir(cid), name), text) }
    override fun deleteShare(cid: String, name: String) { File(shareDir(cid), name).delete() }
    override fun dropShare(cid: String) { shareDir(cid).let { if (it.exists() && !it.deleteRecursively()) throw java.io.IOException("the collection's files could not be removed") } }
    override fun appendShare(cid: String, name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        shareDir(cid).mkdirs()
        com.eumeter.common.SafeFile.appendLines(File(shareDir(cid), name), lines)
    }

    /** The family's safe write (eu-common): temp `.<name>.part` — a dot-name, so [Layout.isVaultFile] never lists it. */
    private fun atomicWrite(target: File, text: String) = com.eumeter.common.SafeFile.writeText(target, text)
}

/** Every version of one entry, oldest first; the last is the entry. */
class EntryHistory(
    val uid: String, val versions: List<EntryVersion>,
    /** The shared collection this entry is in ([Sharing]); null for an entry of the vault itself. */
    val share: String? = null,
) {
    val current: EntryVersion get() = versions.last()
    val deleted: Boolean get() = current.deleted
    /** WHERE this entry is: its collection's id, or [VaultSession.VAULT] for the vault itself. An entry is (place, id), never the id alone. */
    val place: String get() = share ?: VaultSession.VAULT
    /** The entry's files, from every version's word together ([FileSet]). */
    val fileSet: FileSet by lazy { if (share != null) FileSet.EMPTY else FileSet.of(versions) }
    val files: List<FileRef> get() = fileSet.present
    /**
     * The entry's passkeys, from every version's word together ([PasskeySet]). A SHARED ENTRY HAS NONE, AND NO
     * FILES, whatever its lines say (docs/EUSAFE.md §14.12): eusafe writes neither into a collection, so one
     * found there is a member's own making, and would be offered at the site it names.
     */
    val passkeySet: PasskeySet by lazy { if (share != null) PasskeySet.EMPTY else PasskeySet.of(versions) }
    val passkeys: List<Passkey> get() = passkeySet.present
}

class VaultState(
    val entries: List<EntryHistory>,
    /** Plain sentences, one per file with something wrong. Never fatal. */
    val problems: List<String>,
    val maxSeq: Map<String, Long>,
    val versionCount: Int,
    /** Every shared collection this device holds lines of, joined or not ([Shares]). */
    val shares: List<ShareView> = emptyList(),
    /** Entries of collections that are kept out of every list because another place holds their ids: news of its own, never among [problems]. */
    val hidden: List<HiddenEntries> = emptyList(),
    /** Entries that are shown but came out of such a contest without this person having said they are the right ones: never filled, never saved to ([HiddenEntries.Why.UNSURE]). */
    val unsure: Set<String> = emptySet(),
) {
    /** The [hidden] that say somebody wrote entries to stand in for the person's, or to hide them: what home and the fill sheet say. */
    val hiddenNews: List<HiddenEntries> get() = hidden.filter { it.why != HiddenEntries.Why.VAULT }
    /** Kinds that are eusafe's own records, never the person's entries: a site's settings, breach answers, people, collections. */
    private fun inner(kind: String) = Sharing.inner(kind)
    /**
     * THE VAULT'S OWN ENTRIES: those read from its own lines, sealed with its own key. EUSAFE'S OWN RECORDS ARE
     * READ FROM THESE ALONE (docs/EUSAFE.md §14.12): people, what was said of a collection, a site's settings,
     * the breach answers, a password held for a site. What a collection holds is other people's writing.
     */
    val own: List<EntryHistory> by lazy { entries.filter { it.share == null } }
    /** The vault's own entry [uid]; null for none, and for an entry of a collection. */
    fun own(uid: String): EntryHistory? = entry(uid)?.takeIf { it.share == null }
    private val ownLive: List<EntryHistory> get() = own.filter { !it.deleted }
    /** The people this vault's owner knows ([Sharing.KIND_PERSON]), themselves included if they gave a name. */
    val people: List<EntryHistory> get() = ownLive.filter { it.current.kind == Sharing.KIND_PERSON && Shares.personOf(it.current)?.uid == it.uid }
    /** What the owner said of a collection: [Sharing.JOINED], [Sharing.DECLINED], [Sharing.LEFT], or "" (nothing yet). */
    fun shareState(cid: String): String = own("share-$cid")?.takeIf { !it.deleted && it.current.kind == Sharing.KIND_SHARE }?.current?.field(Sharing.F_STATE).orEmpty()
    /** The collections whose entries are among [entries]. */
    val joined: List<ShareView> get() = shares.filter { it.tip != null && shareState(it.cid) == Sharing.JOINED }
    /** Shared WITH this person and not answered yet: news they could not have known. */
    val offered: List<ShareView> get() = shares.filter { it.tip != null && it.member && !it.mine && shareState(it.cid).isEmpty() }
    fun share(cid: String?): ShareView? = shares.firstOrNull { it.cid == cid }
    // (what a device counts of its own sealed files is in [entries] and nowhere else: never among what the vault "holds", LocalSeals)
    val live: List<EntryHistory> get() = entries.filter { !it.deleted && it.current.kind != LocalSeals.KIND && !LocalSeals.isOne(it.uid) }
    val bin: List<EntryHistory> get() = entries.filter { it.deleted }
    /** Deleted entries as a person sees them: a forgotten site's settings are not among them ([sites] has its own page). */
    val binShown: List<EntryHistory> get() = bin.filter { h -> h.versions.none { inner(it.kind) } && movedTo(h) == null }
    /**
     * AN ENTRY THAT WAS MOVED INTO A COLLECTION IS NOT A DELETED ENTRY. Its line in the vault is ended with the
     * word "moved" and the id it has in the collection (this vault's own word: nobody else can write it). While
     * that shared entry is among the person's, the vault's old line is not shown under Deleted: it is the shared
     * entry's earlier history ([before]), and one thing is one row (deleted in the collection, the shared entry
     * is the row under Deleted). Once the shared entry is not among the person's at all (the collection left, or
     * the entry taken back into the vault), it shows under Deleted again, so nothing is ever out of reach.
     */
    fun movedTo(h: EntryHistory): EntryHistory? = h.takeIf { it.share == null && it.deleted }?.current?.json?.optString("moved")?.takeIf { it.isNotEmpty() }
        ?.let { entry(it) }?.takeIf { it.share != null && it.share == movedInto(h) }
    /** What a shared entry was in this vault before it was moved: its history from then. Null for one that was never here. */
    fun before(shared: EntryHistory): EntryHistory? = if (shared.share == null) null else bin.firstOrNull {
        it.share == null && it.current.json.optString("moved") == shared.uid && movedInto(it) == shared.share
    }
    /**
     * WHICH COLLECTION a vault's own "moved" line speaks of (2026-12-25, docs/EUSAFE.md §14.51): the one it names, and
     * where it names none (a released build wrote no "to") the one collection held here, joined or left, in which THIS
     * PERSON signed a version of that entry, as every eusafe does when it moves one. Null: it cannot be said. An entry
     * under the same id in any other collection is somebody's stand-in: never this line's entry, nor this its history.
     */
    private fun movedInto(h: EntryHistory): String? = VaultSession.movedTo(h.current.json) ?: shares.filter { h.current.json.optString("moved") in it.byMe }.singleOrNull()?.cid
    /**
     * What the person keeps and sees as entries, of every kind ([Kinds]): not [made], not a site's settings,
     * and not what is [archived].
     */
    val kept: List<EntryHistory> get() = live.filter { it.current.kind != EntryVersion.KIND_MADE && !inner(it.current.kind) && !it.current.archived }
    /** Put away by the person: out of the lists and never offered for filling, restorable. Not deleted. */
    val archived: List<EntryHistory> get() = live.filter { it.current.archived && !inner(it.current.kind) }
    /** Passwords made for a site and not yet a login ([Made]), newest first. */
    val made: List<EntryHistory> get() = ownLive.filter { it.current.kind == EntryVersion.KIND_MADE && !it.current.archived }.sortedByDescending { it.current.at }
    /** THE ONLY ENTRIES EVER OFFERED AT A LOGIN BOX: logins, not archived. No other kind is filled. */
    val logins: List<EntryHistory> get() = live.filter { it.current.kind == EntryVersion.KIND_LOGIN && !it.current.archived && !(it.share != null && it.uid in unsure) }
    /** Who wrote what a shared entry holds now, by the name this person knows them by; "" where it cannot be said. */
    fun writtenBy(h: EntryHistory): String = share(h.share)?.let { v ->
        val by = h.current.json.optString("by")
        if (by == v.reader) "you" else v.keyLines.values.flatMap { it.members }.firstOrNull { it.eKey == by }?.let(::nameOf)
    }.orEmpty()
    /** How passwords are made per site ([SiteMemory]), the most recently set first. */
    val sites: List<EntryHistory> get() = ownLive.filter { it.current.kind == EntryVersion.KIND_SITE }.sortedByDescending { it.current.at }
    fun entry(uid: String): EntryHistory? = byUid[uid]
    /** (the vault's own entry of an id before a collection's: nothing shared can stand in front of it) */
    private val byUid: Map<String, EntryHistory> by lazy { HashMap<String, EntryHistory>(entries.size * 2).also { m -> for (e in entries) if (e.share == null) m.putIfAbsent(e.uid, e); for (e in entries) m.putIfAbsent(e.uid, e) } }

    /** Who a shared entry is shared with: the collection's other members (empty for an entry of the vault's own, or a collection of one). */
    fun sharedWith(h: EntryHistory): List<Person> = share(h.share)?.others.orEmpty()
    /** The name this vault's owner knows [p] by: their own name for them, else what [p] calls themselves, else three of their words. */
    fun nameOf(p: Person): String = people.firstOrNull { h -> Shares.personOf(h.current)?.eKey == p.eKey }?.current?.title?.takeIf { it.isNotBlank() } ?: p.name.ifBlank { p.words.take(3).joinToString(" ") }
    /** "Ben", "Ben and Cy", "Ben, Cy and 2 more": who [h] is shared with, for a prompt; "" for an entry that is not shared with anyone. */
    fun sharedWithWords(h: EntryHistory): String {
        val n = sharedWith(h).map(::nameOf)
        return when { n.isEmpty() -> ""; n.size == 1 -> n[0]; n.size == 2 -> n[0] + " and " + n[1]; else -> n.take(2).joinToString(", ") + " and ${n.size - 2} more" }
    }

    companion object { val EMPTY = VaultState(emptyList(), emptyList(), emptyMap(), 0) }
}

/**
 * ENTRIES NOT SHOWN BECAUSE TWO PLACES HOLD THEIR IDS (2026-12-25, docs/EUSAFE.md §14.51), one of these per pair of places
 * and not per entry: four hundred made one sentence, not four hundred. Ids are random and never meet by chance.
 */
class HiddenEntries(
    val why: Why,
    /** The collections whose entries of these ids are hidden. */
    val from: List<Place>,
    /** Where the entries shown in their stead are; null: nowhere, neither is shown ([Why.EITHER]), or in the vault itself ([Why.VAULT]). */
    val shownIn: Place?,
    val count: Int,
    /** The names of a few of them. */
    val titles: List<String>,
    /** Their ids, for a look at what each collection holds under them. */
    val ids: List<String> = emptyList(),
) {
    /**
     * A collection as it is named to the person. ITS NAME IS ITS OWNER'S TO CHOOSE, and to change to that of the one it
     * claims from (2026-12-26, §14.54: both sentences and both "Leave" read alike, and the real one was left). So
     * wherever two are told apart it is named with who made it and since when this person is in it, which nobody
     * else can write: [full].
     */
    class Place(val cid: String, val name: String, /** This person made it: they do not leave it, they look at who is in it. */ val mine: Boolean,
                /** "you", or whoever made it as this person knows them. */ val maker: String = "", /** When this person joined it; 0: not known. */ val since: Long = 0) {
        val quoted: String get() = "\u201c" + Shown.name(name.ifBlank { "shared" }) + "\u201d"
        private val day get() = java.time.Instant.ofEpochMilli(since).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let { "%04d/%02d/%02d".format(it.year, it.monthValue, it.dayOfMonth) }
        /** For a button: never the same for two, since who made it is this person's own word for them. */
        val short: String get() = quoted + (if (maker.isEmpty()) "" else ", made by $maker")
        val full: String get() = short + (if (since <= 0) "" else if (mine) ", since $day" else ", joined $day")
    }
    enum class Why {
        /** Nothing this person wrote says which is real: neither is shown. (First in every list: here something of the person's may be out of sight.) */
        EITHER,
        /** Shown, and in doubt: [from], which this person LEFT, claimed them too, and they have not said that these are the right ones. */
        UNSURE,
        /** This vault's own hand (its "moved" line, or a version this person signed) says where they belong: those are shown, the claimant's are not. */
        CLAIMED,
        /** The person's own vault holds the ids: its entries are shown (as when an export that held them was brought in). */
        VAULT,
    }

    private val many = if (count == 1) "1 entry" else "$count entries"
    private val are = if (count == 1) "is" else "are"

    /** What is so, in one sentence. */
    val said: String get() = when (why) {
        Why.UNSURE -> "$many of ${shownIn?.quoted} ${if (count == 1) "was" else "were"} claimed by ${from.joinToString(" and ") { it.quoted }} too, which you left. ${if (count == 1) "It is" else "They are"} shown, and not filled until you say ${if (count == 1) "it is" else "they are"} right."
        Why.CLAIMED -> "$many of ${from.joinToString(" and ") { it.quoted }} $are hidden: ${if (count == 1) "it claims" else "they claim"} to be ${if (count == 1) "one" else "ones"} you keep in ${shownIn?.quoted}. Yours $are shown."
        Why.EITHER -> "$many $are hidden because ${from.joinToString(" and ") { it.quoted }} ${if (from.size == 2) "both" else "all"} claim ${if (count == 1) "it" else "them"}."
        Why.VAULT -> "$many of ${from.joinToString(" and ") { it.quoted }} $are hidden because your own vault holds ${if (count == 1) "it" else "them"}. Yours $are shown."
    }

    /** What it means and what ends it. */
    val whatToDo: String get() {
        val leave = from.filter { !it.mine }
        return when (why) {
            Why.UNSURE -> "One of the two collections was somebody's stand-in for the other, and eusafe cannot tell which: look at who made each, and at what they hold. If you left the wrong one, join it again. " +
                "Until you say these are right, eusafe offers them nowhere and saves nothing into them, so that a password you change cannot go to the wrong people."
            Why.CLAIMED -> "This does not happen by chance: someone in ${from.joinToString(" or ") { it.quoted }} wrote ${if (count == 1) "it" else "them"} to stand in for yours. Nothing you save goes there. " +
                (if (leave.isEmpty()) "Look at who is in it." else "Leaving ${leave.joinToString(" or ") { it.quoted }} takes its entries from your lists and changes nothing of yours.")
            Why.EITHER -> "This does not happen by chance: someone in one of them wrote ${if (count == 1) "it" else "them"} to hide the other's, and eusafe cannot tell which. Neither is shown, filled or saved to, so ${if (count == 1) "its password" else "their passwords"} cannot be changed until you leave one. " +
                "Look at who made each and at what they hold, and leave the one you trust less: the other's are back then, and are filled once you say they are right. If you removed someone from the other, change ${if (count == 1) "that password" else "those passwords"} then."
            Why.VAULT -> "This happens when an export that held ${if (count == 1) "it" else "them"} was brought into this vault; otherwise someone wrote ${if (count == 1) "it" else "them"} to stand in for yours. Nothing you save goes to the collection's."
        }
    }
}

/** One import the vault remembers, from the marks on the versions it wrote ([EntryVersion.imp]). */
class ImportRecord(
    val id: String,
    /** What it was brought in from ("1Password"). */
    val from: String,
    val at: Long,
    /** How many entries it wrote to. */
    val entries: Int,
    /** How many of them are still as it left them: what [VaultSession.undoImport] would take back. 0: undone, or all changed since. */
    val standing: Int,
)

object Imports {
    /** The imports this vault holds the marks of, the newest first. */
    fun of(state: VaultState): List<ImportRecord> {
        class Acc(val from: String, val at: Long) { var entries = 0; var standing = 0 }
        val by = LinkedHashMap<String, Acc>()
        for (h in state.entries) {
            val last = HashMap<String, EntryVersion>()
            for (v in h.versions) { val i = v.imp ?: continue; if (!i.optBoolean("undo")) last[i.optString("id")] = v }
            for ((id, v) in last) {
                val a = by.getOrPut(id) { Acc(v.imp?.optString("from").orEmpty(), v.imp?.optLong("at") ?: 0L) }
                a.entries++
                if (h.current === v) a.standing++
            }
        }
        return by.map { (id, a) -> ImportRecord(id, a.from, a.at, a.entries, a.standing) }.sortedByDescending { it.at }
    }

    /** Where an entry an import brought is now. */
    enum class Stands { HERE, ARCHIVED, DELETED }

    /** One entry an import wrote, by its name now, where it [stands], and whether it was [changed] since (by the person, a later import or an undo). */
    class Brought(val uid: String, val title: String, val kind: String, val stands: Stands, val changed: Boolean)

    /**
     * WHAT ONE IMPORT BROUGHT, LOOKED AT AFTERWARDS (2026-12-23): every entry it wrote, with where each is now. Read
     * from the marks the import left in the entries themselves, so it is the same on every device and for as long
     * as the entries are kept; nothing is stored for it.
     */
    fun brought(state: VaultState, id: String): List<Brought> = state.entries.mapNotNull { h ->
        val v = h.versions.lastOrNull { it.imp?.optString("id") == id && it.imp?.optBoolean("undo") != true } ?: return@mapNotNull null
        if (Sharing.inner(h.current.kind)) return@mapNotNull null
        Brought(h.uid, h.current.title, h.current.kind, if (h.deleted) Stands.DELETED else if (h.current.archived) Stands.ARCHIVED else Stands.HERE, h.current !== v)
    }
}

object VaultReader {
    /** Opens every line of every file; skips (and reports) what it can't read. */
    fun read(keys: VaultKeys, files: List<Pair<String, String>>, damagedIn: MutableMap<String, Int>? = null): VaultState {
        // Every version read, by its identity (uid/writer/sequence). One identity is one version, seen through
        // as many files as hold it; more than one only in the case below.
        val byIdentity = LinkedHashMap<String, MutableList<EntryVersion>>()
        val problems = ArrayList<String>()
        for ((name, text) in files) {
            var damaged = 0; var unparsable = 0; var newer = 0; var clash = 0; var empty = false
            val otherKeys = sortedSetOf<String>()
            if (text.isEmpty()) empty = true
            for (line in text.lineSequence()) {
                when (val o = Seal.open(keys, line)) {
                    is Seal.Opened.Ok -> {
                        val sealed = line.trim().removePrefix("\uFEFF").trim()
                        val v = runCatching { EntryVersion(JSONObject(String(o.plain, Charsets.UTF_8)), name, sealed) }.getOrNull()
                        o.plain.fill(0)
                        if (v == null || !v.isValid) { unparsable++; continue }
                        val known = byIdentity.getOrPut(v.identity) { ArrayList(1) }
                        if (known.isEmpty()) { known += v; continue }
                        if (known.any { it.line == sealed }) continue
                        // The same identity on another line. With the same content it is the same version sealed
                        // twice: one is kept, and which one must not depend on the order the files were read in
                        // (the line that sorts first). With OTHER content, a device wrote on after losing the end
                        // of its own file: BOTH are kept as versions, so nothing either wrote is lost, and they are
                        // put in order by their lines ([EntryVersion.ORDER]), the same on every device.
                        val content = canon(v.json)
                        val same = known.indexOfFirst { canon(it.json) == content }
                        if (same >= 0) { if (sealed < known[same].line) known[same] = v }
                        else { known += v; clash++ }
                    }
                    is Seal.Opened.OtherKey -> otherKeys += o.keyId
                    is Seal.Opened.NewerFormat -> newer++
                    Seal.Opened.Damaged -> damaged++
                    Seal.Opened.NotALine -> {}
                }
            }
            if (damaged > 0) damagedIn?.put(name, damaged)
            val bits = buildList {
                if (damaged > 0) add("$damaged line${s(damaged)} damaged or cut off")
                if (unparsable > 0) add("$unparsable line${s(unparsable)} unreadable inside")
                if (newer > 0) add("$newer line${s(newer)} from a newer eusafe")
                if (otherKeys.isNotEmpty()) add("lines from another phrase (${otherKeys.joinToString()})")
                if (clash > 0) add("$clash version${s(clash)} numbered like another that says something else (both are kept in the entry's history)")
                // A vault file is never written empty: one that is has lost what it held.
                if (empty) add("the file is empty")
            }
            if (bits.isNotEmpty()) problems += "$name: " + bits.joinToString(", ")
        }
        val versions = byIdentity.values.flatten()
        val entries = versions.groupBy { it.uid }
            .map { (uid, vs) -> EntryHistory(uid, vs.sortedWith(EntryVersion.ORDER)) }
            .sortedWith(compareBy({ it.current.title.lowercase() }, { it.uid }))
        val maxSeq = versions.groupBy { it.dev }.mapValues { (_, vs) -> vs.maxOf { it.seq } }
        return VaultState(entries, problems, maxSeq, versions.size)
    }

    private fun s(n: Int) = if (n == 1) "" else "s"

    /** One text for one content, whatever order its keys were written in (org.json keeps no order of its own). */
    internal fun canon(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canon(v.opt(it)) }
        is org.json.JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.opt(it)) }
        is String -> JSONObject.quote(v)
        else -> v.toString()
    }
}

/**
 * An unlocked vault on one device.
 *
 * [local] is this device's private copy (app storage) and the authority for
 * its own file: a save is appended and synced to disk there FIRST, then the
 * whole own file is copied to [folder]. If the folder is missing or failing,
 * nothing is lost — the change waits locally and is copied on the next
 * successful [refresh] or save, and [pending] says so.
 *
 * Lines are never removed, only added: copies are combined line by line
 * ([union]), keeping every line either side has. The one exception is a line
 * that is cut off AND is the beginning of a complete line also present — the
 * leftover of an interrupted write, which says nothing the full line doesn't.
 *
 * This device writes only its own file into the folder — except to put back
 * another device's file that has gone missing there (see [refresh]).
 */
class VaultSession(
    private val keys: VaultKeys,
    val deviceId: String,
    private val local: VaultFolder,
    private val folder: VaultFolder?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    /** The sizes and waits of attached files ([FileRules]); other values only in tests. */
    val rules: FileRules = FileRules(),
) {
    companion object {
        /** [EntryHistory.place] of an entry of the vault itself (a collection's is its id). */
        const val VAULT = ""
        /**
         * The collection a "moved" line names, or null. The word is "<collection>:<the moved id>", so that it speaks of
         * THAT move alone (2026-12-26, §14.54): the released eusafe passes over it and carries it into its own later
         * versions, where it stood beside the id of another move and named the wrong collection.
         */
        internal fun movedTo(j: JSONObject): String? = j.optString("to").split(':').takeIf { it.size == 2 && Sharing.isCid(it[0]) && it[1].isNotEmpty() && it[1] == j.optString("moved") }?.get(0)
        /** A file a device made for itself ([DeviceRecord.newDeviceId]): never a sync tool's copy of one. */
        private val DEVICE_FILE = Regex("[0-9a-f]{16}" + Regex.escape(Layout.EXT))
    }

    /** [save] was told where the entry was opened, and it is not there now: nothing was written. The message is for the person. */
    class MovedSinceOpened(message: String) : IllegalStateException(message)

    sealed interface FolderStatus {
        data object NotChosen : FolderStatus
        data class Ok(val at: Long) : FolderStatus
        data class Unavailable(val reason: String) : FolderStatus
        /** The folder holds a vault made with another phrase. Nothing is written there. */
        data class OtherVault(val keyId: String) : FolderStatus
        /** Made by a newer eusafe. Nothing is written there, and saves are refused. */
        data class Newer(val format: Int) : FolderStatus
    }

    val keyId: String get() = keys.keyId
    /** [VaultKeys.localMac]: a MAC only this open vault can make, for what the device keeps outside it. */
    fun localMac(label: String, data: ByteArray): ByteArray = keys.localMac(label, data)
    private val own = Layout.ownFile(deviceId)

    /** The shared collections this device holds ([Shares]); their joined entries are among [state]'s. */
    val shares = Shares(keys.share, deviceId, local, clock, random)
    /** Folders that carry single collections between people (a shared room of eusync's; EUSAFE_FORMAT §21): set by the host before [refresh]. */
    var shareFolders: List<VaultFolder> = emptyList()

    /**
     * WHERE EUSYNC CARRIES COLLECTIONS BETWEEN PEOPLE: `with/` in eusafe's own carry folder (set by the host; null:
     * no eusync here). eusync puts `with/<tag>/room.json` there for every shared room it carries, and takes
     * `with/<tag>/<cid>/` to that room's storage and back (eusync-core PeoplePass; EUSAFE_FORMAT §21). eusafe
     * reads and writes files in its own storage and nothing else.
     */
    var roomsDir: java.io.File? = null

    class Room(val tag: String, val name: String)

    /**
     * The shared rooms eusync told this device of. Never by name: first the rooms already chosen for someone,
     * the most recently chosen first; then the rest in the order eusync named them here.
     */
    fun rooms(): List<Room> {
        val used = people().mapNotNull { (h, _) -> h.current.field(Sharing.F_ROOM).takeIf(Sharing::isRoomTag)?.let { it to h.current.at } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.max() }
        val dirs = roomsDir?.listFiles()?.filter { it.isDirectory && Sharing.isRoomTag(it.name) && java.io.File(it, "room.json").isFile }.orEmpty()
        return dirs.sortedWith(compareByDescending<java.io.File> { used[it.name] ?: Long.MIN_VALUE }.thenBy { java.io.File(it, "room.json").lastModified() }.thenBy { it.name }).mapNotNull { d ->
            runCatching { JSONObject(java.io.File(d, "room.json").readText()).optString("name") }.getOrNull()?.let { Room(d.name, Sharing.cleanName(it).ifBlank { "A shared room" }) }
        }
    }

    /** The room this person's collections go through to [eKey]'s holder ("": none, they go as a file). */
    fun roomOf(eKey: String): String = personBy(eKey)?.first?.current?.field(Sharing.F_ROOM).orEmpty().takeIf(Sharing::isRoomTag).orEmpty()

    /** Whether the person has said how things reach [eKey]'s holder: a room, or as a file ([Sharing.ROOM_FILE]). */
    fun roomAsked(eKey: String): Boolean = personBy(eKey)?.first?.current?.field(Sharing.F_ROOM).orEmpty().isNotEmpty()

    /**
     * A room carries: every collection this person JOINED that has a member whose room it is, and every
     * collection that already came or went through it (so an answer goes back the way the offer came, with
     * nothing to set up on the receiving side).
     */
    private fun roomFolders(): List<VaultFolder> = rooms().map { r ->
        val dir = java.io.File(roomsDir, r.tag)
        ShareDirs(dir, r.name, only = {
            val raw = ShareDirs(dir)
            val there = raw.shareIds().filter { shares.opens(raw, it) }
            val sent = state.joined.filter { v -> v.members.any { !it.e.contentEquals(keys.share.ePub) && roomOf(it.eKey) == r.tag } }.map { it.cid }
            (there + sent).toSet()
        })
    }

    /** Through which room(s) [cid] is carried now, by name. */
    fun roomsCarrying(cid: String): List<String> = rooms().filter { r ->
        (java.io.File(java.io.File(roomsDir, r.tag), cid).isDirectory && state.share(cid)?.tip != null) || state.share(cid)?.members.orEmpty().any { !it.e.contentEquals(keys.share.ePub) && roomOf(it.eKey) == r.tag }
    }.map { it.name }

    /** Say through which room things go to a person ([Sharing.ROOM_FILE]: none, as a file; "": not said). Their collections follow at once. */
    fun setRoom(personUid: String, tag: String) {
        writable()
        require(tag.isEmpty() || tag == Sharing.ROOM_FILE || Sharing.isRoomTag(tag)) { "that is no room" }
        val h = state.own(personUid)?.takeIf { !it.deleted } ?: throw IllegalArgumentException("that person is not kept")
        val p = Shares.personOf(h.current) ?: throw IllegalArgumentException("that is not a person")
        save(personUid, Shares.personDraft(p, h.current.title, h.current.field(Sharing.F_CHECKED), tag))
        refreshShares()
    }

    private fun refreshShares() {
        shares.sync(folder.takeIf { folderStatus is FolderStatus.Ok }, shareFolders + roomFolders(), folderWanted = folder != null, write = !readOnly)
        state = readLocal()
    }

    // (read whole by other threads than the one that works on the vault: an export, a page; 2026-12-23)
    @Volatile var state: VaultState = VaultState.EMPTY; private set
    var folderStatus: FolderStatus = if (folder == null) FolderStatus.NotChosen else FolderStatus.Unavailable("not read yet"); private set
    /** Device files in the folder that hold another vault's lines only: left where they are, never copied here or on. */
    var otherVaultFiles: List<String> = emptyList(); private set
    /** What the last [refresh] left in the folder unread, in words for the person (a file past the ceilings, one that opens nowhere): among [VaultState.problems]. */
    private var folderSaid: List<String> = emptyList()

    /** How one line of a file in the folder stands with this vault ([LineTake]). */
    private fun judge(line: String): LineTake.Judged = when (val o = Seal.open(keys, line)) {
        is Seal.Opened.Ok -> { o.plain.fill(0); LineTake.Judged.OPENS }
        is Seal.Opened.OtherKey -> LineTake.Judged.OTHER
        is Seal.Opened.NewerFormat -> LineTake.Judged.LATER
        else -> LineTake.Judged.DAMAGED
    }

    /**
     * True when no line of [text] is this vault's to read. A LATER FORMAT'S LINE IS NONE EITHER (2026-12-25, §14.51):
     * "EL2 …" is anyone's to write, and a newer eusafe that wrote any says so in the header, where [refresh] never
     * gets as far as this. Judged once per content: a file that opens nowhere is looked at again only when it changes.
     */
    private fun opensNothing(text: String?): Boolean {
        if (text == null || text.isBlank()) return true
        val h = sha256(text.toByteArray(Charsets.UTF_8)).toHex()
        if (h in judgedNothing) return true
        for (l in text.lineSequence()) if (l.isNotBlank() && judge(l) == LineTake.Judged.OPENS) return false
        if (judgedNothing.size > 64) judgedNothing.clear()
        judgedNothing += h
        return true
    }
    private val judgedNothing = HashSet<String>()

    /** What a file in the folder was found to hold beside this vault's lines: not judged line by line again while it stands as it was. */
    private class Judgement(val size: Long, val read: Long, val digest: String, val good: Int, val later: Boolean, val foreign: Boolean, val many: Boolean, val said: String?, /** how many lines this device held of it then */ var mine: Int)
    private val judged = HashMap<String, Judgement>()

    /** `vault/<name>` of the folder, what of it is taken ([LineTake.take]), against what this device holds of it; null when it is not there. */
    private fun takeFrom(f: VaultFolder, name: String, known: Set<String>, budget: LineTake.Budget = LineTake.Budget()): LineTake.Taken? =
        f.openVault(name)?.use { LineTake.take(it, known, budget, Seal::keyIdOf, ::judge) }

    private fun linesOf(text: String?): Set<String> = text.orEmpty().lineSequence().map { it.trim() }.filterTo(LinkedHashSet()) { it.isNotEmpty() }

    /** [text]: this device's own file as it is to stand in the folder; [there]: the folder's copy is already that, letter for letter. */
    private class OwnFile(val lines: Set<String>, val text: String, val there: Boolean, val said: String?)

    /**
     * This device's own file, brought in step: what is here, and what [f] holds that OPENS and is not here. Another
     * phrase's lines and a later format's are never taken into it; while few they stay in the folder's copy, where
     * somebody's hand put them, and once gone from there they are not written back.
     */
    private fun mergedOwn(f: VaultFolder): OwnFile {
        // (the folder may be slow: read first. What is here is then read AGAIN with the turn in hand, and joined and written in it)
        val taken = takeFrom(f, own, linesOf(local.readVault(own)))
        val both = local.alone(VaultFolder.WRITING) { sure ->
            home(sure)
            val mine = local.readVault(own)
            union(withMine(mine), taken?.text).also { if (it != mine.orEmpty()) { if (!sure) throw OneWriter.Busy(); local.writeVault(own, it) } }
        }
        val stay = taken?.unknown.orEmpty().filter { it !in linesOf(both) }
        return OwnFile(linesOf(both), if (stay.isEmpty()) both else both + stay.joinToString("\n", postfix = "\n"),
            if (taken == null) both.isEmpty() else taken.asWritten && taken.text == both, taken?.saidOfStaying)
    }

    /** This device's own file to the folder, what is there joined first; one eusafe of this device at a time, so that no older text of it is written over a newer. */
    private fun sendOwn(f: VaultFolder) = local.alone(VaultFolder.SENDING) { sure -> if (!sure) throw OneWriter.Busy(); f.writeVault(own, mergedOwn(f).text) }

    private fun carriedGoes(f: VaultFolder, lines: Set<String>) {
        for (n in f.vaultFiles()) if (OneWriter.isAside(n, own, Layout.EXT) && n !in local.vaultFiles())
            runCatching { val t = f.readVault(n); if (t != null && linesOf(t).let { it.isNotEmpty() && lines.containsAll(it) }) f.deleteVault(n) }
    }

    /**
     * WHAT THIS SESSION SAVED IS PUT BACK WHERE IT IS MISSING. An eusafe from before the lock asks nobody, and can still write
     * the whole file from what it read earlier. So every line this session added is remembered (sealed, as it stands in the file), and
     * joined in whenever the file is written anew. A copy that was MADE anew ([travel], another vault) begins with another line, and
     * then nothing is put back: what was taken off this device stays off.
     */
    private val wrote = LinkedHashSet<String>()
    private var ownHead: String? = null
    private var ownSize = -1L
    private fun headOf(text: String?): String? = text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
    private fun withMine(text: String?): String? {
        if (wrote.isEmpty() || text.isNullOrBlank() || (ownHead != null && headOf(text) != ownHead)) return text
        val here = linesOf(text); val gone = wrote.filter { it !in here }
        return if (gone.isEmpty()) text else union(text, gone.joinToString("\n", postfix = "\n"))
    }

    /** [f] in this device's turn to write, with [state] as the file is now: what another eusafe on this device saved meanwhile is read first, so the next number is free and the version built on is the newest. */
    private fun <T> writing(f: () -> T): T = local.alone(VaultFolder.WRITING) { freshen(); f() }
    private fun freshen() { if (local.vaultSize(own).let { it >= 0 && it != ownSize } || asides().isNotEmpty()) state = readLocal() }
    /** [lines] at the end of this device's own file. Every save ends here; one that has no turn, in a file of its own ([OneWriter]). */
    private fun add(lines: List<String>) = local.alone(VaultFolder.WRITING) { sure ->
        if (sure) { home(true); local.appendVaultLines(own, lines) } else local.writeVault(OneWriter.asideOf(own, Layout.EXT), lines.joinToString("\n", postfix = "\n"))
        wrote += lines
    }
    private fun asides(): List<String> = local.vaultFiles().filter { OneWriter.isAside(it, own, Layout.EXT) }
    /** What was saved without a turn, by any eusafe on this device, brought into this device's own file: added there first, and only then its file goes. */
    private fun home(sure: Boolean) {
        for (n in asides()) {
            if (!sure) throw OneWriter.Busy()
            val new = linesOf(local.readVault(n)) - linesOf(local.readVault(own))
            if (new.isNotEmpty()) { local.appendVaultLines(own, new.toList()); wrote += new }
            local.deleteVault(n)
        }
    }

    /** True when this device has changes the folder doesn't have yet (lines, or sealed files). */
    val pending: Boolean get() = linesPending || filesPending || shares.pending
    private var linesPending = false
    private var filesPending = false
    private var unsent = false

    val readOnly: Boolean get() = folderStatus is FolderStatus.Newer

    fun refresh() {
        local.readText(Layout.HEADER).let(Layout::parseHeader)?.let { h ->
            if (h.format > Layout.FORMAT) { folderStatus = FolderStatus.Newer(h.format); shares.read(); state = readLocal(); return }
        }
        dropTornTail()
        local.alone(VaultFolder.WRITING) { sure -> if (sure) runCatching { home(true) }; val t = local.readVault(own); val all = withMine(t); if (sure && all != t) runCatching { local.writeVault(own, all!!) } }
        unsent = false
        if (folder != null) {
            try {
                val header = Layout.parseHeader(folder.readText(Layout.HEADER))
                // No header but sealed lines: whose are they? A folder holding
                // only another phrase's lines is another vault, header or not.
                val foreignOnly = if (header?.keyId != null) null else {
                    var other: String? = null; var ours = false
                    for (n in folder.vaultFiles()) if (!ours) LineTake.scan(folder.openVault(n)) { l -> Seal.keyIdOf(l)?.let { if (it == keys.keyId) ours = true else if (other == null) other = it }; !ours }
                    other.takeIf { !ours }
                }
                // No header to say the format, and lines of a later one ("EL2 …"): a newer eusafe's vault whose
                // header was lost. Nothing is written there (a header of ours would call it format 1).
                val newerLines = if (header != null) null else {
                    var most: Int? = null
                    for (n in folder.vaultFiles()) LineTake.scan(folder.openVault(n)) { l -> Seal.newerFormatOf(l)?.let { most = maxOf(it, most ?: 0) }; true }
                    most
                }
                when {
                    header != null && header.format > Layout.FORMAT -> folderStatus = FolderStatus.Newer(header.format)
                    newerLines != null -> folderStatus = FolderStatus.Newer(newerLines)
                    header?.keyId != null && header.keyId != keys.keyId -> folderStatus = FolderStatus.OtherVault(header.keyId)
                    foreignOnly != null -> folderStatus = FolderStatus.OtherVault(foreignOnly)
                    else -> {
                        if (header == null) {
                            folder.writeText(Layout.HEADER, Layout.header(keys.keyId, clock()))
                        }
                        if (folder.readText(Layout.README) == null) folder.writeText(Layout.README, Layout.README_TEXT)
                        // THE GOOD FILES FIRST (2026-12-26, docs/EUSAFE.md §14.54): this device's own, then those it holds
                        // already, then files named as a device names its own, then the rest; so whatever else is in the
                        // folder, and however much, comes after them, and one file that cannot be read stops no other.
                        val here = local.vaultFiles().filterNot { OneWriter.isAside(it, own, Layout.EXT) }.toSet()
                        val names = (here + folder.vaultFiles() + own).sortedWith(compareBy({ if (it == own) 0 else if (it in here) 1 else if (DEVICE_FILE.matches(it)) 2 else 3 }, { it }))
                        val others = ArrayList<String>()
                        val held = LinkedHashSet<String>(); val inFolder = HashSet<String>()
                        val nothing = ArrayList<String>(); val later = ArrayList<String>(); val mixed = ArrayList<String>()
                        val notes = ArrayList<String>(); val unread = ArrayList<String>(); val absent = LinkedHashMap<String, Set<String>>()
                        val budget = LineTake.Budget()
                        for (name in names) {
                            if (name == own) {
                                local.alone(VaultFolder.SENDING) { sure ->
                                    val o = mergedOwn(folder)
                                    held += o.lines; inFolder += o.lines
                                    if (!o.there) { if (sure) folder.writeVault(own, o.text) else unsent = true }
                                    // (an eusafe from before the lock carries such a file to the folder under its long name: once every line of
                                    //  it stands in this device's own file there, it says nothing any more and goes. Only of this device's own name.)
                                    if (sure && folder.removes) carriedGoes(folder, o.lines)
                                    o.said?.let { notes += "$own: $it" }
                                }
                                continue
                            }
                            val mine = local.readVault(name)
                            val known = linesOf(mine)
                            // ANOTHER DEVICE'S FILE, read line by line and never whole ([LineTake]): WHAT OPENS IS TAKEN, however
                            // much there is, AND NOTHING ELSE, however little.
                            // (lines an earlier eusafe took that open with nothing are held, and say nothing)
                            val mineOpens = !opensNothing(mine)
                            val was: Judgement?; val taken: LineTake.Taken?
                            try {
                                val size = folder.vaultSize(name)
                                was = judged[name]?.takeIf { j -> size >= 0 && j.size == size && j.mine == known.size && folder.openVault(name)?.use { LineTake.stands(it, j.read, j.digest) } == true }
                                taken = if (was != null) null else takeFrom(folder, name, known, budget)
                                if (taken != null && size >= 0 && (taken.strays > 0 || taken.stopped))
                                    judged[name] = Judgement(size, taken.read, taken.digest, if (mineOpens) taken.lines.size else taken.lines.count { it !in known }, taken.later > 0,
                                        taken.other.isNotEmpty() && taken.damaged == 0 && taken.later == 0, taken.rubbish, taken.said, known.size)
                                else if (was == null) judged.remove(name)
                            } catch (e: Exception) {
                                // (it alone is passed over, and said; what this device holds of it is taken for being there)
                                unread += name; held += known; inFolder += known
                                continue
                            }
                            // (what of a copy of ours is no line of this vault's goes no further; a later format's is kept here)
                            fun letGo() { if (mine != null && known.none { Seal.newerFormatOf(it) != null }) runCatching { local.deleteVault(name) } }
                            if (was == null && taken == null) { if (mineOpens) { held += known; absent[name] = known } else letGo(); continue }
                            val good = was?.good ?: if (mineOpens) taken!!.lines.size else taken!!.lines.count { it !in known }
                            val said = if (was != null) was.said else taken!!.said
                            val many = was?.many ?: taken!!.rubbish
                            if (good == 0 && taken?.empty != true) {
                                // ANOTHER VAULT'S DEVICE FILE (2026-12-21 recheck): a file in the folder holding lines of
                                // other words only, none of this vault's, is not this vault's: it is neither copied here nor
                                // carried on, so it never becomes a standing "lines from another phrase" on every device.
                                // A FILE NONE OF WHOSE LINES OPEN IS NOT THIS VAULT'S EITHER, whatever key id its lines name (the
                                // id is in every line, for anyone to copy). It is not copied here, not carried on and not put
                                // back; a copy of it that an earlier eusafe took is removed from this device. (But for one that
                                // holds a later format's lines: those are a newer eusafe's if they are anyone's, and what this
                                // device holds of them it keeps.)
                                letGo(); judged[name]?.mine = linesOf(local.readVault(name)).size
                                (if (mine == null && (was?.foreign ?: (taken!!.other.isNotEmpty() && taken.damaged == 0 && taken.later == 0))) others
                                    else if (was?.later ?: (taken!!.later > 0)) later else nothing) += name
                                continue
                            }
                            if (said != null) { if (many) mixed += name else notes += "$name: $said" }
                            // A FILE NEW HERE THAT SAYS NOTHING NEW (a sync tool's copy of another, or one real line put into any
                            // number of files): its lines are held already, so it is read and not copied.
                            if (mine == null && (was != null || taken!!.lines.all { it in held })) { taken?.let { inFolder += it.lines }; judged[name]?.mine = 0; continue }
                            val both = if (was != null) mine.orEmpty() else local.alone(VaultFolder.WRITING) { sure ->
                                val now = local.readVault(name)
                                union(now, taken?.text).also { if (it != now.orEmpty()) { if (!sure) throw OneWriter.Busy(); local.writeVault(name, it) } }
                            }
                            val bothLines = linesOf(both)
                            held += bothLines
                            // (a file that stands as it was judged: what of it is not in the folder was carried then)
                            inFolder += if (was != null) bothLines else taken!!.lines
                            judged[name]?.mine = bothLines.size
                        }
                        // Another device's file MISSING from the folder (deleted there, or lost by a sync tool) is put back
                        // from this copy, so the folder alone stays enough to recover: only when it is absent (a present
                        // one is its owner's), only where it holds a line the folder has nowhere else, and OF IT ONLY WHAT
                        // OPENS (what an earlier eusafe took with it goes no further, 2026-12-26).
                        for ((name, lines) in absent) {
                            val opens = lines.filter { it in inFolder || judge(it) == LineTake.Judged.OPENS }
                            if (opens.any { it !in inFolder }) { folder.writeVault(name, opens.joinToString("\n", postfix = "\n")); inFolder += opens }
                        }
                        // Lines of ANOTHER device's file that this device holds and the folder holds nowhere: its
                        // file there was cut short, or an older copy of it was put back (by a sync tool, or by its
                        // owner after losing the end of its own copy). That file is its owner's to write, and the
                        // owner may never have these lines again; so they are carried in this device's own file,
                        // where every device reads them like any other line. Without this the folder alone is not
                        // the whole vault, and two devices can hold different histories for good.
                        val carry = held.filter { it !in inFolder && Seal.open(keys, it) is Seal.Opened.Ok }
                        if (carry.isNotEmpty()) {
                            add(carry)
                            sendOwn(folder)
                        }
                        otherVaultFiles = others
                        folderSaid = notes + buildList {
                            if (unread.isNotEmpty()) add("In the folder, ${unread.joinToString()} could not be read. Everything else there was; eusafe looks again each time.")
                            if (mixed.isNotEmpty()) add("In the folder, ${mixed.joinToString()} ${if (mixed.size == 1) "holds" else "hold"} many lines this vault's words do not open. " +
                                "What opens was taken; the rest was left there. No eusafe writes such lines: someone who can write in that folder put them there, or a sync program damaged the file.")
                            if (later.isNotEmpty()) add("In the folder, ${later.joinToString()} ${if (later.size == 1) "holds" else "hold"} only lines of a newer eusafe than this one, and the folder itself does not say that one was used: " +
                                "left there, not copied to this device. If one of your devices has a newer eusafe, update this one; if none has, someone put ${if (later.size == 1) "it" else "them"} there and ${if (later.size == 1) "it" else "they"} can be deleted.")
                            if (nothing.isNotEmpty()) add("In the folder, ${nothing.joinToString()} ${if (nothing.size == 1) "holds" else "hold"} no line this vault's words open: " +
                                "left there, not copied to this device. eusafe writes no such file: unless it is what is left of a device's file that was cut off, it can be deleted.")
                        }
                        folderStatus = FolderStatus.Ok(clock())
                    }
                }
            } catch (e: Exception) {
                folderStatus = FolderStatus.Unavailable(e.message ?: e.javaClass.simpleName)
            } catch (e: OutOfMemoryError) {
                // (what this device holds still opens: a folder too large to be looked at is a folder out of reach, said)
                judged.clear()
                folderStatus = FolderStatus.Unavailable("there is more in it than this device has memory for")
            }
        }
        if (local.readText(Layout.HEADER) == null) local.writeText(Layout.HEADER, Layout.header(keys.keyId, clock()))
        // (which collections go through which room is said by the vault's own entries: read first)
        if (roomsDir != null) { shares.read(); state = readLocal() }
        shares.sync(folder.takeIf { folderStatus is FolderStatus.Ok }, shareFolders + roomFolders(), folderWanted = folder != null, write = !readOnly)
        state = readLocal()
        if (clearRubbish()) state = readLocal()
        linesPending = (folderStatus !is FolderStatus.Ok || unsent) && local.readVault(own) != null
        syncFiles()
    }

    /** How many lines of each file of this device's copy were damaged when it was last read. */
    private var damagedIn: Map<String, Int> = emptyMap()

    /**
     * WHAT AN EARLIER EUSAFE TOOK INTO THIS DEVICE'S COPY AND THAT DOES NOT OPEN IS LET GO (2026-12-25, §14.51, §14.54): of
     * ANOTHER device's file every such line (what is wrong with it is said from the folder, where it is), of this
     * device's own more than [LineTake.MAX_STRAYS] (a few are an accident on this very disk, and are said). A line of
     * another phrase or of a later format is never touched; no line that opens is.
     */
    private fun clearRubbish(): Boolean {
        var any = false
        if (!readOnly) for ((name, n) in damagedIn) if (name != own || n > LineTake.MAX_STRAYS) runCatching {
            local.alone(VaultFolder.WRITING) { sure ->
                val kept = linesOf(local.readVault(name)).filter { judge(it) != LineTake.Judged.DAMAGED }
                if (sure && kept.isNotEmpty()) { local.writeVault(name, kept.joinToString("\n", postfix = "\n")); any = true }
            }
        }
        return any
    }

    /** Save a new version; returns the entry's uid. [draft] null = keep content (delete/undelete). */
    fun save(uid: String?, draft: EntryDraft?, deleted: Boolean = false, marks: Marks? = null, restoring: EntryVersion? = null, files: FileEdit? = null,
             passkeys: PasskeyEdit? = null,
             /**
              * WHERE THE ENTRY WAS WHEN THE PERSON OPENED IT ([EntryHistory.place]: a collection's id, or [VAULT]); null:
              * not said (a new entry, or a caller that read the entry in this same step). A save never lands anywhere
              * else: if the entry of this id is now somewhere else, or gone from there, nothing is written.
              */
             openedIn: String? = null): String {
        check(!readOnly) { "this vault was written by a newer eusafe: update eusafe before changing it" }
        val id = uid ?: newUid()
        var fileEdit: FileEdit? = null
        // (from the look at what is there to the line that is added: one eusafe of this device at a time)
        val sharedIn: String? = writing { run {
        val entry = state.entry(id)
        // (an id that only collections hold, and that is kept out of sight because two of them do: written under with no
        //  place said, it would become an entry of the vault that stands in front of both; 2026-12-25, §14.51)
        val heldBack = uid != null && entry == null && uid in contested
        if (uid != null && (openedIn != null || heldBack)) {
            val now = entry?.place ?: if (openedIn == VAULT && !heldBack) VAULT else null
            if (heldBack) throw MovedSinceOpened("This entry is hidden now: more than one shared collection claims it (" +
                state.hidden.filter { it.why == HiddenEntries.Why.EITHER }.flatMap { it.from }.distinctBy { it.cid }.joinToString(", ") { it.quoted } +
                "). Nothing was saved, so that what you typed cannot land with other people. The front page says which to leave; the entry is back then, and can be changed.")
            if (openedIn != null && now != openedIn) throw MovedSinceOpened(
                "This entry is no longer where it was when you opened it" +
                    (if (openedIn == VAULT) " (it was in your own vault)" else " (it was in the shared collection \u201c${state.share(openedIn)?.name.orEmpty().ifBlank { "shared" }}\u201d)") +
                    ". Nothing was saved, so that what you typed cannot land with other people. Go back, open it again and look at whom it is shared with.")
        }
        // (and one whose collection may be somebody's stand-in is not written to before the person has said it is right:
        //  what they type now is the new password; its deletion is let through)
        if (entry?.share != null && uid in state.unsure && !deleted) throw MovedSinceOpened("Nothing was saved. This entry was claimed by two shared collections, and you have not said yet that this is the right one: " +
            "the front page shows who made each. Say there that it is right, and then change it.")
        // An entry of a shared collection is written there, signed, under that collection's key (never the vault's).
        entry?.share?.let { cid ->
            require(files == null && passkeys == null) { "A shared entry keeps no files and no passkeys yet." }
            return@run cid
        }
        val previous = entry?.current
        val seq = (state.maxSeq[deviceId] ?: 0L) + 1
        // Its files: as asked; for an older version put back, the files that version named (what was erased
        // stays erased); otherwise what the entry has, said again in full so that this version names them all.
        fileEdit = files ?: entry?.takeIf { it.fileSet !== FileSet.EMPTY }?.let { e ->
            FileEdit(e.files, restoring?.filesStated?.filter { it.id !in e.fileSet.erasedIds } ?: e.files)
        }
        val json = Edits.next(previous, id, deviceId, seq, clock(), draft, deleted, marks, restoring, fileEdit, passkeys)
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val line = Seal.seal(keys, bytes, random)
        bytes.fill(0)
        add(listOf(line))
        null
        } }
        if (sharedIn != null) {
            shares.save(sharedIn, id, draft, deleted, marks, restoring)
            state = readLocal()
            return id
        }
        // (a file this version puts on the entry goes to the folder before the line that names it)
        fileEdit?.let { e -> pushNew(e.want.filter { w -> e.have.none { it.id == w.id } }) }
        pushOwn()
        state = readLocal()
        return id
    }

    /** Sealed files this device holds, put in the folder where it lacks them; one that cannot be put waits ([pending]). */
    private fun pushNew(refs: Collection<FileRef>) {
        if (refs.isEmpty() || folder == null || folderStatus !is FolderStatus.Ok) return
        val there = runCatching { folder?.blobs().orEmpty().associate { it.name to it.size } }.getOrDefault(emptyMap())
        for (r in refs) try {
            if (!r.usable) continue
            val mine = local.blobs().firstOrNull { it.name == r.blobName } ?: continue
            if (there[r.blobName] != mine.size) push(r.blobName)
        } catch (e: Exception) { filesPending = true }
    }

    /**
     * What bringing a batch in did (or, from [planImport], would do). [added]: new entries, [beside] of them
     * beside an entry already here that they resemble; [updated]: entries the same file brought before, given a
     * newer version; [unchanged]: brought before and saying nothing new; [twins]: the same as an entry already
     * here, skipped. [id]: the import's own, for [undoImport]; null when nothing was written or it was not named.
     */
    class ImportReport(val added: Int, val updated: Int, val unchanged: Int, val beside: Int = 0, val twins: Int = 0, val id: String? = null,
                       /** Attached files brought in with their entries, and those that were not, each named with why. */
                       val files: Int = 0, val filesLeft: List<String> = emptyList())

    /** What is to be done with one item of a batch. */
    enum class Doing {
        /** No entry like it here: it becomes one. */
        NEW,
        /** The same file (the same item of the same source) was brought in before and says the same: nothing is written. */
        SAME,
        /** Brought in before, and the file now says something else: the entry gets a newer version; what is here stays in its history. */
        NEWER,
        /** An entry already here, not from this source, holds exactly the same: skipped. */
        TWIN,
        /** An entry here has the same name, username and site but differs otherwise: BOTH are kept. */
        BESIDE,
        /** One of eusafe's own records that a file may not bring ([Planned.why] says which and why): nothing is written. */
        NOT_TAKEN,
    }

    class Planned(
        val item: Import.Item, val uid: String, val doing: Doing,
        /** The entry it meets: its own earlier self ([Doing.SAME], [Doing.NEWER]) or the one it resembles; null for [Doing.NEW]. */
        val here: EntryVersion?,
        /** [Doing.NEWER] only: the entry here was changed by the person since the file last said it. That change stays in the history. */
        val overEdit: Boolean = false,
        /**
         * [Doing.NEWER] only: the entry here was never brought in by any import. The file names it by its own id
         * (only eusafe's own export can), and bringing it in puts what the file says over the person's own entry.
         * Shown as that in the look before the yes.
         */
        val replacesOwn: Boolean = false,
        /** In words, where something about this item is not as the file says: a person who arrives unchecked, a record not taken. */
        val why: String? = null,
    )

    /**
     * A FILE BRINGS ENTRIES, NEVER TRUST (docs/EUSAFE.md §14.12). eusafe's own export names eusafe's own
     * records as it names entries, and whoever made the file wrote them. So, of what a file says:
     *  - a PERSON is taken only as the person their two keys are (the id must be theirs), and never as checked
     *    nor with a room chosen: a person already kept here keeps the check and the room this vault has for
     *    them; one who is new arrives not checked, and the ten words are compared again;
     *  - what was said of a COLLECTION (joined, declined, left) and the BREACH ANSWERS are never taken: what
     *    this vault says of them stays, and a collection is joined by the person, on its own page;
     *  - an id of eusafe's own records under any other kind is not that id.
     * Returns the item as it is planned (null: not taken) and the words for the person.
     */
    private fun screened(item: Import.Item): Pair<Import.Item?, String?> {
        val kind = item.draft.kind
        if (!Sharing.inner(kind)) return item to null
        val uid = uidOf(item)
        val here = state.own(uid)?.takeIf { !it.deleted }?.current?.takeIf { it.kind == kind }
        // (a count a device keeps of its own sealed files is never a file's to say, whatever kind the file calls it: LocalSeals)
        if (LocalSeals.isOne(uid)) return null to "what a device counts of its own sealed files is not taken from a file"
        fun with(draft: EntryDraft) = Import.Item(item.sourceKey, draft, item.deleted, emptyList(), item.category, item.marks, item.created, item.changed)
        return when (kind) {
            Sharing.KIND_PERSON -> {
                val said = EntryVersion(JSONObject().put("kind", kind).put("fields", org.json.JSONArray(item.draft.fields.map { JSONObject().put("name", it.name).put("value", it.value) })), "")
                val p = Shares.personOf(said)?.takeIf { it.uid == uid } ?: return null to "not a person as eusafe keeps one: not taken"
                val me = p.e.contentEquals(keys.share.ePub)
                val wasSelf = said.field(Sharing.F_CHECKED) == "self"
                val title = if (wasSelf && !me) "" else item.draft.title
                val checked = if (me) "self" else here?.field(Sharing.F_CHECKED)?.takeIf { it != "self" }.orEmpty()
                val draft = Shares.personDraft(p, if (me) "You" else title, checked, if (me) "" else here?.field(Sharing.F_ROOM).orEmpty())
                with(draft) to (if (me || here != null || item.deleted) null else "a person: arrives NOT checked, whatever the file says")
            }
            Sharing.KIND_SHARE ->
                if (here != null) with(EntryDraft.of(here)) to null
                else null to "what the file says of a shared collection (joined or not) is not taken: you answer for it yourself"
            Breach.KIND ->
                if (here != null) with(EntryDraft.of(here)) to null
                else null to "the answers of a known-breach check are not taken from a file: the check asks again"
            // (a count a device keeps of its own sealed files is never a file's to say: LocalSeals)
            LocalSeals.KIND ->
                if (here != null) with(EntryDraft.of(here)) to null
                else null to "what a device counts of its own sealed files is not taken from a file"
            else -> if (uid.startsWith("site-")) item to null else null to "not a site's settings as eusafe keeps them: not taken"
        }
    }

    /**
     * WHAT A BATCH WOULD DO, item by item, with nothing written (docs/EUSAFE.md §14.6). The rule, in order:
     *
     *  1. An item the same source brought before (its [Import.Item.sourceKey] names the entry) is compared with
     *     WHAT THAT FILE LAST SAID, not with what the entry holds now: the same → nothing, so a person's own
     *     changes since are never undone by bringing an unchanged file in again; different → a newer version
     *     with what the file says (the entry's history keeps what was here). An entry whose import was undone
     *     comes back.
     *  2. [strangers] only: an item no import brought before, but which another entry here matches exactly
     *     (kind, name, username, password, sites, notes, code key and every field) is skipped; one that has the
     *     name, username and site of an entry here and differs in anything is brought in beside it, and both stay.
     *  3. Everything else is new.
     */
    fun planImport(given: List<Import.Item>, strangers: Boolean = true): List<Planned> {
        val out = ArrayList<Planned>(given.size)
        val notes = java.util.IdentityHashMap<Import.Item, String>()
        val items = ArrayList<Import.Item>(given.size)
        for (g in given) {
            val (item, why) = screened(g)
            if (item == null) out += Planned(g, uidOf(g), Doing.NOT_TAKEN, null, why = why) else { items += item; if (why != null) notes[item] = why }
        }
        val inBatch = HashMap<String, Import.Item>()
        val targets = items.mapTo(HashSet()) { uidOf(it) }
        // what is kept here that no item of this batch names: by its whole content, and by name + username + site
        // (what a file says is compared without how it is SHOWN: a column that came in openly under an earlier eusafe and comes
        //  in hidden now, an address told apart from another since: the same file is still the same file, and never writes
        //  over what the person changed; 2026-12-25, §14.51)
        val apart = setOf(Import.MORE_ADDRESSES, Import.NEVER_MATCHED)
        fun plain(d: EntryDraft) = d.copy(
            urls = (d.urls + d.fields.filter { it.name in apart }.map { it.value }).flatMap { it.split(Regex("[,\\s]+")) }.filter { it.isNotBlank() }.distinct().sorted(),
            fields = d.fields.filter { it.name !in apart }.map { it.copy(hidden = false) })
        val exact = HashMap<EntryDraft, EntryVersion>(); val near = HashMap<List<String>, EntryVersion>()
        if (strangers) for (h in state.live) {
            val c = h.current
            if (c.kind == EntryVersion.KIND_MADE || Sharing.inner(c.kind) || h.uid in targets) continue
            val d = EntryDraft.of(c).normalized()
            exact.putIfAbsent(plain(d), c)
            nearKey(d)?.let { near.putIfAbsent(it, c) }
        }
        // (one item twice in a file: what the file says of it is what it says LAST, so the same file again is the same again)
        val last = HashMap<String, Import.Item>().also { m -> for (item in items) m[uidOf(item)] = item }
        fun said(entry: EntryHistory) = entry.versions.lastOrNull { it.imp?.optBoolean("undo") == false } ?: entry.current
        /** A passkey the item brings that the entry never had (one the person took off here stays off). */
        fun lacks(item: Import.Item, entry: EntryHistory): Boolean =
            item.passkeys.any { p -> entry.passkeySet.let { s -> s.present.none { it.id == p.id } && s.removed.none { it.id == p.id } } }
        fun same(item: Import.Item, entry: EntryHistory): Boolean {
            val v = said(entry); val m = item.marks?.normalized()
            return entry.current.imp?.optBoolean("undo") != true && plain(EntryDraft.of(v).normalized()) == plain(item.draft.normalized()) && v.deleted == item.deleted && (m == null || v.marks.normalized() == m) &&
                !lacks(item, entry)
        }
        for (item in items) {
            val uid = uidOf(item)
            val draft = item.draft.normalized(); val marks = item.marks?.normalized()
            fun says(v: EntryDraft, deleted: Boolean, m: Marks) = plain(v) == plain(draft) && deleted == item.deleted && (marks == null || m == marks)
            val earlier = inBatch[uid]
            val entry = state.entry(uid)
            out += when {
                // (never a collection's entry: [uidOf] gives an item whose id a collection holds an id of its own)
                entry?.share != null -> Planned(item, uid, Doing.NOT_TAKEN, entry.current, why = "an entry of a shared collection has this id: not taken")
                entry != null && same(last.getValue(uid), entry) -> Planned(item, uid, Doing.SAME, entry.current)
                // the same item twice in one file: the later one is the entry
                earlier != null -> Planned(item, uid, if (says(earlier.draft.normalized(), earlier.deleted, earlier.marks?.normalized() ?: marks ?: Marks())) Doing.SAME else Doing.NEWER, entry?.current)
                entry != null -> {
                    val cur = entry.current
                    val said = entry.versions.lastOrNull { it.imp?.optBoolean("undo") == false } ?: cur
                    val undone = cur.imp?.optBoolean("undo") == true
                    if (!undone && says(EntryDraft.of(said).normalized(), said.deleted, said.marks.normalized()) && !lacks(item, entry)) Planned(item, uid, Doing.SAME, cur)
                    else Planned(item, uid, Doing.NEWER, cur, overEdit = !undone && said !== cur, replacesOwn = entry.versions.none { it.imp != null })
                }
                // (an entry here that says the same but has no passkey is not the same as an item that brings one)
                item.passkeys.isEmpty() && plain(draft) in exact -> Planned(item, uid, Doing.TWIN, exact[plain(draft)])
                else -> nearKey(draft)?.let { near[it] }?.let { Planned(item, uid, Doing.BESIDE, it) } ?: Planned(item, uid, Doing.NEW, null)
            }.let { p -> notes[item]?.takeIf { p.doing == Doing.NEW || p.doing == Doing.NEWER }?.let { Planned(p.item, p.uid, p.doing, p.here, p.overEdit, p.replacesOwn, it) } ?: p }
            inBatch[uid] = item
        }
        return out
    }

    private fun nearKey(d: EntryDraft): List<String>? {
        val site = d.urls.firstNotNullOfOrNull { Import.hostOf(it) }.orEmpty()
        if (d.title.isBlank() && site.isEmpty()) return null
        return listOf(d.kind, d.title.trim().lowercase(), d.user.trim().lowercase(), site)
    }

    /**
     * eusafe's own export names the entry itself: brought back into the vault it came from it changes nothing,
     * and in another vault it is the same entry. Everything else gets an id from its source. An id of eusafe's
     * own records ([Sharing.reserved]) is taken as written only for a record of such a kind ([screened] then
     * holds it to that record's own id); under any other kind it is not that id.
     */
    private fun uidOf(item: Import.Item): String {
        val sourceKey = item.sourceKey
        val named = sourceKey.removePrefix(Export.KEY_PREFIX).takeIf { it != sourceKey && Regex("[0-9A-Za-z-]{8,64}").matches(it) }
        // AN ID A COLLECTION HOLDS IS NOT THE VAULT'S TO TAKE (2026-12-25, docs/EUSAFE.md §14.48). eusafe's own export
        // names shared entries by their ids too; taken as written, such an item was passed over without a word
        // whatever it said (so a member could make a file's entry not come in by writing its id into a collection),
        // and written, it would stand in front of the collection's. It gets an id of its own, like any other
        // source's: the same as the shared one, it is a twin and skipped; different, it comes in beside it.
        if (named != null && (Sharing.inner(item.draft.kind) == Sharing.reserved(named)) && state.entry(named)?.share == null && named !in contested) return named
        return "imp-" + sha256(sourceKey.toByteArray(Charsets.UTF_8)).toHex().take(32)
    }

    /**
     * Bring a batch in, in ONE write, as [planImport] says: every item becomes an entry (or a newer version of
     * the entry an earlier import of the same item made), with its older passwords as history the first time,
     * at the times the file gives (never later than now). [from] names the import ("1Password"): every version
     * it writes is then marked with it, which is what [undoImport] and rule 1 of [planImport] go by; null (the
     * scanner's batch of code keys, the tests) marks nothing and compares with what the entry holds.
     * [strangers]: rule 2 of [planImport], for a file a person chose.
     */
    fun importItems(items: List<Import.Item>, from: String? = null, strangers: Boolean = false, files: Import.Files? = null): ImportReport {
        check(!readOnly) { "this vault was written by a newer eusafe: update eusafe before changing it" }
        var seq = state.maxSeq[deviceId] ?: 0L
        val now = clock()
        val plan = planImport(items, strangers)
        // THE FILES FIRST, sealed into this device's copy, before any line names them (as [addFile] does): a
        // stop anywhere before the one write below leaves sealed files no line names, which [refresh] removes.
        val got = HashMap<String, FileRef>(); val filesLeft = ArrayList<String>()
        val wanted = LinkedHashMap<String, Import.Attached>()
        for (p in plan) if (p.doing == Doing.NEW || p.doing == Doing.BESIDE || p.doing == Doing.NEWER) for (a in p.item.files) wanted.putIfAbsent(a.key, a)
        if (wanted.isNotEmpty() && files != null) {
            var held = keptFiles().first.values.sumOf { maxOf(0L, it.size) }
            val mine = runCatching { local.blobs() }.getOrDefault(emptyList()).mapTo(HashSet()) { it.name }
            files.each(wanted.keys) { k, input ->
                val a = wanted[k]
                if (a != null && k !in got) try {
                    val own = a.ref
                    if (own != null) {
                        // eusafe's own, sealed already: kept as it is, once it has been checked whole
                        if (own.blobName !in mine) {
                            if (held + own.size > rules.maxTotal) throw BlobException(BlobException.Problem.TOO_LARGE, "the vault would hold more than ${FileRef.sizeWords(rules.maxTotal)} of files")
                            local.writeBlob(own.blobName) { out ->
                                Blob.read(own, object : java.io.FilterInputStream(input) {
                                    override fun read(): Int = super.read().also { if (it >= 0) out.write(it) }
                                    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) out.write(b, off, it) }
                                    override fun close() {}
                                }, null)
                            }
                            held += own.size
                        }
                        got[k] = own
                    } else {
                        val id = newUid(); val key = ByteArray(32).also { random.nextBytes(it) }
                        try {
                            var w: Blob.Written? = null
                            local.writeBlob(FileRef.blobName(id)) { out -> w = Blob.write(id, key, input, out, random, rules.chunk, rules.padFloor, minOf(rules.maxFile, rules.maxTotal - held)) }
                            held += w!!.size
                            got[k] = FileRef.make(id, a.name, w!!.size, FileRef.typeOf(a.name), w!!.sha256, key, now)
                        } finally { key.fill(0) }
                    }
                } catch (e: java.io.IOException) {
                    filesLeft += a.name + ": " + (e.message ?: e.javaClass.simpleName)
                }
            }
        }
        for ((k, a) in wanted) if (k !in got && filesLeft.none { it.startsWith(a.name + ": ") }) filesLeft += a.name + ": " + (if (files == null) "its bytes are not in what was chosen" else "it is not in the export")
        /** The files an item brings, as an edit of what its entry has: none twice (by id, or by name and length). */
        fun filesOf(item: Import.Item, have: List<FileRef>): FileEdit? {
            val more = item.files.mapNotNull { got[it.key] }.distinctBy { it.id }.filter { n -> have.none { it.id == n.id || (it.name == n.name && it.size == n.size && it.sha256 == n.sha256) } }
            return if (more.isEmpty()) null else FileEdit(have, (have + more).take(maxOf(have.size, rules.maxPerEntry)))
        }
        /** The passkeys an item brings, as an edit of what its entry has: none twice, and none the person took off here. */
        fun keysOf(item: Import.Item, entry: EntryHistory?): PasskeyEdit? {
            val have = entry?.passkeys.orEmpty(); val off = entry?.passkeySet?.removed.orEmpty()
            val more = item.passkeys.distinctBy { it.id }.filter { n -> n.usable && have.none { it.id == n.id } && off.none { it.id == n.id } }
            return if (more.isEmpty()) null else PasskeyEdit(have, have + more)
        }
        val id = from?.let { ByteArray(8).also(random::nextBytes).toHex() }
        val current = HashMap<String, EntryVersion>()
        val lines = ArrayList<String>()
        var added = 0; var updated = 0; var unchanged = 0; var beside = 0; var twins = 0
        fun put(json: JSONObject): EntryVersion {
            if (id != null) json.put("imp", JSONObject().put("id", id).put("from", from).put("at", now).put("dev", deviceId).put("seq", json.optLong("seq")))
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            lines += Seal.seal(keys, bytes, random)
            bytes.fill(0)
            return EntryVersion(json, own).also { current[it.uid] = it }
        }
        fun time(t: Long?): Long = (t ?: now).coerceIn(1, maxOf(1, now))
        for (p in plan) {
            val item = p.item; val uid = p.uid
            val draft = item.draft.normalized()
            when (p.doing) {
                Doing.SAME -> unchanged++
                Doing.TWIN -> twins++
                Doing.NOT_TAKEN -> {}
                Doing.NEWER -> {
                    val prev = current[uid] ?: state.entry(uid)?.current
                    put(Edits.next(prev, uid, deviceId, ++seq, now, draft, item.deleted, item.marks?.normalized(),
                        files = filesOf(item, if (current[uid] != null) current.getValue(uid).filesStated else state.entry(uid)?.files.orEmpty()),
                        passkeys = keysOf(item, state.entry(uid))))
                    updated++
                }
                Doing.NEW, Doing.BESIDE -> {
                    var prev: EntryVersion? = null
                    fun first(json: JSONObject) = json.also { j -> if (prev == null) item.created?.takeIf { it in 1..now }?.let { j.put("created", it) } }
                    for ((t, old) in item.history) prev = put(first(Edits.next(prev, uid, deviceId, ++seq, time(t), draft.copy(password = old), false)))
                    put(first(Edits.next(prev, uid, deviceId, ++seq, time(item.changed), draft, item.deleted, item.marks?.normalized(), files = filesOf(item, emptyList()),
                        passkeys = keysOf(item, null))))
                    added++; if (p.doing == Doing.BESIDE) beside++
                }
            }
        }
        if (lines.isNotEmpty()) {
            add(lines)
            pushNew(got.values)
            pushOwn()
            state = readLocal()
            if (got.isNotEmpty()) recount()
        }
        val named = current.values.flatMapTo(HashSet()) { v -> v.filesStated.map { it.id } }
        return ImportReport(added, updated, unchanged, beside, twins, id.takeIf { lines.isNotEmpty() }, got.values.count { it.id in named }, filesLeft)
    }

    /** What undoing an import did, or (from [planUndo]) would do. */
    class UndoReport(
        /** Entries the import added, now in Deleted (restorable). */
        val removed: Int,
        /** Entries the import changed, now saying again what they said before it (the import's version stays in their history). */
        val putBack: Int,
        /** Entries changed since the import: left exactly as they are. */
        val leftChanged: Int,
        /** Their names, for the person. */
        val leftNames: List<String>,
    )

    private class Undoing(val entry: EntryHistory, val before: EntryVersion?, /** How many of the entry's versions came before the import's first. */ val earlier: Int = 0)

    /** [id]'s entries that are still as the import left them, each with the version it had before (null: the import added it). */
    private fun undoable(id: String): Pair<List<Undoing>, List<String>> {
        val can = ArrayList<Undoing>(); val changed = ArrayList<String>()
        for (h in state.entries) {
            val first = h.versions.indexOfFirst { it.imp?.optString("id") == id && it.imp?.optBoolean("undo") == false }
            if (first < 0) continue
            val last = h.versions.last { it.imp?.optString("id") == id && it.imp?.optBoolean("undo") == false }
            val cur = h.current
            when {
                cur.imp?.optString("id") == id && cur.imp?.optBoolean("undo") == true -> {}            // undone already
                cur !== last -> changed += cur.title.ifBlank { "(no name)" }
                else -> can += Undoing(h, h.versions.getOrNull(first - 1), first)
            }
        }
        return can to changed
    }

    fun planUndo(id: String): UndoReport = undoable(id).let { (can, changed) ->
        UndoReport(can.count { it.before == null }, can.count { it.before != null }, changed.size, changed)
    }

    /**
     * UNDO AN IMPORT AS A WHOLE, in one write, by what eusafe already has for taking things back: an entry the
     * import ADDED goes to Deleted (restorable there, like anything deleted); an entry it CHANGED gets a new
     * version saying what it said before the import, marks and all (the import's version stays in its history).
     * An entry that was changed since the import is left exactly as it is, and named. Nothing is erased, so an
     * undo can itself be taken back, entry by entry; bringing the same file in again brings everything back.
     */
    fun undoImport(id: String): UndoReport {
        check(!readOnly) { "this vault was written by a newer eusafe: update eusafe before changing it" }
        val (can, changed) = undoable(id)
        var seq = state.maxSeq[deviceId] ?: 0L
        val now = clock()
        val lines = ArrayList<String>()
        for (u in can) {
            val cur = u.entry.current; val b = u.before
            val json = if (b == null) Edits.next(cur, cur.uid, deviceId, ++seq, now, null, deleted = true)
                else Edits.next(cur, cur.uid, deviceId, ++seq, now, EntryDraft.of(b), b.deleted, b.marks, restoring = b,
                    files = u.entry.takeIf { it.fileSet !== FileSet.EMPTY }?.let { e -> FileEdit(e.files, b.filesStated.filter { it.id !in e.fileSet.erasedIds }) },
                    // (a passkey the import brought goes off again with it: taken off, kept in the history, as any passkey taken off)
                    passkeys = u.entry.takeIf { it.passkeySet !== PasskeySet.EMPTY }?.let { e ->
                        val then = PasskeySet.of(e.versions.subList(0, u.earlier)).present.map { it.id }.toSet()
                        PasskeyEdit(e.passkeys, e.passkeys.filter { it.id in then })
                    })
            json.put("imp", JSONObject().put("id", id).put("undo", true).put("at", now).put("dev", deviceId).put("seq", json.optLong("seq")))
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            lines += Seal.seal(keys, bytes, random)
            bytes.fill(0)
        }
        if (lines.isNotEmpty()) {
            add(lines)
            pushOwn()
            state = readLocal()
        }
        return UndoReport(can.count { it.before == null }, can.count { it.before != null }, changed.size, changed)
    }

    /**
     * Favourite, tags, archived: a new version with the same content and the marks [change] gives.
     * Nothing is written when they are as they were, or for an entry that is not there or is deleted.
     */
    fun mark(uid: String, change: (Marks) -> Marks) {
        val h = state.entry(uid)?.takeIf { !it.deleted } ?: return
        val next = change(h.current.marks).normalized()
        if (next != h.current.marks.normalized()) save(uid, null, deleted = false, marks = next, openedIn = h.place)
    }

    fun delete(uid: String, openedIn: String? = null) { save(uid, null, deleted = true, openedIn = openedIn) }
    fun undelete(uid: String, openedIn: String? = null) { save(uid, null, deleted = false, openedIn = openedIn) }

    /** Make an old version the current one again (a new version with its content). */
    fun restore(version: EntryVersion, openedIn: String? = null) { save(version.uid, EntryDraft.of(version), deleted = false, restoring = version, openedIn = openedIn) }

    fun lock() { keys.wipe(); state = VaultState.EMPTY }

    /** An unsaved editor sealed with this vault's key, as entries are, under the draft tag ([ParkedEditor]). */
    fun sealDraft(p: ParkedEditor): String {
        val bytes = p.toJson().toString().toByteArray(Charsets.UTF_8)
        return try { Seal.sealAs(Seal.DRAFT, keys, bytes, random) } finally { bytes.fill(0) }
    }

    /** A draft [sealDraft] made with this vault's key; null for anything else. */
    fun openDraft(line: String): ParkedEditor? {
        val bytes = Seal.openAs(Seal.DRAFT, keys, line) ?: return null
        return try { ParkedEditor.parse(String(bytes, Charsets.UTF_8)) } finally { bytes.fill(0) }
    }

    /** The same vault on this device, kept in another folder (call [refresh] next). */
    fun withFolder(other: VaultFolder?): VaultSession = VaultSession(keys, deviceId, local, other, clock, random, rules).also { it.roomsDir = roomsDir; it.shareFolders = shareFolders }

    // ---- travel (2026-12-21; docs/EUSAFE.md §14.19) -------------------------------------

    /** Why this device cannot leave for a trip now, in words that finish "Not yet: …"; null when it can ([travel]). */
    fun travelRefusal(): String? = when {
        readOnly -> "this vault was written by a newer eusafe. Update eusafe first"
        folder == null -> "your vault is kept nowhere but on this device, so what you leave behind would be gone"
        folderStatus !is FolderStatus.Ok -> "your backup folder couldn't be read just now" + ((folderStatus as? FolderStatus.Unavailable)?.let { " (${it.reason})" } ?: "")
        pending -> "this device holds changes your backup folder does not have yet"
        else -> null
    }

    /** What can go on a trip: the vault's own entries as the person sees them (archived ones too). Never eusafe's own records, never what is shared. */
    fun travelChoices(): List<EntryHistory> = state.own.filter { !it.deleted && it.current.kind != EntryVersion.KIND_MADE && !Sharing.inner(it.current.kind) && !Sharing.reserved(it.uid) }

    /**
     * TRAVEL: EVERYTHING BUT [keep] IS TAKEN OFF THIS DEVICE, and a session that holds only [keep], with no
     * folder, is returned. Nothing is lost by it: it is refused unless EVERY line and file this device holds is
     * in the folder now (asked of the folder itself, line by line, after a fresh read), and the folder is never
     * written by it.
     *
     * What is left here says nothing of the rest. This device's copy is made anew: one file, its own, holding
     * one line per entry taken (the entry as it is now, said again by this device under the next numbers of its
     * own), and the sealed files those entries keep. No line of another device, no earlier version, no person,
     * collection, site setting, made password or breach answer, and no sealed file of anything left behind.
     * The caller drops the folder from the device's record FIRST (a stop half-way then leaves a device that
     * holds too much and says so by showing it, never one that quietly fetches everything back).
     *
     * COMING BACK is choosing the folder again: every line there is taken in ([refresh], line by line), and what
     * was written on the trip goes there as this device's newer lines.
     */
    fun travel(keep: Set<String>): VaultSession {
        refresh()
        travelRefusal()?.let { throw IllegalStateException(it) }
        val f = folder!!
        // The folder holds it all: every sealed line here is a line there, and every kept file is there whole.
        // (asked the way round that holds nothing of the folder: what is here, struck off as it is met there)
        val here = HashSet<String>(); val sizeThen = local.vaultSize(own)
        for (n in local.vaultFiles()) for (l in local.readVault(n).orEmpty().lineSequence()) l.trim().removePrefix("\uFEFF").trim().let { if (it.isNotEmpty()) here += it }
        for (n in f.vaultFiles()) LineTake.scan(f.openVault(n)) { here -= it; here.isNotEmpty() }
        if (here.any { judge(it) == LineTake.Judged.OPENS }) throw IllegalStateException("a line this device holds is not in your backup folder")
        val inFolder = f.blobs().associate { it.name to it.size }
        val blobsHere = local.blobs().mapTo(HashSet()) { it.name }
        for (ref in keptFiles().first.values) if (ref.blobName in blobsHere && inFolder[ref.blobName] == null)
            throw IllegalStateException("a file kept with an entry is not in your backup folder yet")
        for (cid in local.shareIds()) {
            val theirs = f.shareFiles(cid).flatMap { n -> f.readShare(cid, n).orEmpty().lineSequence().map { it.trim() }.toList() }.toSet()
            if (local.shareFiles(cid).any { n -> local.readShare(cid, n).orEmpty().lineSequence().any { it.isNotBlank() && it.trim() !in theirs } })
                throw IllegalStateException("something shared with you is not in your backup folder yet")
        }
        val stay = travelChoices().filter { it.uid in keep }
        var seq = state.maxSeq[deviceId] ?: 0L
        val now = clock()
        val lines = stay.map { h ->
            val json = Edits.next(h.current, h.uid, deviceId, ++seq, now, null, false,
                files = h.takeIf { it.fileSet !== FileSet.EMPTY }?.let { FileEdit(it.files, it.files) },
                passkeys = h.takeIf { it.passkeys.isNotEmpty() }?.let { PasskeyEdit(it.passkeys, it.passkeys) })
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            try { Seal.seal(keys, bytes, random) } finally { bytes.fill(0) }
        }
        val blobsKept = stay.flatMap { it.files }.mapTo(HashSet()) { it.blobName }
        // This device's copy, made anew. Its own file first (whole, in one safe write), then everything else goes.
        // (in this device's turn to write, and only if no other eusafe on it has saved since the folder was asked: that would be lost)
        local.alone(VaultFolder.WRITING) { sure ->
        if (!sure || local.vaultSize(own) != sizeThen || asides().isNotEmpty()) throw IllegalStateException("another eusafe on this device is saving to this vault: close it, then try again")
        if (lines.isEmpty()) local.deleteVault(own) else local.writeVault(own, lines.joinToString("\n", postfix = "\n"))
        for (n in local.vaultFiles()) if (n != own) local.deleteVault(n)
        for (b in local.blobs()) if (b.name !in blobsKept) local.deleteBlob(b.name)
        for (cid in local.shareIds()) local.dropShare(cid)
        val left = local.vaultFiles().filter { it != own } + local.blobs().map { it.name }.filter { it !in blobsKept } + local.shareIds()
        if (left.isNotEmpty()) throw java.io.IOException("some files could not be removed from this device (${left.size})")
        }
        return VaultSession(keys, deviceId, local, null, clock, random, rules).also { it.refresh() }
    }

    // ---- sharing (2026-12-15; docs/EUSAFE.md §14.11) ------------------------------------

    /** This vault's owner as others know them: the two public keys, and the name they chose to give (may be empty). */
    val me: Person get() = keys.share.person(myName)
    val myName: String get() = state.own(keys.share.person().uid)?.takeIf { !it.deleted }?.current?.let { Shares.personOf(it)?.name }.orEmpty()
    /** The owner's code, as text and as what a QR picture holds ([PersonCode]). */
    fun myCode(): String = PersonCode.make(keys.share, myName)

    private fun writable() = check(!readOnly) { "this vault was written by a newer eusafe: update eusafe before changing it" }

    /** The name this person gives themselves in their code and in collections. Kept as a person entry of their own. */
    fun setMyName(name: String) {
        writable()
        val p = keys.share.person(name)
        if (p.name == myName && state.own(p.uid)?.deleted == false) return
        save(p.uid, Shares.personDraft(p, "You", "self"))
    }

    /** The people this person knows, each with their entry (the owner's own entry is not among them). */
    fun people(): List<Pair<EntryHistory, Person>> = state.people.mapNotNull { h -> Shares.personOf(h.current)?.let { h to it } }.filter { !it.second.e.contentEquals(keys.share.ePub) }

    fun personBy(eKey: String): Pair<EntryHistory, Person>? = people().firstOrNull { it.second.eKey == eKey }

    /**
     * KEEP A PERSON, from their code or from a collection's member list. [checked]: "" (not checked), "scan" or
     * "words" (docs/EUSAFE.md §14.11: both vouch for the same fingerprint). A person already kept keeps their
     * name here and an earlier check. Returns the entry's uid.
     */
    fun addPerson(p: Person, checked: String = "", title: String = ""): String {
        writable()
        require(!p.e.contentEquals(keys.share.ePub)) { "That is your own code." }
        val had = state.own(p.uid)?.takeIf { !it.deleted }?.current
        val was = had?.field(Sharing.F_CHECKED).orEmpty()
        val now = if (checked.isEmpty()) was else "$checked ${clock()}"
        val name = title.ifBlank { had?.title.orEmpty() }
        if (had != null && now == was && name == had.title && Shares.personOf(had)?.name == p.name) return p.uid
        return save(p.uid, Shares.personDraft(p, name, now, had?.field(Sharing.F_ROOM).orEmpty()))
    }

    /** How a person was checked: "scan", "words" or "" (never), with when (0: never). */
    fun checkedHow(h: EntryHistory): Pair<String, Long> = h.current.field(Sharing.F_CHECKED).split(' ').let { (it.getOrNull(0).orEmpty()) to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }

    private fun record(cid: String, name: String, stateWord: String) {
        val uid = "share-$cid"
        val had = state.own(uid)?.takeIf { !it.deleted }?.current
        if (had != null && had.field(Sharing.F_STATE) == stateWord && had.title == name) return
        save(uid, EntryDraft(kind = Sharing.KIND_SHARE, title = name, fields = listOf(EntryVersion.Field(Sharing.F_STATE, stateWord, false)) + listOfNotNull(had?.fields?.firstOrNull { it.name == Sharing.F_UNDER })))
    }

    /**
     * THE PERSON'S WORD ON A CONTEST ([HiddenEntries]): where [over] and one of [under] claim an entry, [over]'s is the
     * right one. Kept in this vault's own record of each of [under], which nobody else can write; it stands for what
     * they may claim later too, and for as long as the record does (2026-12-26, docs/EUSAFE.md §14.54).
     */
    fun vouch(over: String, under: Collection<String>) {
        writable(); require(Sharing.isCid(over))
        for (cid in under) if (cid != over) {
            val had = state.own("share-$cid")?.takeIf { !it.deleted }?.current ?: continue
            // (one of the two is right: a word given the other way before is taken back)
            state.own("share-$over")?.takeIf { !it.deleted }?.current?.let { o -> val u = underOf(o); if (cid in u) saveUnder("share-$over", o, u - cid) }
            val u = underOf(had)
            if (over !in u) saveUnder("share-$cid", had, u + over)
        }
        state = readLocal()
    }
    private fun underOf(v: EntryVersion): Set<String> = v.field(Sharing.F_UNDER).split(' ').filter(Sharing::isCid).toSet()
    private fun saveUnder(uid: String, had: EntryVersion, u: Set<String>) {
        save(uid, EntryDraft.of(had).copy(fields = had.fields.filter { it.name != Sharing.F_UNDER } + (if (u.isEmpty()) emptyList() else listOf(EntryVersion.Field(Sharing.F_UNDER, u.joinToString(" "), false)))))
    }

    /** A new collection of this person's own, with themselves in it. */
    fun createShare(name: String, single: Boolean = false): String {
        writable()
        val cid = shares.create(Sharing.cleanName(name).ifBlank { "Shared" }, single, myName)
        record(cid, shares.views[cid]?.name.orEmpty(), Sharing.JOINED)
        state = readLocal()
        return cid
    }

    /** Join a collection shared with this person: its entries are among theirs from now on. */
    fun acceptShare(cid: String) { writable(); record(cid, shares.views[cid]?.name.orEmpty(), Sharing.JOINED); state = readLocal() }
    fun declineShare(cid: String) { writable(); record(cid, shares.views[cid]?.name.orEmpty(), Sharing.DECLINED); state = readLocal() }
    /** Stop showing and writing a collection. What was read stays read; only its owner's removal stops later lines being handed over. */
    fun leaveShare(cid: String) { writable(); record(cid, shares.views[cid]?.name.orEmpty(), Sharing.LEFT); state = readLocal() }

    /** The owner adds and removes members and renames ([Shares.change]): a new key for what is written after. */
    fun changeShare(cid: String, add: List<Person> = emptyList(), remove: Set<String> = emptySet(), name: String? = null) {
        writable()
        shares.change(cid, add, remove, name?.let { Sharing.cleanName(it).ifBlank { null } }, myName)
        if (name != null && state.shareState(cid) == Sharing.JOINED) record(cid, shares.views[cid]?.name.orEmpty(), Sharing.JOINED)
        state = readLocal()
        if (roomsDir != null && add.isNotEmpty()) refreshShares()
    }

    /**
     * MOVE AN ENTRY OF THE VAULT INTO A COLLECTION: written there first (what it holds now, not its earlier
     * versions, under a new id), then the vault's own goes to Deleted, where its history stays. A stop between
     * the two leaves both. Refused, in words, while it has files or passkeys: those are not shared yet.
     */
    fun moveToShare(uid: String, cid: String): String {
        writable()
        val h = state.entry(uid) ?: throw IllegalArgumentException("that entry is not in the vault")
        require(h.share == null) { "That entry is in a shared collection already." }
        require(!h.deleted && h.current.kind != EntryVersion.KIND_MADE && !Sharing.inner(h.current.kind)) { "That cannot be shared." }
        require(h.files.isEmpty()) { "This entry keeps files, and files are not shared yet. Take them off first (they stay in its history here)." }
        require(h.passkeys.isEmpty()) { "This entry keeps a passkey, and passkeys are not shared. Take it off first, or share the password alone." }
        check(state.shareState(cid) == Sharing.JOINED) { "that collection is not among yours" }
        val id = newUid()
        shares.save(cid, id, EntryDraft.of(h.current), false, Marks(favourite = h.current.favourite, tags = h.current.tags), null)
        state = readLocal()
        // the vault's own line ends, saying where the entry went (VaultState.movedTo): it is not shown as deleted
        val json = Edits.next(h.current, uid, deviceId, (state.maxSeq[deviceId] ?: 0L) + 1, clock(), null, true).put("moved", id).put("to", "$cid:$id")
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        add(listOf(Seal.seal(keys, bytes, random))); bytes.fill(0)
        pushOwn()
        state = readLocal()
        return id
    }

    /** A shared entry back into the vault alone: written here first, then deleted there (it stays in that collection's history). */
    fun moveToVault(uid: String): String {
        writable()
        val h = state.entry(uid) ?: throw IllegalArgumentException("that entry is not here")
        val cid = h.share ?: throw IllegalArgumentException("That entry is not shared.")
        check(uid !in state.unsure) { "this entry was claimed by two shared collections: say first, on the front page, that it is the right one" }
        val cur = h.current
        // Back where it was when this vault had it before (its history there goes on); a new entry of the vault's
        // own when it never was here. Nothing of the collection's history comes along.
        val id = state.before(h)?.uid ?: newUid()
        // (written into the vault's OWN entry of that id, or a new one: never into a collection's)
        check(state.entry(id)?.share == null) { "that entry cannot be taken back under its old id" }
        save(id, EntryDraft.of(cur), marks = Marks(favourite = cur.favourite, tags = cur.tags), openedIn = VAULT)
        shares.save(cid, uid, null, true, null, null)
        state = readLocal()
        return id
    }

    /** "Share…" on one entry: a collection of one, named after it, with [with] in it; the entry moves there. Returns the collection's id. */
    fun shareEntry(uid: String, with: List<Person>): String {
        val h = state.entry(uid) ?: throw IllegalArgumentException("that entry is not in the vault")
        val cid = createShare(h.current.title.ifBlank { "Shared entry" }, single = true)
        moveToShare(uid, cid)
        if (with.isNotEmpty()) changeShare(cid, add = with)
        if (roomsDir != null) refreshShares()
        return cid
    }

    /** End a collection this person owns: every entry back into the vault, every member removed. They keep what they saw. */
    fun stopSharing(cid: String) {
        writable()
        val v = shares.views[cid] ?: return
        check(v.mine) { "only the person who made a collection ends it" }
        // (by place, never by the id alone: an entry of another collection that is shown under one of these ids was moved
        //  out of ITS collection. What is hidden here is somebody's stand-in, or cannot be told from one: it ends with the
        //  collection, and stays in its history; 2026-12-25, §14.51)
        for (e in v.live) if (state.entry(e.uid)?.share == cid) moveToVault(e.uid) else shares.save(cid, e.uid, null, true, null, null)
        val others = shares.views[cid]?.members.orEmpty().map { it.eKey }.filter { it != keys.share.eKey }.toSet()
        if (others.isNotEmpty()) shares.change(cid, emptyList(), others, null)
        record(cid, v.name, Sharing.LEFT)
        state = readLocal()
    }

    fun exportShare(cid: String): String = shares.export(cid)

    /** Take a hand-over file in ([Shares.import]). Returns the collection's id and how many lines were new. */
    fun importShare(text: String): Pair<String, Int> {
        writable()
        return shares.import(text).also { state = readLocal() }
    }

    // ---- passkeys (2026-12-15; docs/EUSAFE.md §14.10) -----------------------------------

    /**
     * KEEP A NEW PASSKEY: on the login [uid], or (null) in a login of its own made from [fresh], in ONE version
     * either way, so that a stop leaves the passkey kept whole or not at all. Returns the entry's uid.
     */
    fun addPasskey(uid: String?, p: Passkey, fresh: EntryDraft? = null): String {
        val h = uid?.let { state.entry(it) }
        require(uid == null || (h != null && !h.deleted && h.current.kind == EntryVersion.KIND_LOGIN)) { "a passkey is kept with a login" }
        require(h?.share == null) { "A shared entry keeps no passkeys yet." }
        require(h != null || fresh != null) { "no login to keep the passkey with" }
        val have = h?.passkeys.orEmpty()
        return save(uid, if (h == null) fresh else null, passkeys = PasskeyEdit(have, have.filter { it.id != p.id } + p))
    }

    /** Take a passkey off its login. It stays in the entry's history, key and all: [putBackPasskey] undoes it. */
    fun removePasskey(uid: String, id: String) {
        val h = state.entry(uid) ?: return
        val have = h.passkeys
        if (have.none { it.id == id }) return
        save(uid, null, deleted = h.deleted, passkeys = PasskeyEdit(have, have.filter { it.id != id }))
    }

    /** A passkey that was taken off, on its login again. */
    fun putBackPasskey(uid: String, id: String) {
        val h = state.entry(uid) ?: return
        val p = h.passkeySet.removed.firstOrNull { it.id == id } ?: return
        save(uid, null, deleted = h.deleted, passkeys = PasskeyEdit(h.passkeys, h.passkeys + p))
    }

    /** [change] applied to one passkey of [uid] (its "last used", an app let use it); nothing is written when it gives the same. */
    fun changePasskey(uid: String, id: String, change: (Passkey) -> Passkey) {
        val h = state.entry(uid) ?: return
        val have = h.passkeys
        val old = have.firstOrNull { it.id == id } ?: return
        val new = change(old)
        if (new === old || VaultReader.canon(new.json) == VaultReader.canon(old.json)) return
        save(uid, null, deleted = h.deleted, passkeys = PasskeyEdit(have, have.map { if (it.id == id) new else it }))
    }

    /** A passkey signed just now: its "last used" is written, at most once in [Passkeys.USED_STEP_MS]. */
    fun usedPasskey(uid: String, id: String) {
        val now = clock()
        changePasskey(uid, id) { if (now - it.used < Passkeys.USED_STEP_MS && it.used <= now) it else Passkeys.used(it, now) }
    }

    // ---- files kept with entries (2026-12-15; docs/EUSAFE.md §14.8) ---------------------

    /** Where a file's sealed bytes are, as this device knows it. */
    enum class FileHere {
        /** In this device's copy, whole. */
        HERE,
        /** Its line has come and its bytes have not: another device added it and the folder does not hold it (yet). */
        WAITING,
        /** The folder holds something under its name that is not the whole file: still arriving, or damaged there. */
        INCOMPLETE,
        /** This device added it and no longer holds it. */
        LOST,
        /** Attached by a newer eusafe in a way this one does not read. */
        UNREADABLE,
    }

    /** Every kept file of the vault by id ([FileSet.kept]), with where its bytes are; as of the last [refresh] or change of files. */
    var filesHere: Map<String, FileHere> = emptyMap(); private set

    /** What the folder held under a file's name that did not open whole, by its length and time: looked at again only when those change. */
    private val badInFolder = HashMap<String, Pair<Long, Long>>()

    private fun keptFiles(): Pair<LinkedHashMap<String, FileRef>, Set<String>> {
        val kept = LinkedHashMap<String, FileRef>(); val erased = HashSet<String>()
        for (h in state.entries) {
            if (h.share != null) continue
            val fs = h.fileSet
            if (fs === FileSet.EMPTY) continue
            erased += fs.erasedIds
            for (r in fs.kept) kept.putIfAbsent(r.id, r)
        }
        // (a file erased on one entry and still kept by another, as an import can bring one file to two entries, is kept)
        erased.removeAll(kept.keys)
        return kept to erased
    }

    private fun recount(kept: Map<String, FileRef> = keptFiles().first) {
        if (kept.isEmpty()) { filesHere = emptyMap(); return }
        val mine = runCatching { local.blobs() }.getOrDefault(emptyList()).mapTo(HashSet()) { it.name }
        filesHere = kept.mapValues { (_, r) ->
            when {
                !r.usable -> FileHere.UNREADABLE
                r.blobName in mine -> FileHere.HERE
                r.blobName in badInFolder -> FileHere.INCOMPLETE
                r.by == deviceId -> FileHere.LOST
                else -> FileHere.WAITING
            }
        }
    }

    private fun ours(name: String): String? = FileRef.idOf(name) ?: FileRef.idOf(name.removePrefix(".").removeSuffix(".part")).takeIf { name.startsWith(".") && name.endsWith(".part") }

    /**
     * THE SEALED FILES, BROUGHT IN STEP, on every [refresh]. Lines say which files there are; this moves bytes.
     *  - a file a line names that this copy lacks and the folder holds is copied in, AND CHECKED WHOLE while it
     *    is copied (only a whole file is ever kept here; one that does not check is left and looked at again
     *    when the folder's copy changes);
     *  - a file this copy holds that the folder lacks (never pushed, deleted there, cut short there) is put there;
     *  - a file erased for good ([eraseFile]) is removed from both, by every device that learns of it;
     *  - a blob no line names is an add that never finished: removed from this copy after
     *    [FileRules.localMarginMs], and from the folder after [FileRules.folderMarginMs] (there its line may
     *    still be on its way; were it removed too soon, the device that added it holds it and puts it back).
     */
    private fun syncFiles() {
        val (kept, erased) = keptFiles()
        val now = clock()
        val mine = runCatching { local.blobs() }.getOrDefault(emptyList()).associateByTo(HashMap()) { it.name }
        if (kept.isEmpty() && erased.isEmpty() && mine.isEmpty() && (folder == null || folderStatus !is FolderStatus.Ok)) { filesHere = emptyMap(); filesPending = false; return }
        for (id in erased) FileRef.blobName(id).let { n -> if (n in mine) { runCatching { local.deleteBlob(n) }; mine.remove(n) } }
        for (b in mine.values.toList()) {
            val id = FileRef.idOf(b.name)
            if (id != null && id in kept) continue          // (a temp file of a kept file is not it: it goes with the rest)
            if (b.modified > 0 && now - b.modified > rules.localMarginMs) { runCatching { local.deleteBlob(b.name) }; mine.remove(b.name) }
        }
        var waiting = false
        if (folder != null && folderStatus is FolderStatus.Ok) try {
            val theirs = folder.blobs().associateBy { it.name }
            for ((_, ref) in kept) {
                if (!ref.usable) continue
                val name = ref.blobName; val l = mine[name]; val t = theirs[name]
                if (l == null && t != null) {
                    val seen = badInFolder[name]
                    if (seen != null && seen.first == t.size && seen.second == t.modified) continue
                    if (pull(ref)) badInFolder.remove(name) else badInFolder[name] = t.size to t.modified
                } else if (l != null && (t == null || t.size != l.size)) {
                    try { push(name) } catch (e: Exception) { waiting = true }
                }
                if (t == null) badInFolder.remove(name)
            }
            for (id in erased) theirs[FileRef.blobName(id)]?.let { runCatching { folder?.deleteBlob(it.name) } }
            for (t in theirs.values) {
                val id = ours(t.name) ?: continue
                if (FileRef.idOf(t.name) != null && (id in kept || id in erased)) continue
                if (t.modified > 0 && now - t.modified > rules.folderMarginMs) runCatching { folder?.deleteBlob(t.name) }
            }
        } catch (e: Exception) {
            waiting = true
        }
        filesPending = waiting
        recount(kept)
    }

    /** The folder's copy of [ref] into this device's, checked whole on the way; false (and nothing kept) when it is not the whole file. */
    private fun pull(ref: FileRef): Boolean {
        val f = folder ?: return false
        return try {
            (f.openBlob(ref.blobName) ?: return false).use { src ->
                local.writeBlob(ref.blobName) { out ->
                    Blob.read(ref, object : java.io.FilterInputStream(src) {
                        override fun read(): Int = super.read().also { if (it >= 0) out.write(it) }
                        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) out.write(b, off, it) }
                    }, null)
                }
            }
            true
        } catch (_: Exception) { false }
    }

    private fun push(name: String) {
        val f = folder ?: return
        (local.openBlob(name) ?: return).use { src -> f.writeBlob(name) { src.copyTo(it, 64 * 1024) } }
    }

    private fun entryForFiles(uid: String): EntryHistory {
        check(!readOnly) { "this vault was written by a newer eusafe: update eusafe before changing it" }
        val h = state.entry(uid) ?: throw IllegalArgumentException("that entry is not in the vault")
        require(h.share == null) { "A shared entry keeps no files yet. Files stay with entries of your own vault." }
        return h
    }

    /**
     * ADD A FILE to an entry: sealed from [input] (read to its end, never held whole; closed by the caller) into
     * this device's copy, then named by a new version of the entry, then put in the folder. The line is what
     * makes it an attachment: a stop before it leaves the entry as it was and a sealed file no line names,
     * which a later [refresh] removes; a stop after it leaves the attachment whole, and the folder gets it at
     * the next look. [replacing]: that file is taken off in the same version (it stays among the taken-off).
     */
    fun addFile(uid: String, name: String, input: java.io.InputStream, type: String = FileRef.typeOf(name), replacing: String? = null): FileRef {
        val h = entryForFiles(uid)
        require(!h.deleted) { "that entry is deleted: restore it first" }
        val have = h.files
        require(replacing == null || have.any { it.id == replacing }) { "the file to replace is not on that entry" }
        require(have.size - (if (replacing != null) 1 else 0) < rules.maxPerEntry) { "an entry holds at most ${rules.maxPerEntry} files" }
        val id = newUid()
        val key = ByteArray(32).also { random.nextBytes(it) }
        try {
            var w: Blob.Written? = null
            local.writeBlob(FileRef.blobName(id)) { out -> w = Blob.write(id, key, input, out, random, rules.chunk, rules.padFloor, rules.maxFile) }
            val written = w!!
            val held = keptFiles().first.values.sumOf { maxOf(0L, it.size) }
            if (held + written.size > rules.maxTotal) {
                runCatching { local.deleteBlob(FileRef.blobName(id)) }
                throw BlobException(BlobException.Problem.TOO_LARGE, "the vault would hold more than ${FileRef.sizeWords(rules.maxTotal)} of files, the most eusafe keeps (files taken off count until they are erased)")
            }
            val ref = FileRef.make(id, name, written.size, type, written.sha256, key, clock())
            save(uid, null, files = FileEdit(have, have.filter { it.id != replacing } + ref))
            val stated = state.entry(uid)?.files?.firstOrNull { it.id == id } ?: ref
            recount()
            return stated
        } finally { key.fill(0) }
    }

    /** Another file in a file's place: the new one added, the old one taken off, in one version. */
    fun replaceFile(uid: String, fileId: String, name: String, input: java.io.InputStream, type: String = FileRef.typeOf(name)): FileRef =
        addFile(uid, name, input, type, replacing = fileId)

    /** Take a file off an entry. Its sealed bytes stay (every version that named it still does): [putBackFile] undoes it. */
    fun removeFile(uid: String, fileId: String) {
        val h = entryForFiles(uid)
        val have = h.files
        if (have.none { it.id == fileId }) return
        save(uid, null, deleted = h.deleted, files = FileEdit(have, have.filter { it.id != fileId }))
        recount()
    }

    /** A file that was taken off, on the entry again. */
    fun putBackFile(uid: String, fileId: String) {
        val h = entryForFiles(uid)
        val ref = h.fileSet.removed.firstOrNull { it.id == fileId } ?: return
        require(h.files.size < rules.maxPerEntry) { "an entry holds at most ${rules.maxPerEntry} files" }
        save(uid, null, deleted = h.deleted, files = FileEdit(h.files, h.files + ref))
        recount()
    }

    /**
     * ERASE A FILE FOR GOOD: the one change in eusafe that cannot be taken back. A version of the entry says so
     * (it names the file's id; the name stays readable in the history), and from then on every device that
     * learns of it removes the sealed bytes from its own copy and from the folder, and never puts them back. A
     * device that has not learned of it yet may put the bytes in the folder once more; they go again when it does.
     */
    fun eraseFile(uid: String, fileId: String) {
        val h = entryForFiles(uid)
        if (h.fileSet.kept.none { it.id == fileId }) return
        val have = h.files
        save(uid, null, deleted = h.deleted, files = FileEdit(have, have.filter { it.id != fileId }, erase = listOf(fileId)))
        val name = FileRef.blobName(fileId)
        runCatching { local.deleteBlob(name) }
        if (folder != null && folderStatus is FolderStatus.Ok) runCatching { folder?.deleteBlob(name) }
        recount()
    }

    /**
     * The file's bytes into [out], from this device's copy, every piece checked ([Blob.read]). Throws
     * [BlobException] when it is not here or does not open whole: WHAT REACHED [out] BEFORE THAT IS NOT THE FILE.
     */
    fun readFile(ref: FileRef, out: java.io.OutputStream?) {
        val input = local.openBlob(ref.blobName) ?: throw BlobException(BlobException.Problem.NOT_HERE, whyNotHere(ref))
        input.use { Blob.read(ref, java.io.BufferedInputStream(it, 64 * 1024), out) }
    }

    /** This device's copy of [ref] did not open: take the folder's, if that is whole. True when it was replaced. */
    fun mendFile(ref: FileRef): Boolean {
        if (folder == null || folderStatus !is FolderStatus.Ok) return false
        return pull(ref).also { recount() }
    }

    /** Why a file's bytes are not on this device, in words for the person. */
    fun whyNotHere(ref: FileRef): String = when (filesHere[ref.id]) {
        FileHere.UNREADABLE -> "This file was attached by a newer eusafe in a way this one does not read. Update eusafe to open it."
        FileHere.INCOMPLETE -> "The folder holds this file, but not whole: it is still arriving, or it is damaged there. eusafe looks again each time it reads the folder. If it stays so, open eusafe on the device it was added on (with the folder in reach): it puts the file back."
        FileHere.LOST -> "This file was added on this device and its sealed copy is no longer here. If another device has it, it comes back through the folder; otherwise it is lost."
        else -> if (folder == null) "This file is not on this device, and no folder is chosen to bring it from."
            else "This file is not on this device yet. Its entry has arrived and the file itself has not: the device it was added on has not put it in the folder yet, or your sync program is still carrying it. If that device is gone and the folder never got the file, it is lost."
    }

    private fun pushOwn() {
        val f = folder ?: run { linesPending = true; return }
        if (folderStatus is FolderStatus.OtherVault || folderStatus is FolderStatus.Newer) { linesPending = true; return }
        try {
            sendOwn(f)
            folderStatus = FolderStatus.Ok(clock())
            linesPending = false
        } catch (e: Exception) {
            folderStatus = FolderStatus.Unavailable(e.message ?: e.javaClass.simpleName)
            linesPending = true
        } catch (e: OutOfMemoryError) {
            // (the save itself is on this device already)
            folderStatus = FolderStatus.Unavailable("there is more in it than this device has memory for")
            linesPending = true
        }
    }

    /**
     * What a save that was cut short left at the end of this device's own file: a last line with no line break
     * after it that does not open. An append writes the line and its break in one go, so such a tail is by
     * construction a write that never finished; it says nothing, and left in place it would be reported as a
     * damaged line for ever. Only that is taken off (in one safe write): a whole last line that merely lacks
     * its break stays, and so does everything that ends in a break, damaged or not.
     */
    private fun dropTornTail() = local.alone(VaultFolder.WRITING) { sure -> if (sure) dropTail() }   // (another eusafe in the middle of a save is not a torn end)
    private fun dropTail() {
        val text = local.readVault(own) ?: return
        // (made and never written to: the first save of all, ended before its first byte)
        if (text.isEmpty()) { runCatching { local.deleteVault(own) }; return }
        if (text.endsWith("\n")) return
        val tail = text.substringAfterLast('\n')
        val o = Seal.open(keys, tail)
        if (o is Seal.Opened.Ok) { o.plain.fill(0); return }
        if (o != Seal.Opened.Damaged && o != Seal.Opened.NotALine) return
        val rest = text.substring(0, text.length - tail.length)
        runCatching { if (rest.isEmpty()) local.deleteVault(own) else local.writeVault(own, rest) }
    }

    /** What the last [refresh] found wrong with the folder's copies (not with this device's own): said beside the reader's problems. */
    private fun readLocal(): VaultState {
        val damaged = HashMap<String, Int>()
        // (its length before its text: what is added in between is then read the next time)
        ownSize = local.vaultSize(own)
        val v = VaultReader.read(keys, local.vaultFiles().map { n -> n to local.readVault(n).orEmpty().also { if (n == own) headOf(it).let { h -> if (ownHead != null && h != ownHead) wrote.clear(); ownHead = h } } }, damaged)
        damagedIn = damaged
        val views = shares.views.values.toList()
        val left = folderSaid + shares.said
        if (views.isEmpty()) { contested = emptySet(); return if (left.isEmpty()) v else VaultState(v.entries, v.problems + left, v.maxSeq, v.versionCount) }
        // The entries of every collection the owner JOINED are entries like any other, each naming its collection.
        val records = v.entries.filter { it.uid.startsWith("share-") && !it.deleted && it.current.kind == Sharing.KIND_SHARE }.associateBy { it.uid.removePrefix("share-") }
        fun stands(cid: String) = records[cid]?.current?.field(Sharing.F_STATE)
        val shown = views.filter { it.tip != null && stands(it.cid) == Sharing.JOINED }
        val placed = placeShared(v, shown, views.filter { stands(it.cid) == Sharing.LEFT }, records)
        contested = placed.contested
        val said = shown.flatMap { s -> s.problems.map { "Shared \u201c${s.name}\u201d: $it" } }
        return VaultState((v.entries + placed.entries).sortedWith(compareBy({ it.current.title.lowercase() }, { it.uid })), v.problems + left + said, v.maxSeq, v.versionCount, views, placed.hidden, placed.unsure)
    }

    /** Ids that more than one place claims (the vault and a collection, or two collections), as of the last read: see [placeShared]. */
    private var contested: Set<String> = emptySet()

    private class Placed(val entries: List<EntryHistory>, val hidden: List<HiddenEntries>, val contested: Set<String>, val unsure: Set<String>)

    /**
     * AN ENTRY IS (PLACE, ID), NEVER THE ID ALONE (2026-12-25, docs/EUSAFE.md §14.48). Ids are 128 random bits and
     * never meet by chance, so an id that two places hold was WRITTEN to meet: by a member of a collection who
     * knows another collection's ids (one removed from it knows them for good), to stand in front of that entry
     * and receive what the person saves next. Until this day the collection whose id sorted first won, and a
     * collection's id is its maker's to choose. Now:
     *  - the vault's own entry of an id is the entry, as before, and a collection's of that id is not shown;
     *  - of two collections, the one this vault's own line says it moved the entry into ([moveToShare]'s "to",
     *    a word only the vault's key can write) holds it;
     *  - without such a word (an entry a released build moved, or one that only exists in a collection), the one in which
     *    THIS PERSON signed a version of it, where there is one such (§14.51). A signature is over the collection's id
     *    too, so nobody can carry it into another collection. It is asked in the vault's own word's absence only;
     *  - where this person's hand is in neither, or in both, NEITHER is shown, filled or written to. No order would do: not the
     *    ids' (chosen by their makers), not the times in the lines (written by their writers), and not which was
     *    joined first (a collection joined long ago can be given the id of an entry made yesterday).
     * Why not "the collection that claims many ids of another loses" (asked and tried, §14.51): the two are alike.
     * Which of them came second is written nowhere but in lines their own writers wrote, so a rule that hides the
     * claimant's hides the honest one's whenever the claimant writes as if it had been first.
     *  - and before that last, where the person SAID which of two is right ([vouch]), that one.
     * WHAT COMES OUT OF A CONTEST BY LEAVING ONE OF THE TWO IS SHOWN AND NOT TRUSTED (2026-12-26, §14.54): the one that
     * is left may have been the real one, and its stand-in would be filled and saved to as if nothing had been. So an
     * entry that a collection the person LEFT holds too is [VaultState.unsure] until their own hand or word is on it.
     * (Only one they left: a collection merely offered to them can put nothing in doubt.)
     * Every such id is said to the person, one sentence for each pair of places ([HiddenEntries]).
     */
    private fun placeShared(vault: VaultState, shown: List<ShareView>, gone: List<ShareView>, records: Map<String, EntryHistory>): Placed {
        val own = vault.entries
        val mine = own.mapTo(HashSet()) { it.uid }
        val movedTo = HashMap<String, String>()
        for (h in own) if (h.deleted) h.current.json.let { j ->
            val id = j.optString("moved"); val to = movedTo(j)
            if (id.isNotEmpty() && to != null) movedTo.putIfAbsent(id, to)
        }
        val claims = HashMap<String, MutableList<Pair<ShareView, EntryHistory>>>()
        for (s in shown.sortedBy { it.cid }) for (h in s.entries) if (h.versions.all(Sharing::mayBeShared)) claims.getOrPut(h.uid) { ArrayList(1) } += s to h
        val out = ArrayList<EntryHistory>(); val contested = HashSet<String>(); val unsure = HashSet<String>()
        val left = HashMap<String, MutableList<ShareView>>()
        for (s in gone.sortedBy { it.cid }) for (h in s.entries) if (h.uid in claims) left.getOrPut(h.uid) { ArrayList(1) } += s
        class Group(val why: HiddenEntries.Why, val from: List<ShareView>, val by: ShareView?) { val ids = ArrayList<String>(); val titles = ArrayList<String>() }
        val groups = LinkedHashMap<String, Group>()
        fun hide(why: HiddenEntries.Why, among: List<Pair<ShareView, EntryHistory>>, by: ShareView?) {
            val g = groups.getOrPut("$why ${among.joinToString { it.first.cid }} ${by?.cid}") { Group(why, among.map { it.first }, by) }
            g.ids += among[0].second.uid
            if (g.titles.size < 3) g.titles += Shown.name(among[0].second.current.title.ifBlank { "(untitled)" })
        }
        for ((uid, among) in claims.toSortedMap()) {
            if (uid in mine) {
                contested += uid
                for (a in among) hide(HiddenEntries.Why.VAULT, listOf(a), null)
                continue
            }
            val said = { a: ShareView, others: List<ShareView> -> others.all { o -> records[o.cid]?.let { a.cid in underOf(it.current) } == true } }
            if (among.size == 1) {
                val (s, h) = among[0]; out += h
                val too = left[uid].orEmpty()
                if (too.isNotEmpty() && movedTo[uid] != s.cid && uid !in s.byMe && !said(s, too)) { unsure += uid; hide(HiddenEntries.Why.UNSURE, too.map { it to h }, s) }
                continue
            }
            contested += uid
            val holder = movedTo[uid]?.let { c -> among.firstOrNull { it.first.cid == c } } ?: among.filter { uid in it.first.byMe }.singleOrNull()
                ?: among.singleOrNull { a -> said(a.first, among.filter { it !== a }.map { it.first }) }
            if (holder != null) {
                out += holder.second
                for (a in among) if (a !== holder) hide(HiddenEntries.Why.CLAIMED, listOf(a), holder.first)
            } else hide(HiddenEntries.Why.EITHER, among, null)
        }
        fun place(s: ShareView): HiddenEntries.Place {
            // (since when: the first of the last unbroken run of "joined" in this vault's own record)
            val since = records[s.cid]?.versions?.takeLastWhile { it.field(Sharing.F_STATE) == Sharing.JOINED }?.firstOrNull()?.at ?: 0L
            val known = s.owner?.let { o -> vault.people.any { h -> Shares.personOf(h.current)?.eKey == o.eKey } } == true
            val maker = if (s.mine) "you" else s.owner?.let { o -> if (known) Shown.name(vault.nameOf(o)) else "somebody not among your people (\u201c" + Shown.name(o.name.ifBlank { o.words.take(3).joinToString(" ") }) + "\u201d)" }.orEmpty()
            return HiddenEntries.Place(s.cid, s.name, s.mine, maker, since)
        }
        return Placed(out, groups.values.map { g -> HiddenEntries(g.why, g.from.map(::place), g.by?.let(::place), g.ids.size, g.titles, g.ids) }.sortedBy { it.why }, contested, unsure)
    }

    private fun newUid(): String = ByteArray(16).also { random.nextBytes(it) }.toHex()

    /** Every line of [a], then every line of [b] not already there; see the class note on cut-off lines. */
    internal fun union(a: String?, b: String?): String {
        val lines = LinkedHashSet<String>()
        for (t in listOfNotNull(a, b)) for (l in t.lineSequence()) if (l.isNotBlank()) lines += l.trim()
        // (a line that is only the beginning of another: in sorted order the next one begins with it, if any does.
        //  It was asked of every line against every other, the square of their number: docs/EUSAFE.md §14.48)
        val sorted = lines.sorted()
        val leftovers = HashSet<String>()
        for (i in 0 until sorted.size - 1) if (sorted[i + 1].startsWith(sorted[i]) && Seal.open(keys, sorted[i]) == Seal.Opened.Damaged) leftovers += sorted[i]
        val kept = lines.filter { it !in leftovers }
        return if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n")
    }
}
