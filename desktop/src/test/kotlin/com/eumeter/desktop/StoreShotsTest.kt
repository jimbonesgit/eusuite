package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.CabinetOps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.store.RoomOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.TileChannel
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.TileSource
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import kotlin.random.Random

/**
 * THE STORE'S PICTURES OF eumeter (store/README.md): the real window over a record that never happened. Runs only
 * when STORE_SHOTS names a folder; the record it makes is left in `<folder>/eumeter-record`, so the phone app can be
 * pointed at the same one. Run it with TZ set to a place where it is mid-morning: the greeting and today's figures follow the clock. Nothing here reads anybody's record.
 */
class StoreShotsTest {
    private val out: File? = System.getenv("STORE_SHOTS")?.let(::File)
    private val day = 86_400_000L
    private val rnd = Random(7)

    /** Today at [h]:[m], [ago] days back. */
    private fun at(ago: Int, h: Int, m: Int = 0): Long = Calendar.getInstance().apply {
        if (get(Calendar.HOUR_OF_DAY) < 10) add(Calendar.DAY_OF_YEAR, -1)   // (today's entries must have happened)
        add(Calendar.DAY_OF_YEAR, -ago); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val bar = TileChannels(TileChannel(on = false), TileChannel(on = true))
    private fun from(f: FillFrom, s: TileSource = TileSource.Goal) = TileChannels(TileChannel(on = false), TileChannel(on = true, follow = s, from = f))

    private lateinit var s: DesktopStore
    private val uids = mutableMapOf<String, String>()

    private fun add(f: MetricForm, col: Int, row: Int, w: Int, h: Int, page: Int = 0, drawer: String? = null, look: String = "{}"): JSONObject {
        val m = Ops.saveMetricForm(s, f)
        uids[f.name] = m.optString("uid")
        PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id"), w, h, page, look, drawer)
        place(last(), col, row, w, h, page)
        return m
    }
    private fun last() = PanelOps.panelsOf(s.ownLayoutOrRoom()!!).last().optLong("id")
    private fun place(id: Long, col: Int, row: Int, w: Int, h: Int, page: Int) { s.editOwnLayout {
        PanelOps.panelsOf(this).first { it.optLong("id") == id }.put("gridCol", col).put("gridRow", row).put("gridColSpan", w).put("gridRowSpan", h).put("gridPage", page).apply { if (s.roomMode) put("roomUid", s.roomUid) }
    } }
    private fun widget(name: String, k: WidgetKind, col: Int, row: Int, page: Int, w: Int = 1, h: Int = 1) {
        val m = add(MetricForm(name = name, inputType = PanelInputType.WIDGET), col, row, w, h, page)
        s.editRow("metrics", m.optString("uid")) { put("config", WidgetSpec(k).toConfig(null)) }
    }

    private fun seed(dir: File) {
        s = DesktopStore(dir, writerId = Prefs.writerId, deviceName = "Laptop").also { it.load() }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", JSONArray()).put("panelMetrics", JSONArray()))
        val N = PanelInputType.NUMERIC; val B = PanelInputType.BOOLEAN

        val stretch = add(MetricForm(name = "Stretch", inputType = B, icon = "🤸", completeColorHex = "#D4860A", boolGoalType = "target", boolGoalValue = "true"), 0, 0, 3, 2, 0)
        val water = add(MetricForm(name = "Water", inputType = N, unit = "glasses", entryMethod = "tap", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "8", completeColorHex = "#4FA3C7", tileChannels = from(FillFrom.BOTTOM)), 3, 0, 3, 2, 0)
        val mood = add(MetricForm(name = "Mood", inputType = PanelInputType.MULTIPLE_CHOICE, multipleChoiceOptions = listOf("Low", "Even", "Bright"), completeColorHex = "#B9785A"), 5, 2, 3, 2, 0)
        val read = add(MetricForm(name = "Reading", inputType = N, unit = "min", entryMethod = "free", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "30", completeColorHex = "#9A7BC8", tileChannels = bar), 0, 2, 5, 2, 0)
        val todo = add(MetricForm(name = "Saturday", inputType = PanelInputType.TODO, noteColourMode = "checkProgress", completeColorHex = "#7FA45C"), 0, 4, 4, 4, 0)
        val ideas = add(MetricForm(name = "Ideas", inputType = PanelInputType.NOTE, resetMode = "none"), 4, 4, 4, 4, 0)
        add(MetricForm(name = "Wake", inputType = PanelInputType.ALARM, alarmItems = listOf(AlarmEditItem(type = "weekly", time = "07:10", weekdays = listOf("MON", "TUE", "WED", "THU", "FRI")))), 0, 8, 3, 2, 0)
        add(MetricForm(name = "Tea", inputType = PanelInputType.TIMER, timerLength = "4:00"), 3, 8, 2, 2, 0)
        widget("Torch", WidgetKind.FLASHLIGHT, 5, 8, 0); widget("Camera", WidgetKind.CAMERA, 6, 8, 0); widget("Music", WidgetKind.MUSIC, 7, 8, 0)
        widget("Maps", WidgetKind.MAPS, 5, 9, 0); widget("Files", WidgetKind.FILES, 6, 9, 0); widget("Sums", WidgetKind.CALCULATOR, 7, 9, 0)

        val walk = add(MetricForm(name = "Walk", inputType = N, unit = "km", allowDecimals = true, entryMethod = "slider", sliderMax = "15", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "20", resetMode = "fixed", fixedPeriodType = "weekly", completeColorHex = "#7FA45C", tileChannels = bar), 0, 10, 5, 2, 0)
        val sleep = add(MetricForm(name = "Sleep", accumulate = false, inputType = N, unit = "h", allowDecimals = true, entryMethod = "slider", sliderMax = "12", numericGoalType = "threshold", goalValue = "7.5", completeColorHex = "#5E78B8", tileChannels = TileChannels(TileChannel(follow = TileSource.Value(4.0, 8.5)))), 5, 10, 3, 2, 0)
        val guitar = add(MetricForm(name = "Guitar", inputType = N, unit = "min", entryMethod = "tap", tapIncrement = "10", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "40", completeColorHex = "#C8536A", tileChannels = TileChannels(TileChannel(follow = TileSource.Reversed(TileSource.Fresh(48.0))), TileChannel(on = true, from = FillFrom.RIGHT))), 0, 12, 3, 2, 0)
        val plants = add(MetricForm(name = "Water the plants", inputType = B, resetMode = "rolling", periodValue = "3", periodUnit = "days", completeColorHex = "#5FA08A", tileChannels = from(FillFrom.TOP, TileSource.Reversed(TileSource.PeriodPassed))), 3, 12, 5, 2, 0)
        val coffee = add(MetricForm(name = "Coffee", inputType = N, entryMethod = "tap", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "3", goalDirection = "under", completeColorHex = "#A9713F", unit = "cup"), 6, 0, 2, 2, 0)
        val wt = add(MetricForm(name = "Weight", accumulate = false, inputType = N, unit = "kg", allowDecimals = true, entryMethod = "free", resetMode = "none", completeColorHex = "#A39787"), 5, 6, 3, 2, 1)
        val gr = add(MetricForm(name = "Grateful for", inputType = PanelInputType.STRING, completeColorHex = "#D9A441"), 0, 4, 8, 2, 1)
        add(MetricForm(name = "Call Ana", inputType = PanelInputType.REMINDER, reminderItems = listOf(com.eumeter.ui.util.ReminderEditItem(text = "Call Ana"))), 0, 6, 5, 2, 1)
        // one tile of three metrics, and a page of the ways a tile can show itself
        PanelOps.addPanelForMetric(s, stretch.optString("uid"), stretch.optLong("id"), 8, 3, 1, "{\"panelName\":\"Morning\"}")
        last().let { id -> place(id, 0, 8, 8, 3, 1); PanelOps.setMetrics(s, id, listOf(stretch, water, read).map { it.optString("uid") }, listOf(stretch, water, read).associate { it.optString("uid") to it.optLong("id") }) }
        val looks = listOf(
            Triple("Colour deepens", "#D4860A", TileChannels()),
            Triple("Bar from the left", "#4FA3C7", bar),
            Triple("Bar from below", "#7FA45C", from(FillFrom.BOTTOM)),
            Triple("Both at once", "#9A7BC8", TileChannels(TileChannel(), TileChannel(on = true, from = FillFrom.BOTTOM))),
            Triple("From the right", "#C8536A", from(FillFrom.RIGHT)),
            Triple("Time left today", "#5E78B8", from(FillFrom.TOP, TileSource.Reversed(TileSource.PeriodPassed))),
            Triple("Fades as it ages", "#D98CB3", TileChannels(TileChannel(follow = TileSource.Fresh(12.0)))),
            Triple("Goal of another", "#5FA08A", from(FillFrom.LEFT, TileSource.Of(water.optString("uid"), TileSource.Goal))),
            Triple("Two goals, averaged", "#B9785A", from(FillFrom.BOTTOM, TileSource.Mean(listOf(TileSource.Of(water.optString("uid"), TileSource.Goal), TileSource.Of(read.optString("uid"), TileSource.Goal))))),
            Triple("A quiet tile", "#8C8072", TileChannels(TileChannel(on = false))),
        ).mapIndexed { i, (n, c, ch) -> add(MetricForm(name = n, inputType = N, entryMethod = "tap", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "10", completeColorHex = c, tileChannels = ch), (i % 2) * 4, (i / 2) * 2, 4, 2, 2) }
        looks.forEachIndexed { i, m -> repeat(listOf(6, 4, 7, 5, 8, 3, 6, 2, 5, 4)[i]) { k -> Ops.logEntry(s, m, valueInt = 1, timestamp = at(0, 7 + k / 4, 10 + k)) } }

        for (ago in 34 downTo 0) {
            val wk = (at(ago, 12) / day) % 7
            if (rnd.nextInt(100) < 78 || ago < 3) Ops.logEntry(s, stretch, valueBool = true, timestamp = at(ago, 7, 20 + rnd.nextInt(30)))
            repeat(if (ago == 0) 5 else 5 + rnd.nextInt(4)) { i -> Ops.logEntry(s, water, valueInt = 1, timestamp = at(ago, if (ago == 0) 6 + i else 8 + i, rnd.nextInt(50))) }
            repeat(1 + rnd.nextInt(3)) { i -> Ops.logEntry(s, coffee, valueInt = 1, timestamp = at(ago, 7 + i * (if (ago == 0) 1 else 3), rnd.nextInt(40))) }
            Ops.logEntry(s, mood, valueText = listOf("Low", "Even", "Even", "Bright", "Bright")[rnd.nextInt(5)].let { if (ago == 0) "Bright" else it }, timestamp = at(ago, 9, 5))
            if (rnd.nextInt(100) < 80 || ago == 0) Ops.logEntry(s, read, valueInt = if (ago == 0) 24 else 8L + rnd.nextInt(40), timestamp = at(ago, if (ago == 0) 8 else 21, rnd.nextInt(50)), note = if (ago == 2) "Finished the chapter on tides" else null)
            if (rnd.nextInt(100) < 60 || ago < 2) Ops.logEntry(s, walk, valueNumeric = (20 + rnd.nextInt(60)) / 10.0, timestamp = at(ago, if (ago == 0) 9 else 17, rnd.nextInt(50)))
            Ops.logEntry(s, sleep, valueNumeric = ((if (wk < 2) 78 else 68) + rnd.nextInt(16) - 6) / 10.0, timestamp = at(ago, 7, 12))
            if (rnd.nextInt(100) < 55 || ago == 1) Ops.logEntry(s, guitar, valueInt = 10L * (1 + rnd.nextInt(5)), timestamp = at(ago, if (ago == 0) 9 else 19, rnd.nextInt(50)))
            if (ago % 3 == 1) Ops.logEntry(s, plants, valueBool = true, timestamp = at(ago, 10, 4))
            if (ago % 4 == 0) Ops.logEntry(s, wt, valueNumeric = 70.4 - (34 - ago) * 0.03 + rnd.nextInt(5) / 10.0, timestamp = at(ago, 7, 30))
            if (rnd.nextInt(100) < 50 || ago == 0) Ops.logEntry(s, gr, valueText = listOf("The long light on the way home", "Soup from Ana", "A quiet train", "Tom called", "First ice on the lake")[rnd.nextInt(5)], timestamp = at(ago, if (ago == 0) 9 else 22, 10))
        }
        Ops.appendStandingVersion(s, todo, "- [x] Wash the windows\n- [x] Call Ana\n- [ ] Mend the gate\n- [ ] Bread, lemons, rice\n- [ ] Choir at 18:00")
        Ops.appendStandingVersion(s, ideas, "A map of every bench by the river\n\nSing the **low part** first, then add words")
        for (h in listOf(62, 71, 58, 80, 72)) Ops.logPulse(s, h, null, null)
        for (c in listOf(0xFF4FA3C7, 0xFFD4860A, 0xFF7FA45C)) Ops.logHue(s, c.toInt(), null)
        Ops.addQuickNote(s, "The bakery by the bridge opens at six.", "places")
        Ops.addWordNote(s, "petrichor", null)

        // A cabinet, with drawers, a note of some length and a list.
        val house = CabinetOps.createDrawer(s, "House", null)
        PanelOps.addDoorPanel(s, CabinetOps.doorConfig(house.optString("uid"), "House"), null)
        place(last(), 0, 0, 4, 4, 1)
        val h = house.optString("uid"); uids["House"] = h
        for ((i, n) in listOf("Garden", "Repairs", "Bills").withIndex()) {
            val d = CabinetOps.createDrawer(s, n, h); uids[n] = d.optString("uid")
            PanelOps.addDoorPanel(s, CabinetOps.doorConfig(d.optString("uid"), n), h)
            place(last(), (i % 2) * 4, (i / 2) * 3, 4, 3, 0)
        }
        fun note(name: String, text: String, drawer: String, col: Int, row: Int, w: Int = 2, hh: Int = 2, type: PanelInputType = PanelInputType.NOTE): JSONObject {
            val m = add(MetricForm(name = name, inputType = type, resetMode = "none", noteColourMode = if (type == PanelInputType.TODO) "checkProgress" else "auto", completeColorHex = if (type == PanelInputType.TODO) "#7FA45C" else ""), col, row, w, hh, 0, drawer)
            s.editRow("metrics", m.optString("uid")) { put("config", JSONObject(optString("config", "{}")).put("drawerUid", drawer).toString()) }
            Ops.appendStandingVersion(s, s.row("metrics", m.optString("uid"))!!, text)
            return m
        }
        note("Paint colours", "Kitchen: warm white, eggshell\nHall: clay\nGate: the dark green", h, 4, 3, 4, 3)
        note("Jobs", "- [x] Clean the gutters\n- [x] Oil the hinges\n- [ ] New washer, bath tap\n- [ ] Draught under the back door", h, 0, 6, 8, 4, PanelInputType.TODO)
        val g = uids["Garden"]!!
        val plan = note("Garden plan", "# Garden plan\n\nThe long bed gets the morning sun, so the **beans** go there this year and the herbs move by the kitchen door.\n\n## Before March\n\n- [x] Turn the compost\n- [x] Order seed potatoes\n- [ ] Mend the cold frame\n- [ ] Ask Tom for the ladder\n\n## What goes where\n\nLong bed: beans, then garlic after them.\nRound bed: lavender stays. *Nothing tall on the south side.*\nBy the wall: the fig, if it lives.\n\n> Last frost here is usually the second week of April.", g, 0, 0, 8, 5)
        val v = s.entriesOf(plan.optString("uid")).last()
        Ops.appendStandingVersion(s, s.row("metrics", plan.optString("uid"))!!, v.optString("valueText").replace("- [ ] Mend the cold frame", "- [x] Mend the cold frame"), listOf(v.optString("uid")))

        // A room with a colour of its own.
        val (room, rdir) = RoomOps.createRoom(s, "Cello", JSONObject().put("requireSession", false).put("bannerColorHex", "#8A63C9").toString())
        PanelOps.addDoorForRoom(s, room.optString("uid"), "Cello", null)
        place(last(), 4, 0, 4, 4, 1)
        val main = s
        s = DesktopStore(rdir, Prefs.writerId, deviceName = "Laptop", roomMode = true).also { it.load(); it.roomUid = room.optString("uid") }
        s.ensureOwnRoomLayout()
        val sc = add(MetricForm(name = "Scales", inputType = N, unit = "min", entryMethod = "tap", tapIncrement = "5", numericGoalType = "threshold", numericGoalSubtype = "total", goalValue = "20", completeColorHex = "#8A63C9", tileChannels = from(FillFrom.BOTTOM)), 0, 0, 4, 4)
        val bow = add(MetricForm(name = "Bow hold", inputType = N, entryMethod = "slider", sliderMin = "1", sliderMax = "7", completeColorHex = "#B68BE0"), 4, 0, 4, 2)
        val warm = add(MetricForm(name = "Warm up", inputType = B, completeColorHex = "#8A63C9"), 4, 2, 4, 2)
        val teach = add(MetricForm(name = "Teacher said", inputType = PanelInputType.NOTE, resetMode = "none"), 0, 4, 8, 4)
        add(MetricForm(name = "Metronome break", inputType = PanelInputType.TIMER, timerLength = "5:00"), 0, 8, 4, 2)
        val piece = add(MetricForm(name = "Bars learned", inputType = N, unit = "bars", entryMethod = "tap", resetMode = "none", numericGoalType = "threshold", goalValue = "64", completeColorHex = "#D98CB3", tileChannels = bar), 4, 8, 4, 2)
        for (i in 1..3) Ops.logEntry(s, sc, valueInt = 5); Ops.logEntry(s, bow, valueInt = 5); Ops.logEntry(s, warm, valueBool = true); Ops.logEntry(s, piece, valueInt = 41)
        Ops.appendStandingVersion(s, teach, "Elbow leads, the hand follows. Slow bows on the **open C** until the sound stops shaking, then add the third.")
        uids["room"] = rdir.absolutePath
        s = main
    }

    private fun shot(name: String, w: Int, h: Int, ms: Long = 2500, density: Float = 2f, workspaces: JSONArray) {
        Prefs.setWorkspacesJson(workspaces.toString())
        val st = DesktopStore(s.folder, writerId = Prefs.writerId, deviceName = "Laptop").also { it.load() }
        val scene = ImageComposeScene(width = (w * density).toInt(), height = (h * density).toInt(), density = Density(density)) {
            EumeterTheme { MainScaffold(st, onRelink = {}) }
        }
        try {
            val t0 = System.nanoTime(); val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { scene.render(System.nanoTime() - t0).close(); Thread.sleep(8) }
            File(out, "$name.png").writeBytes(scene.render(System.nanoTime() - t0).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }
    private fun tab(t: String, active: Boolean = false, deep: String = "", note: String = "", drawer: String = "", room: String = "", title: String = "") =
        JSONObject().put("tab", t).put("active", active).put("deepTab", t).put("deep", deep).put("note", note).put("drawer", drawer).put("room", room).put("titleTab", t).put("title", title)

    @Test
    fun pictures() {
        assumeTrue(out != null)
        out!!.mkdirs()
        // (a new folder each time: a store heals a known folder from its own copy of it)
        val dir = java.nio.file.Files.createTempDirectory("store-record").toFile()
        seed(dir)
        File(out, "eumeter-record").let { it.deleteRecursively(); dir.copyRecursively(it) }
        // A stand-in for eusync, so the home has no line about it being closed.
        val port = java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        File(System.getenv("XDG_CONFIG_HOME"), "eusync").apply { mkdirs() }.resolve("instance.port").writeText(port.localPort.toString())
        kotlin.concurrent.thread(isDaemon = true) { runCatching { while (true) port.accept().use { c -> c.soTimeout = 500; runCatching { c.getInputStream().bufferedReader().readLine(); c.getOutputStream().write("idle\n".toByteArray()) } } } }
        fun strip(vararg on: JSONObject) = JSONArray().apply { on.forEach { put(it) } }
        val note = tab("STANDING", note = uids["Garden plan"]!!, title = "Garden plan")
        shot("eumeter-computer-home", 1060, 880, workspaces = strip(tab("HOME", true), note))
        shot("eumeter-computer-data", 1200, 860, workspaces = strip(tab("HOME"), tab("METRICS", true, deep = "data:" + uids["Sleep"]), note))
        shot("eumeter-computer-cabinet", 1200, 800, workspaces = strip(tab("HOME", true, drawer = uids["House"]!!, title = "House"), note))
        shot("eumeter-computer-note", 1200, 800, workspaces = strip(tab("HOME"), tab("STANDING", true, note = uids["Garden plan"]!!, title = "Garden plan")))
        shot("eumeter-computer-log", 1200, 800, workspaces = strip(tab("HOME"), tab("LOG", true)))
        shot("eumeter-computer-room", 1200, 800, workspaces = strip(tab("HOME"), tab("HOME", true, room = uids["room"]!!, title = "Cello")))
        shot("eumeter-computer-look", 1200, 900, workspaces = strip(tab("HOME"), tab("METRICS", true, deep = "editor:" + uids["Guitar"], title = "Guitar")))
        shot("eumeter-computer-weeks", 1200, 860, workspaces = strip(tab("HOME"), tab("METRICS", true, deep = "data:" + uids["Reading"]), note))
        shot("eumeter-computer-cabinets", 1200, 800, workspaces = strip(tab("HOME"), tab("CABINETS", true)))
        shot("eumeter-computer-goals", 1200, 800, workspaces = strip(tab("HOME"), tab("GOALS", true)))
        port.close(); dir.deleteRecursively()
    }
}
