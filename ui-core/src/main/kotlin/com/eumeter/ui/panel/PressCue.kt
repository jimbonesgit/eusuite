package com.eumeter.ui.panel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State

/** The press cue's resting strength, shared by every panel that shows one. */
const val PRESS_CUE_ALPHA = 0.12f

/**
 * The press cue's overlay alpha (Mouse dialect — see BooleanPanelContent).
 *
 * ON is a snap: the DOWN must be acknowledged before the tap disambiguation
 * window settles, or a click is met with a still panel. OFF is a fade timed
 * to outlast the panel's own 300ms colour tween: the cue used to vanish the
 * instant the terminal event fired, dropping the panel back to its resting
 * colour for the beat before the real change lit up — a grey→unlit→lit
 * flash. Dissolving through the change instead means there is no reset in
 * the middle: the grey hands over directly to whatever comes next.
 */
@Composable
fun pressCueAlpha(pressed: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (pressed) PRESS_CUE_ALPHA else 0f,
    animationSpec = if (pressed) snap() else tween(durationMillis = 400),
    label = "press_cue",
)
