package com.eumeter.euweather

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Place

/**
 * WHAT THE PLATFORM GIVES THE SHARED SCREENS (euweather/shared/, compiled by
 * the phone module and by euweather-desktop — one set of files, two
 * toolchains, the way eutime's shared/ is). Everything here is something
 * only one platform can do, or does its own way: the phone's location,
 * permissions, widgets, the map's WebView and share sheet; the desktop's
 * Escape key and save dialog. The screens ask; they never fork.
 *
 * Provided once at the root ([LocalHost]): the phone's PhoneHost
 * (MainActivity), the desktop's DeskHost (euweather-desktop).
 */
interface WeatherHost {
    /** What this device is called in the screens' sentences: "phone" or "computer". */
    val device: String

    /** Used with a mouse and keys (the desktop): the page marks in the bar are clicked to turn to a page. */
    val pointer: Boolean

    /** Times as 14:05 (true) or 2:05 pm. */
    val is24Hour: Boolean

    /** Is there a refresh while euweather is closed (the phone's job)? On the desktop, only while it runs. */
    val background: Boolean

    /** Can this device say where it is ("Use my location", "Here")? */
    val canLocate: Boolean

    /** Has "Use my location" been allowed? (Only then is the position ever read.) */
    fun locationAllowed(): Boolean

    /** Reads the position once (the phone's freshest fix, or asks for one). */
    fun locate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit)

    /** "Use my location": asks for the means the moment it is tapped (never before), then reads the position. */
    @Composable fun rememberLocate(onFound: (Double, Double) -> Unit, onFail: (String) -> Unit): () -> Unit

    /** Something has just been asked to be told: the moment to ask for the means (notifications) and to arm the refresh. */
    @Composable fun rememberTelling(onAnswered: () -> Unit): () -> Unit

    /** Starts or stops the refresh while closed to match what is wanted now. Cheap; call freely. */
    fun arm()

    /** Is telling wanted but notifications are off for euweather? */
    fun notificationsBlocked(): Boolean

    /** A fresh forecast was kept (the phone renews its widgets; the desktop tells what is due). */
    fun forecastKept(store: Store, place: Place, f: Forecast)

    /** The platform's "go back" (Back on the phone, Escape on the desktop), while [enabled]. */
    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)

    /** Does eusync carry the family's folders here? Blocking: ask off the main thread. */
    fun carrierPresent(): Boolean

    /** Is eumeter on this device (so "Let eumeter record these" can mean something)? */
    fun eumeterPresent(): Boolean

    /** A place's own menu items above "Remove…" (the phone: "Put on home screen"); [close] shuts the menu. */
    @Composable fun PlaceMenuItems(place: Place, close: () -> Unit)

    /** Settings › Weather history: following the device in the background (the phone only). */
    @Composable fun HistoryFollow(store: Store)

    /** Settings › Widgets (the phone's home-screen widgets); nothing where there are none. */
    @Composable fun WidgetsFold()

    /** Does [WidgetsFold] draw anything here (so settings search offers "Widgets" only where there are some)? */
    val hasWidgets: Boolean get() = false

    /** What [WidgetsFold] is called in Settings, and the words that find it: the phone's home-screen widgets; the desktop's tray icon. */
    val widgetsTitle: String get() = "Widgets"
    val widgetsWords: String get() = "home screen weather now graph"

    /** Is there a real map (the phone's WebView with eumaps' base)? Without one the map's screen is the radar round a place ([RadarPage]). */
    val hasMap: Boolean

    /** The map, a screen of its own. Only called when [hasMap]. */
    @Composable fun ExploreMap(store: Store, place: Place, shown: Forecast?, onOpen: (Place) -> Unit, onClimate: (Place) -> Unit)

    /** A picture's bytes (a radar tile, PNG) as something to draw; null when it can't be read. */
    fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap?

    /** Can a table go out through a share sheet? */
    val canShare: Boolean

    /** The CSV out through the system's share; a word to show when it went wrong, else null. */
    fun shareCsv(title: String, csv: String): String?

    /** "Save as file": returns the asker — file name, the CSV (made only once a file is chosen); [said] gets the outcome. */
    @Composable fun rememberCsvSave(said: (String) -> Unit): (name: String, csv: () -> String) -> Unit
}

/** The platform the shared screens are drawn on. */
val LocalHost = staticCompositionLocalOf<WeatherHost> { error("euweather: no WeatherHost provided") }

/** The platform's Back for as long as the caller is composed — where the phone's screens called BackHandler. */
@Composable
internal fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    LocalHost.current.Back(enabled, onBack)
}

/** A turn of the pages asked from outside the pager (the desktop's keys): [by] pages, [n] counts the asks. */
data class PageTurn(val n: Int, val by: Int)

/** The family link's kind for a place's page. */
const val LINK_PLACE = "place"

/** A place's page as a family link: its rounded spot (or "here"), which every device names the same. */
fun placeLink(p: Place) =
    com.eumeter.common.EuLink(com.eumeter.common.EuApps.EUWEATHER.name, LINK_PLACE, p.page, label = p.name)

enum class ThemeMode(val key: String, private val word: String) {
    DARK("dark", "Dark"), LIGHT("light", "Light"), SYSTEM("system", "");
    /** "As the phone" / "As the computer": following the system's own light or dark. */
    fun label(device: String): String = if (this == SYSTEM) "As the $device" else word
}

/** Whether euweather is drawn dark — the one answer every screen asks, so a chart and the screen round it never disagree. */
val LocalDark = staticCompositionLocalOf { true }

// THE LOOK is the family's own (docs/FAMILY_UI.md): palette, type scale and
// shapes come from eu-look (EuFamily) — amber #D4860A the one interactive
// colour, red for what destroys. The warm DATA colours (temperature, the
// sun) are named in Views.kt (graphColors), apart from the accent.
