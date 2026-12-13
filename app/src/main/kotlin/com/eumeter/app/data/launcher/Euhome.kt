package com.eumeter.app.data.launcher

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * EUHOME (was eulock; renamed — label, module, seam, authorities — while
 * the applicationId stays com.eumeter.eulock so it is the SAME app to
 * Android; James, 2026-10-29), from eumeter's side. Locking the
 * screen and opening the power menu need an accessibility service, and eumeter will never hold one
 * (James, 2026-10-28: "goes against the whole app"). euhome is the
 * separate, tiny app that does — the only thing it does — and eumeter
 * asks it through the signature-level HOME_SEAM broadcast, the same seam
 * it has with eusync. Nothing here is a permission a person is asked for.
 *
 * Not installed: the widget says so. Installed but its service off:
 * euhome's own screen opens (eumeter is in the foreground, so it may),
 * which is one tap from the system switch.
 */
object Euhome {
    /** The applicationId is still com.eumeter.eulock — the SAME APP, renamed
     *  (James, 2026-10-29), so every access already granted keeps standing;
     *  its two services keep their old class names for the same reason. The
     *  seam's authorities and actions are euhome's. */
    const val PACKAGE = "com.eumeter.eulock"
    private const val AUTHORITY_BASE = "com.eumeter.euhome"
    private const val SERVICE = "$PACKAGE/com.eumeter.eulock.LockService"
    const val ACTION_LOCK = "com.eumeter.euhome.action.LOCK"
    const val ACTION_POWER = "com.eumeter.euhome.action.POWER"
    const val ACTION_NOTIFICATIONS = "com.eumeter.euhome.action.NOTIFICATIONS"
    const val ACTION_CLOSE_SHADE = "com.eumeter.euhome.action.CLOSE_SHADE"

    fun installed(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0); true
    }.getOrDefault(false)

    /** Its accessibility service is switched on (world-readable setting). */
    fun serviceOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        list.split(':').any { it.equals(SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** Open euhome's own screen (install hint or its on/off switch). */
    fun open(context: Context): Boolean = runCatching {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    fun lock(context: Context): Boolean = ask(context, ACTION_LOCK)

    /** Is eumeter set up as the phone's home screen (the HomeLauncher alias on)? */
    fun launcherMode(context: Context): Boolean = runCatching {
        context.packageManager.getComponentEnabledSetting(
            android.content.ComponentName(context, "com.eumeter.app.HomeLauncher"),
        ) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }.getOrDefault(false)

    /**
     * Is eumeter the home screen RIGHT NOW — the one the Home key opens?
     * The alias being on only says it is offered in the chooser; a person
     * who switched it on and kept their old launcher still leaves eumeter
     * with Back. The home-screen behaviours (Back does nothing on the bare
     * home, double-tap locks) want this, not [launcherMode].
     */
    fun isDefaultHome(context: Context): Boolean = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == context.packageName
    }.getOrDefault(false)
    fun power(context: Context): Boolean = ask(context, ACTION_POWER)

    // ── NOTIFICATION PRESENCE (James, 2026-10-29) — read over the seam from
    // euhome's provider: which packages have a notification, never what.
    val NOTIFS_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.notifs/packages")
    private const val NOTIF_SERVICE = "$PACKAGE/com.eumeter.eulock.NotifService"

    /** Has euhome been granted notification access? (world-readable setting) */
    fun notifAccessOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        list.split(':').any { it.equals(NOTIF_SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** The packages with a notification right now; empty when euhome is
     *  absent, off, or unreachable. Never throws. */
    fun notifPackages(context: Context, ask: Boolean = true): Set<String> = runCatching {
        // Ask the listener to look again first (or to get itself bound),
        // so a read never trusts a stale set from a dropped listener.
        if (ask) runCatching { context.contentResolver.call(NOTIFS_URI, "refresh", null, null) }
        context.contentResolver.query(NOTIFS_URI, null, null, null, null)?.use { c ->
            val out = HashSet<String>()
            while (c.moveToNext()) c.getString(0)?.let { out += it }
            out
        } ?: emptySet()
    }.getOrDefault(emptySet())
    /** euhome's own account of its listener: granted, bound, and how many
     *  apps it counts — for the Settings row, so a missing dot can be placed
     *  without a debugger. Null when euhome cannot be asked. */
    data class NotifState(val enabled: Boolean, val connected: Boolean, val count: Int)
    fun notifState(context: Context): NotifState? = runCatching {
        val b = context.contentResolver.call(NOTIFS_URI, "refresh", null, null) ?: return null
        NotifState(b.getBoolean("enabled"), b.getBoolean("connected"), b.getInt("count"))
    }.getOrNull()

    // ── THE SHADE'S SWITCHES (James, 2026-11-03) — the ones that take a
    // permission to read (Wi-Fi, Bluetooth, NFC, mobile data) are read by
    // euhome, which holds it; eumeter holds none.
    val QUICK_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.quick")

    /** What euhome could read, keyed "wifi", "bluetooth", "nfc", "data";
     *  empty when euhome is absent or unreachable. Never throws. */
    fun quickState(context: Context): Map<String, Boolean> = runCatching {
        val b = context.contentResolver.call(QUICK_URI, "state", null, null) ?: return emptyMap()
        b.keySet().associateWith { b.getBoolean(it) }
    }.getOrDefault(emptyMap())

    /** Wi-Fi's signal 0..4 while it is the connected network, as euhome reads it for eumeter's
     *  own status bar (OwnStatusBar; eumeter holds no network permission). Null: not connected,
     *  euhome absent or older. Off the main thread. */
    fun barWifi(context: Context): Int? = runCatching {
        if (!installed(context)) return null
        context.contentResolver.call(QUICK_URI, "bar", null, null)?.takeIf { it.containsKey("wifi") }?.getInt("wifi")
    }.getOrNull()

    /** A switch flipped through euhome: [done], or the grant it still
     *  [need]s ("bluetooth" | "dnd" | "settings" | "service"). */
    class QuickResult(val done: Boolean, val need: String?)

    /** Flip "bluetooth" or "dnd" through euhome (James, 2026-11-07: "tap to
     *  turn on off"). Null = euhome absent, or too old to know how. */
    fun quickSwitch(context: Context, key: String): QuickResult? = quickCall(context, "switch", key, null)

    /** The screen brightness, 0..255, set through euhome; adaptive brightness is left as it was. Null as above. */
    fun setBrightness(context: Context, value: Int): QuickResult? =
        quickCall(context, "brightness", null, android.os.Bundle().apply { putInt("value", value) })

    /** Which quick-settings grants euhome holds: "bluetooth", "dnd", "settings", "service". */
    fun quickGrants(context: Context): Map<String, Boolean> = runCatching {
        val b = context.contentResolver.call(QUICK_URI, "grants", null, null) ?: return emptyMap()
        b.keySet().associateWith { b.getBoolean(it) }
    }.getOrDefault(emptyMap())

    private fun quickCall(context: Context, method: String, arg: String?, extras: android.os.Bundle?): QuickResult? = runCatching {
        if (!installed(context)) return null
        val b = context.contentResolver.call(QUICK_URI, method, arg, extras) ?: return null
        QuickResult(b.getBoolean("done", false), b.getString("need"))
    }.getOrNull()

    /** Send the person to euhome for ONE grant: its screen jumps to that switch. */
    fun askQuickGrant(context: Context, need: String): Boolean = runCatching {
        context.startActivity(
            Intent().setClassName(PACKAGE, "com.eumeter.euhome.MainActivity")
                .putExtra("com.eumeter.euhome.ASK", need).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    // ── PHONE USE (James, 2026-10-29) — Android's usage access lives in
    // euhome; eumeter asks its provider for closed stretches and unlocks.
    val USAGE_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.usage/stretches")

    /** Has euhome been granted usage access? False when it cannot be asked. */
    fun usageAccessOn(context: Context): Boolean = runCatching {
        context.contentResolver.call(USAGE_URI, "state", null, null)?.getBoolean("usage") ?: false
    }.getOrDefault(false)

    /** One closed stretch (or an unlock: start == end), as euhome read it. */
    data class Stretch(val kind: String, val pkg: String, val start: Long, val end: Long)

    /** The stretches and unlocks between [from] and [to]; empty when euhome
     *  is absent, its access off, or unreachable. Never throws. */
    fun usage(context: Context, from: Long, to: Long): List<Stretch> = runCatching {
        val uri = USAGE_URI.buildUpon().appendQueryParameter("from", from.toString()).appendQueryParameter("to", to.toString()).build()
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val out = ArrayList<Stretch>(c.count)
            while (c.moveToNext()) out += Stretch(c.getString(0), c.getString(1) ?: "", c.getLong(2), c.getLong(3))
            out
        } ?: emptyList()
    }.getOrDefault(emptyList())

    // ── OTHER APPS' WIDGETS (James, 2026-10-30) — euhome hosts them and
    // hands back a live surface; eumeter holds no widget access itself.
    private val WIDGETS_URI: android.net.Uri = android.net.Uri.parse("content://$AUTHORITY_BASE.widgets")

    /** euhome's widget picker; its result carries the widget for a panel. */
    fun widgetPickIntent(): Intent = Intent().setClassName(PACKAGE, "com.eumeter.euhome.WidgetPickActivity")
    const val EXTRA_WIDGET_ID = "com.eumeter.euhome.widget.ID"
    const val EXTRA_WIDGET_PROVIDER = "com.eumeter.euhome.widget.PROVIDER"
    const val EXTRA_WIDGET_PACKAGE = "com.eumeter.euhome.widget.PACKAGE"
    const val EXTRA_WIDGET_LABEL = "com.eumeter.euhome.widget.LABEL"
    /** The widget's size in launcher cells (a four-column home); 0 when euhome is older or it is unknown. */
    const val EXTRA_WIDGET_CELLS_W = "com.eumeter.euhome.widget.CELLS_W"
    const val EXTRA_WIDGET_CELLS_H = "com.eumeter.euhome.widget.CELLS_H"

    /** euhome binding ONE named provider ("pkg/.Cls") with no list: an app's
     *  own "Add to the home screen" (PinWidgetActivity). Same result as a pick. */
    fun widgetPinIntent(provider: String): Intent = widgetPickIntent().putExtra("com.eumeter.euhome.widget.DIRECT", provider)

    /** A hosted widget's OWN set-up screen (its colours, what it shows), opened again through its host. */
    fun widgetConfigureIntent(id: Int): Intent = widgetPickIntent().putExtra("com.eumeter.euhome.widget.CONFIGURE", id)

    /**
     * THE WIDGET LANE: every attach, resize, look and detach of a hosted
     * widget goes to euhome through this one thread, in the order asked.
     * They used to go out on whatever IO thread came free, so a view leaving
     * the screen could have its detach arrive after the attach of the view
     * replacing it — releasing the new, live surface (2026-11-19). Callers
     * hand work to it AT THE MOMENT they decide (a launch on this
     * dispatcher queues at once), never via another thread first.
     */
    val widgetLane: kotlinx.coroutines.CoroutineDispatcher =
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "euhome-widgets").apply { isDaemon = true } }
            .asCoroutineDispatcher()

    /** Asks euhome for widget [id]'s live surface at [w]×[h] px, embedded
     *  under [hostToken] on [displayId]. On [widgetLane]. Null + reason
     *  when it cannot be had. [ticket] names this attach; the matching
     *  detach passes it back, and euhome lets go of nothing else. */
    fun attachWidget(context: Context, id: Int, w: Int, h: Int, displayId: Int, hostToken: android.os.IBinder?, density: Float, ground: Int = 0, ticket: String? = null): Pair<android.os.Parcelable?, String?> =
        runCatching {
            val out = context.contentResolver.call(WIDGETS_URI, "attach", null, android.os.Bundle().apply {
                putInt("id", id); putInt("width", w); putInt("height", h)
                putInt("display", displayId); putBinder("token", hostToken); putFloat("density", density)
                putInt("ground", ground); ticket?.let { putString("ticket", it) }
            })
            @Suppress("DEPRECATION")
            (out?.getParcelable<android.os.Parcelable>("surface")) to out?.getString("error")
        }.getOrElse { null to (it.message ?: "euhome could not be reached") }

    // WHILE A LIVE WIDGET IS ON SHOW, EUHOME STAYS AWAKE. A call to it lasts
    // a moment; after it euhome is a cached process again, and Android
    // freezes those within seconds — with its widgets still drawn on this
    // home. Frozen, it hears no widget update, and the system's own events
    // for the embedded surface go unanswered until Android declares euhome
    // "not responding" (seen on the emulator, 2026-11-17: "ANR in
    // Embedded{…HomeLauncher}"). Only someone who gave euhome no other
    // access met this: a notification or accessibility grant keeps it bound
    // by the system. An open connection to its widget provider ties its
    // standing to eumeter's instead: awake while eumeter is in front, at
    // rest when eumeter is. Unstable, so euhome dying never takes eumeter
    // with it.
    private var widgetHold: android.content.ContentProviderClient? = null
    private var widgetHolds = 0

    @Synchronized
    fun holdWidgets(context: Context) {
        if (widgetHolds++ == 0) widgetHold = runCatching {
            context.applicationContext.contentResolver.acquireUnstableContentProviderClient(WIDGETS_URI)
        }.getOrNull()
    }

    @Synchronized
    fun releaseWidgets() {
        if (widgetHolds > 0 && --widgetHolds == 0) { runCatching { widgetHold?.close() }; widgetHold = null }
    }

    /** Does euhome still hold the live surface of widget [id]? Null when it cannot say (an older euhome, or unreachable). */
    fun widgetShown(context: Context, id: Int): Boolean? = runCatching {
        context.contentResolver.call(WIDGETS_URI, "shown", null, android.os.Bundle().apply { putInt("id", id) })
            ?.takeIf { it.containsKey("shown") }?.getBoolean("shown")
    }.getOrNull()

    fun resizeWidget(context: Context, id: Int, w: Int, h: Int) {
        runCatching { context.contentResolver.call(WIDGETS_URI, "resize", null, android.os.Bundle().apply { putInt("id", id); putInt("width", w); putInt("height", h) }) }
    }

    /** Touches go out one at a time, in order, never on the main thread. */
    private val touchLane = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** A touch on a live widget, handed to euhome to feed it (its surface
     *  sits under eumeter's window, so Android gives eumeter every touch). */
    /** [onDead]: called (on the touch lane) when euhome answers that it does
     *  not hold this widget at all — its surface here is dead. An older
     *  euhome does not say; then nothing is called. */
    fun touchWidget(context: Context, id: Int, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long, onDead: (() -> Unit)? = null) {
        val app = context.applicationContext
        touchLane.execute {
            runCatching {
                val out = app.contentResolver.call(WIDGETS_URI, "touch", null, android.os.Bundle().apply {
                    putInt("id", id); putInt("action", action); putFloat("x", x); putFloat("y", y)
                    putLong("downTime", downTime); putLong("eventTime", eventTime)
                })
                if (onDead != null && out != null && out.containsKey("shown") && !out.getBoolean("shown")) onDead()
            }
        }
    }

    /** On [widgetLane]. [ticket]: the one its attach got (null = whatever euhome holds). */
    fun detachWidget(context: Context, id: Int, ticket: String? = null) {
        runCatching { context.contentResolver.call(WIDGETS_URI, "detach", null, android.os.Bundle().apply {
            putInt("id", id); ticket?.let { putString("ticket", it) }
        }) }
    }

    // ── APP BLOCKING (docs/ROUTINES.md §8) — a routine's Block apps step,
    // carried out and kept by euhome over the family seam (eu-common
    // AppBlocks). eumeter holds no access for it; euhome's own switch is
    // a separate accessibility service, asked for only when the person
    // adds a Block apps step.
    private const val BLOCK_SERVICE = "$PACKAGE/com.eumeter.euhome.BlockService"

    /** euhome's App blocking switch is on (world-readable setting). */
    fun blockingOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        list.split(':').any { it.equals(BLOCK_SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    // ── HIDE THE CLOCK IN OTHER APPS (docs/ROUTINES.md §11.4; James,
    // 2026-11-22) — euhome's third, separate accessibility service draws a
    // cover over the system's clock. eumeter only reads whether it is on.
    private const val CLOCK_SERVICE = "$PACKAGE/com.eumeter.euhome.ClockCoverService"

    /** euhome's "Hide the clock" switch is on (world-readable setting). */
    fun clockCoverOn(context: Context): Boolean = runCatching {
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        list.split(':').any { it.equals(CLOCK_SERVICE, ignoreCase = true) }
    }.getOrDefault(false)

    /** What euhome made of a block: null = euhome absent, too old, or unreachable. Off the main thread. */
    fun startBlock(context: Context, b: com.eumeter.common.AppBlocks.Block): android.os.Bundle? =
        com.eumeter.seam.EuSeam.call(context, com.eumeter.common.EuApps.EUHOME, com.eumeter.common.AppBlocks.OP_START,
            com.eumeter.common.AppBlocks.toJson(b).toString(), timeoutMs = 4_000)

    /**
     * END A GENTLE BLOCK, THE WAY EUHOME ENDS IT (James, 2026-12-07, H4):
     * eumeter no longer ends one at once. This opens euhome's page on the
     * running blocks with that block's own ask up ("End … now?", its action
     * waiting out the same pause as "Open anyway"): the very thing End on
     * the block's notification does, so there is one behaviour and one
     * piece of code for it (euhome's EndGentleAsk). A firm block has no End
     * in eumeter and is not touched. False when euhome's page didn't open.
     */
    fun askEndBlock(context: Context, id: String): Boolean = runCatching {
        context.startActivity(
            Intent().setClassName(PACKAGE, "com.eumeter.euhome.MainActivity")
                .putExtra("com.eumeter.euhome.ASK", "blocks").putExtra("com.eumeter.euhome.END", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /** The blocks running now, as euhome keeps them; empty when it can't be asked. Off the main thread. */
    fun blocks(context: Context): List<com.eumeter.common.AppBlocks.Block> =
        com.eumeter.common.AppBlocks.parseList(
            com.eumeter.seam.EuSeam.call(context, com.eumeter.common.EuApps.EUHOME, com.eumeter.common.AppBlocks.OP_STATE)?.getString("blocks"),
        )

    /**
     * LET THROUGH (docs/ROUTINES.md §8.6): the groups and people a block may
     * let through, as euhome offers them — names and keys only; eumeter holds
     * no contacts access. Null when euhome can't be asked. Off the main thread.
     */
    fun people(context: Context): com.eumeter.common.LetThrough.Offer? =
        com.eumeter.common.LetThrough.Offer.parse(
            com.eumeter.seam.EuSeam.call(context, com.eumeter.common.EuApps.EUHOME, com.eumeter.common.LetThrough.OP_PEOPLE, timeoutMs = 4_000)?.getString("offer"),
        )

    /**
     * WHERE TO GO FOR BLOCKING: euhome's own page, at its App blocking
     * section (one tap from Android's switch, explained there); without
     * euhome, a way to get it — the phone's own choice of store, never
     * forced (feedback: never force family apps).
     */
    fun setUpBlocking(context: Context) {
        if (installed(context)) { askQuickGrant(context, "block"); return }
        val store = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$PACKAGE"))
        val ok = runCatching {
            context.startActivity(Intent.createChooser(store, "Get euhome").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
        if (!ok) Toast.makeText(context, "euhome isn't on this phone. It installs beside eumeter, from the same place eumeter came from.", Toast.LENGTH_LONG).show()
    }

    /** The notification shade — a launcher's swipe-down (James, 2026-10-28). */
    fun notifications(context: Context): Boolean = ask(context, ACTION_NOTIFICATIONS)

    /** The shade back up — a pull taken back within the same press. */
    fun closeShade(context: Context): Boolean = ask(context, ACTION_CLOSE_SHADE)

    private fun ask(context: Context, action: String): Boolean {
        if (!installed(context)) {
            Toast.makeText(context, "This needs euhome — the small separate app that holds the home-screen accesses", Toast.LENGTH_LONG).show()
            return false
        }
        if (!serviceOn(context)) {
            Toast.makeText(context, "Switch euhome on first", Toast.LENGTH_SHORT).show()
            open(context)
            return false
        }
        return runCatching {
            context.sendBroadcast(
                Intent(action).setPackage(PACKAGE).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
            )
            true
        }.getOrDefault(false)
    }
}
