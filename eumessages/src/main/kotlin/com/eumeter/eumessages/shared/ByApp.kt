package com.eumeter.eumessages

/**
 * The shared inbox's two views (Look.home, kept by these numbers): the list, the grid of people. Until 2026-12-21 a
 * third, "By app" (2), stood beside them; the apps are the home itself now (shared/Places.kt), and whoever kept 2 has
 * the list in the inbox.
 */
object HomeView {
    const val LIST = 0
    const val GRID = 1
    /** Kept by older versions only. */
    const val BY_APP = 2
    fun of(kept: Int): Int = if (kept in LIST..GRID) kept else LIST
}

/**
 * BY APP (Jim, 2026-12-18: "a messaging app manager rather than the version where its the full messaging app
 * replacement itself"; 2026-12-20 of the strip that stood for it: it "doesn't prioritize apps actually used or how to
 * use, its own list conflicts instead of being an alternative I requested"). The home's third view, in place of the
 * list: each app messages come from, the ones really used first, each saying what can be done with it here.
 *
 * One rule for the phone and the computer; plain, tested (ByAppTest).
 */
object ByApp {
    /** How far back "really used" looks. */
    const val DAYS = 30
    const val DAY = 86_400_000L

    // ── what was done with a conversation on a day (the table `used`) ───────
    /** It only received. */
    const val RECEIVED = 0
    /** Its app showed it read somewhere else (the phone's own WhatsApp, say). */
    const val ELSEWHERE = 1
    /** Opened or answered by the person. */
    const val OPENED = 2

    /** The table both stores keep: for a conversation and a day, the most that was done with it. Nothing else is in it. */
    const val TABLE = "CREATE TABLE IF NOT EXISTS used(conv INTEGER NOT NULL, day INTEGER NOT NULL, how INTEGER NOT NULL, PRIMARY KEY(conv, day))"
    /** [conv] was used [how] on [day]: two statements, because old phones' SQLite has no upsert. Arguments: conv, day, how; then how, conv, day, how. */
    const val NOTE_NEW = "INSERT OR IGNORE INTO used(conv, day, how) VALUES(?, ?, ?)"
    const val NOTE_MORE = "UPDATE used SET how=? WHERE conv=? AND day=? AND how<?"
    fun day(time: Long): Long = time / DAY

    /**
     * Rows (app, how, conversation-days) since a time: each conversation counts once a day, by the most that was done
     * with it, so one loud group is not more than a person written to every day. A message of the person's own is an
     * answer, wherever it was written. Arguments: the time, now, the time's day.
     */
    const val USE_SQL =
        "SELECT c.pkg, u.how, COUNT(*) FROM (" +
            "SELECT conv, day, MAX(how) AS how FROM (" +
            "SELECT conv, time/$DAY AS day, CASE WHEN out=1 THEN $OPENED ELSE $RECEIVED END AS how FROM msg WHERE time>=? AND time<=? " +
            "UNION ALL SELECT conv, day, how FROM used WHERE day>=?" +
            ") GROUP BY conv, day) u JOIN conv c ON c.id=u.conv GROUP BY c.pkg, u.how"

    /** Each app's newest line: (app, title, group, sender, text, time, out). [clause] = " AND …" over conv. (SQLite takes the bare columns from the row that has the MAX.) */
    fun lastSql(clause: String) = "SELECT pkg, title, grp, last_sender, last_text, MAX(last_time), last_out FROM conv WHERE last_time>0$clause GROUP BY pkg"
    data class Last(val pkg: String, val title: String, val group: Boolean, val sender: String, val text: String, val time: Long, val out: Boolean) {
        val who get() = who(title, group, sender, out)
    }

    /** One app's last [DAYS] days, in conversation-days. [lastTime] = its newest message. */
    data class Use(val pkg: String, val opened: Int = 0, val elsewhere: Int = 0, val received: Int = 0, val lastTime: Long = 0) {
        val any get() = opened + elsewhere + received > 0
        /** Answered or opened weighs most, then read elsewhere, then only received. */
        val weight get() = opened * 100L + elsewhere * 25L + received
    }

    fun uses(apps: List<Pair<String, Long>>, rows: List<Triple<String, Int, Int>>): List<Use> {
        val by = rows.groupBy { it.first }
        return apps.map { (pkg, last) ->
            fun n(how: Int) = by[pkg].orEmpty().filter { it.second == how }.sumOf { it.third }
            Use(pkg, n(OPENED), n(ELSEWHERE), n(RECEIVED), last)
        }
    }

    // ── the order ───────────────────────────────────────────────────────────

    /** What the person set by hand: apps pinned to the top, and the places apps were dragged to (a place among its own: pinned, or not). */
    data class Hand(val pinned: Set<String> = emptySet(), val placed: Map<String, Int> = emptyMap()) {
        fun write(): String = (pinned.map { "pin\t$it" } + placed.map { (p, i) -> "place\t$p\t$i" }).joinToString("\n")

        companion object {
            fun read(kept: String): Hand {
                val rows = kept.split('\n').map { it.split('\t') }
                return Hand(
                    rows.filter { it.size == 2 && it[0] == "pin" }.map { it[1] }.toSet(),
                    rows.filter { it.size == 3 && it[0] == "place" }.mapNotNull { r -> r[2].toIntOrNull()?.let { r[1] to it } }.toMap(),
                )
            }
        }
    }

    /** [shown] top to bottom (the pinned first), and [others]: nothing in [DAYS] days, folded under "Others". */
    data class Order(val shown: List<String>, val others: List<String>)

    /**
     * The order: pinned on top, then by real use; a place set by hand wins over both within its part; an app with
     * nothing in [DAYS] days folds away unless it is pinned or placed. Never A to Z: apps alike in use stand by their
     * newest message.
     */
    fun order(uses: List<Use>, hand: Hand = Hand()): Order {
        val byUse = uses.sortedWith(compareByDescending<Use> { it.weight }.thenByDescending { it.lastTime }).distinctBy { it.pkg }
        val (top, rest) = byUse.partition { it.pkg in hand.pinned }
        val (shown, others) = rest.partition { it.any || it.pkg in hand.placed }
        return Order(slot(top.map { it.pkg }, hand.placed) + slot(shown.map { it.pkg }, hand.placed), others.map { it.pkg })
    }

    /** The placed ones at their places, the rest around them in the order they came. */
    private fun slot(pkgs: List<String>, placed: Map<String, Int>): List<String> {
        val out = pkgs.filter { it !in placed }.toMutableList()
        for (p in pkgs.filter { it in placed }.sortedBy { placed[it] }) out.add(placed.getValue(p).coerceIn(0, out.size), p)
        return out
    }

    /** The app at [from] dragged to [to] in [shown]: it stays there from now on, the rest keeps going by use. Never across the pinned ones' edge. */
    fun moved(shown: List<String>, hand: Hand, from: Int, to: Int): Hand {
        val pkg = shown.getOrNull(from) ?: return hand
        val top = shown.count { it in hand.pinned }
        val at = if (pkg in hand.pinned) to.coerceIn(0, top - 1) else to.coerceIn(top, shown.size - 1)
        val now = shown.toMutableList().apply { removeAt(from); add(at, pkg) }
        return hand.copy(placed = places(now, hand.pinned, hand.placed.keys + pkg))
    }

    fun pinned(shown: List<String>, hand: Hand, pkg: String, on: Boolean): Hand {
        val pins = if (on) hand.pinned + pkg else hand.pinned - pkg
        val now = shown.filter { it in pins } + shown.filter { it !in pins }
        return Hand(pins, places(now, pins, hand.placed.keys - pkg))
    }

    private fun places(now: List<String>, pins: Set<String>, keep: Set<String>): Map<String, Int> {
        val (top, rest) = now.partition { it in pins }
        return (top.mapIndexed { i, p -> p to i } + rest.mapIndexed { i, p -> p to i }).filter { it.first in keep }.toMap()
    }

    /** [was] as it stood when the view opened, with what there is now: nothing moves; an app new since then comes last. */
    fun still(was: Order, now: List<String>): Order =
        Order(was.shown.filter { it in now } + now.filter { it !in was.shown && it !in was.others }, was.others.filter { it in now })

    // ── what can be done with an app here ───────────────────────────────────

    /** In plain words on the app's row ([label]), and the line that explains it ([about]). */
    enum class Reach(val label: String) {
        HERE("Here"), REPLY("Reply here"), READ("Read here");

        fun about(app: String): String = when (this) {
            HERE -> "eumessages has $app's conversations itself: read and write them here."
            REPLY -> "Read what $app shows in its notifications, and answer it here."
            READ -> "Read what $app shows in its notifications. Answer in $app itself."
        }
    }

    /** [own] = eumessages is this app's client here, or it is linked; [answers] = its notifications can be answered. */
    fun reach(own: Boolean, answers: Boolean): Reach = when { own -> Reach.HERE; answers -> Reach.REPLY; else -> Reach.READ }

    /** How eumessages is an app's own client here, where it is. */
    enum class Own { NO, TEXTS, SIGNAL, PAGE }

    /**
     * What is NOT here for an app, said on its own place where the person would look for it (Jim, 2026-12-20:
     * "nowhere to be found contrary to your claims"); null = nothing to say. The rest of the truth is in Settings ›
     * "What eumessages can and cannot see".
     */
    fun lacks(app: String, reach: Reach, own: Own = Own.NO): String? = when {
        own == Own.PAGE -> null
        own == Own.SIGNAL -> "Not here: writing to a Signal group, a group's name where Signal hasn't notified of it, sending pictures and files, voice messages and video. For those, open Signal."
        own == Own.TEXTS -> "Not here yet: sending a picture by text."
        reach == Reach.HERE -> null
        reach == Reach.REPLY -> "Not here: what you write in $app itself, reactions to other people's messages, whether yours was read, voice messages and video. A new chat starts in $app."
        else -> "Not here: answering, what you write in $app itself, reactions to other people's messages, voice messages and video."
    }

    const val LINK = "Link it to see everything here"
    /** Over All apps: how the strip is ordered, and how to keep an app in it. */
    const val ABOUT_ORDER = "The strip at the top has the apps used in the last $DAYS days, the most used first. Pin one to keep it first; hold a row to arrange them."

    /** An app's row. [who] wrote [line] last, at [time]; [unread] = its unread conversations. [linkable]: it could be linked, isn't, and the person has not said no. [opens]: the app can be opened from here. */
    data class Row(val pkg: String, val name: String, val reach: Reach, val who: String, val line: String, val time: Long, val unread: Int, val linkable: Boolean = false, val opens: Boolean = true)

    /** Who wrote last, as the row says it: the person in a chat of two, "Tom in Choir" in a group, "You" for one's own. */
    fun who(title: String, group: Boolean, sender: String, out: Boolean): String = when {
        out -> "You to $title"
        group && sender.isNotBlank() && sender != title -> "$sender in $title"
        else -> title
    }
}
