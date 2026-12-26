package com.eumeter.ui.widget

import com.eumeter.app.domain.sync.BrowserUseFormat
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
    // MORE POWER (Jim, 2026-10-28). On a phone the lock and the menu go
    // through euhome, the separate app that holds that access; a restart
    // or a shutdown is a computer's thing only.
    POWER("power", "Power menu", "The power menu: sleep, restart, shut down"),
    SLEEP("sleep", "Sleep", "Suspends a computer; locks a phone"),
    RESTART("restart", "Restart", "Restarts a computer"),
    SHUTDOWN("shutdown", "Shut down", "Shuts a computer down"),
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
    // A QR READER (Jim, 2026-11-09: "just bringing up system reader is
    // enough"): the phone's own scanner where it names one (Android 13+
    // keeps the component the shade's tile opens), else any scanner app,
    // else the camera, which reads codes itself on every recent phone.
    QR_SCANNER("qrscan", "Scan QR", "Reads a QR code: the phone's scanner, or its camera", basic = true),
    // ONE "APP" FOR EVERY DEVICE (Jim, 2026-10-26: "app vs program
    // distinction not needed, just do whatever makes sense locally"): on
    // the phone it is an installed app, on a computer a program from the
    // menu; each device links its own. PROGRAM is not offered any more —
    // kept so an existing one still works.
    APP("app", "App", "An app here, a program on a computer: each device links its own"),
    PROGRAM("program", "Program", "Opens a program on a computer"),
    WEB("web", "Website", "Opens a web address: works on every device"),
    APPS("apps", "App drawer", "Every app (or program) on this device, one tap away"),
    // THE SHADE as a button (Jim, 2026-10-28) — through euhome on a phone.
    NOTIFICATIONS("notifications", "Notifications", "Pulls down the notification shade"),
    // ANOTHER APP'S OWN WIDGET, live (Jim, 2026-10-30: "actual home screen
    // widgets from other apps … at least currently playing music"). A phone
    // hosts it through euhome; anywhere else it is that app's plain face.
    HOSTED("hosted", "App widget", "Another app's live widget: music playing, weather… (through euhome)"),
    // THE SHADE'S TILES (Jim, 2026-11-01: "widgets for things in the top
    // bar … like Bluetooth on off and to settings, same for WiFi"). Android
    // lets no app switch these itself; a tap opens the phone's own panel for
    // each (Wi-Fi, internet, NFC and volume are one-tap sheets), or its page.
    // LIT WHEN ON where the device can tell (WidgetHost.switchOn): the
    // reads that take a permission are euhome's on the phone (2026-11-03).
    WIFI("wifi", "Wi-Fi", "Wi-Fi on or off, and which network"),
    BLUETOOTH("bluetooth", "Bluetooth", "Bluetooth and its devices"),
    MOBILE_DATA("mobiledata", "Internet", "Mobile data, Wi-Fi and airplane mode in one panel"),
    AIRPLANE("airplane", "Airplane mode", "Every radio off at once"),
    LOCATION("location", "Location", "Location on or off"),
    HOTSPOT("hotspot", "Hotspot", "Share this phone's connection"),
    DND("dnd", "Do not disturb", "Quiet notifications"),
    SOUND("sound", "Volume", "Ring, media and alarm volume"),
    DISPLAY("display", "Brightness", "Brightness and the display"),
    BATTERY("battery", "Battery saver", "Battery and power saving"),
    NFC("nfc", "NFC", "Tap-to-pay and NFC"),
    // A FILE ON ANY OF YOUR DEVICES (Jim, 2026-11-14: file panels on the
    // home grid). Its `url` is the file's reference (EFileKey:
    // "efile:<device>:<folder>:<path>", from eufiles' folder lists); a tap
    // hands it to eufiles, which opens it here, offers the backup copy, or
    // says which device has it. Added from "+ › A file…", never this list.
    FILE("file", "File", "A file from any of your devices: opens through eufiles"),
    // A THING IN ANOTHER FAMILY APP (docs/INTEGRATION.md §3.1, 2026-11-18): a
    // person in eumessages, a place in eumaps or euweather, a folder in
    // eufiles. Its `url` is the family link (eu://<app>/<kind>/<id>?label=…,
    // eu-common's EuLink) and `packageName` the app's, so it wears that app's
    // icon. Every device opens it in its own copy of the app; a device
    // without the app shows it ghosted, by its label. Put here from the
    // other app ("Put on home"), never from this list.
    LINK("link", "Family link", "Something in another eu app: a person, a place, a folder"),
    // ANY APP'S PINNED SHORTCUT (a contact, a site "added to the home
    // screen", a playlist): what Android hands the home app when an app asks
    // to pin one. Device-local, like an app widget: `packageName` and
    // `shortcutId` name it on the phone that took it; elsewhere it is ghosted.
    SHORTCUT("shortcut", "Shortcut", "An app's shortcut, added from that app"),
    // A ROUTINE ON HOME (Jim, 2026-11-21: "run now from a tile on home"):
    // a tap runs the routine `routine` names through the engine's own
    // "Run now" path; its face says when it last ran here. Added from
    // "+ › More › A routine", never this list. Works on every device that
    // runs routines; a routine since deleted is ghosted.
    ROUTINE("routine", "Routine", "Runs one of your routines: a tap runs it now"),
    // A TILE THAT ONLY SHOWS (Jim, 2026-12-04: "a tile type thats like
    // placeholder and just informative … showing information where we might
    // not need data entry"). It records nothing and a tap does nothing: its
    // colour and its bar follow whatever its person composes (the metric
    // config's `tileChannels`, docs/TILE_COLOUR_CHANNELS.md), usually other
    // tiles' goals. Works on every device. A build from before this kind
    // reads it as an unknown widget and leaves it alone.
    INFO("info", "Information", "Shows, never asks: a colour or a bar that follows your goals and other tiles");

    companion object {
        fun of(key: String?): WidgetKind? = entries.firstOrNull { it.key == key }
        /** The basics in CHOOSER ORDER — by what they are for, never by when
         *  they were added (Jim, 2026-11-07): people, then everyday things,
         *  then time, then tools. */
        val basics: List<WidgetKind> get() = listOf(
            PHONE, MESSAGES, CONTACTS, EMAIL,
            CAMERA, GALLERY, MUSIC, BROWSER, MAPS, WEATHER,
            CLOCK, CALENDAR,
            CALCULATOR, QR_SCANNER, FILES, SETTINGS,
        )
        /** The other ways to put an app here, under the basics: any app, the
         *  drawer of all of them, a web address. */
        val appWays: List<WidgetKind> get() = listOf(APP, APPS, WEB)
        /** This device's own buttons, beside its switches ([quickSettings]) and [power]. */
        val device: List<WidgetKind> get() = listOf(FLASHLIGHT, NOTIFICATIONS)
        /** The power kinds, behind one "Power" row in the chooser. */
        val power: List<WidgetKind> get() = listOf(SCREEN_OFF, SLEEP, POWER, RESTART, SHUTDOWN)
        /** The shade's tiles, behind one "Quick settings" row in the chooser. */
        val quickSettings: List<WidgetKind> get() =
            listOf(WIFI, BLUETOOTH, MOBILE_DATA, AIRPLANE, LOCATION, HOTSPOT, DND, SOUND, DISPLAY, BATTERY, NFC)
    }
}

/** What a widget panel shows: its icon, its name, or both. */
enum class WidgetDisplay(val key: String, val title: String) {
    BOTH("both", "Icon and name"), ICON("icon", "Icon only"), NAME("name", "Name only");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BOTH }
}

/**
 * HOW AN APP'S OWN ICON IS COLOURED on a panel (Jim, 2026-10-28: "colour
 * washing is bad … two options, one black and white mode … or coloured …
 * a colour filter … if a user changes the colour on the panel itself it
 * should shade according to that colour"). [OWN] leaves the logo alone;
 * [MONO] makes it a grey-and-white glyph like eumeter's own icons; [PANEL]
 * shades it in the panel's colour — the one chosen on the panel when
 * there is one, its plain face otherwise. See [iconModeFilter].
 * Keys travel in configs and the record's settings; "true"/"false" are
 * the old wash switch, still read.
 */
/** An app id, package or program name of the eu family (eu-common's one list). */
fun isEuFamily(id: String): Boolean = com.eumeter.common.EuApps.isFamily(id)

enum class WidgetIconMode(val key: String, val title: String) {
    OWN("own", "Its own colours"), MONO("mono", "Black and white"), PANEL("panel", "Tile's colour"),
    /** Shaded into eumeter's core amber from a fixed warm dark — the same
     *  on every face (Jim, 2026-10-29). See iconModeFilter. */
    TONE("tone", "eumeter tone");
    companion object {
        fun of(key: String?): WidgetIconMode? = when (key) {
            null, "" -> null
            "true" -> PANEL
            "false" -> OWN
            else -> entries.firstOrNull { it.key == key }
        }
        val keys: List<String> get() = entries.map { it.key } + listOf("true", "false")
    }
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
    /** How an app's own icon is coloured here (WidgetIconMode). Null =
     *  follow the record's default. */
    val iconMode: WidgetIconMode? = null,
    /** Older widgets asked to GLOW in the metric's lit colour instead of the
     *  plain face. A widget has ONE colour now (Jim, 2026-10-28) — this
     *  only keeps such a widget looking as it did until it is recoloured. */
    val glow: Boolean = false,
    /** A CLOCK's time zone (IANA id, "Asia/Tokyo"); blank = wherever the
     *  device is. World clocks are clocks with a zone (Jim, 2026-10-27). */
    val zone: String = "",
    /** A CLOCK THAT IS HIDDEN UNTIL TAPPED (Jim, 2026-12-20: "a clock that's tap to hide tap to show … to use
     *  when clock hidden but want to be able to check"): "–:–" until a tap shows the time, another hides it
     *  again. The person asked to look, so a tap shows it also while eumeter hides the clock. Stored only when on. */
    val peek: Boolean = false,
    /** The quiet notification dot, on by default; a panel can turn its
     *  own off (Jim, 2026-10-29). Stored only when off. */
    val dot: Boolean = true,
    /** HOSTED: the widget's id with its host (euhome) on the phone that
     *  added it — device-local; another device shows the app's face. */
    val hostedId: Int = 0,
    /** HOSTED: the providing component ("pkg/.Cls"), to name it anywhere. */
    val hostedProvider: String = "",
    /** A WEBSITE TILE THAT COUNTS (Jim, 2026-11-14: "bookmarks or quicklink
     *  panels that you can turn on time spent as a view, with normal metric
     *  reset options"): "" = off, else over what stretch the tile shows the
     *  person's own visits to its site — [VISITS_DAY], [VISITS_WEEK],
     *  [VISITS_MONTH], [VISITS_ALL]. The numbers are eubrowser's rows, which
     *  only exist if the person opted in (BrowserUseFormat); the tile stores
     *  nothing. VISITS FOR NOW — time on the site takes this place when
     *  eubrowser can measure it. */
    val visits: String = "",
    /** SHORTCUT: the pinned shortcut's id with its app on the phone that took it. */
    val shortcutId: String = "",
    /** ROUTINE: the routine's uid (docs/ROUTINES.md) — record data, so the same tile works on every device. */
    val routineUid: String = "",
) {
    /** LINK: the family link this tile stands for (null when malformed). */
    val link: com.eumeter.common.EuLink? get() = if (kind == WidgetKind.LINK) com.eumeter.common.EuLink.parse(url) else null

    /**
     * THE ICON IS THE TILE. A basic (Email, Gallery, Phone, Weather…) always wears its own themed
     * mark; choosing or changing the app it opens sets what its tap opens and nothing else.
     * Jim, 2026-12-20: "don't remove the icon and change it to the app logo … if that's what they
     * wanted they'd add the app directly, the icon was the whole point". He had said it of Weather on
     * 2026-11-24, and then it was mended for Weather alone; this replaces what was asked on 2026-10-28.
     * Never make a tile take its app's logo because an app was chosen for it: a tile that should
     * look like an app is an App tile.
     */
    val keepsOwnFace: Boolean get() = kind.basic

    /** The site a link stands for, as eubrowser names it: the host, without "www.". "" if there is none. */
    val site: String get() = siteOf(url.ifBlank { desktopTarget })

    /** One of the eu family (eumeter, eusync, euhome, eusafe, eumaps) — already drawn in
     *  eumeter's tones, so the eumeter-tone mode leaves its icon alone
     *  (Jim, 2026-10-29). */
    val euFamily: Boolean get() = isEuFamily(packageName) || isEuFamily(desktopTarget) || familyOn(true) != null || familyOn(false) != null

    /**
     * THE FAMILY APP THIS TILE IS, for its face, its name and what a press says, whether or not the app is on this
     * device (Jim, 2026-12-25: "even when a eusuite product isnt on it, it should know the icon and fill in the tiles
     * for it properly not just the unknown app thing"). The ONE rule; both devices draw and open by it.
     *
     * By whatever the tile holds: a phone's package, a computer's program wherever it was laid when the tile was made,
     * a name from before a rename, a live widget's provider, an eu:// link. The device's own choice comes first: a tile
     * whose person chose another app HERE is that app here, whatever the other device opens. A basic (Email, Files) is
     * itself, never the app it opens ([keepsOwnFace]); a website and everything else is nobody's of the family.
     */
    fun familyOn(phone: Boolean): com.eumeter.common.EuApps.App? {
        if (kind == WidgetKind.LINK) return link?.target
        if (kind != WidgetKind.APP && kind != WidgetKind.PROGRAM && kind != WidgetKind.SHORTCUT && kind != WidgetKind.HOSTED) return null
        val onPhone = packageName.ifBlank { hostedProvider.substringBefore('/') }
        val own = if (phone) onPhone else desktopTarget
        fun of(target: String) = com.eumeter.common.EuApps.forTarget(target) ?: com.eumeter.common.EuLink.parse(target.trim())?.target
        if (own.isNotBlank()) return of(own)
        return of(if (phone) desktopTarget else onPhone) ?: of(url)
    }

    /** The eu:// link an app tile holds in place of an app, on this device; null when it holds none. */
    fun linkOn(phone: Boolean): com.eumeter.common.EuLink? = when {
        kind == WidgetKind.LINK -> link
        kind != WidgetKind.APP && kind != WidgetKind.PROGRAM -> null
        phone && packageName.isNotBlank() -> null
        else -> com.eumeter.common.EuLink.parse(desktopTarget.trim()) ?: if (desktopTarget.isBlank() || phone) com.eumeter.common.EuLink.parse(url.trim()) else null
    }

    /**
     * THE FAMILY APP THIS TILE OPENS, on either device (eu-common EuApps.forTarget): a phone's
     * package or a computer's program of the eu family, so a tile made on one device opens that
     * app's own copy on the other with nothing linked by hand and nothing rewritten in the record.
     * Only for the app kinds (an app, a program, a basic pointed at one); null for anything else.
     */
    val familyApp: com.eumeter.common.EuApps.App? get() =
        if (kind == WidgetKind.APP || kind == WidgetKind.PROGRAM || kind.basic)
            com.eumeter.common.EuApps.forTarget(packageName) ?: com.eumeter.common.EuApps.forTarget(desktopTarget)
        else null

    /** The Android package a phone opens: its own choice, else the family app's that a computer chose. */
    val phonePackage: String get() = packageName.ifBlank { familyApp?.androidPackage.orEmpty() }

    fun toConfig(base: String? = null): String {
        val o = runCatching { JSONObject(base ?: "{}") }.getOrDefault(JSONObject())
        o.put("widget", kind.key)
        fun opt(k: String, v: String) { if (v.isNotBlank()) o.put(k, v.trim()) else o.remove(k) }
        opt("package", packageName); opt("url", url); opt("desktopTarget", desktopTarget)
        if (display != null) o.put("display", display.key) else o.remove("display")
        o.remove("tintIcon")
        if (iconMode != null) o.put("iconMode", iconMode.key) else o.remove("iconMode")
        if (glow) o.put("glow", true) else o.remove("glow")
        opt("zone", zone)
        if (peek) o.put("peek", true) else o.remove("peek")
        if (!dot) o.put("dot", false) else o.remove("dot")
        if (hostedId != 0) o.put("hostedId", hostedId) else o.remove("hostedId")
        opt("hostedProvider", hostedProvider)
        opt("shortcut", shortcutId)
        opt("routine", routineUid)
        // The count is the ordinary machinery, not a widget's own: the config
        // key that marks eubrowser's rows as this metric's entries, and the
        // SAME reset keys every metric has (PanelValueEngine.periodStart) —
        // so the tile's number is a period total like any other.
        if (visits.isNotBlank() && site.isNotBlank()) {
            o.put(BrowserUseFormat.CONFIG_KEY, BrowserUseFormat.configValue("visit", site))
            when (visits) {
                VISITS_WEEK -> { o.put("resetMode", "rolling"); o.put("periodHours", 168) }
                VISITS_MONTH -> { o.put("resetMode", "rolling"); o.put("periodHours", 720) }
                VISITS_ALL -> { o.put("resetMode", "never"); o.remove("periodHours") }
                else -> { o.put("resetMode", "fixed"); o.remove("periodHours") }      // the day, from the record's day change
            }
        } else if (o.optString(BrowserUseFormat.CONFIG_KEY).startsWith("site:")) {
            o.remove(BrowserUseFormat.CONFIG_KEY); o.remove("resetMode"); o.remove("periodHours")
        }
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
                iconMode = WidgetIconMode.of(o.optString("iconMode").ifBlank { if (o.has("tintIcon")) o.optBoolean("tintIcon").toString() else "" }),
                glow = o.optBoolean("glow", false),
                zone = o.optString("zone", ""),
                peek = o.optBoolean("peek", false),
                dot = o.optBoolean("dot", true),
                hostedId = o.optInt("hostedId", 0),
                hostedProvider = o.optString("hostedProvider", ""),
                shortcutId = o.optString("shortcut", ""),
                routineUid = o.optString("routine", ""),
                visits = if (!o.optString(BrowserUseFormat.CONFIG_KEY).startsWith("site:")) "" else when (o.optString("resetMode")) {
                    "never", "none" -> VISITS_ALL
                    "rolling" -> if (o.optDouble("periodHours", 24.0) > 200) VISITS_MONTH else VISITS_WEEK
                    else -> VISITS_DAY
                },
            )
        }
    }
}

const val VISITS_DAY = "day"
const val VISITS_WEEK = "week"
const val VISITS_MONTH = "month"
const val VISITS_ALL = "all"

/** "https://www.example.com/a?b" → "example.com" — the same name eubrowser files a visit under. "" for a command or nothing. */
fun siteOf(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty() || t.contains(' ')) return ""
    val rest = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").find(t)?.let { m ->
        if (!m.value.startsWith("http", ignoreCase = true)) return ""
        t.substring(m.value.length)
    } ?: t
    // "mailto:…", "tel:…", "about:blank": a scheme with no "//" is not a site — but "example.com:8080" is a port, not a scheme.
    if (rest === t && Regex("^[a-zA-Z][a-zA-Z0-9+-]*:(?!\\d+(/|$))").containsMatchIn(t)) return ""
    val host = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase()
    if (!host.contains('.')) return ""
    return host.removePrefix("www.")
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
    /** This device is a phone (a computer otherwise). */
    val onPhone: Boolean get() = false
    /** The family app [spec] is on this device, here or not ([WidgetSpec.familyOn]). */
    fun familyApp(spec: WidgetSpec): com.eumeter.common.EuApps.App? = spec.familyOn(onPhone)
    /** Moves when an app came or went on this device, so a tile already drawn looks for its icon again (snapshot state behind it). */
    val appsRev: Int get() = 0
    /** Can this device act on [spec] right now? False = ghosted. */
    fun available(spec: WidgetSpec): Boolean
    /** The panel was tapped. */
    fun run(metricId: Long, name: String, spec: WidgetSpec)
    /** A tap on a ghosted widget: its settings, to link it here. */
    fun configure(metricId: Long, name: String, spec: WidgetSpec) {}
    /** TWO TAPS: what is BEHIND a switch — its settings page (Jim,
     *  2026-11-07: "single tap for on off … double tap to access the
     *  settings"). Any other widget simply runs. */
    fun open(metricId: Long, name: String, spec: WidgetSpec) = run(metricId, name, spec)
    /** Flashlight state, observable (snapshot state behind it). */
    fun torchOn(): Boolean = false
    /** A quick-settings switch (Wi-Fi, Bluetooth…): on, off, or null where
     *  this device can't tell — a plain shortcut then. Snapshot state. */
    fun switchOn(kind: WidgetKind): Boolean? = null
    /** The launched app's own icon, when the device has one for it. */
    fun iconFor(spec: WidgetSpec): ImageBitmap? = null
    /** [iconFor] only when it is already in memory — never loads. The panel
     *  draws this on its first frame and loads anything else off the main
     *  thread (2026-10-30: icon loads were most of a cold home's stall). */
    fun cachedIconFor(spec: WidgetSpec): ImageBitmap? = null
    /** Does the app this widget opens have a notification right now?
     *  Presence only (snapshot state behind it); a quiet dot follows. */
    fun hasNotification(spec: WidgetSpec): Boolean = false
    /** eumeter's OWN notification for this metric is showing (a reminder
     *  waiting to be answered) — its dot goes on the metric's own panels. */
    fun metricHasNotification(metricId: Long): Boolean = false
    /** Can this device know that at all? (A phone with euhome can; a
     *  computer has no source.) The per-panel switch shows only where it
     *  means something. */
    val notificationDots: Boolean get() = false
    /** Can this device read eubrowser's rows, so a website tile can show a
     *  count? (The computer can; the phone cannot yet.) The setting and the
     *  number show only where they mean something. */
    val browserCounts: Boolean get() = false
    /** Whether this device hands icons over already CUT TO A LAUNCHER MASK
     *  (a phone: every adaptive icon is a circle or rounded square, so its
     *  outline says nothing about the art) — or as the artist drew them (a
     *  computer: a white square is a ground, a white splat is a shape).
     *  See liftWhiteGround. */
    val iconsMasked: Boolean get() = false
    /** Can this device show another app's live widget (a HOSTED spec)? */
    val hostsWidgets: Boolean get() = false
    /** The live widget itself, filling [modifier]. Only called when
     *  [hostsWidgets]; the panel draws its plain face otherwise. */
    @androidx.compose.runtime.Composable
    fun HostedWidget(spec: WidgetSpec, modifier: androidx.compose.ui.Modifier) {}
}

/** The opaque colour of the panel a live widget sits in. A hosted widget is
 *  an embedded surface UNDER the app's window: wherever the widget itself is
 *  clear (round its corners, its margins) there is nothing behind it, and
 *  that showed as a black box inside the panel (2026-11-17, emulator). The
 *  host paints this colour there instead. */
val LocalHostedGround = androidx.compose.runtime.compositionLocalOf { androidx.compose.ui.graphics.Color.Unspecified }

/** True where a panel is drawn only to be LOOKED at (the edit grid's faces,
 *  a drawer being rearranged): nothing live that would take touches. */
val LocalPanelInert = androidx.compose.runtime.compositionLocalOf { false }

val LocalWidgetHost = staticCompositionLocalOf<WidgetHost?> { null }

/**
 * HOW WIDGETS LOOK by default (Jim, 2026-10-28: "a mode that sets the
 * default colour of any new panel/app and any that haven't been manually
 * changed … for quick ability to make all consistent"): the face every
 * widget wears until it is given a colour of its own, and how an app's
 * icon is coloured until the panel chooses. A panel's own colour and its
 * own icon choice always win.
 */
enum class WidgetLook(val key: String, val title: String, val lit: Boolean, val iconMode: WidgetIconMode, val hint: String) {
    PLAIN("plain", "Plain", false, WidgetIconMode.OWN, "The quiet face, apps as they are."),
    ICONS("icons", "Icon style", false, WidgetIconMode.MONO, "The quiet face, apps as grey-and-white glyphs like eumeter's own."),
    LIT("lit", "Lit tiles", true, WidgetIconMode.PANEL, "The lit amber a met goal wears, apps in the tile's colour."),
    TONE("tone", "eumeter tone", false, WidgetIconMode.TONE, "The quiet face, apps in eumeter's amber.");
    companion object {
        fun of(key: String?): WidgetLook? = entries.firstOrNull { it.key == key }
        val keys: List<String> get() = entries.map { it.key }
    }
}

/**
 * THE RECORD'S DEFAULTS for widgets (Settings → Widgets), synced like the
 * calendar: a widget that has not chosen for itself follows these.
 * Record-wide setting keys: [KEY_DISPLAY], [KEY_LOOK].
 */
data class WidgetDefaults(val display: WidgetDisplay = WidgetDisplay.BOTH, val look: WidgetLook = WidgetLook.PLAIN) {
    companion object {
        const val KEY_DISPLAY = "widgetDisplay"
        const val KEY_LOOK = "widgetLook"
        fun displayOf(v: String?) = WidgetDisplay.of(v)
        fun lookOf(v: String?) = WidgetLook.of(v) ?: WidgetLook.PLAIN
    }
}

val LocalWidgetDefaults = androidx.compose.runtime.compositionLocalOf { WidgetDefaults() }

/**
 * HIDE UNLINKED APPS (Jim, 2026-10-31): a per-device switch in Settings —
 * "usually people will turn on show them to do some linking then turn off
 * again so only linked ones remain". True = an app (or hosted widget) this
 * device cannot open is left off the home and out of drawer fronts. Each
 * host provides it as the setting AND not editing: in edit mode they show,
 * ghosted, so nothing is arranged blind over a hidden panel.
 */
val LocalHideUnlinked = androidx.compose.runtime.compositionLocalOf { false }

/** An app or hosted widget row this device cannot open — "unlinked". */
fun WidgetHost?.isUnlinkedApp(config: String?): Boolean {
    val host = this ?: return false
    val spec = WidgetSpec.parse(config) ?: return false
    return (spec.kind == WidgetKind.APP || spec.kind == WidgetKind.HOSTED) && !host.available(spec)
}

fun WidgetSpec.displayOr(d: WidgetDefaults) = display ?: d.display

/**
 * INSIDE A DRAWER THINGS ARE NAMED (Jim, 2026-10-31: "even when home
 * settings are only icons, within drawers i think should have names too"):
 * the record's "icon only" becomes icon and name in an open drawer. A widget
 * that chose "icon only" for itself keeps its choice.
 */
fun WidgetDefaults.inDrawer(): WidgetDefaults =
    if (display == WidgetDisplay.ICON) copy(display = WidgetDisplay.BOTH) else this
fun WidgetSpec.iconModeOr(d: WidgetDefaults) = iconMode ?: d.look.iconMode
