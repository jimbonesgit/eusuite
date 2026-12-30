package com.eumeter.keys.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * ONE CLIPBOARD FOR THE WHOLE APP (2026-12-25, the fifth read's finding 1; docs/EUSAFE.md §14.47). Everything
 * eusafe shows can be selected and copied, and stays so. But the Copy of a selection used to go through Compose's
 * own clipboard: an ordinary clip, shown in full by the system's preview, kept by a keyboard's history, never
 * cleared, while eusafe's copy icon beside the same text marked it sensitive and cleared it. A selection cannot
 * say whether it is a secret, so every one is taken as one: what is copied inside eusafe, by whatever control,
 * goes through [copy] (the model's [LockModel.copy] with sensitive = true: marked, labelled, cleared after the
 * person's own time). Pasting INTO eusafe reads the system's clipboard as before.
 */
class OwnClipboard(private val system: ClipboardManager, private val copy: (String) -> Unit) : ClipboardManager {
    override fun setText(annotatedString: AnnotatedString) = copy(annotatedString.text)
    override fun getText(): AnnotatedString? = system.getText()
    override fun hasText(): Boolean = system.hasText()
}

/** eusafe's own copy, set once at the root ([OwnText]); null outside it. */
val LocalOwnCopy = staticCompositionLocalOf<((String) -> Unit)?> { null }
/** The platform's own selection bar for the window this is called in; null where the platform's bar is left as it is. */
val LocalOwnBar = staticCompositionLocalOf<(@Composable () -> TextToolbar)?> { null }

/**
 * The root of every window and activity of eusafe stands inside this: the selection bar's Copy (and a text box's
 * Copy and Cut) is eusafe's own copy, and [bar], where the platform gives one, makes the bar itself (the phone's
 * has Copy, Paste, Cut and Select all and nothing that hands the selection to another app).
 */
@Composable
fun OwnText(copy: (String) -> Unit, bar: (@Composable () -> TextToolbar)? = null, content: @Composable () -> Unit) {
    val now = rememberUpdatedState(copy)
    val stable = remember { { text: String -> now.value(text) } }
    CompositionLocalProvider(LocalOwnCopy provides stable, LocalOwnBar provides bar) { OwnTextHere(content) }
}

/**
 * The same, said again inside a window of its own. A dialog is one: Compose gives each such window the system's
 * clipboard and bar afresh, so what the root set does not reach its text. Every dialog of eusafe is the
 * [AlertDialog] below, which stands its title and text inside this.
 */
@Composable
fun OwnTextHere(content: @Composable () -> Unit) {
    val copy = LocalOwnCopy.current
    if (copy == null) { content(); return }
    val system = LocalClipboardManager.current
    val clip = remember(system, copy) { if (system is OwnClipboard) system else OwnClipboard(system, copy) }
    val bar = LocalOwnBar.current?.invoke()
    if (bar != null) CompositionLocalProvider(LocalClipboardManager provides clip, LocalTextToolbar provides bar, content = content)
    else CompositionLocalProvider(LocalClipboardManager provides clip, content = content)
}

/**
 * A question that stands in a window of its own, with nothing of eusafe's page under it, has "Quit eusafe" under its
 * words ([AlertDialog]): this is what it does. Null everywhere else: the page has its own ([QuitLine]).
 */
val LocalQuitHere = staticCompositionLocalOf<(() -> Unit)?> { null }
/** Whether that Quit may be pressed yet ([Asks]). */
internal val LocalQuitLive = androidx.compose.runtime.compositionLocalOf<Boolean?> { null }

/** eusafe's page draws the questions of other programs over itself; false where they stand elsewhere (the computer: the panel at the tray). */
val LocalAsksOnPage = staticCompositionLocalOf { true }

/**
 * eusafe's dialog: Material's, with everything in it under eusafe's own clipboard and selection bar. It has
 * Material's name and shape on purpose, so that a dialog written the ordinary way in this package IS this one
 * (no file here imports Material's; a test reads the sources for that).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val quit = LocalQuitHere.current
    if (quit != null) {
        // the panel at the tray IS the question's window: its words stand in it as they are (a dialog would float in the
        // middle of a window that is cut to what it holds), with the way to end eusafe beside the answers
        val type = androidx.compose.material3.MaterialTheme.typography
        androidx.compose.foundation.layout.Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            icon?.invoke()
            title?.let { androidx.compose.material3.ProvideTextStyle(type.titleLarge) { OwnTextHere(it) } }
            text?.let { androidx.compose.foundation.layout.Box(Modifier.heightIn(max = 560.dp)) { androidx.compose.material3.ProvideTextStyle(type.bodyMedium) { OwnTextHere(it) } } }
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                androidx.compose.material3.TextButton(onClick = quit, enabled = LocalQuitLive.current != false) { Label("Quit eusafe") }
                dismissButton?.let { OwnTextHere(it) }
                OwnTextHere(confirmButton)
            }
        }
        return
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { OwnTextHere(confirmButton) },
        modifier = modifier,
        dismissButton = dismissButton?.let { { OwnTextHere(it) } },
        icon = icon,
        title = title?.let { { OwnTextHere(it) } },
        text = text?.let { { OwnTextHere(it) } },
        properties = properties,
    )
}
