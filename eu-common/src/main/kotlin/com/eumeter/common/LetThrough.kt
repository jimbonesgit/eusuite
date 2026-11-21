package com.eumeter.common

/**
 * LET THROUGH DURING A BLOCK (docs/ROUTINES.md §8.6; Jim, 2026-11-21: "can
 * have phone calls or messages from certain contacts or things be exceptions
 * to blocks … including as groups, like if i have a friend group or family
 * group i can say these sets get through or only family group").
 *
 * A Block apps step may name people and sets whose calls and messages come
 * as usual while the block runs; everyone else's are held quietly (a call
 * does not ring, a message makes no sound and waits in the bell) until it
 * ends. The rules, free of Android so they are tested (LetThroughTest);
 * euhome — which alone may read contacts — applies them.
 *
 * KEYS, the only thing eumeter keeps of a choice (with a name to show):
 *  - `p:<lookup key>` one person (Android's stable contact lookup key);
 *  - `g:<title>`      a contact group / label ("Family", "Friends"), by its
 *                     title, so the same label in two accounts is one set;
 *  - [STARRED]        the phone's starred contacts;
 *  - [EUMESSAGES]     conversations set "always through" in eumessages.
 */
object LetThrough {
    /** The seam op on euhome's door: what can be chosen, and what euhome has to apply it. */
    const val OP_PEOPLE = "block-people"

    const val STARRED = "s:starred"
    const val EUMESSAGES = "x:eumessages"
    fun personKey(lookupKey: String) = "p:$lookupKey"
    fun groupKey(title: String) = "g:" + title.trim()

    /** A second call from the same number within this long rings, whatever the list says (Android's "repeat callers"). */
    const val REPEAT_MS = 15 * 60_000L

    /** One person in the phone's contacts, as euhome reads them. */
    data class Known(
        /** [personKey]. */
        val key: String,
        val name: String,
        /** Phone numbers, as written ([numberKey] compares them). */
        val numbers: Set<String> = emptySet(),
        /** The groups they are in, as [groupKey]s. */
        val groups: Set<String> = emptySet(),
        val starred: Boolean = false,
    )

    /** Does a choice of [keys] let [who] through? [alwaysThrough]: the message is from an eumessages "always through" conversation. */
    fun admits(keys: Set<String>, who: Known?, alwaysThrough: Boolean = false): Boolean {
        if (alwaysThrough && EUMESSAGES in keys) return true
        who ?: return false
        return who.key in keys || (who.starred && STARRED in keys) || who.groups.any { it in keys }
    }

    /** Several let-through blocks at once: through only if every one lets them (the strictest wins, as with apps). */
    fun admitsAll(choices: List<Set<String>>, who: Known?, alwaysThrough: Boolean = false): Boolean =
        choices.all { admits(it, who, alwaysThrough) }

    /**
     * A number as compared: its digits, the last nine (so "+49 170 1234567"
     * and "0170 1234567" are one number). Null for anything too short to
     * name a person (a service code, a hidden number).
     */
    fun numberKey(raw: String?): String? {
        val d = raw.orEmpty().filter { it.isDigit() }
        return if (d.length < 5) null else d.takeLast(9)
    }

    private val countSuffix = Regex("""\s*\(\d+ [^)]+\)$""")

    /** A name as compared: trimmed, without a "(3 messages)" count, case ignored. */
    fun nameKey(raw: String?): String? = raw?.trim()?.replace(countSuffix, "")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * The people euhome can match against, with quick lookups. Built from
     * the contacts every few minutes while a let-through block runs.
     */
    class Directory(val people: List<Known>) {
        private val byKey = people.associateBy { it.key }
        private val byNumber: Map<String, Known> = buildMap {
            for (p in people) for (n in p.numbers) numberKey(n)?.let { putIfAbsent(it, p) }
        }
        /** By name only where the name is one person's: two "Alex"es match neither. */
        private val byName: Map<String, Known> = people.groupBy { nameKey(it.name) }
            .filterKeys { it != null }.filterValues { it.size == 1 }.map { (k, v) -> k!! to v.first() }.toMap()

        fun byNumber(raw: String?): Known? = numberKey(raw)?.let { byNumber[it] }
        fun byName(raw: String?): Known? = nameKey(raw)?.let { byName[it] }
        fun byKey(key: String): Known? = byKey[key]

        /**
         * Who sent a message, from what its notification says: a contact
         * link or a phone number first ([uris]: `tel:…`, or a contacts
         * lookup link), then the sender's name ([names], most telling first).
         */
        fun sender(uris: List<String>, names: List<String?>): Known? {
            for (u in uris) {
                when {
                    u.startsWith("tel:") -> byNumber(u.removePrefix("tel:"))?.let { return it }
                    u.contains("/contacts/lookup/") -> u.substringAfter("/contacts/lookup/").substringBefore('/')
                        .takeIf { it.isNotBlank() }?.let { k -> byKey(personKey(decodeKey(k)))?.let { return it } }
                }
            }
            for (n in names) byName(n)?.let { return it }
            return null
        }

        /** The number of people a choice lets through (for a line such as "lets 7 people through"). */
        fun count(keys: Set<String>): Int = people.count { admits(keys, it) }
    }

    /** Lookup keys come percent-encoded inside a link. */
    private fun decodeKey(s: String): String = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    /**
     * REPEAT CALLERS: someone who calls again within [REPEAT_MS] may be in
     * trouble, so the second call rings whatever the list says — Android's
     * own rule for do-not-disturb, kept here.
     */
    class Repeats {
        private val last = HashMap<String, Long>()

        /** A call from [number] at [now]: true when it is a repeat (rings). Records it either way. */
        fun call(number: String?, now: Long): Boolean {
            val k = numberKey(number) ?: return false
            last.entries.removeAll { now - it.value > REPEAT_MS }
            val before = last[k]
            last[k] = now
            return before != null && now - before <= REPEAT_MS
        }
    }

    /** What euhome does with a call or a message while blocks run. */
    enum class Fate {
        /** No let-through block runs: as usual. */
        USUAL,
        /** From someone let through: rings / sounds as usual. */
        THROUGH,
        /** Held quietly until the block ends. */
        HELD,
    }

    /** One call's fate. [repeat]: [Repeats.call]'s answer. */
    fun callFate(choices: List<Set<String>>, who: Known?, repeat: Boolean): Fate = when {
        choices.isEmpty() -> Fate.USUAL
        repeat || admitsAll(choices, who) -> Fate.THROUGH
        else -> Fate.HELD
    }

    /** One message's fate. */
    fun messageFate(choices: List<Set<String>>, who: Known?, alwaysThrough: Boolean): Fate = when {
        choices.isEmpty() -> Fate.USUAL
        admitsAll(choices, who, alwaysThrough) -> Fate.THROUGH
        else -> Fate.HELD
    }

    // ── Held, then released ───────────────────────────────────────────────

    /**
     * WHAT A BLOCK HELD, until it ends. euhome keeps each held message in
     * the bell (its words stay there, on the phone, as every bell item) and
     * notes here only which block held it: app, a title to list, when.
     * When the block ends — on time, gentle End, emergency — [release]
     * hands back its messages once, for ONE notification ("5 messages came
     * during “Evening”", a tap opens the bell); they are never released
     * twice and never while another let-through block still holds them.
     * Written to euhome's own storage after every change ([toJson]/[load]),
     * so a dead process or a reboot loses nothing.
     */
    class Held {
        data class One(val blockId: String, val pkg: String, val title: String, val at: Long)

        private val list = ArrayList<One>()

        fun add(blockId: String, pkg: String, title: String, at: Long) {
            // the same message posted again (an update of one notification) is held once
            if (list.any { it.blockId == blockId && it.pkg == pkg && it.title == title && it.at == at }) return
            list += One(blockId, pkg, title.take(120), at)
        }

        fun all(): List<One> = list.toList()

        /**
         * The held messages of blocks no longer [live]: removed and handed
         * back (oldest first) for the one notification. A message held by a
         * block still running stays held.
         */
        fun release(live: Set<String>): List<One> {
            val out = list.filter { it.blockId !in live }.sortedBy { it.at }
            list.removeAll { it.blockId !in live }
            return out
        }

        fun toJson(): String = org.json.JSONArray().also { a ->
            list.forEach { a.put(org.json.JSONObject().put("block", it.blockId).put("pkg", it.pkg).put("title", it.title).put("at", it.at)) }
        }.toString()

        fun load(text: String?) {
            list.clear()
            runCatching {
                val a = org.json.JSONArray(text ?: return)
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                    val b = o.optString("block"); if (b.isNotBlank()) list += One(b, o.optString("pkg"), o.optString("title"), o.optLong("at"))
                }
            }
        }

        companion object {
            /** "1 message came during “Evening”" / "5 messages came while apps were blocked". */
            fun title(count: Int, routineName: String): String =
                (if (count == 1) "1 message came" else "$count messages came") +
                    (if (routineName.isNotBlank()) " during “$routineName”" else " while apps were blocked")
        }
    }

    // ── What eumeter is told it can choose ────────────────────────────────

    /** One set or person in eumeter's chooser: a key, a name, and for a set how many it holds. */
    data class Choosable(val key: String, val name: String, val count: Int = 0)

    /**
     * euhome's answer to [OP_PEOPLE]: names and keys only, never numbers.
     * [contacts]: may euhome read contacts? The other three: what it has
     * to apply a choice — calls (the call-screening role), quiet (do not
     * disturb access) and messages (notification access).
     */
    data class Offer(
        val contacts: Boolean,
        val calls: Boolean,
        val quiet: Boolean,
        val messages: Boolean,
        val sets: List<Choosable> = emptyList(),
        val people: List<Choosable> = emptyList(),
    ) {
        val ready: Boolean get() = contacts && calls && quiet && messages

        /** What is missing, in plain words, for the step's note; empty when ready. */
        fun missing(): List<String> = buildList {
            if (!contacts) add("contacts")
            if (!calls) add("call screening")
            if (!quiet) add("do not disturb")
            if (!messages) add("notification access")
        }

        fun toJson(): String = org.json.JSONObject()
            .put("contacts", contacts).put("calls", calls).put("quiet", quiet).put("messages", messages)
            .put("sets", arr(sets)).put("people", arr(people)).toString()

        companion object {
            private fun arr(l: List<Choosable>) = org.json.JSONArray().also { a ->
                l.forEach { a.put(org.json.JSONObject().put("key", it.key).put("name", it.name).put("count", it.count)) }
            }
            private fun list(a: org.json.JSONArray?): List<Choosable> = a?.let { x ->
                (0 until x.length()).mapNotNull { i ->
                    val o = x.optJSONObject(i) ?: return@mapNotNull null
                    val k = o.optString("key"); if (k.isBlank()) null else Choosable(k, o.optString("name", k), o.optInt("count", 0))
                }
            }.orEmpty()

            fun parse(text: String?): Offer? = runCatching {
                val o = org.json.JSONObject(text ?: return null)
                Offer(o.optBoolean("contacts"), o.optBoolean("calls"), o.optBoolean("quiet"), o.optBoolean("messages"),
                    list(o.optJSONArray("sets")), list(o.optJSONArray("people")))
            }.getOrNull()
        }
    }

    /** A choice in words: "Family and 2 people", "nobody". [names] maps keys to what to call them. */
    fun describe(keys: Collection<String>, names: Map<String, String>): String {
        if (keys.isEmpty()) return "nobody"
        val sets = keys.filter { !it.startsWith("p:") }.map { names[it] ?: label(it) }
        val people = keys.count { it.startsWith("p:") }
        val parts = sets + if (people == 0) emptyList() else listOf(if (people == 1) (keys.first { it.startsWith("p:") }.let { names[it] } ?: "1 person") else "$people people")
        return when (parts.size) {
            1 -> parts[0]
            else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        }
    }

    /** A set's name from its key alone. */
    fun label(key: String): String = when {
        key == STARRED -> "Starred contacts"
        key == EUMESSAGES -> "Always through in eumessages"
        key.startsWith("g:") -> key.removePrefix("g:")
        else -> key.substringAfter(':')
    }
}
