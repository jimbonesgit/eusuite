package com.eumeter.app.family

import android.content.Context
import android.os.Bundle
import com.eumeter.app.domain.model.Metric
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.seam.EuSeam
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * AN APP'S WHOLE SET OF REMINDERS, KEPT IN STEP (eu-common FamilyCapture.ReminderSet says what changes; docs/EUCALENDAR.md
 * §4): eucalendar's events that have a reminder. Three ways in, one writing:
 *  - eucalendar hands it through the family door ([FamilyCapture.OP_SET]), with no screen;
 *  - [CaptureActivity] asks the person when something new needs their yes;
 *  - eumeter asks eucalendar for it ([follow]) after one of those reminders rang or was done, and when eumeter starts
 *    (at most once a day): a list of single times never runs out while the person does not open eucalendar. Over the door
 *    eumeter already reads the days' events through; no permission, nothing started but eucalendar's own answer.
 */
object FamilySets {
    private fun doors(ctx: Context) = EntryPointAccessors.fromApplication(ctx.applicationContext, ClockDoorEntryPoint::class.java)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("family-capture", Context.MODE_PRIVATE)

    suspend fun tiles(ctx: Context): List<Metric> = doors(ctx).metricRepository().observeActive().first().filter { it.inputType == Metric.InputType.REMINDER && !it.isArchived }

    /** The tile [app]'s reminders go into without asking, while it stands. */
    suspend fun target(ctx: Context, app: String): Metric? = CaptureActivity.Consent.target(ctx, app)?.let { uid -> tiles(ctx).firstOrNull { doors(ctx).metricRepository().getMetricUid(it.id) == uid } }

    /** What is still [add] (nothing once a tile was given), whether to [ask] about it, and what to keep after a "Not now". */
    class Taken(val add: List<JSONObject>, val ask: Boolean, val refused: String, val reminded: Set<String>)

    /**
     * [set] in the place of what [app] handed on this phone before, each tile read fresh and nothing else writing a
     * reminder meanwhile (the engine's own lock). What is new goes [into] a tile; with none it comes back.
     */
    suspend fun take(ctx: Context, app: String, set: FamilyCapture.ReminderSet, into: Long?, byHand: String? = null): Taken = withContext(Dispatchers.IO) {
        val d = doors(ctx); val metrics = d.metricRepository()
        val taken = d.reminderEngine().alone {
            val now = tiles(ctx).associateBy { it.id.toString() }
            val c = FamilyCapture.ReminderSet.change(app, set, now.mapValues { it.value.config }, before(ctx, app, now.values.map { it.config }), byHand = byHand)
            for ((id, config) in c.configs) metrics.updateMetric(now.getValue(id).copy(config = config))
            if (into != null && c.add.isNotEmpty()) {
                val m = metrics.getMetricById(into) ?: error("gone")
                metrics.updateMetric(m.copy(config = FamilyCapture.ReminderSet.added(m.config, c.add)))
            }
            CaptureActivity.Consent.keepHanded(ctx, app, if (into != null) c.all else c.handed)
            Taken(if (into != null) emptyList() else c.add, c.ask && into == null, c.refused, FamilyCapture.ReminderSet.reminded(app, tiles(ctx).map { it.config }))
        }
        // armed at once: a reminder may be due in a minute
        d.reminderEngine().rescheduleAll()
        taken
    }

    /** What [app] handed before; nothing when the record is another one since and has none of it (an older copy opened: all is handed anew). */
    private suspend fun before(ctx: Context, app: String, configs: List<String?>): String? {
        val folder = doors(ctx).settings().storageFolderUri.first().orEmpty(); val was = prefs(ctx).getString("handed-in-$app", null)
        if (folder != was) prefs(ctx).edit().putString("handed-in-$app", folder).apply()
        val there = configs.any { it?.contains("eu://$app/") == true }
        return CaptureActivity.Consent.handed(ctx, app).takeUnless { !was.isNullOrEmpty() && was != folder && !there }
    }

    /** The door's answer to [FamilyCapture.OP_SET] from [app]. */
    suspend fun answer(ctx: Context, app: EuApps.App, arg: String?): Bundle? {
        val o = runCatching { JSONObject(arg ?: return null) }.getOrNull() ?: return null
        val set = FamilyCapture.ReminderSet.parse(app.name, o.optString(FamilyCapture.KEY_ITEMS)) ?: return null
        val t = take(ctx, app.name, set, target(ctx, app.name)?.id, o.optString(FamilyCapture.KEY_NOW).ifBlank { null })
        return Bundle().apply { putString(FamilyClock.KEY_JSON, FamilyCapture.SetReply(t.reminded, t.ask).toJson()) }
    }

    /**
     * eucalendar's set as it is now, asked for by eumeter and taken quietly. Only once eucalendar has handed one here;
     * [daily]: not more than once a day. Nothing is said when it does not answer: what is there stays.
     */
    suspend fun follow(ctx: Context, daily: Boolean = false) = runCatching {
        val app = EuApps.EUCALENDAR
        if (CaptureActivity.Consent.handed(ctx, app.name) == null || !EuSeam.installed(ctx, app)) return@runCatching
        val today = java.time.LocalDate.now().toString()
        if (daily && prefs(ctx).getString("followed-${app.name}", null) == today) return@runCatching
        val text = withContext(Dispatchers.IO) { EuSeam.call(ctx, app, FamilyCapture.OP_WANTED, timeoutMs = 6_000L) }?.getString(FamilyCapture.KEY_ITEMS) ?: return@runCatching
        val set = FamilyCapture.ReminderSet.parse(app.name, text) ?: return@runCatching
        take(ctx, app.name, set, target(ctx, app.name)?.id)
        prefs(ctx).edit().putString("followed-${app.name}", today).apply()
    }.let { }

    /** [follow], when [config] holds one of eucalendar's reminders (one of them just rang, or was done). */
    suspend fun followAfter(ctx: Context, config: String?) { if (config?.contains("eu://${EuApps.EUCALENDAR.name}/") == true) follow(ctx) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun followSoon(ctx: Context, config: String?) { scope.launch { followAfter(ctx.applicationContext, config) } }
}
