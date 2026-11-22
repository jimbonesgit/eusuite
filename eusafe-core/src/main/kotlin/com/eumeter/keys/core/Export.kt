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
 *    ([PassphraseWrap.seal]). Only eusafe reads it back ([openSealed]).
 *
 * Neither holds the 24 words or any key of the vault.
 */
object Export {
    const val KIND = "eulock-export"
    /** An exported entry's [Import.Item.sourceKey]: this, then the entry's own id. */
    const val KEY_PREFIX = "eulock:"
    private val AAD = "eulock-export v1".toByteArray(Charsets.UTF_8)

    /** The fixed columns, named as [Import.csv] (and most other managers) read them. */
    val COLUMNS = listOf("name", "url", "username", "password", "totp", "notes", "type")

    /** Column names [Import.csv] would read as something other than a plain extra field. */
    private val TAKEN = setOf("archived", "favorite", "favourite", "reprompt")

    /**
     * The current version of each entry as CSV (RFC 4180). Extra fields get a
     * column each, named by the field, after the fixed ones — a CSV column
     * can't say "hidden", so that mark is lost on the way back in (the sealed
     * export keeps it).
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
        out.append((COLUMNS + extra).joinToString(",") { cell(it) }).append("\r\n")
        for (e in entries) {
            val row = ArrayList<String>()
            row += e.title; row += e.urls.joinToString(" "); row += e.user; row += e.password; row += e.totp; row += e.notes
            row += if (e.kind == EntryVersion.KIND_NOTE) "note" else "login"
            val left = e.fields.groupBy { columnOf(it.name) }.mapValues { it.value.toMutableList() }
            for (name in extra) row += left[name]?.removeFirstOrNull()?.value.orEmpty()
            out.append(row.joinToString(",") { cell(it) }).append("\r\n")
        }
        return out.toString()
    }

    private fun columnOf(field: String): String = field.trim().let { if (it.lowercase() in TAKEN) "$it (field)" else it }

    private fun cell(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || s != s.trim()) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Everything in [entries], sealed with [passphrase] (which the caller wipes). */
    fun sealed(entries: List<EntryHistory>, passphrase: CharArray, now: Long, random: SecureRandom = SecureRandom(), rounds: Int = PassphraseWrap.ROUNDS): String {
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
                .put("history", JSONArray(older.map { JSONObject().put("at", it.at).put("password", it.password) })))
        }
        val plain = JSONObject().put("entries", list).toString().toByteArray(Charsets.UTF_8)
        return try {
            PassphraseWrap.seal(plain, passphrase, AAD, random, rounds).put("kind", KIND).put("v", 1).put("created", now).toString(2) + "\n"
        } finally { plain.fill(0) }
    }

    /** True for a file [sealed] made (whatever its name). */
    fun isSealed(text: String): Boolean = text.trimStart().startsWith("{") &&
        runCatching { JSONObject(text).optString("kind") == KIND }.getOrDefault(false)

    /** A sealed export as a batch to bring in; null for a wrong passphrase. A newer export's version is refused in words. */
    fun openSealed(text: String, passphrase: CharArray): Import.Batch? {
        val o = JSONObject(text)
        require(o.optString("kind") == KIND) { "this isn't an eusafe export" }
        require(o.optInt("v", 0) == 1) { "this export was made by a newer eusafe — update eusafe to bring it in" }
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
                sourceKey = KEY_PREFIX + e.optString("uid"), draft = draft, archived = e.optBoolean("deleted", false),
                history = e.optJSONArray("history")?.let { h -> List(h.length()) { h.optJSONObject(it) }.filterNotNull().map { it.optLong("at") to it.optString("password") } }.orEmpty(),
                category = if (draft.kind == EntryVersion.KIND_NOTE) "Kept safe" else "Login",
            )
        }
        return Import.Batch("eusafe export", items, emptyList())
    }
}
