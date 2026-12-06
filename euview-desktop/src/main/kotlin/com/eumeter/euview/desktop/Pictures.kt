package com.eumeter.euview.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTooltipBox
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.LocalFilePlatform
import com.eumeter.ui.files.ZoomMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

/**
 * WHICH OF EUVIEW'S OWN BODIES SHOWS WHAT on the desktop, handed to the
 * shared frame as FilePlatform.bodyFor (the phone's Viewers.kt): a picture
 * view made for a mouse, PDF pages drawn by the system's poppler tools
 * (PdfScreen.kt), and the plain sentence for the kinds no engine here draws. Everything else stays on the shared viewers — and a picture
 * inside an archive zooms the same way.
 */
fun deskBodyFor(win: Win, source: FileSource, kind: FileKind): (@Composable (Modifier) -> Unit)? = when {
    // SVG keeps the shared viewer: it shows the drawing (DeskImages draws it) or edits its source
    DeskImages.isSvg(source) -> null
    kind == FileKind.IMAGE -> { m -> DeskPicture(win, source, m) }
    kind == FileKind.PDF -> { m -> DeskPdf(win, source, m) }
    kind == FileKind.AUDIO || kind == FileKind.VIDEO -> { m -> Unsupported(win, source, "euview on this computer doesn't play sound or video yet.", m) }
    else -> null
}

/**
 * A KIND EUVIEW CAN'T SHOW HERE: a plain sentence, and the ways on — the
 * system's choice of app ("Open with…": whatever the person has, family
 * apps listed among the rest and never put first), and its folder.
 *
 * What it would take (not built: a new engine to bundle, a decision for
 * Jim):
 *  - sound and video: a player behind FilePlatform.media — libVLC/GStreamer
 *    bindings (native), or JavaFX media.
 */
@Composable
private fun Unsupported(win: Win, source: FileSource, sentence: String, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        SelectionContainer {
            Text(
                if (source is PathSource) "$sentence Open with… hands this one to the app you choose." else "$sentence It lies inside another file: its ⋮ › Save a copy… puts it in a folder, to open from there.",
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp),
            )
        }
        if (source is PathSource) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { win.askOpenWith(source) }) { EuLabel("Open with…") }
            TextButton(onClick = { win.showInFolder(source) }) { EuLabel("Show in folder") }
        }
    }
}

/**
 * How closely the open picture is looked at — held by the window so its
 * keys (Ctrl + / − / 0 / 1) and the bar's buttons move the same thing the
 * wheel does. [scale] counts from "fitted to the window" (1); the picture's
 * own pixels are [natural] (100%).
 */
@Stable
class PictureCtl {
    var scale by mutableFloatStateOf(1f)
        private set
    var ox by mutableFloatStateOf(0f)
        private set
    var oy by mutableFloatStateOf(0f)
        private set
    /** The scale at which one pixel of the picture is one pixel of the screen. */
    var natural by mutableFloatStateOf(1f)
        private set
    private var fw = 0f; private var fh = 0f; private var vw = 0f; private var vh = 0f

    /** A small picture is never blown up unasked, and never shrunk below what fits. */
    private val least: Float get() = minOf(1f, natural)
    private val most: Float get() = maxOf(ZoomMath.MAX, natural * 8f)

    /** What the layout knows: the fitted size, the room, and how wide the picture really is. Keeps what is on screen inside its edges. */
    fun measured(fitW: Float, fitH: Float, viewW: Float, viewH: Float, fullWidth: Int) {
        fw = fitW; fh = fitH; vw = viewW; vh = viewH
        natural = if (fitW > 0f) fullWidth / fitW else 1f
        settle(scale, ox, oy)
    }

    /** A picture just opened: fitted, or at its own size when it is smaller than the window. */
    fun reset() { gliding = false; settle(least, 0f, 0f) }

    private fun settle(s: Float, x: Float, y: Float) {
        scale = s.coerceIn(least, most)
        ox = ZoomMath.clamp(x, fw, scale, vw)
        oy = ZoomMath.clamp(y, fh, scale, vh)
    }

    /** Zooms by [factor] about a point ([fx], [fy] from the view's centre): what is under the pointer stays under it. */
    fun zoomBy(factor: Float, fx: Float = 0f, fy: Float = 0f) {
        val s = (scale * factor).coerceIn(least, most)
        val z = s / scale
        settle(s, ZoomMath.zoomAbout(ox, fx, z), ZoomMath.zoomAbout(oy, fy, z))
    }

    fun pan(dx: Float, dy: Float) = settle(scale, ox + dx, oy + dy)
    fun fit() { gliding = false; settle(1f, 0f, 0f) }
    fun actual(fx: Float = 0f, fy: Float = 0f) { gliding = false; zoomBy(natural / scale, fx, fy) }

    // ── gliding (Jim, 2026-11-23: zoom is continuous, not steps) ──────────
    // A notch of the wheel or a press of Ctrl + used to jump the picture a whole step. Now each only moves
    // where the zoom is HEADING ([zoomToward]); the picture glides there over a few frames ([glide]), through
    // every size between, about the pointer. A touchpad's two fingers send many small pushes: any size at all.
    /** True while the picture is on its way to a size: the view runs [glide] each frame. */
    var gliding by mutableStateOf(false)
        private set
    private var goal = 1f; private var gx = 0f; private var gy = 0f
    /** Where the glide set out from: each frame is reckoned from here, so the point under the pointer holds though the edges clamp on the way. */
    private var s0 = 1f; private var x0 = 0f; private var y0 = 0f

    /** Heads for [factor] times the size it is (or is already heading for), about a point from the view's centre. */
    fun zoomToward(factor: Float, fx: Float = 0f, fy: Float = 0f) {
        if (!factor.isFinite() || factor <= 0f) return
        goal = ((if (gliding) goal else scale) * factor).coerceIn(least, most)
        gx = fx; gy = fy
        s0 = scale; x0 = ox; y0 = oy
        gliding = goal != scale
    }

    /** One frame, [ms] after the last: most of the way that is left each [GLIDE_MS]; arrives exactly. Returns [gliding]. */
    fun glide(ms: Float): Boolean {
        if (!gliding) return false
        val left = goal / scale
        val next = if (Math.abs(Math.log(left.toDouble())) < 0.004) goal
            else scale * left.pow(1f - Math.exp(-(ms.coerceIn(1f, 64f) / GLIDE_MS).toDouble()).toFloat())
        settle(next, ZoomMath.zoomAbout(x0, gx, next / s0), ZoomMath.zoomAbout(y0, gy, next / s0))
        if (next == goal || scale == least && goal <= least || scale == most && goal >= most) gliding = false
        return gliding
    }
    // ── a moving picture (animated GIF / WebP; Animation.kt) ────────────────
    /** The picture on show moves. */
    var animated by mutableStateOf(false)
        internal set
    /** It plays unless paused (the bar's Pause, or P); every picture opens playing. */
    var playing by mutableStateOf(true)
    /** The frame on show (0 for a still picture). */
    var frame by androidx.compose.runtime.mutableIntStateOf(0)
        internal set
    fun togglePlaying() { if (animated) playing = !playing }

    /** "100%", "37%": the picture's own pixels against the screen's. */
    val percent: Int get() = if (natural > 0f) Math.round(scale / natural * 100f) else 100
    val atFit: Boolean get() = scale == 1f
    val atActual: Boolean get() = Math.abs(scale - natural) < 0.001f
}

/**
 * A PICTURE, FOR A MOUSE (the phone's is Telephoto, for fingers): the wheel
 * zooms about the pointer, a drag moves it, a double click goes between
 * fitted and its own pixels; under it one line of worded buttons — the
 * folder's previous and next picture, Pause / Play for a moving one, Fit,
 * 100%, Full screen — each with its key in a tooltip. An animated GIF or
 * WebP plays (Animation.kt). In full screen the picture is alone.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DeskPicture(win: Win, source: FileSource, modifier: Modifier = Modifier) {
    // (a picture inside an archive is not the window's own file: no folder to walk, nothing rewritten)
    val own = source is PathSource && win.source === source
    val version = if (own) win.pictureVersion else 0
    // a moving picture (animated GIF / WebP) comes with its frames; a still one, and one too large to play, without
    var anim by remember(source, version) { mutableStateOf<DeskAnimation?>(null) }
    val decoded by produceState<Result<DeskImages.Decoded?>?>(null, source, version) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = source.read(MAX_PICTURE_BYTES)
                DeskImages.decodeFull(bytes).also { d -> if (d != null && d.bitmap.width == d.fullWidth) anim = DeskAnimation.of(bytes) }
            }
        }
    }
    val ctl = win.picture
    val moving = anim
    // THE FRAME ON SHOW. It plays by default; Pause (the bar, or P) holds it where it is. While this tab is not the
    // one shown, or the window is minimised, nothing runs at all: no timer, no decoding, and it goes on from where it was.
    var frame by remember(moving) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var played by remember(moving) { androidx.compose.runtime.mutableLongStateOf(0L) }
    val onShow = pictureOnShow(win)
    LaunchedEffect(moving) { ctl.animated = moving != null; ctl.playing = true; ctl.frame = 0 }
    androidx.compose.runtime.DisposableEffect(moving) { onDispose { moving?.close() } }
    LaunchedEffect(moving, ctl.playing, onShow) {
        if (moving == null || !ctl.playing || !onShow) return@LaunchedEffect
        val from = played; val t0 = System.nanoTime()
        fun now() = from + (System.nanoTime() - t0) / 1_000_000L
        while (true) {
            val at = now()
            played = at
            val i = moving.clock.frameAt(at)
            withContext(Dispatchers.Default) { moving.frame(i) }?.let { frame = it; ctl.frame = i }
            // asleep until the next frame is due (a frame late is skipped, never queued); at rest once it has played its count
            val next = moving.clock.nextChange(at) ?: break
            kotlinx.coroutines.delay((next - now()).coerceAtLeast(1L))
        }
    }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val r = decoded
            val pic = r?.getOrNull()
            when {
                r == null -> CircularProgressIndicator()
                // a damaged or empty picture, a kind neither Skia nor Java decodes, a file that can't be read: said, with the way on
                pic == null -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SelectionContainer {
                        Text(
                            when {
                                source.size == 0L -> "This file is empty (0 bytes): there is no picture in it."
                                r.isFailure -> "Couldn't read ${source.name}: ${r.exceptionOrNull()?.message ?: "it is no longer readable"}."
                                else -> "This picture can't be shown: it may be damaged, or of a kind euview can't decode on this computer (HEIC and AVIF among them)."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp),
                        )
                    }
                    val open = LocalFilePlatform.current.openWith
                    if (open != null && source is PathSource) FilledTonalButton(onClick = { open(source) }) { EuLabel("Open with…") }
                }
                else -> BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = source.name }, contentAlignment = Alignment.Center) {
                    val bmp = frame ?: pic.bitmap
                    val vw = constraints.maxWidth.toFloat()
                    val vh = constraints.maxHeight.toFloat()
                    val (fw, fh) = ZoomMath.fit(bmp.width.toFloat(), bmp.height.toFloat(), vw, vh)
                    SideEffect { ctl.measured(fw, fh, vw, vh, pic.fullWidth) }
                    // each picture opens fitted (a small one at its own size); a window resized keeps the zoom
                    LaunchedEffect(pic) { ctl.measured(fw, fh, vw, vh, pic.fullWidth); ctl.reset() }
                    // on its way to a size (wheel, keys, the bar's Smaller / Larger): a little further every frame
                    LaunchedEffect(ctl.gliding) {
                        if (!ctl.gliding) return@LaunchedEffect
                        var last = androidx.compose.runtime.withFrameNanos { it }
                        while (ctl.gliding) { val t = androidx.compose.runtime.withFrameNanos { it }; ctl.glide((t - last) / 1_000_000f); last = t }
                    }
                    Image(
                        bmp, contentDescription = null, contentScale = ContentScale.FillBounds,
                        // past its own pixels a picture shows them as they are (a pixel is a square, not a smear)
                        filterQuality = if (ctl.scale > ctl.natural * 2f) FilterQuality.None else FilterQuality.High,
                        modifier = with(LocalDensity.current) { Modifier.size(fw.toDp(), fh.toDp()) }
                            .graphicsLayer { scaleX = ctl.scale; scaleY = ctl.scale; translationX = ctl.ox; translationY = ctl.oy },
                    )
                    Box(
                        Modifier.fillMaxSize()
                            .onPointerEvent(PointerEventType.Scroll) { e ->
                                val c = e.changes.firstOrNull() ?: return@onPointerEvent
                                val dy = c.scrollDelta.y
                                // the wheel, Ctrl+wheel and a touchpad's two fingers alike: the zoom heads there and glides (PictureCtl.glide)
                                if (dy != 0f) { ctl.zoomToward(WHEEL_STEP.pow(-dy), c.position.x - vw / 2f, c.position.y - vh / 2f); c.consume() }
                            }
                            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); ctl.pan(drag.x, drag.y) } }
                            .pointerInput(vw, vh) {
                                detectTapGestures(onDoubleTap = { p -> if (ctl.atFit && !ctl.atActual) ctl.actual(p.x - vw / 2f, p.y - vh / 2f) else ctl.fit() })
                            },
                    )
                }
            }
        }
        if (!win.full) {
            HorizontalDivider()
            PictureBar(win, own, shown = decoded?.getOrNull() != null)
        }
    }
}

/**
 * Is this window's picture where a person can see it: its tab the one shown (every tab stays composed, Main.kt
 * Tabs), or its page lent to another app's window, and euview's window not minimised. A moving picture runs
 * only then.
 */
@Composable
private fun pictureOnShow(win: Win): Boolean {
    val current = Session.current
    val tabShown = current == null || current === win || win.lentTo != null
    val awt = win.awt as? java.awt.Frame
    var minimised by remember(awt) { mutableStateOf(awt != null && awt.extendedState and java.awt.Frame.ICONIFIED != 0) }
    androidx.compose.runtime.DisposableEffect(awt) {
        val l = object : java.awt.event.WindowAdapter() {
            override fun windowIconified(e: java.awt.event.WindowEvent?) { minimised = true }
            override fun windowDeiconified(e: java.awt.event.WindowEvent?) { minimised = false }
        }
        awt?.addWindowListener(l)
        onDispose { awt?.removeWindowListener(l) }
    }
    return tabShown && !minimised
}

@Composable
private fun PictureBar(win: Win, own: Boolean, shown: Boolean) {
    val ctl = win.picture
    val album = win.album
    val cur = win.source
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        // the folder's other pictures: there only when there are some, inert at either end (ghosted, never hidden)
        if (own && album != null && cur != null) {
            Tool("Previous", "Previous picture in the folder (Left arrow)", enabled = FolderWalk.step(album, cur.file, false) != null) { win.step(false) }
            Text(FolderWalk.place(album, cur.file), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            Tool("Next", "Next picture in the folder (Right arrow)", enabled = FolderWalk.step(album, cur.file, true) != null) { win.step(true) }
            Box(Modifier.padding(horizontal = 8.dp))
        }
        // a moving picture: it plays by default, and stops where it is on Pause
        if (ctl.animated) {
            Tool(if (ctl.playing) "Pause" else "Play", if (ctl.playing) "Hold the animation where it is (P)" else "Let the animation run (P)", enabled = shown) { ctl.togglePlaying() }
            Box(Modifier.padding(horizontal = 8.dp))
        }
        Tool("Fit", "Fit the window (Ctrl+0)", enabled = shown && !ctl.atFit) { ctl.fit() }
        Tool("100%", "The picture's own pixels (Ctrl+1)", enabled = shown && !ctl.atActual) { ctl.actual() }
        Tool("Smaller", "Zoom out (Ctrl+−, or the wheel)", enabled = shown) { ctl.zoomToward(1 / KEY_STEP) }
        Text(if (shown) "${ctl.percent}%" else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 52.dp))
        Tool("Larger", "Zoom in (Ctrl++, or the wheel)", enabled = shown) { ctl.zoomToward(KEY_STEP) }
        Box(Modifier.padding(horizontal = 8.dp))
        Tool("Full screen", "Fill the screen (F11 or F)", enabled = shown) { win.toggleFull() }
    }
}

/** One worded tool on a bar, with what it does and its key on a rest of the pointer (the family's 700 ms tooltip, never focusable). */
@Composable
internal fun Tool(label: String, hint: String, enabled: Boolean = true, onClick: () -> Unit) {
    EuTooltipBox(hint, mouse = true) { TextButton(onClick = onClick, enabled = enabled) { EuLabel(label) } }
}

/** The most of a picture file read into memory (the program runs in 768 MB). */
private const val MAX_PICTURE_BYTES = 96 * 1024 * 1024
/** How long the glide takes to cover most (63%) of what is left, in ms. */
private const val GLIDE_MS = 55f
/** One notch of the wheel. */
private const val WHEEL_STEP = 1.15f
/** One press of Ctrl + or Ctrl −. */
const val KEY_STEP = 1.25f
