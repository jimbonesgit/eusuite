package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.eumeter.common.EuApps
import com.eumeter.ui.panel.widgetKindIcon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.renderId
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.widget.WidgetHost
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import com.eumeter.ui.widget.normalisedUrl

/**
 * The desktop's widget actions (see ui-core Widgets.kt). Native here: the
 * flashlight (a white screen, backlight at full, until any key or click),
 * the app drawer (this computer's programs), the live clock, and every
 * basic this computer has an OBVIOUS COUNTERPART for (DesktopCounterparts:
 * the browser, Settings, the camera, Files…). Everything else works once
 * LINKED here — a web address or a command — and is faded until then; a
 * tap on a faded one asks, right there, whether to pick the program it
 * should open on this computer. A web address chosen on the phone works
 * here too.
 */
class DesktopWidgetHost(
    private val store: DesktopStore,
    /** Opens one of eumeter's own links in the tab the tile is in. */
    private val openHere: () -> ((com.eumeter.common.EuLink) -> Boolean)? = { com.eumeter.desktop.FamilyDoor.onOpen },
    /** Is this family app on this computer: laid where the family lays programs, or running. */
    internal val isHere: (EuApps.App) -> Boolean = { app ->
        app == EuApps.EUMETER || com.eumeter.desk.FamilyOpen.program(app.program) != null || com.eumeter.desk.XdgPaths.socket(app.name).exists()
    },
) : WidgetHost {
    /** A website tile can count visits here: this computer reads eubrowser's rows (BrowserUseFiles). */
    override val browserCounts: Boolean get() = com.eumeter.desktop.store.BrowserUseFiles.available()
    var settings by mutableStateOf<Triple<String, String, WidgetSpec>?>(null)
    /** A faded widget was clicked: (metric uid, name, spec) — the direct ask to link it here. */
    var linkAsk by mutableStateOf<Triple<String, String, WidgetSpec>?>(null)
    /** Open [linkAsk] straight on the program list (after "Something else"). */
    var linkAskPicking = false
    /** A basic with a guessed counterpart, clicked for the first time: use it, or change it. */
    var counterpartAsk by mutableStateOf<Triple<String, String, WidgetSpec>?>(null)
    var drawer by mutableStateOf<WidgetSpec?>(null)
    /** A restart or shutdown about to run: asked first, every time. */
    var powerConfirm by mutableStateOf<Triple<Long, String, WidgetSpec>?>(null)
    var flashlight by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    /** A press on a tile whose family app is not on this computer: which one ([com.eumeter.ui.widget.FamilyAbsentDialog]). */
    var absent by mutableStateOf<EuApps.App?>(null)

    init {
        // Finding the counterparts means reading the menu and asking the
        // desktop; done once, off the first paint.
        kotlin.concurrent.thread(isDaemon = true, name = "widget-counterparts") {
            WidgetKind.basics.forEach { DesktopCounterparts.of(it) }
        }
    }

    private fun native(kind: WidgetKind) = kind == WidgetKind.FLASHLIGHT || kind == WidgetKind.APPS || kind == WidgetKind.CLOCK ||
        kind == WidgetKind.INFO

    override fun available(spec: WidgetSpec): Boolean = when (spec.kind) {
        // A family link works where its app is on this computer; elsewhere it wears that app's mark, faded.
        WidgetKind.LINK -> familyApp(spec)?.let(::here) == true
        // A phone's pinned shortcut belongs to that phone.
        WidgetKind.SHORTCUT -> false
        // A routine's tile works while its routine is here (record data: every device has it).
        WidgetKind.ROUTINE -> com.eumeter.ui.routine.RoutineTiles.runs(spec.routineUid)
        else -> when (val app = familyApp(spec)) {
            null -> native(spec.kind) || spec.desktopTarget.isNotBlank() || opens(spec)?.let(::here) == true || spec.url.isNotBlank() ||
                DesktopCounterparts.of(spec.kind) != null
            // a command of a family app that is not here any more is no way in: the app itself is, wherever it is laid now
            else -> here(app) || runs(spec.desktopTarget) || spec.url.isNotBlank()
        }
    }

    /**
     * THE FAMILY APP A PRESS OPENS here: the tile's own ([familyApp]), whichever device made it and whatever its old
     * command; or the one a basic was pointed at (its command here, else the phone's choice). Null: nobody's of the family.
     */
    private fun opens(spec: WidgetSpec): EuApps.App? =
        if (!spec.kind.basic) familyApp(spec)
        else if (spec.desktopTarget.isNotBlank()) EuApps.forTarget(spec.desktopTarget) else spec.familyApp

    /** Installed or running on this computer (eumeter always is); a tile asks this while it is drawn, so files only. */
    private fun here(app: EuApps.App): Boolean { appsRev; return isHere(app) }

    /** The very command [target] can be run as it stands: its program is there. */
    private fun runs(target: String): Boolean {
        val word = EuApps.programOf(expand(target))
        return when {
            word.isBlank() || isAddress(target) -> false
            word.contains('/') -> java.io.File(word).let { it.isFile && it.canExecute() }
            else -> DesktopCounterparts.onPath(word)
        }
    }

    override var appsRev by mutableStateOf(0)
        private set
    @Volatile private var familyWas: List<Boolean>? = null
    private val familyLooking = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Looks which family apps are here, off the UI thread; the tiles already drawn follow when one came or went. */
    fun refreshFamily() {
        if (!familyLooking.compareAndSet(false, true)) return
        kotlin.concurrent.thread(isDaemon = true, name = "widget-family-here") {
            try {
                val now = EuApps.ALL.map(isHere)
                if (familyWas != null && familyWas != now) appsRev++
                familyWas = now
            } finally { familyLooking.set(false) }
        }
    }

    override fun torchOn(): Boolean = flashlight

    /** A reminder that notified here and is still waiting (DesktopNotifs):
     *  its dot, until answered, dismissed or an hour old. Only in the store
     *  that holds its firing — reminders fire in the main record, so a room
     *  sharing a metric id never borrows the dot. */
    override fun metricHasNotification(metricId: Long): Boolean {
        val s = com.eumeter.desktop.store.DesktopNotifs.shown[metricId] ?: return false
        return store.row(com.eumeter.desktop.model.T.ENTRIES, s.fireUid)?.isNull("valueInt") == true
    }

    /** THE SHADE'S SWITCHES, the desktop's side of the phone's (Jim,
     *  2026-11-03): lit when on, where this computer will say — on Linux,
     *  NetworkManager, rfkill, GNOME's settings, PipeWire. Only the kinds a
     *  panel has asked about are read, so a home without them costs nothing.
     *  Absent = can't tell; the panel is a plain shortcut then. */
    private var switches by mutableStateOf<Map<WidgetKind, Boolean>>(emptyMap())
    /** WHAT A CLICK SAID IT WOULD BE, shown at once (Jim, 2026-11-09:
     *  "change the colour instantly and let the action effect catch up").
     *  The face wears this until the real read agrees, the flip fails, or
     *  [SETTLE_MS] pass — then the truth shows, whatever it is. */
    private var expected by mutableStateOf<Map<WidgetKind, Boolean>>(emptyMap())
    private val askedSwitches = java.util.concurrent.ConcurrentHashMap.newKeySet<WidgetKind>()
    private val switchReading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val switchReadLock = Any()
    private val expectedLock = Any()
    /** Promise (or retire, with null) what [kind] is about to be. */
    private fun expect(kind: WidgetKind, on: Boolean?) = synchronized(expectedLock) {
        expected = if (on == null) expected - kind else expected + (kind to on)
    }
    override fun switchOn(kind: WidgetKind): Boolean? {
        if (askedSwitches.add(kind)) refreshSwitches()
        return expected[kind] ?: switches[kind]
    }
    /** Re-reads the asked switches off the UI thread; one read at a time. */
    fun refreshSwitches() {
        if (askedSwitches.isEmpty() || !switchReading.compareAndSet(false, true)) return
        kotlin.concurrent.thread(isDaemon = true, name = "widget-switches") {
            try { readSwitchesNow() } finally { switchReading.set(false) }
        }
    }
    /** The read itself, on the calling (background) thread; serialised. A
     *  truth that matches what a click promised retires the promise. */
    private fun readSwitchesNow() = synchronized(switchReadLock) {
        val now = DesktopSwitches.read(askedSwitches.toSet())
        if (now != switches) switches = now
        synchronized(expectedLock) {
            val settled = expected.filter { (k, v) -> now[k] == v }.keys
            if (settled.isNotEmpty()) expected = expected - settled
        }
    }

    /** The linked program's own icon, once one is picked (DesktopIcons); a family app's, as the phone draws it (FamilyMarks). */
    override fun iconFor(spec: WidgetSpec): androidx.compose.ui.graphics.ImageBitmap? =
        familyApp(spec)?.let(FamilyMarks::of) ?: spec.desktopTarget.takeIf { it.isNotBlank() }?.let { DesktopApps.byExec(it)?.icon }?.let { DesktopIcons.load(it) }

    override fun cachedIconFor(spec: WidgetSpec): androidx.compose.ui.graphics.ImageBitmap? = familyApp(spec)?.let(FamilyMarks::read)

    // The panels render under the uid-derived id (Rows.renderId), not the
    // row's numeric id — matching the latter found nothing, so a click on a
    // faded widget asked nothing (Jim, 2026-10-27: "absolutely nothing").
    private fun uidOf(metricId: Long): String? =
        store.rows(T.METRICS).firstOrNull { it.renderId == metricId || it.optLong("id") == metricId }?.optString("uid")

    /** A faded widget's click: the direct ask (Jim, 2026-10-26), not a settings form. */
    override fun configure(metricId: Long, name: String, spec: WidgetSpec) {
        // A routine tile whose routine is gone has nothing to link (its gear removes it).
        if (spec.kind == WidgetKind.ROUTINE) { java.awt.Toolkit.getDefaultToolkit().beep(); return }
        val app = familyApp(spec)
        if (app != null) {
            // not on this computer: said plainly, with euinstaller's page of it one press further (its gear can still link something else)
            if (!isHere(app)) { absent = app; return }
            // it came since the tile was drawn
            if (spec.kind != WidgetKind.SHORTCUT) { refreshFamily(); run(metricId, name, spec); return }
        }
        linkAskPicking = false
        // Named for the app it is, even when the panel is only called "App".
        linkAsk = Triple(uidOf(metricId) ?: return, com.eumeter.ui.panel.unlinkedAppName(name, spec), spec)
    }

    override fun run(metricId: Long, name: String, spec: WidgetSpec) {
        // A ROUTINE'S TILE: runs it now, through the engine's own "Run now" (its face's "Ran …" is the answer).
        if (spec.kind == WidgetKind.ROUTINE) {
            if (com.eumeter.ui.routine.RoutineTiles.run?.invoke(spec.routineUid) != true) java.awt.Toolkit.getDefaultToolkit().beep()
            return
        }
        // A FILE PANEL: the file goes to eufiles (here, the backup copy, or "it's on <device>").
        if (spec.kind == WidgetKind.FILE) {
            com.eumeter.ui.filesmanager.EFileKey.parse(spec.url)?.let { (dev, uid, path) ->
                kotlin.concurrent.thread(isDaemon = true, name = "widget-file") {
                    // a running eufiles takes it over its family socket; else one starts with it
                    val asked = com.eumeter.desk.FamilySocket.ask(EuApps.EUFILES,
                        org.json.JSONObject().put("op", "place").put("place", "$dev:$uid:$path")) != null
                    if (!asked) {
                        val bin = com.eumeter.desk.FamilyOpen.program("eufiles")
                        if (bin != null) runCatching { ProcessBuilder(bin.absolutePath, "--place=$dev:$uid:$path").start() }
                        else java.awt.Toolkit.getDefaultToolkit().beep()
                    }
                }
            }
            return
        }
        // A FAMILY LINK: eumeter's own opens here; another app's goes to that app —
        // over its family socket when it runs, else it is started with the link.
        if (spec.kind == WidgetKind.LINK) {
            val link = spec.link ?: return
            if (link.app == EuApps.EUMETER.name) {
                openHere()?.invoke(link)
                return
            }
            // (the family's one way, eu-desk FamilyOpen: a new tab in that app's open window, never a new window)
            com.eumeter.desk.FamilyOpen.openAsync(link) { java.awt.Toolkit.getDefaultToolkit().beep() }
            return
        }
        if (spec.kind == WidgetKind.SHORTCUT) { java.awt.Toolkit.getDefaultToolkit().beep(); return }
        // A RESTART OR SHUTDOWN IS NEVER ONE CLICK: the dialog asks, then
        // [runNow] does what this would have.
        if ((spec.kind == WidgetKind.RESTART || spec.kind == WidgetKind.SHUTDOWN) && powerConfirm == null) {
            powerConfirm = Triple(metricId, name, spec)
            return
        }
        // ONE CLICK IS THE SWITCH (Jim, 2026-11-08: "even if phone can't,
        // can desktop buttons like bluetooth airplane mode etc be toggles for
        // the device instead of opening settings? double click should always
        // be open settings"): where this computer told us the state, the
        // click flips it — NetworkManager, BlueZ/rfkill, GNOME's settings,
        // power-profiles, PipeWire — and the face follows. A switch it can't
        // flip, or a flip that fails, opens the page as before.
        val on = if (spec.kind in WidgetKind.quickSettings) switchOn(spec.kind) else null
        if (on != null && DesktopSwitches.canSet(spec.kind)) {
            // THE FACE FLIPS NOW; the tool runs behind it. A radio takes a
            // second or more to come up, and a face that waited for it read
            // as a click that did nothing (Jim, 2026-11-09).
            val want = !on
            expect(spec.kind, want)
            kotlin.concurrent.thread(isDaemon = true, name = "widget-switch") {
                if (DesktopSwitches.set(spec.kind, want)) {
                    // Re-read until the truth catches up, then let it rule.
                    val until = System.currentTimeMillis() + SETTLE_MS
                    while (System.currentTimeMillis() < until) {
                        readSwitchesNow()
                        if (expected[spec.kind] == null) break
                        Thread.sleep(400)
                    }
                    if (expected[spec.kind] != null) {
                        expect(spec.kind, null)
                        readSwitchesNow()
                    }
                } else {
                    expect(spec.kind, null)
                    openPage(metricId, name, spec)
                }
            }
            return
        }
        runNow(metricId, name, spec)
    }

    /** TWO CLICKS: the settings page behind a switch, always; anything else runs. */
    override fun open(metricId: Long, name: String, spec: WidgetSpec) {
        if (spec.kind in WidgetKind.quickSettings) openPage(metricId, name, spec) else run(metricId, name, spec)
    }

    /** The page behind a switch: the linked command if one was set, else this computer's own. */
    private fun openPage(metricId: Long, name: String, spec: WidgetSpec) {
        if (spec.desktopTarget.isNotBlank()) { launch(spec.desktopTarget) { problem = it }; return }
        val c = DesktopCounterparts.of(spec.kind)
        when {
            c == null -> configure(metricId, name, spec)
            c.obvious -> c.launch { problem = it }
            else -> counterpartAsk = Triple(uidOf(metricId) ?: return, name, spec)
        }
    }

    internal fun runNow(metricId: Long, name: String, spec: WidgetSpec) {
        val app = opens(spec)
        val link = spec.linkOn(phone = false)
        when {
            // a thing of a family app, by its link
            link != null -> run(metricId, name, spec.copy(kind = WidgetKind.LINK, url = link.format()))
            // the tile's own command while its program is there; a family app's old command, or a tile made on the phone:
            // this computer's copy comes forward, or starts, wherever it is laid now
            app != null && !runs(spec.desktopTarget) && isHere(app) -> openFamily(app)
            app != null && spec.desktopTarget.isNotBlank() && !runs(spec.desktopTarget) -> absent = app
            spec.desktopTarget.isNotBlank() -> launch(spec.desktopTarget) { problem = it }
            spec.kind == WidgetKind.FLASHLIGHT -> flashlight = true
            spec.kind == WidgetKind.APPS -> drawer = spec
            spec.url.isNotBlank() -> launch(spec.url) { problem = it }
            // A clock is its own face; a tap does nothing — eumeter is the alarm app.
            spec.kind == WidgetKind.CLOCK -> Unit
            else -> {
                val c = DesktopCounterparts.of(spec.kind)
                when {
                    c == null -> configure(metricId, name, spec)
                    c.obvious -> c.launch { problem = it }
                    // A guess: ask on first use — this one, or something else.
                    else -> counterpartAsk = Triple(uidOf(metricId) ?: return, name, spec)
                }
            }
        }
    }

    /** A family app opened from its tile (eu-desk FamilyOpen.show): its running copy comes forward — eumeter's own window too — or it starts. */
    private fun openFamily(app: EuApps.App) {
        kotlin.concurrent.thread(isDaemon = true, name = "widget-family") {
            // (an app without a door cannot be asked to come forward: its window is looked for)
            if (!app.door && X11Windows.focusExisting(app.program)) return@thread
            if (!com.eumeter.desk.FamilyOpen.show(app)) absent = app
        }
    }

    fun saveById(metricId: Long, spec: WidgetSpec) { uidOf(metricId)?.let { save(it, spec) } }

    /** The whole config, as an information tile's settings wrote it (its look lives beside the widget keys). */
    fun saveConfigById(metricId: Long, config: String) {
        uidOf(metricId)?.let { uid -> store.editRow(T.METRICS, uid) { put("config", config) } }
    }

    fun save(uid: String, spec: WidgetSpec) {
        store.editRow(T.METRICS, uid) { put("config", spec.toConfig(optString("config", "{}"))) }
    }

    companion object {
        /** How long a click's promised switch state may stand before the real reading takes over. */
        private const val SETTLE_MS = 6_000L
        private val os = System.getProperty("os.name", "").lowercase()
        private val windows get() = os.contains("win")
        private val mac get() = os.contains("mac")
        private fun expand(t: String) = if (t.startsWith("~")) System.getProperty("user.home") + t.drop(1) else t

        /** A web address — a scheme ("https://…", "mailto:", "about:blank",
         *  "ms-settings:") or a dotted host name, no spaces — opens through
         *  the desktop; anything else runs as a command ("spotify", "~/bin/x",
         *  "loginctl lock-session"). A lone letter before the colon is a
         *  Windows drive, not a scheme. */
        fun isAddress(t: String): Boolean {
            val s = t.trim()
            if (s.any { it.isWhitespace() } || s.startsWith("/") || s.startsWith("~")) return false
            return Regex("^[a-zA-Z][a-zA-Z0-9+.-]+:").containsMatchIn(s) || s.contains('.')
        }

        /** Opens [target] and SAYS SO when it can't (Jim, 2026-10-27: "some
         *  desktop buttons doing nothing … need to be able to verify"). A
         *  folder opens in the file manager, an address through the desktop
         *  (then the platform's own opener), a command through the shell —
         *  its program checked for first, and watched after: one that stops
         *  at once with an error is reported with its last line. */
        fun launch(target: String, onProblem: (String) -> Unit) {
            val t = target.trim()
            if (t.isEmpty()) { onProblem("Nothing to open yet. Link it in the widget's settings."); return }
            val asFile = java.io.File(expand(t))
            when {
                asFile.isDirectory -> if (!openFolder(asFile)) onProblem("Couldn't open the folder “$t”.")
                isAddress(t) -> if (!browse(t)) onProblem("Couldn't open “$t”: nothing on this computer handles it.")
                // AN OPEN WINDOW COMES TO THE FRONT (Jim, 2026-11-07: "open
                // existing instance of an app instead of new one"): the
                // program's window, if it has one, is raised; only without one
                // is the command run.
                X11Windows.focusExisting(t) -> Unit
                else -> command(t, onProblem)
            }
        }

        private fun openFolder(f: java.io.File): Boolean = runCatching {
            val d = java.awt.Desktop.getDesktop().takeIf { java.awt.Desktop.isDesktopSupported() }
            if (d != null && d.isSupported(java.awt.Desktop.Action.OPEN)) { d.open(f); true } else false
        }.getOrDefault(false) || opener(f.path)

        private fun browse(t: String): Boolean {
            val uri = runCatching { java.net.URI(normalisedUrl(t)) }.getOrNull() ?: return false
            val viaDesktop = runCatching {
                val d = java.awt.Desktop.getDesktop().takeIf { java.awt.Desktop.isDesktopSupported() }
                if (d != null && d.isSupported(java.awt.Desktop.Action.BROWSE)) { d.browse(uri); true } else false
            }.getOrDefault(false)
            return viaDesktop || opener(uri.toString())
        }

        /** The platform's own "open this" (xdg-open, open, start). It hands
         *  off and returns at once, non-zero when nothing handles the thing. */
        private fun opener(what: String): Boolean = runCatching {
            val cmd = when {
                mac -> listOf("open", what)
                windows -> listOf("rundll32", "url.dll,FileProtocolHandler", what)
                else -> listOf("xdg-open", what)
            }
            val p = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) p.exitValue() == 0 else true
        }.getOrDefault(false)

        private fun command(t: String, onProblem: (String) -> Unit) {
            val cmd = expand(t)
            // The program it names, when that is plain enough to check.
            val word = cmd.substringBefore(' ').trim('"', '\'')
            val plain = word.isNotEmpty() && word.none { it in "=\$|;&()<>`" }
            if (plain) {
                val found = if (word.contains('/') || word.contains('\\')) java.io.File(word).canExecute() else DesktopCounterparts.onPath(word)
                if (!found) { onProblem("No program called “$word” on this computer."); return }
            }
            val shell = when {
                windows -> listOf("cmd", "/c", "start", "\"\"", cmd)
                // Its own session, so it outlives eumeter and never answers to its terminal.
                DesktopCounterparts.onPath("setsid") -> listOf("setsid", "sh", "-c", cmd)
                else -> listOf("sh", "-c", cmd)
            }
            val started = System.currentTimeMillis()
            val p = runCatching { ProcessBuilder(shell).redirectErrorStream(true).start() }.getOrElse {
                onProblem("Couldn't run “$word”: ${it.message ?: it.javaClass.simpleName}"); return
            }
            // Drain what it says (a full pipe would stall it) and keep the
            // tail; a program that dies within moments with an error is
            // the dead button Jim asked to be told about.
            kotlin.concurrent.thread(isDaemon = true, name = "widget-launch") {
                val tail = StringBuilder()
                runCatching {
                    p.inputStream.bufferedReader().use { r ->
                        val buf = CharArray(512)
                        while (true) {
                            val n = r.read(buf); if (n < 0) break
                            tail.append(buf, 0, n); if (tail.length > 600) tail.delete(0, tail.length - 600)
                        }
                    }
                }
                val code = runCatching { p.waitFor() }.getOrDefault(0)
                val quick = System.currentTimeMillis() - started < 2_500
                if (code != 0 && quick) {
                    val last = tail.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() }
                    onProblem("“$word” stopped at once (code $code)" + (last?.let { ": $it" } ?: "."))
                }
            }
        }
    }
}

/**
 * The programs list — the drawer, and the program picker in settings and
 * the chooser. In eumeter's clothes: a search pill that takes the focus,
 * rows that round and light under the pointer, letter headings when
 * nothing is being searched.
 */
@Composable
fun ProgramList(onPick: (DesktopApp) -> Unit, tall: Boolean = false) {
    val apps = remember { DesktopApps.list() }
    var query by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(42.dp).clip(CircleShape)
                .background(cs.surfaceVariant.copy(alpha = 0.7f)).padding(horizontal = 14.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Find an app", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                androidx.compose.foundation.text.BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val shown = apps.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        if (shown.isEmpty()) Text(
            "No programs found.", style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (tall) 520.dp else 360.dp)) {
            var last: Char? = null
            shown.forEach { app ->
                val l = app.name.trim().firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it else '#' } ?: '#'
                if (query.isBlank() && l != last) {
                    last = l
                    item(key = "h$l") {
                        Text(
                            l.toString(), style = MaterialTheme.typography.labelLarge, color = cs.primary,
                            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp),
                        )
                    }
                }
                item(key = app.id) {
                    Text(
                        app.name, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .clickable { onPick(app) }.handCursor().padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** "On this computer": a program from the menu, or a web address or command. */
@Composable
private fun ComputerLinkSection(spec: WidgetSpec, onChange: (WidgetSpec) -> Unit) {
    Text("On this computer", style = MaterialTheme.typography.labelMedium)
    when (spec.kind) {
        WidgetKind.FLASHLIGHT -> Text(
            "Works here by itself: a white screen until any key or click. Set a command below to use a lamp instead.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.APPS -> Text(
            "Works here by itself: this computer's programs.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.CLOCK -> Text(
            "The time, live. A click does nothing: eumeter's own alarms and timers are here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.SCREEN_OFF -> Text(
            DesktopCounterparts.of(spec.kind)?.let { "Locks this computer's session (${it.label}). Set a command below to do something else." }
                ?: "No way to lock this computer was found. Set a command below.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.NOTIFICATIONS -> Text(
            "A phone's notification shade. Set a command below to open something here instead.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.SLEEP, WidgetKind.POWER, WidgetKind.RESTART, WidgetKind.SHUTDOWN -> Text(
            DesktopCounterparts.of(spec.kind)?.let {
                "Opens ${it.label} on this computer" +
                    (if (spec.kind == WidgetKind.RESTART || spec.kind == WidgetKind.SHUTDOWN) ", asked first, every time." else ".") +
                    " Set a command below to do something else."
            } ?: "No way to do this on this computer was found. Set a command below.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The shade's switches: one click flips it where this computer
        // lets us and lights up while on; two clicks open its settings page.
        in WidgetKind.quickSettings -> {
            val known = com.eumeter.ui.widget.LocalWidgetHost.current?.switchOn(spec.kind) != null
            val flips = known && DesktopSwitches.canSet(spec.kind)
            val page = DesktopCounterparts.of(spec.kind)
            Text(
                when {
                    flips -> "One click switches it on or off on this computer; it lights up while on." +
                        (page?.let { " Two clicks open ${it.label}." } ?: "") +
                        " Set a command below to open something else with two clicks."
                    page != null -> "Opens ${page.label} on this computer." + (if (known) " Lights up while it's on." else "") +
                        " Set a command below to open something else."
                    else -> "A phone switch. Set a command below to open something here."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // A phone basic: this computer's own counterpart when it plainly has
        // one (the browser, Settings, the camera); a guess it asks about on
        // first use; otherwise faded here until linked — a web address does
        // for most (calendar.google.com, maps.google.com), a program for the rest.
        else -> if (!spec.kind.basic) {
            // a family app needs no linking: said, so nobody goes looking for its program
            val host = com.eumeter.ui.widget.LocalWidgetHost.current
            host?.familyApp(spec)?.takeIf { spec.desktopTarget.isBlank() && host.available(spec) }?.let {
                Text("Opens ${it.name} on this computer by itself. Set a program or web address below to open something else.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else Text(
            DesktopCounterparts.of(spec.kind)?.let {
                if (it.obvious) "Opens ${it.label} on this computer. Set a program or web address below to open something else."
                else "Can open ${it.label} on this computer: the first click asks. Set a program or web address below to choose now."
            } ?: "A phone basic. Link it here to a program, or a web address, and it works on this computer too.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (spec.kind != WidgetKind.APPS && spec.kind != WidgetKind.CLOCK) {
        var picking by remember { mutableStateOf(false) }
        if (spec.kind != WidgetKind.WEB && spec.kind != WidgetKind.FLASHLIGHT) {
            TextButton(onClick = { picking = !picking }, modifier = Modifier.handCursor()) {
                Text(if (picking) "Hide programs" else "Pick a program")
            }
            if (picking) ProgramList(onPick = { app -> onChange(spec.copy(desktopTarget = app.exec)); picking = false })
        }
        com.eumeter.look.EuOutlinedTextField(
            value = spec.desktopTarget, onValueChange = { onChange(spec.copy(desktopTarget = it)) }, singleLine = true,
            label = { Text("Web address or command") },
            placeholder = { Text(if (spec.kind == WidgetKind.WEB) spec.url.ifBlank { "web.whatsapp.com" } else "web.whatsapp.com") },
            modifier = Modifier.fillMaxWidth(),
        )
        // TRY IT (Jim, 2026-10-27: "need to be able to verify/fix/check up
        // on these"): runs exactly what a click would, and says how it went.
        val target = spec.desktopTarget.ifBlank { spec.url }.ifBlank {
            if (spec.kind == WidgetKind.FLASHLIGHT) "" else DesktopCounterparts.of(spec.kind)?.target ?: ""
        }
        var tried by remember(target) { mutableStateOf<String?>(null) }
        if (target.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = {
                    tried = "Opening…"
                    var failed = false
                    DesktopWidgetHost.launch(target) { failed = true; tried = it }
                    if (!failed) tried = "Opened “$target”."
                },
                modifier = Modifier.handCursor(),
            ) { Text("Try it") }
            tried?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * THE WIDGET'S PART OF ITS PANEL SETTINGS (long-press → settings): what it
 * opens on this computer and how it shows, saved as you choose.
 */
@Composable
fun DesktopWidgetSettings(metricId: Long, config: String?) {
    val host = com.eumeter.ui.widget.LocalWidgetHost.current as? DesktopWidgetHost ?: return
    var spec by remember(config) { mutableStateOf(WidgetSpec.parse(config)) }
    val current = spec ?: return
    if (current.kind == WidgetKind.INFO) {
        com.eumeter.ui.panel.InfoTileSettings(config, metricId) { next -> host.saveConfigById(metricId, next) }
        return
    }
    com.eumeter.ui.widget.WidgetSettingsSection(
        spec = current,
        linkedHere = host.available(current),
        onChange = { next -> spec = next; host.saveById(metricId, next) },
        linkSection = { draft, onChange -> ComputerLinkSection(draft, onChange) },
    )
}

/** Settings, the drawer, the flashlight screen and the error note, for [host]. Composed beside the home grid. */
@Composable
fun DesktopWidgetDialogs(host: DesktopWidgetHost) {
    host.settings?.let { (uid, name, spec) ->
        com.eumeter.ui.widget.WidgetSettingsDialog(
            name = name, spec = spec, linkedHere = host.available(spec),
            onSave = { next -> host.save(uid, next); host.settings = null },
            onDismiss = { host.settings = null },
            linkSection = { draft, onChange -> ComputerLinkSection(draft, onChange) },
        )
    }
    // THE DIRECT ASK (Jim, 2026-10-26: "clicking greyed widget should bring
    // up direct prompt asking if want to select its path on this device"):
    // one question, then the program list — or a command or web address.
    // A GUESSED COUNTERPART, first click: this one, or something else.
    host.counterpartAsk?.let { (uid, name, spec) ->
        val c = DesktopCounterparts.of(spec.kind)
        val close = { host.counterpartAsk = null }
        if (c == null) close()
        else AlertDialog(
            onDismissRequest = close,
            title = { Text("Open ${c.label}?") },
            text = {
                Text(
                    "“$name” can open ${c.label} on this computer. Use that, or change it to something else: a program, or a web address.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        host.save(uid, spec.copy(desktopTarget = c.target))
                        close()
                        c.launch { host.problem = it }
                    },
                    modifier = Modifier.handCursor(),
                ) { Text("Use it") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = { close(); host.linkAskPicking = true; host.linkAsk = Triple(uid, name, spec) },
                        modifier = Modifier.handCursor(),
                    ) { Text("Something else…") }
                    TextButton(onClick = close, modifier = Modifier.handCursor()) { Text("Not now") }
                }
            },
        )
    }
    host.linkAsk?.let { (uid, name, spec) ->
        var picking by remember(uid) { mutableStateOf(host.linkAskPicking) }
        var typed by remember(uid) { mutableStateOf("") }
        val close = { host.linkAsk = null }
        com.eumeter.look.EuFieldBox(
            onDismissRequest = close,
            title = if (picking) "Open “$name” with…" else "Link “$name” here?",
            content = { _ ->
                if (!picking) Text(
                    "“$name” doesn't open anything on this computer yet. Pick the program it should open here?",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else Column(Modifier.fillMaxWidth()) {
                    ProgramList(onPick = { app -> host.save(uid, spec.copy(desktopTarget = app.exec)); close() })
                    com.eumeter.look.EuOutlinedTextField(
                        value = typed, onValueChange = { typed = it }, singleLine = true,
                        label = { Text("or a web address or command") },
                        placeholder = { Text("web.whatsapp.com") },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            },
            confirmButton = {
                if (!picking) TextButton(onClick = { picking = true }, modifier = Modifier.handCursor()) { Text("Pick a program") }
                else TextButton(
                    enabled = typed.isNotBlank(),
                    onClick = { host.save(uid, spec.copy(desktopTarget = typed.trim())); close() },
                    modifier = Modifier.handCursor(),
                ) { Text("Use this") }
            },
            dismissButton = {
                TextButton(onClick = { if (picking) picking = false else close() }, modifier = Modifier.handCursor()) {
                    Text(if (picking) "Back" else "Not now")
                }
            },
        )
    }
    host.powerConfirm?.let { (metricId, name, spec) ->
        val verb = if (spec.kind == WidgetKind.RESTART) "Restart" else "Shut down"
        AlertDialog(
            onDismissRequest = { host.powerConfirm = null },
            title = { Text("$verb this computer?") },
            text = { Text("“$name” will ${verb.lowercase()} this computer now.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { val c = host.powerConfirm; host.powerConfirm = null; c?.let { host.runNow(it.first, it.second, it.third) } }, modifier = Modifier.handCursor()) { Text(verb) }
            },
            dismissButton = { TextButton(onClick = { host.powerConfirm = null }, modifier = Modifier.handCursor()) { Text("Cancel") } },
        )
    }
    host.drawer?.let {
        com.eumeter.look.EuFieldBox(
            onDismissRequest = { host.drawer = null },
            title = "Programs",
            content = { _ -> ProgramList(onPick = { app -> host.drawer = null; DesktopWidgetHost.launch(app.exec) { host.problem = it } }, tall = true) },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { host.drawer = null }) { Text("Close") } },
        )
    }
    // THE FLASHLIGHT: the brightest thing a screen can be, until any key or
    // click — the backlight pushed to full while it shows, and put back
    // after (ScreenBrightness).
    androidx.compose.runtime.DisposableEffect(host.flashlight) {
        val on = host.flashlight
        if (on) ScreenBrightness.boostAsync()
        onDispose { if (on) ScreenBrightness.restoreAsync() }
    }
    if (host.flashlight) {
        val state = rememberWindowState(placement = WindowPlacement.Fullscreen)
        androidx.compose.ui.window.Window(
            onCloseRequest = { host.flashlight = false },
            state = state, undecorated = true, alwaysOnTop = true, title = "Flashlight",
            onKeyEvent = { host.flashlight = false; true },
        ) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Box(
                Modifier.fillMaxSize().background(Color.White)
                    .focusRequester(focus).focusable()
                    .onKeyEvent { host.flashlight = false; true }
                    .clickable { host.flashlight = false },
            )
        }
    }
    host.absent?.let { app ->
        com.eumeter.ui.widget.FamilyAbsentDialog(
            app, phone = false,
            onPage = if (!com.eumeter.ui.widget.FamilyTiles.offered(app, phone = false, euinstallerHere = host.isHere(EuApps.EUINSTALLER))) null
                else ({ com.eumeter.desk.FamilyOpen.openAsync(com.eumeter.ui.widget.FamilyTiles.page(app)) { host.problem = "euinstaller could not be opened." } }),
            onDismiss = { host.absent = null },
        )
    }
    host.problem?.let { msg ->
        AlertDialog(
            onDismissRequest = { host.problem = null },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { host.problem = null }) { Text("OK") } },
        )
    }
}


/** A basic's tile in the New widget chooser: a themed glyph in a disc, its name under. */
@Composable
private fun NewWidgetTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(66.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).handCursor().padding(vertical = 6.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(cs.surfaceVariant.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = cs.primary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** A row in the New widget chooser; [sub] = one of a fold's children, indented; [fold] = a fold's own row, with its state glyph. */
@Composable
private fun NewWidgetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, blurb: String,
    sub: Boolean = false, fold: Boolean? = null, onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).handCursor()
            .padding(start = if (sub) 34.dp else 0.dp, top = if (sub) 8.dp else 10.dp, bottom = if (sub) 8.dp else 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(if (sub) 20.dp else 22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = if (sub) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = cs.primary)
            Text(blurb, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
        // a fold: Down while closed, Up while open (docs/FAMILY_UI.md §4) — an icon, not a text glyph
        if (fold != null) Icon(
            if (fold) com.eumeter.look.EuIcons.Previous else com.eumeter.look.EuIcons.Next,
            contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp),
        )
    }
}

/** NEW WIDGET on the desktop: the same kinds as the phone. Phone-only ones are made here faded, for the phone to switch on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopNewWidgetDialog(onCreate: (name: String, spec: WidgetSpec) -> Unit, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf<WidgetKind?>(null) }
    var text by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var worldClock by remember { mutableStateOf(false) }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = if (worldClock) "World clock" else kind?.title ?: "New widget",
        content = { _ ->
            when {
                worldClock -> com.eumeter.ui.widget.WorldClockPicker(onPick = { z -> onCreate(z.city, WidgetSpec(WidgetKind.CLOCK, zone = z.id)) })
                kind == null -> Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    // GROUPED BY WHAT THEY ARE FOR, NOT WHEN THEY WERE ADDED
                    // (Jim, 2026-11-07) — the phone's order, literally: APPS
                    // (the basics as tiles, then any program, the drawer, a web
                    // address), then THIS DEVICE (switches, torch, shade, power).
                    // The basics are made here faded, for the phone to open
                    // natively and this computer once linked.
                    val cs = MaterialTheme.colorScheme
                    Text("Apps", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                    ) {
                        WidgetKind.basics.forEach { k ->
                            NewWidgetTile(widgetKindIcon(k), k.title) { onCreate(k.title, WidgetSpec(k)) }
                            // A WORLD CLOCK is a clock with a place — beside the clock.
                            if (k == WidgetKind.CLOCK) {
                                NewWidgetTile(Icons.Outlined.Public, "World clock") { worldClock = true }
                                // "–:–" until a click shows the time (Jim, 2026-12-20)
                                NewWidgetTile(Icons.Outlined.VisibilityOff, "Hidden clock") { onCreate("Hidden clock", WidgetSpec(k, peek = true)) }
                            }
                        }
                    }
                    WidgetKind.appWays.forEach { k ->
                        NewWidgetRow(widgetKindIcon(k), k.title, k.blurb) {
                            when (k) {
                                WidgetKind.APP, WidgetKind.WEB -> kind = k
                                else -> onCreate(k.title, WidgetSpec(k))
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text("This device", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    // THE SHADE'S TILES, behind one row — ported from the phone.
                    var quickOpen by remember { mutableStateOf(false) }
                    NewWidgetRow(widgetKindIcon(WidgetKind.WIFI), "Quick settings", "Wi-Fi, Bluetooth, volume, brightness…", fold = quickOpen) { quickOpen = !quickOpen }
                    if (quickOpen) WidgetKind.quickSettings.forEach { k ->
                        NewWidgetRow(widgetKindIcon(k), k.title, k.blurb, sub = true) { onCreate(k.title, WidgetSpec(k)) }
                    }
                    WidgetKind.device.forEach { k ->
                        NewWidgetRow(widgetKindIcon(k), k.title, k.blurb) { onCreate(k.title, WidgetSpec(k)) }
                    }
                    // POWER, behind one row (sleek until asked).
                    var powerOpen by remember { mutableStateOf(false) }
                    NewWidgetRow(widgetKindIcon(WidgetKind.POWER), "Power", "Screen off, sleep, the power menu…", fold = powerOpen) { powerOpen = !powerOpen }
                    if (powerOpen) WidgetKind.power.forEach { k ->
                        NewWidgetRow(widgetKindIcon(k), k.title, k.blurb, sub = true) { onCreate(k.title, WidgetSpec(k)) }
                    }
                }
                // AN APP, made here, is a program from this computer's menu (or
                // a command) — "whatever makes sense locally"; the phone links
                // its own app to it from its settings there.
                kind == WidgetKind.APP -> Column {
                    ProgramList(onPick = { app -> onCreate(app.name, WidgetSpec(WidgetKind.APP, desktopTarget = app.exec)) })
                    com.eumeter.look.EuOutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        label = { Text("or a command") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    com.eumeter.look.EuOutlinedTextField(
                        value = label, onValueChange = { label = it }, singleLine = true,
                        label = { Text("Name") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                kind == WidgetKind.WEB -> Column {
                    com.eumeter.look.EuOutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        label = { Text("Address") }, placeholder = { Text("web.whatsapp.com") }, modifier = Modifier.fillMaxWidth(),
                    )
                    com.eumeter.look.EuOutlinedTextField(
                        value = label, onValueChange = { label = it }, singleLine = true,
                        label = { Text("Name") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                else -> Unit
            }
        },
        confirmButton = {
            val k = kind
            if (k != null) TextButton(
                enabled = when (k) {
                    WidgetKind.APP -> text.isNotBlank() && label.isNotBlank()
                    WidgetKind.WEB -> text.isNotBlank()
                    else -> true
                },
                onClick = {
                    val host = text.trim().removePrefix("https://").removePrefix("http://").substringBefore('/')
                    when (k) {
                        WidgetKind.APP -> onCreate(label.trim(), WidgetSpec(WidgetKind.APP, desktopTarget = text.trim()))
                        WidgetKind.WEB -> onCreate(label.trim().ifBlank { host }, WidgetSpec(WidgetKind.WEB, url = normalisedUrl(text)))
                        else -> Unit
                    }
                },
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { if (worldClock) worldClock = false else if (kind != null) kind = null else onDismiss() }) { Text(if (kind != null || worldClock) "Back" else "Cancel") } },
    )
}

/** "Show unlinked apps" (Settings), observable so the home follows a flip at once. */
object UnlinkedApps {
    var show by androidx.compose.runtime.mutableStateOf(com.eumeter.desktop.store.Prefs.showUnlinkedApps())
        private set
    fun set(on: Boolean) { com.eumeter.desktop.store.Prefs.setShowUnlinkedApps(on); show = on }
}

/** Reads — and flips — the computer's own switches (see DesktopWidgetHost.switchOn
 *  and run). A switch whose tool is missing or says nothing useful is left out. */
internal object DesktopSwitches {
    private val linux = System.getProperty("os.name", "").lowercase().contains("linux")

    fun read(kinds: Set<WidgetKind>): Map<WidgetKind, Boolean> {
        if (!linux) return emptyMap()
        val out = HashMap<WidgetKind, Boolean>()
        val rfkill by lazy { rfkill() }
        for (kind in kinds) {
            val v: Boolean? = when (kind) {
                WidgetKind.WIFI -> run("nmcli", "radio", "wifi")?.trim()?.let { it == "enabled" }
                WidgetKind.MOBILE_DATA -> run("nmcli", "radio", "wwan")?.trim()?.let { it == "enabled" }
                // ON = an adapter neither blocked NOR powered down. rfkill
                // alone lied: `bluetoothctl power off` leaves rfkill
                // unblocked, so the tile stayed lit and the next click
                // switched it "off" again (Jim, 2026-11-09). BlueZ's
                // Powered is the state the shade shows; rfkill still rules
                // where the radio is blocked (airplane mode, the hardware key).
                WidgetKind.BLUETOOTH -> {
                    val unblocked = rfkill?.filter { it.first == "bluetooth" }?.takeIf { it.isNotEmpty() }?.any { !it.second }
                    val powered = bluetoothPowered()
                    when {
                        unblocked == false -> false
                        powered != null -> powered
                        else -> unblocked
                    }
                }
                // GNOME's airplane mode soft-blocks every radio.
                WidgetKind.AIRPLANE -> rfkill?.takeIf { it.isNotEmpty() }?.all { it.second }
                WidgetKind.DND -> run("gsettings", "get", "org.gnome.desktop.notifications", "show-banners")?.trim()
                    ?.let { if (it == "true" || it == "false") it == "false" else null }
                WidgetKind.LOCATION -> run("gsettings", "get", "org.gnome.system.location", "enabled")?.trim()
                    ?.let { if (it == "true" || it == "false") it == "true" else null }
                WidgetKind.BATTERY -> run("powerprofilesctl", "get")?.trim()?.takeIf { it.isNotEmpty() }?.let { it == "power-saver" }
                WidgetKind.SOUND -> run("wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@")?.takeIf { it.startsWith("Volume") }
                    ?.let { !it.contains("MUTED") }
                else -> null
            }
            if (v != null) out[kind] = v
        }
        return out
    }

    /** Can [set] flip this kind at all on this computer? (The state must also be known.) */
    fun canSet(kind: WidgetKind): Boolean = linux && kind in setters

    private val setters = setOf(
        WidgetKind.WIFI, WidgetKind.MOBILE_DATA, WidgetKind.BLUETOOTH, WidgetKind.AIRPLANE,
        WidgetKind.DND, WidgetKind.LOCATION, WidgetKind.BATTERY, WidgetKind.SOUND,
    )

    /** Flip [kind] to [on] with the same tools [read] consults; false when none took it. */
    fun set(kind: WidgetKind, on: Boolean): Boolean {
        if (!canSet(kind)) return false
        val onOff = if (on) "on" else "off"
        return when (kind) {
            WidgetKind.WIFI -> ok("nmcli", "radio", "wifi", onOff)
            WidgetKind.MOBILE_DATA -> ok("nmcli", "radio", "wwan", onOff)
            // The same two sources [read] consults. ON: unblock first (a
            // blocked adapter cannot be powered; failing that is fine when it
            // was never blocked), then BlueZ powers it. OFF: BlueZ powers it
            // down — which is what [read] watches — with rfkill as the
            // fallback where bluetoothctl is missing.
            WidgetKind.BLUETOOTH -> if (on) {
                val unblocked = ok("rfkill", "unblock", "bluetooth")
                ok("bluetoothctl", "power", "on") || (unblocked && bluetoothPowered() != false)
            } else ok("bluetoothctl", "power", "off") || ok("rfkill", "block", "bluetooth")
            // Airplane mode is every radio blocked, as GNOME does it.
            WidgetKind.AIRPLANE -> ok("rfkill", if (on) "block" else "unblock", "all")
            // Do not disturb ON = banners OFF.
            WidgetKind.DND -> ok("gsettings", "set", "org.gnome.desktop.notifications", "show-banners", (!on).toString())
            WidgetKind.LOCATION -> ok("gsettings", "set", "org.gnome.system.location", "enabled", on.toString())
            WidgetKind.BATTERY -> ok("powerprofilesctl", "set", if (on) "power-saver" else "balanced")
            // The Volume tile is lit while sound is on: on = unmuted.
            WidgetKind.SOUND -> ok("wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", if (on) "0" else "1")
            else -> false
        }
    }

    /** Runs a setter: true when it exited 0 within a few seconds. */
    private fun ok(vararg cmd: String): Boolean = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false)

    /** BlueZ's Powered flag for the default adapter; null without bluetoothctl or an adapter. */
    private fun bluetoothPowered(): Boolean? = run("bluetoothctl", "show")?.lineSequence()
        ?.map { it.trim() }?.firstOrNull { it.startsWith("Powered:") }
        ?.let { it.substringAfter(':').trim().let { v -> if (v == "yes") true else if (v == "no") false else null } }

    /** (type, soft-blocked) for each radio rfkill knows; null without rfkill. */
    private fun rfkill(): List<Pair<String, Boolean>>? = run("rfkill", "-J")?.let { text ->
        runCatching {
            val arr = org.json.JSONObject(text).optJSONArray("rfkilldevices") ?: return@runCatching null
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                o.optString("type") to (o.optString("soft") == "blocked" || o.optString("hard") == "blocked")
            }
        }.getOrNull()
    }

    private fun run(vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) null else text
    }.getOrNull()
}
