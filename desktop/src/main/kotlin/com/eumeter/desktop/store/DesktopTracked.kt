package com.eumeter.desktop.store

import com.eumeter.common.EuApps
import com.eumeter.common.FamilySwitches
import com.eumeter.common.HouseRules
import com.eumeter.common.NotifBell
import com.eumeter.desk.DeskSwitches
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.ui.tracked.TrackedControl
import com.eumeter.ui.tracked.TrackedGroup
import com.eumeter.ui.tracked.TrackedRow
import org.json.JSONObject
import java.io.File

/**
 * "WHAT IS RECORDED" ON THE COMPUTER (docs/TRACKED.md): the rows of the
 * shared page (ui-core `TrackedPage`), each read from, and wired to, the
 * setting that already governs it. The phone's is `TrackedViewModel`.
 *
 *  - eumeter's own switches (what it keeps of eubrowser, the bell, a room's
 *    rules, apps allowed to add without asking) are turned through the very
 *    calls Settings uses.
 *  - Another program's switch is turned over its family socket when it
 *    offers its switches (eu-desk `DeskSwitches`); until it does, the row
 *    says how it stands when the running program can be asked, and opens it.
 *    eumeter never reads or writes another program's files.
 *  - A row for a program that isn't installed isn't there.
 *
 * One instance per visit of the page ([roomsShown] keeps a room's row there
 * after its switch is turned off, so it can be turned back).
 */
class DesktopTracked(private val store: DesktopStore, private val openSettings: () -> Unit) {
    private val roomsShown = HashSet<String>()

    private fun program(app: EuApps.App): File? = app.desktopProgram?.let { p ->
        listOf(File("/opt/$p/bin/$p"), File(System.getProperty("user.home"), ".local/bin/$p")).firstOrNull { it.canExecute() }
    }

    private fun installed(app: EuApps.App): Boolean =
        app.desktopProgram != null && (program(app) != null || XdgPaths.socket(app.name).exists())

    /** Brings the running program forward, else starts it. */
    private fun open(app: EuApps.App) {
        Thread {
            if (app == EuApps.EUSYNC) { EusyncCall.open(); return@Thread }
            if (FamilySocket.ask(app, JSONObject().put("op", "show")) != null) return@Thread
            program(app)?.let { bin ->
                runCatching {
                    ProcessBuilder(bin.absolutePath).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start()
                }
            }
        }.apply { isDaemon = true; name = "tracked-open" }.start()
    }

    private fun onOff(on: Boolean?) = when (on) { true -> "On"; false -> "Off"; null -> null }

    /**
     * Is [app]'s "Let eumeter record these" on? Asked as eumeter's own
     * import asks (DesktopFamilyUse), for a window of no length: the
     * program answers `off` while its switch is off. Null when it isn't
     * running (it can't be asked then).
     */
    private fun offersUse(app: EuApps.App): Boolean? {
        val reply = FamilySocket.ask(app, JSONObject().put("op", "use").put("arg", "0..1")) ?: return null
        return when {
            reply.optBoolean("ok") -> true
            reply.optString("error") == "off" -> false
            else -> null
        }
    }

    /** Every row as it stands now. Blocking (asks running programs): called off the UI thread by the page. */
    fun load(): List<TrackedRow> {
        val out = ArrayList<TrackedRow>()
        val switches = HashMap<String, List<FamilySwitches.State>?>()
        fun statesOf(app: EuApps.App): List<FamilySwitches.State>? = switches.getOrPut(app.name) { DeskSwitches.states(app) }
        fun switchesOf(app: EuApps.App): Map<String, Boolean>? = statesOf(app)?.associate { it.id to it.on }
        fun named(app: EuApps.App, prefix: String = ""): List<com.eumeter.ui.tracked.Tracked.Named>? =
            statesOf(app)?.filter { it.id.startsWith(prefix) }?.map { com.eumeter.ui.tracked.Tracked.Named(it.id, it.on, it.name ?: it.id.removePrefix(prefix)) }

        fun theirs(id: String, group: TrackedGroup, app: EuApps.App, name: String, line: String, switchId: String, read: Boolean? = null) {
            out += TrackedRow(
                id, group, name, line,
                com.eumeter.ui.tracked.Tracked.theirs(switchesOf(app)?.get(switchId), read, { on -> DeskSwitches.set(app, switchId, on) }, "Open ${app.name}") { open(app) },
            )
        }
        fun stated(id: String, group: TrackedGroup, app: EuApps.App, name: String, line: String, state: String?) {
            out += TrackedRow(id, group, name, line, TrackedControl.Elsewhere(state, "Open ${app.name}") { open(app) })
        }

        val euweather = installed(EuApps.EUWEATHER)
        val eumessages = installed(EuApps.EUMESSAGES)
        val eutime = installed(EuApps.EUTIME)
        val eusync = EusyncCall.installed()
        val main = !store.roomMode
        val rooms = if (!main) emptyList() else store.rows(T.ROOMS).filter { it.isLive && !it.optBoolean("isArchived") && it.strOrNull("uid") != null }
        fun rules(uid: String) = HouseRules.of(store.row(T.ROOMS, uid)?.strOrNull("config"))
        fun setRule(uid: String, change: (HouseRules) -> HouseRules) {
            val row = store.row(T.ROOMS, uid)?.takeIf { it.isLive } ?: return
            val config = row.strOrNull("config")
            val now = HouseRules.of(config)
            val next = change(now)
            if (next != now) store.editRow(T.ROOMS, uid) { put("config", HouseRules.into(config, next)) }
        }

        // ── Computer and app use ─────────────────────────────────────────
        // what eumeter keeps of eubrowser: Settings › eubrowser's own switches (BrowserUseFiles), main record only
        if (main && BrowserUseFiles.available()) {
            val c = BrowserUseFiles.choice()
            val deep = listOf(c.visit, c.download, c.bookmark).any { it == "page" }
            fun level(on: Boolean) = if (!on) null else if (deep) "page" else "site"
            fun set(change: (BrowserUseFiles.Choice) -> BrowserUseFiles.Choice) {
                val next = change(BrowserUseFiles.choice())
                BrowserUseFiles.setChoice(next)
                BrowserUseFiles.ensureMetrics(store, next)
                BrowserUseFiles.sync(store)
            }
            val kept = "eubrowser hands eumeter · kept in your record (browser-use/)."
            out += TrackedRow("eubrowser.visit", TrackedGroup.USE, "Pages visited", "$kept One row for each page you open: the site's name.",
                TrackedControl.Switch(c.visit != null) { on -> set { it.copy(visit = level(on)) } })
            out += TrackedRow("eubrowser.download", TrackedGroup.USE, "Downloads", "$kept One row for each download.",
                TrackedControl.Switch(c.download != null) { on -> set { it.copy(download = level(on)) } })
            out += TrackedRow("eubrowser.bookmark", TrackedGroup.USE, "Bookmarks made", "$kept One row for each bookmark you add.",
                TrackedControl.Switch(c.bookmark != null) { on -> set { it.copy(bookmark = level(on)) } })
            if (c.visit != null || c.download != null || c.bookmark != null) out += TrackedRow(
                "eubrowser.deep", TrackedGroup.USE, "Addresses and titles too",
                "Each page's full address and title, not just the site. Addresses can hold private details.",
                TrackedControl.Switch(deep) { on ->
                    val l = if (on) "page" else "site"
                    set { it.copy(visit = it.visit?.let { l }, download = it.download?.let { l }, bookmark = it.bookmark?.let { l }) }
                },
            )
            out += TrackedRow("eubrowser.session", TrackedGroup.USE, "Time eubrowser was open", "$kept How long, each time.",
                TrackedControl.Switch(c.session) { on -> set { it.copy(session = on) } })
            out += TrackedRow("eubrowser.blocked", TrackedGroup.USE, "Trackers blocked", "$kept The browser's own daily count.",
                TrackedControl.Switch(c.blocked) { on -> set { it.copy(blocked = on) } })
        }
        for (room in rooms) {
            val uid = room.optString("uid")
            val key = "window:$uid"
            if (rules(uid).sessionWindow) roomsShown += key
            if (key in roomsShown) out += TrackedRow(
                "room.$key", TrackedGroup.USE, "Phone use shown in ${room.optString("name").ifBlank { "Room" }}'s sessions",
                "eumeter · a session of this room shows what the phone did during it; nothing is written into the room.",
                TrackedControl.Switch(rules(uid).sessionWindow) { on -> setRule(uid) { it.copy(sessionWindow = on) } },
            )
        }

        // ── Messages and notifications ───────────────────────────────────
        if (eumessages) {
            val bell = DesktopBell.settings.value
            out += TrackedRow(
                "eumeter.bell.hold", TrackedGroup.MESSAGES, "Hold notifications in the bell",
                "eumeter's switch, eumessages listens · every notification is held on this computer, two weeks at most.",
                TrackedControl.Switch(bell.always) { on -> DesktopBell.setSettings(DesktopBell.settings.value.copy(always = on)) },
            )
            out += TrackedRow(
                "eumeter.bell.keep", TrackedGroup.MESSAGES, "A copy of what arrives, kept in the bell",
                "eumeter's choice, eumessages listens · kept on this computer, two weeks at most. In Settings › Notifications.",
                TrackedControl.Elsewhere(
                    when (bell.keep) { NotifBell.KEEP_ALL -> "Every notification"; NotifBell.KEEP_MESSAGES -> "Only conversations"; else -> "None" },
                    "Settings", openSettings,
                ),
            )
            for (room in rooms) {
                val uid = room.optString("uid")
                val key = "bell:$uid"
                if (rules(uid).onlyInBell) roomsShown += key
                if (key in roomsShown) out += TrackedRow(
                    "room.$key", TrackedGroup.MESSAGES, "Hold notifications during ${room.optString("name").ifBlank { "Room" }}'s sessions",
                    "the room's own rule · held in the bell while a session of it runs on the device it was started on.",
                    TrackedControl.Switch(rules(uid).onlyInBell) { on -> setRule(uid) { it.copy(onlyInBell = on) } },
                )
            }
            stated("eumessages.inbox", TrackedGroup.MESSAGES, EuApps.EUMESSAGES, "Chats in eumessages",
                "eumessages · read from the desktop's notifications (the programs you switched on there) into its own store on this computer.", null)
            theirs("eumessages.use", TrackedGroup.MESSAGES, EuApps.EUMESSAGES, "When messages arrived, and through which program",
                "eumessages hands eumeter · one row per message that arrived: its time and its program, never who, never what; kept in your record (messages-use/). In eumessages: Settings › What is kept.",
                "use", read = offersUse(EuApps.EUMESSAGES))
            // which programs it reads, each eumessages' own switch (its Settings › Messages come from / Other programs that notify)
            val read = "eumessages · what this program's notifications say is gathered into eumessages on this computer."
            out += com.eumeter.ui.tracked.Tracked.eachNamed("eumessages.", TrackedGroup.MESSAGES, named(EuApps.EUMESSAGES, "from:").orEmpty(),
                name = { "Messages from ${it.name}" }, line = { read }) { id, on -> DeskSwitches.set(EuApps.EUMESSAGES, id, on) }
            out += com.eumeter.ui.tracked.Tracked.eachNamed("eumessages.", TrackedGroup.MESSAGES, named(EuApps.EUMESSAGES, "other:").orEmpty(),
                name = { "Notifications from ${it.name}" }, line = { "$read Off until you switch it on." }) { id, on -> DeskSwitches.set(EuApps.EUMESSAGES, id, on) }
        }

        // ── Weather ──────────────────────────────────────────────────────
        if (euweather) {
            theirs("euweather.keep", TrackedGroup.WEATHER, EuApps.EUWEATHER, "The weather you lived through",
                "euweather · each hour gone by at your place, no coordinates, kept in euweather on this computer. In euweather: Settings › Weather history.", "history_keep")
            theirs("euweather.use", TrackedGroup.WEATHER, EuApps.EUWEATHER, "Weather history in your record",
                "euweather hands eumeter · the same hours as metrics; kept in your record (weather-use/). Needs the history above.",
                "history_offer", read = offersUse(EuApps.EUWEATHER))
        }

        // ── Time ─────────────────────────────────────────────────────────
        if (eutime) theirs("eutime.use", TrackedGroup.TIME, EuApps.EUTIME, "Stopwatch runs, laps and timers",
            "eutime hands eumeter · one row for each, with its name; kept in your record (clock-use/). In eutime: Data.",
            "use", read = offersUse(EuApps.EUTIME))

        // programs the person let add to eumeter without asking: each under the kind of thing it adds
        for (key in DesktopCapture.allowed.value.keys) {
            val entries = key.endsWith(DesktopCapture.ENTRIES)
            val app = EuApps.byName(key.removeSuffix(DesktopCapture.ENTRIES))
            if (app != null && !installed(app)) continue
            out += TrackedRow(
                "capture.$key",
                when (app) { EuApps.EUMESSAGES -> TrackedGroup.MESSAGES; EuApps.EUTIME -> TrackedGroup.TIME; else -> TrackedGroup.USE },
                "${app?.name ?: key} adds ${if (entries) "entries" else "reminders"} without asking",
                "eumeter · you allowed this once. Turned off, eumeter asks again next time.",
                TrackedControl.Switch(true) { on -> if (!on) DesktopCapture.revoke(key) },
            )
        }

        // ── Files ────────────────────────────────────────────────────────
        if (installed(EuApps.EUFILES)) stated("eufiles.inventory", TrackedGroup.FILES, EuApps.EUFILES, "Lists of your linked folders",
            "eufiles · names, sizes and dates, written into your record (eufiles/inventory/) so your other devices can see them.", null)
        if (installed(EuApps.EUVIEW)) theirs("euview.recents", TrackedGroup.FILES, EuApps.EUVIEW, "Files you opened",
            "euview · kept on this computer only. In euview: Settings › Remember the files I open.", "keep_recents")

        // ── Sync and backups ─────────────────────────────────────────────
        if (eusync) stated("eusync.record", TrackedGroup.SYNC, EuApps.EUSYNC, "Your record, carried by eusync",
            "eusync · your record's folder and shared rooms, to the Drive or server you chose there.",
            onOff(EusyncCarried.active()))
        // only once the running eusync answers: an older one has no such row
        if (eusync && switchesOf(EuApps.EUSYNC)?.containsKey("runs") == true) theirs("eusync.runs", TrackedGroup.SYNC, EuApps.EUSYNC, "eusync runs on its own",
            "eusync · carries what changed by itself. Off, nothing runs on its own; Quick sync and Full check still work. In eusync: Runs on its own.", "runs")
        if (eusync && euweather) theirs("euweather.carry", TrackedGroup.SYNC, EuApps.EUWEATHER, "Saved weather places, carried by eusync",
            "euweather · your saved places, to your other devices. In euweather: Settings › Your other devices.", "carry")
        if (installed(EuApps.EUSAFE)) out += com.eumeter.ui.tracked.TrackedShared.eusafe(named(EuApps.EUSAFE), phone = false,
            { id, on -> DeskSwitches.set(EuApps.EUSAFE, id, on) }) { open(EuApps.EUSAFE) }

        // ── What leaves this device ──────────────────────────────────────
        out += TrackedRow("eumeter.leaves", TrackedGroup.LEAVES, "From eumeter itself: nothing",
            "eumeter never uses the internet. Your record leaves this computer only through eusync.",
            TrackedControl.Elsewhere(null))
        if (euweather) stated("euweather.leaves", TrackedGroup.LEAVES, EuApps.EUWEATHER, "Your places, to the weather service",
            "euweather · a place's coordinates rounded to about 1 km go to Open-Meteo for each forecast; no account. Radar and satellite pictures come from RainViewer and NASA.", null)
        if (eumessages) stated("eumessages.leaves", TrackedGroup.LEAVES, EuApps.EUMESSAGES, "Messages you send and receive",
            "eumessages · through the services themselves once you link them there (WhatsApp, Signal), and to and from your phone over Bluetooth if you linked it.", null)
        if (installed(EuApps.EUMAIL)) stated("eumail.leaves", TrackedGroup.LEAVES, EuApps.EUMAIL, "Mail", "eumail · to and from your own mail providers.", null)
        if (installed(EuApps.EUBROWSER)) stated("eubrowser.leaves", TrackedGroup.LEAVES, EuApps.EUBROWSER, "Browsing", "eubrowser · the sites you visit.", null)
        return out
    }
}
