package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.PhraseReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom

// ---- shared pieces --------------------------------------------------------

/**
 * The system's Back key, where there is one (the phone): how a page with a
 * "‹ Back" takes it, provided by the app. Nothing by default — a page with no
 * way back leaves Back to the system.
 */
val LocalBackKey = androidx.compose.runtime.staticCompositionLocalOf<@Composable (onBack: () -> Unit) -> Unit> { {} }

/** A scrolling page with a title, held to a readable width. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    if (onBack != null) LocalBackKey.current(onBack)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) TextButton(onClick = onBack) { Text("‹ Back") }
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                actions()
            }
            content()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Warning(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)).padding(12.dp),
)

/** The family mark's colours on the name — the real mark is chosen by Jim. */
@Composable
fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(18.dp).background(BrandBrush, RoundedCornerShape(5.dp)))
        Text("eulock", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** 24 words, numbered, in two columns. Deliberately not copyable: paper is the place for them. */
@Composable
fun WordGrid(words: List<String>) {
    val half = (words.size + 1) / 2
    Row(Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(16.dp)) {
        for (col in 0..1) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in col * half until minOf(words.size, (col + 1) * half)) {
                Text("${(i + 1).toString().padStart(2)}.  ${words[i]}", fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** A field for typing words: no autocorrect, no learning keyboard, no capitals. */
@Composable
fun WordsField(value: String, onChange: (String) -> Unit, label: String, minLines: Int = 4) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
}

/** Live help under a words field: how many, and what's wrong. */
@Composable
fun WordsFeedback(text: String) {
    if (text.isBlank()) return
    val r = remember(text) { PhraseReader.read(text) }
    Hint(r.problem ?: if (r.phrase != null) "24 words — they fit together." else "${r.slots.size} of 24 words")
}

// ---- welcome ----------------------------------------------------------------

@Composable
fun WelcomeScreen(model: LockModel) {
    Page("") {
        Wordmark()
        Text("Passwords, one-time codes and secure notes, locked with 24 words only you hold.",
            style = MaterialTheme.typography.titleMedium)
        Hint("Nothing leaves this ${model.platform.deviceWord} except into a folder you choose. eulock has no internet.")
        Spacer(Modifier.height(8.dp))
        Button(onClick = model::beginNew, modifier = Modifier.fillMaxWidth()) { Text("Start a new vault") }
        OutlinedButton(onClick = model::beginRecover, modifier = Modifier.fillMaxWidth()) { Text("I have a recovery phrase") }
    }
}

// ---- a new phrase ---------------------------------------------------------

@Composable
fun NewPhraseScreen(model: LockModel, phrase: Phrase) {
    val words = remember(phrase) { phrase.words() }
    Page("Your recovery phrase", onBack = model::backToWelcome) {
        Text("These 24 words are the only key to your vault.", style = MaterialTheme.typography.titleMedium)
        Hint("Write them on paper, in order, and keep the paper somewhere safe. With them, your vault can be " +
            "opened again on any device, even if every device you own is lost. Without them, nobody can open it — not even you.")
        WordGrid(words)
        Warning("Don't photograph them, type them into other apps or store them online. Anyone holding these words holds your vault.")
        Button(onClick = { model.writtenDown(phrase) }, modifier = Modifier.fillMaxWidth()) { Text("I've written them down") }
    }
}

@Composable
fun ConfirmScreen(model: LockModel, phrase: Phrase) {
    val words = remember(phrase) { phrase.words() }
    val positions = remember(phrase) { (0 until 24).shuffled(SecureRandom()).take(4).sorted() }
    val typed = remember(phrase) { mutableStateOf(List(4) { "" }) }
    var wrong by remember(phrase) { mutableStateOf<String?>(null) }
    Page("Check what you wrote", onBack = { model.backToWelcome() }) {
        Hint("From your paper, not from memory: type these four words.")
        positions.forEachIndexed { i, pos ->
            OutlinedTextField(
                value = typed.value[i], onValueChange = { v -> typed.value = typed.value.toMutableList().also { it[i] = v }; wrong = null },
                label = { Text("Word ${pos + 1}") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        }
        wrong?.let { Warning(it) }
        Button(
            onClick = {
                val bad = positions.withIndex().firstOrNull { (i, pos) ->
                    PhraseReader.resolve(typed.value[i].trim().lowercase())?.let { com.eumeter.keys.core.Bip39.words[it] } != words[pos]
                }
                if (bad == null) model.confirmed(phrase)
                else wrong = "Word ${bad.value + 1} doesn't match. Look again at your paper — or go back and copy the words again."
            },
            enabled = typed.value.all { it.isNotBlank() }, modifier = Modifier.fillMaxWidth(),
        ) { Text("Check") }
        TextButton(onClick = { model.beginNewFrom(phrase) }) { Text("Show the words again") }
    }
}

// ---- choosing the folder ------------------------------------------------------

@Composable
fun FolderScreen(model: LockModel, phrase: Phrase) {
    var askLocal by remember { mutableStateOf(false) }
    Page("Where to keep the vault") {
        Text("Choose a folder your devices already sync.", style = MaterialTheme.typography.titleMedium)
        Hint("For example the folder eumeter keeps its record in. eulock adds a folder called eulock inside it, " +
            "holding only encrypted files. If every device is lost, that folder and your 24 words bring everything back.")
        if (model.busy) Hint("Setting up…")
        model.platform.FolderButton("Choose a folder") { ref, label -> model.establish(phrase, ref, label) }
        TextButton(onClick = { askLocal = true }) { Text("Not now — only on this ${model.platform.deviceWord}") }
    }
    if (askLocal) AlertDialog(
        onDismissRequest = { askLocal = false },
        title = { Text("Only on this ${model.platform.deviceWord}?") },
        text = { Text("Until you choose a folder, your vault lives only here. If this ${model.platform.deviceWord} is lost or broken, " +
            "your entries are gone — the 24 words can't bring back what was never saved anywhere else. You can choose a folder later in Settings.") },
        confirmButton = { TextButton(onClick = { askLocal = false; model.establish(phrase, "", "") }) { Text("Keep it here for now") } },
        dismissButton = { TextButton(onClick = { askLocal = false }) { Text("Choose a folder") } },
    )
}

// ---- quick unlock -------------------------------------------------------------

@Composable
fun QuickScreen(model: LockModel, phrase: Phrase) {
    val p = model.platform
    Page("Unlocking from now on") {
        Text("Open eulock with ${p.quickName}?", style = MaterialTheme.typography.titleMedium)
        Hint("So you don't type 24 words every time. The words still open eulock whenever this doesn't.")
        if (p.quickNeedsSecret) PassphrasePair(confirmText = "Use this passphrase") { model.enrolQuick(phrase, it) }
        else Button(onClick = { model.enrolQuick(phrase, null) }, modifier = Modifier.fillMaxWidth()) { Text("Use ${p.quickName}") }
        TextButton(onClick = { model.skipQuick(phrase) }) { Text("Use the 24 words each time") }
    }
}

/** A new passphrase, typed twice. */
@Composable
fun PassphrasePair(confirmText: String, onSet: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 8 && a == b
    OutlinedTextField(a, { a = it }, label = { Text("Passphrase for this computer") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(b, { b = it }, label = { Text("The same again") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    Hint(when {
        a.isNotEmpty() && a.length < 8 -> "At least 8 characters."
        b.isNotEmpty() && a != b -> "The two don't match."
        else -> "Used only on this computer. Forgetting it loses nothing: the 24 words still open eulock."
    })
    Button(onClick = { onSet(a.toCharArray()); a = ""; b = "" }, enabled = ok, modifier = Modifier.fillMaxWidth()) { Text(confirmText) }
}

// ---- recovering ---------------------------------------------------------------------

@Composable
fun RecoverScreen(model: LockModel) {
    var ref by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var keyIds by remember { mutableStateOf<Set<String>?>(null) }
    var words by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<String?>(null) }
    var fixed by remember { mutableStateOf<Pair<Phrase, String>?>(null) }
    var checking by remember { mutableStateOf(false) }

    LaunchedEffect(ref) { if (ref.isNotEmpty()) { keyIds = null; keyIds = model.keyIdsIn(ref) } }

    Page("Recover your vault", onBack = model::backToWelcome) {
        Text("1. The folder that holds it", style = MaterialTheme.typography.titleMedium)
        Hint("The synced folder with the eulock folder in it (or the eulock folder itself).")
        model.platform.FolderButton(if (ref.isEmpty()) "Choose the folder" else "Choose a different folder") { r, l -> ref = r; label = l; verdict = null }
        if (ref.isNotEmpty()) Hint(when (val k = keyIds) {
            null -> "Looking in $label…"
            emptySet<String>() -> "No eulock vault found in $label."
            else -> "Found a vault in $label."
        })

        Text("2. Your 24 words", style = MaterialTheme.typography.titleMedium)
        Hint("Numbers, commas and capitals don't matter, and the first four letters of a word are enough. " +
            "If you can't read one word, type ? in its place.")
        WordsField(words, { words = it; verdict = null }, "Recovery phrase")
        WordsFeedback(words)
        verdict?.let { Warning(it) }
        if (model.busy || checking) Hint("Opening…")
        Button(
            onClick = {
                checking = true
                val ids = keyIds.orEmpty()
                model.launch {
                    val found = withContext(Dispatchers.Default) { model.phraseFor(words, ids) }
                    checking = false
                    when {
                        found == null -> verdict = "These words don't open the vault in that folder. Check them against your paper."
                        found.second != null -> fixed = found.first to found.second!!
                        else -> model.establish(found.first, ref, label)
                    }
                }
            },
            enabled = !keyIds.isNullOrEmpty() && words.isNotBlank() && !model.busy && !checking,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Recover") }
    }
    fixed?.let { (p, change) ->
        AlertDialog(
            onDismissRequest = { fixed = null },
            title = { Text("One slip found") },
            text = { Text("These words open your vault once one thing is corrected: $change. Please correct your paper too.") },
            confirmButton = { TextButton(onClick = { fixed = null; model.establish(p, ref, label) }) { Text("Recover") } },
            dismissButton = { TextButton(onClick = { fixed = null }) { Text("Cancel") } },
        )
    }
}
