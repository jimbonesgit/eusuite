package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

/**
 * Bringing a vault in from another password manager, from that manager's OWN
 * export file where it has one (docs/EUSAFE.md §14.6): 1Password's .1pux,
 * Bitwarden's and Proton Pass's JSON, KeePass's XML, Dashlane's ZIP, and the
 * CSV files of those, of the browsers, of LastPass, NordPass and KeePassXC.
 * Which one a file is, is told from the file itself ([read]), never asked.
 *
 * THE RULE: nothing is silently dropped. Every item becomes an entry of the
 * kind it is ([Kinds]); a value eusafe has no named place for becomes an extra
 * field under the name it had (hidden when it was secret in the source, and
 * never shown openly because a kind's table would show it so); a folder
 * becomes a tag; an archived item arrives archived, one from the other
 * manager's bin arrives in Deleted; the older passwords a file holds arrive as
 * the entry's history; the times it was made and last changed are kept. What
 * cannot come over (attached files, passkeys) is counted and NAMED in
 * [Batch.warnings]; what is left behind because eusafe has no use for it is
 * said in [Batch.left].
 *
 * A file that is cut short, is not what it looks like, or is larger than any
 * export is refused whole, in words: never read in part.
 *
 * Every item gets an id from its source ([Item.sourceKey]), so bringing the
 * same export in again finds the same entries ([VaultSession.planImport]).
 */
object Import {

    class Item(
        /** Stable within its source: re-importing the same item finds the same entry. */
        val sourceKey: String,
        val draft: EntryDraft,
        /** In the bin where it came from (or deleted, in eusafe's own export): it arrives in Deleted, restorable. */
        val deleted: Boolean = false,
        /** Older passwords, oldest first, with when they stopped being current (ms). */
        val history: List<Pair<Long, String>> = emptyList(),
        /** What it was in the source ("Login", "Credit Card" …), for the preview. */
        val category: String,
        /**
         * Favourite, tags and archived as the source says them; null: the source says nothing of them, and an
         * entry that is already here keeps its own.
         */
        val marks: Marks? = null,
        /** When it was made and when it was last changed where it came from (ms since 1970); null: the file does not say. */
        val created: Long? = null,
        val changed: Long? = null,
        /** The files that come with it ([Batch.files] gives their bytes when the batch is brought in). */
        val files: List<Attached> = emptyList(),
        /** The passkeys that come with it (a login's), private keys and all: only from a file that carries them in a form eusafe reads ([Passkeys.imported]). */
        val passkeys: List<Passkey> = emptyList(),
    )

    /**
     * A file attached to an item where it came from. [key] names its bytes within the source ([Files.each]);
     * [size] is what the source says (-1: it does not). [ref]: it is eusafe's own, sealed already (an export
     * with its files): it is taken as it is, under the id and key it has.
     */
    class Attached(val name: String, val size: Long, val key: String, val ref: FileRef? = null)

    /**
     * The bytes of a batch's attached files, read from the source again when the batch is brought in: [each]
     * walks the source once and hands [take] every file whose key is [wanted], as a stream to read there and
     * then (never closed by the taker, never kept whole). A file the source names and does not hold is simply
     * not handed over; whoever asked says so.
     */
    fun interface Files { fun each(wanted: Set<String>, take: (key: String, input: InputStream) -> Unit) }

    class Batch(
        val source: String, val items: List<Item>,
        /** What could NOT come over and the person has to keep by other means: each a sentence that names it. */
        val warnings: List<String>,
        /** What was left behind because eusafe has no place or use for it: each a plain sentence. */
        val left: List<String> = emptyList(),
        /** Where the items' attached files are read from; null when the batch has none it can bring. */
        val files: Files? = null,
        /** An authenticator app's one-time codes ([Authenticators]): each is placed in the vault by its key ([Authenticators.place]). */
        val codes: Boolean = false,
        /**
         * WHAT THE FILE HOLDS AND THIS BATCH DOES NOT (2026-12-23): an item that could not be read, each by the name
         * the file gives it and why. Nothing in an export goes missing without a word: the look before the yes and
         * the result both name these.
         */
        val missed: List<Missed> = emptyList(),
    ) {
        /** How many files come with the items, and what the source says they weigh together (those it gives a size for). */
        val fileCount: Int get() = if (files == null) 0 else items.sumOf { it.files.size }
        val fileBytes: Long get() = if (files == null) 0 else items.sumOf { i -> i.files.sumOf { maxOf(0L, it.size) } }
        val byCategory: Map<String, Int> get() = items.groupingBy { it.category }.eachCount()
        /** How many of each kind, in the order home shows the kinds ([Kinds.ALL]); a kind eusafe does not know last. */
        val byKind: List<Pair<String, Int>> get() {
            val n = items.groupingBy { it.draft.kind }.eachCount()
            return Kinds.ALL.mapNotNull { k -> n[k.id]?.let { k.one to it } } + n.filterKeys { Kinds.of(it) == null }.map { it.key to it.value }
        }
    }

    /** An item of a file that is not in its batch: its name there (never anything it held) and why. */
    class Missed(val name: String, val why: String)

    /** What a chosen file is: a batch to look at, or eusafe's own encrypted export, which wants its passphrase first. */
    sealed interface Read {
        class Plain(val batch: Batch) : Read
        /** [files]: the export came with its files (a ZIP of the sealed export and the sealed files): where they are read from. */
        class Sealed(val text: String, val files: Files? = null) : Read
        /**
         * Another app's file that is protected with a password of its own ([Authenticators]): [what] it is and
         * [ask] what to type, in the person's words; [open] gives its batch, null for a wrong password, and a
         * refusal in words for a file that is damaged. The password is the caller's to wipe.
         */
        class Locked(val what: String, val ask: String, val open: (CharArray) -> Batch?) : Read
    }

    /** The file's batch; an encrypted eusafe export is refused here ([readAny] hands it over to be opened). */
    fun read(fileName: String, open: () -> InputStream): Batch = when (val r = readAny(fileName, open)) {
        is Read.Plain -> r.batch
        is Read.Sealed -> throw IllegalArgumentException("this is an encrypted eusafe export: it is opened with its passphrase")
        is Read.Locked -> throw IllegalArgumentException("this file is protected with a password: it is opened with that")
    }

    /**
     * Which reader fits, told from the file's own first bytes and, for text, its shape and header; the name only
     * helps where the bytes say nothing. Every failure is an [IllegalArgumentException] (or an I/O one) with words.
     */
    fun readAny(fileName: String, open: () -> InputStream): Read = try {
        open().use { raw ->
            val input = BufferedInputStream(raw, 64 * 1024)
            input.mark(16)
            val head = ByteArray(8); var n = 0
            while (n < head.size) { val k = input.read(head, n, head.size - n); if (k < 0) break; n += k }
            input.reset()
            val lower = fileName.lowercase()
            fun starts(vararg b: Int) = n >= b.size && b.indices.all { head[it].toInt() and 0xff == b[it] }
            when {
                n == 0 -> throw IllegalArgumentException("the file is empty")
                starts(0x50, 0x4b, 0x03, 0x04) || starts(0x50, 0x4b, 0x05, 0x06) || ((lower.endsWith(".1pux") || lower.endsWith(".zip")) && !starts('{'.code)) ->
                    ImportFormats.zip(input, open)
                starts(0x03, 0xd9, 0xa2, 0x9a) -> throw IllegalArgumentException(
                    "this is a KeePass database (.kdbx), which eusafe does not read yet. In KeePass: File › Export › KeePass XML (2.x). " +
                        "In KeePassXC: Database › Export › CSV. Bring that file in, then delete it")
                else -> {
                    val text = decode(bounded(input))
                    if (Export.isSealed(text)) Read.Sealed(text) else Authenticators.locked(text) ?: Read.Plain(readText(text))
                }
            }
        }
    } catch (e: StackOverflowError) {
        throw IllegalArgumentException("this file is nested too deeply to be a password export")
    } catch (e: OutOfMemoryError) {
        throw IllegalArgumentException("this file is too large to be read on this device")
    } catch (e: org.json.JSONException) {
        // (never the parser's own message: Android's ends with the text it was reading, which here is every password in the file)
        throw IllegalArgumentException("this file looks like JSON and cannot be read as it; is it whole?")
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (e: java.io.IOException) {
        throw IllegalArgumentException("this file cannot be read whole (${e.message ?: e.javaClass.simpleName}); is it cut short?")
    } catch (e: RuntimeException) {
        throw IllegalArgumentException("this file is not an export eusafe can read (${e.javaClass.simpleName})")
    }

    /** A text file's batch: JSON, XML or CSV, by its first character; then by what it holds. */
    internal fun readText(text: String): Batch {
        val t = text.trimStart()
        return when {
            t.startsWith("-----BEGIN PGP") -> throw IllegalArgumentException(
                "this file is encrypted (PGP). Export again without encryption, bring that file in, then delete it")
            t.startsWith("[") -> Authenticators.jsonList(org.json.JSONArray(t))
            t.startsWith("{") -> ImportFormats.json(t)
            Authenticators.isLinks(t) -> Authenticators.links(t)
            t.startsWith("AUTHENTICATORPRO") || t.startsWith("AuthenticatorPro") -> throw IllegalArgumentException(
                "this is an encrypted Stratum (Authenticator Pro) backup, which eusafe does not open. In that app choose Backup › URI list, bring that file in, then delete it")
            t.startsWith("<") -> ImportFormats.keepassXml(t)
            else -> csv(text)
        }
    }

    /**
     * The most of a file that is read: far above any real export (a 1Password export of thousands of items is a
     * few megabytes), and what keeps a file that is something else (or a small ZIP that unpacks to gigabytes)
     * from being read until memory runs out.
     */
    const val MAX_BYTES = 64 * 1024 * 1024

    /** The whole of a chosen file as text; a file over [MAX_BYTES] is refused in words. */
    fun text(open: () -> InputStream): String = open().use { decode(bounded(it)) }

    /** UTF-8, or UTF-16 where the file starts with its byte-order mark (a spreadsheet's "Unicode text"); a mark is taken off. */
    internal fun decode(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xff.toByte() && b[1] == 0xfe.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xfe.toByte() && b[1] == 0xff.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        else -> b.toString(Charsets.UTF_8).removePrefix("﻿")
    }

    internal fun bounded(input: InputStream, max: Int = MAX_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            require(out.size() + n <= max) { "this file is too large to be a password export (over ${MAX_BYTES / (1024 * 1024)} MB)" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ---- an entry of the kind it is -----------------------------------------------------

    /** One value on its way into an entry: for the kind's field [name]; [hidden] as the source kept it. */
    internal class V(val name: String, val value: String, val hidden: Boolean = false)

    /**
     * An entry of [kind] from what a source holds. [own] are values for the kind's own fields, by the names in
     * [Kinds]; one that is blank is left out, and one that cannot sit there goes among the entry's other fields
     * under the same name: a name the kind does not have, a second value for one field, or A VALUE THE SOURCE
     * KEPT HIDDEN FOR A FIELD THE KIND SHOWS OPENLY (the kind's table decides how its own fields are shown, and
     * nothing that was secret is un-hidden by coming over). A username, password, website or one-time-code key
     * for a kind with no such slot becomes a field too. Nothing given is dropped.
     */
    internal fun shaped(
        kind: String, title: String, user: String = "", password: String = "", urls: List<String> = emptyList(), notes: String = "",
        totp: String = "", own: List<V> = emptyList(), extra: List<EntryVersion.Field> = emptyList(),
    ): EntryDraft {
        val k = Kinds.of(kind) ?: Kinds.of(EntryVersion.KIND_NOTE)!!
        val fields = ArrayList<EntryVersion.Field>(); val more = ArrayList<EntryVersion.Field>()
        for (v in own) {
            if (v.value.isBlank()) continue
            val f = k.field(v.name)?.takeIf { it.slot == Kinds.Slot.FIELD }
            if (f == null || (v.hidden && !f.hidden) || fields.any { it.name == f.name }) more += EntryVersion.Field(v.name, v.value, v.hidden)
            else fields += EntryVersion.Field(f.name, v.value, f.hidden)
        }
        var u = user; var p = password; var t = totp; var w = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (u.isNotBlank() && !k.has(Kinds.Slot.USER)) { more += EntryVersion.Field("Username", u, false); u = "" }
        if (p.isNotEmpty() && !k.has(Kinds.Slot.PASSWORD)) { more += EntryVersion.Field("Password", p, true); p = "" }
        if (t.isNotBlank() && !k.has(Kinds.Slot.TOTP)) { more += EntryVersion.Field("Authenticator code", t, true); t = "" }
        if (w.isNotEmpty() && !k.has(Kinds.Slot.URLS)) { w.forEach { more += EntryVersion.Field("Website", it, false) }; w = emptyList() }
        return Kinds.finished(EntryDraft(k.id, title, u, p, w, notes, t, fields + more + extra))
    }

    /** What an item is called in the preview: its kind's name. */
    internal fun categoryOf(d: EntryDraft): String = Kinds.of(d.kind)?.one ?: d.kind

    /** A network's security as eusafe's Wi-Fi entry says it; "" for words it does not know (the source's own stay beside it). */
    internal fun wifiSecurity(s: String): String = s.trim().lowercase().let { v ->
        when {
            v.isEmpty() -> ""
            v == "none" || v == "open" || v.startsWith("no ") -> WifiQr.OPEN
            "wep" in v -> WifiQr.WEP
            "wpa" in v || "psk" in v || "sae" in v -> WifiQr.WPA
            else -> ""
        }
    }

    /** Fields that keep an address eusafe does not match by: said by name, so a file brought in again is known again ([VaultSession.planImport]). */
    const val MORE_ADDRESSES = "Further addresses"
    const val NEVER_MATCHED = "Website (never matched)"

    /** A name that says its value is a secret, where the file itself cannot say so (a CSV column, a note's line). */
    internal fun secretName(name: String): Boolean = name.lowercase().let { h ->
        "pass" in h || "secret" in h || "pin" in h || "cvv" in h || "cvc" in h || "security code" in h || "private key" in h
    }

    /** A time a file gives as text or a number: ISO 8601, "2026-12-14 10:00:00", seconds or milliseconds since 1970. Null: not read. */
    internal fun timeOf(any: Any?): Long? {
        when (any) {
            null, JSONObject.NULL -> return null
            is Number -> return any.toLong().let { n -> if (n <= 0) null else if (n < 100_000_000_000L) n * 1000 else n }
        }
        val s = any.toString().trim()
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { return timeOf(it) }
        return runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(s.replace(' ', 'T')).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    /** A folder, group or vault as a tag: its path as written, without the slashes at its ends. */
    internal fun tagOf(path: String): String = path.trim().trim('/', '\\').trim()

    internal fun Any?.text(): String = when (this) {
        null, JSONObject.NULL -> ""
        is String -> this
        else -> toString()
    }

    internal fun isoDate(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    internal fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> List(a.length()) { a.optJSONObject(it) }.filterNotNull() }.orEmpty()
    internal fun JSONArray?.strings(): List<String> = this?.let { a -> List(a.length()) { a.opt(it).text() } }.orEmpty().filter { it.isNotBlank() }

    /** A source key for an item whose source gives it no id: its name, site and user, and how many like it came before. */
    internal class Nth {
        private val seen = HashMap<String, Int>()
        fun key(prefix: String, vararg parts: String): String {
            val base = sha256(parts.joinToString("\u0000").toByteArray()).toHex().take(32)
            val nth = seen.merge(prefix + base, 1, Int::plus)!!   // (counted in its own vault: the vaults' order in the file changes nothing)
            return "$prefix$base" + if (nth > 1) "#$nth" else ""
        }
    }

    // ---- 1Password (.1pux) ------------------------------------------------------

    private val CATEGORIES = mapOf(
        "001" to "Login", "002" to "Credit Card", "003" to "Secure Note", "004" to "Identity", "005" to "Password",
        "006" to "Document", "100" to "Software License", "101" to "Bank Account", "102" to "Database",
        "103" to "Driver License", "104" to "Outdoor License", "105" to "Membership", "106" to "Passport",
        "107" to "Reward Program", "108" to "Social Security Number", "109" to "Wireless Router", "110" to "Server",
        "111" to "Email Account", "112" to "API Credential", "113" to "Medical Record", "114" to "SSH Key",
        "115" to "Crypto Wallet",
    )

    private const val TO_USER = "@user"
    private const val TO_PASSWORD = "@password"

    /** A 1Password category as an eusafe kind: which of its fields (by 1Password's own field ids) go where. */
    private class Shape(val kind: String, val ids: Map<String, String>, val document: String? = null)

    private val SHAPES = mapOf(
        "002" to Shape(Kinds.CARD, mapOf("cardholder" to "Cardholder", "ccnum" to Kinds.CARD_NUMBER, "expiry" to Kinds.EXPIRES, "cvv" to "Security code",
            "pin" to "PIN", "bank" to "Issuer")),
        "004" to Shape(Kinds.IDENTITY, mapOf("firstname" to "First names", "lastname" to "Last name", "birthdate" to "Birthday", "defphone" to "Phone", "email" to "Email")),
        "100" to Shape(Kinds.LICENCE, mapOf("reg_code" to "Licence key", "reg_name" to "Registered to", "order_date" to "Bought")),
        "101" to Shape(Kinds.BANK, mapOf("bankName" to "Bank", "owner" to "Account holder", "iban" to "IBAN or account number", "accountNo" to "IBAN or account number",
            "swift" to "BIC or sort code", "telephonePin" to "PIN")),
        "103" to Shape(Kinds.DOCUMENT, mapOf("number" to "Number", "fullname" to "Name on it", "country" to "Issuing country", "expiry_date" to Kinds.EXPIRES), "Driving licence"),
        "105" to Shape(Kinds.MEMBERSHIP, mapOf("org_name" to "Organisation", "membership_no" to "Member number", "pin" to "PIN", "expiry_date" to Kinds.EXPIRES)),
        "106" to Shape(Kinds.DOCUMENT, mapOf("number" to "Number", "fullname" to "Name on it", "issuing_country" to "Issuing country",
            "issuing_authority" to "Issuing authority", "issue_date" to "Issued", "expiry_date" to Kinds.EXPIRES), "Passport"),
        "107" to Shape(Kinds.MEMBERSHIP, mapOf("company_name" to "Organisation", "membership_no" to "Member number", "pin" to "PIN")),
        "109" to Shape(Kinds.WIFI, mapOf("network_name" to Kinds.WIFI_NETWORK, "wireless_security" to Kinds.WIFI_SECURITY, "wireless_password" to TO_PASSWORD)),
        "110" to Shape(Kinds.SERVER, mapOf("url" to "Host", "username" to TO_USER, "password" to TO_PASSWORD)),
        "114" to Shape(Kinds.SERVER, mapOf("private_key" to "Private key")),
    )

    /**
     * A 1Password Unencrypted Export: a ZIP holding export.data (JSON:
     * accounts → vaults → items) and files/. Only export.data is read; files
     * are counted, not opened.
     */
    fun onePux(open: () -> InputStream): Batch = read("export.1pux", open)

    /** Said with every 1Password export: what it leaves out that the person would miss. */
    const val PASSKEYS_LEFT = "Passkeys are not in this file: 1Password leaves them out of every export and gives no list of them. " +
        "In 1Password, search for =passkey, then for plain passkey (the first can miss some), and note those accounts. Each needs a new passkey made at its site. Keep 1Password until that is done."

    /**
     * [archive]: where the export's `files/` are read from, and [inArchive] the document ids found there (a
     * 1PUX names an attached file `files/<documentId>__<fileName>`). With them an item's files come with it;
     * without (a bare export.data) they are named in a warning.
     */
    fun onePuxData(root: JSONObject, filesInArchive: Int = 0, archive: Files? = null, inArchive: Set<String> = emptySet()): Batch {
        val items = ArrayList<Item>()
        val warnings = ArrayList<String>()
        val withFiles = ArrayList<String>()
        val missed = ArrayList<Missed>()
        val withPasskey = ArrayList<String>()
        var brought = 0
        val vaults = root.optJSONArray("accounts").objects().flatMap { it.optJSONArray("vaults").objects() }
        val manyVaults = vaults.size > 1
        val nth = Nth()
        for (vault in vaults) {
            val vAttrs = vault.optJSONObject("attrs") ?: JSONObject()
            val vaultId = vAttrs.opt("uuid").text()
            val vaultName = vAttrs.opt("name").text()
            val all = vault.optJSONArray("items")
            for (i in 0 until (all?.length() ?: 0)) {
                // EVERY ENTRY OF THE LIST IS AN ITEM OR IS NAMED AS NOT READ (2026-12-23): one that is not an item, or
                // that this reader cannot make an entry of, no longer goes without a word, nor takes the rest with it.
                val item = all!!.optJSONObject(i)
                val where = if (manyVaults && vaultName.isNotBlank()) " in the vault \u201c$vaultName\u201d" else ""
                if (item == null) { missed += Missed("Entry ${i + 1}$where", "it is not an item as 1Password writes one"); continue }
                val called = item.optJSONObject("overview")?.opt("title").text().ifBlank { "Entry ${i + 1}$where (no name)" }
                val read = try { onePuxItem(item, vaultId, vaultName.takeIf { manyVaults }, nth) } catch (e: RuntimeException) {
                    missed += Missed(called, "eusafe could not read it (${e.javaClass.simpleName})"); continue
                }
                if (hasPasskey(item)) withPasskey += called
                val d = item.optJSONObject("details")
                // its files: the document itself (a Document item), and any file field of its sections
                val named = (listOfNotNull(d?.optJSONObject("documentAttributes")) +
                    d?.optJSONArray("sections").objects().flatMap { s -> s.optJSONArray("fields").objects() }.mapNotNull { f -> f.optJSONObject("value")?.optJSONObject("file") })
                val here = named.mapNotNull { f ->
                    val doc = f.opt("documentId").text()
                    if (archive == null || doc.isEmpty() || doc !in inArchive) null
                    else Attached(f.opt("fileName").text().ifBlank { "file" }, (f.opt("decryptedSize") as? Number)?.toLong() ?: -1, "doc:$doc")
                }.distinctBy { it.key }
                brought += here.size
                // (a file it names in a shape this reader does not know, or that the export does not hold: said by name)
                if (item.has("file") || here.size < named.size) withFiles += read.draft.title.ifBlank { "(untitled)" }
                items += if (here.isEmpty()) read else Item(read.sourceKey, read.draft, read.deleted, read.history, read.category, read.marks, read.created, read.changed, here)
            }
        }
        val stray = filesInArchive - brought
        if (withFiles.isNotEmpty()) warnings += (if (archive == null) "Attached files are not in this file (they are in the .1pux beside export.data): "
            else "Some attached files are not in the export, or are attached in a way eusafe does not read: ") + withFiles.distinct().joinToString(", ") +
            ". Keep them from 1Password before you delete it."
        else if (stray > 0) warnings += "$stray file${if (stray == 1) "" else "s"} in the export belong${if (stray == 1) "s" else ""} to no item eusafe could match ${if (stray == 1) "it" else "them"} to. Keep them from 1Password before you delete it."
        val left = if (manyVaults) listOf("Separate vaults (the export holds ${vaults.size}): eusafe has one vault, so each entry is tagged with the name of the vault it was in.") else emptyList()
        // (the file says which items had a passkey, where it says anything of them: those are named, the rest is said in general)
        if (withPasskey.isNotEmpty()) warnings += "${withPasskey.size} of these had a passkey in 1Password, which is not in the file: " + withPasskey.distinct().joinToString(", ") +
            ". Everything else of ${if (withPasskey.size == 1) "it" else "them"} comes in. Make a new passkey at ${if (withPasskey.size == 1) "its site" else "each site"}, and keep 1Password until that is done."
        if (items.isNotEmpty()) warnings += PASSKEYS_LEFT
        return Batch("1Password", items, warnings, left, archive.takeIf { brought > 0 }, missed = missed)
    }

    /** Whether the file marks an item as having had a passkey (1Password writes no key; where it leaves a mark, it is one of these). */
    private fun hasPasskey(item: JSONObject): Boolean {
        val d = item.optJSONObject("details"); val o = item.optJSONObject("overview")
        return d?.has("passkey") == true || o?.has("passkey") == true ||
            d?.optJSONArray("sections").objects().any { s -> s.optJSONArray("fields").objects().any { f -> f.optJSONObject("value")?.has("passkey") == true } }
    }

    private fun onePuxItem(item: JSONObject, vaultId: String, vaultName: String?, nth: Nth): Item {
        val overview = item.optJSONObject("overview") ?: JSONObject()
        val details = item.optJSONObject("details") ?: JSONObject()
        val categoryId = item.opt("categoryUuid").text()
        val category = CATEGORIES[categoryId] ?: "1Password item"
        val shape = SHAPES[categoryId]
        val fields = ArrayList<EntryVersion.Field>()
        val own = ArrayList<V>()

        var user = ""; var password = ""
        for (f in details.optJSONArray("loginFields").objects()) {
            val value = f.opt("value").text()
            when (f.opt("designation").text()) {
                "username" -> if (user.isEmpty()) user = value else fields += EntryVersion.Field(f.opt("name").text().ifBlank { "Username" }, value, false)
                "password" -> if (password.isEmpty()) password = value else fields += EntryVersion.Field(f.opt("name").text().ifBlank { "Password" }, value, true)
                // (shown for the kinds of box 1Password shows openly; one it names otherwise, or not at all, comes in hidden)
                else -> if (value.isNotEmpty()) fields += EntryVersion.Field(f.opt("name").text().ifBlank { "Field" }, value,
                    f.opt("fieldType").text().ifEmpty { f.opt("type").text() } !in OPEN_BOXES)
            }
        }
        // (the item's own password beside a different one in its login fields: both are kept, the second as a hidden field)
        details.opt("password").text().let { p ->
            if (password.isEmpty()) password = p
            else if (p.isNotEmpty() && p != password) fields += EntryVersion.Field("Password (the item's own)", p, true)
        }

        var totp = ""
        for (section in details.optJSONArray("sections").objects()) {
            val sectionTitle = section.opt("title").text()
            for (f in section.optJSONArray("fields").objects()) {
                val id = f.opt("id").text()
                val fieldName = f.opt("title").text().ifBlank { sectionTitle }.ifBlank { id }.ifBlank { "Field" }
                val v = f.optJSONObject("value")
                if (v == null) {
                    // a value written bare (not as 1Password's {kind: value}): kept as the text it is, and HIDDEN, since nothing
                    // says what it is (a hidden value is never searched and is shown only when asked for)
                    f.opt("value").text().takeIf { it.isNotBlank() }?.let { fields += EntryVersion.Field(fieldName, it, true) }
                    continue
                }
                // (1Password writes one kind per value; were there ever more, each is read, the later ones under the kind's name)
                for ((nk, key) in v.keys().asSequence().toList().withIndex()) {
                val name = if (nk == 0) fieldName else "$fieldName ($key)"
                val raw = v.opt(key)
                if (key == "totp") {
                    val t = raw.text()
                    if (t.isNotBlank() && totp.isEmpty()) totp = t
                    else if (t.isNotBlank()) fields += EntryVersion.Field(name, t, true)
                    continue
                }
                if (key == "file" || key == "passkey") continue        // (files: with the item, or named; a passkey: named, never its key)
                if (key == "address" && shape?.kind == Kinds.IDENTITY && raw is JSONObject) {
                    own += V("Address line 1", raw.opt("street").text()); own += V("City", raw.opt("city").text())
                    own += V("Postcode", raw.opt("zip").text()); own += V("Country", raw.opt("country").text())
                    raw.opt("state").text().takeIf { it.isNotBlank() }?.let { fields += EntryVersion.Field("State", it, false) }
                    continue
                }
                val (text, hidden) = sectionValue(key, raw)
                if (text.isBlank()) continue
                when (val to = shape?.ids?.get(id)) {
                    null -> fields += EntryVersion.Field(name, text, hidden)
                    TO_USER -> if (user.isEmpty()) user = text else fields += EntryVersion.Field(name, text, hidden)
                    TO_PASSWORD -> if (password.isEmpty()) password = text else fields += EntryVersion.Field(name, text, true)
                    Kinds.WIFI_SECURITY -> {
                        own += V(to, wifiSecurity(text))
                        fields += EntryVersion.Field(name, text, hidden)       // 1Password's own word for it stays beside eusafe's
                    }
                    else -> if (own.any { it.name == to }) fields += EntryVersion.Field(name, text, hidden) else own += V(to, text, hidden)
                }
                }
            }
        }

        val urls = buildList {
            overview.opt("url").text().takeIf { it.isNotBlank() }?.let(::add)
            overview.optJSONArray("urls").objects().map { it.opt("url").text() }.filter { it.isNotBlank() }.forEach(::add)
        }.distinct()
        val title = overview.opt("title").text()
        val known = shape != null || categoryId == "001" || categoryId == "003" || categoryId == "005"
        if (!known) fields.add(0, EntryVersion.Field("Kind", category, false))
        if (shape?.document != null) own.add(0, V("Document", shape.document))
        if (shape?.kind == Kinds.LICENCE) own.add(0, V("Product", title))
        val kind = when {
            shape != null -> shape.kind
            categoryId == "003" || categoryId == "006" -> EntryVersion.KIND_NOTE
            categoryId == "005" && user.isEmpty() && urls.isEmpty() && totp.isEmpty() -> Kinds.PASSWORD
            categoryId == "001" || categoryId == "005" || user.isNotEmpty() || password.isNotEmpty() -> EntryVersion.KIND_LOGIN
            else -> EntryVersion.KIND_NOTE
        }
        val draft = shaped(kind, title, user, password, urls, details.opt("notesPlain").text(), totp, own, fields)
        val history = details.optJSONArray("passwordHistory").objects()
            .mapNotNull { h -> h.opt("value").text().takeIf { it.isNotEmpty() && it != password }?.let { h.optLong("time") * 1000 to it } }
            .sortedBy { it.first }
        val tags = overview.optJSONArray("tags").strings() + listOfNotNull(vaultName?.let(::tagOf)?.takeIf { it.isNotEmpty() })
        // (an item the file gives no id is told from the others by its name, site and username, so two of them are never one entry)
        val uuid = item.opt("uuid").text()
        val state = item.opt("state").text().lowercase()
        return Item(
            sourceKey = if (uuid.isNotBlank()) "1password:$vaultId/$uuid" else nth.key("1password:$vaultId/?", title, urls.firstOrNull().orEmpty(), user),
            draft = draft,
            deleted = item.opt("trashed").let { it == true || it.text().lowercase() in setOf("true", "1", "y", "yes") } || state == "trashed" || state == "deleted",
            history = history,
            category = category,
            marks = Marks(favourite = item.optInt("favIndex", 0) > 0, tags = tags, archived = state == "archived"),
            created = timeOf(item.opt("createdAt")), changed = timeOf(item.opt("updatedAt")),
        )
    }

    /** A section field's value as text, and whether it was secret. Unknown kinds come over as their raw text. */
    private fun sectionValue(key: String, raw: Any?): Pair<String, Boolean> = sectionValue0(key, raw).let { (text, hidden) ->
        // (a code's key written as plain text is still a key: hidden, so never searched nor shown unasked)
        text to (hidden || text.trimStart().startsWith("otpauth://", ignoreCase = true))
    }

    /** The boxes of a saved form 1Password shows openly: text, email, address, number, telephone, a tick, a choice, a button. */
    private val OPEN_BOXES = setOf("T", "E", "U", "N", "TEL", "C", "R", "S", "I", "B")

    /** The kinds of value 1Password shows openly; one this reader does not know is kept HIDDEN, since nothing says it is not a secret. */
    private val SHOWN_KINDS = setOf("string", "url", "phone", "menu", "reference", "email", "date", "monthYear", "address", "gender", "boolean")

    private fun sectionValue0(key: String, raw: Any?): Pair<String, Boolean> = when (key) {
        "concealed", "creditCardNumber" -> raw.text() to true
        "date" -> (raw as? Number)?.let { isoDate(it.toLong() * 1000) }.orEmpty().ifEmpty { raw.text() } to false
        "monthYear" -> ((raw as? Number)?.toInt()?.takeIf { it > 0 }?.let { "%02d/%04d".format(it % 100, it / 100) } ?: raw.text()) to false
        "email" -> ((raw as? JSONObject)?.opt("email_address")?.text() ?: raw.text()) to false
        "address" -> ((raw as? JSONObject)?.let { a ->
            listOf("street", "city", "state", "zip", "country").map { a.opt(it).text() }.filter { it.isNotBlank() }.joinToString(", ")
        } ?: raw.text()) to false
        "sshKey" -> (raw as? JSONObject)?.opt("privateKey")?.text()?.takeIf { it.isNotBlank() }?.let { it to true }
            ?: (raw.text() to true)
        else -> raw.text() to (key !in SHOWN_KINDS)
    }

    // ---- CSV --------------------------------------------------------------------

    /** Whose CSV a header is. Told from the columns; [OTHER] is read by the columns' names all the same. */
    enum class Csv(val label: String) {
        EUSAFE("eusafe (CSV)"), ONEPASSWORD("1Password (CSV)"), BITWARDEN("Bitwarden (CSV)"), LASTPASS("LastPass (CSV)"), NORDPASS("NordPass (CSV)"),
        PROTON("Proton Pass (CSV)"), FIREFOX("Firefox (CSV)"), SAFARI("Safari (CSV)"), CHROME("Chrome, Edge or another Chromium browser (CSV)"),
        KEEPASSXC("KeePassXC (CSV)"), KEEPASS1("KeePass 1.x (CSV)"), DASHLANE("Dashlane (CSV)"), OTHER("CSV");

        companion object {
            fun of(h: List<String>): Csv {
                fun has(vararg n: String) = n.all { it in h }
                return when {
                    h.take(Export.COLUMNS.size) == Export.COLUMNS || Export.MARK_FAVOURITE in h || Export.MARK_TAGS in h || Export.MARK_ARCHIVED in h || Export.MARK_GUARDED in h -> EUSAFE
                    h.take(9) == listOf("title", "url", "username", "password", "otpauth", "favorite", "archived", "tags", "notes") -> ONEPASSWORD
                    has("login_uri", "login_username", "login_password") -> BITWARDEN
                    has("url", "username", "password", "extra", "name", "grouping") -> LASTPASS
                    has("cardholdername", "cardnumber", "name", "password") -> NORDPASS
                    has("type", "name", "url", "password", "note", "totp", "createtime", "modifytime") -> PROTON
                    has("url", "username", "password", "httprealm", "formactionorigin", "timepasswordchanged") -> FIREFOX
                    h == listOf("title", "url", "username", "password", "notes", "otpauth") -> SAFARI
                    h == listOf("name", "url", "username", "password") || h == listOf("name", "url", "username", "password", "note") -> CHROME
                    has("group", "title", "username", "password", "url", "notes") -> KEEPASSXC
                    has("account", "login name", "password", "web site") -> KEEPASS1
                    has("username", "username2", "title", "password", "note", "url") -> DASHLANE
                    else -> OTHER
                }
            }
        }
    }

    private val TITLE = arrayOf("title", "name", "account")
    private val URL = arrayOf("url", "urls", "website", "web site", "login_uri", "uri", "login url", "origin_url")
    private val USER = arrayOf("username", "user name", "login_username", "login name", "user")
    private val EMAIL = arrayOf("email", "e-mail")
    private val PASSWORD = arrayOf("password", "login_password")
    private val TOTP = arrayOf("otpauth", "totp", "login_totp", "one-time password", "otp", "2fa", "otpsecret", "otpurl")
    private val NOTES = arrayOf("notes", "note", "extra", "comments", "comment")
    private val YES = setOf("yes", "true", "1")
    private val NO = setOf("no", "false", "0")

    /** One row, by its header: a value is TAKEN by the column's name, and what nobody took is the entry's other fields. */
    private class Row(val header: List<String>, val names: List<String>, val cells: List<String>) {
        val used = HashSet<Int>()
        fun at(i: Int) = if (i in cells.indices) cells[i] else ""
        fun peek(vararg n: String): String = at(header.indexOfFirst { it in n })
        fun take(vararg n: String): String { val i = header.indexOfFirst { it in n }; if (i >= 0) used += i; return at(i) }
        /**
         * WHAT NOBODY TOOK COMES IN HIDDEN (2026-12-25, docs/EUSAFE.md §14.51): eusafe does not know what an unknown column
         * holds, and it was shown and searched unless its NAME sounded like a secret ("cc_number" and "code" did not). A
         * column named as a field of the row's own [kind] is shown as that field is. A cell past the last column the
         * header names is kept too, under its place in the row.
         */
        fun rest(kind: Kinds.Kind? = null): List<EntryVersion.Field> = header.indices.filter { it !in used && at(it).isNotBlank() }
            .map { EntryVersion.Field(names[it], at(it), kind?.field(names[it])?.hidden ?: true) } +
            (header.size until cells.size).filter { cells[it].isNotBlank() }.map { EntryVersion.Field("Cell ${it + 1}", cells[it], true) }
        val over: Boolean get() = (header.size until cells.size).any { cells[it].isNotBlank() }
    }

    /**
     * A CSV, whoever wrote it. The columns every manager has are read by name; a manager told from its header
     * ([Csv]) has its own columns read as what they are (folders, favourites, kinds, times); every other column
     * that holds something comes over as a field under its own name. [keyPrefix] tells the rows of one file of
     * several apart (a ZIP of CSVs). [lenient]: a file with none of the usual columns (no password, username or
     * notes) is still taken, each row an "Other secret" with its columns as fields, named by [lenient].
     */
    fun csv(text: String, keyPrefix: String = "", lenient: String? = null): Batch {
        val rows = parseCsv(text.removePrefix("﻿")).filter { r -> r.any { it.isNotBlank() } }
        require(rows.isNotEmpty()) { "the file is empty" }
        // (eusafe's own file that wrote a ' before a cell a spreadsheet would run says so in a column of its own: taken off again, [Export.MARK_GUARDED])
        val iGuard = rows.first().indexOfFirst { it.trim().lowercase() == Export.MARK_GUARDED }
        val names = rows.first().map { it.trim() }.let { if (iGuard >= 0) Export.unguarded(it) else it }
        val header = names.map { it.lowercase() }
        val known = header.any { it in PASSWORD } || header.any { it in NOTES } || header.any { it in USER }
        require(known || lenient != null) { "this doesn't look like a password export (no password, username or notes column)" }
        val format = if (known) Csv.of(header) else Csv.OTHER
        val nth = Nth()
        val left = LinkedHashSet<String>()
        var folders = false
        val items = ArrayList<Item>()
        val over = ArrayList<String>(); val masked = LinkedHashSet<String>()
        rows.drop(1).forEachIndexed { n, cells0 ->
            val cells = if (iGuard >= 0 && cells0.getOrNull(iGuard)?.trim()?.lowercase() in YES) Export.unguarded(cells0) else cells0
            val r = Row(header, names, cells)
            if (iGuard >= 0) r.used += iGuard
            if (format == Csv.NORDPASS && r.peek("type").trim().lowercase() == "folder") { left += "NordPass's rows that only name a folder (the folders arrive as tags on what is in them)."; return@forEachIndexed }
            var title = r.take(*TITLE)
            val url = r.take(*URL).trim()
            val rawUser = r.peek(*USER)
            var user = r.take(*USER)
            // (a file of another manager's often has the address where the user name would be; eusafe's own columns are taken as they stand)
            if (format != Csv.EUSAFE) { if (user.isBlank()) user = r.take(*EMAIL) else if (r.peek(*EMAIL).trim() == user.trim()) r.take(*EMAIL) }
            val password = r.take(*PASSWORD)
            val totp = r.take(*TOTP)
            var notes = r.take(*NOTES)
            // what a row is told by, as it always was: its name, site and user column (so a file brought in before is found again)
            val idTitle = title; val idUser = if (header.any { it in USER }) rawUser else user
            // SPLIT ON SPACES ONLY (2026-12-25, §14.51): a comma may stand in an address, and what follows it in one that a page
            // chose ("…?back=1,https://bank.example") became a second address, at which the password was offered.
            var urls = url.split(Regex("\\s+")).filter { it.isNotBlank() }
            val own = ArrayList<V>(); val extra = ArrayList<EntryVersion.Field>()
            // Bitwarden writes several addresses of one login with commas between them, which cannot be told from a comma in
            // one: the first is the address, what follows is kept beside it, as text, and said.
            if (format == Csv.BITWARDEN) Regex(",(?=[a-z][a-z0-9+.-]*://)", RegexOption.IGNORE_CASE).find(url)?.let { at ->
                urls = url.substring(0, at.range.first).split(Regex("\\s+")).filter { it.isNotBlank() }
                extra += EntryVersion.Field(MORE_ADDRESSES, url.substring(at.range.last + 1), false)
                left += "Further web addresses of one login: Bitwarden's CSV runs them together with commas, which an address may hold itself, so eusafe takes the first and keeps the rest in a field, \u201c$MORE_ADDRESSES\u201d. Bitwarden's .json export keeps them apart."
            }
            val tags = ArrayList<String>()
            var fav = false; var archived = false; var hasMarks = false
            var created: Long? = null; var changed: Long? = null
            var key: String? = null
            var kind: String? = null

            fun flag(vararg n: String): Boolean { val v = r.peek(*n).trim().lowercase(); if (v in YES || v in NO || v.isEmpty()) r.take(*n); return v in YES }
            fun tag(vararg n: String, split: Regex? = null) {
                if (header.none { it in n }) return
                hasMarks = true; folders = true
                val v = r.take(*n)
                (split?.let { v.split(it) } ?: listOf(v)).map(::tagOf).filter { it.isNotEmpty() }.forEach { tags += it }
            }

            when (format) {
                Csv.EUSAFE -> {
                    val type = r.take("type").trim().lowercase()
                    kind = Kinds.of(type)?.id?.takeIf { Kinds.isTabled(it) || it == EntryVersion.KIND_NOTE }
                    val iFav = header.indexOf(Export.MARK_FAVOURITE); val iTags = header.indexOf(Export.MARK_TAGS); val iPut = header.indexOf(Export.MARK_ARCHIVED)
                    if (iFav >= 0 || iTags >= 0 || iPut >= 0) {
                        hasMarks = true
                        fav = r.take(Export.MARK_FAVOURITE).trim().lowercase() in YES
                        tags += r.take(Export.MARK_TAGS).split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
                        archived = r.take(Export.MARK_ARCHIVED).trim().lowercase() in YES
                    }
                }
                Csv.ONEPASSWORD -> { hasMarks = true; fav = flag("favorite"); archived = flag("archived"); tag("tags", split = Regex("[;,]")) }
                Csv.BITWARDEN -> {
                    hasMarks = true; fav = flag("favorite"); tag("folder"); tag("collections", split = Regex(","))
                    if (r.take("type").trim().lowercase() == "note") kind = EntryVersion.KIND_NOTE
                    if (r.peek("reprompt").trim() in setOf("", "0")) r.take("reprompt")
                    // "fields": one "name: value" a line; a line without a name belongs to the value before it
                    for (line in r.take("fields").lines()) {
                        if (line.isBlank()) continue
                        val at = line.indexOf(": ")
                        if (at > 0) extra += EntryVersion.Field(line.substring(0, at).trim(), line.substring(at + 2), true)   // (which were hidden in Bitwarden, its CSV does not say)
                        else if (extra.isNotEmpty()) extra[extra.size - 1] = extra.last().let { it.copy(value = it.value + "\n" + line) }
                        else extra += EntryVersion.Field("Field", line, true)
                    }
                }
                Csv.LASTPASS -> {
                    hasMarks = true; fav = flag("fav"); tag("grouping")
                    if (url == "http://sn") {
                        urls = emptyList()
                        val typed = ImportFormats.lastPassNote(title, notes, user, password, totp, r.rest(), left)
                        if (typed != null) {
                            if (r.over) over += title.ifBlank { "row ${n + 2}" }
                            items += Item(nth.key("${keyPrefix}csv:", idTitle, url, idUser), typed, category = categoryOf(typed),
                                marks = Marks(fav, tags.distinct(), false))
                            return@forEachIndexed
                        }
                        kind = EntryVersion.KIND_NOTE
                    }
                }
                Csv.NORDPASS -> {
                    hasMarks = true; tag("folder")
                    r.take("additional_urls").trim().let { more ->
                        val list = if (more.startsWith("[")) runCatching { JSONArray(more).strings() }.getOrNull() else null
                        if (list != null) urls = urls + list else if (more.isNotEmpty()) extra += EntryVersion.Field("additional_urls", more, false)
                    }
                    when (r.take("type").trim().lowercase()) {
                        "note" -> kind = EntryVersion.KIND_NOTE
                        "credit_card" -> {
                            kind = Kinds.CARD
                            own += V("Cardholder", r.take("cardholdername")); own += V(Kinds.CARD_NUMBER, r.take("cardnumber"), true)
                            own += V("Security code", r.take("cvc"), true); own += V("PIN", r.take("pin"), true); own += V(Kinds.EXPIRES, r.take("expirydate"))
                        }
                        "identity", "personal_info" -> {
                            kind = Kinds.IDENTITY
                            if (user == r.peek("email")) user = ""          // (the person's address, not a login's username)
                            own += V("Phone", r.take("phone_number")); own += V("Email", r.take("email")); own += V("Address line 1", r.take("address1"))
                            own += V("Address line 2", r.take("address2")); own += V("City", r.take("city")); own += V("Country", r.take("country")); own += V("Postcode", r.take("zipcode"))
                        }
                    }
                }
                Csv.PROTON -> {
                    tag("vault")
                    created = timeOf(r.take("createtime")); changed = timeOf(r.take("modifytime"))
                    when (val type = r.take("type").trim()) {
                        "login", "" -> {}
                        "note" -> kind = EntryVersion.KIND_NOTE
                        else -> extra += EntryVersion.Field("Kind", type, false)
                    }
                }
                Csv.FIREFOX -> {
                    created = timeOf(r.take("timecreated")); changed = timeOf(r.take("timepasswordchanged"))
                    if (r.take("timelastused").isNotBlank()) left += "When each login was last used (Firefox's timeLastUsed)."
                    r.take("guid").trim().takeIf { it.isNotEmpty() }?.let { key = "${keyPrefix}firefox:$it" }
                    if (r.peek("formactionorigin").trim().trimEnd('/') == url.trimEnd('/')) r.take("formactionorigin")
                }
                Csv.KEEPASSXC -> {
                    // the group's path, without the database's own top group
                    if ("group" in header) { hasMarks = true; folders = true; tagOf(r.take("group").substringAfter('/', "")).takeIf { it.isNotEmpty() }?.let { tags += it } }
                    changed = timeOf(r.take("last modified")); created = timeOf(r.take("created"))
                    if (r.take("icon").isNotBlank()) left += "KeePassXC's icon numbers."
                }
                Csv.DASHLANE -> {
                    tag("category")
                    r.take("username2").takeIf { it.isNotBlank() }?.let { extra += EntryVersion.Field("Username 2", it, false) }
                    r.take("username3").takeIf { it.isNotBlank() }?.let { extra += EntryVersion.Field("Username 3", it, false) }
                }
                Csv.SAFARI, Csv.CHROME, Csv.KEEPASS1 -> {}
                Csv.OTHER -> {
                    // a file from somewhere else: the columns most managers use for these, where it has them
                    if (header.any { it == "favorite" || it == "favourite" || it == "fav" }) { hasMarks = true; fav = flag("favorite", "favourite", "fav") }
                    if ("archived" in header) { hasMarks = true; archived = flag("archived") }
                    tag("folder", "grouping", "group", split = null); tag("tags", split = Regex("[;,]"))
                    when (r.peek("type").trim().lowercase()) {
                        "note", "securenote" -> { r.take("type"); kind = EntryVersion.KIND_NOTE }
                        "login", "password" -> r.take("type")
                    }
                    if (r.peek("reprompt").trim() in setOf("", "0")) r.take("reprompt")
                }
            }

            if (title.isBlank()) title = urls.firstOrNull()?.let(::hostOf) ?: (if (lenient != null) "$lenient ${n + 1}" else "")
            val k = kind ?: if (password.isBlank() && user.isBlank() && totp.isBlank() && (notes.isNotBlank() || !known)) EntryVersion.KIND_NOTE else EntryVersion.KIND_LOGIN
            if (r.over) over += title.ifBlank { "row ${n + 2}" }
            val rest = r.rest(Kinds.of(k))
            for (f in rest) if (f.hidden && f.name in names) masked += f.name
            val draft = shaped(k, title, user, password, urls, notes, totp, own, extra + rest)
            items += Item(
                sourceKey = key ?: nth.key("${keyPrefix}csv:", idTitle.ifBlank { hostOf(url) ?: "" }, url, idUser),
                draft = draft, category = categoryOf(draft),
                marks = if (hasMarks) Marks(fav, tags.distinct(), archived) else null,
                created = created, changed = changed,
            )
        }
        if (folders && items.any { it.marks?.tags?.isNotEmpty() == true }) left += "Folders and groups arrive as tags: eusafe has tags, not folders."
        if (masked.isNotEmpty()) left += "Columns eusafe does not know (" + masked.take(8).joinToString(", ") + (if (masked.size > 8) ", \u2026" else "") + ") arrive as hidden fields: dots until you press Show, and not searched. Edit an entry to show one openly."
        val warnings = if (over.isEmpty()) emptyList() else listOf("${over.size} row${if (over.size == 1) " holds" else "s hold"} more cells than the file's first line names columns: " +
            over.take(5).joinToString(", ") + (if (over.size > 5) ", \u2026" else "") + ". A comma that was not put in quotes does that, and then a password or a note may be cut in two: what was left over is kept in hidden fields named \u201cCell \u2026\u201d. Look at ${if (over.size == 1) "it" else "them"} before you delete the file.")
        return Batch(format.label, items, warnings, left.toList())
    }

    /** RFC 4180: commas, "quoted" fields with "" escapes and line breaks inside quotes. */
    fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row += cell.toString(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    /**
     * "https://login.example.com/x" → "login.example.com"; null for nothing usable.
     *
     * THE HOST IS READ AS A BROWSER READS IT, because this decides where a password may go: a backslash ends
     * the host as a slash does ("https://evil.com\@bank.com" is evil.com), what stands before the LAST "@"
     * is a name and password, not the host ("https://bank.com@evil.com" is evil.com), one dot at the very end
     * is the same host. A host with anything in it that no host name holds gives null: no match is the safe answer.
     */
    private val WEB_SCHEMES = setOf("http", "https", "ftp", "ws", "wss")

    fun hostOf(url: String): String? {
        val u = url.trim().lowercase()
        if (u.isEmpty()) return null
        if (u.startsWith("androidapp://")) return null
        // "://" begins the host only where a scheme stands before it, and only a scheme whose pages are at a host.
        // Anywhere else it is part of a path or a question ("evil.com/?next=https://bank.com"), or of a page
        // that is at no host at all ("data:text/html,https://bank.com/", "javascript://bank.com/…").
        val at = u.indexOf("://")
        val scheme = if (at > 0 && u[0] in 'a'..'z' && u.substring(0, at).all { it in 'a'..'z' || it in '0'..'9' || it in "+-." }) u.substring(0, at) else null
        if (scheme != null && scheme !in WEB_SCHEMES) return null
        // With no "://", a colon before any slash is a port ("bank.com:8443") or it ends a scheme ("data:…",
        // "javascript:…", "mailto:someone@bank.com"): only the port is read on.
        if (scheme == null) u.substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#').let { head ->
            if (':' in head && (head.substringAfter(':').isEmpty() || !head.substringAfter(':').all { c -> c in '0'..'9' })) return null
        }
        val noScheme = if (scheme != null) u.substring(at + 3) else u
        val authority = noScheme.substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@').substringBefore(':').removeSuffix(".")
        if (host.any { it.isWhitespace() || it.isISOControl() || it in "@[]%<>\"'`{}|^" } || host.startsWith(".") || ".." in host) return null
        // No host name is longer than 253 characters, and none holds a mark that only steers the text (a right-to-left
        // override, a zero-width joiner), a character with no meaning or a half of one (2026-12-24, docs/EUSAFE.md §14.46).
        if (host.length > 253 || host.any { Character.getType(it).let { t -> t == Character.FORMAT.toInt() || t == Character.UNASSIGNED.toInt() ||
                t == Character.PRIVATE_USE.toInt() || t == Character.SURROGATE.toInt() || t == Character.LINE_SEPARATOR.toInt() || t == Character.PARAGRAPH_SEPARATOR.toInt() } }) return null
        return host.removePrefix("www.").takeIf { it.contains('.') && !it.startsWith(".") && !it.endsWith(".") }
    }
}
