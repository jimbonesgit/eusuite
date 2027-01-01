package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sideways scrolling flips home pages — the desktop's answer to a swipe.
 *
 * On the phone the pages live in a HorizontalPager and you swipe between
 * them. A desktop has no swipe, but it has the same gesture in two everyday
 * forms: a two-finger sideways push on a trackpad, and shift+wheel on a
 * mouse. Both arrive as horizontal scroll deltas.
 *
 * THE PASS IS THE WHOLE FIX. The grid sits inside a verticalScroll, and a
 * scroll container consumes wheel events on the MAIN pass — including the
 * horizontal ones it has no use for. Listening on Main (the default) meant
 * this modifier saw nothing at all, which is why sideways scrolling did
 * nothing. The INITIAL pass runs outside-in, before any child can consume,
 * so the page flip is decided before the scroll container sees the event.
 *
 * Only horizontal deltas are claimed; vertical scrolling passes straight
 * through, so the grid still scrolls as it should.
 *
 * [THRESHOLD] exists because trackpads emit a continuous stream of small
 * deltas rather than one discrete event: without accumulating, a single
 * push would race through every page at once. The accumulator resets on
 * direction change so a flick back the other way responds immediately
 * instead of first paying off the previous direction's debt. A mouse wheel
 * reports whole notches and is acted on at once — spinning a wheel to reach
 * a trackpad-sized threshold would feel broken.
 */
private const val THRESHOLD = 120f

/** Mouse wheels report whole notches; trackpads report small fractions. */
private const val WHEEL_NOTCH = 1f

/**
 * Horizontal scroll arrives as BUTTON PRESSES, not scroll events.
 *
 * Measured, not assumed: a probe window logging every pointer event showed
 * a two-finger sideways swipe on this hardware producing 262 button-4 and
 * 228 button-5 press/release pairs with dx=0 throughout, while vertical
 * scrolling produced ordinary Scroll events carrying dy. X11 sends
 * horizontal wheel as buttons 6/7, but AWT renumbers them — they surface
 * here as 4 and 5.
 */
private const val SCROLL_LEFT_BUTTON = 4
private const val SCROLL_RIGHT_BUTTON = 5

/**
 * ONE PUSH, ONE PAGE.
 *
 * The presses above come in bursts — a push is many presses, not one, and
 * on this hardware not even all in one direction. The original code
 * flipped on every press and yet turned roughly one page per push, by
 * accident: the flip lambda read the CURRENT page from the composition,
 * so every press in the same frame computed the same target and the burst
 * collapsed into one flip; only a push long enough to span several frames
 * turned two or more ("possible to go one page at a time but easily did
 * two or more" — Jim). A cooldown between flips (2026-09-13, first
 * attempt) made it far worse: it spread the flips OUT in time so each one
 * landed on a fresh page, and a human-length push went to the end every
 * time.
 *
 * So a push is treated as the unit. Its first presses are tallied for a
 * few milliseconds and the net direction turns ONE page (first press
 * breaks a tie); everything after that is the same push and is ignored
 * until the presses stop for [BURST_GAP_MS]. Two pages means two pushes.
 */
private const val VOTE_WINDOW_MS = 60L
private const val BURST_GAP_MS = 250L

internal class PressVote(private val clock: () -> Long = System::currentTimeMillis) {
    private var net = 0
    private var first = 0
    private var openedAt = 0L
    private var lastPressAt = Long.MIN_VALUE / 2
    private var decided = false

    /** A vote is collecting and needs deciding when its window closes. */
    val open: Boolean get() = openedAt != 0L && !decided

    /** Milliseconds until the open window closes (0 when overdue). */
    fun remainingMs(): Long = (openedAt + VOTE_WINDOW_MS - clock()).coerceAtLeast(0L)

    /**
     * Feed one press (+1 right, -1 left). Returns the page step to take
     * when this press closes the vote, else 0.
     */
    fun press(dir: Int): Int {
        val now = clock()
        if (now - lastPressAt >= BURST_GAP_MS) {
            // The presses stopped long enough: this is a new push.
            openedAt = now
            net = 0
            first = dir
            decided = false
        }
        lastPressAt = now
        if (decided) return 0
        net += dir
        return if (now - openedAt >= VOTE_WINDOW_MS) decide() else 0
    }

    /** Close the vote: the net direction, the first press on a tie. */
    fun decide(): Int {
        if (decided || openedAt == 0L) return 0
        decided = true
        return if (net != 0) net.sign else first
    }
}

/**
 * ONE PUSH, ONE PAGE — FOR EVERY SHAPE OF INPUT.
 *
 * PressVote gave the button-press shape that rule; the scroll-delta shape
 * had none. A sideways step that arrives as a wheel notch (|dx| ≥ 1) flipped
 * a page AT ONCE, so a push of six notches was six pages — the home ran to
 * its last page from a touch of the trackpad (Jim, 2026-09-23: "I touch a
 * sidescroll, it jumps to the edge"). The same hardware had sent button
 * presses when the vote was written; whatever changed the shape, the rule
 * must not depend on it.
 *
 * So the gate sits ABOVE both paths: every horizontal event either starts a
 * new push (the input had stopped for [BURST_GAP_MS]) or belongs to the
 * current one, and once the current push has turned its page, nothing else
 * in it can turn another. Two pages means two pushes.
 */
internal class PushGate(private val clock: () -> Long = System::currentTimeMillis) {
    private var lastAt = Long.MIN_VALUE / 2
    private var flipped = false

    /** Note one event. True when it BEGINS a new push. */
    fun event(): Boolean {
        val now = clock()
        val fresh = now - lastAt >= BURST_GAP_MS
        if (fresh) flipped = false
        lastAt = now
        return fresh
    }

    /** May this push still turn a page? */
    val open: Boolean get() = !flipped

    /** This push has turned its page. */
    fun flipped() { flipped = true }
}

/** Accumulated scroll travel between flips (shared with the page gutters). */
internal class SwipeTravel {
    private var travel = 0f

    /** A new push starts from nothing owed. */
    fun reset() { travel = 0f }

    /** The page step this delta completes: -1, 0 or +1. */
    fun feed(dx: Float): Int {
        if (abs(dx) >= WHEEL_NOTCH) {
            travel = 0f
            return if (dx > 0f) 1 else -1
        }
        if (travel != 0f && (dx > 0f) != (travel > 0f)) travel = 0f
        travel += dx
        if (abs(travel) < THRESHOLD) return 0
        val step = if (travel > 0f) 1 else -1
        travel = 0f
        return step
    }
}

fun Modifier.pageSwipe(
    enabled: Boolean,
    /** -1 = previous page, +1 = next page. */
    onFlip: (Int) -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this

    val flip by rememberUpdatedState(onFlip)
    // Survives recomposition: a per-lambda accumulator would reset mid-push
    // and never reach the threshold on a trackpad.
    val travel = remember { SwipeTravel() }
    val vote = remember { PressVote() }
    val gate = remember { PushGate() }
    // MEASURE, DON'T GUESS. Touch ~/.config/eumeter/swipe-probe and every
    // horizontal event this modifier sees is appended to swipe-probe.log
    // (shape, delta, time), tagged with THIS instance — so a run shows
    // how many swipe nodes saw one push, and which of them flipped.
    val probe = remember {
        val id = "swipe#" + Integer.toHexString(System.identityHashCode(Any()))
        SwipeProbe(id).also { it.log("init build=${BuildStamp.text}") }
    }

    // A plain awaitPointerEventScope loop, NOT awaitEachGesture: a scroll
    // never produces a pointer-down, so gating on awaitFirstDown would sit
    // there forever and no wheel or trackpad push would ever be seen.
    this.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                // While a vote is open, wait no longer than the window: a
                // push that has already ended must still be decided.
                val event = if (vote.open) {
                    withTimeoutOrNull(vote.remainingMs().coerceAtLeast(1L)) {
                        awaitPointerEvent(PointerEventPass.Initial)
                    }
                } else {
                    awaitPointerEvent(PointerEventPass.Initial)
                }
                if (event == null) {
                    val step = vote.decide()
                    if (step != 0 && gate.open) { flip(step); gate.flipped(); probe.log("decide → flip $step") }
                    continue
                }

                // A two-finger sideways swipe is not a scroll event at all
                // here — it is a button press (see the constants below), so
                // watching scrollDelta.x could never have worked whatever
                // pass, order or filter it used.
                //
                // Each of those buttons fires a PRESS and a RELEASE. Acting
                // on both would flip two pages per swipe, so only the press
                // is taken and the release is swallowed.
                // (Since 2027-01-01 the family's SidewaysPush makes each press one
                // wheel step before the window sees it, so that everything else
                // scrolls; the step says which button it was, and is counted
                // here as the press it is.)
                val step0 = event.nativeEvent as? com.eumeter.desk.SidewaysPush.Step
                val nativeButton = if (step0 != null) { if (step0.left) SCROLL_LEFT_BUTTON else SCROLL_RIGHT_BUTTON }
                    else (event.nativeEvent as? java.awt.event.MouseEvent)?.button
                if (nativeButton == SCROLL_LEFT_BUTTON || nativeButton == SCROLL_RIGHT_BUTTON) {
                    if (step0 != null || event.type == PointerEventType.Press) {
                        if (gate.event()) travel.reset()
                        probe.log("press button=$nativeButton open=${gate.open}")
                        if (gate.open) {
                            val step = vote.press(if (nativeButton == SCROLL_RIGHT_BUTTON) 1 else -1)
                            if (step != 0) { flip(step); gate.flipped(); probe.log("press → flip $step") }
                        }
                    }
                    event.changes.forEach { it.consume() }
                    continue
                }

                if (event.type != PointerEventType.Scroll) continue
                val dx = event.horizontalScroll() ?: continue   // vertical: the grid's

                if (gate.event()) travel.reset()
                probe.log("scroll dx=$dx open=${gate.open}")
                // Claim every sideways delta of the push, so the scroll
                // container underneath does not act on it either.
                event.changes.forEach { it.consume() }
                if (!gate.open) continue
                val step = travel.feed(dx)
                if (step != 0) { flip(step); gate.flipped(); probe.log("scroll → flip $step") }
            }
        }
    }
}

/** Appends to ~/.config/eumeter/swipe-probe.log while ~/.config/eumeter/swipe-probe exists. */
internal class SwipeProbe(private val tag: String = "") {
    fun log(line: String) = SwipeProbeLog.log(if (tag.isEmpty()) line else "[$tag] $line")
}

/** The one log every flip source writes to, so a run can be read as a whole. */
internal object SwipeProbeLog {
    // The same directory rule as Prefs: tests point it at build/test-prefs,
    // so a harness run never lands in the person's own log.
    private val dir = System.getProperty("eumeter.prefsDir")?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        ?: java.io.File(System.getProperty("user.home"), ".config/eumeter")
    private val enabled: Boolean get() = java.io.File(dir, "swipe-probe").exists()
    private val file = java.io.File(dir, "swipe-probe.log")
    fun log(line: String) {
        if (!enabled) return
        runCatching { file.appendText("${System.currentTimeMillis()} $line\n") }
    }
}

/**
 * Left/Right arrows flip home pages too.
 *
 * Scrolling is the direct analogue of a swipe, but a keyboard is how a lot
 * of desktop use actually happens, and arrows are what a launcher-like grid
 * is expected to answer to. Installed only while the home grid is showing
 * (the Hotkeys handler is global, so anything registered here must clean up
 * after itself) and deliberately UNMODIFIED: Ctrl+PageUp/Down already means
 * "switch tab", so page flipping must not shadow it.
 *
 * THE PAGE TAKES AN ARROW LAST ([WindowKeys.after]; Jim, 2026-12-30: in a quick
 * note the arrows turned the pages behind it). It used to take them first and
 * stand down while a field was known to have the keyboard, but a sheet or a
 * dialog is a layer with a text input of its own, which [TextFocusTracker]
 * never hears of. Whatever has a cursor now simply gets the arrow before the page.
 */
@Composable
fun PageArrowKeys(enabled: Boolean, onFlip: (Int) -> Unit) {
    val flip by rememberUpdatedState(onFlip)
    val keys = LocalWindowKeys.current
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val previous = keys.after
        keys.after = { e ->
            // A text field with the keyboard keeps its arrows (Hotkeys.textInputActive).
            val handled = e.type == KeyEventType.KeyDown && !keys.textInputActive &&
                !e.isCtrlPressed && !e.isAltPressed && !e.isMetaPressed &&
                when (e.key) {
                    Key.DirectionLeft -> { flip(-1); true }
                    Key.DirectionRight -> { flip(1); true }
                    else -> false
                }
            // Anything we don't claim still reaches the app's own last step (Escape).
            handled || previous?.invoke(e) ?: false
        }
        onDispose { keys.after = previous }
    }
}

/**
 * The horizontal component of a scroll, or null when this was a vertical one.
 *
 * Compose's own scrollDelta cannot answer this (see above), so the native
 * AWT event is consulted: a sideways gesture arrives either as a
 * shift-modified wheel or as a horizontal-axis wheel, depending on the
 * device and desktop environment. Falling back to Compose's x keeps this
 * working if a future version starts populating it.
 */
private fun androidx.compose.ui.input.pointer.PointerEvent.horizontalScroll(): Float? {
    val native = nativeEvent as? java.awt.event.MouseWheelEvent
    if (native != null) {
        val rotation = native.preciseWheelRotation.toFloat()
        if (rotation == 0f) return null
        // Shift+wheel is the conventional "scroll sideways" on a mouse, and
        // is also how a trackpad's horizontal axis reaches AWT on X11.
        if (native.isShiftDown) return rotation
        // A bare sideways swipe does not arrive as a wheel event at all on
        // X11 — it arrives as a button press, handled above.
        return null
    }
    val x = changes.fold(0f) { sum, c -> sum + c.scrollDelta.x }
    return x.takeIf { it != 0f }
}
