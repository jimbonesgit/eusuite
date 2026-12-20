package com.eumeter.euclock

import android.content.Context
import android.content.Intent
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.seam.EuSeam

/**
 * EUMETER, AS EUTIME REACHES IT (eu-common FamilyClock; eumeter's
 * ClockDoor answers). Blocking: call off the main thread.
 *
 * [present] decides the whole app's mode:
 *  - true  — eumeter's engine rings everything: eutime lists, edits and
 *    starts eumeter's alarms, timers and reminders through these calls, and
 *    its own plain engine stands aside (OwnEngine never schedules a signal).
 *  - false — eutime alone: its own plain alarms and timers (C4).
 * Every null answer is "absent", never an error.
 */
object Eumeter {
    private const val TIMEOUT = 4_000L
    @Volatile private var known: Pair<Long, Boolean>? = null

    /** eumeter installed and answering the clock ops (cached for half a minute). */
    fun present(ctx: Context, fresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        known?.let { (at, v) -> if (!fresh && now - at < 30_000L) return v }
        val v = EuSeam.installed(ctx, EuApps.EUMETER) &&
            EuSeam.hello(ctx, EuApps.EUMETER, TIMEOUT)?.offers?.contains(FamilyClock.OP_LIST) == true
        known = now to v
        return v
    }

    /** Merely installed (for the words when it is, but too old to answer). */
    fun installed(ctx: Context) = EuSeam.installed(ctx, EuApps.EUMETER)

    private fun call(ctx: Context, op: String, arg: String): String? =
        EuSeam.call(ctx, EuApps.EUMETER, op, arg, timeoutMs = TIMEOUT)?.getString(FamilyClock.KEY_JSON)

    fun list(ctx: Context, from: Long, to: Long): FamilyClock.Listing? =
        FamilyClock.Listing.parse(call(ctx, FamilyClock.OP_LIST, FamilyClock.window(from, to)))

    fun edit(ctx: Context, e: FamilyClock.Edit): FamilyClock.Ok? = FamilyClock.parseOk(call(ctx, FamilyClock.OP_EDIT, e.toJson()))
    fun arm(ctx: Context, a: FamilyClock.Arm): FamilyClock.Ok? = FamilyClock.parseOk(call(ctx, FamilyClock.OP_ARM, a.toJson()))
    fun reminders(ctx: Context, a: FamilyClock.RemindersAct): FamilyClock.RemindersPage? = FamilyClock.RemindersPage.parse(call(ctx, FamilyClock.OP_REMINDERS, a.toJson()))
    fun delete(ctx: Context, uid: String): FamilyClock.Ok? =
        FamilyClock.parseOk(call(ctx, FamilyClock.OP_DELETE, org.json.JSONObject().put("uid", uid).toString()))
    fun timer(ctx: Context, t: FamilyClock.TimerAct): FamilyClock.Ok? = FamilyClock.parseOk(call(ctx, FamilyClock.OP_TIMER, t.toJson()))
    fun answers(ctx: Context, from: Long, to: Long): List<FamilyClock.Answer> =
        FamilyClock.Answer.parseList(call(ctx, FamilyClock.OP_ANSWERS, FamilyClock.window(from, to)))

    // ── a stopwatch's tie (docs/EUTIME.md §8) ────────────────────────────

    @Volatile private var recordsKnown: Pair<Long, Boolean>? = null

    /**
     * eumeter takes stopwatch runs AS THEY ARE NOW (`clock-entry-delete` is
     * offered: number metrics, a run's tags, entries eutime can change and
     * take out again): "Record into…" is shown only then. An older eumeter
     * is never sent a run it would misread. Cached a minute.
     */
    fun records(ctx: Context, fresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        recordsKnown?.let { (at, v) -> if (!fresh && now - at < 60_000L) return v }
        val v = EuSeam.installed(ctx, EuApps.EUMETER) &&
            EuSeam.hello(ctx, EuApps.EUMETER, TIMEOUT)?.offers?.contains(FamilyClock.OP_ENTRY_DELETE) == true
        recordsKnown = now to v
        return v
    }

    /** The person's duration and number metrics in the order they live; null when eumeter doesn't answer. */
    fun metrics(ctx: Context): List<FamilyClock.MetricChoice>? =
        FamilyClock.MetricChoice.parseList(call(ctx, FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))

    /** eumeter's own form for a new metric (eu://eumeter/metric/new?do=new): made there, by the person. Nothing is made from here. */
    fun openNewMetric(ctx: Context): Boolean =
        EuSeam.open(ctx, EuLink(EuApps.EUMETER.name, "metric", "new", null, mapOf("do" to "new", "type" to "duration")))

    /**
     * ONE FINISHED RUN, into the metric its stopwatch is linked to
     * ([com.eumeter.euclock.core.RunEntry]: eumeter's own entry path; the same
     * run sent again changes its entry). Blocking.
     */
    fun entry(ctx: Context, o: com.eumeter.euclock.core.Outgoing): com.eumeter.euclock.core.WatchKeeper.Sent =
        com.eumeter.euclock.core.RunEntry.sent(FamilyClock.parseOk(call(ctx, FamilyClock.OP_ENTRY, FamilyClock.entryJson(com.eumeter.euclock.core.RunEntry.of(o)))), o)

    /** One entry eutime wrote, taken out of eumeter (a run deleted or moved here). Blocking. */
    fun removeEntry(ctx: Context, entryUid: String): com.eumeter.euclock.core.WatchKeeper.Sent =
        com.eumeter.euclock.core.RunEntry.removed(FamilyClock.parseOk(call(ctx, FamilyClock.OP_ENTRY_DELETE, FamilyClock.entryDeleteJson(entryUid))))

    // ── a linked metric's entries, read and changed row by row (docs/EUTIME.md §11) ──

    @Volatile private var readsKnown: Pair<Long, Boolean>? = null

    /** eumeter answers `clock-entries` / `clock-row` (an older one doesn't: the list is then not shown). Cached a minute. */
    fun reads(ctx: Context, fresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        readsKnown?.let { (at, v) -> if (!fresh && now - at < 60_000L) return v }
        val v = EuSeam.installed(ctx, EuApps.EUMETER) &&
            EuSeam.hello(ctx, EuApps.EUMETER, TIMEOUT)?.offers?.contains(FamilyClock.OP_ROW) == true
        readsKnown = now to v
        return v
    }

    /** A page of one linked metric's entries, newest first; null when eumeter doesn't answer or the metric is gone. */
    fun entries(ctx: Context, metricUid: String, before: Long?): FamilyClock.EntryPage? =
        FamilyClock.EntryPage.parse(call(ctx, FamilyClock.OP_ENTRIES, FamilyClock.EntriesAsk(metricUid, before).toJson()))

    /** One row of that list changed or deleted by the person. */
    fun rowAct(ctx: Context, act: FamilyClock.RowAct): Boolean = FamilyClock.parseOk(call(ctx, FamilyClock.OP_ROW, act.toJson()))?.ok == true

    // ── custom ring sounds: the audio goes to eumeter, which rings ──────────

    /** eumeter answers `clock-sound` (an older one doesn't: sounds then stay as they were). */
    fun keepsSounds(ctx: Context): Boolean =
        present(ctx) && EuSeam.hello(ctx, EuApps.EUMETER, TIMEOUT)?.offers?.contains(FamilyClock.OP_SOUND) == true

    /** The custom sounds eumeter keeps. */
    fun sounds(ctx: Context): List<FamilyClock.SoundInfo> =
        FamilyClock.SoundInfo.parseList(call(ctx, FamilyClock.OP_SOUND, FamilyClock.soundListArg()))

    fun hasSound(ctx: Context, ref: com.eumeter.common.SoundStore.Ref): Boolean =
        FamilyClock.parseHave(call(ctx, FamilyClock.OP_SOUND, FamilyClock.soundHasArg(ref)))

    /**
     * HANDS eumeter a sound eutime keeps ([ref] in eutime's own store),
     * streamed through eumeter's door; true once eumeter has it (it checks the
     * bytes against the name before keeping them).
     */
    fun giveSound(ctx: Context, ref: com.eumeter.common.SoundStore.Ref): Boolean {
        if (hasSound(ctx, ref)) return true
        val lib = com.eumeter.ui.phone.RingSoundStore.library(ctx)
        if (!lib.has(ref)) return false
        val sent = runCatching {
            com.eumeter.seam.EuPipe.write(ctx, EuApps.EUMETER, FamilyClock.soundPath(ref), lib.name(ref)?.let { mapOf("name" to it) } ?: emptyMap()) { out ->
                lib.file(ref).inputStream().use { it.copyTo(out, 64 * 1024) }
            }
        }.isSuccess
        if (!sent) return false
        val until = System.currentTimeMillis() + 15_000L
        while (System.currentTimeMillis() < until) {
            if (hasSound(ctx, ref)) return true
            Thread.sleep(200)
        }
        return false
    }

    /** Copies one of eumeter's sounds into eutime's own store (to preview it); true when it is here. */
    fun fetchSound(ctx: Context, ref: com.eumeter.common.SoundStore.Ref, name: String?): Boolean {
        val lib = com.eumeter.ui.phone.RingSoundStore.library(ctx)
        if (lib.has(ref)) return true
        return runCatching {
            com.eumeter.seam.EuPipe.read(ctx, EuApps.EUMETER, FamilyClock.soundPath(ref))?.use { lib.putExpecting(it, ref, name) } != null
        }.getOrDefault(false) && lib.has(ref)
    }

    /** eumeter's own editor for the item (the quick-alarm editor, the timer's, the reminder's). */
    fun openEditor(ctx: Context, uid: String, label: String? = null) =
        EuSeam.open(ctx, EuLink(EuApps.EUMETER.name, "metric", uid, label, mapOf("do" to "edit")))

    /** eumeter's reminder manager for a set. */
    fun openReminders(ctx: Context, uid: String, label: String? = null) =
        EuSeam.open(ctx, EuLink(EuApps.EUMETER.name, "metric", uid, label, mapOf("do" to "reminders")))

    /** eumeter's data page for the item. */
    fun openData(ctx: Context, uid: String, label: String? = null) =
        EuSeam.open(ctx, EuLink(EuApps.EUMETER.name, "metric", uid, label))

}
