package com.eumeter.euview

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.formatPlayTime
import kotlinx.coroutines.delay

/**
 * V7 AUDIO + V8 VIDEO in euview — the platform's own MediaPlayer, no library.
 * Injected into the shared viewer as [com.eumeter.ui.files.FilePlatform.media].
 * The player lives exactly as long as this composable: released on dispose.
 * Nothing plays until asked. Video pauses when euview goes to the background
 * (its surface goes away); audio keeps going while euview is alive — it has no
 * service and no permissions, so a long listen with the screen off may be cut
 * short by the system.
 */
@Composable
fun MediaView(source: FileSource, video: Boolean, modifier: Modifier) {
    val uri = (source as? UriSource)?.uri
    if (uri == null) {
        Message("This can't be played here.", modifier)
        return
    }
    val ctx = LocalContext.current
    val player = remember(uri) { MediaPlayer() }
    var released by remember(uri) { mutableStateOf(false) }
    var prepared by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    var playing by remember(uri) { mutableStateOf(false) }
    var duration by remember(uri) { mutableLongStateOf(0L) }
    var position by remember(uri) { mutableLongStateOf(0L) }
    var videoSize by remember(uri) { mutableStateOf(IntSize.Zero) }

    DisposableEffect(player) {
        player.setOnPreparedListener { mp ->
            prepared = true
            duration = mp.duration.toLong().coerceAtLeast(0)
            // Shows the first frame of a video before it plays.
            if (video) runCatching { mp.seekTo(0) }
        }
        player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        player.setOnCompletionListener { playing = false; position = duration }
        player.setOnVideoSizeChangedListener { _, w, h -> videoSize = IntSize(w, h) }
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(if (video) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            player.setDataSource(ctx, uri)
            player.prepareAsync()
        }.onFailure { failed = true }
        onDispose {
            released = true
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    // The clock: read the player while it plays.
    LaunchedEffect(player, playing) {
        while (playing && !released) {
            runCatching { position = player.currentPosition.toLong() }
            delay(200)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player, video) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP && video && playing && !released) {
                runCatching { player.pause() }; playing = false
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    val toggle: () -> Unit = toggle@{
        if (!prepared || released) return@toggle
        runCatching {
            if (playing) { player.pause(); playing = false }
            else {
                if (duration > 0 && position >= duration) { player.seekTo(0); position = 0 }
                player.start(); playing = true
            }
        }
    }
    val seek: (Long) -> Unit = seek@{ ms ->
        if (!prepared || released) return@seek
        runCatching { player.seekTo(ms.toInt()) }
        position = ms
    }

    if (failed) return Message("This can't be played here.", modifier)

    if (!video) {
        Column(
            modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            if (!prepared) CircularProgressIndicator()
            else PlayButton(playing, big = true, onClick = toggle)
            Scrubber(position, duration, prepared, seek, Modifier.widthIn(max = 560.dp))
        }
        return
    }

    // Video: the picture fills what it can; a tap shows or hides the controls,
    // which fade by themselves a few seconds into playing.
    var controls by remember(uri) { mutableStateOf(true) }
    LaunchedEffect(controls, playing) {
        if (controls && playing) { delay(3000); controls = false }
    }
    Box(
        modifier.background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controls = !controls },
        contentAlignment = Alignment.Center,
    ) {
        val aspect = if (videoSize.width > 0 && videoSize.height > 0) videoSize.width.toFloat() / videoSize.height else 16f / 9f
        AndroidView(
            factory = { c ->
                SurfaceView(c).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) { if (!released) runCatching { player.setDisplay(h) } }
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {}
                        override fun surfaceDestroyed(h: SurfaceHolder) { if (!released) runCatching { player.setDisplay(null) } }
                    })
                }
            },
            modifier = Modifier.fillMaxWidth().aspectRatio(aspect.coerceIn(0.2f, 5f), matchHeightConstraintsFirst = aspect < 1f),
        )
        if (!prepared) CircularProgressIndicator()
        AnimatedVisibility(
            visible = controls || !playing,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayButton(playing, big = false, onClick = toggle)
                Scrubber(position, duration, prepared, seek, Modifier.weight(1f), onDark = true)
            }
        }
    }
}

/** Seek bar with elapsed / total under it. While dragging, the thumb follows the finger; the seek lands on release. */
@Composable
private fun Scrubber(
    position: Long,
    duration: Long,
    enabled: Boolean,
    seek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onDark: Boolean = false,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = duration.coerceAtLeast(1L).toFloat()
    val shown = dragging ?: position.toFloat().coerceIn(0f, max)
    val textColor = if (onDark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        Slider(
            value = shown,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { seek(it.toLong()) }; dragging = null },
            valueRange = 0f..max,
            enabled = enabled && duration > 0,
            colors = if (onDark) SliderDefaults.colors(inactiveTrackColor = Color.White.copy(alpha = 0.3f)) else SliderDefaults.colors(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatPlayTime(shown.toLong()), style = MaterialTheme.typography.labelMedium, color = textColor)
            Text(if (duration > 0) formatPlayTime(duration) else "–:––", style = MaterialTheme.typography.labelMedium, color = textColor)
        }
    }
}

/** Play / pause, drawn (no icon library, and the glyphs turn into emoji on some phones). */
@Composable
private fun PlayButton(playing: Boolean, big: Boolean, onClick: () -> Unit) {
    val size = if (big) 72.dp else 44.dp
    FilledIconButton(
        onClick = onClick,
        shape = CircleShape,
        colors = IconButtonDefaults.filledIconButtonColors(),
        modifier = Modifier.size(size).semantics { contentDescription = if (playing) "Pause" else "Play" },
    ) {
        val tint = MaterialTheme.colorScheme.onPrimary
        Canvas(Modifier.size(size * 0.4f)) {
            val w = this.size.width; val h = this.size.height
            if (playing) {
                val bar = w * 0.32f
                drawRect(tint, topLeft = Offset(w * 0.08f, 0f), size = Size(bar, h))
                drawRect(tint, topLeft = Offset(w - w * 0.08f - bar, 0f), size = Size(bar, h))
            } else {
                val p = Path().apply { moveTo(w * 0.15f, 0f); lineTo(w, h / 2f); lineTo(w * 0.15f, h); close() }
                drawPath(p, tint)
            }
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) = Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
