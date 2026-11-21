package com.eumeter.euhome

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.SurfaceControlViewHost
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * OTHER APPS' WIDGETS, HOSTED HERE (Jim, 2026-10-30: "actual home screen
 * widgets from other apps … at least currently playing music"; permissions
 * "thru euhome … prefer not in eumeter itself").
 *
 * euhome is the widget host: it holds the bindings (and Android's consent
 * for them), renders each widget off-screen, and hands eumeter a live
 * surface of it (SurfaceControlViewHost, Android 11+). Touches on that
 * surface go straight to the widget. eumeter itself holds no widget access.
 *
 * Over the HOME_SEAM signature seam, like the other providers:
 *  - "attach"  (id, width, height px, displayId, hostToken) → the surface
 *  - "resize"  (id, width, height px)
 *  - "detach"  (id, ticket) — eumeter stopped showing it; only the
 *    surface handed out under that ticket is let go (see Hosted.detach)
 *  - "delete"  (id) — the panel is gone; the binding is released
 *  - "touch"   (id, action, x, y, downTime, eventTime) — a touch on the
 *    widget, fed to it here. The embedded surface sits under eumeter's own
 *    window, so Android hands every touch to eumeter; without this the
 *    widget never heard one (2026-10-31: "taps don't seem to access them").
 */
class WidgetProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Bundle().apply { putString(KEY_ERROR, "Needs Android 11") }
        val id = extras?.getInt(KEY_ID, 0) ?: 0
        if (id == 0) return null
        // Touches don't wait for an answer: posted in order, returned at once.
        if (method == METHOD_TOUCH) {
            val e = extras!!
            Handler(Looper.getMainLooper()).post {
                Hosted.touch(id, e.getInt(KEY_ACTION), e.getFloat(KEY_X), e.getFloat(KEY_Y), e.getLong(KEY_DOWN_TIME), e.getLong(KEY_EVENT_TIME))
            }
            // Whether the widget is on show here at all: a touch for one this
            // process does not hold (it was ended and started anew) tells
            // eumeter its surface is dead, so it asks for a new one.
            return Bundle().apply { putBoolean(KEY_SHOWN, Hosted.isShown(id)) }
        }
        // The view work belongs on the main thread; the binder thread waits.
        return onMain {
            when (method) {
                METHOD_ATTACH -> Hosted.attach(
                    ctx, id,
                    extras!!.getInt(KEY_WIDTH), extras.getInt(KEY_HEIGHT),
                    extras.getInt(KEY_DISPLAY), extras.getBinder(KEY_TOKEN),
                    extras.getFloat(KEY_DENSITY, ctx.resources.displayMetrics.density),
                    extras.getInt(KEY_GROUND, 0),
                    extras.getString(KEY_TICKET),
                )
                METHOD_RESIZE -> { Hosted.resize(id, extras!!.getInt(KEY_WIDTH), extras.getInt(KEY_HEIGHT)); Bundle() }
                METHOD_DETACH -> { Hosted.detach(id, extras!!.getString(KEY_TICKET)); Bundle() }
                // Is this widget's surface still alive HERE? Android may end this process while eumeter is away;
                // the surfaces it had handed out die with it, and eumeter asks on its return so it can attach anew.
                METHOD_SHOWN -> Bundle().apply { putBoolean(KEY_SHOWN, Hosted.isShown(id)) }
                METHOD_DELETE -> { Hosted.detach(id); Hosted.host(ctx).deleteAppWidgetId(id); Bundle() }
                else -> null
            }
        }
    }

    private fun onMain(block: () -> Bundle?): Bundle? {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var out: Bundle? = null
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            out = runCatching(block).getOrElse { e -> Bundle().apply { putString(KEY_ERROR, e.message ?: e.javaClass.simpleName) } }
            done.countDown()
        }
        done.await(5, TimeUnit.SECONDS)
        return out
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.eumeter.euhome.widgets"
        const val METHOD_ATTACH = "attach"
        const val METHOD_RESIZE = "resize"
        const val METHOD_DETACH = "detach"
        const val METHOD_SHOWN = "shown"
        const val KEY_SHOWN = "shown"
        const val METHOD_DELETE = "delete"
        const val METHOD_TOUCH = "touch"
        const val KEY_ACTION = "action"
        const val KEY_X = "x"
        const val KEY_Y = "y"
        const val KEY_DOWN_TIME = "downTime"
        const val KEY_EVENT_TIME = "eventTime"
        const val KEY_ID = "id"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_DISPLAY = "display"
        const val KEY_TOKEN = "token"
        const val KEY_DENSITY = "density"
        /** The panel's colour (ARGB), painted where the widget is clear; 0 = none. */
        const val KEY_GROUND = "ground"
        /** eumeter's name for one attach; a detach carrying another ticket leaves the surface alone. */
        const val KEY_TICKET = "ticket"
        const val KEY_SURFACE = "surface"
        const val KEY_ERROR = "error"
    }
}

/** The one widget host and the widgets on show. Main thread only. */
internal object Hosted {
    private const val HOST_ID = 0x6575   // "eu"
    private var host: AppWidgetHost? = null
    private class Shown(val host: SurfaceControlViewHost, val ticket: String?)
    // Written on the main thread only; concurrent so a touch can ask isShown from its binder thread.
    private val shown = java.util.concurrent.ConcurrentHashMap<Int, Shown>()

    fun host(ctx: Context): AppWidgetHost =
        host ?: AppWidgetHost(ctx.applicationContext, HOST_ID).also {
            host = it
            // Updates reach this process only while it listens.
            runCatching { it.startListening() }
        }

    fun attach(ctx: Context, id: Int, w: Int, h: Int, displayId: Int, token: android.os.IBinder?, density: Float, ground: Int = 0, ticket: String? = null): Bundle {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Bundle()
        val info = AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)
            ?: return Bundle().apply { putString(WidgetProvider.KEY_ERROR, "This widget is no longer here") }
        detach(id)
        val app = ctx.applicationContext
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(displayId)
            ?: return Bundle().apply { putString(WidgetProvider.KEY_ERROR, "No display") }
        val view = host(app).createView(app, id, info)
        // The panel is the widget's frame: no launcher margin inside it, and
        // the panel's colour (not the bare surface's black) wherever the
        // widget itself is clear — round its corners, mostly.
        view.setPadding(0, 0, 0, 0)
        if (ground != 0) view.setBackgroundColor(ground)
        sizeOptions(view, id, w, h, density)
        val scvh = SurfaceControlViewHost(app, display, token)
        scvh.setView(view, w.coerceAtLeast(1), h.coerceAtLeast(1))
        shown[id] = Shown(scvh, ticket)
        return Bundle().apply { putParcelable(WidgetProvider.KEY_SURFACE, scvh.surfacePackage) }
    }

    fun resize(id: Int, w: Int, h: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val scvh = shown[id]?.host ?: return
        scvh.relayout(w.coerceAtLeast(1), h.coerceAtLeast(1))
        (scvh.view as? android.appwidget.AppWidgetHostView)?.let { v ->
            sizeOptions(v, id, w, h, v.resources.displayMetrics.density)
            v.requestLayout()
        }
    }

    /** A touch eumeter saw on the widget, in the widget's own pixels. */
    fun touch(id: Int, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val view = shown[id]?.host?.view ?: return
        val ev = android.view.MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        runCatching { view.dispatchTouchEvent(ev) }
        ev.recycle()
    }

    fun isShown(id: Int): Boolean = shown.containsKey(id)

    /** One widget this host holds a binding for: what euhome's page lists. */
    class Held(val id: Int, val app: String, val widget: String, val onShow: Boolean)

    /**
     * Every widget bound to euhome's host, newest binding last — each one
     * eumeter has a tile for, and any a tile left behind (a binding lost
     * between eumeter deleting a tile and telling euhome). Main thread.
     */
    fun held(ctx: Context): List<Held> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val mgr = AppWidgetManager.getInstance(ctx)
        val pm = ctx.packageManager
        return runCatching { host(ctx).appWidgetIds.toList() }.getOrDefault(emptyList()).map { id ->
            val info = mgr.getAppWidgetInfo(id)
            val app = info?.provider?.packageName?.let { p ->
                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
            } ?: "An app no longer here"
            val widget = info?.let { runCatching { it.loadLabel(pm) }.getOrNull() } ?: ""
            Held(id, app, widget, isShown(id))
        }
    }

    /**
     * RELEASE one binding from euhome's page: its surface is let go and the
     * binding deleted — exactly what eumeter's "delete" asks when a tile goes.
     * A tile still showing it then hears "This widget is no longer here" on
     * its next look and shows that, its plain widget-gone state. Main thread.
     */
    fun release(ctx: Context, id: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        detach(id)
        runCatching { host(ctx).deleteAppWidgetId(id) }
    }

    /**
     * Let widget [id]'s surface go. With a [ticket], only the surface handed
     * out under that same ticket: eumeter's calls are not ordered across its
     * views, so a view that has just left the screen could say "detach"
     * AFTER the view replacing it (the same widget, a new attach) had its
     * surface — and that live surface was released, leaving a black box that
     * no touch reached until eumeter was left and come back to (2026-11-19).
     * No ticket (an older eumeter, a delete, a new attach): whatever is there.
     */
    fun detach(id: Int, ticket: String? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = shown[id] ?: return
        if (ticket != null && now.ticket != ticket) return
        shown.remove(id)
        now.host.release()
    }

    /**
     * The size the widget lays itself out for, in dp, as a launcher reports
     * it — min/max AND the sizes list, all filled in. An empty options
     * bundle left providers reading 0×0 for min/max, choosing a layout for
     * the wrong size, which the host then stretched (2026-10-31: "resizing
     * them gets hella distorted").
     */
    private fun sizeOptions(view: android.appwidget.AppWidgetHostView, id: Int, w: Int, h: Int, density: Float) {
        // THE TRUE SIZE. updateAppWidgetSize takes the launcher's default widget margin (8 dp a side) off whatever
        // it is given before it tells the provider — but here the widget fills its panel with no such margin
        // (attach sets the padding to 0), so the margin is added back first. Without this a widget was told it
        // was 16 dp smaller each way than it is, and euweather's graph widget, 108 dp tall in a three-row panel,
        // believed it had 92 and left its graph out (2026-11-17, emulator).
        val pad = runCatching { android.appwidget.AppWidgetHostView.getDefaultPaddingForWidget(view.context, view.appWidgetInfo?.provider, null) }.getOrNull()
        val wd = ((w + (pad?.let { it.left + it.right } ?: 0)) / density).toInt().coerceAtLeast(1)
        val hd = ((h + (pad?.let { it.top + it.bottom } ?: 0)) / density).toInt().coerceAtLeast(1)
        val opts = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wd)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hd)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wd)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hd)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.updateAppWidgetSize(opts, listOf(SizeF(wd.toFloat(), hd.toFloat())))
        else @Suppress("DEPRECATION") view.updateAppWidgetSize(opts, wd, hd, wd, hd)
    }
}
