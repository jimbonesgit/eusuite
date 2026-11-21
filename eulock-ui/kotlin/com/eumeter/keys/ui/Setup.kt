package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import com.eumeter.keys.core.EntryVersion
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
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
 * back arrow takes it, provided by the app. Nothing by default — a page with
 * no way back leaves Back to the system.
 */
val LocalBackKey = androidx.compose.runtime.staticCompositionLocalOf<@Composable (onBack: () -> Unit) -> Unit> { {} }

/**
 * A page shaped as eumeter's are: the bar (back arrow, title, icon actions)
 * over a rule, then the content, scrolling, held to a readable width. A page
 * with no title and no way back has no bar.
 */
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onBack != null) LocalBackKey.current(onBack)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            if (title.isNotEmpty() || onBack != null) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack) else Spacer(Modifier.width(12.dp))
                    // Selectable: a title is often the thing to copy (an entry's name).
                    Box(Modifier.weight(1f)) {
                        SelectionContainer { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    actions()
                }
                HorizontalDivider()
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                content()
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** A button's or chip's words: one line, never broken inside a word. */
@Composable
fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/**
 * A page's main button at the weight the press deserves (docs/FAMILY_UI.md
 * §10): tonal, or filled when [weighty] — the last press before a whole
 * vault is moved, brought in or merged.
 */
@Composable
fun WeighedButton(weighty: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    if (weighty) Button(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    else FilledTonalButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
}

/**
 * An icon that does something — the family's icons for the family's
 * meanings (eumeter's choices: Outlined, the trash in the error colour).
 * [what] is what a screen reader says.
 */
@Composable
fun IconAction(icon: ImageVector, what: String, onClick: () -> Unit, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = what, tint = if (enabled) tint else tint.copy(alpha = 0.38f))
    }
}

/** A button with its icon before its word, for the few actions that need the word too. */
@Composable
fun IconLabel(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Label(text)
}

/** A section's heading under a rule, as in eumeter's settings. */
@Composable
fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp))
}

/** A switch with its meaning and, under it, what it does. */
@Composable
fun SwitchRow(text: String, on: Boolean, detail: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LockSwitch(on, onChange, enabled = enabled)
    }
}

@Composable
fun Hint(text: String) = SelectionContainer {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Warning(text: String) = SelectionContainer {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)).padding(12.dp),
    )
}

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
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Typed words drawn as dots, the spaces and line breaks left as they are —
 * so the shape of what was typed (how many words, where the lines are) can be
 * checked without the words being readable over a shoulder. One mark per
 * character: the caret and selection sit where they would.
 */
private object HiddenWords : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        AnnotatedString(buildString(text.length) { for (c in text.text) append(if (c.isWhitespace()) c else '\u2022') }),
        OffsetMapping.Identity,
    )
}

/**
 * A field for typing the recovery words: no autocorrect, no learning
 * keyboard, no capitals — and hidden as typed, with an eye to look. What is
 * read from it (the count and the checks under it) works on the real text
 * either way.
 */
@Composable
fun WordsField(value: String, onChange: (String) -> Unit, label: String, minLines: Int = 4) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Label(label) }, minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (show) VisualTransformation.None else HiddenWords,
        trailingIcon = {
            IconAction(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide the words" else "Show the words",
                onClick = { show = !show })
        },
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

/**
 * The first page: what eulock is in a sentence, then its doors — each one a
 * thing it does for the person, with one tap to start. Only doors that work
 * are here (locking eumeter's record is not built: docs/EULOCK.md §8.5–8.7).
 */
@Composable
fun WelcomeScreen(model: LockModel) {
    val d = model.platform.deviceWord
    Page("") {
        Spacer(Modifier.height(12.dp))
        Wordmark()
        Text("The safe of the eu family.", style = MaterialTheme.typography.titleLarge)
        Hint("One place for everything you want kept locked. It stays on this $d, and only you can open it.")
        Spacer(Modifier.height(4.dp))
        Door(Icons.Outlined.Key, "Keep passwords",
            "Your logins and one-time codes, filled in for you in ${model.platform.fillWhere}.") { model.begin(EntryVersion.KIND_LOGIN) }
        Door(Icons.Outlined.Shield, "Keep something safe",
            "A recovery code, a PIN, a card number. Put it here and stop thinking about it.") { model.begin(EntryVersion.KIND_NOTE) }
        Spacer(Modifier.height(4.dp))
        NavRow("I have a recovery phrase", "Already use eulock? Bring it to this $d with your 24 words.", model::beginRecover)
        Hint("eulock has no internet. Nothing leaves this $d except into a folder you choose.")
    }
}

/** One short thought beside its icon. */
@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp).size(22.dp))
        Spacer(Modifier.width(14.dp))
        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
    }
}

// ---- why there are words --------------------------------------------------------

@Composable
fun IntroScreen(model: LockModel) {
    val d = model.platform.deviceWord
    Page("How eulock locks", onBack = model::backToWelcome) {
        Steps(1, model.setupSteps)
        Text("Your key is 24 words", style = MaterialTheme.typography.titleLarge)
        Point(Icons.Outlined.Lock, "Everything you keep goes into one locked place, your vault. Its key is a list of 24 ordinary words, made for you now.")
        Point(Icons.Outlined.Restore, "The words are the only way back in. If this $d is lost or broken, they open your vault again on a new one.")
        Point(Icons.Outlined.Edit, "Nobody else has them, so nobody can reset them. You keep them on paper.")
        Spacer(Modifier.height(4.dp))
        Hint("Have a pen and paper ready. This takes about three minutes.")
        FilledTonalButton(onClick = model::beginNew, modifier = Modifier.fillMaxWidth()) { Label("Show my 24 words") }
    }
}

// ---- a new phrase ---------------------------------------------------------

@Composable
fun NewPhraseScreen(model: LockModel, phrase: Phrase) {
    val words = remember(phrase) { phrase.words() }
    Page("Write them down", onBack = model::backToWelcome) {
        Steps(2, model.setupSteps)
        Text("Copy these 24 words onto paper", style = MaterialTheme.typography.titleLarge)
        Hint("In this order, with their numbers. Keep the paper where you keep important papers.")
        WordGrid(words)
        Warning("Paper only. No photo, no screenshot, no other app: whoever has these words can open your vault.")
        FilledTonalButton(onClick = { model.writtenDown(phrase) }, modifier = Modifier.fillMaxWidth()) { Label("I've written them down") }
        Hint("Next, eulock asks for four of them, to check your paper.")
    }
}

@Composable
fun ConfirmScreen(model: LockModel, phrase: Phrase) {
    val words = remember(phrase) { phrase.words() }
    val positions = remember(phrase) { (0 until 24).shuffled(SecureRandom()).take(4).sorted() }
    val typed = remember(phrase) { mutableStateOf(List(4) { "" }) }
    var wrong by remember(phrase) { mutableStateOf<String?>(null) }
    // ONE BACK = ONE STEP: back to the same words (2026-11-21). Back to the welcome threw them away, and
    // starting again showed NEW words — the paper already written no longer matched, with nothing to say so.
    Page("Check your paper", onBack = { model.beginNewFrom(phrase) }) {
        Steps(3, model.setupSteps)
        Text("Type these four words", style = MaterialTheme.typography.titleLarge)
        Hint("From your paper, not from memory. This shows the paper can be read when you need it.")
        positions.forEachIndexed { i, pos ->
            OutlinedTextField(
                value = typed.value[i], onValueChange = { v -> typed.value = typed.value.toMutableList().also { it[i] = v }; wrong = null },
                label = { Label("Word ${pos + 1}") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        }
        wrong?.let { Warning(it) }
        FilledTonalButton(
            onClick = {
                val bad = positions.withIndex().firstOrNull { (i, pos) ->
                    PhraseReader.resolve(typed.value[i].trim().lowercase())?.let { com.eumeter.keys.core.Bip39.words[it] } != words[pos]
                }
                if (bad == null) model.confirmed(phrase)
                else wrong = "Word ${bad.value + 1} doesn't match. Look again at your paper, or show the words again and correct it."
            },
            enabled = typed.value.all { it.isNotBlank() }, modifier = Modifier.fillMaxWidth(),
        ) { Label("Check") }
        TextButton(onClick = { model.beginNewFrom(phrase) }) { Label("Show the words again") }
    }
}

// ---- choosing the folder ------------------------------------------------------

@Composable
fun FolderScreen(model: LockModel, phrase: Phrase) {
    var askLocal by remember { mutableStateOf(false) }
    val d = model.platform.deviceWord
    Page("A copy outside this $d") {
        Steps(4, model.setupSteps)
        Text("Choose where your vault is kept", style = MaterialTheme.typography.titleLarge)
        Hint("Pick a folder your devices already sync, for example the one eumeter uses. eulock adds a folder named eulock there. It holds locked files only.")
        Hint("If this $d is lost, that folder and your 24 words bring everything back.")
        if (model.busy) Hint("Setting up…")
        model.platform.FolderButton("Choose a folder", "") { ref, label -> model.establish(phrase, ref, label) }
        TextButton(onClick = { askLocal = true }) { Label("Not now, keep it on this $d") }
    }
    if (askLocal) AlertDialog(
        onDismissRequest = { askLocal = false },
        title = { Text("Only on this $d?") },
        text = { Text("Until you choose a folder, your vault lives only here. If this $d is lost or broken, " +
            "what you kept is gone: the 24 words can't bring back what was never saved anywhere else. You can choose a folder later in Settings › Recovery.") },
        confirmButton = { Button(onClick = { askLocal = false; model.establish(phrase, "", "") }) { Label("Keep it here for now") } },
        dismissButton = { TextButton(onClick = { askLocal = false }) { Label("Choose a folder") } },
    )
}

// ---- quick unlock -------------------------------------------------------------

@Composable
fun QuickScreen(model: LockModel, phrase: Phrase, settingUp: Boolean = false) {
    val p = model.platform
    Page("Opening eulock") {
        if (settingUp) Steps(model.setupSteps, model.setupSteps)
        Text("${p.quickSwitchLabel}?", style = MaterialTheme.typography.titleLarge)
        Hint("So you don't type 24 words each time. The words still open eulock whenever this can't.")
        if (p.quickNote.isNotEmpty()) Hint(p.quickNote)
        if (p.quickNeedsSecret) PassphrasePair(confirmText = "Use this passphrase") { model.enrolQuick(phrase, it) }
        else FilledTonalButton(onClick = { model.enrolQuick(phrase, null) }, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.Fingerprint, "Use ${p.quickName}") }
        TextButton(onClick = { model.skipQuick(phrase) }) { Label("Use the 24 words each time") }
        Hint("You can change this later in Settings › This ${p.deviceWord}. Changing it asks for the 24 words.")
    }
}

/** A new passphrase, typed twice. */
@Composable
fun PassphrasePair(confirmText: String, onSet: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 8 && a == b
    OutlinedTextField(a, { a = it }, label = { Label("Passphrase for this computer") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(b, { b = it }, label = { Label("The same again") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    Hint(when {
        a.isNotEmpty() && a.length < 8 -> "At least 8 characters."
        b.isNotEmpty() && a != b -> "The two don't match."
        else -> "Used only on this computer. Forgetting it loses nothing: the 24 words still open eulock."
    })
    FilledTonalButton(onClick = { onSet(a.toCharArray()); a = ""; b = "" }, enabled = ok, modifier = Modifier.fillMaxWidth()) { Label(confirmText) }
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

    Page("Bring your vault here", onBack = model::backToWelcome) {
        Text("1. The folder that holds it", style = MaterialTheme.typography.titleMedium)
        Hint("The folder you chose when you set eulock up: the one with a folder named eulock in it.")
        model.platform.FolderButton(if (ref.isEmpty()) "Choose the folder" else "Choose a different folder", ref) { r, l -> ref = r; label = l; verdict = null }
        if (ref.isNotEmpty()) Hint(when (val k = keyIds) {
            null -> "Looking in $label…"
            emptySet<String>() -> "No eulock vault found in $label."
            else -> "Found a vault in $label."
        })

        Text("2. Your 24 words", style = MaterialTheme.typography.titleMedium)
        Hint("Numbers, commas and capitals don't matter, and the first four letters of a word are enough. " +
            "If you can't read one word, type ? in its place: eulock can work out one.")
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
                        found == null -> verdict = "These words don't open the vault in that folder. Check them against your paper, one by one."
                        found.second != null -> fixed = found.first to found.second!!
                        else -> model.establish(found.first, ref, label)
                    }
                }
            },
            enabled = !keyIds.isNullOrEmpty() && words.isNotBlank() && !model.busy && !checking,
            modifier = Modifier.fillMaxWidth(),
        ) { Label("Recover") }
    }
    fixed?.let { (p, change) ->
        AlertDialog(
            onDismissRequest = { fixed = null },
            title = { Text("One slip found") },
            text = { Text("These words open your vault once one thing is corrected: $change. Please correct your paper too.") },
            confirmButton = { Button(onClick = { fixed = null; model.establish(p, ref, label) }) { Label("Recover") } },
            dismissButton = { TextButton(onClick = { fixed = null }) { Label("Cancel") } },
        )
    }
}
