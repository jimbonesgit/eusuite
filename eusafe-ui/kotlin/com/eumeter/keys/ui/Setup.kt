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
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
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

/** The keyboard's doors of the app on screen ([KeyDoors]); a page sets Esc to its own way back. */
val LocalKeys = androidx.compose.runtime.staticCompositionLocalOf { KeyDoors() }

/**
 * A page's way back, on both doors: the system's Back (the phone) and Esc (a
 * real keyboard; see KeyDoors), while the page is shown. [Page] uses it; so
 * does a screen that draws its own bar (the grouped settings).
 */
@Composable
fun PageBack(onBack: (() -> Unit)?) {
    if (onBack != null) LocalBackKey.current(onBack)
    val keys = LocalKeys.current
    val backNow by androidx.compose.runtime.rememberUpdatedState(onBack)
    androidx.compose.runtime.DisposableEffect(onBack != null) {
        val esc = { backNow?.invoke(); Unit }
        if (onBack != null) keys.back = esc
        onDispose { if (keys.back === esc) keys.back = null }
    }
}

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
    PageBack(onBack)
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

/**
 * eusafe's own mark, the one on its icon (the geometry of eusafe/src/main/res/drawable/ic_launcher_foreground.xml, cut
 * to the drawing): until 2026-12-20 a plain orange square stood here, a logo nobody knew. No ground of its own.
 */
@Composable
fun EusafeMark(size: androidx.compose.ui.unit.Dp) {
    val ground = MaterialTheme.colorScheme.background
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val k = this.size.width / 54f
        fun x(v: Float) = (v - 27f) * k
        fun at(cx: Float, cy: Float) = androidx.compose.ui.geometry.Offset(x(cx), x(cy))
        val warm = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFFFD5F3A), Color(0xFFFBB82E)), startX = x(34.11f), endX = x(73.89f))
        drawRoundRect(warm, at(34.11f, 50.49f), androidx.compose.ui.geometry.Size(39.78f * k, 30.42f * k), androidx.compose.ui.geometry.CornerRadius(7.02f * k))
        for ((cx, cy) in listOf(38.79f to 45.34f, 40.83f to 37.74f, 46.39f to 32.17f, 54f to 30.13f, 61.6f to 32.17f, 67.17f to 37.74f, 69.21f to 45.34f))
            drawCircle(warm, 3.04f * k, at(cx, cy))
        drawCircle(ground, 3.98f * k, at(54f, 63.18f))
        drawPath(androidx.compose.ui.graphics.Path().apply {
            at(52.48f, 66f).let { moveTo(it.x, it.y) }; at(55.52f, 66f).let { lineTo(it.x, it.y) }
            at(56.12f, 74.29f).let { lineTo(it.x, it.y) }; at(51.88f, 74.29f).let { lineTo(it.x, it.y) }; close()
        }, ground)
    }
}

/** The mark and the name. Its line under it is the family's (EuApps). */
@Composable
fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        EusafeMark(48.dp)
        Column {
            Text("eusafe", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(com.eumeter.common.EuApps.EUSAFE.motto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
    com.eumeter.look.EuOutlinedTextField(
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
 * The first page (2026-12-20, Jim: "welcome screeens should be calmer and direct you to what you need and be similar no
 * matter how far along you are as a user"): the two ways to begin, each as plain as the other, and under them what eusafe
 * keeps, in the same rows, the same order and the same icons home has afterwards ([SafeRows]). A row here starts set-up
 * and ends at that thing. Nothing else.
 */
@Composable
fun WelcomeScreen(model: LockModel) {
    val d = model.platform.deviceWord
    Page("") {
        Spacer(Modifier.height(12.dp))
        Wordmark()
        Text("The safe of the eu family.", style = MaterialTheme.typography.titleLarge)
        Hint("What you keep here is locked, stays yours, and only you can open it. eusafe has no internet.")
        Spacer(Modifier.height(4.dp))
        Door(Icons.Outlined.Lock, "Set up eusafe", "About five minutes: how it opens on this $d, then 24 recovery words on paper. Have a pen ready.") { model.begin(null) }
        Door(Icons.Outlined.Devices, "I already use eusafe on another device", "Bring everything to this $d with your 24 words.", onClick = model::beginRecover)
        ListHead("What it keeps")
        SafeRows(model, welcome = true) { go ->
            model.begin(when (go) { Spot.BringIn -> DOOR_IMPORT; Spot.Other -> EntryVersion.KIND_NOTE; Spot.Record -> DOOR_PROTECT; else -> EntryVersion.KIND_LOGIN })
        }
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

// ---- the first step of a first run ---------------------------------------------------

/**
 * How eusafe opens on this device: a PIN or passphrase of eusafe's own, and
 * the fingerprint with it where the phone has a reader. The recovery words
 * come right after it (2026-12-20; from 2026-11-22 they waited on home).
 */
@Composable
fun StartScreen(model: LockModel, phrase: Phrase) {
    val p = model.platform
    val d = p.deviceWord
    val canFinger = !p.quickNeedsSecret && p.quickAvailable()
    var finger by remember { mutableStateOf(canFinger) }
    Page("Opening eusafe", onBack = model::backToWelcome) {
        Text(if (p.quickNeedsSecret) "Choose a passphrase" else "Choose a PIN or passphrase", style = MaterialTheme.typography.titleLarge)
        Hint(if (p.quickNeedsSecret) "It opens eusafe on this $d. It is eusafe's own: not your login password, and used nowhere else."
            else "It opens eusafe on this $d. It is eusafe's own, not the PIN of your screen lock. Digits or words, as you like; longer is safer.")
        PassphrasePair(
            label = if (p.quickNeedsSecret) "Passphrase for eusafe" else "PIN or passphrase for eusafe", min = p.typedMin,
            note = "Choose one you will remember. Until you have written down your recovery words (that comes next), it is the only way in.",
            confirmText = "Done", enabled = !model.busy,
            between = {
                if (canFinger) SwitchRow("Also open with fingerprint", finger,
                    detail = "The easiest way in. Your PIN or passphrase stays for when a finger won't read.") { finger = it }
            },
        ) { model.startVault(phrase, it, finger) }
        if (model.busy) Hint("Setting up…")
        Hint("Next, eusafe shows you 24 recovery words to write on paper. They open your vault if you forget your ${model.typedWord}, and bring it back if this $d is lost, as long as a copy is kept somewhere else too. eusafe asks about that copy afterwards.")
    }
}

// ---- the recovery words: why, the words, the check ----------------------------------

/**
 * Why there are words, and the fresh proof that shows them. The step right
 * after a new vault's passphrase, and opened from home (and Settings ›
 * Recovery) for as long as they aren't written.
 *
 * [inHand]: the passphrase was chosen a moment ago, so it is not asked again.
 * [first]: part of setting up, where "Later" goes on without them.
 */
@Composable
fun WhyWordsScreen(model: LockModel, onBack: () -> Unit, first: Boolean = false, inHand: (() -> Unit)? = null, onProof: (ByteArray) -> Unit) {
    val d = model.platform.deviceWord
    Page("Your recovery words", onBack = onBack) {
        Steps(1, 3)
        Text("The key to your vault is 24 words", style = MaterialTheme.typography.titleLarge)
        Point(Icons.Outlined.Lock, "Everything you keep is locked with one key: a list of 24 ordinary words, made for you when you started.")
        Point(Icons.Outlined.Restore, "They are the way back in if you forget your ${model.typedWord}. If this $d is lost or broken, they open the copy you keep elsewhere; eusafe asks about that next.")
        Point(Icons.Outlined.Edit, "Nobody else has them, so nobody can reset them. You keep them on paper.")
        Spacer(Modifier.height(4.dp))
        Hint("Have a pen and paper ready. This takes about three minutes.")
        if (inHand != null) FilledTonalButton(onClick = inHand, modifier = Modifier.fillMaxWidth()) { Label("Show my 24 words") }
        else Reconfirm(model, "First, show it is you: the words open everything.", action = "Show my 24 words", then = onProof)
        if (first) {
            TextButton(onClick = onBack) { Label("Later") }
            Hint("No pen here? It can wait, but until it is done your ${model.typedWord}${if (model.hasFinger) " or fingerprint" else ""} on this $d is the only way in: " +
                "forget it, or lose the $d, and what you keep here is gone for good. Home keeps asking.")
        }
    }
}

@Composable
fun NewPhraseScreen(phrase: Phrase, onBack: () -> Unit, onWritten: () -> Unit, model: LockModel? = null) {
    val words = remember(phrase) { phrase.words() }
    Page("Write them down", onBack = onBack) {
        Steps(2, 3)
        Text("Copy these 24 words onto paper", style = MaterialTheme.typography.titleLarge)
        Hint("In this order, with their numbers. Keep the paper where you keep important papers.")
        WordGrid(words)
        Warning("Paper only. No photo, no screenshot, no other app: whoever has these words can open your vault.")
        if (model != null) SheetOffer(model, words)
        FilledTonalButton(onClick = onWritten, modifier = Modifier.fillMaxWidth()) { Label("I've written them down") }
        Hint("Next, eusafe asks for four of them, to check your paper. Leaving now loses nothing: these stay your words, and eusafe shows them again." +
            (model?.record?.let { " Left untouched for ${lockWords(it.lockMinutes)}, eusafe locks itself; open it again and they are the same." } ?: ""))
    }
}

@Composable
fun ConfirmScreen(phrase: Phrase, onBack: () -> Unit, onConfirmed: () -> Unit) {
    val words = remember(phrase) { phrase.words() }
    val positions = remember(phrase) { (0 until 24).shuffled(SecureRandom()).take(4).sorted() }
    val typed = remember(phrase) { mutableStateOf(List(4) { "" }) }
    var wrong by remember(phrase) { mutableStateOf<String?>(null) }
    // ONE BACK = ONE STEP: back to the same words (2026-11-21).
    Page("Check your paper", onBack = onBack) {
        Steps(3, 3)
        Text("Type these four words", style = MaterialTheme.typography.titleLarge)
        Hint("From your paper, not from memory. This shows the paper can be read when you need it.")
        positions.forEachIndexed { i, pos ->
            com.eumeter.look.EuOutlinedTextField(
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
                if (bad == null) onConfirmed()
                else wrong = "Word ${bad.value + 1} doesn't match. Look again at your paper, or show the words again and correct it."
            },
            enabled = typed.value.all { it.isNotBlank() }, modifier = Modifier.fillMaxWidth(),
        ) { Label("Check") }
        TextButton(onClick = onBack) { Label("Show the words again") }
    }
}

/**
 * The whole errand, inside the open vault: why → the words → four of them
 * typed back → (once) the backup folder. The words are the vault's own, so
 * leaving at any point and coming back shows the SAME words (2026-11-22: Back
 * on "Write them down" used to throw them away and make new ones, unsaid).
 * They are held here only while this is on screen, and wiped when it goes —
 * by Back, or by the vault locking.
 *
 * [first]: a vault made a moment ago, its words in hand (wiped here). They
 * stand in for the fresh passphrase only as long as one would
 * ([LockModel.firstWordsStand]); Back is one step, and the backup folder is
 * left to home, so the person goes on to what they came for.
 */
@Composable
fun WordsFlow(model: LockModel, first: Phrase? = null, done: () -> Unit) {
    val settingUp = first != null
    var phrase by remember { mutableStateOf(first) }
    var stage by remember { mutableStateOf(0) }
    // Gone from the screen: what is in hand is wiped, and so is a proof that only arrives afterwards (a passphrase takes
    // a moment to check, and Later or Back may be pressed meanwhile).
    val gone = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { gone.set(true); phrase?.wipe() } }
    val p = phrase
    when {
        p == null || stage == 0 -> {
            val drop = { phrase?.wipe(); phrase = null }
            // Not shown yet, and the passphrase has grown old: the words are let go, and it is asked for after all.
            if (p != null) LaunchedEffect(p) { while (model.firstWordsStand()) kotlinx.coroutines.delay(5_000); drop() }
            WhyWordsScreen(model, onBack = { drop(); done() }, first = settingUp,
                inHand = if (p == null) null else ({ if (model.firstWordsStand()) stage = 1 else drop() })) { e -> if (gone.get()) e.fill(0) else { phrase?.wipe(); phrase = model.wordsOf(e); stage = 1 } }
        }
        stage == 1 -> NewPhraseScreen(p, onBack = if (settingUp) ({ stage = 0 }) else done, model = model, onWritten = { stage = 2 })
        stage == 2 -> ConfirmScreen(p, onBack = { stage = 1 }, onConfirmed = { model.wordsWritten(p); if (settingUp) { p.wipe(); done() } else stage = 3 })
        else -> BackupFolderScreen(model, afterWords = true, back = done)
    }
}

// ---- a copy outside this device ------------------------------------------------

/**
 * The backup folder, in plain words (2026-11-22: it was "Choose where your
 * vault is kept — pick a folder your devices already sync"): what it is, that
 * eusafe itself carries nothing anywhere, and that it can wait.
 */
@Composable
fun BackupFolderScreen(model: LockModel, afterWords: Boolean = false, back: () -> Unit) {
    val d = model.platform.deviceWord
    val r = model.record
    // Chosen: said once here, then on.
    val has = r != null && r.folderRef.isNotEmpty()
    val other = otherDevice(d)
    Page("Your other devices", onBack = back) {
        if (afterWords) {
            Text("Your words are written down", style = MaterialTheme.typography.titleLarge)
            Hint("Well done: that was the important part. One more thing makes them useful.")
        }
        if (has) {
            if (model.withEusync) {
                Hint("eusync takes a locked copy of your vault to your other devices. It cannot open it: only your 24 words do.")
                EusyncStanding(model)
                OnTheOtherDevice(model)
            } else {
                Hint("A locked copy of your vault is kept in ${r!!.folderLabel}. With that folder and your 24 words, everything comes back on a new $d.")
                Text("On your $other", style = MaterialTheme.typography.titleMedium)
                Hint("That folder has to be there too. Open eusafe, choose “I already use eusafe on another device”, choose the folder and type your 24 words.")
            }
            FilledTonalButton(onClick = back, modifier = Modifier.fillMaxWidth()) { Label("Done") }
            return@Page
        }
        Text("Also on your $other?", style = MaterialTheme.typography.titleLarge)
        Hint("Right now everything you keep in eusafe is on this $d only. If the $d is lost or broken, it is gone: " +
            "the 24 words are a key, and a key needs something to open.")
        // WITH EUSYNC ON THIS DEVICE there is one plain way, and no folder to choose (Jim, 2026-12-15: "should be simple").
        // The folder of the person's own choosing stays, behind More.
        if (model.platform.eusyncHere) {
            Hint("eusync can take a locked copy to your other devices, beside your record. It cannot open it: only your 24 words do. eusafe itself still has no internet.")
            if (model.busy) Hint("Copying…")
            FilledTonalButton(onClick = { model.keepWithEusync() }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Keep it with eusync") }
            TextButton(onClick = back) { Label("Not now") }
            Fold("More", "A folder you choose instead") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint("Any folder that is also somewhere else: one a cloud app on this $d already copies, or a USB stick you keep. " +
                        "eusafe puts a folder named eulock in it and keeps the locked copy there. The copy is kept in one place: with a folder chosen here, eusync does not carry the vault.")
                    model.platform.FolderButton("Choose a backup folder", "", weighty = false) { ref, label -> model.changeFolder(ref, label) }
                }
            }
        } else {
            Hint("Choose any folder that is also somewhere else: one that a sync or cloud app on this $d already copies, or a USB stick you keep. " +
                "eusafe puts a folder named eulock in it and keeps a locked copy of your vault there, up to date. Without the 24 words nobody can read it.")
            if (model.busy) Hint("Copying…")
            model.platform.FolderButton("Choose a backup folder", "", weighty = false) { ref, label -> model.changeFolder(ref, label) }
            TextButton(onClick = back) { Label("Not now") }
            Hint("If you use eusync for your eumeter record, set it up on this $d and come back here: there is then no folder to choose.")
        }
        Hint("Home keeps this until it is done.")
    }
}

// ---- the offer of an easier way in ------------------------------------------------

/**
 * After the 24 words were typed here (a vault brought to this device, or an
 * unlock with the words): an easier way in, offered once. On the phone a PIN
 * or passphrase and the fingerprint; on the desktop its passphrase.
 */
@Composable
fun QuickScreen(model: LockModel, phrase: Phrase, settingUp: Boolean = false) {
    val p = model.platform
    val canFinger = !p.quickNeedsSecret && p.quickAvailable()
    var finger by remember { mutableStateOf(canFinger) }
    Page("Opening eusafe") {
        Hint("So you don't type 24 words each time. The words still open eusafe whenever this can't.")
        when {
            // The desktop: a passphrase for this computer.
            p.quickNeedsSecret -> {
                Text("${p.quickSwitchLabel}?", style = MaterialTheme.typography.titleLarge)
                PassphrasePair("Passphrase for this computer", p.typedMin,
                    "Used only on this computer. Forgetting it loses nothing: the 24 words still open eusafe.", "Use this passphrase", enabled = !model.busy) { model.enrolQuick(phrase, it) }
            }
            // The phone with a PIN already (its fingerprint key was reset, or a reader has appeared): the fingerprint alone.
            model.hasTyped -> {
                Text("${p.quickSwitchLabel}?", style = MaterialTheme.typography.titleLarge)
                if (p.quickNote.isNotEmpty()) Hint(p.quickNote)
                FilledTonalButton(onClick = { model.enrolQuick(phrase, null) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.Fingerprint, "Use ${p.quickName}") }
            }
            else -> {
                Text("Choose a PIN or passphrase", style = MaterialTheme.typography.titleLarge)
                PassphrasePair("PIN or passphrase for eusafe", p.typedMin,
                    "eusafe's own, not the PIN of your screen lock. Forgetting it loses nothing: the 24 words still open eusafe.", "Use this", enabled = !model.busy,
                    between = {
                        if (canFinger) SwitchRow("Also open with fingerprint", finger, detail = p.quickNote.ifEmpty { null }) { finger = it }
                    }) { model.enrolPin(phrase, it, finger) }
                if (canFinger) TextButton(onClick = { model.enrolQuick(phrase, null) }, enabled = !model.busy) { IconLabel(Icons.Outlined.Fingerprint, "Fingerprint only, no PIN") }
            }
        }
        TextButton(onClick = { model.skipQuick(phrase) }) { Label(if (model.hasTyped) "Not now" else "Use the 24 words each time") }
        Hint("You can change this later in Settings › This ${p.deviceWord}.")
    }
}

// ---- recovering ---------------------------------------------------------------------

/** eusync fetching the vault to a device that has none yet: what it is doing, and when nothing comes, exactly why and what to do. */
@Composable
private fun EusyncFetch(model: LockModel, found: Boolean) {
    val d = model.platform.deviceWord
    val s = model.eusync
    val again: @Composable () -> Unit = { FilledTonalButton(onClick = { model.sendWithEusync() }, modifier = Modifier.fillMaxWidth()) { Label("Look again") } }
    val open: @Composable () -> Unit = { FilledTonalButton(onClick = { openEusync(model) }, modifier = Modifier.fillMaxWidth()) { Label("Open eusync") } }
    when {
        found -> Hint("Your vault is here." + (if (s?.running == true) " The last of it is still arriving." else "") + " Now your words:")
        model.eusyncAsking || !model.eusyncAsked -> Hint("Asking eusync to fetch it…")
        s == null -> { Warning("eusync did not answer. Open it on this $d; if it is an older one, update it. Then look again."); open(); again() }
        !s.carrying -> { Warning("eusync is not set up on this $d yet. Open it and join the folder your eumeter record is in. Then come back here: this goes on by itself."); open() }
        s.running -> Hint("eusync is fetching it…" + (if (s.line.isNotEmpty()) " ${s.line}" else ""))
        s.why != null -> { Warning("eusync could not fetch it: ${s.why}."); again() }
        else -> {
            Warning("eusync looked, and there is no eusafe vault in your record's folder yet. On the device that has your vault, open eusafe › Your other devices: it must say Sent. " +
                "If it does, check that eusync here syncs the same record.")
            again()
        }
    }
}

@Composable
fun RecoverScreen(model: LockModel) {
    var ref by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var keyIds by remember { mutableStateOf<Set<String>?>(null) }
    var looked by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf("") }
    var verdict by remember { mutableStateOf<String?>(null) }
    var fixed by remember { mutableStateOf<Pair<Phrase, String>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }

    LaunchedEffect(ref) {
        if (ref.isEmpty()) return@LaunchedEffect
        looked = false; keyIds = null; keyIds = model.keyIdsIn(ref); looked = true
        // With eusync (2026-12-20): looking opened eusafe's side for it; now it is asked to fetch, and looked after again
        // and again until the vault is here. Nobody has to open eusync for it.
        if (ref != LockModel.EUSYNC_REF) return@LaunchedEffect
        if (keyIds.isNullOrEmpty()) model.askEusync(carry = true)
        while (keyIds.isNullOrEmpty()) {
            kotlinx.coroutines.delay(1_500)
            if (!model.eusyncAsking) model.askEusync(carry = false)
            keyIds = model.keyIdsIn(ref)
        }
    }

    // 24 typed words are not thrown away by one stray Back.
    Page("Bring eusafe here", onBack = { if (words.isNotBlank()) askLeave = true else model.backToWelcome() }) {
        val viaEusync = ref == LockModel.EUSYNC_REF
        Text(if (model.platform.eusyncHere) "1. Where it is" else "1. The folder that holds it", style = MaterialTheme.typography.titleMedium)
        if (model.platform.eusyncHere) {
            if (viaEusync) EusyncFetch(model, found = !keyIds.isNullOrEmpty())
            else {
                Hint("If your other device keeps it with eusync, eusync fetches it to this ${model.platform.deviceWord} now.")
                FilledTonalButton(onClick = { ref = LockModel.EUSYNC_REF; label = LockModel.EUSYNC_LABEL; verdict = null }, modifier = Modifier.fillMaxWidth()) { Label("Bring it with eusync") }
            }
            Hint("Or, if you chose a folder for it yourself:")
        } else Hint("Your backup folder: the one you chose in eusafe, with a folder named eulock in it.")
        model.platform.FolderButton(if (ref.isEmpty() || viaEusync) "Choose the folder" else "Choose a different folder", if (viaEusync) "" else ref, weighty = false) { r, l -> ref = r; label = l; verdict = null }
        if (ref.isNotEmpty() && !viaEusync) {
            val k = keyIds
            when {
                !looked -> Hint("Looking in $label…")
                k == null -> Warning("$label couldn't be read. Choose it again, or check that it is reachable on this ${model.platform.deviceWord}.")
                k.isEmpty() -> Warning("No eusafe vault found in $label. Choose the folder that has a folder named eulock in it.")
                else -> Hint("Found a vault in $label.")
            }
        }

        Text("2. Your 24 words", style = MaterialTheme.typography.titleMedium)
        Hint("Numbers, commas and capitals don't matter, and the first four letters of a word are enough. " +
            "If you can't read one word, type ? in its place: eusafe can work out one.")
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
        if (keyIds.isNullOrEmpty()) Hint(if (model.platform.eusyncHere) "The vault has to be here first: the words are checked against it." else "Choose the folder first: the words are checked against the vault in it.")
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
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave?") },
        text = { Text("The words you typed are not kept anywhere: they would have to be typed again.") },
        confirmButton = { TextButton(onClick = { askLeave = false; model.backToWelcome() }) { Label("Leave") } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Label("Stay") } },
    )
}

// ---- this device's own record is damaged ------------------------------------------

/**
 * Not a first run (2026-11-22: a corrupt device file used to show the welcome
 * page, as if nothing had ever been kept): eusafe's own settings file on this
 * device can't be read, but what was kept is still here. The 24 words open
 * it; a backup folder brings it back too; starting empty is the last choice
 * and sets the old copy aside rather than deleting it.
 */
@Composable
fun DamagedScreen(model: LockModel) {
    val d = model.platform.deviceWord
    var words by remember { mutableStateOf("") }
    var askNew by remember { mutableStateOf(false) }
    Page("") {
        Wordmark()
        Text("eusafe needs your 24 words", style = MaterialTheme.typography.titleLarge)
        Warning("The file that remembers how eusafe opens on this $d is damaged or missing. " +
            "What you kept is still on this $d, locked. Your PIN, passphrase or fingerprint can't open it any more; your recovery words can.")
        WordsField(words, { words = it }, "Your 24 words")
        WordsFeedback(words)
        if (model.busy) Hint("Opening…")
        FilledTonalButton(onClick = { model.repairDevice(words) }, enabled = words.isNotBlank() && !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Open what is kept here") }
        NavRow("Bring it back from a backup folder", "The folder and the 24 words", model::beginRecover)
        TextButton(onClick = { askNew = true }) { Label("Start again with an empty vault…") }
    }
    if (askNew) AlertDialog(
        onDismissRequest = { askNew = false },
        title = { Text("Start empty?") },
        text = { Text("A new, empty vault is made. What was kept on this $d is set aside, not deleted, but eusafe will no longer show it; " +
            "only its own 24 words could open it again.") },
        confirmButton = { TextButton(onClick = { askNew = false; model.begin(null) }) { Text("Start empty", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askNew = false }) { Label("Cancel") } },
    )
}
