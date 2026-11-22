package com.eumeter.euview

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import com.eumeter.ui.files.FileSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState

/**
 * PICTURES (docs/EUVIEW.md, "Pictures"): Telephoto zooms, Coil decodes.
 *
 * Why the old viewer went dark: it decoded one bitmap (≤ 4096 px) and
 * scaled it on the GPU; a deep zoom asked for a texture too big to draw.
 * Telephoto SUB-SAMPLES: the picture is cut into tiles and only the tiles on
 * screen are decoded, each at the resolution the zoom needs — zoomed out a
 * 50 MP photo costs a screen's worth of pixels, zoomed in it is sharp to the
 * last pixel, and nothing is ever drawn bigger than the screen.
 *
 * Coil reads only local data here (no network module is linked): a
 * content:// link, or the bytes of a picture inside an archive or a mail.
 */
object Pictures {
    /** Coil's one loader for euview: animated GIF/WebP, SVG, a video's frame (thumbnails). Set once per process. */
    fun install() {
        SingletonImageLoader.setSafe { c ->
            ImageLoader.Builder(c)
                .components {
                    if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
                    add(SvgDecoder.Factory())
                    add(VideoFrameDecoder.Factory())
                }
                .crossfade(false)
                .build()
        }
    }
}

/**
 * What a picture asks of the window (docs/USABILITY_2026-11-21.md U21): a
 * tap on it fills the screen — the name line and the system's bars step
 * aside, another tap or Back brings them back — and a picture rewritten
 * here (Rotate) is read again from its file, not from memory.
 */
@androidx.compose.runtime.Stable
class PictureHost {
    var full by mutableStateOf(false)
    private val versions = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    fun version(link: String): Int = versions[link] ?: 0
    fun rewritten(link: String) { versions[link] = version(link) + 1 }
}

val LocalPictureHost = androidx.compose.runtime.staticCompositionLocalOf<PictureHost?> { null }

/** A picture, zoomable to its last pixel. [source] is a link (sub-sampled from the file) or bytes (an archive's entry). */
@Composable
fun PictureBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val host = LocalPictureHost.current
    val version = (source as? UriSource)?.let { host?.version(it.uri.toString()) } ?: 0
    // a link is handed to Coil as is (Telephoto then reads it tile by tile); bytes are read once, off the main thread
    var data by remember(source) { mutableStateOf<Any?>((source as? UriSource)?.uri) }
    var failed by remember(source) { mutableStateOf(false) }
    if (source !is UriSource) LaunchedEffect(source) {
        data = withContext(Dispatchers.IO) { runCatching { source.read(MAX_PICTURE_BYTES) }.getOrNull() }
        if (data == null) failed = true
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        val d = data
        when {
            // a damaged or empty picture, a kind this phone can't decode, a grant taken back: said, with the way on
            failed -> androidx.compose.foundation.layout.Column(
                Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (source.size == 0L) "This file is empty (0 bytes): there is no picture in it."
                    else "This picture can't be shown: it may be damaged, of a kind this phone can't decode, or no longer readable by euview.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val open = com.eumeter.ui.files.LocalFilePlatform.current.openWith
                if (open != null && source is UriSource) androidx.compose.material3.FilledTonalButton(onClick = { open(source) }) {
                    com.eumeter.look.EuLabel("Open with…")
                }
            }
            d == null -> CircularProgressIndicator()
            else -> {
                val state = rememberZoomableImageState(rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = MAX_PICTURE_ZOOM)))
                ZoomableAsyncImage(
                    // Coil's failure would otherwise leave the screen blank: it turns into the words above
                    // (a picture turned here is a new request: decoded from the file again, never from what memory held)
                    model = remember(d, version) {
                        ImageRequest.Builder(ctx).data(d).listener(onError = { _, _ -> failed = true })
                            .apply { if (version > 0) memoryCachePolicy(coil3.request.CachePolicy.DISABLED) }.build()
                    },
                    contentDescription = source.name,
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    // A TAP FILLS THE SCREEN with the picture (the bars step aside); another brings them back
                    onClick = if (host != null) ({ _ -> host.full = !host.full }) else null,
                    // A DOUBLE TAP steps through the useful sizes (PictureZoom), where the finger is
                    onDoubleClick = PictureDoubleTap,
                )
            }
        }
    }
}

private const val MAX_PICTURE_BYTES = 256 * 1024 * 1024
private const val MAX_PICTURE_ZOOM = 16f

/**
 * A DOUBLE TAP'S SIZES, pure (PictureZoomTest). Sizes are counted in the
 * picture's own pixels: 1 is "100%", one pixel of the picture on one of the
 * screen. From the fitted picture a double tap goes closer in steps a person
 * can use, then back to the whole picture:
 *  - a photo far bigger than the screen: fitted → 2.5× the fit → 100% → fitted;
 *  - a picture about the screen's size: fitted → 100% → fitted;
 *  - a small picture (already shown at 100% or larger): fitted → 2.5× → fitted.
 * (The library's own double tap went straight to the deepest zoom allowed:
 * 16 screen pixels to each pixel of the picture.)
 */
object PictureZoom {
    const val STEP = 2.5f

    /** The sizes a double tap stops at above [fit] (the fitted picture's size), smallest first. */
    fun levels(fit: Float, max: Float = MAX_PICTURE_ZOOM): List<Float> {
        if (fit <= 0f || !fit.isFinite()) return emptyList()
        val out = ArrayList<Float>()
        val mid = fit * STEP
        // 100% is worth a stop when it is clearly closer than the fit; the step between, when 100% is far off
        if (1f >= fit * 1.3f) { if (1f > mid * 1.6f) out += mid; out += 1f }
        else out += mid
        return out.map { it.coerceAtMost(max) }.filter { it > fit * 1.05f }.distinct()
    }

    /** Where a double tap leads from [now]: the next size above it, or null for "the whole picture again". */
    fun next(fit: Float, now: Float, max: Float = MAX_PICTURE_ZOOM): Float? = levels(fit, max).firstOrNull { it > now * 1.05f }
}

private object PictureDoubleTap : me.saket.telephoto.zoomable.DoubleClickToZoomListener {
    override suspend fun onDoubleClick(state: me.saket.telephoto.zoomable.ZoomableState, centroid: androidx.compose.ui.geometry.Offset) {
        val t = state.contentTransformation
        if (!t.isSpecified) return
        val fit = maxOf(t.scaleMetadata.initialScale.scaleX, t.scaleMetadata.initialScale.scaleY)
        // (the library counts a size as screen pixels to each pixel of the picture: its own double tap compares the same two)
        val to = PictureZoom.next(fit, maxOf(t.scale.scaleX, t.scale.scaleY))
        if (to == null) state.resetZoom() else state.zoomTo(zoomFactor = to, centroid = centroid)
    }
}

/**
 * SWIPING THROUGH A FOLDER'S PICTURES: each page is the whole viewer (its name line, Open with, Share, the
 * zoomable picture). Telephoto hands a sideways drag to the pager when the picture is not zoomed, or is
 * zoomed and already at its edge, so pinch-and-pan and swipe-to-next live together. "3 / 24" says there
 * are more. Only the picture on screen is decoded (and its neighbour while a swipe is under way).
 */
@Composable
fun AlbumPager(
    pictures: List<FileSource>,
    start: Int,
    modifier: Modifier,
    onSettled: (FileSource) -> Unit,
    page: @Composable (FileSource) -> Unit,
) {
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = start.coerceIn(0, pictures.lastIndex)) { pictures.size }
    LaunchedEffect(pager, pictures) {
        androidx.compose.runtime.snapshotFlow { pager.settledPage }.collect { i -> pictures.getOrNull(i)?.let(onSettled) }
    }
    Box(modifier.fillMaxSize()) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { i -> (pictures[i] as? UriSource)?.uri?.toString() ?: i }) { i ->
            page(pictures[i])
        }
        // (a picture filling the screen is the picture alone: the count steps aside with the bars)
        if (LocalPictureHost.current?.full != true) androidx.compose.material3.Surface(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        ) {
            Text("${pager.currentPage + 1} / ${pictures.size}", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
}
