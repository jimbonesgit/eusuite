package com.eumeter.app.ui.screens.home

import androidx.compose.runtime.mutableFloatStateOf

/**
 * WHERE HOME'S HEADER ENDS — the greeting bar ("Good morning", the date, the
 * buttons). Capture sheets opened on home (the quick note, the annotator)
 * rise only as far as this edge and never over the header (Jim,
 * 2026-11-13: "shouldn't stop at the clock but at the bar at the top, like
 * the good morning welcome bar — that's how it was intended").
 * Window px; 0 while no header is on screen.
 */
object HomeHeaderEdge {
    val bottomPx = mutableFloatStateOf(0f)
}
