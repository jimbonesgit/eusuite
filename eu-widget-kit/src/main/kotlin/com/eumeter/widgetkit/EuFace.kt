package com.eumeter.widgetkit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import kotlin.concurrent.thread

/** Where each widget's tones are kept: by its id, in the app that owns it. */
object EuWidgetStore {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("eu-widget-kit", Context.MODE_PRIVATE)

    fun tones(ctx: Context, id: Int): WidgetTones = WidgetTones.decode(prefs(ctx).getString("tones.$id", null))

    fun setTones(ctx: Context, id: Int, tones: WidgetTones) {
        prefs(ctx).edit().putString("tones.$id", tones.encode()).apply()
    }

    fun forget(ctx: Context, id: Int) { prefs(ctx).edit().remove("tones.$id").apply() }
}

/**
 * THE FAMILY FACE, FILLED IN. A widget says what it has — a title, a value,
 * a glyph, rows — and the face shows those parts in the widget's own tones,
 * in the layout for the size it has: [size] tells the widget how much room
 * there is, so it can say less on one cell and more on a launcher's 4×2.
 *
 * Everything not filled in is hidden. A tap anywhere runs [tap]; a row or
 * the action can carry its own.
 */
class EuFace(val context: Context, val id: Int, val size: WidgetSize, val tones: WidgetTones) {
    val density: Float = context.resources.displayMetrics.density
    val tile: Boolean = size.tile
    val views = RemoteViews(context.packageName, if (tile) R.layout.eu_widget_tile else R.layout.eu_widget)

    init {
        // The background tone over the white rounded shape; its alpha is how see-through the widget is.
        views.setInt(R.id.eu_bg, "setColorFilter", tones.background or 0xFF000000.toInt())
        views.setInt(R.id.eu_bg, "setImageAlpha", tones.background ushr 24)
        if (!tile && size.short) {
            // One short row (a strip of eumeter cells): no title line, a smaller value, tighter edges.
            val p = (3 * density).toInt(); val e = (10 * density).toInt()
            views.setViewPadding(R.id.eu_body, e, p, e, p)
            views.setViewVisibility(R.id.eu_head, View.GONE)
            views.setTextViewTextSize(R.id.eu_value, android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
        }
    }

    private var hasValue = false
    private var hasGlyph = false
    private var valueText: CharSequence? = null
    private var sideText: CharSequence? = null
    private var hasDetail = false
    /** A graph, rows or an action under the value: the height below it is spoken for. */
    private var hasBelow = false

    /** How wide [s] is at [sp], in dp — measured, so the face can tell what fits before a host lays it out. */
    private fun widthDp(s: CharSequence, sp: Float): Float {
        val paint = android.graphics.Paint()
        paint.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
        return paint.measureText(s, 0, s.length) / density
    }

    /**
     * Last look before it is shown — what was filled in against the room there
     * is, so nothing is sliced off at an edge and no word is cut in two:
     *
     *  - ONE CELL holds two of glyph / value / name, not three; a very low one
     *    holds the value alone; a low one gives up its edges' padding.
     *  - THE SENTENCE takes two lines only where every word of it fits the
     *    column beside the value (a word wider than its column is broken
     *    mid-word by the platform); otherwise one line and an ellipsis.
     *  - THE LINE UNDER THE VALUE needs the height for it ([WidgetSize.detailFits]);
     *    just short of full height the value is drawn smaller to make it.
     */
    internal fun settle() {
        if (tile) {
            if (size.h < 70 && hasValue && hasGlyph) views.setViewVisibility(R.id.eu_title, View.GONE)
            if (size.h < 44 && hasValue && hasGlyph) views.setViewVisibility(R.id.eu_glyph, View.GONE)
            if (size.h < 56) { val e = (2 * density).toInt(); views.setViewPadding(R.id.eu_body, e, 0, e, 0) }
            return
        }
        val side = sideText
        if (!side.isNullOrEmpty()) {
            val value = valueText
            val room = sideRoom(size.w, hasGlyph, if (value.isNullOrEmpty()) 0f else widthDp(value, if (size.short) 20f else 28f))
            val word = side.split(' ', '\n').maxOf { widthDp(it, 13f) }
            val lines = sideLines(size.short, room, word)
            // A tall face with nothing under the value (an empty state: "Bookmark a folder to keep it here")
            // has the height: the sentence is told in full, not cut at two lines above an empty half.
            views.setInt(R.id.eu_side, "setMaxLines", if (lines == 2 && size.tall && !hasBelow) 4 else lines)
        }
        if (hasDetail) {
            if (!size.detailFits) views.setViewVisibility(R.id.eu_detail, View.GONE)
            else if (size.h < 88) views.setTextViewTextSize(R.id.eu_value, android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
        }
    }

    private fun text(viewId: Int, s: CharSequence?, color: Int) {
        if (s.isNullOrEmpty()) { views.setViewVisibility(viewId, View.GONE); return }
        views.setTextViewText(viewId, s)
        views.setTextColor(viewId, color)
        views.setViewVisibility(viewId, View.VISIBLE)
    }

    /** The quiet line on top (on one cell: the one-word name under the glyph). */
    fun title(s: CharSequence?) = text(R.id.eu_title, s, tones.muted)

    /** A short word at the title's right, in the accent ("3 new"). Not on one cell. */
    fun badge(s: CharSequence?) { if (!tile) text(R.id.eu_badge, s, tones.accent) }

    /** The large value. */
    fun value(s: CharSequence?) { hasValue = !s.isNullOrEmpty(); valueText = s; text(R.id.eu_value, s, tones.text) }

    /** The picture beside the value (on one cell: above it). Draw it with [EuGlyphs] in the accent. */
    fun glyph(bmp: Bitmap?) {
        hasGlyph = bmp != null
        if (bmp == null) { views.setViewVisibility(R.id.eu_glyph, View.GONE); return }
        views.setImageViewBitmap(R.id.eu_glyph, bmp)
        views.setViewVisibility(R.id.eu_glyph, View.VISIBLE)
    }

    /** A glyph from the family set, in the accent, at the size the face shows it. */
    fun glyph(g: EuGlyph, color: Int = tones.accent) = glyph(EuGlyphs.draw(g, (30 * density).toInt().coerceAtLeast(24), color))

    /** The sentence beside the value: two lines where there is height and every word fits its column (see [settle]), broken only between words. */
    fun side(s: CharSequence?) {
        if (tile) return
        sideText = s
        text(R.id.eu_side, s, tones.text)
    }

    /** One quiet line under the value — shown where the face has the height for it ([WidgetSize.detailFits]). */
    fun detail(s: CharSequence?) { if (!tile) { hasDetail = !s.isNullOrEmpty(); text(R.id.eu_detail, s, tones.muted) } }

    /** A drawn picture filling what is left (see [graphSize] for the pixels to draw). */
    fun graph(bmp: Bitmap?) {
        if (tile) return
        if (bmp == null) { views.setViewVisibility(R.id.eu_graph, View.GONE); return }
        hasBelow = true
        views.setImageViewBitmap(R.id.eu_graph, bmp)
        views.setViewVisibility(R.id.eu_graph, View.VISIBLE)
    }

    /** The pixels a graph gets when [usedDp] of the height is taken by the lines above it; null when it has no room. */
    fun graphSize(usedDp: Int): Pair<Int, Int>? {
        // 24 dp is the least a line and bars still read at; at 36 a face a few dp short of it (a three-row panel
        // in eumeter: some 103 dp inside, 27 left under the value) kept an empty band where its graph belongs.
        if (tile || size.h - usedDp < 24 || size.w < 100) return null
        return ((size.w - 24) * density).toInt().coerceIn(120, 1000) to ((size.h - usedDp) * density).toInt().coerceIn(40, 600)
    }

    /** Up to four tappable lines (as many as [WidgetSize.rows] says fit). */
    fun rows(items: List<Pair<CharSequence, PendingIntent?>>) {
        if (tile) return
        val ids = intArrayOf(R.id.eu_row1, R.id.eu_row2, R.id.eu_row3, R.id.eu_row4)
        ids.forEachIndexed { i, v ->
            val item = items.getOrNull(i)
            if (item != null) hasBelow = true
            text(v, item?.first, tones.text)
            item?.second?.let { views.setOnClickPendingIntent(v, it) }
        }
    }

    /** One thing to do, in the accent ("Sync now"). */
    fun action(s: CharSequence?, intent: PendingIntent?) {
        if (tile) return
        if (!s.isNullOrEmpty()) hasBelow = true
        text(R.id.eu_action, s, tones.accent)
        if (!s.isNullOrEmpty() && intent != null) views.setOnClickPendingIntent(R.id.eu_action, intent)
    }

    /** A tap anywhere else. */
    fun tap(intent: PendingIntent?) { if (intent != null) views.setOnClickPendingIntent(android.R.id.background, intent) }

    companion object {
        /** The size the host last reported for this widget (portrait: narrowest width, tallest height). */
        fun sizeOf(mgr: AppWidgetManager, id: Int): WidgetSize {
            val o = mgr.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            // A host that reports nothing yet: assume a launcher's 2×1.
            return WidgetSize(if (w > 0) w else 160, if (h > 0) h else 80)
        }

        /** Opens [activity] of this app with [extras] — distinct per [key] so two rows never share one intent. */
        fun open(ctx: Context, activity: Class<*>, key: Int = 0, extras: Intent.() -> Unit = {}): PendingIntent =
            PendingIntent.getActivity(
                ctx, key,
                Intent(ctx, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply(extras),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}

/**
 * A FAMILY WIDGET. Subclasses only [draw] what they know onto the face;
 * the rest — the tones, the size, redrawing on a resize, forgetting a
 * removed widget's tones, keeping file work off the main thread — is here.
 */
abstract class EuWidgetProvider : AppWidgetProvider() {

    /** Fill in [face] from what the app has kept. Runs off the main thread; must not touch a network. */
    abstract fun draw(ctx: Context, face: EuFace)

    /** The first widget of this kind was placed, or the last removed (start or stop what feeds it). */
    open fun onPlacedChanged(ctx: Context) {}

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = async { for (id in ids) render(ctx, mgr, id) }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) = async { render(ctx, mgr, id) }

    override fun onDeleted(ctx: Context, ids: IntArray) { for (id in ids) EuWidgetStore.forget(ctx, id) }

    override fun onEnabled(ctx: Context) = onPlacedChanged(ctx)

    override fun onDisabled(ctx: Context) = onPlacedChanged(ctx)

    private fun render(ctx: Context, mgr: AppWidgetManager, id: Int) {
        val face = EuFace(ctx, id, EuFace.sizeOf(mgr, id), EuWidgetStore.tones(ctx, id))
        runCatching { draw(ctx, face) }
        face.settle()
        mgr.updateAppWidget(id, face.views)
    }

    private fun async(work: () -> Unit) {
        val pending = goAsync()
        thread(name = "eu-widget") { try { work() } catch (e: Exception) { } finally { pending.finish() } }
    }
}

/** What an app does about its widgets from outside them. */
object EuWidgets {
    fun ids(ctx: Context, provider: Class<out AppWidgetProvider>): IntArray = runCatching {
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, provider))
    }.getOrDefault(IntArray(0))

    fun count(ctx: Context, provider: Class<out AppWidgetProvider>): Int = ids(ctx, provider).size

    /** Redraws every placed widget of [provider] from what the app has kept now. Cheap; call when the data moves. */
    fun refresh(ctx: Context, provider: Class<out AppWidgetProvider>) {
        val ids = ids(ctx, provider)
        if (ids.isEmpty()) return
        runCatching {
            ctx.sendBroadcast(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(ComponentName(ctx, provider))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }
    }

    /** Redraws the one widget [id], whichever of this app's providers it belongs to (after its tones changed). */
    fun refreshOne(ctx: Context, id: Int) {
        val provider = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.provider }.getOrNull() ?: return
        if (provider.packageName != ctx.packageName) return
        runCatching {
            ctx.sendBroadcast(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id)),
            )
        }
    }

    /** Can this phone's home app be asked to place a widget from inside the app? */
    fun canPin(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && runCatching { AppWidgetManager.getInstance(ctx).isRequestPinAppWidgetSupported }.getOrDefault(false)

    /** Asks the home app to place a widget of [provider] ("Add to the home screen"). */
    fun pin(ctx: Context, provider: Class<out AppWidgetProvider>): Boolean =
        Build.VERSION.SDK_INT >= 26 && runCatching {
            AppWidgetManager.getInstance(ctx).requestPinAppWidget(ComponentName(ctx, provider), null, null)
        }.getOrDefault(false)
}
