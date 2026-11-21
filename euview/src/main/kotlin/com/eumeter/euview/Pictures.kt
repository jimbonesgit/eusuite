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

/** A picture, zoomable to its last pixel. [source] is a link (sub-sampled from the file) or bytes (an archive's entry). */
@Composable
fun PictureBody(source: FileSource, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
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
                val state = rememberZoomableImageState(rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 16f)))
                ZoomableAsyncImage(
                    // Coil's failure would otherwise leave the screen blank: it turns into the words above
                    model = remember(d) { ImageRequest.Builder(ctx).data(d).listener(onError = { _, _ -> failed = true }).build() },
                    contentDescription = source.name,
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                )
            }
        }
    }
}

private const val MAX_PICTURE_BYTES = 256 * 1024 * 1024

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
        androidx.compose.material3.Surface(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        ) {
            Text("${pager.currentPage + 1} / ${pictures.size}", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
    }
}
