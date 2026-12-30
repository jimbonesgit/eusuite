package com.eumeter.euweather.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.euweather.Store
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.parseForecast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * THE TRAY'S SWITCH AND ITS REFRESH.
 *
 * On by default (Jim: "would be just lovely"), a switch in Settings ›
 * Units and appearance › Tray icon. While it is on and the tray stands,
 * closing the window leaves euweather running in the tray; off, closing
 * quits, as before. Kept with the store's settings (one properties object:
 * [deskEnv]), so a backup holds it too.
 *
 * LIGHT ON THE NETWORK, the app's own manners: only the HOME place (the one
 * the phone's widgets are about), only from the kept answer while it is
 * under an hour old (the window's "left open, looked at again about
 * hourly"), never again within ten minutes of a failed ask. Whatever the
 * window fetched for home is shown at once ([poke]). A fresh forecast goes
 * through the host like the window's, so rain and frost at home are now
 * told while euweather sits in the tray.
 */
/** Where the tray icon is, and Settings › Tray icon's words for it (one state, never two). */
enum class TrayShown(val words: String) {
    OFF("Off: closing the window quits"),
    STARTING("Starting…"),
    UP("In the top bar"),
    NO_TRAY("No tray on this desktop");

    companion object {
        fun of(s: com.eumeter.desk.FamilyTray.State): TrayShown = when (s) {
            com.eumeter.desk.FamilyTray.State.STARTING -> STARTING
            com.eumeter.desk.FamilyTray.State.UP -> UP
            com.eumeter.desk.FamilyTray.State.NO_TRAY -> NO_TRAY
        }
    }
}

object TrayRun {
    private const val KEY = "tray_on"
    private const val TOLD = "tray_told"
    /** The kept forecast older than this is asked for again. */
    const val RENEW_MS = 60 * 60_000L
    /** After a failed ask, not again for this long. */
    const val RETRY_MS = 10 * 60_000L
    /** The tray's figures are worked out again at least this often ("now" moves on). */
    const val LOOK_MS = 5 * 60_000L

    var on by mutableStateOf(deskEnv.prefs.getBoolean(KEY, true)); private set

    /** Where the icon is: ONE state for the icon and every word about it (eu-desk FamilyTray, live). */
    var shown by mutableStateOf(if (deskEnv.prefs.getBoolean(KEY, true)) TrayShown.STARTING else TrayShown.OFF)
    /** The icon is in the tray right now: closing the window leaves euweather there. */
    val up: Boolean get() = shown == TrayShown.UP
    /** Bumped when a forecast for home was kept (by the tray or the window): the panel reads it again. */
    var version by mutableIntStateOf(0); private set
    /** Why the last ask failed, until one succeeds. */
    var problem by mutableStateOf<String?>(null); private set
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun use(v: Boolean) {
        on = v
        if (!v) shown = TrayShown.OFF
        deskEnv.prefs.edit().putBoolean(KEY, v).apply()
        // starting hidden at login means nothing without the tray to start into
        if (!v && startsAtLogin) runCatching { startsAtLogin = false }
    }

    /** Something the tray shows changed (a forecast kept for home, a setting): look again now. */
    fun poke(fresh: Boolean = false) { if (fresh) { problem = null; version++ }; wake.trySend(Unit) }

    /** The first time the window closes into the tray, it is said (and never again). */
    fun firstClose(): Boolean {
        if (deskEnv.prefs.getBoolean(TOLD, false)) return false
        deskEnv.prefs.edit().putBoolean(TOLD, true).apply()
        return true
    }

    // ── Starting with the computer: the installed program, without its window. ──
    private val installed = File("/opt/euweather/bin/euweather")
    val canAutostart: Boolean get() = installed.canExecute()
    var startsAtLogin: Boolean
        get() = com.eumeter.desk.Autostart.isOn("euweather")
        set(v) = com.eumeter.desk.Autostart.set("euweather", "${installed.path} --hidden", v)

    /** Keeps [tray] showing home's weather until cancelled. */
    suspend fun run(tray: DeskTray, store: Store, host: DeskHost) {
        var lastTry = 0L
        var lastWhere = 0L
        while (true) {
            // The tray is about Here: where the computer is now is read before the figures are, no oftener than they are renewed.
            if (store.home?.here == true && store.hereFollows && host.locationAllowed() && System.currentTimeMillis() - lastWhere >= RENEW_MS) {
                lastWhere = System.currentTimeMillis()
                (withContext(Dispatchers.IO) { WhereHere().read() } as? WhereHere.Found)
                    ?.let { store.moveHere(com.eumeter.euweather.core.roundCoord(it.lat), com.eumeter.euweather.core.roundCoord(it.lon)) }
            }
            val p = store.home
            val src = store.source
            var f = p?.let { withContext(Dispatchers.IO) { store.cached(it, src) } }
            val now = System.currentTimeMillis()
            if (p != null && (f == null || now - f.fetchedAt >= RENEW_MS) && now - lastTry >= RETRY_MS) {
                lastTry = now
                try {
                    val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.forecastUrl(p, src)) }
                    val fresh = withContext(Dispatchers.Default) { parseForecast(json, System.currentTimeMillis(), src) }
                    // kept as the window keeps it; the host tells what is due and pokes (the panel reads again)
                    withContext(Dispatchers.IO) { store.keep(p, json, src); host.forecastKept(store, p, fresh) }
                    f = fresh
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = "Couldn't update: " + OpenMeteo.whyFailed(e)
                }
            }
            val v = TrayWords.view(p, f, store.units, src, host.is24Hour, System.currentTimeMillis(), problem)
            // (the bus, off the window's thread)
            withContext(Dispatchers.IO) { tray.show(v); tray.look() }
            withTimeoutOrNull(LOOK_MS) { wake.receive() }
        }
    }
}
