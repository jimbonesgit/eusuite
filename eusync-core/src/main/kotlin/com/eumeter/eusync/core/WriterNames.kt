package com.eumeter.eusync.core

import org.json.JSONObject

/**
 * WHO WROTE THIS — writer ids turned back into names.
 *
 * Every synced row and every journal file is stamped with a writerId: an
 * install id like "3f9c2a…", which is exactly the right thing to store and
 * exactly the wrong thing to show. eumeter already records the mapping —
 * each record's `writers` array carries a device name, and usually a user
 * name too — but eusync was showing the raw ids, or worse, nothing at all.
 *
 * That is a real loss: "yours / theirs" and bare filenames tell you nothing,
 * while "the phone, this morning" tells you everything you need to decide.
 * The names exist precisely so they can be used.
 *
 * Pure Kotlin, so both the phone and the desktop resolve names identically.
 */
object WriterNames {

    /** One writer, as the record describes it. */
    data class Writer(
        val writerId: String,
        /** The device's name ("Pixel 8", "the desk laptop"). */
        val device: String?,
        /** The person's name, when the record carries one. */
        val user: String?,
    ) {
        /**
         * How to refer to this writer in one phrase.
         *
         * Both names when they say different things, because in a shared
         * room "who" and "which machine" are separate facts and either
         * alone can be ambiguous. One name when they agree or only one
         * exists. Never the raw id.
         */
        val display: String?
            get() = when {
                user != null && device != null && user != device -> "$user · $device"
                user != null -> user
                else -> device
            }
    }

    /**
     * Parses the `writers` array of a record (data.json) into a lookup.
     *
     * Forgiving: a record with no writers array, or rows missing names,
     * simply yields fewer entries — never an error. Several records may be
     * merged by calling this for each and combining, newest name winning
     * (the array carries `updatedAt` for exactly that reason).
     */
    fun parse(recordJson: String?): Map<String, Writer> {
        if (recordJson.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(recordJson) }.getOrNull() ?: return emptyMap()
        val arr = root.optJSONArray("writers") ?: return emptyMap()
        val out = LinkedHashMap<String, Writer>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val id = row.optString("writerId").takeIf { it.isNotBlank() }
                ?: row.optString("uid").takeIf { it.isNotBlank() }
                ?: continue
            out[id] = Writer(
                writerId = id,
                device = row.optString("name").takeIf { it.isNotBlank() },
                user = row.optString("userName").takeIf { it.isNotBlank() },
            )
        }
        return out
    }

    /**
     * The name to show for [writerId], given what [known] holds.
     *
     * [selfId] is this device's own writer id, so its rows read as "this
     * device" rather than repeating the user's own name back at them.
     *
     * Falls back to a SHORTENED id rather than nothing: an unknown writer
     * is still a distinguishable one, and "device 3f9c2a" at least lets a
     * person tell two strangers apart. Showing the full 32-character id, or
     * showing "unknown" for every one of them, both destroy that.
     */
    fun display(known: Map<String, Writer>, writerId: String?, selfId: String? = null): String {
        if (writerId.isNullOrBlank()) return "an unknown device"
        if (selfId != null && writerId == selfId) return "this device"
        known[writerId]?.display?.let { return it }
        return "device ${writerId.take(6)}"
    }

    /**
     * A device that has written to this record, as the folder itself shows.
     *
     * Everything here is read from the mirror — no registry to keep in step
     * and nothing to go stale. A device that has ever written has a journal
     * file named after it, and the records carry the names. That means the
     * roster is honest even for a device that has since been lost, wiped,
     * or replaced: it is a record of who HAS written, which is the question
     * "what is connected to my eumeter" actually asks.
     */
    data class Device(
        val writerId: String,
        val device: String?,
        val user: String?,
        /** When this device last wrote — from its journal's own timestamp.
         *  0 when unknown (no journal, or metadata unavailable). */
        val lastWriteMs: Long = 0L,
        /** How much this device has written, in bytes of journal. Rough, but
         *  it separates a device that syncs daily from one that wrote once. */
        val journalBytes: Long = 0L,
        /** True for the device asking. */
        val isSelf: Boolean = false,
    ) {
        /** The name to show — never a raw id. */
        val label: String
            get() = when {
                user != null && device != null && user != device -> "$user · $device"
                user != null -> user
                device != null -> device
                else -> "device ${writerId.take(6)}"
            }

        /** True when nothing but the id is known — the record has never
         *  carried a name for it. Worth saying plainly rather than dressing
         *  up an id as a name. */
        val unnamed: Boolean get() = device == null && user == null
    }

    /**
     * Every device that has written to [tree], newest first.
     *
     * Sources, both straight from the folder:
     *  - `journal/<writerId>.jsonl` — one per device that has ever written,
     *    which is the definitive list;
     *  - every `data.json` — carries the names.
     *
     * A device with a name but no journal still appears (it may have been
     * named before it wrote); a journal with no name appears under its
     * shortened id, because an unidentified device is still one you should
     * be able to see.
     */
    fun devicesIn(tree: LocalTree, selfWriterId: String? = null): List<Device> {
        val files = tree.files()
        fun textOf(path: String) = tree.read(path)?.let { String(it) }

        val known = files
            .filter { it == "data.json" || it.endsWith("/data.json") }
            .fold(emptyMap<String, Writer>()) { acc, path -> acc + parse(textOf(path)) }

        // Journals: the definitive "has written" list. Conflict copies are
        // the same device, so they fold into one entry.
        val journals = mutableMapOf<String, Pair<Long, Long>>() // id -> (lastMs, bytes)
        for (path in files) {
            if (!path.contains("journal/") || !path.endsWith(".jsonl")) continue
            if (path.contains("/archive/")) continue
            val id = writerOfJournal(path) ?: continue
            val stat = tree.stat(path)
            val size = stat?.substringBefore(':')?.toLongOrNull() ?: 0L
            val mtime = stat?.substringAfter(':')?.toLongOrNull() ?: 0L
            val cur = journals[id]
            journals[id] = maxOf(cur?.first ?: 0L, mtime) to ((cur?.second ?: 0L) + size)
        }

        return (known.keys + journals.keys).map { id ->
            val w = known[id]
            val j = journals[id]
            Device(
                writerId = id,
                device = w?.device,
                user = w?.user,
                lastWriteMs = j?.first ?: 0L,
                journalBytes = j?.second ?: 0L,
                isSelf = selfWriterId != null && id == selfWriterId,
            )
        }.sortedWith(
            compareByDescending<Device> { it.isSelf }.thenByDescending { it.lastWriteMs },
        )
    }

    /**
     * The writer id a journal file belongs to: `journal/<writerId>.jsonl`.
     * Null when [path] is not a journal.
     */
    fun writerOfJournal(path: String): String? {
        if (!path.contains("journal/")) return null
        val name = path.substringAfterLast('/')
        if (!name.endsWith(".jsonl")) return null
        return name.removeSuffix(".jsonl")
            // A conflict copy keeps the writer id, with the marker appended.
            .substringBefore(".conflict-")
            .substringBefore(".sync-conflict-")
            .takeIf { it.isNotBlank() }
    }
}
