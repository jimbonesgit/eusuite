package com.eumeter.look

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/*
 * HOW THE FAMILY MOVES (Jim, 2026-12-17: "jank in no animations on swipes and just jerky transitions").
 * Two parts, for every app: pages that come and go ([EuPageMotion]), and things side by side that follow the
 * finger ([EuEndlessPager]).
 */

/** Into a page from the right, back out to the left: short, and the page never jumps. Without [motion] it simply changes. */
fun euPageTransition(into: Boolean, motion: Boolean = true): ContentTransform =
    if (!motion) fadeIn(tween(0)) togetherWith fadeOut(tween(0)) else
        (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { w -> if (into) w / 8 else -w / 8 }) togetherWith
            (fadeOut(tween(120)) + slideOutHorizontally(tween(220)) { w -> if (into) -w / 8 else w / 8 })

/**
 * A stack of pages: [page] is the one on top, [depth] how many lie under it. Going deeper comes in from the right,
 * coming back from the left. [content] is given the page to draw, never the caller's own state: for a moment two are drawn,
 * and the one on its way out takes no more presses. Where a page must be gone the moment it is left, [EuPageArrive].
 */
@Composable
fun <T> EuPageMotion(page: T, depth: Int, modifier: Modifier = Modifier, motion: Boolean = true, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = page to depth,
        modifier = modifier.fillMaxSize(),
        transitionSpec = { euPageTransition(targetState.second >= initialState.second, motion) },
        label = "page",
    ) { (p, _) ->
        val leaving = transition.targetState != EnterExitState.Visible
        Box(Modifier.fillMaxSize().then(if (leaving) Modifier.pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
        } else Modifier)) { content(p) }
    }
}

/**
 * The same way of moving with one page drawn, never two: the page left is gone at once and the new one comes in.
 * For pages that hold something while they stand (an editor's words, a secret) and must let go of it as they are left.
 */
@Composable
fun EuPageArrive(page: Any?, depth: Int, modifier: Modifier = Modifier, motion: Boolean = true, content: @Composable () -> Unit) {
    val before = remember { intArrayOf(-1) }
    val (come, side) = remember(page) {
        val first = before[0] < 0
        val into = depth >= before[0]
        before[0] = depth
        Animatable(if (first || !motion) 1f else 0f) to (if (into) 1f else -1f)
    }
    LaunchedEffect(come) { come.animateTo(1f, tween(200)) }
    Box(modifier.fillMaxSize().graphicsLayer { alpha = come.value; translationX = (1f - come.value) * side * size.width / 10f }) { content() }
}

private const val MIDDLE = 1_000_000

/**
 * Things side by side with no first and no last (months, days), one to a page: the page follows the finger and settles
 * on one. [index] numbers them in a row without gaps, [at] is its inverse. A change of [value] from outside (an arrow,
 * "Today") glides to a neighbour and goes straight to anything further. A mouse drags too.
 */
@Composable
fun <T> EuEndlessPager(value: T, index: (T) -> Int, at: (Int) -> T, onValue: (T) -> Unit, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val pager = rememberPagerState(initialPage = MIDDLE + index(value)) { 2 * MIDDLE }
    val now by rememberUpdatedState(value)
    val tell by rememberUpdatedState(onValue)
    var going by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(value) {
        val to = MIDDLE + index(value)
        if (pager.currentPage == to && !pager.isScrollInProgress) return@LaunchedEffect
        going = to
        try { if (abs(pager.currentPage - to) <= 1) pager.animateScrollToPage(to) else pager.scrollToPage(to) } finally { if (going == to) going = null }
    }
    LaunchedEffect(pager) {
        // only a page the person's own hand settled on is told: never one passed on the way somewhere
        snapshotFlow { if (going != null || pager.isScrollInProgress) null else pager.settledPage }
            .collect { p -> if (p != null && p != MIDDLE + index(now)) tell(at(p - MIDDLE)) }
    }
    HorizontalPager(
        state = pager,
        modifier = modifier.pointerInput(Unit) {
            // a touch is the pager's own; what it leaves is a mouse's drag
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = { if (abs(drag) > 48.dp.toPx()) tell(at(index(now) + if (drag > 0) -1 else 1)) },
            ) { change, amount -> change.consume(); drag += amount }
        },
        key = { it },
    ) { p -> content(at(p - MIDDLE)) }
}
