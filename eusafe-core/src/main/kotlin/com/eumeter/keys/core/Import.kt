package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

/**
 * Bringing a vault in from another password manager. 1Password first: its
 * full export (.1pux), then CSV, which covers 1Password's CSV and the exports
 * of Bitwarden, Chrome, Firefox, Proton Pass, KeePass and most others.
 *
 * THE RULE: nothing is silently dropped. Every item becomes an entry; every
 * field eusafe has no slot for becomes an extra field (hidden when it was
 * secret in the source); archived items arrive deleted (restorable, out of the
 * way); the old passwords 1Password kept arrive as the entry's history. The
 * one thing that can't come over yet — attached files — is counted and named
 * in [Batch.warnings].
 *
 * Every item gets an id from its source ([Item.sourceKey]), so importing the
 * same export again updates those entries instead of doubling them.
 */
object Import {

    class Item(
        /** Stable within its source: re-importing the same item finds the same entry. */
        val sourceKey: String,
        val draft: EntryDraft,
        /** Archived or in the bin where it came from: it arrives deleted (restorable). */
        val archived: Boolean = false,
        /** Older passwords, oldest first, with when they stopped being current (ms). */
        val history: List<Pair<Long, String>> = emptyList(),
        /** What it was in the source ("Login", "Credit Card" …), for the preview. */
        val category: String,
        /**
         * Favourite, tags and eusafe's own archive, where the source is eusafe itself and says so
         * ([Export]); null: the source says nothing, and an entry that is already here keeps its own.
         */
        val marks: Marks? = null,
    ) {
        val deleted: Boolean get() = archived
    }

    class Batch(val source: String, val items: List<Item>, val warnings: List<String>) {
        val byCategory: Map<String, Int> get() = items.groupingBy { it.category }.eachCount()
    }

    /** Which reader fits; reads only what it needs from the stream. */
    fun read(fileName: String, open: () -> InputStream): Batch {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".1pux") || lower.endsWith(".zip") -> onePux(open)
            else -> csv(text(open))
        }
    }

    /**
     * The most of a file that is read: far above any real export (a 1Password export of thousands of items is a
     * few megabytes), and what keeps a file that is something else (or a small ZIP that unpacks to gigabytes)
     * from being read until memory runs out.
     */
    const val MAX_BYTES = 64 * 1024 * 1024

    /** The whole of a chosen file as text; a file over [MAX_BYTES] is refused in words. */
    fun text(open: () -> InputStream): String = open().use { bounded(it).toString(Charsets.UTF_8) }

    internal fun bounded(input: InputStream, max: Int = MAX_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            require(out.size() + n <= max) { "this file is too large to be a password export (over ${max / (1024 * 1024)} MB)" }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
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

    /**
     * A 1Password Unencrypted Export: a ZIP holding export.data (JSON:
     * accounts → vaults → items) and files/. Only export.data is read; files
     * are counted, not opened.
     */
    fun onePux(open: () -> InputStream): Batch {
        var data: String? = null
        var files = 0
        ZipInputStream(open()).use { zip ->
            var entries = 0
            while (true) {
                val e = zip.nextEntry ?: break
                require(++entries <= 100_000) { "this ZIP holds too many files to be a 1Password export" }
                when {
                    e.name == "export.data" -> data = bounded(zip).toString(Charsets.UTF_8)
                    e.name.startsWith("files/") && !e.isDirectory -> files++
                }
            }
        }
        val text = data ?: throw IllegalArgumentException("this .1pux has no export.data — is it a 1Password export?")
        return onePuxData(JSONObject(text), files)
    }

    fun onePuxData(root: JSONObject, filesInArchive: Int = 0): Batch {
        val items = ArrayList<Item>()
        val warnings = ArrayList<String>()
        val withFiles = ArrayList<String>()
        val vaults = root.optJSONArray("accounts").objects().flatMap { it.optJSONArray("vaults").objects() }
        val manyVaults = vaults.size > 1
        for (vault in vaults) {
            val vAttrs = vault.optJSONObject("attrs") ?: JSONObject()
            val vaultId = vAttrs.optString("uuid")
            val vaultName = vAttrs.optString("name")
            for (item in vault.optJSONArray("items").objects()) {
                val it = onePuxItem(item, vaultId, vaultName.takeIf { manyVaults })
                items += it
                val d = item.optJSONObject("details")
                if (item.has("file") || d?.has("documentAttributes") == true ||
                    d?.optJSONArray("sections").objects().flatMap { s -> s.optJSONArray("fields").objects() }
                        .any { f -> f.optJSONObject("value")?.has("file") == true }) {
                    withFiles += it.draft.title.ifBlank { "(untitled)" }
                }
            }
        }
        if (withFiles.isNotEmpty() || filesInArchive > 0) {
            warnings += "Attached files can't come over yet (eusafe doesn't hold files): " +
                (if (withFiles.isEmpty()) "$filesInArchive file(s) in the export" else withFiles.distinct().joinToString(", ")) +
                ". Keep them from 1Password before you delete it."
        }
        return Batch("1Password", items, warnings)
    }

    private fun onePuxItem(item: JSONObject, vaultId: String, vaultName: String?): Item {
        val overview = item.optJSONObject("overview") ?: JSONObject()
        val details = item.optJSONObject("details") ?: JSONObject()
        val categoryId = item.optString("categoryUuid")
        val category = CATEGORIES[categoryId] ?: "1Password item"
        val fields = ArrayList<EntryVersion.Field>()

        var user = ""; var password = ""
        for (f in details.optJSONArray("loginFields").objects()) {
            val value = f.optString("value")
            when (f.optString("designation")) {
                "username" -> if (user.isEmpty()) user = value else fields += EntryVersion.Field(f.optString("name").ifBlank { "Username" }, value, false)
                "password" -> if (password.isEmpty()) password = value else fields += EntryVersion.Field(f.optString("name").ifBlank { "Password" }, value, true)
                else -> if (value.isNotEmpty()) fields += EntryVersion.Field(f.optString("name").ifBlank { "Field" }, value,
                    f.optString("fieldType", f.optString("type")) == "P")
            }
        }
        if (password.isEmpty()) password = details.optString("password")

        var totp = ""
        for (section in details.optJSONArray("sections").objects()) {
            val sectionTitle = section.optString("title")
            for (f in section.optJSONArray("fields").objects()) {
                val v = f.optJSONObject("value") ?: continue
                val name = f.optString("title").ifBlank { sectionTitle }.ifBlank { f.optString("id") }.ifBlank { "Field" }
                val key = v.keys().asSequence().firstOrNull() ?: continue
                val raw = v.opt(key)
                if (key == "totp") {
                    val t = raw?.toString().orEmpty()
                    if (t.isNotBlank() && totp.isEmpty()) totp = t
                    else if (t.isNotBlank()) fields += EntryVersion.Field(name, t, true)
                    continue
                }
                if (key == "file") continue
                val (text, hidden) = sectionValue(key, raw)
                if (text.isNotBlank()) fields += EntryVersion.Field(name, text, hidden)
            }
        }

        val urls = buildList {
            overview.optString("url").takeIf { it.isNotBlank() }?.let(::add)
            overview.optJSONArray("urls").objects().map { it.optString("url") }.filter { it.isNotBlank() }.forEach(::add)
        }.distinct()
        overview.optJSONArray("tags")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } }
            ?.takeIf { it.isNotEmpty() }?.let { fields += EntryVersion.Field("Tags", it.joinToString(", "), false) }
        if (categoryId != "001" && categoryId != "003" && categoryId != "005") fields.add(0, EntryVersion.Field("Kind", category, false))
        vaultName?.takeIf { it.isNotBlank() }?.let { fields += EntryVersion.Field("1Password vault", it, false) }

        val isLogin = categoryId == "001" || categoryId == "005" || user.isNotEmpty() || password.isNotEmpty()
        val draft = EntryDraft(
            kind = if (isLogin) EntryVersion.KIND_LOGIN else EntryVersion.KIND_NOTE,
            title = overview.optString("title"),
            user = user, password = password, urls = urls,
            notes = details.optString("notesPlain"), totp = totp, fields = fields,
        )
        val history = details.optJSONArray("passwordHistory").objects()
            .mapNotNull { h -> h.optString("value").takeIf { it.isNotEmpty() && it != password }?.let { h.optLong("time") * 1000 to it } }
            .sortedBy { it.first }
        return Item(
            sourceKey = "1password:$vaultId/${item.optString("uuid")}",
            draft = draft,
            archived = item.optString("state") == "archived" || item.optBoolean("trashed", false),
            history = history,
            category = category,
        )
    }

    /** A section field's value as text, and whether it was secret. Unknown kinds come over as their raw text. */
    private fun sectionValue(key: String, raw: Any?): Pair<String, Boolean> = when (key) {
        "concealed", "creditCardNumber" -> raw.text() to true
        "date" -> (raw as? Number)?.let { isoDate(it.toLong() * 1000) }.orEmpty().ifEmpty { raw.text() } to false
        "monthYear" -> ((raw as? Number)?.toInt()?.let { "%02d/%04d".format(it % 100, it / 100) } ?: raw.text()) to false
        "email" -> ((raw as? JSONObject)?.optString("email_address") ?: raw.text()) to false
        "address" -> ((raw as? JSONObject)?.let { a ->
            listOf("street", "city", "state", "zip", "country").map { a.optString(it) }.filter { it.isNotBlank() }.joinToString(", ")
        } ?: raw.text()) to false
        "sshKey" -> (raw as? JSONObject)?.optString("privateKey")?.takeIf { it.isNotBlank() }?.let { it to true }
            ?: (raw.text() to true)
        else -> raw.text() to false
    }

    private fun Any?.text(): String = when (this) {
        null, JSONObject.NULL -> ""
        is String -> this
        else -> toString()
    }

    private fun isoDate(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> List(a.length()) { a.optJSONObject(it) }.filterNotNull() }.orEmpty()

    // ---- CSV --------------------------------------------------------------------

    private val TITLE = setOf("title", "name")
    private val URL = setOf("url", "urls", "website", "web site", "login_uri", "uri", "login url", "origin_url")
    private val USER = setOf("username", "user name", "login_username", "login name", "user")
    private val EMAIL = setOf("email", "e-mail")
    private val PASSWORD = setOf("password", "login_password")
    private val TOTP = setOf("otpauth", "totp", "login_totp", "one-time password", "otp", "2fa")
    private val NOTES = setOf("notes", "note", "extra", "comments", "comment")
    private val ARCHIVED = setOf("archived")
    private val TYPE = setOf("type")
    /** Flag columns left out when they say "no" (every other non-empty column is kept as a field). */
    private val FLAGS = setOf("favorite", "favourite", "reprompt")

    fun csv(text: String): Batch {
        val rows = parseCsv(text.removePrefix("﻿")).filter { r -> r.any { it.isNotBlank() } }
        require(rows.isNotEmpty()) { "the file is empty" }
        val header = rows.first().map { it.trim().lowercase() }
        fun col(names: Set<String>) = header.indexOfFirst { it in names }
        val iTitle = col(TITLE); val iUrl = col(URL); val iUser = col(USER); val iEmail = col(EMAIL)
        val iPass = col(PASSWORD); val iTotp = col(TOTP); val iNotes = col(NOTES); val iArch = col(ARCHIVED); val iType = col(TYPE)
        require(iPass >= 0 || iNotes >= 0 || iUser >= 0) {
            "this doesn't look like a password export (no password, username or notes column)"
        }
        val userCol = if (iUser >= 0) iUser else iEmail
        // eusafe's own columns ([Export.csv]): how the entry is organised
        val iFav = header.indexOf(Export.MARK_FAVOURITE); val iTags = header.indexOf(Export.MARK_TAGS); val iPut = header.indexOf(Export.MARK_ARCHIVED)
        val hasMarks = iFav >= 0 || iTags >= 0 || iPut >= 0
        val yes = setOf("yes", "true", "1")
        val used = setOf(iTitle, iUrl, userCol, iPass, iTotp, iNotes, iArch, iType, iFav, iTags, iPut)
        val is1P = header.take(9) == listOf("title", "url", "username", "password", "otpauth", "favorite", "archived", "tags", "notes")
        val seen = HashMap<String, Int>()
        val items = rows.drop(1).map { r ->
            fun at(i: Int) = if (i in r.indices) r[i] else ""
            val url = at(iUrl).trim()
            val extra = header.indices
                .filter { i -> i !in used && at(i).isNotBlank() && !(header[i] in FLAGS && at(i).trim().lowercase() in setOf("false", "0", "no")) }
                .map { i -> EntryVersion.Field(rows.first()[i].trim(), at(i), header[i].let { h -> "pass" in h || "secret" in h || "pin" in h || "cvv" in h }) }
            val type = at(iType).trim().lowercase()
            val title = at(iTitle).ifBlank { hostOf(url) ?: "" }
            // A kind eusafe knows, named in the type column (its own export): the row is that kind, its columns the kind's fields.
            val tabled = Kinds.of(type)?.takeIf { Kinds.isTabled(it.id) }
            val draft = if (tabled != null) Kinds.finished(EntryDraft(
                kind = tabled.id, title = at(iTitle), user = at(userCol), password = at(iPass),
                urls = url.split(Regex("[,\\s]+")).filter { it.isNotBlank() }, notes = at(iNotes), totp = at(iTotp), fields = extra,
            )) else EntryDraft(
                kind = if (type == "note" || type == "securenote" || (at(iPass).isBlank() && at(userCol).isBlank() && at(iNotes).isNotBlank())) EntryVersion.KIND_NOTE else EntryVersion.KIND_LOGIN,
                title = title, user = at(userCol), password = at(iPass),
                urls = url.split(Regex("[,\\s]+")).filter { it.isNotBlank() },
                notes = at(iNotes), totp = at(iTotp), fields = extra,
            )
            // Identity = title + address + user; identical rows are told apart by
            // how many came before, so re-importing (even reordered) never doubles.
            val base = sha256(listOf(title, url, at(userCol)).joinToString("\u0000").toByteArray()).toHex().take(32)
            val nth = seen.merge(base, 1, Int::plus)!!
            Item(
                sourceKey = "csv:$base" + if (nth > 1) "#$nth" else "",
                draft = draft,
                archived = at(iArch).trim().lowercase() in setOf("true", "1", "yes"),
                category = tabled?.one ?: if (draft.kind == EntryVersion.KIND_NOTE) "Other secret" else "Login",
                marks = if (!hasMarks) null else Marks(
                    at(iFav).trim().lowercase() in yes, at(iTags).split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }, at(iPut).trim().lowercase() in yes),
            )
        }
        return Batch(if (is1P) "1Password (CSV)" else "CSV", items, emptyList())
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
        return host.removePrefix("www.").takeIf { it.contains('.') && !it.startsWith(".") && !it.endsWith(".") }
    }
}
