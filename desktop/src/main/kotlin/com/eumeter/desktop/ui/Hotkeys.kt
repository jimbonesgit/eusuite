package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalTextInputService
import androidx.compose.ui.text.input.TextInputService

/**
 * Window-level keyboard shortcuts. The Window (Main.kt) forwards every key
 * event here; MainScaffold installs the handler for as long as it is on
 * screen. Global by design — shortcuts must work wherever focus happens to
 * be, which is what makes a desktop app feel like one.
 */
class WindowKeys {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null

    /**
     * A TEXT FIELD HAS THE KEYBOARD (Jim, 2026-11-08: "when text entry is
     * up on desktop, arrow keys should move text not homescreen pages
     * behind it"). The window's shortcuts run BEFORE the focused field sees
     * a key, so an unmodified arrow meant for the caret flipped the page
     * under the entry. Kept by [TextFocusTracker]; a plain-key shortcut
     * (arrows, letters) stands down while this is true, a Ctrl one still works.
     */
    @Volatile
    var textInputActive = false

    /** What answers Ctrl+F in this window ([FindTargets]), and what Escape puts away in it (Theme.kt), newest last. */
    val finds = FindTargets()
    internal val escapes = ArrayDeque<() -> Unit>()

    /** Every key of the window comes here first (Main.kt; a lent tab's window the same). */
    fun onKey(e: KeyEvent): Boolean {
        // Escape belongs to whatever overlay is open, and only reaches the shortcuts when nothing claims it
        if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) escapes.lastOrNull()?.let { it(); return true }
        return handler?.invoke(e) ?: false
    }

    /**
     * What a key does when NOTHING took it: not an overlay, not a shortcut, not an open menu, not the
     * page's own key handler, not the field with the keyboard. The window hands a key here last
     * (Main.kt `onKeyEvent`), which is why Escape's step back ([EscapeBack]) lives here and not in
     * [handler]: an open menu or a page of Settings must have put itself away first.
     */
    @Volatile
    var after: ((KeyEvent) -> Boolean)? = null
    fun onKeyAfter(e: KeyEvent): Boolean = after?.invoke(e) ?: false
}

/**
 * ESCAPE STEPS BACK, as Back does on the phone (docs/SWEEP_2026-12-20.md A3): out of an inner view,
 * then to the place before, then home; never past home, and never out from under a field that is
 * being typed in: there the first Escape only lets go of the field, the text standing as it is.
 */
object EscapeBack {
    enum class Step { NOTHING, LEAVE_FIELD, BACK, HOME }

    /**
     * [typing]: a text field has the keyboard. [inner]: the page shows a view of its own with a way
     * out. [behind]: the trail holds a place. [atHome]: the main home's own grid, no room, no cabinet.
     */
    fun step(typing: Boolean, inner: Boolean, behind: Boolean, atHome: Boolean): Step = when {
        typing -> Step.LEAVE_FIELD
        inner -> Step.BACK
        atHome -> Step.NOTHING
        behind -> Step.BACK
        else -> Step.HOME
    }
}

/** The keys of the window with the strip. */
val Hotkeys = WindowKeys()

/** The keys of the window this is drawn in: eumeter's own, or a lent tab's (docs/SHARED_TABS.md §31). */
val LocalWindowKeys = staticCompositionLocalOf { Hotkeys }

/**
 * CTRL+F, IN WHATEVER IS OPEN (Jim, 2026-11-24). Each screen that can be
 * searched puts its own here for as long as it stands; the newest (a note
 * dialog over a list) answers. F3 and Escape reach an open find the same
 * way, wherever the focus is.
 */
class FindTargets {
    class Target(
        val open: () -> Unit,
        /** The next or previous match; false when no find is up here. */
        val step: (Boolean) -> Boolean = { false },
        /** Put the find away; false when none is up. */
        val close: () -> Boolean = { false },
    )
    private val targets = mutableListOf<Target>()
    fun add(t: Target) { targets += t }
    fun remove(t: Target) { targets -= t }
    fun open(): Boolean = targets.lastOrNull()?.let { it.open(); true } ?: false
    fun step(forward: Boolean): Boolean = targets.lastOrNull()?.step?.invoke(forward) ?: false
    fun close(): Boolean = targets.lastOrNull()?.close?.invoke() ?: false
}

/** This screen's answer to Ctrl+F while it is on screen. */
@Composable
fun FindTarget(
    enabled: Boolean = true,
    step: (Boolean) -> Boolean = { false },
    close: () -> Boolean = { false },
    open: () -> Unit,
) {
    val doOpen by rememberUpdatedState(open)
    val doStep by rememberUpdatedState(step)
    val doClose by rememberUpdatedState(close)
    val finds = LocalWindowKeys.current.finds
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val t = FindTargets.Target({ doOpen() }, { doStep(it) }, { doClose() })
        finds.add(t)
        onDispose { finds.remove(t) }
    }
}

/** This field is what Ctrl+F goes to, for as long as it is on screen. */
@Composable
fun Modifier.findField(): Modifier {
    val focus = remember { FocusRequester() }
    FindTarget { runCatching { focus.requestFocus() } }
    return this.focusRequester(focus)
}

/** [FindTarget] for a note's find: opens the bar, steps it, puts it away. */
@Composable
fun NoteFindTarget(find: com.eumeter.ui.note.NoteFindSession, enabled: Boolean = true, onClosed: () -> Unit, open: () -> Unit) =
    FindTarget(
        enabled = enabled,
        step = { forward -> find.isOpen.also { if (it) find.step(forward) } },
        close = { find.isOpen.also { if (it) { find.close(); onClosed() } } },
        open = open,
    )

/**
 * Keeps [Hotkeys.textInputActive] honest for every text field under it:
 * Compose's own text-input service is told when a field takes the
 * keyboard (startInput) and when it lets go (stopInput), so the flag
 * follows focus into and out of ANY field — the entry sheet, a search
 * box, the capture strip, a name prompt — with nothing added to the fields.
 */
@Suppress("DEPRECATION")
@Composable
fun TextFocusTracker(content: @Composable () -> Unit) {
    val real = LocalTextInputService.current
    val keys = LocalWindowKeys.current
    val tracked = remember(real) {
        if (real == null) null else TextInputService(
            object : androidx.compose.ui.text.input.PlatformTextInputService {
                private var session: androidx.compose.ui.text.input.TextInputSession? = null
                override fun startInput(
                    value: androidx.compose.ui.text.input.TextFieldValue,
                    imeOptions: androidx.compose.ui.text.input.ImeOptions,
                    onEditCommand: (List<androidx.compose.ui.text.input.EditCommand>) -> Unit,
                    onImeActionPerformed: (androidx.compose.ui.text.input.ImeAction) -> Unit,
                ) {
                    keys.textInputActive = true
                    session = real.startInput(value, imeOptions, onEditCommand, onImeActionPerformed)
                }
                override fun stopInput() {
                    keys.textInputActive = false
                    session?.let { real.stopInput(it) }
                    session = null
                }
                override fun showSoftwareKeyboard() { session?.showSoftwareKeyboard() }
                override fun hideSoftwareKeyboard() { session?.hideSoftwareKeyboard() }
                override fun updateState(
                    oldValue: androidx.compose.ui.text.input.TextFieldValue?,
                    newValue: androidx.compose.ui.text.input.TextFieldValue,
                ) { session?.updateState(oldValue, newValue) }
                override fun notifyFocusedRect(rect: androidx.compose.ui.geometry.Rect) { session?.notifyFocusedRect(rect) }
            },
        )
    }
    if (tracked == null) content()
    else CompositionLocalProvider(LocalTextInputService provides tracked) { content() }
}
