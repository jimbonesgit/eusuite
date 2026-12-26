package com.eumeter.keys.core

import com.eumeter.keys.core.Import.V
import com.eumeter.keys.core.Import.objects
import com.eumeter.keys.core.Import.strings
import com.eumeter.keys.core.Import.text
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/**
 * The other managers' own files (docs/EUSAFE.md §14.6 says what each maps to
 * and what it cannot carry): a ZIP (1Password's .1pux, Proton Pass's, Dashlane's
 * CSVs), JSON (Bitwarden, Proton Pass, a bare 1Password export.data), KeePass's
 * XML, and LastPass's typed notes. [Import] chooses among them and holds the
 * rule they all keep: nothing silently dropped, a damaged file refused whole.
 *
 * WHERE EACH FORMAT IS FROM. None of these programs is on the machine this
 * was written on, so every reader was written from the format as its maker
 * publishes it (1Password's 1PUX page, Bitwarden's export help and client
 * source, KeePass's KDBX 4 XML description, Proton Pass's client source) and
 * is held to hand-written fixtures of that shape, not to a file the program
 * itself wrote. Each reader therefore carries what it does not recognise as
 * plain fields under the names the file gives, rather than leaving it out.
 */
internal object ImportFormats {

    // ---- ZIP ------------------------------------------------------------------------

    /** The most that is read PAST (attached files in an export) before the ZIP is given up on, or its rest left unread. */
    internal var skipMax = 2L * 1024 * 1024 * 1024

    /**
     * What passes through on the way to the ZIP reader, with its last bytes remembered: a ZIP ends with a record
     * of its own ("PK", 5, 6, then at most 64 KiB of comment). A file without it was cut short, and a ZIP of
     * several files cut between two of them would otherwise read as a smaller whole one.
     */
    private class Tail(input: InputStream) : java.io.FilterInputStream(input) {
        private val ring = ByteArray(RING); private var n = 0L
        private fun keep(b: ByteArray, off: Int, len: Int) {
            val from = if (len > RING) { n += len - RING; off + len - RING } else off
            for (i in from until off + len) { ring[(n % RING).toInt()] = b[i]; n++ }
        }
        override fun read(): Int { val b = super.read(); if (b >= 0) { ring[(n % RING).toInt()] = b.toByte(); n++ }; return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int { val k = super.read(b, off, len); if (k > 0) keep(b, off, k); return k }
        override fun skip(count: Long): Long { val buf = ByteArray(minOf(count, 8192L).toInt().coerceAtLeast(1)); return maxOf(read(buf, 0, buf.size), 0).toLong() }
        override fun markSupported() = false
        fun endsAsZip(): Boolean {
            val have = minOf(n, RING.toLong()).toInt(); val start = n - have
            fun at(i: Int) = ring[((start + i) % RING).toInt()].toInt() and 0xff
            // the record is 22 bytes and then its comment, whose length it gives: it must end exactly where the file does
            for (i in have - 22 downTo 0) if (at(i) == 0x50 && at(i + 1) == 0x4b && at(i + 2) == 0x05 && at(i + 3) == 0x06 &&
                i + 22 + (at(i + 20) or (at(i + 21) shl 8)) == have) return true
            return false
        }
        companion object { const val RING = 66_000 }
    }

    /**
     * A ZIP: 1Password's .1pux (export.data), Proton Pass's (…/data.json), Dashlane's (credentials.csv and its
     * sisters). Only those are unpacked, and together no more than [Import.MAX_BYTES]; attached files are counted
     * and read past here; those that belong to an item are read again, one by one and straight into sealed files,
     * when the batch is brought in ([zipFiles]). eusafe's own export with its files is such a ZIP too.
     */
    fun zip(input: InputStream, open: (() -> InputStream)? = null): Import.Read {
        var pux: String? = null; var proton: String? = null; var own: String? = null
        val docs = HashSet<String>()
        val csvs = LinkedHashMap<String, String>()
        var files = 0; var entries = 0
        var budget = Import.MAX_BYTES
        var skipped = 0L
        val buf = ByteArray(64 * 1024)
        var readOn = false
        val tail = Tail(input)
        ZipInputStream(tail).use { zip ->
            all@ while (true) {
                val e = zip.nextEntry ?: break
                require(++entries <= 100_000) { "this ZIP holds too many files to be a password export" }
                val name = e.name; val base = name.substringAfterLast('/')
                fun keep(): String { val b = Import.bounded(zip, budget); budget -= b.size; return Import.decode(b) }
                val attached = name.startsWith("files/") || "/files/" in name
                when {
                    e.isDirectory -> {}
                    name == "export.data" -> pux = keep()
                    name == Export.ZIP_JSON -> own = keep()
                    base == "data.json" && !attached -> proton = keep()
                    base.endsWith(".csv", ignoreCase = true) && !attached -> csvs[base] = keep()
                    else -> {
                        if (attached) { files++; puxDoc(name)?.let { docs += it } }
                        // read past it, counted: a file made to unpack without end is not unpacked without end
                        while (true) {
                            val n = zip.read(buf); if (n < 0) break
                            skipped += n
                            if (skipped > skipMax) {
                                // the one file that holds everything is in hand and whole; several CSVs may not all be
                                require(pux != null || proton != null || own != null) { "this file is too large to be a password export" }
                                readOn = true
                                break@all
                            }
                        }
                    }
                }
            }
            if (!readOn) {
                // what follows the last file is the ZIP's own list and its end: read to it (as far as is read past anything)
                while (skipped <= skipMax) { val n = tail.read(buf); if (n < 0) break; skipped += n }
                require(tail.endsAsZip()) { "this is not a whole ZIP file (its end is missing): it is cut short, or is no ZIP at all" }
            }
        }
        return when {
            own != null -> { require(Export.isSealed(own!!)) { "this ZIP's ${Export.ZIP_JSON} is not an eusafe export" }; Import.Read.Sealed(own!!, open?.let { o -> zipFiles(o) { n -> n.takeIf { FileRef.idOf(it.removePrefix("files/")) != null && it.startsWith("files/") } } }) }
            pux != null -> Import.Read.Plain(Import.onePuxData(JSONObject(pux!!), files, open?.let { o -> zipFiles(o) { n -> puxDoc(n)?.let { "doc:$it" } } }, docs))
            proton != null -> Import.Read.Plain(proton(JSONObject(proton!!), files))
            csvs.isNotEmpty() -> Import.Read.Plain(csvFiles(csvs))
            else -> throw IllegalArgumentException(
                "this ZIP holds no export eusafe knows (it reads 1Password's .1pux, Proton Pass's ZIP and Dashlane's ZIP of CSV files)")
        }
    }

    /** The document id of a 1PUX attached file's name in the ZIP (`files/<documentId>__<fileName>`); null for any other name. */
    private fun puxDoc(name: String): String? =
        name.takeIf { it.startsWith("files/") && "__" in it }?.removePrefix("files/")?.substringBefore("__")?.takeIf { it.isNotEmpty() && '/' !in it }

    /**
     * A ZIP's files, read again from its start: every entry [keyOf] gives a key that is wanted is handed over as
     * a stream; the rest is read past. What is read past is counted, and at [skipMax] the walk stops (a file
     * made to unpack without end is not unpacked without end): what was not reached is then simply not brought.
     */
    internal fun zipFiles(open: () -> InputStream, keyOf: (String) -> String?): Import.Files = Import.Files { wanted, take ->
        open().use { raw ->
            ZipInputStream(java.io.BufferedInputStream(raw, 64 * 1024)).use { zip ->
                val buf = ByteArray(64 * 1024); var skipped = 0L; var entries = 0
                // (a ZIP that stops reading as one part-way: what came before it is kept, the rest is not brought and is said)
                walk@ while (true) try {
                    val e = zip.nextEntry ?: break
                    if (++entries > 100_000) break
                    if (e.isDirectory) continue
                    val key = keyOf(e.name)
                    if (key != null && key in wanted) take(key, object : java.io.FilterInputStream(zip) { override fun close() {} })
                    while (true) {
                        val n = zip.read(buf); if (n < 0) break
                        skipped += n
                        if (skipped > skipMax) break@walk
                    }
                } catch (_: java.io.IOException) { break }
            }
        }
    }

    /** Dashlane's export: a ZIP of CSV files, one per kind of thing. Its logins and notes are read as such; the others arrive with their columns as fields. */
    private fun csvFiles(csvs: Map<String, String>): Import.Batch {
        val items = ArrayList<Import.Item>(); val left = LinkedHashSet<String>()
        val dashlane = csvs.keys.any { it.equals("credentials.csv", ignoreCase = true) }
        for ((name, text) in csvs) {
            if (Import.parseCsv(text).count { r -> r.any { it.isNotBlank() } } < 2) continue      // a header and nothing under it
            val b = Import.csv(text, keyPrefix = "$name/", lenient = name.substringBeforeLast('.'))
            items += b.items; left += b.left
            val plain = name.lowercase() !in setOf("credentials.csv", "securenotes.csv")
            if (dashlane && plain && b.items.isNotEmpty()) left += "The ${b.items.size} row${if (b.items.size == 1) "" else "s"} of $name arrived with each column as a field " +
                "under its own name: eusafe does not know that file's columns well enough to make cards or identities of them."
        }
        require(items.isNotEmpty()) { "the CSV files in this ZIP hold no rows" }
        return Import.Batch(if (dashlane) "Dashlane (ZIP of CSV files)" else "ZIP of CSV files", items, emptyList(), left.toList())
    }

    // ---- JSON -----------------------------------------------------------------------

    fun json(text: String): Import.Batch {
        val root = JSONObject(text)
        val encrypted = root.opt("encrypted") == true
        // an authenticator app's plain export (Aegis, 2FAS, Proton Authenticator): docs/EUSAFE.md §14.18
        if (!root.has("accounts") && !root.has("items") && root.opt("vaults") == null) Authenticators.json(root)?.let { return it }
        return when {
            root.has("accounts") -> Import.onePuxData(root)
            encrypted && (root.has("passwordProtected") || root.has("kdfType")) -> throw IllegalArgumentException(
                "this is a Bitwarden export protected with a password, which eusafe does not open: its format was not checked against a file Bitwarden itself wrote, " +
                    "and eusafe will not guess at one. In Bitwarden choose the file format \".json\" (not \"Encrypted\"), bring that file in, then delete it")
            encrypted && root.has("encKeyValidation_DO_NOT_EDIT") -> throw IllegalArgumentException(
                "this is a Bitwarden export encrypted to your Bitwarden account: only that account can open it, and no other program. " +
                    "In Bitwarden choose the file format \".json\", bring that file in, then delete it")
            encrypted && root.has("vaults") -> throw IllegalArgumentException(
                "this is an encrypted Proton Pass export. Export again without encryption, bring that file in, then delete it")
            root.opt("items") is JSONArray && (root.has("folders") || root.has("collections") || root.has("encrypted")) -> bitwarden(root)
            root.opt("vaults") is JSONObject -> proton(root, 0)
            else -> throw IllegalArgumentException(
                "this JSON file is not an export eusafe knows (it reads Bitwarden's and Proton Pass's unencrypted JSON, 1Password's export.data, the backups of Aegis, 2FAS, andOTP and Proton Authenticator, and its own exports)")
        }
    }

    private fun month(m: String, y: String): String {
        val mm = m.trim().toIntOrNull(); val yy = y.trim().toIntOrNull()
        return if (mm != null && mm in 1..12 && yy != null && yy > 0) "%02d/%04d".format(mm, if (yy < 100) 2000 + yy else yy) else listOf(m.trim(), y.trim()).filter { it.isNotEmpty() }.joinToString("/")
    }

    /** The most passkeys read from one login of a file. */
    private const val MAX_PASSKEYS = 20

    /**
     * ONE PASSKEY OF A BITWARDEN EXPORT ("fido2Credentials" of a login), as Bitwarden's own code writes it:
     *
     *   {"credentialId": "<a GUID, whose 16 bytes are the id>" or "b64.<base64url of the id>",
     *    "keyType": "public-key", "keyAlgorithm": "ECDSA", "keyCurve": "P-256",
     *    "keyValue": "<the private key, PKCS#8, base64url>", "rpId": "…", "rpName": "…",
     *    "userHandle": "<base64url>", "userName": "…", "userDisplayName": "…",
     *    "counter": "0", "discoverable": "true", "creationDate": "2024-…Z"}
     *
     * Null for anything else: another key type, algorithm or curve, a key that is not a P-256 key, an id that is
     * neither form, a site id that is no host name. Nothing is guessed. The counter is not carried ([Passkeys.authData]).
     */
    internal fun bitwardenPasskey(f: JSONObject): Passkey? {
        if (f.opt("keyType").text() != "public-key" || f.opt("keyAlgorithm").text() != "ECDSA" || f.opt("keyCurve").text() != "P-256") return null
        val idText = f.opt("credentialId").text()
        val id: ByteArray = when {
            idText.startsWith("b64.") -> Passkeys.unb64(idText.substring(4).trimEnd('='))
            Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}").matches(idText) ->
                idText.replace("-", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            else -> null
        } ?: return null
        val keyText = f.opt("keyValue").text()
        if (keyText.isEmpty() || keyText.length > 1024) return null
        val der = Passkeys.unb64(keyText.trimEnd('=')) ?: runCatching { java.util.Base64.getDecoder().decode(keyText) }.getOrNull() ?: return null
        val handleText = f.opt("userHandle").text()
        val handle = if (handleText.isEmpty()) null else (Passkeys.unb64(handleText.trimEnd('=')) ?: return null)
        return try {
            Passkeys.imported(id, f.opt("rpId").text(), f.opt("rpName").text(), handle, f.opt("userName").text(), f.opt("userDisplayName").text(), der,
                Import.timeOf(f.opt("creationDate")) ?: 0L, discoverable = f.opt("discoverable").text() != "false")
        } finally { der.fill(0) }
    }

    /** Bitwarden's unencrypted JSON (a person's vault, or an organisation's with "collections"). */
    fun bitwarden(root: JSONObject): Import.Batch {
        val folders = (root.optJSONArray("folders").objects() + root.optJSONArray("collections").objects())
            .associate { it.opt("id").text() to it.opt("name").text() }
        val nth = Import.Nth()
        val passkeys = ArrayList<String>(); var reprompt = 0; var matches = 0; var linked = 0; var brought = 0; var nevers = 0
        val items = root.optJSONArray("items").objects().map { it ->
            val name = it.opt("name").text()
            val extra = ArrayList<EntryVersion.Field>(); val own = ArrayList<V>(); val keys = ArrayList<Passkey>()
            for (f in it.optJSONArray("fields").objects()) {
                val n = f.opt("name").text().ifBlank { "Field" }
                when (f.optInt("type", 0)) {
                    1 -> extra += EntryVersion.Field(n, f.opt("value").text(), true)
                    3 -> { linked++; extra += EntryVersion.Field(n, "(in Bitwarden this field was linked to another of the same item)", false) }
                    else -> extra += EntryVersion.Field(n, f.opt("value").text(), false)
                }
            }
            if (it.optInt("reprompt", 0) != 0) reprompt++
            var user = ""; var password = ""; var totp = ""; var urls = emptyList<String>()
            val type = it.optInt("type", 1)
            val kind: String = when (type) {
                1 -> {
                    val l = it.optJSONObject("login") ?: JSONObject()
                    user = l.opt("username").text(); password = l.opt("password").text(); totp = l.opt("totp").text()
                    val uris = l.optJSONArray("uris").objects()
                    // "NEVER" IS KEPT (2026-12-25, docs/EUSAFE.md §14.51): an address the person told Bitwarden never to offer the
                    // login at (5) came in as an address like any other, and was offered there. It is kept as text.
                    fun never(u: JSONObject) = u.opt("match").text() == "5"
                    urls = uris.filterNot(::never).map { u -> u.opt("uri").text() }
                    for (u in uris.filter(::never)) u.opt("uri").text().takeIf { x -> x.isNotBlank() }?.let { x -> extra += EntryVersion.Field(Import.NEVER_MATCHED, x, false); nevers++ }
                    matches += uris.count { u -> !never(u) && u.opt("match").let { m -> m != null && m != JSONObject.NULL } }
                    // Passkeys (2026-12-15): each is brought when it reads as what eusafe keeps, a P-256 key for a site
                    // ([bitwardenPasskey]); one that does not is named, as all of them were before.
                    for (f in l.optJSONArray("fido2Credentials").objects().take(MAX_PASSKEYS)) {
                        val p = bitwardenPasskey(f)
                        if (p == null || keys.any { k -> k.id == p.id }) passkeys += name.ifBlank { "(untitled)" } else keys += p
                    }
                    if ((l.optJSONArray("fido2Credentials")?.length() ?: 0) > MAX_PASSKEYS) passkeys += name.ifBlank { "(untitled)" }
                    brought += keys.size
                    EntryVersion.KIND_LOGIN
                }
                2 -> EntryVersion.KIND_NOTE
                3 -> {
                    val c = it.optJSONObject("card") ?: JSONObject()
                    own += V("Cardholder", c.opt("cardholderName").text()); own += V(Kinds.CARD_NUMBER, c.opt("number").text(), true)
                    own += V(Kinds.EXPIRES, month(c.opt("expMonth").text(), c.opt("expYear").text()))
                    own += V("Security code", c.opt("code").text(), true); own += V("Issuer", c.opt("brand").text())
                    Kinds.CARD
                }
                4 -> {
                    val d = it.optJSONObject("identity") ?: JSONObject()
                    fun s(k: String) = d.opt(k).text()
                    own += V("First names", listOf(s("firstName"), s("middleName")).filter { x -> x.isNotBlank() }.joinToString(" ")); own += V("Last name", s("lastName"))
                    own += V("Address line 1", s("address1")); own += V("Address line 2", s("address2")); own += V("City", s("city")); own += V("Postcode", s("postalCode"))
                    own += V("Country", s("country")); own += V("Phone", s("phone")); own += V("Email", s("email"))
                    for ((k, label, hidden) in listOf(Triple("title", "Title", false), Triple("address3", "Address line 3", false), Triple("state", "State", false),
                        Triple("company", "Company", false), Triple("username", "Username", false), Triple("ssn", "Social security number", true),
                        Triple("passportNumber", "Passport number", true), Triple("licenseNumber", "Licence number", true)))
                        s(k).takeIf { x -> x.isNotBlank() }?.let { x -> extra += EntryVersion.Field(label, x, hidden) }
                    Kinds.IDENTITY
                }
                5 -> {
                    val k = it.optJSONObject("sshKey") ?: JSONObject()
                    own += V("Private key", k.opt("privateKey").text(), true)
                    k.opt("publicKey").text().takeIf { x -> x.isNotBlank() }?.let { x -> extra += EntryVersion.Field("Public key", x, false) }
                    k.opt("keyFingerprint").text().takeIf { x -> x.isNotBlank() }?.let { x -> extra += EntryVersion.Field("Key fingerprint", x, false) }
                    Kinds.SERVER
                }
                else -> { extra.add(0, EntryVersion.Field("Kind", "Bitwarden item of type $type", false)); EntryVersion.KIND_NOTE }
            }
            val draft = Import.shaped(kind, name, user, password, urls, it.opt("notes").text(), totp, own, extra)
            val tags = (listOf(it.opt("folderId").text()) + it.optJSONArray("collectionIds").strings()).mapNotNull { id -> folders[id] }.map(Import::tagOf).filter { t -> t.isNotEmpty() }
            val history = it.optJSONArray("passwordHistory").objects()
                .mapNotNull { h -> h.opt("password").text().takeIf { p -> p.isNotEmpty() && p != password }?.let { p -> (Import.timeOf(h.opt("lastUsedDate")) ?: 0L) to p } }
                .sortedBy { h -> h.first }
            Import.Item(
                sourceKey = it.opt("id").text().takeIf { id -> id.isNotBlank() }?.let { id -> "bitwarden:$id" } ?: nth.key("bitwarden:", name, urls.firstOrNull().orEmpty(), user),
                draft = draft, deleted = it.opt("deletedDate").text().isNotBlank(), history = history, category = Import.categoryOf(draft),
                marks = Marks(it.opt("favorite") == true, tags.distinct(), it.opt("archivedDate").text().isNotBlank()),
                created = Import.timeOf(it.opt("creationDate")), changed = Import.timeOf(it.opt("revisionDate")),
                passkeys = keys,
            )
        }
        val warnings = ArrayList<String>(); val left = ArrayList<String>()
        if (passkeys.isNotEmpty()) warnings += "Passkeys can't come over for: " + passkeys.distinct().joinToString(", ") +
            " (eusafe reads a Bitwarden passkey only when it is a P-256 key for a site, written as Bitwarden's export writes it). Their passwords and everything else arrive; those passkeys stay in Bitwarden."
        if (brought > 0) left += "$brought passkey${if (brought == 1) " comes" else "s come"} over with ${if (brought == 1) "its login" else "their logins"}. A site keeps count of how often a passkey of Bitwarden's signed; eusafe sends no count (0), which sites take from a passkey that syncs."
        left += "Attached files are not in a Bitwarden export at all: keep them from Bitwarden itself before you leave it."
        if (items.any { it.marks?.tags?.isNotEmpty() == true }) left += "Folders and collections arrive as tags: eusafe has tags, not folders."
        if (reprompt > 0) left += "$reprompt item${if (reprompt == 1) " was" else "s were"} set to ask for the master password again; eusafe has no such mark on one entry."
        if (matches > 0) left += "$matches web address${if (matches == 1) " has" else "es have"} a matching rule of Bitwarden's own; eusafe matches by the site's name (docs/EUSAFE_FORMAT.md §11)."
        if (nevers > 0) left += "$nevers web address${if (nevers == 1) " was" else "es were"} set in Bitwarden never to be matched: kept as a field, \u201c${Import.NEVER_MATCHED}\u201d, so the login is not offered there."
        if (linked > 0) left += "$linked custom field${if (linked == 1) "" else "s"} linked to another field: the link is said in the field, not kept."
        return Import.Batch("Bitwarden", items, warnings, left)
    }

    /** Proton Pass's unencrypted JSON: vaults by id, each with its items. */
    fun proton(root: JSONObject, filesInArchive: Int): Import.Batch {
        require(root.opt("encrypted") != true) { "this is an encrypted Proton Pass export. Export again without encryption, bring that file in, then delete it" }
        val vaults = root.optJSONObject("vaults") ?: JSONObject()
        val ids = vaults.keys().asSequence().toList()
        val many = ids.size > 1
        val nth = Import.Nth()
        val passkeys = ArrayList<String>(); var files = filesInArchive
        val items = ArrayList<Import.Item>()
        for (vid in ids) {
            val vault = vaults.optJSONObject(vid) ?: continue
            val vaultName = vault.opt("name").text()
            for (it in vault.optJSONArray("items").objects()) {
                val data = it.optJSONObject("data") ?: JSONObject()
                val meta = data.optJSONObject("metadata") ?: JSONObject()
                val c = data.optJSONObject("content") ?: JSONObject()
                val name = meta.opt("name").text()
                val taken = HashSet<String>()
                fun s(k: String): String { taken += k; return c.opt(k).text() }
                val own = ArrayList<V>(); val extra = ArrayList<EntryVersion.Field>()
                var user = ""; var password = ""; var totp = ""; var urls = emptyList<String>()
                val type = data.opt("type").text()
                val kind = when (type) {
                    "login" -> {
                        val email = s("itemEmail"); val username = s("itemUsername").ifBlank { s("username") }
                        user = username.ifBlank { email }
                        if (email.isNotBlank() && email != user) extra += EntryVersion.Field("Email", email, false)
                        password = s("password"); totp = s("totpUri")
                        taken += "urls"; urls = c.optJSONArray("urls").strings()
                        taken += "passkeys"; if ((c.optJSONArray("passkeys")?.length() ?: 0) > 0) passkeys += name.ifBlank { "(untitled)" }
                        EntryVersion.KIND_LOGIN
                    }
                    "note" -> EntryVersion.KIND_NOTE
                    "creditCard" -> {
                        own += V("Cardholder", s("cardholderName")); own += V(Kinds.CARD_NUMBER, s("number"), true); own += V("Security code", s("verificationNumber"), true)
                        own += V("PIN", s("pin"), true)
                        val exp = s("expirationDate").trim()         // "2027-06": said as a card prints it
                        own += V(Kinds.EXPIRES, Regex("(\\d{4})-(\\d{2})").matchEntire(exp)?.let { m -> m.groupValues[2] + "/" + m.groupValues[1] } ?: exp)
                        Kinds.CARD
                    }
                    "identity" -> {
                        own += V("First names", listOf(s("firstName"), s("middleName")).filter { x -> x.isNotBlank() }.joinToString(" ")); own += V("Last name", s("lastName"))
                        own += V("Birthday", s("birthdate")); own += V("Address line 1", s("streetAddress")); own += V("City", s("city")); own += V("Postcode", s("zipOrPostalCode"))
                        own += V("Country", s("countryOrRegion")); own += V("Phone", s("phoneNumber")); own += V("Email", s("email"))
                        Kinds.IDENTITY
                    }
                    "alias" -> {
                        user = it.opt("aliasEmail").text()
                        extra += EntryVersion.Field("Kind", "Email alias (Proton Pass)", false)
                        EntryVersion.KIND_LOGIN
                    }
                    else -> { extra += EntryVersion.Field("Kind", "Proton Pass item of type \"$type\"", false); EntryVersion.KIND_NOTE }
                }
                // whatever else the item's content holds, under the name the file gives it
                for (k in c.keys().asSequence().toList().sorted()) {
                    if (k in taken) continue
                    val v = c.opt(k)
                    val t = when (v) { is JSONArray -> if (v.length() == 0) "" else v.toString(); is JSONObject -> if (v.length() == 0) "" else v.toString(); else -> v.text() }
                    if (t.isNotBlank()) extra += EntryVersion.Field(k, t, true)   // (nothing says what it is: hidden, §14.51)
                }
                for (f in data.optJSONArray("extraFields").objects()) {
                    val n = f.opt("fieldName").text().ifBlank { "Field" }
                    val d = f.optJSONObject("data") ?: JSONObject()
                    when (f.opt("type").text()) {
                        "totp" -> d.opt("totpUri").text().let { t -> if (t.isNotBlank() && totp.isEmpty() && kind == EntryVersion.KIND_LOGIN) totp = t else if (t.isNotBlank()) extra += EntryVersion.Field(n, t, true) }
                        "hidden" -> extra += EntryVersion.Field(n, d.opt("content").text(), true)
                        else -> extra += EntryVersion.Field(n, d.opt("content").text().ifEmpty { d.opt("totpUri").text() }, false)
                    }
                }
                if ((it.optJSONArray("files")?.length() ?: 0) > 0) files++
                val draft = Import.shaped(kind, name, user, password, urls, meta.opt("note").text(), totp, own, extra)
                val id = it.opt("itemId").text()
                items += Import.Item(
                    sourceKey = if (id.isNotBlank()) "proton:$vid/$id" else nth.key("proton:$vid/", name, urls.firstOrNull().orEmpty(), user),
                    draft = draft, deleted = it.optInt("state", 1) == 2, category = Import.categoryOf(draft),
                    marks = Marks(it.opt("pinned") == true, listOfNotNull(vaultName.takeIf { many }?.let(Import::tagOf)?.takeIf { t -> t.isNotEmpty() }), false),
                    created = Import.timeOf(it.opt("createTime")), changed = Import.timeOf(it.opt("modifyTime")),
                )
            }
        }
        val warnings = ArrayList<String>(); val left = ArrayList<String>()
        if (passkeys.isNotEmpty()) warnings += "Passkeys can't come over from Proton Pass (its export keeps each key in a form of its own, which eusafe does not read): " + passkeys.distinct().joinToString(", ") +
            ". Their passwords and everything else arrive; the passkeys stay in Proton Pass."
        if (files > 0) warnings += "Attached files are not brought from a Proton Pass export (how it stores them could not be pinned down from here): $files in the export. Keep them from Proton Pass before you delete it."
        if (many) left += "Separate vaults (the export holds ${ids.size}): eusafe has one vault, so each entry is tagged with the name of the vault it was in."
        return Import.Batch("Proton Pass", items, warnings, left)
    }

    // ---- LastPass's typed notes -------------------------------------------------------

    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    /** "June,2027" as a card prints it ("06/2027"); null for anything else. */
    private fun lastPassMonth(s: String): String? {
        val p = s.split(',').map { it.trim() }
        val m = MONTHS.indexOf(p.getOrNull(0)?.lowercase()); val y = p.getOrNull(1)?.toIntOrNull()
        return if (p.size == 2 && m >= 0 && y != null) "%02d/%04d".format(m + 1, y) else null
    }

    private class NoteShape(val kind: String, val names: Map<String, String>, val document: String? = null)
    private val LASTPASS = mapOf(
        "credit card" to NoteShape(Kinds.CARD, mapOf("name on card" to "Cardholder", "number" to Kinds.CARD_NUMBER, "security code" to "Security code", "expiration date" to Kinds.EXPIRES)),
        "bank account" to NoteShape(Kinds.BANK, mapOf("bank name" to "Bank", "iban number" to "IBAN or account number", "account number" to "IBAN or account number",
            "swift code" to "BIC or sort code", "pin" to "PIN")),
        "wi-fi password" to NoteShape(Kinds.WIFI, mapOf("ssid" to Kinds.WIFI_NETWORK, "password" to "@password", "connection type" to Kinds.WIFI_SECURITY)),
        "server" to NoteShape(Kinds.SERVER, mapOf("hostname" to "Host", "username" to "@user", "password" to "@password")),
        "ssh key" to NoteShape(Kinds.SERVER, mapOf("hostname" to "Host", "private key" to "Private key", "passphrase" to "@password")),
        "address" to NoteShape(Kinds.IDENTITY, mapOf("first name" to "First names", "last name" to "Last name", "address 1" to "Address line 1", "address 2" to "Address line 2",
            "city / town" to "City", "zip / postal code" to "Postcode", "country" to "Country", "email address" to "Email")),
        "software license" to NoteShape(Kinds.LICENCE, mapOf("license key" to "Licence key", "licensee" to "Registered to")),
        "membership" to NoteShape(Kinds.MEMBERSHIP, mapOf("organization" to "Organisation", "membership number" to "Member number")),
        "passport" to NoteShape(Kinds.DOCUMENT, mapOf("number" to "Number", "name" to "Name on it", "country" to "Issuing country", "issuing authority" to "Issuing authority"), "Passport"),
        "driver's license" to NoteShape(Kinds.DOCUMENT, mapOf("number" to "Number", "name" to "Name on it", "country" to "Issuing country"), "Driving licence"),
    )

    /**
     * A LastPass secure note that says what it is ("NoteType:Credit Card", then a "Name:Value" a line, then
     * "Notes:" and the free text): the entry of that kind, every line it does not know as a field under its own
     * name. Null for a plain note (no NoteType line): its text is the note.
     */
    fun lastPassNote(title: String, text: String, user: String, password: String, totp: String, more: List<EntryVersion.Field>, left: MutableSet<String>): EntryDraft? {
        val lines = text.lines()
        if (lines.firstOrNull()?.startsWith("NoteType:") != true) return null
        val type = lines.first().substringAfter(':').trim()
        val pairs = ArrayList<Pair<String, String>>(); var notes = ""
        var i = 1
        while (i < lines.size) {
            val line = lines[i]
            val at = line.indexOf(':')
            if (line.startsWith("Notes:")) { notes = (listOf(line.substringAfter(':')) + lines.drop(i + 1)).joinToString("\n").trim(); break }
            if (at > 0) pairs += line.substring(0, at).trim() to line.substring(at + 1)
            else if (pairs.isNotEmpty() && line.isNotEmpty()) pairs[pairs.size - 1] = pairs.last().let { it.first to it.second + "\n" + line }
            i++
        }
        val shape = LASTPASS[type.lowercase()]
        val own = ArrayList<V>(); val extra = ArrayList<EntryVersion.Field>()
        var u = user; var p = password
        if (shape == null) extra += EntryVersion.Field("Kind", type, false)
        shape?.document?.let { own += V("Document", it) }
        if (shape?.kind == Kinds.LICENCE) own += V("Product", title)
        for ((name, value) in pairs) {
            if (value.isBlank()) continue
            if (name == "Language") { left += "The \"Language\" line of LastPass's typed notes."; continue }
            val secret = Import.secretName(name) || name.equals("Number", ignoreCase = true) && shape?.kind == Kinds.CARD
            when (val to = shape?.names?.get(name.lowercase())) {
                null -> extra += EntryVersion.Field(name, value, true)     // (a line eusafe does not know: hidden, §14.51)
                "@user" -> if (u.isBlank()) u = value else extra += EntryVersion.Field(name, value, false)
                "@password" -> if (p.isEmpty()) p = value else extra += EntryVersion.Field(name, value, true)
                Kinds.WIFI_SECURITY -> { own += V(to, Import.wifiSecurity(value)); extra += EntryVersion.Field(name, value, false) }
                Kinds.EXPIRES -> lastPassMonth(value)?.let { own += V(to, it) } ?: run { extra += EntryVersion.Field(name, value, false) }
                else -> if (own.any { it.name == to }) extra += EntryVersion.Field(name, value, secret) else own += V(to, value, secret && to != "PIN")
            }
        }
        return Import.shaped(shape?.kind ?: EntryVersion.KIND_NOTE, title, u, p, emptyList(), notes, totp, own, extra + more)
    }

    // ---- KeePass XML ------------------------------------------------------------------

    /** A time as KeePass's XML says it: ISO 8601, or (as inside a KDBX 4 file) Base64 of the seconds since year 1. */
    private fun keepassTime(s: String): Long? {
        val t = s.trim()
        if (t.isEmpty()) return null
        Import.timeOf(t)?.let { if (t.any { c -> c == '-' || c == ':' }) return it }
        return runCatching {
            val b = Base64.getDecoder().decode(t)
            if (b.size != 8) return null
            var n = 0L
            for (i in 7 downTo 0) n = (n shl 8) or (b[i].toLong() and 0xff)
            ((n - 62_135_596_800L) * 1000).takeIf { it > 0 }
        }.getOrNull()
    }

    /**
     * KeePass 2's own XML (File › Export › KeePass XML (2.x); KeePassXC writes the same): groups of entries, each
     * entry its named strings. The groups become tags, what is in the recycle bin arrives in Deleted, the older
     * versions an entry keeps give their passwords to its history.
     */
    fun keepassXml(text: String): Import.Batch {
        val root = TinyXml.parse(text)
        require(root.name == "KeePassFile") { "this XML file is not a KeePass export (its outermost part is <${root.name.take(40)}>, not <KeePassFile>)" }
        val bin = root.kid("Meta")?.kid("RecycleBinUUID")?.text?.trim().orEmpty()
        val top = root.kid("Root")?.kids("Group").orEmpty()
        val nth = Import.Nth()
        val items = ArrayList<Import.Item>()
        val withFiles = ArrayList<String>(); var autoType = 0; var older = 0
        // The attached files: KeePass keeps them once, in Meta/Binaries, each with an ID and (mostly) gzip-compressed;
        // an entry names one by <Binary><Key>name</Key><Value Ref="ID"/></Binary>. An older export may hold the
        // bytes in the entry's own <Value>. All of it is Base64 in the XML's text.
        class Bin(val base64: String, val gzip: Boolean)
        val pool = HashMap<String, Bin>()
        for (b in root.kid("Meta")?.kid("Binaries")?.kids("Binary").orEmpty())
            b.attrs["ID"]?.let { id -> pool.putIfAbsent("ref:$id", Bin(b.text, b.attrs["Compressed"].equals("True", true))) }
        var inline = 0
        // (a stack, not a function calling itself: the groups may be nested as deeply as the reader allowed)
        class At(val group: TinyXml.Node, val path: String, val binned: Boolean)
        val stack = ArrayDeque<At>()
        top.asReversed().forEach { stack.addLast(At(it, "", false)) }
        while (stack.isNotEmpty()) {
            val at = stack.removeLast()
            val binned = at.binned || (bin.isNotEmpty() && at.group.kid("UUID")?.text?.trim() == bin)
            for (g in at.group.kids("Group").asReversed())
                stack.addLast(At(g, listOf(at.path, g.kid("Name")?.text?.trim().orEmpty()).filter { it.isNotEmpty() }.joinToString("/"), binned))
            for (e in at.group.kids("Entry")) {
                val strings = LinkedHashMap<String, Pair<String, Boolean>>()
                for (s in e.kids("String")) {
                    val k = s.kid("Key")?.text.orEmpty()
                    val v = s.kid("Value")
                    val secret = v?.attrs?.let { a -> a["ProtectInMemory"].equals("True", true) || a["Protected"].equals("True", true) } == true
                    if (k.isNotEmpty()) strings.putIfAbsent(k, (v?.text.orEmpty()) to secret)
                }
                fun take(k: String): String = strings.remove(k)?.first.orEmpty()
                val title = take("Title"); val user = take("UserName"); val password = take("Password"); val url = take("URL"); val notes = take("Notes")
                val urls = ArrayList<String>(); if (url.isNotBlank()) urls += url.trim()
                // the further addresses KeePassXC and the KeePass plug-ins keep ("KP2A_URL", "KP2A_URL_1", …)
                for (k in strings.keys.filter { it == "KP2A_URL" || it.startsWith("KP2A_URL_") }) take(k).trim().takeIf { it.isNotEmpty() }?.let { urls += it }
                var totp = take("otp")
                if (totp.isBlank()) {
                    val secret = take("TimeOtp-Secret-Base32")
                    if (secret.isNotBlank()) {
                        val period = strings["TimeOtp-Period"]?.first?.trim()?.toIntOrNull(); val digits = strings["TimeOtp-Length"]?.first?.trim()?.toIntOrNull()
                        val algo = when (strings["TimeOtp-Algorithm"]?.first?.trim()) { null, "", "HMAC-SHA-1" -> "SHA1"; "HMAC-SHA-256" -> "SHA256"; "HMAC-SHA-512" -> "SHA512"; else -> null }
                        if (algo != null) {
                            take("TimeOtp-Period"); take("TimeOtp-Length"); take("TimeOtp-Algorithm")
                            totp = if ((period ?: 30) == 30 && (digits ?: 6) == 6 && algo == "SHA1") secret.trim()
                                else "otpauth://totp/eusafe?secret=${secret.trim().replace(" ", "")}&period=${period ?: 30}&digits=${digits ?: 6}&algorithm=$algo"
                        } else totp = secret.trim()       // (an algorithm eusafe does not know: its lines stay as fields beside the key)
                    }
                }
                if (totp.isBlank() && strings["TOTP Seed"] != null) {
                    totp = take("TOTP Seed").trim().replace(" ", "")
                    if (strings["TOTP Settings"]?.first?.trim() in setOf("30;6", "")) take("TOTP Settings")
                }
                val extra = strings.map { (k, v) -> EntryVersion.Field(k, v.first, v.second || Import.secretName(k)) }.filter { it.value.isNotEmpty() }.toMutableList()
                val times = e.kid("Times")
                if (times?.kid("Expires")?.text?.trim().equals("True", true)) keepassTime(times?.kid("ExpiryTime")?.text.orEmpty())?.let { extra += EntryVersion.Field("Expires", Import.isoDate(it), false) }
                val attached = ArrayList<Import.Attached>()
                for (b in e.kids("Binary")) {
                    val v = b.kid("Value")
                    val name = b.kid("Key")?.text?.trim().orEmpty().ifBlank { "file" }
                    val ref = v?.attrs?.get("Ref")
                    val key = when {
                        v == null -> null
                        ref != null -> "ref:$ref".takeIf { it in pool }
                        v.text.isNotBlank() -> "inline:${inline++}".also { pool[it] = Bin(v.text, v.attrs["Compressed"].equals("True", true)) }
                        else -> null
                    }
                    if (key == null) withFiles += title.ifBlank { "(untitled)" }
                    // (its size: what the Base64 holds, which for a compressed one is not the file's: not said then)
                    else attached += Import.Attached(name, if (pool.getValue(key).gzip) -1 else pool.getValue(key).base64.count { !it.isWhitespace() }.toLong() * 3 / 4, key)
                }
                e.kid("AutoType")?.let { a -> if (a.kids("Association").isNotEmpty() || a.kid("DefaultSequence")?.text?.isNotBlank() == true) autoType++ }
                val past = e.kid("History")?.kids("Entry").orEmpty()
                older += past.size
                val history = past.mapNotNull { h ->
                    val p = h.kids("String").firstOrNull { it.kid("Key")?.text == "Password" }?.kid("Value")?.text.orEmpty()
                    if (p.isEmpty()) null else (keepassTime(h.kid("Times")?.kid("LastModificationTime")?.text.orEmpty()) ?: 0L) to p
                }.sortedBy { it.first }.fold(ArrayList<Pair<Long, String>>()) { acc, h -> if (acc.lastOrNull()?.second != h.second) acc += h; acc }
                    .let { hs -> if (hs.lastOrNull()?.second == password) hs.dropLast(1) else hs }
                val kind = if (user.isBlank() && password.isEmpty() && urls.isEmpty() && totp.isBlank()) EntryVersion.KIND_NOTE else EntryVersion.KIND_LOGIN
                val draft = Import.shaped(kind, title, user, password, urls, notes, totp, extra = extra)
                val uuid = e.kid("UUID")?.text?.trim().orEmpty()
                val tags = e.kid("Tags")?.text.orEmpty().split(';', ',').map { it.trim() }.filter { it.isNotEmpty() } + listOfNotNull(Import.tagOf(at.path).takeIf { it.isNotEmpty() && !binned })
                items += Import.Item(
                    sourceKey = if (uuid.isNotEmpty()) "keepass:$uuid" else nth.key("keepass:", title, url, user),
                    draft = draft, deleted = binned, history = history, category = Import.categoryOf(draft),
                    marks = Marks(false, tags.distinct(), false),
                    created = keepassTime(times?.kid("CreationTime")?.text.orEmpty()), changed = keepassTime(times?.kid("LastModificationTime")?.text.orEmpty()),
                    files = attached,
                )
            }
        }
        val warnings = ArrayList<String>(); val left = ArrayList<String>()
        if (withFiles.isNotEmpty()) warnings += "Some attached files are named in this export and their bytes are not in it: " + withFiles.distinct().joinToString(", ") +
            ". Keep them from KeePass before you delete the database."
        val files = if (items.none { it.files.isNotEmpty() }) null else Import.Files { wanted, take ->
            for (key in wanted) {
                val bin = pool[key] ?: continue
                val raw = try { Base64.getDecoder().decode(bin.base64.filterNot { it.isWhitespace() }) } catch (_: IllegalArgumentException) { continue }
                // (a compressed one is unpacked as it is read, into the sealed file, and never beyond what a file may hold: the taker stops it)
                val input: InputStream = try { if (bin.gzip) java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(raw)) else java.io.ByteArrayInputStream(raw) } catch (_: java.io.IOException) { continue }
                input.use { take(key, it) }
            }
        }
        if (items.any { it.marks?.tags?.isNotEmpty() == true }) left += "Groups arrive as tags, a group inside a group as \"outer/inner\": eusafe has tags, not folders."
        if (older > 0) left += "Of the $older older version${if (older == 1) "" else "s"} KeePass keeps of its entries, the passwords arrive as each entry's history; what else an older version said does not."
        if (autoType > 0) left += "Auto-type sequences and window matches ($autoType entr${if (autoType == 1) "y" else "ies"}): eusafe does not type into other windows."
        left += "Icons, colours and the database's own settings."
        return Import.Batch("KeePass (XML)", items, warnings, left, files)
    }
}

/**
 * As much of XML as a KeePass export uses, read by hand so that it is the same on the phone and the desktop and
 * has nothing in it that a hostile file can turn on: NO document type and so no entities of the file's own (the
 * file is refused where one is declared), no includes, no network. Elements, attributes, text, CDATA, comments,
 * processing instructions, the five named characters and numbered ones. A file that ends inside an element, closes
 * one it did not open, or nests deeper than [MAX_DEPTH] is refused in words.
 */
internal object TinyXml {
    const val MAX_DEPTH = 256

    class Node(val name: String) {
        val attrs = HashMap<String, String>()
        val kids = ArrayList<Node>()
        private val sb = StringBuilder()
        val text: String get() = sb.toString()
        fun add(s: CharSequence) { sb.append(s) }
        fun kid(n: String): Node? = kids.firstOrNull { it.name == n }
        fun kids(n: String): List<Node> = kids.filter { it.name == n }
    }

    private fun bad(what: String): Nothing = throw IllegalArgumentException("this XML file cannot be read: $what")

    fun unescape(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val end = if (c == '&') s.indexOf(';', i + 1) else -1
            if (end < 0 || end - i > 10) { out.append(c); i++; continue }
            val name = s.substring(i + 1, end)
            val rep: String? = when {
                name == "amp" -> "&"; name == "lt" -> "<"; name == "gt" -> ">"; name == "quot" -> "\""; name == "apos" -> "'"
                name.startsWith("#x") || name.startsWith("#X") -> name.substring(2).toIntOrNull(16)?.let(::codePoint)
                name.startsWith("#") -> name.substring(1).toIntOrNull()?.let(::codePoint)
                else -> null
            }
            if (rep == null) { out.append(c); i++ } else { out.append(rep); i = end + 1 }
        }
        return out.toString()
    }

    private fun codePoint(n: Int): String? = if (n in 1..0x10FFFF && n !in 0xD800..0xDFFF) String(Character.toChars(n)) else null

    fun parse(text: String): Node {
        val s = text
        val stack = ArrayList<Node>()
        var root: Node? = null
        var i = 0
        while (i < s.length) {
            val lt = s.indexOf('<', i)
            if (lt < 0) { if (stack.isNotEmpty()) stack.last().add(unescape(s.substring(i))); break }
            if (lt > i && stack.isNotEmpty()) stack.last().add(unescape(s.substring(i, lt)))
            when {
                s.startsWith("<?", lt) -> { val e = s.indexOf("?>", lt); if (e < 0) bad("it ends inside an instruction"); i = e + 2 }
                s.startsWith("<!--", lt) -> { val e = s.indexOf("-->", lt + 4); if (e < 0) bad("it ends inside a comment"); i = e + 3 }
                s.startsWith("<![CDATA[", lt) -> {
                    val e = s.indexOf("]]>", lt + 9); if (e < 0) bad("it ends inside a CDATA part")
                    if (stack.isNotEmpty()) stack.last().add(s.substring(lt + 9, e)); i = e + 3
                }
                s.startsWith("<!", lt) -> bad("it declares a document type, which eusafe does not read (no export of KeePass has one)")
                s.startsWith("</", lt) -> {
                    val e = s.indexOf('>', lt); if (e < 0) bad("it ends inside a closing tag")
                    val name = s.substring(lt + 2, e).trim()
                    if (stack.isEmpty() || stack.last().name != name) bad("</$name> closes what was not open".take(120))
                    stack.removeAt(stack.size - 1); i = e + 1
                }
                else -> {
                    // <name a="b" c='d' [/]>
                    var j = lt + 1
                    while (j < s.length && !s[j].isWhitespace() && s[j] != '>' && s[j] != '/') j++
                    val name = s.substring(lt + 1, j)
                    if (name.isEmpty()) bad("a tag has no name")
                    if (root != null && stack.isEmpty()) bad("it holds more than one outermost part")
                    val node = Node(name)
                    var selfClosed = false
                    while (true) {
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length) bad("it ends inside a tag")
                        if (s[j] == '>') { j++; break }
                        if (s[j] == '/') { if (j + 1 < s.length && s[j + 1] == '>') { selfClosed = true; j += 2; break } else bad("a stray \"/\" in a tag") }
                        val k0 = j
                        while (j < s.length && s[j] != '=' && s[j] != '>' && s[j] != '/' && !s[j].isWhitespace()) j++
                        val key = s.substring(k0, j)
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length || s[j] != '=') bad("an attribute has no value")
                        j++
                        while (j < s.length && s[j].isWhitespace()) j++
                        if (j >= s.length || (s[j] != '"' && s[j] != '\'')) bad("an attribute's value is not in quotes")
                        val q = s[j]; val e = s.indexOf(q, j + 1); if (e < 0) bad("it ends inside an attribute")
                        node.attrs.putIfAbsent(key, unescape(s.substring(j + 1, e)))
                        j = e + 1
                    }
                    if (stack.isEmpty()) root = node else stack.last().kids += node
                    if (!selfClosed) { if (stack.size >= MAX_DEPTH) bad("it is nested deeper than $MAX_DEPTH"); stack += node }
                    i = j
                }
            }
        }
        if (stack.isNotEmpty()) bad("it ends inside <${stack.last().name.take(40)}>: the file is cut short")
        return root ?: bad("it holds nothing")
    }
}
