package com.eumeter.eubooks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

enum class Dir { NEXT, PREV }

/**
 * A PAGE IN MID-TURN (docs/EUBOOKS.md §3). The whole turn is two points:
 * [corner], where the page's corner lies when flat (on its outer edge), and
 * [tip], where that corner is now. The fold is the line halfway between them.
 * The finger moves [tip] directly; a release, a tap or a key moves it with a
 * spring. Curl, Slide and None are three ways of drawing the same two points.
 *
 * Turning forward, the page turned is the current one and the next lies under
 * it; turning back, the previous page comes back over the current one, its
 * tip starting fully turned (left of the spine).
 */
class TurnState {
    var dir by mutableStateOf<Dir?>(null)
        internal set
    var corner by mutableStateOf(Offset.Zero)
        internal set
    var tip by mutableStateOf(Offset.Zero)
        internal set
    internal var width = 1f
    internal var height = 1f
    internal var job: Job? = null
    /** Where the running animation is headed: true = the turn completes. */
    internal var committing = false
    internal var onTurned: (Dir) -> Unit = {}
    /** Whether there is a page to turn to, laid out and ready; and whether the book itself ends here. */
    internal var canNext = true
    internal var canPrev = true
    internal var atEnd = false
    internal var atStart = false
    /** A turn was asked for past the book's end or before its beginning. */
    internal var onLimit: (Dir) -> Unit = {}

    /** 0 = flat (the front page fully shown), 1 = turned. */
    val progress: Float get() = if (dir == null) 0f else ((corner.x - tip.x) / (2 * width)).coerceIn(0f, 1f)

    internal fun turnedTip(o: Offset) = Offset(-width, o.y)

    /** A running turn finishes at once (a new gesture, tap or key came): nothing is dropped. */
    fun finishNow() {
        val d = dir ?: return
        job?.cancel(); job = null
        val done = committing
        dir = null
        if (done) onTurned(d)
    }

    /** Keeps the page attached at the spine: the tip can't be further from either end of the spine than the corner is. */
    internal fun constrain(f: Offset): Offset {
        var p = Offset(minOf(f.x, corner.x), f.y)
        repeat(2) {
            for (s in arrayOf(Offset(0f, 0f), Offset(0f, height))) {
                val r = (corner - s).getDistance()
                val d = p - s
                val l = d.getDistance()
                if (l > r && l > 0f) p = s + d * (r / l)
            }
        }
        return p
    }
}

/** The corner a grab at height [y] lifts: the top corner, the bottom one, or the edge itself between them. */
private fun cornerFor(y: Float, w: Float, h: Float) = when {
    y < h * 0.25f -> Offset(w, 0f)
    y > h * 0.75f -> Offset(w, h)
    else -> Offset(w, y)
}

/**
 * Turns a page with an animation, as a tap or a key does: the corner lifts a little as it travels.
 * A turn still running finishes first (nothing dropped); this one runs as the state's job, so the
 * next tap or key can finish it in turn.
 *
 * THE BOOK'S TWO ENDS ARE HARD (Jim, 2026-12-23: "when on the first page it just endlessly keeps flipping page
 * backwards"). Until then a tap, a key or the wheel ran the whole turn whether or not there was a page to turn to:
 * a blank page curled over, and then the same page stood there again, for as long as one pressed. Now a turn that has
 * no page to go to never starts: at the last page the corner lifts a little and settles back, at the first nothing
 * moves, and the reader is told once ([TurnState.onLimit]) so it can say "the beginning" or "the end". A page that
 * exists but is not laid out yet is simply waited for: nothing moves and nothing is said.
 */
fun TurnState.launchTurn(scope: kotlinx.coroutines.CoroutineScope, d: Dir, style: TurnStyle) {
    finishNow()
    if (!(if (d == Dir.NEXT) canNext else canPrev)) {
        if (if (d == Dir.NEXT) atEnd else atStart) { if (d == Dir.NEXT) nudge(scope, style); onLimit(d) }
        return
    }
    if (style == TurnStyle.NONE || style == TurnStyle.SCROLL) { onTurned(d); return }
    val o = Offset(width, height * 0.96f)
    corner = o; committing = true
    tip = if (d == Dir.NEXT) o else turnedTip(o)
    dir = d
    job = scope.launch {
        val a = Animatable(0f)
        a.animateTo(1f, tween(if (style == TurnStyle.CURL) 520 else 300, easing = FastOutSlowInEasing)) {
            val t = if (d == Dir.NEXT) value else 1f - value
            tip = Offset(width - 2 * width * t, o.y - sin(PI * t).toFloat() * height * (if (style == TurnStyle.CURL) 0.12f else 0f))
        }
        // reached only when not cancelled: finishNow() (which cancels) has turned the page itself
        job = null
        dir = null
        onTurned(d)
    }
}

/** The last page's corner lifts a little and lies back: there is no page under it to turn to. Never a turn. */
internal fun TurnState.nudge(scope: kotlinx.coroutines.CoroutineScope, style: TurnStyle) {
    if (style != TurnStyle.CURL || dir != null) return
    val o = Offset(width, height * 0.96f)
    corner = o; committing = false; tip = o; dir = Dir.NEXT
    job = scope.launch {
        val a = Animatable(0f)
        a.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) {
            val t = sin(PI * value).toFloat()
            tip = Offset(width - width * LIFT * t, o.y - height * 0.02f * t)
        }
        job = null; dir = null
    }
}

/** How far the last page's corner can be lifted, as a share of the page's width. */
internal const val LIFT = 0.07f

/**
 * THE PAGE, turnable. [drawPage] draws a page by its place: 0 the current one,
 * 1 the next, -1 the previous.
 *
 * WHAT A HAND DOES ON THE PAGE (Jim, 2026-12-23: "one click on a word should never ever highlight"):
 *  - a CLICK or a TAP is [onTap] and nothing else: the reader turns the page at the edges, shows its bar in the middle,
 *    opens a highlight or follows a link. It never selects and never highlights;
 *  - SELECTING IS DELIBERATE. With a mouse: a drag that starts on the book's words ([onWords]) selects
 *    ([onPress], [onPressMove], [onPressEnd]); a drag that starts in the outer tenth of the page, or off the words, turns
 *    the page with the curl. A double click is [onDouble] (a word), a third click [onTriple] (the paragraph). With a
 *    finger: a long press selects a word and a drag from there extends it; every other drag turns the page. A drag that
 *    starts on a selection's handle ([onGrab]) moves that end;
 *  - a single click on words waits the moment a double click takes, so the first of two clicks does nothing by itself.
 *
 * [rtl]: a book read right to left: the page is turned from its left edge, and everything here is its mirror.
 */
@Composable
fun PageTurner(
    state: TurnState,
    style: TurnStyle,
    canNext: Boolean,
    canPrev: Boolean,
    look: PageLook,
    drawPage: DrawScope.(Int) -> Unit,
    onTurned: (Dir) -> Unit,
    onTap: (Offset, Boolean) -> Unit,
    onPress: (Offset) -> Unit,
    onPressMove: (Offset) -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
    /** The book ends here: a turn forward (or back) is refused and said, not waited for. */
    atEnd: Boolean = !canNext,
    atStart: Boolean = !canPrev,
    onLimit: (Dir) -> Unit = {},
    onWords: (Offset) -> Boolean = { false },
    onDouble: (Offset) -> Unit = {},
    onTriple: (Offset) -> Unit = {},
    onGrab: (Offset) -> Boolean = { false },
    rtl: Boolean = false,
    /**
     * A table wider than the page under a point: a drag sideways that starts there moves the table and never turns the
     * page, also when the table is at its end (pushing it to its end and once more would turn the page by accident). The
     * page is turned beside the table, by a tap at the page's edge, or by a key.
     */
    onSide: (Offset) -> TableBox? = { null },
    /**
     * Whether a click at a point turns the page (the sides of the page) or not (its middle). Given, a mouse's click never
     * waits to see whether a second one follows: at the sides every click turns at once, two quick ones two pages, and
     * a double click chooses a word only in the middle, where the single click has already done its small thing (the
     * bar). Not given (null), a click on words waits a double click's time before it acts, as it always did.
     */
    onZone: ((Offset) -> Boolean)? = null,
) {
    val scope = rememberCoroutineScope()
    val turned by rememberUpdatedState(onTurned)
    state.onTurned = { turned(it) }
    val limit by rememberUpdatedState(onLimit)
    state.onLimit = { limit(it) }
    state.canNext = canNext; state.canPrev = canPrev; state.atEnd = atEnd; state.atStart = atStart
    val next by rememberUpdatedState(canNext)
    val prev by rememberUpdatedState(canPrev)
    val st by rememberUpdatedState(style)
    val tap by rememberUpdatedState(onTap)
    val press by rememberUpdatedState(onPress)
    val pressMove by rememberUpdatedState(onPressMove)
    val pressEnd by rememberUpdatedState(onPressEnd)
    val words by rememberUpdatedState(onWords)
    val double by rememberUpdatedState(onDouble)
    val triple by rememberUpdatedState(onTriple)
    val grab by rememberUpdatedState(onGrab)
    val sideAt by rememberUpdatedState(onSide)
    val zone by rememberUpdatedState(onZone)
    val mirrored by rememberUpdatedState(rtl)

    Canvas(modifier.pointerInput(Unit) {
        // the clicks of a mouse, counted: where and when the last one ended, and a single click still waiting to act
        var clicks = 0; var lastUp = 0L; var lastAt = Offset.Zero
        var waiting: Job? = null
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            waiting?.cancel(); waiting = null
            state.finishNow()
            val w = size.width.toFloat(); val h = size.height.toFloat()
            state.width = w; state.height = h
            // the page as the curl sees it: a book read right to left is its mirror
            fun m(o: Offset) = if (mirrored) Offset(w - o.x, o.y) else o
            val mouse = down.type == PointerType.Mouse
            val shift = currentEvent.keyboardModifiers.isShiftPressed
            val slop = viewConfiguration.touchSlop
            val edge = down.position.x < w * 0.10f || down.position.x > w * 0.90f
            val onText = words(down.position)
            val handle = grab(down.position)
            val wide = sideAt(down.position)
            // a tap, a drag, or (a finger held without moving) a press
            // (an end of what is chosen is taken hold of only once it is moved: a click there is still a click, so a third
            // click on a word just chosen is the paragraph and not a hold of its end)
            val first: String = withTimeoutOrNull(if (mouse || handle) Long.MAX_VALUE / 4 else viewConfiguration.longPressTimeoutMillis) {
                var r: String? = null
                while (r == null) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    r = when {
                        c == null || !c.pressed -> "up"
                        (c.position - down.position).getDistance() > slop -> if (handle) "select" else if (mouse && onText && !edge) "press"
                            else if (wide != null && (c.position - down.position).let { kotlin.math.abs(it.x) > kotlin.math.abs(it.y) }) "side" else "drag"
                        else -> null
                    }
                }
                r
            } ?: "press"
            when (first) {
                "up" -> {
                    if (handle) pressEnd()      // the end was touched and not moved: let go of it; what is chosen stays
                    if (!mouse) { tap(down.position, false); return@awaitEachGesture }
                    val now = down.uptimeMillis
                    clicks = if (now - lastUp <= viewConfiguration.doubleTapTimeoutMillis && (down.position - lastAt).getDistance() < slop * 3) clicks + 1 else 1
                    lastUp = now; lastAt = down.position
                    when {
                        // at the very edge clicks are for turning, one page each however fast: a second one chooses no word there
                        edge -> tap(down.position, shift)
                        // where a click turns the page it turns, at once and each time (the second walk: a click waited
                        // 0.4 s there, and two quick ones chose a word instead of turning twice)
                        zone?.invoke(down.position) == true -> { clicks = 0; tap(down.position, shift) }
                        clicks == 2 -> double(down.position)
                        clicks >= 3 -> { triple(down.position); clicks = 0 }
                        // in the middle the click acts at once too; a second one then chooses the word under it
                        zone != null -> tap(down.position, shift)
                        // (no zones given) on words a second click may follow (a word is chosen): the single click acts when it has not
                        onText && !edge && !shift -> waiting = scope.launch { kotlinx.coroutines.delay(viewConfiguration.doubleTapTimeoutMillis); waiting = null; tap(down.position, false) }
                        else -> tap(down.position, shift)
                    }
                }
                "press", "select" -> {
                    if (first == "press") press(down.position)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        pressMove(c.position); c.consume()
                    }
                    pressEnd()
                }
                "side" -> {
                    // the table goes with the finger; the page stays
                    var lastX = down.position.x
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        wide?.drag(c.position.x - lastX); lastX = c.position.x; c.consume()
                    }
                }
                "drag" -> {
                    // UP OR DOWN IS NOT A TURN (the sixth walk: a swipe straight down turned a page back): a finger that goes
                    // more than twice as far up or down as to the side turns nothing, until it goes to the side
                    fun upright(c: androidx.compose.ui.input.pointer.PointerInputChange) = (c.position - down.position).let { kotlin.math.abs(it.x) < maxOf(slop / 2, kotlin.math.abs(it.y) / 2) }
                    var now = currentEvent.changes.firstOrNull { it.id == down.id }
                    while (now != null && now.pressed && upright(now)) { now.consume(); now = awaitPointerEvent().changes.firstOrNull { it.id == down.id } }
                    if (now == null || upright(now)) return@awaitEachGesture
                    // which way: the first movement says
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, m(down.position))
                    val firstEv = currentEvent.changes.firstOrNull { it.id == down.id }
                    val dx0 = m(firstEv?.position ?: down.position).x - m(down.position).x
                    val d = if (dx0 < 0) Dir.NEXT else Dir.PREV
                    val allowed = (d == Dir.NEXT && next) || (d == Dir.PREV && prev)
                    // at the last page the corner may be lifted a little and never turned; at the first there is nothing to lift
                    val lift = !allowed && d == Dir.NEXT && state.atEnd && st == TurnStyle.CURL
                    if (allowed || lift) {
                        val o = cornerFor(down.position.y, w, h)
                        state.corner = o
                        val start = if (d == Dir.NEXT) o else state.turnedTip(o)
                        state.dir = d; state.tip = start; state.committing = false
                    }
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPosition(c.uptimeMillis, m(c.position))
                        if (!c.pressed) break
                        c.consume()
                        if (!allowed && !lift) continue
                        val delta = m(c.position) - m(down.position)
                        val o = state.corner
                        // forward, the corner is under the finger; back, the fold is (the page comes from behind the spine)
                        val raw = if (d == Dir.NEXT) o + delta else state.turnedTip(o) + delta * 2f
                        state.tip = state.constrain(if (lift) Offset(raw.x.coerceAtLeast(o.x - w * LIFT), o.y + (raw.y - o.y).coerceIn(-h * 0.03f, h * 0.03f)) else raw)
                    }
                    if (lift) {
                        state.job = scope.launch {
                            val a = Animatable(state.tip, Offset.VectorConverter)
                            a.animateTo(state.corner, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)) { state.tip = value }
                            state.job = null; state.dir = null
                        }
                        limit(d)
                    } else if (!allowed) {
                        if (if (d == Dir.NEXT) state.atEnd else state.atStart) limit(d)
                    } else {
                        val v = tracker.calculateVelocity()
                        val fling = 600f * density
                        val p = state.progress
                        val commit = when (d) {
                            Dir.NEXT -> v.x < -fling || (v.x <= fling && p > 0.22f)
                            Dir.PREV -> v.x > fling || (v.x >= -fling && p < 0.78f)
                        }
                        if (st == TurnStyle.NONE) {
                            state.dir = null
                            if (commit) turned(d)
                        } else {
                            state.committing = commit
                            val target = if (commit == (d == Dir.NEXT)) state.turnedTip(state.corner) else state.corner
                            state.job = scope.launch {
                                val a = Animatable(state.tip, Offset.VectorConverter)
                                a.animateTo(target, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
                                    initialVelocity = Offset(v.x, v.y)) { state.tip = state.constrain(value) }
                                state.job = null
                                state.dir = null
                                if (commit) turned(d)
                            }
                        }
                    }
                }
            }
        }
    }) {
        state.width = size.width; state.height = size.height
        val d = state.dir
        if (d == null) { drawPage(0); return@Canvas }
        val front = if (d == Dir.NEXT) 0 else -1
        val under = if (d == Dir.NEXT) 1 else 0
        // right to left: the whole turn is drawn as its mirror, each page on it the right way round again
        val flip: DrawScope.(DrawScope.() -> Unit) -> Unit = { block -> if (rtl) withTransform({ scale(-1f, 1f, pivot = Offset(size.width / 2, size.height / 2)) }) { block() } else block() }
        val page: DrawScope.(Int) -> Unit = { rel -> flip { drawPage(rel) } }
        flip {
            when (style) {
                TurnStyle.CURL -> drawCurl(front, under, state.corner, state.tip, look, page)
                TurnStyle.SLIDE -> {
                    val t = state.progress
                    page(under)
                    translate(left = -t * size.width) {
                        page(front)
                        // the sliding page's edge casts a little shadow on the one beneath
                        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.28f * (1 - t)), Color.Transparent),
                            startX = size.width, endX = size.width + 18f * density), topLeft = Offset(size.width, 0f),
                            size = androidx.compose.ui.geometry.Size(18f * density, size.height))
                    }
                }
                TurnStyle.FADE -> {
                    // the page beneath shows through the one leaving, with nothing moving
                    val t = state.progress.coerceIn(0f, 1f)
                    page(under)
                    drawIntoCanvas { it.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { alpha = 1f - t }) }
                    page(front)
                    drawIntoCanvas { it.restore() }
                }
                else -> page(if (state.progress > 0.5f) under else front)
            }
        }
    }
}

// ── the curl ───────────────────────────────────────────────────────────────

/** The page rectangle cut by the fold: the part on the fold's [side] (+1: the corner's side, -1: the spine's). */
private fun cut(w: Float, h: Float, m: Offset, n: Offset, side: Float): List<Offset> {
    val poly = listOf(Offset(0f, 0f), Offset(w, 0f), Offset(w, h), Offset(0f, h))
    fun s(p: Offset) = ((p.x - m.x) * n.x + (p.y - m.y) * n.y) * side
    val out = ArrayList<Offset>(6)
    for (i in poly.indices) {
        val a = poly[i]; val b = poly[(i + 1) % poly.size]
        val sa = s(a); val sb = s(b)
        if (sa >= 0f) out += a
        if ((sa >= 0f) != (sb >= 0f)) out += a + (b - a) * (sa / (sa - sb))
    }
    return out
}

private fun pathOf(pts: List<Offset>) = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts[0].x, pts[0].y); for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y); close()
}

/** The mirror across the fold (the line through [m] perpendicular to [n]). */
internal fun foldMirror(m: Offset, n: Offset): Matrix {
    val dx = -n.y; val dy = n.x
    val r00 = 2 * dx * dx - 1; val r01 = 2 * dx * dy; val r10 = r01; val r11 = 2 * dy * dy - 1
    val tx = m.x - (r00 * m.x + r01 * m.y); val ty = m.y - (r10 * m.x + r11 * m.y)
    return Matrix(floatArrayOf(r00, r10, 0f, 0f, r01, r11, 0f, 0f, 0f, 0f, 1f, 0f, tx, ty, 0f, 1f))
}

private fun DrawScope.drawCurl(front: Int, under: Int, o: Offset, f: Offset, look: PageLook, drawPage: DrawScope.(Int) -> Unit) {
    val w = size.width; val h = size.height
    val span = o - f
    val len = span.getDistance()
    if (len < 0.5f) { drawPage(front); return }
    val n = span / len                       // from the fold toward the corner's side
    val m = (o + f) / 2f
    val keep = cut(w, h, m, n, -1f)
    val lifted = cut(w, h, m, n, 1f)
    if (lifted.size < 3) { drawPage(front); return }
    if (keep.size < 3) { drawPage(under); return }
    val mirror = foldMirror(m, n)
    val flap = lifted.map { mirror.map(it) }
    // how deep the flap is, from the fold to its furthest point
    val depth = lifted.maxOf { (it - m).x * n.x + (it - m).y * n.y }.coerceAtLeast(1f)

    // 1. what stays of the front page
    clipPath(pathOf(keep)) { drawPage(front) }
    // 2. the page beneath, where the front one has lifted off; darker under the fold
    clipPath(pathOf(lifted)) {
        drawPage(under)
        val reach = minOf(depth, 0.10f * w + 0.25f * depth)
        drawRect(Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent), start = m, end = m + n * reach))
    }
    // 3. the flap's shadow on the front page, a little off its edge
    val shadow = Path().apply { addPath(pathOf(flap), offset = Offset(-n.x * 3f * density, 3f * density)) }
    clipPath(pathOf(keep)) { drawPath(shadow, Color.Black.copy(alpha = 0.22f)) }
    // 4. the flap: the back of the page, its words showing through faintly, mirrored as paper shows them
    val back = lerp(look.paper, look.ink, 0.05f)
    withTransform({ transform(mirror) }) {
        clipPath(pathOf(lifted)) {
            drawRect(back)
            drawIntoCanvas { it.saveLayer(Rect(0f, 0f, w, h), Paint().apply { alpha = 0.06f }) }
            drawPage(front)
            drawIntoCanvas { it.restore() }
        }
    }
    // 5. the bend: light along the fold, deepening toward the turned-over edge
    clipPath(pathOf(flap)) {
        drawRect(Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.10f), 0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.20f),
            start = m, end = m - n * depth))
    }
}

/** For tests: the tip mirrored back across the fold lands on the corner. */
internal fun mirrorCheck(o: Offset, f: Offset): Offset {
    val n = (o - f) / (o - f).getDistance()
    return foldMirror((o + f) / 2f, n).map(o)
}
