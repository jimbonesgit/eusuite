package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * One VERSION of one vault entry — the plaintext inside a sealed line.
 *
 *   {"v":1, "uid":"…", "dev":"…", "seq":7, "at":1731700000000,
 *    "kind":"login"|"note"|"made"|"site", "deleted":false,
 *    "title":"…", "user":"…", "password":"…", "urls":["…"],
 *    "notes":"…", "totp":"otpauth://… or a base32 secret",
 *    "fields":[{"name":"…","value":"…","hidden":true}]}
 *
 * An entry is never edited in place: every save appends a new version, and
 * the newest (by at, then dev, then seq) is the entry. Keys this version of
 * eusafe doesn't know are kept in [json] and carried into the next version,
 * so an older eusafe never strips what a newer one wrote.
 */
class EntryVersion(val json: JSONObject, val source: String) {
    val uid: String = json.optString("uid")
    val dev: String = json.optString("dev")
    val seq: Long = json.optLong("seq", -1)
    val at: Long = json.optLong("at", 0)
    val deleted: Boolean = json.optBoolean("deleted", false)
    val kind: String = json.optString("kind", KIND_LOGIN)
    val title: String get() = json.optString("title")
    val user: String get() = json.optString("user")
    val password: String get() = json.optString("password")
    val notes: String get() = json.optString("notes")
    val totp: String get() = json.optString("totp")
    val urls: List<String> get() = json.optJSONArray("urls")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
    val fields: List<Field> get() = json.optJSONArray("fields")?.let { a ->
        List(a.length()) { i -> a.optJSONObject(i)?.let { Field(it.optString("name"), it.optString("value"), it.optBoolean("hidden", true)) } }
            .filterNotNull()
    }.orEmpty()

    /** Same uid, writer and sequence = the same version (seen through two files). */
    val identity: String get() = "$uid/$dev/$seq"

    val isValid: Boolean get() = uid.isNotBlank() && dev.isNotBlank() && seq >= 0 && at > 0

    data class Field(val name: String, val value: String, val hidden: Boolean)

    companion object {
        const val FORMAT = 1
        const val KIND_LOGIN = "login"
        const val KIND_NOTE = "note"
        /** A password eusafe made for a site, filled or copied, and not yet a login ([Made]). */
        const val KIND_MADE = "made"
        /** How passwords are made for one site, as the person last set it there ([SiteMemory]). Never a secret. */
        const val KIND_SITE = "site"

        /** Newest last: by time, then writer, then sequence — a total order every device agrees on. */
        val ORDER: Comparator<EntryVersion> = compareBy<EntryVersion>({ it.at }, { it.dev }, { it.seq })
    }
}

/** What a person edits; turned into the next version by [Edits.next]. */
data class EntryDraft(
    val kind: String = EntryVersion.KIND_LOGIN,
    val title: String = "",
    val user: String = "",
    val password: String = "",
    val urls: List<String> = emptyList(),
    val notes: String = "",
    val totp: String = "",
    val fields: List<EntryVersion.Field> = emptyList(),
) {
    /** As it will be stored: blank addresses and empty extra fields dropped, the code key trimmed. */
    fun normalized() = copy(
        urls = urls.map { it.trim() }.filter { it.isNotEmpty() },
        totp = totp.trim(),
        fields = fields.filter { it.name.isNotBlank() || it.value.isNotBlank() },
    )

    companion object {
        fun of(v: EntryVersion) = EntryDraft(v.kind, v.title, v.user, v.password, v.urls, v.notes, v.totp, v.fields)
    }
}

object Edits {
    /**
     * The next version of an entry. Starts from the previous version's JSON so
     * unknown keys survive; [at] is never earlier than the version it replaces
     * (+1 ms), so an edit always wins over what its editor saw, even when this
     * device's clock is behind the one that wrote it.
     */
    fun next(
        previous: EntryVersion?,
        uid: String,
        deviceId: String,
        seq: Long,
        now: Long,
        draft: EntryDraft?,
        deleted: Boolean,
    ): JSONObject {
        val o = previous?.json?.let { JSONObject(it.toString()) } ?: JSONObject()
        o.put("v", EntryVersion.FORMAT)
        o.put("uid", uid)
        o.put("dev", deviceId)
        o.put("seq", seq)
        o.put("at", maxOf(now, (previous?.at ?: 0L) + 1))
        o.put("deleted", deleted)
        if (draft != null) {
            val draft = draft.normalized()
            o.put("kind", draft.kind)
            o.put("title", draft.title)
            o.put("user", draft.user)
            o.put("password", draft.password)
            o.put("urls", JSONArray(draft.urls))
            o.put("notes", draft.notes)
            o.put("totp", draft.totp)
            o.put("fields", JSONArray(draft.fields.map {
                JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden)
            }))
        }
        return o
    }
}
