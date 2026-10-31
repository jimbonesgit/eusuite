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
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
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
class DesktopWidgetHost(private val store: DesktopStore) : WidgetHost {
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

    init {
        // Finding the counterparts means reading the menu and asking the
        // desktop; done once, off the first paint.
        kotlin.concurrent.thread(isDaemon = true, name = "widget-counterparts") {
            WidgetKind.basics.forEach { DesktopCounterparts.of(it) }
        }
    }

    private fun native(kind: WidgetKind) = kind == WidgetKind.FLASHLIGHT || kind == WidgetKind.APPS || kind == WidgetKind.CLOCK

    override fun available(spec: WidgetSpec): Boolean =
        native(spec.kind) || spec.desktopTarget.isNotBlank() || spec.url.isNotBlank() ||
            DesktopCounterparts.of(spec.kind) != null

    override fun torchOn(): Boolean = flashlight

    /** The linked program's own icon, once one is picked (DesktopIcons). */
    override fun iconFor(spec: WidgetSpec): androidx.compose.ui.graphics.ImageBitmap? =
        spec.desktopTarget.takeIf { it.isNotBlank() }?.let { DesktopApps.byExec(it)?.icon }?.let { DesktopIcons.load(it) }

    // The panels render under the uid-derived id (Rows.renderId), not the
    // row's numeric id — matching the latter found nothing, so a click on a
    // faded widget asked nothing (Jim, 2026-10-27: "absolutely nothing").
    private fun uidOf(metricId: Long): String? =
        store.rows(T.METRICS).firstOrNull { it.renderId == metricId || it.optLong("id") == metricId }?.optString("uid")

    /** A faded widget's click: the direct ask (Jim, 2026-10-26), not a settings form. */
    override fun configure(metricId: Long, name: String, spec: WidgetSpec) {
        linkAskPicking = false
        // Named for the app it is, even when the panel is only called "App".
        linkAsk = Triple(uidOf(metricId) ?: return, com.eumeter.ui.panel.unlinkedAppName(name, spec), spec)
    }

    override fun run(metricId: Long, name: String, spec: WidgetSpec) {
        // A RESTART OR SHUTDOWN IS NEVER ONE CLICK: the dialog asks, then
        // [runNow] does what this would have.
        if ((spec.kind == WidgetKind.RESTART || spec.kind == WidgetKind.SHUTDOWN) && powerConfirm == null) {
            powerConfirm = Triple(metricId, name, spec)
            return
        }
        runNow(metricId, name, spec)
    }

    internal fun runNow(metricId: Long, name: String, spec: WidgetSpec) {
        when {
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

    fun saveById(metricId: Long, spec: WidgetSpec) { uidOf(metricId)?.let { save(it, spec) } }

    fun save(uid: String, spec: WidgetSpec) {
        store.editRow(T.METRICS, uid) { put("config", spec.toConfig(optString("config", "{}"))) }
    }

    companion object {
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
            if (t.isEmpty()) { onProblem("Nothing to open yet — link it in the widget's settings."); return }
            val asFile = java.io.File(expand(t))
            when {
                asFile.isDirectory -> if (!openFolder(asFile)) onProblem("Couldn't open the folder “$t”.")
                isAddress(t) -> if (!browse(t)) onProblem("Couldn't open “$t” — nothing on this computer handles it.")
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
                if (query.isEmpty()) Text("Search programs", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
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
            "Works here by itself — a white screen until any key or click. Set a command below to use a lamp instead.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.APPS -> Text(
            "Works here by itself — this computer's programs.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WidgetKind.CLOCK -> Text(
            "The time, live. A click does nothing — eumeter's own alarms and timers are here.",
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
                    (if (spec.kind == WidgetKind.RESTART || spec.kind == WidgetKind.SHUTDOWN) " — asked first, every time." else ".") +
                    " Set a command below to do something else."
            } ?: "No way to do this on this computer was found. Set a command below.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A phone basic: this computer's own counterpart when it plainly has
        // one (the browser, Settings, the camera); a guess it asks about on
        // first use; otherwise faded here until linked — a web address does
        // for most (calendar.google.com, maps.google.com), a program for the rest.
        else -> if (spec.kind.basic) Text(
            DesktopCounterparts.of(spec.kind)?.let {
                if (it.obvious) "Opens ${it.label} on this computer. Set a program or web address below to open something else."
                else "Can open ${it.label} on this computer — the first click asks. Set a program or web address below to choose now."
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
        OutlinedTextField(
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
                    "“$name” can open ${c.label} on this computer. Use that, or change it to something else — a program, or a web address.",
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
        AlertDialog(
            onDismissRequest = close,
            title = { Text(if (picking) "Open “$name” with…" else "Link “$name” here?") },
            text = {
                if (!picking) Text(
                    "“$name” doesn't open anything on this computer yet. Pick the program it should open here?",
                    style = MaterialTheme.typography.bodyMedium,
                )
                else Column(Modifier.fillMaxWidth()) {
                    ProgramList(onPick = { app -> host.save(uid, spec.copy(desktopTarget = app.exec)); close() })
                    OutlinedTextField(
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
        AlertDialog(
            onDismissRequest = { host.drawer = null },
            title = { Text("Programs") },
            text = { ProgramList(onPick = { app -> host.drawer = null; DesktopWidgetHost.launch(app.exec) { host.problem = it } }, tall = true) },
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
    host.problem?.let { msg ->
        AlertDialog(
            onDismissRequest = { host.problem = null },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { host.problem = null }) { Text("OK") } },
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (worldClock) "World clock" else kind?.title ?: "New widget") },
        text = {
            when {
                worldClock -> com.eumeter.ui.widget.WorldClockPicker(onPick = { z -> onCreate(z.city, WidgetSpec(WidgetKind.CLOCK, zone = z.id)) })
                kind == null -> Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    // THE BASICS as themed tiles — made here faded, for the
                    // phone to open natively and this computer once linked.
                    val cs = MaterialTheme.colorScheme
                    Text("Basics", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                    ) {
                        WidgetKind.basics.forEach { k ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(66.dp).clip(MaterialTheme.shapes.medium)
                                    .clickable { onCreate(k.title, WidgetSpec(k)) }.handCursor().padding(vertical = 6.dp),
                            ) {
                                Box(
                                    Modifier.size(46.dp).clip(CircleShape).background(cs.surfaceVariant.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(widgetKindIcon(k), contentDescription = k.title, tint = cs.primary, modifier = Modifier.size(24.dp))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(k.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                    HorizontalDivider()
                    WidgetKind.others.forEach { k ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                when (k) {
                                    WidgetKind.APP, WidgetKind.WEB -> kind = k
                                    else -> onCreate(k.title, WidgetSpec(k))
                                }
                            }.handCursor().padding(vertical = 8.dp),
                        ) {
                            Icon(widgetKindIcon(k), contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(k.title, style = MaterialTheme.typography.bodyLarge, color = cs.primary)
                                Text(k.blurb, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    // POWER, behind one row (Jim: more power options; sleek until asked).
                    var powerOpen by remember { mutableStateOf(false) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { powerOpen = !powerOpen }.handCursor().padding(vertical = 10.dp),
                    ) {
                        Icon(widgetKindIcon(WidgetKind.POWER), contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Power", style = MaterialTheme.typography.bodyLarge, color = cs.primary)
                            Text("Screen off, sleep, the power menu…", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                    if (powerOpen) WidgetKind.power.forEach { k ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onCreate(k.title, WidgetSpec(k)) }.handCursor()
                                .padding(start = 34.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            Icon(widgetKindIcon(k), contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(k.title, style = MaterialTheme.typography.bodyMedium, color = cs.primary)
                                Text(k.blurb, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    // A WORLD CLOCK is a clock with a place.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { worldClock = true }.handCursor().padding(vertical = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Public, contentDescription = null, tint = cs.primary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("World clock", style = MaterialTheme.typography.bodyLarge, color = cs.primary)
                            Text("The time in a city you choose", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                // AN APP, made here, is a program from this computer's menu (or
                // a command) — "whatever makes sense locally"; the phone links
                // its own app to it from its settings there.
                kind == WidgetKind.APP -> Column {
                    ProgramList(onPick = { app -> onCreate(app.name, WidgetSpec(WidgetKind.APP, desktopTarget = app.exec)) })
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        label = { Text("or a command") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    OutlinedTextField(
                        value = label, onValueChange = { label = it }, singleLine = true,
                        label = { Text("Name") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                kind == WidgetKind.WEB -> Column {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        label = { Text("Address") }, placeholder = { Text("web.whatsapp.com") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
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
