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
 */
fun TurnState.launchTurn(scope: kotlinx.coroutines.CoroutineScope, d: Dir, style: TurnStyle) {
    finishNow()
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

/**
 * THE PAGE, turnable. [drawPage] draws a page by its place: 0 the current one,
 * 1 the next, -1 the previous. [onTap], [onPress]/[onPressMove]/[onPressEnd]
 * (a long press, or with a mouse a press on the words: selecting) are the
 * reader's; a drag that is neither turns the page.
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
    onTap: (Offset) -> Unit,
    onPress: (Offset) -> Unit,
    onPressMove: (Offset) -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val turned by rememberUpdatedState(onTurned)
    state.onTurned = { turned(it) }
    val next by rememberUpdatedState(canNext)
    val prev by rememberUpdatedState(canPrev)
    val st by rememberUpdatedState(style)
    val tap by rememberUpdatedState(onTap)
    val press by rememberUpdatedState(onPress)
    val pressMove by rememberUpdatedState(onPressMove)
    val pressEnd by rememberUpdatedState(onPressEnd)

    Canvas(modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            state.finishNow()
            val w = size.width.toFloat(); val h = size.height.toFloat()
            state.width = w; state.height = h
            val mouse = down.type == PointerType.Mouse
            // with a mouse, a press on the words selects at once; near the page's edges it turns the page
            val onWords = mouse && down.position.x > w * 0.12f && down.position.x < w * 0.88f
            val slop = viewConfiguration.touchSlop
            // a tap, a drag, or (held without moving) a press
            val first: String = if (onWords) "press" else withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var r: String? = null
                while (r == null) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    r = when {
                        c == null || !c.pressed -> "up"
                        (c.position - down.position).getDistance() > slop -> "drag"
                        else -> null
                    }
                }
                r
            } ?: "press"
            when (first) {
                "up" -> tap(down.position)
                "press" -> {
                    press(down.position)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        pressMove(c.position); c.consume()
                    }
                    pressEnd()
                }
                "drag" -> {
                    // which way: the first movement says
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    val firstEv = currentEvent.changes.firstOrNull { it.id == down.id }
                    val dx0 = (firstEv?.position?.x ?: down.position.x) - down.position.x
                    val d = if (dx0 < 0) Dir.NEXT else Dir.PREV
                    val allowed = (d == Dir.NEXT && next) || (d == Dir.PREV && prev)
                    if (allowed) {
                        val o = cornerFor(down.position.y, w, h)
                        state.corner = o
                        val start = if (d == Dir.NEXT) o else state.turnedTip(o)
                        state.dir = d; state.tip = start; state.committing = false
                    }
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPosition(c.uptimeMillis, c.position)
                        if (!c.pressed) break
                        c.consume()
                        if (!allowed) continue
                        val delta = c.position - down.position
                        val o = state.corner
                        // forward, the corner is under the finger; back, the fold is (the page comes from behind the spine)
                        val raw = if (d == Dir.NEXT) o + delta else state.turnedTip(o) + delta * 2f
                        state.tip = state.constrain(raw)
                    }
                    if (allowed) {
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
        when (style) {
            TurnStyle.CURL -> drawCurl(front, under, state.corner, state.tip, look, drawPage)
            TurnStyle.SLIDE -> {
                val t = state.progress
                drawPage(under)
                translate(left = -t * size.width) {
                    drawPage(front)
                    // the sliding page's edge casts a little shadow on the one beneath
                    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.28f * (1 - t)), Color.Transparent),
                        startX = size.width, endX = size.width + 18f * density), topLeft = Offset(size.width, 0f),
                        size = androidx.compose.ui.geometry.Size(18f * density, size.height))
                }
            }
            else -> drawPage(if (state.progress > 0.5f) under else front)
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
