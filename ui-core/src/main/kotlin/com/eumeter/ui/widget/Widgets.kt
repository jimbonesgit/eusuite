package com.eumeter.ui.widget

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONObject

/**
 * WIDGETS (Jim, 2026-10-22): panels that DO something on the device
 * rather than record anything — a flashlight, the camera, another app, a
 * website, an app drawer. A widget is a WIDGET metric whose config names
 * its kind; it holds no entries and never appears in the log, the data
 * views or the reports.
 *
 * THE HOME GRID SYNCS, THE DEVICE DOES NOT. A phone's flashlight means
 * nothing on the desktop, so a widget that cannot act where it is shown is
 * GHOSTED there: it keeps its place (both layouts stay the same) and reads
 * as inert, until someone links it on that device — WhatsApp on the phone
 * can be pointed at a web address or a command on the desktop. A website
 * widget works everywhere.
 *
 * Config shape:
 *   {"widget":"flashlight"|"camera"|"app"|"web"|"apps",
 *    "package":"com.whatsapp", "url":"https://…",
 *    "desktopTarget":"https://web.whatsapp.com" | "whatsapp-desktop"}
 */
enum class WidgetKind(val key: String, val title: String, val blurb: String, val basic: Boolean = false) {
    FLASHLIGHT("flashlight", "Flashlight", "A torch on the phone; a bright white screen on a computer"),
    // THE POWER BUTTON (Jim, 2026-10-27): locks the phone (through
    // eumeter's accessibility service) or the computer's session.
    SCREEN_OFF("screenoff", "Screen off", "Locks the screen, like the power button"),
    // THE BASICS (Jim, 2026-10-26): the apps everyone has, each with a
    // themed glyph of its own so a home made of them sits in eumeter's
    // clothes rather than a row of brand logos. The phone opens its default
    // app for each; any of them can be pointed at a chosen app instead.
    // On a computer they are faded until linked (a web address or command).
    CAMERA("camera", "Camera", "Opens the phone's camera", basic = true),
    GALLERY("gallery", "Gallery", "Your photos", basic = true),
    PHONE("phone", "Phone", "Calls", basic = true),
    MESSAGES("messages", "Messages", "Texts", basic = true),
    BROWSER("browser", "Browser", "The web", basic = true),
    // A LIVE CLOCK (Jim, 2026-10-26: "useful as actual current clock, not
    // just an icon to another clock app"): its face is the time itself,
    // ticking. A tap does nothing — eumeter IS the alarm app; it never
    // hands off to another one.
    CLOCK("clock", "Clock", "The time, live", basic = true),
    CALENDAR("calendar", "Calendar", "Your days", basic = true),
    CONTACTS("contacts", "Contacts", "People", basic = true),
    EMAIL("email", "Email", "Mail", basic = true),
    MAPS("maps", "Maps", "Where to", basic = true),
    MUSIC("music", "Music", "Listen", basic = true),
    CALCULATOR("calculator", "Calculator", "Sums", basic = true),
    FILES("files", "Files", "Your files", basic = true),
    SETTINGS("settings", "Settings", "The phone's settings", basic = true),
    // A loud themed icon that opens the phone's weather app (Jim,
    // 2026-10-27). eumeter fetches nothing: it has no internet permission.
    WEATHER("weather", "Weather", "The phone's weather app", basic = true),
    // ONE "APP" FOR EVERY DEVICE (Jim, 2026-10-26: "app vs program
    // distinction not needed, just do whatever makes sense locally"): on
    // the phone it is an installed app, on a computer a program from the
    // menu; each device links its own. PROGRAM is not offered any more —
    // kept so an existing one still works.
    APP("app", "App", "An app here, a program on a computer — each device links its own"),
    PROGRAM("program", "Program", "Opens a program on a computer"),
    WEB("web", "Website", "Opens a web address — works on every device"),
    APPS("apps", "App drawer", "Every app (or program) on this device, one tap away");

    companion object {
        fun of(key: String?): WidgetKind? = entries.firstOrNull { it.key == key }
        val basics: List<WidgetKind> get() = entries.filter { it.basic }
        /** The kinds that are not basics, in chooser order. */
        val others: List<WidgetKind> get() = listOf(FLASHLIGHT, SCREEN_OFF, APP, WEB, APPS)
    }
}

/** What a widget panel shows: its icon, its name, or both. */
enum class WidgetDisplay(val key: String, val title: String) {
    BOTH("both", "Icon and name"), ICON("icon", "Icon only"), NAME("name", "Name only");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BOTH }
}

data class WidgetSpec(
    val kind: WidgetKind,
    /** The phone's link: an Android package to launch (the APP kind's own
     *  target, or what a phone chose for a computer's widget). */
    val packageName: String = "",
    /** A web address — the WEB kind's target, and a fallback any device
     *  can use for any kind ("WhatsApp" → web.whatsapp.com). */
    val url: String = "",
    /** The computer's link: a web address or a command. */
    val desktopTarget: String = "",
    /** Null = follow the record's default (Settings → Widgets). */
    val display: WidgetDisplay? = null,
    /** An app's own icon in the panel's colours rather than its brand
     *  colours. Null = follow the record's default. */
    val tintIcon: Boolean? = null,
    /** GLOWING: the panel wears the metric's lit colour (the one a met goal
     *  glows in) instead of the plain face (Jim, 2026-10-26). */
    val glow: Boolean = false,
    /** A CLOCK's time zone (IANA id, "Asia/Tokyo"); blank = wherever the
     *  device is. World clocks are clocks with a zone (Jim, 2026-10-27). */
    val zone: String = "",
) {
    fun toConfig(base: String? = null): String {
        val o = runCatching { JSONObject(base ?: "{}") }.getOrDefault(JSONObject())
        o.put("widget", kind.key)
        fun opt(k: String, v: String) { if (v.isNotBlank()) o.put(k, v.trim()) else o.remove(k) }
        opt("package", packageName); opt("url", url); opt("desktopTarget", desktopTarget)
        if (display != null) o.put("display", display.key) else o.remove("display")
        if (tintIcon != null) o.put("tintIcon", tintIcon) else o.remove("tintIcon")
        if (glow) o.put("glow", true) else o.remove("glow")
        opt("zone", zone)
        return o.toString()
    }

    companion object {
        fun parse(config: String?): WidgetSpec? {
            val o = runCatching { JSONObject(config ?: "{}") }.getOrNull() ?: return null
            val kind = WidgetKind.of(o.optString("widget")) ?: return null
            return WidgetSpec(
                kind = kind,
                packageName = o.optString("package", ""),
                url = o.optString("url", ""),
                desktopTarget = o.optString("desktopTarget", ""),
                display = o.optString("display").takeIf { it.isNotBlank() }?.let { WidgetDisplay.of(it) },
                tintIcon = if (o.has("tintIcon")) o.optBoolean("tintIcon") else null,
                glow = o.optBoolean("glow", false),
                zone = o.optString("zone", ""),
            )
        }
    }
}

/** "web.whatsapp.com" → "https://web.whatsapp.com"; anything with a scheme as is. */
fun normalisedUrl(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return t
    return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) t else "https://$t"
}

/**
 * What a device can do with a widget. Each app injects its own at its root
 * (the panels are shared and must not know which device they are on).
 *
 * The rule on every device: a widget works where the device can do its
 * kind natively, or where it has been LINKED there; otherwise it is ghosted
 * and a tap opens its settings to link it. Nothing is activated for you.
 */
interface WidgetHost {
    /** Can this device act on [spec] right now? False = ghosted. */
    fun available(spec: WidgetSpec): Boolean
    /** The panel was tapped. */
    fun run(metricId: Long, name: String, spec: WidgetSpec)
    /** A tap on a ghosted widget: its settings, to link it here. */
    fun configure(metricId: Long, name: String, spec: WidgetSpec) {}
    /** Flashlight state, observable (snapshot state behind it). */
    fun torchOn(): Boolean = false
    /** The launched app's own icon, when the device has one for it. */
    fun iconFor(spec: WidgetSpec): ImageBitmap? = null
}

val LocalWidgetHost = staticCompositionLocalOf<WidgetHost?> { null }

/**
 * THE RECORD'S DEFAULTS for widgets (Settings → Widgets), synced like the
 * calendar: a widget that has not chosen for itself follows these.
 * Record-wide setting keys: [KEY_DISPLAY], [KEY_TINT].
 */
data class WidgetDefaults(val display: WidgetDisplay = WidgetDisplay.BOTH, val tintIcon: Boolean = false) {
    companion object {
        const val KEY_DISPLAY = "widgetDisplay"
        const val KEY_TINT = "widgetTintIcons"
        fun displayOf(v: String?) = WidgetDisplay.of(v)
        fun tintOf(v: String?) = v == "true"
    }
}

val LocalWidgetDefaults = androidx.compose.runtime.compositionLocalOf { WidgetDefaults() }

fun WidgetSpec.displayOr(d: WidgetDefaults) = display ?: d.display
fun WidgetSpec.tintOr(d: WidgetDefaults) = tintIcon ?: d.tintIcon
