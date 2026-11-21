package com.eumeter.euclock

import android.content.Context
import android.content.Intent
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyClock
import com.eumeter.seam.EuSeam

/**
 * EUMETER, AS EUCLOCK REACHES IT (eu-common FamilyClock; eumeter's
 * ClockDoor answers). Blocking: call off the main thread.
 *
 * [present] decides the whole app's mode:
 *  - true  — eumeter's engine rings everything: euclock lists, edits and
 *    starts eumeter's alarms, timers and reminders through these calls, and
 *    its own plain engine stands aside (OwnEngine never schedules a signal).
 *  - false — euclock alone: its own plain alarms and timers (C4).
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
    fun delete(ctx: Context, uid: String): FamilyClock.Ok? =
        FamilyClock.parseOk(call(ctx, FamilyClock.OP_DELETE, org.json.JSONObject().put("uid", uid).toString()))
    fun timer(ctx: Context, t: FamilyClock.TimerAct): FamilyClock.Ok? = FamilyClock.parseOk(call(ctx, FamilyClock.OP_TIMER, t.toJson()))
    fun answers(ctx: Context, from: Long, to: Long): List<FamilyClock.Answer> =
        FamilyClock.Answer.parseList(call(ctx, FamilyClock.OP_ANSWERS, FamilyClock.window(from, to)))

    // ── a stopwatch's tie (docs/EUCLOCK.md §8) ────────────────────────────

    @Volatile private var recordsKnown: Pair<Long, Boolean>? = null

    /** eumeter takes stopwatch runs (`clock-metrics`, `clock-entry`): "Record into eumeter" is shown only then. Cached a minute. */
    fun records(ctx: Context, fresh: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        recordsKnown?.let { (at, v) -> if (!fresh && now - at < 60_000L) return v }
        val v = EuSeam.installed(ctx, EuApps.EUMETER) &&
            EuSeam.hello(ctx, EuApps.EUMETER, TIMEOUT)?.offers?.contains(FamilyClock.OP_ENTRY) == true
        recordsKnown = now to v
        return v
    }

    /** eumeter's duration metrics in the order they live; null when it doesn't answer. */
    fun metrics(ctx: Context): List<FamilyClock.MetricChoice>? =
        FamilyClock.MetricChoice.parseList(call(ctx, FamilyClock.OP_METRICS, FamilyClock.MetricsAsk().toJson()))

    /** A new duration metric called [name] in eumeter; null when it doesn't answer. */
    fun newMetric(ctx: Context, name: String): FamilyClock.MetricChoice? =
        FamilyClock.MetricChoice.parseList(call(ctx, FamilyClock.OP_METRICS, FamilyClock.MetricsAsk(name).toJson()))?.firstOrNull()

    /**
     * ONE FINISHED RUN, into the metric its stopwatch is tied to: a duration
     * entry (eumeter's own entry path), its note the stopwatch's name, span
     * and laps ([com.eumeter.euclock.core.EntryNote]). Blocking.
     */
    fun entry(ctx: Context, o: com.eumeter.euclock.core.Outgoing): com.eumeter.euclock.core.WatchKeeper.Sent {
        val e = com.eumeter.common.FamilyCapture.Entry(
            secs = com.eumeter.euclock.core.EntryNote.secs(o.run), at = o.run.ended, start = o.run.started,
            metricUid = o.tie.metricUid, name = o.run.name.ifBlank { "Stopwatch" },
            note = com.eumeter.euclock.core.EntryNote.of(o.run, o.laps),
        )
        val ok = FamilyClock.parseOk(call(ctx, FamilyClock.OP_ENTRY, FamilyClock.entryJson(e)))
            ?: return com.eumeter.euclock.core.WatchKeeper.Sent.Later
        return when {
            ok.ok -> com.eumeter.euclock.core.WatchKeeper.Sent.Taken(o.tie.metricName)
            ok.why == "gone" -> com.eumeter.euclock.core.WatchKeeper.Sent.Gone
            else -> com.eumeter.euclock.core.WatchKeeper.Sent.Later
        }
    }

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
     * HANDS eumeter a sound euclock keeps ([ref] in euclock's own store),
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

    /** Copies one of eumeter's sounds into euclock's own store (to preview it); true when it is here. */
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
