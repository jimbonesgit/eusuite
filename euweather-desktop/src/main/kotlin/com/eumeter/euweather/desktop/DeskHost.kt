package com.eumeter.euweather.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.euweather.Store
import com.eumeter.euweather.WeatherHost
import com.eumeter.euweather.clockText
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.alertsDue
import java.io.File
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * THE COMPUTER UNDER THE SHARED SCREENS (euweather/shared/Host.kt). What
 * the phone does with Android, done here the desktop's way or not at all:
 *
 *  - Back is Escape ([DeskBack]); pages are turned by the marks in the bar
 *    and Ctrl+PageUp / Ctrl+PageDown (Main.kt).
 *  - Location: "Use my location" and "Here" as on the phone since 2026-12-30
 *    (Jim, travelling, wants the weather where they are first), read from the
 *    system's own location service ([WhereHere]) and only once it was pressed.
 *    Until then the pages are Explore · the saved places · Find a place · Add a
 *    place (shared/Screen.kt `pageIds`; Jim, 2026-12-04).
 *  - No map: the phone's is a WebView over eumaps' base; Explore opens on the
 *    radar round any place (shared/RadarView.kt), drawn by euweather itself.
 *  - Telling (rain, frost, a condition's window) is worked out from each
 *    fresh forecast while euweather runs and said with the desktop's own
 *    notifications (native chrome). There is no refresh while it is closed.
 *  - A table is saved through the system's own save dialog; there is no
 *    share sheet.
 */
class DeskHost(private val back: DeskBack, private val store: Store? = null) : WeatherHost {
    override val device = "computer"
    override val pointer = true
    private val system24 = is24HourHere()
    /** The locale's own clock, unless the person chose one in euweather (Settings › Units). */
    override val is24Hour: Boolean get() = store?.h24(system24) ?: system24
    override val background = false
    override val canLocate = WhereHere.present
    override val hasMap = false
    override val canShare = false

    /** "Use my location" was pressed here, and the computer has not said no since. */
    override fun locationAllowed() = canLocate && deskEnv.prefs.getBoolean(LOCATE, false)
    override fun locate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit) {
        Thread({
            val a = WhereHere().read()
            javax.swing.SwingUtilities.invokeLater {
                when (a) {
                    is WhereHere.Found -> onFound(a.lat, a.lon)
                    is WhereHere.No -> { if (a.off) allow(false); onFail(a.words) }
                }
            }
        }, "euweather-where").apply { isDaemon = true }.start()
    }
    @Composable override fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit =
        { allow(true); locate(onFound, onFail) }
    private fun allow(v: Boolean) = deskEnv.prefs.edit().putBoolean(LOCATE, v).apply()

    /** Nothing to ask for here: the desktop's notifications need no permission, and the next fresh forecast tells. */
    @Composable override fun rememberTelling(onAnswered: () -> Unit): () -> Unit = remember { {} }
    override fun arm() = Unit
    override fun notificationsBlocked() = false

    override fun forecastKept(store: Store, place: Place, f: Forecast) {
        // Notices are about the HOME place (Places chooses it), whichever page is being looked at.
        if (place.page == store.home?.page) { DeskTelling.tell(store, f, is24Hour); TrayRun.poke(fresh = true) }
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = back.Register(enabled, onBack)

    /** eusync desktop carries every family app's carry folder it finds (its DeskSuite); it only has to be installed. */
    override fun carrierPresent(): Boolean = File("/opt/eusync/bin/eusync").exists()
    override fun eumeterPresent(): Boolean = File("/opt/eumeter/bin/eumeter").exists()

    @Composable override fun PlaceMenuItems(place: Place, close: () -> Unit) = Unit
    @Composable override fun HistoryFollow(store: Store) = Unit
    override val hasWidgets = true
    override val widgetsTitle = "Tray icon and startup"
    override val widgetsWords = "startup open in background tray top bar panel indicator background menu start with the computer login autostart"

    /** Settings › Units and appearance › Tray icon: the desktop's answer to the phone's widgets (TrayRun). */
    @Composable override fun WidgetsFold() {
        val on = TrayRun.on
        // Starting with the computer stands open, not inside the fold: it was looked for and not found there (Jim, 2026-12-30).
        var atLogin by remember(on) { androidx.compose.runtime.mutableStateOf(TrayRun.startsAtLogin) }
        if (TrayRun.canAutostart) com.eumeter.euweather.SwitchRow("Start with the computer, in the tray", atLogin) { v ->
            if (v && !on) TrayRun.use(true)   // (started without a window, it needs the tray to be seen in)
            runCatching { TrayRun.startsAtLogin = v }
            atLogin = TrayRun.startsAtLogin
        } else com.eumeter.euweather.Note("Starting with the computer is for the installed euweather.")
        // one state for the icon and these words, as it changes (TrayRun.shown, from the bus)
        com.eumeter.euweather.Fold("Tray icon", TrayRun.shown.words, key = "more-tray") {
            com.eumeter.euweather.SwitchRow("Weather in the tray", on) { TrayRun.use(it) }
            com.eumeter.euweather.Note("euweather's mark and the temperature at your home place (Places chooses it), beside the clock. Click it for " +
                "today's graph, now, the sentence, today and the next hours, and where the figures come from; double-click it (on GNOME) for the graph " +
                "straight away. While it is on, closing the window " +
                "leaves euweather in the tray (Quit is in its menu) and the forecast is renewed about hourly, so rain and frost at home are " +
                "notified then too. Off, closing the window quits.")
            if (on) {
                if (TrayRun.shown == TrayShown.NO_TRAY) com.eumeter.euweather.Note("No tray on this desktop: nothing here shows indicator icons (on GNOME, the AppIndicator extension draws them), so closing the window quits. The icon comes by itself as soon as there is one.")
            }
        }
    }
    @Composable override fun ExploreMap(store: Store, place: Place, shown: Forecast?, onOpen: (Place) -> Unit, onClimate: (Place) -> Unit) = Unit

    /** A radar tile: Skia reads the PNG. */
    override fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
        runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    override fun shareCsv(title: String, csv: String): String? = "There's no share sheet on this computer: save it as a file, or copy it."

    @Composable override fun rememberCsvSave(said: (String) -> Unit): (name: String, csv: () -> String) -> Unit =
        remember { { name, csv -> saveCsv(name, csv)?.let(said) } }

    /** The system's own save dialog (native chrome), then a safe write; the word to show, or null when cancelled. */
    private fun saveCsv(name: String, csv: () -> String): String? {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Save the table", java.awt.FileDialog.SAVE)
        d.file = name
        d.isVisible = true
        val chosen = d.file ?: return null
        val f = File(d.directory ?: return null, if (chosen.endsWith(".csv")) chosen else "$chosen.csv")
        return runCatching { SafeFile.writeText(f, csv()); "Saved." }.getOrElse { "Couldn't save: ${it.message}" }
    }

    companion object {
        /** Kept once "Use my location" was pressed on this computer. */
        const val LOCATE = "locate_allowed"

        /** Does this computer show its times on a 24-hour clock? What its own clock is set to (GNOME), else the locale's short time. Not the language first: English (United States) is spoken by computers everywhere. */
        fun is24HourHere(locale: Locale = Locale.getDefault(), clock: () -> String? = ::clockFormat): Boolean = clock()?.let { "24h" in it } ?: runCatching {
            val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale)
            'H' in pattern || 'k' in pattern
        }.getOrDefault(true)

        private fun clockFormat(): String? = runCatching {
            val p = ProcessBuilder("gsettings", "get", "org.gnome.desktop.interface", "clock-format").redirectErrorStream(false).start()
            if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); null } else p.inputStream.bufferedReader().readText().trim().takeIf { it.contains("12h") || it.contains("24h") }
        }.getOrNull()
    }
}

/** Back on the computer: the family's own (eu-look/desktop DeskBack: Escape, Alt+Left, the mouse's back button). */
typealias DeskBack = com.eumeter.look.desk.DeskBack

/**
 * TELLING ON THE DESKTOP: what is due ([alertsDue], the phone's very rule)
 * from the forecast just kept, each event once (Store.told / markTold, the
 * phone's memory of it), said by the system's own notification.
 */
object DeskTelling {
    /** Something was told (at that time): the orb on euweather's tab while it is lent (docs/SHARED_TABS.md §16). */
    @Volatile var onTold: (Long) -> Unit = {}

    fun tell(store: Store, f: Forecast, h24: Boolean) {
        if (!store.anyTelling) return
        val nowF = f.indexAt(System.currentTimeMillis())
        if (nowF.isNaN()) return
        val due = alertsDue(f, nowF.toInt(), store.tellRain, store.tellFrost, store.conditions, store.units) { clockText(it.hour, it.minute, h24) }
            .filterNot { store.told(it) }
        val place = store.home?.name.orEmpty()
        for (a in due) {
            DeskNotify.post(a.title, listOf(a.text.trimEnd('.'), place).filter { it.isNotBlank() }.joinToString(" · "))
            store.markTold(a)
            // eumeter's routines may start on a notice (docs/ROUTINES.md §11.1b): told only when one uses it, off this thread
            runCatching { com.eumeter.desk.DeskTriggers.fire(com.eumeter.euweather.core.WeatherTriggerOffers.fire(a, System.currentTimeMillis())) }
        }
        if (due.isNotEmpty()) runCatching { onTold(System.currentTimeMillis()) }
    }
}

/**
 * The system's own notification — native chrome, native do-not-disturb.
 * Straight to the session bus with gdbus, named euweather (as eutime's
 * DeskNotify); notify-send if gdbus isn't there; quietly nothing otherwise.
 */
object DeskNotify {
    /** Through the family's one sender (eu-desk FamilyNotify): it carries the glowing orb, as every family app's does. */
    fun post(title: String, body: String) = com.eumeter.desk.FamilyNotify.post("euweather", title, body)
}
