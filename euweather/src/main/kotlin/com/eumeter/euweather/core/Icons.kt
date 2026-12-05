package com.eumeter.euweather.core

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * euweather's few ICONS. Where the family has an icon for the meaning
 * (docs/FAMILY_UI.md §4) it is THAT icon — Material's Outlined shape, the
 * same one eumeter and the other apps show: update, settings, back, a fold's
 * arrow, info, play / pause, "where the phone is" (the family's My location),
 * time ("back to now" — the family's Schedule), the map. Material's core set
 * (which material3 brings by itself) has most; the four it lacks are drawn
 * here from the same outline paths, so no icon library is added to the app.
 * Weather's own marks (the sky, the wind's arrow, sunrise) are in Glyph.kt.
 */
enum class Glyph { REFRESH, MAP, GEAR, HERE, NOW, PLAY, PAUSE, DOWN, UP, INFO, BACK, LEFT, RIGHT, ADD, MORE, CHART, SEARCH, BAR_SEARCH }

private fun outline(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

private val MyLocation: ImageVector by lazy {
    outline("MyLocation", "M12,8c-2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4 -1.79,-4 -4,-4zM20.94,11c-0.46,-4.17 -3.77,-7.48 -7.94,-7.94L13,1h-2v2.06C6.83,3.52 3.52,6.83 3.06,11L1,11v2h2.06c0.46,4.17 3.77,7.48 7.94,7.94L11,23h2v-2.06c4.17,-0.46 7.48,-3.77 7.94,-7.94L23,13v-2h-2.06zM12,19c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z")
}
private val Schedule: ImageVector by lazy {
    outline("Schedule", "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7H11v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z")
}
private val MapOutline: ImageVector by lazy {
    outline("Map", "M20.5,3l-0.16,0.03L15,5.1 9,3 3.36,4.9c-0.21,0.07 -0.36,0.25 -0.36,0.48V20.5c0,0.28 0.22,0.5 0.5,0.5l0.16,-0.03L9,18.9l6,2.1 5.64,-1.9c0.21,-0.07 0.36,-0.25 0.36,-0.48V3.5c0,-0.28 -0.22,-0.5 -0.5,-0.5zM10,5.47l4,1.4v11.66l-4,-1.4V5.47zM5,6.46l3,-1.01v11.7l-3,1.16V6.46zM19,17.54l-3,1.01V6.86l3,-1.16v11.84z")
}
private val Pause: ImageVector by lazy { outline("Pause", "M6,19h4V5H6v14zM14,5v14h4V5h-4z") }

/** Material's "Show chart" (Explore: the past, asked any way). */
private val ShowChart: ImageVector by lazy { outline("ShowChart", "M3.5,18.49l6,-6.01 4,4L22,6.92l-1.41,-1.41 -7.09,7.97 -4,-4L2,16.99z") }

/** The family's icon for [glyph]. */
fun glyphVector(glyph: Glyph): ImageVector = when (glyph) {
    Glyph.REFRESH -> Icons.Outlined.Refresh
    Glyph.GEAR -> Icons.Outlined.Settings
    Glyph.BACK -> Icons.AutoMirrored.Outlined.ArrowBack
    Glyph.DOWN -> Icons.Outlined.KeyboardArrowDown
    Glyph.UP -> Icons.Outlined.KeyboardArrowUp
    Glyph.LEFT -> Icons.AutoMirrored.Outlined.KeyboardArrowLeft
    Glyph.RIGHT -> Icons.AutoMirrored.Outlined.KeyboardArrowRight
    Glyph.INFO -> Icons.Outlined.Info
    Glyph.PLAY -> Icons.Filled.PlayArrow
    Glyph.PAUSE -> Pause
    Glyph.HERE -> MyLocation
    Glyph.NOW -> Schedule
    Glyph.MAP -> MapOutline
    Glyph.ADD -> Icons.Outlined.Add
    Glyph.MORE -> Icons.Outlined.MoreVert
    Glyph.CHART -> ShowChart
    Glyph.SEARCH -> Icons.Outlined.Search
    // the top bar's quick look-up only (2026-12-03): the family's search mark, as eumeter's bar has it (eu-look EuIcons)
    Glyph.BAR_SEARCH -> com.eumeter.look.EuIcons.Search
}

/** [glyph] in [tint], at whatever size [modifier] gives it; decoration only (the control it sits in says what it does). */
@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier) {
    Icon(glyphVector(glyph), contentDescription = null, modifier = modifier, tint = tint)
}
