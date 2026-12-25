package com.eumeter.eubooks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.look.euFocusRing
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * KEYS TYPED BEFORE A FIELD HAS THEM ARE KEPT FOR IT (the second walk, 2026-12-24: "Go to a page" lost the first digit
 * typed quickly, the shelf's search its first letter). A field that opens has the keyboard a few frames after it is
 * asked for, and what is typed in between went to nothing. The window tells this of every key ([before], then [free]
 * for one that nothing on the window took); the field, when the keys land on it, takes what was typed since it began
 * to open ([since]) and goes on from there. A window with a keyboard has one (the computer); a phone's keyboard comes
 * up after the field has the keys, so there is nothing to lose there.
 */
class EarlyKeys {
    private val kept = ArrayList<Pair<Long, Int>>()
    private var pending = 0L
    private var taken = 0L
    private fun now() = System.nanoTime() / 1_000_000

    /** From the window, before anything on it sees the key. */
    @Synchronized fun before(e: KeyEvent) {
        if (e.type != KeyEventType.KeyDown) return
        if (pending != 0L) taken = pending      // the one before was never given back: something took it (Ctrl+G, a turn)
        pending = now()
    }

    /** From the window: a key that nothing on it took. */
    @Synchronized fun free(e: KeyEvent) {
        if (e.type != KeyEventType.KeyDown) return
        val at = pending.takeIf { it != 0L } ?: now(); pending = 0L
        val cp = e.utf16CodePoint
        if (e.isCtrlPressed || e.isAltPressed || e.isMetaPressed || cp < 32 || cp == 0xFFFF || !Character.isValidCodePoint(cp) || Character.isISOControl(cp)) return
        kept.removeAll { at - it.first > 3000 }
        kept += at to cp
    }

    /**
     * What was typed and taken by nothing since a field began to open: since it was first drawn at [opened], or since
     * the key that opened it when that was a moment before. Taken once.
     */
    @Synchronized fun since(opened: Long): String {
        if (pending != 0L) { taken = pending; pending = 0L }
        val from = if (taken != 0L && opened - taken in 0..600) taken else opened
        val s = StringBuilder(); for ((t, c) in kept) if (t >= from) s.appendCodePoint(c)
        kept.clear(); return s.toString()
    }

    companion object { fun clock() = System.nanoTime() / 1_000_000 }
}

/**
 * A field that is to be typed in the moment it is there (a dialog's, a search opened by a key): it asks for the keys
 * when it is first placed, asks again until they are seen to have landed, and is then handed what was typed meanwhile
 * ([onEarly], to be put in front of the caret). One way for every such field, so none loses a first letter.
 */
@Composable
internal fun Modifier.typedAtOnce(wanted: Boolean = true, onEarly: (String) -> Unit): Modifier {
    val host = LocalHost.current
    val field = remember { FocusRequester() }
    val opened = remember { EarlyKeys.clock() }
    val state = remember { booleanArrayOf(false, false) }       // asked at its first placing; the keys have landed
    val early by rememberUpdatedState(onEarly)
    if (wanted) LaunchedEffect(Unit) { var tries = 0; while (!state[1] && tries++ < 60) { runCatching { field.requestFocus() }; androidx.compose.runtime.withFrameNanos { } } }
    return this.onFocusChanged { if (it.hasFocus && !state[1]) { state[1] = true; if (wanted) host.early?.since(opened)?.takeIf { s -> s.isNotEmpty() }?.let { s -> early(s) } } }
        .focusRequester(field)
        .onGloballyPositioned { if (wanted && !state[0]) { state[0] = true; runCatching { field.requestFocus() } } }
}

/** [early] put at the caret of what stands in a field, the caret after it. */
internal fun TextFieldValue.typed(early: String): TextFieldValue {
    val at = selection.min.coerceIn(0, text.length)
    return TextFieldValue(text.substring(0, at) + early + text.substring(selection.max.coerceIn(at, text.length)), TextRange(at + early.length))
}

/** What stands in a field, the caret at its end. */
internal fun fieldOf(text: String) = TextFieldValue(text, TextRange(text.length))

/**
 * A LIST THAT ANSWERS THE KEYS, on a computer (the second walk: the shelf and All highlights answered none). Page Down
 * and Page Up, Space and Shift+Space move it a screen; Down and Up a little; Home and End go to its ends; Ctrl+F is
 * [onFind]; and, while [typing] (no search field is open), a letter typed begins a search with that letter
 * ([onType]). Put on the whole page the list is on, so the keys come here from whatever on it has them. The page
 * asks for the keys whenever [free] (nothing lies over it), so they work without a click first, and takes them back
 * after a button on it was pressed with the mouse (a pressed button keeps the keyboard, and Space would press it
 * again); while the keyboard itself is what moves through the page (Tab, eu-look EuKeysMoving) they stay where they
 * are. Keys a field or a button uses for itself never come here. One way for every such list.
 */
@Composable
internal fun Modifier.listKeys(state: ScrollableState, free: Boolean, typing: Boolean, toStart: suspend () -> Unit, toEnd: suspend () -> Unit, onFind: () -> Unit, onType: (String) -> Unit): Modifier {
    val host = LocalHost.current
    if (!host.pointer) return this
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val has = remember { booleanArrayOf(false) }
    val height = remember { intArrayOf(0) }
    val line = with(LocalDensity.current) { 72 * density }
    val find by rememberUpdatedState(onFind); val begin by rememberUpdatedState(onType); val canType by rememberUpdatedState(typing)
    val start by rememberUpdatedState(toStart); val end by rememberUpdatedState(toEnd)
    val isFree by rememberUpdatedState(free)
    val began = remember { booleanArrayOf(false) }
    // whether the page itself has the keys, and not a field or a button on it: Space and letters are theirs then
    // (a space typed in the page's own search was taken for a screen down, and "orchard winter" became one word)
    val own = remember { booleanArrayOf(false) }
    androidx.compose.runtime.SideEffect { began[0] = false }
    LaunchedEffect(free, typing) { if (free && typing) { var tries = 0; while (!has[0] && tries++ < 60) { runCatching { focus.requestFocus() }; androidx.compose.runtime.withFrameNanos { } } } }
    return this.onSizeChanged { height[0] = it.height }.euFocusRing().onFocusChanged {
        has[0] = it.hasFocus; own[0] = it.isFocused
        // a button on the page took the keys by being pressed with the mouse: the page has them again
        if (it.hasFocus && !it.isFocused && canType && isFree && !com.eumeter.look.EuKeysMoving.on) scope.launch {
            // (asked again once the page has drawn anew: what took the keys may be a field of this page, which has
            // said so by then; one frame is too soon, a frame's waiters are woken before the page is made again)
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            if (canType && isFree && !com.eumeter.look.EuKeysMoving.on) runCatching { focus.requestFocus() }
        }
    }.focusRequester(focus).focusable().onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        if (ctrl && e.key == Key.F) { find(); return@onKeyEvent true }
        if (ctrl || e.isAltPressed) return@onKeyEvent false
        val page = height[0] * 0.8f
        fun by(px: Float): Boolean { scope.launch { state.scrollBy(px) }; return true }
        when (e.key) {
            Key.PageDown -> by(page)
            Key.PageUp -> by(-page)
            Key.DirectionDown -> by(line)
            Key.DirectionUp -> by(-line)
            Key.MoveHome -> { scope.launch { start() }; true }
            Key.MoveEnd -> { scope.launch { end() }; true }
            Key.Spacebar -> if (canType && own[0]) by(if (e.isShiftPressed) -page else page) else false
            else -> {
                val cp = e.utf16CodePoint
                // (the first letter begins the search; those typed after it before the page has drawn again are not
                // this page's to take, each would begin it anew: they are left, and the field takes them when it has
                // the keys, as it takes any key typed early)
                if (canType && own[0] && !began[0] && cp > 32 && cp != 0xFFFF && Character.isValidCodePoint(cp) && !Character.isISOControl(cp) && Character.isLetterOrDigit(cp)) { began[0] = true; begin(String(Character.toChars(cp))); true } else false
            }
        }
    }
}
