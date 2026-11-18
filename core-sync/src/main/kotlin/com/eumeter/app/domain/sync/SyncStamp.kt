package com.eumeter.app.domain.sync

import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Row identity and versioning stamps for the sync engine
 * (docs/SYNC_ENGINE_SPEC.md §3–§4). Pure Kotlin — same portability constraint
 * as [MergeCore]: no Android imports, ever.
 *
 * Wiring: EumeterApplication seeds [writerId] (the install id) and calls
 * [observe] with the database's max(updatedAt) at startup; ingestion (stage 2)
 * calls [observe] for every foreign stamp it applies.
 */
object SyncStamp {

    private val rng = SecureRandom()

    /**
     * New row identity: 32 lowercase hex chars, 128 random bits. Matches the
     * migration backfill's `lower(hex(randomblob(16)))`. Opaque — no ordering
     * or timestamp semantics.
     */
    fun newUid(): String {
        val b = ByteArray(16)
        rng.nextBytes(b)
        return buildString(32) { b.forEach { append("%02x".format(it)) } }
    }

    /**
     * This install's writer id. Seeded once at app start from
     * SettingsDataStore.getOrCreateInstallId(); the empty string means
     * "stamped before seeding" and is treated like a legacy row (§3's
     * identity-key fallback), so a first-instant capture is never wrong,
     * merely anonymous.
     */
    @Volatile
    var writerId: String = ""

    private val lastStamp = AtomicLong(0L)

    /**
     * HLC-lite clock (§4): wall-clock ms, but never ≤ any stamp this device
     * has produced or observed — a clock that jumps backwards cannot make a
     * newer edit lose LWW to an older one. Within-process monotonicity is
     * strict; across restarts it is restored by the startup [observe] seed
     * (max(updatedAt) over the database).
     */
    fun now(): Long = lastStamp.updateAndGet { prev ->
        maxOf(System.currentTimeMillis(), prev + 1)
    }

    // ── Derived rows: resets ────────────────────────────────────────────

    /** Marks a uid as a DERIVED reset identity rather than a random one. */
    private const val RESET_PREFIX = "r0"

    /**
     * The identity of a period reset — DERIVED, not random.
     *
     * A reset is not something a user did; it is a fact every device works
     * out for itself from settings they all share. Each device therefore
     * writes its own reset row at the boundary, independently and with no
     * coordination. If those rows carried random uids they would be
     * different rows, and one boundary would become N rows across N devices
     * — growing every sync, and worse in a shared room where several
     * people's devices all reset the same metric.
     *
     * Deriving the uid from the only two things that define the reset —
     * WHICH metric and WHICH boundary — makes the convergence automatic:
     * two devices computing the same boundary produce the same uid, so the
     * merge engine sees one row that happens to have arrived twice, and
     * ordinary last-writer-wins settles the rest. No special-casing in the
     * merge, no dedupe pass, no coordination.
     *
     * [metricUid] is the metric's PORTABLE identity (never the local row
     * id, which differs per device) and [boundaryMs] the exact instant the
     * period turned over.
     */
    /**
     * [boundaryMs] is the exact instant the period turned over, as this
     * device computed it. Identity is derived from the PERIOD LABEL rather
     * than that raw instant — see [periodLabel].
     */
    /**
     * The identity of a period reset — DERIVED, not random.
     *
     * [boundaryMs] is the instant the period turned over and [tzOffsetMin]
     * the UTC offset of the device that computed it (minutes east, the same
     * value every entry already records). Identity comes from the LOCAL
     * CALENDAR DATE those two describe — see [periodLabel].
     */
    fun resetUid(metricUid: String, boundaryMs: Long, tzOffsetMin: Int): String =
        resetUidFor(metricUid, periodLabel(boundaryMs, tzOffsetMin))

    /**
     * The label two devices must agree on for a reset to be "the same one".
     *
     * THE INSTANT CANNOT BE THAT LABEL, and this is not a matter of picking
     * a better rounding. Local zones span UTC-12 to UTC+14 — a spread of 26
     * hours — while a daily period is 24. So the instants are genuinely
     * overlapping: a device in UTC+14 crossing into one day and a device in
     * UTC-12 crossing into the NEXT day can do so at instants only hours
     * apart, and in some pairings the far-east device's later day begins
     * before the far-west device's earlier one. No function of the instant
     * alone can both unite every zone on one day and keep consecutive days
     * apart, because those two demands contradict each other. (A half-day
     * shifted UTC day, which this used to use, quietly fails for any pair
     * of zones more than ~12 hours apart — Hawaii and Auckland, say.)
     *
     * What every device DOES agree on is which DATE the person was living
     * when the period turned over. "Monday's reset" is Monday's reset in
     * Berlin and in Auckland; the two happen at different instants, hours
     * apart, and they are still the same reset — that is what the setting
     * means to the person who chose it. Taking the boundary back into the
     * local wall clock that produced it and labelling it by that calendar
     * day therefore unites every zone on earth for every anchor hour, and
     * consecutive periods always differ.
     *
     * The offset is not extra bookkeeping: every entry already records
     * [MetricEntry.tzOffsetMin], because "when did this happen to me" has
     * always needed it.
     */
    fun periodLabel(boundaryMs: Long, tzOffsetMin: Int): Long =
        Math.floorDiv(boundaryMs + tzOffsetMin * 60_000L, DAY_MS)

    private const val DAY_MS = 24 * 60 * 60_000L

    /** [resetUid] for an already-computed period label. */
    private fun resetUidFor(metricUid: String, label: Long): String {
        // FNV-1a over the two defining facts. A hash (not the raw values)
        // keeps the uid the same fixed width as every other uid, so nothing
        // downstream needs to know this one was derived.
        val seed = "$metricUid@$label"
        var h1 = -0x340d631b_7bdd_2c77L // two independent 64-bit lanes, so
        var h2 = 0x100000001b3L         // the 128-bit uid keeps its width
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        // Prefix marks it derived; keep the total at 32 chars like newUid().
        return RESET_PREFIX + body.substring(0, 30)
    }

    /** True when [uid] was derived by [resetUid] rather than minted randomly. */
    fun isResetUid(uid: String): Boolean =
        uid.length == 32 && uid.startsWith(RESET_PREFIX)

    private const val REMINDER_PREFIX = "m0"

    /**
     * The identity of a reminder FIRING — derived, like a reset's, so the
     * phone and the desktop both notifying for the same scheduled moment
     * log ONE entry between them, not one each. The scheduled instant (not
     * the wall time the device got around to firing) plus the item's text
     * are the defining facts; the instant is exact on every device because
     * both computed it from the same synced spec, so no calendar-date
     * dance is needed here.
     */
    fun reminderFireUid(metricUid: String, scheduledAtMs: Long, itemText: String): String {
        val seed = "$metricUid@$scheduledAtMs@$itemText"
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        return REMINDER_PREFIX + body.substring(0, 30)
    }

    private const val IMPORT_PREFIX = "i0"

    /**
     * The identity of a row IMPORTED from somewhere else — derived, like a
     * reset's, from the facts that define it where it came from: [source]
     * names the importer ("habits-import") and [facts] what the row is
     * there (a habit's name; a habit's name and a calendar date).
     *
     * An export is a file a person can import twice, or once on the phone
     * and once on the desktop before the two have synced. With random uids
     * each run would add the whole history again; derived, the same fact
     * is the same row everywhere and the merge sees one arrival.
     *
     * The facts are joined by a separator no name can contain, so
     * ("a", "b") and ("a@b") can never seed the same uid.
     */
    fun importUid(source: String, vararg facts: String): String {
        val seed = (listOf(source) + facts).joinToString("\u001F")
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        return IMPORT_PREFIX + body.substring(0, 30)
    }

    private const val ROUTINE_PREFIX = "u0"

    /**
     * The identity of an entry a ROUTINE records (docs/ROUTINES.md §5.2) —
     * derived, like a reset's, so every device that fires the same slot
     * writes the SAME row and the record keeps one.
     *
     * [routineUid] is the routine's uid, [stepId] the step's own id inside
     * it (stable across reordering, so moving a step never re-mints what
     * it already wrote) and [slot] the firing's label — for a time trigger
     * the LOCAL CALENDAR DATE and slot time ("t@2026-11-18@17:00"), for an
     * alarm trigger the alarm metric's uid, the date and the ring's time
     * ("a@<metricUid>@2026-11-18@07:00"). Never the raw instant: two
     * devices reach the same slot at different instants (see [periodLabel]).
     */
    fun routineFireUid(routineUid: String, stepId: String, slot: String): String {
        val seed = listOf("routine", routineUid, stepId, slot).joinToString("\u001F")
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        return ROUTINE_PREFIX + body.substring(0, 30)
    }

    /** True when [uid] was derived by [routineFireUid] — an entry a routine wrote. */
    fun isRoutineUid(uid: String?): Boolean =
        uid != null && uid.length == 32 && uid.startsWith(ROUTINE_PREFIX)

    private const val CABINET_PREFIX = "c0"

    /**
     * The uid of the DEFAULT CABINET of home — the "Standing notes" cabinet
     * every record has (FILING_CABINET_SPEC.md §3). A fixed literal, so two
     * devices migrating independently create ONE row between them and the
     * uid-first merge folds them together; no coordination, no duplicate.
     */
    const val HOME_CABINET_UID = "c0standingnotes00000000000000000"

    /**
     * The uid of a ROOM's default cabinet — derived from the room's uid the
     * way a reset's is from its date, for the same reason: every device
     * that opens the room must land on the same row.
     */
    fun defaultCabinetUid(roomUid: String): String {
        val seed = "default-cabinet@$roomUid"
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        return CABINET_PREFIX + body.substring(0, 30)
    }

    /** The display name every default cabinet was born with (legacy; see [UNSORTED_CABINET_NAME]). */
    const val DEFAULT_CABINET_NAME = "Standing notes"

    // ── Unsorted (FILING_CABINET_SPEC.md §16) ─────────────────────────────
    // Home is the top of the tree: a note with no drawerUid is filed AT
    // HOME and its home panel is its filing panel. The default cabinet
    // above is LEGACY — kept only so the one-time transition can find it.
    // What replaces it is a well-known "Unsorted" cabinet per record,
    // minted lazily the first time a loose note needs it, never given a
    // door unasked, and derived exactly as the old one was so two devices
    // still land on one row.

    /** The uid of home's Unsorted cabinet — a fixed literal, like [HOME_CABINET_UID]. */
    const val HOME_UNSORTED_UID = "c0unsorted0000000000000000000000"

    /** The uid of a room's Unsorted cabinet, derived from the room's uid. */
    fun unsortedCabinetUid(roomUid: String): String {
        val seed = "unsorted-cabinet@$roomUid"
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        val body = "%016x%016x".format(h1, h2)
        return CABINET_PREFIX + body.substring(0, 30)
    }

    /** The Unsorted cabinet of the record [roomUid] names (null = home). */
    fun unsortedUidFor(roomUid: String?): String =
        if (roomUid.isNullOrBlank()) HOME_UNSORTED_UID else unsortedCabinetUid(roomUid)

    /** True when [uid] is the Unsorted cabinet of the record [roomUid] names. */
    fun isUnsortedUid(uid: String, roomUid: String?): Boolean = uid == unsortedUidFor(roomUid)

    /** True when [uid] is a LEGACY default cabinet ("Standing notes") of that record. */
    fun isLegacyDefaultUid(uid: String, roomUid: String?): Boolean =
        uid == (if (roomUid.isNullOrBlank()) HOME_CABINET_UID else defaultCabinetUid(roomUid))

    /** The display name the Unsorted cabinet is born with. */
    const val UNSORTED_CABINET_NAME = "Unsorted"

    /** Feed an observed stamp (own DB max at startup; ingested rows later). */
    fun observe(stamp: Long) {
        lastStamp.updateAndGet { prev -> maxOf(prev, stamp) }
    }
}
