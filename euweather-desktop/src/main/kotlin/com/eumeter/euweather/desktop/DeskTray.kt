package com.eumeter.euweather.desktop

import com.eumeter.desk.FamilyTray
import com.eumeter.desk.TrayMark

/**
 * EUWEATHER IN THE TRAY: the family's tray icon (eu-desk FamilyTray, shared
 * with eusync), so the desktop draws the icon and its MENU in its own look.
 *
 * Until 2026-11-27 this was dorkbox's tray over libayatana: a start of about
 * a minute (the library inspects the desktop and starts its own GTK loop
 * first), during which Settings said "this desktop has no tray" (Jim:
 * "eusync works why cant euweather"). FamilyTray registers with the
 * desktop's StatusNotifier watcher in milliseconds, and its state is the
 * one the Settings words are read from (TrayRun.state), live.
 *
 * The icon is THE SKY AT HOME NOW (Jim, 2026-12-03: "the icon in addition
 * to temperature … can show todays current weather"): the app's own sky mark
 * for this hour (core/Glyph.kt `skyParts`, the very shapes of the page's and
 * the widgets' sky, the moon at night) made bitone by TrayMark like every
 * family tray icon (Jim, 2026-11-27: pure black and white): white on
 * GNOME's dark bar, black on a light panel. Until there is a forecast to say
 * it (no place yet, nothing kept, the kept one run out) the icon is
 * euweather's mark ([MARK]), as it always was, made bitone the same way.
 * The temperature stands beside it as the item's label.
 *
 * CLICKS. A click opens the menu: "Today's graph" first (the panel: now, the
 * day's graph, the next hours), the weather in words, then "Open euweather",
 * "Settings", "Quit euweather". Activating the item (a double click on
 * GNOME's AppIndicator extension, a single left click there with eushell
 * on — the right click then opens the menu —, a left click on KDE) opens
 * the panel at the icon; a middle click too.
 */
class DeskTray(
    private val onGraph: (x: Int?, y: Int?) -> Unit,
    private val onOpen: () -> Unit,
    private val onSettings: () -> Unit,
    private val onQuit: () -> Unit,
    onState: (FamilyTray.State) -> Unit,
) {
    private val tray = FamilyTray(
        "euweather", "euweather",
        onActivate = { x, y -> onGraph(x, y) },
        note = ::note,
        onState = onState,
    )

    val state: FamilyTray.State get() = tray.state

    /** Starts the icon (returns at once; the state follows). */
    fun start() {
        TrayMark.resource(MARK, DeskTray::class.java)?.let { tray.setIcon(TrayMark.pixmaps(it)); iconShown = null }
            ?: note("tray: euweather's mark is missing from the program")
        menu(listOf("euweather"))
        tray.start()
    }

    // what the icon shows now: the sky and night, or null for the mark
    private var iconShown: Any? = Unit

    /** Shows [v]: only what changed is handed to the desktop. */
    fun show(v: TrayView) {
        if (v.sky != iconShown) {
            val img = v.sky?.let { (sky, night) -> SkyIcon.image(sky, night) } ?: TrayMark.resource(MARK, DeskTray::class.java)
            if (img != null) { tray.setIcon(TrayMark.pixmaps(img)); iconShown = v.sky }
        }
        tray.setLabel(v.label, "-00°")
        tray.setTooltip(v.lines.firstOrNull { it != null } ?: "euweather")
        menu(v.lines)
    }

    /** The watcher still holds the icon? Given again if it forgot it (TrayRun asks with every refresh). */
    fun look() = tray.look()

    fun close() = tray.close()

    private fun menu(lines: List<String?>) {
        val items = ArrayList<FamilyTray.Item>()
        items += FamilyTray.Item.Action("Today's graph") { onGraph(null, null) }
        items += FamilyTray.Item.Separator
        for (s in lines) items += if (s == null) FamilyTray.Item.Separator else FamilyTray.Item.Line(s)
        items += FamilyTray.Item.Separator
        items += FamilyTray.Item.Action("Open euweather") { onOpen() }
        items += FamilyTray.Item.Action("Settings") { onSettings() }
        items += FamilyTray.Item.Action("Quit euweather") { onQuit() }
        tray.setMenu(items)
    }

    companion object {
        /** What happened to the tray goes to stderr (the desktop's journal for an installed program); never in the way. */
        fun note(s: String) = System.err.println("euweather $s")

        /** The mark the tray icon is made from: euweather's own, this program's resource. */
        const val MARK = "/euweather-icon.png"
    }
}
