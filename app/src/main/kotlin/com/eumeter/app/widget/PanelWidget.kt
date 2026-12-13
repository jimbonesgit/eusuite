package com.eumeter.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.eumeter.app.MainActivity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import com.eumeter.ui.theme.BackgroundDeep
import com.eumeter.ui.theme.OnSurfaceWarm
import com.eumeter.app.ui.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.model.isHorizontal
import androidx.compose.ui.graphics.toArgb
import com.eumeter.app.ui.incompleteColor
import com.eumeter.app.ui.label
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * Home-screen widget showing one eumeter panel.
 *
 * The panel is chosen in [PanelWidgetConfigActivity] when the widget is placed;
 * its id lives in the widget's Glance preferences. Rendering reuses the same
 * goal evaluation as the in-app grid (ObservePanelsWithLatestEntriesUseCase),
 * so colours match the home screen. Layout is size-aware (SizeMode.Exact):
 * columns and visible cell count adapt as the user resizes, down to a single
 * 1×1 cell.
 *
 * Tap behaviour per metric type:
 *  - BOOLEAN                     → toggles, right on the launcher
 *  - NUMERIC/INTEGER (tap entry) → logs one tap-increment
 *  - SURVEY                      → opens the questionnaire
 *  - everything else             → opens the app
 */
class PanelWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs   = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val panelId = prefs[PANEL_ID_KEY]
        val entry   = widgetEntryPoint(context)
        val pwm = panelId?.let { pid ->
            // Enriched flow first (goal colours). If it ever fails, fall back
            // to the raw repository so the widget still shows content instead
            // of the useless "unavailable" card.
            val panels = runCatching { entry.observePanels()().first() }.getOrNull()
                ?: runCatching { entry.panelRepository().observePanelsWithMetrics().first() }
                    .getOrDefault(emptyList())
            panels.firstOrNull { it.panel.id == pid }
        }
        // NOTHING TO SHOW (its tile was deleted, or none was ever picked): a
        // tap reopens the chooser for THIS widget, to point it elsewhere.
        val repick = if (pwm != null && flattenWidgetMetrics(pwm).isNotEmpty()) null else runCatching {
            val appWidgetId = androidx.glance.appwidget.GlanceAppWidgetManager(context).getAppWidgetId(id)
            android.content.Intent(context, PanelWidgetConfigActivity::class.java)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .setData(android.net.Uri.parse("eumeter-widget://panel/$appWidgetId"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }.getOrNull()
        provideContent { WidgetContent(pwm, repick, wasSet = panelId != null) }
    }

    companion object {
        val PANEL_ID_KEY = longPreferencesKey("panelId")
    }
}

class PanelWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PanelWidget()
    /** Placed, redrawn by the launcher, or the last one taken away: the redraw at the next reset is set to match. */
    override fun onReceive(context: Context, intent: android.content.Intent) {
        super.onReceive(context, intent)
        WidgetResetTick.armSoon(context)
    }
}

// ── Hilt access from non-injectable Glance classes ────────────────────────────

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun observePanels(): ObservePanelsWithLatestEntriesUseCase
    fun panelRepository(): PanelRepository
    fun metricRepository(): MetricRepository
    fun logMetricEntry(): LogMetricEntryUseCase
}

internal fun widgetEntryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

// ── Rendering ─────────────────────────────────────────────────────────────────

/**
 * Depth-first flatten of a compound panel: direct metrics and nested child
 * panels interleaved in folder order. Each metric is paired with the
 * PanelWithMetrics that owns it, because goal state (latest entries,
 * saturation, activity) lives in the owner's maps.
 */
internal fun flattenWidgetMetrics(pwm: PanelWithMetrics): List<Pair<PanelWithMetrics, Metric>> {
    val combined = buildList {
        pwm.metrics.forEach { m ->
            add((pwm.metricPositions[m.id] ?: Int.MAX_VALUE) to listOf(pwm to m))
        }
        pwm.childPanels.forEach { child ->
            add(child.panel.positionInParent to flattenWidgetMetrics(child))
        }
    }
    return combined.sortedBy { it.first }
        .flatMap { it.second }
        .filter { (_, m) -> m.inputType != Metric.InputType.SPACER && m.inputType != Metric.InputType.WIDGET }
}

/** The panel's own name, as set in panel settings (compound panels are usually named). */
internal fun panelDisplayName(pwm: PanelWithMetrics): String =
    runCatching { JSONObject(pwm.panel.displayConfig).optString("panelName", "") }
        .getOrDefault("")

@Composable
private fun WidgetContent(pwm: PanelWithMetrics?, repick: android.content.Intent? = null, wasSet: Boolean = true) {
    val size = LocalSize.current
    // A COMPOUND TILE'S OWN LOOK (docs/TILE_COLOUR_CHANNELS.md; Jim,
    // 2026-12-07): when the tile's person gave it a look, the widget's body is
    // the tile's body as the app draws it (ui-core compoundFace, the one rule
    // for both): its colour between unlit and its own, and its bar from the
    // chosen edge with the unlit rest. The cells sit on it and keep their own
    // looks, as the tiles inside do in the app. A tile with no look of its
    // own keeps the plain dark body the widget always had.
    val face = pwm?.let(::widgetCompoundFace)
    val faceRest = face?.fill?.let { com.eumeter.ui.panel.restColor(face.color, it.rest) }
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(ColorProvider(faceRest ?: face?.color ?: BackgroundDeep))
            .cornerRadius(16.dp),
    ) {
      // Glance cannot paint a rectangle to a fraction: the bar is a one-line picture stretched over the body, as a cell's is.
      if (face?.fill != null && faceRest != null) androidx.glance.Image(
          provider = androidx.glance.ImageProvider(widgetFillBitmap(face.fill!!.fill, face.color.toArgb(), faceRest.toArgb())),
          contentDescription = null,
          contentScale = androidx.glance.layout.ContentScale.FillBounds,
          modifier = GlanceModifier.fillMaxSize(),
      )
      // what is written on the body reads on its colour (the rest colour is chosen to take the same tone)
      val onBody = if (face != null) contrastingContentColor(face.color) else OnSurfaceWarm
      Box(modifier = GlanceModifier.fillMaxSize().padding(6.dp)) {
        val cells = pwm?.let { flattenWidgetMetrics(it) }.orEmpty()
        if (cells.isEmpty()) {
            Box(
                modifier         = GlanceModifier.fillMaxSize().clickable(
                    if (repick != null) actionStartActivity(repick) else actionStartActivity<MainActivity>(),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text  = (if (pwm != null) "Nothing on this tile to show.\n" else if (wasSet) "Its tile was deleted.\n" else "No tile chosen.\n") +
                        "Tap to pick another \u00b7 hold to remove",
                    style = TextStyle(color = ColorProvider(onBody.copy(alpha = 0.7f)), fontSize = 12.sp),
                )
            }
            return@Box
        }

        // ── Size-aware layout ────────────────────────────────────────────
        // Columns follow width, visible rows follow height; the smallest
        // widget (1×1) is a single full-bleed cell.
        val panelName  = panelDisplayName(pwm!!)
        val showHeader = panelName.isNotBlank() && size.height >= 90.dp && cells.size > 1
        val headerDp   = if (showHeader) 18f else 0f
        val cols       = maxOf(1, ((size.width.value - 12f) / 96f).toInt()).coerceAtMost(cells.size)
        val cellRows   = maxOf(1, ((size.height.value - 12f - headerDp) / 46f).toInt())
        val shown      = cells.take(cols * cellRows)
        val hidden     = cells.size - shown.size
        val single     = shown.size == 1

        Column(modifier = GlanceModifier.fillMaxSize()) {
            if (showHeader) {
                Row(
                    modifier          = GlanceModifier.fillMaxWidth().height(18.dp).padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text     = panelName,
                        maxLines = 1,
                        style    = TextStyle(
                            color      = ColorProvider(onBody.copy(alpha = 0.85f)),
                            fontSize   = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    if (hidden > 0) {
                        Text(
                            text  = "+$hidden",
                            style = TextStyle(color = ColorProvider(onBody.copy(alpha = 0.5f)), fontSize = 10.sp),
                        )
                    }
                }
            }
            shown.chunked(cols).forEachIndexed { rowIndex, row ->
                if (rowIndex > 0) Spacer(GlanceModifier.height(4.dp))
                Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    row.forEachIndexed { colIndex, (owner, metric) ->
                        if (colIndex > 0) Spacer(GlanceModifier.width(4.dp))
                        WidgetMetricCell(
                            owner    = owner,
                            metric   = metric,
                            big      = single,
                            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                        )
                    }
                }
            }
        }
      }
    }
}

/**
 * The face of a compound tile on the widget: null unless the tile has a look
 * of its own (then the widget is drawn exactly as it always was).
 */
internal fun widgetCompoundFace(pwm: PanelWithMetrics): com.eumeter.ui.panel.CompoundFace? =
    pwm.tileLook?.let { look ->
        com.eumeter.ui.panel.compoundFace(look, pwm.panel.displayConfig, pwm.compoundSatisfied, pwm.compoundActiveThisPeriod)
    }

@Composable
internal fun WidgetMetricCell(
    owner: PanelWithMetrics?,
    metric: Metric,
    modifier: GlanceModifier,
    big: Boolean = false,
) {
    val saturation = owner?.metricSaturation?.get(metric.id)
    val active     = owner?.metricActiveThisPeriod?.get(metric.id) ?: true
    // THE KINDS WHOSE COLOUR IS NOT THE GOAL'S (2026-12-08, second pass) are lit by their tile's own rule (ui-core
    // faceLitOf): an alarm while armed, a reminder while one is armed, a to-do list by its ticks, a note while it
    // has words, a timer at rest unlit. By the rule below an armed alarm stood unlit until it had rung that day.
    val ownLit = com.eumeter.ui.panel.faceLitOf(
        metric.inputType.name, metric.config,
        owner?.latestEntries?.get(metric.id)?.takeIf { !it.isReset }?.valueText, saturation,
    )
    val bg = when {
        ownLit != null     -> lerp(metric.incompleteColor(), metric.completeColor(), ownLit)
        saturation != null -> lerp(metric.incompleteColor(), metric.completeColor(), saturation)
        active             -> metric.completeColor()
        else               -> metric.incompleteColor()
    }
    val fg = contrastingContentColor(bg)
    // THE BAR (docs/TILE_COLOUR_CHANNELS.md), for a metric whose person turned
    // one on: the cell's body is the tile's colour from the chosen edge to the
    // fraction and the plain colour beyond, as the tile in the app is. Glance
    // cannot paint a rectangle to a fraction, so the body is a one-line
    // picture stretched over the cell. Every other cell is drawn as before.
    val fill = owner?.metricFill?.get(metric.id)
    if (fill != null) {
        val rest = com.eumeter.ui.panel.restColor(bg, metric.incompleteColor())
        Box(modifier = modifier.background(ColorProvider(rest)).cornerRadius(10.dp).clickable(metric.widgetCellAction())) {
            androidx.glance.Image(
                provider = androidx.glance.ImageProvider(widgetFillBitmap(fill, bg.toArgb(), rest.toArgb())),
                contentDescription = null,
                contentScale = androidx.glance.layout.ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize(),
            )
            Column(
                modifier = GlanceModifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { WidgetCellText(owner, metric, fg, big) }
        }
        return
    }

    Column(
        modifier = modifier
            .background(ColorProvider(bg))
            .cornerRadius(10.dp)
            .clickable(metric.widgetCellAction())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { WidgetCellText(owner, metric, fg, big) }
}

/** A filled cell's body: one line of pixels along the way the bar grows, stretched over the cell. */
internal fun widgetFillBitmap(fill: com.eumeter.ui.model.TileFill, filled: Int, rest: Int): android.graphics.Bitmap {
    val strip = com.eumeter.ui.model.tileFillStrip(fill)
    val pixels = IntArray(strip.size) { if (strip[it]) filled else rest }
    return if (fill.from.isHorizontal) android.graphics.Bitmap.createBitmap(pixels, strip.size, 1, android.graphics.Bitmap.Config.ARGB_8888)
    else android.graphics.Bitmap.createBitmap(pixels, 1, strip.size, android.graphics.Bitmap.Config.ARGB_8888)
}

@Composable
private fun WidgetCellText(owner: PanelWithMetrics?, metric: Metric, fg: androidx.compose.ui.graphics.Color, big: Boolean) {
        Text(
            text     = metric.label(),
            maxLines = 1,
            style    = TextStyle(
                color    = ColorProvider(fg.copy(alpha = 0.75f)),
                fontSize = if (big) 12.sp else 11.sp,
            ),
        )
        Text(
            text     = widgetValueText(owner, metric),
            maxLines = if (big) 2 else 1,
            style    = TextStyle(
                color      = ColorProvider(fg),
                fontSize   = if (big) 17.sp else 14.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
}

private fun safeCfg(config: String?): JSONObject =
    try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }

internal fun widgetValueText(
    owner: PanelWithMetrics?,
    metric: Metric,
    now: Long = System.currentTimeMillis(),
): String = when (metric.inputType) {
    Metric.InputType.BOOLEAN ->
        if (owner?.latestEntries?.get(metric.id)?.valueBool == true) "✓" else "—"

    Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
        val cfg   = safeCfg(metric.config)
        val accum = cfg.optBoolean("accumulate", metric.inputType == Metric.InputType.INTEGER)
        val value = if (accum) owner?.periodTotals?.get(metric.id) ?: 0.0
                    else owner?.latestEntries?.get(metric.id)?.let { it.valueNumeric ?: it.valueInt?.toDouble() } ?: 0.0
        // the value itself, as the tile shows it ("%.1f" showed 0.04 as "0.0": 2026-12-08)
        val text  = com.eumeter.ui.data.shownNumber(value)
        metric.unit?.let { "$text $it" } ?: text
    }

    Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE ->
        owner?.latestEntries?.get(metric.id)?.valueText?.take(14) ?: "—"

    Metric.InputType.SURVEY -> "survey ▸"

    // What its tile leads with (DurationPanelContent): the period's total when there is one, else the last
    // duration logged. The widget used to show the last alone, so a tile at 1:30:00 sat beside a widget at 20:00.
    Metric.InputType.DURATION -> {
        val secs = owner?.periodTotals?.get(metric.id)?.toLong()?.takeIf { it > 0L }
            ?: owner?.latestEntries?.get(metric.id)?.let { it.valueInt ?: it.valueNumeric?.toLong() }
        if (secs == null) "—" else {
            val h = secs / 3600; val m = (secs % 3600) / 60; val sec = secs % 60
            if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
        }
    }

    // What a tap on its panel would start. A widget is a still picture, so
    // a run in flight is not drawn here; its own notification shows it.
    Metric.InputType.TIMER ->
        if (com.eumeter.ui.time.timerMode(metric.config) == com.eumeter.ui.time.TIMER_MODE_STOPWATCH) "stopwatch"
        else com.eumeter.ui.time.formatTimerClock(com.eumeter.ui.time.timerSecs(metric.config))

    // The next ring while armed — with its day when that is not today —
    // "off" when disarmed; nothing invented for an alarm with no time.
    Metric.InputType.ALARM -> {
        val specs = com.eumeter.ui.time.parseAlarmSpecs(metric.config)
        val next = com.eumeter.ui.time.nextAlarmAt(specs, now)
        when {
            !com.eumeter.ui.time.alarmsOn(metric.config) -> "off"
            next == null -> "—"
            else -> clockWithDay(next.first, now)
        }
    }

    // A single reminder is its words and its time; a manager, the next one
    // due — or how many it holds when nothing is coming up.
    Metric.InputType.REMINDER -> {
        val items = com.eumeter.ui.time.parseReminders(metric.config)
        val next = com.eumeter.ui.time.nextReminderAt(items, now)
        val single = com.eumeter.ui.time.reminderMode(metric.config) == "single"
        when {
            next != null -> next.third.text.take(18) + " · " + clockWithDay(next.first, now)
            single && items.isNotEmpty() -> items[0].text.take(22)
            items.isEmpty() -> "—"
            else -> "${items.size} reminder" + if (items.size == 1) "" else "s"
        }
    }

    // What is left to do, and the first of it: "3 · buy milk". Nothing
    // open reads as done.
    Metric.InputType.TODO -> {
        val lines = owner?.latestEntries?.get(metric.id)?.valueText?.lines()
        if (lines == null) "to-do ▸" else {
            val tasks = com.eumeter.ui.note.parseTodoRows(lines).filterIsInstance<com.eumeter.ui.note.TodoTaskRow>()
            val open = tasks.filter { !it.checked }
            // a list with no tasks in it is empty, not done
            if (tasks.isEmpty()) "to-do ▸" else if (open.isEmpty()) "all done" else "${open.size} · " + open[0].label.replace(Regex("""[*`]"""), "").take(18)
        }
    }

    // First real line of the note, markers stripped — a glanceable preview
    // instead of the old say-nothing "note ▸".
    Metric.InputType.NOTE -> {
        owner?.latestEntries?.get(metric.id)?.valueText
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotBlank() && !it.startsWith("## ") }
            ?.removePrefix("### ")
            ?.removePrefix("# ")
            ?.replace(Regex("""^[-*] \[( ?|x|X)]\s?"""), "☐ ")
            ?.replace(Regex("""^[-*] """), "• ")
            ?.replace(Regex("""[*`]"""), "")
            ?.take(20)
            ?: "note ▸"
    }

    Metric.InputType.SPACER, Metric.InputType.WIDGET -> ""
    Metric.InputType.ROOM   -> ""
}

/** "07:30" today, "Thu 07:30" within the week, "17 Dec 07:30" beyond — the alarm panel's rule (ui-core ringDayWord). */
internal fun clockWithDay(at: Long, now: Long): String {
    val ring = java.util.Calendar.getInstance().apply { timeInMillis = at }
    val today = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = ring.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
        ring.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(at))
    // the clock hidden (eu-common HiddenClock): the widget shows the day, or "–:–"
    // a weekday alone reads as the coming one: from a week away the date (2026-12-08, second pass)
    val day = com.eumeter.ui.panel.ringDayWord(at, now) ?: java.text.SimpleDateFormat("EEE", java.util.Locale.US).format(java.util.Date(at))
    if (com.eumeter.common.HiddenClock.hidden) return if (sameDay) com.eumeter.common.HiddenClock.DASH else day
    return if (sameDay) time else "$day $time"
}

internal fun Metric.widgetCellAction(): Action = when (inputType) {
    Metric.InputType.BOOLEAN ->
        actionRunCallback<ToggleBooleanAction>(actionParametersOf(METRIC_ID_PARAM to id))

    Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
        val cfg      = safeCfg(config)
        val tapEntry = cfg.optString(
            "entryMethod",
            if (inputType == Metric.InputType.INTEGER) "tap" else "slider",
        ) == "tap"
        val accum = cfg.optBoolean("accumulate", inputType == Metric.InputType.INTEGER)
        if (tapEntry && accum)
            actionRunCallback<IncrementAction>(actionParametersOf(METRIC_ID_PARAM to id))
        else actionStartActivity<MainActivity>()
    }

    // Survey cells open the app straight into the questionnaire. The action
    // parameter becomes an intent extra, consumed by MainActivity on launch.
    Metric.InputType.SURVEY -> surveyId?.let { sid ->
        actionStartActivity<MainActivity>(
            actionParametersOf(ActionParameters.Key<Long>(MainActivity.EXTRA_OPEN_SURVEY_ID) to sid)
        )
    } ?: actionStartActivity<MainActivity>()

    // A note or a to-do opens in its editor; a reminder in its manager —
    // the same doors a tap on the home panel opens. The id rides as an
    // intent extra, like the survey's, so each cell is its own tap.
    Metric.InputType.NOTE, Metric.InputType.TODO ->
        actionStartActivity<MainActivity>(
            actionParametersOf(ActionParameters.Key<Long>(MainActivity.EXTRA_OPEN_NOTE_METRIC_ID) to id)
        )
    Metric.InputType.REMINDER ->
        actionStartActivity<MainActivity>(
            actionParametersOf(ActionParameters.Key<Long>(MainActivity.EXTRA_OPEN_REMINDERS_METRIC_ID) to id)
        )

    else -> actionStartActivity<MainActivity>()
}

// ── Tap actions ───────────────────────────────────────────────────────────────

internal val METRIC_ID_PARAM = ActionParameters.Key<Long>("metricId")

/** Refresh every widget instance of both types — several may show this metric. */
internal suspend fun refreshAllWidgets(context: Context) {
    runCatching { PanelWidget().updateAll(context) }
    runCatching { MetricWidget().updateAll(context) }
}

/** Boolean metric tap: log the toggled value (mirrors HomeViewModel.tapBoolean's default path). */
class ToggleBooleanAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val metricId = parameters[METRIC_ID_PARAM] ?: return
        val entry    = widgetEntryPoint(context)
        // the answer that stands now, not the newest row (answerStandingNow): after a reset the widget shows nothing
        // and the tap answers Yes
        val latest   = com.eumeter.app.domain.answerStandingNow(
            entry.metricRepository().getMetricById(metricId), entry.metricRepository().getLatestEntry(metricId))
        entry.logMetricEntry()(metricId = metricId, valueBool = !(latest ?: false))
        refreshAllWidgets(context)
    }
}

/** Accumulating tap-entry metric: log one tap increment. */
class IncrementAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val metricId = parameters[METRIC_ID_PARAM] ?: return
        val entry    = widgetEntryPoint(context)
        val metric   = entry.metricRepository().getMetricById(metricId) ?: return
        val inc      = safeCfg(metric.config).optDouble("tapIncrement", 1.0)
        if (metric.inputType == Metric.InputType.INTEGER) {
            // at least one, as the tile's tap (PanelCard configTapIncrementInt): a step under 1 logged a 0 from the widget
            // (2026-12-08, second pass)
            entry.logMetricEntry()(metricId = metricId, valueInt = inc.toLong().coerceAtLeast(1L))
        } else {
            entry.logMetricEntry()(metricId = metricId, valueNumeric = inc)
        }
        refreshAllWidgets(context)
    }
}
