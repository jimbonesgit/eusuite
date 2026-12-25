package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * One VERSION of one vault entry — the plaintext inside a sealed line.
 *
 *   {"v":1, "uid":"…", "dev":"…", "seq":7, "at":1731700000000,
 *    "kind":"login"|"note"|"made"|"site"|"wifi"|"card"|… ([Kinds]), "deleted":false,
 *    "title":"…", "user":"…", "password":"…", "urls":["…"],
 *    "notes":"…", "totp":"otpauth://… or a base32 secret",
 *    "fields":[{"name":"…","value":"…","hidden":true}],
 *    "fav":true, "tags":["…"], "archived":true,        (2026-12-14; all three optional)
 *    "created":1600000000000,                           (2026-12-15, optional: when it was made where it came from)
 *    "imp":{"id":"…","from":"1Password","at":…,"dev":"…","seq":7}, (2026-12-15, optional: this version was written by that import)
 *    "files":[{"id":"…","name":"…","size":…,"type":"…","sha256":"…","key":"…","added":…,"at":…,"by":"…"}],
 *    "nofiles":[{"id":"…","at":…,"by":"…"}], "erased":[{"id":"…","at":…}],   (2026-12-15, optional: [FileSet])
 *    "passkeys":[{"id":"…","rp":"…","rpName":"…","uh":"…","user":"…","name":"…","alg":-7,"key":"…","created":…,"used":…,"disc":true,"at":…,"by":"…"}],
 *    "nopasskeys":[{"id":"…","at":…,"by":"…"}]}                            (2026-12-15, optional, a login's: [PasskeySet])
 *
 * A KIND IS A NAMED SET OF FIELDS OVER THIS SAME LINE ([Kinds]): what a Wi-Fi
 * network or a payment card holds beyond the fixed slots sits in "fields"
 * under the field's own name, so an eusafe that has never heard of the kind
 * still shows, edits and keeps every value.
 *
 * An entry is never edited in place: every save appends a new version, and
 * the newest (by at, then dev, then seq) is the entry. Keys this version of
 * eusafe doesn't know are kept in [json] and carried into the next version,
 * so an older eusafe never strips what a newer one wrote.
 */
class EntryVersion(
    val json: JSONObject,
    val source: String,
    /** The sealed line this was read from ("" for one not read from a file): the last word in [ORDER]. */
    val line: String = "",
) {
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

    /** Kept at the top of home ([Marks]). */
    val favourite: Boolean get() = json.optBoolean("fav", false)
    /** Out of the lists and out of filling, restorable; not the same as [deleted]. */
    val archived: Boolean get() = json.optBoolean("archived", false)
    val tags: List<String> get() = json.optJSONArray("tags")?.let { a -> List(a.length()) { a.optString(it).trim() } }.orEmpty().filter { it.isNotEmpty() }.distinct()
    val marks: Marks get() = Marks(favourite, tags, archived)
    /** When the entry was made where it came from (another manager's file says so); 0: not said. */
    val created: Long get() = json.optLong("created", 0)
    /**
     * The import that wrote THIS version ([VaultSession.importItems]), or the undoing of one ("undo":true); null
     * for every other version. The mark names the version's own writer and number, so a copy of it that an eusafe from
     * before 2026-12-15 carried into a later version (it carries every key it does not know) marks nothing.
     */
    val imp: JSONObject? get() = json.optJSONObject("imp")?.takeIf { it.optLong("seq", -1) == seq && it.optString("dev") == dev && it.optString("id").isNotEmpty() }
    /**
     * The files this version's writer saw on the entry, each with the statement that put it there ([FileRef.at],
     * [FileRef.by]). What the ENTRY has is every version's word together: [EntryHistory.files].
     */
    val filesStated: List<FileRef> get() = json.optJSONArray("files")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        .filter { FileRef.isId(it.optString("id")) }.map { FileRef(it) }
    /**
     * The passkeys this version's writer stated on the entry ([Passkey.at], [Passkey.by]). What the ENTRY has is
     * every version's word together: [EntryHistory.passkeys].
     */
    val passkeysStated: List<Passkey> get() = json.optJSONArray("passkeys")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        .filter { Passkeys.isId(it.optString("id")) }.map { Passkey(it) }
    /** The value of the extra field named [name] (the first, if a name repeats); "" when there is none. */
    fun field(name: String): String = fields.firstOrNull { it.name == name }?.value.orEmpty()

    /** Same uid, writer and sequence = the same version (seen through two files). */
    val identity: String get() = "$uid/$dev/$seq"

    val isValid: Boolean get() = uid.isNotBlank() && dev.isNotBlank() && seq >= 0 && at > 0

    data class Field(val name: String, val value: String, val hidden: Boolean) {
        /** Never the value: what is printed of a field (an error's words, a failed test) must not be a secret. */
        override fun toString(): String = "Field($name)"
    }

    companion object {
        const val FORMAT = 1
        const val KIND_LOGIN = "login"
        const val KIND_NOTE = "note"
        /** A password eusafe made for a site, filled or copied, and not yet a login ([Made]). */
        const val KIND_MADE = "made"
        /** How passwords are made for one site, as the person last set it there ([SiteMemory]). Never a secret. */
        const val KIND_SITE = "site"

        /**
         * Newest last: by time, then writer, then sequence — a total order every device agrees on. Two versions
         * that agree in all three (one writer numbered two different versions alike, [VaultReader]) are told apart
         * by their sealed lines, which every device holds letter for letter.
         */
        val ORDER: Comparator<EntryVersion> = compareBy<EntryVersion>({ it.at }, { it.dev }, { it.seq }, { it.line })
    }
}

/**
 * How an entry is organised, beside what it holds: a favourite, its tags,
 * archived or not. Stored in the entry's line as keys of their own ("fav",
 * "tags", "archived"), which an eusafe from before them carries into every
 * version it writes, as it does any key it does not know.
 */
data class Marks(val favourite: Boolean = false, val tags: List<String> = emptyList(), val archived: Boolean = false) {
    fun normalized() = copy(tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct())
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
    /** Never what it holds: what is printed of a draft (an error's words, a failed test) must not be a secret. */
    override fun toString(): String = "EntryDraft($kind, ${fields.size} extra field${if (fields.size == 1) "" else "s"})"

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
        /** Null: as the version before had them. */
        marks: Marks? = null,
        /** The older version being put back, if this is that: its extra fields give their unknown keys first. */
        restoring: EntryVersion? = null,
        /**
         * The entry's files as they are and as they are to be ([FileEdit]); null: this version says of them what
         * the one before said (which changes nothing: [FileSet]).
         */
        files: FileEdit? = null,
        /**
         * The entry's passkeys as they are and as they are to be ([PasskeyEdit]); null: this version carries what
         * the one before stated (which changes nothing: [PasskeySet]).
         */
        passkeys: PasskeyEdit? = null,
    ): JSONObject {
        val o = previous?.json?.let { JSONObject(it.toString()) } ?: JSONObject()
        // (which import wrote a version is said of that version alone: the next one is somebody's edit)
        o.remove("imp")
        // (so is where an entry went when it was shared, VaultSession.moveToShare: said by the line that ended it there, and no other)
        o.remove("moved"); o.remove("to")
        // (an entry a later eusafe wrote keeps its number: what is carried unread is still that eusafe's)
        o.put("v", maxOf(EntryVersion.FORMAT, o.optInt("v", 0)))
        o.put("uid", uid)
        o.put("dev", deviceId)
        o.put("seq", seq)
        // (a time at the very end of the range has no "+1": it stays there rather than wrapping round to the past)
        o.put("at", maxOf(now, (previous?.at ?: 0L).let { if (it == Long.MAX_VALUE) it else it + 1 }))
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
            // An extra field starts from the field of that name the version before had (the one in the same
            // place first), so a key inside it that this eusafe does not know is carried like any other.
            val before = listOfNotNull(restoring, previous).flatMap { v -> v.json.optJSONArray("fields")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty() }
            val unused = before.toMutableList()
            o.put("fields", JSONArray(draft.fields.mapIndexed { i, f ->
                val old = (before.getOrNull(i)?.takeIf { it.optString("name") == f.name && it in unused } ?: unused.firstOrNull { it.optString("name") == f.name })
                    ?.also { unused.remove(it) }
                (old?.let { JSONObject(it.toString()) } ?: JSONObject()).put("name", f.name).put("value", f.value).put("hidden", f.hidden)
            }))
        }
        // What a version says of files is its own: the takings-off and erasures of the version before are that
        // version's statements, not this one's (repeating them would change nothing; it would only grow the line).
        o.remove("nofiles"); o.remove("erased")
        if (files != null) {
            val at = o.getLong("at")
            val have = files.have.associateBy { it.id }
            val erase = files.erase.filter { FileRef.isId(it) }.toSet()
            val want = files.want.filter { it.id !in erase }.distinctBy { it.id }
            // (what "files" holds that is no file as this eusafe knows one is carried as it stands)
            val strange = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.opt(it) } }.orEmpty().filter { !(it is JSONObject && FileRef.isId(it.optString("id"))) }
            val list = want.map { w -> have[w.id]?.let { JSONObject(it.json.toString()) } ?: JSONObject(w.json.toString()).put("at", at).put("by", deviceId).also { if (!it.has("added")) it.put("added", at) } }
            if (list.isEmpty() && strange.isEmpty()) o.remove("files") else o.put("files", JSONArray(list + strange))
            val off = files.have.filter { h -> want.none { it.id == h.id } }
            if (off.isNotEmpty()) o.put("nofiles", JSONArray(off.map { JSONObject().put("id", it.id).put("at", at).put("by", deviceId) }))
            if (erase.isNotEmpty()) o.put("erased", JSONArray(erase.sorted().map { JSONObject().put("id", it).put("at", at) }))
        }
        // A taking-off is the statement of the version that made it, as with files; a passkey stated before is
        // carried as it stood (its own "at" and "by" say when it was stated, whichever version carries it).
        o.remove("nopasskeys")
        if (passkeys != null) {
            val at = o.getLong("at")
            val have = passkeys.have.associateBy { it.id }
            val want = passkeys.want.distinctBy { it.id }
            // (what "passkeys" holds that is no passkey as this eusafe knows one is carried as it stands)
            val strange = o.optJSONArray("passkeys")?.let { a -> (0 until a.length()).map { a.opt(it) } }.orEmpty().filter { !(it is JSONObject && Passkeys.isId(it.optString("id"))) }
            val list = want.map { w ->
                val h = have[w.id]
                // as it stood: carried with its statement; new or changed (last used, an app allowed): stated now
                if (h != null && VaultReader.canon(h.json) == VaultReader.canon(w.json)) JSONObject(h.json.toString())
                else JSONObject(w.json.toString()).put("at", at).put("by", deviceId)
            }
            if (list.isEmpty() && strange.isEmpty()) o.remove("passkeys") else o.put("passkeys", JSONArray(list + strange))
            val off = passkeys.have.filter { h -> want.none { it.id == h.id } }
            if (off.isNotEmpty()) o.put("nopasskeys", JSONArray(off.map { JSONObject().put("id", it.id).put("at", at).put("by", deviceId) }))
        }
        if (marks != null) {
            val m = marks.normalized()
            o.put("fav", m.favourite)
            o.put("tags", JSONArray(m.tags))
            o.put("archived", m.archived)
        }
        return o
    }
}
