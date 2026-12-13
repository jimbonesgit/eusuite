package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * APP BLOCKING (docs/ROUTINES.md §8; Jim, 2026-11-21): a routine step that
 * keeps chosen apps closed for a while. eumeter decides WHAT and UNTIL WHEN;
 * euhome, which holds the access, does the keeping. This file is the plain
 * half both sides share — the block, its JSON, the "essentials are always
 * open" rule, the book euhome persists, the seam's words, and the raw rows
 * eumeter records — so phone apps and tests read it the same way.
 *
 * THE SEAM (eu-seam, euhome's family door; eumeter alone may ask):
 *
 *     block-start  arg = a [Block] as JSON     → {ok, ready, endAt, apps}
 *     block-stop   arg = the block's id        → {ok, why} — a FIRM block refuses ("firm"), and so does a
                                                 GENTLE one ("ask"): it is ended on euhome's own page, which
                                                 asks first and takes the pause ([seamStopRefusal])
 *     blocks       (no arg)                    → {ready, blocks: JSON array of the active ones}
 *     use          arg = "from..to"            → {rows} — finished blocks as UseRows ([BLOCK_STREAM])
 *
 * A firm block ends early only from euhome's own block screen, as an
 * emergency, and the row says so. Nothing eumeter can send ends it.
 */
object AppBlocks {
    const val OP_START = "block-start"
    const val OP_STOP = "block-stop"
    const val OP_STATE = "blocks"

    /** `block-stop` refused for a gentle block: ending it is asked on euhome's own page. */
    const val WHY_ASK = "ask"

    /**
     * ONE WAY TO END A GENTLE BLOCK (Jim, 2026-12-07, H4). eumeter's End
     * used to end a gentle block at once over the seam while every door of
     * euhome's asks first and takes the pause "Open anyway" takes. Now
     * nothing sent over the seam ends a running block: eumeter's End opens
     * euhome's page on that block's own ask, the notification's very End.
     * Why `block-stop` is refused for [b] at [now], or null when the book
     * should answer (a block it doesn't know, or one already over: nothing
     * is left to guard). A firm block answers "firm", exactly as before.
     */
    fun seamStopRefusal(b: Block?, now: Long): String? = when {
        b == null || b.finished || now >= b.endAt -> null
        b.firm -> "firm"
        else -> WHY_ASK
    }

    /** The longest block anyone can set: a day. Longer is a misreading, not a wish. */
    const val MAX_MS = 24 * 3_600_000L
    /** A start more than this far ahead of euhome's clock is refused. */
    const val AHEAD_MS = 5 * 60_000L
    /** Gentle: the pause before "Open anyway" can be pressed. */
    const val GENTLE_WAIT_S = 10
    /** Gentle: how long an app opened anyway stays open. */
    const val GENTLE_PASS_MIN = 5
    /**
     * Firm: the wait before an emergency end takes effect (Jim, 2026-11-21:
     * "emergency end with a wait"). A visible countdown on euhome's block
     * screen, cancellable; the book refuses an emergency end asked sooner.
     */
    const val EMERGENCY_WAIT_S = 60
    /** How long finished blocks are kept for eumeter to collect. */
    const val KEEP_MS = 30L * 24 * 3_600_000L

    /** What a block keeps closed. */
    enum class What(val key: String) {
        /** Everything but the essentials. */
        ESSENTIALS("essentials"),
        /** Only the apps chosen ("block these"). */
        BLOCK("block"),
        /** Everything but the apps chosen ("allow only these"). */
        ALLOW("allow");
        companion object { fun of(k: String?): What = entries.firstOrNull { it.key == k } ?: ESSENTIALS }
    }

    /** How a block's length is given. */
    enum class Length(val key: String) {
        /** For [minutes] from when the routine runs. */
        FOR("for"),
        /** Until a time of day (the next one after the start). */
        UNTIL("until");
        companion object { fun of(k: String?): Length = entries.firstOrNull { it.key == k } ?: FOR }
    }

    /**
     * ALWAYS OPEN, whatever a block says (never "can't be blocked by
     * mistake" — can't be blocked at all): the phone and emergency calls,
     * the family apps that ring alarms (eumeter, eutime) and euhome itself,
     * the system's own surfaces (the shade, the keyboard, the permission
     * screens), and the usual clock and phone apps by name. The device adds
     * its own at run time ([Block.blocks]'s `deviceEssentials`): the default
     * dialer and SMS app, every home screen, every keyboard, the clock app
     * that answers "set an alarm".
     */
    val ALWAYS_OPEN: Set<String> = setOf(
        // the family: eumeter and eutime ring the alarms; euhome is the block itself
        "com.eumeter.app", "com.eumeter.euclock", "com.eumeter.eulock",
        // the system's own surfaces
        "android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        // calls, emergency
        "com.android.phone", "com.android.server.telecom", "com.android.incallui", "com.android.dialer",
        "com.google.android.dialer", "com.samsung.android.dialer", "com.samsung.android.incallui",
        "com.android.emergency", "com.google.android.apps.safetyhub", "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver",
        // texts
        "com.android.mms", "com.google.android.apps.messaging", "com.samsung.android.messaging",
        // clocks and alarms
        "com.android.deskclock", "com.google.android.deskclock", "com.sec.android.app.clockpackage",
        // Android's Settings (Jim, 2026-11-21: "keep settings open"): open in every
        // mode, so a person can always reach euhome's switch and turn blocking off
        "com.android.settings", "com.google.android.settings.intelligence", "com.samsung.android.settings",
    )

    fun isEssential(pkg: String, deviceEssentials: Set<String> = emptySet()): Boolean =
        pkg in ALWAYS_OPEN || pkg in deviceEssentials

    /** One block, as eumeter asks for it and euhome keeps it. */
    data class Block(
        /** Derived by eumeter from the routine, the step and the firing: a re-delivery is the same block. */
        val id: String,
        val routineUid: String,
        val routineName: String,
        val what: What,
        val packages: Set<String> = emptySet(),
        val firm: Boolean = true,
        val startAt: Long,
        val endAt: Long,
        /** How many apps it keeps closed, as euhome counted when it began (0 = not counted yet). */
        val apps: Int = 0,
        /** Opens it stopped. */
        val attempts: Int = 0,
        /** Gentle: apps opened anyway. */
        val openedAnyway: Int = 0,
        /** When it ended, once it has; null while it runs. */
        val endedAt: Long? = null,
        /** [END_TIME], [END_STOPPED] (a gentle block ended), [END_EMERGENCY] (a firm one, from euhome's screen). */
        val endedHow: String? = null,
        val tzOffsetMin: Int? = null,
        val tzId: String? = null,
        /**
         * LET THROUGH (Jim, 2026-11-21): null = off — the block keeps apps
         * closed and nothing else. Set = while it runs, calls and messages
         * from these people and sets ([LetThrough] keys) come as usual and
         * everyone else's are held quietly until it ends. Empty = nobody.
         */
        val through: Set<String>? = null,
        /** Let through: messages and calls it held quietly. */
        val held: Int = 0,
        /** Firm: seconds an emergency end waits ([EMERGENCY_WAIT_S]). */
        val emergencyWaitS: Int = EMERGENCY_WAIT_S,
    ) {
        val finished: Boolean get() = endedAt != null
        fun live(now: Long): Boolean = endedAt == null && now >= startAt && now < endAt

        /** Does this block keep [pkg] closed at [now]? The essentials never. */
        fun blocks(pkg: String, now: Long, deviceEssentials: Set<String> = emptySet()): Boolean {
            if (!live(now) || pkg.isBlank() || isEssential(pkg, deviceEssentials)) return false
            return when (what) {
                What.ESSENTIALS -> true
                What.BLOCK -> pkg in packages
                What.ALLOW -> pkg !in packages
            }
        }
    }

    const val END_TIME = "time"
    const val END_STOPPED = "stopped"
    const val END_EMERGENCY = "emergency"

    // ── JSON ──────────────────────────────────────────────────────────────

    fun toJson(b: Block): JSONObject = JSONObject().apply {
        put("id", b.id); put("routine", b.routineUid); put("routineName", b.routineName)
        put("what", b.what.key)
        put("packages", JSONArray().also { a -> b.packages.sorted().forEach { a.put(it) } })
        put("firm", b.firm); put("startAt", b.startAt); put("endAt", b.endAt)
        put("apps", b.apps); put("attempts", b.attempts); put("openedAnyway", b.openedAnyway)
        b.endedAt?.let { put("endedAt", it) }; b.endedHow?.let { put("endedHow", it) }
        b.tzOffsetMin?.let { put("tzOffsetMin", it) }; b.tzId?.let { put("tzId", it) }
        b.through?.let { t -> put("through", JSONArray().also { a -> t.sorted().forEach { a.put(it) } }) }
        if (b.held > 0) put("held", b.held)
        if (b.emergencyWaitS != EMERGENCY_WAIT_S) put("emergencyWaitS", b.emergencyWaitS)
    }

    fun fromJson(o: JSONObject?): Block? = runCatching {
        o ?: return null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        Block(
            id = id,
            routineUid = o.optString("routine", ""),
            routineName = o.optString("routineName", ""),
            what = What.of(o.optString("what")),
            packages = o.optJSONArray("packages")?.let { a -> (0 until a.length()).map { a.optString(it, "") }.filter { it.isNotBlank() }.toSet() }.orEmpty(),
            firm = o.optBoolean("firm", true),
            startAt = o.getLong("startAt"),
            endAt = o.getLong("endAt"),
            apps = o.optInt("apps", 0),
            attempts = o.optInt("attempts", 0),
            openedAnyway = o.optInt("openedAnyway", 0),
            endedAt = if (o.has("endedAt") && !o.isNull("endedAt")) o.getLong("endedAt") else null,
            endedHow = o.optString("endedHow").takeIf { it.isNotBlank() },
            tzOffsetMin = if (o.has("tzOffsetMin") && !o.isNull("tzOffsetMin")) o.getInt("tzOffsetMin") else null,
            tzId = o.optString("tzId").takeIf { it.isNotBlank() },
            through = o.optJSONArray("through")?.let { a -> (0 until a.length()).map { a.optString(it, "") }.filter { it.isNotBlank() }.toSet() },
            held = o.optInt("held", 0),
            emergencyWaitS = o.optInt("emergencyWaitS", EMERGENCY_WAIT_S).coerceIn(0, 3600),
        )
    }.getOrNull()

    fun parse(text: String?): Block? = runCatching { fromJson(JSONObject(text ?: return null)) }.getOrNull()

    fun listJson(list: List<Block>): String = JSONArray().also { a -> list.forEach { a.put(toJson(it)) } }.toString()

    fun parseList(text: String?): List<Block> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { fromJson(a.optJSONObject(it)) }
    }.getOrDefault(emptyList())

    // ── When it ends ──────────────────────────────────────────────────────

    /**
     * The end of a block that starts at [startAt]: [minutes] later (FOR), or
     * the next [untilHhmm] after the start (UNTIL) — "until 18:30" at 19:00
     * is tomorrow's 18:30. Never longer than [MAX_MS]; null when the input
     * makes no block (no minutes, no readable time).
     */
    fun endAt(startAt: Long, length: Length, minutes: Int, untilHhmm: String, zone: ZoneId): Long? = when (length) {
        Length.FOR -> if (minutes <= 0) null else startAt + minOf(minutes.toLong() * 60_000L, MAX_MS)
        Length.UNTIL -> {
            val m = Regex("^\\s*(\\d{1,2}):(\\d{2})\\s*$").find(untilHhmm)
            val h = m?.groupValues?.get(1)?.toIntOrNull(); val mm = m?.groupValues?.get(2)?.toIntOrNull()
            if (h == null || mm == null || h !in 0..23 || mm !in 0..59) null
            else {
                val start = Instant.ofEpochMilli(startAt).atZone(zone)
                var at = ZonedDateTime.of(start.toLocalDate(), LocalTime.of(h, mm), zone)
                if (!at.isAfter(start)) at = ZonedDateTime.of(start.toLocalDate().plusDays(1), LocalTime.of(h, mm), zone)
                at.toInstant().toEpochMilli().coerceAtMost(startAt + MAX_MS)
            }
        }
    }

    // ── The book euhome keeps ─────────────────────────────────────────────

    /** What euhome made of a start or a stop. */
    data class Answer(val ok: Boolean, val why: String? = null, val block: Block? = null)

    /**
     * EUHOME'S BOOK: every block it was asked for, running or finished (a
     * month of finished ones, for eumeter to collect), and the few minutes'
     * passes a gentle block gave. Plain state with its rules; euhome saves
     * [toJson] after each change and reads it back on every start — a
     * restarted process, a reboot — and [reconcile] settles what ended
     * while nothing ran.
     */
    class Book {
        private val blocks = LinkedHashMap<String, Block>()
        /** Gentle passes: package → until when it may stay open. */
        private val passes = HashMap<String, Long>()

        fun all(): List<Block> = blocks.values.toList()
        fun active(now: Long): List<Block> = blocks.values.filter { it.live(now) }
        /** Running or yet to begin (a start a moment ahead). */
        fun pending(now: Long): List<Block> = blocks.values.filter { !it.finished && now < it.endAt }
        fun get(id: String): Block? = blocks[id]

        /**
         * Takes [b] as asked, at [now]. The same id twice is one block (a
         * re-delivered firing): the second is answered "ok" and changes
         * nothing. Refused: already over, longer than a day, too far ahead.
         */
        fun start(b: Block, now: Long, apps: Int = b.apps): Answer {
            blocks[b.id]?.let { return Answer(true, "already", it) }
            if (b.endAt <= now) return Answer(false, "over")
            if (b.endAt <= b.startAt || b.endAt - b.startAt > MAX_MS) return Answer(false, "length")
            if (b.startAt > now + AHEAD_MS) return Answer(false, "ahead")
            if (b.what == What.BLOCK && b.packages.isEmpty()) return Answer(false, "nothing")
            val kept = b.copy(apps = apps, attempts = 0, openedAnyway = 0, held = 0, endedAt = null, endedHow = null)
            blocks[b.id] = kept
            return Answer(true, null, kept)
        }

        /**
         * Ends block [id] before its time. A gentle one any time. A firm one
         * only as an emergency from euhome's own screen, and only once its
         * wait has run: [emergencyAskedAt] is when the countdown began, and
         * an end asked before [Block.emergencyWaitS] has passed is refused.
         */
        fun stop(id: String, now: Long, emergencyAskedAt: Long? = null): Answer {
            val b = blocks[id] ?: return Answer(false, "unknown")
            if (b.finished || now >= b.endAt) return Answer(true, "over", reconcileOne(b, now))
            if (b.firm && emergencyAskedAt == null) return Answer(false, "firm", b)
            if (b.firm && !EmergencyWait(emergencyAskedAt!!, b.emergencyWaitS).done(now)) return Answer(false, "wait", b)
            val done = b.copy(endedAt = maxOf(now, b.startAt), endedHow = if (b.firm) END_EMERGENCY else END_STOPPED)
            blocks[id] = done
            if (active(now).none { !it.firm }) passes.clear()
            return Answer(true, null, done)
        }

        private fun reconcileOne(b: Block, now: Long): Block {
            if (b.finished || now < b.endAt) return b
            val done = b.copy(endedAt = b.endAt, endedHow = END_TIME)
            blocks[b.id] = done
            return done
        }

        /**
         * Settles the book at [now]: every block whose time has passed is
         * finished at its own end time (not at [now] — a phone that was off
         * still kept its hours), finished ones older than [KEEP_MS] go, and
         * spent passes go. Returns the blocks that finished in this call.
         */
        fun reconcile(now: Long): List<Block> {
            val ended = blocks.values.filter { !it.finished && now >= it.endAt }.map { reconcileOne(it, now) }
            blocks.values.removeAll { it.finished && (it.endedAt ?: 0L) < now - KEEP_MS }
            passes.entries.removeAll { it.value <= now }
            return ended
        }

        /**
         * The block that keeps [pkg] closed at [now] — the one ending last
         * when several do — or null when it may open (essential, a gentle
         * pass, nothing live names it).
         */
        fun blockerOf(pkg: String, now: Long, deviceEssentials: Set<String> = emptySet()): Block? {
            val by = blocks.values.filter { it.blocks(pkg, now, deviceEssentials) }
            if (by.isEmpty()) return null
            // A pass opens a gentle block's apps; a firm block behind it still holds.
            val pass = (passes[pkg] ?: 0L) > now
            val holding = if (pass) by.filter { it.firm } else by
            return holding.maxByOrNull { it.endAt }
        }

        /** Let through: one message or call [id] held quietly. */
        fun heldOne(id: String) { blocks[id]?.let { blocks[id] = it.copy(held = it.held + 1) } }

        /**
         * The let-through blocks live at [now] — what quiets calls and
         * messages. Empty = nothing is held. Several: a person gets through
         * only if every one of them lets them ([LetThrough.admitsAll]), as an
         * app is closed if any block closes it.
         */
        fun quieting(now: Long): List<Block> = blocks.values.filter { it.live(now) && it.through != null }

        /** The soonest end still to come (euhome wakes then to settle and release). */
        fun nextEnd(now: Long): Long? = blocks.values.filter { !it.finished && it.endAt > now }.minOfOrNull { it.endAt }

        /** One open stopped by [id]. */
        fun attempt(id: String) { blocks[id]?.let { blocks[id] = it.copy(attempts = it.attempts + 1) } }

        /** Gentle: [pkg] opened anyway under [id], for [GENTLE_PASS_MIN] minutes. Refused by a firm block. */
        fun openAnyway(id: String, pkg: String, now: Long): Boolean {
            val b = blocks[id] ?: return false
            if (b.firm || !b.live(now)) return false
            passes[pkg] = now + GENTLE_PASS_MIN * 60_000L
            blocks[id] = b.copy(openedAnyway = b.openedAnyway + 1)
            return true
        }

        fun toJson(): String = JSONObject()
            .put("blocks", JSONArray().also { a -> blocks.values.forEach { a.put(AppBlocks.toJson(it)) } })
            .put("passes", JSONObject().also { o -> passes.forEach { (k, v) -> o.put(k, v) } })
            .toString()

        fun load(text: String?) {
            blocks.clear(); passes.clear()
            val o = runCatching { JSONObject(text ?: return) }.getOrNull() ?: return
            o.optJSONArray("blocks")?.let { a -> for (i in 0 until a.length()) fromJson(a.optJSONObject(i))?.let { blocks[it.id] = it } }
            o.optJSONObject("passes")?.let { p -> for (k in p.keys()) passes[k] = p.optLong(k) }
        }

        /** The finished blocks that began in [from, to], as rows for eumeter (oldest first). */
        fun rows(from: Long, to: Long): List<UseRows.Row> =
            blocks.values.filter { it.finished && it.startAt in from..to }.sortedBy { it.startAt }.map(::rowOf)
    }

    // ── The rows eumeter records ──────────────────────────────────────────

    /** block-use: one row per block, sealed into eumeter's record like every family stream. */
    val BLOCK_STREAM = UseRows.Stream("block-use", "blockUse", "euhome")

    /**
     * One block as a RAW ROW (feedback: data, not summaries): kind "firm" or
     * "gentle", start and actual end, value = opens it stopped; the subject
     * carries the rest as `key=value` pairs — the routine, what it kept
     * closed, how many apps, how it ended, how many were opened anyway.
     * Which apps it named never leaves euhome.
     */
    fun rowOf(b: Block): UseRows.Row = UseRows.Row(
        kind = if (b.firm) "firm" else "gentle",
        subject = subjectOf(b),
        start = b.startAt,
        end = b.endedAt ?: b.endAt,
        tzOffsetMin = b.tzOffsetMin,
        tzId = b.tzId,
        value = b.attempts.toLong(),
    )

    fun subjectOf(b: Block): String = listOf(
        "routine" to b.routineUid, "what" to b.what.key, "apps" to b.apps.toString(),
        "ended" to (b.endedHow ?: END_TIME), "opened" to b.openedAnyway.toString(),
    ).let { if (b.through != null) it + ("held" to b.held.toString()) else it }.joinToString(";") { (k, v) -> k + "=" + v.replace(";", "").replace("=", "") }

    /** A row's subject read back: "routine", "what", "apps", "ended", "opened", and "held" for a let-through block. */
    fun subjectFields(subject: String): Map<String, String> =
        subject.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()

    // ── The emergency end's wait ──────────────────────────────────────────

    /**
     * A firm block's emergency end, counting down: begun at [startedAt],
     * done after [waitS] seconds. Plain state, so euhome's screen and the
     * book read the same rule. Leaving the screen for something else or
     * "Keep the block" drops it (the screen going dark does not); nothing
     * is kept.
     */
    data class EmergencyWait(val startedAt: Long, val waitS: Int = EMERGENCY_WAIT_S) {
        /** Whole seconds still to wait, rounded up (0 = done). */
        fun remaining(now: Long): Int {
            val left = startedAt + waitS * 1000L - now
            return if (left <= 0) 0 else ((left + 999) / 1000).toInt()
        }
        fun done(now: Long): Boolean = now >= startedAt + waitS * 1000L
    }

    // ── Words ─────────────────────────────────────────────────────────────

    /** "Blocking 12 apps until 18:30" — the notification's line and the routine's. */
    fun line(b: Block, endHhmm: String): String = when (b.what) {
        What.ESSENTIALS -> "Blocking everything but the essentials until $endHhmm"
        What.ALLOW -> "Allowing only ${count(b.packages.size)} until $endHhmm"
        What.BLOCK -> "Blocking ${count(if (b.apps > 0) b.apps else b.packages.size)} until $endHhmm"
    }

    private fun count(n: Int) = if (n == 1) "1 app" else "$n apps"
}
