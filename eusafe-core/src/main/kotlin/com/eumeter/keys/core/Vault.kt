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
    /**
     * An unsaved editor put away when the vault locked ([ParkedEditor]):
     * sealed, in a device's PRIVATE copy only — never written to the synced folder.
     */
    const val DRAFT = "unsaved-editor"
    const val EXT = ".eulock"
    const val FORMAT = 1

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

    val README_TEXT = """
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
    """.trimIndent() + "\n"
}

/** The eusafe/ directory, wherever it lives (a plain folder, or Android's SAF). */
interface VaultFolder {
    val label: String
    fun readText(name: String): String?
    fun writeText(name: String, text: String)
    fun vaultFiles(): List<String>
    fun readVault(name: String): String?
    /** Replace the whole file (atomically where the platform allows). */
    fun writeVault(name: String, text: String)
    /** Remove a [writeText] file (a missing one is fine). */
    fun deleteText(name: String) = writeText(name, "")
    /** Remove a vault file that holds nothing ([VaultSession]'s own file after a first save that was cut short). */
    fun deleteVault(name: String) = writeVault(name, "")
    /** Add one line, durably. */
    fun appendVault(name: String, line: String) = appendVaultLines(name, listOf(line))

    /** Add several lines in one write, durably. */
    fun appendVaultLines(name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        val now = readVault(name).orEmpty()
        writeVault(name, now + (if (now.isEmpty() || now.endsWith("\n")) "" else "\n") + lines.joinToString("\n", postfix = "\n"))
    }
}

/** A plain directory: the desktop's folder, and every device's private copy. */
class FileFolder(val root: File, override val label: String = root.path) : VaultFolder {
    private val vaultDir get() = File(root, Layout.VAULT)

    override fun readText(name: String): String? = File(root, name).takeIf { it.isFile }?.readText()

    override fun writeText(name: String, text: String) { root.mkdirs(); atomicWrite(File(root, name), text) }

    override fun deleteText(name: String) { File(root, name).delete() }

    override fun vaultFiles(): List<String> =
        vaultDir.listFiles()?.filter { it.isFile && Layout.isVaultFile(it.name) }?.map { it.name }?.sorted().orEmpty()

    override fun readVault(name: String): String? = File(vaultDir, name).takeIf { it.isFile }?.readText()

    override fun writeVault(name: String, text: String) { vaultDir.mkdirs(); atomicWrite(File(vaultDir, name), text) }

    override fun deleteVault(name: String) { File(vaultDir, name).delete() }

    /** Appended and flushed to the disk; a torn last line gets its newline first (eu-common's SafeFile). */
    override fun appendVaultLines(name: String, lines: List<String>) {
        if (lines.isEmpty()) return
        com.eumeter.common.SafeFile.appendLines(File(vaultDir, name), lines)
    }

    /** The family's safe write (eu-common): temp `.<name>.part` — a dot-name, so [Layout.isVaultFile] never lists it. */
    private fun atomicWrite(target: File, text: String) = com.eumeter.common.SafeFile.writeText(target, text)
}

/** Every version of one entry, oldest first; the last is the entry. */
class EntryHistory(val uid: String, val versions: List<EntryVersion>) {
    val current: EntryVersion get() = versions.last()
    val deleted: Boolean get() = current.deleted
}

class VaultState(
    val entries: List<EntryHistory>,
    /** Plain sentences, one per file with something wrong. Never fatal. */
    val problems: List<String>,
    val maxSeq: Map<String, Long>,
    val versionCount: Int,
) {
    val live: List<EntryHistory> get() = entries.filter { !it.deleted }
    val bin: List<EntryHistory> get() = entries.filter { it.deleted }
    /** Deleted entries as a person sees them: a forgotten site's settings are not among them ([sites] has its own page). */
    val binShown: List<EntryHistory> get() = bin.filter { h -> h.versions.none { it.kind == EntryVersion.KIND_SITE } }
    /**
     * What the person keeps and sees as entries, of every kind ([Kinds]): not [made], not a site's settings,
     * and not what is [archived].
     */
    val kept: List<EntryHistory> get() = live.filter { it.current.kind != EntryVersion.KIND_MADE && it.current.kind != EntryVersion.KIND_SITE && !it.current.archived }
    /** Put away by the person: out of the lists and never offered for filling, restorable. Not deleted. */
    val archived: List<EntryHistory> get() = live.filter { it.current.archived && it.current.kind != EntryVersion.KIND_SITE }
    /** Passwords made for a site and not yet a login ([Made]), newest first. */
    val made: List<EntryHistory> get() = live.filter { it.current.kind == EntryVersion.KIND_MADE && !it.current.archived }.sortedByDescending { it.current.at }
    /** THE ONLY ENTRIES EVER OFFERED AT A LOGIN BOX: logins, not archived. No other kind is filled. */
    val logins: List<EntryHistory> get() = live.filter { it.current.kind == EntryVersion.KIND_LOGIN && !it.current.archived }
    /** How passwords are made per site ([SiteMemory]), the most recently set first. */
    val sites: List<EntryHistory> get() = live.filter { it.current.kind == EntryVersion.KIND_SITE }.sortedByDescending { it.current.at }
    fun entry(uid: String): EntryHistory? = entries.firstOrNull { it.uid == uid }

    companion object { val EMPTY = VaultState(emptyList(), emptyList(), emptyMap(), 0) }
}

object VaultReader {
    /** Opens every line of every file; skips (and reports) what it can't read. */
    fun read(keys: VaultKeys, files: List<Pair<String, String>>): VaultState {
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
) {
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
    private val own = Layout.ownFile(deviceId)

    var state: VaultState = VaultState.EMPTY; private set
    var folderStatus: FolderStatus = if (folder == null) FolderStatus.NotChosen else FolderStatus.Unavailable("not read yet"); private set

    /** True when this device has changes the folder doesn't have yet. */
    var pending: Boolean = false; private set

    val readOnly: Boolean get() = folderStatus is FolderStatus.Newer

    fun refresh() {
        local.readText(Layout.HEADER).let(Layout::parseHeader)?.let { h ->
            if (h.format > Layout.FORMAT) { folderStatus = FolderStatus.Newer(h.format); state = readLocal(); return }
        }
        dropTornTail()
        if (folder != null) {
            try {
                val header = Layout.parseHeader(folder.readText(Layout.HEADER))
                // No header but sealed lines: whose are they? A folder holding
                // only another phrase's lines is another vault, header or not.
                val foreignOnly = if (header?.keyId != null) null else
                    folder.vaultFiles().flatMap { n -> folder.readVault(n).orEmpty().lineSequence().mapNotNull(Seal::keyIdOf).toList() }
                        .toSet().takeIf { it.isNotEmpty() && keys.keyId !in it }
                // No header to say the format, and lines of a later one ("EL2 …"): a newer eusafe's vault whose
                // header was lost. Nothing is written there (a header of ours would call it format 1).
                val newerLines = if (header != null) null else
                    folder.vaultFiles().flatMap { n -> folder.readVault(n).orEmpty().lineSequence().mapNotNull(Seal::newerFormatOf).toList() }.maxOrNull()
                when {
                    header != null && header.format > Layout.FORMAT -> folderStatus = FolderStatus.Newer(header.format)
                    newerLines != null -> folderStatus = FolderStatus.Newer(newerLines)
                    header?.keyId != null && header.keyId != keys.keyId -> folderStatus = FolderStatus.OtherVault(header.keyId)
                    foreignOnly != null -> folderStatus = FolderStatus.OtherVault(foreignOnly.first())
                    else -> {
                        if (header == null) {
                            folder.writeText(Layout.HEADER, Layout.header(keys.keyId, clock()))
                        }
                        if (folder.readText(Layout.README) == null) folder.writeText(Layout.README, Layout.README_TEXT)
                        val names = (local.vaultFiles() + folder.vaultFiles()).toSortedSet()
                        val held = LinkedHashSet<String>(); val inFolder = HashSet<String>()
                        for (name in names) {
                            val mine = local.readVault(name)
                            val theirs = folder.readVault(name)
                            val both = union(mine, theirs)
                            // (a file that is in the folder and empty is taken as it is: the reader then says so)
                            if (both != mine.orEmpty() || (mine == null && name != own)) local.writeVault(name, both)
                            for (l in both.lineSequence()) if (l.isNotBlank()) held += l.trim()
                            for (l in (if (name == own || theirs == null) both else theirs).lineSequence()) if (l.isNotBlank()) inFolder += l.trim()
                            if (name == own && both != theirs.orEmpty()) folder.writeVault(own, both)
                            // Another device's file MISSING from the folder (deleted
                            // there, or lost by a sync tool) is put back from this
                            // copy, so the folder alone stays enough to recover.
                            // Only ever when absent: a present one is its owner's.
                            if (name != own && theirs == null && both.isNotEmpty()) folder.writeVault(name, both)
                        }
                        // Lines of ANOTHER device's file that this device holds and the folder holds nowhere: its
                        // file there was cut short, or an older copy of it was put back (by a sync tool, or by its
                        // owner after losing the end of its own copy). That file is its owner's to write, and the
                        // owner may never have these lines again; so they are carried in this device's own file,
                        // where every device reads them like any other line. Without this the folder alone is not
                        // the whole vault, and two devices can hold different histories for good.
                        val carry = held.filter { it !in inFolder && Seal.open(keys, it) is Seal.Opened.Ok }
                        if (carry.isNotEmpty()) {
                            local.appendVaultLines(own, carry)
                            folder.writeVault(own, local.readVault(own).orEmpty())
                        }
                        folderStatus = FolderStatus.Ok(clock())
                    }
                }
            } catch (e: Exception) {
                folderStatus = FolderStatus.Unavailable(e.message ?: e.javaClass.simpleName)
            }
        }
        if (local.readText(Layout.HEADER) == null) local.writeText(Layout.HEADER, Layout.header(keys.keyId, clock()))
        state = readLocal()
        pending = folderStatus !is FolderStatus.Ok && local.readVault(own) != null
    }

    /** Save a new version; returns the entry's uid. [draft] null = keep content (delete/undelete). */
    fun save(uid: String?, draft: EntryDraft?, deleted: Boolean = false, marks: Marks? = null, restoring: EntryVersion? = null): String {
        check(!readOnly) { "this vault was written by a newer eusafe — update eusafe before changing it" }
        val id = uid ?: newUid()
        val previous = state.entry(id)?.current
        val seq = (state.maxSeq[deviceId] ?: 0L) + 1
        val json = Edits.next(previous, id, deviceId, seq, clock(), draft, deleted, marks, restoring)
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val line = Seal.seal(keys, bytes, random)
        bytes.fill(0)
        local.appendVault(own, line)
        pushOwn()
        state = readLocal()
        return id
    }

    class ImportReport(val added: Int, val updated: Int, val unchanged: Int)

    /**
     * Bring a batch in, in ONE write: every item becomes an entry (or a new
     * version of the entry an earlier import of the same item made), with its
     * old passwords as history the first time. An item whose content hasn't
     * changed since the last import adds nothing.
     */
    fun importItems(items: List<Import.Item>): ImportReport {
        check(!readOnly) { "this vault was written by a newer eusafe — update eusafe before changing it" }
        var seq = state.maxSeq[deviceId] ?: 0L
        val now = clock()
        val current = HashMap<String, EntryVersion>()
        val lines = ArrayList<String>()
        var added = 0; var updated = 0; var unchanged = 0
        fun put(json: JSONObject): EntryVersion {
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            lines += Seal.seal(keys, bytes, random)
            bytes.fill(0)
            return EntryVersion(json, own).also { current[it.uid] = it }
        }
        for (item in items) {
            // eusafe's own export names the entry itself: brought back into the vault it came from it changes
            // nothing, and in another vault it is the same entry. Everything else gets an id from its source.
            val uid = item.sourceKey.removePrefix(Export.KEY_PREFIX).takeIf { it != item.sourceKey && Regex("[0-9A-Za-z-]{8,64}").matches(it) }
                ?: ("imp-" + sha256(item.sourceKey.toByteArray(Charsets.UTF_8)).toHex().take(32))
            var prev = current[uid] ?: state.entry(uid)?.current
            val draft = item.draft.normalized()
            // What the source says of favourite, tags and archived (null: it says nothing, and what is here stays).
            val marks = item.marks?.normalized()
            if (prev != null && EntryDraft.of(prev).normalized() == draft && prev.deleted == item.deleted &&
                (marks == null || prev.marks.normalized() == marks)) { unchanged++; continue }
            if (prev == null) {
                for ((time, old) in item.history) prev = put(Edits.next(prev, uid, deviceId, ++seq, time, draft.copy(password = old), false))
                added++
            } else updated++
            put(Edits.next(prev, uid, deviceId, ++seq, now, draft, item.deleted, marks))
        }
        if (lines.isNotEmpty()) {
            local.appendVaultLines(own, lines)
            pushOwn()
            state = readLocal()
        }
        return ImportReport(added, updated, unchanged)
    }

    /**
     * Favourite, tags, archived: a new version with the same content and the marks [change] gives.
     * Nothing is written when they are as they were, or for an entry that is not there or is deleted.
     */
    fun mark(uid: String, change: (Marks) -> Marks) {
        val now = state.entry(uid)?.current?.takeIf { !it.deleted } ?: return
        val next = change(now.marks).normalized()
        if (next != now.marks.normalized()) save(uid, null, deleted = false, marks = next)
    }

    fun delete(uid: String) { save(uid, null, deleted = true) }
    fun undelete(uid: String) { save(uid, null, deleted = false) }

    /** Make an old version the current one again (a new version with its content). */
    fun restore(version: EntryVersion) { save(version.uid, EntryDraft.of(version), deleted = false, restoring = version) }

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
    fun withFolder(other: VaultFolder?): VaultSession = VaultSession(keys, deviceId, local, other, clock, random)

    private fun pushOwn() {
        val f = folder ?: run { pending = true; return }
        if (folderStatus is FolderStatus.OtherVault || folderStatus is FolderStatus.Newer) { pending = true; return }
        try {
            val both = union(local.readVault(own), f.readVault(own))
            if (both != local.readVault(own).orEmpty()) local.writeVault(own, both)
            f.writeVault(own, both)
            folderStatus = FolderStatus.Ok(clock())
            pending = false
        } catch (e: Exception) {
            folderStatus = FolderStatus.Unavailable(e.message ?: e.javaClass.simpleName)
            pending = true
        }
    }

    /**
     * What a save that was cut short left at the end of this device's own file: a last line with no line break
     * after it that does not open. An append writes the line and its break in one go, so such a tail is by
     * construction a write that never finished; it says nothing, and left in place it would be reported as a
     * damaged line for ever. Only that is taken off (in one safe write): a whole last line that merely lacks
     * its break stays, and so does everything that ends in a break, damaged or not.
     */
    private fun dropTornTail() {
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
    private fun readLocal(): VaultState =
        VaultReader.read(keys, local.vaultFiles().map { it to local.readVault(it).orEmpty() })

    private fun newUid(): String = ByteArray(16).also { random.nextBytes(it) }.toHex()

    /** Every line of [a], then every line of [b] not already there; see the class note on cut-off lines. */
    internal fun union(a: String?, b: String?): String {
        val lines = LinkedHashSet<String>()
        for (t in listOfNotNull(a, b)) for (l in t.lineSequence()) if (l.isNotBlank()) lines += l.trim()
        val leftovers = lines.filter { l ->
            Seal.open(keys, l) == Seal.Opened.Damaged && lines.any { it != l && it.startsWith(l) }
        }.toSet()
        val kept = lines.filter { it !in leftovers }
        return if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n")
    }
}
