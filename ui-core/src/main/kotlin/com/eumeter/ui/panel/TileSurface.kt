package com.eumeter.ui.panel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.TileFill
import com.eumeter.ui.util.contrastingContentColor

/**
 * A tile's fill and the colour of the part it has not reached
 * (docs/TILE_COLOUR_CHANNELS.md). Null for every tile whose person never
 * turned a fill on, which is then drawn by the plain Surface it always was.
 */
data class TileFillLook(val fill: TileFill, val rest: Color)

val LocalTileFill = compositionLocalOf<TileFillLook?> { null }

/**
 * THE BODY OF A METRIC TILE. With no fill it is exactly the Surface every
 * tile content drew before. With a fill, [color] (the tile's own colour,
 * whatever its saturation makes it) is painted hard-edged from one edge to
 * the fill's fraction and the rest of the body takes the plain colour: the
 * tile itself is the bar. Same shape, same padding, the content on top
 * where it always is.
 */
@Composable
fun TileSurface(
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val look = LocalTileFill.current
    if (look == null) {
        Surface(shape = MaterialTheme.shapes.medium, color = color, modifier = modifier, content = content)
        return
    }
    val fraction = animateFloatAsState(look.fill.fraction.coerceIn(0f, 1f), tween(600), label = "tile_fill")
    val from = look.fill.from
    val rest = restColor(color, look.rest)
    val body = remember { TileBody() }.also { it.fraction = fraction; it.from = from; it.rest = rest }
    Surface(
        shape = MaterialTheme.shapes.medium, color = rest,
        modifier = modifier.onGloballyPositioned { body.coords = it },
    ) {
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(color, filledPart(size, fraction.value, from))
        })
        CompositionLocalProvider(LocalTileBody provides body, content = content)
    }
}

/**
 * THE BODY OF A COMPOUND TILE: [TileSurface] with the tile's own look handed
 * in, since a compound has no single metric to carry it. The look stops at
 * this body: what is drawn inside (the tiles it holds) keeps its own. With no
 * look this is the plain Surface the face always was.
 */
@Composable
fun CompoundTileSurface(
    color: Color,
    fill: TileFillLook?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (fill == null) {
        Surface(shape = MaterialTheme.shapes.medium, color = color, modifier = modifier, content = content)
        return
    }
    CompositionLocalProvider(LocalTileFill provides fill) {
        TileSurface(color, modifier) { CompositionLocalProvider(LocalTileFill provides null, content = content) }
    }
}

/**
 * A compound tile's colour: [plain] (what its goal alone gives, as always)
 * unless its person set the colour to follow something else, and then the
 * place between unlit and its own colour that the look says.
 */
fun compoundTileColor(look: com.eumeter.ui.model.TileLook?, plain: Color, unlit: Color, own: Color): Color =
    look?.saturation?.let { lerp(unlit, own, it.coerceIn(0f, 1f)) } ?: plain

/**
 * A compound tile's colour with no look of its own, the rule its face has
 * always had: with partial illumination, unlit until its goal is met, its own
 * colour once something was logged this period, and a 30% step between;
 * without it, its own colour when active and unlit otherwise.
 */
fun compoundPlainColor(partialIllumination: Boolean, satisfied: Boolean, activeThisPeriod: Boolean, unlit: Color, own: Color): Color = when {
    partialIllumination -> when {
        !satisfied       -> unlit
        activeThisPeriod -> own
        else             -> lerp(unlit, own, 0.30f)
    }
    else -> if (activeThisPeriod) own else unlit
}

/** A compound tile's body as it is drawn: its colour, and its bar when its look has one. */
data class CompoundFace(val color: Color, val fill: TileFillLook?)

/**
 * THE FACE OF A COMPOUND TILE, worked out in one place for every surface
 * that draws one (the tile in the app; the Android home-screen widget, which
 * cannot compose this file's Surface and paints the same two colours itself).
 * [displayConfig] is the tile's own (its colour, partial illumination).
 */
fun compoundFace(
    look: com.eumeter.ui.model.TileLook?,
    displayConfig: String,
    satisfied: Boolean,
    activeThisPeriod: Boolean,
    unlit: Color = com.eumeter.ui.theme.TileGround.unlit,
): CompoundFace {
    val cfg = try { org.json.JSONObject(displayConfig) } catch (_: Exception) { org.json.JSONObject() }
    val own = com.eumeter.ui.util.parseColorOrDefault(cfg.optString("colorHex", ""), com.eumeter.ui.theme.AmberGlow)
    val color = compoundTileColor(look, own = own, unlit = unlit,
        plain = compoundPlainColor(cfg.optBoolean("partialIllumination", true), satisfied, activeThisPeriod, unlit, own))
    return CompoundFace(color, look?.fill?.let { TileFillLook(it, unlit) })
}

/** The filled part of a body of [size]: from one edge to [fraction] of the way across. */
private fun filledPart(size: Size, fraction: Float, from: FillFrom): Rect {
    val w = size.width * fraction
    val h = size.height * fraction
    return when (from) {
        FillFrom.LEFT   -> Rect(0f, 0f, w, size.height)
        FillFrom.RIGHT  -> Rect(size.width - w, 0f, size.width, size.height)
        FillFrom.BOTTOM -> Rect(0f, size.height - h, size.width, size.height)
        FillFrom.TOP    -> Rect(0f, 0f, size.width, h)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRect(color: Color, r: Rect) {
    if (r.width > 0f && r.height > 0f) drawRect(color, r.topLeft, r.size)
}

/** Where a filled tile's body is and how far its fill has come, for what is drawn on it. */
class TileBody {
    var coords: LayoutCoordinates? = null
    var fraction: State<Float> = mutableFloatStateOf(0f)
    var from: FillFrom = FillFrom.LEFT
    var rest: Color = Color.Unspecified
}

val LocalTileBody = compositionLocalOf<TileBody?> { null }

/**
 * A PATCH OF THE TILE'S OWN COLOUR behind something drawn on it (a value
 * that must stay readable where it meets the label). On a plain tile that is
 * a background in [color]. On a filled tile the body under the patch is two
 * colours, so the patch repeats the body exactly: the fill's part in [color],
 * the rest in the rest colour, the edge where the tile's own edge is.
 */
@Composable
fun Modifier.tileBacking(color: Color): Modifier {
    val body = LocalTileBody.current ?: return background(color)
    var me by remember { mutableStateOf<LayoutCoordinates?>(null) }
    return onGloballyPositioned { me = it }.drawBehind {
        val tile = body.coords?.takeIf { it.isAttached } ?: return@drawBehind
        val mine = me?.takeIf { it.isAttached } ?: return@drawBehind
        val at = tile.localPositionOf(mine, Offset.Zero)
        val filled = filledPart(Size(tile.size.width.toFloat(), tile.size.height.toFloat()), body.fraction.value, body.from)
            .translate(-at.x, -at.y).intersect(Rect(Offset.Zero, size))
        drawRect(body.rest.copy(alpha = color.alpha))
        drawRect(color, filled)
    }
}

/**
 * The colour of the unfilled part. The content on the tile is drawn once, in
 * the tone that reads on [fill]; so the rest must read with that same tone.
 * It is the plain colour when that already holds (the family's amber over
 * warm grey does), and otherwise the plain colour pulled back toward the
 * fill only as far as needed.
 */
fun restColor(fill: Color, plain: Color): Color {
    val tone = contrastingContentColor(fill)
    if (contrastingContentColor(plain) == tone) return plain
    var lo = 0f   // known to read (the fill itself)
    var hi = 1f   // known not to (the plain colour)
    repeat(12) {
        val mid = (lo + hi) / 2f
        if (contrastingContentColor(lerp(fill, plain, mid)) == tone) lo = mid else hi = mid
    }
    return lerp(fill, plain, lo)
}
