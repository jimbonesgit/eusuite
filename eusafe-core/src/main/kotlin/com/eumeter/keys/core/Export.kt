package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Taking a vault OUT of eusafe (2026-11-22: until now the only way out was
 * `java Recover.java`). Two files, both made on the device from the open
 * vault, written only where the person saves them:
 *
 *  - [csv]: the common columns every password manager reads — and anyone
 *    else: it is plain text. The screen says so before it is made.
 *  - [sealed]: everything (hidden fields as hidden, deleted entries as
 *    deleted, older passwords as history), sealed with a passphrase chosen for
 *    that file by the same stretching and cipher as a device's passphrase
 *    ([PassphraseWrap.seal]: Argon2id, written as "v":2 since 2026-12-15; a
 *    "v":1 export, stretched with PBKDF2, is still read). Only eusafe reads it
 *    back ([openSealed]).
 *
 * Neither holds the 24 words or any key of the vault.
 */
object Export {
    const val KIND = "eulock-export"
    /** An exported entry's [Import.Item.sourceKey]: this, then the entry's own id. */
    const val KEY_PREFIX = "eulock:"
    /** The same for "v":1 and "v":2: the purpose it binds is "an export", and the stretching binds itself (another stretching, another key). */
    private val AAD = "eulock-export v1".toByteArray(Charsets.UTF_8)
    /** The version written: 2 = stretched with Argon2id. 1 = PBKDF2, read only. */
    const val VERSION = 2

    /** The sealed export's name inside an export that carries its files ([withFiles]). */
    const val ZIP_JSON = "eusafe-export.json"

    /** The fixed columns, named as [Import.csv] (and most other managers) read them. */
    val COLUMNS = listOf("name", "url", "username", "password", "totp", "notes", "type")

    /** Column names [Import.csv] would read as something other than a plain extra field. */
    private val TAKEN = setOf("archived", "favorite", "favourite", "reprompt", MARK_FAVOURITE, MARK_TAGS, MARK_ARCHIVED, MARK_GUARDED)

    /**
     * eusafe's own columns for how an entry is organised, written only when some entry has the mark. Named so that
     * no other manager's column is mistaken for them: there "archived", "favorite" and "tags" keep the meaning
     * [Import.csv] always gave them.
     */
    const val MARK_FAVOURITE = "eusafe favourite"
    const val MARK_TAGS = "eusafe tags"
    const val MARK_ARCHIVED = "eusafe archived"
    /**
     * A CELL A SPREADSHEET WOULD RUN (2026-12-25, docs/EUSAFE.md §14.48). A name, a note or a password is what a
     * site, a member of a collection or an imported file made it; one that begins with = + - @, a tab or a
     * return is read by a spreadsheet as a formula ("=HYPERLINK(…)" sends the row's password to its writer at
     * one press). Such a cell is written with a ' before it, which makes it text there. So that eusafe's own
     * import gives back exactly what was kept, the row says "yes" in this column, written only when some row
     * needs it: in a row that says so, every cell that begins with ' has that one ' taken off again (and so, in
     * such a row, a cell that begins with ' of its own is given one more on the way out). The column names of
     * a file that has this column are treated the same way. Another manager will not take the ' off.
     */
    const val MARK_GUARDED = "eusafe guarded"
    private fun runs(s: String) = s.isNotEmpty() && s[0] in "=+-@\t\r"
    internal fun guarded(cells: List<String>): List<String>? = if (cells.none(::runs)) null else cells.map { if (runs(it) || it.startsWith("'")) "'$it" else it }
    /** What [guarded] wrote, as it was. */
    internal fun unguarded(cells: List<String>): List<String> = cells.map { if (it.startsWith("'")) it.substring(1) else it }

    /**
     * The current version of each entry as CSV (RFC 4180). Extra fields get a
     * column each, named by the field, after the fixed ones — a CSV column
     * can't say "hidden", so that mark is lost on the way back in (the sealed
     * export keeps it; for the fields of a kind eusafe knows, [Import.csv] puts
     * it back from [Kinds]).
     *
     * Every kind is a row: "type" says which ([Kinds] ids; a made password is
     * a "login" row, as it always was), and the kind's own fields are columns
     * like any extra field. WHAT A CSV DROPS: which fields were hidden (a field
     * that is none of its kind's own comes back hidden, whatever it was: §14.51), older
     * passwords, deleted entries, a site's password settings.
     */
    fun csv(entries: List<EntryVersion>): String {
        // A column per field name, as many times as the entry that repeats the name most.
        val extra = ArrayList<String>()
        for (e in entries) {
            val seen = HashMap<String, Int>()
            for (f in e.fields) {
                val name = columnOf(f.name)
                val nth = seen.merge(name, 1, Int::plus)!!
                if (extra.count { it == name } < nth) extra += name
            }
        }
        val out = StringBuilder()
        val marks = listOfNotNull(
            MARK_FAVOURITE.takeIf { entries.any { it.favourite } }, MARK_TAGS.takeIf { entries.any { it.tags.isNotEmpty() } },
            MARK_ARCHIVED.takeIf { entries.any { it.archived } },
        )
        val rows = ArrayList<List<String>>(entries.size)
        for (e in entries) {
            val row = ArrayList<String>()
            row += e.title; row += e.urls.joinToString(" "); row += e.user; row += e.password; row += e.totp; row += e.notes
            row += if (Kinds.isTabled(e.kind) || e.kind == EntryVersion.KIND_NOTE) e.kind else "login"
            val left = e.fields.groupBy { columnOf(it.name) }.mapValues { it.value.toMutableList() }
            for (name in extra) row += left[name]?.removeFirstOrNull()?.value.orEmpty()
            for (m in marks) row += when (m) {
                MARK_FAVOURITE -> if (e.favourite) "yes" else ""
                MARK_TAGS -> e.tags.joinToString("\n")
                else -> if (e.archived) "yes" else ""
            }
            rows += row
        }
        val head = COLUMNS + extra + marks
        val safe = rows.map(::guarded)
        if (safe.all { it == null } && guarded(head) == null) {
            out.append(head.joinToString(",") { cell(it) }).append("\r\n")
            for (row in rows) out.append(row.joinToString(",") { cell(it) }).append("\r\n")
        } else {
            out.append(((guarded(head) ?: head.map { if (it.startsWith("'")) "'$it" else it }) + MARK_GUARDED).joinToString(",") { cell(it) }).append("\r\n")
            for ((i, row) in rows.withIndex()) out.append(((safe[i] ?: row) + (if (safe[i] != null) "yes" else "")).joinToString(",") { cell(it) }).append("\r\n")
        }
        return out.toString()
    }

    private fun columnOf(field: String): String = field.trim().let { if (it.lowercase() in TAKEN) "$it (field)" else it }

    private fun cell(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || s != s.trim()) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Everything in [entries], sealed with [passphrase] (which the caller wipes). */
    fun sealed(entries: List<EntryHistory>, passphrase: CharArray, now: Long, random: SecureRandom = SecureRandom(), cost: PassphraseWrap.Cost = PassphraseWrap.Cost.WRITTEN,
               /** Each entry also names its files, keys and all ([FileRef]): only for [withFiles], which puts the sealed files beside it. */
               files: Boolean = false): String {
        val list = JSONArray()
        for (h in entries) {
            // What the entry holds: its last version that isn't a delete (a deleted entry keeps its content).
            val c = h.versions.lastOrNull { !it.deleted } ?: h.current
            val older = h.versions.filter { !it.deleted && it !== c && it.password.isNotEmpty() && it.password != c.password }
                .fold(ArrayList<EntryVersion>()) { acc, v -> if (acc.lastOrNull()?.password != v.password) acc += v; acc }
            list.put(JSONObject()
                .put("uid", h.uid).put("deleted", h.deleted).put("kind", c.kind).put("title", c.title).put("user", c.user)
                .put("password", c.password).put("urls", JSONArray(c.urls)).put("notes", c.notes).put("totp", c.totp)
                .put("fields", JSONArray(c.fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) }))
                .put("fav", c.favourite).put("tags", JSONArray(c.tags)).put("archived", c.archived)
                .put("history", JSONArray(older.map { JSONObject().put("at", it.at).put("password", it.password) }))
                .also { o -> if (files) h.files.filter { it.usable }.takeIf { it.isNotEmpty() }?.let { fs -> o.put("files", JSONArray(fs.map { JSONObject(it.json.toString()) })) } }
                // a login's passkeys, private keys included: this sealed export is the one file of eusafe's that carries them
                .also { o -> h.passkeys.takeIf { it.isNotEmpty() }?.let { ps -> o.put("passkeys", JSONArray(ps.map { p -> JSONObject(p.json.toString()).also { it.remove("at"); it.remove("by") } })) } })
        }
        val plain = JSONObject().put("entries", list).toString().toByteArray(Charsets.UTF_8)
        return try {
            PassphraseWrap.seal(plain, passphrase, AAD, random, cost).put("kind", KIND).put("v", VERSION).put("created", now).toString(2) + "\n"
        } finally { plain.fill(0) }
    }

    /**
     * THE EXPORT WITH ITS FILES (2026-12-15): a ZIP, not compressed, of the sealed export ([ZIP_JSON], which then
     * names every entry's files with their keys) and each file's sealed bytes exactly as the vault holds them
     * (`files/<id>.eufile`, [Blob]). Nothing is sealed again: a file's key is inside the sealed export, so the
     * export's passphrase opens all of it and nothing else does. Written straight to [out] (never held whole).
     * [open] gives a file's sealed bytes, or null when this device does not hold them: those are returned, not
     * written, and the caller says so.
     */
    fun withFiles(entries: List<EntryHistory>, passphrase: CharArray, now: Long, out: java.io.OutputStream, open: (FileRef) -> java.io.InputStream?,
                  random: SecureRandom = SecureRandom(), cost: PassphraseWrap.Cost = PassphraseWrap.Cost.WRITTEN): List<FileRef> {
        val json = sealed(entries, passphrase, now, random, cost, files = true)
        val missing = ArrayList<FileRef>(); val done = HashSet<String>()
        val zip = java.util.zip.ZipOutputStream(out)
        zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
        zip.putNextEntry(java.util.zip.ZipEntry(ZIP_JSON).apply { time = now }); zip.write(json.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        for (h in entries) for (r in h.files) {
            if (!r.usable || !done.add(r.id)) continue
            val input = open(r)
            if (input == null) { missing += r; continue }
            input.use { zip.putNextEntry(java.util.zip.ZipEntry("files/" + r.blobName).apply { time = now }); it.copyTo(zip, 64 * 1024); zip.closeEntry() }
        }
        zip.finish(); zip.flush()
        return missing
    }

    /** True for a file [sealed] made (whatever its name). */
    fun isSealed(text: String): Boolean = text.trimStart().startsWith("{") &&
        runCatching { JSONObject(text).optString("kind") == KIND }.getOrDefault(false)

    /**
     * A sealed export as a batch to bring in; null for a wrong passphrase. A newer export's version is refused in
     * words, and so is one whose stretching this eusafe does not read (a name it does not know, a cost outside its
     * bounds, a version and a stretching that do not go together): before any work is done, and never as "wrong passphrase".
     */
    fun openSealed(text: String, passphrase: CharArray, files: Import.Files? = null): Import.Batch? {
        val o = JSONObject(text)
        require(o.optString("kind") == KIND) { "this isn't an eusafe export" }
        val v = o.opt("v")
        require(!(v is Number && v.toLong() > VERSION)) { "this export was made by a newer eusafe: update eusafe to bring it in" }
        require((v == 1 && PassphraseWrap.isPbkdf2(o)) || (v == 2 && PassphraseWrap.readable(o) && !PassphraseWrap.isPbkdf2(o))) {
            "this export does not say how it was sealed in a way this eusafe reads (it is damaged, or was made by a newer eusafe)"
        }
        val plain = PassphraseWrap.open(o, passphrase, AAD) ?: return null
        val root = try { JSONObject(String(plain, Charsets.UTF_8)) } finally { plain.fill(0) }
        val a = root.optJSONArray("entries") ?: JSONArray()
        val items = List(a.length()) { a.optJSONObject(it) }.filterNotNull().map { e ->
            val draft = EntryDraft(
                kind = e.optString("kind", EntryVersion.KIND_LOGIN), title = e.optString("title"), user = e.optString("user"),
                password = e.optString("password"),
                urls = e.optJSONArray("urls")?.let { u -> List(u.length()) { u.optString(it) } }.orEmpty(),
                notes = e.optString("notes"), totp = e.optString("totp"),
                fields = e.optJSONArray("fields")?.let { f ->
                    List(f.length()) { f.optJSONObject(it) }.filterNotNull().map { EntryVersion.Field(it.optString("name"), it.optString("value"), it.optBoolean("hidden", true)) }
                }.orEmpty(),
            )
            Import.Item(
                sourceKey = KEY_PREFIX + e.optString("uid"), draft = draft, deleted = e.optBoolean("deleted", false),
                history = e.optJSONArray("history")?.let { h -> List(h.length()) { h.optJSONObject(it) }.filterNotNull().map { it.optLong("at") to it.optString("password") } }.orEmpty(),
                category = Kinds.of(draft.kind)?.takeIf { Kinds.isTabled(it.id) }?.one ?: if (draft.kind == EntryVersion.KIND_NOTE) "Kept safe" else "Login",
                // An export from before favourites, tags and the archive says nothing of them: what is here stays.
                marks = if (!e.has("fav") && !e.has("tags") && !e.has("archived")) null else Marks(
                    e.optBoolean("fav", false), e.optJSONArray("tags")?.let { t -> List(t.length()) { t.optString(it) } }.orEmpty(), e.optBoolean("archived", false)),
                files = e.optJSONArray("files")?.let { f -> List(f.length()) { f.optJSONObject(it) } }.orEmpty().filterNotNull().map { FileRef(it) }.filter { it.usable }
                    .map { Import.Attached(it.name, it.size, "files/" + it.blobName, it) },
                passkeys = e.optJSONArray("passkeys")?.let { p -> List(minOf(p.length(), 64)) { p.optJSONObject(it) } }.orEmpty().filterNotNull()
                    .filter { Passkeys.isId(it.optString("id")) }.map { Passkey(it) }.filter { it.usable && it.privateKey() != null }.distinctBy { it.id },
            )
        }
        val named = items.sumOf { it.files.size }
        return Import.Batch("eusafe export", items,
            if (named > 0 && files == null) listOf("This export names $named attached file${if (named == 1) "" else "s"} and they are not beside it (it is the export's inner file alone). Bring in the whole export, the ZIP, to have them.") else emptyList(),
            files = files.takeIf { named > 0 })
    }
}
