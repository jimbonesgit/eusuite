package com.eumeter.keys.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Kinds
import com.eumeter.keys.core.Totp
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.IconAction
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.Section
import com.eumeter.look.EuShapes

/**
 * QUICK FIND (docs/EUSAFE.md §14.20): what is found and what is copied, apart from the window, so a test holds it.
 * Nothing here reads a secret until the person picks a row.
 */
object QuickFinder {
    const val SHOWN = 8

    /**
     * The rows for what was typed: nothing typed, the most recently used; else every kept entry that matches
     * as home's search matches, those whose NAME begins with it first, then those whose name holds it, then the
     * rest, each group in the order given (most recently used first). Never by alphabet.
     */
    fun hits(byUse: List<EntryHistory>, typed: String, max: Int = SHOWN): List<EntryHistory> {
        val q = typed.trim().lowercase()
        if (q.isEmpty()) return byUse.take(max)
        val m = byUse.filter { Kinds.matches(it.current, q) }
        fun rank(h: EntryHistory) = h.current.title.lowercase().let { t -> if (t.startsWith(q)) 0 else if (q in t) 1 else 2 }
        return m.sortedBy(::rank).take(max)
    }

    /**
     * THE WAYS TO GO, first in the panel at the tray (Jim, 2026-12-30: "better to have more navigation oriented view than right to all
     * logins"): only what the vault has, in home's order ([Kinds.ALL]), never by alphabet. [recent]: what was opened here, the latest first.
     */
    fun ways(all: List<EntryHistory>, recent: List<String>): List<Place> {
        val by = all.map { Kinds.groupOf(it.current) }.toSet()
        fun kinds(login: Boolean) = Kinds.ALL.filter { it.id in by && (it.id == EntryVersion.KIND_LOGIN) == login }.map { Place.Kind(it.id, if (login) "All logins" else it.many) }
        return listOfNotNull(Place.Recent.takeIf { all.any { it.uid in recent } }, Place.Favourites.takeIf { all.any { it.current.favourite } }) + kinds(true) +
            listOfNotNull(Place.Codes.takeIf { all.any { Totp.parse(it.current.totp) != null } }) + kinds(false) +
            listOfNotNull(Place.Kind(Kinds.OTHER, "From a newer eusafe").takeIf { Kinds.OTHER in by }, Place.Make)
    }

    /** What is in [place], the most recently used first ([all] is in that order). */
    fun inside(all: List<EntryHistory>, place: Place, recent: List<String>): List<EntryHistory> = when (place) {
        Place.Recent -> all.filter { it.uid in recent }.take(SHOWN)
        Place.Favourites -> all.filter { it.current.favourite }
        Place.Codes -> all.filter { Totp.parse(it.current.totp) != null }
        is Place.Kind -> all.filter { Kinds.groupOf(it.current) == place.id }
        Place.Make -> emptyList()
    }

    /**
     * THE SMALL WINDOW'S GIVING KEYS ARE ARMED LIKE A QUESTION'S ANSWERS (2026-12-25): it comes to the front by itself,
     * with the keyboard, when the key's command is run, and any program can run that command. An Enter (or a click, or
     * a copying key) within [LockModel.ASK_ARM_MS] of its coming up is the end of what the person was typing
     * elsewhere, or was sent with the window: it copies nothing and opens nothing. Typing, the arrows and Esc are live at once.
     */
    fun armed(shownAtMs: Long, nowMs: Long): Boolean = nowMs - shownAtMs >= LockModel.ASK_ARM_MS

    /** What Enter copies: the password; for a kind without one, its first hidden value. Null: the entry keeps no secret. */
    fun secretOf(v: EntryVersion): String? = v.password.takeIf { it.isNotEmpty() } ?: v.fields.firstOrNull { it.hidden && it.value.isNotEmpty() }?.value

    /** The one-time code of now; null where the entry has no key. */
    fun codeOf(v: EntryVersion, epochSeconds: Long): String? = Totp.parse(v.totp)?.let { Totp.code(it, epochSeconds) }

    /** What the keys do on a row, said under the list: only what that row has. [code]: among the one-time codes, where Enter copies that. */
    fun keysOf(v: EntryVersion, code: Boolean = false): String = listOfNotNull(
        if (code) "Enter: code" else "Enter: ${if (v.password.isNotEmpty()) "password" else "its secret"}".takeIf { secretOf(v) != null },
        "Ctrl+B: user name".takeIf { v.user.isNotBlank() },
        "Ctrl+T: code".takeIf { Totp.parse(v.totp) != null },
        "Ctrl+O: open in eusafe",
    ).joinToString("  ·  ")
}

/** Where the panel at the tray can go ([QuickFinder.ways]). */
sealed class Place(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    data object Recent : Place("Recently used", Icons.Outlined.History)
    data object Favourites : Place("Favourites", Icons.Outlined.StarBorder)
    data object Codes : Place("One-time codes", Icons.Outlined.Timer)
    data object Make : Place("Generate a password", Icons.Outlined.Password)
    class Kind(val id: String, title: String) : Place(title, com.eumeter.keys.ui.kindIcon(id))
}

/**
 * The small window's page: a field with the caret in it, the rows, and the keys; on each row a button for the user
 * name, the password and the code it has. Copying puts the window away; the copy is cleared from the clipboard as every
 * copy of a secret is ([LockModel.copy]). The panel at the tray holds the same page ([modifier]: as high as it needs
 * there) with [foot] under it, and begins with the [ways] to go instead of the rows: one pressed is gone into, its arrow or
 * Escape comes back, and what is typed is looked for in everything wherever one is.
 */
@Composable
fun QuickFindPage(model: LockModel, shown: Int, keys: QuickKeys, close: () -> Unit, openInMain: (String) -> Unit,
                  modifier: Modifier = Modifier.fillMaxSize().padding(14.dp), listHeight: androidx.compose.ui.unit.Dp? = null, caret: Int = 0, ways: Boolean = false, foot: @Composable () -> Unit = {}) {
    var query by remember { mutableStateOf("") }
    var at by remember { mutableStateOf(0) }
    var place by remember(shown) { mutableStateOf<Place?>(null) }
    val focus = remember { FocusRequester() }
    var shownAt by remember { mutableStateOf(System.nanoTime() / 1_000_000) }
    LaunchedEffect(shown) { query = ""; at = 0; shownAt = System.nanoTime() / 1_000_000; runCatching { focus.requestFocus() } }
    LaunchedEffect(caret) { runCatching { focus.requestFocus() } }
    fun armed() = QuickFinder.armed(shownAt, System.nanoTime() / 1_000_000)
    val all = remember(model.vault, model.record?.recent) { model.byUse(model.vault.kept) }
    val recent = model.record?.recent.orEmpty()
    val typing = query.isNotBlank()
    val doors = remember(all, recent, typing, place) { if (ways && !typing && place == null) QuickFinder.ways(all, recent) else emptyList() }
    val hits = remember(all, query, doors, place) { if (doors.isNotEmpty()) emptyList() else place?.takeIf { !typing }?.let { QuickFinder.inside(all, it, recent) } ?: QuickFinder.hits(all, query) }
    val rows = doors.size + hits.size
    if (at >= rows) at = maxOf(0, rows - 1)
    val cur = hits.getOrNull(at)
    val codes = place == Place.Codes && !typing
    // (into a place or out of it: the first row, and a second press of the one that went in gives nothing yet, as when the panel comes up)
    fun go(p: Place?) { query = ""; at = 0; place = p; shownAt = System.nanoTime() / 1_000_000; runCatching { focus.requestFocus() } }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(at, rows) { list.layoutInfo.let { l -> val v = l.visibleItemsInfo.firstOrNull { it.index == at }; if (v == null || v.offset < 0 || v.offset + v.size > l.viewportEndOffset) runCatching { list.scrollToItem(at, if (v != null && v.offset < 0) 0 else -(l.viewportEndOffset * 2 / 3)) } } }

    fun copySecret(h: EntryHistory) {
        val s = QuickFinder.secretOf(h.current) ?: return
        model.launch { if (model.confirmSecret()) { model.used(h.uid); model.copy(s, sensitive = true, what = "Copied"); close() } }
    }
    fun copyName(h: EntryHistory) { model.used(h.uid); model.copy(h.current.user, sensitive = false, what = "Copied"); close() }
    fun copyCode(h: EntryHistory): Boolean = QuickFinder.codeOf(h.current, System.currentTimeMillis() / 1000)?.let { model.used(h.uid); model.copy(it, sensitive = true, what = "Copied"); close(); true } ?: false
    /** What a press of the row, or Enter, does. */
    fun give(h: EntryHistory) { if (codes) copyCode(h) else if (QuickFinder.secretOf(h.current) != null) copySecret(h) else { openInMain(h.uid); close() } }
    /** One step back: the words away, then out of the place. False: neither is there. (The panel's frame takes Escape before the page's keys: it asks this first.) */
    fun back(): Boolean = when { !ways -> false; query.isNotEmpty() -> { query = ""; at = 0; true }; place != null -> { go(null); true }; else -> false }
    androidx.compose.runtime.SideEffect { keys.back = ::back; keys.door = door@{ ev ->
        if (ev.type != KeyEventType.KeyDown) return@door false
        val ctrl = ev.isCtrlPressed || ev.isMetaPressed
        when {
            ev.key == Key.Escape -> { if (!back()) close(); true }
            ev.key == Key.DirectionDown && rows > 0 -> { at = (at + 1) % rows; true }
            ev.key == Key.DirectionUp && rows > 0 -> { at = (at - 1 + rows) % rows; true }
            doors.isNotEmpty() && (ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> { go(doors[at]); true }
            cur == null -> false
            // (not yet armed: the giving keys are swallowed, QuickFinder.armed)
            !armed() && (ctrl && (ev.key == Key.O || ev.key == Key.B || ev.key == Key.T) || ev.key == Key.Enter || ev.key == Key.NumPadEnter) -> true
            ctrl && ev.key == Key.O -> { openInMain(cur.uid); close(); true }
            ctrl && ev.key == Key.B && cur.current.user.isNotBlank() -> { copyName(cur); true }
            ctrl && ev.key == Key.T -> copyCode(cur)
            ev.key == Key.Enter || ev.key == Key.NumPadEnter -> { give(cur); true }
            else -> false
        }
    } }
    // (its keys end with it: left behind, they answered for the row marked last time, and held its entries after a lock)
    androidx.compose.runtime.DisposableEffect(keys) { keys.stands = true; onDispose { keys.door = null; keys.back = null; keys.stands = false } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        com.eumeter.look.EuSearchField(query, { query = it; at = 0 }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = "Find in eusafe")
        place?.takeIf { !typing }?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onClick = { go(null) })
                Text(p.title, style = MaterialTheme.typography.titleSmall)
            }
        }
        if (place == Place.Make && !typing) { MakeOne(model, close, openInMain, ::armed) }
        else LazyColumn((if (listHeight != null) Modifier.heightIn(max = listHeight) else Modifier.weight(1f)).fillMaxWidth(), state = list) {
            if (rows == 0) item { Hint(if (all.isEmpty()) "Nothing is kept in eusafe yet." else "Nothing kept matches that.") }
            itemsIndexed(doors) { i, p ->
                Row(Modifier.fillMaxWidth()
                    .background(if (i == at) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background, EuShapes.Small)
                    .clickable { go(p) }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(p.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Text(p.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                }
            }
            itemsIndexed(hits) { i, h ->
                val c = h.current
                Row(Modifier.fillMaxWidth()
                    .background(if (i == at) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background, EuShapes.Small)
                    .clickable { at = i; if (armed()) give(h) }
                    .padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                  Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(c.title.ifBlank { "(no name)" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val under = c.user.ifBlank { Kinds.of(c.kind)?.one.orEmpty() }
                    if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
                  if (c.user.isNotBlank()) IconAction(Icons.Outlined.Person, "Copy the user name", onClick = { at = i; if (armed()) copyName(h) })
                  if (QuickFinder.secretOf(c) != null) IconAction(Icons.Outlined.Password, if (c.password.isNotEmpty()) "Copy the password" else "Copy its secret", onClick = { at = i; if (armed()) copySecret(h) })
                  if (c.totp.isNotBlank()) IconAction(Icons.Outlined.Timer, "Copy the one-time code", onClick = { at = i; if (armed()) copyCode(h) })
                }
            }
        }
        SelectionContainer {
            val esc = if (ways && (typing || place != null)) "Esc: back" else "Esc: close"
            Text(cur?.let { QuickFinder.keysOf(it.current, codes) + "  ·  " + esc } ?: if (doors.isNotEmpty()) "Type to find anything  ·  $esc" else esc, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        foot()
    }
}

/** A password made on the spot. Copied, it is kept nowhere; kept, it is a login whose page comes up in eusafe's window. */
@Composable
private fun MakeOne(model: LockModel, close: () -> Unit, openInMain: (String) -> Unit, armed: () -> Boolean) {
    var seed by remember { mutableStateOf(0) }
    val value = remember { arrayOf("") }
    com.eumeter.keys.ui.GeneratorBody(seed, Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { value[0] = it }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { seed++ }) { Label("Another") }
        TextButton(onClick = { if (armed()) model.launch { model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "New login", password = value[0]))?.let { openInMain(it); close() } } }, enabled = !model.readOnly) { Label("Keep as a login") }
        FilledTonalButton(onClick = { if (armed()) { model.copy(value[0], sensitive = true, what = "Copied"); close() } }) { Label("Copy") }
    }
    Hint("Copied only, eusafe does not keep it.")
}

/** The quick window's keys: the page on screen sets the door, the window hands every key there first. */
class QuickKeys {
    var door: ((KeyEvent) -> Boolean)? = null
    /** One step back inside the page; false where there is none. */
    var back: (() -> Boolean)? = null
    /**
     * The page is still there, seen or not. A HIDDEN window draws nothing, so its page goes only when it is shown again (measured
     * 2026-12-29): until then it holds the entries it listed. So at a lock a hidden window with it is let go.
     */
    var stands = false
    /** eusafe has locked: no key is answered, and [letGo] ends the window where the page stands in it unseen. */
    fun locked(showing: Boolean, letGo: () -> Unit) { door = null; back = null; if (stands && !showing) { stands = false; letGo() } }
}

/**
 * A WINDOW LET GO IS STILL HELD by Swing's painter, which keeps the last window it painted, with its page and what the page
 * showed (found by reading the memory of a running eusafe, 2026-12-30). A new painter holds none; what shows is drawn by it from then on.
 */
internal fun forgetPainted() = javax.swing.RepaintManager.setCurrentManager(javax.swing.RepaintManager())

/**
 * THE SHORTCUT. A program cannot take a key from the whole desktop by itself under Wayland; the desktop gives a
 * key to a COMMAND. On GNOME that is a custom shortcut in the desktop's own keyboard settings, which this writes
 * when the person presses the button (three `gsettings` calls, nothing of the vault in them) and removes again.
 * Elsewhere the command is shown, to be given a key in that desktop's settings.
 */
class FindShortcut(run: (List<String>) -> String? = ::runTool, desktop: String = System.getenv("XDG_CURRENT_DESKTOP").orEmpty()) : GnomeKey(PATH, "eusafe quick find", run, desktop) {
    /** Give eusafe's quick find [binding]; the other custom shortcuts stay as they are. False: the desktop refused. */
    fun set(command: String = command(), binding: String = BINDING): Boolean = give(command, binding)

    companion object {
        const val SCHEMA = GnomeKey.SCHEMA
        const val ITEM = GnomeKey.ITEM
        const val PATH = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/eusafe-find/"
        const val BINDING = "<Control><Shift>space"
        const val BINDING_WORDS = "Ctrl+Shift+Space"

        /** What a key is given: this program as it was started, with `--find`. */
        fun command(): String = command("--find")

        /** This program as it was started (the installed one where it was started another way), with [arg]. */
        fun command(arg: String): String {
            val me = ProcessHandle.current().info().command().orElse("")
            val launcher = me.takeIf { java.io.File(it).name == "eusafe" } ?: "/opt/eusafe/bin/eusafe"
            return "${quoted(launcher)} $arg"
        }

        /**
         * [file] as one word of a command line, the way the desktop reads a shortcut's command (as a shell splits
         * words): left as it is when it is plain, else between single quotes. Unquoted, a program kept in a folder
         * with a space in its name was a command that ran something else (2026-12-24).
         */
        fun quoted(file: String): String = if (Regex("[A-Za-z0-9_@%+=:,./-]+").matches(file)) file else "'" + file.replace("'", "'\\''") + "'"

        /** A desktop tool run to its end (2 s at most); its output, or null when it is not there, failed or was slow. Never a secret in what is run. */
        fun runTool(cmd: List<String>): String? = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            out.takeIf { p.exitValue() == 0 }
        }.getOrNull()
    }
}

/**
 * ONE CUSTOM SHORTCUT OF GNOME'S, by its place in the desktop's keyboard settings ([path]) and the name it is listed
 * under there: quick find's, and the lock and unlock key's (LockKey.kt). Three `gsettings` calls give it, one list
 * names it; the other custom shortcuts stay as they are. Nothing of the vault is in what is run. Written only when
 * the person presses the button, removed whole when they take the key away.
 */
open class GnomeKey(private val path: String, private val name: String, private val run: (List<String>) -> String? = FindShortcut::runTool,
                    private val desktop: String = System.getenv("XDG_CURRENT_DESKTOP").orEmpty()) {
    val gnome: Boolean get() = desktop.split(':').any { it.equals("GNOME", true) || it.equals("ubuntu", true) } && run(listOf("gsettings", "--version")) != null

    private fun list(): List<String>? = run(listOf("gsettings", "get", SCHEMA, "custom-keybindings"))?.let { out -> Regex("'([^']+)'").findAll(out).map { it.groupValues[1] }.toList() }

    /** The keys this shortcut has now, as the desktop writes them ("<Control><Shift>space"); null: there is none. */
    fun bound(): String? {
        if (list()?.contains(path) != true) return null
        // (a key given by an eusafe from before the note existed is noted when it is next looked at)
        return run(listOf("gsettings", "get", "$ITEM:$path", "binding"))?.trim()?.trim('\'')?.takeIf { it.isNotEmpty() }
            ?.also { com.eumeter.desk.Leaves.note("eusafe", com.eumeter.desk.Leaves.GNOME_KEY, path) }
    }

    /** Give [command] the keys [binding]; the other custom shortcuts stay as they are. False: the desktop refused. */
    fun give(command: String, binding: String): Boolean {
        val have = list() ?: return false
        val ok = run(listOf("gsettings", "set", "$ITEM:$path", "name", name)) != null &&
            run(listOf("gsettings", "set", "$ITEM:$path", "command", command)) != null &&
            run(listOf("gsettings", "set", "$ITEM:$path", "binding", binding)) != null
        if (!ok) return false
        val given = path in have || run(listOf("gsettings", "set", SCHEMA, "custom-keybindings", (have + path).joinToString(", ", "[", "]") { "'$it'" })) != null
        // noted, so that euinstaller takes it out again once eusafe is off this computer (eu-desk Leaves)
        if (given) com.eumeter.desk.Leaves.note("eusafe", com.eumeter.desk.Leaves.GNOME_KEY, path)
        return given
    }

    /** Out of the desktop's list, and out of what euinstaller would undo when eusafe is taken off (eu-desk Leaves). */
    fun remove(): Boolean = com.eumeter.desk.Leaves.removeGnomeKey(path, run).also { if (it) com.eumeter.desk.Leaves.forget("eusafe", com.eumeter.desk.Leaves.GNOME_KEY, path) }

    /**
     * What already has the keys [binding] on this desktop, in the desktop's own word for it ("screensaver", or the
     * name of another custom shortcut); null: nothing that could be found. Read only: the desktop's own shortcuts
     * (windows, the shell, the media keys) and the other custom ones.
     */
    fun usedBy(binding: String): String? {
        val want = keys(binding) ?: return null
        for (schema in TAKEN) for (line in run(listOf("gsettings", "list-recursively", schema)).orEmpty().lines()) {
            val parts = line.trim().split(' ', limit = 3)
            if (parts.size < 3 || parts[1] == "custom-keybindings") continue
            if (Regex("'([^']*)'").findAll(parts[2]).any { keys(it.groupValues[1]) == want }) return parts[1]
        }
        for (other in list().orEmpty()) {
            if (other == path) continue
            val b = run(listOf("gsettings", "get", "$ITEM:$other", "binding"))?.trim()?.trim('\'').orEmpty()
            if (keys(b) == want) return run(listOf("gsettings", "get", "$ITEM:$other", "name"))?.trim()?.trim('\'')?.takeIf { it.isNotEmpty() } ?: "another custom shortcut"
        }
        return null
    }

    companion object {
        const val SCHEMA = "org.gnome.settings-daemon.plugins.media-keys"
        /** Said beside a key that is set: taking eusafe off the computer does not take the key out of the desktop's settings (a package cannot reach a person's own settings). */
        const val STAYS = "The key is kept in this computer's own keyboard settings, and stays there until you remove it here. Taking eusafe off with euinstaller removes it too; taking it off any other way does not, so remove it here first."
        const val ITEM = "org.gnome.settings-daemon.plugins.media-keys.custom-keybinding"
        /** Where the desktop keeps its own shortcuts: looked through before a key is given, never written. */
        val TAKEN = listOf("org.gnome.desktop.wm.keybindings", "org.gnome.shell.keybindings", "org.gnome.mutter.keybindings", "org.gnome.mutter.wayland.keybindings", SCHEMA)

        /** "<Shift><Super>L" and "<Super><Shift>l" are the same keys: the modifiers as a set (Primary is Control) and the key, lowercase. Null: not keys. */
        fun keys(binding: String): Pair<Set<String>, String>? {
            // (the desktop's other words for one key: Primary and Ctrl are Control; Mod4, Meta, Hyper and Win are Super; Mod1 is Alt)
            val mods = Regex("<([^>]+)>").findAll(binding).map { it.groupValues[1].lowercase().let { m -> when (m) { "primary", "ctrl" -> "control"; "mod4", "meta", "hyper", "win" -> "super"; "mod1" -> "alt"; else -> m } } }.toSet()
            val key = binding.substringAfterLast('>').trim().lowercase()
            return if (key.isEmpty()) null else mods to key
        }

        /** The keys as a person says them: "<Super><Shift>l" is "Super+Shift+L". */
        fun words(binding: String): String {
            val (mods, key) = keys(binding) ?: return binding
            val order = listOf("control" to "Ctrl", "alt" to "Alt", "super" to "Super", "shift" to "Shift")
            val said = order.filter { it.first in mods }.map { it.second } + mods.filter { m -> order.none { it.first == m } }.map { it.replaceFirstChar(Char::uppercase) }
            return (said + (if (key.length == 1) key.uppercase() else key.replaceFirstChar(Char::uppercase))).joinToString("+")
        }
    }
}

/** Settings: what quick find is, its key, and what it honestly cannot do here. */
@Composable
fun QuickFindSection(model: LockModel, open: () -> Unit, shortcut: FindShortcut = remember { FindShortcut() }) {
    var tick by remember { mutableStateOf(0) }
    val gnome = remember { shortcut.gnome }
    val bound = remember(tick) { if (gnome) shortcut.bound() else null }
    Section("Quick find")
    Hint("A small window, from anywhere on this computer: type a few letters, press Enter, and the password is copied, ready to paste. " +
        "It opens only what eusafe's own window opens, asks for the unlock when eusafe is locked, and the copy is cleared from the clipboard after ${LockModel.clipWords(model.record?.clipSeconds ?: 45)}.")
    if (gnome) {
        if (bound != null) {
            Hint("Its key: ${if (bound == FindShortcut.BINDING) FindShortcut.BINDING_WORDS else bound}. To change it: the computer's Settings › Keyboard › View and Customise Shortcuts › Custom Shortcuts. " + GnomeKey.STAYS)
            TextButton(onClick = { if (!shortcut.remove()) model.fail("The shortcut couldn't be removed: the desktop's settings refused."); tick++ }) { Label("Remove the key") }
        } else FilledTonalButton(onClick = { if (!shortcut.set()) model.fail("The key couldn't be set: the desktop's settings refused. Nothing was changed."); tick++ }) { Label("Give it the key ${FindShortcut.BINDING_WORDS}") }
    } else {
        Hint("To open it with a key, give this command a shortcut in your desktop's keyboard settings:")
        SelectionContainer { Text(FindShortcut.command(), style = MaterialTheme.typography.bodyMedium, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    }
    TextButton(onClick = open) { Label("Open quick find now") }
    Hint("eusafe does not type into other programs' windows. On this desktop one program may not type into another without the desktop's " +
        "remote-control permission, asked each time, and a password typed into whichever window happens to be in front can land in the wrong one. " +
        "Paste it (Ctrl+V); in eubrowser, eusafe fills it for you.")
}
