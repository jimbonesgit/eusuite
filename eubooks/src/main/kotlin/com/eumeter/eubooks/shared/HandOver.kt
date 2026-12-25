package com.eumeter.eubooks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import java.io.File

/** Another app on this device that words of a book can be handed to: [id] is the device's own name for it, [name] what the person knows it by. */
class OutsideApp(val id: String, val name: String)

/**
 * WORDS OF A BOOK LEAVE EUBOOKS ONLY THROUGH HERE, AND ONLY AFTER THE PERSON SAID YES (the second walk, 2026-12-24:
 * Look up on a phone sent the chosen words to whichever app answers Android's "define", on a stock phone Google's,
 * unsaid, while eubooks says it never goes on the internet). eubooks itself still never does; the app it opens may.
 * So before the FIRST hand-over of a kind ("Look up") it is said once, plainly, naming the app that will open; where
 * several apps answer, the person picks, none is forced; after a yes that app is remembered for that kind and not
 * asked about again, until it is no longer on the device or the person takes the yes back in Settings.
 *
 * A host never starts another app with a book's words by itself: it calls [through] with the apps that could take
 * them and the way to hand them over, and that way is run only from here.
 */
class HandOver(private val dir: () -> File) {
    class Ask(val kind: String, val words: String, val apps: List<OutsideApp>, internal val go: (OutsideApp) -> Unit)

    /** What waits for the person's word; the app's root shows it ([HandOverAsk]). */
    var ask by mutableStateOf<Ask?>(null)
        private set
    private var changed by mutableStateOf(0)
    private val file get() = File(dir(), "handover.properties")
    private fun read() = java.util.Properties().apply { runCatching { file.takeIf { it.isFile }?.inputStream()?.use { load(it) } } }

    /** The app the person agreed to for [kind]; null when none. */
    fun agreed(kind: String): String? { changed; return read().getProperty(kind)?.ifBlank { null } }

    /** [words] to one of [apps] by [go]: at once to the app already agreed to, else asked first. Nothing with no app. */
    fun through(kind: String, words: String, apps: List<OutsideApp>, go: (OutsideApp) -> Unit) {
        if (apps.isEmpty()) return
        val yes = agreed(kind)
        val app = apps.firstOrNull { it.id == yes }
        if (app != null) go(app) else ask = Ask(kind, words, apps, go)
    }

    /** The person's yes: remembered, and the words go. */
    fun goOn(app: OutsideApp) {
        val a = ask ?: return
        if (a.apps.none { it.id == app.id }) return
        val p = read(); p.setProperty(a.kind, app.id); p.setProperty(a.kind + ".name", app.name)
        runCatching { dir().mkdirs(); val tmp = File(dir(), "handover.properties.tmp"); tmp.outputStream().use { p.store(it, null) }; if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) } }
        changed++; ask = null
        a.go(app)
    }

    fun notNow() { ask = null }

    /** What the person agreed to, to show in Settings: kind to the app's name. */
    fun agreedTo(): List<Pair<String, String>> { changed; val p = read(); return p.stringPropertyNames().filter { !it.endsWith(".name") }.sorted().map { it to (p.getProperty("$it.name") ?: p.getProperty(it)) } }

    /** The yes taken back: the next time it is asked again. */
    fun forget(kind: String) {
        val p = read(); p.remove(kind); p.remove("$kind.name")
        runCatching { if (p.isEmpty) file.delete() else file.outputStream().use { p.store(it, null) } }
        changed++
    }
}

/** The one question before a book's words go to another app; over whatever is open. */
@Composable
internal fun HandOverAsk(host: BooksHost) {
    val a = host.handOver.ask ?: return
    val colors = MaterialTheme.colorScheme
    var picked by remember(a) { mutableStateOf(if (a.apps.size == 1) a.apps[0] else null) }
    host.Back(true) { host.handOver.notNow() }
    AlertDialog(onDismissRequest = { host.handOver.notNow() },
        title = { Text("${a.kind} opens another app") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            SelectionContainer { Column {
                Text(if (a.apps.size == 1) "${a.kind} opens ${a.apps[0].name}, which is not eubooks and may use the internet. The words you chose go to it:"
                    else "${a.kind} opens another app, which is not eubooks and may use the internet. The words you chose go to it:", color = colors.onSurface)
                Spacer(Modifier.height(6.dp))
                Text("“" + a.words.replace('\n', ' ').trim() + "”", color = colors.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            } }
            if (a.apps.size > 1) {
                Spacer(Modifier.height(10.dp))
                Text("Which app?", color = colors.onSurface, style = MaterialTheme.typography.titleSmall)
                // in the order the device gives them: none is put first by eubooks, none is chosen for the person
                for (app in a.apps) Row(Modifier.fillMaxWidth().clickable { picked = app }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(picked === app, onClick = { picked = app }); Text(app.name, color = colors.onSurface)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("eubooks itself never goes on the internet. After Go on it does not ask again for this app; Settings, Library takes that back.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { FilledTonalButton(enabled = picked != null, onClick = { picked?.let { host.handOver.goOn(it) } }) { EuLabel("Go on") } },
        dismissButton = { TextButton(onClick = { host.handOver.notNow() }) { EuLabel("Not now") } })
}
