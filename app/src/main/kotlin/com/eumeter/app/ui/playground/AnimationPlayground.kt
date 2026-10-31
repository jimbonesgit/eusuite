package com.eumeter.app.ui.playground

import android.app.ActivityOptions
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.ui.grid.GridEdit
import com.eumeter.ui.grid.PanelGridItem
import com.eumeter.ui.grid.PanelGridLayout
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.theme.AmberGlow
import com.eumeter.ui.theme.BoolFalseDefault
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * THE ANIMATION PLAYGROUND (Jim, 2026-10-30): every candidate animation
 * for every kind of place a tap can take you — "the full grid of
 * combinations" — on pretend panels held in memory. Nothing here touches
 * the record or the real home; it exists to compare.
 *
 * Each destination behaves as the real one does:
 *  - APP     opens another app (a stand-in page here).
 *  - DRAWER  opens its card OVER home, on a scrim (CompoundFolderAccessOverlay).
 *  - CABINET a door: home's surface becomes the cabinet's own surface.
 *  - ROOM    a door: home becomes the room's homescreen, in its colours.
 *
 * Every candidate stays light — a couple of animated floats, ≤ ~320 ms;
 * Android's own grow-from-icon is the yardstick.
 */
class AnimationPlaygroundActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { EumeterTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Playground() } } }
    }
}

/** The stand-in "app" Android's own transitions open: one page, a way back. */
class AnimationPlaygroundAppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra(EXTRA_NAME) ?: "App"
        setContent { EumeterTheme { AppPage(name, onBack = { finish() }) } }
    }

    companion object { const val EXTRA_NAME = "name" }
}

private enum class Dest(val title: String, val blurb: String, val door: Color) {
    APP("App", "Opens another app", BoolFalseDefault),
    DRAWER("Drawer", "Opens its card over home", Color(0xFF4A3B26)),
    CABINET("Cabinet", "A door: home becomes the cabinet's surface", Color(0xFF5A4630)),
    ROOM("Room", "A door: home becomes the room", Color(0xFF2E5A8C)),
}

private enum class Anim(val title: String) {
    CURRENT("Current"),
    INSTANT("Instant"),
    FADE("Fade"),
    GROW("Grow from panel"),
    REVEAL("Clip reveal"),
    SLIDE("Slide up"),
    SWING("Door swing"),
    ZOOM("Zoom into panel"),
    // A FILING CABINET opening (Jim, 2026-10-30: "like door swing but
    // conveys a filing cabinet opening"): the panel is a drawer front that
    // pulls out toward you; its dark inside, folder tabs showing, opens
    // behind it, and the place rises out of the drawer.
    PULL("Cabinet drawer pull"),
}

private data class Tile(val dest: Dest, val anim: Anim, val cs: Int, val rs: Int)

private val SIZES = listOf(2 to 2, 4 to 2, 2 to 1, 1 to 1, 4 to 4, 8 to 3)

/** What "Current" is today, per destination. */
private fun Anim.resolved(dest: Dest): Anim = if (this != Anim.CURRENT) this else when (dest) {
    Dest.APP -> Anim.CURRENT          // Android's default (a real launch)
    Dest.DRAWER -> Anim.INSTANT       // the overlay appears on an `if`
    Dest.CABINET, Dest.ROOM -> Anim.FADE   // the 150 ms surface crossfade
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Playground() {
    val tiles = remember {
        mutableStateListOf(*Dest.entries.flatMap { d -> Anim.entries.map { Tile(d, it, 2, 2) } }.toTypedArray())
    }
    val bounds = remember { mutableStateMapOf<Pair<Dest, Anim>, Rect>() }
    var slow by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Pair<Dest, Anim>?>(null) }
    val ctx = LocalContext.current
    val view = LocalView.current

    /** APP + an animation Android runs itself: a real launch. */
    fun launchesForReal(d: Dest, a: Anim) = d == Dest.APP && a in setOf(Anim.CURRENT, Anim.INSTANT, Anim.FADE, Anim.GROW, Anim.REVEAL)

    fun launch(a: Anim) {
        val r = bounds[Dest.APP to a] ?: Rect.Zero
        val intent = Intent(ctx, AnimationPlaygroundAppActivity::class.java)
            .putExtra(AnimationPlaygroundAppActivity.EXTRA_NAME, a.title)
        val opts = when (a) {
            Anim.GROW -> ActivityOptions.makeScaleUpAnimation(view, r.left.roundToInt(), r.top.roundToInt(), r.width.roundToInt(), r.height.roundToInt())
            Anim.REVEAL -> ActivityOptions.makeClipRevealAnimation(view, r.left.roundToInt(), r.top.roundToInt(), r.width.roundToInt(), r.height.roundToInt())
            Anim.FADE -> ActivityOptions.makeCustomAnimation(ctx, android.R.anim.fade_in, android.R.anim.fade_out)
            Anim.INSTANT -> ActivityOptions.makeCustomAnimation(ctx, 0, 0)
            else -> null
        }
        ctx.startActivity(intent, opts?.toBundle())
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Text("Animation playground", style = MaterialTheme.typography.headlineSmall, color = AmberGlow, modifier = Modifier.padding(top = 16.dp))
            Text(
                "Pretend panels — nothing here touches your record. Each row is a kind of place; each panel there opens it with one animation. Hold a panel to change its size.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Slow motion (×4)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = slow, onCheckedChange = { slow = it })
            }
            Text(
                "App: Current, Instant, Fade, Grow and Clip reveal are Android's own (slow motion doesn't reach them); Slide, Door swing and Zoom are drawn by eumeter before the app shows.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Dest.entries.forEach { dest ->
                Text(dest.title, style = MaterialTheme.typography.titleMedium, color = AmberGlow, modifier = Modifier.padding(top = 18.dp))
                Text(dest.blurb, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                val row = tiles.withIndex().filter { it.value.dest == dest }
                val boxes = remember(row.map { it.value }) {
                    val occupied = mutableSetOf<Pair<Int, Int>>()
                    row.map { (i, t) ->
                        val (c, r) = GridEdit.firstFreeCell(t.cs, t.rs, occupied)
                        for (dc in 0 until t.cs) for (dr in 0 until t.rs) occupied += (c + dc) to (r + dr)
                        PanelBox(i.toLong(), c, r, t.cs, t.rs)
                    }
                }
                PanelGridLayout(
                    items = boxes.zip(row).map { (box, indexed) ->
                        val (i, tile) = indexed
                        PanelGridItem(box) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = dest.door,
                                modifier = Modifier
                                    .onGloballyPositioned { bounds[dest to tile.anim] = it.boundsInRoot() }
                                    .combinedClickable(
                                        onClick = {
                                            if (launchesForReal(dest, tile.anim)) launch(tile.anim)
                                            else open = dest to tile.anim
                                        },
                                        onLongClick = {
                                            val next = SIZES[(SIZES.indexOf(tile.cs to tile.rs) + 1) % SIZES.size]
                                            tiles[i] = tile.copy(cs = next.first, rs = next.second)
                                        },
                                    ),
                            ) {
                                Box(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        tile.anim.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFE4DACD),
                                        textAlign = TextAlign.Center,
                                        maxLines = if (tile.rs == 1) 1 else 3,
                                    )
                                }
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(80.dp))
        }
        open?.let { (dest, anim) ->
            androidx.compose.runtime.key(dest, anim) {
                Stage(dest, anim.resolved(dest), bounds[dest to anim] ?: Rect.Zero, slow) { open = null }
            }
        }
    }
}

/**
 * One destination arriving with one animation, from the panel at [from];
 * leaving plays it backwards. [p] runs 0 → 1.
 */
@Composable
private fun Stage(dest: Dest, anim: Anim, from: Rect, slow: Boolean, onClosed: () -> Unit) {
    val base = when {
        anim == Anim.FADE && dest != Dest.APP -> 150   // today's surface crossfade
        anim == Anim.SWING || anim == Anim.ZOOM || anim == Anim.PULL -> 340
        else -> 260
    }
    val ms = base * (if (slow) 4 else 1)
    val p = remember { Animatable(if (anim == Anim.INSTANT) 1f else 0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { p.animateTo(1f, tween(ms, easing = if (anim == Anim.FADE) LinearEasing else FastOutSlowInEasing)) }
    fun close() = scope.launch {
        if (anim != Anim.INSTANT) p.animateTo(0f, tween(ms, easing = FastOutSlowInEasing))
        onClosed()
    }
    BackHandler { close() }
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sw = with(density) { maxWidth.toPx() }
        val sh = with(density) { maxHeight.toPx() }
        // Where the destination ends up: a drawer's card over home; every
        // other place takes the whole screen.
        val to = if (dest == Dest.DRAWER) {
            val cw = with(density) { minOf(maxWidth - 48.dp, 340.dp).toPx() }
            val ch = with(density) { 360.dp.toPx() }
            Rect((sw - cw) / 2f, (sh - ch) / 2f, (sw + cw) / 2f, (sh + ch) / 2f)
        } else Rect(0f, 0f, sw, sh)
        val v = p.value
        fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))
        fun ramp(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)

        // A drawer opens over home, dimmed; the others replace what is there.
        if (dest == Dest.DRAWER) Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f * v))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        )

        // ZOOM: the panel swells to fill the screen first.
        if (anim == Anim.ZOOM) PanelBlock(lerpRect(from, Rect(0f, 0f, sw, sh), ramp(v, 0f, 0.6f)), dest.door, cornerDp = lerp(12f, 0f, ramp(v, 0f, 0.6f)))

        // DOOR SWING: behind the door is an OPENING, dark inside the panel's
        // outline — never the same panel again (Jim, 2026-10-30).
        if (anim == Anim.SWING && dest != Dest.DRAWER) PanelBlock(from, Color(0xFF070504), cornerDp = 12f)
        // CABINET PULL: the drawer front slides out and toward you; the
        // inside it leaves behind is dark, folders showing.
        val pullT = ramp(v, 0f, 0.5f)
        val pullDrop = from.height * 0.55f * pullT
        val inside = Rect(from.left + from.width * 0.04f, from.top, from.right - from.width * 0.04f, from.top + pullDrop + from.height * 0.15f)
        if (anim == Anim.PULL) DrawerInside(inside, alpha = 1f - ramp(v, 0.7f, 0.85f))

        // The destination, by animation.
        val growT = when (anim) { Anim.SWING -> ramp(v, 0.3f, 1f); Anim.PULL -> ramp(v, 0.35f, 1f); else -> v }
        val placed = when (anim) {
            Anim.PULL -> lerpRect(inside, to, growT)
            Anim.GROW, Anim.SWING -> if (dest == Dest.DRAWER && anim == Anim.SWING) to else lerpRect(from, to, growT)
            Anim.SLIDE -> to.translate(0f, (1f - v) * (sh - to.top))
            else -> to
        }
        val alpha = when (anim) {
            Anim.FADE -> v
            Anim.SLIDE -> ramp(v, 0f, 0.5f)
            Anim.ZOOM -> ramp(v, 0.6f, 1f)
            Anim.SWING -> if (dest == Dest.DRAWER) ramp(v, 0f, 0.3f) else ramp(v, 0.3f, 0.5f)
            Anim.PULL -> ramp(v, 0.35f, 0.5f)
            else -> 1f
        }
        val contentAlpha = if (anim == Anim.GROW || anim == Anim.PULL || (anim == Anim.SWING && dest != Dest.DRAWER)) ramp(growT, 0.35f, 1f) else 1f
        // Laid out once at its final size; GROW/SWING scale that onto the
        // current rect (no relayout per frame), REVEAL clips it.
        Box(
            Modifier
                .offset { IntOffset(to.left.roundToInt(), to.top.roundToInt()) }
                .size(with(density) { to.width.toDp() }, with(density) { to.height.toDp() })
                .graphicsLayer {
                    this.alpha = alpha
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = placed.width / to.width
                    scaleY = placed.height / to.height
                    translationX = placed.left - to.left
                    translationY = placed.top - to.top
                    if (anim == Anim.SWING && dest == Dest.DRAWER) {
                        // The card swings in on its hinge.
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        rotationY = (1f - v) * -90f
                        cameraDistance = 12f * density.density
                    }
                }
                .then(
                    if (anim == Anim.REVEAL) Modifier.drawWithContent {
                        val r = lerpRect(from, to, v)
                        clipRect(r.left - to.left, r.top - to.top, r.right - to.left, r.bottom - to.top) { this@drawWithContent.drawContent() }
                    } else Modifier,
                ),
        ) {
            Destination(dest, contentAlpha, onClose = { close() })
        }

        // DOOR SWING (app, cabinet, room): the panel IS the door — it swings
        // open on its left hinge and you go through into what is behind it.
        if (anim == Anim.SWING && dest != Dest.DRAWER) {
            val t = ramp(v, 0f, 0.55f)
            Box(
                Modifier
                    .offset { IntOffset(from.left.roundToInt(), from.top.roundToInt()) }
                    .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        rotationY = -100f * t
                        cameraDistance = 10f * density.density
                        this.alpha = 1f - ramp(v, 0.45f, 0.6f)
                    }
                    .clip(MaterialTheme.shapes.medium)
                    .background(dest.door),
            )
        }
        // CABINET PULL: the drawer front itself, on top — sliding down and
        // swelling a little as it comes toward you, a handle on its face.
        if (anim == Anim.PULL) {
            val scale = 1f + 0.08f * pullT
            Box(
                Modifier
                    .offset { IntOffset(from.left.roundToInt(), (from.top + pullDrop).roundToInt()) }
                    .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        shadowElevation = 12f * density.density * pullT
                        shape = RoundedCornerShape(12.dp); clip = true
                        this.alpha = 1f - ramp(v, 0.45f, 0.62f)
                    }
                    .background(dest.door),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(width = 28.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFD9C9A8).copy(alpha = 0.8f)))
            }
        }
    }
}

/** A filing drawer's inside: dark, with the tops of folders standing in it. */
@Composable
private fun DrawerInside(r: Rect, alpha: Float) {
    val density = LocalDensity.current
    androidx.compose.foundation.Canvas(
        Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
            .graphicsLayer { this.alpha = alpha },
    ) {
        drawRect(Color(0xFF070504))
        // Folder tops, staggered tabs, receding into the dark.
        val rows = 4
        for (i in 0 until rows) {
            val y = size.height * (0.18f + i * 0.2f)
            if (y > size.height - 4f) break
            val shade = Color(0xFFD9C9A8).copy(alpha = 0.55f - i * 0.1f)
            drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.08f, y), size = androidx.compose.ui.geometry.Size(size.width * 0.84f, 2.5f * density.density))
            val tabX = size.width * (0.12f + (i % 3) * 0.26f)
            drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(tabX, y - 5f * density.density), size = androidx.compose.ui.geometry.Size(size.width * 0.18f, 5f * density.density))
        }
    }
}

@Composable
private fun PanelBlock(r: Rect, color: Color, cornerDp: Float) {
    val density = LocalDensity.current
    Box(
        Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
            .clip(RoundedCornerShape(cornerDp.dp))
            .background(color),
    )
}

/** What each kind of place looks like once you are there. */
@Composable
private fun Destination(dest: Dest, contentAlpha: Float, onClose: () -> Unit) {
    when (dest) {
        Dest.APP -> AppPage("drawn by eumeter", onBack = onClose, contentAlpha = contentAlpha)
        Dest.DRAWER -> Box(
            Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp).graphicsLayer { alpha = contentAlpha }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Drawer", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                Spacer(Modifier.height(8.dp))
                repeat(3) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(2) { Box(Modifier.weight(1f).height(80.dp).clip(MaterialTheme.shapes.medium).background(BoolFalseDefault)) }
                    }
                }
            }
        }
        Dest.CABINET -> SurfacePage("Cabinet · Projects", banner = null, tiles = Color(0xFF5A4630), onBack = onClose, contentAlpha = contentAlpha)
        Dest.ROOM -> SurfacePage("Room · Lab", banner = Color(0xFF2E5A8C), tiles = Color(0xFF2B3E55), onBack = onClose, contentAlpha = contentAlpha)
    }
}

/** A home-like surface: a cabinet's own, or a room's homescreen in its colours. */
@Composable
private fun SurfacePage(title: String, banner: Color?, tiles: Color, onBack: () -> Unit, contentAlpha: Float) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha }) {
            Row(
                Modifier.fillMaxWidth().background(banner ?: Color.Transparent).statusBarsPadding().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color(0xFFE4DACD)) }
                Text(title, style = MaterialTheme.typography.titleLarge, color = Color(0xFFE4DACD))
            }
            val layout = listOf(PanelBox(1, 0, 0, 4, 2), PanelBox(2, 4, 0, 4, 2), PanelBox(3, 0, 2, 2, 2), PanelBox(4, 2, 2, 2, 2), PanelBox(5, 4, 2, 4, 4), PanelBox(6, 0, 4, 4, 2))
            Box(Modifier.padding(16.dp)) {
                PanelGridLayout(items = layout.map { b ->
                    PanelGridItem(b) { Box(Modifier.clip(MaterialTheme.shapes.medium).background(tiles)) }
                })
            }
        }
    }
}

@Composable
private fun AppPage(name: String, onBack: () -> Unit, contentAlpha: Float = 1f) {
    Box(Modifier.fillMaxSize().background(Color(0xFF1E1A16))) {
        Column(
            Modifier.fillMaxSize().padding(24.dp).graphicsLayer { alpha = contentAlpha },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("An app", style = MaterialTheme.typography.headlineSmall, color = AmberGlow)
            Text(name, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB8AC9C), textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onBack) { Text("Back home") }
        }
    }
}
